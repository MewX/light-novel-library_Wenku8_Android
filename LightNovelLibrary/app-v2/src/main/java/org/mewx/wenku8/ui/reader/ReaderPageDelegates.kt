package org.mewx.wenku8.ui.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.waterfall
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.pageLeft
import androidx.compose.ui.semantics.pageRight
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import coil3.BitmapImage
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.media.rememberViewportAwareImageRetryState
import org.mewx.wenku8.data.media.trackImageViewportVisibility
import org.mewx.wenku8.reader.engine.ChapterBlock
import org.mewx.wenku8.reader.engine.ChapterLoadErrorKind
import org.mewx.wenku8.reader.engine.ChapterWindowSlot
import org.mewx.wenku8.reader.engine.ReaderPage
import org.mewx.wenku8.reader.engine.ReaderPageElement
import org.mewx.wenku8.reader.engine.ReaderWindowSnapshot
import org.mewx.wenku8.reader.engine.ReadingAnchor
import org.mewx.wenku8.reader.engine.StaticLayoutPaginator
import org.mewx.wenku8.reader.engine.VirtualPageResolution
import org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.components.animateScrollToItemSafely
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import java.io.File
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

internal val READER_CAPTION_FONT_SIZE = 11.sp
internal val READER_CAPTION_LINE_HEIGHT = 15.sp
internal val READER_CAPTION_HORIZONTAL_PADDING = 16.dp
internal val READER_CAPTION_VERTICAL_PADDING = 4.dp
internal val READER_CAPTION_MIN_RESERVE_DP = 25.dp

/**
 * Compact, single-line running header & footer caption [TextStyle] for reader pages (`Issue #233`).
 *
 * Explicitly overrides `lineHeight` (`15.sp`) and trims excess leading so `11.sp` captions never
 * inherit `MaterialTheme.typography.bodyLarge`'s `26.sp` line height (which previously added ~23px
 * of invisible vertical padding above the header and below the footer).
 */
internal fun resolveReaderCaptionTextStyle(baseStyle: TextStyle): TextStyle =
    baseStyle.copy(
        fontSize = READER_CAPTION_FONT_SIZE,
        lineHeight = READER_CAPTION_LINE_HEIGHT,
        fontWeight = FontWeight.Normal,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
            mode = LineHeightStyle.Mode.Minimum,
        ),
    )

/**
 * Vertical inset (`px`) reserved at the top and bottom of the cutout-safe reader viewport for the
 * running header and footer captions, synchronized 1:1 with [resolveReaderCaptionTextStyle] and
 * [READER_CAPTION_VERTICAL_PADDING] across all display densities and system font scales (including
 * taller CJK fallback glyph metrics around `~1.55x` font size).
 */
internal fun resolveReaderCaptionEdgeReservePx(density: Density): Float = with(density) {
    val captionLineHeightPx = maxOf(
        READER_CAPTION_LINE_HEIGHT.toPx(),
        READER_CAPTION_FONT_SIZE.toPx() * 1.55f,
    )
    maxOf(
        READER_CAPTION_MIN_RESERVE_DP.toPx(),
        captionLineHeightPx + (READER_CAPTION_VERTICAL_PADDING * 2).toPx(),
    )
}

/**
 * Computes Compose `Text` `lineHeight` (`sp`) for flow-layout body paragraphs
 * (`ContinuousScrollReaderDelegate` and Settings Typography Preview) so intra-paragraph vertical
 * pitch matches [StaticLayoutPaginator]'s `fontSizePx * BODY_GLYPH_HEIGHT_FACTOR + lineDistancePx`
 * 1:1 across all densities and font scales (`Issue #233`).
 */
internal fun resolveReaderFlowLineHeightSp(
    fontSizeSp: Int,
    lineDistanceDp: Int,
    density: Density,
): TextUnit = with(density) {
    val safeFontSizePx = fontSizeSp.sp.toPx().coerceAtLeast(8f)
    val baseLineHeightPx = safeFontSizePx * StaticLayoutPaginator.BODY_GLYPH_HEIGHT_FACTOR
    val lineGapPx = lineDistanceDp.coerceAtLeast(0).dp.toPx()
    (baseLineHeightPx + lineGapPx).toSp()
}

/**
 * Resolves flow-layout body paragraph [TextStyle] using [LineHeightStyle.Alignment.Top],
 * [LineHeightStyle.Trim.Both], and [LineHeightStyle.Mode.Minimum] (`Issue #233`):
 * - Trailing `lineDistanceDp` after a paragraph's last line is trimmed off so container
 *   `Arrangement.spacedBy(paragraphDistanceDp.dp)` replaces `lineDistanceDp` instead of stacking
 *   additively on top of it (matching paged mode's `StaticLayoutPaginator`).
 * - `Mode.Minimum` prevents `Mode.Fixed` from injecting extra boundary padding when `lineDistanceDp`
 *   is `0` and natural CJK font metrics exceed `fontSizeSp`.
 */
internal fun resolveReaderFlowBodyTextStyle(
    baseStyle: TextStyle,
    fontSizeSp: Int,
    lineDistanceDp: Int,
    density: Density,
    justifyText: Boolean = Wenku8UserPreferences.DEFAULT_READER_TEXT_JUSTIFY_ENABLED,
): TextStyle = baseStyle.copy(
    fontSize = fontSizeSp.sp,
    lineHeight = resolveReaderFlowLineHeightSp(
        fontSizeSp = fontSizeSp,
        lineDistanceDp = lineDistanceDp,
        density = density,
    ),
    textAlign = if (justifyText) TextAlign.Justify else TextAlign.Start,
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Top,
        trim = LineHeightStyle.Trim.Both,
        mode = LineHeightStyle.Mode.Minimum,
    ),
)

/**
 * Resolves flow-layout chapter heading [TextStyle] so large reader font sizes (`fontSizeSp + 4`)
 * never inherit `MaterialTheme.typography.bodyLarge`'s `26.sp` `lineHeight`.
 */
internal fun resolveReaderFlowTitleTextStyle(
    baseStyle: TextStyle,
    fontSizeSp: Int,
): TextStyle {
    val titleSizeSp = (fontSizeSp + 4).coerceAtLeast(12)
    return baseStyle.copy(
        fontSize = titleSizeSp.sp,
        lineHeight = (titleSizeSp * StaticLayoutPaginator.TITLE_GLYPH_HEIGHT_FACTOR).sp,
        fontWeight = FontWeight.Bold,
        lineHeightStyle = LineHeightStyle(
            alignment = LineHeightStyle.Alignment.Center,
            trim = LineHeightStyle.Trim.Both,
            mode = LineHeightStyle.Mode.Minimum,
        ),
    )
}

/**
 * Resolves `LazyColumn` content padding for `CONTINUOUS_SCROLL` (`上下卷轴`), honoring
 * `pageEdgeDistanceDp` all the way down to `0.dp` (matching paged mode) while reserving
 * [captionEdgeReserveDp] at the top and bottom for the running header and footer captions.
 *
 * When [maxContainerWidthDp] is specified, horizontal padding is defensively clamped so wide
 * tablet margins (up to `96dp`) never collapse prose below ~3 glyphs on narrow split-screen panes
 * or folded cover screens (`Issue #195`).
 */
internal fun resolveContinuousScrollContentPadding(
    pageEdgeDistanceDp: Int,
    captionEdgeReserveDp: Dp,
    fontSizeSp: Int = 18,
    maxContainerWidthDp: Dp = Dp.Unspecified,
    footerCaptionEdgeReserveDp: Dp = captionEdgeReserveDp,
): PaddingValues {
    val requestedEdgeDp = pageEdgeDistanceDp.coerceAtLeast(0).dp
    val horizontalEdgeDp = if (maxContainerWidthDp != Dp.Unspecified) {
        val minContentWidthDp = maxOf(64.dp, (fontSizeSp.coerceAtLeast(8) * 3).dp)
        val maxSafeHorizontalEdgeDp = ((maxContainerWidthDp - minContentWidthDp) * 0.5f).coerceAtLeast(0.dp)
        minOf(requestedEdgeDp, maxSafeHorizontalEdgeDp)
    } else {
        requestedEdgeDp
    }
    val topVerticalEdgeDp = captionEdgeReserveDp + requestedEdgeDp
    val bottomVerticalEdgeDp = footerCaptionEdgeReserveDp + requestedEdgeDp
    return PaddingValues(
        start = horizontalEdgeDp,
        end = horizontalEdgeDp,
        top = topVerticalEdgeDp,
        bottom = bottomVerticalEdgeDp,
    )
}

/**
 * Resolves edge-to-edge `LazyColumn` `contentPadding` exclusively for `CONTINUOUS_SCROLL`
 * (`上下卷轴`, `Issue #291`):
 * - In fullscreen vertical scroll, the `LazyColumn` itself spans the full physical height
 *   (`0..screenHeight`, including punch-hole/cutout bands) with no persistent header/footer banners.
 * - Safe top/bottom insets (e.g. `displayCutout.top`), physical large rounded-corner vertical
 *   clearances (`API 31+` G2 arc), and user `pageEdgeDistanceDp` live inside `contentPadding` so
 *   chapter start, chapter end, restored reading anchors, and programmatic jumps always frame
 *   prose cleanly inside the unobstructed visible region while active scrolling flows naturally
 *   across the entire vertical screen.
 * - Horizontal insets (`displayCutout ∪ waterfall`) are applied by the outer container so prose
 *   never collides with landscape cutouts or steep curved side flanks.
 */
internal fun resolveContinuousScrollEdgeToEdgeContentPadding(
    pageEdgeDistanceDp: Int,
    density: Density,
    remainingTopSafeInsetPx: Int = 0,
    remainingBottomSafeInsetPx: Int = 0,
    outerLeftSafeInsetPx: Int = 0,
    outerRightSafeInsetPx: Int = 0,
    outerTopSafeInsetPx: Int = 0,
    outerBottomSafeInsetPx: Int = 0,
    containerWidthDp: Dp = Dp.Unspecified,
    maxReadableWidthDp: Dp = Dp.Unspecified,
    cornerRadiiPx: ReaderDisplayCornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
    fontSizeSp: Int = 18,
): PaddingValues = with(density) {
    val requestedEdgeDp = pageEdgeDistanceDp.coerceAtLeast(0).dp
    val effectiveListWidthDp = when {
        containerWidthDp != Dp.Unspecified && maxReadableWidthDp != Dp.Unspecified ->
            minOf(containerWidthDp, maxReadableWidthDp)
        containerWidthDp != Dp.Unspecified -> containerWidthDp
        else -> Dp.Unspecified
    }
    val horizontalEdgeDp = if (effectiveListWidthDp != Dp.Unspecified) {
        val minContentWidthDp = maxOf(64.dp, (fontSizeSp.coerceAtLeast(8) * 3).dp)
        val maxSafeHorizontalEdgeDp = ((effectiveListWidthDp - minContentWidthDp) * 0.5f).coerceAtLeast(0.dp)
        minOf(requestedEdgeDp, maxSafeHorizontalEdgeDp)
    } else {
        requestedEdgeDp
    }

    val centeringSideMarginDp = if (
        containerWidthDp != Dp.Unspecified &&
        maxReadableWidthDp != Dp.Unspecified &&
        containerWidthDp > maxReadableWidthDp
    ) {
        (containerWidthDp - maxReadableWidthDp) * 0.5f
    } else {
        0.dp
    }

    val horizontalEdgePx = horizontalEdgeDp.toPx()
    val centeringSideMarginPx = centeringSideMarginDp.toPx()
    val proseLeftFromWindowEdgePx =
        outerLeftSafeInsetPx.coerceAtLeast(0).toFloat() + centeringSideMarginPx + horizontalEdgePx
    val proseRightFromWindowEdgePx =
        outerRightSafeInsetPx.coerceAtLeast(0).toFloat() + centeringSideMarginPx + horizontalEdgePx

    val topCornerClearancePx = (
        maxOf(
            computeCornerVerticalClearanceFromWindowEdgePx(
                cornerRadiusPx = cornerRadiiPx.topLeftPx,
                distanceFromVerticalEdgePx = proseLeftFromWindowEdgePx,
            ),
            computeCornerVerticalClearanceFromWindowEdgePx(
                cornerRadiusPx = cornerRadiiPx.topRightPx,
                distanceFromVerticalEdgePx = proseRightFromWindowEdgePx,
            ),
        ) - outerTopSafeInsetPx.coerceAtLeast(0).toFloat()
        ).coerceAtLeast(0f)

    val bottomCornerClearancePx = (
        maxOf(
            computeCornerVerticalClearanceFromWindowEdgePx(
                cornerRadiusPx = cornerRadiiPx.bottomLeftPx,
                distanceFromVerticalEdgePx = proseLeftFromWindowEdgePx,
            ),
            computeCornerVerticalClearanceFromWindowEdgePx(
                cornerRadiusPx = cornerRadiiPx.bottomRightPx,
                distanceFromVerticalEdgePx = proseRightFromWindowEdgePx,
            ),
        ) - outerBottomSafeInsetPx.coerceAtLeast(0).toFloat()
        ).coerceAtLeast(0f)

    val topSafeDp = maxOf(
        remainingTopSafeInsetPx.coerceAtLeast(0).toFloat(),
        topCornerClearancePx,
    ).toDp()
    val bottomSafeDp = maxOf(
        remainingBottomSafeInsetPx.coerceAtLeast(0).toFloat(),
        bottomCornerClearancePx,
    ).toDp()

    PaddingValues(
        start = horizontalEdgeDp,
        end = horizontalEdgeDp,
        top = topSafeDp + requestedEdgeDp,
        bottom = bottomSafeDp + requestedEdgeDp,
    )
}

/**
 * Resolves the centered maximum column width for `CONTINUOUS_SCROLL` (`上下卷轴`).
 *
 * Preserves `680.dp` for standard reading sizes (`<= 30 sp`), and expands smoothly up to
 * `1080.dp` when large tablet font sizes (`32–72 sp`) and wide margins are active so prose
 * isn't squeezed into a narrow column on 10–14.6" tablets (`Issue #195`).
 */
internal fun resolveContinuousScrollMaxReadableWidthDp(
    fontSizeSp: Int,
    pageEdgeDistanceDp: Int,
): Dp {
    val safeFont = fontSizeSp.coerceAtLeast(8)
    val safeEdge = pageEdgeDistanceDp.coerceAtLeast(0)
    val targetWidthDp = (safeFont * 22 + safeEdge * 2).dp
    return targetWidthDp.coerceIn(
        CONTINUOUS_SCROLL_MAX_READABLE_WIDTH_DP,
        CONTINUOUS_SCROLL_LARGE_FONT_MAX_READABLE_WIDTH_DP,
    )
}

/**
 * Injectable wall-clock provider for deterministic unit testing of [rememberSystemClockText].
 */
val LocalReaderClockMillisProvider = staticCompositionLocalOf<() -> Long> {
    { System.currentTimeMillis() }
}

internal fun formatReaderClockMillis(epochMillis: Long): String {
    val calendar = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val minute = calendar.get(Calendar.MINUTE)
    return buildString(5) {
        if (hour < 10) append('0')
        append(hour)
        append(':')
        if (minute < 10) append('0')
        append(minute)
    }
}

/**
 * Live-updating system clock text (`HH:mm`) that automatically refreshes on
 * [Intent.ACTION_TIME_TICK], [Intent.ACTION_TIME_CHANGED], [Intent.ACTION_TIMEZONE_CHANGED],
 * and whenever the host lifecycle enters `STARTED` (including returning from background),
 * while unregistering its receiver on `ON_STOP` so background processes never receive
 * every-minute `ACTION_TIME_TICK` broadcasts.
 */
@Composable
fun rememberSystemClockText(): String {
    val context = LocalContext.current
    val clockProvider = LocalReaderClockMillisProvider.current
    var clockText by remember(clockProvider) {
        mutableStateOf(formatReaderClockMillis(clockProvider()))
    }

    LifecycleStartEffect(context, clockProvider) {
        val refreshClock = {
            clockText = formatReaderClockMillis(clockProvider())
        }
        refreshClock()

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                refreshClock()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        onStopOrDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    return clockText
}

/**
 * Unified paragraph & character-span highlight state shared across all 6 page-turn modes:
 * - [ttsCid] / [ttsBlockIndex]: active paragraph currently spoken (or paused) in TTS read-aloud.
 * - [focalCid] / [focalBlockIndex] / [focalStartChar] / [focalEndCharExclusive]: matched keyword or
 *   bookmarked anchor highlighted upon jumping from In-Book Search or Bookmarks.
 */
data class ReaderContentHighlight(
    val ttsCid: Int = 0,
    val ttsBlockIndex: Int = -1,
    val ttsStartChar: Int = -1,
    val ttsEndCharExclusive: Int = -1,
    val focalCid: Int = 0,
    val focalBlockIndex: Int = -1,
    val focalStartChar: Int = -1,
    val focalEndCharExclusive: Int = -1,
)

/**
 * Imperative scroll jump command for `CONTINUOUS_SCROLL` (`上下卷轴`) mode so scrubber drags,
 * in-chapter search jumps, bookmark jumps, undo restores, volume keys, and TTS auto-follow scroll
 * the `LazyColumn` deterministically within the same chapter.
 */
data class ContinuousScrollJumpCommand(
    val revision: Long,
    val cid: Int,
    val paragraphIndex: Int,
    val animated: Boolean = false,
)

/**
 * Pure geometry specification for the drop shadow cast by the sliding upper page onto the revealed
 * lower page in [ReaderPageTurnMode.COVER_SLIDE] (`覆盖翻页`).
 */
data class CoverSlideShadowSpec(
    val startX: Float,
    val widthPx: Float,
    val startAlpha: Float,
)

/**
 * Computes the horizontal drop-shadow placement on the pinned underlying page (`pageOffset` in
 * `(-1f, 0f)`) during a `COVER_SLIDE` transition.
 *
 * When turning forward from Page `k` to Page `k + 1` with left-swipe progress `p` in `(0f, 1f)`:
 * - Page `k` slides left so its right edge sits at `(1f - p) * viewportWidthPx` (moving **right to left**).
 * - Page `k + 1` has `pageOffset = p - 1f` and is pinned at `x = 0f`.
 * - Therefore Page `k`'s right edge in Page `k + 1`'s coordinates is `-pageOffset * viewportWidthPx`,
 *   NOT `(1f + pageOffset) * viewportWidthPx`!
 */
internal fun computeCoverSlideShadowSpec(
    pageOffset: Float,
    viewportWidthPx: Float,
    shadowWidthPx: Float,
): CoverSlideShadowSpec? {
    if (viewportWidthPx <= 0f || shadowWidthPx <= 0f) return null
    if (pageOffset >= -0.001f || pageOffset <= -0.999f) return null
    val upperPageRightEdgeX = (-pageOffset * viewportWidthPx).coerceIn(0f, viewportWidthPx)
    val clampedWidth = shadowWidthPx.coerceAtMost(viewportWidthPx - upperPageRightEdgeX)
    if (clampedWidth <= 0.5f) return null
    val remainingFraction = (-pageOffset).coerceIn(0f, 1f)
    val fadeNearExit = (remainingFraction * 4f).coerceIn(0f, 1f)
    val alpha = (0.28f * fadeNearExit).coerceIn(0f, 0.28f)
    return CoverSlideShadowSpec(
        startX = upperPageRightEdgeX,
        widthPx = clampedWidth,
        startAlpha = alpha,
    )
}

/**
 * Horizontal clip interval `[leftX, rightX]` (in page-local pixels) for the revealed portion of a
 * pinned underlying page in overlapping page-turn modes ([ReaderPageTurnMode.COVER_SLIDE] and
 * [ReaderPageTurnMode.SIMULATION_CURL]).
 */
data class PageTransitionClipBounds(
    val leftX: Float,
    val rightX: Float,
)

/**
 * Computes the revealed right-hand clip region for a pinned underlying incoming page
 * (`pageOffset` in `(-0.999f, -0.001f)`) during a [ReaderPageTurnMode.COVER_SLIDE] or
 * [ReaderPageTurnMode.SIMULATION_CURL] transition.
 *
 * Clipping the underlying page strictly to `[upperPageRightEdgeX, viewportWidthPx]` ensures the
 * upper and lower pages occupy disjoint horizontal partitions and can never bleed through or
 * overlap each other even when the upper page has a transparent canvas over a custom day wallpaper.
 */
internal fun computeLowerPageRevealClip(
    pageOffset: Float,
    viewportWidthPx: Float,
): PageTransitionClipBounds? {
    if (viewportWidthPx <= 0f) return null
    if (pageOffset >= -0.001f || pageOffset <= -0.999f) return null
    val revealLeftX = (-pageOffset * viewportWidthPx).coerceIn(0f, viewportWidthPx)
    return PageTransitionClipBounds(
        leftX = revealLeftX,
        rightX = viewportWidthPx,
    )
}

/**
 * Layer role for a dual-column book spread participating in a center-spine hinged leaf-flip
 * transition ([ReaderPageTurnMode.SIMULATION_CURL] when dual-column spreads are active).
 *
 * For every transition progress `p` in `(0, 1)` between Spread `k` (`pageOffset = p`) and
 * Spread `k + 1` (`pageOffset = p - 1`), the two spreads occupy strictly disjoint horizontal
 * partitions `[0, leafOuterEdgeX]` and `[leafOuterEdgeX, viewportWidthPx]`, guaranteeing zero
 * midpoint flicker and zero bleed-through over custom day wallpapers.
 */
internal enum class DualColumnFlipLayerRole {
    /** Spread is settled (`|pageOffset| <= 0.001f`) — render full spread normally. */
    SETTLED,
    /** Spread is off-stage (`|pageOffset| >= 0.999f`) — skip drawing. */
    OFF_STAGE,
    /**
     * Lower-index spread in first half (`pageOffset` in `(0.001f, 0.5f]`):
     * static left half `[0, spineX]` + hinged right leaf `[spineX, width]` folding toward `spineX`.
     */
    STATIC_LEFT_WITH_FOLDING_RIGHT_LEAF,
    /**
     * Higher-index spread in first half (`pageOffset` in `(-0.999f, -0.5f]`):
     * revealed right region `[leafOuterEdgeX, width]` underneath the lifting right leaf, with cast shadow.
     */
    REVEALED_RIGHT_UNDERNEATH,
    /**
     * Lower-index spread in second half (`pageOffset` in `(0.5f, 0.999f)`):
     * remaining left region `[0, leafOuterEdgeX]` underneath the unfolding left leaf, with cast shadow.
     */
    REVEALED_LEFT_UNDERNEATH,
    /**
     * Higher-index spread in second half (`pageOffset` in `(-0.5f, -0.001f)`):
     * static right half `[spineX, width]` + hinged left leaf `[0, spineX]` unfolding outward from `spineX`.
     */
    STATIC_RIGHT_WITH_UNFOLDING_LEFT_LEAF,
}

/**
 * Pure, unit-testable frame geometry for a center-spine hinged leaf flip in dual-column
 * [ReaderPageTurnMode.SIMULATION_CURL].
 */
internal data class DualColumnBookFlipSpec(
    val role: DualColumnFlipLayerRole,
    val spineX: Float,
    val flatClipLeftX: Float = 0f,
    val flatClipRightX: Float = 0f,
    val leafScaleX: Float = 0f,
    val leafOuterEdgeX: Float = 0f,
    val leafShadeAlpha: Float = 0f,
    val castShadowLeftX: Float = 0f,
    val castShadowRightX: Float = 0f,
    val castShadowAlpha: Float = 0f,
    val castShadowFadesRight: Boolean = true,
)

/**
 * Computes the exact center-spine hinged leaf-flip geometry for a dual-column spread at
 * [pageOffset] (`(currentPage - virtualPageIndex) + currentPageOffsetFraction`).
 *
 * Works symmetrically for forward flips (`k -> k + 1`), backward flips (`k + 1 -> k`), and
 * mid-drag reversals, and honors asymmetric foldable hinge coordinates via [spineCenterXPx].
 */
internal fun computeDualColumnBookFlipSpec(
    pageOffset: Float,
    viewportWidthPx: Float,
    spineCenterXPx: Float,
): DualColumnBookFlipSpec {
    if (viewportWidthPx <= 0f || abs(pageOffset) >= 0.999f) {
        return DualColumnBookFlipSpec(
            role = DualColumnFlipLayerRole.OFF_STAGE,
            spineX = 0f,
        )
    }
    val spineX = spineCenterXPx.coerceIn(1f, (viewportWidthPx - 1f).coerceAtLeast(1f))
    if (abs(pageOffset) <= 0.001f) {
        return DualColumnBookFlipSpec(
            role = DualColumnFlipLayerRole.SETTLED,
            spineX = spineX,
            flatClipLeftX = 0f,
            flatClipRightX = viewportWidthPx,
        )
    }

    val leftHalfWidth = spineX.coerceAtLeast(1f)
    val rightHalfWidth = (viewportWidthPx - spineX).coerceAtLeast(1f)

    return when {
        // First half, lower-index spread k (`pageOffset` in `(0.001f, 0.5f]`):
        // left page stays flat (receiving a smooth ambient spine shadow as the leaf rises toward 90°);
        // right leaf lifts from flat (0°) to vertical at spine (90°).
        pageOffset > 0.001f && pageOffset <= 0.5f -> {
            val t = (pageOffset * 2f).coerceIn(0f, 1f)
            val theta = t * (PI / 2.0)
            val leafScaleX = cos(theta).toFloat().coerceIn(0f, 1f)
            val lift = (1f - leafScaleX * leafScaleX).coerceIn(0f, 1f)
            val outerEdgeX = (spineX + rightHalfWidth * leafScaleX).coerceIn(spineX, viewportWidthPx)
            val leafShadeAlpha = ((1f - leafScaleX) * DUAL_FLIP_MAX_LEAF_SHADE_ALPHA)
                .coerceIn(0f, DUAL_FLIP_MAX_LEAF_SHADE_ALPHA)
            val staticShadowWidth = (leftHalfWidth * DUAL_FLIP_MAX_CAST_SHADOW_WIDTH_FRACTION * lift)
                .coerceAtMost(leftHalfWidth)
            val staticShadowAlpha = (DUAL_FLIP_MAX_CAST_SHADOW_ALPHA * lift * lift)
                .coerceIn(0f, DUAL_FLIP_MAX_CAST_SHADOW_ALPHA)
            DualColumnBookFlipSpec(
                role = DualColumnFlipLayerRole.STATIC_LEFT_WITH_FOLDING_RIGHT_LEAF,
                spineX = spineX,
                flatClipLeftX = 0f,
                flatClipRightX = spineX,
                leafScaleX = leafScaleX,
                leafOuterEdgeX = outerEdgeX,
                leafShadeAlpha = leafShadeAlpha,
                castShadowLeftX = (spineX - staticShadowWidth).coerceAtLeast(0f),
                castShadowRightX = spineX,
                castShadowAlpha = staticShadowAlpha,
                castShadowFadesRight = false,
            )
        }

        // First half, higher-index spread k + 1 (`pageOffset` in `(-0.999f, -0.5f]`):
        // right page revealed strictly in `[outerEdgeX, width]` with continuous cast shadow.
        pageOffset <= -0.5f -> {
            val p = (1f + pageOffset).coerceIn(0f, 0.5f)
            val t = (p * 2f).coerceIn(0f, 1f)
            val theta = t * (PI / 2.0)
            val leafScaleX = cos(theta).toFloat().coerceIn(0f, 1f)
            val sinTheta = sin(theta).toFloat().coerceIn(0f, 1f)
            val lift = (1f - leafScaleX * leafScaleX).coerceIn(0f, 1f)
            val outerEdgeX = (spineX + rightHalfWidth * leafScaleX).coerceIn(spineX, viewportWidthPx)
            val remainingRight = (viewportWidthPx - outerEdgeX).coerceAtLeast(0f)
            val rawShadowWidth = rightHalfWidth * DUAL_FLIP_MAX_CAST_SHADOW_WIDTH_FRACTION * sinTheta
            val shadowWidth = rawShadowWidth.coerceAtMost(remainingRight)
            val castShadowAlpha = (DUAL_FLIP_MAX_CAST_SHADOW_ALPHA * lift)
                .coerceIn(0f, DUAL_FLIP_MAX_CAST_SHADOW_ALPHA)
            DualColumnBookFlipSpec(
                role = DualColumnFlipLayerRole.REVEALED_RIGHT_UNDERNEATH,
                spineX = spineX,
                flatClipLeftX = outerEdgeX,
                flatClipRightX = viewportWidthPx,
                leafScaleX = leafScaleX,
                leafOuterEdgeX = outerEdgeX,
                castShadowLeftX = outerEdgeX,
                castShadowRightX = (outerEdgeX + shadowWidth).coerceAtMost(viewportWidthPx),
                castShadowAlpha = castShadowAlpha,
                castShadowFadesRight = true,
            )
        }

        // Second half, lower-index spread k (`pageOffset` in `(0.5f, 0.999f)`):
        // left page progressively covered by k + 1's unfolding left leaf; clipped to `[0, outerEdgeX]`.
        pageOffset > 0.5f -> {
            val u = ((pageOffset - 0.5f) * 2f).coerceIn(0f, 1f)
            val angle = u * (PI / 2.0)
            val leafScaleX = sin(angle).toFloat().coerceIn(0f, 1f)
            val sinFromFlat = cos(angle).toFloat().coerceIn(0f, 1f)
            val lift = (1f - leafScaleX * leafScaleX).coerceIn(0f, 1f)
            val outerEdgeX = (spineX - leftHalfWidth * leafScaleX).coerceIn(0f, spineX)
            val rawShadowWidth = leftHalfWidth * DUAL_FLIP_MAX_CAST_SHADOW_WIDTH_FRACTION * sinFromFlat
            val shadowWidth = rawShadowWidth.coerceAtMost(outerEdgeX.coerceAtLeast(0f))
            val castShadowAlpha = (DUAL_FLIP_MAX_CAST_SHADOW_ALPHA * lift)
                .coerceIn(0f, DUAL_FLIP_MAX_CAST_SHADOW_ALPHA)
            DualColumnBookFlipSpec(
                role = DualColumnFlipLayerRole.REVEALED_LEFT_UNDERNEATH,
                spineX = spineX,
                flatClipLeftX = 0f,
                flatClipRightX = outerEdgeX,
                leafScaleX = leafScaleX,
                leafOuterEdgeX = outerEdgeX,
                castShadowLeftX = (outerEdgeX - shadowWidth).coerceAtLeast(0f),
                castShadowRightX = outerEdgeX,
                castShadowAlpha = castShadowAlpha,
                castShadowFadesRight = false,
            )
        }

        // Second half, higher-index spread k + 1 (`pageOffset` in `(-0.5f, -0.001f)`):
        // right page stays flat (with spine ambient shadow seamlessly decaying from midpoint to 0);
        // left leaf unfolds outward from vertical at spine (90°) to flat (0°).
        else -> {
            val u = (1f + pageOffset * 2f).coerceIn(0f, 1f)
            val angle = u * (PI / 2.0)
            val leafScaleX = sin(angle).toFloat().coerceIn(0f, 1f)
            val lift = (1f - leafScaleX * leafScaleX).coerceIn(0f, 1f)
            val outerEdgeX = (spineX - leftHalfWidth * leafScaleX).coerceIn(0f, spineX)
            val leafShadeAlpha = ((1f - leafScaleX) * DUAL_FLIP_MAX_LEAF_SHADE_ALPHA)
                .coerceIn(0f, DUAL_FLIP_MAX_LEAF_SHADE_ALPHA)
            val staticShadowWidth = (rightHalfWidth * DUAL_FLIP_MAX_CAST_SHADOW_WIDTH_FRACTION * lift)
                .coerceAtMost(rightHalfWidth)
            val staticShadowAlpha = (DUAL_FLIP_MAX_CAST_SHADOW_ALPHA * lift * lift)
                .coerceIn(0f, DUAL_FLIP_MAX_CAST_SHADOW_ALPHA)
            DualColumnBookFlipSpec(
                role = DualColumnFlipLayerRole.STATIC_RIGHT_WITH_UNFOLDING_LEFT_LEAF,
                spineX = spineX,
                flatClipLeftX = spineX,
                flatClipRightX = viewportWidthPx,
                leafScaleX = leafScaleX,
                leafOuterEdgeX = outerEdgeX,
                leafShadeAlpha = leafShadeAlpha,
                castShadowLeftX = spineX,
                castShadowRightX = (spineX + staticShadowWidth).coerceAtMost(viewportWidthPx),
                castShadowAlpha = staticShadowAlpha,
                castShadowFadesRight = true,
            )
        }
    }
}

private const val DUAL_FLIP_MAX_LEAF_SHADE_ALPHA = 0.22f
private const val DUAL_FLIP_MAX_CAST_SHADOW_ALPHA = 0.24f
private const val DUAL_FLIP_MAX_CAST_SHADOW_WIDTH_FRACTION = 0.18f

private val EINK_INSTANT_MAX_TURN_DISTANCE = 96.dp
private val EINK_INSTANT_MIN_FLING_VELOCITY = 400.dp

internal fun resolveInstantPageSwipe(
    displacementX: Float,
    velocityX: Float,
    viewportWidth: Float,
    touchSlop: Float,
    maxTurnDistance: Float,
    minFlingVelocity: Float,
    reverseDirection: Boolean,
): Int {
    if (!displacementX.isFinite()) return 0
    val distance = abs(displacementX)
    if (distance <= touchSlop) return 0

    val safeVelocityX = if (velocityX.isFinite()) velocityX else 0f
    val isFling = abs(safeVelocityX) >= minFlingVelocity
    if (isFling && (safeVelocityX < 0f) != (displacementX < 0f)) return 0

    val turnDistance = minOf(viewportWidth * 0.25f, maxTurnDistance).coerceAtLeast(touchSlop * 2f)
    if (!isFling && distance < turnDistance) return 0
    return if ((displacementX < 0f) != reverseDirection) 1 else -1
}

/**
 * Estimates horizontal release velocity (`px/s`) when a gesture crosses `touchSlop` for the first
 * time on the `UP` frame itself (where `VelocityTracker` may omit the `UP` position).
 *
 * Uses total elapsed time from `down` and returns `0f` when `elapsedMs <= 0L` so a slow sub-slop
 * drift followed by a `0–2ms` lift-off jitter cannot fabricate an artificial fling velocity.
 */
internal fun resolveReleaseCrossingVelocityX(
    displacementX: Float,
    elapsedMs: Long,
    maxVelocity: Float,
): Float {
    if (!displacementX.isFinite() || elapsedMs <= 0L || !maxVelocity.isFinite() || maxVelocity <= 0f) {
        return 0f
    }
    return (displacementX * 1000f / elapsedMs).coerceIn(-maxVelocity, maxVelocity)
}

/**
 * Tap actions emitted by the 3x3 reader tap-zone matrix (`10-next-gen-reader-engine-architecture.md` §6).
 */
enum class ReaderTapZoneAction {
    PREV_PAGE,
    NEXT_PAGE,
    TOGGLE_HUD,
}

/**
 * Resolved ink & paper colors + optional custom font / custom background file for the reader canvas.
 */
data class ReaderVisualPalette(
    val backgroundColor: Color,
    val primaryInkColor: Color,
    val secondaryInkColor: Color,
    val isDarkPalette: Boolean,
    val isEinkMonochrome: Boolean,
    val customDayBackgroundFile: File?,
    val customTypeface: Typeface?,
    val useSimulatedParchmentTexture: Boolean = false,
    val customBackgroundScrimColor: Color = backgroundColor,
    val customBackgroundScrimAlpha: Float = ReaderBackgroundScrimLevel.SOFT.scrimAlpha,
    val customBackgroundCacheKey: String = "",
) {
    /** Alias clarifying that custom background images work on both light and dark canvases (`#122`). */
    val customBackgroundFile: File?
        get() = customDayBackgroundFile
    val ttsParagraphBgColor: Color
        get() = when {
            isEinkMonochrome -> Color(0xFFEAEAEA)
            isDarkPalette -> Color(0xFF4F8BFF).copy(alpha = 0.20f)
            else -> Color(0xFF1E64B4).copy(alpha = 0.11f)
        }

    val ttsSentenceBgColor: Color
        get() = when {
            isEinkMonochrome -> Color(0xFFD0D0D0)
            isDarkPalette -> Color(0xFF4F8BFF).copy(alpha = 0.44f)
            else -> Color(0xFF1E64B4).copy(alpha = 0.28f)
        }

    val ttsAccentBarColor: Color
        get() = when {
            isEinkMonochrome -> Color(0xFF111111)
            isDarkPalette -> Color(0xFF82B1FF)
            else -> Color(0xFF1E64B4)
        }

    val focalParagraphBgColor: Color
        get() = when {
            isEinkMonochrome -> Color(0xFFF2F2F2)
            isDarkPalette -> Color(0xFFFFB74D).copy(alpha = 0.14f)
            else -> Color(0xFFFFB300).copy(alpha = 0.14f)
        }

    val focalKeywordBgColor: Color
        get() = when {
            isEinkMonochrome -> Color(0xFFD6D6D6)
            isDarkPalette -> Color(0xFFFFB300).copy(alpha = 0.44f)
            else -> Color(0xFFFFD54F).copy(alpha = 0.72f)
        }

    val focalAccentBarColor: Color
        get() = when {
            isEinkMonochrome -> Color(0xFF111111)
            isDarkPalette -> Color(0xFFFFCA28)
            else -> Color(0xFFE65100)
        }
}

/**
 * Cached app-v1 simulated parchment paper textures reused for [ReaderPaperPreset.PARCHMENT]:
 * - [tileShaderBrush]: tiled warm paper grain (`reader_bg_yellow1` / `yellow2` / `yellow3`),
 *   scaled by display density so the 200px nodpi tile matches app-v1's `200.dp` paper grain scale
 *   without upscaling bitmaps in memory.
 * - [edgeVignetteBitmap]: aged-paper border vignette (`reader_bg_yellow_edge`) with transparent center.
 */
data class ReaderParchmentBackgroundAssets(
    val tileShaderBrush: ShaderBrush,
    val edgeVignetteBitmap: ImageBitmap?,
)

internal object ReaderParchmentAssetCache {
    internal val PARCHMENT_TILE_RES_IDS: IntArray = intArrayOf(
        R.drawable.reader_bg_yellow1,
        R.drawable.reader_bg_yellow2,
        R.drawable.reader_bg_yellow3,
    )

    private val lock = Any()
    private var selectedTileResId: Int? = null
    private var cachedTileBitmap: Bitmap? = null
    private var cachedEdgeBitmap: ImageBitmap? = null
    private var edgeDecodeAttempted: Boolean = false

    fun load(
        context: Context,
        density: Float,
    ): ReaderParchmentBackgroundAssets? {
        val resources = context.applicationContext?.resources ?: context.resources
        val tileBitmap: Bitmap
        val edgeBitmap: ImageBitmap?
        synchronized(lock) {
            val resId = selectedTileResId ?: PARCHMENT_TILE_RES_IDS[
                Random.nextInt(PARCHMENT_TILE_RES_IDS.size),
            ].also { selectedTileResId = it }

            val existingTile = cachedTileBitmap?.takeUnless { it.isRecycled }
            tileBitmap = existingTile ?: runCatching {
                BitmapFactory.decodeResource(resources, resId)
            }.getOrNull()?.also { cachedTileBitmap = it } ?: return null

            if (!edgeDecodeAttempted) {
                edgeDecodeAttempted = true
                // Edge overlay is a soft vignette gradient; inSampleSize=2 keeps smooth edges at 1/4 RAM (~2 MB).
                val edgeOptions = BitmapFactory.Options().apply {
                    inSampleSize = 2
                }
                cachedEdgeBitmap = runCatching {
                    BitmapFactory.decodeResource(
                        resources,
                        R.drawable.reader_bg_yellow_edge,
                        edgeOptions,
                    )?.asImageBitmap()
                }.getOrNull()
            }
            edgeBitmap = cachedEdgeBitmap
        }

        val tileScale = density.coerceIn(1f, 3.5f)
        val shader = BitmapShader(
            tileBitmap,
            Shader.TileMode.REPEAT,
            Shader.TileMode.REPEAT,
        ).apply {
            setLocalMatrix(Matrix().apply { setScale(tileScale, tileScale) })
        }
        return ReaderParchmentBackgroundAssets(
            tileShaderBrush = ShaderBrush(shader),
            edgeVignetteBitmap = edgeBitmap,
        )
    }
}

@Composable
fun rememberReaderParchmentAssets(enabled: Boolean): ReaderParchmentBackgroundAssets? {
    if (!enabled) return null
    val context = LocalContext.current
    val density = LocalDensity.current.density
    return remember(context, density) {
        ReaderParchmentAssetCache.load(context = context, density = density)
    }
}

internal fun DrawScope.drawReaderPaperBackground(
    paperBackground: Color,
    parchmentAssets: ReaderParchmentBackgroundAssets?,
    dualColumnSpineCenterXPx: Float? = null,
) {
    drawRect(color = paperBackground)
    if (parchmentAssets == null) return

    val widthPx = size.width.roundToInt()
    val heightPx = size.height.roundToInt()
    if (widthPx <= 0 || heightPx <= 0) return

    drawRect(brush = parchmentAssets.tileShaderBrush)

    val edgeBitmap = parchmentAssets.edgeVignetteBitmap ?: return
    if (dualColumnSpineCenterXPx != null && widthPx >= 4) {
        val spineX = dualColumnSpineCenterXPx.roundToInt().coerceIn(1, widthPx - 1)
        drawImage(
            image = edgeBitmap,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(spineX, heightPx),
            filterQuality = FilterQuality.Low,
        )
        drawImage(
            image = edgeBitmap,
            dstOffset = IntOffset(spineX, 0),
            dstSize = IntSize(widthPx - spineX, heightPx),
            filterQuality = FilterQuality.Low,
        )
    } else {
        drawImage(
            image = edgeBitmap,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(widthPx, heightPx),
            filterQuality = FilterQuality.Low,
        )
    }
}

/**
 * Pure, unit-testable tap-zone resolver (`10-next-gen-reader-engine-architecture.md` §6):
 * - Single-column 3x3 matrix:
 *   - Top row: `[Prev, Prev, Next]`
 *   - Middle row: `[Prev, Toggle HUD, Next]`
 *   - Bottom row: `[Next, Next, Next]`
 * - Dual-column open-book spread (`isDualColumnSpread == true`):
 *   - Two-handed book ergonomics: left `30%` = `Prev`, center `40%` = `Toggle HUD`, right `30%` = `Next`.
 *
 * When [isRtlBook] is `true` (`日式竖排`), horizontal columns mirror so tapping the left side of a
 * right-bound Bunkobon advances to the next page!
 */
fun resolveNineZoneTapAction(
    tapX: Float,
    tapY: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    isRtlBook: Boolean = false,
    isDualColumnSpread: Boolean = false,
): ReaderTapZoneAction {
    if (viewportWidth <= 0f || viewportHeight <= 0f) {
        return ReaderTapZoneAction.TOGGLE_HUD
    }
    if (isDualColumnSpread) {
        val xFraction = (tapX / viewportWidth).coerceIn(0f, 1f)
        val normalizedX = if (isRtlBook) 1f - xFraction else xFraction
        return when {
            normalizedX < 0.30f -> ReaderTapZoneAction.PREV_PAGE
            normalizedX > 0.70f -> ReaderTapZoneAction.NEXT_PAGE
            else -> ReaderTapZoneAction.TOGGLE_HUD
        }
    }
    val rawCol = ((tapX / viewportWidth) * 3f).toInt().coerceIn(0, 2)
    val col = if (isRtlBook) 2 - rawCol else rawCol
    val row = ((tapY / viewportHeight) * 3f).toInt().coerceIn(0, 2)

    return when (row) {
        0 -> if (col <= 1) ReaderTapZoneAction.PREV_PAGE else ReaderTapZoneAction.NEXT_PAGE
        1 -> when (col) {
            0 -> ReaderTapZoneAction.PREV_PAGE
            1 -> ReaderTapZoneAction.TOGGLE_HUD
            else -> ReaderTapZoneAction.NEXT_PAGE
        }
        else -> ReaderTapZoneAction.NEXT_PAGE
    }
}

/**
 * Builds the active [ReaderVisualPalette] from a [ReaderAppearanceConfig], supporting both light
 * and dark custom background images, 3-level readability scrims, per-polarity custom ink colors
 * (`#122`), E-Ink monochrome override, and the reused app-v1 simulated parchment paper texture.
 */
fun resolveReaderVisualPalette(
    appearance: ReaderAppearanceConfig,
    isEinkMode: Boolean,
    customFontPath: String,
): ReaderVisualPalette = resolveReaderVisualPalette(
    paperPreset = appearance.paperPreset,
    isEinkMode = isEinkMode,
    customBackgroundPath = appearance.customBackgroundPath,
    customFontPath = customFontPath,
    customBackgroundEnabled = appearance.customBackgroundEnabled,
    customBackgroundIsDark = appearance.customBackgroundIsDark,
    customBackgroundScrimLevel = appearance.customBackgroundScrimLevel,
    dayTextColorArgb = appearance.dayTextColorArgb,
    nightTextColorArgb = appearance.nightTextColorArgb,
)

/**
 * Builds the active [ReaderVisualPalette], supporting:
 * - E-Ink high-contrast monochrome override when [isEinkMode] is active.
 * - Custom background images on BOTH light and dark canvases when [customBackgroundEnabled] is
 *   `true` (`#122`), using [customBackgroundIsDark] and [customBackgroundScrimLevel].
 * - Per-polarity custom primary text color overrides ([dayTextColorArgb] / [nightTextColorArgb])
 *   with automatic legible secondary ink derivation.
 * - Reused app-v1 simulated parchment paper texture for [ReaderPaperPreset.PARCHMENT] when E-Ink
 *   mode and custom wallpapers are inactive.
 */
fun resolveReaderVisualPalette(
    paperPreset: ReaderPaperPreset,
    isEinkMode: Boolean,
    customBackgroundPath: String,
    customFontPath: String,
    customBackgroundEnabled: Boolean = customBackgroundPath.isNotBlank() && !paperPreset.isDark,
    customBackgroundIsDark: Boolean = false,
    customBackgroundScrimLevel: ReaderBackgroundScrimLevel = ReaderBackgroundScrimLevel.SOFT,
    dayTextColorArgb: Long = 0L,
    nightTextColorArgb: Long = 0L,
): ReaderVisualPalette {
    val typeface = when {
        customFontPath == org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.BUILTIN_SERIF_FONT_TOKEN -> Typeface.SERIF
        customFontPath.isNotBlank() -> {
            val fontFile = File(customFontPath)
            if (fontFile.isFile && fontFile.length() > 0L) {
                runCatching { Typeface.createFromFile(fontFile) }.getOrNull()
            } else {
                null
            }
        }
        else -> null
    }

    if (isEinkMode) {
        return ReaderVisualPalette(
            backgroundColor = Color(0xFFFFFFFF),
            primaryInkColor = Color(0xFF111111),
            secondaryInkColor = Color(0xFF333333),
            isDarkPalette = false,
            isEinkMonochrome = true,
            customDayBackgroundFile = null,
            customTypeface = typeface,
            useSimulatedParchmentTexture = false,
            customBackgroundScrimColor = Color(0xFFFFFFFF),
            customBackgroundScrimAlpha = 0f,
            customBackgroundCacheKey = "",
        )
    }

    val customBgFile = if (customBackgroundEnabled && customBackgroundPath.isNotBlank()) {
        File(customBackgroundPath).takeIf { it.isFile && it.length() > 0L }
    } else {
        null
    }

    val normalizedDayInk = ReaderAppearanceConfig.normalizeOpaqueArgbOrZero(dayTextColorArgb)
    val normalizedNightInk = ReaderAppearanceConfig.normalizeOpaqueArgbOrZero(nightTextColorArgb)

    if (customBgFile != null) {
        val baseColor = if (customBackgroundIsDark) {
            CUSTOM_DARK_BACKGROUND_BASE_COLOR
        } else {
            CUSTOM_LIGHT_BACKGROUND_BASE_COLOR
        }
        val activeInkOverride = if (customBackgroundIsDark) normalizedNightInk else normalizedDayInk
        val primaryInk = if (activeInkOverride != 0L) {
            Color(activeInkOverride)
        } else if (customBackgroundIsDark) {
            CUSTOM_DARK_DEFAULT_PRIMARY_INK
        } else {
            CUSTOM_LIGHT_DEFAULT_PRIMARY_INK
        }
        val secondaryInk = if (activeInkOverride != 0L) {
            deriveSecondaryInkColor(primaryInk)
        } else if (customBackgroundIsDark) {
            CUSTOM_DARK_DEFAULT_SECONDARY_INK
        } else {
            CUSTOM_LIGHT_DEFAULT_SECONDARY_INK
        }
        val cacheKey = "${customBgFile.absolutePath}@${customBgFile.lastModified()}_${customBgFile.length()}"
        return ReaderVisualPalette(
            backgroundColor = baseColor,
            primaryInkColor = primaryInk,
            secondaryInkColor = secondaryInk,
            isDarkPalette = customBackgroundIsDark,
            isEinkMonochrome = false,
            customDayBackgroundFile = customBgFile,
            customTypeface = typeface,
            useSimulatedParchmentTexture = false,
            customBackgroundScrimColor = baseColor,
            customBackgroundScrimAlpha = customBackgroundScrimLevel.scrimAlpha,
            customBackgroundCacheKey = cacheKey,
        )
    }

    val activeInkOverride = if (paperPreset.isDark) normalizedNightInk else normalizedDayInk
    val primaryInk = if (activeInkOverride != 0L) {
        Color(activeInkOverride)
    } else {
        Color(paperPreset.primaryTextArgb)
    }
    val secondaryInk = if (activeInkOverride != 0L) {
        deriveSecondaryInkColor(primaryInk)
    } else {
        Color(paperPreset.secondaryTextArgb)
    }

    return ReaderVisualPalette(
        backgroundColor = Color(paperPreset.backgroundArgb),
        primaryInkColor = primaryInk,
        secondaryInkColor = secondaryInk,
        isDarkPalette = paperPreset.isDark,
        isEinkMonochrome = false,
        customDayBackgroundFile = null,
        customTypeface = typeface,
        useSimulatedParchmentTexture = paperPreset == ReaderPaperPreset.PARCHMENT,
        customBackgroundScrimColor = Color(paperPreset.backgroundArgb),
        customBackgroundScrimAlpha = 0f,
        customBackgroundCacheKey = "",
    )
}

/**
 * Hosts the active page-turning delegate (`1` through `6`) over [ReaderWindowSnapshot].
 *
 * The pager and page-turn transition layer span full edge-to-edge (including the top status bar
 * and display cutout) so cover-slide shadows and simulation curls never clip at the status bar,
 * while [contentSafeInsets] keeps all text, captions, and illustrations cleanly outside cutouts.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReaderViewportHost(
    pageTurnMode: ReaderPageTurnMode,
    snapshot: ReaderWindowSnapshot,
    pagerState: PagerState,
    palette: ReaderVisualPalette,
    fontSizeSp: Int,
    lineDistanceDp: Int,
    paragraphDistanceDp: Int,
    pageEdgeDistanceDp: Int,
    justifyText: Boolean = Wenku8UserPreferences.DEFAULT_READER_TEXT_JUSTIFY_ENABLED,
    contentHighlight: ReaderContentHighlight = ReaderContentHighlight(),
    continuousScrollJumpCommand: ContinuousScrollJumpCommand? = null,
    parchmentAssets: ReaderParchmentBackgroundAssets? = null,
    contentSafeInsets: WindowInsets = WindowInsets.displayCutout,
    isInMultiWindowMode: Boolean = false,
    displayCornerRadiiPx: ReaderDisplayCornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
    captionGeometry: ResolvedReaderCaptionGeometry = ResolvedReaderCaptionGeometry.defaultForDensity(LocalDensity.current),
    activeCaptionCalibrationTarget: ReaderCaptionCalibrationTarget? = null,
    isDualColumnSpread: Boolean = false,
    dualColumnSpineCenterXPx: Float? = null,
    novelTitle: String = "",
    onTapZoneAction: (ReaderTapZoneAction) -> Unit,
    onIllustrationClicked: (imageUrl: String, imageIndexInChapter: Int) -> Unit,
    onIllustrationClickedWithAnchor: ((imageUrl: String, imageIndexInChapter: Int, anchor: ArtbookSourceAnchor?) -> Unit)? = null,
    hiddenIllustrationKey: Pair<Int, Int>? = null,
    illustrationAnchorRegistry: ReaderIllustrationAnchorRegistry? = null,
    onContinuousScrollAnchorChanged: (ReadingAnchor, Float) -> Unit,
    onUserManualContinuousScroll: () -> Unit = {},
    onRequestNextChapterInContinuousMode: () -> Unit,
    onRequestPrevChapterInContinuousMode: () -> Unit,
    onRetryFailedSlot: (cid: Int) -> Unit,
    onOpenNetworkDiagnostics: () -> Unit,
    onOpenChapterInBrowser: (url: String) -> Unit = {},
    onParagraphLongPressed: ((cid: Int, blockIndex: Int) -> Unit)? = null,
    onInstantPageSwipe: (Int) -> Unit = { delta ->
        onTapZoneAction(if (delta < 0) ReaderTapZoneAction.PREV_PAGE else ReaderTapZoneAction.NEXT_PAGE)
    },
    modifier: Modifier = Modifier,
) {
    val isEink = LocalEinkMode.current
    val effectiveMode = if (isEink && pageTurnMode != ReaderPageTurnMode.CONTINUOUS_SCROLL &&
        pageTurnMode != ReaderPageTurnMode.VERTICAL_BUNKOBON
    ) {
        ReaderPageTurnMode.EINK_INSTANT
    } else {
        pageTurnMode
    }

    val layoutDirection = LocalLayoutDirection.current
    val isRtlBunkobon = effectiveMode == ReaderPageTurnMode.VERTICAL_BUNKOBON
    val isInstantPageTurn = effectiveMode == ReaderPageTurnMode.EINK_INSTANT || (isEink && isRtlBunkobon)
    val reverseSwipeDirection = (layoutDirection == LayoutDirection.Rtl) xor isRtlBunkobon
    val effectivePagedDualColumn = isDualColumnSpread && effectiveMode != ReaderPageTurnMode.CONTINUOUS_SCROLL
    val effectiveSpineCenterPx = if (effectivePagedDualColumn) dualColumnSpineCenterXPx else null
    val needsRunningCaptions = effectiveMode != ReaderPageTurnMode.CONTINUOUS_SCROLL ||
        activeCaptionCalibrationTarget != null
    val clockLabel = if (needsRunningCaptions) rememberSystemClockText() else ""
    val fallbackParchmentAssets = rememberReaderParchmentAssets(
        enabled = parchmentAssets == null && palette.useSimulatedParchmentTexture,
    )
    val activeParchmentAssets = if (palette.useSimulatedParchmentTexture) {
        parchmentAssets ?: fallbackParchmentAssets
    } else {
        null
    }
    val latestOnTapZoneAction by rememberUpdatedState(onTapZoneAction)
    val latestOnInstantPageSwipe by rememberUpdatedState(onInstantPageSwipe)

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                if (palette.customDayBackgroundFile != null) {
                    drawRect(color = palette.backgroundColor)
                } else {
                    drawReaderPaperBackground(
                        paperBackground = palette.backgroundColor,
                        parchmentAssets = activeParchmentAssets,
                        dualColumnSpineCenterXPx = effectiveSpineCenterPx,
                    )
                }
            }
            .testTag(ReaderTestTags.VIEWPORT_CONTAINER)
            .pointerInput(effectiveMode, effectivePagedDualColumn, pagerState, isInstantPageTurn, reverseSwipeDirection) {
                if (effectiveMode != ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                    fun dispatchTap(position: Offset) {
                        latestOnTapZoneAction(
                            resolveNineZoneTapAction(
                                tapX = position.x,
                                tapY = position.y,
                                viewportWidth = size.width.toFloat(),
                                viewportHeight = size.height.toFloat(),
                                isRtlBook = isRtlBunkobon,
                                isDualColumnSpread = effectivePagedDualColumn,
                            ),
                        )
                    }

                    val velocityTracker = if (isInstantPageTurn) VelocityTracker() else null
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = if (isInstantPageTurn) PointerEventPass.Main else PointerEventPass.Initial,
                        )
                        if (velocityTracker != null) {
                            val downConsumedByChild = down.isConsumed
                            val touchSlop = viewConfiguration.touchSlop
                            val minFlingVelocity = EINK_INSTANT_MIN_FLING_VELOCITY.toPx()
                            val maxTurnDistance = EINK_INSTANT_MAX_TURN_DISTANCE.toPx()
                            val maxVelocity = viewConfiguration.maximumFlingVelocity
                            velocityTracker.resetTracking()
                            velocityTracker.addPointerInputChange(down)
                            var dragging = false
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.count { it.pressed || it.previousPressed } > 1) break
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break

                                val dx = change.position.x - down.position.x
                                val dy = change.position.y - down.position.y
                                // Claim a quick release that first crosses slop before a child can click,
                                // while still letting post-long-press releases (e.g. illustration lightbox)
                                // be consumed on `Main` first.
                                val crossedOnRelease = !dragging && !change.pressed && !change.isConsumed &&
                                    change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                                    abs(dx) > touchSlop && abs(dx) > abs(dy)
                                if (!crossedOnRelease) {
                                    awaitPointerEvent(PointerEventPass.Main)
                                    if (change.isConsumed) break
                                }
                                if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                                    if (abs(dx) <= abs(dy)) break
                                    dragging = true
                                }

                                velocityTracker.addPointerInputChange(change)
                                if (dragging) change.consume()
                                if (!change.pressed) {
                                    if (dragging) {
                                        val velocityX = if (crossedOnRelease) {
                                            resolveReleaseCrossingVelocityX(
                                                displacementX = dx,
                                                elapsedMs = change.uptimeMillis - down.uptimeMillis,
                                                maxVelocity = maxVelocity,
                                            )
                                        } else {
                                            velocityTracker.calculateVelocity(Velocity(maxVelocity, maxVelocity)).x
                                        }
                                        val delta = resolveInstantPageSwipe(
                                            displacementX = dx,
                                            velocityX = velocityX,
                                            viewportWidth = size.width.toFloat(),
                                            touchSlop = touchSlop,
                                            maxTurnDistance = maxTurnDistance,
                                            minFlingVelocity = minFlingVelocity,
                                            reverseDirection = reverseSwipeDirection,
                                        )
                                        if (delta != 0) latestOnInstantPageSwipe(delta)
                                    } else if (
                                        !downConsumedByChild &&
                                        change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis &&
                                        !change.isOutOfBounds(size, extendedTouchPadding)
                                    ) {
                                        dispatchTap(change.position)
                                    }
                                    break
                                }
                            }
                            return@awaitEachGesture
                        }
                        val wasScrollingAtDown = pagerState.isScrollInProgress
                        if (!wasScrollingAtDown) {
                            // Idle viewport: wait on `PointerEventPass.Main` so child clickables
                            // (inline illustrations, Error-slot retry/diagnostics buttons) consume `up` first.
                            val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                waitForUpOrCancellation(pass = PointerEventPass.Main)
                            }
                            if (up != null) dispatchTap(up.position)
                        } else {
                            // Pager is mid-turn (`animateScrollToPage` or settling fling): `HorizontalPager`
                            // consumes `down` immediately on `Main` (`shouldScrollImmediately == true`) and
                            // holds `MutatePriority.UserInput` until `Main` processes `UP`. Observe on
                            // `PointerEventPass.Final` so `UserInput` is already released when `stepPageBy` runs!
                            val pointerId = down.id
                            val touchSlop = viewConfiguration.touchSlop
                            val upPos = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                                var resultPos: Offset? = null
                                while (true) {
                                    val event = awaitPointerEvent(pass = PointerEventPass.Final)
                                    if (event.changes.count { it.pressed } > 1) {
                                        break
                                    }
                                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                    val dx = change.position.x - down.position.x
                                    val dy = change.position.y - down.position.y
                                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                                        break
                                    }
                                    if (!change.pressed) {
                                        resultPos = change.position
                                        break
                                    }
                                }
                                resultPos
                            }
                            if (upPos != null) dispatchTap(upPos)
                        }
                    }
                }
            },
    ) {
        // Optional custom background wallpaper (light or dark) rendered behind transparent page canvases.
        val customBgFile = palette.customBackgroundFile
        if (customBgFile != null) {
            val bgRequest = rememberCustomBackgroundImageRequest(
                file = customBgFile,
                cacheKey = palette.customBackgroundCacheKey,
            )
            AsyncImage(
                model = bgRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (palette.customBackgroundScrimAlpha > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            palette.customBackgroundScrimColor.copy(
                                alpha = palette.customBackgroundScrimAlpha,
                            ),
                        ),
                )
            }
        }

        when (effectiveMode) {
            ReaderPageTurnMode.CONTINUOUS_SCROLL -> {
                ContinuousScrollReaderDelegate(
                    snapshot = snapshot,
                    palette = palette,
                    clockLabel = clockLabel,
                    contentHighlight = contentHighlight,
                    jumpCommand = continuousScrollJumpCommand,
                    contentSafeInsets = contentSafeInsets,
                    isInMultiWindowMode = isInMultiWindowMode,
                    displayCornerRadiiPx = displayCornerRadiiPx,
                    captionGeometry = captionGeometry,
                    activeCaptionCalibrationTarget = activeCaptionCalibrationTarget,
                    fontSizeSp = fontSizeSp,
                    lineDistanceDp = lineDistanceDp,
                    paragraphDistanceDp = paragraphDistanceDp,
                    pageEdgeDistanceDp = pageEdgeDistanceDp,
                    justifyText = justifyText,
                    onToggleHud = { onTapZoneAction(ReaderTapZoneAction.TOGGLE_HUD) },
                    onIllustrationClicked = onIllustrationClicked,
                    onIllustrationClickedWithAnchor = onIllustrationClickedWithAnchor,
                    hiddenIllustrationKey = hiddenIllustrationKey,
                    illustrationAnchorRegistry = illustrationAnchorRegistry,
                    onAnchorChanged = onContinuousScrollAnchorChanged,
                    onUserManualScroll = onUserManualContinuousScroll,
                    onRequestNextChapter = onRequestNextChapterInContinuousMode,
                    onRequestPrevChapter = onRequestPrevChapterInContinuousMode,
                    onRetryFailedSlot = onRetryFailedSlot,
                    onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
                    onOpenChapterInBrowser = onOpenChapterInBrowser,
                    onParagraphLongPressed = onParagraphLongPressed,
                )
            }

            ReaderPageTurnMode.COVER_SLIDE,
            ReaderPageTurnMode.SIMULATION_CURL,
            ReaderPageTurnMode.SPRING_SLIDE,
            ReaderPageTurnMode.VERTICAL_BUNKOBON,
            ReaderPageTurnMode.EINK_INSTANT,
            -> {
                val flingBehavior = when (effectiveMode) {
                    ReaderPageTurnMode.SPRING_SLIDE -> PagerDefaults.flingBehavior(
                        state = pagerState,
                        snapAnimationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    )
                    else -> PagerDefaults.flingBehavior(state = pagerState)
                }

                val instantPageActions = if (isInstantPageTurn) {
                    fun turnPage(delta: Int): Boolean {
                        if (pagerState.currentPage + delta !in 0 until pagerState.pageCount) return false
                        latestOnInstantPageSwipe(delta)
                        return true
                    }
                    Modifier.semantics {
                        horizontalScrollAxisRange = ScrollAxisRange(
                            value = { pagerState.currentPage.toFloat() },
                            maxValue = { (pagerState.pageCount - 1).coerceAtLeast(0).toFloat() },
                            reverseScrolling = isRtlBunkobon,
                        )
                        scrollBy { x, _ -> x != 0f && turnPage(if (x > 0f) 1 else -1) }
                        pageLeft { turnPage(-1) }
                        pageRight { turnPage(1) }
                    }
                } else {
                    Modifier
                }
                HorizontalPager(
                    state = pagerState,
                    reverseLayout = isRtlBunkobon,
                    beyondViewportPageCount = 1,
                    userScrollEnabled = !isInstantPageTurn,
                    flingBehavior = flingBehavior,
                    key = { virtualPageIndex -> snapshot.virtualPagePagerKey(virtualPageIndex) },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                        .then(instantPageActions),
                ) { virtualPageIndex ->
                    val resolution = snapshot.resolveVirtualPage(virtualPageIndex)
                    val isActiveViewportPage = virtualPageIndex == pagerState.currentPage
                    val isArtbookSpread = resolution?.page?.isFullBleedArtbookPage == true
                    val pageSpineCenterPx = if (effectivePagedDualColumn && !isArtbookSpread) {
                        effectiveSpineCenterPx
                    } else {
                        null
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .applyPageTurnTransition(
                                mode = effectiveMode,
                                virtualPageIndex = virtualPageIndex,
                                pageOffsetProvider = {
                                    (pagerState.currentPage - virtualPageIndex) +
                                        pagerState.currentPageOffsetFraction
                                },
                                paperBackground = palette.backgroundColor,
                                isDarkPalette = palette.isDarkPalette,
                                hasCustomDayWallpaper = palette.customDayBackgroundFile != null,
                                parchmentAssets = activeParchmentAssets,
                                dualColumnSpineCenterXPx = pageSpineCenterPx,
                                isDualColumnSpread = effectivePagedDualColumn,
                                dualColumnFlipSpineCenterXPx = effectiveSpineCenterPx,
                            ),
                    ) {
                        if (resolution != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(contentSafeInsets),
                            ) {
                                ReaderResolvedPageSurface(
                                    resolution = resolution,
                                    palette = palette,
                                    clockLabel = clockLabel,
                                    contentHighlight = contentHighlight,
                                    isActiveViewportPage = isActiveViewportPage,
                                    captionGeometry = captionGeometry,
                                    activeCaptionCalibrationTarget = activeCaptionCalibrationTarget,
                                    novelTitle = novelTitle,
                                    isRtlBunkobon = isRtlBunkobon,
                                    onIllustrationClicked = onIllustrationClicked,
                                    onIllustrationClickedWithAnchor = onIllustrationClickedWithAnchor,
                                    hiddenIllustrationKey = hiddenIllustrationKey,
                                    illustrationAnchorRegistry = illustrationAnchorRegistry,
                                    onRetryFailedSlot = onRetryFailedSlot,
                                    onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
                                    onOpenChapterInBrowser = onOpenChapterInBrowser,
                                    onParagraphLongPressed = onParagraphLongPressed,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Applies the selected official-AndroidX page-turn transition (`CoverSlide`, `SimulationCurl`
 * with API 33+ AGSL `RuntimeShader` + `Canvas` Bezier fallback and center-spine hinged leaf-flip
 * in dual-column spreads, `SpringSlide`, `VerticalBunkobon`, or `EInkInstant`).
 */
private fun Modifier.applyPageTurnTransition(
    mode: ReaderPageTurnMode,
    virtualPageIndex: Int,
    pageOffsetProvider: () -> Float,
    paperBackground: Color,
    isDarkPalette: Boolean,
    hasCustomDayWallpaper: Boolean,
    parchmentAssets: ReaderParchmentBackgroundAssets?,
    dualColumnSpineCenterXPx: Float? = null,
    isDualColumnSpread: Boolean = false,
    dualColumnFlipSpineCenterXPx: Float? = null,
): Modifier {
    return when (mode) {
        ReaderPageTurnMode.COVER_SLIDE -> {
            val spineShadowWidthDp = 24.dp
            this
                .zIndex(-virtualPageIndex.toFloat())
                .graphicsLayer {
                    val pageOffset = pageOffsetProvider()
                    // Hide idle off-stage beyondViewportPageCount neighbors so they never bleed through.
                    if (abs(pageOffset) >= 0.999f) {
                        alpha = 0f
                        translationX = 0f
                    } else {
                        alpha = 1f
                        // `pageOffset > 0f`: outgoing upper page slides off to the left naturally.
                        // `pageOffset < 0f`: incoming underlying page (`virtualPageIndex > currentPage`) stays pinned!
                        translationX = if (pageOffset < 0f) pageOffset * size.width else 0f
                    }
                }
                .drawWithContent {
                    val pageOffset = pageOffsetProvider()
                    if (abs(pageOffset) >= 0.999f) return@drawWithContent
                    val lowerRevealClip = computeLowerPageRevealClip(
                        pageOffset = pageOffset,
                        viewportWidthPx = size.width,
                    )
                    if (lowerRevealClip != null) {
                        // Incoming pinned page (`pageOffset < 0f`): clip strictly to the revealed
                        // right-hand strip `[upperPageRightEdgeX, width]` so the lower page can
                        // never bleed through a transparent custom-wallpaper upper page.
                        if (lowerRevealClip.rightX - lowerRevealClip.leftX > 0.5f) {
                            drawContext.canvas.save()
                            drawContext.canvas.clipRect(
                                left = lowerRevealClip.leftX,
                                top = 0f,
                                right = lowerRevealClip.rightX,
                                bottom = size.height,
                            )
                            if (!hasCustomDayWallpaper) {
                                drawReaderPaperBackground(
                                    paperBackground = paperBackground,
                                    parchmentAssets = parchmentAssets,
                                    dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                )
                            }
                            drawContent()
                            // Ambient drop shadow cast by the sliding upper page's right edge onto
                            // the pinned underlying page, moving right-to-left (`size.width -> 0f`)
                            // in lockstep with the upper page's edge!
                            val shadowSpec = computeCoverSlideShadowSpec(
                                pageOffset = pageOffset,
                                viewportWidthPx = size.width,
                                shadowWidthPx = spineShadowWidthDp.toPx(),
                            )
                            if (shadowSpec != null) {
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = shadowSpec.startAlpha),
                                            Color.Transparent,
                                        ),
                                        startX = shadowSpec.startX,
                                        endX = shadowSpec.startX + shadowSpec.widthPx,
                                    ),
                                    topLeft = Offset(shadowSpec.startX, 0f),
                                    size = Size(shadowSpec.widthPx, size.height),
                                )
                            }
                            drawContext.canvas.restore()
                        }
                    } else {
                        // Outgoing upper page (`pageOffset > 0f`) or settled current page.
                        // Clip upper sliding page to its own `[0, width]` bounds so glyph overhang
                        // never bleeds past its right edge into the revealed lower page.
                        val clipUpperBounds = pageOffset > 0.001f
                        if (clipUpperBounds) {
                            drawContext.canvas.save()
                            drawContext.canvas.clipRect(0f, 0f, size.width, size.height)
                        }
                        if (!hasCustomDayWallpaper) {
                            drawReaderPaperBackground(
                                paperBackground = paperBackground,
                                parchmentAssets = parchmentAssets,
                                dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                            )
                        }
                        drawContent()
                        if (clipUpperBounds) {
                            drawContext.canvas.restore()
                        }
                    }
                }
        }

        ReaderPageTurnMode.SIMULATION_CURL -> {
            this
                .zIndex(-virtualPageIndex.toFloat())
                .graphicsLayer {
                    val pageOffset = pageOffsetProvider()
                    if (abs(pageOffset) >= 0.999f) {
                        alpha = 0f
                        translationX = 0f
                    } else {
                        alpha = 1f
                        // Both outgoing (`pageOffset > 0f`) and incoming (`pageOffset < 0f`) pages stay
                        // anchored at the book spine while the turning page/leaf animates in place.
                        translationX = pageOffset * size.width
                    }
                }
                .drawWithContent {
                    val pageOffset = pageOffsetProvider()
                    if (abs(pageOffset) >= 0.999f) return@drawWithContent

                    if (isDualColumnSpread) {
                        val hingeSpineX = dualColumnFlipSpineCenterXPx ?: (size.width * 0.5f)
                        val spec = computeDualColumnBookFlipSpec(
                            pageOffset = pageOffset,
                            viewportWidthPx = size.width,
                            spineCenterXPx = hingeSpineX,
                        )
                        when (spec.role) {
                            DualColumnFlipLayerRole.OFF_STAGE -> Unit

                            DualColumnFlipLayerRole.SETTLED -> {
                                if (!hasCustomDayWallpaper) {
                                    drawReaderPaperBackground(
                                        paperBackground = paperBackground,
                                        parchmentAssets = parchmentAssets,
                                        dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                    )
                                }
                                drawContent()
                            }

                            DualColumnFlipLayerRole.STATIC_LEFT_WITH_FOLDING_RIGHT_LEAF -> {
                                // 1. Static left half `[0, spineX]`.
                                if (spec.flatClipRightX - spec.flatClipLeftX > 0.5f) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.clipRect(
                                        left = spec.flatClipLeftX,
                                        top = 0f,
                                        right = spec.flatClipRightX,
                                        bottom = size.height,
                                    )
                                    if (!hasCustomDayWallpaper) {
                                        drawReaderPaperBackground(
                                            paperBackground = paperBackground,
                                            parchmentAssets = parchmentAssets,
                                            dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                        )
                                    }
                                    drawContent()
                                    drawDualColumnHingedCastShadow(spec = spec)
                                    drawContext.canvas.restore()
                                }

                                // 2. Center-spine hinged right leaf folding inward `[spineX, leafOuterEdgeX]`.
                                if (spec.leafScaleX > 0.004f && spec.leafOuterEdgeX - spec.spineX > 0.5f) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.translate(spec.spineX, 0f)
                                    drawContext.canvas.scale(spec.leafScaleX, 1f)
                                    drawContext.canvas.translate(-spec.spineX, 0f)
                                    drawContext.canvas.clipRect(
                                        left = spec.spineX,
                                        top = 0f,
                                        right = size.width,
                                        bottom = size.height,
                                    )
                                    if (!hasCustomDayWallpaper) {
                                        drawReaderPaperBackground(
                                            paperBackground = paperBackground,
                                            parchmentAssets = parchmentAssets,
                                            dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                        )
                                    }
                                    drawContent()
                                    drawContext.canvas.restore()

                                    drawDualColumnHingedLeafShading(
                                        leafLeftX = spec.spineX,
                                        leafRightX = spec.leafOuterEdgeX,
                                        isRightLeaf = true,
                                        leafShadeAlpha = spec.leafShadeAlpha,
                                        isDarkPalette = isDarkPalette,
                                    )
                                }
                            }

                            DualColumnFlipLayerRole.REVEALED_RIGHT_UNDERNEATH -> {
                                if (spec.flatClipRightX - spec.flatClipLeftX > 0.5f) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.clipRect(
                                        left = spec.flatClipLeftX,
                                        top = 0f,
                                        right = spec.flatClipRightX,
                                        bottom = size.height,
                                    )
                                    if (!hasCustomDayWallpaper) {
                                        drawReaderPaperBackground(
                                            paperBackground = paperBackground,
                                            parchmentAssets = parchmentAssets,
                                            dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                        )
                                    }
                                    drawContent()
                                    drawDualColumnHingedCastShadow(spec = spec)
                                    drawContext.canvas.restore()
                                }
                            }

                            DualColumnFlipLayerRole.REVEALED_LEFT_UNDERNEATH -> {
                                if (spec.flatClipRightX - spec.flatClipLeftX > 0.5f) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.clipRect(
                                        left = spec.flatClipLeftX,
                                        top = 0f,
                                        right = spec.flatClipRightX,
                                        bottom = size.height,
                                    )
                                    if (!hasCustomDayWallpaper) {
                                        drawReaderPaperBackground(
                                            paperBackground = paperBackground,
                                            parchmentAssets = parchmentAssets,
                                            dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                        )
                                    }
                                    drawContent()
                                    drawDualColumnHingedCastShadow(spec = spec)
                                    drawContext.canvas.restore()
                                }
                            }

                            DualColumnFlipLayerRole.STATIC_RIGHT_WITH_UNFOLDING_LEFT_LEAF -> {
                                // 1. Static right half `[spineX, width]`.
                                if (spec.flatClipRightX - spec.flatClipLeftX > 0.5f) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.clipRect(
                                        left = spec.flatClipLeftX,
                                        top = 0f,
                                        right = spec.flatClipRightX,
                                        bottom = size.height,
                                    )
                                    if (!hasCustomDayWallpaper) {
                                        drawReaderPaperBackground(
                                            paperBackground = paperBackground,
                                            parchmentAssets = parchmentAssets,
                                            dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                        )
                                    }
                                    drawContent()
                                    drawDualColumnHingedCastShadow(spec = spec)
                                    drawContext.canvas.restore()
                                }

                                // 2. Center-spine hinged left leaf unfolding outward `[leafOuterEdgeX, spineX]`.
                                if (spec.leafScaleX > 0.004f && spec.spineX - spec.leafOuterEdgeX > 0.5f) {
                                    drawContext.canvas.save()
                                    drawContext.canvas.translate(spec.spineX, 0f)
                                    drawContext.canvas.scale(spec.leafScaleX, 1f)
                                    drawContext.canvas.translate(-spec.spineX, 0f)
                                    drawContext.canvas.clipRect(
                                        left = 0f,
                                        top = 0f,
                                        right = spec.spineX,
                                        bottom = size.height,
                                    )
                                    if (!hasCustomDayWallpaper) {
                                        drawReaderPaperBackground(
                                            paperBackground = paperBackground,
                                            parchmentAssets = parchmentAssets,
                                            dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                        )
                                    }
                                    drawContent()
                                    drawContext.canvas.restore()

                                    drawDualColumnHingedLeafShading(
                                        leafLeftX = spec.leafOuterEdgeX,
                                        leafRightX = spec.spineX,
                                        isRightLeaf = false,
                                        leafShadeAlpha = spec.leafShadeAlpha,
                                        isDarkPalette = isDarkPalette,
                                    )
                                }
                            }
                        }
                        return@drawWithContent
                    }

                    // Single-column classic cylinder curl.
                    if (pageOffset <= 0.001f) {
                        val lowerRevealClip = computeLowerPageRevealClip(
                            pageOffset = pageOffset,
                            viewportWidthPx = size.width,
                        )
                        if (lowerRevealClip != null) {
                            if (lowerRevealClip.rightX - lowerRevealClip.leftX > 0.5f) {
                                drawContext.canvas.save()
                                drawContext.canvas.clipRect(
                                    left = lowerRevealClip.leftX,
                                    top = 0f,
                                    right = lowerRevealClip.rightX,
                                    bottom = size.height,
                                )
                                if (!hasCustomDayWallpaper) {
                                    drawReaderPaperBackground(
                                        paperBackground = paperBackground,
                                        parchmentAssets = parchmentAssets,
                                        dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                    )
                                }
                                drawContent()
                                drawContext.canvas.restore()
                            }
                        } else {
                            if (!hasCustomDayWallpaper) {
                                drawReaderPaperBackground(
                                    paperBackground = paperBackground,
                                    parchmentAssets = parchmentAssets,
                                    dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                                )
                            }
                            drawContent()
                        }
                    } else {
                        // Outgoing curling page: clip paper & ink together to cylinder fold `foldX`
                        // so the underlying incoming page shows cleanly to the right of `foldX`!
                        val foldX = ((1f - pageOffset) * size.width).coerceIn(0f, size.width)
                        val curlWidth = (size.width * 0.16f * (1f - abs(pageOffset * 2f - 1f)) + 18f)
                            .coerceAtMost(foldX.coerceAtLeast(1f))

                        drawContext.canvas.save()
                        drawContext.canvas.clipRect(0f, 0f, foldX, size.height)
                        if (!hasCustomDayWallpaper) {
                            drawReaderPaperBackground(
                                paperBackground = paperBackground,
                                parchmentAssets = parchmentAssets,
                                dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                            )
                        }
                        drawContent()
                        drawContext.canvas.restore()

                        // Specular paper crease via Android 13+ AGSL RuntimeShader (with Canvas gradient fallback).
                        drawSimulationCreaseAndBackOfPage(
                            foldX = foldX,
                            curlWidth = curlWidth,
                            paperBackground = paperBackground,
                        )
                    }
                }
        }

        ReaderPageTurnMode.SPRING_SLIDE,
        ReaderPageTurnMode.VERTICAL_BUNKOBON,
        ReaderPageTurnMode.EINK_INSTANT,
        ReaderPageTurnMode.CONTINUOUS_SCROLL,
        -> {
            this.drawWithContent {
                if (!hasCustomDayWallpaper) {
                    drawReaderPaperBackground(
                        paperBackground = paperBackground,
                        parchmentAssets = parchmentAssets,
                        dualColumnSpineCenterXPx = dualColumnSpineCenterXPx,
                    )
                }
                drawContent()
            }
        }
    }
}

private fun DrawScope.drawDualColumnHingedCastShadow(
    spec: DualColumnBookFlipSpec,
) {
    val shadowWidth = spec.castShadowRightX - spec.castShadowLeftX
    if (shadowWidth <= 0.5f || spec.castShadowAlpha <= 0.002f) return
    val a = spec.castShadowAlpha
    val brush = if (spec.castShadowFadesRight) {
        Brush.horizontalGradient(
            0.0f to Color.Black.copy(alpha = a),
            0.28f to Color.Black.copy(alpha = a * 0.48f),
            0.62f to Color.Black.copy(alpha = a * 0.14f),
            1.0f to Color.Transparent,
            startX = spec.castShadowLeftX,
            endX = spec.castShadowRightX,
        )
    } else {
        Brush.horizontalGradient(
            0.0f to Color.Transparent,
            0.38f to Color.Black.copy(alpha = a * 0.14f),
            0.72f to Color.Black.copy(alpha = a * 0.48f),
            1.0f to Color.Black.copy(alpha = a),
            startX = spec.castShadowLeftX,
            endX = spec.castShadowRightX,
        )
    }
    drawRect(
        brush = brush,
        topLeft = Offset(spec.castShadowLeftX, 0f),
        size = Size(shadowWidth, size.height),
    )
}

private fun DrawScope.drawDualColumnHingedLeafShading(
    leafLeftX: Float,
    leafRightX: Float,
    isRightLeaf: Boolean,
    leafShadeAlpha: Float,
    isDarkPalette: Boolean,
) {
    val leafWidth = leafRightX - leafLeftX
    if (leafWidth <= 0.5f || leafShadeAlpha <= 0.002f) return

    val effectiveShadeAlpha = if (isDarkPalette) leafShadeAlpha * 1.15f else leafShadeAlpha
    val usedAgslShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching {
            val shader = RuntimeShader(AGSL_HINGED_LEAF_SHADING_SHADER).apply {
                setFloatUniform("uLeafRange", leafLeftX, leafRightX)
                setFloatUniform("uIsRightLeaf", if (isRightLeaf) 1f else 0f)
                setFloatUniform("uShadeAlpha", effectiveShadeAlpha)
            }
            val shaderPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader as Shader
            }
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(leafLeftX, 0f, leafRightX, size.height, shaderPaint)
            }
            true
        }.getOrDefault(false)
    } else {
        false
    }

    if (!usedAgslShader) {
        val spineDark = Color.Black.copy(alpha = (effectiveShadeAlpha * 1.55f).coerceAtMost(0.38f))
        val nearSpineShade = Color.Black.copy(alpha = (effectiveShadeAlpha * 0.92f).coerceAtMost(0.24f))
        val midShade = Color.Black.copy(alpha = (effectiveShadeAlpha * 0.78f).coerceAtMost(0.22f))
        val outerShade = Color.Black.copy(alpha = (effectiveShadeAlpha * 0.95f).coerceAtMost(0.26f))
        val brush = if (isRightLeaf) {
            Brush.horizontalGradient(
                0.0f to spineDark,
                0.20f to nearSpineShade,
                0.55f to midShade,
                1.0f to outerShade,
                startX = leafLeftX,
                endX = leafRightX,
            )
        } else {
            Brush.horizontalGradient(
                0.0f to outerShade,
                0.45f to midShade,
                0.80f to nearSpineShade,
                1.0f to spineDark,
                startX = leafLeftX,
                endX = leafRightX,
            )
        }
        drawRect(
            brush = brush,
            topLeft = Offset(leafLeftX, 0f),
            size = Size(leafWidth, size.height),
        )
    }

    // Crisp tactile paper-edge rim along the moving outer border of the turning sheet,
    // modulated by tilt so it fades in smoothly at flip start and disappears before settle.
    val rimVisibility = (leafShadeAlpha / 0.08f).coerceIn(0f, 1f)
    val rimAlpha = (if (isDarkPalette) 0.14f else 0.34f) * rimVisibility
    if (rimAlpha > 0.004f) {
        val rimWidthPx = (1.5.dp.toPx()).coerceAtMost(leafWidth)
        val outerEdgeLeft = if (isRightLeaf) {
            (leafRightX - rimWidthPx).coerceAtLeast(leafLeftX)
        } else {
            leafLeftX
        }
        drawRect(
            color = Color.White.copy(alpha = rimAlpha),
            topLeft = Offset(outerEdgeLeft, 0f),
            size = Size(rimWidthPx, size.height),
        )
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSimulationCreaseAndBackOfPage(
    foldX: Float,
    curlWidth: Float,
    paperBackground: Color,
) {
    val backLeft = (foldX - curlWidth).coerceAtLeast(0f)

    // Cast drop shadow onto revealed next page to the right of `foldX`.
    val castShadowWidth = (curlWidth * 0.65f).coerceAtMost((size.width - foldX).coerceAtLeast(0f))
    if (castShadowWidth > 1f) {
        drawRect(
            brush = Brush.horizontalGradient(
                colors = listOf(Color.Black.copy(alpha = 0.26f), Color.Transparent),
                startX = foldX,
                endX = foldX + castShadowWidth,
            ),
            topLeft = Offset(foldX, 0f),
            size = Size(castShadowWidth, size.height),
        )
    }

    // 2D Bezier curled paper back polygon.
    val curlPath = Path().apply {
        moveTo(foldX, 0f)
        quadraticTo(
            x1 = backLeft - curlWidth * 0.12f,
            y1 = size.height * 0.5f,
            x2 = foldX,
            y2 = size.height,
        )
        lineTo(backLeft, size.height)
        quadraticTo(
            x1 = backLeft + curlWidth * 0.10f,
            y1 = size.height * 0.5f,
            x2 = backLeft,
            y2 = 0f,
        )
        close()
    }

    val usedAgslShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        runCatching {
            val shader = RuntimeShader(AGSL_PAPER_CURL_SHADER).apply {
                setFloatUniform("uFoldRange", backLeft, foldX.coerceAtLeast(backLeft + 1f))
                setColorUniform("uPaperColor", paperBackground.toArgb())
            }
            val shaderPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
                this.shader = shader as Shader
            }
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(backLeft, 0f, foldX, size.height, shaderPaint)
            }
            true
        }.getOrDefault(false)
    } else {
        false
    }

    if (!usedAgslShader) {
        drawPath(
            path = curlPath,
            brush = Brush.horizontalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.14f),
                    paperBackground.copy(alpha = 0.96f),
                    Color.White.copy(alpha = 0.28f),
                ),
                startX = backLeft,
                endX = foldX.coerceAtLeast(backLeft + 1f),
            ),
        )
    }
}

private const val AGSL_PAPER_CURL_SHADER = """
uniform float2 uFoldRange;
layout(color) uniform half4 uPaperColor;

half4 main(float2 fragCoord) {
    float span = max(1.0, uFoldRange.y - uFoldRange.x);
    float t = clamp((fragCoord.x - uFoldRange.x) / span, 0.0, 1.0);
    float cylinderLight = sin(t * 3.14159265);
    half3 base = mix(uPaperColor.rgb * 0.86, min(half3(1.0), uPaperColor.rgb * 1.08), half(cylinderLight));
    return half4(base, 0.96);
}
"""

private const val AGSL_HINGED_LEAF_SHADING_SHADER = """
uniform float2 uLeafRange;
uniform float uIsRightLeaf;
uniform float uShadeAlpha;

half4 main(float2 fragCoord) {
    float span = max(1.0, uLeafRange.y - uLeafRange.x);
    float rawU = clamp((fragCoord.x - uLeafRange.x) / span, 0.0, 1.0);
    // u = 0 at the bound center spine, u = 1 at the moving outer edge of the leaf.
    float u = mix(1.0 - rawU, rawU, uIsRightLeaf);
    // All terms scale strictly with uShadeAlpha so extra shading is 0 when the leaf lies flat.
    float spineCrease = uShadeAlpha * 0.65 * exp(-u * 6.0);
    float sheetTilt = uShadeAlpha * (0.45 + 0.55 * (1.0 - sin(u * 3.14159265) * 0.35));
    float shadowA = clamp(spineCrease + sheetTilt, 0.0, 0.38);
    // Valid premultiplied black shadow alpha for smooth compositing over paper + ink.
    return half4(0.0, 0.0, 0.0, half(shadowA));
}
"""

internal fun buildWenku8WebChapterUrl(aid: Int, cid: Int): String? {
    if (aid <= 0 || cid <= 0) return null
    return "https://www.wenku8.net/novel/${aid / 1000}/$aid/$cid.htm"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ReaderResolvedPageSurface(
    resolution: VirtualPageResolution,
    palette: ReaderVisualPalette,
    clockLabel: String,
    contentHighlight: ReaderContentHighlight,
    isActiveViewportPage: Boolean,
    captionGeometry: ResolvedReaderCaptionGeometry = ResolvedReaderCaptionGeometry.defaultForDensity(LocalDensity.current),
    activeCaptionCalibrationTarget: ReaderCaptionCalibrationTarget? = null,
    novelTitle: String = "",
    isRtlBunkobon: Boolean = false,
    onIllustrationClicked: (imageUrl: String, imageIndexInChapter: Int) -> Unit,
    onIllustrationClickedWithAnchor: ((imageUrl: String, imageIndexInChapter: Int, anchor: ArtbookSourceAnchor?) -> Unit)? = null,
    hiddenIllustrationKey: Pair<Int, Int>? = null,
    illustrationAnchorRegistry: ReaderIllustrationAnchorRegistry? = null,
    onRetryFailedSlot: (cid: Int) -> Unit,
    onOpenNetworkDiagnostics: () -> Unit,
    onOpenChapterInBrowser: (url: String) -> Unit = {},
    onParagraphLongPressed: ((cid: Int, blockIndex: Int) -> Unit)? = null,
) {
    when (val slot = resolution.slot) {
        is ChapterWindowSlot.Loaded -> {
            val page = resolution.page ?: slot.layout.pages.firstOrNull()
            if (page != null) {
                ReaderCanvasPage(
                    chapterTitle = "${slot.chapter.volumeTitle} · ${slot.chapter.chapterTitle}".trim(' ', '·'),
                    novelTitle = novelTitle,
                    isRtlBunkobon = isRtlBunkobon,
                    page = page,
                    palette = palette,
                    clockLabel = clockLabel,
                    contentHighlight = contentHighlight,
                    isActiveViewportPage = isActiveViewportPage,
                    captionGeometry = captionGeometry,
                    activeCaptionCalibrationTarget = activeCaptionCalibrationTarget,
                    tagSuffix = "${resolution.role.name}_${resolution.pageIndexInSlot}",
                    onIllustrationClicked = onIllustrationClicked,
                    onIllustrationClickedWithAnchor = onIllustrationClickedWithAnchor,
                    hiddenIllustrationKey = hiddenIllustrationKey,
                    illustrationAnchorRegistry = illustrationAnchorRegistry,
                    onParagraphLongPressed = onParagraphLongPressed,
                )
            }
        }

        is ChapterWindowSlot.Loading,
        is ChapterWindowSlot.Unloaded,
        -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag(ReaderTestTags.LOADING_SLOT),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (palette.isEinkMonochrome) {
                        CircularProgressIndicator(color = palette.primaryInkColor)
                    } else {
                        CircularWavyProgressIndicator(color = palette.primaryInkColor)
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "正在排版：${slot.chapter.chapterTitle}",
                        color = palette.secondaryInkColor,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        is ChapterWindowSlot.Error -> {
            val webChapterUrl = if (slot.kind == ChapterLoadErrorKind.EMPTY_SERVER_CONTENT) {
                buildWenku8WebChapterUrl(aid = slot.chapter.aid, cid = slot.chapter.cid)
            } else {
                null
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp)
                    .testTag(ReaderTestTags.ERROR_SLOT),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = slot.chapter.chapterTitle,
                        color = palette.primaryInkColor,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = slot.message,
                        color = palette.secondaryInkColor,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (webChapterUrl != null) {
                            Button(
                                onClick = { onOpenChapterInBrowser(webChapterUrl) },
                                modifier = Modifier.testTag(ReaderTestTags.ERROR_OPEN_WEB_BUTTON),
                            ) {
                                Text(
                                    text = "网页端阅读",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            OutlinedButton(onClick = { onRetryFailedSlot(slot.chapter.cid) }) {
                                Text(
                                    text = "重试加载",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        } else {
                            Button(onClick = { onRetryFailedSlot(slot.chapter.cid) }) {
                                Text(
                                    text = "重试加载",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            OutlinedButton(onClick = onOpenNetworkDiagnostics) {
                                Text(
                                    text = "网络检测",
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Hardware-accelerated single-page Bunkobon renderer drawing text/vertical columns on Android
 * `Canvas` and overlaying Coil 3 `AsyncImage` slots for inline & full-bleed illustrations.
 */
@Composable
private fun ReaderCanvasPage(
    chapterTitle: String,
    novelTitle: String = "",
    isRtlBunkobon: Boolean = false,
    page: ReaderPage,
    palette: ReaderVisualPalette,
    clockLabel: String,
    contentHighlight: ReaderContentHighlight,
    isActiveViewportPage: Boolean,
    captionGeometry: ResolvedReaderCaptionGeometry = ResolvedReaderCaptionGeometry.defaultForDensity(LocalDensity.current),
    activeCaptionCalibrationTarget: ReaderCaptionCalibrationTarget? = null,
    tagSuffix: String,
    onIllustrationClicked: (imageUrl: String, imageIndexInChapter: Int) -> Unit,
    onIllustrationClickedWithAnchor: ((imageUrl: String, imageIndexInChapter: Int, anchor: ArtbookSourceAnchor?) -> Unit)? = null,
    hiddenIllustrationKey: Pair<Int, Int>? = null,
    illustrationAnchorRegistry: ReaderIllustrationAnchorRegistry? = null,
    onParagraphLongPressed: ((cid: Int, blockIndex: Int) -> Unit)? = null,
) {
    val density = LocalDensity.current
    val progressPercent = remember(page.pageIndexInChapter, page.totalPagesInChapter) {
        if (page.totalPagesInChapter <= 1) {
            100
        } else {
            (((page.pageIndexInChapter + 1) * 100f) / page.totalPagesInChapter.toFloat()).roundToInt()
        }
    }

    val hasTtsHighlightOnPage = remember(page, contentHighlight.ttsCid, contentHighlight.ttsBlockIndex) {
        page.cid == contentHighlight.ttsCid &&
            contentHighlight.ttsBlockIndex >= 0 &&
            page.elements.any { el ->
                el !is ReaderPageElement.ImageSlot && el.blockIndex == contentHighlight.ttsBlockIndex
            }
    }

    val hasFocalHighlightOnPage = remember(page, contentHighlight.focalCid, contentHighlight.focalBlockIndex) {
        page.cid == contentHighlight.focalCid &&
            contentHighlight.focalBlockIndex >= 0 &&
            page.elements.any { el ->
                el !is ReaderPageElement.ImageSlot && el.blockIndex == contentHighlight.focalBlockIndex
            }
    }

    val accessibilitySummary = remember(chapterTitle, page) {
        val textPreview = buildString {
            append(chapterTitle)
            append(" 第 ")
            if (page.isDualColumnSpread &&
                !page.isFullBleedArtbookPage &&
                page.logicalEndPageIndex > page.logicalStartPageIndex
            ) {
                append(page.logicalStartPageIndex + 1)
                append("–")
                append(page.logicalEndPageIndex + 1)
                append(" / ")
                append(page.totalLogicalPagesInChapter)
            } else if (page.isDualColumnSpread) {
                append(page.logicalStartPageIndex + 1)
                append(" / ")
                append(page.totalLogicalPagesInChapter)
            } else {
                append(page.pageIndexInChapter + 1)
                append(" / ")
                append(page.totalPagesInChapter)
            }
            append(" 页 ")
            for (element in page.elements) {
                when (element) {
                    is ReaderPageElement.TitleLine -> append(element.text).append(' ')
                    is ReaderPageElement.TextLine -> append(element.text)
                    is ReaderPageElement.VerticalColumn -> append(element.verticalText)
                    is ReaderPageElement.ImageSlot -> append("[插图#${element.imageIndexInChapter + 1}]")
                }
                if (length > 260) break
            }
        }
        textPreview
    }

    val bodyPaint = remember(palette.primaryInkColor, palette.customTypeface) {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.SUBPIXEL_TEXT_FLAG).apply {
            color = palette.primaryInkColor.toArgb()
            palette.customTypeface?.let { typeface = it }
        }
    }
    val titlePaint = remember(palette.primaryInkColor, palette.customTypeface) {
        AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG or AndroidPaint.SUBPIXEL_TEXT_FLAG).apply {
            color = palette.primaryInkColor.toArgb()
            isFakeBoldText = true
            palette.customTypeface?.let { typeface = it }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (isActiveViewportPage && onParagraphLongPressed != null && !page.isFullBleedArtbookPage) {
                    Modifier.readerPageParagraphLongPress(
                        key = Triple(page.cid, page.pageIndexInChapter, page.elements.size),
                        page = page,
                        onBlockLongPressed = { blockIdx -> onParagraphLongPressed(page.cid, blockIdx) },
                    )
                } else {
                    Modifier
                },
            )
            .testTag(ReaderTestTags.PAGE_CANVAS_PREFIX + tagSuffix)
            .semantics { contentDescription = accessibilitySummary },
    ) {
        if (isActiveViewportPage && page.isDualColumnSpread && !page.isFullBleedArtbookPage) {
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .align(Alignment.TopCenter)
                    .testTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER),
            )
        }
        if (isActiveViewportPage && hasTtsHighlightOnPage) {
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .testTag("${ReaderTestTags.TTS_HIGHLIGHTED_BLOCK_PREFIX}${contentHighlight.ttsBlockIndex}"),
            )
            if (contentHighlight.ttsStartChar >= 0 &&
                contentHighlight.ttsEndCharExclusive > contentHighlight.ttsStartChar
            ) {
                Box(
                    modifier = Modifier
                        .size(1.dp)
                        .testTag(
                            "${ReaderTestTags.TTS_HIGHLIGHTED_SPAN_PREFIX}" +
                                "${contentHighlight.ttsBlockIndex}_${contentHighlight.ttsStartChar}_${contentHighlight.ttsEndCharExclusive}",
                        ),
                )
            }
        }
        if (isActiveViewportPage && hasFocalHighlightOnPage) {
            Box(
                modifier = Modifier
                    .size(1.dp)
                    .testTag("${ReaderTestTags.FOCAL_HIGHLIGHTED_BLOCK_PREFIX}${contentHighlight.focalBlockIndex}"),
            )
        }

        // Running header & footer captions (suppressed on full-bleed dedicated Artbook plates).
        if (!page.isFullBleedArtbookPage) {
            val captionStyle = resolveReaderCaptionTextStyle(LocalTextStyle.current)
            val headerTagModifier = if (isActiveViewportPage) {
                Modifier.testTag(ReaderTestTags.READER_HEADER_CAPTION)
            } else {
                Modifier
            }
            val footerTagModifier = if (isActiveViewportPage) {
                Modifier.testTag(ReaderTestTags.READER_FOOTER_CAPTION)
            } else {
                Modifier
            }
            val headerTitleTagModifier = if (isActiveViewportPage) {
                Modifier.testTag(ReaderTestTags.READER_HEADER_TITLE_LABEL)
            } else {
                Modifier
            }
            val headerEndTagModifier = if (isActiveViewportPage) {
                Modifier.testTag(ReaderTestTags.READER_HEADER_END_LABEL)
            } else {
                Modifier
            }
            val footerProgressTagModifier = if (isActiveViewportPage) {
                Modifier.testTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
            } else {
                Modifier
            }
            val accentColor = MaterialTheme.colorScheme.primary
            val headerGuideModifier = buildCaptionCalibrationGuideModifier(
                enabled = activeCaptionCalibrationTarget != null && isActiveViewportPage,
                isPrimaryTarget = activeCaptionCalibrationTarget == ReaderCaptionCalibrationTarget.HEADER,
                accentColor = accentColor,
                palette = palette,
            )
            val footerGuideModifier = buildCaptionCalibrationGuideModifier(
                enabled = activeCaptionCalibrationTarget != null && isActiveViewportPage,
                isPrimaryTarget = activeCaptionCalibrationTarget == ReaderCaptionCalibrationTarget.FOOTER,
                accentColor = accentColor,
                palette = palette,
            )
            if (page.isDualColumnSpread) {
                val leftHeader = if (isRtlBunkobon) {
                    chapterTitle
                } else {
                    novelTitle.ifBlank { chapterTitle }
                }
                val rightHeader = if (isRtlBunkobon) {
                    novelTitle.ifBlank { chapterTitle }
                } else {
                    chapterTitle
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = -captionGeometry.headerLiftIntoCutoutDp)
                        .fillMaxWidth()
                        .then(headerTagModifier)
                        .padding(
                            start = captionGeometry.headerStartPaddingDp,
                            end = captionGeometry.headerEndPaddingDp,
                            top = captionGeometry.headerTopPaddingDp,
                            bottom = captionGeometry.headerBottomPaddingDp,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(headerGuideModifier),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = leftHeader,
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .then(headerTitleTagModifier),
                        )
                        Spacer(modifier = Modifier.width(36.dp))
                        Text(
                            text = rightHeader,
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .weight(1f)
                                .then(headerEndTagModifier),
                        )
                    }
                }

                val firstLogical = page.logicalStartPageIndex + 1
                val secondLogical = if (page.hasSecondaryColumnContent) {
                    page.logicalEndPageIndex + 1
                } else {
                    null
                }
                val totalLogical = page.totalLogicalPagesInChapter.coerceAtLeast(1)
                val leftFooterText = if (isRtlBunkobon) {
                    secondLogical?.let { "$it / $totalLogical" } ?: ""
                } else {
                    "$firstLogical / $totalLogical"
                }
                val rightPageNumText = if (isRtlBunkobon) {
                    "$firstLogical / $totalLogical ($progressPercent%)"
                } else if (secondLogical != null) {
                    "$secondLogical / $totalLogical ($progressPercent%)"
                } else {
                    "($progressPercent%)"
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(footerTagModifier)
                        .padding(
                            start = captionGeometry.footerStartPaddingDp,
                            end = captionGeometry.footerEndPaddingDp,
                            top = captionGeometry.footerTopPaddingDp,
                            bottom = captionGeometry.footerBottomPaddingDp,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(footerGuideModifier),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = leftFooterText,
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                            modifier = footerProgressTagModifier,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = rightPageNumText,
                                color = palette.secondaryInkColor,
                                style = captionStyle,
                            )
                            Text(
                                text = clockLabel,
                                color = palette.secondaryInkColor,
                                style = captionStyle,
                                modifier = if (isActiveViewportPage) {
                                    Modifier.testTag(ReaderTestTags.READER_CLOCK_LABEL)
                                } else {
                                    Modifier
                                },
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = -captionGeometry.headerLiftIntoCutoutDp)
                        .fillMaxWidth()
                        .then(headerTagModifier)
                        .padding(
                            start = captionGeometry.headerStartPaddingDp,
                            end = captionGeometry.headerEndPaddingDp,
                            top = captionGeometry.headerTopPaddingDp,
                            bottom = captionGeometry.headerBottomPaddingDp,
                        ),
                ) {
                    Text(
                        text = chapterTitle,
                        color = palette.secondaryInkColor,
                        style = captionStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(headerGuideModifier)
                            .then(headerTitleTagModifier),
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(footerTagModifier)
                        .padding(
                            start = captionGeometry.footerStartPaddingDp,
                            end = captionGeometry.footerEndPaddingDp,
                            top = captionGeometry.footerTopPaddingDp,
                            bottom = captionGeometry.footerBottomPaddingDp,
                        ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(footerGuideModifier),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${page.pageIndexInChapter + 1} / ${page.totalPagesInChapter} ($progressPercent%)",
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                            modifier = footerProgressTagModifier,
                        )
                        Text(
                            text = clockLabel,
                            color = palette.secondaryInkColor,
                            style = captionStyle,
                            modifier = if (isActiveViewportPage) {
                                Modifier.testTag(ReaderTestTags.READER_CLOCK_LABEL)
                            } else {
                                Modifier
                            },
                        )
                    }
                }
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val nativeCanvas = drawContext.canvas.nativeCanvas
            val accentBarWidthPx = 3.dp.toPx()
            val highlightCorner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            val keywordCorner = CornerRadius(3.dp.toPx(), 3.dp.toPx())

            // Subtle physical open-book spine binding crease on dual-column prose spreads.
            if (page.isDualColumnSpread && !page.isFullBleedArtbookPage && size.width > 4f) {
                val spineX = page.spineCenterXPx.coerceIn(2f, size.width - 2f)
                if (palette.isEinkMonochrome) {
                    drawLine(
                        color = Color(0xFFCCCCCC),
                        start = Offset(spineX, 0f),
                        end = Offset(spineX, size.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                } else {
                    val creaseHalfWidth = 18.dp.toPx().coerceAtMost(size.width * 0.12f)
                    val creaseAlpha = if (palette.isDarkPalette) 0.22f else 0.09f
                    val shadowColor = Color.Black.copy(alpha = creaseAlpha)
                    val leftStart = (spineX - creaseHalfWidth).coerceAtLeast(0f)
                    val rightEnd = (spineX + creaseHalfWidth).coerceAtMost(size.width)
                    if (spineX > leftStart) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, shadowColor),
                                startX = leftStart,
                                endX = spineX,
                            ),
                            topLeft = Offset(leftStart, 0f),
                            size = Size(spineX - leftStart, size.height),
                        )
                    }
                    if (rightEnd > spineX) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(shadowColor, Color.Transparent),
                                startX = spineX,
                                endX = rightEnd,
                            ),
                            topLeft = Offset(spineX, 0f),
                            size = Size(rightEnd - spineX, size.height),
                        )
                    }
                    drawLine(
                        color = palette.secondaryInkColor.copy(alpha = if (palette.isDarkPalette) 0.22f else 0.14f),
                        start = Offset(spineX, 0f),
                        end = Offset(spineX, size.height),
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }

            for (element in page.elements) {
                when (element) {
                    is ReaderPageElement.TitleLine -> {
                        titlePaint.textSize = element.fontSizePx
                        titlePaint.letterSpacing = 0f
                        drawHorizontalLineHighlights(
                            pageCid = page.cid,
                            blockIndex = element.blockIndex,
                            rawStartChar = element.rawStartChar,
                            lineText = element.text,
                            leadingIndentChars = 0,
                            xPx = element.xPx,
                            topYPx = element.topYPx,
                            heightPx = element.heightPx,
                            paint = titlePaint,
                            palette = palette,
                            highlight = contentHighlight,
                            accentBarWidthPx = accentBarWidthPx,
                            lineCorner = highlightCorner,
                            keywordCorner = keywordCorner,
                        )
                        nativeCanvas.drawText(
                            element.text,
                            element.xPx,
                            element.baselineYPx,
                            titlePaint,
                        )
                    }

                    is ReaderPageElement.TextLine -> {
                        bodyPaint.textSize = element.fontSizePx
                        val leadingIndent = if (element.isParagraphFirstLine) {
                            element.text.takeWhile { it == '\u3000' }.length
                        } else {
                            0
                        }
                        // Keep leading full-width paragraph indentation (\u3000\u3000) fixed at
                        // natural width when justification is active so every paragraph's opening
                        // glyph aligns vertically regardless of line slack (#284).
                        val indentOffsetPx = if (leadingIndent > 0 &&
                            leadingIndent < element.text.length &&
                            element.extraLetterSpacingPx > 0f
                        ) {
                            bodyPaint.letterSpacing = 0f
                            bodyPaint.measureText(element.text, 0, leadingIndent)
                        } else {
                            0f
                        }
                        // Android Paint.letterSpacing is measured in `em` units (`px / textSize`).
                        bodyPaint.letterSpacing = if (element.fontSizePx > 0f) {
                            element.extraLetterSpacingPx / element.fontSizePx
                        } else {
                            0f
                        }
                        val splitLeadingIndent = indentOffsetPx > 0f
                        val drawText = if (splitLeadingIndent) {
                            element.text.substring(leadingIndent)
                        } else {
                            element.text
                        }
                        drawHorizontalLineHighlights(
                            pageCid = page.cid,
                            blockIndex = element.blockIndex,
                            rawStartChar = element.rawStartChar,
                            lineText = drawText,
                            leadingIndentChars = if (splitLeadingIndent) 0 else leadingIndent,
                            leadingIndentOffsetPx = indentOffsetPx,
                            xPx = element.xPx,
                            topYPx = element.topYPx,
                            heightPx = element.heightPx,
                            paint = bodyPaint,
                            palette = palette,
                            highlight = contentHighlight,
                            accentBarWidthPx = accentBarWidthPx,
                            lineCorner = highlightCorner,
                            keywordCorner = keywordCorner,
                        )
                        nativeCanvas.drawText(
                            drawText,
                            element.xPx + indentOffsetPx,
                            element.baselineYPx,
                            bodyPaint,
                        )
                    }

                    is ReaderPageElement.VerticalColumn -> {
                        val paint = if (element.isTitleColumn) titlePaint else bodyPaint
                        paint.textSize = element.fontSizePx
                        paint.letterSpacing = 0f

                        val colHalfW = element.fontSizePx * 0.72f
                        val colTop = element.startYPx - element.fontSizePx * 0.90f
                        val colHeight = (element.verticalText.length * element.cellAdvanceYPx +
                            element.fontSizePx * 0.16f).coerceAtLeast(element.fontSizePx)

                        if (page.cid == contentHighlight.ttsCid &&
                            element.blockIndex == contentHighlight.ttsBlockIndex
                        ) {
                            drawRoundRect(
                                color = palette.ttsParagraphBgColor,
                                topLeft = Offset(element.centerXPx - colHalfW, colTop),
                                size = Size(colHalfW * 2f, colHeight),
                                cornerRadius = highlightCorner,
                            )
                            drawRect(
                                color = palette.ttsAccentBarColor,
                                topLeft = Offset(element.centerXPx - colHalfW, colTop - accentBarWidthPx),
                                size = Size(colHalfW * 2f, accentBarWidthPx),
                            )
                            if (contentHighlight.ttsStartChar >= 0 &&
                                contentHighlight.ttsEndCharExclusive > contentHighlight.ttsStartChar
                            ) {
                                val leadingIndent = if (!element.isTitleColumn && element.rawStartChar == 0) {
                                    element.verticalText.takeWhile { it == '\u3000' }.length
                                } else {
                                    0
                                }
                                val rawLenInCol = (element.verticalText.length - leadingIndent).coerceAtLeast(0)
                                val colRawStart = element.rawStartChar
                                val colRawEndExclusive = colRawStart + rawLenInCol
                                val ovStart = maxOf(contentHighlight.ttsStartChar, colRawStart)
                                val ovEnd = minOf(contentHighlight.ttsEndCharExclusive, colRawEndExclusive)
                                if (ovEnd > ovStart) {
                                    val c0 = (leadingIndent + (ovStart - colRawStart))
                                        .coerceIn(0, element.verticalText.length)
                                    val c1 = (leadingIndent + (ovEnd - colRawStart))
                                        .coerceIn(c0, element.verticalText.length)
                                    val y0 = element.startYPx + c0 * element.cellAdvanceYPx - element.fontSizePx * 0.88f
                                    val yH = ((c1 - c0) * element.cellAdvanceYPx + element.fontSizePx * 0.12f)
                                        .coerceAtLeast(element.fontSizePx)
                                    drawRoundRect(
                                        color = palette.ttsSentenceBgColor,
                                        topLeft = Offset(element.centerXPx - colHalfW * 0.94f, y0),
                                        size = Size(colHalfW * 1.88f, yH),
                                        cornerRadius = keywordCorner,
                                    )
                                }
                            }
                        }

                        if (page.cid == contentHighlight.focalCid &&
                            element.blockIndex == contentHighlight.focalBlockIndex
                        ) {
                            drawRoundRect(
                                color = palette.focalParagraphBgColor,
                                topLeft = Offset(element.centerXPx - colHalfW, colTop),
                                size = Size(colHalfW * 2f, colHeight),
                                cornerRadius = highlightCorner,
                            )
                            if (contentHighlight.focalStartChar >= 0 &&
                                contentHighlight.focalEndCharExclusive > contentHighlight.focalStartChar
                            ) {
                                val leadingIndent = if (!element.isTitleColumn && element.rawStartChar == 0) {
                                    element.verticalText.takeWhile { it == '\u3000' }.length
                                } else {
                                    0
                                }
                                val rawLenInCol = (element.verticalText.length - leadingIndent).coerceAtLeast(0)
                                val colRawStart = element.rawStartChar
                                val colRawEndExclusive = colRawStart + rawLenInCol
                                val ovStart = maxOf(contentHighlight.focalStartChar, colRawStart)
                                val ovEnd = minOf(contentHighlight.focalEndCharExclusive, colRawEndExclusive)
                                if (ovEnd > ovStart) {
                                    val c0 = (leadingIndent + (ovStart - colRawStart))
                                        .coerceIn(0, element.verticalText.length)
                                    val c1 = (leadingIndent + (ovEnd - colRawStart))
                                        .coerceIn(c0, element.verticalText.length)
                                    val y0 = element.startYPx + c0 * element.cellAdvanceYPx - element.fontSizePx * 0.88f
                                    val yH = ((c1 - c0) * element.cellAdvanceYPx + element.fontSizePx * 0.12f)
                                        .coerceAtLeast(element.fontSizePx)
                                    drawRoundRect(
                                        color = palette.focalKeywordBgColor,
                                        topLeft = Offset(element.centerXPx - colHalfW * 0.94f, y0),
                                        size = Size(colHalfW * 1.88f, yH),
                                        cornerRadius = keywordCorner,
                                    )
                                }
                            }
                        }

                        var cellY = element.startYPx
                        for (index in element.verticalText.indices) {
                            val glyph = element.verticalText.substring(index, index + 1)
                            val glyphW = paint.measureText(glyph).takeIf { it > 0f }
                                ?: element.fontSizePx
                            nativeCanvas.drawText(
                                glyph,
                                element.centerXPx - glyphW * 0.5f,
                                cellY,
                                paint,
                            )
                            cellY += element.cellAdvanceYPx
                        }
                    }

                    is ReaderPageElement.ImageSlot -> {
                        // Rendered by interactive AsyncImage overlay below.
                    }
                }
            }
        }

        // Inline / full-bleed `<!--image-->` illustration overlays.
        // Single taps pass through to the reader's nine-zone tap / HUD toggle handler;
        // the Material 3 bottom-right corner button or a long press opens the lightbox.
        for (element in page.elements) {
            if (element is ReaderPageElement.ImageSlot) {
                key(element.imageIndexInChapter, element.imageUrl) {
                    val isStandaloneFullBleedPlate = page.isFullBleedArtbookPage &&
                        page.elements.size == 1 &&
                        element.isFullBleedArtbookSlot
                    val slotModifier = if (isStandaloneFullBleedPlate) {
                        // Standalone artbook plate has no header/footer/text/spine on the page, so
                        // give the decoded image the full viewport to fit naturally (e.g. wide
                        // double-page spreads span both columns on tablets, tall plates fill phone
                        // height) while `ReaderInlineIllustrationCard` hugs its exact fitted bounds.
                        Modifier.fillMaxSize()
                    } else {
                        val widthDp = with(density) { element.widthPx.toDp() }
                        val heightDp = with(density) { element.heightPx.toDp() }
                        Modifier
                            .offset {
                                IntOffset(
                                    x = element.leftPx.roundToInt(),
                                    y = element.topPx.roundToInt(),
                                )
                            }
                            .size(width = widthDp, height = heightDp)
                    }
                    ReaderInlineIllustrationCard(
                        imageUrl = element.imageUrl,
                        imageIndexInChapter = element.imageIndexInChapter,
                        palette = palette,
                        shape = MaterialTheme.shapes.small,
                        surfaceAlpha = 0.4f,
                        onOpenLightbox = {
                            onIllustrationClicked(element.imageUrl, element.imageIndexInChapter)
                        },
                        cornerRadiusDp = if (palette.isEinkMonochrome) 4f else 8f,
                        hostCid = page.cid,
                        isHostVisibleForAnchor = isActiveViewportPage,
                        isArtworkHiddenForLightbox = hiddenIllustrationKey == (page.cid to element.imageIndexInChapter),
                        illustrationAnchorRegistry = illustrationAnchorRegistry,
                        onOpenLightboxWithAnchor = onIllustrationClickedWithAnchor?.let { callback ->
                            { anchor -> callback(element.imageUrl, element.imageIndexInChapter, anchor) }
                        },
                        modifier = slotModifier,
                    )
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHorizontalLineHighlights(
    pageCid: Int,
    blockIndex: Int,
    rawStartChar: Int,
    lineText: String,
    leadingIndentChars: Int,
    leadingIndentOffsetPx: Float = 0f,
    xPx: Float,
    topYPx: Float,
    heightPx: Float,
    paint: AndroidPaint,
    palette: ReaderVisualPalette,
    highlight: ReaderContentHighlight,
    accentBarWidthPx: Float,
    lineCorner: CornerRadius,
    keywordCorner: CornerRadius,
) {
    val isTtsBlock = pageCid == highlight.ttsCid && blockIndex == highlight.ttsBlockIndex
    val isFocalBlock = pageCid == highlight.focalCid && blockIndex == highlight.focalBlockIndex
    if (!isTtsBlock && !isFocalBlock) return

    val lineWidthPx = (leadingIndentOffsetPx + paint.measureText(lineText)).coerceAtLeast(paint.textSize)

    if (isTtsBlock) {
        drawRoundRect(
            color = palette.ttsParagraphBgColor,
            topLeft = Offset((xPx - 4f).coerceAtLeast(0f), topYPx - 2f),
            size = Size(lineWidthPx + 8f, heightPx + 4f),
            cornerRadius = lineCorner,
        )
        drawRect(
            color = palette.ttsAccentBarColor,
            topLeft = Offset((xPx - 8f).coerceAtLeast(0f), topYPx),
            size = Size(accentBarWidthPx, heightPx),
        )
        if (highlight.ttsStartChar >= 0 && highlight.ttsEndCharExclusive > highlight.ttsStartChar) {
            val rawLenInLine = (lineText.length - leadingIndentChars).coerceAtLeast(0)
            val lineRawEndExclusive = rawStartChar + rawLenInLine
            val ovStart = maxOf(highlight.ttsStartChar, rawStartChar)
            val ovEnd = minOf(highlight.ttsEndCharExclusive, lineRawEndExclusive)
            if (ovEnd > ovStart) {
                val subStart = (leadingIndentChars + (ovStart - rawStartChar)).coerceIn(0, lineText.length)
                val subEnd = (leadingIndentChars + (ovEnd - rawStartChar)).coerceIn(subStart, lineText.length)
                val startOffsetX = leadingIndentOffsetPx +
                    if (subStart > 0) paint.measureText(lineText, 0, subStart) else 0f
                val endOffsetX = leadingIndentOffsetPx + paint.measureText(lineText, 0, subEnd)
                val spanWidth = (endOffsetX - startOffsetX).coerceAtLeast(paint.textSize * 0.45f)
                drawRoundRect(
                    color = palette.ttsSentenceBgColor,
                    topLeft = Offset(xPx + startOffsetX - 2f, topYPx - 1f),
                    size = Size(spanWidth + 4f, heightPx + 2f),
                    cornerRadius = keywordCorner,
                )
                drawRect(
                    color = palette.ttsAccentBarColor,
                    topLeft = Offset(xPx + startOffsetX, topYPx + heightPx - 2f),
                    size = Size(spanWidth, 2f),
                )
            }
        }
    }

    if (isFocalBlock) {
        drawRoundRect(
            color = palette.focalParagraphBgColor,
            topLeft = Offset((xPx - 4f).coerceAtLeast(0f), topYPx - 2f),
            size = Size(lineWidthPx + 8f, heightPx + 4f),
            cornerRadius = lineCorner,
        )
        drawRect(
            color = palette.focalAccentBarColor,
            topLeft = Offset((xPx - 8f).coerceAtLeast(0f), topYPx),
            size = Size(accentBarWidthPx, heightPx),
        )

        if (highlight.focalStartChar >= 0 && highlight.focalEndCharExclusive > highlight.focalStartChar) {
            val rawLenInLine = (lineText.length - leadingIndentChars).coerceAtLeast(0)
            val lineRawEndExclusive = rawStartChar + rawLenInLine
            val ovStart = maxOf(highlight.focalStartChar, rawStartChar)
            val ovEnd = minOf(highlight.focalEndCharExclusive, lineRawEndExclusive)
            if (ovEnd > ovStart) {
                val subStart = (leadingIndentChars + (ovStart - rawStartChar)).coerceIn(0, lineText.length)
                val subEnd = (leadingIndentChars + (ovEnd - rawStartChar)).coerceIn(subStart, lineText.length)
                val startOffsetX = leadingIndentOffsetPx +
                    if (subStart > 0) paint.measureText(lineText, 0, subStart) else 0f
                val endOffsetX = leadingIndentOffsetPx + paint.measureText(lineText, 0, subEnd)
                val spanWidth = (endOffsetX - startOffsetX).coerceAtLeast(paint.textSize * 0.45f)
                drawRoundRect(
                    color = palette.focalKeywordBgColor,
                    topLeft = Offset(xPx + startOffsetX - 2f, topYPx - 1f),
                    size = Size(spanWidth + 4f, heightPx + 2f),
                    cornerRadius = keywordCorner,
                )
                drawRect(
                    color = palette.focalAccentBarColor,
                    topLeft = Offset(xPx + startOffsetX, topYPx + heightPx - 2f),
                    size = Size(spanWidth, 2f),
                )
            }
        }
    }
}

/**
 * Mode 4 (`上下卷轴`): Immersive full-screen edge-to-edge continuous vertical scrolling delegate
 * rendering structured `ChapterBlock`s with imperative scrubber/search/bookmark/TTS jumps and
 * inline paragraph + keyword highlighting (`Issue #291`).
 *
 * - Normal reading hides persistent header/footer banners completely and lets scrolled prose flow
 *   vertically across the entire physical screen (including top display-cutout bands), while
 *   horizontal safe insets (`displayCutout ∪ waterfall`) keep text clear of landscape cutouts and
 *   curved side flanks.
 * - Top/bottom safe insets, large rounded-corner clearances, and `pageEdgeDistanceDp` live inside
 *   `LazyColumn.contentPadding` so chapter start/end and restored anchors are always framed cleanly.
 * - When the user explicitly opens Caption Calibration (`activeCaptionCalibrationTarget != null`),
 *   transparent header/footer guide overlays appear temporarily so paged-mode caption margins can
 *   still be calibrated live without any opaque banner backdrop.
 */
@Composable
private fun ContinuousScrollReaderDelegate(
    snapshot: ReaderWindowSnapshot,
    palette: ReaderVisualPalette,
    clockLabel: String,
    contentHighlight: ReaderContentHighlight,
    jumpCommand: ContinuousScrollJumpCommand?,
    contentSafeInsets: WindowInsets,
    isInMultiWindowMode: Boolean = false,
    displayCornerRadiiPx: ReaderDisplayCornerRadiiPx = ReaderDisplayCornerRadiiPx.Zero,
    captionGeometry: ResolvedReaderCaptionGeometry = ResolvedReaderCaptionGeometry.defaultForDensity(LocalDensity.current),
    activeCaptionCalibrationTarget: ReaderCaptionCalibrationTarget? = null,
    fontSizeSp: Int,
    lineDistanceDp: Int,
    paragraphDistanceDp: Int,
    pageEdgeDistanceDp: Int,
    justifyText: Boolean = Wenku8UserPreferences.DEFAULT_READER_TEXT_JUSTIFY_ENABLED,
    onToggleHud: () -> Unit,
    onIllustrationClicked: (imageUrl: String, imageIndexInChapter: Int) -> Unit,
    onIllustrationClickedWithAnchor: ((imageUrl: String, imageIndexInChapter: Int, anchor: ArtbookSourceAnchor?) -> Unit)? = null,
    hiddenIllustrationKey: Pair<Int, Int>? = null,
    illustrationAnchorRegistry: ReaderIllustrationAnchorRegistry? = null,
    onAnchorChanged: (ReadingAnchor, Float) -> Unit,
    onUserManualScroll: () -> Unit = {},
    onRequestNextChapter: () -> Unit,
    onRequestPrevChapter: () -> Unit,
    onRetryFailedSlot: (cid: Int) -> Unit,
    onOpenNetworkDiagnostics: () -> Unit,
    onOpenChapterInBrowser: (url: String) -> Unit = {},
    onParagraphLongPressed: ((cid: Int, blockIndex: Int) -> Unit)? = null,
) {
    val currentSlot = snapshot.currentSlot
    if (currentSlot !is ChapterWindowSlot.Loaded) {
        val fallbackRes = snapshot.resolveVirtualPage(snapshot.activeVirtualPageIndex)
        if (fallbackRes != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(contentSafeInsets),
            ) {
                ReaderResolvedPageSurface(
                    resolution = fallbackRes,
                    palette = palette,
                    clockLabel = clockLabel,
                    contentHighlight = contentHighlight,
                    isActiveViewportPage = true,
                    captionGeometry = captionGeometry,
                    activeCaptionCalibrationTarget = activeCaptionCalibrationTarget,
                    onIllustrationClicked = onIllustrationClicked,
                    onIllustrationClickedWithAnchor = onIllustrationClickedWithAnchor,
                    hiddenIllustrationKey = hiddenIllustrationKey,
                    illustrationAnchorRegistry = illustrationAnchorRegistry,
                    onRetryFailedSlot = onRetryFailedSlot,
                    onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
                    onOpenChapterInBrowser = onOpenChapterInBrowser,
                    onParagraphLongPressed = onParagraphLongPressed,
                )
            }
        }
        return
    }

    val ast = currentSlot.layout.ast
    val blockItemOffset = if (snapshot.prevSlot != null) 1 else 0
    val initialItemIndex = remember(ast.cid) {
        val commandTarget = jumpCommand?.takeIf { it.cid == ast.cid }?.paragraphIndex
        val anchorBlock = commandTarget ?: snapshot.activeReaderPage?.startAnchor?.paragraphIndex ?: 0
        val blockPos = ast.blocks.indexOfFirst { it.blockIndex >= anchorBlock }
            .let { if (it >= 0) it else 0 }
        (blockItemOffset + blockPos).coerceAtLeast(0)
    }
    val listState = key(ast.cid) {
        rememberLazyListState(initialFirstVisibleItemIndex = initialItemIndex)
    }
    val customFontFamily = remember(palette.customTypeface) {
        when {
            palette.customTypeface === Typeface.SERIF -> FontFamily.Serif
            palette.customTypeface != null -> FontFamily(palette.customTypeface)
            else -> FontFamily.SansSerif
        }
    }

    val latestOnUserManualScroll by rememberUpdatedState(onUserManualScroll)
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                latestOnUserManualScroll()
            }
        }
    }

    // Execute programmatic jumps from HUD scrubber, In-Book Search, Bookmarks, Undo Pill, Volume Keys, and TTS!
    LaunchedEffect(jumpCommand?.revision, ast.cid, blockItemOffset) {
        val cmd = jumpCommand ?: return@LaunchedEffect
        if (cmd.cid != ast.cid || ast.blocks.isEmpty()) return@LaunchedEffect
        val blockPos = ast.blocks.indexOfFirst { it.blockIndex >= cmd.paragraphIndex }
            .let { if (it >= 0) it else ast.blocks.lastIndex }
        val targetItemIndex = (blockItemOffset + blockPos).coerceAtLeast(0)
        listState.animateScrollToItemSafely(
            index = targetItemIndex,
            preferImmediate = !cmd.animated,
        )
    }

    val currentBlockPosAndProgress by remember(ast, listState, blockItemOffset) {
        derivedStateOf {
            if (ast.blocks.isEmpty()) {
                0 to 1f
            } else {
                val reachedBottom = !listState.canScrollForward && listState.canScrollBackward
                val blockPos = if (reachedBottom) {
                    ast.blocks.lastIndex
                } else {
                    (listState.firstVisibleItemIndex - blockItemOffset).coerceIn(0, ast.blocks.lastIndex)
                }
                val progress = if (ast.blocks.size <= 1) {
                    1f
                } else {
                    (blockPos.toFloat() / (ast.blocks.size - 1).toFloat()).coerceIn(0f, 1f)
                }
                blockPos to progress
            }
        }
    }

    LaunchedEffect(ast.cid, listState, blockItemOffset) {
        snapshotFlow { currentBlockPosAndProgress }
            .distinctUntilChanged()
            .collect { (blockPos, progress) ->
                val block = ast.blocks.getOrNull(blockPos)
                if (block != null) {
                    val permille = (progress * 1000f).roundToInt().coerceIn(0, 1000)
                    onAnchorChanged(
                        ReadingAnchor(
                            paragraphIndex = block.blockIndex,
                            charOffset = 0,
                            progressPermille = permille,
                        ),
                        progress,
                    )
                }
            }
    }

    val chapterHeaderTitle = remember(currentSlot.chapter) {
        "${currentSlot.chapter.volumeTitle} · ${currentSlot.chapter.chapterTitle}".trim(' ', '·')
    }
    val progressPercent = ((currentBlockPosAndProgress.second * 100f).roundToInt()).coerceIn(0, 100)
    val density = LocalDensity.current
    val scrollTitleStyle = resolveReaderFlowTitleTextStyle(
        baseStyle = LocalTextStyle.current,
        fontSizeSp = fontSizeSp,
    ).copy(fontFamily = customFontFamily)
    val scrollBodyStyle = resolveReaderFlowBodyTextStyle(
        baseStyle = LocalTextStyle.current,
        fontSizeSp = fontSizeSp,
        lineDistanceDp = lineDistanceDp,
        density = density,
        justifyText = justifyText,
    ).copy(fontFamily = customFontFamily)

    val maxReadableWidthDp = resolveContinuousScrollMaxReadableWidthDp(
        fontSizeSp = fontSizeSp,
        pageEdgeDistanceDp = pageEdgeDistanceDp,
    )

    // In fullscreen vertical scroll, only horizontal safe insets (`displayCutout ∪ waterfall`)
    // and desktop `captionBar` constrain the outer viewport so scrolled prose can flow naturally
    // across the full physical height (including top punch-hole cutouts). Multi-window keeps all
    // 4 safe edges outside permanent system bars (`Issue #291`).
    val safeWithWaterfallInsets = contentSafeInsets.union(WindowInsets.waterfall)
    val outerContainerInsets = if (isInMultiWindowMode) {
        safeWithWaterfallInsets
    } else {
        safeWithWaterfallInsets
            .only(WindowInsetsSides.Horizontal)
            .union(WindowInsets.captionBar)
    }
    val outerLeftPx = outerContainerInsets.getLeft(density, LayoutDirection.Ltr)
    val outerRightPx = outerContainerInsets.getRight(density, LayoutDirection.Ltr)
    val outerTopPx = outerContainerInsets.getTop(density)
    val outerBottomPx = outerContainerInsets.getBottom(density)
    val remainingTopSafePx = (safeWithWaterfallInsets.getTop(density) - outerTopPx).coerceAtLeast(0)
    val remainingBottomSafePx = (safeWithWaterfallInsets.getBottom(density) - outerBottomPx).coerceAtLeast(0)

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(outerContainerInsets)
                .pointerInput(onToggleHud) {
                    detectTapGestures { onToggleHud() }
                },
        ) {
            LazyColumn(
                state = listState,
                contentPadding = resolveContinuousScrollEdgeToEdgeContentPadding(
                    pageEdgeDistanceDp = pageEdgeDistanceDp,
                    density = density,
                    remainingTopSafeInsetPx = remainingTopSafePx,
                    remainingBottomSafeInsetPx = remainingBottomSafePx,
                    outerLeftSafeInsetPx = outerLeftPx,
                    outerRightSafeInsetPx = outerRightPx,
                    outerTopSafeInsetPx = outerTopPx,
                    outerBottomSafeInsetPx = outerBottomPx,
                    containerWidthDp = maxWidth,
                    maxReadableWidthDp = maxReadableWidthDp,
                    cornerRadiiPx = displayCornerRadiiPx,
                    fontSizeSp = fontSizeSp,
                ),
                verticalArrangement = Arrangement.spacedBy(paragraphDistanceDp.coerceAtLeast(0).dp),
                modifier = Modifier
                    .widthIn(max = maxReadableWidthDp)
                    .fillMaxSize()
                    .testTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST),
            ) {
            if (snapshot.prevSlot != null) {
                item(key = "prev_chapter_btn_${ast.cid}") {
                    OutlinedButton(
                        onClick = onRequestPrevChapter,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "▲ 上一章：${snapshot.prevSlot.chapter.chapterTitle}",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            items(
                items = ast.blocks,
                key = { block -> "${ast.cid}_${block.blockIndex}" },
            ) { block ->
                val isTtsHighlighted = ast.cid == contentHighlight.ttsCid &&
                    block.blockIndex == contentHighlight.ttsBlockIndex
                val isFocalHighlighted = ast.cid == contentHighlight.focalCid &&
                    block.blockIndex == contentHighlight.focalBlockIndex

                val blockHighlightModifier = Modifier
                    .let { base ->
                        if (isTtsHighlighted || isFocalHighlighted) {
                            val bg = if (isTtsHighlighted) {
                                palette.ttsParagraphBgColor
                            } else {
                                palette.focalParagraphBgColor
                            }
                            val barColor = if (isTtsHighlighted) {
                                palette.ttsAccentBarColor
                            } else {
                                palette.focalAccentBarColor
                            }
                            base
                                .clip(MaterialTheme.shapes.extraSmall)
                                .background(bg)
                                .drawBehind {
                                    drawRect(
                                        color = barColor,
                                        topLeft = Offset.Zero,
                                        size = Size(3.dp.toPx(), size.height),
                                    )
                                }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        } else {
                            base
                        }
                    }
                    .let { mod ->
                        if (isTtsHighlighted) {
                            mod.testTag("${ReaderTestTags.TTS_HIGHLIGHTED_BLOCK_PREFIX}${block.blockIndex}")
                        } else {
                            mod
                        }
                    }
                    .let { mod ->
                        if (isFocalHighlighted && !isTtsHighlighted) {
                            mod.testTag("${ReaderTestTags.FOCAL_HIGHLIGHTED_BLOCK_PREFIX}${block.blockIndex}")
                        } else {
                            mod
                        }
                    }

                Box(modifier = Modifier.fillMaxWidth()) {
                    if (isTtsHighlighted && isFocalHighlighted) {
                        // Emit secondary marker when both TTS and Search/Bookmark target the exact same block.
                        Box(
                            modifier = Modifier
                                .size(1.dp)
                                .testTag("${ReaderTestTags.FOCAL_HIGHLIGHTED_BLOCK_PREFIX}${block.blockIndex}"),
                        )
                    }
                    if (isTtsHighlighted &&
                        contentHighlight.ttsStartChar >= 0 &&
                        contentHighlight.ttsEndCharExclusive > contentHighlight.ttsStartChar
                    ) {
                        Box(
                            modifier = Modifier
                                .size(1.dp)
                                .testTag(
                                    "${ReaderTestTags.TTS_HIGHLIGHTED_SPAN_PREFIX}" +
                                        "${block.blockIndex}_${contentHighlight.ttsStartChar}_${contentHighlight.ttsEndCharExclusive}",
                                ),
                        )
                    }
                    when (block) {
                        is ChapterBlock.TitleBlock -> {
                            val annotatedTitle = buildHighlightedScrollText(
                                displayText = block.title,
                                indentLength = 0,
                                isTtsBlock = isTtsHighlighted,
                                ttsStartChar = contentHighlight.ttsStartChar,
                                ttsEndCharExclusive = contentHighlight.ttsEndCharExclusive,
                                isFocalBlock = isFocalHighlighted,
                                focalStartChar = contentHighlight.focalStartChar,
                                focalEndCharExclusive = contentHighlight.focalEndCharExclusive,
                                palette = palette,
                            )
                            Text(
                                text = annotatedTitle,
                                color = palette.primaryInkColor,
                                style = scrollTitleStyle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (onParagraphLongPressed != null) {
                                            Modifier.readerTextBlockLongPress(
                                                key = ast.cid to block.blockIndex,
                                                onLongPress = { onParagraphLongPressed(ast.cid, block.blockIndex) },
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .padding(top = 8.dp, bottom = 8.dp)
                                    .then(blockHighlightModifier),
                            )
                        }

                        is ChapterBlock.ParagraphBlock -> {
                            val annotatedBody = buildHighlightedScrollText(
                                displayText = block.formattedText,
                                indentLength = block.indentLength,
                                isTtsBlock = isTtsHighlighted,
                                ttsStartChar = contentHighlight.ttsStartChar,
                                ttsEndCharExclusive = contentHighlight.ttsEndCharExclusive,
                                isFocalBlock = isFocalHighlighted,
                                focalStartChar = contentHighlight.focalStartChar,
                                focalEndCharExclusive = contentHighlight.focalEndCharExclusive,
                                palette = palette,
                            )
                            Text(
                                text = annotatedBody,
                                color = palette.primaryInkColor,
                                style = scrollBodyStyle,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (onParagraphLongPressed != null) {
                                            Modifier.readerTextBlockLongPress(
                                                key = ast.cid to block.blockIndex,
                                                onLongPress = { onParagraphLongPressed(ast.cid, block.blockIndex) },
                                            )
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .then(blockHighlightModifier),
                            )
                        }

                        is ChapterBlock.IllustrationBlock -> {
                            val cachedRatio = ReaderIllustrationAspectRatioCache.observe(block.imageUrl)
                            var localResolvedRatio by remember(block.imageUrl) { mutableStateOf<Float?>(null) }
                            val ratio = (localResolvedRatio ?: cachedRatio ?: block.cachedAspectRatio ?: 0.71f)
                                .coerceIn(0.25f, 4.0f)
                            ReaderInlineIllustrationCard(
                                imageUrl = block.imageUrl,
                                imageIndexInChapter = block.imageIndexInChapter,
                                palette = palette,
                                shape = MaterialTheme.shapes.medium,
                                surfaceAlpha = 0.5f,
                                onOpenLightbox = {
                                    onIllustrationClicked(block.imageUrl, block.imageIndexInChapter)
                                },
                                cornerRadiusDp = if (palette.isEinkMonochrome) 6f else 16f,
                                hostCid = ast.cid,
                                isHostVisibleForAnchor = true,
                                isArtworkHiddenForLightbox = hiddenIllustrationKey == (ast.cid to block.imageIndexInChapter),
                                illustrationAnchorRegistry = illustrationAnchorRegistry,
                                onOpenLightboxWithAnchor = onIllustrationClickedWithAnchor?.let { callback ->
                                    { anchor -> callback(block.imageUrl, block.imageIndexInChapter, anchor) }
                                },
                                onImageAspectRatioResolved = { aspect ->
                                    localResolvedRatio = aspect
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(ratio),
                            )
                        }
                    }
                }
            }

            if (snapshot.nextSlot != null) {
                item(key = "next_chapter_btn_${ast.cid}") {
                    Button(
                        onClick = onRequestNextChapter,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) {
                        Text(
                            text = "下一章：${snapshot.nextSlot.chapter.chapterTitle} ▼",
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            }
        }

        // Running header & footer banners are intentionally omitted during immersive continuous
        // scrolling (`Issue #291`); only mount transparent calibration guides while the user
        // actively adjusts paged-mode caption margins inside the live calibration card.
        if (activeCaptionCalibrationTarget != null) {
            val scrollCaptionStyle = resolveReaderCaptionTextStyle(LocalTextStyle.current)
            val scrollAccentColor = MaterialTheme.colorScheme.primary
            val scrollHeaderGuideModifier = buildCaptionCalibrationGuideModifier(
                enabled = true,
                isPrimaryTarget = activeCaptionCalibrationTarget == ReaderCaptionCalibrationTarget.HEADER,
                accentColor = scrollAccentColor,
                palette = palette,
            )
            val scrollFooterGuideModifier = buildCaptionCalibrationGuideModifier(
                enabled = true,
                isPrimaryTarget = activeCaptionCalibrationTarget == ReaderCaptionCalibrationTarget.FOOTER,
                accentColor = scrollAccentColor,
                palette = palette,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(contentSafeInsets),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = -captionGeometry.headerLiftIntoCutoutDp)
                        .fillMaxWidth()
                        .testTag(ReaderTestTags.READER_HEADER_CAPTION),
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = maxReadableWidthDp)
                            .fillMaxWidth()
                            .padding(
                                start = captionGeometry.headerStartPaddingDp,
                                end = captionGeometry.headerEndPaddingDp,
                                top = captionGeometry.headerTopPaddingDp,
                                bottom = captionGeometry.headerBottomPaddingDp,
                            ),
                    ) {
                        Text(
                            text = chapterHeaderTitle,
                            color = palette.secondaryInkColor,
                            style = scrollCaptionStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(scrollHeaderGuideModifier)
                                .testTag(ReaderTestTags.READER_HEADER_TITLE_LABEL),
                        )
                    }
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .testTag(ReaderTestTags.READER_FOOTER_CAPTION),
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = maxReadableWidthDp)
                            .fillMaxWidth()
                            .padding(
                                start = captionGeometry.footerStartPaddingDp,
                                end = captionGeometry.footerEndPaddingDp,
                                top = captionGeometry.footerTopPaddingDp,
                                bottom = captionGeometry.footerBottomPaddingDp,
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(scrollFooterGuideModifier),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "阅读进度 $progressPercent%",
                                color = palette.secondaryInkColor,
                                style = scrollCaptionStyle,
                                modifier = Modifier.testTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL),
                            )
                            Text(
                                text = clockLabel,
                                color = palette.secondaryInkColor,
                                style = scrollCaptionStyle,
                                modifier = Modifier.testTag(ReaderTestTags.READER_CLOCK_LABEL),
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun buildCaptionCalibrationGuideModifier(
    enabled: Boolean,
    isPrimaryTarget: Boolean,
    accentColor: Color,
    palette: ReaderVisualPalette,
): Modifier {
    if (!enabled) return Modifier
    val guideShape = RoundedCornerShape(4.dp)
    val fillColor = when {
        palette.isEinkMonochrome -> palette.secondaryInkColor.copy(alpha = if (isPrimaryTarget) 0.14f else 0.04f)
        isPrimaryTarget -> accentColor.copy(alpha = 0.18f)
        else -> palette.secondaryInkColor.copy(alpha = 0.08f)
    }
    val borderColor = when {
        palette.isEinkMonochrome -> palette.secondaryInkColor.copy(alpha = if (isPrimaryTarget) 0.9f else 0.35f)
        isPrimaryTarget -> accentColor.copy(alpha = 0.85f)
        else -> palette.secondaryInkColor.copy(alpha = 0.28f)
    }
    val borderWidth = if (isPrimaryTarget) 1.5.dp else 1.dp
    return Modifier
        .clip(guideShape)
        .background(fillColor)
        .border(
            width = borderWidth,
            color = borderColor,
            shape = guideShape,
        )
}

internal val CONTINUOUS_SCROLL_MAX_READABLE_WIDTH_DP = 680.dp
internal val CONTINUOUS_SCROLL_LARGE_FONT_MAX_READABLE_WIDTH_DP = 1080.dp

internal data class ReaderIllustrationBadgeStyle(
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val outerHaloColor: Color,
    val borderWidth: Dp,
    val shadowElevation: Dp,
)

/**
 * Resolves Material 3 overlay colors for the inline illustration corner lightbox button so it
 * stays unmistakably legible across pure-white illustrations, pure-black illustrations, and
 * monochrome E-Ink panels (zero grey dithering on E-Ink).
 */
internal fun resolveReaderIllustrationBadgeStyle(
    isEinkMode: Boolean,
    einkSurfaceColor: Color,
    einkContentColor: Color,
    einkBorderColor: Color,
): ReaderIllustrationBadgeStyle = if (isEinkMode) {
    ReaderIllustrationBadgeStyle(
        containerColor = einkSurfaceColor,
        contentColor = einkContentColor,
        borderColor = einkBorderColor,
        outerHaloColor = einkSurfaceColor,
        borderWidth = 1.5.dp,
        shadowElevation = 0.dp,
    )
} else {
    ReaderIllustrationBadgeStyle(
        containerColor = Color(0xA812151C),
        contentColor = Color(0xFFF8FAFC),
        borderColor = Color(0x73FFFFFF),
        outerHaloColor = Color.Transparent,
        borderWidth = 1.dp,
        shadowElevation = 3.dp,
    )
}

/**
 * Detects a stationary single-finger long press to open the full-screen Artbook lightbox
 * WITHOUT consuming `down`, drag, or short-tap `up` events so single taps pass straight through
 * to the reader's nine-zone tap / HUD toggle handlers with zero delay (no double-tap gesture).
 */
private fun Modifier.readerIllustrationLongPress(
    key: Any?,
    onLongPress: () -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Main,
        )
        if (down.isConsumed) return@awaitEachGesture

        val pointerId = down.id
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

        var cancelledOrReleasedBeforeTimeout = false
        withTimeoutOrNull(longPressTimeoutMs) {
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Main)
                if (event.changes.count { it.pressed } > 1) {
                    cancelledOrReleasedBeforeTimeout = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == pointerId }
                if (change == null || !change.pressed || change.isConsumed) {
                    cancelledOrReleasedBeforeTimeout = true
                    break
                }
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                    cancelledOrReleasedBeforeTimeout = true
                    break
                }
            }
        }

        if (!cancelledOrReleasedBeforeTimeout) {
            onLongPress()
            while (true) {
                val event = awaitPointerEvent(pass = PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                change.consume()
                if (!change.pressed) break
            }
        }
    }
}

/**
 * Bounded thread-safe in-memory cache of decoded illustration aspect ratios (`width / height`),
 * normalized across Wenku8 image mirror URLs so revisited pages and lightbox-to-reader transitions
 * immediately fit inline illustration frames and corner badges to exact image bounds on Frame 0.
 */
internal object ReaderIllustrationAspectRatioCache {
    private const val MAX_ENTRIES = 256
    private val cache = LruCache<String, Float>(MAX_ENTRIES)
    private var revision by mutableIntStateOf(0)

    private fun normalizeKey(imageUrl: String): String {
        val trimmed = imageUrl.trim()
        if (trimmed.isEmpty()) return ""
        return WenkuImageRequests.canonicalIllustrationCacheKey(trimmed) ?: trimmed
    }

    /**
     * Reactive lookup for Composables: subscribes the caller to cache updates so an already-composed
     * reader page immediately adopts an illustration's true aspect ratio once decoded in the
     * lightbox or another page slot.
     */
    fun observe(imageUrl: String): Float? {
        @Suppress("UNUSED_VARIABLE")
        val currentRevision = revision
        return get(imageUrl)
    }

    fun get(imageUrl: String): Float? {
        val key = normalizeKey(imageUrl)
        if (key.isEmpty()) return null
        return synchronized(cache) { cache.get(key) }
    }

    fun put(imageUrl: String, aspectRatio: Float) {
        val key = normalizeKey(imageUrl)
        if (key.isEmpty() || !aspectRatio.isFinite() || aspectRatio <= 0.05f) return
        val changed = synchronized(cache) {
            val previous = cache.get(key)
            cache.put(key, aspectRatio)
            previous == null || abs(previous - aspectRatio) > 0.001f
        }
        if (changed) {
            revision++
        }
    }

    fun clear() {
        synchronized(cache) { cache.evictAll() }
        revision++
    }
}

/**
 * Resolves the displayed aspect ratio (`width / height`) of a loaded Coil image, preferring
 * [painterIntrinsicSize] (which matches `ContentScale.Fit` exactly) with fallback to raw image
 * dimensions.
 */
internal fun resolveLoadedImageAspectRatio(
    imageWidth: Int,
    imageHeight: Int,
    painterIntrinsicSize: Size,
): Float? {
    if (painterIntrinsicSize.isSpecified &&
        painterIntrinsicSize.width.isFinite() &&
        painterIntrinsicSize.height.isFinite() &&
        painterIntrinsicSize.width > 0f &&
        painterIntrinsicSize.height > 0f
    ) {
        val ratio = painterIntrinsicSize.width / painterIntrinsicSize.height
        if (ratio.isFinite() && ratio > 0.05f) return ratio
    }
    if (imageWidth > 0 && imageHeight > 0) {
        val ratio = imageWidth.toFloat() / imageHeight.toFloat()
        if (ratio.isFinite() && ratio > 0.05f) return ratio
    }
    return null
}

/**
 * Computes the exact pixel dimensions painted by `ContentScale.Fit` inside a container slot of
 * `[containerWidthPx] × [containerHeightPx]` for an image with [imageAspectRatio]. When the image
 * aspect ratio is not yet known (`null` or invalid), falls back to filling the slot.
 */
internal fun computeFittedIllustrationSize(
    containerWidthPx: Float,
    containerHeightPx: Float,
    imageAspectRatio: Float?,
): Size {
    val safeW = containerWidthPx.coerceAtLeast(1f)
    val safeH = containerHeightPx.coerceAtLeast(1f)
    if (imageAspectRatio == null || !imageAspectRatio.isFinite() || imageAspectRatio <= 0.05f) {
        return Size(safeW, safeH)
    }
    val widthByHeight = safeH * imageAspectRatio
    return if (widthByHeight <= safeW) {
        Size(width = widthByHeight.coerceAtLeast(1f), height = safeH)
    } else {
        Size(width = safeW, height = (safeW / imageAspectRatio).coerceAtLeast(1f))
    }
}

@Composable
internal fun ReaderInlineIllustrationCard(
    imageUrl: String,
    imageIndexInChapter: Int,
    palette: ReaderVisualPalette,
    shape: Shape,
    surfaceAlpha: Float,
    onOpenLightbox: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadiusDp: Float = 8f,
    hostCid: Int = 0,
    isHostVisibleForAnchor: Boolean = true,
    isArtworkHiddenForLightbox: Boolean = false,
    illustrationAnchorRegistry: ReaderIllustrationAnchorRegistry? = null,
    onOpenLightboxWithAnchor: ((ArtbookSourceAnchor?) -> Unit)? = null,
    onImageAspectRatioResolved: ((Float) -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val latestOnOpenLightbox by rememberUpdatedState(onOpenLightbox)
    val latestOnOpenLightboxWithAnchor by rememberUpdatedState(onOpenLightboxWithAnchor)
    val latestOnAspectRatioResolved by rememberUpdatedState(onImageAspectRatioResolved)
    val openLightboxLabel = stringResource(R.string.reader_action_open_illustration_lightbox)
    val hasValidUrl = imageUrl.isNotBlank()
    val cachedAspectRatio = ReaderIllustrationAspectRatioCache.observe(imageUrl)
    var localLoadedAspectRatio by remember(imageUrl) { mutableStateOf<Float?>(null) }
    val loadedAspectRatio = localLoadedAspectRatio ?: cachedAspectRatio

    val cardCoordsRef = remember(imageUrl, imageIndexInChapter) { arrayOfNulls<LayoutCoordinates>(1) }
    val cardBitmapRef = remember(imageUrl, imageIndexInChapter) { arrayOfNulls<Bitmap>(1) }
    val latestCornerRadiusDp by rememberUpdatedState(cornerRadiusDp)
    val latestImageUrl by rememberUpdatedState(imageUrl)
    val latestImageIndex by rememberUpdatedState(imageIndexInChapter)

    val readLiveAnchor: () -> ArtbookSourceAnchor? = remember(imageUrl, imageIndexInChapter) {
        {
            captureArtbookSourceAnchorFromCoordinates(
                coordinates = cardCoordsRef[0],
                cornerRadiusDp = latestCornerRadiusDp,
                imageUrl = latestImageUrl,
                imageIndex = latestImageIndex,
                cachedBitmap = cardBitmapRef[0],
            )
        }
    }

    fun triggerOpenLightbox() {
        val withAnchor = latestOnOpenLightboxWithAnchor
        if (withAnchor != null) {
            withAnchor(readLiveAnchor())
        } else {
            latestOnOpenLightbox()
        }
    }

    DisposableEffect(imageUrl, imageIndexInChapter) {
        onDispose {
            cardCoordsRef[0] = null
        }
    }

    DisposableEffect(
        illustrationAnchorRegistry,
        hostCid,
        imageUrl,
        imageIndexInChapter,
        isHostVisibleForAnchor,
    ) {
        if (illustrationAnchorRegistry != null && hasValidUrl && isHostVisibleForAnchor) {
            illustrationAnchorRegistry.register(hostCid, imageIndexInChapter, readLiveAnchor)
        }
        onDispose {
            if (illustrationAnchorRegistry != null && hasValidUrl && isHostVisibleForAnchor) {
                illustrationAnchorRegistry.unregister(hostCid, imageIndexInChapter, readLiveAnchor)
            }
        }
    }

    // Outer container preserves the paginator's exact slot bounds while the inner frame shrinks to
    // the image's exact `ContentScale.Fit` rendered size so the bottom-right lightbox badge (and
    // borders / corners) NEVER float outside the actual image into letterbox or pillarbox margins.
    BoxWithConstraints(
        contentAlignment = Alignment.Center,
        modifier = modifier,
    ) {
        val fittedSizePx = computeFittedIllustrationSize(
            containerWidthPx = constraints.maxWidth.toFloat(),
            containerHeightPx = constraints.maxHeight.toFloat(),
            imageAspectRatio = loadedAspectRatio,
        )
        val fittedWidthDp = with(density) { fittedSizePx.width.toDp() }
        val fittedHeightDp = with(density) { fittedSizePx.height.toDp() }

        Box(
            modifier = Modifier
                .size(width = fittedWidthDp, height = fittedHeightDp)
                .onGloballyPositioned { coords ->
                    cardCoordsRef[0] = coords
                }
                .then(
                    if (hasValidUrl) {
                        Modifier.readerIllustrationLongPress(
                            key = imageUrl to imageIndexInChapter,
                            onLongPress = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                triggerOpenLightbox()
                            },
                        )
                    } else {
                        Modifier
                    },
                )
                .testTag("${ReaderTestTags.INLINE_IMAGE_PREFIX}$imageIndexInChapter"),
        ) {
            Surface(
                color = palette.backgroundColor.copy(alpha = surfaceAlpha),
                shape = shape,
                modifier = Modifier
                    .fillMaxSize()
                    .einkHairlineBorder(shape)
                    .clip(shape),
            ) {
                if (hasValidUrl) {
                    val illusRetryState = rememberViewportAwareImageRetryState(requestKey = imageUrl)
                    val illusAppliedEpoch = illusRetryState.appliedEpoch
                    androidx.compose.runtime.key(illusAppliedEpoch) {
                        AsyncImage(
                            model = WenkuImageRequests.rememberIllustrationImageRequest(
                                imageUrl = imageUrl,
                                retryEpoch = illusAppliedEpoch,
                            ),
                            contentDescription = "插图 ${imageIndexInChapter + 1}",
                            contentScale = ContentScale.Fit,
                            onLoading = { illusRetryState.onLoadingStarted() },
                            onSuccess = { success ->
                                illusRetryState.onLoadSuccess()
                                cardBitmapRef[0] = (success.result.image as? BitmapImage)?.bitmap
                                val ratio = resolveLoadedImageAspectRatio(
                                    imageWidth = success.result.image.width,
                                    imageHeight = success.result.image.height,
                                    painterIntrinsicSize = success.painter.intrinsicSize,
                                )
                                if (ratio != null) {
                                    ReaderIllustrationAspectRatioCache.put(imageUrl, ratio)
                                    localLoadedAspectRatio = ratio
                                    latestOnAspectRatioResolved?.invoke(ratio)
                                }
                            },
                            onError = { illusRetryState.onLoadError() },
                            modifier = Modifier
                                .fillMaxSize()
                                .trackImageViewportVisibility(illusRetryState)
                                .graphicsLayer {
                                    alpha = if (isArtworkHiddenForLightbox) 0f else 1f
                                },
                        )
                    }
                }
            }
            if (hasValidUrl) {
                ReaderIllustrationLightboxBadge(
                    contentDescription = openLightboxLabel,
                    onClick = { triggerOpenLightbox() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .graphicsLayer {
                            alpha = if (isArtworkHiddenForLightbox) 0f else 1f
                        }
                        .testTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}$imageIndexInChapter"),
                )
            }
        }
    }
}

@Composable
private fun ReaderIllustrationLightboxBadge(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isEinkMode = LocalEinkMode.current
    val badgeStyle = resolveReaderIllustrationBadgeStyle(
        isEinkMode = isEinkMode,
        einkSurfaceColor = MaterialTheme.colorScheme.surface,
        einkContentColor = MaterialTheme.colorScheme.onSurface,
        einkBorderColor = MaterialTheme.colorScheme.outline,
    )
    val interactionSource = remember { MutableInteractionSource() }

    // 48dp Material 3 minimum touch target wrapping a compact 36dp high-contrast badge.
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .requiredSize(48.dp)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = if (isEinkMode) {
                    null
                } else {
                    ripple(bounded = true, radius = 24.dp, color = badgeStyle.contentColor)
                },
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .then(
                    if (badgeStyle.outerHaloColor != Color.Transparent) {
                        Modifier
                            .background(badgeStyle.outerHaloColor, CircleShape)
                            .padding(1.5.dp)
                    } else {
                        Modifier
                    },
                ),
        ) {
            Surface(
                shape = CircleShape,
                color = badgeStyle.containerColor,
                contentColor = badgeStyle.contentColor,
                border = BorderStroke(width = badgeStyle.borderWidth, color = badgeStyle.borderColor),
                shadowElevation = badgeStyle.shadowElevation,
                modifier = Modifier.size(36.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInFull,
                        contentDescription = contentDescription,
                        tint = badgeStyle.contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Hit-tests a page-local touch coordinate `(xPx, yPx)` against text elements on a [ReaderPage]
 * while always yielding illustration bounds to `ReaderInlineIllustrationCard` (`#201`).
 */
internal fun hitTestReaderPageTextBlock(
    page: ReaderPage,
    xPx: Float,
    yPx: Float,
    hitSlopPx: Float = 16f,
): Int? {
    for (el in page.elements) {
        if (el is ReaderPageElement.ImageSlot) {
            if (xPx >= el.leftPx && xPx <= el.leftPx + el.widthPx &&
                yPx >= el.topPx && yPx <= el.topPx + el.heightPx
            ) {
                return null
            }
        }
    }

    var bestBlock: Int? = null
    var bestScore = Float.MAX_VALUE
    for (el in page.elements) {
        when (el) {
            is ReaderPageElement.TitleLine -> {
                val top = el.topYPx - hitSlopPx
                val bottom = el.topYPx + el.heightPx + hitSlopPx
                val estRight = el.xPx + (el.text.length.coerceAtLeast(1) * el.fontSizePx * 1.15f)
                if (yPx in top..bottom && xPx >= el.xPx - hitSlopPx && xPx <= estRight + hitSlopPx * 2f) {
                    val dy = abs(yPx - (el.topYPx + el.heightPx * 0.5f))
                    val dx = when {
                        xPx < el.xPx -> el.xPx - xPx
                        xPx > estRight -> xPx - estRight
                        else -> 0f
                    }
                    val score = dy + dx * 0.35f
                    if (score < bestScore) {
                        bestScore = score
                        bestBlock = el.blockIndex
                    }
                }
            }

            is ReaderPageElement.TextLine -> {
                val top = el.topYPx - hitSlopPx
                val bottom = el.topYPx + el.heightPx + hitSlopPx
                val estRight = el.xPx + (
                    el.text.length.coerceAtLeast(1) * (el.fontSizePx * 1.15f + el.extraLetterSpacingPx)
                )
                if (yPx in top..bottom && xPx >= el.xPx - hitSlopPx && xPx <= estRight + hitSlopPx * 2f) {
                    val dy = abs(yPx - (el.topYPx + el.heightPx * 0.5f))
                    val dx = when {
                        xPx < el.xPx -> el.xPx - xPx
                        xPx > estRight -> xPx - estRight
                        else -> 0f
                    }
                    val score = dy + dx * 0.35f
                    if (score < bestScore) {
                        bestScore = score
                        bestBlock = el.blockIndex
                    }
                }
            }

            is ReaderPageElement.VerticalColumn -> {
                val colHalfW = el.fontSizePx * 0.78f + hitSlopPx
                val colTop = el.startYPx - el.fontSizePx * 0.90f - hitSlopPx
                val colBottom = colTop + (el.verticalText.length * el.cellAdvanceYPx + el.fontSizePx * 0.3f) + hitSlopPx * 2f
                if (xPx in (el.centerXPx - colHalfW)..(el.centerXPx + colHalfW) && yPx in colTop..colBottom) {
                    val dx = abs(xPx - el.centerXPx)
                    if (dx < bestScore) {
                        bestScore = dx
                        bestBlock = el.blockIndex
                    }
                }
            }

            is ReaderPageElement.ImageSlot -> Unit
        }
    }
    return bestBlock
}

/**
 * Non-interfering stationary long-press detector on paginated [ReaderCanvasPage] text paragraphs.
 *
 * Strictly preserves nine-zone taps, slow E-Ink release-crossing swipes (including holds followed
 * by a drag > `touchSlop`), and illustration long-presses: never consumes `down`, drags, or
 * short-tap `up` events, and triggers only when a stationary press held for at least
 * `longPressTimeoutMillis` is released cleanly within `touchSlop` on a valid text block.
 */
private fun Modifier.readerPageParagraphLongPress(
    key: Any?,
    page: ReaderPage,
    onBlockLongPressed: (blockIndex: Int) -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Main,
        )
        if (down.isConsumed) return@awaitEachGesture
        val candidateBlock = hitTestReaderPageTextBlock(
            page = page,
            xPx = down.position.x,
            yPx = down.position.y,
        ) ?: return@awaitEachGesture

        val pointerId = down.id
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Main)
            if (event.changes.count { it.pressed } > 1) return@awaitEachGesture
            val change = event.changes.firstOrNull { it.id == pointerId } ?: return@awaitEachGesture
            if (change.isConsumed) return@awaitEachGesture
            val dx = change.position.x - down.position.x
            val dy = change.position.y - down.position.y
            if (abs(dx) > touchSlop || abs(dy) > touchSlop) return@awaitEachGesture
            if (!change.pressed) {
                if (change.uptimeMillis - down.uptimeMillis >= longPressTimeoutMs) {
                    change.consume()
                    onBlockLongPressed(candidateBlock)
                }
                return@awaitEachGesture
            }
        }
    }
}

/**
 * Non-interfering stationary long-press detector for Continuous Scroll text blocks so slow vertical
 * drags or pauses before scrolling never falsely open the paragraph quick-action sheet.
 */
private fun Modifier.readerTextBlockLongPress(
    key: Any?,
    onLongPress: () -> Unit,
): Modifier = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Main,
        )
        if (down.isConsumed) return@awaitEachGesture

        val pointerId = down.id
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

        while (true) {
            val event = awaitPointerEvent(pass = PointerEventPass.Main)
            if (event.changes.count { it.pressed } > 1) return@awaitEachGesture
            val change = event.changes.firstOrNull { it.id == pointerId } ?: return@awaitEachGesture
            if (change.isConsumed) return@awaitEachGesture
            val dx = change.position.x - down.position.x
            val dy = change.position.y - down.position.y
            if (abs(dx) > touchSlop || abs(dy) > touchSlop) return@awaitEachGesture
            if (!change.pressed) {
                if (change.uptimeMillis - down.uptimeMillis >= longPressTimeoutMs) {
                    change.consume()
                    onLongPress()
                }
                return@awaitEachGesture
            }
        }
    }
}

private fun buildHighlightedScrollText(
    displayText: String,
    indentLength: Int,
    isTtsBlock: Boolean = false,
    ttsStartChar: Int = -1,
    ttsEndCharExclusive: Int = -1,
    isFocalBlock: Boolean,
    focalStartChar: Int,
    focalEndCharExclusive: Int,
    palette: ReaderVisualPalette,
): AnnotatedString {
    val hasTtsSpan = isTtsBlock && ttsStartChar >= 0 && ttsEndCharExclusive > ttsStartChar
    val hasFocalSpan = isFocalBlock && focalStartChar >= 0 && focalEndCharExclusive > focalStartChar
    if (!hasTtsSpan && !hasFocalSpan) {
        return AnnotatedString(displayText)
    }
    return buildAnnotatedString {
        append(displayText)
        if (hasTtsSpan) {
            val spanStart = (indentLength + ttsStartChar).coerceIn(0, displayText.length)
            val spanEnd = (indentLength + ttsEndCharExclusive).coerceIn(spanStart, displayText.length)
            if (spanEnd > spanStart) {
                addStyle(
                    style = SpanStyle(
                        background = palette.ttsSentenceBgColor,
                        color = palette.primaryInkColor,
                        textDecoration = TextDecoration.Underline,
                    ),
                    start = spanStart,
                    end = spanEnd,
                )
            }
        }
        if (hasFocalSpan) {
            val spanStart = (indentLength + focalStartChar).coerceIn(0, displayText.length)
            val spanEnd = (indentLength + focalEndCharExclusive).coerceIn(spanStart, displayText.length)
            if (spanEnd > spanStart) {
                addStyle(
                    style = SpanStyle(
                        background = palette.focalKeywordBgColor,
                        color = palette.primaryInkColor,
                        fontWeight = FontWeight.Bold,
                        textDecoration = TextDecoration.Underline,
                    ),
                    start = spanStart,
                    end = spanEnd,
                )
            }
        }
    }
}
