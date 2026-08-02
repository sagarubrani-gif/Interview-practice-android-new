package com.interviewpractice.app.di

import com.interviewpractice.app.domain.ai.AiProviderId
import dagger.MapKey

/** Hilt map key annotation used to build the `Map<AiProviderId, AiProvider>` in [AiModule]. */
@MapKey
annotation class AiProviderKey(val value: AiProviderId)
