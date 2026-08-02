package com.interviewpractice.app.data.ai

import com.interviewpractice.app.domain.ai.AiProviderId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Default model per provider. Not user-configurable yet — that is part of the "unlimited custom
 * provider support" work item, which replaces this whole file with per-provider user settings.
 * Until then these are reasonable current defaults for each vendor's fast/cheap tier, since this
 * is an interview-practice tool rather than a benchmark of model quality.
 */
@Singleton
class ProviderModelDefaults @Inject constructor() {
    fun modelFor(provider: AiProviderId): String = when (provider) {
        AiProviderId.OPENAI -> "gpt-4o-mini"
        AiProviderId.CLAUDE -> "claude-3-5-haiku-20241022"
        AiProviderId.GEMINI -> "gemini-2.0-flash"
    }
}
