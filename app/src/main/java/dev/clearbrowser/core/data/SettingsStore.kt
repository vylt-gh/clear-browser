package dev.clearbrowser.core.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the bottom bar sits horizontally.
 *
 * Centre is the obvious default, and it is also the one that covers the most
 * page. A floating "contact support" bubble, a cookie banner's accept button, or
 * a site's own bottom bar all tend to live in the middle of the lower screen,
 * because that is where a thumb reaches and where designers put the thing they
 * most want pressed. Docking the bar to one side moves it off that target.
 *
 * Left and right are not symmetric in practice: on most phones the right edge is
 * the one held by the right hand, so RIGHT is the more common choice for
 * reachability, and the settings control offers both rather than assuming.
 */
enum class ChromePosition {
    /** Docked to the leading edge, taking only the width it needs. */
    LEFT,

    /** Centred, spanning most of the width. The default. */
    CENTER,

    /** Docked to the trailing edge. */
    RIGHT,
}

/** Preferred theme for Clear Browser interface and chrome. */
enum class AppTheme {
    SYSTEM,
    DARK,
    LIGHT,
}

/** Preferred theme for web content (prefers-color-scheme). */
enum class WebTheme {
    SYSTEM,
    DARK,
    LIGHT,
}

data class BrowserSettings(
    /** Hide the chrome when scrolling down, reveal on scroll up or tap. */
    val autoHideChrome: Boolean = true,

    /** Hide the system status/navigation bars as well as our chrome. */
    val immersiveMode: Boolean = false,

    /**
     * Horizontal placement of the bottom bar.
     *
     * Defaults to [ChromePosition.CENTER] for the same reason the pill was
     * centred to begin with: it is the least surprising, and it puts the address
     * bar under the strongest part of the thumb arc. Moving it aside is an
     * explicit choice, made to get out of a page's way.
     */
    val chromePosition: ChromePosition = ChromePosition.CENTER,

    /** Honour the wallpaper-derived Material palette as the base under the page colour. */
    val dynamicColor: Boolean = true,

    /**
     * Where a typed word goes when it is not a host.
     *
     * Defaults to [SearchEngine.DUCKDUCKGO]. This is the one setting that decides who
     * sees every question the user did not want to type into a search box, so
     * it is a choice rather than a hidden default, and the menu says which one
     * is in force.
     */
    val searchEngine: SearchEngine = SearchEngine.DUCKDUCKGO,

    /** Preferred color scheme for the browser interface and chrome. */
    val appTheme: AppTheme = AppTheme.SYSTEM,

    /** Preferred color scheme for websites (prefers-color-scheme). */
    val webTheme: WebTheme = WebTheme.SYSTEM,

    /** Text scaling zoom percentage (e.g. 80, 100, 125, 150). */
    val textZoom: Int = 100,

    /** Horizontal placement ratio of the minimized handle (0f = far left, 1f = far right). */
    val handlePositionRatio: Float = 0.5f,

    /** Visual styling theme for the browser chrome (Clear, Acrylic, Material). */
    val chromeTheme: ChromeTheme = ChromeTheme.CLEAR,

    /** Optical blur strength percentage (0..100) for the Liquid Glass theme. */
    val liquidGlassBlur: Int = SettingsStore.DEFAULT_LIQUID_GLASS_BLUR,

    /** Ordered items displayed in the bottom chrome bar; omitted actions live in the Quick menu. */
    val chromeLayout: List<ChromeItem> = ChromeItem.DEFAULT_LAYOUT,

    /** Preferred ordered items for the Quick menu circular pill grid. */
    val quickMenuGridLayout: List<ChromeItem> = ChromeItem.DEFAULT_QUICK_MENU_GRID,

    /** Preferred ordered items for the Quick menu single-line row list. */
    val quickMenuListLayout: List<ChromeItem> = ChromeItem.DEFAULT_QUICK_MENU_LIST,

    /** Shrink the navigation bar to the minimum width needed for its buttons and domain. */
    val compactChromeWidth: Boolean = false,

    /** Appearance of the collapsed chrome when reading (orb handle vs Safari-style mini URL pill). */
    val minimizedChromeStyle: MinimizedChromeStyle = MinimizedChromeStyle.HANDLE,

    /** Whether swiping up on the bottom chrome bar opens the quick menu instead of the three-dots button. */
    val swipeUpForMenu: Boolean = false,

    /** Whether to completely hide the collapsed handle when reading. */
    val hideHandle: Boolean = false,

    /** Pull down from the top of the page to refresh. */
    val pullToRefresh: Boolean = true,

    /** Show in-progress download bars on the canopy at the top of the screen. */
    val canopyDownloads: Boolean = true,

    /** Whether to auto-accept all site permission requests without prompting. */
    val autoAcceptAllPermissions: Boolean = false,

    /** Set of permission category keys ("location", "notifications", "storage", "media", "features", etc.) to automatically accept. */
    val autoAcceptPermissions: Set<String> = emptySet(),

    /** Whether the first-launch onboarding walkthrough has been completed or dismissed. */
    val onboardingCompleted: Boolean = false,
) {
}

/**
 * Small preference-backed settings holder.
 *
 * A [MutableStateFlow] rather than a one-shot read, so that flipping a switch
 * recomposes the theme immediately rather than on the next launch.
 */
class SettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("clear_browser", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(read())
    val state: StateFlow<BrowserSettings> = _state.asStateFlow()

    private val lock = Any()

    fun setAutoHideChrome(enabled: Boolean) = update { it.copy(autoHideChrome = enabled) }

    fun setImmersiveMode(enabled: Boolean) = update { it.copy(immersiveMode = enabled) }

    fun setChromePosition(position: ChromePosition) =
        update {
            val ratio = when (position) {
                ChromePosition.LEFT -> 0f
                ChromePosition.CENTER -> 0.5f
                ChromePosition.RIGHT -> 1f
            }
            it.copy(chromePosition = position, handlePositionRatio = ratio)
        }

    fun setHandlePositionRatio(ratio: Float) =
        update {
            val safe = if (ratio.isFinite()) ratio.coerceIn(0f, 1f) else 0.5f
            it.copy(handlePositionRatio = safe)
        }

    fun setDynamicColor(enabled: Boolean) = update { it.copy(dynamicColor = enabled) }

    fun setSearchEngine(engine: SearchEngine) = update { it.copy(searchEngine = engine) }

    fun setAppTheme(theme: AppTheme) = update { it.copy(appTheme = theme) }

    fun setWebTheme(theme: WebTheme) = update { it.copy(webTheme = theme) }

    fun setTextZoom(zoom: Int) = update { it.copy(textZoom = zoom.coerceIn(MIN_TEXT_ZOOM, MAX_TEXT_ZOOM)) }

    fun setChromeTheme(theme: ChromeTheme) = update { it.copy(chromeTheme = theme) }

    fun setLiquidGlassBlur(amount: Int) = update {
        it.copy(liquidGlassBlur = amount.coerceIn(MIN_LIQUID_GLASS_BLUR, MAX_LIQUID_GLASS_BLUR))
    }

    fun setChromeLayout(items: List<ChromeItem>) = update {
        it.copy(chromeLayout = ChromeItem.sanitizeLayout(items))
    }

    fun setQuickMenuLayouts(grid: List<ChromeItem>, list: List<ChromeItem>) = update {
        val (cleanGrid, cleanList) = ChromeItem.sanitizeQuickMenuLayouts(grid, list)
        it.copy(
            quickMenuGridLayout = cleanGrid,
            quickMenuListLayout = cleanList,
        )
    }

    fun resetChromeLayout() = update {
        it.copy(
            chromeLayout = ChromeItem.DEFAULT_LAYOUT,
            quickMenuGridLayout = ChromeItem.DEFAULT_QUICK_MENU_GRID,
            quickMenuListLayout = ChromeItem.DEFAULT_QUICK_MENU_LIST,
        )
    }

    fun setCompactChromeWidth(enabled: Boolean) = update {
        it.copy(compactChromeWidth = enabled)
    }

    fun setMinimizedChromeStyle(style: MinimizedChromeStyle) = update {
        it.copy(minimizedChromeStyle = style)
    }

    fun setSwipeUpForMenu(enabled: Boolean) = update {
        it.copy(swipeUpForMenu = enabled)
    }

    fun setHideHandle(enabled: Boolean) = update { it.copy(hideHandle = enabled) }

    fun setPullToRefresh(enabled: Boolean) = update { it.copy(pullToRefresh = enabled) }

    fun setCanopyDownloads(enabled: Boolean) = update { it.copy(canopyDownloads = enabled) }

    fun setAutoAcceptAllPermissions(enabled: Boolean) = update { it.copy(autoAcceptAllPermissions = enabled) }

    fun setAutoAcceptPermissions(permissions: Set<String>) =
        update { it.copy(autoAcceptPermissions = permissions.toSet()) }

    fun setAutoAcceptPermission(permissionKey: String, enabled: Boolean) = update {
        val current = it.autoAcceptPermissions.toMutableSet()
        if (enabled) current.add(permissionKey) else current.remove(permissionKey)
        it.copy(autoAcceptPermissions = current.toSet())
    }

    fun setOnboardingCompleted(completed: Boolean = true) =
        update { it.copy(onboardingCompleted = completed) }

    private inline fun update(transform: (BrowserSettings) -> BrowserSettings) {
        synchronized(lock) {
            val prev = _state.value
            val next = transform(prev)
            if (next == prev) return
            _state.value = next
            val editor = prefs.edit()
            if (next.autoHideChrome != prev.autoHideChrome) editor.putBoolean(KEY_AUTO_HIDE, next.autoHideChrome)
            if (next.immersiveMode != prev.immersiveMode) editor.putBoolean(KEY_IMMERSIVE, next.immersiveMode)
            if (next.chromePosition != prev.chromePosition) editor.putString(KEY_POSITION, next.chromePosition.name)
            if (next.handlePositionRatio != prev.handlePositionRatio) editor.putFloat(KEY_HANDLE_POSITION_RATIO, next.handlePositionRatio)
            if (next.dynamicColor != prev.dynamicColor) editor.putBoolean(KEY_DYNAMIC, next.dynamicColor)
            if (next.searchEngine != prev.searchEngine) editor.putString(KEY_SEARCH_ENGINE, next.searchEngine.name)
            if (next.appTheme != prev.appTheme) editor.putString(KEY_APP_THEME, next.appTheme.name)
            if (next.webTheme != prev.webTheme) editor.putString(KEY_WEB_THEME, next.webTheme.name)
            if (next.textZoom != prev.textZoom) editor.putInt(KEY_TEXT_ZOOM, next.textZoom)
            if (next.chromeTheme != prev.chromeTheme) editor.putString(KEY_CHROME_THEME, next.chromeTheme.name)
            if (next.liquidGlassBlur != prev.liquidGlassBlur) editor.putInt(KEY_LIQUID_GLASS_BLUR, next.liquidGlassBlur)
            if (next.chromeLayout != prev.chromeLayout) {
                editor.putString(KEY_CHROME_LAYOUT, ChromeItem.encodeLayout(next.chromeLayout))
            }
            if (next.quickMenuGridLayout != prev.quickMenuGridLayout) {
                editor.putString(KEY_QUICK_MENU_GRID, ChromeItem.encodeItemList(next.quickMenuGridLayout))
            }
            if (next.quickMenuListLayout != prev.quickMenuListLayout) {
                editor.putString(KEY_QUICK_MENU_LIST, ChromeItem.encodeItemList(next.quickMenuListLayout))
            }
            if (next.compactChromeWidth != prev.compactChromeWidth) {
                editor.putBoolean(KEY_COMPACT_CHROME_WIDTH, next.compactChromeWidth)
            }
            if (next.minimizedChromeStyle != prev.minimizedChromeStyle) {
                editor.putString(KEY_MINIMIZED_CHROME_STYLE, next.minimizedChromeStyle.name)
            }
            if (next.swipeUpForMenu != prev.swipeUpForMenu) {
                editor.putBoolean(KEY_SWIPE_UP_FOR_MENU, next.swipeUpForMenu)
            }
            if (next.hideHandle != prev.hideHandle) editor.putBoolean(KEY_HIDE_HANDLE, next.hideHandle)
            if (next.pullToRefresh != prev.pullToRefresh) editor.putBoolean(KEY_PULL_TO_REFRESH, next.pullToRefresh)
            if (next.canopyDownloads != prev.canopyDownloads) editor.putBoolean(KEY_CANOPY_DOWNLOADS, next.canopyDownloads)
            if (next.autoAcceptAllPermissions != prev.autoAcceptAllPermissions) {
                editor.putBoolean(KEY_AUTO_ACCEPT_ALL_PERMISSIONS, next.autoAcceptAllPermissions)
            }
            if (next.autoAcceptPermissions != prev.autoAcceptPermissions) {
                editor.putStringSet(KEY_AUTO_ACCEPT_PERMISSIONS, next.autoAcceptPermissions.toSet())
            }
            if (next.onboardingCompleted != prev.onboardingCompleted) {
                editor.putBoolean(KEY_ONBOARDING_COMPLETED, next.onboardingCompleted)
            }
            editor.apply()
        }
    }

    private fun read(): BrowserSettings {
        val rawRatio = prefs.getFloat(KEY_HANDLE_POSITION_RATIO, 0.5f)
        val safeRatio = if (rawRatio.isFinite()) rawRatio.coerceIn(0f, 1f) else 0.5f
        val (quickMenuGrid, quickMenuList) = ChromeItem.sanitizeQuickMenuLayouts(
            grid = ChromeItem.decodeItemList(prefs.getString(KEY_QUICK_MENU_GRID, null), ChromeItem.DEFAULT_QUICK_MENU_GRID),
            list = ChromeItem.decodeItemList(prefs.getString(KEY_QUICK_MENU_LIST, null), ChromeItem.DEFAULT_QUICK_MENU_LIST),
        )
        return BrowserSettings(
            autoHideChrome = prefs.getBoolean(KEY_AUTO_HIDE, true),
            immersiveMode = prefs.getBoolean(KEY_IMMERSIVE, false),
            chromePosition = prefs.getString(KEY_POSITION, null)
                ?.let { runCatching { ChromePosition.valueOf(it) }.getOrNull() }
                ?: ChromePosition.CENTER,
            handlePositionRatio = safeRatio,
            dynamicColor = prefs.getBoolean(KEY_DYNAMIC, true),
            searchEngine = prefs.getString(KEY_SEARCH_ENGINE, null)
                ?.let { runCatching { SearchEngine.valueOf(it) }.getOrNull() }
                ?: SearchEngine.DUCKDUCKGO,
            appTheme = prefs.getString(KEY_APP_THEME, null)
                ?.let { runCatching { AppTheme.valueOf(it) }.getOrNull() }
                ?: AppTheme.SYSTEM,
            webTheme = prefs.getString(KEY_WEB_THEME, null)
                ?.let { runCatching { WebTheme.valueOf(it) }.getOrNull() }
                ?: WebTheme.SYSTEM,
            textZoom = prefs.getInt(KEY_TEXT_ZOOM, 100).coerceIn(MIN_TEXT_ZOOM, MAX_TEXT_ZOOM),
            chromeTheme = prefs.getString(KEY_CHROME_THEME, null)
                ?.let { runCatching { ChromeTheme.valueOf(it) }.getOrNull() }
                ?: if (prefs.getBoolean(KEY_ORIGINAL_M3_CHROME, false)) ChromeTheme.MATERIAL else ChromeTheme.CLEAR,
            liquidGlassBlur = prefs.getInt(KEY_LIQUID_GLASS_BLUR, DEFAULT_LIQUID_GLASS_BLUR)
                .coerceIn(MIN_LIQUID_GLASS_BLUR, MAX_LIQUID_GLASS_BLUR),
            chromeLayout = ChromeItem.decodeLayout(prefs.getString(KEY_CHROME_LAYOUT, null)),
            quickMenuGridLayout = quickMenuGrid,
            quickMenuListLayout = quickMenuList,
            compactChromeWidth = prefs.getBoolean(KEY_COMPACT_CHROME_WIDTH, false),
            minimizedChromeStyle = prefs.getString(KEY_MINIMIZED_CHROME_STYLE, null)
                ?.let { runCatching { MinimizedChromeStyle.valueOf(it) }.getOrNull() }
                ?: MinimizedChromeStyle.HANDLE,
            swipeUpForMenu = prefs.getBoolean(KEY_SWIPE_UP_FOR_MENU, false),
            hideHandle = prefs.getBoolean(KEY_HIDE_HANDLE, false),
            pullToRefresh = prefs.getBoolean(KEY_PULL_TO_REFRESH, true),
            canopyDownloads = prefs.getBoolean(KEY_CANOPY_DOWNLOADS, true),
            autoAcceptAllPermissions = prefs.getBoolean(KEY_AUTO_ACCEPT_ALL_PERMISSIONS, false),
            autoAcceptPermissions = prefs.getStringSet(KEY_AUTO_ACCEPT_PERMISSIONS, emptySet())?.toSet() ?: emptySet(),
            onboardingCompleted = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false),
        )
    }

    companion object {
        const val MIN_LIQUID_GLASS_BLUR = 0
        const val MAX_LIQUID_GLASS_BLUR = 100
        const val DEFAULT_LIQUID_GLASS_BLUR = 20
        private const val MIN_TEXT_ZOOM = 50
        private const val MAX_TEXT_ZOOM = 250
        private const val KEY_AUTO_HIDE = "auto_hide"
        private const val KEY_IMMERSIVE = "immersive"
        private const val KEY_POSITION = "chrome_position"
        private const val KEY_HANDLE_POSITION_RATIO = "handle_position_ratio"
        private const val KEY_DYNAMIC = "dynamic_color"
        private const val KEY_SEARCH_ENGINE = "search_engine"
        private const val KEY_APP_THEME = "app_theme"
        private const val KEY_WEB_THEME = "web_theme"
        private const val KEY_TEXT_ZOOM = "text_zoom"
        private const val KEY_CHROME_THEME = "chrome_theme"
        private const val KEY_LIQUID_GLASS_BLUR = "liquid_glass_blur"
        private const val KEY_CHROME_LAYOUT = "chrome_layout"
        private const val KEY_QUICK_MENU_GRID = "quick_menu_grid_layout"
        private const val KEY_QUICK_MENU_LIST = "quick_menu_list_layout"
        private const val KEY_COMPACT_CHROME_WIDTH = "compact_chrome_width"
        private const val KEY_MINIMIZED_CHROME_STYLE = "minimized_chrome_style"
        private const val KEY_SWIPE_UP_FOR_MENU = "swipe_up_for_menu"
        private const val KEY_HIDE_HANDLE = "hide_handle"
        private const val KEY_PULL_TO_REFRESH = "pull_to_refresh"
        const val KEY_CANOPY_DOWNLOADS = "canopy_downloads"
        const val KEY_AUTO_ACCEPT_ALL_PERMISSIONS = "auto_accept_all_permissions"
        const val KEY_AUTO_ACCEPT_PERMISSIONS = "auto_accept_permissions"
        const val KEY_ORIGINAL_M3_CHROME = "original_material3_chrome"
        const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
    }
}
