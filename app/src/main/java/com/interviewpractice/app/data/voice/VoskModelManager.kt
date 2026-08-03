package com.interviewpractice.app.data.voice

import android.content.Context
import com.interviewpractice.app.domain.voice.ModelState
import com.interviewpractice.app.domain.voice.SpeechModelManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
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
 * Downloads and unpacks the Vosk small English model on first use.
 *
 * Not bundled in the APK: a ~40MB model file for a feature most installs will not reach on first
 * run is a poor tradeoff against install size, so it is fetched once, cached in app-private
 * storage, and reused on every subsequent launch.
 */
@Singleton
class VoskModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val httpClient: OkHttpClient,
) : SpeechModelManager {

    private val _state = MutableStateFlow<ModelState>(ModelState.NotDownloaded)
    override val state: StateFlow<ModelState> = _state.asStateFlow()

    // Guards against a second ensureModelReady() call starting a concurrent download while one
    // is already in flight, e.g. if the consent screen and a session screen both trigger it.
    private val mutex = Mutex()

    private val modelRoot = File(context.filesDir, "vosk-model")
    private val modelDir = File(modelRoot, MODEL_NAME)
    private val zipFile = File(context.cacheDir, "$MODEL_NAME.zip")

    init {
        if (modelDir.exists() && modelDir.list()?.isNotEmpty() == true) {
            _state.value = ModelState.Ready
        }
    }

    override fun modelPath(): String? =
        if (_state.value == ModelState.Ready) modelDir.absolutePath else null

    override suspend fun ensureModelReady() {
        if (_state.value == ModelState.Ready) return

        mutex.withLock {
            // Re-check inside the lock: another caller may have finished while this one was
            // waiting for the mutex.
            if (_state.value == ModelState.Ready) return

            withContext(Dispatchers.IO) {
                try {
                    downloadIfNeeded()
                    unzip()
                    _state.value = ModelState.Ready
                } catch (e: Exception) {
                    _state.value = ModelState.Failed(e.message ?: "Model setup failed")
                } finally {
                    zipFile.delete()
                }
            }
        }
    }

    private fun downloadIfNeeded() {
        if (zipFile.exists() && zipFile.length() > 0) return

        _state.value = ModelState.Downloading(0)

        val request = Request.Builder().url(MODEL_URL).build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("Model download failed: HTTP ${response.code}")
            }

            val body = response.body ?: error("Model download returned no body")
            val totalBytes = body.contentLength()
            var bytesRead = 0L

            body.byteStream().use { input ->
                FileOutputStream(zipFile).use { output ->
                    val buffer = ByteArray(8 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        bytesRead += read

                        if (totalBytes > 0) {
                            val percent = (bytesRead * 100 / totalBytes).toInt()
                            _state.value = ModelState.Downloading(percent)
                        }
                    }
                }
            }
        }
    }

    private fun unzip() {
        _state.value = ModelState.Unzipping
        modelRoot.mkdirs()

        ZipInputStream(zipFile.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val outFile = File(modelRoot, entry.name)

                // Guards against a malicious or corrupted zip writing outside modelRoot via a
                // "../" path segment (a zip-slip vulnerability), rather than trusting entry.name
                // as-is.
                if (!outFile.canonicalPath.startsWith(modelRoot.canonicalPath + File.separator)) {
                    error("Zip entry escapes target directory: ${entry.name}")
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { output -> zip.copyTo(output) }
                }

                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    private companion object {
        const val MODEL_NAME = "vosk-model-small-en-us-0.15"
        const val MODEL_URL = "https://alphacephei.com/kaldi/models/$MODEL_NAME.zip"
    }
}
