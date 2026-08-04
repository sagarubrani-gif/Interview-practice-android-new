package com.interviewpractice.app.feature.enrollment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.interviewpractice.app.core.designsystem.Spacing
import com.interviewpractice.app.domain.voice.EnrollmentState
import com.interviewpractice.app.domain.voice.SpeakerEnroller
import com.interviewpractice.app.domain.voice.SpeakerLabel

/**
 * Two-person voice enrollment, run once at the start of a practice session.
 *
 * Each participant speaks for a few seconds so the app has a reference voice print to match
 * against later. Labels are strictly positional — "Speaker 1" and "Speaker 2" — never names, per
 * the standing constraint in ARCHITECTURE.md that the app must not attempt to identify anyone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnrollmentScreen(
    onEnrolled: () -> Unit,
    onBack: () -> Unit = {},
    viewModel: EnrollmentViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.prepareModels() }

    LaunchedEffect(state.isComplete) {
        if (state.isComplete) onEnrolled()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Voice setup", style = MaterialTheme.typography.titleLarge) },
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
                .padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            if (!state.preparation.isReady) {
                ModelPreparationCard(state.preparation)
                return@Column
            }

            Text(
                text = "So the app can tell you apart during the session, each person records a " +
                    "short sample. Keep talking naturally until the bar fills — reading anything " +
                    "aloud works.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.sm),
            )

            SpeakerEnrollmentCard(
                label = "Speaker 1",
                speaker = SpeakerLabel.SPEAKER_ONE,
                enrollment = state.enrollment,
                isEnrolled = SpeakerLabel.SPEAKER_ONE in state.enrolledSpeakers,
                onRecord = { viewModel.enroll(SpeakerLabel.SPEAKER_ONE) },
            )

            SpeakerEnrollmentCard(
                label = "Speaker 2",
                speaker = SpeakerLabel.SPEAKER_TWO,
                enrollment = state.enrollment,
                isEnrolled = SpeakerLabel.SPEAKER_TWO in state.enrolledSpeakers,
                onRecord = { viewModel.enroll(SpeakerLabel.SPEAKER_TWO) },
            )

            (state.enrollment as? EnrollmentState.Failed)?.let { failed ->
                Text(
                    text = failed.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun ModelPreparationCard(preparation: ModelPreparation) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Text(
                text = "Preparing speech models",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "A one-time download of about 65 MB. Everything runs on this device — " +
                    "no audio is ever uploaded.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val failure = preparation.failure
            if (failure != null) {
                Text(
                    text = failure,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                LinearProgressIndicator(
                    progress = { preparation.progressPercent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${preparation.progressPercent}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * @param isEnrolled whether this speaker already has a stored voice print. Comes from the
 *   enroller's persistent set rather than from [enrollment], which is momentary — deriving it from
 *   the current state would make Speaker 1's tick vanish the instant Speaker 2 starts recording.
 */
@Composable
private fun SpeakerEnrollmentCard(
    label: String,
    speaker: SpeakerLabel,
    enrollment: EnrollmentState,
    isEnrolled: Boolean,
    onRecord: () -> Unit,
) {
    val isRecordingThis = enrollment is EnrollmentState.Recording && enrollment.speaker == speaker
    val isWaitingThis = enrollment is EnrollmentState.WaitingFor && enrollment.speaker == speaker
    val anotherIsBusy = enrollment.isBusy() && !isRecordingThis && !isWaitingThis

    val secondsCaptured = (enrollment as? EnrollmentState.Recording)
        ?.takeIf { it.speaker == speaker }
        ?.secondsCaptured
        ?: 0f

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
                Text(label, style = MaterialTheme.typography.titleMedium)

                if (isEnrolled) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = "Recorded",
                        tint = Color(0xFF4CAF50),
                    )
                }
            }

            when {
                // Recording state takes precedence over enrolled, so re-recording shows progress.
                isRecordingThis || isWaitingThis -> {
                    val progress = (secondsCaptured / SpeakerEnroller.REQUIRED_SPEECH_SECONDS)
                        .coerceIn(0f, 1f)

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = if (isWaitingThis) "Start talking…" else "Listening…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = Spacing.sm),
                        )
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text(
                        // Counts captured speech, not elapsed time, so pausing does not advance it.
                        text = "%.1f of %.0f seconds of speech".format(
                            secondsCaptured,
                            SpeakerEnroller.REQUIRED_SPEECH_SECONDS,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                isEnrolled -> Text(
                    text = "Voice print saved",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                else -> Button(
                    onClick = onRecord,
                    enabled = !anotherIsBusy,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (anotherIsBusy) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Text("Record $label")
                    }
                }
            }
        }
    }
}

/** Whether an enrollment is currently in flight, so the other card's button is disabled. */
private fun EnrollmentState.isBusy(): Boolean =
    this is EnrollmentState.WaitingFor || this is EnrollmentState.Recording
