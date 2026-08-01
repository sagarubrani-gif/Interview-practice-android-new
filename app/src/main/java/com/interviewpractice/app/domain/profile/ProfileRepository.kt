package com.interviewpractice.app.domain.profile

import com.interviewpractice.app.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/**
 * Storage boundary for the user's profile.
 *
 * The signed-in user is resolved internally rather than being passed in by callers, so no screen
 * has to know that profiles are stored per account.
 */
interface ProfileRepository {

    /**
     * The signed-in user's profile, or null when nobody is signed in. Does not emit until the
     * stored profile has actually been read, so collectors never briefly observe a blank profile
     * for a user who has one.
     */
    val profile: Flow<UserProfile?>

    suspend fun save(profile: UserProfile): AppResult<Unit>
}
