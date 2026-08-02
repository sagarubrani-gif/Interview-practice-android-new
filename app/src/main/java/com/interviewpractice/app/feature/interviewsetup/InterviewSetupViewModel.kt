package com.interviewpractice.app.feature.interviewsetup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.interviewsetup.AnswerLength
import com.interviewpractice.app.domain.interviewsetup.AnswerTone
import com.interviewpractice.app.domain.interviewsetup.Difficulty
import com.interviewpractice.app.domain.interviewsetup.InterviewSetup
import com.interviewpractice.app.domain.interviewsetup.InterviewSetupRepository
import com.interviewpractice.app.domain.interviewsetup.InterviewType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InterviewSetupUiState(
    val setup: InterviewSetup = InterviewSetup(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val savedAt: Long? = null,
)

@HiltViewModel
class InterviewSetupViewModel @Inject constructor(
    private val setupRepository: InterviewSetupRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(InterviewSetupUiState())
    val uiState: StateFlow<InterviewSetupUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            // Read once rather than collecting: this is edit state, so a later emission from
            // storage must not overwrite what the user is currently choosing.
            val stored = setupRepository.setup.first()
            _uiState.update { it.copy(setup = stored, isLoading = false) }
        }
    }

    fun onChange(update: (InterviewSetup) -> InterviewSetup) {
        _uiState.update { it.copy(setup = update(it.setup), errorMessage = null) }
    }

    fun onTypeChange(type: InterviewType) = onChange { it.copy(interviewType = type) }
    fun onDifficultyChange(difficulty: Difficulty) = onChange { it.copy(difficulty = difficulty) }
    fun onLengthChange(length: AnswerLength) = onChange { it.copy(answerLength = length) }
    fun onToneChange(tone: AnswerTone) = onChange { it.copy(answerTone = tone) }

    fun consumeMessages() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun save() {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }

        viewModelScope.launch {
            _uiState.update {
                when (setupRepository.save(it.setup)) {
                    is AppResult.Success -> it.copy(
                        isSaving = false,
                        // Timestamp rather than a boolean so consecutive saves each emit a
                        // distinct value and LaunchedEffect fires every time.
                        savedAt = System.currentTimeMillis(),
                    )
                    is AppResult.Failure -> it.copy(
                        isSaving = false,
                        errorMessage = "Could not save your defaults. Please try again.",
                    )
                    AppResult.Loading -> it
                }
            }
        }
    }
}
