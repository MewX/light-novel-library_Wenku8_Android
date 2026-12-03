package org.mewx.wenku8.data.local.preferences

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderTypographyBoundsTest {

    @Test
    fun resolveReaderTypographyBounds_mapsPhoneMediumAndExpandedScreenTiersAccurately() {
        // Compact phones and folded foldable cover screens (< 600dp)
        for (swDp in listOf(320, 360, 412, 599)) {
            val bounds = resolveReaderTypographyBounds(smallestScreenWidthDp = swDp)
            assertEquals(ReaderTypographyScreenTier.COMPACT, bounds.tier)
            assertEquals(8..36, bounds.fontSizeSpRange)
            assertEquals(0..32, bounds.lineDistanceDpRange)
            assertEquals(0..48, bounds.paragraphDistanceDpRange)
            assertEquals(0..32, bounds.pageEdgeDistanceDpRange)
        }

        // Medium large screens: 7–11" tablets and unfolded book-style foldables (600..839dp)
        for (swDp in listOf(600, 640, 674, 720, 800, 839)) {
            val bounds = resolveReaderTypographyBounds(smallestScreenWidthDp = swDp)
            assertEquals(ReaderTypographyScreenTier.MEDIUM_LARGE_SCREEN, bounds.tier)
            assertEquals(8..56, bounds.fontSizeSpRange)
            assertEquals(0..48, bounds.lineDistanceDpRange)
            assertEquals(0..72, bounds.paragraphDistanceDpRange)
            assertEquals(0..64, bounds.pageEdgeDistanceDpRange)
        }

        // Expanded large screens: 12–14.6" tablets, E-Ink slates, desktop windows (>= 840dp)
        for (swDp in listOf(840, 876, 924, 1080)) {
            val bounds = resolveReaderTypographyBounds(smallestScreenWidthDp = swDp)
            assertEquals(ReaderTypographyScreenTier.EXPANDED_LARGE_SCREEN, bounds.tier)
            assertEquals(8..72, bounds.fontSizeSpRange)
            assertEquals(0..64, bounds.lineDistanceDpRange)
            assertEquals(0..96, bounds.paragraphDistanceDpRange)
            assertEquals(0..96, bounds.pageEdgeDistanceDpRange)
        }
    }

    @Test
    fun resolveReaderTypographyBounds_fallsBackToMinScreenDimensionWhenSmallestWidthUndefined() {
        assertEquals(
            ReaderTypographyScreenTier.COMPACT,
            resolveReaderTypographyBounds(smallestScreenWidthDp = 0, screenWidthDp = 0, screenHeightDp = 0).tier,
        )
        assertEquals(
            ReaderTypographyScreenTier.COMPACT,
            resolveReaderTypographyBounds(smallestScreenWidthDp = 0, screenWidthDp = 892, screenHeightDp = 412).tier,
        )
        assertEquals(
            ReaderTypographyScreenTier.COMPACT,
            resolveReaderTypographyBounds(smallestScreenWidthDp = 0, screenWidthDp = 700, screenHeightDp = 0).tier,
        )
        assertEquals(
            ReaderTypographyScreenTier.MEDIUM_LARGE_SCREEN,
            resolveReaderTypographyBounds(smallestScreenWidthDp = 0, screenWidthDp = 1280, screenHeightDp = 800).tier,
        )
        assertEquals(
            ReaderTypographyScreenTier.EXPANDED_LARGE_SCREEN,
            resolveReaderTypographyBounds(smallestScreenWidthDp = -1, screenWidthDp = 900, screenHeightDp = 1400).tier,
        )
    }

    @Test
    fun resolveEffectiveTypographySliderRange_preservesHigherValuesAndFreezesDuringActiveDrag() {
        val phoneFontBase = ReaderTypographyBounds.COMPACT.fontSizeSpRange // 8..36
        val absoluteMax = Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP // 72

        // Normal value inside tier range stays at tier max
        assertEquals(
            8..36,
            resolveEffectiveTypographySliderRange(phoneFontBase, currentValue = 18, absoluteMax = absoluteMax),
        )

        // Value stepped via '+' or restored from tablet backup expands slider max without truncation
        assertEquals(
            8..52,
            resolveEffectiveTypographySliderRange(phoneFontBase, currentValue = 52, absoluteMax = absoluteMax),
        )

        // Value below min or above absoluteMax clamps cleanly
        assertEquals(
            8..36,
            resolveEffectiveTypographySliderRange(phoneFontBase, currentValue = 2, absoluteMax = absoluteMax),
        )
        assertEquals(
            8..72,
            resolveEffectiveTypographySliderRange(phoneFontBase, currentValue = 120, absoluteMax = absoluteMax),
        )

        // Defensive: absoluteMax smaller than baseRange.last still preserves baseRange.last
        assertEquals(
            8..36,
            resolveEffectiveTypographySliderRange(phoneFontBase, currentValue = 20, absoluteMax = 24),
        )

        // Active drag lock freezes the scale at the drag-start upper bound even as value decreases below tier max
        assertEquals(
            8..52,
            resolveEffectiveTypographySliderRange(
                baseRange = phoneFontBase,
                currentValue = 28,
                absoluteMax = absoluteMax,
                lockedDragMax = 52,
            ),
        )
        assertEquals(
            8..36,
            resolveEffectiveTypographySliderRange(
                baseRange = phoneFontBase,
                currentValue = 28,
                absoluteMax = absoluteMax,
                lockedDragMax = 20,
            ),
        )
        assertEquals(
            8..72,
            resolveEffectiveTypographySliderRange(
                baseRange = phoneFontBase,
                currentValue = 60,
                absoluteMax = absoluteMax,
                lockedDragMax = 999,
            ),
        )
    }
}
