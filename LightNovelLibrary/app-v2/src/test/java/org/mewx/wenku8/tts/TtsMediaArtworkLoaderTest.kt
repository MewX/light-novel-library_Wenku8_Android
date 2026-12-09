package org.mewx.wenku8.tts

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TtsMediaArtworkLoaderTest {

    private fun createTestCoverBitmap(
        width: Int,
        height: Int,
        topColor: Int = Color.rgb(60, 120, 220),
        bottomColor: Int = Color.rgb(220, 90, 130),
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint()
        paint.color = topColor
        canvas.drawRect(0f, 0f, width.toFloat(), height / 2f, paint)
        paint.color = bottomColor
        canvas.drawRect(0f, height / 2f, width.toFloat(), height.toFloat(), paint)
        return bmp
    }

    @Test
    fun composer_framesPortraitSquareAndLandscapeCoversSymmetricallyInsideSafeZone() {
        val shapes = listOf(
            200 to 300, // classic 2:3 light novel cover
            240 to 340, // Wenku8 {aid}s.jpg portrait
            300 to 300, // square cover
            420 to 210, // wide landscape banner
        )
        for ((w, h) in shapes) {
            val rect = TtsMediaArtworkComposer.computeCoverRect(w, h)
            // Symmetrical horizontally & vertically inside the 720x400 canvas.
            assertEquals(
                "Cover rect must be centered horizontally for ${w}x${h}",
                TtsMediaArtworkComposer.CANVAS_WIDTH / 2f,
                rect.centerX(),
                0.5f,
            )
            assertEquals(
                "Cover rect must be centered vertically for ${w}x${h}",
                TtsMediaArtworkComposer.CANVAS_HEIGHT / 2f,
                rect.centerY(),
                0.5f,
            )
            // Fits completely inside the 400x400 square center-crop (x in [160, 560]) AND
            // inside the 2.1:1 wide lock-screen crop (y in [28, 372]).
            assertTrue("Left edge inside 1:1 square crop", rect.left >= 160f)
            assertTrue("Right edge inside 1:1 square crop", rect.right <= 560f)
            assertTrue("Top edge inside 2.1:1 wide crop", rect.top >= 36f)
            assertTrue("Bottom edge inside 2.1:1 wide crop", rect.bottom <= 364f)
        }
    }

    @Test
    fun composer_produces720x400ArgbBackdropWithBlurredAmbientEdgesAndCrispCenter() {
        val source = createTestCoverBitmap(
            width = 200,
            height = 300,
            topColor = Color.rgb(40, 140, 240),
            bottomColor = Color.rgb(240, 100, 60),
        )
        val composed = TtsMediaArtworkComposer.composePlayerBackdrop(source)
        try {
            assertEquals(TtsMediaArtworkComposer.CANVAS_WIDTH, composed.width)
            assertEquals(TtsMediaArtworkComposer.CANVAS_HEIGHT, composed.height)
            assertEquals(Bitmap.Config.ARGB_8888, composed.config)

            // Side ambient backdrop is opaque and carries color from the cover (not blank black).
            val leftBackdropPixel = composed.getPixel(40, 100)
            assertEquals(0xFF, Color.alpha(leftBackdropPixel))
            assertTrue(
                "Left ambient backdrop should retain blue cover hue",
                Color.blue(leftBackdropPixel) > Color.red(leftBackdropPixel),
            )

            // Center upper half reflects crisp top cover color; lower half reflects crisp bottom color.
            val centerTopPixel = composed.getPixel(360, 120)
            val centerBottomPixel = composed.getPixel(360, 280)
            assertTrue(Color.blue(centerTopPixel) > 180)
            assertTrue(Color.red(centerBottomPixel) > 180)
        } finally {
            composed.recycle()
            source.recycle()
        }
    }

    @Test
    fun bitmapLoader_supportsImageMimes_decodesBytes_loadsLocalFile_andFailsGracefullyOnBadInput() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val loader = TtsCoverArtworkBitmapLoader(
            appContext = context,
            imageLoaderProvider = { ImageLoader.Builder(context).build() },
            ioDispatcher = Dispatchers.Unconfined,
        )
        try {
            assertTrue(loader.supportsMimeType("image/jpeg"))
            assertTrue(loader.supportsMimeType("IMAGE/WEBP"))
            assertTrue(loader.supportsMimeType("image/png"))
            assertFalse(loader.supportsMimeType("text/plain"))

            val raw = createTestCoverBitmap(180, 270)
            val jpegBytes = ByteArrayOutputStream().use { out ->
                raw.compress(Bitmap.CompressFormat.JPEG, 90, out)
                out.toByteArray()
            }
            raw.recycle()

            // 1. decodeBitmap composes cleanly into 720x400 backdrop.
            val decoded = loader.decodeBitmap(jpegBytes).get(5, TimeUnit.SECONDS)
            assertNotNull(decoded)
            assertEquals(TtsMediaArtworkComposer.CANVAS_WIDTH, decoded.width)
            assertEquals(TtsMediaArtworkComposer.CANVAS_HEIGHT, decoded.height)
            decoded.recycle()

            // 2. loadBitmap from local file URI loads through Coil 3 and composes cleanly.
            val coverFile = File(context.cacheDir, "tts_test_cover_500.jpg")
            FileOutputStream(coverFile).use { it.write(jpegBytes) }
            try {
                val loaded = loader.loadBitmap(Uri.fromFile(coverFile)).get(5, TimeUnit.SECONDS)
                assertNotNull(loaded)
                assertEquals(TtsMediaArtworkComposer.CANVAS_WIDTH, loaded.width)
                assertEquals(TtsMediaArtworkComposer.CANVAS_HEIGHT, loaded.height)
                loaded.recycle()
            } finally {
                coverFile.delete()
            }

            // 3. Invalid bytes fail the future cleanly instead of crashing.
            try {
                loader.decodeBitmap(byteArrayOf(1, 2, 3, 4)).get(5, TimeUnit.SECONDS)
                fail("Expected ExecutionException for invalid bitmap bytes")
            } catch (_: ExecutionException) {
                // Expected graceful failure.
            }
        } finally {
            loader.close()
        }
    }
}
