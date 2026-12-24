package dev.clearbrowser.feature.reading

import android.content.Context
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.clearbrowser.JsDialogHost
import dev.clearbrowser.R
import dev.clearbrowser.core.data.ChromePosition
import dev.clearbrowser.core.data.DownloadItem
import dev.clearbrowser.core.engine.LoadState
import dev.clearbrowser.core.engine.WebContainer
import dev.clearbrowser.core.theme.ClearBrowserTheme
import dev.clearbrowser.core.theme.chromeFadeSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The reading surface: web content edge to edge, with chrome that leaves.
 *
 * `ClearBrowserTheme` wraps the whole screen rather than just the chrome, which
 * is intentional. The sampled page colour should also reach sheets and menus,
 * so a menu feels like it belongs to the page you are on rather than to the app
 * you happen to be inside.
 */
@Composable
fun ReadingScreen(
    state: ReadingUiState,
    backdropBlur: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> = EmptyBackdropSampleFlow,
    suggestionsBackdrop: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> = EmptyBackdropSampleFlow,
    bookmarks: List<dev.clearbrowser.core.data.Bookmark>,
    history: List<dev.clearbrowser.core.data.HistoryEntry>,
    downloads: List<dev.clearbrowser.core.data.DownloadItem> = emptyList(),
    installedExtensions: List<dev.clearbrowser.core.engine.ExtensionInfo> = emptyList(),
    sitePermissions: List<dev.clearbrowser.core.data.SitePermission> = emptyList(),
    quickDial: List<dev.clearbrowser.core.data.QuickDialItem> = emptyList(),
    onAddQuickDial: (String, String) -> Unit = { _, _ -> },
    onUpdateQuickDial: (String, String, String) -> Unit = { _, _, _ -> },
    onRemoveQuickDial: (String) -> Unit = {},
    attachEngine: (ViewGroup) -> Unit,
    onSystemDarkChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit = {},
    onReload: () -> Unit,
    onStop: () -> Unit,
    onNavigate: (String) -> Unit,
    onCollapseOmnibox: () -> Unit,
    onMenu: () -> Unit,
    onOpenTabs: () -> Unit,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onNewPrivateTab: () -> Unit = {},
    onCloseTabs: () -> Unit,
    onToggleChrome: () -> Unit,
    onExpandOmnibox: () -> Unit,
    onChromeBounds: (android.graphics.RectF?) -> Unit,
    onSuggestionsBounds: (android.graphics.RectF?) -> Unit = {},
    onToggleBookmark: () -> Unit,
    onOpenLibrary: () -> Unit,
    onSelectLibraryTab: (LibraryTab) -> Unit,
    onOpenLibraryEntry: (String) -> Unit,
    onRemoveBookmark: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onCloseLibrary: () -> Unit,
    onDesktopSiteChange: (Boolean) -> Unit,
    onSearchEngineChange: (dev.clearbrowser.core.data.SearchEngine) -> Unit,
    onAutoHideChange: (Boolean) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onImmersiveChange: (Boolean) -> Unit,
    onIncognitoChange: (Boolean) -> Unit,
    onDismissJsDialog: (dev.clearbrowser.core.engine.JsDialog) -> Unit,
    onOmniboxQueryChange: (String) -> Unit = {},
    onAppThemeChange: (dev.clearbrowser.core.data.AppTheme) -> Unit = {},
    onWebThemeChange: (dev.clearbrowser.core.data.WebTheme) -> Unit = {},
    onOpenFindInPage: () -> Unit = {},
    onCloseFindInPage: () -> Unit = {},
    onFindQueryChange: (String) -> Unit = {},
    onFindNext: () -> Unit = {},
    onFindPrevious: () -> Unit = {},
    onCloseMenuPopup: () -> Unit = {},
    onToggleReloadPopup: () -> Unit = {},
    onDismissReloadPopup: () -> Unit = {},
    onHardReload: () -> Unit = {},
    onEmptyCacheAndReload: () -> Unit = {},
    onOpenBookmarks: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onOpenDownload: (dev.clearbrowser.core.data.DownloadItem) -> Unit = {},
    onRemoveDownload: (Long) -> Unit = {},
    onExportBookmarks: () -> Unit = {},
    onImportBookmarks: () -> Unit = {},
    onOpenExtensions: () -> Unit = {},
    onCloseExtensions: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onCloseSettings: () -> Unit = {},
    onClearBrowsingData: (Boolean, Boolean, Boolean) -> Unit = { _, _, _ -> },
    onRevokeSitePermission: (String, String) -> Unit = { _, _ -> },
    onClearAllSitePermissions: () -> Unit = {},
    isDefaultBrowser: Boolean = false,
    onRequestDefaultBrowser: () -> Unit = {},
    onOpenOnboarding: () -> Unit = {},
    onCompleteOnboarding: () -> Unit = {},
    onTextZoomChange: (Int) -> Unit = {},
    onChromeThemeChange: (dev.clearbrowser.core.data.ChromeTheme) -> Unit = {},
    onLiquidGlassBlurChange: (Int) -> Unit = {},
    onCompactChromeWidthChange: (Boolean) -> Unit = {},
    onMinimizedChromeStyleChange: (dev.clearbrowser.core.data.MinimizedChromeStyle) -> Unit = {},
    onSwipeUpForMenuChange: (Boolean) -> Unit = {},
    onOpenChromeCustomizer: () -> Unit = {},
    onCloseChromeCustomizer: () -> Unit = {},
    onChromeLayoutChange: (List<dev.clearbrowser.core.data.ChromeItem>) -> Unit = {},
    onQuickMenuLayoutsChange: (List<dev.clearbrowser.core.data.ChromeItem>, List<dev.clearbrowser.core.data.ChromeItem>) -> Unit = { _, _ -> },
    onResetChromeLayout: () -> Unit = {},
    onHideHandleChange: (Boolean) -> Unit = {},
    onPullToRefreshChange: (Boolean) -> Unit = {},
    onCanopyDownloadsChange: (Boolean) -> Unit = {},
    onHandlePositionRatioChange: (Float) -> Unit = {},
    onAutoAcceptAllPermissionsChange: (Boolean) -> Unit = {},
    onToggleAutoAcceptPermission: (String, Boolean) -> Unit = { _, _ -> },
    onSharePage: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onShareUrl: (String, String) -> Unit = { _, _ -> },
    onCopyUrl: (String) -> Unit = {},
    onCloseContextMenu: () -> Unit = {},
    onDownload: (String) -> Unit = {},
    onOpenUBlockDashboard: () -> Unit = {},
    onOpenExtensionStore: () -> Unit = {},
    onOpenExtensionPopup: (String) -> Unit = {},
    onOpenExtensionSettings: (String) -> Unit = {},
    onUninstallExtension: (String) -> Unit = {},
    onCloseExtensionPopup: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (state.settings.appTheme) {
        dev.clearbrowser.core.data.AppTheme.SYSTEM -> systemDark
        dev.clearbrowser.core.data.AppTheme.DARK -> true
        dev.clearbrowser.core.data.AppTheme.LIGHT -> false
    }
    // The *system* scheme, not the app's effective darkness: the app theme
    // decides the rest, and the ViewModel resolves the two the same way the
    // chrome does.
    LaunchedEffect(systemDark) { onSystemDarkChange(systemDark) }

    // The status bar height, used to place web content below the status bar.
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val coroutineScope = rememberCoroutineScope()
    val pullOffsetAnim = remember { Animatable(0f) }
    var isRefreshing by remember { mutableStateOf(false) }
    val hasHapticTriggered = remember { booleanArrayOf(false) }
    val density = LocalDensity.current
    val view = LocalView.current
    val snapJobHolder = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    val refreshJobHolder = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }

    val triggerThresholdPx = remember(density) { with(density) { 72.dp.toPx() } }
    val restingLoadingHeightPx = remember(density) { with(density) { 48.dp.toPx() } }
    val currentLoadState by rememberUpdatedState(state.loadState)
    val currentOnReload by rememberUpdatedState(onReload)

    val handlePullProgress: (Float, Float) -> Unit = { offsetPx, thresholdPx ->
        if (!isRefreshing) {
            snapJobHolder[0]?.cancel()
            snapJobHolder[0] = coroutineScope.launch {
                pullOffsetAnim.snapTo(offsetPx.coerceAtLeast(0f))
            }
            if (offsetPx >= thresholdPx) {
                if (!hasHapticTriggered[0]) {
                    hasHapticTriggered[0] = true
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            } else {
                hasHapticTriggered[0] = false
            }
        }
    }

    val handlePullRelease: (Boolean) -> Unit = { triggered ->
        hasHapticTriggered[0] = false
        snapJobHolder[0]?.cancel()
        if (triggered && !isRefreshing) {
            refreshJobHolder[0]?.cancel()
            isRefreshing = true
            val confirmHaptic = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.VIRTUAL_KEY
            }
            view.performHapticFeedback(confirmHaptic)
            refreshJobHolder[0] = coroutineScope.launch {
                try {
                    pullOffsetAnim.animateTo(
                        targetValue = restingLoadingHeightPx,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                    val start = SystemClock.uptimeMillis()
                    currentOnReload()

                    while (currentLoadState == LoadState.LOADING || (SystemClock.uptimeMillis() - start < 400L)) {
                        delay(50L)
                        if (SystemClock.uptimeMillis() - start > 3500L) break
                    }

                    pullOffsetAnim.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                } finally {
                    isRefreshing = false
                }
            }
        } else if (!isRefreshing) {
            refreshJobHolder[0]?.cancel()
            refreshJobHolder[0] = coroutineScope.launch {
                pullOffsetAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
        }
    }

    LaunchedEffect(state.activeTabId, state.isFullscreen, state.isStartPage) {
        snapJobHolder[0]?.cancel()
        refreshJobHolder[0]?.cancel()
        isRefreshing = false
        pullOffsetAnim.snapTo(0f)
    }

    val activeDownloads = remember(downloads) {
        downloads.filter {
            it.status == android.app.DownloadManager.STATUS_RUNNING ||
                it.status == android.app.DownloadManager.STATUS_PENDING
        }
    }

    ClearBrowserTheme(
        isDark = isDark,
        dynamicColor = state.settings.dynamicColor,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
            // Web content starts directly below the status bar, placed safely out of the
            // phone's notch and status bar area (or full screen in HTML5 fullscreen video mode).
            // When pulling down to refresh, the content shifts down in tandem with the canopy.
            AndroidView(
                factory = { context ->
                    WebContainer(context).apply {
                        pullToRefreshEnabled = state.settings.pullToRefresh && !state.isStartPage && !state.isFullscreen
                        isAtTopProvider = { state.scrollAtTop && !isRefreshing && !state.isLoading }
                        onPullProgress = handlePullProgress
                        onPullRelease = handlePullRelease
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = if (state.isFullscreen) 0.dp else statusBarTop)
                    .offset {
                        val y = if (state.isFullscreen) 0 else pullOffsetAnim.value.roundToInt().coerceAtLeast(0)
                        IntOffset(0, y)
                    }
                    .testTag("web-content"),
                update = { holder ->
                    attachEngine(holder)
                    holder.pullToRefreshEnabled = state.settings.pullToRefresh && !state.isStartPage && !state.isFullscreen
                    holder.isAtTopProvider = { state.scrollAtTop && !isRefreshing && !state.isLoading }
                    holder.onPullProgress = handlePullProgress
                    holder.onPullRelease = handlePullRelease
                },
            )

            // Top status bar strip & expanding pull-to-refresh canopy:
            // Isolated in its own composable so pull animation frames do not trigger root screen recomposition.
            if (!state.isFullscreen) {
                PullToRefreshCanopy(
                    pullOffsetAnim = pullOffsetAnim,
                    statusBarTop = statusBarTop,
                    isStartPage = state.isStartPage,
                    topBarColor = state.topBarColor,
                    isTopBarLight = state.isTopBarLight,
                    isRefreshing = isRefreshing,
                    restingLoadingHeightPx = restingLoadingHeightPx,
                    triggerThresholdPx = triggerThresholdPx,
                    canopyDownloads = state.settings.canopyDownloads,
                    activeDownloads = activeDownloads,
                    onOpenDownloads = onOpenDownloads,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            // No scrim over the top of the page any more. The engine insets its
            // content below the status bar, so the strip is the page's own flat
            // colour rather than a live page header, and the status bar icons are
            // chosen to contrast with it. A gradient on top of that would darken
            // a colour that is already correct and reintroduce the "band" the
            // inset exists to remove.

            // The start page is an overlay rather than a replacement, because
            // the WebView has to stay in the tree: detaching it would take the
            // engine's view out of the hierarchy it was handed, and this
            // composition would have to rebuild the whole engine to get it back.
            // Nothing is hidden by covering it -- the engine has no page loaded
            // at this point, which is exactly what makes this the start page.
            if (!state.isFullscreen) {
                AnimatedVisibility(
                    visible = state.isStartPage,
                    enter = fadeIn(chromeFadeSpec()),
                    exit = fadeOut(chromeFadeSpec()),
                ) {
                    val lastTab = remember(state.lastTabId, state.tabs) {
                        state.lastTabId?.let { id ->
                            state.tabs.firstOrNull { it.id == id && !isStartPageUrl(it.url) }
                        }
                    }
                    StartPage(
                        incognito = state.incognito,
                        quickDial = quickDial,
                        recentHistory = if (state.incognito) emptyList() else history,
                        favicons = state.favicons,
                        lastTab = lastTab,
                        onNavigate = onNavigate,
                        onReturnToLastTab = { lastTab?.let { onSelectTab(it.id) } },
                        onAddQuickDial = onAddQuickDial,
                        onUpdateQuickDial = onUpdateQuickDial,
                        onRemoveQuickDial = onRemoveQuickDial,
                        onOpenBookmarks = onOpenBookmarks,
                        onOpenHistory = onOpenHistory,
                        onOpenDownloads = onOpenDownloads,
                        onNewPrivateTab = onNewPrivateTab,
                    )
                }
            }

            val showScrim = (state.chromeMode == ChromeMode.EXPANDED || state.menuPopupVisible || state.reloadPopupVisible) && !state.isFullscreen
            val targetScrimAlpha = when {
                !showScrim -> 0f
                state.chromeMode == ChromeMode.EXPANDED -> 0.28f
                else -> 0.16f
            }
            val scrimAlpha by animateFloatAsState(
                targetValue = targetScrimAlpha,
                animationSpec = tween(durationMillis = 250),
                label = "overlay-scrim-alpha",
            )
            if (showScrim || scrimAlpha > 0.005f) {
                val scrimColor = MaterialTheme.colorScheme.scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(scrimColor.copy(alpha = scrimAlpha))
                        .then(
                            if (showScrim) {
                                Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = {
                                        when {
                                            state.menuPopupVisible -> onCloseMenuPopup()
                                            state.reloadPopupVisible -> onDismissReloadPopup()
                                            else -> onCollapseOmnibox()
                                        }
                                    },
                                )
                            } else {
                                Modifier
                            },
                        ),
                )
            }

            if (!state.isFullscreen) {
                ChromeSurface(
                    state = state,
                    backdropBlur = backdropBlur,
                    suggestionsBackdrop = suggestionsBackdrop,
                    onBack = onBack,
                    onForward = onForward,
                    onReload = onReload,
                    onStop = onStop,
                    onMenu = onMenu,
                    onOpenTabs = onOpenTabs,
                    onNewTab = onNewTab,
                    onExpandOmnibox = onExpandOmnibox,
                    onNavigate = onNavigate,
                    onCollapseOmnibox = onCollapseOmnibox,
                    onReveal = onToggleChrome,
                    onBoundsChanged = onChromeBounds,
                    onSuggestionsBoundsChanged = onSuggestionsBounds,
                    onQueryChange = onOmniboxQueryChange,
                    onDismissMenuPopup = onCloseMenuPopup,
                    onToggleReloadPopup = onToggleReloadPopup,
                    onDismissReloadPopup = onDismissReloadPopup,
                    onHardReload = onHardReload,
                    onEmptyCacheAndReload = onEmptyCacheAndReload,
                    onBookmarks = onOpenBookmarks,
                    onHistory = onOpenHistory,
                    onDownloads = onOpenDownloads,
                    onExtensions = onOpenExtensions,
                    onFindInPage = onOpenFindInPage,
                    onSharePage = onSharePage,
                    onCopyLink = onCopyLink,
                    onSettings = onOpenSettings,
                    onOpenCustomizer = onOpenChromeCustomizer,
                    onToggleBookmark = onToggleBookmark,
                    onToggleChrome = onToggleChrome,
                    onHandlePositionRatioChange = onHandlePositionRatioChange,
                    // The bottom edge is the whole design: the thumb should not have
                    // to reach past the content to find the controls.
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            if (state.findInPageVisible && !state.isFullscreen) {
                FindInPageBar(
                    query = state.findQuery,
                    activeMatch = state.findActiveMatch,
                    totalMatches = state.findTotalMatches,
                    onQueryChange = onFindQueryChange,
                    onNext = onFindNext,
                    onPrevious = onFindPrevious,
                    onClose = onCloseFindInPage,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = statusBarTop),
                )
            }

            // Inside the theme on purpose. Composed outside it, a dialog would
            // silently fall back to the neutral palette and appear to belong to
            // a different app than the page behind it.
            state.jsDialog?.let { dialog ->
                JsDialogHost(
                    dialog = dialog,
                    onDismiss = { onDismissJsDialog(dialog) },
                )
            }

            // Closing the sheet is a state change, not a dismissal, because
            // `tabsVisible` also gates the auto-hide rules and the back gesture.
            // The sheet is only ever composed while that flag is set, so it
            // cannot reappear over a page once dismissed.
            if (state.tabsVisible) {
                TabsSheet(
                    tabs = state.tabs,
                    activeTabId = state.activeTabId,
                    onSelect = onSelectTab,
                    onClose = onCloseTab,
                    onNewTab = onNewTab,
                    onNewPrivateTab = onNewPrivateTab,
                    onDismiss = onCloseTabs,
                    favicons = state.favicons,
                )
            }

            if (state.settingsVisible) {
                SettingsSheet(
                    state = state,
                    desktopSiteEnabled = state.desktopSite,
                    onDismiss = onCloseSettings,
                    onSearchEngineChange = onSearchEngineChange,
                    onAutoHideChange = onAutoHideChange,
                    onDynamicColorChange = onDynamicColorChange,
                    onDesktopSiteChange = onDesktopSiteChange,
                    onImmersiveChange = onImmersiveChange,
                    onIncognitoChange = onIncognitoChange,
                    onAppThemeChange = onAppThemeChange,
                    onWebThemeChange = onWebThemeChange,
                    onTextZoomChange = onTextZoomChange,
                    onChromeThemeChange = onChromeThemeChange,
                    onLiquidGlassBlurChange = onLiquidGlassBlurChange,
                    onCompactChromeWidthChange = onCompactChromeWidthChange,
                    onMinimizedChromeStyleChange = onMinimizedChromeStyleChange,
                    onSwipeUpForMenuChange = onSwipeUpForMenuChange,
                    onOpenChromeCustomizer = onOpenChromeCustomizer,
                    onHideHandleChange = onHideHandleChange,
                    onPullToRefreshChange = onPullToRefreshChange,
                    onCanopyDownloadsChange = onCanopyDownloadsChange,
                    onClearBrowsingData = onClearBrowsingData,
                    sitePermissions = sitePermissions,
                    onRevokeSitePermission = onRevokeSitePermission,
                    onClearAllSitePermissions = onClearAllSitePermissions,
                    onAutoAcceptAllPermissionsChange = onAutoAcceptAllPermissionsChange,
                    onToggleAutoAcceptPermission = onToggleAutoAcceptPermission,
                    isDefaultBrowser = isDefaultBrowser,
                    onRequestDefaultBrowser = onRequestDefaultBrowser,
                    onOpenOnboarding = onOpenOnboarding,
                )
            }

            if (state.extensionsVisible) {
                ExtensionsSheet(
                    extensions = installedExtensions,
                    onDismiss = onCloseExtensions,
                    onOpenPopup = onOpenExtensionPopup,
                    onOpenSettings = onOpenExtensionSettings,
                    onUninstall = onUninstallExtension,
                    onOpenExtensionStore = onOpenExtensionStore,
                )
            }

            state.extensionPopup?.let { popup ->
                ExtensionPopupSheet(
                    popup = popup,
                    onDismiss = onCloseExtensionPopup,
                )
            }

            state.contextMenu?.let { menuInfo ->
                ContextMenuSheet(
                    info = menuInfo,
                    onDismiss = onCloseContextMenu,
                    onOpenNewTab = { url ->
                        onNewTab()
                        onNavigate(url)
                    },
                    onCopyLink = { url ->
                        onCopyUrl(url)
                    },
                    onShareLink = { url ->
                        onShareUrl(url, menuInfo.title.orEmpty())
                    },
                    onDownload = onDownload,
                )
            }

            // Same rule as the switcher and the menu: the sheet is composed only
            // while its flag is set, so it cannot reappear over a page once the
            // user has moved on. The menu and the library are mutually exclusive:
            // [onOpenLibrary] closes the menu as it opens this one.
            state.libraryTab?.let { tab ->
                LibrarySheet(
                    tab = tab,
                    bookmarks = bookmarks,
                    history = history,
                    downloads = downloads,
                    onSelectTab = onSelectLibraryTab,
                    onOpen = onOpenLibraryEntry,
                    onRemoveBookmark = onRemoveBookmark,
                    onRemoveHistory = onRemoveHistory,
                    onClearHistory = onClearHistory,
                    onOpenDownload = onOpenDownload,
                    onRemoveDownload = onRemoveDownload,
                    onExportBookmarks = onExportBookmarks,
                    onImportBookmarks = onImportBookmarks,
                    onDismiss = onCloseLibrary,
                )
            }

            if (state.chromeCustomizerVisible) {
                ChromeCustomizerOverlay(
                    chromeLayout = state.settings.chromeLayout,
                    quickMenuGridLayout = state.settings.quickMenuGridLayout,
                    quickMenuListLayout = state.settings.quickMenuListLayout,
                    chromeTheme = state.settings.chromeTheme,
                    appTheme = state.settings.appTheme,
                    compactChromeWidth = state.settings.compactChromeWidth,
                    swipeUpForMenu = state.settings.swipeUpForMenu,
                    tabCount = state.tabs.size,
                    onLayoutChange = onChromeLayoutChange,
                    onQuickMenuLayoutsChange = onQuickMenuLayoutsChange,
                    onCompactWidthChange = onCompactChromeWidthChange,
                    onReset = onResetChromeLayout,
                    onDismiss = onCloseChromeCustomizer,
                )
            }

            val showOnboarding = !state.settings.onboardingCompleted || state.onboardingVisible
            if (showOnboarding) {
                dev.clearbrowser.feature.onboarding.OnboardingScreen(
                    settings = state.settings,
                    isDefaultBrowser = isDefaultBrowser,
                    importedBookmarksCount = state.importedBookmarksCount,
                    onSearchEngineChange = onSearchEngineChange,
                    onAppThemeChange = onAppThemeChange,
                    onChromeThemeChange = onChromeThemeChange,
                    onHideHandleChange = onHideHandleChange,
                    onRequestDefaultBrowser = onRequestDefaultBrowser,
                    onImportBookmarks = onImportBookmarks,
                    onFinish = onCompleteOnboarding,
                )
            }
        }
    }
}

@Composable
private fun CanopyDownloadBar(
    download: DownloadItem,
    isTopBarLight: Boolean,
    modifier: Modifier = Modifier,
) {
    val progress = if (download.totalSizeBytes > 0) {
        (download.downloadedBytes.toFloat() / download.totalSizeBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    val animatedProgress by animateFloatAsState(
        targetValue = progress ?: 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "canopy_download_progress",
    )

    val trackColor = if (isTopBarLight) {
        Color.Black.copy(alpha = 0.12f)
    } else {
        Color.White.copy(alpha = 0.15f)
    }

    val indicatorColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.5.dp)
            .background(trackColor),
    ) {
        if (progress != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animatedProgress)
                    .fillMaxHeight()
                    .background(indicatorColor),
            )
        } else {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxSize(),
                color = indicatorColor,
                trackColor = trackColor,
            )
        }
    }
}

@Composable
private fun PullToRefreshCanopy(
    pullOffsetAnim: Animatable<Float, *>,
    statusBarTop: androidx.compose.ui.unit.Dp,
    isStartPage: Boolean,
    topBarColor: Int?,
    isTopBarLight: Boolean,
    isRefreshing: Boolean,
    restingLoadingHeightPx: Float,
    triggerThresholdPx: Float,
    canopyDownloads: Boolean,
    activeDownloads: List<DownloadItem>,
    onOpenDownloads: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentPullOffset = pullOffsetAnim.value.coerceAtLeast(0f)
    val density = LocalDensity.current
    val pullOffsetDp = with(density) { currentPullOffset.toDp() }
    val canopyHeight = (statusBarTop + pullOffsetDp).coerceAtLeast(0.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(canopyHeight)
            .background(
                if (!isStartPage && topBarColor != null) {
                    Color(topBarColor)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            ),
    ) {
        if (currentPullOffset > 4f) {
            val contentColor = if (!isStartPage && topBarColor != null) {
                if (isTopBarLight) Color(0xFF1E1E1E) else Color(0xFFF2F2F2)
            } else {
                MaterialTheme.colorScheme.onSurface
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(pullOffsetDp)
                    .align(Alignment.BottomCenter),
                contentAlignment = Alignment.Center,
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                alpha = (currentPullOffset / restingLoadingHeightPx).coerceIn(0f, 1f)
                            },
                        color = contentColor,
                        strokeWidth = 2.5.dp,
                    )
                } else {
                    val progress = (currentPullOffset / triggerThresholdPx).coerceIn(0f, 1f)
                    val rotation = progress * 180f
                    val scale = 0.6f + (progress * 0.4f)
                    val alpha = (progress * 1.5f).coerceIn(0.2f, 1f)

                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.chrome_reload),
                        tint = contentColor.copy(alpha = alpha),
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer {
                                rotationZ = rotation
                                scaleX = scale
                                scaleY = scale
                            },
                    )
                }
            }
        }

        if (canopyDownloads && activeDownloads.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onOpenDownloads,
                    ),
            ) {
                activeDownloads.forEach { download ->
                    androidx.compose.runtime.key(download.id) {
                        CanopyDownloadBar(
                            download = download,
                            isTopBarLight = isTopBarLight,
                        )
                    }
                }
            }
        }
    }
}
