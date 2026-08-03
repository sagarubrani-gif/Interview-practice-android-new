package com.interviewpractice.app.feature.aisettings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.data.ai.AiModelCatalog
import com.interviewpractice.app.data.ai.ApiKeyStore
import com.interviewpractice.app.data.ai.ModelSelectionStore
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
 * Result of the last connection test for a provider. Shown as a status indicator next to the
 * model selector, per the request that added a key without a working model should be visibly
 * distinguishable from a key that has been verified.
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
    val catalog: AiModelCatalog,
    private val providers: Map<AiProviderId, @JvmSuppressWildcards AiProvider>,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AiSettingsUiState(
            configured = apiKeyStore.configuredProviders(),
            selectedModel = AiProviderId.entries.associateWith { provider ->
                modelSelectionStore.getSelectedModel(provider) ?: catalog.defaultModel(provider).id
            },
        ),
    )
    val uiState: StateFlow<AiSettingsUiState> = _uiState.asStateFlow()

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
    }

    fun clearKey(provider: AiProviderId) {
        apiKeyStore.clearKey(provider)
        _uiState.update {
            it.copy(
                configured = apiKeyStore.configuredProviders(),
                connectionStatus = it.connectionStatus - provider,
                savedMessage = "${provider.displayName} key removed.",
            )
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
        val model = _uiState.value.selectedModel[provider] ?: catalog.defaultModel(provider).id
        val impl = providers[provider] ?: return

        _uiState.update {
            it.copy(connectionStatus = it.connectionStatus + (provider to ConnectionStatus.Testing))
        }

        viewModelScope.launch {
            val result = impl.testConnection(ProviderConfig(provider, apiKey, model))
            _uiState.update {
                val status = when (result) {
                    is AppResult.Success -> ConnectionStatus.Ok
                    is AppResult.Failure -> ConnectionStatus.Failed(result.error.toTestMessage())
                    AppResult.Loading -> ConnectionStatus.Testing
                }
                it.copy(connectionStatus = it.connectionStatus + (provider to status))
            }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(savedMessage = null) }
    }

    private fun AppError.toTestMessage(): String = when (this) {
        AppError.Unauthorized -> "Key was rejected"
        is AppError.RateLimited -> "Rate limited, try again shortly"
        is AppError.Http -> "Model or request rejected (${code})"
        is AppError.Network -> "No connection"
        else -> "Connection failed"
    }
}
