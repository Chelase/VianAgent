package com.vian.agent.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.ui.browser.BrowserIcons
import com.vian.agent.ui.theme.*

enum class VianDestination(@param:StringRes val label: Int, val icon: Int) {
    Home(R.string.nav_home, R.drawable.ic_nav_home),
    Chat(R.string.action_chat, R.drawable.ic_nav_chat),
    Browser(R.string.nav_browser, R.drawable.ic_nav_browser),
    Settings(R.string.action_settings, R.drawable.ic_nav_settings),
    Engineer(R.string.nav_engineer, R.drawable.ic_nav_engineer),
}

private val railDestinations = listOf(
    VianDestination.Home, VianDestination.Chat, VianDestination.Browser, VianDestination.Settings,
)

/**
 * Vian Mira 蓝白原生工作台全幅外壳：
 * 左侧固定 96dp 磨砂蔚蓝工作台 Dock（双色蓝渐变品牌徽标 + 4 项主导航模块 + 底部低调截图键），
 * 选中项采用左侧 4dp 皇室蓝发光指示条 + 悬浮纯白/深蓝圆角方卡与蔚蓝描边。
 */
@Composable
fun VianAppShell(
    destination: VianDestination,
    driveRestricted: Boolean,
    onNavigate: (VianDestination) -> Unit,
    onCapture: (() -> Unit)? = null,
    browserReturn: VianDestination? = null,
    updateAvailable: Boolean = false,
    content: @Composable () -> Unit,
) {
    BackHandler(enabled = destination != VianDestination.Home) {
        onNavigate(when {
            driveRestricted -> VianDestination.Home
            destination == VianDestination.Engineer -> VianDestination.Settings
            destination == VianDestination.Browser -> browserReturn ?: VianDestination.Home
            else -> VianDestination.Home
        })
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val compact = maxWidth < VianSizing.paneMinWidth
        val active = if (destination == VianDestination.Engineer) VianDestination.Settings else destination
        val extended = VianTheme
        val colors = MaterialTheme.colorScheme
        val railBrush = Brush.verticalGradient(
            listOf(
                lerp(extended.rail, colors.primaryContainer, if (extended.isDark) 0.14f else 0.30f),
                extended.rail,
            ),
        )

        Row(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(if (compact) VianSizing.railCompactWidth else VianSizing.cockpitRailWidth)
                    .fillMaxHeight()
                    .background(railBrush)
                    .padding(top = VianSpacing.md, bottom = VianSpacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 顶部 Mira 皇室蓝→天空青品牌徽标锚点
                val emblemShape = RoundedCornerShape(14.dp)
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(emblemShape)
                        .background(
                            Brush.linearGradient(
                                listOf(colors.primary, lerp(colors.primary, colors.secondary, 0.55f)),
                            ),
                        )
                        .border(
                            width = VianSizing.hairline,
                            brush = Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.45f), colors.primary),
                            ),
                            shape = emblemShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    VianLogo(
                        size = 28.dp,
                        tint = colors.onPrimary,
                    )
                }

                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier
                        .width(28.dp)
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(colors.primary.copy(alpha = 0.24f)),
                )
                Spacer(Modifier.height(VianSpacing.md))

                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                ) {
                    railDestinations.forEach { item ->
                        RailItem(
                            item = item,
                            selected = active == item,
                            enabled = !driveRestricted || item == VianDestination.Home || item == VianDestination.Chat,
                            showUpdate = item == VianDestination.Settings && updateAvailable && !driveRestricted,
                            onClick = { onNavigate(item) },
                        )
                    }
                }

                // 截图键收纳在工作台 Dock 底部，与浏览器菜单互斥
                if (onCapture != null && !driveRestricted && destination != VianDestination.Browser) {
                    val captureLabel = stringResource(R.string.capture_screen)
                    val captureShape = RoundedCornerShape(VianSizing.controlCorner)
                    Box(
                        modifier = Modifier
                            .size(VianSizing.touchTarget)
                            .clip(captureShape)
                            .clickable(role = Role.Button, onClick = onCapture)
                            .semantics { contentDescription = captureLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(captureShape)
                                .background(if (extended.isDark) extended.wellBackground else extended.panelBackground)
                                .border(
                                    width = VianSizing.hairline,
                                    color = colors.outline.copy(alpha = 0.72f),
                                    shape = captureShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_capture),
                                contentDescription = null,
                                tint = colors.primary.copy(alpha = 0.85f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }

            // 冰蓝垂直分隔线
            Box(
                Modifier
                    .width(VianSizing.hairline)
                    .fillMaxHeight()
                    .background(colors.outlineVariant),
            )
            Box(Modifier.weight(1f).fillMaxHeight()) { content() }
        }
    }
}

@Composable
internal fun UpdateIndicator(modifier: Modifier = Modifier) {
    val label = stringResource(R.string.update_indicator)
    val accent = VianTheme.amberAccent
    Box(
        modifier = modifier
            .size(14.dp)
            .clip(CircleShape)
            .background(accent.copy(alpha = 0.24f))
            .semantics { stateDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(VianSizing.dotSize)
                .clip(CircleShape)
                .background(accent),
        )
    }
}

@Composable
private fun RailItem(
    item: VianDestination,
    selected: Boolean,
    enabled: Boolean,
    showUpdate: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val iconTint = when {
        selected -> colors.primary
        enabled -> colors.onSurfaceVariant
        else -> extended.textTertiary.copy(alpha = 0.50f)
    }
    val labelColor = when {
        selected -> if (extended.isDark) colors.onSurface else colors.primary
        enabled -> colors.onSurfaceVariant
        else -> extended.textTertiary.copy(alpha = 0.50f)
    }
    val tileShape = RoundedCornerShape(16.dp)
    val activeBorderBrush = Brush.verticalGradient(
        listOf(
            colors.primary.copy(alpha = if (extended.isDark) 0.48f else 0.38f),
            colors.primary.copy(alpha = if (extended.isDark) 0.22f else 0.18f),
        ),
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VianSizing.railItemHeight)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // 左侧 4dp 皇室蓝垂直发光指示条 + 柔光溢出（日夜间均有效）
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(20.dp)
                    .height(48.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(extended.accentGlow, Color.Transparent),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .width(4.dp)
                    .height(38.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(
                        Brush.verticalGradient(listOf(colors.primary, colors.secondary)),
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
        ) {
            Box(
                modifier = Modifier
                    .size(VianSizing.railIndicatorWidth, VianSizing.railIndicatorHeight)
                    .clip(tileShape)
                    .then(
                        if (selected) {
                            Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            extended.railActiveBg,
                                            lerp(extended.railActiveBg, colors.primaryContainer, if (extended.isDark) 0.14f else 0.20f),
                                        ),
                                    ),
                                )
                                .border(1.2.dp, activeBorderBrush, tileShape)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(item.icon),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(VianSizing.iconSize),
                )
                if (showUpdate) {
                    UpdateIndicator(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 5.dp))
                }
            }
            Text(
                text = stringResource(item.label),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                ),
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Mira 蓝白原生子页顶栏（如工程师诊断页）：
 * 纯白/深蓝精工承载面 + 柔和钴蓝返回钮 + 宽幅标题与状态铭牌，保留既有签名。
 */
@Composable
fun VianSubpageTopBar(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val backShape = RoundedCornerShape(VianSizing.controlCorner)
    Column(modifier = modifier.fillMaxWidth().background(extended.panelBackground)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VianSizing.topBarHeight)
                .padding(horizontal = VianSpacing.lg, vertical = VianSpacing.sm),
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = VianSizing.touchTarget)
                    .clip(backShape)
                    .background(colors.primaryContainer)
                    .border(
                        width = VianSizing.hairline,
                        color = colors.primary.copy(alpha = 0.28f),
                        shape = backShape,
                    )
                    .clickable(role = Role.Button, onClick = onBackClick)
                    .padding(horizontal = VianSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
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
                VianStatusBadge(text = badge, tone = VianStatusTone.INFO)
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        VianRowDivider()
    }
}
