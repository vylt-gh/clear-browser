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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
    ChromeItem.SHARE -> stringResource(R.string.chrome_item_share_short)
    ChromeItem.COPY_LINK -> stringResource(R.string.menu_copy_link)
    ChromeItem.HIDE_CHROME -> stringResource(R.string.chrome_item_hide_short)
    ChromeItem.CUSTOMIZE -> stringResource(R.string.chrome_item_customize_short)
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
    ChromeItem.SHARE -> Icons.Rounded.Share
    ChromeItem.COPY_LINK -> Icons.Rounded.ContentCopy
    ChromeItem.HIDE_CHROME -> Icons.Rounded.ExpandMore
    ChromeItem.CUSTOMIZE -> Icons.Rounded.Tune
    ChromeItem.SETTINGS -> Icons.Rounded.Settings
}

private enum class DragZone {
    BAR,
    GRID,
    LIST,
    FOOTER,
}

private data class ActiveDrag(
    val item: ChromeItem,
    val fromZone: DragZone,
    val pointerInRoot: Offset,
)

/**
 * Inserts [item] into [fullList] at the position corresponding to [visibleInsertIdx]
 * inside [visibleWithoutItem], preserving the order of hidden (currently-on-bar) items.
 */
private fun insertRelativeToVisible(
    fullList: List<ChromeItem>,
    visibleWithoutItem: List<ChromeItem>,
    item: ChromeItem,
    visibleInsertIdx: Int,
): List<ChromeItem> {
    val result = fullList.filter { it != item }.toMutableList()
    val clamped = visibleInsertIdx.coerceIn(0, visibleWithoutItem.size)
    val fullInsertIdx = when {
        visibleWithoutItem.isEmpty() -> result.size
        clamped < visibleWithoutItem.size -> {
            val anchor = visibleWithoutItem[clamped]
            val idx = result.indexOf(anchor)
            if (idx >= 0) idx else result.size
        }
        else -> {
            val anchor = visibleWithoutItem.last()
            val idx = result.indexOf(anchor)
            if (idx >= 0) idx + 1 else result.size
        }
    }
    result.add(fullInsertIdx.coerceIn(0, result.size), item)
    return result
}

/**
 * Full-screen bottom-anchored WYSIWYG drag-and-drop customizer for both the
 * Chrome bar and the Quick menu (Grid pills, List rows, and Footer items).
 *
 * Every item in every zone supports immediate dragging — zero long-press delay,
 * zero wasted space, and instant visual feedback across zones.
 */
@Composable
fun ChromeCustomizerOverlay(
    chromeLayout: List<ChromeItem>,
    quickMenuGridLayout: List<ChromeItem> = ChromeItem.DEFAULT_QUICK_MENU_GRID,
    quickMenuListLayout: List<ChromeItem> = ChromeItem.DEFAULT_QUICK_MENU_LIST,
    chromeTheme: ChromeTheme,
    appTheme: AppTheme,
    compactChromeWidth: Boolean,
    swipeUpForMenu: Boolean = false,
    tabCount: Int,
    onLayoutChange: (List<ChromeItem>) -> Unit,
    onQuickMenuLayoutsChange: (List<ChromeItem>, List<ChromeItem>) -> Unit = { _, _ -> },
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

    val sanitizedBar = remember(chromeLayout) { ChromeItem.sanitizeLayout(chromeLayout) }
    val (sanitizedGrid, sanitizedList) = remember(quickMenuGridLayout, quickMenuListLayout) {
        ChromeItem.sanitizeQuickMenuLayouts(quickMenuGridLayout, quickMenuListLayout)
    }

    var draftBarLayout by remember { mutableStateOf<List<ChromeItem>?>(null) }
    val activeBar = draftBarLayout ?: sanitizedBar
    val sections = remember(activeBar, sanitizedGrid, sanitizedList) {
        ChromeItem.resolveQuickMenuSections(
            barLayout = activeBar,
            gridLayout = sanitizedGrid,
            listLayout = sanitizedList,
        )
    }

    val currentBar by rememberUpdatedState(activeBar)
    val currentGrid by rememberUpdatedState(sanitizedGrid)
    val currentList by rememberUpdatedState(sanitizedList)
    val currentSections by rememberUpdatedState(sections)
    val currentOnLayoutChange by rememberUpdatedState(onLayoutChange)
    val currentOnQuickMenuChange by rememberUpdatedState(onQuickMenuLayoutsChange)

    val isModified = activeBar != ChromeItem.DEFAULT_LAYOUT ||
        sanitizedGrid != ChromeItem.DEFAULT_QUICK_MENU_GRID ||
        sanitizedList != ChromeItem.DEFAULT_QUICK_MENU_LIST

    var rootOriginInRoot by remember { mutableStateOf(Offset.Zero) }
    var barZoneBounds by remember { mutableStateOf(Rect.Zero) }
    var gridZoneBounds by remember { mutableStateOf(Rect.Zero) }
    var listZoneBounds by remember { mutableStateOf(Rect.Zero) }
    var footerZoneBounds by remember { mutableStateOf(Rect.Zero) }

    val barSlotBounds = remember { mutableStateMapOf<ChromeItem, Rect>() }
    val gridSlotBounds = remember { mutableStateMapOf<ChromeItem, Rect>() }
    val listSlotBounds = remember { mutableStateMapOf<ChromeItem, Rect>() }

    var activeDrag by remember { mutableStateOf<ActiveDrag?>(null) }
    var hoverZone by remember { mutableStateOf<DragZone?>(null) }
    var hoverBarInsertIndex by remember { mutableIntStateOf(-1) }
    var hoverBarSwapTarget by remember { mutableStateOf<ChromeItem?>(null) }
    var hoverGridInsertIndex by remember { mutableIntStateOf(-1) }
    var hoverListInsertIndex by remember { mutableIntStateOf(-1) }
    var showRequiredHint by remember { mutableStateOf(false) }

    val barHitSlopPx = with(density) { 20.dp.toPx() }
    val menuHitSlopPx = with(density) { 10.dp.toPx() }
    val gridRowThresholdPx = with(density) { 30.dp.toPx() }

    fun Rect.containsWithSlop(point: Offset, slop: Float): Boolean {
        if (this == Rect.Zero) return false
        return point.x >= left - slop &&
            point.x <= right + slop &&
            point.y >= top - slop &&
            point.y <= bottom + slop
    }

    fun isPastCenterX(pointerX: Float, centerX: Float): Boolean =
        if (isRtl) pointerX < centerX else pointerX > centerX

    fun resolveHoverZone(pointer: Offset): DragZone? = when {
        barZoneBounds.containsWithSlop(pointer, 0f) -> DragZone.BAR
        gridZoneBounds.containsWithSlop(pointer, 0f) -> DragZone.GRID
        listZoneBounds.containsWithSlop(pointer, 0f) -> DragZone.LIST
        footerZoneBounds.containsWithSlop(pointer, 0f) -> DragZone.FOOTER
        barZoneBounds.containsWithSlop(pointer, barHitSlopPx) -> DragZone.BAR
        gridZoneBounds.containsWithSlop(pointer, menuHitSlopPx) -> DragZone.GRID
        listZoneBounds.containsWithSlop(pointer, menuHitSlopPx) -> DragZone.LIST
        footerZoneBounds.containsWithSlop(pointer, menuHitSlopPx) -> DragZone.FOOTER
        else -> null
    }

    fun computeBarInsertIndex(pointerX: Float, layout: List<ChromeItem>): Int {
        var idx = 0
        for (slot in layout) {
            val rect = barSlotBounds[slot] ?: continue
            if (isPastCenterX(pointerX, rect.center.x)) idx++
        }
        return idx.coerceIn(0, layout.size)
    }

    fun computeBarSwapTarget(pointerX: Float, layout: List<ChromeItem>): ChromeItem? =
        layout
            .filter { !it.requiredInBar }
            .minByOrNull { slot ->
                val rect = barSlotBounds[slot]
                if (rect != null) abs(pointerX - rect.center.x) else Float.MAX_VALUE
            }

    fun computeGridInsertIndex(pointer: Offset, items: List<ChromeItem>): Int {
        var idx = 0
        for (item in items) {
            val rect = gridSlotBounds[item] ?: continue
            val belowRow = pointer.y > rect.center.y + gridRowThresholdPx
            val inRowPastCenter = abs(pointer.y - rect.center.y) <= gridRowThresholdPx &&
                isPastCenterX(pointer.x, rect.center.x)
            if (belowRow || inRowPastCenter) idx++
        }
        return idx.coerceIn(0, items.size)
    }

    fun computeListInsertIndex(pointerY: Float, items: List<ChromeItem>): Int {
        var idx = 0
        for (item in items) {
            val rect = listSlotBounds[item] ?: continue
            if (pointerY > rect.center.y) idx++
        }
        return idx.coerceIn(0, items.size)
    }

    fun clearHover() {
        hoverZone = null
        hoverBarInsertIndex = -1
        hoverBarSwapTarget = null
        hoverGridInsertIndex = -1
        hoverListInsertIndex = -1
        showRequiredHint = false
    }

    fun updateDragHover(drag: ActiveDrag) {
        val bar = currentBar
        val visSections = currentSections
        val targetZone = resolveHoverZone(drag.pointerInRoot)
        val prevZone = hoverZone
        val prevBarInsert = hoverBarInsertIndex
        val prevBarSwap = hoverBarSwapTarget
        val prevGridInsert = hoverGridInsertIndex
        val prevListInsert = hoverListInsertIndex

        hoverZone = targetZone
        hoverBarInsertIndex = -1
        hoverBarSwapTarget = null
        hoverGridInsertIndex = -1
        hoverListInsertIndex = -1
        showRequiredHint = false

        when (targetZone) {
            DragZone.BAR -> {
                if (drag.fromZone == DragZone.BAR) {
                    val currentIdx = bar.indexOf(drag.item)
                    if (currentIdx >= 0) {
                        val others = bar.filter { it != drag.item }
                        val targetIdx = computeBarInsertIndex(drag.pointerInRoot.x, others)
                        if (targetIdx != currentIdx) {
                            val reordered = others.toMutableList().apply {
                                add(targetIdx.coerceIn(0, size), drag.item)
                            }
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            draftBarLayout = reordered
                        }
                    }
                } else if (bar.size < ChromeItem.MAX_BAR_ITEMS) {
                    val nextIdx = computeBarInsertIndex(drag.pointerInRoot.x, bar)
                    hoverBarInsertIndex = nextIdx
                    if (nextIdx != prevBarInsert || targetZone != prevZone) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else {
                    val swap = computeBarSwapTarget(drag.pointerInRoot.x, bar)
                    hoverBarSwapTarget = swap
                    if (swap != prevBarSwap || targetZone != prevZone) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            DragZone.GRID -> {
                if (drag.item.requiredInBar) {
                    showRequiredHint = true
                } else {
                    val others = visSections.grid.filter { it != drag.item }
                    val nextIdx = computeGridInsertIndex(drag.pointerInRoot, others)
                    hoverGridInsertIndex = nextIdx
                    if (nextIdx != prevGridInsert || targetZone != prevZone) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            DragZone.LIST -> {
                if (drag.item.requiredInBar) {
                    showRequiredHint = true
                } else {
                    val others = visSections.list.filter { it != drag.item }
                    val nextIdx = computeListInsertIndex(drag.pointerInRoot.y, others)
                    hoverListInsertIndex = nextIdx
                    if (nextIdx != prevListInsert || targetZone != prevZone) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
            }
            DragZone.FOOTER -> {
                if (drag.item.requiredInBar) {
                    showRequiredHint = true
                } else if (targetZone != prevZone) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            null -> {
                if (drag.item.requiredInBar) {
                    showRequiredHint = true
                }
            }
        }
    }

    fun cancelDrag() {
        draftBarLayout = null
        activeDrag = null
        clearHover()
    }

    fun finishDrag() {
        val drag = activeDrag
        if (drag != null) {
            val bar = currentBar
            val grid = currentGrid
            val list = currentList
            val visSections = currentSections
            val targetZone = resolveHoverZone(drag.pointerInRoot)

            when {
                drag.fromZone == DragZone.BAR && targetZone == DragZone.BAR -> {
                    if (draftBarLayout != null) {
                        currentOnLayoutChange(bar)
                    }
                }
                drag.fromZone == DragZone.BAR && targetZone != null && !drag.item.requiredInBar -> {
                    val nextBar = bar.filter { it != drag.item }
                    barSlotBounds.remove(drag.item)
                    when (targetZone) {
                        DragZone.GRID -> {
                            val visOthers = visSections.grid.filter { it != drag.item }
                            val insertIdx = computeGridInsertIndex(drag.pointerInRoot, visOthers)
                            val nextGrid = insertRelativeToVisible(grid, visOthers, drag.item, insertIdx)
                            val nextList = list.filter { it != drag.item }
                            currentOnQuickMenuChange(nextGrid, nextList)
                        }
                        DragZone.LIST -> {
                            val visOthers = visSections.list.filter { it != drag.item }
                            val insertIdx = computeListInsertIndex(drag.pointerInRoot.y, visOthers)
                            val nextList = insertRelativeToVisible(list, visOthers, drag.item, insertIdx)
                            val nextGrid = grid.filter { it != drag.item }
                            currentOnQuickMenuChange(nextGrid, nextList)
                        }
                        DragZone.FOOTER -> {
                            if (drag.item in ChromeItem.DEFAULT_QUICK_MENU_FOOTER) {
                                currentOnQuickMenuChange(
                                    grid.filter { it != drag.item },
                                    list.filter { it != drag.item },
                                )
                            }
                        }
                        DragZone.BAR -> Unit
                    }
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    currentOnLayoutChange(nextBar)
                }
                drag.fromZone != DragZone.BAR && targetZone == DragZone.BAR -> {
                    if (bar.size < ChromeItem.MAX_BAR_ITEMS) {
                        val insertIdx = computeBarInsertIndex(drag.pointerInRoot.x, bar)
                        val nextBar = bar.toMutableList().apply {
                            add(insertIdx.coerceIn(0, size), drag.item)
                        }
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentOnLayoutChange(nextBar)
                    } else {
                        val swap = computeBarSwapTarget(drag.pointerInRoot.x, bar)
                        if (swap != null) {
                            val nextBar = bar.map { if (it == swap) drag.item else it }
                            barSlotBounds.remove(swap)
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            currentOnLayoutChange(nextBar)
                        }
                    }
                }
                drag.fromZone != DragZone.BAR && targetZone == DragZone.GRID -> {
                    val visOthers = visSections.grid.filter { it != drag.item }
                    val insertIdx = computeGridInsertIndex(drag.pointerInRoot, visOthers)
                    val nextGrid = insertRelativeToVisible(grid, visOthers, drag.item, insertIdx)
                    val nextList = list.filter { it != drag.item }
                    if (nextGrid != grid || nextList != list) {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentOnQuickMenuChange(nextGrid, nextList)
                    }
                }
                drag.fromZone != DragZone.BAR && targetZone == DragZone.LIST -> {
                    val visOthers = visSections.list.filter { it != drag.item }
                    val insertIdx = computeListInsertIndex(drag.pointerInRoot.y, visOthers)
                    val nextList = insertRelativeToVisible(list, visOthers, drag.item, insertIdx)
                    val nextGrid = grid.filter { it != drag.item }
                    if (nextGrid != grid || nextList != list) {
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        currentOnQuickMenuChange(nextGrid, nextList)
                    }
                }
                drag.fromZone != DragZone.BAR && targetZone == DragZone.FOOTER -> {
                    if (drag.item in ChromeItem.DEFAULT_QUICK_MENU_FOOTER) {
                        val nextGrid = grid.filter { it != drag.item }
                        val nextList = list.filter { it != drag.item }
                        if (nextGrid != grid || nextList != list) {
                            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            currentOnQuickMenuChange(nextGrid, nextList)
                        }
                    }
                }
            }
        }
        cancelDrag()
    }

    fun quickRemoveFromBar(item: ChromeItem) {
        if (item.requiredInBar) return
        val next = currentBar.filter { it != item }
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        currentOnLayoutChange(next)
    }

    fun startDragFrom(item: ChromeItem, zone: DragZone, startInRoot: Offset) {
        if (activeDrag != null) return
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val drag = ActiveDrag(item = item, fromZone = zone, pointerInRoot = startInRoot)
        activeDrag = drag
        updateDragHover(drag)
    }

    fun updateDragDelta(item: ChromeItem, fromZone: DragZone, delta: Offset) {
        val current = activeDrag ?: return
        if (current.item != item || current.fromZone != fromZone) return
        val next = current.copy(pointerInRoot = current.pointerInRoot + delta)
        activeDrag = next
        updateDragHover(next)
    }

    val isHoveringRemoveFromBar = activeDrag != null &&
        activeDrag?.fromZone == DragZone.BAR &&
        activeDrag?.item?.requiredInBar == false &&
        hoverZone != null &&
        hoverZone != DragZone.BAR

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
                    .padding(horizontal = 16.dp),
            ) {
                // Compact Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.customizer_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        TextButton(
                            onClick = {
                                cancelDrag()
                                barSlotBounds.clear()
                                gridSlotBounds.clear()
                                listSlotBounds.clear()
                                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onReset()
                            },
                            enabled = isModified,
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 10.dp),
                )

                // Live Quick Menu Preview Card (Grid + List + Footer), anchored directly above the bar dock
                val totalMenuCount = sections.grid.size + sections.list.size + sections.footer.size
                val isGridHighlighted = activeDrag != null &&
                    !activeDrag!!.item.requiredInBar &&
                    hoverZone == DragZone.GRID
                val isListHighlighted = activeDrag != null &&
                    !activeDrag!!.item.requiredInBar &&
                    hoverZone == DragZone.LIST
                val isFooterEligible = activeDrag != null &&
                    activeDrag!!.item in ChromeItem.DEFAULT_QUICK_MENU_FOOTER
                val isFooterHighlighted = isFooterEligible && hoverZone == DragZone.FOOTER

                val gridBorderColor by animateColorAsState(
                    targetValue = when {
                        isGridHighlighted && activeDrag?.fromZone == DragZone.BAR -> colorScheme.error
                        isGridHighlighted -> colorScheme.primary
                        else -> Color.Transparent
                    },
                    label = "customizer-grid-border",
                )
                val gridBgColor by animateColorAsState(
                    targetValue = when {
                        isGridHighlighted && activeDrag?.fromZone == DragZone.BAR ->
                            colorScheme.errorContainer.copy(alpha = 0.25f)
                        isGridHighlighted -> colorScheme.primaryContainer.copy(alpha = 0.28f)
                        else -> Color.Transparent
                    },
                    label = "customizer-grid-bg",
                )
                val listBorderColor by animateColorAsState(
                    targetValue = when {
                        isListHighlighted && activeDrag?.fromZone == DragZone.BAR -> colorScheme.error
                        isListHighlighted -> colorScheme.primary
                        else -> Color.Transparent
                    },
                    label = "customizer-list-border",
                )
                val listBgColor by animateColorAsState(
                    targetValue = when {
                        isListHighlighted && activeDrag?.fromZone == DragZone.BAR ->
                            colorScheme.errorContainer.copy(alpha = 0.25f)
                        isListHighlighted -> colorScheme.primaryContainer.copy(alpha = 0.28f)
                        else -> Color.Transparent
                    },
                    label = "customizer-list-bg",
                )
                val footerBgColor by animateColorAsState(
                    targetValue = if (isFooterHighlighted) {
                        colorScheme.primaryContainer.copy(alpha = 0.35f)
                    } else {
                        Color.Transparent
                    },
                    label = "customizer-footer-bg",
                )

                val menuBorderColor by animateColorAsState(
                    targetValue = when {
                        isHoveringRemoveFromBar -> colorScheme.error.copy(alpha = 0.85f)
                        else -> colorScheme.outlineVariant.copy(alpha = 0.42f)
                    },
                    label = "customizer-menu-border",
                )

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
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.customizer_menu_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = "$totalMenuCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(22.dp))
                                .background(colorScheme.surfaceContainerLow)
                                .border(
                                    width = if (isHoveringRemoveFromBar) 1.5.dp else 1.dp,
                                    color = menuBorderColor,
                                    shape = RoundedCornerShape(22.dp),
                                )
                                .verticalScroll(rememberScrollState(), enabled = activeDrag == null)
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                        ) {
                            // 1. QUICK MENU GRID ZONE
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(gridBgColor)
                                    .border(
                                        width = if (isGridHighlighted) 1.5.dp else 0.dp,
                                        color = gridBorderColor,
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .onGloballyPositioned { gridZoneBounds = it.boundsInRoot() }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                ZoneSectionLabel(
                                    title = stringResource(R.string.customizer_grid_label),
                                    count = sections.grid.size,
                                    highlighted = isGridHighlighted,
                                    isRemove = isGridHighlighted && activeDrag?.fromZone == DragZone.BAR,
                                )
                                Spacer(modifier = Modifier.height(6.dp))

                                if (sections.grid.isEmpty()) {
                                    EmptyZonePlaceholder(
                                        text = stringResource(R.string.customizer_empty_grid),
                                        highlighted = isGridHighlighted,
                                        modifier = Modifier.height(52.dp),
                                    )
                                } else {
                                    val gridRows = remember(sections.grid) { sections.grid.chunked(4) }
                                    val gridWithoutDragged = remember(sections.grid, activeDrag) {
                                        if (activeDrag?.fromZone == DragZone.GRID) {
                                            sections.grid.filter { it != activeDrag?.item }
                                        } else {
                                            sections.grid
                                        }
                                    }
                                    val insertAnchorIdx = if (isGridHighlighted) hoverGridInsertIndex else -1

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        gridRows.forEach { rowItems ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                verticalAlignment = Alignment.Top,
                                            ) {
                                                rowItems.forEach { item ->
                                                    val isBeingDragged = activeDrag?.item == item && activeDrag?.fromZone == DragZone.GRID
                                                    val effectiveIdx = if (isBeingDragged) -1 else gridWithoutDragged.indexOf(item)
                                                    val showInsertBefore = insertAnchorIdx >= 0 && effectiveIdx == insertAnchorIdx
                                                    val showInsertAfter = insertAnchorIdx >= 0 &&
                                                        effectiveIdx == gridWithoutDragged.lastIndex &&
                                                        insertAnchorIdx == gridWithoutDragged.size

                                                    key(item) {
                                                        DisposableEffect(item) {
                                                            onDispose { gridSlotBounds.remove(item) }
                                                        }
                                                        Box(
                                                            modifier = Modifier.weight(1f),
                                                            contentAlignment = Alignment.TopCenter,
                                                        ) {
                                                            if (showInsertBefore) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .align(Alignment.CenterStart)
                                                                        .width(3.dp)
                                                                        .height(36.dp)
                                                                        .clip(CircleShape)
                                                                        .background(colorScheme.primary),
                                                                )
                                                            }
                                                            GridItemPill(
                                                                item = item,
                                                                isDragging = isBeingDragged,
                                                                isDark = isDark,
                                                                chromeTheme = chromeTheme,
                                                                onPositioned = { gridSlotBounds[item] = it },
                                                                onStartDrag = { start -> startDragFrom(item, DragZone.GRID, start) },
                                                                onDragDelta = { delta -> updateDragDelta(item, DragZone.GRID, delta) },
                                                                onEndDrag = {
                                                                    if (activeDrag?.item == item && activeDrag?.fromZone == DragZone.GRID) {
                                                                        finishDrag()
                                                                    }
                                                                },
                                                                onCancelDrag = {
                                                                    if (activeDrag?.item == item && activeDrag?.fromZone == DragZone.GRID) {
                                                                        cancelDrag()
                                                                    }
                                                                },
                                                            )
                                                            if (showInsertAfter) {
                                                                Box(
                                                                    modifier = Modifier
                                                                        .align(Alignment.CenterEnd)
                                                                        .width(3.dp)
                                                                        .height(36.dp)
                                                                        .clip(CircleShape)
                                                                        .background(colorScheme.primary),
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                repeat(4 - rowItems.size) {
                                                    Spacer(modifier = Modifier.weight(1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                                thickness = 0.7.dp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )

                            // 2. QUICK MENU LIST ZONE
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(listBgColor)
                                    .border(
                                        width = if (isListHighlighted) 1.5.dp else 0.dp,
                                        color = listBorderColor,
                                        shape = RoundedCornerShape(16.dp),
                                    )
                                    .onGloballyPositioned { listZoneBounds = it.boundsInRoot() }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                            ) {
                                ZoneSectionLabel(
                                    title = stringResource(R.string.customizer_list_label),
                                    count = sections.list.size,
                                    highlighted = isListHighlighted,
                                    isRemove = isListHighlighted && activeDrag?.fromZone == DragZone.BAR,
                                )
                                Spacer(modifier = Modifier.height(4.dp))

                                if (sections.list.isEmpty()) {
                                    EmptyZonePlaceholder(
                                        text = stringResource(R.string.customizer_empty_list),
                                        highlighted = isListHighlighted,
                                        modifier = Modifier.height(42.dp),
                                    )
                                } else {
                                    val listWithoutDragged = remember(sections.list, activeDrag) {
                                        if (activeDrag?.fromZone == DragZone.LIST) {
                                            sections.list.filter { it != activeDrag?.item }
                                        } else {
                                            sections.list
                                        }
                                    }
                                    val insertAnchorIdx = if (isListHighlighted) hoverListInsertIndex else -1

                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        sections.list.forEach { item ->
                                            val isBeingDragged = activeDrag?.item == item && activeDrag?.fromZone == DragZone.LIST
                                            val effectiveIdx = if (isBeingDragged) -1 else listWithoutDragged.indexOf(item)
                                            if (insertAnchorIdx >= 0 && effectiveIdx == insertAnchorIdx) {
                                                ListInsertIndicator()
                                            }
                                            key(item) {
                                                DisposableEffect(item) {
                                                    onDispose { listSlotBounds.remove(item) }
                                                }
                                                ListItemRow(
                                                    item = item,
                                                    isDragging = isBeingDragged,
                                                    onPositioned = { listSlotBounds[item] = it },
                                                    onStartDrag = { start -> startDragFrom(item, DragZone.LIST, start) },
                                                    onDragDelta = { delta -> updateDragDelta(item, DragZone.LIST, delta) },
                                                    onEndDrag = {
                                                        if (activeDrag?.item == item && activeDrag?.fromZone == DragZone.LIST) {
                                                            finishDrag()
                                                        }
                                                    },
                                                    onCancelDrag = {
                                                        if (activeDrag?.item == item && activeDrag?.fromZone == DragZone.LIST) {
                                                            cancelDrag()
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                        if (insertAnchorIdx >= 0 && insertAnchorIdx == listWithoutDragged.size) {
                                            ListInsertIndicator()
                                        }
                                    }
                                }
                            }

                            // 3. QUICK MENU FOOTER ZONE (Hide bar / Customize / Settings)
                            val showFooterZone = sections.footer.isNotEmpty() || isFooterEligible
                            AnimatedVisibility(visible = showFooterZone) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    HorizontalDivider(
                                        color = colorScheme.outlineVariant.copy(alpha = 0.35f),
                                        thickness = 0.7.dp,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(footerBgColor)
                                            .border(
                                                width = if (isFooterHighlighted) 1.5.dp else 0.dp,
                                                color = if (isFooterHighlighted) colorScheme.primary else Color.Transparent,
                                                shape = RoundedCornerShape(14.dp),
                                            )
                                            .onGloballyPositioned { footerZoneBounds = it.boundsInRoot() }
                                            .padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (sections.footer.isEmpty()) {
                                            Text(
                                                text = stringResource(R.string.customizer_footer_label),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isFooterHighlighted) colorScheme.primary else colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                            )
                                        } else {
                                            sections.footer.forEach { item ->
                                                key(item) {
                                                    FooterItemPill(
                                                        item = item,
                                                        isDragging = activeDrag?.item == item && activeDrag?.fromZone == DragZone.FOOTER,
                                                        onStartDrag = { start -> startDragFrom(item, DragZone.FOOTER, start) },
                                                        onDragDelta = { delta -> updateDragDelta(item, DragZone.FOOTER, delta) },
                                                        onEndDrag = {
                                                            if (activeDrag?.item == item && activeDrag?.fromZone == DragZone.FOOTER) {
                                                                finishDrag()
                                                            }
                                                        },
                                                        onCancelDrag = {
                                                            if (activeDrag?.item == item && activeDrag?.fromZone == DragZone.FOOTER) {
                                                                cancelDrag()
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (!showFooterZone) {
                                // Clear stale bounds when footer zone is hidden
                                DisposableEffect(Unit) {
                                    footerZoneBounds = Rect.Zero
                                    onDispose { }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Bottom Live Chrome Bar Dock
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                R.string.customizer_bar_label,
                                currentBar.size,
                                ChromeItem.MAX_BAR_ITEMS,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = colorScheme.onSurface,
                        )
                        val statusHint = when {
                            showRequiredHint -> stringResource(R.string.customizer_required_hint)
                            hoverBarSwapTarget != null -> stringResource(R.string.customizer_bar_full_swap)
                            isHoveringRemoveFromBar -> stringResource(R.string.customizer_drop_to_remove)
                            swipeUpForMenu -> stringResource(R.string.customizer_required_swipe_hint)
                            else -> null
                        }
                        if (statusHint != null) {
                            Text(
                                text = statusHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isHoveringRemoveFromBar) colorScheme.error else colorScheme.primary,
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
                    hoverBarInsertIndex >= 0 ||
                        hoverBarSwapTarget != null ||
                        (activeDrag?.fromZone == DragZone.BAR && hoverZone == DragZone.BAR)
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
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(colorScheme.surfaceContainerLow)
                        .border(
                            width = if (isBarHighlighted) 2.dp else 1.dp,
                            color = containerBorderColor,
                            shape = RoundedCornerShape(24.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                        .onGloballyPositioned { coords ->
                            barZoneBounds = coords.boundsInRoot()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    LiveBarPreview(
                        layout = activeBar,
                        chromeTheme = chromeTheme,
                        isDark = isDark,
                        compactChromeWidth = compactChromeWidth,
                        tabCount = tabCount,
                        activeDrag = activeDrag,
                        hoverInsertIndex = hoverBarInsertIndex,
                        hoverSwapTarget = hoverBarSwapTarget,
                        onSlotPositioned = { item, rect -> barSlotBounds[item] = rect },
                        onStartDrag = { item, startInRoot ->
                            startDragFrom(item, DragZone.BAR, startInRoot)
                        },
                        onDragDelta = { item, delta ->
                            updateDragDelta(item, DragZone.BAR, delta)
                        },
                        onEndDrag = { item ->
                            if (activeDrag?.fromZone == DragZone.BAR && activeDrag?.item == item) finishDrag()
                        },
                        onCancelDrag = { item ->
                            if (activeDrag?.fromZone == DragZone.BAR && activeDrag?.item == item) cancelDrag()
                        },
                        onQuickRemove = {
                            barSlotBounds.remove(it)
                            quickRemoveFromBar(it)
                        },
                        swipeUpForMenu = swipeUpForMenu,
                    )
                }
            }

            // Floating elevated drag ghost following the pointer across all zones
            activeDrag?.let { drag ->
                val ghostWidthPx = with(density) { 128.dp.toPx() }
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
                    color = if (isHoveringRemoveFromBar) {
                        colorScheme.errorContainer
                    } else {
                        colorScheme.primaryContainer
                    },
                    border = BorderStroke(
                        1.5.dp,
                        if (isHoveringRemoveFromBar) colorScheme.error else colorScheme.primary,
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
                            tint = if (isHoveringRemoveFromBar) colorScheme.onErrorContainer else colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = chromeItemLabel(drag.item),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isHoveringRemoveFromBar) colorScheme.onErrorContainer else colorScheme.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoneSectionLabel(
    title: String,
    count: Int,
    highlighted: Boolean,
    isRemove: Boolean,
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                fontSize = 10.5.sp,
            ),
            color = when {
                isRemove -> colorScheme.error
                highlighted -> colorScheme.primary
                else -> colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
            },
        )
        Text(
            text = "$count",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = when {
                isRemove -> colorScheme.error
                highlighted -> colorScheme.primary
                else -> colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
            },
        )
    }
}

@Composable
private fun EmptyZonePlaceholder(
    text: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (highlighted) {
                    colorScheme.primary.copy(alpha = 0.10f)
                } else {
                    colorScheme.surfaceContainerHigh.copy(alpha = 0.55f)
                },
            )
            .border(
                width = 1.dp,
                color = if (highlighted) colorScheme.primary else colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) colorScheme.primary else colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun GridItemPill(
    item: ChromeItem,
    isDragging: Boolean,
    isDark: Boolean,
    chromeTheme: ChromeTheme,
    onPositioned: (Rect) -> Unit,
    onStartDrag: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val pillAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0.25f else 1f,
        label = "grid-pill-alpha",
    )
    val pillBg = when (chromeTheme) {
        ChromeTheme.LIQUID_GLASS, ChromeTheme.CLEAR, ChromeTheme.ACRYLIC ->
            if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
        ChromeTheme.MATERIAL -> colorScheme.surfaceContainerHighest
    }
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    val currentOnStartDrag by rememberUpdatedState(onStartDrag)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnEndDrag by rememberUpdatedState(onEndDrag)
    val currentOnCancelDrag by rememberUpdatedState(onCancelDrag)

    Column(
        modifier = Modifier
            .alpha(pillAlpha)
            .onGloballyPositioned { coords ->
                originInRoot = coords.positionInRoot()
                onPositioned(coords.boundsInRoot())
            }
            .pointerInput(item) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        currentOnStartDrag(originInRoot + startOffset)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentOnDragDelta(dragAmount)
                    },
                    onDragEnd = { currentOnEndDrag() },
                    onDragCancel = { currentOnCancelDrag() },
                )
            }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(pillBg)
                .border(
                    0.8.dp,
                    if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.09f),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = chromeItemIcon(item),
                contentDescription = chromeItemLabel(item),
                tint = colorScheme.onSurface,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = chromeItemLabel(item),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
            ),
            color = colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ListItemRow(
    item: ChromeItem,
    isDragging: Boolean,
    onPositioned: (Rect) -> Unit,
    onStartDrag: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val rowAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0.25f else 1f,
        label = "list-row-alpha",
    )
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    val currentOnStartDrag by rememberUpdatedState(onStartDrag)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnEndDrag by rememberUpdatedState(onEndDrag)
    val currentOnCancelDrag by rememberUpdatedState(onCancelDrag)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .alpha(rowAlpha)
            .clip(RoundedCornerShape(10.dp))
            .background(colorScheme.surfaceContainerHigh.copy(alpha = 0.65f))
            .onGloballyPositioned { coords ->
                originInRoot = coords.positionInRoot()
                onPositioned(coords.boundsInRoot())
            }
            .pointerInput(item) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        currentOnStartDrag(originInRoot + startOffset)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentOnDragDelta(dragAmount)
                    },
                    onDragEnd = { currentOnEndDrag() },
                    onDragCancel = { currentOnCancelDrag() },
                )
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = chromeItemIcon(item),
            contentDescription = null,
            tint = colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = chromeItemLabel(item),
            style = MaterialTheme.typography.bodyMedium,
            color = colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.DragIndicator,
            contentDescription = null,
            tint = colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun FooterItemPill(
    item: ChromeItem,
    isDragging: Boolean,
    onStartDrag: (Offset) -> Unit,
    onDragDelta: (Offset) -> Unit,
    onEndDrag: () -> Unit,
    onCancelDrag: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val pillAlpha by animateFloatAsState(
        targetValue = if (isDragging) 0.25f else 1f,
        label = "footer-pill-alpha",
    )
    var originInRoot by remember { mutableStateOf(Offset.Zero) }
    val currentOnStartDrag by rememberUpdatedState(onStartDrag)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnEndDrag by rememberUpdatedState(onEndDrag)
    val currentOnCancelDrag by rememberUpdatedState(onCancelDrag)

    Row(
        modifier = Modifier
            .alpha(pillAlpha)
            .clip(CircleShape)
            .background(colorScheme.surfaceContainerHigh)
            .border(0.8.dp, colorScheme.outlineVariant.copy(alpha = 0.35f), CircleShape)
            .onGloballyPositioned { coords ->
                originInRoot = coords.positionInRoot()
            }
            .pointerInput(item) {
                detectDragGestures(
                    onDragStart = { startOffset ->
                        currentOnStartDrag(originInRoot + startOffset)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        currentOnDragDelta(dragAmount)
                    },
                    onDragEnd = { currentOnEndDrag() },
                    onDragCancel = { currentOnCancelDrag() },
                )
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = chromeItemIcon(item),
            contentDescription = null,
            tint = colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = chromeItemLabel(item),
            style = MaterialTheme.typography.labelMedium,
            color = colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

@Composable
private fun ListInsertIndicator() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .height(3.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
    )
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
                    val isBeingDragged = activeDrag?.item == item && activeDrag.fromZone == DragZone.BAR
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
                                        .size(24.dp)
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
