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
import com.interviewpractice.app.domain.profile.InterviewLevel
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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest

private val Context.profileDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "user_profile",
)

/**
 * Profile storage backed by Preferences DataStore.
 *
 * DataStore rather than Room: a profile is a single record per user with no queries, no relations
 * and no history. Room earns its place for practice sessions, where those all apply.
 *
 * Keys are namespaced by Firebase uid so that signing out and into a different account on the same
 * device does not surface the previous user's details.
 */
@Singleton
class DataStoreProfileRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authRepository: AuthRepository,
) : ProfileRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    override val profile: Flow<UserProfile?> = authRepository.currentUser
        .flatMapLatest { user ->
            if (user == null) {
                flowOf(null)
            } else {
                context.profileDataStore.data
                    // A corrupted or unreadable file should present as an empty profile rather
                    // than tearing down the flow and leaving the UI stuck.
                    .catch { cause ->
                        if (cause is IOException) emit(emptyPreferences()) else throw cause
                    }
                    .map { preferences -> preferences.readProfile(user.uid) }
            }
        }

    override suspend fun save(profile: UserProfile): AppResult<Unit> {
        val uid = authRepository.currentUser.first()?.uid
            ?: return AppResult.Failure(AppError.Unauthorized)

        return try {
            context.profileDataStore.edit { preferences ->
                preferences[key(uid, FULL_NAME)] = profile.fullName.trim()
                preferences[key(uid, CURRENT_ROLE)] = profile.currentRole.trim()
                preferences[key(uid, COMPANY)] = profile.company.trim()
                preferences[key(uid, EXPERIENCE)] = profile.yearsOfExperience.trim()
                preferences[key(uid, SKILLS)] = profile.skills.trim()
                preferences[key(uid, EDUCATION)] = profile.education.trim()
                preferences[key(uid, TARGET_ROLE)] = profile.targetRole.trim()
                preferences[key(uid, LEVEL)] = profile.interviewLevel.name
                preferences[key(uid, LANGUAGE)] = profile.preferredLanguage.trim()
                preferences[key(uid, NOTES)] = profile.additionalNotes.trim()
            }
            AppResult.Success(Unit)
        } catch (e: IOException) {
            AppResult.Failure(AppError.Unknown(e))
        }
    }

    private fun Preferences.readProfile(uid: String) = UserProfile(
        fullName = this[key(uid, FULL_NAME)].orEmpty(),
        currentRole = this[key(uid, CURRENT_ROLE)].orEmpty(),
        company = this[key(uid, COMPANY)].orEmpty(),
        yearsOfExperience = this[key(uid, EXPERIENCE)].orEmpty(),
        skills = this[key(uid, SKILLS)].orEmpty(),
        education = this[key(uid, EDUCATION)].orEmpty(),
        targetRole = this[key(uid, TARGET_ROLE)].orEmpty(),
        interviewLevel = this[key(uid, LEVEL)]
            ?.let { stored -> InterviewLevel.entries.firstOrNull { it.name == stored } }
            ?: InterviewLevel.MID,
        preferredLanguage = this[key(uid, LANGUAGE)] ?: "English",
        additionalNotes = this[key(uid, NOTES)].orEmpty(),
    )

    private companion object {
        const val FULL_NAME = "full_name"
        const val CURRENT_ROLE = "current_role"
        const val COMPANY = "company"
        const val EXPERIENCE = "experience"
        const val SKILLS = "skills"
        const val EDUCATION = "education"
        const val TARGET_ROLE = "target_role"
        const val LEVEL = "interview_level"
        const val LANGUAGE = "language"
        const val NOTES = "notes"

        fun key(uid: String, field: String) = stringPreferencesKey("$uid.$field")
    }
}
