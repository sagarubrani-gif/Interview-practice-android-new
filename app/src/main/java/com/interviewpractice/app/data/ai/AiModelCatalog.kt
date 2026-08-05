package com.interviewpractice.app.data.ai

import com.interviewpractice.app.domain.ai.AiModel
import com.interviewpractice.app.domain.ai.AiProviderId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Known-good models per provider.
 *
 * Serves two purposes. It is the fallback list when a provider's own catalogue cannot be fetched,
 * and it is the *recommended* set used to sort the fetched list — a live account can offer dozens
 * of models, most of which are unsuitable (open-weights variants, preview snapshots, models
 * without streaming support), and asking someone to test them one by one is not reasonable.
 *
 * These ids are carried over from the earlier working prototype of this app, where they were
 * verified against real keys.
 */
@Singleton
class AiModelCatalog @Inject constructor() {

    fun availableModels(provider: AiProviderId): List<AiModel> = when (provider) {
        AiProviderId.OPENAI -> listOf(
            AiModel("gpt-4o", "GPT-4o"),
            AiModel("gpt-4o-mini", "GPT-4o mini"),
        )
        AiProviderId.CLAUDE -> listOf(
            AiModel("claude-sonnet-5", "Claude Sonnet 5"),
            AiModel("claude-haiku-4-5", "Claude Haiku 4.5"),
        )
        AiProviderId.GEMINI -> listOf(
            AiModel("gemini-3.1-flash-lite", "Gemini 3.1 Flash Lite"),
        )
    }

    fun defaultModel(provider: AiProviderId): AiModel = availableModels(provider).first()

    /** Model ids known to work for chat in this app, in preference order. */
    fun recommendedIds(provider: AiProviderId): List<String> =
        availableModels(provider).map { it.id }

    /**
     * Puts recommended models first so the selector opens on something that works.
     *
     * Also demotes model families that are served through the same API but are not general chat
     * models — Gemma is open-weights and does not support the same request features, which is a
     * confusing failure when picked from a list that otherwise looks uniform.
     */
    fun sortForDisplay(provider: AiProviderId, models: List<AiModel>): List<AiModel> {
        val recommended = recommendedIds(provider)
        return models.sortedWith(
            compareBy(
                { model -> recommended.indexOf(model.id).takeIf { it >= 0 } ?: Int.MAX_VALUE },
                { model -> if (isLikelyUnsupported(model.id)) 1 else 0 },
                { model -> model.id },
            ),
        )
    }

    /** Families served through the same endpoint that are not reliable chat completions here. */
    fun isLikelyUnsupported(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return listOf("gemma", "embedding", "aqa", "imagen", "veo", "tts")
            .any { lower.contains(it) }
    }
}
