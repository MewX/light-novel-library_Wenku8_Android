package org.mewx.wenku8.comic

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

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

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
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

    when (val current = route.value) {
        is ComicRoute.Home -> ComicHomeScreen(
            source = source,
            onOpenComic = { route.value = ComicRoute.Detail(it) }
        )

        is ComicRoute.Detail -> ComicDetailScreen(
            source = source,
            comicId = current.comicId,
            onBack = { route.value = ComicRoute.Home },
            onOpenChapter = { chapterId -> route.value = ComicRoute.Reader(current.comicId, chapterId) }
        )

        is ComicRoute.Reader -> ComicReaderScreen(
            source = source,
            comicId = current.comicId,
            chapterId = current.chapterId,
            onBack = { route.value = ComicRoute.Detail(current.comicId) },
            onOpenChapter = { chapterId -> route.value = ComicRoute.Reader(current.comicId, chapterId) },
            onOpenComic = { route.value = ComicRoute.Detail(it) }
        )
    }
}
