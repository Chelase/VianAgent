package com.vian.agent.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Vian Mira Blue-White 色彩系统：
 * - 默认主视觉：Mira Azure-White（蓝白原生工作台日间——冰雾蓝白画布 #EDF3FC + 纯白瓷面 #FFFFFF + 皇室蔚蓝 #2563EB + 天空青 #0EA5E9）
 * - 手动暗色模式：Mira Midnight Sapphire（深蓝夜航——深邃蓝黑画布 #080D18 + 蓝宝石面板 #0F172A + 晴空亮蓝 #60A5FA + 电光天青 #38BDF8）
 *
 * 页面与组件禁止直引本文件常量，必须经 MaterialTheme.colorScheme / VianTheme 消费语义角色。
 */

// —— 默认主视觉：Mira Azure-White（蓝白原生工作台） ——
val VianBgPrimaryLight = Color(0xFFEDF3FC)      // 冰雾蓝白画布（纯白面板自然浮起）
val VianBgSecondaryLight = Color(0xFFFFFFFF)    // 纯净瓷白面板（panelBackground）
val VianBgTertiaryLight = Color(0xFFE7F0FD)     // 冷雾浅蓝下沉槽（wellBackground）
val VianBgElevatedLight = Color(0xFFFFFFFF)     // 抬升纯白精工磁贴（panelElevated）

val VianAccentPrimaryLight = Color(0xFF2563EB)  // Mira 皇室蔚蓝主强调
val VianAccentSecondaryLight = Color(0xFF0EA5E9)// 天空青次强调（双色蓝渐变/声学核心/进度条）
val VianAccentDimLight = Color(0xFFDBEAFE)      // 柔和钴蓝容器底色（徽章/图标座/选中底）
val VianAccentGlowLight = Color(0x2E2563EB)     // ~18% 蔚蓝光学环境晕
val VianAmberAccentLight = Color(0xFFD97706)    // 琥珀警示色（仅用于警告/驾驶受限/敏感确认）
val VianAmberSurfaceLight = Color(0xFFFEF3C7)   // 浅琥珀警告底色

val VianStatusSuccessLight = Color(0xFF15803D)
val VianStatusWarningLight = Color(0xFFD97706)
val VianStatusErrorLight = Color(0xFFDC2626)
val VianStatusInfoLight = Color(0xFF1D4ED8)
val VianSuccessSurfaceLight = Color(0xFFDCFCE7)
val VianWarningSurfaceLight = Color(0xFFFEF3C7)
val VianErrorSurfaceLight = Color(0xFFFEE2E2)
val VianInfoSurfaceLight = Color(0xFFEBF3FF)

val VianTextPrimaryLight = Color(0xFF0F172A)    // 深蓝岩墨主字
val VianTextSecondaryLight = Color(0xFF475569)  // 蓝灰精工次字
val VianTextTertiaryLight = Color(0xFF64748B)   // 冷岩灰标注字
val VianOnAccentLight = Color(0xFFFFFFFF)       // 皇室蓝上的纯白字
val VianOnContainerLight = Color(0xFF1E3A8A)    // 浅钴蓝容器上的深蓝宝石字

val VianBorderSubtleLight = Color(0xFFD3E2F7)   // 冰蓝发丝边框
val VianBorderMediumLight = Color(0xFFADC7EE)   // 雾钴蓝实体控件边框
val VianBorderAccentLight = Color(0xFF2563EB)   // 激活态蔚蓝边框
val VianSpecularBorderLight = Color(0xF2FFFFFF) // 顶部瓷面镜面高光

val VianRailLight = Color(0xFFE3EDFC)           // 磨砂冰蓝左侧工作台导航轨
val VianRailActiveBgLight = Color(0xFFFFFFFF)   // 导航轨选中纯白悬浮块
val VianRailIndicatorLight = Color(0xFF2563EB)  // 导航轨左侧皇室蓝指示条

// —— 手动暗色模式：Mira Midnight Sapphire（深蓝夜航） ——
val VianBgPrimaryDark = Color(0xFF080D18)       // 午夜蓝黑画布
val VianBgSecondaryDark = Color(0xFF0F172A)     // 深蓝宝石面板（panelBackground）
val VianBgTertiaryDark = Color(0xFF0B1222)      // 深海蓝下沉槽（wellBackground）
val VianBgElevatedDark = Color(0xFF16223C)      // 抬升深蓝宝石模块（panelElevated）

val VianAccentPrimaryDark = Color(0xFF60A5FA)   // 晴空亮蓝主强调（对深蓝底与深墨字均达 AAA）
val VianAccentSecondaryDark = Color(0xFF38BDF8) // 电光天青次强调
val VianAccentDimDark = Color(0xFF172B4D)       // 深钴蓝容器底色
val VianAccentGlowDark = Color(0x383B82F6)      // ~22% 蔚蓝环境光晕
val VianAmberAccentDark = Color(0xFFF59E0B)     // 夜间琥珀警示色
val VianAmberSurfaceDark = Color(0xFF2B1F09)    // 夜间琥珀底槽

val VianStatusSuccessDark = Color(0xFF34D399)
val VianStatusWarningDark = Color(0xFFF59E0B)
val VianStatusErrorDark = Color(0xFFF87171)
val VianStatusInfoDark = Color(0xFF60A5FA)
val VianSuccessSurfaceDark = Color(0xFF0B2922)
val VianWarningSurfaceDark = Color(0xFF2B1F09)
val VianErrorSurfaceDark = Color(0xFF33141B)
val VianInfoSurfaceDark = Color(0xFF132544)

val VianTextPrimaryDark = Color(0xFFF1F5FD)     // 冰白主字
val VianTextSecondaryDark = Color(0xFF9FB4D4)   // 冰银蓝次字
val VianTextTertiaryDark = Color(0xFF647A9E)    // 深蓝灰标注
val VianOnAccentDark = Color(0xFF061229)        // 亮蓝上的深墨蓝字
val VianOnContainerDark = Color(0xFFE0EEFF)     // 深钴蓝容器上的冰白字

val VianBorderSubtleDark = Color(0xFF1E2D4A)    // 深海蓝静默发丝线
val VianBorderMediumDark = Color(0xFF2E436E)    // 深钴蓝控件边框
val VianBorderAccentDark = Color(0xFF60A5FA)    // 亮蓝激活边框
val VianSpecularBorderDark = Color(0x28E0EEFF)  // 顶部冰蓝镜面高光

val VianRailDark = Color(0xFF060B15)            // 午夜深蓝左侧导航轨
val VianRailActiveBgDark = Color(0xFF162544)    // 导航轨选中深蓝精工块
val VianRailIndicatorDark = Color(0xFF3B82F6)   // 导航轨左侧亮蓝发光条

// —— 终端配色 ——
val VianTerminalBackground = Color(0xFF060B15)
val VianTerminalBackgroundLight = Color(0xFF0F172A)
val VianTerminalForeground = Color(0xFFD6E8FF)
