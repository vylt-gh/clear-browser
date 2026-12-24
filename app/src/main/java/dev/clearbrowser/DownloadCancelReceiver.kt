package dev.clearbrowser

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import dev.clearbrowser.core.data.DownloadNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles notification "Cancel" actions even after [MainActivity] is destroyed or the
 * process is recreated, delegating removal straight to [ClearBrowserApp.downloads].
 */
class DownloadCancelReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent?.action != DownloadNotificationManager.ACTION_CANCEL_DOWNLOAD) return
        val id = intent.getLongExtra(DownloadNotificationManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id == -1L) return
        val app = context.applicationContext as? ClearBrowserApp ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                runCatching { app.downloads.remove(id) }
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(app, R.string.download_cancelled, Toast.LENGTH_SHORT).show()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
