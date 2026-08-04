package com.interviewpractice.app.feature.session

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import com.interviewpractice.app.domain.voice.SessionEvent
import com.interviewpractice.app.domain.voice.SpeakerEnroller
import com.interviewpractice.app.domain.voice.SpeakerLabel
import com.interviewpractice.app.domain.voice.TranscriptEntry
import com.interviewpractice.app.domain.voice.UtteranceIntent
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One answerable question picked up from the interviewer, with whatever answer exists so far. */
data class PendingAnswer(
    val question: String,
    val answer: String = "",
    val isGenerating: Boolean = false,
)

data class SessionUiState(
    val isListening: Boolean = false,
    val interviewer: SpeakerLabel = SpeakerLabel.SPEAKER_ONE,
    val transcript: List<TranscriptEntry> = emptyList(),
    val pendingAnswer: PendingAnswer? = null,
    val errorMessage: String? = null,
    val isEnrolled: Boolean = false,
)

@HiltViewModel
class SessionViewModel @Inject constructor(
    private val engine: PracticeSessionEngine,
    private val enroller: SpeakerEnroller,
) : ViewModel() {

    private val _uiState = MutableStateFlow(SessionUiState())
    val uiState: StateFlow<SessionUiState> = _uiState.asStateFlow()

    private var listeningJob: Job? = null

    init {
        _uiState.update { it.copy(isEnrolled = enroller.completedEnrollment() != null) }

        viewModelScope.launch {
            engine.isListening.collect { listening ->
                _uiState.update { it.copy(isListening = listening) }
            }
        }

        viewModelScope.launch {
            engine.interviewer.collect { who ->
                _uiState.update { it.copy(interviewer = who) }
            }
        }

        viewModelScope.launch {
            engine.events.collect { event -> onEvent(event) }
        }
    }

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

    fun startListening() {
        if (listeningJob?.isActive == true) return

        val enrollment = enroller.completedEnrollment()
        if (enrollment == null) {
            _uiState.update { it.copy(errorMessage = "Voice setup is not complete") }
            return
        }

        listeningJob = viewModelScope.launch { engine.start(enrollment) }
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

    fun swapRoles() = engine.swapRoles()

    fun consumeError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    override fun onCleared() {
        super.onCleared()
        stopListening()
    }
}
