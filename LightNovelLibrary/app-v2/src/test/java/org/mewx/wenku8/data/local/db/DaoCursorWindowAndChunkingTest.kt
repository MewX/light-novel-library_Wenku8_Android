package org.mewx.wenku8.data.local.db

import android.app.Application
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.ChapterEntity
import org.mewx.wenku8.data.local.db.entity.CloudBookcaseLedgerEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.VolumeEntity
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.data.repository.StorageAndCacheRepository
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DaoCursorWindowAndChunkingTest {

    private data class RecordedQuery(
        val sql: String,
        val bindArgCount: Int,
    )

    private lateinit var database: Wenku8Database
    private lateinit var tempRoot: File
    private lateinit var cacheRoot: File
    private lateinit var assetRoot: File
    private lateinit var repository: StorageAndCacheRepository
    private val recordedQueries = CopyOnWriteArrayList<RecordedQuery>()

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val directExecutor = Executor { runnable -> runnable.run() }
        database = Room.inMemoryDatabaseBuilder(app, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryCallback(
                RoomDatabase.QueryCallback { sqlQuery, bindArgs ->
                    recordedQueries.add(RecordedQuery(sqlQuery, bindArgs.size))
                },
                directExecutor,
            )
            .build()
        tempRoot = Files.createTempDirectory("wenku8-dao-cursor-window-test-").toFile()
        cacheRoot = File(tempRoot, "cache").apply { mkdirs() }
        assetRoot = File(tempRoot, "files").apply { mkdirs() }
        repository = StorageAndCacheRepository(
            database = database,
            cacheRootProvider = { cacheRoot },
            assetRootsProvider = { listOf(assetRoot) },
            appContext = null,
            ioDispatcher = UnconfinedTestDispatcher(),
        )
    }

    @After
    fun tearDown() {
        database.close()
        tempRoot.deleteRecursively()
    }

    @Test
    fun largeCachedChapterLibraryExceedingTwoMegabyteCursorWindowDoesNotOverflow() =
        runTest(UnconfinedTestDispatcher()) {
            val novelCount = 52
            val chaptersPerNovel = 100
            val totalChapters = novelCount * chaptersPerNovel

            val novels = (1..novelCount).map { aid ->
                NovelEntity(
                    aid = aid,
                    title = "长篇轻小说标题测试作品 第${aid}部",
                    author = "测试作者$aid",
                    inBookshelf = true,
                )
            }
            val volumes = ArrayList<VolumeEntity>(novelCount * 2)
            val tocChapters = ArrayList<ChapterEntity>(totalChapters)
            val cachedContents = ArrayList<ChapterContentEntity>(totalChapters)

            var expectedImageRowCount = 0
            var totalImageJsonBytes = 0L
            var sampleLiveUrl = ""

            for (aid in 1..novelCount) {
                for (volOffset in 0 until 2) {
                    val vid = aid * 10 + volOffset
                    volumes.add(
                        VolumeEntity(
                            vid = vid,
                            aid = aid,
                            volumeOrder = volOffset,
                            volumeTitle = "第${volOffset + 1}卷 完整卷标题用于验证游标窗口分页",
                        ),
                    )
                }
                for (chOffset in 0 until chaptersPerNovel) {
                    val cid = aid * 1_000 + chOffset
                    val vid = aid * 10 + (chOffset / 50)
                    tocChapters.add(
                        ChapterEntity(
                            cid = cid,
                            vid = vid,
                            aid = aid,
                            chapterOrder = chOffset,
                            chapterTitle = "第${chOffset + 1}话 较长的章节标题用以覆盖大容量目录扫描",
                        ),
                    )
                    // Give half the chapters a ~1.1 KB image_urls_json payload (~2.9 MB total across 5,200 rows)
                    // so an unbounded full-table query would exceed Android's 2 MB SQLite CursorWindow.
                    val hasImages = chOffset % 2 == 0
                    val urlsJson = if (hasImages) {
                        expectedImageRowCount++
                        val urls = (0 until 14).joinToString(separator = ",") { imgIdx ->
                            val url = "https://pic.wenku8.com/pictures/0/$aid/$cid/illustration_page_${imgIdx}_highres.jpg"
                            if (sampleLiveUrl.isEmpty()) sampleLiveUrl = url
                            "\"$url\""
                        }
                        "[$urls]"
                    } else {
                        "[]"
                    }
                    totalImageJsonBytes += urlsJson.toByteArray().size
                    cachedContents.add(
                        ChapterContentEntity(
                            cid = cid,
                            aid = aid,
                            contentLang = "SC",
                            contentText = "正文内容 $cid",
                            byteLength = 4096,
                            imageUrlsJson = urlsJson,
                            imageCount = if (hasImages) 14 else 0,
                            sha256Checksum = "sha-$cid",
                            downloadedAtMs = 1_700_000_000_000L + cid,
                        ),
                    )
                }
            }

            // Include edge non-positive CID (-1 and 0) to verify Long.MIN_VALUE keyset cursor never skips them.
            val edgeNovelAid = 1
            val edgeCids = listOf(-1, 0)
            for (edgeCid in edgeCids) {
                cachedContents.add(
                    ChapterContentEntity(
                        cid = edgeCid,
                        aid = edgeNovelAid,
                        contentLang = "SC",
                        contentText = "edge-$edgeCid",
                        byteLength = 128,
                        imageUrlsJson = "[]",
                        imageCount = 0,
                        sha256Checksum = "sha-edge-$edgeCid",
                        downloadedAtMs = 1_700_000_000_000L,
                    ),
                )
            }

            assertTrue(
                "Total image_urls_json payload must exceed Android's 2 MB CursorWindow cap (actual=$totalImageJsonBytes)",
                totalImageJsonBytes > 2_000_000L,
            )

            database.novelDao().upsertNovels(novels)
            database.tocDao().upsertVolumes(volumes)
            database.tocDao().upsertChapters(tocChapters)
            cachedContents.chunked(500).forEach { chunk ->
                database.chapterContentDao().upsertChapterContents(chunk)
            }

            recordedQueries.clear()

            val expectedTotalRows = totalChapters + edgeCids.size
            val allMeta = database.chapterContentDao().getAllCachedChapterCacheMeta()
            assertEquals(expectedTotalRows, allMeta.size)
            assertEquals(-1, allMeta.first().cid)
            assertEquals(0, allMeta[1].cid)
            assertTrue(allMeta.zipWithNext().all { (a, b) -> a.cid < b.cid })

            val allImageJsons = database.chapterContentDao().getAllNonEmptyImageUrlsJson()
            assertEquals(expectedImageRowCount, allImageJsons.size)

            val allIds = database.chapterContentDao().getAllCachedChapterIds()
            assertEquals(expectedTotalRows, allIds.size)
            assertTrue(allIds.containsAll(edgeCids))

            val fetchedByCids = database.chapterContentDao()
                .getCachedChapterCacheMetaByCids(allIds.take(1_150))
            assertEquals(1_150, fetchedByCids.size)

            // Verify every SELECT against chapter_contents used bounded pagination or bounded IN chunks.
            val chapterSelects = recordedQueries.filter {
                it.sql.contains("FROM chapter_contents", ignoreCase = true) &&
                    it.sql.trimStart().startsWith("SELECT", ignoreCase = true)
            }
            assertTrue("Expected multi-page keyset queries against chapter_contents", chapterSelects.size > 20)
            assertTrue(
                "Every chapter_contents scan must stay well under SQLITE_MAX_VARIABLE_NUMBER (999)",
                chapterSelects.all { it.bindArgCount <= 400 },
            )
            assertTrue(
                "No full-table unbounded scan of chapter_contents without LIMIT or IN clause",
                chapterSelects.all {
                    it.sql.contains("LIMIT", ignoreCase = true) ||
                        it.sql.contains("WHERE cid IN", ignoreCase = true)
                },
            )

            // End-to-end StorageAndCacheRepository inventory + deep orphan clean with > 2 MB DB metadata.
            val savesImgsDir = File(File(assetRoot, "saves"), "imgs").apply { mkdirs() }
            val liveFileName = WenkuXmlParsers.generateLegacyImageFileName(sampleLiveUrl)
            val liveImgFile = File(savesImgsDir, liveFileName).apply { writeBytes(MINIMAL_VALID_PNG) }
            val orphanImgFile = File(savesImgsDir, "orphan_unused_image.jpg").apply {
                writeBytes(MINIMAL_VALID_PNG)
            }

            val inventory = repository.inspectCustomCacheInventory()
            assertEquals(novelCount, inventory.books.size)
            assertEquals(expectedTotalRows, inventory.totalCachedChapters)
            assertEquals(1, inventory.orphanImageFileCount)

            val deepCleanSummary = repository.runDeepOrphanCacheClean()
            assertTrue("Live illustration referenced in paginated DB rows must survive deep clean", liveImgFile.exists())
            assertFalse("Unreferenced orphan illustration must be pruned", orphanImgFile.exists())
            assertTrue(deepCleanSummary.deletedFileCount >= 1)
        }

    @Test
    fun largeTocLibraryKeysetPaginationAndChunkingReturnsExactOrderedResults() =
        runTest(UnconfinedTestDispatcher()) {
            val novelCount = 60
            val chaptersPerNovel = 90
            val totalChapters = novelCount * chaptersPerNovel

            val novels = (1..novelCount).map { aid ->
                NovelEntity(aid = aid, title = "目录测试小说 $aid")
            }
            val volumes = ArrayList<VolumeEntity>(novelCount * 2)
            val chapters = ArrayList<ChapterEntity>(totalChapters)
            for (aid in 1..novelCount) {
                for (v in 0 until 2) {
                    val vid = aid * 100 + v
                    volumes.add(
                        VolumeEntity(
                            vid = vid,
                            aid = aid,
                            volumeOrder = v,
                            volumeTitle = "卷标题_${aid}_$v",
                        ),
                    )
                }
                for (c in 0 until chaptersPerNovel) {
                    val vid = aid * 100 + (c / 45)
                    val cid = aid * 10_000 + c
                    chapters.add(
                        ChapterEntity(
                            cid = cid,
                            vid = vid,
                            aid = aid,
                            chapterOrder = c,
                            chapterTitle = "章节标题_${aid}_$c",
                        ),
                    )
                }
            }

            database.novelDao().upsertNovels(novels)
            database.tocDao().upsertVolumes(volumes)
            chapters.chunked(500).forEach { chunk -> database.tocDao().upsertChapters(chunk) }

            recordedQueries.clear()

            val ownerMappings = database.tocDao().getAllChapterOwnerMappings()
            assertEquals(totalChapters, ownerMappings.size)
            assertEquals("卷标题_1_0", ownerMappings.first().volumeTitle)
            assertEquals("章节标题_1_0", ownerMappings.first().chapterTitle)

            val novelMappings = database.tocDao().getAllChapterToNovelMappings()
            assertEquals(totalChapters, novelMappings.size)

            val aids = (1..novelCount).toList().reversed() // Pass unsorted + reversed to verify sorting contract
            val loadedChapters = database.tocDao().getChaptersForNovels(aids)
            assertEquals(totalChapters, loadedChapters.size)
            assertTrue(
                "getChaptersForNovels must preserve (aid, vid, chapterOrder) order across chunks/pages",
                loadedChapters.zipWithNext().all { (a, b) ->
                    compareValuesBy(a, b, { it.aid }, { it.vid }, { it.chapterOrder }) <= 0
                },
            )

            val loadedVolumes = database.tocDao().getVolumesForNovels(aids)
            assertEquals(novelCount * 2, loadedVolumes.size)
            assertTrue(
                "getVolumesForNovels must preserve (aid, volumeOrder) order across chunks/pages",
                loadedVolumes.zipWithNext().all { (a, b) ->
                    compareValuesBy(a, b, { it.aid }, { it.volumeOrder }) <= 0
                },
            )

            val tocSelects = recordedQueries.filter {
                it.sql.trimStart().startsWith("SELECT", ignoreCase = true) &&
                    (it.sql.contains("FROM chapters", ignoreCase = true) ||
                        it.sql.contains("FROM volumes", ignoreCase = true))
            }
            assertTrue("Expected multi-page TOC queries", tocSelects.size > 15)
            assertTrue(
                "Every TOC query must include LIMIT and stay within safe bind-variable bounds",
                tocSelects.all { it.sql.contains("LIMIT", ignoreCase = true) && it.bindArgCount <= 405 },
            )
        }

    @Test
    fun bulkInClauseQueriesExceeding999SqliteVariablesExecuteInSafeChunks() =
        runTest(UnconfinedTestDispatcher()) {
            val novelCount = 1_150
            val allAids = (1..novelCount).toList()
            val aidsWithDuplicates = allAids + allAids.take(25)

            val novels = allAids.map { aid ->
                NovelEntity(
                    aid = aid,
                    title = "批量查询测试 $aid",
                    fullIntro = "这是作品 $aid 的详细简介内容，用于测试分片查询不会触发 SQLite 变量上限。",
                    inBookshelf = true,
                    shelfCategory = NovelEntity.DEFAULT_SHELF_CATEGORY,
                )
            }
            val contents = allAids.map { aid ->
                ChapterContentEntity(
                    cid = 500_000 + aid,
                    aid = aid,
                    contentLang = "SC",
                    contentText = "body-$aid",
                    byteLength = 64,
                    imageUrlsJson = "[\"https://pic.wenku8.com/pictures/0/$aid/img.jpg\"]",
                    imageCount = 1,
                    sha256Checksum = "sha-$aid",
                    downloadedAtMs = 1_700_000_000_000L,
                )
            }
            val ledgerEntries = allAids.map { aid ->
                CloudBookcaseLedgerEntity(
                    accountKey = "tester",
                    aid = aid,
                    syncState = CloudBookcaseLedgerEntity.STATE_SYNCED,
                    updatedAtMs = 1_700_000_000_000L,
                )
            }

            novels.chunked(250).forEach { database.novelDao().upsertNovels(it) }
            contents.chunked(250).forEach { database.chapterContentDao().upsertChapterContents(it) }
            ledgerEntries.chunked(250).forEach { database.cloudBookcaseLedgerDao().upsertEntries(it) }

            // Empty-list edge cases must short-circuit safely with zero SQLite errors.
            assertTrue(database.novelDao().getCachedFullIntrosByAids(emptyList()).isEmpty())
            database.novelDao().updateShelfCategoryForNovels(emptyList(), "已完结")
            database.novelDao().removeNovelsFromBookshelf(emptyList())
            assertTrue(database.chapterContentDao().getImageUrlsJsonForNovels(emptyList()).isEmpty())
            database.chapterContentDao().deleteChapterContentsForNovels(emptyList())
            assertTrue(database.cloudBookcaseLedgerDao().getEntriesForAids(emptyList()).isEmpty())
            database.cloudBookcaseLedgerDao().clearEntriesForAids(emptyList())

            recordedQueries.clear()

            // 1. NovelDao bulk IN(:aids) queries (> 999 IDs)
            val intros = database.novelDao().getCachedFullIntrosByAids(aidsWithDuplicates)
            assertEquals(novelCount, intros.size)

            database.novelDao().updateShelfCategoryForNovels(aidsWithDuplicates, "追更中")
            val updatedShelf = database.novelDao().getBookshelfNovelsSnapshot()
            assertEquals(novelCount, updatedShelf.size)
            assertTrue(updatedShelf.all { it.shelfCategory == "追更中" })

            database.novelDao().removeNovelsFromBookshelf(aidsWithDuplicates)
            assertTrue(database.novelDao().getBookshelfNovelIds().isEmpty())

            // 2. ChapterContentDao bulk IN(:aids) queries (> 999 IDs)
            val imageJsons = database.chapterContentDao().getImageUrlsJsonForNovels(aidsWithDuplicates)
            assertEquals(novelCount, imageJsons.size)

            database.chapterContentDao().deleteChapterContentsForNovels(aidsWithDuplicates)
            assertTrue(database.chapterContentDao().getAllCachedChapterIds().isEmpty())

            // 3. CloudBookcaseLedgerDao bulk IN(:aids) queries (> 999 IDs)
            val loadedLedger = database.cloudBookcaseLedgerDao().getEntriesForAids(aidsWithDuplicates)
            assertEquals(novelCount, loadedLedger.size)

            database.cloudBookcaseLedgerDao().clearEntriesForAids(aidsWithDuplicates)
            assertTrue(database.cloudBookcaseLedgerDao().getEntriesForAccount("tester").isEmpty())

            // Assert NO single query exceeded SQLITE_MAX_VARIABLE_NUMBER (999) on API 24-30.
            val maxBindArgs = recordedQueries.maxOfOrNull { it.bindArgCount } ?: 0
            assertTrue(
                "Expected chunked IN queries to stay <= 405 bind args (SQLITE_MAX_VARIABLE_NUMBER=999), got $maxBindArgs",
                maxBindArgs in 1..405,
            )
        }

    companion object {
        // Minimal valid 1x1 transparent PNG (67 bytes, passes WenkuImageValidator.hasValidImageStructure).
        private val MINIMAL_VALID_PNG = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
            0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01,
            0x08, 0x06, 0x00, 0x00, 0x00, 0x1F, 0x15, 0xC4.toByte(),
            0x89.toByte(), 0x00, 0x00, 0x00, 0x0A, 0x49, 0x44, 0x41,
            0x54, 0x78, 0x9C.toByte(), 0x63, 0x00, 0x01, 0x00, 0x00,
            0x05, 0x00, 0x01, 0x0D, 0x0A, 0x2D, 0xB4.toByte(), 0x00,
            0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(),
            0x42, 0x60, 0x82.toByte(),
        )
    }
}
