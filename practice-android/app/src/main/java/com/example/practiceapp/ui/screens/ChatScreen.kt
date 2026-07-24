package com.example.practiceapp.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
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
import kotlin.math.sin

private fun buildSystemPrompt(s: Session): String {
    val lengthGuide = if (s.length == "long")
        "Give thorough, well-structured answers using the STAR method (Situation, Task, Action, Result) with clear sections. Be specific and concrete."
    else
        "Give concise, well-organized answers, 3-5 sentences or a short bullet list. Be specific and concrete, avoid filler."
    val topicGuide = if (s.topic.isNotBlank()) "Tailor answers to this topic/domain: ${s.topic}." else ""
    val contextBlock = if (s.context.isNotBlank()) "\n\nContext provided by the user (job description / resume):\n${s.context}" else ""
    val custom = if (s.instructions.isNotBlank()) "\n\nAdditional instructions from the user, apply throughout: ${s.instructions}" else ""
    return "You are a live practice-conversation partner helping the user rehearse. Structure responses clearly. $topicGuide $lengthGuide$contextBlock$custom".trim()
}

/** Rough word-overlap ratio, used to detect "reading the AI's last answer back" so the mic doesn't re-trigger on it. */
private const val ECHO_SIMILARITY_THRESHOLD = 0.6

private fun wordOverlapRatio(spoken: String, answer: String): Double {
    val spokenWords = spoken.lowercase().split(Regex("\\W+")).filter { it.isNotBlank() }.toSet()
    val answerWords = answer.lowercase().split(Regex("\\W+")).filter { it.isNotBlank() }.toSet()
    if (spokenWords.isEmpty() || answerWords.isEmpty()) return 0.0
    val overlap = spokenWords.intersect(answerWords).size
    return overlap.toDouble() / spokenWords.size.toDouble()
}

// ---- Minimal markdown rendering: bold (**text**), bullet lines, and #/##/### headers ----

private fun AnnotatedString.Builder.appendWithBold(text: String) {
    val regex = Regex("\\*\\*(.+?)\\*\\*")
    var lastIndex = 0
    for (match in regex.findAll(text)) {
        append(text.substring(lastIndex, match.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
            append(match.groupValues[1])
        }
        lastIndex = match.range.last + 1
    }
    append(text.substring(lastIndex))
}

private fun parseMarkdown(raw: String): AnnotatedString = buildAnnotatedString {
    val lines = raw.split("\n")
    lines.forEachIndexed { index, line ->
        val headerMatch = Regex("^(#{1,3})\\s+(.*)").find(line)
        val bulletMatch = Regex("^\\s*[-*]\\s+(.*)").find(line)
        when {
            headerMatch != null -> {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    appendWithBold(headerMatch.groupValues[2])
                }
            }
            bulletMatch != null -> {
                append("• ")
                appendWithBold(bulletMatch.groupValues[1])
            }
            else -> appendWithBold(line)
        }
        if (index != lines.lastIndex) append("\n")
    }
}

@Composable
private fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    Text(remember(text) { parseMarkdown(text) }, modifier = modifier)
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
    val transcriptLines = remember { mutableStateOf(listOf<String>()) }

    var listening by remember { mutableStateOf(false) }
    var manualText by remember { mutableStateOf("") }
    var streamingText by remember { mutableStateOf<String?>(null) }
    var infoText by remember { mutableStateOf<String?>(null) }
    var pendingSpeech by remember { mutableStateOf("") }
    var transcriptExpanded by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    // Auto-scroll to the latest message whenever the list grows or streaming updates -- no manual scrolling needed.
    LaunchedEffect(messages.size, streamingText) {
        val lastIndex = messages.size - (if (streamingText != null) 0 else 1)
        if (lastIndex >= 0) listState.animateScrollToItem(lastIndex.coerceAtLeast(0))
    }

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
                        is StreamEvent.Provider -> {}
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

    /** Mic hands finalized speech here. Behavior depends on the Auto-answer setting. */
    fun handleSpokenText(text: String) {
        if (session.showTranscript) {
            transcriptLines.value = transcriptLines.value + text
        }
        if (session.autoAnswer) {
            val lastAnswer = messages.lastOrNull { it.role == "assistant" }?.content
            val isLikelyEcho = lastAnswer != null && lastAnswer.isNotBlank() &&
                wordOverlapRatio(text, lastAnswer) >= ECHO_SIMILARITY_THRESHOLD
            if (!isLikelyEcho) sendMessage(text)
        } else {
            pendingSpeech = (pendingSpeech + " " + text).trim()
        }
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
                Column(Modifier.fillMaxWidth().padding(8.dp)) {
                    if (session.showTranscript && transcriptLines.value.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (transcriptExpanded)
                                    transcriptLines.value.joinToString("\n") { "Speaker: $it" }
                                else
                                    "Speaker: ${transcriptLines.value.last()}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { transcriptExpanded = !transcriptExpanded }) {
                                Icon(
                                    if (transcriptExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = "Expand transcript"
                                )
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = {
                                if (!listening) {
                                    listening = true
                                    speechManager.start { event ->
                                        if (event is SpeechEvent.Final) handleSpokenText(event.text)
                                    }
                                } else {
                                    listening = false
                                    speechManager.stop()
                                }
                            },
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Icon(
                                if (listening) Icons.Filled.MicOff else Icons.Filled.Mic,
                                contentDescription = null,
                                tint = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (listening) "Stop" else "Start")
                        }
                        Spacer(Modifier.width(8.dp))
                        if (!session.autoAnswer) {
                            OutlinedButton(
                                onClick = {
                                    if (pendingSpeech.isNotBlank()) {
                                        sendMessage(pendingSpeech)
                                        pendingSpeech = ""
                                    }
                                },
                                shape = RoundedCornerShape(999.dp)
                            ) { Text("Answer now") }
                            Spacer(Modifier.width(8.dp))
                        }
                        if (session.showChatBox) {
                            OutlinedTextField(
                                value = manualText,
                                onValueChange = { manualText = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("Or type here...") },
                                singleLine = true,
                                shape = RoundedCornerShape(28.dp)
                            )
                            IconButton(onClick = {
                                if (manualText.isNotBlank()) { sendMessage(manualText); manualText = "" }
                            }) {
                                Icon(Icons.Filled.Send, contentDescription = "Send")
                            }
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (messages.isEmpty()) {
                ListeningIndicator(listening = listening)
            }

            Row(Modifier.padding(8.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        try {
                            val q = orchestrator.callOnce(
                                "Generate 8 tailored practice questions based on this context, topic: ${session.topic}. Return a plain numbered list, nothing else.",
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
                    MarkdownText(it, Modifier.padding(12.dp))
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

private val dotColors = listOf(
    Color(0xFF7C93F5),
    Color(0xFFE05A5A),
    Color(0xFFE0B33D),
    Color(0xFF4FBF8F)
)

/** Persists whenever there are no messages yet, whether currently listening or stopped -- only the animation/status text changes. */
@Composable
private fun ListeningIndicator(listening: Boolean) {
    val pulseTransition = rememberInfiniteTransition(label = "pulse")
    val scaleAnim by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(animation = tween(1000), repeatMode = RepeatMode.Reverse),
        label = "pulseScale"
    )

    val dotTransition = rememberInfiniteTransition(label = "dots")
    val t by dotTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(1200, easing = LinearEasing)),
        label = "dotPhase"
    )

    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(120.dp)
                .scale(if (listening) scaleAnim else 1f)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (listening) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                    dotColors.forEachIndexed { i, color ->
                        val phase = (t + i * 0.15f) % 1f
                        val bounce = sin(phase * 2 * Math.PI).toFloat().coerceAtLeast(0f)
                        Box(
                            Modifier
                                .size(9.dp)
                                .padding(bottom = (bounce * 10).dp)
                                .background(color, CircleShape)
                        )
                    }
                }
            } else {
                Icon(Icons.Filled.MicOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            if (listening) "Listening for questions..." else "Stopped",
            style = MaterialTheme.typography.titleMedium
        )
        Text(
            if (listening) "I'll detect questions and help you answer." else "Tap Start when you're ready.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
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
            MarkdownText(m.content, Modifier.padding(12.dp))
        }
    }
}
