package dev.clearbrowser.core.engine

import android.webkit.URLUtil
import java.net.URLDecoder

internal object DownloadFilenameResolver {
    private const val MAX_FILENAME_BYTES = 200
    private val BIDI_AND_CNTRL = Regex("[\\p{Cntrl}\\u061C\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069]")
    private val RESERVED_CHARS = Regex("[\\\\/:*?\"<>|]")
    private val WINDOWS_RESERVED_NAMES = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    fun resolve(
        url: String,
        contentDisposition: String?,
        mimeType: String?,
    ): String {
        val fromDisposition = parseDispositionFilename(contentDisposition)
        if (!fromDisposition.isNullOrBlank()) return sanitizeFilename(fromDisposition)
        val cleanMime = mimeType?.substringBefore(';')?.trim()?.ifBlank { null }
        return sanitizeFilename(URLUtil.guessFileName(url, contentDisposition, cleanMime))
    }

    internal fun sanitizeFilename(raw: String?): String {
        val base = raw.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(BIDI_AND_CNTRL, "")
            .replace(RESERVED_CHARS, "_")
            .trim()
            .trimStart('.')
            .trimEnd(' ', '.')
        val capped = truncateUtf8(base, MAX_FILENAME_BYTES).trimEnd(' ', '.')
        if (capped.isBlank() || capped == "." || capped == "..") return "download"
        val stem = capped.substringBefore('.').uppercase()
        return if (stem in WINDOWS_RESERVED_NAMES) "_$capped" else capped
    }

    private fun truncateUtf8(value: String, maxBytes: Int): String {
        if (value.toByteArray(Charsets.UTF_8).size <= maxBytes) return value
        val dot = value.lastIndexOf('.')
        val ext = if (dot > 0 && value.length - dot <= 16) value.substring(dot) else ""
        val extBytes = ext.toByteArray(Charsets.UTF_8).size
        val stemBudget = (maxBytes - extBytes).coerceAtLeast(1)
        val stem = if (ext.isNotEmpty()) value.substring(0, dot) else value
        val sb = StringBuilder()
        var used = 0
        var i = 0
        while (i < stem.length) {
            val cp = stem.codePointAt(i)
            val chunk = String(Character.toChars(cp))
            val chunkBytes = chunk.toByteArray(Charsets.UTF_8).size
            if (used + chunkBytes > stemBudget) break
            sb.append(chunk)
            used += chunkBytes
            i += Character.charCount(cp)
        }
        return sb.toString() + ext
    }

    private fun parseDispositionFilename(contentDisposition: String?): String? {
        val header = contentDisposition?.takeIf { it.isNotBlank() } ?: return null
        val params = splitHeaderParams(header)

        // Pass 1: RFC 5987 extended filename* parameter (charset'lang'percent-encoded)
        for (part in params) {
            val eqIdx = part.indexOf('=')
            if (eqIdx <= 0) continue
            val key = part.substring(0, eqIdx).trim().lowercase()
            if (key == "filename*") {
                val rawValue = part.substring(eqIdx + 1).trim().trim('"')
                val firstQuote = rawValue.indexOf('\'')
                val secondQuote = if (firstQuote >= 0) rawValue.indexOf('\'', firstQuote + 1) else -1
                if (firstQuote >= 0 && secondQuote > firstQuote) {
                    val charset = rawValue.substring(0, firstQuote).trim().ifBlank { "UTF-8" }
                    val encoded = rawValue.substring(secondQuote + 1).trim()
                    if (encoded.isNotBlank()) {
                        // Preserve literal '+' characters (URLDecoder turns '+' into space).
                        val safe = encoded.replace("+", "%2B")
                        val decoded = runCatching { URLDecoder.decode(safe, charset) }
                            .getOrElse { runCatching { URLDecoder.decode(safe, "UTF-8") }.getOrDefault(encoded) }
                        if (decoded.isNotBlank()) return decoded
                    }
                }
            }
        }

        // Pass 2: plain filename parameter (exact match, never matching filename* or filename_foo)
        for (part in params) {
            val eqIdx = part.indexOf('=')
            if (eqIdx <= 0) continue
            val key = part.substring(0, eqIdx).trim().lowercase()
            if (key == "filename") {
                val raw = part.substring(eqIdx + 1).trim()
                val unquoted = if (raw.length >= 2 && raw.startsWith('"') && raw.endsWith('"')) {
                    unescapeQuotedString(raw.substring(1, raw.length - 1))
                } else {
                    raw
                }
                if (unquoted.isNotBlank()) return unquoted
            }
        }
        return null
    }

    private fun unescapeQuotedString(input: String): String {
        val sb = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                sb.append(input[i + 1])
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    private fun splitHeaderParams(header: String): List<String> {
        val result = ArrayList<String>()
        val current = StringBuilder()
        var inQuotes = false
        var escaped = false
        for (ch in header) {
            when {
                escaped -> {
                    current.append(ch)
                    escaped = false
                }
                ch == '\\' && inQuotes -> {
                    current.append(ch)
                    escaped = true
                }
                ch == '"' -> {
                    inQuotes = !inQuotes
                    current.append(ch)
                }
                ch == ';' && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) result.add(current.toString().trim())
        return result
    }
}
