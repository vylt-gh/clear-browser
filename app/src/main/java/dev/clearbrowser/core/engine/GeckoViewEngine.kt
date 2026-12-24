package dev.clearbrowser.core.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import dev.clearbrowser.R
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.ScreenLength
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebResponse

/**
 * Mozilla GeckoView implementation of [Engine].
 *
 * Runs Gecko as the web rendering engine with full support for WebExtensions
 * (including uBlock Origin MV2) and strict privacy/tracking protection.
 */
class GeckoViewEngine(
    private val context: Context,
    private val listener: EngineListener,
    private val host: BrowserHost,
    val profile: BrowserProfile = BrowserProfile.DEFAULT,
    private val runtime: GeckoRuntime = ClearGeckoRuntime.get(context),
    private val settingsStore: dev.clearbrowser.core.data.SettingsStore = dev.clearbrowser.core.data.SettingsStore(context),
    private val sitePermissionStore: dev.clearbrowser.core.data.SitePermissionStore = dev.clearbrowser.core.data.SitePermissionStore.forContext(context),
    initialUrl: String? = null,
) : Engine, ClearGeckoRuntime.ExtensionPopupHost {

    private var findGeneration: Long = 0L
    @Volatile
    private var pendingScrollUpdate: GeckoSession.ScrollPositionUpdate? = null
    private val scrollDispatchScheduled = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile
    private var destroyed = false
    private var isFullScreen = false
    private var hostResumed = true
    private var liveLoopActive = false
    private val samplerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val choreographer = android.view.Choreographer.getInstance()
    private val liveFrameCallback = object : android.view.Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!shouldRunLiveSampling()) {
                liveLoopActive = false
                return
            }
            sampleBackdrop(force = false)
            choreographer.postFrameCallback(this)
        }
    }

    private fun isLiquidGlass(): Boolean =
        settingsStore.state.value.chromeTheme == dev.clearbrowser.core.data.ChromeTheme.LIQUID_GLASS

    private fun isMaterialChrome(): Boolean =
        settingsStore.state.value.chromeTheme == dev.clearbrowser.core.data.ChromeTheme.MATERIAL

    private fun shouldRunLiveSampling(): Boolean =
        !destroyed &&
            active &&
            hostResumed &&
            container != null &&
            !isFullScreen &&
            !isOnBlankDocument() &&
            isLiquidGlass() &&
            geckoView.isAttachedToWindow &&
            geckoView.windowVisibility == android.view.View.VISIBLE &&
            (activeChromeBounds != null || activeSuggestionsBounds != null)

    private fun syncLiveSamplingLoop() {
        val want = shouldRunLiveSampling()
        if (want && !liveLoopActive) {
            liveLoopActive = true
            choreographer.postFrameCallback(liveFrameCallback)
        } else if (!want && liveLoopActive) {
            liveLoopActive = false
            choreographer.removeFrameCallback(liveFrameCallback)
        }
    }

    private val geckoView = GeckoView(context).apply {
        val allowAutofill = !profile.isIncognito
        setAutofillEnabled(allowAutofill)
        importantForAutofill = if (allowAutofill) {
            android.view.View.IMPORTANT_FOR_AUTOFILL_YES
        } else {
            android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                if (destroyed) return
                syncLiveSamplingLoop()
                sampleBackdrop(force = true)
            }

            override fun onViewDetachedFromWindow(v: android.view.View) {
                liveLoopActive = false
                choreographer.removeFrameCallback(liveFrameCallback)
            }
        })
        addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            if (destroyed || right <= left || bottom <= top) return@addOnLayoutChangeListener
            if (!liveLoopActive && shouldRunLiveSampling()) {
                syncLiveSamplingLoop()
                sampleBackdrop(force = true)
            }
        }
    }
    private val session: GeckoSession

    private var container: WebContainer? = null
    private var active = true
    private var userTouchActive = false

    private var currentCanGoBack = false
    private var currentCanGoForward = false
    private var navigationDepth = 0
    private var currentUrlString: String? = initialUrl?.takeIf { it.isNotBlank() && it != ABOUT_BLANK }
    private var currentTitleString: String? = null
    private var currentScrollYPos = 0
    private var lastSessionState: GeckoSession.SessionState? = null

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val topBarSampler = TopBarSampler { color, isLight ->
        listener.onTopBarColorSampled(color, isLight)
    }
    private val chromeBackdropSampler = ChromeBackdropSampler(
        isLiquidGlass = ::isLiquidGlass,
    ) { sample ->
        listener.onBackdropBlurSampled(sample)
    }
    private val suggestionsBackdropSampler = RegionBackdropSampler(
        isLiquidGlass = ::isLiquidGlass,
    ) { sample ->
        listener.onSuggestionsBackdropSampled(sample)
    }
    private var activeSuggestionsBounds: RectF? = null
    private var activeChromeBounds: RectF? = null
    private var activeChromeBarBounds: RectF? = null

    private val contextId: String? = if (profile.isIncognito) {
        "private_${java.util.UUID.randomUUID()}"
    } else {
        profile.profileName
    }

    override var desktopUserAgentEnabled: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            session.settings.userAgentMode = if (value) {
                GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
            } else {
                GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            }
            if (active && session.isOpen && !currentUrlString.isNullOrBlank()) session.reload()
        }

    init {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(profile.isIncognito)
            .apply {
                if (contextId != null) contextId(contextId)
            }
            .useTrackingProtection(true)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .build()

        session = GeckoSession(settings)
        installDelegates()
        session.open(runtime)
        installExtensionActionDelegates()
    }

    private val browserExtensionActions = mutableMapOf<String, WebExtension.Action>()
    private val pageExtensionActions = mutableMapOf<String, WebExtension.Action>()

    private fun createActionDelegate(ext: WebExtension): WebExtension.ActionDelegate {
        return object : WebExtension.ActionDelegate {
            override fun onBrowserAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action,
            ) {
                if (destroyed || !this@GeckoViewEngine.session.isOpen) return
                android.util.Log.i("ClearBrowser", "onBrowserAction: ext=${extension.id}, action=$action")
                browserExtensionActions[extension.id] = action
            }

            override fun onPageAction(
                extension: WebExtension,
                session: GeckoSession?,
                action: WebExtension.Action,
            ) {
                if (destroyed || !this@GeckoViewEngine.session.isOpen) return
                android.util.Log.i("ClearBrowser", "onPageAction: ext=${extension.id}, action=$action")
                pageExtensionActions[extension.id] = action
            }

            override fun onOpenPopup(
                extension: WebExtension,
                action: WebExtension.Action,
            ): GeckoResult<GeckoSession>? {
                if (destroyed || !active || container == null || !this@GeckoViewEngine.session.isOpen) return null
                android.util.Log.i("ClearBrowser", "onOpenPopup: ext=${extension.id}")
                return createAndNotifyPopupSession(extension)
            }

            override fun onTogglePopup(
                extension: WebExtension,
                action: WebExtension.Action,
            ): GeckoResult<GeckoSession>? {
                android.util.Log.i("ClearBrowser", "onTogglePopup: ext=${extension.id}")
                return onOpenPopup(extension, action)
            }
        }
    }

    override fun openExtensionPopupSession(extension: WebExtension): GeckoResult<GeckoSession>? {
        if (destroyed || !session.isOpen) return null
        return createAndNotifyPopupSession(extension)
    }

    private fun createAndNotifyPopupSession(extension: WebExtension): GeckoResult<GeckoSession> {
        val popupSettings = GeckoSessionSettings.Builder()
            .usePrivateMode(session.settings.usePrivateMode)
            .contextId(session.settings.contextId)
            .build()
        val popupSession = GeckoSession(popupSettings)
        popupSession.open(runtime)
        mainHandler.post {
            if (destroyed || !session.isOpen) {
                runCatching { popupSession.close() }
                return@post
            }
            listener.onExtensionPopupRequested(
                extension.id,
                extension.metaData.name.orEmpty().ifBlank { "Extension" },
                popupSession,
            )
        }
        return GeckoResult.fromValue(popupSession)
    }

    private fun installExtensionActionDelegates() {
        // Use session-scoped delegates ONLY; setting ext.setActionDelegate globally
        // overwrites other tabs' delegates and leaks destroyed Activity/Engine references.
        ClearGeckoRuntime.getRegisteredExtensions().forEach { ext ->
            val delegate = createActionDelegate(ext)
            session.webExtensionController.setActionDelegate(ext, delegate)
        }
        ClearGeckoRuntime.listExtensions(runtime).accept(
            { extensions ->
                if (!session.isOpen) return@accept
                extensions?.forEach { ext ->
                    val delegate = createActionDelegate(ext)
                    session.webExtensionController.setActionDelegate(ext, delegate)
                }
            },
            { err -> android.util.Log.w("GeckoViewEngine", "Failed to list extensions for delegates", err) },
        )
    }

    private fun installDelegates() {
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                session: GeckoSession,
                url: String?,
                perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
                hasUserGesture: Boolean,
            ) {
                val loc = url.orEmpty()
                currentUrlString = url
                syncLiveSamplingLoop()
                listener.onUrlChanged(loc)
                if (loc.isNotBlank()) {
                    listener.onPageCommitted(loc)
                }
            }

            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                currentCanGoBack = canGoBack
                navigationDepth = if (canGoBack) navigationDepth.coerceAtLeast(1) else 0
                mainHandler.post {
                    listener.onNavigationStateChanged(canGoBack, currentCanGoForward)
                }
            }

            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
                currentCanGoForward = canGoForward
                mainHandler.post {
                    listener.onNavigationStateChanged(currentCanGoBack, canGoForward)
                }
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                // Only open http/https targets from window.open; never launch arbitrary external intents.
                val scheme = uri.trim().substringBefore(':', "").lowercase()
                if (scheme == "http" || scheme == "https" || scheme == "about" || scheme == "blob") {
                    listener.onNewWindowRequested(uri)
                }
                return null
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest,
            ): GeckoResult<AllowOrDeny> {
                val scheme = request.uri.trim().substringBefore(':', "").lowercase()
                val isInternal = scheme in INTERNAL_LOAD_SCHEMES
                if (!isInternal) {
                    val canLaunchExternal = !request.isRedirect || request.hasUserGesture
                    if (canLaunchExternal) {
                        handleUrl(request.uri)
                    }
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        }

        session.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onHistoryStateChange(
                session: GeckoSession,
                historyList: GeckoSession.HistoryDelegate.HistoryList,
            ) {
                val canBack = historyList.currentIndex > 0
                val canForward = historyList.currentIndex < historyList.size - 1
                currentCanGoBack = canBack
                currentCanGoForward = canForward
                navigationDepth = historyList.currentIndex
                mainHandler.post {
                    listener.onNavigationStateChanged(canBack, canForward)
                }
            }
        }

        session.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(session: GeckoSession, url: String) {
                currentUrlString = url
                currentScrollYPos = 0
                topBarSampler.reset()
                chromeBackdropSampler.reset()
                suggestionsBackdropSampler.reset()
                listener.onBackdropBlurSampled(null)
                listener.onSuggestionsBackdropSampled(null)
                syncLiveSamplingLoop()
                listener.onUrlChanged(url)
                listener.onLoadStateChanged(LoadState.LOADING)
            }

            override fun onPageStop(session: GeckoSession, success: Boolean) {
                listener.onLoadStateChanged(LoadState.COMPLETE)
                samplerHandler.postDelayed({
                    if (destroyed) return@postDelayed
                    topBarSampler.sample(geckoView, currentUrlString, force = true)
                    sampleBackdrop()
                    suggestionsBackdropSampler.prewarm()
                    syncLiveSamplingLoop()
                }, 200)
            }

            override fun onProgressChange(session: GeckoSession, progress: Int) {
                listener.onProgressChanged(progress)
            }

            override fun onSecurityChange(
                session: GeckoSession,
                securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
            ) {
                listener.onSecurityStateChanged(securityInfo.isSecure)
            }

            override fun onSessionStateChange(session: GeckoSession, state: GeckoSession.SessionState) {
                lastSessionState = state
            }
        }

        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                currentTitleString = title
                listener.onTitleChanged(title.orEmpty())
            }

            override fun onFirstComposite(session: GeckoSession) {
                listener.onLoadStateChanged(LoadState.COMMITTED)
                listener.onPageCommitted(currentUrlString.orEmpty())
                syncLiveSamplingLoop()
                sampleBackdrop(force = true)
                samplerHandler.postDelayed({
                    if (destroyed) return@postDelayed
                    sampleBackdrop(force = true)
                    syncLiveSamplingLoop()
                }, 100)
            }

            override fun onFirstContentfulPaint(session: GeckoSession) {
                topBarSampler.sample(geckoView, currentUrlString)
                sampleBackdrop()
                syncLiveSamplingLoop()
                samplerHandler.postDelayed({
                    if (destroyed) return@postDelayed
                    topBarSampler.sample(geckoView, currentUrlString)
                    sampleBackdrop()
                    syncLiveSamplingLoop()
                }, 250)
            }

            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
                isFullScreen = fullScreen
                syncLiveSamplingLoop()
                mainHandler.post {
                    if (!destroyed) listener.onFullScreenChanged(fullScreen)
                }
            }

            override fun onCrash(session: GeckoSession) {
                listener.onRenderProcessGone()
            }

            override fun onKill(session: GeckoSession) {
                listener.onRenderProcessGone()
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                val headerMap = response.headers.entries.associate { (k, v) -> k.lowercase() to v }
                val disposition = headerMap["content-disposition"]
                val contentType = headerMap["content-type"]
                val contentLength = headerMap["content-length"]?.toLongOrNull() ?: -1L
                runCatching { response.body?.close() }

                val started = host.startDownload(
                    DownloadRequest(
                        url = response.uri,
                        userAgent = null,
                        contentDisposition = disposition,
                        mimeType = contentType,
                        contentLength = contentLength,
                        suggestedFilename = DownloadFilenameResolver.resolve(
                            response.uri,
                            disposition,
                            contentType,
                        ),
                        isPrivate = profile.isIncognito,
                    ),
                )
                if (started) {
                    mainHandler.post {
                        listener.onExternalDownloadStarted(response.uri)
                    }
                }
            }

            override fun onContextMenu(
                session: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement,
            ) {
                val link = element.linkUri?.ifBlank { null }
                val src = element.srcUri?.ifBlank { null }
                val title = element.title?.ifBlank { null }
                    ?: element.linkText?.ifBlank { null }
                    ?: element.altText?.ifBlank { null }

                if (link != null || src != null) {
                    mainHandler.post {
                        listener.onContextMenu(
                            ContextMenuInfo(
                                linkUrl = link,
                                srcUrl = src,
                                title = title,
                                isImage = element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE,
                                isVideo = element.type == GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO,
                            ),
                        )
                    }
                }
            }
        }

        session.compositorScrollDelegate = object : GeckoSession.CompositorScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, update: GeckoSession.ScrollPositionUpdate) {
                pendingScrollUpdate = update
                if (!scrollDispatchScheduled.compareAndSet(false, true)) return
                mainHandler.post {
                    scrollDispatchScheduled.set(false)
                    if (destroyed) return@post
                    val latest = pendingScrollUpdate ?: return@post
                    pendingScrollUpdate = null
                    val scrollY = (latest.scrollY * latest.zoom).toInt().coerceAtLeast(0)
                    currentScrollYPos = scrollY
                    val canUp = scrollY > 0
                    val canDown = geckoView.canScrollVertically(1)
                    val isUser = latest.source == GeckoSession.ScrollPositionUpdate.SOURCE_USER_INTERACTION || userTouchActive
                    listener.onScrollChanged(
                        scrollY = scrollY,
                        canScrollUp = canUp,
                        canScrollDown = canDown,
                        userTouchActive = isUser,
                    )
                    if (!liveLoopActive) {
                        sampleBackdrop()
                    }
                }
            }
        }

        session.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback,
            ) {
                val list = permissions?.toList()?.takeIf { it.isNotEmpty() } ?: return callback.reject()
                host.requestPermissions(list) { results ->
                    val allGranted = list.all { results[it] == true }
                    if (allGranted) callback.grant() else callback.reject()
                }
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int> {
                val hostName = perm.uri.let { runCatching { Uri.parse(it).host }.getOrNull()?.takeIf { h -> h.isNotBlank() } } ?: perm.uri
                val permCategoryKey = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> "location"
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "notifications"
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "storage"
                    GeckoSession.PermissionDelegate.PERMISSION_XR -> "xr"
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> "autoplay"
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> "protected_media"
                    GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS -> "storage_access"
                    GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> "local_devices"
                    GeckoSession.PermissionDelegate.PERMISSION_TRACKING -> "tracking"
                    else -> "features"
                }
                val permTypeStr = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> context.getString(R.string.permission_location)
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> context.getString(R.string.permission_notifications)
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> context.getString(R.string.permission_storage)
                    GeckoSession.PermissionDelegate.PERMISSION_XR -> context.getString(R.string.permission_xr)
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> context.getString(R.string.permission_autoplay)
                    GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> context.getString(R.string.permission_protected_media)
                    GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS -> context.getString(R.string.permission_storage_access)
                    GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS,
                    GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> context.getString(R.string.permission_local_devices)
                    GeckoSession.PermissionDelegate.PERMISSION_TRACKING -> "Tracking"
                    else -> context.getString(R.string.permission_features)
                }

                val settings = settingsStore.state.value

                // Never silently auto-accept permissions in incognito mode, and
                // never treat "features" as a wildcard bypass for other categories.
                val autoAccept = !profile.isIncognito && (
                    settings.autoAcceptAllPermissions ||
                        settings.autoAcceptPermissions.contains(permCategoryKey)
                    )
                val alreadyGranted = !profile.isIncognito && (
                    sitePermissionStore.hasPermission(perm.uri, permCategoryKey) ||
                        sitePermissionStore.hasPermission(perm.uri, permTypeStr)
                    )

                if (autoAccept || alreadyGranted) {
                    if (!profile.isIncognito && autoAccept && !alreadyGranted) {
                        sitePermissionStore.recordPermission(perm.uri, permCategoryKey)
                    }
                    return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                }

                val result = GeckoResult<Int>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                mainHandler.post {
                    if (destroyed || !session.isOpen) {
                        if (settled.compareAndSet(false, true)) {
                            result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                        }
                        return@post
                    }
                    listener.onJsDialog(
                        JsDialog(
                            title = context.getString(R.string.permission_request_title),
                            message = context.getString(R.string.permission_prompt, hostName, permTypeStr),
                            confirmText = context.getString(R.string.permission_allow),
                            dismissText = context.getString(R.string.permission_deny),
                            hasInput = false,
                            withCancel = true,
                            onAccept = {
                                if (!settled.compareAndSet(false, true)) return@JsDialog
                                if (!profile.isIncognito) {
                                    sitePermissionStore.recordPermission(perm.uri, permCategoryKey)
                                }
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                            },
                            onDismiss = {
                                if (!settled.compareAndSet(false, true)) return@JsDialog
                                result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                            },
                        ),
                    )
                }
                return result
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                val hostName = runCatching { Uri.parse(uri).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri
                val hasVideo = !video.isNullOrEmpty()
                val hasAudio = !audio.isNullOrEmpty()
                val deviceKey = when {
                    hasVideo && hasAudio -> "camera_microphone"
                    hasVideo -> "camera"
                    hasAudio -> "microphone"
                    else -> "media"
                }
                val deviceStr = when {
                    hasVideo && hasAudio -> context.getString(R.string.permission_camera_microphone)
                    hasVideo -> context.getString(R.string.permission_camera)
                    hasAudio -> context.getString(R.string.permission_microphone)
                    else -> "Camera / Microphone"
                }

                val settings = settingsStore.state.value

                // Never auto-accept camera/microphone in incognito mode.
                val autoAccept = !profile.isIncognito && (
                    settings.autoAcceptAllPermissions || settings.autoAcceptPermissions.contains("media")
                    )
                val alreadyGranted = !profile.isIncognito && (
                    sitePermissionStore.hasPermission(uri, deviceKey) ||
                        sitePermissionStore.hasPermission(uri, deviceStr)
                    )

                if (autoAccept || alreadyGranted) {
                    if (!profile.isIncognito && autoAccept && !alreadyGranted) {
                        sitePermissionStore.recordPermission(uri, deviceKey)
                    }
                    mainHandler.post {
                        if (destroyed || !session.isOpen) {
                            callback.reject()
                            return@post
                        }
                        callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                    }
                    return
                }

                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                mainHandler.post {
                    if (destroyed || !session.isOpen) {
                        if (settled.compareAndSet(false, true)) callback.reject()
                        return@post
                    }
                    listener.onJsDialog(
                        JsDialog(
                            title = context.getString(R.string.permission_request_title),
                            message = context.getString(R.string.permission_media_prompt, hostName, deviceStr),
                            confirmText = context.getString(R.string.permission_allow),
                            dismissText = context.getString(R.string.permission_deny),
                            hasInput = false,
                            withCancel = true,
                            onAccept = {
                                if (!settled.compareAndSet(false, true)) return@JsDialog
                                if (!profile.isIncognito) {
                                    sitePermissionStore.recordPermission(uri, deviceKey)
                                }
                                callback.grant(video?.firstOrNull(), audio?.firstOrNull())
                            },
                            onDismiss = {
                                if (!settled.compareAndSet(false, true)) return@JsDialog
                                callback.reject()
                            },
                        ),
                    )
                }
            }
        }

        session.promptDelegate = object : GeckoSession.PromptDelegate {
            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                listener.onJsDialog(
                    JsDialog(
                        message = prompt.message.orEmpty(),
                        defaultValue = null,
                        hasInput = false,
                        withCancel = false,
                        onAccept = { if (settled.compareAndSet(false, true)) result.complete(prompt.dismiss()) },
                        onDismiss = { if (settled.compareAndSet(false, true)) result.complete(prompt.dismiss()) },
                    ),
                )
                return result
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                listener.onJsDialog(
                    JsDialog(
                        message = prompt.message.orEmpty(),
                        defaultValue = null,
                        hasInput = false,
                        withCancel = true,
                        onAccept = {
                            if (settled.compareAndSet(false, true)) {
                                result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))
                            }
                        },
                        onDismiss = { if (settled.compareAndSet(false, true)) result.complete(prompt.dismiss()) },
                    ),
                )
                return result
            }

            override fun onTextPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                listener.onJsDialog(
                    JsDialog(
                        message = prompt.message.orEmpty(),
                        defaultValue = prompt.defaultValue,
                        hasInput = true,
                        withCancel = true,
                        onAccept = { input ->
                            if (settled.compareAndSet(false, true)) result.complete(prompt.confirm(input.orEmpty()))
                        },
                        onDismiss = { if (settled.compareAndSet(false, true)) result.complete(prompt.dismiss()) },
                    ),
                )
                return result
            }

            override fun onFilePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.FilePrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                val multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
                val isCapture = prompt.capture != GeckoSession.PromptDelegate.FilePrompt.Capture.NONE
                val request = FileRequest(
                    acceptMimeTypes = prompt.mimeTypes?.toList() ?: emptyList(),
                    allowsMultiple = multiple,
                    isCapture = isCapture,
                )
                val handled = host.requestFile(request) { uris ->
                    if (!settled.compareAndSet(false, true)) return@requestFile
                    val response = runCatching {
                        when {
                            uris.isNullOrEmpty() -> prompt.dismiss()
                            multiple -> prompt.confirm(context, uris.toTypedArray())
                            else -> prompt.confirm(context, uris.first())
                        }
                    }.getOrElse { prompt.dismiss() }
                    result.complete(response)
                }
                if (!handled && settled.compareAndSet(false, true)) {
                    result.complete(prompt.dismiss())
                }
                return result
            }
        }
    }

    private fun handleUrl(url: String): Boolean {
        val action = ExternalUrlHandler.handle(
            url = url,
            canResolve = { intent ->
                context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
            },
        )
        return when (action) {
            is ExternalUrlAction.PassToBrowser -> false
            is ExternalUrlAction.LaunchIntent -> {
                runCatching { context.startActivity(action.intent) }
                true
            }
            is ExternalUrlAction.LoadFallback -> {
                mainHandler.post {
                    loadUrl(action.fallbackUrl)
                }
                true
            }
            is ExternalUrlAction.HandledNone -> true
        }
    }

    // ------------------------------------------------------------------ Engine

    override fun reserveChromeBounds(bounds: RectF?) {
        container?.reserve(bounds)
        val prev = activeChromeBounds
        if (bounds == null) {
            activeChromeBounds = null
            activeChromeBarBounds = null
        } else {
            if (prev != null) {
                prev.set(bounds)
            } else {
                activeChromeBounds = RectF(bounds)
            }
            // Keep the bar backdrop sampler strictly anchored to the bottom bar strip (<= 56dp)
            // so opening/closing tall overlay menus never squash 200-520dp into the 48px bar bitmap.
            val maxBarH = 56f * geckoView.resources.displayMetrics.density
            val barTop = if (bounds.height() > maxBarH * 1.1f) {
                (bounds.bottom - maxBarH).coerceAtLeast(bounds.top)
            } else {
                bounds.top
            }
            val prevBar = activeChromeBarBounds
            if (prevBar != null) {
                prevBar.set(bounds.left, barTop, bounds.right, bounds.bottom)
            } else {
                activeChromeBarBounds = RectF(bounds.left, barTop, bounds.right, bounds.bottom)
            }
        }
        syncLiveSamplingLoop()
        if (isMaterialChrome()) return
        val barBounds = activeChromeBarBounds
        if (barBounds != null && !destroyed && active && hostResumed && container != null && !isFullScreen && !isOnBlankDocument() && !liveLoopActive && activeSuggestionsBounds == null) {
            chromeBackdropSampler.sample(geckoView, force = false, barBoundsInWindow = barBounds)
        }
    }

    override fun attach(parent: ViewGroup) {
        (parent as? WebContainer)?.let { host ->
            container = host
            host.onUserTouchChanged = { touching ->
                userTouchActive = touching
            }
        }
        if (geckoView.parent === parent) {
            syncLiveSamplingLoop()
            if (!liveLoopActive) sampleBackdrop(force = true)
            return
        }
        (geckoView.parent as? ViewGroup)?.removeView(geckoView)
        parent.addView(
            geckoView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        val allowAutofill = !profile.isIncognito
        geckoView.setAutofillEnabled(allowAutofill)
        geckoView.importantForAutofill = if (allowAutofill) {
            android.view.View.IMPORTANT_FOR_AUTOFILL_YES
        } else {
            android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        if (session.isOpen) {
            geckoView.setSession(session)
            if (active) {
                ClearGeckoRuntime.setActivePopupHost(this)
                runtime.webExtensionController.setTabActive(session, true)
            }
        }
        syncLiveSamplingLoop()
        geckoView.post {
            if (destroyed) return@post
            syncLiveSamplingLoop()
            sampleBackdrop(force = true)
        }
        samplerHandler.postDelayed({
            if (destroyed) return@postDelayed
            topBarSampler.sample(geckoView, currentUrlString)
            sampleBackdrop(force = true)
            syncLiveSamplingLoop()
        }, 200)
    }

    override fun detach() {
        // Cancel only delayed sampling runnables — never wipe in-flight permission/popup/dialog posts.
        samplerHandler.removeCallbacksAndMessages(null)
        liveLoopActive = false
        choreographer.removeFrameCallback(liveFrameCallback)
        activeSuggestionsBounds = null
        chromeBackdropSampler.reset()
        suggestionsBackdropSampler.reset()
        ClearGeckoRuntime.clearActivePopupHost(this)
        if (session.isOpen) {
            runtime.webExtensionController.setTabActive(session, false)
        }
        (geckoView.parent as? ViewGroup)?.removeView(geckoView)
        geckoView.releaseSession()
        container?.onUserTouchChanged = null
        container = null
        userTouchActive = false
    }

    override fun loadUrl(url: String) {
        if (!session.isOpen) return
        if (handleUrl(url)) return
        session.loadUri(url)
    }

    override fun loadData(html: String, baseUrl: String?) {
        if (!session.isOpen) return
        val loader = GeckoSession.Loader().data(html.toByteArray(Charsets.UTF_8), "text/html")
        session.load(loader)
    }

    override fun reload() {
        if (session.isOpen) session.reload()
    }

    /**
     * Reload, ignoring the cache.
     *
     * `LOAD_FLAGS_BYPASS_CACHE` is what makes it a *hard* reload: the document
     * and everything it pulls in are fetched again instead of being served
     * out of the disk cache.
     *
     * When the cache is emptied as well, the reload waits for the eviction to
     * finish. Reloading while the cache is still being cleared gets the very
     * copy the user asked to throw away, which is the one outcome that would
     * make this look broken.
     */
    override fun hardReload(clearCache: Boolean) {
        // The session can be gone by the time the cache has finished clearing.
        val reload = {
            if (session.isOpen) {
                session.reload(GeckoSession.LOAD_FLAGS_BYPASS_CACHE)
            }
        }
        if (!clearCache) {
            reload()
            return
        }
        runtime.storageController
            .clearData(StorageController.ClearFlags.ALL_CACHES)
            .then(
                { _ ->
                    reload()
                    GeckoResult.fromValue(null)
                },
                { _ ->
                    reload()
                    GeckoResult.fromValue(null)
                },
            )
    }

    override fun stop() {
        if (session.isOpen) session.stop()
    }

    override fun canGoBack(): Boolean = currentCanGoBack

    override fun canGoForward(): Boolean = currentCanGoForward

    override fun goBack() {
        if (session.isOpen && currentCanGoBack) {
            session.goBack()
        }
    }

    override fun goForward() {
        if (session.isOpen && currentCanGoForward) {
            session.goForward()
        }
    }

    override fun scrollTo(y: Int) {
        if (!session.isOpen) return
        if (y <= 0) {
            session.panZoomController.scrollToTop()
        } else {
            session.panZoomController.scrollTo(
                ScreenLength.zero(),
                ScreenLength.fromPixels(y.toDouble()),
            )
        }
    }

    override fun currentScrollY(): Int = currentScrollYPos

    override fun saveState(): Bundle? {
        val state = lastSessionState ?: return null
        val bundle = Bundle()
        bundle.putParcelable(KEY_SESSION_STATE, state)
        return bundle
    }

    override fun restoreState(state: Bundle): Boolean {
        if (!session.isOpen) return false
        val sessionState = runCatching {
            androidx.core.os.BundleCompat.getParcelable(
                state,
                KEY_SESSION_STATE,
                GeckoSession.SessionState::class.java,
            )
        }.getOrNull() ?: return false
        navigationDepth = 0
        currentTitleString = null
        currentScrollYPos = 0
        topBarSampler.reset()
        chromeBackdropSampler.reset()
        session.restoreState(sessionState)
        lastSessionState = sessionState
        return true
    }

    override fun currentUrl(): String? = currentUrlString

    override fun currentTitle(): String? = currentTitleString

    override fun flushCookies() {
        // Handled automatically by Gecko engine runtime
    }

    override fun clearBrowsingData(clearCookies: Boolean, clearCache: Boolean) {
        var flags = 0L
        if (clearCookies) {
            flags = flags or
                StorageController.ClearFlags.COOKIES or
                StorageController.ClearFlags.DOM_STORAGES or
                StorageController.ClearFlags.AUTH_SESSIONS
        }
        if (clearCache) {
            flags = flags or StorageController.ClearFlags.ALL_CACHES
        }
        if (flags != 0L) {
            runtime.storageController.clearData(flags)
        }
    }

    override fun clearProfileData() {
        val ctxId = contextId
        if (ctxId != null) {
            runtime.storageController.clearDataForSessionContext(ctxId)
        } else {
            runtime.storageController.clearData(StorageController.ClearFlags.ALL)
        }
    }

    override fun setActive(active: Boolean) {
        if (destroyed) return
        if (this.active == active) return
        this.active = active
        if (active) {
            if (container != null) {
                ClearGeckoRuntime.setActivePopupHost(this)
            }
        } else {
            ClearGeckoRuntime.clearActivePopupHost(this)
        }
        if (session.isOpen) {
            session.setActive(active)
            runtime.webExtensionController.setTabActive(session, active && container != null)
        }
        syncLiveSamplingLoop()
    }

    override fun destroy() {
        destroyed = true
        findGeneration++
        active = false
        ClearGeckoRuntime.clearActivePopupHost(this)
        liveLoopActive = false
        choreographer.removeFrameCallback(liveFrameCallback)
        samplerHandler.removeCallbacksAndMessages(null)
        topBarSampler.reset()
        chromeBackdropSampler.destroy()
        suggestionsBackdropSampler.destroy()
        browserExtensionActions.clear()
        pageExtensionActions.clear()
        container?.onUserTouchChanged = null
        container = null
        (geckoView.parent as? ViewGroup)?.removeView(geckoView)
        geckoView.releaseSession()
        if (session.isOpen) {
            session.close()
        }
    }

    override fun setPageBackgroundColor(color: Int) {
        geckoView.coverUntilFirstPaint(color)
        geckoView.setBackgroundColor(color)
    }

    override fun exitFullScreen() {
        if (session.isOpen) session.exitFullScreen()
    }

    override fun findInPage(query: String, forward: Boolean) {
        if (!session.isOpen) return
        if (query.isBlank()) {
            clearFindInPage()
            return
        }
        val reqGen = ++findGeneration
        session.finder.displayFlags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL
        val flags = if (forward) GeckoSession.FINDER_FIND_FORWARD else GeckoSession.FINDER_FIND_BACKWARDS
        session.finder.find(query, flags).then(
            { result ->
                if (!destroyed && reqGen == findGeneration && result != null) {
                    mainHandler.post {
                        if (!destroyed && reqGen == findGeneration) {
                            listener.onFindResult(
                                activeMatch = if (result.found) result.current else 0,
                                totalMatches = if (result.found) result.total else 0,
                            )
                        }
                    }
                }
                GeckoResult.fromValue(null)
            },
            { _ ->
                if (!destroyed && reqGen == findGeneration) {
                    mainHandler.post {
                        if (!destroyed && reqGen == findGeneration) {
                            listener.onFindResult(activeMatch = 0, totalMatches = 0)
                        }
                    }
                }
                GeckoResult.fromValue(null)
            },
        )
    }

    override fun clearFindInPage() {
        val reqGen = ++findGeneration
        if (session.isOpen) session.finder.clear()
        mainHandler.post {
            if (!destroyed && reqGen == findGeneration) {
                listener.onFindResult(activeMatch = 0, totalMatches = 0)
            }
        }
    }

    override fun triggerExtensionAction(extensionId: String) {
        if (destroyed || !active || container == null || !session.isOpen) return
        ClearGeckoRuntime.setActivePopupHost(this)
        runtime.webExtensionController.setTabActive(session, true)
        val action = browserExtensionActions[extensionId]
            ?: pageExtensionActions[extensionId]
            ?: ClearGeckoRuntime.getGlobalAction(extensionId)
        if (action != null) {
            action.click()
        } else {
            val ext = ClearGeckoRuntime.getExtension(extensionId) ?: return
            val delegate = createActionDelegate(ext)
            session.webExtensionController.setActionDelegate(ext, delegate)
            @Suppress("UNNECESSARY_SAFE_CALL")
            val baseUrl = ext.metaData.baseUrl?.takeIf { it.isNotBlank() } ?: return
            val popupUrl = if (extensionId == ClearGeckoRuntime.UBLOCK_ID) {
                if (baseUrl.endsWith("/")) "${baseUrl}popup-fenix.html" else "$baseUrl/popup-fenix.html"
            } else {
                if (baseUrl.endsWith("/")) "${baseUrl}popup.html" else "$baseUrl/popup.html"
            }
            val popupSettings = GeckoSessionSettings.Builder()
                .usePrivateMode(session.settings.usePrivateMode)
                .contextId(session.settings.contextId)
                .build()
            val popupSession = GeckoSession(popupSettings)
            popupSession.open(runtime)
            popupSession.loadUri(popupUrl)
            mainHandler.post {
                if (destroyed || !session.isOpen) {
                    runCatching { popupSession.close() }
                    return@post
                }
                listener.onExtensionPopupRequested(
                    extensionId,
                    ext.metaData.name.orEmpty().ifBlank { "Extension" },
                    popupSession,
                )
            }
        }
    }

    override fun setHostResumed(resumed: Boolean) {
        hostResumed = resumed
        syncLiveSamplingLoop()
    }

    override fun syncBackdropSampling() {
        syncLiveSamplingLoop()
    }

    override fun sampleChromeBackdrop() {
        sampleBackdrop(force = true)
        syncLiveSamplingLoop()
    }

    override fun sampleSuggestionsBackdrop(boundsInWindow: RectF?) {
        val current = activeSuggestionsBounds
        if (boundsInWindow == null) {
            activeSuggestionsBounds = null
            suggestionsBackdropSampler.reset()
            listener.onSuggestionsBackdropSampled(null)
            syncLiveSamplingLoop()
            return
        }
        if (current != null) {
            current.set(boundsInWindow)
        } else {
            activeSuggestionsBounds = RectF(boundsInWindow)
        }
        syncLiveSamplingLoop()
        if (destroyed || !active || !hostResumed || container == null || isFullScreen || isMaterialChrome() || isOnBlankDocument()) return
        suggestionsBackdropSampler.sample(geckoView, boundsInWindow, force = false)
    }

    private fun sampleBackdrop(force: Boolean = false) {
        if (destroyed ||
            !active ||
            !hostResumed ||
            container == null ||
            isFullScreen ||
            isMaterialChrome() ||
            isOnBlankDocument() ||
            (activeChromeBounds == null && activeSuggestionsBounds == null)
        ) {
            return
        }
        val regionBounds = activeSuggestionsBounds
        if (regionBounds != null) {
            // Skip redundant bar PixelCopy while a region overlay covers the bar.
            suggestionsBackdropSampler.sample(geckoView, regionBounds, force)
        } else {
            chromeBackdropSampler.sample(geckoView, force, barBoundsInWindow = activeChromeBarBounds ?: activeChromeBounds)
        }
    }

    /**
     * Whether the engine is sitting on its own empty document.
     *
     * A URL that is not known yet counts: the engine opens with nothing
     * loaded, and there is no page to blur until it says otherwise.
     */
    private fun isOnBlankDocument(): Boolean =
        currentUrlString == null || currentUrlString == ABOUT_BLANK

    companion object {
        private const val KEY_SESSION_STATE = "dev.clearbrowser.gecko.session_state"
        private val INTERNAL_LOAD_SCHEMES = setOf(
            "http", "https", "about", "data", "file", "javascript", "resource", "blob", "moz-extension",
        )
    }
}
