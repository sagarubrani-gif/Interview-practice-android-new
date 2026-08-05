package com.interviewpractice.app.core.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.interviewpractice.app.domain.ai.ImageAttachment
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads an image out of the system clipboard and prepares it for a vision request.
 *
 * Deliberately driven by an explicit paste button rather than by keyboard content insertion.
 * Gboard's image paste requires a text field to advertise `commitContent` support, and even then
 * the keyboard decides whether to offer it; reading the clipboard directly works regardless of
 * which keyboard is installed and needs no unstable API surface.
 *
 * The bitmap is downscaled and re-encoded before being base64'd. A modern phone screenshot is
 * several megapixels, which would be a multi-megabyte request body and a large token bill for
 * detail no model needs to read a coding question off a screen.
 */
@Singleton
class ClipboardImageReader @Inject constructor() {

    /** Returns the clipboard image ready to send, or null if the clipboard holds no image. */
    suspend fun read(context: Context): ImageAttachment? = withContext(Dispatchers.IO) {
        val uri = clipboardImageUri(context) ?: return@withContext null

        try {
            val bitmap = decodeDownscaled(context, uri) ?: return@withContext null
            val bytes = ByteArrayOutputStream().use { stream ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
                stream.toByteArray()
            }
            bitmap.recycle()

            ImageAttachment(
                base64Data = Base64.encodeToString(bytes, Base64.NO_WRAP),
                mimeType = "image/jpeg",
            )
        } catch (e: SecurityException) {
            // The clipboard URI's read grant can expire or belong to another user profile.
            null
        } catch (e: Exception) {
            null
        }
    }

    /** Whether the clipboard currently holds something that looks like an image. */
    fun hasImage(context: Context): Boolean = clipboardImageUri(context) != null

    private fun clipboardImageUri(context: Context): Uri? {
        val manager = context.getSystemService(ClipboardManager::class.java) ?: return null
        val clip = manager.primaryClip ?: return null
        if (clip.itemCount == 0) return null

        val uri = clip.getItemAt(0).uri ?: return null
        val type = context.contentResolver.getType(uri) ?: return null

        return if (type.startsWith("image/")) uri else null
    }

    /**
     * Decodes with `inSampleSize` so the full-size bitmap is never allocated — decoding a large
     * screenshot at full resolution just to shrink it afterwards is a needless memory spike and a
     * plausible OOM on a low-end device.
     */
    private fun decodeDownscaled(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }

        val largestSide = max(bounds.outWidth, bounds.outHeight)
        if (largestSide <= 0) return null

        var sampleSize = 1
        while (largestSide / sampleSize > MAX_DIMENSION) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOptions)
        }
    }

    private companion object {
        /** Enough to read code or text off a screenshot; well below any provider's image limit. */
        const val MAX_DIMENSION = 1568
        const val JPEG_QUALITY = 85
    }
}
