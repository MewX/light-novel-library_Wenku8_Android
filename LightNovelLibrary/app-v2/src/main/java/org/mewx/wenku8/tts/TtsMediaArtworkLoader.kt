package org.mewx.wenku8.tts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.mewx.wenku8.data.media.WenkuImageRequests
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Composes a light-novel cover [Bitmap] into an editorial backdrop plate tailored for Android
 * system media player controls (`#265`, `#267`).
 *
 * Why a composed `720 x 400` (`1.8 : 1`) plate instead of the raw vertical cover:
 * - Wenku8 light-novel covers are tall portraits (typically `~2:3`, often compact `~200x280` JPEGs).
 * - Passing the raw portrait directly into Android 13–17 SystemUI's wide horizontal media card
 *   (`~2.1:1` `CENTER_CROP`) crops away the top & bottom ~65% of the cover and stretches a small
 *   strip blurry.
 * - Composing a softly blurred full-bleed ambient backdrop (with subtle contrast scrim) plus the
 *   crisp, uncropped vertical book cover centered inside the `[160..560] x [42..358]` safe zone
 *   keeps **100% of the book cover intact and symmetrical** across BOTH:
 *   1. Wide `2.1:1`–`2.2:1` lock-screen / Quick Settings full-bleed cards (Pixel / AOSP / One UI),
 *      while supplying rich authentic cover colors for Material You dynamic tinting; and
 *   2. Square `1:1` thumbnails (`400 x 400` center-crop on HyperOS, ColorOS, One UI Now Bar,
 *      Android <= 12 `largeIcon`, Wear OS, and Bluetooth head units).
 */
object TtsMediaArtworkComposer {
    const val CANVAS_WIDTH: Int = 720
    const val CANVAS_HEIGHT: Int = 400

    private const val BLUR_BUFFER_WIDTH: Int = 90
    private const val BLUR_BUFFER_HEIGHT: Int = 50
    private const val BLUR_RADIUS: Int = 4
    private const val BLUR_PASSES: Int = 2

    private const val COVER_TARGET_HEIGHT: Float = 316f
    private const val COVER_MIN_WIDTH: Float = 160f
    private const val COVER_MAX_WIDTH: Float = 316f
    private const val COVER_CORNER_RADIUS: Float = 16f

    internal fun computeCoverRect(sourceWidth: Int, sourceHeight: Int): RectF {
        val safeW = max(1, sourceWidth).toFloat()
        val safeH = max(1, sourceHeight).toFloat()
        val aspect = safeW / safeH
        val coverHeight = COVER_TARGET_HEIGHT
        val coverWidth = (coverHeight * aspect).coerceIn(COVER_MIN_WIDTH, COVER_MAX_WIDTH)
        val left = (CANVAS_WIDTH - coverWidth) / 2f
        val top = (CANVAS_HEIGHT - coverHeight) / 2f
        return RectF(left, top, left + coverWidth, top + coverHeight)
    }

    fun composePlayerBackdrop(source: Bitmap): Bitmap {
        val softwareSource = ensureSoftwareArgb8888(source)
        val output = Bitmap.createBitmap(CANVAS_WIDTH, CANVAS_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        // Layer 1: Full-bleed smoothly blurred ambient cover backdrop.
        val blurredBackdrop = createBlurredBackdrop(softwareSource)
        try {
            canvas.drawBitmap(
                blurredBackdrop,
                null,
                Rect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT),
                bitmapPaint,
            )
        } finally {
            blurredBackdrop.recycle()
        }

        // Layer 2: Editorial readability scrim (slightly darker on left where SystemUI renders
        // white chapter title & novel subtitle, gentler across center/right so cover tones shine).
        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                CANVAS_WIDTH.toFloat(),
                0f,
                intArrayOf(
                    Color.argb(128, 12, 14, 20),
                    Color.argb(72, 12, 14, 20),
                    Color.argb(96, 12, 14, 20),
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, CANVAS_WIDTH.toFloat(), CANVAS_HEIGHT.toFloat(), scrimPaint)

        // Layer 3: Soft multi-step elevation shadow behind the crisp centered book cover.
        val coverRect = computeCoverRect(softwareSource.width, softwareSource.height)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val shadowLayers = arrayOf(
            Triple(10f, 8f, 26),
            Triple(6f, 5f, 38),
            Triple(3f, 2f, 48),
        )
        for ((spread, offsetY, alpha) in shadowLayers) {
            shadowPaint.color = Color.argb(alpha, 0, 0, 0)
            val shadowRect = RectF(
                coverRect.left - spread,
                coverRect.top - spread * 0.4f + offsetY,
                coverRect.right + spread,
                coverRect.bottom + spread * 0.8f + offsetY,
            )
            canvas.drawRoundRect(
                shadowRect,
                COVER_CORNER_RADIUS + spread * 0.5f,
                COVER_CORNER_RADIUS + spread * 0.5f,
                shadowPaint,
            )
        }

        // Layer 4: Crisp rounded vertical book cover (100% uncropped within safe zone).
        val clipPath = Path().apply {
            addRoundRect(coverRect, COVER_CORNER_RADIUS, COVER_CORNER_RADIUS, Path.Direction.CW)
        }
        val saveCount = canvas.save()
        canvas.clipPath(clipPath)
        val srcRect = computeCenterCropSourceRect(
            srcWidth = softwareSource.width,
            srcHeight = softwareSource.height,
            dstWidth = coverRect.width(),
            dstHeight = coverRect.height(),
        )
        canvas.drawBitmap(softwareSource, srcRect, coverRect, bitmapPaint)
        canvas.restoreToCount(saveCount)

        // Layer 5: Delicate translucent hairline highlight border around the cover card.
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
            color = Color.argb(72, 255, 255, 255)
        }
        canvas.drawRoundRect(coverRect, COVER_CORNER_RADIUS, COVER_CORNER_RADIUS, borderPaint)

        if (softwareSource !== source) {
            softwareSource.recycle()
        }
        return output
    }

    private fun ensureSoftwareArgb8888(bitmap: Bitmap): Bitmap {
        val isHardware = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        if (!isHardware && bitmap.config == Bitmap.Config.ARGB_8888) {
            return bitmap
        }
        return bitmap.copy(Bitmap.Config.ARGB_8888, false)
            ?: Bitmap.createBitmap(
                max(1, bitmap.width),
                max(1, bitmap.height),
                Bitmap.Config.ARGB_8888,
            )
    }

    private fun computeCenterCropSourceRect(
        srcWidth: Int,
        srcHeight: Int,
        dstWidth: Float,
        dstHeight: Float,
    ): Rect {
        val safeSrcW = max(1, srcWidth)
        val safeSrcH = max(1, srcHeight)
        val srcAspect = safeSrcW.toFloat() / safeSrcH.toFloat()
        val dstAspect = max(0.01f, dstWidth / max(1f, dstHeight))
        return if (srcAspect > dstAspect) {
            val cropW = (safeSrcH * dstAspect).roundToInt().coerceIn(1, safeSrcW)
            val left = (safeSrcW - cropW) / 2
            Rect(left, 0, left + cropW, safeSrcH)
        } else {
            val cropH = (safeSrcW / dstAspect).roundToInt().coerceIn(1, safeSrcH)
            val top = (safeSrcH - cropH) / 2
            Rect(0, top, safeSrcW, top + cropH)
        }
    }

    private fun createBlurredBackdrop(source: Bitmap): Bitmap {
        val tiny = Bitmap.createBitmap(BLUR_BUFFER_WIDTH, BLUR_BUFFER_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(tiny)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val srcCrop = computeCenterCropSourceRect(
            srcWidth = source.width,
            srcHeight = source.height,
            dstWidth = BLUR_BUFFER_WIDTH.toFloat(),
            dstHeight = BLUR_BUFFER_HEIGHT.toFloat(),
        )
        canvas.drawBitmap(source, srcCrop, Rect(0, 0, BLUR_BUFFER_WIDTH, BLUR_BUFFER_HEIGHT), paint)
        boxBlurInPlace(tiny, radius = BLUR_RADIUS, passes = BLUR_PASSES)
        return tiny
    }

    /**
     * Pure-Kotlin separable box blur (2 passes ≈ smooth Gaussian bokeh) with zero RenderScript or
     * API-level dependencies; runs in < 1 ms on a `90 x 50` ambient buffer.
     */
    private fun boxBlurInPlace(bitmap: Bitmap, radius: Int, passes: Int) {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 1 || h <= 1 || radius <= 0) return

        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val window = radius * 2 + 1

        repeat(passes) {
            // Horizontal pass: pixels -> temp
            for (y in 0 until h) {
                val rowOffset = y * w
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dx in -radius..radius) {
                    val c = pixels[rowOffset + dx.coerceIn(0, w - 1)]
                    rSum += (c ushr 16) and 0xFF
                    gSum += (c ushr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (x in 0 until w) {
                    temp[rowOffset + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val outC = pixels[rowOffset + max(0, x - radius)]
                    val inC = pixels[rowOffset + min(w - 1, x + radius + 1)]
                    rSum += ((inC ushr 16) and 0xFF) - ((outC ushr 16) and 0xFF)
                    gSum += ((inC ushr 8) and 0xFF) - ((outC ushr 8) and 0xFF)
                    bSum += (inC and 0xFF) - (outC and 0xFF)
                }
            }
            // Vertical pass: temp -> pixels
            for (x in 0 until w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -radius..radius) {
                    val c = temp[dy.coerceIn(0, h - 1) * w + x]
                    rSum += (c ushr 16) and 0xFF
                    gSum += (c ushr 8) and 0xFF
                    bSum += c and 0xFF
                }
                for (y in 0 until h) {
                    pixels[y * w + x] = (0xFF shl 24) or
                        ((rSum / window) shl 16) or
                        ((gSum / window) shl 8) or
                        (bSum / window)
                    val outC = temp[max(0, y - radius) * w + x]
                    val inC = temp[min(h - 1, y + radius + 1) * w + x]
                    rSum += ((inC ushr 16) and 0xFF) - ((outC ushr 16) and 0xFF)
                    gSum += ((inC ushr 8) and 0xFF) - ((outC ushr 8) and 0xFF)
                    bSum += (inC and 0xFF) - (outC and 0xFF)
                }
            }
        }
        bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }
}

/**
 * Offline-first Media3 [BitmapLoader] backed by the app's Coil 3 [SingletonImageLoader]
 * (reusing `MemoryCache`, `256 MiB` `DiskCache`, `filesDir/saves/imgs/` offline cover storage,
 * and Cloudflare-accelerated `sharedDirectGetCallFactory`) and framing each book cover through
 * [TtsMediaArtworkComposer.composePlayerBackdrop].
 */
@OptIn(UnstableApi::class)
class TtsCoverArtworkBitmapLoader(
    private val appContext: Context,
    private val imageLoaderProvider: () -> ImageLoader = { SingletonImageLoader.get(appContext) },
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val artworkComposer: (Bitmap) -> Bitmap = TtsMediaArtworkComposer::composePlayerBackdrop,
) : BitmapLoader {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    override fun supportsMimeType(mimeType: String): Boolean {
        val normalized = mimeType.trim().lowercase()
        return normalized in SUPPORTED_MIME_TYPES
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch {
            try {
                val decoded = BitmapFactory.decodeByteArray(data, 0, data.size)
                    ?: throw IOException("Unable to decode TTS cover artwork bytes")
                val composed = artworkComposer(decoded)
                if (composed !== decoded) {
                    decoded.recycle()
                }
                future.set(composed)
            } catch (ce: CancellationException) {
                future.cancel(false)
                throw ce
            } catch (t: Throwable) {
                future.setException(t)
            }
        }
        return future
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch {
            try {
                val uriText = uri.toString().trim()
                if (uriText.isEmpty()) {
                    throw IOException("Empty TTS artwork URI")
                }
                val aid = WenkuImageRequests.extractCoverAidFromUrl(uriText) ?: 0
                val baseRequest = WenkuImageRequests.buildCoverImageRequest(
                    context = appContext,
                    aid = aid,
                    coverUrl = uriText,
                    enableCrossfade = false,
                )
                val request = if (baseRequest != null) {
                    baseRequest.newBuilder()
                        .allowHardware(false)
                        .build()
                } else {
                    ImageRequest.Builder(appContext)
                        .data(uri)
                        .allowHardware(false)
                        .build()
                }
                val result = imageLoaderProvider().execute(request)
                if (result !is SuccessResult) {
                    throw IOException("Failed to load TTS cover artwork: $uriText")
                }
                val rawBitmap = result.image.toBitmap()
                val composed = artworkComposer(rawBitmap)
                future.set(composed)
            } catch (ce: CancellationException) {
                future.cancel(false)
                throw ce
            } catch (t: Throwable) {
                future.setException(t)
            }
        }
        return future
    }

    fun close() {
        scope.cancel()
    }

    companion object {
        private val SUPPORTED_MIME_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp",
            "image/gif",
            "image/bmp",
            "image/heif",
            "image/heic",
            "image/avif",
        )
    }
}
