package dev.clearbrowser.core.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A single file download recorded by Android's [DownloadManager]. */
data class DownloadItem(
    val id: Long,
    val title: String,
    val mimeType: String?,
    val totalSizeBytes: Long,
    val downloadedBytes: Long,
    val status: Int,
    val localUri: String?,
    val timestamp: Long,
)

/**
 * Manages completed and in-flight downloads by querying Android's system [DownloadManager].
 */
class DownloadsStore(
    private val context: Context,
    private val notificationManager: DownloadNotificationManager = DownloadNotificationManager(context),
) {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val pollingLock = Any()
    private val mutationLock = Any()
    private var pollingJob: Job? = null

    private val _downloads = MutableStateFlow<List<DownloadItem>>(emptyList())
    val downloads: StateFlow<List<DownloadItem>> = _downloads.asStateFlow()

    private val downloadManager: DownloadManager? by lazy {
        context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
    }

    fun onDownloadEnqueued(id: Long, filename: String) {
        scope.launch {
            refresh()
            startPolling()
        }
    }

    private fun hasActiveDownloads(items: List<DownloadItem>): Boolean = items.any {
        it.status == DownloadManager.STATUS_RUNNING ||
            it.status == DownloadManager.STATUS_PENDING ||
            it.status == DownloadManager.STATUS_PAUSED
    }

    fun startPolling() {
        synchronized(pollingLock) {
            if (pollingJob != null) return
            lateinit var launched: Job
            launched = scope.launch {
                try {
                    while (isActive) {
                        synchronized(mutationLock) {
                            if (refreshInternal()) {
                                notificationManager.updateNotifications(_downloads.value)
                            }
                        }
                        if (!hasActiveDownloads(_downloads.value)) {
                            synchronized(pollingLock) {
                                // Only clear if no new download became active during the check.
                                if (!hasActiveDownloads(_downloads.value)) {
                                    if (pollingJob === launched) pollingJob = null
                                    return@launch
                                }
                            }
                        }
                        delay(600)
                    }
                } finally {
                    synchronized(pollingLock) {
                        if (pollingJob === launched) {
                            pollingJob = null
                        }
                    }
                }
            }
            pollingJob = launched
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        val current = synchronized(mutationLock) {
            if (refreshInternal()) {
                notificationManager.updateNotifications(_downloads.value)
            }
            _downloads.value
        }
        if (hasActiveDownloads(current)) {
            startPolling()
        }
    }

    private fun refreshInternal(): Boolean {
        val manager = downloadManager ?: return false
        val result = runCatching {
            val items = mutableListOf<DownloadItem>()
            val query = DownloadManager.Query()
            val cursor = manager.query(query) ?: return@runCatching null
            cursor.use { c ->
                val idIdx = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleIdx = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val mimeIdx = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val currentIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val uriIdx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val timeIdx = c.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)

                while (c.moveToNext()) {
                    val id = if (idIdx >= 0) c.getLong(idIdx) else -1L
                    val title = if (titleIdx >= 0) c.getString(titleIdx) else null
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                    val total = if (totalIdx >= 0) c.getLong(totalIdx) else 0L
                    val current = if (currentIdx >= 0) c.getLong(currentIdx) else 0L
                    val status = if (statusIdx >= 0) c.getInt(statusIdx) else DownloadManager.STATUS_SUCCESSFUL
                    val uri = if (uriIdx >= 0) c.getString(uriIdx) else null
                    val timestamp = if (timeIdx >= 0) c.getLong(timeIdx) else 0L

                    if (id != -1L) {
                        val cleanedTitle = title?.ifBlank { null }
                            ?: uri?.substringAfterLast('/')?.ifBlank { null }
                            ?: "Download $id"
                        items.add(
                            DownloadItem(
                                id = id,
                                title = cleanedTitle,
                                mimeType = mime,
                                totalSizeBytes = total,
                                downloadedBytes = current,
                                status = status,
                                localUri = uri,
                                timestamp = timestamp,
                            ),
                        )
                    }
                }
            }
            items.sortedByDescending { it.timestamp }
        }.getOrNull() ?: return false
        _downloads.value = result
        return true
    }

    suspend fun remove(id: Long) = withContext(Dispatchers.IO) {
        synchronized(mutationLock) {
            runCatching {
                downloadManager?.remove(id)
            }
            notificationManager.cancel(id)
            if (refreshInternal()) {
                notificationManager.updateNotifications(_downloads.value)
            }
        }
    }

    fun getUriForDownloadedFile(id: Long): Uri? {
        return runCatching { downloadManager?.getUriForDownloadedFile(id) }.getOrNull()
    }

    fun getMimeTypeForDownloadedFile(id: Long): String? {
        return runCatching { downloadManager?.getMimeTypeForDownloadedFile(id) }.getOrNull()
    }
}

