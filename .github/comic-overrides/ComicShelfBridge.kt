package org.mewx.wenku8.comic

import android.content.Context
import org.mewx.wenku8.Wenku8V2Application
import org.mewx.wenku8.data.local.db.entity.NovelEntity

/**
 * 把漫画作品写入原版书架数据库（novels 表，in_bookshelf = 1），
 * 这样原版书架的三视图（含 3D 立体书脊）就会显示这些作品。
 *
 * aid 用漫画 id 的稳定哈希映射到 7 亿段，避免与文库真实 aid（四位数）冲突。
 */
object ComicShelfBridge {

    fun stableAid(comicId: String): Int {
        var h = 7
        for (c in comicId) {
            h = h * 31 + c.code
        }
        return 700_000_000 + (h and 0x0FFF_FFFF)
    }

    suspend fun addToOriginalShelf(context: Context, comics: List<ComicDetail>): Int {
        val app = context.applicationContext as? Wenku8V2Application ?: return 0
        val dao = app.appContainer.database.novelDao()
        val base = dao.getMaxBookshelfSortOrder()
        val now = System.currentTimeMillis()
        val rows = comics.mapIndexed { index, comic ->
            NovelEntity(
                aid = stableAid(comic.id),
                title = comic.title,
                author = comic.author,
                bookStatus = comic.status,
                tagsCsv = comic.tags.joinToString(","),
                introShort = comic.description.take(200),
                fullIntro = comic.description,
                inBookshelf = true,
                shelfCategory = NovelEntity.DEFAULT_SHELF_CATEGORY,
                shelfSortOrder = base + index + 1,
                lastAccessedMs = now,
            )
        }
        dao.upsertNovels(rows)
        return rows.size
    }
}
