package com.interviewpractice.app.data.interviewsetup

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
import com.interviewpractice.app.domain.interviewsetup.InterviewSetup
import com.interviewpractice.app.domain.interviewsetup.InterviewSetupRepository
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

// A distinct DataStore file from user_profile: setup changes far more often than the profile, and
// keeping them separate means writing one never re-triggers a read of the other's flow.
private val Context.interviewSetupDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "interview_setup",
)

/**
 * Interview setup storage backed by Preferences DataStore, one JSON blob per user, same pattern as
 * [com.interviewpractice.app.data.profile.DataStoreProfileRepository].
 */
@Singleton
class DataStoreInterviewSetupRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
    private val json: Json,
) : InterviewSetupRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    override val setup: Flow<InterviewSetup> = authRepository.currentUser
        .flatMapLatest { user ->
            if (user == null) {
                flowOf(InterviewSetup())
            } else {
                context.interviewSetupDataStore.data
                    .catch { cause ->
                        if (cause is IOException) emit(emptyPreferences()) else throw cause
                    }
                    .map { preferences -> preferences.decodeSetup(user.uid) }
            }
        }

    override suspend fun save(setup: InterviewSetup): AppResult<Unit> {
        val uid = authRepository.currentUser.first()?.uid
            ?: return AppResult.Failure(AppError.Unauthorized)

        return try {
            val encoded = json.encodeToString(InterviewSetup.serializer(), setup.normalised())
            context.interviewSetupDataStore.edit { preferences -> preferences[key(uid)] = encoded }
            AppResult.Success(Unit)
        } catch (e: IOException) {
            AppResult.Failure(AppError.Unknown(e))
        } catch (e: SerializationException) {
            AppResult.Failure(AppError.Serialization(e))
        }
    }

    private fun Preferences.decodeSetup(uid: String): InterviewSetup {
        val stored = this[key(uid)] ?: return InterviewSetup()
        return try {
            json.decodeFromString(InterviewSetup.serializer(), stored)
        } catch (e: SerializationException) {
            InterviewSetup()
        }
    }

    private companion object {
        fun key(uid: String) = stringPreferencesKey("setup.$uid")
    }
}
