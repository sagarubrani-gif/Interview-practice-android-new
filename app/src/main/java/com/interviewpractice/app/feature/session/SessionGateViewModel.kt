package com.interviewpractice.app.feature.session

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.domain.auth.AuthRepository
import com.interviewpractice.app.domain.profile.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Where the user belongs on startup.
 *
 * [UNKNOWN] covers the window before Firebase has restored its persisted session and the stored
 * profile has been read. Navigating during that window would send returning users to the wrong
 * screen, so the nav host waits it out.
 */
enum class SessionState { UNKNOWN, SIGNED_OUT, NEEDS_PROFILE, READY }

/**
 * Hoisted above the nav graph so the startup destination is decided in exactly one place. Screens
 * never navigate on session changes themselves; they change state and let this drive.
 */
@HiltViewModel
class SessionGateViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    profileRepository: ProfileRepository,
) : ViewModel() {

    val sessionState: StateFlow<SessionState> = combine(
        authRepository.currentUser,
        profileRepository.profile,
    ) { user, profile ->
        when {
            user == null -> SessionState.SIGNED_OUT
            profile == null || !profile.isComplete -> SessionState.NEEDS_PROFILE
            else -> SessionState.READY
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SessionState.UNKNOWN,
    )

    fun signOut(activityContext: Context) {
        viewModelScope.launch { authRepository.signOut(activityContext) }
    }
}
