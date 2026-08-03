package com.interviewpractice.app.feature.voiceconsent

import android.Manifest
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.interviewpractice.app.core.designsystem.Spacing

/**
 * Consent step shown before the first practice session, and again any time the microphone
 * permission has been revoked. This exists per ARCHITECTURE.md's standing constraint: capturing a
 * two-person conversation requires explicit consent and a persistent recording indicator, both for
 * Play policy and because recording another person without telling them is unlawful in many
 * jurisdictions — so this is not skippable UI polish, it is the thing that makes the rest of the
 * voice pipeline legitimate to ship.
 *
 * Consent is asked of the person holding the phone; it is their responsibility to inform whoever
 * they are practising with, which the body text says explicitly rather than leaving implicit.
 */
@Composable
fun VoiceConsentScreen(
    onConsentGranted: () -> Unit,
    onDeclined: () -> Unit = {},
) {
    var permissionDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onConsentGranted() else permissionDenied = true
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = Spacing.lg),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            androidx.compose.material3.Icon(
                imageVector = Icons.Outlined.Mic,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )

            Text(
                text = "Microphone access",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Spacing.md),
            )

            Text(
                text = "Practice sessions listen continuously while active, so the app can " +
                    "transcribe both people and tell who is asking questions. A recording " +
                    "indicator stays visible the whole time.\n\n" +
                    "If you're practising with someone else, let them know before you start " +
                    "— recording another person without telling them can be unlawful in some " +
                    "places, and it's their conversation too.\n\n" +
                    "Audio is processed entirely on this device and is never uploaded.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Spacing.md, bottom = Spacing.xl),
            )

            if (permissionDenied) {
                Text(
                    text = "Microphone permission was denied. You can grant it from the " +
                        "system settings for this app.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = Spacing.md),
                )
            }

            Button(
                onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("I understand, continue")
            }

            OutlinedButton(
                onClick = onDeclined,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Spacing.sm),
            ) {
                Text("Not now")
            }
        }
    }
}
