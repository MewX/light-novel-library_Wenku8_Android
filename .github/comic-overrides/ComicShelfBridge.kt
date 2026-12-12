package org.mewx.wenku8.comic

import android.content.Context
import org.mewx.wenku8.Wenku8V2Application
import org.mewx.wenku8.data.local.db.entity.NovelEntity

/**
 * 把漫画作品写入原版书架数据库（novels 表，in_bookshelf = 1），
 * 并记住 aid <-> comicId 的映射，供原版书架点击后跳转到漫画详情。
 */
object ComicShelfBridge {

    private const val PREF = "comic_shelf_map_v1"

    fun stableAid(comicId: String): Int {
        var h = 7
        for (c in comicId) {
            h = h * 31 + c.code
        }
        return 700_000_000 + (h and 0x0FFF_FFFF)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun rememberMapping(context: Context, aid: Int, comicId: String) {
        prefs(context).edit().putString("aid_" + aid, comicId).apply()
    }

    fun comicIdForAid(context: Context, aid: Int): String? =
        prefs(context).getString("aid_" + aid, null)

    suspend fun addToOriginalShelf(context: Context, comics: List<ComicDetail>): Int {
        val app = context.applicationContext as? Wenku8V2Application ?: return 0
        val dao = app.appContainer.database.novelDao()
        val base = dao.getMaxBookshelfSortOrder()
        val now = System.currentTimeMillis()
        val rows = comics.mapIndexed { index, comic ->
            val aid = stableAid(comic.id)
            rememberMapping(context, aid, comic.id)
            NovelEntity(
                aid = aid,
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
