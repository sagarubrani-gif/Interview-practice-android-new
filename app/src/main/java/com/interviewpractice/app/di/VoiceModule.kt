package com.interviewpractice.app.di

import com.interviewpractice.app.data.voice.DefaultPracticeSessionEngine
import com.interviewpractice.app.data.voice.PlatformSpeechRecognizer
import com.interviewpractice.app.domain.voice.LiveSpeechRecognizer
import com.interviewpractice.app.domain.voice.PracticeSessionEngine
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Voice pipeline bindings.
 *
 * The on-device stack (AudioRecord capture, Vosk, ECAPA speaker embedding) was removed in favour
 * of the platform speech recogniser — see ADR-010 in ARCHITECTURE.md. Nothing here downloads a
 * model any more, which also means practice sessions start immediately rather than after a 65 MB
 * first-run download.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class VoiceModule {

    @Binds
    @Singleton
    abstract fun bindLiveSpeechRecognizer(impl: PlatformSpeechRecognizer): LiveSpeechRecognizer

    @Binds
    @Singleton
    abstract fun bindPracticeSessionEngine(impl: DefaultPracticeSessionEngine): PracticeSessionEngine
}
