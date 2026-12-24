package dev.clearbrowser.core.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A user-pinned shortcut on the New Tab page. */
data class QuickDialItem(
    val url: String,
    val title: String,
)

/**
 * Local-first persistence for New Tab QuickDial shortcuts.
 */
class QuickDialStore internal constructor(private val file: File) {

    private val _items = MutableStateFlow<List<QuickDialItem>>(emptyList())
    val items: StateFlow<List<QuickDialItem>> = _items.asStateFlow()

    private val lock = Any()
    private val writeLock = Any()
    private val saveQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private var snapshotVersion = 0L
    private var writtenVersion = 0L
    private val writeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ClearBrowser-QuickDialIO").apply { isDaemon = true }
    }

    init {
        _items.value = readFromDisk()
    }

    private fun scheduleWrite() {
        if (!saveQueued.compareAndSet(false, true)) return
        writeExecutor.execute {
            synchronized(writeLock) {
                saveQueued.set(false)
                val (ver, snap) = synchronized(lock) { snapshotVersion to _items.value }
                if (ver > writtenVersion && writeToDisk(snap)) {
                    writtenVersion = ver
                }
            }
        }
    }

    fun flush() {
        synchronized(writeLock) {
            saveQueued.set(false)
            val (ver, snap) = synchronized(lock) { snapshotVersion to _items.value }
            if (ver > writtenVersion && writeToDisk(snap)) {
                writtenVersion = ver
            }
        }
    }

    fun add(rawUrl: String, rawTitle: String): QuickDialItem? {
        val url = normalizeQuickDialUrl(rawUrl) ?: return null
        val title = rawTitle.trim().ifBlank { hostLabel(url) }
        val item = QuickDialItem(url = url, title = title)
        synchronized(lock) {
            val current = _items.value.toMutableList()
            current.removeAll { it.url == url }
            current.add(item)
            _items.value = current
            snapshotVersion++
        }
        scheduleWrite()
        return item
    }

    fun update(oldUrl: String, newRawUrl: String, newRawTitle: String): QuickDialItem? {
        val newUrl = normalizeQuickDialUrl(newRawUrl) ?: return null
        val normalizedOld = normalizeQuickDialUrl(oldUrl) ?: oldUrl
        val newTitle = newRawTitle.trim().ifBlank { hostLabel(newUrl) }
        val item = QuickDialItem(url = newUrl, title = newTitle)
        synchronized(lock) {
            val current = _items.value.toMutableList()
            val index = current.indexOfFirst { it.url == normalizedOld }
            if (index >= 0) {
                current.removeAt(index)
                current.removeAll { it.url == newUrl }
                current.add(index.coerceAtMost(current.size), item)
            } else {
                current.removeAll { it.url == newUrl }
                current.add(item)
            }
            _items.value = current
            snapshotVersion++
        }
        scheduleWrite()
        return item
    }

    fun remove(url: String) {
        val normalized = normalizeQuickDialUrl(url) ?: url
        val changed = synchronized(lock) {
            val prev = _items.value
            val updated = prev.filterNot { it.url == normalized }
            if (updated.size == prev.size) {
                false
            } else {
                _items.value = updated
                snapshotVersion++
                true
            }
        }
        if (changed) scheduleWrite()
    }

    private fun normalizeQuickDialUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() || it < ' ' }) return null
        val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            val scheme = trimmed.substringBefore("://").lowercase()
            "$scheme://${trimmed.substringAfter("://")}"
        } else {
            "https://$trimmed"
        }
        val scheme = candidate.substringBefore("://")
        val rest = candidate.substringAfter("://")
        val pathStart = rest.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
        val authority = if (pathStart >= 0) rest.substring(0, pathStart) else rest
        val suffix = if (pathStart >= 0) rest.substring(pathStart) else ""
        // Reject embedded credentials so plaintext user:pass@ is never persisted.
        if (authority.contains('@')) return null
        val (host, rawPort) = if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close < 0) return null
            val h = authority.substring(0, close + 1).lowercase()
            val p = if (close + 1 < authority.length) {
                if (authority[close + 1] != ':') return null
                authority.substring(close + 2)
            } else ""
            h to p
        } else {
            authority.substringBefore(':').lowercase() to authority.substringAfter(':', "")
        }
        val defaultPort = if (scheme == "https") 443 else 80
        val portPart = if (rawPort.isNotEmpty()) {
            if (!rawPort.all { it in '0'..'9' }) return null
            val parsed = rawPort.toIntOrNull() ?: return null
            if (parsed !in 1..65535) return null
            if (parsed == defaultPort) "" else ":$parsed"
        } else ""
        val ipv6Body = if (host.startsWith("[") && host.endsWith("]") && host.length > 2) {
            host.substring(1, host.length - 1)
        } else null
        val isIpv6 = ipv6Body != null && ipv6Body.contains(':') &&
            ipv6Body.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' }
        val isDomain = host.contains('.') && !host.startsWith('.') && !host.endsWith('.') && !host.contains("..")
        if (host.isBlank() || (!isDomain && !isIpv6 && host != "localhost")) {
            return null
        }
        return "$scheme://$host$portPart$suffix"
    }

    private fun hostLabel(url: String): String {
        val authority = url.substringAfter("://")
            .substringBefore('/')
            .substringBefore('\\')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        val host = if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close >= 0) authority.substring(0, close + 1) else authority
        } else {
            authority.substringBefore(':')
        }
        return host.removePrefix("www.").ifBlank { url }
    }

    private fun readFromDisk(): List<QuickDialItem> {
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val rawUrl = obj.optString(KEY_URL)
                val normalized = normalizeQuickDialUrl(rawUrl) ?: return@mapNotNull null
                val title = obj.optString(KEY_TITLE)
                QuickDialItem(url = normalized, title = title.ifBlank { hostLabel(normalized) })
            }
        }.getOrElse {
            android.util.Log.w("ClearBrowser", "Discarding corrupt quick dial file", it)
            runCatching { AtomicJsonFile.delete(file) }
            emptyList()
        }
    }

    private fun writeToDisk(entries: List<QuickDialItem>): Boolean {
        return runCatching {
            if (entries.isEmpty()) {
                AtomicJsonFile.delete(file)
            } else {
                val array = JSONArray()
                for (entry in entries) {
                    array.put(
                        JSONObject().apply {
                            put(KEY_URL, entry.url)
                            put(KEY_TITLE, entry.title)
                        },
                    )
                }
                AtomicJsonFile.write(file, array.toString())
            }
        }.onFailure { err ->
            android.util.Log.w("QuickDialStore", "Failed to persist quick dial", err)
        }.isSuccess
    }

    companion object {
        private const val FILE_NAME = "library/quick_dial.json"
        private const val KEY_URL = "url"
        private const val KEY_TITLE = "title"

        fun forContext(context: Context): QuickDialStore =
            QuickDialStore(File(context.filesDir, FILE_NAME))
    }
}
