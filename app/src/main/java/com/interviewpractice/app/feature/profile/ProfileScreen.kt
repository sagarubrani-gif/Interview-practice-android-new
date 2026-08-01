package com.interviewpractice.app.feature.profile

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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.interviewpractice.app.core.designsystem.Spacing
import com.interviewpractice.app.domain.profile.InterviewLevel

/**
 * Profile form, used both for first-run setup and for later editing.
 *
 * @param isInitialSetup when true the screen is the startup destination, so it shows no back
 *   affordance and leaves navigation to the session gate. When false it is reached from home and
 *   pops itself on save via [onSaved].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    isInitialSetup: Boolean,
    onSaved: () -> Unit = {},
    onBack: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessages()
        }
    }

    // On first-run setup the session gate reacts to the profile becoming complete and moves on by
    // itself, so only the edit case needs to pop.
    LaunchedEffect(state.savedAt) {
        if (state.savedAt != null && !isInitialSetup) onSaved()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isInitialSetup) "Set up your profile" else "Your profile",
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                navigationIcon = {
                    if (!isInitialSetup) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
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
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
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
                text = "Used to tailor practice questions and model answers to you. Only your " +
                    "name and target role are required.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            ProfileField(
                value = state.profile.fullName,
                onValueChange = { value -> viewModel.onFieldChange { it.copy(fullName = value) } },
                label = "Full name",
                required = true,
                capitalization = KeyboardCapitalization.Words,
            )

            ProfileField(
                value = state.profile.targetRole,
                onValueChange = { value -> viewModel.onFieldChange { it.copy(targetRole = value) } },
                label = "Target role",
                supporting = "The job you are practising for",
                required = true,
                capitalization = KeyboardCapitalization.Words,
            )

            Text(
                text = "Interview level",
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
                InterviewLevel.entries.forEach { level ->
                    FilterChip(
                        selected = state.profile.interviewLevel == level,
                        onClick = { viewModel.onLevelChange(level) },
                        label = { Text(level.label) },
                    )
                }
            }

            ProfileField(
                value = state.profile.currentRole,
                onValueChange = { value ->
                    viewModel.onFieldChange { it.copy(currentRole = value) }
                },
                label = "Current role",
                capitalization = KeyboardCapitalization.Words,
            )

            ProfileField(
                value = state.profile.company,
                onValueChange = { value -> viewModel.onFieldChange { it.copy(company = value) } },
                label = "Company",
                capitalization = KeyboardCapitalization.Words,
            )

            ProfileField(
                value = state.profile.yearsOfExperience,
                onValueChange = { value ->
                    viewModel.onFieldChange { it.copy(yearsOfExperience = value) }
                },
                label = "Years of experience",
                keyboardType = KeyboardType.Number,
            )

            ProfileField(
                value = state.profile.skills,
                onValueChange = { value -> viewModel.onFieldChange { it.copy(skills = value) } },
                label = "Skills",
                supporting = "Comma separated, e.g. Kotlin, SQL, system design",
                singleLine = false,
            )

            ProfileField(
                value = state.profile.education,
                onValueChange = { value -> viewModel.onFieldChange { it.copy(education = value) } },
                label = "Education",
                singleLine = false,
            )

            ProfileField(
                value = state.profile.preferredLanguage,
                onValueChange = { value ->
                    viewModel.onFieldChange { it.copy(preferredLanguage = value) }
                },
                label = "Preferred language",
                supporting = "The language answers should be written in",
                capitalization = KeyboardCapitalization.Words,
            )

            ProfileField(
                value = state.profile.additionalNotes,
                onValueChange = { value ->
                    viewModel.onFieldChange { it.copy(additionalNotes = value) }
                },
                label = "Anything else",
                supporting = "Context you want reflected in every answer",
                singleLine = false,
                imeAction = ImeAction.Done,
            )

            Button(
                onClick = viewModel::save,
                enabled = state.canSave,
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
                    Text(if (isInitialSetup) "Continue" else "Save changes")
                }
            }
        }
    }
}

@Composable
private fun ProfileField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    supporting: String? = null,
    required: Boolean = false,
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.Sentences,
    imeAction: ImeAction = ImeAction.Next,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(if (required) "$label *" else label) },
        supportingText = supporting?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            capitalization = capitalization,
            imeAction = imeAction,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
