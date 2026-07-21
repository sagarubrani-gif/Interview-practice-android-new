package com.example.practiceapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.practiceapp.data.ApiKeyStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavHostController) {
    val context = LocalContext.current
    val keyStore = remember { ApiKeyStore(context) }
    var showDialogFor by remember { mutableStateOf<String?>(null) }
    var refreshTrigger by remember { mutableStateOf(0) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).padding(16.dp)) {
            Text("API Keys", style = MaterialTheme.typography.titleMedium)
            Text("Stored securely on this device only.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))

            listOf(
                "anthropic" to "Claude (Anthropic)",
                "gemini" to "Gemini (Google, free tier)",
                "openai" to "OpenAI"
            ).forEach { (provider, label) ->
                key(refreshTrigger) {
                    val present = keyStore.has(provider)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(label)
                            Text(if (present) "Key set" else "Not set", style = MaterialTheme.typography.bodySmall)
                        }
                        if (present) {
                            OutlinedButton(onClick = { keyStore.remove(provider); refreshTrigger++ }) { Text("Remove") }
                        } else {
                            Button(onClick = { showDialogFor = provider }) { Text("Add") }
                        }
                    }
                    Divider()
                }
            }
        }
    }

    showDialogFor?.let { provider ->
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showDialogFor = null },
            title = { Text("Add API key") },
            text = {
                OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("Paste key") })
            },
            confirmButton = {
                TextButton(onClick = {
                    if (input.isNotBlank()) keyStore.set(provider, input.trim())
                    showDialogFor = null
                    refreshTrigger++
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showDialogFor = null }) { Text("Cancel") }
            }
        )
    }
}
