package com.interviewpractice.app.data.voice

import com.interviewpractice.app.domain.voice.AudioConfig
import com.interviewpractice.app.domain.voice.SpeechSegment
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt

/**
 * Energy-based voice activity detection: groups incoming PCM frames into [SpeechSegment]s by
 * comparing short-term signal energy (RMS) against a fixed threshold, with a hangover window so a
 * segment does not fragment on brief pauses inside a sentence.
 *
 * Not a statistical or learned VAD (e.g. WebRTC's), which would classify speech vs. noise more
 * robustly in noisy environments. This is deliberately the simplest thing that works: interview
 * practice is a fairly controlled recording setting, and a learned VAD is one more native
 * dependency to add before this module can be considered done. Revisit if real-world testing shows
 * segments splitting on background noise.
 *
 * Stateful and single-session: create one instance per practice session via [reset], not per app
 * lifetime, since in-progress segment state must not leak between sessions.
 */
@Singleton
class EnergyBasedVoiceActivityDetector @Inject constructor() {

    private var isSpeaking = false
    private var currentSegmentStart = 0L
    private var currentSamples = ArrayList<Short>()
    private var silenceRunMillis = 0L
    private var elapsedMillis = 0L

    /** Clears all in-progress state. Call at the start of every new practice session. */
    fun reset() {
        isSpeaking = false
        currentSegmentStart = 0L
        currentSamples = ArrayList()
        silenceRunMillis = 0L
        elapsedMillis = 0L
    }

    /**
     * Whether a single frame carries speech, independent of segment accumulation.
     *
     * Exposed for enrollment, which needs to measure how much actual speech has been captured
     * rather than how much wall-clock time has passed \u2014 a fixed timer that catches someone
     * hesitating would build a voice print mostly out of silence. Stateless, so calling it does
     * not disturb an in-progress segment.
     */
    fun isSpeechFrame(samples: ShortArray): Boolean = rms(samples) > SPEECH_RMS_THRESHOLD

    /**
     * Feeds one frame of PCM samples. Returns a completed [SpeechSegment] the instant enough
     * trailing silence has been seen to close it out, or null while a segment is still being
     * accumulated (including while in silence between segments).
     */
    fun onFrame(samples: ShortArray): SpeechSegment? {
        val frameMillis = samples.size * 1000L / AudioConfig.SAMPLE_RATE
        val frameHasSpeech = isSpeechFrame(samples)

        var completed: SpeechSegment? = null

        if (frameHasSpeech) {
            if (!isSpeaking) {
                isSpeaking = true
                currentSegmentStart = elapsedMillis
                currentSamples = ArrayList()
            }
            silenceRunMillis = 0
            samples.forEach { currentSamples.add(it) }
        } else if (isSpeaking) {
            // Still counts as part of the segment until the hangover window elapses, so a natural
            // pause mid-sentence does not fragment one utterance into several segments.
            silenceRunMillis += frameMillis
            samples.forEach { currentSamples.add(it) }

            if (silenceRunMillis >= HANGOVER_MILLIS) {
                val segmentEnd = elapsedMillis - silenceRunMillis + frameMillis
                if (segmentEnd - currentSegmentStart >= MIN_SEGMENT_MILLIS) {
                    completed = SpeechSegment(
                        samples = currentSamples.toShortArray(),
                        startedAtMillis = currentSegmentStart,
                        endedAtMillis = segmentEnd,
                    )
                }
                isSpeaking = false
                currentSamples = ArrayList()
            }
        }

        elapsedMillis += frameMillis
        return completed
    }

    private fun rms(samples: ShortArray): Double {
        if (samples.isEmpty()) return 0.0
        var sumSquares = 0.0
        for (sample in samples) {
            sumSquares += sample.toDouble() * sample.toDouble()
        }
        return sqrt(sumSquares / samples.size)
    }

    private companion object {
        // 16-bit PCM samples range +-32768; this threshold sits well above typical room-noise
        // floor while still catching a normal speaking voice at arm's length from the mic.
        const val SPEECH_RMS_THRESHOLD = 500.0

        // Trailing silence required before a segment is considered finished. Long enough to
        // survive a natural breath or pause, short enough that turn-taking still feels responsive.
        const val HANGOVER_MILLIS = 600L

        // Segments shorter than this are almost always a mic pop or a stray noise burst rather
        // than an actual utterance, and are discarded rather than sent to transcription.
        const val MIN_SEGMENT_MILLIS = 250L
    }
}
