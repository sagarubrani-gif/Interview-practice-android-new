package com.interviewpractice.app.domain.voice

import kotlinx.coroutines.flow.Flow

/**
 * State of the on-device speech model download. The model is not bundled in the APK (see
 * ARCHITECTURE.md) so every consumer of transcription has to account for this being anything
 * other than [Ready] the first time a session is started.
 */
sealed interface ModelState {
    data object NotDownloaded : ModelState
    data class Downloading(val progressPercent: Int) : ModelState
    data object Unzipping : ModelState
    data object Ready : ModelState
    data class Failed(val message: String) : ModelState
}

/**
 * Manages the on-device speech recognition model: download on first use, unzip, and report a
 * usable model directory once ready. Kept separate from the recognition engine itself so the
 * engine's contract stays "give me text from audio" rather than also owning asset lifecycle.
 */
interface SpeechModelManager {

    val state: Flow<ModelState>

    /** Absolute path to the unzipped model directory, or null if [state] is not [ModelState.Ready]. */
    fun modelPath(): String?

    /**
     * Downloads and unzips the model if not already present. Safe to call repeatedly; a call made
     * while a previous one is still in flight is a no-op rather than a second concurrent download.
     */
    suspend fun ensureModelReady()
}
