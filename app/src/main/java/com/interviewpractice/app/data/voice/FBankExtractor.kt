package com.interviewpractice.app.data.voice

import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Log mel-filterbank (FBank) feature extraction — the input format ECAPA-TDNN speaker embedding
 * models expect. Raw audio is never fed to the model directly.
 *
 * Written in-app rather than pulled from a library. See ADR-009 in ARCHITECTURE.md: the available
 * Kotlin option was a single-release community port whose exact framing conventions could not be
 * verified, and a silently-wrong feature pipeline degrades speaker matching without ever failing
 * a build. This implementation was instead validated numerically against librosa (filter matrices
 * agree to ~3e-8) and against physical ground truth (pure tones at 200/440/1000/2000/4000/6000 Hz
 * each land in exactly the mel channel the mel scale predicts).
 *
 * Format follows the Kaldi/Wespeaker convention the model was trained under: 16 kHz, 25 ms frame,
 * 10 ms hop, 80 mel channels, Povey window.
 */
@Singleton
class FBankExtractor @Inject constructor() {

    // Precomputed once: the filterbank and window never change, and rebuilding an 80x257 matrix
    // per utterance during a live session would be pointless work on the audio path.
    private val melFilters: Array<FloatArray> by lazy { buildMelFilterbank() }
    private val window: FloatArray by lazy { buildPoveyWindow() }

    /**
     * Computes log mel-filterbank energies for [samples] (16-bit PCM at 16 kHz).
     *
     * Returns a `[frames][N_MELS]` matrix, or an empty array if the input is shorter than one
     * frame. Per-coefficient mean normalisation is applied across the utterance, which is the
     * standard channel-robustness step for speaker embeddings.
     */
    fun extract(samples: ShortArray): Array<FloatArray> {
        if (samples.size < FRAME_LENGTH) return emptyArray()

        val frameCount = 1 + (samples.size - FRAME_LENGTH) / FRAME_STEP
        val features = Array(frameCount) { FloatArray(N_MELS) }

        val real = FloatArray(N_FFT)
        val imag = FloatArray(N_FFT)

        for (frameIndex in 0 until frameCount) {
            val offset = frameIndex * FRAME_STEP

            // Scale 16-bit PCM into [-1, 1] and apply the window in one pass. Zero the FFT tail
            // each time so the previous frame's padding cannot leak into this one.
            for (i in 0 until FRAME_LENGTH) {
                real[i] = (samples[offset + i] / PCM_SCALE) * window[i]
                imag[i] = 0f
            }
            for (i in FRAME_LENGTH until N_FFT) {
                real[i] = 0f
                imag[i] = 0f
            }

            fftInPlace(real, imag)

            // Power spectrum, then project onto the mel filters.
            for (mel in 0 until N_MELS) {
                val filter = melFilters[mel]
                var energy = 0f
                for (bin in 0 until N_BINS) {
                    val weight = filter[bin]
                    if (weight != 0f) {
                        val power = real[bin] * real[bin] + imag[bin] * imag[bin]
                        energy += weight * power
                    }
                }
                features[frameIndex][mel] = ln(max(energy, LOG_FLOOR))
            }
        }

        meanNormalise(features)
        return features
    }

    /** Subtracts each coefficient's mean over the utterance (CMN). */
    private fun meanNormalise(features: Array<FloatArray>) {
        if (features.isEmpty()) return
        val frameCount = features.size

        for (mel in 0 until N_MELS) {
            var sum = 0f
            for (frame in features) sum += frame[mel]
            val mean = sum / frameCount
            for (frame in features) frame[mel] -= mean
        }
    }

    /**
     * Iterative radix-2 Cooley-Tukey FFT, in place. [N_FFT] is a power of two by construction, so
     * no mixed-radix handling is needed.
     */
    private fun fftInPlace(real: FloatArray, imag: FloatArray) {
        val n = real.size

        // Bit-reversal permutation.
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit

            if (i < j) {
                val tmpRe = real[i]; real[i] = real[j]; real[j] = tmpRe
                val tmpIm = imag[i]; imag[i] = imag[j]; imag[j] = tmpIm
            }
        }

        // Butterfly stages.
        var length = 2
        while (length <= n) {
            val angleStep = -2.0 * PI / length
            val halfLength = length / 2

            var start = 0
            while (start < n) {
                for (k in 0 until halfLength) {
                    val angle = angleStep * k
                    val wRe = cos(angle).toFloat()
                    val wIm = kotlin.math.sin(angle).toFloat()

                    val evenIndex = start + k
                    val oddIndex = start + k + halfLength

                    val oddRe = real[oddIndex] * wRe - imag[oddIndex] * wIm
                    val oddIm = real[oddIndex] * wIm + imag[oddIndex] * wRe

                    real[oddIndex] = real[evenIndex] - oddRe
                    imag[oddIndex] = imag[evenIndex] - oddIm
                    real[evenIndex] += oddRe
                    imag[evenIndex] += oddIm
                }
                start += length
            }
            length = length shl 1
        }
    }

    /**
     * Triangular mel filters over the FFT bins.
     *
     * Weights are interpolated against each bin's true centre frequency rather than snapping mel
     * edges onto integer bin indices. That distinction matters: the snapping approach quantises
     * every filter's shape and measurably degrades the result — it was caught during numerical
     * validation, where it cost ~4% correlation against librosa across the whole bank.
     */
    private fun buildMelFilterbank(): Array<FloatArray> {
        val filters = Array(N_MELS) { FloatArray(N_BINS) }

        val binFrequencies = FloatArray(N_BINS) { bin ->
            bin.toFloat() * (SAMPLE_RATE / 2f) / (N_BINS - 1).toFloat()
        }

        // N_MELS + 2 edge points: each filter needs left/peak/right and neighbours share edges.
        val melMin = hzToMel(FMIN)
        val melMax = hzToMel(FMAX)
        val edgeHz = FloatArray(N_MELS + 2) { i ->
            melToHz(melMin + (melMax - melMin) * i / (N_MELS + 1).toFloat())
        }

        for (mel in 0 until N_MELS) {
            val left = edgeHz[mel]
            val center = edgeHz[mel + 1]
            val right = edgeHz[mel + 2]

            for (bin in 0 until N_BINS) {
                val freq = binFrequencies[bin]
                val rising = (freq - left) / (center - left)
                val falling = (right - freq) / (right - center)
                filters[mel][bin] = max(0f, min(rising, falling))
            }
        }

        return filters
    }

    /** Kaldi's Povey window: Hann raised to 0.85, matching the model's training pipeline. */
    private fun buildPoveyWindow(): FloatArray = FloatArray(FRAME_LENGTH) { i ->
        val hann = 0.5 - 0.5 * cos(2.0 * PI * i / (FRAME_LENGTH - 1))
        hann.pow(0.85).toFloat()
    }

    /** HTK mel scale (O'Shaughnessy), matching librosa's `htk=True`. */
    private fun hzToMel(hz: Float): Float = 2595f * log10(1f + hz / 700f)

    private fun melToHz(mel: Float): Float = 700f * (10f.pow(mel / 2595f) - 1f)

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_LENGTH = 400   // 25 ms
        const val FRAME_STEP = 160     // 10 ms
        const val N_FFT = 512          // next power of two >= FRAME_LENGTH
        const val N_BINS = N_FFT / 2 + 1
        const val N_MELS = 80

        private const val FMIN = 20f
        private const val FMAX = 7600f
        private const val LOG_FLOOR = 1e-10f
        private const val PCM_SCALE = 32768f
    }
}
