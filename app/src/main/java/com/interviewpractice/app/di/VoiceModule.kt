package com.interviewpractice.app.di

import com.interviewpractice.app.data.voice.AudioRecordCaptureSource
import com.interviewpractice.app.data.voice.DefaultPracticeSessionEngine
import com.interviewpractice.app.domain.voice.AudioCaptureSource
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class VoiceModule {

    @Binds
    @Singleton
    abstract fun bindAudioCaptureSource(impl: AudioRecordCaptureSource): AudioCaptureSource

    @Binds
    @Singleton
    abstract fun bindPracticeSessionEngine(impl: DefaultPracticeSessionEngine): PracticeSessionEngine
}
