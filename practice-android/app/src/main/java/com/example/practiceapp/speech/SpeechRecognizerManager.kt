package com.example.practiceapp.speech

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

sealed class SpeechEvent {
    data class Partial(val text: String) : SpeechEvent()
    data class Final(val text: String) : SpeechEvent()
    data class Error(val code: Int) : SpeechEvent()
}

class SpeechRecognizerManager(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private val audioManager by lazy { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    // Muting several candidate streams since the recognizer beep's actual stream varies by
    // device/OEM (commonly STREAM_MUSIC, but sometimes STREAM_NOTIFICATION or STREAM_SYSTEM).
    private val streamsToMute = intArrayOf(
        AudioManager.STREAM_MUSIC,
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_SYSTEM
    )

    private fun muteBeep() {
        for (stream in streamsToMute) {
            try { audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0) } catch (_: Exception) {}
        }
    }

    private fun unmuteBeep() {
        for (stream in streamsToMute) {
            try { audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        }
    }

    fun start(callback: (SpeechEvent) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) return
        listening = true
        startInternal(callback)
    }

    private fun startInternal(callback: (SpeechEvent) -> Unit) {
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    unmuteBeep()
                    callback(SpeechEvent.Error(error))
                    if (listening) startInternal(callback)
                }

                override fun onResults(results: Bundle?) {
                    unmuteBeep()
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!text.isNullOrBlank()) callback(SpeechEvent.Final(text))
                    if (listening) startInternal(callback)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!text.isNullOrBlank()) callback(SpeechEvent.Partial(text))
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        muteBeep()
        recognizer?.startListening(intent)
    }

    fun stop() {
        listening = false
        recognizer?.stopListening()
        recognizer?.destroy()
        recognizer = null
        unmuteBeep()
    }
}
