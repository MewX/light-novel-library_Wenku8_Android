package org.mewx.wenku8.comic

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val BROWSER_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private suspend fun httpGet(url: String, referer: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", BROWSER_UA)
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9")
        conn.setRequestProperty("Referer", referer)
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            return@runCatching null
        }
        val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        conn.disconnect()
        body
    }.getOrNull()
}

/**
 * 漫画柜（manhuagui）。
 * 搜索 / 详情 / 目录可直接解析 HTML（实测：搜索能出作品，详情页含 657 个章节 id）。
 * 章节图片由网页脚本动态加载（章节 HTML 里没有 pVars / 图片数组），
 * 客户端在不执行 JS 的情况下拿不到图片地址，因此 pageUrls 返回空。
 */
class ManhuaguiSource : ComicSource {
    override val id: String = "manhuagui"
    override val name: String = "漫画柜（搜索/目录可用，图片需JS）"

    private val base = "https://www.manhuagui.com"

    override suspend fun search(query: String, page: Int): List<ComicSummary> {
        val html = httpGet("$base/s/" + URLEncoder.encode(query.trim(), "UTF-8") + ".html", base) ?: return emptyList()
        return Regex("<a[^>]+href=\"(/comic/(\\d+)/)\"[^>]*title=\"([^\"]*)\"")
            .findAll(html)
            .map { m ->
                ComicSummary(
                    id = m.groupValues[2],
                    title = m.groupValues[3],
                    author = "",
                    coverUrl = null,
                )
            }
            .distinctBy { it.id }
            .toList()
    }

    override suspend fun detail(comicId: String): ComicDetail {
        val html = httpGet("$base/comic/$comicId/", base)
            ?: throw IllegalStateException("漫画柜详情页无法访问")
        val title = Regex("<h1[^>]*>([^<]+)</h1>").find(html)?.groupValues?.get(1)?.trim().orEmpty()
        return ComicDetail(
            id = comicId,
            title = title.ifEmpty { "漫画柜作品 $comicId" },
            author = "",
            description = "",
            coverUrl = null,
            status = "",
            tags = listOf("漫画柜"),
        )
    }

    override suspend fun chapters(comicId: String): List<ComicChapter> {
        val html = httpGet("$base/comic/$comicId/", base) ?: return emptyList()
        val ids = Regex("/comic/$comicId/(\\d+)/?")
            .findAll(html)
            .map { it.groupValues[1] }
            .distinct()
            .toList()
        return ids.mapIndexed { index, cid -> ComicChapter(cid, "第 " + (index + 1) + " 话", index) }
    }

    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> = emptyList()
}

/** 动漫屋 dm5：页面由脚本渲染。 */
class Dm5Source : ComicSource {
    override val id: String = "dm5"
    override val name: String = "动漫屋（需JS渲染，不可用）"
    override suspend fun search(query: String, page: Int): List<ComicSummary> = emptyList()
    override suspend fun detail(comicId: String): ComicDetail =
        throw IllegalStateException("动漫屋页面由脚本渲染，无公开接口")
    override suspend fun chapters(comicId: String): List<ComicChapter> = emptyList()
    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> = emptyList()
}

/** 包子漫画 baozimh：人机验证挑战。 */
class BaozimhSource : ComicSource {
    override val id: String = "baozimh"
    override val name: String = "包子漫画（人机验证，不可用）"
    override suspend fun search(query: String, page: Int): List<ComicSummary> = emptyList()
    override suspend fun detail(comicId: String): ComicDetail =
        throw IllegalStateException("包子漫画有验证码挑战，需要浏览器环境")
    override suspend fun chapters(comicId: String): List<ComicChapter> = emptyList()
    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> = emptyList()
}

/** kox.moe：Cloudflare 挑战。 */
class KoxSource : ComicSource {
    override val id: String = "kox"
    override val name: String = "kox.moe（Cloudflare 拦截，不可用）"
    override suspend fun search(query: String, page: Int): List<ComicSummary> = emptyList()
    override suspend fun detail(comicId: String): ComicDetail =
        throw IllegalStateException("kox.moe 有 Cloudflare 挑战")
    override suspend fun chapters(comicId: String): List<ComicChapter> = emptyList()
    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> = emptyList()
}

/** 哔哩哔哩漫画：接口需要签名与登录态。 */
class BilibiliMangaSource : ComicSource {
    override val id: String = "bilibili"
    override val name: String = "哔哩哔哩漫画（需签名登录，不可用）"
    override suspend fun search(query: String, page: Int): List<ComicSummary> = emptyList()
    override suspend fun detail(comicId: String): ComicDetail =
        throw IllegalStateException("哔哩哔哩漫画接口需要签名与登录态")
    override suspend fun chapters(comicId: String): List<ComicChapter> = emptyList()
    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> = emptyList()
}

/** 快看漫画：搜索接口被拦。 */
class KuaikanSource : ComicSource {
    override val id: String = "kuaikan"
    override val name: String = "快看漫画（接口被拦，不可用）"
    override suspend fun search(query: String, page: Int): List<ComicSummary> = emptyList()
    override suspend fun detail(comicId: String): ComicDetail =
        throw IllegalStateException("快看漫画接口返回被拦截")
    override suspend fun chapters(comicId: String): List<ComicChapter> = emptyList()
    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> = emptyList()
}
