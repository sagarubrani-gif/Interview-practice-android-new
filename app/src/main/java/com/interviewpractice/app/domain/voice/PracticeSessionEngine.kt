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
 * matching, emitting labelled transcript entries and flagging which of them are questions worth
 * answering.
 *
 * Role assignment lives here rather than in the UI because it is what gates answer generation —
 * only the current interviewer's utterances are answerable, which is the whole reason speaker
 * detection exists in this app.
 */
interface PracticeSessionEngine {

    val events: Flow<SessionEvent>

    val isListening: StateFlow<Boolean>

    /** Which enrolled speaker currently holds [SpeakerRole.INTERVIEWER]. */
    val interviewer: StateFlow<SpeakerLabel>

    /** Swaps who is interviewing. Used when the two participants trade places mid-session. */
    fun swapRoles()

    fun setInterviewer(speaker: SpeakerLabel)

    /**
     * Starts listening. Collects until cancelled; [enrollment] supplies the two reference voice
     * prints utterances are matched against.
     */
    suspend fun start(enrollment: SpeakerEnrollment)
}
