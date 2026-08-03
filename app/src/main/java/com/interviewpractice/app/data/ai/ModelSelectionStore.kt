package com.interviewpractice.app.data.ai

import android.content.Context
import com.interviewpractice.app.domain.ai.AiProviderId
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which model id is currently selected per provider.
 *
 * Plain SharedPreferences rather than [ApiKeyStore]'s EncryptedSharedPreferences: a model id like
 * "gpt-4o-mini" carries no sensitive information, so the encryption overhead buys nothing here.
 * Synchronous like [ApiKeyStore], for the same reason: [ProviderModelDefaults] reads it from
 * inside [DefaultAiOrchestrator]'s flow builder, where a DataStore round trip would be needless
 * latency on every single message.
 */
@Singleton
class ModelSelectionStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("ai_model_selection", Context.MODE_PRIVATE)

    fun getSelectedModel(provider: AiProviderId): String? = prefs.getString(provider.name, null)

    fun setSelectedModel(provider: AiProviderId, modelId: String) {
        prefs.edit().putString(provider.name, modelId).apply()
    }
}
