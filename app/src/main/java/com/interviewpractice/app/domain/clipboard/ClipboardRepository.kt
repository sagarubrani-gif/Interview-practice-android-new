package com.interviewpractice.app.domain.clipboard

import kotlinx.coroutines.flow.Flow

enum class ClipKind { TEXT, IMAGE }

/**
 * One item sent from the Chrome extension (or any future sender) to be picked up on this device.
 *
 * Mirrors the document shape the extension writes to `/clipboard/{uid}/items/{id}` in Firestore
 * — see the extension's firebase-rest.js `pushClip()` for the writing side of this contract.
 */
data class ClipItem(
    val id: String,
    val kind: ClipKind,
    val content: String,
    val mimeType: String?,
    val createdAtMillis: Long,
)

/**
 * Reads clips sent from other devices for the signed-in account and clears them once shown.
 *
 * Talks to Firestore over plain REST rather than through the Firestore Android SDK. See
 * ARCHITECTURE.md: the SDK is one more Firebase artifact that could ship Kotlin metadata newer
 * than this project's compiler, the same failure ADR-007 already hit once with firebase-auth. A
 * clipboard queue has no need for the SDK's realtime listener machinery — short polling over
 * REST, using infrastructure (OkHttp, the existing ID token) already proven to work in this
 * project, is a smaller and lower-risk surface for what is a genuinely simple feature.
 */
interface ClipboardRepository {

    /**
     * Polls for pending clips while collected. Emits the current queue (oldest first) on every
     * poll; an empty session or a poll that finds nothing pending emits an empty list rather than
     * nothing, so the UI can distinguish "checked, nothing there" from "hasn't checked yet".
     */
    fun observeClips(): Flow<List<ClipItem>>

    /** Deletes one clip. Called once it has been shown, so it is not delivered a second time. */
    suspend fun consume(clipId: String)
}
