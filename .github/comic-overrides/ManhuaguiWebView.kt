package org.mewx.wenku8.comic

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 漫画柜的图片地址由网页脚本动态拼出（pVars.manga.filePath + hamreus.com），
 * 纯 HTTP 拿不到。这里用隐藏 WebView 执行其 JS，轮询抓取 img 地址。
 */
object ManhuaguiWebView {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private val main = Handler(Looper.getMainLooper())

    private var webView: WebView? = null
    private var pending: ((List<String>) -> Unit)? = null

    private fun appContext(): Context? = runCatching {
        val cls = Class.forName("android.app.ActivityThread")
        val method = cls.getMethod("currentApplication")
        method.invoke(null) as? Context
    }.getOrNull()

    private fun ensureWebView(): WebView? {
        webView?.let { return it }
        val ctx = appContext() ?: return null
        val wv = WebView(ctx)
        runCatching {
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.userAgentString = UA
            wv.settings.loadsImagesAutomatically = false
        }
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                view?.postDelayed({ extract(view) }, 3000)
            }
        }
        webView = wv
        return wv
    }

    private fun extract(view: WebView) {
        val js = "(function(){var a=[],im=document.querySelectorAll('img');" +
            "for(var i=0;i<im.length;i++){var s=im[i].src||'';" +
            "if(s.indexOf('hamreus')>0||s.indexOf('mhgui')>0){a.push(s)}}return JSON.stringify(a)})()"
        view.evaluateJavascript(js) { value ->
            val urls = ArrayList<String>()
            runCatching {
                var json = value?.trim().orEmpty()
                json = json.removePrefix("\"").removeSuffix("\"")
                json = json.replace("\\\"", "\"").replace("\\\\", "\\")
                val arr = JSONArray(if (json.startsWith("[")) json else "[]")
                for (i in 0 until arr.length()) {
                    val u = arr.optString(i, "")
                    val fixed = if (u.startsWith("//")) "https:" + u else u
                    if (fixed.isNotEmpty() &&
                        (fixed.contains("hamreus") || fixed.contains("mhgui")) &&
                        !urls.contains(fixed)
                    ) {
                        urls.add(fixed)
                    }
                }
            }
            finish(urls)
        }
    }

    private fun finish(urls: List<String>) {
        val cb = pending ?: return
        pending = null
        runCatching { cb(urls) }
    }

    fun prewarm() {
        main.post { ensureWebView() }
    }

    suspend fun fetchImages(chapterUrl: String): List<String> = suspendCancellableCoroutine { cont ->
        val done = AtomicBoolean(false)
        fun complete(urls: List<String>) {
            if (done.compareAndSet(false, true)) {
                runCatching { cont.resume(urls) }
            }
        }

        main.post {
            val wv = ensureWebView()
            if (wv == null) {
                complete(emptyList())
                return@post
            }

            var attempts = 8
            pending = { urls ->
                if (urls.isEmpty() && attempts > 0) {
                    attempts -= 1
                    main.postDelayed({ extract(wv) }, 1500)
                } else {
                    complete(urls)
                }
            }

            runCatching { wv.loadUrl(chapterUrl) }

            main.postDelayed({ complete(emptyList()) }, 25000)
        }
    }
}
