package com.interviewpractice.app.domain.voice

import kotlinx.coroutines.flow.Flow

/**
 * Live speech-to-text, backed by the platform recogniser.
 *
 * Deliberately the Android [android.speech.SpeechRecognizer] rather than an on-device model. The
 * earlier on-device pipeline (Vosk) was chosen because it exposes raw audio, which speaker
 * embedding needs — but its small English model transcribed noticeably worse than the platform
 * recogniser and could not handle Hindi at all. Accuracy and multilingual support matter more to
 * this app than voice-print based diarization, so the platform recogniser wins and speakers are
 * attributed by turn-taking instead. See ADR-010 in ARCHITECTURE.md.
 */
interface LiveSpeechRecognizer {

    /** True when the device has a recognition service available at all. */
    fun isAvailable(): Boolean

    /**
     * Streams recognition results until the collecting coroutine is cancelled.
     *
     * @param languageTag BCP-47 tag, e.g. "en-IN" or "hi-IN". Null uses the device default.
     */
    fun listen(languageTag: String?): Flow<RecognitionEvent>
}

/** One thing that happened during recognition. */
sealed interface RecognitionEvent {

    /** Recogniser is now listening; used to drive the on-screen indicator. */
    data object ReadyForSpeech : RecognitionEvent

    /** Speech has started. Carries the wall-clock time so turn gaps can be measured. */
    data class SpeechStarted(val atMillis: Long) : RecognitionEvent

    /** Interim text, updated as the user speaks. Not final and may change. */
    data class Partial(val text: String) : RecognitionEvent

    /** A completed utterance. */
    data class Final(
        val text: String,
        val startedAtMillis: Long,
        val endedAtMillis: Long,
    ) : RecognitionEvent

    /** Recognition failed. [isFatal] distinguishes a stop-everything error from a retryable one. */
    data class Failed(val message: String, val isFatal: Boolean) : RecognitionEvent
}
