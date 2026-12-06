package org.mewx.wenku8.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.util.DisplayMetrics
import androidx.compose.ui.unit.Density
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Width threshold below which Material 3 Compact layouts (`280.dp` minimum AlertDialog width,
 * `64.dp` navigation bars, search pills, and tab rows) overflow or starve list viewports — e.g.
 * Wear OS / Android smartwatches (`189×248dp`, `227×227dp`, `160×193dp`), ultra-narrow outer cover
 * displays, and sub-300dp freeform windows.
 *
 * Phones (including narrow `320dp` phones from Issue #200), foldables, tablets, E-Ink readers, and
 * standard split-screen panes all have `screenWidthDp >= 300` and are never scaled.
 */
internal const val ULTRA_COMPACT_MIN_WIDTH_DP: Int = 300

/**
 * Target logical width (in `dp`) for scaled ultra-compact windows. Slightly above
 * [ULTRA_COMPACT_MIN_WIDTH_DP] so:
 * 1. Material 3 `AlertDialog` (`280.dp` minWidth) fits cleanly with breathing margins.
 * 2. Re-evaluating [resolveUltraCompactDisplayScaling] on an already-scaled [Configuration] is
 *    strictly idempotent (`scaledScreenWidthDp >= 300`), preventing double-scaling between
 *    [org.mewx.wenku8.MainActivity.attachBaseContext] and [Wenku8ExpressiveTheme].
 */
internal const val ULTRA_COMPACT_TARGET_WIDTH_DP: Float = 304f

/**
 * Crisp pixel density floor (`160 dpi`, 1 px = 1 dp) so ultra-low-resolution square watches never
 * sub-pixel blur text or `1.dp` E-Ink hairline borders.
 */
internal const val ULTRA_COMPACT_MIN_DENSITY: Float = 1.0f

private const val DENSITY_EPSILON: Float = 0.001f

/**
 * Resolved density and [Configuration] pair returned by [resolveUltraCompactDisplayScaling].
 */
data class UltraCompactDisplayScaling(
    val isScaled: Boolean,
    val density: Density,
    val configuration: Configuration,
)

/**
 * Computes an adaptive density & [Configuration] scaling strictly for ultra-compact viewports
 * (`screenWidthDp < 300`).
 *
 * - On normal phones, tablets, foldables, E-Ink readers, and split-screen panes
 *   (`screenWidthDp >= 300`), returns `isScaled = false` with the original [baseDensity] and
 *   [configuration] untouched.
 * - On physical ultra-compact displays (`smallestScreenWidthDp < 300`, such as rectangular or round
 *   smartwatches), scales against `min(screenWidthDp, screenHeightDp)` so portrait and landscape
 *   orientations preserve identical visual density.
 * - On narrow freeform panes hosted by a larger screen (`smallestScreenWidthDp >= 300` and
 *   `screenWidthDp < 300`), scales against `screenWidthDp` alone.
 * - Always preserves [Density.fontScale], `uiMode`, `orientation`, and locales.
 */
fun resolveUltraCompactDisplayScaling(
    configuration: Configuration,
    baseDensity: Density,
): UltraCompactDisplayScaling {
    val rawWidthDp = configuration.screenWidthDp
    val rawHeightDp = configuration.screenHeightDp
    val rawSmallestWidthDp = configuration.smallestScreenWidthDp

    if (rawWidthDp == Configuration.SCREEN_WIDTH_DP_UNDEFINED ||
        rawWidthDp <= 0 ||
        rawWidthDp >= ULTRA_COMPACT_MIN_WIDTH_DP ||
        baseDensity.density <= ULTRA_COMPACT_MIN_DENSITY + DENSITY_EPSILON
    ) {
        return UltraCompactDisplayScaling(
            isScaled = false,
            density = baseDensity,
            configuration = configuration,
        )
    }

    val isPhysicalUltraCompactDevice =
        rawSmallestWidthDp != Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED &&
            rawSmallestWidthDp in 1 until ULTRA_COMPACT_MIN_WIDTH_DP &&
            rawHeightDp != Configuration.SCREEN_HEIGHT_DP_UNDEFINED &&
            rawHeightDp > 0

    val referenceDp = if (isPhysicalUltraCompactDevice) {
        minOf(rawWidthDp, rawHeightDp).toFloat()
    } else {
        rawWidthDp.toFloat()
    }

    val rawTargetDensity = baseDensity.density * (referenceDp / ULTRA_COMPACT_TARGET_WIDTH_DP)
    val clampedDensity = rawTargetDensity.coerceIn(
        minimumValue = minOf(baseDensity.density, ULTRA_COMPACT_MIN_DENSITY),
        maximumValue = baseDensity.density,
    )

    if (abs(clampedDensity - baseDensity.density) < DENSITY_EPSILON) {
        return UltraCompactDisplayScaling(
            isScaled = false,
            density = baseDensity,
            configuration = configuration,
        )
    }

    // Align to integer densityDpi so Compose LocalDensity and Android Configuration.densityDpi agree.
    val targetDensityDpi = (clampedDensity * DisplayMetrics.DENSITY_DEFAULT)
        .roundToInt()
        .coerceAtLeast(DisplayMetrics.DENSITY_MEDIUM)
    val alignedDensity = (targetDensityDpi.toFloat() / DisplayMetrics.DENSITY_DEFAULT)
        .coerceAtMost(baseDensity.density)
    if (abs(alignedDensity - baseDensity.density) < DENSITY_EPSILON) {
        return UltraCompactDisplayScaling(
            isScaled = false,
            density = baseDensity,
            configuration = configuration,
        )
    }

    val expansionRatio = baseDensity.density / alignedDensity
    val scaledConfiguration = Configuration(configuration).apply {
        densityDpi = targetDensityDpi
        screenWidthDp = (rawWidthDp * expansionRatio).roundToInt().coerceAtLeast(1)
        if (rawHeightDp != Configuration.SCREEN_HEIGHT_DP_UNDEFINED && rawHeightDp > 0) {
            screenHeightDp = (rawHeightDp * expansionRatio).roundToInt().coerceAtLeast(1)
        }
        if (rawSmallestWidthDp != Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED &&
            rawSmallestWidthDp > 0
        ) {
            smallestScreenWidthDp = (rawSmallestWidthDp * expansionRatio).roundToInt().coerceAtLeast(1)
        }
    }

    return UltraCompactDisplayScaling(
        isScaled = true,
        density = Density(density = alignedDensity, fontScale = baseDensity.fontScale),
        configuration = scaledConfiguration,
    )
}

/**
 * Wraps this [Context] in a configuration context with adaptive watch density when the display
 * width is below [ULTRA_COMPACT_MIN_WIDTH_DP], so platform dialogs (`AlertDialog`), bottom sheets,
 * and `AppCompat` views match Compose's scaled logical metrics without affecting system-wide DPI.
 *
 * Returns `this` unchanged on all normal phones, tablets, foldables, and E-Ink devices.
 */
fun Context.withUltraCompactDisplayContextIfNeeded(): Context {
    val res = resources ?: return this
    val baseConfig = res.configuration ?: return this
    val baseMetrics = res.displayMetrics ?: return this
    val rawDensityValue = baseMetrics.density
    if (rawDensityValue <= 0f) return this

    val baseDensity = Density(
        density = rawDensityValue,
        fontScale = baseConfig.fontScale.takeIf { it > 0f } ?: 1f,
    )
    val scaling = resolveUltraCompactDisplayScaling(
        configuration = baseConfig,
        baseDensity = baseDensity,
    )
    if (!scaling.isScaled) return this
    return createConfigurationContext(scaling.configuration)
}
