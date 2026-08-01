package com.interviewpractice.app.domain.auth

import android.content.Context
import com.interviewpractice.app.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/**
 * The signed-in account, reduced to what the app actually needs. Deliberately not the provider's
 * user type, so swapping auth backends does not ripple into the UI.
 */
data class AuthUser(
    val uid: String,
    val email: String?,
    val displayName: String?,
    val isEmailVerified: Boolean,
)

/**
 * Authentication boundary. The implementation lives in the data layer; everything above this
 * interface is provider-agnostic.
 */
interface AuthRepository {

    /**
     * Emits the current user, or null when signed out. Emits immediately on collection with the
     * present state, then on every subsequent change.
     */
    val currentUser: Flow<AuthUser?>

    suspend fun signIn(email: String, password: String): AppResult<AuthUser>

    suspend fun signUp(email: String, password: String): AppResult<AuthUser>

    /**
     * Launches the system credential sheet and exchanges the resulting Google ID token for a
     * session.
     *
     * [activityContext] must be an Activity context: Credential Manager renders a system UI over
     * the calling activity and cannot do so from an application context. This is the one place a
     * platform type leaks into the domain layer, and it is unavoidable given the API's shape.
     */
    suspend fun signInWithGoogle(activityContext: Context): AppResult<AuthUser>

    suspend fun sendPasswordReset(email: String): AppResult<Unit>

    suspend fun signOut(activityContext: Context)
}
