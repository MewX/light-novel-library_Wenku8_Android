package org.mewx.wenku8.comic

import android.content.Context
import android.content.SharedPreferences

object ComicStore {
    private const val FILE = "comic_reader_prefs"
    private const val SEP = "\u0001"
    private lateinit var sp: SharedPreferences

    fun init(context: Context) {
        if (!this::sp.isInitialized) {
            sp = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        }
    }

    fun activeSourceId(): String = runCatching {
        sp.getString("active_source", ComicDemoSource.ID) ?: ComicDemoSource.ID
    }.getOrDefault(ComicDemoSource.ID)

    fun setActiveSource(id: String) {
        runCatching { sp.edit().putString("active_source", id).apply() }
    }

    fun shelf(): List<Pair<String, String>> = runCatching {
        (sp.getStringSet("shelf", emptySet()) ?: emptySet()).mapNotNull { entry ->
            val parts = entry.split(SEP)
            val id = parts.getOrNull(0) ?: return@mapNotNull null
            id to (parts.getOrNull(1) ?: id)
        }
    }.getOrDefault(emptyList())

    fun isOnShelf(id: String): Boolean = shelf().any { it.first == id }

    fun toggleShelf(id: String, title: String) {
        runCatching {
            val current = (sp.getStringSet("shelf", emptySet()) ?: emptySet()).toMutableSet()
            val existing = current.firstOrNull { it.split(SEP).firstOrNull() == id }
            if (existing != null) current.remove(existing) else current.add(id + SEP + title)
            sp.edit().putStringSet("shelf", current).apply()
        }
    }

    fun lastChapter(comicId: String): String? = runCatching {
        sp.getString("last_chapter_" + comicId, null)
    }.getOrNull()

    fun setLastChapter(comicId: String, chapterId: String) {
        runCatching { sp.edit().putString("last_chapter_" + comicId, chapterId).apply() }
    }

    /** 拷贝漫画登录 token（应用内输入，保存在本机，不进仓库）。 */
    fun copymangaToken(): String = runCatching {
        sp.getString("copymanga_token", "") ?: ""
    }.getOrDefault("")

    fun setCopymangaToken(value: String) {
        runCatching { sp.edit().putString("copymanga_token", value.trim()).apply() }
    }

    fun lastPage(comicId: String, chapterId: String): Int = runCatching {
        sp.getInt("page_" + comicId + "_" + chapterId, 0)
    }.getOrDefault(0)

    fun setLastPage(comicId: String, chapterId: String, page: Int) {
        runCatching { sp.edit().putInt("page_" + comicId + "_" + chapterId, page).apply() }
    }
}
