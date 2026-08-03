package com.interviewpractice.app.data.voice

import com.interviewpractice.app.domain.voice.SpeechModelManager
import com.interviewpractice.app.domain.voice.SpeechRecognitionEngine
import com.interviewpractice.app.domain.voice.SpeechSegment
import com.interviewpractice.app.domain.voice.TimedWord
import com.interviewpractice.app.domain.voice.Transcript
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.vosk.Model
import org.vosk.Recognizer

@Serializable
private data class VoskWord(
    val word: String,
    val start: Double,
    val end: Double,
)

@Serializable
private data class VoskResult(
    val text: String = "",
    val result: List<VoskWord> = emptyList(),
)

/**
 * Vosk-backed transcription. See ARCHITECTURE.md for why Vosk was chosen over whisper.cpp: a
 * Maven `.aar` is materially lower-risk than a native build step for a project with no local
 * Android environment to debug a broken build from.
 *
 * A fresh [Recognizer] is created per segment rather than reused across a whole session. Vosk's
 * recognizer accumulates internal decoder state across `acceptWaveForm` calls, and
 * [SpeechSegment] boundaries are already the unit this app reasons about turns in — reusing one
 * recognizer across segments would carry decoder context across a silence gap for no benefit here.
 */
@Singleton
class VoskSpeechRecognitionEngine @Inject constructor(
    private val modelManager: SpeechModelManager,
    private val json: Json,
) : SpeechRecognitionEngine {

    // The native Model is expensive to construct (it loads and indexes the on-disk model files),
    // so it is loaded once and kept for the process lifetime rather than per segment or per
    // session. Vosk's own demo code follows the same pattern.
    @Volatile
    private var model: Model? = null

    override fun transcribe(segment: SpeechSegment): Flow<Transcript> = flow {
        val modelPath = modelManager.modelPath() ?: return@flow
        val loadedModel = model ?: Model(modelPath).also { model = it }

        val recognizer = Recognizer(loadedModel, SAMPLE_RATE_HZ)
        recognizer.setWords(true)

        try {
            recognizer.acceptWaveForm(segment.samples, segment.samples.size)
            val resultJson = recognizer.finalResult ?: return@flow
            val parsed = parseResult(resultJson) ?: return@flow

            if (parsed.text.isNotBlank()) {
                emit(
                    Transcript(
                        text = parsed.text,
                        words = parsed.result.map {
                            TimedWord(
                                text = it.word,
                                startMillis = (it.start * 1000).toLong(),
                                endMillis = (it.end * 1000).toLong(),
                            )
                        },
                    ),
                )
            }
        } finally {
            recognizer.close()
        }
    }.flowOn(Dispatchers.Default)

    private fun parseResult(resultJson: String): VoskResult? = try {
        json.decodeFromString(VoskResult.serializer(), resultJson)
    } catch (e: SerializationException) {
        null
    }

    private companion object {
        const val SAMPLE_RATE_HZ = 16_000.0f
    }
}
