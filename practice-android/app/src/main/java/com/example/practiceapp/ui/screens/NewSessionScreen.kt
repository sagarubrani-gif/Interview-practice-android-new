package com.example.practiceapp.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.practiceapp.data.SessionRepository

private val quickTopics = listOf("Tech", "Finance", "Healthcare", "Sales", "Marketing")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewSessionScreen(nav: NavHostController) {
    val context = LocalContext.current
    val repo = remember { SessionRepository(context) }

    var title by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var length by remember { mutableStateOf("short") }
    var contextText by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    var autoAnswer by remember { mutableStateOf(true) }
    var showTranscript by remember { mutableStateOf(false) }
    var showChatBox by remember { mutableStateOf(true) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New Session") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            OutlinedTextField(
                value = title, onValueChange = { title = it },
                label = { Text("Title") }, modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))

            Text("Topic", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = topic, onValueChange = { topic = it },
                placeholder = { Text("e.g. React, Cardiology, Cold calling...") },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            LazyRow {
                items(quickTopics) { t ->
                    FilterChip(
                        selected = topic == t,
                        onClick = { topic = t },
                        label = { Text(t) },
                        modifier = Modifier.padding(end = 8.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = contextText, onValueChange = { contextText = it },
                label = { Text("Job description / context (optional)") },
                modifier = Modifier.fillMaxWidth().height(120.dp)
            )
            Spacer(Modifier.height(16.dp))

            OutlinedTextField(
                value = instructions, onValueChange = { instructions = it },
                label = { Text("Custom instructions (optional)") },
                modifier = Modifier.fillMaxWidth().height(90.dp)
            )
            Spacer(Modifier.height(16.dp))

            Text("Answer Length", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row {
                FilterChip(selected = length == "short", onClick = { length = "short" }, label = { Text("Short") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = length == "long", onClick = { length = "long" }, label = { Text("Long / STAR") })
            }
            Spacer(Modifier.height(20.dp))

            Text("Session Settings", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-answer")
                            Text(
                                "On: detects questions and answers automatically. Off: shows an Answer Now button.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = autoAnswer, onCheckedChange = { autoAnswer = it })
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Show transcript")
                            Text(
                                "Displays a running transcript of recognized speech during the session.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = showTranscript, onCheckedChange = { showTranscript = it })
                    }
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Show chat box")
                            Text(
                                "Off: hides the manual type-here input, leaving just the mic and Answer Now.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = showChatBox, onCheckedChange = { showChatBox = it })
                    }
                }
            }
            Spacer(Modifier.height(24.dp))

            Button(
                onClick = {
                    val session = repo.create(title, topic, length, instructions, contextText, autoAnswer, showTranscript, showChatBox)
                    nav.navigate("session/${session.id}") { popUpTo("home") }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Start")
            }
        }
    }
}
