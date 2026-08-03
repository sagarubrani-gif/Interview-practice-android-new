package com.interviewpractice.app.data.ai

import com.interviewpractice.app.domain.ai.AiProviderId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves which model id to actually call for a provider: the user's selection from
 * [ModelSelectionStore] if one has been made, otherwise [AiModelCatalog]'s default. The one place
 * these two are combined, so [DefaultAiOrchestrator] and the AI settings screen never duplicate
 * the fallback logic.
 */
@Singleton
class ProviderModelDefaults @Inject constructor(
    private val catalog: AiModelCatalog,
    private val selectionStore: ModelSelectionStore,
) {
    fun modelFor(provider: AiProviderId): String =
        selectionStore.getSelectedModel(provider) ?: catalog.defaultModel(provider).id
}
