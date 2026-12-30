package com.vian.agent.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.ui.theme.VianDataText
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianSpacing
import com.vian.agent.ui.theme.VianTheme
import com.vian.agent.ui.theme.vianLegendStyle

/** 座舱精工承载面材质层级。 */
enum class CockpitSurfaceTone {
    /** 常规瓷白/深蓝面板（顶部微光 + 冰蓝轮廓）。 */
    PANEL,
    /** 抬升重点模块（更明晰的钴蓝轮廓与纯净层次）。 */
    ELEVATED,
    /** Mira 蔚蓝强调模块（柔和天蓝顶部晕染 + 鲜明蔚蓝上边框）。 */
    ACCENT,
    /** 琥珀警告/驾驶能量模块（仅用于警告、驾驶受限与敏感确认）。 */
    AMBER,
    /** 冷雾浅蓝/深海蓝下沉槽（输入框、字幕舱、分段开关轨道、数据槽）。 */
    WELL,
}

/**
 * 为任意容器施加 Vian Mira 蓝白精工表面与微光边框。
 * 所有色彩均从 MaterialTheme / VianTheme 动态派生，自动适配蓝白日间与深蓝夜航。
 */
@Composable
fun Modifier.cockpitSurface(
    tone: CockpitSurfaceTone = CockpitSurfaceTone.PANEL,
    cornerRadius: Dp = VianSizing.cardCorner,
    borderColorOverride: Color? = null,
): Modifier {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val shape = RoundedCornerShape(cornerRadius)

    val fillBrush = when (tone) {
        CockpitSurfaceTone.PANEL -> if (extended.isDark) {
            Brush.verticalGradient(
                0.0f to lerp(extended.panelBackground, extended.panelElevated, 0.45f),
                0.42f to extended.panelBackground,
                1.0f to extended.panelBackground,
            )
        } else {
            Brush.verticalGradient(
                0.0f to extended.panelBackground,
                0.68f to extended.panelBackground,
                1.0f to lerp(extended.panelBackground, colors.background, 0.24f),
            )
        }
        CockpitSurfaceTone.ELEVATED -> if (extended.isDark) {
            Brush.verticalGradient(
                0.0f to lerp(extended.panelElevated, colors.primary, 0.08f),
                0.45f to extended.panelElevated,
                1.0f to lerp(extended.panelElevated, extended.panelBackground, 0.25f),
            )
        } else {
            Brush.verticalGradient(
                0.0f to extended.panelElevated,
                0.75f to extended.panelElevated,
                1.0f to lerp(extended.panelElevated, colors.primaryContainer, 0.14f),
            )
        }
        CockpitSurfaceTone.ACCENT -> if (extended.isDark) {
            Brush.verticalGradient(
                0.0f to lerp(extended.panelElevated, colors.primary, 0.20f),
                0.48f to lerp(extended.panelBackground, colors.primary, 0.07f),
                1.0f to extended.panelBackground,
            )
        } else {
            Brush.verticalGradient(
                0.0f to lerp(extended.panelBackground, colors.primaryContainer, 0.72f),
                0.46f to lerp(extended.panelBackground, colors.primaryContainer, 0.22f),
                1.0f to extended.panelBackground,
            )
        }
        CockpitSurfaceTone.AMBER -> Brush.verticalGradient(
            0.0f to lerp(extended.panelElevated, extended.amberSurface, if (extended.isDark) 0.55f else 0.70f),
            0.48f to lerp(extended.panelBackground, extended.amberSurface, if (extended.isDark) 0.18f else 0.24f),
            1.0f to extended.panelBackground,
        )
        CockpitSurfaceTone.WELL -> Brush.verticalGradient(
            0.0f to lerp(extended.wellBackground, colors.primary, if (extended.isDark) 0.04f else 0.02f),
            1.0f to extended.wellBackground,
        )
    }

    val borderBrush = if (borderColorOverride != null) {
        Brush.verticalGradient(
            0.0f to lerp(borderColorOverride, extended.specularBorder, if (extended.isDark) 0.22f else 0.14f),
            0.35f to borderColorOverride,
            1.0f to borderColorOverride.copy(alpha = 0.75f),
        )
    } else {
        when (tone) {
            CockpitSurfaceTone.PANEL -> Brush.verticalGradient(
                0.0f to if (extended.isDark) extended.specularBorder else colors.outline.copy(alpha = 0.55f),
                0.35f to colors.outlineVariant,
                1.0f to colors.outlineVariant,
            )
            CockpitSurfaceTone.ELEVATED -> Brush.verticalGradient(
                0.0f to if (extended.isDark) colors.primary.copy(alpha = 0.34f) else colors.primary.copy(alpha = 0.26f),
                0.35f to colors.outline,
                1.0f to colors.outlineVariant,
            )
            CockpitSurfaceTone.ACCENT -> Brush.verticalGradient(
                0.0f to colors.primary.copy(alpha = if (extended.isDark) 0.60f else 0.48f),
                0.42f to colors.primary.copy(alpha = if (extended.isDark) 0.24f else 0.22f),
                1.0f to colors.outlineVariant,
            )
            CockpitSurfaceTone.AMBER -> Brush.verticalGradient(
                0.0f to extended.amberAccent.copy(alpha = if (extended.isDark) 0.62f else 0.52f),
                0.38f to extended.amberAccent.copy(alpha = if (extended.isDark) 0.24f else 0.20f),
                1.0f to colors.outlineVariant,
            )
            CockpitSurfaceTone.WELL -> Brush.verticalGradient(
                0.0f to colors.outlineVariant,
                0.65f to colors.outlineVariant.copy(alpha = 0.80f),
                1.0f to if (extended.isDark) Color.White.copy(alpha = 0.08f) else extended.specularBorder,
            )
        }
    }

    return this
        .clip(shape)
        .background(fillBrush)
        .border(width = VianSizing.hairline, brush = borderBrush, shape = shape)
}

/**
 * 共享精工座舱卡片：保持既有签名兼容浏览器/工程页/设置表单，采用 Mira 蓝白瓷面与冰蓝边框。
 */
@Composable
fun VianCard(
    modifier: Modifier = Modifier,
    padding: Dp = VianSizing.cardPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .cockpitSurface(tone = CockpitSurfaceTone.PANEL, cornerRadius = VianSizing.cardCorner)
            .padding(padding),
        content = content,
    )
}

/**
 * 全幅精工座舱模块容器：支持可选眉标（蔚蓝遥测微标）、标题、右侧动作/徽章槽及五种物理材质层级。
 */
@Composable
fun CockpitPanel(
    modifier: Modifier = Modifier,
    title: String? = null,
    eyebrow: String? = null,
    tone: CockpitSurfaceTone = CockpitSurfaceTone.PANEL,
    cornerRadius: Dp = VianSizing.panelCorner,
    contentPadding: PaddingValues = PaddingValues(VianSizing.panelPadding),
    headerTrailing: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val eyebrowColor = when (tone) {
        CockpitSurfaceTone.AMBER -> extended.amberAccent
        CockpitSurfaceTone.WELL -> extended.textTertiary
        else -> colors.primary
    }

    Column(
        modifier = modifier
            .cockpitSurface(tone = tone, cornerRadius = cornerRadius)
            .padding(contentPadding),
    ) {
        if (eyebrow != null || title != null || headerTrailing != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VianSpacing.md),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(VianSpacing.xxs),
                ) {
                    if (eyebrow != null) {
                        Text(
                            text = eyebrow.uppercase(),
                            style = VianDataText.instrumentLabel,
                            color = eyebrowColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (title != null) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (headerTrailing != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
                        content = headerTrailing,
                    )
                }
            }
            Spacer(modifier = Modifier.height(VianSpacing.md))
        }
        content()
    }
}

/**
 * 冷雾蓝/深海蓝下沉仪表槽：用于实时转写字幕舱、输入框底座、状态摘要槽与分组选项底盘。
 */
@Composable
fun CockpitWell(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = VianSizing.wellCorner,
    contentPadding: PaddingValues = PaddingValues(VianSpacing.md),
    borderColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .cockpitSurface(
                tone = CockpitSurfaceTone.WELL,
                cornerRadius = cornerRadius,
                borderColorOverride = borderColor,
            )
            .padding(contentPadding),
        content = content,
    )
}

/**
 * 车规遥测仪表磁贴：鲜明蔚蓝指示刻度 + 等宽大数字读数 + 双色蓝青刻线进度条 + 触控反馈。
 */
@Composable
fun CockpitMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    subtitle: String? = null,
    progress: Float? = null,
    tone: VianStatusTone = VianStatusTone.NEUTRAL,
    hero: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val toneColor = when (tone) {
        VianStatusTone.SUCCESS -> extended.statusSuccess
        VianStatusTone.WARNING -> extended.amberAccent
        VianStatusTone.ERROR -> extended.statusError
        VianStatusTone.INFO -> colors.primary
        VianStatusTone.NEUTRAL -> colors.primary
    }
    val surfaceTone = when {
        tone == VianStatusTone.WARNING -> CockpitSurfaceTone.AMBER
        hero -> CockpitSurfaceTone.ELEVATED
        else -> CockpitSurfaceTone.PANEL
    }

    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && onClick != null) 0.975f else 1f,
        animationSpec = tween(90),
        label = "metricCardScale",
    )

    val interactiveModifier = if (onClick != null) {
        Modifier
            .scale(scale)
            .heightIn(min = VianSizing.touchTarget)
            .cockpitSurface(tone = surfaceTone, cornerRadius = VianSizing.cardCorner)
            .clickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
    } else {
        Modifier.cockpitSurface(tone = surfaceTone, cornerRadius = VianSizing.cardCorner)
    }

    Column(
        modifier = modifier
            .then(interactiveModifier)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
        ) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(3.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        if (tone == VianStatusTone.INFO || tone == VianStatusTone.NEUTRAL) {
                            Brush.horizontalGradient(listOf(colors.primary, colors.secondary))
                        } else {
                            Brush.horizontalGradient(listOf(toneColor, toneColor))
                        },
                    ),
            )
            Text(
                text = label.uppercase(),
                style = VianDataText.instrumentLabel,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = value,
                style = if (hero) VianDataText.heroMetric else VianDataText.metric,
                color = if (tone == VianStatusTone.INFO) colors.primary else colors.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            if (!unit.isNullOrBlank()) {
                Text(
                    text = unit,
                    style = VianDataText.unit,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = if (hero) 9.dp else 6.dp),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        if (progress != null) {
            val clamped = progress.coerceIn(0f, 1f)
            val useDualBlue = tone == VianStatusTone.NEUTRAL || tone == VianStatusTone.INFO
            val startFill = if (useDualBlue) colors.primary else toneColor
            val endFill = if (useDualBlue) colors.secondary else toneColor
            val trackColor = extended.wellBackground
            val notchColor = extended.panelBackground.copy(alpha = 0.80f)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            ) {
                val radius = CornerRadius(size.height * 0.5f, size.height * 0.5f)
                drawRoundRect(color = trackColor, size = size, cornerRadius = radius)
                val fillW = (size.width * clamped).coerceAtLeast(if (clamped > 0f) size.height else 0f)
                if (fillW > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(startFill, endFill),
                            startX = 0f,
                            endX = fillW,
                        ),
                        size = Size(fillW, size.height),
                        cornerRadius = radius,
                    )
                }
                val notchWidth = 1.5.dp.toPx()
                listOf(0.25f, 0.50f, 0.75f).forEach { mark ->
                    val x = size.width * mark
                    drawLine(
                        color = notchColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = notchWidth,
                    )
                }
            }
        }

        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = extended.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 区块分组标题：蔚蓝→天青渐变短刻线 + 蓝调精工标题。 */
@Composable
fun VianSectionHeader(title: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VianSpacing.sm),
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(15.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(colors.primary, colors.secondary))),
        )
        Text(
            text = title,
            style = vianLegendStyle,
            color = lerp(colors.onSurfaceVariant, colors.primary, 0.28f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 诊断与键值数据行。 */
@Composable
fun VianDataRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .padding(vertical = VianSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(VianSpacing.md))
        Text(
            text = value,
            style = VianDataText.standard,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun VianRowDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier,
        thickness = VianSizing.hairline,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
