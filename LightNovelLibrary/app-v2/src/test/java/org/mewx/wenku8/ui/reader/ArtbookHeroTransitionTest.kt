package org.mewx.wenku8.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.memory.MemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.download.NovelDownloadRepository
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.remote.api.OnlineSearchField
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.parser.ParsedCloudBookshelfEntry
import org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta
import org.mewx.wenku8.data.remote.parser.ParsedNovelListItem
import org.mewx.wenku8.data.remote.parser.ParsedNovelListPage
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.data.repository.DiscoveryRepository
import org.mewx.wenku8.data.repository.NovelDetailRepository
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ParsedChapterToc
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.reader.engine.DeterministicCellLineBreaker
import org.mewx.wenku8.reader.model.ReaderColumnMode
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.ui.bookshelf.BookshelfTestTags
import org.mewx.wenku8.ui.detail.NovelDetailScreen
import org.mewx.wenku8.ui.detail.NovelDetailTestTags
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.navigation.AdaptiveMainScaffold
import org.mewx.wenku8.ui.navigation.DefaultHomeDestination
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger

/**
 * Comprehensive unit and Robolectric Compose UI test suite for Issue #237:
 * bounds-driven hero transitions on covers and illustrations across all reader page-turn/scroll
 * modes (including `CONTINUOUS_SCROLL` `上下卷轴`) and multi-screen form factors (narrow phone,
 * standard phone, landscape phone, and expanded two-pane tablet).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ArtbookHeroTransitionTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: Wenku8Database
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var fakeGateway: TransitionFakeCatalogGateway
    private lateinit var testScope: CoroutineScope

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = Executor { runnable -> runnable.run() }
        database = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        tocSyncRepository = NovelTocSyncRepository(database)
        fakeGateway = TransitionFakeCatalogGateway()
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        testScope.cancel()
        database.close()
        ReaderIllustrationAspectRatioCache.clear()
    }

    // ---------------------------------------------------------------------------------------------
    // 1. Pure Math, Anchor Registry & MemoryCache Unit Tests
    // ---------------------------------------------------------------------------------------------

    @Test
    fun heroTransitionMath_fittedRectCropMorphZoomDragAndMultiPaneBounds() {
        // Portrait image on portrait phone (400x800)
        val portraitFitted = ArtbookHeroTransitionMath.computeTargetFittedRect(
            viewportWidthPx = 400f,
            viewportHeightPx = 800f,
            imageWidthPx = 800f,
            imageHeightPx = 1200f,
        )
        assertEquals(0f, portraitFitted.left, 0.5f)
        assertEquals(100f, portraitFitted.top, 0.5f)
        assertEquals(400f, portraitFitted.width, 0.5f)
        assertEquals(600f, portraitFitted.height, 0.5f)

        // Landscape spread image on portrait phone
        val landscapeFitted = ArtbookHeroTransitionMath.computeTargetFittedRect(
            viewportWidthPx = 400f,
            viewportHeightPx = 800f,
            imageWidthPx = 1600f,
            imageHeightPx = 800f,
        )
        assertEquals(0f, landscapeFitted.left, 0.5f)
        assertEquals(300f, landscapeFitted.top, 0.5f)
        assertEquals(400f, landscapeFitted.width, 0.5f)
        assertEquals(200f, landscapeFitted.height, 0.5f)

        // Portrait cover on landscape tablet (1280x800)
        val tabletFitted = ArtbookHeroTransitionMath.computeTargetFittedRect(
            viewportWidthPx = 1280f,
            viewportHeightPx = 800f,
            imageWidthPx = 400f,
            imageHeightPx = 600f,
        )
        assertEquals(800f, tabletFitted.height, 0.5f)
        assertEquals(533.33f, tabletFitted.width, 0.5f)
        assertEquals((1280f - 533.33f) / 2f, tabletFitted.left, 0.5f)
        assertEquals(0f, tabletFitted.top, 0.5f)

        // ContentScale.Crop at t=0 (cropped cover slot 100x150 for 400x500 image) vs t=1 (fitted 400x500)
        val sourceCropDraw = ArtbookHeroTransitionMath.computeCenterCropDrawRect(
            containerRect = Rect(20f, 40f, 120f, 190f),
            bitmapWidth = 400f,
            bitmapHeight = 500f,
        )
        assertEquals(150f, sourceCropDraw.height, 0.5f)
        assertEquals(120f, sourceCropDraw.width, 0.5f)
        assertEquals(10f, sourceCropDraw.left, 0.5f) // centered 10px crop on each horizontal side
        assertEquals(40f, sourceCropDraw.top, 0.5f)

        val targetFitDraw = ArtbookHeroTransitionMath.computeCenterCropDrawRect(
            containerRect = Rect(0f, 150f, 400f, 650f),
            bitmapWidth = 400f,
            bitmapHeight = 500f,
        )
        assertEquals(0f, targetFitDraw.left, 0.5f)
        assertEquals(150f, targetFitDraw.top, 0.5f)
        assertEquals(400f, targetFitDraw.width, 0.5f)
        assertEquals(500f, targetFitDraw.height, 0.5f)

        // Displayed rect with vertical drag + shrink scale
        val dragged = ArtbookHeroTransitionMath.computeDisplayedImageRect(
            fittedRect = portraitFitted,
            viewportWidthPx = 400f,
            viewportHeightPx = 800f,
            zoomScale = 1f,
            panOffset = Offset.Zero,
            verticalDragOffsetPx = 150f,
            dragScale = 0.90f,
        )
        assertEquals(360f, dragged.width, 0.5f)
        assertEquals(540f, dragged.height, 0.5f)
        assertEquals(20f, dragged.left, 0.5f)
        assertEquals(130f + 150f, dragged.top, 0.5f)

        // Displayed rect when zoomed 2.5x and panned
        val zoomed = ArtbookHeroTransitionMath.computeDisplayedImageRect(
            fittedRect = portraitFitted,
            viewportWidthPx = 400f,
            viewportHeightPx = 800f,
            zoomScale = 2.5f,
            panOffset = Offset(50f, -80f),
            verticalDragOffsetPx = 0f,
            dragScale = 1f,
        )
        assertEquals(1000f, zoomed.width, 0.5f)
        assertEquals(1500f, zoomed.height, 0.5f)
        assertEquals(200f - 500f + 50f, zoomed.left, 0.5f)
        assertEquals(400f - 750f - 80f, zoomed.top, 0.5f)

        // Two-pane tablet window-to-overlay local conversion and partial scroll visibility check
        val halfScrolledAnchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(640f, -120f, 940f, 280f),
            visibleBoundsInWindow = Rect(640f, 40f, 940f, 280f),
            cornerRadiusDp = 16f,
        )
        assertTrue(halfScrolledAnchor.hasValidGeometry)
        assertTrue(halfScrolledAnchor.hasVisibleBounds)
        val localUnclipped = ArtbookHeroTransitionMath.toOverlayLocalRect(
            windowRect = halfScrolledAnchor.unclippedBoundsInWindow,
            overlayTopLeftInWindow = Offset(40f, 20f),
        )
        assertEquals(Rect(600f, -140f, 900f, 260f), localUnclipped)
        val visibleClip = ArtbookHeroTransitionMath.resolveVisibleLocalClipRect(
            anchor = halfScrolledAnchor,
            overlayTopLeftInWindow = Offset(40f, 20f),
            viewportWidthPx = 1200f,
            viewportHeightPx = 780f,
        )
        assertEquals(Rect(600f, 20f, 900f, 260f), visibleClip)

        // Completely scrolled off-screen item (empty visibleBoundsInWindow) is rejected
        val offscreenPrefetchedAnchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(100f, -600f, 400f, -100f),
            visibleBoundsInWindow = Rect.Zero,
        )
        assertTrue(offscreenPrefetchedAnchor.hasValidGeometry)
        assertFalse(offscreenPrefetchedAnchor.hasVisibleBounds)
        assertFalse(
            ArtbookHeroTransitionMath.isAnchorVisibleInOverlay(
                anchor = offscreenPrefetchedAnchor,
                overlayTopLeftInWindow = Offset.Zero,
                viewportWidthPx = 412f,
                viewportHeightPx = 892f,
            ),
        )
        assertNull(
            ArtbookHeroTransitionMath.resolveVisibleLocalClipRect(
                anchor = ArtbookSourceAnchor(Rect(100f, 1200f, 300f, 1500f)),
                overlayTopLeftInWindow = Offset.Zero,
                viewportWidthPx = 412f,
                viewportHeightPx = 892f,
            ),
        )
        // lerped rect & default parameters of computeDisplayedImageRect / captureArtbookSourceAnchorFromCoordinates
        val midRect = ArtbookHeroTransitionMath.lerpRect(
            start = Rect(0f, 100f, 100f, 200f),
            stop = Rect(100f, 300f, 300f, 700f),
            fraction = 0.5f,
        )
        assertEquals(Rect(50f, 200f, 200f, 450f), midRect)
        val idleDisplayed = ArtbookHeroTransitionMath.computeDisplayedImageRect(
            fittedRect = portraitFitted,
            viewportWidthPx = 400f,
            viewportHeightPx = 800f,
        )
        assertEquals(portraitFitted, idleDisplayed)
        assertNull(
            captureArtbookSourceAnchorFromCoordinates(
                coordinates = null,
                cornerRadiusDp = 8f,
                imageUrl = "https://pic.wenku8.com/pictures/1/1/1.jpg",
            ),
        )
    }

    @Test
    fun heroFlightCanvas_rendersClippedSourcePixelsAtStartAndFullTargetPixelsAtEnd() {
        val redBmp = createTestBitmap(100, 100, AndroidColor.RED)
        var progress by mutableFloatStateOf(0f)
        var drawAlpha by mutableFloatStateOf(1f)

        composeTestRule.setContent {
            Box(
                modifier = Modifier
                    .size(200.dp)
                    .background(Color.Blue),
            ) {
                ArtbookHeroFlightCanvas(
                    bitmap = redBmp,
                    startRectProvider = { Rect(20f, 20f, 80f, 80f) },
                    endRectProvider = { Rect(0f, 0f, 200f, 200f) },
                    startClipRectProvider = { Rect(20f, 40f, 80f, 80f) }, // simulates top-clipped scrolled card
                    endClipRectProvider = { Rect(0f, 0f, 200f, 200f) },
                    startCornerRadiusPx = 8f,
                    endCornerRadiusPx = 0f,
                    progressProvider = { progress },
                    alphaProvider = { drawAlpha },
                    modifier = Modifier.testTag(ArtbookTestTags.HERO_FLIGHT_CANVAS),
                )
            }
        }
        composeTestRule.waitForIdle()

        // t = 0: inside visible clip (50, 60) is red; clipped-out top strip (50, 25) & outer (160, 160) show blue!
        val startPixels = composeTestRule.onNodeWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS)
            .captureToImage()
            .toPixelMap()
        assertTrue("Visible region at t=0 should be painted red", startPixels[50, 60].red > 0.8f && startPixels[50, 60].blue < 0.1f)
        assertTrue("Clipped top strip at t=0 must remain blue backdrop", startPixels[50, 25].blue > 0.8f && startPixels[50, 25].red < 0.1f)
        assertTrue("Region outside source rect at t=0 must remain blue backdrop", startPixels[160, 160].blue > 0.8f && startPixels[160, 160].red < 0.1f)

        // t = 1: full viewport (including top & bottom-right) is now painted red!
        progress = 1f
        composeTestRule.waitForIdle()
        val endPixels = composeTestRule.onNodeWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS)
            .captureToImage()
            .toPixelMap()
        assertTrue("Top strip should unclip to red at t=1", endPixels[50, 25].red > 0.8f && endPixels[50, 25].blue < 0.1f)
        assertTrue("Bottom-right should fill target rect red at t=1", endPixels[160, 160].red > 0.8f && endPixels[160, 160].blue < 0.1f)

        // alpha = 0: early return leaves blue backdrop untouched
        drawAlpha = 0f
        composeTestRule.waitForIdle()
        val hiddenPixels = composeTestRule.onNodeWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS)
            .captureToImage()
            .toPixelMap()
        assertTrue("Zero alpha should show blue backdrop", hiddenPixels[100, 100].blue > 0.8f && hiddenPixels[100, 100].red < 0.1f)
    }

    @Test
    fun anchorRegistry_identitySafeUnregisterAndCrossChapterIsolation() {
        val registry = ReaderIllustrationAnchorRegistry()
        val anchorOld = ArtbookSourceAnchor(Rect(0f, 0f, 100f, 100f), imageUrl = "old", imageIndex = 0)
        val anchorNew = ArtbookSourceAnchor(Rect(20f, 30f, 220f, 330f), imageUrl = "new", imageIndex = 0)
        val anchorOtherChapter = ArtbookSourceAnchor(Rect(10f, 10f, 80f, 80f), imageUrl = "ch2", imageIndex = 0)

        val providerOld: () -> ArtbookSourceAnchor? = { anchorOld }
        val providerNew: () -> ArtbookSourceAnchor? = { anchorNew }
        val providerOther: () -> ArtbookSourceAnchor? = { anchorOtherChapter }

        registry.register(cid = 1001, imageIndexInChapter = 0, provider = providerOld)
        registry.register(cid = 1002, imageIndexInChapter = 0, provider = providerOther)
        assertEquals(anchorOld, registry.resolve(1001, 0))
        assertEquals(anchorOtherChapter, registry.resolve(1002, 0))

        // Newer card replaces older card before older card disposes -> old unregister must NOT clobber new!
        registry.register(cid = 1001, imageIndexInChapter = 0, provider = providerNew)
        registry.unregister(cid = 1001, imageIndexInChapter = 0, provider = providerOld)
        assertEquals(anchorNew, registry.resolve(1001, 0))

        // Unregistering active provider removes only its key
        registry.unregister(cid = 1001, imageIndexInChapter = 0, provider = providerNew)
        assertNull(registry.resolve(1001, 0))
        assertEquals(anchorOtherChapter, registry.resolve(1002, 0))

        registry.clear()
        assertNull(registry.resolve(1002, 0))
    }

    @Test
    fun resolveMemoryCachedArtbookBitmap_prefersAnchorThenCanonicalCoilMemoryCache() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val anchorBmp = createTestBitmap(120, 180, AndroidColor.RED)
        val coverBmp = createTestBitmap(210, 300, AndroidColor.BLUE)
        val illusBmp = createTestBitmap(320, 480, AndroidColor.GREEN)

        // 1. Live anchor bitmap returned directly
        assertSame(
            anchorBmp,
            resolveMemoryCachedArtbookBitmap(
                context = context,
                imageUrl = "https://img.wenku8.com/image/1/1143/1143s.jpg",
                coverAid = 1143,
                anchorBitmap = anchorBmp,
            ),
        )

        // 2. Recycled anchor bitmap is skipped cleanly in favor of Coil MemoryCache canonical cover key
        val memCache = SingletonImageLoader.get(context).memoryCache
        assertNotNull(memCache)
        val coverKey = MemoryCache.Key(WenkuImageRequests.canonicalCoverCacheKey(1143))
        val illusUrl = "https://pic.wenku8.com/pictures/2/2048/001.jpg"
        val illusKey = MemoryCache.Key(requireNotNull(WenkuImageRequests.canonicalIllustrationCacheKey(illusUrl)))
        memCache!![coverKey] = MemoryCache.Value(coverBmp.asImage())
        memCache[illusKey] = MemoryCache.Value(illusBmp.asImage())

        val recycledBmp = createTestBitmap(50, 50, AndroidColor.GRAY).apply { recycle() }
        assertSame(
            coverBmp,
            resolveMemoryCachedArtbookBitmap(
                context = context,
                imageUrl = "https://img.wenku8.com/image/1/1143/1143s.jpg",
                coverAid = 1143,
                anchorBitmap = recycledBmp,
            ),
        )
        assertSame(
            illusBmp,
            resolveMemoryCachedArtbookBitmap(
                context = context,
                imageUrl = illusUrl,
            ),
        )

        // 3. Unknown uncached URL returns null cleanly
        assertNull(
            resolveMemoryCachedArtbookBitmap(
                context = context,
                imageUrl = "https://pic.wenku8.com/pictures/9/9999/not_cached.jpg",
            ),
        )
        memCache.remove(coverKey)
        memCache.remove(illusKey)
    }

    // ---------------------------------------------------------------------------------------------
    // 2. Lightbox Enter / Exit / Interrupt / Drag-Rebound / Fallback / E-Ink Choreography Tests
    // ---------------------------------------------------------------------------------------------

    @Test
    fun lightboxHeroTransition_enterHandoffReturnFlightAndHiddenSourceSync() {
        val imgFile = createTestImageFile("hero_1.jpg", 360, 540, AndroidColor.CYAN)
        val cachedBmp = createTestBitmap(360, 540, AndroidColor.CYAN)
        val imageUrl = "https://pic.wenku8.com/pictures/7/7001/001.jpg"
        val anchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(32f, 120f, 180f, 342f),
            visibleBoundsInWindow = Rect(32f, 120f, 180f, 342f),
            cornerRadiusDp = 16f,
            imageUrl = imageUrl,
            imageIndex = 0,
            cachedBitmap = cachedBmp,
        )

        var isOpen by mutableStateOf(true)
        val dismissCount = AtomicInteger(0)
        val hiddenHistory = mutableListOf<Int?>()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                if (isOpen) {
                    ArtbookLightboxOverlay(
                        novelTitle = "测试轻小说",
                        chapterTitle = "测试轻小说",
                        imageUrls = listOf(imageUrl),
                        isSingleImagePreview = true,
                        sourceAnchor = anchor,
                        returnAnchorProvider = { _, _ -> anchor },
                        onActiveHiddenImageChanged = { idx, _ -> hiddenHistory.add(idx) },
                        imageFileResolver = { imgFile },
                        ioDispatcher = Dispatchers.Unconfined,
                        onDismiss = {
                            dismissCount.incrementAndGet()
                            isOpen = false
                        },
                    )
                }
            }
        }

        // Mid-enter: hero flight canvas is actively rendering and underlying source is hidden
        composeTestRule.mainClock.advanceTimeBy(64L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).assertIsDisplayed()
        assertTrue("Source thumbnail should be hidden during hero enter", hiddenHistory.lastOrNull() == 0)

        // Settle enter -> hero canvas hands off to live pager canvas
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithTag("${ArtbookTestTags.CANVAS_PREFIX}0").assertIsDisplayed()

        // Tap close with manual clock -> hero return flight renders before onDismiss fires
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeBy(48L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).assertIsDisplayed()
        assertEquals(0, dismissCount.get())

        // Finish return flight -> overlay unmounts, onDismiss invoked strictly once, source restored
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount.get())
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
        assertNull("Source artwork visibility must be restored after dismiss", hiddenHistory.lastOrNull())
    }

    @Test
    fun lightboxHeroTransition_midEnterInterruptReversesCleanlyAndGuardsDoubleDismiss() {
        val imgFile = createTestImageFile("hero_interrupt.jpg", 320, 480, AndroidColor.MAGENTA)
        val cachedBmp = createTestBitmap(320, 480, AndroidColor.MAGENTA)
        val imageUrl = "https://pic.wenku8.com/pictures/7/7002/001.jpg"
        val anchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(24f, 96f, 160f, 300f),
            cornerRadiusDp = 12f,
            imageUrl = imageUrl,
            imageIndex = 0,
            cachedBitmap = cachedBmp,
        )

        var isOpen by mutableStateOf(true)
        val dismissCount = AtomicInteger(0)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                if (isOpen) {
                    ArtbookLightboxOverlay(
                        novelTitle = "中断测试",
                        chapterTitle = "中断测试",
                        imageUrls = listOf(imageUrl),
                        sourceAnchor = anchor,
                        returnAnchorProvider = { _, _ -> anchor },
                        imageFileResolver = { imgFile },
                        ioDispatcher = Dispatchers.Unconfined,
                        onDismiss = {
                            dismissCount.incrementAndGet()
                            isOpen = false
                        },
                    )
                }
            }
        }

        // Interrupt mid-enter with rapid double clicks on close button
        composeTestRule.mainClock.advanceTimeBy(48L)
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()

        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        assertEquals(1, dismissCount.get())
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    @Test
    fun lightboxVerticalDrag_shortDragRebounds_longDragTriggersHeroReturn() {
        val imgFile = createTestImageFile("hero_drag.jpg", 360, 540, AndroidColor.YELLOW)
        val cachedBmp = createTestBitmap(360, 540, AndroidColor.YELLOW)
        val imageUrl = "https://pic.wenku8.com/pictures/7/7003/001.jpg"
        val anchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(40f, 140f, 200f, 380f),
            cornerRadiusDp = 16f,
            imageUrl = imageUrl,
            imageIndex = 0,
            cachedBitmap = cachedBmp,
        )

        var isOpen by mutableStateOf(true)
        val dismissCount = AtomicInteger(0)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                if (isOpen) {
                    ArtbookLightboxOverlay(
                        novelTitle = "下拉测试",
                        chapterTitle = "下拉测试",
                        imageUrls = listOf(imageUrl),
                        isSingleImagePreview = true,
                        sourceAnchor = anchor,
                        returnAnchorProvider = { _, _ -> anchor },
                        imageFileResolver = { imgFile },
                        ioDispatcher = Dispatchers.Unconfined,
                        onDismiss = {
                            dismissCount.incrementAndGet()
                            isOpen = false
                        },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. Short vertical drag (< 128dp threshold) -> rebounds cleanly and stays open
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 60f, durationMillis = 120)
        }
        composeTestRule.waitForIdle()
        assertEquals(0, dismissCount.get())
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

        // 2. Long vertical drag (>= 128dp threshold) -> collapses back into source anchor and dismisses
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).performTouchInput {
            swipeDown(startY = top + 120f, endY = bottom - 80f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount.get())
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    @Test
    fun lightboxExitFallback_whenSwipedToOffscreenImageOrRotatedOrSpreadEnabled() {
        val file1 = createTestImageFile("fb_1.jpg", 300, 450, AndroidColor.RED)
        val file2 = createTestImageFile("fb_2.jpg", 300, 450, AndroidColor.BLUE)
        val bmp1 = createTestBitmap(300, 450, AndroidColor.RED)
        val url1 = "https://pic.wenku8.com/pictures/7/7004/001.jpg"
        val url2 = "https://pic.wenku8.com/pictures/7/7004/002.jpg"
        val anchor0 = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(30f, 120f, 180f, 345f),
            cornerRadiusDp = 8f,
            imageUrl = url1,
            imageIndex = 0,
            cachedBitmap = bmp1,
        )

        // Subcase A: Swipe to image #1 (not visible on screen -> returnAnchorProvider returns null) -> fallback fade
        var isOpen by mutableStateOf(true)
        val dismissCount = AtomicInteger(0)
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                if (isOpen) {
                    ArtbookLightboxOverlay(
                        novelTitle = "降级测试",
                        chapterTitle = "插图",
                        imageUrls = listOf(url1, url2),
                        sourceAnchor = anchor0,
                        returnAnchorProvider = { idx, _ -> if (idx == 0) anchor0 else null },
                        imageFileResolver = { u -> if (u == url1) file1 else file2 },
                        ioDispatcher = Dispatchers.Unconfined,
                        onDismiss = {
                            dismissCount.incrementAndGet()
                            isOpen = false
                        },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ArtbookTestTags.PAGER).performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeBy(48L)
        composeTestRule.waitForIdle()
        // Must NOT fly back to anchor0 when dismissing image #1
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).fetchSemanticsNodes().size,
        )
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount.get())

        // Subcase B: Reopen on image #0, rotate 90°, then dismiss -> fallback fade (no misaligned hero flight)
        isOpen = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.ROTATE_BUTTON).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeBy(48L)
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).fetchSemanticsNodes().size,
        )
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(2, dismissCount.get())
    }

    @Test
    fun lightboxEinkMode_snapsImmediatelyWithZeroHeroFlightFrames() {
        val imgFile = createTestImageFile("eink_1.jpg", 320, 480, AndroidColor.DKGRAY)
        val cachedBmp = createTestBitmap(320, 480, AndroidColor.DKGRAY)
        val url = "https://pic.wenku8.com/pictures/7/7005/001.jpg"
        val anchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(30f, 100f, 170f, 310f),
            cornerRadiusDp = 4f,
            imageUrl = url,
            imageIndex = 0,
            cachedBitmap = cachedBmp,
        )

        var isOpen by mutableStateOf(true)
        val dismissCount = AtomicInteger(0)
        val hiddenUpdates = mutableListOf<Int?>()

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.E_INK) {
                if (isOpen) {
                    ArtbookLightboxOverlay(
                        novelTitle = "水墨屏测试",
                        chapterTitle = "水墨屏测试",
                        imageUrls = listOf(url),
                        isSingleImagePreview = true,
                        sourceAnchor = anchor,
                        returnAnchorProvider = { _, _ -> anchor },
                        onActiveHiddenImageChanged = { idx, _ -> hiddenUpdates.add(idx) },
                        imageFileResolver = { imgFile },
                        ioDispatcher = Dispatchers.Unconfined,
                        onDismiss = {
                            dismissCount.incrementAndGet()
                            isOpen = false
                        },
                    )
                }
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()

        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).fetchSemanticsNodes().size,
        )
        assertTrue(hiddenUpdates.all { it == null })

        // Close snaps immediately in E-Ink mode without waiting for spring animation
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount.get())
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    @Test
    fun lightboxZoomedDismiss_spreadFallback_andAnchorlessEnterVerticalDragFallback() {
        val file1 = createTestImageFile("zoom_1.jpg", 400, 600, AndroidColor.RED)
        val file2 = createTestImageFile("zoom_2.jpg", 400, 600, AndroidColor.BLUE)
        val bmp1 = createTestBitmap(400, 600, AndroidColor.RED)
        val url1 = "https://pic.wenku8.com/pictures/7/7006/001.jpg"
        val url2 = "https://pic.wenku8.com/pictures/7/7006/002.jpg"
        val anchor0 = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(30f, 120f, 190f, 360f),
            cornerRadiusDp = 12f,
            imageUrl = url1,
            imageIndex = 0,
            cachedBitmap = bmp1,
        )

        // 1. Zoom in 2.5x via double-tap, then close -> starts hero return smoothly from zoomed rect
        var isOpen by mutableStateOf(true)
        var enableAnchor by mutableStateOf(true)
        var skipAnim by mutableStateOf(false)
        val dismissCount = AtomicInteger(0)
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (isOpen) {
                        ArtbookLightboxOverlay(
                            novelTitle = "缩放与跨页测试",
                            chapterTitle = "插图",
                            imageUrls = listOf(url1, url2),
                            sourceAnchor = if (enableAnchor) anchor0 else null,
                            returnAnchorProvider = { idx, _ ->
                                if (enableAnchor && idx == 0) anchor0 else null
                            },
                            skipEnterExitAnimation = skipAnim,
                            imageFileResolver = { u -> if (u == url1) file1 else file2 },
                            ioDispatcher = Dispatchers.Unconfined,
                            onDismiss = {
                                dismissCount.incrementAndGet()
                                isOpen = false
                            },
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ArtbookTestTags.CANVAS_PREFIX}0")
            .performTouchInput { doubleClick(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount.get())

        // 2. Enable DoubleSpread (`跨页拼合`) -> closing falls back cleanly without single-image hero flight
        isOpen = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.SPREAD_TOGGLE_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeBy(48L)
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).fetchSemanticsNodes().size,
        )
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        assertEquals(2, dismissCount.get())

        // 3. Anchorless fallback enter (e.g., temporary peek) + vertical drag-to-dismiss fallback
        enableAnchor = false
        isOpen = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).performTouchInput {
            swipeDown(startY = top + 120f, endY = bottom - 80f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()
        assertEquals(3, dismissCount.get())
    }

    @Test
    fun lightboxSkipEnterExitAnimation_snapsImmediatelyWithZeroHeroFlightFrames() {
        val imgFile = createTestImageFile("skip_anim_1.jpg", 320, 480, AndroidColor.DKGRAY)
        val cachedBmp = createTestBitmap(320, 480, AndroidColor.DKGRAY)
        val url = "https://pic.wenku8.com/pictures/7/7007/001.jpg"
        val anchor = ArtbookSourceAnchor(
            unclippedBoundsInWindow = Rect(30f, 100f, 170f, 310f),
            cornerRadiusDp = 8f,
            imageUrl = url,
            imageIndex = 0,
            cachedBitmap = cachedBmp,
        )

        var isOpen by mutableStateOf(true)
        val dismissCount = AtomicInteger(0)

        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (isOpen) {
                        ArtbookLightboxOverlay(
                            novelTitle = "纯插图章自动进入",
                            chapterTitle = "插图",
                            imageUrls = listOf(url),
                            isAutoEnteredIllustrationChapter = true,
                            sourceAnchor = anchor,
                            returnAnchorProvider = { _, _ -> anchor },
                            skipEnterExitAnimation = true,
                            imageFileResolver = { imgFile },
                            ioDispatcher = Dispatchers.Unconfined,
                            onDismiss = {
                                dismissCount.incrementAndGet()
                                isOpen = false
                            },
                        )
                    }
                }
            }
        }
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ArtbookTestTags.HERO_FLIGHT_CANVAS).fetchSemanticsNodes().size,
        )

        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.waitForIdle()
        assertEquals(1, dismissCount.get())
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    // ---------------------------------------------------------------------------------------------
    // 3. Reader Modes: CONTINUOUS_SCROLL (上下卷轴) + All Paged Modes
    // ---------------------------------------------------------------------------------------------

    @Test
    fun continuousScrollMode_inlineIllustrationsOpenAndDismissAfterVerticalScrolling() {
        val file1 = createTestImageFile("scroll_ill_1.jpg", 420, 560, AndroidColor.CYAN)
        val file2 = createTestImageFile("scroll_ill_2.jpg", 420, 560, AndroidColor.GREEN)
        val url1 = "https://pic.wenku8.com/pictures/8/8001/001.jpg"
        val url2 = "https://pic.wenku8.com/pictures/8/8001/002.jpg"
        val urlMap = mapOf(url1 to file1, url2 to file2)

        seedMixedIllustrationChapter(
            aid = 8001,
            cid = 8101,
            urls = listOf(url1, url2),
            paragraphsBetween = 14,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 8001,
                        novelTitle = "上下卷轴测试",
                        vid = 1,
                        cid = 8101,
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 卷轴插图",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    artbookImageFileResolver = { u -> urlMap[u] },
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // Verify Continuous Scroll list is active and scroll to illustration #0
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performScrollToIndex(2)
        composeTestRule.waitForIdle()

        // Tap inline lightbox badge on illustration #0 -> opens lightbox -> closes cleanly
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)

        // Scroll further down to illustration #1 (pushing illustration #0 off-screen)
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performScrollToIndex(17)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}1")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

        // Dismiss via vertical drag-to-dismiss -> cleanly returns to continuous scroll list
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).performTouchInput {
            swipeDown(startY = top + 120f, endY = bottom - 80f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).assertIsDisplayed()
    }

    @Test
    fun allPagedReaderModes_coverSlideCurlSpringAndVerticalBunkobon_openAndDismissIllustrationCleanly() {
        val modes = listOf(
            ReaderPageTurnMode.COVER_SLIDE,
            ReaderPageTurnMode.SIMULATION_CURL,
            ReaderPageTurnMode.SPRING_SLIDE,
            ReaderPageTurnMode.VERTICAL_BUNKOBON,
        )
        val file1 = createTestImageFile("paged_ill_1.jpg", 360, 500, AndroidColor.BLUE)
        val url1 = "https://pic.wenku8.com/pictures/8/8002/001.jpg"

        seedMixedIllustrationChapter(
            aid = 8002,
            cid = 8201,
            urls = listOf(url1),
            paragraphsBetween = 2,
        )

        var activeMode by mutableStateOf(modes.first())
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 8002,
                        novelTitle = "全翻页模式测试",
                        vid = 1,
                        cid = 8201,
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 翻页插图",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerPageTurnMode = activeMode,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    artbookImageFileResolver = { file1 },
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        for (mode in modes) {
            activeMode = mode
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).assertIsDisplayed()

            // In `VERTICAL_BUNKOBON` (RTL), title + opening paragraph occupy page 0 and the
            // dedicated illustration plate sits on page 1; advance one RTL page if not yet visible.
            val buttonTag = "${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0"
            val isAlreadyVisible = runCatching {
                composeTestRule.onNodeWithTag(buttonTag).assertIsDisplayed()
                true
            }.getOrDefault(false)
            if (!isAlreadyVisible) {
                composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                    if (mode == ReaderPageTurnMode.VERTICAL_BUNKOBON) swipeRight() else swipeLeft()
                }
                composeTestRule.waitForIdle()
            }

            composeTestRule.onNodeWithTag(buttonTag)
                .assertIsDisplayed()
                .performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithTag(ArtbookTestTags.OVERLAY)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

            composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
            composeTestRule.waitForIdle()
            assertEquals(
                "Overlay should dismiss cleanly in mode $mode",
                0,
                composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size,
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // 4. Multi-Screen-Size Matrix: Narrow Phone, Landscape Phone, Expanded Two-Pane Tablet
    // ---------------------------------------------------------------------------------------------

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp")
    fun narrowPhoneScreen_detailCoverAndContinuousScrollIllustrationTransitionsWorkCleanly() {
        val coverFile = createTestImageFile("narrow_cover.jpg", 240, 340, AndroidColor.RED)
        val detailRepository = seedDetailNovel(aid = 9001, title = "窄屏封面测试")
        val bookshelfRepository = BookshelfRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val downloadRepository = NovelDownloadRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            assetRootsProvider = { listOf(tempFolder.root) },
            applicationScope = testScope,
            appContext = null,
            ioDispatcher = Dispatchers.Unconfined,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 9001,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    coverLightboxImageFileResolver = { coverFile },
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w320dp-h640dp")
    fun narrowPhoneScreen_continuousScrollIllustrationOpensAndDismissesCleanly() {
        val file1 = createTestImageFile("narrow_scroll_ill.jpg", 300, 420, AndroidColor.MAGENTA)
        val url1 = "https://pic.wenku8.com/pictures/9/9005/001.jpg"
        seedMixedIllustrationChapter(
            aid = 9005,
            cid = 9501,
            urls = listOf(url1),
            paragraphsBetween = 6,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 9005,
                        novelTitle = "窄屏卷轴测试",
                        vid = 1,
                        cid = 9501,
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 窄屏插图",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    artbookImageFileResolver = { file1 },
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performScrollToIndex(2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w892dp-h412dp")
    fun landscapePhoneScreen_coverOpensAndLiveAnchorUpdatesForReturnFlight() {
        val coverFile = createTestImageFile("land_cover.jpg", 240, 340, AndroidColor.BLUE)
        val detailRepository = seedDetailNovel(aid = 9002, title = "横屏封面测试")
        val bookshelfRepository = BookshelfRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val downloadRepository = NovelDownloadRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            assetRootsProvider = { listOf(tempFolder.root) },
            applicationScope = testScope,
            appContext = null,
            ioDispatcher = Dispatchers.Unconfined,
        )

        var capturedAnchor: ArtbookSourceAnchor? = null
        var liveProvider: (() -> ArtbookSourceAnchor?)? = null
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 9002,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onOpenCoverLightboxWithAnchor = { _, _, anchor, provider ->
                        capturedAnchor = anchor
                        liveProvider = provider
                    },
                    coverLightboxImageFileResolver = { coverFile },
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        val anchor = capturedAnchor
        assertNotNull("Cover tap must emit a live ArtbookSourceAnchor", anchor)
        assertTrue(anchor!!.hasVisibleBounds)
        assertEquals(9002, anchor.coverAid)
        val refreshed = liveProvider?.invoke()
        assertNotNull(refreshed)
        assertTrue(refreshed!!.hasVisibleBounds)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun expandedTwoPaneTablet_rightPaneCoverAndDualColumnAndScrollReaderWorkCleanly() {
        val coverFile = createTestImageFile("tablet_cover.jpg", 240, 340, AndroidColor.CYAN)
        val detailRepository = seedDetailNovel(aid = 9003, title = "平板双栏封面测试", inBookshelf = true)
        val discoveryRepository = DiscoveryRepository(database = database, apiClient = fakeGateway)
        val bookshelfRepository = BookshelfRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Unconfined,
        )
        val downloadRepository = NovelDownloadRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            assetRootsProvider = { listOf(tempFolder.root) },
            applicationScope = testScope,
            appContext = null,
            ioDispatcher = Dispatchers.Unconfined,
        )

        // Pre-populate Coil MemoryCache + local artbook cache file so two-pane cover hero expands
        // offline with Frame-0 bitmap and zero network calls.
        val context = ApplicationProvider.getApplicationContext<Context>()
        val coverBmp = createTestBitmap(240, 340, AndroidColor.CYAN)
        val coverCacheKey = MemoryCache.Key(WenkuImageRequests.canonicalCoverCacheKey(9003))
        SingletonImageLoader.get(context).memoryCache?.set(coverCacheKey, MemoryCache.Value(coverBmp.asImage()))
        val artbookCacheDir = File(context.cacheDir, WenkuImageRequests.ARTBOOK_CACHE_DIR_NAME).apply { mkdirs() }
        val cachedCoverUrl = fakeGateway.resolveCoverUrl(9003)
        val cachedCoverName = org.mewx.wenku8.data.remote.parser.WenkuXmlParsers.generateLegacyImageFileName(cachedCoverUrl)
        val localCachedCover = File(artbookCacheDir, cachedCoverName)
        coverFile.copyTo(localCachedCover, overwrite = true)

        var externalAid by mutableStateOf(9003)
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.BOOKSHELF,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        discoveryRepository = discoveryRepository,
                        bookshelfRepository = bookshelfRepository,
                        novelDetailRepository = detailRepository,
                        novelDownloadRepository = downloadRepository,
                        externalOpenNovelAid = externalAid,
                        onExternalLaunchConsumed = { externalAid = 0 },
                    )
                }
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER).assertIsDisplayed()

        // Tap cover in right-hand pane -> full-window lightbox expands & closes cleanly
        composeTestRule.onNodeWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(ArtbookTestTags.OVERLAY)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
        SingletonImageLoader.get(context).memoryCache?.remove(coverCacheKey)
        localCachedCover.delete()
        assertTrue(coverFile.exists())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp")
    fun expandedTabletReader_dualColumnSpreadAndCenteredContinuousScroll_openAndDismissCleanly() {
        val file1 = createTestImageFile("tab_ill_1.jpg", 420, 600, AndroidColor.GREEN)
        val url1 = "https://pic.wenku8.com/pictures/9/9004/001.jpg"
        seedMixedIllustrationChapter(
            aid = 9004,
            cid = 9401,
            urls = listOf(url1),
            paragraphsBetween = 3,
        )

        var mode by mutableStateOf(ReaderPageTurnMode.COVER_SLIDE)
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 9004,
                        novelTitle = "平板阅读插图测试",
                        vid = 1,
                        cid = 9401,
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 双栏与卷轴",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerPageTurnMode = mode,
                        readerColumnMode = ReaderColumnMode.DUAL,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    artbookImageFileResolver = { file1 },
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // 1. Tablet Dual-Column Spread
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)

        // 2. Switch to Tablet Centered Continuous Scroll (`widthIn(max = 680.dp)`)
        mode = ReaderPageTurnMode.CONTINUOUS_SCROLL
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performScrollToIndex(2)
        composeTestRule.waitForIdle()

        // On an 800dp-tall tablet, a 680dp-wide portrait illustration extends past the bottom edge;
        // long-pressing the visible upper region opens directly from its clipped visible bounds!
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_PREFIX}0")
            .performTouchInput { longClick(Offset(centerX, top + 120f)) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).performTouchInput {
            swipeUp(startY = bottom - 120f, endY = top + 80f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)

        // Scrolling down further brings the bottom-right corner badge into view -> tap works too!
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput {
            swipeUp(startY = bottom - 120f, endY = top + 120f, durationMillis = 180)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).fetchSemanticsNodes().size)
    }

    // ---------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------

    private fun createTestBitmap(width: Int, height: Int, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        return bmp
    }

    private fun createTestImageFile(name: String, width: Int, height: Int, color: Int): File {
        val file = tempFolder.newFile(name)
        val bmp = createTestBitmap(width, height, color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()
        return file
    }

    private fun seedMixedIllustrationChapter(
        aid: Int,
        cid: Int,
        urls: List<String>,
        paragraphsBetween: Int,
    ) = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                title = "轻小说测试 $aid",
                author = "测试作者",
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 1,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = cid, chapterTitle = "第一章"),
                    ),
                ),
            ),
        )
        val raw = buildString {
            appendLine("第一卷 第一章")
            appendLine("　　开篇第一段正文内容，用来模拟正常的轻小说阅读排版。")
            urls.forEachIndexed { idx, url ->
                appendLine("<!--image-->$url<!--image-->")
                repeat(paragraphsBetween) { p ->
                    appendLine("　　插图 ${idx + 1} 之后的第 ${p + 1} 段过渡正文，确保在上下卷轴模式下具有充足的滚动高度与视口边界变化。")
                }
            }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = cid,
                aid = aid,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = raw,
                byteLength = raw.toByteArray().size,
                sha256Checksum = "sha_$cid",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )
    }

    private fun seedDetailNovel(
        aid: Int,
        title: String,
        inBookshelf: Boolean = false,
    ): NovelDetailRepository {
        val nowMs = System.currentTimeMillis()
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = aid,
                    title = title,
                    author = "测试作者",
                    bookStatus = "连载中",
                    lastUpdate = "2026-11-30",
                    inBookshelf = inBookshelf,
                    metaSyncedAtMs = nowMs,
                ),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = aid,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = nowMs,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 1,
                        volumeTitle = "第一卷",
                        chapters = listOf(ParsedChapterToc(cid = aid * 10 + 1, chapterTitle = "序章")),
                    ),
                ),
            )
        }
        return NovelDetailRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    private class TransitionFakeCatalogGateway : WenkuCatalogGateway {
        override val isApiConfigured: Boolean = true
        override fun resolveCoverUrl(aid: Int): String = "https://img.wenku8.com/image/${aid / 1000}/$aid/${aid}s.jpg"
        override suspend fun downloadBinaryBytes(url: String): ByteArray? = null
        override suspend fun fetchNovelListPage(
            sortedBy: Wenku8API.NovelSortedBy,
            pageNumber: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListPage> = WenkuApiResult.Success(ParsedNovelListPage(1, emptyList()))

        override suspend fun searchNovelsByField(
            query: String,
            searchField: OnlineSearchField,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<Int>> = WenkuApiResult.Success(emptyList())

        override suspend fun fetchNovelShortInfo(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListItem> = WenkuApiResult.ApiNotConfigured

        override suspend fun fetchNovelFullMeta(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelFullMeta> = WenkuApiResult.ApiNotConfigured

        override suspend fun fetchNovelFullIntro(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<String> = WenkuApiResult.Success("简介内容")

        override suspend fun fetchNovelVolumeToc(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<ParsedVolumeToc>> = WenkuApiResult.ApiNotConfigured

        override suspend fun fetchChapterContent(
            aid: Int,
            cid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<String> = WenkuApiResult.ApiNotConfigured

        override suspend fun fetchCloudBookshelf(
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.Success(emptyList())
    }
}
