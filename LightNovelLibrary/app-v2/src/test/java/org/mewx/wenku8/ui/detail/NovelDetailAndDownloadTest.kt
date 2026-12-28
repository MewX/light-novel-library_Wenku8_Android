package org.mewx.wenku8.ui.detail

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
import org.mewx.wenku8.data.download.NovelDownloadMode
import org.mewx.wenku8.data.download.NovelDownloadRepository
import org.mewx.wenku8.data.download.NovelDownloadRequest
import org.mewx.wenku8.data.download.NovelDownloadRunState
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.media.WenkuImageValidator
import org.mewx.wenku8.data.remote.api.OnlineSearchField
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.transport.VerifiedBinaryPayload
import org.mewx.wenku8.data.remote.parser.ParsedCloudBookshelfEntry
import org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta
import org.mewx.wenku8.data.remote.parser.ParsedNovelListItem
import org.mewx.wenku8.data.remote.parser.ParsedNovelListPage
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.data.repository.NovelDetailRefreshOutcome
import org.mewx.wenku8.data.repository.NovelDetailRepository
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ParsedChapterToc
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.ui.reader.ArtbookTestTags
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class NovelDetailAndDownloadTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var database: Wenku8Database
    private lateinit var tempAssetRoot: File
    private lateinit var testScope: CoroutineScope
    private lateinit var fakeGateway: FakeDetailAndDownloadGateway
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var detailRepository: NovelDetailRepository
    private lateinit var bookshelfRepository: BookshelfRepository
    private lateinit var downloadRepository: NovelDownloadRepository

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

        tempAssetRoot = Files.createTempDirectory("wenku8_v2_detail_test").toFile()
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        fakeGateway = FakeDetailAndDownloadGateway()
        tocSyncRepository = NovelTocSyncRepository(database)

        detailRepository = NovelDetailRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            ioDispatcher = Dispatchers.Unconfined,
        )
        bookshelfRepository = BookshelfRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            userSessionRepository = null,
            assetRootsProvider = { listOf(tempAssetRoot) },
            ioDispatcher = Dispatchers.Unconfined,
        )
        downloadRepository = NovelDownloadRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            assetRootsProvider = { listOf(tempAssetRoot) },
            applicationScope = testScope,
            appContext = null,
            ioDispatcher = Dispatchers.Unconfined,
        )
    }

    @After
    fun tearDown() {
        testScope.cancel()
        database.close()
        tempAssetRoot.deleteRecursively()
    }

    @Test
    fun fourModeDownloader_persistsAtomicTocChaptersIllustrationsAndPreservesReadingProgress() = runBlocking {
        fakeGateway.coverUrlForBinaryTest = "http://img.wenku8.com/image/0/5/5s.jpg"
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 5,
                title = "狼与香辛料",
                inBookshelf = true,
            ),
        )
        database.readingProgressDao().upsertProgress(
            ReadingProgressEntity(
                aid = 5,
                vid = 10,
                cid = 102,
                volumeTitle = "第一卷",
                chapterTitle = "第二话",
                progressPermille = 420,
                updatedAtMs = 1_700_000_000_000L,
            ),
        )

        // 1. SELECT_VOLUMES on Vol 10 only (2 chapters: 101 + 102 illus)
        val vol10Outcome = downloadRepository.executeDownload(
            NovelDownloadRequest(
                aid = 5,
                appLanguage = Wenku8API.AppLanguage.SC,
                mode = NovelDownloadMode.SELECT_VOLUMES,
                selectedVolumeIds = setOf(10),
                overwriteSelectedVolumes = false,
            ),
        )
        assertEquals(NovelDownloadRunState.SUCCEEDED, vol10Outcome.state)
        assertEquals(2, vol10Outcome.downloadedChapters)
        assertEquals(1, vol10Outcome.downloadedImages)

        // Cover and inline chapter illustration saved permanently under saves/imgs/
        assertTrue(File(tempAssetRoot, "saves/imgs/5.jpg").isFile)
        assertTrue(File(tempAssetRoot, "saves/imgs/pictures05102999.jpg").isFile)

        // 2. UNCACHED_ONLY skips Vol 10 (already cached) and downloads only Vol 20 (cid 201)
        fakeGateway.requestedChapterCids.clear()
        val uncachedOutcome = downloadRepository.executeDownload(
            NovelDownloadRequest(
                aid = 5,
                appLanguage = Wenku8API.AppLanguage.SC,
                mode = NovelDownloadMode.UNCACHED_ONLY,
            ),
        )
        assertEquals(NovelDownloadRunState.SUCCEEDED, uncachedOutcome.state)
        assertEquals(listOf(201), fakeGateway.requestedChapterCids)

        // 3. SMART_UPDATE when server adds cid 202 fetches only cid 202 and bumps toc_version
        fakeGateway.includeExtraChapter202 = true
        fakeGateway.requestedChapterCids.clear()
        val smartOutcome = downloadRepository.executeDownload(
            NovelDownloadRequest(
                aid = 5,
                appLanguage = Wenku8API.AppLanguage.SC,
                mode = NovelDownloadMode.SMART_UPDATE,
            ),
        )
        assertEquals(NovelDownloadRunState.SUCCEEDED, smartOutcome.state)
        assertEquals(listOf(202), fakeGateway.requestedChapterCids)

        // 4. OVERWRITE_ALL re-downloads all 4 chapters in place without dropping reading progress!
        fakeGateway.chapterTextPrefix = "修订版正文："
        fakeGateway.requestedChapterCids.clear()
        val overwriteOutcome = downloadRepository.executeDownload(
            NovelDownloadRequest(
                aid = 5,
                appLanguage = Wenku8API.AppLanguage.SC,
                mode = NovelDownloadMode.OVERWRITE_ALL,
            ),
        )
        assertEquals(4, overwriteOutcome.downloadedChapters)
        val refreshedText = database.chapterContentDao().loadChapterTextSafely(101).orEmpty()
        assertTrue(refreshedText.startsWith("修订版正文："))

        val preservedProgress = database.readingProgressDao().getProgressForNovel(5)
        assertNotNull(preservedProgress)
        assertEquals(102, preservedProgress?.cid)
        assertEquals(420, preservedProgress?.progressPermille)
    }

    @Test
    fun downloadRepository_skipsEmptyAndBomBlankChaptersWithoutCachingAndReportsPartialFailure() = runBlocking {
        fakeGateway.customChapterResults[101] = WenkuApiResult.EmptyResponse
        fakeGateway.customChapterResults[201] = WenkuApiResult.Success("\uFEFF \u3000\r\n")

        val outcome = downloadRepository.executeDownload(
            NovelDownloadRequest(
                aid = 5,
                appLanguage = Wenku8API.AppLanguage.SC,
                mode = NovelDownloadMode.UNCACHED_ONLY,
            ),
        )

        assertEquals(NovelDownloadRunState.PARTIAL_FAILURE, outcome.state)
        assertEquals(1, outcome.downloadedChapters)
        assertEquals(2, outcome.failedChapters)
        assertEquals(3, outcome.totalTargetChapters)
        assertNull(database.chapterContentDao().getChapterHeader(101))
        assertNotNull(database.chapterContentDao().getChapterHeader(102))
        assertNull(database.chapterContentDao().getChapterHeader(201))
    }

    @Test
    fun downloadRepository_rejectsCorruptImages_surfacesPartialFailure_andBackfillsMissingOrCorruptIllustrations() =
        runBlocking {
            val illustFile = File(tempAssetRoot, "saves/imgs/pictures05102999.jpg")

            // 1. Corrupt HTML payload for illustration must NOT be saved to disk and must surface PARTIAL_FAILURE!
            fakeGateway.customBinaryResponseProvider = { url ->
                if (url.contains("999.jpg")) "<html>Blocked</html>".toByteArray() else null
            }
            val corruptOutcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SELECT_VOLUMES,
                    selectedVolumeIds = setOf(10),
                    overwriteSelectedVolumes = false,
                ),
            )
            assertEquals(NovelDownloadRunState.PARTIAL_FAILURE, corruptOutcome.state)
            assertEquals(2, corruptOutcome.downloadedChapters)
            assertEquals(0, corruptOutcome.failedChapters)
            assertEquals(0, corruptOutcome.downloadedImages)
            assertEquals(1, corruptOutcome.failedImages)
            assertFalse("Corrupt HTML bytes must never be persisted to saves/imgs/", illustFile.exists())

            // 2. SMART_UPDATE repairs missing offline illustrations inside already-cached chapters without re-downloading text!
            val validJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0xFF.toByte(), 0xD9.toByte())
            fakeGateway.customBinaryResponseProvider = { validJpeg }
            fakeGateway.requestedChapterCids.clear()
            val backfillOutcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SMART_UPDATE,
                ),
            )
            assertEquals(NovelDownloadRunState.SUCCEEDED, backfillOutcome.state)
            assertEquals(0, backfillOutcome.failedImages)
            assertEquals(1, backfillOutcome.downloadedImages)
            assertFalse("Already-cached chapter 102 text need not be re-fetched", 102 in fakeGateway.requestedChapterCids)
            assertTrue(illustFile.isFile)
            assertTrue(WenkuImageValidator.hasValidImageStructure(illustFile))

            // 3. Corrupt file on disk gets detected & repaired on UNCACHED_ONLY
            illustFile.writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10))
            assertFalse(WenkuImageValidator.hasValidImageStructure(illustFile))
            val repairOutcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.UNCACHED_ONLY,
                ),
            )
            assertEquals(NovelDownloadRunState.SUCCEEDED, repairOutcome.state)
            assertEquals(1, repairOutcome.downloadedImages)
            assertTrue(WenkuImageValidator.hasValidImageStructure(illustFile))

            // 4. OVERWRITE_ALL deletes stale corrupt file when network image re-download fails
            illustFile.writeBytes("<html>Broken</html>".toByteArray())
            fakeGateway.customBinaryResponseProvider = { null }
            val overwriteFailOutcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.OVERWRITE_ALL,
                ),
            )
            assertEquals(NovelDownloadRunState.PARTIAL_FAILURE, overwriteFailOutcome.state)
            assertEquals(1, overwriteFailOutcome.failedImages)
            assertFalse("Stale corrupt file must be deleted when overwrite re-download fails", illustFile.exists())

            // 5. Origin-truncated JPEG (-3B / missing FF D9) repairs cleanly when Content-Length was verified (#288),
            //    while remaining strictly rejected when Content-Length was NOT verified.
            val texturedBitmap = Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(texturedBitmap)
            val paint = Paint()
            for (y in 0 until 128 step 8) {
                for (x in 0 until 96 step 8) {
                    paint.color = AndroidColor.rgb((x * 7 + y) and 0xFF, (x * 3 + y * 9) and 0xFF, (x + y * 11) and 0xFF)
                    canvas.drawRect(x.toFloat(), y.toFloat(), (x + 8).toFloat(), (y + 8).toFloat(), paint)
                }
            }
            val fullJpeg = java.io.ByteArrayOutputStream().use { out ->
                texturedBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                out.toByteArray()
            }
            texturedBitmap.recycle()
            val originTruncatedJpeg = fullJpeg.copyOfRange(0, fullJpeg.size - 3)
            assertFalse(WenkuImageValidator.hasValidImageStructure(originTruncatedJpeg))

            fakeGateway.customBinaryPayloadProvider = {
                VerifiedBinaryPayload(
                    bytes = originTruncatedJpeg,
                    hasVerifiedContentLength = false,
                    contentType = "image/jpeg",
                )
            }
            val unverifiedTruncOutcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SMART_UPDATE,
                ),
            )
            assertEquals(NovelDownloadRunState.PARTIAL_FAILURE, unverifiedTruncOutcome.state)
            assertEquals(1, unverifiedTruncOutcome.failedImages)
            assertFalse("Unverified truncated JPEG must not be saved offline", illustFile.exists())

            fakeGateway.customBinaryPayloadProvider = {
                VerifiedBinaryPayload(
                    bytes = originTruncatedJpeg,
                    hasVerifiedContentLength = true,
                    contentType = "image/jpeg",
                )
            }
            val verifiedRepairOutcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SMART_UPDATE,
                ),
            )
            assertEquals(NovelDownloadRunState.SUCCEEDED, verifiedRepairOutcome.state)
            assertEquals(0, verifiedRepairOutcome.failedImages)
            assertEquals(1, verifiedRepairOutcome.downloadedImages)
            assertTrue(illustFile.isFile)
            assertTrue("Repaired offline JPEG must pass strict structure validation", WenkuImageValidator.hasValidImageStructure(illustFile))
            assertTrue("Repaired offline JPEG must pass Skia decode check", WenkuImageValidator.isDecodableBitmapFile(illustFile))
        }

    @Test
    fun offlineDetailRefresh_preservesCachedMetadataSynopsisAndVolumes() = runBlocking {
        // Initial online sync populates full metadata, synopsis, and TOC
        val onlineOutcome = detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
        assertEquals(NovelDetailRefreshOutcome.Success, onlineOutcome)

        // Simulate airplane mode / network failure
        fakeGateway.simulateNetworkOffline = true
        val offlineOutcome = detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
        assertEquals(NovelDetailRefreshOutcome.OfflineOrCachedOnly, offlineOutcome)

        val snapshot = detailRepository.observeNovelDetail(5).first()
        assertEquals("狼与香辛料", snapshot.novel?.title)
        assertTrue(snapshot.novel?.fullIntro.orEmpty().contains("贤狼赫萝"))
        assertEquals(2, snapshot.volumes.size)
    }

    @Test
    fun novelDetailScreen_rendersZeroClsAdOnlineAndCollapsesOfflineAndSupportsInteractiveFlows(): Unit = runBlocking {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 5,
                title = "狼与香辛料",
                author = "支仓冻砂",
                inBookshelf = false,
            ),
        )
        database.readingProgressDao().upsertProgress(
            ReadingProgressEntity(
                aid = 5,
                vid = 10,
                cid = 101,
                volumeTitle = "第一卷 旅途的开端",
                chapterTitle = "第一话 贤狼与商人",
                progressPermille = 420,
                updatedAtMs = 1_700_000_000_000L,
            ),
        )

        var clickedAuthor = ""
        var clickedTag = ""
        var openedReviewsAid = 0
        var lastReaderLaunch: ReaderLaunchRequest? = null

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onOpenReader = { req -> lastReaderLaunch = req },
                    onOpenReviews = { aid, _ -> openedReviewsAid = aid },
                    onAuthorClicked = { author -> clickedAuthor = author },
                    onTagClicked = { tag -> clickedTag = tag },
                    isNetworkAvailableForAdOverride = true,
                    isGmsAvailableForAdOverride = true,
                    canRequestAdsForAdOverride = true,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Server `do=meta` returns BookStatus="已完成", which must normalize to "已完结"
        // consistently with the novel list and render with its leading status icon badge!
        composeTestRule.onNodeWithTag(NovelDetailTestTags.BOOK_STATUS_BADGE).assertIsDisplayed()
        composeTestRule.onNodeWithText("已完结").assertIsDisplayed()
        composeTestRule.onNodeWithText("已完成").assertDoesNotExist()
        assertEquals(
            "已完結",
            org.mewx.wenku8.domain.model.normalizeBookStatusText(
                rawStatus = "已完成",
                preferTraditionalChinese = true,
            ),
        )

        // Long-pressing top-right action bar buttons shows their descriptive tooltips
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SHARE_BUTTON)
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("分享作品").assertIsDisplayed()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.REFRESH_BUTTON)
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("刷新详情与目录").assertIsDisplayed()

        // Title dialog & copy
        composeTestRule.onNodeWithTag(NovelDetailTestTags.NOVEL_TITLE_TEXT).performClick()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.TITLE_DIALOG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.TITLE_DIALOG_COPY_BUTTON).performClick()

        // Author & #Tag click triggers
        composeTestRule.onNodeWithTag(NovelDetailTestTags.AUTHOR_TRIGGER).performClick()
        assertEquals("支仓冻砂", clickedAuthor)

        composeTestRule.onNodeWithTag(NovelDetailTestTags.TAG_CHIP_PREFIX + "奇幻").performClick()
        assertEquals("奇幻", clickedTag)

        // Bookshelf toggle + Reviews button
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SHELF_TOGGLE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertTrue(database.novelDao().getNovelByAid(5)?.inBookshelf == true)

        composeTestRule.onNodeWithTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON).performClick()
        assertEquals(5, openedReviewsAid)

        val listNode = composeTestRule.onNodeWithTag(NovelDetailTestTags.SCREEN_ROOT + "_list")

        // Zero-CLS pre-reserved 50dp server-support slot when online + GMS available
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_SLOT)
            .assertHeightIsAtLeast(50.dp)

        // Volume headers must NOT show an underneath "插图章节" chip and must keep uniform height
        // regardless of whether a volume contains an illustration chapter!
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + "10"))
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.VOLUME_ILLUS_CHIP_PREFIX + "10")
                .fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithText("插图章节").assertDoesNotExist()
        val vol10HeaderHeight = composeTestRule
            .onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + "10")
            .fetchSemanticsNode()
            .boundsInRoot
            .height
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + "20"))
        val vol20HeaderHeight = composeTestRule
            .onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + "20")
            .fetchSemanticsNode()
            .boundsInRoot
            .height
        assertTrue(
            "Volume headers with and without illustrations must have uniform height (got $vol10HeaderHeight vs $vol20HeaderHeight)",
            kotlin.math.abs(vol10HeaderHeight - vol20HeaderHeight) <= 1f,
        )

        // Clicking the illustration chapter row inside expanded Volume 10 launches cid 102
        if (composeTestRule.onAllNodesWithTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + "102")
                .fetchSemanticsNodes().isEmpty()
        ) {
            listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + "10"))
            composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + "10").performClick()
            composeTestRule.waitForIdle()
        }
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + "102"))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + "102")
            .performClick()
        assertEquals(102, lastReaderLaunch?.cid)

        // Downloader 4-mode bottom sheet opens cleanly
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.DOWNLOAD_OPEN_BUTTON))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.DOWNLOAD_OPEN_BUTTON).performClick()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.DOWNLOADER_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithText("分卷选择下载").assertIsDisplayed()
    }

    @Test
    fun autoRefreshTtl_skipsRedundantFetchWithinFiveMinutes_clearsUnreadBadge_andKeepsBookcaseSyncIntact() = runBlocking {
        var nowMs = 1_000_000L
        val ttlDetailRepository = NovelDetailRepository(
            database = database,
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            ioDispatcher = Dispatchers.Unconfined,
            wallClockMs = { nowMs },
        )

        // 1. Initial automatic screen entry (`forceRefresh = false`) fetches meta + intro + toc.
        val initialOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.SC,
            forceRefresh = false,
        )
        assertEquals(NovelDetailRefreshOutcome.Success, initialOutcome)
        assertEquals(1, fakeGateway.metaRequestCount)
        assertEquals(1, fakeGateway.introRequestCount)
        assertEquals(1, fakeGateway.tocRequestCount)

        // 2. Re-entering within 5 minutes (`+4m59s`) with `forceRefresh = false` hits fresh cache
        //    with ZERO network round-trips, while still clearing `hasUnreadUpdate` (`新章节` badge)!
        database.novelDao().setHasUnreadUpdate(aid = 5, hasUnreadUpdate = true)
        nowMs += 299_000L
        val cachedOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.SC,
            forceRefresh = false,
        )
        assertEquals(NovelDetailRefreshOutcome.SkippedFreshCache, cachedOutcome)
        assertEquals(1, fakeGateway.metaRequestCount)
        assertEquals(1, fakeGateway.introRequestCount)
        assertEquals(1, fakeGateway.tocRequestCount)
        assertFalse(database.novelDao().getNovelByAid(5)!!.hasUnreadUpdate)

        // 3. Explicit manual refresh (`forceRefresh = true`) always bypasses the 5-minute TTL.
        nowMs += 500L
        val manualOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.SC,
            forceRefresh = true,
        )
        assertEquals(NovelDetailRefreshOutcome.Success, manualOutcome)
        assertEquals(2, fakeGateway.metaRequestCount)

        // 4. Language switch (`SC -> TC`) bypasses the TTL on automatic entry, then caches `TC`.
        nowMs += 1_000L
        val langSwitchOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.TC,
            forceRefresh = false,
        )
        assertEquals(NovelDetailRefreshOutcome.Success, langSwitchOutcome)
        assertEquals(3, fakeGateway.metaRequestCount)

        nowMs += 10_000L
        assertEquals(
            NovelDetailRefreshOutcome.SkippedFreshCache,
            ttlDetailRepository.refreshNovelDetail(
                aid = 5,
                appLanguage = Wenku8API.AppLanguage.TC,
                forceRefresh = false,
            ),
        )
        assertEquals(3, fakeGateway.metaRequestCount)

        // 5. Discovery card advertising a newer `lastUpdate` bypasses TTL immediately.
        nowMs += 5_000L
        fakeGateway.serverLastUpdate = "2026-03-01"
        val newerSeedOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.TC,
            fallbackSeedItem = org.mewx.wenku8.domain.model.DiscoveryNovelCardItem(
                aid = 5,
                title = "狼与香辛料",
                author = "支仓冻砂",
                bookStatus = "已完结",
                lastUpdate = "2026-03-01",
                tags = listOf("奇幻"),
                introShort = "商人罗伦斯与贤狼赫萝的旅途。",
                coverUrl = "",
            ),
            forceRefresh = false,
        )
        assertEquals(NovelDetailRefreshOutcome.Success, newerSeedOutcome)
        assertEquals(4, fakeGateway.metaRequestCount)

        // 6. After 5 minutes (`+5m01s`), automatic entry refreshes from server again.
        nowMs += NovelDetailRepository.DEFAULT_AUTO_REFRESH_TTL_MS + 1_000L
        val expiredTtlOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.TC,
            forceRefresh = false,
        )
        assertEquals(NovelDetailRefreshOutcome.Success, expiredTtlOutcome)
        assertEquals(5, fakeGateway.metaRequestCount)

        // 7. Bookcase Sync & Smart Update MUST work 100% normally even 10s after a detail refresh!
        nowMs += 10_000L
        bookshelfRepository.addNovelToBookshelf(
            database.novelDao().getNovelByAid(5)!!.copy(inBookshelf = true, cloudSynced = true),
            syncToCloudIfSignedIn = false,
        )
        database.novelDao().upsertNovel(
            database.novelDao().getNovelByAid(5)!!.copy(inBookshelf = true, cloudSynced = true),
        )
        fakeGateway.includeExtraChapter202 = true
        fakeGateway.serverLastUpdate = "2026-03-02"
        fakeGateway.cloudBookshelfForTest = listOf(
            ParsedCloudBookshelfEntry(
                aid = 5,
                lastUpdateDate = "2026-03-02",
                title = "狼与香辛料",
                latestChapterCid = 202,
                latestChapterName = "第二话 新航路",
            ),
        )

        val syncOutcome = bookshelfRepository.syncWithCloudBookcase(Wenku8API.AppLanguage.TC)
        assertTrue(syncOutcome is org.mewx.wenku8.data.repository.CloudBookshelfSyncOutcome.Success)
        val syncSuccess = syncOutcome as org.mewx.wenku8.data.repository.CloudBookshelfSyncOutcome.Success
        assertEquals(1, syncSuccess.refreshedStaleCount)
        assertTrue(database.novelDao().getNovelByAid(5)!!.hasUnreadUpdate)
        assertTrue(database.tocDao().getChaptersForNovel(5).any { it.cid == 202 })

        // Seed a cached chapter inside Volume 20 (`cid = 201`) so per-volume `smartUpdateShelfNovels`
        // downloads the newly published chapter (`cid = 202`) in that cached volume without pulling
        // untouched volumes.
        database.chapterContentDao().upsertChapterContent(
            org.mewx.wenku8.data.local.db.entity.ChapterContentEntity(
                cid = 201,
                aid = 5,
                contentLang = "TC",
                contentText = "第二卷第一话正文",
                byteLength = 24,
                imageUrlsJson = "[]",
                imageCount = 0,
                sha256Checksum = "sha201",
                downloadedAtMs = nowMs,
            ),
        )
        fakeGateway.requestedChapterCids.clear()
        val smartSummary = bookshelfRepository.smartUpdateShelfNovels(
            aids = listOf(5),
            appLanguage = Wenku8API.AppLanguage.TC,
        )
        assertEquals(1, smartSummary.updatedNovelCount)
        assertEquals(listOf(202), fakeGateway.requestedChapterCids)

        // Opening NovelDetailScreen right after Bookcase Sync clears `hasUnreadUpdate` and shows cid 202
        val postSyncDetailOutcome = ttlDetailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.TC,
            forceRefresh = false,
        )
        assertTrue(
            postSyncDetailOutcome == NovelDetailRefreshOutcome.SkippedFreshCache ||
                postSyncDetailOutcome == NovelDetailRefreshOutcome.Success,
        )
        assertFalse(database.novelDao().getNovelByAid(5)!!.hasUnreadUpdate)
        val finalSnapshot = ttlDetailRepository.observeNovelDetail(5).first()
        assertEquals(4, finalSnapshot.totalChapters)
    }

    @Test
    fun serverSupportBannerAd_collapsesCompletelyWhenOffline() {
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ServerSupportBannerAd(
                    isNetworkAvailableOverride = false,
                    isGmsAvailableOverride = true,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
                .fetchSemanticsNodes().size,
        )
    }

    @Test
    fun shareButton_sharesShareWenku8AppBookUrlAcrossLocales() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).clearNextStartedActivities()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                    onOpenReader = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.SHARE_BUTTON).performClick()
        composeTestRule.waitForIdle()

        val chooserIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(chooserIntent)
        assertEquals(Intent.ACTION_CHOOSER, chooserIntent.action)
        @Suppress("DEPRECATION")
        val sendIntent = chooserIntent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(sendIntent)
        assertEquals(Intent.ACTION_SEND, sendIntent!!.action)
        assertEquals(
            "《狼与香辛料》（作者：支仓冻砂） https://share.wenku8.app/book/5",
            sendIntent.getStringExtra(Intent.EXTRA_TEXT),
        )

        for (locale in listOf(Locale.SIMPLIFIED_CHINESE, Locale.TAIWAN, Locale("zh", "HK"))) {
            val localizedConfig = Configuration(app.resources.configuration).apply {
                setLocale(locale)
            }
            val localizedContext = app.createConfigurationContext(localizedConfig)
            val formatted = localizedContext.getString(
                R.string.detail_share_text_format,
                "狼与香辛料",
                "支仓冻砂",
                5,
            )
            assertEquals(
                "《狼与香辛料》（作者：支仓冻砂） https://share.wenku8.app/book/5",
                formatted,
            )
        }
    }

    @Test
    fun buildWenku8WebBookUrl_formatsCanonicalWenku8ComUrlAndRejectsNonPositiveAid() {
        assertEquals("https://www.wenku8.com/book/5.htm", buildWenku8WebBookUrl(5))
        assertEquals("https://www.wenku8.com/book/3770.htm", buildWenku8WebBookUrl(3770))
        assertNull(buildWenku8WebBookUrl(0))
        assertNull(buildWenku8WebBookUrl(-7))
    }

    @Test
    fun openWebButton_opensWenku8ComBookPageShowsTooltipAndLogsAnalyticsAcrossLocales() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).clearNextStartedActivities()

        val loggedEvents = mutableListOf<Pair<String, Map<String, Any>>>()
        org.mewx.wenku8.util.AnalyticsTracker.setTestBackend(
            object : org.mewx.wenku8.util.AnalyticsTracker.Backend {
                override fun logEvent(eventName: String, params: Map<String, Any>) {
                    loggedEvents.add(eventName to params)
                }

                override fun setUserProperty(name: String, value: String?) = Unit
            },
        )

        try {
            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    NovelDetailScreen(
                        aid = 5,
                        novelDetailRepository = detailRepository,
                        bookshelfRepository = bookshelfRepository,
                        novelDownloadRepository = downloadRepository,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenReader = {},
                        enableLiveAdViewInflation = false,
                    )
                }
            }
            composeTestRule.waitForIdle()

            // Long-pressing shows the descriptive tooltip explaining web page + TXT download
            composeTestRule.onNodeWithTag(NovelDetailTestTags.OPEN_WEB_BUTTON)
                .assertIsDisplayed()
                .performTouchInput { longClick() }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithText("打开作品官网（可下载 TXT）").assertIsDisplayed()

            // Clicking opens https://www.wenku8.com/book/5.htm via system browser Intent.ACTION_VIEW
            composeTestRule.onNodeWithTag(NovelDetailTestTags.OPEN_WEB_BUTTON).performClick()
            composeTestRule.waitForIdle()

            val viewIntent = Shadows.shadowOf(app).nextStartedActivity
            assertNotNull("Expected ACTION_VIEW browser intent", viewIntent)
            assertEquals(Intent.ACTION_VIEW, viewIntent.action)
            assertEquals("https://www.wenku8.com/book/5.htm", viewIntent.data?.toString())
            assertTrue(
                "External browser intent should include FLAG_ACTIVITY_NEW_TASK",
                (viewIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0,
            )

            val webOpenEvent = loggedEvents.firstOrNull {
                it.first == org.mewx.wenku8.util.AnalyticsTracker.Events.NOVEL_WEB_OPEN
            }
            assertNotNull("Expected novel_web_open analytics event", webOpenEvent)
            assertEquals("5", webOpenEvent!!.second[org.mewx.wenku8.util.AnalyticsTracker.Params.ITEM_ID])
            assertEquals(
                "detail_top_bar",
                webOpenEvent.second[org.mewx.wenku8.util.AnalyticsTracker.Params.SOURCE],
            )

            val expectedLabels = listOf(
                Locale.SIMPLIFIED_CHINESE to "打开作品官网（可下载 TXT）",
                Locale.TAIWAN to "開啟作品官網（可下載 TXT）",
                Locale("zh", "HK") to "開啟作品官網（可下載 TXT）",
            )
            for ((locale, expectedLabel) in expectedLabels) {
                val localizedConfig = Configuration(app.resources.configuration).apply {
                    setLocale(locale)
                }
                val localizedContext = app.createConfigurationContext(localizedConfig)
                assertEquals(expectedLabel, localizedContext.getString(R.string.detail_action_open_web))
            }
        } finally {
            org.mewx.wenku8.util.AnalyticsTracker.resetForTests()
        }
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h800dp")
    fun openWebButton_usesCustomExternalUrlCallbackAndRendersCleanlyInNarrowEinkTopBar() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        Shadows.shadowOf(app).clearNextStartedActivities()

        val openedUrls = mutableListOf<String>()
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.E_INK) {
                NovelDetailScreen(
                    aid = 12345,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onOpenExternalUrl = { url -> openedUrls.add(url) },
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.SHARE_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.REFRESH_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.OPEN_WEB_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf("https://www.wenku8.com/book/12345.htm"), openedUrls)
        assertNull(
            "Custom external URL handler must intercept before starting a system Activity",
            Shadows.shadowOf(app).nextStartedActivity,
        )
    }

    @Test
    fun serverSupportBannerAd_debugBuildUsesTestAdMobAppAndBannerIdsExclusively() {
        val debugUnits = ServerSupportAdConstants.candidateBannerAdUnitIds(isDebugBuild = true)
        assertEquals(
            listOf(ServerSupportAdConstants.DEV_TEST_BANNER_AD_UNIT_ID),
            debugUnits,
        )
        assertFalse(
            "Debug builds must never request the production AdMob banner unit ID",
            debugUnits.contains(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID),
        )

        val releaseUnits = ServerSupportAdConstants.candidateBannerAdUnitIds(isDebugBuild = false)
        assertEquals(
            listOf(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID),
            releaseUnits,
        )
        assertFalse(
            "Release builds must never fall back to the Google demo AdMob banner unit ID",
            releaseUnits.contains(ServerSupportAdConstants.DEV_TEST_BANNER_AD_UNIT_ID),
        )

        // Default parameter tracks BuildConfig.DEBUG (true in debug unit tests).
        assertEquals(
            listOf(ServerSupportAdConstants.DEV_TEST_BANNER_AD_UNIT_ID),
            ServerSupportAdConstants.candidateBannerAdUnitIds(),
        )

        // Merged debug AndroidManifest must resolve ADMOB_APP_ID to Google's official demo App ID.
        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        @Suppress("DEPRECATION")
        val appInfo = appContext.packageManager.getApplicationInfo(
            appContext.packageName,
            android.content.pm.PackageManager.GET_META_DATA,
        )
        val resolvedAdMobAppId = appInfo.metaData?.getString("com.google.android.gms.ads.APPLICATION_ID")
        assertEquals(ServerSupportAdConstants.DEV_TEST_ADMOB_APP_ID, resolvedAdMobAppId)
        assertTrue(resolvedAdMobAppId != ServerSupportAdConstants.PRODUCTION_ADMOB_APP_ID)
    }

    @Test
    fun serverSupportBannerAd_usesNeutralCompliantLabelAcrossLocales() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val expectedByLocale = listOf(
            Locale.SIMPLIFIED_CHINESE to "广告",
            Locale.TAIWAN to "廣告",
            Locale("zh", "HK") to "廣告",
        )
        for ((locale, expectedLabel) in expectedByLocale) {
            val localizedConfig = Configuration(app.resources.configuration).apply {
                setLocale(locale)
            }
            val localizedContext = app.createConfigurationContext(localizedConfig)
            val label = localizedContext.getString(R.string.detail_ad_support_label)
            assertEquals(expectedLabel, label)
            assertFalse(
                "Ad attribution label must not contain click-encouraging 'support' wording",
                label.contains("支持") || label.contains("支援"),
            )
        }
    }

    @Test
    fun serverSupportBannerAd_reservesVisibleSlotWhileLoadingCollapsesOnFailureAndPreservesAcrossScroll() {
        assertEquals(
            listOf(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID),
            ServerSupportAdConstants.candidateBannerAdUnitIds(isDebugBuild = false),
        )
        assertEquals(
            listOf(ServerSupportAdConstants.DEV_TEST_BANNER_AD_UNIT_ID),
            ServerSupportAdConstants.candidateBannerAdUnitIds(isDebugBuild = true),
        )

        val holder = NovelDetailBannerAdHolder(initialPhase = BannerAdLoadPhase.Loading)
        assertTrue(holder.shouldRenderVisibleCard)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                androidx.compose.foundation.lazy.LazyColumn(
                    modifier = androidx.compose.ui.Modifier
                        .testTag("ad_scroll_test_list"),
                ) {
                    item(key = "top") {
                        androidx.compose.material3.Text("顶部简介")
                    }
                    if (holder.shouldRenderVisibleCard) {
                        item(key = "detail_server_support_ad") {
                            ServerSupportBannerAd(holder = holder)
                        }
                    }
                    items(40) { idx ->
                        androidx.compose.material3.Text(
                            text = "章节行 $idx",
                            modifier = androidx.compose.ui.Modifier
                                .testTag("scroll_row_$idx"),
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // 1. While Loading: visible opaque reserved slot is mounted on-screen (zero CLS, no 0-alpha staging)
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertIsDisplayed()

        // 2. When Collapsed (offline/no-GMS): disappears completely
        composeTestRule.runOnIdle { holder.markCollapsedForTest() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertDoesNotExist()

        // 3. When Failed: remains invisible both initially and after scrolling down & back up
        composeTestRule.runOnIdle { holder.markFailedForTest() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertDoesNotExist()

        val scrollList = composeTestRule.onNodeWithTag("ad_scroll_test_list")
        scrollList.performScrollToNode(hasTestTag("scroll_row_35"))
        composeTestRule.waitForIdle()
        scrollList.performScrollToNode(hasTestTag("scroll_row_0"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertDoesNotExist()

        // 4. When Loaded: card renders and remains Loaded across scrolling down & back up
        composeTestRule.runOnIdle { holder.markLoadedForTest() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertIsDisplayed()

        scrollList.performScrollToNode(hasTestTag("scroll_row_35"))
        composeTestRule.waitForIdle()
        scrollList.performScrollToNode(hasTestTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertIsDisplayed()
    }

    @Test
    fun inlineAdaptiveBanner_resolvesPlacementSizesAndUnitsStrictlyByBuildType() {
        for (placement in InlineBannerPlacement.entries) {
            assertEquals(
                listOf(ServerSupportAdConstants.DEV_TEST_BANNER_AD_UNIT_ID),
                ServerSupportAdConstants.candidateBannerAdUnitIds(
                    placement = placement,
                    isDebugBuild = true,
                ),
            )
            val prodUnits = ServerSupportAdConstants.candidateBannerAdUnitIds(
                placement = placement,
                isDebugBuild = false,
            )
            assertEquals(1, prodUnits.size)
            assertFalse(prodUnits.contains(ServerSupportAdConstants.DEV_TEST_BANNER_AD_UNIT_ID))
        }

        assertEquals(
            listOf(ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID),
            ServerSupportAdConstants.candidateBannerAdUnitIds(
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                isDebugBuild = false,
            ),
        )
        assertEquals(
            listOf(ServerSupportAdConstants.PRODUCTION_POST_READING_LARGE_BANNER_AD_UNIT_ID),
            ServerSupportAdConstants.candidateBannerAdUnitIds(
                placement = InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE,
                isDebugBuild = false,
            ),
        )
        assertEquals(
            listOf(ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID),
            ServerSupportAdConstants.candidateBannerAdUnitIds(
                placement = InlineBannerPlacement.DISCOVERY_FEED_INLINE,
                isDebugBuild = false,
            ),
        )
        assertEquals(
            3,
            setOf(
                ServerSupportAdConstants.PRODUCTION_BANNER_AD_UNIT_ID,
                ServerSupportAdConstants.PRODUCTION_POST_READING_LARGE_BANNER_AD_UNIT_ID,
                ServerSupportAdConstants.PRODUCTION_DISCOVERY_FEED_BANNER_AD_UNIT_ID,
            ).size,
        )

        val standardSize = resolveInlineAdaptiveBannerAdSize(
            availableWidthDp = 380,
            placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
        )
        val largeSize = resolveInlineAdaptiveBannerAdSize(
            availableWidthDp = 380,
            placement = InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE,
        )
        assertEquals(380, standardSize.width)
        assertEquals(380, largeSize.width)
        assertTrue(
            "Standard inline adaptive banner should be width-clamped >= 160dp",
            resolveInlineAdaptiveBannerAdSize(100, InlineBannerPlacement.NOVEL_DETAIL_STANDARD).width == 160,
        )
    }

    @Test
    fun postReadingAdElevationTracker_enforcesMinDurationCooldownAndFreshness() {
        assertEquals(10L * 60_000L, ServerSupportAdConstants.POST_READING_LARGE_AD_MIN_DURATION_MS)
        assertEquals(30L * 60_000L, ServerSupportAdConstants.POST_READING_LARGE_AD_COOLDOWN_MS)
        val tracker = PostReadingAdElevationTracker()

        // Short reading session (< 10 min) does not elevate
        tracker.onReaderSessionStarted(aid = 5, nowMonoMs = 1_000L)
        assertEquals(null, tracker.onReaderSessionEnded(nowMonoMs = 1_000L + 9L * 60_000L))

        // Qualifying session (>= 10 min) elevates with nonce = 1
        tracker.onReaderSessionStarted(aid = 5, nowMonoMs = 100_000L)
        val firstToken = tracker.onReaderSessionEnded(nowMonoMs = 100_000L + 10L * 60_000L)
        assertNotNull(firstToken)
        assertEquals(1, firstToken!!.nonce)
        assertEquals(5, firstToken.targetAid)
        assertTrue(firstToken.isFreshAt(firstToken.issuedAtMonoMs + 5L * 60_000L))
        assertFalse(firstToken.isFreshAt(firstToken.issuedAtMonoMs + 11L * 60_000L))

        // Second long session inside 30-min cooldown is suppressed
        val cooldownStart = firstToken.issuedAtMonoMs + 5L * 60_000L
        tracker.onReaderSessionStarted(aid = 5, nowMonoMs = cooldownStart)
        assertEquals(null, tracker.onReaderSessionEnded(nowMonoMs = cooldownStart + 20L * 60_000L))

        // Session ending after 30-min cooldown elevates cleanly with nonce = 2
        val postCooldownStart = firstToken.issuedAtMonoMs + 25L * 60_000L
        tracker.onReaderSessionStarted(aid = 7, nowMonoMs = postCooldownStart)
        val secondToken = tracker.onReaderSessionEnded(nowMonoMs = postCooldownStart + 10L * 60_000L)
        assertNotNull(secondToken)
        assertEquals(2, secondToken!!.nonce)
        assertEquals(7, secondToken.targetAid)
    }

    @Test
    fun serverSupportBannerAd_reservesLargerSlotHeightForPostReadingLargePlacement() {
        assertTrue(
            InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE.reservedMinHeight >
                InlineBannerPlacement.NOVEL_DETAIL_STANDARD.reservedMinHeight,
        )
        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ServerSupportBannerAd(
                    placement = InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE,
                    isNetworkAvailableOverride = true,
                    isGmsAvailableOverride = true,
                    canRequestAdsOverride = true,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_SLOT)
            .assertHeightIsAtLeast(InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE.reservedMinHeight)
    }

    @Test
    fun serverSupportBannerAd_staysCollapsedAndSkipsInitWithoutConsentThenLoadsWhenConsentGranted() {
        ServerSupportAdInitializer.resetForTests()
        var initCalls = 0
        ServerSupportAdInitializer.testInitAction = { _, onComplete ->
            initCalls += 1
            onComplete()
        }
        try {
            val canRequestAdsState = androidx.compose.runtime.mutableStateOf(false)
            lateinit var observedHolder: NovelDetailBannerAdHolder

            composeTestRule.setContent {
                Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalAdConsentCanRequestAds provides canRequestAdsState.value,
                    ) {
                        observedHolder = rememberNovelDetailBannerAdHolder(
                            aid = 5,
                            isNetworkAvailableOverride = true,
                            isGmsAvailableOverride = true,
                            enableLiveAdViewInflation = false,
                        )
                        PrefetchBannerAdEffect(
                            holder = observedHolder,
                            availableWidthDp = 360,
                        )
                        ServerSupportBannerAd(holder = observedHolder)
                    }
                }
            }
            composeTestRule.waitForIdle()

            // Before consent: collapsed with zero card rendered and zero MobileAds initialization
            assertEquals(BannerAdLoadPhase.Collapsed, observedHolder.phase)
            assertEquals(0, initCalls)
            assertFalse(ServerSupportAdInitializer.hasStartedInitialization)
            composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
                .assertDoesNotExist()

            // Guard check: direct startHolderBannerLoad with canRequestAds = false is a strict no-op
            val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
            val directLoadingHolder = NovelDetailBannerAdHolder(initialPhase = BannerAdLoadPhase.Loading)
            runBlocking {
                startHolderBannerLoad(
                    holder = directLoadingHolder,
                    context = appContext,
                    hostContext = appContext,
                    availableWidthDp = 360,
                    canRequestAds = false,
                )
            }
            assertEquals(0, initCalls)
            assertFalse(directLoadingHolder.loadInProgress)
            assertFalse(ServerSupportAdInitializer.hasStartedInitialization)

            // After consent becomes true: holder transitions naturally and card renders cleanly
            composeTestRule.runOnIdle { canRequestAdsState.value = true }
            composeTestRule.waitForIdle()
            assertEquals(BannerAdLoadPhase.StaticPreview, observedHolder.phase)
            composeTestRule.onNodeWithTag(NovelDetailTestTags.SERVER_SUPPORT_AD_CARD)
                .assertIsDisplayed()
        } finally {
            ServerSupportAdInitializer.resetForTests()
        }
    }

    @Test
    fun coverImageTap_opensSingleImageArtbookLightbox_andDismissesCleanly() {
        val coverFile = File(tempAssetRoot, "cover_5.jpg")
        val bmp = Bitmap.createBitmap(200, 280, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(64, 128, 200))
        }
        FileOutputStream(coverFile).use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        bmp.recycle()

        val testCoverUrl = "https://img.wenku8.com/image/0/5/5s.jpg"
        fakeGateway.coverUrlForBinaryTest = testCoverUrl
        runBlocking {
            detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    coverLightboxImageFileResolver = { url ->
                        if (url == testCoverUrl) coverFile else null
                    },
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        // Lightbox is closed initially
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertDoesNotExist()

        // Tap the cover image -> opens single-image ArtbookLightboxOverlay
        composeTestRule.onNodeWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.PAGE_INDICATOR).assertTextEquals("封面")
        composeTestRule.onNodeWithTag(ArtbookTestTags.ROTATE_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.SAVE_BUTTON).assertIsDisplayed()
        composeTestRule.onNodeWithTag(ArtbookTestTags.SHARE_BUTTON).assertIsDisplayed()

        // Multi-page / reader-only controls must stay hidden for single cover preview
        composeTestRule.onNodeWithTag(ArtbookTestTags.SPREAD_TOGGLE_CHIP).assertDoesNotExist()
        composeTestRule.onNodeWithTag(ArtbookTestTags.CAROUSEL).assertDoesNotExist()
        composeTestRule.onNodeWithTag(ArtbookTestTags.READER_MODE_CHIP).assertDoesNotExist()
        composeTestRule.onNodeWithTag(ArtbookTestTags.PREV_CHAPTER_CHIP).assertDoesNotExist()
        composeTestRule.onNodeWithTag(ArtbookTestTags.NEXT_CHAPTER_CHIP).assertDoesNotExist()

        // Close button dismisses back to NovelDetailScreen
        composeTestRule.onNodeWithTag(ArtbookTestTags.CLOSE_BUTTON).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertDoesNotExist()
    }

    @Test
    fun coverImageTap_delegatesToHostCoverLightboxCallback_whenProvided() {
        val testCoverUrl = "https://img.wenku8.com/image/0/5/5s.jpg"
        fakeGateway.coverUrlForBinaryTest = testCoverUrl
        runBlocking {
            detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
        }

        var capturedTitle = ""
        var capturedUrl = ""

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onOpenCoverLightbox = { title, url ->
                        capturedTitle = title
                        capturedUrl = url
                    },
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("狼与香辛料", capturedTitle)
        assertEquals(testCoverUrl, capturedUrl)
        // Host owns the full-screen overlay so inline overlay stays closed
        composeTestRule.onNodeWithTag(ArtbookTestTags.OVERLAY).assertDoesNotExist()
    }

    @Test
    fun volumeAndChapterCacheClear_onlyCachedShowConfirm_volumeMenuAndLongPressClearGranularly() {
        runBlocking {
            detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
            // Download Volume 1 (cids 101 & 102 with illustration) only; leave Volume 2 (cid 201) uncached.
            downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SELECT_VOLUMES,
                    selectedVolumeIds = setOf(10),
                    overwriteSelectedVolumes = true,
                ),
            )
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 5,
                    vid = 10,
                    cid = 101,
                    volumeTitle = "第一卷 旅途的开端",
                    chapterTitle = "第一话 贤狼与商人",
                    paragraphIndex = 5,
                    charOffset = 0,
                    legacyScrollPx = 0,
                    progressPermille = 250,
                    updatedAtMs = 9_000L,
                ),
            )
        }

        val illusLegacyName = org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
            .generateLegacyImageFileName("http://pic.wenku8.cn/pictures/0/5/102/999.jpg")
        val offlineIllusFile = File(tempAssetRoot, "saves/imgs/$illusLegacyName")
        assertTrue("Downloaded illustration file should exist before clearing", offlineIllusFile.exists())

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        val listNode = composeTestRule.onNodeWithTag(NovelDetailTestTags.SCREEN_ROOT + "_list")

        // 1. Cached Volume 10 shows ⋮ menu button; uncached Volume 20 does NOT show ⋮ menu button.
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 10))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_MENU_BUTTON_PREFIX + 10)
            .assertIsDisplayed()
        assertEquals(
            "Uncached volume must not display overflow menu button",
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.VOLUME_MENU_BUTTON_PREFIX + 20)
                .fetchSemanticsNodes().size,
        )

        // 2. Long-pressing cached Chapter 101 opens confirm dialog and clears ONLY Chapter 101.
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 101))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 101)
            .performTouchInput { longClick(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_DIALOG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_BUTTON).performClick()
        composeTestRule.waitForIdle()

        runBlocking {
            val remainingCids = database.chapterContentDao().getCachedChapterIdsForNovel(5)
            assertEquals("Only chapter 101 should be cleared; chapter 102 must remain", listOf(102), remainingCids)
            assertNotNull("Reading progress must remain intact", database.readingProgressDao().getProgressForNovel(5))
        }
        assertTrue("Chapter 102 illustration must survive clearing chapter 101", offlineIllusFile.exists())

        // 3. Long-pressing cached Volume 10 header opens confirm dialog (cancel first), then
        //    tapping Volume 10's ⋮ menu -> "清除本卷缓存" clears remaining Chapter 102 + offline illustration!
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 10))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 10)
            .performTouchInput { longClick(center) }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_DIALOG).assertIsDisplayed()
        composeTestRule.onNodeWithText("取消").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_MENU_BUTTON_PREFIX + 10).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_MENU_CLEAR_CACHE)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_DIALOG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_BUTTON).performClick()
        composeTestRule.waitForIdle()

        runBlocking {
            val remainingCids = database.chapterContentDao().getCachedChapterIdsForNovel(5)
            assertTrue("All cached chapters in Volume 10 should now be cleared", remainingCids.isEmpty())
            assertNotNull("Reading progress must remain intact", database.readingProgressDao().getProgressForNovel(5))
        }
        assertFalse("Volume 10 illustration file must be deleted when clearing Volume 10", offlineIllusFile.exists())
        assertEquals(
            "Overflow menu button disappears once volume has zero cached chapters",
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.VOLUME_MENU_BUTTON_PREFIX + 10)
                .fetchSemanticsNodes().size,
        )

        // 4. Long-pressing uncached Volume 20 and uncached Chapter 201 must NOT open confirmation dialog.
        // Collapse Volume 10 first so Volume 20 and its expanded chapters sit cleanly in the viewport.
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 10).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 20)
            .performTouchInput { longClick(center) }
        composeTestRule.waitForIdle()
        assertEquals(
            "Long-pressing uncached volume must do nothing",
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_DIALOG)
                .fetchSemanticsNodes().size,
        )
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 20).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 201)
            .assertIsDisplayed()
            .performTouchInput { longClick(center) }
        composeTestRule.waitForIdle()
        assertEquals(
            "Long-pressing uncached chapter must do nothing",
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_DIALOG)
                .fetchSemanticsNodes().size,
        )
    }

    @Test
    fun novelDetailScreen_preservesOuterGlobalThemePaletteInsteadOfCoverTinting() {
        val greenPrimary = Color(0xFF2E6B3E)
        val greenPrimaryContainer = Color(0xFFB7F1C2)
        val greenScheme = lightColorScheme(
            primary = greenPrimary,
            onPrimary = Color.White,
            primaryContainer = greenPrimaryContainer,
            onPrimaryContainer = Color(0xFF00210C),
        )

        runBlocking {
            detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
        }

        composeTestRule.setContent {
            MaterialTheme(colorScheme = greenScheme) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        val textLayouts = mutableListOf<TextLayoutResult>()
        val authorNode = composeTestRule
            .onNodeWithTag(NovelDetailTestTags.AUTHOR_TRIGGER)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val getTextLayoutAction = authorNode.config[SemanticsActions.GetTextLayoutResult].action
        assertNotNull(getTextLayoutAction)
        assertTrue(getTextLayoutAction!!.invoke(textLayouts))
        assertEquals(
            "NovelDetailScreen author accent must keep the active global primary color instead of cover tinting",
            greenPrimary,
            textLayouts.single().layoutInput.style.color,
        )
    }

    @Test
    fun computeVolumeLazyItemIndex_accountsForOptionalBannersAndInvalidIndices() {
        assertEquals(-1, computeVolumeLazyItemIndex(false, false, false, -1))
        assertEquals(5, computeVolumeLazyItemIndex(false, false, false, 0))
        assertEquals(7, computeVolumeLazyItemIndex(false, false, false, 2))
        assertEquals(6, computeVolumeLazyItemIndex(true, false, false, 0))
        assertEquals(7, computeVolumeLazyItemIndex(true, true, false, 0))
        assertEquals(8, computeVolumeLazyItemIndex(true, true, true, 0))
        assertEquals(11, computeVolumeLazyItemIndex(true, true, true, 3))
    }

    @Test
    fun readingProgressHighlights_renderDistinctAnchorsInPureAmoled_andLocateChipReExpandsCollapsedVolume() {
        runBlocking {
            detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
            downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SELECT_VOLUMES,
                    selectedVolumeIds = setOf(10, 20),
                    overwriteSelectedVolumes = true,
                ),
            )
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 5,
                    vid = 20,
                    cid = 201,
                    volumeTitle = "第二卷 狼与琥珀色的忧郁",
                    chapterTitle = "第一话 旅途再启",
                    paragraphIndex = 4,
                    charOffset = 0,
                    legacyScrollPx = 0,
                    progressPermille = 420,
                    updatedAtMs = 10_000L,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.PURE_AMOLED) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        val listNode = composeTestRule.onNodeWithTag(NovelDetailTestTags.SCREEN_ROOT + "_list")

        // 1. Directory header exposes the quick-locate chip when reading progress exists.
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.TOC_LOCATE_LAST_READ_CHIP))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.TOC_LOCATE_LAST_READ_CHIP).assertIsDisplayed()

        // 2. Volume 20 (contains progress) is auto-expanded with its focal badge, active chapter capsule,
        //    reading badge, static progress bar, and subordinate cached badge; Volume 10 does not have a reading badge.
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_CARD_PREFIX + 20))
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.VOLUME_LAST_READ_BADGE_PREFIX + 20,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag(
                NovelDetailTestTags.VOLUME_LAST_READ_BADGE_PREFIX + 10,
                useUnmergedTree = true,
            ).fetchSemanticsNodes().size,
        )
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 201))
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_READING_BADGE_PREFIX + 201,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_READING_PROGRESS_BAR_PREFIX + 201,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_CACHED_BADGE_PREFIX + 201,
            useUnmergedTree = true,
        ).assertIsDisplayed()

        // 3. Manually collapse Volume 20, then tap the locate chip -> Volume 20 re-expands cleanly.
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 20))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + 20).performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            "Collapsed volume must hide its chapters before locate tap",
            0,
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 201)
                .fetchSemanticsNodes().size,
        )

        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.TOC_LOCATE_LAST_READ_CHIP))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.TOC_LOCATE_LAST_READ_CHIP).performClick()
        composeTestRule.waitForIdle()

        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 201))
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_READING_BADGE_PREFIX + 201,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_READING_PROGRESS_BAR_PREFIX + 201,
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun readingProgressHighlights_renderCleanlyInEinkMode() {
        runBlocking {
            detailRepository.refreshNovelDetail(5, Wenku8API.AppLanguage.SC)
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 5,
                    vid = 10,
                    cid = 101,
                    volumeTitle = "第一卷 旅途的开端",
                    chapterTitle = "第一话 贤狼与商人",
                    paragraphIndex = 2,
                    charOffset = 0,
                    legacyScrollPx = 0,
                    progressPermille = 650,
                    updatedAtMs = 12_000L,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.E_INK) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()

        val listNode = composeTestRule.onNodeWithTag(NovelDetailTestTags.SCREEN_ROOT + "_list")
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + 101))
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.VOLUME_LAST_READ_BADGE_PREFIX + 10,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_READING_BADGE_PREFIX + 101,
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.CHAPTER_READING_PROGRESS_BAR_PREFIX + 101,
            useUnmergedTree = true,
        ).assertIsDisplayed()
    }

    @Test
    fun downloadRepository_evictsCorruptCoilDiskCacheEntryAndRecoversCleanImageFromNetwork() = runBlocking {
        val coilCacheDir = File(tempAssetRoot, "coil_disk_cache").apply { mkdirs() }
        val diskCache = coil3.disk.DiskCache.Builder()
            .directory(okio.Path.Companion.run { coilCacheDir.toOkioPath() })
            .maxSizeBytes(4L * 1024L * 1024L)
            .build()
        try {
            val illustUrl = "http://pic.wenku8.cn/pictures/0/5/102/999.jpg"
            val canonicalKey = org.mewx.wenku8.data.media.WenkuImageRequests.canonicalIllustrationCacheKey(illustUrl)!!
            // Poison Coil DiskCache with an HTML page under the canonical illustration key
            val editor = diskCache.openEditor(canonicalKey)!!
            editor.data.toFile().writeText("<html>Poisoned Captive Portal</html>")
            editor.commit()
            assertNotNull("Poisoned entry should exist before download", diskCache.openSnapshot(canonicalKey)?.also { it.close() })

            val repoWithDiskCache = NovelDownloadRepository(
                database = database,
                catalogGateway = fakeGateway,
                novelTocSyncRepository = tocSyncRepository,
                assetRootsProvider = { listOf(tempAssetRoot) },
                applicationScope = testScope,
                appContext = null,
                ioDispatcher = Dispatchers.Unconfined,
                coilDiskCacheProvider = { diskCache },
            )
            val validJpeg = byteArrayOf(
                0xFF.toByte(),
                0xD8.toByte(),
                0xFF.toByte(),
                0xE0.toByte(),
                0xFF.toByte(),
                0xD9.toByte(),
            )
            fakeGateway.customBinaryResponseProvider = { validJpeg }

            val outcome = repoWithDiskCache.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SELECT_VOLUMES,
                    selectedVolumeIds = setOf(10),
                    overwriteSelectedVolumes = false,
                ),
            )
            assertEquals(NovelDownloadRunState.SUCCEEDED, outcome.state)
            assertEquals(1, outcome.downloadedImages)
            assertNull(
                "Corrupt Coil DiskCache entry must be evicted during self-healing copy check",
                diskCache.openSnapshot(canonicalKey)?.also { it.close() },
            )
            val savedFile = File(tempAssetRoot, "saves/imgs/pictures05102999.jpg")
            assertTrue(savedFile.isFile)
            assertTrue(WenkuImageValidator.hasValidImageStructure(savedFile))
        } finally {
            diskCache.shutdown()
        }
    }

    @Test
    fun novelDetailScreen_failedDownloadShowsDismissibleSnackbarWithDiagnosticsAction() {
        var diagnosticsClicked = false
        fakeGateway.simulateNetworkOffline = true
        val app = ApplicationProvider.getApplicationContext<Application>()
        val expectedMessage = app.getString(R.string.download_failed_snackbar)
        val expectedAction = app.getString(R.string.action_network_diagnostics)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                NovelDetailScreen(
                    aid = 5,
                    novelDetailRepository = detailRepository,
                    bookshelfRepository = bookshelfRepository,
                    novelDownloadRepository = downloadRepository,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onOpenNetworkDiagnostics = { diagnosticsClicked = true },
                    enableLiveAdViewInflation = false,
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false

        // Trigger a download that fails at TOC refresh -> NovelDownloadRunState.FAILED
        runBlocking {
            val outcome = downloadRepository.executeDownload(
                NovelDownloadRequest(
                    aid = 5,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    mode = NovelDownloadMode.SMART_UPDATE,
                ),
            )
            assertEquals(NovelDownloadRunState.FAILED, outcome.state)
        }
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(expectedMessage).assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedAction).assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        assertTrue("Clicking 网络检测 on failed download Snackbar must invoke callback", diagnosticsClicked)
        assertNull(
            "Terminal FAILED state must be cleared once Snackbar finishes",
            downloadRepository.activeDownloadsFlow.value[5],
        )
    }

    @Test
    fun downloaderSheet_underLargeFontScale_opensFullyExpandedAndRespondsToRealTouchAfterDrag() = runBlocking {
        detailRepository.refreshNovelDetail(
            aid = 5,
            appLanguage = Wenku8API.AppLanguage.SC,
            forceRefresh = true,
        )
        // Pre-cache chapter 101 so UNCACHED_ONLY vs SMART_UPDATE behaves distinctly and verifiably.
        fakeGateway.requestedChapterCids.clear()

        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = 1.6f),
            ) {
                Wenku8ExpressiveTheme {
                    NovelDetailScreen(
                        aid = 5,
                        novelDetailRepository = detailRepository,
                        bookshelfRepository = bookshelfRepository,
                        novelDownloadRepository = downloadRepository,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        enableLiveAdViewInflation = false,
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val listNode = composeTestRule.onNodeWithTag(NovelDetailTestTags.SCREEN_ROOT + "_list")
        listNode.performScrollToNode(hasTestTag(NovelDetailTestTags.DOWNLOAD_OPEN_BUTTON))
        composeTestRule.onNodeWithTag(NovelDetailTestTags.DOWNLOAD_OPEN_BUTTON)
            .performTouchInput { click() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.DOWNLOADER_SHEET).assertIsDisplayed()
        composeTestRule.onNodeWithTag(NovelDetailTestTags.DOWNLOAD_START_BUTTON).assertIsDisplayed()

        // Slight drag gesture on the sheet content must not dead-lock subsequent pointer taps (#266).
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.DOWNLOAD_MODE_PREFIX + NovelDownloadMode.SMART_UPDATE.name,
        ).performTouchInput {
            swipe(
                start = Offset(centerX, centerY),
                end = Offset(centerX, centerY - 120f),
                durationMillis = 200L,
            )
        }
        composeTestRule.waitForIdle()

        // Select UNCACHED_ONLY and tap Start Download using real touch input.
        composeTestRule.onNodeWithTag(
            NovelDetailTestTags.DOWNLOAD_MODE_PREFIX + NovelDownloadMode.UNCACHED_ONLY.name,
        ).performTouchInput { click() }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(NovelDetailTestTags.DOWNLOAD_START_BUTTON)
            .performTouchInput { click() }
        composeTestRule.waitForIdle()

        // Sheet dismisses and UNCACHED_ONLY actually downloaded chapters 101, 102, 201!
        assertTrue(
            "Downloader sheet must dismiss after tapping Start Download",
            composeTestRule.onAllNodesWithTag(NovelDetailTestTags.DOWNLOADER_SHEET)
                .fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            "Tapping Start Download via real touch must start caching chapters",
            fakeGateway.requestedChapterCids.containsAll(listOf(101, 102, 201)),
        )
    }
}

private class FakeDetailAndDownloadGateway : WenkuCatalogGateway {
    override val isApiConfigured: Boolean = true

    var coverUrlForBinaryTest: String = ""
    var simulateNetworkOffline: Boolean = false
    var includeExtraChapter202: Boolean = false
    var chapterTextPrefix: String = ""
    var serverLastUpdate: String = "2026-02-18"
    var cloudBookshelfForTest: List<ParsedCloudBookshelfEntry> = emptyList()
    var metaRequestCount: Int = 0
    var introRequestCount: Int = 0
    var tocRequestCount: Int = 0
    val requestedChapterCids = mutableListOf<Int>()
    val requestedBinaryUrls = mutableListOf<String>()
    val customChapterResults = mutableMapOf<Int, WenkuApiResult<String>>()
    var customBinaryResponseProvider: ((String) -> ByteArray?)? = null
    var customBinaryPayloadProvider: ((String) -> VerifiedBinaryPayload?)? = null

    override fun resolveCoverUrl(aid: Int): String = coverUrlForBinaryTest

    override suspend fun downloadBinaryBytes(url: String): ByteArray? {
        requestedBinaryUrls.add(url)
        if (simulateNetworkOffline) return null
        customBinaryPayloadProvider?.let { provider ->
            return provider(url)?.bytes
        }
        customBinaryResponseProvider?.let { provider ->
            return provider(url)
        }
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
    }

    override suspend fun downloadBinaryPayload(url: String): VerifiedBinaryPayload? {
        customBinaryPayloadProvider?.let { provider ->
            requestedBinaryUrls.add(url)
            if (simulateNetworkOffline) return null
            return provider(url)
        }
        return super.downloadBinaryPayload(url)
    }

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
    ): WenkuApiResult<ParsedNovelListItem> {
        if (simulateNetworkOffline) return WenkuApiResult.NetworkError("offline")
        return WenkuApiResult.Success(
            ParsedNovelListItem(
                aid = aid,
                title = "狼与香辛料",
                author = "支仓冻砂",
                bookStatus = "已完成",
                lastUpdate = serverLastUpdate,
                tagsCsv = "奇幻 旅行 经商",
                introShort = "商人罗伦斯与贤狼赫萝的旅途。",
                totalHits = 2_316_000,
                pushCount = 153_000,
                favCount = 14_416,
            ),
        )
    }

    override suspend fun fetchNovelFullMeta(
        aid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<ParsedNovelFullMeta> {
        if (simulateNetworkOffline) return WenkuApiResult.NetworkError("offline")
        metaRequestCount++
        return WenkuApiResult.Success(
            ParsedNovelFullMeta(
                aid = aid,
                title = "狼与香辛料",
                author = "支仓冻砂",
                dayHitsCount = 26,
                totalHitsCount = 2_316_000,
                pushCount = 153_000,
                favCount = 14_416,
                pressId = "电击文库",
                bookStatus = "已完成",
                bookLength = 2_004_000,
                lastUpdate = serverLastUpdate,
                latestSectionCid = if (includeExtraChapter202) 202 else 201,
                latestSectionName = if (includeExtraChapter202) "第二话 新航路" else "第二卷 第一话",
                tagsCsv = "奇幻 旅行 经商",
            ),
        )
    }

    override suspend fun fetchNovelFullIntro(
        aid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<String> {
        if (simulateNetworkOffline) return WenkuApiResult.NetworkError("offline")
        introRequestCount++
        return WenkuApiResult.Success(
            "从教会都市出发的商人罗伦斯，在装满麦子的马车上发现了熟睡的贤狼赫萝……",
        )
    }

    override suspend fun fetchNovelVolumeToc(
        aid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<List<ParsedVolumeToc>> {
        if (simulateNetworkOffline) return WenkuApiResult.NetworkError("offline")
        tocRequestCount++
        val vol2Chapters = buildList {
            add(ParsedChapterToc(cid = 201, chapterTitle = "第一话 旅途再启"))
            if (includeExtraChapter202) {
                add(ParsedChapterToc(cid = 202, chapterTitle = "第二话 新航路"))
            }
        }
        return WenkuApiResult.Success(
            listOf(
                ParsedVolumeToc(
                    vid = 10,
                    volumeTitle = "第一卷 旅途的开端",
                    chapters = listOf(
                        ParsedChapterToc(cid = 101, chapterTitle = "第一话 贤狼与商人"),
                        ParsedChapterToc(cid = 102, chapterTitle = "插图"),
                    ),
                ),
                ParsedVolumeToc(
                    vid = 20,
                    volumeTitle = "第二卷 狼与琥珀色的忧郁",
                    chapters = vol2Chapters,
                ),
            ),
        )
    }

    override suspend fun fetchChapterContent(
        aid: Int,
        cid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<String> {
        if (simulateNetworkOffline) return WenkuApiResult.NetworkError("offline")
        requestedChapterCids.add(cid)
        customChapterResults[cid]?.let { return it }
        val body = if (cid == 102) {
            "${chapterTextPrefix}第一卷插图\n<!--image-->http://pic.wenku8.cn/pictures/0/5/102/999.jpg<!--image-->"
        } else {
            "${chapterTextPrefix}章节 $cid 正文内容。"
        }
        return WenkuApiResult.Success(body)
    }

    override suspend fun fetchCloudBookshelf(
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.Success(cloudBookshelfForTest)
}
