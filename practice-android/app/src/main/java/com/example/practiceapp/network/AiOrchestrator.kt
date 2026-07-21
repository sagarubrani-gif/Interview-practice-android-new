package com.example.practiceapp.network

import com.example.practiceapp.data.ApiKeyStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

sealed class StreamEvent {
    data class Provider(val name: String) : StreamEvent()
    data class Chunk(val text: String) : StreamEvent()
    data class Error(val message: String) : StreamEvent()
}

private val PROVIDER_ORDER = listOf("anthropic", "gemini", "openai")
private const val ANTHROPIC_MODEL = "claude-sonnet-5"
private const val GEMINI_MODEL = "gemini-3.1-flash-lite"
private const val OPENAI_MODEL = "gpt-4o"
private const val COOLDOWN_MS = 60_000L

class AiOrchestrator(private val keyStore: ApiKeyStore) {
    private val cooldowns = mutableMapOf<String, Long>()

    private fun onCooldown(provider: String) = (cooldowns[provider] ?: 0L) > System.currentTimeMillis()
    private fun setCooldown(provider: String) { cooldowns[provider] = System.currentTimeMillis() + COOLDOWN_MS }

    private fun flowFor(provider: String, key: String, system: String, messages: List<ChatTurn>): Flow<String> =
        when (provider) {
            "anthropic" -> AiClient.streamAnthropic(key, ANTHROPIC_MODEL, system, messages)
            "gemini" -> AiClient.streamGemini(key, GEMINI_MODEL, system, messages)
            else -> AiClient.streamOpenAI(key, OPENAI_MODEL, system, messages)
        }

    /** Streams an answer, trying providers in order with automatic fallback. */
    fun streamAnswer(system: String, messages: List<ChatTurn>): Flow<StreamEvent> = flow {
        val errors = mutableListOf<String>()
        for (provider in PROVIDER_ORDER) {
            val key = keyStore.get(provider)
            if (key.isNullOrBlank()) { errors.add("$provider: no key set"); continue }
            if (onCooldown(provider)) { errors.add("$provider: cooling down after a recent failure"); continue }
            try {
                emit(StreamEvent.Provider(provider))
                flowFor(provider, key, system, messages).collect { chunk -> emit(StreamEvent.Chunk(chunk)) }
                return@flow
            } catch (e: Exception) {
                errors.add("$provider: ${e.message}")
                setCooldown(provider)
            }
        }
        emit(StreamEvent.Error(errors.joinToString(" | ").ifBlank { "No provider available" }))
    }

    /** Single, non-streamed call (used for feedback + tailored question generation). */
    suspend fun callOnce(system: String, messages: List<ChatTurn>): String {
        val errors = mutableListOf<String>()
        for (provider in PROVIDER_ORDER) {
            val key = keyStore.get(provider) ?: continue
            if (onCooldown(provider)) continue
            try {
                val sb = StringBuilder()
                flowFor(provider, key, system, messages).collect { sb.append(it) }
                return sb.toString()
            } catch (e: Exception) {
                errors.add("$provider: ${e.message}")
                setCooldown(provider)
            }
        }
        throw Exception(errors.joinToString(" | ").ifBlank { "No provider available. Add an API key in Settings." })
    }
}
