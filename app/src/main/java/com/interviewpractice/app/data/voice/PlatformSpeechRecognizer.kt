package com.interviewpractice.app.data.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.interviewpractice.app.domain.voice.LiveSpeechRecognizer
import com.interviewpractice.app.domain.voice.RecognitionEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn

/**
 * Platform speech recognition with continuous restart.
 *
 * [SpeechRecognizer] stops after every utterance, so a practice session that should listen for
 * minutes has to restart it each time one ends. That restart loop is the whole reason this class
 * exists rather than callers using the platform API directly.
 *
 * Runs on the main thread: [SpeechRecognizer] requires it and silently does nothing otherwise,
 * which is a genuinely difficult failure to diagnose because no exception is raised.
 */
@Singleton
class PlatformSpeechRecognizer @Inject constructor(
    @ApplicationContext private val context: Context,
) : LiveSpeechRecognizer {

    override fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    override fun listen(languageTag: String?): Flow<RecognitionEvent> = callbackFlow {
        if (!hasPermission()) {
            trySend(RecognitionEvent.Failed("Microphone permission not granted", isFatal = true))
            close()
            return@callbackFlow
        }

        if (!isAvailable()) {
            trySend(
                RecognitionEvent.Failed(
                    "Speech recognition is not available on this device",
                    isFatal = true,
                ),
            )
            close()
            return@callbackFlow
        }

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        val handler = Handler(Looper.getMainLooper())
        var utteranceStart = System.currentTimeMillis()
        var restarting = false

        fun buildIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)

            // Null means "use the device's own language", which is what makes mixed Hindi and
            // English work without the user choosing a language up front: the recogniser follows
            // whatever the phone is set to and handles code-switching within it.
            if (languageTag != null) {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            }

            // Prefer the online recogniser: it is materially more accurate, and notably better at
            // Hindi and at code-switching between Hindi and English, than the offline model.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }

        fun restart(delayMillis: Long = 0) {
            if (restarting) return
            restarting = true

            // Posting rather than calling directly: startListening() from inside a recogniser
            // callback is ignored, because the recogniser has not finished tearing down the
            // previous session yet.
            handler.postDelayed({
                runCatching {
                    recognizer.cancel()
                    recognizer.startListening(buildIntent())
                }
                restarting = false
            }, delayMillis.coerceAtLeast(RESTART_DELAY_MILLIS))
        }

        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                restarting = false
                trySend(RecognitionEvent.ReadyForSpeech)
            }

            override fun onBeginningOfSpeech() {
                utteranceStart = System.currentTimeMillis()
                trySend(RecognitionEvent.SpeechStarted(utteranceStart))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: return
                trySend(RecognitionEvent.Partial(text))
            }

            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()

                if (!text.isNullOrBlank()) {
                    trySend(
                        RecognitionEvent.Final(
                            text = text,
                            startedAtMillis = utteranceStart,
                            endedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                }
                restart()
            }

            override fun onError(error: Int) {
                when (error) {
                    // Routine: the recogniser heard nothing, or the utterance ended. Restarting is
                    // the correct response, not surfacing an error to the user.
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    -> restart()

                    // Another app grabbed the microphone, or the recogniser is still finishing.
                    // Backing off and retrying is better than giving up on the session.
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_CLIENT,
                    -> restart(delayMillis = 300)

                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        trySend(
                            RecognitionEvent.Failed(
                                "Microphone permission not granted",
                                isFatal = true,
                            ),
                        )
                        close()
                    }

                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                    -> {
                        trySend(
                            RecognitionEvent.Failed(
                                "Speech recognition needs a network connection",
                                isFatal = false,
                            ),
                        )
                        restart(delayMillis = 1_000)
                    }

                    else -> restart(delayMillis = 500)
                }
            }

            override fun onEndOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

        recognizer.setRecognitionListener(listener)
        recognizer.startListening(buildIntent())

        awaitClose {
            handler.removeCallbacksAndMessages(null)
            runCatching {
                recognizer.stopListening()
                recognizer.destroy()
            }
        }
    }.flowOn(Dispatchers.Main)

    private companion object {
        /**
         * Minimum gap between one recognition session ending and the next starting. Zero causes
         * the recogniser to drop the restart on some devices; a short delay is reliable and is not
         * perceptible in conversation.
         */
        const val RESTART_DELAY_MILLIS = 100L
    }
}
