package com.interviewpractice.app.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.data.voice.EcapaModelManager
import com.interviewpractice.app.domain.ai.AiOrchestrator
import com.interviewpractice.app.domain.ai.InterviewPromptBuilder
import com.interviewpractice.app.domain.ai.StreamEvent
import com.interviewpractice.app.domain.interviewsetup.InterviewSetup
import com.interviewpractice.app.domain.interviewsetup.InterviewSetupRepository
import com.interviewpractice.app.domain.profile.ProfileRepository
import com.interviewpractice.app.domain.profile.UserProfile
import com.interviewpractice.app.domain.voice.ModelState
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import com.interviewpractice.app.domain.voice.SessionEvent
import com.interviewpractice.app.domain.voice.SpeakerLabel
import com.interviewpractice.app.domain.voice.SpeechModelManager
import com.interviewpractice.app.domain.voice.TranscriptEntry
import com.interviewpractice.app.domain.voice.UtteranceIntent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One answerable question picked up from the interviewer, with whatever answer exists so far. */
data class PendingAnswer(
    val question: String,
    val answer: String = "",
    val isGenerating: Boolean = false,
    val error: String? = null,
)

/**
 * Progress of the two on-device model downloads. Both are fetched on first use rather than
 * bundled, so the very first session has a one-time setup step that later ones do not.
 */
data class ModelPreparation(
    val speechModel: ModelState = ModelState.NotDownloaded,
    val speakerModel: ModelState = ModelState.NotDownloaded,
) {
    val isReady: Boolean
        get() = speechModel == ModelState.Ready && speakerModel == ModelState.Ready

    val failure: String?
        get() = (speechModel as? ModelState.Failed)?.message
            ?: (speakerModel as? ModelState.Failed)?.message

    val progressPercent: Int
        get() = (percentOf(speechModel) + percentOf(speakerModel)) / 2

    private fun percentOf(state: ModelState): Int = when (state) {
        ModelState.Ready -> 100
        ModelState.Unzipping -> 95
        is ModelState.Downloading -> state.progressPercent
        else -> 0
    }
}

data class SessionUiState(
    val preparation: ModelPreparation = ModelPreparation(),
    val isListening: Boolean = false,
    val detectedInterviewer: SpeakerLabel? = null,
    val speakerCount: Int = 0,
    val transcript: List<TranscriptEntry> = emptyList(),
    val pendingAnswer: PendingAnswer? = null,
    val hasAiProvider: Boolean = true,
    val errorMessage: String? = null,
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val engine: PracticeSessionEngine,
    private val speechModelManager: SpeechModelManager,
    private val speakerModelManager: EcapaModelManager,
    private val orchestrator: AiOrchestrator,
    private val promptBuilder: InterviewPromptBuilder,
    private val profileRepository: ProfileRepository,
    private val setupRepository: InterviewSetupRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private var listeningJob: Job? = null
    private var generationJob: Job? = null

    init {
        _uiState.update { it.copy(hasAiProvider = orchestrator.hasAnyProviderConfigured()) }

        viewModelScope.launch {
            combine(
                speechModelManager.state,
                speakerModelManager.state,
                engine.isListening,
                engine.detectedInterviewer,
                engine.speakerCount,
            ) { speech, speaker, listening, interviewer, count ->
                Snapshot(ModelPreparation(speech, speaker), listening, interviewer, count)
            }.collect { snapshot ->
                _uiState.update {
                    it.copy(
                        preparation = snapshot.preparation,
                        isListening = snapshot.isListening,
                        detectedInterviewer = snapshot.interviewer,
                        speakerCount = snapshot.speakerCount,
                    )
                }
            }
        }

        viewModelScope.launch {
            engine.events.collect { event -> onEvent(event) }
        }
    }

    private data class Snapshot(
        val preparation: ModelPreparation,
        val isListening: Boolean,
        val interviewer: SpeakerLabel?,
        val speakerCount: Int,
    )

    private fun onEvent(event: SessionEvent) {
        when (event) {
            is SessionEvent.Transcribed -> _uiState.update {
                it.copy(transcript = it.transcript + event.entry)
            }

            is SessionEvent.Answerable -> onAnswerable(event)

            is SessionEvent.Error -> _uiState.update {
                it.copy(errorMessage = event.message)
            }
        }
    }

    private fun onAnswerable(event: SessionEvent.Answerable) {
        val existing = _uiState.value.pendingAnswer

        val question = if (event.intent == UtteranceIntent.REFINEMENT && existing != null) {
            // A refinement narrows the question already on screen. Both parts are sent, so the
            // model rewrites the same answer under the added constraint rather than answering a
            // fragment like "or in PySpark" with no idea what it refers to.
            "${existing.question}\n\u2192 ${event.text}"
        } else {
            event.text
        }

        generate(question)
    }

    /**
     * Starts (or restarts) answer generation.
     *
     * Any in-flight generation is cancelled first. That is the behaviour that makes refinement
     * work: when the interviewer narrows a question mid-answer, continuing to stream the old
     * answer alongside the new one would interleave two different responses into the same view.
     */
    private fun generate(question: String) {
        generationJob?.cancel()

        if (!orchestrator.hasAnyProviderConfigured()) {
            _uiState.update {
                it.copy(
                    pendingAnswer = PendingAnswer(
                        question = question,
                        error = "Add an AI provider key in settings to get answers.",
                    ),
                    hasAiProvider = false,
                )
            }
            return
        }

        _uiState.update {
            it.copy(pendingAnswer = PendingAnswer(question = question, isGenerating = true))
        }

        generationJob = viewModelScope.launch {
            val profile = profileRepository.profile.first() ?: UserProfile()
            val setup = setupRepository.setup.first()

            val messages = promptBuilder.buildMessages(
                profile = profile,
                setup = setup,
                question = question,
                recentTranscript = recentTranscriptLines(),
            )

            orchestrator.streamCompletion(messages).collect { streamEvent ->
                when (streamEvent) {
                    is StreamEvent.Delta -> _uiState.update { state ->
                        val pending = state.pendingAnswer ?: return@update state
                        state.copy(
                            pendingAnswer = pending.copy(answer = pending.answer + streamEvent.text),
                        )
                    }

                    is StreamEvent.Done -> _uiState.update { state ->
                        val pending = state.pendingAnswer ?: return@update state
                        state.copy(pendingAnswer = pending.copy(isGenerating = false))
                    }

                    is StreamEvent.Error -> _uiState.update { state ->
                        val pending = state.pendingAnswer ?: return@update state
                        state.copy(
                            pendingAnswer = pending.copy(
                                isGenerating = false,
                                error = "Could not generate an answer. Check your provider key.",
                            ),
                        )
                    }
                }
            }
        }
    }

    /**
     * The last few transcript lines, so a follow-up can be understood in context. Deliberately
     * short: the whole transcript would grow unboundedly and cost tokens on every request.
     */
    private fun recentTranscriptLines(): List<String> =
        _uiState.value.transcript
            .takeLast(TRANSCRIPT_CONTEXT_LINES)
            .map { entry -> "${entry.speaker.name}: ${entry.text}" }

    /** Asks a typed or pasted question directly, bypassing speech. */
    fun askManually(question: String) {
        if (question.isBlank()) return
        generate(question.trim())
    }

    fun regenerate() {
        _uiState.value.pendingAnswer?.let { generate(it.question) }
    }

    fun dismissAnswer() {
        generationJob?.cancel()
        _uiState.update { it.copy(pendingAnswer = null) }
    }

    fun prepareModels() {
        viewModelScope.launch {
            speechModelManager.ensureModelReady()
            speakerModelManager.ensureModelReady()
        }
    }

    fun startListening() {
        if (listeningJob?.isActive == true) return
        listeningJob = viewModelScope.launch { engine.start() }
    }

    /**
     * Cancels the capture coroutine, which releases the microphone via the capture source's
     * `finally` block. A leaked recorder holds the mic open system-wide, so stopping must always
     * go through cancellation rather than a flag the loop checks.
     */
    fun stopListening() {
        listeningJob?.cancel()
        listeningJob = null
    }

    fun consumeError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        stopListening()
        generationJob?.cancel()
    }

    private companion object {
        const val TRANSCRIPT_CONTEXT_LINES = 6
    }
}
