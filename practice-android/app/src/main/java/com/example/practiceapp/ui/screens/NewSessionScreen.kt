package com.example.practiceapp.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewSessionScreen(nav: NavHostController) {
    val context = LocalContext.current
    val repo = remember { SessionRepository(context) }

    var title by remember { mutableStateOf("") }
    var field by remember { mutableStateOf("general") }
    var length by remember { mutableStateOf("short") }
    var contextText by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    var fieldMenuExpanded by remember { mutableStateOf(false) }
    val fields = listOf("general", "tech", "finance", "healthcare", "custom")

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
            Spacer(Modifier.height(12.dp))

            ExposedDropdownMenuBox(expanded = fieldMenuExpanded, onExpandedChange = { fieldMenuExpanded = it }) {
                OutlinedTextField(
                    value = field, onValueChange = {}, readOnly = true,
                    label = { Text("Field") },
                    modifier = Modifier.fillMaxWidth().menuAnchor()
                )
                ExposedDropdownMenu(
                    expanded = fieldMenuExpanded,
                    onDismissRequest = { fieldMenuExpanded = false }
                ) {
                    fields.forEach { f ->
                        DropdownMenuItem(text = { Text(f) }, onClick = { field = f; fieldMenuExpanded = false })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            Row {
                FilterChip(selected = length == "short", onClick = { length = "short" }, label = { Text("Short") })
                Spacer(Modifier.width(8.dp))
                FilterChip(selected = length == "long", onClick = { length = "long" }, label = { Text("Long / STAR") })
            }
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = contextText, onValueChange = { contextText = it },
                label = { Text("Job description / resume (optional)") },
                modifier = Modifier.fillMaxWidth().height(120.dp)
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = instructions, onValueChange = { instructions = it },
                label = { Text("Custom instructions (optional)") },
                modifier = Modifier.fillMaxWidth().height(90.dp)
            )
            Spacer(Modifier.height(20.dp))

            Button(
                onClick = {
                    val session = repo.create(title, field, length, instructions, contextText)
                    nav.navigate("session/${session.id}") { popUpTo("home") }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Create session")
            }
        }
    }
}
