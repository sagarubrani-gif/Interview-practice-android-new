package com.interviewpractice.app.data.ai

import com.interviewpractice.app.domain.ai.AiModel
import com.interviewpractice.app.domain.ai.AiProviderId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which models are selectable per provider, shown in the AI settings model selector. Curated to
 * current fast/general chat-completion models rather than every model each vendor publishes:
 * older, vision-only, or embedding models are not relevant to generating interview answers.
 *
 * The list here is what makes "only show models for a provider I've added a key for" possible on
 * the settings screen — the screen filters [availableModels] to providers with a configured key,
 * it never shows all nine at once.
 */
@Singleton
class AiModelCatalog @Inject constructor() {

    fun availableModels(provider: AiProviderId): List<AiModel> = when (provider) {
        AiProviderId.OPENAI -> listOf(
            AiModel("gpt-4o-mini", "GPT-4o mini"),
            AiModel("gpt-4o", "GPT-4o"),
            AiModel("gpt-4.1-mini", "GPT-4.1 mini"),
        )
        AiProviderId.CLAUDE -> listOf(
            AiModel("claude-3-5-haiku-20241022", "Claude 3.5 Haiku"),
            AiModel("claude-3-5-sonnet-20241022", "Claude 3.5 Sonnet"),
        )
        AiProviderId.GEMINI -> listOf(
            AiModel("gemini-2.0-flash", "Gemini 2.0 Flash"),
            AiModel("gemini-1.5-pro", "Gemini 1.5 Pro"),
        )
    }

    fun defaultModel(provider: AiProviderId): AiModel = availableModels(provider).first()
}
