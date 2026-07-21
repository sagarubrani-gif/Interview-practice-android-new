package com.example.practiceapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.practiceapp.data.ApiKeyStore
import com.example.practiceapp.data.ChatMessage
import com.example.practiceapp.data.Session
import com.example.practiceapp.data.SessionRepository
import com.example.practiceapp.network.AiOrchestrator
import com.example.practiceapp.network.ChatTurn
import com.example.practiceapp.network.StreamEvent
import com.example.practiceapp.speech.SpeechEvent
import com.example.practiceapp.speech.SpeechRecognizerManager
import kotlinx.coroutines.launch

private fun buildSystemPrompt(s: Session): String {
    val lengthGuide = if (s.length == "long")
        "Give thorough, well-structured answers using the STAR method (Situation, Task, Action, Result) with clear sections. Be specific and concrete."
    else
        "Give concise, well-organized answers, 3-5 sentences or a short bullet list. Be specific and concrete, avoid filler."
    val fieldGuide = if (s.field.isNotBlank() && s.field != "general") "Tailor answers to the ${s.field} field/domain." else ""
    val contextBlock = if (s.context.isNotBlank()) "\n\nContext provided by the user (job description / resume):\n${s.context}" else ""
    val custom = if (s.instructions.isNotBlank()) "\n\nAdditional instructions from the user, apply throughout: ${s.instructions}" else ""
    return "You are a live practice-conversation partner helping the user rehearse (e.g. mock interview practice). Structure responses clearly. $fieldGuide $lengthGuide$contextBlock$custom".trim()
}

/**
 * Rough word-overlap ratio: what fraction of the words in `spoken` also appear in `answer`.
 * Used to detect "the person is reading the AI's last answer back out loud" so the mic
 * doesn't treat that as a brand new question and re-trigger a response.
 */
private const val ECHO_SIMILARITY_THRESHOLD = 0.6

private fun wordOverlapRatio(spoken: String, answer: String): Double {
    val spokenWords = spoken.lowercase().split(Regex("\\W+")).filter { it.isNotBlank() }.toSet()
    val answerWords = answer.lowercase().split(Regex("\\W+")).filter { it.isNotBlank() }.toSet()
    if (spokenWords.isEmpty() || answerWords.isEmpty()) return 0.0
    val overlap = spokenWords.intersect(answerWords).size
    return overlap.toDouble() / spokenWords.size.toDouble()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(nav: NavHostController, sessionId: String) {
    val context = LocalContext.current
    val repo = remember { SessionRepository(context) }
    val keyStore = remember { ApiKeyStore(context) }
    val orchestrator = remember { AiOrchestrator(keyStore) }
    val speechManager = remember { SpeechRecognizerManager(context) }
    val scope = rememberCoroutineScope()

    val session = remember { repo.get(sessionId) } ?: run {
        nav.popBackStack()
        return
    }
    val messages = remember { session.messages.toMutableStateList() }

    var listening by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var streamingText by remember { mutableStateOf<String?>(null) }
    var infoText by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    fun persist() {
        session.messages = messages.toMutableList()
        repo.update(session)
    }

    fun sendMessage(text: String) {
        if (text.isBlank() || streamingText != null) return
        messages.add(ChatMessage("user", text))
        streamingText = ""

        scope.launch {
            val history = messages.map { ChatTurn(it.role, it.content) }
            try {
                orchestrator.streamAnswer(buildSystemPrompt(session), history).collect { event ->
                    when (event) {
                        is StreamEvent.Provider -> { /* could show a small "answering via X" badge here */ }
                        is StreamEvent.Chunk -> streamingText = (streamingText ?: "") + event.text
                        is StreamEvent.Error -> streamingText = "[Error: ${event.message}]"
                    }
                }
            } finally {
                messages.add(ChatMessage("assistant", streamingText ?: ""))
                streamingText = null
                persist()
            }
        }
    }

    /** Mic hands us finalized speech here; filters out "reading the last answer back" before treating it as a new question. */
    fun handleSpokenText(text: String) {
        val lastAnswer = messages.lastOrNull { it.role == "assistant" }?.content
        val isLikelyEcho = lastAnswer != null && lastAnswer.isNotBlank() &&
            wordOverlapRatio(text, lastAnswer) >= ECHO_SIMILARITY_THRESHOLD
        if (!isLikelyEcho) sendMessage(text)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(session.title) },
                navigationIcon = {
                    IconButton(onClick = {
                        speechManager.stop()
                        nav.popBackStack()
                    }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (!listening) {
                            listening = true
                            speechManager.start { event ->
                                if (event is SpeechEvent.Final) handleSpokenText(event.text)
                            }
                        } else {
                            listening = false
                            speechManager.stop()
                        }
                    }) {
                        Icon(
                            if (listening) Icons.Filled.MicOff else Icons.Filled.Mic,
                            contentDescription = "Toggle mic",
                            tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                    OutlinedTextField(
                        value = manualText,
                        onValueChange = { manualText = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Or type here...") },
                        singleLine = true
                    )
                    IconButton(onClick = {
                        if (manualText.isNotBlank()) { sendMessage(manualText); manualText = "" }
                    }) {
                        Icon(Icons.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.padding(8.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        try {
                            val q = orchestrator.callOnce(
                                "Generate 8 tailored practice questions based on this context, field: ${session.field}. Return a plain numbered list, nothing else.",
                                listOf(ChatTurn("user", session.context.ifBlank { "General practice questions." }))
                            )
                            infoText = "Suggested questions:\n\n$q"
                        } catch (e: Exception) { infoText = "Error: ${e.message}" }
                    }
                }) { Text("Suggest questions") }

                Spacer(Modifier.width(8.dp))

                OutlinedButton(onClick = {
                    scope.launch {
                        try {
                            val transcript = messages.joinToString("\n") {
                                "${if (it.role == "user") "Candidate" else "AI"}: ${it.content}"
                            }
                            val fb = orchestrator.callOnce(
                                "You are a communication coach. Review the candidate's (user) turns only: tone, clarity, structure. Be direct and constructive.",
                                listOf(ChatTurn("user", transcript))
                            )
                            infoText = fb
                        } catch (e: Exception) { infoText = "Error: ${e.message}" }
                    }
                }) { Text("Get feedback") }
            }

            infoText?.let {
                Card(Modifier.fillMaxWidth().padding(8.dp)) {
                    Text(it, Modifier.padding(12.dp))
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)
            ) {
                items(messages) { m -> MessageBubble(m) }
                if (streamingText != null) {
                    item { MessageBubble(ChatMessage("assistant", streamingText!!.ifBlank { "..." })) }
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMessage) {
    val isUser = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
            ),
            modifier = Modifier.padding(vertical = 4.dp).widthIn(max = 300.dp)
        ) {
            Text(m.content, Modifier.padding(12.dp))
        }
    }
}
