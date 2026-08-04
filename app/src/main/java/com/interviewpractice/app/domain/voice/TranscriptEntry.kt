package com.interviewpractice.app.domain.voice

/**
 * Which role a speaker currently holds. Practice sessions swap these when the two people trade
 * places, so this is session state rather than a property of a person.
 */
enum class SpeakerRole { INTERVIEWER, INTERVIEWEE }

/**
 * One labelled utterance in a practice session transcript.
 *
 * [speaker] is positional only — Speaker 1 or Speaker 2 — never an identity. [role] is what the
 * app actually acts on: only utterances from whoever currently holds [SpeakerRole.INTERVIEWER]
 * are treated as questions worth generating an answer for.
 */
data class TranscriptEntry(
    val speaker: SpeakerLabel,
    val role: SpeakerRole?,
    val text: String,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
)

/**
 * How an interviewer utterance relates to the answer currently on screen.
 *
 * This distinction is the point of the whole pipeline: in a real mock interview the interviewer
 * asks a question, then often follows up to narrow it ("is that SQL or PySpark?"). Treating that
 * follow-up as a brand new question would abandon a half-delivered answer; treating it as a
 * refinement updates the existing one in place, which is what actually helps.
 */
enum class UtteranceIntent {
    /** Starts a new topic; generate a fresh answer. */
    NEW_QUESTION,

    /** Narrows or corrects the active question; regenerate the current answer with this added. */
    REFINEMENT,

    /** Conversational filler with no answerable content; generate nothing. */
    CHATTER,
}
