package org.mewx.wenku8.data.migration

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.ChapterEntity
import org.mewx.wenku8.data.local.db.entity.CloudBookcaseLedgerEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.local.db.entity.SearchHistoryEntity
import org.mewx.wenku8.data.local.db.entity.VolumeEntity
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.repository.CustomCacheCleanRequest
import org.mewx.wenku8.data.repository.StorageAndCacheRepository
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LegacyV1StorageMigratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: Wenku8Database

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, Wenku8Database::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun migratesCompleteV1InternalStorageFixtureAcrossMultiBatchChaptersWithoutDeletingSourceFiles() =
        runTest(UnconfinedTestDispatcher()) {
            val internalFilesDir = tempFolder.newFolder("internal_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            val introDir = File(savesDir, "intro").apply { mkdirs() }
            val novelDir = File(savesDir, "novel").apply { mkdirs() }
            val customDir = File(internalFilesDir, "custom").apply { mkdirs() }

            // Create migrated custom font inside internal custom/ while settings.wk8 still holds
            // an old pre-Android-11 /sdcard/wenku8/custom/LXGWWenKai.ttf path!
            val internalFontFile = File(customDir, "LXGWWenKai.ttf").apply {
                writeText("fake-ttf-bytes")
            }

            // 1. settings.wk8 (including a damaged partial record that must be skipped safely)
            val settingsFile = File(savesDir, "settings.wk8").apply {
                writeText(
                    listOf(
                        "version::::1",
                        "language::::TC",
                        "eink_mode::::1",
                        "reader_font_size::::24",
                        "reader_line_distance::::18",
                        "reader_font_path::::/sdcard/wenku8/custom/LXGWWenKai.ttf",
                        "corrupted_partial_record_without_delimiter",
                    ).joinToString("||||"),
                )
            }
            File(savesDir, "notice.wk8").writeText("旧版公告缓存")

            // 2. bookshelf_local.wk8: 1306 (full XML), 9999 (missing XML stub test!), bad_token, 1587 (full XML)
            val bookshelfFile = File(savesDir, "bookshelf_local.wk8").apply {
                writeText("1306||9999||damaged_token||1587")
            }

            // 3. intro XMLs for 1306 (30 chapters to span >1 25-chapter WAL batch!) and 1587 (1 chapter)
            File(introDir, "1306-intro.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <metadata>
                <data name="Title" aid="1306"><![CDATA[向森之魔物献上花束]]></data>
                <data name="Author" value="小木君人"/>
                <data name="BookStatus" value="已完成"/>
                <data name="LatestSection" cid="41030"><![CDATA[第一卷 第三十章]]></data>
                </metadata>
                """.trimIndent(),
            )
            File(introDir, "1306-introfull.xml").writeText("森林少女与青年的相遇物语。")

            val chapters1306Xml = (1..30).joinToString("\n") { idx ->
                val cid = 41000 + idx
                "<chapter cid=\"$cid\"><![CDATA[第${idx}章]]></chapter>"
            }
            File(introDir, "1306-volume.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <package>
                <volume vid="41000"><![CDATA[第一卷 正篇]]>
                $chapters1306Xml
                </volume>
                </package>
                """.trimIndent(),
            )

            File(introDir, "1587-intro.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <metadata>
                <data name="Title" aid="1587"><![CDATA[无职转生]]></data>
                <data name="Author" value="理不尽な孙の手"/>
                <data name="BookStatus" value="已完成"/>
                </metadata>
                """.trimIndent(),
            )
            File(introDir, "1587-volume.xml").writeText(
                """
                <?xml version="1.0" encoding="utf-8"?>
                <package>
                <volume vid="55000"><![CDATA[第一卷 幼年期]]>
                <chapter cid="55001"><![CDATA[序章]]></chapter>
                </volume>
                </package>
                """.trimIndent(),
            )

            // 4. Write all 30 offline chapters for 1306 (spanning batch 1 = 25 and batch 2 = 5)
            for (idx in 1..30) {
                val cid = 41000 + idx
                File(novelDir, "$cid.xml").writeText(
                    "第${idx}章正文\r\n<!--image-->https://pic.wenku8.com/pictures/1/1306/$cid/01.jpg<!--image-->",
                )
            }

            // 5. Dual read saves: V1 paged save for 1306; V0 vertical scroll save for 1587
            File(savesDir, "read_saves_v1.wk8").writeText("1306:41000:41012:8:3")
            File(savesDir, "read_saves.wk8").writeText("55001,,450,,1000||41012,,900,,1000")

            // 6. Search history with 0 (title) and 1 (author) prefixes
            File(savesDir, "search_history.wk8").writeText("[0向森之魔物][1小木君人]")

            val dataStoreFile = tempFolder.newFile("migrated_settings.preferences_pb")
            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { dataStoreFile },
                ),
            )
            val migrator = LegacyV1StorageMigrator(database, prefsRepo)

            val observedProgressBatches = ArrayList<LegacyMigrationProgress>()
            val report = migrator.migrateFromSource(
                source = InternalFileSaveSource(primaryInternalRoot = internalFilesDir),
                migrationTimestampMs = 100_000L,
                onProgress = { observedProgressBatches.add(it) },
            )

            // Verify migration summary counts
            assertEquals(3, report.migratedBookshelfNovelsCount)
            assertEquals(3, report.migratedCachedNovelsCount)
            assertEquals(30, report.migratedChaptersCount)
            assertEquals(2, report.migratedReadingProgressCount)
            assertEquals(2, report.migratedSearchHistoryCount)

            // Verify settings & re-anchored internal font path
            val migratedPrefs = prefsRepo.preferencesFlow.first()
            assertEquals(Wenku8API.AppLanguage.TC, migratedPrefs.appLanguage)
            assertTrue(migratedPrefs.einkModeEnabled)
            assertEquals(24, migratedPrefs.readerFontSizeSp)
            assertEquals(18, migratedPrefs.readerLineDistanceDp)
            assertEquals(internalFontFile.absolutePath, migratedPrefs.readerCustomFontPath)
            assertEquals("旧版公告缓存", migratedPrefs.cachedNoticeText)

            // Verify bookshelf order & resilient stub for missing-XML novel 9999
            val shelfNovels = database.novelDao().observeBookshelfNovels().first()
            assertEquals(listOf(1306, 9999, 1587), shelfNovels.map { it.aid })
            assertEquals("AID #9999", shelfNovels[1].title)

            // Verify 30 offline chapters + pre-indexed imageUrlsJson for instant Deep Clean
            val cachedCids = database.chapterContentDao().getCachedChapterIdsForNovel(1306)
            assertEquals(30, cachedCids.size)
            val header41030 = database.chapterContentDao().getChapterHeader(41030)!!
            assertEquals(1, header41030.imageCount)
            assertTrue(header41030.imageUrlsJson.contains("41030/01.jpg"))

            // Verify V1 reading progress took precedence on 1306 while V0 scroll filled 1587
            val progress1306 = database.readingProgressDao().getProgressForNovel(1306)!!
            assertEquals(41012, progress1306.cid)
            assertEquals(8, progress1306.paragraphIndex)
            assertEquals(3, progress1306.charOffset)
            assertEquals(0, progress1306.legacyScrollPx)
            assertEquals("第一卷 正篇", progress1306.volumeTitle)

            val progress1587 = database.readingProgressDao().getProgressForNovel(1587)!!
            assertEquals(55001, progress1587.cid)
            assertEquals(55000, progress1587.vid)
            assertEquals(450, progress1587.legacyScrollPx)
            assertEquals(450, progress1587.progressPermille)
            assertEquals("序章", progress1587.chapterTitle)

            // Verify search history stripped '0' / '1' prefixes cleanly
            val history = database.searchHistoryDao().getAllHistory()
            assertEquals(2, history.size)
            assertEquals("向森之魔物", history[0].query)
            assertEquals(SearchHistoryEntity.SEARCH_TYPE_ARTICLE_NAME, history[0].searchType)
            assertEquals("小木君人", history[1].query)
            assertEquals(SearchHistoryEntity.SEARCH_TYPE_AUTHOR, history[1].searchType)

            // Verify non-destructive retention: original .wk8 and .xml files were NOT deleted!
            assertTrue(settingsFile.exists())
            assertTrue(bookshelfFile.exists())
            assertTrue(File(novelDir, "41001.xml").exists())
            assertTrue(observedProgressBatches.any { it.totalChapters == 30 })
            // Migrator itself must NOT stamp completion version prematurely (#256).
            assertEquals(0, migratedPrefs.legacyV1InternalMigrationVersion)
        }

    @Test
    fun interruptedV220MigrationIsIntelligentlyDetectedAndNonDestructivelyAutoRecovered() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val internalFilesDir = tempFolder.newFolder("interrupted_v220_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            val introDir = File(savesDir, "intro").apply { mkdirs() }
            val novelDir = File(savesDir, "novel").apply { mkdirs() }

            // Legacy v1 files on disk
            File(savesDir, "settings.wk8").writeText("language::::TC||||reader_font_size::::28")
            File(savesDir, "bookshelf_local.wk8").writeText("1306||1587||2002")
            File(savesDir, "read_saves_v1.wk8").writeText(
                "1306:41000:41003:4:1||1587:55000:55001:9:2||2002:66000:66001:5:0||3003:77000:77005:11:4",
            )
            File(savesDir, "search_history.wk8").writeText("[0奇诺之旅][1时雨泽惠一]")

            fun writeIntroAndToc(aid: Int, title: String, vid: Int, cids: List<Int>) {
                File(introDir, "$aid-intro.xml").writeText(
                    """
                    <metadata>
                    <data name="Title" aid="$aid"><![CDATA[$title]]></data>
                    <data name="Author" value="作者$aid"/>
                    </metadata>
                    """.trimIndent(),
                )
                val chaptersXml = cids.joinToString("\n") { cid ->
                    "<chapter cid=\"$cid\"><![CDATA[章节$cid]]></chapter>"
                }
                File(introDir, "$aid-volume.xml").writeText(
                    """
                    <package>
                    <volume vid="$vid"><![CDATA[第一卷]]>
                    $chaptersXml
                    </volume>
                    </package>
                    """.trimIndent(),
                )
            }
            writeIntroAndToc(1306, "奇诺之旅", 41000, (41001..41010).toList())
            writeIntroAndToc(1587, "无职转生", 55000, listOf(55001))
            writeIntroAndToc(2002, "刀剑神域", 66000, listOf(66001))
            for (cid in 41001..41010) {
                File(novelDir, "$cid.xml").writeText("正文内容 $cid\r\n第二段 $cid\r\n第三段 $cid")
            }

            // Simulate state left behind by interrupted v2.2.0 migration:
            // - DataStore prematurely stamped version = 2, and user later customized v2 preferences
            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("interrupted_prefs.preferences_pb")
                },
            )
            prefsRepo.markLegacyV1MigrationCompleted(UserPreferencesRepository.INITIAL_V1_MIGRATION_VERSION)
            prefsRepo.setAppLanguage(Wenku8API.AppLanguage.SC)
            prefsRepo.setThemeMode(Wenku8ThemeMode.CARBON_NIGHT)
            prefsRepo.setReaderTypography(fontSizeSp = 20, lineDistanceDp = 16, paragraphDistanceDp = 20, pageEdgeDistanceDp = 8)

            // - Room got 1306 (with user's v2 edits + custom category + cloudSynced + newer v2 reading progress),
            //   1587 (which user intentionally removed from shelf in v2), only 2 of 10 chapters,
            //   and NEVER got 2002, 3003, remaining chapters, or Step 5 reading progress / search history!
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 1306,
                    title = "奇诺之旅",
                    inBookshelf = true,
                    shelfCategory = "科幻收藏",
                    cloudSynced = true,
                    shelfSortOrder = 0,
                ),
            )
            database.novelDao().upsertNovel(
                NovelEntity(
                    aid = 1587,
                    title = "无职转生",
                    inBookshelf = false,
                ),
            )
            database.tocDao().upsertVolumes(listOf(VolumeEntity(vid = 41000, aid = 1306, volumeOrder = 0, volumeTitle = "第一卷")))
            database.tocDao().upsertChapters(
                (41001..41010).mapIndexed { index, cid ->
                    ChapterEntity(cid = cid, vid = 41000, aid = 1306, chapterOrder = index, chapterTitle = "章节$cid")
                },
            )
            for (cid in listOf(41001, 41002)) {
                database.chapterContentDao().upsertChapterContent(
                    ChapterContentEntity(
                        cid = cid,
                        aid = 1306,
                        contentLang = "SC",
                        contentText = "v2已有缓存 $cid",
                        byteLength = 16,
                        imageUrlsJson = "[]",
                        imageCount = 0,
                        sha256Checksum = "v2_$cid",
                        downloadedAtMs = 50_000L,
                    ),
                )
            }
            // User already opened 1306 in v2 and read ahead to chapter 41009
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1306,
                    vid = 41000,
                    cid = 41009,
                    volumeTitle = "第一卷",
                    chapterTitle = "章节41009",
                    paragraphIndex = 12,
                    charOffset = 5,
                    legacyScrollPx = 0,
                    progressPermille = 650,
                    updatedAtMs = 99_000L,
                ),
            )

            val migrator = LegacyV1StorageMigrator(database, prefsRepo)
            val preGap = migrator.inspectMigrationGap(InternalFileSaveSource(internalFilesDir))
            assertTrue("Must detect interrupted v2.2.0 migration", preGap.previousMigrationLikelyInterrupted)
            assertTrue(preGap.shouldAutoRecoverBookshelf)
            assertTrue(preGap.shouldAutoRecoverOfflineChapters)
            assertTrue(preGap.shouldAutoRecoverSearchHistory)
            assertEquals(setOf(1587, 2002, 3003), preGap.missingV1ProgressAids)
            assertEquals(setOf(2002), preGap.unseenBookshelfAids)
            assertEquals(8, preGap.missingOfflineChapterCount)

            val coordinator = LegacyMigrationCoordinator(
                appContext = context,
                applicationScope = backgroundScope,
                migrator = migrator,
                userPreferencesRepository = prefsRepo,
                assetRootsProvider = { listOf(internalFilesDir) },
            )
            coordinator.runAutomaticInternalMigrationCheck()

            // Verify user-visible auto-recovery notification emitted
            val notice = coordinator.autoRecoveryNoticeFlow.value
            assertNotNull("Auto-recovery notice should be emitted for recovered data", notice)
            assertEquals(3, notice!!.migratedReadingProgressCount) // 1587, 2002, 3003
            assertEquals(1, notice.migratedBookshelfNovelsCount) // unseen 2002 only (1587 stayed removed!)
            assertEquals(8, notice.migratedChaptersCount) // remaining 41003..41010
            assertEquals(2, notice.migratedSearchHistoryCount)

            // Verify 100% non-destructive preservation of user's v2 data!
            val prefsAfter = prefsRepo.preferencesFlow.first()
            assertEquals(UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION, prefsAfter.legacyV1InternalMigrationVersion)
            assertEquals(Wenku8API.AppLanguage.SC, prefsAfter.appLanguage)
            assertEquals(Wenku8ThemeMode.CARBON_NIGHT, prefsAfter.themeMode)
            assertEquals(20, prefsAfter.readerFontSizeSp)

            val novel1306 = database.novelDao().getNovelByAid(1306)!!
            assertEquals("科幻收藏", novel1306.shelfCategory)
            assertTrue(novel1306.cloudSynced)
            val progress1306 = database.readingProgressDao().getProgressForNovel(1306)!!
            assertEquals(41009, progress1306.cid)
            assertEquals(12, progress1306.paragraphIndex)
            assertEquals(5, progress1306.charOffset)

            // 1587 stayed removed from shelf, yet its missing reading progress was safely recovered
            val novel1587 = database.novelDao().getNovelByAid(1587)!!
            assertFalse(novel1587.inBookshelf)
            val progress1587 = database.readingProgressDao().getProgressForNovel(1587)!!
            assertEquals(55001, progress1587.cid)
            assertEquals(9, progress1587.paragraphIndex)

            // Unseen 2002 recovered to shelf + progress
            val novel2002 = database.novelDao().getNovelByAid(2002)!!
            assertTrue(novel2002.inBookshelf)
            assertEquals("刀剑神域", novel2002.title)
            val progress2002 = database.readingProgressDao().getProgressForNovel(2002)!!
            assertEquals(66001, progress2002.cid)
            assertEquals(5, progress2002.paragraphIndex)

            // Non-bookshelf 3003 recovered as lightweight stub + exact progress!
            val novel3003 = database.novelDao().getNovelByAid(3003)!!
            assertFalse(novel3003.inBookshelf)
            val progress3003 = database.readingProgressDao().getProgressForNovel(3003)!!
            assertEquals(77005, progress3003.cid)
            assertEquals(11, progress3003.paragraphIndex)
            assertEquals(4, progress3003.charOffset)

            // Existing v2 chapter text was NOT overwritten, while missing 8 chapters were recovered
            assertEquals("v2已有缓存 41001", database.chapterContentDao().loadChapterTextSafely(41001))
            assertEquals(10, database.chapterContentDao().getCachedChapterIdsForNovel(1306).size)

            // Second launch check must be an idempotent no-op
            coordinator.dismissAutoRecoveryNotice()
            coordinator.runAutomaticInternalMigrationCheck()
            assertNull(coordinator.autoRecoveryNoticeFlow.value)
        }

    @Test
    fun cleanCompletedV2UserIntentionalShelfRemovalAndCacheClearAreNeverResurrected() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val internalFilesDir = tempFolder.newFolder("clean_v2_user_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            val introDir = File(savesDir, "intro").apply { mkdirs() }
            val novelDir = File(savesDir, "novel").apply { mkdirs() }

            File(savesDir, "bookshelf_local.wk8").writeText("1306||1587")
            File(savesDir, "read_saves_v1.wk8").writeText("1306:41000:41001:3:0||3003:77000:77001:7:1")
            File(introDir, "1306-volume.xml").writeText(
                "<package><volume vid=\"41000\"><![CDATA[第一卷]]><chapter cid=\"41001\"><![CDATA[第一章]]></chapter></volume></package>",
            )
            File(novelDir, "41001.xml").writeText("旧版离线正文")

            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("clean_v2_prefs.preferences_pb")
                },
            )
            prefsRepo.markLegacyV1MigrationCompleted(UserPreferencesRepository.INITIAL_V1_MIGRATION_VERSION)

            // User completed migration cleanly: 1306 is on shelf WITH progress (cleared chapter cache intentionally),
            // and 1587 was intentionally removed from shelf with a cloud delete tombstone.
            database.novelDao().upsertNovel(NovelEntity(aid = 1306, title = "奇诺之旅", inBookshelf = true))
            database.novelDao().upsertNovel(NovelEntity(aid = 1587, title = "无职转生", inBookshelf = false))
            database.cloudBookcaseLedgerDao().upsertEntry(
                CloudBookcaseLedgerEntity(
                    accountKey = CloudBookcaseLedgerEntity.DEFAULT_TEST_ACCOUNT_KEY,
                    aid = 1587,
                    syncState = CloudBookcaseLedgerEntity.STATE_PENDING_DELETE,
                    updatedAtMs = 50_000L,
                ),
            )
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1306,
                    vid = 41000,
                    cid = 41001,
                    paragraphIndex = 3,
                    charOffset = 0,
                    legacyScrollPx = 0,
                    updatedAtMs = 60_000L,
                ),
            )

            val migrator = LegacyV1StorageMigrator(database, prefsRepo)
            val gap = migrator.inspectMigrationGap(InternalFileSaveSource(internalFilesDir))
            assertFalse("Cleanly migrated user must NOT be flagged as interrupted", gap.previousMigrationLikelyInterrupted)
            assertFalse(gap.shouldAutoRecoverBookshelf)
            assertFalse(gap.shouldAutoRecoverOfflineChapters)
            assertEquals(setOf(3003), gap.missingV1ProgressAids)

            val coordinator = LegacyMigrationCoordinator(
                appContext = context,
                applicationScope = backgroundScope,
                migrator = migrator,
                userPreferencesRepository = prefsRepo,
                assetRootsProvider = { listOf(internalFilesDir) },
            )
            coordinator.runAutomaticInternalMigrationCheck()

            // Only the dropped non-bookshelf reading progress (3003) was recovered;
            // user's intentional shelf removal (1587) & cache clear (41001) were 100% respected!
            assertEquals(1, coordinator.autoRecoveryNoticeFlow.value?.migratedReadingProgressCount)
            assertEquals(0, coordinator.autoRecoveryNoticeFlow.value?.migratedChaptersCount)
            assertEquals(0, coordinator.autoRecoveryNoticeFlow.value?.migratedBookshelfNovelsCount)
            assertFalse(database.novelDao().getNovelByAid(1587)!!.inBookshelf)
            assertNull(database.chapterContentDao().getChapterHeader(41001))
            assertEquals(77001, database.readingProgressDao().getProgressForNovel(3003)!!.cid)

            // Even manual import must respect cloud pending-delete tombstones!
            migrator.migrateFromSource(
                source = InternalFileSaveSource(internalFilesDir),
                mode = LegacyMigrationMode.MANUAL_IMPORT,
            )
            assertFalse("Pending-delete tombstone must prevent resurrecting 1587", database.novelDao().getNovelByAid(1587)!!.inBookshelf)
        }

    @Test
    fun v0ScrollProgressPicksNewestChapterResolvesViaRoomTocAndUpgradesUntouchedBuggyRowOnly() =
        runTest(UnconfinedTestDispatcher()) {
            val internalFilesDir = tempFolder.newFolder("v0_scroll_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }

            // No local saves/intro/*-volume.xml at all — resolution must work via live Room TOC!
            File(savesDir, "read_saves.wk8").writeText(
                listOf(
                    "55001,,200,,1000",
                    "55002,,700,,1000", // newest for 1587
                    "41001,,100,,1000",
                    "41005,,800,,1000", // newest for 1306
                    "66001,,100,,1000",
                    "66002,,900,,1000", // newest for 2002 (but 2002 already edited in v2!)
                ).joinToString("||"),
            )

            // Seed Room TOCs for 1587, 1306, 2002
            database.novelDao().upsertNovel(NovelEntity(aid = 1587, title = "无职转生", inBookshelf = true))
            database.novelDao().upsertNovel(NovelEntity(aid = 1306, title = "奇诺之旅", inBookshelf = true))
            database.novelDao().upsertNovel(NovelEntity(aid = 2002, title = "刀剑神域", inBookshelf = true))
            database.tocDao().upsertVolumes(
                listOf(
                    VolumeEntity(vid = 55000, aid = 1587, volumeOrder = 0, volumeTitle = "第一卷"),
                    VolumeEntity(vid = 41000, aid = 1306, volumeOrder = 0, volumeTitle = "第一卷"),
                    VolumeEntity(vid = 66000, aid = 2002, volumeOrder = 0, volumeTitle = "第一卷"),
                ),
            )
            database.tocDao().upsertChapters(
                listOf(
                    ChapterEntity(cid = 55001, vid = 55000, aid = 1587, chapterOrder = 0, chapterTitle = "序章"),
                    ChapterEntity(cid = 55002, vid = 55000, aid = 1587, chapterOrder = 1, chapterTitle = "第二章"),
                    ChapterEntity(cid = 41001, vid = 41000, aid = 1306, chapterOrder = 0, chapterTitle = "第一章"),
                    ChapterEntity(cid = 41005, vid = 41000, aid = 1306, chapterOrder = 4, chapterTitle = "第五章"),
                    ChapterEntity(cid = 66001, vid = 66000, aid = 2002, chapterOrder = 0, chapterTitle = "第一章"),
                    ChapterEntity(cid = 66002, vid = 66000, aid = 2002, chapterOrder = 1, chapterTitle = "第二章"),
                ),
            )

            // 1306 has untouched old-bug V0 progress stuck on oldest chapter 41001
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 1306,
                    vid = 41000,
                    cid = 41001,
                    volumeTitle = "第一卷",
                    chapterTitle = "第一章",
                    paragraphIndex = 0,
                    charOffset = 0,
                    legacyScrollPx = 100,
                    progressPermille = 100,
                    updatedAtMs = 10_000L,
                ),
            )
            // 2002 has real v2 reading progress (legacyScrollPx == 0) — MUST NOT be overwritten!
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = 2002,
                    vid = 66000,
                    cid = 66001,
                    volumeTitle = "第一卷",
                    chapterTitle = "第一章",
                    paragraphIndex = 3,
                    charOffset = 1,
                    legacyScrollPx = 0,
                    progressPermille = 250,
                    updatedAtMs = 20_000L,
                ),
            )

            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("v0_prefs.preferences_pb")
                },
            )
            val migrator = LegacyV1StorageMigrator(database, prefsRepo)
            val gap = migrator.inspectMigrationGap(InternalFileSaveSource(internalFilesDir))
            assertEquals(setOf(1587), gap.missingV0ProgressAids)
            assertEquals(setOf(1306), gap.outdatedV0ProgressAids)

            val report = migrator.migrateFromSource(
                source = InternalFileSaveSource(internalFilesDir),
                mode = LegacyMigrationMode.REPAIR_MERGE,
                repairPlan = LegacyRepairPlan.progressOnly(),
            )
            assertEquals(2, report.migratedReadingProgressCount)

            val p1587 = database.readingProgressDao().getProgressForNovel(1587)!!
            assertEquals(55002, p1587.cid)
            assertEquals("第二章", p1587.chapterTitle)
            assertEquals(700, p1587.legacyScrollPx)
            assertEquals(700, p1587.progressPermille)

            val p1306 = database.readingProgressDao().getProgressForNovel(1306)!!
            assertEquals(41005, p1306.cid)
            assertEquals("第五章", p1306.chapterTitle)
            assertEquals(800, p1306.legacyScrollPx)

            val p2002 = database.readingProgressDao().getProgressForNovel(2002)!!
            assertEquals(66001, p2002.cid)
            assertEquals(3, p2002.paragraphIndex)
            assertEquals(1, p2002.charOffset)
            assertEquals(0, p2002.legacyScrollPx)
        }

    @Test
    fun internalFileSaveSourceSkipsZeroBytePrimaryFileForNonEmptyFallback() {
        val primaryRoot = tempFolder.newFolder("primary_root")
        val fallbackRoot = tempFolder.newFolder("fallback_root")
        val primarySaves = File(primaryRoot, "saves").apply { mkdirs() }
        val fallbackSaves = File(fallbackRoot, "saves").apply { mkdirs() }

        // 0-byte placeholder in primary root vs real save in fallback root
        File(primarySaves, "read_saves_v1.wk8").writeText("")
        File(fallbackSaves, "read_saves_v1.wk8").writeText("1306:41000:41012:8:3")

        val source = InternalFileSaveSource(
            primaryInternalRoot = primaryRoot,
            fallbackExternalRoot = fallbackRoot,
        )
        assertTrue(source.hasAnyLegacySaveData())
        assertTrue(source.hasAnyLegacyProgressFiles())
        assertEquals("1306:41000:41012:8:3", source.readSavesRootFileUtf8("read_saves_v1.wk8"))
    }

    @Test
    fun postV3FastProgressCheckHealsNewlyResolvableV0ProgressAfterCloudTocSync() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val internalFilesDir = tempFolder.newFolder("post_v3_v0_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            File(savesDir, "read_saves.wk8").writeText("77002,,600,,1000")

            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("post_v3_prefs.preferences_pb")
                },
            )
            prefsRepo.markLegacyV1MigrationCompleted(UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION)

            val migrator = LegacyV1StorageMigrator(database, prefsRepo)
            val coordinator = LegacyMigrationCoordinator(
                appContext = context,
                applicationScope = backgroundScope,
                migrator = migrator,
                userPreferencesRepository = prefsRepo,
                assetRootsProvider = { listOf(internalFilesDir) },
            )

            // Cold start #1: TOC not synced yet -> fast check safely skips without error
            coordinator.runAutomaticInternalMigrationCheck()
            assertNull(coordinator.autoRecoveryNoticeFlow.value)

            // Cloud TOC later syncs for aid=7000 containing cid=77002
            database.novelDao().upsertNovel(NovelEntity(aid = 7000, title = "云端同步作品", inBookshelf = true))
            database.tocDao().upsertVolumes(listOf(VolumeEntity(vid = 77000, aid = 7000, volumeOrder = 0, volumeTitle = "第一卷")))
            database.tocDao().upsertChapters(
                listOf(ChapterEntity(cid = 77002, vid = 77000, aid = 7000, chapterOrder = 1, chapterTitle = "第二章")),
            )

            // Cold start #2: fast check resolves V0 cid=77002 -> aid=7000 and heals progress automatically!
            coordinator.runAutomaticInternalMigrationCheck()
            val progress7000 = database.readingProgressDao().getProgressForNovel(7000)!!
            assertEquals(77002, progress7000.cid)
            assertEquals(600, progress7000.legacyScrollPx)
            assertEquals(1, coordinator.autoRecoveryNoticeFlow.value?.migratedReadingProgressCount)
        }

    @Test
    fun failedMigrationNeverStampsCompletionVersionSoNextLaunchRetries() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val internalFilesDir = tempFolder.newFolder("retry_on_failure_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            File(savesDir, "settings.wk8").writeText("language::::TC")
            File(savesDir, "read_saves_v1.wk8").writeText("1306:41000:41001:4:2")

            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("retry_prefs.preferences_pb")
                },
            )

            // Simulate a transient I/O error mid-migration (must be caught and NOT stamp completion!)
            val realSource = InternalFileSaveSource(internalFilesDir)
            val failingSource = object : LegacyV1SaveSource by realSource {
                override fun listSavesSubfolderFileNames(subFolder: String): List<String> {
                    throw java.io.IOException("Simulated transient storage I/O error")
                }
            }
            val failingCoordinator = LegacyMigrationCoordinator(
                appContext = context,
                applicationScope = backgroundScope,
                migrator = LegacyV1StorageMigrator(database, prefsRepo),
                userPreferencesRepository = prefsRepo,
                assetRootsProvider = { listOf(internalFilesDir) },
                customInternalSourceProvider = { failingSource },
            )
            failingCoordinator.runAutomaticInternalMigrationCheck()
            // Must NOT stamp completion version after failure!
            assertEquals(0, prefsRepo.preferencesFlow.first().legacyV1InternalMigrationVersion)

            // Next launch with healthy storage retries and succeeds, stamping CURRENT_V1_MIGRATION_VERSION!
            val healthyCoordinator = LegacyMigrationCoordinator(
                appContext = context,
                applicationScope = backgroundScope,
                migrator = LegacyV1StorageMigrator(database, prefsRepo),
                userPreferencesRepository = prefsRepo,
                assetRootsProvider = { listOf(internalFilesDir) },
            )
            healthyCoordinator.runAutomaticInternalMigrationCheck()
            assertEquals(
                UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
                prefsRepo.preferencesFlow.first().legacyV1InternalMigrationVersion,
            )
            assertEquals(41001, database.readingProgressDao().getProgressForNovel(1306)!!.cid)
        }

    @Test
    fun manualInternalRecovery_ignoresConcurrentDuplicateTriggerUntilFirstFinishes() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val internalFilesDir = tempFolder.newFolder("manual_mutex_files")
            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            File(savesDir, "read_saves_v1.wk8").writeText("1306:41000:41001:4:2")

            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("manual_mutex_prefs.preferences_pb")
                },
            )

            val enteredLatch = java.util.concurrent.CountDownLatch(1)
            val releaseLatch = java.util.concurrent.CountDownLatch(1)
            val realSource = InternalFileSaveSource(internalFilesDir)
            val gatedSource = object : LegacyV1SaveSource by realSource {
                override fun listSavesSubfolderFileNames(subFolder: String): List<String> {
                    enteredLatch.countDown()
                    assertTrue("Timed out waiting for releaseLatch", releaseLatch.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    return realSource.listSavesSubfolderFileNames(subFolder)
                }
            }

            val appScope = kotlinx.coroutines.CoroutineScope(
                kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
            )
            try {
                val coordinator = LegacyMigrationCoordinator(
                    appContext = context,
                    applicationScope = appScope,
                    migrator = LegacyV1StorageMigrator(database, prefsRepo),
                    userPreferencesRepository = prefsRepo,
                    assetRootsProvider = { listOf(internalFilesDir) },
                    customInternalSourceProvider = { gatedSource },
                )

                val firstJob = coordinator.startManualInternalRecovery()
                assertTrue("First manual recovery trigger should launch a Job", firstJob != null)
                assertTrue(
                    "Timed out waiting for migration to enter source read",
                    enteredLatch.await(5, java.util.concurrent.TimeUnit.SECONDS),
                )

                // Concurrent duplicate triggers must be ignored while the first run holds manualOperationMutex.
                assertNull(coordinator.startManualInternalRecovery())
                assertNull(coordinator.startManualSafImport(Uri.parse("content://example.test/tree/wenku8")))

                releaseLatch.countDown()
                firstJob!!.join()

                assertTrue(coordinator.manualImportOutcomeFlow.value is LegacyManualImportOutcome.Completed)
                assertNull(coordinator.progressFlow.value)

                // Once the first run finishes, subsequent manual triggers are accepted again.
                val secondJob = coordinator.startManualInternalRecovery()
                assertTrue("Subsequent manual recovery trigger should succeed after unlock", secondJob != null)
                secondJob!!.join()
                assertTrue(coordinator.manualImportOutcomeFlow.value is LegacyManualImportOutcome.Completed)
            } finally {
                releaseLatch.countDown()
                appScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            }
        }

    @Test
    fun clearingMigratedChaptersDeletesAppPrivateLegacyXmlsAndPreventsFalseMigrationGap() =
        runTest(UnconfinedTestDispatcher()) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val internalFilesDir = tempFolder.newFolder("clear_legacy_internal_files")
            val externalFallbackDir = tempFolder.newFolder("clear_legacy_external_fallback")
            val cacheDir = tempFolder.newFolder("clear_legacy_cache")

            val savesDir = File(internalFilesDir, "saves").apply { mkdirs() }
            val introDir = File(savesDir, "intro").apply { mkdirs() }
            val novelDir = File(savesDir, "novel").apply { mkdirs() }
            val externalNovelDir = File(externalFallbackDir, "saves/novel").apply { mkdirs() }

            File(savesDir, "bookshelf_local.wk8").writeText("1306")
            File(introDir, "1306-intro.xml").writeText(
                """
                <metadata>
                <data name="Title" aid="1306"><![CDATA[奇诺之旅]]></data>
                <data name="Author" value="时雨泽惠一"/>
                </metadata>
                """.trimIndent(),
            )
            File(introDir, "1306-volume.xml").writeText(
                """
                <package>
                <volume vid="41000"><![CDATA[第一卷]]>
                <chapter cid="41001"><![CDATA[第一章]]></chapter>
                <chapter cid="41002"><![CDATA[第二章]]></chapter>
                <chapter cid="41003"><![CDATA[第三章]]></chapter>
                <chapter cid="41004"><![CDATA[第四章]]></chapter>
                </volume>
                </package>
                """.trimIndent(),
            )
            val xml41001 = File(novelDir, "41001.xml").apply { writeText("第一章正文内容") }
            val xml41002 = File(novelDir, "41002.xml").apply { writeText("第二章正文内容") }
            val xml41003 = File(novelDir, "41003.xml").apply { writeText("第三章正文内容") }
            val externalXml41001 = File(externalNovelDir, "41001.xml").apply { writeText("外部存储副本") }

            val prefsRepo = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    tempFolder.newFile("clear_legacy_prefs.preferences_pb")
                },
            )
            val migrator = LegacyV1StorageMigrator(database, prefsRepo)
            val coordinator = LegacyMigrationCoordinator(
                appContext = context,
                applicationScope = backgroundScope,
                migrator = migrator,
                userPreferencesRepository = prefsRepo,
                assetRootsProvider = { listOf(internalFilesDir) },
            )

            // 1. Complete initial internal migration -> all 3 chapters migrated, zero gap reported.
            coordinator.runAutomaticInternalMigrationCheck()
            assertEquals(3, database.chapterContentDao().getCachedChapterIdsForNovel(1306).size)
            val syncedGap = migrator.inspectMigrationGap(InternalFileSaveSource(internalFilesDir))
            assertEquals(0, syncedGap.missingOfflineChapterCount)
            assertFalse(syncedGap.hasAnyRecoverableGapForManualImport)

            // Seed an unmigrated legacy XML (41004.xml, NOT in Room) to verify cache clear never
            // deletes unmigrated legacy files!
            val unmigratedXml41004 = File(novelDir, "41004.xml").apply { writeText("尚未迁移的第四章") }

            val storageRepo = StorageAndCacheRepository(
                database = database,
                cacheRootProvider = { cacheDir },
                assetRootsProvider = { listOf(internalFilesDir, externalFallbackDir) },
                ioDispatcher = UnconfinedTestDispatcher(testScheduler),
            )

            // 2. Delete chapter 41001 via Custom Cache Clean -> deletes Room row & app-private
            //    saves/novel/41001.xml, while keeping external /sdcard/wenku8 copy untouched!
            val expectedXml41001Bytes = xml41001.length()
            val customCleanRes = storageRepo.runCustomCacheClean(
                CustomCacheCleanRequest(selectedChapterCids = setOf(41001, 41004)),
            )
            assertEquals(1, customCleanRes.deletedChaptersCount)
            assertEquals(1, customCleanRes.deletedFileCount)
            assertTrue(customCleanRes.reclaimedBytes >= expectedXml41001Bytes)
            assertNull(database.chapterContentDao().getChapterHeader(41001))
            assertFalse("App-private legacy XML must be removed on cache clear (#282)", xml41001.exists())
            assertTrue("External fallback XML must never be modified", externalXml41001.exists())
            assertTrue("Unmigrated legacy XML not in Room must remain untouched", unmigratedXml41004.exists())
            assertTrue("Unselected chapter XML must remain untouched", xml41002.exists())
            assertTrue("Unselected chapter XML must remain untouched", xml41003.exists())

            // 3. Delete chapter 41002 via direct single-chapter clear, and remove the unmigrated fixture.
            unmigratedXml41004.delete()
            val singleClearRes = storageRepo.clearCachedChapters(listOf(41002))
            assertEquals(1, singleClearRes.deletedChaptersCount)
            assertFalse("App-private legacy XML must be removed on single-chapter clear (#282)", xml41002.exists())
            assertTrue("Remaining cached chapter XML must stay", xml41003.exists())

            // 4. Re-scanning internal storage reports ZERO missing chapters and manual recovery
            //    does NOT resurrect 41001 or 41002!
            val gapAfterClean = migrator.inspectMigrationGap(InternalFileSaveSource(internalFilesDir))
            assertEquals(0, gapAfterClean.missingOfflineChapterCount)
            assertFalse(gapAfterClean.hasAnyRecoverableGapForManualImport)

            val manualReport = migrator.migrateFromSource(
                source = InternalFileSaveSource(internalFilesDir),
                mode = LegacyMigrationMode.MANUAL_IMPORT,
            )
            assertEquals(0, manualReport.migratedChaptersCount)
            assertEquals(listOf(41003), database.chapterContentDao().getCachedChapterIdsForNovel(1306))
        }
}
