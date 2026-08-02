package com.interviewpractice.app.domain.interviewsetup

import com.interviewpractice.app.core.common.AppResult
import kotlinx.coroutines.flow.Flow

/**
 * Storage boundary for interview setup defaults. Like [ProfileRepository][com.interviewpractice.app.domain.profile.ProfileRepository],
 * the signed-in user is resolved internally rather than passed in, so callers never have to know
 * that setup is stored per account.
 */
interface InterviewSetupRepository {

    /**
     * The signed-in user's stored setup, or defaults when nobody has saved one yet. Unlike the
     * profile, this never emits null while signed in — there is no "incomplete" state for setup
     * defaults, since every field already has a sensible value.
     */
    val setup: Flow<InterviewSetup>

    suspend fun save(setup: InterviewSetup): AppResult<Unit>
}
