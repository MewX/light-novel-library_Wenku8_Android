package org.mewx.wenku8.comic

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ComicHomeScreen(source: ComicSource, onOpenComic: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<ComicSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    var tokenInput by remember { mutableStateOf(ComicStore.copymangaToken()) }
    var sourceTick by remember { mutableStateOf(0) }
    val sourceNow = remember(sourceTick) { ComicSourceRegistry.active() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(query, sourceNow.id, sourceTick) {
        loading = true
        error = null
        delay(180)
        runCatching { sourceNow.search(query) }
            .onSuccess { results = it }
            .onFailure { error = it.message ?: "搜索失败" }
        loading = false
    }

    val shelf = ComicStore.shelf()

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(text = "漫画阅读器", style = MaterialTheme.typography.headlineSmall)
            Text(
                text = "数据源：" + sourceNow.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ComicSourceRegistry.all.forEach { s ->
                    TextButton(onClick = {
                        ComicStore.setActiveSource(s.id)
                        sourceTick++
                    }) {
                        Text(if (s.id == sourceNow.id) "[" + shortSourceName(s.id) + "]" else shortSourceName(s.id))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("搜索作品 / 作者") }
            )
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(
                enabled = !syncing,
                onClick = {
                    syncing = true
                    scope.launch {
                        val count = runCatching {
                            val all = sourceNow.search("")
                            ComicShelfBridge.addToOriginalShelf(
                                context,
                                all.map { s ->
                                    ComicDetail(
                                        id = s.id,
                                        title = s.title,
                                        author = s.author,
                                        description = "",
                                        coverUrl = s.coverUrl,
                                        status = "连载中",
                                        tags = listOf("漫画"),
                                    )
                                }
                            )
                        }.getOrElse { -1 }
                        syncing = false
                        Toast.makeText(
                            context,
                            if (count >= 0) "已写入原版书架 " + count + " 部" else "写入失败",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            ) {
                Text(if (syncing) "写入中…" else "写入原版书架（3D 书脊）")
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    label = { Text("拷贝漫画 Token（可留空）") }
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = {
                    ComicStore.setCopymangaToken(tokenInput)
                    ComicStore.setActiveSource(if (tokenInput.isBlank()) "demo" else "copymanga")
                    sourceTick++
                    Toast.makeText(
                        context,
                        if (tokenInput.isBlank()) "已切回演示源" else "Token 已保存，已切到拷贝漫画",
                        Toast.LENGTH_SHORT
                    ).show()
                }) { Text("保存") }
            }
        }

        when {
            loading -> Row(
                modifier = Modifier.fillMaxWidth().height(160.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) { CircularProgressIndicator() }

            error != null -> ComicEmptyHint("加载失败：" + error)

            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (shelf.isNotEmpty() && query.isBlank()) {
                    item { ComicSectionTitle("我的书架") }
                    items(shelf.size) { i ->
                        val entry = shelf[i]
                        ComicRow(
                            title = entry.second,
                            subtitle = "点击继续阅读",
                            onClick = { onOpenComic(entry.first) }
                        )
                    }
                }
                item { ComicSectionTitle(if (query.isBlank()) "全部作品" else "搜索结果") }
                if (results.isEmpty()) {
                    item {
                        ComicEmptyHint(
                            if (sourceNow.id == "copymanga") "没有结果：可能被风控或 token 失效" else "没有找到匹配的作品"
                        )
                    }
                } else {
                    items(results.size) { i ->
                        val comic = results[i]
                        ComicRow(
                            title = comic.title,
                            subtitle = comic.author,
                            onClick = { onOpenComic(comic.id) }
                        )
                    }
                }
            }
        }
    }
}

private fun shortSourceName(id: String): String = when (id) {
    "demo" -> "演示"
    "copymanga" -> "拷贝"
    "manhuagui" -> "漫画柜"
    "dm5" -> "动漫屋"
    "baozimh" -> "包子"
    "kox" -> "kox"
    "bilibili" -> "B站"
    "kuaikan" -> "快看"
    else -> id
}
