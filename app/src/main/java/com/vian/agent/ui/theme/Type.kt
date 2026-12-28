package com.vian.agent.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** 中英文标题与导航共用系统字形，等宽字体只用于数据与终端。 */
private val uiFont = FontFamily.SansSerif
private val dataFont = FontFamily.Monospace

val VianTypography = Typography(
    displayLarge = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Bold, fontSize = 40.sp, lineHeight = 48.sp, letterSpacing = (-0.01f).em),
    headlineLarge = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.01f).em),
    headlineMedium = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = (-0.005f).em),
    headlineSmall = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 30.sp),
    titleMedium = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 28.sp),
    titleSmall = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 26.sp),
    bodyLarge = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 32.sp),
    bodyMedium = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 30.sp),
    bodySmall = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 25.sp),
    labelLarge = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 27.sp, letterSpacing = 0.01f.em),
    labelMedium = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    labelSmall = TextStyle(fontFamily = uiFont, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
)

/** 工具栏及内容分组标题。 */
val vianLegendStyle = TextStyle(
    fontFamily = uiFont, fontWeight = FontWeight.SemiBold,
    fontSize = 17.sp, lineHeight = 24.sp, letterSpacing = 0.01f.em,
)

object VianDataText {
    val standard = TextStyle(fontFamily = dataFont, fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 26.sp, letterSpacing = 0.01f.em)
    val large = TextStyle(fontFamily = dataFont, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.01f).em)
    // 等宽格大小参与 PTY 尺寸计算，保留既有终端协议。
    val terminal = TextStyle(fontFamily = dataFont, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 32.sp)
}
