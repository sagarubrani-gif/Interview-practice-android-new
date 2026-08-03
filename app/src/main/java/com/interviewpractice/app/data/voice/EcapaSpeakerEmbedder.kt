package com.interviewpractice.app.data.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.util.Log
import com.interviewpractice.app.domain.voice.SpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerEmbedding
import com.interviewpractice.app.domain.voice.SpeechSegment
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Speaker embeddings via Wespeaker's ECAPA-TDNN model running on ONNX Runtime.
 *
 * Deliberately written to discover the model's interface at runtime rather than hardcoding it:
 * input and output tensor names come from [OrtSession.getInputNames]/[getOutputNames], and the
 * input rank is read from the model's own [TensorInfo]. Hardcoded names would compile fine and
 * fail on device with an opaque ONNX error, which is the worst failure mode for a project whose
 * only feedback loop is CI. See ADR-009 in ARCHITECTURE.md for the same reasoning applied to
 * feature extraction.
 *
 * Input is log mel-filterbank features from [FBankExtractor] — 80 channels, 25 ms frames, 10 ms
 * hop — not raw audio. Output is a fixed-length embedding (192 dimensions for this model),
 * L2-normalised here so cosine similarity in [com.interviewpractice.app.domain.voice.SpeakerMatcher]
 * reduces to a dot product and is not skewed by utterance loudness.
 */
@Singleton
class EcapaSpeakerEmbedder @Inject constructor(
    private val modelManager: EcapaModelManager,
    private val fbankExtractor: FBankExtractor,
) : SpeakerEmbedder {

    // The ORT session is expensive to construct (it parses and optimises the graph), so it is
    // built once and reused. @Volatile because enrollment and live matching can touch it from
    // different coroutines.
    @Volatile
    private var session: OrtSession? = null

    private val environment: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }

    override suspend fun embed(segment: SpeechSegment): SpeakerEmbedding? =
        withContext(Dispatchers.Default) {
            val modelPath = modelManager.modelPath() ?: return@withContext null

            // Too short an utterance yields too few frames for the model's pooling layer to say
            // anything meaningful about a voice; better to return null than a noisy embedding
            // that would pollute matching.
            val features = fbankExtractor.extract(segment.samples)
            if (features.size < MIN_FRAMES) return@withContext null

            try {
                val activeSession = session ?: createSession(modelPath).also { session = it }
                runInference(activeSession, features)
            } catch (e: Exception) {
                // Inference failure must degrade to "speaker unknown", never crash a live
                // practice session.
                Log.w(TAG, "Speaker embedding failed", e)
                null
            }
        }

    private fun createSession(modelPath: String): OrtSession =
        environment.createSession(modelPath, OrtSession.SessionOptions())

    private fun runInference(
        session: OrtSession,
        features: Array<FloatArray>,
    ): SpeakerEmbedding? {
        val frameCount = features.size
        val melCount = features[0].size

        // Flatten row-major: frame 0's 80 channels, then frame 1's, and so on.
        val flat = FloatArray(frameCount * melCount)
        var index = 0
        for (frame in features) {
            for (value in frame) {
                flat[index++] = value
            }
        }

        val inputName = session.inputNames.firstOrNull() ?: return null
        val shape = inputShapeFor(session, inputName, frameCount, melCount)

        OnnxTensor.createTensor(environment, FloatBuffer.wrap(flat), shape).use { inputTensor ->
            session.run(mapOf(inputName to inputTensor)).use { results ->
                val raw = results[0].value
                val embedding = flattenOutput(raw) ?: return null
                return SpeakerEmbedding(l2Normalise(embedding))
            }
        }
    }

    /**
     * Builds the input shape from the model's declared rank rather than assuming one.
     *
     * Speaker models are commonly exported as either `[batch, frames, mels]` or `[frames, mels]`.
     * Reading the rank from the model means both work without a code change, which matters here
     * because the exact export convention could not be verified ahead of time.
     */
    private fun inputShapeFor(
        session: OrtSession,
        inputName: String,
        frameCount: Int,
        melCount: Int,
    ): LongArray {
        val declaredRank = (session.inputInfo[inputName]?.info as? TensorInfo)
            ?.shape
            ?.size

        return when (declaredRank) {
            2 -> longArrayOf(frameCount.toLong(), melCount.toLong())
            else -> longArrayOf(1, frameCount.toLong(), melCount.toLong())
        }
    }

    /** Unwraps the embedding regardless of whether the model emits it batched or bare. */
    private fun flattenOutput(raw: Any?): FloatArray? = when (raw) {
        is Array<*> -> {
            when (val first = raw.firstOrNull()) {
                is FloatArray -> first
                else -> null
            }
        }
        is FloatArray -> raw
        else -> null
    }

    /**
     * L2 normalisation. With unit-length vectors, cosine similarity is just the dot product, and
     * two recordings of the same voice at different volumes land in the same place rather than
     * being separated by loudness.
     */
    private fun l2Normalise(values: FloatArray): FloatArray {
        var sumSquares = 0f
        for (value in values) sumSquares += value * value

        val norm = sqrt(sumSquares)
        if (norm < 1e-8f) return values

        return FloatArray(values.size) { i -> values[i] / norm }
    }

    private companion object {
        const val TAG = "EcapaSpeakerEmbedder"

        // 50 frames at a 10 ms hop is 0.5 s of speech. Below that, the model's statistics pooling
        // has too little to work with.
        const val MIN_FRAMES = 50
    }
}
