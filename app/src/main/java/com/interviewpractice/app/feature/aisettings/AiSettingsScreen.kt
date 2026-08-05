package com.interviewpractice.app.feature.aisettings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Error
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.interviewpractice.app.core.designsystem.Spacing
import com.interviewpractice.app.domain.ai.AiModel
import com.interviewpractice.app.domain.ai.AiProviderId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiSettingsScreen(
    onBack: () -> Unit = {},
    viewModel: AiSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.savedMessage) {
        state.savedMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("AI providers", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                text = "Add a key for at least one provider to generate answers. If a provider " +
                    "is unavailable, practice sessions automatically fall back to the next " +
                    "configured one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )

            AiProviderId.entries.forEach { provider ->
                ProviderCard(
                    provider = provider,
                    isConfigured = provider in state.configured,
                    inputValue = state.keyInputs[provider].orEmpty(),
                    availableModels = state.availableModels[provider].orEmpty(),
                    isLoadingModels = provider in state.loadingModels,
                    selectedModel = state.selectedModel[provider],
                    connectionStatus = state.connectionStatus[provider] ?: ConnectionStatus.Untested,
                    onInputChange = { viewModel.onKeyInputChange(provider, it) },
                    onSaveKey = { viewModel.saveKey(provider) },
                    onClearKey = { viewModel.clearKey(provider) },
                    onModelSelected = { viewModel.onModelSelected(provider, it) },
                    onRefreshModels = { viewModel.refreshModels(provider) },
                    onTestConnection = { viewModel.testConnection(provider) },
                )
            }
        }
    }
}

@Composable
private fun ProviderCard(
    provider: AiProviderId,
    isConfigured: Boolean,
    inputValue: String,
    availableModels: List<AiModel>,
    isLoadingModels: Boolean,
    selectedModel: String?,
    connectionStatus: ConnectionStatus,
    onInputChange: (String) -> Unit,
    onSaveKey: () -> Unit,
    onClearKey: () -> Unit,
    onModelSelected: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onTestConnection: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(provider.displayName, style = MaterialTheme.typography.titleMedium)
                if (isConfigured) {
                    IconButton(onClick = onClearKey) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "Remove ${provider.displayName} key",
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = inputValue,
                    onValueChange = onInputChange,
                    label = { Text(if (isConfigured) "Replace key" else "API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onSaveKey,
                    enabled = inputValue.isNotBlank(),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Text("Save")
                }
            }

            // The model selector, and everything below it, only makes sense once a key exists:
            // there is nothing to select a model for otherwise, and the list is fetched using
            // that key.
            if (isConfigured) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = Spacing.xs),
                ) {
                    Text(
                        text = "Model",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    IconButton(onClick = onRefreshModels, enabled = !isLoadingModels) {
                        if (isLoadingModels) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = "Refresh model list",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                if (availableModels.isEmpty() && !isLoadingModels) {
                    Text(
                        text = "No models returned for this key.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        availableModels.forEach { model ->
                            FilterChip(
                                selected = model.id == selectedModel,
                                onClick = { onModelSelected(model.id) },
                                label = { Text(model.displayName) },
                            )
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = Spacing.xs),
                ) {
                    ConnectionStatusIndicator(connectionStatus)
                    OutlinedButton(
                        onClick = onTestConnection,
                        enabled = connectionStatus != ConnectionStatus.Testing,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Text("Test connection")
                    }
                }
            }
        }
    }
}

/**
 * The good/not-good indicator on the model selector: a question mark before any test has run, a
 * spinner while one is in flight, a green check on success, or a red icon with the failure reason
 * on a failure.
 */
@Composable
private fun ConnectionStatusIndicator(status: ConnectionStatus) {
    when (status) {
        ConnectionStatus.Untested -> Icon(
            imageVector = Icons.Outlined.HelpOutline,
            contentDescription = "Not tested yet",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ConnectionStatus.Testing -> CircularProgressIndicator(
            strokeWidth = 2.dp,
            modifier = Modifier.size(20.dp),
        )
        ConnectionStatus.Ok -> Icon(
            imageVector = Icons.Outlined.CheckCircle,
            contentDescription = "Connection working",
            tint = Color(0xFF4CAF50),
        )
        is ConnectionStatus.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Error,
                contentDescription = status.message,
                tint = MaterialTheme.colorScheme.error,
            )
            Text(
                text = status.message,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = Spacing.xs),
            )
        }
    }
}
