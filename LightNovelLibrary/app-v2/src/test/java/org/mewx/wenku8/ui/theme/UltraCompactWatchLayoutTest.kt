package org.mewx.wenku8.ui.theme

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.remote.api.OnlineSearchField
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.parser.ParsedCloudBookshelfEntry
import org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta
import org.mewx.wenku8.data.remote.parser.ParsedNovelListItem
import org.mewx.wenku8.data.remote.parser.ParsedNovelListPage
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.data.repository.BookshelfSortMode
import org.mewx.wenku8.data.repository.BookshelfViewMode
import org.mewx.wenku8.data.repository.DiscoveryRepository
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.domain.model.LatestFeedCategory
import org.mewx.wenku8.ui.bookshelf.BookshelfScreen
import org.mewx.wenku8.ui.bookshelf.BookshelfTestTags
import org.mewx.wenku8.ui.discovery.DiscoveryTestTags
import org.mewx.wenku8.ui.discovery.LatestScreen
import org.mewx.wenku8.ui.discovery.RankingsScreen
import org.mewx.wenku8.ui.profile.DirectUpdateAvailableDialog
import org.mewx.wenku8.ui.profile.ProfileAccountTestTags
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

/**
 * Robolectric Compose UI regression tests locked to real smartwatch dimensions
 * (`378×496 px @ 320 dpi` => `w189dp-h248dp-xhdpi`) verifying that [Wenku8ExpressiveTheme]'s
 * automatic ultra-compact display scaling eliminates layout overflow across primary screens and
 * update dialogs without altering global system DPI.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w189dp-h248dp-xhdpi")
class UltraCompactWatchLayoutTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: Wenku8Database
    private lateinit var gateway: FakeWatchGateway
    private lateinit var tocSyncRepository: NovelTocSyncRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = Executor { it.run() }
        database = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        gateway = FakeWatchGateway()
        tocSyncRepository = NovelTocSyncRepository(database)
    }

    @After
    fun tearDown() {
        runCatching { composeTestRule.waitForIdle() }
        database.close()
    }

    @Test
    fun expressiveTheme_automaticallyScalesWatchDensityAndConfiguration() {
        var resolvedDensity = 0f
        var resolvedWidthDp = 0
        var resolvedHeightDp = 0

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                resolvedDensity = LocalDensity.current.density
                resolvedWidthDp = LocalConfiguration.current.screenWidthDp
                resolvedHeightDp = LocalConfiguration.current.screenHeightDp
            }
        }
        composeTestRule.waitForIdle()

        assertTrue("Expected watch density to scale down from 2.0f, got $resolvedDensity", resolvedDensity in 1.1f..1.35f)
        assertTrue("Expected scaled logical width >= 300dp, got ${resolvedWidthDp}dp", resolvedWidthDp >= 300)
        assertTrue("Expected scaled logical height >= 380dp, got ${resolvedHeightDp}dp", resolvedHeightDp >= 380)
    }

    @Test
    fun latestScreen_onWatchViewport_displaysAllTabsAndNovelCardWithoutOverflow() {
        val discoveryRepo = DiscoveryRepository(database = database, apiClient = gateway)
        var effectiveWidthDp = 0.dp

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                effectiveWidthDp = LocalConfiguration.current.screenWidthDp.dp
                Surface(modifier = Modifier.fillMaxSize()) {
                    LatestScreen(
                        discoveryRepository = discoveryRepo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onOpenSearch = {},
                        onNovelClicked = {},
                        onOpenNetworkDiagnostics = {},
                        enableLiveAdViewInflation = false,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        LatestFeedCategory.entries.forEach { category ->
            composeTestRule
                .onNodeWithTag(DiscoveryTestTags.LATEST_TAB_PREFIX + category.name)
                .assertIsDisplayed()
                .assertWithinWidth(effectiveWidthDp)
        }
        composeTestRule
            .onNodeWithText("玻璃妹妹")
            .assertIsDisplayed()
            .assertWithinWidth(effectiveWidthDp)
    }

    @Test
    fun bookshelfScreen_onWatchViewport_displaysHeaderControlsAndBookItem() {
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 1001,
                    title = "为美好的世界献上祝福",
                    author = "晓枣",
                    bookStatus = "已完成",
                    inBookshelf = true,
                ),
            )
        }
        val bookshelfRepo = BookshelfRepository(
            database = database,
            catalogGateway = gateway,
            novelTocSyncRepository = tocSyncRepository,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Unconfined,
        )
        var effectiveWidthDp = 0.dp

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                effectiveWidthDp = LocalConfiguration.current.screenWidthDp.dp
                Surface(modifier = Modifier.fillMaxSize()) {
                    BookshelfScreen(
                        bookshelfRepository = bookshelfRepo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        viewMode = BookshelfViewMode.DETAIL_LIST,
                        onViewModeSelected = {},
                        sortMode = BookshelfSortMode.MANUAL_ORDER,
                        onSortModeSelected = {},
                        onOpenOnlineSearch = {},
                        onNovelClicked = {},
                        onContinueReadingClicked = {},
                        onOpenLoginSheet = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        BookshelfViewMode.entries.forEach { mode ->
            composeTestRule
                .onNodeWithTag(BookshelfTestTags.VIEW_MODE_CHIP_PREFIX + mode.name)
                .assertIsDisplayed()
                .assertWithinWidth(effectiveWidthDp)
        }
        composeTestRule
            .onNodeWithText("为美好的世界献上祝福")
            .assertIsDisplayed()
            .assertWithinWidth(effectiveWidthDp)
    }

    @Test
    fun rankingsScreen_onWatchViewport_displaysChipsAndRankedNovelWithoutOverflow() {
        val discoveryRepo = DiscoveryRepository(database = database, apiClient = gateway)
        var effectiveWidthDp = 0.dp

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                effectiveWidthDp = LocalConfiguration.current.screenWidthDp.dp
                Surface(modifier = Modifier.fillMaxSize()) {
                    RankingsScreen(
                        discoveryRepository = discoveryRepo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onOpenSearch = {},
                        onNovelClicked = {},
                        onOpenNetworkDiagnostics = {},
                        enableLiveAdViewInflation = false,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithText("玻璃妹妹")
            .assertIsDisplayed()
            .assertWithinWidth(effectiveWidthDp)
    }

    @Test
    fun updateAvailableDialog_onWatchViewport_displaysFullBodyAndButtonsWithinBounds() {
        var effectiveWidthDp = 0.dp

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.CLASSIC_BLUE) {
                effectiveWidthDp = LocalConfiguration.current.screenWidthDp.dp
                DirectUpdateAvailableDialog(
                    currentVersionCode = 110,
                    latestVersionCode = 112,
                    downloadPageUrl = "https://wenku8.mewx.org/",
                    onDismiss = {},
                    onOpenDownloadUrl = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule
            .onNodeWithTag(ProfileAccountTestTags.UPDATE_AVAILABLE_DIALOG)
            .assertIsDisplayed()
            .assertWithinWidth(effectiveWidthDp)
        composeTestRule.onNodeWithText("发现新版本").assertIsDisplayed()
        composeTestRule.onNodeWithText("前往下载页").assertIsDisplayed()
        composeTestRule.onNodeWithText("稍后再说").assertIsDisplayed()
    }

    private fun SemanticsNodeInteraction.assertWithinWidth(
        viewportWidth: Dp,
        tolerance: Dp = 2.dp,
    ): SemanticsNodeInteraction {
        val bounds = getUnclippedBoundsInRoot()
        assertTrue("Expected positive width, got ${bounds.width}", bounds.width > 0.dp)
        assertTrue("Expected positive height, got ${bounds.height}", bounds.height > 0.dp)
        assertTrue("Expected left >= -$tolerance, got ${bounds.left}", bounds.left >= -tolerance)
        assertTrue(
            "Expected right <= ${viewportWidth + tolerance}, got ${bounds.right}",
            bounds.right <= viewportWidth + tolerance,
        )
        return this
    }

    private class FakeWatchGateway : WenkuCatalogGateway {
        override val isApiConfigured: Boolean = true
        override val minReplyTextLength: Int = 7
        override fun resolveCoverUrl(aid: Int): String = ""

        override suspend fun fetchNovelListPage(
            sortedBy: Wenku8API.NovelSortedBy,
            pageNumber: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListPage> = WenkuApiResult.Success(
            ParsedNovelListPage(
                totalPages = 1,
                items = listOf(
                    ParsedNovelListItem(
                        aid = 4561,
                        title = "玻璃妹妹",
                        author = "咏坂雄二",
                        bookStatus = "已完成",
                        lastUpdate = "2026-12-05",
                        tagsCsv = "校园 青春 黑暗",
                        introShort = "私立吏家高中的屋顶上发生的故事。",
                    ),
                ),
            ),
        )

        override suspend fun searchNovelsByField(
            query: String,
            searchField: OnlineSearchField,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<Int>> = WenkuApiResult.Success(emptyList())

        override suspend fun fetchNovelShortInfo(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListItem> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchNovelFullMeta(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelFullMeta> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchNovelFullIntro(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<String> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchNovelVolumeToc(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<ParsedVolumeToc>> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchChapterContent(
            aid: Int,
            cid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<String> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchCloudBookshelf(
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.Success(emptyList())
    }
}
