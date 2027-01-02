package org.mewx.wenku8.ui.reader

import android.os.Build
import android.view.RoundedCorner
import android.view.WindowInsets as AndroidWindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.data.local.preferences.ReaderCaptionLayoutConfig
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sqrt

/**
 * Rigorous unit tests for Option A physical rounded-corner caption avoidance (`Issue #257`) and
 * zero-regression compatibility with compact sharp-corner captions (`Issue #233`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderCaptionInsetsTest {

    private val density3x = Density(density = 3f, fontScale = 1f)

    @Test
    fun sharpCornerDisplay_preservesExactIssue233CompactDefaults() {
        // Galaxy S22 Ultra-like sharp corners (R = 0): zero extra horizontal or vertical padding.
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = 83f),
            viewportWidthPx = 1080,
            viewportHeightPx = 2316 - 83,
            captionLayout = ReaderCaptionLayoutConfig.Default,
        )

        val expectedBaseReservePx = resolveReaderCaptionEdgeReservePx(density3x)
        assertEquals(READER_CAPTION_HORIZONTAL_PADDING.value, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(READER_CAPTION_HORIZONTAL_PADDING.value, resolved.headerEndPaddingDp.value, 0.01f)
        assertEquals(READER_CAPTION_VERTICAL_PADDING.value, resolved.headerTopPaddingDp.value, 0.01f)
        assertEquals(READER_CAPTION_VERTICAL_PADDING.value, resolved.headerBottomPaddingDp.value, 0.01f)

        assertEquals(READER_CAPTION_HORIZONTAL_PADDING.value, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals(READER_CAPTION_HORIZONTAL_PADDING.value, resolved.footerEndPaddingDp.value, 0.01f)
        assertEquals(READER_CAPTION_VERTICAL_PADDING.value, resolved.footerTopPaddingDp.value, 0.01f)
        assertEquals(READER_CAPTION_VERTICAL_PADDING.value, resolved.footerBottomPaddingDp.value, 0.01f)

        assertEquals(expectedBaseReservePx, resolved.headerEdgeReservePx, 0.01f)
        assertEquals(expectedBaseReservePx, resolved.footerEdgeReservePx, 0.01f)
    }

    @Test
    fun mildRoundedCorner_belowBaseHorizontalMargin_doesNotInflatePadding() {
        // Moderate phone (R = 16dp) at y = 4dp: circle intrusion ~5.42dp -> ~10.1dp < 16dp base.
        val rPx = with(density3x) { 16.dp.toPx() }
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = rPx,
                topRightPx = rPx,
                bottomLeftPx = rPx,
                bottomRightPx = rPx,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx.Zero,
            viewportWidthPx = 1080,
            viewportHeightPx = 2400,
        )

        assertEquals(16f, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.headerEndPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.footerEndPaddingDp.value, 0.01f)
    }

    @Test
    fun portraitLargeRoundedCorners_likeIqooNeo12_indentsFooterHorizontally_whileKeepingZeroVerticalLoss() {
        // iQOO Neo12-like large R corners (R = 44dp = 132px at 3x) with top punch-hole cutout (36dp = 108px)
        // and bottom cutout = 0px.
        val rDp = 44f
        val rPx = with(density3x) { rDp.dp.toPx() }
        val topCutoutPx = with(density3x) { 36.dp.toPx() }
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = rPx,
                topRightPx = rPx,
                bottomLeftPx = rPx,
                bottomRightPx = rPx,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = topCutoutPx),
            viewportWidthPx = 1260,
            viewportHeightPx = 2800 - topCutoutPx.toInt(),
            captionLayout = ReaderCaptionLayoutConfig.Default,
        )

        // Option A invariant: zero vertical height lost!
        assertEquals(4f, resolved.headerTopPaddingDp.value, 0.01f)
        assertEquals(4f, resolved.footerBottomPaddingDp.value, 0.01f)
        assertEquals(resolveReaderCaptionEdgeReservePx(density3x), resolved.headerEdgeReservePx, 0.01f)
        assertEquals(resolveReaderCaptionEdgeReservePx(density3x), resolved.footerEdgeReservePx, 0.01f)

        // Top header is already pushed to y = 36 + 4 = 40dp (< 44dp, circle intrusion = 44 - sqrt(44^2 - 4^2) = 0.18dp)
        // which is far below base 16dp -> NO unnecessary double-indent on header!
        assertEquals(16f, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.headerEndPaddingDp.value, 0.01f)

        // Bottom footer sits at y = 4dp: pure circular intrusion is 44 - sqrt(44^2 - 40^2) ~= 25.67dp.
        // Footer horizontal padding must strictly exceed the physical circle boundary + breathing clearance!
        val pureCircleIntrusionDp = rDp - sqrt(rDp * rDp - (rDp - 4f) * (rDp - 4f))
        assertTrue(
            "Footer start (${resolved.footerStartPaddingDp.value}dp) must exceed pure circle arc (${pureCircleIntrusionDp}dp)",
            resolved.footerStartPaddingDp.value > pureCircleIntrusionDp + 4f,
        )
        assertEquals(resolved.footerStartPaddingDp.value, resolved.footerEndPaddingDp.value, 0.01f)
        // Sanity: stays reasonable (~32.75dp, not overly wide).
        assertTrue(
            "Footer indent should stay compact (~33dp), got ${resolved.footerStartPaddingDp.value}dp",
            resolved.footerStartPaddingDp.value in 30f..36f,
        )
    }

    @Test
    fun landscapeLargeRoundedCorners_subtractsCutoutOnLeft_andProtectsOppositeCornersIndependently() {
        // Landscape phone: left camera cutout = 40dp, right cutout = 0, top/bottom cutout = 0,
        // all 4 corners have R = 44dp.
        val rPx = with(density3x) { 44.dp.toPx() }
        val leftCutoutPx = with(density3x) { 40.dp.toPx() }
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = rPx,
                topRightPx = rPx,
                bottomLeftPx = rPx,
                bottomRightPx = rPx,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(leftPx = leftCutoutPx),
            viewportWidthPx = 2800 - leftCutoutPx.toInt(),
            viewportHeightPx = 1260,
            layoutDirection = LayoutDirection.Ltr,
        )

        // Left side is already shifted 40dp (> ~32.75dp required) by the landscape cutout -> stays at base 16dp!
        assertEquals(16f, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.footerStartPaddingDp.value, 0.01f)

        // Right side has zero cutout inset -> BOTH top-right header AND bottom-right footer indent cleanly!
        assertTrue("Header end must avoid top-right corner", resolved.headerEndPaddingDp.value > 30f)
        assertTrue("Footer end must avoid bottom-right corner", resolved.footerEndPaddingDp.value > 30f)
        assertEquals(resolved.headerEndPaddingDp.value, resolved.footerEndPaddingDp.value, 0.01f)
    }

    @Test
    fun underDisplayCameraOrTabletWithoutTopCutout_protectsTopAndBottomCorners() {
        // No top cutout at all (e.g. under-display camera phone or big-R tablet), R = 40dp.
        val rPx = with(density3x) { 40.dp.toPx() }
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = rPx,
                topRightPx = rPx,
                bottomLeftPx = rPx,
                bottomRightPx = rPx,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx.Zero,
            viewportWidthPx = 1200,
            viewportHeightPx = 2400,
        )

        assertTrue("Top header start must clear top-left corner", resolved.headerStartPaddingDp.value > 26f)
        assertTrue("Top header end must clear top-right corner", resolved.headerEndPaddingDp.value > 26f)
        assertEquals(resolved.headerStartPaddingDp.value, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals(resolved.headerEndPaddingDp.value, resolved.footerEndPaddingDp.value, 0.01f)
    }

    @Test
    fun splitScreenPane_onlyIndentsCornersTouchingPhysicalScreenBezel() {
        // Top split-screen pane: top corners touch physical bezel (R = 44dp), bottom corners are
        // adjacent to divider so Android reports 0px for bottom-left & bottom-right.
        val rPx = with(density3x) { 44.dp.toPx() }
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = rPx,
                topRightPx = rPx,
                bottomLeftPx = 0f,
                bottomRightPx = 0f,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx.Zero,
            viewportWidthPx = 1080,
            viewportHeightPx = 1000,
        )

        assertTrue("Top bezel corners must indent", resolved.headerStartPaddingDp.value > 30f)
        assertEquals("Bottom divider edge must stay at base 16dp", 16f, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals("Bottom divider edge must stay at base 16dp", 16f, resolved.footerEndPaddingDp.value, 0.01f)
    }

    @Test
    fun manualOffsetsAndAutoAvoidToggle_combinePredictably_andUpdateVerticalReserves() {
        val rPx = with(density3x) { 44.dp.toPx() }
        val baseReservePx = resolveReaderCaptionEdgeReservePx(density3x)

        // 1. Auto ON + manual vertical +10dp relaxes the horizontal chord naturally AND grows reserves by 10dp.
        val autoWithVertical = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(bottomLeftPx = rPx, bottomRightPx = rPx),
            viewportWidthPx = 1200,
            viewportHeightPx = 2400,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = true,
                headerVerticalInsetDp = 10,
                footerVerticalInsetDp = 10,
            ),
        )
        val autoAtZeroVertical = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(bottomLeftPx = rPx, bottomRightPx = rPx),
            viewportWidthPx = 1200,
            viewportHeightPx = 2400,
            captionLayout = ReaderCaptionLayoutConfig.Default,
        )
        assertTrue(
            "Lifting footer by +10dp along the arc should relax auto horizontal indent " +
                "(${autoWithVertical.footerStartPaddingDp.value}dp < ${autoAtZeroVertical.footerStartPaddingDp.value}dp)",
            autoWithVertical.footerStartPaddingDp.value < autoAtZeroVertical.footerStartPaddingDp.value,
        )
        assertEquals(14f, autoWithVertical.footerBottomPaddingDp.value, 0.01f)
        assertEquals(4f, autoWithVertical.footerTopPaddingDp.value, 0.01f)
        assertEquals(14f, autoWithVertical.headerTopPaddingDp.value, 0.01f)
        assertEquals(4f, autoWithVertical.headerBottomPaddingDp.value, 0.01f)
        assertEquals(baseReservePx + with(density3x) { 10.dp.toPx() }, autoWithVertical.headerEdgeReservePx, 0.05f)
        assertEquals(baseReservePx + with(density3x) { 10.dp.toPx() }, autoWithVertical.footerEdgeReservePx, 0.05f)

        // 2. Auto OFF disables hardware corner indent completely and uses exact base + manual offsets.
        val manualOnly = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(bottomLeftPx = rPx, bottomRightPx = rPx),
            viewportWidthPx = 1200,
            viewportHeightPx = 2400,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = false,
                footerHorizontalInsetDp = 12,
                footerVerticalInsetDp = 6,
            ),
        )
        assertEquals(28f, manualOnly.footerStartPaddingDp.value, 0.01f)
        assertEquals(28f, manualOnly.footerEndPaddingDp.value, 0.01f)
        assertEquals(10f, manualOnly.footerBottomPaddingDp.value, 0.01f)
    }

    @Test
    fun narrowAndShortFreeformPane_clampsExtremeManualInsets_withoutCrushingCaptionOrProse() {
        val narrowWidthPx = with(density3x) { 180.dp.toPx() }.toInt()
        val shortHeightPx = with(density3x) { 120.dp.toPx() }.toInt()

        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = 150f,
                topRightPx = 150f,
                bottomLeftPx = 150f,
                bottomRightPx = 150f,
            ),
            viewportWidthPx = narrowWidthPx,
            viewportHeightPx = shortHeightPx,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = true,
                headerHorizontalInsetDp = 48,
                headerVerticalInsetDp = 24,
                footerHorizontalInsetDp = 48,
                footerVerticalInsetDp = 24,
            ),
        )

        // At least 50% of 180dp = 90dp remains for caption text horizontally.
        val combinedFooterHorizontalDp = resolved.footerStartPaddingDp.value + resolved.footerEndPaddingDp.value
        assertTrue(
            "Combined horizontal padding (${combinedFooterHorizontalDp}dp) must leave >= 90dp content width",
            180f - combinedFooterHorizontalDp >= 89.9f,
        )

        // Vertical reserves never starve prose below safe minimum.
        val remainingVerticalPx = shortHeightPx - (resolved.headerEdgeReservePx + resolved.footerEdgeReservePx)
        assertTrue(
            "Remaining vertical prose height (${remainingVerticalPx}px) must stay >= 64px",
            remainingVerticalPx >= 63.5f,
        )
    }

    @Test
    fun rtlLayoutDirection_mapsPhysicalLeftAndRightCornersToOppositeStartAndEnd() {
        val rPx = with(density3x) { 44.dp.toPx() }
        // Only physical bottom-right has a rounded corner (e.g. asymmetric or cutout-cleared left).
        val rtlResolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(bottomRightPx = rPx),
            viewportWidthPx = 1200,
            viewportHeightPx = 2400,
            layoutDirection = LayoutDirection.Rtl,
        )

        // In RTL, Compose `start` is physical right and `end` is physical left.
        assertTrue("RTL start (physical right) must carry bottom-right corner indent", rtlResolved.footerStartPaddingDp.value > 30f)
        assertEquals("RTL end (physical left) must remain base 16dp", 16f, rtlResolved.footerEndPaddingDp.value, 0.01f)
    }

    @Test
    fun extractDisplayCornerRadiiPx_readsRealApi31WindowInsets_andFallsBackToZeroBelowApi31() {
        val androidInsets = AndroidWindowInsets.Builder()
            .setRoundedCorner(
                RoundedCorner.POSITION_TOP_LEFT,
                RoundedCorner(RoundedCorner.POSITION_TOP_LEFT, 96, 96, 96),
            )
            .setRoundedCorner(
                RoundedCorner.POSITION_TOP_RIGHT,
                RoundedCorner(RoundedCorner.POSITION_TOP_RIGHT, 96, 1164, 96),
            )
            .setRoundedCorner(
                RoundedCorner.POSITION_BOTTOM_LEFT,
                RoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT, 132, 132, 2668),
            )
            .setRoundedCorner(
                RoundedCorner.POSITION_BOTTOM_RIGHT,
                RoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT, 132, 1128, 2668),
            )
            .build()

        val extractedApi34 = extractDisplayCornerRadiiPx(androidInsets, sdkInt = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        assertTrue(extractedApi34.hasAnyRoundedCorner)
        assertEquals(96f, extractedApi34.topLeftPx, 0.01f)
        assertEquals(96f, extractedApi34.topRightPx, 0.01f)
        assertEquals(132f, extractedApi34.bottomLeftPx, 0.01f)
        assertEquals(132f, extractedApi34.bottomRightPx, 0.01f)

        val extractedApi30 = extractDisplayCornerRadiiPx(androidInsets, sdkInt = Build.VERSION_CODES.R)
        assertFalse(extractedApi30.hasAnyRoundedCorner)
        assertEquals(ReaderDisplayCornerRadiiPx.Zero, extractedApi30)

        assertEquals(ReaderDisplayCornerRadiiPx.Zero, extractDisplayCornerRadiiPx(null))
    }

    @Test
    fun nonFiniteAndNegativeCornerInputs_areSanitizedSafely() {
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = Float.NaN,
                topRightPx = -40f,
                bottomLeftPx = Float.POSITIVE_INFINITY,
                bottomRightPx = Float.NEGATIVE_INFINITY,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(
                leftPx = Float.NaN,
                topPx = -10f,
                rightPx = Float.NEGATIVE_INFINITY,
                bottomPx = Float.NaN,
            ),
            headerManualHorizontalInsetDp = -10,
            headerManualVerticalInsetDp = -5,
            footerManualHorizontalInsetDp = -10,
            footerManualVerticalInsetDp = -5,
        )

        assertEquals(16f, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals(4f, resolved.headerTopPaddingDp.value, 0.01f)
        assertEquals(4f, resolved.footerBottomPaddingDp.value, 0.01f)
    }

    @Test
    fun punchHolePhone_footerOnlyManualInsets_leaveTopHeaderCompletelyUntouched() {
        // Real-world punch-hole phone: top header already sits below top rounded corners thanks to
        // displayCutout.top = 38dp, while user adds +14dp horizontal and +6dp bottom lift to footer only.
        val rPx = with(density3x) { 44.dp.toPx() }
        val topCutoutPx = with(density3x) { 38.dp.toPx() }
        val baseReservePx = resolveReaderCaptionEdgeReservePx(density3x)

        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                topLeftPx = rPx,
                topRightPx = rPx,
                bottomLeftPx = rPx,
                bottomRightPx = rPx,
            ),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = topCutoutPx),
            viewportWidthPx = 1200,
            viewportHeightPx = 2600,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = false,
                headerHorizontalInsetDp = 0,
                headerVerticalInsetDp = 0,
                footerHorizontalInsetDp = 14,
                footerVerticalInsetDp = 6,
            ),
        )

        // Header stays completely compact at 16dp / 4dp and base reserve.
        assertEquals(16f, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.headerEndPaddingDp.value, 0.01f)
        assertEquals(4f, resolved.headerTopPaddingDp.value, 0.01f)
        assertEquals(baseReservePx, resolved.headerEdgeReservePx, 0.05f)

        // Footer alone shifts inward by +14dp (30dp total) and lifts by +6dp (10dp bottom padding).
        assertEquals(30f, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals(30f, resolved.footerEndPaddingDp.value, 0.01f)
        assertEquals(10f, resolved.footerBottomPaddingDp.value, 0.01f)
        assertEquals(4f, resolved.footerTopPaddingDp.value, 0.01f)
        assertEquals(baseReservePx + with(density3x) { 6.dp.toPx() }, resolved.footerEdgeReservePx, 0.05f)
    }

    @Test
    fun asymmetricHeaderAndFooterManualOffsets_resolveIndependently() {
        val baseReservePx = resolveReaderCaptionEdgeReservePx(density3x)
        val resolved = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
            viewportWidthPx = 1200,
            viewportHeightPx = 2400,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = true,
                headerHorizontalInsetDp = 8,
                headerVerticalInsetDp = 4,
                footerHorizontalInsetDp = 20,
                footerVerticalInsetDp = 12,
            ),
        )

        assertEquals(24f, resolved.headerStartPaddingDp.value, 0.01f)
        assertEquals(24f, resolved.headerEndPaddingDp.value, 0.01f)
        assertEquals(8f, resolved.headerTopPaddingDp.value, 0.01f)
        assertEquals(baseReservePx + with(density3x) { 4.dp.toPx() }, resolved.headerEdgeReservePx, 0.05f)

        assertEquals(36f, resolved.footerStartPaddingDp.value, 0.01f)
        assertEquals(36f, resolved.footerEndPaddingDp.value, 0.01f)
        assertEquals(16f, resolved.footerBottomPaddingDp.value, 0.01f)
        assertEquals(baseReservePx + with(density3x) { 12.dp.toPx() }, resolved.footerEdgeReservePx, 0.05f)
    }

    @Test
    fun negativeHeaderVerticalInset_liftsHeaderIntoDisplayCutout_reclaimsProseReserve_andEngagesTopCornerAvoidance() {
        // Portrait punch-hole phone with 44dp rounded corners and 38dp top cutout.
        val rPx = with(density3x) { 44.dp.toPx() }
        val topCutoutPx = with(density3x) { 38.dp.toPx() }
        val baseReservePx = resolveReaderCaptionEdgeReservePx(density3x)

        // 1. Partial lift (-14dp): header lifts 14dp into cutout, prose reserve shrinks by 14dp.
        val partialLift = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(topLeftPx = rPx, topRightPx = rPx),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = topCutoutPx),
            maxHeaderTopCutoutLiftPx = topCutoutPx,
            viewportWidthPx = 1200,
            viewportHeightPx = 2600,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = true,
                headerVerticalInsetDp = -14,
            ),
        )
        assertEquals(14f, partialLift.headerLiftIntoCutoutDp.value, 0.01f)
        assertEquals(4f, partialLift.headerTopPaddingDp.value, 0.01f)
        assertEquals(
            (baseReservePx - with(density3x) { 14.dp.toPx() }).coerceAtLeast(0f),
            partialLift.headerEdgeReservePx,
            0.05f,
        )

        // 2. Deep lift (-48dp requested on 38dp cutout): clamped strictly to 38dp (header sits at y = 4dp
        // from top physical bezel), prose reserve shrinks to 0f (prose starts right below cutout!), AND
        // Option A top rounded-corner indentation AUTOMATICALLY engages (> 30dp)!
        val fullLift = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx(topLeftPx = rPx, topRightPx = rPx),
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = topCutoutPx),
            maxHeaderTopCutoutLiftPx = topCutoutPx,
            viewportWidthPx = 1200,
            viewportHeightPx = 2600,
            captionLayout = ReaderCaptionLayoutConfig(
                autoAvoidCorners = true,
                headerVerticalInsetDp = -48,
            ),
        )
        assertEquals(38f, fullLift.headerLiftIntoCutoutDp.value, 0.01f)
        assertEquals(0f, fullLift.headerEdgeReservePx, 0.01f)
        assertTrue(
            "Header lifted to y=4dp on 44dp top corners must auto-indent > 30dp; got ${fullLift.headerStartPaddingDp.value}dp",
            fullLift.headerStartPaddingDp.value > 30f,
        )
        assertEquals(fullLift.headerStartPaddingDp.value, fullLift.headerEndPaddingDp.value, 0.01f)
    }

    @Test
    fun negativeHeaderVerticalInset_withoutTopCutoutOrInMultiWindow_clampsLiftToZeroSafely() {
        val baseReservePx = resolveReaderCaptionEdgeReservePx(density3x)
        // Landscape / tablet / multi-window: `maxHeaderTopCutoutLiftPx == 0f` even if `safeTopPx > 0` (status bar).
        val multiWindow = resolveReaderCaptionGeometry(
            density = density3x,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
            outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = 96f),
            maxHeaderTopCutoutLiftPx = 0f,
            viewportWidthPx = 1200,
            viewportHeightPx = 1600,
            captionLayout = ReaderCaptionLayoutConfig(headerVerticalInsetDp = -30),
        )
        assertEquals(0f, multiWindow.headerLiftIntoCutoutDp.value, 0.01f)
        assertEquals(4f, multiWindow.headerTopPaddingDp.value, 0.01f)
        assertEquals(baseReservePx, multiWindow.headerEdgeReservePx, 0.05f)

        // Signed dp formatter sanity check (never produces `+-`).
        assertEquals("+8", formatSignedCaptionDp(8))
        assertEquals("0", formatSignedCaptionDp(0))
        assertEquals("-16", formatSignedCaptionDp(-16))
    }

    @Test
    fun computeCornerVerticalClearanceFromWindowEdgePx_handlesSharpLargeG2AndInvalidInputs() {
        val rDp = 44f
        val rPx = with(density3x) { rDp.dp.toPx() }
        val x8Px = with(density3x) { 8.dp.toPx() }

        // Sharp corners & already-cleared horizontal distances return 0px.
        assertEquals(0f, computeCornerVerticalClearanceFromWindowEdgePx(0f, x8Px), 0.001f)
        assertEquals(0f, computeCornerVerticalClearanceFromWindowEdgePx(rPx, rPx), 0.001f)
        assertEquals(0f, computeCornerVerticalClearanceFromWindowEdgePx(rPx, rPx + 20f), 0.001f)

        // Large R = 44dp at x = 8dp -> circle vertical intrusion = 44 - sqrt(44^2 - 36^2) ~= 18.70dp, * 1.12 ~= 20.94dp.
        val expectedCircleDp = rDp - sqrt(rDp * rDp - (rDp - 8f) * (rDp - 8f))
        val expectedG2Dp = (expectedCircleDp * READER_CAPTION_CORNER_CURVE_FACTOR).coerceAtMost(rDp)
        val computedDp = with(density3x) {
            computeCornerVerticalClearanceFromWindowEdgePx(rPx, x8Px).toDp().value
        }
        assertEquals(expectedG2Dp, computedDp, 0.05f)

        // At x = 0dp, clearance clamps cleanly to radius (never exceeds R).
        val zeroEdgeDp = with(density3x) {
            computeCornerVerticalClearanceFromWindowEdgePx(rPx, 0f).toDp().value
        }
        assertEquals(rDp, zeroEdgeDp, 0.05f)

        // Non-finite / negative values sanitize safely to 0f.
        assertEquals(0f, computeCornerVerticalClearanceFromWindowEdgePx(Float.NaN, x8Px), 0.001f)
        assertEquals(0f, computeCornerVerticalClearanceFromWindowEdgePx(-20f, x8Px), 0.001f)
        assertEquals(0f, computeCornerVerticalClearanceFromWindowEdgePx(Float.POSITIVE_INFINITY, x8Px), 0.001f)
    }

    @Test
    fun resolveContinuousScrollEdgeToEdgeContentPadding_framesCutoutWaterfallLargeCornersAndWideScreens() {
        val rPx = with(density3x) { 44.dp.toPx() }
        val allCorners = ReaderDisplayCornerRadiiPx(
            topLeftPx = rPx,
            topRightPx = rPx,
            bottomLeftPx = rPx,
            bottomRightPx = rPx,
        )

        // 1. Portrait punch-hole (36dp top cutout) + large R = 44dp + default pageEdge = 8dp:
        //    - Top takes max(36dp cutout, ~20.94dp corner) + 8dp = 44dp (no double padding!)
        //    - Bottom takes max(0dp, ~20.94dp corner) + 8dp ~= 28.94dp (keeps chapter end clear of bottom R-corners!)
        val punchHoleLargeCorner = resolveContinuousScrollEdgeToEdgeContentPadding(
            pageEdgeDistanceDp = 8,
            density = density3x,
            remainingTopSafeInsetPx = with(density3x) { 36.dp.toPx().toInt() },
            remainingBottomSafeInsetPx = 0,
            containerWidthDp = 412.dp,
            maxReadableWidthDp = 680.dp,
            cornerRadiiPx = allCorners,
        )
        assertEquals(8f, punchHoleLargeCorner.calculateStartPadding(LayoutDirection.Ltr).value, 0.05f)
        assertEquals(8f, punchHoleLargeCorner.calculateEndPadding(LayoutDirection.Ltr).value, 0.05f)
        assertEquals(44f, punchHoleLargeCorner.calculateTopPadding().value, 0.1f)
        assertTrue(
            "Bottom padding on R=44dp display must clear corner arc (~28.9dp); got ${punchHoleLargeCorner.calculateBottomPadding().value}dp",
            punchHoleLargeCorner.calculateBottomPadding().value in 28.5f..29.5f,
        )

        // 2. Under-display camera (0 top cutout) + large R = 44dp: BOTH top & bottom clear corners (~28.94dp).
        val underDisplayCamera = resolveContinuousScrollEdgeToEdgeContentPadding(
            pageEdgeDistanceDp = 8,
            density = density3x,
            remainingTopSafeInsetPx = 0,
            remainingBottomSafeInsetPx = 0,
            containerWidthDp = 412.dp,
            maxReadableWidthDp = 680.dp,
            cornerRadiiPx = allCorners,
        )
        assertEquals(
            underDisplayCamera.calculateTopPadding().value,
            underDisplayCamera.calculateBottomPadding().value,
            0.05f,
        )
        assertTrue(underDisplayCamera.calculateTopPadding().value in 28.5f..29.5f)

        // 3. Curved / waterfall screen with symmetric 24dp outer side insets + 8dp pageEdge (= 32dp from bezel):
        //    vertical corner intrusion drops sharply (~1.87dp) -> zero double bloat!
        val waterfallCurved = resolveContinuousScrollEdgeToEdgeContentPadding(
            pageEdgeDistanceDp = 8,
            density = density3x,
            outerLeftSafeInsetPx = with(density3x) { 24.dp.toPx().toInt() },
            outerRightSafeInsetPx = with(density3x) { 24.dp.toPx().toInt() },
            containerWidthDp = 364.dp,
            maxReadableWidthDp = 680.dp,
            cornerRadiiPx = allCorners,
        )
        assertTrue(
            "Waterfall 24dp side inset + 8dp edge leaves minimal vertical corner clearance (~9.9dp); got ${waterfallCurved.calculateBottomPadding().value}dp",
            waterfallCurved.calculateBottomPadding().value in 9.5f..10.5f,
        )

        // 4. Wide tablet / landscape phone where centered 680dp column sits >= 80dp from physical edges:
        //    horizontal clearance >= R (44dp) -> corner vertical clearance is strictly 0dp!
        val wideCentered = resolveContinuousScrollEdgeToEdgeContentPadding(
            pageEdgeDistanceDp = 12,
            density = density3x,
            containerWidthDp = 1280.dp,
            maxReadableWidthDp = 680.dp,
            cornerRadiiPx = allCorners,
        )
        assertEquals(12f, wideCentered.calculateTopPadding().value, 0.05f)
        assertEquals(12f, wideCentered.calculateBottomPadding().value, 0.05f)

        // 5. Sharp-corner display with pageEdge = 0dp and no cutout: exact 0dp all around (zero floor bloat).
        val sharpZero = resolveContinuousScrollEdgeToEdgeContentPadding(
            pageEdgeDistanceDp = 0,
            density = density3x,
            containerWidthDp = 412.dp,
            maxReadableWidthDp = 680.dp,
            cornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
        )
        assertEquals(0f, sharpZero.calculateStartPadding(LayoutDirection.Ltr).value, 0.01f)
        assertEquals(0f, sharpZero.calculateEndPadding(LayoutDirection.Ltr).value, 0.01f)
        assertEquals(0f, sharpZero.calculateTopPadding().value, 0.01f)
        assertEquals(0f, sharpZero.calculateBottomPadding().value, 0.01f)
    }
}
