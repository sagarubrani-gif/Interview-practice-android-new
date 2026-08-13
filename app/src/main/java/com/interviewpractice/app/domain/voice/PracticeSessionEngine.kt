package com.interviewpractice.app.domain.voice

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Something the session pipeline produced from live audio. */
sealed interface SessionEvent {

    /** One utterance was transcribed and attributed to a speaker. */
    data class Transcribed(val entry: TranscriptEntry) : SessionEvent

    /**
     * The current interviewer said something answerable. [intent] decides what the chat layer
     * does with it: start a new answer, or regenerate the active one with this added context.
     */
    data class Answerable(val text: String, val intent: UtteranceIntent) : SessionEvent

    data class Error(val message: String) : SessionEvent
}

/**
 * Drives a live practice session: continuous speech recognition, speaker attribution, and
 * detection of which utterances are questions worth answering.
 *
 * Fully automatic. There is no enrolment step and no manual role control: whoever is asking the
 * questions is treated as the interviewer, continuously re-evaluated so a mid-session swap is
 * picked up without anyone pressing anything.
 */
interface PracticeSessionEngine {

    val events: Flow<SessionEvent>

    val isListening: StateFlow<Boolean>

    /** Whoever is currently asking the questions, or null before anyone has asked one. */
    val detectedInterviewer: StateFlow<SpeakerLabel?>

    /** How many distinct speakers have been attributed so far (0, 1 or 2). */
    val speakerCount: StateFlow<Int>

    /** Interim recognition text, updated live while someone is speaking. */
    val partialText: StateFlow<String>

    /**
     * Starts listening. Collects until the calling coroutine is cancelled.
     *
     * @param languageTag BCP-47 tag such as "hi-IN", or null to follow the device language —
     *   which is what allows mixed Hindi and English without an explicit choice.
     */
    suspend fun start(languageTag: String? = null)
}
