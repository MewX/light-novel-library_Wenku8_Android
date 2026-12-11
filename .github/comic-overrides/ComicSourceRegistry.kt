package org.mewx.wenku8.comic

object ComicSourceRegistry {
    private val sources = mutableListOf<ComicSource>()

    fun init() {
        if (sources.isNotEmpty()) return
        register(ComicDemoSource())
        register(ComicCopymangaSource())
    }

    fun register(source: ComicSource) {
        sources.removeAll { it.id == source.id }
        sources.add(source)
    }

    val all: List<ComicSource> get() = sources.toList()

    fun byId(id: String): ComicSource? = sources.firstOrNull { it.id == id }

    /**
     * 当前数据源：
     *  - 用户在设置里显式选过的优先；
     *  - 否则如果构建期注入了拷贝漫画 token，就用拷贝漫画；
     *  - 再否则用离线演示源。
     */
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
