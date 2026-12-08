package org.mewx.wenku8.tts

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.dao.OrderedChapterWithVolume
import org.mewx.wenku8.data.local.db.entity.ChapterContentEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.api.isEffectivelyBlankWenkuText
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.reader.engine.WenkuChapterParser
import org.mewx.wenku8.ui.reader.extractSpeakableUtterances
import org.mewx.wenku8.util.DigestUtils

/**
 * Outcome of loading the previous or next speakable chapter purely in the background without
 * touching Compose UI or pagination layout measurements (`#265`, `#267`).
 */
sealed interface TtsAdjacentChapterResult {
    data class Loaded(
        val chapterMeta: OrderedChapterWithVolume,
        val ast: ChapterAst,
        val skippedIllustrationChapters: Int = 0,
    ) : TtsAdjacentChapterResult

    data class ReachedBookBoundary(
        val isEndOfBook: Boolean,
    ) : TtsAdjacentChapterResult

    data class LoadFailed(
        val message: String,
    ) : TtsAdjacentChapterResult
}

/** Injectable background chapter & progress loader for [TtsPlaybackCoordinator]. */
interface TtsBackgroundChapterLoader {
    suspend fun peekAdjacentChapterMeta(
        aid: Int,
        currentCid: Int,
        direction: Int,
    ): OrderedChapterWithVolume? = null

    suspend fun loadAdjacentSpeakableChapter(
        aid: Int,
        currentCid: Int,
        direction: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): TtsAdjacentChapterResult

    suspend fun persistTtsProgress(
        aid: Int,
        novelTitle: String,
        vid: Int,
        volumeTitle: String,
        cid: Int,
        chapterTitle: String,
        blockIndex: Int,
        totalBlocks: Int,
        appLanguage: Wenku8API.AppLanguage,
    )
}

/**
 * Room + [WenkuCatalogGateway] backed chapter loader for screen-off / background TTS playback.
 *
 * - Reads locally cached chapters via `CursorWindow`-safe `SUBSTR` slicing first; falls back to
 *   [WenkuCatalogGateway.fetchChapterContent] and caches successful fetches into `chapter_contents`.
 * - Automatically skips pure-illustration and blank chapters so continuous listening never stalls
 *   when transitioning past an illustration section.
 * - Persists spoken paragraph progress directly into `reading_progress` even while the Activity
 *   is in `ON_STOP` and Compose recomposition is paused.
 */
class RoomTtsChapterRepository(
    private val database: Wenku8Database,
    private val catalogGateway: WenkuCatalogGateway,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val wallClockMs: () -> Long = System::currentTimeMillis,
) : TtsBackgroundChapterLoader {

    override suspend fun peekAdjacentChapterMeta(
        aid: Int,
        currentCid: Int,
        direction: Int,
    ): OrderedChapterWithVolume? = withContext(ioDispatcher) {
        val orderedToc = database.tocDao().getOrderedChaptersWithVolume(aid)
        val curIdx = orderedToc.indexOfFirst { it.cid == currentCid }
        if (curIdx < 0) return@withContext null
        val step = if (direction >= 0) 1 else -1
        var idx = curIdx + step
        while (idx in orderedToc.indices) {
            val candidate = orderedToc[idx]
            if (!candidate.isIllustrationChapter) return@withContext candidate
            idx += step
        }
        null
    }

    override suspend fun loadAdjacentSpeakableChapter(
        aid: Int,
        currentCid: Int,
        direction: Int,
        appLanguage: Wenku8API.AppLanguage,
    ): TtsAdjacentChapterResult {
        val orderedToc = withContext(ioDispatcher) {
            database.tocDao().getOrderedChaptersWithVolume(aid)
        }
        val curIdx = orderedToc.indexOfFirst { it.cid == currentCid }
        val isForward = direction >= 0
        if (curIdx < 0) {
            return TtsAdjacentChapterResult.ReachedBookBoundary(isEndOfBook = isForward)
        }

        val step = if (isForward) 1 else -1
        var idx = curIdx + step
        var skipped = 0
        var scannedCount = 0

        while (idx in orderedToc.indices && scannedCount < MAX_CONSECUTIVE_CHAPTERS_TO_SCAN) {
            scannedCount++
            val meta = orderedToc[idx]

            val cachedText = withContext(ioDispatcher) {
                runCatching { database.chapterContentDao().loadChapterTextSafely(meta.cid) }.getOrNull()
            }

            // Avoid wasting network round-trips downloading uncached illustration-only chapters.
            if (meta.isIllustrationChapter && cachedText.isEffectivelyBlankWenkuText()) {
                skipped++
                idx += step
                continue
            }

            val rawText = if (!cachedText.isEffectivelyBlankWenkuText()) {
                cachedText!!
            } else {
                when (val fetched = fetchAndCacheChapterText(aid, meta, appLanguage)) {
                    is FetchOutcome.Text -> fetched.rawText
                    FetchOutcome.Empty -> {
                        skipped++
                        idx += step
                        continue
                    }
                    is FetchOutcome.Failed -> return TtsAdjacentChapterResult.LoadFailed(fetched.message)
                }
            }

            val parsedAst = withContext(computeDispatcher) {
                WenkuChapterParser.parse(
                    rawChapterText = rawText,
                    aid = aid,
                    vid = meta.vid,
                    cid = meta.cid,
                    volumeTitle = meta.volumeTitle,
                    chapterTitle = meta.chapterTitle,
                )
            }

            if (parsedAst.isPureIllustrationContent || extractSpeakableUtterances(parsedAst).isEmpty()) {
                skipped++
                idx += step
                continue
            }

            return TtsAdjacentChapterResult.Loaded(
                chapterMeta = meta,
                ast = parsedAst,
                skippedIllustrationChapters = skipped,
            )
        }

        return TtsAdjacentChapterResult.ReachedBookBoundary(isEndOfBook = isForward)
    }

    override suspend fun persistTtsProgress(
        aid: Int,
        novelTitle: String,
        vid: Int,
        volumeTitle: String,
        cid: Int,
        chapterTitle: String,
        blockIndex: Int,
        totalBlocks: Int,
        appLanguage: Wenku8API.AppLanguage,
    ) {
        if (aid <= 0 || cid <= 0) return
        withContext(ioDispatcher) {
            runCatching {
                val safeBlock = blockIndex.coerceAtLeast(0)
                val permille = if (totalBlocks > 1) {
                    ((safeBlock.coerceAtMost(totalBlocks - 1) * 1000) / (totalBlocks - 1)).coerceIn(0, 1000)
                } else {
                    0
                }
                val existingNovel = database.novelDao().getSyncHeader(aid)
                if (existingNovel == null) {
                    database.novelDao().upsertNovel(
                        NovelEntity(
                            aid = aid,
                            contentLang = appLanguage.name,
                            title = novelTitle.ifBlank { "AID #$aid" },
                            metaSyncedAtMs = wallClockMs(),
                        ),
                    )
                }
                database.readingProgressDao().upsertProgress(
                    ReadingProgressEntity(
                        aid = aid,
                        vid = vid,
                        cid = cid,
                        volumeTitle = volumeTitle,
                        chapterTitle = chapterTitle,
                        paragraphIndex = safeBlock,
                        charOffset = 0,
                        legacyScrollPx = 0,
                        progressPermille = permille,
                        updatedAtMs = wallClockMs(),
                    ),
                )
            }
        }
    }

    private sealed interface FetchOutcome {
        data class Text(val rawText: String) : FetchOutcome
        data object Empty : FetchOutcome
        data class Failed(val message: String) : FetchOutcome
    }

    private suspend fun fetchAndCacheChapterText(
        aid: Int,
        meta: OrderedChapterWithVolume,
        appLanguage: Wenku8API.AppLanguage,
    ): FetchOutcome = withContext(ioDispatcher) {
        try {
            when (val remote = catalogGateway.fetchChapterContent(aid, meta.cid, appLanguage)) {
                is WenkuApiResult.Success -> {
                    val raw = remote.data
                    if (raw.isEffectivelyBlankWenkuText()) {
                        FetchOutcome.Empty
                    } else {
                        runCatching {
                            val imageUrls = WenkuXmlParsers.extractChapterImageUrls(raw)
                            database.chapterContentDao().upsertChapterContent(
                                ChapterContentEntity(
                                    cid = meta.cid,
                                    aid = aid,
                                    contentLang = appLanguage.name,
                                    contentText = raw,
                                    byteLength = raw.toByteArray(Charsets.UTF_8).size,
                                    imageUrlsJson = Json.encodeToString(imageUrls),
                                    imageCount = imageUrls.size,
                                    sha256Checksum = DigestUtils.sha256Hex(raw),
                                    downloadedAtMs = wallClockMs(),
                                ),
                            )
                        }
                        FetchOutcome.Text(raw)
                    }
                }
                WenkuApiResult.EmptyResponse -> FetchOutcome.Empty
                WenkuApiResult.ApiNotConfigured ->
                    FetchOutcome.Failed("离线构建未缓存下一章「${meta.chapterTitle}」")
                is WenkuApiResult.UpgradeRequired ->
                    FetchOutcome.Failed("当前应用版本过旧，无法在线加载下一章")
                WenkuApiResult.AuthRejected ->
                    FetchOutcome.Failed("服务器校验失败，无法加载下一章")
                is WenkuApiResult.NetworkError ->
                    FetchOutcome.Failed("网络不可用，无法加载下一章「${meta.chapterTitle}」")
                is WenkuApiResult.ServerErrorCode ->
                    FetchOutcome.Failed("服务器异常，无法加载下一章「${meta.chapterTitle}」")
                is WenkuApiResult.ParseError ->
                    FetchOutcome.Failed("章节内容解析失败，无法继续朗读")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            FetchOutcome.Failed("加载下一章失败，请检查网络或重试")
        }
    }

    companion object {
        private const val MAX_CONSECUTIVE_CHAPTERS_TO_SCAN = 24
    }
}
