package org.mewx.wenku8.comic

import kotlinx.coroutines.delay

object ComicSourceRegistry {
    private val sources = mutableListOf<ComicSource>()

    fun init() {
        if (sources.isNotEmpty()) return
        register(ComicDemoSource())
        register(ComicCopymangaSource())
        register(ManhuaguiSource())
        register(Dm5Source())
        register(BaozimhSource())
        register(KoxSource())
        register(BilibiliMangaSource())
        register(KuaikanSource())
    }

    fun register(source: ComicSource) {
        sources.removeAll { it.id == source.id }
        sources.add(source)
    }

    val all: List<ComicSource> get() = sources.toList()

    fun byId(id: String): ComicSource? = sources.firstOrNull { it.id == id }

    fun active(): ComicSource {
        val wanted = ComicStore.activeSourceId()
        byId(wanted)?.let { chosen ->
            if (chosen.id != ComicCopymangaSource.ID || ComicCopymangaSource.hasToken()) return chosen
        }
        if (ComicCopymangaSource.hasToken()) {
            byId(ComicCopymangaSource.ID)?.let { return it }
        }
        return byId(ComicDemoSource.ID) ?: sources.first()
    }
}

class ComicDemoSource : ComicSource {
    override val id: String = ID
    override val name: String = "本地演示源（离线）"

    private data class Item(val detail: ComicDetail, val chapters: List<ComicChapter>)

    private val library: List<Item> = listOf(
        item(
            "dungeon", "迷宫饭", "九井谅子",
            "地下城冒险者莱欧斯一行人为了救回被红龙吞掉的妹妹，决定把迷宫里的魔物全部煮来吃。",
            listOf("第1话 魔物的料理", "第2话 食人植物", "第3话 会动的盔甲")
        ),
        item(
            "frieren", "葬送的芙莉莲", "山田钟人 / 阿部司",
            "勇者一行打倒魔王之后，精灵魔法使芙莉莲踏上了理解人类与时间的长旅。",
            listOf("第1话 旅行的开端", "第2话 与辛美尔的约定")
        ),
        item(
            "spy", "间谍过家家", "远藤达哉",
            "间谍黄昏为了任务组建家庭，却娶到一位杀手、收养了一个会读心的女儿。",
            listOf("第1话 组成家庭", "第2话 入学考试")
        ),
        item(
            "bocchi", "孤独摇滚！", "滨路晶",
            "社恐少女后藤一里被拉进乐队，努力克服舞台恐惧。",
            listOf("第1话 吉他手与乐队", "第2话 首次 Live")
        )
    )

    private fun item(
        key: String,
        title: String,
        author: String,
        desc: String,
        chapterTitles: List<String>
    ): Item {
        val chapters = chapterTitles.mapIndexed { index, t ->
            ComicChapter("$key-ch${index + 1}", t, index)
        }
        val detail = ComicDetail(
            id = key,
            title = title,
            author = author,
            description = desc,
            coverUrl = null,
            status = "连载中",
            tags = listOf("演示", "离线")
        )
        return Item(detail, chapters)
    }

    override suspend fun search(query: String, page: Int): List<ComicSummary> {
        delay(120)
        val q = query.trim()
        return library
            .map { it.detail }
            .filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) || it.author.contains(q, ignoreCase = true) }
            .map { ComicSummary(it.id, it.title, it.author, it.coverUrl) }
    }

    override suspend fun detail(comicId: String): ComicDetail =
        library.firstOrNull { it.detail.id == comicId }?.detail
            ?: throw IllegalArgumentException("没有找到作品：" + comicId)

    override suspend fun chapters(comicId: String): List<ComicChapter> =
        library.firstOrNull { it.detail.id == comicId }?.chapters ?: emptyList()

    override suspend fun pageUrls(comicId: String, chapterId: String): List<String> {
        val seed = chapterId.hashCode().let { if (it == Int.MIN_VALUE) 0 else if (it < 0) -it else it }
        val total = 6 + seed % 4
        return (1..total).map { "demo://page/$it/$total" }
    }

    companion object {
        const val ID = "demo"
    }
}
