package com.interviewpractice.app.feature.aisettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.data.ai.AiModelCatalog
import com.interviewpractice.app.data.ai.ApiKeyStore
import com.interviewpractice.app.data.ai.ModelSelectionStore
import com.interviewpractice.app.domain.ai.AiModel
import com.interviewpractice.app.domain.ai.AiProvider
import com.interviewpractice.app.domain.ai.AiProviderId
import com.interviewpractice.app.domain.ai.ProviderConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Result of the last connection test for a provider. Shown next to the model selector so a key
 * that has been added but does not actually work is visibly different from one that has been
 * verified.
 */
sealed interface ConnectionStatus {
    data object Untested : ConnectionStatus
    data object Testing : ConnectionStatus
    data object Ok : ConnectionStatus
    data class Failed(val message: String) : ConnectionStatus
}

data class AiSettingsUiState(
    val keyInputs: Map<AiProviderId, String> = AiProviderId.entries.associateWith { "" },
    val configured: Set<AiProviderId> = emptySet(),
    val availableModels: Map<AiProviderId, List<AiModel>> = emptyMap(),
    val recommendedIds: Map<AiProviderId, List<String>> = emptyMap(),
    val loadingModels: Set<AiProviderId> = emptySet(),
    val selectedModel: Map<AiProviderId, String> = emptyMap(),
    val connectionStatus: Map<AiProviderId, ConnectionStatus> = emptyMap(),
    val savedMessage: String? = null,
)

/**
 * API keys never pass through DataStore or any repository that touches Firestore or logs —
 * [ApiKeyStore] is called directly, which is the one exception to this app's usual
 * repository-interface pattern, made deliberately so a key can never accidentally end up on a
 * lower-security storage path by being routed through a more general abstraction.
 */
@HiltViewModel
class AiSettingsViewModel @Inject constructor(
    private val apiKeyStore: ApiKeyStore,
    private val modelSelectionStore: ModelSelectionStore,
    private val catalog: AiModelCatalog,
    private val providers: Map<AiProviderId, @JvmSuppressWildcards AiProvider>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AiSettingsUiState(
            configured = apiKeyStore.configuredProviders(),
            availableModels = AiProviderId.entries.associateWith { catalog.availableModels(it) },
            recommendedIds = AiProviderId.entries.associateWith { catalog.recommendedIds(it) },
            selectedModel = AiProviderId.entries.associateWith { provider ->
                modelSelectionStore.getSelectedModel(provider) ?: catalog.defaultModel(provider).id
            },
        ),
    )
    val uiState: StateFlow<AiSettingsUiState> = _uiState.asStateFlow()

    init {
        // Refresh from the providers themselves for any key already stored, so the selector shows
        // what the account can actually use rather than a list baked in at build time.
        apiKeyStore.configuredProviders().forEach { refreshModels(it) }
    }

    fun onKeyInputChange(provider: AiProviderId, value: String) {
        _uiState.update {
            it.copy(keyInputs = it.keyInputs + (provider to value), savedMessage = null)
        }
    }

    fun saveKey(provider: AiProviderId) {
        val value = _uiState.value.keyInputs[provider].orEmpty()
        if (value.isBlank()) return

        apiKeyStore.setKey(provider, value)
        _uiState.update {
            it.copy(
                keyInputs = it.keyInputs + (provider to ""),
                configured = apiKeyStore.configuredProviders(),
                // A new key invalidates whatever the last test found against the old one.
                connectionStatus = it.connectionStatus - provider,
                savedMessage = "${provider.displayName} key saved.",
            )
        }

        refreshModels(provider)
    }

    fun clearKey(provider: AiProviderId) {
        apiKeyStore.clearKey(provider)
        _uiState.update {
            it.copy(
                configured = apiKeyStore.configuredProviders(),
                connectionStatus = it.connectionStatus - provider,
                availableModels = it.availableModels + (provider to catalog.availableModels(provider)),
                savedMessage = "${provider.displayName} key removed.",
            )
        }
    }

    /**
     * Asks the provider which models this key can use.
     *
     * On failure the built-in fallback list is kept rather than clearing the selector, so a
     * temporary network problem does not leave the user with nothing to pick.
     */
    fun refreshModels(provider: AiProviderId) {
        val apiKey = apiKeyStore.getKey(provider) ?: return
        val impl = providers[provider] ?: return

        _uiState.update { it.copy(loadingModels = it.loadingModels + provider) }

        viewModelScope.launch {
            val result = impl.listModels(apiKey)
            _uiState.update { state ->
                val fetched = (result as? AppResult.Success)?.data?.takeIf { it.isNotEmpty() }
                val models = catalog.sortForDisplay(
                    provider,
                    fetched ?: state.availableModels[provider] ?: catalog.availableModels(provider),
                )

                // If the stored selection is no longer offered, fall back to the first model the
                // provider actually reports. This is what stops a retired model id sitting in
                // storage and failing every request with a 404.
                val currentSelection = state.selectedModel[provider]
                val validSelection = models.firstOrNull { it.id == currentSelection }?.id
                    ?: models.firstOrNull()?.id

                if (validSelection != null && validSelection != currentSelection) {
                    modelSelectionStore.setSelectedModel(provider, validSelection)
                }

                state.copy(
                    availableModels = state.availableModels + (provider to models),
                    loadingModels = state.loadingModels - provider,
                    selectedModel = if (validSelection != null) {
                        state.selectedModel + (provider to validSelection)
                    } else {
                        state.selectedModel
                    },
                )
            }
        }
    }

    fun onModelSelected(provider: AiProviderId, modelId: String) {
        modelSelectionStore.setSelectedModel(provider, modelId)
        _uiState.update {
            it.copy(
                selectedModel = it.selectedModel + (provider to modelId),
                // The last test result was for the previous model; it no longer applies.
                connectionStatus = it.connectionStatus - provider,
            )
        }
    }

    fun testConnection(provider: AiProviderId) {
        val apiKey = apiKeyStore.getKey(provider) ?: return
        val model = _uiState.value.selectedModel[provider]
            ?: catalog.defaultModel(provider).id
        val impl = providers[provider] ?: return

        _uiState.update {
            it.copy(connectionStatus = it.connectionStatus + (provider to ConnectionStatus.Testing))
        }

        viewModelScope.launch {
            val result = impl.testConnection(ProviderConfig(provider, apiKey, model))
            _uiState.update {
                val status = when (result) {
                    is AppResult.Success -> ConnectionStatus.Ok
                    is AppResult.Failure -> ConnectionStatus.Failed(result.error.toTestMessage(model))
                    AppResult.Loading -> ConnectionStatus.Testing
                }
                it.copy(connectionStatus = it.connectionStatus + (provider to status))
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(savedMessage = null) }
    }

    /**
     * Messages name the actual cause rather than defaulting to "check your key", and prefer the
     * provider's own wording where there is any — a status code alone cannot distinguish a
     * retired model from an exhausted quota.
     */
    private fun AppError.toTestMessage(model: String): String = when (this) {
        AppError.Unauthorized -> "Key was rejected"
        is AppError.RateLimited -> detail ?: "Rate limited, try again shortly"
        is AppError.Http -> detail ?: when (code) {
            404 -> "Model \"$model\" not available for this key"
            else -> "Request failed (HTTP $code)"
        }
        is AppError.Network -> "No connection"
        else -> "Connection failed"
    }
}
