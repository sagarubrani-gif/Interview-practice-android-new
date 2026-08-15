package com.interviewpractice.app.data.clipboard

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether background auto-copy should be running. Plain SharedPreferences, matching
 * [com.interviewpractice.app.data.ai.ModelSelectionStore]'s reasoning: a boolean toggle carries
 * no sensitive information, so EncryptedSharedPreferences buys nothing here, and this needs to be
 * read synchronously at app start to decide whether to restart the service.
 */
@Singleton
class AutoCopyPreference @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("auto_copy_prefs", Context.MODE_PRIVATE)

    fun isEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_ENABLED, enabled) }
    }

    private companion object {
        const val KEY_ENABLED = "enabled"
    }
}
