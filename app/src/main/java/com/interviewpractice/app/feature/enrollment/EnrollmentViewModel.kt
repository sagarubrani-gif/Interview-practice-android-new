package com.interviewpractice.app.feature.enrollment

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.data.voice.EcapaModelManager
import com.interviewpractice.app.domain.voice.EnrollmentState
import com.interviewpractice.app.domain.voice.ModelState
import com.interviewpractice.app.domain.voice.SpeakerEnroller
import com.interviewpractice.app.domain.voice.SpeakerLabel
import com.interviewpractice.app.domain.voice.SpeechModelManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Which of the two on-device models is still being fetched, if either. Both are downloaded on
 * first use rather than bundled, so the very first session has a one-time setup step that later
 * ones do not.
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

    /** Combined progress across both downloads, for a single progress bar. */
    val progressPercent: Int
        get() {
            val speech = percentOf(speechModel)
            val speaker = percentOf(speakerModel)
            return (speech + speaker) / 2
        }

    private fun percentOf(state: ModelState): Int = when (state) {
        ModelState.Ready -> 100
        ModelState.Unzipping -> 95
        is ModelState.Downloading -> state.progressPercent
        else -> 0
    }
}

data class EnrollmentUiState(
    val preparation: ModelPreparation = ModelPreparation(),
    val enrollment: EnrollmentState = EnrollmentState.Idle,
) {
    val speakerOneDone: Boolean
        get() = enrollment is EnrollmentState.Captured &&
            enrollment.speaker == SpeakerLabel.SPEAKER_ONE ||
            enrollment is EnrollmentState.Complete

    val isComplete: Boolean
        get() = enrollment is EnrollmentState.Complete
}

@HiltViewModel
class EnrollmentViewModel @Inject constructor(
    private val enroller: SpeakerEnroller,
    private val speechModelManager: SpeechModelManager,
    private val speakerModelManager: EcapaModelManager,
) : ViewModel() {

    private val _uiState = MutableStateFlow(EnrollmentUiState())
    val uiState: StateFlow<EnrollmentUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                speechModelManager.state,
                speakerModelManager.state,
                enroller.state,
            ) { speech, speaker, enrollment ->
                EnrollmentUiState(
                    preparation = ModelPreparation(speech, speaker),
                    enrollment = enrollment,
                )
            }.collect { state -> _uiState.value = state }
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

    fun enroll(speaker: SpeakerLabel) {
        viewModelScope.launch { enroller.enroll(speaker) }
    }

    fun reset() {
        enroller.reset()
    }
}
