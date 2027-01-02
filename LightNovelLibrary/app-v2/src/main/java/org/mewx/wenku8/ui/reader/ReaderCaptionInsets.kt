package org.mewx.wenku8.ui.reader

import android.os.Build
import android.view.RoundedCorner
import android.view.View
import android.view.WindowInsets as AndroidWindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.ReaderCaptionLayoutConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.reader.engine.ReaderLayoutConfig
import kotlin.math.sqrt

/**
 * Multiplier applied to the pure circular corner arc intrusion to accommodate G2/continuous-curvature
 * display masks (e.g. vivo/iQOO OriginOS, Xiaomi HyperOS, OPPO ColorOS) whose tangent run-in extends
 * slightly further horizontally near the physical top/bottom bezel (`Issue #257`).
 */
internal const val READER_CAPTION_CORNER_CURVE_FACTOR = 1.12f

/**
 * Breathing margin (`dp`) added strictly when a physical rounded corner actively intrudes at the
 * caption's vertical position so glyphs never touch the black screen bezel with 0px clearance.
 * Never applied when a corner is sharp (`R = 0`) or already cleared vertically (e.g. by `displayCutout`).
 */
internal val READER_CAPTION_CORNER_BREATHING_DP = 4.dp

/**
 * Minimum horizontal content width (`dp`) preserved for running header/footer captions on narrow
 * split-screen or freeform panes so extreme manual/corner insets never crush caption text to 0px.
 */
internal val READER_CAPTION_MIN_CONTENT_WIDTH_DP = 120.dp

/**
 * Physical display rounded-corner radii (`px`) intersecting the current reader window at each of
 * the four window corners (`0f` when a corner is sharp, doesn't touch the physical screen edge
 * such as non-bezel split-screen/freeform panes, or on Android < 12 where the API is unavailable).
 */
@Immutable
data class ReaderDisplayCornerRadiiPx(
    val topLeftPx: Float = 0f,
    val topRightPx: Float = 0f,
    val bottomLeftPx: Float = 0f,
    val bottomRightPx: Float = 0f,
) {
    val hasAnyRoundedCorner: Boolean
        get() = topLeftPx > 0f || topRightPx > 0f || bottomLeftPx > 0f || bottomRightPx > 0f

    companion object {
        val Zero = ReaderDisplayCornerRadiiPx()
    }
}

/**
 * Already-applied outer window safe insets (`px`, e.g. `displayCutout` + `captionBar` in fullscreen
 * or `systemBars` + `displayCutout` in multi-window) separating the reader content container from
 * the physical window edges.
 */
@Immutable
data class ReaderOuterSafeInsetsPx(
    val leftPx: Float = 0f,
    val topPx: Float = 0f,
    val rightPx: Float = 0f,
    val bottomPx: Float = 0f,
) {
    companion object {
        val Zero = ReaderOuterSafeInsetsPx()
    }
}

/**
 * Resolved per-edge layout geometry (`dp` & `px`) for running header & footer captions across all
 * reader modes (single-column, dual-column, continuous-scroll).
 *
 * Each corner's horizontal clearance is resolved independently so:
 * - Sharp-corner displays (e.g. Galaxy S22 Ultra, `#233`) keep exact `16.dp` horizontal / `4.dp`
 *   vertical compact margins with zero vertical regression.
 * - Large-R-corner displays (e.g. iQOO Neo12, `#257`) automatically indent along the corner arc
 *   without sacrificing vertical reading lines (Option A).
 * - Landscape cutouts and portrait top cutouts are subtracted before computing corner clearance so
 *   already-cleared edges never receive double padding.
 * - Pagination header/footer reserves stay synchronized 1:1 with rendered caption heights.
 */
@Immutable
data class ResolvedReaderCaptionGeometry(
    val headerStartPaddingDp: Dp,
    val headerEndPaddingDp: Dp,
    val headerTopPaddingDp: Dp,
    val headerBottomPaddingDp: Dp,
    val headerLiftIntoCutoutDp: Dp = 0.dp,
    val footerStartPaddingDp: Dp,
    val footerEndPaddingDp: Dp,
    val footerTopPaddingDp: Dp,
    val footerBottomPaddingDp: Dp,
    val headerEdgeReservePx: Float,
    val footerEdgeReservePx: Float,
) {
    companion object {
        fun defaultForDensity(density: Density): ResolvedReaderCaptionGeometry {
            val baseReservePx = resolveReaderCaptionEdgeReservePx(density)
            return ResolvedReaderCaptionGeometry(
                headerStartPaddingDp = READER_CAPTION_HORIZONTAL_PADDING,
                headerEndPaddingDp = READER_CAPTION_HORIZONTAL_PADDING,
                headerTopPaddingDp = READER_CAPTION_VERTICAL_PADDING,
                headerBottomPaddingDp = READER_CAPTION_VERTICAL_PADDING,
                footerStartPaddingDp = READER_CAPTION_HORIZONTAL_PADDING,
                footerEndPaddingDp = READER_CAPTION_HORIZONTAL_PADDING,
                footerTopPaddingDp = READER_CAPTION_VERTICAL_PADDING,
                footerBottomPaddingDp = READER_CAPTION_VERTICAL_PADDING,
                headerEdgeReservePx = baseReservePx,
                footerEdgeReservePx = baseReservePx,
            )
        }
    }
}

/**
 * Test seam allowing Robolectric & Compose UI tests to inject deterministic physical rounded-corner
 * radii without depending on host WindowManager hardware.
 */
internal val LocalReaderDisplayCornerRadiiOverride =
    compositionLocalOf<ReaderDisplayCornerRadiiPx?> { null }

/**
 * Extracts physical window rounded-corner radii (`px`) from Android 12+ (`API 31+`)
 * [AndroidWindowInsets.getRoundedCorner]. Returns [ReaderDisplayCornerRadiiPx.Zero] on API < 31
 * or when `windowInsets` is `null`.
 */
internal fun extractDisplayCornerRadiiPx(
    windowInsets: AndroidWindowInsets?,
    sdkInt: Int = Build.VERSION.SDK_INT,
): ReaderDisplayCornerRadiiPx {
    if (windowInsets == null || sdkInt < Build.VERSION_CODES.S) {
        return ReaderDisplayCornerRadiiPx.Zero
    }
    fun readCornerPx(position: Int): Float =
        windowInsets.getRoundedCorner(position)?.radius?.toFloat()?.coerceAtLeast(0f) ?: 0f

    return ReaderDisplayCornerRadiiPx(
        topLeftPx = readCornerPx(RoundedCorner.POSITION_TOP_LEFT),
        topRightPx = readCornerPx(RoundedCorner.POSITION_TOP_RIGHT),
        bottomLeftPx = readCornerPx(RoundedCorner.POSITION_BOTTOM_LEFT),
        bottomRightPx = readCornerPx(RoundedCorner.POSITION_BOTTOM_RIGHT),
    )
}

/**
 * Observes the current window's physical display rounded corners without registering a
 * `ViewCompat.setOnApplyWindowInsetsListener` (which would overwrite Jetpack Compose's internal
 * root insets dispatcher). Refreshes automatically on view attach, layout/rotation/multi-window
 * bounds changes, and caller-provided inset/configuration recompositions.
 */
@Composable
internal fun rememberReaderDisplayCornerRadiiPx(): ReaderDisplayCornerRadiiPx {
    val override = LocalReaderDisplayCornerRadiiOverride.current
    if (override != null) return override

    val view = LocalView.current
    var radii by remember(view) {
        mutableStateOf(extractDisplayCornerRadiiPx(view.rootWindowInsets))
    }

    SideEffect {
        val latest = extractDisplayCornerRadiiPx(view.rootWindowInsets)
        if (latest != radii) {
            radii = latest
        }
    }

    DisposableEffect(view) {
        fun refresh() {
            val latest = extractDisplayCornerRadiiPx(view.rootWindowInsets)
            if (latest != radii) {
                radii = latest
            }
        }
        refresh()

        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            refresh()
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                refresh()
            }

            override fun onViewDetachedFromWindow(v: View) = Unit
        }
        view.addOnLayoutChangeListener(layoutListener)
        view.addOnAttachStateChangeListener(attachListener)

        onDispose {
            view.removeOnLayoutChangeListener(layoutListener)
            view.removeOnAttachStateChangeListener(attachListener)
        }
    }

    return radii
}

/**
 * Computes the horizontal distance (`px`) from a physical window's left/right edge that a rounded
 * corner of [cornerRadiusPx] intrudes at vertical distance [distanceFromHorizontalEdgePx] from the
 * top/bottom window edge, including G2 continuous-curvature allowance and breathing room.
 *
 * Returns `0f` whenever [cornerRadiusPx] `<= 0f` or [distanceFromHorizontalEdgePx] `>= cornerRadiusPx`.
 */
internal fun computeCornerHorizontalClearanceFromWindowEdgePx(
    cornerRadiusPx: Float,
    distanceFromHorizontalEdgePx: Float,
    breathingPx: Float,
): Float {
    val radius = sanitizeNonNegativePx(cornerRadiusPx)
    if (radius <= 0f) return 0f

    val y = sanitizeNonNegativePx(distanceFromHorizontalEdgePx)
    if (y >= radius) return 0f

    // Circular chord intrusion at height `y` from the horizontal bezel:
    //   x_circle = R - sqrt(R^2 - (R - y)^2)
    val dy = radius - y
    val radicand = (radius * radius - dy * dy).coerceAtLeast(0f)
    val circleIntrusionPx = (radius - sqrt(radicand)).coerceAtLeast(0f)
    if (circleIntrusionPx <= 0f) return 0f

    val safeBreathing = sanitizeNonNegativePx(breathingPx)
    return circleIntrusionPx * READER_CAPTION_CORNER_CURVE_FACTOR + safeBreathing
}

/**
 * Computes the vertical distance (`px`) from a physical window's top/bottom bezel that a rounded
 * corner of [cornerRadiusPx] intrudes at horizontal distance [distanceFromVerticalEdgePx] from
 * the left/right window edge, including the G2 continuous-curvature allowance (`1.12x`).
 *
 * Dual of [computeCornerHorizontalClearanceFromWindowEdgePx], used exclusively to frame the start
 * and end resting padding of `CONTINUOUS_SCROLL` (`上下卷轴`) so chapter start/end and restored
 * anchors remain clear of large display corners while allowing mid-chapter scrolling edge-to-edge
 * (`Issue #291`).
 *
 * Returns `0f` whenever [cornerRadiusPx] `<= 0f` or [distanceFromVerticalEdgePx] `>= cornerRadiusPx`.
 */
internal fun computeCornerVerticalClearanceFromWindowEdgePx(
    cornerRadiusPx: Float,
    distanceFromVerticalEdgePx: Float,
): Float {
    val radius = sanitizeNonNegativePx(cornerRadiusPx)
    if (radius <= 0f) return 0f

    val x = sanitizeNonNegativePx(distanceFromVerticalEdgePx)
    if (x >= radius) return 0f

    // Circular chord intrusion at horizontal distance `x` from the vertical bezel:
    //   y_circle = R - sqrt(R^2 - (R - x)^2)
    val dx = radius - x
    val radicand = (radius * radius - dx * dx).coerceAtLeast(0f)
    val circleIntrusionPx = (radius - sqrt(radicand)).coerceAtLeast(0f)
    if (circleIntrusionPx <= 0f) return 0f

    return (circleIntrusionPx * READER_CAPTION_CORNER_CURVE_FACTOR).coerceAtMost(radius)
}

/**
 * Resolves exact Option A per-corner caption padding and synchronized vertical pagination reserves
 * for running reader headers and footers with independent header & footer manual offsets
 * (`Issue #257`, preserving `#233` compact defaults).
 */
internal fun resolveReaderCaptionGeometry(
    density: Density,
    cornerRadiiPx: ReaderDisplayCornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
    outerSafeInsetsPx: ReaderOuterSafeInsetsPx = ReaderOuterSafeInsetsPx.Zero,
    maxHeaderTopCutoutLiftPx: Float = 0f,
    viewportWidthPx: Int = 0,
    viewportHeightPx: Int = 0,
    captionLayout: ReaderCaptionLayoutConfig,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): ResolvedReaderCaptionGeometry = resolveReaderCaptionGeometry(
    density = density,
    cornerRadiiPx = cornerRadiiPx,
    outerSafeInsetsPx = outerSafeInsetsPx,
    maxHeaderTopCutoutLiftPx = maxHeaderTopCutoutLiftPx,
    viewportWidthPx = viewportWidthPx,
    viewportHeightPx = viewportHeightPx,
    autoAvoidCorners = captionLayout.autoAvoidCorners,
    headerManualHorizontalInsetDp = captionLayout.headerHorizontalInsetDp,
    headerManualVerticalInsetDp = captionLayout.headerVerticalInsetDp,
    footerManualHorizontalInsetDp = captionLayout.footerHorizontalInsetDp,
    footerManualVerticalInsetDp = captionLayout.footerVerticalInsetDp,
    layoutDirection = layoutDirection,
)

internal fun resolveReaderCaptionGeometry(
    density: Density,
    cornerRadiiPx: ReaderDisplayCornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
    outerSafeInsetsPx: ReaderOuterSafeInsetsPx = ReaderOuterSafeInsetsPx.Zero,
    maxHeaderTopCutoutLiftPx: Float = 0f,
    viewportWidthPx: Int = 0,
    viewportHeightPx: Int = 0,
    autoAvoidCorners: Boolean = Wenku8UserPreferences.DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS,
    headerManualHorizontalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP,
    headerManualVerticalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP,
    footerManualHorizontalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP,
    footerManualVerticalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): ResolvedReaderCaptionGeometry = with(density) {
    val baseHorizontalPx = READER_CAPTION_HORIZONTAL_PADDING.toPx()
    val baseVerticalPx = READER_CAPTION_VERTICAL_PADDING.toPx()
    val baseReservePx = resolveReaderCaptionEdgeReservePx(this)
    val breathingPx = READER_CAPTION_CORNER_BREATHING_DP.toPx()

    val clampedHeaderHorizontalDp = headerManualHorizontalInsetDp.coerceIn(
        Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP,
        Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
    )
    val clampedHeaderVerticalDp = headerManualVerticalInsetDp.coerceIn(
        Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP,
        Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
    )
    val clampedFooterHorizontalDp = footerManualHorizontalInsetDp.coerceIn(
        Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP,
        Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
    )
    val clampedFooterVerticalDp = footerManualVerticalInsetDp.coerceIn(
        Wenku8UserPreferences.MIN_READER_CAPTION_VERTICAL_INSET_DP,
        Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
    )

    val safeLeftPx = sanitizeNonNegativePx(outerSafeInsetsPx.leftPx)
    val safeTopPx = sanitizeNonNegativePx(outerSafeInsetsPx.topPx)
    val safeRightPx = sanitizeNonNegativePx(outerSafeInsetsPx.rightPx)
    val safeBottomPx = sanitizeNonNegativePx(outerSafeInsetsPx.bottomPx)

    val requestedHeaderHorizontalPx = clampedHeaderHorizontalDp.dp.toPx()
    val requestedFooterHorizontalPx = clampedFooterHorizontalDp.dp.toPx()
    val requestedFooterVerticalPx = clampedFooterVerticalDp.dp.toPx()

    // Negative header vertical inset lifts ONLY the running header upward into the fullscreen
    // `displayCutout.top` strip (strictly clamped to available cutout height so the header never
    // leaves the physical display or overlaps multi-window system bars), while prose stays below
    // `displayCutout.top` and reclaims vertical height as `headerReservePx` shrinks down to `0f`.
    val maxAllowedHeaderLiftPx = minOf(safeTopPx, sanitizeNonNegativePx(maxHeaderTopCutoutLiftPx))
    val headerLiftIntoCutoutPx = if (clampedHeaderVerticalDp < 0) {
        minOf((-clampedHeaderVerticalDp).dp.toPx(), maxAllowedHeaderLiftPx)
    } else {
        0f
    }
    val requestedHeaderPositiveVerticalPx = if (clampedHeaderVerticalDp > 0) {
        clampedHeaderVerticalDp.dp.toPx()
    } else {
        0f
    }

    // Defensively cap combined positive vertical expansion on very short split-screen / freeform
    // panes while preserving header/footer asymmetry and keeping reserves 1:1 with rendered bounds.
    val (effectiveHeaderPositiveVerticalPx, effectiveFooterVerticalPx) = if (viewportHeightPx > 0) {
        val minProseHeightPx = maxOf(
            ReaderLayoutConfig.MIN_CONTENT_DIMENSION_PX.toFloat(),
            baseReservePx * 2f,
        )
        val effectiveBaseHeaderReserve = (baseReservePx - headerLiftIntoCutoutPx).coerceAtLeast(0f)
        val maxCombinedExtraPx = (viewportHeightPx.toFloat() - effectiveBaseHeaderReserve - baseReservePx - minProseHeightPx)
            .coerceAtLeast(0f)
        val combinedRequested = requestedHeaderPositiveVerticalPx + requestedFooterVerticalPx
        if (combinedRequested > maxCombinedExtraPx && combinedRequested > 0f) {
            val scale = maxCombinedExtraPx / combinedRequested
            (requestedHeaderPositiveVerticalPx * scale) to (requestedFooterVerticalPx * scale)
        } else {
            requestedHeaderPositiveVerticalPx to requestedFooterVerticalPx
        }
    } else {
        requestedHeaderPositiveVerticalPx to requestedFooterVerticalPx
    }

    val headerTopPaddingPx = baseVerticalPx + effectiveHeaderPositiveVerticalPx
    val footerBottomPaddingPx = baseVerticalPx + effectiveFooterVerticalPx
    val headerReservePx = (baseReservePx - headerLiftIntoCutoutPx + effectiveHeaderPositiveVerticalPx).coerceAtLeast(0f)
    val footerReservePx = baseReservePx + effectiveFooterVerticalPx

    // Physical distances from window top/bottom edges to the outermost caption text edges.
    // As a negative inset lifts the header into `displayCutout.top`, its physical distance to the
    // top bezel shrinks, so Option A automatically engages top rounded-corner indentation if needed!
    val headerDistanceFromWindowTopPx = (safeTopPx - headerLiftIntoCutoutPx).coerceAtLeast(0f) + headerTopPaddingPx
    val footerDistanceFromWindowBottomPx = safeBottomPx + footerBottomPaddingPx

    fun resolveHorizontalPaddingForCorner(
        cornerRadiusPx: Float,
        distanceFromHorizontalEdgePx: Float,
        alreadyAppliedSideInsetPx: Float,
        manualHorizontalPx: Float,
    ): Float {
        val cornerClearanceFromContentEdgePx = if (autoAvoidCorners) {
            val requiredFromWindowEdgePx = computeCornerHorizontalClearanceFromWindowEdgePx(
                cornerRadiusPx = cornerRadiusPx,
                distanceFromHorizontalEdgePx = distanceFromHorizontalEdgePx,
                breathingPx = breathingPx,
            )
            (requiredFromWindowEdgePx - alreadyAppliedSideInsetPx).coerceAtLeast(0f)
        } else {
            0f
        }
        return maxOf(baseHorizontalPx, cornerClearanceFromContentEdgePx) + manualHorizontalPx
    }

    val rawHeaderLeftPx = resolveHorizontalPaddingForCorner(
        cornerRadiusPx = cornerRadiiPx.topLeftPx,
        distanceFromHorizontalEdgePx = headerDistanceFromWindowTopPx,
        alreadyAppliedSideInsetPx = safeLeftPx,
        manualHorizontalPx = requestedHeaderHorizontalPx,
    )
    val rawHeaderRightPx = resolveHorizontalPaddingForCorner(
        cornerRadiusPx = cornerRadiiPx.topRightPx,
        distanceFromHorizontalEdgePx = headerDistanceFromWindowTopPx,
        alreadyAppliedSideInsetPx = safeRightPx,
        manualHorizontalPx = requestedHeaderHorizontalPx,
    )
    val rawFooterLeftPx = resolveHorizontalPaddingForCorner(
        cornerRadiusPx = cornerRadiiPx.bottomLeftPx,
        distanceFromHorizontalEdgePx = footerDistanceFromWindowBottomPx,
        alreadyAppliedSideInsetPx = safeLeftPx,
        manualHorizontalPx = requestedFooterHorizontalPx,
    )
    val rawFooterRightPx = resolveHorizontalPaddingForCorner(
        cornerRadiusPx = cornerRadiiPx.bottomRightPx,
        distanceFromHorizontalEdgePx = footerDistanceFromWindowBottomPx,
        alreadyAppliedSideInsetPx = safeRightPx,
        manualHorizontalPx = requestedFooterHorizontalPx,
    )

    val (headerLeftPx, headerRightPx) = clampHorizontalPairToViewport(
        leftPx = rawHeaderLeftPx,
        rightPx = rawHeaderRightPx,
        viewportWidthPx = viewportWidthPx,
        minCaptionContentWidthPx = READER_CAPTION_MIN_CONTENT_WIDTH_DP.toPx(),
    )
    val (footerLeftPx, footerRightPx) = clampHorizontalPairToViewport(
        leftPx = rawFooterLeftPx,
        rightPx = rawFooterRightPx,
        viewportWidthPx = viewportWidthPx,
        minCaptionContentWidthPx = READER_CAPTION_MIN_CONTENT_WIDTH_DP.toPx(),
    )

    val isRtl = layoutDirection == LayoutDirection.Rtl
    val headerStartPx = if (isRtl) headerRightPx else headerLeftPx
    val headerEndPx = if (isRtl) headerLeftPx else headerRightPx
    val footerStartPx = if (isRtl) footerRightPx else footerLeftPx
    val footerEndPx = if (isRtl) footerLeftPx else footerRightPx

    ResolvedReaderCaptionGeometry(
        headerStartPaddingDp = headerStartPx.toDp(),
        headerEndPaddingDp = headerEndPx.toDp(),
        headerTopPaddingDp = headerTopPaddingPx.toDp(),
        headerBottomPaddingDp = baseVerticalPx.toDp(),
        headerLiftIntoCutoutDp = headerLiftIntoCutoutPx.toDp(),
        footerStartPaddingDp = footerStartPx.toDp(),
        footerEndPaddingDp = footerEndPx.toDp(),
        footerTopPaddingDp = baseVerticalPx.toDp(),
        footerBottomPaddingDp = footerBottomPaddingPx.toDp(),
        headerEdgeReservePx = headerReservePx,
        footerEdgeReservePx = footerReservePx,
    )
}

private fun clampHorizontalPairToViewport(
    leftPx: Float,
    rightPx: Float,
    viewportWidthPx: Int,
    minCaptionContentWidthPx: Float,
): Pair<Float, Float> {
    if (viewportWidthPx <= 0) return leftPx to rightPx
    val width = viewportWidthPx.toFloat()
    val effectiveMinContentWidth = minOf(minCaptionContentWidthPx, width * 0.5f)
    val maxCombined = (width - effectiveMinContentWidth).coerceAtLeast(0f)
    val combined = leftPx + rightPx
    if (combined <= maxCombined || combined <= 0f) {
        return leftPx to rightPx
    }
    val scale = maxCombined / combined
    return (leftPx * scale) to (rightPx * scale)
}

private fun sanitizeNonNegativePx(value: Float): Float =
    if (value.isFinite() && value > 0f) value else 0f

/** Formats an integer dp offset with explicit sign (`+6`, `0`, `-16`) — never producing `+-16`. */
internal fun formatSignedCaptionDp(value: Int): String = when {
    value > 0 -> "+$value"
    else -> value.toString()
}

/**
 * Concise localized summary describing the current reader caption corner-avoidance & per-edge
 * offset state, shared between the in-reader Typography panel and Profile Settings (`Issue #257`).
 */
@Composable
internal fun resolveReaderCaptionLayoutSummaryText(
    config: ReaderCaptionLayoutConfig,
): String {
    val hasHeader = config.hasHeaderOffsets
    val hasFooter = config.hasFooterOffsets
    return when {
        config.autoAvoidCorners && !hasHeader && !hasFooter ->
            stringResource(R.string.reader_caption_layout_summary_auto)
        config.autoAvoidCorners && hasFooter && !hasHeader ->
            stringResource(
                R.string.reader_caption_layout_summary_auto_footer,
                formatSignedCaptionDp(config.footerHorizontalInsetDp),
                formatSignedCaptionDp(config.footerVerticalInsetDp),
            )
        config.autoAvoidCorners && hasHeader && !hasFooter ->
            stringResource(
                R.string.reader_caption_layout_summary_auto_header,
                formatSignedCaptionDp(config.headerHorizontalInsetDp),
                formatSignedCaptionDp(config.headerVerticalInsetDp),
            )
        config.autoAvoidCorners ->
            stringResource(R.string.reader_caption_layout_summary_auto_both)
        !hasHeader && !hasFooter ->
            stringResource(R.string.reader_caption_layout_summary_manual_default)
        hasFooter && !hasHeader ->
            stringResource(
                R.string.reader_caption_layout_summary_manual_footer,
                formatSignedCaptionDp(config.footerHorizontalInsetDp),
                formatSignedCaptionDp(config.footerVerticalInsetDp),
            )
        hasHeader && !hasFooter ->
            stringResource(
                R.string.reader_caption_layout_summary_manual_header,
                formatSignedCaptionDp(config.headerHorizontalInsetDp),
                formatSignedCaptionDp(config.headerVerticalInsetDp),
            )
        else ->
            stringResource(R.string.reader_caption_layout_summary_manual_both)
    }
}
