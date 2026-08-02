package com.interviewpractice.app.data.profile

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.auth.AuthRepository
import com.interviewpractice.app.domain.profile.ProfileRepository
import com.interviewpractice.app.domain.profile.UserProfile
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

// The delegate must be created exactly once per file name per process; a second instance for the
// same file throws at runtime. Declared at the top level here rather than in a Hilt module for
// that reason.
private val Context.profileDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_profile",
)

/**
 * Profile storage backed by Preferences DataStore.
 *
 * DataStore rather than Room: a profile is a single record per user with no queries, no relations
 * and no history. Room earns its place for practice sessions, where those all apply.
 *
 * The whole profile is stored as one JSON blob rather than a key per field. Adding a field then
 * means adding it to [UserProfile] with a default and nothing else — the read and write paths
 * never change. Keys are namespaced by Firebase uid so signing into a different account on the
 * same device does not surface the previous user's details.
 */
@Singleton
class DataStoreProfileRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val json: Json,
) : ProfileRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    override val profile: Flow<UserProfile?> = authRepository.currentUser
        .flatMapLatest { user ->
            if (user == null) {
                flowOf(null)
            } else {
                context.profileDataStore.data
                    // A corrupted or unreadable file should present as an empty profile rather
                    // than tearing down the flow and leaving the UI stuck on the splash.
                    .catch { cause ->
                        if (cause is IOException) emit(emptyPreferences()) else throw cause
                    }
                    .map { preferences -> preferences.decodeProfile(user.uid) }
            }
        }

    override suspend fun save(profile: UserProfile): AppResult<Unit> {
        val uid = authRepository.currentUser.first()?.uid
            ?: return AppResult.Failure(AppError.Unauthorized)

        return try {
            // Explicit .serializer() rather than the reified encodeToString extension: it avoids
            // an import ambiguity that varies between kotlinx.serialization versions.
            val encoded = json.encodeToString(UserProfile.serializer(), profile.normalised())
            context.profileDataStore.edit { preferences -> preferences[key(uid)] = encoded }
            AppResult.Success(Unit)
        } catch (e: IOException) {
            AppResult.Failure(AppError.Unknown(e))
        } catch (e: SerializationException) {
            AppResult.Failure(AppError.Serialization(e))
        }
    }

    /**
     * Storing one blob means a decode failure costs the whole profile rather than a single field,
     * so it is handled explicitly: fall back to an empty profile, which routes the user back
     * through setup instead of crashing or hanging.
     */
    private fun Preferences.decodeProfile(uid: String): UserProfile {
        val stored = this[key(uid)] ?: return UserProfile()
        return try {
            json.decodeFromString(UserProfile.serializer(), stored)
        } catch (e: SerializationException) {
            UserProfile()
        }
    }

    private companion object {
        fun key(uid: String) = stringPreferencesKey("profile.$uid")
    }
}
