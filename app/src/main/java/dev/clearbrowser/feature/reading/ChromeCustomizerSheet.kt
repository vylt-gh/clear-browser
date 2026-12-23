package dev.clearbrowser.feature.reading

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clearbrowser.R
import dev.clearbrowser.core.data.AppTheme
import dev.clearbrowser.core.data.ChromeItem
import dev.clearbrowser.core.data.ChromeTheme
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun chromeItemLabel(item: ChromeItem): String = when (item) {
    ChromeItem.ADDRESS -> stringResource(R.string.chrome_item_address)
    ChromeItem.MENU -> stringResource(R.string.chrome_item_menu)
    ChromeItem.BACK -> stringResource(R.string.chrome_back)
    ChromeItem.FORWARD -> stringResource(R.string.chrome_item_forward)
    ChromeItem.TABS -> stringResource(R.string.chrome_item_tabs)
    ChromeItem.NEW_TAB -> stringResource(R.string.chrome_item_new_tab)
    ChromeItem.RELOAD -> stringResource(R.string.chrome_reload)
    ChromeItem.BOOKMARKS -> stringResource(R.string.menu_bookmarks)
    ChromeItem.BOOKMARK_PAGE -> stringResource(R.string.chrome_item_bookmark_page)
    ChromeItem.HISTORY -> stringResource(R.string.menu_history)
    ChromeItem.DOWNLOADS -> stringResource(R.string.menu_downloads)
    ChromeItem.EXTENSIONS -> stringResource(R.string.menu_extensions)
    ChromeItem.FIND_IN_PAGE -> stringResource(R.string.menu_find_in_page)
    ChromeItem.ADD_TO_HOMESCREEN -> stringResource(R.string.chrome_item_homescreen_short)
    ChromeItem.SHARE -> stringResource(R.string.chrome_item_share_short)
    ChromeItem.COPY_LINK -> stringResource(R.string.menu_copy_link)
    ChromeItem.HIDE_CHROME -> stringResource(R.string.chrome_item_hide_short)
    ChromeItem.SETTINGS -> stringResource(R.string.menu_settings)
}

internal fun chromeItemIcon(item: ChromeItem): ImageVector = when (item) {
    ChromeItem.ADDRESS -> Icons.Rounded.Language
    ChromeItem.MENU -> Icons.Rounded.MoreVert
    ChromeItem.BACK -> Icons.AutoMirrored.Rounded.ArrowBack
    ChromeItem.FORWARD -> Icons.AutoMirrored.Rounded.ArrowForward
    ChromeItem.TABS -> Icons.Rounded.Tab
    ChromeItem.NEW_TAB -> Icons.Rounded.Add
    ChromeItem.RELOAD -> Icons.Rounded.Refresh
    ChromeItem.BOOKMARKS -> Icons.Rounded.Bookmarks
    ChromeItem.BOOKMARK_PAGE -> Icons.Rounded.StarBorder
    ChromeItem.HISTORY -> Icons.Rounded.History
    ChromeItem.DOWNLOADS -> Icons.Rounded.Download
    ChromeItem.EXTENSIONS -> Icons.Rounded.Extension
    ChromeItem.FIND_IN_PAGE -> Icons.Rounded.Search
    ChromeItem.ADD_TO_HOMESCREEN -> Icons.AutoMirrored.Rounded.AddToHomeScreen
    ChromeItem.SHARE -> Icons.Rounded.Share
    ChromeItem.COPY_LINK -> Icons.Rounded.ContentCopy
    ChromeItem.HIDE_CHROME -> Icons.Rounded.ExpandMore
    ChromeItem.SETTINGS -> Icons.Rounded.Settings
}

private data class ActiveDrag(
    val item: ChromeItem,
    val fromBar: Boolean,
    val pointerInRoot: Offset,
)

/**
 * Full-screen bottom-anchored drag-and-drop chrome bar customizer.
 *
 * The live chrome bar preview sits at the bottom of the screen — matching where the
 * browser's real chrome lives — while overflow actions sit directly above it for
 * natural, short one-handed drags and zero empty void.
 */
@Composable
fun ChromeCustomizerOverlay(
    chromeLayout: List<ChromeItem>,
    chromeTheme: ChromeTheme,
    appTheme: AppTheme,
    compactChromeWidth: Boolean,
    swipeUpForMenu: Boolean = true,
    tabCount: Int,
    onLayoutChange: (List<ChromeItem>) -> Unit,
    onCompactWidthChange: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onDismiss)

    val view = LocalView.current
    val density = LocalDensity.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val isDark = resolveIsDark(appTheme, isSystemInDarkTheme())
    val colorScheme = MaterialTheme.colorScheme

    val sanitizedLayout = remember(chromeLayout) { ChromeItem.sanitizeLayout(chromeLayout) }
    var draftLayout by remember { mutableStateOf<List<ChromeItem>?>(null) }
    val activeLayout = draftLayout ?: sanitizedLayout
    val currentLayout by rememberUpdatedState(activeLayout)
    val currentOnLayoutChange by rememberUpdatedState(onLayoutChange)
    val overflowItems = remember(activeLayout) { ChromeItem.overflowItems(activeLayout) }

    var rootOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var barZoneBounds by remember { mutableStateOf(Rect.Zero) }
    val slotBounds = remember { mutableStateMapOf<ChromeItem, Rect>() }

    var activeDrag by remember { mutableStateOf<ActiveDrag?>(null) }
    var hoverInsertIndex by remember { mutableIntStateOf(-1) }
    var hoverSwapTarget by remember { mutableStateOf<ChromeItem?>(null) }
    var isHoveringRemove by remember { mutableStateOf(false) }
    var showRequiredHint by remember { mutableStateOf(false) }

    val barHitSlopPx = with(density) { 28.dp.toPx() }

    fun isInsideBarZone(pointer: Offset): Boolean {
        if (barZoneBounds == Rect.Zero) return false
        return pointer.x >= barZoneBounds.left - barHitSlopPx &&
            pointer.x <= barZoneBounds.right + barHitSlopPx &&
            pointer.y >= barZoneBounds.top - barHitSlopPx &&
            pointer.y <= barZoneBounds.bottom + barHitSlopPx
    }

    fun isPastCenter(pointerX: Float, centerX: Float): Boolean =
        if (isRtl) pointerX < centerX else pointerX > centerX

    fun computeTargetIndex(pointerX: Float, layout: List<ChromeItem>): Int {
        var idx = 0
        for (slot in layout) {
            val rect = slotBounds[slot] ?: continue
            if (isPastCenter(pointerX, rect.center.x)) idx++
        }
        return idx.coerceIn(0, layout.size)
    }

    fun computeSwapTarget(pointerX: Float, layout: List<ChromeItem>): ChromeItem? {
        return layout
            .filter { !it.requiredInBar }
            .minByOrNull { slot ->
                val rect = slotBounds[slot]
                if (rect != null) abs(pointerX - rect.center.x) else Float.MAX_VALUE
            }
    }

    fun updateDragHover(drag: ActiveDrag) {
        val layout = currentLayout
        val inBar = isInsideBarZone(drag.pointerInRoot)
        if (drag.fromBar) {
            hoverInsertIndex = -1
            hoverSwapTarget = null
            if (inBar) {
                isHoveringRemove = false
                showRequiredHint = false
                val currentIdx = layout.indexOf(drag.item)
                if (currentIdx >= 0) {
                    val others = layout.filter { it != drag.item }
                    var targetIdx = 0
                    for (other in others) {
                        val rect = slotBounds[other] ?: continue
                        if (isPastCenter(drag.pointerInRoot.x, rect.center.x)) targetIdx++
                    }
                    if (targetIdx != currentIdx) {
                        val reordered = others.toMutableList().apply {
                            add(targetIdx.coerceIn(0, size), drag.item)
                        }
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        draftLayout = reordered
                    }
                }
            } else {
                if (drag.item.requiredInBar) {
                    isHoveringRemove = false
                    showRequiredHint = true
                } else {
                    isHoveringRemove = true
                    showRequiredHint = false
                }
            }
        } else {
            isHoveringRemove = false
            showRequiredHint = false
            if (inBar) {
                if (layout.size < ChromeItem.MAX_BAR_ITEMS) {
                    hoverSwapTarget = null
                    val nextIdx = computeTargetIndex(drag.pointerInRoot.x, layout)
                    if (nextIdx != hoverInsertIndex) {
                        hoverInsertIndex = nextIdx
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else {
                    hoverInsertIndex = -1
                    val swap = computeSwapTarget(drag.pointerInRoot.x, layout)
                    if (swap != hoverSwapTarget) {
                        hoverSwapTarget = swap
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            } else {
                hoverInsertIndex = -1
                hoverSwapTarget = null
            }
        }
    }

    fun cancelDrag() {
        draftLayout = null
        activeDrag = null
        hoverInsertIndex = -1
        hoverSwapTarget = null
        isHoveringRemove = false
        showRequiredHint = false
    }

    fun finishDrag() {
        val drag = activeDrag
        if (drag != null) {
            val layout = currentLayout
            if (drag.fromBar) {
                if (isHoveringRemove && !drag.item.requiredInBar) {
                    val next = layout.filter { it != drag.item }
                    slotBounds.remove(drag.item)
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    currentOnLayoutChange(next)
                } else if (draftLayout != null) {
                    currentOnLayoutChange(layout)
                }
            } else if (isInsideBarZone(drag.pointerInRoot)) {
                if (layout.size < ChromeItem.MAX_BAR_ITEMS && hoverInsertIndex >= 0) {
                    val next = layout.toMutableList().apply {
                        add(hoverInsertIndex.coerceIn(0, size), drag.item)
                    }
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    currentOnLayoutChange(next)
                } else if (hoverSwapTarget != null) {
                    val target = hoverSwapTarget!!
                    val next = layout.map { if (it == target) drag.item else it }
                    slotBounds.remove(target)
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    currentOnLayoutChange(next)
                }
            }
        }
        cancelDrag()
    }

    fun quickAddFromTray(item: ChromeItem) {
        val layout = currentLayout
        if (item in layout || layout.size >= ChromeItem.MAX_BAR_ITEMS) return
        val menuIdx = layout.indexOf(ChromeItem.MENU)
        val insertAt = if (menuIdx >= 0) menuIdx else layout.size
        val next = layout.toMutableList().apply { add(insertAt, item) }
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        currentOnLayoutChange(next)
    }

    fun quickRemoveFromBar(item: ChromeItem) {
        if (item.requiredInBar) return
        val next = currentLayout.filter { it != item }
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        currentOnLayoutChange(next)
    }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootOriginInRoot = coords.positionInRoot()
            },
        color = colorScheme.surface,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.customizer_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        TextButton(
                            onClick = {
                                cancelDrag()
                                slotBounds.clear()
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onReset()
                            },
                            enabled = activeLayout != ChromeItem.DEFAULT_LAYOUT,
                        ) {
                            Text(stringResource(R.string.customizer_reset))
                        }
                        FilledTonalButton(onClick = onDismiss) {
                            Text(stringResource(R.string.customizer_done))
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.customizer_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 14.dp),
                )

                // Overflow Tray Section ("In three-dots menu") — anchored directly above the bar dock
                // for effortless short thumb drags and balanced vertical composition.
                val trayBorderColor by animateColorAsState(
                    targetValue = if (isHoveringRemove) {
                        colorScheme.error
                    } else {
                        colorScheme.outlineVariant.copy(alpha = 0.35f)
                    },
                    label = "customizer-tray-border",
                )
                val trayBgColor by animateColorAsState(
                    targetValue = if (isHoveringRemove) {
                        colorScheme.errorContainer.copy(alpha = 0.32f)
                    } else {
                        colorScheme.surfaceContainerLow
                    },
                    label = "customizer-tray-bg",
                )

                val trayRows = remember(overflowItems) { overflowItems.chunked(3) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.customizer_menu_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = "${overflowItems.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(trayBgColor)
                                .border(
                                    width = if (isHoveringRemove) 2.dp else 1.dp,
                                    color = trayBorderColor,
                                    shape = RoundedCornerShape(22.dp),
                                )
                                .verticalScroll(rememberScrollState(), enabled = activeDrag == null)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                        AnimatedVisibility(visible = isHoveringRemove) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colorScheme.errorContainer)
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.customizer_drop_to_remove),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.onErrorContainer,
                                )
                            }
                        }

                        trayRows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { item ->
                                    key(item) {
                                        val isDraggingThis = activeDrag?.item == item && activeDrag?.fromBar == false
                                        TrayItemTile(
                                            item = item,
                                            isDragging = isDraggingThis,
                                            canQuickAdd = activeLayout.size < ChromeItem.MAX_BAR_ITEMS && activeDrag == null,
                                            onQuickAdd = { quickAddFromTray(item) },
                                            onStartDrag = { startInRoot ->
                                                if (activeDrag != null) return@TrayItemTile
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                val drag = ActiveDrag(item = item, fromBar = false, pointerInRoot = startInRoot)
                                                activeDrag = drag
                                                updateDragHover(drag)
                                            },
                                            onDragDelta = { delta ->
                                                val current = activeDrag ?: return@TrayItemTile
                                                if (current.item != item) return@TrayItemTile
                                                val next = current.copy(pointerInRoot = current.pointerInRoot + delta)
                                                activeDrag = next
                                                updateDragHover(next)
                                            },
                                            onEndDrag = { if (activeDrag?.item == item) finishDrag() },
                                            onCancelDrag = { if (activeDrag?.item == item) cancelDrag() },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Bottom Live Chrome Bar Dock (anchored right where the real bar lives)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.customizer_bar_label,
                                currentLayout.size,
                                ChromeItem.MAX_BAR_ITEMS,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface,
                        )
                        val statusHint = when {
                            showRequiredHint -> stringResource(R.string.customizer_required_hint)
                            hoverSwapTarget != null -> stringResource(R.string.customizer_bar_full_swap)
                            isHoveringRemove -> stringResource(R.string.customizer_drop_to_remove)
                            swipeUpForMenu -> stringResource(R.string.customizer_required_swipe_hint)
                            else -> null
                        }
                        if (statusHint != null) {
                            Text(
                                text = statusHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isHoveringRemove) colorScheme.error else colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    FilterChip(
                        selected = compactChromeWidth,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onCompactWidthChange(!compactChromeWidth)
                        },
                        label = {
                            Text(
                                text = stringResource(R.string.menu_compact_chrome_width),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                        leadingIcon = if (compactChromeWidth) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else null,
                    )
                }

                val isBarHighlighted = activeDrag != null && (
                    hoverInsertIndex >= 0 ||
                        hoverSwapTarget != null ||
                        (activeDrag?.fromBar == true && !isHoveringRemove)
                    )
                val containerBorderColor by animateColorAsState(
                    targetValue = if (isBarHighlighted) {
                        colorScheme.primary
                    } else {
                        colorScheme.outlineVariant.copy(alpha = 0.42f)
                    },
                    label = "customizer-bar-border",
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(colorScheme.surfaceContainerLow)
                        .border(
                            width = if (isBarHighlighted) 2.dp else 1.dp,
                            color = containerBorderColor,
                            shape = RoundedCornerShape(24.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 18.dp)
                        .onGloballyPositioned { coords ->
                            barZoneBounds = coords.boundsInRoot()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    LiveBarPreview(
                        layout = activeLayout,
                        chromeTheme = chromeTheme,
                        isDark = isDark,
                        compactChromeWidth = compactChromeWidth,
                        tabCount = tabCount,
                        activeDrag = activeDrag,
                        hoverInsertIndex = hoverInsertIndex,
                        hoverSwapTarget = hoverSwapTarget,
                        onSlotPositioned = { item, rect -> slotBounds[item] = rect },
                        onStartDrag = { item, startInRoot ->
                            if (activeDrag != null) return@LiveBarPreview
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            val drag = ActiveDrag(item = item, fromBar = true, pointerInRoot = startInRoot)
                            activeDrag = drag
                            updateDragHover(drag)
                        },
                        onDragDelta = { item, delta ->
                            activeDrag?.let { current ->
                                if (!current.fromBar || current.item != item) return@let
                                val next = current.copy(pointerInRoot = current.pointerInRoot + delta)
                                activeDrag = next
                                updateDragHover(next)
                            }
                        },
                        onEndDrag = { item ->
                            if (activeDrag?.fromBar == true && activeDrag?.item == item) finishDrag()
                        },
                        onCancelDrag = { item ->
                            if (activeDrag?.fromBar == true && activeDrag?.item == item) cancelDrag()
                        },
                        onQuickRemove = {
                            slotBounds.remove(it)
                            quickRemoveFromBar(it)
                        },
                        swipeUpForMenu = swipeUpForMenu,
                    )
                }
            }

            // Floating elevated drag ghost following the pointer across the entire screen
            activeDrag?.let { drag ->
                val ghostWidthPx = with(density) { 126.dp.toPx() }
                val ghostHeightPx = with(density) { 46.dp.toPx() }
                val localOffset = drag.pointerInRoot - rootOriginInRoot
                val ghostX = (localOffset.x - ghostWidthPx * 0.5f).roundToInt()
                val ghostY = (localOffset.y - ghostHeightPx * 1.15f).roundToInt()

                Surface(
                    modifier = Modifier
                        .absoluteOffset { IntOffset(ghostX, ghostY) }
                        .graphicsLayer {
                            scaleX = 1.06f
                            scaleY = 1.06f
                        }
                        .shadow(14.dp, CircleShape),
                    shape = CircleShape,
                    color = if (isHoveringRemove) {
                        colorScheme.errorContainer
                    } else {
                        colorScheme.primaryContainer
                    },
                    border = BorderStroke(
                        1.5.dp,
                        if (isHoveringRemove) colorScheme.error else colorScheme.primary,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = chromeItemIcon(drag.item),
                            contentDescription = null,
                            tint = if (isHoveringRemove) colorScheme.onErrorContainer else colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = chromeItemLabel(drag.item),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isHoveringRemove) colorScheme.onErrorContainer else colorScheme.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveBarPreview(
    layout: List<ChromeItem>,
    chromeTheme: ChromeTheme,
    isDark: Boolean,
    compactChromeWidth: Boolean,
    swipeUpForMenu: Boolean,
    tabCount: Int,
    activeDrag: ActiveDrag?,
    hoverInsertIndex: Int,
    hoverSwapTarget: ChromeItem?,
    onSlotPositioned: (ChromeItem, Rect) -> Unit,
    onStartDrag: (ChromeItem, Offset) -> Unit,
    onDragDelta: (ChromeItem, Offset) -> Unit,
    onEndDrag: (ChromeItem) -> Unit,
    onCancelDrag: (ChromeItem) -> Unit,
    onQuickRemove: (ChromeItem) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val (frostedBg, frostedBorder) = rememberFrostedGlassBrushes(isDark, hasBackdrop = false)
    val (liquidBg, liquidBorder) = rememberLiquidGlassSurfaceStyle(isDark)
    val neutralSurface = if (isDark) Color(0xFF1C1C1E) else Color(0xFFF4F4F4)

    val previewHost = "clearbrowser.dev"
    val previewStyle = if (chromeTheme == ChromeTheme.LIQUID_GLASS) {
        MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp)
    } else {
        MaterialTheme.typography.bodyMedium
    }
    val measuredHostDp = remember(previewHost, previewStyle, density) {
        val px = textMeasurer.measure(
            text = previewHost,
            style = previewStyle,
            maxLines = 1,
            softWrap = false,
        ).size.width
        with(density) { px.toDp() }
    }

    val barModifier = when (chromeTheme) {
        ChromeTheme.CLEAR -> Modifier
            .shadow(10.dp, CircleShape)
            .clip(CircleShape)
            .background(frostedBg)
            .border(BorderStroke(1.dp, frostedBorder), CircleShape)
        ChromeTheme.LIQUID_GLASS -> Modifier
            .shadow(14.dp, CircleShape)
            .clip(CircleShape)
            .background(liquidBg)
            .border(liquidBorder, CircleShape)
        ChromeTheme.ACRYLIC -> Modifier
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(neutralSurface.copy(alpha = 0.88f))
            .border(
                BorderStroke(1.dp, (if (isDark) Color.White else Color.Black).copy(alpha = 0.18f)),
                CircleShape,
            )
        ChromeTheme.MATERIAL -> Modifier
            .shadow(3.dp, CircleShape)
            .clip(CircleShape)
            .background(neutralSurface)
    }

    val buttonSize = if (layout.size >= ChromeItem.MAX_BAR_ITEMS) 36.dp else 38.dp

    BoxWithConstraints(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val available = maxWidth
        val targetWidth = if (compactChromeWidth) {
            val buttonCount = layout.count { it != ChromeItem.ADDRESS }
            val buttonsWidth = (buttonSize + 2.dp) * buttonCount
            val addressWidth = (measuredHostDp + 44.dp).coerceAtLeast(116.dp)
            (buttonsWidth + addressWidth + 16.dp).coerceIn(minOf(available, 140.dp), available)
        } else {
            available
        }
        val animatedWidth by animateDpAsState(
            targetValue = targetWidth,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 420f),
            label = "customizer-preview-width",
        )

        Row(
            modifier = Modifier
                .width(animatedWidth)
                .height(58.dp)
                .then(barModifier)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            layout.forEachIndexed { index, item ->
                if (hoverInsertIndex == index) {
                    InsertSlotIndicator()
                }

                key(item) {
                    val isBeingDragged = activeDrag?.item == item && activeDrag.fromBar
                    val isSwapTarget = hoverSwapTarget == item
                    val slotAlpha by animateFloatAsState(
                        targetValue = if (isBeingDragged) 0.25f else 1f,
                        label = "bar-slot-alpha",
                    )
                    var itemOrigin by remember { mutableStateOf(Offset.Zero) }
                    val currentItem by rememberUpdatedState(item)
                    val currentOnStartDrag by rememberUpdatedState(onStartDrag)
                    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
                    val currentOnEndDrag by rememberUpdatedState(onEndDrag)
                    val currentOnCancelDrag by rememberUpdatedState(onCancelDrag)

                    val dragModifier = Modifier
                        .onGloballyPositioned { coords ->
                            itemOrigin = coords.positionInRoot()
                            onSlotPositioned(currentItem, coords.boundsInRoot())
                        }
                        .pointerInput(item) {
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    currentOnStartDrag(currentItem, itemOrigin + startOffset)
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    currentOnDragDelta(currentItem, dragAmount)
                                },
                                onDragEnd = { currentOnEndDrag(currentItem) },
                                onDragCancel = { currentOnCancelDrag(currentItem) },
                            )
                        }

                    if (item == ChromeItem.ADDRESS) {
                        val addressBg = when (chromeTheme) {
                            ChromeTheme.CLEAR -> if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
                            ChromeTheme.LIQUID_GLASS -> Color.Transparent
                            ChromeTheme.ACRYLIC -> (if (isDark) Color(0xFF28282A) else Color(0xFFEAEAEA)).copy(alpha = 0.72f)
                            ChromeTheme.MATERIAL -> if (isDark) Color(0xFF28282A) else Color(0xFFEAEAEA)
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .padding(horizontal = 2.dp)
                                .alpha(slotAlpha)
                                .clip(CircleShape)
                                .background(addressBg)
                                .then(dragModifier)
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DragIndicator,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = previewHost,
                                style = previewStyle,
                                color = colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        // Outer unclipped slot lets the remove badge sit cleanly on the corner
                        // without overlapping the glyph or getting clipped by CircleShape.
                        Box(
                            modifier = Modifier
                                .size(buttonSize)
                                .alpha(slotAlpha)
                                .then(dragModifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(buttonSize)
                                    .clip(CircleShape)
                                    .then(
                                        if (isSwapTarget) {
                                            Modifier
                                                .background(colorScheme.primaryContainer.copy(alpha = 0.85f))
                                                .border(1.5.dp, colorScheme.primary, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (item == ChromeItem.TABS) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isSwapTarget) {
                                                    colorScheme.primaryContainer
                                                } else if (isDark) {
                                                    Color.White.copy(alpha = 0.12f)
                                                } else {
                                                    Color.Black.copy(alpha = 0.08f)
                                                },
                                            )
                                            .border(
                                                1.dp,
                                                if (isDark) Color.White.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.22f),
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = if (tabCount > 99) "99+" else tabCount.toString(),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.sp,
                                            ),
                                            color = if (isSwapTarget) colorScheme.onPrimaryContainer else colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                } else {
                                    val isHiddenMenu = swipeUpForMenu && item == ChromeItem.MENU
                                    Icon(
                                        imageVector = chromeItemIcon(item),
                                        contentDescription = if (isHiddenMenu) {
                                            stringResource(R.string.customizer_required_swipe_hint)
                                        } else {
                                            chromeItemLabel(item)
                                        },
                                        tint = if (isSwapTarget) {
                                            colorScheme.onPrimaryContainer
                                        } else {
                                            colorScheme.onSurface.copy(alpha = if (isHiddenMenu) 0.35f else 1f)
                                        },
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }

                            if (!item.requiredInBar && activeDrag == null) {
                                val removeDesc = stringResource(R.string.customizer_remove_item, chromeItemLabel(item))
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 4.dp, y = (-4).dp)
                                        .size(22.dp)
                                        .clickable { onQuickRemove(item) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                            .background(colorScheme.surfaceContainerHighest)
                                            .border(1.dp, colorScheme.surface, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = removeDesc,
                                            tint = colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(10.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (hoverInsertIndex == layout.size) {
                InsertSlotIndicator()
            }
        }
    }
}

@Composable
private fun InsertSlotIndicator() {
    Box(
        modifier = Modifier
            .width(4.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
    )
}

@Composable
private fun TrayItemTile(
    item: ChromeItem,
    isDragging: Boolean,
    canQuickAdd: Boolean,
    onQuickAdd: () -> Unit,
    onStartDrag: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val tileAlpha by animateFloatAsState(
        targetValue = when {
            isDragging -> 0.25f
            !canQuickAdd -> 0.68f
            else -> 1f
        },
        label = "tray-tile-alpha",
    )
    var tileOrigin by remember { mutableStateOf(Offset.Zero) }
    val currentOnStartDrag by rememberUpdatedState(onStartDrag)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnEndDrag by rememberUpdatedState(onEndDrag)
    val currentOnCancelDrag by rememberUpdatedState(onCancelDrag)

    Surface(
        modifier = modifier
            .height(64.dp)
            .alpha(tileAlpha)
            .onGloballyPositioned { coords ->
                tileOrigin = coords.positionInRoot()
            }
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = canQuickAdd, onClick = onQuickAdd)
            .pointerInput(item) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { startOffset ->
                        currentOnStartDrag(tileOrigin + startOffset)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentOnDragDelta(dragAmount)
                    },
                    onDragEnd = { currentOnEndDrag() },
                    onDragCancel = { currentOnCancelDrag() },
                )
            },
        shape = RoundedCornerShape(16.dp),
        color = colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = chromeItemIcon(item),
                contentDescription = null,
                tint = colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = chromeItemLabel(item),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
