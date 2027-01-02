package com.vian.agent.ui.browser

import android.os.Build
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.vian.agent.R
import com.vian.agent.core.web.AgentControlState
import com.vian.agent.core.web.SearchEngine
import com.vian.agent.data.store.BrowserPreferences
import com.vian.agent.ui.components.CockpitActionButton
import com.vian.agent.ui.components.CockpitButtonStyle
import com.vian.agent.ui.components.VianCard
import com.vian.agent.ui.components.VianPrimaryButton
import com.vian.agent.ui.components.VianRowDivider
import com.vian.agent.ui.components.VianSecondaryButton
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme

/**
 * Ego 人机协作横幅：仅在 Agent 操作中 / 等待用户接管 / 用户已接管时显示于工具栏下方。
 */
@Composable
internal fun EgoCollaborationBanner(
    controlState: AgentControlState,
    actionLabel: String?,
    handoffReason: String?,
    onTakeOver: () -> Unit,
    onCompleteHandoff: () -> Unit,
    onCancelHandoff: () -> Unit,
    onResumeAgent: () -> Unit,
) {
    if (controlState == AgentControlState.IDLE) return

    val extended = VianTheme
    val bg: Color
    val borderColor: Color
    val accent: Color
    when (controlState) {
        AgentControlState.AGENT_ACTIVE -> {
            bg = extended.infoSurface
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            accent = MaterialTheme.colorScheme.primary
        }
        AgentControlState.WAITING_FOR_USER -> {
            bg = extended.warningSurface
            borderColor = extended.statusWarning.copy(alpha = 0.45f)
            accent = extended.statusWarning
        }
        AgentControlState.USER_TAKEN_OVER -> {
            bg = MaterialTheme.colorScheme.surfaceContainer
            borderColor = MaterialTheme.colorScheme.outlineVariant
            accent = MaterialTheme.colorScheme.onSurfaceVariant
        }
        AgentControlState.IDLE -> return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .border(VianSizing.hairline, borderColor)
            .padding(horizontal = VianSpacing.md, vertical = 10.dp)
            .testTag("browser_ego_banner"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BrowserIcons.Sparkle(tint = accent, size = 18.dp)

        when (controlState) {
            AgentControlState.AGENT_ACTIVE -> {
                Text(
                    text = stringResource(
                        R.string.browser_banner_agent_active,
                        actionLabel.orEmpty().ifBlank { "…" },
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = accent,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BannerActionChip(
                    label = stringResource(R.string.browser_banner_take_over),
                    primary = true,
                    onClick = onTakeOver,
                )
            }
            AgentControlState.WAITING_FOR_USER -> {
                Text(
                    text = stringResource(
                        R.string.browser_banner_handoff_title,
                        handoffReason.orEmpty().ifBlank { "…" },
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                BannerActionChip(
                    label = stringResource(R.string.browser_banner_handoff_done),
                    primary = true,
                    onClick = onCompleteHandoff,
                )
                BannerActionChip(
                    label = stringResource(R.string.browser_banner_handoff_cancel),
                    primary = false,
                    onClick = onCancelHandoff,
                )
            }
            AgentControlState.USER_TAKEN_OVER -> {
                Text(
                    text = stringResource(R.string.browser_banner_taken_over),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                BannerActionChip(
                    label = stringResource(R.string.browser_banner_resume_agent),
                    primary = true,
                    onClick = onResumeAgent,
                )
            }
            AgentControlState.IDLE -> Unit
        }
    }
}

@Composable
private fun BannerActionChip(
    label: String,
    primary: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (primary) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface)
            .then(
                if (!primary) {
                    Modifier.border(VianSizing.hairline, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (primary) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * 页内查找悬浮条（位于网页右上角）。
 */
@Composable
internal fun FindInPageBar(
    query: String,
    activeMatch: Int,
    totalMatches: Int,
    onQueryChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    val prevDesc = stringResource(R.string.browser_find_prev)
    val nextDesc = stringResource(R.string.browser_find_next)
    val closeDesc = stringResource(R.string.browser_find_close)

    Row(
        modifier = modifier
            .padding(VianSpacing.sm)
            .widthIn(min = 340.dp, max = 440.dp)
            .height(50.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(VianSizing.borderWidth, MaterialTheme.colorScheme.outline, shape)
            .padding(horizontal = 12.dp)
            .testTag("browser_find_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BrowserIcons.Search(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 16.dp)
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = stringResource(R.string.browser_find_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = VianTheme.textTertiary,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onNext() }),
            )
        }
        if (query.isNotEmpty()) {
            val shownCurrent = if (totalMatches > 0) activeMatch + 1 else 0
            Text(
                text = "$shownCurrent/$totalMatches",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(enabled = totalMatches > 0, onClick = onPrev)
                .semantics { contentDescription = prevDesc },
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.ChevronUp(
                tint = if (totalMatches > 0) MaterialTheme.colorScheme.onSurface else VianTheme.textTertiary,
                size = 16.dp,
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(enabled = totalMatches > 0, onClick = onNext)
                .semantics { contentDescription = nextDesc },
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.ChevronDown(
                tint = if (totalMatches > 0) MaterialTheme.colorScheme.onSurface else VianTheme.textTertiary,
                size = 16.dp,
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose)
                .semantics { contentDescription = closeDesc },
            contentAlignment = Alignment.Center,
        ) {
            BrowserIcons.Close(tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
        }
    }
}

/**
 * Kiln Porcelain 原生错误页（替代 Chromium 丑陋的 chrome-error:// 页面）。
 */
@Composable
internal fun BrowserErrorOverlay(
    error: BrowserPageError,
    onRetry: () -> Unit,
    onGoHome: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(VianSpacing.xl)
            .testTag("browser_error_overlay"),
        contentAlignment = Alignment.Center,
    ) {
        VianCard(modifier = Modifier.fillMaxWidth().widthIn(max = 580.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(VianTheme.errorSurface),
                    contentAlignment = Alignment.Center,
                ) {
                    BrowserIcons.Warning(tint = VianTheme.statusError, size = 28.dp)
                }
                Text(
                    text = stringResource(R.string.browser_error_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = error.readableReason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = VianTheme.statusError,
                )
                if (error.failingUrl.isNotBlank()) {
                    Text(
                        text = error.failingUrl,
                        style = VianDataText.standard,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    VianPrimaryButton(
                        text = stringResource(R.string.action_retry),
                        onClick = onRetry,
                    )
                    VianSecondaryButton(
                        text = stringResource(R.string.browser_error_back_home),
                        onClick = onGoHome,
                    )
                }
            }
        }
    }
}

/**
 * 浏览器「更多 ⋮」下拉菜单：无痕、页内查找、缩放、深色网页、拦截唤端、搜索引擎、截图、清除数据。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowserOverflowMenu(
    expanded: Boolean,
    preferences: BrowserPreferences,
    zoomPercent: Int,
    hasContent: Boolean,
    onDismiss: () -> Unit,
    onNewIncognitoTab: () -> Unit,
    onOpenFindInPage: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetZoom: () -> Unit,
    onToggleDarkWebPages: (Boolean) -> Unit,
    onToggleBlockHijack: (Boolean) -> Unit,
    onSelectSearchEngine: (SearchEngine) -> Unit,
    onCapture: (() -> Unit)?,
    onClearData: () -> Unit,
) {
    val activeEngine = SearchEngine.fromId(preferences.searchEngineId)
    var clearConfirmVisible by remember { mutableStateOf(false) }

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .width(340.dp)
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 新建无痕标签
            MenuActionRow(
                icon = { BrowserIcons.Incognito(tint = MaterialTheme.colorScheme.onSurface, size = 18.dp) },
                label = stringResource(R.string.browser_menu_new_incognito),
                onClick = {
                    onDismiss()
                    onNewIncognitoTab()
                },
            )

            // 页内查找
            MenuActionRow(
                icon = { BrowserIcons.Search(tint = MaterialTheme.colorScheme.onSurface, size = 18.dp) },
                label = stringResource(R.string.browser_menu_find_in_page),
                enabled = hasContent,
                onClick = {
                    onDismiss()
                    onOpenFindInPage()
                },
            )

            // 截图（原本悬浮在右下角，移入此处不遮挡网页）
            if (onCapture != null) {
                MenuActionRow(
                    icon = { BrowserIcons.Camera(tint = MaterialTheme.colorScheme.onSurface, size = 18.dp) },
                    label = stringResource(R.string.browser_menu_capture),
                    onClick = {
                        onDismiss()
                        onCapture()
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 页面缩放控制
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.browser_menu_zoom),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ZoomStepButton("-", onClick = onZoomOut)
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable(onClick = onResetZoom)
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$zoomPercent%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    ZoomStepButton("+", onClick = onZoomIn)
                }
            }

            // 网页深色适配（API 33+）
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.browser_menu_dark_web),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Switch(
                        checked = preferences.darkWebPages,
                        onCheckedChange = onToggleDarkWebPages,
                    )
                }
            }

            // 拦截拉起第三方 App
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BrowserIcons.Shield(tint = MaterialTheme.colorScheme.primary, size = 16.dp)
                    Text(
                        text = stringResource(R.string.browser_menu_block_hijack),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Switch(
                    checked = preferences.blockAppHijack,
                    onCheckedChange = onToggleBlockHijack,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 搜索引擎快速切换
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.browser_menu_search_engine),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SearchEngine.entries.forEach { engine ->
                        val selected = engine == activeEngine
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant,
                                )
                                .clickable { onSelectSearchEngine(engine) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = engine.localizedLabel(),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // 清除浏览数据（必须先经二次确认弹窗，防止误点清空全部登录态）
            MenuActionRow(
                icon = { BrowserIcons.Trash(tint = VianTheme.statusError, size = 18.dp) },
                label = stringResource(R.string.browser_menu_clear_data),
                tint = VianTheme.statusError,
                onClick = {
                    onDismiss()
                    clearConfirmVisible = true
                },
            )
        }
    }

    if (clearConfirmVisible) {
        ClearBrowsingDataConfirmDialog(
            onDismiss = { clearConfirmVisible = false },
            onConfirm = {
                clearConfirmVisible = false
                onClearData()
            },
        )
    }
}

/** 清除浏览数据二次确认对话框（Mira 蓝白座舱风格，防止一键误删所有网站登录态）。 */
@Composable
internal fun ClearBrowsingDataConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val detailShape = RoundedCornerShape(VianSizing.controlCorner)
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("browser_clear_data_dialog"),
        containerColor = colors.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(VianSizing.cardCorner),
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(VianTheme.errorSurface),
                        contentAlignment = Alignment.Center,
                    ) {
                        BrowserIcons.Trash(tint = VianTheme.statusError, size = 22.dp)
                    }
                    Text(
                        text = stringResource(R.string.browser_clear_data_confirm_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.onSurface,
                    )
                }
                VianRowDivider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(detailShape)
                        .background(colors.surfaceContainer)
                        .border(VianSizing.hairline, colors.outlineVariant, detailShape)
                        .padding(VianSpacing.md),
                ) {
                    Text(
                        text = stringResource(R.string.browser_clear_data_confirm_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            CockpitActionButton(
                text = stringResource(R.string.browser_clear_data_confirm_action),
                onClick = onConfirm,
                style = CockpitButtonStyle.DANGER,
            )
        },
        dismissButton = {
            VianSecondaryButton(
                text = stringResource(R.string.browser_dialog_cancel),
                onClick = onDismiss,
            )
        },
    )
}

@Composable
private fun MenuActionRow(
    icon: @Composable () -> Unit,
    label: String,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        icon()
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (enabled) tint else VianTheme.textTertiary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ZoomStepButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(VianSizing.hairline, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** SSL 证书风险提示对话框（绝不静默放行）。 */
@Composable
internal fun SslWarningDialog(state: SslWarningState) {
    AlertDialog(
        onDismissRequest = state.onCancel,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BrowserIcons.Warning(tint = VianTheme.statusWarning, size = 22.dp)
                Text(
                    text = stringResource(R.string.browser_ssl_title),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        },
        text = {
            Text(
                text = stringResource(R.string.browser_ssl_body, state.url, state.errorDescription),
                style = MaterialTheme.typography.bodySmall,
            )
        },
        confirmButton = {
            TextButton(onClick = state.onCancel) {
                Text(
                    text = stringResource(R.string.browser_ssl_cancel),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = state.onProceed) {
                Text(
                    text = stringResource(R.string.browser_ssl_proceed),
                    color = VianTheme.statusError,
                )
            }
        },
    )
}

/** WebView JS alert / confirm / prompt Compose 对话框。 */
@Composable
internal fun JsWebDialog(dialog: JsDialogState) {
    when (dialog) {
        is JsDialogState.Alert -> {
            AlertDialog(
                onDismissRequest = dialog.onConfirm,
                title = { Text(stringResource(R.string.browser_js_alert_title), style = MaterialTheme.typography.titleMedium) },
                text = { Text(dialog.message, style = MaterialTheme.typography.bodySmall) },
                confirmButton = {
                    TextButton(onClick = dialog.onConfirm) {
                        Text(stringResource(R.string.browser_dialog_ok))
                    }
                },
            )
        }
        is JsDialogState.Confirm -> {
            AlertDialog(
                onDismissRequest = { dialog.onResult(false) },
                title = { Text(stringResource(R.string.browser_js_confirm_title), style = MaterialTheme.typography.titleMedium) },
                text = { Text(dialog.message, style = MaterialTheme.typography.bodySmall) },
                confirmButton = {
                    TextButton(onClick = { dialog.onResult(true) }) {
                        Text(stringResource(R.string.browser_dialog_ok))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialog.onResult(false) }) {
                        Text(stringResource(R.string.browser_dialog_cancel))
                    }
                },
            )
        }
        is JsDialogState.Prompt -> {
            var input by remember(dialog) { mutableStateOf(dialog.defaultValue) }
            AlertDialog(
                onDismissRequest = { dialog.onResult(null) },
                title = { Text(stringResource(R.string.browser_js_prompt_title), style = MaterialTheme.typography.titleMedium) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(dialog.message, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { dialog.onResult(input) }) {
                        Text(stringResource(R.string.browser_dialog_ok))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { dialog.onResult(null) }) {
                        Text(stringResource(R.string.browser_dialog_cancel))
                    }
                },
            )
        }
    }
}

/** 添加快捷导航弹窗。 */
@Composable
internal fun AddQuickLinkDialog(
    onDismiss: () -> Unit,
    onSave: (title: String, url: String) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.browser_quick_link_add_title), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.browser_quick_link_name_hint), style = MaterialTheme.typography.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.browser_quick_link_url_hint), style = MaterialTheme.typography.bodySmall) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank() && url.isNotBlank(),
                onClick = { onSave(title.trim(), url.trim()) },
            ) {
                Text(stringResource(R.string.browser_dialog_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.browser_dialog_cancel))
            }
        },
    )
}

/** HTML5 全屏视频承载层 + 右上角退出全屏按钮。 */
@Composable
internal fun FullscreenVideoOverlay(state: FullscreenVideoState) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                (state.view.parent as? ViewGroup)?.removeView(state.view)
                state.view.apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(VianSpacing.md)
                .height(42.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f))
                .clickable(onClick = state.onExit)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.browser_fullscreen_exit),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** 轻量底部反馈条（收藏/下载/拦截唤端等提示）。 */
@Composable
internal fun BrowserSnackbarBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .padding(VianSpacing.md)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondary)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
