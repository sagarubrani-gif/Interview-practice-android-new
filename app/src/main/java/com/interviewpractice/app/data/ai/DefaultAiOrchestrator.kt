package com.interviewpractice.app.data.ai

import com.interviewpractice.app.core.common.AppError
import com.interviewpractice.app.domain.ai.AiOrchestrator
import com.interviewpractice.app.domain.ai.AiProvider
import com.interviewpractice.app.domain.ai.AiProviderId
import com.interviewpractice.app.domain.ai.ChatMessage
import com.interviewpractice.app.domain.ai.ProviderConfig
import com.interviewpractice.app.domain.ai.StreamEvent
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Drives fallback across configured providers in priority order, with a cooldown so a single
 * flaky provider does not add latency to every subsequent request.
 *
 * Cooldown state is held in memory rather than persisted: it is meant to skip a provider for the
 * next few minutes after a failure, not to survive process death, and persisting it would add a
 * DataStore round trip to every request for no real benefit.
 */
@Singleton
class DefaultAiOrchestrator @Inject constructor(
    private val apiKeyStore: ApiKeyStore,
    private val modelDefaults: ProviderModelDefaults,
    private val providers: Map<AiProviderId, @JvmSuppressWildcards AiProvider>,
) : AiOrchestrator {

    /** Provider id -> timestamp (millis) it is skipped until. */
    private val cooldownUntil = ConcurrentHashMap<AiProviderId, Long>()

    override fun hasAnyProviderConfigured(): Boolean =
        apiKeyStore.configuredProviders().isNotEmpty()

    override fun streamCompletion(messages: List<ChatMessage>): Flow<StreamEvent> = flow {
        val candidates = PRIORITY_ORDER
            .filter { apiKeyStore.hasKey(it) }
            .sortedBy { isOnCooldown(it) } // providers not on cooldown are tried first

        if (candidates.isEmpty()) {
            emit(StreamEvent.Error(AppError.Unknown(IllegalStateException("No AI provider configured"))))
            return@flow
        }

        var lastError: StreamEvent.Error? = null

        for (providerId in candidates) {
            val provider = providers[providerId] ?: continue
            val config = ProviderConfig(
                id = providerId,
                apiKey = apiKeyStore.getKey(providerId).orEmpty(),
                model = modelDefaults.modelFor(providerId),
            )

            var sawDelta = false
            var terminalError: StreamEvent.Error? = null

            provider.streamCompletion(config, messages).collect { event ->
                when (event) {
                    is StreamEvent.Delta -> {
                        sawDelta = true
                        emit(event)
                    }
                    is StreamEvent.Done -> emit(event)
                    is StreamEvent.Error -> terminalError = event
                }
            }

            if (terminalError == null) return@flow // this provider completed successfully

            // A provider that already streamed content and then failed mid-stream is not retried:
            // falling back at that point would duplicate partial text in the UI. Only a failure
            // before any content was emitted is safe to retry on the next provider.
            if (sawDelta) {
                emit(terminalError)
                return@flow
            }

            if (!isRetryable(terminalError.error)) {
                emit(terminalError)
                return@flow
            }

            placeOnCooldown(providerId)
            lastError = terminalError
        }

        // Every configured provider was tried and failed before producing any content.
        lastError?.let { emit(it) }
    }

    /**
     * Whether a failure on one provider should be treated as "try the next configured provider"
     * rather than "give up entirely".
     *
     * [AppError.Unauthorized] is included deliberately: it used to stop the whole request, which
     * meant one bad or placeholder key ahead of a perfectly working one (in [PRIORITY_ORDER])
     * made every practice session fail with "provider rejected the API key" even though a working
     * key was configured. A misconfigured credential should be skipped past, the same as a
     * temporary outage - the person can still find out about it via "Test connection" in settings,
     * which tests one provider in isolation rather than through the fallback chain.
     */
    private fun isRetryable(error: AppError): Boolean = when (error) {
        is AppError.Network, is AppError.RateLimited, AppError.Unauthorized -> true
        is AppError.Http -> error.code >= 500
        else -> false
    }

    private fun isOnCooldown(providerId: AiProviderId): Boolean {
        val until = cooldownUntil[providerId] ?: return false
        return System.currentTimeMillis() < until
    }

    private fun placeOnCooldown(providerId: AiProviderId) {
        cooldownUntil[providerId] = System.currentTimeMillis() + COOLDOWN_MILLIS
    }

    private companion object {
        // Matches the order providers are introduced in the master spec: OpenAI, Claude, Gemini.
        val PRIORITY_ORDER = listOf(AiProviderId.OPENAI, AiProviderId.CLAUDE, AiProviderId.GEMINI)
        const val COOLDOWN_MILLIS = 5 * 60 * 1000L
    }
}
