package dev.clearbrowser.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

interface SearchSuggestionsFetcher {
    suspend fun fetch(engine: SearchEngine, query: String): List<String>
}

object DefaultSearchSuggestionsFetcher : SearchSuggestionsFetcher {
    private const val MAX_RESPONSE_BYTES = 128 * 1024
    private const val MAX_SUGGESTIONS = 12

    override suspend fun fetch(engine: SearchEngine, query: String): List<String> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()
        val urlString = engine.suggestUrl(trimmed) ?: return@withContext emptyList()
        var connection: HttpURLConnection? = null
        try {
            val url = URL(urlString)
            if (!url.protocol.equals("https", ignoreCase = true)) return@withContext emptyList()
            connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 2000
                readTimeout = 2000
                setRequestProperty("Accept", "application/json,application/x-suggestions+json,*/*")
            }
            if (connection.responseCode in 200..299) {
                val len = connection.contentLength
                if (len > MAX_RESPONSE_BYTES) return@withContext emptyList()
                val bytes = connection.inputStream.use { input ->
                    val buf = ByteArray(4096)
                    val out = java.io.ByteArrayOutputStream()
                    var total = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n == -1) break
                        total += n
                        if (total > MAX_RESPONSE_BYTES) return@withContext emptyList()
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                parseOpenSearchSuggestions(String(bytes, Charsets.UTF_8))
            } else {
                emptyList()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }

    internal fun parseOpenSearchSuggestions(jsonString: String): List<String> {
        return try {
            val array = JSONArray(jsonString)
            val suggestions = array.optJSONArray(1) ?: return emptyList()
            val list = ArrayList<String>(suggestions.length().coerceAtMost(MAX_SUGGESTIONS))
            for (i in 0 until suggestions.length()) {
                if (list.size >= MAX_SUGGESTIONS) break
                if (suggestions.isNull(i)) continue
                val item = suggestions.optString(i)
                if (item.isNotBlank()) {
                    list.add(item)
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}
