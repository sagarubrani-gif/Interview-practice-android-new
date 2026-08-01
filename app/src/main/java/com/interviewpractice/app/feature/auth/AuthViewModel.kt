package com.interviewpractice.app.feature.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.auth.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AuthMode { SIGN_IN, SIGN_UP }

data class AuthUiState(
    val mode: AuthMode = AuthMode.SIGN_IN,
    val email: String = "",
    val password: String = "",
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val infoMessage: String? = null,
) {
    /**
     * Local validation only. The server is the authority on whether credentials are correct; this
     * exists to avoid a pointless network round trip on an obviously incomplete form.
     */
    val canSubmit: Boolean
        get() = !isSubmitting &&
            email.isNotBlank() &&
            email.contains('@') &&
            password.length >= MIN_PASSWORD_LENGTH

    companion object {
        const val MIN_PASSWORD_LENGTH = 6
    }
}

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AuthUiState())
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    fun onEmailChange(value: String) {
        _uiState.update { it.copy(email = value, errorMessage = null) }
    }

    fun onPasswordChange(value: String) {
        _uiState.update { it.copy(password = value, errorMessage = null) }
    }

    fun toggleMode() {
        _uiState.update {
            it.copy(
                mode = if (it.mode == AuthMode.SIGN_IN) AuthMode.SIGN_UP else AuthMode.SIGN_IN,
                errorMessage = null,
                infoMessage = null,
            )
        }
    }

    fun consumeMessages() {
        _uiState.update { it.copy(errorMessage = null, infoMessage = null) }
    }

    /**
     * Submits the form. Navigation is not triggered from here: the auth state Flow is the single
     * source of truth, so the nav host reacts to the user appearing rather than to this call
     * returning.
     */
    fun submit() {
        val state = _uiState.value
        if (!state.canSubmit) return

        _uiState.update { it.copy(isSubmitting = true, errorMessage = null, infoMessage = null) }

        viewModelScope.launch {
            val result = when (state.mode) {
                AuthMode.SIGN_IN -> authRepository.signIn(state.email, state.password)
                AuthMode.SIGN_UP -> authRepository.signUp(state.email, state.password)
            }
            applyResult(result)
        }
    }

    /**
     * [activityContext] must come from the composition's Activity, not the application context:
     * Credential Manager renders its sheet over the calling activity.
     */
    fun signInWithGoogle(activityContext: Context) {
        _uiState.update { it.copy(isSubmitting = true, errorMessage = null, infoMessage = null) }

        viewModelScope.launch {
            applyResult(authRepository.signInWithGoogle(activityContext))
        }
    }

    private fun applyResult(result: AppResult<*>) {
        _uiState.update {
            when (result) {
                is AppResult.Success -> it.copy(isSubmitting = false)
                is AppResult.Failure -> it.copy(
                    isSubmitting = false,
                    // Dismissing the credential sheet is a deliberate user action, not a failure
                    // worth showing a message about.
                    errorMessage = if (result.error == AppError.Cancelled) {
                        null
                    } else {
                        result.error.toMessage()
                    },
                )
                AppResult.Loading -> it
            }
        }
    }

    fun sendPasswordReset() {
        val email = _uiState.value.email
        if (email.isBlank() || !email.contains('@')) {
            _uiState.update { it.copy(errorMessage = "Enter your email address first.") }
            return
        }

        _uiState.update { it.copy(isSubmitting = true, errorMessage = null, infoMessage = null) }

        viewModelScope.launch {
            val result = authRepository.sendPasswordReset(email)
            _uiState.update {
                when (result) {
                    is AppResult.Success -> it.copy(
                        isSubmitting = false,
                        // Worded so it does not reveal whether the address is registered.
                        infoMessage = "If that address has an account, a reset link is on its way.",
                    )
                    is AppResult.Failure -> it.copy(
                        isSubmitting = false,
                        errorMessage = result.error.toMessage(),
                    )
                    AppResult.Loading -> it
                }
            }
        }
    }
}

private fun AppError.toMessage(): String = when (this) {
    AppError.InvalidCredentials -> "That email and password combination did not work."
    AppError.EmailAlreadyInUse -> "An account already exists for that email. Try signing in."
    AppError.WeakPassword ->
        "Password is too weak. Use at least ${AuthUiState.MIN_PASSWORD_LENGTH} characters."
    AppError.InvalidEmail -> "That does not look like a valid email address."
    AppError.TooManyAttempts -> "Too many attempts. Wait a moment and try again."
    AppError.NoGoogleAccount -> "No Google account found on this device. Add one in Settings."
    AppError.Cancelled -> "Sign-in cancelled."
    is AppError.Network -> "No connection. Check your network and try again."
    else -> "Something went wrong. Please try again."
}
