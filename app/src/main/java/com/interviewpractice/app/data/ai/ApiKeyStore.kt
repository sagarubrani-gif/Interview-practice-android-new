package com.interviewpractice.app.data.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.interviewpractice.app.domain.ai.AiProviderId
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores user-supplied AI provider API keys.
 *
 * Deliberately EncryptedSharedPreferences, not DataStore: DataStore has no encryption of its own
 * and everything else in this app is a JSON blob written to a plain file. An API key is exactly
 * the sensitive-data case that pattern is wrong for. Master key material lives in the Android
 * Keystore and never touches app storage directly.
 */
@Singleton
class ApiKeyStore @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences by lazy {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "ai_provider_keys",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun getKey(provider: AiProviderId): String? = prefs.getString(provider.name, null)

    fun setKey(provider: AiProviderId, apiKey: String) {
        prefs.edit().putString(provider.name, apiKey.trim()).apply()
    }

    fun clearKey(provider: AiProviderId) {
        prefs.edit().remove(provider.name).apply()
    }

    fun hasKey(provider: AiProviderId): Boolean = !getKey(provider).isNullOrBlank()

    fun configuredProviders(): Set<AiProviderId> =
        AiProviderId.entries.filter { hasKey(it) }.toSet()
}
