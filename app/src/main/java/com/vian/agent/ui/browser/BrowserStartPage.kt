package com.vian.agent.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.data.store.BookmarkItem
import com.vian.agent.data.store.HistoryItem
import com.vian.agent.data.store.QuickLinkItem
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import com.vian.agent.ui.theme.vianLegendStyle

/**
 * Edge 风格现代起始页（Kiln Porcelain 窑瓷蓝白）：
 * - 居中品牌标题 + 大圆角药丸搜索框（内置可切换搜索引擎下拉，默认必应中国）
 * - 可编辑的快捷导航网格（支持添加 / 删除，默认必应、百度、B 站、知乎、GitHub、高德）
 * - 底部书签与最近访问横带
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowserStartPage(
    incognito: Boolean,
    searchEngine: SearchEngine,
    quickLinks: List<QuickLinkItem>,
    bookmarks: List<BookmarkItem>,
    recentHistory: List<HistoryItem>,
    onSearchOrNavigate: (String) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onAddQuickLinkClick: () -> Unit,
    onDeleteQuickLink: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var engineMenuOpen by remember { mutableStateOf(false) }
    var editingLinks by remember { mutableStateOf(false) }
    val engineLabel = searchEngine.localizedLabel()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = VianSpacing.xl, vertical = VianSpacing.xl),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 980.dp)
                .padding(top = VianSpacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(VianSpacing.lg),
        ) {
            // 顶部品牌识别 + 无痕提示
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (incognito) {
                            BrowserIcons.Incognito(tint = MaterialTheme.colorScheme.onPrimary, size = 22.dp)
                        } else {
                            BrowserIcons.Globe(tint = MaterialTheme.colorScheme.onPrimary, size = 22.dp)
                        }
                    }
                    Text(
                        text = stringResource(
                            if (incognito) R.string.browser_incognito_tab else R.string.browser_home_title,
                        ),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    text = stringResource(R.string.browser_home_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Edge 风格大圆角药丸搜索框（内置搜索引擎选择器）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 820.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(
                        width = VianSizing.borderWidth,
                        color = MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(32.dp),
                    )
                    .padding(start = 10.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 搜索引擎选择器
                Box {
                    Row(
                        modifier = Modifier
                            .height(46.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                            .clickable { engineMenuOpen = true }
                            .testTag("start_page_engine_selector")
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BrowserIcons.Search(tint = MaterialTheme.colorScheme.primary, size = 16.dp)
                        Text(
                            text = engineLabel,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                        BrowserIcons.ChevronDown(tint = MaterialTheme.colorScheme.primary, size = 14.dp)
                    }
                    DropdownMenu(
                        expanded = engineMenuOpen,
                        onDismissRequest = { engineMenuOpen = false },
                        modifier = Modifier.background(MaterialTheme.colorScheme.surface),
                    ) {
                        SearchEngine.entries.forEach { engine ->
                            val selected = engine == searchEngine
                            DropdownMenuItem(
                                text = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Text(
                                            text = engine.localizedLabel(),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            ),
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        )
                                        if (selected) {
                                            BrowserIcons.Check(tint = MaterialTheme.colorScheme.primary, size = 15.dp)
                                        }
                                    }
                                },
                                onClick = {
                                    engineMenuOpen = false
                                    onSelectSearchEngine(engine)
                                },
                            )
                        }
                    }
                }

                // 搜索输入框
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = stringResource(R.string.browser_start_search_hint, engineLabel),
                            style = MaterialTheme.typography.bodyMedium,
                            color = VianTheme.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("start_page_search_input"),
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(
                            onGo = {
                                if (query.isNotBlank()) {
                                    onSearchOrNavigate(query)
                                }
                            },
                        ),
                    )
                }

                // 提交按钮
                Box(
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable {
                            if (query.isNotBlank()) {
                                onSearchOrNavigate(query)
                            }
                        }
                        .testTag("start_page_search_go")
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.action_go),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }

            // 快捷导航网格
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.browser_quick_links_title),
                        style = vianLegendStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (quickLinks.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (editingLinks) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface,
                                    )
                                    .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                    .clickable { editingLinks = !editingLinks }
                                    .padding(horizontal = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(
                                        if (editingLinks) R.string.browser_dialog_ok else R.string.browser_quick_link_delete,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (editingLinks) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                .clickable(onClick = onAddQuickLinkClick)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            BrowserIcons.Plus(tint = MaterialTheme.colorScheme.primary, size = 14.dp)
                            Text(
                                text = stringResource(R.string.browser_quick_link_add),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    maxItemsInEachRow = 6,
                ) {
                    quickLinks.forEach { link ->
                        QuickLinkTile(
                            item = link,
                            showDelete = editingLinks,
                            onClick = { onSearchOrNavigate(link.url) },
                            onDelete = { onDeleteQuickLink(link.id) },
                            modifier = Modifier.width(150.dp),
                        )
                    }
                }
            }

            // 书签与最近访问（仅当有数据时展示）
            val combinedRecents = remember(bookmarks, recentHistory) {
                val list = mutableListOf<Triple<String, String, Boolean>>()
                val seen = mutableSetOf<String>()
                bookmarks.take(4).forEach {
                    if (seen.add(it.url)) list += Triple(it.title, it.url, true)
                }
                recentHistory.take(6).forEach {
                    if (list.size < 6 && seen.add(it.url)) list += Triple(it.title, it.url, false)
                }
                list
            }

            if (combinedRecents.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.browser_recent_title),
                        style = vianLegendStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        combinedRecents.forEach { (title, url, isBookmark) ->
                            val label = title.ifBlank { BrowserNavigationPolicy.displayHost(url) }
                            Row(
                                modifier = Modifier
                                    .widthIn(max = 260.dp)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                    .clickable { onSearchOrNavigate(url) }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isBookmark) {
                                    BrowserIcons.Star(tint = MaterialTheme.colorScheme.primary, filled = true, size = 15.dp)
                                } else {
                                    BrowserIcons.History(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 15.dp)
                                }
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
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

@Composable
private fun QuickLinkTile(
    item: QuickLinkItem,
    showDelete: Boolean,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileShape = RoundedCornerShape(VianSizing.cardCorner)
    val deleteDesc = stringResource(R.string.browser_quick_link_delete)
    val monogram = item.badge.ifBlank { item.title.take(1) }.uppercase()

    Box(
        modifier = modifier
            .height(104.dp)
            .clip(tileShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, tileShape)
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = monogram,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (showDelete) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(VianTheme.errorSurface)
                    .clickable(onClick = onDelete)
                    .semantics { contentDescription = deleteDesc },
                contentAlignment = Alignment.Center,
            ) {
                BrowserIcons.Close(tint = VianTheme.statusError, size = 12.dp)
            }
        }
    }
}
