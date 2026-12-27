package org.mewx.wenku8.reader.engine

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import org.mewx.wenku8.ui.reader.buildWenku8WebChapterUrl
import org.mewx.wenku8.util.DigestUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderEngineV2Test {

    private lateinit var database: Wenku8Database
    private lateinit var testScope: CoroutineScope
    private lateinit var tocSyncRepository: NovelTocSyncRepository
    private lateinit var fakeGateway: FakeReaderEngineGateway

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

        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        tocSyncRepository = NovelTocSyncRepository(database)
        fakeGateway = FakeReaderEngineGateway()
    }

    @After
    fun tearDown() {
        testScope.cancel()
        database.close()
    }

    @Test
    fun wenkuChapterParser_normalizesIndentationExtractsInlineImagesAndSearchesParagraphs(): Unit {
        val rawDoText = buildString {
            append("\uFEFF第一卷 序章\r\n")
            append("\r\n")
            append("　　罗伦斯驾驶着装满麦子的马车穿过金黄的原野。\r\n")
            append("    「咱可是被奉为神明的贤狼赫萝！」\r\n")
            append("傍晚微风吹拂<!--image-->http://pic.wenku8.cn/pictures/0/5/101/001.jpg<!--image-->麦浪轻轻摇曳<!--image-->http://pic.wenku8.cn/pictures/0/5/101/002.jpg<!--image-->远方钟声响起。\r\n")
        }

        val ast = WenkuChapterParser.parse(
            rawChapterText = rawDoText,
            aid = 5,
            vid = 10,
            cid = 101,
            volumeTitle = "第一卷",
            chapterTitle = "序章",
        )

        assertFalse(ast.isDedicatedIllustrationChapter)
        assertEquals(8, ast.blocks.size)
        assertEquals(2, ast.illustrationBlocks.size)

        val title = ast.blocks[0] as ChapterBlock.TitleBlock
        assertEquals(0, title.blockIndex)
        assertEquals("第一卷 序章", title.title)

        val narration = ast.blocks[1] as ChapterBlock.ParagraphBlock
        assertEquals(1, narration.blockIndex)
        assertFalse(narration.isDialogue)
        assertEquals("罗伦斯驾驶着装满麦子的马车穿过金黄的原野。", narration.text)
        // Must normalize existing U+3000 without double-indenting into 4 full-width spaces.
        assertEquals("\u3000\u3000罗伦斯驾驶着装满麦子的马车穿过金黄的原野。", narration.formattedText)

        val dialogue = ast.blocks[2] as ChapterBlock.ParagraphBlock
        assertTrue(dialogue.isDialogue)
        assertEquals("「咱可是被奉为神明的贤狼赫萝！」", dialogue.text)

        val beforeImg = ast.blocks[3] as ChapterBlock.ParagraphBlock
        assertEquals("傍晚微风吹拂", beforeImg.text)

        val img0 = ast.blocks[4] as ChapterBlock.IllustrationBlock
        assertEquals(0, img0.imageIndexInChapter)
        assertEquals("http://pic.wenku8.cn/pictures/0/5/101/001.jpg", img0.imageUrl)

        val midText = ast.blocks[5] as ChapterBlock.ParagraphBlock
        assertEquals("麦浪轻轻摇曳", midText.text)

        val img1 = ast.blocks[6] as ChapterBlock.IllustrationBlock
        assertEquals(1, img1.imageIndexInChapter)
        assertEquals("http://pic.wenku8.cn/pictures/0/5/101/002.jpg", img1.imageUrl)

        val afterImg1 = ast.blocks[7] as ChapterBlock.ParagraphBlock
        assertEquals("远方钟声响起。", afterImg1.text)
    }

    @Test
    fun wenkuChapterParser_preservesTrailingTextAfterImageAndFindsSearchMatches(): Unit {
        val raw = "第一卷 第一话\n前段<!--image-->http://pic.wenku8.cn/a.jpg<!--image-->后段出现了贤狼赫萝的身影。"
        val ast = WenkuChapterParser.parse(
            rawChapterText = raw,
            aid = 5,
            vid = 10,
            cid = 102,
            volumeTitle = "第一卷",
            chapterTitle = "第一话",
        )
        assertEquals(4, ast.blocks.size)
        val trailing = ast.blocks[3] as ChapterBlock.ParagraphBlock
        assertEquals("后段出现了贤狼赫萝的身影。", trailing.text)

        val matches = ast.findOccurrences("贤狼赫萝")
        assertEquals(1, matches.size)
        assertEquals(3, matches.first().blockIndex)
        assertEquals(5, matches.first().startCharOffset)
    }

    @Test
    fun staticLayoutPaginator_enforcesCjkKinsokuShoriAndJustificationAcrossDeterministicWidths(): Unit {
        // Construct a paragraph specifically engineered so naive 10-cell breaking would place
        // closing punctuation `。」` at the start of line 2 and leave opening bracket `「` hanging
        // alone at the end of line 2!
        // With `fontSizePx = 20f` and `contentWidthPx = 200` (10 full-width CJK cells per line):
        // formattedText = "　　一二三四五六七八。」九十甲乙丙丁戊「己庚辛壬！」"
        // Naive 10-cell split:
        //   [0..10): "　　一二三四五六七八" -> next line starts with '。' (FORBIDDEN!)
        val trickyProse = buildString {
            append("第一卷 禁则测试\n")
            append("一二三四五六七八。」九十甲乙丙丁戊「己庚辛壬！」\n")
            append("甲乙丙丁戊己庚辛，壬癸子丑寅卯辰巳（午未申酉戌亥）。")
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = trickyProse,
            aid = 1,
            vid = 1,
            cid = 1,
            volumeTitle = "第一卷",
            chapterTitle = "禁则测试",
        )

        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val defaultConfig = ReaderLayoutConfig(
            viewportWidthPx = 240,
            viewportHeightPx = 900,
            fontSizePx = 20f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f, // contentWidthPx = 200 -> exactly 10 CJK cells max per line
        )
        assertFalse("Justification must default to off (#284)", defaultConfig.justifyText)

        // 1. Default (justifyText = false): Kinsoku is strictly enforced while extra letter spacing stays 0f.
        val unjustifiedLayout = paginator.paginate(ast, defaultConfig)
        val unjustifiedLines = unjustifiedLayout.pages
            .flatMap { it.elements }
            .filterIsInstance<ReaderPageElement.TextLine>()

        assertTrue(unjustifiedLines.size >= 5)
        for (line in unjustifiedLines) {
            if (!line.isParagraphFirstLine) {
                val firstChar = line.text.first()
                assertFalse(
                    "Line '${line.text}' illegally started with Kinsoku char '$firstChar'",
                    StaticLayoutPaginator.isForbiddenLineStartChar(firstChar),
                )
            }
            if (!line.isParagraphLastLine) {
                val lastChar = line.text.last()
                assertFalse(
                    "Line '${line.text}' illegally ended with hanging opening bracket '$lastChar'",
                    StaticLayoutPaginator.isForbiddenLineEndChar(lastChar),
                )
            }
            assertEquals(
                "Unjustified line '${line.text}' must keep 0f extraLetterSpacingPx",
                0f,
                line.extraLetterSpacingPx,
                0.0001f,
            )
        }

        // 2. Opt-in justification (justifyText = true): preserves identical line breaks & page count,
        // distributes trailing slack across visible content gaps (excluding leading \u3000\u3000
        // paragraph indentation), and keeps paragraph-ending lines unjustified.
        val justifiedLayout = paginator.paginate(ast, defaultConfig.copy(justifyText = true))
        val justifiedLines = justifiedLayout.pages
            .flatMap { it.elements }
            .filterIsInstance<ReaderPageElement.TextLine>()

        assertEquals(unjustifiedLayout.pages.size, justifiedLayout.pages.size)
        assertEquals(unjustifiedLines.map { it.text }, justifiedLines.map { it.text })
        assertTrue(justifiedLines.any { !it.isParagraphLastLine && it.extraLetterSpacingPx > 0f })
        assertTrue(justifiedLines.filter { it.isParagraphLastLine }.all { it.extraLetterSpacingPx == 0f })

        val justifiedFirstLine = justifiedLines.first {
            it.isParagraphFirstLine && !it.isParagraphLastLine && it.text.startsWith("\u3000\u3000") && it.extraLetterSpacingPx > 0f
        }
        val contentCharCount = justifiedFirstLine.text.length - 2
        val expectedSlackPx = defaultConfig.singleColumnWidthPx.toFloat() - (justifiedFirstLine.text.length * 20f)
        val expectedExtraSpacing = (expectedSlackPx / (contentCharCount - 1).toFloat())
            .coerceIn(0f, 20f * 0.28f)
        assertEquals(
            "First-line justification must distribute slack across visible content chars without stretching leading \\u3000\\u3000",
            expectedExtraSpacing,
            justifiedFirstLine.extraLetterSpacingPx,
            0.01f,
        )
    }

    @Test
    fun chapterWindowBuffer_togglingJustifyTextReflowsInMemoryAndPreservesAnchorAndPageCount(): Unit = runBlocking {
        val aid = 7001
        val vid = 7010
        val cid = 7011
        val longBody = buildString {
            append("第一卷 对齐测试\n")
            repeat(22) { idx ->
                append("第${idx + 1}段一二三四五六七八。」九十甲乙丙丁戊「己庚辛壬！」用来验证两端对齐切换前后页码与锚点保持不变。\n")
            }
        }
        database.novelDao().upsertNovel(NovelEntity(aid = aid, title = "对齐测试轻小说"))
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = vid,
                    volumeTitle = "第一卷",
                    chapters = listOf(ParsedChapterToc(cid = cid, chapterTitle = "对齐测试")),
                ),
            ),
        )
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = cid,
                aid = aid,
                contentLang = "SC",
                contentText = longBody,
                byteLength = longBody.toByteArray().size,
                imageUrlsJson = "[]",
                imageCount = 0,
                sha256Checksum = DigestUtils.sha256Hex(longBody),
                downloadedAtMs = 1_000L,
            ),
        )

        val buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )
        val baseConfig = ReaderLayoutConfig(
            viewportWidthPx = 280,
            viewportHeightPx = 360,
            fontSizePx = 20f,
            lineDistancePx = 8f,
            paragraphDistancePx = 14f,
            pageEdgeDistancePx = 20f,
            justifyText = false,
        )

        buffer.openChapter(cid = cid, initialAnchor = ReadingAnchor(), layoutConfig = baseConfig)
        val initialSnap = buffer.snapshotFlow.value
        assertTrue("Expected multi-page chapter", initialSnap.currentPageCount >= 3)

        buffer.onVirtualPageSettled(initialSnap.prevPageCount + 1)
        val midSnap = buffer.snapshotFlow.value
        val anchorBeforeToggle = midSnap.activeReaderPage?.startAnchor
        assertNotNull(anchorBeforeToggle)
        val initialLines = (midSnap.currentSlot as ChapterWindowSlot.Loaded)
            .layout.pages.flatMap { it.elements }.filterIsInstance<ReaderPageElement.TextLine>()
        assertTrue(initialLines.all { it.extraLetterSpacingPx == 0f })

        val justifiedSnap = buffer.updateLayoutConfig(baseConfig.copy(justifyText = true))
        assertEquals(midSnap.currentPageCount, justifiedSnap.currentPageCount)
        assertEquals(anchorBeforeToggle, justifiedSnap.activeReaderPage?.startAnchor)
        val justifiedLines = (justifiedSnap.currentSlot as ChapterWindowSlot.Loaded)
            .layout.pages.flatMap { it.elements }.filterIsInstance<ReaderPageElement.TextLine>()
        assertTrue(justifiedLines.any { !it.isParagraphLastLine && it.extraLetterSpacingPx > 0f })

        val revertedSnap = buffer.updateLayoutConfig(baseConfig.copy(justifyText = false))
        assertEquals(midSnap.currentPageCount, revertedSnap.currentPageCount)
        assertEquals(anchorBeforeToggle, revertedSnap.activeReaderPage?.startAnchor)
        val revertedLines = (revertedSnap.currentSlot as ChapterWindowSlot.Loaded)
            .layout.pages.flatMap { it.elements }.filterIsInstance<ReaderPageElement.TextLine>()
        assertTrue(revertedLines.all { it.extraLetterSpacingPx == 0f })
    }

    @Test
    fun staticLayoutPaginator_placesInlineImageWhenSpaceAllowsAndFullBleedWhenTightOrDedicatedGallery(): Unit {
        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val config = ReaderLayoutConfig(
            viewportWidthPx = 400,
            viewportHeightPx = 800,
            fontSizePx = 20f,
            lineDistancePx = 8f,
            paragraphDistancePx = 14f,
            pageEdgeDistancePx = 20f,
        )

        // 1. Short opening paragraph + 1 inline image -> fits inline on Page 0!
        val inlineAst = WenkuChapterParser.parse(
            rawChapterText = "第一卷 序章\n短短一句话。\n<!--image-->http://pic.wenku8.cn/inline.jpg<!--image-->",
            aid = 1,
            vid = 1,
            cid = 10,
            volumeTitle = "第一卷",
            chapterTitle = "序章",
        )
        val inlineLayout = paginator.paginate(inlineAst, config)
        assertEquals(1, inlineLayout.pages.size)
        val inlineSlot = inlineLayout.pages[0].elements.filterIsInstance<ReaderPageElement.ImageSlot>().single()
        assertFalse(inlineSlot.isFullBleedArtbookSlot)
        assertFalse(inlineLayout.pages[0].isFullBleedArtbookPage)

        // 2. Long prose filling ~85% of Page 0 + image -> remainingHeight < minInlineImageHeight ->
        //    pushes image onto a dedicated Full-Bleed Artbook Page (Page 1)!
        val denseParagraphs = (1..14).joinToString("\n") {
            "这是第${it}段测试文字，用来填满当前页面的大部分高度以确保插图不会被挤压变形。"
        }
        val tightAst = WenkuChapterParser.parse(
            rawChapterText = "第一卷 第一章\n$denseParagraphs\n<!--image-->http://pic.wenku8.cn/plate.jpg<!--image-->",
            aid = 1,
            vid = 1,
            cid = 11,
            volumeTitle = "第一卷",
            chapterTitle = "第一章",
        )
        val tightLayout = paginator.paginate(tightAst, config)
        assertTrue(tightLayout.pages.size >= 2)
        val artbookPage = tightLayout.pages.first { page ->
            page.elements.any { it is ReaderPageElement.ImageSlot }
        }
        assertTrue(artbookPage.isFullBleedArtbookPage)
        val fullSlot = artbookPage.elements.filterIsInstance<ReaderPageElement.ImageSlot>().single()
        assertTrue(fullSlot.isFullBleedArtbookSlot)

        // 3. Dedicated `<chapter>插图</chapter>` gallery -> Page 0 combines the chapter heading
        //    AND the first illustration (never a title-only Page 0!), while every illustration
        //    still gets its own Artbook Page (`pages.size == 2` for 2 images).
        val galleryAst = WenkuChapterParser.parse(
            rawChapterText = "第一卷 插图\n<!--image-->http://pic.wenku8.cn/p1.jpg<!--image-->\n<!--image-->http://pic.wenku8.cn/p2.jpg<!--image-->",
            aid = 1,
            vid = 1,
            cid = 12,
            volumeTitle = "第一卷",
            chapterTitle = "插图",
        )
        assertTrue(galleryAst.isDedicatedIllustrationChapter)
        assertTrue(galleryAst.isPureIllustrationContent)
        val galleryLayout = paginator.paginate(galleryAst, config)
        assertEquals(2, galleryLayout.pages.size)
        assertTrue(galleryLayout.pages[0].elements.any { it is ReaderPageElement.TitleLine })
        assertTrue(galleryLayout.pages[0].elements.any { it is ReaderPageElement.ImageSlot })
        val artbookPages = galleryLayout.pages.filter { it.isFullBleedArtbookPage }
        assertEquals(2, artbookPages.size)

        // Vertical Bunkobon (`竖排右翻`) also places the first illustration on Page 0 beside the title column!
        val verticalGalleryLayout = paginator.paginate(
            galleryAst,
            config.copy(isVerticalBunkobon = true),
        )
        assertEquals(2, verticalGalleryLayout.pages.size)
        assertTrue(
            verticalGalleryLayout.pages[0].elements.any {
                it is ReaderPageElement.VerticalColumn && it.isTitleColumn
            },
        )
        assertTrue(verticalGalleryLayout.pages[0].elements.any { it is ReaderPageElement.ImageSlot })
    }

    @Test
    fun simplifiedAndTraditionalIllustrationChapters_areDetectedAcrossTitleAndContentForms() {
        val positiveTitles = listOf(
            "插图",
            "插圖",
            "插画",
            "插畫",
            "彩页",
            "彩頁",
            "口绘",
            "口繪",
            "第一卷 插图",
            "第一卷 插圖",
            "第二卷插圖",
            "【彩頁】",
            "插圖1",
            "Illustrations",
        )
        for (title in positiveTitles) {
            assertTrue(
                "Expected '$title' to be recognized as an illustration chapter",
                org.mewx.wenku8.data.local.db.entity.ChapterEntity.isIllustrationChapterTitle(title),
            )
        }

        val negativeProseTitles = listOf(
            "第一章 少女的插画日记",
            "第二章 彩页背后的秘密",
            "第三章 插图画家的独白",
            "序章",
        )
        for (title in negativeProseTitles) {
            assertFalse(
                "Expected prose chapter '$title' NOT to be misclassified as illustration-only",
                org.mewx.wenku8.data.local.db.entity.ChapterEntity.isIllustrationChapterTitle(title),
            )
        }

        // Content-based pure-illustration detection works even when a chapter has an unusual title!
        val untitledGalleryAst = WenkuChapterParser.parse(
            rawChapterText = "第一卷 特典\n<!--image-->https://pic.wenku8.com/pictures/1/p1.jpg<!--image-->",
            aid = 1,
            vid = 1,
            cid = 99,
            volumeTitle = "第一卷",
            chapterTitle = "特典",
        )
        assertTrue(untitledGalleryAst.isPureIllustrationContent)
    }

    @Test
    fun staticLayoutPaginator_supportsVerticalBunkobonAndPreservesReadingAnchorAcrossFontReflows(): Unit {
        val longChapter = buildString {
            append("第一卷 琥珀色的旅途\n")
            for (idx in 1..40) {
                append("第${idx}段：「旅途漫长——但只要车轮仍在转动……终会抵达北方的故乡。」罗伦斯望着远方说道。\n")
            }
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = longChapter,
            aid = 5,
            vid = 10,
            cid = 101,
            volumeTitle = "第一卷",
            chapterTitle = "琥珀色的旅途",
        )

        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val smallFontConfig = ReaderLayoutConfig(
            viewportWidthPx = 420,
            viewportHeightPx = 780,
            fontSizePx = 16f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )
        val largeFontConfig = smallFontConfig.copy(fontSizePx = 30f)

        val smallLayout = paginator.paginate(ast, smallFontConfig)
        val largeLayout = paginator.paginate(ast, largeFontConfig)
        assertTrue(largeLayout.pages.size > smallLayout.pages.size * 2)

        // Pick a middle page in 16px layout, capture its exact ReadingAnchor, reflow to 30px,
        // and verify the resolved page contains that exact anchor AND reflowing back to 16px
        // returns to the exact original page index!
        val midPageIndex = smallLayout.pages.size / 2
        val lockedAnchor = smallLayout.pages[midPageIndex].startAnchor

        val resolvedInLarge = largeLayout.resolvePageIndexForAnchor(lockedAnchor)
        val largePage = largeLayout.pages[resolvedInLarge]
        assertTrue(lockedAnchor >= largePage.startAnchor && lockedAnchor <= largePage.endAnchor)

        val roundTripSmallIndex = smallLayout.resolvePageIndexForAnchor(lockedAnchor)
        assertEquals(midPageIndex, roundTripSmallIndex)

        // Also switch into Mode 5 `日式文库竖排` (`isVerticalBunkobon = true`) and verify RTL columns,
        // vertical punctuation mapping (`「」→﹁﹂`, `—→︱`, `…→⋮`), and anchor resolution!
        val verticalConfig = smallFontConfig.copy(isVerticalBunkobon = true)
        val verticalLayout = paginator.paginate(ast, verticalConfig)
        val firstPageColumns = verticalLayout.pages.first().elements
            .filterIsInstance<ReaderPageElement.VerticalColumn>()
        assertTrue(firstPageColumns.size >= 3)
        for (i in 0 until firstPageColumns.lastIndex) {
            assertTrue(
                "Expected RTL columns to move right-to-left (`centerXPx` decreasing)",
                firstPageColumns[i].centerXPx > firstPageColumns[i + 1].centerXPx,
            )
        }
        val allVerticalText = verticalLayout.pages
            .flatMap { it.elements }
            .filterIsInstance<ReaderPageElement.VerticalColumn>()
            .joinToString("") { it.verticalText }
        assertTrue(allVerticalText.contains('﹁'))
        assertTrue(allVerticalText.contains('﹂'))
        assertTrue(allVerticalText.contains('︱'))
        assertTrue(allVerticalText.contains('⋮'))

        val resolvedInVertical = verticalLayout.resolvePageIndexForAnchor(lockedAnchor)
        val verticalPage = verticalLayout.pages[resolvedInVertical]
        assertTrue(lockedAnchor >= verticalPage.startAnchor && lockedAnchor <= verticalPage.endAnchor)
    }

    @Test
    fun chapterWindowBuffer_loadsOfflineFirstPrefetchesAt70PercentAndShiftsAcrossVolumeBoundaries(): Unit = runBlocking {
        val aid = 5
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                contentLang = Wenku8API.AppLanguage.SC.name,
                title = "狼与香辛料",
                metaSyncedAtMs = 1_000L,
            ),
        )
        // Deliberately use non-monotonic volume IDs (vid = 500 for Volume 1, vid = 120 for Volume 2)
        // to prove `TocDao.getOrderedChaptersWithVolume` orders strictly by `volume_order`!
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 500,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 1001, chapterTitle = "第一话 离线已缓存"),
                        ParsedChapterToc(cid = 1002, chapterTitle = "第二话 70%预加载"),
                    ),
                ),
                ParsedVolumeToc(
                    vid = 120,
                    volumeTitle = "第二卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 2001, chapterTitle = "第一话 跨卷无缝翻页"),
                    ),
                ),
            ),
        )

        // Pre-seed ONLY cid = 1001 in Room `chapter_contents` (~4 pages at 22px font).
        val ch1Body = buildMultiPageChapter("第一卷", "第一话 离线已缓存", paragraphCount = 18)
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 1001,
                aid = aid,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = ch1Body,
                byteLength = ch1Body.toByteArray().size,
                sha256Checksum = DigestUtils.sha256Hex(ch1Body),
                downloadedAtMs = 3_000L,
            ),
        )

        fakeGateway.remoteChapters[1002] = buildMultiPageChapter("第一卷", "第二话 70%预加载", paragraphCount = 14)
        fakeGateway.remoteChapters[2001] = buildMultiPageChapter("第二卷", "第一话 跨卷无缝翻页", paragraphCount = 12)

        val buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val config = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 22f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )

        // 1. Open cached Chapter 1001 at Page 0: zero network calls!
        val initialSnap = buffer.openChapter(cid = 1001, layoutConfig = config)
        assertEquals(emptyList<Int>(), fakeGateway.requestedCids)
        assertEquals(null, initialSnap.prevSlot)
        assertTrue(initialSnap.currentSlot is ChapterWindowSlot.Loaded)
        assertTrue(initialSnap.currentPageCount >= 3)
        assertTrue(initialSnap.nextSlot is ChapterWindowSlot.Unloaded)

        // 2. Settle at >= 70% of Chapter 1001 -> triggers automatic pre-fetch + pre-pagination of 1002
        //    AND caches 1002 into Room `chapter_contents`!
        val lastPageOfCh1 = initialSnap.currentPageCount - 1
        val afterPrefetchSnap = buffer.onVirtualPageSettled(lastPageOfCh1)
        assertEquals(listOf(1002), fakeGateway.requestedCids)
        assertTrue(afterPrefetchSnap.nextSlot is ChapterWindowSlot.Loaded)
        assertNotNull(database.chapterContentDao().loadChapterTextSafely(1002))

        // 3. Swipe 1 page past the end of Chapter 1001 -> lands on Page 0 of Chapter 1002 seamlessly!
        val ch2FirstVirtualPage = afterPrefetchSnap.prevPageCount + afterPrefetchSnap.currentPageCount
        val shiftedToCh2 = buffer.onVirtualPageSettled(ch2FirstVirtualPage)
        assertEquals(1002, shiftedToCh2.activeChapter?.cid)
        assertEquals(0, shiftedToCh2.activePageIndexInCurrentChapter)
        assertEquals(1001, shiftedToCh2.prevSlot?.chapter?.cid)
        assertEquals(2001, shiftedToCh2.nextSlot?.chapter?.cid)
        assertEquals(120, shiftedToCh2.nextSlot?.chapter?.vid)

        // 4. Advance to >= 70% of Chapter 1002 -> pre-fetches Volume 2 Chapter 2001 (`vid = 120`),
        //    then swipe across the volume boundary into 2001!
        val lastVirtualOfCh2 = shiftedToCh2.prevPageCount + shiftedToCh2.currentPageCount - 1
        val ch2NearEnd = buffer.onVirtualPageSettled(lastVirtualOfCh2)
        assertTrue(ch2NearEnd.nextSlot is ChapterWindowSlot.Loaded)
        val shiftedToVol2 = buffer.onVirtualPageSettled(lastVirtualOfCh2 + 1)
        assertEquals(2001, shiftedToVol2.activeChapter?.cid)
        assertEquals("第二卷", shiftedToVol2.activeChapter?.volumeTitle)

        // 5. Swipe 1 page backward (`shiftedToVol2.prevPageCount - 1`) -> shifts back to 1002's FINAL page!
        val shiftedBackToCh2 = buffer.onVirtualPageSettled(shiftedToVol2.prevPageCount - 1)
        assertEquals(1002, shiftedBackToCh2.activeChapter?.cid)
        assertEquals(
            shiftedBackToCh2.currentPageCount - 1,
            shiftedBackToCh2.activePageIndexInCurrentChapter,
        )

        // 6. Live font-size reflow (`22px -> 30px`) runs purely in memory without extra network calls!
        val networkCallsBeforeReflow = fakeGateway.requestedCids.size
        val anchorBeforeReflow = shiftedBackToCh2.activeReaderPage!!.startAnchor
        val reflowedSnap = buffer.updateLayoutConfig(
            newConfig = config.copy(fontSizePx = 30f),
            lockedAnchorOverride = anchorBeforeReflow,
        )
        assertEquals(networkCallsBeforeReflow, fakeGateway.requestedCids.size)
        val reflowedPage = reflowedSnap.activeReaderPage!!
        assertTrue(anchorBeforeReflow >= reflowedPage.startAnchor && anchorBeforeReflow <= reflowedPage.endAnchor)

        buffer.close()
    }

    @Test
    fun cachedChapterOpen_emitsSingleLoadedSnapshot_andIgnoresStaleCoordinateRevisionSettle() = runBlocking {
        val aid = 4100
        database.novelDao().upsertNovel(
            NovelEntity(
                aid = aid,
                title = "防闪烁与防双跳测试作品",
                metaSyncedAtMs = 1_000L,
            ),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 10,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 1001, chapterTitle = "第一章 长篇正文"),
                        ParsedChapterToc(cid = 1002, chapterTitle = "第二章 后记"),
                        ParsedChapterToc(cid = 1003, chapterTitle = "插图"),
                    ),
                ),
            ),
        )

        val ch1Long = buildMultiPageChapter("第一卷", "第一章 长篇正文", paragraphCount = 22)
        val ch2Short = "第一卷 第二章 后记\r\n\r\n　　简短的一页后记正文。\r\n"
        val ch3Illus = "第一卷 插图\r\n\r\n<!--image-->http://pic.wenku8.cn/pictures/4/4100/1003/1.jpg<!--image-->"

        listOf(1001 to ch1Long, 1002 to ch2Short, 1003 to ch3Illus).forEach { (cid, body) ->
            database.chapterContentDao().upsertChapterContent(
                ChapterContentEntity(
                    cid = cid,
                    aid = aid,
                    contentLang = Wenku8API.AppLanguage.SC.name,
                    contentText = body,
                    byteLength = body.toByteArray().size,
                    sha256Checksum = DigestUtils.sha256Hex(body),
                    downloadedAtMs = 3_000L,
                ),
            )
        }

        val buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val config = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 22f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )

        // Opening cached chapter 1002 with cached prev chapter 1001 must go straight to Loaded
        // in 1 revision bump (`0 -> 1`) without intermediate Loading skeleton or second prevSlot shift!
        val openedCh2 = buffer.openChapter(cid = 1002, layoutConfig = config)
        assertEquals(1L, openedCh2.coordinateRevision)
        assertTrue(openedCh2.currentSlot is ChapterWindowSlot.Loaded)
        assertTrue(openedCh2.prevSlot is ChapterWindowSlot.Loaded)
        assertTrue(openedCh2.prevPageCount >= 4)
        assertEquals(1002, openedCh2.activeChapter?.cid)

        // Open illustration chapter 1003 (prevSlot = 1-page 1002 -> activeVirtualPageIndex = 1).
        val openedIllus = buffer.openChapter(cid = 1003, layoutConfig = config)
        val illusRev = openedIllus.coordinateRevision
        assertEquals(1003, openedIllus.activeChapter?.cid)
        assertEquals(1, openedIllus.prevPageCount)
        assertEquals(1, openedIllus.activeVirtualPageIndex)

        // Step 1 page backward (`virtualPageIndex = 0`) into 1002.
        val shiftedToCh2 = buffer.onVirtualPageSettled(
            virtualPageIndex = 0,
            expectedCoordinateRevision = illusRev,
        )
        assertEquals(1002, shiftedToCh2.activeChapter?.cid)

        // A duplicate/stale settle callback carrying `virtualPageIndex = 0` from `illusRev`
        // MUST be ignored instead of shifting a second time into 1001!
        val afterDuplicateSettle = buffer.onVirtualPageSettled(
            virtualPageIndex = 0,
            expectedCoordinateRevision = illusRev,
        )
        assertEquals(1002, afterDuplicateSettle.activeChapter?.cid)

        buffer.close()
    }

    @Test
    fun chapterWindowBuffer_mapsEmptyServerResponseWithoutCachingAllowsSwipingPastAndRetry(): Unit = runBlocking {
        val aid = 4358
        database.novelDao().upsertNovel(
            NovelEntity(aid = aid, title = "魔法使之夜 小说", author = "奈须蘑菇"),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 4_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 183107,
                    volumeTitle = "第三卷 下",
                    chapters = listOf(
                        ParsedChapterToc(cid = 183108, chapterTitle = "8.5 鸭内基事件"),
                        ParsedChapterToc(cid = 183223, chapterTitle = "9 橙色的魔法使"),
                    ),
                ),
            ),
        )

        fakeGateway.chapterResults[183108] = WenkuApiResult.EmptyResponse
        fakeGateway.remoteChapters[183223] = buildMultiPageChapter("第三卷 下", "9 橙色的魔法使", paragraphCount = 6)

        val buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val config = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 22f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )

        val opened = buffer.openChapter(cid = 183108, layoutConfig = config)
        val errSlot = opened.currentSlot as? ChapterWindowSlot.Error
        assertNotNull("Expected Error slot for 0-byte upstream chapter", errSlot)
        assertEquals(ChapterLoadErrorKind.EMPTY_SERVER_CONTENT, errSlot!!.kind)
        assertEquals(ChapterWindowBuffer.EMPTY_CHAPTER_CONTENT_MESSAGE, errSlot.message)
        assertFalse(errSlot.message.contains("数据校验异常"))
        assertNull(
            "Empty upstream chapter must never be persisted to Room cache",
            database.chapterContentDao().getChapterHeader(183108),
        )
        // Next chapter (`183223`) must still be prefetched and loaded so reader can swipe past seamlessly.
        assertTrue(opened.nextSlot is ChapterWindowSlot.Loaded)
        assertEquals(183223, opened.nextSlot?.chapter?.cid)

        // Swiping forward into nextSlot (`virtualPageIndex = 1`) moves cleanly onto chapter 183223.
        val swipedNext = buffer.onVirtualPageSettled(
            virtualPageIndex = 1,
            expectedCoordinateRevision = opened.coordinateRevision,
        )
        assertEquals(183223, swipedNext.activeChapter?.cid)
        assertTrue(swipedNext.currentSlot is ChapterWindowSlot.Loaded)

        // Re-opening 183108 and retrying once upstream starts returning valid prose recovers & caches cleanly.
        val reopened = buffer.openChapter(cid = 183108, layoutConfig = config)
        assertTrue(reopened.currentSlot is ChapterWindowSlot.Error)
        fakeGateway.chapterResults.remove(183108)
        fakeGateway.remoteChapters[183108] = buildMultiPageChapter("第三卷 下", "8.5 鸭内基事件", paragraphCount = 4)

        val retried = buffer.retrySlot(183108)
        assertTrue(retried.currentSlot is ChapterWindowSlot.Loaded)
        assertNotNull(database.chapterContentDao().getChapterHeader(183108))

        buffer.close()
    }

    @Test
    fun chapterWindowBuffer_distinguishesErrorKindsAndBuildsWenku8WebChapterUrl(): Unit = runBlocking {
        val aid = 4358
        database.novelDao().upsertNovel(NovelEntity(aid = aid, title = "魔法使之夜 小说"))
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 5_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 183107,
                    volumeTitle = "第三卷 下",
                    chapters = listOf(
                        ParsedChapterToc(cid = 183108, chapterTitle = "8.5 鸭内基事件"),
                    ),
                ),
            ),
        )

        val config = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 22f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )

        val cases = listOf(
            WenkuApiResult.Success("\uFEFF \u3000\r\n") to ChapterLoadErrorKind.EMPTY_SERVER_CONTENT,
            WenkuApiResult.ParseError("<html>bad</html>") to ChapterLoadErrorKind.PARSE_ERROR,
            WenkuApiResult.NetworkError("timeout") to ChapterLoadErrorKind.NETWORK_UNAVAILABLE,
            WenkuApiResult.ServerErrorCode(4) to ChapterLoadErrorKind.SERVER_ERROR,
            WenkuApiResult.ApiNotConfigured to ChapterLoadErrorKind.API_NOT_CONFIGURED,
        )

        for ((apiResult, expectedKind) in cases) {
            fakeGateway.chapterResults[183108] = apiResult
            val buffer = ChapterWindowBuffer(
                aid = aid,
                appLanguageProvider = { Wenku8API.AppLanguage.SC },
                tocDao = database.tocDao(),
                chapterContentDao = database.chapterContentDao(),
                catalogGateway = fakeGateway,
                novelTocSyncRepository = tocSyncRepository,
                paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
                scope = testScope,
                ioDispatcher = Dispatchers.Unconfined,
                computeDispatcher = Dispatchers.Unconfined,
            )
            val snap = buffer.openChapter(cid = 183108, layoutConfig = config)
            val slot = snap.currentSlot as ChapterWindowSlot.Error
            assertEquals("Mismatch for $apiResult", expectedKind, slot.kind)
            assertNull(database.chapterContentDao().getChapterHeader(183108))
            buffer.close()
        }

        assertEquals(
            "https://www.wenku8.net/novel/4/4358/183108.htm",
            buildWenku8WebChapterUrl(aid = 4358, cid = 183108),
        )
        assertEquals(
            "https://www.wenku8.net/novel/0/93/100.htm",
            buildWenku8WebChapterUrl(aid = 93, cid = 100),
        )
        assertNull(buildWenku8WebChapterUrl(aid = 0, cid = 183108))
        assertNull(buildWenku8WebChapterUrl(aid = 4358, cid = -1))
    }

    @Test
    fun dualColumnHorizontalPaginationFlowsLeftToRightPreservesAnchorsAndLogicalPages() {
        val raw = buildMultiPageChapter("第一卷", "双栏正文测试", paragraphCount = 24)
        val ast = WenkuChapterParser.parse(
            rawChapterText = raw,
            aid = 100,
            vid = 10,
            cid = 9201,
            volumeTitle = "第一卷",
            chapterTitle = "双栏正文测试",
        )
        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)

        val dualConfig = ReaderLayoutConfig(
            viewportWidthPx = 1200,
            viewportHeightPx = 720,
            fontSizePx = 22f,
            lineDistancePx = 10f,
            paragraphDistancePx = 18f,
            pageEdgeDistancePx = 24f,
            headerReservePx = 28f,
            footerReservePx = 28f,
            columnCount = 2,
            columnGapPx = 72f,
            spineCenterXPx = 600f,
        )
        val singleConfig = dualConfig.copy(columnCount = 1, columnGapPx = 0f, spineCenterXPx = null)

        val dualLayout = paginator.paginate(ast, dualConfig)
        val singleLayout = paginator.paginate(ast, singleConfig)

        assertTrue("Dual layout must produce multiple spreads", dualLayout.pages.size >= 2)
        val firstSpread = dualLayout.pages.first()
        assertEquals(2, firstSpread.columnCount)
        assertTrue(firstSpread.isDualColumnSpread)
        assertTrue(firstSpread.hasSecondaryColumnContent)
        assertEquals(600f, firstSpread.spineCenterXPx, 0.5f)

        val leftElements = firstSpread.elements.filter { el ->
            when (el) {
                is ReaderPageElement.TitleLine -> el.xPx < firstSpread.spineCenterXPx
                is ReaderPageElement.TextLine -> el.xPx < firstSpread.spineCenterXPx
                else -> false
            }
        }
        val rightElements = firstSpread.elements.filter { el ->
            when (el) {
                is ReaderPageElement.TitleLine -> el.xPx >= firstSpread.spineCenterXPx
                is ReaderPageElement.TextLine -> el.xPx >= firstSpread.spineCenterXPx
                else -> false
            }
        }
        assertTrue("Left column must have lines", leftElements.isNotEmpty())
        assertTrue("Right column must have lines", rightElements.isNotEmpty())
        assertTrue(
            "All left elements must precede right elements in reading order",
            ReadingAnchor(leftElements.last().blockIndex, leftElements.last().rawEndChar) <=
                ReadingAnchor(rightElements.first().blockIndex, rightElements.first().rawStartChar),
        )

        // Verify contiguous 0-based logical page numbering across all spreads.
        var expectedNextLogical = 0
        for (spread in dualLayout.pages) {
            assertEquals(expectedNextLogical, spread.logicalStartPageIndex)
            val span = if (spread.hasSecondaryColumnContent && !spread.isFullBleedArtbookPage) 2 else 1
            assertEquals(expectedNextLogical + span - 1, spread.logicalEndPageIndex)
            expectedNextLogical = spread.logicalEndPageIndex + 1
        }
        assertEquals(expectedNextLogical, dualLayout.pages.first().totalLogicalPagesInChapter)

        // Anchor in right column of spread 0 resolves back to spread 0, and survives 2 -> 1 -> 2 reflow!
        val rightColAnchor = ReadingAnchor(
            paragraphIndex = rightElements.first().blockIndex,
            charOffset = rightElements.first().rawStartChar,
        )
        assertEquals(0, dualLayout.resolvePageIndexForAnchor(rightColAnchor))
        val singleIdx = singleLayout.resolvePageIndexForAnchor(rightColAnchor)
        val singlePage = singleLayout.pages[singleIdx]
        assertTrue(rightColAnchor >= singlePage.startAnchor && rightColAnchor <= singlePage.endAnchor)
        assertEquals(0, dualLayout.resolvePageIndexForAnchor(rightColAnchor))
    }

    @Test
    fun dualColumnIllustrationsPlacePortraitOnFacingPageAndWideAcrossFullSpread() {
        val portraitUrl = "https://pic.wenku8.com/pictures/1/100/200/portrait.jpg"
        val wideUrl = "https://pic.wenku8.com/pictures/1/100/200/wide.jpg"
        val raw = buildString {
            append("第一卷 插图排版\r\n\r\n")
            // Fill most of the left column so the portrait illustration cannot fit inline below prose.
            for (i in 1..9) {
                append("　　第${i}段：清晨的微风拂过书页，带来淡淡的墨香与木头的气息，窗外云层缓缓散开。\r\n")
            }
            append("<!--image-->$portraitUrl<!--image-->\r\n")
            append("　　随后是一张跨页彩图，需要横跨整个双栏展开。\r\n")
            append("<!--image-->$wideUrl<!--image-->\r\n")
            append("　　跨页彩图之后恢复正常双栏正文排版。\r\n")
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = raw,
            aid = 100,
            vid = 10,
            cid = 9202,
            volumeTitle = "第一卷",
            chapterTitle = "插图排版",
        )
        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val config = ReaderLayoutConfig(
            viewportWidthPx = 1200,
            viewportHeightPx = 680,
            fontSizePx = 22f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 24f,
            headerReservePx = 24f,
            footerReservePx = 24f,
            columnCount = 2,
            columnGapPx = 72f,
            spineCenterXPx = 600f,
            knownImageAspectRatios = mapOf(
                portraitUrl to 0.71f,
                wideUrl to 1.65f,
            ),
        )

        val layout = paginator.paginate(ast, config)

        val portraitPage = layout.pages.first { page ->
            page.elements.any { it is ReaderPageElement.ImageSlot && it.imageUrl == portraitUrl }
        }
        val portraitSlot = portraitPage.elements
            .filterIsInstance<ReaderPageElement.ImageSlot>()
            .first { it.imageUrl == portraitUrl }
        assertFalse("Facing-page portrait plate keeps book spread chrome", portraitPage.isFullBleedArtbookPage)
        assertTrue(
            "Portrait illustration fits within one column width (${config.singleColumnWidthPx})",
            portraitSlot.widthPx <= config.singleColumnWidthPx + 1f,
        )

        val widePage = layout.pages.first { page ->
            page.elements.any { it is ReaderPageElement.ImageSlot && it.imageUrl == wideUrl }
        }
        val wideSlot = widePage.elements
            .filterIsInstance<ReaderPageElement.ImageSlot>()
            .first { it.imageUrl == wideUrl }
        assertTrue("Wide spread artwork occupies a full-bleed artbook spread", widePage.isFullBleedArtbookPage)
        assertTrue(wideSlot.isFullBleedArtbookSlot)
        assertTrue(
            "Wide spread artwork (${wideSlot.widthPx}) must span wider than a single column (${config.singleColumnWidthPx})",
            wideSlot.widthPx > config.singleColumnWidthPx,
        )
    }

    @Test
    fun dualColumnVerticalBunkobonReadsRightPageBeforeLeftPageAcrossSpineGutter() {
        val raw = buildMultiPageChapter("第一卷", "竖排双栏文库本", paragraphCount = 16)
        val ast = WenkuChapterParser.parse(
            rawChapterText = raw,
            aid = 100,
            vid = 10,
            cid = 9203,
            volumeTitle = "第一卷",
            chapterTitle = "竖排双栏文库本",
        )
        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val config = ReaderLayoutConfig(
            viewportWidthPx = 1200,
            viewportHeightPx = 720,
            fontSizePx = 24f,
            lineDistancePx = 12f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 24f,
            headerReservePx = 24f,
            footerReservePx = 24f,
            isVerticalBunkobon = true,
            columnCount = 2,
            columnGapPx = 72f,
            spineCenterXPx = 600f,
        )

        val layout = paginator.paginate(ast, config)
        val spread0 = layout.pages.first()
        assertEquals(2, spread0.columnCount)
        assertTrue(spread0.hasSecondaryColumnContent)

        val verticalCols = spread0.elements.filterIsInstance<ReaderPageElement.VerticalColumn>()
        val rightPageCols = verticalCols.filter { it.centerXPx > spread0.spineCenterXPx }
        val leftPageCols = verticalCols.filter { it.centerXPx < spread0.spineCenterXPx }
        assertTrue("Vertical spread must populate Right Page first", rightPageCols.isNotEmpty())
        assertTrue("Vertical spread must flow onto Left Page", leftPageCols.isNotEmpty())

        // Right Page columns come BEFORE Left Page columns in reading order!
        assertTrue(
            "Title / opening vertical column must start on Right Page",
            verticalCols.first().centerXPx > spread0.spineCenterXPx,
        )
        assertTrue(
            "Every Right Page vertical column must precede every Left Page vertical column",
            rightPageCols.maxOf { it.columnIndexRtl } < leftPageCols.minOf { it.columnIndexRtl },
        )

        // No vertical column center falls inside the center spine gutter [600 - 36, 600 + 36].
        val halfGap = config.effectiveColumnGapPx * 0.5f
        for (col in verticalCols) {
            assertTrue(
                "Column centerX=${col.centerXPx} must stay outside spine gutter",
                col.centerXPx <= spread0.spineCenterXPx - halfGap ||
                    col.centerXPx >= spread0.spineCenterXPx + halfGap,
            )
        }
    }

    @Test
    fun openChapter_convergesToLatestLayoutConfigWhenUpdateArrivesDuringAsyncFetch() = runBlocking {
        val aid = 4501
        database.novelDao().upsertNovel(
            NovelEntity(aid = aid, title = "异步布局变更竞态测试", metaSyncedAtMs = 1_000L),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 510,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 5101, chapterTitle = "序章 异步加载"),
                        ParsedChapterToc(cid = 5102, chapterTitle = "第一章 后续"),
                    ),
                ),
            ),
        )

        val chapterGate = CompletableDeferred<String>()
        fakeGateway.gatedChapters[5101] = chapterGate

        val buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val initialConfig = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 20f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )
        val expandedConfig = initialConfig.copy(viewportHeightPx = 880)

        val openDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            buffer.openChapter(cid = 5101, layoutConfig = initialConfig)
        }

        // While remote fetch is suspended, Loading must already be visible (never blank null slot)
        assertTrue(buffer.snapshotFlow.value.currentSlot is ChapterWindowSlot.Loading)
        assertEquals(listOf(5101), fakeGateway.requestedCids)

        // Simulate immersive system bars hiding and expanding viewportHeightPx mid-fetch
        buffer.updateLayoutConfig(expandedConfig)
        assertEquals(expandedConfig, buffer.snapshotFlow.value.layoutConfig)
        assertTrue(buffer.snapshotFlow.value.currentSlot is ChapterWindowSlot.Loading)

        // Release network response: openChapter must paginate directly with expandedConfig without re-fetching
        chapterGate.complete(buildMultiPageChapter("第一卷", "序章 异步加载", paragraphCount = 16))
        val opened = openDeferred.await()

        assertEquals(listOf(5101), fakeGateway.requestedCids)
        val loadedSlot = opened.currentSlot as? ChapterWindowSlot.Loaded
        assertNotNull("Expected currentSlot to be Loaded after async fetch", loadedSlot)
        assertEquals(expandedConfig, opened.layoutConfig)
        assertEquals(expandedConfig, loadedSlot!!.layout.config)

        // A redundant updateLayoutConfig with the exact same already-aligned config is a no-op
        val revisionBeforeNoOp = opened.coordinateRevision
        val afterNoOp = buffer.updateLayoutConfig(expandedConfig)
        assertEquals(revisionBeforeNoOp, afterNoOp.coordinateRevision)

        buffer.close()
    }

    @Test
    fun openChapter_emitsLoadingBeforeRemoteTocSyncAndConvergesOnLayoutUpdate() = runBlocking {
        val aid = 4502
        val tocGate = CompletableDeferred<List<ParsedVolumeToc>>()
        fakeGateway.gatedVolumeTocs[aid] = tocGate
        fakeGateway.remoteChapters[5201] = buildMultiPageChapter("第一卷", "第一章 远端目录", paragraphCount = 10)

        val buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val initialConfig = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 20f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )
        val updatedConfig = initialConfig.copy(viewportHeightPx = 920)

        val openDeferred = async(start = CoroutineStart.UNDISPATCHED) {
            buffer.openChapter(
                cid = 5201,
                layoutConfig = initialConfig,
                fallbackVid = 520,
                fallbackVolumeTitle = "第一卷",
                fallbackChapterTitle = "第一章 远端目录",
            )
        }

        // Must emit Loading immediately before blocking on remote TOC fetch (never blank null)
        assertTrue(buffer.snapshotFlow.value.currentSlot is ChapterWindowSlot.Loading)

        // Viewport updates while TOC fetch is still in flight
        buffer.updateLayoutConfig(updatedConfig)

        // Release TOC fetch (with NovelEntity present so FK sync succeeds)
        database.novelDao().upsertNovel(NovelEntity(aid = aid, title = "远端目录测试", metaSyncedAtMs = 1_000L))
        tocGate.complete(
            listOf(
                ParsedVolumeToc(
                    vid = 520,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 5201, chapterTitle = "第一章 远端目录"),
                        ParsedChapterToc(cid = 5202, chapterTitle = "第二章"),
                    ),
                ),
            ),
        )
        val opened = openDeferred.await()

        val loadedSlot = opened.currentSlot as? ChapterWindowSlot.Loaded
        assertNotNull(loadedSlot)
        assertEquals(updatedConfig, opened.layoutConfig)
        assertEquals(updatedConfig, loadedSlot!!.layout.config)
        assertEquals(2, opened.orderedToc.size)
        assertEquals(5202, opened.nextSlot?.chapter?.cid)

        buffer.close()
    }

    @Test
    fun openChapter_catchesUpInMemoryWhenLayoutConfigChangesMidPagination() = runBlocking {
        val aid = 4503
        database.novelDao().upsertNovel(
            NovelEntity(aid = aid, title = "排版中途尺寸变更测试", metaSyncedAtMs = 1_000L),
        )
        tocSyncRepository.syncNovelIndexAtomically(
            aid = aid,
            language = Wenku8API.AppLanguage.SC,
            requestStartedAtMs = 2_000L,
            parsedVolumes = listOf(
                ParsedVolumeToc(
                    vid = 530,
                    volumeTitle = "第一卷",
                    chapters = listOf(
                        ParsedChapterToc(cid = 5301, chapterTitle = "第一章 本地缓存"),
                    ),
                ),
            ),
        )
        val body = buildMultiPageChapter("第一卷", "第一章 本地缓存", paragraphCount = 14)
        database.chapterContentDao().upsertChapterContent(
            ChapterContentEntity(
                cid = 5301,
                aid = aid,
                contentLang = Wenku8API.AppLanguage.SC.name,
                contentText = body,
                byteLength = body.toByteArray().size,
                sha256Checksum = DigestUtils.sha256Hex(body),
                downloadedAtMs = 3_000L,
            ),
        )

        val initialConfig = ReaderLayoutConfig(
            viewportWidthPx = 380,
            viewportHeightPx = 640,
            fontSizePx = 20f,
            lineDistancePx = 10f,
            paragraphDistancePx = 16f,
            pageEdgeDistancePx = 20f,
        )
        val updatedConfig = initialConfig.copy(viewportHeightPx = 900)

        lateinit var buffer: ChapterWindowBuffer
        var triggeredUpdate = false
        val interceptingLineBreaker = ParagraphLineBreaker { text, fontSizePx, maxWidthPx, typeface ->
            if (!triggeredUpdate) {
                triggeredUpdate = true
                // Simulate a layoutConfig update landing synchronously while paginate() is running
                testScope.launch { buffer.updateLayoutConfig(updatedConfig) }
            }
            DeterministicCellLineBreaker.measureAndBreak(text, fontSizePx, maxWidthPx, typeface)
        }

        buffer = ChapterWindowBuffer(
            aid = aid,
            appLanguageProvider = { Wenku8API.AppLanguage.SC },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = fakeGateway,
            novelTocSyncRepository = tocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = interceptingLineBreaker),
            scope = testScope,
            ioDispatcher = Dispatchers.Unconfined,
            computeDispatcher = Dispatchers.Unconfined,
        )

        val opened = buffer.openChapter(cid = 5301, layoutConfig = initialConfig)
        val loadedSlot = opened.currentSlot as? ChapterWindowSlot.Loaded
        assertNotNull(loadedSlot)
        assertEquals(updatedConfig, opened.layoutConfig)
        assertEquals(updatedConfig, loadedSlot!!.layout.config)

        buffer.close()
    }

    @Test
    fun horizontalPaginator_zeroAndEqualLineAndParagraphDistance_produceIdenticalVerticalPitch() {
        val raw = buildString {
            append("第一卷 间距测试\r\n\r\n")
            append("　　第一段足够长的中文内容一定会在这里自动折行成两行以便比较段内行距与跨段行距。\r\n")
            append("　　第二段紧接在后。\r\n")
            append("　　第三段也紧接在后。\r\n")
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = raw,
            aid = 100,
            vid = 10,
            cid = 9301,
            volumeTitle = "第一卷",
            chapterTitle = "间距测试",
        )
        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)

        for (spacingPx in listOf(0f, 12f)) {
            val config = ReaderLayoutConfig(
                viewportWidthPx = 400,
                viewportHeightPx = 1200,
                fontSizePx = 24f,
                lineDistancePx = spacingPx,
                paragraphDistancePx = spacingPx,
                pageEdgeDistancePx = 20f,
                headerReservePx = 40f,
                footerReservePx = 40f,
            )
            val layout = paginator.paginate(ast, config)
            val textLines = layout.pages.first().elements.filterIsInstance<ReaderPageElement.TextLine>()
            assertTrue("Expected at least 4 text lines (including a wrapped paragraph)", textLines.size >= 4)

            val expectedPitch = 24f * StaticLayoutPaginator.BODY_GLYPH_HEIGHT_FACTOR + spacingPx
            var sawIntraParagraphStep = false
            var sawInterParagraphStep = false
            for (i in 1 until textLines.size) {
                val prev = textLines[i - 1]
                val curr = textLines[i]
                val pitch = curr.topYPx - prev.topYPx
                assertEquals(
                    "Spacing=$spacingPx: step from line ${i - 1} to $i must equal $expectedPitch",
                    expectedPitch,
                    pitch,
                    0.01f,
                )
                if (prev.blockIndex == curr.blockIndex) {
                    sawIntraParagraphStep = true
                } else {
                    sawInterParagraphStep = true
                }
            }
            assertTrue("Test chapter must exercise intra-paragraph wrapping", sawIntraParagraphStep)
            assertTrue("Test chapter must exercise inter-paragraph transition", sawInterParagraphStep)
        }
    }

    @Test
    fun staticLayoutPaginator_chapterCharRanges_areContiguousAndInvariantAcrossReflowModes() {
        val rawChapter = buildString {
            append("第一卷 字符区间一致性\r\n\r\n")
            for (i in 1..14) {
                append("　　第${i}段：清晨的阳光穿过石拱桥洒在青石板上，旅行者背起行囊踏上前往北方港口的新旅程。\r\n")
            }
            append("<!--image-->http://pic.wenku8.cn/pictures/0/5/999/001.jpg<!--image-->\r\n")
            for (i in 15..24) {
                append("　　第${i}段：微风吹动帽檐，远方海面浮现白色帆影，钟楼的回声在港湾上空久久不散。\r\n")
            }
        }
        val ast = WenkuChapterParser.parse(
            rawChapterText = rawChapter,
            aid = 99,
            vid = 1,
            cid = 999,
            volumeTitle = "第一卷",
            chapterTitle = "字符区间一致性",
        )
        val expectedChapterChars = ast.blocks.sumOf { block ->
            when (block) {
                is ChapterBlock.TitleBlock -> block.title.length
                is ChapterBlock.ParagraphBlock -> block.text.length
                is ChapterBlock.IllustrationBlock -> 0
            }
        }
        assertTrue(expectedChapterChars > 500)

        val paginator = StaticLayoutPaginator(lineBreaker = DeterministicCellLineBreaker)
        val configs = listOf(
            // Single-column small font
            ReaderLayoutConfig(
                viewportWidthPx = 420,
                viewportHeightPx = 760,
                fontSizePx = 20f,
                lineDistancePx = 8f,
                paragraphDistancePx = 14f,
                pageEdgeDistancePx = 20f,
                isVerticalBunkobon = false,
                columnCount = 1,
            ),
            // Single-column larger font (reflow)
            ReaderLayoutConfig(
                viewportWidthPx = 420,
                viewportHeightPx = 760,
                fontSizePx = 30f,
                lineDistancePx = 12f,
                paragraphDistancePx = 18f,
                pageEdgeDistancePx = 20f,
                isVerticalBunkobon = false,
                columnCount = 1,
            ),
            // Dual-column landscape spread
            ReaderLayoutConfig(
                viewportWidthPx = 1100,
                viewportHeightPx = 680,
                fontSizePx = 22f,
                lineDistancePx = 10f,
                paragraphDistancePx = 14f,
                pageEdgeDistancePx = 24f,
                isVerticalBunkobon = false,
                columnCount = 2,
                columnGapPx = 48f,
            ),
            // Vertical Bunkobon R-to-L
            ReaderLayoutConfig(
                viewportWidthPx = 480,
                viewportHeightPx = 760,
                fontSizePx = 22f,
                lineDistancePx = 10f,
                paragraphDistancePx = 14f,
                pageEdgeDistancePx = 24f,
                isVerticalBunkobon = true,
                columnCount = 1,
            ),
        )

        for (config in configs) {
            val layout = paginator.paginate(ast, config)
            assertTrue("Expected multi-page pagination for $config", layout.pages.size >= 2)
            var cursor = 0
            for (page in layout.pages) {
                assertEquals(cursor, page.chapterCharStart)
                assertEquals(cursor + page.characterCountOnPage, page.chapterCharEnd)
                cursor = page.chapterCharEnd
            }
            assertEquals(
                "Total covered chapter chars must stay identical across reflow/orientation/mode",
                expectedChapterChars,
                cursor,
            )
        }

        // Empty chapter placeholder also exposes [0, 0)
        val emptyAst = ChapterAst(
            aid = 99,
            vid = 1,
            cid = 1000,
            volumeTitle = "第一卷",
            chapterTitle = "空章节",
            blocks = emptyList(),
            isDedicatedIllustrationChapter = false,
            illustrationBlocks = emptyList(),
            totalCharacters = 0,
        )
        val emptyLayout = paginator.paginate(emptyAst, configs.first())
        assertEquals(1, emptyLayout.pages.size)
        assertEquals(0, emptyLayout.pages[0].chapterCharStart)
        assertEquals(0, emptyLayout.pages[0].chapterCharEnd)
    }

    @Test
    fun horizontalAndVerticalPaginator_supportLargeTabletFontSizesUpTo72Sp_andClampMarginsOnNarrowWindows() {
        val raw = buildMultiPageChapter("第一卷", "大平板大字号排版验证", paragraphCount = 8)
        val ast = WenkuChapterParser.parse(
            aid = 195,
            vid = 1,
            cid = 1951,
            volumeTitle = "第一卷",
            chapterTitle = "大平板大字号排版验证",
            rawChapterText = raw,
        )
        val paginator = StaticLayoutPaginator(DeterministicCellLineBreaker)

        // 1. 12.4" tablet landscape (1400x876dp @ 2x) with expanded max 72sp font + 96dp edge margins
        val tabletHorizontalConfig = ReaderLayoutConfig(
            viewportWidthPx = 2800,
            viewportHeightPx = 1752,
            fontSizePx = 144f, // 72sp @ 2x
            lineDistancePx = 128f, // 64dp @ 2x
            paragraphDistancePx = 192f, // 96dp @ 2x
            pageEdgeDistancePx = 192f, // 96dp @ 2x
            headerReservePx = 50f,
            footerReservePx = 50f,
        )
        assertEquals(192f, tabletHorizontalConfig.effectiveHorizontalEdgePx, 0.01f)
        assertEquals(192f, tabletHorizontalConfig.effectiveVerticalEdgePx, 0.01f)
        val tabletHLayout = paginator.paginate(ast, tabletHorizontalConfig)
        assertTrue(tabletHLayout.pages.size >= 4)
        val midAnchor = tabletHLayout.pages[tabletHLayout.pages.size / 2].startAnchor

        // Vertical Bunkobon at 72sp also paginates cleanly and preserves total character coverage
        val tabletVLayout = paginator.paginate(ast, tabletHorizontalConfig.copy(isVerticalBunkobon = true))
        assertTrue(tabletVLayout.pages.size >= 4)
        assertEquals(
            tabletHLayout.pages.sumOf { it.characterCountOnPage },
            tabletVLayout.pages.sumOf { it.characterCountOnPage },
        )

        // 2. Narrow split-screen / folded cover screen (320x520dp @ 2x) retaining tablet 72sp + 96dp settings:
        //    defensive edge clamp must keep content within viewport bounds and preserve reading anchor
        val narrowFoldedConfig = ReaderLayoutConfig(
            viewportWidthPx = 640,
            viewportHeightPx = 1040,
            fontSizePx = 144f, // 72sp @ 2x
            lineDistancePx = 128f,
            paragraphDistancePx = 192f,
            pageEdgeDistancePx = 192f, // 96dp * 2 = 384px would otherwise squeeze width to 256px (< 3 glyphs)
            headerReservePx = 50f,
            footerReservePx = 50f,
        )
        assertTrue(
            "Horizontal margin must clamp below 192px on narrow 640px pane at 144px font; got ${narrowFoldedConfig.effectiveHorizontalEdgePx}",
            narrowFoldedConfig.effectiveHorizontalEdgePx < 192f,
        )
        assertTrue(
            "Content box must stay strictly inside viewport width",
            narrowFoldedConfig.contentLeftPx + narrowFoldedConfig.contentWidthPx <= narrowFoldedConfig.viewportWidthPx + 1f,
        )
        assertTrue(
            "Content box must stay strictly inside viewport height",
            narrowFoldedConfig.contentTopPx + narrowFoldedConfig.contentHeightPx <= narrowFoldedConfig.viewportHeightPx + 1f,
        )
        val foldedHLayout = paginator.paginate(ast, narrowFoldedConfig)
        assertTrue(foldedHLayout.pages.isNotEmpty())
        val resolvedPage = foldedHLayout.resolvePageIndexForAnchor(midAnchor)
        assertTrue(resolvedPage in foldedHLayout.pages.indices)

        // Extreme short split-screen vertical Bunkobon (< 4 cells tall) must not overflow bottom edge
        val ultraShortVerticalConfig = narrowFoldedConfig.copy(
            viewportHeightPx = 520,
            isVerticalBunkobon = true,
        )
        val shortVLayout = paginator.paginate(ast, ultraShortVerticalConfig)
        assertTrue(shortVLayout.pages.isNotEmpty())
        val verticalCols = shortVLayout.pages.flatMap { it.elements }.filterIsInstance<ReaderPageElement.VerticalColumn>()
        assertTrue(verticalCols.isNotEmpty())
        assertTrue(
            "Ultra-short vertical pane must limit cells per column instead of forcing 4 overflowing cells",
            verticalCols.all { it.verticalText.length <= 2 },
        )
    }

    private fun buildMultiPageChapter(
        volumeTitle: String,
        chapterTitle: String,
        paragraphCount: Int,
    ): String = buildString {
        append("$volumeTitle $chapterTitle\r\n\r\n")
        for (i in 1..paragraphCount) {
            append("　　第${i}段正文：在清冷的晨雾之中，马蹄踏过石板街道发出清脆声响，麦穗与苹果的香气在木桶间弥漫开来。\r\n")
        }
    }
}

private class FakeReaderEngineGateway : WenkuCatalogGateway {
    override val isApiConfigured: Boolean = true
    val chapterResults = HashMap<Int, WenkuApiResult<String>>()
    val remoteChapters = HashMap<Int, String>()
    val gatedChapters = HashMap<Int, CompletableDeferred<String>>()
    val gatedVolumeTocs = HashMap<Int, CompletableDeferred<List<ParsedVolumeToc>>>()
    val requestedCids = ArrayList<Int>()

    override fun resolveCoverUrl(aid: Int): String = ""

    override suspend fun downloadBinaryBytes(url: String): ByteArray? = null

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
    ): WenkuApiResult<List<ParsedVolumeToc>> {
        val gate = gatedVolumeTocs[aid] ?: return WenkuApiResult.ApiNotConfigured
        return WenkuApiResult.Success(gate.await())
    }

    override suspend fun fetchChapterContent(
        aid: Int,
        cid: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<String> {
        requestedCids.add(cid)
        gatedChapters[cid]?.let { gate ->
            return WenkuApiResult.Success(gate.await())
        }
        chapterResults[cid]?.let { return it }
        val content = remoteChapters[cid]
        return if (content != null) {
            WenkuApiResult.Success(content)
        } else {
            WenkuApiResult.NetworkError("missing cid $cid")
        }
    }

    override suspend fun fetchCloudBookshelf(
        appLanguage: Wenku8API.AppLanguage,
    ): WenkuApiResult<List<ParsedCloudBookshelfEntry>> = WenkuApiResult.Success(emptyList())
}
