package dev.clearbrowser.core.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Encodes and decodes bookmarks for standard interoperability.
 *
 * Supports the universal Netscape Bookmark HTML format (`<!DOCTYPE NETSCAPE-Bookmark-file-1>`)
 * used by Firefox, Chrome, Safari, Brave, Edge, and desktop browsers, as well as JSON backups.
 */
object BookmarkCodec {

    fun exportToHtml(bookmarks: List<Bookmark>): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
        sb.append("<!-- This is an automatically generated file. -->\n")
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
        sb.append("<TITLE>Bookmarks</TITLE>\n")
        sb.append("<H1>Bookmarks</H1>\n")
        sb.append("<DL><p>\n")
        for (b in bookmarks) {
            val title = escapeHtml(b.title.ifBlank { b.url })
            val addDateSeconds = b.createdAtMillis / 1000L
            sb.append("    <DT><A HREF=\"").append(escapeHtml(b.url)).append("\"")
            if (addDateSeconds > 0) {
                sb.append(" ADD_DATE=\"").append(addDateSeconds).append("\"")
            }
            sb.append(">").append(title).append("</A>\n")
        }
        sb.append("</DL><p>\n")
        return sb.toString()
    }

    fun importFromHtmlOrJson(content: String): List<Bookmark> {
        val trimmed = content.trim()
        if (trimmed.startsWith("[") || trimmed.startsWith("{")) {
            val jsonResult = parseJsonOrNull(trimmed)
            if (jsonResult != null) return jsonResult
        }
        return parseHtml(trimmed)
    }

    private fun parseHtml(html: String): List<Bookmark> {
        val anchorRegex = Regex(
            """<A\s+((?:[^>"']|"[^"]*"|'[^']*')*)>(.*?)</A>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        val list = mutableListOf<Bookmark>()
        val maxSeconds = Long.MAX_VALUE / 1000L
        for (match in anchorRegex.findAll(html)) {
            val attrs = parseTagAttributes(match.groupValues[1])
            val rawUrl = attrs["href"]?.trim() ?: continue
            val unescapedUrl = unescapeHtmlEntities(rawUrl)
            val title = unescapeHtml(match.groupValues[2].trim())
            val seconds = attrs["add_date"]?.trim()?.toLongOrNull() ?: 0L
            val millis = if (seconds in 1..maxSeconds) seconds * 1000L else System.currentTimeMillis()
            val normalized = normalizeWebUrl(unescapedUrl)
            if (normalized != null) {
                list.add(Bookmark(url = normalized, title = title, createdAtMillis = millis))
            }
        }
        return list
    }

    /** Single-pass HTML attribute tokenizer so values inside quotes never match as attribute names. */
    private fun parseTagAttributes(raw: String): Map<String, String> {
        val result = HashMap<String, String>()
        var i = 0
        val n = raw.length
        while (i < n) {
            while (i < n && raw[i].isWhitespace()) i++
            if (i >= n) break
            val nameStart = i
            while (i < n && !raw[i].isWhitespace() && raw[i] != '=' && raw[i] != '>') i++
            val name = raw.substring(nameStart, i).lowercase()
            while (i < n && raw[i].isWhitespace()) i++
            if (i >= n || raw[i] != '=') continue
            i++ // skip '='
            while (i < n && raw[i].isWhitespace()) i++
            if (i >= n) break
            val value = when (raw[i]) {
                '"', '\'' -> {
                    val quote = raw[i++]
                    val start = i
                    while (i < n && raw[i] != quote) i++
                    val v = raw.substring(start, i)
                    if (i < n) i++ // skip closing quote
                    v
                }
                else -> {
                    val start = i
                    while (i < n && !raw[i].isWhitespace() && raw[i] != '>') i++
                    raw.substring(start, i)
                }
            }
            if (name.isNotEmpty() && name !in result) {
                result[name] = value
            }
        }
        return result
    }

    private fun parseJsonOrNull(jsonString: String): List<Bookmark>? {
        return runCatching {
            val array = if (jsonString.startsWith("[")) {
                JSONArray(jsonString)
            } else {
                val obj = JSONObject(jsonString)
                obj.optJSONArray("bookmarks") ?: JSONArray()
            }
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val url = item.optString("url")
                val normalized = normalizeWebUrl(url) ?: return@mapNotNull null
                val title = item.optString("title")
                val createdAt = item.optLong("createdAt", item.optLong("createdAtMillis", System.currentTimeMillis()))
                Bookmark(url = normalized, title = title, createdAtMillis = createdAt)
            }
        }.getOrNull()
    }

    private fun escapeHtml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    /** Single-pass HTML entity decoder to prevent double-unescaping (e.g. `&#38;lt;` -> `&lt;`). */
    private fun unescapeHtmlEntities(text: String): String {
        return HTML_ENTITY_REGEX.replace(text) { match ->
            val hex = match.groupValues[1]
            val dec = match.groupValues[2]
            val named = match.groupValues[3]
            when {
                hex.isNotEmpty() || dec.isNotEmpty() -> {
                    val codePoint = if (hex.isNotEmpty()) hex.toIntOrNull(16) else dec.toIntOrNull(10)
                    if (codePoint != null && Character.isValidCodePoint(codePoint) &&
                        codePoint >= 0x20 && codePoint != 0x7F &&
                        (!Character.isBmpCodePoint(codePoint) || !Character.isSurrogate(codePoint.toChar()))
                    ) {
                        String(Character.toChars(codePoint))
                    } else {
                        match.value
                    }
                }
                else -> when (named.lowercase()) {
                    "lt" -> "<"
                    "gt" -> ">"
                    "quot" -> "\""
                    "apos" -> "'"
                    "nbsp" -> " "
                    "amp" -> "&"
                    else -> match.value
                }
            }
        }.trim()
    }

    private fun unescapeHtml(text: String): String {
        val withoutTags = text.replace(Regex("<[^>]*>"), "")
        return unescapeHtmlEntities(withoutTags)
    }

    private val HTML_ENTITY_REGEX = Regex("&#(?:[xX]([0-9a-fA-F]{1,6})|([0-9]{1,7}));|&(lt|gt|quot|apos|nbsp|amp);", RegexOption.IGNORE_CASE)
}
