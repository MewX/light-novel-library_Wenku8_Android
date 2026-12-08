package org.mewx.wenku8.ui.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.mewx.wenku8.tts.KnownTtsEngineCatalog
import org.mewx.wenku8.tts.RoomTtsChapterRepository
import org.mewx.wenku8.tts.TtsInitResult
import org.mewx.wenku8.tts.TtsPlaybackConfig
import org.mewx.wenku8.tts.TtsPlaybackCoordinator
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.navigation.AdaptiveMainScaffold
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ReaderBackgroundTtsIntegrationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: Wenku8Database
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var gateway: IntegrationNoOpGateway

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
        gateway = IntegrationNoOpGateway()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun sharedCoordinator_survivesLeavingComposition_catchesUpChapterOnReturn_andStopsOnOptionAExit() {
        seedTwoChapterNovel()
        val fakeEngine = IntegrationFakeSpeechAdapter()
        val sharedCoordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 10_000L },
        )

        var showReader by mutableStateOf(true)
        var navigateBackCount = 0

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    if (showReader) {
                        UnifiedReaderScreen(
                            launchRequest = ReaderLaunchRequest(
                                aid = 8801,
                                novelTitle = "背景听读物语",
                                vid = 8810,
                                volumeTitle = "第一卷",
                                cid = 88101,
                                chapterTitle = "第一章 启程",
                                startWithTts = true,
                            ),
                            database = database,
                            catalogGateway = gateway,
                            novelTocSyncRepository = tocSyncRepository,
                            preferences = Wenku8UserPreferences(),
                            onReaderTypographyChanged = { _, _, _, _ -> },
                            onNavigateBack = { navigateBackCount++ },
                            lineBreaker = DeterministicCellLineBreaker,
                            ttsPlaybackCoordinator = sharedCoordinator,
                            ioDispatcher = Dispatchers.Main.immediate,
                            computeDispatcher = Dispatchers.Main.immediate,
                        )
                    }
                }
            }

            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                sharedCoordinator.uiState.value.isSpeaking &&
                    sharedCoordinator.uiState.value.activeCid == 88101
            }

            // 1. Unmount UnifiedReaderScreen (simulating navigating into TTS Settings or backgrounding):
            // Shared coordinator MUST keep speaking without calling close()!
            showReader = false
            composeTestRule.waitForIdle()
            assertTrue(sharedCoordinator.uiState.value.isSpeaking)
            assertFalse(fakeEngine.wasShutdown)

            // 2. While Reader UI is unmounted, finish Chapter 1's 2 utterances -> background chapter
            // loader automatically advances into Chapter 2 (88102) and saves Room progress!
            repeat(2) {
                fakeEngine.completeActive()
                composeTestRule.waitForIdle()
            }
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                sharedCoordinator.uiState.value.activeCid == 88102 &&
                    sharedCoordinator.uiState.value.isSpeaking
            }
            val savedProgress = runBlocking { database.readingProgressDao().getProgressForNovel(8801) }
            assertEquals(88102, savedProgress?.cid)

            // 3. Re-mount UnifiedReaderScreen -> MUST NOT restart Chapter 1, AND automatically
            // catches up viewport to Chapter 2 (88102)!
            showReader = true
            composeTestRule.waitForIdle()
            assertEquals(88102, sharedCoordinator.uiState.value.activeCid)
            assertTrue(sharedCoordinator.uiState.value.isSpeaking)
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_CONTROLLER_BAR).assertIsDisplayed()

            // 4. Option A explicit exit via top-bar Back button stops TTS cleanly!
            composeTestRule.onNodeWithTag(ReaderTestTags.PAGED_HORIZONTAL_PAGER).performTouchInput {
                click(Offset(width / 2f, height / 2f))
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.HUD_BACK_BUTTON).performClick()
            composeTestRule.waitForIdle()

            assertEquals(1, navigateBackCount)
            assertFalse(sharedCoordinator.uiState.value.isSessionOpen)
            assertFalse(sharedCoordinator.uiState.value.isSpeaking)
        } finally {
            sharedCoordinator.shutdown()
        }
    }

    @Test
    fun adaptiveMainScaffold_notificationReturnDismissesTtsSettingsAndRevealsActiveReaderWithoutRestart() {
        seedTwoChapterNovel()
        val fakeEngine = IntegrationFakeSpeechAdapter()
        val sharedCoordinator = TtsPlaybackCoordinator(
            engineAdapter = fakeEngine,
            chapterLoader = RoomTtsChapterRepository(
                database = database,
                catalogGateway = gateway,
                ioDispatcher = Dispatchers.Main.immediate,
                computeDispatcher = Dispatchers.Main.immediate,
            ),
            mainDispatcher = Dispatchers.Main.immediate,
            elapsedRealtimeClockMs = { 10_000L },
        )

        var externalLaunch by mutableStateOf<ReaderLaunchRequest?>(
            ReaderLaunchRequest(
                aid = 8801,
                novelTitle = "背景听读物语",
                vid = 8810,
                volumeTitle = "第一卷",
                cid = 88101,
                chapterTitle = "第一章 启程",
                startWithTts = true,
            ),
        )
        var openActiveTtsSignal by mutableStateOf(false)

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = org.mewx.wenku8.ui.navigation.DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = false,
                        currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                        database = database,
                        catalogGateway = gateway,
                        novelTocSyncRepository = tocSyncRepository,
                        userPreferences = Wenku8UserPreferences(),
                        ttsPlaybackCoordinator = sharedCoordinator,
                        externalReaderLaunchRequest = externalLaunch,
                        externalOpenActiveTtsReader = openActiveTtsSignal,
                        onExternalLaunchConsumed = {
                            externalLaunch = null
                            openActiveTtsSignal = false
                        },
                        readerIoDispatcher = Dispatchers.Main.immediate,
                        readerComputeDispatcher = Dispatchers.Main.immediate,
                    )
                }
            }

            // Wait for TTS floating bar inside Reader.
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithTag(ReaderTestTags.TTS_CONTROLLER_BAR)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            assertTrue(sharedCoordinator.uiState.value.isSpeaking)
            val spokenBeforeSettings = fakeEngine.spokenCount

            // Tap TTS Settings icon inside floating bar -> Reader leaves composition, TTS stays playing!
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_SETTINGS_BUTTON).performClick()
            composeTestRule.waitForIdle()
            assertTrue(sharedCoordinator.uiState.value.isSpeaking)

            // Tap media notification (`externalOpenActiveTtsReader = true`) -> dismisses TTS Settings
            // overlay and reveals Reader WITHOUT restarting TTS from block 0!
            openActiveTtsSignal = true
            composeTestRule.waitUntil(timeoutMillis = 5_000L) {
                composeTestRule
                    .onAllNodesWithTag(ReaderTestTags.TTS_CONTROLLER_BAR)
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            assertTrue(sharedCoordinator.uiState.value.isSpeaking)
            assertEquals(spokenBeforeSettings, fakeEngine.spokenCount)
        } finally {
            sharedCoordinator.shutdown()
        }
    }

    private fun seedTwoChapterNovel() = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(aid = 8801, title = "背景听读物语", author = "作者", metaSyncedAtMs = 1_000L),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = 8801,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 8810,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 88101, chapterTitle = "第一章 启程"),
                        ParsedChapterToc(cid = 88102, chapterTitle = "第二章 远方"),
                    ),
                ),
            ),
        )
        val ch1 = "第一章 启程\n\n　　这是第一章唯一正文段。"
        val ch2 = "第二章 远方\n\n　　这是第二章自动续播的正文段。"
        database.chapterContentDao().upsertChapterContents(
            listOf(
                ChapterContentEntity(
                    cid = 88101,
                    aid = 8801,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    contentText = ch1,
                    byteLength = ch1.toByteArray().size,
                    sha256Checksum = "sha_88101",
                    downloadedAtMs = 3_000L,
                ),
                ChapterContentEntity(
                    cid = 88102,
                    aid = 8801,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    contentText = ch2,
                    byteLength = ch2.toByteArray().size,
                    sha256Checksum = "sha_88102",
                    downloadedAtMs = 3_000L,
                ),
            ),
        )
    }
}

private class IntegrationFakeSpeechAdapter : SpeechEngineAdapter {
    var spokenCount = 0
    var wasShutdown = false
    private var activeId: String? = null
    private var onDone: ((String) -> Unit)? = null

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        onDone = onUtteranceDone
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
        onDone = onUtteranceDone
        onInitialized(
            TtsInitResult(
                success = true,
                activeEnginePackage = KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                activeEngineLabel = "Google 语音识别与合成",
            ),
        )
    }

    override fun setSpeechRate(rate: Float) = Unit
    override fun speakFlush(text: String, utteranceId: String): Boolean {
        activeId = utteranceId
        spokenCount++
        return true
    }

    fun completeActive() {
        val id = activeId ?: return
        onDone?.invoke(id)
    }

    override fun stop() {
        activeId = null
    }

    override fun shutdown() {
        wasShutdown = true
        activeId = null
    }
}

private class IntegrationNoOpGateway : WenkuCatalogGateway {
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
