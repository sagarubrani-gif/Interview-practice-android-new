package com.interviewpractice.app.data.ai

import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.ai.AiModel
import com.interviewpractice.app.domain.ai.AiProvider
import com.interviewpractice.app.domain.ai.AiProviderId
import com.interviewpractice.app.domain.ai.ChatMessage
import com.interviewpractice.app.domain.ai.ProviderConfig
import com.interviewpractice.app.domain.ai.StreamEvent
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

@Serializable
private data class ClaudeMessage(val role: String, val content: String)

@Serializable
private data class ClaudeRequest(
    val model: String,
    val system: String? = null,
    val messages: List<ClaudeMessage>,
    @SerialName("max_tokens") val maxTokens: Int = 4096,
    val stream: Boolean = true,
)

/**
 * Anthropic Claude, consumed as an SSE stream.
 *
 * Two shape differences from [OpenAiProvider] worth flagging: Claude takes the system prompt as a
 * top-level `system` field rather than a message with `role: "system"`, and its stream emits
 * typed events (`content_block_delta`, `message_stop`, ...) rather than one uniform chunk shape,
 * so the delta is read from `delta.text` guarded by a `type` check.
 */
@Singleton
class ClaudeProvider @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
) : AiProvider {

    override val id: AiProviderId = AiProviderId.CLAUDE

    override fun streamCompletion(
        config: ProviderConfig,
        messages: List<ChatMessage>,
    ): Flow<StreamEvent> = callbackFlow {
        val systemPrompt = messages.systemPrompt()
        val conversation = messages.conversationTurns()

        val requestBody = json.encodeToString(
            ClaudeRequest.serializer(),
            ClaudeRequest(model = config.model, system = systemPrompt, messages = conversation),
        )

        val request = Request.Builder()
            .url(MESSAGES_ENDPOINT)
            .addHeader("x-api-key", config.apiKey)
            .addHeader("anthropic-version", ANTHROPIC_VERSION)
            .addHeader("Content-Type", "application/json")
            .post(requestBody.toRequestBody("application/json".toMediaType()))
            .build()

        val call = httpClient.newCall(request)

        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                trySend(StreamEvent.Error(AppError.Network(e)))
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        trySend(StreamEvent.Error(res.toProviderError()))
                        close()
                        return
                    }

                    val body = res.body
                    if (body == null) {
                        trySend(StreamEvent.Error(AppError.Unknown(IllegalStateException("Empty response body"))))
                        close()
                        return
                    }

                    val full = StringBuilder()
                    try {
                        SseReader.read(body) { payload ->
                            val delta = parseDelta(payload) ?: return@read
                            if (delta.isNotEmpty()) {
                                full.append(delta)
                                trySend(StreamEvent.Delta(delta))
                            }
                        }
                        trySend(StreamEvent.Done(full.toString()))
                    } catch (e: IOException) {
                        trySend(StreamEvent.Error(AppError.Network(e)))
                    } finally {
                        close()
                    }
                }
            }
        })

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: ProviderConfig): AppResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val requestBody = json.encodeToString(
                    ClaudeRequest.serializer(),
                    ClaudeRequest(
                        model = config.model,
                        messages = listOf(ClaudeMessage(role = "user", content = "ping")),
                        maxTokens = 1,
                        stream = false,
                    ),
                )
                val request = Request.Builder()
                    .url(MESSAGES_ENDPOINT)
                    .addHeader("x-api-key", config.apiKey)
                    .addHeader("anthropic-version", ANTHROPIC_VERSION)
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody.toRequestBody("application/json".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        AppResult.Success(Unit)
                    } else {
                        AppResult.Failure(response.toProviderError())
                    }
                }
            } catch (e: IOException) {
                AppResult.Failure(AppError.Network(e))
            }
        }

    override suspend fun listModels(apiKey: String): AppResult<List<AiModel>> =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(MODELS_ENDPOINT)
                .addHeader("x-api-key", apiKey)
                .addHeader("anthropic-version", ANTHROPIC_VERSION)
                .get()
                .build()

            fetchModels(httpClient, request) { body ->
                // Anthropic returns newest first and every entry is a chat model, so the order is
                // kept as-is and nothing is filtered out.
                parseModelArray(
                    json = json,
                    body = body,
                    arrayKey = "data",
                    idKey = "id",
                    nameKey = "display_name",
                )
            }
        }

    /**
     * Claude's stream carries a `type` discriminator per event; only `content_block_delta` events
     * with a `text_delta` carry answer text. Every other event type (`message_start`,
     * `content_block_start`, `message_stop`, ...) is silently skipped.
     *
     * Block body rather than expression body: the early `return null` guard below is only legal
     * inside a block-bodied function in Kotlin.
     */
    private fun parseDelta(payload: String): String? {
        return try {
            val root = json.parseToJsonElement(payload).jsonObject
            val type = root["type"]?.jsonPrimitive?.content
            if (type != "content_block_delta") return null

            root["delta"]?.jsonObject?.get("text")?.jsonPrimitive?.content
        } catch (e: SerializationException) {
            null
        }
    }

    // Claude has no "system" role in the messages array; system prompts are pulled out to a
    // dedicated top-level field and concatenated if more than one is supplied.
    private fun List<ChatMessage>.systemPrompt(): String? = filter { it.role == ChatMessage.Role.SYSTEM }
        .joinToString("\n\n") { it.content }
        .ifBlank { null }

    private fun List<ChatMessage>.conversationTurns(): List<ClaudeMessage> =
        filter { it.role != ChatMessage.Role.SYSTEM }
            .map { ClaudeMessage(role = if (it.role == ChatMessage.Role.ASSISTANT) "assistant" else "user", content = it.content) }

    private companion object {
        const val MESSAGES_ENDPOINT = "https://api.anthropic.com/v1/messages"
        const val MODELS_ENDPOINT = "https://api.anthropic.com/v1/models"
        const val ANTHROPIC_VERSION = "2023-06-01"
    }
}
