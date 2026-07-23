package com.example.practiceapp.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class SessionRepository(private val context: Context) {
    private val file: File get() = File(context.filesDir, "sessions.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    fun loadAll(): MutableList<Session> {
        if (!file.exists()) return mutableListOf()
        return try {
            json.decodeFromString(file.readText())
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun saveAll(sessions: List<Session>) {
        file.writeText(json.encodeToString(sessions))
    }

    fun create(
        title: String,
        topic: String,
        length: String,
        instructions: String,
        context: String,
        autoAnswer: Boolean,
        showTranscript: Boolean,
        showChatBox: Boolean
    ): Session {
        val session = Session(
            id = UUID.randomUUID().toString(),
            title = title.ifBlank { "Untitled session" },
            topic = topic,
            length = length,
            instructions = instructions,
            context = context,
            autoAnswer = autoAnswer,
            showTranscript = showTranscript,
            showChatBox = showChatBox
        )
        val all = loadAll()
        all.add(session)
        saveAll(all)
        return session
    }

    fun get(id: String): Session? = loadAll().find { it.id == id }

    fun update(session: Session) {
        val all = loadAll()
        val idx = all.indexOfFirst { it.id == session.id }
        if (idx >= 0) {
            session.updatedAt = System.currentTimeMillis()
            all[idx] = session
            saveAll(all)
        }
    }

    fun delete(id: String) {
        val all = loadAll()
        all.removeAll { it.id == id }
        saveAll(all)
    }
}
