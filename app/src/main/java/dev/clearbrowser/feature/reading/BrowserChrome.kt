package dev.clearbrowser.feature.reading

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import dev.clearbrowser.R
import dev.clearbrowser.core.data.AppTheme
import dev.clearbrowser.core.data.ChromeItem
import dev.clearbrowser.core.data.ChromeTheme
import dev.clearbrowser.core.data.MinimizedChromeStyle
import dev.clearbrowser.core.data.SearchSuggestion
import dev.clearbrowser.core.theme.chromeFadeSpec
import dev.clearbrowser.core.theme.chromeMorphSpring
import dev.clearbrowser.core.theme.lerpDp

internal fun resolveIsDark(appTheme: AppTheme, systemDark: Boolean): Boolean = when (appTheme) {
    AppTheme.SYSTEM -> systemDark
    AppTheme.DARK -> true
    AppTheme.LIGHT -> false
}

/**
 * The chrome, as one continuous surface.
 *
 * ## Why this is a single component and not two
 *
 * There used to be two: a full-width pill that slid away, and a small circle
 * that appeared somewhere else. They were independent, so hiding the chrome
 * looked like one thing leaving and another arriving -- two objects in two places,
 * which reads as a glitch no matter how good the easing is. The user has to
 * *learn* that the circle is the bar, and that is a tax on every single
 * interaction.
 *
 * Now there is one surface with two sizes. Collapsing stretches the bar down to
 * the circle's diameter and slides it into the circle's corner; expanding does
 * the reverse. Because it is literally the same view moving and resizing, the
 * relationship teaches itself, and the handle can never be somewhere the bar
 * was not.
 *
 * ## Why the collapsed state is a corner, not the centre
 *
 * The bar is where the URL lives, so it keeps the full width and stays centred.
 * The collapsed handle is the thing that sits over a page, so it is the thing
 * that moves out of the way. Docking the bar to dodge a page's floating
 * "contact support" bubble would mean truncating the address to `example....` to
 * uncover something the user was not using at that moment.
 *
 * ## Keyboard
 *
 * [imePadding] is what makes the expanded field usable. Without it the
 * omnibox stays where it is and the keyboard covers it, so the user is typing
 * into a field they cannot see. It is paired with [navigationBarsPadding]
 * because the IME inset collapses to zero when the keyboard is down, and the bar
 * would otherwise sit under the gesture bar.
 */
internal val EmptyBackdropSampleFlow: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> =
    MutableStateFlow<dev.clearbrowser.core.engine.BackdropSample?>(null).asStateFlow()

@Composable
fun ChromeSurface(
    state: ReadingUiState,
    backdropBlur: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> = EmptyBackdropSampleFlow,
    suggestionsBackdrop: StateFlow<dev.clearbrowser.core.engine.BackdropSample?> = EmptyBackdropSampleFlow,
    onBack: () -> Unit,
    onForward: () -> Unit = {},
    onReload: () -> Unit,
    onStop: () -> Unit,
    onMenu: () -> Unit,
    onOpenTabs: () -> Unit,
    onNewTab: () -> Unit = {},
    onExpandOmnibox: () -> Unit,
    onNavigate: (String) -> Unit,
    onCollapseOmnibox: () -> Unit,
    onReveal: () -> Unit,
    /**
     * Reports the chrome's occupied area in window coordinates so the engine can
     * stop the page from stealing touches from it. See `WebContainer`.
     */
    onBoundsChanged: (android.graphics.RectF?) -> Unit,
    onSuggestionsBoundsChanged: (android.graphics.RectF?) -> Unit = {},
    onQueryChange: (String) -> Unit = {},
    onDismissMenuPopup: () -> Unit = {},
    onToggleReloadPopup: () -> Unit = {},
    onDismissReloadPopup: () -> Unit = {},
    onHardReload: () -> Unit = {},
    onEmptyCacheAndReload: () -> Unit = {},
    onBookmarks: () -> Unit = {},
    onHistory: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onExtensions: () -> Unit = {},
    onFindInPage: () -> Unit = {},
    onSharePage: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onSettings: () -> Unit = {},
    onOpenCustomizer: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    onToggleChrome: () -> Unit = {},
    onHandlePositionRatioChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val collapsed = state.chromeMode == ChromeMode.READING
    val expanded = state.chromeMode == ChromeMode.EXPANDED
    val handlePresentWhenCollapsed = !state.settings.hideHandle || state.temporaryHandle

    // Remember whether a handle was visible when the chrome was collapsed, so that during
    // the reveal transition (progress < 1f) we know whether to expand from the handle's
    // exact position or to slide up from the middle.
    var hadHandleWhenCollapsed by remember { mutableStateOf(handlePresentWhenCollapsed) }
    if (collapsed) {
        hadHandleWhenCollapsed = handlePresentWhenCollapsed
    }

    val handleExisted = if (collapsed) handlePresentWhenCollapsed else hadHandleWhenCollapsed

    // Only reset omnibox text when entering/leaving EXPANDED mode, so redirects or
    // history.pushState updates never wipe what the user is actively typing.
    val initialText = remember(state.chromeMode) {
        if (state.isStartPage) "" else state.url
    }
    var omniboxText by remember(state.chromeMode) {
        mutableStateOf(TextFieldValue(initialText, TextRange(0, initialText.length)))
    }

    // One number drives the whole morph: 1 is the full bar, 0 is the handle.
    // Deriving width, offset and both fades from a single animated value is what
    // makes them move together instead of each running its own transition and
    // arriving at different times.
    val progress by animateFloatAsState(
        targetValue = if (collapsed) 0f else 1f,
        animationSpec = chromeMorphSpring(),
        label = "chrome-surface",
    )

    val density = LocalDensity.current
    val bounds = remember { android.graphics.RectF() }
    val lastDispatchedBounds = remember { android.graphics.RectF() }

    val currentOnBoundsChanged by rememberUpdatedState(onBoundsChanged)
    val currentOnSuggestionsBounds by rememberUpdatedState(onSuggestionsBoundsChanged)

    // Track the animated width, not the target: the page should not be able to
    // be tapped through a bar that is on its way somewhere.
    LaunchedEffect(handleExisted) {
        snapshotFlow { progress <= 0.01f }
            .distinctUntilChanged()
            .collect { isHidden ->
                if (isHidden && !handleExisted) {
                    lastDispatchedBounds.setEmpty()
                    currentOnBoundsChanged(null)
                }
            }
    }

    DisposableEffect(Unit) {
        onDispose {
            currentOnBoundsChanged(null)
            currentOnSuggestionsBounds(null)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = HANDLE_MARGIN, vertical = HANDLE_MARGIN),
    ) {
        val available = maxWidth
        val handleWidth = HANDLE_SIZE
        val expandedWidth = available
        val chromeTheme = state.settings.chromeTheme
        val isDark = resolveIsDark(state.settings.appTheme, isSystemInDarkTheme())
        val isSafariMinimized = state.settings.minimizedChromeStyle == MinimizedChromeStyle.SAFARI_BAR && handleExisted

        val textMeasurer = rememberTextMeasurer()
        val bodyLarge = MaterialTheme.typography.bodyLarge
        val bodyMedium = MaterialTheme.typography.bodyMedium
        val labelMedium = MaterialTheme.typography.labelMedium
        val summonedHostStyle = remember(chromeTheme, bodyLarge, bodyMedium) {
            if (chromeTheme == ChromeTheme.LIQUID_GLASS) {
                bodyLarge.copy(fontSize = 17.sp)
            } else {
                bodyMedium
            }
        }
        val safariHostStyle = remember(labelMedium) {
            labelMedium.copy(fontSize = 12.5.sp)
        }

        val measureSummonedHost = state.settings.compactChromeWidth && !expanded
        val summonedHostWidthDp = remember(state.displayHost, summonedHostStyle, density, measureSummonedHost) {
            if (!measureSummonedHost) {
                0.dp
            } else {
                val px = textMeasurer.measure(
                    text = state.displayHost,
                    style = summonedHostStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
                with(density) { px.toDp() }
            }
        }
        val safariHostWidthDp = remember(state.displayHost, safariHostStyle, density, isSafariMinimized) {
            if (!isSafariMinimized) {
                0.dp
            } else {
                val px = textMeasurer.measure(
                    text = state.displayHost,
                    style = safariHostStyle,
                    maxLines = 1,
                    softWrap = false,
                ).size.width
                with(density) { px.toDp() }
            }
        }

        val sanitizedLayout = remember(state.settings.chromeLayout) {
            ChromeItem.sanitizeLayout(state.settings.chromeLayout)
        }
        val visibleLayout = remember(sanitizedLayout, state.settings.swipeUpForMenu) {
            if (state.settings.swipeUpForMenu) sanitizedLayout.filter { it != ChromeItem.MENU } else sanitizedLayout
        }
        val compactTargetWidth: Dp = if (state.settings.compactChromeWidth && !expanded) {
            val slotSize = if (visibleLayout.size >= ChromeItem.MAX_BAR_ITEMS) 36.dp else 38.dp
            val buttonCount = visibleLayout.count { it != ChromeItem.ADDRESS }
            val buttonsWidth = (slotSize + 2.dp) * buttonCount
            val addressExtras = 34.dp +
                (if (state.incognito) 24.dp else 0.dp) +
                (if (state.isLoading) 24.dp else 0.dp)
            val addressWidth = (summonedHostWidthDp + addressExtras).coerceAtLeast(88.dp)
            (buttonsWidth + addressWidth + 16.dp).coerceIn(
                minimumValue = minOf(available, HANDLE_SIZE * 2),
                maximumValue = available,
            )
        } else {
            available
        }
        val animatedSummonedWidth by animateDpAsState(
            targetValue = compactTargetWidth,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
            label = "chrome-compact-width",
        )

        val safariMaxWidth = minOf(228.dp, (available - 32.dp).coerceAtLeast(116.dp))
        val safariTargetWidth = (
            safariHostWidthDp + 34.dp +
                (if (state.incognito) 16.dp else 0.dp) +
                (if (state.isLoading) 16.dp else 0.dp)
            ).coerceIn(116.dp, safariMaxWidth)
        val animatedSafariWidth by animateDpAsState(
            targetValue = safariTargetWidth,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
            label = "safari-mini-width",
        )

        val maxOffsetDp = (available - handleWidth).coerceAtLeast(0.dp)
        val maxOffsetPx = with(density) { maxOffsetDp.toPx() }

        var dragOffsetPx by remember { mutableFloatStateOf(0f) }
        val isHandleActive = progress <= 0.5f
        LaunchedEffect(isHandleActive) {
            if (!isHandleActive) dragOffsetPx = 0f
        }
        val baseRatio = state.settings.handlePositionRatio.coerceIn(0f, 1f)
        val baseOffsetPx = maxOffsetPx * baseRatio
        val currentHandleOffsetPx = (baseOffsetPx + dragOffsetPx).coerceIn(0f, maxOffsetPx)

        // Where the handle sits, in the same coordinate space as the bar.
        // If there was no handle, it always appears/disappears to the center middle.
        val targetHandleOffset: Dp = if (!handleExisted) {
            maxOffsetDp / 2f
        } else {
            with(density) { currentHandleOffsetPx.toDp() }
        }

        val collapsedWidth = if (isSafariMinimized) animatedSafariWidth else handleWidth
        val collapsedOffset = if (isSafariMinimized) {
            ((available - collapsedWidth) / 2f).coerceAtLeast(0.dp)
        } else {
            targetHandleOffset
        }
        val collapsedHeight = if (isSafariMinimized) SAFARI_MINI_HEIGHT else HANDLE_SIZE

        val menuOpen = state.menuPopupVisible && progress > 0.5f && !expanded
        val reloadOpen = state.reloadPopupVisible && progress > 0.5f && !expanded && !menuOpen
        val overlayOpen = menuOpen || reloadOpen
        val overlayExpandState = animateFloatAsState(
            targetValue = if (overlayOpen) 1f else 0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = if (overlayOpen) 460f else 520f,
                visibilityThreshold = 0.008f,
            ),
            label = "chrome-overlay-expand",
        )
        // Keep the stationary full-height region backdrop active for the entire open AND close
        // transition so the background never stretches, scales, or pops between samplers.
        // Drop immediately once the bar itself collapses below halfway (e.g. "Hide bar" inside menu)
        // so tall menu rows are never dragged sideways into the handle.
        val overlaySurfaceActive by remember(overlayOpen) {
            derivedStateOf { overlayOpen || (overlayExpandState.value > 0.01f && progress > 0.5f) }
        }
        // Remember last visible overlay so exit shrink animation keeps rendering smoothly.
        var lastOverlayKind by remember { mutableStateOf(0) } // 1 = menu, 2 = reload
        if (menuOpen) lastOverlayKind = 1 else if (reloadOpen) lastOverlayKind = 2

        // Drive width, height, corner radius, and content alpha from the SAME unified progress
        // so open/close never drift out of sync or slice text against narrowing side edges.
        val pOverlay = overlayExpandState.value.coerceIn(0f, 1f)
        val overlayWidthDp = if (lastOverlayKind == 2) {
            minOf(available, 240.dp)
        } else {
            minOf(available, 280.dp)
        }
        // Drive width, height, corner radius, shadow, and content uniformly from the exact
        // same spring progress so the glass expands and contracts proportionally in both axes.
        val overlayWidthT = pOverlay
        val effectiveSummonedWidth = lerpDp(animatedSummonedWidth, overlayWidthDp, overlayWidthT)
        val effectiveSummonedOffset = ((available - effectiveSummonedWidth) / 2f).coerceAtLeast(0.dp)

        val currentWidth = lerpDp(collapsedWidth, effectiveSummonedWidth, progress)
        val currentOffset = lerpDp(collapsedOffset, effectiveSummonedOffset, progress)
        val currentHeight = lerpDp(collapsedHeight, HANDLE_SIZE, progress)
        val safariDropY = if (isSafariMinimized) lerpDp(4.dp, 0.dp, progress) else 0.dp
        val currentCornerRadius = lerpDp(currentHeight / 2f, 26.dp, pOverlay)
        val barShape = remember(currentCornerRadius) { RoundedCornerShape(currentCornerRadius) }

        val needsBackdrop = chromeTheme == ChromeTheme.CLEAR ||
            chromeTheme == ChromeTheme.ACRYLIC ||
            chromeTheme == ChromeTheme.LIQUID_GLASS
        val blurState = if (needsBackdrop) {
            backdropBlur.collectAsStateWithLifecycle()
        } else {
            remember { mutableStateOf(null) }
        }
        val suggestionsVisible = expanded && state.searchSuggestions.isNotEmpty()
        val regionBackdropActive = suggestionsVisible || overlaySurfaceActive
        val suggestionsBackdropState = if (needsBackdrop && regionBackdropActive) {
            suggestionsBackdrop.collectAsStateWithLifecycle()
        } else {
            remember { mutableStateOf(null) }
        }
        // Snapshot-backed window origin read strictly inside drawBehind for pixel-locked frames.
        val boundsLeftState = remember { mutableFloatStateOf(0f) }
        val boundsTopState = remember { mutableFloatStateOf(0f) }
        val barBottomState = remember { mutableFloatStateOf(0f) }
        val barHeightPx = with(density) { HANDLE_SIZE.toPx() }
        val liquidShaderState = rememberLiquidGlassShaderState()
        val suggestionsLiquidShaderState = rememberLiquidGlassShaderState()
        var isDraggingHandle by remember { mutableStateOf(false) }
        val liquidPressGlowState = animateFloatAsState(
            targetValue = if (isDraggingHandle) 1f else 0f,
            label = "liquid-press-glow",
        )
        val hideOffsetY = if (!handleExisted) lerpDp(HANDLE_SIZE + HANDLE_MARGIN * 3, 0.dp, progress) else 0.dp
        val totalTranslateY = hideOffsetY + safariDropY
        val hasBarBackdrop by remember(blurState) { derivedStateOf { blurState.value != null } }
        val hasRegionBackdrop by remember(suggestionsBackdropState) {
            derivedStateOf { suggestionsBackdropState.value != null }
        }
        // Only flips on null <-> non-null so CLEAR/ACRYLIC/LIQUID_GLASS never recompose per frame.
        // While a tall region overlay is active, require the region sample so the upper menu
        // never turns translucent over empty space.
        val hasBackdrop = (chromeTheme == ChromeTheme.CLEAR || chromeTheme == ChromeTheme.ACRYLIC) &&
            if (overlaySurfaceActive) hasRegionBackdrop else hasBarBackdrop
        val (frostedBackground, frostedBorder) = rememberFrostedGlassBrushes(isDark, hasBackdrop)

        // Pre-sample the full target overlay region once when opening (not the growing box each frame),
        // and release it only after the closing shrink animation finishes.
        val containerCenterXState = remember { mutableFloatStateOf(0f) }
        val config = LocalConfiguration.current
        val menuMaxHeightDp = ((520f * config.fontScale).roundToInt())
            .coerceIn(520, (config.screenHeightDp - 120).coerceAtLeast(520))
            .dp
        val overlayRegionHeightPx = with(density) {
            (if (lastOverlayKind == 2) 220.dp else menuMaxHeightDp).toPx()
        }
        val overlayTargetWidthPx = with(density) { overlayWidthDp.toPx() }
        val lastRequestedOverlayRect = remember { android.graphics.RectF() }
        val overlaySurfaceActiveState by rememberUpdatedState(overlaySurfaceActive)
        val suggestionsVisibleState by rememberUpdatedState(suggestionsVisible)
        val guardedSuggestionsBoundsCallback: (android.graphics.RectF?) -> Unit = remember {
            { rect ->
                if (rect == null) {
                    if (!overlaySurfaceActiveState && !suggestionsVisibleState) {
                        currentOnSuggestionsBounds(null)
                    }
                } else {
                    currentOnSuggestionsBounds(rect)
                }
            }
        }
        LaunchedEffect(overlaySurfaceActive, overlayOpen, overlayTargetWidthPx, overlayRegionHeightPx, suggestionsVisible) {
            if (!overlaySurfaceActive) {
                lastRequestedOverlayRect.setEmpty()
                if (!suggestionsVisible) {
                    currentOnSuggestionsBounds(null)
                }
            } else if (overlayOpen) {
                val bottom = barBottomState.floatValue
                val centerX = containerCenterXState.floatValue
                if (bottom > 0f && centerX > 0f) {
                    val halfW = overlayTargetWidthPx * 0.5f
                    val fullRect = android.graphics.RectF(
                        (centerX - halfW).coerceAtLeast(0f),
                        (bottom - overlayRegionHeightPx).coerceAtLeast(0f),
                        centerX + halfW,
                        bottom,
                    )
                    if (fullRect != lastRequestedOverlayRect) {
                        lastRequestedOverlayRect.set(fullRect)
                        currentOnSuggestionsBounds(android.graphics.RectF(fullRect))
                    }
                }
            }
        }

        val neutralSurface = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF4F4F4)
        val acrylicBackground = remember(neutralSurface, hasBackdrop) {
            if (hasBackdrop) {
                Brush.verticalGradient(
                    listOf(
                        neutralSurface.copy(alpha = 0.65f),
                        neutralSurface.copy(alpha = 0.55f),
                    )
                )
            } else {
                Brush.verticalGradient(
                    listOf(
                        neutralSurface.copy(alpha = 0.88f),
                        neutralSurface.copy(alpha = 0.78f),
                    )
                )
            }
        }
        val acrylicBorder = remember(isDark) {
            val edge = if (isDark) Color.White else Color.Black
            Brush.verticalGradient(
                listOf(
                    edge.copy(alpha = 0.22f),
                    edge.copy(alpha = 0.10f),
                )
            )
        }


        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start,
        ) {
            AnimatedVisibility(
                visible = suggestionsVisible,
                enter = fadeIn(chromeFadeSpec()) + expandVertically(expandFrom = Alignment.Bottom),
                exit = fadeOut(chromeFadeSpec()) + shrinkVertically(shrinkTowards = Alignment.Bottom),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SuggestionsCard(
                    suggestions = state.searchSuggestions,
                    suggestionsBackdropState = suggestionsBackdropState,
                    liquidShaderState = suggestionsLiquidShaderState,
                    liquidGlassBlur = state.settings.liquidGlassBlur,
                    onBoundsChanged = guardedSuggestionsBoundsCallback,
                    isExiting = !suggestionsVisible,
                    onSelect = { suggestion ->
                        onNavigate(suggestion.destination)
                        onCollapseOmnibox()
                    },
                    onInsert = { text ->
                        omniboxText = TextFieldValue(text, TextRange(text.length))
                        onQueryChange(text)
                    },
                    chromeTheme = chromeTheme,
                    isDark = isDark,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                )
            }

        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val offsetSign = if (isRtl) -1f else 1f
        val frostedBorderStroke = remember(frostedBorder) { BorderStroke(1.dp, frostedBorder) }
        val acrylicBorderStroke = remember(acrylicBorder) { BorderStroke(1.dp, acrylicBorder) }
        val chromeBarModifier = when (chromeTheme) {
                ChromeTheme.CLEAR -> {
                    Modifier
                        .width(currentWidth)
                        .graphicsLayer {
                            translationX = currentOffset.toPx() * offsetSign
                            translationY = totalTranslateY.toPx()
                            if (!handleExisted) {
                                alpha = (progress * 2f).coerceIn(0f, 1f)
                            }
                        }
                        .shadow(
                            elevation = if (overlaySurfaceActive) {
                                lerpDp(14.dp, 18.dp, pOverlay)
                            } else if (progress > 0.5f) {
                                14.dp
                            } else {
                                4.dp
                            },
                            shape = barShape,
                            spotColor = if (isDark) Color.Black.copy(alpha = 0.55f) else Color(0x30000000),
                            ambientColor = if (isDark) Color.Black.copy(alpha = 0.35f) else Color(0x15000000),
                        )
                        .clip(barShape)
                        .drawBehind {
                            val sample = (if (overlaySurfaceActive) suggestionsBackdropState.value else null) ?: blurState.value
                            if (sample != null && sample.srcRectInWindow.width() > 0f && sample.srcRectInWindow.height() > 0f) {
                                val src = sample.srcRectInWindow
                                val originLeft = if (overlaySurfaceActive && containerCenterXState.floatValue > 0f) {
                                    containerCenterXState.floatValue - size.width * 0.5f
                                } else {
                                    boundsLeftState.floatValue
                                }
                                val originTop = if (overlaySurfaceActive && barBottomState.floatValue > 0f) {
                                    barBottomState.floatValue - size.height
                                } else {
                                    boundsTopState.floatValue
                                }
                                drawImage(
                                    image = sample.bitmap,
                                    dstOffset = IntOffset(
                                        (src.left - originLeft).roundToInt(),
                                        (src.top - originTop).roundToInt(),
                                    ),
                                    dstSize = IntSize(src.width().roundToInt(), src.height().roundToInt()),
                                    filterQuality = FilterQuality.Low,
                                )
                            }
                        }
                        .background(frostedBackground)
                        .border(frostedBorderStroke, barShape)
                }
                ChromeTheme.LIQUID_GLASS -> {
                    Modifier
                        .width(currentWidth)
                        .graphicsLayer {
                            translationX = currentOffset.toPx() * offsetSign
                            translationY = totalTranslateY.toPx()
                            if (!handleExisted) {
                                alpha = (progress * 2f).coerceIn(0f, 1f)
                            }
                        }
                        .shadow(
                            elevation = if (overlaySurfaceActive) {
                                lerpDp(16.dp, 20.dp, pOverlay)
                            } else if (progress > 0.5f) {
                                16.dp
                            } else {
                                8.dp
                            },
                            shape = barShape,
                            spotColor = if (isDark) Color.Black.copy(alpha = 0.62f) else Color.Black.copy(alpha = 0.22f),
                            ambientColor = if (isDark) Color.Black.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.10f),
                        )
                        .clip(barShape)
                }
                ChromeTheme.ACRYLIC -> {
                    Modifier
                        .width(currentWidth)
                        .graphicsLayer {
                            translationX = currentOffset.toPx() * offsetSign
                            translationY = totalTranslateY.toPx()
                            if (!handleExisted) {
                                alpha = (progress * 2f).coerceIn(0f, 1f)
                            }
                        }
                        .shadow(
                            elevation = if (overlaySurfaceActive) {
                                lerpDp(8.dp, 12.dp, pOverlay)
                            } else if (progress > 0.5f) {
                                8.dp
                            } else {
                                2.dp
                            },
                            shape = barShape,
                        )
                        .clip(barShape)
                        .drawBehind {
                            val sample = (if (overlaySurfaceActive) suggestionsBackdropState.value else null) ?: blurState.value
                            if (sample != null && sample.srcRectInWindow.width() > 0f && sample.srcRectInWindow.height() > 0f) {
                                val src = sample.srcRectInWindow
                                val originLeft = if (overlaySurfaceActive && containerCenterXState.floatValue > 0f) {
                                    containerCenterXState.floatValue - size.width * 0.5f
                                } else {
                                    boundsLeftState.floatValue
                                }
                                val originTop = if (overlaySurfaceActive && barBottomState.floatValue > 0f) {
                                    barBottomState.floatValue - size.height
                                } else {
                                    boundsTopState.floatValue
                                }
                                drawImage(
                                    image = sample.bitmap,
                                    dstOffset = IntOffset(
                                        (src.left - originLeft).roundToInt(),
                                        (src.top - originTop).roundToInt(),
                                    ),
                                    dstSize = IntSize(src.width().roundToInt(), src.height().roundToInt()),
                                    filterQuality = FilterQuality.Low,
                                )
                            }
                        }
                        .background(acrylicBackground)
                        .border(acrylicBorderStroke, barShape)
                }
                ChromeTheme.MATERIAL -> {
                    Modifier
                        .width(currentWidth)
                        .graphicsLayer {
                            translationX = currentOffset.toPx() * offsetSign
                            translationY = totalTranslateY.toPx()
                            if (!handleExisted) {
                                alpha = (progress * 2f).coerceIn(0f, 1f)
                            }
                        }
                        .shadow(
                            elevation = if (overlaySurfaceActive) {
                                lerpDp(3.dp, 8.dp, pOverlay)
                            } else if (progress > 0.5f) {
                                3.dp
                            } else {
                                1.dp
                            },
                            shape = barShape,
                        )
                        .clip(barShape)
                        .background(neutralSurface)
                }
            }

            val currentRatio = if (maxOffsetPx > 0f) currentHandleOffsetPx / maxOffsetPx else 0.5f
            val view = LocalView.current
            val swipeThresholdPx = with(density) { 26.dp.toPx() }
            val currentMenuOpen by rememberUpdatedState(menuOpen)
            val currentMenuRequested by rememberUpdatedState(state.menuPopupVisible)
            val currentReloadOpen by rememberUpdatedState(reloadOpen)
            val currentReloadRequested by rememberUpdatedState(state.reloadPopupVisible)
            val currentOnMenu by rememberUpdatedState(onMenu)
            val currentOnDismissMenu by rememberUpdatedState(onDismissMenuPopup)
            val currentOnDismissReload by rememberUpdatedState(onDismissReloadPopup)

            val swipeMenuModifier = if (state.settings.swipeUpForMenu && !expanded && (progress > 0.5f || isSafariMinimized)) {
                Modifier.pointerInput(state.settings.swipeUpForMenu, isSafariMinimized) {
                    var totalDragY = 0f
                    var triggered = false
                    detectVerticalDragGestures(
                        onDragStart = {
                            totalDragY = 0f
                            triggered = false
                        },
                        onVerticalDrag = { _, dragAmount ->
                            if (triggered) return@detectVerticalDragGestures
                            totalDragY += dragAmount
                            if (totalDragY < -swipeThresholdPx && !currentMenuRequested && !currentReloadRequested) {
                                triggered = true
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                currentOnMenu()
                            } else if (totalDragY > swipeThresholdPx && (currentMenuOpen || currentReloadOpen || currentMenuRequested || currentReloadRequested)) {
                                triggered = true
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                if (currentMenuOpen || currentMenuRequested) currentOnDismissMenu() else currentOnDismissReload()
                            }
                        },
                    )
                }
            } else {
                Modifier
            }

            Box(
                modifier = chromeBarModifier
                    .then(swipeMenuModifier)
                    .onGloballyPositioned { coords ->
                        if (progress <= 0.01f && !handleExisted) return@onGloballyPositioned
                        val window = coords.boundsInWindow()
                        val origin = coords.positionInWindow()
                        boundsLeftState.floatValue = origin.x
                        boundsTopState.floatValue = origin.y
                        val bottomChanged = kotlin.math.abs(window.bottom - barBottomState.floatValue) > 1.5f
                        barBottomState.floatValue = window.bottom
                        if ((progress > 0.5f || isSafariMinimized) && !expanded) {
                            containerCenterXState.floatValue = (window.left + window.right) * 0.5f
                        }
                        if (window.left != lastDispatchedBounds.left ||
                            window.top != lastDispatchedBounds.top ||
                            window.right != lastDispatchedBounds.right ||
                            window.bottom != lastDispatchedBounds.bottom
                        ) {
                            val prevCenterX = (lastDispatchedBounds.left + lastDispatchedBounds.right) * 0.5f
                            val newCenterX = (window.left + window.right) * 0.5f
                            val centerChanged = kotlin.math.abs(newCenterX - prevCenterX) > 2f
                            lastDispatchedBounds.set(window.left, window.top, window.right, window.bottom)
                            bounds.set(window.left, window.top, window.right, window.bottom)
                            currentOnBoundsChanged(android.graphics.RectF(bounds))
                            // Keep region sample anchored if the bar shifts vertically (e.g. IME) or rotates,
                            // but never shrink/grow the sample rect frame-by-frame during menu animations.
                            if (overlayOpen && (bottomChanged || centerChanged) && containerCenterXState.floatValue > 0f) {
                                val halfW = overlayTargetWidthPx * 0.5f
                                val fullRect = android.graphics.RectF(
                                    (containerCenterXState.floatValue - halfW).coerceAtLeast(0f),
                                    (window.bottom - overlayRegionHeightPx).coerceAtLeast(0f),
                                    containerCenterXState.floatValue + halfW,
                                    window.bottom,
                                )
                                if (fullRect != lastRequestedOverlayRect) {
                                    lastRequestedOverlayRect.set(fullRect)
                                    currentOnSuggestionsBounds(android.graphics.RectF(fullRect))
                                }
                            }
                        }
                    },
            ) {
                if (chromeTheme == ChromeTheme.LIQUID_GLASS) {
                    // Single continuously mounted GPU layer across bar, open, and close so
                    // there is never a remount/anchor/blur pop at pOverlay == 0.01f.
                    LiquidGlassRegionBackdropLayer(
                        shaderState = liquidShaderState,
                        sampleState = suggestionsBackdropState,
                        cardBoundsInWindow = bounds,
                        isDark = isDark,
                        cornerRadius = currentCornerRadius,
                        blurAmount = state.settings.liquidGlassBlur,
                        extraBlur = 0.78f * pOverlay,
                        boundsLeftState = boundsLeftState,
                        boundsTopState = boundsTopState,
                        anchorBottomState = barBottomState,
                        anchorCenterXState = containerCenterXState,
                        useAnchorState = rememberUpdatedState(overlaySurfaceActive),
                        fallbackBackdropState = blurState,
                        maxBlurSigmaDp = BAR_MAX_BLUR_SIGMA_DP + (CARD_MAX_BLUR_SIGMA_DP - BAR_MAX_BLUR_SIGMA_DP) * pOverlay,
                        pressGlowState = liquidPressGlowState,
                        modifier = Modifier.matchParentSize(),
                    )
                }
                val overlayContentWidth = if (lastOverlayKind == 2) {
                    minOf(available, 240.dp)
                } else {
                    minOf(available, 280.dp)
                }
                val overlayContentWidthPx = with(density) { overlayContentWidth.roundToPx() }
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Organic expanding menu / reload content growing directly upward out of the bar.
                    // Measured directly at its final fixed width (avoiding expandVertically's internal
                    // IntSize clip rect that sliced off left/right edges while the capsule widened).
                    if (overlaySurfaceActive) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clipToBounds()
                                .layout { measurable, constraints ->
                                    val childW = overlayContentWidthPx.coerceAtLeast(1)
                                    val placeable = measurable.measure(
                                        Constraints(
                                            minWidth = childW,
                                            maxWidth = childW,
                                            minHeight = 0,
                                            maxHeight = constraints.maxHeight,
                                        ),
                                    )
                                    val p = overlayExpandState.value.coerceIn(0f, 1f)
                                    val h = (placeable.height * p).roundToInt().coerceAtLeast(0)
                                    val containerW = constraints.maxWidth
                                    layout(containerW, h) {
                                        placeable.place((containerW - childW) / 2, h - placeable.height)
                                    }
                                }
                                .graphicsLayer {
                                    // Experiment: keep menu content completely stationary at 1:1 scale
                                    // and full opacity; only the outer glass window expands to reveal it.
                                    alpha = ((progress - 0.5f) * 2f).coerceIn(0f, 1f)
                                },
                        ) {
                            if (lastOverlayKind == 2) {
                                OrganicReloadContent(
                                    chromeTheme = chromeTheme,
                                    isDark = isDark,
                                    onHardReload = onHardReload,
                                    onEmptyCacheAndReload = onEmptyCacheAndReload,
                                    onDismiss = onDismissReloadPopup,
                                )
                            } else {
                                OrganicMenuContent(
                                    chromeLayout = sanitizedLayout,
                                    quickMenuGridLayout = state.settings.quickMenuGridLayout,
                                    quickMenuListLayout = state.settings.quickMenuListLayout,
                                    chromeTheme = chromeTheme,
                                    isDark = isDark,
                                    canGoBack = !state.isStartPage,
                                    canGoForward = state.canGoForward,
                                    isLoading = state.isLoading,
                                    tabCount = state.tabs.size,
                                    canBookmark = state.canBookmark,
                                    isBookmarked = state.isBookmarked,
                                    canShare = state.url.isNotBlank() && !state.isStartPage,
                                    onBack = onBack,
                                    onForward = { onForward() },
                                    onReload = onReload,
                                    onStop = onStop,
                                    onOpenTabs = onOpenTabs,
                                    onNewTab = onNewTab,
                                    onToggleBookmark = onToggleBookmark,
                                    onBookmarks = onBookmarks,
                                    onHistory = onHistory,
                                    onDownloads = onDownloads,
                                    onExtensions = onExtensions,
                                    onFindInPage = onFindInPage,
                                    onShare = onSharePage,
                                    onCopyLink = onCopyLink,
                                    onHideChrome = onToggleChrome,
                                    onOpenCustomizer = onOpenCustomizer,
                                    onSettings = onSettings,
                                    onDismiss = onDismissMenuPopup,
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(currentHeight),
                    ) {
                        Row(
                            modifier = Modifier.matchParentSize(),
                            horizontalArrangement = when {
                                !handleExisted -> Arrangement.Center
                                currentRatio < 0.33f -> Arrangement.Start
                                currentRatio > 0.67f -> Arrangement.End
                                else -> Arrangement.Center
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                // Cross-fade rather than swap: the handle's icon grows out of the
                // menu button it shares a glyph with, so the two states read as one
                // object changing size.
                if (progress > 0.5f) {
                    CompactBar(
                        state = state,
                        expanded = expanded,
                        omniboxText = omniboxText,
                        onOmniboxTextChange = {
                            omniboxText = it
                            onQueryChange(it.text)
                        },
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
                        onToggleReloadPopup = onToggleReloadPopup,
                        onBookmarks = onBookmarks,
                        onHistory = onHistory,
                        onDownloads = onDownloads,
                        onExtensions = onExtensions,
                        onFindInPage = onFindInPage,
                        onSharePage = onSharePage,
                        onCopyLink = onCopyLink,
                        onSettings = onSettings,
                        onOpenCustomizer = onOpenCustomizer,
                        onToggleBookmark = onToggleBookmark,
                        onToggleChrome = onToggleChrome,
                        modifier = Modifier.graphicsLayer { alpha = ((progress - 0.5f) * 2f).coerceIn(0f, 1f) },
                    )
                } else if (isSafariMinimized) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(currentHeight)
                            .graphicsLayer { alpha = (1f - progress * 2f).coerceIn(0f, 1f) }
                            .clickable(onClick = onReveal)
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.incognito) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = stringResource(R.string.chrome_private),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(end = 5.dp)
                                    .size(12.dp),
                            )
                        }
                        if (state.isLoading) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(end = 5.dp)
                                    .size(10.dp),
                                strokeWidth = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Text(
                            text = state.displayHost,
                            style = safariHostStyle,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(HANDLE_SIZE)
                            .graphicsLayer { alpha = (1f - progress * 2f).coerceIn(0f, 1f) }
                            .draggable(
                                orientation = Orientation.Horizontal,
                                reverseDirection = isRtl,
                                state = rememberDraggableState { delta ->
                                    val minDrag = -baseOffsetPx
                                    val maxDrag = maxOffsetPx - baseOffsetPx
                                    dragOffsetPx = (dragOffsetPx + delta).coerceIn(minDrag, maxDrag)
                                },
                                onDragStarted = { isDraggingHandle = true },
                                onDragStopped = {
                                    isDraggingHandle = false
                                    val finalOffsetPx = (baseOffsetPx + dragOffsetPx).coerceIn(0f, maxOffsetPx)
                                    val newRatio = if (maxOffsetPx > 0f) (finalOffsetPx / maxOffsetPx).coerceIn(0f, 1f) else 0.5f
                                    dragOffsetPx = 0f
                                    onHandlePositionRatioChange(newRatio)
                                },
                            )
                            .clickable(onClick = onReveal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.chrome_show_chrome),
                            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The bar's contents, faded by [progress].
 *
 * Kept out of [ChromeSurface] so the handle can be laid out without composing
 * the address field, the text field and four buttons that are about to be
 * invisible. On a low-end device that difference is visible as a hitch at the
 * start of the collapse.
 */
@Composable
private fun CompactBar(
    state: ReadingUiState,
    expanded: Boolean,
    omniboxText: TextFieldValue,
    onOmniboxTextChange: (TextFieldValue) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit = {},
    onReload: () -> Unit,
    onStop: () -> Unit,
    onMenu: () -> Unit,
    onOpenTabs: () -> Unit,
    onNewTab: () -> Unit = {},
    onExpandOmnibox: () -> Unit,
    onNavigate: (String) -> Unit,
    onCollapseOmnibox: () -> Unit,
    onToggleReloadPopup: () -> Unit = {},
    onBookmarks: () -> Unit = {},
    onHistory: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onExtensions: () -> Unit = {},
    onFindInPage: () -> Unit = {},
    onSharePage: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onSettings: () -> Unit = {},
    onOpenCustomizer: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    onToggleChrome: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (expanded) {
            ExpandedOmnibox(
                state = state,
                value = omniboxText,
                onValueChange = onOmniboxTextChange,
                onNavigate = onNavigate,
                onCollapse = onCollapseOmnibox,
            )
        } else {
            val isDark = resolveIsDark(state.settings.appTheme, isSystemInDarkTheme())
            val chromeTheme = state.settings.chromeTheme
            val layout = remember(state.settings.chromeLayout, state.settings.swipeUpForMenu) {
                val sanitized = ChromeItem.sanitizeLayout(state.settings.chromeLayout)
                if (state.settings.swipeUpForMenu) sanitized.filter { it != ChromeItem.MENU } else sanitized
            }
            val slotSize = if (layout.size >= ChromeItem.MAX_BAR_ITEMS) 36.dp else 38.dp
            val canBack = !state.isStartPage
            val canShare = state.url.isNotBlank() && !state.isStartPage
            val view = LocalView.current

            val neutralPillBg = if (isDark) Color(0xFF28282A) else Color(0xFFEAEAEA)
            val addressPillBackground = when (chromeTheme) {
                ChromeTheme.CLEAR -> if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
                // Unified edge-to-edge liquid glass capsule (iOS 26 Safari style): no inner box competing with the lens
                ChromeTheme.LIQUID_GLASS -> Color.Transparent
                ChromeTheme.ACRYLIC -> neutralPillBg.copy(alpha = 0.72f)
                ChromeTheme.MATERIAL -> neutralPillBg
            }
            val addressPillBorder = when (chromeTheme) {
                ChromeTheme.CLEAR -> BorderStroke(
                    0.75.dp,
                    if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.08f),
                )
                ChromeTheme.LIQUID_GLASS -> null
                ChromeTheme.ACRYLIC -> BorderStroke(
                    0.75.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                )
                ChromeTheme.MATERIAL -> null
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                layout.forEach { item ->
                    when (item) {
                        ChromeItem.ADDRESS -> {
                            var pillModifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                                .clip(CircleShape)
                                .background(addressPillBackground)
                            if (addressPillBorder != null) {
                                pillModifier = pillModifier.border(addressPillBorder, CircleShape)
                            }
                            val addressInteractionSource = remember { MutableInteractionSource() }
                            val addressIndication = if (chromeTheme == ChromeTheme.LIQUID_GLASS) null else LocalIndication.current
                            @OptIn(ExperimentalFoundationApi::class)
                            pillModifier = pillModifier
                                .height(44.dp)
                                // Tapping the address is the primary way into the
                                // browser's own UI. Long pressing hides the chrome.
                                .combinedClickable(
                                    interactionSource = addressInteractionSource,
                                    indication = addressIndication,
                                    onClick = onExpandOmnibox,
                                    onLongClick = {
                                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                        onToggleChrome()
                                    },
                                )
                                .padding(horizontal = 12.dp)

                            Row(
                                modifier = pillModifier,
                                horizontalArrangement = if (layout.size == 1) Arrangement.Center else Arrangement.Start,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val isLiquidGlass = chromeTheme == ChromeTheme.LIQUID_GLASS
                                if (state.incognito) {
                                    Icon(
                                        imageVector = Icons.Rounded.VisibilityOff,
                                        contentDescription = stringResource(R.string.chrome_private),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .padding(end = 7.dp)
                                            .size(if (isLiquidGlass) 18.dp else 17.dp),
                                    )
                                }
                                if (state.isLoading) {
                                    androidx.compose.material3.CircularProgressIndicator(
                                        modifier = Modifier.size(if (isLiquidGlass) 16.dp else 14.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = state.displayHost,
                                    style = if (isLiquidGlass) {
                                        MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp)
                                    } else {
                                        MaterialTheme.typography.bodyMedium
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(start = if (state.isLoading) 8.dp else 0.dp)
                                        .weight(1f, fill = false),
                                )
                            }
                        }

                        ChromeItem.BACK -> {
                            IconButton(
                                onClick = onBack,
                                enabled = canBack,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.chrome_back),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.FORWARD -> {
                            IconButton(
                                onClick = onForward,
                                enabled = state.canGoForward,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = stringResource(R.string.chrome_item_forward),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.TABS -> {
                            Box(
                                modifier = Modifier.size(slotSize),
                                contentAlignment = Alignment.Center,
                            ) {
                                TabCounter(
                                    count = state.tabs.size,
                                    onClick = onOpenTabs,
                                    chromeTheme = chromeTheme,
                                    isDark = isDark,
                                )
                            }
                        }

                        ChromeItem.NEW_TAB -> {
                            IconButton(
                                onClick = onNewTab,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = stringResource(R.string.chrome_item_new_tab),
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                        }

                        ChromeItem.RELOAD -> {
                            Box(
                                modifier = Modifier.size(slotSize),
                                contentAlignment = Alignment.Center,
                            ) {
                                @OptIn(ExperimentalFoundationApi::class)
                                Box(
                                    modifier = Modifier
                                        .size(slotSize)
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            onClick = { if (state.isLoading) onStop() else onReload() },
                                            onLongClick = {
                                                if (state.isLoading) return@combinedClickable
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                onToggleReloadPopup()
                                            },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (state.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                        contentDescription = stringResource(
                                            if (state.isLoading) R.string.chrome_reload_stop else R.string.chrome_reload,
                                        ),
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        ChromeItem.BOOKMARKS -> {
                            IconButton(
                                onClick = onBookmarks,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bookmarks,
                                    contentDescription = stringResource(R.string.menu_bookmarks),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.BOOKMARK_PAGE -> {
                            IconButton(
                                onClick = onToggleBookmark,
                                enabled = state.canBookmark,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = if (state.isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = stringResource(
                                        if (state.isBookmarked) R.string.chrome_item_remove_bookmark else R.string.chrome_item_bookmark_page,
                                    ),
                                    tint = if (state.isBookmarked) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        androidx.compose.material3.LocalContentColor.current
                                    },
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.HISTORY -> {
                            IconButton(
                                onClick = onHistory,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = stringResource(R.string.menu_history),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.DOWNLOADS -> {
                            IconButton(
                                onClick = onDownloads,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = stringResource(R.string.menu_downloads),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.EXTENSIONS -> {
                            IconButton(
                                onClick = onExtensions,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Extension,
                                    contentDescription = stringResource(R.string.menu_extensions),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.FIND_IN_PAGE -> {
                            IconButton(
                                onClick = onFindInPage,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = stringResource(R.string.menu_find_in_page),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.SHARE -> {
                            IconButton(
                                onClick = onSharePage,
                                enabled = canShare,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = stringResource(R.string.menu_share),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.COPY_LINK -> {
                            IconButton(
                                onClick = onCopyLink,
                                enabled = canShare,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = stringResource(R.string.menu_copy_link),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.HIDE_CHROME -> {
                            IconButton(
                                onClick = onToggleChrome,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = stringResource(R.string.menu_hide_chrome),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.CUSTOMIZE -> {
                            IconButton(
                                onClick = onOpenCustomizer,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = stringResource(R.string.menu_customize_chrome),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.SETTINGS -> {
                            IconButton(
                                onClick = onSettings,
                                modifier = Modifier.size(slotSize),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Settings,
                                    contentDescription = stringResource(R.string.menu_settings),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        ChromeItem.MENU -> {
                            @OptIn(ExperimentalFoundationApi::class)
                            Box(
                                modifier = Modifier
                                    .size(slotSize)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = onMenu,
                                        onLongClick = {
                                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                            onOpenCustomizer()
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (state.menuPopupVisible) Icons.Rounded.Close else Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(
                                        if (state.menuPopupVisible) R.string.find_in_page_close else R.string.chrome_menu,
                                    ),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // An unmistakable, always-present marker.
        //
        // This is not decoration. A private window that is only subtly
        // different is worse than no private window, because the user has no
        // way to tell which one they are in. So it is present in every state of
        // the bar, including while the address is being typed into.
        //
        // It lives inside the address field rather than at the end of the bar,
        // because the question it answers is "which window is this address in".
        // As a word it cost the bar a third of its width for a state that is
        // simply *on*; as a glyph in the accent colour it says the same thing in
        // 14dp. The word is kept as the description, which is where it belongs:
        // screen readers have no width to worry about.
    }
}

/**
 * The expanded address field.
 *
 * The whole shape-morph moment of the design thesis lives in the transition
 * between this and the compact pill, so it is kept deliberately plain: one
 * field, no suggestions yet, but genuinely usable.
 */
@Composable
private fun ExpandedOmnibox(
    state: ReadingUiState,
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onNavigate: (String) -> Unit,
    onCollapse: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(start = 8.dp, end = 4.dp),
    ) {
        if (state.incognito) {
            Icon(
                imageVector = Icons.Rounded.VisibilityOff,
                contentDescription = stringResource(R.string.chrome_private),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        TextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = {
                Text(
                    text = stringResource(R.string.chrome_enter_url, state.settings.searchEngine.label),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                imeAction = ImeAction.Go,
                autoCorrectEnabled = false,
            ),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                onGo = {
                    onNavigate(value.text)
                    onCollapse()
                },
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                disabledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
            ),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focusRequester),
        )
        IconButton(
            onClick = {
                if (value.text.isNotEmpty()) {
                    onValueChange(TextFieldValue("", TextRange.Zero))
                } else {
                    onCollapse()
                }
            },
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(
                    if (value.text.isNotEmpty()) R.string.chrome_clear_address else R.string.chrome_close_address,
                ),
            )
        }
    }
}

@Composable
internal fun rememberFrostedGlassBrushes(
    isDark: Boolean,
    hasBackdrop: Boolean = false,
): Pair<Brush, Brush> {
    return remember(isDark, hasBackdrop) {
        val background = if (hasBackdrop) {
            if (isDark) {
                Brush.verticalGradient(
                    listOf(
                        Color(0x78181818),
                        Color(0x55121212),
                        Color(0x450C0C0C),
                    )
                )
            } else {
                Brush.verticalGradient(
                    listOf(
                        Color(0x94FFFFFF),
                        Color(0x70FAFAFA),
                        Color(0x5CEFEFEF),
                    )
                )
            }
        } else {
            if (isDark) {
                Brush.verticalGradient(
                    listOf(
                        Color(0xD41C1C1C),
                        Color(0xB4141414),
                        Color(0x9E0E0E0E),
                    )
                )
            } else {
                Brush.verticalGradient(
                    listOf(
                        Color(0xF2FFFFFF),
                        Color(0xD4F5F5F5),
                        Color(0xBCECECEC),
                    )
                )
            }
        }

        val border = if (isDark) {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.36f), // Specular rim reflection
                    Color.White.copy(alpha = 0.12f),
                    Color.White.copy(alpha = 0.04f), // Soft base rim
                )
            )
        } else {
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.95f), // Specular highlight
                    Color(0x35000000),               // Crisp edge definition
                    Color(0x12000000),
                )
            )
        }

        background to border
    }
}

@Composable
private fun SuggestionsCard(
    suggestions: List<SearchSuggestion>,
    suggestionsBackdropState: androidx.compose.runtime.State<dev.clearbrowser.core.engine.BackdropSample?>,
    liquidShaderState: Any?,
    liquidGlassBlur: Int,
    onBoundsChanged: (android.graphics.RectF?) -> Unit,
    isExiting: Boolean = false,
    onSelect: (SearchSuggestion) -> Unit,
    onInsert: (String) -> Unit,
    chromeTheme: ChromeTheme = ChromeTheme.CLEAR,
    isDark: Boolean = isSystemInDarkTheme(),
    modifier: Modifier = Modifier,
) {
    val cornerRadius = if (chromeTheme == ChromeTheme.LIQUID_GLASS) 26.dp else 24.dp
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    // Keep the last non-null region sample across exit fadeOut so the card never flashes opaque.
    // Never mutate Compose state inside derivedStateOf or capture stale `isExiting` by value.
    val retainedSampleState = remember { mutableStateOf<dev.clearbrowser.core.engine.BackdropSample?>(null) }
    val currentIsExiting by rememberUpdatedState(isExiting)
    LaunchedEffect(suggestionsBackdropState, currentIsExiting) {
        snapshotFlow { suggestionsBackdropState.value to currentIsExiting }
            .collect { (live, exiting) ->
                if (live != null) {
                    retainedSampleState.value = live
                } else if (!exiting) {
                    retainedSampleState.value = null
                }
            }
    }
    val effectiveSampleState = remember(suggestionsBackdropState, retainedSampleState) {
        derivedStateOf {
            suggestionsBackdropState.value ?: if (currentIsExiting) retainedSampleState.value else null
        }
    }
    val hasRegionSample by remember(effectiveSampleState) {
        derivedStateOf { effectiveSampleState.value != null }
    }
    val hasBlurredBackdrop = (chromeTheme == ChromeTheme.CLEAR || chromeTheme == ChromeTheme.ACRYLIC) &&
        hasRegionSample
    val (frostedBackground, frostedBorder) = rememberFrostedGlassBrushes(isDark, hasBlurredBackdrop)
    val frostedBorderStroke = remember(frostedBorder) { BorderStroke(1.dp, frostedBorder) }
    val colorScheme = MaterialTheme.colorScheme
    val neutralCardBg = if (isDark) Color(0xFF1E1E1E) else Color(0xFFF3F3F3)

    val cardBounds = remember { android.graphics.RectF() }
    val cardLeftState = remember { mutableFloatStateOf(0f) }
    val cardTopState = remember { mutableFloatStateOf(0f) }
    val lastDispatchedBounds = remember { android.graphics.RectF() }
    val currentOnBoundsChanged by rememberUpdatedState(onBoundsChanged)

    DisposableEffect(Unit) {
        onDispose { currentOnBoundsChanged(null) }
    }

    val positionedModifier = modifier.onGloballyPositioned { coords ->
        val w = coords.boundsInWindow()
        val origin = coords.positionInWindow()
        cardBounds.set(w.left, w.top, w.right, w.bottom)
        cardLeftState.floatValue = origin.x
        cardTopState.floatValue = origin.y
        if (isExiting) return@onGloballyPositioned
        if (kotlin.math.abs(w.left - lastDispatchedBounds.left) > 2f ||
            kotlin.math.abs(w.top - lastDispatchedBounds.top) > 2f ||
            kotlin.math.abs(w.right - lastDispatchedBounds.right) > 2f ||
            kotlin.math.abs(w.bottom - lastDispatchedBounds.bottom) > 2f
        ) {
            lastDispatchedBounds.set(w.left, w.top, w.right, w.bottom)
            currentOnBoundsChanged(android.graphics.RectF(cardBounds))
        }
    }

    val cardModifier = when (chromeTheme) {
        ChromeTheme.CLEAR -> {
            positionedModifier
                .shadow(
                    elevation = 16.dp,
                    shape = shape,
                    spotColor = if (isDark) Color.Black.copy(alpha = 0.65f) else Color(0x35000000),
                    ambientColor = if (isDark) Color.Black.copy(alpha = 0.40f) else Color(0x18000000),
                )
                .clip(shape)
                .drawBehind {
                    val sample = effectiveSampleState.value
                    if (sample != null && sample.srcRectInWindow.width() > 0f && sample.srcRectInWindow.height() > 0f) {
                        val src = sample.srcRectInWindow
                        drawImage(
                            image = sample.bitmap,
                            dstOffset = IntOffset(
                                (src.left - cardLeftState.floatValue).roundToInt(),
                                (src.top - cardTopState.floatValue).roundToInt(),
                            ),
                            dstSize = IntSize(src.width().roundToInt(), src.height().roundToInt()),
                            filterQuality = FilterQuality.Low,
                        )
                    }
                }
                .background(frostedBackground)
                .border(frostedBorderStroke, shape)
        }
        ChromeTheme.LIQUID_GLASS -> {
            positionedModifier
                .shadow(
                    elevation = 18.dp,
                    shape = shape,
                    spotColor = if (isDark) Color.Black.copy(alpha = 0.65f) else Color.Black.copy(alpha = 0.22f),
                    ambientColor = if (isDark) Color.Black.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.10f),
                )
                .clip(shape)
        }
        ChromeTheme.ACRYLIC -> {
            val acrylicBorderStroke = remember(isDark) {
                val edge = if (isDark) Color.White else Color.Black
                BorderStroke(
                    1.dp,
                    Brush.verticalGradient(
                        listOf(
                            edge.copy(alpha = 0.22f),
                            edge.copy(alpha = 0.10f),
                        ),
                    ),
                )
            }
            positionedModifier
                .shadow(elevation = 8.dp, shape = shape)
                .clip(shape)
                .drawBehind {
                    val sample = effectiveSampleState.value
                    if (sample != null && sample.srcRectInWindow.width() > 0f && sample.srcRectInWindow.height() > 0f) {
                        val src = sample.srcRectInWindow
                        drawImage(
                            image = sample.bitmap,
                            dstOffset = IntOffset(
                                (src.left - cardLeftState.floatValue).roundToInt(),
                                (src.top - cardTopState.floatValue).roundToInt(),
                            ),
                            dstSize = IntSize(src.width().roundToInt(), src.height().roundToInt()),
                            filterQuality = FilterQuality.Low,
                        )
                    }
                }
                .background(neutralCardBg.copy(alpha = if (hasBlurredBackdrop) 0.65f else 0.90f))
                .border(acrylicBorderStroke, shape)
        }
        ChromeTheme.MATERIAL -> {
            val materialBorderStroke = remember(colorScheme.outlineVariant) {
                BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.4f))
            }
            positionedModifier
                .shadow(elevation = 6.dp, shape = shape)
                .clip(shape)
                .background(neutralCardBg)
                .border(materialBorderStroke, shape)
        }
    }

    Box(modifier = cardModifier) {
        if (chromeTheme == ChromeTheme.LIQUID_GLASS) {
            LiquidGlassRegionBackdropLayer(
                shaderState = liquidShaderState,
                sampleState = effectiveSampleState,
                cardBoundsInWindow = cardBounds,
                isDark = isDark,
                cornerRadius = cornerRadius,
                blurAmount = liquidGlassBlur,
                extraBlur = 1f,
                boundsLeftState = cardLeftState,
                boundsTopState = cardTopState,
                modifier = Modifier.matchParentSize(),
            )
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 260.dp),
        ) {
            itemsIndexed(
                items = suggestions,
                key = { idx, s -> "${s::class.simpleName}:${s.destination}:$idx" },
            ) { index, suggestion ->
                if (index > 0) {
                    HorizontalDivider(
                        color = if (chromeTheme == ChromeTheme.CLEAR || chromeTheme == ChromeTheme.LIQUID_GLASS) {
                            if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
                        } else {
                            colorScheme.outlineVariant.copy(alpha = 0.25f)
                        },
                        thickness = 0.5.dp,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                SuggestionItem(
                    suggestion = suggestion,
                    isGlass = chromeTheme == ChromeTheme.LIQUID_GLASS || chromeTheme == ChromeTheme.CLEAR,
                    onClick = { onSelect(suggestion) },
                    onInsert = { onInsert(suggestion.destination) },
                )
            }
        }
    }
}

@Composable
private fun SuggestionItem(
    suggestion: SearchSuggestion,
    isGlass: Boolean = false,
    onClick: () -> Unit,
    onInsert: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val secondaryTint = if (isGlass) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = when (suggestion) {
            is SearchSuggestion.Query -> Icons.Rounded.Search
            is SearchSuggestion.Bookmark -> Icons.Rounded.Bookmark
            is SearchSuggestion.History -> Icons.Rounded.History
        }
        val tint = when (suggestion) {
            is SearchSuggestion.Query -> secondaryTint
            is SearchSuggestion.Bookmark -> MaterialTheme.colorScheme.primary
            is SearchSuggestion.History -> secondaryTint
        }
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )

        Spacer(modifier = Modifier.width(14.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = suggestion.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            suggestion.subtitle?.let { sub ->
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        IconButton(
            onClick = onInsert,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.NorthWest,
                contentDescription = stringResource(R.string.chrome_insert_suggestion),
                tint = secondaryTint,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Diameter of the collapsed handle. Also the bar's height, so the morph is square. */
private val HANDLE_SIZE: Dp = 56.dp

/** Height of the Safari-style minimized floating URL bar. */
private val SAFARI_MINI_HEIGHT: Dp = 34.dp

/** Inset from the screen edge, applied in both states. */
private val HANDLE_MARGIN: Dp = 12.dp
