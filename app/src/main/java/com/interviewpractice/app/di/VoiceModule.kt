package com.interviewpractice.app.di

import com.interviewpractice.app.data.voice.AudioRecordCaptureSource
import com.interviewpractice.app.domain.voice.AudioCaptureSource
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
}
