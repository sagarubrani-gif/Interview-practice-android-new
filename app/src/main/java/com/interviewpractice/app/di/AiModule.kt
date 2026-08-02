package com.interviewpractice.app.di

import com.interviewpractice.app.data.ai.ClaudeProvider
import com.interviewpractice.app.data.ai.DefaultAiOrchestrator
import com.interviewpractice.app.data.ai.GeminiProvider
import com.interviewpractice.app.data.ai.OpenAiProvider
import com.interviewpractice.app.domain.ai.AiOrchestrator
import com.interviewpractice.app.domain.ai.AiProvider
import com.interviewpractice.app.domain.ai.AiProviderId
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import javax.inject.Singleton

/**
 * Registers each [AiProvider] implementation into a `Map<AiProviderId, AiProvider>`, which
 * [DefaultAiOrchestrator] receives as a single injected map rather than three separate
 * constructor parameters.
 *
 * This is the one file a fourth provider touches: implement [AiProvider], add a three-line
 * `@Binds` method below keyed to a new [AiProviderId] entry. Nothing else in the app changes.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class AiModule {

    @Binds
    @Singleton
    abstract fun bindAiOrchestrator(impl: DefaultAiOrchestrator): AiOrchestrator

    @Binds
    @IntoMap
    @AiProviderKey(AiProviderId.OPENAI)
    abstract fun bindOpenAiProvider(impl: OpenAiProvider): AiProvider

    @Binds
    @IntoMap
    @AiProviderKey(AiProviderId.CLAUDE)
    abstract fun bindClaudeProvider(impl: ClaudeProvider): AiProvider

    @Binds
    @IntoMap
    @AiProviderKey(AiProviderId.GEMINI)
    abstract fun bindGeminiProvider(impl: GeminiProvider): AiProvider
}
