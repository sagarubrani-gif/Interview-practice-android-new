package com.interviewpractice.app.domain.voice

import kotlinx.coroutines.flow.Flow

/**
 * Progress through the two-person enrollment flow at the start of a practice session.
 *
 * These states are transient: once Speaker 2 begins recording, the state moves on from Speaker 1's
 * [Captured]. Which speakers already have a stored voice print is therefore tracked separately in
 * [SpeakerEnroller.enrolledSpeakers], not inferred from the current state.
 */
sealed interface EnrollmentState {
    data object Idle : EnrollmentState

    /** Waiting for [speaker] to start talking. */
    data class WaitingFor(val speaker: SpeakerLabel) : EnrollmentState

    /** Capturing [speaker]'s voice; [secondsCaptured] of usable speech so far. */
    data class Recording(val speaker: SpeakerLabel, val secondsCaptured: Float) : EnrollmentState

    /** [speaker] captured successfully. */
    data class Captured(val speaker: SpeakerLabel) : EnrollmentState

    data class Complete(val enrollment: SpeakerEnrollment) : EnrollmentState

    data class Failed(val message: String) : EnrollmentState
}

/**
 * Captures a reference voice print for each of the two participants before a session starts.
 *
 * Enrollment rather than blind clustering: both people are present and cooperative at session
 * start, so asking each to speak briefly gives two clean reference embeddings. That is markedly
 * more reliable than trying to separate two unknown voices from a live conversation, where
 * overlapping speech and short utterances make clustering fragile.
 */
interface SpeakerEnroller {

    val state: Flow<EnrollmentState>

    /**
     * Which speakers currently have a stored voice print.
     *
     * Separate from [state] because that is momentary — the UI needs to keep showing Speaker 1 as
     * done while Speaker 2 is mid-recording, which a transient state cannot express.
     */
    val enrolledSpeakers: Flow<Set<SpeakerLabel>>

    /**
     * Runs enrollment for one speaker, collecting audio until [REQUIRED_SPEECH_SECONDS] of actual
     * speech (not silence) has been captured. Suspends until done or failed.
     */
    suspend fun enroll(speaker: SpeakerLabel)

    /** Both speakers' embeddings once each has been enrolled, otherwise null. */
    fun completedEnrollment(): SpeakerEnrollment?

    fun reset()

    companion object {
        /**
         * Enough speech for a stable voice print. Shorter samples produce embeddings that vary
         * with whatever phonemes happened to be in them rather than with the voice itself.
         */
        const val REQUIRED_SPEECH_SECONDS = 5f
    }
}
