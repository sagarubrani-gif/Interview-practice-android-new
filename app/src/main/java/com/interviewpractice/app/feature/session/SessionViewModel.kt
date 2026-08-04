package com.interviewpractice.app.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.data.voice.EcapaModelManager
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One answerable question picked up from the interviewer, with whatever answer exists so far. */
data class PendingAnswer(
    val question: String,
    val answer: String = "",
    val isGenerating: Boolean = false,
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
    val errorMessage: String? = null,
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val engine: PracticeSessionEngine,
    private val speechModelManager: SpeechModelManager,
    private val speakerModelManager: EcapaModelManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private var listeningJob: Job? = null

    init {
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

            is SessionEvent.Answerable -> _uiState.update { state ->
                val pending = when (event.intent) {
                    // A refinement narrows the question already on screen rather than replacing
                    // it, so the original is kept and the follow-up appended. Answer generation
                    // itself is wired up in the chat module.
                    UtteranceIntent.REFINEMENT -> state.pendingAnswer?.let { existing ->
                        existing.copy(question = "${existing.question}\n\u2192 ${event.text}")
                    } ?: PendingAnswer(question = event.text)

                    else -> PendingAnswer(question = event.text)
                }
                state.copy(pendingAnswer = pending)
            }

            is SessionEvent.Error -> _uiState.update {
                it.copy(errorMessage = event.message)
            }
        }
    }

    /**
     * Downloads both models if needed. Sequential rather than concurrent: together they are ~65 MB
     * and running both at once on a phone connection makes each slower and the progress bar
     * jumpier, for no real gain.
     */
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
    }
}
