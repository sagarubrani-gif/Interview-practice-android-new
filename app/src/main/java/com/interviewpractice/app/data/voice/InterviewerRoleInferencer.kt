package com.interviewpractice.app.data.voice

import com.interviewpractice.app.domain.voice.SpeakerLabel
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Works out which speaker is interviewing, from who is actually asking the questions.
 *
 * No manual selection and no swap button: the role is inferred continuously, so when the two
 * participants trade places mid-session the app follows on its own.
 *
 * Two properties matter, and both were checked against realistic session flows before this was
 * written:
 *
 * 1. **A sliding window, not a lifetime tally.** Only recent utterances count, otherwise an
 *    interviewer who asked ten questions in the first half could never be displaced.
 * 2. **The incumbent keeps the role on a tie.** Without this, one clarifying question from the
 *    interviewee ties the count and momentarily hands them the role — which would generate an
 *    answer to the interviewee's own question, exactly the behaviour this feature exists to
 *    avoid. A challenger has to *exceed* the incumbent, not merely match them.
 */
@Singleton
class InterviewerRoleInferencer @Inject constructor() {

    private val recent = ArrayDeque<Attribution>()
    private var current: SpeakerLabel? = null

    private data class Attribution(val speaker: SpeakerLabel, val wasQuestion: Boolean)

    /** The speaker currently treated as interviewer, or null before anyone has asked anything. */
    fun currentInterviewer(): SpeakerLabel? = current

    fun reset() {
        recent.clear()
        current = null
    }

    /** Records one attributed utterance and re-evaluates who is interviewing. */
    fun record(speaker: SpeakerLabel, wasQuestion: Boolean) {
        if (speaker == SpeakerLabel.UNKNOWN) return

        recent.addLast(Attribution(speaker, wasQuestion))
        while (recent.size > WINDOW_SIZE) recent.removeFirst()

        val questionCounts = mutableMapOf<SpeakerLabel, Int>()
        for (attribution in recent) {
            if (attribution.wasQuestion) {
                questionCounts[attribution.speaker] =
                    (questionCounts[attribution.speaker] ?: 0) + 1
            }
        }

        if (questionCounts.isEmpty()) return

        val incumbent = current
        if (incumbent == null) {
            current = questionCounts.maxByOrNull { it.value }?.key
            return
        }

        val incumbentCount = questionCounts[incumbent] ?: 0
        val challenger = questionCounts
            .filterKeys { it != incumbent }
            .maxByOrNull { it.value }

        // Strictly greater, per the tie rule above.
        if (challenger != null && challenger.value > incumbentCount) {
            current = challenger.key
        }
    }

    private companion object {
        /**
         * How many recent utterances are considered. Long enough that a single stray question
         * does not swing the role, short enough that a real swap is picked up within a couple of
         * exchanges.
         */
        const val WINDOW_SIZE = 12
    }
}
