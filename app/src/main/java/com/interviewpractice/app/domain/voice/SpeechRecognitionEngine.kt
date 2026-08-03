package com.interviewpractice.app.domain.voice

import kotlinx.coroutines.flow.Flow

/** One finalized transcript for a [SpeechSegment], with per-word timing where the engine provides it. */
data class Transcript(
    val text: String,
    val words: List<TimedWord> = emptyList(),
)

data class TimedWord(
    val text: String,
    val startMillis: Long,
    val endMillis: Long,
)

/**
 * Converts a completed [SpeechSegment] into text. Separate from [AudioCaptureSource]: capture is
 * concerned with getting PCM off the microphone, this is concerned with turning a bounded chunk of
 * PCM into words, and the two can vary independently (e.g. capture never changes if the STT engine
 * is swapped later).
 */
interface SpeechRecognitionEngine {

    /**
     * Transcribes [segment]. Emits nothing and completes if the model is not ready — callers are
     * expected to check [SpeechModelManager] before starting a session, not per segment.
     */
    fun transcribe(segment: SpeechSegment): Flow<Transcript>
}
