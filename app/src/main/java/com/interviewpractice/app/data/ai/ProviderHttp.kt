package com.interviewpractice.app.data.ai

import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import com.interviewpractice.app.domain.ai.AiModel
import java.io.IOException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Shared helpers for the three provider implementations.
 *
 * Model listing in particular follows the same shape everywhere — GET, parse a JSON array, map to
 * [AiModel] — differing only in URL, auth header, and JSON path, so the plumbing lives here rather
 * than being written three times.
 */
internal object ProviderHttp {

    /** Maps an unsuccessful response onto an [AppError], including the status code for diagnosis. */
    fun Response.toAppError(): AppError {
        val bodyText = body?.string()
        return when (code) {
            401, 403 -> AppError.Unauthorized
            404 -> AppError.Http(404, bodyText)
            429 -> AppError.RateLimited(retryAfterSeconds = header("Retry-After")?.toLongOrNull())
            else -> AppError.Http(code, bodyText)
        }
    }

    /**
     * Performs a GET and hands the body to [parse].
     *
     * @param parse receives the raw JSON body and returns the models it contains.
     */
    inline fun fetchModels(
        httpClient: OkHttpClient,
        request: Request,
        parse: (String) -> List<AiModel>,
    ): AppResult<List<AiModel>> = try {
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                AppResult.Failure(response.toAppError())
            } else {
                val body = response.body?.string()
                if (body.isNullOrBlank()) {
                    AppResult.Failure(AppError.Serialization(null))
                } else {
                    AppResult.Success(parse(body))
                }
            }
        }
    } catch (e: IOException) {
        AppResult.Failure(AppError.Network(e))
    } catch (e: SerializationException) {
        AppResult.Failure(AppError.Serialization(e))
    }

    /**
     * Reads a list of `{ id, display_name }`-shaped objects from a JSON body.
     *
     * @param arrayKey the top-level key holding the array
     * @param idKey the field carrying the model id
     * @param nameKey optional field carrying a human-readable name
     */
    fun parseModelArray(
        json: Json,
        body: String,
        arrayKey: String,
        idKey: String = "id",
        nameKey: String? = null,
        transformId: (String) -> String = { it },
        include: (String) -> Boolean = { true },
    ): List<AiModel> {
        val root = json.parseToJsonElement(body).jsonObject
        val array = root[arrayKey]?.jsonArray ?: return emptyList()

        return array.mapNotNull { element ->
            val obj = element.jsonObject
            val rawId = obj[idKey]?.jsonPrimitive?.content ?: return@mapNotNull null
            val id = transformId(rawId)
            if (!include(id)) return@mapNotNull null

            val name = nameKey
                ?.let { obj[it]?.jsonPrimitive?.content }
                ?.takeIf { it.isNotBlank() }
                ?: id

            AiModel(id = id, displayName = name)
        }
    }

    /**
     * Filters OpenAI's catalogue down to chat models.
     *
     * The /v1/models response includes embeddings, speech, image and moderation models, none of
     * which can serve a chat completion — offering them in the selector would just produce a
     * confusing failure when one was picked.
     */
    fun isLikelyChatModel(id: String): Boolean {
        val lower = id.lowercase()
        val excluded = listOf(
            "embed", "whisper", "tts", "dall-e", "moderation",
            "audio", "realtime", "image", "transcribe", "search", "babbage", "davinci",
        )
        return excluded.none { lower.contains(it) }
    }
}
