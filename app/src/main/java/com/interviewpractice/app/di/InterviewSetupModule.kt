package com.interviewpractice.app.di

import com.interviewpractice.app.data.interviewsetup.DataStoreInterviewSetupRepository
import com.interviewpractice.app.domain.interviewsetup.InterviewSetupRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class InterviewSetupModule {

    @Binds
    @Singleton
    abstract fun bindInterviewSetupRepository(
        impl: DataStoreInterviewSetupRepository,
    ): InterviewSetupRepository
}
