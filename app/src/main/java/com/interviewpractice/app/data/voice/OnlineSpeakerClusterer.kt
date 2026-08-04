package com.interviewpractice.app.data.voice

import com.interviewpractice.app.domain.voice.SpeakerEmbedding
import com.interviewpractice.app.domain.voice.SpeakerLabel
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Assigns utterances to at most two speakers as they arrive, with no enrolment step.
 *
 * The first voice heard becomes Speaker 1. The next voice that is sufficiently different becomes
 * Speaker 2. From then on every utterance is assigned to whichever of the two it resembles more,
 * and that speaker's centroid is nudged toward it so the model tracks gradual changes in how
 * someone sounds over a session.
 *
 * Chosen over enrolment because a practice session should start by just talking. The trade-off is
 * real and worth stating: enrolment gave two clean reference voice prints, whereas clustering has
 * to infer them from live speech. Two similar-sounding voices can collapse into one cluster, and
 * the very first utterances carry more weight than later ones. [NEW_SPEAKER_THRESHOLD] is the
 * dial that governs that behaviour.
 */
@Singleton
class OnlineSpeakerClusterer @Inject constructor() {

    private val centroids = arrayOfNulls<FloatArray>(2)
    private val counts = IntArray(2)

    fun reset() {
        centroids[0] = null
        centroids[1] = null
        counts[0] = 0
        counts[1] = 0
    }

    /** How many distinct speakers have been heard so far (0, 1 or 2). */
    fun speakerCount(): Int = centroids.count { it != null }

    fun assign(embedding: SpeakerEmbedding): SpeakerLabel {
        val vector = embedding.values

        val first = centroids[0]
        if (first == null) {
            centroids[0] = vector.copyOf()
            counts[0] = 1
            return SpeakerLabel.SPEAKER_ONE
        }

        val second = centroids[1]
        if (second == null) {
            // Only one voice known so far: decide whether this is the same person or the second
            // participant arriving.
            val similarity = cosine(vector, first)
            return if (similarity >= NEW_SPEAKER_THRESHOLD) {
                update(0, vector)
                SpeakerLabel.SPEAKER_ONE
            } else {
                centroids[1] = vector.copyOf()
                counts[1] = 1
                SpeakerLabel.SPEAKER_TWO
            }
        }

        // Both speakers known: always assign to the nearer one. No threshold here, because
        // returning UNKNOWN would drop utterances the session needs, and with exactly two
        // participants the nearer centroid is the best available answer.
        val simFirst = cosine(vector, first)
        val simSecond = cosine(vector, second)

        return if (simFirst >= simSecond) {
            update(0, vector)
            SpeakerLabel.SPEAKER_ONE
        } else {
            update(1, vector)
            SpeakerLabel.SPEAKER_TWO
        }
    }

    /**
     * Moves a centroid toward a newly assigned embedding, as a running mean.
     *
     * [MAX_CENTROID_WEIGHT] caps how heavy a centroid can become so it never freezes: without a
     * cap, after fifty utterances a new one would barely shift it, and the cluster could not
     * follow a voice that changes as someone relaxes, moves, or tires.
     */
    private fun update(index: Int, vector: FloatArray) {
        val centroid = centroids[index] ?: return
        val weight = counts[index].coerceAtMost(MAX_CENTROID_WEIGHT)

        for (i in centroid.indices) {
            centroid[i] = (centroid[i] * weight + vector[i]) / (weight + 1)
        }

        // Embeddings are unit length, so the centroid is renormalised to keep cosine comparisons
        // on the same footing.
        normalise(centroid)
        counts[index] = (counts[index] + 1).coerceAtMost(MAX_CENTROID_WEIGHT)
    }

    private fun normalise(vector: FloatArray) {
        var sumSquares = 0f
        for (value in vector) sumSquares += value * value
        val norm = sqrt(sumSquares)
        if (norm < 1e-8f) return
        for (i in vector.indices) vector[i] = vector[i] / norm
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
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
        return dot / (sqrt(normA) * sqrt(normB))
    }

    private companion object {
        /**
         * Cosine similarity below which a voice is treated as a new speaker rather than the one
         * already known. ECAPA embeddings typically score well above this for the same speaker
         * and well below it for different ones, so the midpoint is a reasonable starting value —
         * but it is the first thing to adjust if two people are being merged into one label, or
         * one person is being split across both.
         */
        const val NEW_SPEAKER_THRESHOLD = 0.5f

        const val MAX_CENTROID_WEIGHT = 12
    }
}
