package org.mewx.wenku8.ui.reader

import androidx.compose.runtime.saveable.SaverScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity

class ReaderBookmarkPeekStateTest {

    @Test
    fun bookmarkPeekStateNullableSaver_roundTripsValidStates_andRejectsMalformedBundles() {
        val scope = SaverScope { true }

        assertNull(with(ReaderBookmarkPeekStateNullableSaver) { scope.save(null) })

        val withOrigin = ReaderBookmarkPeekState(
            entryOrigin = BookmarkPeekEntryOrigin.IN_READER_SHEET,
            originProgress = ReaderProgressSnapshot(
                vid = 501,
                cid = 6002,
                volumeTitle = "第一卷",
                chapterTitle = "第二章 异世界",
                paragraphIndex = 18,
                charOffset = 4,
                progressPermille = 680,
                pageIndexOneBased = 12,
            ),
            originProgressLoaded = true,
            bookmarkCid = 6001,
            bookmarkChapterTitle = "第一章 序章",
        )
        val savedWithOrigin = with(ReaderBookmarkPeekStateNullableSaver) { scope.save(withOrigin) }!!
        assertEquals(withOrigin, ReaderBookmarkPeekStateNullableSaver.restore(savedWithOrigin))

        val withoutOrigin = ReaderBookmarkPeekState(
            entryOrigin = BookmarkPeekEntryOrigin.EXTERNAL_BOOKMARKS_HUB,
            originProgress = null,
            originProgressLoaded = true,
            bookmarkCid = 6001,
            bookmarkChapterTitle = "第一章 序章",
        )
        val savedWithoutOrigin = with(ReaderBookmarkPeekStateNullableSaver) { scope.save(withoutOrigin) }!!
        assertEquals(withoutOrigin, ReaderBookmarkPeekStateNullableSaver.restore(savedWithoutOrigin))

        // Negative / out-of-range numeric fields are safely clamped upon restore
        val clampedRestored = ReaderBookmarkPeekStateNullableSaver.restore(
            listOf(
                BookmarkPeekEntryOrigin.EXTERNAL_BOOKMARKS_HUB.name,
                true,
                6001,
                "序章",
                true,
                501,
                6002,
                "第一卷",
                "第二章",
                -5,
                -3,
                1450,
                -2,
            ),
        )
        assertEquals(0, clampedRestored!!.originProgress!!.paragraphIndex)
        assertEquals(0, clampedRestored.originProgress!!.charOffset)
        assertEquals(1000, clampedRestored.originProgress!!.progressPermille)
        assertEquals(0, clampedRestored.originProgress!!.pageIndexOneBased)

        // Malformed bundles safely return null instead of crashing
        assertNull(ReaderBookmarkPeekStateNullableSaver.restore("corrupt"))
        assertNull(ReaderBookmarkPeekStateNullableSaver.restore(listOf("IN_READER_SHEET", true)))
        assertNull(
            ReaderBookmarkPeekStateNullableSaver.restore(
                listOf("UNKNOWN_ORIGIN", true, 6001, "ch", false, 0, 0, "", "", 0, 0, 0, 0),
            ),
        )
        assertNull(
            ReaderBookmarkPeekStateNullableSaver.restore(
                listOf("IN_READER_SHEET", "notBool", 6001, "ch", false, 0, 0, "", "", 0, 0, 0, 0),
            ),
        )
        assertNull(
            ReaderBookmarkPeekStateNullableSaver.restore(
                listOf("IN_READER_SHEET", true, "badCid", "ch", false, 0, 0, "", "", 0, 0, 0, 0),
            ),
        )
    }

    @Test
    fun formatBookmarkPeekOriginSummary_formatsPageNumberOrPercentageCleanly() {
        val withPage = ReaderProgressSnapshot(
            vid = 501,
            cid = 6002,
            volumeTitle = "第一卷",
            chapterTitle = "第三章 迷雾",
            paragraphIndex = 40,
            charOffset = 0,
            progressPermille = 420,
            pageIndexOneBased = 100,
        )
        assertEquals(
            "第三章 迷雾 · 第 100 页",
            formatBookmarkPeekOriginSummary(
                origin = withPage,
                formatPage = { "第 %1\$d 页".format(it) },
                formatPercent = { "%1\$d%%".format(it) },
            ),
        )

        val entitySnapshot = ReadingProgressEntity(
            aid = 1587,
            vid = 501,
            cid = 6002,
            volumeTitle = "第一卷",
            chapterTitle = "第三章 迷雾",
            paragraphIndex = 40,
            charOffset = 0,
            progressPermille = 426,
            updatedAtMs = 1_000L,
        ).toReaderProgressSnapshot()
        assertEquals(
            "第三章 迷雾 · 43%",
            formatBookmarkPeekOriginSummary(
                origin = entitySnapshot,
                formatPage = { "第 %1\$d 页".format(it) },
                formatPercent = { "%1\$d%%".format(it) },
            ),
        )

        val volumeFallback = ReaderProgressSnapshot(
            vid = 501,
            cid = 6002,
            volumeTitle = "第一卷",
            chapterTitle = "   ",
            progressPermille = 0,
            pageIndexOneBased = 0,
        )
        assertEquals(
            "第一卷 · 0%",
            formatBookmarkPeekOriginSummary(
                origin = volumeFallback,
                formatPage = { "第 %1\$d 页".format(it) },
                formatPercent = { "%1\$d%%".format(it) },
            ),
        )

        val barePercent = ReaderProgressSnapshot(
            vid = 501,
            cid = 6002,
            volumeTitle = "",
            chapterTitle = "",
            progressPermille = 1000,
            pageIndexOneBased = 0,
        )
        assertEquals(
            "100%",
            formatBookmarkPeekOriginSummary(
                origin = barePercent,
                formatPage = { "第 %1\$d 页".format(it) },
                formatPercent = { "%1\$d%%".format(it) },
            ),
        )
    }
}
