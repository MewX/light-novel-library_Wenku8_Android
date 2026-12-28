package org.mewx.wenku8.ui.reader

import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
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
import org.mewx.wenku8.reader.engine.DeterministicCellLineBreaker
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.tts.KnownTtsEngineCatalog
import org.mewx.wenku8.tts.RoomTtsChapterRepository
import org.mewx.wenku8.tts.TtsInitResult
import org.mewx.wenku8.tts.TtsPlaybackConfig
import org.mewx.wenku8.tts.TtsPlaybackCoordinator
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ReaderIssue285ControlsAndHudTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: Wenku8Database
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var gateway: NoOpCatalogGateway

    @Before
    fun setUp() {
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            Wenku8Database::class.java,
        )
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        tocSyncRepository = NovelTocSyncRepository(database)
        gateway = NoOpCatalogGateway()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun sideCapsules_responsiveLayoutSpec_adaptsAcrossNarrowLandscapeAndTabletPanes() {
        val microHeight = resolveReaderSideCapsuleLayoutSpec(
            availableHeightDp = 100.dp,
            paneWidthDp = 412.dp,
            hasDualCapsules = true,
        )
        assertEquals(ReaderSideCapsuleTier.HIDDEN, microHeight.tier)
        assertFalse(microHeight.isVisible)

        val microWidthDual = resolveReaderSideCapsuleLayoutSpec(
            availableHeightDp = 280.dp,
            paneWidthDp = 240.dp,
            hasDualCapsules = true,
        )
        assertEquals(ReaderSideCapsuleTier.HIDDEN, microWidthDual.tier)

        val landscapeTight = resolveReaderSideCapsuleLayoutSpec(
            availableHeightDp = 140.dp,
            paneWidthDp = 740.dp,
            hasDualCapsules = false,
        )
        assertEquals(ReaderSideCapsuleTier.COMPACT, landscapeTight.tier)
        assertFalse(landscapeTight.showValueText)
        assertFalse(landscapeTight.showQuickToggleButton)
        assertTrue(landscapeTight.trackHeightDp >= 52.dp)

        val shortSplitPane = resolveReaderSideCapsuleLayoutSpec(
            availableHeightDp = 185.dp,
            paneWidthDp = 340.dp,
            hasDualCapsules = true,
        )
        assertEquals(ReaderSideCapsuleTier.COMPACT, shortSplitPane.tier)
        assertFalse(shortSplitPane.showValueText)
        assertTrue(shortSplitPane.showQuickToggleButton)
        assertEquals(48.dp, shortSplitPane.capsuleWidthDp)

        val standardPhone = resolveReaderSideCapsuleLayoutSpec(
            availableHeightDp = 420.dp,
            paneWidthDp = 412.dp,
            hasDualCapsules = true,
        )
        assertEquals(ReaderSideCapsuleTier.STANDARD, standardPhone.tier)
        assertTrue(standardPhone.showValueText)
        assertTrue(standardPhone.showQuickToggleButton)
        assertEquals(156.dp, standardPhone.trackHeightDp)
        assertEquals(10.dp, standardPhone.edgeMarginDp)

        val tablet = resolveReaderSideCapsuleLayoutSpec(
            availableHeightDp = 640.dp,
            paneWidthDp = 840.dp,
            hasDualCapsules = true,
        )
        assertEquals(ReaderSideCapsuleTier.STANDARD, tablet.tier)
        assertEquals(16.dp, tablet.edgeMarginDp)
        assertEquals(156.dp, tablet.trackHeightDp)
    }

    @Test
    fun hudToggle_showsAndHidesNavigationBarAlongsideStatusBar_withoutReflowingNovelContent() {
        seedMultiChapterNovel(aid = 9851, firstCid = 98511, chapterCount = 5)
        var hostActivity: Activity? = null

        composeTestRule.setContent {
            hostActivity = LocalContext.current.findHostActivity()
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 9851,
                        novelTitle = "导航栏零重排测试",
                        vid = 98510,
                        volumeTitle = "第一卷",
                        cid = 98511,
                        chapterTitle = "第一章 正文",
                    ),
                    database = database,
                    catalogGateway = gateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000L) {
            composeTestRule.onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        val window = requireNotNull(hostActivity?.window)
        val initialCanvasBounds = composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
            .getUnclippedBoundsInRoot()

        // While reading (HUD hidden): both status bar and navigation bar are hidden.
        ViewCompat.getRootWindowInsets(window.decorView)?.let { insets ->
            assertFalse(insets.isVisible(WindowInsetsCompat.Type.statusBars()))
            assertFalse(insets.isVisible(WindowInsetsCompat.Type.navigationBars()))
        }

        // Open HUD via center tap -> status bar AND navigation bar (3-button bar) both become visible
        // WITHOUT resizing or reflowing the page canvas!
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR).assertIsDisplayed()

        ViewCompat.getRootWindowInsets(window.decorView)?.let { insets ->
            assertTrue(insets.isVisible(WindowInsetsCompat.Type.statusBars()))
            assertTrue(insets.isVisible(WindowInsetsCompat.Type.navigationBars()))
        }
        val hudOpenCanvasBounds = composeTestRule
            .onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
            .getUnclippedBoundsInRoot()
        assertEquals("Opening HUD must not resize/reflow novel canvas width", initialCanvasBounds.width, hudOpenCanvasBounds.width)
        assertEquals("Opening HUD must not resize/reflow novel canvas height", initialCanvasBounds.height, hudOpenCanvasBounds.height)

        // Close HUD via center tap -> both bars hide again with zero reflow.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.waitForIdle()
        ViewCompat.getRootWindowInsets(window.decorView)?.let { insets ->
            assertFalse(insets.isVisible(WindowInsetsCompat.Type.statusBars()))
            assertFalse(insets.isVisible(WindowInsetsCompat.Type.navigationBars()))
        }
    }

    @Test
    fun systemBack_withBareHudOpenExitsReaderDirectly_whileSubPanelClosesFirst() {
        seedMultiChapterNovel(aid = 9854, firstCid = 98541, chapterCount = 3)
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
        var exitCount = 0

        composeTestRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
                ?.onBackPressedDispatcher
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 9854,
                        novelTitle = "三大键返回退出测试",
                        vid = 98540,
                        volumeTitle = "第一卷",
                        cid = 98541,
                        chapterTitle = "第一章 正文",
                    ),
                    database = database,
                    catalogGateway = gateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = { exitCount += 1 },
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000L) {
            composeTestRule.onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        // 1. Open HUD + Typography sub-panel -> first Back closes only the Typography panel,
        // keeping the reader open with bare HUD still visible.
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TYPOGRAPHY).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).assertIsDisplayed()

        composeTestRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeTestRule.waitForIdle()
        assertEquals("Back from typography panel must NOT exit reader", 0, exitCount)
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ReaderTestTags.TYPOGRAPHY_PANEL).fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR).assertIsDisplayed()

        // 2. With only bare HUD open (showing the 3-button nav bar), pressing Back exits the reader directly!
        composeTestRule.runOnIdle { requireNotNull(backDispatcher).onBackPressed() }
        composeTestRule.waitForIdle()
        assertEquals("Back while bare HUD is visible must exit reader directly", 1, exitCount)
    }

    @Test
    fun tocSheet_locksSheetDragGestures_andDismissesOnExplicitCloseButton() {
        seedMultiChapterNovel(aid = 9852, firstCid = 98521, chapterCount = 6)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                UnifiedReaderScreen(
                    launchRequest = ReaderLaunchRequest(
                        aid = 9852,
                        novelTitle = "目录禁拖测试",
                        vid = 98520,
                        volumeTitle = "第一卷",
                        cid = 98521,
                        chapterTitle = "第一章 正文",
                    ),
                    database = database,
                    catalogGateway = gateway,
                    novelTocSyncRepository = tocSyncRepository,
                    preferences = Wenku8UserPreferences(readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE),
                    onReaderTypographyChanged = { _, _, _, _ -> },
                    onNavigateBack = {},
                    lineBreaker = DeterministicCellLineBreaker,
                    ioDispatcher = Dispatchers.Main.immediate,
                    computeDispatcher = Dispatchers.Main.immediate,
                )
            }
        }

        composeTestRule.waitUntil(5_000L) {
            composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
        composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TOC).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_CLOSE_BUTTON).assertIsDisplayed()
        val headerBeforeDrag = composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE)
            .getUnclippedBoundsInRoot()

        // 1. Swiping down on the TOC header must NOT move or dismiss the sheet.
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE).performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 320f)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE).assertIsDisplayed()
        val headerAfterHeaderDrag = composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE)
            .getUnclippedBoundsInRoot()
        assertEquals(
            "TOC header position must stay completely immovable when swiping down on header",
            headerBeforeDrag.top,
            headerAfterHeaderDrag.top,
        )

        // 2. Swiping down on the top chapter row inside the LazyColumn must NOT drag the sheet window.
        composeTestRule.onNodeWithTag("${ReaderTestTags.TOC_CHAPTER_ITEM_PREFIX}98521").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 360f)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE).assertIsDisplayed()
        val headerAfterListDrag = composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE)
            .getUnclippedBoundsInRoot()
        assertEquals(
            "TOC header position must stay completely immovable when pulling down from top of list",
            headerBeforeDrag.top,
            headerAfterListDrag.top,
        )

        // 3. Tapping non-clickable header whitespace must NOT leak through to the scrim.
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE).performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_HEADER_TITLE).assertIsDisplayed()

        // 4. Tapping the explicit header close `×` button dismisses TOC cleanly.
        composeTestRule.onNodeWithTag(ReaderTestTags.TOC_CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(ReaderTestTags.TOC_SHEET).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun hudSideCapsules_brightnessAndTtsVolume_adjustIndependentlyAndRestoreBrightnessOnExit() {
        seedMultiChapterNovel(aid = 9853, firstCid = 98531, chapterCount = 3)
        var isInReader by mutableStateOf(true)
        var hostActivity: Activity? = null
        val fakeVolumeBridge = FakeMediaVolumeBridge(initialFraction = 0.6f)
        val fakeEngine = IdleSpeechAdapter()
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 50_000L },
        )

        try {
            composeTestRule.setContent {
                hostActivity = LocalContext.current.findHostActivity()
                CompositionLocalProvider(LocalReaderMediaVolumeBridgeOverride provides fakeVolumeBridge) {
                    Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                        if (isInReader) {
                            UnifiedReaderScreen(
                                launchRequest = ReaderLaunchRequest(
                                    aid = 9853,
                                    novelTitle = "亮度音量双胶囊测试",
                                    vid = 98530,
                                    volumeTitle = "第一卷",
                                    cid = 98531,
                                    chapterTitle = "第一章 正文",
                                ),
                                database = database,
                                catalogGateway = gateway,
                                novelTocSyncRepository = tocSyncRepository,
                                preferences = Wenku8UserPreferences(readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE),
                                onReaderTypographyChanged = { _, _, _, _ -> },
                                onNavigateBack = { isInReader = false },
                                lineBreaker = DeterministicCellLineBreaker,
                                ttsPlaybackCoordinator = coordinator,
                                ioDispatcher = Dispatchers.Main.immediate,
                                computeDispatcher = Dispatchers.Main.immediate,
                            )
                        }
                    }
                }
            }

            composeTestRule.waitUntil(5_000L) {
                composeTestRule.onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0")
                    .fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Open HUD without TTS: ONLY left Brightness capsule is shown, Volume capsule is hidden!
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BRIGHTNESS_CAPSULE).assertIsDisplayed()
            composeTestRule.onNodeWithText("亮度").assertIsDisplayed()
            assertEquals(
                0,
                composeTestRule.onAllNodesWithTag(ReaderTestTags.HUD_VOLUME_CAPSULE).fetchSemanticsNodes().size,
            )

            // Tap near top of Brightness slider -> sets high manual brightness on Activity window.
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BRIGHTNESS_SLIDER).performTouchInput {
                click(Offset(centerX, height * 0.15f))
            }
            composeTestRule.waitForIdle()
            val highBrightness = hostActivity?.window?.attributes?.screenBrightness ?: -1f
            assertTrue("Expected high manual brightness (> 0.75f), got $highBrightness", highBrightness > 0.75f)

            // Tap Auto-Brightness toggle -> restores BRIGHTNESS_OVERRIDE_NONE (-1f).
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BRIGHTNESS_AUTO_BUTTON).performClick()
            composeTestRule.waitForIdle()
            assertEquals(
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                hostActivity?.window?.attributes?.screenBrightness ?: 0f,
                0.001f,
            )

            // Set manual brightness again before starting TTS + exiting reader to verify exit cleanup!
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BRIGHTNESS_SLIDER).performTouchInput {
                click(Offset(centerX, height * 0.25f))
            }
            composeTestRule.waitForIdle()
            assertTrue((hostActivity?.window?.attributes?.screenBrightness ?: -1f) > 0.6f)

            // 2. Start TTS from toolbar (closes HUD), then reopen HUD -> BOTH capsules appear on opposite sides!
            composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TTS).performClick()
            composeTestRule.waitUntil(5_000L) { coordinator.uiState.value.isSessionOpen }
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput { click(center) }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BRIGHTNESS_CAPSULE).assertIsDisplayed()
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_VOLUME_CAPSULE).assertIsDisplayed()
            composeTestRule.onNodeWithText("亮度").assertIsDisplayed()
            composeTestRule.onNodeWithText("音量").assertIsDisplayed()

            val brightnessBounds = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BRIGHTNESS_CAPSULE)
                .getUnclippedBoundsInRoot()
            val volumeBounds = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_VOLUME_CAPSULE)
                .getUnclippedBoundsInRoot()
            val topHudBounds = composeTestRule.onNodeWithTag(ReaderTestTags.HUD_TOP_BAR)
                .getUnclippedBoundsInRoot()
            val ttsBarBounds = composeTestRule.onNodeWithTag(ReaderTestTags.TTS_CONTROLLER_BAR)
                .getUnclippedBoundsInRoot()

            assertTrue(
                "Brightness capsule (left) and Volume capsule (right) must sit on opposite edges",
                brightnessBounds.right < volumeBounds.left,
            )
            assertTrue(
                "Capsules must stay below Top HUD bar",
                brightnessBounds.top >= topHudBounds.bottom && volumeBounds.top >= topHudBounds.bottom,
            )
            assertTrue(
                "Capsules must stay above Bottom HUD / TTS bar",
                brightnessBounds.bottom <= ttsBarBounds.top && volumeBounds.bottom <= ttsBarBounds.top,
            )

            // Adjust volume slider near top -> updates FakeMediaVolumeBridge cleanly!
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_VOLUME_SLIDER).performTouchInput {
                click(Offset(centerX, height * 0.15f))
            }
            composeTestRule.waitForIdle()
            assertTrue("Expected high media volume (> 0.75f), got ${fakeVolumeBridge.currentFraction}", fakeVolumeBridge.currentFraction > 0.75f)

            // Tap mute toggle -> mutes to 0f; tap again -> restores audible volume!
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_VOLUME_MUTE_BUTTON).performClick()
            composeTestRule.waitForIdle()
            assertEquals(0f, fakeVolumeBridge.currentFraction, 0.001f)
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_VOLUME_MUTE_BUTTON).performClick()
            composeTestRule.waitForIdle()
            assertTrue("Unmute should restore audible volume", fakeVolumeBridge.currentFraction >= 0.25f)

            // 3. Exit reader -> window.attributes.screenBrightness MUST be restored to BRIGHTNESS_OVERRIDE_NONE!
            isInReader = false
            composeTestRule.waitForIdle()
            assertEquals(
                "Exiting reader must restore pre-reader system brightness",
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                hostActivity?.window?.attributes?.screenBrightness ?: 0f,
                0.001f,
            )
        } finally {
            coordinator.shutdown()
        }
    }

    private fun seedMultiChapterNovel(aid: Int, firstCid: Int, chapterCount: Int) {
        val body = buildString {
            append("第一章 正文\n\n")
            repeat(24) { idx ->
                append("　　第${idx + 1}段用于验证阅读器导航栏、目录与侧边胶囊布局稳定性的轻小说段落内容。\n\n")
            }
        }
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = aid,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    title = "测试小说 #$aid",
                    author = "测试作者",
                    inBookshelf = true,
                    metaSyncedAtMs = 1_000L,
                ),
            )
            val chapters = (0 until chapterCount).map { idx ->
                ParsedChapterToc(cid = firstCid + idx, chapterTitle = "第${idx + 1}章 正文")
            }
            tocSyncRepository.syncNovelIndexAtomically(
                aid = aid,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = aid * 10,
                        volumeTitle = "第一卷",
                        chapters = chapters,
                    ),
                ),
            )
            database.chapterContentDao().upsertChapterContents(
                chapters.map { ch ->
                    ChapterContentEntity(
                        cid = ch.cid,
                        aid = aid,
                        contentLang = Wenku8API.AppLanguage.SC.name,
                        contentText = body,
                        byteLength = body.toByteArray().size,
                        sha256Checksum = "sha_${ch.cid}",
                        downloadedAtMs = 3_000L,
                    )
                },
            )
        }
    }

    private class FakeMediaVolumeBridge(
        initialFraction: Float,
    ) : ReaderMediaVolumeBridge {
        var currentFraction: Float = initialFraction
            private set

        override fun getCurrentVolumeFraction(): Float = currentFraction

        override fun setVolumeFraction(fraction: Float): Float {
            currentFraction = fraction.coerceIn(0f, 1f)
            return currentFraction
        }
    }

    private class IdleSpeechAdapter : SpeechEngineAdapter {
        override fun activeEnginePackage(): String = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE
        override fun initialize(
            appLanguage: Wenku8API.AppLanguage,
            onInitialized: (Boolean) -> Unit,
            onUtteranceStarted: (String) -> Unit,
            onUtteranceDone: (String) -> Unit,
            onUtteranceError: (String) -> Unit,
        ) = onInitialized(true)

        override fun initializeConfigured(
            appLanguage: Wenku8API.AppLanguage,
            config: TtsPlaybackConfig,
            excludedEnginePackages: Set<String>,
            onInitialized: (TtsInitResult) -> Unit,
            onUtteranceStarted: (String) -> Unit,
            onUtteranceDone: (String) -> Unit,
            onUtteranceError: (String) -> Unit,
        ) {
            onInitialized(
                TtsInitResult(
                    success = true,
                    activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                    activeEngineLabel = "Google TTS",
                ),
            )
        }

        override fun setSpeechRate(rate: Float) = Unit
        override fun speakFlush(text: String, utteranceId: String): Boolean = true
        override fun stop() = Unit
        override fun shutdown() = Unit
    }

    private class NoOpCatalogGateway : WenkuCatalogGateway {
        override val isApiConfigured: Boolean = false
        override fun resolveCoverUrl(aid: Int): String = ""
        override suspend fun fetchNovelListPage(
            sortedBy: Wenku8API.NovelSortedBy,
            pageNumber: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListPage> = WenkuApiResult.ApiNotConfigured

        override suspend fun searchNovelsByField(
            query: String,
            searchField: OnlineSearchField,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<Int>> = WenkuApiResult.ApiNotConfigured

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
        ): WenkuApiResult<String> = WenkuApiResult.ApiNotConfigured

        override suspend fun fetchCloudBookshelf(
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.ApiNotConfigured
    }
}
