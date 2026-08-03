package com.interviewpractice.app.domain.voice

import com.interviewpractice.app.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/**
 * Boundary over the microphone. A single [AudioConfig.SAMPLE_RATE]-Hz mono PCM stream is fanned
 * out from here to voice activity detection, transcription, and speaker embedding — see the
 * "Speaker detection approach" section of ARCHITECTURE.md for why this has to be one shared
 * stream rather than each consumer opening its own recorder.
 */
interface AudioCaptureSource {

    /**
     * True once [RECORD_AUDIO][android.Manifest.permission.RECORD_AUDIO] has been granted. The
     * repository does not request permissions itself — that is a UI concern — it only reports
     * whether capture is currently possible.
     */
    fun hasPermission(): Boolean

    /**
     * Streams raw PCM frames while collected. Emits [AppResult.Failure] and completes if the
     * microphone cannot be opened (missing permission, already in use, hardware unavailable);
     * otherwise emits [AppResult.Success] frames until collection is cancelled.
     *
     * Cancelling collection releases the underlying `AudioRecord` immediately — held microphone
     * hardware is exactly the kind of resource that must not leak past the caller's lifecycle.
     */
    fun captureFrames(): Flow<AppResult<ShortArray>>
}
