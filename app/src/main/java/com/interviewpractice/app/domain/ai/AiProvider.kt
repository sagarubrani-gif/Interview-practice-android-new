package com.interviewpractice.app.domain.ai

import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.core.common.AppResult
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * Identifies a provider independent of any specific model. Serialised by name for storage (which
 * provider is selected, cooldown state), so entries may be added but not renamed or removed.
 */
@Serializable
enum class AiProviderId(val displayName: String) {
    OPENAI("OpenAI"),
    CLAUDE("Claude"),
    GEMINI("Gemini"),
}

/** One selectable model for a provider, shown in the model selector in AI settings. */
data class AiModel(val id: String, val displayName: String)

/**
 * An image sent alongside a question — typically a screenshot of a coding problem or a job
 * description pasted from the clipboard.
 *
 * Held as base64 rather than a URI because every provider's vision API takes inline base64, and
 * because a clipboard URI's read permission is scoped to the moment it was granted: resolving it
 * immediately and keeping the bytes avoids a SecurityException later when the request is actually
 * sent.
 */
data class ImageAttachment(
    val base64Data: String,
    val mimeType: String,
)

/** A single turn in a conversation sent to a provider. */
data class ChatMessage(
    val role: Role,
    val content: String,
    val images: List<ImageAttachment> = emptyList(),
) {
    enum class Role { SYSTEM, USER, ASSISTANT }
}

/**
 * One chunk of a streamed response. Providers emit a sequence of [Delta] as tokens arrive, then
 * exactly one terminal event: [Done] or [Error].
 */
sealed interface StreamEvent {
    data class Delta(val text: String) : StreamEvent
    data class Done(val fullText: String) : StreamEvent
    data class Error(val error: AppError) : StreamEvent
}

/**
 * A configured, ready-to-call provider endpoint. Distinct from [AiProviderId]: this pairs an id
 * with the account-specific configuration (key, model) needed to actually call it.
 */
data class ProviderConfig(
    val id: AiProviderId,
    val apiKey: String,
    val model: String,
)

/**
 * Uniform contract every AI backend implements. Adding a new provider means writing one class that
 * implements this interface and registering it in [com.interviewpractice.app.di.AiModule]; nothing
 * else in the app changes.
 *
 * Streaming rather than request/response: the chat screen renders answers token by token, and
 * every provider's chat completion API supports server-sent events for this, so it is the contract
 * rather than an optional extra. See ADR-004 in ARCHITECTURE.md for why OkHttp rather than
 * Retrofit is used to consume it.
 */
interface AiProvider {

    val id: AiProviderId

    /**
     * Streams a completion for [messages]. The returned [Flow] emits zero or more
     * [StreamEvent.Delta] followed by exactly one [StreamEvent.Done] or [StreamEvent.Error]; it
     * never throws.
     *
     * Cancelling collection of the flow must cancel the underlying HTTP call, not just stop
     * reading from it, since these connections are held open for the duration of generation.
     */
    fun streamCompletion(
        config: ProviderConfig,
        messages: List<ChatMessage>,
    ): Flow<StreamEvent>

    /**
     * A minimal, non-streaming call used only to validate that [config] actually works — the key
     * is accepted and the model id is valid. Used by the AI settings screen's "Test connection"
     * action so a bad key or a retired model surfaces immediately rather than on the first real
     * practice session.
     */
    suspend fun testConnection(config: ProviderConfig): AppResult<Unit>

    /**
     * Asks the provider which models this key can actually use.
     *
     * Fetched rather than hardcoded because a baked-in list goes stale silently and fails as an
     * opaque HTTP 404 ("model not found") that looks like an auth problem. Providers retire model
     * ids on their own schedule, so the only list guaranteed to be correct is the one the account
     * reports right now.
     */
    suspend fun listModels(apiKey: String): AppResult<List<AiModel>>
}
