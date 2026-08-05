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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Google Gemini, consumed as an SSE stream.
 *
 * Two shape differences from the other providers worth flagging: the API key is a URL query
 * parameter rather than a header, and Gemini has no distinct system role - a system prompt is
 * folded into the first user turn, since `generateContent` only recognises `user` and `model`.
 * Each SSE payload here is a full partial response object; the emitted text for that chunk is
 * read fresh from `candidates[0].content.parts[0].text` each time. Unlike OpenAI/Claude, this is
 * already just the new piece for that chunk, not the cumulative text so far.
 */
@Singleton
class GeminiProvider @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
) : AiProvider {

    override val id: AiProviderId = AiProviderId.GEMINI

    override fun streamCompletion(
        config: ProviderConfig,
        messages: List<ChatMessage>,
    ): Flow<StreamEvent> = callbackFlow {
        val url = "$BASE_URL/${config.model}:streamGenerateContent".toHttpUrl()
            .newBuilder()
            .addQueryParameter("alt", "sse")
            .addQueryParameter("key", config.apiKey)
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader("Content-Type", "application/json")
            .post(
                buildPayload(messages).toString()
                    .toRequestBody("application/json".toMediaType()),
            )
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

        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    override suspend fun testConnection(config: ProviderConfig): AppResult<Unit> =
        withContext(Dispatchers.IO) {
            try {
                // Non-streaming endpoint for the test: no streamGenerateContent, no alt=sse.
                val url = "$BASE_URL/${config.model}:generateContent".toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("key", config.apiKey)
                    .build()

                val payload = buildPayload(listOf(ChatMessage(ChatMessage.Role.USER, "ping")))

                val request = Request.Builder()
                    .url(url)
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toString().toRequestBody("application/json".toMediaType()))
                    .build()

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
            val url = BASE_URL.toHttpUrl()
                .newBuilder()
                .addQueryParameter("key", apiKey)
                .addQueryParameter("pageSize", "200")
                .build()

            val request = Request.Builder().url(url).get().build()

            fetchModels(httpClient, request, json) { body ->
                // Gemini ids arrive prefixed ("models/gemini-2.0-flash") but the generateContent
                // URL needs them bare, so the prefix is stripped here rather than at call time.
                val generative = generativeModelIds(body)
                parseModelArray(
                    json = json,
                    body = body,
                    arrayKey = "models",
                    idKey = "name",
                    nameKey = "displayName",
                    transformId = { it.removePrefix("models/") },
                    include = { id -> generative.isEmpty() || id in generative },
                )
            }
        }

    /**
     * Ids of models that advertise `generateContent`.
     *
     * Gemini's catalogue also contains embedding and other non-chat models, which 404 if selected
     * for a completion. Computed once per response rather than re-parsing the whole body per model.
     */
    private fun generativeModelIds(body: String): Set<String> = try {
        json.parseToJsonElement(body).jsonObject["models"]?.jsonArray
            ?.mapNotNull { element ->
                val obj = element.jsonObject
                val methods = obj["supportedGenerationMethods"]?.jsonArray ?: return@mapNotNull null
                val supportsChat = methods.any { it.jsonPrimitive.content == "generateContent" }
                if (!supportsChat) return@mapNotNull null
                obj["name"]?.jsonPrimitive?.content?.removePrefix("models/")
            }
            ?.toSet()
            .orEmpty()
    } catch (e: SerializationException) {
        emptySet()
    }

    private fun buildPayload(messages: List<ChatMessage>): JsonObject {
        val systemPrompt = messages
            .filter { it.role == ChatMessage.Role.SYSTEM }
            .joinToString("\n\n") { it.content }
        val conversation = messages.filter { it.role != ChatMessage.Role.SYSTEM }

        return buildJsonObject {
            putJsonArray("contents") {
                conversation.forEachIndexed { index, message ->
                    val text = if (index == 0 && systemPrompt.isNotBlank()) {
                        "$systemPrompt\n\n${message.content}"
                    } else {
                        message.content
                    }
                    add(
                        buildJsonObject {
                            put(
                                "role",
                                if (message.role == ChatMessage.Role.ASSISTANT) "model" else "user",
                            )
                            putJsonArray("parts") {
                                add(buildJsonObject { put("text", text) })
                                message.images.forEach { image ->
                                    add(
                                        buildJsonObject {
                                            putJsonObject("inline_data") {
                                                put("mime_type", image.mimeType)
                                                put("data", image.base64Data)
                                            }
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    private fun parseDelta(payload: String): String? = try {
        json.parseToJsonElement(payload).jsonObject["candidates"]?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("content")
            ?.jsonObject
            ?.get("parts")
            ?.jsonArray
            ?.firstOrNull()
            ?.jsonObject
            ?.get("text")
            ?.jsonPrimitive
            ?.content
    } catch (e: SerializationException) {
        null
    }

    private companion object {
        const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models"
    }
}
