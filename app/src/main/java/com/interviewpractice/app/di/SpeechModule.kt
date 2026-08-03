package com.interviewpractice.app.di

import com.interviewpractice.app.data.voice.VoskModelManager
import com.interviewpractice.app.data.voice.VoskSpeechRecognitionEngine
import com.interviewpractice.app.domain.voice.SpeechModelManager
import com.interviewpractice.app.domain.voice.SpeechRecognitionEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SpeechModule {

    @Binds
    @Singleton
    abstract fun bindSpeechModelManager(impl: VoskModelManager): SpeechModelManager

    @Binds
    @Singleton
    abstract fun bindSpeechRecognitionEngine(impl: VoskSpeechRecognitionEngine): SpeechRecognitionEngine
}
