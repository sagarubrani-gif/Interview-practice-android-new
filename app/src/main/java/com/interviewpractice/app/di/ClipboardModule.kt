package com.interviewpractice.app.di

import com.interviewpractice.app.data.clipboard.FirestoreClipboardRepository
import com.interviewpractice.app.domain.clipboard.ClipboardRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ClipboardModule {

    @Binds
    @Singleton
    abstract fun bindClipboardRepository(impl: FirestoreClipboardRepository): ClipboardRepository
}
