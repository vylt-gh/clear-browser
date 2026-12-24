package dev.clearbrowser.feature.reading

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.clearbrowser.R
import dev.clearbrowser.core.data.HistoryEntry
import dev.clearbrowser.core.data.QuickDialItem
import dev.clearbrowser.core.data.extractFaviconHost

/**
 * The browser's own new tab page.
 *
 * `about:newtab` is never loaded into the engine and never recorded in history.
 */
internal const val ABOUT_NEWTAB = "about:newtab"

/**
 * The engine's empty document, kept only for migrating older saved sessions.
 */
internal const val ABOUT_BLANK = "about:blank"

/**
 * Whether [url] means "the browser's new tab page".
 */
internal fun isStartPageUrl(url: String?): Boolean =
    url.isNullOrBlank() || url == ABOUT_NEWTAB || url == ABOUT_BLANK

@Composable
fun StartPage(
    incognito: Boolean = false,
    quickDial: List<QuickDialItem> = emptyList(),
    recentHistory: List<HistoryEntry> = emptyList(),
    favicons: Map<String, Bitmap> = emptyMap(),
    lastTab: Tab? = null,
    onNavigate: (String) -> Unit = {},
    onReturnToLastTab: () -> Unit = {},
    onAddQuickDial: (String, String) -> Unit = { _, _ -> },
    onUpdateQuickDial: (String, String, String) -> Unit = { _, _, _ -> },
    onRemoveQuickDial: (String) -> Unit = {},
    onOpenBookmarks: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onNewPrivateTab: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<QuickDialItem?>(null) }

    val recentSites = remember(recentHistory, quickDial) {
        val dialHosts = quickDial.mapNotNull { extractFaviconHost(it.url) }.toSet()
        val seenHosts = HashSet<String>()
        recentHistory.filter { entry ->
            val host = extractFaviconHost(entry.url) ?: return@filter false
            host !in dialHosts && seenHosts.add(host)
        }.take(4)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(top = 24.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Subtle header mark / private status
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                    ),
                    modifier = Modifier.size(36.dp),
                )
                Text(
                    text = if (incognito) "Private Tab" else stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                )
            }
            if (incognito) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VisibilityOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "Not saved",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        // Return to last tab
        if (lastTab != null) {
            ReturnToLastTabCard(
                tab = lastTab,
                favicon = extractFaviconHost(lastTab.url)?.let { favicons[it] },
                onClick = onReturnToLastTab,
            )
        }

        // Shortcuts row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ShortcutChip(
                icon = Icons.Rounded.Bookmarks,
                label = stringResource(R.string.menu_bookmarks),
                onClick = onOpenBookmarks,
            )
            ShortcutChip(
                icon = Icons.Rounded.History,
                label = stringResource(R.string.menu_history),
                onClick = onOpenHistory,
            )
            ShortcutChip(
                icon = Icons.Rounded.Download,
                label = stringResource(R.string.menu_downloads),
                onClick = onOpenDownloads,
            )
            if (!incognito) {
                ShortcutChip(
                    icon = Icons.Rounded.VisibilityOff,
                    label = stringResource(R.string.chrome_private),
                    onClick = onNewPrivateTab,
                )
            }
        }

        // QuickDial grid
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = "Quick Dial",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            val allTiles: List<QuickDialItem?> = quickDial + listOf(null)
            val rows = allTiles.chunked(4)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEach { item ->
                            if (item != null) {
                                QuickDialTile(
                                    item = item,
                                    favicon = extractFaviconHost(item.url)?.let { favicons[it] },
                                    onClick = { onNavigate(item.url) },
                                    onLongClick = { editingItem = item },
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                AddQuickDialTile(
                                    onClick = { showAddDialog = true },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        repeat(4 - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // Recent sites (normal tabs only)
        if (!incognito && recentSites.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Recent",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        recentSites.forEach { entry ->
                            val host = extractFaviconHost(entry.url) ?: entry.url
                            val favicon = extractFaviconHost(entry.url)?.let { favicons[it] }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onNavigate(entry.url) }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SiteBadge(
                                    label = host,
                                    favicon = favicon,
                                    size = 28.dp,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title.ifBlank { host },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = host,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        QuickDialDialog(
            initialUrl = "",
            initialTitle = "",
            isEdit = false,
            onConfirm = { url, title ->
                onAddQuickDial(url, title)
                showAddDialog = false
            },
            onDelete = null,
            onDismiss = { showAddDialog = false },
        )
    }

    editingItem?.let { item ->
        QuickDialDialog(
            initialUrl = item.url,
            initialTitle = item.title,
            isEdit = true,
            onConfirm = { url, title ->
                onUpdateQuickDial(item.url, url, title)
                editingItem = null
            },
            onDelete = {
                onRemoveQuickDial(item.url)
                editingItem = null
            },
            onDismiss = { editingItem = null },
        )
    }
}

@Composable
private fun ReturnToLastTabCard(
    tab: Tab,
    favicon: Bitmap?,
    onClick: () -> Unit,
) {
    val host = extractFaviconHost(tab.url) ?: tab.url
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SiteBadge(
                label = host,
                favicon = favicon,
                size = 34.dp,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Return to last tab",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = tab.title.ifBlank { host },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ShortcutChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickDialTile(
    item: QuickDialItem,
    favicon: Bitmap?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val host = extractFaviconHost(item.url) ?: item.title
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongClick()
                },
            )
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            SiteBadge(
                label = host,
                favicon = favicon,
                size = 28.dp,
            )
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun AddQuickDialTile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(16.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = "Add shortcut",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = "Add",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SiteBadge(
    label: String,
    favicon: Bitmap?,
    size: androidx.compose.ui.unit.Dp,
) {
    if (favicon != null) {
        val imageBitmap = remember(favicon) { favicon.asImageBitmap() }
        Image(
            bitmap = imageBitmap,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(6.dp)),
        )
    } else {
        val initial = if (label.isNotEmpty()) {
            val cp = label.codePointAt(0)
            String(Character.toChars(Character.toUpperCase(cp)))
        } else {
            "•"
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun QuickDialDialog(
    initialUrl: String,
    initialTitle: String,
    isEdit: Boolean,
    onConfirm: (String, String) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var url by androidx.compose.runtime.saveable.rememberSaveable(initialUrl) { mutableStateOf(initialUrl) }
    var title by androidx.compose.runtime.saveable.rememberSaveable(initialTitle) { mutableStateOf(initialTitle) }
    val urlLooksValid = remember(url) {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) {
            false
        } else {
            val candidate = if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                trimmed
            } else {
                "https://$trimmed"
            }
            val authority = candidate.substringAfter("://")
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
            if (authority.contains('@')) {
                false
            } else {
                val host = if (authority.startsWith("[")) {
                    val close = authority.indexOf(']')
                    if (close >= 0) authority.substring(0, close + 1).lowercase() else ""
                } else {
                    authority.substringBefore(':').lowercase()
                }
                val isIpv6 = host.startsWith("[") && host.endsWith("]") && host.length > 2
                val isDomain = host.contains('.') && !host.startsWith('.') && !host.endsWith('.') && !host.contains("..")
                host.isNotBlank() && (isDomain || isIpv6 || host == "localhost")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "Edit shortcut" else "Add shortcut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    placeholder = { Text("example.com") },
                    isError = url.isNotBlank() && !urlLooksValid,
                    supportingText = if (url.isNotBlank() && !urlLooksValid) {
                        { Text("Enter a valid domain or URL") }
                    } else null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Label (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(url, title) },
                enabled = urlLooksValid,
            ) {
                Text(if (isEdit) "Save" else "Add")
            }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = "Remove",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.library_cancel))
                }
            }
        },
    )
}
