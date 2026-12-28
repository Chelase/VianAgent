package com.vian.agent.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.core.web.BrowserNavigationPolicy
import com.vian.agent.data.store.BookmarkItem
import com.vian.agent.data.store.DownloadItem
import com.vian.agent.data.store.DownloadStatus
import com.vian.agent.data.store.HistoryItem
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BrowserSidebarTab {
    BOOKMARKS,
    HISTORY,
    DOWNLOADS,
    AI,
}

/**
 * Edge 风格右侧抽屉边栏（380dp，与左侧网页并排不遮挡全局）：
 * 书签 | 历史 | 下载 | AI 伴读。
 */
@Composable
internal fun BrowserSidebar(
    selectedTab: BrowserSidebarTab,
    activeTab: TabUiModel,
    bookmarks: List<BookmarkItem>,
    history: List<HistoryItem>,
    downloads: List<DownloadItem>,
    onSelectTab: (BrowserSidebarTab) -> Unit,
    onClose: () -> Unit,
    onOpenUrl: (String, Boolean) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onDeleteDownload: (String) -> Unit,
    onAskAiAboutPage: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .width(380.dp)
            .fillMaxHeight()
            .background(MaterialTheme.colorScheme.surface)
            .testTag("browser_sidebar"),
    ) {
        // 左侧垂直发丝分隔线
        Box(
            modifier = Modifier
                .width(VianSizing.hairline)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.outlineVariant),
        )

        Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
            // 顶部 4 分段标签 + 关闭按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val tabs = listOf(
                    BrowserSidebarTab.BOOKMARKS to R.string.browser_sidebar_bookmarks,
                    BrowserSidebarTab.HISTORY to R.string.browser_sidebar_history,
                    BrowserSidebarTab.DOWNLOADS to R.string.browser_sidebar_downloads,
                    BrowserSidebarTab.AI to R.string.browser_sidebar_ai,
                )
                tabs.forEach { (tab, labelRes) ->
                    val selected = tab == selectedTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer)
                            .then(
                                if (selected) {
                                    Modifier.border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { onSelectTab(tab) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onClose)
                        .semantics { contentDescription = "Close sidebar" },
                    contentAlignment = Alignment.Center,
                ) {
                    BrowserIcons.Close(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 内容区
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    BrowserSidebarTab.BOOKMARKS -> BookmarksPane(
                        bookmarks = bookmarks,
                        onOpenUrl = onOpenUrl,
                        onDelete = onDeleteBookmark,
                    )
                    BrowserSidebarTab.HISTORY -> HistoryPane(
                        history = history,
                        onOpenUrl = onOpenUrl,
                        onDelete = onDeleteHistory,
                        onClearAll = onClearHistory,
                    )
                    BrowserSidebarTab.DOWNLOADS -> DownloadsPane(
                        downloads = downloads,
                        onDelete = onDeleteDownload,
                    )
                    BrowserSidebarTab.AI -> AiCompanionPane(
                        activeTab = activeTab,
                        onAskAiAboutPage = onAskAiAboutPage,
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarksPane(
    bookmarks: List<BookmarkItem>,
    onOpenUrl: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        SidebarEmptyNotice(stringResource(R.string.browser_bookmarks_empty))
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(VianSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(bookmarks, key = { it.id }) { item ->
            SidebarLinkCard(
                title = item.title.ifBlank { BrowserNavigationPolicy.displayHost(item.url) },
                subtitle = BrowserNavigationPolicy.displayHost(item.url),
                leading = { BrowserIcons.Star(tint = MaterialTheme.colorScheme.primary, filled = true, size = 16.dp) },
                onClick = { onOpenUrl(item.url, false) },
                onOpenNewTab = { onOpenUrl(item.url, true) },
                onDelete = { onDelete(item.id) },
            )
        }
    }
}

@Composable
private fun HistoryPane(
    history: List<HistoryItem>,
    onOpenUrl: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
) {
    val timeFormatter = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    if (history.isEmpty()) {
        SidebarEmptyNotice(stringResource(R.string.browser_history_empty))
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(VianTheme.errorSurface)
                    .clickable(onClick = onClearAll)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = stringResource(R.string.browser_history_clear),
                    style = MaterialTheme.typography.labelSmall,
                    color = VianTheme.statusError,
                )
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = VianSpacing.sm, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(history, key = { it.id }) { item ->
                val host = BrowserNavigationPolicy.displayHost(item.url)
                val timeText = timeFormatter.format(Date(item.visitedAt))
                SidebarLinkCard(
                    title = item.title.ifBlank { host },
                    subtitle = "$host · $timeText",
                    leading = { BrowserIcons.History(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp) },
                    onClick = { onOpenUrl(item.url, false) },
                    onOpenNewTab = { onOpenUrl(item.url, true) },
                    onDelete = { onDelete(item.id) },
                )
            }
        }
    }
}

@Composable
private fun DownloadsPane(
    downloads: List<DownloadItem>,
    onDelete: (String) -> Unit,
) {
    if (downloads.isEmpty()) {
        SidebarEmptyNotice(stringResource(R.string.browser_downloads_empty))
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(VianSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(downloads, key = { it.id }) { item ->
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, shape)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BrowserIcons.Download(tint = MaterialTheme.colorScheme.primary, size = 18.dp)
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable { onDelete(item.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        BrowserIcons.Trash(tint = VianTheme.textTertiary, size = 14.dp)
                    }
                }
                val statusText = when (item.status) {
                    DownloadStatus.DOWNLOADING -> stringResource(R.string.browser_download_status_downloading)
                    DownloadStatus.COMPLETED -> stringResource(R.string.browser_download_status_completed)
                    DownloadStatus.FAILED -> stringResource(R.string.browser_download_status_failed)
                }
                val statusColor = when (item.status) {
                    DownloadStatus.DOWNLOADING -> MaterialTheme.colorScheme.primary
                    DownloadStatus.COMPLETED -> VianTheme.statusSuccess
                    DownloadStatus.FAILED -> VianTheme.statusError
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor,
                    )
                    Text(
                        text = formatBytes(item.bytesDownloaded, item.totalBytes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.status == DownloadStatus.DOWNLOADING && item.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { (item.bytesDownloaded.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiCompanionPane(
    activeTab: TabUiModel,
    onAskAiAboutPage: (String) -> Unit,
) {
    var customPrompt by remember { mutableStateOf("") }
    val hasPage = activeTab.hasContent && activeTab.url.isNotBlank()
    val pageRef = activeTab.title.ifBlank { BrowserNavigationPolicy.displayHost(activeTab.url) }
    val summarizePrompt = stringResource(R.string.browser_ai_summarize_prompt, activeTab.url)
    val extractPrompt = stringResource(R.string.browser_ai_extract_prompt, activeTab.url)
    val assistPrompt = stringResource(R.string.browser_ai_assist_prompt, activeTab.url)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(VianSpacing.md),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 当前页面上下文卡
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(VianTheme.infoSurface)
                .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BrowserIcons.Sparkle(tint = MaterialTheme.colorScheme.primary, size = 14.dp)
                Text(
                    text = stringResource(R.string.browser_ai_current_page),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (hasPage) {
                Text(
                    text = pageRef,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = BrowserNavigationPolicy.displayHost(activeTab.url),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = stringResource(R.string.browser_ai_no_page),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 一键 AI 快捷操作卡
        AiQuickActionButton(
            label = stringResource(R.string.browser_ai_summarize),
            enabled = hasPage,
            onClick = { onAskAiAboutPage(summarizePrompt) },
        )
        AiQuickActionButton(
            label = stringResource(R.string.browser_ai_extract),
            enabled = hasPage,
            onClick = { onAskAiAboutPage(extractPrompt) },
        )
        AiQuickActionButton(
            label = stringResource(R.string.browser_ai_assist),
            enabled = hasPage,
            onClick = { onAskAiAboutPage(assistPrompt) },
        )

        Spacer(Modifier.weight(1f))

        // 自定义提问输入
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val shape = RoundedCornerShape(12.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, shape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (customPrompt.isEmpty()) {
                    Text(
                        text = stringResource(R.string.browser_ai_custom_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = VianTheme.textTertiary,
                    )
                }
                BasicTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.labelSmall.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            val text = customPrompt.trim()
                            if (text.isNotEmpty()) {
                                val enriched = if (hasPage) "结合当前浏览器页面（${activeTab.url}）：$text" else text
                                customPrompt = ""
                                onAskAiAboutPage(enriched)
                            }
                        },
                    ),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (customPrompt.isNotBlank()) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                    )
                    .clickable(enabled = customPrompt.isNotBlank()) {
                        val text = customPrompt.trim()
                        val enriched = if (hasPage) "结合当前浏览器页面（${activeTab.url}）：$text" else text
                        customPrompt = ""
                        onAskAiAboutPage(enriched)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.browser_ai_send),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = if (customPrompt.isNotBlank()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AiQuickActionButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BrowserIcons.Sparkle(
            tint = if (enabled) MaterialTheme.colorScheme.primary else VianTheme.textTertiary,
            size = 16.dp,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = if (enabled) MaterialTheme.colorScheme.onSurface else VianTheme.textTertiary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SidebarLinkCard(
    title: String,
    subtitle: String,
    leading: @Composable () -> Unit,
    onClick: () -> Unit,
    onOpenNewTab: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, shape)
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        leading()
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenNewTab),
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.Plus(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.Trash(tint = VianTheme.textTertiary, size = 14.dp)
        }
    }
}

@Composable
private fun SidebarEmptyNotice(message: String) {
    Box(
        modifier = Modifier.fillMaxSize().padding(VianSpacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatBytes(downloaded: Long, total: Long): String {
    fun human(bytes: Long): String = when {
        bytes < 1024L -> "${bytes}B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1fKB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
    }
    return if (total > 0L) "${human(downloaded)} / ${human(total)}" else human(downloaded)
}
