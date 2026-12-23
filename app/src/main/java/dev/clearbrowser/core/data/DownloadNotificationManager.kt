package dev.clearbrowser.core.data

import android.Manifest
import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.clearbrowser.MainActivity
import dev.clearbrowser.R
import java.util.Collections

/**
 * Manages live-updating status notifications for downloads.
 */
class DownloadNotificationManager(private val context: Context) {

    private val notificationManager: NotificationManager? by lazy {
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    }

    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }
    private val activeNotifIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val notifiedCompletedIds = Collections.synchronizedSet(mutableSetOf<Long>())
    private val notifiedFailedIds = Collections.synchronizedSet(mutableSetOf<Long>())

    init {
        createChannel()
        runCatching {
            prefs.getStringSet(KEY_COMPLETED_IDS, emptySet())
                ?.mapNotNull { it.toLongOrNull() }
                ?.let { notifiedCompletedIds.addAll(it) }
            prefs.getStringSet(KEY_FAILED_IDS, emptySet())
                ?.mapNotNull { it.toLongOrNull() }
                ?.let { notifiedFailedIds.addAll(it) }
        }
    }

    private fun persistNotifiedSets() {
        runCatching {
            val completedSnapshot = synchronized(notifiedCompletedIds) { notifiedCompletedIds.map { it.toString() }.toSet() }
            val failedSnapshot = synchronized(notifiedFailedIds) { notifiedFailedIds.map { it.toString() }.toSet() }
            prefs.edit()
                .putStringSet(KEY_COMPLETED_IDS, completedSnapshot)
                .putStringSet(KEY_FAILED_IDS, failedSnapshot)
                .apply()
        }
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_downloads),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notification_channel_downloads_desc)
            setShowBadge(false)
        }
        notificationManager?.createNotificationChannel(channel)
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                return false
            }
        }
        return true
    }

    private fun notificationIdFor(downloadId: Long): Int =
        (downloadId xor (downloadId ushr 32)).toInt()

    fun updateNotifications(items: List<DownloadItem>) {
        if (!canPostNotifications()) return
        val manager = notificationManager ?: return

        val activeIds = HashSet<Long>(items.size)
        var setsChanged = false
        for (item in items) {
            activeIds.add(item.id)
            val notifId = notificationIdFor(item.id)
            when (item.status) {
                DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED -> {
                    activeNotifIds.add(item.id)
                    val cancelIntent = Intent(ACTION_CANCEL_DOWNLOAD).apply {
                        setPackage(context.packageName)
                        putExtra(EXTRA_DOWNLOAD_ID, item.id)
                    }
                    val cancelPendingIntent = PendingIntent.getBroadcast(
                        context,
                        notifId,
                        cancelIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )

                    val isPaused = item.status == DownloadManager.STATUS_PAUSED
                    val statusLabel = if (isPaused) {
                        context.getString(R.string.download_status_paused)
                    } else {
                        context.getString(R.string.download_status_downloading)
                    }

                    val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                        .setSmallIcon(android.R.drawable.stat_sys_download)
                        .setContentTitle(item.title)
                        .setOngoing(!isPaused)
                        .setOnlyAlertOnce(true)
                        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                        .addAction(
                            android.R.drawable.ic_menu_close_clear_cancel,
                            context.getString(R.string.download_cancel),
                            cancelPendingIntent,
                        )

                    if (item.totalSizeBytes > 0) {
                        val progressPercent = ((item.downloadedBytes * 100) / item.totalSizeBytes).toInt().coerceIn(0, 100)
                        val currentStr = formatDownloadFileSize(item.downloadedBytes)
                        val totalStr = formatDownloadFileSize(item.totalSizeBytes)
                        builder.setContentText("$statusLabel $currentStr / $totalStr ($progressPercent%)")
                        builder.setProgress(100, progressPercent, false)
                    } else {
                        val currentStr = formatDownloadFileSize(item.downloadedBytes)
                        builder.setContentText("$statusLabel $currentStr")
                        builder.setProgress(100, 0, !isPaused)
                    }

                    manager.notify(notifId, builder.build())
                }
                DownloadManager.STATUS_SUCCESSFUL -> {
                    activeNotifIds.remove(item.id)
                    if (notifiedCompletedIds.add(item.id)) {
                        setsChanged = true
                        val openIntent = Intent(context, MainActivity::class.java).apply {
                            action = ACTION_OPEN_DOWNLOAD
                            putExtra(EXTRA_DOWNLOAD_ID, item.id)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        val openPendingIntent = PendingIntent.getActivity(
                            context,
                            notifId,
                            openIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )

                        val sizeStr = if (item.totalSizeBytes > 0) formatDownloadFileSize(item.totalSizeBytes) else ""
                        val contentText = if (sizeStr.isNotBlank()) {
                            "${context.getString(R.string.download_status_complete)} · $sizeStr"
                        } else {
                            context.getString(R.string.download_status_complete)
                        }

                        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.stat_sys_download_done)
                            .setContentTitle(item.title)
                            .setContentText(contentText)
                            .setProgress(0, 0, false)
                            .setOngoing(false)
                            .setAutoCancel(true)
                            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                            .setContentIntent(openPendingIntent)

                        manager.notify(notifId, builder.build())
                    }
                }
                DownloadManager.STATUS_FAILED -> {
                    activeNotifIds.remove(item.id)
                    if (notifiedFailedIds.add(item.id)) {
                        setsChanged = true
                        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
                            .setSmallIcon(android.R.drawable.stat_notify_error)
                            .setContentTitle(item.title)
                            .setContentText(context.getString(R.string.download_status_failed))
                            .setProgress(0, 0, false)
                            .setOngoing(false)
                            .setAutoCancel(true)
                            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)

                        manager.notify(notifId, builder.build())
                    }
                }
            }
        }
        val vanished = synchronized(activeNotifIds) {
            val stale = activeNotifIds.filter { it !in activeIds }
            activeNotifIds.removeAll(stale.toSet())
            stale
        }
        vanished.forEach { manager.cancel(notificationIdFor(it)) }
        val completedPruned = notifiedCompletedIds.retainAll(activeIds)
        val failedPruned = notifiedFailedIds.retainAll(activeIds)
        if (completedPruned || failedPruned) {
            setsChanged = true
        }
        if (setsChanged) {
            persistNotifiedSets()
        }
    }

    fun cancel(id: Long) {
        activeNotifIds.remove(id)
        notificationManager?.cancel(notificationIdFor(id))
        val c1 = notifiedCompletedIds.remove(id)
        val c2 = notifiedFailedIds.remove(id)
        if (c1 || c2) persistNotifiedSets()
    }

    companion object {
        private const val PREFS_NAME = "clear_download_notifications"
        private const val KEY_COMPLETED_IDS = "completed_ids"
        private const val KEY_FAILED_IDS = "failed_ids"
        const val CHANNEL_ID = "clear_downloads"
        const val ACTION_CANCEL_DOWNLOAD = "dev.clearbrowser.ACTION_CANCEL_DOWNLOAD"
        const val ACTION_OPEN_DOWNLOAD = "dev.clearbrowser.ACTION_OPEN_DOWNLOAD"
        const val EXTRA_DOWNLOAD_ID = "download_id"
    }
}

/** Format file size in bytes to human-readable string (B, KB, MB, GB). */
fun formatDownloadFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    val b = bytes.toDouble()
    return when {
        b >= gb -> String.format(java.util.Locale.US, "%.1f GB", b / gb)
        b >= mb -> String.format(java.util.Locale.US, "%.1f MB", b / mb)
        b >= kb -> String.format(java.util.Locale.US, "%.1f KB", b / kb)
        else -> "$bytes B"
    }
}
