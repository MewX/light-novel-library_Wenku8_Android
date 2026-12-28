package org.mewx.wenku8.ui.reader

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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
import org.mewx.wenku8.reader.engine.ReaderPage
import org.mewx.wenku8.reader.engine.ReaderPageElement
import org.mewx.wenku8.reader.engine.ReadingAnchor
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.tts.KnownTtsEngineCatalog
import org.mewx.wenku8.tts.RoomTtsChapterRepository
import org.mewx.wenku8.tts.TtsInitResult
import org.mewx.wenku8.tts.TtsPlaybackConfig
import org.mewx.wenku8.tts.TtsPlaybackCoordinator
import org.mewx.wenku8.tts.TtsPronunciationRule
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ReaderTtsSentenceHighlightAndLongPressTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: Wenku8Database
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var gateway: Stage4NoOpGateway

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
        gateway = Stage4NoOpGateway()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun hitTestReaderPageTextBlock_respectsIllustrationsDualColumnsAndVerticalColumns() {
        val page = ReaderPage(
            cid = 91001,
            pageIndexInChapter = 0,
            totalPagesInChapter = 1,
            startAnchor = ReadingAnchor(0, 0),
            endAnchor = ReadingAnchor(4, 10),
            characterCountOnPage = 30,
            isFullBleedArtbookPage = false,
            columnCount = 2,
            elements = listOf(
                ReaderPageElement.TitleLine(
                    blockIndex = 0,
                    rawStartChar = 0,
                    rawEndChar = 4,
                    text = "第一章",
                    xPx = 40f,
                    topYPx = 80f,
                    baselineYPx = 110f,
                    heightPx = 36f,
                    fontSizePx = 28f,
                ),
                ReaderPageElement.TextLine(
                    blockIndex = 1,
                    rawStartChar = 0,
                    rawEndChar = 10,
                    text = "左栏第一段轻小说文本",
                    xPx = 40f,
                    topYPx = 180f,
                    baselineYPx = 205f,
                    heightPx = 30f,
                    fontSizePx = 24f,
                ),
                ReaderPageElement.TextLine(
                    blockIndex = 2,
                    rawStartChar = 0,
                    rawEndChar = 10,
                    text = "右栏第二段轻小说文本",
                    xPx = 560f,
                    topYPx = 180f,
                    baselineYPx = 205f,
                    heightPx = 30f,
                    fontSizePx = 24f,
                ),
                ReaderPageElement.ImageSlot(
                    blockIndex = 3,
                    imageIndexInChapter = 0,
                    imageUrl = "https://example.com/1.jpg",
                    leftPx = 40f,
                    topPx = 320f,
                    widthPx = 300f,
                    heightPx = 200f,
                    aspectRatio = 1.5f,
                    isFullBleedArtbookSlot = false,
                ),
                ReaderPageElement.VerticalColumn(
                    blockIndex = 4,
                    rawStartChar = 0,
                    rawEndChar = 6,
                    verticalText = "竖排文库测试",
                    columnIndexRtl = 0,
                    centerXPx = 900f,
                    startYPx = 120f,
                    cellAdvanceYPx = 30f,
                    fontSizePx = 24f,
                ),
            ),
        )

        assertEquals(0, hitTestReaderPageTextBlock(page, xPx = 70f, yPx = 95f))
        assertEquals(1, hitTestReaderPageTextBlock(page, xPx = 120f, yPx = 195f))
        assertEquals(2, hitTestReaderPageTextBlock(page, xPx = 620f, yPx = 195f))
        assertNull("Illustration bounds must never trigger paragraph long-press", hitTestReaderPageTextBlock(page, xPx = 150f, yPx = 420f))
        assertEquals(4, hitTestReaderPageTextBlock(page, xPx = 902f, yPx = 200f))
        assertNull("Empty margin returns null", hitTestReaderPageTextBlock(page, xPx = 10f, yPx = 750f))
    }

    @Test
    fun sentenceHighlightAdvancesWithinSameParagraph_andManualFlipDetachesWithoutHijackUntilReturnPillClicked() {
        val multiPageBody = buildString {
            append("第一章 句级高亮与防抢页\n\n")
            append("　　第一句轻小说测试。第二句对话继续！\n\n")
            repeat(28) { idx ->
                append("　　第${idx + 2}段是一段用于分页验证的轻小说正文内容，确保本章至少拥有两页以上以便测试手动翻页防抢页行为。\n\n")
            }
        }
        seedChapter(aid = 9101, cid = 91101, title = "第一章 句级高亮与防抢页", rawContent = multiPageBody)

        val fakeEngine = Stage4FakeSpeechAdapter()
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 20_000L },
        )

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 9101,
                            novelTitle = "听书体验验证",
                            vid = 9110,
                            volumeTitle = "第一卷",
                            cid = 91101,
                            chapterTitle = "第一章 句级高亮与防抢页",
                            startWithTts = true,
                        ),
                        database = database,
                        catalogGateway = gateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.EINK_INSTANT,
                            ttsFollowReadingPage = true,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ttsPlaybackCoordinator = coordinator,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }

            // Wait for TTS to start speaking sentence 0 (title block 0).
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.uiState.value.isSpeaking && fakeEngine.lastUtteranceId != null
            }

            // Advance past title (block 0) onto block 1 sentence 1 ("第一句轻小说测试。").
            composeTestRule.runOnIdle { fakeEngine.finishCurrentUtterance() }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.uiState.value.activeBlockIndex == 1 &&
                    coordinator.uiState.value.activeStartChar == 0 &&
                    coordinator.uiState.value.activeEndChar == 9
            }
            composeTestRule.onNodeWithTag("${ReaderTestTags.TTS_HIGHLIGHTED_SPAN_PREFIX}1_0_9").assertExists()

            // Advance to sentence 2 inside the SAME paragraph block 1 ("第二句对话继续！").
            composeTestRule.runOnIdle { fakeEngine.finishCurrentUtterance() }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.uiState.value.activeBlockIndex == 1 &&
                    coordinator.uiState.value.activeStartChar == 9 &&
                    coordinator.uiState.value.activeEndChar == 17
            }
            composeTestRule.onNodeWithTag("${ReaderTestTags.TTS_HIGHLIGHTED_SPAN_PREFIX}1_9_17").assertExists()

            // Now user manually taps the right page-turn zone to peek at page 2!
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
                click(Offset(width * 0.90f, height * 0.50f))
            }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL).assertIsDisplayed()
            // Page 2 should now be visible (CURRENT_1), NOT hijacked back to CURRENT_0!
            composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_1").assertExists()

            // Even when TTS finishes sentence 2 and advances to block 2 (still on page 1),
            // reader viewport MUST stay on page 2 without hijacking the user!
            composeTestRule.runOnIdle { fakeEngine.finishCurrentUtterance() }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.uiState.value.activeBlockIndex == 2
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_1").assertExists()
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL).assertIsDisplayed()

            // Tap `"回到朗读位置"` -> jumps right back to page 1 and dismisses the pill!
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL).performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL)
                    .fetchSemanticsNodes().isEmpty()
            }
            composeTestRule.onNodeWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_0").assertExists()
        } finally {
            coordinator.shutdown()
        }
    }

    @Test
    fun continuousScrollLongPressParagraph_opensQuickMenu_supportsStartTtsPronunciationRuleAndCopy() {
        val body = "第一章 长按快捷菜单\n\n　　第一段测试文本。\n\n　　第二段出现生僻人名「莉莉丝」和重制版。"
        seedChapter(aid = 9102, cid = 91201, title = "第一章 长按快捷菜单", rawContent = body)

        val fakeEngine = Stage4FakeSpeechAdapter()
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 30_000L },
        )
        val savedRules = mutableListOf<TtsPronunciationRule>()

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 9102,
                            novelTitle = "轻小说长按词典",
                            vid = 9120,
                            volumeTitle = "第一卷",
                            cid = 91201,
                            chapterTitle = "第一章 长按快捷菜单",
                            startWithTts = false,
                        ),
                        database = database,
                        catalogGateway = gateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onTtsPronunciationRulesChanged = { rules ->
                            savedRules.clear()
                            savedRules.addAll(rules)
                        },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ttsPlaybackCoordinator = coordinator,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST)
                    .fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Long-press paragraph 2 -> menu opens WITHOUT auto-starting TTS (Option A safety).
            composeTestRule.onNodeWithText("第二段出现生僻人名「莉莉丝」和重制版。", substring = true)
                .performTouchInput { longClick() }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.PARAGRAPH_QUICK_ACTIONS_SHEET)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse("Long-press alone must NOT auto-start speech", coordinator.uiState.value.isSpeaking)

            // 2. Tap `"加入发音替换词典"` -> fill replacement -> save!
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_ACTION_ADD_PRONUNCIATION).performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_DIALOG)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_PATTERN_FIELD)
                .performTextClearance()
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_PATTERN_FIELD)
                .performTextInput("重制")
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_REPLACEMENT_FIELD)
                .performTextInput("虫制")
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_SAVE_BUTTON).performClick()
            composeTestRule.waitForIdle()

            assertEquals(1, savedRules.size)
            assertEquals("重制", savedRules.first().pattern)
            assertEquals("虫制", savedRules.first().replacement)
            assertEquals(9102, savedRules.first().bookAid)

            // 3. Long-press paragraph 2 again -> `"复制本段"` copies full text to clipboard!
            composeTestRule.onNodeWithText("第二段出现生僻人名「莉莉丝」和重制版。", substring = true)
                .performTouchInput { longClick() }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.PARAGRAPH_ACTION_COPY)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_ACTION_COPY).performClick()
            composeTestRule.waitForIdle()

            val clipboard = ApplicationProvider.getApplicationContext<Context>()
                .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val copied = clipboard.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            assertTrue(copied.contains("莉莉丝"))

            // 4. Long-press paragraph 2 again -> `"从此处开始朗读"` starts speaking directly at block 2!
            composeTestRule.onNodeWithText("第二段出现生僻人名「莉莉丝」和重制版。", substring = true)
                .performTouchInput { longClick() }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.PARAGRAPH_ACTION_START_TTS)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.PARAGRAPH_ACTION_START_TTS).performClick()
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                coordinator.uiState.value.isSpeaking && coordinator.uiState.value.activeBlockIndex == 2
            }
            assertNotNull(fakeEngine.lastUtteranceId)
        } finally {
            coordinator.shutdown()
        }
    }

    private fun seedChapter(aid: Int, cid: Int, title: String, rawContent: String) = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                title = "轻小说测试",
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
                    vid = aid * 10,
                    volumeTitle = "第一卷",
                    chapters = listOf(ParsedChapterToc(cid = cid, chapterTitle = title)),
                ),
            ),
        )
        database.chapterContentDao().upsertChapterContents(
            listOf(
                ChapterContentEntity(
                    cid = cid,
                    aid = aid,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    contentText = rawContent,
                    byteLength = rawContent.toByteArray().size,
                    sha256Checksum = "sha_$cid",
                    downloadedAtMs = 3_000L,
                ),
            ),
        )
    }

    @Test
    fun longParagraphWrappingAcrossPages_ttsAutoFollowAdvancesPageWithoutFalseDetach() {
        val megaParagraph = buildString {
            append("　　")
            repeat(36) { idx ->
                append("这是同一长段落中的第${idx + 1}个独立句子，用于验证朗读跨越分页边界时自动跟随翻页功能稳定有效。")
            }
        }
        val body = "第一章 长段落跨页自动跟随\n\n$megaParagraph\n\n　　这是后续段落的总结句。"
        seedChapter(aid = 9105, cid = 91501, title = "第一章 长段落跨页自动跟随", rawContent = body)

        val fakeEngine = Stage4FakeSpeechAdapter()
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 40_000L },
        )

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 9105,
                            novelTitle = "长段跨页跟随验证",
                            vid = 9150,
                            volumeTitle = "第一卷",
                            cid = 91501,
                            chapterTitle = "第一章 长段落跨页自动跟随",
                            startWithTts = true,
                        ),
                        database = database,
                        catalogGateway = gateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            readerFontSizeSp = 24,
                            ttsFollowReadingPage = true,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ttsPlaybackCoordinator = coordinator,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }

            composeTestRule.waitUntil(5_000L) {
                coordinator.uiState.value.isSpeaking && fakeEngine.lastUtteranceId != null
            }

            var reachedPageTwoWhileInSameParagraph = false
            repeat(35) {
                composeTestRule.runOnIdle { fakeEngine.finishCurrentUtterance() }
                composeTestRule.waitForIdle()
                val st = coordinator.uiState.value
                assertEquals(
                    "Programmatic TTS auto-follow must never falsely detach user at utterance ${st.activeUtteranceIndex}",
                    0,
                    composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL)
                        .fetchSemanticsNodes().size,
                )
                if (st.activeBlockIndex == 1 &&
                    composeTestRule.onAllNodesWithTag("${ReaderTestTags.PAGE_CANVAS_PREFIX}CURRENT_1")
                        .fetchSemanticsNodes().isNotEmpty()
                ) {
                    reachedPageTwoWhileInSameParagraph = true
                    return@repeat
                }
            }
            assertTrue(
                "Expected TTS auto-follow to flip onto Page 2 (CURRENT_1) while still inside long paragraph block 1",
                reachedPageTwoWhileInSameParagraph,
            )
        } finally {
            coordinator.shutdown()
        }
    }

    @Test
    fun crossChapterTtsAutoAdvance_fastBlockAdvanceDoesNotCancelChapterOpen() {
        val ch1Body = "第一章 序章\n\n　　简短的第一章末尾句子。"
        val ch2Body = "第二章 新世界\n\n　　新章节第一段正文。\n\n　　新章节第二段正文继续。"
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 9106,
                    title = "跨章跟随测试",
                    author = "测试作者",
                    inBookshelf = true,
                    metaSyncedAtMs = 1_000L,
                ),
            )
            tocSyncRepository.syncNovelIndexAtomically(
                aid = 9106,
                language = Wenku8API.AppLanguage.SC,
                requestStartedAtMs = 2_000L,
                parsedVolumes = listOf(
                    ParsedVolumeToc(
                        vid = 9160,
                        volumeTitle = "第一卷",
                        chapters = listOf(
                            ParsedChapterToc(cid = 91601, chapterTitle = "第一章 序章"),
                            ParsedChapterToc(cid = 91602, chapterTitle = "第二章 新世界"),
                        ),
                    ),
                ),
            )
            database.chapterContentDao().upsertChapterContents(
                listOf(
                    ChapterContentEntity(
                        cid = 91601,
                        aid = 9106,
                        contentLang = Wenku8API.AppLanguage.SC.name,
                        contentText = ch1Body,
                        byteLength = ch1Body.toByteArray().size,
                        sha256Checksum = "sha_91601",
                        downloadedAtMs = 3_000L,
                    ),
                    ChapterContentEntity(
                        cid = 91602,
                        aid = 9106,
                        contentLang = Wenku8API.AppLanguage.SC.name,
                        contentText = ch2Body,
                        byteLength = ch2Body.toByteArray().size,
                        sha256Checksum = "sha_91602",
                        downloadedAtMs = 3_000L,
                    ),
                ),
            )
        }

        val fakeEngine = Stage4FakeSpeechAdapter()
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 45_000L },
        )

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 9106,
                            novelTitle = "跨章跟随测试",
                            vid = 9160,
                            volumeTitle = "第一卷",
                            cid = 91601,
                            chapterTitle = "第一章 序章",
                            startWithTts = true,
                        ),
                        database = database,
                        catalogGateway = gateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
                            ttsFollowReadingPage = true,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ttsPlaybackCoordinator = coordinator,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }

            composeTestRule.waitUntil(5_000L) {
                coordinator.uiState.value.isSpeaking && coordinator.uiState.value.activeCid == 91601
            }

            composeTestRule.runOnIdle {
                fakeEngine.finishCurrentUtterance() // ch1 title -> ch1 body
                fakeEngine.finishCurrentUtterance() // ch1 body -> ch2 title (cid 91602, block 0)
            }
            composeTestRule.waitUntil(5_000L) { coordinator.uiState.value.activeCid == 91602 }
            composeTestRule.runOnIdle {
                fakeEngine.finishCurrentUtterance() // ch2 title -> ch2 block 1 immediately!
            }
            composeTestRule.waitUntil(5_000L) {
                coordinator.uiState.value.activeCid == 91602 && coordinator.uiState.value.activeBlockIndex == 1
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("${ReaderTestTags.TTS_HIGHLIGHTED_SPAN_PREFIX}1_0_9").assertExists()
            assertEquals(
                0,
                composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL)
                    .fetchSemanticsNodes().size,
            )
        } finally {
            coordinator.shutdown()
        }
    }

    @Test
    fun continuousScrollTtsFollow_reachesBottomWithoutFalseDetach_andManualDragDetaches() {
        val body = buildString {
            append("第一章 卷轴跟随测试\n\n")
            repeat(22) { idx ->
                append("　　卷轴第${idx + 1}段正文内容，用于验证自动滚动至章节底部时不会误判脱离跟随。\n\n")
            }
        }
        seedChapter(aid = 9107, cid = 91701, title = "第一章 卷轴跟随测试", rawContent = body)

        val fakeEngine = Stage4FakeSpeechAdapter()
        val coordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 60_000L },
        )

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    UnifiedReaderScreen(
                        launchRequest = ReaderLaunchRequest(
                            aid = 9107,
                            novelTitle = "卷轴跟随测试",
                            vid = 9170,
                            volumeTitle = "第一卷",
                            cid = 91701,
                            chapterTitle = "第一章 卷轴跟随测试",
                            startWithTts = true,
                        ),
                        database = database,
                        catalogGateway = gateway,
                        novelTocSyncRepository = tocSyncRepository,
                        preferences = Wenku8UserPreferences(
                            readerPageTurnMode = ReaderPageTurnMode.CONTINUOUS_SCROLL,
                            ttsFollowReadingPage = true,
                        ),
                        onReaderTypographyChanged = { _, _, _, _ -> },
                        onNavigateBack = {},
                        lineBreaker = DeterministicCellLineBreaker,
                        ttsPlaybackCoordinator = coordinator,
                        ioDispatcher = Dispatchers.Main.immediate,
                        computeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }

            composeTestRule.waitUntil(5_000L) {
                coordinator.uiState.value.isSpeaking && fakeEngine.lastUtteranceId != null
            }

            repeat(18) {
                composeTestRule.runOnIdle { fakeEngine.finishCurrentUtterance() }
                composeTestRule.waitForIdle()
            }
            assertEquals(
                "Continuous-scroll TTS auto-follow must not falsely detach near chapter bottom",
                0,
                composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL)
                    .fetchSemanticsNodes().size,
            )

            composeTestRule.onNodeWithTag(ReaderTestTags.CONTINUOUS_SCROLL_LIST).performTouchInput {
                swipeDown()
            }
            composeTestRule.waitUntil(5_000L) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL).assertIsDisplayed()
        } finally {
            coordinator.shutdown()
        }
    }

    private class Stage4FakeSpeechAdapter : SpeechEngineAdapter {
        private var doneCb: (String) -> Unit = {}
        var lastUtteranceId: String? = null
            private set

        override fun activeEnginePackage(): String = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE

        override fun initialize(
            appLanguage: Wenku8API.AppLanguage,
            onInitialized: (Boolean) -> Unit,
            onUtteranceStarted: (String) -> Unit,
            onUtteranceDone: (String) -> Unit,
            onUtteranceError: (String) -> Unit,
        ) {
            doneCb = onUtteranceDone
            onInitialized(true)
        }

        override fun initializeConfigured(
            appLanguage: Wenku8API.AppLanguage,
            config: TtsPlaybackConfig,
            excludedEnginePackages: Set<String>,
            onInitialized: (TtsInitResult) -> Unit,
            onUtteranceStarted: (String) -> Unit,
            onUtteranceDone: (String) -> Unit,
            onUtteranceError: (String) -> Unit,
        ) {
            doneCb = onUtteranceDone
            onInitialized(
                TtsInitResult(
                    success = true,
                    activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                    activeEngineLabel = "Google TTS",
                ),
            )
        }

        override fun setSpeechRate(rate: Float) = Unit

        override fun speakFlush(text: String, utteranceId: String): Boolean {
            lastUtteranceId = utteranceId
            return true
        }

        fun finishCurrentUtterance() {
            val id = lastUtteranceId ?: return
            doneCb(id)
        }

        override fun stop() = Unit
        override fun shutdown() = Unit
    }

    private class Stage4NoOpGateway : WenkuCatalogGateway {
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
