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
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * OpenAI chat completions, consumed as an SSE stream.
 *
 * This class is the reference shape for [AiProvider] implementations: build the request body,
 * open the call, hand the response body to [SseReader], translate each provider-specific chunk
 * into [StreamEvent], map failures onto [AppError]. Claude and Gemini differ only in request
 * shape and chunk parsing.
 *
 * Request bodies are built as JSON rather than from fixed data classes because a message's
 * `content` is either a plain string or an array of typed parts depending on whether images are
 * attached, and the three providers disagree on the shape of those parts.
 */
@Singleton
class OpenAiProvider @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
) : AiProvider {

    override val id: AiProviderId = AiProviderId.OPENAI

    override fun streamCompletion(
        config: ProviderConfig,
        messages: List<ChatMessage>,
    ): Flow<StreamEvent> = callbackFlow {
        val request = buildRequest(config, messages, stream = true, maxTokens = null)
        val call = httpClient.newCall(request)

        // enqueue rather than execute: this keeps the callback on OkHttp's dispatcher thread
        // pool rather than blocking a coroutine dispatcher thread while the connection opens.
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                trySend(StreamEvent.Error(AppError.Network(e)))
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { res ->
                    if (!res.isSuccessful) {
                        trySend(StreamEvent.Error(res.toProviderError(json)))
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

        // Cancelling collection must cancel the in-flight HTTP call, not just stop reading from
        // it, since the connection is held open for the duration of generation.
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: ProviderConfig): AppResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val request = buildRequest(
                    config = config,
                    messages = listOf(ChatMessage(ChatMessage.Role.USER, "ping")),
                    stream = false,
                    maxTokens = 1,
                )
                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        AppResult.Success(Unit)
                    } else {
                        AppResult.Failure(response.toProviderError(json))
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
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
                .build()

            fetchModels(httpClient, request, json) { body ->
                parseModelArray(
                    json = json,
                    body = body,
                    arrayKey = "data",
                    idKey = "id",
                    include = ::isLikelyChatModel,
                ).sortedBy { it.id }
            }
        }

    private fun buildRequest(
        config: ProviderConfig,
        messages: List<ChatMessage>,
        stream: Boolean,
        maxTokens: Int?,
    ): Request {
        val payload = buildJsonObject {
            put("model", config.model)
            put("stream", stream)
            maxTokens?.let { put("max_tokens", it) }
            putJsonArray("messages") {
                messages.forEach { message -> add(message.toOpenAiJson()) }
            }
        }

        return Request.Builder()
            .url(CHAT_ENDPOINT)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
    }

    /**
     * OpenAI accepts `content` as a bare string or as an array of parts. The string form is used
     * when there are no images, since it is what every existing text-only request already sends.
     */
    private fun ChatMessage.toOpenAiJson(): JsonObject = buildJsonObject {
        put(
            "role",
            when (role) {
                ChatMessage.Role.SYSTEM -> "system"
                ChatMessage.Role.USER -> "user"
                ChatMessage.Role.ASSISTANT -> "assistant"
            },
        )

        if (images.isEmpty()) {
            put("content", content)
        } else {
            putJsonArray("content") {
                add(
                    buildJsonObject {
                        put("type", "text")
                        put("text", content)
                    },
                )
                images.forEach { image ->
                    add(
                        buildJsonObject {
                            put("type", "image_url")
                            putJsonObject("image_url") {
                                // OpenAI takes inline images as a data URL rather than raw base64.
                                put("url", "data:${image.mimeType};base64,${image.base64Data}")
                            }
                        },
                    )
                }
            }
        }
    }

    /** Extracts the text delta from one `chat.completion.chunk` SSE payload. Malformed chunks are
     *  skipped rather than failing the whole stream. */
    private fun parseDelta(payload: String): String? = try {
        json.parseToJsonElement(payload).jsonObject["choices"]?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("delta")
            ?.jsonObject
            ?.get("content")
            ?.jsonPrimitive
            ?.content
    } catch (e: SerializationException) {
        null
    }

    private companion object {
        const val CHAT_ENDPOINT = "https://api.openai.com/v1/chat/completions"
        const val MODELS_ENDPOINT = "https://api.openai.com/v1/models"
    }
}
