package dev.clearbrowser.core.data

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One site permission granted by the user. */
data class SitePermission(
    val origin: String,
    val permissionType: String,
    val grantedAtMillis: Long = System.currentTimeMillis(),
)

/**
 * Tracks granted site permissions so the user can review and revoke them.
 */
class SitePermissionStore internal constructor(private val file: File) {

    private val _permissions = MutableStateFlow<List<SitePermission>>(emptyList())
    val permissions: StateFlow<List<SitePermission>> = _permissions.asStateFlow()

    private val lock = Any()
    private val writeLock = Any()
    private val saveQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private var snapshotVersion = 0L
    private var writtenVersion = 0L
    private val writeExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ClearBrowser-SitePermIO").apply { isDaemon = true }
    }

    init {
        _permissions.value = readFromDisk()
    }

    fun flush() {
        synchronized(writeLock) {
            saveQueued.set(false)
            val (ver, snap) = synchronized(lock) { snapshotVersion to _permissions.value }
            if (ver > writtenVersion && writeToDisk(snap)) {
                writtenVersion = ver
            }
        }
    }

    private fun scheduleWrite() {
        if (!saveQueued.compareAndSet(false, true)) return
        writeExecutor.execute {
            synchronized(writeLock) {
                saveQueued.set(false)
                val (ver, snap) = synchronized(lock) { snapshotVersion to _permissions.value }
                if (ver > writtenVersion && writeToDisk(snap)) {
                    writtenVersion = ver
                }
            }
        }
    }

    fun recordPermission(origin: String, permissionType: String, atMillis: Long = System.currentTimeMillis()) {
        val host = extractHost(origin)
        if (host.isEmpty()) return
        val cleanOrigin = originKey(origin)
        val cleanType = permissionType.trim()
        if (cleanOrigin.isEmpty() || cleanType.isEmpty()) return
        val hasSchemePort = extractSchemePort(origin) != null
        val normType = cleanType.lowercase()
        synchronized(lock) {
            val current = _permissions.value.toMutableList()
            current.removeAll {
                val entryKey = originKey(it.origin)
                val typeMatches = it.permissionType.trim().lowercase() == normType
                typeMatches && (entryKey == cleanOrigin || (hasSchemePort && entryKey == host))
            }
            current.add(0, SitePermission(cleanOrigin, cleanType, atMillis))
            _permissions.value = current
            snapshotVersion++
        }
        scheduleWrite()
    }

    /**
     * Returns true if the given permission is already recorded for the origin/host.
     *
     * Matching is exact on canonical permission type, except that an existing
     * combined "camera and microphone" / "camera_microphone" grant satisfies
     * a single camera or microphone check. The reverse is never allowed:
     * granting camera alone must never auto-grant camera+microphone.
     */
    fun hasPermission(origin: String, permissionType: String): Boolean {
        val cleanHost = extractHost(origin)
        if (cleanHost.isEmpty()) return false
        val pType = permissionType.trim().lowercase()
        if (pType.isEmpty()) return false
        val reqSchemePort = extractSchemePort(origin)
        if (origin.contains("://") && reqSchemePort == null) return false
        return _permissions.value.any {
            val entryHost = extractHost(it.origin)
            if (entryHost != cleanHost) return@any false
            val entrySchemePort = extractSchemePort(it.origin)
            if (it.origin.contains("://") && entrySchemePort == null) return@any false
            if (entrySchemePort != reqSchemePort && entrySchemePort != null && reqSchemePort != null) {
                return@any false
            }
            val entryType = it.permissionType.trim().lowercase()
            matchesPermissionType(entryType, pType)
        }
    }

    private fun originKey(raw: String): String {
        val host = extractHost(raw)
        if (host.isEmpty()) return ""
        val trimmed = raw.trim()
        val hasScheme = trimmed.contains("://")
        val sp = extractSchemePort(raw)
        if (hasScheme && sp == null) return ""
        return if (sp != null) "${sp.first}://$host:${sp.second}" else host
    }

    private fun matchesPermissionType(granted: String, requested: String): Boolean {
        if (granted == requested) return true
        val grantedIsBoth = granted == "camera_microphone" || granted == "camera and microphone"
        val reqIsSingleMedia = requested == "camera" || requested == "microphone"
        return grantedIsBoth && reqIsSingleMedia
    }

    private fun extractSchemePort(raw: String): Pair<String, Int>? {
        val trimmed = raw.trim().lowercase()
        val schemeEnd = trimmed.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = trimmed.substring(0, schemeEnd)
        val authority = trimmed.substring(schemeEnd + 3)
            .substringBefore('/')
            .substringBefore('\\')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        val portStr = if (authority.startsWith("[")) {
            val closeIdx = authority.indexOf(']')
            if (closeIdx < 0) return null
            if (closeIdx + 1 < authority.length) {
                if (authority[closeIdx + 1] != ':') return null
                authority.substring(closeIdx + 2)
            } else ""
        } else {
            authority.substringAfter(':', "")
        }
        val defaultPort = when (scheme) {
            "https", "wss" -> 443
            "http", "ws" -> 80
            "ftp" -> 21
            else -> -1
        }
        val port = if (portStr.isEmpty()) {
            if (defaultPort < 0) return null
            defaultPort
        } else {
            if (!portStr.all { it in '0'..'9' }) return null
            val parsed = portStr.toIntOrNull()
            if (parsed == null || parsed !in 1..65535) return null
            parsed
        }
        return scheme to port
    }

    private fun extractHost(raw: String): String {
        val lower = raw.trim().lowercase()
        if (lower.isEmpty()) return ""
        val withoutScheme = when {
            lower.startsWith("https://") -> lower.removePrefix("https://")
            lower.startsWith("http://") -> lower.removePrefix("http://")
            lower.contains("://") -> lower.substringAfter("://")
            else -> lower
        }
        val authority = withoutScheme
            .substringBefore('/')
            .substringBefore('\\')
            .substringBefore('?')
            .substringBefore('#')
            .substringAfterLast('@')
        val host = if (authority.startsWith("[")) {
            val closeIdx = authority.indexOf(']')
            if (closeIdx < 0) return ""
            if (closeIdx + 1 < authority.length && authority[closeIdx + 1] != ':') return ""
            authority.substring(0, closeIdx + 1)
        } else {
            authority.substringBefore(':')
        }
        return host.removePrefix("www.").trim()
    }

    fun revoke(origin: String, permissionType: String) {
        val cleanKey = originKey(origin)
        val cleanHost = extractHost(origin)
        val hasSchemePort = extractSchemePort(origin) != null
        if (origin.contains("://") && !hasSchemePort) return
        val normType = permissionType.trim().lowercase()
        val changed = synchronized(lock) {
            val prev = _permissions.value
            val next = prev.filterNot {
                val entryHasScheme = extractSchemePort(it.origin) != null
                if (it.origin.contains("://") && !entryHasScheme) return@filterNot false
                val matchesOrigin = if (hasSchemePort && entryHasScheme) {
                    originKey(it.origin) == cleanKey
                } else {
                    extractHost(it.origin) == cleanHost
                }
                matchesOrigin && it.permissionType.trim().lowercase() == normType
            }
            if (next.size == prev.size) {
                false
            } else {
                _permissions.value = next
                snapshotVersion++
                true
            }
        }
        if (changed) scheduleWrite()
    }

    fun revokeOrigin(origin: String) {
        val cleanKey = originKey(origin)
        val cleanHost = extractHost(origin)
        val hasSchemePort = extractSchemePort(origin) != null
        if (origin.contains("://") && !hasSchemePort) return
        val changed = synchronized(lock) {
            val prev = _permissions.value
            val next = prev.filterNot {
                val entryHasScheme = extractSchemePort(it.origin) != null
                if (it.origin.contains("://") && !entryHasScheme) return@filterNot false
                if (hasSchemePort && entryHasScheme) originKey(it.origin) == cleanKey else extractHost(it.origin) == cleanHost
            }
            if (next.size == prev.size) {
                false
            } else {
                _permissions.value = next
                snapshotVersion++
                true
            }
        }
        if (changed) scheduleWrite()
    }

    fun clearAll() {
        val changed = synchronized(lock) {
            if (_permissions.value.isEmpty()) {
                false
            } else {
                _permissions.value = emptyList()
                snapshotVersion++
                true
            }
        }
        if (changed) scheduleWrite()
    }

    private fun readFromDisk(): List<SitePermission> {
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val origin = obj.optString(KEY_ORIGIN)
                val type = obj.optString(KEY_TYPE)
                if (origin.isBlank() || type.isBlank()) null
                else SitePermission(origin, type, obj.optLong(KEY_GRANTED_AT, 0L))
            }
        }.getOrElse {
            android.util.Log.w("ClearBrowser", "Discarding corrupt site permissions file", it)
            runCatching { AtomicJsonFile.delete(file) }
            emptyList()
        }
    }

    private fun writeToDisk(entries: List<SitePermission>): Boolean {
        return runCatching {
            if (entries.isEmpty()) {
                AtomicJsonFile.delete(file)
            } else {
                val array = JSONArray()
                for (entry in entries) {
                    array.put(
                        JSONObject().apply {
                            put(KEY_ORIGIN, entry.origin)
                            put(KEY_TYPE, entry.permissionType)
                            put(KEY_GRANTED_AT, entry.grantedAtMillis)
                        },
                    )
                }
                AtomicJsonFile.write(file, array.toString())
            }
        }.onFailure { err ->
            android.util.Log.w("SitePermissionStore", "Failed to persist site permissions", err)
        }.isSuccess
    }

    companion object {
        private const val FILE_NAME = "library/site_permissions.json"
        private const val KEY_ORIGIN = "origin"
        private const val KEY_TYPE = "type"
        private const val KEY_GRANTED_AT = "grantedAt"

        fun forContext(context: Context): SitePermissionStore =
            SitePermissionStore(File(context.filesDir, FILE_NAME))
    }
}
