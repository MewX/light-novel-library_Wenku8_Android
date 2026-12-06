package org.mewx.wenku8.ui.reader

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig
import org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.theme.Wenku8ColorSchemes
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderAppearanceHelperTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun resolveReaderChromeColorScheme_preventsFlashbangAcrossAllGlobalAndCanvasCombinations() {
        // 1. Light global + Light canvas -> keeps global light scheme
        assertEquals(
            Wenku8ColorSchemes.ClassicBlueColorScheme,
            resolveReaderChromeColorScheme(
                globalColorScheme = Wenku8ColorSchemes.ClassicBlueColorScheme,
                isGlobalThemeDark = false,
                isEinkMode = false,
                isCanvasDark = false,
                usePureAmoledChrome = false,
            ),
        )

        // 2. Dark global + Light canvas (Issue #254: Dark app + Parchment paper) -> keeps dark global HUD
        assertEquals(
            Wenku8ColorSchemes.CarbonNightColorScheme,
            resolveReaderChromeColorScheme(
                globalColorScheme = Wenku8ColorSchemes.CarbonNightColorScheme,
                isGlobalThemeDark = true,
                isEinkMode = false,
                isCanvasDark = false,
                usePureAmoledChrome = false,
            ),
        )

        // 3. Light global + Dark canvas (Carbon Night / dark custom bg) -> locally switches HUD to Carbon Night
        assertEquals(
            Wenku8ColorSchemes.CarbonNightColorScheme,
            resolveReaderChromeColorScheme(
                globalColorScheme = Wenku8ColorSchemes.ClassicBlueColorScheme,
                isGlobalThemeDark = false,
                isEinkMode = false,
                isCanvasDark = true,
                usePureAmoledChrome = false,
            ),
        )

        // 4. Light global + Pure AMOLED canvas -> locally switches HUD to Pure AMOLED
        assertEquals(
            Wenku8ColorSchemes.PureAmoledColorScheme,
            resolveReaderChromeColorScheme(
                globalColorScheme = Wenku8ColorSchemes.ClassicBlueColorScheme,
                isGlobalThemeDark = false,
                isEinkMode = false,
                isCanvasDark = true,
                usePureAmoledChrome = true,
            ),
        )

        // 5. E-Ink active -> always monochrome E-Ink chrome
        assertEquals(
            Wenku8ColorSchemes.EinkMonochromeColorScheme,
            resolveReaderChromeColorScheme(
                globalColorScheme = Wenku8ColorSchemes.CarbonNightColorScheme,
                isGlobalThemeDark = true,
                isEinkMode = true,
                isCanvasDark = true,
                usePureAmoledChrome = true,
            ),
        )
    }

    @Test
    fun analyzeCustomBackgroundIsDark_distinguishesDarkAndLightWallpapersAccurately() {
        val blackFile = writeSolidPng("black_bg.png", AndroidColor.BLACK)
        val darkNavyFile = writeSolidPng("navy_bg.png", AndroidColor.rgb(18, 24, 38))
        val parchmentFile = writeSolidPng("parchment_bg.png", AndroidColor.rgb(226, 199, 164))
        val whiteFile = writeSolidPng("white_bg.png", AndroidColor.WHITE)

        assertTrue("Pure black image must auto-detect as dark (#122)", analyzeCustomBackgroundIsDark(blackFile))
        assertTrue("Dark navy image must auto-detect as dark", analyzeCustomBackgroundIsDark(darkNavyFile))
        assertFalse("Warm parchment image must auto-detect as light", analyzeCustomBackgroundIsDark(parchmentFile))
        assertFalse("Pure white image must auto-detect as light", analyzeCustomBackgroundIsDark(whiteFile))
    }

    @Test
    fun contrastHexAndHslHelpers_computeExpectedValuesAndRoundTripCleanly() {
        val bwContrast = computeWcagContrastRatio(Color.White, Color.Black)
        assertEquals(21.0f, bwContrast, 0.05f)
        val lowContrast = computeWcagContrastRatio(Color(0xFFEEEEEE), Color.White)
        assertTrue("Near-white on white must trigger low-contrast threshold", lowContrast < LOW_CONTRAST_WARNING_THRESHOLD)

        assertEquals("#FFFFFF", formatHexRgb(0xFFFFFFFFL))
        assertEquals("#1A2B3C", formatHexRgb(0xFF1A2B3CL))
        assertEquals(0xFFFFFFFFL, parseHexRgbOrNull("#fff"))
        assertEquals(0xFF1A2B3CL, parseHexRgbOrNull("1a2b3c"))
        assertNull(parseHexRgbOrNull("not-a-hex"))

        val sampleColors = listOf(0xFFFFFFFFL, 0xFF000000L, 0xFFE8DEC8L, 0xFF3B2E1EL, 0xFF4284F5L)
        for (expected in sampleColors) {
            val (h, s, l) = colorArgbToHsl(expected)
            val roundTripped = hslToColorArgb(h, s, l)
            val dr = kotlin.math.abs(((expected ushr 16) and 0xFF) - ((roundTripped ushr 16) and 0xFF))
            val dg = kotlin.math.abs(((expected ushr 8) and 0xFF) - ((roundTripped ushr 8) and 0xFF))
            val db = kotlin.math.abs((expected and 0xFF) - (roundTripped and 0xFF))
            assertTrue("Expected near-lossless HSL round-trip for ${formatHexRgb(expected)}", dr <= 2 && dg <= 2 && db <= 2)
        }
    }

    @Test
    fun resolveReaderVisualPalette_supportsDarkCustomBgWithWhiteTextAndIsolatesDayNightInkOverrides() {
        val blackBg = writeSolidPng("issue122_black.png", AndroidColor.BLACK)

        // Issue #122: Black custom background image + pure white night ink + NONE scrim
        val darkCustomConfig = ReaderAppearanceConfig(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            customBackgroundPath = blackBg.absolutePath,
            customBackgroundEnabled = true,
            customBackgroundIsDark = true,
            customBackgroundScrimLevel = ReaderBackgroundScrimLevel.NONE,
            dayTextColorArgb = 0L,
            nightTextColorArgb = 0xFFFFFFFFL,
        )
        val darkPalette = resolveReaderVisualPalette(
            appearance = darkCustomConfig,
            isEinkMode = false,
            customFontPath = "",
        )
        assertTrue(darkPalette.isDarkPalette)
        assertNotNull(darkPalette.customBackgroundFile)
        assertEquals(Color.White, darkPalette.primaryInkColor)
        assertEquals(deriveSecondaryInkColor(Color.White), darkPalette.secondaryInkColor)
        assertEquals(0f, darkPalette.customBackgroundScrimAlpha, 0.001f)
        assertFalse(darkPalette.useSimulatedParchmentTexture)
        assertTrue(darkPalette.customBackgroundCacheKey.contains(blackBg.absolutePath))

        // Switching to built-in Parchment day paper MUST NOT leak nightTextColorArgb (#FFFFFF) onto light paper!
        val dayParchmentPalette = resolveReaderVisualPalette(
            appearance = darkCustomConfig.copy(
                paperPreset = ReaderPaperPreset.PARCHMENT,
                customBackgroundEnabled = false,
            ),
            isEinkMode = false,
            customFontPath = "",
        )
        assertFalse(dayParchmentPalette.isDarkPalette)
        assertNull(dayParchmentPalette.customBackgroundFile)
        assertTrue(dayParchmentPalette.useSimulatedParchmentTexture)
        assertEquals(Color(ReaderPaperPreset.PARCHMENT.primaryTextArgb), dayParchmentPalette.primaryInkColor)

        // Replacing the file contents updates the cache key so Coil refreshes immediately
        val initialCacheKey = darkPalette.customBackgroundCacheKey
        blackBg.setLastModified(blackBg.lastModified() + 5_000L)
        val refreshedPalette = resolveReaderVisualPalette(
            appearance = darkCustomConfig,
            isEinkMode = false,
            customFontPath = "",
        )
        assertNotEquals(initialCacheKey, refreshedPalette.customBackgroundCacheKey)
    }

    private fun writeSolidPng(name: String, argbColor: Int): File {
        val file = File(temporaryFolder.root, name)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(argbColor)
        }
        try {
            file.outputStream().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bmp.recycle()
        }
        return file
    }
}
