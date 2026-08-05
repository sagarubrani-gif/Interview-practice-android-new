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
import kotlinx.serialization.json.jsonArray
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
private data class OpenAiMessage(val role: String, val content: String)

@Serializable
private data class OpenAiRequest(
    val model: String,
    val messages: List<OpenAiMessage>,
    val stream: Boolean = true,
    @SerialName("max_tokens") val maxTokens: Int? = null,
)

/**
 * OpenAI chat completions, consumed as an SSE stream.
 *
 * This class is the reference shape for [AiProvider] implementations: build the request body,
 * open the call, hand the response body to [SseReader], translate each provider-specific chunk
 * into [StreamEvent], map failures onto [AppError]. Claude and Gemini differ only in request
 * shape and chunk parsing.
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
        val requestBody = json.encodeToString(
            OpenAiRequest.serializer(),
            OpenAiRequest(
                model = config.model,
                messages = messages.map { it.toOpenAiMessage() },
            ),
        )

        val request = Request.Builder()
            .url(CHAT_ENDPOINT)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(requestBody.toRequestBody("application/json".toMediaType()))
            .build()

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
                        trySend(StreamEvent.Error(res.toAppError()))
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
                val requestBody = json.encodeToString(
                    OpenAiRequest.serializer(),
                    OpenAiRequest(
                        model = config.model,
                        messages = listOf(OpenAiMessage(role = "user", content = "ping")),
                        stream = false,
                        maxTokens = 1,
                    ),
                )
                val request = Request.Builder()
                    .url(CHAT_ENDPOINT)
                    .addHeader("Authorization", "Bearer ${config.apiKey}")
                    .addHeader("Content-Type", "application/json")
                    .post(requestBody.toRequestBody("application/json".toMediaType()))
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        AppResult.Success(Unit)
                    } else {
                        AppResult.Failure(response.toAppError())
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

            ProviderHttp.fetchModels(httpClient, request) { body ->
                ProviderHttp.parseModelArray(
                    json = json,
                    body = body,
                    arrayKey = "data",
                    idKey = "id",
                    // OpenAI's catalogue includes embeddings, speech and image models, none of
                    // which can serve a chat completion.
                    include = ProviderHttp::isLikelyChatModel,
                ).sortedBy { it.id }
            }
        }

    /** Extracts the text delta from one `chat.completion.chunk` SSE payload. Malformed chunks are
     *  skipped rather than failing the whole stream. */
    private fun parseDelta(payload: String): String? = try {
        val root = json.parseToJsonElement(payload).jsonObject
        root["choices"]?.jsonArray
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

    private fun Response.toAppError(): AppError = with(ProviderHttp) { toAppError() }

    private fun ChatMessage.toOpenAiMessage() = OpenAiMessage(
        role = when (role) {
            ChatMessage.Role.SYSTEM -> "system"
            ChatMessage.Role.USER -> "user"
            ChatMessage.Role.ASSISTANT -> "assistant"
        },
        content = content,
    )

    private companion object {
        const val CHAT_ENDPOINT = "https://api.openai.com/v1/chat/completions"
        const val MODELS_ENDPOINT = "https://api.openai.com/v1/models"
    }
}
