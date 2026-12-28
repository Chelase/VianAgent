package com.vian.agent.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 双主题、车机尺寸与字体约束。 */
class DesignTokensTest {

    @Test
    fun lightBackgroundTokens_matchDesignSpec() {
        assertEquals(Color(0xFFF5F7FB), VianBgPrimaryLight)
        assertEquals(Color(0xFFFFFFFF), VianBgSecondaryLight)
        assertEquals(Color(0xFFE8EEF9), VianBgTertiaryLight)
        assertEquals(Color(0xFFF0F4FC), VianBgElevatedLight)
    }

    @Test
    fun darkBackgroundTokens_matchDesignSpec() {
        assertEquals(Color(0xFF060B16), VianBgPrimaryDark)
        assertEquals(Color(0xFF0C152B), VianBgSecondaryDark)
        assertEquals(Color(0xFF13203A), VianBgTertiaryDark)
        assertEquals(Color(0xFF162544), VianBgElevatedDark)
    }

    @Test
    fun lightAccentAndStatusTokens_matchDesignSpec() {
        assertEquals(Color(0xFF1638A8), VianAccentPrimaryLight)
        assertEquals(Color(0xFF0A1C44), VianAccentSecondaryLight)
        assertEquals(Color(0xFF166534), VianStatusSuccessLight)
        assertEquals(Color(0xFF92400E), VianStatusWarningLight)
        assertEquals(Color(0xFFB91C1C), VianStatusErrorLight)
        assertEquals(Color(0xFF1E40AF), VianStatusInfoLight)
    }

    @Test
    fun darkAccentAndStatusTokens_matchDesignSpec() {
        assertEquals(Color(0xFF8AB4FF), VianAccentPrimaryDark)
        assertEquals(Color(0xFFD6E4FF), VianAccentSecondaryDark)
        assertEquals(Color(0xFF4ADE80), VianStatusSuccessDark)
        assertEquals(Color(0xFFFFB84D), VianStatusWarningDark)
        assertEquals(Color(0xFFFF8A80), VianStatusErrorDark)
        assertEquals(Color(0xFF8AB4FF), VianStatusInfoDark)
    }

    @Test
    fun lightTextTokens_matchDesignSpec() {
        assertEquals(Color(0xFF0C152B), VianTextPrimaryLight)
        assertEquals(Color(0xFF3E4F6B), VianTextSecondaryLight)
        assertEquals(Color(0xFF8A9AB5), VianTextTertiaryLight)
    }

    @Test
    fun darkTextTokens_matchDesignSpec() {
        assertEquals(Color(0xFFF1F5FD), VianTextPrimaryDark)
        assertEquals(Color(0xFFA9BCD8), VianTextSecondaryDark)
        assertEquals(Color(0xFF64748F), VianTextTertiaryDark)
    }

    @Test
    fun onAccentTexts_matchDesignSpec() {
        assertEquals(Color(0xFFFFFFFF), VianOnAccentLight)
        assertEquals(Color(0xFF06102A), VianOnAccentDark)
    }

    @Test
    fun touchTarget_meetsDrivingSafetyMinimum() {
        assertTrue(VianSizing.touchTarget.value >= 72f)
    }

    @Test
    fun panelAndRail_fitCompactLayout() {
        assertEquals(24f, VianSizing.cardCorner.value, 0.001f)
        assertEquals(16f, VianSizing.controlCorner.value, 0.001f)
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
    fun typography_matchesTypeScale() {
        assertEquals(40f, VianTypography.displayLarge.fontSize.value, 0.001f)
        assertEquals(28f, VianTypography.headlineMedium.fontSize.value, 0.001f)
        assertEquals(20f, VianTypography.titleMedium.fontSize.value, 0.001f)
        assertEquals(20f, VianTypography.bodyMedium.fontSize.value, 0.001f)
        assertEquals(16f, VianTypography.labelSmall.fontSize.value, 0.001f)
        assertEquals(18f, VianDataText.standard.fontSize.value, 0.001f)
        assertEquals(30f, VianDataText.large.fontSize.value, 0.001f)
    }

    @Test
    fun legendStyle_matchesSignatureTypeScale() {
        assertEquals(17f, vianLegendStyle.fontSize.value, 0.001f)
        assertTrue(vianLegendStyle.letterSpacing.type == androidx.compose.ui.unit.TextUnitType.Em)
        assertEquals(0.01f, vianLegendStyle.letterSpacing.value, 0.001f)
    }
}
