package com.vian.agent.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vian.agent.R
import com.vian.agent.ui.theme.VianSizing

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

/** 圆形品牌徽章：用于首页、对话页与助手头像，与浏览器起始页徽章保持同源比例。 */
@Composable
fun VianBrandBadge(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    tonal: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (tonal) colors.primaryContainer else colors.primary),
        contentAlignment = Alignment.Center,
    ) {
        VianLogo(
            size = size * 0.78f,
            tint = if (tonal) colors.primary else colors.onPrimary,
        )
    }
}
