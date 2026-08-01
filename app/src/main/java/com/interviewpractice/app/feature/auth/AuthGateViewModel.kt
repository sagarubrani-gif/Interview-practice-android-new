package com.interviewpractice.app.feature.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.domain.auth.AuthRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Whether anyone is signed in. [UNKNOWN] covers the window before Firebase has restored its
 * persisted session, during which navigating either way would be wrong.
 */
enum class AuthState { UNKNOWN, SIGNED_IN, SIGNED_OUT }

/**
 * Hoisted above the nav graph so session state is decided in exactly one place. Screens never
 * navigate on auth themselves; they change state and let this drive.
 */
@HiltViewModel
class AuthGateViewModel @Inject constructor(
    private val authRepository: AuthRepository,
) : ViewModel() {

    val authState: StateFlow<AuthState> = authRepository.currentUser
        .map { if (it == null) AuthState.SIGNED_OUT else AuthState.SIGNED_IN }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AuthState.UNKNOWN,
        )

    fun signOut(activityContext: Context) {
        viewModelScope.launch { authRepository.signOut(activityContext) }
    }
}
