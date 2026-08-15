package com.interviewpractice.app.data.clipboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Base64
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes a clip into this device's own system clipboard, so it can be pasted into any app —
 * including the chat input's existing paste button, which already reads from the system
 * clipboard and needed no changes to gain image support once this exists.
 *
 * Text is trivial: [ClipData.newPlainText] carries a string directly. An image cannot be put on
 * the clipboard as raw bytes at all; [ClipData.newUri] is the only path, and that URI has to come
 * from a [android.content.ContentProvider] the receiving app is granted temporary read access to
 * — which is what [FileProvider] is for. The base64 payload is decoded to a cache file and handed
 * back as a `content://` URI pointing at it.
 */
@Singleton
class ClipboardWriter @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun writeText(text: String): Boolean = try {
        val manager = context.getSystemService(ClipboardManager::class.java)
        manager?.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
        true
    } catch (e: Exception) {
        false
    }

    fun writeImage(base64: String, mimeType: String?): Boolean = try {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        val file = writeCacheFile(bytes, mimeType)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

        val manager = context.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newUri(context.contentResolver, CLIP_LABEL, uri)
        manager?.setPrimaryClip(clip)
        true
    } catch (e: Exception) {
        false
    }

    private fun writeCacheFile(bytes: ByteArray, mimeType: String?): File {
        val dir = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }
        sweepOldFiles(dir)

        // FileProvider infers the MIME type it reports to other apps from the file extension, so
        // this has to match the real image format rather than defaulting to one value.
        val extension = when (mimeType) {
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> "jpg"
        }

        val file = File(dir, "clip_${System.currentTimeMillis()}.$extension")
        file.writeBytes(bytes)
        return file
    }

    /** Deletes cached clip files older than an hour, so repeated image copies do not grow this
     *  directory unbounded over a long session. */
    private fun sweepOldFiles(dir: File) {
        val cutoff = System.currentTimeMillis() - ONE_HOUR_MILLIS
        dir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) file.delete()
        }
    }

    private companion object {
        const val CLIP_LABEL = "Interview Practice"
        const val CACHE_SUBDIR = "clips"
        const val ONE_HOUR_MILLIS = 60 * 60 * 1000L
    }
}
