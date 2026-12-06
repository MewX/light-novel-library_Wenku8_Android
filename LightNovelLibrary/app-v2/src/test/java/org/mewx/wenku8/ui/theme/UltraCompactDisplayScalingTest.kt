package org.mewx.wenku8.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.util.DisplayMetrics
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UltraCompactDisplayScalingTest {

    private fun makeConfig(
        widthDp: Int,
        heightDp: Int,
        smallestWidthDp: Int = minOf(widthDp, heightDp),
        densityDpi: Int = 320,
        fontScale: Float = 1.0f,
        orientation: Int = if (heightDp >= widthDp) {
            Configuration.ORIENTATION_PORTRAIT
        } else {
            Configuration.ORIENTATION_LANDSCAPE
        },
        uiMode: Int = Configuration.UI_MODE_NIGHT_NO,
    ): Configuration = Configuration().apply {
        screenWidthDp = widthDp
        screenHeightDp = heightDp
        smallestScreenWidthDp = smallestWidthDp
        this.densityDpi = densityDpi
        this.fontScale = fontScale
        this.orientation = orientation
        this.uiMode = uiMode
    }

    @Test
    fun rectangularWatchPortraitAndLandscape_scaleToConsistentDensityAndTargetWidth() {
        // OPPO Watch 4 Pro: 378x496 @ 320dpi => 189x248dp (density 2.0)
        val portraitConfig = makeConfig(widthDp = 189, heightDp = 248, smallestWidthDp = 189, densityDpi = 320)
        val portraitResult = resolveUltraCompactDisplayScaling(portraitConfig, Density(density = 2.0f, fontScale = 1.0f))

        assertTrue(portraitResult.isScaled)
        assertEquals(199, portraitResult.configuration.densityDpi)
        assertEquals(199f / 160f, portraitResult.density.density, 0.001f)
        assertEquals(1.0f, portraitResult.density.fontScale, 0.001f)
        assertTrue(
            "Expected scaled portrait width >= 300dp, got ${portraitResult.configuration.screenWidthDp}",
            portraitResult.configuration.screenWidthDp >= ULTRA_COMPACT_MIN_WIDTH_DP,
        )
        assertEquals(304, portraitResult.configuration.screenWidthDp)
        assertEquals(399, portraitResult.configuration.screenHeightDp)
        assertEquals(304, portraitResult.configuration.smallestScreenWidthDp)

        // Rotated landscape on the same watch: 248x189dp, sw=189dp => identical densityDpi!
        val landscapeConfig = makeConfig(widthDp = 248, heightDp = 189, smallestWidthDp = 189, densityDpi = 320)
        val landscapeResult = resolveUltraCompactDisplayScaling(landscapeConfig, Density(density = 2.0f, fontScale = 1.0f))

        assertTrue(landscapeResult.isScaled)
        assertEquals(portraitResult.configuration.densityDpi, landscapeResult.configuration.densityDpi)
        assertEquals(portraitResult.density.density, landscapeResult.density.density, 0.001f)
        assertEquals(399, landscapeResult.configuration.screenWidthDp)
        assertEquals(304, landscapeResult.configuration.screenHeightDp)
    }

    @Test
    fun roundWatchAndLowResSquareWatch_respectTargetWidthAndMdpiFloor() {
        // Round Wear OS watch: 454x454 @ 320dpi => 227x227dp
        val roundConfig = makeConfig(widthDp = 227, heightDp = 227, smallestWidthDp = 227, densityDpi = 320)
        val roundResult = resolveUltraCompactDisplayScaling(roundConfig, Density(density = 2.0f, fontScale = 1.0f))

        assertTrue(roundResult.isScaled)
        assertEquals(239, roundResult.configuration.densityDpi)
        assertEquals(304, roundResult.configuration.screenWidthDp)
        assertEquals(304, roundResult.configuration.screenHeightDp)

        // Ultra-low-res square watch: 240x240 @ 240dpi => 160x160dp (clamped to 1.0f / 160dpi floor)
        val tinySquareConfig = makeConfig(widthDp = 160, heightDp = 160, smallestWidthDp = 160, densityDpi = 240)
        val tinyResult = resolveUltraCompactDisplayScaling(tinySquareConfig, Density(density = 1.5f, fontScale = 1.0f))

        assertTrue(tinyResult.isScaled)
        assertEquals(DisplayMetrics.DENSITY_MEDIUM, tinyResult.configuration.densityDpi)
        assertEquals(ULTRA_COMPACT_MIN_DENSITY, tinyResult.density.density, 0.001f)
        assertEquals(240, tinyResult.configuration.screenWidthDp)
        assertEquals(240, tinyResult.configuration.screenHeightDp)
    }

    @Test
    fun narrowFreeformPaneOnLargeDevice_scalesUsingPaneWidthOnly() {
        val freeformConfig = makeConfig(
            widthDp = 240,
            heightDp = 600,
            smallestWidthDp = 411,
            densityDpi = 420,
        )
        val result = resolveUltraCompactDisplayScaling(freeformConfig, Density(density = 2.625f, fontScale = 1.0f))

        assertTrue(result.isScaled)
        assertTrue(result.configuration.screenWidthDp >= ULTRA_COMPACT_MIN_WIDTH_DP)
        assertEquals(304, result.configuration.screenWidthDp)
    }

    @Test
    fun scalingIsStrictlyIdempotentAcrossAllWatchAndFreeformCases() {
        val cases = listOf(
            makeConfig(189, 248, 189, 320) to Density(2.0f, 1.0f),
            makeConfig(248, 189, 189, 320) to Density(2.0f, 1.0f),
            makeConfig(227, 227, 227, 320) to Density(2.0f, 1.0f),
            makeConfig(160, 160, 160, 240) to Density(1.5f, 1.0f),
            makeConfig(240, 600, 411, 420) to Density(2.625f, 1.2f),
        )

        cases.forEach { (config, density) ->
            val firstPass = resolveUltraCompactDisplayScaling(config, density)
            assertTrue("Expected first pass to scale for ${config.screenWidthDp}x${config.screenHeightDp}dp", firstPass.isScaled)

            val secondPass = resolveUltraCompactDisplayScaling(firstPass.configuration, firstPass.density)
            assertFalse(
                "Expected second pass to be idempotent no-op for scaled ${firstPass.configuration.screenWidthDp}dp",
                secondPass.isScaled,
            )
            assertEquals(firstPass.density, secondPass.density)
        }
    }

    @Test
    fun normalPhonesSplitScreenTabletsAndMdpiDevices_areNeverScaled() {
        val unchangedCases = listOf(
            // Narrow Issue #200 phone (320dp)
            makeConfig(320, 568, 320, 320) to Density(2.0f, 1.0f),
            // Exact threshold boundary (300dp)
            makeConfig(300, 500, 300, 320) to Density(2.0f, 1.0f),
            // Compact phone (360dp)
            makeConfig(360, 640, 360, 320) to Density(2.0f, 1.0f),
            // Standard phone (412dp)
            makeConfig(412, 915, 412, 420) to Density(2.625f, 1.0f),
            // Phone in top 30% vertical split-screen (width >= 300dp, short height)
            makeConfig(412, 220, 412, 420) to Density(2.625f, 1.0f),
            // Tablet
            makeConfig(840, 1200, 840, 320) to Density(2.0f, 1.0f),
            // Already at 1.0f mdpi density floor
            makeConfig(180, 240, 180, 160) to Density(1.0f, 1.0f),
            // Undefined screenWidthDp
            Configuration().apply { screenWidthDp = Configuration.SCREEN_WIDTH_DP_UNDEFINED } to Density(2.0f, 1.0f),
        )

        unchangedCases.forEach { (config, density) ->
            val result = resolveUltraCompactDisplayScaling(config, density)
            assertFalse(
                "Expected no scaling for ${config.screenWidthDp}x${config.screenHeightDp}dp @ ${density.density}x",
                result.isScaled,
            )
            assertSame(config, result.configuration)
            assertEquals(density, result.density)
        }
    }

    @Test
    fun scalingPreservesFontScaleNightModeAndOrientation() {
        val nightWatchConfig = makeConfig(
            widthDp = 189,
            heightDp = 248,
            smallestWidthDp = 189,
            densityDpi = 320,
            fontScale = 1.3f,
            orientation = Configuration.ORIENTATION_PORTRAIT,
            uiMode = Configuration.UI_MODE_NIGHT_YES,
        )
        val result = resolveUltraCompactDisplayScaling(nightWatchConfig, Density(density = 2.0f, fontScale = 1.3f))

        assertTrue(result.isScaled)
        assertEquals(1.3f, result.density.fontScale, 0.001f)
        assertEquals(1.3f, result.configuration.fontScale, 0.001f)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, result.configuration.uiMode)
        assertEquals(Configuration.ORIENTATION_PORTRAIT, result.configuration.orientation)
    }

    @Test
    fun contextWrapper_returnsSelfOnNormalPhone_andWrapsWatchContext() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val phoneContext = baseContext.createConfigurationContext(
            makeConfig(widthDp = 412, heightDp = 892, smallestWidthDp = 412, densityDpi = 420),
        )
        assertSame(phoneContext, phoneContext.withUltraCompactDisplayContextIfNeeded())

        val watchContext = baseContext.createConfigurationContext(
            makeConfig(widthDp = 189, heightDp = 248, smallestWidthDp = 189, densityDpi = 320),
        )
        val adaptedWatchContext = watchContext.withUltraCompactDisplayContextIfNeeded()
        assertNotSame(watchContext, adaptedWatchContext)
        assertEquals(199, adaptedWatchContext.resources.configuration.densityDpi)
        assertTrue(adaptedWatchContext.resources.configuration.screenWidthDp >= ULTRA_COMPACT_MIN_WIDTH_DP)
    }
}
