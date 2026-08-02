package com.interviewpractice.app.domain.ai

import kotlinx.coroutines.flow.Flow

/**
 * Selects a provider and drives fallback across the account's configured providers.
 *
 * The orchestrator is the only entry point the chat feature calls; it is what makes "support
 * multiple AI providers with automatic fallback" true from the caller's side without the chat
 * screen knowing anything about which providers exist or their cooldown state.
 */
interface AiOrchestrator {

    /**
     * Streams a completion using the account's preferred configured provider. On a retryable
     * failure (network error, 5xx, rate limit) the orchestrator falls back to the next configured
     * provider in priority order and starts a fresh stream, rather than surfacing the failure.
     * [StreamEvent.Error] is only emitted once every configured provider has been exhausted.
     *
     * A provider that fails is placed on cooldown and skipped by subsequent calls until the
     * cooldown expires, so a single flaky provider does not add latency to every request.
     */
    fun streamCompletion(messages: List<ChatMessage>): Flow<StreamEvent>

    /** Whether at least one provider has an API key configured. */
    fun hasAnyProviderConfigured(): Boolean
}
