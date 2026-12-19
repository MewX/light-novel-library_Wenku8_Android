package org.mewx.wenku8.ui.navigation

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.MainActivity
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.download.NovelDownloadRepository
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
import org.mewx.wenku8.data.remote.parser.ParsedReviewReplyItem
import org.mewx.wenku8.data.remote.parser.ParsedReviewReplyPage
import org.mewx.wenku8.data.remote.parser.ParsedReviewThreadItem
import org.mewx.wenku8.data.remote.parser.ParsedReviewThreadPage
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.data.repository.NovelDetailRepository
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ParsedChapterToc
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.data.repository.ReviewThreadCardItem
import org.mewx.wenku8.data.repository.ReviewsRepository
import org.mewx.wenku8.ui.detail.NovelDetailTestTags
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.profile.ProfileStudioTestTags
import org.mewx.wenku8.ui.reader.ReaderTestTags
import org.mewx.wenku8.ui.reviews.ReviewScreensTestTags
import org.mewx.wenku8.ui.theme.AppScreenOrientationMode
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.mewx.wenku8.ui.theme.applyScreenOrientationMode
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class AdaptiveMainScaffoldTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun coldStartOnlineDefaultsToLatestTabWithCompactShortNavigationBar() {
        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(MainScaffoldTestTags.COMPACT_SHORT_NAV_BAR).assertIsDisplayed()
        composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}latest").assertIsSelected()
        composeTestRule.onNodeWithTag("${MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX}latest").assertIsDisplayed()
        composeTestRule.onNodeWithTag(MainScaffoldTestTags.OFFLINE_FALLBACK_BANNER).assertDoesNotExist()
    }

    @Test
    fun coldStartWithBookshelfHomePreferenceOpensBookshelfOnline() {
        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.BOOKSHELF,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}bookshelf").assertIsSelected()
        composeTestRule.onNodeWithTag("${MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX}bookshelf").assertIsDisplayed()
        composeTestRule.onNodeWithTag(MainScaffoldTestTags.OFFLINE_FALLBACK_BANNER).assertDoesNotExist()
    }

    @Test
    fun coldStartOfflineAutomaticallyFallsBackToBookshelfWithDismissibleNotice() {
        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = false,
                        currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}bookshelf").assertIsSelected()
        composeTestRule.onNodeWithTag(MainScaffoldTestTags.OFFLINE_FALLBACK_BANNER).assertIsDisplayed()

        composeTestRule.onNodeWithTag(MainScaffoldTestTags.DISMISS_OFFLINE_BANNER_BUTTON).performClick()
        composeTestRule.onNodeWithTag(MainScaffoldTestTags.OFFLINE_FALLBACK_BANNER).assertDoesNotExist()
    }

    @Test
    fun tappingAllFourTopLevelDestinationsSwitchesActiveScreen() {
        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CARBON_NIGHT) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.CARBON_NIGHT,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                    )
                }
            }
        }

        for (destination in listOf(
            TopLevelDestination.BOOKSHELF,
            TopLevelDestination.RANKINGS,
            TopLevelDestination.PROFILE,
            TopLevelDestination.LATEST,
        )) {
            composeTestRule
                .onNodeWithTag(MainScaffoldTestTags.NAV_ITEM_PREFIX + destination.routeKey)
                .performClick()
            composeTestRule
                .onNodeWithTag(MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + destination.routeKey)
                .assertIsDisplayed()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w900dp-h700dp")
    fun expandedTabletWidthUsesWideNavigationRailAndEinkModeSetsMonochromeFlag() {
        var observedEinkFlag = false
        var observedBackgroundColor: Color = Color.Unspecified

        composeTestRule.setContent {
            Box(modifier = Modifier.size(width = 900.dp, height = 700.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.E_INK) {
                    observedEinkFlag = LocalEinkMode.current
                    observedBackgroundColor = MaterialTheme.colorScheme.background
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.E_INK,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                    )
                }
            }
        }

        composeTestRule.onNodeWithTag(MainScaffoldTestTags.EXPANDED_WIDE_NAV_RAIL).assertIsDisplayed()
        assertTrue(observedEinkFlag)
        assertEquals(Color.White, observedBackgroundColor)
    }

    @Test
    fun doubleBackToExit_showsClassicToastExpiresAfterTwoSecondsAndResetsOnTabSwitch() {
        var fakeMonoMs = 10_000L
        var exitCount = 0
        var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null

        composeTestRule.setContent {
            backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
                ?.onBackPressedDispatcher
            Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                    AdaptiveMainScaffold(
                        preferredHomeDestination = DefaultHomeDestination.LATEST,
                        isNetworkAvailableOnColdStart = true,
                        currentThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
                        onThemeModeSelected = {},
                        onDefaultHomeSelected = {},
                        exitBackClockMonoMs = { fakeMonoMs },
                        onRequestExitApp = { exitCount++ },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. First back press shows v1's classic kaomoji toast and does NOT exit
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        assertEquals(0, exitCount)
        val toastText = org.robolectric.shadows.ShadowToast.getTextOfLatestToast().orEmpty()
        assertTrue(
            "Expected classic v1 press_twice_to_exit toast, got: $toastText",
            toastText.contains("退出请再戳一下返回键哦"),
        )

        // 2. Waiting >= 2000ms disarms exit; pressing Back again re-prompts instead of exiting
        fakeMonoMs += 2_100L
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        assertEquals(0, exitCount)

        // 3. Switching top-level tabs also resets the armed state
        fakeMonoMs += 400L
        composeTestRule
            .onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}bookshelf")
            .performClick()
        composeTestRule.waitForIdle()
        fakeMonoMs += 300L
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        assertEquals(0, exitCount)

        // 4. Second back press within 2000ms exits cleanly
        fakeMonoMs += 600L
        composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
        assertEquals(1, exitCount)
    }

    @Test
    fun manifestMainActivity_declaresRotationAndSizeConfigChanges_withoutInterceptingUiModeOrLocale() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activityInfo = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            0,
        )
        val requiredFlags = ActivityInfo.CONFIG_ORIENTATION or
            ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SCREEN_LAYOUT or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or
            ActivityInfo.CONFIG_KEYBOARD or
            ActivityInfo.CONFIG_KEYBOARD_HIDDEN
        assertEquals(
            "MainActivity must handle orientation/size configChanges seamlessly (#229)",
            requiredFlags,
            activityInfo.configChanges and requiredFlags,
        )
        assertEquals(
            "uiMode must not be intercepted so values-night continues switching cleanly",
            0,
            activityInfo.configChanges and ActivityInfo.CONFIG_UI_MODE,
        )
        assertEquals(
            "locale must not be intercepted so AppCompatDelegate.setApplicationLocales switches cleanly",
            0,
            activityInfo.configChanges and ActivityInfo.CONFIG_LOCALE,
        )
    }

    @Test
    fun scaffoldNullableSavers_roundTripValidItems_andSafelyReturnNullOnMalformedData() {
        val scope = SaverScope { true }

        // 1. ReaderLaunchRequestNullableSaver
        assertNull(with(ReaderLaunchRequestNullableSaver) { scope.save(null) })
        val req = ReaderLaunchRequest(
            aid = 1306,
            vid = 41000,
            cid = 41001,
            novelTitle = "奇诺之旅",
            volumeTitle = "第一卷",
            chapterTitle = "序章",
            startWithTts = true,
            initialParagraphIndex = 12,
            initialCharOffset = 5,
            preserveReadingProgress = true,
        )
        val savedReq = with(ReaderLaunchRequestNullableSaver) { scope.save(req) }!!
        assertEquals(req, ReaderLaunchRequestNullableSaver.restore(savedReq))
        // Legacy 9-element saved bundles restore cleanly with preserveReadingProgress = false
        assertEquals(
            req.copy(preserveReadingProgress = false),
            ReaderLaunchRequestNullableSaver.restore(
                listOf(1306, 41000, 41001, "奇诺之旅", "第一卷", "序章", true, 12, 5),
            ),
        )
        assertNull(ReaderLaunchRequestNullableSaver.restore("corrupt"))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf("bad", 2, 3, "a", "b", "c", false, 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, "bad", 3, "a", "b", "c", false, 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, "bad", "a", "b", "c", false, 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, 999, "b", "c", false, 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, "a", 999, "c", false, 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, "a", "b", 999, false, 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, "a", "b", "c", "notBool", 0, 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, "a", "b", "c", false, "bad", 0)))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, "a", "b", "c", false, 0, "bad")))
        assertNull(ReaderLaunchRequestNullableSaver.restore(listOf(1, 2, 3, "a", "b", "c", false, 0, 0, "notBool")))

        // 2. ReviewThreadCardItemNullableSaver
        assertNull(with(ReviewThreadCardItemNullableSaver) { scope.save(null) })
        val thread = ReviewThreadCardItem(
            rid = 88,
            title = "读后感",
            uid = 1001,
            userName = "读者甲",
            avatarUrl = "https://img.example.test/a.jpg",
            replyCount = 42,
            postTimeFormatted = "2026-01-01",
            lastReplyTimeFormatted = "2026-01-02",
        )
        val savedThread = with(ReviewThreadCardItemNullableSaver) { scope.save(thread) }!!
        assertEquals(thread, ReviewThreadCardItemNullableSaver.restore(savedThread))
        assertNull(ReviewThreadCardItemNullableSaver.restore("corrupt"))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, 2)))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf("bad", "t", 1, "u", "a", 2, "p", "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, 999, 1, "u", "a", 2, "p", "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, "t", "bad", "u", "a", 2, "p", "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, "t", 1, 999, "a", 2, "p", "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, "t", 1, "u", 999, 2, "p", "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, "t", 1, "u", "a", "bad", "p", "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, "t", 1, "u", "a", 2, 999, "l")))
        assertNull(ReviewThreadCardItemNullableSaver.restore(listOf(1, "t", 1, "u", "a", 2, "p", 999)))
    }

    @Test
    fun activeReader_survivesSavedInstanceStateRecreation_withoutKickingBackToPreviousScreen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { runnable -> runnable.run() }
        val db = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        var keepScaffoldMounted by mutableStateOf(true)
        try {
            val tocRepo = NovelTocSyncRepository(db)
            val gateway = object : WenkuCatalogGateway {
                override val isApiConfigured: Boolean = true
                override fun resolveCoverUrl(aid: Int): String = ""
                override suspend fun fetchNovelListPage(sortedBy: Wenku8API.NovelSortedBy, pageNumber: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun searchNovelsByField(query: String, searchField: OnlineSearchField, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<Int>())
                override suspend fun fetchNovelShortInfo(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelFullMeta(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelFullIntro(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelVolumeToc(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchChapterContent(aid: Int, cid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchCloudBookshelf(appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<ParsedCloudBookshelfEntry>())
            }
            runBlocking {
                db.novelDao().upsertNovel(
                    NovelEntity(aid = 5001, title = "重建恢复测试小说", inBookshelf = true, metaSyncedAtMs = 1_000L),
                )
                tocRepo.syncNovelIndexAtomically(
                    aid = 5001,
                    language = Wenku8API.AppLanguage.SC,
                    requestStartedAtMs = 2_000L,
                    parsedVolumes = listOf(
                        ParsedVolumeToc(
                            vid = 50010,
                            volumeTitle = "第一卷",
                            chapters = listOf(ParsedChapterToc(cid = 50011, chapterTitle = "第一章")),
                        ),
                    ),
                )
                val body = "第一卷 第一章\n" + "    旋转与状态恢复测试正文内容。\n".repeat(30)
                db.chapterContentDao().upsertChapterContent(
                    ChapterContentEntity(
                        cid = 50011,
                        aid = 5001,
                        contentLang = "SC",
                        contentText = body,
                        byteLength = body.toByteArray().size,
                        sha256Checksum = "sha_50011",
                        downloadedAtMs = 1_000L,
                    ),
                )
            }

            val initialRequest = ReaderLaunchRequest(
                aid = 5001,
                vid = 50010,
                cid = 50011,
                novelTitle = "重建恢复测试小说",
                volumeTitle = "第一卷",
                chapterTitle = "第一章",
            )
            var pendingExternalRequest: ReaderLaunchRequest? = initialRequest
            val restorationTester = StateRestorationTester(composeTestRule)
            restorationTester.setContent {
                if (keepScaffoldMounted) {
                    Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                        Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                            AdaptiveMainScaffold(
                                preferredHomeDestination = DefaultHomeDestination.BOOKSHELF,
                                isNetworkAvailableOnColdStart = true,
                                currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                                onThemeModeSelected = {},
                                onDefaultHomeSelected = {},
                                database = db,
                                catalogGateway = gateway,
                                novelTocSyncRepository = tocRepo,
                                externalReaderLaunchRequest = pendingExternalRequest,
                                onExternalLaunchConsumed = { pendingExternalRequest = null },
                                readerIoDispatcher = Dispatchers.Main.immediate,
                                readerComputeDispatcher = Dispatchers.Main.immediate,
                            )
                        }
                    }
                }
            }

            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).assertIsDisplayed()
            assertNull("External launch request should already be consumed before recreation", pendingExternalRequest)

            // Emulate full Activity destruction & saved-instance-state recreation (#229)
            restorationTester.emulateSavedInstanceStateRestore()
            composeTestRule.waitForIdle()

            // Reader MUST stay mounted instead of kicking the user back to Bookshelf/Detail!
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).assertIsDisplayed()
            composeTestRule.onNodeWithTag(MainScaffoldTestTags.COMPACT_SHORT_NAV_BAR).assertDoesNotExist()
            composeTestRule.waitForIdle()
            assertEquals(
                50011,
                runBlocking { db.readingProgressDao().getProgressForNovel(5001)?.cid },
            )
        } finally {
            runCatching {
                composeTestRule.runOnIdle { keepScaffoldMounted = false }
                composeTestRule.waitForIdle()
            }
            db.close()
        }
    }

    @Test
    fun readerSessionDuration_pausesInBackgroundForAnalyticsAndReadingSessions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { runnable -> runnable.run() }
        val db = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        var keepScaffoldMounted by mutableStateOf(true)
        try {
            val tocRepo = NovelTocSyncRepository(db)
            val gateway = object : WenkuCatalogGateway {
                override val isApiConfigured: Boolean = true
                override fun resolveCoverUrl(aid: Int): String = ""
                override suspend fun fetchNovelListPage(sortedBy: Wenku8API.NovelSortedBy, pageNumber: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun searchNovelsByField(query: String, searchField: OnlineSearchField, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<Int>())
                override suspend fun fetchNovelShortInfo(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelFullMeta(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelFullIntro(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelVolumeToc(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchChapterContent(aid: Int, cid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchCloudBookshelf(appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<ParsedCloudBookshelfEntry>())
            }
            runBlocking {
                db.novelDao().upsertNovel(
                    NovelEntity(aid = 5002, title = "后台时长联动测试", inBookshelf = true, metaSyncedAtMs = 1_000L),
                )
                tocRepo.syncNovelIndexAtomically(
                    aid = 5002,
                    language = Wenku8API.AppLanguage.SC,
                    requestStartedAtMs = 2_000L,
                    parsedVolumes = listOf(
                        ParsedVolumeToc(
                            vid = 50020,
                            volumeTitle = "第一卷",
                            chapters = listOf(ParsedChapterToc(cid = 50021, chapterTitle = "第一章")),
                        ),
                    ),
                )
                val body = "第一卷 第一章\n" + "    后台暂停计时测试正文段落。\n".repeat(30)
                db.chapterContentDao().upsertChapterContent(
                    ChapterContentEntity(
                        cid = 50021,
                        aid = 5002,
                        contentLang = "SC",
                        contentText = body,
                        byteLength = body.toByteArray().size,
                        sha256Checksum = "sha_50021",
                        downloadedAtMs = 1_000L,
                    ),
                )
            }

            val lifecycleOwner = ScaffoldControlledLifecycleOwner(Lifecycle.State.RESUMED)
            var fakeMonoMs = 10_000L
            val reportedAnalytics = mutableListOf<Pair<Int, Long>>()
            var backDispatcher: androidx.activity.OnBackPressedDispatcher? = null
            var pendingExternalRequest: ReaderLaunchRequest? = ReaderLaunchRequest(
                aid = 5002,
                vid = 50020,
                cid = 50021,
                novelTitle = "后台时长联动测试",
                volumeTitle = "第一卷",
                chapterTitle = "第一章",
            )

            composeTestRule.setContent {
                backDispatcher = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current
                    ?.onBackPressedDispatcher
                if (keepScaffoldMounted) {
                    CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                        Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                                AdaptiveMainScaffold(
                                    preferredHomeDestination = DefaultHomeDestination.BOOKSHELF,
                                    isNetworkAvailableOnColdStart = true,
                                    currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                                    onThemeModeSelected = {},
                                    onDefaultHomeSelected = {},
                                    database = db,
                                    catalogGateway = gateway,
                                    novelTocSyncRepository = tocRepo,
                                    externalReaderLaunchRequest = pendingExternalRequest,
                                    onExternalLaunchConsumed = { pendingExternalRequest = null },
                                    readerSessionClockMonoMs = { fakeMonoMs },
                                    readerIoDispatcher = Dispatchers.Main.immediate,
                                    readerComputeDispatcher = Dispatchers.Main.immediate,
                                    onReaderSessionEndedAnalytics = { aid, durationSec ->
                                        reportedAnalytics += aid to durationSec
                                    },
                                )
                            }
                        }
                    }
                }
            }

            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
            }

            // 1. Read 40s in foreground, then move app to background (ON_PAUSE -> ON_STOP)
            fakeMonoMs += 40_000L
            composeTestRule.runOnIdle {
                lifecycleOwner.handleEvent(Lifecycle.Event.ON_PAUSE)
                fakeMonoMs += 100L
                lifecycleOwner.handleEvent(Lifecycle.Event.ON_STOP)
            }
            composeTestRule.waitForIdle()

            // 2. Spend 5 hours in background
            fakeMonoMs += 5L * 3_600_000L

            // 3. Return to foreground (ON_START -> ON_RESUME), read 25s
            composeTestRule.runOnIdle {
                lifecycleOwner.handleEvent(Lifecycle.Event.ON_START)
                fakeMonoMs += 100L
                lifecycleOwner.handleEvent(Lifecycle.Event.ON_RESUME)
            }
            composeTestRule.waitForIdle()

            fakeMonoMs += 25_000L

            // 4. Open HUD -> TTS -> TTS Settings overlay while staying foreground; spend 2 minutes
            // in TTS Settings (must pause reader duration), then back out to Reader and read 10s
            composeTestRule.onNodeWithTag(ReaderTestTags.VIEWPORT_CONTAINER).performTouchInput {
                click(center)
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(ReaderTestTags.ACTION_TTS).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.TTS_SETTINGS_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReaderTestTags.TTS_SETTINGS_BUTTON).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isEmpty()
            }
            composeTestRule.waitForIdle()

            fakeMonoMs += 120_000L

            // Return from TTS Settings back to Reader
            composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.waitForIdle()

            fakeMonoMs += 10_000L
            // First Back dismisses HUD if visible, second Back exits Reader cleanly
            if (composeTestRule.onAllNodesWithTag(ReaderTestTags.ACTION_TTS).fetchSemanticsNodes().isNotEmpty()) {
                composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
                composeTestRule.waitForIdle()
            }
            composeTestRule.runOnIdle { backDispatcher!!.onBackPressed() }
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReaderTestTags.VIEWPORT_CONTAINER).fetchSemanticsNodes().isEmpty()
            }
            composeTestRule.waitForIdle()

            assertEquals(
                "Analytics reader_session_end must report only active Reader foreground time (40 + 25 + 10 = 75s)",
                listOf(5002 to 75L),
                reportedAnalytics,
            )
            val persistedDurationSec = runBlocking {
                db.readingSessionDao().getAllSessions().sumOf { it.durationSeconds }
            }
            assertEquals(
                "Room reading_sessions must persist only active Reader foreground time (40 + 25 + 10 = 75s)",
                75,
                persistedDurationSec,
            )
        } finally {
            runCatching {
                composeTestRule.runOnIdle { keepScaffoldMounted = false }
                composeTestRule.waitForIdle()
            }
            db.close()
        }
    }

    @Test
    fun reviewList_inScaffold_preservesScrollAcrossDetailExitAndRecreation_andResetsWhenReenteringFromDetail() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { runnable -> runnable.run() }
        val db = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val tempAssetRoot = Files.createTempDirectory("wenku8_scaffold_reviews_test").toFile()
        val testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val requestedThreadPages = CopyOnWriteArrayList<Int>()
        var keepScaffoldMounted by mutableStateOf(true)
        try {
            val page1Items = (1..12).map { index ->
                ParsedReviewThreadItem(
                    rid = 8000 + index,
                    title = "导航书评页一 #$index",
                    uid = 80000 + index,
                    userName = "读者$index",
                    replyCount = index,
                    postTimeFormatted = "2026-11-28 10:00",
                    lastReplyTimeFormatted = "2026-11-28 11:00",
                )
            }
            val page2Items = (13..24).map { index ->
                ParsedReviewThreadItem(
                    rid = 8000 + index,
                    title = "导航书评页二 #$index",
                    uid = 80000 + index,
                    userName = "读者$index",
                    replyCount = index,
                    postTimeFormatted = "2026-11-27 10:00",
                    lastReplyTimeFormatted = "2026-11-27 11:00",
                )
            }
            val gateway = object : WenkuCatalogGateway {
                override val isApiConfigured: Boolean = true
                override fun resolveCoverUrl(aid: Int): String = ""
                override suspend fun fetchNovelListPage(sortedBy: Wenku8API.NovelSortedBy, pageNumber: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun searchNovelsByField(query: String, searchField: OnlineSearchField, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<Int>())
                override suspend fun fetchNovelShortInfo(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchNovelFullMeta(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(
                        ParsedNovelFullMeta(
                            aid = aid,
                            title = "书评滚动测试小说",
                            author = "测试作者",
                            bookStatus = "连载中",
                            lastUpdate = "2026-11-29",
                        ),
                    )
                override suspend fun fetchNovelFullIntro(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success("简介正文")
                override suspend fun fetchNovelVolumeToc(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<ParsedVolumeToc>())
                override suspend fun fetchChapterContent(aid: Int, cid: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.ApiNotConfigured
                override suspend fun fetchCloudBookshelf(appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(emptyList<ParsedCloudBookshelfEntry>())
                override suspend fun fetchReviewThreadListPage(aid: Int, pageNumber: Int, appLanguage: Wenku8API.AppLanguage): WenkuApiResult<ParsedReviewThreadPage> {
                    requestedThreadPages.add(pageNumber)
                    return WenkuApiResult.Success(
                        ParsedReviewThreadPage(
                            totalPages = 2,
                            items = if (pageNumber == 1) page1Items else page2Items,
                        ),
                    )
                }
                override suspend fun fetchReviewReplyPage(rid: Int, pageNumber: Int, appLanguage: Wenku8API.AppLanguage) =
                    WenkuApiResult.Success(
                        ParsedReviewReplyPage(
                            totalPages = 1,
                            items = listOf(
                                ParsedReviewReplyItem(
                                    uid = 80018,
                                    userName = "读者18",
                                    replyTimeFormatted = "2026-11-27 10:00",
                                    content = "详情页一楼正文",
                                ),
                            ),
                        ),
                    )
            }

            runBlocking {
                db.novelDao().upsertNovel(
                    NovelEntity(aid = 5003, title = "书评滚动测试小说", author = "测试作者", metaSyncedAtMs = 1_000L),
                )
            }
            val tocRepo = NovelTocSyncRepository(db)
            val bookshelfRepo = BookshelfRepository(
                database = db,
                catalogGateway = gateway,
                novelTocSyncRepository = tocRepo,
                userSessionRepository = null,
                ioDispatcher = Dispatchers.Unconfined,
            )
            val detailRepo = NovelDetailRepository(
                database = db,
                catalogGateway = gateway,
                novelTocSyncRepository = tocRepo,
                ioDispatcher = Dispatchers.Unconfined,
            )
            val downloadRepo = NovelDownloadRepository(
                database = db,
                catalogGateway = gateway,
                novelTocSyncRepository = tocRepo,
                assetRootsProvider = { listOf(tempAssetRoot) },
                applicationScope = testScope,
                appContext = null,
                ioDispatcher = Dispatchers.Unconfined,
            )
            val reviewsRepo = ReviewsRepository(
                database = db,
                catalogGateway = gateway,
                userSessionRepository = null,
                ioDispatcher = Dispatchers.Unconfined,
            )

            var externalAid by mutableIntStateOf(5003)
            val restorationTester = StateRestorationTester(composeTestRule)
            restorationTester.setContent {
                if (keepScaffoldMounted) {
                    Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                        Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                            AdaptiveMainScaffold(
                                preferredHomeDestination = DefaultHomeDestination.BOOKSHELF,
                                isNetworkAvailableOnColdStart = true,
                                currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                                onThemeModeSelected = {},
                                onDefaultHomeSelected = {},
                                database = db,
                                catalogGateway = gateway,
                                novelTocSyncRepository = tocRepo,
                                bookshelfRepository = bookshelfRepo,
                                novelDetailRepository = detailRepo,
                                novelDownloadRepository = downloadRepo,
                                reviewsRepository = reviewsRepo,
                                externalOpenNovelAid = externalAid,
                                onExternalLaunchConsumed = { externalAid = 0 },
                                readerIoDispatcher = Dispatchers.Main.immediate,
                                readerComputeDispatcher = Dispatchers.Main.immediate,
                            )
                        }
                    }
                }
            }

            // 1. Open reviews from NovelDetailScreen.
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON).performClick()

            // 2. Paginate to page 2 and scroll to item #18 (rid=8018), then open thread detail.
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8001").fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
            composeTestRule.waitUntil(5_000) {
                requestedThreadPages.size >= 2 &&
                    composeTestRule.onAllNodesWithTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR).fetchSemanticsNodes().isEmpty()
            }
            composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(17)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8018")
                .assertIsDisplayed()
                .performClick()

            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1").fetchSemanticsNodes().isNotEmpty()
            }

            // 3. Emulate Activity recreation while inside ReviewThreadScreen -> thread stays mounted (#229)
            //    and backing out to ReviewListScreen still restores item #18 without refetching (#236)!
            restorationTester.emulateSavedInstanceStateRestore()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReviewScreensTestTags.REVIEW_LIST_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.waitForIdle()

            assertEquals(listOf(1, 2), requestedThreadPages.toList())
            composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8018")
                .assertIsDisplayed()
            assertTrue(
                composeTestRule.onAllNodesWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8001")
                    .fetchSemanticsNodes()
                    .isEmpty(),
            )

            // 4. Exit ReviewListScreen back to NovelDetailScreen -> session cache is cleared.
            composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_BACK_BUTTON).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON).fetchSemanticsNodes().isNotEmpty()
            }
            assertNull(reviewsRepo.threadListSession.value)

            // 5. Re-enter reviews from NovelDetailScreen -> fresh session reloads page 1 at top (index 0).
            composeTestRule.onNodeWithTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON).performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8001").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(listOf(1, 2, 1), requestedThreadPages.toList())
            composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8001")
                .assertIsDisplayed()

            // 6. External deep link while inside ReviewThread clears active review session cleanly.
            composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8001")
                .performClick()
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(ReviewScreensTestTags.REVIEW_THREAD_SCREEN).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.runOnIdle { externalAid = 5003 }
            composeTestRule.waitUntil(5_000) {
                composeTestRule.onAllNodesWithTag(NovelDetailTestTags.SCREEN_ROOT).fetchSemanticsNodes().isNotEmpty()
            }
            assertNull(reviewsRepo.threadListSession.value)
        } finally {
            runCatching {
                composeTestRule.runOnIdle { keepScaffoldMounted = false }
                composeTestRule.waitForIdle()
            }
            testScope.cancel()
            db.close()
            tempAssetRoot.deleteRecursively()
        }
    }

    @Test
    fun manifestMainActivity_keepsStaticScreenOrientationUnspecified_andScaffoldSyncsGlobalOrientation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val activityInfo = context.packageManager.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            0,
        )
        assertEquals(
            "MainActivity must not hardcode a static manifest orientation lock (#238)",
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            activityInfo.screenOrientation,
        )

        val hostActivity = Robolectric.buildActivity(Activity::class.java).setup().get()
        var prefs by mutableStateOf(Wenku8UserPreferences())

        composeTestRule.setContent {
            LaunchedEffect(prefs.screenOrientationMode) {
                hostActivity.applyScreenOrientationMode(prefs.screenOrientationMode)
            }
            Wenku8ExpressiveTheme {
                AdaptiveMainScaffold(
                    preferredHomeDestination = DefaultHomeDestination.LATEST,
                    isNetworkAvailableOnColdStart = true,
                    currentThemeMode = prefs.themeMode,
                    onThemeModeSelected = { prefs = prefs.copy(themeMode = it) },
                    onDefaultHomeSelected = { prefs = prefs.copy(defaultHomeDestination = it) },
                    userPreferences = prefs,
                    onScreenOrientationModeSelected = { mode ->
                        prefs = prefs.copy(screenOrientationMode = mode)
                    },
                )
            }
        }

        // Open Profile tab -> Appearance subscreen -> switch orientation modes.
        composeTestRule.onNodeWithTag(MainScaffoldTestTags.NAV_ITEM_PREFIX + TopLevelDestination.PROFILE.routeKey)
            .performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule.onAllNodesWithTag(ProfileStudioTestTags.ENTRY_APPEARANCE)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ProfileStudioTestTags.ENTRY_APPEARANCE).performClick()
        composeTestRule.waitUntil(5_000) {
            composeTestRule
                .onAllNodesWithTag("${ProfileStudioTestTags.ORIENTATION_CHIP_PREFIX}${AppScreenOrientationMode.PORTRAIT.name}")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule
            .onNodeWithTag("${ProfileStudioTestTags.ORIENTATION_CHIP_PREFIX}${AppScreenOrientationMode.PORTRAIT.name}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, hostActivity.requestedOrientation)

        composeTestRule
            .onNodeWithTag("${ProfileStudioTestTags.ORIENTATION_CHIP_PREFIX}${AppScreenOrientationMode.LANDSCAPE.name}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, hostActivity.requestedOrientation)

        composeTestRule
            .onNodeWithTag("${ProfileStudioTestTags.ORIENTATION_CHIP_PREFIX}${AppScreenOrientationMode.AUTO.name}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, hostActivity.requestedOrientation)
    }
}

private class ScaffoldControlledLifecycleOwner(initialState: Lifecycle.State) : LifecycleOwner {
    private val registry = LifecycleRegistry(this).apply {
        currentState = initialState
    }

    override val lifecycle: Lifecycle
        get() = registry

    fun handleEvent(event: Lifecycle.Event) {
        registry.handleLifecycleEvent(event)
    }
}
