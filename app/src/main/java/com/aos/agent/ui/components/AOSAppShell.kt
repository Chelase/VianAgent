package com.aos.agent.ui.components

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aos.agent.R
import com.aos.agent.ui.browser.BrowserIcons
import com.aos.agent.ui.theme.*

enum class AOSDestination(@param:StringRes val label: Int, val icon: Int) {
    Home(R.string.nav_home, R.drawable.ic_nav_home),
    Chat(R.string.action_chat, R.drawable.ic_nav_chat),
    Browser(R.string.nav_browser, R.drawable.ic_nav_browser),
    Settings(R.string.action_settings, R.drawable.ic_nav_settings),
    Engineer(R.string.nav_engineer, R.drawable.ic_nav_engineer),
}

private val railDestinations = listOf(
    AOSDestination.Home, AOSDestination.Chat, AOSDestination.Browser, AOSDestination.Settings,
)

/**
 * 现代全幅应用外壳：
 * 左侧固定 4 项主导航轨（首页 / 对话 / 浏览器 / 设置），工程师诊断收拢至设置内；
 * 右侧内容区紧贴 1dp 发丝分隔线铺满全幅。
 */
@Composable
fun AOSAppShell(
    destination: AOSDestination,
    driveRestricted: Boolean,
    onNavigate: (AOSDestination) -> Unit,
    onCapture: (() -> Unit)? = null,
    browserReturn: AOSDestination? = null,
    content: @Composable () -> Unit,
) {
    BackHandler(enabled = destination != AOSDestination.Home) {
        onNavigate(when {
            driveRestricted -> AOSDestination.Home
            destination == AOSDestination.Engineer -> AOSDestination.Settings
            destination == AOSDestination.Browser -> browserReturn ?: AOSDestination.Home
            else -> AOSDestination.Home
        })
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val compact = maxWidth < AOSSizing.paneMinWidth
        val active = if (destination == AOSDestination.Engineer) AOSDestination.Settings else destination
        Row(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(if (compact) AOSSizing.railCompactWidth else AOSSizing.railWidth)
                    .fillMaxHeight()
                    .background(AOSTheme.rail)
                    .padding(vertical = AOSSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
                ) {
                    railDestinations.forEach { item ->
                        RailItem(
                            item = item,
                            selected = active == item,
                            enabled = !driveRestricted || item == AOSDestination.Home || item == AOSDestination.Chat,
                            onClick = { onNavigate(item) },
                        )
                    }
                }
                // 与浏览器菜单互斥，截图键收纳在导航轨底部，不遮挡内容区与输入栏。
                if (onCapture != null && !driveRestricted && destination != AOSDestination.Browser) {
                    val captureLabel = stringResource(R.string.capture_screen)
                    Box(
                        modifier = Modifier
                            .size(AOSSizing.touchTarget)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onCapture)
                            .semantics { contentDescription = captureLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(AOSSizing.hairline, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_capture),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(AOSSizing.hairline).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    }
}

@Composable
private fun RailItem(item: AOSDestination, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tint = when {
        selected -> colors.primary
        enabled -> colors.onSurfaceVariant
        else -> AOSTheme.textTertiary
    }
    Column(
        Modifier.fillMaxWidth().heightIn(min = AOSSizing.railItemHeight)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(vertical = AOSSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AOSSpacing.xs, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.size(AOSSizing.railIndicatorWidth, AOSSizing.railIndicatorHeight)
                .clip(CircleShape)
                .background(if (selected) colors.primaryContainer else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(item.icon),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(AOSSizing.iconSize),
            )
        }
        Text(
            text = stringResource(item.label),
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = tint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 现代子页吸顶工具栏（如工程师诊断页）：
 * 与浏览器、设置顶栏同构——纯色承载面 + 发丝底线 + 可读胶囊返回钮，不占多余纵向空间。
 */
@Composable
fun AOSSubpageTopBar(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = modifier.fillMaxWidth().background(colors.surface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = AOSSizing.topBarHeight)
                .padding(horizontal = AOSSpacing.lg, vertical = AOSSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(AOSSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = AOSSizing.touchTarget)
                    .clip(CircleShape)
                    .background(colors.surfaceContainer)
                    .border(AOSSizing.hairline, colors.outlineVariant, CircleShape)
                    .clickable(role = Role.Button, onClick = onBackClick)
                    .padding(horizontal = AOSSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(AOSSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BrowserIcons.Back(tint = colors.primary, size = 20.dp)
                Text(
                    text = stringResource(R.string.action_back),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.primary,
                    maxLines = 1,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badge != null) {
                AOSStatusBadge(text = badge, tone = AOSStatusTone.NEUTRAL)
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        AOSRowDivider()
    }
}
