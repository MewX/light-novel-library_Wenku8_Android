package org.mewx.wenku8.comic

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

private const val TAG = "ComicNav"

internal sealed interface ComicRoute {
    data object Home : ComicRoute
    data class Detail(val comicId: String) : ComicRoute
    data class Reader(val comicId: String, val chapterId: String) : ComicRoute
}

class ComicActivity : ComponentActivity() {

    private val route: MutableState<ComicRoute> = mutableStateOf(ComicRoute.Home)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ComicStore.init(this)
        ComicSourceRegistry.init()

        // 原版书架（3D 书脊）点击时带过来的 comic_aid
        val incomingAid = intent?.getIntExtra("comic_aid", 0) ?: 0
        if (incomingAid > 0) {
            val comicId = ComicShelfBridge.comicIdForAid(this, incomingAid)
            Log.d(TAG, "launched from shelf, aid=" + incomingAid + " comic=" + comicId)
            if (comicId != null) {
                route.value = ComicRoute.Detail(comicId)
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                Log.d(TAG, "back pressed, route=" + route.value)
                when (val current = route.value) {
                    is ComicRoute.Home -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                    is ComicRoute.Detail -> route.value = ComicRoute.Home
                    is ComicRoute.Reader -> route.value = ComicRoute.Detail(current.comicId)
                }
            }
        })

        // 自检入口（不改界面）：am start ... --es webtest true
        if (intent?.getBooleanExtra("webtest", false) == true) {
            Thread {
                val urls = kotlinx.coroutines.runBlocking {
                    ManhuaguiWebView.fetchImages("https://www.manhuagui.com/comic/1128/9771.html")
                }
                Log.d("WebTest", "images=" + urls.size + " first=" + (urls.firstOrNull() ?: "none"))
            }.start()
        }

        setContent {
            ComicTheme {
                ComicApp(route)
            }
        }
    }
}

@Composable
private fun ComicApp(route: MutableState<ComicRoute>) {
    val source = ComicSourceRegistry.active()
    Log.d(TAG, "compose route=" + route.value)

    when (val current = route.value) {
        is ComicRoute.Home -> ComicHomeScreen(
            source = source,
            onOpenComic = {
                Log.d(TAG, "row tapped, comic=" + it)
                route.value = ComicRoute.Detail(it)
            }
        )

        is ComicRoute.Detail -> ComicDetailScreen(
            source = source,
            comicId = current.comicId,
            onBack = {
                Log.d(TAG, "detail back button")
                route.value = ComicRoute.Home
            },
            onOpenChapter = {
                Log.d(TAG, "chapter tapped, chapter=" + it)
                route.value = ComicRoute.Reader(current.comicId, it)
            }
        )

        is ComicRoute.Reader -> ComicReaderScreen(
            source = source,
            comicId = current.comicId,
            chapterId = current.chapterId,
            onBack = {
                Log.d(TAG, "reader back button")
                route.value = ComicRoute.Detail(current.comicId)
            },
            onOpenChapter = {
                Log.d(TAG, "reader next/prev chapter=" + it)
                route.value = ComicRoute.Reader(current.comicId, it)
            },
            onOpenComic = { route.value = ComicRoute.Detail(it) }
        )
    }
}
