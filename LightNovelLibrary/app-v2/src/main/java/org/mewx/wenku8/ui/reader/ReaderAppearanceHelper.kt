package org.mewx.wenku8.ui.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import coil3.request.ImageRequest
import coil3.request.crossfade
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig
import org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.theme.Wenku8ColorSchemes
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Perceptual sRGB luminance threshold below which a custom background image defaults to dark mode. */
internal const val CUSTOM_BACKGROUND_DARK_LUMA_THRESHOLD = 0.42f

/** WCAG 2.1 contrast ratio threshold below which a non-blocking low-contrast hint is displayed. */
internal const val LOW_CONTRAST_WARNING_THRESHOLD = 3.0f

/** Default neutral backdrop & scrim colors for custom background images (`#122`). */
internal val CUSTOM_LIGHT_BACKGROUND_BASE_COLOR = Color(0xFFF6F3EC)
internal val CUSTOM_DARK_BACKGROUND_BASE_COLOR = Color(0xFF0E1010)
internal val CUSTOM_LIGHT_DEFAULT_PRIMARY_INK = Color(0xFF1F1C18)
internal val CUSTOM_LIGHT_DEFAULT_SECONDARY_INK = Color(0xFF564F45)
internal val CUSTOM_DARK_DEFAULT_PRIMARY_INK = Color(0xFFECECE9)
internal val CUSTOM_DARK_DEFAULT_SECONDARY_INK = Color(0xFFA0A4A0)

/** Curated, high-legibility ink color swatch for [ReaderAppearanceStudioCard] (`#122`). */
data class ReaderInkSwatch(
    val id: String,
    @param:StringRes val labelResId: Int,
    val argb: Long,
)

internal val LIGHT_CANVAS_INK_SWATCHES: List<ReaderInkSwatch> = listOf(
    ReaderInkSwatch("ink_black", R.string.reader_ink_swatch_ink_black, 0xFF1A1B1EL),
    ReaderInkSwatch("pure_black", R.string.reader_ink_swatch_pure_black, 0xFF000000L),
    ReaderInkSwatch("sepia_brown", R.string.reader_ink_swatch_sepia_brown, 0xFF3B2E1EL),
    ReaderInkSwatch("deep_slate", R.string.reader_ink_swatch_deep_slate, 0xFF24343DL),
    ReaderInkSwatch("forest_green", R.string.reader_ink_swatch_forest_green, 0xFF1B2B1EL),
)

internal val DARK_CANVAS_INK_SWATCHES: List<ReaderInkSwatch> = listOf(
    ReaderInkSwatch("pure_white", R.string.reader_ink_swatch_pure_white, 0xFFFFFFFFL),
    ReaderInkSwatch("soft_white", R.string.reader_ink_swatch_soft_white, 0xFFD9DCD8L),
    ReaderInkSwatch("warm_cream", R.string.reader_ink_swatch_warm_cream, 0xFFE8DEC8L),
    ReaderInkSwatch("mist_teal", R.string.reader_ink_swatch_mist_teal, 0xFFC6D8D3L),
    ReaderInkSwatch("muted_grey", R.string.reader_ink_swatch_muted_grey, 0xFF9EA39EL),
)

/**
 * Resolves the reader-scoped Material 3 [ColorScheme] used for reader chrome (HUD bars, floating
 * toolbar, studio overlays, bottom sheets, and snackbars) without ever mutating global app theme
 * (`#254`).
 *
 * Policy ("dark if either global theme or reading canvas is dark"):
 * - E-Ink mode always uses [Wenku8ColorSchemes.EinkMonochromeColorScheme].
 * - Dark global theme + light paper (e.g. Carbon Night global + Parchment paper) keeps the user's
 *   dark HUD/sheets so dark-theme users never suffer bright flashbang chrome.
 * - Light global theme + dark paper (e.g. Classic Blue global + Carbon Night / Pure AMOLED / dark
 *   custom wallpaper) switches ONLY the reader chrome to dark locally so night reading never
 *   flashes blinding white sheets, while leaving the outer app theme untouched on exit.
 */
internal fun resolveReaderChromeColorScheme(
    globalColorScheme: ColorScheme,
    isGlobalThemeDark: Boolean,
    isEinkMode: Boolean,
    isCanvasDark: Boolean,
    usePureAmoledChrome: Boolean,
): ColorScheme = when {
    isEinkMode -> Wenku8ColorSchemes.EinkMonochromeColorScheme
    isGlobalThemeDark -> {
        if (usePureAmoledChrome && isCanvasDark) {
            Wenku8ColorSchemes.PureAmoledColorScheme
        } else {
            globalColorScheme
        }
    }
    isCanvasDark -> {
        if (usePureAmoledChrome) {
            Wenku8ColorSchemes.PureAmoledColorScheme
        } else {
            Wenku8ColorSchemes.CarbonNightColorScheme
        }
    }
    else -> globalColorScheme
}

/**
 * Computes average perceptual brightness of [file] on a downsampled (`~64px`) decode so newly
 * imported dark/black custom wallpapers (`#122`) automatically activate dark-canvas light text.
 */
internal fun analyzeCustomBackgroundIsDark(file: File): Boolean {
    if (!file.isFile || file.length() <= 0L) return false
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@runCatching false

        var sampleSize = 1
        val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxDim / (sampleSize * 2) >= 64) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@runCatching false
        try {
            analyzeBitmapIsDark(bitmap)
        } finally {
            bitmap.recycle()
        }
    }.getOrDefault(false)
}

internal fun analyzeBitmapIsDark(bitmap: Bitmap): Boolean {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return false

    val stepX = max(1, width / 16)
    val stepY = max(1, height / 16)
    var lumaSum = 0.0
    var sampleCount = 0

    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = bitmap.getPixel(x, y)
            val alpha = (pixel ushr 24) and 0xFF
            if (alpha >= 16) {
                val r = ((pixel ushr 16) and 0xFF) / 255.0
                val g = ((pixel ushr 8) and 0xFF) / 255.0
                val b = (pixel and 0xFF) / 255.0
                lumaSum += 0.2126 * r + 0.7152 * g + 0.0722 * b
                sampleCount++
            }
            x += stepX
        }
        y += stepY
    }
    if (sampleCount == 0) return false
    return (lumaSum / sampleCount) < CUSTOM_BACKGROUND_DARK_LUMA_THRESHOLD
}

/** Computes WCAG 2.1 contrast ratio (`1.0 .. 21.0`) between [foreground] and [background]. */
internal fun computeWcagContrastRatio(foreground: Color, background: Color): Float {
    val l1 = relativeLuminance(foreground)
    val l2 = relativeLuminance(background)
    val lighter = max(l1, l2)
    val darker = min(l1, l2)
    return ((lighter + 0.05) / (darker + 0.05)).toFloat()
}

private fun relativeLuminance(color: Color): Double {
    fun linearize(channel: Float): Double {
        val c = channel.toDouble().coerceIn(0.0, 1.0)
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linearize(color.red) +
        0.7152 * linearize(color.green) +
        0.0722 * linearize(color.blue)
}

/** Derives a legible secondary ink (running header/footer captions) from a custom [primaryInk]. */
internal fun deriveSecondaryInkColor(primaryInk: Color): Color = primaryInk.copy(alpha = 0.70f)

internal fun formatHexRgb(argb: Long): String {
    val rgb = (argb and 0x00FFFFFFL).toInt()
    return String.format(Locale.US, "#%06X", rgb)
}

/**
 * Parses a `#RRGGBB`, `RRGGBB`, `#RGB`, or `RGB` hex color string into an opaque `0xFFRRGGBB` ARGB
 * [Long], or returns `null` if invalid.
 */
internal fun parseHexRgbOrNull(raw: String): Long? {
    val cleaned = raw.trim().removePrefix("#")
    val expanded = when (cleaned.length) {
        3 -> buildString(6) {
            for (ch in cleaned) {
                append(ch)
                append(ch)
            }
        }
        6 -> cleaned
        else -> return null
    }
    val rgb = expanded.toLongOrNull(16) ?: return null
    return (rgb and 0x00FFFFFFL) or 0xFF000000L
}

/** Converts HSL (`hue` in `0..360`, `saturation` & `lightness` in `0..1`) to opaque ARGB [Long]. */
internal fun hslToColorArgb(
    hueDegrees: Float,
    saturation: Float,
    lightness: Float,
): Long {
    val h = ((hueDegrees % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val l = lightness.coerceIn(0f, 1f)

    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f

    val (r1, g1, b1) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }

    val r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
    return 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
}

/** Converts an opaque ARGB [Long] to `Triple(hueDegrees, saturation, lightness)`. */
internal fun colorArgbToHsl(argb: Long): Triple<Float, Float, Float> {
    val r = (((argb ushr 16) and 0xFFL).toFloat()) / 255f
    val g = (((argb ushr 8) and 0xFFL).toFloat()) / 255f
    val b = ((argb and 0xFFL).toFloat()) / 255f

    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) / 2f

    if (delta < 1e-5f) {
        return Triple(0f, 0f, l)
    }

    val s = delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)
    val rawHue = when (maxC) {
        r -> ((g - b) / delta) % 6f
        g -> ((b - r) / delta) + 2f
        else -> ((r - g) / delta) + 4f
    }
    val hue = ((rawHue * 60f) + 360f) % 360f
    return Triple(hue, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

@Composable
internal fun resolveReaderPaperPresetLabel(preset: ReaderPaperPreset): String = stringResource(
    when (preset) {
        ReaderPaperPreset.PARCHMENT -> R.string.reader_paper_preset_parchment
        ReaderPaperPreset.PURE_WHITE -> R.string.reader_paper_preset_pure_white
        ReaderPaperPreset.EYE_CARE_GREEN -> R.string.reader_paper_preset_eye_care_green
        ReaderPaperPreset.CARBON_NIGHT -> R.string.reader_paper_preset_carbon_night
        ReaderPaperPreset.PURE_AMOLED -> R.string.reader_paper_preset_pure_amoled
    },
)

@Composable
internal fun resolveReaderScrimLabel(level: ReaderBackgroundScrimLevel): String = stringResource(
    when (level) {
        ReaderBackgroundScrimLevel.NONE -> R.string.reader_appearance_scrim_none
        ReaderBackgroundScrimLevel.SOFT -> R.string.reader_appearance_scrim_soft
        ReaderBackgroundScrimLevel.HIGH_CONTRAST -> R.string.reader_appearance_scrim_high_contrast
    },
)

@Composable
internal fun resolveReaderInkColorLabel(
    argb: Long,
    isDarkCanvas: Boolean,
): String {
    if (argb == 0L) return stringResource(R.string.reader_appearance_ink_follow_preset)
    val swatches = if (isDarkCanvas) DARK_CANVAS_INK_SWATCHES else LIGHT_CANVAS_INK_SWATCHES
    val match = swatches.firstOrNull { it.argb == argb }
        ?: (LIGHT_CANVAS_INK_SWATCHES + DARK_CANVAS_INK_SWATCHES).firstOrNull { it.argb == argb }
    return if (match != null) {
        stringResource(match.labelResId)
    } else {
        formatHexRgb(argb)
    }
}

/**
 * Concise 1-line summary of the active reader paper, custom background image, and text color
 * customization for progressive-disclosure entry rows in both Reader and Profile Settings.
 */
@Composable
internal fun resolveReaderAppearanceSummaryText(
    config: ReaderAppearanceConfig,
    isEinkMode: Boolean,
): String {
    if (isEinkMode) {
        return stringResource(R.string.reader_appearance_summary_eink_active)
    }
    val surfacePart = if (config.isUsingCustomBackground) {
        stringResource(
            if (config.customBackgroundIsDark) {
                R.string.reader_appearance_summary_custom_bg_dark
            } else {
                R.string.reader_appearance_summary_custom_bg_light
            },
        )
    } else {
        resolveReaderPaperPresetLabel(config.paperPreset)
    }
    val inkPart = if (config.hasActiveTextColorOverride) {
        stringResource(
            R.string.reader_appearance_summary_custom_ink_format,
            resolveReaderInkColorLabel(config.activeTextColorOverrideArgb, config.isDarkCanvas),
        )
    } else {
        stringResource(R.string.reader_appearance_summary_default_ink)
    }
    return "$surfacePart · $inkPart"
}

/**
 * Builds a cache-busted Coil [ImageRequest] keyed by file path + timestamp/size so replacing
 * `filesDir/custom/reader_background` refreshes immediately across Reader and Settings previews.
 */
@Composable
internal fun rememberCustomBackgroundImageRequest(
    file: File,
    cacheKey: String,
): ImageRequest {
    val context = LocalContext.current
    return remember(context, file.absolutePath, cacheKey) {
        ImageRequest.Builder(context)
            .data(file)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .crossfade(false)
            .build()
    }
}
