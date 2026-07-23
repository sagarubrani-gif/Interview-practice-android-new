package com.example.practiceapp.data

import kotlinx.serialization.Serializable

@Serializable
data class ChatMessage(
    val role: String, // "user" or "assistant"
    val content: String,
    val ts: Long = System.currentTimeMillis()
)

@Serializable
data class Session(
    val id: String,
    var title: String,
    var topic: String = "",              // free-text topic, e.g. "React", "Cardiology", anything
    var length: String = "short",        // short / long
    var instructions: String = "",       // custom instruction, applies to whole conversation
    var context: String = "",            // pasted job description / resume text
    var autoAnswer: Boolean = true,       // true: auto-detect + auto-answer. false: manual "Answer now"
    var showTranscript: Boolean = false,  // show a running transcript of recognized speech
    var showChatBox: Boolean = true,      // false: hide the manual "type here" input + send button
    var messages: MutableList<ChatMessage> = mutableListOf(),
    var feedback: String? = null,
    var createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis()
)
