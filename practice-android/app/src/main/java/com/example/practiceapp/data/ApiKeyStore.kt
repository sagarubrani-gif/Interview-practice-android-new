package com.example.practiceapp.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class ApiKeyStore(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "api_keys",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun get(provider: String): String? = prefs.getString(provider, null)

    fun set(provider: String, key: String) {
        prefs.edit().putString(provider, key).apply()
    }

    fun remove(provider: String) {
        prefs.edit().remove(provider).apply()
    }

    fun has(provider: String): Boolean = !get(provider).isNullOrBlank()
}
