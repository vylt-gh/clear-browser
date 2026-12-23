package dev.clearbrowser.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Collections
import java.util.HashSet

/**
 * Extracts a normalized hostname for favicon lookups from a URL.
 * Returns null if the URL has no host, is blank, or is an internal browser page.
 */
fun extractFaviconHost(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.isBlank()) return null
    if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
        return null
    }
    val authority = trimmed.substringAfter("://")
        .substringBefore('/')
        .substringBefore('?')
        .substringBefore('#')
        .substringAfterLast('@')
    val host = if (authority.startsWith("[")) {
        authority.substringBefore(']') + "]"
    } else {
        authority.substringBefore(':')
    }.removePrefix("www.")
        .trim()
        .lowercase()
    return if (host.isBlank() || host.contains(' ') || !host.contains('.') || host.contains("..")) null else host
}

/**
 * Privacy-first, local favicon cache and direct fetcher.
 *
 * Favicons are fetched directly from the visited host at `https://${host}/favicon.ico`.
 * No third-party proxy, telemetry, or lookup services are ever contacted.
 *
 * - In-memory [LruCache] is byte-bounded and never stores private-tab favicons.
 * - Disk cache stores PNGs under `cacheDir/favicons/`.
 * - Private browsing tabs never read from or write to memory or disk caches.
 */
class FaviconStore(
    context: Context,
    private val diskCacheDir: File = File(context.cacheDir, "favicons"),
) {
    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEMORY_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount.coerceAtLeast(1)
    }

    private val failedHosts = Collections.synchronizedSet(HashSet<String>())
    private val cacheLock = Any()

    @Volatile
    private var clearGeneration: Long = 0L

    /**
     * Synchronously returns cached favicon from memory if already available.
     */
    fun getFromMemory(host: String): Bitmap? = memoryCache.get(host)

    /**
     * Loads a favicon for the given URL:
     * 1. Check memory cache (non-private only).
     * 2. If not private, check disk cache.
     * 3. Fetch direct from https://${host}/favicon.ico.
     * 4. Decode PNG or ICO (DIB/PNG).
     * 5. If not private, save to memory and disk cache.
     */
    suspend fun loadFavicon(url: String, isPrivate: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        val host = extractFaviconHost(url) ?: return@withContext null
        val gen = clearGeneration

        // Private tabs must not read or pollute shared memory/negative/disk caches.
        if (!isPrivate) {
            // 1. Memory cache
            memoryCache.get(host)?.let { return@withContext it }

            // Negative cache check
            if (failedHosts.contains(host)) return@withContext null

            // 2. Disk cache (non-private only)
            val diskFile = File(diskCacheDir, "$host.png")
            val cachedBmp = synchronized(cacheLock) {
                if (diskFile.exists() && diskFile.length() > 0) {
                    val decoded = runCatching { decodeBoundedFile(diskFile) }.getOrNull()
                    if (decoded == null) diskFile.delete()
                    decoded
                } else {
                    null
                }
            }
            if (cachedBmp != null) {
                synchronized(cacheLock) {
                    if (gen == clearGeneration) memoryCache.put(host, cachedBmp)
                }
                return@withContext cachedBmp
            }
        }

        // 3. Direct network fetch
        val fetchedBytes = fetchFaviconBytes(host)
        if (fetchedBytes == null || fetchedBytes.isEmpty()) {
            if (!isPrivate) {
                synchronized(cacheLock) {
                    if (gen == clearGeneration) rememberFailure(host)
                }
            }
            return@withContext null
        }

        // 4. Decode
        val bitmap = FaviconDecoder.decode(fetchedBytes)
        if (bitmap == null) {
            if (!isPrivate) {
                synchronized(cacheLock) {
                    if (gen == clearGeneration) rememberFailure(host)
                }
            }
            return@withContext null
        }

        // 5. Cache (non-private only, skip if clear() ran while fetching)
        if (!isPrivate) {
            synchronized(cacheLock) {
                if (gen == clearGeneration) {
                    memoryCache.put(host, bitmap)
                }
            }
            saveToDisk(host, bitmap, gen)
        }

        return@withContext bitmap
    }

    private fun rememberFailure(host: String) {
        if (failedHosts.size >= MAX_FAILED_HOSTS) {
            failedHosts.clear()
        }
        failedHosts.add(host)
    }

    private fun decodeBoundedFile(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = FaviconDecoder.computeSampleSize(bounds.outWidth, bounds.outHeight, MAX_ICON_PX)
        return BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )
    }

    private fun saveToDisk(host: String, bitmap: Bitmap, expectedGen: Long) {
        synchronized(cacheLock) {
            if (expectedGen != clearGeneration) return
            val tempFile = File(diskCacheDir, "$host.${java.util.UUID.randomUUID()}.tmp")
            runCatching {
                diskCacheDir.mkdirs()
                FileOutputStream(tempFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                val destFile = File(diskCacheDir, "$host.png")
                if (!tempFile.renameTo(destFile)) {
                    tempFile.delete()
                }
            }.onFailure {
                tempFile.delete()
                Log.w(TAG, "Failed to save favicon for $host", it)
            }
        }
    }

    private fun isSafePublicAddress(addr: InetAddress): Boolean {
        if (addr.isLoopbackAddress ||
            addr.isSiteLocalAddress ||
            addr.isLinkLocalAddress ||
            addr.isAnyLocalAddress ||
            addr.isMulticastAddress
        ) {
            return false
        }
        val b = addr.address
        return when (b.size) {
            4 -> {
                val o0 = b[0].toInt() and 0xFF
                val o1 = b[1].toInt() and 0xFF
                val isZeroNet = o0 == 0
                val isCgnat = o0 == 100 && o1 in 64..127
                !isZeroNet && !isCgnat
            }
            16 -> {
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                val isUla = (b0 and 0xFE) == 0xFC // fc00::/7
                val is6to4 = b0 == 0x20 && b1 == 0x02 // 2002::/16
                val isNat64 = b0 == 0x00 && b1 == 0x64 &&
                    (b[2].toInt() and 0xFF) == 0xFF && (b[3].toInt() and 0xFF) == 0x9B // 64:ff9b::/96
                !isUla && !is6to4 && !isNat64
            }
            else -> false
        }
    }

    private fun isSafePublicHost(host: String): Boolean {
        return runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.all(::isSafePublicAddress)
        }.getOrDefault(false)
    }

    private fun fetchFaviconBytes(host: String): ByteArray? {
        var currentUrl = "https://$host/favicon.ico"
        var redirects = 0
        val maxRedirects = 3

        while (true) {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(currentUrl)
                if (!url.protocol.equals("https", ignoreCase = true)) return null
                if (!isSafePublicHost(url.host)) return null

                conn = url.openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 3000
                conn.readTimeout = 3000
                conn.setRequestProperty("Accept", "image/png,image/x-icon,image/*,*/*;q=0.8")

                val code = conn.responseCode
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    if (redirects >= maxRedirects) return null
                    val location = conn.getHeaderField("Location")?.trim() ?: return null
                    val resolved = runCatching { URL(url, location) }.getOrNull() ?: return null
                    if (!resolved.protocol.equals("https", ignoreCase = true)) return null
                    currentUrl = resolved.toString()
                    redirects++
                    continue
                }

                if (code !in 200..299) {
                    return null
                }

                val contentLength = conn.contentLength
                if (contentLength > MAX_FAVICON_BYTES) {
                    return null
                }

                conn.inputStream.use { input ->
                    val buffer = ByteArrayOutputStream()
                    val data = ByteArray(4096)
                    var bytesRead: Int
                    var total = 0
                    while (input.read(data).also { bytesRead = it } != -1) {
                        total += bytesRead
                        if (total > MAX_FAVICON_BYTES) return null
                        buffer.write(data, 0, bytesRead)
                    }
                    return buffer.toByteArray()
                }
            } catch (_: Exception) {
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    fun clear() {
        synchronized(cacheLock) {
            clearGeneration++
            memoryCache.evictAll()
            failedHosts.clear()
            runCatching {
                diskCacheDir.listFiles()?.forEach { it.delete() }
            }
        }
    }

    companion object {
        private const val TAG = "FaviconStore"
        private const val MAX_MEMORY_CACHE_BYTES = 4 * 1024 * 1024 // 4 MB
        private const val MAX_FAILED_HOSTS = 256
        private const val MAX_FAVICON_BYTES = 512 * 1024
        private const val MAX_ICON_PX = 256
    }
}
