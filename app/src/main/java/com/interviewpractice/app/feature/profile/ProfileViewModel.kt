package com.interviewpractice.app.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.profile.InterviewLevel
import com.interviewpractice.app.domain.profile.ProfileRepository
import com.interviewpractice.app.domain.profile.UserProfile
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ProfileUiState(
    val profile: UserProfile = UserProfile(),
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val savedAt: Long? = null,
) {
    val canSave: Boolean
        get() = !isSaving && profile.isComplete
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val profileRepository: ProfileRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            // Read once rather than collecting: the form is edit state, so it must not be
            // overwritten underneath the user by later emissions from storage.
            val stored = profileRepository.profile.filterNotNull().first()
            _uiState.update { it.copy(profile = stored, isLoading = false) }
        }
    }

    fun onFieldChange(update: (UserProfile) -> UserProfile) {
        _uiState.update { it.copy(profile = update(it.profile), errorMessage = null) }
    }

    fun onLevelChange(level: InterviewLevel) {
        onFieldChange { it.copy(interviewLevel = level) }
    }

    fun consumeMessages() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun save() {
        val state = _uiState.value
        if (!state.canSave) return

        _uiState.update { it.copy(isSaving = true, errorMessage = null) }

        viewModelScope.launch {
            _uiState.update {
                when (profileRepository.save(state.profile)) {
                    is AppResult.Success -> it.copy(
                        isSaving = false,
                        // Timestamp rather than a boolean so consecutive saves each emit a
                        // distinct value and the screen reacts to every one.
                        savedAt = System.currentTimeMillis(),
                    )
                    is AppResult.Failure -> it.copy(
                        isSaving = false,
                        errorMessage = "Could not save your profile. Please try again.",
                    )
                    AppResult.Loading -> it
                }
            }
        }
    }
}
