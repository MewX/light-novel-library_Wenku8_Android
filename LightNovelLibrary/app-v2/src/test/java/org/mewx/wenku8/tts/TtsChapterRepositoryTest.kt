package org.mewx.wenku8.tts

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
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
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
class TtsChapterRepositoryTest {

    private lateinit var database: Wenku8Database
    private lateinit var tocSync: NovelTocSyncRepository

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
        tocSync = NovelTocSyncRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun loadAdjacentChapter_skipsIllustrationChapters_cachesOnlineFetch_andHandlesBoundaries() = runBlocking {
        seedNovelWithIllustrationBetweenProseChapters()

        val gateway = FakeChapterGateway(
            onlineChapters = mapOf(
                3003 to WenkuApiResult.Success("第二章 远航\n\n　　跨越插图后的正文段落。\n\n　　夜晚的星辰闪烁。"),
            ),
        )
        val repo = RoomTtsChapterRepository(
            database = database,
            catalogGateway = gateway,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
            wallClockMs = { 50_000L },
        )

        // Forward from Chapter 1 (3001) -> skips illustration chapter (3002) WITHOUT downloading it,
        // fetches Chapter 2 (3003) online, and persists it into Room cache!
        val next = repo.loadAdjacentSpeakableChapter(
            aid = 1001,
            currentCid = 3001,
            direction = +1,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertTrue(next is TtsAdjacentChapterResult.Loaded)
        val loadedNext = next as TtsAdjacentChapterResult.Loaded
        assertEquals(3003, loadedNext.chapterMeta.cid)
        assertEquals(1, loadedNext.skippedIllustrationChapters)
        assertEquals(listOf(3003), gateway.fetchedCids)
        assertNotNull(database.chapterContentDao().loadChapterTextSafely(3003))

        // Backward from Chapter 2 (3003) -> skips illustration chapter (3002) and returns Chapter 1 (3001) offline!
        val prev = repo.loadAdjacentSpeakableChapter(
            aid = 1001,
            currentCid = 3003,
            direction = -1,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertTrue(prev is TtsAdjacentChapterResult.Loaded)
        assertEquals(3001, (prev as TtsAdjacentChapterResult.Loaded).chapterMeta.cid)

        // Forward past last chapter -> ReachedBookBoundary(isEndOfBook = true)
        val afterEnd = repo.loadAdjacentSpeakableChapter(
            aid = 1001,
            currentCid = 3003,
            direction = +1,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertEquals(TtsAdjacentChapterResult.ReachedBookBoundary(isEndOfBook = true), afterEnd)

        // Backward before first chapter -> ReachedBookBoundary(isEndOfBook = false)
        val beforeStart = repo.loadAdjacentSpeakableChapter(
            aid = 1001,
            currentCid = 3001,
            direction = -1,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertEquals(TtsAdjacentChapterResult.ReachedBookBoundary(isEndOfBook = false), beforeStart)
    }

    @Test
    fun loadAdjacentChapter_surfacesFriendlyFailureWhenOfflineAndUncached() = runBlocking {
        seedNovelWithIllustrationBetweenProseChapters()
        val gateway = FakeChapterGateway(
            onlineChapters = mapOf(3003 to WenkuApiResult.NetworkError("timeout")),
        )
        val repo = RoomTtsChapterRepository(
            database = database,
            catalogGateway = gateway,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val result = repo.loadAdjacentSpeakableChapter(
            aid = 1001,
            currentCid = 3001,
            direction = +1,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertTrue(result is TtsAdjacentChapterResult.LoadFailed)
        assertTrue((result as TtsAdjacentChapterResult.LoadFailed).message.contains("网络"))
    }

    @Test
    fun persistTtsProgress_writesReadingProgressDirectlyInBackground() = runBlocking {
        val repo = RoomTtsChapterRepository(
            database = database,
            catalogGateway = FakeChapterGateway(),
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
            wallClockMs = { 99_000L },
        )

        repo.persistTtsProgress(
            aid = 4096,
            novelTitle = "深夜听书物语",
            vid = 12,
            volumeTitle = "第一卷",
            cid = 1205,
            chapterTitle = "第五章 星空",
            blockIndex = 5,
            totalBlocks = 11,
            appLanguage = Wenku8API.AppLanguage.SC,
        )

        val saved = database.readingProgressDao().getProgressForNovel(4096)
        assertNotNull(saved)
        assertEquals(1205, saved?.cid)
        assertEquals(5, saved?.paragraphIndex)
        assertEquals(500, saved?.progressPermille)
        assertEquals(99_000L, saved?.updatedAtMs)
    }

    private suspend fun seedNovelWithIllustrationBetweenProseChapters() {
        database.novelDao().upsertNovel(
            NovelEntity(aid = 1001, title = "测试轻小说", author = "作者", metaSyncedAtMs = 1_000L),
        )
        tocSync.syncNovelIndexAtomically(
            aid = 1001,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 2001,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 3001, chapterTitle = "第一章 序幕"),
                        ParsedChapterToc(cid = 3002, chapterTitle = "插图"),
                        ParsedChapterToc(cid = 3003, chapterTitle = "第二章 远航"),
                    ),
                ),
            ),
        )
        val ch1Text = "第一章 序幕\n\n　　这是第一章的内容。"
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 3001,
                aid = 1001,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = ch1Text,
                byteLength = ch1Text.toByteArray().size,
                sha256Checksum = "sha_3001",
                downloadedAtMs = 3_000L,
            ),
        )
    }
}

private class FakeChapterGateway(
    private val onlineChapters: Map<Int, WenkuApiResult<String>> = emptyMap(),
) : WenkuCatalogGateway {
    val fetchedCids = ArrayList<Int>()
    override val isApiConfigured: Boolean = true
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
    ): WenkuApiResult<String> {
        fetchedCids.add(cid)
        return onlineChapters[cid] ?: WenkuApiResult.EmptyResponse
    }

    override suspend fun fetchCloudBookshelf(
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.ApiNotConfigured
}
