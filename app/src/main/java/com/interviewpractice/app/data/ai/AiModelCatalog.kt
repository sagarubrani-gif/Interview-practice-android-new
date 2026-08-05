package com.interviewpractice.app.data.ai

import com.interviewpractice.app.domain.ai.AiModel
import com.interviewpractice.app.domain.ai.AiProviderId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fallback model list, used only when a provider's own model list cannot be fetched (no key yet,
 * or the network is down).
 *
 * These are a starting point, not the source of truth. Providers retire model ids on their own
 * schedule, and a hardcoded list that has gone stale fails as an HTTP 404 that reads like an auth
 * error — which is exactly the bug this indirection exists to avoid. The live list from
 * [com.interviewpractice.app.domain.ai.AiProvider.listModels] always takes precedence.
 */
@Singleton
class AiModelCatalog @Inject constructor() {

    fun availableModels(provider: AiProviderId): List<AiModel> = when (provider) {
        AiProviderId.OPENAI -> listOf(
            AiModel("gpt-4o-mini", "GPT-4o mini"),
            AiModel("gpt-4o", "GPT-4o"),
        )
        AiProviderId.CLAUDE -> listOf(
            AiModel("claude-haiku-4-5", "Claude Haiku 4.5"),
            AiModel("claude-sonnet-5", "Claude Sonnet 5"),
            AiModel("claude-opus-5", "Claude Opus 5"),
        )
        AiProviderId.GEMINI -> listOf(
            AiModel("gemini-2.0-flash", "Gemini 2.0 Flash"),
        )
    }

    fun defaultModel(provider: AiProviderId): AiModel = availableModels(provider).first()
}
