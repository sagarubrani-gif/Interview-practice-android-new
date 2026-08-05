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

// Shared helpers for the three provider implementations. Declared as top-level functions rather
// than members of an object so call sites can import them directly - an extension with the same
// name nested inside an object invites accidental self-recursion at the call site.

/**
 * Maps an unsuccessful response onto an [AppError], pulling out the provider's own error message
 * where possible.
 *
 * 403 is deliberately NOT treated as a rejected key on its own. Google returns 403 for quota
 * exhaustion, a disabled API, and models a key has no access to, and reporting all of those as
 * "key rejected" sends people to regenerate a credential that was never the problem. Only 401, or
 * a 403 whose body actually names the key, is reported as an auth failure.
 */
internal fun Response.toProviderError(json: Json? = null): AppError {
    val bodyText = body?.string()
    val detail = json?.let { extractErrorMessage(it, bodyText) }

    return when {
        code == 401 -> AppError.Unauthorized
        code == 403 && mentionsApiKey(detail ?: bodyText) -> AppError.Unauthorized
        code == 429 -> AppError.RateLimited(
            retryAfterSeconds = header("Retry-After")?.toLongOrNull(),
            detail = detail,
        )
        else -> AppError.Http(code, bodyText, detail)
    }
}

/** Whether an error body is actually about the credential rather than quota or access. */
private fun mentionsApiKey(text: String?): Boolean {
    if (text.isNullOrBlank()) return false
    val lower = text.lowercase()
    return listOf("api key", "api_key", "invalid key", "unauthorized", "authentication")
        .any { lower.contains(it) }
}

/** Best-effort read of `error.message` from a provider error body. */
internal fun extractErrorMessage(json: Json, body: String?): String? {
    if (body.isNullOrBlank()) return null
    return try {
        json.parseToJsonElement(body)
            .jsonObject["error"]
            ?.jsonObject
            ?.get("message")
            ?.jsonPrimitive
            ?.content
            ?.takeIf { it.isNotBlank() }
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}

/** Performs a GET and hands the body to [parse]. */
internal inline fun fetchModels(
    httpClient: OkHttpClient,
    request: Request,
    json: Json,
    parse: (String) -> List<AiModel>,
): AppResult<List<AiModel>> = try {
    httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
            AppResult.Failure(response.toProviderError(json))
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
 * Reads a list of model objects from a JSON body.
 *
 * @param arrayKey the top-level key holding the array
 * @param idKey the field carrying the model id
 * @param nameKey optional field carrying a human-readable name
 * @param transformId applied to each raw id, for providers that prefix them
 * @param include filter applied after [transformId]
 */
internal fun parseModelArray(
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
 * The /v1/models response includes embeddings, speech, image and moderation models, none of which
 * can serve a chat completion - offering them in the selector would only produce a confusing
 * failure when one was picked.
 */
internal fun isLikelyChatModel(id: String): Boolean {
    val lower = id.lowercase()
    val excluded = listOf(
        "embed", "whisper", "tts", "dall-e", "moderation",
        "audio", "realtime", "image", "transcribe", "babbage", "davinci",
    )
    return excluded.none { lower.contains(it) }
}
