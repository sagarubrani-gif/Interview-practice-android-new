package com.interviewpractice.app.domain.voice

/** Which of the two enrolled speakers an utterance was matched to, or neither if confidence was too low. */
enum class SpeakerLabel { SPEAKER_ONE, SPEAKER_TWO, UNKNOWN }

/** A fixed-length embedding vector representing one speaker's voice characteristics. */
data class SpeakerEmbedding(val values: FloatArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpeakerEmbedding) return false
        return values.contentEquals(other.values)
    }

    override fun hashCode(): Int = values.contentHashCode()
}

/**
 * Reference voice prints for the two people in a practice session, captured during enrollment.
 * Positional only, per the standing constraint in ARCHITECTURE.md: these are "Speaker 1" and
 * "Speaker 2", never a real identity.
 */
data class SpeakerEnrollment(
    val speakerOne: SpeakerEmbedding,
    val speakerTwo: SpeakerEmbedding,
)

/**
 * Produces a [SpeakerEmbedding] from a bounded chunk of audio. Implementations are expected to run
 * a fixed-size neural embedding model entirely on-device — no audio is ever sent anywhere for this.
 */
interface SpeakerEmbedder {
    suspend fun embed(segment: SpeechSegment): SpeakerEmbedding?
}

/**
 * Matches an embedding against an [SpeakerEnrollment] by cosine similarity. Pure math, no model
 * dependency, which is why it is a plain object rather than something requiring DI — it has
 * nothing to inject.
 */
object SpeakerMatcher {

    /** Below this cosine similarity, a match is not trusted and [SpeakerLabel.UNKNOWN] is returned
     *  instead — a wrong-but-confident label is worse than admitting the segment is ambiguous. */
    private const val CONFIDENCE_THRESHOLD = 0.55f

    fun match(embedding: SpeakerEmbedding, enrollment: SpeakerEnrollment): SpeakerLabel {
        val simToOne = cosineSimilarity(embedding.values, enrollment.speakerOne.values)
        val simToTwo = cosineSimilarity(embedding.values, enrollment.speakerTwo.values)

        val best = maxOf(simToOne, simToTwo)
        if (best < CONFIDENCE_THRESHOLD) return SpeakerLabel.UNKNOWN

        return if (simToOne >= simToTwo) SpeakerLabel.SPEAKER_ONE else SpeakerLabel.SPEAKER_TWO
    }

    private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var dot = 0f
        var normA = 0f
        var normB = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            normA += a[i] * a[i]
            normB += b[i] * b[i]
        }
        if (normA == 0f || normB == 0f) return 0f
        return dot / (kotlin.math.sqrt(normA) * kotlin.math.sqrt(normB))
    }
}
