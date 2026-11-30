package org.mewx.wenku8.ui.reader

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import org.mewx.wenku8.data.media.WenkuImageRequests
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Window-space geometry and optional Frame-0 cached bitmap for the source thumbnail (novel cover
 * or inline reader illustration) that launches [ArtbookLightboxOverlay].
 *
 * Storing both [unclippedBoundsInWindow] and [visibleBoundsInWindow] allows partially scrolled
 * items (e.g. inside `NovelDetailScreen`'s `LazyColumn` or `CONTINUOUS_SCROLL` `上下卷轴` mode)
 * to expand and collapse cleanly from their exact clipped edge without distorting or re-cropping
 * the artwork mid-flight.
 */
@Immutable
data class ArtbookSourceAnchor(
    val unclippedBoundsInWindow: Rect,
    val visibleBoundsInWindow: Rect = unclippedBoundsInWindow,
    val cornerRadiusDp: Float = 0f,
    val imageUrl: String = "",
    val imageIndex: Int = 0,
    val coverAid: Int? = null,
    val cachedBitmap: Bitmap? = null,
) {
    val hasValidGeometry: Boolean
        get() = unclippedBoundsInWindow.width >= 4f &&
            unclippedBoundsInWindow.height >= 4f &&
            unclippedBoundsInWindow.left.isFinite() &&
            unclippedBoundsInWindow.top.isFinite() &&
            unclippedBoundsInWindow.right.isFinite() &&
            unclippedBoundsInWindow.bottom.isFinite()

    val hasVisibleBounds: Boolean
        get() = hasValidGeometry &&
            visibleBoundsInWindow.width >= 4f &&
            visibleBoundsInWindow.height >= 4f &&
            visibleBoundsInWindow.left.isFinite() &&
            visibleBoundsInWindow.top.isFinite() &&
            visibleBoundsInWindow.right.isFinite() &&
            visibleBoundsInWindow.bottom.isFinite()
}

/**
 * Captures an up-to-the-pixel [ArtbookSourceAnchor] from an attached [LayoutCoordinates].
 * Returns `null` when [coordinates] is detached or has collapsed/non-finite dimensions.
 */
internal fun captureArtbookSourceAnchorFromCoordinates(
    coordinates: LayoutCoordinates?,
    cornerRadiusDp: Float,
    imageUrl: String,
    imageIndex: Int = 0,
    coverAid: Int? = null,
    cachedBitmap: Bitmap? = null,
): ArtbookSourceAnchor? {
    val attached = coordinates?.takeIf { it.isAttached } ?: return null
    val size = attached.size.toSize()
    if (size.width < 4f || size.height < 4f) return null
    val topLeft = attached.positionInWindow()
    if (!topLeft.x.isFinite() || !topLeft.y.isFinite()) return null
    val unclipped = Rect(offset = topLeft, size = size)
    val clippedRaw = attached.boundsInWindow()
    val visible = if (clippedRaw.width >= 1f &&
        clippedRaw.height >= 1f &&
        clippedRaw.left.isFinite() &&
        clippedRaw.top.isFinite() &&
        clippedRaw.right.isFinite() &&
        clippedRaw.bottom.isFinite()
    ) {
        clippedRaw
    } else {
        Rect.Zero
    }
    val safeBitmap = cachedBitmap?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
    return ArtbookSourceAnchor(
        unclippedBoundsInWindow = unclipped,
        visibleBoundsInWindow = visible,
        cornerRadiusDp = cornerRadiusDp.coerceAtLeast(0f),
        imageUrl = imageUrl,
        imageIndex = imageIndex,
        coverAid = coverAid,
        cachedBitmap = safeBitmap,
    )
}

/**
 * Lightweight, identity-safe registry of live inline illustration anchor providers keyed by
 * `(cid, imageIndexInChapter)`.
 *
 * Storing lazy `() -> ArtbookSourceAnchor?` providers instead of eager `Rect` snapshots avoids
 * per-frame allocations during `LazyColumn` (`CONTINUOUS_SCROLL`) and `HorizontalPager` scrolling
 * while guaranteeing up-to-the-pixel coordinates after scrolling, rotation, or multi-pane resizing.
 */
class ReaderIllustrationAnchorRegistry {
    private val providers = HashMap<Pair<Int, Int>, () -> ArtbookSourceAnchor?>()

    fun register(
        cid: Int,
        imageIndexInChapter: Int,
        provider: () -> ArtbookSourceAnchor?,
    ) {
        providers[cid to imageIndexInChapter] = provider
    }

    fun unregister(
        cid: Int,
        imageIndexInChapter: Int,
        provider: () -> ArtbookSourceAnchor?,
    ) {
        val key = cid to imageIndexInChapter
        if (providers[key] === provider) {
            providers.remove(key)
        }
    }

    fun resolve(cid: Int, imageIndexInChapter: Int): ArtbookSourceAnchor? {
        return providers[cid to imageIndexInChapter]?.invoke()
    }

    fun clear() {
        providers.clear()
    }
}

/**
 * Pure geometry math driving 120fps bounds-based hero transitions for [ArtbookLightboxOverlay].
 */
internal object ArtbookHeroTransitionMath {

    private const val MIN_VISIBLE_SPAN_PX = 4f

    fun lerpFloat(start: Float, stop: Float, fraction: Float): Float {
        return start + (stop - start) * fraction
    }

    fun lerpRect(start: Rect, stop: Rect, fraction: Float): Rect {
        return Rect(
            left = lerpFloat(start.left, stop.left, fraction),
            top = lerpFloat(start.top, stop.top, fraction),
            right = lerpFloat(start.right, stop.right, fraction),
            bottom = lerpFloat(start.bottom, stop.bottom, fraction),
        )
    }

    /**
     * Converts a window-space [Rect] into the Lightbox overlay's local coordinate space.
     * Works identically on compact phones, landscape phones, multi-window splits, and expanded
     * two-pane tablets where the source card sits inside a nested pane while the Lightbox fills
     * the entire window.
     */
    fun toOverlayLocalRect(
        windowRect: Rect,
        overlayTopLeftInWindow: Offset,
    ): Rect {
        return windowRect.translate(-overlayTopLeftInWindow.x, -overlayTopLeftInWindow.y)
    }

    /**
     * Computes the exact `ContentScale.Fit` centered destination [Rect] inside the Lightbox
     * viewport, matching `ArtbookEntryViewport`'s unrotated single-image layout pixel-for-pixel.
     */
    fun computeTargetFittedRect(
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        imageWidthPx: Float,
        imageHeightPx: Float,
    ): Rect {
        val safeViewportW = viewportWidthPx.coerceAtLeast(1f)
        val safeViewportH = viewportHeightPx.coerceAtLeast(1f)
        val safeImgW = imageWidthPx.coerceAtLeast(1f)
        val safeImgH = imageHeightPx.coerceAtLeast(1f)
        val baseFitScale = min(safeViewportW / safeImgW, safeViewportH / safeImgH)
        val fittedW = safeImgW * baseFitScale
        val fittedH = safeImgH * baseFitScale
        val left = (safeViewportW - fittedW) / 2f
        val top = (safeViewportH - fittedH) / 2f
        return Rect(
            left = left,
            top = top,
            right = left + fittedW,
            bottom = top + fittedH,
        )
    }

    /**
     * Computes the exact on-screen pixel [Rect] currently occupied by the active Lightbox image,
     * incorporating inner zoom + pan AND outer vertical drag-to-dismiss translation + shrink scale.
     *
     * Used as the seamless starting rect when initiating a collapse flight from idle `1.0x`,
     * mid-vertical-drag release, or `2.5x` zoomed/panned inspection.
     */
    fun computeDisplayedImageRect(
        fittedRect: Rect,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        zoomScale: Float = 1f,
        panOffset: Offset = Offset.Zero,
        verticalDragOffsetPx: Float = 0f,
        dragScale: Float = 1f,
    ): Rect {
        val centerX = viewportWidthPx / 2f
        val centerY = viewportHeightPx / 2f
        val safeZoom = zoomScale.coerceAtLeast(0.01f)
        val safeDragScale = dragScale.coerceAtLeast(0.01f)

        // Inner Canvas graphicsLayer transform (scale around viewport center + panOffset).
        val zoomedLeft = centerX + (fittedRect.left - centerX) * safeZoom + panOffset.x
        val zoomedTop = centerY + (fittedRect.top - centerY) * safeZoom + panOffset.y
        val zoomedRight = centerX + (fittedRect.right - centerX) * safeZoom + panOffset.x
        val zoomedBottom = centerY + (fittedRect.bottom - centerY) * safeZoom + panOffset.y

        // Outer Pager graphicsLayer transform (dragScale around viewport center + verticalDragOffsetPx).
        val finalLeft = centerX + (zoomedLeft - centerX) * safeDragScale
        val finalTop = centerY + (zoomedTop - centerY) * safeDragScale + verticalDragOffsetPx
        val finalRight = centerX + (zoomedRight - centerX) * safeDragScale
        val finalBottom = centerY + (zoomedBottom - centerY) * safeDragScale + verticalDragOffsetPx

        return Rect(
            left = finalLeft,
            top = finalTop,
            right = finalRight,
            bottom = finalBottom,
        )
    }

    /**
     * Computes the `ContentScale.Crop` draw [Rect] for an image of size `[bitmapWidth] x [bitmapHeight]`
     * drawn inside [containerRect].
     *
     * Because the hero container interpolates from `sourceRect` (e.g. a 2:3 cropped novel cover) to
     * `targetFittedRect` (exact intrinsic image aspect ratio), drawing with `ContentScale.Crop`
     * inside the clipped container guarantees:
     * - Pixel-exact match to the cropped source thumbnail at `t = 0`.
     * - Pixel-exact match to the uncropped `ContentScale.Fit` Lightbox image at `t = 1`.
     * - Smooth, zero-stretch edge reveal across all intermediate frames `t in (0, 1)`.
     */
    fun computeCenterCropDrawRect(
        containerRect: Rect,
        bitmapWidth: Float,
        bitmapHeight: Float,
    ): Rect {
        val safeBmpW = bitmapWidth.coerceAtLeast(1f)
        val safeBmpH = bitmapHeight.coerceAtLeast(1f)
        val safeContainerW = containerRect.width.coerceAtLeast(1f)
        val safeContainerH = containerRect.height.coerceAtLeast(1f)
        val scale = max(safeContainerW / safeBmpW, safeContainerH / safeBmpH)
        val drawW = safeBmpW * scale
        val drawH = safeBmpH * scale
        val drawLeft = containerRect.left + (safeContainerW - drawW) / 2f
        val drawTop = containerRect.top + (safeContainerH - drawH) / 2f
        return Rect(
            left = drawLeft,
            top = drawTop,
            right = drawLeft + drawW,
            bottom = drawTop + drawH,
        )
    }

    /**
     * Resolves the local-space visible clip rect for [anchor] inside an overlay of size
     * `[viewportWidthPx] x [viewportHeightPx]`, or `null` if the anchor is completely off-screen
     * (e.g. scrolled out of view in `CONTINUOUS_SCROLL` `LazyColumn` or off-page in `HorizontalPager`).
     */
    fun resolveVisibleLocalClipRect(
        anchor: ArtbookSourceAnchor?,
        overlayTopLeftInWindow: Offset,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
    ): Rect? {
        if (anchor == null || !anchor.hasValidGeometry) return null
        if (viewportWidthPx < MIN_VISIBLE_SPAN_PX || viewportHeightPx < MIN_VISIBLE_SPAN_PX) return null
        val visibleSource = if (anchor.visibleBoundsInWindow.width >= MIN_VISIBLE_SPAN_PX &&
            anchor.visibleBoundsInWindow.height >= MIN_VISIBLE_SPAN_PX
        ) {
            anchor.visibleBoundsInWindow
        } else {
            return null
        }
        val localVisible = toOverlayLocalRect(visibleSource, overlayTopLeftInWindow)
        val viewportRect = Rect(0f, 0f, viewportWidthPx, viewportHeightPx)
        val intersection = localVisible.intersect(viewportRect)
        if (intersection.width < MIN_VISIBLE_SPAN_PX || intersection.height < MIN_VISIBLE_SPAN_PX) {
            return null
        }
        return intersection
    }

    fun isAnchorVisibleInOverlay(
        anchor: ArtbookSourceAnchor?,
        overlayTopLeftInWindow: Offset,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
    ): Boolean {
        return resolveVisibleLocalClipRect(
            anchor = anchor,
            overlayTopLeftInWindow = overlayTopLeftInWindow,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx,
        ) != null
    }
}

/**
 * Synchronously resolves an already-decoded [Bitmap] for Frame-0 hero transitions without touching
 * disk or network:
 * 1. Reuses [anchorBitmap] captured from `AsyncImage.onSuccess` if non-recycled.
 * 2. Queries Coil 3's global `MemoryCache` across canonical cover/illustration/raw keys.
 *
 * Callers must NEVER call `Bitmap.recycle()` on the returned instance (owned by Coil / GC).
 */
internal fun resolveMemoryCachedArtbookBitmap(
    context: Context,
    imageUrl: String,
    coverAid: Int? = null,
    anchorBitmap: Bitmap? = null,
): Bitmap? {
    if (anchorBitmap != null && !anchorBitmap.isRecycled && anchorBitmap.width > 0 && anchorBitmap.height > 0) {
        return anchorBitmap
    }
    val trimmed = imageUrl.trim()
    if (trimmed.isEmpty() && (coverAid == null || coverAid <= 0)) return null

    val memCache = runCatching { SingletonImageLoader.get(context).memoryCache }.getOrNull() ?: return null
    val resolvedAid = coverAid?.takeIf { it > 0 } ?: WenkuImageRequests.extractCoverAidFromUrl(trimmed)
    val candidateKeys = buildList {
        if (resolvedAid != null && resolvedAid > 0) {
            add(WenkuImageRequests.canonicalCoverCacheKey(resolvedAid))
        }
        if (trimmed.isNotEmpty()) {
            WenkuImageRequests.canonicalIllustrationCacheKey(trimmed)?.let(::add)
            WenkuImageRequests.canonicalCacheKeyForUrl(trimmed)?.let(::add)
            add(trimmed)
        }
    }.distinct()

    for (key in candidateKeys) {
        val value = runCatching { memCache[MemoryCache.Key(key)] }.getOrNull() ?: continue
        val bmp = (value.image as? BitmapImage)?.bitmap
        if (bmp != null && !bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
            return bmp
        }
    }
    return null
}

/**
 * Zero-recomposition draw-phase hero transition canvas.
 *
 * Reads [progressProvider] (`0f` = [startRect] / [startClipRect] / [startCornerRadiusPx],
 * `1f` = [endRect] / [endClipRect] / [endCornerRadiusPx]) exclusively inside `Canvas`'s `onDraw`
 * phase so every frame runs at native refresh rate without triggering Compose recomposition or
 * relayout, and handles rects larger than the screen (e.g. dismissing from `2.5x` zoom) without
 * parent-size clamping.
 */
@Composable
internal fun ArtbookHeroFlightCanvas(
    bitmap: Bitmap,
    startRectProvider: () -> Rect,
    endRectProvider: () -> Rect,
    startClipRectProvider: () -> Rect,
    endClipRectProvider: () -> Rect,
    startCornerRadiusPx: Float,
    endCornerRadiusPx: Float,
    progressProvider: () -> Float,
    alphaProvider: () -> Float = { 1f },
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val clipPathBuffer = remember { Path() }

    Canvas(modifier = modifier.fillMaxSize()) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@Canvas
        val t = progressProvider()
        val clampedT = t.coerceIn(0f, 1f)
        val drawAlpha = alphaProvider().coerceIn(0f, 1f)
        if (drawAlpha <= 0.001f) return@Canvas

        val startRect = startRectProvider()
        val endRect = endRectProvider()
        val currentRect = ArtbookHeroTransitionMath.lerpRect(startRect, endRect, t)
        if (currentRect.width < 1f || currentRect.height < 1f) return@Canvas

        val startClipRect = startClipRectProvider()
        val endClipRect = endClipRectProvider()
        val currentClip = ArtbookHeroTransitionMath.lerpRect(startClipRect, endClipRect, clampedT)
        if (currentClip.width < 1f || currentClip.height < 1f) return@Canvas

        val currentCornerPx = ArtbookHeroTransitionMath.lerpFloat(
            startCornerRadiusPx,
            endCornerRadiusPx,
            clampedT,
        ).coerceAtLeast(0f)

        val drawRect = ArtbookHeroTransitionMath.computeCenterCropDrawRect(
            containerRect = currentRect,
            bitmapWidth = bitmap.width.toFloat(),
            bitmapHeight = bitmap.height.toFloat(),
        )

        clipPathBuffer.reset()
        clipPathBuffer.addRoundRect(
            RoundRect(
                rect = currentRect,
                cornerRadius = CornerRadius(currentCornerPx, currentCornerPx),
            ),
        )

        clipRect(
            left = currentClip.left,
            top = currentClip.top,
            right = currentClip.right,
            bottom = currentClip.bottom,
        ) {
            clipPath(clipPathBuffer) {
                drawImage(
                    image = imageBitmap,
                    dstOffset = IntOffset(
                        x = drawRect.left.roundToInt(),
                        y = drawRect.top.roundToInt(),
                    ),
                    dstSize = IntSize(
                        width = drawRect.width.roundToInt().coerceAtLeast(1),
                        height = drawRect.height.roundToInt().coerceAtLeast(1),
                    ),
                    alpha = drawAlpha,
                    filterQuality = FilterQuality.Medium,
                )
            }
        }
    }
}
