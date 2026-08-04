package com.interviewpractice.app.di

import com.interviewpractice.app.data.voice.DefaultSpeakerEnroller
import com.interviewpractice.app.data.voice.EcapaSpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerEnroller
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SpeakerModule {

    @Binds
    @Singleton
    abstract fun bindSpeakerEmbedder(impl: EcapaSpeakerEmbedder): SpeakerEmbedder

    @Binds
    @Singleton
    abstract fun bindSpeakerEnroller(impl: DefaultSpeakerEnroller): SpeakerEnroller
}
