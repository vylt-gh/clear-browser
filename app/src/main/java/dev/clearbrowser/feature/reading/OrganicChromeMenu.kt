package dev.clearbrowser.feature.reading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.clearbrowser.R
import dev.clearbrowser.core.data.ChromeItem
import dev.clearbrowser.core.data.ChromeTheme

/**
 * Unified Quick menu content designed to grow organically out of the
 * bottom chrome bar inside the exact same glass surface.
 *
 * - Top: compact circular quick-action pills (user-customizable Grid zone)
 * - Middle: compact single-line rows (user-customizable List zone)
 * - Footer: Hide bar / Settings (when not placed in bar/grid/list) and Customize shortcut
 */
@Composable
internal fun OrganicMenuContent(
    chromeLayout: List<ChromeItem>,
    quickMenuGridLayout: List<ChromeItem> = ChromeItem.DEFAULT_QUICK_MENU_GRID,
    quickMenuListLayout: List<ChromeItem> = ChromeItem.DEFAULT_QUICK_MENU_LIST,
    chromeTheme: ChromeTheme,
    isDark: Boolean,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isLoading: Boolean,
    tabCount: Int,
    canBookmark: Boolean,
    isBookmarked: Boolean,
    canShare: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onStop: () -> Unit,
    onOpenTabs: () -> Unit,
    onNewTab: () -> Unit,
    onToggleBookmark: () -> Unit,
    onBookmarks: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit,
    onExtensions: () -> Unit,
    onFindInPage: () -> Unit,
    onShare: () -> Unit,
    onCopyLink: () -> Unit,
    onHideChrome: () -> Unit,
    onOpenCustomizer: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sections = remember(chromeLayout, quickMenuGridLayout, quickMenuListLayout) {
        ChromeItem.resolveQuickMenuSections(
            barLayout = chromeLayout,
            gridLayout = quickMenuGridLayout,
            listLayout = quickMenuListLayout,
        )
    }
    val quickActions = sections.grid
    val destinations = sections.list
    val showHideBar = ChromeItem.HIDE_CHROME in sections.footer
    val showCustomize = ChromeItem.CUSTOMIZE in sections.footer
    val showSettings = ChromeItem.SETTINGS in sections.footer
    val showFooter = showHideBar || showCustomize || showSettings

    fun isItemEnabled(item: ChromeItem): Boolean = when (item) {
        ChromeItem.BACK -> canGoBack
        ChromeItem.FORWARD -> canGoForward
        ChromeItem.BOOKMARK_PAGE -> canBookmark
        ChromeItem.SHARE, ChromeItem.COPY_LINK -> canShare
        else -> true
    }

    fun triggerItem(item: ChromeItem) {
        onDismiss()
        when (item) {
            ChromeItem.BACK -> onBack()
            ChromeItem.FORWARD -> onForward()
            ChromeItem.RELOAD -> if (isLoading) onStop() else onReload()
            ChromeItem.TABS -> onOpenTabs()
            ChromeItem.NEW_TAB -> onNewTab()
            ChromeItem.BOOKMARK_PAGE -> onToggleBookmark()
            ChromeItem.BOOKMARKS -> onBookmarks()
            ChromeItem.HISTORY -> onHistory()
            ChromeItem.DOWNLOADS -> onDownloads()
            ChromeItem.EXTENSIONS -> onExtensions()
            ChromeItem.FIND_IN_PAGE -> onFindInPage()
            ChromeItem.SHARE -> onShare()
            ChromeItem.COPY_LINK -> onCopyLink()
            ChromeItem.HIDE_CHROME -> onHideChrome()
            ChromeItem.CUSTOMIZE -> onOpenCustomizer()
            ChromeItem.SETTINGS -> onSettings()
            ChromeItem.ADDRESS, ChromeItem.MENU -> Unit
        }
    }

    val dividerColor = if (chromeTheme == ChromeTheme.LIQUID_GLASS || chromeTheme == ChromeTheme.CLEAR) {
        if (isDark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.10f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
    }
    val secondaryIconTint = if (chromeTheme == ChromeTheme.LIQUID_GLASS || chromeTheme == ChromeTheme.CLEAR) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val maxMenuHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp - 190)
        .coerceAtLeast(180)
        .dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxMenuHeight)
            .verticalScroll(rememberScrollState())
            .padding(
                top = if (quickActions.isNotEmpty()) 0.dp else 6.dp,
                bottom = 2.dp,
            ),
    ) {
        if (quickActions.isNotEmpty()) {
            // Exact uniform grid: identical left, right, top, bottom, horizontal, and vertical gaps.
            val perRow = if (quickActions.size <= 4) quickActions.size else 4
            val rows = remember(quickActions, perRow) { quickActions.chunked(perRow) }
            androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val pillSize = 52.dp
                val rawGap = (maxWidth - pillSize * perRow) / (perRow + 1)
                val gridGap = if (perRow >= 4) rawGap.coerceAtLeast(6.dp) else rawGap.coerceIn(6.dp, 16.dp)
                val rowWidth = pillSize * perRow + gridGap * (perRow - 1)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = gridGap),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(gridGap),
                ) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.width(rowWidth),
                            horizontalArrangement = Arrangement.spacedBy(gridGap),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            rowItems.forEach { item ->
                                QuickActionPill(
                                    item = item,
                                    isDark = isDark,
                                    chromeTheme = chromeTheme,
                                    pillSize = pillSize,
                                    enabled = isItemEnabled(item),
                                    isLoading = isLoading,
                                    isBookmarked = isBookmarked,
                                    tabCount = tabCount,
                                    onClick = { triggerItem(item) },
                                )
                            }
                            repeat(perRow - rowItems.size) {
                                Spacer(modifier = Modifier.size(pillSize))
                            }
                        }
                    }
                }
            }
        }

        if (quickActions.isNotEmpty() && destinations.isNotEmpty()) {
            HorizontalDivider(
                color = dividerColor,
                thickness = 0.6.dp,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
            )
        }

        if (destinations.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                destinations.forEach { item ->
                    val enabled = isItemEnabled(item)
                    val label = when {
                        item == ChromeItem.TABS -> stringResource(R.string.chrome_tabs_count, tabCount)
                        item == ChromeItem.RELOAD && isLoading -> stringResource(R.string.chrome_reload_stop)
                        item == ChromeItem.BOOKMARK_PAGE && isBookmarked -> stringResource(R.string.chrome_item_remove_bookmark)
                        else -> chromeItemLabel(item)
                    }
                    val icon = when {
                        item == ChromeItem.RELOAD && isLoading -> Icons.Rounded.Close
                        item == ChromeItem.BOOKMARK_PAGE && isBookmarked -> Icons.Rounded.Star
                        else -> chromeItemIcon(item)
                    }
                    val tint = if (item == ChromeItem.BOOKMARK_PAGE && isBookmarked) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        secondaryIconTint
                    }
                    OrganicMenuRow(
                        icon = icon,
                        label = label,
                        iconTint = tint,
                        enabled = enabled,
                        onClick = { triggerItem(item) },
                    )
                }
            }
        }

        // Compact footer: only rendered when at least one footer item remains unplaced elsewhere
        if (showFooter) {
            HorizontalDivider(
                color = dividerColor,
                thickness = 0.6.dp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (showHideBar) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                onHideChrome()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = secondaryIconTint,
                            modifier = Modifier.size(19.dp),
                        )
                        Text(
                            text = stringResource(R.string.chrome_item_hide_short),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(4.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (showCustomize) {
                        IconButton(
                            onClick = {
                                onDismiss()
                                onOpenCustomizer()
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.menu_customize_chrome),
                                tint = secondaryIconTint,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                    if (showSettings) {
                        IconButton(
                            onClick = {
                                onDismiss()
                                onSettings()
                            },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = stringResource(R.string.menu_settings),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                }
            }
        }

        // Hairline separating the expanded menu from the docked chrome bar row right below it
        HorizontalDivider(
            color = dividerColor,
            thickness = 0.6.dp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
        )
    }
}

/**
 * Compact reload long-press menu rendered directly inside the expanding chrome bar.
 */
@Composable
internal fun OrganicReloadContent(
    chromeTheme: ChromeTheme,
    isDark: Boolean,
    onHardReload: () -> Unit,
    onEmptyCacheAndReload: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dividerColor = if (chromeTheme == ChromeTheme.LIQUID_GLASS || chromeTheme == ChromeTheme.CLEAR) {
        if (isDark) Color.White.copy(alpha = 0.13f) else Color.Black.copy(alpha = 0.10f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
    }
    val secondaryIconTint = if (chromeTheme == ChromeTheme.LIQUID_GLASS || chromeTheme == ChromeTheme.CLEAR) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        OrganicMenuRow(
            icon = Icons.Rounded.Bolt,
            label = stringResource(R.string.reload_hard),
            iconTint = secondaryIconTint,
            onClick = {
                onDismiss()
                onHardReload()
            },
        )
        OrganicMenuRow(
            icon = Icons.Rounded.DeleteSweep,
            label = stringResource(R.string.reload_empty_cache),
            iconTint = secondaryIconTint,
            onClick = {
                onDismiss()
                onEmptyCacheAndReload()
            },
        )
        HorizontalDivider(
            color = dividerColor,
            thickness = 0.6.dp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
}

private val MenuRowShape = RoundedCornerShape(12.dp)
private val TabBadgeShape = RoundedCornerShape(6.dp)

@Composable
private fun QuickActionPill(
    item: ChromeItem,
    isDark: Boolean,
    chromeTheme: ChromeTheme,
    pillSize: androidx.compose.ui.unit.Dp = 52.dp,
    enabled: Boolean,
    isLoading: Boolean,
    isBookmarked: Boolean,
    tabCount: Int,
    onClick: () -> Unit,
) {
    val pillBg = when (chromeTheme) {
        ChromeTheme.LIQUID_GLASS, ChromeTheme.CLEAR ->
            if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
        ChromeTheme.ACRYLIC ->
            if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
        ChromeTheme.MATERIAL -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val pillBorder = remember(chromeTheme, isDark) {
        when (chromeTheme) {
            ChromeTheme.LIQUID_GLASS -> BorderStroke(
                0.8.dp,
                if (isDark) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.09f),
            )
            ChromeTheme.CLEAR -> BorderStroke(
                0.8.dp,
                if (isDark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.12f),
            )
            else -> null
        }
    }

    val icon = when {
        item == ChromeItem.RELOAD && isLoading -> Icons.Rounded.Close
        item == ChromeItem.BOOKMARK_PAGE && isBookmarked -> Icons.Rounded.Star
        else -> chromeItemIcon(item)
    }
    val activeTint = if (item == ChromeItem.BOOKMARK_PAGE && isBookmarked) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val contentDesc = when {
        item == ChromeItem.TABS -> stringResource(R.string.chrome_tabs_count, tabCount)
        item == ChromeItem.RELOAD && isLoading -> stringResource(R.string.chrome_reload_stop)
        item == ChromeItem.BOOKMARK_PAGE && isBookmarked -> stringResource(R.string.chrome_item_remove_bookmark)
        else -> chromeItemLabel(item)
    }

    Box(
        modifier = Modifier
            .size(pillSize)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(CircleShape)
            .background(pillBg)
            .then(if (pillBorder != null) Modifier.border(pillBorder, CircleShape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .then(
                if (item == ChromeItem.TABS) {
                    Modifier.semantics {
                        contentDescription = contentDesc
                        role = Role.Button
                    }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (item == ChromeItem.TABS) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .border(1.5.dp, activeTint, TabBadgeShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (tabCount > 99) "99+" else tabCount.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp,
                    ),
                    color = activeTint,
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDesc,
                tint = activeTint,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

@Composable
private fun OrganicMenuRow(
    icon: ImageVector,
    label: String,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.42f)
            .clip(MenuRowShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = iconTint,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.5.sp),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
