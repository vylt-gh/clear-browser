package dev.clearbrowser.core.engine

import android.content.Intent
import android.net.Uri
import java.net.URLEncoder

sealed interface ExternalUrlAction {
    /** The URL is an internal browser URL (http, https, about, etc.) and should be handled by the engine. */
    data object PassToBrowser : ExternalUrlAction

    /** The URL resolved to an external Activity intent and should be started. */
    data class LaunchIntent(val intent: Intent) : ExternalUrlAction

    /** The external intent failed or was not found, but provided a web fallback URL. */
    data class LoadFallback(val fallbackUrl: String) : ExternalUrlAction

    /** The URL could not be handled externally and has no fallback. */
    data object HandledNone : ExternalUrlAction
}

object ExternalUrlHandler {
    private val INTERNAL_SCHEMES = setOf(
        "http", "https", "about", "data", "file", "javascript", "resource", "blob", "moz-extension"
    )

    private val BLOCKED_EXTERNAL_DATA_SCHEMES = setOf(
        "file", "content", "javascript", "resource", "data", "intent", "blob", "about", "moz-extension"
    )

    private const val UNSAFE_INTENT_FLAGS =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION or
            Intent.FLAG_ACTIVITY_CLEAR_TASK

    fun handle(
        url: String,
        canResolve: (Intent) -> Boolean,
    ): ExternalUrlAction {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isBlank()) return ExternalUrlAction.PassToBrowser
        val scheme = trimmedUrl.substringBefore(':', "").lowercase()

        if (scheme in INTERNAL_SCHEMES) {
            return ExternalUrlAction.PassToBrowser
        }

        // Never launch external activities for content:// URIs from web content.
        if (scheme == "content") {
            return ExternalUrlAction.HandledNone
        }

        if (scheme == "intent") {
            // Check raw declared scheme up front (works both on device and when Intent.parseUri is stubbed).
            val parsedExtras = parseIntentUri(trimmedUrl)
            if (parsedExtras.schemeBlocked) {
                return ExternalUrlAction.HandledNone
            }

            var intent: Intent? = try {
                Intent.parseUri(trimmedUrl, Intent.URI_INTENT_SCHEME)?.apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    component = null
                    selector = null
                    flags = flags and UNSAFE_INTENT_FLAGS.inv()
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    val dataScheme = data?.scheme?.lowercase()
                    if (dataScheme != null && dataScheme in BLOCKED_EXTERNAL_DATA_SCHEMES) {
                        return ExternalUrlAction.HandledNone
                    }
                }
            } catch (_: Exception) {
                null
            }

            // Use fallback parser extras only when Intent.parseUri failed/was stubbed so stripped
            // selector sub-intent fields never leak into fallback redirects.
            val fallbackUrl = if (intent != null) {
                intent.getStringExtra("browser_fallback_url")
            } else {
                parsedExtras.fallbackUrl
            }
            val packageName = if (intent != null) {
                intent.`package`
            } else {
                parsedExtras.packageName
            }

            if (intent == null) {
                val dataUri = parsedExtras.dataUri
                val dataScheme = dataUri?.substringBefore(':', "")?.lowercase()
                if (dataScheme != null && dataScheme in BLOCKED_EXTERNAL_DATA_SCHEMES) {
                    return ExternalUrlAction.HandledNone
                }
                intent = if (!dataUri.isNullOrBlank()) {
                    Intent(Intent.ACTION_VIEW, Uri.parse(dataUri)).apply {
                        addCategory(Intent.CATEGORY_BROWSABLE)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (!packageName.isNullOrBlank()) setPackage(packageName)
                    }
                } else {
                    null
                }
            }

            if (intent != null && canResolve(intent)) {
                return ExternalUrlAction.LaunchIntent(intent)
            }

            if (!fallbackUrl.isNullOrBlank() && isHttpOrHttps(fallbackUrl)) {
                return ExternalUrlAction.LoadFallback(fallbackUrl)
            }

            if (!packageName.isNullOrBlank()) {
                val encodedPkg = encodeParam(packageName)
                val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$encodedPkg")).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                return if (canResolve(marketIntent)) {
                    ExternalUrlAction.LaunchIntent(marketIntent)
                } else {
                    ExternalUrlAction.LoadFallback("https://play.google.com/store/apps/details?id=$encodedPkg")
                }
            }

            return ExternalUrlAction.HandledNone
        }

        // Standard external schemes: mailto, tel, sms, market, geo, maps, etc.
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmedUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (canResolve(intent)) {
                ExternalUrlAction.LaunchIntent(intent)
            } else if (scheme == "market") {
                val pkg = runCatching { Uri.parse(trimmedUrl).getQueryParameter("id") }.getOrNull()
                    ?: MARKET_ID_REGEX.find(trimmedUrl)?.groupValues?.get(1)
                if (!pkg.isNullOrBlank()) {
                    ExternalUrlAction.LoadFallback("https://play.google.com/store/apps/details?id=${encodeParam(pkg)}")
                } else {
                    ExternalUrlAction.HandledNone
                }
            } else {
                ExternalUrlAction.HandledNone
            }
        } catch (_: Exception) {
            ExternalUrlAction.HandledNone
        }
    }

    private fun isHttpOrHttps(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
    }

    private fun encodeParam(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)

    data class ParsedIntentData(
        val packageName: String? = null,
        val fallbackUrl: String? = null,
        val dataUri: String? = null,
        val schemeBlocked: Boolean = false,
    )

    private val MARKET_ID_REGEX = Regex("[?&]id=([^&#]+)")

    fun parseIntentUri(url: String): ParsedIntentData {
        var packageName: String? = null
        var fallbackUrl: String? = null
        var scheme: String? = null

        val fragmentIndex = url.lastIndexOf("#Intent;")
        val rawUriPart = if (fragmentIndex != -1) url.substring(0, fragmentIndex) else url
        val intentParams = if (fragmentIndex != -1) url.substring(fragmentIndex + "#Intent;".length) else ""

        for (param in intentParams.split(';')) {
            val trimmed = param.trim()
            if (trimmed == "SEL" || trimmed == "end") break
            when {
                trimmed.startsWith("package=") -> packageName = trimmed.substringAfter("package=")
                trimmed.startsWith("scheme=") -> scheme = trimmed.substringAfter("scheme=")
                trimmed.startsWith("S.browser_fallback_url=") -> {
                    val raw = trimmed.substringAfter("S.browser_fallback_url=").replace("+", "%2B")
                    fallbackUrl = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                }
                trimmed.startsWith("browser_fallback_url=") -> {
                    val raw = trimmed.substringAfter("browser_fallback_url=").replace("+", "%2B")
                    fallbackUrl = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
                }
            }
        }

        val schemeLower = scheme?.lowercase()
        val schemeBlocked = schemeLower != null && schemeLower in BLOCKED_EXTERNAL_DATA_SCHEMES

        val rawDataUri = if (rawUriPart.startsWith("intent://", ignoreCase = true)) {
            val afterIntent = rawUriPart.substring("intent://".length)
            val effectiveScheme = schemeLower ?: "https"
            if (effectiveScheme in BLOCKED_EXTERNAL_DATA_SCHEMES) null else "$effectiveScheme://$afterIntent"
        } else if (rawUriPart.startsWith("intent:", ignoreCase = true)) {
            val afterIntent = rawUriPart.substring("intent:".length)
            val effectiveScheme = schemeLower ?: ""
            if (effectiveScheme.isNotBlank() && effectiveScheme !in BLOCKED_EXTERNAL_DATA_SCHEMES) {
                "$effectiveScheme:$afterIntent"
            } else null
        } else null

        return ParsedIntentData(
            packageName = packageName,
            fallbackUrl = fallbackUrl,
            dataUri = rawDataUri,
            schemeBlocked = schemeBlocked,
        )
    }
}
