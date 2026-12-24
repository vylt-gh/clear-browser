package dev.clearbrowser.feature.reading

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.clearbrowser.core.data.ChromeItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupPositionProvider
import dev.clearbrowser.R
import dev.clearbrowser.core.data.ChromeTheme

/**
 * The bubble's arrow.
 *
 * Shared between the shape that draws it and the code that positions the
 * bubble, because the arrow is what says which control the menu belongs to:
 * if the two disagreed about its width, the tip would not land on the button.
 */
internal val BUBBLE_ARROW_WIDTH: Dp = 16.dp

/**
 * How far the arrow sits from the bubble's right edge.
 *
 * Also shared: the shape draws the arrow here, and the positioning works out
 * where the tip ends up from the same number.
 */
internal val BUBBLE_ARROW_OFFSET_FROM_RIGHT: Dp = 16.dp

/**
 * Speech-bubble shape with a triangular arrow/tail on the bottom edge pointing down.
 */
class BubbleShape(
    private val cornerRadius: Dp = 16.dp,
    private val arrowWidth: Dp = BUBBLE_ARROW_WIDTH,
    private val arrowHeight: Dp = 10.dp,
    private val arrowOffsetFromRight: Dp = 16.dp,
    private val arrowOnLeft: Boolean = false,
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val cr = with(density) { cornerRadius.toPx() }
        val aw = with(density) { arrowWidth.toPx() }
        val ah = with(density) { arrowHeight.toPx() }
        val aOffset = with(density) { arrowOffsetFromRight.toPx() }

        val w = size.width
        val h = size.height - ah

        val path = Path().apply {
            moveTo(cr, 0f)
            lineTo(w - cr, 0f)
            quadraticTo(w, 0f, w, cr)

            lineTo(w, h - cr)
            quadraticTo(w, h, w - cr, h)

            val placeLeft = (layoutDirection == LayoutDirection.Rtl) xor arrowOnLeft
            val arrowRight = if (placeLeft) {
                aOffset + aw
            } else {
                w - aOffset
            }
            val arrowLeft = arrowRight - aw
            val arrowTipX = (arrowLeft + arrowRight) / 2f

            lineTo(arrowRight, h)
            lineTo(arrowTipX, size.height)
            lineTo(arrowLeft, h)
            lineTo(cr, h)
            quadraticTo(0f, h, 0f, h - cr)

            lineTo(0f, cr)
            quadraticTo(0f, 0f, cr, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Positions the popup menu directly above the anchor button so that the downward arrow tip
 * aligns with the center of the anchor.
 */
class ChromePopupPositionProvider(
    private val density: Density,
    private val arrowTipOffsetFromRight: Dp = 24.dp,
    private val gap: Dp = 6.dp,
    private val anchorOnLeft: Boolean = false,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val arrowTipPx = with(density) { arrowTipOffsetFromRight.roundToPx() }
        val gapPx = with(density) { gap.roundToPx() }
        val marginPx = with(density) { 12.dp.roundToPx() }

        val anchorCenterX = anchorBounds.left + anchorBounds.width / 2
        val placeLeft = (layoutDirection == LayoutDirection.Rtl) xor anchorOnLeft
        val targetPopupX = if (placeLeft) {
            anchorCenterX - arrowTipPx
        } else {
            anchorCenterX - (popupContentSize.width - arrowTipPx)
        }
        val maxLeft = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = targetPopupX.coerceIn(marginPx, maxLeft)

        val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(marginPx)
        return IntOffset(x, y)
    }
}

/**
 * Floating popup menu anchored directly above the three-dots action button.
 */
@Composable
fun ChromePopupMenu(
    visible: Boolean,
    chromeLayout: List<ChromeItem> = ChromeItem.DEFAULT_LAYOUT,
    anchorOnLeft: Boolean = false,
    canGoBack: Boolean = false,
    canGoForward: Boolean = false,
    isLoading: Boolean = false,
    tabCount: Int = 1,
    canBookmark: Boolean = false,
    isBookmarked: Boolean = false,
    canShare: Boolean = false,
    onBack: () -> Unit = {},
    onForward: () -> Unit = {},
    onReload: () -> Unit = {},
    onStop: () -> Unit = {},
    onOpenTabs: () -> Unit = {},
    onNewTab: () -> Unit = {},
    onToggleBookmark: () -> Unit = {},
    onDismiss: () -> Unit,
    onBookmarks: () -> Unit,
    onHistory: () -> Unit,
    onDownloads: () -> Unit = {},
    onExtensions: () -> Unit,
    onFindInPage: () -> Unit,
    onShare: () -> Unit = {},
    onCopyLink: () -> Unit = {},
    onHideChrome: () -> Unit = {},
    onOpenCustomizer: () -> Unit = {},
    onSettings: () -> Unit,
    chromeTheme: ChromeTheme = ChromeTheme.CLEAR,
    modifier: Modifier = Modifier,
) {
    if (!visible) return

    val overflow = remember(chromeLayout) { ChromeItem.overflowItems(chromeLayout) }
    val bookmarksInBar = remember(chromeLayout) { ChromeItem.BOOKMARKS in chromeLayout }
    val bookmarkPageInBar = remember(chromeLayout) { ChromeItem.BOOKMARK_PAGE in chromeLayout }

    PopupSurface(chromeTheme = chromeTheme, arrowOnLeft = anchorOnLeft, modifier = modifier) {
        overflow.forEach { item ->
            when (item) {
                ChromeItem.BACK -> {
                    if (canGoBack) {
                        PopupMenuItem(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            label = stringResource(R.string.chrome_back),
                            onClick = {
                                onDismiss()
                                onBack()
                            },
                        )
                    }
                }
                ChromeItem.FORWARD -> {
                    if (canGoForward) {
                        PopupMenuItem(
                            icon = Icons.AutoMirrored.Rounded.ArrowForward,
                            label = stringResource(R.string.chrome_item_forward),
                            onClick = {
                                onDismiss()
                                onForward()
                            },
                        )
                    }
                }
                ChromeItem.RELOAD -> {
                    PopupMenuItem(
                        icon = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                        label = stringResource(if (isLoading) R.string.chrome_reload_stop else R.string.chrome_reload),
                        onClick = {
                            onDismiss()
                            if (isLoading) onStop() else onReload()
                        },
                    )
                }
                ChromeItem.TABS -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Tab,
                        label = stringResource(R.string.chrome_item_tabs),
                        onClick = {
                            onDismiss()
                            onOpenTabs()
                        },
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = if (tabCount > 99) "99+" else tabCount.toString(),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 11.sp,
                                    ),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        },
                    )
                }
                ChromeItem.NEW_TAB -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Add,
                        label = stringResource(R.string.chrome_item_new_tab),
                        onClick = {
                            onDismiss()
                            onNewTab()
                        },
                    )
                }
                ChromeItem.BOOKMARKS -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Bookmarks,
                        label = stringResource(R.string.menu_bookmarks),
                        onClick = {
                            onDismiss()
                            onBookmarks()
                        },
                        trailing = if (canBookmark && !bookmarkPageInBar) {
                            {
                                IconButton(
                                    onClick = onToggleBookmark,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                        contentDescription = stringResource(
                                            if (isBookmarked) R.string.chrome_item_remove_bookmark else R.string.chrome_item_bookmark_page,
                                        ),
                                        modifier = Modifier.size(18.dp),
                                        tint = if (isBookmarked) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        } else null,
                    )
                }
                ChromeItem.BOOKMARK_PAGE -> {
                    // Only show as a standalone menu row if Bookmarks isn't already hosting the trailing star.
                    if (canBookmark && bookmarksInBar) {
                        PopupMenuItem(
                            icon = if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            label = stringResource(
                                if (isBookmarked) R.string.chrome_item_remove_bookmark else R.string.chrome_item_bookmark_page,
                            ),
                            onClick = {
                                onDismiss()
                                onToggleBookmark()
                            },
                        )
                    }
                }
                ChromeItem.HISTORY -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.History,
                        label = stringResource(R.string.menu_history),
                        onClick = {
                            onDismiss()
                            onHistory()
                        },
                    )
                }
                ChromeItem.DOWNLOADS -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Download,
                        label = stringResource(R.string.menu_downloads),
                        onClick = {
                            onDismiss()
                            onDownloads()
                        },
                    )
                }
                ChromeItem.EXTENSIONS -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Extension,
                        label = stringResource(R.string.menu_extensions),
                        onClick = {
                            onDismiss()
                            onExtensions()
                        },
                    )
                }
                ChromeItem.FIND_IN_PAGE -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Search,
                        label = stringResource(R.string.menu_find_in_page),
                        onClick = {
                            onDismiss()
                            onFindInPage()
                        },
                    )
                }
                ChromeItem.SHARE -> {
                    if (canShare) {
                        PopupMenuItem(
                            icon = Icons.Rounded.Share,
                            label = stringResource(R.string.menu_share),
                            onClick = {
                                onDismiss()
                                onShare()
                            },
                        )
                    }
                }
                ChromeItem.COPY_LINK -> {
                    if (canShare) {
                        PopupMenuItem(
                            icon = Icons.Rounded.ContentCopy,
                            label = stringResource(R.string.menu_copy_link),
                            onClick = {
                                onDismiss()
                                onCopyLink()
                            },
                        )
                    }
                }
                ChromeItem.HIDE_CHROME -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.ExpandMore,
                        label = stringResource(R.string.menu_hide_chrome),
                        onClick = {
                            onDismiss()
                            onHideChrome()
                        },
                    )
                }
                ChromeItem.CUSTOMIZE -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Tune,
                        label = stringResource(R.string.menu_customize_chrome),
                        onClick = {
                            onDismiss()
                            onOpenCustomizer()
                        },
                    )
                }
                ChromeItem.SETTINGS -> {
                    PopupMenuItem(
                        icon = Icons.Rounded.Settings,
                        label = stringResource(R.string.menu_settings),
                        onClick = {
                            onDismiss()
                            onSettings()
                        },
                    )
                }
                ChromeItem.ADDRESS, ChromeItem.MENU -> Unit
            }
        }
    }
}

/**
 * The bubble every chrome popup is drawn in.
 *
 * One shape, one elevation and one border for all of them, because they are
 * the same object: a small floating menu anchored to a control in the bar.
 * A popup that looked different would read as a different kind of thing, and
 * the user would have to learn the difference.
 */
@Composable
internal fun PopupSurface(
    chromeTheme: ChromeTheme,
    modifier: Modifier = Modifier,
    arrowOnLeft: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val (liquidBackground, liquidBorder) = rememberLiquidGlassSurfaceStyle(isDark)

    val shape = when (chromeTheme) {
        ChromeTheme.CLEAR -> BubbleShape(
            cornerRadius = 16.dp,
            arrowWidth = BUBBLE_ARROW_WIDTH,
            arrowHeight = 10.dp,
            arrowOffsetFromRight = BUBBLE_ARROW_OFFSET_FROM_RIGHT,
            arrowOnLeft = arrowOnLeft,
        )
        ChromeTheme.LIQUID_GLASS -> RoundedCornerShape(24.dp)
        ChromeTheme.ACRYLIC, ChromeTheme.MATERIAL -> RoundedCornerShape(16.dp)
    }

    val elevation = when (chromeTheme) {
        ChromeTheme.CLEAR -> 10.dp
        ChromeTheme.LIQUID_GLASS -> 16.dp
        ChromeTheme.ACRYLIC -> 8.dp
        ChromeTheme.MATERIAL -> 6.dp
    }

    val spotColor = when (chromeTheme) {
        ChromeTheme.CLEAR -> Color.Black.copy(alpha = 0.45f)
        ChromeTheme.LIQUID_GLASS -> if (isDark) Color.Black.copy(alpha = 0.60f) else Color.Black.copy(alpha = 0.22f)
        ChromeTheme.ACRYLIC -> Color.Black.copy(alpha = 0.25f)
        ChromeTheme.MATERIAL -> Color.Black.copy(alpha = 0.20f)
    }

    val borderStroke = when (chromeTheme) {
        ChromeTheme.CLEAR, ChromeTheme.ACRYLIC ->
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
        ChromeTheme.LIQUID_GLASS -> liquidBorder
        ChromeTheme.MATERIAL ->
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f))
    }

    val maxPopupHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp - 120)
        .coerceAtLeast(120)
        .dp

    Surface(
        modifier = modifier
            .width(240.dp)
            .heightIn(max = maxPopupHeight)
            .shadow(
                elevation = elevation,
                shape = shape,
                spotColor = spotColor,
            )
            .then(
                if (chromeTheme == ChromeTheme.LIQUID_GLASS) {
                    Modifier.clip(shape).background(liquidBackground)
                } else {
                    Modifier
                },
            )
            .border(borderStroke, shape),
        shape = shape,
        color = if (chromeTheme == ChromeTheme.LIQUID_GLASS) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = when (chromeTheme) {
            ChromeTheme.LIQUID_GLASS -> 0.dp
            ChromeTheme.MATERIAL -> 3.dp
            else -> 8.dp
        },
    ) {
        Column(
            modifier = Modifier
                .padding(
                    top = 8.dp,
                    bottom = if (chromeTheme == ChromeTheme.CLEAR) 18.dp else 8.dp,
                    start = 6.dp,
                    end = 6.dp,
                )
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
internal fun PopupMenuItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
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
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}
