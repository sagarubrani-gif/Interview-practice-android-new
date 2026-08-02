package com.interviewpractice.app.feature.aisettings

import androidx.lifecycle.ViewModel
import com.interviewpractice.app.data.ai.ApiKeyStore
import com.interviewpractice.app.domain.ai.AiProviderId
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class AiSettingsUiState(
    val keyInputs: Map<AiProviderId, String> = AiProviderId.entries.associateWith { "" },
    val configured: Set<AiProviderId> = emptySet(),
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
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiSettingsUiState(configured = apiKeyStore.configuredProviders()))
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
                savedMessage = "${provider.displayName} key saved.",
            )
        }
    }

    fun clearKey(provider: AiProviderId) {
        apiKeyStore.clearKey(provider)
        _uiState.update {
            it.copy(
                configured = apiKeyStore.configuredProviders(),
                savedMessage = "${provider.displayName} key removed.",
            )
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(savedMessage = null) }
    }
}
