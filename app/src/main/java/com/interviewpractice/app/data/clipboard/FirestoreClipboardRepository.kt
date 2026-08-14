package com.interviewpractice.app.data.clipboard

import com.google.firebase.auth.FirebaseAuth
import com.interviewpractice.app.domain.clipboard.ClipItem
import com.interviewpractice.app.domain.clipboard.ClipKind
import com.interviewpractice.app.domain.clipboard.ClipboardRepository
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Firestore access over plain REST. See the interface doc for why this exists instead of the
 * Firestore Android SDK.
 *
 * Project id matches `app/google-services.json` and the Chrome extension's config.js — all three
 * point at the same Firebase project, which is what lets a clip written by the extension be read
 * here.
 */
@Singleton
class FirestoreClipboardRepository @Inject constructor(
    private val httpClient: OkHttpClient,
    private val json: Json,
    private val firebaseAuth: FirebaseAuth,
) : ClipboardRepository {

    override fun observeClips(): Flow<List<ClipItem>> = flow {
        while (true) {
            val uid = firebaseAuth.currentUser?.uid
            if (uid == null) {
                emit(emptyList())
                delay(POLL_INTERVAL_MILLIS)
                continue
            }

            try {
                val idToken = firebaseAuth.currentUser?.getIdToken(false)?.await()?.token
                if (idToken != null) {
                    val clips = fetchClips(uid, idToken)
                    cleanUpExpired(uid, idToken, clips)
                    emit(clips.filter { !it.isExpired() }.map { it.item })
                }
            } catch (e: Exception) {
                // A single failed poll (network blip, token refresh race) should not end the
                // flow — the next iteration tries again. The queue is transient state anyway;
                // there is nothing to roll back.
            }

            delay(POLL_INTERVAL_MILLIS)
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun consume(clipId: String) = withContext(Dispatchers.IO) {
        val uid = firebaseAuth.currentUser?.uid ?: return@withContext
        val idToken = firebaseAuth.currentUser?.getIdToken(false)?.await()?.token ?: return@withContext
        deleteDocument(uid, clipId, idToken)
    }

    private fun fetchClips(uid: String, idToken: String): List<ParsedClip> {
        val url = "$FIRESTORE_BASE_URL/clipboard/$uid/items"
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $idToken")
            .get()
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string() ?: return emptyList()
            return parseDocuments(body)
        }
    }

    /**
     * Firestore's REST "list documents" response wraps every field in a type tag
     * (`stringValue`, `booleanValue`, `timestampValue`, ...) rather than plain JSON — this mirrors
     * the same style of typed-value parsing already used for the AI providers' responses.
     */
    private fun parseDocuments(body: String): List<ParsedClip> {
        return try {
            val documents = json.parseToJsonElement(body).jsonObject["documents"]?.jsonArray
                ?: return emptyList()

            documents.mapNotNull { doc ->
                val obj = doc.jsonObject
                val name = obj["name"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val id = name.substringAfterLast('/')
                val fields = obj["fields"]?.jsonObject ?: return@mapNotNull null

                val kindRaw = fields["kind"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.content
                val content = fields["content"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.content
                val mimeType = fields["mimeType"]?.jsonObject?.get("stringValue")?.jsonPrimitive?.content
                val createdAt = fields["createdAt"]?.jsonObject?.get("timestampValue")?.jsonPrimitive?.content
                val expiresAt = fields["expiresAt"]?.jsonObject?.get("timestampValue")?.jsonPrimitive?.content

                if (kindRaw == null || content.isNullOrBlank()) return@mapNotNull null

                val kind = when (kindRaw) {
                    "image" -> ClipKind.IMAGE
                    else -> ClipKind.TEXT
                }

                ParsedClip(
                    item = ClipItem(
                        id = id,
                        kind = kind,
                        content = content,
                        mimeType = mimeType?.takeIf { it.isNotBlank() },
                        createdAtMillis = parseTimestamp(createdAt) ?: System.currentTimeMillis(),
                    ),
                    expiresAtMillis = parseTimestamp(expiresAt),
                )
            }.sortedBy { it.item.createdAtMillis }
        } catch (e: SerializationException) {
            emptyList()
        }
    }

    private fun parseTimestamp(isoString: String?): Long? {
        if (isoString == null) return null
        return try {
            Instant.parse(isoString).toEpochMilli()
        } catch (e: DateTimeParseException) {
            null
        }
    }

    /**
     * Deletes any clip past its expiry, whether or not it was ever shown. A backstop for the case
     * where this app was never opened while a clip was live — without this, an unread clip would
     * otherwise sit in Firestore until the sender's own TTL policy (if configured) swept it up.
     */
    private fun cleanUpExpired(uid: String, idToken: String, clips: List<ParsedClip>) {
        clips.filter { it.isExpired() }.forEach { deleteDocument(uid, it.item.id, idToken) }
    }

    private fun ParsedClip.isExpired(): Boolean {
        val expiry = expiresAtMillis ?: return false
        return System.currentTimeMillis() > expiry
    }

    private fun deleteDocument(uid: String, clipId: String, idToken: String) {
        val url = "$FIRESTORE_BASE_URL/clipboard/$uid/items/$clipId"
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $idToken")
            .delete()
            .build()

        runCatching { httpClient.newCall(request).execute().close() }
    }

    private data class ParsedClip(val item: ClipItem, val expiresAtMillis: Long?)

    private companion object {
        const val FIRESTORE_PROJECT_ID = "interview-practice-4e33d"
        const val FIRESTORE_BASE_URL =
            "https://firestore.googleapis.com/v1/projects/$FIRESTORE_PROJECT_ID/databases/(default)/documents"

        // Clipboard sync is not latency-critical the way live transcription is; a few seconds of
        // delay is imperceptible for "I copied something on my laptop", and polling this
        // infrequently keeps the feature cheap on both battery and Firestore's free-tier quota.
        const val POLL_INTERVAL_MILLIS = 4_000L
    }
}
