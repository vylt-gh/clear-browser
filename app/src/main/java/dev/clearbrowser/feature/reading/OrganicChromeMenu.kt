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
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tab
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

private val QUICK_ACTION_ORDER = listOf(
    ChromeItem.BACK,
    ChromeItem.FORWARD,
    ChromeItem.RELOAD,
    ChromeItem.TABS,
    ChromeItem.NEW_TAB,
    ChromeItem.BOOKMARK_PAGE,
    ChromeItem.SHARE,
    ChromeItem.COPY_LINK,
)

private val DESTINATION_ORDER = listOf(
    ChromeItem.BOOKMARKS,
    ChromeItem.HISTORY,
    ChromeItem.DOWNLOADS,
    ChromeItem.EXTENSIONS,
    ChromeItem.FIND_IN_PAGE,
    ChromeItem.ADD_TO_HOMESCREEN,
)

/**
 * Option A unified overflow menu content designed to grow organically out of the
 * bottom chrome bar inside the exact same glass surface.
 *
 * - Top: compact circular quick-action pills (only overflow items not on the bar)
 * - Middle: compact single-line rows for library & page tools
 * - Footer: Hide bar (if overflowed), quick Customize shortcut, and Settings
 */
@Composable
internal fun OrganicMenuContent(
    chromeLayout: List<ChromeItem>,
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
    onAddToHomeScreen: () -> Unit,
    onHideChrome: () -> Unit,
    onOpenCustomizer: () -> Unit,
    onSettings: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val overflowSet = remember(chromeLayout) { ChromeItem.overflowItems(chromeLayout).toSet() }
    val quickActions = remember(overflowSet) { QUICK_ACTION_ORDER.filter { it in overflowSet } }
    val destinations = remember(overflowSet) { DESTINATION_ORDER.filter { it in overflowSet } }
    val showHideBar = ChromeItem.HIDE_CHROME in overflowSet
    val showSettings = ChromeItem.SETTINGS in overflowSet

    val dividerColor = if (chromeTheme == ChromeTheme.LIQUID_GLASS || chromeTheme == ChromeTheme.CLEAR) {
        if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
    }

    val maxMenuHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp - 190)
        .coerceAtLeast(180)
        .dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxMenuHeight)
            .verticalScroll(rememberScrollState())
            .padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = 6.dp),
    ) {
        if (quickActions.isNotEmpty()) {
            // Keep rows symmetrical and compact: up to 5 on a single row, otherwise balanced rows of 4.
            val perRow = if (quickActions.size <= 5) quickActions.size else 4
            val rows = remember(quickActions, perRow) { quickActions.chunked(perRow) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowItems.forEach { item ->
                            QuickActionPill(
                                item = item,
                                isDark = isDark,
                                chromeTheme = chromeTheme,
                                enabled = when (item) {
                                    ChromeItem.BACK -> canGoBack
                                    ChromeItem.FORWARD -> canGoForward
                                    ChromeItem.BOOKMARK_PAGE -> canBookmark
                                    ChromeItem.SHARE, ChromeItem.COPY_LINK -> canShare
                                    else -> true
                                },
                                isLoading = isLoading,
                                isBookmarked = isBookmarked,
                                tabCount = tabCount,
                                onClick = {
                                    onDismiss()
                                    when (item) {
                                        ChromeItem.BACK -> onBack()
                                        ChromeItem.FORWARD -> onForward()
                                        ChromeItem.RELOAD -> if (isLoading) onStop() else onReload()
                                        ChromeItem.TABS -> onOpenTabs()
                                        ChromeItem.NEW_TAB -> onNewTab()
                                        ChromeItem.BOOKMARK_PAGE -> onToggleBookmark()
                                        ChromeItem.SHARE -> onShare()
                                        ChromeItem.COPY_LINK -> onCopyLink()
                                        else -> Unit
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        if (quickActions.isNotEmpty() && destinations.isNotEmpty()) {
            HorizontalDivider(
                color = dividerColor,
                thickness = 0.6.dp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            )
        } else if (quickActions.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (destinations.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                destinations.forEach { item ->
                    when (item) {
                        ChromeItem.BOOKMARKS -> OrganicMenuRow(
                            icon = Icons.Rounded.Bookmarks,
                            label = stringResource(R.string.menu_bookmarks),
                            onClick = {
                                onDismiss()
                                onBookmarks()
                            },
                        )
                        ChromeItem.HISTORY -> OrganicMenuRow(
                            icon = Icons.Rounded.History,
                            label = stringResource(R.string.menu_history),
                            onClick = {
                                onDismiss()
                                onHistory()
                            },
                        )
                        ChromeItem.DOWNLOADS -> OrganicMenuRow(
                            icon = Icons.Rounded.Download,
                            label = stringResource(R.string.menu_downloads),
                            onClick = {
                                onDismiss()
                                onDownloads()
                            },
                        )
                        ChromeItem.EXTENSIONS -> OrganicMenuRow(
                            icon = Icons.Rounded.Extension,
                            label = stringResource(R.string.menu_extensions),
                            onClick = {
                                onDismiss()
                                onExtensions()
                            },
                        )
                        ChromeItem.FIND_IN_PAGE -> OrganicMenuRow(
                            icon = Icons.Rounded.Search,
                            label = stringResource(R.string.menu_find_in_page),
                            onClick = {
                                onDismiss()
                                onFindInPage()
                            },
                        )
                        ChromeItem.ADD_TO_HOMESCREEN -> if (canShare) {
                            OrganicMenuRow(
                                icon = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                                label = stringResource(R.string.menu_add_to_homescreen),
                                onClick = {
                                    onDismiss()
                                    onAddToHomeScreen()
                                },
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }

        // Compact footer: Hide bar (if not on bar), Customize shortcut, Settings (if not on bar)
        HorizontalDivider(
            color = dividerColor,
            thickness = 0.6.dp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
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
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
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

        // Hairline separating the expanded menu from the docked chrome bar row right below it
        HorizontalDivider(
            color = dividerColor,
            thickness = 0.6.dp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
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
        if (isDark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        OrganicMenuRow(
            icon = Icons.Rounded.Bolt,
            label = stringResource(R.string.reload_hard),
            onClick = {
                onDismiss()
                onHardReload()
            },
        )
        OrganicMenuRow(
            icon = Icons.Rounded.DeleteSweep,
            label = stringResource(R.string.reload_empty_cache),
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
                if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.65f),
            )
            ChromeTheme.CLEAR -> BorderStroke(
                0.8.dp,
                if (isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f),
            )
            else -> null
        }
    }

    val icon = when (item) {
        ChromeItem.BACK -> Icons.AutoMirrored.Rounded.ArrowBack
        ChromeItem.FORWARD -> Icons.AutoMirrored.Rounded.ArrowForward
        ChromeItem.RELOAD -> if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh
        ChromeItem.TABS -> Icons.Rounded.Tab
        ChromeItem.NEW_TAB -> Icons.Rounded.Add
        ChromeItem.BOOKMARK_PAGE -> if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder
        ChromeItem.SHARE -> Icons.Rounded.Share
        ChromeItem.COPY_LINK -> Icons.Rounded.ContentCopy
        else -> Icons.Rounded.Settings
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
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.36f)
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
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MenuRowShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
