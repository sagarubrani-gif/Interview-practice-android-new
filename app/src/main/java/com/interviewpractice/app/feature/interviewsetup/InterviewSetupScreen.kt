package com.interviewpractice.app.feature.interviewsetup

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.interviewpractice.app.core.designsystem.Spacing
import com.interviewpractice.app.domain.interviewsetup.AnswerLength
import com.interviewpractice.app.domain.interviewsetup.AnswerTone
import com.interviewpractice.app.domain.interviewsetup.Difficulty
import com.interviewpractice.app.domain.interviewsetup.InterviewType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterviewSetupScreen(
    onSaved: () -> Unit = {},
    onBack: () -> Unit = {},
    viewModel: InterviewSetupViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessages()
        }
    }

    LaunchedEffect(state.savedAt) {
        if (state.savedAt != null) onSaved()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Interview setup", style = MaterialTheme.typography.titleLarge) },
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
        if (state.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                text = "These defaults are applied to every new practice session. You can " +
                    "still adjust them per session before you start.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SetupSection(title = "Interview type") {
                InterviewType.entries.forEach { type ->
                    FilterChip(
                        selected = state.setup.interviewType == type,
                        onClick = { viewModel.onTypeChange(type) },
                        label = { Text(type.label) },
                    )
                }
            }

            SetupSection(title = "Difficulty") {
                Difficulty.entries.forEach { difficulty ->
                    FilterChip(
                        selected = state.setup.difficulty == difficulty,
                        onClick = { viewModel.onDifficultyChange(difficulty) },
                        label = { Text(difficulty.label) },
                    )
                }
            }

            SetupField(
                value = state.setup.programmingLanguage,
                onValueChange = { value ->
                    viewModel.onChange { it.copy(programmingLanguage = value) }
                },
                label = "Programming language",
                supporting = "Leave blank if not relevant to this interview type",
                capitalization = KeyboardCapitalization.Words,
            )

            SetupField(
                value = state.setup.framework,
                onValueChange = { value -> viewModel.onChange { it.copy(framework = value) } },
                label = "Framework",
                capitalization = KeyboardCapitalization.Words,
            )

            SetupSection(title = "Answer length") {
                AnswerLength.entries.forEach { length ->
                    FilterChip(
                        selected = state.setup.answerLength == length,
                        onClick = { viewModel.onLengthChange(length) },
                        label = { Text(length.label) },
                    )
                }
            }

            SetupSection(title = "Answer tone") {
                AnswerTone.entries.forEach { tone ->
                    FilterChip(
                        selected = state.setup.answerTone == tone,
                        onClick = { viewModel.onToneChange(tone) },
                        label = { Text(tone.label) },
                    )
                }
            }

            SetupField(
                value = state.setup.answerLanguage,
                onValueChange = { value ->
                    viewModel.onChange { it.copy(answerLanguage = value) }
                },
                label = "Answer language",
                capitalization = KeyboardCapitalization.Words,
            )

            SetupField(
                value = state.setup.extraPrompt,
                onValueChange = { value -> viewModel.onChange { it.copy(extraPrompt = value) } },
                label = "Extra instructions",
                supporting = "Anything else every generated answer should take into account",
                singleLine = false,
                imeAction = ImeAction.Done,
            )

            Button(
                onClick = viewModel::save,
                enabled = !state.isSaving,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.md, bottom = Spacing.xl),
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Text("Save defaults")
                }
            }
        }
    }
}

@Composable
private fun SetupSection(title: String, content: @Composable () -> Unit) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.sm),
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
    ) {
        content()
    }
}

@Composable
private fun SetupField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    supporting: String? = null,
    singleLine: Boolean = true,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = supporting?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            capitalization = capitalization,
            imeAction = imeAction,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
