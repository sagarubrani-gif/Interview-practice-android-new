package com.example.practiceapp.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class ChatTurn(val role: String, val content: String)
class ProviderException(val provider: String, message: String) : Exception(message)

// ---- Request DTOs (typed, so kotlinx.serialization handles all escaping correctly) ----

@Serializable
private data class AnthropicMsg(val role: String, val content: String)
@Serializable
private data class AnthropicRequest(
    val model: String,
    val max_tokens: Int = 2048,
    val stream: Boolean = true,
    val system: String,
    val messages: List<AnthropicMsg>
)

@Serializable
private data class OpenAIMsg(val role: String, val content: String)
@Serializable
private data class OpenAIRequest(
    val model: String,
    val stream: Boolean = true,
    val messages: List<OpenAIMsg>
)

@Serializable
private data class GeminiPart(val text: String)
@Serializable
private data class GeminiContent(val role: String, val parts: List<GeminiPart>)
@Serializable
private data class GeminiSystemInstruction(val parts: List<GeminiPart>)
@Serializable
private data class GeminiRequest(
    val contents: List<GeminiContent>,
    val systemInstruction: GeminiSystemInstruction
)

object AiClient {
    private val client = OkHttpClient.Builder()
        .readTimeout(120, TimeUnit.SECONDS)
        .build()
    private val jsonMedia = "application/json".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    fun streamAnthropic(apiKey: String, model: String, system: String, messages: List<ChatTurn>): Flow<String> = flow {
        val reqBody = AnthropicRequest(
            model = model,
            system = system,
            messages = messages.map { AnthropicMsg(it.role, it.content) }
        )
        val request = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .addHeader("x-api-key", apiKey)
            .addHeader("anthropic-version", "2023-06-01")
            .addHeader("content-type", "application/json")
            .post(json.encodeToString(reqBody).toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val err = response.body?.string() ?: "unknown error"
                throw ProviderException("anthropic", "HTTP ${response.code}: $err")
            }
            val source = response.body!!.source()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]" || data.isEmpty()) continue
                try {
                    val obj = json.parseToJsonElement(data).jsonObject
                    if (obj["type"]?.jsonPrimitive?.contentOrNull == "content_block_delta") {
                        val text = obj["delta"]?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                        if (text != null) emit(text)
                    }
                } catch (_: Exception) { }
            }
        }
    }.flowOn(Dispatchers.IO)

    fun streamOpenAI(apiKey: String, model: String, system: String, messages: List<ChatTurn>): Flow<String> = flow {
        val allMessages = listOf(OpenAIMsg("system", system)) + messages.map { OpenAIMsg(it.role, it.content) }
        val reqBody = OpenAIRequest(model = model, messages = allMessages)
        val request = Request.Builder()
            .url("https://api.openai.com/v1/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("content-type", "application/json")
            .post(json.encodeToString(reqBody).toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val err = response.body?.string() ?: "unknown error"
                throw ProviderException("openai", "HTTP ${response.code}: $err")
            }
            val source = response.body!!.source()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]" || data.isEmpty()) continue
                try {
                    val obj = json.parseToJsonElement(data).jsonObject
                    val choices = obj["choices"]?.jsonArray
                    val delta = choices?.getOrNull(0)?.jsonObject
                        ?.get("delta")?.jsonObject
                        ?.get("content")?.jsonPrimitive?.contentOrNull
                    if (delta != null) emit(delta)
                } catch (_: Exception) { }
            }
        }
    }.flowOn(Dispatchers.IO)

    fun streamGemini(apiKey: String, model: String, system: String, messages: List<ChatTurn>): Flow<String> = flow {
        val contents = messages.map {
            GeminiContent(role = if (it.role == "assistant") "model" else "user", parts = listOf(GeminiPart(it.content)))
        }
        val reqBody = GeminiRequest(contents = contents, systemInstruction = GeminiSystemInstruction(listOf(GeminiPart(system))))
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse")
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("content-type", "application/json")
            .post(json.encodeToString(reqBody).toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val err = response.body?.string() ?: "unknown error"
                throw ProviderException("gemini", "HTTP ${response.code}: $err")
            }
            val source = response.body!!.source()
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty()) continue
                try {
                    val obj = json.parseToJsonElement(data).jsonObject
                    val text = obj["candidates"]?.jsonArray?.getOrNull(0)?.jsonObject
                        ?.get("content")?.jsonObject
                        ?.get("parts")?.jsonArray?.getOrNull(0)?.jsonObject
                        ?.get("text")?.jsonPrimitive?.contentOrNull
                    if (text != null) emit(text)
                } catch (_: Exception) { }
            }
        }
    }.flowOn(Dispatchers.IO)
}
