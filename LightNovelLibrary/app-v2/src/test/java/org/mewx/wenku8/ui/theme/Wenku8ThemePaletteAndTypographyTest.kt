package org.mewx.wenku8.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class Wenku8ThemePaletteAndTypographyTest {

    private fun calculateContrastRatio(foreground: Color, background: Color): Float {
        val foregroundLuminance = foreground.luminance()
        val backgroundLuminance = background.luminance()
        val lighter = max(foregroundLuminance, backgroundLuminance)
        val darker = min(foregroundLuminance, backgroundLuminance)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun classicBlueColorSchemeMatchesLegacyV1PaletteUsesCalmNonRedTertiaryAndPreservesOtherSchemes() {
        val classicBlue = Wenku8ColorSchemes.ClassicBlueColorScheme
        assertEquals(Color(0xFF4284F5), classicBlue.primary)
        assertEquals(Color(0xFF3870D0), classicBlue.secondary)
        assertEquals(Color(0xFFF5F5F5), classicBlue.background)
        assertEquals(Color(0xFFFFFFFF), classicBlue.surface)

        // Tertiary & tertiaryContainer (used for illustration chapters and bookshelf badges)
        // must be calm cool blue/cyan rather than warning-red, with WCAG AA contrast.
        assertTrue(classicBlue.tertiary.blue > classicBlue.tertiary.red)
        assertTrue(classicBlue.tertiaryContainer.blue > classicBlue.tertiaryContainer.red)
        assertTrue(
            calculateContrastRatio(
                classicBlue.onTertiaryContainer,
                classicBlue.tertiaryContainer,
            ) >= 4.5f,
        )

        // Ensure existing schemes remain untouched.
        assertEquals(Color(0xFF7A4F2B), Wenku8ColorSchemes.ArchivalDayColorScheme.primary)
        assertEquals(Color(0xFFF6F5EF), Wenku8ColorSchemes.ArchivalDayColorScheme.background)
        assertEquals(Color(0xFF111312), Wenku8ColorSchemes.CarbonNightColorScheme.background)
        assertEquals(Color(0xFF000000), Wenku8ColorSchemes.PureAmoledColorScheme.background)
        assertEquals(Color(0xFFFFFFFF), Wenku8ColorSchemes.EinkMonochromeColorScheme.background)

        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, Wenku8ThemeMode.entries.first())
    }

    @Test
    fun uiTypographyUsesUnifiedSansSerifAndReaderSupportsBuiltinSerifToken() {
        val t = Wenku8TypographyAndShapes.EditorialTypography
        val allUiStyles = listOf(
            t.displayLarge,
            t.displayMedium,
            t.displaySmall,
            t.headlineLarge,
            t.headlineMedium,
            t.headlineSmall,
            t.titleLarge,
            t.titleMedium,
            t.titleSmall,
            t.bodyLarge,
            t.bodyMedium,
            t.bodySmall,
            t.labelLarge,
            t.labelMedium,
            t.labelSmall,
        )
        allUiStyles.forEach { style ->
            assertEquals(androidx.compose.ui.text.font.FontFamily.SansSerif, style.fontFamily)
        }

        val defaultPrefs = org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences()
        assertEquals(false, defaultPrefs.isBuiltinSerifFont)
        assertEquals(false, defaultPrefs.hasCustomFontFile)

        val serifPrefs = defaultPrefs.copy(
            readerCustomFontPath = org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.BUILTIN_SERIF_FONT_TOKEN,
        )
        assertEquals(true, serifPrefs.isBuiltinSerifFont)
        assertEquals(false, serifPrefs.hasCustomFontFile)

        val customFilePrefs = defaultPrefs.copy(readerCustomFontPath = "/data/user/0/custom/reader_font")
        assertEquals(false, customFilePrefs.isBuiltinSerifFont)
        assertEquals(true, customFilePrefs.hasCustomFontFile)
    }

    @Test
    fun darkThemesDistinctPrimaryAndSecondaryContainers_andAllSchemesMeetReadingHighlightContrast() {
        val darkSchemes = listOf(
            "CarbonNight" to Wenku8ColorSchemes.CarbonNightColorScheme,
            "PureAmoled" to Wenku8ColorSchemes.PureAmoledColorScheme,
        )
        for ((name, scheme) in darkSchemes) {
            val dr = scheme.primaryContainer.red - scheme.secondaryContainer.red
            val dg = scheme.primaryContainer.green - scheme.secondaryContainer.green
            val db = scheme.primaryContainer.blue - scheme.secondaryContainer.blue
            val rgbDistance = kotlin.math.sqrt(dr * dr + dg * dg + db * db)
            assertTrue(
                "$name primaryContainer and secondaryContainer must be clearly distinguishable, got distance=$rgbDistance",
                rgbDistance >= 0.10f,
            )
            assertTrue(
                "$name onSecondaryContainer contrast must meet WCAG AA (>= 4.5)",
                calculateContrastRatio(scheme.onSecondaryContainer, scheme.secondaryContainer) >= 4.5f,
            )
            assertTrue(
                "$name primary/onPrimary focal pill contrast must meet WCAG AAA (>= 7.0)",
                calculateContrastRatio(scheme.onPrimary, scheme.primary) >= 7.0f,
            )
        }

        val allSchemes = listOf(
            "ClassicBlue" to Wenku8ColorSchemes.ClassicBlueColorScheme,
            "ArchivalDay" to Wenku8ColorSchemes.ArchivalDayColorScheme,
            "CarbonNight" to Wenku8ColorSchemes.CarbonNightColorScheme,
            "PureAmoled" to Wenku8ColorSchemes.PureAmoledColorScheme,
            "Eink" to Wenku8ColorSchemes.EinkMonochromeColorScheme,
        )
        for ((name, scheme) in allSchemes) {
            assertTrue(
                "$name active chapter primaryContainer/onPrimaryContainer contrast must meet WCAG AA (>= 4.5)",
                calculateContrastRatio(scheme.onPrimaryContainer, scheme.primaryContainer) >= 4.5f,
            )
            assertTrue(
                "$name cached badge surfaceContainerHighest/onSurfaceVariant contrast must meet WCAG AA (>= 4.5)",
                calculateContrastRatio(scheme.onSurfaceVariant, scheme.surfaceContainerHighest) >= 4.5f,
            )
            assertTrue(
                "$name focal badge primary/onPrimary UI contrast must be >= 3.0",
                calculateContrastRatio(scheme.onPrimary, scheme.primary) >= 3.0f,
            )
        }
    }
}
