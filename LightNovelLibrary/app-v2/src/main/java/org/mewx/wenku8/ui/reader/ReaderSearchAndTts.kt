package org.mewx.wenku8.ui.reader

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.tts.KnownTtsEngineCatalog
import org.mewx.wenku8.tts.LightNovelUtteranceSegmenter
import org.mewx.wenku8.tts.NoOpTtsAudioFocusController
import org.mewx.wenku8.tts.TtsAudioFocusController
import org.mewx.wenku8.tts.TtsAudioFocusEvent
import org.mewx.wenku8.tts.TtsDiagnosticReason
import org.mewx.wenku8.tts.TtsEngineDescriptor
import org.mewx.wenku8.tts.TtsEngineDiscovery
import org.mewx.wenku8.tts.TtsInitResult
import org.mewx.wenku8.tts.TtsMediaSkipAction
import org.mewx.wenku8.tts.TtsPlaybackConfig
import org.mewx.wenku8.tts.TtsSpeechRole
import org.mewx.wenku8.tts.TtsVoiceDescriptor
import org.mewx.wenku8.tts.TtsVoiceFormatter
import org.mewx.wenku8.tts.TtsVoiceGenderClassifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.BuildConfig
import org.mewx.wenku8.R
import org.mewx.wenku8.data.local.db.dao.ChapterContentDao
import org.mewx.wenku8.data.local.db.dao.OrderedChapterWithVolume
import org.mewx.wenku8.reader.engine.ChapterAst
import org.mewx.wenku8.reader.engine.ChapterBlock
import org.mewx.wenku8.reader.engine.ChapterTextMatch
import org.mewx.wenku8.reader.engine.WenkuChapterParser
import org.mewx.wenku8.ui.components.TooltipIconButton
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.components.horizontalScrollFadeEdge
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import java.util.Locale
import kotlin.coroutines.coroutineContext

// ================================================================================================
// Part 1: In-Book Search (`当前章节` & `已缓存全书`, CursorWindow-safe)
// ================================================================================================

enum class ReaderSearchScope {
    CURRENT_CHAPTER,
    ALL_CACHED_CHAPTERS,
}

data class ReaderInBookSearchResultItem(
    val cid: Int,
    val vid: Int,
    val volumeTitle: String,
    val chapterTitle: String,
    val match: ChapterTextMatch,
)

data class ReaderInBookSearchOutcome(
    val results: List<ReaderInBookSearchResultItem>,
    val scannedChapterCount: Int,
    val isTruncatedAtCap: Boolean,
)

private const val MAX_IN_BOOK_SEARCH_RESULTS = 500

/**
 * Executes an instant in-memory search on [activeChapterAst] (`CURRENT_CHAPTER`) or a cancellable,
 * `2 MB CursorWindow`-safe multi-chapter search across all offline-cached chapters in [orderedToc]
 * (`ALL_CACHED_CHAPTERS`).
 */
suspend fun executeInBookSearch(
    query: String,
    scope: ReaderSearchScope,
    activeChapterAst: ChapterAst?,
    orderedToc: List<OrderedChapterWithVolume>,
    cachedChapterIds: Set<Int>,
    chapterContentDao: ChapterContentDao,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
): ReaderInBookSearchOutcome {
    val trimmedQuery = query.trim()
    if (trimmedQuery.isEmpty()) {
        return ReaderInBookSearchOutcome(
            results = emptyList(),
            scannedChapterCount = 0,
            isTruncatedAtCap = false,
        )
    }

    if (scope == ReaderSearchScope.CURRENT_CHAPTER || orderedToc.isEmpty()) {
        val hits = activeChapterAst?.findOccurrences(trimmedQuery).orEmpty()
        val capped = hits.take(MAX_IN_BOOK_SEARCH_RESULTS).map { match ->
            ReaderInBookSearchResultItem(
                cid = activeChapterAst?.cid ?: match.cid,
                vid = activeChapterAst?.vid ?: 0,
                volumeTitle = activeChapterAst?.volumeTitle.orEmpty(),
                chapterTitle = activeChapterAst?.chapterTitle.orEmpty(),
                match = match,
            )
        }
        return ReaderInBookSearchOutcome(
            results = capped,
            scannedChapterCount = if (activeChapterAst != null) 1 else 0,
            isTruncatedAtCap = hits.size > MAX_IN_BOOK_SEARCH_RESULTS,
        )
    }

    return withContext(ioDispatcher) {
        val collected = ArrayList<ReaderInBookSearchResultItem>()
        var scannedChapters = 0
        var truncated = false
        val activeCid = activeChapterAst?.cid ?: -1

        // Search in canonical volume/chapter reading order; include the currently open chapter even
        // if it was streamed online and not yet permanently downloaded to `chapter_contents`.
        val candidateToc = orderedToc.filter { it.cid == activeCid || it.cid in cachedChapterIds }
        val chaptersToScan = if (candidateToc.isNotEmpty()) {
            candidateToc
        } else if (activeChapterAst != null) {
            listOf(
                OrderedChapterWithVolume(
                    cid = activeChapterAst.cid,
                    aid = activeChapterAst.aid,
                    vid = activeChapterAst.vid,
                    chapterTitle = activeChapterAst.chapterTitle,
                    chapterOrder = 0,
                    isIllustrationChapter = activeChapterAst.isDedicatedIllustrationChapter,
                    volumeTitle = activeChapterAst.volumeTitle,
                    volumeOrder = 0,
                ),
            )
        } else {
            emptyList()
        }

        for (entry in chaptersToScan) {
            coroutineContext.ensureActive()
            val ast = if (activeChapterAst != null && entry.cid == activeChapterAst.cid) {
                activeChapterAst
            } else {
                val rawText = chapterContentDao.loadChapterTextSafely(entry.cid) ?: continue
                WenkuChapterParser.parse(
                    rawChapterText = rawText,
                    aid = entry.aid,
                    vid = entry.vid,
                    cid = entry.cid,
                    volumeTitle = entry.volumeTitle,
                    chapterTitle = entry.chapterTitle,
                )
            }
            scannedChapters++
            val matches = ast.findOccurrences(trimmedQuery)
            for (match in matches) {
                if (collected.size >= MAX_IN_BOOK_SEARCH_RESULTS) {
                    truncated = true
                    break
                }
                collected.add(
                    ReaderInBookSearchResultItem(
                        cid = entry.cid,
                        vid = entry.vid,
                        volumeTitle = entry.volumeTitle,
                        chapterTitle = entry.chapterTitle,
                        match = match,
                    ),
                )
            }
            if (truncated) break
        }

        ReaderInBookSearchOutcome(
            results = collected,
            scannedChapterCount = scannedChapters,
            isTruncatedAtCap = truncated,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderInBookSearchSheet(
    activeChapterAst: ChapterAst?,
    orderedToc: List<OrderedChapterWithVolume>,
    cachedChapterIds: Set<Int>,
    chapterContentDao: ChapterContentDao,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    onJumpToResult: (ReaderInBookSearchResultItem) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchScope by rememberSaveable { mutableStateOf(ReaderSearchScope.CURRENT_CHAPTER) }
    var isSearching by remember { mutableStateOf(false) }
    var outcome by remember {
        mutableStateOf(
            ReaderInBookSearchOutcome(
                results = emptyList(),
                scannedChapterCount = 0,
                isTruncatedAtCap = false,
            ),
        )
    }

    LaunchedEffect(query, searchScope, activeChapterAst, orderedToc, cachedChapterIds) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            isSearching = false
            outcome = ReaderInBookSearchOutcome(emptyList(), 0, false)
            return@LaunchedEffect
        }
        // Small debounce only for multi-chapter disk scan; single-chapter AST scan is < 1ms.
        if (searchScope == ReaderSearchScope.ALL_CACHED_CHAPTERS) {
            isSearching = true
            delay(120L)
        }
        val computed = executeInBookSearch(
            query = clean,
            scope = searchScope,
            activeChapterAst = activeChapterAst,
            orderedToc = orderedToc,
            cachedChapterIds = cachedChapterIds,
            chapterContentDao = chapterContentDao,
            ioDispatcher = ioDispatcher,
        )
        outcome = computed
        isSearching = false
    }

    val cachedTotalForDisplay = remember(orderedToc, cachedChapterIds, activeChapterAst) {
        val activeCid = activeChapterAst?.cid ?: -1
        orderedToc.count { it.cid == activeCid || it.cid in cachedChapterIds }
            .coerceAtLeast(if (activeChapterAst != null) 1 else 0)
    }

    // Like every reader sheet, always fully expanded so the scope chips stay reachable in a
    // short split-screen pane (#37).
    Wenku8ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(ReaderTestTags.SEARCH_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // No `min` height (#37): a fabricated minimum taller than a short split-screen
                // pane pushes the scope chips out of the visible sheet area. The sheet container
                // already caps the content at the pane height.
                .heightIn(max = 560.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(
                text = "书内搜索",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = {
                    Text(
                        text = "输入台词、人名或关键词…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                    )
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        val clearLabel = stringResource(R.string.action_clear)
                        TooltipIconButton(
                            tooltipText = clearLabel,
                            onClick = { query = "" },
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Clear,
                                contentDescription = clearLabel,
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(ReaderTestTags.SEARCH_INPUT),
            )

            Spacer(modifier = Modifier.height(8.dp))

            val scopeScrollState = rememberScrollState()
            val isEinkMode = LocalEinkMode.current
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScrollFadeEdge(
                        scrollState = scopeScrollState,
                        fadeColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        isEink = isEinkMode,
                    )
                    .horizontalScroll(scopeScrollState),
            ) {
                FilterChip(
                    selected = searchScope == ReaderSearchScope.CURRENT_CHAPTER,
                    onClick = { searchScope = ReaderSearchScope.CURRENT_CHAPTER },
                    label = {
                        Text(
                            text = "当前章节",
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    modifier = Modifier.testTag(ReaderTestTags.SEARCH_SCOPE_CURRENT_CHIP),
                )
                FilterChip(
                    selected = searchScope == ReaderSearchScope.ALL_CACHED_CHAPTERS,
                    onClick = { searchScope = ReaderSearchScope.ALL_CACHED_CHAPTERS },
                    label = {
                        Text(
                            text = "已缓存全书 ($cachedTotalForDisplay 章)",
                            maxLines = 1,
                            softWrap = false,
                        )
                    },
                    modifier = Modifier.testTag(ReaderTestTags.SEARCH_SCOPE_CACHED_CHIP),
                )
            }

            if (isSearching) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                )
            } else if (query.trim().isNotEmpty()) {
                val summary = buildString {
                    append("共找到 ${outcome.results.size}")
                    if (outcome.isTruncatedAtCap) append("+")
                    append(" 处匹配（已检索 ${outcome.scannedChapterCount} 章）")
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            if (query.trim().isEmpty()) {
                Text(
                    text = "支持在当前章节即时检索，或跨全书所有已离线缓存章节秒级定位原句。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else if (!isSearching && outcome.results.isEmpty()) {
                Text(
                    text = "未找到包含「${query.trim()}」的段落",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                val highlightColor = MaterialTheme.colorScheme.primary
                val highlightBg = MaterialTheme.colorScheme.primaryContainer
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    itemsIndexed(
                        items = outcome.results,
                        key = { idx, item ->
                            "${item.cid}_${item.match.blockIndex}_${item.match.startCharOffset}_$idx"
                        },
                    ) { idx, item ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToResult(item) }
                                .testTag("${ReaderTestTags.SEARCH_RESULT_PREFIX}$idx"),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = "${item.volumeTitle} · ${item.chapterTitle}".trim(' ', '·'),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = highlightMatchInSnippet(
                                        snippet = item.match.contextSnippet,
                                        query = query.trim(),
                                        highlightColor = highlightColor,
                                        highlightBackground = highlightBg,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightMatchInSnippet(
    snippet: String,
    query: String,
    highlightColor: androidx.compose.ui.graphics.Color,
    highlightBackground: androidx.compose.ui.graphics.Color,
): AnnotatedString {
    if (query.isEmpty()) return AnnotatedString(snippet)
    return buildAnnotatedString {
        var cursor = 0
        while (cursor < snippet.length) {
            val idx = snippet.indexOf(query, startIndex = cursor, ignoreCase = true)
            if (idx < 0) {
                append(snippet.substring(cursor))
                break
            }
            if (idx > cursor) {
                append(snippet.substring(cursor, idx))
            }
            val end = idx + query.length
            withStyle(
                SpanStyle(
                    color = highlightColor,
                    background = highlightBackground,
                    fontWeight = FontWeight.Bold,
                ),
            ) {
                append(snippet.substring(idx, end))
            }
            cursor = end
        }
    }
}

// ================================================================================================
// Part 2: System TextToSpeech (`ReaderTtsController` + `SpeechEngineAdapter`)
// ================================================================================================

/**
 * Single speakable utterance mapped back to a [ChapterBlock.blockIndex] so the reader viewport
 * stays synchronized with the spoken paragraph.
 */
data class TtsUtteranceItem(
    val utteranceIndex: Int,
    val blockIndex: Int,
    val text: String,
    val spokenText: String = text,
    val startChar: Int = 0,
    val endChar: Int = text.length,
    val speechRole: TtsSpeechRole = TtsSpeechRole.NARRATION,
)

/**
 * Extracts sentence-level speakable utterances from [ChapterAst], applying light-novel text
 * cleaning, pronunciation replacement rules, and optional narration/dialogue/gender segmentation
 * while preserving exact `[startChar, endChar)` highlight spans in the original block text (`#201`).
 */
fun extractSpeakableUtterances(
    ast: ChapterAst,
    maxChunkLength: Int = 1200,
    config: TtsPlaybackConfig = TtsPlaybackConfig(),
): List<TtsUtteranceItem> {
    val segments = LightNovelUtteranceSegmenter.segmentChapter(ast = ast, config = config)
    val items = ArrayList<TtsUtteranceItem>(segments.size)
    for (seg in segments) {
        if (seg.spokenText.length <= maxChunkLength) {
            items.add(
                TtsUtteranceItem(
                    utteranceIndex = items.size,
                    blockIndex = seg.blockIndex,
                    text = seg.displayText,
                    spokenText = seg.spokenText,
                    startChar = seg.startChar,
                    endChar = seg.endChar,
                    speechRole = seg.speechRole,
                ),
            )
        } else {
            var start = 0
            while (start < seg.spokenText.length) {
                val tentativeEnd = (start + maxChunkLength).coerceAtMost(seg.spokenText.length)
                val splitAt = if (tentativeEnd == seg.spokenText.length) {
                    tentativeEnd
                } else {
                    val boundary = seg.spokenText.substring(start, tentativeEnd).indexOfLast { ch ->
                        ch == '。' || ch == '！' || ch == '？' || ch == '!' || ch == '?' || ch == '；'
                    }
                    if (boundary >= maxChunkLength / 3) start + boundary + 1 else tentativeEnd
                }
                val slice = seg.spokenText.substring(start, splitAt).trim()
                if (slice.isNotEmpty()) {
                    items.add(
                        TtsUtteranceItem(
                            utteranceIndex = items.size,
                            blockIndex = seg.blockIndex,
                            text = slice,
                            spokenText = slice,
                            startChar = seg.startChar,
                            endChar = seg.endChar,
                            speechRole = seg.speechRole,
                        ),
                    )
                }
                start = splitAt
            }
        }
    }
    return items
}

/**
 * Thin adapter over Android's [TextToSpeech] so both real hardware synthesis and deterministic
 * Robolectric unit tests run through the exact same [ReaderTtsController] state machine.
 */
interface SpeechEngineAdapter {
    fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    )

    /**
     * Enhanced configuration-aware initialization with engine enumeration, strict Chinese language
     * verification, offline voice fallback, and multi-engine probe fallback (`docs/designs/v2/tts`).
     */
    fun initializeConfigured(
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
        excludedEnginePackages: Set<String> = emptySet(),
        onInitialized: (TtsInitResult) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        initialize(
            appLanguage = appLanguage,
            onInitialized = { ok ->
                onInitialized(
                    TtsInitResult(
                        success = ok,
                        activeEnginePackage = activeEnginePackage(),
                        activeEngineLabel = activeEnginePackage().ifBlank { "系统语音引擎" },
                        diagnosticReason = if (ok) TtsDiagnosticReason.NONE else TtsDiagnosticReason.ENGINE_BIND_FAILED,
                        diagnosticMessage = if (ok) null else "系统语音朗读引擎不可用，请检查系统 TTS 设置",
                    ),
                )
            },
            onUtteranceStarted = onUtteranceStarted,
            onUtteranceDone = onUtteranceDone,
            onUtteranceError = onUtteranceError,
        )
    }

    fun setSpeechRate(rate: Float)

    fun setPitch(pitch: Float) {}

    fun speakFlush(text: String, utteranceId: String): Boolean

    fun speakWithVoiceOverride(
        text: String,
        utteranceId: String,
        voiceNameOverride: String?,
    ): Boolean = speakFlush(text, utteranceId)

    fun speakUtterance(
        item: TtsUtteranceItem,
        utteranceId: String,
        voiceNameOverride: String?,
        pitchOverride: Float,
        speechRate: Float,
    ): Boolean {
        setSpeechRate(speechRate)
        setPitch(pitchOverride)
        return if (!voiceNameOverride.isNullOrBlank()) {
            speakWithVoiceOverride(item.spokenText, utteranceId, voiceNameOverride)
        } else {
            speakFlush(item.spokenText, utteranceId)
        }
    }

    fun prefetchUpcomingUtterances(
        upcoming: List<TtsUtteranceItem>,
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
    ) = Unit

    fun listInstalledEngines(): List<TtsEngineDescriptor> = emptyList()

    fun listVoicesForActiveEngine(appLanguage: Wenku8API.AppLanguage): List<TtsVoiceDescriptor> = emptyList()

    fun activeEnginePackage(): String = ""

    /**
     * Returns `true` when the latest utterance error is non-retryable (e.g. HTTP 401/403/429,
     * local monthly quota soft limit reached, or Wi-Fi-only restriction) so `ReaderTtsController`
     * circuit-breaks immediately without burning an extra retry request.
     */
    fun isLastErrorFastCircuitBreak(): Boolean = false

    fun lastErrorMessage(): String? = null

    fun stop()

    fun shutdown()
}

class AndroidTextToSpeechEngineAdapter(
    private val appContext: Context,
    private val initTimeoutMs: Long = DEFAULT_INIT_TIMEOUT_MS,
    private val commandExecutor: Executor = defaultSerialCommandExecutor(),
    private val teardownExecutor: Executor = defaultTeardownExecutor(),
    private val textToSpeechFactory: ((Context, TextToSpeech.OnInitListener, String?) -> TextToSpeech)? = null,
) : SpeechEngineAdapter {

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var activePkg: String = ""

    @Volatile
    private var activeVoiceName: String = ""

    @Volatile
    private var cachedRawVoices: List<Voice> = emptyList()

    @Volatile
    private var activeOnUtteranceError: ((String) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val probeGeneration = AtomicLong(0L)
    private val activeSpeakToken = AtomicLong(0L)
    private val pendingProbeRef = AtomicReference<TextToSpeech?>(null)

    override fun listInstalledEngines(): List<TtsEngineDescriptor> =
        TtsEngineDiscovery.discoverInstalledEngines(appContext)

    override fun listVoicesForActiveEngine(appLanguage: Wenku8API.AppLanguage): List<TtsVoiceDescriptor> {
        // Read only the cached snapshot captured during off-main initialization to avoid
        // synchronous `TextToSpeech.getVoices()` Binder IPC on the main thread.
        val raw = cachedRawVoices
        return raw.mapNotNull { voice ->
            runCatching { TtsVoiceFormatter.describeVoice(voice) }.getOrNull()
        }.sortedWith(
            compareBy<TtsVoiceDescriptor>(
                { if (it.isChinese) 0 else 1 },
                { if (it.isNetworkRequired) 1 else 0 },
                { -it.qualityScore },
                { it.displayLabel },
            ),
        )
    }

    override fun activeEnginePackage(): String = activePkg

    override fun initialize(
        appLanguage: Wenku8API.AppLanguage,
        onInitialized: (Boolean) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        initializeConfigured(
            appLanguage = appLanguage,
            config = TtsPlaybackConfig(),
            excludedEnginePackages = emptySet(),
            onInitialized = { result -> onInitialized(result.success) },
            onUtteranceStarted = onUtteranceStarted,
            onUtteranceDone = onUtteranceDone,
            onUtteranceError = onUtteranceError,
        )
    }

    override fun initializeConfigured(
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
        excludedEnginePackages: Set<String>,
        onInitialized: (TtsInitResult) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        shutdown()
        val myGen = probeGeneration.incrementAndGet()
        val installed = TtsEngineDiscovery.discoverInstalledEngines(appContext)
        val candidates = TtsEngineDiscovery.buildFallbackOrder(
            installedEngines = installed,
            preferredEnginePackage = config.preferredEnginePackage,
            fallbackEnginePackage = config.fallbackEnginePackage,
            autoFallbackEnabled = config.autoFallbackEnabled,
            excludedPackages = excludedEnginePackages,
        )

        val preferredPkg = config.preferredEnginePackage.trim()
        val hasOnlyUnsupported = installed.isNotEmpty() && installed.all { it.isKnownUnsupportedChinese }

        if (candidates.isEmpty()) {
            // If PackageManager returned nothing (rare OEM/test quirk) and user hasn't excluded everything,
            // attempt one direct 2-arg system default bind before declaring NO_ENGINE_INSTALLED.
            if (installed.isEmpty() && excludedEnginePackages.isEmpty()) {
                probeSingleCandidate(
                    generation = myGen,
                    candidate = null,
                    remaining = emptyList(),
                    appLanguage = appLanguage,
                    config = config,
                    sawMissingChineseData = false,
                    sawBindFailure = false,
                    preferredWasAttemptedOrMissing = preferredPkg.isNotEmpty(),
                    hasOnlyUnsupported = false,
                    onInitialized = onInitialized,
                    onUtteranceStarted = onUtteranceStarted,
                    onUtteranceDone = onUtteranceDone,
                    onUtteranceError = onUtteranceError,
                )
            } else {
                val reason = if (installed.isEmpty() || hasOnlyUnsupported) {
                    TtsDiagnosticReason.NO_ENGINE_INSTALLED
                } else {
                    TtsDiagnosticReason.ENGINE_BIND_FAILED
                }
                onInitialized(
                    TtsInitResult(
                        success = false,
                        diagnosticReason = reason,
                        diagnosticMessage = diagnosticMessageFor(reason),
                    ),
                )
            }
            return
        }

        val preferredMissingFromDevice =
            preferredPkg.isNotEmpty() && installed.none { it.packageName == preferredPkg }

        probeSingleCandidate(
            generation = myGen,
            candidate = candidates.first(),
            remaining = candidates.drop(1),
            appLanguage = appLanguage,
            config = config,
            sawMissingChineseData = false,
            sawBindFailure = false,
            preferredWasAttemptedOrMissing = preferredMissingFromDevice,
            hasOnlyUnsupported = hasOnlyUnsupported,
            onInitialized = onInitialized,
            onUtteranceStarted = onUtteranceStarted,
            onUtteranceDone = onUtteranceDone,
            onUtteranceError = onUtteranceError,
        )
    }

    private fun probeSingleCandidate(
        generation: Long,
        candidate: TtsEngineDescriptor?,
        remaining: List<TtsEngineDescriptor>,
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
        sawMissingChineseData: Boolean,
        sawBindFailure: Boolean,
        preferredWasAttemptedOrMissing: Boolean,
        hasOnlyUnsupported: Boolean,
        onInitialized: (TtsInitResult) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        if (generation != probeGeneration.get()) return

        val ttsRef = AtomicReference<TextToSpeech?>(null)
        val settled = AtomicBoolean(false)
        val timeoutRunnable = Runnable {
            if (!settled.compareAndSet(false, true)) return@Runnable
            val timedOut = ttsRef.getAndSet(null)
            if (timedOut != null && pendingProbeRef.compareAndSet(timedOut, null)) {
                safeShutdownInstanceAsync(timedOut, teardownExecutor)
            }
            if (generation != probeGeneration.get()) return@Runnable
            advanceOrFail(
                generation = generation,
                remaining = remaining,
                appLanguage = appLanguage,
                config = config,
                sawMissingChineseData = sawMissingChineseData,
                sawBindFailure = true,
                preferredWasAttemptedOrMissing = true,
                hasOnlyUnsupported = hasOnlyUnsupported,
                onInitialized = onInitialized,
                onUtteranceStarted = onUtteranceStarted,
                onUtteranceDone = onUtteranceDone,
                onUtteranceError = onUtteranceError,
            )
        }
        mainHandler.postDelayed(timeoutRunnable, initTimeoutMs)

        val listener = TextToSpeech.OnInitListener { status ->
            // Always dispatch onto the main looper after constructor assignment completes to
            // eliminate the synchronous-callback `ttsRef.get() == null` race condition.
            mainHandler.post {
                if (settled.get()) {
                    val stale = ttsRef.getAndSet(null)
                    if (stale != null && pendingProbeRef.compareAndSet(stale, null)) {
                        safeShutdownInstanceAsync(stale, teardownExecutor)
                    }
                    return@post
                }
                val engine = ttsRef.get()
                if (generation != probeGeneration.get()) {
                    if (settled.compareAndSet(false, true)) {
                        mainHandler.removeCallbacks(timeoutRunnable)
                        val stale = ttsRef.getAndSet(null)
                        if (stale != null && pendingProbeRef.compareAndSet(stale, null)) {
                            safeShutdownInstanceAsync(stale, teardownExecutor)
                        }
                    }
                    return@post
                }
                if (status != TextToSpeech.SUCCESS || engine == null) {
                    if (!settled.compareAndSet(false, true)) return@post
                    mainHandler.removeCallbacks(timeoutRunnable)
                    val failed = ttsRef.getAndSet(null)
                    if (failed != null && pendingProbeRef.compareAndSet(failed, null)) {
                        safeShutdownInstanceAsync(failed, teardownExecutor)
                    }
                    advanceOrFail(
                        generation = generation,
                        remaining = remaining,
                        appLanguage = appLanguage,
                        config = config,
                        sawMissingChineseData = sawMissingChineseData,
                        sawBindFailure = true,
                        preferredWasAttemptedOrMissing = true,
                        hasOnlyUnsupported = hasOnlyUnsupported,
                        onInitialized = onInitialized,
                        onUtteranceStarted = onUtteranceStarted,
                        onUtteranceDone = onUtteranceDone,
                        onUtteranceError = onUtteranceError,
                    )
                    return@post
                }

                // Offload all post-init Binder IPC (language validation, voice listing, voice/rate/pitch
                // configuration) onto `commandExecutor` so a slow OEM TTS service never blocks Main.
                commandExecutor.execute {
                    if (settled.get() || generation != probeGeneration.get()) {
                        return@execute
                    }

                    // Strictly verify Chinese language & data availability across the SC/TC fallback chain.
                    val langCheck = applyChineseLanguageChain(engine, appLanguage)
                    if (settled.get() || generation != probeGeneration.get()) {
                        return@execute
                    }
                    if (!langCheck.supported) {
                        mainHandler.post {
                            if (!settled.compareAndSet(false, true)) return@post
                            mainHandler.removeCallbacks(timeoutRunnable)
                            val unsupported = ttsRef.getAndSet(null) ?: engine
                            if (pendingProbeRef.compareAndSet(unsupported, null)) {
                                safeShutdownInstanceAsync(unsupported, teardownExecutor)
                            }
                            if (generation != probeGeneration.get()) return@post
                            advanceOrFail(
                                generation = generation,
                                remaining = remaining,
                                appLanguage = appLanguage,
                                config = config,
                                sawMissingChineseData = sawMissingChineseData || langCheck.missingData,
                                sawBindFailure = sawBindFailure,
                                preferredWasAttemptedOrMissing = true,
                                hasOnlyUnsupported = hasOnlyUnsupported,
                                onInitialized = onInitialized,
                                onUtteranceStarted = onUtteranceStarted,
                                onUtteranceDone = onUtteranceDone,
                                onUtteranceError = onUtteranceError,
                            )
                        }
                        return@execute
                    }

                    // Engine is healthy and speaks Chinese! Configure audio attributes, voice, rate & pitch.
                    val resolvedPkg = candidate?.packageName
                        ?: runCatching { engine.defaultEngine.orEmpty() }.getOrDefault("")
                    val resolvedDesc = candidate ?: KnownTtsEngineCatalog.describe(resolvedPkg)

                    val rawVoices = runCatching { engine.voices?.filterNotNull().orEmpty() }.getOrDefault(emptyList())
                    val descriptors = rawVoices.mapNotNull { voice ->
                        runCatching { TtsVoiceFormatter.describeVoice(voice) }.getOrNull()
                    }
                    val online = TtsEngineDiscovery.isNetworkConnected(appContext)
                    val selectedVoiceDesc = TtsVoiceFormatter.selectBestVoice(
                        voices = descriptors,
                        preferredVoiceName = config.preferredVoiceName,
                        appLanguage = appLanguage,
                        isNetworkAvailable = online,
                    )
                    if (selectedVoiceDesc != null) {
                        rawVoices.firstOrNull { runCatching { it.name }.getOrNull() == selectedVoiceDesc.name }?.let { rawVoice ->
                            runCatching { engine.voice = rawVoice }
                        }
                    }

                    runCatching {
                        engine.setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                                .build(),
                        )
                    }
                    val safeRate = KnownTtsEngineCatalog.clampSpeechRateForEngine(resolvedPkg, config.speechRate)
                    runCatching { engine.setSpeechRate(safeRate) }
                    runCatching {
                        engine.setPitch(
                            config.pitch.coerceIn(
                                org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.MIN_TTS_PITCH,
                                org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.MAX_TTS_PITCH,
                            ),
                        )
                    }

                    engine.setOnUtteranceProgressListener(
                        object : UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) {
                                if (utteranceId != null) onUtteranceStarted(utteranceId)
                            }

                            override fun onDone(utteranceId: String?) {
                                if (utteranceId != null) onUtteranceDone(utteranceId)
                            }

                            @Deprecated("Deprecated in Java")
                            override fun onError(utteranceId: String?) {
                                if (utteranceId != null) onUtteranceError(utteranceId)
                            }

                            override fun onError(utteranceId: String?, errorCode: Int) {
                                if (utteranceId != null) onUtteranceError(utteranceId)
                            }
                        },
                    )

                    mainHandler.post {
                        if (!settled.compareAndSet(false, true)) {
                            val stale = ttsRef.getAndSet(null)
                            if (stale != null && pendingProbeRef.compareAndSet(stale, null)) {
                                safeShutdownInstanceAsync(stale, teardownExecutor)
                            }
                            return@post
                        }
                        mainHandler.removeCallbacks(timeoutRunnable)
                        ttsRef.set(null)
                        val claimedOwnership = pendingProbeRef.compareAndSet(engine, null)
                        if (generation != probeGeneration.get() || !claimedOwnership) {
                            if (claimedOwnership) {
                                safeShutdownInstanceAsync(engine, teardownExecutor)
                            }
                            return@post
                        }

                        tts = engine
                        activePkg = resolvedPkg
                        activeVoiceName = selectedVoiceDesc?.name.orEmpty()
                        cachedRawVoices = rawVoices
                        activeOnUtteranceError = onUtteranceError

                        val preferredPkg = config.preferredEnginePackage.trim()
                        val isFallback = (preferredPkg.isNotEmpty() && resolvedPkg != preferredPkg) ||
                            preferredWasAttemptedOrMissing
                        val notice = if (isFallback) {
                            "首选语音引擎暂不可用，已自动回退至 ${resolvedDesc.displayName}"
                        } else {
                            null
                        }
                        onInitialized(
                            TtsInitResult(
                                success = true,
                                activeEnginePackage = resolvedPkg,
                                activeEngineLabel = resolvedDesc.displayName,
                                activeVoiceName = activeVoiceName,
                                isFallbackActive = isFallback,
                                fallbackNoticeMessage = notice,
                                diagnosticReason = TtsDiagnosticReason.NONE,
                                availableVoices = listVoicesForActiveEngine(appLanguage),
                            ),
                        )
                    }
                }
            }
        }

        val created = runCatching {
            val factory = textToSpeechFactory
            val pkg = candidate?.packageName?.takeIf { it.isNotBlank() }
            if (factory != null) {
                factory(appContext, listener, pkg)
            } else if (pkg != null) {
                TextToSpeech(appContext, listener, pkg)
            } else {
                TextToSpeech(appContext, listener)
            }
        }.getOrNull()

        if (created == null) {
            if (settled.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
                advanceOrFail(
                    generation = generation,
                    remaining = remaining,
                    appLanguage = appLanguage,
                    config = config,
                    sawMissingChineseData = sawMissingChineseData,
                    sawBindFailure = true,
                    preferredWasAttemptedOrMissing = true,
                    hasOnlyUnsupported = hasOnlyUnsupported,
                    onInitialized = onInitialized,
                    onUtteranceStarted = onUtteranceStarted,
                    onUtteranceDone = onUtteranceDone,
                    onUtteranceError = onUtteranceError,
                )
            }
            return
        }
        if (generation != probeGeneration.get()) {
            if (settled.compareAndSet(false, true)) {
                mainHandler.removeCallbacks(timeoutRunnable)
            }
            safeShutdownInstanceAsync(created, teardownExecutor)
            return
        }
        ttsRef.set(created)
        pendingProbeRef.set(created)
    }

    private fun advanceOrFail(
        generation: Long,
        remaining: List<TtsEngineDescriptor>,
        appLanguage: Wenku8API.AppLanguage,
        config: TtsPlaybackConfig,
        sawMissingChineseData: Boolean,
        sawBindFailure: Boolean,
        preferredWasAttemptedOrMissing: Boolean,
        hasOnlyUnsupported: Boolean,
        onInitialized: (TtsInitResult) -> Unit,
        onUtteranceStarted: (String) -> Unit,
        onUtteranceDone: (String) -> Unit,
        onUtteranceError: (String) -> Unit,
    ) {
        if (generation != probeGeneration.get()) return
        if (remaining.isNotEmpty()) {
            probeSingleCandidate(
                generation = generation,
                candidate = remaining.first(),
                remaining = remaining.drop(1),
                appLanguage = appLanguage,
                config = config,
                sawMissingChineseData = sawMissingChineseData,
                sawBindFailure = sawBindFailure,
                preferredWasAttemptedOrMissing = preferredWasAttemptedOrMissing,
                hasOnlyUnsupported = hasOnlyUnsupported,
                onInitialized = onInitialized,
                onUtteranceStarted = onUtteranceStarted,
                onUtteranceDone = onUtteranceDone,
                onUtteranceError = onUtteranceError,
            )
            return
        }

        val reason = when {
            sawMissingChineseData -> TtsDiagnosticReason.MISSING_CHINESE_DATA
            hasOnlyUnsupported -> TtsDiagnosticReason.NO_ENGINE_INSTALLED
            sawBindFailure -> TtsDiagnosticReason.ENGINE_BIND_FAILED
            else -> TtsDiagnosticReason.NO_ENGINE_INSTALLED
        }
        onInitialized(
            TtsInitResult(
                success = false,
                diagnosticReason = reason,
                diagnosticMessage = diagnosticMessageFor(reason),
            ),
        )
    }

    private data class LanguageCheckResult(
        val supported: Boolean,
        val missingData: Boolean,
    )

    private fun applyChineseLanguageChain(
        engine: TextToSpeech,
        appLanguage: Wenku8API.AppLanguage,
    ): LanguageCheckResult {
        var sawMissing = false
        for (locale in TtsVoiceFormatter.preferredLocaleChain(appLanguage)) {
            val res = runCatching { engine.setLanguage(locale) }
                .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (res >= TextToSpeech.LANG_AVAILABLE) {
                return LanguageCheckResult(supported = true, missingData = false)
            }
            if (res == TextToSpeech.LANG_MISSING_DATA) {
                sawMissing = true
            }
        }
        return LanguageCheckResult(supported = false, missingData = sawMissing)
    }

    override fun setSpeechRate(rate: Float) {
        val engine = tts ?: return
        val gen = probeGeneration.get()
        val clamped = KnownTtsEngineCatalog.clampSpeechRateForEngine(activePkg, rate)
        commandExecutor.execute {
            if (probeGeneration.get() != gen || tts !== engine) return@execute
            runCatching { engine.setSpeechRate(clamped) }
        }
    }

    override fun setPitch(pitch: Float) {
        val engine = tts ?: return
        val gen = probeGeneration.get()
        val clamped = pitch.coerceIn(
            org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.MIN_TTS_PITCH,
            org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences.MAX_TTS_PITCH,
        )
        commandExecutor.execute {
            if (probeGeneration.get() != gen || tts !== engine) return@execute
            runCatching { engine.setPitch(clamped) }
        }
    }

    override fun speakFlush(text: String, utteranceId: String): Boolean {
        val engine = tts ?: return false
        val gen = probeGeneration.get()
        val speakToken = activeSpeakToken.incrementAndGet()
        val errorCb = activeOnUtteranceError
        commandExecutor.execute {
            if (probeGeneration.get() != gen ||
                activeSpeakToken.get() != speakToken ||
                tts !== engine
            ) {
                return@execute
            }
            val res = runCatching {
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle.EMPTY, utteranceId)
            }.getOrDefault(TextToSpeech.ERROR)
            if (res != TextToSpeech.SUCCESS &&
                probeGeneration.get() == gen &&
                activeSpeakToken.get() == speakToken
            ) {
                errorCb?.invoke(utteranceId)
            }
        }
        return true
    }

    override fun speakWithVoiceOverride(
        text: String,
        utteranceId: String,
        voiceNameOverride: String?,
    ): Boolean {
        val engine = tts ?: return false
        val gen = probeGeneration.get()
        val speakToken = activeSpeakToken.incrementAndGet()
        val errorCb = activeOnUtteranceError
        val targetVoiceName = voiceNameOverride?.trim().orEmpty()
        val voicesSnapshot = cachedRawVoices
        val fallbackVoiceName = activeVoiceName
        val desiredVoice = when {
            targetVoiceName.isNotEmpty() ->
                voicesSnapshot.firstOrNull { runCatching { it.name }.getOrNull() == targetVoiceName }
            fallbackVoiceName.isNotEmpty() ->
                voicesSnapshot.firstOrNull { runCatching { it.name }.getOrNull() == fallbackVoiceName }
            else -> null
        }
        commandExecutor.execute {
            if (probeGeneration.get() != gen ||
                activeSpeakToken.get() != speakToken ||
                tts !== engine
            ) {
                return@execute
            }
            if (desiredVoice != null) {
                runCatching { engine.voice = desiredVoice }
            }
            val res = runCatching {
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle.EMPTY, utteranceId)
            }.getOrDefault(TextToSpeech.ERROR)
            if (res != TextToSpeech.SUCCESS &&
                probeGeneration.get() == gen &&
                activeSpeakToken.get() == speakToken
            ) {
                errorCb?.invoke(utteranceId)
            }
        }
        return true
    }

    override fun stop() {
        activeSpeakToken.incrementAndGet()
        val engine = tts ?: return
        val gen = probeGeneration.get()
        commandExecutor.execute {
            if (probeGeneration.get() != gen || tts !== engine) return@execute
            runCatching { engine.stop() }
        }
    }

    override fun shutdown() {
        probeGeneration.incrementAndGet()
        activeSpeakToken.incrementAndGet()
        val activeEngine = tts
        tts = null
        activePkg = ""
        activeVoiceName = ""
        cachedRawVoices = emptyList()
        activeOnUtteranceError = null
        if (activeEngine != null) {
            safeShutdownInstanceAsync(activeEngine, commandExecutor)
        }
        val staleProbe = pendingProbeRef.getAndSet(null)
        if (staleProbe != null && staleProbe !== activeEngine) {
            safeShutdownInstanceAsync(staleProbe, teardownExecutor)
        }
    }

    private fun safeShutdownInstanceAsync(instance: TextToSpeech?, executor: Executor) {
        if (instance == null) return
        executor.execute {
            safeShutdownInstance(instance)
        }
    }

    private fun safeShutdownInstance(instance: TextToSpeech?) {
        if (instance == null) return
        runCatching { instance.stop() }
        runCatching { instance.shutdown() }
    }

    companion object {
        const val DEFAULT_INIT_TIMEOUT_MS = 2_500L
        private val workerCounter = AtomicInteger(0)

        private fun daemonThreadFactory(prefix: String): ThreadFactory = ThreadFactory { runnable ->
            Thread(runnable, "$prefix-${workerCounter.incrementAndGet()}").apply {
                isDaemon = true
            }
        }

        private fun defaultSerialCommandExecutor(): Executor = ThreadPoolExecutor(
            /* corePoolSize = */ 1,
            /* maximumPoolSize = */ 1,
            /* keepAliveTime = */ 30L,
            /* unit = */ TimeUnit.SECONDS,
            /* workQueue = */ LinkedBlockingQueue(),
            /* threadFactory = */ daemonThreadFactory("wenku8-tts-ipc"),
        ).apply {
            allowCoreThreadTimeOut(true)
        }

        private fun defaultTeardownExecutor(): Executor = ThreadPoolExecutor(
            /* corePoolSize = */ 1,
            /* maximumPoolSize = */ 2,
            /* keepAliveTime = */ 30L,
            /* unit = */ TimeUnit.SECONDS,
            /* workQueue = */ LinkedBlockingQueue(),
            /* threadFactory = */ daemonThreadFactory("wenku8-tts-teardown"),
        ).apply {
            allowCoreThreadTimeOut(true)
        }

        fun diagnosticMessageFor(reason: TtsDiagnosticReason): String = when (reason) {
            TtsDiagnosticReason.NO_ENGINE_INSTALLED ->
                "未检测到支持中文的语音朗读引擎，点击查看免费安装引导"
            TtsDiagnosticReason.MISSING_CHINESE_DATA ->
                "当前语音引擎缺少中文离线语音包，点击下载语音数据或切换引擎"
            TtsDiagnosticReason.ENGINE_BIND_FAILED ->
                "系统语音引擎初始化失败或被拦截，点击切换引擎或检查系统 TTS 设置"
            TtsDiagnosticReason.PLAYBACK_INTERRUPTED ->
                "语音合成连续中断，点击重试或切换备用引擎"
            TtsDiagnosticReason.NONE -> ""
        }
    }
}

data class ReaderTtsUiState(
    val isSessionOpen: Boolean = false,
    val isSpeaking: Boolean = false,
    val isInitializing: Boolean = false,
    val isPausedByTransientAudioFocus: Boolean = false,
    val isEngineReady: Boolean = false,
    val engineErrorMessage: String? = null,
    val backgroundPlaybackNotice: String? = null,
    val activeAid: Int = 0,
    val novelTitle: String = "",
    val volumeTitle: String = "",
    val chapterTitle: String = "",
    val activeCid: Int = 0,
    val activeVid: Int = 0,
    val activeUtteranceIndex: Int = 0,
    val totalUtterances: Int = 0,
    val activeBlockIndex: Int = 0,
    val activeStartChar: Int = -1,
    val activeEndChar: Int = -1,
    val activeSpeechRole: TtsSpeechRole = TtsSpeechRole.NARRATION,
    val totalBlocks: Int = 0,
    val currentSnippet: String = "",
    val speechRate: Float = Wenku8UserPreferences.DEFAULT_TTS_SPEECH_RATE,
    val pitch: Float = Wenku8UserPreferences.DEFAULT_TTS_PITCH,
    val activeEnginePackage: String = "",
    val activeEngineLabel: String = "",
    val activeVoiceName: String = "",
    val isFallbackActive: Boolean = false,
    val fallbackNoticeMessage: String? = null,
    val diagnosticReason: TtsDiagnosticReason = TtsDiagnosticReason.NONE,
    val sleepTimerModeMinutes: Int = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
    val sleepTimerRemainingSec: Int = 0,
    val stopAfterCurrentChapter: Boolean = false,
) {
    val isPlaybackActiveForForegroundService: Boolean
        get() = isSessionOpen && (isSpeaking || isInitializing || isPausedByTransientAudioFocus)

    companion object {
        val SUPPORTED_SPEECH_RATES: List<Float> = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
    }
}

/**
 * Coordinates Android `TextToSpeech` playback across paragraphs and chapters inside
 * `UnifiedReaderScreen` and background `TtsPlaybackCoordinator` (`#201`, `#265`, `#267`).
 *
 * Includes 4-level fallback + playback circuit breaker (1 retry -> hot-switch backup engine at
 * current utterance), session-scoped [TtsAudioFocusController] pause/resume handling, pitch
 * control, monotonic elapsed-realtime sleep timers (immune to screen-off Doze drift), and
 * configurable media-button skip actions (sentence vs. chapter).
 */
class ReaderTtsController(
    private val engineAdapter: SpeechEngineAdapter,
    private val scope: CoroutineScope,
    private val audioFocusController: TtsAudioFocusController = NoOpTtsAudioFocusController,
    initialConfig: TtsPlaybackConfig = TtsPlaybackConfig(),
    private val elapsedRealtimeClockMs: (() -> Long)? = null,
    private val onChapterFinished: (completedCid: Int) -> Unit = {},
    private val onUtteranceProgressChanged: (aid: Int, cid: Int, blockIndex: Int, totalBlocks: Int) -> Unit = { _, _, _, _ -> },
    private val onSkipPreviousChapterRequested: () -> Unit = {},
    private val onSkipNextChapterRequested: () -> Unit = {},
) {
    private var activeConfig: TtsPlaybackConfig = initialConfig

    private val _uiState = MutableStateFlow(
        ReaderTtsUiState(
            speechRate = initialConfig.speechRate.coerceIn(
                Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
                Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
            ),
            pitch = initialConfig.pitch.coerceIn(
                Wenku8UserPreferences.MIN_TTS_PITCH,
                Wenku8UserPreferences.MAX_TTS_PITCH,
            ),
            sleepTimerModeMinutes = initialConfig.defaultSleepTimerMinutes,
            stopAfterCurrentChapter =
                initialConfig.defaultSleepTimerMinutes == Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER,
        ),
    )
    val uiState: StateFlow<ReaderTtsUiState> = _uiState.asStateFlow()

    private var utterances: List<TtsUtteranceItem> = emptyList()
    private var currentChapterAst: ChapterAst? = null
    private var cachedAvailableVoices: List<TtsVoiceDescriptor> = emptyList()
    private var engineInitialized = false
    private var engineInitializing = false
    private var initializedLang: Wenku8API.AppLanguage? = null
    private var activeAppLanguage: Wenku8API.AppLanguage = Wenku8API.AppLanguage.SC
    private var pendingSpeakAfterInit = false
    private var generationCounter = 0L

    private val failedEnginePackages = LinkedHashSet<String>()
    private var consecutiveUtteranceErrors = 0
    private var retriedCurrentUtterance = false
    private var pausedByTransientAudioFocus = false
    private var sleepTimerJob: Job? = null
    private var sleepTimerDeadlineElapsedMs: Long = 0L

    fun currentConfig(): TtsPlaybackConfig = activeConfig

    fun currentAppLanguage(): Wenku8API.AppLanguage = activeAppLanguage

    private fun readMonotonicClockMsOrNull(): Long? {
        elapsedRealtimeClockMs?.let { return it() }
        val systemElapsed = runCatching { SystemClock.elapsedRealtime() }.getOrDefault(0L)
        return systemElapsed.takeIf { it > 0L }
    }

    fun updateConfig(
        newConfig: TtsPlaybackConfig,
        appLanguage: Wenku8API.AppLanguage? = null,
    ) {
        val prev = activeConfig
        activeConfig = newConfig
        val clampedRate = newConfig.speechRate.coerceIn(
            Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
            Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
        )
        val clampedPitch = newConfig.pitch.coerceIn(
            Wenku8UserPreferences.MIN_TTS_PITCH,
            Wenku8UserPreferences.MAX_TTS_PITCH,
        )
        val engineOrVoiceChanged =
            prev.backendType != newConfig.backendType ||
                prev.preferredEnginePackage.trim() != newConfig.preferredEnginePackage.trim() ||
                prev.fallbackEnginePackage.trim() != newConfig.fallbackEnginePackage.trim() ||
                prev.preferredVoiceName.trim() != newConfig.preferredVoiceName.trim() ||
                prev.autoFallbackEnabled != newConfig.autoFallbackEnabled ||
                prev.remoteProfile != newConfig.remoteProfile

        val segmentationChanged =
            prev.textCleaningEnabled != newConfig.textCleaningEnabled ||
                prev.pronunciationRules != newConfig.pronunciationRules ||
                prev.dualVoiceEnabled != newConfig.dualVoiceEnabled ||
                prev.dialogueGenderDetectionEnabled != newConfig.dialogueGenderDetectionEnabled

        if (prev.pauseOnAudioFocusLoss && !newConfig.pauseOnAudioFocusLoss) {
            pausedByTransientAudioFocus = false
            audioFocusController.abandonFocus()
            _uiState.update { it.copy(isPausedByTransientAudioFocus = false) }
        }

        _uiState.update {
            it.copy(
                speechRate = clampedRate,
                pitch = clampedPitch,
            )
        }
        if (engineInitialized) {
            engineAdapter.setSpeechRate(clampedRate)
            engineAdapter.setPitch(clampedPitch)
        }

        if (prev.defaultSleepTimerMinutes != newConfig.defaultSleepTimerMinutes &&
            !_uiState.value.isSessionOpen
        ) {
            setSleepTimer(newConfig.defaultSleepTimerMinutes)
        }

        if (segmentationChanged && _uiState.value.isSessionOpen) {
            val ast = currentChapterAst
            if (ast != null) {
                val curBlock = _uiState.value.activeBlockIndex
                val curStart = _uiState.value.activeStartChar
                val rebuilt = extractSpeakableUtterances(ast = ast, config = newConfig)
                if (rebuilt.isNotEmpty()) {
                    utterances = rebuilt
                    val mappedIdx = rebuilt.indexOfFirst {
                        it.blockIndex > curBlock ||
                            (it.blockIndex == curBlock && it.endChar > curStart.coerceAtLeast(0))
                    }.let { if (it >= 0) it else 0 }
                    val mapped = rebuilt[mappedIdx]
                    _uiState.update {
                        it.copy(
                            activeUtteranceIndex = mappedIdx,
                            totalUtterances = rebuilt.size,
                            activeBlockIndex = mapped.blockIndex,
                            activeStartChar = mapped.startChar,
                            activeEndChar = mapped.endChar,
                            activeSpeechRole = mapped.speechRole,
                            currentSnippet = mapped.text.take(48),
                        )
                    }
                }
            }
        }

        if (engineOrVoiceChanged) {
            val wasSpeaking = _uiState.value.isSpeaking
            val sessionOpen = _uiState.value.isSessionOpen
            generationCounter++
            engineAdapter.stop()
            engineInitialized = false
            engineInitializing = false
            failedEnginePackages.clear()
            consecutiveUtteranceErrors = 0
            retriedCurrentUtterance = false
            if (sessionOpen && wasSpeaking && utterances.isNotEmpty()) {
                val targetLang = appLanguage ?: activeAppLanguage
                ensureEngineAndSpeakCurrent(targetLang)
            }
        }
    }

    fun startChapter(
        ast: ChapterAst,
        startFromBlockIndex: Int,
        appLanguage: Wenku8API.AppLanguage,
        novelTitle: String = "",
        volumeTitle: String = ast.volumeTitle,
        chapterTitle: String = ast.chapterTitle,
    ) {
        activeAppLanguage = appLanguage
        currentChapterAst = ast
        val wasSessionOpen = _uiState.value.isSessionOpen
        val extracted = extractSpeakableUtterances(ast = ast, config = activeConfig)
        val resolvedNovelTitle = novelTitle.ifBlank { _uiState.value.novelTitle }
        val resolvedVolumeTitle = volumeTitle.ifBlank { ast.volumeTitle }
        val resolvedChapterTitle = chapterTitle.ifBlank { ast.chapterTitle }
        if (extracted.isEmpty()) {
            utterances = emptyList()
            audioFocusController.abandonFocus()
            _uiState.update {
                it.copy(
                    isSessionOpen = true,
                    isSpeaking = false,
                    isInitializing = false,
                    isPausedByTransientAudioFocus = false,
                    activeAid = ast.aid,
                    activeVid = ast.vid,
                    activeCid = ast.cid,
                    novelTitle = resolvedNovelTitle,
                    volumeTitle = resolvedVolumeTitle,
                    chapterTitle = resolvedChapterTitle,
                    activeUtteranceIndex = 0,
                    totalUtterances = 0,
                    totalBlocks = ast.blocks.size,
                    currentSnippet = "",
                    diagnosticReason = TtsDiagnosticReason.NONE,
                    engineErrorMessage = "本章为纯插图或空白章节，无可朗读正文",
                )
            }
            return
        }
        utterances = extracted
        val startIdx = extracted.indexOfFirst { it.blockIndex >= startFromBlockIndex }
            .let { if (it >= 0) it else 0 }
        val targetItem = extracted[startIdx]
        consecutiveUtteranceErrors = 0
        retriedCurrentUtterance = false
        pausedByTransientAudioFocus = false
        if (!wasSessionOpen) {
            failedEnginePackages.clear()
            if (activeConfig.defaultSleepTimerMinutes != Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF) {
                setSleepTimer(activeConfig.defaultSleepTimerMinutes)
            }
        }
        val needsInit = !engineInitialized || initializedLang != appLanguage

        _uiState.update {
            it.copy(
                isSessionOpen = true,
                isSpeaking = true,
                isInitializing = needsInit,
                isPausedByTransientAudioFocus = false,
                engineErrorMessage = null,
                diagnosticReason = TtsDiagnosticReason.NONE,
                activeAid = ast.aid,
                activeVid = ast.vid,
                activeCid = ast.cid,
                novelTitle = resolvedNovelTitle,
                volumeTitle = resolvedVolumeTitle,
                chapterTitle = resolvedChapterTitle,
                activeUtteranceIndex = startIdx,
                totalUtterances = extracted.size,
                activeBlockIndex = targetItem.blockIndex,
                activeStartChar = targetItem.startChar,
                activeEndChar = targetItem.endChar,
                activeSpeechRole = targetItem.speechRole,
                totalBlocks = ast.blocks.size,
                currentSnippet = targetItem.text.take(48),
            )
        }
        onUtteranceProgressChanged(ast.aid, ast.cid, targetItem.blockIndex, ast.blocks.size)

        ensureEngineAndSpeakCurrent(appLanguage)
    }

    /**
     * Marks the session as actively transitioning to an adjacent chapter (e.g., loading from Room
     * or network in the background) while keeping `isInitializing = true` so `MediaSessionService`
     * stays in `STATE_BUFFERING` + `playWhenReady = true` without dropping foreground priority,
     * and without clobbering `activeCid` / current utterances if the load fails or hits a boundary.
     */
    fun markChapterTransitionLoading(
        targetChapterTitle: String,
    ) {
        generationCounter++
        pausedByTransientAudioFocus = false
        engineAdapter.stop()
        _uiState.update {
            it.copy(
                isSessionOpen = true,
                isSpeaking = true,
                isInitializing = true,
                isPausedByTransientAudioFocus = false,
                engineErrorMessage = null,
                diagnosticReason = TtsDiagnosticReason.NONE,
                currentSnippet = if (targetChapterTitle.isNotBlank()) {
                    "正在加载章节：$targetChapterTitle".take(48)
                } else {
                    "正在加载下一章节…"
                },
            )
        }
    }

    /**
     * Completes a background chapter transition that could not load another speakable chapter
     * (either reached start/end of book or encountered a network/load error).
     */
    fun reportChapterTransitionEnded(
        message: String? = null,
        dismissSession: Boolean = false,
    ) {
        generationCounter++
        pendingSpeakAfterInit = false
        pausedByTransientAudioFocus = false
        engineAdapter.stop()
        audioFocusController.abandonFocus()
        if (dismissSession) {
            cancelSleepTimerJob()
            _uiState.update {
                it.copy(
                    isSessionOpen = false,
                    isSpeaking = false,
                    isInitializing = false,
                    isPausedByTransientAudioFocus = false,
                    engineErrorMessage = null,
                    fallbackNoticeMessage = null,
                    diagnosticReason = TtsDiagnosticReason.NONE,
                    sleepTimerModeMinutes = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
                    sleepTimerRemainingSec = 0,
                    stopAfterCurrentChapter = false,
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    isSpeaking = false,
                    isInitializing = false,
                    isPausedByTransientAudioFocus = false,
                    engineErrorMessage = message,
                )
            }
        }
    }

    fun setBackgroundPlaybackNotice(message: String?) {
        _uiState.update { it.copy(backgroundPlaybackNotice = message) }
    }

    fun clearBackgroundPlaybackNotice() {
        _uiState.update { it.copy(backgroundPlaybackNotice = null) }
    }

    private fun ensureEngineAndSpeakCurrent(appLanguage: Wenku8API.AppLanguage) {
        activeAppLanguage = appLanguage
        if (engineInitialized && initializedLang == appLanguage) {
            _uiState.update { it.copy(isInitializing = false) }
            speakCurrentUtteranceNow()
            return
        }
        pendingSpeakAfterInit = true
        _uiState.update { it.copy(isInitializing = true) }
        if (engineInitializing && initializedLang == appLanguage) {
            return
        }
        engineInitializing = true
        initializedLang = appLanguage
        val effectiveConfig = activeConfig.copy(
            speechRate = _uiState.value.speechRate,
            pitch = _uiState.value.pitch,
        )
        engineAdapter.initializeConfigured(
            appLanguage = appLanguage,
            config = effectiveConfig,
            excludedEnginePackages = failedEnginePackages.toSet(),
            onInitialized = { result ->
                scope.launch {
                    engineInitializing = false
                    engineInitialized = result.success
                    if (!result.success) {
                        pendingSpeakAfterInit = false
                        pausedByTransientAudioFocus = false
                        audioFocusController.abandonFocus()
                        val resolvedReason = if (failedEnginePackages.isNotEmpty() &&
                            result.diagnosticReason == TtsDiagnosticReason.NO_ENGINE_INSTALLED
                        ) {
                            TtsDiagnosticReason.PLAYBACK_INTERRUPTED
                        } else {
                            result.diagnosticReason
                        }
                        _uiState.update {
                            it.copy(
                                isSpeaking = false,
                                isInitializing = false,
                                isPausedByTransientAudioFocus = false,
                                isEngineReady = false,
                                diagnosticReason = resolvedReason,
                                engineErrorMessage = result.diagnosticMessage
                                    ?: AndroidTextToSpeechEngineAdapter.diagnosticMessageFor(resolvedReason),
                            )
                        }
                    } else {
                        cachedAvailableVoices = result.availableVoices
                        engineAdapter.setSpeechRate(_uiState.value.speechRate)
                        engineAdapter.setPitch(_uiState.value.pitch)
                        val circuitBrokenFallback = failedEnginePackages.isNotEmpty()
                        val fallbackActive = result.isFallbackActive || circuitBrokenFallback
                        val notice = result.fallbackNoticeMessage ?: if (circuitBrokenFallback) {
                            "当前语音引擎异常，已自动切换至 ${result.activeEngineLabel}"
                        } else {
                            null
                        }
                        _uiState.update {
                            it.copy(
                                isInitializing = false,
                                isEngineReady = true,
                                engineErrorMessage = null,
                                diagnosticReason = TtsDiagnosticReason.NONE,
                                activeEnginePackage = result.activeEnginePackage,
                                activeEngineLabel = result.activeEngineLabel,
                                activeVoiceName = result.activeVoiceName,
                                isFallbackActive = fallbackActive,
                                fallbackNoticeMessage = notice ?: it.fallbackNoticeMessage,
                            )
                        }
                        if (pendingSpeakAfterInit && _uiState.value.isSessionOpen) {
                            pendingSpeakAfterInit = false
                            speakCurrentUtteranceNow()
                        }
                    }
                }
            },
            onUtteranceStarted = { /* UI already updated optimistically on dispatch */ },
            onUtteranceDone = { utteranceId ->
                scope.launch {
                    handleUtteranceCompleted(utteranceId)
                }
            },
            onUtteranceError = { utteranceId ->
                scope.launch {
                    handleUtteranceError(utteranceId)
                }
            },
        )
    }

    private fun buildUtteranceId(gen: Long, index: Int): String = "wk8_tts_${gen}_$index"

    private fun isCurrentGenerationUtterance(utteranceId: String): Boolean {
        val curState = _uiState.value
        val expected = buildUtteranceId(generationCounter, curState.activeUtteranceIndex)
        return utteranceId == expected
    }

    private fun acquireAudioFocusIfConfigured(): Boolean {
        if (!activeConfig.pauseOnAudioFocusLoss) return true
        return audioFocusController.requestFocus { event ->
            scope.launch {
                handleAudioFocusEvent(event)
            }
        }
    }

    private fun handleAudioFocusEvent(event: TtsAudioFocusEvent) {
        val state = _uiState.value
        if (!state.isSessionOpen) return
        when (event) {
            TtsAudioFocusEvent.LOSS -> {
                pausedByTransientAudioFocus = false
                pendingSpeakAfterInit = false
                if (state.isSpeaking || state.isInitializing || state.isPausedByTransientAudioFocus) {
                    generationCounter++
                    engineAdapter.stop()
                    _uiState.update {
                        it.copy(
                            isSpeaking = false,
                            isInitializing = false,
                            isPausedByTransientAudioFocus = false,
                        )
                    }
                }
            }
            TtsAudioFocusEvent.LOSS_TRANSIENT -> {
                if (state.isSpeaking || state.isInitializing) {
                    pausedByTransientAudioFocus = true
                    pendingSpeakAfterInit = false
                    generationCounter++
                    engineAdapter.stop()
                    _uiState.update {
                        it.copy(
                            isSpeaking = false,
                            isInitializing = false,
                            isPausedByTransientAudioFocus = true,
                        )
                    }
                }
            }
            TtsAudioFocusEvent.GAIN -> {
                if (pausedByTransientAudioFocus && !state.isSpeaking && utterances.isNotEmpty()) {
                    pausedByTransientAudioFocus = false
                    _uiState.update {
                        it.copy(
                            isSpeaking = true,
                            isPausedByTransientAudioFocus = false,
                            engineErrorMessage = null,
                        )
                    }
                    ensureEngineAndSpeakCurrent(activeAppLanguage)
                }
            }
        }
    }

    private fun speakCurrentUtteranceNow() {
        val state = _uiState.value
        val item = utterances.getOrNull(state.activeUtteranceIndex) ?: return
        if (!acquireAudioFocusIfConfigured()) {
            pausedByTransientAudioFocus = false
            _uiState.update {
                it.copy(
                    isSpeaking = false,
                    isInitializing = false,
                    isPausedByTransientAudioFocus = false,
                    engineErrorMessage = "音频焦点被其他应用占用，请点击播放继续",
                )
            }
            return
        }
        generationCounter++
        val utteranceId = buildUtteranceId(generationCounter, item.utteranceIndex)
        val effectiveConfig = activeConfig.copy(
            speechRate = state.speechRate,
            pitch = state.pitch,
        )
        val resolvedVoiceOverride = if (effectiveConfig.dualVoiceEnabled) {
            TtsVoiceGenderClassifier.resolveVoiceNameForRole(
                role = item.speechRole,
                availableVoices = cachedAvailableVoices,
                config = effectiveConfig,
                appLanguage = activeAppLanguage,
                isNetworkAvailable = true,
            )
        } else {
            null
        }
        val effectivePitch = TtsVoiceGenderClassifier.resolvePitchForRole(
            role = item.speechRole,
            config = effectiveConfig,
            resolvedVoiceName = resolvedVoiceOverride,
            activeNarratorVoiceName = state.activeVoiceName.ifBlank { effectiveConfig.preferredVoiceName },
        )
        val ok = engineAdapter.speakUtterance(
            item = item,
            utteranceId = utteranceId,
            voiceNameOverride = resolvedVoiceOverride,
            pitchOverride = effectivePitch,
            speechRate = state.speechRate,
        )
        if (!ok) {
            handleSpeakDispatchFailure()
            return
        }
        val upcoming = utterances.subList(
            (item.utteranceIndex + 1).coerceAtMost(utterances.size),
            (item.utteranceIndex + 3).coerceAtMost(utterances.size),
        )
        if (upcoming.isNotEmpty()) {
            engineAdapter.prefetchUpcomingUtterances(
                upcoming = upcoming,
                appLanguage = activeAppLanguage,
                config = effectiveConfig,
            )
        }
        _uiState.update {
            it.copy(
                isSpeaking = true,
                isInitializing = false,
                isPausedByTransientAudioFocus = false,
                activeBlockIndex = item.blockIndex,
                activeStartChar = item.startChar,
                activeEndChar = item.endChar,
                activeSpeechRole = item.speechRole,
                currentSnippet = item.text.take(48),
                engineErrorMessage = null,
                diagnosticReason = TtsDiagnosticReason.NONE,
            )
        }
    }

    private fun handleSpeakDispatchFailure() {
        val currentPkg = _uiState.value.activeEnginePackage.ifBlank { engineAdapter.activeEnginePackage() }
        if (activeConfig.autoFallbackEnabled && currentPkg.isNotBlank() && currentPkg !in failedEnginePackages) {
            failedEnginePackages.add(currentPkg)
            engineInitialized = false
            engineInitializing = false
            consecutiveUtteranceErrors = 0
            retriedCurrentUtterance = false
            ensureEngineAndSpeakCurrent(activeAppLanguage)
            return
        }
        pausedByTransientAudioFocus = false
        audioFocusController.abandonFocus()
        _uiState.update {
            it.copy(
                isSpeaking = false,
                isInitializing = false,
                isPausedByTransientAudioFocus = false,
                diagnosticReason = TtsDiagnosticReason.PLAYBACK_INTERRUPTED,
                engineErrorMessage = "启动系统朗读失败，请重试或切换备用引擎",
            )
        }
    }

    private fun handleUtteranceError(utteranceId: String) {
        if (!isCurrentGenerationUtterance(utteranceId)) return
        val state = _uiState.value
        if (!state.isSessionOpen || !state.isSpeaking) return

        consecutiveUtteranceErrors++
        val fastCircuitBreak = engineAdapter.isLastErrorFastCircuitBreak()
        if (!fastCircuitBreak &&
            !retriedCurrentUtterance &&
            consecutiveUtteranceErrors < CIRCUIT_BREAKER_ERROR_THRESHOLD
        ) {
            retriedCurrentUtterance = true
            speakCurrentUtteranceNow()
            return
        }

        val failingPkg = state.activeEnginePackage.ifBlank { engineAdapter.activeEnginePackage() }
        if (activeConfig.autoFallbackEnabled &&
            failingPkg.isNotBlank() &&
            failingPkg !in failedEnginePackages
        ) {
            failedEnginePackages.add(failingPkg)
            engineInitialized = false
            engineInitializing = false
            consecutiveUtteranceErrors = 0
            retriedCurrentUtterance = false
            ensureEngineAndSpeakCurrent(activeAppLanguage)
            return
        }

        pausedByTransientAudioFocus = false
        audioFocusController.abandonFocus()
        _uiState.update {
            it.copy(
                isSpeaking = false,
                isInitializing = false,
                isPausedByTransientAudioFocus = false,
                diagnosticReason = TtsDiagnosticReason.PLAYBACK_INTERRUPTED,
                engineErrorMessage = "语音合成中断，点击播放可继续或切换引擎",
            )
        }
    }

    private fun handleUtteranceCompleted(utteranceId: String) {
        val state = _uiState.value
        if (!state.isSessionOpen || !state.isSpeaking) return
        if (!isCurrentGenerationUtterance(utteranceId)) return

        // Guard against Doze-delayed timer ticker: enforce monotonic deadline on every sentence boundary.
        val nowMono = readMonotonicClockMsOrNull()
        if (sleepTimerDeadlineElapsedMs > 0L && nowMono != null && nowMono >= sleepTimerDeadlineElapsedMs) {
            expireSleepTimerNow()
            return
        }

        consecutiveUtteranceErrors = 0
        retriedCurrentUtterance = false

        val nextIdx = state.activeUtteranceIndex + 1
        if (nextIdx < utterances.size) {
            val nextItem = utterances[nextIdx]
            _uiState.update {
                it.copy(
                    activeUtteranceIndex = nextIdx,
                    activeBlockIndex = nextItem.blockIndex,
                    activeStartChar = nextItem.startChar,
                    activeEndChar = nextItem.endChar,
                    activeSpeechRole = nextItem.speechRole,
                    currentSnippet = nextItem.text.take(48),
                )
            }
            onUtteranceProgressChanged(state.activeAid, state.activeCid, nextItem.blockIndex, state.totalBlocks)
            speakCurrentUtteranceNow()
        } else {
            val completedCid = state.activeCid
            if (state.stopAfterCurrentChapter) {
                cancelSleepTimerJob()
                audioFocusController.abandonFocus()
                _uiState.update {
                    it.copy(
                        isSpeaking = false,
                        isInitializing = false,
                        isPausedByTransientAudioFocus = false,
                        stopAfterCurrentChapter = false,
                        sleepTimerModeMinutes = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
                        sleepTimerRemainingSec = 0,
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isSpeaking = false,
                        isInitializing = false,
                    )
                }
                onChapterFinished(completedCid)
            }
        }
    }

    fun pausePlayback(abandonAudioFocus: Boolean = true) {
        val state = _uiState.value
        if (!state.isSessionOpen) return
        pausedByTransientAudioFocus = false
        pendingSpeakAfterInit = false
        if (state.isSpeaking || state.isInitializing || state.isPausedByTransientAudioFocus) {
            generationCounter++
            engineAdapter.stop()
            if (abandonAudioFocus) {
                audioFocusController.abandonFocus()
            }
            _uiState.update {
                it.copy(
                    isSpeaking = false,
                    isInitializing = false,
                    isPausedByTransientAudioFocus = false,
                )
            }
        }
    }

    fun resumePlayback(appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        val state = _uiState.value
        if (!state.isSessionOpen) return
        pausedByTransientAudioFocus = false
        if (!state.isSpeaking && utterances.isNotEmpty()) {
            consecutiveUtteranceErrors = 0
            retriedCurrentUtterance = false
            _uiState.update {
                it.copy(
                    isSpeaking = true,
                    isPausedByTransientAudioFocus = false,
                    engineErrorMessage = null,
                    diagnosticReason = TtsDiagnosticReason.NONE,
                )
            }
            ensureEngineAndSpeakCurrent(appLanguage)
        }
    }

    fun togglePlayPause(appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        val state = _uiState.value
        if (!state.isSessionOpen) return
        if (state.isSpeaking || state.isInitializing || state.isPausedByTransientAudioFocus) {
            pausePlayback(abandonAudioFocus = true)
        } else {
            resumePlayback(appLanguage)
        }
    }

    fun retryEngine(appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        failedEnginePackages.clear()
        consecutiveUtteranceErrors = 0
        retriedCurrentUtterance = false
        pausedByTransientAudioFocus = false
        engineInitialized = false
        engineInitializing = false
        if (utterances.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    isSpeaking = true,
                    isInitializing = true,
                    isPausedByTransientAudioFocus = false,
                    engineErrorMessage = null,
                    diagnosticReason = TtsDiagnosticReason.NONE,
                )
            }
            ensureEngineAndSpeakCurrent(appLanguage)
        }
    }

    fun clearFallbackNotice() {
        _uiState.update { it.copy(fallbackNoticeMessage = null) }
    }

    fun skipByMediaAction(
        forward: Boolean,
        appLanguage: Wenku8API.AppLanguage = activeAppLanguage,
    ) {
        if (!_uiState.value.isSessionOpen) return
        when (activeConfig.mediaSkipAction) {
            TtsMediaSkipAction.CHAPTER -> {
                if (forward) onSkipNextChapterRequested() else onSkipPreviousChapterRequested()
            }
            TtsMediaSkipAction.SENTENCE -> {
                if (forward) skipNext(appLanguage) else skipPrevious(appLanguage)
            }
        }
    }

    fun skipPrevious(appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        if (utterances.isEmpty()) return
        pausedByTransientAudioFocus = false
        consecutiveUtteranceErrors = 0
        retriedCurrentUtterance = false
        val prevIdx = (_uiState.value.activeUtteranceIndex - 1).coerceAtLeast(0)
        val item = utterances[prevIdx]
        val state = _uiState.value
        _uiState.update {
            it.copy(
                isSpeaking = true,
                isPausedByTransientAudioFocus = false,
                activeUtteranceIndex = prevIdx,
                activeBlockIndex = item.blockIndex,
                activeStartChar = item.startChar,
                activeEndChar = item.endChar,
                activeSpeechRole = item.speechRole,
                currentSnippet = item.text.take(48),
                engineErrorMessage = null,
            )
        }
        onUtteranceProgressChanged(state.activeAid, state.activeCid, item.blockIndex, state.totalBlocks)
        ensureEngineAndSpeakCurrent(appLanguage)
    }

    fun skipNext(appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        if (utterances.isEmpty()) return
        pausedByTransientAudioFocus = false
        consecutiveUtteranceErrors = 0
        retriedCurrentUtterance = false
        val nextIdx = (_uiState.value.activeUtteranceIndex + 1).coerceAtMost(utterances.lastIndex)
        val item = utterances[nextIdx]
        val state = _uiState.value
        _uiState.update {
            it.copy(
                isSpeaking = true,
                isPausedByTransientAudioFocus = false,
                activeUtteranceIndex = nextIdx,
                activeBlockIndex = item.blockIndex,
                activeStartChar = item.startChar,
                activeEndChar = item.endChar,
                activeSpeechRole = item.speechRole,
                currentSnippet = item.text.take(48),
                engineErrorMessage = null,
            )
        }
        onUtteranceProgressChanged(state.activeAid, state.activeCid, item.blockIndex, state.totalBlocks)
        ensureEngineAndSpeakCurrent(appLanguage)
    }

    fun cycleSpeechRate(appLanguage: Wenku8API.AppLanguage = activeAppLanguage): Float {
        val rates = ReaderTtsUiState.SUPPORTED_SPEECH_RATES
        val curIdx = rates.indexOfFirst { kotlin.math.abs(it - _uiState.value.speechRate) < 0.05f }
        val nextRate = rates[(curIdx + 1) % rates.size]
        setSpeechRate(nextRate, appLanguage)
        return nextRate
    }

    fun setSpeechRate(rate: Float, appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        val clamped = rate.coerceIn(
            Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
            Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
        )
        activeConfig = activeConfig.copy(speechRate = clamped)
        _uiState.update { it.copy(speechRate = clamped) }
        engineAdapter.setSpeechRate(clamped)
        if (_uiState.value.isSpeaking) {
            ensureEngineAndSpeakCurrent(appLanguage)
        }
    }

    fun setPitch(pitch: Float, appLanguage: Wenku8API.AppLanguage = activeAppLanguage) {
        val clamped = pitch.coerceIn(
            Wenku8UserPreferences.MIN_TTS_PITCH,
            Wenku8UserPreferences.MAX_TTS_PITCH,
        )
        activeConfig = activeConfig.copy(pitch = clamped)
        _uiState.update { it.copy(pitch = clamped) }
        engineAdapter.setPitch(clamped)
        if (_uiState.value.isSpeaking) {
            ensureEngineAndSpeakCurrent(appLanguage)
        }
    }

    fun setSleepTimer(minutes: Int) {
        cancelSleepTimerJob()
        when {
            minutes == Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER -> {
                _uiState.update {
                    it.copy(
                        sleepTimerModeMinutes = Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER,
                        sleepTimerRemainingSec = 0,
                        stopAfterCurrentChapter = true,
                    )
                }
            }
            minutes <= 0 -> {
                _uiState.update {
                    it.copy(
                        sleepTimerModeMinutes = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
                        sleepTimerRemainingSec = 0,
                        stopAfterCurrentChapter = false,
                    )
                }
            }
            else -> {
                val clampedMin = minutes.coerceAtMost(Wenku8UserPreferences.MAX_TTS_SLEEP_TIMER_MINUTES)
                val totalSec = clampedMin * 60
                val startMonoMs = readMonotonicClockMsOrNull()
                sleepTimerDeadlineElapsedMs = if (startMonoMs != null) {
                    startMonoMs + totalSec * 1_000L
                } else {
                    0L
                }
                _uiState.update {
                    it.copy(
                        sleepTimerModeMinutes = clampedMin,
                        sleepTimerRemainingSec = totalSec,
                        stopAfterCurrentChapter = false,
                    )
                }
                sleepTimerJob = scope.launch {
                    if (sleepTimerDeadlineElapsedMs > 0L) {
                        while (true) {
                            val now = readMonotonicClockMsOrNull() ?: break
                            val remainingMs = sleepTimerDeadlineElapsedMs - now
                            if (remainingMs <= 0L) break
                            val remSec = ((remainingMs + 999L) / 1_000L).toInt().coerceAtLeast(1)
                            _uiState.update { it.copy(sleepTimerRemainingSec = remSec) }
                            delay(minOf(1_000L, remainingMs))
                        }
                    } else {
                        var remaining = totalSec
                        while (remaining > 0) {
                            delay(1_000L)
                            remaining -= 1
                            _uiState.update { it.copy(sleepTimerRemainingSec = remaining) }
                        }
                    }
                    expireSleepTimerNow()
                }
            }
        }
    }

    private fun expireSleepTimerNow() {
        cancelSleepTimerJob()
        generationCounter++
        pendingSpeakAfterInit = false
        pausedByTransientAudioFocus = false
        engineAdapter.stop()
        audioFocusController.abandonFocus()
        _uiState.update {
            it.copy(
                isSpeaking = false,
                isInitializing = false,
                isPausedByTransientAudioFocus = false,
                sleepTimerModeMinutes = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
                sleepTimerRemainingSec = 0,
            )
        }
    }

    fun stopAndDismiss() {
        generationCounter++
        pendingSpeakAfterInit = false
        pausedByTransientAudioFocus = false
        cancelSleepTimerJob()
        engineAdapter.stop()
        audioFocusController.abandonFocus()
        _uiState.update {
            it.copy(
                isSessionOpen = false,
                isSpeaking = false,
                isInitializing = false,
                isPausedByTransientAudioFocus = false,
                engineErrorMessage = null,
                fallbackNoticeMessage = null,
                backgroundPlaybackNotice = null,
                diagnosticReason = TtsDiagnosticReason.NONE,
                sleepTimerModeMinutes = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
                sleepTimerRemainingSec = 0,
                stopAfterCurrentChapter = false,
            )
        }
    }

    fun close() {
        generationCounter++
        pendingSpeakAfterInit = false
        pausedByTransientAudioFocus = false
        cancelSleepTimerJob()
        engineInitialized = false
        engineInitializing = false
        audioFocusController.abandonFocus()
        engineAdapter.shutdown()
    }

    private fun cancelSleepTimerJob() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        sleepTimerDeadlineElapsedMs = 0L
    }

    companion object {
        private const val CIRCUIT_BREAKER_ERROR_THRESHOLD = 2
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReaderTtsFloatingBar(
    state: ReaderTtsUiState,
    onTogglePlayPause: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleSpeechRate: () -> Unit,
    onStopAndDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTtsSettings: (() -> Unit)? = null,
    onCycleSleepTimer: (() -> Unit)? = null,
    isPlayStoreChannel: Boolean = BuildConfig.DISTRIBUTION_CHANNEL == "playstore",
    onQuickInstallGoogleTts: (() -> Unit)? = null,
) {
    val isEinkMode = LocalEinkMode.current
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (isEinkMode) 1f else 0.96f,
        ),
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 5.dp,
        modifier = modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.large)
            .testTag(ReaderTestTags.TTS_CONTROLLER_BAR),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Outlined.GraphicEq,
                    contentDescription = null,
                    tint = if (state.engineErrorMessage != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = state.engineErrorMessage
                        ?: state.currentSnippet.ifBlank { "正在准备语音朗读…" },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.engineErrorMessage != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = if (state.engineErrorMessage != null) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (onCycleSleepTimer != null &&
                    (state.sleepTimerRemainingSec > 0 || state.stopAfterCurrentChapter)
                ) {
                    Spacer(modifier = Modifier.width(6.dp))
                    val timerText = if (state.stopAfterCurrentChapter) {
                        "本章止"
                    } else {
                        val m = state.sleepTimerRemainingSec / 60
                        val s = state.sleepTimerRemainingSec % 60
                        String.format(Locale.US, "%d:%02d", m, s)
                    }
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .clickable(onClick = onCycleSleepTimer)
                            .testTag(ReaderTestTags.TTS_TIMER_CHIP),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(12.dp),
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = timerText,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (state.totalUtterances > 0) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${state.activeUtteranceIndex + 1}/${state.totalUtterances}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Actionable diagnostic recovery buttons when TTS engine fails or lacks Chinese data.
            val hasDiagnosticError = state.engineErrorMessage != null ||
                state.diagnosticReason != TtsDiagnosticReason.NONE
            if (hasDiagnosticError && (onOpenTtsSettings != null || onQuickInstallGoogleTts != null)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isPlayStoreChannel &&
                        state.diagnosticReason == TtsDiagnosticReason.NO_ENGINE_INSTALLED &&
                        onQuickInstallGoogleTts != null
                    ) {
                        FilledTonalButton(
                            onClick = onQuickInstallGoogleTts,
                            modifier = Modifier.testTag(ReaderTestTags.TTS_INSTALL_GOOGLE_BUTTON),
                        ) {
                            Text(
                                text = stringResource(R.string.reader_tts_install_google),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                    if (onOpenTtsSettings != null) {
                        OutlinedButton(
                            onClick = onOpenTtsSettings,
                            modifier = Modifier.testTag(ReaderTestTags.TTS_FIX_ENGINE_BUTTON),
                        ) {
                            Text(
                                text = stringResource(R.string.reader_tts_fix_engine),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            val controlsScrollState = rememberScrollState()
            val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                alpha = if (isEinkMode) 1f else 0.96f,
            )
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val useCompactTtsControls = maxWidth < 312.dp || fontScale > 1.1f
                val iconButtonSizeModifier = if (useCompactTtsControls) {
                    Modifier.size(36.dp)
                } else {
                    Modifier
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScrollFadeEdge(
                            scrollState = controlsScrollState,
                            fadeColor = surfaceColor,
                            isEink = isEinkMode,
                        )
                        .horizontalScroll(controlsScrollState),
                ) {
                    AssistChip(
                        onClick = onCycleSpeechRate,
                        label = {
                            Text(
                                text = "${state.speechRate}x",
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        modifier = Modifier.testTag(ReaderTestTags.TTS_RATE_CHIP),
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val prevLabel = stringResource(R.string.reader_tts_prev_sentence)
                        TooltipIconButton(
                            tooltipText = prevLabel,
                            enabled = state.totalUtterances > 0 && state.activeUtteranceIndex > 0,
                            onClick = onSkipPrevious,
                            anchorPosition = TooltipAnchorPosition.Above,
                            modifier = iconButtonSizeModifier.testTag(ReaderTestTags.TTS_PREV_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SkipPrevious,
                                contentDescription = prevLabel,
                            )
                        }
                        val playPauseLabel = if (state.isSpeaking) {
                            stringResource(R.string.reader_tts_pause)
                        } else {
                            stringResource(R.string.reader_tts_resume)
                        }
                        TooltipIconButton(
                            tooltipText = playPauseLabel,
                            enabled = state.totalUtterances > 0,
                            onClick = onTogglePlayPause,
                            anchorPosition = TooltipAnchorPosition.Above,
                            modifier = iconButtonSizeModifier.testTag(ReaderTestTags.TTS_PLAY_PAUSE_BUTTON),
                        ) {
                            Icon(
                                imageVector = if (state.isSpeaking) {
                                    Icons.Outlined.Pause
                                } else {
                                    Icons.Outlined.PlayArrow
                                },
                                contentDescription = playPauseLabel,
                            )
                        }
                        val nextLabel = stringResource(R.string.reader_tts_next_sentence)
                        TooltipIconButton(
                            tooltipText = nextLabel,
                            enabled = state.totalUtterances > 0 &&
                                state.activeUtteranceIndex < state.totalUtterances - 1,
                            onClick = onSkipNext,
                            anchorPosition = TooltipAnchorPosition.Above,
                            modifier = iconButtonSizeModifier.testTag(ReaderTestTags.TTS_NEXT_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SkipNext,
                                contentDescription = nextLabel,
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (onCycleSleepTimer != null && !useCompactTtsControls) {
                            TooltipIconButton(
                                tooltipText = "定时关闭",
                                onClick = onCycleSleepTimer,
                                anchorPosition = TooltipAnchorPosition.Above,
                                modifier = iconButtonSizeModifier.testTag(ReaderTestTags.TTS_TIMER_BUTTON),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Timer,
                                    contentDescription = "定时关闭",
                                    tint = if (state.sleepTimerRemainingSec > 0 || state.stopAfterCurrentChapter) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                        if (onOpenTtsSettings != null) {
                            val settingsLabel = stringResource(R.string.reader_tts_settings)
                            TooltipIconButton(
                                tooltipText = settingsLabel,
                                onClick = onOpenTtsSettings,
                                anchorPosition = TooltipAnchorPosition.Above,
                                modifier = iconButtonSizeModifier.testTag(ReaderTestTags.TTS_SETTINGS_BUTTON),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Tune,
                                    contentDescription = settingsLabel,
                                )
                            }
                        }
                        val stopLabel = stringResource(R.string.reader_tts_stop)
                        TooltipIconButton(
                            tooltipText = stopLabel,
                            onClick = onStopAndDismiss,
                            anchorPosition = TooltipAnchorPosition.Above,
                            modifier = iconButtonSizeModifier.testTag(ReaderTestTags.TTS_STOP_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = stopLabel,
                            )
                        }
                    }
                }
            }
        }
    }
}
