package com.vian.agent.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * VianAgent 主题（v11「Kiln Porcelain」）：瓷釉日间（主脸） + 墨蓝夜间。
 * 实色窑变钴蓝，无大面积渐变。色值来源见 Color.kt。主题状态存 ThemeStore（DataStore，唯一真相），
 * 切换由设置页触发并重建 Activity，Composable 内不持有主题状态。
 */

private val VianLightColorScheme = lightColorScheme(
    primary = VianAccentPrimaryLight,
    onPrimary = VianOnAccentLight,
    primaryContainer = VianAccentDimLight,
    onPrimaryContainer = VianOnContainerLight,
    secondaryContainer = VianAccentDimLight,
    onSecondaryContainer = VianOnContainerLight,
    secondary = VianAccentSecondaryLight,
    onSecondary = VianOnAccentLight,
    background = VianBgPrimaryLight,
    onBackground = VianTextPrimaryLight,
    surface = VianBgSecondaryLight,
    onSurface = VianTextPrimaryLight,
    surfaceVariant = VianBgTertiaryLight,
    onSurfaceVariant = VianTextSecondaryLight,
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
    secondaryContainer = VianAccentDimDark,
    onSecondaryContainer = VianOnContainerDark,
    secondary = VianAccentSecondaryDark,
    onSecondary = VianOnAccentDark,
    background = VianBgPrimaryDark,
    onBackground = VianTextPrimaryDark,
    surface = VianBgSecondaryDark,
    onSurface = VianTextPrimaryDark,
    surfaceVariant = VianBgTertiaryDark,
    onSurfaceVariant = VianTextSecondaryDark,
    surfaceContainer = VianBgTertiaryDark,
    surfaceContainerHigh = VianBgElevatedDark,
    surfaceContainerHighest = VianBgElevatedDark,
    outline = VianBorderMediumDark,
    outlineVariant = VianBorderSubtleDark,
    error = VianStatusErrorDark,
    onError = VianTextPrimaryDark,
    errorContainer = VianErrorSurfaceDark,
    onErrorContainer = VianStatusErrorDark,
)

/** Material3 色板覆盖不到的扩展 token（语义状态、层级文本、瓷轨、终端），两主题各一份。 */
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
)

private val LocalVianExtendedColors = staticCompositionLocalOf { VianDarkExtendedColors }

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
    val extendedColors = if (darkTheme) VianDarkExtendedColors else VianLightExtendedColors
    CompositionLocalProvider(LocalVianExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) VianDarkColorScheme else VianLightColorScheme,
            typography = VianTypography,
            content = content,
        )
    }
}
