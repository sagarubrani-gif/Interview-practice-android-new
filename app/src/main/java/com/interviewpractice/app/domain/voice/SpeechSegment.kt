package com.interviewpractice.app.domain.voice

/**
 * One contiguous span of detected speech, in raw 16-bit PCM samples at [AudioConfig.SAMPLE_RATE].
 * Produced by voice activity detection as the boundary between speech and silence; consumed by
 * speech-to-text and speaker embedding, which both need a bounded chunk of audio rather than an
 * unbounded stream.
 */
data class SpeechSegment(
    val samples: ShortArray,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpeechSegment) return false
        return samples.contentEquals(other.samples) &&
            startedAtMillis == other.startedAtMillis &&
            endedAtMillis == other.endedAtMillis
    }

    override fun hashCode(): Int {
        var result = samples.contentHashCode()
        result = 31 * result + startedAtMillis.hashCode()
        result = 31 * result + endedAtMillis.hashCode()
        return result
    }
}

/** Shared audio format constants. Every stage of the voice pipeline agrees on this format. */
object AudioConfig {
    /**
     * 16 kHz mono is the standard input rate for speech models (Vosk, whisper.cpp, and most
     * speaker-embedding models are trained at this rate or resample down to it); capturing at a
     * higher rate would just be downsampled later for no benefit.
     */
    const val SAMPLE_RATE = 16_000
}
