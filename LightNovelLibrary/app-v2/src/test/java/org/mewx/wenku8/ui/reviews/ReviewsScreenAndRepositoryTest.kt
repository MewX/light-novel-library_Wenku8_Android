package org.mewx.wenku8.ui.reviews

import android.content.ContentValues
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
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
import org.mewx.wenku8.api.Wenku8Error
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.remote.api.NativeWenkuParamsFactory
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
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import org.mewx.wenku8.data.repository.AccountAuthGateway
import org.mewx.wenku8.data.repository.ParsedVolumeToc
import org.mewx.wenku8.data.repository.ReviewSubmitOutcome
import org.mewx.wenku8.data.repository.ReviewThreadCardItem
import org.mewx.wenku8.data.repository.ReviewsRepository
import org.mewx.wenku8.data.repository.StoredAccountCredentials
import org.mewx.wenku8.data.repository.UserSessionRepository
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w412dp-h892dp")
class ReviewsScreenAndRepositoryTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: Wenku8Database
    private lateinit var tempAssetRoot: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = java.util.concurrent.Executor { runnable -> runnable.run() }
        database = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        tempAssetRoot = File(context.cacheDir, "review_test_assets_${System.nanoTime()}").apply {
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        database.close()
        tempAssetRoot.deleteRecursively()
    }

    /**
     * Waits until the `LazyColumn`'s committed semantics (`CollectionInfo.rowCount`) exposes at
     * least `targetIndex + 1` items before invoking `performScrollToIndex`, preventing CI timing
     * races where `LazyLayoutSemanticsModifierNode` still reports the prior page's item count.
     */
    private fun waitForListItemCountAndScrollToIndex(targetIndex: Int) {
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            val listNode = composeTestRule
                .onAllNodes(hasScrollToIndexAction())
                .fetchSemanticsNodes()
                .firstOrNull()
            val rowCount = listNode
                ?.config
                ?.getOrNull(SemanticsProperties.CollectionInfo)
                ?.rowCount
                ?: 0
            rowCount > targetIndex
        }
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(targetIndex)
    }

    @Test
    fun xmlParsers_parseReviewListAndReplies_andRejectInterstitialHtml() {
        val listXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="3"/>
              <item rid="9001" posttime="20240518143022" replies="12" replytime="20240519091500">
                <user uid="12345">奇诺旅人</user>
                <content>第一卷读后感：温柔而冷冽的寓言</content>
              </item>
            </metadata>
        """.trimIndent()

        val parsedList = WenkuXmlParsers.parseReviewThreadListPage(listXml)
        assertNotNull(parsedList)
        assertEquals(3, parsedList!!.totalPages)
        assertEquals(1, parsedList.items.size)
        val firstThread = parsedList.items.single()
        assertEquals(9001, firstThread.rid)
        assertEquals(12345, firstThread.uid)
        assertEquals("奇诺旅人", firstThread.userName)
        assertEquals(12, firstThread.replyCount)
        assertEquals("2024-05-18 14:30", firstThread.postTimeFormatted)
        assertEquals("2024-05-19 09:15", firstThread.lastReplyTimeFormatted)
        assertEquals("第一卷读后感：温柔而冷冽的寓言", firstThread.title)

        val replyXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <metadata>
              <page num="2"/>
              <item timestamp="20240518143022">
                <user uid="12345">奇诺旅人</user>
                <content>世界并不美丽，但也因此美丽无比。</content>
              </item>
              <item timestamp="20240518150109">
                <user uid="67890">艾尔梅斯</user>
                <content>非常赞同楼主的解读，尤其是第三章！</content>
              </item>
            </metadata>
        """.trimIndent()

        val parsedReplies = WenkuXmlParsers.parseReviewReplyPage(replyXml)
        assertNotNull(parsedReplies)
        assertEquals(2, parsedReplies!!.totalPages)
        assertEquals(2, parsedReplies.items.size)
        assertEquals("2024-05-18 14:30", parsedReplies.items[0].replyTimeFormatted)
        assertEquals("艾尔梅斯", parsedReplies.items[1].userName)

        val interstitialHtml = "<html><body><h1>Gateway Captive Portal</h1></body></html>"
        assertNull(WenkuXmlParsers.parseReviewThreadListPage(interstitialHtml))
        assertNull(WenkuXmlParsers.parseReviewReplyPage(interstitialHtml))
    }

    @Test
    fun nativeParamsFactory_isStubAndHostJvmSafe() {
        // Must never throw UnsupportedOperationException or UnsatisfiedLinkError on either variant.
        assertEquals(7, NativeWenkuParamsFactory.minReplyTextLength())
        val avatar = NativeWenkuParamsFactory.resolveAvatarUrl(12345)
        assertTrue(avatar.isEmpty() || avatar.contains("12345.jpg"))
        val badWordResult = NativeWenkuParamsFactory.findBadWord("奇诺之旅真好看")
        assertNull(badWordResult)
    }

    @Test
    fun repository_validatesLengthBadWordsCooldown_reauthenticatesOnceOnCode4_andPersistsDraftsSafely() = runTest {
        var fakeClockMs = 50_000L
        val gateway = FakeReviewCatalogGateway()

        // Set up UserSessionRepository with saved cert.wk8 so ServerErrorCode(4) triggers single re-login.
        var loginCallCount = 0
        val fakeTransport = object : WenkuTransport {
            override val isEndpointConfigured: Boolean = true
            override suspend fun postSealedAction(
                rawActionQuery: String,
                isIdempotentReadOnly: Boolean,
            ): org.mewx.wenku8.data.remote.transport.RelayPostResult {
                return when (rawActionQuery) {
                    "action=login" -> {
                        loginCallCount++
                        org.mewx.wenku8.data.remote.transport.RelayPostResult.Success(
                            "1".toByteArray(StandardCharsets.UTF_8),
                        )
                    }
                    "action=userinfo" -> org.mewx.wenku8.data.remote.transport.RelayPostResult.Success(
                        """
                            <metadata>
                              <item name="uname">kino</item>
                              <item name="nickname">奇诺</item>
                              <item name="uid" value="12345"/>
                              <item name="score" value="200"/>
                              <item name="experience" value="500"/>
                              <item name="rank">轻国骑士</item>
                            </metadata>
                        """.trimIndent().toByteArray(StandardCharsets.UTF_8),
                    )
                    else -> org.mewx.wenku8.data.remote.transport.RelayPostResult.NetworkFailure("unknown")
                }
            }

            override suspend fun getBytes(url: String): ByteArray? = null
        }
        val fakeAuthGateway = object : AccountAuthGateway {
            override val isAuthConfigured: Boolean = true
            override val baseUrlOrEmpty: String = "https://relay.example/v2/api"
            override val registerUrlOrEmpty: String = ""
            override fun loginQuery(identifier: String, password: String): String = "action=login"
            override fun logoutQuery(): String? = null
            override fun userInfoQuery(): String = "action=userinfo"
            override fun userSignQuery(): String? = null
            override fun avatarUrlForUid(uid: Int): String = ""
            override fun mapServerErrorCode(rawCode: Int): Wenku8Error.ErrorCode =
                if (rawCode == 1) Wenku8Error.ErrorCode.SYSTEM_1_SUCCEEDED else Wenku8Error.ErrorCode.ERROR_DEFAULT
            override fun decodeCertBlob(rawCertContent: String) =
                StoredAccountCredentials("kino", "secret123")
            override fun encodeCertBlob(identifier: String, password: String): String = "ENC_CERT"
            override fun syncInMemoryCredentials(identifier: String, password: String) = Unit
            override fun clearInMemorySession() = Unit
        }
        File(tempAssetRoot, "saves").apply { mkdirs() }
            .let { File(it, "cert.wk8").writeText("ENC_CERT") }

        val sessionRepository = UserSessionRepository(
            transport = fakeTransport,
            assetRootsProvider = { listOf(tempAssetRoot) },
            authGateway = fakeAuthGateway,
        )
        sessionRepository.initializeSessionOnStartup()
        assertEquals(1, loginCallCount)

        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = sessionRepository,
            monotonicClockMs = { fakeClockMs },
            wallClockMs = { fakeClockMs },
        )

        // 1. FK-safe draft persistence even when NovelEntity(aid = 1306) does not yet exist in `novels`.
        repo.saveOrClearDraft(
            aid = 1306,
            novelTitleHint = "奇诺之旅",
            rid = 9001,
            draftContent = "这是一段自动保存的草稿内容",
        )
        val loadedDraft = repo.loadDraft(aid = 1306, rid = 9001)
        assertNotNull(loadedDraft)
        assertEquals("这是一段自动保存的草稿内容", loadedDraft!!.draftContent)
        assertNotNull(database.novelDao().getNovelByAid(1306))

        // 2. GBK byte-length boundary checks (< 7 bytes rejected; >= 7 bytes accepted) & bad-word rejection.
        assertEquals(0, ReviewsRepository.measureReviewByteLength(""))
        assertEquals(6, ReviewsRepository.measureReviewByteLength("太短了"))
        assertEquals(7, ReviewsRepository.measureReviewByteLength("真好看!"))
        assertEquals(8, ReviewsRepository.measureReviewByteLength("真的好看"))
        assertEquals(6, ReviewsRepository.measureReviewByteLength("abcdef"))
        assertEquals(7, ReviewsRepository.measureReviewByteLength("abcdefg"))

        val shortCjkCheck = repo.evaluateComposer(content = "太短了", requireTitle = false)
        assertFalse(shortCjkCheck.lengthSatisfied)
        assertFalse(shortCjkCheck.canSubmit)

        val shortAsciiCheck = repo.evaluateComposer(content = "abcdef", requireTitle = false)
        assertFalse(shortAsciiCheck.lengthSatisfied)
        assertFalse(shortAsciiCheck.canSubmit)

        val exact7BytesMixedCheck = repo.evaluateComposer(content = "真好看!", requireTitle = false)
        assertTrue(exact7BytesMixedCheck.lengthSatisfied)
        assertTrue(exact7BytesMixedCheck.canSubmit)

        val fourCjkCharsCheck = repo.evaluateComposer(content = "真的好看", requireTitle = false)
        assertTrue(fourCjkCharsCheck.lengthSatisfied)
        assertTrue(fourCjkCharsCheck.canSubmit)

        val exact7BytesAsciiCheck = repo.evaluateComposer(content = "abcdefg", requireTitle = false)
        assertTrue(exact7BytesAsciiCheck.lengthSatisfied)
        assertTrue(exact7BytesAsciiCheck.canSubmit)

        val shortTitleCheck = repo.evaluateComposer(
            title = "太短了",
            content = "真的好看",
            requireTitle = true,
        )
        assertFalse(shortTitleCheck.titleLengthOk)
        assertTrue(shortTitleCheck.contentLengthOk)
        assertFalse(shortTitleCheck.lengthSatisfied)

        val validShortThreadCheck = repo.evaluateComposer(
            title = "不错哦!",
            content = "真的好看",
            requireTitle = true,
        )
        assertTrue(validShortThreadCheck.lengthSatisfied)
        assertTrue(validShortThreadCheck.canSubmit)

        val badWordCheck = repo.evaluateComposer(
            title = "正常书评标题",
            content = "正文包含测试违禁词",
            requireTitle = true,
        )
        assertEquals("测试违禁词", badWordCheck.detectedBadWord)
        assertFalse(badWordCheck.canSubmit)

        // 3. First reply returns ServerErrorCode(4) -> single re-login -> retry succeeds -> clears draft + activates 20s cooldown.
        gateway.replyResponses.addLast(WenkuApiResult.ServerErrorCode(4))
        gateway.replyResponses.addLast(WenkuApiResult.Success(Unit))

        val submitResult = repo.submitReply(
            aid = 1306,
            novelTitleHint = "奇诺之旅",
            rid = 9001,
            content = "真的好看",
        )
        assertEquals(ReviewSubmitOutcome.Success, submitResult)
        assertEquals(2, loginCallCount)
        assertNull(repo.loadDraft(aid = 1306, rid = 9001))
        assertEquals(20, repo.remainingCooldownSeconds(fakeClockMs))

        // 4. Attempting another post 3s or 15s later is blocked by 20s cooldown; after 20s it succeeds.
        fakeClockMs += 3_000L
        val duringEarlyCooldown = repo.submitReply(
            aid = 1306,
            rid = 9001,
            content = "三秒冷却测试",
        )
        assertEquals(ReviewSubmitOutcome.PostLockedOrCooldown(17), duringEarlyCooldown)

        fakeClockMs += 12_000L // 15s elapsed total: still within 20s cooldown.
        val duringLateCooldown = repo.submitNewThread(
            aid = 1306,
            title = "十五秒标题",
            content = "十五秒冷却测试",
        )
        assertEquals(ReviewSubmitOutcome.PostLockedOrCooldown(5), duringLateCooldown)

        fakeClockMs += 5_500L // 20.5s elapsed total: cooldown cleared.
        gateway.replyResponses.addLast(WenkuApiResult.Success(Unit))
        val afterCooldown = repo.submitReply(
            aid = 1306,
            rid = 9001,
            content = "二十秒后回复",
        )
        assertEquals(ReviewSubmitOutcome.Success, afterCooldown)
        assertEquals(20, repo.remainingCooldownSeconds(fakeClockMs))

        // 5. Server code 11 (cooldown/locked) also activates the built-in 20s cooldown.
        fakeClockMs += 21_000L
        gateway.newThreadResponses.addLast(WenkuApiResult.ServerErrorCode(11))
        val serverCooldown = repo.submitNewThread(
            aid = 1306,
            title = "新帖标题测试",
            content = "新帖正文测试",
        )
        assertEquals(ReviewSubmitOutcome.PostLockedOrCooldown(20), serverCooldown)
        assertEquals(20, repo.remainingCooldownSeconds(fakeClockMs))
    }

    @Test
    fun repository_threadListSession_preservesScrollSyncsRepliesAndFlagsNewThreadRefresh() = runTest {
        var fakeClockMs = 50_000L
        val gateway = FakeReviewCatalogGateway()
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            monotonicClockMs = { fakeClockMs },
            wallClockMs = { fakeClockMs },
            ioDispatcher = Dispatchers.Main.immediate,
        )

        val item1 = ReviewThreadCardItem(
            rid = 5001,
            title = "书评一",
            uid = 101,
            userName = "读者甲",
            avatarUrl = "",
            replyCount = 3,
            postTimeFormatted = "2026-11-28 10:00",
            lastReplyTimeFormatted = "2026-11-28 11:00",
        )
        val item2 = ReviewThreadCardItem(
            rid = 5002,
            title = "书评二",
            uid = 102,
            userName = "读者乙",
            avatarUrl = "",
            replyCount = 5,
            postTimeFormatted = "2026-11-28 09:00",
            lastReplyTimeFormatted = "2026-11-28 09:30",
        )

        // 1. Empty / invalid guards are safe no-ops.
        assertNull(repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC))
        repo.saveThreadListSession(0, Wenku8API.AppLanguage.SC, 1, 1, listOf(item1))
        assertNull(repo.threadListSession.value)
        repo.updateThreadListScrollPosition(1306, Wenku8API.AppLanguage.SC, 4, 80)
        repo.markThreadListNeedsRefreshFromTop(0)
        repo.markThreadListNeedsRefreshFromTop(1306)
        repo.updateCachedThreadMetadata(0, 5001, 10)
        repo.updateCachedThreadMetadata(1306, 0, 10)
        repo.updateCachedThreadMetadata(1306, 5001, 10)
        assertNull(repo.threadListSession.value)

        // 2. Save session, enforce (aid, appLanguage) scoping, and record/clamp scroll position.
        repo.saveThreadListSession(
            aid = 1306,
            appLanguage = Wenku8API.AppLanguage.SC,
            currentPage = 2,
            totalPages = 1, // coerced to >= currentPage
            items = listOf(item1, item2),
        )
        val initial = repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!
        assertEquals(2, initial.currentPage)
        assertEquals(2, initial.totalPages)
        assertTrue(initial.hasLoadedOnce)
        assertEquals(0, initial.firstVisibleItemIndex)
        assertEquals(0, initial.firstVisibleItemScrollOffset)
        assertFalse(initial.needsRefreshFromTop)
        assertNull(repo.getThreadListSession(1306, Wenku8API.AppLanguage.TC))
        assertNull(repo.getThreadListSession(9999, Wenku8API.AppLanguage.SC))

        // Scroll updates apply only to matching (aid, appLanguage) and clamp negatives to 0.
        repo.updateThreadListScrollPosition(9999, Wenku8API.AppLanguage.SC, 8, 99)
        repo.updateThreadListScrollPosition(1306, Wenku8API.AppLanguage.TC, 8, 99)
        repo.updateThreadListScrollPosition(1306, Wenku8API.AppLanguage.SC, -3, -20)
        assertEquals(0, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)
        repo.updateThreadListScrollPosition(1306, Wenku8API.AppLanguage.SC, 12, 140)
        // Idempotent duplicate scroll update is a clean no-op.
        repo.updateThreadListScrollPosition(1306, Wenku8API.AppLanguage.SC, 12, 140)
        assertEquals(12, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)
        assertEquals(140, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemScrollOffset)

        // Appending page 3 without resetScrollToTop keeps saved scroll position intact.
        repo.saveThreadListSession(
            aid = 1306,
            appLanguage = Wenku8API.AppLanguage.SC,
            currentPage = 3,
            totalPages = 4,
            items = listOf(item1, item2),
            resetScrollToTop = false,
        )
        assertEquals(12, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)
        assertEquals(140, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemScrollOffset)

        // 3. Submitting a reply updates matching item's replyCount in-place WITHOUT moving it or resetting scroll.
        gateway.replyResponses.addLast(WenkuApiResult.Success(Unit))
        val replyOutcome = repo.submitReply(
            aid = 1306,
            rid = 5002,
            content = "这是一条测试回复内容",
        )
        assertEquals(ReviewSubmitOutcome.Success, replyOutcome)
        val afterReply = repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!
        assertFalse(afterReply.needsRefreshFromTop)
        assertEquals(12, afterReply.firstVisibleItemIndex)
        assertEquals(listOf(5001, 5002), afterReply.items.map { it.rid })
        assertEquals(3, afterReply.items[0].replyCount)
        assertEquals(6, afterReply.items[1].replyCount)

        // Metadata sync is monotonic (never decreases replyCount) and updates lastReplyTimeFormatted in-place.
        repo.updateCachedThreadMetadata(aid = 9999, rid = 5002, replyCount = 99, lastReplyTimeFormatted = "2026-11-30 12:00")
        repo.updateCachedThreadMetadata(aid = 1306, rid = 5002, replyCount = 4, lastReplyTimeFormatted = "   ")
        assertEquals(6, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.items[1].replyCount)
        assertEquals("2026-11-28 09:30", repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.items[1].lastReplyTimeFormatted)
        repo.updateCachedThreadMetadata(aid = 1306, rid = 5002, replyCount = 7, lastReplyTimeFormatted = "2026-11-30 12:34")
        val afterMetaSync = repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!
        assertEquals(7, afterMetaSync.items[1].replyCount)
        assertEquals("2026-11-30 12:34", afterMetaSync.items[1].lastReplyTimeFormatted)
        // Unknown rid or non-matching aid does not alter session.
        repo.updateCachedThreadMetadata(aid = 1306, rid = 99999, replyCount = 10)
        assertEquals(afterMetaSync, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC))

        // 4. Failed new-thread submission does NOT dirty or reset scroll position.
        fakeClockMs += 21_000L
        gateway.newThreadResponses.addLast(WenkuApiResult.NetworkError("timeout"))
        val failedPost = repo.submitNewThread(aid = 1306, title = "新帖失败标题", content = "新帖失败正文内容")
        assertTrue(failedPost is ReviewSubmitOutcome.NetworkOrServerError)
        assertFalse(repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.needsRefreshFromTop)
        assertEquals(12, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)

        // 5. Successful new-thread submission flags needsRefreshFromTop and resets scroll to (0, 0),
        //    blocking stale scroll writes until refreshed page 1 saves.
        gateway.newThreadResponses.addLast(WenkuApiResult.Success(Unit))
        val successPost = repo.submitNewThread(aid = 1306, title = "全新书评标题", content = "全新书评正文内容")
        assertEquals(ReviewSubmitOutcome.Success, successPost)
        val dirtySession = repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!
        assertTrue(dirtySession.needsRefreshFromTop)
        assertEquals(0, dirtySession.firstVisibleItemIndex)
        assertEquals(0, dirtySession.firstVisibleItemScrollOffset)
        // Stale scroll write while dirty must be ignored.
        repo.updateThreadListScrollPosition(1306, Wenku8API.AppLanguage.SC, 12, 140)
        assertEquals(0, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)
        // Mark refresh on another aid does not touch 1306.
        repo.markThreadListNeedsRefreshFromTop(9999)
        // Saving fresh page 1 clears needsRefreshFromTop and keeps scroll at (0, 0).
        repo.saveThreadListSession(
            aid = 1306,
            appLanguage = Wenku8API.AppLanguage.SC,
            currentPage = 1,
            totalPages = 2,
            items = listOf(item1),
            resetScrollToTop = true,
        )
        val refreshed = repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!
        assertFalse(refreshed.needsRefreshFromTop)
        assertEquals(0, refreshed.firstVisibleItemIndex)
        assertEquals(1, refreshed.currentPage)

        // 6. Empty-items session safely handles metadata/reply calls and reset clears everything.
        repo.saveThreadListSession(1306, Wenku8API.AppLanguage.SC, 1, 1, emptyList(), resetScrollToTop = true)
        repo.updateCachedThreadMetadata(1306, 5001, 8)
        fakeClockMs += 21_000L
        gateway.replyResponses.addLast(WenkuApiResult.Success(Unit))
        assertEquals(ReviewSubmitOutcome.Success, repo.submitReply(aid = 1306, rid = 5001, content = "空列表回复测试"))
        repo.resetThreadListSession()
        assertNull(repo.threadListSession.value)
    }

    @Test
    fun composeScreens_renderThreadsQuoteFloorsAutoSaveDraftsAndUpdateStatusChips() = runTest {
        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewThreadItem(
                        rid = 9001,
                        title = "关于奇诺与摩托车艾尔梅斯的对话哲学",
                        uid = 12345,
                        userName = "奇诺旅人",
                        replyCount = 2,
                        postTimeFormatted = "2024-05-18 14:30",
                        lastReplyTimeFormatted = "2024-05-19 09:15",
                    ),
                ),
            )
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 12345,
                        userName = "奇诺旅人",
                        replyTimeFormatted = "2024-05-18 14:30",
                        content = "一楼楼主正文：三天的停留恰到好处。",
                    ),
                    ParsedReviewReplyItem(
                        uid = 67890,
                        userName = "西兹",
                        replyTimeFormatted = "2024-05-18 15:00",
                        content = "二楼回复：陆也是很好的同伴。",
                    ),
                ),
            )
        }

        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )

        var openedThread by androidx.compose.runtime.mutableStateOf<ReviewThreadCardItem?>(null)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val activeThread = openedThread
                if (activeThread == null) {
                    ReviewListScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenThread = { openedThread = it },
                    )
                } else {
                    ReviewThreadScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        thread = activeThread,
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = { openedThread = null },
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("关于奇诺与摩托车艾尔梅斯的对话哲学").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_NEW_THREAD_FAB).assertIsDisplayed()

        // Tap thread card -> verify 1楼 · 楼主 and 2楼 render on ReviewThreadScreen.
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9001").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("1楼 · 楼主").assertIsDisplayed()
        composeTestRule.onNodeWithText("2楼").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).assertIsNotEnabled()

        // Tap `[ 回复 2楼 ]` -> inserts floor quote prefix into composer -> 400ms auto-saves draft!
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_FLOOR_QUOTE_PREFIX}2").performClick()
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT)
            .assertTextContains("回复 2楼 @西兹：", substring = true)

        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT)
            .performTextInput("同意你的看法，这段真的很温暖。")

        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_LENGTH)
            .assertTextContains("✓ ≥ 7 字节")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_BAD_WORD)
            .assertTextContains("✓ 无敏感词")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_COOLDOWN)
            .assertTextContains("✓ 20秒间隔就绪")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).assertIsEnabled()

        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            composeTestRule
                .onAllNodes(androidx.compose.ui.test.hasTestTag(ReviewScreensTestTags.COMPOSER_DRAFT_SAVED_BADGE))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        val savedDraft = repo.loadDraft(aid = 1306, rid = 9001)
        assertNotNull(savedDraft)
        assertTrue(savedDraft!!.draftContent.contains("回复 2楼 @西兹："))
    }

    @Test
    fun reviewListScreen_scrollToBottom_completesNextPageLoadAndClearsProgressIndicator() {
        val page2Started = CompletableDeferred<Unit>()
        val page2Release = CompletableDeferred<WenkuApiResult<ParsedReviewThreadPage>>()

        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 1000 + index,
                title = "第一页书评标题 #$index",
                uid = 10000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2024-05-18 14:30",
                lastReplyTimeFormatted = "2024-05-19 09:15",
            )
        }
        val page2Items = (13..18).map { index ->
            ParsedReviewThreadItem(
                rid = 1000 + index,
                title = "第二页书评标题 #$index",
                uid = 10000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2024-05-20 10:00",
                lastReplyTimeFormatted = "2024-05-20 11:00",
            )
        }

        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPageHandlers[2] = {
                page2Started.complete(Unit)
                page2Release.await()
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewListScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                    onOpenThread = {},
                )
            }
        }

        // Page 1 loads and finishes without triggering page 2 before scrolling.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}1001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                .fetchSemanticsNodes()
                .isEmpty()
        }
        assertEquals(listOf(1), gateway.requestedThreadPages.toList())

        // Scroll to the bottom of page 1 -> page 2 starts loading and top progress indicator appears.
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            page2Started.isCompleted &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }

        // Advance several frames while page 2 is still in flight to confirm recomposition does NOT cancel it.
        repeat(5) {
            composeTestRule.mainClock.advanceTimeByFrame()
        }
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
        assertTrue(
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )

        // Release page 2 response -> top progress indicator clears and page 2 items append cleanly.
        page2Release.complete(
            WenkuApiResult.Success(
                ParsedReviewThreadPage(totalPages = 2, items = page2Items),
            ),
        )

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                .fetchSemanticsNodes()
                .isEmpty()
        }

        waitForListItemCountAndScrollToIndex(17)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}1018"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("第二页书评标题 #18").assertIsDisplayed()
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
    }

    @Test
    fun reviewListScreen_appendPageError_clearsProgressIndicatorAndAllowsManualRetry() {
        val page2Attempts = AtomicInteger(0)
        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 2000 + index,
                title = "首页书评 #$index",
                uid = 20000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2024-05-18 14:30",
                lastReplyTimeFormatted = "2024-05-19 09:15",
            )
        }
        val page2Items = listOf(
            ParsedReviewThreadItem(
                rid = 2013,
                title = "重试后加载的第二页书评",
                uid = 20013,
                userName = "重试读者",
                replyCount = 4,
                postTimeFormatted = "2024-05-20 10:00",
                lastReplyTimeFormatted = "2024-05-20 11:00",
            ),
        )

        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPageHandlers[2] = {
                if (page2Attempts.incrementAndGet() == 1) {
                    WenkuApiResult.NetworkError("simulated_timeout")
                } else {
                    WenkuApiResult.Success(
                        ParsedReviewThreadPage(totalPages = 2, items = page2Items),
                    )
                }
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewListScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                    onOpenThread = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}2001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Scroll to bottom -> page 2 fails once, progress bar clears, error card renders without looping.
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            page2Attempts.get() == 1 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty() &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_APPEND_ERROR))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }
        // Only scroll to index 12 after REVIEW_LIST_APPEND_ERROR has committed to the LazyColumn so
        // the Retry button is fully inside the viewport rather than clipped at the bottom edge.
        waitForListItemCountAndScrollToIndex(12)
        composeTestRule.waitForIdle()
        assertEquals(1, page2Attempts.get())

        // Tap Retry -> page 2 succeeds and renders the new item.
        composeTestRule.onNodeWithText("重试").assertIsDisplayed().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            page2Attempts.get() == 2 &&
                repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)?.items?.size == 13 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_APPEND_ERROR))
                    .fetchSemanticsNodes()
                    .isEmpty() &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        // Explicitly wait for LazyColumn semantics to expose index 12 before scrolling.
        waitForListItemCountAndScrollToIndex(12)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}2013"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("重试后加载的第二页书评").assertIsDisplayed()
        assertEquals(2, page2Attempts.get())
    }

    @Test
    fun reviewThreadScreen_replyOnMultiPageThread_preservesPriorPagesLoadsOverflowAndUpdatesReplyCount() {
        val gateway = FakeReviewCatalogGateway().apply {
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 2,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 1001,
                        userName = "楼主",
                        replyTimeFormatted = "2026-11-27 10:00",
                        content = "一楼楼主正文内容",
                    ),
                    ParsedReviewReplyItem(
                        uid = 1002,
                        userName = "二楼读者",
                        replyTimeFormatted = "2026-11-27 10:05",
                        content = "二楼已有回复内容",
                    ),
                ),
            )
            replyPages[2] = ParsedReviewReplyPage(
                totalPages = 2,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 1003,
                        userName = "三楼读者",
                        replyTimeFormatted = "2026-11-27 10:10",
                        content = "三楼已有回复内容",
                    ),
                ),
            )
            onReplySubmitted = { submittedContent ->
                // Simulate the new reply overflowing page 2 onto a newly created page 3.
                replyPages[2] = ParsedReviewReplyPage(
                    totalPages = 3,
                    items = listOf(
                        ParsedReviewReplyItem(
                            uid = 1003,
                            userName = "三楼读者",
                            replyTimeFormatted = "2026-11-27 10:10",
                            content = "三楼已有回复内容",
                        ),
                    ),
                )
                replyPages[3] = ParsedReviewReplyPage(
                    totalPages = 3,
                    items = listOf(
                        ParsedReviewReplyItem(
                            uid = 1004,
                            userName = "我",
                            replyTimeFormatted = "2026-11-27 10:20",
                            content = submittedContent,
                        ),
                    ),
                )
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        val thread = ReviewThreadCardItem(
            rid = 9002,
            title = "多页书评讨论",
            uid = 1001,
            userName = "楼主",
            avatarUrl = "",
            replyCount = 2,
            postTimeFormatted = "2026-11-27 10:00",
            lastReplyTimeFormatted = "2026-11-27 10:10",
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewThreadScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    thread = thread,
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                )
            }
        }

        // Wait for page 1, then load page 2 via Load More button.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LOAD_MORE_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}3"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(listOf(1, 2), gateway.requestedReplyPages.toList())

        // Submit a new reply -> must NOT re-fetch page 1; must refresh page 2 and auto-fetch new page 3.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT)
            .performTextInput("刚刚发布的最新跨页回复测试")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}4"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("刚刚发布的最新跨页回复测试").assertIsDisplayed()
        composeTestRule.onNodeWithText("4楼").assertIsDisplayed()
        composeTestRule.onNodeWithText("3 回复").assertIsDisplayed()
        assertEquals(listOf(1, 2, 2, 3), gateway.requestedReplyPages.toList())
    }

    @Test
    fun reviewThreadScreen_replyFromPage1OfMultiPageThread_autoCatchesUpToLastPage() {
        val gateway = FakeReviewCatalogGateway().apply {
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 2,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 1001,
                        userName = "楼主",
                        replyTimeFormatted = "2026-11-27 10:00",
                        content = "一楼楼主正文内容",
                    ),
                ),
            )
            onReplySubmitted = { submittedContent ->
                replyPages[2] = ParsedReviewReplyPage(
                    totalPages = 2,
                    items = listOf(
                        ParsedReviewReplyItem(
                            uid = 1002,
                            userName = "二楼读者",
                            replyTimeFormatted = "2026-11-27 10:15",
                            content = "二楼旧回复内容",
                        ),
                        ParsedReviewReplyItem(
                            uid = 1003,
                            userName = "我",
                            replyTimeFormatted = "2026-11-27 10:20",
                            content = submittedContent,
                        ),
                    ),
                )
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        val thread = ReviewThreadCardItem(
            rid = 9003,
            title = "首页直接回复多页帖",
            uid = 1001,
            userName = "楼主",
            avatarUrl = "",
            replyCount = 1,
            postTimeFormatted = "2026-11-27 10:00",
            lastReplyTimeFormatted = "2026-11-27 10:15",
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewThreadScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    thread = thread,
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // User replies directly while still viewing page 1 of a 2-page thread -> page 2 loads automatically.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT)
            .performTextInput("首页直接发表的测试回复内容")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}3"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("首页直接发表的测试回复内容").assertIsDisplayed()
        composeTestRule.onNodeWithText("2 回复").assertIsDisplayed()
        assertEquals(listOf(1, 2), gateway.requestedReplyPages.toList())
    }

    @Test
    fun reviewThreadScreen_replyOnVeryLongThread_boundsAutoFetchRequests() {
        val gateway = FakeReviewCatalogGateway().apply {
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 12,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 1001,
                        userName = "楼主",
                        replyTimeFormatted = "2026-11-27 10:00",
                        content = "超长讨论帖一楼内容",
                    ),
                ),
            )
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        val thread = ReviewThreadCardItem(
            rid = 9004,
            title = "十二页超长书评贴",
            uid = 1001,
            userName = "楼主",
            avatarUrl = "",
            replyCount = 115,
            postTimeFormatted = "2026-11-27 10:00",
            lastReplyTimeFormatted = "2026-11-27 10:15",
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewThreadScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    thread = thread,
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT)
            .performTextInput("超长贴回复测试不应该刷爆请求")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            gateway.requestedReplyPages.size >= 2 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_THREAD_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        composeTestRule.onNodeWithText("116 回复").assertIsDisplayed()
        assertEquals(listOf(1, 1), gateway.requestedReplyPages.toList())
    }

    @Test
    fun reviewThreadScreen_fourCjkCharsPass7ByteLimitAndActivate20sCooldownChip() {
        var fakeClockMs = 100_000L
        val gateway = FakeReviewCatalogGateway().apply {
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 1001,
                        userName = "楼主",
                        replyTimeFormatted = "2026-11-27 10:00",
                        content = "一楼楼主正文内容",
                    ),
                ),
            )
            onReplySubmitted = { submittedContent ->
                replyPages[1] = ParsedReviewReplyPage(
                    totalPages = 1,
                    items = listOf(
                        ParsedReviewReplyItem(
                            uid = 1001,
                            userName = "楼主",
                            replyTimeFormatted = "2026-11-27 10:00",
                            content = "一楼楼主正文内容",
                        ),
                        ParsedReviewReplyItem(
                            uid = 1002,
                            userName = "我",
                            replyTimeFormatted = "2026-11-27 10:01",
                            content = submittedContent,
                        ),
                    ),
                )
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            monotonicClockMs = { fakeClockMs },
            wallClockMs = { fakeClockMs },
            ioDispatcher = Dispatchers.Main.immediate,
        )
        val thread = ReviewThreadCardItem(
            rid = 9005,
            title = "字节限制与冷却测试",
            uid = 1001,
            userName = "楼主",
            avatarUrl = "",
            replyCount = 0,
            postTimeFormatted = "2026-11-27 10:00",
            lastReplyTimeFormatted = "2026-11-27 10:00",
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewThreadScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    thread = thread,
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // 3 CJK chars = 6 GBK bytes -> still pending & button disabled.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT).performTextInput("真好看")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_LENGTH)
            .assertTextContains("需 ≥ 7 字节")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).assertIsNotEnabled()

        // Adding 1 ASCII char ('!') -> 7 GBK bytes -> length chip green & button enabled!
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT).performTextInput("!")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_LENGTH)
            .assertTextContains("✓ ≥ 7 字节")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_COOLDOWN)
            .assertTextContains("✓ 20秒间隔就绪")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).assertIsEnabled()

        // Submit -> activates 20s cooldown chip & disables submit even after typing another valid reply.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}2"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithText("真好看!").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_COOLDOWN)
            .assertTextContains("发送间隔 20s")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT).performTextInput("真的好看")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).assertIsNotEnabled()

        // Advance fake clock past 20s and let the 250ms ticker observe expiry -> ready again!
        fakeClockMs += 20_500L
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.COMPOSER_CHIP_COOLDOWN)
            .assertTextContains("✓ 20秒间隔就绪")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).assertIsEnabled()
    }

    @Test
    fun reviewListScreen_returnFromThreadDetail_preservesMultiPageScrollPositionWithoutRefetching() {
        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 3000 + index,
                title = "第一页书评 #$index",
                uid = 30000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-28 10:00",
                lastReplyTimeFormatted = "2026-11-28 11:00",
            )
        }
        val page2Items = (13..24).map { index ->
            ParsedReviewThreadItem(
                rid = 3000 + index,
                title = "第二页书评 #$index",
                uid = 30000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-27 10:00",
                lastReplyTimeFormatted = "2026-11-27 11:00",
            )
        }
        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPages[2] = ParsedReviewThreadPage(totalPages = 2, items = page2Items)
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 30018,
                        userName = "读者18",
                        replyTimeFormatted = "2026-11-27 10:00",
                        content = "第十八条书评一楼正文",
                    ),
                ),
            )
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        var openedThread by androidx.compose.runtime.mutableStateOf<ReviewThreadCardItem?>(null)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val activeThread = openedThread
                if (activeThread == null) {
                    ReviewListScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenThread = { openedThread = it },
                    )
                } else {
                    ReviewThreadScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        thread = activeThread,
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = { openedThread = null },
                    )
                }
            }
        }

        // Load page 1, trigger page 2 pagination, then scroll to item #18 (index 17).
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}3001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            gateway.requestedThreadPages.size >= 2 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        waitForListItemCountAndScrollToIndex(17)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}3018")
            .assertIsDisplayed()
            .performClick()

        // Verify detail screen renders, then exit back to the review list.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).performClick()
        composeTestRule.waitForIdle()

        // Must NOT re-fetch page 1; must restore directly to item #18 without jumping to top.
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}3018")
            .assertIsDisplayed()
        assertTrue(
            "Top item #1 should remain scrolled off-screen after returning from thread detail",
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}3001"))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
        assertTrue(
            repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex >= 14,
        )
    }

    @Test
    fun reviewListScreen_replyInThreadDetailThenExit_preservesScrollPositionAndSyncsMetadataInPlace() {
        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 4000 + index,
                title = "回复联动页一 #$index",
                uid = 40000 + index,
                userName = "读者$index",
                replyCount = 1,
                postTimeFormatted = "2026-11-28 10:00",
                lastReplyTimeFormatted = "2026-11-28 10:00",
            )
        }
        val page2Items = (13..24).map { index ->
            ParsedReviewThreadItem(
                rid = 4000 + index,
                title = "回复联动页二 #$index",
                uid = 40000 + index,
                userName = "读者$index",
                replyCount = if (index == 18) 2 else 1,
                postTimeFormatted = "2026-11-27 09:00",
                lastReplyTimeFormatted = "2026-11-27 09:30",
            )
        }
        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPages[2] = ParsedReviewThreadPage(totalPages = 2, items = page2Items)
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(40018, "读者18", "2026-11-27 09:00", "一楼正文"),
                    ParsedReviewReplyItem(40019, "二楼", "2026-11-27 09:15", "二楼回复"),
                    ParsedReviewReplyItem(40020, "三楼", "2026-11-27 09:30", "三楼回复"),
                ),
            )
            onReplySubmitted = { submitted ->
                replyPages[1] = ParsedReviewReplyPage(
                    totalPages = 1,
                    items = replyPages[1]!!.items + ParsedReviewReplyItem(
                        uid = 40099,
                        userName = "我",
                        replyTimeFormatted = "2026-11-30 22:15",
                        content = submitted,
                    ),
                )
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        var openedThread by androidx.compose.runtime.mutableStateOf<ReviewThreadCardItem?>(null)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val activeThread = openedThread
                if (activeThread == null) {
                    ReviewListScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenThread = { openedThread = it },
                    )
                } else {
                    ReviewThreadScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        thread = activeThread,
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = { openedThread = null },
                    )
                }
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}4001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            gateway.requestedThreadPages.size >= 2 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        waitForListItemCountAndScrollToIndex(17)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}4018")
            .performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}3"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_INPUT)
            .performTextInput("同意楼主的深度书评分析")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_REPLY_SUBMIT_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}4"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Return to list: must keep scroll at item #18 AND update card #4018 in-place to 3 replies.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}4018")
            .assertIsDisplayed()
            .assertTextContains("3 回复", substring = true)
            .assertTextContains("2026-11-30 22:15", substring = true)
        assertTrue(
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}4001"))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    fun reviewListScreen_dismissNewThreadSheetWithoutPosting_preservesScrollPositionAndSkipsRefresh() {
        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 5000 + index,
                title = "取消发帖测试页一 #$index",
                uid = 50000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-28 10:00",
                lastReplyTimeFormatted = "2026-11-28 11:00",
            )
        }
        val page2Items = (13..24).map { index ->
            ParsedReviewThreadItem(
                rid = 5000 + index,
                title = "取消发帖测试页二 #$index",
                uid = 50000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-27 10:00",
                lastReplyTimeFormatted = "2026-11-27 11:00",
            )
        }
        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPages[2] = ParsedReviewThreadPage(totalPages = 2, items = page2Items)
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewListScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                    onOpenThread = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}5001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            gateway.requestedThreadPages.size >= 2 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        waitForListItemCountAndScrollToIndex(17)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}5018")
            .assertIsDisplayed()

        // Open new-thread composer sheet, type partial text, then dismiss without publishing.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_NEW_THREAD_FAB).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.NEW_THREAD_BOTTOM_SHEET))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_TITLE_INPUT)
            .performTextInput("临时草稿标题")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_BOTTOM_SHEET)
            .performTouchInput { swipeDown() }
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.NEW_THREAD_BOTTOM_SHEET))
                .fetchSemanticsNodes()
                .isEmpty()
        }

        // Must NOT refresh or jump back to top when exiting the new-thread composer without posting.
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}5018")
            .assertIsDisplayed()
        assertTrue(
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}5001"))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    fun reviewListScreen_publishNewThreadAndReturnFromNewThread_refreshesToTopThenPreservesTop() {
        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 6000 + index,
                title = "旧书评页一 #$index",
                uid = 60000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-28 10:00",
                lastReplyTimeFormatted = "2026-11-28 11:00",
            )
        }
        val page2Items = (13..24).map { index ->
            ParsedReviewThreadItem(
                rid = 6000 + index,
                title = "旧书评页二 #$index",
                uid = 60000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-27 10:00",
                lastReplyTimeFormatted = "2026-11-27 11:00",
            )
        }
        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPages[2] = ParsedReviewThreadPage(totalPages = 2, items = page2Items)
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(
                        uid = 69999,
                        userName = "我",
                        replyTimeFormatted = "2026-11-30 22:20",
                        content = "刚刚发表的全新书评正文内容",
                    ),
                ),
            )
            onNewThreadSubmitted = { title, _ ->
                val newItem = ParsedReviewThreadItem(
                    rid = 9999,
                    title = title,
                    uid = 69999,
                    userName = "我",
                    replyCount = 0,
                    postTimeFormatted = "2026-11-30 22:20",
                    lastReplyTimeFormatted = "2026-11-30 22:20",
                )
                threadPages[1] = ParsedReviewThreadPage(
                    totalPages = 2,
                    items = listOf(newItem) + page1Items.dropLast(1),
                )
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        var openedThread by androidx.compose.runtime.mutableStateOf<ReviewThreadCardItem?>(null)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val activeThread = openedThread
                if (activeThread == null) {
                    ReviewListScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenThread = { openedThread = it },
                    )
                } else {
                    ReviewThreadScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        thread = activeThread,
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = { openedThread = null },
                    )
                }
            }
        }

        // Scroll down to page 2 item #18 first.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}6001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            gateway.requestedThreadPages.size >= 2 &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOADING_INDICATOR))
                    .fetchSemanticsNodes()
                    .isEmpty()
        }
        waitForListItemCountAndScrollToIndex(17)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}6018")
            .assertIsDisplayed()

        // Publish a brand-new thread -> must force-refresh page 1 AND scroll back to top (index 0).
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_NEW_THREAD_FAB).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.NEW_THREAD_BOTTOM_SHEET))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_TITLE_INPUT)
            .performTextInput("刚发表的全新书评标题")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_CONTENT_INPUT)
            .performTextInput("刚刚发表的全新书评正文内容")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_SUBMIT_BUTTON).performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9999"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(listOf(1, 2, 1), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9999")
            .assertIsDisplayed()
        assertEquals(0, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)

        // Tap the brand-new thread at top -> exit back to list -> stays at top WITHOUT re-fetching.
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9999")
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(1, 2, 1), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9999")
            .assertIsDisplayed()
    }

    @Test
    fun reviewListScreen_interruptedPostPublishRefreshAndTopBarRefresh_scrollToTopShowingPrependedItem() {
        val page1Items = (1..12).map { index ->
            ParsedReviewThreadItem(
                rid = 7000 + index,
                title = "原有书评 #$index",
                uid = 70000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-28 10:00",
                lastReplyTimeFormatted = "2026-11-28 11:00",
            )
        }
        var page1FetchCount = 0
        val secondPage1Started = CompletableDeferred<Unit>()
        val secondPage1Gate = CompletableDeferred<WenkuApiResult<ParsedReviewThreadPage>>()

        val gateway = FakeReviewCatalogGateway().apply {
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(70008, "读者8", "2026-11-28 10:00", "原有书评 #8 正文"),
                ),
            )
            threadPageHandlers[1] = {
                page1FetchCount++
                when (page1FetchCount) {
                    1 -> WenkuApiResult.Success(ParsedReviewThreadPage(totalPages = 1, items = page1Items))
                    2 -> {
                        secondPage1Started.complete(Unit)
                        secondPage1Gate.await()
                    }
                    3 -> WenkuApiResult.Success(
                        ParsedReviewThreadPage(
                            totalPages = 1,
                            items = listOf(
                                ParsedReviewThreadItem(
                                    rid = 8888,
                                    title = "打断后补拉的新书评",
                                    uid = 79999,
                                    userName = "我",
                                    replyCount = 0,
                                    postTimeFormatted = "2026-11-30 22:25",
                                    lastReplyTimeFormatted = "2026-11-30 22:25",
                                ),
                            ) + page1Items,
                        ),
                    )
                    else -> WenkuApiResult.Success(
                        ParsedReviewThreadPage(
                            totalPages = 1,
                            items = listOf(
                                ParsedReviewThreadItem(
                                    rid = 8889,
                                    title = "顶栏刷新顶入的新书评",
                                    uid = 79998,
                                    userName = "路人",
                                    replyCount = 0,
                                    postTimeFormatted = "2026-11-30 22:30",
                                    lastReplyTimeFormatted = "2026-11-30 22:30",
                                ),
                            ) + page1Items,
                        ),
                    )
                }
            }
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        var openedThread by androidx.compose.runtime.mutableStateOf<ReviewThreadCardItem?>(null)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val activeThread = openedThread
                if (activeThread == null) {
                    ReviewListScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenThread = { openedThread = it },
                    )
                } else {
                    ReviewThreadScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        thread = activeThread,
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = { openedThread = null },
                    )
                }
            }
        }

        // Initial load -> scroll down to item #8.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}7001"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(7)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}7008")
            .assertIsDisplayed()

        // Publish a new thread, wait until post-publish refresh #2 starts, then immediately tap item #8
        // to interrupt refresh #2 before it finishes.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_NEW_THREAD_FAB).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.NEW_THREAD_BOTTOM_SHEET))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_TITLE_INPUT)
            .performTextInput("打断后补拉的新书评")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_CONTENT_INPUT)
            .performTextInput("打断测试正文内容满足字节")
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.NEW_THREAD_SUBMIT_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) { secondPage1Started.isCompleted }

        // User opens item #8 before refresh #2 completes -> cancels refresh #2 while dirty flag remains true.
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}7008")
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Return to list -> dirty flag triggers catch-up refresh #3 and scrolls to index 0 showing rid=8888.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8888"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8888")
            .assertIsDisplayed()
        assertFalse(repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.needsRefreshFromTop)

        // While already at index 0 (key = 8888), tap TopAppBar Refresh -> prepended rid=8889 must be visible at index 0
        // and NOT pushed above the viewport by LazyColumn key anchoring!
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_REFRESH_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8889"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}8889")
            .assertIsDisplayed()
        assertEquals(0, repo.getThreadListSession(1306, Wenku8API.AppLanguage.SC)!!.firstVisibleItemIndex)
    }

    @Test
    fun evaluateReviewListPagination_guardsPrefetchBoundsAutoFillAndFallsBackToManualLoadMore() {
        val idle = ReviewListPaginationDecision(
            shouldAutoAppendNextPage = false,
            shouldShowManualLoadMore = false,
        )
        val autoAppend = ReviewListPaginationDecision(
            shouldAutoAppendNextPage = true,
            shouldShowManualLoadMore = false,
        )
        val manualLoadMore = ReviewListPaginationDecision(
            shouldAutoAppendNextPage = false,
            shouldShowManualLoadMore = true,
        )

        // 1. Preconditions / loading / error / terminal-page / pre-measure guards always suppress actions.
        assertEquals(idle, evaluateReviewListPagination(0, 1, 3, false, false, false, false, true, 0, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 1, 3, false, false, false, true, true, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 1, 3, true, false, false, false, true, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 1, 3, false, true, false, false, true, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 1, 3, false, false, true, false, true, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 3, 3, false, false, false, false, true, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 0, 3, false, false, false, false, true, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 1, 3, false, false, false, false, false, 9, true, false, false))
        assertEquals(idle, evaluateReviewListPagination(10, 1, 3, false, false, false, false, true, -1, true, false, false))

        // 2. Actively scrolled away from top (`canScrollBackward = true`): standard `-3` infinite prefetch.
        assertEquals(idle, evaluateReviewListPagination(10, 1, 5, false, false, false, false, true, 6, false, true, true))
        assertEquals(autoAppend, evaluateReviewListPagination(10, 1, 5, false, false, false, false, true, 7, false, true, true))
        assertEquals(autoAppend, evaluateReviewListPagination(20, 2, 5, false, false, false, false, true, 18, false, true, false))

        // 3. Resting at top (`canScrollBackward = false`):
        //    - Overflowing / scrollable page 1 must NOT eagerly prefetch page 2 even if `lastVisible >= size - 3`.
        assertEquals(idle, evaluateReviewListPagination(10, 1, 5, false, false, false, false, true, 8, false, false, true))
        //    - Unfilled viewport on page 1 auto-fills page 2 (via either `allThreadsFitInViewport` or `!canScrollForward`).
        assertEquals(autoAppend, evaluateReviewListPagination(10, 1, 5, false, false, false, false, true, 9, true, false, true))
        assertEquals(autoAppend, evaluateReviewListPagination(10, 1, 5, false, false, false, false, true, 9, false, false, false))
        //    - Once past MAX_INITIAL_VIEWPORT_AUTO_FILL_PAGES while still unfilled, stops auto-fill & shows manual button.
        assertEquals(
            manualLoadMore,
            evaluateReviewListPagination(
                itemCount = 6,
                currentPage = MAX_INITIAL_VIEWPORT_AUTO_FILL_PAGES + 1,
                totalPages = 5,
                isInitialOrRefreshLoading = false,
                isLoadingNextPage = false,
                hasError = false,
                pendingScrollToTop = false,
                hasMeasuredAllItems = true,
                lastVisibleThreadIndex = 5,
                allThreadsFitInViewport = true,
                canScrollBackward = false,
                canScrollForward = false,
            ),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w900dp-h1600dp")
    fun reviewListScreen_tallScreenSparsePages_capsAutoFillAtTwoPagesShowsLoadMoreAndPreservesOnDetailExit() {
        fun sparsePage(page: Int): ParsedReviewThreadPage = ParsedReviewThreadPage(
            totalPages = 4,
            items = (1..3).map { offset ->
                val seq = (page - 1) * 3 + offset
                ParsedReviewThreadItem(
                    rid = 9100 + seq,
                    title = "大屏稀疏书评 #$seq",
                    uid = 91000 + seq,
                    userName = "读者$seq",
                    replyCount = seq,
                    postTimeFormatted = "2026-11-28 10:00",
                    lastReplyTimeFormatted = "2026-11-28 11:00",
                )
            },
        )
        val gateway = FakeReviewCatalogGateway().apply {
            for (page in 1..4) {
                threadPages[page] = sparsePage(page)
            }
            replyPages[1] = ParsedReviewReplyPage(
                totalPages = 1,
                items = listOf(
                    ParsedReviewReplyItem(91005, "读者5", "2026-11-28 10:00", "大屏稀疏书评 #5 正文"),
                ),
            )
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )
        var openedThread by androidx.compose.runtime.mutableStateOf<ReviewThreadCardItem?>(null)

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                val activeThread = openedThread
                if (activeThread == null) {
                    ReviewListScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = {},
                        onOpenThread = { openedThread = it },
                    )
                } else {
                    ReviewThreadScreen(
                        aid = 1306,
                        novelTitle = "奇诺之旅",
                        thread = activeThread,
                        reviewsRepository = repo,
                        appLanguage = Wenku8API.AppLanguage.SC,
                        onNavigateBack = { openedThread = null },
                    )
                }
            }
        }

        // Tall 1600dp tablet with sparse 3-item pages: auto-fills page 2, then STOPS (no cascade to page 3/4)
        // and surfaces the explicit `[ 加载更多 ]` footer button without oscillation.
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9106"))
                .fetchSemanticsNodes()
                .isNotEmpty() &&
                composeTestRule
                    .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }
        repeat(5) { composeTestRule.mainClock.advanceTimeByFrame() }
        composeTestRule.waitForIdle()
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON).assertIsDisplayed()

        // Enter page-2 thread detail and return -> must keep pages 1..2 WITHOUT triggering page 3 or refetching.
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9105").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_FLOOR_CARD_PREFIX}1"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_THREAD_BACK_BUTTON).performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
        composeTestRule.onNodeWithTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9105").assertIsDisplayed()
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON).assertIsDisplayed()

        // Tapping `[ 加载更多 ]` loads page 3, then page 4, and hides the button once totalPages is reached.
        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9109"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertEquals(listOf(1, 2, 3), gateway.requestedThreadPages.toList())

        composeTestRule.onNodeWithTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON).performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9112"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.waitForIdle()
        assertEquals(listOf(1, 2, 3, 4), gateway.requestedThreadPages.toList())
        assertTrue(
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON))
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w412dp-h960dp")
    fun reviewListScreen_tallPhoneFilledPage1_doesNotEagerlyPrefetchPage2BeforeUserScrolls() {
        val page1Items = (1..10).map { index ->
            ParsedReviewThreadItem(
                rid = 9200 + index,
                title = "高屏十条书评页一 #$index",
                uid = 92000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-28 10:00",
                lastReplyTimeFormatted = "2026-11-28 11:00",
            )
        }
        val page2Items = (11..20).map { index ->
            ParsedReviewThreadItem(
                rid = 9200 + index,
                title = "高屏十条书评页二 #$index",
                uid = 92000 + index,
                userName = "读者$index",
                replyCount = index,
                postTimeFormatted = "2026-11-27 10:00",
                lastReplyTimeFormatted = "2026-11-27 11:00",
            )
        }
        val gateway = FakeReviewCatalogGateway().apply {
            threadPages[1] = ParsedReviewThreadPage(totalPages = 2, items = page1Items)
            threadPages[2] = ParsedReviewThreadPage(totalPages = 2, items = page2Items)
        }
        val repo = ReviewsRepository(
            database = database,
            catalogGateway = gateway,
            userSessionRepository = null,
            ioDispatcher = Dispatchers.Main.immediate,
        )

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReviewListScreen(
                    aid = 1306,
                    novelTitle = "奇诺之旅",
                    reviewsRepository = repo,
                    appLanguage = Wenku8API.AppLanguage.SC,
                    onNavigateBack = {},
                    onOpenThread = {},
                )
            }
        }

        // Wait for page 1 on a tall 960dp phone (10 items overflow the viewport even though lastVisible >= 7):
        // must NOT eagerly fetch page 2 while untouched at top!
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9201"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        repeat(5) { composeTestRule.mainClock.advanceTimeByFrame() }
        composeTestRule.waitForIdle()
        assertEquals(listOf(1), gateway.requestedThreadPages.toList())
        assertTrue(
            composeTestRule
                .onAllNodes(hasTestTag(ReviewScreensTestTags.REVIEW_LIST_LOAD_MORE_BUTTON))
                .fetchSemanticsNodes()
                .isEmpty(),
        )

        // Once the user scrolls down (`canScrollBackward == true`), page 2 loads automatically.
        composeTestRule.onNode(hasScrollToIndexAction()).performScrollToIndex(9)
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            gateway.requestedThreadPages.size >= 2 &&
                composeTestRule
                    .onAllNodes(hasTestTag("${ReviewScreensTestTags.REVIEW_THREAD_CARD_PREFIX}9211"))
                    .fetchSemanticsNodes()
                    .isNotEmpty()
        }
        assertEquals(listOf(1, 2), gateway.requestedThreadPages.toList())
    }

    private class FakeReviewCatalogGateway : WenkuCatalogGateway {
        override val isApiConfigured: Boolean = true
        override val minReplyTextLength: Int = 7

        val threadPages = mutableMapOf<Int, ParsedReviewThreadPage>()
        val threadPageHandlers = mutableMapOf<Int, suspend () -> WenkuApiResult<ParsedReviewThreadPage>>()
        val requestedThreadPages = CopyOnWriteArrayList<Int>()
        val replyPages = mutableMapOf<Int, ParsedReviewReplyPage>()
        val requestedReplyPages = CopyOnWriteArrayList<Int>()
        var onReplySubmitted: ((String) -> Unit)? = null
        var onNewThreadSubmitted: ((title: String, content: String) -> Unit)? = null
        val replyResponses = ArrayDeque<WenkuApiResult<Unit>>()
        val newThreadResponses = ArrayDeque<WenkuApiResult<Unit>>()

        override fun resolveCoverUrl(aid: Int): String = "https://img.wenku8.com/$aid.jpg"
        override fun resolveAvatarUrl(uid: Int): String =
            if (uid > 0) "https://avatar.wenku8.com/${uid / 1000}/$uid.jpg" else ""

        override fun findBadWord(text: String): String? =
            if (text.contains("测试违禁词")) "测试违禁词" else null

        override suspend fun fetchReviewThreadListPage(
            aid: Int,
            pageNumber: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedReviewThreadPage> {
            requestedThreadPages.add(pageNumber)
            threadPageHandlers[pageNumber]?.let { return it() }
            val page = threadPages[pageNumber] ?: ParsedReviewThreadPage(totalPages = 1, items = emptyList())
            return WenkuApiResult.Success(page)
        }

        override suspend fun fetchReviewReplyPage(
            rid: Int,
            pageNumber: Int,
            appLanguage: Wenku8API.AppLanguage,
        ): WenkuApiResult<ParsedReviewReplyPage> {
            requestedReplyPages.add(pageNumber)
            val page = replyPages[pageNumber] ?: ParsedReviewReplyPage(totalPages = 1, items = emptyList())
            return WenkuApiResult.Success(page)
        }

        override suspend fun postNewReviewThread(
            aid: Int,
            title: String,
            content: String,
        ): WenkuApiResult<Unit> {
            val result = if (newThreadResponses.isNotEmpty()) newThreadResponses.removeFirst() else WenkuApiResult.Success(Unit)
            if (result is WenkuApiResult.Success) {
                onNewThreadSubmitted?.invoke(title, content)
            }
            return result
        }

        override suspend fun postReviewReply(
            rid: Int,
            content: String,
        ): WenkuApiResult<Unit> {
            val result = if (replyResponses.isNotEmpty()) replyResponses.removeFirst() else WenkuApiResult.Success(Unit)
            if (result is WenkuApiResult.Success) {
                onReplySubmitted?.invoke(content)
            }
            return result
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
