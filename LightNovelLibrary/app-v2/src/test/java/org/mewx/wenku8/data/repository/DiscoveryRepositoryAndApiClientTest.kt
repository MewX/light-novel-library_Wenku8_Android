package org.mewx.wenku8.data.repository

import android.content.ContentValues
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.remote.api.OnlineSearchField
import org.mewx.wenku8.data.remote.api.WenkuApiClient
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.parser.ParsedCloudBookshelfEntry
import org.mewx.wenku8.data.remote.parser.ParsedNovelFullMeta
import org.mewx.wenku8.data.remote.parser.ParsedNovelListItem
import org.mewx.wenku8.data.remote.parser.ParsedNovelListPage
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import org.mewx.wenku8.domain.model.DiscoveryFeedErrorKind
import org.mewx.wenku8.domain.model.LatestFeedCategory
import org.mewx.wenku8.domain.model.RankingMetric
import org.mewx.wenku8.domain.model.RankingPeriod
import org.mewx.wenku8.domain.model.UnifiedSearchMode
import org.mewx.wenku8.domain.model.resolveRankingSortedBy
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscoveryRepositoryAndApiClientTest {

    private lateinit var database: Wenku8Database

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directExecutor = java.util.concurrent.Executor { command -> command.run() }
        database = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun latestAndRankingMappingsCoverAllThirteenServerSortModes() {
        val coveredModes = buildSet {
            LatestFeedCategory.entries.forEach { add(it.sortedBy) }
            RankingPeriod.entries.forEach { period ->
                add(resolveRankingSortedBy(RankingMetric.VISITS, period))
                add(resolveRankingSortedBy(RankingMetric.RECOMMENDATIONS, period))
            }
            add(resolveRankingSortedBy(RankingMetric.FAVORITES, RankingPeriod.ALL_TIME))
            add(resolveRankingSortedBy(RankingMetric.WORD_COUNT, RankingPeriod.ALL_TIME))
        }

        assertEquals(Wenku8API.NovelSortedBy.entries.toSet(), coveredModes)
        assertEquals(13, coveredModes.size)
    }

    @Test
    fun wenkuApiClientDistinguishesUnconfiguredNumericServerErrorParseFailureAndValidPage() = runTest {
        var nextPayloadBytes: ByteArray? = null
        var transportConfigured = false
        var activeEndpoint = "Unknown"

        val fakeTransport = object : WenkuTransport {
            override val isEndpointConfigured: Boolean
                get() = transportConfigured

            override suspend fun postSealedAction(
                rawActionQuery: String,
                isIdempotentReadOnly: Boolean,
            ): org.mewx.wenku8.data.remote.transport.RelayPostResult {
                val bytes = nextPayloadBytes
                return if (bytes != null) {
                    org.mewx.wenku8.data.remote.transport.RelayPostResult.Success(bytes)
                } else {
                    org.mewx.wenku8.data.remote.transport.RelayPostResult.NetworkFailure("null")
                }
            }
        }
        val jvmParamsFactory = object : org.mewx.wenku8.data.remote.api.WenkuParamsFactory {
            override fun baseUrlOrUnknown(): String = activeEndpoint
            override fun resolveCoverUrl(aid: Int): String = "https://img.example.test/$aid.jpg"
            override fun novelListWithInfoQuery(
                sortedBy: Wenku8API.NovelSortedBy,
                page: Int,
                lang: Wenku8API.AppLanguage,
            ): String = "action=novellist&sort=${sortedBy.name}&page=$page"
            override fun searchByNovelNameQuery(query: String, lang: Wenku8API.AppLanguage): String = "action=search"
            override fun searchByAuthorNameQuery(query: String, lang: Wenku8API.AppLanguage): String = "action=search"
            override fun novelShortInfoQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=meta"
            override fun novelFullMetaQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=meta"
            override fun novelFullIntroQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=intro"
            override fun novelIndexQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=list"
            override fun novelContentQuery(aid: Int, cid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=text"
            override fun bookshelfListQuery(lang: Wenku8API.AppLanguage): String = "action=bookcase"
        }

        // Also verify NativeWenkuParamsFactory never crashes on host JVM (with or without :api-stub).
        val nativeDefaultClient = WenkuApiClient(transport = fakeTransport)
        assertEquals(
            WenkuApiResult.ApiNotConfigured,
            nativeDefaultClient.fetchNovelListPage(
                sortedBy = Wenku8API.NovelSortedBy.lastUpdate,
                pageNumber = 1,
                appLanguage = Wenku8API.AppLanguage.SC,
            ),
        )

        val client = WenkuApiClient(
            transport = fakeTransport,
            paramsFactory = jvmParamsFactory,
        )
        assertEquals(
            WenkuApiResult.ApiNotConfigured,
            client.fetchNovelListPage(
                sortedBy = Wenku8API.NovelSortedBy.lastUpdate,
                pageNumber = 1,
                appLanguage = Wenku8API.AppLanguage.SC,
            ),
        )

        transportConfigured = true
        activeEndpoint = "https://relay.example.test/api.php"

        nextPayloadBytes = "11".toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.ServerErrorCode(11),
            client.fetchNovelListPage(
                sortedBy = Wenku8API.NovelSortedBy.lastUpdate,
                pageNumber = 1,
                appLanguage = Wenku8API.AppLanguage.SC,
            ),
        )

        nextPayloadBytes = "<html>502 Bad Gateway</html>".toByteArray(Charsets.UTF_8)
        assertTrue(
            client.fetchNovelListPage(
                sortedBy = Wenku8API.NovelSortedBy.lastUpdate,
                pageNumber = 1,
                appLanguage = Wenku8API.AppLanguage.SC,
            ) is WenkuApiResult.ParseError,
        )

        nextPayloadBytes = """
            <?xml version="1.0" encoding="utf-8"?>
            <result>
                <page num="5"/>
                <item aid="2500">
                    <data name="Title"><![CDATA[86-不存在的战区-]]></data>
                    <data name="Author" value="安里アサト"/>
                    <data name="BookStatus" value="连载中"/>
                    <data name="LastUpdate" value="2026-10-01"/>
                    <data name="Tags" value="科幻 战争"/>
                    <data name="IntroPreview"><![CDATA[　　共和国前线战记。]]></data>
                </item>
            </result>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val validPage = client.fetchNovelListPage(
            sortedBy = Wenku8API.NovelSortedBy.lastUpdate,
            pageNumber = 1,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        assertTrue(validPage is WenkuApiResult.Success)
        val pageData = (validPage as WenkuApiResult.Success).data
        assertEquals(5, pageData.totalPages)
        assertEquals(1, pageData.items.size)
        assertEquals("86-不存在的战区-", pageData.items.first().title)
    }

    @Test
    fun paginatedFeedPreservesPageOnFailureAndMonotonicallyMergesSparseMetadata() = runTest {
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 2500,
                title = "86-不存在的战区-",
                author = "安里アサト",
                inBookshelf = true,
            ),
        )

        val gateway = FakeCatalogGateway()
        gateway.listPages[1] = WenkuApiResult.Success(
            ParsedNovelListPage(
                totalPages = 3,
                items = listOf(
                    ParsedNovelListItem(
                        aid = 2500,
                        title = "86-不存在的战区-",
                        author = "安里アサト",
                        bookStatus = "连载中",
                        lastUpdate = "2026-10-01",
                        tagsCsv = "科幻 战争",
                        introShort = "共和国战记",
                    ),
                ),
            ),
        )
        gateway.listPages[2] = WenkuApiResult.NetworkError("timeout")

        val repository = DiscoveryRepository(database = database, apiClient = gateway)
        val sort = Wenku8API.NovelSortedBy.lastUpdate

        repository.loadInitialOrRefreshFeed(sort, Wenku8API.AppLanguage.SC)
        val pageOneState = repository.observeFeedState(sort).value
        assertEquals(1, pageOneState.loadedPage)
        assertEquals(3, pageOneState.totalPages)
        assertEquals(1, pageOneState.items.size)
        assertTrue(pageOneState.items[0].inLocalBookshelf)
        assertEquals(listOf("科幻", "战争"), pageOneState.items[0].tags)

        // Failing page 2 must NOT clear page 1 items or advance loadedPage.
        repository.loadNextFeedPage(sort, Wenku8API.AppLanguage.SC)
        val failedPageTwoState = repository.observeFeedState(sort).value
        assertEquals(1, failedPageTwoState.loadedPage)
        assertEquals(1, failedPageTwoState.items.size)
        assertEquals(DiscoveryFeedErrorKind.NETWORK_UNREACHABLE, failedPageTwoState.errorKind)

        // Recovering page 2 with a sparser record for 2500 (missing tagsCsv) + new item 2600 must
        // preserve 2500's cached tags while appending 2600 without duplicates.
        gateway.listPages[2] = WenkuApiResult.Success(
            ParsedNovelListPage(
                totalPages = 3,
                items = listOf(
                    ParsedNovelListItem(
                        aid = 2500,
                        title = "86-不存在的战区-",
                        author = "安里アサト",
                        bookStatus = "连载中",
                        lastUpdate = "2026-10-05",
                        tagsCsv = "",
                        introShort = "",
                    ),
                    ParsedNovelListItem(
                        aid = 2600,
                        title = "败犬女主太多了！",
                        author = "雨森焚火",
                        bookStatus = "连载中",
                        lastUpdate = "2026-10-06",
                        tagsCsv = "校园 恋爱",
                        introShort = "青春败犬喜剧",
                    ),
                ),
            ),
        )

        repository.loadNextFeedPage(sort, Wenku8API.AppLanguage.SC)
        val pageTwoState = repository.observeFeedState(sort).value
        assertEquals(2, pageTwoState.loadedPage)
        assertEquals(2, pageTwoState.items.size)
        assertEquals(listOf("科幻", "战争"), pageTwoState.items[0].tags)
        assertEquals("共和国战记", pageTwoState.items[0].introShort)
        assertEquals("2026-10-05", pageTwoState.items[0].lastUpdate)
        assertEquals(2600, pageTwoState.items[1].aid)
    }

    @Test
    fun onlineSearchAutoQueuesFiveSecondCooldownSupersedesIntermediateQueryAndBypassesForDirectAid() {
        val testDispatcher = StandardTestDispatcher()
        val testScope = TestScope(testDispatcher)

        testScope.runTest {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 1306,
                    title = "向森之魔物献上花束",
                    author = "小木君人",
                    tagsCsv = "奇幻 治愈",
                    inBookshelf = true,
                ),
            )

            val gateway = FakeCatalogGateway()
            gateway.searchResultsByQuery["魔物"] = listOf(1306)
            gateway.searchResultsByQuery["败犬"] = listOf(2600)
            gateway.shortInfoByAid[2600] = ParsedNovelListItem(
                aid = 2600,
                title = "败犬女主太多了！",
                author = "雨森焚火",
                bookStatus = "连载中",
                lastUpdate = "2026-10-06",
                introShort = "八奈见杏菜的青春日常",
            )
            gateway.fullMetaByAid[3001] = ParsedNovelFullMeta(
                aid = 3001,
                title = "义妹生活",
                author = "三河ごーすと",
                pressId = "MF文库J",
                bookStatus = "连载中",
                lastUpdate = "2026-09-12",
                latestSectionName = "第十二卷 后记",
            )

            var clockMs = 1_000L
            val repository = DiscoveryRepository(
                database = database,
                apiClient = gateway,
                monotonicClockMillis = { clockMs + testScheduler.currentTime },
            )

            // Instant < 1ms local Room filter works offline with zero network calls.
            val localMatches = repository.filterLocalLibraryInstant("魔物")
            assertEquals(1, localMatches.size)
            assertEquals(1306, localMatches[0].aid)
            assertEquals(0, gateway.dispatchedSearchQueries.size)

            // Search #1 at T = 0ms executes immediately.
            repository.submitOnlineSearch(
                scope = this,
                rawQuery = "魔物",
                mode = UnifiedSearchMode.NOVEL_TITLE,
                appLanguage = Wenku8API.AppLanguage.SC,
            )
            runCurrent()
            assertEquals(listOf("魔物"), gateway.dispatchedSearchQueries)
            assertEquals("向森之魔物献上花束", repository.onlineSearchState.value.results.single().title)

            // Advance 1,000ms (still 4,000ms left in cooldown), submit two rapid queries:
            // intermediate "废弃查询" must be superseded by "败犬".
            advanceTimeBy(1_000L)
            runCurrent()

            repository.submitOnlineSearch(
                scope = this,
                rawQuery = "废弃查询",
                mode = UnifiedSearchMode.NOVEL_TITLE,
                appLanguage = Wenku8API.AppLanguage.SC,
            )
            runCurrent()
            repository.submitOnlineSearch(
                scope = this,
                rawQuery = "败犬",
                mode = UnifiedSearchMode.NOVEL_TITLE,
                appLanguage = Wenku8API.AppLanguage.SC,
            )
            runCurrent()

            val queuedState = repository.onlineSearchState.value
            assertTrue(queuedState.isQueuedForCooldown)
            assertEquals("败犬", queuedState.submittedQuery)
            assertEquals(4_000L, queuedState.remainingCooldownMillis)
            assertEquals(listOf("魔物"), gateway.dispatchedSearchQueries)

            // Advance remaining 4,000ms -> "败犬" fires automatically and hydrates 2600!
            advanceTimeBy(4_000L)
            runCurrent()

            assertEquals(listOf("魔物", "败犬"), gateway.dispatchedSearchQueries)
            val completedState = repository.onlineSearchState.value
            assertFalse(completedState.isQueuedForCooldown)
            assertEquals("败犬女主太多了！", completedState.results.single().title)
            assertEquals("雨森焚火", completedState.results.single().author)

            // Immediately at T = 5,000ms (0ms elapsed since "败犬"), DIRECT_AID lookup bypasses
            // the 5s action=search cooldown completely via do=meta!
            repository.submitOnlineSearch(
                scope = this,
                rawQuery = "AID 3001",
                mode = UnifiedSearchMode.DIRECT_AID,
                appLanguage = Wenku8API.AppLanguage.SC,
            )
            runCurrent()
            assertEquals("义妹生活", repository.onlineSearchState.value.results.single().title)

            // Verify 20-item search history cap with monotonically increasing timestamps.
            for (index in 1..25) {
                clockMs += 10L
                repository.recordSearchHistory("query-$index")
            }
            val recentHistory = repository.observeSearchHistory().first()
            assertEquals(20, recentHistory.size)
            assertEquals("query-25", recentHistory.first())
        }
    }

    @Test
    fun wenkuApiClientClassifiesEmptyNullHtmlNumericAndValidChapterResponses() = runTest {
        var nextPayloadBytes: ByteArray? = null
        var nextOverrideResult: org.mewx.wenku8.data.remote.transport.RelayPostResult? = null
        val fakeTransport = object : WenkuTransport {
            override val isEndpointConfigured: Boolean = true
            override suspend fun postSealedAction(
                rawActionQuery: String,
                isIdempotentReadOnly: Boolean,
            ): org.mewx.wenku8.data.remote.transport.RelayPostResult {
                nextOverrideResult?.let { return it }
                val bytes = nextPayloadBytes
                return if (bytes != null) {
                    org.mewx.wenku8.data.remote.transport.RelayPostResult.Success(bytes)
                } else {
                    org.mewx.wenku8.data.remote.transport.RelayPostResult.NetworkFailure("null")
                }
            }
        }
        val jvmParamsFactory = object : org.mewx.wenku8.data.remote.api.WenkuParamsFactory {
            override fun baseUrlOrUnknown(): String = "https://relay.example.test/v2/api"
            override fun resolveCoverUrl(aid: Int): String = "https://img.example.test/$aid.jpg"
            override fun novelListWithInfoQuery(
                sortedBy: Wenku8API.NovelSortedBy,
                page: Int,
                lang: Wenku8API.AppLanguage,
            ): String = "action=novellist"
            override fun searchByNovelNameQuery(query: String, lang: Wenku8API.AppLanguage): String = "action=search"
            override fun searchByAuthorNameQuery(query: String, lang: Wenku8API.AppLanguage): String = "action=search"
            override fun novelShortInfoQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=meta"
            override fun novelFullMetaQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=meta"
            override fun novelFullIntroQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=intro"
            override fun novelIndexQuery(aid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=list"
            override fun novelContentQuery(aid: Int, cid: Int, lang: Wenku8API.AppLanguage): String = "action=book&do=text"
            override fun bookshelfListQuery(lang: Wenku8API.AppLanguage): String = "action=bookcase"
        }
        val client = WenkuApiClient(transport = fakeTransport, paramsFactory = jvmParamsFactory)

        // 0. Server 426 UpgradeRequired and 403 AuthRejected propagate cleanly
        nextOverrideResult = org.mewx.wenku8.data.remote.transport.RelayPostResult.UpgradeRequired(105, "2.0.5")
        assertEquals(
            WenkuApiResult.UpgradeRequired(105, "2.0.5"),
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC),
        )
        nextOverrideResult = org.mewx.wenku8.data.remote.transport.RelayPostResult.AuthRejected
        assertEquals(
            WenkuApiResult.AuthRejected,
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC),
        )
        nextOverrideResult = null

        // 1. Upstream HTTP 200 with 0 bytes (reproduces aid=4358, cid=183108)
        nextPayloadBytes = ByteArray(0)
        assertEquals(
            WenkuApiResult.EmptyResponse,
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC),
        )

        // 2. UTF-8 BOM + ASCII/ideographic whitespace only -> EmptyResponse
        nextPayloadBytes = "\uFEFF \u3000\r\n\t ".toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.EmptyResponse,
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC),
        )

        // 3. Wenku8 literal "null" sentinel for missing chapters/intros -> EmptyResponse
        nextPayloadBytes = "null".toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.EmptyResponse,
            client.fetchChapterContent(aid = 4358, cid = 183107, appLanguage = Wenku8API.AppLanguage.SC),
        )
        nextPayloadBytes = "  NULL \r\n".toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.EmptyResponse,
            client.fetchNovelFullIntro(aid = 4358, appLanguage = Wenku8API.AppLanguage.SC),
        )

        // 4. HTML gateway/welcome/WAF error pages -> ParseError (never cached as novel prose)
        nextPayloadBytes = "<html><body><h1>Welcome</h1></body></html>".toByteArray(Charsets.UTF_8)
        assertTrue(
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC)
                is WenkuApiResult.ParseError,
        )
        nextPayloadBytes = "\uFEFF  <!DOCTYPE html><html><title>Just a moment...</title></html>".toByteArray(Charsets.UTF_8)
        assertTrue(
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC)
                is WenkuApiResult.ParseError,
        )

        // 5. Numeric error code -> ServerErrorCode
        nextPayloadBytes = "4".toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.ServerErrorCode(4),
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC),
        )

        // 6. Transport failure (null bytes) -> NetworkError
        nextPayloadBytes = null
        assertTrue(
            client.fetchChapterContent(aid = 4358, cid = 183108, appLanguage = Wenku8API.AppLanguage.SC)
                is WenkuApiResult.NetworkError,
        )

        // 7. Valid chapter prose and valid intro -> Success
        val validBody = "第三卷 下 9 橙色的魔法使\r\n\r\n　　三咲市的暮色沉入丘陵之中。"
        nextPayloadBytes = validBody.toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.Success(validBody),
            client.fetchChapterContent(aid = 4358, cid = 183223, appLanguage = Wenku8API.AppLanguage.SC),
        )
        val validIntro = "1980年代后半，正是繁华与活力的时代的末期。"
        nextPayloadBytes = validIntro.toByteArray(Charsets.UTF_8)
        assertEquals(
            WenkuApiResult.Success(validIntro),
            client.fetchNovelFullIntro(aid = 4358, appLanguage = Wenku8API.AppLanguage.SC),
        )
    }

    @Test
    fun wenkuXmlParsersParseRealAid4358MetadataBookInfoAndVolumeToc() {
        val metaXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
            <data name="Title" aid="4358"><![CDATA[魔法使之夜 小说]]></data>
            <data name="Author" value="奈须蘑菇"/>
            <data name="DayHitsCount" value="823"/>
            <data name="TotalHitsCount" value="32778"/>
            <data name="PushCount" value="183"/>
            <data name="FavCount" value="2525"/>
            <data name="PressId" value="讲谈社" sid="11"/>
            <data name="BookStatus" value="连载中"/>
            <data name="BookLength" value="402379"/>
            <data name="LastUpdate" value="2026-11-20"/>
            <data name="Tags" value="校园 奇幻 魔法 战斗 恋爱"/>
            <data name="LatestSection" cid="183630"><![CDATA[第三卷 下 11 青色的魔法]]></data>
            </metadata>
        """.trimIndent()

        val bookInfoXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
            <data name="Title" aid="4358"><![CDATA[魔法使之夜 小说]]></data>
            <data name="Author" value="奈须蘑菇"/>
            <data name="BookStatus" value="连载中"/>
            <data name="LastUpdate" value="2026-11-20"/>
            <data name="Tags" value="校园 奇幻 魔法 战斗 恋爱"/>
            <data name="IntroPreview"><![CDATA[1980年代后半，正是繁华与活力的时代的末期。在...]]></data>
            </metadata>
        """.trimIndent()

        val listXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <package>
            <volume vid="178541"><![CDATA[第一卷 上]]>
            <chapter cid="178542"><![CDATA[0 Avenue cafe（街边咖啡馆）]]></chapter>
            <chapter cid="178543"><![CDATA[1 不普通的人]]></chapter>
            <chapter cid="178544"><![CDATA[2 昨天，有过这样一件事]]></chapter>
            <chapter cid="178545"><![CDATA[2.5 此前的故事]]></chapter>
            <chapter cid="178546"><![CDATA[3 那一夜]]></chapter>
            <chapter cid="178547"><![CDATA[4 苍崎青子，其二]]></chapter>
            <chapter cid="178548"><![CDATA[5 魔法使之夜 前篇]]></chapter>
            <chapter cid="178549"><![CDATA[插图]]></chapter>
            </volume>
            <volume vid="181295"><![CDATA[第二卷 中]]>
            <chapter cid="181296"><![CDATA[5 魔法使之夜 后篇①]]></chapter>
            <chapter cid="181297"><![CDATA[5 魔法使之夜 后篇②]]></chapter>
            <chapter cid="181298"><![CDATA[6 比狗还简单]]></chapter>
            <chapter cid="181299"><![CDATA[7 哪有这种荒唐事啊 前篇]]></chapter>
            <chapter cid="181300"><![CDATA[7.5 玛莎]]></chapter>
            <chapter cid="181301"><![CDATA[8 真有这种荒唐事吗？后篇]]></chapter>
            <chapter cid="181302"><![CDATA[7.8 白板革命]]></chapter>
            <chapter cid="181303"><![CDATA[插图]]></chapter>
            </volume>
            <volume vid="183107"><![CDATA[第三卷 下]]>
            <chapter cid="183108"><![CDATA[8.5 鸭内基事件]]></chapter>
            <chapter cid="183223"><![CDATA[9 橙色的魔法使]]></chapter>
            <chapter cid="183290"><![CDATA[10 对月咆哮]]></chapter>
            <chapter cid="183630"><![CDATA[11 青色的魔法]]></chapter>
            </volume>
            </package>
        """.trimIndent()

        val meta = WenkuXmlParsers.parseNovelFullMeta(metaXml)
        assertTrue(meta != null)
        assertEquals(4358, meta!!.aid)
        assertEquals("魔法使之夜 小说", meta.title)
        assertEquals("奈须蘑菇", meta.author)
        assertEquals(183630, meta.latestSectionCid)

        val shortInfo = WenkuXmlParsers.parseNovelShortInfoUpdate(bookInfoXml)
        assertTrue(shortInfo != null)
        assertEquals(4358, shortInfo!!.aid)
        assertEquals("魔法使之夜 小说", shortInfo.title)

        val volumes = WenkuXmlParsers.parseVolumeTocList(listXml)
        assertEquals(3, volumes.size)
        assertEquals(20, volumes.sumOf { it.chapters.size })
        val volume3 = volumes[2]
        assertEquals(183107, volume3.vid)
        assertEquals("第三卷 下", volume3.volumeTitle)
        assertEquals(183108, volume3.chapters[0].cid)
        assertEquals("8.5 鸭内基事件", volume3.chapters[0].chapterTitle)
        assertEquals(183223, volume3.chapters[1].cid)
        assertEquals("9 橙色的魔法使", volume3.chapters[1].chapterTitle)
    }

    @Test
    fun formatCardIntroPreview_handlesNovellistCutoffsBookinfoEllipsisAndNonTruncatedText() {
        assertEquals("", org.mewx.wenku8.domain.model.formatCardIntroPreview(""))
        assertEquals("", org.mewx.wenku8.domain.model.formatCardIntroPreview(" \u3000\n\t "))

        // novellist mid-word cutoff without ellipsis -> appends typographic '…'
        assertEquals(
            "真实的侦探和小说不同，那不是光彩的职业。他…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("真实的侦探和小说不同，那不是光彩的职业。他"),
        )
        assertEquals(
            "真正的实力、平等究竟为何？ 几乎百分之百实…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("真正的实力、平等究竟为何？\u3000几乎百分之百实"),
        )

        // novellist cutoff on dangling pause / opening punctuation -> strips punctuation before '…'
        assertEquals(
            "她——宫城很奇怪，居然每周一次花上五千圆…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("她——宫城很奇怪，居然每周一次花上五千圆，"),
        )
        assertEquals(
            "某个少年…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("某个少年——"),
        )
        assertEquals(
            "故事开始于…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("故事开始于「"),
        )
        assertEquals(
            "，，，…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("，，，"),
        )

        // bookinfo literal '...' / '……' (with optional stray spaces) -> unified single '…'
        assertEquals(
            "走出便利商店要回家的高中生·菜月昴突然被召唤到异世界。…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("走出便利商店要回家的高中生·菜月昴突然被召唤到异世界。 ..."),
        )
        assertEquals(
            "那孩子差不多该醒了。妈妈在等她。 为了在这个奇妙…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("那孩子差不多该醒了。妈妈在等她。 为了在这个奇妙..."),
        )
        assertEquals(
            "故事刚刚开始…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("故事刚刚开始，……"),
        )
        assertEquals(
            "…",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("..."),
        )

        // Complete sentence-ending punctuation -> preserved without trailing '…'
        assertEquals(
            "共和国前线战记。",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("共和国前线战记。"),
        )
        assertEquals(
            "「世界并不美丽。」",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("「世界并不美丽。」"),
        )
        assertEquals(
            "真的吗？！",
            org.mewx.wenku8.domain.model.formatCardIntroPreview("真的吗？！"),
        )

        // Non-truncated preview (cached fullIntro or AID direct lookup chapter title) -> untouched
        assertEquals(
            "第十二卷 后记",
            org.mewx.wenku8.domain.model.formatCardIntroPreview(
                rawIntro = "第十二卷 后记",
                allowTruncationEllipsis = false,
            ),
        )
        assertEquals(
            "第一段内容 第二段内容",
            org.mewx.wenku8.domain.model.formatCardIntroPreview(
                rawIntro = "　　第一段内容\n　　第二段内容",
                allowTruncationEllipsis = false,
            ),
        )
    }

    @Test
    fun discoveryFeedAndLocalSearch_preferCachedFullIntroOverTruncatedNovellistSnippet() = runTest {
        val richFullIntro = "　　圣玛格诺利亚共和国每天遭受邻国「帝国」无人兵器「军团」的侵略。\n" +
            "　　为了应对其攻势，共和国也成功研发出同型兵器，勉强在没有人员伤亡的情况下击退了敌军威胁。"
        val longFullIntro = "甲".repeat(300)

        database.novelDao().upsertNovels(
            listOf(
                NovelEntity(
                    aid = 2500,
                    title = "86-不存在的战区-",
                    author = "安里アサト",
                    introShort = "圣玛格诺利亚共和国每天遭受邻国「帝国」",
                    fullIntro = richFullIntro,
                    inBookshelf = true,
                ),
                NovelEntity(
                    aid = 2600,
                    title = "超长简介测试作品",
                    author = "测试作者",
                    introShort = "超长简介前二十字",
                    fullIntro = longFullIntro,
                    inBookshelf = true,
                ),
            ),
        )

        val gateway = FakeCatalogGateway().apply {
            listPages[1] = WenkuApiResult.Success(
                ParsedNovelListPage(
                    totalPages = 2,
                    items = listOf(
                        ParsedNovelListItem(
                            aid = 2500,
                            title = "86-不存在的战区-",
                            author = "安里アサト",
                            bookStatus = "连载中",
                            lastUpdate = "2026-11-27",
                            tagsCsv = "科幻 机甲",
                            introShort = "圣玛格诺利亚共和国每天遭受邻国「帝国」",
                        ),
                        ParsedNovelListItem(
                            aid = 2700,
                            title = "未点开过的新书",
                            author = "新作者",
                            bookStatus = "连载中",
                            lastUpdate = "2026-11-27",
                            tagsCsv = "奇幻",
                            introShort = "战国风云儿·织田信长借阴阳道之力统一天下，",
                        ),
                    ),
                ),
            )
            listPages[2] = WenkuApiResult.Success(
                ParsedNovelListPage(
                    totalPages = 2,
                    items = listOf(
                        ParsedNovelListItem(
                            aid = 2600,
                            title = "超长简介测试作品",
                            author = "测试作者",
                            bookStatus = "已完结",
                            lastUpdate = "2026-11-27",
                            tagsCsv = "校园",
                            introShort = "超长简介前二十字",
                        ),
                    ),
                ),
            )
            fullMetaByAid[2500] = ParsedNovelFullMeta(
                aid = 2500,
                title = "86-不存在的战区-",
                author = "安里アサト",
                pressId = "电击文库",
                bookStatus = "连载中",
                lastUpdate = "2026-11-27",
                latestSectionName = "第十三卷 终章",
            )
        }

        val repository = DiscoveryRepository(database = database, apiClient = gateway)
        val sort = Wenku8API.NovelSortedBy.lastUpdate

        // Page 1: cached aid 2500 gets full flattened intro (non-truncated), while uncached aid 2700 keeps truncated snippet.
        repository.loadInitialOrRefreshFeed(sort, Wenku8API.AppLanguage.SC)
        val page1Items = repository.observeFeedState(sort).value.items
        assertEquals(2, page1Items.size)
        assertEquals(
            "圣玛格诺利亚共和国每天遭受邻国「帝国」无人兵器「军团」的侵略。 为了应对其攻势，共和国也成功研发出同型兵器，勉强在没有人员伤亡的情况下击退了敌军威胁。",
            page1Items[0].introShort,
        )
        assertFalse(page1Items[0].isIntroTruncatedPreview)
        assertEquals("战国风云儿·织田信长借阴阳道之力统一天下，", page1Items[1].introShort)
        assertTrue(page1Items[1].isIntroTruncatedPreview)

        // Page 2: very long cached fullIntro is bounded to MAX_CARD_FULL_INTRO_PREVIEW_CHARS.
        repository.loadNextFeedPage(sort, Wenku8API.AppLanguage.SC)
        val page2Items = repository.observeFeedState(sort).value.items
        val longCard = page2Items.first { it.aid == 2600 }
        assertEquals(
            org.mewx.wenku8.domain.model.MAX_CARD_FULL_INTRO_PREVIEW_CHARS,
            longCard.introShort.length,
        )
        assertFalse(longCard.isIntroTruncatedPreview)

        // Subsequent forceRefresh when Room no longer has fullIntro (e.g. shorter novellist payload)
        // must still preserve the richer cached card intro monotonically in memory.
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 2500,
                title = "86-不存在的战区-",
                author = "安里アサト",
                introShort = "圣玛格诺利亚共和国每天遭受邻国「帝国」",
                fullIntro = "",
                inBookshelf = true,
            ),
        )
        repository.loadInitialOrRefreshFeed(sort, Wenku8API.AppLanguage.SC, forceRefresh = true)
        val refreshed2500 = repository.observeFeedState(sort).value.items.first { it.aid == 2500 }
        assertFalse(refreshed2500.isIntroTruncatedPreview)
        assertTrue(refreshed2500.introShort.contains("为了应对其攻势"))

        // Local bookshelf search prefers fullIntro over introShort.
        val localMatches = repository.filterLocalLibraryInstant("超长简介")
        assertEquals(1, localMatches.size)
        assertEquals(
            org.mewx.wenku8.domain.model.MAX_CARD_FULL_INTRO_PREVIEW_CHARS,
            localMatches[0].introShort.length,
        )
        assertFalse(localMatches[0].isIntroTruncatedPreview)

        // Direct AID lookup uses cached fullIntro if available, otherwise non-truncated latestSectionName.
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 2500,
                title = "86-不存在的战区-",
                author = "安里アサト",
                fullIntro = richFullIntro,
                inBookshelf = true,
            ),
        )
        repository.submitOnlineSearch(
            scope = this,
            rawQuery = "2500",
            mode = UnifiedSearchMode.DIRECT_AID,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        testScheduler.runCurrent()
        val aidCard = repository.onlineSearchState.value.results.single()
        assertFalse(aidCard.isIntroTruncatedPreview)
        assertTrue(aidCard.introShort.contains("为了应对其攻势"))
    }

    @Test
    fun onlineSearchViewportHydration_hydratesItemsBeyondInitialTwelveAndReusesNonBookshelfRoomCache() = runTest {
        database.novelDao().upsertNovels(
            listOf(
                NovelEntity(
                    aid = 1001,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    title = "本地书架第一本",
                    author = "书架作者",
                    inBookshelf = true,
                ),
                NovelEntity(
                    aid = 1015,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    title = "已浏览非书架缓存",
                    author = "缓存作者",
                    inBookshelf = false,
                ),
            ),
        )

        val aids = (1001..1030).toList()
        val gateway = FakeCatalogGateway().apply {
            searchResultsByQuery["异世界"] = aids
            for (aid in aids) {
                shortInfoByAid[aid] = ParsedNovelListItem(
                    aid = aid,
                    title = "轻小说标题 #$aid",
                    author = "作者 $aid",
                    bookStatus = "连载中",
                    lastUpdate = "2026-12-01",
                    introShort = "简介 $aid",
                )
            }
        }

        val repository = DiscoveryRepository(database = database, apiClient = gateway)
        repository.submitOnlineSearch(
            scope = this,
            rawQuery = "异世界",
            mode = UnifiedSearchMode.NOVEL_TITLE,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        val afterInitial = repository.onlineSearchState.value
        assertEquals(30, afterInitial.results.size)
        assertTrue(afterInitial.searchSessionId > 0L)
        // Both bookshelf (1001) and non-bookshelf cached Room row (1015) resolved immediately without network.
        assertEquals("本地书架第一本", afterInitial.results.first { it.aid == 1001 }.title)
        assertEquals("已浏览非书架缓存", afterInitial.results.first { it.aid == 1015 }.title)
        assertFalse(1001 in gateway.requestedShortInfoAids)
        assertFalse(1015 in gateway.requestedShortInfoAids)

        // First 12 uncached items (1002..1013) hydrated automatically; later items remain queued for scroll.
        for (aid in 1002..1013) {
            val card = afterInitial.results.first { it.aid == aid }
            assertEquals("轻小说标题 #$aid", card.title)
            assertFalse(card.isHydratingMetadata)
        }
        assertTrue(afterInitial.results.first { it.aid == 1020 }.isHydratingMetadata)

        // Simulate scrolling down through items 14..30 -> every card hydrates cleanly.
        repository.requestSearchResultsHydration(
            scope = this,
            sessionId = afterInitial.searchSessionId,
            prioritizedAids = (1014..1030).toList(),
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        val afterScroll = repository.onlineSearchState.value
        for (card in afterScroll.results) {
            assertFalse("Card ${card.aid} should finish hydrating", card.isHydratingMetadata)
            assertFalse("Card ${card.aid} should not fail hydration", card.metadataHydrationFailed)
            assertFalse("Card ${card.aid} must not keep AID placeholder", card.hasPlaceholderTitle)
        }
        assertEquals("轻小说标题 #1030", afterScroll.results.last().title)
        assertFalse(1001 in gateway.requestedShortInfoAids)
        assertFalse(1015 in gateway.requestedShortInfoAids)
    }

    @Test
    fun onlineSearchHydration_streamsIncrementallyAndPrioritizesLatestViewportOnFastScroll() = runTest {
        val aids = (2001..2024).toList()
        val gates = aids.associateWith { CompletableDeferred<Unit>() }
        val gateway = FakeCatalogGateway().apply {
            searchResultsByQuery["魔法"] = aids
            shortInfoInterceptor = { aid, _ ->
                gates.getValue(aid).await()
                WenkuApiResult.Success(
                    ParsedNovelListItem(
                        aid = aid,
                        title = "魔法作品 #$aid",
                        author = "作者 $aid",
                    ),
                )
            }
        }

        val repository = DiscoveryRepository(database = database, apiClient = gateway)
        repository.submitOnlineSearch(
            scope = this,
            rawQuery = "魔法",
            mode = UnifiedSearchMode.NOVEL_TITLE,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        val sessionId = repository.onlineSearchState.value.searchSessionId
        // Exactly 4 workers are active in-flight initially (2001..2004).
        assertEquals(listOf(2001, 2002, 2003, 2004), gateway.requestedShortInfoAids)

        // User flings straight to the bottom (2020..2024) while 2001..2004 are still in flight.
        repository.requestSearchResultsHydration(
            scope = this,
            sessionId = sessionId,
            prioritizedAids = (2020..2024).toList(),
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        // Complete ONLY 2001 -> must update onlineSearchState immediately (incremental streaming)
        // AND the freed worker must pick up 2020 next (skipping off-screen 2005..2019)!
        gates.getValue(2001).complete(Unit)
        runCurrent()

        assertEquals("魔法作品 #2001", repository.onlineSearchState.value.results.first { it.aid == 2001 }.title)
        assertTrue(repository.onlineSearchState.value.results.first { it.aid == 2002 }.isHydratingMetadata)
        assertEquals(listOf(2001, 2002, 2003, 2004, 2020), gateway.requestedShortInfoAids)

        // Complete the remaining in-flight + bottom viewport items.
        listOf(2002, 2003, 2004, 2020, 2021, 2022, 2023, 2024).forEach { gates.getValue(it).complete(Unit) }
        runCurrent()

        for (aid in 2020..2024) {
            assertEquals("魔法作品 #$aid", repository.onlineSearchState.value.results.first { it.aid == aid }.title)
        }
        // Skipped middle items (2005..2019) were never fetched while off-screen.
        for (aid in 2005..2019) {
            assertFalse("Skipped off-screen aid $aid should not be fetched", aid in gateway.requestedShortInfoAids)
        }
    }

    @Test
    fun onlineSearchHydration_distinguishesRetryableVsTerminalFailureAndSupportsManualRetry() = runTest {
        val gateway = FakeCatalogGateway().apply {
            searchResultsByQuery["重试测试"] = listOf(3001, 3002)
            shortInfoResultByAid[3001] = WenkuApiResult.NetworkError("timeout")
            shortInfoResultByAid[3002] = WenkuApiResult.ParseError("malformed")
        }

        val repository = DiscoveryRepository(database = database, apiClient = gateway)
        repository.submitOnlineSearch(
            scope = this,
            rawQuery = "重试测试",
            mode = UnifiedSearchMode.NOVEL_TITLE,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        val initialFailed = repository.onlineSearchState.value
        val sessionId = initialFailed.searchSessionId
        assertTrue(initialFailed.results.first { it.aid == 3001 }.metadataHydrationFailed)
        assertTrue(initialFailed.results.first { it.aid == 3002 }.metadataHydrationFailed)
        assertEquals(listOf(3001, 3002), gateway.requestedShortInfoAids)

        // Now server recovers for both AIDs.
        gateway.shortInfoResultByAid.clear()
        gateway.shortInfoByAid[3001] = ParsedNovelListItem(aid = 3001, title = "恢复作品 3001", author = "作者A")
        gateway.shortInfoByAid[3002] = ParsedNovelListItem(aid = 3002, title = "恢复作品 3002", author = "作者B")

        // Regular viewport update without retryableAidsToRetry does NOT cause an infinite retry loop.
        repository.requestSearchResultsHydration(
            scope = this,
            sessionId = sessionId,
            prioritizedAids = listOf(3001, 3002),
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()
        assertEquals(2, gateway.requestedShortInfoAids.size)

        // Re-entering viewport flags both in retryableAidsToRetry: ONLY 3001 (transient) auto-retries;
        // 3002 (terminal ParseError) stays settled until manual retry.
        repository.requestSearchResultsHydration(
            scope = this,
            sessionId = sessionId,
            prioritizedAids = listOf(3001, 3002),
            appLanguage = Wenku8API.AppLanguage.SC,
            retryableAidsToRetry = setOf(3001, 3002),
        )
        runCurrent()
        assertEquals("恢复作品 3001", repository.onlineSearchState.value.results.first { it.aid == 3001 }.title)
        assertTrue(repository.onlineSearchState.value.results.first { it.aid == 3002 }.metadataHydrationFailed)
        assertEquals(listOf(3001, 3002, 3001), gateway.requestedShortInfoAids)

        // Explicit manual retry on 3002 overrides terminal marker and recovers cleanly.
        repository.retrySearchCardHydration(
            scope = this,
            sessionId = sessionId,
            aid = 3002,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()
        val card3002 = repository.onlineSearchState.value.results.first { it.aid == 3002 }
        assertEquals("恢复作品 3002", card3002.title)
        assertFalse(card3002.metadataHydrationFailed)
        assertFalse(card3002.isHydratingMetadata)
    }

    @Test
    fun onlineSearchHydration_resumesAfterCancellationIsolatesLanguagesAndProtectsDetailSeed() = runTest {
        val gate4001 = CompletableDeferred<Unit>()
        val gate4002 = CompletableDeferred<Unit>()
        val gateway = FakeCatalogGateway().apply {
            searchResultsByQuery["恢复"] = listOf(4001, 4002)
            shortInfoInterceptor = { aid, lang ->
                when (aid) {
                    4001 -> gate4001.await()
                    4002 -> gate4002.await()
                }
                val suffix = if (lang == Wenku8API.AppLanguage.TC) "繁體" else "简体"
                WenkuApiResult.Success(
                    ParsedNovelListItem(
                        aid = aid,
                        title = "作品 $aid ($suffix)",
                        author = "作者",
                    ),
                )
            }
        }

        val repository = DiscoveryRepository(
            database = database,
            apiClient = gateway,
            monotonicClockMillis = { 10_000L + testScheduler.currentTime },
        )
        val transientUiScope = CoroutineScope(coroutineContext + SupervisorJob())
        repository.submitOnlineSearch(
            scope = transientUiScope,
            rawQuery = "恢复",
            mode = UnifiedSearchMode.NOVEL_TITLE,
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        val sessionId = repository.onlineSearchState.value.searchSessionId
        val placeholder4001 = repository.onlineSearchState.value.results.first { it.aid == 4001 }
        assertTrue(placeholder4001.isHydratingMetadata)

        // Verify tapping an unhydrated placeholder never seeds an "AID #4001" stub row into Room.
        val detailRepo = NovelDetailRepository(
            database = database,
            catalogGateway = gateway,
            novelTocSyncRepository = NovelTocSyncRepository(database),
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        detailRepo.seedFromDiscoveryItemIfNeeded(placeholder4001, Wenku8API.AppLanguage.SC)
        assertNull(database.novelDao().getNovelByAid(4001))

        // Cancel UI scope mid-hydration (simulates leaving UnifiedSearchScreen for NovelDetailScreen).
        transientUiScope.cancel()
        runCurrent()

        // Cards remain marked hydrating (not falsely failed and not stuck in inFlightHydrationAids).
        assertTrue(repository.onlineSearchState.value.results.first { it.aid == 4001 }.isHydratingMetadata)
        assertFalse(repository.onlineSearchState.value.results.first { it.aid == 4001 }.metadataHydrationFailed)

        // Simulate NovelDetailScreen persisting 4001 to Room before user presses Back.
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = 4001,
                contentLang = Wenku8API.AppLanguage.SC.name,
                title = "详情页写入的 4001",
                author = "作者",
                inBookshelf = false,
            ),
        )
        gate4002.complete(Unit)

        // Returning to UnifiedSearchScreen triggers viewport hydration on a new scope:
        // 4001 resolves from Room with zero extra network call; 4002 finishes via network.
        val callsBeforeResume = gateway.requestedShortInfoAids.count { it == 4001 }
        repository.requestSearchResultsHydration(
            scope = this,
            sessionId = sessionId,
            prioritizedAids = listOf(4001, 4002),
            appLanguage = Wenku8API.AppLanguage.SC,
        )
        runCurrent()

        assertEquals("详情页写入的 4001", repository.onlineSearchState.value.results.first { it.aid == 4001 }.title)
        assertEquals("作品 4002 (简体)", repository.onlineSearchState.value.results.first { it.aid == 4002 }.title)
        assertEquals(callsBeforeResume, gateway.requestedShortInfoAids.count { it == 4001 })

        // Verify language isolation in cardCache: switching to TC fetches TC title for 4002.
        repository.resetOnlineSearchSession()
        advanceTimeBy(DiscoveryRepository.ONLINE_SEARCH_COOLDOWN_MILLIS)
        gate4001.complete(Unit)
        repository.submitOnlineSearch(
            scope = this,
            rawQuery = "恢复",
            mode = UnifiedSearchMode.NOVEL_TITLE,
            appLanguage = Wenku8API.AppLanguage.TC,
        )
        runCurrent()
        assertEquals("作品 4002 (繁體)", repository.onlineSearchState.value.results.first { it.aid == 4002 }.title)
    }

    private class FakeCatalogGateway : WenkuCatalogGateway {
        override val isApiConfigured: Boolean = true

        val listPages = mutableMapOf<Int, WenkuApiResult<ParsedNovelListPage>>()
        val searchResultsByQuery = mutableMapOf<String, List<Int>>()
        val shortInfoByAid = mutableMapOf<Int, ParsedNovelListItem>()
        val shortInfoResultByAid = mutableMapOf<Int, WenkuApiResult<ParsedNovelListItem>>()
        var shortInfoInterceptor: (suspend (aid: Int, lang: Wenku8API.AppLanguage) -> WenkuApiResult<ParsedNovelListItem>?)? = null
        val fullMetaByAid = mutableMapOf<Int, ParsedNovelFullMeta>()
        val dispatchedSearchQueries = mutableListOf<String>()
        val requestedShortInfoAids = mutableListOf<Int>()

        override fun resolveCoverUrl(aid: Int): String = "https://img.example.test/$aid.jpg"

        override suspend fun fetchNovelListPage(
            sortedBy: Wenku8API.NovelSortedBy,
            pageNumber: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListPage> {
            return listPages[pageNumber] ?: WenkuApiResult.NetworkError("missing page $pageNumber")
        }

        override suspend fun searchNovelsByField(
            query: String,
            searchField: OnlineSearchField,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<Int>> {
            dispatchedSearchQueries += query
            return WenkuApiResult.Success(searchResultsByQuery[query].orEmpty())
        }

        override suspend fun fetchNovelShortInfo(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelListItem> {
            requestedShortInfoAids += aid
            shortInfoInterceptor?.invoke(aid, appLanguage)?.let { return it }
            shortInfoResultByAid[aid]?.let { return it }
            val item = shortInfoByAid[aid] ?: return WenkuApiResult.NetworkError("missing short info")
            return WenkuApiResult.Success(item)
        }

        override suspend fun fetchNovelFullMeta(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedNovelFullMeta> {
            val meta = fullMetaByAid[aid] ?: return WenkuApiResult.NetworkError("missing meta")
            return WenkuApiResult.Success(meta)
        }

        override suspend fun fetchNovelFullIntro(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<String> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchNovelVolumeToc(
            aid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ) = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchChapterContent(
            aid: Int,
            cid: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<String> = WenkuApiResult.NetworkError("unused")

        override suspend fun fetchCloudBookshelf(
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.NetworkError("unused")
    }
}
