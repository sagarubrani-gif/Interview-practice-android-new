package com.interviewpractice.app.data.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.voice.AudioCaptureSource
import com.interviewpractice.app.domain.voice.AudioConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive

/**
 * Microphone capture via raw [AudioRecord], not Android's [android.speech.SpeechRecognizer].
 *
 * This is ADR-level, recorded in ARCHITECTURE.md: SpeechRecognizer never exposes the underlying
 * audio samples, and two components cannot open the microphone concurrently, so transcription and
 * speaker diarization cannot both be built on it. AudioRecord gives raw PCM that this class fans
 * out to both consumers instead.
 */
@Singleton
class AudioRecordCaptureSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : AudioCaptureSource {

    override fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    override fun captureFrames(): Flow<AppResult<ShortArray>> = flow {
        if (!hasPermission()) {
            emit(AppResult.Failure(AppError.PermissionDenied(Manifest.permission.RECORD_AUDIO)))
            return@flow
        }

        val minBufferSize = AudioRecord.getMinBufferSize(
            AudioConfig.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )

        if (minBufferSize <= 0) {
            emit(
                AppResult.Failure(
                    AppError.Unknown(IllegalStateException("Device does not support 16kHz mono capture")),
                ),
            )
            return@flow
        }

        // A few multiples of the minimum keeps the internal buffer from overflowing if this
        // coroutine is briefly descheduled; overflow would silently drop audio rather than throw.
        val bufferSize = minBufferSize * 4

        @Suppress("MissingPermission") // hasPermission() already checked above.
        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            AudioConfig.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferSize,
        )

        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            emit(
                AppResult.Failure(
                    AppError.Unknown(IllegalStateException("AudioRecord failed to initialize")),
                ),
            )
            return@flow
        }

        try {
            audioRecord.startRecording()

            // A read chunk is sized in frames, not raw buffer bytes, so it stays independent of
            // the driver's internal buffer sizing above.
            val readBuffer = ShortArray(minBufferSize / 2)

            // flow{} has no built-in cancellation check for a plain while(true) loop, so
            // currentCoroutineContext().isActive is checked explicitly; otherwise this loop would
            // keep reading from the mic after the collector cancelled.
            while (currentCoroutineContext().isActive) {
                val samplesRead = audioRecord.read(readBuffer, 0, readBuffer.size)
                if (samplesRead > 0) {
                    emit(AppResult.Success(readBuffer.copyOf(samplesRead)))
                } else if (samplesRead < 0) {
                    // Negative return is one of AudioRecord.ERROR_*, not a sample count.
                    emit(
                        AppResult.Failure(
                            AppError.Unknown(IllegalStateException("AudioRecord read error: $samplesRead")),
                        ),
                    )
                    return@flow
                }
            }
        } finally {
            // Runs on cancellation too: a leaked AudioRecord holds the microphone hardware open
            // system-wide, blocking every other app (including this one's own next session) from
            // using it.
            audioRecord.stop()
            audioRecord.release()
        }
    }.flowOn(Dispatchers.IO)
}
