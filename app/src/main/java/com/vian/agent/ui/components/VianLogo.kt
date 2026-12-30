package com.vian.agent.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.ui.theme.VianSizing
import com.vian.agent.ui.theme.VianTheme

/** 品牌环形灯组矢量标志。 */
@Composable
fun VianLogo(
    modifier: Modifier = Modifier,
    size: Dp = VianSizing.logoSize,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    Icon(
        painter = painterResource(R.drawable.ic_brand_mark),
        contentDescription = null,
        modifier = modifier.size(size),
        tint = tint,
    )
}

/**
 * Mira 蓝白原生品牌徽章：用于首页、对话页、导航轨与助手头像。
 * 主态为皇室蔚蓝→天空青双色渐变嵌纯白徽标，浅态为柔和钴蓝容器嵌蔚蓝徽标。
 */
@Composable
fun VianBrandBadge(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    tonal: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val extended = VianTheme
    val shape = RoundedCornerShape(size * 0.28f)
    val bgBrush = if (tonal) {
        Brush.verticalGradient(
            listOf(
                colors.primaryContainer,
                lerp(colors.primaryContainer, extended.panelBackground, if (extended.isDark) 0.35f else 0.45f),
            ),
        )
    } else {
        Brush.linearGradient(
            listOf(
                colors.primary,
                lerp(colors.primary, colors.secondary, 0.52f),
            ),
        )
    }
    val borderBrush = Brush.verticalGradient(
        listOf(
            if (tonal) colors.primary.copy(alpha = 0.36f) else Color.White.copy(alpha = 0.45f),
            if (tonal) colors.primary.copy(alpha = 0.16f) else colors.primary,
        ),
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bgBrush)
            .border(VianSizing.hairline, borderBrush, shape),
        contentAlignment = Alignment.Center,
    ) {
        VianLogo(
            size = size * 0.70f,
            tint = if (tonal) colors.primary else colors.onPrimary,
        )
    }
}
