package org.mewx.wenku8.data.local.db.dao

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.mewx.wenku8.data.local.db.entity.ChapterEntity
import org.mewx.wenku8.data.local.db.entity.VolumeEntity

/**
 * Projection returned when looking up which volume currently owns a chapter (`cid`) so
 * `NovelTocSyncRepository` can heal `reading_progress.vid` & `volume_title` after TOC updates.
 */
data class ChapterVolumeOwner(
    @ColumnInfo(name = "vid") val vid: Int,
    @ColumnInfo(name = "volume_title") val volumeTitle: String,
    @ColumnInfo(name = "chapter_title") val chapterTitle: String,
)

/**
 * DAO for `volumes` and `chapters` TOC index tables.
 *
 * Note on SQLite bind-parameter limits:
 * Android API 24–30 bundles SQLite with `SQLITE_MAX_VARIABLE_NUMBER = 999`. Long-running series can
 * exceed 1,000 chapters, so pruning removed chapters via `WHERE cid NOT IN (:liveCids)` would throw
 * `SQLiteException: too many SQL variables`. Instead, [pruneObsoleteChapters] and
 * [pruneObsoleteVolumes] diff existing IDs against the live set in Kotlin and delete only obsolete
 * IDs in safe 400-ID chunks!
 */
@Dao
interface TocDao {

    @Upsert
    suspend fun upsertVolumes(volumes: List<VolumeEntity>)

    @Upsert
    suspend fun upsertChapters(chapters: List<ChapterEntity>)

    @Query("SELECT * FROM volumes WHERE aid = :aid ORDER BY volume_order ASC")
    fun observeVolumesForNovel(aid: Int): Flow<List<VolumeEntity>>

    @Query(
        """
        SELECT c.*
        FROM chapters AS c
        LEFT JOIN volumes AS v ON c.vid = v.vid
        WHERE c.aid = :aid
        ORDER BY COALESCE(v.volume_order, c.vid) ASC, c.chapter_order ASC
        """,
    )
    fun observeChaptersForNovel(aid: Int): Flow<List<ChapterEntity>>

    @Query("SELECT * FROM volumes WHERE aid = :aid ORDER BY volume_order ASC")
    suspend fun getVolumesForNovel(aid: Int): List<VolumeEntity>

    @Query(
        """
        SELECT c.*
        FROM chapters AS c
        LEFT JOIN volumes AS v ON c.vid = v.vid
        WHERE c.aid = :aid
        ORDER BY COALESCE(v.volume_order, c.vid) ASC, c.chapter_order ASC
        """,
    )
    suspend fun getChaptersForNovel(aid: Int): List<ChapterEntity>

    @Query(
        """
        SELECT c.aid AS aid,
               c.vid AS vid,
               v.volume_order AS volume_order,
               v.volume_title AS volume_title,
               c.cid AS cid,
               c.chapter_order AS chapter_order,
               c.chapter_title AS chapter_title,
               c.is_illustration_chapter AS is_illustration_chapter
        FROM chapters AS c
        INNER JOIN volumes AS v ON c.vid = v.vid
        WHERE c.aid = :aid
        ORDER BY v.volume_order ASC, c.chapter_order ASC
        """,
    )
    suspend fun getOrderedChaptersWithVolume(aid: Int): List<OrderedChapterWithVolume>

    @Query(
        """
        SELECT c.aid AS aid,
               c.vid AS vid,
               v.volume_order AS volume_order,
               v.volume_title AS volume_title,
               c.cid AS cid,
               c.chapter_order AS chapter_order,
               c.chapter_title AS chapter_title,
               c.is_illustration_chapter AS is_illustration_chapter
        FROM chapters AS c
        INNER JOIN volumes AS v ON c.vid = v.vid
        WHERE c.aid = :aid
        ORDER BY v.volume_order ASC, c.chapter_order ASC
        """,
    )
    fun observeOrderedChaptersWithVolume(aid: Int): Flow<List<OrderedChapterWithVolume>>

    @Query("SELECT vid FROM volumes WHERE aid = :aid")
    suspend fun getVolumeIdsForNovel(aid: Int): List<Int>

    @Query("SELECT cid FROM chapters WHERE aid = :aid")
    suspend fun getChapterIdsForNovel(aid: Int): List<Int>

    @Query(
        """
        SELECT * FROM volumes
        WHERE aid IN (:aids) AND vid > :afterVid
        ORDER BY vid ASC
        LIMIT :limit
        """,
    )
    suspend fun getVolumesForNovelsPage(
        aids: List<Int>,
        afterVid: Long,
        limit: Int = CURSOR_WINDOW_SAFE_PAGE_SIZE,
    ): List<VolumeEntity>

    @Query(
        """
        SELECT * FROM chapters
        WHERE aid IN (:aids) AND cid > :afterCid
        ORDER BY cid ASC
        LIMIT :limit
        """,
    )
    suspend fun getChaptersForNovelsPage(
        aids: List<Int>,
        afterCid: Long,
        limit: Int = CURSOR_WINDOW_SAFE_PAGE_SIZE,
    ): List<ChapterEntity>

    suspend fun getVolumesForNovels(aids: List<Int>): List<VolumeEntity> {
        if (aids.isEmpty()) return emptyList()
        val result = ArrayList<VolumeEntity>()
        aids.distinct().chunked(SQLITE_SAFE_BIND_CHUNK_SIZE).forEach { chunk ->
            var afterVid = Long.MIN_VALUE
            while (true) {
                val page = getVolumesForNovelsPage(
                    aids = chunk,
                    afterVid = afterVid,
                    limit = CURSOR_WINDOW_SAFE_PAGE_SIZE,
                )
                if (page.isEmpty()) break
                result.addAll(page)
                if (page.size < CURSOR_WINDOW_SAFE_PAGE_SIZE) break
                afterVid = page.last().vid.toLong()
            }
        }
        result.sortWith(compareBy<VolumeEntity>({ it.aid }, { it.volumeOrder }))
        return result
    }

    suspend fun getChaptersForNovels(aids: List<Int>): List<ChapterEntity> {
        if (aids.isEmpty()) return emptyList()
        val result = ArrayList<ChapterEntity>()
        aids.distinct().chunked(CHAPTER_WINDOW_SAFE_AID_CHUNK_SIZE).forEach { chunk ->
            var afterCid = Long.MIN_VALUE
            while (true) {
                val page = getChaptersForNovelsPage(
                    aids = chunk,
                    afterCid = afterCid,
                    limit = CURSOR_WINDOW_SAFE_PAGE_SIZE,
                )
                if (page.isEmpty()) break
                result.addAll(page)
                if (page.size < CURSOR_WINDOW_SAFE_PAGE_SIZE) break
                afterCid = page.last().cid.toLong()
            }
        }
        result.sortWith(compareBy<ChapterEntity>({ it.aid }, { it.vid }, { it.chapterOrder }))
        return result
    }

    @Query(
        """
        SELECT cid, aid
        FROM chapters
        WHERE cid > :afterCid
        ORDER BY cid ASC
        LIMIT :limit
        """,
    )
    suspend fun getChapterToNovelMappingsPage(
        afterCid: Long,
        limit: Int = ID_PAGE_SIZE,
    ): List<ChapterNovelMapping>

    suspend fun getAllChapterToNovelMappings(): List<ChapterNovelMapping> {
        val result = ArrayList<ChapterNovelMapping>()
        var afterCid = Long.MIN_VALUE
        while (true) {
            val page = getChapterToNovelMappingsPage(
                afterCid = afterCid,
                limit = ID_PAGE_SIZE,
            )
            if (page.isEmpty()) break
            result.addAll(page)
            if (page.size < ID_PAGE_SIZE) break
            afterCid = page.last().cid.toLong()
        }
        return result
    }

    @Query(
        """
        SELECT c.cid AS cid,
               c.aid AS aid,
               c.vid AS vid,
               COALESCE(v.volume_title, '') AS volume_title,
               c.chapter_title AS chapter_title
        FROM chapters AS c
        LEFT JOIN volumes AS v ON c.vid = v.vid
        WHERE c.cid > :afterCid
        ORDER BY c.cid ASC
        LIMIT :limit
        """,
    )
    suspend fun getChapterOwnerMappingsPage(
        afterCid: Long,
        limit: Int = CURSOR_WINDOW_SAFE_PAGE_SIZE,
    ): List<ChapterOwnerProjection>

    suspend fun getAllChapterOwnerMappings(): List<ChapterOwnerProjection> {
        val result = ArrayList<ChapterOwnerProjection>()
        var afterCid = Long.MIN_VALUE
        while (true) {
            val page = getChapterOwnerMappingsPage(
                afterCid = afterCid,
                limit = CURSOR_WINDOW_SAFE_PAGE_SIZE,
            )
            if (page.isEmpty()) break
            result.addAll(page)
            if (page.size < CURSOR_WINDOW_SAFE_PAGE_SIZE) break
            afterCid = page.last().cid.toLong()
        }
        return result
    }

    @Query("SELECT aid, COUNT(*) AS total_count FROM chapters GROUP BY aid")
    fun observeTotalChapterCountsByNovel(): Flow<List<NovelTotalChapterCount>>

    @Query(
        """
        SELECT c.aid AS aid, c.cid AS cid
        FROM chapters AS c
        LEFT JOIN volumes AS v ON c.vid = v.vid
        INNER JOIN novels AS n ON c.aid = n.aid
        WHERE n.in_bookshelf = 1
        ORDER BY c.aid ASC, COALESCE(v.volume_order, c.vid) ASC, c.chapter_order ASC
        """,
    )
    fun observeOrderedBookshelfChapterIds(): Flow<List<OrderedNovelChapterId>>

    @Query("DELETE FROM chapters WHERE aid = :aid AND cid IN (:obsoleteCids)")
    suspend fun deleteChaptersByIdsChunk(aid: Int, obsoleteCids: List<Int>)

    @Query("DELETE FROM volumes WHERE aid = :aid AND vid IN (:obsoleteVids)")
    suspend fun deleteVolumesByIdsChunk(aid: Int, obsoleteVids: List<Int>)

    @Query(
        """
        SELECT c.vid AS vid, v.volume_title AS volume_title, c.chapter_title AS chapter_title
        FROM chapters AS c
        INNER JOIN volumes AS v ON c.vid = v.vid
        WHERE c.aid = :aid AND c.cid = :cid
        LIMIT 1
        """,
    )
    suspend fun findVolumeOwnerForChapter(aid: Int, cid: Int): ChapterVolumeOwner?

    suspend fun pruneObsoleteChapters(aid: Int, liveCids: Set<Int>) {
        if (liveCids.isEmpty()) return
        val existingCids = getChapterIdsForNovel(aid)
        val obsoleteCids = existingCids.filter { it !in liveCids }
        obsoleteCids.chunked(SQLITE_SAFE_BIND_CHUNK_SIZE).forEach { chunk ->
            deleteChaptersByIdsChunk(aid, chunk)
        }
    }

    suspend fun pruneObsoleteVolumes(aid: Int, liveVids: Set<Int>) {
        if (liveVids.isEmpty()) return
        val existingVids = getVolumeIdsForNovel(aid)
        val obsoleteVids = existingVids.filter { it !in liveVids }
        obsoleteVids.chunked(SQLITE_SAFE_BIND_CHUNK_SIZE).forEach { chunk ->
            deleteVolumesByIdsChunk(aid, chunk)
        }
    }

    companion object {
        private const val SQLITE_SAFE_BIND_CHUNK_SIZE = 400
        private const val CHAPTER_WINDOW_SAFE_AID_CHUNK_SIZE = 50
        internal const val CURSOR_WINDOW_SAFE_PAGE_SIZE = 500
        private const val ID_PAGE_SIZE = 2_000
    }
}

data class OrderedNovelChapterId(
    @ColumnInfo(name = "aid") val aid: Int,
    @ColumnInfo(name = "cid") val cid: Int,
)

data class ChapterNovelMapping(
    @ColumnInfo(name = "cid") val cid: Int,
    @ColumnInfo(name = "aid") val aid: Int,
)

data class ChapterOwnerProjection(
    @ColumnInfo(name = "cid") val cid: Int,
    @ColumnInfo(name = "aid") val aid: Int,
    @ColumnInfo(name = "vid") val vid: Int,
    @ColumnInfo(name = "volume_title") val volumeTitle: String,
    @ColumnInfo(name = "chapter_title") val chapterTitle: String,
)

data class NovelTotalChapterCount(
    @ColumnInfo(name = "aid") val aid: Int,
    @ColumnInfo(name = "total_count") val totalCount: Int,
)

data class OrderedChapterWithVolume(
    @ColumnInfo(name = "aid") val aid: Int,
    @ColumnInfo(name = "vid") val vid: Int,
    @ColumnInfo(name = "volume_order") val volumeOrder: Int,
    @ColumnInfo(name = "volume_title") val volumeTitle: String,
    @ColumnInfo(name = "cid") val cid: Int,
    @ColumnInfo(name = "chapter_order") val chapterOrder: Int,
    @ColumnInfo(name = "chapter_title") val chapterTitle: String,
    @ColumnInfo(name = "is_illustration_chapter") val isIllustrationChapter: Boolean,
)
