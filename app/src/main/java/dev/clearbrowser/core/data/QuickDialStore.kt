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

    init {
        _items.value = readFromDisk()
    }

    fun add(rawUrl: String, rawTitle: String): QuickDialItem? {
        val url = normalizeQuickDialUrl(rawUrl) ?: return null
        val title = rawTitle.trim().ifBlank { hostLabel(url) }
        val item = QuickDialItem(url = url, title = title)
        val current = _items.value.toMutableList()
        current.removeAll { it.url.equals(url, ignoreCase = true) }
        current.add(item)
        _items.value = current
        writeToDisk(current)
        return item
    }

    fun update(oldUrl: String, newRawUrl: String, newRawTitle: String): QuickDialItem? {
        val newUrl = normalizeQuickDialUrl(newRawUrl) ?: return null
        val newTitle = newRawTitle.trim().ifBlank { hostLabel(newUrl) }
        val item = QuickDialItem(url = newUrl, title = newTitle)
        val current = _items.value.toMutableList()
        val index = current.indexOfFirst { it.url == oldUrl }
        if (index >= 0) {
            current[index] = item
        } else {
            current.add(item)
        }
        _items.value = current
        writeToDisk(current)
        return item
    }

    fun remove(url: String) {
        val updated = _items.value.filterNot { it.url == url }
        _items.value = updated
        writeToDisk(updated)
    }

    private fun normalizeQuickDialUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains(' ')) return null
        val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val authority = candidate.substringAfter("://").substringBefore('/')
        if (authority.isBlank() || (!authority.contains('.') && !authority.startsWith("localhost"))) {
            return null
        }
        return candidate
    }

    private fun hostLabel(url: String): String {
        return url.substringAfter("://")
            .substringBefore('/')
            .removePrefix("www.")
            .ifBlank { url }
    }

    private fun readFromDisk(): List<QuickDialItem> {
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val url = obj.optString(KEY_URL)
                val title = obj.optString(KEY_TITLE)
                if (url.isBlank()) null else QuickDialItem(url = url, title = title.ifBlank { hostLabel(url) })
            }
        }.getOrDefault(emptyList())
    }

    private fun writeToDisk(entries: List<QuickDialItem>) {
        runCatching {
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
        }
    }

    companion object {
        private const val FILE_NAME = "library/quick_dial.json"
        private const val KEY_URL = "url"
        private const val KEY_TITLE = "title"

        fun forContext(context: Context): QuickDialStore =
            QuickDialStore(File(context.filesDir, FILE_NAME))
    }
}
