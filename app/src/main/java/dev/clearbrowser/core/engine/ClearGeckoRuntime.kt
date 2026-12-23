package dev.clearbrowser.core.engine

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** Metadata for an installed WebExtension displayed in the UI. */
data class ExtensionInfo(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val isBuiltIn: Boolean,
    val isEnabled: Boolean,
    val optionsUrl: String?,
    val baseUrl: String?,
)

object ClearGeckoRuntime {
    private const val TAG = "ClearGeckoRuntime"
    const val UBLOCK_ID = "uBlock0@raymondhill.net"
    private const val UBLOCK_URI = "resource://android/assets/extensions/ublock/"

    @Volatile
    private var instance: GeckoRuntime? = null

    @Volatile
    var uBlockExtension: WebExtension? = null
        private set

    @Volatile
    var uBlockOptionsUrl: String? = null
        private set

    private val _installedExtensions = MutableStateFlow<List<ExtensionInfo>>(emptyList())
    val installedExtensions: StateFlow<List<ExtensionInfo>> = _installedExtensions.asStateFlow()

    private val registeredExtensions = java.util.concurrent.ConcurrentHashMap<String, WebExtension>()
    private val globalExtensionActions = java.util.concurrent.ConcurrentHashMap<String, WebExtension.Action>()

    /**
     * Leak-free host bridge for global `WebExtension.ActionDelegate` popup callbacks.
     * Held via [java.lang.ref.WeakReference] so destroyed engines/activities are never retained.
     */
    internal interface ExtensionPopupHost {
        fun openExtensionPopupSession(extension: WebExtension): GeckoResult<GeckoSession>?
    }

    @Volatile
    private var activePopupHost: java.lang.ref.WeakReference<ExtensionPopupHost>? = null

    internal fun setActivePopupHost(host: ExtensionPopupHost) {
        activePopupHost = java.lang.ref.WeakReference(host)
    }

    internal fun clearActivePopupHost(host: ExtensionPopupHost) {
        if (activePopupHost?.get() === host) {
            activePopupHost = null
        }
    }

    internal fun getGlobalAction(extensionId: String): WebExtension.Action? =
        globalExtensionActions[extensionId]

    private val globalActionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            if (session == null) {
                globalExtensionActions[extension.id] = action
            }
        }

        override fun onPageAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            if (session == null) {
                globalExtensionActions[extension.id] = action
            }
        }

        override fun onOpenPopup(
            extension: WebExtension,
            action: WebExtension.Action,
        ): GeckoResult<GeckoSession>? =
            activePopupHost?.get()?.openExtensionPopupSession(extension)

        override fun onTogglePopup(
            extension: WebExtension,
            action: WebExtension.Action,
        ): GeckoResult<GeckoSession>? =
            onOpenPopup(extension, action)
    }

    private fun attachGlobalActionDelegate(ext: WebExtension) {
        // GeckoView delivers default browser/page actions and popup callbacks on the
        // extension-level delegate; routing through a WeakReference avoids leaking tabs.
        ext.setActionDelegate(globalActionDelegate)
    }

    interface ExtensionPromptDelegate {
        fun onInstallPrompt(
            extension: WebExtension,
            permissions: Array<out String>,
            origins: Array<out String>,
            data: Array<out String> = emptyArray(),
        ): GeckoResult<WebExtension.PermissionPromptResponse>

        fun onUpdatePrompt(
            extension: WebExtension,
            permissions: Array<out String>,
            origins: Array<out String>,
            data: Array<out String> = emptyArray(),
        ): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(AllowOrDeny.DENY)

        fun onOptionalPrompt(
            extension: WebExtension,
            permissions: Array<out String>,
            origins: Array<out String>,
            data: Array<out String> = emptyArray(),
        ): GeckoResult<AllowOrDeny> = GeckoResult.fromValue(AllowOrDeny.DENY)
    }

    @Volatile
    var extensionPromptDelegate: ExtensionPromptDelegate? = null

    fun getExtension(id: String): WebExtension? = registeredExtensions[id]

    fun getRegisteredExtensions(): Collection<WebExtension> = registeredExtensions.values

    private fun resolveUBlockOptionsUrl(ext: WebExtension): String? {
        ext.metaData.optionsPageUrl?.takeIf { it.isNotBlank() }?.let { return it }
        @Suppress("USELESS_ELVIS") // Platform Java field can be null at runtime despite @NonNull annotation
        val base = ext.metaData.baseUrl ?: return null
        if (base.isBlank()) return null
        return if (base.endsWith("/")) "${base}dashboard.html" else "$base/dashboard.html"
    }

    fun listExtensions(runtime: GeckoRuntime? = instance): GeckoResult<List<WebExtension>> {
        val rt = runtime ?: instance ?: return GeckoResult.fromValue(emptyList())
        return rt.webExtensionController.list()
    }

    fun refreshExtensions(runtime: GeckoRuntime? = instance) {
        val rt = runtime ?: instance ?: return
        rt.webExtensionController.list().accept(
            { list ->
                val activeIds = HashSet<String>()
                val items = list?.map { ext ->
                    activeIds.add(ext.id)
                    registeredExtensions[ext.id] = ext
                    attachGlobalActionDelegate(ext)
                    val optionsUrl = ext.metaData.optionsPageUrl
                        ?: if (ext.id == UBLOCK_ID) resolveUBlockOptionsUrl(ext) else null

                    ExtensionInfo(
                        id = ext.id,
                        name = ext.metaData.name?.ifBlank { null } ?: if (ext.id == UBLOCK_ID) "uBlock Origin" else ext.id,
                        version = ext.metaData.version.orEmpty(),
                        description = ext.metaData.description.orEmpty(),
                        isBuiltIn = ext.isBuiltIn || ext.id == UBLOCK_ID,
                        isEnabled = ext.metaData.enabled,
                        optionsUrl = optionsUrl,
                        baseUrl = ext.metaData.baseUrl,
                    )
                }.orEmpty()
                val ubo = list?.find { it.id == UBLOCK_ID }
                if (ubo == null || !ubo.metaData.enabled) {
                    uBlockOptionsUrl = null
                }
                registeredExtensions.keys.retainAll(activeIds)
                globalExtensionActions.keys.retainAll(activeIds)
                if (UBLOCK_ID !in activeIds) {
                    uBlockExtension = null
                    uBlockOptionsUrl = null
                }
                _installedExtensions.value = items
            },
            { err -> Log.e(TAG, "Failed to refresh extensions", err) },
        )
    }

    fun uninstallExtension(id: String) {
        val rt = instance ?: return
        val ext = registeredExtensions[id] ?: return
        rt.webExtensionController.uninstall(ext).accept(
            { refreshExtensions() },
            { err -> Log.e(TAG, "Failed to uninstall extension $id", err) },
        )
    }

    fun get(context: Context): GeckoRuntime {
        return instance ?: synchronized(this) {
            instance ?: createRuntime(context.applicationContext).also { instance = it }
        }
    }

    val geckoViewVersion: String
        get() = runCatching {
            val ver = org.mozilla.geckoview.BuildConfig.MOZILLA_VERSION
            val buildId = org.mozilla.geckoview.BuildConfig.MOZ_APP_BUILDID
            if (!buildId.isNullOrBlank()) "$ver ($buildId)" else ver
        }.getOrDefault("159.0")

    fun revokePermissionFromHost(origin: String) {
        val trimmed = origin.trim()
        val parsedHost = runCatching { android.net.Uri.parse(trimmed).host }.getOrNull()?.takeIf { it.isNotBlank() }
        val host = parsedHost ?: run {
            val authority = trimmed.substringAfter("://", trimmed)
                .substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
            if (authority.startsWith("[")) {
                val close = authority.indexOf(']')
                if (close >= 0) authority.substring(0, close + 1) else null
            } else {
                authority.substringBefore(':').takeIf { it.isNotBlank() }
            }
        } ?: return
        instance?.storageController?.clearDataFromHost(
            host,
            org.mozilla.geckoview.StorageController.ClearFlags.PERMISSIONS or
                org.mozilla.geckoview.StorageController.ClearFlags.SITE_SETTINGS,
        )
    }

    fun clearAllPermissions() {
        instance?.storageController?.clearData(
            org.mozilla.geckoview.StorageController.ClearFlags.PERMISSIONS or
                org.mozilla.geckoview.StorageController.ClearFlags.SITE_SETTINGS,
        )
    }

    fun setPreferredColorScheme(scheme: Int) {
        instance?.settings?.setPreferredColorScheme(scheme)
    }

    fun setFontSizeFactor(factor: Float) {
        instance?.settings?.fontSizeFactor = factor
    }

    fun getUBlockDashboardUrl(callback: (String?) -> Unit) {
        val cached = uBlockOptionsUrl
        if (!cached.isNullOrBlank()) {
            callback(cached)
            return
        }
        val rt = instance
        if (rt == null) {
            callback(null)
            return
        }
        rt.webExtensionController.list().accept(
            { list ->
                val ubo = list?.find { it.id == UBLOCK_ID }
                if (ubo != null && ubo.metaData.enabled) {
                    uBlockExtension = ubo
                    val url = resolveUBlockOptionsUrl(ubo)
                    if (!url.isNullOrBlank()) {
                        uBlockOptionsUrl = url
                    }
                    callback(url)
                } else {
                    callback(null)
                }
            },
            { error ->
                Log.e(TAG, "Failed to list extensions", error)
                callback(null)
            },
        )
    }

    private fun createRuntime(context: Context): GeckoRuntime {
        val settings = GeckoRuntimeSettings.Builder()
            .aboutConfigEnabled(dev.clearbrowser.BuildConfig.DEBUG)
            .extensionsWebAPIEnabled(true)
            .loginAutofillEnabled(false)
            .contentBlocking(
                ContentBlocking.Settings.Builder()
                    .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
                    .antiTracking(ContentBlocking.AntiTracking.STRICT)
                    .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
                    .cookiePurging(true)
                    .queryParameterStrippingEnabled(true)
                    .build(),
            )
            .build()

        val runtime = GeckoRuntime.create(context, settings)

        // Delegate for prompt confirmations during extension installation from AMO or file
        runtime.webExtensionController.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse>? {
                Log.i(TAG, "Extension install requested: ${extension.id} (${extension.metaData.name})")
                // Pre-approved bundled extensions
                if (extension.id == UBLOCK_ID && extension.isBuiltIn) {
                    return GeckoResult.fromValue(
                        WebExtension.PermissionPromptResponse(
                            true, // isPermissionsGranted
                            true, // isPrivateModeGranted
                            false, // isTechnicalAndInteractionDataGranted
                        ),
                    )
                }
                val delegate = extensionPromptDelegate
                if (delegate != null) {
                    return delegate.onInstallPrompt(extension, permissions, origins, data)
                }
                Log.w(TAG, "Rejecting extension install for ${extension.id}: no prompt delegate to confirm permissions")
                return GeckoResult.fromValue(
                    WebExtension.PermissionPromptResponse(
                        false,
                        false,
                        false,
                    ),
                )
            }

            override fun onUpdatePrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): GeckoResult<AllowOrDeny>? {
                if (extension.id == UBLOCK_ID && extension.isBuiltIn) {
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
                val delegate = extensionPromptDelegate
                if (delegate != null) {
                    return delegate.onUpdatePrompt(extension, permissions, origins, data)
                }
                Log.w(TAG, "Rejecting extension update for ${extension.id}: no prompt delegate to confirm new permissions")
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }

            override fun onOptionalPrompt(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): GeckoResult<AllowOrDeny>? {
                if (extension.id == UBLOCK_ID && extension.isBuiltIn) {
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
                val delegate = extensionPromptDelegate
                if (delegate != null) {
                    return delegate.onOptionalPrompt(extension, permissions, origins, data)
                }
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
        }

        // Listen for extension readiness and install/uninstall events
        runtime.webExtensionController.setAddonManagerDelegate(object : WebExtensionController.AddonManagerDelegate {
            override fun onInstalled(extension: WebExtension) {
                Log.i(TAG, "Extension onInstalled: ${extension.id}")
                refreshExtensions(runtime)
            }

            override fun onUninstalled(extension: WebExtension) {
                Log.i(TAG, "Extension onUninstalled: ${extension.id}")
                registeredExtensions.remove(extension.id)
                globalExtensionActions.remove(extension.id)
                if (extension.id == UBLOCK_ID) {
                    uBlockExtension = null
                    uBlockOptionsUrl = null
                }
                refreshExtensions(runtime)
            }

            override fun onEnabled(extension: WebExtension) {
                refreshExtensions(runtime)
            }

            override fun onDisabled(extension: WebExtension) {
                if (extension.id == UBLOCK_ID) {
                    uBlockOptionsUrl = null
                }
                refreshExtensions(runtime)
            }

            override fun onReady(extension: WebExtension) {
                Log.i(TAG, "Extension onReady: ${extension.id}, options=${extension.metaData.optionsPageUrl}, base=${extension.metaData.baseUrl}")
                registeredExtensions[extension.id] = extension
                attachGlobalActionDelegate(extension)
                if (extension.id == UBLOCK_ID) {
                    uBlockExtension = extension
                    val url = resolveUBlockOptionsUrl(extension)
                    if (!url.isNullOrBlank()) {
                        uBlockOptionsUrl = url
                        Log.i(TAG, "uBlock dashboard URL resolved: $url")
                    }
                }
                refreshExtensions(runtime)
            }
        })

        // Register bundled uBlock Origin as a built-in extension
        runtime.webExtensionController
            .ensureBuiltIn(UBLOCK_URI, UBLOCK_ID)
            .accept(
                { extension ->
                    Log.i(TAG, "uBlock Origin registered: ${extension?.id}, options=${extension?.metaData?.optionsPageUrl}, base=${extension?.metaData?.baseUrl}")
                    if (extension != null) {
                        uBlockExtension = extension
                        registeredExtensions[extension.id] = extension
                        attachGlobalActionDelegate(extension)
                        runtime.webExtensionController.setAllowedInPrivateBrowsing(extension, true).accept(
                            { updated ->
                                if (updated != null) {
                                    uBlockExtension = updated
                                    registeredExtensions[updated.id] = updated
                                    resolveUBlockOptionsUrl(updated)?.takeIf { it.isNotBlank() }?.let {
                                        uBlockOptionsUrl = it
                                    }
                                }
                            },
                            { err -> Log.w(TAG, "Failed to allow uBlock in private browsing", err) },
                        )
                        val url = resolveUBlockOptionsUrl(extension)
                        if (!url.isNullOrBlank()) {
                            uBlockOptionsUrl = url
                        }
                    }
                    refreshExtensions(runtime)
                },
                { error ->
                    Log.e(TAG, "Failed to register uBlock Origin", error)
                },
            )

        return runtime
    }
}
