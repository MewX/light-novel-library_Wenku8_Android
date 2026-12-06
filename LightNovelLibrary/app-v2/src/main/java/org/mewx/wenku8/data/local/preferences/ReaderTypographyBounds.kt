package org.mewx.wenku8.data.local.preferences

/**
 * Display size tier governing default reader typography slider upper bounds (`Issue #195`).
 *
 * Aligns with Android's standard `sw600dp` / `sw840dp` Material 3 window-size breakpoints so
 * orientation changes on the same tablet never shift slider scales, while unfolded foldables and
 * large tablets automatically unlock larger reading sizes and margins.
 */
enum class ReaderTypographyScreenTier {
    /** Phones & folded cover screens (`smallestScreenWidthDp < 600dp`). */
    COMPACT,

    /** 7–11" tablets & unfolded book-style foldables (`600dp <= smallestScreenWidthDp < 840dp`). */
    MEDIUM_LARGE_SCREEN,

    /** 12–14.6" large tablets, E-Ink slates & desktop windows (`smallestScreenWidthDp >= 840dp`). */
    EXPANDED_LARGE_SCREEN,
}

/**
 * Screen-adaptive default slider bounds for reader typography controls (`Issue #195`).
 *
 * [Wenku8UserPreferences] persists values up to the global safety caps (`MAX_READER_*`, matching
 * [ReaderTypographyScreenTier.EXPANDED_LARGE_SCREEN]) regardless of current window size so folding
 * a foldable, entering split-screen, stepping beyond the tier cap via `+`, or restoring a tablet
 * backup on a phone never truncates saved preferences.
 */
data class ReaderTypographyBounds(
    val tier: ReaderTypographyScreenTier,
    val fontSizeSpRange: IntRange,
    val lineDistanceDpRange: IntRange,
    val paragraphDistanceDpRange: IntRange,
    val pageEdgeDistanceDpRange: IntRange,
) {
    companion object {
        const val MEDIUM_LARGE_SCREEN_SW_DP = 600
        const val EXPANDED_LARGE_SCREEN_SW_DP = 840

        const val COMPACT_MAX_FONT_SIZE_SP = 36
        const val MEDIUM_MAX_FONT_SIZE_SP = 56
        const val EXPANDED_MAX_FONT_SIZE_SP = Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP

        const val COMPACT_MAX_LINE_DISTANCE_DP = 32
        const val MEDIUM_MAX_LINE_DISTANCE_DP = 48
        const val EXPANDED_MAX_LINE_DISTANCE_DP = Wenku8UserPreferences.MAX_READER_LINE_DISTANCE_DP

        const val COMPACT_MAX_PARAGRAPH_DISTANCE_DP = 48
        const val MEDIUM_MAX_PARAGRAPH_DISTANCE_DP = 72
        const val EXPANDED_MAX_PARAGRAPH_DISTANCE_DP = Wenku8UserPreferences.MAX_READER_PARAGRAPH_DISTANCE_DP

        const val COMPACT_MAX_PAGE_EDGE_DISTANCE_DP = 32
        const val MEDIUM_MAX_PAGE_EDGE_DISTANCE_DP = 64
        const val EXPANDED_MAX_PAGE_EDGE_DISTANCE_DP = Wenku8UserPreferences.MAX_READER_PAGE_EDGE_DISTANCE_DP

        val COMPACT = ReaderTypographyBounds(
            tier = ReaderTypographyScreenTier.COMPACT,
            fontSizeSpRange = Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP..COMPACT_MAX_FONT_SIZE_SP,
            lineDistanceDpRange = Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP..COMPACT_MAX_LINE_DISTANCE_DP,
            paragraphDistanceDpRange = Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP..COMPACT_MAX_PARAGRAPH_DISTANCE_DP,
            pageEdgeDistanceDpRange = Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP..COMPACT_MAX_PAGE_EDGE_DISTANCE_DP,
        )

        val MEDIUM_LARGE_SCREEN = ReaderTypographyBounds(
            tier = ReaderTypographyScreenTier.MEDIUM_LARGE_SCREEN,
            fontSizeSpRange = Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP..MEDIUM_MAX_FONT_SIZE_SP,
            lineDistanceDpRange = Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP..MEDIUM_MAX_LINE_DISTANCE_DP,
            paragraphDistanceDpRange = Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP..MEDIUM_MAX_PARAGRAPH_DISTANCE_DP,
            pageEdgeDistanceDpRange = Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP..MEDIUM_MAX_PAGE_EDGE_DISTANCE_DP,
        )

        val EXPANDED_LARGE_SCREEN = ReaderTypographyBounds(
            tier = ReaderTypographyScreenTier.EXPANDED_LARGE_SCREEN,
            fontSizeSpRange = Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP..EXPANDED_MAX_FONT_SIZE_SP,
            lineDistanceDpRange = Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP..EXPANDED_MAX_LINE_DISTANCE_DP,
            paragraphDistanceDpRange = Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP..EXPANDED_MAX_PARAGRAPH_DISTANCE_DP,
            pageEdgeDistanceDpRange = Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP..EXPANDED_MAX_PAGE_EDGE_DISTANCE_DP,
        )
    }
}

/**
 * Resolves the screen-adaptive [ReaderTypographyBounds] from Android configuration dimensions.
 *
 * Uses [smallestScreenWidthDp] when defined (`> 0`), falling back to `min(screenWidthDp, screenHeightDp)`
 * so synthetic or minimal configurations still resolve deterministically.
 */
fun resolveReaderTypographyBounds(
    smallestScreenWidthDp: Int,
    screenWidthDp: Int = 0,
    screenHeightDp: Int = 0,
): ReaderTypographyBounds {
    val effectiveSwDp = when {
        smallestScreenWidthDp > 0 -> smallestScreenWidthDp
        screenWidthDp > 0 && screenHeightDp > 0 -> minOf(screenWidthDp, screenHeightDp)
        else -> 0
    }
    return when {
        effectiveSwDp >= ReaderTypographyBounds.EXPANDED_LARGE_SCREEN_SW_DP -> ReaderTypographyBounds.EXPANDED_LARGE_SCREEN
        effectiveSwDp >= ReaderTypographyBounds.MEDIUM_LARGE_SCREEN_SW_DP -> ReaderTypographyBounds.MEDIUM_LARGE_SCREEN
        else -> ReaderTypographyBounds.COMPACT
    }
}

/**
 * Resolves the effective UI slider range `[baseRange.first .. effectiveMax]` for a typography field.
 *
 * Guarantees that:
 * 1. Values already above the current screen tier cap (e.g., stepped via `+`, restored from a
 *    tablet `.wk8backup.zip` onto a phone, or retained when folding a foldable / entering narrow
 *    split-screen) stay cleanly representable without silent truncation or crash.
 * 2. When [lockedDragMax] is non-null during an active slider drag, the range stays frozen until
 *    the gesture finishes so the thumb never jumps under the user's finger.
 */
fun resolveEffectiveTypographySliderRange(
    baseRange: IntRange,
    currentValue: Int,
    absoluteMax: Int,
    lockedDragMax: Int? = null,
): IntRange {
    val safeAbsoluteMax = maxOf(baseRange.last, absoluteMax)
    val naturalMax = maxOf(baseRange.last, currentValue.coerceIn(baseRange.first, safeAbsoluteMax))
    val effectiveMax = (lockedDragMax ?: naturalMax).coerceIn(baseRange.last, safeAbsoluteMax)
    return baseRange.first..effectiveMax
}
