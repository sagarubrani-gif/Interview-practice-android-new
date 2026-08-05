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
 * The API key travels in an `x-goog-api-key` header rather than a `?key=` query parameter. Both
 * are accepted by Google, but a key in a URL ends up in proxy logs, crash reports and anywhere
 * else the request line is recorded — a header does not. This is also the form that was verified
 * working in the earlier prototype of this app.
 *
 * Gemini has no distinct system role, so a system prompt is folded into the first user turn:
 * `generateContent` only recognises `user` and `model`. Each SSE payload is a full partial
 * response object, and the text read from it is already just the new piece for that chunk, not
 * the cumulative text so far.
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
            .build()

        val request = Request.Builder()
            .url(url)
            .addHeader(API_KEY_HEADER, config.apiKey)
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
                // Deliberately the STREAMING endpoint, matching what a real answer uses. Testing
                // against :generateContent proved misleading: a model can accept a one-shot
                // request and still fail when streamed, so the test reported success for a
                // configuration that could not actually answer anything.
                val url = "$BASE_URL/${config.model}:streamGenerateContent".toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("alt", "sse")
                    .build()

                val payload = buildPayload(listOf(ChatMessage(ChatMessage.Role.USER, "ping")))

                val request = Request.Builder()
                    .url(url)
                    .addHeader(API_KEY_HEADER, config.apiKey)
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
                .addQueryParameter("pageSize", "200")
                .build()

            val request = Request.Builder()
                .url(url)
                .addHeader(API_KEY_HEADER, apiKey)
                .get()
                .build()

            fetchModels(httpClient, request, json) { body ->
                // Gemini ids arrive prefixed ("models/gemini-3.1-flash-lite") but the endpoint
                // needs them bare, so the prefix is stripped here rather than at call time.
                val streamable = streamableModelIds(body)
                parseModelArray(
                    json = json,
                    body = body,
                    arrayKey = "models",
                    idKey = "name",
                    nameKey = "displayName",
                    transformId = { it.removePrefix("models/") },
                    include = { id -> streamable.isEmpty() || id in streamable },
                )
            }
        }

    /**
     * Ids of models that advertise `streamGenerateContent`.
     *
     * Filtering on the streaming method specifically, not just `generateContent`: this app only
     * ever streams, so a model that supports one-shot generation but not streaming would appear
     * selectable and then fail on every real answer.
     */
    private fun streamableModelIds(body: String): Set<String> = try {
        json.parseToJsonElement(body).jsonObject["models"]?.jsonArray
            ?.mapNotNull { element ->
                val obj = element.jsonObject
                val methods = obj["supportedGenerationMethods"]?.jsonArray ?: return@mapNotNull null
                val streams = methods.any { it.jsonPrimitive.content == "streamGenerateContent" }
                if (!streams) return@mapNotNull null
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
        const val API_KEY_HEADER = "x-goog-api-key"
    }
}
