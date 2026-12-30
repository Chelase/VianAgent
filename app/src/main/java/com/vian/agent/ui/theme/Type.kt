package com.vian.agent.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * Vian Precision Cockpit 排版体系：
 * - 车机一臂距离可读：bodyMedium 19sp / bodySmall 15sp
 * - 仪表遥测大数字启用等宽数字特性（tnum），避免数值跳动抖动
 * - 终端字体 VianDataText.terminal 参与 PTY 行列计算，保持既有协议不变
 */
private val uiFont = FontFamily.SansSerif
private val dataFont = FontFamily.Monospace

val VianTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Bold,
        fontSize = 44.sp,
        lineHeight = 52.sp,
        letterSpacing = (-0.02f).em,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Bold,
        fontSize = 36.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.015f).em,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
        letterSpacing = (-0.015f).em,
    ),
    headlineMedium = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.01f).em,
    ),
    headlineSmall = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.005f).em,
    ),
    titleLarge = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 28.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 19.sp,
        lineHeight = 26.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 17.sp,
        lineHeight = 24.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 21.sp,
        lineHeight = 30.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 19.sp,
        lineHeight = 28.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.01f.em,
    ),
    labelMedium = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.015f.em,
    ),
    labelSmall = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 19.sp,
        letterSpacing = 0.02f.em,
    ),
)

/** 工具栏与座舱分区标题。 */
val vianLegendStyle = TextStyle(
    fontFamily = uiFont,
    fontWeight = FontWeight.SemiBold,
    fontSize = 15.sp,
    lineHeight = 21.sp,
    letterSpacing = 0.06f.em,
)

object VianDataText {
    /** 首页主遥测仪表大数字（车速 / 电量 / 续航）。 */
    val heroMetric = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Bold,
        fontSize = 52.sp,
        lineHeight = 58.sp,
        letterSpacing = (-0.025f).em,
        fontFeatureSettings = "tnum",
    )

    /** 常规仪表卡片遥测读数。 */
    val metric = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.02f).em,
        fontFeatureSettings = "tnum",
    )

    /** 紧凑型次级仪表读数。 */
    val metricCompact = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.015f).em,
        fontFeatureSettings = "tnum",
    )

    /** 仪表微标签（宽字距大写 / 遥测字段名；13sp 适配真车 fontScale=0.9 清晰度）。 */
    val instrumentLabel = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 1.2.sp,
    )

    /** 仪表数值单位（km、%、km/h 等）。 */
    val unit = TextStyle(
        fontFamily = uiFont,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.4.sp,
    )

    val standard = TextStyle(
        fontFamily = dataFont,
        fontWeight = FontWeight.Normal,
        fontSize = 17.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.01f.em,
        fontFeatureSettings = "tnum",
    )

    val large = TextStyle(
        fontFamily = dataFont,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.01f).em,
        fontFeatureSettings = "tnum",
    )

    // 等宽格大小参与 PTY 尺寸计算，保留既有终端协议。
    val terminal = TextStyle(
        fontFamily = dataFont,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 32.sp,
    )
}
