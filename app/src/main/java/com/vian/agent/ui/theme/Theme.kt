package com.vian.agent.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Vian Mira Blue-White 主题：
 * 默认 Mira Azure-White（蓝白原生工作台）+ 手动切换 Mira Midnight Sapphire（深蓝夜航）。
 * 色值来源见 Color.kt。主题状态存 ThemeStore（DataStore，唯一真相），
 * 切换由设置页触发并重建 Activity，Composable 内不持有主题状态。
 */

private val VianLightColorScheme = lightColorScheme(
    primary = VianAccentPrimaryLight,
    onPrimary = VianOnAccentLight,
    primaryContainer = VianAccentDimLight,
    onPrimaryContainer = VianOnContainerLight,
    secondary = VianAccentSecondaryLight,
    onSecondary = VianOnAccentLight,
    secondaryContainer = VianAccentDimLight,
    onSecondaryContainer = VianOnContainerLight,
    tertiary = VianAmberAccentLight,
    onTertiary = VianOnAccentLight,
    tertiaryContainer = VianAmberSurfaceLight,
    onTertiaryContainer = VianAmberAccentLight,
    background = VianBgPrimaryLight,
    onBackground = VianTextPrimaryLight,
    surface = VianBgSecondaryLight,
    onSurface = VianTextPrimaryLight,
    surfaceVariant = VianBgTertiaryLight,
    onSurfaceVariant = VianTextSecondaryLight,
    surfaceContainerLow = VianBgSecondaryLight,
    surfaceContainer = VianBgTertiaryLight,
    surfaceContainerHigh = VianBgElevatedLight,
    surfaceContainerHighest = VianBgElevatedLight,
    outline = VianBorderMediumLight,
    outlineVariant = VianBorderSubtleLight,
    error = VianStatusErrorLight,
    onError = VianOnAccentLight,
    errorContainer = VianErrorSurfaceLight,
    onErrorContainer = VianStatusErrorLight,
)

private val VianDarkColorScheme = darkColorScheme(
    primary = VianAccentPrimaryDark,
    onPrimary = VianOnAccentDark,
    primaryContainer = VianAccentDimDark,
    onPrimaryContainer = VianOnContainerDark,
    secondary = VianAccentSecondaryDark,
    onSecondary = VianOnAccentDark,
    secondaryContainer = VianAccentDimDark,
    onSecondaryContainer = VianOnContainerDark,
    tertiary = VianAmberAccentDark,
    onTertiary = Color(0xFF1A1002),
    tertiaryContainer = VianAmberSurfaceDark,
    onTertiaryContainer = VianAmberAccentDark,
    background = VianBgPrimaryDark,
    onBackground = VianTextPrimaryDark,
    surface = VianBgSecondaryDark,
    onSurface = VianTextPrimaryDark,
    surfaceVariant = VianBgTertiaryDark,
    onSurfaceVariant = VianTextSecondaryDark,
    surfaceContainerLow = VianBgSecondaryDark,
    surfaceContainer = VianBgTertiaryDark,
    surfaceContainerHigh = VianBgElevatedDark,
    surfaceContainerHighest = VianBgElevatedDark,
    outline = VianBorderMediumDark,
    outlineVariant = VianBorderSubtleDark,
    error = VianStatusErrorDark,
    onError = Color(0xFF1D0608),
    errorContainer = VianErrorSurfaceDark,
    onErrorContainer = VianStatusErrorDark,
)

/**
 * Material3 色板之外的 Vian 扩展 token：
 * 保留所有既有字段与座舱精工材质字段，统一适配 Mira Azure-White 与 Midnight Sapphire。
 */
@Immutable
data class VianExtendedColors(
    val statusSuccess: Color,
    val statusWarning: Color,
    val statusError: Color,
    val statusInfo: Color,
    val successSurface: Color,
    val warningSurface: Color,
    val errorSurface: Color,
    val infoSurface: Color,
    val textTertiary: Color,
    val borderAccent: Color,
    val rail: Color,
    val onContainer: Color,
    val terminalBackground: Color,
    val terminalForeground: Color,
    val isDark: Boolean,
    val panelBackground: Color,
    val panelElevated: Color,
    val wellBackground: Color,
    val specularBorder: Color,
    val accentGlow: Color,
    val amberAccent: Color,
    val amberSurface: Color,
    val railActiveBg: Color,
    val railIndicator: Color,
)

private val VianLightExtendedColors = VianExtendedColors(
    statusSuccess = VianStatusSuccessLight,
    statusWarning = VianStatusWarningLight,
    statusError = VianStatusErrorLight,
    statusInfo = VianStatusInfoLight,
    successSurface = VianSuccessSurfaceLight,
    warningSurface = VianWarningSurfaceLight,
    errorSurface = VianErrorSurfaceLight,
    infoSurface = VianInfoSurfaceLight,
    textTertiary = VianTextTertiaryLight,
    borderAccent = VianBorderAccentLight,
    rail = VianRailLight,
    onContainer = VianOnContainerLight,
    terminalBackground = VianTerminalBackgroundLight,
    terminalForeground = VianTerminalForeground,
    isDark = false,
    panelBackground = VianBgSecondaryLight,
    panelElevated = VianBgElevatedLight,
    wellBackground = VianBgTertiaryLight,
    specularBorder = VianSpecularBorderLight,
    accentGlow = VianAccentGlowLight,
    amberAccent = VianAmberAccentLight,
    amberSurface = VianAmberSurfaceLight,
    railActiveBg = VianRailActiveBgLight,
    railIndicator = VianRailIndicatorLight,
)

private val VianDarkExtendedColors = VianExtendedColors(
    statusSuccess = VianStatusSuccessDark,
    statusWarning = VianStatusWarningDark,
    statusError = VianStatusErrorDark,
    statusInfo = VianStatusInfoDark,
    successSurface = VianSuccessSurfaceDark,
    warningSurface = VianWarningSurfaceDark,
    errorSurface = VianErrorSurfaceDark,
    infoSurface = VianInfoSurfaceDark,
    textTertiary = VianTextTertiaryDark,
    borderAccent = VianBorderAccentDark,
    rail = VianRailDark,
    onContainer = VianOnContainerDark,
    terminalBackground = VianTerminalBackground,
    terminalForeground = VianTerminalForeground,
    isDark = true,
    panelBackground = VianBgSecondaryDark,
    panelElevated = VianBgElevatedDark,
    wellBackground = VianBgTertiaryDark,
    specularBorder = VianSpecularBorderDark,
    accentGlow = VianAccentGlowDark,
    amberAccent = VianAmberAccentDark,
    amberSurface = VianAmberSurfaceDark,
    railActiveBg = VianRailActiveBgDark,
    railIndicator = VianRailIndicatorDark,
)

private val LocalVianExtendedColors = staticCompositionLocalOf { VianLightExtendedColors }

/** 在 [VianAgentTheme] 作用域内读取扩展色 token。 */
val VianTheme: VianExtendedColors
    @Composable
    @ReadOnlyComposable
    get() = LocalVianExtendedColors.current

@Composable
fun VianAgentTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    val extendedColors = if (darkTheme) VianDarkExtendedColors else VianLightExtendedColors
    CompositionLocalProvider(LocalVianExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) VianDarkColorScheme else VianLightColorScheme,
            typography = VianTypography,
            content = content,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
