package org.mewx.wenku8.comic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * 拷贝漫画（mangacopy / copymanga）数据源。
 *
 * 端点在网页版 JS 里逆向得到：
 *  - 搜索 /api/v3/search/comic?q=&limit=&offset=&platform=1
 *  - 详情 /api/v3/comic2/{path_word}?platform=1
 *  - 目录 /api/v3/comic/{path_word}/group/default/chapters
 *  - 图片 /api/v3/comic/{path_word}/chapter2/{uuid}
 *
 * 详情/目录/图片需要登录态（Authorization: Token xxx），且出口 IP 不能被风控，
 * 否则返回 code 210。token 在 App 内输入（ComicStore.copymangaToken），
 * 也可由构建期注入（BuildConfig.COPYMANGA_TOKEN）作为兜底。
 */
class ComicCopymangaSource : ComicSource {
    override val id: String = ID
    override val name: String = "拷贝漫画"

    private val hosts = listOf(
        "https://api.mangacopy.com",
        "https://api.copy4000.com",
        "https://api.copymanga.fun",
    )

    private val token: String
        get() {
            val fromPrefs = ComicStore.copymangaToken()
            if (fromPrefs.isNotBlank()) return fromPrefs
            return runCatching { org.mewx.wenku8.BuildConfig.COPYMANGA_TOKEN }.getOrDefault("")
        }

    private suspend fun getJson(pathAndQuery: String): JSONObject? = withContext(Dispatchers.IO) {
        for (base in hosts) {
            val url = base + pathAndQuery
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 12000
                conn.readTimeout = 20000
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept", "application/json, text/plain, */*")
                conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
                conn.setRequestProperty("Referer", "https://www.mangacopy.com/")
                conn.setRequestProperty("Origin", "https://www.mangacopy.com")
                if (token.isNotEmpty()) conn.setRequestProperty("Authorization", "Token " + token)
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    continue
                }
                val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                conn.disconnect()
                val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
                if (json.optInt("code", -1) == 200) return@withContext json
            } catch (_: Throwable) {
                // 换下一个域名重试
            }
        }
        null
    }

    override suspend fun search(query: String, page: Int): List<ComicSummary> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val offset = (page - 1).coerceAtLeast(0) * PAGE_SIZE
        val json = getJson(
            "/api/v3/search/comic?q=" + q + "&limit=" + PAGE_SIZE + "&offset=" + offset + "&platform=1"
        ) ?: return emptyList()
        val list = json.optJSONObject("results")?.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<ComicSummary>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            out.add(
                ComicSummary(
                    id = o.optString("path_word"),
                    title = o.optString("name"),
                    author = authors(o),
                    coverUrl = o.optString("cover").ifBlank { null },
                )
            )
        }
        return out
    }

    override suspend fun detail(comicId: String): ComicDetail {
        val json = getJson("/api/v3/comic2/" + comicId + "?platform=1")
            ?: throw IllegalStateException("接口无响应（可能被风控或未配置 token）")
        val comic = json.optJSONObject("results")?.optJSONObject("comic")
            ?: throw IllegalStateException("返回数据缺少 comic 字段")
        return ComicDetail(
            id = comicId,
            title = comic.optString("name"),
            author = authors(comic),
            description = comic.optString("brief").ifBlank { comic.optString("description") },
            coverUrl = comic.optString("cover").ifBlank { null },
            status = statusText(comic),
            tags = tags(comic),
        )
    }

    override suspend fun chapters(comicId: String): List<ComicChapter> {
        val json = getJson(
            "/api/v3/comic/" + comicId + "/group/default/chapters?limit=500&offset=0&platform=1"
        ) ?: return emptyList()
        val list = json.optJSONObject("results")?.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<ComicChapter>(list.length())
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            out.add(
                ComicChapter(
                    id = o.optString("uuid"),
                    title = o.optString("name"),
                    index = o.optInt("index", i),
                )
            )
        }
        return out
    }

    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> {
        val json = getJson("/api/v3/comic/" + comicId + "/chapter2/" + chapterId + "?platform=1")
            ?: return emptyList()
        val contents: JSONArray? = json.optJSONObject("results")
            ?.optJSONObject("chapter")
            ?.optJSONArray("contents")
        if (contents == null) return emptyList()
        val out = ArrayList<String>(contents.length())
        for (i in 0 until contents.length()) {
            val o = contents.optJSONObject(i) ?: continue
            val u = o.optString("url")
            if (u.isNotEmpty()) out.add(u)
        }
        return out
    }

    private fun authors(o: JSONObject): String {
        val arr = o.optJSONArray("author") ?: return o.optString("author")
        val names = ArrayList<String>()
        for (i in 0 until arr.length()) {
            names.add(arr.optJSONObject(i)?.optString("name").orEmpty())
        }
        return names.filter { it.isNotEmpty() }.joinToString(" / ")
    }

    private fun statusText(o: JSONObject): String {
        val v = o.optJSONObject("status")?.optInt("value", 0) ?: 0
        return when (v) {
            0 -> "连载中"
            1 -> "已完结"
            else -> ""
        }
    }

    private fun tags(o: JSONObject): List<String> {
        val arr = o.optJSONArray("theme") ?: return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val n = arr.optJSONObject(i)?.optString("name").orEmpty()
            if (n.isNotEmpty()) out.add(n)
        }
        return out
    }

    companion object {
        const val ID = "copymanga"
        private const val PAGE_SIZE = 20
        private const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        fun hasToken(): Boolean {
            if (ComicStore.copymangaToken().isNotBlank()) return true
            return runCatching { org.mewx.wenku8.BuildConfig.COPYMANGA_TOKEN.isNotBlank() }.getOrDefault(false)
        }
    }
}
