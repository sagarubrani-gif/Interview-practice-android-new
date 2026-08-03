package com.interviewpractice.app.di

import com.interviewpractice.app.data.voice.EcapaSpeakerEmbedder
import com.interviewpractice.app.domain.voice.SpeakerEmbedder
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
}
