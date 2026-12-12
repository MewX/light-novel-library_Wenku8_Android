package org.mewx.wenku8.comic

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 拷贝漫画数据源。
 *
 * 关键点：必须伪装成官方 App 3.0.0（签名头），否则一律返回 code 210：
 *  - User-Agent: COPY/3.0.0
 *  - x-auth-timestamp + x-auth-signature = HMAC-SHA256(secret, ts)
 *  - deviceinfo / device / pseudoid 三条设备指纹
 *  - authorization 用 "Token+"（不带真 token 时），写成 "Token" 会被风控
 */
class ComicCopymangaSource : ComicSource {
    override val id: String = ID
    override val name: String = "拷贝漫画"

    private val hosts = listOf(
        "https://api.copy2000.online",
        "https://api.copy4000.com",
        "https://api.mangacopy.com",
    )

    private val secretBase64 = "M2FmMDg1OTAzMTEwMzJlZmUwNjYwNTUwYTA1NjNhNTM="
    private val umString = "b4c89ca4104ea9a97750314d791520ac"

    private val deviceInfo: String by lazy {
        "${Random.nextInt(1000000, 10000000)}V-${Random.nextInt(1000, 10000)}"
    }

    private val device: String by lazy {
        fun a() = ('A' + Random.nextInt(0, 26))
        fun d() = ('0' + Random.nextInt(0, 10))
        "" + a() + a() + d() + a() + "." + d() + d() + d() + d() + d() + d() + "." + d() + d() + d()
    }

    private val pseudoid: String by lazy {
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        (1..16).map { chars[Random.nextInt(0, chars.length)] }.joinToString("")
    }

    private fun token(): String = runCatching { ComicStore.copymangaToken() }.getOrDefault("")

    private fun signature(ts: String): String = runCatching {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(Base64.decode(secretBase64, Base64.DEFAULT), "HmacSHA256"))
        mac.doFinal(ts.toByteArray(Charsets.UTF_8))
            .joinToString("") { String.format("%02x", it.toInt() and 0xff) }
    }.getOrDefault("")

    private fun headers(): Map<String, String> {
        val ts = (System.currentTimeMillis() / 1000).toString()
        val now = java.util.Calendar.getInstance()
        val dt = String.format(
            "%04d.%02d.%02d",
            now.get(java.util.Calendar.YEAR),
            now.get(java.util.Calendar.MONTH) + 1,
            now.get(java.util.Calendar.DAY_OF_MONTH)
        )
        val tk = token()
        val auth = if (tk.isBlank()) "Token+" else "Token " + tk
        return mapOf(
            "User-Agent" to "COPY/3.0.0",
            "source" to "copyApp",
            "deviceinfo" to deviceInfo,
            "dt" to dt,
            "platform" to "3",
            "referer" to "com.copymanga.app-3.0.0",
            "version" to "3.0.0",
            "device" to device,
            "pseudoid" to pseudoid,
            "Accept" to "application/json",
            "region" to "1",
            "authorization" to auth,
            "umstring" to umString,
            "x-auth-timestamp" to ts,
            "x-auth-signature" to signature(ts),
        )
    }

    private suspend fun getJson(pathAndQuery: String): JSONObject? = withContext(Dispatchers.IO) {
        for (base in hosts) {
            try {
                val conn = URL(base + pathAndQuery).openConnection() as HttpURLConnection
                conn.connectTimeout = 12000
                conn.readTimeout = 20000
                headers().forEach { (k, v) -> conn.setRequestProperty(k, v) }
                val body = runCatching {
                    conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
                conn.disconnect()
                if (body == null) continue
                val json = runCatching { JSONObject(body) }.getOrNull() ?: continue
                val c = json.optInt("code", -1)
                if (c == 200) return@withContext json
                Log.d("ComicCopy", base + " code=" + c + " " + json.optString("message").take(40))
                if (c == 210) {
                    throw IllegalStateException("拷贝漫画限流/风控：" + json.optString("message").take(60))
                }
            } catch (e: IllegalStateException) {
                throw e
            } catch (_: Throwable) {
                // 换下一个域名
            }
        }
        null
    }

    override suspend fun search(query: String, page: Int): List<ComicSummary> {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val offset = (page - 1).coerceAtLeast(0) * PAGE_SIZE
        val json = getJson(
            "/api/v3/search/comic?q=" + q + "&limit=" + PAGE_SIZE + "&offset=" + offset +
                "&platform=3&in_mainland=true"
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
        val json = getJson("/api/v3/comic2/" + comicId + "?in_mainland=true&request_id=&platform=3")
            ?: throw IllegalStateException("拷贝漫画详情获取失败（限流或网络）")
        val results = json.optJSONObject("results")
        val comic = results?.optJSONObject("comic")
            ?: throw IllegalStateException("详情数据缺少 comic 字段")
        val groups = results.optJSONObject("groups")
        val groupKey = groups?.keys()?.asSequence()?.firstOrNull() ?: "default"
        groupCache[comicId] = groupKey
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
        var group = groupCache[comicId]
        if (group == null) {
            runCatching { detail(comicId) }
            group = groupCache[comicId] ?: "default"
        }
        val json = getJson(
            "/api/v3/comic/" + comicId + "/group/" + group +
                "/chapters?limit=500&offset=0&platform=3&in_mainland=true"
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
        val json = getJson(
            "/api/v3/comic/" + comicId + "/chapter2/" + chapterId + "?platform=3&in_mainland=true"
        ) ?: return emptyList()
        val contents = json.optJSONObject("results")
            ?.optJSONObject("chapter")
            ?.optJSONArray("contents") ?: return emptyList()
        val out = ArrayList<String>(contents.length())
        for (i in 0 until contents.length()) {
            val u = contents.optJSONObject(i)?.optString("url").orEmpty()
            if (u.isNotEmpty()) out.add(u)
        }
        return out
    }

    private fun authors(o: JSONObject): String {
        val arr = o.optJSONArray("author") ?: return o.optString("author")
        val names = ArrayList<String>()
        for (i in 0 until arr.length()) {
            val n = arr.optJSONObject(i)?.optString("name").orEmpty()
            if (n.isNotEmpty()) names.add(n)
        }
        return names.joinToString(" / ")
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
        private val groupCache = HashMap<String, String>()

        // 不填 token 也能用（签名头已包含），所以恒为 true
        fun hasToken(): Boolean = true
    }
}
