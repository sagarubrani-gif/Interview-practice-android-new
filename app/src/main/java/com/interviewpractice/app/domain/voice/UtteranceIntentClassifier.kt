package com.interviewpractice.app.domain.voice

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Decides whether an interviewer utterance starts a new topic, narrows the active one, or is just
 * conversation.
 *
 * Heuristic and on-device by design. The alternative — asking an AI provider to classify every
 * utterance — would add a network round trip and cost to every single thing the interviewer says,
 * including "mm-hm", before any answer generation even begins. These rules are cheap, instant, and
 * wrong in recoverable ways: a misclassified refinement produces a redundant new answer rather
 * than a broken session.
 *
 * Known limitation: the rules are English-only. Sessions in another language will classify most
 * utterances as [UtteranceIntent.NEW_QUESTION], which degrades to "answer everything" rather than
 * to silence — acceptable, but worth replacing before the app claims multi-language support.
 */
@Singleton
class UtteranceIntentClassifier @Inject constructor() {

    /**
     * @param text what the interviewer just said
     * @param hasActiveAnswer whether an answer is currently on screen for a previous question
     * @param millisSinceLastQuestion how long ago that question was asked
     */
    fun classify(
        text: String,
        hasActiveAnswer: Boolean,
        millisSinceLastQuestion: Long,
    ): UtteranceIntent {
        val normalised = text.trim().lowercase()
        if (normalised.isBlank()) return UtteranceIntent.CHATTER

        val wordCount = normalised.split(WHITESPACE).size

        // Acknowledgements and filler: never answerable, however they are phrased.
        if (wordCount <= 2 && FILLER.any { normalised.startsWith(it) }) {
            return UtteranceIntent.CHATTER
        }

        // A refinement only makes sense while an answer is actually on screen, and only shortly
        // after it appeared. "Is that SQL or PySpark?" ten minutes later is a new question.
        val refinementWindowOpen = hasActiveAnswer &&
            millisSinceLastQuestion <= REFINEMENT_WINDOW_MILLIS

        if (refinementWindowOpen && looksLikeRefinement(normalised, wordCount)) {
            return UtteranceIntent.REFINEMENT
        }

        if (looksLikeQuestion(normalised)) return UtteranceIntent.NEW_QUESTION

        // Long statements from the interviewer are usually setup or context for a question rather
        // than chatter, so they are treated as answerable.
        return if (wordCount >= SUBSTANTIVE_WORD_COUNT) {
            UtteranceIntent.NEW_QUESTION
        } else {
            UtteranceIntent.CHATTER
        }
    }

    /**
     * Refinements are short and lean on the previous turn rather than standing alone: either they
     * open with a connective ("or in Python?", "and if the table is large?"), or they reference
     * something unstated ("make it shorter", "what about indexes?").
     */
    private fun looksLikeRefinement(text: String, wordCount: Int): Boolean {
        if (wordCount > REFINEMENT_MAX_WORDS) return false

        if (REFINEMENT_OPENERS.any { text.startsWith(it) }) return true
        if (REFINEMENT_PHRASES.any { text.contains(it) }) return true

        // "SQL or PySpark?" - a bare either/or with no verb is almost always narrowing the
        // previous question rather than asking a fresh one.
        return text.endsWith("?") && " or " in text && wordCount <= SHORT_ALTERNATIVE_WORDS
    }

    private fun looksLikeQuestion(text: String): Boolean {
        if (text.endsWith("?")) return true
        if (QUESTION_OPENERS.any { text.startsWith(it) }) return true
        return QUESTION_PHRASES.any { text.contains(it) }
    }

    private companion object {
        val WHITESPACE = Regex("\\s+")

        // Vosk emits lowercase text without punctuation, so these are matched on words rather
        // than on question marks alone.
        val QUESTION_OPENERS = listOf(
            "what", "why", "how", "when", "where", "which", "who",
            "can you", "could you", "would you", "do you", "did you", "have you",
            "tell me", "walk me", "explain", "describe", "give me",
        )

        val QUESTION_PHRASES = listOf(
            "tell me about", "walk me through", "how would you", "what would you",
            "can you explain", "difference between",
        )

        val REFINEMENT_OPENERS = listOf(
            "or ", "and ", "but ", "so ", "actually", "instead", "also",
            "what about", "how about", "in that case",
        )

        val REFINEMENT_PHRASES = listOf(
            "make it ", "shorter", "longer", "more detail", "simpler",
            "in python", "in java", "in sql", "instead of", "rather than",
        )

        val FILLER = listOf(
            "ok", "okay", "right", "yeah", "yes", "no", "sure", "got it",
            "mm", "hmm", "uh", "um", "i see", "nice", "good", "thanks",
        )

        // A follow-up much later than this is a new topic, not a narrowing of the old one.
        const val REFINEMENT_WINDOW_MILLIS = 90_000L

        const val REFINEMENT_MAX_WORDS = 12
        const val SHORT_ALTERNATIVE_WORDS = 8
        const val SUBSTANTIVE_WORD_COUNT = 8
    }
}
