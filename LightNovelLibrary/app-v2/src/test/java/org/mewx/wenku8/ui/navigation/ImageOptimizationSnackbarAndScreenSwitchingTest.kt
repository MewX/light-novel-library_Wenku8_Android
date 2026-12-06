package org.mewx.wenku8.ui.navigation

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.Uri
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.R
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.media.ImageAssetCategory
import org.mewx.wenku8.data.media.ImageLoadFailureKind
import org.mewx.wenku8.data.media.ImageLoadHealthMonitor
import org.mewx.wenku8.data.media.LocalImageRouteRetryEpoch
import org.mewx.wenku8.data.media.WenkuCoilHealthEventListener
import org.mewx.wenku8.data.media.WenkuCoverAsyncImage
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.media.rememberEffectiveRouteRetryEpoch
import org.mewx.wenku8.data.remote.api.OnlineSearchField
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsEndpointConfig
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsEndpointResolution
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsProbeTransport
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsRunner
import org.mewx.wenku8.data.remote.diagnostics.ManifestRepository
import org.mewx.wenku8.data.remote.diagnostics.NetworkConnectivityObserver
import org.mewx.wenku8.data.remote.diagnostics.NetworkSnapshot
import org.mewx.wenku8.data.remote.diagnostics.ProbeArmConfig
import org.mewx.wenku8.data.remote.diagnostics.ProbeErrorCategory
import org.mewx.wenku8.data.remote.diagnostics.ProbeSampleResult
import org.mewx.wenku8.data.remote.diagnostics.RelayRouteController
import org.mewx.wenku8.data.remote.diagnostics.RoutingLocalStore
import org.mewx.wenku8.data.remote.diagnostics.ValidatedRelayEndpoint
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
import org.mewx.wenku8.ui.detail.NovelDetailTestTags
import org.mewx.wenku8.ui.diagnostics.NetworkDiagnosticsTestTags
import org.mewx.wenku8.ui.diagnostics.NetworkDiagnosticsViewModel
import org.mewx.wenku8.ui.profile.ProfileStudioTestTags
import org.mewx.wenku8.ui.reader.ArtbookLightboxOverlay
import org.mewx.wenku8.ui.reader.ArtbookTestTags
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ImageOptimizationSnackbarAndScreenSwitchingTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @get:Rule
    val tempFolder = TemporaryFolder()

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @After
    fun tearDown() {
        SingletonImageLoader.reset()
    }

    private data class RecordedCoverFetch(
        val aid: Int,
        val retryEpoch: Long,
        val url: String,
    )

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    private fun installCountingCoverImageLoader(
        context: Context,
        recordedFetches: CopyOnWriteArrayList<RecordedCoverFetch>,
        healthMonitor: ImageLoadHealthMonitor? = null,
        shouldFail: (aid: Int, retryEpoch: Long) -> Boolean,
    ) {
        val fetcherFactory = Fetcher.Factory<Uri> { data, options, _ ->
            val url = data.toString()
            val aid = WenkuImageRequests.extractCoverAidFromUrl(url) ?: return@Factory null
            val retryEpoch = options.extras[WenkuImageRequests.WENKU_ROUTE_RETRY_EPOCH_EXTRA_KEY] ?: 0L
            Fetcher {
                recordedFetches.add(RecordedCoverFetch(aid = aid, retryEpoch = retryEpoch, url = url))
                if (shouldFail(aid, retryEpoch)) {
                    throw UnknownHostException("Simulated blocked cover host for aid=$aid epoch=$retryEpoch")
                }
                ImageFetchResult(
                    image = ColorImage(color = 0xFF336699.toInt(), width = 120, height = 170),
                    isSampled = false,
                    dataSource = DataSource.NETWORK,
                )
            }
        }
        val builder = ImageLoader.Builder(context)
            .coroutineContext(Dispatchers.Unconfined)
            .components {
                add(fetcherFactory)
            }
        if (healthMonitor != null) {
            builder.eventListenerFactory(
                WenkuCoilHealthEventListener.Factory(
                    healthMonitor = healthMonitor,
                    diskCacheProvider = { null },
                ),
            )
        }
        val loader = builder.build()
        SingletonImageLoader.setUnsafe(loader)
    }

    @Test
    fun lazyColumnViewportOnlyReload_reloadsOnlyVisibleFailedCovers_neverScrolledPastOrSucceededOnes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordedFetches = CopyOnWriteArrayList<RecordedCoverFetch>()
        // Odd covers fail on epoch 0 and succeed on epoch >= 1; even covers succeed immediately on epoch 0.
        installCountingCoverImageLoader(
            context = context,
            recordedFetches = recordedFetches,
            shouldFail = { aid, epoch -> aid % 2 == 1 && epoch == 0L },
        )

        var routeEpoch by mutableLongStateOf(0L)
        lateinit var scrollToIndex: (Int) -> Unit
        val allAids = (1..30).toList()

        composeTestRule.setContent {
            val listState = rememberLazyListState()
            val scope = rememberCoroutineScope()
            scrollToIndex = { idx ->
                scope.launch { listState.scrollToItem(idx) }
            }
            CompositionLocalProvider(LocalImageRouteRetryEpoch provides routeEpoch) {
                Box(modifier = Modifier.size(width = 412.dp, height = 600.dp)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("viewport_test_lazy_column"),
                    ) {
                        items(allAids, key = { it }) { aid ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp),
                            ) {
                                WenkuCoverAsyncImage(
                                    aid = aid,
                                    coverUrl = "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                                    contentDescription = "cover_$aid",
                                    modifier = Modifier.size(width = 96.dp, height = 132.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Confirm initial visible covers (1..4) attempted at epoch 0
        assertTrue(recordedFetches.any { it.aid == 1 && it.retryEpoch == 0L })
        assertTrue(recordedFetches.any { it.aid == 2 && it.retryEpoch == 0L })

        // Scroll far down so items 1..15 are scrolled completely PAST and items 21..25 are in viewport
        composeTestRule.runOnIdle { scrollToIndex(20) }
        composeTestRule.waitForIdle()
        assertTrue("Item 21 should have attempted initial load at epoch 0", recordedFetches.any { it.aid == 21 && it.retryEpoch == 0L })

        // Clear fetch log, then activate optimized route (epoch 0 -> 1)
        recordedFetches.clear()
        routeEpoch = 1L
        composeTestRule.waitForIdle()

        val retriedAids = recordedFetches.map { it.aid }.toSet()
        // 1. Visible failed odd items MUST reload at epoch 1
        assertTrue("Visible failed cover #21 must reload on route activation (got $retriedAids)", 21 in retriedAids)
        assertTrue("Visible failed cover #23 must reload on route activation (got $retriedAids)", 23 in retriedAids)
        assertTrue(recordedFetches.all { it.retryEpoch == 1L })

        // 2. Scrolled-past failed items (1..15) MUST NOT reload!
        val scrolledPastReloads = retriedAids.filter { it <= 15 }
        assertTrue(
            "Scrolled-past covers must NEVER reload on route activation, but reloaded: $scrolledPastReloads",
            scrolledPastReloads.isEmpty(),
        )

        // 3. Visible already-succeeded even items (22, 24) MUST NOT reload!
        val succeededReloads = retriedAids.filter { it % 2 == 0 }
        assertTrue(
            "Already-succeeded visible covers must NEVER reload on route activation, but reloaded: $succeededReloads",
            succeededReloads.isEmpty(),
        )

        // 4. Scrolling back up to item 0 naturally loads failed cover #1 at epoch 1!
        recordedFetches.clear()
        composeTestRule.runOnIdle { scrollToIndex(0) }
        composeTestRule.waitForIdle()
        assertTrue(
            "Scrolling back to previously failed cover #1 must load cleanly at epoch 1",
            recordedFetches.any { it.aid == 1 && it.retryEpoch == 1L },
        )
    }

    @Test
    fun horizontalPagerOffscreenFailedPage_doesNotReloadWhileOffscreen_reloadsImmediatelyOnSwipeIn() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordedFetches = CopyOnWriteArrayList<RecordedCoverFetch>()
        installCountingCoverImageLoader(
            context = context,
            recordedFetches = recordedFetches,
            shouldFail = { _, epoch -> epoch == 0L },
        )

        var routeEpoch by mutableLongStateOf(0L)
        lateinit var jumpToPage: (Int) -> Unit
        val pageAids = listOf(401, 402, 403)

        composeTestRule.setContent {
            val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageAids.size })
            val scope = rememberCoroutineScope()
            jumpToPage = { page ->
                scope.launch { pagerState.scrollToPage(page) }
            }
            CompositionLocalProvider(LocalImageRouteRetryEpoch provides routeEpoch) {
                Box(modifier = Modifier.size(width = 412.dp, height = 600.dp)) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        val aid = pageAids[page]
                        Box(modifier = Modifier.fillMaxSize()) {
                            WenkuCoverAsyncImage(
                                aid = aid,
                                coverUrl = "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                                contentDescription = "pager_cover_$aid",
                                modifier = Modifier.size(width = 200.dp, height = 300.dp),
                            )
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Both page 0 (visible) and page 1 (off-screen via beyondViewportPageCount = 1) failed at epoch 0
        assertTrue(recordedFetches.any { it.aid == 401 && it.retryEpoch == 0L })
        assertTrue(recordedFetches.any { it.aid == 402 && it.retryEpoch == 0L })

        // Activate optimization while viewing page 0 -> ONLY page 0 reloads; off-screen page 1 stays idle!
        recordedFetches.clear()
        routeEpoch = 1L
        composeTestRule.waitForIdle()

        assertTrue("Visible page 0 cover must reload immediately", recordedFetches.any { it.aid == 401 && it.retryEpoch == 1L })
        assertFalse(
            "Off-screen composed pager page 1 must NOT reload while off-screen",
            recordedFetches.any { it.aid == 402 },
        )

        // Swipe to page 1 -> off-screen failed page 1 reloads IMMEDIATELY upon becoming visible!
        recordedFetches.clear()
        composeTestRule.runOnIdle { jumpToPage(1) }
        composeTestRule.waitForIdle()
        assertTrue(
            "Swiping onto previously failed pager page 1 must reload immediately at epoch 1",
            recordedFetches.any { it.aid == 402 && it.retryEpoch == 1L },
        )
    }

    @Test
    fun artbookLightboxHorizontalPager_reloadsOnlyCurrentFailedPageOnRouteActivation_andDefersOffscreenPageUntilSwipedIn() {
        val validBitmapFile = createValidJpegFile("artbook_valid.jpg")
        var routeEpoch by mutableLongStateOf(0L)
        val resolveLog = CopyOnWriteArrayList<Pair<String, Long>>()

        val url0 = "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg"
        val url1 = "https://pic.wenku8.com/pictures/3/3770/141001/2.jpg"
        val url2 = "https://pic.wenku8.com/pictures/3/3770/141001/3.jpg"

        composeTestRule.setContent {
            CompositionLocalProvider(LocalImageRouteRetryEpoch provides routeEpoch) {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    ArtbookLightboxOverlay(
                        novelTitle = "测试轻小说",
                        chapterTitle = "第一卷 插图",
                        imageUrls = listOf(url0, url1, url2),
                        initialImageIndex = 0,
                        imageFileResolver = { url ->
                            val currentEpoch = routeEpoch
                            resolveLog.add(url to currentEpoch)
                            if (currentEpoch == 0L) null else validBitmapFile
                        },
                        ioDispatcher = Dispatchers.Unconfined,
                        onDismiss = {},
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Both page 0 (visible) and page 1 (composed off-screen via beyondViewportPageCount=1) failed at epoch 0
        composeTestRule.onAllNodesWithTag(ArtbookTestTags.RETRY_BUTTON).assertCountEquals(2)
        assertTrue(resolveLog.any { it.first == url0 && it.second == 0L })
        assertTrue(resolveLog.any { it.first == url1 && it.second == 0L })

        // Activate optimization while on page 0 -> ONLY page 0 reloads & recovers; off-screen page 1 stays idle!
        resolveLog.clear()
        routeEpoch = 1L
        composeTestRule.waitForIdle()

        assertTrue("Visible Artbook page 0 must auto-reload on route activation", resolveLog.any { it.first == url0 && it.second == 1L })
        assertFalse(
            "Off-screen Artbook pager page 1 must NOT reload while off-screen",
            resolveLog.any { it.first == url1 },
        )
        composeTestRule.onAllNodesWithTag(ArtbookTestTags.RETRY_BUTTON).assertCountEquals(1)

        // Tap thumbnail 1 to switch to page 1 -> page 1 reloads immediately upon becoming current page!
        resolveLog.clear()
        composeTestRule.onNodeWithTag("${ArtbookTestTags.THUMBNAIL_PREFIX}1").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            "Switching to previously failed Artbook page 1 must reload immediately on view",
            resolveLog.any { it.first == url1 && it.second == 1L },
        )
        composeTestRule.onAllNodesWithTag(ArtbookTestTags.RETRY_BUTTON).assertCountEquals(0)
    }

    @Test
    fun occludedUnderlyingScreenUnderLightbox_staysFrozenWhileOccluded_andReloadsOnlyWhenClosed() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val recordedFetches = CopyOnWriteArrayList<RecordedCoverFetch>()
        installCountingCoverImageLoader(
            context = context,
            recordedFetches = recordedFetches,
            shouldFail = { _, epoch -> epoch == 0L },
        )

        var routeEpoch by mutableLongStateOf(0L)
        var isLightboxOpen by mutableStateOf(true)

        composeTestRule.setContent {
            CompositionLocalProvider(LocalImageRouteRetryEpoch provides routeEpoch) {
                Box(modifier = Modifier.size(width = 412.dp, height = 600.dp)) {
                    val underlyingEpoch = rememberEffectiveRouteRetryEpoch(isOccluded = isLightboxOpen)
                    CompositionLocalProvider(LocalImageRouteRetryEpoch provides underlyingEpoch) {
                        WenkuCoverAsyncImage(
                            aid = 501,
                            coverUrl = "https://img.wenku8.com/image/0/501/501s.jpg",
                            contentDescription = "underlying_cover",
                            modifier = Modifier.size(width = 120.dp, height = 168.dp),
                        )
                    }
                    if (isLightboxOpen) {
                        WenkuCoverAsyncImage(
                            aid = 502,
                            coverUrl = "https://img.wenku8.com/image/0/502/502s.jpg",
                            contentDescription = "lightbox_cover",
                            modifier = Modifier.size(width = 240.dp, height = 340.dp),
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        assertTrue(recordedFetches.any { it.aid == 501 && it.retryEpoch == 0L })
        assertTrue(recordedFetches.any { it.aid == 502 && it.retryEpoch == 0L })

        // Route activates while lightbox is open -> ONLY foreground lightbox image reloads; underlying stays frozen!
        recordedFetches.clear()
        routeEpoch = 1L
        composeTestRule.waitForIdle()

        assertTrue("Foreground lightbox image must reload immediately", recordedFetches.any { it.aid == 502 && it.retryEpoch == 1L })
        assertFalse(
            "Occluded underlying screen cover must NOT reload while lightbox covers it",
            recordedFetches.any { it.aid == 501 },
        )

        // Close lightbox -> underlying screen unfreezes and its visible failed cover reloads cleanly!
        recordedFetches.clear()
        isLightboxOpen = false
        composeTestRule.waitForIdle()
        assertTrue(
            "Underlying cover must reload once lightbox closes and reveals it",
            recordedFetches.any { it.aid == 501 && it.retryEpoch == 1L },
        )
    }

    @Test
    fun tabAndSceneSwitching_dismissibleSnackbarPersistsAcrossTabs_hidesInDiagnostics_andNeverNagsAfterDismiss() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        var nowMs = 10_000L
        val healthMonitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { false },
            monoClockMs = { nowMs },
        )
        val diagScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val diagFactory = buildTestDiagnosticsViewModelFactory(app, diagScope)

        val expectedPromptText = app.getString(R.string.image_health_cover_failed_prompt)
        val expectedActionText = app.getString(R.string.image_health_action_enable_optimize)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                        AdaptiveMainScaffold(
                            preferredHomeDestination = DefaultHomeDestination.LATEST,
                            isNetworkAvailableOnColdStart = true,
                            currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                            onThemeModeSelected = {},
                            onDefaultHomeSelected = {},
                            imageLoadHealthMonitor = healthMonitor,
                            networkDiagnosticsViewModelFactory = diagFactory,
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Trigger global cover failure (3 distinct covers fail fast)
            for (aid in 1..3) {
                healthMonitor.onLoadFailed(
                    "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                    ImageLoadFailureKind.FAST_TRANSPORT_FAILURE,
                )
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(MainScaffoldTestTags.IMAGE_HEALTH_OPTIMIZE_SNACKBAR).assertIsDisplayed()
            composeTestRule.onNodeWithText(expectedPromptText).assertIsDisplayed()
            composeTestRule.onNodeWithText(expectedActionText).assertIsDisplayed()

            // Switch tabs rapidly back and forth: Latest -> Bookshelf -> Rankings -> Profile -> Latest
            for (dest in listOf(
                TopLevelDestination.BOOKSHELF,
                TopLevelDestination.RANKINGS,
                TopLevelDestination.PROFILE,
                TopLevelDestination.LATEST,
                TopLevelDestination.BOOKSHELF,
                TopLevelDestination.PROFILE,
            )) {
                composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}${dest.routeKey}").performClick()
                composeTestRule.waitForIdle()
                composeTestRule.onNodeWithText(expectedPromptText).assertIsDisplayed()
            }

            // Enter NetworkDiagnostics screen -> Snackbar MUST hide cleanly (NOT permanently dismissed!)
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX}profile")
                .performScrollToNode(hasTestTag(ProfileStudioTestTags.OPEN_DIAGNOSTICS_BUTTON))
            composeTestRule.onNodeWithTag(ProfileStudioTestTags.OPEN_DIAGNOSTICS_BUTTON).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(NetworkDiagnosticsTestTags.SCREEN_ROOT).assertIsDisplayed()
            composeTestRule.onNodeWithText(expectedPromptText).assertDoesNotExist()
            assertNotNull(
                "Entering NetworkDiagnostics must hide Snackbar without marking session dismissed",
                healthMonitor.activePrompt.value,
            )

            // Navigate back from NetworkDiagnostics -> Snackbar returns cleanly!
            composeTestRule.onNodeWithTag(NetworkDiagnosticsTestTags.BACK_BUTTON).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(expectedPromptText).assertIsDisplayed()

            // Explicitly dismiss the Snackbar via its X button!
            composeTestRule.onNode(
                hasAnyAncestor(hasTestTag(MainScaffoldTestTags.IMAGE_HEALTH_OPTIMIZE_SNACKBAR)) and
                    hasClickAction() and
                    !hasText(expectedActionText),
            ).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(expectedPromptText).assertDoesNotExist()
            assertNull(healthMonitor.activePrompt.value)

            // Switch tabs back and forth again AND trigger 5 more failures on same network -> MUST NEVER re-appear!
            nowMs += 30L * 60_000L
            for (dest in listOf(TopLevelDestination.LATEST, TopLevelDestination.RANKINGS, TopLevelDestination.BOOKSHELF)) {
                composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}${dest.routeKey}").performClick()
                composeTestRule.waitForIdle()
            }
            for (aid in 10..15) {
                healthMonitor.onLoadFailed(
                    "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                    ImageLoadFailureKind.FAST_TRANSPORT_FAILURE,
                )
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(expectedPromptText).assertDoesNotExist()

            // Simulate Wi-Fi -> 5G network transition -> detection resets and can prompt again!
            healthMonitor.onNetworkTransition()
            for (aid in 21..23) {
                healthMonitor.onLoadFailed(
                    "https://img.wenku8.com/image/0/$aid/${aid}s.jpg",
                    ImageLoadFailureKind.FAST_TRANSPORT_FAILURE,
                )
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(expectedPromptText).assertIsDisplayed()

            // Simulate network recovery (1 cover succeeds over network) -> Snackbar auto-dismisses immediately!
            healthMonitor.onLoadSucceeded("https://img.wenku8.com/image/0/24/24s.jpg", fromNetwork = true)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(expectedPromptText).assertDoesNotExist()
        } finally {
            diagScope.cancel()
        }
    }

    @Test
    fun inPlaceOneTapEnableOptimize_staysOnCurrentTab_reloadsOnlyActiveTabCovers_notDisposedTabs() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val directExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(app, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()

        val recordedFetches = CopyOnWriteArrayList<RecordedCoverFetch>()
        var autoOptimizeEnabled by mutableStateOf(false)
        var routeEpoch by mutableLongStateOf(0L)
        val healthMonitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { autoOptimizeEnabled },
            monoClockMs = { 50_000L },
        )
        installCountingCoverImageLoader(
            context = app,
            recordedFetches = recordedFetches,
            healthMonitor = healthMonitor,
            shouldFail = { _, epoch -> epoch == 0L },
        )

        val fakeGateway = object : WenkuCatalogGateway {
            override val isApiConfigured: Boolean = true
            override fun resolveCoverUrl(aid: Int): String = "https://img.wenku8.com/image/0/$aid/${aid}s.jpg"
            override suspend fun fetchNovelListPage(
                sortedBy: Wenku8API.NovelSortedBy,
                pageNumber: Int,
                appLanguage: Wenku8API.AppLanguage,
            ): WenkuApiResult<ParsedNovelListPage> {
                val items = listOf(201, 202, 203).map { aid ->
                    ParsedNovelListItem(
                        aid = aid,
                        title = "最新作品 $aid",
                        author = "作者 $aid",
                        bookStatus = "连载中",
                        lastUpdate = "2026-12-01",
                        tagsCsv = "奇幻",
                        introShort = "简介 $aid",
                    )
                }
                return WenkuApiResult.Success(ParsedNovelListPage(totalPages = 1, items = items))
            }
            override suspend fun searchNovelsByField(query: String, searchField: OnlineSearchField, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.Success(emptyList<Int>())
            override suspend fun fetchNovelShortInfo(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.NetworkError("unused")
            override suspend fun fetchNovelFullMeta(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.NetworkError("unused")
            override suspend fun fetchNovelFullIntro(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.NetworkError("unused")
            override suspend fun fetchNovelVolumeToc(aid: Int, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.NetworkError("unused")
            override suspend fun fetchChapterContent(aid: Int, cid: Int, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.NetworkError("unused")
            override suspend fun fetchCloudBookshelf(appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.Success(emptyList<ParsedCloudBookshelfEntry>())
        }

        val tocSyncRepo = NovelTocSyncRepository(db)
        val bookshelfRepo = BookshelfRepository(
            database = db,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepo,
            userSessionRepository = null,
            assetRootsProvider = { listOf(tempFolder.root) },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val discoveryRepo = DiscoveryRepository(database = db, apiClient = fakeGateway)

        runBlocking {
            db.novelDao().upsertNovel(
                NovelEntity(
                    aid = 101,
                    title = "书架藏书 101",
                    author = "作者",
                    inBookshelf = true,
                ),
            )
        }

        var optimizeCallbackCount = 0
        val expectedActionText = app.getString(R.string.image_health_action_enable_optimize)
        val expectedReloadingText = app.getString(R.string.image_health_optimized_reloading)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                        AdaptiveMainScaffold(
                            preferredHomeDestination = DefaultHomeDestination.BOOKSHELF,
                            isNetworkAvailableOnColdStart = true,
                            currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                            onThemeModeSelected = {},
                            onDefaultHomeSelected = {},
                            database = db,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepo,
                            bookshelfRepository = bookshelfRepo,
                            discoveryRepository = discoveryRepo,
                            imageLoadHealthMonitor = healthMonitor,
                            imageRouteRetryEpochOverride = routeEpoch,
                            autoOptimizeConnectionEnabled = autoOptimizeEnabled,
                            onAutoOptimizeConnectionChanged = { enabled ->
                                optimizeCallbackCount++
                                autoOptimizeEnabled = enabled
                                if (enabled) {
                                    routeEpoch += 1L
                                }
                            },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // 1. Bookshelf loaded cover #101 (failed at epoch 0) — single failure must NOT prompt yet
            assertTrue("Bookshelf cover #101 should attempt epoch 0 load", recordedFetches.any { it.aid == 101 && it.retryEpoch == 0L })
            assertNull("Single failed cover on Bookshelf must not trigger global prompt", healthMonitor.activePrompt.value)

            // 2. Switch to Latest tab -> 3 visible covers (#201, #202, #203) fail -> triggers global prompt Snackbar!
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}latest").performClick()
            composeTestRule.waitForIdle()
            assertTrue(recordedFetches.any { it.aid == 201 && it.retryEpoch == 0L })
            assertTrue(recordedFetches.any { it.aid == 202 && it.retryEpoch == 0L })
            assertTrue(recordedFetches.any { it.aid == 203 && it.retryEpoch == 0L })
            composeTestRule.onNodeWithText(expectedActionText).assertIsDisplayed()

            // 3. Clear fetch log and pause virtual clock right before clicking 1-tap `开启优化`
            //    so we can also assert the short confirmation Snackbar before it auto-fades!
            recordedFetches.clear()
            composeTestRule.mainClock.autoAdvance = false
            composeTestRule.onNodeWithText(expectedActionText).performClick()
            composeTestRule.mainClock.advanceTimeBy(300L)
            composeTestRule.waitForIdle()

            assertEquals(1, optimizeCallbackCount)
            assertTrue(autoOptimizeEnabled)
            // User stays right on the Latest tab — never navigated away!
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX}latest").assertIsDisplayed()
            composeTestRule.onNodeWithText(expectedReloadingText).assertIsDisplayed()

            // ONLY visible failed covers on Latest (#201, #202, #203) reloaded; disposed Bookshelf (#101) had ZERO reloads!
            val reloadedAids = recordedFetches.map { it.aid }.toSet()
            assertTrue("Visible Latest covers must reload at epoch 1 (got $reloadedAids)", reloadedAids.containsAll(setOf(201, 202, 203)))
            assertFalse("Disposed Bookshelf tab cover #101 must NOT reload while off-screen", 101 in reloadedAids)
            assertTrue(recordedFetches.all { it.retryEpoch == 1L })

            // 4. Switching back to Bookshelf tab naturally loads #101 cleanly at epoch 1!
            composeTestRule.mainClock.autoAdvance = true
            recordedFetches.clear()
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}bookshelf").performClick()
            composeTestRule.waitForIdle()
            assertTrue(
                "Switching back to Bookshelf after optimization must load cover #101 cleanly at epoch 1",
                recordedFetches.any { it.aid == 101 && it.retryEpoch == 1L },
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun alreadyEnabledAutoOptimizePrompt_opensNetworkDiagnosticsAndHidesSnackbar() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val healthMonitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { true },
            monoClockMs = { 80_000L },
        )
        val diagScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val diagFactory = buildTestDiagnosticsViewModelFactory(app, diagScope)

        val expectedPromptText = app.getString(R.string.image_health_illustration_failed_already_enabled_prompt)
        val expectedActionText = app.getString(R.string.action_network_diagnostics)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                        AdaptiveMainScaffold(
                            preferredHomeDestination = DefaultHomeDestination.LATEST,
                            isNetworkAvailableOnColdStart = true,
                            currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                            onThemeModeSelected = {},
                            onDefaultHomeSelected = {},
                            autoOptimizeConnectionEnabled = true,
                            imageLoadHealthMonitor = healthMonitor,
                            networkDiagnosticsViewModelFactory = diagFactory,
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            // 2 distinct illustrations fail (inFlight == 0) with Auto-Optimize ALREADY enabled -> offers `网络检测`!
            healthMonitor.onLoadFailed(
                "https://pic.wenku8.com/pictures/3/3770/141001/1.jpg",
                ImageLoadFailureKind.TIMEOUT_FAILURE,
            )
            healthMonitor.onLoadFailed(
                "https://pic.777743.xyz/3/3770/141001/2.jpg",
                ImageLoadFailureKind.TIMEOUT_FAILURE,
            )
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(expectedPromptText).assertIsDisplayed()
            composeTestRule.onNode(
                hasAnyAncestor(hasTestTag(MainScaffoldTestTags.IMAGE_HEALTH_OPTIMIZE_SNACKBAR)) and
                    hasText(expectedActionText),
            ).assertIsDisplayed().performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(NetworkDiagnosticsTestTags.SCREEN_ROOT).assertIsDisplayed()
            composeTestRule.onNodeWithText(expectedPromptText).assertDoesNotExist()
            assertNull(healthMonitor.activePrompt.value)
        } finally {
            diagScope.cancel()
        }
    }

    @Test
    fun rapidTabAndDetailSwitchingWhileInPlaceOptimizationRuns_completesAndReloadsOnlyCurrentScreen() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val directExecutor = Executor { it.run() }
        val db = Room.inMemoryDatabaseBuilder(app, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

        val endpoint = (
            DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org/")
                as DiagnosticsEndpointResolution.Available
            ).endpoint
        val fakeObserver = object : NetworkConnectivityObserver {
            override fun currentSnapshot(): NetworkSnapshot = NetworkSnapshot(isConnected = true)
            override fun observeDefaultNetworkSnapshots() = kotlinx.coroutines.flow.flowOf(NetworkSnapshot(isConnected = true))
        }
        val dsFile = File(tempFolder.newFolder("rapid_switch_ds"), "routing.preferences_pb")
        val localStore = RoutingLocalStore(
            PreferenceDataStoreFactory.create(scope = controllerScope, produceFile = { dsFile }),
        )
        val nowWall = 1_762_740_000_000L
        val manifestRepo = ManifestRepository(
            localStore = localStore,
            wallClockEpochMillis = { nowWall },
            monotonicClockMillis = { 10_000L },
        )
        runBlocking {
            manifestRepo.ingestManifestPayload(
                rawJson = """
                    {
                      "schema": "wenku8-ip-candidates-v1",
                      "revision": "rev-rapid-switch",
                      "hostname": "wenku8-relay.mewx.org",
                      "enabled": true,
                      "minAppVersionCode": 0,
                      "rolloutPermille": 1000,
                      "issuedAt": "2025-11-10T00:00:00Z",
                      "expiresAt": "2025-11-10T12:00:00Z",
                      "candidates": [
                        { "id": "cf-v4-win", "ip": "162.159.135.88" }
                      ]
                    }
                """.trimIndent(),
                expectedRelayHostname = "wenku8-relay.mewx.org",
            )
        }
        val discoveryGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val gatedTransport = object : DiagnosticsProbeTransport {
            override suspend fun executeProbe(
                endpoint: ValidatedRelayEndpoint,
                armConfig: ProbeArmConfig,
                sampleIndex: Int,
                explicitNonce: String?,
            ): ProbeSampleResult {
                discoveryGate.await()
                val candidateId = (armConfig.dnsPolicy as? org.mewx.wenku8.data.remote.diagnostics.ProbeDnsPolicy.PinnedCandidate)?.candidateId
                val isWarm = armConfig.armId.startsWith("discover_warm:")
                return ProbeSampleResult(
                    sampleIndex = sampleIndex,
                    armId = armConfig.armId,
                    candidateId = candidateId,
                    succeeded = true,
                    httpStatusCode = 200,
                    retryAfterSeconds = null,
                    errorCategory = null,
                    fullResponseElapsedMs = if (isWarm) 60L else 85L,
                    responseHeadersStartMs = 40L,
                    dnsDurationMs = if (isWarm) null else 5L,
                    tcpConnectDurationMs = if (isWarm) null else 15L,
                    tlsHandshakeDurationMs = if (isWarm) null else 20L,
                    connectionReused = isWarm,
                    connectAttemptCount = if (isWarm) 0 else 1,
                    observedProxyType = java.net.Proxy.Type.DIRECT,
                    localSocketFamily = org.mewx.wenku8.data.remote.diagnostics.IpAddressFamily.IPV4,
                    negotiatedProtocol = "h2",
                    responseBodyBytesRead = 180,
                    bodyComplete = true,
                    serverPayload = org.mewx.wenku8.data.remote.diagnostics.ParsedServerProbePayload(
                        schema = "wenku8-network-probe-v1",
                        nonce = "0123456789abcdef0123456789abcdef",
                        endpointRole = "placed-relay",
                        ingressColo = "HKG",
                        country = "AU",
                        asn = 13335L,
                        clientIpFamily = org.mewx.wenku8.data.remote.diagnostics.IpAddressFamily.IPV4,
                        httpProtocol = "HTTP/2",
                        transportRttMs = 20L,
                        transportRttSource = "tcp",
                        handlerElapsedMs = 1L,
                    ),
                    observedEvents = listOf("callStart", "connectionAcquired", "callEnd"),
                )
            }
        }
        val controller = RelayRouteController(
            applicationScope = controllerScope,
            endpointResolutionProvider = { DiagnosticsEndpointResolution.Available(endpoint) },
            probeTransport = gatedTransport,
            manifestRepository = manifestRepo,
            routingLocalStore = localStore,
            networkObserver = fakeObserver,
            autoProbeGapMillis = 0L,
            initialAutoOptimizeEnabled = false,
            allowAutoSelectOnEnable = true,
            monotonicClockMillis = { 10_000L },
            wallClockEpochMillis = { nowWall },
        )
        val recordedFetches = CopyOnWriteArrayList<RecordedCoverFetch>()
        var autoOptimizeEnabled by mutableStateOf(false)
        val healthMonitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { autoOptimizeEnabled },
            monoClockMs = { 90_000L },
        )
        installCountingCoverImageLoader(
            context = app,
            recordedFetches = recordedFetches,
            healthMonitor = healthMonitor,
            shouldFail = { _, epoch -> epoch == 0L },
        )

        val fakeGateway = object : WenkuCatalogGateway {
            override val isApiConfigured: Boolean = true
            override fun resolveCoverUrl(aid: Int): String = "https://img.wenku8.com/image/0/$aid/${aid}s.jpg"
            override suspend fun fetchNovelListPage(
                sortedBy: Wenku8API.NovelSortedBy,
                pageNumber: Int,
                appLanguage: Wenku8API.AppLanguage,
            ): WenkuApiResult<ParsedNovelListPage> {
                val items = listOf(301, 302, 303).map { aid ->
                    ParsedNovelListItem(
                        aid = aid,
                        title = "新书 $aid",
                        author = "作者",
                        bookStatus = "连载中",
                        lastUpdate = "2026-12-01",
                        tagsCsv = "奇幻",
                        introShort = "简介",
                    )
                }
                return WenkuApiResult.Success(ParsedNovelListPage(totalPages = 1, items = items))
            }
            override suspend fun searchNovelsByField(query: String, searchField: OnlineSearchField, appLanguage: Wenku8API.AppLanguage) =
                WenkuApiResult.Success(emptyList<Int>())
            override suspend fun fetchNovelShortInfo(aid: Int, appLanguage: Wenku8API.AppLanguage) = WenkuApiResult.NetworkError("unused")
            override suspend fun fetchNovelFullMeta(aid: Int, appLanguage: Wenku8API.AppLanguage) = WenkuApiResult.Success(
                ParsedNovelFullMeta(
                    aid = aid,
                    title = "新书 $aid",
                    author = "作者",
                    dayHitsCount = 1,
                    totalHitsCount = 10,
                    pushCount = 1,
                    favCount = 1,
                    pressId = "文库",
                    bookStatus = "连载中",
                    bookLength = 1000,
                    lastUpdate = "2026-12-01",
                    latestSectionCid = 1,
                    latestSectionName = "第一章",
                    tagsCsv = "奇幻",
                ),
            )
            override suspend fun fetchNovelFullIntro(aid: Int, appLanguage: Wenku8API.AppLanguage) = WenkuApiResult.Success("完整简介")
            override suspend fun fetchNovelVolumeToc(aid: Int, appLanguage: Wenku8API.AppLanguage) = WenkuApiResult.Success(emptyList<ParsedVolumeToc>())
            override suspend fun fetchChapterContent(aid: Int, cid: Int, appLanguage: Wenku8API.AppLanguage) = WenkuApiResult.NetworkError("unused")
            override suspend fun fetchCloudBookshelf(appLanguage: Wenku8API.AppLanguage) = WenkuApiResult.Success(emptyList<ParsedCloudBookshelfEntry>())
        }
        val tocSyncRepo = NovelTocSyncRepository(db)
        val bookshelfRepo = BookshelfRepository(
            database = db,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepo,
            userSessionRepository = null,
            assetRootsProvider = { listOf(tempFolder.root) },
            ioDispatcher = Dispatchers.Unconfined,
        )
        val discoveryRepo = DiscoveryRepository(database = db, apiClient = fakeGateway)
        val detailRepo = NovelDetailRepository(
            database = db,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepo,
            ioDispatcher = Dispatchers.Unconfined,
        )
        runBlocking {
            db.novelDao().upsertNovel(NovelEntity(aid = 109, title = "书架藏书 109", author = "作者", inBookshelf = true))
        }

        val actionEnableText = app.getString(R.string.image_health_action_enable_optimize)
        val optimizingProgressText = app.getString(R.string.image_health_optimizing_progress)
        val optimizedReloadingText = app.getString(R.string.image_health_optimized_reloading)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                        AdaptiveMainScaffold(
                            preferredHomeDestination = DefaultHomeDestination.LATEST,
                            isNetworkAvailableOnColdStart = true,
                            currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                            onThemeModeSelected = {},
                            onDefaultHomeSelected = {},
                            database = db,
                            catalogGateway = fakeGateway,
                            novelTocSyncRepository = tocSyncRepo,
                            bookshelfRepository = bookshelfRepo,
                            discoveryRepository = discoveryRepo,
                            novelDetailRepository = detailRepo,
                            relayRouteController = controller,
                            imageLoadHealthMonitor = healthMonitor,
                            autoOptimizeConnectionEnabled = autoOptimizeEnabled,
                            onAutoOptimizeConnectionChanged = { enabled -> autoOptimizeEnabled = enabled },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(actionEnableText).assertIsDisplayed()

            // Tap 1-tap `开启优化` -> enters ComparingConnections while discovery is paused at gate
            composeTestRule.onNodeWithText(actionEnableText).performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(optimizingProgressText).assertIsDisplayed()

            // Rapidly switch tabs & open NovelDetail WHILE optimization is actively comparing!
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}bookshelf").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText(optimizingProgressText).assertIsDisplayed()
            assertTrue(recordedFetches.any { it.aid == 109 && it.retryEpoch == 0L })

            // Switch to Rankings and back to Bookshelf -> Bookshelf (#109) is currently visible; Latest (#301..303) is disposed
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}rankings").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("${MainScaffoldTestTags.NAV_ITEM_PREFIX}bookshelf").performClick()
            composeTestRule.waitForIdle()

            // Clear fetches, pause clock, and release discovery gate!
            recordedFetches.clear()
            composeTestRule.mainClock.autoAdvance = false
            discoveryGate.complete(Unit)
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline && controller.activeEdgeRouteGeneration.value == 0L) {
                Thread.sleep(10L)
            }
            assertTrue(controller.activeEdgeRouteGeneration.value > 0L)
            composeTestRule.mainClock.advanceTimeBy(300L)
            composeTestRule.waitForIdle()

            // Confirmation Snackbar shows on current Bookshelf screen AND ONLY Bookshelf's #109 reloaded!
            composeTestRule.onNodeWithText(optimizedReloadingText).assertIsDisplayed()
            val reloadedAids = recordedFetches.map { it.aid }.toSet()
            assertTrue("Currently visible Bookshelf cover #109 must reload (got $reloadedAids)", 109 in reloadedAids)
            assertFalse("Disposed Latest cover #301 must NOT reload while on Bookshelf", 301 in reloadedAids)
            assertFalse("Disposed Latest cover #302 must NOT reload while on Bookshelf", 302 in reloadedAids)
            assertFalse("Disposed Latest cover #303 must NOT reload while on Bookshelf", 303 in reloadedAids)
        } finally {
            controllerScope.cancel()
            db.close()
        }
    }

    @Test
    fun inPlaceOptimizationNoNodeFound_showsFallbackSnackbarWithDiagnosticsAction() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val controllerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val endpoint = (
            DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org/")
                as DiagnosticsEndpointResolution.Available
            ).endpoint
        val fakeObserver = object : NetworkConnectivityObserver {
            override fun currentSnapshot(): NetworkSnapshot = NetworkSnapshot(isConnected = true)
            override fun observeDefaultNetworkSnapshots() = kotlinx.coroutines.flow.flowOf(NetworkSnapshot(isConnected = true))
        }
        val dsFile = File(tempFolder.newFolder("no_node_ds"), "routing.preferences_pb")
        val localStore = RoutingLocalStore(
            PreferenceDataStoreFactory.create(scope = controllerScope, produceFile = { dsFile }),
        )
        val nowWall = 1_762_740_000_000L
        val manifestRepo = ManifestRepository(
            localStore = localStore,
            wallClockEpochMillis = { nowWall },
            monotonicClockMillis = { 10_000L },
        )
        runBlocking {
            manifestRepo.ingestManifestPayload(
                rawJson = """
                    {
                      "schema": "wenku8-ip-candidates-v1",
                      "revision": "rev-all-fail",
                      "hostname": "wenku8-relay.mewx.org",
                      "enabled": true,
                      "minAppVersionCode": 0,
                      "rolloutPermille": 1000,
                      "issuedAt": "2025-11-10T00:00:00Z",
                      "expiresAt": "2025-11-10T12:00:00Z",
                      "candidates": [
                        { "id": "cf-v4-dead", "ip": "104.21.48.10" }
                      ]
                    }
                """.trimIndent(),
                expectedRelayHostname = "wenku8-relay.mewx.org",
            )
        }
        val failGate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val failingTransport = object : DiagnosticsProbeTransport {
            override suspend fun executeProbe(
                endpoint: ValidatedRelayEndpoint,
                armConfig: ProbeArmConfig,
                sampleIndex: Int,
                explicitNonce: String?,
            ): ProbeSampleResult {
                failGate.await()
                return ProbeSampleResult(
                    sampleIndex = sampleIndex,
                    armId = armConfig.armId,
                    candidateId = null,
                    succeeded = false,
                    httpStatusCode = null,
                    retryAfterSeconds = null,
                    errorCategory = ProbeErrorCategory.CONNECT_FAILED,
                    fullResponseElapsedMs = 50L,
                    responseHeadersStartMs = null,
                    dnsDurationMs = null,
                    tcpConnectDurationMs = null,
                    tlsHandshakeDurationMs = null,
                    connectionReused = false,
                    connectAttemptCount = 1,
                    observedProxyType = java.net.Proxy.Type.DIRECT,
                    localSocketFamily = null,
                    negotiatedProtocol = null,
                    responseBodyBytesRead = 0,
                    bodyComplete = false,
                    serverPayload = null,
                    observedEvents = emptyList(),
                )
            }
        }
        val controller = RelayRouteController(
            applicationScope = controllerScope,
            endpointResolutionProvider = { DiagnosticsEndpointResolution.Available(endpoint) },
            probeTransport = failingTransport,
            manifestRepository = manifestRepo,
            routingLocalStore = localStore,
            networkObserver = fakeObserver,
            autoProbeGapMillis = 0L,
            initialAutoOptimizeEnabled = false,
            allowAutoSelectOnEnable = true,
            monotonicClockMillis = { 10_000L },
            wallClockEpochMillis = { nowWall },
        )
        val runner = DiagnosticsRunner(probeTransport = failingTransport, networkObserver = fakeObserver)
        val diagFactory = NetworkDiagnosticsViewModel.Factory(
            endpointResolutionProvider = { DiagnosticsEndpointResolution.Available(endpoint) },
            diagnosticsRunner = runner,
            relayRouteController = controller,
            networkObserver = fakeObserver,
            readOnlyApiCapability = object : org.mewx.wenku8.data.remote.diagnostics.ReadOnlyApiDiagnosticCapability {
                override val isSupportedInCurrentBuild: Boolean = false
                override suspend fun runBoundedReadOnlyApiSample(): Result<Long> = Result.failure(IllegalStateException("stub"))
            },
        )
        var autoOptimizeEnabled by mutableStateOf(false)
        val healthMonitor = ImageLoadHealthMonitor(
            isOnlineProvider = { true },
            isAutoOptimizeEnabledProvider = { autoOptimizeEnabled },
            monoClockMs = { 95_000L },
        )

        val actionEnableText = app.getString(R.string.image_health_action_enable_optimize)
        val noNodeFoundText = app.getString(R.string.image_health_optimize_no_node_found)
        val diagnosticsActionText = app.getString(R.string.action_network_diagnostics)

        try {
            composeTestRule.setContent {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                        AdaptiveMainScaffold(
                            preferredHomeDestination = DefaultHomeDestination.LATEST,
                            isNetworkAvailableOnColdStart = true,
                            currentThemeMode = Wenku8ThemeMode.ARCHIVAL_DAY,
                            onThemeModeSelected = {},
                            onDefaultHomeSelected = {},
                            relayRouteController = controller,
                            imageLoadHealthMonitor = healthMonitor,
                            networkDiagnosticsViewModelFactory = diagFactory,
                            autoOptimizeConnectionEnabled = autoOptimizeEnabled,
                            onAutoOptimizeConnectionChanged = { enabled -> autoOptimizeEnabled = enabled },
                        )
                    }
                }
            }
            composeTestRule.waitForIdle()

            for (aid in 1..3) {
                healthMonitor.onLoadFailed("https://img.wenku8.com/image/0/$aid/${aid}s.jpg", ImageLoadFailureKind.FAST_TRANSPORT_FAILURE)
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(actionEnableText).performClick()
            composeTestRule.waitForIdle()

            // Pause clock before letting all candidates fail so we observe the fallback Snackbar
            composeTestRule.mainClock.autoAdvance = false
            failGate.complete(Unit)
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline &&
                controller.uiState.value is org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState.ComparingConnections
            ) {
                Thread.sleep(10L)
            }
            composeTestRule.mainClock.advanceTimeBy(300L)
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithText(noNodeFoundText).assertIsDisplayed()
            composeTestRule.onNode(
                hasAnyAncestor(hasTestTag(MainScaffoldTestTags.IMAGE_HEALTH_OPTIMIZE_SNACKBAR)) and
                    hasText(diagnosticsActionText),
            ).assertIsDisplayed().performClick()
            composeTestRule.mainClock.advanceTimeBy(300L)
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag(NetworkDiagnosticsTestTags.SCREEN_ROOT).assertIsDisplayed()
        } finally {
            controllerScope.cancel()
        }
    }

    private fun createValidJpegFile(fileName: String): File {
        val file = tempFolder.newFile(fileName)
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bitmap.recycle()
        return file
    }

    private fun buildTestDiagnosticsViewModelFactory(
        context: Context,
        scope: CoroutineScope,
    ): NetworkDiagnosticsViewModel.Factory {
        val endpoint = (
            DiagnosticsEndpointConfig.parseAndValidate("https://wenku8-relay.mewx.org/")
                as DiagnosticsEndpointResolution.Available
            ).endpoint
        val fakeObserver = object : NetworkConnectivityObserver {
            override fun currentSnapshot(): NetworkSnapshot = NetworkSnapshot(isConnected = true)
            override fun observeDefaultNetworkSnapshots() = kotlinx.coroutines.flow.flowOf(NetworkSnapshot(isConnected = true))
        }
        val fakeTransport = object : DiagnosticsProbeTransport {
            override suspend fun executeProbe(
                endpoint: ValidatedRelayEndpoint,
                armConfig: ProbeArmConfig,
                sampleIndex: Int,
                explicitNonce: String?,
            ): ProbeSampleResult = ProbeSampleResult(
                sampleIndex = sampleIndex,
                armId = armConfig.armId,
                candidateId = null,
                succeeded = false,
                httpStatusCode = null,
                retryAfterSeconds = null,
                errorCategory = ProbeErrorCategory.CONNECT_FAILED,
                fullResponseElapsedMs = 50L,
                responseHeadersStartMs = null,
                dnsDurationMs = null,
                tcpConnectDurationMs = null,
                tlsHandshakeDurationMs = null,
                connectionReused = false,
                connectAttemptCount = 1,
                observedProxyType = java.net.Proxy.Type.DIRECT,
                localSocketFamily = null,
                negotiatedProtocol = null,
                responseBodyBytesRead = 0,
                bodyComplete = false,
                serverPayload = null,
                observedEvents = emptyList(),
            )
        }
        val dsFile = File(tempFolder.newFolder("diag_ds_${System.nanoTime()}"), "routing.preferences_pb")
        val localStore = RoutingLocalStore(
            PreferenceDataStoreFactory.create(scope = scope, produceFile = { dsFile }),
        )
        val manifestRepo = ManifestRepository(localStore = localStore)
        val controller = RelayRouteController(
            applicationScope = scope,
            endpointResolutionProvider = { DiagnosticsEndpointResolution.Available(endpoint) },
            probeTransport = fakeTransport,
            manifestRepository = manifestRepo,
            routingLocalStore = localStore,
            networkObserver = fakeObserver,
        )
        val runner = DiagnosticsRunner(
            probeTransport = fakeTransport,
            networkObserver = fakeObserver,
        )
        return NetworkDiagnosticsViewModel.Factory(
            endpointResolutionProvider = { DiagnosticsEndpointResolution.Available(endpoint) },
            diagnosticsRunner = runner,
            relayRouteController = controller,
            networkObserver = fakeObserver,
            readOnlyApiCapability = object : org.mewx.wenku8.data.remote.diagnostics.ReadOnlyApiDiagnosticCapability {
                override val isSupportedInCurrentBuild: Boolean = false
                override suspend fun runBoundedReadOnlyApiSample(): Result<Long> = Result.failure(IllegalStateException("stub"))
            },
        )
    }
}
