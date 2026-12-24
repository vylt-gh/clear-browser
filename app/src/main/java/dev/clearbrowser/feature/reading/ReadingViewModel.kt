@file:SuppressLint("StaticFieldLeak")

package dev.clearbrowser.feature.reading

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import dev.clearbrowser.core.data.BookmarkStore
import dev.clearbrowser.core.data.BrowserSettings
import dev.clearbrowser.core.data.FaviconStore
import dev.clearbrowser.core.data.HistoryStore
import dev.clearbrowser.core.data.SavedTab
import dev.clearbrowser.core.data.SessionStore
import dev.clearbrowser.core.data.SettingsStore
import dev.clearbrowser.core.data.extractFaviconHost
import dev.clearbrowser.core.data.resolveAddress
import dev.clearbrowser.core.engine.BrowserProfile
import dev.clearbrowser.core.engine.ClearGeckoRuntime
import dev.clearbrowser.core.engine.Engine
import dev.clearbrowser.core.engine.EngineListener
import dev.clearbrowser.core.engine.GeckoViewEngine
import dev.clearbrowser.core.engine.LoadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.max

data class ReadingUiState(
    val url: String = "",
    val title: String = "",
    val loadState: LoadState = LoadState.IDLE,
    val secure: Boolean = true,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val chromeMode: ChromeMode = ChromeMode.SUMMONED,
    /** True if chrome was hidden manually via button/press, overriding hideHandle until restored. */
    val temporaryHandle: Boolean = false,
    val settings: BrowserSettings = BrowserSettings(),
    /** A JS alert/confirm/prompt awaiting an answer. Never left dangling. */
    val jsDialog: dev.clearbrowser.core.engine.JsDialog? = null,
    /** True while the active tab (or whole window) is private. */
    val incognito: Boolean = false,
    /** True while the window-wide private mode switch is enabled. */
    val windowIncognito: Boolean = false,
    /**
     * Whether the page is at (or within a few pixels of) the top.
     *
     * Exists to decide how much top inset the page gets. See the note in
     * [ReadingViewModel.onScrollChanged]: a `position: fixed` header is
     * unreachable while it sits under the status bar, but insetting the page
     * permanently costs the user the top of every page once they scroll. These
     * two facts cannot both be satisfied at once, so this picks between them
     * based on where the user is.
     */
    val scrollAtTop: Boolean = true,
    /** The open tabs, in the order they were opened. */
    val tabs: List<Tab> = emptyList(),
    /** Which tab the chrome and the page are showing. */
    val activeTabId: Long? = null,
    /** The most recently active non-start-page tab, for "Return to last tab" on StartPage. */
    val lastTabId: Long? = null,
    /** True while the tab switcher is up. */
    val tabsVisible: Boolean = false,
    /** Whether pages are asked for their desktop layout. */
    val desktopSite: Boolean = false,
    /** Whether the page on screen is bookmarked. */
    val isBookmarked: Boolean = false,
    /** Which half of the library the sheet is showing, while it is up. */
    val libraryTab: LibraryTab? = null,
    /** Live query suggestions, matching bookmarks, and history entries. */
    val searchSuggestions: List<dev.clearbrowser.core.data.SearchSuggestion> = emptyList(),
    /** Dominant or average top bar color of the webpage, null if not sampled or on start page. */
    val topBarColor: Int? = null,
    /** Whether the webpage top background is light, for status bar icon contrast. */
    val isTopBarLight: Boolean = true,
    /** Whether an HTML5 element or video is currently in fullscreen mode. */
    val isFullscreen: Boolean = false,
    /** Whether the Find in Page bar is visible. */
    val findInPageVisible: Boolean = false,
    /** The active search query for Find in Page. */
    val findQuery: String = "",
    /** Active match index (1-based, or 0 if none). */
    val findActiveMatch: Int = 0,
    /** Total number of matches found on the page. */
    val findTotalMatches: Int = 0,
    /** Whether the popup action menu from the three-dots button is open. */
    val menuPopupVisible: Boolean = false,
    /** Whether the reload button's long-press menu is open. */
    val reloadPopupVisible: Boolean = false,
    /** Whether the full settings bottom sheet is open. */
    val settingsVisible: Boolean = false,
    /** Whether the interactive drag-and-drop chrome customizer is open. */
    val chromeCustomizerVisible: Boolean = false,
    /** Whether the extensions management sheet is open. */
    val extensionsVisible: Boolean = false,
    /** Active context menu info for long-pressed link/image element. */
    val contextMenu: dev.clearbrowser.core.engine.ContextMenuInfo? = null,
    /** Active extension popup view session displayed in a sheet. */
    val extensionPopup: ExtensionPopupState? = null,
    /** Cached favicons for open tabs. */
    val favicons: Map<String, Bitmap> = emptyMap(),
    /** Whether the first-run onboarding screen is visible. */
    val onboardingVisible: Boolean = false,
    /** Count of bookmarks imported in the current session, or null if none imported yet. */
    val importedBookmarksCount: Int? = null,
) {
    /** What the address field shows when it is not focused. */
    val displayHost: String
        get() = if (isStartPage) "Search"
        else url.substringAfter("://").substringBefore('/').substringBefore('?')
            .removePrefix("www.").ifEmpty { "Search" }

    /**
     * True while there is no page, which is every fresh launch.
     *
     * The browser used to open `example.com` here. That was wrong in a way that
     * is easy to miss: `example.com` is a placeholder owned by IANA, its only
     * purpose is to be an example in documentation, and loading it made the app
     * look like it had a homepage that it did not have. A browser with nothing
     * remembered should show nothing, which is what this is.
     *
     * The URL it is filed under is [ABOUT_NEWTAB], not `about:blank`: the blank
     * document belongs to the engine, and the browser used to hand it out as
     * though it were a page of its own.
     */
    val isStartPage: Boolean
        get() = isStartPageUrl(url)

    /**
     * True only while a load is genuinely in flight.
     *
     * `COMMITTED` deliberately does not count. On any page that redirects,
     * `onPageCommitVisible` for the final document can arrive *after*
     * `onPageFinished` for the redirect target, so including it left the chrome
     * showing a stop button on a fully loaded page.
     */
    val isLoading: Boolean
        get() = loadState == LoadState.LOADING

    /**
     * Whether the star in the menu should offer to save the page on screen.
     *
     * False on the start page, where there is nothing to save, and in a private
     * window, where saving it to disk would break the window's one promise. The
     * menu reads this rather than asking the ViewModel, so it can show *why*
     * nothing is being offered instead of a disabled control.
     */
    val canBookmark: Boolean
        get() = !isStartPage && !incognito
}

/**
 * Owns the browsing session: the tabs, the engine behind the one on screen, and
 * the chrome's mode.
 *
 * ## Why there is exactly one attached engine at a time
 *
 * Tabs are real `WebView`s and each one keeps its document, history and scroll
 * position while it is not showing. But only the visible tab is *attached* to
 * the container: the rest are detached, paused, and left alone. Keeping every
 * WebView in the hierarchy instead would leave each hidden tab's compositor
 * running behind the one on screen, which is how a browser ends up using four
 * hundred megabytes to display a page about cats.
 *
 * The consequence to remember when reading this file: an engine may not exist
 * yet for a tab that exists. A tab is created from a saved session before
 * anything is loaded, so [`engines`] is filled lazily on first activation, and
 * every use of an engine for the *active* tab has to go through
 * [ensureActiveEngine].
 *
 * ## Where a session starts
 *
 * With one blank tab. An explicit intent wins over the restored page but not
 * over the restored tabs: a link tapped in another app opens in a new tab rather
 * than replacing someone's work.
 */
class ReadingViewModel(
    /**
     * The host Activity, held only while a host is attached. Nulled in
     * [onHostDestroyed], which the Activity calls from `onDestroy`.
     */
    private var hostActivity: Activity?,
    private val settingsStore: SettingsStore,
    private val sessionStore: SessionStore,
    /** The host seam, supplied at attach and released on destroy, as above. */
    private var host: dev.clearbrowser.core.engine.BrowserHost?,
    private val historyStore: HistoryStore? = null,
    private val bookmarkStore: BookmarkStore? = null,
    private val downloadsStore: dev.clearbrowser.core.data.DownloadsStore? = null,
    private val sitePermissionStore: dev.clearbrowser.core.data.SitePermissionStore? = null,
    private val suggestionsFetcher: dev.clearbrowser.core.data.SearchSuggestionsFetcher = dev.clearbrowser.core.data.DefaultSearchSuggestionsFetcher,
    private val faviconStore: FaviconStore? = null,
    private val quickDialStore: dev.clearbrowser.core.data.QuickDialStore? = null,
) : ViewModel() {

    private var suggestionsJob: kotlinx.coroutines.Job? = null

    private val scrollIntent = ScrollIntentDetector()

    /** Tabs, and the rules about which one is showing. Pure Kotlin, tested. */
    private val strip = TabStrip()

    /**
     * The engine for each tab that has one. A tab with no entry here has never
     * been shown, or was restored from a session and not visited yet.
     */
    private val engines = mutableMapOf<Long, Engine>()

    /** Engine-side state, keyed by tab id and dropped when the tab closes. */
    private val pendingScroll = mutableMapOf<Long, Int>()
    private val lastHeight = mutableMapOf<Long, Int>()
    private val restoredStates = mutableMapOf<Long, Bundle>()

    private var nextTabId = 1L

    /**
     * Release everything that references the Activity, and snapshot the session
     * so the replacement host can pick up where this one left off.
     *
     * ## Why this exists
     *
     * A ViewModel outlives its Activity across a configuration change. The
     * manifest declares the common ones so the browser does not reload on
     * rotation or a dark-mode flip, but a locale or colour-mode change still
     * recreates the Activity while the ViewModel lives on. Holding the Activity
     * across that boundary leaks it, and holding a WebView built from it is
     * worse still.
     *
     * Rather than fight the lifecycle, it is respected: drop the references,
     * persist the session, and let the new host re-attach. The session store
     * already exists for exactly this, so recovery costs nothing extra.
     *
     * `StaticFieldLeak` is suppressed on the class because lint cannot see that
     * both references are nullable and are nulled here, which the Activity calls
     * from `onDestroy`.
     *
     * @param finishing true when the Activity is going away for good, false when
     *   it is only being recreated (rotation, locale or colour-mode change).
     *   The distinction decides what happens to private mode, and getting it
     *   wrong is a privacy bug in one direction and a usability bug in the other.
     *
     * ## Why private mode survives a configuration change but not a finish
     *
     * On a configuration change the *same* private session continues in a new
     * Activity, so the replacement has to re-enter the private profile. Snapping
     * back to normal would silently move the user out of the private window they
     * are still using, and the pages they were reading would then be restored
     * into the normal profile.
     *
     * On a real finish there is no session left to continue. A private window
     * that reopened itself on the next launch would be worse than useless: it
     * would look private while nothing about it is being kept, and it would
     * restore URLs that the user is entitled to assume are gone.
     */
    private var faviconGeneration: Long = 0L

    fun onHostDestroyed(finishing: Boolean) {
        val wasIncognito = engineProfile.isIncognito
        // onStop() already ran the bounded persist; submit non-blocking here to avoid double main-thread stalls.
        runCatching { persistSession(await = false) }
        suggestionsJob?.cancel()
        if (finishing) {
            faviconGeneration++
            if (wasIncognito) {
                engines.values.forEach { runCatching { it.clearProfileData() } }
            } else {
                strip.tabs.filter { it.isPrivate }.forEach { privateTab ->
                    engines[privateTab.id]?.let { runCatching { it.clearProfileData() } }
                }
            }
        }
        // Always dismiss/close session-bound dialogs & popups when engines are destroyed.
        dismissPendingDialog()
        closeExtensionPopup()
        destroyAllEngines()
        engineAttached = false
        container = null
        hostActivity = null
        host = null
        if (finishing) {
            strip.clear()
            restoredCommittedUrls.clear()
            pendingUrl = null
            pendingUrlTabId = null
            backdropBlurFlow.value = null
            suggestionsBackdropFlow.value = null
            engineProfile = BrowserProfile.DEFAULT
            _state.value = _state.value.copy(
                url = ABOUT_NEWTAB,
                title = "",
                incognito = false,
                windowIncognito = false,
                tabs = emptyList(),
                activeTabId = null,
                lastTabId = null,
                favicons = emptyMap(),
                jsDialog = null,
                contextMenu = null,
                extensionPopup = null,
                searchSuggestions = emptyList(),
                findInPageVisible = false,
                tabsVisible = false,
                settingsVisible = false,
                chromeCustomizerVisible = false,
                extensionsVisible = false,
                libraryTab = null,
                menuPopupVisible = false,
                reloadPopupVisible = false,
                onboardingVisible = false,
                importedBookmarksCount = null,
                scrollAtTop = true,
                canGoBack = false,
                canGoForward = false,
                isBookmarked = false,
                loadState = LoadState.IDLE,
                secure = true,
                isFullscreen = false,
                topBarColor = null,
            )
        }
    }

    private fun dismissPendingDialog() {
        val current = _state.value.jsDialog ?: return
        _state.value = _state.value.copy(jsDialog = null)
        runCatching { current.onDismiss() }
    }

    private fun showJsDialog(dialog: dev.clearbrowser.core.engine.JsDialog) {
        val previous = _state.value.jsDialog
        _state.value = _state.value.copy(jsDialog = dialog)
        if (previous != null && previous !== dialog) {
            runCatching { previous.onDismiss() }
        }
    }

    private val _state = MutableStateFlow(ReadingUiState())
    val state: StateFlow<ReadingUiState> = _state.asStateFlow()

    /**
     * Blurred micro-buffer backdrop sampled from the page region directly behind the chrome.
     * Kept out of [ReadingUiState] to avoid triggering full-screen recompositions at 35fps
     * during active scroll.
     */
    private val backdropBlurFlow = MutableStateFlow<dev.clearbrowser.core.engine.BackdropSample?>(null)
    val backdropBlur: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> = backdropBlurFlow.asStateFlow()

    private val suggestionsBackdropFlow = MutableStateFlow<dev.clearbrowser.core.engine.BackdropSample?>(null)
    val suggestionsBackdrop: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> = suggestionsBackdropFlow.asStateFlow()

    /**
     * The system colour scheme, as the Activity reports it.
     *
     * Not the app's effective darkness: the app theme can force light or dark
     * whatever the system says, and [isDarkTheme] is what resolves the two.
     */
    private var systemDark: Boolean = false

    /**
     * The library, as the sheets read it.
     *
     * Kept in flows of their own rather than in [ReadingUiState] for the reason
     * load progress is: a long list recomposing the chrome on every entry would
     * turn a page load into a full-screen redraw. Only the sheet reads these.
     *
     * The store is nullable so a preview or test can build a ViewModel without a
     * file system; those get an empty, permanently quiet flow, held here so a
     * getter cannot hand back a different object on every read.
     */
    val history: StateFlow<List<dev.clearbrowser.core.data.HistoryEntry>>
        get() = historyStore?.entries ?: fallbackHistory

    private val fallbackHistory =
        MutableStateFlow<List<dev.clearbrowser.core.data.HistoryEntry>>(emptyList())

    val bookmarks: StateFlow<List<dev.clearbrowser.core.data.Bookmark>>
        get() = bookmarkStore?.entries ?: fallbackBookmarks

    private val fallbackBookmarks =
        MutableStateFlow<List<dev.clearbrowser.core.data.Bookmark>>(emptyList())

    val downloads: StateFlow<List<dev.clearbrowser.core.data.DownloadItem>>
        get() = downloadsStore?.downloads ?: fallbackDownloads

    private val fallbackDownloads =
        MutableStateFlow<List<dev.clearbrowser.core.data.DownloadItem>>(emptyList())

    val sitePermissions: StateFlow<List<dev.clearbrowser.core.data.SitePermission>>
        get() = sitePermissionStore?.permissions ?: fallbackSitePermissions

    private val fallbackSitePermissions =
        MutableStateFlow<List<dev.clearbrowser.core.data.SitePermission>>(emptyList())

    val installedExtensions: StateFlow<List<dev.clearbrowser.core.engine.ExtensionInfo>>
        get() = ClearGeckoRuntime.installedExtensions

    val quickDial: StateFlow<List<dev.clearbrowser.core.data.QuickDialItem>>
        get() = quickDialStore?.items ?: fallbackQuickDial

    private val fallbackQuickDial =
        MutableStateFlow<List<dev.clearbrowser.core.data.QuickDialItem>>(emptyList())

    private var registeredPromptDelegate: ClearGeckoRuntime.ExtensionPromptDelegate? = null

    init {
        viewModelScope.launch {
            settingsStore.state.collect { settings ->
                val prevSettings = _state.value.settings
                val themeChanged = prevSettings.chromeTheme != settings.chromeTheme
                val zoomChanged = prevSettings.textZoom != settings.textZoom
                _state.value = _state.value.copy(settings = settings)
                if (zoomChanged) {
                    applyTextZoom(settings.textZoom)
                }
                if (themeChanged) {
                    if (settings.chromeTheme == dev.clearbrowser.core.data.ChromeTheme.MATERIAL) {
                        backdropBlurFlow.value = null
                        suggestionsBackdropFlow.value = null
                        engineForActive()?.syncBackdropSampling()
                    } else {
                        engineForActive()?.sampleChromeBackdrop()
                    }
                }
            }
        }
        val promptDelegate = object : ClearGeckoRuntime.ExtensionPromptDelegate {
            private fun formatRequestedPermissions(
                heading: String,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): String {
                val all = buildList {
                    addAll(permissions)
                    addAll(origins)
                    addAll(data.map { "Data: $it" })
                }
                return if (all.isNotEmpty()) {
                    "\n\n$heading:\n• " + all.joinToString("\n• ")
                } else {
                    ""
                }
            }

            override fun onInstallPrompt(
                extension: org.mozilla.geckoview.WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.WebExtension.PermissionPromptResponse> {
                val result = org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.WebExtension.PermissionPromptResponse>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                val name = extension.metaData.name?.ifBlank { null } ?: extension.id
                val permSummary = formatRequestedPermissions("Permissions", permissions, origins, data)
                val dialog = dev.clearbrowser.core.engine.JsDialog(
                    title = "Install extension?",
                    message = "Add \"$name\" to Clear Browser?$permSummary",
                    confirmText = "Install",
                    dismissText = "Cancel",
                    withCancel = true,
                    onAccept = {
                        if (settled.compareAndSet(false, true)) {
                            result.complete(
                                org.mozilla.geckoview.WebExtension.PermissionPromptResponse(true, false, false),
                            )
                        }
                    },
                    onDismiss = {
                        if (settled.compareAndSet(false, true)) {
                            result.complete(
                                org.mozilla.geckoview.WebExtension.PermissionPromptResponse(false, false, false),
                            )
                        }
                    },
                )
                viewModelScope.launch { showJsDialog(dialog) }
                return result
            }

            override fun onUpdatePrompt(
                extension: org.mozilla.geckoview.WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny> {
                val result = org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                val name = extension.metaData.name?.ifBlank { null } ?: extension.id
                val permSummary = formatRequestedPermissions("New permissions", permissions, origins, data)
                val dialog = dev.clearbrowser.core.engine.JsDialog(
                    title = "Update extension permissions?",
                    message = "\"$name\" is requesting new permissions to update.$permSummary",
                    confirmText = "Allow",
                    dismissText = "Deny",
                    withCancel = true,
                    onAccept = { if (settled.compareAndSet(false, true)) result.complete(org.mozilla.geckoview.AllowOrDeny.ALLOW) },
                    onDismiss = { if (settled.compareAndSet(false, true)) result.complete(org.mozilla.geckoview.AllowOrDeny.DENY) },
                )
                viewModelScope.launch { showJsDialog(dialog) }
                return result
            }

            override fun onOptionalPrompt(
                extension: org.mozilla.geckoview.WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>,
                data: Array<out String>,
            ): org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny> {
                val result = org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.AllowOrDeny>()
                val settled = java.util.concurrent.atomic.AtomicBoolean(false)
                val name = extension.metaData.name?.ifBlank { null } ?: extension.id
                val permSummary = formatRequestedPermissions("Requested permissions", permissions, origins, data)
                val dialog = dev.clearbrowser.core.engine.JsDialog(
                    title = "Extension permission",
                    message = "\"$name\" is requesting additional permissions.$permSummary",
                    confirmText = "Allow",
                    dismissText = "Deny",
                    withCancel = true,
                    onAccept = { if (settled.compareAndSet(false, true)) result.complete(org.mozilla.geckoview.AllowOrDeny.ALLOW) },
                    onDismiss = { if (settled.compareAndSet(false, true)) result.complete(org.mozilla.geckoview.AllowOrDeny.DENY) },
                )
                viewModelScope.launch { showJsDialog(dialog) }
                return result
            }
        }
        registeredPromptDelegate = promptDelegate
        ClearGeckoRuntime.extensionPromptDelegate = promptDelegate
    }

    private fun applyTextZoom(zoom: Int) {
        val factor = (zoom.coerceIn(50, 300)) / 100f
        runCatching {
            ClearGeckoRuntime.setFontSizeFactor(factor)
        }
    }

    /**
     * A URL an incoming `ACTION_VIEW` intent asked for.
     *
     * Held separately from [attach] because the Activity has an intent before the
     * Compose tree exists, and the engine may not be attached yet either way.
     */
    private var pendingStartUrl: String? = null

    /**
     * The WebView state Bundle from `onSaveInstanceState`, if the system kept it.
     *
     * It carries the whole session -- every tab plus each engine's own state --
     * so it is preferred over the file when present. See [SessionStore].
     */
    private var savedSessionBundle: Bundle? = null

    /** The container the engine attaches to. Survives engine rebuilds. */
    private var container: ViewGroup? = null

    private var engineAttached = false

    private var engineProfile: BrowserProfile = BrowserProfile.DEFAULT

    /**
     * Desktop-site mode, kept here rather than in the composition.
     *
     * A tab opened after the switch would otherwise get a brand new engine with
     * the default user agent, so the setting would silently apply to every page
     * except the one the user then looked at.
     */
    private var desktopSiteEnabled = false

    /**
     * Hand the engine its container. Safe to call repeatedly.
     *
     * ## Why the guard is not paranoia
     *
     * This is wired to `AndroidView`'s `update` block, and `update` is a
     * *recomposition* callback, not an initialisation one. Anything that causes
     * the screen to recompose with a new lambda identity -- a state change, a
     * theme change, the reordering of a single child -- can call it again. Every
     * call here attaches a `WebView` to the container, so an unguarded version
     * does not merely waste work: it stacks a second view on top of the first.
     *
     * The identity check is on the *container*, not just "is an engine present",
     * because a genuinely new container (after the host was released) still has
     * to be filled.
     */
    fun attach(parent: ViewGroup, activity: Activity, browserHost: dev.clearbrowser.core.engine.BrowserHost) {
        if (engineAttached && container === parent && hostActivity === activity) return
        hostActivity = activity
        host = browserHost
        container = parent

        // The scheme is read from the Activity before anything is built rather
        // than waited for from the composition. The composition reports it a
        // frame later, and an engine created before that gets the light
        // neutral background even in a dark app -- which is the white the
        // chrome was frosting itself with on a cold boot.
        systemDark = activity.isSystemDark()

        val firstAttach = !engineAttached
        engineAttached = true

        if (firstAttach) {
            val requested = pendingStartUrl
            pendingStartUrl = null
            restoreTabs(skipInitialLoad = requested != null)
            if (requested != null) openRequested(requested)
        } else {
            // A new container means the old one is gone with the old Activity.
            // Only the active tab is re-parented: the others were deliberately
            // detached and must stay that way.
            ensureActiveEngine()
        }
        publishSession()
        applyTextZoom(_state.value.settings.textZoom)
    }

    // ------------------------------------------------------------------ restore

    /**
     * Build the starting set of tabs, in order of preference: the Bundle the
     * system kept, then the durable file, then a single blank tab.
     */
    private fun restoreTabs(skipInitialLoad: Boolean = false) {
        val bundle = savedSessionBundle
        savedSessionBundle = null
        val restored = bundle?.let { SessionStore.readBundle(it) }
        // Preserve live in-memory strip (including per-tab private tabs) across config-change recreations,
        // while still re-attaching matching saved engine states to the non-private tabs.
        if (strip.tabs.isNotEmpty()) {
            if (restored != null) {
                val publicTabs = strip.tabs.filterNot { it.isPrivate }
                publicTabs.forEachIndexed { idx, tab ->
                    val savedTab = restored.tabs.getOrNull(idx)
                    val engineState = restored.engineStates.getOrNull(idx)
                    if (savedTab != null && engineState != null && savedTab.url == tab.url) {
                        restoredStates[tab.id] = engineState
                    }
                }
            }
            if (!skipInitialLoad) {
                ensureActiveEngine()
                pushActiveTab()
            }
            return
        }
        if (restored != null) {
            strip.clear()
            adopt(restored.tabs, restored.activeIndex, restored.engineStates, skipInitialLoad)
            return
        }
        val session = sessionStore.load()
        adopt(session.tabs, session.activeIndex, emptyList(), skipInitialLoad)
    }

    private fun adopt(tabs: List<SavedTab>, activeIndex: Int, states: List<Bundle?>, skipInitialLoad: Boolean = false) {
        if (tabs.isEmpty()) {
            newTab(isPrivate = engineProfile.isIncognito)
            return
        }
        var activeId: Long? = null
        tabs.forEachIndexed { index, saved ->
            val tab = Tab(
                id = nextTabId++,
                title = saved.title,
                // A page this browser no longer has is treated as a blank tab
                // rather than loaded. See [isRetiredStartPage].
                url = when {
                    isRetiredStartPage(saved.url) -> ""
                    // An older build recorded the engine's blank document as
                    // the tab's page. It is the new tab page, and it is filed
                    // under the browser's own name from here on.
                    saved.url == ABOUT_BLANK -> ABOUT_NEWTAB
                    else -> saved.url
                },
                scrollY = saved.scrollY,
                isPrivate = saved.isPrivate,
            )
            strip.add(tab)
            if (!isStartPageUrl(tab.url)) {
                restoredCommittedUrls[tab.id] = tab.url
            }
            states.getOrNull(index)?.let { restoredStates[tab.id] = it }
            if (index == activeIndex) activeId = tab.id
        }
        activeId?.let { strip.select(it) }
        if (!skipInitialLoad) {
            ensureActiveEngine()
            pushActiveTab()
        }
    }

    private fun openRequested(url: String) {
        val active = strip.active
        if (active != null && isStartPageUrl(active.url) && !active.isPrivate && !engineProfile.isIncognito) {
            ensureActiveEngine()?.loadUrl(url)
        } else {
            newTab(url, isPrivate = engineProfile.isIncognito)
        }
    }

    // ------------------------------------------------------------------- tabs

    /** Open a new tab, optionally at [url] or in a temporary private session. Selects it. */
    fun newTab(url: String = "", isPrivate: Boolean = false) {
        val tab = Tab(id = nextTabId++, url = url, isPrivate = isPrivate)
        strip.add(tab)
        activate(tab.id)
    }

    /** Open a temporary private tab isolated from normal tabs and disk persistence. */
    fun newPrivateTab(url: String = "") = newTab(url = url, isPrivate = true)

    fun selectTab(id: Long) {
        if (id == strip.activeId) return
        activate(id)
    }

    /**
     * Close a tab.
     *
     * Closing the last one opens a fresh blank tab rather than leaving the
     * browser with no tabs at all: a browser window with nothing in it is not a
     * state anyone wants to be in, and every other browser behaves this way.
     */
    fun closeTab(id: Long) {
        val wasActive = strip.activeId == id
        val closingTab = strip.tabs.firstOrNull { it.id == id }
        val closingEngine = engines.remove(id)
        pendingScroll.remove(id)
        lastHeight.remove(id)
        restoredStates.remove(id)
        restoredCommittedUrls.remove(id)

        strip.close(id)
        if (closingTab?.isPrivate == true || engineProfile.isIncognito) {
            closingEngine?.let { runCatching { it.clearProfileData() } }
        }
        closingEngine?.let { runCatching { it.destroy() } }
        if (strip.tabs.isEmpty()) {
            newTab(isPrivate = engineProfile.isIncognito)
            return
        }
        if (wasActive) {
            ensureActiveEngine()
            pushActiveTab()
        } else {
            publishTabs()
        }
    }

    private var hostResumed = true

    fun onHostResumed() {
        hostResumed = true
        engines.values.forEach { it.setHostResumed(true) }
    }

    fun onHostPaused() {
        hostResumed = false
        engines.values.forEach { it.setHostResumed(false) }
    }

    fun openTabs() {
        // Switcher and menu are both full sheets, and the omnibox has the
        // keyboard: only one of the three can be up at a time, so opening this
        // closes the others rather than sitting on top of them.
        _state.value = _state.value.copy(
            tabsVisible = true,
            chromeMode = ChromeMode.SUMMONED,
            // Only one sheet can be up at a time; opening this one closes the
            // library rather than stacking a second modal sheet on it.
            libraryTab = null,
            menuPopupVisible = false,
            reloadPopupVisible = false,
            settingsVisible = false,
            chromeCustomizerVisible = false,
            extensionsVisible = false,
        )
        loadFaviconsForTabs(_state.value.tabs)
    }

    fun closeTabs() {
        if (_state.value.tabsVisible) _state.value = _state.value.copy(tabsVisible = false)
    }

    /**
     * Make [id] the tab on screen.
     *
     * The order matters: the outgoing tab reports its scroll position *before*
     * it is detached, because a detached WebView will not be asked again, and
     * the position is what puts the user back where they were.
     */
    private fun activate(id: Long) {
        if (strip.tabs.none { it.id == id }) return
        val previous = strip.activeId
        // A tab can be active before it has an engine: a fresh one from
        // [newTab], or the strip's automatic selection when it was empty. So
        // "already active" alone is not enough to skip the work -- the engine
        // has to exist too, or the tab would come up with no page and no way to
        // get one.
        if (previous == id && engines.containsKey(id)) return
        if (previous != null && previous != id) {
            saveScroll(previous)
            engines[previous]?.let { engine ->
                engine.clearFindInPage()
                engine.setActive(false)
                engine.detach()
            }
            val prevTab = strip.tabs.firstOrNull { it.id == previous }
            if (prevTab != null && !isStartPageUrl(prevTab.url)) {
                _state.value = _state.value.copy(lastTabId = previous)
            }
        }
        strip.select(id)
        ensureActiveEngine()
        scrollIntent.reset()
        pushActiveTab()
    }

    /**
     * The engine for the active tab, created and attached if it does not exist.
     *
     * Every path that loads anything goes through here, because a tab restored
     * from a session exists without an engine: the engine is not built until the
     * tab is actually shown, which is what keeps ten restored tabs from costing
     * ten renderers.
     */
    private fun ensureActiveEngine(): Engine? {
        val tab = strip.active ?: return null
        engines[tab.id]?.let { existing ->
            existing.setHostResumed(hostResumed)
            container?.let { existing.attach(it) }
            existing.setActive(true)
            return existing
        }
        val parent = container ?: return null
        val activity = hostActivity ?: return null
        val browserHost = host ?: return null

        val tabProfile = if (tab.isPrivate || engineProfile.isIncognito) {
            BrowserProfile.INCOGNITO
        } else {
            BrowserProfile.DEFAULT
        }
        val initialCommitted = restoredCommittedUrls.remove(tab.id).orEmpty()
        val engine = GeckoViewEngine(
            context = activity,
            listener = TabListener(tab.id, tabProfile.isIncognito, initialCommitted),
            host = browserHost,
            profile = tabProfile,
            settingsStore = settingsStore,
            sitePermissionStore = sitePermissionStore
                ?: dev.clearbrowser.core.data.SitePermissionStore.forContext(activity),
            initialUrl = tab.url.takeIf { !isStartPageUrl(it) },
        )
        engines[tab.id] = engine
        engine.setHostResumed(hostResumed)
        engine.desktopUserAgentEnabled = desktopSiteEnabled
        engine.setPageBackgroundColor(neutralFallback())
        engine.attach(parent)
        engine.setActive(true)

        val restored = restoredStates.remove(tab.id)
        if (restored != null && runCatching { engine.restoreState(restored) }.getOrDefault(false)) {
            // The engine restored its own history, including the current page.
            pendingScroll[tab.id] = tab.scrollY
        } else if (!isStartPageUrl(tab.url)) {
            pendingScroll[tab.id] = tab.scrollY
            engine.loadUrl(tab.url)
        }
        return engine
    }

    /** The active tab's engine, if one exists. Never creates one. */
    private fun engineForActive(): Engine? = strip.activeId?.let { engines[it] }

    private fun destroyAllEngines() {
        engines.values.forEach { runCatching { it.destroy() } }
        engines.clear()
        pendingScroll.clear()
        lastHeight.clear()
        restoredStates.clear()
    }

    private fun saveScroll(id: Long?) {
        if (id == null) return
        val engine = engines[id] ?: return
        val y = runCatching { engine.currentScrollY() }.getOrDefault(0)
        strip.update(id) { it.copy(scrollY = y) }
    }

    // ---------------------------------------------------------------- profiles

    /**
     * Switch between private and normal browsing.
     *
     * Every tab is torn down rather than moved: the storage profile is fixed
     * when a WebView is created, so a tab cannot cross the boundary without
     * being rebuilt, and a page carried into the wrong profile is exactly the
     * leak private mode exists to prevent.
     *
     * Two privacy decisions are deliberate here:
     *  - Leaving incognito **erases** the private profile rather than just
     *    forgetting about it. The data is already unreachable, but scrubbing
     *    means a future reuse of the profile name cannot resurrect anything.
     *  - Incognito is **not persisted**. A restored session must never reappear
     *    inside a private window, and a private window must never come back as a
     *    normal one. Not remembering the mode is what makes both impossible.
     */
    fun setIncognito(enabled: Boolean) {
        val target = if (enabled) BrowserProfile.INCOGNITO else BrowserProfile.DEFAULT
        if (target == engineProfile) return
        faviconGeneration++
        suggestionsJob?.cancel()
        dismissPendingDialog()
        closeExtensionPopup()
        engineProfile = target
        _state.value = _state.value.copy(
            incognito = target.isIncognito,
            windowIncognito = target.isIncognito,
            contextMenu = null,
            searchSuggestions = emptyList(),
            favicons = if (target.isIncognito) emptyMap() else _state.value.favicons,
        )

        val leavingIncognito = target == BrowserProfile.DEFAULT
        if (leavingIncognito) {
            engines.values.forEach { runCatching { it.clearProfileData() } }
        } else {
            strip.tabs.filter { it.isPrivate }.forEach { t ->
                engines[t.id]?.let { runCatching { it.clearProfileData() } }
            }
        }
        val carriedUrl = strip.active?.url
        destroyAllEngines()
        strip.clear()
        restoredCommittedUrls.clear()

        val reopen = if (leavingIncognito) null else carriedUrl
        newTab(if (isStartPageUrl(reopen)) "" else reopen.orEmpty(), isPrivate = target.isIncognito)
    }

    // ------------------------------------------------------------- persistence

    /**
     * Snapshot the session for persistence. Called from `onStop`, which is the
     * only lifecycle callback reliable enough for this.
     *
     * A private window writes nothing. The URLs are the whole point of what a
     * user browses privately, and `onStop` is called every time the app is
     * backgrounded -- including when the process is about to be killed. Writing
     * the file here would leave a durable record of every private page, which is
     * the exact failure mode a private window exists to prevent, and it would be
     * silent: nothing about a saved file is visible to the user.
     *
     * Cookies are flushed for the same reason, and by the same rule. `flush()`
     * forces the in-memory jar to disk, so flushing a private profile would
     * achieve precisely what the private profile was created to avoid.
     */
    private val sessionWriteQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private val pendingSessionSnapshot = java.util.concurrent.atomic.AtomicReference<dev.clearbrowser.core.data.SessionState?>(null)
    private val sessionPersistExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ClearBrowser-SessionIO").apply { isDaemon = true }
    }

    fun persistSession(await: Boolean = true) {
        val savePrivate = engineProfile.isIncognito
        var active = 0
        val savedSnapshot = if (!savePrivate) {
            engines.values.firstOrNull()?.let { runCatching { it.flushCookies() } }
            saveScroll(strip.activeId)
            val nonPrivateTabs = strip.tabs.filterNot { it.isPrivate }
            val saved = nonPrivateTabs.mapIndexed { index, tab ->
                if (tab.id == strip.activeId) active = index
                SavedTab(url = tab.url, title = tab.title, scrollY = tab.scrollY)
            }
            dev.clearbrowser.core.data.SessionState(
                tabs = saved,
                activeIndex = active,
                savedAtMillis = System.currentTimeMillis(),
            )
        } else {
            null
        }
        if (savedSnapshot != null) {
            pendingSessionSnapshot.set(savedSnapshot)
        }
        val hist = historyStore
        val bms = bookmarkStore
        val qd = quickDialStore
        val sp = sitePermissionStore
        if (sessionPersistExecutor.isShutdown) return
        val writeTask = Runnable {
            sessionWriteQueued.set(false)
            runCatching { hist?.flush() }
            runCatching { bms?.flush() }
            runCatching { qd?.flush() }
            runCatching { sp?.flush() }
            pendingSessionSnapshot.getAndSet(null)?.let { snap ->
                runCatching { sessionStore.save(snap) }
            }
        }
        if (await) {
            runCatching {
                sessionPersistExecutor.submit(writeTask).get(400, java.util.concurrent.TimeUnit.MILLISECONDS)
            }
        } else if (sessionWriteQueued.compareAndSet(false, true)) {
            runCatching { sessionPersistExecutor.execute(writeTask) }
        }
    }

    /**
     * The Bundle for `onSaveInstanceState`, or null when there is nothing to say.
     *
     * Never writes private/incognito tabs or Gecko session states to the Bundle,
     * and drops oversized engine state payloads to stay under Binder limits.
     */
    fun saveWebViewState(): Bundle? {
        if (engineProfile.isIncognito) return null
        val publicTabs = strip.tabs.filterNot { it.isPrivate }
        if (publicTabs.isEmpty()) return null
        saveScroll(strip.activeId)
        val states = publicTabs.map { tab ->
            engines[tab.id]?.let { runCatching { it.saveState() }.getOrNull() }
        }
        // Budget serialized engine states to stay safely below the ~1 MB Binder limit.
        var totalBytes = 0
        val budgetedStates = states.map { bundle ->
            if (bundle == null) return@map null
            val size = runCatching {
                val p = android.os.Parcel.obtain()
                try {
                    bundle.writeToParcel(p, 0)
                    p.dataSize()
                } finally {
                    p.recycle()
                }
            }.getOrDefault(Int.MAX_VALUE)
            if (totalBytes + size > 256 * 1024) null else {
                totalBytes += size
                bundle
            }
        }
        val activeIndex = publicTabs.indexOfFirst { it.id == strip.activeId }.coerceAtLeast(0)
        val out = Bundle()
        SessionStore.writeBundle(
            out = out,
            tabs = publicTabs.map { SavedTab(url = it.url, title = it.title, scrollY = it.scrollY, isPrivate = false) },
            activeIndex = activeIndex,
            engineStates = budgetedStates,
        )
        return out
    }

    fun openExternalUrl(url: String) {
        if (!dev.clearbrowser.core.data.isExternalIntentUrlAllowed(url)) return
        if (!engineAttached) {
            setStartUrl(url)
            return
        }
        val active = strip.active
        if (active != null && isStartPageUrl(active.url) && !active.isPrivate && !engineProfile.isIncognito) {
            navigate(url)
        } else {
            newTab(url, isPrivate = engineProfile.isIncognito)
        }
    }

    fun setSavedWebViewState(state: Bundle?) {
        savedSessionBundle = state
    }

    /** Record the URL an incoming intent asked us to open. */
    fun setStartUrl(url: String?) {
        if (url.isNullOrBlank()) return
        val normalized = resolveAddress(url, _state.value.settings.searchEngine) ?: return
        if (engineAttached) {
            openRequested(normalized)
        } else {
            pendingStartUrl = normalized
        }
    }

    /**
     * Told by the composition whenever the system scheme changes, so the neutral
     * page background can follow it.
     */
    fun setSystemDark(dark: Boolean) {
        if (systemDark == dark) return
        systemDark = dark
    }

    // ------------------------------------------------------------ user intent

    fun navigate(raw: String) {
        suggestionsJob?.cancel()
        val url = resolveAddress(raw, _state.value.settings.searchEngine) ?: return
        _state.value = _state.value.copy(
            chromeMode = ChromeMode.SUMMONED,
            searchSuggestions = emptyList(),
            reloadPopupVisible = false,
        )
        scrollIntent.reset()
        // A fresh tab has no engine yet; this is what creates one for it.
        val engine = ensureActiveEngine() ?: return
        engine.loadUrl(url)
    }

    fun reloadOrStop() {
        closeReloadPopup()
        val engine = engineForActive() ?: return
        if (_state.value.isLoading) engine.stop() else engine.reload()
    }

    fun canGoBack(): Boolean = !_state.value.isStartPage

    fun canGoForward(): Boolean {
        val engine = engineForActive()
        return (engine != null && engine.canGoForward()) || _state.value.canGoForward
    }

    fun goBack(): Boolean {
        if (_state.value.isStartPage) return false
        val engine = engineForActive()
        val canBack = (engine?.canGoBack() == true) || _state.value.canGoBack
        if (engine != null && canBack) {
            revealChrome()
            engine.goBack()
            _state.value = _state.value.copy(
                chromeMode = ChromeMode.SUMMONED,
                canGoBack = engine.canGoBack(),
                canGoForward = engine.canGoForward(),
            )
            return true
        }
        goToStartPage()
        return true
    }

    /**
     * Go back to the browser's new tab page.
     *
     * The engine is rebuilt rather than navigated, because the new tab page is
     * not a document: it is the browser's own surface, drawn over an engine
     * that has nothing loaded. The engine's blank document is the engine's
     * business -- `about:blank` -- and the browser's page is filed under
     * [ABOUT_NEWTAB].
     */
    fun goToStartPage() {
        val tab = strip.active ?: return
        pendingUrl = null
        pendingUrlTabId = null
        dismissPendingDialog()
        closeExtensionPopup()
        engines.remove(tab.id)?.let { runCatching { it.destroy() } }
        strip.update(tab.id) { it.copy(url = ABOUT_NEWTAB, title = "", scrollY = 0) }
        pendingScroll.remove(tab.id)
        lastHeight.remove(tab.id)
        ensureActiveEngine()
        revealChrome()
        _state.value = _state.value.copy(
            url = ABOUT_NEWTAB,
            title = "",
            loadState = LoadState.IDLE,
            secure = true,
            canGoBack = false,
            canGoForward = false,
            scrollAtTop = true,
            topBarColor = null,
            isTopBarLight = !isDarkTheme(),
            isBookmarked = false,
            chromeMode = ChromeMode.SUMMONED,
            tabs = strip.summaries(),
        )
        backdropBlurFlow.value = null
        suggestionsBackdropFlow.value = null
    }

    fun goForward(): Boolean {
        val engine = engineForActive()
        if (engine != null && (engine.canGoForward() || _state.value.canGoForward)) {
            revealChrome()
            engine.goForward()
            _state.value = _state.value.copy(
                canGoBack = engine.canGoBack(),
                canGoForward = engine.canGoForward(),
            )
            return true
        }
        return false
    }

    fun setImmersive(enabled: Boolean) = settingsStore.setImmersiveMode(enabled)

    fun clearBrowsingData(
        clearHistory: Boolean = true,
        clearCookies: Boolean = true,
        clearCache: Boolean = true,
    ) {
        if (clearHistory) {
            clearHistory()
        }
        if (clearCache) {
            faviconGeneration++
            _state.value = _state.value.copy(favicons = emptyMap())
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                faviconStore?.clear()
            }
        }
        val activeEngine = engines.values.firstOrNull()
        if (activeEngine != null) {
            runCatching { activeEngine.clearBrowsingData(clearCookies, clearCache) }
        } else {
            val ctx = hostActivity?.applicationContext ?: return
            var flags = 0L
            if (clearCookies) {
                flags = flags or
                    org.mozilla.geckoview.StorageController.ClearFlags.COOKIES or
                    org.mozilla.geckoview.StorageController.ClearFlags.DOM_STORAGES or
                    org.mozilla.geckoview.StorageController.ClearFlags.AUTH_SESSIONS
            }
            if (clearCache) {
                flags = flags or org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES
            }
            if (flags != 0L) {
                runCatching { ClearGeckoRuntime.get(ctx).storageController.clearData(flags) }
            }
        }
    }

    fun setTextZoom(zoom: Int) {
        settingsStore.setTextZoom(zoom)
    }

    fun reserveChromeBounds(bounds: android.graphics.RectF?) {
        // Every engine is told, not just the active one: the reservations live on
        // the shared container, so a tab that is detached now still needs them
        // when it comes back.
        engines.values.forEach { runCatching { it.reserveChromeBounds(bounds) } }
    }

    fun updateSuggestionsBounds(bounds: android.graphics.RectF?) {
        if (bounds == null) {
            suggestionsBackdropFlow.value = null
            engines.values.forEach { runCatching { it.sampleSuggestionsBackdrop(null) } }
            return
        }
        if (_state.value.settings.chromeTheme == dev.clearbrowser.core.data.ChromeTheme.MATERIAL) return
        engineForActive()?.sampleSuggestionsBackdrop(bounds)
    }

    fun setDesktopSite(enabled: Boolean) {
        desktopSiteEnabled = enabled
        _state.value = _state.value.copy(desktopSite = enabled)
        engines.values.forEach { runCatching { it.desktopUserAgentEnabled = enabled } }
    }

    fun toggleChrome() {
        val mode = _state.value.chromeMode
        if (mode.isChromeVisible) {
            hideChromeManually()
        } else {
            revealChrome()
        }
    }

    fun hideChromeManually() {
        _state.value = _state.value.copy(
            chromeMode = ChromeMode.READING,
            temporaryHandle = true,
            reloadPopupVisible = false,
            menuPopupVisible = false,
        )
    }

    fun expandOmnibox() {
        _state.value = _state.value.copy(
            chromeMode = ChromeMode.EXPANDED,
            temporaryHandle = false,
            reloadPopupVisible = false,
            menuPopupVisible = false,
        )
        // Never send the current page's full URL (may contain tokens/queries) to the suggest API.
        onOmniboxQueryChanged("")
    }

    fun collapseOmnibox() {
        suggestionsJob?.cancel()
        _state.value = _state.value.copy(
            chromeMode = ChromeMode.SUMMONED,
            temporaryHandle = false,
            searchSuggestions = emptyList(),
        )
    }

    fun exitFullScreen() {
        engineForActive()?.exitFullScreen()
        _state.value = _state.value.copy(isFullscreen = false)
    }

    fun openFindInPage() {
        _state.value = _state.value.copy(
            findInPageVisible = true,
            findQuery = "",
            findActiveMatch = 0,
            findTotalMatches = 0,
            menuPopupVisible = false,
            settingsVisible = false,
            extensionsVisible = false,
        )
    }

    fun setFindQuery(query: String) {
        _state.value = _state.value.copy(findQuery = query)
        if (query.isBlank()) {
            engineForActive()?.clearFindInPage()
            _state.value = _state.value.copy(findActiveMatch = 0, findTotalMatches = 0)
        } else {
            engineForActive()?.findInPage(query, forward = true)
        }
    }

    fun findNext() {
        val query = _state.value.findQuery
        if (query.isNotBlank()) {
            engineForActive()?.findInPage(query, forward = true)
        }
    }

    fun findPrevious() {
        val query = _state.value.findQuery
        if (query.isNotBlank()) {
            engineForActive()?.findInPage(query, forward = false)
        }
    }

    fun closeFindInPage() {
        engineForActive()?.clearFindInPage()
        _state.value = _state.value.copy(
            findInPageVisible = false,
            findQuery = "",
            findActiveMatch = 0,
            findTotalMatches = 0,
        )
    }

    fun onOmniboxQueryChanged(query: String) {
        suggestionsJob?.cancel()
        val trimmed = query.trim()
        val isIncognito = _state.value.incognito

        if (trimmed.isEmpty()) {
            val recentBookmarks = (bookmarkStore?.entries?.value ?: emptyList())
                .take(3)
                .map { dev.clearbrowser.core.data.SearchSuggestion.Bookmark(title = it.title.ifBlank { it.url }, url = it.url) }

            val recentHistory = if (!isIncognito) {
                (historyStore?.entries?.value ?: emptyList())
                    .filter { h -> recentBookmarks.none { it.url == h.url } }
                    .take(3)
                    .map { dev.clearbrowser.core.data.SearchSuggestion.History(title = it.title.ifBlank { it.url }, url = it.url) }
            } else emptyList()

            _state.value = _state.value.copy(searchSuggestions = recentBookmarks + recentHistory)
            return
        }

        val queryLower = trimmed.lowercase()
        val matchingBookmarks = (bookmarkStore?.entries?.value ?: emptyList())
            .filter { it.title.lowercase().contains(queryLower) || it.url.lowercase().contains(queryLower) }
            .take(2)
            .map { dev.clearbrowser.core.data.SearchSuggestion.Bookmark(title = it.title.ifBlank { it.url }, url = it.url) }

        val matchingHistory = if (!isIncognito) {
            (historyStore?.entries?.value ?: emptyList())
                .filter { h ->
                    matchingBookmarks.none { it.url == h.url } &&
                        (h.title.lowercase().contains(queryLower) || h.url.lowercase().contains(queryLower))
                }
                .take(2)
                .map { dev.clearbrowser.core.data.SearchSuggestion.History(title = it.title.ifBlank { it.url }, url = it.url) }
        } else emptyList()

        val localMatches = matchingBookmarks + matchingHistory
        _state.value = _state.value.copy(searchSuggestions = localMatches)

        if (isIncognito) return

        val engine = _state.value.settings.searchEngine
        suggestionsJob = viewModelScope.launch {
            kotlinx.coroutines.delay(150)
            val webResults = suggestionsFetcher.fetch(engine, trimmed)
                .filter { suggestion ->
                    suggestion.isNotBlank() &&
                        !suggestion.trim().equals(trimmed, ignoreCase = true) &&
                        localMatches.none { it.title.equals(suggestion, ignoreCase = true) }
                }
                .take(5)
                .map { dev.clearbrowser.core.data.SearchSuggestion.Query(it) }

            if (kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.isActive != true ||
                _state.value.chromeMode != ChromeMode.EXPANDED ||
                _state.value.incognito
            ) {
                return@launch
            }
            _state.value = _state.value.copy(
                searchSuggestions = localMatches + webResults,
            )
        }
    }

    /**
     * The menu sheet, which is the only overlay [ChromeMode.OVERLAID] means.
     *
     * The tab switcher is tracked separately ([ReadingUiState.tabsVisible])
     * precisely because the two must not be open at once: they are both full
     * sheets, and whichever opened second would hide the first while the state
     * claimed both were up.
     */
    fun toggleMenuPopup() {
        if (_state.value.menuPopupVisible) {
            closeMenuPopup()
        } else {
            openMenuPopup()
        }
    }

    fun openMenuPopup() {
        suggestionsJob?.cancel()
        _state.value = _state.value.copy(
            menuPopupVisible = true,
            chromeMode = ChromeMode.SUMMONED,
            temporaryHandle = false,
            searchSuggestions = emptyList(),
            tabsVisible = false,
            libraryTab = null,
            settingsVisible = false,
            chromeCustomizerVisible = false,
            extensionsVisible = false,
            reloadPopupVisible = false,
        )
    }

    fun closeMenuPopup() {
        if (_state.value.menuPopupVisible) {
            _state.value = _state.value.copy(menuPopupVisible = false)
        }
    }

    /**
     * The reload button's long-press menu.
     *
     * A separate popup from the three-dots menu, and mutually exclusive with
     * it: they are anchored to different buttons, and two of them at once
     * would put two floating menus over the same bar.
     */
    fun toggleReloadPopup() {
        val current = _state.value.reloadPopupVisible
        _state.value = _state.value.copy(
            reloadPopupVisible = !current,
            menuPopupVisible = false,
        )
    }

    fun closeReloadPopup() {
        if (_state.value.reloadPopupVisible) {
            _state.value = _state.value.copy(reloadPopupVisible = false)
        }
    }

    /**
     * Reload the page the hard way.
     *
     * @param clearCache true to empty the cache first, so the reload cannot be
     *   served out of it.
     */
    fun hardReload(clearCache: Boolean) {
        closeReloadPopup()
        val engine = engineForActive() ?: return
        engine.hardReload(clearCache)
    }

    fun openSettings() {
        _state.value = _state.value.copy(
            settingsVisible = true,
            chromeCustomizerVisible = false,
            menuPopupVisible = false,
            reloadPopupVisible = false,
            extensionsVisible = false,
            libraryTab = null,
            tabsVisible = false,
        )
    }

    fun closeSettings() {
        if (_state.value.settingsVisible) {
            _state.value = _state.value.copy(settingsVisible = false)
        }
    }

    fun openChromeCustomizer() {
        _state.value = _state.value.copy(
            chromeCustomizerVisible = true,
            settingsVisible = false,
            menuPopupVisible = false,
            reloadPopupVisible = false,
            extensionsVisible = false,
            libraryTab = null,
            tabsVisible = false,
        )
    }

    fun closeChromeCustomizer() {
        if (_state.value.chromeCustomizerVisible) {
            _state.value = _state.value.copy(chromeCustomizerVisible = false)
        }
    }

    fun openOnboarding() {
        _state.value = _state.value.copy(
            onboardingVisible = true,
            settingsVisible = false,
            chromeCustomizerVisible = false,
            menuPopupVisible = false,
            reloadPopupVisible = false,
            extensionsVisible = false,
            libraryTab = null,
            tabsVisible = false,
        )
    }

    fun completeOnboarding() {
        settingsStore.setOnboardingCompleted(true)
        if (_state.value.onboardingVisible) {
            _state.value = _state.value.copy(onboardingVisible = false)
        }
    }

    fun openExtensions() {
        _state.value = _state.value.copy(
            extensionsVisible = true,
            menuPopupVisible = false,
            reloadPopupVisible = false,
            settingsVisible = false,
            chromeCustomizerVisible = false,
            libraryTab = null,
            tabsVisible = false,
        )
    }

    fun closeExtensions() {
        if (_state.value.extensionsVisible) {
            _state.value = _state.value.copy(extensionsVisible = false)
        }
    }

    fun closeContextMenu() {
        if (_state.value.contextMenu != null) {
            _state.value = _state.value.copy(contextMenu = null)
        }
    }

    fun openUBlockDashboard() {
        _state.value = _state.value.copy(
            extensionsVisible = false,
            menuPopupVisible = false,
            settingsVisible = false,
        )
        dev.clearbrowser.core.engine.ClearGeckoRuntime.getUBlockDashboardUrl { url ->
            val target = url ?: dev.clearbrowser.core.engine.ClearGeckoRuntime.uBlockOptionsUrl
            if (!target.isNullOrBlank()) {
                viewModelScope.launch {
                    navigate(target)
                }
            } else {
                android.util.Log.w("ReadingViewModel", "uBlock dashboard URL not resolved yet")
            }
        }
    }

    fun openExtensionStore() {
        _state.value = _state.value.copy(
            extensionsVisible = false,
            menuPopupVisible = false,
            settingsVisible = false,
        )
        navigate(FIREFOX_EXTENSION_STORE_URL)
    }

    fun openExtensionPopup(extensionId: String) {
        android.util.Log.i("ClearBrowser", "openExtensionPopup: ext=$extensionId")
        _state.value = _state.value.copy(
            extensionsVisible = false,
            menuPopupVisible = false,
        )
        val engine = ensureActiveEngine()
        android.util.Log.i("ClearBrowser", "openExtensionPopup: engine=$engine")
        engine?.triggerExtensionAction(extensionId)
    }

    fun closeExtensionPopup() {
        val current = _state.value.extensionPopup
        if (current != null) {
            _state.value = _state.value.copy(extensionPopup = null)
            runCatching {
                if (current.session.isOpen) current.session.close()
            }
        }
    }

    fun openExtensionSettings(url: String) {
        _state.value = _state.value.copy(
            extensionsVisible = false,
            menuPopupVisible = false,
            settingsVisible = false,
        )
        if (url.isNotBlank()) {
            navigate(url)
        }
    }

    fun uninstallExtension(extensionId: String) {
        dev.clearbrowser.core.engine.ClearGeckoRuntime.uninstallExtension(extensionId)
    }

    // --------------------------------------------------------- EngineListener

    /**
     * One listener per tab.
     *
     * The ViewModel itself used to be the listener, which was fine while there
     * was one engine. With tabs it would be a bug: a background tab finishing a
     * load would overwrite the address bar and the back button of the tab the
     * user is actually looking at. So each listener knows its tab, and every
     * callback that touches the *chrome* is filtered by whether that tab is the
     * active one. The ones that touch the tab list are not filtered -- a
     * background tab's title still belongs in the switcher.
     */
    private val restoredCommittedUrls = mutableMapOf<Long, String>()

    private inner class TabListener(
        private val tabId: Long,
        /**
         * The profile this tab was created in, captured rather than read from
         * [engineProfile] on each callback.
         *
         * Switching profiles destroys the engines, but a destroyed engine's
         * listener can still deliver a queued callback for a moment. Reading the
         * *current* profile then would be the one case where a private page is
         * written to the normal history: the profile has already flipped while
         * the private tab's event is still in flight.
         */
        private val incognito: Boolean,
        private var lastCommittedUrl: String = "",
    ) : EngineListener {

        private val isActive: Boolean get() = strip.activeId == tabId

        /**
         * The page this tab has loaded, as recorded for history.
         *
         * URL and title arrive on separate callbacks, and either can come first,
         * so the visit is only written once both are known -- or when the next
         * navigation is about to replace them. Recording on each callback would
         * turn every page into two entries, and recording the title-less one
         * first would leave history with rows that identify a page only by host.
         */
        private var visitedUrl: String? = null
        private var visitedTitle: String = ""
        private var visitToken: Long = 0L
        /** True once the load for [visitedUrl] finished, title or not. */
        private var visitCompleted = false

        /**
         * Start recording a visit to [url].
         */
        private fun beginVisit(url: String) {
            visitToken++
            val normalized = dev.clearbrowser.core.data.normalizeWebUrl(url)
            if (normalized == null) {
                visitedUrl = null
                visitedTitle = ""
                visitCompleted = false
                return
            }
            visitedUrl = normalized
            visitedTitle = ""
            visitCompleted = false
        }

        /**
         * Write the visit in progress, if any.
         *
         * The entry is written at most once: the fields are cleared here, so a
         * second call without a new visit does nothing rather than recording the
         * same page again.
         *
         * A title-less visit is dropped unless [allowUntitled] is set. Redirect
         * chains announce every hop as a URL change, and writing those would put
         * pages the user never saw -- `http://` to `https://`, consent
         * interstitials, tracking redirects -- at the top of history twice per
         * link followed. A visit that genuinely loaded and has no title at all
         * is still recorded, because [visitCompleted] says it arrived.
         */
        private fun flushVisit(allowUntitled: Boolean = false) {
            val url = visitedUrl ?: return
            val title = visitedTitle
            visitedUrl = null
            visitedTitle = ""
            visitCompleted = false
            if (title.isBlank() && !allowUntitled) return
            recordHistory(url, title, incognito)
        }

        override fun onLoadStateChanged(state: LoadState) {
            // Recorded for every tab, not only the visible one: a background tab
            // that finishes loading while the user reads elsewhere is still a
            // page they opened, and it would otherwise fall out of history
            // because no second callback arrives when it is activated.
            //
            // The write waits a moment because the title callback can arrive
            // *after* the load finishes. Flushing immediately would record the
            // page without its name, and the later title would have nothing left
            // to attach to. A title arriving first flushes this visit itself, so
            // the delayed call finds nothing to do.
            if (state == LoadState.COMPLETE) {
                visitCompleted = true
                val url = visitedUrl
                val token = visitToken
                if (url != null) {
                    viewModelScope.launch {
                        delay(TITLE_GRACE_MS)
                        if (visitToken == token && visitedUrl == url) flushVisit(allowUntitled = true)
                    }
                }
            }
            if (!isActive) return
            _state.value = _state.value.copy(loadState = state)
        }

        override fun onProgressChanged(progress: Int) {
            // Kept unused; progress UI uses indeterminate state on loadState.
        }

        /**
         * The engine reported a new URL.
         *
         * The engine's blank document is translated into the browser's own new
         * tab page before anything else looks at it. Without that, a fresh tab
         * would record `about:blank` as its page -- in the address bar, in the
         * session file and in the tab switcher -- which is the engine's
         * internal document, not a page of the browser's.
         */
        override fun onUrlChanged(url: String) {
            val existingUrl = strip.tabs.find { it.id == tabId }?.url.orEmpty()
            // Gecko sessions emit about:blank on cold start before loading the real URL.
            // If the tab already has a non-start target page (e.g. cold start or tab switch),
            // ignore the transient blank document so we don't flash about:newtab.
            if ((url == ABOUT_BLANK || url.isBlank()) && !isStartPageUrl(existingUrl)) {
                return
            }
            val page = if (url == ABOUT_BLANK) ABOUT_NEWTAB else url
            strip.update(tabId) { it.copy(url = page) }
            publishTabs()
            // A new URL means the previous page is finished, so flush it before
            // the next one starts. This runs for every tab, not only the visible
            // one, or a background navigation would never enter history.
            // Title-less hops are redirects and are dropped; see [flushVisit].
            flushVisit(allowUntitled = visitCompleted)
            beginVisit(page)
            if (!isActive) return
            reportUrl(page)
            beginNavigation(page)
            refreshBookmarked()
        }

        override fun onTitleChanged(title: String) {
            val existingTitle = strip.tabs.find { it.id == tabId }?.title.orEmpty()
            if (title.isBlank() && existingTitle.isNotBlank()) {
                return
            }
            strip.update(tabId) { it.copy(title = title) }
            publishTabs()
            // The title is the last half of the visit: once it lands, the entry
            // is complete and is written. A later title change (a single-page
            // app renaming the document) starts no new visit and so writes
            // nothing, which is right: it is the same page.
            //
            // A blank title is not the last half of anything: some documents
            // report one before their metadata is parsed, and flushing it would
            // make the real title that follows arrive too late. The load's
            // completion is the fallback for pages that never have a title.
            if (visitedUrl != null && title.isNotBlank()) {
                visitedTitle = title
                flushVisit(allowUntitled = true)
            }
            if (!isActive) return
            _state.value = _state.value.copy(title = title)
        }

        override fun onSecurityStateChanged(secure: Boolean) {
            if (!isActive) return
            _state.value = _state.value.copy(secure = secure)
        }

        override fun onScrollChanged(
            scrollY: Int,
            canScrollUp: Boolean,
            canScrollDown: Boolean,
            userTouchActive: Boolean,
        ) {
            if (!isActive) return
            onActiveScroll(tabId, scrollY, canScrollUp, canScrollDown, userTouchActive)
        }

        override fun onPageCommitted(url: String) {
            val existingUrl = strip.tabs.find { it.id == tabId }?.url.orEmpty()
            if ((url == ABOUT_BLANK || url.isBlank()) && !isStartPageUrl(existingUrl)) {
                return
            }
            lastCommittedUrl = if (url == ABOUT_BLANK) ABOUT_NEWTAB else url
            if (!isActive) return
            // Deferred: the view may not be laid out at its final size yet.
            viewModelScope.launch {
                delay(SAMPLE_DELAY_MS)
                tryApplyPendingScroll(tabId)
            }
        }

        override fun onExternalDownloadStarted(url: String) {
            // A download response does not render HTML into the tab. Clear any pending
            // history entry for this file URL so it does not pollute the user's history.
            visitedUrl = null
            visitedTitle = ""
            visitCompleted = false

            val previousUrl = lastCommittedUrl
            if (previousUrl.isNotBlank() && previousUrl != url) {
                // Revert tab URL to the last valid page the user actually saw,
                // preventing session restore from auto-reloading this download on restart.
                strip.update(tabId) { it.copy(url = previousUrl) }
                publishTabs()
                if (isActive) {
                    pendingUrl = null
                    pendingUrlTabId = null
                    _state.value = _state.value.copy(
                        url = previousUrl,
                        secure = isStartPageUrl(previousUrl) || previousUrl.startsWith("https://", ignoreCase = true),
                        loadState = LoadState.COMPLETE,
                    )
                    refreshBookmarked()
                }
            } else {
                // This tab was newly opened purely to trigger this download (e.g. window.open / target=_blank).
                if (strip.tabs.size > 1) {
                    closeTab(tabId)
                } else {
                    // Only tab: reset back to the new tab page
                    strip.update(tabId) { it.copy(url = ABOUT_NEWTAB, title = "") }
                    publishTabs()
                    if (isActive) {
                        pendingUrl = null
                        pendingUrlTabId = null
                        _state.value = _state.value.copy(
                            url = ABOUT_NEWTAB,
                            title = "",
                            loadState = LoadState.COMPLETE,
                        )
                    }
                }
            }
        }

        override fun onRenderProcessGone() {
            // Drop the dead GeckoSession so it can be recreated cleanly.
            engines.remove(tabId)?.let { runCatching { it.destroy() } }
            if (!isActive) return
            ensureActiveEngine()
            pushActiveTab()
        }

        /**
         * A `target=_blank` link or `window.open`.
         *
         * Opened in a new tab and focused, which is what the page asked for and
         * what every other browser does. It used to replace the current page,
         * which loses the article the user was reading when a link opens a
         * helper window.
         */
        override fun onNewWindowRequested(url: String) {
            if (!isActive) return
            // Preserve the source tab's private mode so target=_blank / window.open
            // can never escape incognito into normal tabs or history.
            newTab(url, isPrivate = incognito)
        }

        override fun onJsDialog(dialog: dev.clearbrowser.core.engine.JsDialog) {
            if (!isActive) {
                dialog.onDismiss()
                return
            }
            showJsDialog(dialog)
        }

        override fun onTopBarColorSampled(color: Int, isLight: Boolean) {
            if (!isActive) return
            _state.value = _state.value.copy(topBarColor = color, isTopBarLight = isLight)
        }

        /**
         * A blurred sample of the page behind the chrome arrived.
         *
         * Dropped while the new tab page is showing. The engine has no page
         * then -- it is sitting on its blank document, which is white -- and
         * the chrome would frost itself with a page the user cannot see. The
         * visible surface behind the chrome is the browser's own new tab
         * page, and the chrome has a colour for that already.
         */
        override fun onBackdropBlurSampled(sample: dev.clearbrowser.core.engine.BackdropSample?) {
            if (!isActive) return
            if (sample != null && _state.value.isStartPage) return
            backdropBlurFlow.value = sample
        }

        override fun onSuggestionsBackdropSampled(sample: dev.clearbrowser.core.engine.BackdropSample?) {
            if (!isActive) return
            if (sample != null && _state.value.isStartPage) return
            suggestionsBackdropFlow.value = sample
        }

        override fun onFullScreenChanged(fullScreen: Boolean) {
            if (!isActive) return
            if (fullScreen) {
                reserveChromeBounds(null)
                engineForActive()?.sampleSuggestionsBackdrop(null)
                _state.value = _state.value.copy(
                    isFullscreen = true,
                    menuPopupVisible = false,
                    reloadPopupVisible = false,
                )
            } else {
                _state.value = _state.value.copy(isFullscreen = false)
            }
        }

        override fun onFindResult(activeMatch: Int, totalMatches: Int) {
            if (!isActive) return
            _state.value = _state.value.copy(
                findActiveMatch = activeMatch,
                findTotalMatches = totalMatches,
            )
        }

        override fun onContextMenu(info: dev.clearbrowser.core.engine.ContextMenuInfo) {
            if (!isActive) return
            _state.value = _state.value.copy(contextMenu = info)
        }

        override fun onExtensionPopupRequested(extensionId: String, title: String, session: Any) {
            val geckoSession = session as? org.mozilla.geckoview.GeckoSession ?: return
            if (!isActive) {
                runCatching { if (geckoSession.isOpen) geckoSession.close() }
                return
            }
            val previous = _state.value.extensionPopup
            _state.value = _state.value.copy(
                extensionPopup = ExtensionPopupState(
                    extensionId = extensionId,
                    title = title,
                    session = geckoSession,
                ),
                extensionsVisible = false,
                menuPopupVisible = false,
            )
            if (previous != null && previous.session !== geckoSession) {
                runCatching { if (previous.session.isOpen) previous.session.close() }
            }
        }

        override fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {
            if (!isActive) return
            _state.value = _state.value.copy(
                canGoBack = canGoBack,
                canGoForward = canGoForward,
            )
        }
    }

    private fun onActiveScroll(
        tabId: Long,
        scrollY: Int,
        canScrollUp: Boolean,
        canScrollDown: Boolean,
        userTouchActive: Boolean,
    ) {
        lastHeight[tabId] = max(lastHeight[tabId] ?: 0, scrollY + VIEWPORT_ESTIMATE_PX)
        if ((pendingScroll[tabId] ?: 0) > 0) tryApplyPendingScroll(tabId)

        val atTop = scrollY <= AT_TOP_SLOP_PX
        if (atTop != _state.value.scrollAtTop) {
            _state.value = _state.value.copy(scrollAtTop = atTop)
        }

        // At or near the top, chrome should always be visible.
        if (atTop) {
            revealChrome()
        }

        if (!userTouchActive) {
            scrollIntent.reset()
            return
        }

        when (scrollIntent.onScroll(scrollY, canScrollUp, canScrollDown)) {
            ScrollIntentDetector.Direction.DOWN -> hideForReading()
            ScrollIntentDetector.Direction.UP -> revealChrome()
            ScrollIntentDetector.Direction.NONE -> Unit
        }
    }

    /**
     * The address shown in the omnibox, throttled.
     *
     * ## Why the URL does not go straight into state
     *
     * The WebView reports the URL on every `doUpdateVisitedHistory`, which
     * includes every history entry a `pushState` call creates. A single-page app
     * can fire dozens of these while the user reads, and each one that reaches
     * [ReadingUiState] is a full-screen recomposition: the theme, the chrome, the
     * scrim, the reveal handle. The user's only visible symptom is that scrolling
     * feels heavy and the address bar sometimes lags behind the page.
     *
     * Nothing is lost by coalescing. A URL that is 150ms stale is still the URL
     * the user is looking at, and the throttle below also skips the write
     * entirely when the URL has not actually changed, which is the common case
     * for these callbacks.
     */
    private var pendingUrl: String? = null
    private var pendingUrlTabId: Long? = null
    private var urlFlushScheduled = false

    private fun reportUrl(url: String) {
        if (url == _state.value.url) {
            // Cancel any queued intermediate URL so A -> B -> A cannot revert to B.
            pendingUrl = null
            pendingUrlTabId = null
            return
        }
        pendingUrl = url
        pendingUrlTabId = strip.activeId
        if (urlFlushScheduled) return
        urlFlushScheduled = true
        viewModelScope.launch {
            delay(URL_COALESCE_MS)
            urlFlushScheduled = false
            val latest = pendingUrl ?: return@launch
            val targetTabId = pendingUrlTabId
            pendingUrl = null
            pendingUrlTabId = null
            // Drop stale URL updates if the user switched tabs while coalescing.
            if (targetTabId != strip.activeId) return@launch
            val activeEngine = engineForActive()
            val engineCanBack = activeEngine?.canGoBack() == true
            val engineCanForward = activeEngine?.canGoForward() == true
            _state.value = _state.value.copy(
                url = latest,
                canGoBack = engineCanBack,
                canGoForward = engineCanForward,
            )
            refreshBookmarked()
        }
    }

    private fun tryApplyPendingScroll(tabId: Long) {
        val target = pendingScroll[tabId] ?: 0
        if (target <= 0) return
        // Wait until the document is at least as tall as the offset we want,
        // otherwise the scroll silently clamps to the current bottom.
        val height = lastHeight[tabId] ?: 0
        if (height in 1 until target) return
        val engine = engines[tabId] ?: return
        engine.scrollTo(target)
        if (engine.currentScrollY() >= target - SCROLL_STICK_SLOP) {
            pendingScroll.remove(tabId)
        }
    }

    fun dismissJsDialog() {
        _state.value = _state.value.copy(jsDialog = null)
    }

    fun dismissJsDialogIfCurrent(dialog: dev.clearbrowser.core.engine.JsDialog) {
        if (_state.value.jsDialog === dialog) {
            _state.value = _state.value.copy(jsDialog = null)
        }
    }

    // ------------------------------------------------------------- chrome mode

    private fun beginNavigation(url: String) {
        // Re-aim the scroll detector at the new document. Without this a fling
        // that was in flight across a navigation could be credited to the page
        // the user just landed on.
        scrollIntent.reset()
        if (isStartPageUrl(url)) {
            _state.value = _state.value.copy(
                topBarColor = null,
            )
            backdropBlurFlow.value = null
            suggestionsBackdropFlow.value = null
        }
    }

    private fun hideForReading() {
        if (!_state.value.settings.autoHideChrome) return
        val mode = _state.value.chromeMode
        // Never yank the chrome out from under something being typed into or
        // read in a sheet.
        if (mode == ChromeMode.EXPANDED || mode == ChromeMode.OVERLAID) return
        val current = _state.value
        if (current.tabsVisible ||
            current.libraryTab != null ||
            current.settingsVisible ||
            current.extensionsVisible ||
            current.chromeCustomizerVisible ||
            current.extensionPopup != null ||
            current.contextMenu != null ||
            current.onboardingVisible ||
            current.scrollAtTop
        ) return
        _state.value = _state.value.copy(
            chromeMode = ChromeMode.READING,
            temporaryHandle = false,
            menuPopupVisible = false,
            reloadPopupVisible = false,
        )
    }

    fun revealChrome() {
        if (_state.value.chromeMode == ChromeMode.READING || _state.value.temporaryHandle) {
            _state.value = _state.value.copy(
                chromeMode = ChromeMode.SUMMONED,
                temporaryHandle = false,
            )
            engineForActive()?.sampleChromeBackdrop()
        }
    }

    // ------------------------------------------------------------------ state

    /**
     * Republish the active tab's page details as the chrome's state, including
     * whether the page on screen is bookmarked.
     *
     * The bookmark answer is recomputed here rather than cached on its own,
     * because navigation is the only thing that changes which page is on screen
     * and this is the single place that learns about it.
     */
    private fun pushActiveTab() {
        val tab = strip.active ?: return
        val engine = engines[tab.id]
        val isBlank = isStartPageUrl(tab.url)
        val isTabPrivate = engineProfile.isIncognito || tab.isPrivate
        val resolvedLastTabId = _state.value.lastTabId
            ?.takeIf { candidateId ->
                candidateId != tab.id && strip.tabs.any { it.id == candidateId && !isStartPageUrl(it.url) }
            }
            ?: strip.tabs.lastOrNull { it.id != tab.id && !isStartPageUrl(it.url) }?.id
        val previousDialog = _state.value.jsDialog
        suggestionsJob?.cancel()
        closeExtensionPopup()
        pendingUrl = null
        pendingUrlTabId = null
        val isSecure = isBlank || tab.url.startsWith("https://", ignoreCase = true)
        _state.value = _state.value.copy(
            url = tab.url,
            title = tab.title,
            loadState = LoadState.IDLE,
            secure = isSecure,
            incognito = isTabPrivate,
            windowIncognito = engineProfile.isIncognito,
            canGoBack = engine?.canGoBack() ?: false,
            canGoForward = engine?.canGoForward() ?: false,
            scrollAtTop = tab.scrollY <= AT_TOP_SLOP_PX,
            jsDialog = null,
            contextMenu = null,
            searchSuggestions = emptyList(),
            tabs = strip.summaries(),
            activeTabId = tab.id,
            lastTabId = resolvedLastTabId,
            topBarColor = null,
            isFullscreen = false,
            findInPageVisible = false,
            findQuery = "",
            findActiveMatch = 0,
            findTotalMatches = 0,
            reloadPopupVisible = false,
            menuPopupVisible = false,
        )
        if (previousDialog != null) {
            runCatching { previousDialog.onDismiss() }
        }
        backdropBlurFlow.value = null
        suggestionsBackdropFlow.value = null
        if (!isBlank) {
            engine?.sampleChromeBackdrop()
        }
        refreshBookmarked()
    }

    private fun publishTabs() {
        val summaries = strip.summaries()
        val quickDialUrls = quickDial.value.map { it.url }
        val openHosts = (
            summaries.filterNot { engineProfile.isIncognito || it.isPrivate }.mapNotNull { extractFaviconHost(it.url) } +
                quickDialUrls.mapNotNull { extractFaviconHost(it) }
            ).toSet()
        val retainedFavicons = _state.value.favicons.filterKeys { it in openHosts }
        _state.value = _state.value.copy(
            tabs = summaries,
            activeTabId = strip.activeId,
            favicons = retainedFavicons,
        )
        loadFaviconsForTabs(summaries)
        val isPrivateContext = engineProfile.isIncognito || _state.value.incognito
        loadFaviconsForUrls(quickDialUrls, isPrivate = isPrivateContext)
    }

    fun addQuickDial(url: String, title: String) {
        val added = quickDialStore?.add(url, title) ?: return
        loadFaviconsForUrls(listOf(added.url), isPrivate = _state.value.incognito)
    }

    fun updateQuickDial(oldUrl: String, newUrl: String, newTitle: String) {
        val updated = quickDialStore?.update(oldUrl, newUrl, newTitle) ?: return
        loadFaviconsForUrls(listOf(updated.url), isPrivate = _state.value.incognito)
    }

    fun removeQuickDial(url: String) {
        quickDialStore?.remove(url)
    }

    private val inFlightFaviconKeys = mutableSetOf<String>()

    private fun loadFaviconsForUrls(urls: List<String>, isPrivate: Boolean) {
        val store = faviconStore ?: return
        if (urls.isEmpty() || isPrivate) return
        val gen = faviconGeneration
        viewModelScope.launch {
            for (url in urls) {
                val host = extractFaviconHost(url) ?: continue
                if (_state.value.favicons.containsKey(host) || !inFlightFaviconKeys.add(host)) continue
                try {
                    val bmp = store.loadFavicon(url, isPrivate = false)
                    if (bmp != null && gen == faviconGeneration && !engineProfile.isIncognito) {
                        _state.value = _state.value.copy(
                            favicons = _state.value.favicons + (host to bmp),
                        )
                    }
                } finally {
                    inFlightFaviconKeys.remove(host)
                }
            }
        }
    }

    private fun loadFaviconsForTabs(tabs: List<Tab>) {
        val store = faviconStore ?: return
        val gen = faviconGeneration
        viewModelScope.launch {
            val windowPrivate = engineProfile.isIncognito
            for (tab in tabs) {
                val tabPrivate = windowPrivate || tab.isPrivate
                if (tabPrivate) continue // Never leak private hosts into shared favicons state
                val host = extractFaviconHost(tab.url) ?: continue
                if (_state.value.favicons.containsKey(host) || !inFlightFaviconKeys.add(host)) continue
                try {
                    val bmp = store.loadFavicon(tab.url, isPrivate = false)
                    if (bmp != null && gen == faviconGeneration && !engineProfile.isIncognito) {
                        _state.value = _state.value.copy(
                            favicons = _state.value.favicons + (host to bmp),
                        )
                    }
                } finally {
                    inFlightFaviconKeys.remove(host)
                }
            }
        }
    }

    /** Called after restoring, when the state has to include the tab list. */
    private fun publishSession() = publishTabs()

    // -------------------------------------------------------------- bookmarks

    /**
     * The page the star acts on, when there is one. See
     * [ReadingUiState.canBookmark].
     */
    private val canBookmark: Boolean
        get() = _state.value.canBookmark

    /**
     * Record one finished page in history, unless it belongs to a private window.
     *
     * The profile gate is the same one session persistence uses, for the same
     * reason: history on disk is a durable record of what was read, and a
     * private window's promise is that nothing is kept. A private *bookmark*
     * would be the identical leak, so [toggleBookmark] refuses there too.
     *
     * [incognito] comes from the tab's listener rather than from the current
     * profile, so a callback arriving just after a profile switch cannot carry a
     * private page into the normal history.
     */
    private fun recordHistory(url: String, title: String, incognito: Boolean) {
        if (incognito) return
        historyStore?.record(url, title)
    }

    /** Whether the page on screen is in the bookmark list. */
    private fun refreshBookmarked() {
        val current = _state.value
        // A private window can never save, and showing a filled star for a page
        // that was bookmarked in a normal window would claim otherwise.
        val bookmarked = if (!current.isStartPage && !current.incognito) {
            // Asked of the store, which owns the one definition of "same page"
            // (normalised URL, no fragment). Comparing here as well would be a
            // second copy of that rule, free to drift.
            bookmarkStore?.isBookmarked(current.url) == true
        } else {
            false
        }
        if (bookmarked != current.isBookmarked) {
            _state.value = current.copy(isBookmarked = bookmarked)
        }
    }

    /**
     * Save the page on screen, or remove it when it is already saved.
     *
     * The menu stays open: the star is a state the user may want to change their
     * mind about in the same visit, and closing the sheet on a toggle would make
     * a second tap a navigation rather than an un-toggle.
     */
    fun toggleBookmark() {
        if (!canBookmark) return
        val current = _state.value
        val url = current.url
        bookmarkStore?.toggle(url, current.title)
        refreshBookmarked()
    }

    fun openLibrary(tab: LibraryTab = LibraryTab.BOOKMARKS) {
        _state.value = _state.value.copy(
            libraryTab = tab,
            chromeMode = ChromeMode.SUMMONED,
            tabsVisible = false,
            menuPopupVisible = false,
            reloadPopupVisible = false,
            settingsVisible = false,
            chromeCustomizerVisible = false,
            extensionsVisible = false,
        )
        if (tab == LibraryTab.DOWNLOADS) {
            refreshDownloads()
        }
    }

    fun closeLibrary() {
        if (_state.value.libraryTab != null) {
            _state.value = _state.value.copy(libraryTab = null)
        }
    }

    fun selectLibraryTab(tab: LibraryTab) {
        _state.value = _state.value.copy(libraryTab = tab)
        if (tab == LibraryTab.DOWNLOADS) {
            refreshDownloads()
        }
    }

    fun refreshDownloads() {
        viewModelScope.launch {
            downloadsStore?.refresh()
        }
    }

    fun removeDownload(id: Long) {
        viewModelScope.launch {
            downloadsStore?.remove(id)
        }
    }

    /** Open a saved page in a new tab and close the sheet. */
    fun openLibraryEntry(url: String) {
        closeLibrary()
        newTab(url, isPrivate = _state.value.incognito)
    }

    fun removeBookmark(url: String) {
        bookmarkStore?.remove(url)
        refreshBookmarked()
    }

    fun removeHistoryEntry(url: String) {
        historyStore?.remove(url)
    }

    fun clearHistory() {
        historyStore?.clear()
    }

    fun exportBookmarksHtml(): String = bookmarkStore?.exportHtml().orEmpty()

    fun importBookmarks(content: String): Int {
        val count = bookmarkStore?.importBookmarks(content) ?: 0
        if (count > 0) {
            _state.value = _state.value.copy(importedBookmarksCount = count)
        }
        return count
    }

    fun importBookmarksRaw(content: String): Int = bookmarkStore?.importBookmarks(content) ?: 0

    fun recordImportedBookmarksCount(count: Int) {
        if (count > 0) {
            _state.value = _state.value.copy(importedBookmarksCount = count)
        }
    }

    fun revokeSitePermission(origin: String, type: String) {
        sitePermissionStore?.revoke(origin, type)
        ClearGeckoRuntime.revokePermissionFromHost(origin)
    }

    fun clearAllSitePermissions() {
        sitePermissionStore?.clearAll()
        ClearGeckoRuntime.clearAllPermissions()
    }

    /** The neutral surface for this scheme. Never black. */
    private fun neutralFallback(): Int = if (isDarkTheme()) 0xFF141218.toInt() else 0xFFF7F2FA.toInt()

    /**
     * Whether the app is dark, whatever the system says.
     *
     * The app theme is a decision the user made, so it wins over the system
     * scheme. The chrome resolves the same thing the same way -- see
     * `resolveIsDark` -- and the two have to agree, because the engine's
     * background is what the chrome's frost is drawn against.
     */
    private fun isDarkTheme(): Boolean = when (_state.value.settings.appTheme) {
        dev.clearbrowser.core.data.AppTheme.SYSTEM -> systemDark
        dev.clearbrowser.core.data.AppTheme.DARK -> true
        dev.clearbrowser.core.data.AppTheme.LIGHT -> false
    }

    /**
     * Whether the Activity is currently in a dark system scheme.
     *
     * Read from the Activity rather than from the composition, because the
     * engine is built during the first composition and the composition's
     * answer arrives a frame later.
     */
    private fun Activity.isSystemDark(): Boolean =
        (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    override fun onCleared() {
        if (ClearGeckoRuntime.extensionPromptDelegate === registeredPromptDelegate) {
            ClearGeckoRuntime.extensionPromptDelegate = null
        }
        registeredPromptDelegate = null
        dismissPendingDialog()
        closeExtensionPopup()
        destroyAllEngines()
        sessionPersistExecutor.shutdown()
        super.onCleared()
    }

    /**
     * Deliberately does not take the Activity or the host.
     *
     * They are supplied to [attach] instead, so the ViewModel only ever holds
     * references to an Activity it was actually given, and can drop them when
     * that host goes away. Passing them through the constructor would pin the
     * first Activity for the ViewModel's whole life, including across a
     * configuration change.
     */
    class Factory(
        private val settingsStore: SettingsStore,
        private val sessionStore: SessionStore,
        private val historyStore: HistoryStore,
        private val bookmarkStore: BookmarkStore,
        private val downloadsStore: dev.clearbrowser.core.data.DownloadsStore? = null,
        private val sitePermissionStore: dev.clearbrowser.core.data.SitePermissionStore? = null,
        private val faviconStore: FaviconStore? = null,
        private val quickDialStore: dev.clearbrowser.core.data.QuickDialStore? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ReadingViewModel(
                null,
                settingsStore,
                sessionStore,
                null,
                historyStore,
                bookmarkStore,
                downloadsStore,
                sitePermissionStore = sitePermissionStore,
                faviconStore = faviconStore,
                quickDialStore = quickDialStore,
            ) as T
    }

    private companion object {
        const val FIREFOX_EXTENSION_STORE_URL = "https://addons.mozilla.org/android/"
        /**
         * The homepage this browser used to open, kept only so a session file
         * that still names it can be recognised and discarded. See
         * [isRetiredStartPage].
         */
        const val RETIRED_START_URL = "https://example.com"

        /**
         * Tolerance for accepting a restored scroll as landed. Exact equality is
         * too strict: the page settles a pixel or two short of the target.
         */
        const val SCROLL_STICK_SLOP = 8

        /** Rough viewport height, so a bottom-of-page scroll is not blocked. */
        const val VIEWPORT_ESTIMATE_PX = 1600
        const val SAMPLE_DELAY_MS = 120L

        /**
         * How long a finished load waits for its title before history is written
         * without one.
         *
         * `onPageFinished` and `onReceivedTitle` have no promised order. Long
         * enough that the usual late title wins, short enough that history is on
         * disk before the user has moved on to the next page.
         */
        const val TITLE_GRACE_MS = 300L

        /**
         * How long URL reports are coalesced.
         *
         * Long enough to swallow a burst of `pushState` calls from a single-page
         * app, short enough that the address bar still feels attached to the
         * page. Below roughly a frame the throttle saves nothing; well above it
         * the bar visibly lags behind a real navigation.
         */
        const val URL_COALESCE_MS = 150L

        /**
         * How close to the top still counts as "at the top".
         *
         * Small, so the inset does not flicker on a sub-pixel overscroll or a
         * trackpad's first few pixels, and large enough that rubber-banding at
         * the top does not release the inset and then reapply it.
         */
        const val AT_TOP_SLOP_PX = 24

        /**
         * Whether a restored URL is the homepage this browser no longer has.
         *
         * Releases before the placeholder homepage was removed wrote
         * `example.com` into the session file on every stop, so an upgrading
         * install would open it once more and then appear to be stuck with it.
         * One test against a fixed string is enough to retire the record; the
         * alternative is a versioned migration for a single constant.
         */
        fun isRetiredStartPage(url: String): Boolean =
            url.trimEnd('/').equals(RETIRED_START_URL, ignoreCase = true)
    }
}
