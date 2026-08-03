package com.interviewpractice.app.data.voice

import android.content.Context
import com.interviewpractice.app.domain.voice.ModelState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Downloads the ECAPA-TDNN speaker embedding model on first use.
 *
 * Wespeaker's `voxceleb_ECAPA512_LM.onnx` (~25 MB, CC-BY-4.0, trained on VoxCeleb2). Fetched at
 * runtime rather than bundled for the same reason as the Vosk model: two model files would add
 * ~65 MB to an APK for features most first-run installs never reach.
 *
 * Deliberately a single plain file, so — unlike the Vosk manager — there is no archive to unpack
 * and no zip-slip surface to guard against.
 */
@Singleton
class EcapaModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
) {

    private val _state = MutableStateFlow<ModelState>(ModelState.NotDownloaded)
    val state: StateFlow<ModelState> = _state.asStateFlow()

    private val mutex = Mutex()
    private val modelFile = File(context.filesDir, MODEL_NAME)

    init {
        // A partially written file from an interrupted download would be a corrupt model, so a
        // plausible minimum size is required before treating it as usable.
        if (modelFile.exists() && modelFile.length() > MIN_PLAUSIBLE_BYTES) {
            _state.value = ModelState.Ready
        }
    }

    fun modelPath(): String? =
        if (_state.value == ModelState.Ready) modelFile.absolutePath else null

    suspend fun ensureModelReady() {
        if (_state.value == ModelState.Ready) return

        mutex.withLock {
            if (_state.value == ModelState.Ready) return

            withContext(Dispatchers.IO) {
                // Download to a temp file and rename only on success, so an interrupted download
                // can never leave a half-written file that the init block would later mistake
                // for a usable model.
                val tempFile = File(context.cacheDir, "$MODEL_NAME.partial")
                try {
                    _state.value = ModelState.Downloading(0)
                    download(tempFile)

                    if (tempFile.length() < MIN_PLAUSIBLE_BYTES) {
                        error("Downloaded model is implausibly small: ${tempFile.length()} bytes")
                    }

                    modelFile.delete()
                    if (!tempFile.renameTo(modelFile)) {
                        tempFile.copyTo(modelFile, overwrite = true)
                    }

                    _state.value = ModelState.Ready
                } catch (e: Exception) {
                    _state.value = ModelState.Failed(e.message ?: "Speaker model download failed")
                } finally {
                    tempFile.delete()
                }
            }
        }
    }

    private fun download(target: File) {
        val request = Request.Builder().url(MODEL_URL).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Speaker model download failed: HTTP ${response.code}")
            }

            val body = response.body ?: error("Speaker model download returned no body")
            val totalBytes = body.contentLength()
            var bytesRead = 0L

            body.byteStream().use { input ->
                FileOutputStream(target).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        bytesRead += read

                        if (totalBytes > 0) {
                            _state.value = ModelState.Downloading(
                                (bytesRead * 100 / totalBytes).toInt(),
                            )
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val MODEL_NAME = "voxceleb_ECAPA512_LM.onnx"
        const val MODEL_URL =
            "https://huggingface.co/Wespeaker/wespeaker-ecapa-tdnn512-LM/resolve/main/$MODEL_NAME"

        // The published model is 24.9 MB; anything under 20 MB is a truncated or error response.
        const val MIN_PLAUSIBLE_BYTES = 20L * 1024 * 1024
    }
}
