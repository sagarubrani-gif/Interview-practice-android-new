package com.interviewpractice.app.data.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.auth.AuthRepository
import com.interviewpractice.app.domain.auth.AuthUser
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

@Singleton
class FirebaseAuthRepository @Inject constructor(
    private val auth: FirebaseAuth,
) : AuthRepository {

    /**
     * Bridges Firebase's listener API to a Flow. [callbackFlow] is used rather than polling so the
     * UI reacts to token expiry and sign-out from any source, not just calls made through this
     * class. The listener fires once on registration, which gives collectors the current state
     * immediately.
     */
    override val currentUser: Flow<AuthUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            trySend(firebaseAuth.currentUser?.toAuthUser())
        }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    override suspend fun signIn(email: String, password: String): AppResult<AuthUser> = runAuth {
        val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
        requireNotNull(result.user) { "Sign-in succeeded but returned no user" }.toAuthUser()
    }

    override suspend fun signUp(email: String, password: String): AppResult<AuthUser> = runAuth {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val user = requireNotNull(result.user) { "Sign-up succeeded but returned no user" }
        // Best effort: a failure to dispatch the verification mail should not fail the sign-up,
        // since the account already exists at this point.
        runCatching { user.sendEmailVerification().await() }
        user.toAuthUser()
    }

    override suspend fun sendPasswordReset(email: String): AppResult<Unit> = runAuth {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    override fun signOut() {
        auth.signOut()
    }

    /**
     * Runs a Firebase call and maps its exceptions onto [AppError]. Provider exception types are
     * confined to this file so nothing above the data layer has to know about Firebase.
     */
    private inline fun <T> runAuth(block: () -> T): AppResult<T> = try {
        AppResult.Success(block())
    } catch (e: FirebaseAuthWeakPasswordException) {
        AppResult.Failure(AppError.WeakPassword)
    } catch (e: FirebaseAuthUserCollisionException) {
        AppResult.Failure(AppError.EmailAlreadyInUse)
    } catch (e: FirebaseAuthInvalidUserException) {
        // Disabled or deleted account. Reported as invalid credentials rather than "no such
        // user", which would let an attacker enumerate registered addresses.
        AppResult.Failure(AppError.InvalidCredentials)
    } catch (e: FirebaseAuthInvalidCredentialsException) {
        // Firebase uses this for both a malformed address and a wrong password.
        val malformedEmail = e.errorCode == "ERROR_INVALID_EMAIL"
        AppResult.Failure(if (malformedEmail) AppError.InvalidEmail else AppError.InvalidCredentials)
    } catch (e: FirebaseTooManyRequestsException) {
        AppResult.Failure(AppError.TooManyAttempts)
    } catch (e: FirebaseNetworkException) {
        AppResult.Failure(AppError.Network(e))
    } catch (e: Exception) {
        AppResult.Failure(AppError.Unknown(e))
    }
}

private fun FirebaseUser.toAuthUser() = AuthUser(
    uid = uid,
    email = email,
    displayName = displayName,
    isEmailVerified = isEmailVerified,
)
