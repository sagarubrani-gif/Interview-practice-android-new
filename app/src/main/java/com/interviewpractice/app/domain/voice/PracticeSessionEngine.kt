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
 * Drives a live practice session: one microphone stream fanned out to transcription and speaker
 * detection, emitting labelled transcript entries and flagging which of them are questions worth
 * answering.
 *
 * Fully automatic. There is no enrolment step and no manual role control: speakers are discovered
 * as they talk, and whoever is asking the questions is treated as the interviewer, continuously
 * re-evaluated so a mid-session swap is picked up without anyone pressing anything.
 */
interface PracticeSessionEngine {

    val events: Flow<SessionEvent>

    val isListening: StateFlow<Boolean>

    /** Whoever is currently asking the questions, or null before anyone has asked one. */
    val detectedInterviewer: StateFlow<SpeakerLabel?>

    /** How many distinct voices have been heard so far (0, 1 or 2). */
    val speakerCount: StateFlow<Int>

    /** Starts listening. Collects until the calling coroutine is cancelled. */
    suspend fun start()
}
