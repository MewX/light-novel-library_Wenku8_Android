package org.mewx.wenku8.ui.profile

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.BookmarkNoteEntity
import org.mewx.wenku8.data.local.db.entity.ChapterEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.local.db.entity.ReadingSessionEntity
import org.mewx.wenku8.data.local.db.entity.VolumeEntity
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.navigation.Wenku8DeepLinks
import org.mewx.wenku8.ui.theme.Wenku8ExpressiveTheme
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.mewx.wenku8.widget.ContinueReadingAppWidgetProvider
import org.mewx.wenku8.widget.ContinueReadingWidgetLayoutMode
import org.mewx.wenku8.widget.ContinueReadingWidgetSnapshot
import org.mewx.wenku8.widget.buildContinueReadingRemoteViews
import org.mewx.wenku8.widget.buildWidgetLaunchIntent
import org.mewx.wenku8.widget.computeDynamicMultiRowCoverWidthDp
import org.mewx.wenku8.widget.computeDynamicSingleCoverWidthDp
import org.mewx.wenku8.widget.decodeWidgetCoverBitmap
import org.mewx.wenku8.widget.parseWidgetReaderLaunchRequest
import org.mewx.wenku8.widget.resolveContinueReadingWidgetBooks
import org.mewx.wenku8.widget.resolveContinueReadingWidgetSnapshot
import org.mewx.wenku8.widget.resolveWidgetRenderSpec
import org.mewx.wenku8.widget.runBoundedAsyncBroadcast
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp")
class ReadingFootprintAndWidgetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: Wenku8Database

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val directExecutor = java.util.concurrent.Executor { runnable -> runnable.run() }
        database = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
    }

    @After
    fun tearDown() {
        runCatching { composeTestRule.waitForIdle() }
        database.close()
    }

    @Test
    fun streakAndHeatmapMath_keepsYesterdayStreakAlive_andQuantizes16WeekGrid() {
        // Pick a Wednesday (`2026-11-18`) so trailing Thu..Sun cells in week 15 are future days!
        val wednesday = LocalDate.of(2026, 11, 18)
        val todayDay = wednesday.toEpochDay()

        val sessions = listOf(
            // Older 5-day historical streak 30 days ago
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 34, durationSeconds = 600, charactersRead = 3_000),
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 33, durationSeconds = 950, charactersRead = 5_500),
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 32, durationSeconds = 1_900, charactersRead = 13_000),
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 31, durationSeconds = 3_700, charactersRead = 25_000),
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 30, durationSeconds = 1_200, charactersRead = 7_000),
            // Current 3-day streak ending YESTERDAY (today has 0s so far — streak must stay alive = 3!)
            ReadingSessionEntity(aid = 2, cid = 20, dateEpochDay = todayDay - 3, durationSeconds = 800, charactersRead = 4_000),
            ReadingSessionEntity(aid = 2, cid = 20, dateEpochDay = todayDay - 2, durationSeconds = 1_000, charactersRead = 6_000),
            ReadingSessionEntity(aid = 2, cid = 20, dateEpochDay = todayDay - 2, durationSeconds = 900, charactersRead = 6_500), // sums to 1900s -> level 3
            ReadingSessionEntity(aid = 2, cid = 21, dateEpochDay = todayDay - 1, durationSeconds = 3_800, charactersRead = 26_000), // level 4
        )

        val stats = computeReadingActivityStats(
            sessions = sessions,
            todayEpochDay = todayDay,
            weeksCount = 16,
        )

        assertEquals(3, stats.currentStreakDays)
        assertEquals(5, stats.longestStreakDays)
        assertEquals(8, stats.activeDaysCount)
        assertEquals(16, stats.heatmapWeeks.size)
        assertTrue(stats.heatmapWeeks.all { it.size == 7 })
        // 14,850s (247.5m) across 8 active days -> rounds to 31 min/day
        assertEquals(31L, stats.averageDailyReadingMinutes)
        // All realistic legacy sessions stay 100% intact (sum = 96,000 chars)
        assertEquals(96_000L, stats.totalCharactersRead)

        // Verify intensity levels & future-day flags in the rightmost week
        val currentWeek = stats.heatmapWeeks.last()
        // Monday (`todayDay - 2` -> 1900s -> level 3)
        assertEquals(3, currentWeek[0].intensityLevel)
        assertEquals(false, currentWeek[0].isFutureDay)
        // Tuesday (`todayDay - 1` -> 3800s -> level 4)
        assertEquals(4, currentWeek[1].intensityLevel)
        // Wednesday (`todayDay` -> 0s -> level 0, not future)
        assertEquals(0, currentWeek[2].intensityLevel)
        assertEquals(false, currentWeek[2].isFutureDay)
        // Thursday (`todayDay + 1` -> future day!)
        assertTrue(currentWeek[3].isFutureDay)

        // Verify shareable poster bitmap renders cleanly at 1080x1350
        val poster = renderReadingPosterBitmap(
            stats = stats,
            bookmarkCount = 12,
            generatedDateText = "2026-11-18",
        )
        assertEquals(1080, poster.width)
        assertEquals(1350, poster.height)
        poster.recycle()
    }

    @Test
    fun legacyOutlierSessions_sanitizedConsistentlyAcrossKotlinAndRoomDao_andHeatmapUsesDurationOnly() = runBlocking {
        val todayDay = LocalDate.of(2026, 11, 18).toEpochDay()
        val mixedLegacyRows = listOf(
            // 1. Normal legacy reading (300 chars/min) -> preserved verbatim
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 3, durationSeconds = 1_200, charactersRead = 6_000),
            // 2. Fast normal legacy reading (1,200 chars/min) -> preserved verbatim
            ReadingSessionEntity(aid = 1, cid = 11, dateEpochDay = todayDay - 2, durationSeconds = 600, charactersRead = 12_000),
            // 3. Fast skimming legacy row (2,400 chars/min, in 1,500..3,000) -> clamped to 20s * 25 = 500
            ReadingSessionEntity(aid = 1, cid = 12, dateEpochDay = todayDay - 2, durationSeconds = 20, charactersRead = 800),
            // 4. Issue #243 extreme rapid-flip outlier (72,000 chars/min) -> dropped to 0 chars, keeps 10s duration
            ReadingSessionEntity(aid = 2, cid = 20, dateEpochDay = todayDay - 1, durationSeconds = 10, charactersRead = 12_000),
            // 5. Rapid-flip row that previously faked Level-4 heatmap (30s, 25,000 chars -> 50,000 chars/min)
            ReadingSessionEntity(aid = 2, cid = 21, dateEpochDay = todayDay, durationSeconds = 30, charactersRead = 25_000),
            // 6. Corrupt/edge zero-duration row -> ignored for chars & active days
            ReadingSessionEntity(aid = 3, cid = 30, dateEpochDay = todayDay - 5, durationSeconds = 0, charactersRead = 5_000),
            // 7. Edge negative-duration row -> ignored safely
            ReadingSessionEntity(aid = 3, cid = 31, dateEpochDay = todayDay - 6, durationSeconds = -5, charactersRead = 100),
        )
        for (row in mixedLegacyRows) {
            database.readingSessionDao().insertSession(row)
        }

        val storedSessions = database.readingSessionDao().getAllSessions()
        val stats = computeReadingActivityStats(
            sessions = storedSessions,
            todayEpochDay = todayDay,
            weeksCount = 16,
        )
        val daoTotalSeconds = database.readingSessionDao().observeTotalReadingSeconds().first()
        val daoTotalChars = database.readingSessionDao().observeTotalCharactersRead().first()

        // 1,200 + 600 + 20 + 10 + 30 = 1,860s across 4 active days (zero/negative days excluded)
        assertEquals(1_860L, stats.totalReadingSeconds)
        assertEquals(stats.totalReadingSeconds, daoTotalSeconds)
        assertEquals(4, stats.activeDaysCount)

        // 6,000 + 12,000 + 500 + 0 + 0 + 0 + 0 = 18,500 chars; SQL DAO and Kotlin aggregator MUST match 1:1
        assertEquals(18_500L, stats.totalCharactersRead)
        assertEquals(stats.totalCharactersRead, daoTotalChars)

        // Today had 30s + 25,000 raw chars: sanitized to 0 chars and duration-only intensity Level 1 (NOT Level 4!)
        val todayCell = stats.heatmapWeeks.flatten().first { it.epochDay == todayDay }
        assertEquals(30L, todayCell.durationSeconds)
        assertEquals(0L, todayCell.charactersRead)
        assertEquals(1, todayCell.intensityLevel)

        // Zero-duration day must not light up or count as active
        val zeroDayCell = stats.heatmapWeeks.flatten().first { it.epochDay == todayDay - 5 }
        assertEquals(0L, zeroDayCell.durationSeconds)
        assertEquals(0L, zeroDayCell.charactersRead)
        assertEquals(0, zeroDayCell.intensityLevel)
    }

    @Test
    fun computeReadingActivityStats_emptyAndSubMinuteSingleDay_handlesEdgeDailyAverages() {
        val todayDay = LocalDate.of(2026, 11, 18).toEpochDay()
        val emptyStats = computeReadingActivityStats(emptyList(), todayEpochDay = todayDay)
        assertEquals(0, emptyStats.activeDaysCount)
        assertEquals(0L, emptyStats.totalReadingSeconds)
        assertEquals(0L, emptyStats.totalCharactersRead)
        assertEquals(0L, emptyStats.averageDailyReadingMinutes)

        val shortDayStats = computeReadingActivityStats(
            sessions = listOf(
                ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay, durationSeconds = 45, charactersRead = 200),
            ),
            todayEpochDay = todayDay,
        )
        assertEquals(1, shortDayStats.activeDaysCount)
        assertEquals(1L, shortDayStats.averageDailyReadingMinutes)
        assertEquals(200L, shortDayStats.totalCharactersRead)
        assertEquals(1, quantizeReadingIntensity(45L))
        assertEquals(2, quantizeReadingIntensity(900L))
        assertEquals(3, quantizeReadingIntensity(1_800L))
        assertEquals(4, quantizeReadingIntensity(3_600L))
        assertEquals(0, quantizeReadingIntensity(0L))
        assertEquals(0L, sanitizeSessionCharacters(durationSeconds = 60L, charactersRead = 0L))
        assertEquals(0L, sanitizeSessionCharacters(durationSeconds = 60L, charactersRead = -10L))
        assertEquals(0L, sanitizeSessionCharacters(durationSeconds = 0L, charactersRead = 500L))
        assertEquals(1_500L, sanitizeSessionCharacters(durationSeconds = 60L, charactersRead = 2_000L))
        assertEquals(0L, sanitizeSessionCharacters(durationSeconds = 60L, charactersRead = 3_001L))
        assertEquals(0L, sanitizeSessionDuration(-10L))
        assertEquals(0L, sanitizeSessionDuration(0L))
        assertEquals(21_600L, sanitizeSessionDuration(21_600L))
        assertEquals(0L, sanitizeSessionDuration(21_601L))
        assertEquals(0L, sanitizeSessionDuration(193_200L))
        assertEquals(0L, sanitizeSessionCharacters(durationSeconds = 21_601L, charactersRead = 5_000L))
        assertEquals(50_000L, sanitizeSessionCharacters(durationSeconds = 21_600L, charactersRead = 50_000L))
    }

    @Test
    fun legacyDurationOutliers_andDaily24HourCap_sanitizedConsistentlyAcrossKotlinAndRoomDao() = runBlocking {
        val todayDay = LocalDate.of(2026, 12, 3).toEpochDay()
        val rows = listOf(
            // 1. Issue #246: 53h 40m (193,200s) pre-#232 background-sleep row on Dec 2 -> dropped
            ReadingSessionEntity(aid = 1, cid = 10, dateEpochDay = todayDay - 1, durationSeconds = 193_200, charactersRead = 4_000),
            // 2. Normal reading on the same day (Dec 2: 60 min, 20,000 chars) -> preserved intact
            ReadingSessionEntity(aid = 1, cid = 11, dateEpochDay = todayDay - 1, durationSeconds = 3_600, charactersRead = 20_000),
            // 3. Standalone overnight sleep row (8h = 28,800s) on Dec 1 -> dropped; day must stay inactive
            ReadingSessionEntity(aid = 2, cid = 20, dateEpochDay = todayDay - 2, durationSeconds = 28_800, charactersRead = 3_000),
            // 4. Exact 6h boundary (21,600s) on Nov 30 -> preserved verbatim
            ReadingSessionEntity(aid = 3, cid = 30, dateEpochDay = todayDay - 3, durationSeconds = 21_600, charactersRead = 50_000),
            // 5. Just above 6h boundary (21,601s) on Nov 30 -> dropped
            ReadingSessionEntity(aid = 3, cid = 31, dateEpochDay = todayDay - 3, durationSeconds = 21_601, charactersRead = 50_000),
            // 6. Five valid 6h rows on today (total 108,000s = 30h) -> daily duration capped at 86,400s (24h)
            ReadingSessionEntity(aid = 4, cid = 41, dateEpochDay = todayDay, durationSeconds = 21_600, charactersRead = 10_000),
            ReadingSessionEntity(aid = 4, cid = 42, dateEpochDay = todayDay, durationSeconds = 21_600, charactersRead = 10_000),
            ReadingSessionEntity(aid = 4, cid = 43, dateEpochDay = todayDay, durationSeconds = 21_600, charactersRead = 10_000),
            ReadingSessionEntity(aid = 4, cid = 44, dateEpochDay = todayDay, durationSeconds = 21_600, charactersRead = 10_000),
            ReadingSessionEntity(aid = 4, cid = 45, dateEpochDay = todayDay, durationSeconds = 21_600, charactersRead = 10_000),
        )
        for (row in rows) {
            database.readingSessionDao().insertSession(row)
        }

        val stored = database.readingSessionDao().getAllSessions()
        val stats = computeReadingActivityStats(
            sessions = stored,
            todayEpochDay = todayDay,
            weeksCount = 16,
        )
        val daoTotalSeconds = database.readingSessionDao().observeTotalReadingSeconds().first()
        val daoTotalChars = database.readingSessionDao().observeTotalCharactersRead().first()

        // Active days: Nov 30 (21,600s), Dec 2 (3,600s), Dec 3 (capped 86,400s); Dec 1 excluded
        assertEquals(3, stats.activeDaysCount)
        assertEquals(2, stats.currentStreakDays)
        assertEquals(21_600L + 3_600L + 86_400L, stats.totalReadingSeconds)
        assertEquals(stats.totalReadingSeconds, daoTotalSeconds)
        assertEquals(20_000L + 50_000L + 50_000L, stats.totalCharactersRead)
        assertEquals(stats.totalCharactersRead, daoTotalChars)
        assertTrue(stats.averageDailyReadingMinutes <= 1_440L)

        val cellsByDay = stats.heatmapWeeks.flatten().associateBy { it.epochDay }
        // Dec 2: 53h outlier dropped, normal 60m row preserved
        assertEquals(3_600L, cellsByDay.getValue(todayDay - 1).durationSeconds)
        assertEquals(20_000L, cellsByDay.getValue(todayDay - 1).charactersRead)
        assertEquals(4, cellsByDay.getValue(todayDay - 1).intensityLevel)
        // Dec 1: overnight-only outlier day stays empty
        assertEquals(0L, cellsByDay.getValue(todayDay - 2).durationSeconds)
        assertEquals(0L, cellsByDay.getValue(todayDay - 2).charactersRead)
        assertEquals(0, cellsByDay.getValue(todayDay - 2).intensityLevel)
        // Dec 3: 30h summed rows clamped at 24h (86,400s = 1,440 min)
        assertEquals(86_400L, cellsByDay.getValue(todayDay).durationSeconds)

        // Subquery DAO query must remain reactive across deleteAllSessions()
        database.readingSessionDao().deleteAllSessions()
        assertEquals(0L, database.readingSessionDao().observeTotalReadingSeconds().first())
        assertEquals(0L, database.readingSessionDao().observeTotalCharactersRead().first())
    }

    @Test
    fun readingFootprintScreen_displaysHeatmap_resumesHistory_andSearchesDeletesBookmarks() {
        val todayDay = LocalDate.of(2026, 11, 17).toEpochDay()
        runBlocking {
            database.novelDao().upsertNovels(
                listOf(
                    NovelEntity(
                        aid = 1306,
                        title = "奇诺之旅",
                        author = "时雨泽惠一",
                        inBookshelf = true,
                        metaSyncedAtMs = 1_700_000_000_000L,
                    ),
                    NovelEntity(
                        aid = 2900,
                        title = "败北女角太多了！",
                        author = "雨森焚火",
                        inBookshelf = true,
                        metaSyncedAtMs = 1_700_000_000_000L,
                    ),
                ),
            )
            database.tocDao().upsertVolumes(
                listOf(
                    VolumeEntity(aid = 1306, vid = 101, volumeTitle = "第一卷", volumeOrder = 0),
                    VolumeEntity(aid = 2900, vid = 201, volumeTitle = "第一卷", volumeOrder = 0),
                ),
            )
            database.readingSessionDao().insertSession(
                ReadingSessionEntity(
                    aid = 1306,
                    cid = 1001,
                    dateEpochDay = todayDay - 1,
                    durationSeconds = 1_500,
                    charactersRead = 9_200,
                ),
            )
            database.readingSessionDao().insertSession(
                ReadingSessionEntity(
                    aid = 1306,
                    cid = 1002,
                    dateEpochDay = todayDay,
                    durationSeconds = 2_400,
                    charactersRead = 15_600,
                ),
            )
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1306,
                    vid = 101,
                    cid = 1002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二话 多数决之国",
                    paragraphIndex = 14,
                    charOffset = 6,
                    progressPermille = 640,
                    updatedAtMs = 1_700_050_000_000L,
                ),
            )
            database.bookmarkNoteDao().upsertBookmarkNote(
                BookmarkNoteEntity(
                    id = 501L,
                    aid = 1306,
                    vid = 101,
                    cid = 1001,
                    chapterTitle = "第一话 懂得人类痛楚之国",
                    startParagraph = 8,
                    startChar = 2,
                    endParagraph = 8,
                    endChar = 24,
                    snippetText = "世界并不美丽，但也因此美丽无比。",
                    noteMarkdown = "经典台词",
                    createdAtMs = 1_700_010_000_000L,
                ),
            )
            database.bookmarkNoteDao().upsertBookmarkNote(
                BookmarkNoteEntity(
                    id = 502L,
                    aid = 2900,
                    vid = 201,
                    cid = 2001,
                    chapterTitle = "第一败 青梅竹马的败北",
                    startParagraph = 3,
                    startChar = 0,
                    endParagraph = 3,
                    endChar = 18,
                    snippetText = "八奈见杏菜今天也在吃素面。",
                    createdAtMs = 1_700_020_000_000L,
                ),
            )
        }

        val capturedLaunches = mutableListOf<ReaderLaunchRequest>()

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReadingFootprintScreen(
                    database = database,
                    initialTab = ReadingFootprintTab.STATS,
                    todayEpochDay = todayDay,
                    onNavigateBack = {},
                    onOpenReader = { req -> capturedLaunches.add(req) },
                    onOpenNovelDetail = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(ReadingFootprintTestTags.CURRENT_STREAK_VALUE)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Verify 2-day streak, daily average metric (no misleading chars/min speed), and heatmap cell readout!
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.CURRENT_STREAK_VALUE)
            .assertTextEquals("2 天")
        // 1,500s + 2,400s = 3,900s (65m) across 2 active days -> 33 分钟/天
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.DAILY_AVERAGE_VALUE)
            .assertTextEquals("33 分钟/天")
        assertTrue(
            "Reading speed (字/分) must no longer be shown on ReadingFootprintScreen (#243)",
            composeTestRule.onAllNodesWithText("字/分", substring = true).fetchSemanticsNodes().isEmpty(),
        )
        composeTestRule.onNodeWithTag("${ReadingFootprintTestTags.HEATMAP_CELL_PREFIX}${todayDay - 1}")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.HEATMAP_SELECTED_LABEL)
            .assertTextEquals("2026-11-16 · 阅读 25 分钟 · 9200 字")

        // Switch to HISTORY tab and click Continue Reading
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.TAB_HISTORY).performClick()
        composeTestRule.onNodeWithTag("${ReadingFootprintTestTags.HISTORY_RESUME_PREFIX}1306")
            .assertIsDisplayed()
            .performClick()

        assertEquals(1, capturedLaunches.size)
        assertEquals(1306, capturedLaunches.first().aid)
        assertEquals(1002, capturedLaunches.first().cid)
        assertEquals(14, capturedLaunches.first().initialParagraphIndex)
        assertEquals(6, capturedLaunches.first().initialCharOffset)
        assertFalse(capturedLaunches.first().preserveReadingProgress)

        // Switch to BOOKMARKS tab, search for "美丽无比", jump to anchor, then delete it!
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.TAB_BOOKMARKS).performClick()
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.BOOKMARK_SEARCH_INPUT)
            .performTextInput("美丽无比")

        composeTestRule.onNodeWithTag("${ReadingFootprintTestTags.BOOKMARK_ITEM_PREFIX}501")
            .assertIsDisplayed()
        assertEquals(
            0,
            composeTestRule
                .onAllNodesWithTag("${ReadingFootprintTestTags.BOOKMARK_ITEM_PREFIX}502")
                .fetchSemanticsNodes()
                .size,
        )

        composeTestRule.onNodeWithTag("${ReadingFootprintTestTags.BOOKMARK_JUMP_PREFIX}501")
            .performClick()
        assertEquals(2, capturedLaunches.size)
        assertEquals(1001, capturedLaunches[1].cid)
        assertEquals(8, capturedLaunches[1].initialParagraphIndex)
        assertEquals(2, capturedLaunches[1].initialCharOffset)
        assertTrue(capturedLaunches[1].preserveReadingProgress)

        composeTestRule.onNodeWithTag("${ReadingFootprintTestTags.BOOKMARK_DELETE_PREFIX}501")
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { database.bookmarkNoteDao().getAllBookmarkNotes().size == 1 }
        }
    }

    @Test
    fun readingFootprintScreen_resetStatsConfirmation_clearsSessionsWhilePreservingHistoryAndBookmarks() {
        val todayDay = LocalDate.of(2026, 11, 17).toEpochDay()
        runBlocking {
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 1306,
                    title = "奇诺之旅",
                    author = "时雨泽惠一",
                    inBookshelf = true,
                    metaSyncedAtMs = 1_700_000_000_000L,
                ),
            )
            database.readingSessionDao().insertSession(
                ReadingSessionEntity(
                    aid = 1306,
                    cid = 1001,
                    dateEpochDay = todayDay - 1,
                    durationSeconds = 1_500,
                    charactersRead = 9_200,
                ),
            )
            database.readingSessionDao().insertSession(
                ReadingSessionEntity(
                    aid = 1306,
                    cid = 1002,
                    dateEpochDay = todayDay,
                    durationSeconds = 2_400,
                    charactersRead = 15_600,
                ),
            )
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1306,
                    vid = 101,
                    cid = 1002,
                    volumeTitle = "第一卷",
                    chapterTitle = "第二话",
                    paragraphIndex = 12,
                    charOffset = 4,
                    progressPermille = 520,
                    updatedAtMs = 1_700_050_000_000L,
                ),
            )
            database.bookmarkNoteDao().upsertBookmarkNote(
                BookmarkNoteEntity(
                    id = 601L,
                    aid = 1306,
                    vid = 101,
                    cid = 1001,
                    chapterTitle = "第一话",
                    startParagraph = 4,
                    startChar = 0,
                    endParagraph = 4,
                    endChar = 16,
                    snippetText = "世界并不美丽，但也因此美丽无比。",
                    noteMarkdown = "保留书签",
                    createdAtMs = 1_700_010_000_000L,
                ),
            )
        }

        composeTestRule.setContent {
            Wenku8ExpressiveTheme(themeMode = Wenku8ThemeMode.ARCHIVAL_DAY) {
                ReadingFootprintScreen(
                    database = database,
                    initialTab = ReadingFootprintTab.STATS,
                    todayEpochDay = todayDay,
                    onNavigateBack = {},
                    onOpenReader = {},
                    onOpenNovelDetail = {},
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule
                .onAllNodesWithTag(ReadingFootprintTestTags.RESET_STATS_BUTTON)
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.CURRENT_STREAK_VALUE)
            .assertTextEquals("2 天")

        // 1. Open dialog and cancel -> sessions must remain untouched
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.RESET_STATS_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.RESET_STATS_CANCEL_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, runBlocking { database.readingSessionDao().getAllSessions().size })

        // 2. Open dialog and confirm -> sessions cleared, history & bookmarks strictly preserved!
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.RESET_STATS_BUTTON)
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.RESET_STATS_CONFIRM_BUTTON)
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runBlocking { database.readingSessionDao().getAllSessions().isEmpty() }
        }

        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.CURRENT_STREAK_VALUE)
            .assertTextEquals("0 天")
        composeTestRule.onNodeWithTag(ReadingFootprintTestTags.DAILY_AVERAGE_VALUE)
            .assertTextEquals("0 分钟/天")
        assertTrue(
            "Reset button should hide once reading_sessions is empty",
            composeTestRule
                .onAllNodesWithTag(ReadingFootprintTestTags.RESET_STATS_BUTTON)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
        assertNotNull(
            "Reading history progress must NOT be deleted when resetting statistics",
            runBlocking { database.readingProgressDao().getProgressForNovel(1306) },
        )
        assertEquals(
            "Bookmarks/notes must NOT be deleted when resetting statistics",
            1,
            runBlocking { database.bookmarkNoteDao().getAllBookmarkNotes().size },
        )
    }

    @Test
    fun continueReadingWidget_resolvesProgressFallback_buildsRemoteViews_andRoundTripsDeepLinkIntent() {
        val tempFilesDir = File(context.cacheDir, "widget_test_files").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            runBlocking {
                // 1. Empty database -> Empty snapshot + open bookshelf intent
                val emptySnap = resolveContinueReadingWidgetSnapshot(database, tempFilesDir)
                assertEquals(ContinueReadingWidgetSnapshot.Empty, emptySnap)
                val emptyIntent = buildWidgetLaunchIntent(context, emptySnap)
                assertNull(parseWidgetReaderLaunchRequest(emptyIntent))
                assertTrue(
                    emptyIntent.getBooleanExtra(
                        ContinueReadingAppWidgetProvider.EXTRA_WIDGET_OPEN_BOOKSHELF,
                        false,
                    ),
                )

                // 2. Bookshelf novel + TOC without reading progress -> falls back to Chapter 1 at 0%
                database.novelDao().upsertNovel(
                    NovelEntity(
                        aid = 4525,
                        title = "奥尔克森王国史",
                        author = "樽见京一郎",
                        inBookshelf = true,
                        shelfSortOrder = 1,
                    ),
                )
                database.tocDao().upsertVolumes(
                    listOf(VolumeEntity(aid = 4525, vid = 50, volumeTitle = "第一卷", volumeOrder = 0)),
                )
                database.tocDao().upsertChapters(
                    listOf(
                        ChapterEntity(
                            cid = 5001,
                            aid = 4525,
                            vid = 50,
                            chapterTitle = "第一章 国境的大河",
                            chapterOrder = 0,
                        ),
                    ),
                )

                val fallbackSnap = resolveContinueReadingWidgetSnapshot(database, tempFilesDir)
                    as ContinueReadingWidgetSnapshot.ActiveBook
                assertEquals(4525, fallbackSnap.aid)
                assertEquals(5001, fallbackSnap.cid)
                assertEquals(0, fallbackSnap.progressPermille)

                // 3. Saved reading progress + local cover JPEG -> ActiveBook with cover & exact anchor
                val coverFile = File(tempFilesDir, "saves/imgs/4525.jpg").apply {
                    parentFile?.mkdirs()
                }
                val tinyCover = Bitmap.createBitmap(120, 170, Bitmap.Config.ARGB_8888)
                FileOutputStream(coverFile).use { out ->
                    tinyCover.compress(Bitmap.CompressFormat.JPEG, 85, out)
                }
                tinyCover.recycle()

                database.readingProgressDao().upsertProgress(
                    ReadingProgressEntity(
                        aid = 4525,
                        vid = 50,
                        cid = 5001,
                        volumeTitle = "第一卷",
                        chapterTitle = "第一章 国境的大河",
                        paragraphIndex = 22,
                        charOffset = 10,
                        progressPermille = 750,
                        updatedAtMs = 1_700_099_000_000L,
                    ),
                )

                val activeSnap = resolveContinueReadingWidgetSnapshot(database, tempFilesDir)
                    as ContinueReadingWidgetSnapshot.ActiveBook
                assertEquals(750, activeSnap.progressPermille)
                assertNotNull(activeSnap.localCoverFile)

                // Inflate RemoteViews into a real Android View hierarchy and verify rendered text & progress!
                val remoteViews = buildContinueReadingRemoteViews(context, activeSnap)
                val hostParent = FrameLayout(context)
                val inflatedView = remoteViews.apply(context, hostParent)
                val titleView = inflatedView.findViewById<TextView>(R.id.widget_novel_title)
                val chapterView = inflatedView.findViewById<TextView>(R.id.widget_chapter_subtitle)
                val percentView = inflatedView.findViewById<TextView>(R.id.widget_progress_percent)
                val progressBar = inflatedView.findViewById<ProgressBar>(R.id.widget_progress_bar)

                assertEquals("奥尔克森王国史", titleView.text.toString())
                assertEquals("第一卷 · 第一章 国境的大河", chapterView.text.toString())
                assertEquals("75%", percentView.text.toString())
                assertEquals(750, progressBar.progress)

                // Round-trip deep-link Intent -> ReaderLaunchRequest (and verify non-collision with share deep links)
                val deepLinkIntent = buildWidgetLaunchIntent(context, activeSnap)
                assertNull(Wenku8DeepLinks.parseShareBookIntentAid(deepLinkIntent))
                val parsedRequest = parseWidgetReaderLaunchRequest(deepLinkIntent)
                assertNotNull(parsedRequest)
                assertEquals(4525, parsedRequest!!.aid)
                assertEquals(50, parsedRequest.vid)
                assertEquals(5001, parsedRequest.cid)
                assertEquals(22, parsedRequest.initialParagraphIndex)
                assertEquals(10, parsedRequest.initialCharOffset)
            }
        } finally {
            tempFilesDir.deleteRecursively()
        }
    }

    @Test
    fun runBoundedAsyncBroadcast_finishesOnce_swallowsAlreadyFinished_enforcesWatchdog_andCatchesErrors() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            // 1. Normal completion calls onFinish exactly once.
            val normalFinishes = AtomicInteger(0)
            var workCompleted = false
            runBoundedAsyncBroadcast(
                scope = scope,
                timeoutMs = 2_000L,
                onFinish = { normalFinishes.incrementAndGet() },
            ) {
                workCompleted = true
            }.join()
            assertTrue(workCompleted)
            assertEquals(1, normalFinishes.get())

            // 2. If Android already finished PendingResult (`Broadcast already finished`), swallow cleanly (#280).
            val alreadyFinishedAttempts = AtomicInteger(0)
            runBoundedAsyncBroadcast(
                scope = scope,
                timeoutMs = 2_000L,
                onFinish = {
                    alreadyFinishedAttempts.incrementAndGet()
                    throw IllegalStateException("Broadcast already finished")
                },
            ) {
                // Fast no-op work
            }.join()
            assertEquals(1, alreadyFinishedAttempts.get())

            // 3a. Cancellable suspend work exceeding timeout is bounded by withTimeoutOrNull and finishes once.
            val cancellableFinishes = AtomicInteger(0)
            runBoundedAsyncBroadcast(
                scope = scope,
                timeoutMs = 80L,
                onFinish = { cancellableFinishes.incrementAndGet() },
            ) {
                delay(5_000L)
            }.join()
            assertEquals(1, cancellableFinishes.get())

            // 3b. Stalled/non-cancellable blocking work exceeding timeout still fires deadline
            //     watchdog once BEFORE blocked I/O returns, and never calls onFinish twice.
            val timeoutFinishes = AtomicInteger(0)
            val watchdogFired = CompletableDeferred<Unit>()
            val unblockIoLatch = java.util.concurrent.CountDownLatch(1)
            val stalledJob = runBoundedAsyncBroadcast(
                scope = scope,
                timeoutMs = 80L,
                onFinish = {
                    timeoutFinishes.incrementAndGet()
                    watchdogFired.complete(Unit)
                },
            ) {
                // Simulate blocking SQLite / Bitmap / Binder I/O that ignores coroutine cancellation.
                unblockIoLatch.await(2, java.util.concurrent.TimeUnit.SECONDS)
            }
            withTimeout(2_000L) { watchdogFired.await() }
            assertEquals("Deadline watchdog must finish broadcast once even while I/O is blocked", 1, timeoutFinishes.get())
            unblockIoLatch.countDown()
            stalledJob.join()
            assertEquals("onFinish must still execute at most once after blocked I/O returns", 1, timeoutFinishes.get())

            // 4. Transient DB/Binder exception inside work is caught cleanly and still calls onFinish once.
            val errorFinishes = AtomicInteger(0)
            runBoundedAsyncBroadcast(
                scope = scope,
                timeoutMs = 2_000L,
                onFinish = { errorFinishes.incrementAndGet() },
            ) {
                throw RuntimeException("Simulated transient SQLite lock error")
            }.join()
            assertEquals(1, errorFinishes.get())
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun continueReadingWidget_responsiveSizingMatrix_adapts2x1Through4x4_andSingleBookTallHero() {
        // 1. Verify sizing policy across all grid buckets & book counts
        val spec2x1 = resolveWidgetRenderSpec(widthDp = 140, heightDp = 72, availableBookCount = 4)
        assertEquals(ContinueReadingWidgetLayoutMode.COMPACT_2X1, spec2x1.mode)
        assertEquals(1, spec2x1.maxBooks)

        val spec3x1 = resolveWidgetRenderSpec(widthDp = 220, heightDp = 80, availableBookCount = 4)
        assertEquals(ContinueReadingWidgetLayoutMode.WIDE_1_ROW, spec3x1.mode)
        assertEquals(false, spec3x1.showWideRowCta)

        val spec4x1 = resolveWidgetRenderSpec(widthDp = 310, heightDp = 80, availableBookCount = 4)
        assertEquals(ContinueReadingWidgetLayoutMode.WIDE_1_ROW, spec4x1.mode)
        assertEquals(true, spec4x1.showWideRowCta)

        // Tall widget with ONLY 1 book must switch to dedicated Single-Book Hero layout!
        val spec2x2Single = resolveWidgetRenderSpec(widthDp = 150, heightDp = 165, availableBookCount = 1)
        assertEquals(ContinueReadingWidgetLayoutMode.SINGLE_HERO_NARROW, spec2x2Single.mode)
        assertEquals(1, spec2x2Single.maxBooks)

        val spec4x2Single = resolveWidgetRenderSpec(widthDp = 320, heightDp = 175, availableBookCount = 1)
        assertEquals(ContinueReadingWidgetLayoutMode.SINGLE_HERO_WIDE, spec4x2Single.mode)
        assertEquals(1, spec4x2Single.maxBooks)

        // Tall widget with multiple books scales 2 -> 3 -> 4 rows and adds slim header only >= 200dp
        val spec4x2Multi = resolveWidgetRenderSpec(widthDp = 320, heightDp = 175, availableBookCount = 4)
        assertEquals(ContinueReadingWidgetLayoutMode.MULTI_BOOK, spec4x2Multi.mode)
        assertEquals(2, spec4x2Multi.maxBooks)
        assertEquals(false, spec4x2Multi.showMultiHeader)

        val spec4x3Multi = resolveWidgetRenderSpec(widthDp = 320, heightDp = 250, availableBookCount = 4)
        assertEquals(ContinueReadingWidgetLayoutMode.MULTI_BOOK, spec4x3Multi.mode)
        assertEquals(3, spec4x3Multi.maxBooks)
        assertEquals(true, spec4x3Multi.showMultiHeader)

        val spec4x4Multi = resolveWidgetRenderSpec(widthDp = 320, heightDp = 340, availableBookCount = 4)
        assertEquals(ContinueReadingWidgetLayoutMode.MULTI_BOOK, spec4x4Multi.mode)
        assertEquals(4, spec4x4Multi.maxBooks)
        assertEquals(true, spec4x4Multi.showMultiHeader)

        // Verify dynamic cover width formulas stay in sane proportional bounds
        assertTrue(computeDynamicSingleCoverWidthDp(spec2x1) in 36f..60f)
        assertTrue(computeDynamicSingleCoverWidthDp(spec4x2Single) in 72f..135f)
        assertTrue(computeDynamicMultiRowCoverWidthDp(spec4x3Multi, visibleRowCount = 2) in 32f..68f)

        // 2. Verify appwidget-provider XML declares 2x1 minimum resize bounds & 4x1 default target
        val widgetInfoXml = File("src/main/res/xml/continue_reading_widget_info.xml").readText()
        assertTrue(widgetInfoXml.contains("android:minWidth=\"110dp\""))
        assertTrue(widgetInfoXml.contains("android:minHeight=\"40dp\""))
        assertTrue(widgetInfoXml.contains("android:minResizeWidth=\"110dp\""))
        assertTrue(widgetInfoXml.contains("android:minResizeHeight=\"40dp\""))
        assertTrue(widgetInfoXml.contains("android:targetCellWidth=\"4\""))
        assertTrue(widgetInfoXml.contains("android:targetCellHeight=\"1\""))

        // 3. Inflate EVERY responsive layout bucket into a real Android View hierarchy!
        val sampleBooks = (1..4).map { idx ->
            ContinueReadingWidgetSnapshot.ActiveBook(
                aid = 1000 + idx,
                novelTitle = "轻小说测试作品 $idx",
                vid = idx * 10,
                volumeTitle = "第${idx}卷",
                cid = idx * 100 + 1,
                chapterTitle = "第${idx}章 起点",
                paragraphIndex = idx * 5,
                charOffset = 0,
                progressPermille = idx * 200,
                localCoverFile = null,
            )
        }
        val host = FrameLayout(context)

        // 2x1 Compact: shows 1 book with concise chapter title (no volume prefix) & no CTA button
        val compactView = buildContinueReadingRemoteViews(context, sampleBooks, widthDp = 140, heightDp = 72)
            .apply(context, host)
        assertEquals("轻小说测试作品 1", compactView.findViewById<TextView>(R.id.widget_novel_title).text.toString())
        assertEquals("第1章 起点", compactView.findViewById<TextView>(R.id.widget_chapter_subtitle).text.toString())
        assertEquals("20%", compactView.findViewById<TextView>(R.id.widget_progress_percent).text.toString())
        assertNull(compactView.findViewById<TextView>(R.id.widget_cta_button))

        // 3x1 Narrow Wide-1-Row: hides CTA pill so progress bar has room
        val narrowWideView = buildContinueReadingRemoteViews(context, sampleBooks, widthDp = 220, heightDp = 80)
            .apply(context, host)
        assertEquals(View.GONE, narrowWideView.findViewById<TextView>(R.id.widget_cta_button).visibility)

        // 4x2 Single-Book Tall Hero (only 1 continue-reading book!)
        val heroWideView = buildContinueReadingRemoteViews(context, sampleBooks.take(1), widthDp = 320, heightDp = 175)
            .apply(context, host)
        assertEquals("轻小说测试作品 1", heroWideView.findViewById<TextView>(R.id.widget_novel_title).text.toString())
        assertEquals("第1卷 · 第1章 起点", heroWideView.findViewById<TextView>(R.id.widget_chapter_subtitle).text.toString())
        assertEquals(View.VISIBLE, heroWideView.findViewById<TextView>(R.id.widget_badge_text).visibility)
        assertEquals(View.VISIBLE, heroWideView.findViewById<TextView>(R.id.widget_cta_button).visibility)

        // 2x2 Single-Book Narrow Tall Hero
        val heroNarrowView = buildContinueReadingRemoteViews(context, sampleBooks.take(1), widthDp = 150, heightDp = 165)
            .apply(context, host)
        assertEquals("轻小说测试作品 1", heroNarrowView.findViewById<TextView>(R.id.widget_novel_title).text.toString())
        assertEquals(View.VISIBLE, heroNarrowView.findViewById<TextView>(R.id.widget_cta_button).visibility)

        // 4x2 Multi-Book (4 available -> displays top 2 rows, hides header & rows 2..3)
        val multi4x2View = buildContinueReadingRemoteViews(context, sampleBooks, widthDp = 320, heightDp = 175)
            .apply(context, host)
        assertEquals(View.GONE, multi4x2View.findViewById<View>(R.id.widget_multi_header).visibility)
        assertEquals(View.VISIBLE, multi4x2View.findViewById<View>(R.id.widget_book_row_0).visibility)
        assertEquals(View.VISIBLE, multi4x2View.findViewById<View>(R.id.widget_book_row_1).visibility)
        assertEquals(View.GONE, multi4x2View.findViewById<View>(R.id.widget_book_row_2).visibility)
        assertEquals(View.GONE, multi4x2View.findViewById<View>(R.id.widget_book_row_3).visibility)
        assertEquals("轻小说测试作品 1", multi4x2View.findViewById<TextView>(R.id.widget_book_title_0).text.toString())
        assertEquals("轻小说测试作品 2", multi4x2View.findViewById<TextView>(R.id.widget_book_title_1).text.toString())
        assertEquals("40%", multi4x2View.findViewById<TextView>(R.id.widget_book_percent_1).text.toString())

        // 4x3 Multi-Book with ONLY 2 books -> shows header + 2 equal-weight rows, hides rows 2..3!
        val multi4x3TwoBooks = buildContinueReadingRemoteViews(context, sampleBooks.take(2), widthDp = 320, heightDp = 250)
            .apply(context, host)
        assertEquals(View.VISIBLE, multi4x3TwoBooks.findViewById<View>(R.id.widget_multi_header).visibility)
        assertEquals(View.VISIBLE, multi4x3TwoBooks.findViewById<View>(R.id.widget_book_row_0).visibility)
        assertEquals(View.VISIBLE, multi4x3TwoBooks.findViewById<View>(R.id.widget_book_row_1).visibility)
        assertEquals(View.GONE, multi4x3TwoBooks.findViewById<View>(R.id.widget_book_row_2).visibility)
        assertEquals(View.GONE, multi4x3TwoBooks.findViewById<View>(R.id.widget_book_divider_2).visibility)

        // 4x4 Multi-Book with 4 books -> shows header + all 4 rows!
        val multi4x4View = buildContinueReadingRemoteViews(context, sampleBooks, widthDp = 320, heightDp = 340)
            .apply(context, host)
        assertEquals(View.VISIBLE, multi4x4View.findViewById<View>(R.id.widget_multi_header).visibility)
        assertEquals(View.VISIBLE, multi4x4View.findViewById<View>(R.id.widget_book_row_3).visibility)
        assertEquals("轻小说测试作品 4", multi4x4View.findViewById<TextView>(R.id.widget_book_title_3).text.toString())
        assertEquals("80%", multi4x4View.findViewById<TextView>(R.id.widget_book_percent_3).text.toString())

        // Empty state hides progress row cleanly
        val emptyView = buildContinueReadingRemoteViews(context, emptyList(), widthDp = 320, heightDp = 175)
            .apply(context, host)
        assertEquals(View.GONE, emptyView.findViewById<View>(R.id.widget_progress_row).visibility)
    }

    @Test
    fun continueReadingWidget_multiBookResolver_computesWholeBookProgress_distinctIntents_andRoundedCover() = runBlocking {
        val tempRoot = File(context.cacheDir, "widget_multi_test_files").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            // Seed 3 novels with distinct timestamps; novel 5101 has 4 chapters (at chapter 2 @ 50% -> 38% whole book!)
            database.novelDao().upsertNovels(
                listOf(
                    NovelEntity(aid = 5101, title = "狼与香辛料", author = "支仓冻砂", inBookshelf = true),
                    NovelEntity(aid = 5102, title = "败北女角太多了！", author = "雨森焚火", inBookshelf = true),
                    NovelEntity(aid = 5103, title = "奇诺之旅", author = "时雨泽惠一", inBookshelf = true),
                ),
            )
            database.tocDao().upsertVolumes(
                listOf(VolumeEntity(aid = 5101, vid = 10, volumeTitle = "第一卷", volumeOrder = 0)),
            )
            database.tocDao().upsertChapters(
                listOf(
                    ChapterEntity(cid = 101, aid = 5101, vid = 10, chapterTitle = "序章", chapterOrder = 0),
                    ChapterEntity(cid = 102, aid = 5101, vid = 10, chapterTitle = "第一幕", chapterOrder = 1),
                    ChapterEntity(cid = 103, aid = 5101, vid = 10, chapterTitle = "第二幕", chapterOrder = 2),
                    ChapterEntity(cid = 104, aid = 5101, vid = 10, chapterTitle = "终幕", chapterOrder = 3),
                ),
            )
            database.readingProgressDao().upsertProgressList(
                listOf(
                    ReadingProgressEntity(
                        aid = 5101,
                        vid = 10,
                        cid = 102,
                        volumeTitle = "第一卷",
                        chapterTitle = "第一幕",
                        paragraphIndex = 8,
                        charOffset = 0,
                        progressPermille = 500, // 1.5 / 4.0 = 375 permille -> 38%
                        updatedAtMs = 3_000L,
                    ),
                    ReadingProgressEntity(
                        aid = 5102,
                        vid = 20,
                        cid = 201,
                        volumeTitle = "第二卷",
                        chapterTitle = "第一章",
                        paragraphIndex = 12,
                        charOffset = 4,
                        progressPermille = 600,
                        updatedAtMs = 2_000L,
                    ),
                    ReadingProgressEntity(
                        aid = 5103,
                        vid = 30,
                        cid = 301,
                        volumeTitle = "第三卷",
                        chapterTitle = "某国之旅",
                        paragraphIndex = 3,
                        charOffset = 0,
                        progressPermille = 250,
                        updatedAtMs = 1_000L,
                    ),
                ),
            )

            // Seed a real local cover JPEG for 5101 under `saves/imgs/5101.jpg`
            val coverFile = File(tempRoot, "saves/imgs/5101.jpg").apply { parentFile?.mkdirs() }
            val rawBmp = Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)
            FileOutputStream(coverFile).use { out -> rawBmp.compress(Bitmap.CompressFormat.JPEG, 90, out) }
            rawBmp.recycle()

            val books = resolveContinueReadingWidgetBooks(
                database = database,
                assetRoots = listOf(tempRoot),
                maxBooks = 4,
            )
            assertEquals(listOf(5101, 5102, 5103), books.map { it.aid })
            assertEquals(375, books[0].progressPermille)
            assertEquals("38%", books[0].progressPercentLabel)
            assertNotNull(books[0].localCoverFile)

            // Distinct Intent URIs guarantee multi-book PendingIntents never collide!
            val intent1 = buildWidgetLaunchIntent(context, books[0])
            val intent2 = buildWidgetLaunchIntent(context, books[1])
            assertTrue("Multi-book launch intents must have distinct data URIs", intent1.data != intent2.data)
            assertNull(Wenku8DeepLinks.parseShareBookIntentAid(intent1))
            assertEquals(5101, parseWidgetReaderLaunchRequest(intent1)?.aid)
            assertEquals(5102, parseWidgetReaderLaunchRequest(intent2)?.aid)

            // Rounded aspect-cropped bitmap decode produces exact requested dimensions cleanly
            val cropped = decodeWidgetCoverBitmap(
                localCoverFile = books[0].localCoverFile,
                aid = 5101,
                targetW = 96,
                targetH = 136,
                cornerRadiusPx = 12f,
            )
            assertNotNull(cropped)
            assertEquals(96, cropped!!.width)
            assertEquals(136, cropped.height)
            cropped.recycle()
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
