package com.vian.agent.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnitType
import com.vian.agent.data.store.ThemeStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Vian Mira 蓝白原生工作台（默认日间）与深蓝夜航双主题、WCAG 对比度、车规触控尺寸与遥测排版守护测试。 */
class DesignTokensTest {

    @Test
    fun miraAzureWhiteLight_isDefaultTheme() {
        assertFalse(ThemeStore.DEFAULT_DARK)
    }

    @Test
    fun lightMiraAzureWhiteTokens_matchDesignSpecAndAvoidWarmBeige() {
        assertEquals(Color(0xFFEDF3FC), VianBgPrimaryLight)
        assertEquals(Color(0xFFFFFFFF), VianBgSecondaryLight)
        assertEquals(Color(0xFFE7F0FD), VianBgTertiaryLight)
        assertEquals(Color(0xFFFFFFFF), VianBgElevatedLight)
        assertEquals(Color(0xFFE3EDFC), VianRailLight)
        assertEquals(Color(0xFFFFFFFF), VianRailActiveBgLight)
        assertEquals(Color(0xFF2563EB), VianRailIndicatorLight)
        assertNotEquals(Color(0xFFE8E6E0), VianBgPrimaryLight)
    }

    @Test
    fun darkMidnightSapphireTokens_matchDesignSpec() {
        assertEquals(Color(0xFF080D18), VianBgPrimaryDark)
        assertEquals(Color(0xFF0F172A), VianBgSecondaryDark)
        assertEquals(Color(0xFF0B1222), VianBgTertiaryDark)
        assertEquals(Color(0xFF16223C), VianBgElevatedDark)
        assertEquals(Color(0xFF060B15), VianRailDark)
        assertEquals(Color(0xFF162544), VianRailActiveBgDark)
        assertEquals(Color(0xFF3B82F6), VianRailIndicatorDark)
    }

    @Test
    fun lightBlueAccentAndStatusTokens_matchDesignSpec() {
        assertEquals(Color(0xFF2563EB), VianAccentPrimaryLight)
        assertEquals(Color(0xFF0EA5E9), VianAccentSecondaryLight)
        assertEquals(Color(0xFFDBEAFE), VianAccentDimLight)
        assertEquals(Color(0xFF1D4ED8), VianStatusInfoLight)
        assertEquals(Color(0xFFD97706), VianAmberAccentLight)
        assertEquals(Color(0xFF15803D), VianStatusSuccessLight)
        assertEquals(Color(0xFFDC2626), VianStatusErrorLight)
    }

    @Test
    fun darkBlueAccentAndStatusTokens_matchDesignSpec() {
        assertEquals(Color(0xFF60A5FA), VianAccentPrimaryDark)
        assertEquals(Color(0xFF38BDF8), VianAccentSecondaryDark)
        assertEquals(Color(0xFF172B4D), VianAccentDimDark)
        assertEquals(Color(0xFF60A5FA), VianStatusInfoDark)
        assertEquals(Color(0xFFF59E0B), VianAmberAccentDark)
        assertEquals(Color(0xFF34D399), VianStatusSuccessDark)
        assertEquals(Color(0xFFF87171), VianStatusErrorDark)
    }

    @Test
    fun textAndOnAccentContrast_meetAutomotiveReadability() {
        // Mira Azure-White（默认蓝白日间）
        assertTrue(contrastRatio(VianTextPrimaryLight, VianBgPrimaryLight) >= 12.0)
        assertTrue(contrastRatio(VianTextPrimaryLight, VianBgSecondaryLight) >= 12.0)
        assertTrue(contrastRatio(VianTextSecondaryLight, VianBgSecondaryLight) >= 6.0)
        assertTrue(contrastRatio(VianTextSecondaryLight, VianBgPrimaryLight) >= 6.0)
        assertTrue(contrastRatio(VianOnAccentLight, VianAccentPrimaryLight) >= 4.5)
        assertTrue(contrastRatio(VianOnContainerLight, VianAccentDimLight) >= 7.0)

        // Mira Midnight Sapphire（深蓝夜航）
        assertTrue(contrastRatio(VianTextPrimaryDark, VianBgPrimaryDark) >= 12.0)
        assertTrue(contrastRatio(VianTextPrimaryDark, VianBgSecondaryDark) >= 12.0)
        assertTrue(contrastRatio(VianTextSecondaryDark, VianBgSecondaryDark) >= 6.0)
        assertTrue(contrastRatio(VianOnAccentDark, VianAccentPrimaryDark) >= 7.0)
        assertTrue(contrastRatio(VianAccentPrimaryDark, VianBgSecondaryDark) >= 6.0)
    }

    @Test
    fun touchTarget_meetsDrivingSafetyMinimum() {
        assertTrue(VianSizing.touchTarget.value >= 72f)
        assertTrue(VianSizing.driveTarget.value >= 88f)
    }

    @Test
    fun panelAndDock_fitAutomotiveLayout() {
        assertEquals(20f, VianSizing.cardCorner.value, 0.001f)
        assertEquals(14f, VianSizing.controlCorner.value, 0.001f)
        assertEquals(96f, VianSizing.dockWidth.value, 0.001f)
        assertEquals(96f, VianSizing.cockpitRailWidth.value, 0.001f)
        assertEquals(340f, VianSizing.masterPaneWidth.value, 0.001f)
        assertEquals(380f, VianSizing.chatCompanionWidth.value, 0.001f)
        assertTrue(VianSizing.railItemHeight >= VianSizing.driveTarget)
        assertTrue(VianSizing.railCompactWidth >= VianSizing.railIndicatorWidth)
        assertTrue(VianSizing.railIndicatorHeight >= VianSizing.iconSize)
    }

    @Test
    fun spacing_followsEightPointGrid() {
        listOf(VianSpacing.sm, VianSpacing.md, VianSpacing.lg, VianSpacing.xl).forEach { spacing ->
            assertEquals(0f, spacing.value % 8f, 0.001f)
        }
        assertEquals(4f, VianSpacing.xs.value, 0.001f)
    }

    @Test
    fun typography_matchesCockpitTypeScale() {
        assertEquals(52f, VianDataText.heroMetric.fontSize.value, 0.001f)
        assertEquals(40f, VianDataText.metric.fontSize.value, 0.001f)
        assertEquals(13f, VianDataText.instrumentLabel.fontSize.value, 0.001f)
        assertEquals("tnum", VianDataText.heroMetric.fontFeatureSettings)
        assertEquals("tnum", VianDataText.metric.fontFeatureSettings)
        assertEquals(22f, VianDataText.terminal.fontSize.value, 0.001f)
        assertEquals(19f, VianTypography.bodyMedium.fontSize.value, 0.001f)
        assertEquals(15f, VianTypography.bodySmall.fontSize.value, 0.001f)
    }

    @Test
    fun legendStyle_matchesCockpitTrackedCaption() {
        assertEquals(15f, vianLegendStyle.fontSize.value, 0.001f)
        assertTrue(vianLegendStyle.letterSpacing.type == TextUnitType.Em)
        assertTrue(vianLegendStyle.letterSpacing.value >= 0.04f)
    }

    private fun contrastRatio(foreground: Color, background: Color): Double {
        val l1 = relativeLuminance(foreground)
        val l2 = relativeLuminance(background)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }

    private fun relativeLuminance(color: Color): Double {
        fun linear(channel: Float): Double =
            if (channel <= 0.03928f) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)
    }
}
