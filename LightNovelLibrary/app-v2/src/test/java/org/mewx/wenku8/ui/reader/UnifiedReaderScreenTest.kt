package org.mewx.wenku8.ui.reader

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.app.ActivityOptionsCompat
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.View
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.R
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.dao.OrderedChapterWithVolume
import org.mewx.wenku8.data.local.db.entity.BookmarkNoteEntity
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.local.preferences.ReaderCaptionLayoutConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.remote.api.OnlineSearchField
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.parser.ParsedCloudBookshelfEntry
import org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta
import org.mewx.wenku8.data.remote.parser.ParsedNovelListItem
import org.mewx.wenku8.data.remote.parser.ParsedNovelListPage
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ParsedChapterToc
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.data.repository.StorageAndCacheRepository
import org.mewx.wenku8.reader.engine.ChapterWindowBuffer
import org.mewx.wenku8.reader.engine.ChapterWindowSlot
import org.mewx.wenku8.reader.engine.DeterministicCellLineBreaker
import org.mewx.wenku8.reader.engine.PaginatedChapterLayout
import org.mewx.wenku8.reader.engine.ReaderLayoutConfig
import org.mewx.wenku8.reader.engine.ReaderPage
import org.mewx.wenku8.reader.engine.ReaderPageElement
import org.mewx.wenku8.reader.engine.ReaderWindowSnapshot
import org.mewx.wenku8.reader.engine.ReadingAnchor
import org.mewx.wenku8.reader.engine.StaticLayoutPaginator
import org.mewx.wenku8.reader.engine.WenkuChapterParser
import org.mewx.wenku8.reader.model.ReaderColumnMode
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.theme.AppScreenOrientationMode
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.mewx.wenku8.ui.theme.Wenku8TypographyAndShapes
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class UnifiedReaderScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: Wenku8Database
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var fakeGateway: FakeUnifiedReaderGateway

    @Before
    fun setUp() {
        val directExecutor = Executor { runnable -> runnable.run() }
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            Wenku8Database::class.java,
        )
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        tocSyncRepository = NovelTocSyncRepository(database)
        fakeGateway = FakeUnifiedReaderGateway()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun nineZoneMatrix_predictiveBackStrip_andVolumeKeyNonRepeatingRules() {
        // 1. LTR 9-zone matrix: Top = [Prev, Prev, Next], Middle = [Prev, HUD, Next], Bottom = [Next, Next, Next]
        assertEquals(
            ReaderTapZoneAction.PREV_PAGE,
            resolveNineZoneTapAction(50f, 50f, 300f, 600f, isRtlBook = false),
        )
        assertEquals(
            ReaderTapZoneAction.PREV_PAGE,
            resolveNineZoneTapAction(150f, 50f, 300f, 600f, isRtlBook = false),
        )
        assertEquals(
            ReaderTapZoneAction.NEXT_PAGE,
            resolveNineZoneTapAction(250f, 50f, 300f, 600f, isRtlBook = false),
        )
        assertEquals(
            ReaderTapZoneAction.PREV_PAGE,
            resolveNineZoneTapAction(50f, 300f, 300f, 600f, isRtlBook = false),
        )
        assertEquals(
            ReaderTapZoneAction.TOGGLE_HUD,
            resolveNineZoneTapAction(150f, 300f, 300f, 600f, isRtlBook = false),
        )
        assertEquals(
            ReaderTapZoneAction.NEXT_PAGE,
            resolveNineZoneTapAction(250f, 300f, 300f, 600f, isRtlBook = false),
        )
        assertEquals(
            ReaderTapZoneAction.NEXT_PAGE,
            resolveNineZoneTapAction(50f, 520f, 300f, 600f, isRtlBook = false),
        )

        // 2. RTL Bunkobon mirrors horizontal columns so left tap advances NEXT_PAGE and right tap goes PREV_PAGE
        assertEquals(
            ReaderTapZoneAction.NEXT_PAGE,
            resolveNineZoneTapAction(50f, 300f, 300f, 600f, isRtlBook = true),
        )
        assertEquals(
            ReaderTapZoneAction.PREV_PAGE,
            resolveNineZoneTapAction(250f, 300f, 300f, 600f, isRtlBook = true),
        )
        assertEquals(
            ReaderTapZoneAction.TOGGLE_HUD,
            resolveNineZoneTapAction(150f, 300f, 300f, 600f, isRtlBook = true),
        )

        // 3. Non-repeating hardware volume keys: single page step on repeatCount == 0, consumes UP & repeats
        assertEquals(
            ReaderTapZoneAction.NEXT_PAGE,
            evaluateHardwareVolumeKeyPaging(
                volumeKeyPagingEnabled = true,
                isModalOverlayOpen = false,
                keyCode = AndroidKeyEvent.KEYCODE_VOLUME_DOWN,
                action = AndroidKeyEvent.ACTION_DOWN,
                repeatCount = 0,
            ),
        )
        assertEquals(
            ReaderTapZoneAction.PREV_PAGE,
            evaluateHardwareVolumeKeyPaging(
                volumeKeyPagingEnabled = true,
                isModalOverlayOpen = false,
                keyCode = AndroidKeyEvent.KEYCODE_VOLUME_UP,
                action = AndroidKeyEvent.ACTION_DOWN,
                repeatCount = 0,
            ),
        )
        assertNull(
            evaluateHardwareVolumeKeyPaging(
                volumeKeyPagingEnabled = true,
                isModalOverlayOpen = false,
                keyCode = AndroidKeyEvent.KEYCODE_VOLUME_DOWN,
                action = AndroidKeyEvent.ACTION_DOWN,
                repeatCount = 3,
            ),
        )
        assertTrue(
            shouldConsumeHardwareVolumeKeyEvent(
                volumeKeyPagingEnabled = true,
                isModalOverlayOpen = false,
                keyCode = AndroidKeyEvent.KEYCODE_VOLUME_DOWN,
            ),
        )
        assertFalse(
            shouldConsumeHardwareVolumeKeyEvent(
                volumeKeyPagingEnabled = true,
                isModalOverlayOpen = true,
                keyCode = AndroidKeyEvent.KEYCODE_VOLUME_DOWN,
            ),
        )
    }

    @Test
    fun unifiedReaderScreen_hudToggle_opaqueSliderReflowCapsule_bookmarkAndUndoJump() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { fontSize, lineDist, paraDist, edgeDist ->
                        currentPrefs = currentPrefs.copy(
                            readerFontSizeSp = fontSize,
                            readerLineDistanceDp = lineDist,
                            readerParagraphDistanceDp = paraDist,
                            readerPageEdgeDistanceDp = edgeDist,
                        )
                    },
                    onReaderPageTurnModeChanged = { mode ->
                        currentPrefs = currentPrefs.copy(readerPageTurnMode = mode)
                    },
                    onReaderPaperPresetChanged = { preset ->
                        currentPrefs = currentPrefs.copy(readerPaperPreset = preset)
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // HUD starts hidden for zero-clutter immersion
        composeTestRule.onAllNodesWithTag(ReaderTestTags.HUD_FLOATING_TOOLBAR).assertCountEquals(0)

        // Tap center zone -> HUD floating toolbar and top bar appear
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_FLOATING_TOOLBAR).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR).assertIsDisplayed()

        // Toggle bookmark -> persists into BookmarkNoteDao
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BOOKMARK_TOGGLE).performClick()
        composeTestRule.waitForIdle()
        val bookmarksAfterAdd = runBlocking {
            database.bookmarkNoteDao().getAllBookmarkNotes().filter { it.aid == 1587 && it.cid == 6001 }
        }
        assertEquals(1, bookmarksAfterAdd.size)

        // Jump to next chapter via HUD -> 5s Undo Jump Pill ("↩ 还原至第 1 页") appears within the 5s window
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON).assertIsDisplayed()
        val nextBtnNode = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON).fetchSemanticsNode()
        assertFalse(
            "Expected HUD_NEXT_CHAPTER_BUTTON to be enabled, config=${nextBtnNode.config}",
            androidx.compose.ui.semantics.SemanticsProperties.Disabled in nextBtnNode.config,
        )
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON).performClick()
        composeTestRule.mainClock.advanceTimeBy(200L)
        val undoNodes = composeTestRule.onAllNodesWithTag(ReaderTestTags.UNDO_JUMP_PILL).fetchSemanticsNodes()
        assertEquals("Undo pill nodes count after click", 1, undoNodes.size)
        composeTestRule.onNodeWithTag(ReaderTestTags.UNDO_JUMP_PILL).assertIsDisplayed()

        // Tap Undo Jump Pill -> returns to chapter 6001
        composeTestRule.onNodeWithTag(ReaderTestTags.UNDO_JUMP_PILL).performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()
        val savedProgress = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertNotNull(savedProgress)
        assertEquals(6001, savedProgress!!.cid)

        // Open Typography Studio -> full panel visible
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.SLIDER_LINE_DISTANCE).assertIsDisplayed()

        // Begin dragging Font Size Slider (finger stays down!) -> collapses into 92%-Opaque Reflow Capsule
        composeTestRule.onNodeWithTag(ReaderTestTags.SLIDER_FONT_SIZE).performTouchInput {
            down(Offset(width * 0.2f, centerY))
            moveBy(Offset(width * 0.55f, 0f))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTIVE_SLIDER_OPAQUE_CAPSULE).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.SLIDER_LINE_DISTANCE).assertCountEquals(0)

        // Release finger -> full Typography Panel returns and updated font size is persisted
        composeTestRule.onNodeWithTag(ReaderTestTags.SLIDER_FONT_SIZE).performTouchInput {
            up()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()
        assertTrue(currentPrefs.readerFontSizeSp > Wenku8UserPreferences.DEFAULT_READER_FONT_SIZE_SP)
    }

    @Test
    fun unifiedReaderScreen_switchesAllSixPageTurnModesCleanly() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onReaderPageTurnModeChanged = { mode ->
                        currentPrefs = currentPrefs.copy(readerPageTurnMode = mode)
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Switch to CONTINUOUS_SCROLL via Mode bottom sheet
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_PAGE_MODE).performClick()
        composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAGE_MODE_ITEM_PREFIX}${ReaderPageTurnMode.CONTINUOUS_SCROLL.name}")
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).assertIsDisplayed()

        // Switch through SIMULATION_CURL, VERTICAL_BUNKOBON, EINK_INSTANT, and SPRING_SLIDE cleanly
        for (mode in listOf(
            ReaderPageTurnMode.SIMULATION_CURL,
            ReaderPageTurnMode.VERTICAL_BUNKOBON,
            ReaderPageTurnMode.EINK_INSTANT,
            ReaderPageTurnMode.SPRING_SLIDE,
        )) {
            currentPrefs = currentPrefs.copy(readerPageTurnMode = mode)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).assertIsDisplayed()
        }
    }

    @Test
    fun coverSlideShadow_movesRightToLeftFollowingUpperPageEdge() {
        // At rest (0f) and completed (-1f), no shadow should be cast.
        assertNull(computeCoverSlideShadowSpec(pageOffset = 0f, viewportWidthPx = 1000f, shadowWidthPx = 24f))
        assertNull(computeCoverSlideShadowSpec(pageOffset = -1f, viewportWidthPx = 1000f, shadowWidthPx = 24f))

        // Swiping left to advance page:
        // - 10% swipe -> incoming page has pageOffset = -0.90f -> upper page right edge is at x = 900f
        // - 50% swipe -> incoming page has pageOffset = -0.50f -> upper page right edge is at x = 500f
        // - 90% swipe -> incoming page has pageOffset = -0.10f -> upper page right edge is at x = 100f
        val spec10 = computeCoverSlideShadowSpec(pageOffset = -0.90f, viewportWidthPx = 1000f, shadowWidthPx = 24f)
        val spec50 = computeCoverSlideShadowSpec(pageOffset = -0.50f, viewportWidthPx = 1000f, shadowWidthPx = 24f)
        val spec90 = computeCoverSlideShadowSpec(pageOffset = -0.10f, viewportWidthPx = 1000f, shadowWidthPx = 24f)

        assertNotNull(spec10)
        assertNotNull(spec50)
        assertNotNull(spec90)

        assertEquals(900f, spec10!!.startX, 0.01f)
        assertEquals(500f, spec50!!.startX, 0.01f)
        assertEquals(100f, spec90!!.startX, 0.01f)
        assertTrue(spec10.startX > spec50.startX && spec50.startX > spec90.startX)
        assertEquals(24f, spec50.widthPx, 0.01f)
    }

    @Test
    fun liveSystemClock_updatesOnTimeChangedAndTimeTickInPagedAndContinuousModes() {
        seedTwoChapterNovel()
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 15)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val fakeMillis = java.util.concurrent.atomic.AtomicLong(cal.timeInMillis)
        var currentPrefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            CompositionLocalProvider(LocalReaderClockMillisProvider provides { fakeMillis.get() }) {
                Wenku8ExpressiveTheme(themeMode = currentPrefs.themeMode) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 501,
                            cid = 6001,
                            novelTitle = "无职转生",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序章",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = currentPrefs,
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onReaderPageTurnModeChanged = { mode ->
                            currentPrefs = currentPrefs.copy(readerPageTurnMode = mode)
                        },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.READER_CLOCK_LABEL)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("09:15")

        // Advance system clock to 14:42 and broadcast ACTION_TIME_CHANGED -> updates in paged mode without page flip!
        cal.set(java.util.Calendar.HOUR_OF_DAY, 14)
        cal.set(java.util.Calendar.MINUTE, 42)
        fakeMillis.set(cal.timeInMillis)
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        composeTestRule.waitForIdle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("14:42")

        // Switch to CONTINUOUS_SCROLL -> immersive edge-to-edge scrolling hides running header/footer/clock banners (#291).
        currentPrefs = currentPrefs.copy(readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL)
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)

        // Switch back to a paged mode (SPRING_SLIDE) and broadcast ACTION_TIME_TICK at 23:08 -> running clock resumes live!
        currentPrefs = currentPrefs.copy(readerPageTurnMode = ReaderPageTurnMode.SPRING_SLIDE)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("14:42")

        cal.set(java.util.Calendar.HOUR_OF_DAY, 23)
        cal.set(java.util.Calendar.MINUTE, 8)
        fakeMillis.set(cal.timeInMillis)
        ApplicationProvider.getApplicationContext<android.content.Context>()
            .sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        composeTestRule.waitForIdle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("23:08")
    }

    @Test
    fun rememberSystemClockText_unregistersTimeTickReceiverOnStop_andRefreshesOnStart() {
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 8)
            set(java.util.Calendar.MINUTE, 5)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val fakeMillis = java.util.concurrent.atomic.AtomicLong(cal.timeInMillis)
        val clockReads = java.util.concurrent.atomic.AtomicInteger(0)
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val shadowApp = org.robolectric.Shadows.shadowOf(app)
        fun activeTimeTickReceivers(): Int =
            shadowApp.registeredReceivers.count { it.intentFilter.hasAction(Intent.ACTION_TIME_TICK) }
        val baselineTimeTickReceivers = activeTimeTickReceivers()

        composeTestRule.setContent {
            CompositionLocalProvider(
                LocalLifecycleOwner provides lifecycleOwner,
                LocalReaderClockMillisProvider provides {
                    clockReads.incrementAndGet()
                    fakeMillis.get()
                },
            ) {
                val label = rememberSystemClockText()
                androidx.compose.material3.Text(
                    text = label,
                    modifier = Modifier.testTag(ReaderTestTags.READER_CLOCK_LABEL),
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("08:05")
        assertEquals(
            "ACTION_TIME_TICK receiver must be registered while STARTED/RESUMED",
            baselineTimeTickReceivers + 1,
            activeTimeTickReceivers(),
        )

        // Multi-window / split-screen: ON_PAUSE stays STARTED so live ticks still update.
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_PAUSE)
        }
        composeTestRule.waitForIdle()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 8)
        cal.set(java.util.Calendar.MINUTE, 6)
        fakeMillis.set(cal.timeInMillis)
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        composeTestRule.waitForIdle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("08:06")

        // Backgrounding (ON_STOP) must physically unregister the receiver so Android 14 / OEM
        // background broadcast queues never deliver ACTION_TIME_TICK while stopped (#253).
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()
        assertEquals(
            "ACTION_TIME_TICK receiver must be unregistered on ON_STOP",
            baselineTimeTickReceivers,
            activeTimeTickReceivers(),
        )

        val readsWhileStopped = clockReads.get()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 11)
        cal.set(java.util.Calendar.MINUTE, 30)
        fakeMillis.set(cal.timeInMillis)
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        app.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
        composeTestRule.waitForIdle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        assertEquals(
            "Stopped reader must not wake up or read the clock on background broadcasts",
            readsWhileStopped,
            clockReads.get(),
        )
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("08:06")

        // Returning to foreground (ON_START) must immediately refresh stale time and re-register.
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_START)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("11:30")
        assertEquals(
            "ACTION_TIME_TICK receiver must re-register on ON_START",
            baselineTimeTickReceivers + 1,
            activeTimeTickReceivers(),
        )

        // Subsequent foreground ACTION_TIME_TICK broadcasts work again.
        cal.set(java.util.Calendar.HOUR_OF_DAY, 11)
        cal.set(java.util.Calendar.MINUTE, 31)
        fakeMillis.set(cal.timeInMillis)
        app.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        composeTestRule.waitForIdle()
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertTextEquals("11:31")
    }

    @Test
    fun formatReaderClockMillis_formatsZeroPadded24HourTimeAndRespectsDefaultTimeZone() {
        val originalZone = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
            assertEquals("00:00", formatReaderClockMillis(0L))
            assertEquals("09:05", formatReaderClockMillis((9 * 60 + 5) * 60_000L))
            assertEquals("23:59", formatReaderClockMillis((23 * 60 + 59) * 60_000L))

            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("GMT+08:00"))
            assertEquals("08:00", formatReaderClockMillis(0L))
        } finally {
            java.util.TimeZone.setDefault(originalZone)
        }
    }

    @Test
    fun continuousScrollMode_scrubberSliderJumpsToTargetParagraph_andUndoRestores() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(
            Wenku8UserPreferences(readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL),
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = currentPrefs.themeMode) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        val initialProgress = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertNotNull(initialProgress)
        assertEquals(0, initialProgress!!.paragraphIndex)

        // Tap continuous scroll viewport to open HUD
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_SCRUBBER_SLIDER).assertIsDisplayed()

        // Pause auto-advance so the 5s Undo Jump Pill stays visible, then scrub to ~85% of the chapter!
        composeTestRule.mainClock.autoAdvance = false
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_SCRUBBER_SLIDER).performTouchInput {
            down(Offset(width * 0.08f, centerY))
            moveTo(Offset(width * 0.85f, centerY))
            up()
        }
        composeTestRule.mainClock.advanceTimeBy(300L)

        val scrubbedProgress = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertNotNull(scrubbedProgress)
        assertTrue(
            "Expected continuous scroll scrubber to jump past paragraph 18, got ${scrubbedProgress!!.paragraphIndex}",
            scrubbedProgress.paragraphIndex >= 18,
        )
        composeTestRule.onNodeWithTag(ReaderTestTags.UNDO_JUMP_PILL).assertIsDisplayed()

        // Tap Undo Jump Pill -> restores scroll position back to paragraph 0!
        composeTestRule.onNodeWithTag(ReaderTestTags.UNDO_JUMP_PILL).performClick()
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.waitForIdle()

        val restoredProgress = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertNotNull(restoredProgress)
        assertEquals(0, restoredProgress!!.paragraphIndex)
    }

    @Test
    fun readerDayNightToggle_usesLocalDarkChromeWithoutMutatingGlobalThemeAndHidesSystemNavBar() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(
            Wenku8UserPreferences(
                themeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                lastDayThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                readerPaperPreset = ReaderPaperPreset.EYE_CARE_GREEN,
                lastDayPaperPreset = ReaderPaperPreset.EYE_CARE_GREEN,
            ),
        )
        var isInReader by mutableStateOf(true)
        var observedOuterSurfaceColor by mutableStateOf(Color.White)
        var hostActivityRef: Activity? = null

        composeTestRule.setContent {
            val ctx = LocalContext.current
            val view = LocalView.current
            hostActivityRef = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>()
                .firstOrNull()
            Wenku8ExpressiveTheme(themeMode = currentPrefs.themeMode) {
                observedOuterSurfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh
                if (isInReader) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 501,
                            cid = 6001,
                            novelTitle = "无职转生",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序章",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = currentPrefs,
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onReaderAppearanceChanged = { appearance ->
                            currentPrefs = currentPrefs.copy(
                                readerPaperPreset = appearance.paperPreset,
                                readerCustomBackgroundPath = appearance.customBackgroundPath,
                                readerCustomBackgroundEnabled = appearance.customBackgroundEnabled,
                                readerCustomBackgroundIsDark = appearance.customBackgroundIsDark,
                                readerCustomBackgroundScrimLevel = appearance.customBackgroundScrimLevel,
                                readerDayTextColorArgb = appearance.dayTextColorArgb,
                                readerNightTextColorArgb = appearance.nightTextColorArgb,
                                lastDayPaperPreset = if (!appearance.isUsingCustomBackground && !appearance.paperPreset.isDark) {
                                    appearance.paperPreset
                                } else {
                                    currentPrefs.lastDayPaperPreset
                                },
                                lastNightPaperPreset = if (!appearance.isUsingCustomBackground && appearance.paperPreset.isDark) {
                                    appearance.paperPreset
                                } else {
                                    currentPrefs.lastNightPaperPreset
                                },
                            )
                        },
                        onToggleReaderDayNight = {
                            currentPrefs = org.mewx.wenku8.data.local.preferences
                                .computeToggledReaderDayNightPreferences(currentPrefs)
                        },
                        onThemeModeSelected = { nextTheme ->
                            currentPrefs = currentPrefs.copy(themeMode = nextTheme)
                        },
                        onNavigateBack = { isInReader = false },
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                } else {
                    val _unused = view
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // Verify Android Q+ navigation bar contrast enforcement is disabled and navigationBars() hidden in reader
        val window = hostActivityRef?.window
        assertNotNull(window)
        assertFalse(window!!.isNavigationBarContrastEnforced)
        val rootInsetsInReader = ViewCompat.getRootWindowInsets(window.decorView)
        if (rootInsetsInReader != null) {
            assertFalse(rootInsetsInReader.isVisible(WindowInsetsCompat.Type.navigationBars()))
        }

        // Open HUD and tap Night Mode -> reader paper switches to CARBON_NIGHT while global themeMode STAYS CLASSIC_BLUE!
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_DAY_NIGHT).performClick()
        composeTestRule.waitForIdle()

        assertEquals(ReaderPaperPreset.CARBON_NIGHT, currentPrefs.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, currentPrefs.themeMode)
        // Reader-local HUD top bar must render dark locally to prevent midnight flashbang!
        val hudBitmap = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR)
            .captureToImage()
            .asAndroidBitmap()
        val hudCenterPx = hudBitmap.getPixel(hudBitmap.width / 2, hudBitmap.height / 2)
        val hudLuma = (0.299f * AndroidColor.red(hudCenterPx) +
            0.587f * AndroidColor.green(hudCenterPx) +
            0.114f * AndroidColor.blue(hudCenterPx)) / 255f
        assertTrue("Expected locally dark reader HUD in night paper mode, luma=$hudLuma", hudLuma < 0.30f)

        // Switch paper preset chip to PURE_AMOLED inside Typography Studio -> global theme STILL CLASSIC_BLUE!
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAPER_PRESET_CHIP_PREFIX}${ReaderPaperPreset.PURE_AMOLED.name}")
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReaderPaperPreset.PURE_AMOLED, currentPrefs.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, currentPrefs.themeMode)

        // Close Typography Studio (tap upper viewport above panel; HUD remains open!) and tap Day/Night -> restores EYE_CARE_GREEN!
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(Offset(centerX, height * 0.22f))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_DAY_NIGHT).performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReaderPaperPreset.EYE_CARE_GREEN, currentPrefs.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, currentPrefs.themeMode)

        // Outer app surface stayed light Classic Blue throughout (never mutated by reader)
        val outerLuminance = 0.299f * observedOuterSurfaceColor.red +
            0.587f * observedOuterSurfaceColor.green +
            0.114f * observedOuterSurfaceColor.blue
        assertTrue("Expected untouched outer Classic Blue surface, luminance=$outerLuminance", outerLuminance > 0.7f)

        // Exit reader -> system bars are restored on dispose
        isInReader = false
        composeTestRule.waitForIdle()
    }

    private fun seedTwoChapterNovel() = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 1587,
                title = "无职转生",
                author = "理不尽な孫の手",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = 1587,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 501,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 6001, chapterTitle = "第一章 序章"),
                        ParsedChapterToc(cid = 6002, chapterTitle = "第二章 异世界"),
                    ),
                ),
            ),
        )
        val longBodyOne = buildString {
            appendLine("第一卷 第一章 序章")
            repeat(28) { idx ->
                appendLine("　　这是第${idx + 1}段测试正文，用于验证多页轻小说排版、字号实时重排胶囊与书签锚点定位。")
            }
        }
        val longBodyTwo = buildString {
            appendLine("第一卷 第二章 异世界")
            repeat(20) { idx ->
                appendLine("　　第二章第${idx + 1}段测试正文，用于验证跨章预取与五秒撤销跳章胶囊。")
            }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 6001,
                aid = 1587,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = longBodyOne,
                byteLength = longBodyOne.toByteArray().size,
                sha256Checksum = "sha_6001",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 6002,
                aid = 1587,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = longBodyTwo,
                byteLength = longBodyTwo.toByteArray().size,
                sha256Checksum = "sha_6002",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )
    }

    @Test
    fun crossChapterFlip_whileNextChapterPrefetchCompletes_neverFlashesPreviousChapterLastPage(): Unit = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 2200,
                title = "跨卷翻页测试",
                author = "测试作者",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = 2200,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 701,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 7001, chapterTitle = "终章"),
                    ),
                ),
                ParsedVolumeToc(
                    vid = 702,
                    volumeTitle = "第二卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 8001, chapterTitle = "第一章 新篇"),
                    ),
                ),
            ),
        )
        // Short 2-page chapter for Volume 1 end so flipping to page 2 triggers 70% prefetch of Volume 2 (`8001`).
        val vol1EndBody = buildString {
            appendLine("第一卷 终章")
            repeat(12) { idx ->
                appendLine("　　第一卷终章第${idx + 1}段测试正文，用于验证跨卷翻页不会闪回上一章最后一页。")
            }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 7001,
                aid = 2200,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = vol1EndBody,
                byteLength = vol1EndBody.toByteArray().size,
                sha256Checksum = "sha_7001",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )

        val nextVolumeGate = CompletableDeferred<String>()
        fakeGateway.gatedChapterResponses[8001] = nextVolumeGate

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2200,
                        vid = 701,
                        cid = 7001,
                        novelTitle = "跨卷翻页测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "终章",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // Advance through Volume 1's pages until `LOADING_SLOT` is the immediate next page.
        var guardSteps = 0
        while (guardSteps < 8 &&
            composeTestRule.onAllNodesWithTag(ReaderTestTags.LOADING_SLOT).fetchSemanticsNodes().isEmpty()
        ) {
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                click(Offset(width * 0.85f, centerY))
            }
            composeTestRule.waitForIdle()
            guardSteps++
        }

        // Now we are on the LAST page of `7001`, and 70% prefetch for `8001` is waiting on `nextVolumeGate`.
        assertEquals(1, fakeGateway.fetchCountByCid[8001] ?: 0)

        composeTestRule.mainClock.autoAdvance = false
        try {
            // Tap right zone to flip across volume boundary onto `8001` (`Loading` slot).
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                click(Offset(width * 0.85f, centerY))
            }
            composeTestRule.mainClock.advanceTimeBy(80)

            // Complete `8001` background prefetch MID-FLIP (`totalVirtualPages` expands while activeVirtualPageIndex is still on `7001`!).
            val vol2StartBody = buildString {
                appendLine("第二卷 第一章 新篇")
                repeat(24) { idx ->
                    appendLine("　　第二卷第一章第${idx + 1}段测试正文，跨卷加载完成后应稳定停留在新卷首页。")
                }
            }
            nextVolumeGate.complete(vol2StartBody)

            // Advance frame-by-frame to completion.
            repeat(30) {
                composeTestRule.mainClock.advanceTimeBy(32)
            }
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()

        // Coalesced AST fetch: `8001` was fetched over the network ONLY ONCE, and reader landed on `8001` Page 1!
        assertEquals(1, fakeGateway.fetchCountByCid[8001] ?: 0)
        val savedProgress = database.readingProgressDao().getProgressForNovel(2200)
        assertNotNull(savedProgress)
        assertEquals(8001, savedProgress?.cid)
        assertEquals(0, savedProgress?.paragraphIndex)
        composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").assertIsDisplayed()
    }

    @Test
    fun openingFirstPage_fastFlipToPageTwoWhilePrevChapterLoads_staysOnPageTwo(): Unit = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 2300,
                title = "快速翻页防回跳测试",
                author = "测试作者",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = 2300,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 901,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 9001, chapterTitle = "第一章 前篇"),
                        ParsedChapterToc(cid = 9002, chapterTitle = "第二章 本篇"),
                    ),
                ),
            ),
        )
        // Cache ONLY Chapter 2 (`9002`) locally; keep Chapter 1 (`9001`, `prevSlot`) gated on network!
        val ch2Body = buildString {
            appendLine("第一卷 第二章 本篇")
            repeat(60) { idx ->
                appendLine("　　第二章本篇第${idx + 1}段测试正文，用于验证刚打开第一页立即向后翻页不会被前章加载拉回第一页。")
            }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 9002,
                aid = 2300,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = ch2Body,
                byteLength = ch2Body.toByteArray().size,
                sha256Checksum = "sha_9002",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )

        val prevChapterGate = CompletableDeferred<String>()
        fakeGateway.gatedChapterResponses[9001] = prevChapterGate

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2300,
                        vid = 901,
                        cid = 9002,
                        novelTitle = "快速翻页防回跳测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第二章 本篇",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.mainClock.autoAdvance = false
        try {
            // Immediately tap NEXT on Page 1 -> Page 2 while `prevSlot` (`9001`) is still downloading!
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                click(Offset(width * 0.85f, centerY))
            }
            composeTestRule.mainClock.advanceTimeBy(64)

            // Now `prevSlot` (`9001`) finishes downloading a large multi-page chapter mid-animation!
            val ch1LongBody = buildString {
                appendLine("第一卷 第一章 前篇")
                repeat(40) { idx ->
                    appendLine("　　第一章前篇第${idx + 1}段测试正文，占满十余页从而触发大幅虚拟页码偏移。")
                }
            }
            prevChapterGate.complete(ch1LongBody)

            repeat(30) {
                composeTestRule.mainClock.advanceTimeBy(32)
            }
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()

        // Reader MUST stay on Chapter 2 Page 2 (`CURRENT_1`), NOT snap back to Page 1 (`CURRENT_0`)!
        composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_1").assertIsDisplayed()
        val progressAfterPage2 = database.readingProgressDao().getProgressForNovel(2300)
        assertEquals(9002, progressAfterPage2?.cid)
        assertTrue(
            "Expected Page 2 paragraphIndex > 0, got ${progressAfterPage2?.paragraphIndex}",
            (progressAfterPage2?.paragraphIndex ?: 0) > 0,
        )

        // Rapid double-tap (`Page 2 -> Page 3 -> Page 4`) advances cumulatively without losing the second tap!
        composeTestRule.mainClock.autoAdvance = false
        try {
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                click(Offset(width * 0.85f, centerY))
            }
            composeTestRule.mainClock.advanceTimeBy(48)
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                click(Offset(width * 0.85f, centerY))
            }
            repeat(30) {
                composeTestRule.mainClock.advanceTimeBy(32)
            }
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_3").assertIsDisplayed()
    }

    @Test
    fun unifiedReaderScreen_emptyServerChapterShowsClearMessageAndOpensWebReaderUrl() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(aid = 4358, title = "魔法使之夜 小说", author = "奈须蘑菇"),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 4358,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 6_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 183107,
                        volumeTitle = "第三卷 下",
                        chapters = listOf(
                            ParsedChapterToc(cid = 183108, chapterTitle = "8.5 鸭内基事件"),
                            ParsedChapterToc(cid = 183223, chapterTitle = "9 橙色的魔法使"),
                        ),
                    ),
                ),
            )
        }
        fakeGateway.customChapterResults[183108] = WenkuApiResult.EmptyResponse
        fakeGateway.customChapterResults[183223] = WenkuApiResult.Success(
            "第三卷 下 9 橙色的魔法使\n\n　　三咲市的暮色沉入丘陵之中。",
        )

        val openedUrls = mutableListOf<String>()
        var currentPrefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 4358,
                        vid = 183107,
                        cid = 183108,
                        novelTitle = "魔法使之夜 小说",
                        volumeTitle = "第三卷 下",
                        chapterTitle = "8.5 鸭内基事件",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    onOpenExternalUrl = { openedUrls.add(it) },
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.ERROR_SLOT)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.onNodeWithTag(ReaderTestTags.ERROR_SLOT).assertIsDisplayed()
        composeTestRule.onNodeWithText("8.5 鸭内基事件").assertIsDisplayed()
        composeTestRule.onNodeWithText(ChapterWindowBuffer.EMPTY_CHAPTER_CONTENT_MESSAGE).assertIsDisplayed()
        composeTestRule.onNodeWithText("重试加载").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.ERROR_OPEN_WEB_BUTTON).assertIsDisplayed()
        composeTestRule.onAllNodesWithText("网络检测").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("章节数据校验异常").assertCountEquals(0)

        composeTestRule.onNodeWithTag(ReaderTestTags.ERROR_OPEN_WEB_BUTTON).performClick()
        assertEquals(listOf("https://www.wenku8.net/novel/4/4358/183108.htm"), openedUrls)

        // Switching to continuous scroll mode must also forward onOpenChapterInBrowser cleanly.
        currentPrefs = currentPrefs.copy(readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ERROR_OPEN_WEB_BUTTON).performClick()
        assertEquals(
            listOf(
                "https://www.wenku8.net/novel/4/4358/183108.htm",
                "https://www.wenku8.net/novel/4/4358/183108.htm",
            ),
            openedUrls,
        )

        currentPrefs = currentPrefs.copy(readerPageTurnMode = ReaderPageTurnMode.EINK_INSTANT)
        val errorButton = composeTestRule.onNodeWithTag(ReaderTestTags.ERROR_OPEN_WEB_BUTTON)
        errorButton.performTouchInput { click(center) }
        assertEquals(3, openedUrls.size)
        errorButton.performTouchInput {
            down(center)
            moveBy(Offset(-width.toFloat(), 0f), delayMillis = 180)
        }
        errorButton.assertIsDisplayed()
        errorButton.performTouchInput { up() }
        waitForFirstPage()
        assertEquals(3, openedUrls.size)
        assertEquals(183223, runBlocking { database.readingProgressDao().getProgressForNovel(4358) }?.cid)
    }

    @Test
    fun unifiedReaderScreen_parseErrorShowsDataValidationMessageAndNetworkDiagnostics() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(aid = 4358, title = "魔法使之夜 小说", author = "奈须蘑菇"),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 4358,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 6_100L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 183107,
                        volumeTitle = "第三卷 下",
                        chapters = listOf(
                            ParsedChapterToc(cid = 183108, chapterTitle = "8.5 鸭内基事件"),
                        ),
                    ),
                ),
            )
        }
        fakeGateway.customChapterResults[183108] = WenkuApiResult.ParseError("<html>Welcome</html>")

        var diagnosticsClicks = 0
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 4358,
                        vid = 183107,
                        cid = 183108,
                        novelTitle = "魔法使之夜 小说",
                        volumeTitle = "第三卷 下",
                        chapterTitle = "8.5 鸭内基事件",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    onOpenNetworkDiagnostics = { diagnosticsClicks += 1 },
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.ERROR_SLOT)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.onNodeWithText("章节数据校验异常").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.ERROR_OPEN_WEB_BUTTON).assertCountEquals(0)
        composeTestRule.onNodeWithText("网络检测").assertIsDisplayed().performClick()
        assertEquals(1, diagnosticsClicks)
    }

    @Test
    fun resolveReaderVisualPalette_enablesSimulatedParchmentTextureOnlyForParchmentDayWithoutCustomBgOrEink() {
        val parchmentDefault = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            isEinkMode = false,
            customBackgroundPath = "",
            customFontPath = "",
        )
        assertTrue(parchmentDefault.useSimulatedParchmentTexture)
        assertNull(parchmentDefault.customDayBackgroundFile)

        val parchmentEink = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            isEinkMode = true,
            customBackgroundPath = "",
            customFontPath = "",
        )
        assertFalse(parchmentEink.useSimulatedParchmentTexture)
        assertTrue(parchmentEink.isEinkMonochrome)

        val tempCustomBg = File.createTempFile("custom_day_bg_", ".jpg").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
            deleteOnExit()
        }
        try {
            val parchmentWithCustomBg = resolveReaderVisualPalette(
                paperPreset = ReaderPaperPreset.PARCHMENT,
                isEinkMode = false,
                customBackgroundPath = tempCustomBg.absolutePath,
                customFontPath = "",
            )
            assertFalse(parchmentWithCustomBg.useSimulatedParchmentTexture)
            assertNotNull(parchmentWithCustomBg.customDayBackgroundFile)
        } finally {
            tempCustomBg.delete()
        }

        listOf(
            ReaderPaperPreset.PURE_WHITE,
            ReaderPaperPreset.EYE_CARE_GREEN,
            ReaderPaperPreset.CARBON_NIGHT,
            ReaderPaperPreset.PURE_AMOLED,
        ).forEach { preset ->
            val resolved = resolveReaderVisualPalette(
                paperPreset = preset,
                isEinkMode = false,
                customBackgroundPath = "",
                customFontPath = "",
            )
            assertFalse("Expected no parchment texture for $preset", resolved.useSimulatedParchmentTexture)
        }
    }

    @Test
    fun readerParchmentAssetCache_loadsAppV1PaperTileAndEdgeVignetteAssets() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val assets = ReaderParchmentAssetCache.load(context = context, density = 2.75f)
        assertNotNull("Expected app-v1 parchment paper tile to decode cleanly", assets)
        assertNotNull("Expected app-v1 parchment edge vignette to decode cleanly", assets?.edgeVignetteBitmap)
    }

    @Test
    fun readerViewportHost_extendsPageTurnLayerThroughDisplayCutoutWhileKeepingTextInset() {
        val chapter = OrderedChapterWithVolume(
            aid = 1587,
            vid = 501,
            volumeOrder = 0,
            volumeTitle = "第一卷",
            cid = 6001,
            chapterOrder = 0,
            chapterTitle = "第一章 序章",
            isIllustrationChapter = false,
        )
        val rawBody = buildString {
            appendLine("第一卷 第一章 序章")
            repeat(18) { idx ->
                appendLine("　　这是第${idx + 1}段正文，用于验证顶部状态栏挖孔区域保留完整翻页阴影且正文严格避让。")
            }
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = rawBody,
            aid = chapter.aid,
            vid = chapter.vid,
            cid = chapter.cid,
            volumeTitle = chapter.volumeTitle,
            chapterTitle = chapter.chapterTitle,
        )
        val config = ReaderLayoutConfig(
            viewportWidthPx = 412,
            viewportHeightPx = 844,
            fontSizePx = 18f,
            lineDistancePx = 10f,
            paragraphDistancePx = 12f,
            pageEdgeDistancePx = 16f,
        )
        val layout = StaticLayoutPaginator(DeterministicCellLineBreaker).paginate(ast, config)
        val snapshot = ReaderWindowSnapshot(
            aid = chapter.aid,
            orderedToc = listOf(chapter),
            currentTocIndex = 0,
            currentSlot = ChapterWindowSlot.Loaded(chapter = chapter, layout = layout),
            layoutConfig = config,
            activeVirtualPageIndex = 0,
        )
        val palette = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            isEinkMode = false,
            customBackgroundPath = "",
            customFontPath = "",
        )
        val simulatedTopCutout = 48.dp
        var mode by mutableStateOf(ReaderPageTurnMode.COVER_SLIDE)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val pagerState = rememberPagerState(initialPage = 0) { snapshot.totalVirtualPages.coerceAtLeast(1) }
                ReaderViewportHost(
                    pageTurnMode = mode,
                    snapshot = snapshot,
                    pagerState = pagerState,
                    palette = palette,
                    fontSizeSp = 18,
                    lineDistanceDp = 10,
                    paragraphDistanceDp = 12,
                    pageEdgeDistanceDp = 16,
                    contentSafeInsets = WindowInsets(top = simulatedTopCutout),
                    onTapZoneAction = {},
                    onIllustrationClicked = { _, _ -> },
                    onContinuousScrollAnchorChanged = { _, _ -> },
                    onRequestNextChapterInContinuousMode = {},
                    onRequestPrevChapterInContinuousMode = {},
                    onRetryFailedSlot = {},
                    onOpenNetworkDiagnostics = {},
                )
            }
        }

        composeTestRule.waitForIdle()

        // Paged mode: viewport & HorizontalPager (which hosts page-turn shadow/curl) start at y=0,
        // while the page text/header/footer canvas is inset cleanly by the 48.dp top cutout.
        val viewportBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
            .getUnclippedBoundsInRoot()
        val pagerBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
            .getUnclippedBoundsInRoot()
        val pageCanvasBounds = composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
            .getUnclippedBoundsInRoot()

        assertEquals(0f, viewportBounds.top.value, 0.5f)
        assertEquals(0f, pagerBounds.top.value, 0.5f)
        assertEquals(viewportBounds.bottom.value, pagerBounds.bottom.value, 0.5f)
        assertEquals(simulatedTopCutout.value, pageCanvasBounds.top.value, 1f)

        // Continuous scroll mode (#291): LazyColumn spans full edge-to-edge height (y=0, including the
        // 48.dp cutout) so prose can scroll smoothly across the entire screen, while the initial chapter
        // title rests framed strictly below the 48.dp cutout + 16.dp pageEdge via contentPadding.
        mode = ReaderPageTurnMode.CONTINUOUS_SCROLL
        composeTestRule.waitForIdle()

        val scrollViewportBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
            .getUnclippedBoundsInRoot()
        val scrollListBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
            .getUnclippedBoundsInRoot()
        val scrollTitleBounds = composeTestRule
            .onNodeWithText("第一卷 第一章 序章", substring = true)
            .getUnclippedBoundsInRoot()
        assertEquals(0f, scrollViewportBounds.top.value, 0.5f)
        assertEquals(0f, scrollListBounds.top.value, 1f)
        assertTrue(
            "Initial continuous-scroll title must rest cleanly below 48dp cutout + 16dp edge (>= 64dp); got ${scrollTitleBounds.top.value}dp",
            scrollTitleBounds.top.value >= simulatedTopCutout.value + 16f,
        )
    }

    @Test
    fun lowerPageRevealClip_partitionsOverlappingTransitionsWithoutOverlap() {
        // Settled, off-stage, upper-page, and degenerate widths require no lower-page reveal clip.
        assertNull(computeLowerPageRevealClip(pageOffset = 0f, viewportWidthPx = 1000f))
        assertNull(computeLowerPageRevealClip(pageOffset = -1f, viewportWidthPx = 1000f))
        assertNull(computeLowerPageRevealClip(pageOffset = -0.999f, viewportWidthPx = 1000f))
        assertNull(computeLowerPageRevealClip(pageOffset = 0.25f, viewportWidthPx = 1000f))
        assertNull(computeLowerPageRevealClip(pageOffset = -0.5f, viewportWidthPx = 0f))

        // Issue #205 exact geometry (~3.2% left shift -> incoming pageOffset = -0.968f):
        // lower page is clipped strictly to [968, 1000], matching the cast shadow's startX.
        val clipNearStart = computeLowerPageRevealClip(pageOffset = -0.968f, viewportWidthPx = 1000f)
        val shadowNearStart = computeCoverSlideShadowSpec(
            pageOffset = -0.968f,
            viewportWidthPx = 1000f,
            shadowWidthPx = 24f,
        )
        assertNotNull(clipNearStart)
        assertNotNull(shadowNearStart)
        assertEquals(968f, clipNearStart!!.leftX, 0.01f)
        assertEquals(1000f, clipNearStart.rightX, 0.01f)
        assertEquals(shadowNearStart!!.startX, clipNearStart.leftX, 0.01f)

        // Mid-turn (50%) and near-finish (90%): upper page covers [0, (1 - p) * W] and lower page
        // is clipped to [(1 - p) * W, W], forming a strictly disjoint horizontal partition.
        val clipMid = computeLowerPageRevealClip(pageOffset = -0.50f, viewportWidthPx = 1000f)
        val clipLate = computeLowerPageRevealClip(pageOffset = -0.10f, viewportWidthPx = 1000f)
        assertEquals(500f, clipMid!!.leftX, 0.01f)
        assertEquals(1000f, clipMid.rightX, 0.01f)
        assertEquals(100f, clipLate!!.leftX, 0.01f)
        assertEquals(1000f, clipLate.rightX, 0.01f)
    }

    @Test
    fun customDayWallpaper_midTurnInCoverSlideAndSimulationCurl_neverBleedsLowerPageIntoUpperRegion() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val customBgFile = File.createTempFile("wenku8_issue205_custom_bg_", ".png", context.cacheDir)
        try {
            // Write a valid solid warm-cream custom day wallpaper image.
            val bgBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
                eraseColor(AndroidColor.rgb(245, 232, 210))
            }
            customBgFile.outputStream().use { out ->
                bgBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bgBitmap.recycle()

            val chapter = OrderedChapterWithVolume(
                aid = 2050,
                vid = 601,
                volumeOrder = 0,
                volumeTitle = "第二卷",
                cid = 6050,
                chapterOrder = 0,
                chapterTitle = "第六章 绯红的誓言",
                isIllustrationChapter = false,
            )
            val config = ReaderLayoutConfig(
                viewportWidthPx = 412,
                viewportHeightPx = 892,
                fontSizePx = 28f,
                lineDistancePx = 10f,
                paragraphDistancePx = 12f,
                pageEdgeDistancePx = 16f,
            )
            val ast = WenkuChapterParser.parse(
                rawChapterText = "第二卷 第六章 绯红的誓言\n　　测试正文。",
                aid = chapter.aid,
                vid = chapter.vid,
                cid = chapter.cid,
                volumeTitle = chapter.volumeTitle,
                chapterTitle = chapter.chapterTitle,
            )
            // Page 0 (upper sliding page): intentionally empty so ANY dark ink in [0, 0.85 * W]
            // can only come from illegal bleed-through of Page 1 underneath!
            val emptyUpperPage = ReaderPage(
                cid = chapter.cid,
                pageIndexInChapter = 0,
                totalPagesInChapter = 2,
                startAnchor = ReadingAnchor(paragraphIndex = 0, charOffset = 0, progressPermille = 0),
                endAnchor = ReadingAnchor(paragraphIndex = 0, charOffset = 0, progressPermille = 0),
                characterCountOnPage = 0,
                isFullBleedArtbookPage = true,
                elements = emptyList(),
            )
            // Page 1 (pinned lower page): dense dark ink spanning the full viewport width.
            val denseLowerElements = (0 until 6).map { row ->
                val topY = 240f + row * 36f
                ReaderPageElement.TextLine(
                    blockIndex = 1,
                    rawStartChar = row * 20,
                    rawEndChar = (row + 1) * 20,
                    text = "████████████████████████████████",
                    xPx = 0f,
                    topYPx = topY,
                    baselineYPx = topY + 26f,
                    heightPx = 32f,
                    fontSizePx = 28f,
                )
            }
            val denseLowerPage = ReaderPage(
                cid = chapter.cid,
                pageIndexInChapter = 1,
                totalPagesInChapter = 2,
                startAnchor = ReadingAnchor(paragraphIndex = 1, charOffset = 0, progressPermille = 1000),
                endAnchor = ReadingAnchor(paragraphIndex = 1, charOffset = 120, progressPermille = 1000),
                characterCountOnPage = 120,
                isFullBleedArtbookPage = true,
                elements = denseLowerElements,
            )
            val layout = PaginatedChapterLayout(
                ast = ast,
                config = config,
                pages = listOf(emptyUpperPage, denseLowerPage),
            )
            val snapshot = ReaderWindowSnapshot(
                aid = chapter.aid,
                orderedToc = listOf(chapter),
                currentTocIndex = 0,
                currentSlot = ChapterWindowSlot.Loaded(chapter = chapter, layout = layout),
                layoutConfig = config,
                activeVirtualPageIndex = 0,
            )
            val palette = resolveReaderVisualPalette(
                paperPreset = ReaderPaperPreset.PARCHMENT,
                isEinkMode = false,
                customBackgroundPath = customBgFile.absolutePath,
                customFontPath = "",
            )
            assertNotNull(palette.customDayBackgroundFile)

            var mode by mutableStateOf(ReaderPageTurnMode.COVER_SLIDE)
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    // Hold pager mid-turn at 15% forward swipe: upper Page 0 covers [0, 0.85 * W],
                    // lower Page 1 is pinned at [0, W] and must ONLY be visible in [0.85 * W, W].
                    val pagerState = rememberPagerState(
                        initialPage = 0,
                        initialPageOffsetFraction = 0.15f,
                    ) { snapshot.totalVirtualPages }
                    ReaderViewportHost(
                        pageTurnMode = mode,
                        snapshot = snapshot,
                        pagerState = pagerState,
                        palette = palette,
                        fontSizeSp = 28,
                        lineDistanceDp = 10,
                        paragraphDistanceDp = 12,
                        pageEdgeDistanceDp = 16,
                        contentSafeInsets = WindowInsets(0, 0, 0, 0),
                        onTapZoneAction = {},
                        onIllustrationClicked = { _, _ -> },
                        onContinuousScrollAnchorChanged = { _, _ -> },
                        onRequestNextChapterInContinuousMode = {},
                        onRequestPrevChapterInContinuousMode = {},
                        onRetryFailedSlot = {},
                        onOpenNetworkDiagnostics = {},
                    )
                }
            }

            fun countDarkInkPixels(bitmap: Bitmap, xStart: Int, xEnd: Int, yStart: Int, yEnd: Int): Int {
                var count = 0
                for (y in yStart until yEnd) {
                    for (x in xStart until xEnd) {
                        val px = bitmap.getPixel(x, y)
                        val luma = (AndroidColor.red(px) + AndroidColor.green(px) + AndroidColor.blue(px)) / 3
                        if (luma < 120) count++
                    }
                }
                return count
            }

            for (testMode in listOf(ReaderPageTurnMode.COVER_SLIDE, ReaderPageTurnMode.SIMULATION_CURL)) {
                mode = testMode
                composeTestRule.waitForIdle()
                val rendered = composeTestRule
                    .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
                    .captureToImage()
                    .asAndroidBitmap()
                val w = rendered.width
                val h = rendered.height
                val yStart = (240f.toInt()).coerceIn(0, h - 1)
                val yEnd = (450f.toInt()).coerceIn(yStart + 1, h)
                // Upper-page covered region (well left of 0.85 * W and SIMULATION_CURL crease):
                // MUST have zero dark ink bleeding through from Page 1 underneath!
                val upperRegionInk = countDarkInkPixels(
                    bitmap = rendered,
                    xStart = (w * 0.10f).toInt(),
                    xEnd = (w * 0.65f).toInt(),
                    yStart = yStart,
                    yEnd = yEnd,
                )
                assertEquals(
                    "Lower page ink bled through transparent custom-wallpaper upper page in $testMode!",
                    0,
                    upperRegionInk,
                )

                // Revealed right-hand strip [0.88 * W, 0.98 * W]: lower Page 1 MUST render cleanly!
                val revealedStripInk = countDarkInkPixels(
                    bitmap = rendered,
                    xStart = (w * 0.88f).toInt(),
                    xEnd = (w * 0.98f).toInt(),
                    yStart = yStart,
                    yEnd = yEnd,
                )
                assertTrue(
                    "Expected revealed lower page ink in right strip for $testMode, got $revealedStripInk",
                    revealedStripInk > 0,
                )
            }
        } finally {
            customBgFile.delete()
        }
    }

    @Test
    fun manualSwipe_whilePrevChapterLoads_settlesCleanlyWithoutStrandedFractionalOffset(): Unit = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 2305,
                title = "手势滑页防卡顿偏移测试",
                author = "测试作者",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = 2305,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 905,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 9051, chapterTitle = "第一章 前篇"),
                        ParsedChapterToc(cid = 9052, chapterTitle = "第二章 本篇"),
                    ),
                ),
            ),
        )
        val ch2Body = buildString {
            appendLine("第一卷 第二章 本篇")
            repeat(60) { idx ->
                appendLine("　　第二章本篇第${idx + 1}段测试正文，用于验证手势拖动期间前章加载完成不会导致页面永久停留在小数偏移。")
            }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 9052,
                aid = 2305,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = ch2Body,
                byteLength = ch2Body.toByteArray().size,
                sha256Checksum = "sha_9052",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )

        val prevChapterGate = CompletableDeferred<String>()
        fakeGateway.gatedChapterResponses[9051] = prevChapterGate

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2305,
                        vid = 905,
                        cid = 9052,
                        novelTitle = "手势滑页防卡顿偏移测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第二章 本篇",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.mainClock.autoAdvance = false
        try {
            // Start a small manual horizontal drag (~12% viewport width) while `prevSlot` is still loading.
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                down(Offset(width * 0.70f, centerY))
                moveBy(Offset(-width * 0.12f, 0f), delayMillis = 32)
            }
            composeTestRule.mainClock.advanceTimeBy(32)

            // `prevSlot` finishes loading mid-drag, triggering `isPrevSlotTranslationOnly` + `requestScrollToPage`!
            val ch1LongBody = buildString {
                appendLine("第一卷 第一章 前篇")
                repeat(40) { idx ->
                    appendLine("　　第一章前篇第${idx + 1}段测试正文，占满十余页从而触发大幅虚拟页码偏移。")
                }
            }
            prevChapterGate.complete(ch1LongBody)
            composeTestRule.mainClock.advanceTimeBy(32)

            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                up()
            }
            repeat(40) {
                composeTestRule.mainClock.advanceTimeBy(32)
            }
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()

        // The settled page canvas MUST align flush with x = 0.dp (zero stranded fractional offset)!
        val settledBounds = composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
            .getUnclippedBoundsInRoot()
        assertEquals(
            "Expected CURRENT_0 to settle flush at left=0.dp without a stranded fractional offset",
            0f,
            settledBounds.left.value,
            0.5f,
        )
    }

    @Test
    fun dualColumnTapZones_useTwoHandedBookMarginsInLtrAndRtl() {
        val width = 1000f
        val height = 640f
        // LTR book spread: left 30% = PREV, middle 40% = HUD (all vertical rows), right 30% = NEXT.
        for (y in listOf(60f, 320f, 580f)) {
            assertEquals(
                ReaderTapZoneAction.PREV_PAGE,
                resolveNineZoneTapAction(150f, y, width, height, isRtlBook = false, isDualColumnSpread = true),
            )
            assertEquals(
                ReaderTapZoneAction.TOGGLE_HUD,
                resolveNineZoneTapAction(500f, y, width, height, isRtlBook = false, isDualColumnSpread = true),
            )
            assertEquals(
                ReaderTapZoneAction.NEXT_PAGE,
                resolveNineZoneTapAction(850f, y, width, height, isRtlBook = false, isDualColumnSpread = true),
            )
        }
        // RTL Bunkobon spread mirrors horizontal edges: left 30% = NEXT, middle 40% = HUD, right 30% = PREV.
        assertEquals(
            ReaderTapZoneAction.NEXT_PAGE,
            resolveNineZoneTapAction(150f, 320f, width, height, isRtlBook = true, isDualColumnSpread = true),
        )
        assertEquals(
            ReaderTapZoneAction.TOGGLE_HUD,
            resolveNineZoneTapAction(500f, 320f, width, height, isRtlBook = true, isDualColumnSpread = true),
        )
        assertEquals(
            ReaderTapZoneAction.PREV_PAGE,
            resolveNineZoneTapAction(850f, 320f, width, height, isRtlBook = true, isDualColumnSpread = true),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h640dp")
    fun tabletLandscape_autoActivatesDualColumnSpread_constrainsHudAndAllowsSingleColumnToggle(): Unit = runBlocking {
        seedDualColumnChapter(aid = 2401, vid = 941, cid = 9411, novelTitle = "大屏双栏排版测试")

        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                readerColumnMode = ReaderColumnMode.AUTO,
                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
            ),
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2401,
                        vid = 941,
                        cid = 9411,
                        novelTitle = "大屏双栏排版测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 双栏序幕",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = prefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onReaderColumnModeChanged = { newMode ->
                        prefs = prefs.copy(readerColumnMode = newMode)
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER).assertIsDisplayed()

        // Tap center spine region to toggle HUD; scrubber card must be constrained to <= 640dp.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.50f, height * 0.50f))
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.HUD_SCRUBBER_CARD)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val scrubberBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.HUD_SCRUBBER_CARD)
            .getUnclippedBoundsInRoot()
        val scrubberWidthDp = scrubberBounds.right.value - scrubberBounds.left.value
        assertTrue(
            "Expected wide-screen scrubber card width <= 640dp, got ${scrubberWidthDp}dp",
            scrubberWidthDp <= 641f,
        )

        // Open Typography Studio and switch to SINGLE column; center spine divider must disappear.
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.COLUMN_MODE_CHIP_PREFIX}${ReaderColumnMode.SINGLE.name}")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule
            .onNodeWithTag("${ReaderTestTags.COLUMN_MODE_CHIP_PREFIX}${ReaderColumnMode.SINGLE.name}")
            .performClick()
        composeTestRule.waitUntil(5_000) {
            prefs.readerColumnMode == ReaderColumnMode.SINGLE &&
                composeTestRule
                    .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        assertEquals(ReaderColumnMode.SINGLE, prefs.readerColumnMode)
        composeTestRule
            .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
            .assertCountEquals(0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w892dp-h412dp")
    fun phoneLandscape_autoStaysSingleColumn_andExplicitDualActivatesSpread(): Unit = runBlocking {
        seedDualColumnChapter(aid = 2402, vid = 942, cid = 9421, novelTitle = "普通横屏防双栏测试")

        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                readerColumnMode = ReaderColumnMode.AUTO,
                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
            ),
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2402,
                        vid = 942,
                        cid = 9421,
                        novelTitle = "普通横屏防双栏测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 横屏测试",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = prefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onReaderColumnModeChanged = { newMode ->
                        prefs = prefs.copy(readerColumnMode = newMode)
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        // Issue #204: ordinary phone landscape MUST remain single-column under AUTO.
        composeTestRule
            .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
            .assertCountEquals(0)

        // Explicit DUAL user override activates dual-column spread when columns still fit comfortably.
        prefs = prefs.copy(readerColumnMode = ReaderColumnMode.DUAL)
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h640dp")
    fun continuousScroll_onTabletLandscape_centersReadableColumnAtMax680dp(): Unit = runBlocking {
        seedDualColumnChapter(aid = 2403, vid = 943, cid = 9431, novelTitle = "大屏卷轴行宽测试")

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2403,
                        vid = 943,
                        cid = 9431,
                        novelTitle = "大屏卷轴行宽测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 卷轴居中",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerColumnMode = ReaderColumnMode.AUTO,
                        readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val listBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
            .getUnclippedBoundsInRoot()
        val listWidthDp = listBounds.right.value - listBounds.left.value
        assertTrue(
            "Expected continuous scroll list width <= 680dp on 1024dp tablet, got ${listWidthDp}dp",
            listWidthDp <= 681f,
        )
        assertTrue(
            "Expected continuous scroll list to be centered with horizontal margins, left=${listBounds.left.value}dp",
            listBounds.left.value > 100f,
        )
        composeTestRule
            .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
            .assertCountEquals(0)
    }

    @Test
    fun dualColumnBookFlipSpec_partitionsDisjointlyAcrossForwardMidpointBackwardAndAsymmetricHinge() {
        val width = 1000f
        val centerSpine = 500f

        // 1. Settled and off-stage bounds
        assertEquals(
            DualColumnFlipLayerRole.SETTLED,
            computeDualColumnBookFlipSpec(0f, width, centerSpine).role,
        )
        assertEquals(
            DualColumnFlipLayerRole.OFF_STAGE,
            computeDualColumnBookFlipSpec(1f, width, centerSpine).role,
        )
        assertEquals(
            DualColumnFlipLayerRole.OFF_STAGE,
            computeDualColumnBookFlipSpec(-1f, width, centerSpine).role,
        )
        assertEquals(
            DualColumnFlipLayerRole.OFF_STAGE,
            computeDualColumnBookFlipSpec(0.25f, 0f, centerSpine).role,
        )

        // 2. First half (p = 0.25f): k folds right leaf, k + 1 reveals [outerEdgeX, W] with cast shadow.
        val kFirstHalf = computeDualColumnBookFlipSpec(0.25f, width, centerSpine)
        val kNextFirstHalf = computeDualColumnBookFlipSpec(-0.75f, width, centerSpine)
        assertEquals(DualColumnFlipLayerRole.STATIC_LEFT_WITH_FOLDING_RIGHT_LEAF, kFirstHalf.role)
        assertEquals(DualColumnFlipLayerRole.REVEALED_RIGHT_UNDERNEATH, kNextFirstHalf.role)
        assertEquals(0f, kFirstHalf.flatClipLeftX, 0.01f)
        assertEquals(centerSpine, kFirstHalf.flatClipRightX, 0.01f)
        val expectedCos45 = kotlin.math.cos(kotlin.math.PI / 4.0).toFloat()
        assertEquals(expectedCos45, kFirstHalf.leafScaleX, 0.001f)
        assertEquals(kFirstHalf.leafOuterEdgeX, kNextFirstHalf.flatClipLeftX, 0.01f)
        assertEquals(width, kNextFirstHalf.flatClipRightX, 0.01f)
        assertTrue(kNextFirstHalf.castShadowFadesRight)
        assertTrue(kNextFirstHalf.castShadowAlpha > 0.10f)
        assertTrue(kNextFirstHalf.castShadowRightX > kNextFirstHalf.castShadowLeftX)

        // 3. Exact midpoint (p = 0.50f): leaf stands vertical at spineX with continuous disjoint halves.
        val kMid = computeDualColumnBookFlipSpec(0.50f, width, centerSpine)
        val kNextMid = computeDualColumnBookFlipSpec(-0.50f, width, centerSpine)
        assertEquals(0f, kMid.leafScaleX, 0.001f)
        assertEquals(centerSpine, kMid.leafOuterEdgeX, 0.01f)
        assertEquals(centerSpine, kNextMid.flatClipLeftX, 0.01f)
        assertEquals(width, kNextMid.flatClipRightX, 0.01f)

        // 4. Second half (p = 0.75f, also symmetric to first quarter of backward drag from k + 1 -> k):
        // k stays underneath in [0, outerEdgeX] with left-fading shadow; k + 1 unfolds left leaf from spineX.
        val kSecondHalf = computeDualColumnBookFlipSpec(0.75f, width, centerSpine)
        val kNextSecondHalf = computeDualColumnBookFlipSpec(-0.25f, width, centerSpine)
        assertEquals(DualColumnFlipLayerRole.REVEALED_LEFT_UNDERNEATH, kSecondHalf.role)
        assertEquals(DualColumnFlipLayerRole.STATIC_RIGHT_WITH_UNFOLDING_LEFT_LEAF, kNextSecondHalf.role)
        val expectedSin45 = kotlin.math.sin(kotlin.math.PI / 4.0).toFloat()
        assertEquals(expectedSin45, kNextSecondHalf.leafScaleX, 0.001f)
        assertEquals(0f, kSecondHalf.flatClipLeftX, 0.01f)
        assertEquals(kNextSecondHalf.leafOuterEdgeX, kSecondHalf.flatClipRightX, 0.01f)
        assertEquals(centerSpine, kNextSecondHalf.flatClipLeftX, 0.01f)
        assertEquals(width, kNextSecondHalf.flatClipRightX, 0.01f)
        assertFalse(kSecondHalf.castShadowFadesRight)
        assertTrue(kSecondHalf.castShadowAlpha > 0.10f)
        assertTrue(kSecondHalf.castShadowRightX > kSecondHalf.castShadowLeftX)

        // 5. Asymmetric foldable hinge (spineX = 580f in 1000f viewport): both halves stay strictly disjoint.
        val asymSpine = 580f
        val asymLeftFirst = computeDualColumnBookFlipSpec(0.30f, width, asymSpine)
        val asymRightFirst = computeDualColumnBookFlipSpec(-0.70f, width, asymSpine)
        assertEquals(asymSpine, asymLeftFirst.spineX, 0.01f)
        assertEquals(asymLeftFirst.leafOuterEdgeX, asymRightFirst.flatClipLeftX, 0.01f)
        val asymLeftSecond = computeDualColumnBookFlipSpec(0.70f, width, asymSpine)
        val asymRightSecond = computeDualColumnBookFlipSpec(-0.30f, width, asymSpine)
        assertEquals(asymSpine, asymRightSecond.spineX, 0.01f)
        assertEquals(asymRightSecond.leafOuterEdgeX, asymLeftSecond.flatClipRightX, 0.01f)
    }

    @Test
    fun dualColumnBookFlipSpec_shadowsTransitionContinuouslyAtStartMidpointAndSettleTail() {
        val width = 1000f
        for (spineX in listOf(500f, 580f)) {
            // 1. Flip start (p = 0.002..0.04) and spring settle tail (pageOffset = -0.04..-0.002):
            // shadows must vanish quadratically/quartically so they never pop in at flip start or linger ~200ms after turn.
            for (tinyOffset in listOf(0.002f, 0.01f, 0.02f, 0.04f)) {
                val startLeaf = computeDualColumnBookFlipSpec(tinyOffset, width, spineX)
                val startUnder = computeDualColumnBookFlipSpec(tinyOffset - 1f, width, spineX)
                val settleLeaf = computeDualColumnBookFlipSpec(-tinyOffset, width, spineX)
                val settleUnder = computeDualColumnBookFlipSpec(1f - tinyOffset, width, spineX)

                assertTrue(
                    "Expected negligible leafShadeAlpha at start offset=$tinyOffset, got ${startLeaf.leafShadeAlpha}",
                    startLeaf.leafShadeAlpha < 0.002f,
                )
                assertTrue(
                    "Expected negligible static shadow at start offset=$tinyOffset, got ${startLeaf.castShadowAlpha}",
                    startLeaf.castShadowAlpha < 0.001f,
                )
                assertTrue(
                    "Expected negligible revealed cast shadow at start offset=$tinyOffset, got ${startUnder.castShadowAlpha}",
                    startUnder.castShadowAlpha < 0.005f,
                )
                assertTrue(
                    "Expected negligible leafShadeAlpha during settle tail offset=-$tinyOffset, got ${settleLeaf.leafShadeAlpha}",
                    settleLeaf.leafShadeAlpha < 0.002f,
                )
                assertTrue(
                    "Expected negligible static shadow during settle tail offset=-$tinyOffset, got ${settleLeaf.castShadowAlpha}",
                    settleLeaf.castShadowAlpha < 0.001f,
                )
                assertTrue(
                    "Expected negligible revealed cast shadow during settle tail offset=-$tinyOffset, got ${settleUnder.castShadowAlpha}",
                    settleUnder.castShadowAlpha < 0.005f,
                )
            }

            // 2. Midpoint continuity (p = 0.499 -> 0.501):
            // Both left-of-spine and right-of-spine shadows must hand off seamlessly without teleporting across the spine.
            val beforeMidLeft = computeDualColumnBookFlipSpec(0.499f, width, spineX)
            val beforeMidRight = computeDualColumnBookFlipSpec(-0.501f, width, spineX)
            val afterMidLeft = computeDualColumnBookFlipSpec(0.501f, width, spineX)
            val afterMidRight = computeDualColumnBookFlipSpec(-0.499f, width, spineX)

            assertFalse(beforeMidLeft.castShadowFadesRight)
            assertFalse(afterMidLeft.castShadowFadesRight)
            assertEquals(beforeMidLeft.castShadowAlpha, afterMidLeft.castShadowAlpha, 0.005f)
            assertEquals(beforeMidLeft.castShadowLeftX, afterMidLeft.castShadowLeftX, 3f)
            assertEquals(beforeMidLeft.castShadowRightX, afterMidLeft.castShadowRightX, 3f)

            assertTrue(beforeMidRight.castShadowFadesRight)
            assertTrue(afterMidRight.castShadowFadesRight)
            assertEquals(beforeMidRight.castShadowAlpha, afterMidRight.castShadowAlpha, 0.005f)
            assertEquals(beforeMidRight.castShadowLeftX, afterMidRight.castShadowLeftX, 3f)
            assertEquals(beforeMidRight.castShadowRightX, afterMidRight.castShadowRightX, 3f)
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h640dp")
    fun dualColumnSimulationCurl_noCenterShadowPopAtStartOrLingerDuringSettleTail() {
        val chapter = OrderedChapterWithVolume(
            aid = 2405,
            vid = 945,
            volumeOrder = 0,
            volumeTitle = "第一卷",
            cid = 9451,
            chapterOrder = 0,
            chapterTitle = "第一章 阴影连续性测试",
            isIllustrationChapter = false,
        )
        val config = ReaderLayoutConfig(
            viewportWidthPx = 1024,
            viewportHeightPx = 640,
            fontSizePx = 28f,
            lineDistancePx = 10f,
            paragraphDistancePx = 12f,
            pageEdgeDistancePx = 20f,
            columnCount = 2,
            columnGapPx = 48f,
            spineCenterXPx = 512f,
        )
        val ast = WenkuChapterParser.parse(
            rawChapterText = "第一卷 第一章 阴影连续性测试\n　　测试正文。",
            aid = chapter.aid,
            vid = chapter.vid,
            cid = chapter.cid,
            volumeTitle = chapter.volumeTitle,
            chapterTitle = chapter.chapterTitle,
        )
        fun blankSpread(index: Int) = ReaderPage(
            cid = chapter.cid,
            pageIndexInChapter = index,
            totalPagesInChapter = 2,
            startAnchor = ReadingAnchor(paragraphIndex = index, charOffset = 0, progressPermille = index * 500),
            endAnchor = ReadingAnchor(paragraphIndex = index, charOffset = 0, progressPermille = (index + 1) * 500),
            characterCountOnPage = 0,
            isFullBleedArtbookPage = true,
            elements = emptyList(),
            columnCount = 2,
            spineCenterXPx = 512f,
            columnGapPx = 48f,
            logicalStartPageIndex = index * 2,
            logicalEndPageIndex = index * 2 + 1,
            totalLogicalPagesInChapter = 4,
        )
        val layout = PaginatedChapterLayout(
            ast = ast,
            config = config,
            pages = listOf(blankSpread(0), blankSpread(1)),
        )
        val snapshot = ReaderWindowSnapshot(
            aid = chapter.aid,
            orderedToc = listOf(chapter),
            currentTocIndex = 0,
            currentSlot = ChapterWindowSlot.Loaded(chapter = chapter, layout = layout),
            layoutConfig = config,
            activeVirtualPageIndex = 0,
        )
        val palette = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PURE_WHITE,
            isEinkMode = false,
            customBackgroundPath = "",
            customFontPath = "",
        )

        fun avgLuma(bitmap: Bitmap, xStart: Int, xEnd: Int, yStart: Int, yEnd: Int): Float {
            var sum = 0L
            var count = 0
            for (y in yStart until yEnd) {
                for (x in xStart until xEnd) {
                    val px = bitmap.getPixel(x, y)
                    sum += (AndroidColor.red(px) + AndroidColor.green(px) + AndroidColor.blue(px)) / 3
                    count++
                }
            }
            return if (count > 0) sum.toFloat() / count else 0f
        }

        // Stages: 0 = settled, 1 = flip just started (0.005f), 2 = post-turn spring settle tail (-0.03f), 3 = mid-flip (0.35f)
        var stage by mutableStateOf(0)
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                androidx.compose.runtime.key(stage) {
                    val pagerState = when (stage) {
                        0 -> rememberPagerState(initialPage = 0, initialPageOffsetFraction = 0f) { snapshot.totalVirtualPages }
                        1 -> rememberPagerState(initialPage = 0, initialPageOffsetFraction = 0.005f) { snapshot.totalVirtualPages }
                        2 -> rememberPagerState(initialPage = 1, initialPageOffsetFraction = -0.03f) { snapshot.totalVirtualPages }
                        else -> rememberPagerState(initialPage = 0, initialPageOffsetFraction = 0.35f) { snapshot.totalVirtualPages }
                    }
                    ReaderViewportHost(
                        pageTurnMode = ReaderPageTurnMode.SIMULATION_CURL,
                        snapshot = snapshot,
                        pagerState = pagerState,
                        palette = palette,
                        fontSizeSp = 28,
                        lineDistanceDp = 10,
                        paragraphDistanceDp = 12,
                        pageEdgeDistanceDp = 20,
                        contentSafeInsets = WindowInsets(0, 0, 0, 0),
                        isDualColumnSpread = true,
                        dualColumnSpineCenterXPx = 512f,
                        onTapZoneAction = {},
                        onIllustrationClicked = { _, _ -> },
                        onContinuousScrollAnchorChanged = { _, _ -> },
                        onRequestNextChapterInContinuousMode = {},
                        onRequestPrevChapterInContinuousMode = {},
                        onRetryFailedSlot = {},
                        onOpenNetworkDiagnostics = {},
                    )
                }
            }
        }

        fun captureSpineLumas(): Pair<Float, Float> {
            composeTestRule.waitForIdle()
            val bmp = composeTestRule
                .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
                .captureToImage()
                .asAndroidBitmap()
            val midX = bmp.width / 2
            val yStart = (bmp.height * 0.35f).toInt()
            val yEnd = (bmp.height * 0.65f).toInt()
            val leftSpine = avgLuma(bmp, midX - 40, midX - 4, yStart, yEnd)
            val rightSpine = avgLuma(bmp, midX + 4, midX + 40, yStart, yEnd)
            return leftSpine to rightSpine
        }

        val (settledLeft, settledRight) = captureSpineLumas()

        stage = 1 // Flip just started (0.005f): must NOT pop a center shadow onto the spine!
        val (startLeft, startRight) = captureSpineLumas()
        assertEquals("Flip start popped shadow on left of spine", settledLeft, startLeft, 2.0f)
        assertEquals("Flip start popped shadow on right of spine", settledRight, startRight, 2.0f)

        stage = 2 // Spring settle tail (-0.03f): must NOT retain a lingering center shadow!
        val (settleLeft, settleRight) = captureSpineLumas()
        assertEquals("Settle tail lingered shadow on left of spine", settledLeft, settleLeft, 2.0f)
        assertEquals("Settle tail lingered shadow on right of spine", settledRight, settleRight, 2.0f)

        stage = 3 // Active mid-flip (0.35f): turning leaf and adjacent spine must show visible dynamic shading!
        val (midLeft, midRight) = captureSpineLumas()
        assertTrue(
            "Expected visible shading on folding right leaf near spine at p=0.35f (settled=$settledRight, mid=$midRight)",
            settledRight - midRight > 10f,
        )
        assertTrue(
            "Expected smooth ambient shadow on static left half near spine at p=0.35f (settled=$settledLeft, mid=$midLeft)",
            settledLeft - midLeft > 10f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h640dp")
    fun dualColumnSimulationCurl_midFlipHingedLeavesRenderCleanDisjointPartitionsWithoutBleed() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val customBgFile = File.createTempFile("wenku8_dual_hinge_bg_", ".png", context.cacheDir)
        try {
            val bgBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
                eraseColor(AndroidColor.rgb(245, 234, 214))
            }
            customBgFile.outputStream().use { out ->
                bgBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            bgBitmap.recycle()

            val chapter = OrderedChapterWithVolume(
                aid = 2404,
                vid = 944,
                volumeOrder = 0,
                volumeTitle = "第一卷",
                cid = 9441,
                chapterOrder = 0,
                chapterTitle = "第一章 中缝折页测试",
                isIllustrationChapter = false,
            )
            val config = ReaderLayoutConfig(
                viewportWidthPx = 1024,
                viewportHeightPx = 640,
                fontSizePx = 28f,
                lineDistancePx = 10f,
                paragraphDistancePx = 12f,
                pageEdgeDistancePx = 20f,
                columnCount = 2,
                columnGapPx = 48f,
                spineCenterXPx = 512f,
            )
            val ast = WenkuChapterParser.parse(
                rawChapterText = "第一卷 第一章 中缝折页测试\n　　折页正文。",
                aid = chapter.aid,
                vid = chapter.vid,
                cid = chapter.cid,
                volumeTitle = chapter.volumeTitle,
                chapterTitle = chapter.chapterTitle,
            )
            // Spread 0: blank canvas so any dark ink in Spread 0's territory proves bleed-through.
            val blankSpread0 = ReaderPage(
                cid = chapter.cid,
                pageIndexInChapter = 0,
                totalPagesInChapter = 2,
                startAnchor = ReadingAnchor(paragraphIndex = 0, charOffset = 0, progressPermille = 0),
                endAnchor = ReadingAnchor(paragraphIndex = 0, charOffset = 0, progressPermille = 500),
                characterCountOnPage = 0,
                isFullBleedArtbookPage = true,
                elements = emptyList(),
                columnCount = 2,
                spineCenterXPx = 512f,
                columnGapPx = 48f,
                logicalStartPageIndex = 0,
                logicalEndPageIndex = 1,
                totalLogicalPagesInChapter = 4,
            )
            // Spread 1: dense dark ink spanning both left and right facing pages.
            val denseSpread1Elements = (0 until 6).flatMap { row ->
                val topY = 180f + row * 40f
                listOf(
                    ReaderPageElement.TextLine(
                        blockIndex = 1,
                        rawStartChar = row * 20,
                        rawEndChar = (row + 1) * 20,
                        text = "████████████████████",
                        xPx = 16f,
                        topYPx = topY,
                        baselineYPx = topY + 26f,
                        heightPx = 32f,
                        fontSizePx = 28f,
                    ),
                    ReaderPageElement.TextLine(
                        blockIndex = 1,
                        rawStartChar = 200 + row * 20,
                        rawEndChar = 200 + (row + 1) * 20,
                        text = "████████████████████",
                        xPx = 540f,
                        topYPx = topY,
                        baselineYPx = topY + 26f,
                        heightPx = 32f,
                        fontSizePx = 28f,
                    ),
                )
            }
            val denseSpread1 = ReaderPage(
                cid = chapter.cid,
                pageIndexInChapter = 1,
                totalPagesInChapter = 2,
                startAnchor = ReadingAnchor(paragraphIndex = 1, charOffset = 0, progressPermille = 500),
                endAnchor = ReadingAnchor(paragraphIndex = 1, charOffset = 400, progressPermille = 1000),
                characterCountOnPage = 400,
                isFullBleedArtbookPage = true,
                elements = denseSpread1Elements,
                columnCount = 2,
                spineCenterXPx = 512f,
                columnGapPx = 48f,
                logicalStartPageIndex = 2,
                logicalEndPageIndex = 3,
                totalLogicalPagesInChapter = 4,
            )
            val layout = PaginatedChapterLayout(
                ast = ast,
                config = config,
                pages = listOf(blankSpread0, denseSpread1),
            )
            val snapshot = ReaderWindowSnapshot(
                aid = chapter.aid,
                orderedToc = listOf(chapter),
                currentTocIndex = 0,
                currentSlot = ChapterWindowSlot.Loaded(chapter = chapter, layout = layout),
                layoutConfig = config,
                activeVirtualPageIndex = 0,
            )
            val palette = resolveReaderVisualPalette(
                paperPreset = ReaderPaperPreset.PARCHMENT,
                isEinkMode = false,
                customBackgroundPath = customBgFile.absolutePath,
                customFontPath = "",
            )

            fun countDarkInkPixels(bitmap: Bitmap, xStart: Int, xEnd: Int, yStart: Int, yEnd: Int): Int {
                var count = 0
                for (y in yStart until yEnd) {
                    for (x in xStart until xEnd) {
                        val px = bitmap.getPixel(x, y)
                        val luma = (AndroidColor.red(px) + AndroidColor.green(px) + AndroidColor.blue(px)) / 3
                        if (luma < 120) count++
                    }
                }
                return count
            }

            var stage by mutableStateOf(0)
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    androidx.compose.runtime.key(stage) {
                        val pagerState = if (stage == 0) {
                            // First half: Spread 0 right leaf folds to ~85.4% of W (512 + 512*0.707 = 874px).
                            rememberPagerState(
                                initialPage = 0,
                                initialPageOffsetFraction = 0.25f,
                            ) { snapshot.totalVirtualPages }
                        } else {
                            // Second half: Spread 1 left leaf unfolds to ~14.6% of W (512 - 512*0.707 = 150px).
                            rememberPagerState(
                                initialPage = 1,
                                initialPageOffsetFraction = -0.25f,
                            ) { snapshot.totalVirtualPages }
                        }
                        ReaderViewportHost(
                            pageTurnMode = ReaderPageTurnMode.SIMULATION_CURL,
                            snapshot = snapshot,
                            pagerState = pagerState,
                            palette = palette,
                            fontSizeSp = 28,
                            lineDistanceDp = 10,
                            paragraphDistanceDp = 12,
                            pageEdgeDistanceDp = 20,
                            contentSafeInsets = WindowInsets(0, 0, 0, 0),
                            isDualColumnSpread = true,
                            dualColumnSpineCenterXPx = 512f,
                            onTapZoneAction = {},
                            onIllustrationClicked = { _, _ -> },
                            onContinuousScrollAnchorChanged = { _, _ -> },
                            onRequestNextChapterInContinuousMode = {},
                            onRequestPrevChapterInContinuousMode = {},
                            onRetryFailedSlot = {},
                            onOpenNetworkDiagnostics = {},
                        )
                    }
                }
            }

            // Stage 0 (first half, p = 0.25f):
            composeTestRule.waitForIdle()
            val firstHalfBitmap = composeTestRule
                .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
                .captureToImage()
                .asAndroidBitmap()
            val w = firstHalfBitmap.width
            val h = firstHalfBitmap.height
            val yStart = (h * 0.30f).toInt().coerceIn(0, h - 1)
            val yEnd = (h * 0.65f).toInt().coerceIn(yStart + 1, h)

            assertEquals(
                "Spread 1 ink bled into Spread 0's static left page during first half!",
                0,
                countDarkInkPixels(firstHalfBitmap, (w * 0.08f).toInt(), (w * 0.42f).toInt(), yStart, yEnd),
            )
            assertEquals(
                "Spread 1 ink bled into Spread 0's folding right leaf during first half!",
                0,
                countDarkInkPixels(firstHalfBitmap, (w * 0.54f).toInt(), (w * 0.78f).toInt(), yStart, yEnd),
            )
            assertTrue(
                "Expected Spread 1's revealed right edge [0.89W..0.97W] to render ink during first half",
                countDarkInkPixels(firstHalfBitmap, (w * 0.89f).toInt(), (w * 0.97f).toInt(), yStart, yEnd) > 0,
            )

            // Stage 1 (second half, p = 0.75f -> page 1 at -0.25f):
            stage = 1
            composeTestRule.waitForIdle()
            val secondHalfBitmap = composeTestRule
                .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
                .captureToImage()
                .asAndroidBitmap()

            assertEquals(
                "Spread 1 unfolding left leaf bled past outerEdgeX (~0.146W) into Spread 0's remaining left strip!",
                0,
                countDarkInkPixels(secondHalfBitmap, (w * 0.02f).toInt(), (w * 0.11f).toInt(), yStart, yEnd),
            )
            assertTrue(
                "Expected Spread 1's unfolding left leaf [0.22W..0.46W] to render foreshortened ink",
                countDarkInkPixels(secondHalfBitmap, (w * 0.22f).toInt(), (w * 0.46f).toInt(), yStart, yEnd) > 0,
            )
            assertTrue(
                "Expected Spread 1's static right half [0.58W..0.92W] to render ink",
                countDarkInkPixels(secondHalfBitmap, (w * 0.58f).toInt(), (w * 0.92f).toInt(), yStart, yEnd) > 0,
            )
        } finally {
            customBgFile.delete()
        }
    }

    private suspend fun seedDualColumnChapter(
        aid: Int,
        vid: Int,
        cid: Int,
        novelTitle: String,
    ) {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                title = novelTitle,
                author = "测试作者",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = vid,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = cid, chapterTitle = "第一章 双栏序幕"),
                    ),
                ),
            ),
        )
        val longBody = buildString {
            appendLine("第一卷 第一章 双栏序幕")
            repeat(80) { idx ->
                appendLine(
                    "　　这是第${idx + 1}段双栏排版与实体书对开阅读验证正文，用来确保左右两页均有充足文字内容，并生成多页书页对开。",
                )
            }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = cid,
                aid = aid,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = longBody,
                byteLength = longBody.toByteArray().size,
                sha256Checksum = "sha_$cid",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )
    }

    @Test
    fun readerArtbookStateSaver_roundTripsValidState_andRejectsMalformedPayloadsSafely() {
        val scope = SaverScope { true }
        assertNull(with(ReaderActiveArtbookStateNullableSaver) { scope.save(null) })

        val state = ReaderActiveArtbookState(
            cid = 9502,
            volumeVid = 950,
            chapterTitle = "第二章",
            imageUrls = listOf("https://pic.wenku8.com/1.jpg", "https://pic.wenku8.com/2.jpg"),
            initialIndex = 1,
            entryMode = ReaderArtbookEntryMode.TEMPORARY_VOLUME_PEEK,
        )
        val saved = with(ReaderActiveArtbookStateNullableSaver) { scope.save(state) }!!
        assertEquals(state, ReaderActiveArtbookStateNullableSaver.restore(saved))

        assertNull(ReaderActiveArtbookStateNullableSaver.restore("bad"))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 2)))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf("bad", 1, "t", listOf("u"), 0, "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, "bad", "t", listOf("u"), 0, "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, 999, listOf("u"), 0, "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, "t", "notList", 0, "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, "t", emptyList<String>(), 0, "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, "t", listOf("u", 123), 0, "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, "t", listOf("u"), "bad", "INLINE_CHAPTER_GALLERY")))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, "t", listOf("u"), 0, 999)))
        assertNull(ReaderActiveArtbookStateNullableSaver.restore(listOf(1, 1, "t", listOf("u"), 0, "UNKNOWN_MODE")))
    }

    @Test
    fun stateRestoration_afterCrossChapterReadingAndLightboxOpen_preservesChapterAnchorAndLightbox() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 2501,
                    title = "跨章状态恢复测试",
                    author = "测试作者",
                    inBookshelf = true,
                    metaSyncedAtMs = 1_000L,
                ),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 2501,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 950,
                        volumeTitle = "第一卷",
                        chapters = listOf(
                            ParsedChapterToc(cid = 9501, chapterTitle = "第一章 起点"),
                            ParsedChapterToc(cid = 9502, chapterTitle = "第二章 旅途"),
                        ),
                    ),
                ),
            )
            val ch1Text = buildString {
                appendLine("第一卷 第一章 起点")
                repeat(25) { idx ->
                    appendLine("    第一章第${idx + 1}段测试正文内容，用于生成足够页数以便翻阅与跨章验证。")
                }
            }
            val ch2Text = buildString {
                appendLine("第一卷 第二章 旅途")
                repeat(20) { idx ->
                    appendLine("    第二章第${idx + 1}段测试正文内容，重建后必须继续停留在第二章当前阅读锚点。")
                }
                appendLine("<!--image-->https://pic.wenku8.com/pictures/restore/0.jpg<!--image-->")
                repeat(15) { idx ->
                    appendLine("    第二章插图后的第${idx + 1}段后续内容。")
                }
            }
            database.chapterContentDao().upsertChapterContents(
                listOf(
                    ChapterContentEntity(
                        cid = 9501,
                        aid = 2501,
                        contentLang = Wenku8API.AppLanguage.SC.name,
                        contentText = ch1Text,
                        byteLength = ch1Text.toByteArray().size,
                        sha256Checksum = "sha_9501",
                        downloadedAtMs = 1_700_000_000_000L,
                    ),
                    ChapterContentEntity(
                        cid = 9502,
                        aid = 2501,
                        contentLang = Wenku8API.AppLanguage.SC.name,
                        contentText = ch2Text,
                        byteLength = ch2Text.toByteArray().size,
                        sha256Checksum = "sha_9502",
                        downloadedAtMs = 1_700_000_000_000L,
                    ),
                ),
            )
        }

        val restorationTester = StateRestorationTester(composeTestRule)
        restorationTester.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2501,
                        vid = 950,
                        cid = 9501,
                        novelTitle = "跨章状态恢复测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 起点",
                        initialParagraphIndex = 2,
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        // 1. Open HUD -> TOC -> jump to Chapter 2 (cid = 9502), then advance one page inside Chapter 2
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TOC).performClick()
        composeTestRule.onNodeWithTag("${ReaderTestTags.TOC_CHAPTER_ITEM_PREFIX}9502").performClick()
        composeTestRule.waitUntil(5_000) {
            runBlocking { database.readingProgressDao().getProgressForNovel(2501)?.cid == 9502 }
        }
        // Turn forward 1 page inside Chapter 2 so paragraphIndex > 0
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.9f, height * 0.5f))
        }
        composeTestRule.waitUntil(5_000) {
            runBlocking {
                val p = database.readingProgressDao().getProgressForNovel(2501)
                p != null && p.cid == 9502 && p.paragraphIndex > 0
            }
        }
        val beforeRestoreProgress = runBlocking { database.readingProgressDao().getProgressForNovel(2501)!! }
        assertEquals(9502, beforeRestoreProgress.cid)
        assertTrue("Expected paragraphIndex > 0 inside Ch2, got ${beforeRestoreProgress.paragraphIndex}", beforeRestoreProgress.paragraphIndex > 0)

        // 2. Emulate Activity recreation: MUST stay on Chapter 2 at the same paragraph (no rollback to Ch1!)
        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).assertIsDisplayed()
        val afterRestoreProgress = runBlocking { database.readingProgressDao().getProgressForNovel(2501)!! }
        assertEquals("Cross-chapter restoration must stay on Chapter 2 instead of reverting to launchRequest.cid", 9502, afterRestoreProgress.cid)
        assertEquals(beforeRestoreProgress.paragraphIndex, afterRestoreProgress.paragraphIndex)

        // 3. Open Artbook lightbox via HUD chip and verify lightbox survives Activity recreation too!
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_VIEW_ILLUSTRATIONS_CHIP).performClick()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
    }

    @Test
    fun viewportRotation_portraitToLandscapeAndBack_staysInReaderAndPreservesProgress() {
        runBlocking {
            seedDualColumnChapter(aid = 2502, vid = 951, cid = 9511, novelTitle = "横竖屏无缝旋转测试")
        }
        var isLandscape by mutableStateOf(false)
        composeTestRule.setContent {
            val boxW = if (isLandscape) 892.dp else 412.dp
            val boxH = if (isLandscape) 412.dp else 892.dp
            Box(modifier = Modifier.size(width = boxW, height = boxH)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 2502,
                            vid = 951,
                            cid = 9511,
                            novelTitle = "横竖屏无缝旋转测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 双栏序幕",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
        }
        // Flip forward 2 pages in portrait
        repeat(2) {
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
                click(Offset(width * 0.9f, height * 0.5f))
            }
            composeTestRule.waitForIdle()
        }
        val portraitProgress = runBlocking { database.readingProgressDao().getProgressForNovel(2502)!! }
        assertTrue("Expected progress beyond start before rotation", portraitProgress.paragraphIndex > 0)

        // Rotate portrait -> landscape -> portrait seamlessly in memory without leaving reader.
        // Because each reflow maps the previous page's start anchor into the new page that contains
        // it, the new page's startAnchor is always <= the previous page's startAnchor (and > 0,
        // never reset back to chapter start or kicked out of the reader).
        composeTestRule.runOnIdle { isLandscape = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).assertIsDisplayed()
        val landscapeProgress = runBlocking { database.readingProgressDao().getProgressForNovel(2502)!! }
        assertEquals(9511, landscapeProgress.cid)
        assertTrue(
            "Landscape page must contain portrait anchor without resetting to start (portrait=${portraitProgress.paragraphIndex}, landscape=${landscapeProgress.paragraphIndex})",
            landscapeProgress.paragraphIndex in 1..portraitProgress.paragraphIndex,
        )

        composeTestRule.runOnIdle { isLandscape = false }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).assertIsDisplayed()
        val restoredPortraitProgress = runBlocking { database.readingProgressDao().getProgressForNovel(2502)!! }
        assertEquals(9511, restoredPortraitProgress.cid)
        assertTrue(
            "Returning to portrait must contain landscape anchor without resetting to start (landscape=${landscapeProgress.paragraphIndex}, restored=${restoredPortraitProgress.paragraphIndex})",
            restoredPortraitProgress.paragraphIndex in 1..landscapeProgress.paragraphIndex,
        )
    }

    @Test
    fun initialOpen_whenViewportResizesMidAsyncRemoteFetch_doesNotCancelFetchOrStrandBlankScreen() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 2503,
                    title = "异步加载与视口变化测试",
                    author = "测试作者",
                    inBookshelf = true,
                    metaSyncedAtMs = 1_000L,
                ),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 2503,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 953,
                        volumeTitle = "第一卷",
                        chapters = listOf(
                            ParsedChapterToc(cid = 9531, chapterTitle = "第一章 远端加载"),
                            ParsedChapterToc(cid = 9532, chapterTitle = "第二章 续篇"),
                        ),
                    ),
                ),
            )
        }

        val chapterGate = CompletableDeferred<String>()
        fakeGateway.gatedChapterResponses[9531] = chapterGate

        var boxW by mutableStateOf(412.dp)
        var boxH by mutableStateOf(820.dp)
        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = boxW, height = boxH)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 2503,
                            vid = 953,
                            cid = 9531,
                            novelTitle = "异步加载与视口变化测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 远端加载",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        // Wait until remote fetch has started and Loading slot is visible.
        composeTestRule.waitUntil(5_000) {
            fakeGateway.fetchCountByCid[9531] == 1 &&
                composeTestRule.onAllNodesWithTag(ReaderTestTags.LOADING_SLOT).fetchSemanticsNodes().isNotEmpty()
        }

        // Simulate async system-bar hide / displayCutout / rotation layout changes while openChapter
        // is still suspended on network I/O (Issue #235). None of these may cancel the open or
        // trigger duplicate network requests.
        composeTestRule.runOnIdle { boxH = 860.dp }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { boxH = 892.dp }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            boxW = 892.dp
            boxH = 412.dp
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle {
            boxW = 412.dp
            boxH = 892.dp
        }
        composeTestRule.waitForIdle()

        assertEquals(
            "Viewport/layout config updates must not cancel and restart an in-flight chapter fetch",
            1,
            fakeGateway.fetchCountByCid[9531],
        )

        val remoteBody = buildString {
            appendLine("第一卷 第一章 远端加载")
            repeat(30) { idx ->
                appendLine("　　这是第${idx + 1}段远端章节正文，用于验证首帧视口变化后正文稳定渲染且不会停留在空白羊皮纸。")
            }
        }
        composeTestRule.runOnIdle { chapterGate.complete(remoteBody) }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").assertIsDisplayed()
        assertEquals(1, fakeGateway.fetchCountByCid[9531])

        // Open HUD and confirm chapter metadata & Next Chapter control are live (not stuck at 1/1).
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON)
            .assertIsDisplayed()
            .assertIsEnabled()
    }

    @Test
    fun initialOpen_cachedChapterWithAsyncIo_whenViewportResizesBeforeFirstEmission_stillRendersContent() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 2504,
                    title = "本地缓存首帧竞态回归测试",
                    author = "测试作者",
                    inBookshelf = true,
                    metaSyncedAtMs = 1_000L,
                ),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 2504,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 954,
                        volumeTitle = "第一卷",
                        chapters = listOf(
                            ParsedChapterToc(cid = 9541, chapterTitle = "第一章 本地缓存"),
                            ParsedChapterToc(cid = 9542, chapterTitle = "第二章 后续章节"),
                        ),
                    ),
                ),
            )
            val cachedBody = buildString {
                appendLine("第一卷 第一章 本地缓存")
                repeat(30) { idx ->
                    appendLine("　　这是本地缓存第${idx + 1}段正文，用于复现 v2.1.0 首帧系统栏隐藏触发的永久白屏问题。")
                }
            }
            database.chapterContentDao().upsertChapterContent(
                ChapterContentEntity(
                    cid = 9541,
                    aid = 2504,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    contentText = cachedBody,
                    byteLength = cachedBody.toByteArray().size,
                    sha256Checksum = "sha_9541",
                    downloadedAtMs = 1_700_000_000_000L,
                ),
            )
        }

        val queuedIoDispatcher = ManualQueueCoroutineDispatcher()
        var boxH by mutableStateOf(820.dp)
        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = boxH)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 2504,
                            vid = 954,
                            cid = 9541,
                            novelTitle = "本地缓存首帧竞态回归测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 本地缓存",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = queuedIoDispatcher,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        // Initial IO (getProgressForNovel / TOC load) is still suspended with currentSlot == null.
        composeTestRule.waitForIdle()
        assertTrue(
            "Expected initial reader IO work to be queued before first snapshot emission",
            queuedIoDispatcher.pendingCount() > 0,
        )
        composeTestRule
            .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
            .assertCountEquals(0)

        // Resize viewport twice before IO returns (exact v2.1.0 Frame-0 -> Frame-1 race from #235).
        composeTestRule.runOnIdle { boxH = 860.dp }
        composeTestRule.waitForIdle()
        composeTestRule.runOnIdle { boxH = 892.dp }
        composeTestRule.waitForIdle()

        // Drain all queued IO steps as openChapter advances through DB queries.
        var drainRounds = 0
        while (queuedIoDispatcher.pendingCount() > 0 && drainRounds < 32) {
            composeTestRule.runOnIdle { queuedIoDispatcher.drainAll() }
            composeTestRule.waitForIdle()
            drainRounds += 1
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").assertIsDisplayed()

        // Verify HUD shows live chapter navigation rather than the stranded 1/1 state.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON)
            .assertIsDisplayed()
            .assertIsEnabled()
    }

    @Test
    fun chapterCharRangeSet_mergesOverlapsGapsAndPartialCreditsAccurately() {
        val set = ChapterCharRangeSet()
        // Empty / invalid inputs
        assertEquals(0, set.uncoveredCount(100, 100))
        assertEquals(0, set.uncoveredCount(200, 100))
        assertEquals(0, set.creditUncovered(0, 500, 0))
        assertEquals(0, set.creditUncovered(100, 100, 50))

        // Partial credit on [0, 500) -> credits [0, 200)
        assertEquals(500, set.uncoveredCount(0, 500))
        assertEquals(200, set.creditUncovered(0, 500, 200))
        assertEquals(300, set.uncoveredCount(0, 500))

        // Remaining credit on same [0, 500) merges seamlessly into [0, 500)
        assertEquals(300, set.creditUncovered(0, 500, 400))
        assertEquals(0, set.uncoveredCount(0, 500))
        // Sub-range after font reflow has 0 uncovered chars
        assertEquals(0, set.uncoveredCount(120, 420))

        // Disjoint interval [700, 900) leaves gap [500, 700)
        assertEquals(200, set.creditUncovered(700, 900, 500))
        assertEquals(200, set.uncoveredCount(400, 800))
        // Bridging credit across [400, 1000) fills [500, 700) (200) + [900, 950) (50) = 250
        assertEquals(250, set.creditUncovered(400, 1000, 250))
        assertEquals(50, set.uncoveredCount(400, 1000))
        // Credit on fully covered range returns 0
        assertEquals(0, set.creditUncovered(0, 950, 100))

        // Reverse-order reading (e.g. jump via TOC to [1000, 1300) then flip back to [100, 300)):
        // exercises inserting an interval strictly before an existing higher interval & partial gap fill.
        val reverseSet = ChapterCharRangeSet()
        assertEquals(300, reverseSet.creditUncovered(1_000, 1_300, 500))
        assertEquals(200, reverseSet.uncoveredCount(100, 300))
        assertEquals(150, reverseSet.creditUncovered(100, 300, 150))
        assertEquals(50, reverseSet.uncoveredCount(100, 300))
        // Credit a sub-range strictly inside the middle gap [400, 600) between [100, 250) and [1000, 1300)
        assertEquals(100, reverseSet.creditUncovered(400, 600, 100))
        assertEquals(100, reverseSet.uncoveredCount(400, 600))
        assertEquals(500, reverseSet.uncoveredCount(250, 1_000) - 150) // [250,400)=150 + [500,1000)=500 -> 650 total
    }

    @Test
    fun readerSessionDurationTracker_pausesInBackgroundExcludesSleepHoursAndDedupsChapterPages() {
        val tracker = ReaderSessionDurationTracker(
            initialCid = 101,
            initiallyResumed = true,
            initialElapsedMs = 1_000L,
        )
        assertTrue(tracker.isRunning)
        assertEquals(101, tracker.activeCid)

        tracker.onPageEntered(cid = 101, charStart = 0, charEnd = 400, nowElapsedMs = 1_000L)
        // Redundant re-entry on exact same char range is a no-op
        tracker.onPageEntered(cid = 101, charStart = 0, charEnd = 400, nowElapsedMs = 1_000L)
        // Invalid / mismatched cid ignored
        tracker.onPageEntered(cid = 0, charStart = 0, charEnd = 200, nowElapsedMs = 1_000L)
        tracker.onPageEntered(cid = 999, charStart = 0, charEnd = 200, nowElapsedMs = 1_000L)

        // Read 16.4s in foreground (16.4s * 25 chars/s = 410 >= 400), then ON_PAUSE -> ON_STOP
        tracker.onPaused(nowElapsedMs = 17_400L)
        assertFalse(tracker.isRunning)
        // Redundant pause is a no-op
        tracker.onPaused(nowElapsedMs = 17_420L)

        val stopFlush = tracker.consumeFlushable(
            nowElapsedMs = 17_450L,
            clearCreditedRanges = false,
            preserveSubSecondRemainder = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 101, durationSeconds = 16, charactersRead = 400),
            stopFlush,
        )
        assertFalse(tracker.isRunning)

        // 8 hours pass in background/deep sleep; flushing while paused must emit nothing
        val afterEightHoursMs = 17_450L + 8L * 3_600_000L
        assertNull(
            tracker.consumeFlushable(
                nowElapsedMs = afterEightHoursMs,
                clearCreditedRanges = false,
                preserveSubSecondRemainder = true,
                stopRunning = true,
            ),
        )

        // Return to foreground: staying on page 0 must NOT double-count, new page 1 DOES count
        tracker.onResumed(nowElapsedMs = afterEightHoursMs)
        assertTrue(tracker.isRunning)
        // Redundant resume while already running keeps the original start timestamp
        tracker.onResumed(nowElapsedMs = afterEightHoursMs + 500L)
        tracker.onPageEntered(cid = 101, charStart = 0, charEnd = 400, nowElapsedMs = afterEightHoursMs)
        // Spend 5s on already-read page 0, then flip to page 1 [400, 750) and read 15.8s (+ 400ms remainder = 21.2s -> 21s)
        tracker.onPageEntered(
            cid = 101,
            charStart = 400,
            charEnd = 750,
            nowElapsedMs = afterEightHoursMs + 5_000L,
        )

        val exitFlush = tracker.consumeFlushable(
            nowElapsedMs = afterEightHoursMs + 20_800L,
            clearCreditedRanges = true,
            preserveSubSecondRemainder = false,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 101, durationSeconds = 21, charactersRead = 350),
            exitFlush,
        )
        assertFalse(tracker.isRunning)
    }

    @Test
    fun readerSessionDurationTracker_briefPauseWithoutStop_excludesOverlayTimeAndMergesForeground() {
        val tracker = ReaderSessionDurationTracker(
            initialCid = 201,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        tracker.onPageEntered(cid = 201, charStart = 0, charEnd = 300, nowElapsedMs = 0L)

        // 12s foreground -> 30s translucent overlay (ON_PAUSE without ON_STOP) -> 10s foreground on page 1
        tracker.onPaused(nowElapsedMs = 12_000L)
        tracker.onResumed(nowElapsedMs = 42_000L)
        tracker.onPageEntered(cid = 201, charStart = 300, charEnd = 550, nowElapsedMs = 42_000L)

        // Switching to chapter 202 flushes a single 22s segment (300 + 250 = 550 chars)
        val chapterSwitchFlush = tracker.onChapterChanged(nextCid = 202, nowElapsedMs = 52_000L)
        assertEquals(
            FlushableReadingSession(cid = 201, durationSeconds = 22, charactersRead = 550),
            chapterSwitchFlush,
        )
        assertEquals(202, tracker.activeCid)
        assertTrue(tracker.isRunning)

        // Same-chapter and invalid-cid calls are no-ops
        assertNull(tracker.onChapterChanged(nextCid = 202, nowElapsedMs = 53_000L))
        assertNull(tracker.onChapterChanged(nextCid = 0, nowElapsedMs = 53_000L))

        tracker.onPageEntered(cid = 202, charStart = 0, charEnd = 500, nowElapsedMs = 52_000L)
        val finalFlush = tracker.consumeFlushable(
            nowElapsedMs = 72_000L,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 202, durationSeconds = 20, charactersRead = 500),
            finalFlush,
        )
    }

    @Test
    fun readerSessionDurationTracker_startedNotResumedAndEdgeCases_neverLeakUnresumedTime() {
        // Recreated in background (not RESUMED): 2 hours pass before user opens app
        val bgTracker = ReaderSessionDurationTracker(
            initialCid = 301,
            initiallyResumed = false,
            initialElapsedMs = 1_000L,
        )
        assertFalse(bgTracker.isRunning)
        // Page entered while unresumed must not accumulate dwell until ON_RESUME
        bgTracker.onPageEntered(cid = 301, charStart = 0, charEnd = 0, nowElapsedMs = 1_000L)
        val twoHoursLater = 1_000L + 2L * 3_600_000L
        assertNull(
            bgTracker.consumeFlushable(
                nowElapsedMs = twoHoursLater,
                clearCreditedRanges = false,
                preserveSubSecondRemainder = true,
                stopRunning = true,
            ),
        )
        bgTracker.onResumed(nowElapsedMs = twoHoursLater)
        bgTracker.onPaused(nowElapsedMs = twoHoursLater + 12_000L)
        assertEquals(
            FlushableReadingSession(cid = 301, durationSeconds = 12, charactersRead = 0),
            bgTracker.consumeFlushable(
                nowElapsedMs = twoHoursLater + 12_050L,
                clearCreditedRanges = true,
                stopRunning = true,
            ),
        )

        // Sub-second rapid flip on a 280-char page must be filtered as rapid flip (0 chars, <3s -> null)
        val rapidBounce = ReaderSessionDurationTracker(
            initialCid = 302,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        rapidBounce.onPageEntered(cid = 302, charStart = 0, charEnd = 280, nowElapsedMs = 0L)
        rapidBounce.onPaused(nowElapsedMs = 400L)
        assertNull(
            rapidBounce.consumeFlushable(
                nowElapsedMs = 450L,
                clearCreditedRanges = true,
                stopRunning = true,
            ),
        )

        // Short chapter-ending page (20 chars read in 1.0s -> 1,200 chars/min <= 1,500) IS credited!
        val shortEndingPage = ReaderSessionDurationTracker(
            initialCid = 305,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        shortEndingPage.onPageEntered(cid = 305, charStart = 4_000, charEnd = 4_020, nowElapsedMs = 0L)
        assertEquals(
            FlushableReadingSession(cid = 305, durationSeconds = 1, charactersRead = 20),
            shortEndingPage.consumeFlushable(
                nowElapsedMs = 1_000L,
                clearCreditedRanges = true,
                stopRunning = true,
            ),
        )

        // Sub-threshold 0-char pause preserves remainder across ON_STOP, accumulates after resume,
        // and emits once total >= 3s (e.g. admiring an illustration page)
        val subSecondZeroChars = ReaderSessionDurationTracker(
            initialCid = 303,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        subSecondZeroChars.onPaused(nowElapsedMs = 400L)
        assertNull(
            subSecondZeroChars.consumeFlushable(
                nowElapsedMs = 450L,
                clearCreditedRanges = false,
                preserveSubSecondRemainder = true,
                stopRunning = true,
            ),
        )
        subSecondZeroChars.onResumed(nowElapsedMs = 50_000L)
        assertEquals(
            FlushableReadingSession(cid = 303, durationSeconds = 3, charactersRead = 0),
            subSecondZeroChars.consumeFlushable(
                nowElapsedMs = 52_700L,
                clearCreditedRanges = true,
                stopRunning = true,
            ),
        )

        // Initial cid = 0 discards pre-load loading time when real chapter arrives
        val zeroCidTracker = ReaderSessionDurationTracker(
            initialCid = 0,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        assertNull(zeroCidTracker.onChapterChanged(nextCid = 304, nowElapsedMs = 5_000L))
        assertEquals(304, zeroCidTracker.activeCid)
        assertEquals(
            FlushableReadingSession(cid = 304, durationSeconds = 3, charactersRead = 0),
            zeroCidTracker.consumeFlushable(
                nowElapsedMs = 8_000L,
                clearCreditedRanges = true,
                stopRunning = true,
            ),
        )
    }

    @Test
    fun readerSessionDurationTracker_rapidFlippingAndSkimming_suppressesFakeHighSpeedChars() {
        // Issue #243 scenario: user rapidly flips through 20 pages (500 chars each, 500ms/page = 10s)
        // to recap an older chapter after a new update drops.
        val rapidTracker = ReaderSessionDurationTracker(
            initialCid = 401,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        var nowMs = 0L
        for (pageIdx in 0 until 20) {
            rapidTracker.onPageEntered(
                cid = 401,
                charStart = pageIdx * 500,
                charEnd = (pageIdx + 1) * 500,
                nowElapsedMs = nowMs,
            )
            nowMs += 500L
        }
        val rapidFlush = rapidTracker.consumeFlushable(
            nowElapsedMs = nowMs,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            "Rapidly flipping 20 pages in 10s must record 0 credited characters instead of 10,000",
            FlushableReadingSession(cid = 401, durationSeconds = 10, charactersRead = 0),
            rapidFlush,
        )

        // Brief skimming (3s per 600-char page across 5 pages = 15s total):
        // capped strictly at 25 chars/sec (75 chars/page -> 375 chars max = 1,500 chars/min),
        // never 3,000 chars (12,000 chars/min).
        val skimTracker = ReaderSessionDurationTracker(
            initialCid = 402,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        var skimMs = 0L
        for (pageIdx in 0 until 5) {
            skimTracker.onPageEntered(
                cid = 402,
                charStart = pageIdx * 600,
                charEnd = (pageIdx + 1) * 600,
                nowElapsedMs = skimMs,
            )
            skimMs += 3_000L
        }
        val skimFlush = skimTracker.consumeFlushable(
            nowElapsedMs = skimMs,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 402, durationSeconds = 15, charactersRead = 375),
            skimFlush,
        )
    }

    @Test
    fun readerSessionDurationTracker_reflowAndCrossChapterFlipBack_neverDoubleCountCharacters() {
        val tracker = ReaderSessionDurationTracker(
            initialCid = 501,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        // Enter [0, 500), dwell 1s (< 1.5s threshold), then typography reflow narrows page to [0, 380).
        // Overlapping reflow carries over the 1s dwell rather than dropping it as a rapid flip.
        tracker.onPageEntered(cid = 501, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        tracker.onPageEntered(cid = 501, charStart = 0, charEnd = 380, nowElapsedMs = 1_000L)
        // User reads 15s more (total 16s dwell -> credits all 380 chars), then drags font slider repeatedly
        tracker.onPageEntered(cid = 501, charStart = 0, charEnd = 340, nowElapsedMs = 16_000L)
        tracker.onPageEntered(cid = 501, charStart = 0, charEnd = 360, nowElapsedMs = 16_500L)
        tracker.onPageEntered(cid = 501, charStart = 0, charEnd = 380, nowElapsedMs = 17_000L)

        // Switch to chapter 502: chapter 501 must credit exactly 380 chars (zero phantom reflow chars!)
        val ch501Flush = tracker.onChapterChanged(nextCid = 502, nowElapsedMs = 18_000L)
        assertEquals(
            FlushableReadingSession(cid = 501, durationSeconds = 18, charactersRead = 380),
            ch501Flush,
        )

        // Read chapter 502 [0, 400) for 20s, then flip BACK to chapter 501 [0, 380) for 15s to recap
        tracker.onPageEntered(cid = 502, charStart = 0, charEnd = 400, nowElapsedMs = 18_000L)
        val ch502Flush = tracker.onChapterChanged(nextCid = 501, nowElapsedMs = 38_000L)
        assertEquals(
            FlushableReadingSession(cid = 502, durationSeconds = 20, charactersRead = 400),
            ch502Flush,
        )

        tracker.onPageEntered(cid = 501, charStart = 0, charEnd = 380, nowElapsedMs = 38_000L)
        val revisitFlush = tracker.consumeFlushable(
            nowElapsedMs = 53_000L,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            "Re-reading already credited chapter 501 range in the same session must not double-count chars",
            FlushableReadingSession(cid = 501, durationSeconds = 15, charactersRead = 0),
            revisitFlush,
        )
    }

    @Test
    fun readerSessionDurationTracker_capsUnattendedIdleDwell_andExemptsTtsAndUserActivity() {
        // 1. Unattended keep-screen-on: 2 hours stuck on one 500-char page caps at 300s (5 minutes)
        val idleTracker = ReaderSessionDurationTracker(
            initialCid = 601,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        idleTracker.onPageEntered(cid = 601, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        val idleFlush = idleTracker.consumeFlushable(
            nowElapsedMs = 2L * 3_600_000L,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 601, durationSeconds = 300, charactersRead = 500),
            idleFlush,
        )

        // 2. Active user interaction refreshes the 5-minute idle window
        val activeTracker = ReaderSessionDurationTracker(
            initialCid = 602,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        activeTracker.onPageEntered(cid = 602, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        activeTracker.onUserActivity(nowElapsedMs = 240_000L) // 4 min
        val activeFlush = activeTracker.consumeFlushable(
            nowElapsedMs = 480_000L, // +4 min = 8 min total
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 602, durationSeconds = 480, charactersRead = 500),
            activeFlush,
        )

        // 3. Active TTS playback is exempt from idle cap; after TTS stops, idle cap resumes
        val ttsTracker = ReaderSessionDurationTracker(
            initialCid = 603,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        ttsTracker.onPageEntered(cid = 603, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        ttsTracker.onTtsSpeakingChanged(isSpeaking = true, nowElapsedMs = 0L)
        // Redundant toggle is a no-op
        ttsTracker.onTtsSpeakingChanged(isSpeaking = true, nowElapsedMs = 60_000L)
        // 15 minutes of continuous TTS listening without touch
        ttsTracker.onTtsSpeakingChanged(isSpeaking = false, nowElapsedMs = 900_000L)
        // Then user falls asleep for 2 hours after TTS finishes -> capped to +300s (total 1200s)
        val ttsFlush = ttsTracker.consumeFlushable(
            nowElapsedMs = 900_000L + 2L * 3_600_000L,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 603, durationSeconds = 1_200, charactersRead = 500),
            ttsFlush,
        )

        // 4. Partial credit across ON_STOP -> ON_RESUME on the same 500-char page sums to exact 500
        val partialTracker = ReaderSessionDurationTracker(
            initialCid = 604,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        partialTracker.onPageEntered(cid = 604, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        partialTracker.onPaused(nowElapsedMs = 10_000L) // 10s * 25 = 250 chars credited
        val firstHalf = partialTracker.consumeFlushable(
            nowElapsedMs = 10_000L,
            clearCreditedRanges = false,
            preserveSubSecondRemainder = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 604, durationSeconds = 10, charactersRead = 250),
            firstHalf,
        )
        partialTracker.onResumed(nowElapsedMs = 100_000L)
        val secondHalf = partialTracker.consumeFlushable(
            nowElapsedMs = 115_000L, // +15s -> remaining 250 chars credited (never >500 total)
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 604, durationSeconds = 15, charactersRead = 250),
            secondHalf,
        )

        // 5. Stalled TTS engine on a single page with keep-screen-on caps at 2 hours (7,200s) (#246)
        val stalledTtsTracker = ReaderSessionDurationTracker(
            initialCid = 605,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        stalledTtsTracker.onPageEntered(cid = 605, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        // Sitting idle for 4 min before starting TTS gets a fresh 2-hour TTS budget upon start
        stalledTtsTracker.onTtsSpeakingChanged(isSpeaking = true, nowElapsedMs = 240_000L)
        val stalledTtsFlush = stalledTtsTracker.consumeFlushable(
            nowElapsedMs = 240_000L + 10L * 3_600_000L,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 605, durationSeconds = 7_440, charactersRead = 500),
            stalledTtsFlush,
        )

        // 6. Marathon continuous session on one chapter hard-caps at 6 hours (21,600s) so live
        // sessions can never exceed the read-time outlier drop ceiling (#246)
        val marathonTracker = ReaderSessionDurationTracker(
            initialCid = 606,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        marathonTracker.onPageEntered(cid = 606, charStart = 0, charEnd = 500, nowElapsedMs = 0L)
        marathonTracker.onTtsSpeakingChanged(isSpeaking = true, nowElapsedMs = 0L)
        var elapsed = 0L
        for (segment in 1..4) {
            elapsed += 2L * 3_600_000L // 4 x 2h = 8h with page transitions refreshing the 2h TTS cap
            marathonTracker.onPageEntered(
                cid = 606,
                charStart = segment * 500,
                charEnd = (segment + 1) * 500,
                nowElapsedMs = elapsed,
            )
        }
        val marathonFlush = marathonTracker.consumeFlushable(
            nowElapsedMs = elapsed + 3_600_000L,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(
                cid = 606,
                durationSeconds = ReaderSessionDurationTracker.MAX_SINGLE_SESSION_DURATION_SECONDS,
                charactersRead = 1_500, // 3 pages read within the 6h budget; post-cap page credited 0
            ),
            marathonFlush,
        )
    }

    @Test
    fun readerSessionDurationTracker_chapterRangeCache_evictsOldestBeyondLruLimitWithoutCrashing() {
        val tracker = ReaderSessionDurationTracker(
            initialCid = 1,
            initiallyResumed = true,
            initialElapsedMs = 0L,
        )
        var nowMs = 0L
        for (cid in 1..40) {
            if (cid > 1) {
                tracker.onChapterChanged(nextCid = cid, nowElapsedMs = nowMs)
            }
            tracker.onPageEntered(cid = cid, charStart = 0, charEnd = 100, nowElapsedMs = nowMs)
            nowMs += 5_000L
        }
        val finalFlush = tracker.consumeFlushable(
            nowElapsedMs = nowMs,
            clearCreditedRanges = true,
            stopRunning = true,
        )
        assertEquals(
            FlushableReadingSession(cid = 40, durationSeconds = 5, charactersRead = 100),
            finalFlush,
        )
    }

    @Test
    fun unifiedReaderScreen_rapidFlippingAcrossPages_recordsZeroInflatedCharacters() {
        runBlocking {
            seedDualColumnChapter(aid = 2604, vid = 964, cid = 9641, novelTitle = "快翻过滤集成测试")
        }
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        var fakeElapsedMs = 1_000L
        var showReader by mutableStateOf(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    if (showReader) {
                        UnifiedReaderScreen(
                            launchRequest = ReaderLaunchRequest(
                                aid = 2604,
                                vid = 964,
                                cid = 9641,
                                novelTitle = "快翻过滤集成测试",
                                volumeTitle = "第一卷",
                                chapterTitle = "第一章 双栏序幕",
                            ),
                            database = database,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepository,
                            preferences = Wenku8UserPreferences(
                                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            ),
                            onReaderTypographyChanged = { _, _, _, _ -> },
                            onNavigateBack = {},
                            lineBreaker = DeterministicCellLineBreaker,
                            monotonicClockElapsedMs = { fakeElapsedMs },
                            localEpochDayProvider = { 20_504L },
                            ioDispatcher = Dispatchers.Main.immediate,
                            computeDispatcher = Dispatchers.Main.immediate,
                        )
                    }
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty() &&
                runBlocking { database.readingProgressDao().getProgressForNovel(2604)?.cid == 9641 }
        }

        // Rapidly flip forward 8 pages at 500ms/page (4 seconds total) — simulating Issue #243 recap flip
        repeat(8) {
            fakeElapsedMs += 500L
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
                click(Offset(width * 0.9f, height * 0.5f))
            }
            composeTestRule.waitForIdle()
        }
        fakeElapsedMs += 400L
        composeTestRule.runOnIdle { showReader = false }
        composeTestRule.waitForIdle()

        val sessions = runBlocking { database.readingSessionDao().getAllSessions() }
        assertEquals(1, sessions.size)
        assertEquals(4, sessions[0].durationSeconds)
        assertEquals(
            "Rapidly flipping pages (<1.5s/page) must credit 0 characters instead of inflating count",
            0,
            sessions[0].charactersRead,
        )
    }

    @Test
    fun unifiedReaderScreen_backgroundingExcludesBackgroundHoursAndFlushesForegroundOnStop() {
        runBlocking {
            seedDualColumnChapter(aid = 2601, vid = 961, cid = 9611, novelTitle = "后台时长隔离测试")
        }
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        var fakeElapsedMs = 10_000L
        var fakeLocalEpochDay = 20_500L
        var showReader by mutableStateOf(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    if (showReader) {
                        UnifiedReaderScreen(
                            launchRequest = ReaderLaunchRequest(
                                aid = 2601,
                                vid = 961,
                                cid = 9611,
                                novelTitle = "后台时长隔离测试",
                                volumeTitle = "第一卷",
                                chapterTitle = "第一章 双栏序幕",
                            ),
                            database = database,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepository,
                            preferences = Wenku8UserPreferences(
                                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            ),
                            onReaderTypographyChanged = { _, _, _, _ -> },
                            onNavigateBack = {},
                            lineBreaker = DeterministicCellLineBreaker,
                            monotonicClockElapsedMs = { fakeElapsedMs },
                            localEpochDayProvider = { fakeLocalEpochDay },
                            ioDispatcher = Dispatchers.Main.immediate,
                            computeDispatcher = Dispatchers.Main.immediate,
                        )
                    }
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty() &&
                runBlocking { database.readingProgressDao().getProgressForNovel(2601)?.cid == 9611 }
        }

        // 1. Read 45s in foreground, then put app in background (ON_PAUSE -> ON_STOP)
        fakeElapsedMs += 45_000L
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_PAUSE)
            fakeElapsedMs += 200L
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()

        val sessionsAfterStop = runBlocking { database.readingSessionDao().getAllSessions() }
        assertEquals("ON_STOP must persist foreground reading before process can be killed", 1, sessionsAfterStop.size)
        assertEquals(2601, sessionsAfterStop[0].aid)
        assertEquals(9611, sessionsAfterStop[0].cid)
        assertEquals(20_500L, sessionsAfterStop[0].dateEpochDay)
        assertEquals(45, sessionsAfterStop[0].durationSeconds)
        assertTrue("Expected visited first page characters > 0", sessionsAfterStop[0].charactersRead > 0)
        val firstPageChars = sessionsAfterStop[0].charactersRead

        // 2. App stays in background for 6 hours (including overnight date rollover to 20_501)
        fakeElapsedMs += 6L * 3_600_000L
        fakeLocalEpochDay = 20_501L
        composeTestRule.waitForIdle()
        assertEquals(1, runBlocking { database.readingSessionDao().getAllSessions() }.size)

        // 3. Return to foreground (ON_START -> ON_RESUME), stay 10s on page 0, flip to page 1 and
        //    read 20s, then flip back to page 0 for 5s and exit
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_START)
            fakeElapsedMs += 500L
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()

        fakeElapsedMs += 10_000L
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.9f, height * 0.5f))
        }
        composeTestRule.waitForIdle()
        // Actually dwell 20s reading page 1 before flipping back to page 0
        fakeElapsedMs += 20_000L
        // Flip back to page 0 briefly to prove page 0 characters are NOT double-counted across ON_STOP
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.1f, height * 0.5f))
        }
        composeTestRule.waitForIdle()

        fakeElapsedMs += 5_000L
        composeTestRule.runOnIdle { showReader = false }
        composeTestRule.waitForIdle()

        val allSessions = runBlocking { database.readingSessionDao().getAllSessions() }
        assertEquals(2, allSessions.size)
        assertEquals(45, allSessions[0].durationSeconds)
        assertEquals(35, allSessions[1].durationSeconds)
        assertEquals(20_501L, allSessions[1].dateEpochDay)
        assertEquals(
            "Total duration must strictly equal foreground time (45 + 35 = 80s), excluding 6h background",
            80,
            allSessions.sumOf { it.durationSeconds },
        )
        assertTrue(
            "Second session should record newly read page 1 chars without recounting page 0",
            allSessions[1].charactersRead in 1 until (firstPageChars * 2),
        )
    }

    @Test
    fun unifiedReaderScreen_disposedWhileBackgrounded_doesNotRecordBackgroundDurationOrDuplicateRow() {
        runBlocking {
            seedDualColumnChapter(aid = 2602, vid = 962, cid = 9621, novelTitle = "后台销毁去重测试")
        }
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.RESUMED)
        var fakeElapsedMs = 5_000L
        var showReader by mutableStateOf(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    if (showReader) {
                        UnifiedReaderScreen(
                            launchRequest = ReaderLaunchRequest(
                                aid = 2602,
                                vid = 962,
                                cid = 9621,
                                novelTitle = "后台销毁去重测试",
                                volumeTitle = "第一卷",
                                chapterTitle = "第一章 双栏序幕",
                            ),
                            database = database,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepository,
                            preferences = Wenku8UserPreferences(
                                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            ),
                            onReaderTypographyChanged = { _, _, _, _ -> },
                            onNavigateBack = {},
                            lineBreaker = DeterministicCellLineBreaker,
                            monotonicClockElapsedMs = { fakeElapsedMs },
                            localEpochDayProvider = { 20_502L },
                            ioDispatcher = Dispatchers.Main.immediate,
                            computeDispatcher = Dispatchers.Main.immediate,
                        )
                    }
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
        }

        // Read 30s, background the app (flushes 30s on ON_STOP)
        fakeElapsedMs += 30_000L
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_STOP)
        }
        composeTestRule.waitForIdle()

        // 10 hours later while STILL in background, Activity/composition is destroyed
        fakeElapsedMs += 10L * 3_600_000L
        composeTestRule.runOnIdle { showReader = false }
        composeTestRule.waitForIdle()

        val sessions = runBlocking { database.readingSessionDao().getAllSessions() }
        assertEquals("Disposing while backgrounded must not insert background duration or a duplicate row", 1, sessions.size)
        assertEquals(30, sessions[0].durationSeconds)
    }

    @Test
    fun unifiedReaderScreen_composedWhileNotResumed_ignoresUnresumedTimeUntilOnResume() {
        runBlocking {
            seedDualColumnChapter(aid = 2603, vid = 963, cid = 9631, novelTitle = "后台重建不误计时测试")
        }
        // Emulate Activity recreated while in background (CREATED/STARTED, not RESUMED)
        val lifecycleOwner = ControlledLifecycleOwner(Lifecycle.State.STARTED)
        var fakeElapsedMs = 2_000L
        var showReader by mutableStateOf(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    if (showReader) {
                        UnifiedReaderScreen(
                            launchRequest = ReaderLaunchRequest(
                                aid = 2603,
                                vid = 963,
                                cid = 9631,
                                novelTitle = "后台重建不误计时测试",
                                volumeTitle = "第一卷",
                                chapterTitle = "第一章 双栏序幕",
                            ),
                            database = database,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepository,
                            preferences = Wenku8UserPreferences(
                                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            ),
                            onReaderTypographyChanged = { _, _, _, _ -> },
                            onNavigateBack = {},
                            lineBreaker = DeterministicCellLineBreaker,
                            monotonicClockElapsedMs = { fakeElapsedMs },
                            localEpochDayProvider = { 20_503L },
                            ioDispatcher = Dispatchers.Main.immediate,
                            computeDispatcher = Dispatchers.Main.immediate,
                        )
                    }
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
        }

        // 4 hours pass before Activity reaches RESUMED
        fakeElapsedMs += 4L * 3_600_000L
        composeTestRule.runOnIdle {
            lifecycleOwner.handleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()

        // User actually reads for 25s, then exits
        fakeElapsedMs += 25_000L
        composeTestRule.runOnIdle { showReader = false }
        composeTestRule.waitForIdle()

        val sessions = runBlocking { database.readingSessionDao().getAllSessions() }
        assertEquals(1, sessions.size)
        assertEquals(
            "4 hours before ON_RESUME must not be counted; only the 25s after ON_RESUME should be recorded",
            25,
            sessions[0].durationSeconds,
        )
    }

    @Test
    fun readerCaptionTextStyle_overridesBodyLargeLineHeight_andEdgeReserveScalesWithFontScale() {
        val bodyLarge = Wenku8TypographyAndShapes.EditorialTypography.bodyLarge
        assertEquals(26.sp, bodyLarge.lineHeight)

        val captionStyle = resolveReaderCaptionTextStyle(bodyLarge)
        assertEquals(READER_CAPTION_FONT_SIZE, captionStyle.fontSize)
        assertEquals(READER_CAPTION_LINE_HEIGHT, captionStyle.lineHeight)
        assertEquals(FontWeight.Normal, captionStyle.fontWeight)
        assertEquals(
            LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
                mode = LineHeightStyle.Mode.Minimum,
            ),
            captionStyle.lineHeightStyle,
        )

        val normalDensity = Density(density = 3f, fontScale = 1.0f)
        val normalReservePx = resolveReaderCaptionEdgeReservePx(normalDensity)
        assertEquals(
            "1.0x fontScale caption reserve should equal ~25.05dp (~75.15px at 3x density)",
            75.15f,
            normalReservePx,
            0.5f,
        )

        val largeFontDensity = Density(density = 3f, fontScale = 1.5f)
        val largeFontReservePx = resolveReaderCaptionEdgeReservePx(largeFontDensity)
        assertTrue(
            "1.5x fontScale caption reserve ($largeFontReservePx) must grow above 1.0x ($normalReservePx)",
            largeFontReservePx > normalReservePx + 20f,
        )
    }

    @Test
    fun pagedReaderCaptions_useCompactHeightInsideExpressiveTheme_withoutBodyLargeBloat() {
        seedTwoChapterNovel()
        var testFontScale by mutableStateOf(1.0f)
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = testFontScale),
            ) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 701,
                            cid = 7011,
                            novelTitle = "信息栏高度回归测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序幕",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            readerColumnMode = ReaderColumnMode.SINGLE,
                            readerPageEdgeDistanceDp = 0,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        val viewportBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
            .getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION)
            .getUnclippedBoundsInRoot()
        val footerBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION)
            .getUnclippedBoundsInRoot()
        val clockBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL)
            .getUnclippedBoundsInRoot()

        val headerHeightDp = (headerBounds.bottom - headerBounds.top).value
        val footerHeightDp = (footerBounds.bottom - footerBounds.top).value
        val clockHeightDp = (clockBounds.bottom - clockBounds.top).value
        val bottomGapBelowClockDp = (viewportBounds.bottom - clockBounds.bottom).value
        val expectedReserveDp = with(Density(density = 1f, fontScale = 1.0f)) {
            resolveReaderCaptionEdgeReservePx(this).toDp().value
        }

        assertTrue(
            "Header caption height (${headerHeightDp}dp) must fit within compact reserve (${expectedReserveDp}dp, not bodyLarge 38dp)",
            headerHeightDp <= expectedReserveDp + 1f,
        )
        assertTrue(
            "Footer caption height (${footerHeightDp}dp) must fit within compact reserve (${expectedReserveDp}dp, not bodyLarge 38dp)",
            footerHeightDp <= expectedReserveDp + 1f,
        )
        assertTrue(
            "Clock text height must not inherit bodyLarge 26sp lineHeight; got ${clockHeightDp}dp",
            clockHeightDp <= 18f,
        )
        assertTrue(
            "Clock text must sit near the bottom edge (<= 6dp, not ~14dp); got ${bottomGapBelowClockDp}dp",
            bottomGapBelowClockDp <= 6.5f,
        )

        // Verify caption height stays within reserved edge height at 1.5x system font scale too.
        composeTestRule.runOnIdle { testFontScale = 1.5f }
        composeTestRule.waitForIdle()
        val scaledReserveDp = with(Density(density = 1f, fontScale = 1.5f)) {
            resolveReaderCaptionEdgeReservePx(this).toDp().value
        }
        val scaledHeaderBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION)
            .getUnclippedBoundsInRoot()
        val scaledFooterBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Scaled header height (${(scaledHeaderBounds.bottom - scaledHeaderBounds.top).value}dp) " +
                "must fit within reserved edge (${scaledReserveDp}dp)",
            (scaledHeaderBounds.bottom - scaledHeaderBounds.top).value <= scaledReserveDp + 1f,
        )
        assertTrue(
            "Scaled footer height (${(scaledFooterBounds.bottom - scaledFooterBounds.top).value}dp) " +
                "must fit within reserved edge (${scaledReserveDp}dp)",
            (scaledFooterBounds.bottom - scaledFooterBounds.top).value <= scaledReserveDp + 1f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h640dp")
    fun dualColumnAndContinuousScrollCaptions_useCompactHeightInsideExpressiveTheme() {
        seedTwoChapterNovel()
        var pageTurnMode by mutableStateOf(ReaderPageTurnMode.COVER_SLIDE)
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 701,
                        cid = 7011,
                        novelTitle = "双栏与卷轴信息栏高度测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序幕",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(
                        readerPageTurnMode = pageTurnMode,
                        readerColumnMode = ReaderColumnMode.DUAL,
                        readerPageEdgeDistanceDp = 0,
                    ),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        val expectedReserveDp = with(Density(density = 1f, fontScale = 1.0f)) {
            resolveReaderCaptionEdgeReservePx(this).toDp().value
        }

        // 1. Dual-column spread captions
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.DUAL_COLUMN_SPINE_DIVIDER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val dualHeader = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION)
            .getUnclippedBoundsInRoot()
        val dualFooter = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION)
            .getUnclippedBoundsInRoot()
        val dualClock = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Dual-column header caption must fit within compact reserve (${expectedReserveDp}dp); got ${(dualHeader.bottom - dualHeader.top).value}dp",
            (dualHeader.bottom - dualHeader.top).value <= expectedReserveDp + 1f,
        )
        assertTrue(
            "Dual-column footer caption must fit within compact reserve (${expectedReserveDp}dp); got ${(dualFooter.bottom - dualFooter.top).value}dp",
            (dualFooter.bottom - dualFooter.top).value <= expectedReserveDp + 1f,
        )
        assertTrue(
            "Dual-column clock text must not inherit 26sp lineHeight; got ${(dualClock.bottom - dualClock.top).value}dp",
            (dualClock.bottom - dualClock.top).value <= 18f,
        )

        // 2. Continuous-scroll omits persistent header/footer banners completely (#291) while dual-column stays untouched.
        composeTestRule.runOnIdle { pageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL }
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertCountEquals(0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun largeRoundedCorners_portraitSingleColumnAndContinuousScroll_indentCaptionsHorizontallyWithoutVerticalLoss() {
        seedTwoChapterNovel()
        var pageTurnMode by mutableStateOf(ReaderPageTurnMode.COVER_SLIDE)
        composeTestRule.setContent {
            val density = LocalDensity.current
            val largeCornerPx = with(density) { 44.dp.toPx() }
            CompositionLocalProvider(
                LocalReaderDisplayCornerRadiiOverride provides ReaderDisplayCornerRadiiPx(
                    topLeftPx = largeCornerPx,
                    topRightPx = largeCornerPx,
                    bottomLeftPx = largeCornerPx,
                    bottomRightPx = largeCornerPx,
                ),
            ) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 701,
                            cid = 7011,
                            novelTitle = "大R角竖屏避让测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序幕",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = pageTurnMode,
                            readerColumnMode = ReaderColumnMode.SINGLE,
                            readerPageEdgeDistanceDp = 0,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        // 1. Single-column paged mode
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        val viewport = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).getUnclippedBoundsInRoot()
        val headerTitle = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        val footerProgress = composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL).getUnclippedBoundsInRoot()
        val clock = composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).getUnclippedBoundsInRoot()

        val progressStartInsetDp = (footerProgress.left - viewport.left).value
        val clockEndInsetDp = (viewport.right - clock.right).value
        val headerStartInsetDp = (headerTitle.left - viewport.left).value
        val bottomGapBelowClockDp = (viewport.bottom - clock.bottom).value

        assertTrue(
            "Large-R portrait footer progress must indent past 44dp corner arc (> 30dp); got ${progressStartInsetDp}dp",
            progressStartInsetDp > 30f,
        )
        assertTrue(
            "Large-R portrait footer clock must indent past 44dp corner arc (> 30dp); got ${clockEndInsetDp}dp",
            clockEndInsetDp > 30f,
        )
        assertTrue(
            "Without a top cutout, header title must also clear the 44dp top-left corner (> 30dp); got ${headerStartInsetDp}dp",
            headerStartInsetDp > 30f,
        )
        assertTrue(
            "Option A must keep compact #233 bottom gap (<= 6.5dp) without vertical loss; got ${bottomGapBelowClockDp}dp",
            bottomGapBelowClockDp <= 6.5f,
        )

        // 2. Continuous-scroll mode: omits running captions (#291) and frames initial chapter start
        //    below the 44dp top corner arc via edge-to-edge LazyColumn contentPadding.
        composeTestRule.runOnIdle { pageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL }
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertCountEquals(0)

        val scrollListBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
            .getUnclippedBoundsInRoot()
        assertEquals(viewport.top.value, scrollListBounds.top.value, 1.5f)
        assertEquals(viewport.bottom.value, scrollListBounds.bottom.value, 1.5f)

        val firstBlockBounds = composeTestRule
            .onNodeWithText("第一卷 第一章 序章", substring = true)
            .getUnclippedBoundsInRoot()
        assertTrue(
            "Without a top cutout on R=44dp display (pageEdge=0), initial continuous-scroll content must rest below the 44dp corner arc (>= 44dp); got ${(firstBlockBounds.top - viewport.top).value}dp",
            (firstBlockBounds.top - viewport.top).value >= 44f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w840dp-h390dp")
    fun largeRoundedCorners_dualColumnWithLandscapeCutout_indentsUnprotectedEdgeWithoutDoublePaddingCutoutSide() {
        val chapter = OrderedChapterWithVolume(
            aid = 1587,
            vid = 701,
            cid = 7011,
            volumeOrder = 0,
            chapterOrder = 0,
            volumeTitle = "第一卷",
            chapterTitle = "第一章 横屏双栏避让",
            isIllustrationChapter = false,
        )
        val rawBody = buildString {
            appendLine("第一卷 第一章 横屏双栏避让")
            repeat(30) { idx ->
                appendLine("　　这是横屏双栏圆角避让测试的第${idx + 1}段正文内容，用来确保双栏两页都能完整排版。")
            }
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = rawBody,
            aid = chapter.aid,
            vid = chapter.vid,
            cid = chapter.cid,
            volumeTitle = chapter.volumeTitle,
            chapterTitle = chapter.chapterTitle,
        )
        val config = ReaderLayoutConfig(
            viewportWidthPx = 800,
            viewportHeightPx = 390,
            fontSizePx = 18f,
            lineDistancePx = 8f,
            paragraphDistancePx = 10f,
            pageEdgeDistancePx = 12f,
            headerReservePx = 26f,
            footerReservePx = 26f,
            columnCount = 2,
            columnGapPx = 32f,
        )
        val layout = StaticLayoutPaginator(DeterministicCellLineBreaker).paginate(ast, config)
        val snapshot = ReaderWindowSnapshot(
            aid = chapter.aid,
            orderedToc = listOf(chapter),
            currentTocIndex = 0,
            currentSlot = ChapterWindowSlot.Loaded(chapter = chapter, layout = layout),
            layoutConfig = config,
            activeVirtualPageIndex = 0,
        )
        val palette = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            isEinkMode = false,
            customBackgroundPath = "",
            customFontPath = "",
        )
        val leftLandscapeCutout = 40.dp

        composeTestRule.setContent {
            val density = LocalDensity.current
            val cornerPx = with(density) { 44.dp.toPx() }
            val leftCutoutPx = with(density) { leftLandscapeCutout.toPx() }
            val captionGeometry = resolveReaderCaptionGeometry(
                density = density,
                cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                    topLeftPx = cornerPx,
                    topRightPx = cornerPx,
                    bottomLeftPx = cornerPx,
                    bottomRightPx = cornerPx,
                ),
                outerSafeInsetsPx = ReaderOuterSafeInsetsPx(leftPx = leftCutoutPx),
                viewportWidthPx = with(density) { (840.dp - leftLandscapeCutout).toPx().toInt() },
                viewportHeightPx = with(density) { 390.dp.toPx().toInt() },
            )
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val pagerState = rememberPagerState(initialPage = 0) { snapshot.totalVirtualPages.coerceAtLeast(1) }
                ReaderViewportHost(
                    pageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                    snapshot = snapshot,
                    pagerState = pagerState,
                    palette = palette,
                    fontSizeSp = 18,
                    lineDistanceDp = 8,
                    paragraphDistanceDp = 10,
                    pageEdgeDistanceDp = 12,
                    contentSafeInsets = WindowInsets(left = leftLandscapeCutout),
                    captionGeometry = captionGeometry,
                    isDualColumnSpread = true,
                    novelTitle = "双栏大R角测试",
                    onTapZoneAction = {},
                    onIllustrationClicked = { _, _ -> },
                    onContinuousScrollAnchorChanged = { _, _ -> },
                    onRequestNextChapterInContinuousMode = {},
                    onRequestPrevChapterInContinuousMode = {},
                    onRetryFailedSlot = {},
                    onOpenNetworkDiagnostics = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        val viewport = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).getUnclippedBoundsInRoot()
        val pageCanvas = composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").getUnclippedBoundsInRoot()
        val leftHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        val rightHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_END_LABEL).getUnclippedBoundsInRoot()
        val leftFooter = composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL).getUnclippedBoundsInRoot()
        val rightClock = composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).getUnclippedBoundsInRoot()

        // Left side is already shifted 40dp by landscape camera cutout -> inside the canvas, padding stays at base 16dp (no double padding!).
        assertEquals(16f, (leftHeader.left - pageCanvas.left).value, 1.5f)
        assertEquals(16f, (leftFooter.left - pageCanvas.left).value, 1.5f)

        // Right side has 0 cutout -> BOTH top-right header AND bottom-right clock indent past the 44dp rounded corner (> 30dp)!
        assertTrue(
            "Dual-column top-right header must indent past 44dp corner (> 30dp); got ${(viewport.right - rightHeader.right).value}dp",
            (viewport.right - rightHeader.right).value > 30f,
        )
        assertTrue(
            "Dual-column bottom-right clock must indent past 44dp corner (> 30dp); got ${(viewport.right - rightClock.right).value}dp",
            (viewport.right - rightClock.right).value > 30f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun negativeHeaderVerticalInset_liftsHeaderIntoTopCutoutBandAndReEngagesCornerAvoidanceAcrossAllReaderModes() {
        val chapter = OrderedChapterWithVolume(
            aid = 1587,
            vid = 701,
            cid = 7012,
            volumeOrder = 0,
            chapterOrder = 0,
            volumeTitle = "第一卷",
            chapterTitle = "第一章 挖孔区页眉上移",
            isIllustrationChapter = false,
        )
        val rawBody = buildString {
            appendLine("第一卷 第一章 挖孔区页眉上移")
            repeat(30) { idx ->
                appendLine("　　这是顶部挖孔屏负值上移测试的第${idx + 1}段正文内容，正文必须严格留在挖孔之下。")
            }
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = rawBody,
            aid = chapter.aid,
            vid = chapter.vid,
            cid = chapter.cid,
            volumeTitle = chapter.volumeTitle,
            chapterTitle = chapter.chapterTitle,
        )
        val singleConfig = ReaderLayoutConfig(
            viewportWidthPx = 412,
            viewportHeightPx = 875,
            fontSizePx = 18f,
            lineDistancePx = 8f,
            paragraphDistancePx = 10f,
            pageEdgeDistancePx = 12f,
            headerReservePx = 26f,
            footerReservePx = 26f,
            columnCount = 1,
        )
        val dualConfig = singleConfig.copy(columnCount = 2, columnGapPx = 24f)
        val singleSnapshot = ReaderWindowSnapshot(
            aid = chapter.aid,
            orderedToc = listOf(chapter),
            currentTocIndex = 0,
            currentSlot = ChapterWindowSlot.Loaded(
                chapter = chapter,
                layout = StaticLayoutPaginator(DeterministicCellLineBreaker).paginate(ast, singleConfig),
            ),
            layoutConfig = singleConfig,
            activeVirtualPageIndex = 0,
        )
        val dualSnapshot = ReaderWindowSnapshot(
            aid = chapter.aid,
            orderedToc = listOf(chapter),
            currentTocIndex = 0,
            currentSlot = ChapterWindowSlot.Loaded(
                chapter = chapter,
                layout = StaticLayoutPaginator(DeterministicCellLineBreaker).paginate(ast, dualConfig),
            ),
            layoutConfig = dualConfig,
            activeVirtualPageIndex = 0,
        )
        val palette = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            isEinkMode = false,
            customBackgroundPath = "",
            customFontPath = "",
        )
        val topPunchHoleCutout = 40.dp
        var pageTurnMode by mutableStateOf(ReaderPageTurnMode.COVER_SLIDE)
        var dualColumn by mutableStateOf(false)
        var headerVerticalInsetDp by mutableStateOf(0)
        var calibrationTarget by mutableStateOf<ReaderCaptionCalibrationTarget?>(null)

        composeTestRule.setContent {
            val density = LocalDensity.current
            val cornerPx = with(density) { 44.dp.toPx() }
            val topCutoutPx = with(density) { topPunchHoleCutout.toPx() }
            val captionGeometry = resolveReaderCaptionGeometry(
                density = density,
                cornerRadiiPx = ReaderDisplayCornerRadiiPx(
                    topLeftPx = cornerPx,
                    topRightPx = cornerPx,
                    bottomLeftPx = cornerPx,
                    bottomRightPx = cornerPx,
                ),
                outerSafeInsetsPx = ReaderOuterSafeInsetsPx(topPx = topCutoutPx),
                maxHeaderTopCutoutLiftPx = topCutoutPx,
                viewportWidthPx = with(density) { 412.dp.toPx().toInt() },
                viewportHeightPx = with(density) { (915.dp - topPunchHoleCutout).toPx().toInt() },
                captionLayout = ReaderCaptionLayoutConfig(
                    autoAvoidCorners = true,
                    headerVerticalInsetDp = headerVerticalInsetDp,
                ),
            )
            val activeSnapshot = if (dualColumn) dualSnapshot else singleSnapshot
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val pagerState = rememberPagerState(initialPage = 0) { activeSnapshot.totalVirtualPages.coerceAtLeast(1) }
                ReaderViewportHost(
                    pageTurnMode = pageTurnMode,
                    snapshot = activeSnapshot,
                    pagerState = pagerState,
                    palette = palette,
                    fontSizeSp = 18,
                    lineDistanceDp = 8,
                    paragraphDistanceDp = 10,
                    pageEdgeDistanceDp = 12,
                    contentSafeInsets = WindowInsets(top = topPunchHoleCutout),
                    captionGeometry = captionGeometry,
                    activeCaptionCalibrationTarget = calibrationTarget,
                    isDualColumnSpread = dualColumn,
                    novelTitle = "挖孔上移验证",
                    onTapZoneAction = {},
                    onIllustrationClicked = { _, _ -> },
                    onContinuousScrollAnchorChanged = { _, _ -> },
                    onRequestNextChapterInContinuousMode = {},
                    onRequestPrevChapterInContinuousMode = {},
                    onRetryFailedSlot = {},
                    onOpenNetworkDiagnostics = {},
                )
            }
        }

        // 0. Baseline (`0 dp`): header sits below the 40dp top cutout -> already below 44dp top corner arc (base 16dp)
        composeTestRule.waitForIdle()
        val viewport = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).getUnclippedBoundsInRoot()
        val baselineHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val baselineTitle = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        assertEquals(40f, (baselineHeader.top - viewport.top).value, 1.5f)
        assertEquals(16f, (baselineTitle.left - viewport.left).value, 1.5f)

        // 1. Single-column paged with `-36 dp`: header lifts UP into the 40dp cutout band (~4dp from top,
        //    so text sits at y=8dp where 44dp circular chord + 6dp buffer = ~25dp > 16dp baseline), and at
        //    full lift `-40 dp` (y=4dp) Option A auto-indents past 30dp!
        composeTestRule.runOnIdle { headerVerticalInsetDp = -36 }
        composeTestRule.waitForIdle()
        val liftedSingleHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val liftedSingleTitle = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        val singleCanvas = composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").getUnclippedBoundsInRoot()
        assertEquals(4f, (liftedSingleHeader.top - viewport.top).value, 1.5f)
        assertEquals(40f, (singleCanvas.top - viewport.top).value, 1.5f)
        assertTrue(
            "Single-column -36dp lifted header must re-engage 44dp top-left corner avoidance (> 23dp vs 16dp baseline); got ${(liftedSingleTitle.left - viewport.left).value}dp",
            (liftedSingleTitle.left - viewport.left).value > 23f,
        )

        // Full lift (`-40 dp` -> header top at 0dp, text at y=4dp -> indent > 30dp across all 3 reader modes!)
        composeTestRule.runOnIdle { headerVerticalInsetDp = -40 }
        composeTestRule.waitForIdle()
        val fullLiftSingleHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val fullLiftSingleTitle = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        assertEquals(0f, (fullLiftSingleHeader.top - viewport.top).value, 1.5f)
        assertTrue(
            "Single-column full-lift header must indent past 44dp top-left corner (> 30dp); got ${(fullLiftSingleTitle.left - viewport.left).value}dp",
            (fullLiftSingleTitle.left - viewport.left).value > 30f,
        )

        // 2. Dual-column paged with `-40 dp`: lifted header sits at top of cutout band and BOTH top corners auto-indent (> 30dp)!
        composeTestRule.runOnIdle { dualColumn = true }
        composeTestRule.waitForIdle()
        val liftedDualHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val liftedDualLeft = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        val liftedDualRight = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_END_LABEL).getUnclippedBoundsInRoot()
        assertEquals(0f, (liftedDualHeader.top - viewport.top).value, 1.5f)
        assertTrue(
            "Dual-column lifted left header must clear 44dp top-left corner (> 30dp); got ${(liftedDualLeft.left - viewport.left).value}dp",
            (liftedDualLeft.left - viewport.left).value > 30f,
        )
        assertTrue(
            "Dual-column lifted right header must clear 44dp top-right corner (> 30dp); got ${(viewport.right - liftedDualRight.right).value}dp",
            (viewport.right - liftedDualRight.right).value > 30f,
        )

        // 3. Continuous-scroll (#291): normal reading spans edge-to-edge (0dp top, including 40dp cutout) with
        //    no persistent header banner; enabling Caption Calibration temporarily mounts the transparent lifted
        //    header preview clearing the 44dp top-left corner!
        composeTestRule.runOnIdle {
            dualColumn = false
            pageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)
        val scrollListBounds = composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).getUnclippedBoundsInRoot()
        assertEquals(
            "Continuous-scroll LazyColumn must span full edge-to-edge height including the 40dp top cutout",
            0f,
            (scrollListBounds.top - viewport.top).value,
            1.5f,
        )

        composeTestRule.runOnIdle {
            calibrationTarget = ReaderCaptionCalibrationTarget.HEADER
        }
        composeTestRule.waitForIdle()
        val liftedScrollHeader = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val liftedScrollTitle = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).getUnclippedBoundsInRoot()
        assertEquals(0f, (liftedScrollHeader.top - viewport.top).value, 1.5f)
        assertTrue(
            "Continuous-scroll calibration lifted header must clear 44dp top-left corner (> 30dp); got ${(liftedScrollTitle.left - viewport.left).value}dp",
            (liftedScrollTitle.left - viewport.left).value > 30f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun captionCalibrationCard_withActiveTopCutout_capsSliderMinToCutoutHeightAndShowsNegativeRangeCues() {
        var config by mutableStateOf(ReaderCaptionLayoutConfig.Default)
        var target by mutableStateOf(ReaderCaptionCalibrationTarget.FOOTER)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReaderCaptionCalibrationCard(
                    config = config,
                    activeTarget = target,
                    onSelectTarget = { target = it },
                    hasDetectedRoundedCorners = true,
                    isCornerApiSupported = true,
                    maxHeaderCutoutLiftDp = 36,
                    maxHeightDp = 560.dp,
                    onConfigChanged = { config = it },
                    onCommitChanges = {},
                    onResetDefaults = { config = ReaderCaptionLayoutConfig.Default },
                    onDone = {},
                )
            }
        }

        // Footer tab: SecondaryTabRow is displayed, vertical slider stays 0..24dp, '-' disabled at 0, no modified dots yet.
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_TAB_ROW).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_FOOTER_CHIP).assertIsSelected()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_TARGET_FOOTER_MODIFIED_DOT, useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_MODIFIED_DOT, useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_HEADER_NEGATIVE_HINT).assertCountEquals(0)
        composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_dec").assertIsNotEnabled()
        val footerVerticalRange = composeTestRule
            .onNodeWithTag(ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET)
            .fetchSemanticsNode()
            .config[SemanticsProperties.ProgressBarRangeInfo]
            .range
        assertEquals(0f..24f, footerVerticalRange)

        // Header tab: dynamic negative floor matches active 36dp top cutout, explicit range cues appear, '-' enabled at 0!
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_HEADER_NEGATIVE_HINT).assertIsDisplayed()
        composeTestRule.onNodeWithText("-36 dp（进挖孔）").assertIsDisplayed()
        composeTestRule.onNodeWithText("支持负值：可上移至顶部挖孔区（最多 -36 dp），正文仍避让摄像头").assertIsDisplayed()
        composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_dec").assertIsEnabled()

        val headerVerticalRange = composeTestRule
            .onNodeWithTag(ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET)
            .fetchSemanticsNode()
            .config[SemanticsProperties.ProgressBarRangeInfo]
            .range
        assertEquals(-36f..24f, headerVerticalRange)

        // Stepping '-' from 0 dp enters negative range cleanly with signed label (never '+-'), shows header dot, and enables Reset!
        repeat(12) {
            composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_dec").performClick()
        }
        composeTestRule.waitForIdle()
        assertEquals(-12, config.headerVerticalInsetDp)
        composeTestRule.onNodeWithText("距顶边留白 (-12 dp)").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_MODIFIED_DOT, useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_TARGET_FOOTER_MODIFIED_DOT, useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_RESET_BUTTON).assertIsEnabled()

        // Switching back to Footer tab preserves the Header modified-dot badge so users remember the other edge was customized.
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_FOOTER_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_MODIFIED_DOT, useUnmergedTree = true).assertIsDisplayed()

        // Reset returns cleanly to defaults and clears the modified-dot badge.
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_RESET_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReaderCaptionLayoutConfig.Default, config)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_MODIFIED_DOT, useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_CHIP).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("距顶边留白 (0 dp)").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun captionCalibrationCard_opensCenteredWithoutCoveringHeaderOrFooter_updatesLiveBoundsAndResets() {
        seedTwoChapterNovel()
        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                readerColumnMode = ReaderColumnMode.SINGLE,
                readerPageEdgeDistanceDp = 0,
            ),
        )
        val emittedCaptionLayouts = mutableListOf<ReaderCaptionLayoutConfig>()

        composeTestRule.setContent {
            val density = LocalDensity.current
            val largeCornerPx = with(density) { 44.dp.toPx() }
            CompositionLocalProvider(
                LocalReaderDisplayCornerRadiiOverride provides ReaderDisplayCornerRadiiPx(
                    topLeftPx = largeCornerPx,
                    topRightPx = largeCornerPx,
                    bottomLeftPx = largeCornerPx,
                    bottomRightPx = largeCornerPx,
                ),
            ) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 701,
                            cid = 7011,
                            novelTitle = "信息栏实时校准测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序幕",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = prefs,
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onReaderCaptionLayoutChanged = { updated ->
                            emittedCaptionLayouts += updated
                            prefs = prefs.copy(
                                readerCaptionAutoAvoidCorners = updated.autoAvoidCorners,
                                readerCaptionHeaderHorizontalInsetDp = updated.headerHorizontalInsetDp,
                                readerCaptionHeaderVerticalInsetDp = updated.headerVerticalInsetDp,
                                readerCaptionFooterHorizontalInsetDp = updated.footerHorizontalInsetDp,
                                readerCaptionFooterVerticalInsetDp = updated.footerVerticalInsetDp,
                            )
                        },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Open HUD -> Typography Studio -> tap quiet "调整" entry to launch Centered Calibration Card
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.OPEN_CAPTION_CALIBRATION_BUTTON).performScrollTo().performClick()

        // HUD & bottom typography panel must close; centered calibration card must NOT overlap header or footer!
        composeTestRule.onAllNodesWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.HUD_TOP_BAR).assertCountEquals(0)
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_FOOTER_CHIP).assertIsSelected()

        val viewport = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).getUnclippedBoundsInRoot()
        val headerBounds = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val footerBounds = composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION).getUnclippedBoundsInRoot()
        val cardBounds = composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).getUnclippedBoundsInRoot()

        assertTrue(
            "Centered calibration card top (${cardBounds.top}) must stay strictly below header bottom (${headerBounds.bottom})",
            cardBounds.top > headerBounds.bottom,
        )
        assertTrue(
            "Centered calibration card bottom (${cardBounds.bottom}) must stay strictly above footer top (${footerBounds.top})",
            cardBounds.bottom < footerBounds.top,
        )

        // Baseline auto-avoidance keeps footer indented > 30dp on 44dp corners
        val initialProgressLeft = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
            .getUnclippedBoundsInRoot()
            .left.value
        assertTrue("Initial auto corner indent must exceed 30dp; got $initialProgressLeft", initialProgressLeft > 30f)

        // Toggle auto-avoid OFF -> both header and footer snap back to base 16dp
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_AUTO_AVOID_CORNERS_SWITCH).performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReaderCaptionLayoutConfig(autoAvoidCorners = false), emittedCaptionLayouts.last())
        val manualZeroFooterLeft = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
            .getUnclippedBoundsInRoot()
            .left.value
        val manualZeroHeaderTitle = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL)
            .getUnclippedBoundsInRoot()
        assertEquals(16f, manualZeroFooterLeft - viewport.left.value, 1.5f)
        assertEquals(16f, manualZeroHeaderTitle.left.value - viewport.left.value, 1.5f)

        // Step FOOTER horizontal +5dp and vertical +6dp -> ONLY footer moves; top header stays pinned at 16dp!
        repeat(5) {
            composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_HORIZONTAL_INSET}_inc").performClick()
        }
        repeat(6) {
            composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_inc").performClick()
        }
        composeTestRule.waitForIdle()
        assertEquals(
            ReaderCaptionLayoutConfig(
                autoAvoidCorners = false,
                headerHorizontalInsetDp = 0,
                headerVerticalInsetDp = 0,
                footerHorizontalInsetDp = 5,
                footerVerticalInsetDp = 6,
            ),
            emittedCaptionLayouts.last(),
        )

        val footerSteppedProgress = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
            .getUnclippedBoundsInRoot()
        val footerSteppedClock = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL)
            .getUnclippedBoundsInRoot()
        val headerAfterFooterStep = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL)
            .getUnclippedBoundsInRoot()
        assertEquals(21f, footerSteppedProgress.left.value - viewport.left.value, 1.5f)
        assertTrue(
            "Footer vertical +6dp lift must raise clock bottom >= 9.5dp; got ${(viewport.bottom - footerSteppedClock.bottom).value}dp",
            (viewport.bottom - footerSteppedClock.bottom).value >= 9.5f,
        )
        assertEquals(
            "Adjusting footer must NOT indent the top header",
            16f,
            headerAfterFooterStep.left.value - viewport.left.value,
            1.5f,
        )
        assertEquals(
            "Adjusting footer must NOT push down the top header",
            manualZeroHeaderTitle.top.value,
            headerAfterFooterStep.top.value,
            1f,
        )

        // Switch to HEADER tab -> negative-range cues appear, '-' is enabled at 0dp, step into negative then back to +4dp!
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_HEADER_NEGATIVE_HINT).assertCountEquals(0)
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_CHIP).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_TARGET_HEADER_CHIP).assertIsSelected()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_HEADER_NEGATIVE_HINT).assertIsDisplayed()
        composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_dec").assertIsEnabled()
        repeat(6) {
            composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_dec").performClick()
        }
        composeTestRule.waitForIdle()
        assertEquals(-6, emittedCaptionLayouts.last().headerVerticalInsetDp)
        repeat(7) {
            composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_HORIZONTAL_INSET}_inc").performClick()
        }
        repeat(10) {
            composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_CAPTION_VERTICAL_INSET}_inc").performClick()
        }
        composeTestRule.waitForIdle()
        assertEquals(
            ReaderCaptionLayoutConfig(
                autoAvoidCorners = false,
                headerHorizontalInsetDp = 7,
                headerVerticalInsetDp = 4,
                footerHorizontalInsetDp = 5,
                footerVerticalInsetDp = 6,
            ),
            emittedCaptionLayouts.last(),
        )

        val headerSteppedTitle = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL)
            .getUnclippedBoundsInRoot()
        val footerAfterHeaderStep = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
            .getUnclippedBoundsInRoot()
        assertEquals(23f, headerSteppedTitle.left.value - viewport.left.value, 1.5f)
        assertTrue(
            "Header vertical +4dp must move header title down by ~4dp",
            headerSteppedTitle.top.value - manualZeroHeaderTitle.top.value >= 3f,
        )
        assertEquals(
            "Adjusting header must NOT disturb footer horizontal position",
            21f,
            footerAfterHeaderStep.left.value - viewport.left.value,
            1.5f,
        )

        // Reset restores ReaderCaptionLayoutConfig.Default and auto corner indent resumes
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_RESET_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReaderCaptionLayoutConfig.Default, emittedCaptionLayouts.last())
        val resetProgressLeft = composeTestRule
            .onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL)
            .getUnclippedBoundsInRoot()
            .left.value
        assertTrue("After reset, auto corner indent must resume (> 30dp); got $resetProgressLeft", resetProgressLeft > 30f)

        // Done closes the centered card cleanly
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_DONE_BUTTON).performClick()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).assertCountEquals(0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w840dp-h390dp")
    fun captionCalibrationCard_onShortLandscapePhone_neverCoversHeaderOrFooter_andDismissesOnOutsideTap() {
        seedTwoChapterNovel()
        composeTestRule.setContent {
            val density = LocalDensity.current
            val largeCornerPx = with(density) { 44.dp.toPx() }
            CompositionLocalProvider(
                LocalReaderDisplayCornerRadiiOverride provides ReaderDisplayCornerRadiiPx(
                    topLeftPx = largeCornerPx,
                    topRightPx = largeCornerPx,
                    bottomLeftPx = largeCornerPx,
                    bottomRightPx = largeCornerPx,
                ),
            ) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 701,
                            cid = 7011,
                            novelTitle = "横屏校准防遮挡测试",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序幕",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            readerColumnMode = ReaderColumnMode.SINGLE,
                            readerPageEdgeDistanceDp = 0,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Open HUD -> Typography Studio -> Calibration Card on a short 390dp landscape phone
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.OPEN_CAPTION_CALIBRATION_BUTTON).performScrollTo().performClick()

        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).assertIsDisplayed()
        val headerBounds = composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).getUnclippedBoundsInRoot()
        val footerBounds = composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION).getUnclippedBoundsInRoot()
        val cardBounds = composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).getUnclippedBoundsInRoot()

        assertTrue(
            "Landscape calibration card top (${cardBounds.top}) must remain below header bottom (${headerBounds.bottom})",
            cardBounds.top >= headerBounds.bottom,
        )
        assertTrue(
            "Landscape calibration card bottom (${cardBounds.bottom}) must remain above footer top (${footerBounds.top})",
            cardBounds.bottom <= footerBounds.top,
        )

        // Tapping outside the centered card dismisses calibration without triggering a page turn
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.05f, height * 0.5f))
        }
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).assertCountEquals(0)
    }

    @Test
    fun readerFlowBodyStyleAndContinuousScrollPadding_matchPagedSemanticsDownToZero() {
        val density1x = Density(density = 3f, fontScale = 1.0f)
        val zeroLineHeight = resolveReaderFlowLineHeightSp(
            fontSizeSp = 18,
            lineDistanceDp = 0,
            density = density1x,
        )
        assertEquals(
            18f * StaticLayoutPaginator.BODY_GLYPH_HEIGHT_FACTOR,
            zeroLineHeight.value,
            0.05f,
        )

        val negativeLineHeight = resolveReaderFlowLineHeightSp(
            fontSizeSp = 18,
            lineDistanceDp = -10,
            density = density1x,
        )
        assertEquals(zeroLineHeight.value, negativeLineHeight.value, 0.01f)

        val spacedLineHeight = resolveReaderFlowLineHeightSp(
            fontSizeSp = 18,
            lineDistanceDp = 16,
            density = density1x,
        )
        assertEquals(
            18f * StaticLayoutPaginator.BODY_GLYPH_HEIGHT_FACTOR + 16f,
            spacedLineHeight.value,
            0.05f,
        )

        val bodyStyle = resolveReaderFlowBodyTextStyle(
            baseStyle = Wenku8TypographyAndShapes.EditorialTypography.bodyLarge,
            fontSizeSp = 18,
            lineDistanceDp = 0,
            density = density1x,
        )
        assertEquals(18.sp, bodyStyle.fontSize)
        assertEquals(zeroLineHeight, bodyStyle.lineHeight)
        assertEquals(TextAlign.Start, bodyStyle.textAlign)
        assertEquals(
            LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Top,
                trim = LineHeightStyle.Trim.Both,
                mode = LineHeightStyle.Mode.Minimum,
            ),
            bodyStyle.lineHeightStyle,
        )

        val justifiedBodyStyle = resolveReaderFlowBodyTextStyle(
            baseStyle = Wenku8TypographyAndShapes.EditorialTypography.bodyLarge,
            fontSizeSp = 18,
            lineDistanceDp = 0,
            density = density1x,
            justifyText = true,
        )
        assertEquals(TextAlign.Justify, justifiedBodyStyle.textAlign)

        val largeTitleStyle = resolveReaderFlowTitleTextStyle(
            baseStyle = Wenku8TypographyAndShapes.EditorialTypography.bodyLarge,
            fontSizeSp = 32,
        )
        assertEquals(36.sp, largeTitleStyle.fontSize)
        assertEquals(
            36f * StaticLayoutPaginator.TITLE_GLYPH_HEIGHT_FACTOR,
            largeTitleStyle.lineHeight.value,
            0.05f,
        )
        assertEquals(FontWeight.Bold, largeTitleStyle.fontWeight)

        val zeroEdgePadding = resolveContinuousScrollContentPadding(
            pageEdgeDistanceDp = 0,
            captionEdgeReserveDp = 25.dp,
        )
        assertEquals(0.dp, zeroEdgePadding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(0.dp, zeroEdgePadding.calculateEndPadding(LayoutDirection.Ltr))
        assertEquals(25.dp, zeroEdgePadding.calculateTopPadding())
        assertEquals(25.dp, zeroEdgePadding.calculateBottomPadding())

        val negativeEdgePadding = resolveContinuousScrollContentPadding(
            pageEdgeDistanceDp = -4,
            captionEdgeReserveDp = 25.dp,
        )
        assertEquals(0.dp, negativeEdgePadding.calculateStartPadding(LayoutDirection.Ltr))

        val eightDpEdgePadding = resolveContinuousScrollContentPadding(
            pageEdgeDistanceDp = 8,
            captionEdgeReserveDp = 25.dp,
        )
        assertEquals(8.dp, eightDpEdgePadding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(8.dp, eightDpEdgePadding.calculateEndPadding(LayoutDirection.Ltr))
        assertEquals(33.dp, eightDpEdgePadding.calculateTopPadding())
        assertEquals(33.dp, eightDpEdgePadding.calculateBottomPadding())

        // Tablet wide margin is honored on a wide container, and defensively clamped on a narrow pane
        val wideTabletPadding = resolveContinuousScrollContentPadding(
            pageEdgeDistanceDp = 96,
            captionEdgeReserveDp = 25.dp,
            fontSizeSp = 72,
            maxContainerWidthDp = 1080.dp,
        )
        assertEquals(96.dp, wideTabletPadding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(96.dp, wideTabletPadding.calculateEndPadding(LayoutDirection.Ltr))

        val narrowPanePadding = resolveContinuousScrollContentPadding(
            pageEdgeDistanceDp = 96,
            captionEdgeReserveDp = 25.dp,
            fontSizeSp = 72,
            maxContainerWidthDp = 320.dp,
        )
        assertEquals(52.dp, narrowPanePadding.calculateStartPadding(LayoutDirection.Ltr))
        assertEquals(52.dp, narrowPanePadding.calculateEndPadding(LayoutDirection.Ltr))

        // Continuous-scroll readable width stays 680dp for normal sizes and expands up to 1080dp for large tablet fonts
        assertEquals(
            CONTINUOUS_SCROLL_MAX_READABLE_WIDTH_DP,
            resolveContinuousScrollMaxReadableWidthDp(fontSizeSp = 18, pageEdgeDistanceDp = 8),
        )
        assertEquals(
            CONTINUOUS_SCROLL_MAX_READABLE_WIDTH_DP,
            resolveContinuousScrollMaxReadableWidthDp(fontSizeSp = 28, pageEdgeDistanceDp = 16),
        )
        assertEquals(
            824.dp,
            resolveContinuousScrollMaxReadableWidthDp(fontSizeSp = 36, pageEdgeDistanceDp = 16),
        )
        assertEquals(
            CONTINUOUS_SCROLL_LARGE_FONT_MAX_READABLE_WIDTH_DP,
            resolveContinuousScrollMaxReadableWidthDp(fontSizeSp = 64, pageEdgeDistanceDp = 64),
        )
    }

    @Test
    fun continuousScrollMode_honorsZeroParagraphAndEdgeSpacing_withoutSixDpFloorOrAdditiveBloat() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(aid = 2601, title = "上下卷轴间距一致性测试", metaSyncedAtMs = 1_000L),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 2601,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 961,
                        volumeTitle = "第一卷",
                        chapters = listOf(
                            ParsedChapterToc(cid = 9611, chapterTitle = "第一章 间距校验"),
                        ),
                    ),
                ),
            )
            val bodyText = buildString {
                append("第一卷 第一章 间距校验\r\n\r\n")
                append(
                    "　　段落甲：这是一段足够长的多行中文测试文本，用于在上下卷轴模式中确保至少折成两行以上以便精确检验行间距与段间距边界。\r\n",
                )
                append("　　段落乙：紧随其后的第二段正文用于验证段间距最小值归零且不与行间距叠加。\r\n")
            }
            database.chapterContentDao().upsertChapterContent(
                ChapterContentEntity(
                    cid = 9611,
                    aid = 2601,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    contentText = bodyText,
                    byteLength = bodyText.toByteArray().size,
                    sha256Checksum = "sha_9611",
                    downloadedAtMs = 1_700_000_000_000L,
                ),
            )
        }

        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                readerFontSizeSp = 18,
                readerLineDistanceDp = 0,
                readerParagraphDistanceDp = 0,
                readerPageEdgeDistanceDp = 0,
            ),
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2601,
                        vid = 961,
                        cid = 9611,
                        novelTitle = "上下卷轴间距一致性测试",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 间距校验",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = prefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithText("段落甲", substring = true)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        val listBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
            .getUnclippedBoundsInRoot()
        val p1ZeroBounds = composeTestRule
            .onNodeWithText("段落甲", substring = true)
            .getUnclippedBoundsInRoot()
        val p2ZeroBounds = composeTestRule
            .onNodeWithText("段落乙", substring = true)
            .getUnclippedBoundsInRoot()

        val leftEdgeDp = (p1ZeroBounds.left - listBounds.left).value
        val zeroParaGapDp = (p2ZeroBounds.top - p1ZeroBounds.bottom).value
        val p1ZeroLineHeightDp = (p1ZeroBounds.bottom - p1ZeroBounds.top).value

        assertTrue(
            "pageEdgeDistanceDp=0 must not enforce a 12dp horizontal floor; got ${leftEdgeDp}dp",
            leftEdgeDp <= 1f,
        )
        assertTrue(
            "paragraphDistanceDp=0 must not enforce a 6dp floor between paragraphs; got ${zeroParaGapDp}dp",
            zeroParaGapDp <= 1f,
        )

        // Setting paragraphDistanceDp = 4dp (below the old 6dp floor!) must visibly produce ~4dp gap.
        composeTestRule.runOnIdle {
            prefs = prefs.copy(readerParagraphDistanceDp = 4)
        }
        composeTestRule.waitForIdle()
        val p1FourParaBounds = composeTestRule
            .onNodeWithText("段落甲", substring = true)
            .getUnclippedBoundsInRoot()
        val p2FourParaBounds = composeTestRule
            .onNodeWithText("段落乙", substring = true)
            .getUnclippedBoundsInRoot()
        val fourParaGapDp = (p2FourParaBounds.top - p1FourParaBounds.bottom).value
        assertEquals(
            "paragraphDistanceDp=4dp should produce ~4dp inter-paragraph gap",
            4f,
            fourParaGapDp,
            1.0f,
        )

        // Increasing lineDistanceDp while keeping paragraphDistanceDp = 0 must grow multi-line
        // paragraph height WITHOUT leaking trailing lineDistance into the inter-paragraph gap!
        composeTestRule.runOnIdle {
            prefs = prefs.copy(
                readerLineDistanceDp = 16,
                readerParagraphDistanceDp = 0,
            )
        }
        composeTestRule.waitForIdle()
        val p1WideLineBounds = composeTestRule
            .onNodeWithText("段落甲", substring = true)
            .getUnclippedBoundsInRoot()
        val p2WideLineBounds = composeTestRule
            .onNodeWithText("段落乙", substring = true)
            .getUnclippedBoundsInRoot()
        val p1WideLineHeightDp = (p1WideLineBounds.bottom - p1WideLineBounds.top).value
        val gapWithWideLineZeroParaDp = (p2WideLineBounds.top - p1WideLineBounds.bottom).value

        assertTrue(
            "Multi-line paragraph height must grow when lineDistanceDp increases to 16dp ($p1WideLineHeightDp > $p1ZeroLineHeightDp)",
            p1WideLineHeightDp > p1ZeroLineHeightDp + 10f,
        )
        assertTrue(
            "Trailing lineDistanceDp must be trimmed so paragraphDistanceDp=0 keeps 0dp container gap; got ${gapWithWideLineZeroParaDp}dp",
            gapWithWideLineZeroParaDp <= 1f,
        )
    }

    @Test
    fun resolveReaderTypographyPanelMaxHeightDp_clampsSafelyForLandscapePhonesAndPreservesPortraitBudget() {
        assertEquals(460.dp, resolveReaderTypographyPanelMaxHeightDp(892.dp))
        assertEquals(460.dp, resolveReaderTypographyPanelMaxHeightDp(600.dp))
        assertEquals(304.dp, resolveReaderTypographyPanelMaxHeightDp(412.dp))
        assertEquals(252.dp, resolveReaderTypographyPanelMaxHeightDp(360.dp))
        assertEquals(140.dp, resolveReaderTypographyPanelMaxHeightDp(200.dp))
    }

    @Test
    fun readerTypographyPanel_syncsGlobalScreenOrientation_andClampsHeightOnLandscapePhone() {
        seedTwoChapterNovel()
        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                screenOrientationMode = AppScreenOrientationMode.AUTO,
            ),
        )
        val orientationSelections = mutableListOf<AppScreenOrientationMode>()
        var isMultiWindowHost by mutableStateOf(false)
        val hostActivity = Robolectric.buildActivity(ReaderMultiWindowTestActivity::class.java).setup().get()

        composeTestRule.setContent {
            hostActivity.inMultiWindow = isMultiWindowHost
            Wenku8ExpressiveTheme {
                CompositionLocalProvider(LocalContext provides ContextWrapper(hostActivity)) {
                    // Simulate a landscape phone viewport (840dp wide x 360dp tall).
                    Box(modifier = Modifier.size(width = 840.dp, height = 360.dp)) {
                        UnifiedReaderScreen(
                            launchRequest = ReaderLaunchRequest(
                                aid = 1587,
                                vid = 501,
                                cid = 6001,
                                novelTitle = "无职转生",
                                volumeTitle = "第一卷",
                                chapterTitle = "第一章 序章",
                            ),
                            database = database,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepository,
                            preferences = prefs,
                            onReaderTypographyChanged = { _, _, _, _ -> },
                            onScreenOrientationModeSelected = { selected ->
                                orientationSelections.add(selected)
                                prefs = prefs.copy(screenOrientationMode = selected)
                            },
                            onNavigateBack = {},
                            lineBreaker = DeterministicCellLineBreaker,
                            ioDispatcher = Dispatchers.Main.immediate,
                            computeDispatcher = Dispatchers.Main.immediate,
                        )
                    }
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Open HUD via center tap, then open Typography Studio.
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).fetchSemanticsNodes().isNotEmpty()
        }

        // Verify the clamped Typography panel stays strictly below the Top HUD bar on landscape phones.
        val topBarBounds = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR).getUnclippedBoundsInRoot()
        val panelBounds = composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected typography panel top (${panelBounds.top}) to clear top HUD bottom (${topBarBounds.bottom}) on 360dp-tall landscape phone",
            panelBounds.top >= topBarBounds.bottom - 1.dp,
        )

        val autoTag = "${ReaderTestTags.ORIENTATION_MODE_CHIP_PREFIX}${AppScreenOrientationMode.AUTO.name}"
        val portraitTag = "${ReaderTestTags.ORIENTATION_MODE_CHIP_PREFIX}${AppScreenOrientationMode.PORTRAIT.name}"
        val landscapeTag = "${ReaderTestTags.ORIENTATION_MODE_CHIP_PREFIX}${AppScreenOrientationMode.LANDSCAPE.name}"

        // Scroll the outer verticalScroll column past the orientation section so the inner horizontal
        // chip row is completely inside the 252dp-clamped landscape panel viewport.
        composeTestRule.onNodeWithTag(ReaderTestTags.SWITCH_VOLUME_KEYS).performScrollTo()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(autoTag).assertIsSelected()
        assertTrue(
            composeTestRule.onAllNodesWithTag(ReaderTestTags.ORIENTATION_SYSTEM_MANAGED_NOTE)
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        composeTestRule.onNodeWithTag(portraitTag).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(portraitTag).assertIsSelected()

        composeTestRule.onNodeWithTag(landscapeTag).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(landscapeTag).assertIsSelected()

        // In multi-window mode, the system-managed note appears inside the reader panel too.
        composeTestRule.runOnIdle { isMultiWindowHost = true }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ORIENTATION_SYSTEM_MANAGED_NOTE)
            .performScrollTo()
            .assertIsDisplayed()

        assertEquals(
            listOf(AppScreenOrientationMode.PORTRAIT, AppScreenOrientationMode.LANDSCAPE),
            orientationSelections,
        )
    }

    @Test
    fun unifiedReaderScreen_textJustifyToggleUpdatesStateAcrossPagedAndContinuousModes() {
        val aid = 4201
        val vid = 4210
        val cid = 4211
        val chapterText = buildString {
            append("第一卷 正文对齐测试\n")
            repeat(18) { idx ->
                append("第${idx + 1}段测试正文，用于在覆盖翻页与上下卷轴模式下切换两端对齐开关并验证实时排版响应。\n")
            }
        }
        runBlocking {
            database.novelDao().upsertNovel(NovelEntity(aid = aid, title = "对齐开关测试"))
            tocSyncRepository.syncNovelIndexAtomically(
                aid = aid,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = vid,
                        volumeTitle = "第一卷",
                        chapters = listOf(ParsedChapterToc(cid = cid, chapterTitle = "正文对齐测试")),
                    ),
                ),
            )
            database.chapterContentDao().upsertChapterContent(
                ChapterContentEntity(
                    cid = cid,
                    aid = aid,
                    contentLang = "SC",
                    contentText = chapterText,
                    byteLength = chapterText.toByteArray().size,
                    imageUrlsJson = "[]",
                    imageCount = 0,
                    sha256Checksum = "sha-justify-ui-test",
                    downloadedAtMs = 1_000L,
                ),
            )
        }

        var prefs by mutableStateOf(
            Wenku8UserPreferences(
                readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
            ),
        )
        val recordedChanges = mutableListOf<Boolean>()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = aid,
                        novelTitle = "对齐开关测试",
                        vid = vid,
                        cid = cid,
                        volumeTitle = "第一卷",
                        chapterTitle = "正文对齐测试",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = prefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onReaderTextJustifyChanged = { enabled ->
                        recordedChanges.add(enabled)
                        prefs = prefs.copy(readerTextJustifyEnabled = enabled)
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertFalse(prefs.readerTextJustifyEnabled)

        // Open HUD -> Typography Studio -> toggle text justification ON and OFF in paged mode.
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag(ReaderTestTags.SWITCH_TEXT_JUSTIFY).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(prefs.readerTextJustifyEnabled)

        composeTestRule.onNodeWithTag(ReaderTestTags.SWITCH_TEXT_JUSTIFY).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(prefs.readerTextJustifyEnabled)

        // Switch to CONTINUOUS_SCROLL and toggle justification ON cleanly.
        composeTestRule.runOnIdle {
            prefs = prefs.copy(readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL)
        }
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.SWITCH_TEXT_JUSTIFY).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(prefs.readerTextJustifyEnabled)
        assertEquals(listOf(true, false, true), recordedChanges)
    }

    class ReaderMultiWindowTestActivity : androidx.activity.ComponentActivity() {
        var inMultiWindow: Boolean = false
        override fun isInMultiWindowMode(): Boolean = inMultiWindow
    }

    // ---------------------------------------------------------------------------------------------
    // Split-screen / multi-window regression tests (#37)
    // ---------------------------------------------------------------------------------------------

    /** Host activity of the current composition; captured for Robolectric multi-window control. */
    private var paneHostActivity: Activity? = null

    /** Compose view of the current composition; captured to deliver window insets in tests. */
    private var paneComposeView: View? = null

    @Composable
    private fun CapturePaneHost() {
        val ctx = LocalContext.current
        if (paneHostActivity == null) {
            paneHostActivity = generateSequence(ctx) { (it as? ContextWrapper)?.baseContext }
                .filterIsInstance<Activity>()
                .firstOrNull()
            paneComposeView = LocalView.current
        }
    }

    private fun twoChapterLaunchRequest() = ReaderLaunchRequest(
        aid = 1587,
        vid = 501,
        cid = 6001,
        novelTitle = "无职转生",
        volumeTitle = "第一卷",
        chapterTitle = "第一章 序章",
    )

    /** A novel whose only chapter must come from the gateway, so every open of it is a counted request. */
    private fun seedRemoteChapterNovel(aid: Int, vid: Int, cid: Int, title: String) = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                title = title,
                author = "测试作者",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = vid,
                    volumeTitle = "第一卷",
                    chapters = listOf(ParsedChapterToc(cid = cid, chapterTitle = "第一章 远端加载")),
                ),
            ),
        )
        fakeGateway.gatedChapterResponses[cid] = CompletableDeferred()
    }

    /** Lets the chapter gated by [seedRemoteChapterNovel] finish loading. */
    private fun releaseGatedChapter(cid: Int, paragraphCount: Int = 20, includeIllustration: Boolean = false) = composeTestRule.runOnIdle {
        fakeGateway.gatedChapterResponses.getValue(cid).complete(
            buildString {
                appendLine("第一卷 第一章 远端加载")
                if (includeIllustration) {
                    appendLine("<!--image-->https://pic.wenku8.com/pictures/test/0.jpg<!--image-->")
                }
                repeat(paragraphCount) { idx ->
                    appendLine("　　第${idx + 1}段远端正文，用于验证分屏与多窗口下阅读器的状态保持和排版正确。")
                }
            },
        )
    }

    /** A cached novel with [chapterCount] chapters, so its table-of-contents sheet is taller than half a pane. */
    private fun seedManyChapterNovel(aid: Int, vid: Int, chapterCount: Int, firstCid: Int) = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                title = "多章节目录测试",
                author = "测试作者",
                inBookshelf = true,
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = vid,
                    volumeTitle = "第一卷",
                    chapters = (1..chapterCount).map { index ->
                        ParsedChapterToc(cid = firstCid + index - 1, chapterTitle = "第${index}章 测试章节")
                    },
                ),
            ),
        )
        val body = buildString {
            appendLine("第一卷 第一章 测试章节")
            repeat(20) { idx -> appendLine("　　这是第${idx + 1}段测试正文，用于让目录测试的首章可以直接从本地缓存打开。") }
        }
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = firstCid,
                aid = aid,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = body,
                byteLength = body.toByteArray().size,
                sha256Checksum = "sha_toc_${firstCid}",
                downloadedAtMs = 1_700_000_000_000L,
            ),
        )
    }

    @Composable
    private fun ReaderScreenHost(
        launchRequest: ReaderLaunchRequest,
        pageTurnMode: ReaderPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
        themeMode: Wenku8ThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
    ) {
        Wenku8ExpressiveTheme(themeMode = themeMode) {
            UnifiedReaderScreen(
                launchRequest = launchRequest,
                database = database,
                catalogGateway = fakeGateway,
                novelTocSyncRepository = tocSyncRepository,
                preferences = Wenku8UserPreferences(
                    readerPageTurnMode = pageTurnMode,
                ),
                onReaderTypographyChanged = { _, _, _, _ -> },
                onNavigateBack = {},
                lineBreaker = DeterministicCellLineBreaker,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            )
        }
    }

    /**
     * Hosts the reader inside a [Box] of the given (state-readable) size so a test can emulate an app
     * pane of any shape: a short split-screen half, a not-yet-measured `0 x 0` frame, a live resize.
     */
    private fun setReaderInSizedPane(
        width: () -> Dp,
        height: () -> Dp,
        launchRequest: ReaderLaunchRequest = twoChapterLaunchRequest(),
        show: () -> Boolean = { true },
    ) {
        composeTestRule.setContent {
            CapturePaneHost()
            Box(modifier = Modifier.size(width = width(), height = height())) {
                if (show()) {
                    ReaderScreenHost(launchRequest)
                }
            }
        }
    }

    /** Hosts the reader so that it fills the whole activity window (whose size comes from `@Config`). */
    private fun setReaderFillingWindow(launchRequest: ReaderLaunchRequest = twoChapterLaunchRequest()) {
        composeTestRule.setContent {
            CapturePaneHost()
            ReaderScreenHost(launchRequest)
        }
    }

    /** Moves the host activity in or out of multi-window mode the way the framework does, in place. */
    private fun switchMultiWindowMode(isInMultiWindowMode: Boolean) {
        val activity = requireNotNull(paneHostActivity)
        composeTestRule.runOnUiThread {
            Shadows.shadowOf(activity).setInMultiWindowMode(isInMultiWindowMode)
            activity.onMultiWindowModeChanged(isInMultiWindowMode)
        }
        composeTestRule.waitForIdle()
    }

    private fun isSystemBarVisible(@WindowInsetsCompat.Type.InsetsType type: Int): Boolean {
        val rootInsets = ViewCompat.getRootWindowInsets(requireNotNull(paneHostActivity).window.decorView)
        assertNotNull("Robolectric must expose root window insets for this assertion to be meaningful", rootInsets)
        return rootInsets!!.isVisible(type)
    }

    /** Delivers window insets to the composition, as the framework does when the real window's insets change. */
    private fun dispatchWindowInsets(insets: WindowInsetsCompat) = composeTestRule.runOnUiThread {
        requireNotNull(paneComposeView).dispatchApplyWindowInsets(requireNotNull(insets.toWindowInsets()))
    }

    private fun waitForFirstPage() {
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()
    }

    /** From the page canvas summary `"<chapter> 第 <index> / <total> 页 …"`: the chapter's page count. */
    private fun currentChapterPageCount(): Int {
        val summary = composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
            .fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription]
            .first()
        return requireNotNull(Regex("第 \\d+ / (\\d+) 页").find(summary)) {
            "Unexpected page canvas summary: $summary"
        }.groupValues[1].toInt()
    }

    /** The persisted reading position as a comparable text anchor (paragraph, character). */
    private fun readingProgressOf(aid: Int): ReadingAnchor = runBlocking {
        val progress = requireNotNull(database.readingProgressDao().getProgressForNovel(aid))
        ReadingAnchor(paragraphIndex = progress.paragraphIndex, charOffset = progress.charOffset)
    }

    /** Opens the HUD and then the typography studio from its floating toolbar. */
    private fun openTypographyStudio() {
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitForIdle()
    }

    @Test
    fun multiWindowModeHotSwitch_releasesAndRetakesSystemBars_withoutReopeningTheChapter() {
        val aid = 2602
        val cid = 9621
        seedRemoteChapterNovel(aid = aid, vid = 962, cid = cid, title = "分屏热切换测试")
        setReaderInSizedPane(
            width = { 412.dp },
            height = { 620.dp },
            launchRequest = ReaderLaunchRequest(
                aid = aid,
                vid = 962,
                cid = cid,
                novelTitle = "分屏热切换测试",
                volumeTitle = "第一卷",
                chapterTitle = "第一章 远端加载",
            ),
        )
        releaseGatedChapter(cid)
        waitForFirstPage()
        assertFalse(
            "Fullscreen reader owns the bars and hides the navigation bar",
            isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()),
        )

        // Entering split-screen / freeform mode does not recreate the Activity (`configChanges`), so
        // the reader stays mounted and is only told about the new mode.
        switchMultiWindowMode(isInMultiWindowMode = true)
        assertTrue(
            "Entering multi-window must hand the navigation bar back to the system",
            isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()),
        )
        assertTrue(
            "Entering multi-window must hand the status bar back to the system",
            isSystemBarVisible(WindowInsetsCompat.Type.statusBars()),
        )

        // Leaving multi-window without an orientation change (e.g. a Fold side-by-side split closed
        // back to fullscreen): immersive reading has to take the bars over again.
        switchMultiWindowMode(isInMultiWindowMode = false)
        assertFalse(
            "Leaving multi-window must hide the navigation bar again",
            isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()),
        )

        // One reader instance survived the whole round trip: the chapter was never opened twice.
        assertEquals(1, fakeGateway.fetchCountByCid[cid])
        composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").assertIsDisplayed()
    }

    @Test
    fun multiWindowModeAtOpen_neverTakesOverTheSystemBars() {
        seedTwoChapterNovel()
        var showReader by mutableStateOf(false)
        setReaderInSizedPane(width = { 412.dp }, height = { 620.dp }, show = { showReader })
        composeTestRule.waitForIdle()

        // The activity is already in split-screen / freeform mode before the reader is composed.
        switchMultiWindowMode(isInMultiWindowMode = true)
        composeTestRule.runOnIdle { showReader = true }
        waitForFirstPage()
        assertTrue(
            "A reader opened in multi-window must leave the navigation bar to the system",
            isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()),
        )
        assertTrue(
            "A reader opened in multi-window must leave the status bar to the system",
            isSystemBarVisible(WindowInsetsCompat.Type.statusBars()),
        )

        // Nothing was ever taken over, so leaving must not touch the bars either.
        composeTestRule.runOnIdle { showReader = false }
        composeTestRule.waitForIdle()
        assertTrue(isSystemBarVisible(WindowInsetsCompat.Type.navigationBars()))
        assertTrue(isSystemBarVisible(WindowInsetsCompat.Type.statusBars()))
    }

    @Test
    fun zeroSizeUnmeasuredFrame_doesNotOpenChapterAgainstAFabricatedViewport() {
        val aid = 2601
        val cid = 9611
        seedRemoteChapterNovel(aid = aid, vid = 961, cid = cid, title = "未测量首帧测试")

        var boxWidth by mutableStateOf(0.dp)
        var boxHeight by mutableStateOf(0.dp)
        setReaderInSizedPane(
            width = { boxWidth },
            height = { boxHeight },
            launchRequest = ReaderLaunchRequest(
                aid = aid,
                vid = 961,
                cid = cid,
                novelTitle = "未测量首帧测试",
                volumeTitle = "第一卷",
                chapterTitle = "第一章 远端加载",
            ),
        )
        // The pane is still `0 x 0` on the first frames ("not measured yet").
        composeTestRule.waitForIdle()

        // No page may be laid out and no chapter may be opened against a fabricated viewport that
        // never existed on screen (the old `320`/`360` px floors invented a `320 x 360` layout).
        assertEquals(0, fakeGateway.fetchCountByCid[cid] ?: 0)
        assertTrue(
            "No page may be laid out before the pane has been measured",
            composeTestRule
                .onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        // Real bounds arrive: the chapter opens exactly once, against the real viewport.
        composeTestRule.runOnIdle {
            boxWidth = 412.dp
            boxHeight = 300.dp
        }
        composeTestRule.waitForIdle()
        assertEquals(1, fakeGateway.fetchCountByCid[cid])
        releaseGatedChapter(cid)
        waitForFirstPage()
        assertEquals(1, fakeGateway.fetchCountByCid[cid])
    }

    @Test
    fun transientZeroSizeFrameWhileReading_keepsTheReaderMounted_soItsSearchSheetStaysComposed() {
        val aid = 2603
        val cid = 9631
        seedRemoteChapterNovel(aid = aid, vid = 963, cid = cid, title = "阅读中途未测量帧测试")

        var boxWidth by mutableStateOf(412.dp)
        var boxHeight by mutableStateOf(620.dp)
        setReaderInSizedPane(
            width = { boxWidth },
            height = { boxHeight },
            launchRequest = ReaderLaunchRequest(
                aid = aid,
                vid = 963,
                cid = cid,
                novelTitle = "阅读中途未测量帧测试",
                volumeTitle = "第一卷",
                chapterTitle = "第一章 远端加载",
            ),
        )
        releaseGatedChapter(cid)
        waitForFirstPage()

        // Open the in-book search sheet and type a query into it.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_SEARCH_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.SEARCH_INPUT).performTextInput("分屏")

        // A frame without size while a split-screen divider settles or a freeform window is
        // collapsed. The whole reader subtree — the open search sheet included — must stay
        // mounted: unmounting it unloads every `remember`-ed UI state and, for an open sheet,
        // visibly unloads the dialog the user is working in.
        composeTestRule.runOnIdle {
            boxWidth = 0.dp
            boxHeight = 0.dp
        }
        composeTestRule.waitForIdle()
        assertTrue(
            "The reader subtree (open search sheet included) must stay composed while the pane is unmeasured",
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.SEARCH_INPUT)
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )

        // Real bounds arrive: the reader resumes exactly where it was, sheet and query intact.
        composeTestRule.runOnIdle {
            boxWidth = 412.dp
            boxHeight = 620.dp
        }
        composeTestRule.waitForIdle()
        val input = composeTestRule.onNodeWithTag(ReaderTestTags.SEARCH_INPUT).assertIsDisplayed()
        assertEquals(
            "The typed query must survive the unmeasured frame",
            "分屏",
            input.fetchSemanticsNode().config[SemanticsProperties.EditableText].text,
        )
    }

    @Test
    fun shortSplitScreenPane_isPaginatedForItsRealHeight_insteadOfAFixedFloor() {
        seedTwoChapterNovel()
        var boxHeight by mutableStateOf(200.dp)
        setReaderInSizedPane(width = { 412.dp }, height = { boxHeight })

        // Robolectric runs at `mdpi` (`1dp == 1px`): a 200dp pane is shorter than the old 360px floor.
        waitForFirstPage()
        val shortPanePageCount = currentChapterPageCount()

        // `360px` was the old minimum height: a shorter pane used to be paginated as if it were
        // exactly this tall, so its pages overflowed the pane and lost their bottom lines.
        composeTestRule.runOnIdle { boxHeight = 360.dp }
        composeTestRule.waitForIdle()
        val floorHeightPageCount = currentChapterPageCount()

        assertTrue(
            "A 200dp pane must hold more pages than a 360dp one (short=$shortPanePageCount, " +
                "floor=$floorHeightPageCount); equal counts mean the short pane was paginated " +
                "for the floored height",
            shortPanePageCount > floorHeightPageCount,
        )

        // Pagination tracks the real height in both directions.
        composeTestRule.runOnIdle { boxHeight = 200.dp }
        composeTestRule.waitForIdle()
        assertEquals(shortPanePageCount, currentChapterPageCount())
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h892dp")
    fun paneSmallerThanItsInsets_fallsBackToAMinimumUsableViewport_afterGracePeriod() {
        val aid = 2605
        val cid = 9651
        seedRemoteChapterNovel(aid = aid, vid = 965, cid = cid, title = "矮窗格回退测试")

        // Start unmeasured (0 x 0) until multi-window insets arrive, then settle at a non-zero
        // 60dp pane that is still smaller than its 72dp of system bars (60 - 72 < 0) with no
        // further resize coming, so the viewport stays permanently negative.
        var boxHeight by mutableStateOf(0.dp)
        setReaderInSizedPane(
            width = { 412.dp },
            height = { boxHeight },
            launchRequest = ReaderLaunchRequest(
                aid = aid,
                vid = 965,
                cid = cid,
                novelTitle = "矮窗格回退测试",
                volumeTitle = "第一卷",
                chapterTitle = "第一章 远端加载",
            ),
        )
        // Virtual time only moves via advanceTimeBy from here, so the grace assertions below are exact.
        composeTestRule.mainClock.autoAdvance = false
        try {
            composeTestRule.waitForIdle()
            switchMultiWindowMode(true)
            dispatchWindowInsets(
                WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
                    .setVisible(WindowInsetsCompat.Type.systemBars(), true)
                    .build(),
            )
            composeTestRule.runOnIdle { boxHeight = 60.dp }
            composeTestRule.waitForIdle()

            composeTestRule.mainClock.advanceTimeBy(UNMEASURED_VIEWPORT_GRACE_MS - 100)
            composeTestRule.waitForIdle()
            assertEquals(
                "Nothing may open while the viewport is unmeasured, even permanently",
                0,
                fakeGateway.fetchCountByCid[cid] ?: 0,
            )

            composeTestRule.mainClock.advanceTimeBy(UNMEASURED_VIEWPORT_GRACE_MS)
            composeTestRule.waitForIdle()
            assertEquals(
                "The chapter must open against the minimum usable viewport once the grace period lapses",
                1,
                fakeGateway.fetchCountByCid[cid],
            )
            // The grace assertions are proven; restore frame auto-advance so the text pipeline can
            // lay out and compose the first page.
            composeTestRule.mainClock.autoAdvance = true
            releaseGatedChapter(cid)
            composeTestRule.waitForIdle()
            // The clamped viewport (160dp) is taller than the host window (60dp): the composed page
            // is clipped, so only existence — not display — can be asserted here.
            composeTestRule
                .onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .assertExists()
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
    }

    @Test
    fun instantPageSwipe_usesDistanceVelocityAndReadingDirection() {
        fun resolve(dx: Float, velocity: Float, width: Float = 400f, reverse: Boolean = false) =
            resolveInstantPageSwipe(dx, velocity, width, 8f, 96f, 400f, reverse)

        assertEquals(1, resolve(-100f, 0f))
        assertEquals(-1, resolve(100f, 0f))
        assertEquals(0, resolve(-95f, 0f))
        assertEquals(1, resolve(-24f, -500f))
        assertEquals(0, resolve(-8f, -500f))
        assertEquals(0, resolve(-120f, 500f))
        assertEquals(1, resolve(-96f, 0f, width = 1200f))
        assertEquals(0, resolve(-15f, 0f, width = 48f))
        assertEquals(-1, resolve(-100f, 0f, reverse = true))
        assertEquals(0, resolve(Float.NaN, -500f))
        assertEquals(1, resolve(-100f, Float.NaN))

        // Release-crossing velocity estimation guards against 0ms lift-off jitter and clamps cleanly.
        assertEquals(0f, resolveReleaseCrossingVelocityX(-25f, elapsedMs = 0L, maxVelocity = 8000f), 0.01f)
        assertEquals(-100f, resolveReleaseCrossingVelocityX(-25f, elapsedMs = 250L, maxVelocity = 8000f), 0.01f)
        assertEquals(-4000f, resolveReleaseCrossingVelocityX(-80f, elapsedMs = 20L, maxVelocity = 8000f), 0.01f)
        assertEquals(-2000f, resolveReleaseCrossingVelocityX(-80f, elapsedMs = 10L, maxVelocity = 2000f), 0.01f)
        assertEquals(0f, resolveReleaseCrossingVelocityX(Float.NaN, elapsedMs = 20L, maxVelocity = 8000f), 0.01f)
    }

    @Test
    fun einkSwipe_keepsPageStillUntilRelease_andIgnoresShortOrCancelledDrags() {
        val aid = 2606
        val cid = 9661
        val title = "墨水屏翻页测试"
        seedRemoteChapterNovel(aid = aid, vid = 966, cid = cid, title = title)
        composeTestRule.setContent {
            ReaderScreenHost(
                launchRequest = ReaderLaunchRequest(
                    aid = aid,
                    vid = 966,
                    cid = cid,
                    novelTitle = title,
                    volumeTitle = "第一卷",
                    chapterTitle = "第一章 远端加载",
                ),
                pageTurnMode = ReaderPageTurnMode.EINK_INSTANT,
            )
        }
        composeTestRule.waitUntil(5_000) { fakeGateway.fetchCountByCid[cid] == 1 }
        releaseGatedChapter(cid, paragraphCount = 150)
        waitForFirstPage()

        val pager = composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
        val firstPage = composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
        val firstPageBounds = firstPage.getUnclippedBoundsInRoot()
        val firstAnchor = readingProgressOf(aid)

        pager.performTouchInput {
            down(Offset(width * 0.8f, centerY))
            moveBy(Offset(-width * 0.60f, 0f), delayMillis = 700)
        }
        assertEquals(firstPageBounds, firstPage.getUnclippedBoundsInRoot())
        assertEquals(firstAnchor, readingProgressOf(aid))
        pager.performTouchInput {
            advanceEventTime(700)
            up()
        }
        composeTestRule.waitForIdle()
        val secondAnchor = readingProgressOf(aid)
        assertTrue(secondAnchor > firstAnchor)

        pager.performTouchInput {
            down(center)
            moveBy(Offset(-width * 0.08f, 0f), delayMillis = 300)
            advanceEventTime(150)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(secondAnchor, readingProgressOf(aid))

        pager.performTouchInput {
            down(Offset(width * 0.2f, centerY))
            moveBy(Offset(width * 0.60f, 0f), delayMillis = 700)
            cancel()
        }
        composeTestRule.waitForIdle()
        assertEquals(secondAnchor, readingProgressOf(aid))

        pager.performTouchInput {
            down(Offset(width * 0.2f, centerY))
            moveBy(Offset(width * 0.60f, 0f), delayMillis = 700)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(firstAnchor, readingProgressOf(aid))

        pager.performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(-width * 0.03f, 0f), delayMillis = 16) }
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(secondAnchor, readingProgressOf(aid))

        pager.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy ->
            assertTrue(scrollBy(-1f, 0f))
        }
        composeTestRule.waitForIdle()
        assertEquals(firstAnchor, readingProgressOf(aid))

        val stripX = with(composeTestRule.density) { 45.dp.toPx() }
        pager.performTouchInput {
            down(Offset(stripX, height * 0.75f))
            moveTo(Offset(stripX, height * 0.35f), delayMillis = 300)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(firstAnchor, readingProgressOf(aid))
    }

    @Test
    fun einkSwipeFromIllustrationBadgeTurnsPage_andImageLongPressOpensLightbox() {
        val aid = 2607
        val cid = 9671
        val title = "墨水屏插图手势测试"
        seedRemoteChapterNovel(aid = aid, vid = 967, cid = cid, title = title)
        composeTestRule.setContent {
            ReaderScreenHost(
                launchRequest = ReaderLaunchRequest(
                    aid = aid,
                    vid = 967,
                    cid = cid,
                    novelTitle = title,
                    volumeTitle = "第一卷",
                    chapterTitle = "第一章 远端加载",
                ),
                pageTurnMode = ReaderPageTurnMode.EINK_INSTANT,
            )
        }
        composeTestRule.waitUntil(5_000) { fakeGateway.fetchCountByCid[cid] == 1 }
        releaseGatedChapter(cid, paragraphCount = 150, includeIllustration = true)
        waitForFirstPage()

        val pager = composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
        fun currentPage(): Float {
            val range = pager.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
            return composeTestRule.runOnIdle { range.value() }
        }
        assertEquals(0f, currentPage(), 0f)
        val badge = composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX}0")
        val dragDistance = with(composeTestRule.density) { 140.dp.toPx() }
        badge.performTouchInput {
            down(center)
            moveBy(Offset(-dragDistance, 0f), delayMillis = 100)
            up()
        }
        assertEquals(1f, currentPage(), 0f)
        composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).assertCountEquals(0)
        pager.performSemanticsAction(SemanticsActions.ScrollBy) { scrollBy -> scrollBy(-1f, 0f) }
        assertEquals(0f, currentPage(), 0f)
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_PREFIX}0")
            .performTouchInput { longClick(center) }
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
    }

    @Test
    fun einkSwipe_releaseCrossingSlop_ignoresSlowDriftLiftOffJitter_andTurnsOnQuickSingleFrameFlick() {
        val aid = 2608
        val cid = 9681
        val title = "墨水屏松手跨阈值防误触测试"
        seedRemoteChapterNovel(aid = aid, vid = 968, cid = cid, title = title)
        composeTestRule.setContent {
            ReaderScreenHost(
                launchRequest = ReaderLaunchRequest(
                    aid = aid,
                    vid = 968,
                    cid = cid,
                    novelTitle = title,
                    volumeTitle = "第一卷",
                    chapterTitle = "第一章 远端加载",
                ),
                pageTurnMode = ReaderPageTurnMode.EINK_INSTANT,
            )
        }
        composeTestRule.waitUntil(5_000) { fakeGateway.fetchCountByCid[cid] == 1 }
        releaseGatedChapter(cid, paragraphCount = 150, includeIllustration = true)
        waitForFirstPage()

        val pager = composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
        val firstAnchor = readingProgressOf(aid)

        // Slow sub-slop drift (~6dp over 250ms) + 0ms lift-off jitter to ~10dp (> 8dp touchSlop)
        // must NOT fabricate an artificial fling velocity or turn the page.
        val subSlopPx = with(composeTestRule.density) { 6.dp.toPx() }
        val liftOffCrossPx = with(composeTestRule.density) { 10.dp.toPx() }
        pager.performTouchInput {
            down(center)
            moveTo(center + Offset(-subSlopPx, 0f), delayMillis = 250)
            updatePointerTo(0, center + Offset(-liftOffCrossPx, 0f))
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(firstAnchor, readingProgressOf(aid))

        // Long-pressing an inline illustration followed by a single-frame UP jump past touchSlop
        // opens the lightbox WITHOUT turning the underlying reader page.
        val quickFlickPx = with(composeTestRule.density) { 24.dp.toPx() }
        composeTestRule.onNodeWithTag("${ReaderTestTags.INLINE_IMAGE_PREFIX}0").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100L)
            updatePointerTo(0, center + Offset(-quickFlickPx, 0f))
            up()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        assertEquals(firstAnchor, readingProgressOf(aid))
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ArtbookTestTags.OVERLAY).assertCountEquals(0)

        // Genuine single-frame quick flick (~24dp in 20ms = 1200dp/s >= 400dp/s) turns cleanly.
        pager.performTouchInput {
            down(center)
            advanceEventTime(20)
            updatePointerTo(0, center + Offset(-quickFlickPx, 0f))
            up()
        }
        composeTestRule.waitForIdle()
        assertTrue(readingProgressOf(aid) > firstAnchor)
    }

    @Test
    fun einkGlobalTheme_verticalBunkobon_keepsPageStillUntilRelease_andReversesSwipeDirection() {
        val aid = 2609
        val cid = 9691
        val title = "全局墨水屏竖排翻页测试"
        seedRemoteChapterNovel(aid = aid, vid = 969, cid = cid, title = title)
        composeTestRule.setContent {
            ReaderScreenHost(
                launchRequest = ReaderLaunchRequest(
                    aid = aid,
                    vid = 969,
                    cid = cid,
                    novelTitle = title,
                    volumeTitle = "第一卷",
                    chapterTitle = "第一章 远端加载",
                ),
                pageTurnMode = ReaderPageTurnMode.VERTICAL_BUNKOBON,
                themeMode = Wenku8ThemeMode.E_INK,
            )
        }
        composeTestRule.waitUntil(5_000) { fakeGateway.fetchCountByCid[cid] == 1 }
        releaseGatedChapter(cid, paragraphCount = 150)
        waitForFirstPage()

        val pager = composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
        val firstPage = composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
        val firstPageBounds = firstPage.getUnclippedBoundsInRoot()
        val firstAnchor = readingProgressOf(aid)

        // Right-bound Japanese Bunkobon: dragging RIGHT advances forward, while staying static until release.
        pager.performTouchInput {
            down(Offset(width * 0.2f, centerY))
            moveBy(Offset(width * 0.60f, 0f), delayMillis = 700)
        }
        assertEquals(firstPageBounds, firstPage.getUnclippedBoundsInRoot())
        assertEquals(firstAnchor, readingProgressOf(aid))
        pager.performTouchInput {
            advanceEventTime(700)
            up()
        }
        composeTestRule.waitForIdle()
        val secondAnchor = readingProgressOf(aid)
        assertTrue(secondAnchor > firstAnchor)

        // Dragging LEFT goes back to the previous page on release.
        pager.performTouchInput {
            down(Offset(width * 0.8f, centerY))
            moveBy(Offset(-width * 0.60f, 0f), delayMillis = 700)
            up()
        }
        composeTestRule.waitForIdle()
        assertEquals(firstAnchor, readingProgressOf(aid))
    }

    @Test
    fun reflowDuringPartialSwipe_anchorsToThePageBeingRead_notTheSwipeTarget() {
        seedTwoChapterNovel()
        var boxHeight by mutableStateOf(892.dp)
        setReaderInSizedPane(width = { 412.dp }, height = { boxHeight })
        waitForFirstPage()
        val firstPageAnchor = readingProgressOf(1587)

        // Turn to page 2, so the reader sits between a previous and a next page.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.9f, height * 0.5f))
        }
        composeTestRule.waitForIdle()
        val secondPageAnchor = readingProgressOf(1587)
        assertTrue("Expected to be past the first page before the swipe", secondPageAnchor > firstPageAnchor)
        val pageCountBeforeReflow = currentChapterPageCount()

        composeTestRule.mainClock.autoAdvance = false
        try {
            // Drag 20% toward the next page and hold. That is past Pager's 56dp position threshold
            // (~13.6% of the 412dp page), where `targetPage` already flips to the next page, while
            // `currentPage` — which only flips at 50% — is still the page being read.
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                down(Offset(width * 0.70f, centerY))
                moveBy(Offset(-width * 0.20f, 0f), delayMillis = 32)
            }
            composeTestRule.mainClock.advanceTimeBy(32)

            // A viewport change (split-screen divider drag, system bars, rotation) lands mid-swipe.
            composeTestRule.runOnUiThread { boxHeight = 600.dp }
            repeat(12) { composeTestRule.mainClock.advanceTimeBy(32) }

            // The viewport change must actually have re-paginated: shrinking the pane makes every
            // page strictly shorter, so the total page count strictly grows. Without this guard the
            // anchor assertions below would pass trivially against an unchanged layout.
            val pageCountAfterReflow = currentChapterPageCount()
            assertTrue(
                "The mid-swipe viewport change must have re-paginated " +
                    "($pageCountBeforeReflow -> $pageCountAfterReflow pages)",
                pageCountAfterReflow > pageCountBeforeReflow,
            )

            // The reflowed active page is persisted as soon as the new snapshot is published.
            // Shrinking the pane makes every new page strictly shorter than an old one, so the page
            // that CONTAINS the first character of the page being read starts after the old page 1
            // start and at or before the old page 2 start. Anchoring to the swipe TARGET (old page
            // 3) instead lands strictly after the old page 2 start.
            val anchorAfterMidSwipeReflow = readingProgressOf(1587)
            assertTrue(
                "Mid-swipe reflow must keep the page being read: expected anchor in " +
                    "($firstPageAnchor, $secondPageAnchor], got $anchorAfterMidSwipeReflow",
                anchorAfterMidSwipeReflow > firstPageAnchor && anchorAfterMidSwipeReflow <= secondPageAnchor,
            )

            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput { up() }
            repeat(40) { composeTestRule.mainClock.advanceTimeBy(32) }
        } finally {
            composeTestRule.mainClock.autoAdvance = true
        }
        composeTestRule.waitForIdle()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h380dp")
    fun shortSplitScreenPane_typographyStudio_staysBelowTopHudBarInsteadOfCoveringIt() {
        seedTwoChapterNovel()
        setReaderFillingWindow()
        waitForFirstPage()
        openTypographyStudio()
        assertTypographyStudioStaysBelowTopHudBar()
        composeTestRule.onNodeWithTag(ReaderTestTags.SLIDER_FONT_SIZE).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h380dp")
    fun shortSplitScreenPane_withBottomNavigationBar_typographyStudioStaysBelowTopHudBar() {
        seedTwoChapterNovel()
        setReaderFillingWindow()
        waitForFirstPage()
        openTypographyStudio()

        // Bottom half of a top/bottom split-screen: the system keeps a 24dp status bar and a 48dp
        // three-button navigation bar on screen. Both push the HUD stack inwards, so the panel's
        // height cap has to account for them as well.
        // (Delivered after the studio is open: Robolectric re-dispatches the window's real, empty
        // insets on its next traversal, which would undo an earlier delivery.)
        dispatchWindowInsets(
            WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 48))
                .setVisible(WindowInsetsCompat.Type.systemBars(), true)
                .build(),
        )
        composeTestRule.waitForIdle()
        assertTypographyStudioStaysBelowTopHudBar()
    }

    /**
     * Overlap check only. The font-size slider's reachability is asserted separately in
     * [shortSplitScreenPane_typographyStudio_staysBelowTopHudBarInsteadOfCoveringIt]: with both
     * system bar insets reserved, the capped panel is shorter than its content and scrolls
     * internally, so a strict displayed-assertion on the slider would be flaky by design.
     */
    private fun assertTypographyStudioStaysBelowTopHudBar() {
        val topHudBounds = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR).getUnclippedBoundsInRoot()
        val panelBounds = composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).getUnclippedBoundsInRoot()
        assertTrue(
            "Typography studio must start below the top HUD bar (hudBottom=${topHudBounds.bottom}, " +
                "panelTop=${panelBounds.top})",
            panelBounds.top >= topHudBounds.bottom,
        )
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BACK_BUTTON).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h300dp")
    fun shortSplitScreenPane_inBookSearchSheet_fitsThePaneAndKeepsItsInputVisible() {
        seedTwoChapterNovel()
        setReaderFillingWindow()
        waitForFirstPage()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_SEARCH_BUTTON).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ReaderTestTags.SEARCH_INPUT).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.SEARCH_SCOPE_CURRENT_CHIP).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h380dp")
    fun shortSplitScreenPane_tableOfContentsSheet_opensFullyExpanded() {
        val firstCid = 7101
        seedManyChapterNovel(aid = 2604, vid = 964, chapterCount = 24, firstCid = firstCid)
        setReaderFillingWindow(
            ReaderLaunchRequest(
                aid = 2604,
                vid = 964,
                cid = firstCid,
                novelTitle = "多章节目录测试",
                volumeTitle = "第一卷",
                chapterTitle = "第一章 测试章节",
            ),
        )
        waitForFirstPage()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TOC).performClick()
        composeTestRule.waitForIdle()

        // The sheet is taller than half of the 380dp pane. Fully expanded its title sits near the
        // top of the pane, instead of at the half-height "partially expanded" stop that leaves
        // most of the chapters below the fold.
        val headerBounds = composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE).getUnclippedBoundsInRoot()
        assertTrue(
            "Table of contents must open fully expanded, its title is at top=${headerBounds.top}",
            headerBounds.top < 100.dp,
        )
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_CHAPTER_ITEM_PREFIX + firstCid).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            ReaderTestTags.TOC_CURRENT_BADGE_PREFIX + firstCid,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            "Only the active reading chapter should render the current-reading badge in Reader TOC",
            0,
            composeTestRule.onAllNodesWithTag(
                ReaderTestTags.TOC_CURRENT_BADGE_PREFIX + (firstCid + 1),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun readerTypographyPanel_onPhone_usesCompactCaps_allowsPlusStepperOverflow_andPreservesRestoredTabletValues() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 600,
                        cid = 6001,
                        novelTitle = "狼与香辛料",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 旅途的开始",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { size, line, para, edge ->
                        currentPrefs = currentPrefs.copy(
                            readerFontSizeSp = size,
                            readerLineDistanceDp = line,
                            readerParagraphDistanceDp = para,
                            readerPageEdgeDistanceDp = edge,
                        )
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        waitForFirstPage()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()

        fun sliderRangeOf(tag: String): ClosedFloatingPointRange<Float> =
            composeTestRule
                .onNodeWithTag(tag)
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
                .range

        // Compact phone tier defaults: 36sp / 32dp / 48dp / 32dp
        assertEquals(8f..36f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
        assertEquals(0f..32f, sliderRangeOf(ReaderTestTags.SLIDER_LINE_DISTANCE))
        assertEquals(0f..48f, sliderRangeOf(ReaderTestTags.SLIDER_PARAGRAPH_DISTANCE))
        assertEquals(0f..32f, sliderRangeOf(ReaderTestTags.SLIDER_PAGE_EDGE))

        // At compact cap (36sp), '+' stepper can step beyond tier cap to 37sp without slider jump
        currentPrefs = currentPrefs.copy(readerFontSizeSp = 36)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_FONT_SIZE}_inc").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(37, currentPrefs.readerFontSizeSp)
        assertEquals(8f..37f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))

        // '-' steps cleanly back to 36sp and restores compact range
        composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_FONT_SIZE}_dec").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(36, currentPrefs.readerFontSizeSp)
        assertEquals(8f..36f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))

        // Tablet backup value (52sp) restored on phone stays intact without truncation; dragging left locks scale mid-drag
        currentPrefs = currentPrefs.copy(readerFontSizeSp = 52)
        composeTestRule.waitForIdle()
        assertEquals(8f..52f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
        composeTestRule.onNodeWithTag(ReaderTestTags.SLIDER_FONT_SIZE).performScrollTo().performTouchInput {
            down(Offset(width * 0.92f, centerY))
            moveBy(Offset(-width * 0.55f, 0f))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTIVE_SLIDER_OPAQUE_CAPSULE).assertIsDisplayed()
        assertEquals(8f..52f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
        composeTestRule.onNodeWithTag(ReaderTestTags.SLIDER_FONT_SIZE).performTouchInput { up() }
        composeTestRule.waitForIdle()
        assertTrue(
            "Expected font size to drop below 36sp after dragging left, got ${currentPrefs.readerFontSizeSp}",
            currentPrefs.readerFontSizeSp < 36,
        )
        assertEquals(8f..36f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))

        // At absolute global max (72sp), '+' button disables cleanly
        currentPrefs = currentPrefs.copy(readerFontSizeSp = Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP)
        composeTestRule.waitForIdle()
        assertEquals(8f..72f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
        val incAtMax = composeTestRule
            .onNodeWithTag("${ReaderTestTags.SLIDER_FONT_SIZE}_inc")
            .fetchSemanticsNode()
        assertTrue(
            "Expected '+' button to be disabled at global max 72sp",
            androidx.compose.ui.semantics.SemanticsProperties.Disabled in incAtMax.config,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1024dp-h640dp")
    fun readerTypographyPanel_onMediumTablet_expandsSliderCapsAutomatically() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(Wenku8UserPreferences(readerFontSizeSp = 56))

        composeTestRule.setContent {
            Wenku8ExpressiveTheme {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 600,
                        cid = 6001,
                        novelTitle = "狼与香辛料",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 旅途的开始",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { size, line, para, edge ->
                        currentPrefs = currentPrefs.copy(
                            readerFontSizeSp = size,
                            readerLineDistanceDp = line,
                            readerParagraphDistanceDp = para,
                            readerPageEdgeDistanceDp = edge,
                        )
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        waitForFirstPage()
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()

        fun sliderRangeOf(tag: String): ClosedFloatingPointRange<Float> =
            composeTestRule
                .onNodeWithTag(tag)
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
                .range

        assertEquals(8f..56f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
        assertEquals(0f..48f, sliderRangeOf(ReaderTestTags.SLIDER_LINE_DISTANCE))
        assertEquals(0f..72f, sliderRangeOf(ReaderTestTags.SLIDER_PARAGRAPH_DISTANCE))
        assertEquals(0f..64f, sliderRangeOf(ReaderTestTags.SLIDER_PAGE_EDGE))

        // '+' at medium-tablet tier cap (56sp) can still step to 57sp
        composeTestRule.onNodeWithTag("${ReaderTestTags.SLIDER_FONT_SIZE}_inc").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(57, currentPrefs.readerFontSizeSp)
        assertEquals(8f..57f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h900dp")
    fun readerTypographyPanel_onExpandedTablet_uses72SpCapsAndWidensContinuousScrollForLargeFont() {
        runBlocking {
            seedDualColumnChapter(aid = 2495, vid = 995, cid = 9951, novelTitle = "超大平板大字号验证")
        }
        var currentPrefs by mutableStateOf(
            Wenku8UserPreferences(
                readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                readerFontSizeSp = 64,
                readerPageEdgeDistanceDp = 64,
            ),
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 2495,
                        vid = 995,
                        cid = 9951,
                        novelTitle = "超大平板大字号验证",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 大屏卷轴",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { size, line, para, edge ->
                        currentPrefs = currentPrefs.copy(
                            readerFontSizeSp = size,
                            readerLineDistanceDp = line,
                            readerParagraphDistanceDp = para,
                            readerPageEdgeDistanceDp = edge,
                        )
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).fetchSemanticsNodes().isNotEmpty()
        }
        val listBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
            .getUnclippedBoundsInRoot()
        val listWidthDp = listBounds.right.value - listBounds.left.value
        assertTrue(
            "Expected continuous scroll list at 64sp on 1280dp tablet to widen beyond 680dp (got ${listWidthDp}dp)",
            listWidthDp > 900f && listWidthDp <= 1081f,
        )

        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()

        fun sliderRangeOf(tag: String): ClosedFloatingPointRange<Float> =
            composeTestRule
                .onNodeWithTag(tag)
                .fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo]
                .range

        assertEquals(8f..72f, sliderRangeOf(ReaderTestTags.SLIDER_FONT_SIZE))
        assertEquals(0f..64f, sliderRangeOf(ReaderTestTags.SLIDER_LINE_DISTANCE))
        assertEquals(0f..96f, sliderRangeOf(ReaderTestTags.SLIDER_PARAGRAPH_DISTANCE))
        assertEquals(0f..96f, sliderRangeOf(ReaderTestTags.SLIDER_PAGE_EDGE))
    }

    @Test
    fun typographyPanel_missingDocumentsUi_showsSnackbarInsteadOfCrashing() {
        seedTwoChapterNovel()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val launchAttempts = java.util.concurrent.atomic.AtomicInteger(0)
        val throwingRegistryOwner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry: ActivityResultRegistry = object : ActivityResultRegistry() {
                override fun <I : Any?, O : Any?> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    launchAttempts.incrementAndGet()
                    throw ActivityNotFoundException("No DocumentsUI installed")
                }
            }
        }
        val storageRepo = StorageAndCacheRepository(
            database = database,
            cacheRootProvider = { context.cacheDir },
            assetRootsProvider = { listOf(context.filesDir) },
            ioDispatcher = Dispatchers.Main.immediate,
        )

        composeTestRule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides throwingRegistryOwner) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 1587,
                            vid = 501,
                            cid = 6001,
                            novelTitle = "无职转生",
                            volumeTitle = "第一卷",
                            chapterTitle = "第一章 序章",
                        ),
                        database = database,
                        catalogGateway = fakeGateway,
                        novelTocSyncRepository = tocSyncRepository,
                        storageAndCacheRepository = storageRepo,
                        preferences = Wenku8UserPreferences(),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        // Tap center to reveal HUD, then open Typography Studio.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()

        val noPickerText = context.getString(R.string.saf_file_picker_unavailable)

        // Scroll the outer verticalScroll of Typography Studio down to the asset pickers first
        // (the font chip sits inside an inner horizontalScroll row).
        composeTestRule.onNodeWithTag(ReaderTestTags.OPEN_APPEARANCE_STUDIO_BUTTON).performScrollTo()
        composeTestRule.waitForIdle()

        // 1. Custom font picker inside Reader Typography Studio
        composeTestRule.onNodeWithText(context.getString(R.string.profile_reader_font_pick))
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, launchAttempts.get())
        composeTestRule.onNodeWithText(noPickerText).assertIsDisplayed()

        // 2. Custom background picker inside live ReaderAppearanceStudioCard (#254, #122)
        composeTestRule.onNodeWithTag(ReaderTestTags.OPEN_APPEARANCE_STUDIO_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.APPEARANCE_STUDIO_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.APPEARANCE_PICK_BG_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, launchAttempts.get())
        composeTestRule.onNodeWithText(noPickerText).assertIsDisplayed()
    }

    @Test
    fun darkGlobalThemeWithParchmentPaper_keepsGlobalDarkAndLiveAppearanceStudioControlsWork() {
        seedTwoChapterNovel()
        var currentPrefs by mutableStateOf(
            Wenku8UserPreferences(
                themeMode = Wenku8ThemeMode.CARBON_NIGHT,
                readerPaperPreset = ReaderPaperPreset.CARBON_NIGHT,
                lastDayPaperPreset = ReaderPaperPreset.PARCHMENT,
            ),
        )
        var themeModeMutations = 0

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = currentPrefs.themeMode) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = currentPrefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onReaderAppearanceChanged = { appearance ->
                        currentPrefs = currentPrefs.copy(
                            readerPaperPreset = appearance.paperPreset,
                            readerCustomBackgroundPath = appearance.customBackgroundPath,
                            readerCustomBackgroundEnabled = appearance.customBackgroundEnabled,
                            readerCustomBackgroundIsDark = appearance.customBackgroundIsDark,
                            readerCustomBackgroundScrimLevel = appearance.customBackgroundScrimLevel,
                            readerDayTextColorArgb = appearance.dayTextColorArgb,
                            readerNightTextColorArgb = appearance.nightTextColorArgb,
                        )
                    },
                    onToggleReaderDayNight = {
                        currentPrefs = org.mewx.wenku8.data.local.preferences
                            .computeToggledReaderDayNightPreferences(currentPrefs)
                    },
                    onThemeModeSelected = {
                        themeModeMutations += 1
                    },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // 1. Open HUD -> Typography Studio -> pick PARCHMENT while global theme is CARBON_NIGHT (#254)
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAPER_PRESET_CHIP_PREFIX}${ReaderPaperPreset.PARCHMENT.name}")
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(ReaderPaperPreset.PARCHMENT, currentPrefs.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.CARBON_NIGHT, currentPrefs.themeMode)
        assertEquals(0, themeModeMutations)

        // HUD top bar remains dark (zero flashbang for dark-theme user reading Parchment!)
        val hudBitmap = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR)
            .captureToImage()
            .asAndroidBitmap()
        val px = hudBitmap.getPixel(hudBitmap.width / 2, hudBitmap.height / 2)
        val hudLuma = (0.299f * AndroidColor.red(px) + 0.587f * AndroidColor.green(px) + 0.114f * AndroidColor.blue(px)) / 255f
        assertTrue("Expected dark HUD over Parchment when global theme is dark, luma=$hudLuma", hudLuma < 0.30f)

        // 2. Open live ReaderAppearanceStudioCard -> switch to PURE_AMOLED -> switch to Ink tab -> pick pure_white (#122)
        composeTestRule.onNodeWithTag(ReaderTestTags.OPEN_APPEARANCE_STUDIO_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.APPEARANCE_STUDIO_CARD).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.HUD_TOP_BAR).assertCountEquals(0)

        composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAPER_PRESET_CHIP_PREFIX}${ReaderPaperPreset.PURE_AMOLED.name}")
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ReaderPaperPreset.PURE_AMOLED, currentPrefs.readerPaperPreset)

        composeTestRule.onNodeWithTag(ReaderTestTags.APPEARANCE_TAB_INK).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReaderTestTags.APPEARANCE_INK_SWATCH_PREFIX}pure_white").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0xFFFFFFFFL, currentPrefs.readerNightTextColorArgb)
        assertEquals(0L, currentPrefs.readerDayTextColorArgb)
        composeTestRule.onNodeWithTag(ReaderTestTags.APPEARANCE_TAB_INK_MODIFIED_DOT, useUnmergedTree = true)
            .assertIsDisplayed()

        // Done dismisses card cleanly and leaves global theme untouched
        composeTestRule.onNodeWithTag(ReaderTestTags.APPEARANCE_STUDIO_DONE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.APPEARANCE_STUDIO_CARD).assertCountEquals(0)
        assertEquals(Wenku8ThemeMode.CARBON_NIGHT, currentPrefs.themeMode)
        assertEquals(0, themeModeMutations)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h892dp-night")
    fun systemDarkThemeWithParchmentPaper_keepsParchmentCanvasAndDarkHudWithoutOverriding() {
        seedTwoChapterNovel()
        val prefs = Wenku8UserPreferences(
            themeMode = Wenku8ThemeMode.SYSTEM,
            readerPaperPreset = ReaderPaperPreset.PARCHMENT,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = prefs.themeMode) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = prefs,
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // Even under OS Night Mode + SYSTEM global theme, Parchment canvas renders warm parchment (bright luma > 0.55)
        val viewportBmp = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
            .captureToImage()
            .asAndroidBitmap()
        val bgPx = viewportBmp.getPixel(viewportBmp.width / 2, (viewportBmp.height * 0.85f).toInt())
        val bgLuma = (0.299f * AndroidColor.red(bgPx) + 0.587f * AndroidColor.green(bgPx) + 0.114f * AndroidColor.blue(bgPx)) / 255f
        assertTrue("Expected warm Parchment canvas under SYSTEM dark mode (#254), got luma=$bgLuma", bgLuma > 0.55f)

        // Opening HUD still uses dark global SYSTEM theme (zero flashbang!)
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        val hudBmp = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR)
            .captureToImage()
            .asAndroidBitmap()
        val hudPx = hudBmp.getPixel(hudBmp.width / 2, hudBmp.height / 2)
        val hudLuma = (0.299f * AndroidColor.red(hudPx) + 0.587f * AndroidColor.green(hudPx) + 0.114f * AndroidColor.blue(hudPx)) / 255f
        assertTrue("Expected dark HUD under SYSTEM dark mode, got luma=$hudLuma", hudLuma < 0.30f)
    }

    @Test
    fun customDarkBackgroundImageWithWhiteInk_rendersBlackCanvasAndWhiteTextWithoutBeigeWashout() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val blackBgFile = File.createTempFile("wenku8_issue122_black_bg_", ".png", context.cacheDir)
        try {
            val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
                eraseColor(AndroidColor.BLACK)
            }
            blackBgFile.outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
            bmp.recycle()

            assertTrue(analyzeCustomBackgroundIsDark(blackBgFile))

            val chapter = OrderedChapterWithVolume(
                aid = 1220,
                vid = 101,
                volumeOrder = 0,
                volumeTitle = "第一卷",
                cid = 1221,
                chapterOrder = 0,
                chapterTitle = "序章",
                isIllustrationChapter = false,
            )
            val config = ReaderLayoutConfig(
                viewportWidthPx = 412,
                viewportHeightPx = 892,
                fontSizePx = 30f,
                lineDistancePx = 10f,
                paragraphDistancePx = 12f,
                pageEdgeDistancePx = 16f,
            )
            val ast = WenkuChapterParser.parse(
                rawChapterText = "第一卷 序章\n　　黑底白字测试。",
                aid = chapter.aid,
                vid = chapter.vid,
                cid = chapter.cid,
                volumeTitle = chapter.volumeTitle,
                chapterTitle = chapter.chapterTitle,
            )
            val page = ReaderPage(
                cid = chapter.cid,
                pageIndexInChapter = 0,
                totalPagesInChapter = 1,
                startAnchor = ReadingAnchor(),
                endAnchor = ReadingAnchor(),
                characterCountOnPage = 20,
                isFullBleedArtbookPage = true,
                elements = listOf(
                    ReaderPageElement.TextLine(
                        blockIndex = 1,
                        rawStartChar = 0,
                        rawEndChar = 16,
                        text = "████████████████",
                        xPx = 40f,
                        topYPx = 220f,
                        baselineYPx = 248f,
                        heightPx = 34f,
                        fontSizePx = 30f,
                    ),
                ),
            )
            val snapshot = ReaderWindowSnapshot(
                aid = chapter.aid,
                orderedToc = listOf(chapter),
                currentTocIndex = 0,
                currentSlot = ChapterWindowSlot.Loaded(
                    chapter = chapter,
                    layout = PaginatedChapterLayout(ast = ast, config = config, pages = listOf(page)),
                ),
                layoutConfig = config,
                activeVirtualPageIndex = 0,
            )
            val palette = resolveReaderVisualPalette(
                appearance = org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig(
                    paperPreset = ReaderPaperPreset.PARCHMENT,
                    customBackgroundPath = blackBgFile.absolutePath,
                    customBackgroundEnabled = true,
                    customBackgroundIsDark = true,
                    customBackgroundScrimLevel = org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel.NONE,
                    nightTextColorArgb = 0xFFFFFFFFL,
                ),
                isEinkMode = false,
                customFontPath = "",
            )

            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                    val pagerState = rememberPagerState(initialPage = 0) { snapshot.totalVirtualPages }
                    ReaderViewportHost(
                        pageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                        snapshot = snapshot,
                        pagerState = pagerState,
                        palette = palette,
                        fontSizeSp = 30,
                        lineDistanceDp = 10,
                        paragraphDistanceDp = 12,
                        pageEdgeDistanceDp = 16,
                        contentSafeInsets = WindowInsets(0, 0, 0, 0),
                        onTapZoneAction = {},
                        onIllustrationClicked = { _, _ -> },
                        onContinuousScrollAnchorChanged = { _, _ -> },
                        onRequestNextChapterInContinuousMode = {},
                        onRequestPrevChapterInContinuousMode = {},
                        onRetryFailedSlot = {},
                        onOpenNetworkDiagnostics = {},
                    )
                }
            }
            composeTestRule.waitForIdle()

            val rendered = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
                .captureToImage()
                .asAndroidBitmap()
            // Background area well below text must stay dark (no beige/light washout!)
            val bgPx = rendered.getPixel(rendered.width / 2, (rendered.height * 0.80f).toInt())
            val bgLuma = (AndroidColor.red(bgPx) + AndroidColor.green(bgPx) + AndroidColor.blue(bgPx)) / 3
            assertTrue("Expected dark background under black custom wallpaper (#122), got luma=$bgLuma", bgLuma < 35)

            // Text line area [220..258] must contain crisp bright white ink pixels!
            var brightWhitePixels = 0
            for (y in 215 until minOf(270, rendered.height)) {
                for (x in 35 until minOf(rendered.width - 20, 380)) {
                    val p = rendered.getPixel(x, y)
                    if (AndroidColor.red(p) > 220 && AndroidColor.green(p) > 220 && AndroidColor.blue(p) > 220) {
                        brightWhitePixels++
                    }
                }
            }
            assertTrue("Expected bright white text pixels over black custom wallpaper (#122), got $brightWhitePixels", brightWhitePixels > 50)
        } finally {
            blackBgFile.delete()
        }
    }

    @Test
    fun externalBookmarkPeek_pagedMode_preservesProgressOnPageFlipAndExit_andHighlightsParagraph() {
        seedTwoChapterNovel()
        val originalUpdatedAtMs = 123_456L
        runBlocking {
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1587,
                    vid = 501,
                    cid = 6002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二章 异世界",
                    paragraphIndex = 12,
                    charOffset = 3,
                    progressPermille = 600,
                    updatedAtMs = originalUpdatedAtMs,
                ),
            )
        }
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
        var exitCount = 0

        composeTestRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
                ?.onBackPressedDispatcher
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                        initialParagraphIndex = 6,
                        initialCharOffset = 0,
                        preserveReadingProgress = true,
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = { exitCount += 1 },
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON).assertIsDisplayed()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(
                    "${ReaderTestTags.FOCAL_HIGHLIGHTED_BLOCK_PREFIX}6",
                    useUnmergedTree = true,
                )
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Flip forward to read surrounding context -> DB reading_progress must stay untouched
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(Offset(width * 0.88f, centerY))
        }
        composeTestRule.waitForIdle()

        val afterFlip = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertNotNull(afterFlip)
        assertEquals(6002, afterFlip!!.cid)
        assertEquals(12, afterFlip.paragraphIndex)
        assertEquals(3, afterFlip.charOffset)
        assertEquals(originalUpdatedAtMs, afterFlip.updatedAtMs)

        // Pressing Back from an external Bookmarks Hub launch exits directly while keeping origin safe
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeTestRule.waitForIdle()
        assertEquals(1, exitCount)
        val afterExit = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertEquals(6002, afterExit!!.cid)
        assertEquals(12, afterExit.paragraphIndex)
        assertEquals(originalUpdatedAtMs, afterExit.updatedAtMs)
    }

    @Test
    fun externalBookmarkPeek_continuousScrollMode_preservesProgressOnScrub_andCommitsWhenConfirmed() {
        seedTwoChapterNovel()
        val originalUpdatedAtMs = 234_567L
        runBlocking {
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1587,
                    vid = 501,
                    cid = 6002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二章 异世界",
                    paragraphIndex = 12,
                    charOffset = 0,
                    progressPermille = 600,
                    updatedAtMs = originalUpdatedAtMs,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                        initialParagraphIndex = 4,
                        initialCharOffset = 0,
                        preserveReadingProgress = true,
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
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertIsDisplayed()

        // Tap center -> HUD opens and shows full-context Bookmark Peek banner instead of compact pill
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_HUD_BANNER).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)

        // Scrub slider while in peek mode -> reading_progress remains frozen and no 5s undo pill pops
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_SCRUBBER_SLIDER).performTouchInput {
            down(Offset(width * 0.1f, centerY))
            moveTo(Offset(width * 0.8f, centerY))
            up()
        }
        composeTestRule.waitForIdle()

        val afterScrub = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertEquals(6002, afterScrub!!.cid)
        assertEquals(originalUpdatedAtMs, afterScrub.updatedAtMs)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.UNDO_JUMP_PILL).assertCountEquals(0)

        // Explicitly confirm "从此继续阅读" -> commits current Chapter 1 position and exits peek mode
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_HUD_BANNER).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)
        val afterCommit = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertEquals(6001, afterCommit!!.cid)
    }

    @Test
    fun externalBookmarkPeek_returnToOrigin_restoresOriginChapterAndResumesNormalPersistence() {
        seedTwoChapterNovel()
        runBlocking {
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1587,
                    vid = 501,
                    cid = 6002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二章 异世界",
                    paragraphIndex = 10,
                    charOffset = 0,
                    progressPermille = 500,
                    updatedAtMs = 345_678L,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                        initialParagraphIndex = 3,
                        initialCharOffset = 0,
                        preserveReadingProgress = true,
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Click "返回原进度" -> exits peek mode and returns to Chapter 2 (6002)
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)
        assertEquals(6002, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })

        // Subsequent normal chapter navigation persists again as normal reading
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_PREV_CHAPTER_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(6001, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })
    }

    @Test
    fun externalBookmarkPeek_withoutPriorProgress_doesNotCreateHistoryUntilCommitted() {
        seedTwoChapterNovel()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                        initialParagraphIndex = 5,
                        initialCharOffset = 0,
                        preserveReadingProgress = true,
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON).assertCountEquals(0)
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON).assertIsDisplayed()

        // Flip forward while peeking -> still zero reading_progress row created
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(Offset(width * 0.88f, centerY))
        }
        composeTestRule.waitForIdle()
        assertNull(runBlocking { database.readingProgressDao().getProgressForNovel(1587) })

        // Explicitly commit -> now writes reading_progress cleanly
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON).performClick()
        composeTestRule.waitForIdle()
        val committed = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertNotNull(committed)
        assertEquals(6001, committed!!.cid)
    }

    @Test
    fun inReaderBookmarkSheet_sequentialJumpsPreserveOriginalProgress_andSystemBackReturnsToOriginFirst() {
        seedTwoChapterNovel()
        runBlocking {
            database.bookmarkNoteDao().upsertBookmarkNote(
                BookmarkNoteEntity(
                    id = 701L,
                    aid = 1587,
                    vid = 501,
                    cid = 6001,
                    chapterTitle = "第一卷 · 第一章 序章",
                    startParagraph = 3,
                    startChar = 0,
                    endParagraph = 3,
                    endChar = 10,
                    snippetText = "书签甲摘录",
                    createdAtMs = 2_000L,
                ),
            )
            database.bookmarkNoteDao().upsertBookmarkNote(
                BookmarkNoteEntity(
                    id = 702L,
                    aid = 1587,
                    vid = 501,
                    cid = 6001,
                    chapterTitle = "第一卷 · 第一章 序章",
                    startParagraph = 14,
                    startChar = 0,
                    endParagraph = 14,
                    endChar = 10,
                    snippetText = "书签乙摘录",
                    createdAtMs = 1_000L,
                ),
            )
        }
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
        var exitCount = 0

        composeTestRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
                ?.onBackPressedDispatcher
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6002,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第二章 异世界",
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = { exitCount += 1 },
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()
        assertEquals(6002, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)

        // 1. Open Bookmarks Sheet -> jump to Bookmark A (cid = 6001, paragraph 3)
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_BOOKMARKS).performClick()
        composeTestRule.onNodeWithTag("${ReaderTestTags.BOOKMARK_ITEM_PREFIX}0").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertIsDisplayed()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.UNDO_JUMP_PILL).assertCountEquals(0)
        assertEquals(6002, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })

        // 2. While still peeking, open Bookmarks Sheet again -> jump to Bookmark B (cid = 6001, paragraph 14)
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_BOOKMARKS).performClick()
        composeTestRule.onNodeWithTag("${ReaderTestTags.BOOKMARK_ITEM_PREFIX}1").performClick()
        composeTestRule.waitForIdle()

        assertEquals(6002, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })

        // 3. First system Back returns to original Chapter 2 instead of closing the reader
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeTestRule.waitForIdle()
        assertEquals(0, exitCount)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)
        assertEquals(6002, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })

        // 4. Second system Back exits the reader cleanly
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        composeTestRule.waitForIdle()
        assertEquals(1, exitCount)
    }

    @Test
    fun bookmarkPeek_minimizePillHidesFloatingChromeWhilePreservingProgress_andHudRestoresBanner() {
        seedTwoChapterNovel()
        val originalUpdatedAtMs = 555_000L
        runBlocking {
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1587,
                    vid = 501,
                    cid = 6002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二章 异世界",
                    paragraphIndex = 8,
                    charOffset = 0,
                    progressPermille = 400,
                    updatedAtMs = originalUpdatedAtMs,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                        initialParagraphIndex = 4,
                        initialCharOffset = 0,
                        preserveReadingProgress = true,
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_MINIMIZE_BUTTON)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Minimize compact pill -> unobstructed immersive canvas while progress stays frozen
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_MINIMIZE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)

        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(Offset(width * 0.88f, centerY))
        }
        composeTestRule.waitForIdle()
        val afterFlip = runBlocking { database.readingProgressDao().getProgressForNovel(1587) }
        assertEquals(6002, afterFlip!!.cid)
        assertEquals(originalUpdatedAtMs, afterFlip.updatedAtMs)

        // Tap center to reveal HUD -> full Bookmark Peek banner is always accessible
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_HUD_BANNER).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_RETURN_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.BOOKMARK_PEEK_COMMIT_BUTTON).assertIsDisplayed()
    }

    @Test
    fun bookmarkPeek_startingTts_exitsPeekModeAndCommitsCurrentPosition() {
        seedTwoChapterNovel()
        runBlocking {
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1587,
                    vid = 501,
                    cid = 6002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二章 异世界",
                    paragraphIndex = 8,
                    charOffset = 0,
                    progressPermille = 400,
                    updatedAtMs = 777_000L,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
                        initialParagraphIndex = 4,
                        initialCharOffset = 0,
                        preserveReadingProgress = true,
                    ),
                    database = database,
                    catalogGateway = fakeGateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Open HUD and start TTS from the peeked chapter -> exits peek mode and commits progress
        composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TTS).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_PILL).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.BOOKMARK_PEEK_HUD_BANNER).assertCountEquals(0)
        assertEquals(6001, runBlocking { database.readingProgressDao().getProgressForNovel(1587)?.cid })
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun continuousScrollMode_edgeToEdgeFullScreenScroll_hidesBannersFramesStartRestoresAndScrollsIntoCutout() {
        val chapterMeta = OrderedChapterWithVolume(
            aid = 2910,
            vid = 910,
            cid = 9101,
            volumeOrder = 0,
            chapterOrder = 0,
            volumeTitle = "第七卷 立颖小学篇",
            chapterTitle = "第三话 全屏卷轴验证",
            isIllustrationChapter = false,
        )
        val longBody = buildString {
            append("第七卷 立颖小学篇 第三话 全屏卷轴验证\r\n\r\n")
            for (i in 1..40) {
                append("　　卷轴段落${i}：这是一段用于验证上下卷轴全屏通屏滚动、打孔区起止框定以及中段滑入打孔区能力的测试正文内容。\r\n")
            }
        }
        val ast = WenkuChapterParser.parse(
            cid = chapterMeta.cid,
            volumeTitle = chapterMeta.volumeTitle,
            chapterTitle = chapterMeta.chapterTitle,
            rawChapterText = longBody,
        )
        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val layout = paginator.paginate(
            ast = ast,
            config = ReaderLayoutConfig(
                viewportWidthPx = 1080,
                viewportHeightPx = 2200,
                fontSizePx = 54f,
                lineDistancePx = 24f,
                paragraphDistancePx = 30f,
                pageEdgeDistancePx = 36f,
            ),
        )
        val snapshot = ReaderWindowSnapshot(
            aid = chapterMeta.aid,
            orderedToc = listOf(chapterMeta),
            currentTocIndex = 0,
            currentSlot = ChapterWindowSlot.Loaded(chapterMeta, layout),
            activeVirtualPageIndex = 0,
        )
        val palette = resolveReaderVisualPalette(
            paperPreset = ReaderPaperPreset.PARCHMENT,
            isEinkMode = false,
            customBackgroundPath = "",
            customFontPath = "",
        )
        val topCutoutDp = 40.dp
        val leftCutoutOrWaterfallDp = 24.dp
        val pageEdgeDp = 12
        var isMultiWindow by mutableStateOf(false)
        var jumpCommand by mutableStateOf<ContinuousScrollJumpCommand?>(null)
        var hudToggleCount = 0

        composeTestRule.setContent {
            val density = LocalDensity.current
            val largeCornerPx = with(density) { 44.dp.toPx() }
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val pagerState = rememberPagerState(initialPage = 0) { snapshot.totalVirtualPages.coerceAtLeast(1) }
                ReaderViewportHost(
                    pageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                    snapshot = snapshot,
                    pagerState = pagerState,
                    palette = palette,
                    fontSizeSp = 18,
                    lineDistanceDp = 8,
                    paragraphDistanceDp = 10,
                    pageEdgeDistanceDp = pageEdgeDp,
                    continuousScrollJumpCommand = jumpCommand,
                    contentSafeInsets = WindowInsets(
                        left = leftCutoutOrWaterfallDp,
                        top = topCutoutDp,
                        right = 0.dp,
                        bottom = 0.dp,
                    ),
                    isInMultiWindowMode = isMultiWindow,
                    displayCornerRadiiPx = ReaderDisplayCornerRadiiPx(
                        topLeftPx = largeCornerPx,
                        topRightPx = largeCornerPx,
                        bottomLeftPx = largeCornerPx,
                        bottomRightPx = largeCornerPx,
                    ),
                    onTapZoneAction = { action ->
                        if (action == ReaderTapZoneAction.TOGGLE_HUD) hudToggleCount += 1
                    },
                    onIllustrationClicked = { _, _ -> },
                    onContinuousScrollAnchorChanged = { _, _ -> },
                    onRequestNextChapterInContinuousMode = {},
                    onRequestPrevChapterInContinuousMode = {},
                    onRetryFailedSlot = {},
                    onOpenNetworkDiagnostics = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        val viewport = composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).getUnclippedBoundsInRoot()
        val listBounds = composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).getUnclippedBoundsInRoot()

        // 1. No persistent header/footer/clock banners in CONTINUOUS_SCROLL reading mode (#291).
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertCountEquals(0)

        // 2. Fullscreen LazyColumn spans full vertical screen height (0..H, including 40dp top cutout),
        //    while respecting horizontal safe inset (24dp left cutout/waterfall).
        assertEquals(viewport.top.value, listBounds.top.value, 1.5f)
        assertEquals(viewport.bottom.value, listBounds.bottom.value, 1.5f)
        assertEquals(
            "Horizontal safe inset must still protect left cutout / curved flank",
            leftCutoutOrWaterfallDp.value,
            (listBounds.left - viewport.left).value,
            1.5f,
        )

        // 3. Initial chapter title rests framed below 40dp top cutout + 12dp pageEdge (+ 8dp TitleBlock top padding = 60dp)!
        val titleStartBounds = composeTestRule
            .onNodeWithText("第七卷 立颖小学篇 第三话 全屏卷轴验证", substring = true)
            .getUnclippedBoundsInRoot()
        assertEquals(
            "Chapter start title must sit cleanly below top cutout + pageEdge + TitleBlock top padding (60dp)",
            topCutoutDp.value + pageEdgeDp + 8f,
            (titleStartBounds.top - viewport.top).value,
            2.0f,
        )

        // 4. Scrolling up allows prose to travel naturally INTO the 40dp top cutout band (top < 40dp)!
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput {
            swipeUp(
                startY = bottom * 0.72f,
                endY = bottom * 0.56f,
                durationMillis = 120L,
            )
        }
        composeTestRule.waitForIdle()
        val scrolledAnyBlockInCutoutBand = (1..8).any { i ->
            val nodes = composeTestRule
                .onAllNodesWithText("卷轴段落${i}：", substring = true)
                .fetchSemanticsNodes()
            nodes.any { node ->
                val topDp = node.boundsInRoot.top / composeTestRule.density.density
                val bottomDp = node.boundsInRoot.bottom / composeTestRule.density.density
                val viewportTopDp = viewport.top.value
                bottomDp > viewportTopDp && topDp < viewportTopDp + topCutoutDp.value
            }
        }
        assertTrue(
            "Active vertical scrolling must allow prose to flow through the top 40dp cutout area",
            scrolledAnyBlockInCutoutBand,
        )

        // 5. Programmatic jump / restored reading anchor frames the target block cleanly below top cutout + pageEdge!
        composeTestRule.runOnIdle {
            jumpCommand = ContinuousScrollJumpCommand(
                revision = 1L,
                cid = chapterMeta.cid,
                paragraphIndex = 12,
                animated = false,
            )
        }
        composeTestRule.waitForIdle()
        val jumpedBounds = composeTestRule
            .onNodeWithText("卷轴段落12：", substring = true)
            .getUnclippedBoundsInRoot()
        assertEquals(
            "Restored / jumped paragraph must rest cleanly below top cutout + pageEdge (52dp)",
            topCutoutDp.value + pageEdgeDp,
            (jumpedBounds.top - viewport.top).value,
            2.5f,
        )

        // 6. Tapping center still toggles HUD normally.
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        assertEquals(1, hudToggleCount)

        // 7. Multi-window mode keeps LazyColumn inset inside permanent system bars (no bleed under multi-window bars).
        composeTestRule.runOnIdle { isMultiWindow = true }
        composeTestRule.waitForIdle()
        val multiWindowListBounds = composeTestRule
            .onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
            .getUnclippedBoundsInRoot()
        assertEquals(
            "Multi-window mode must keep LazyColumn strictly below visible top system bar",
            topCutoutDp.value,
            (multiWindowListBounds.top - viewport.top).value,
            1.5f,
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun continuousScrollMode_typographyPanelShowsScrollNote_andLiveCalibrationTemporarilyShowsGuides() {
        seedTwoChapterNovel()
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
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
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        // Normal scroll reading has zero caption banners.
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)

        // Open HUD -> Typography panel -> verify continuous-scroll explanatory note appears.
        composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithTag(ReaderTestTags.OPEN_CAPTION_CALIBRATION_BUTTON)
            .performScrollTo()
        composeTestRule
            .onNodeWithText("上下卷轴采用沉浸全屏滚动，信息栏仅在分页模式显示")
            .assertIsDisplayed()

        // Tapping "调整" opens calibration card and temporarily mounts transparent preview guides.
        composeTestRule.onNodeWithTag(ReaderTestTags.OPEN_CAPTION_CALIBRATION_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertIsDisplayed()

        // Closing calibration removes temporary preview guides cleanly back to bannerless scroll.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
            click(Offset(width * 0.5f, height * 0.18f))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag(ReaderTestTags.CAPTION_CALIBRATION_CARD).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertCountEquals(0)
        composeTestRule.onAllNodesWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertCountEquals(0)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h915dp")
    fun nonContinuousScrollModes_allFivePreserveRunningCaptionsAndPagedLayoutUnchanged() {
        seedTwoChapterNovel()
        val nonScrollModes = listOf(
            ReaderPageTurnMode.COVER_SLIDE,
            ReaderPageTurnMode.SIMULATION_CURL,
            ReaderPageTurnMode.SPRING_SLIDE,
            ReaderPageTurnMode.VERTICAL_BUNKOBON,
            ReaderPageTurnMode.EINK_INSTANT,
        )
        assertEquals(
            "Every ReaderPageTurnMode except CONTINUOUS_SCROLL must be covered",
            ReaderPageTurnMode.entries.size - 1,
            nonScrollModes.size,
        )

        var activeMode by mutableStateOf(nonScrollModes.first())
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 1587,
                        vid = 501,
                        cid = 6001,
                        novelTitle = "无职转生",
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 序章",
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
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        nonScrollModes.forEach { mode ->
            composeTestRule.runOnIdle { activeMode = mode }
            composeTestRule.waitUntil(5_000) {
                composeTestRule
                    .onAllNodesWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER)
                    .fetchSemanticsNodes()
                    .isNotEmpty() &&
                    composeTestRule
                        .onAllNodesWithTag(ReaderTestTags.READER_HEADER_CAPTION)
                        .fetchSemanticsNodes()
                        .isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_CAPTION).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_CAPTION).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ReaderTestTags.READER_HEADER_TITLE_LABEL).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ReaderTestTags.READER_FOOTER_PROGRESS_LABEL).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ReaderTestTags.READER_CLOCK_LABEL).assertIsDisplayed()
            composeTestRule.onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).assertCountEquals(0)
        }
    }
}

private class ControlledLifecycleOwner(initialState: Lifecycle.State) : LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply {
        currentState = initialState
    }

    override val lifecycle: Lifecycle
        get() = registry

    fun handleEvent(event: Lifecycle.Event) {
        registry.handleLifecycleEvent(event)
    }
}

private class ManualQueueCoroutineDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        synchronized(queue) {
            queue.addLast(block)
        }
    }

    fun pendingCount(): Int = synchronized(queue) { queue.size }

    fun drainAll() {
        while (true) {
            val next = synchronized(queue) { queue.removeFirstOrNull() } ?: break
            next.run()
        }
    }
}

private class FakeUnifiedReaderGateway : WenkuCatalogGateway {
    override val isApiConfigured: Boolean = true
    val customChapterResults = mutableMapOf<Int, WenkuApiResult<String>>()
    val gatedChapterResponses = mutableMapOf<Int, CompletableDeferred<String>>()
    val fetchCountByCid = mutableMapOf<Int, Int>()

    override fun resolveCoverUrl(aid: Int): String = ""

    override suspend fun downloadBinaryBytes(url: String): ByteArray? = null

    override suspend fun fetchNovelListPage(
        sortedBy: Wenku8API.NovelSortedBy,
        pageNumber: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<ParsedNovelListPage> = WenkuApiResult.ApiNotConfigured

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
    ): WenkuApiResult<String> = WenkuApiResult.ApiNotConfigured

    override suspend fun fetchNovelVolumeToc(
        aid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<List<ParsedVolumeToc>> = WenkuApiResult.ApiNotConfigured

    override suspend fun fetchChapterContent(
        aid: Int,
        cid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<String> {
        fetchCountByCid[cid] = (fetchCountByCid[cid] ?: 0) + 1
        customChapterResults[cid]?.let { return it }
        val gate = gatedChapterResponses[cid] ?: return WenkuApiResult.ApiNotConfigured
        return WenkuApiResult.Success(gate.await())
    }

    override suspend fun fetchCloudBookshelf(
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.Success(emptyList())
}
