package com.interviewpractice.app.data.clipboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.interviewpractice.app.domain.clipboard.ClipKind
import com.interviewpractice.app.domain.clipboard.ClipboardRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps polling for laptop clips and writing each new one to this device's clipboard while the
 * app is not in the foreground.
 *
 * A foreground service, not a background coroutine tied to the app process, because Android kills
 * ordinary background work within seconds to minutes of the app leaving the foreground on modern
 * versions. The persistent notification is the trade-off Android requires for a foreground
 * service to keep running reliably — there is no way to have one without the other.
 *
 * Deliberately does not delete a clip after auto-copying it: the Clipboard screen (ClipboardScreen)
 * polls the same Firestore collection and is meant to keep showing recent clips to browse, so
 * consuming a clip here would make it vanish from that screen the moment it was auto-copied
 * elsewhere in the background.
 */
@AndroidEntryPoint
class AutoClipboardSyncService : Service() {

    @Inject lateinit var clipboardRepository: ClipboardRepository
    @Inject lateinit var clipboardWriter: ClipboardWriter

    private var job: Job? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Cleared naturally when the service restarts, which only ever loses at most one duplicate
    // copy of something already on the clipboard — not worth persisting across restarts for.
    private val alreadyCopied = mutableSetOf<String>()

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())

        job = serviceScope.launch {
            clipboardRepository.observeClips().collect { clips ->
                clips.forEach { clip ->
                    if (clip.id in alreadyCopied) return@forEach
                    alreadyCopied.add(clip.id)

                    when (clip.kind) {
                        ClipKind.TEXT -> clipboardWriter.writeText(clip.content)
                        ClipKind.IMAGE -> clipboardWriter.writeImage(clip.content, clip.mimeType)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        job?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Clipboard sync",
            NotificationManager.IMPORTANCE_MIN, // no sound, no heads-up - purely a status indicator
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Watching for clips from your laptop")
            .setSmallIcon(android.R.drawable.ic_menu_upload) // placeholder; app icon set once available
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    companion object {
        private const val NOTIFICATION_ID = 4200
        private const val CHANNEL_ID = "clipboard_sync"

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AutoClipboardSyncService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AutoClipboardSyncService::class.java))
        }
    }
}
