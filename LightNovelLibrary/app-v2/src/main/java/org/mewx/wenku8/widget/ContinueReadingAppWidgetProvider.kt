package org.mewx.wenku8.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.os.BundleCompat
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.mewx.wenku8.MainActivity
import org.mewx.wenku8.R
import org.mewx.wenku8.Wenku8V2Application
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Immutable UI snapshot rendered into the Home-Screen "Continue Reading" widget (`P5.4`).
 */
sealed interface ContinueReadingWidgetSnapshot {

    /** Active reading anchor ready for 1-tap resume in `UnifiedReaderScreen`. */
    data class ActiveBook(
        val aid: Int,
        val novelTitle: String,
        val vid: Int,
        val volumeTitle: String,
        val cid: Int,
        val chapterTitle: String,
        val paragraphIndex: Int,
        val charOffset: Int,
        val progressPermille: Int,
        val localCoverFile: File?,
    ) : ContinueReadingWidgetSnapshot {

        val progressPercent: Int
            get() {
                val clamped = progressPermille.coerceIn(0, 1000)
                return when {
                    clamped <= 0 -> 0
                    clamped >= 1000 -> 100
                    else -> ((clamped + 5) / 10).coerceIn(1, 99)
                }
            }

        val progressPercentLabel: String
            get() = "$progressPercent%"

        val formattedChapterTitleOnly: String
            get() = chapterTitle.ifBlank { "第 $cid 章" }

        val formattedVolumeAndChapter: String
            get() = buildString {
                if (volumeTitle.isNotBlank()) {
                    append(volumeTitle.trim())
                    append(" · ")
                }
                append(formattedChapterTitleOnly)
            }

        val formattedChapterLine: String
            get() = "$formattedVolumeAndChapter ($progressPercent%)"
    }

    /** Empty state when no reading progress or cached bookshelf chapters exist yet. */
    data object Empty : ContinueReadingWidgetSnapshot
}

/**
 * Responsive layout buckets spanning `2×1` compact cards up to `4×4+` multi-book shelves, plus
 * dedicated full-height tall hero layouts when only a single continue-reading book exists.
 */
enum class ContinueReadingWidgetLayoutMode {
    COMPACT_2X1,
    WIDE_1_ROW,
    SINGLE_HERO_NARROW,
    SINGLE_HERO_WIDE,
    MULTI_BOOK,
}

data class WidgetRenderSpec(
    val mode: ContinueReadingWidgetLayoutMode,
    val widthDp: Int,
    val heightDp: Int,
    val maxBooks: Int,
    val showMultiHeader: Boolean,
    val showWideRowCta: Boolean,
)

internal const val MAX_WIDGET_BOOKS: Int = 4
internal const val DEFAULT_WIDGET_WIDTH_DP: Int = 300
internal const val DEFAULT_WIDGET_HEIGHT_DP: Int = 80
private const val BOOK_COVER_ASPECT_RATIO: Float = 0.71f
private const val WIDE_THRESHOLD_DP: Int = 200
private const val WIDE_ROW_CTA_MIN_WIDTH_DP: Int = 245
private const val MULTI_ROW_MIN_HEIGHT_DP: Int = 120
private const val MULTI_HEADER_MIN_HEIGHT_DP: Int = 200
private const val THREE_BOOKS_MIN_HEIGHT_DP: Int = 210
private const val FOUR_BOOKS_MIN_HEIGHT_DP: Int = 300

private data class MultiBookSlotIds(
    val rowId: Int,
    val dividerId: Int?,
    val coverId: Int,
    val titleId: Int,
    val subtitleId: Int,
    val progressId: Int,
    val percentId: Int,
)

private val MULTI_BOOK_SLOTS: List<MultiBookSlotIds> = listOf(
    MultiBookSlotIds(
        rowId = R.id.widget_book_row_0,
        dividerId = null,
        coverId = R.id.widget_book_cover_0,
        titleId = R.id.widget_book_title_0,
        subtitleId = R.id.widget_book_subtitle_0,
        progressId = R.id.widget_book_progress_0,
        percentId = R.id.widget_book_percent_0,
    ),
    MultiBookSlotIds(
        rowId = R.id.widget_book_row_1,
        dividerId = R.id.widget_book_divider_1,
        coverId = R.id.widget_book_cover_1,
        titleId = R.id.widget_book_title_1,
        subtitleId = R.id.widget_book_subtitle_1,
        progressId = R.id.widget_book_progress_1,
        percentId = R.id.widget_book_percent_1,
    ),
    MultiBookSlotIds(
        rowId = R.id.widget_book_row_2,
        dividerId = R.id.widget_book_divider_2,
        coverId = R.id.widget_book_cover_2,
        titleId = R.id.widget_book_title_2,
        subtitleId = R.id.widget_book_subtitle_2,
        progressId = R.id.widget_book_progress_2,
        percentId = R.id.widget_book_percent_2,
    ),
    MultiBookSlotIds(
        rowId = R.id.widget_book_row_3,
        dividerId = R.id.widget_book_divider_3,
        coverId = R.id.widget_book_cover_3,
        titleId = R.id.widget_book_title_3,
        subtitleId = R.id.widget_book_subtitle_3,
        progressId = R.id.widget_book_progress_3,
        percentId = R.id.widget_book_percent_3,
    ),
)

/**
 * Pure responsive sizing policy mapping `(widthDp, heightDp, availableBookCount)` to an exact
 * layout bucket so every launcher grid size from `2×1` to `4×4+` fills 100% of its vertical
 * height with zero wasted whitespace.
 */
fun resolveWidgetRenderSpec(
    widthDp: Int,
    heightDp: Int,
    availableBookCount: Int,
): WidgetRenderSpec {
    val safeW = widthDp.coerceAtLeast(110)
    val safeH = heightDp.coerceAtLeast(40)
    if (safeH < MULTI_ROW_MIN_HEIGHT_DP) {
        return if (safeW < WIDE_THRESHOLD_DP) {
            WidgetRenderSpec(
                mode = ContinueReadingWidgetLayoutMode.COMPACT_2X1,
                widthDp = safeW,
                heightDp = safeH,
                maxBooks = 1,
                showMultiHeader = false,
                showWideRowCta = false,
            )
        } else {
            WidgetRenderSpec(
                mode = ContinueReadingWidgetLayoutMode.WIDE_1_ROW,
                widthDp = safeW,
                heightDp = safeH,
                maxBooks = 1,
                showMultiHeader = false,
                showWideRowCta = safeW >= WIDE_ROW_CTA_MIN_WIDTH_DP,
            )
        }
    }

    if (availableBookCount >= 2) {
        val maxBooks = when {
            safeH >= FOUR_BOOKS_MIN_HEIGHT_DP -> 4
            safeH >= THREE_BOOKS_MIN_HEIGHT_DP -> 3
            else -> 2
        }
        return WidgetRenderSpec(
            mode = ContinueReadingWidgetLayoutMode.MULTI_BOOK,
            widthDp = safeW,
            heightDp = safeH,
            maxBooks = maxBooks,
            showMultiHeader = safeH >= MULTI_HEADER_MIN_HEIGHT_DP,
            showWideRowCta = false,
        )
    }

    val heroMode = if (safeW < WIDE_THRESHOLD_DP) {
        ContinueReadingWidgetLayoutMode.SINGLE_HERO_NARROW
    } else {
        ContinueReadingWidgetLayoutMode.SINGLE_HERO_WIDE
    }
    return WidgetRenderSpec(
        mode = heroMode,
        widthDp = safeW,
        heightDp = safeH,
        maxBooks = 1,
        showMultiHeader = false,
        showWideRowCta = true,
    )
}

internal fun extractWidgetDimensionsDp(
    options: Bundle?,
    isLandscape: Boolean = false,
): Pair<Int, Int> {
    if (options == null) return DEFAULT_WIDGET_WIDTH_DP to DEFAULT_WIDGET_HEIGHT_DP
    val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
    val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
    val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
    val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
    val width = if (isLandscape) {
        if (maxW > 0) maxW else minW
    } else {
        if (minW > 0) minW else maxW
    }
    val height = if (isLandscape) {
        if (minH > 0) minH else maxH
    } else {
        if (maxH > 0) maxH else minH
    }
    return (if (width > 0) width else DEFAULT_WIDGET_WIDTH_DP) to
        (if (height > 0) height else DEFAULT_WIDGET_HEIGHT_DP)
}

/**
 * Resolves up to [maxBooks] recent continue-reading novels from Room (`reading_progress` joined
 * with `novels`, computing whole-book progress parity with `BookshelfRepository` when TOC is
 * cached). When `reading_progress` is empty, falls back to the top bookshelf novel's first chapter
 * (single book), or returns an empty list if no bookshelf chapters exist yet.
 */
suspend fun resolveContinueReadingWidgetBooks(
    database: Wenku8Database,
    assetRoots: List<File>,
    maxBooks: Int = MAX_WIDGET_BOOKS,
): List<ContinueReadingWidgetSnapshot.ActiveBook> {
    val limit = maxBooks.coerceIn(1, MAX_WIDGET_BOOKS)
    val recentRows = database.readingProgressDao().getRecentHistoryWithNovels(limit = limit)
        .filter { it.aid > 0 && it.cid > 0 }
    if (recentRows.isNotEmpty()) {
        return recentRows.map { recent ->
            val orderedCids = runCatching {
                database.tocDao().getOrderedChaptersWithVolume(recent.aid).map { it.cid }
            }.getOrDefault(emptyList())
            val wholeBookPermille = BookshelfRepository.computeWholeBookProgressPermille(
                intraChapterPermille = recent.progressPermille,
                currentCid = recent.cid,
                orderedChapterCids = orderedCids,
            )
            ContinueReadingWidgetSnapshot.ActiveBook(
                aid = recent.aid,
                novelTitle = recent.novelTitle.ifBlank { "AID #${recent.aid}" },
                vid = recent.vid,
                volumeTitle = recent.volumeTitle,
                cid = recent.cid,
                chapterTitle = recent.chapterTitle,
                paragraphIndex = recent.paragraphIndex,
                charOffset = recent.charOffset,
                progressPermille = wholeBookPermille,
                localCoverFile = findLocalNovelCoverFile(assetRoots, recent.aid),
            )
        }
    }

    val topShelfNovel = database.novelDao().getBookshelfNovelsSnapshot().firstOrNull()
    if (topShelfNovel != null) {
        val firstChapter = database.tocDao()
            .getOrderedChaptersWithVolume(topShelfNovel.aid)
            .firstOrNull()
        if (firstChapter != null) {
            return listOf(
                ContinueReadingWidgetSnapshot.ActiveBook(
                    aid = topShelfNovel.aid,
                    novelTitle = topShelfNovel.title.ifBlank { "AID #${topShelfNovel.aid}" },
                    vid = firstChapter.vid,
                    volumeTitle = firstChapter.volumeTitle,
                    cid = firstChapter.cid,
                    chapterTitle = firstChapter.chapterTitle,
                    paragraphIndex = 0,
                    charOffset = 0,
                    progressPermille = 0,
                    localCoverFile = findLocalNovelCoverFile(assetRoots, topShelfNovel.aid),
                ),
            )
        }
    }

    return emptyList()
}

/**
 * Single-book convenience resolver preserved for compatibility; delegates to
 * [resolveContinueReadingWidgetBooks].
 */
suspend fun resolveContinueReadingWidgetSnapshot(
    database: Wenku8Database,
    internalFilesDir: File,
): ContinueReadingWidgetSnapshot {
    return resolveContinueReadingWidgetBooks(
        database = database,
        assetRoots = listOf(internalFilesDir),
        maxBooks = 1,
    ).firstOrNull() ?: ContinueReadingWidgetSnapshot.Empty
}

internal fun findLocalNovelCoverFile(assetRoots: List<File>, aid: Int): File? {
    if (aid <= 0) return null
    for (root in assetRoots) {
        val primarySaveCover = File(root, "saves/imgs/$aid.jpg")
        if (primarySaveCover.isFile && primarySaveCover.length() > 0L) {
            return primarySaveCover
        }
        val legacyCacheCover = File(root, "imgs/$aid.jpg")
        if (legacyCacheCover.isFile && legacyCacheCover.length() > 0L) {
            return legacyCacheCover
        }
    }
    return null
}

internal fun findLocalNovelCoverFile(internalFilesDir: File, aid: Int): File? =
    findLocalNovelCoverFile(listOf(internalFilesDir), aid)

/**
 * Builds the [MainActivity] deep-link [Intent] triggered when the user taps a book or empty widget.
 */
fun buildWidgetLaunchIntent(
    context: Context,
    snapshot: ContinueReadingWidgetSnapshot,
): Intent {
    return Intent(context, MainActivity::class.java).apply {
        action = ContinueReadingAppWidgetProvider.ACTION_OPEN_FROM_WIDGET
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        if (snapshot is ContinueReadingWidgetSnapshot.ActiveBook) {
            // Distinct non-share URI prevents Android PendingIntent coalescing across multi-book
            // rows while staying strictly disjoint from `Wenku8DeepLinks` (`wenku8://book/<aid>`).
            data = Uri.parse("wenku8://widget-resume/${snapshot.aid}/${snapshot.cid}")
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_AID, snapshot.aid)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_NOVEL_TITLE, snapshot.novelTitle)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_VID, snapshot.vid)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_VOLUME_TITLE, snapshot.volumeTitle)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_CID, snapshot.cid)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_CHAPTER_TITLE, snapshot.chapterTitle)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_PARAGRAPH_INDEX, snapshot.paragraphIndex)
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_CHAR_OFFSET, snapshot.charOffset)
        } else {
            data = Uri.parse("wenku8://widget-bookshelf")
            putExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_OPEN_BOOKSHELF, true)
        }
    }
}

/**
 * Extracts a [ReaderLaunchRequest] from a widget deep-link [Intent], or `null` if the intent does
 * not carry a valid chapter anchor.
 */
fun parseWidgetReaderLaunchRequest(intent: Intent?): ReaderLaunchRequest? {
    if (intent == null) return null
    val aid = intent.getIntExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_AID, 0)
    val cid = intent.getIntExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_CID, 0)
    if (aid <= 0 || cid <= 0) return null
    return ReaderLaunchRequest(
        aid = aid,
        novelTitle = intent.getStringExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_NOVEL_TITLE)
            .orEmpty()
            .ifBlank { "AID #$aid" },
        vid = intent.getIntExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_VID, 0),
        volumeTitle = intent.getStringExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_VOLUME_TITLE)
            .orEmpty(),
        cid = cid,
        chapterTitle = intent.getStringExtra(ContinueReadingAppWidgetProvider.EXTRA_WIDGET_CHAPTER_TITLE)
            .orEmpty(),
        initialParagraphIndex = intent.getIntExtra(
            ContinueReadingAppWidgetProvider.EXTRA_WIDGET_PARAGRAPH_INDEX,
            0,
        ).coerceAtLeast(0),
        initialCharOffset = intent.getIntExtra(
            ContinueReadingAppWidgetProvider.EXTRA_WIDGET_CHAR_OFFSET,
            0,
        ).coerceAtLeast(0),
    )
}

/**
 * Builds a responsive [RemoteViews] for a specific widget instance's `(widthDp, heightDp)` and
 * list of up to 4 recent continue-reading books.
 */
fun buildContinueReadingRemoteViews(
    context: Context,
    books: List<ContinueReadingWidgetSnapshot.ActiveBook>,
    widthDp: Int = DEFAULT_WIDGET_WIDTH_DP,
    heightDp: Int = DEFAULT_WIDGET_HEIGHT_DP,
    coilDiskCache: DiskCache? = null,
): RemoteViews {
    val spec = resolveWidgetRenderSpec(
        widthDp = widthDp,
        heightDp = heightDp,
        availableBookCount = books.size,
    )
    return when (spec.mode) {
        ContinueReadingWidgetLayoutMode.MULTI_BOOK -> buildMultiBookRemoteViews(
            context = context,
            books = books.take(spec.maxBooks),
            spec = spec,
            coilDiskCache = coilDiskCache,
        )

        ContinueReadingWidgetLayoutMode.COMPACT_2X1,
        ContinueReadingWidgetLayoutMode.WIDE_1_ROW,
        ContinueReadingWidgetLayoutMode.SINGLE_HERO_NARROW,
        ContinueReadingWidgetLayoutMode.SINGLE_HERO_WIDE,
        -> buildSingleBookRemoteViews(
            context = context,
            snapshot = books.firstOrNull() ?: ContinueReadingWidgetSnapshot.Empty,
            spec = spec,
            coilDiskCache = coilDiskCache,
        )
    }
}

/**
 * Single-book convenience overload preserved for backward compatibility and Robolectric testing.
 */
fun buildContinueReadingRemoteViews(
    context: Context,
    snapshot: ContinueReadingWidgetSnapshot,
): RemoteViews {
    val books = when (snapshot) {
        is ContinueReadingWidgetSnapshot.ActiveBook -> listOf(snapshot)
        ContinueReadingWidgetSnapshot.Empty -> emptyList()
    }
    return buildContinueReadingRemoteViews(
        context = context,
        books = books,
        widthDp = DEFAULT_WIDGET_WIDTH_DP,
        heightDp = DEFAULT_WIDGET_HEIGHT_DP,
    )
}

private fun buildWidgetPendingIntent(
    context: Context,
    snapshot: ContinueReadingWidgetSnapshot,
): PendingIntent {
    val launchIntent = buildWidgetLaunchIntent(context, snapshot)
    val requestCode = when (snapshot) {
        is ContinueReadingWidgetSnapshot.ActiveBook -> snapshot.aid
        ContinueReadingWidgetSnapshot.Empty -> 0
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        launchIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun buildSingleBookRemoteViews(
    context: Context,
    snapshot: ContinueReadingWidgetSnapshot,
    spec: WidgetRenderSpec,
    coilDiskCache: DiskCache?,
): RemoteViews {
    val layoutRes = when (spec.mode) {
        ContinueReadingWidgetLayoutMode.COMPACT_2X1 -> R.layout.widget_continue_reading_compact
        ContinueReadingWidgetLayoutMode.WIDE_1_ROW -> R.layout.widget_continue_reading
        ContinueReadingWidgetLayoutMode.SINGLE_HERO_NARROW -> R.layout.widget_continue_reading_hero_narrow
        ContinueReadingWidgetLayoutMode.SINGLE_HERO_WIDE -> R.layout.widget_continue_reading_hero_wide
        ContinueReadingWidgetLayoutMode.MULTI_BOOK -> R.layout.widget_continue_reading
    }
    val views = RemoteViews(context.packageName, layoutRes)
    val pendingIntent = buildWidgetPendingIntent(context, snapshot)
    views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)

    val hasCtaButton = spec.mode != ContinueReadingWidgetLayoutMode.COMPACT_2X1
    if (hasCtaButton) {
        views.setOnClickPendingIntent(R.id.widget_cta_button, pendingIntent)
        val ctaVisibility = if (spec.mode == ContinueReadingWidgetLayoutMode.WIDE_1_ROW && !spec.showWideRowCta) {
            View.GONE
        } else {
            View.VISIBLE
        }
        views.setViewVisibility(R.id.widget_cta_button, ctaVisibility)
    }

    // Dynamically adjust cover width on API 31+ to keep exact 0.71:1 light-novel aspect ratio
    // across arbitrary launcher cell heights with zero top/bottom dead bands.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val coverWidthDp = computeDynamicSingleCoverWidthDp(spec)
        runCatching {
            views.setViewLayoutWidth(
                R.id.widget_cover_image,
                coverWidthDp,
                TypedValue.COMPLEX_UNIT_DIP,
            )
        }
    }

    val isHero = spec.mode == ContinueReadingWidgetLayoutMode.SINGLE_HERO_WIDE ||
        spec.mode == ContinueReadingWidgetLayoutMode.SINGLE_HERO_NARROW
    val targetBitmapW = if (isHero) 160 else 112
    val targetBitmapH = if (isHero) 226 else 158
    val bitmapCornerRadiusPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        0f // API 31+ hardware clipToOutline handles corner clipping at exact View bounds
    } else {
        if (isHero) 18f else 14f
    }

    when (snapshot) {
        is ContinueReadingWidgetSnapshot.ActiveBook -> {
            views.setTextViewText(R.id.widget_novel_title, snapshot.novelTitle)
            val subtitle = if (spec.mode == ContinueReadingWidgetLayoutMode.COMPACT_2X1) {
                snapshot.formattedChapterTitleOnly
            } else {
                snapshot.formattedVolumeAndChapter
            }
            views.setTextViewText(R.id.widget_chapter_subtitle, subtitle)
            views.setViewVisibility(R.id.widget_progress_row, View.VISIBLE)
            views.setProgressBar(
                R.id.widget_progress_bar,
                1000,
                snapshot.progressPermille.coerceIn(0, 1000),
                false,
            )
            views.setTextViewText(R.id.widget_progress_percent, snapshot.progressPercentLabel)
            if (hasCtaButton) {
                views.setTextViewText(
                    R.id.widget_cta_button,
                    context.getString(R.string.widget_continue_action_resume),
                )
            }
            val coverBitmap = decodeWidgetCoverBitmap(
                localCoverFile = snapshot.localCoverFile,
                aid = snapshot.aid,
                targetW = targetBitmapW,
                targetH = targetBitmapH,
                cornerRadiusPx = bitmapCornerRadiusPx,
                coilDiskCache = coilDiskCache,
            )
            if (coverBitmap != null) {
                views.setImageViewBitmap(R.id.widget_cover_image, coverBitmap)
            } else {
                views.setImageViewResource(R.id.widget_cover_image, R.drawable.ic_launcher)
            }
        }

        ContinueReadingWidgetSnapshot.Empty -> {
            views.setTextViewText(
                R.id.widget_novel_title,
                context.getString(R.string.widget_continue_empty_title),
            )
            views.setTextViewText(
                R.id.widget_chapter_subtitle,
                context.getString(R.string.widget_continue_empty_subtitle),
            )
            views.setViewVisibility(R.id.widget_progress_row, View.GONE)
            if (hasCtaButton) {
                views.setTextViewText(
                    R.id.widget_cta_button,
                    context.getString(R.string.widget_continue_action_open_shelf),
                )
            }
            views.setImageViewResource(R.id.widget_cover_image, R.drawable.ic_launcher)
        }
    }
    return views
}

private fun buildMultiBookRemoteViews(
    context: Context,
    books: List<ContinueReadingWidgetSnapshot.ActiveBook>,
    spec: WidgetRenderSpec,
    coilDiskCache: DiskCache?,
): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_continue_reading_multi)
    val openShelfPendingIntent = buildWidgetPendingIntent(context, ContinueReadingWidgetSnapshot.Empty)
    views.setOnClickPendingIntent(R.id.widget_root, openShelfPendingIntent)

    if (spec.showMultiHeader) {
        views.setViewVisibility(R.id.widget_multi_header, View.VISIBLE)
        views.setOnClickPendingIntent(R.id.widget_multi_header_shelf_action, openShelfPendingIntent)
    } else {
        views.setViewVisibility(R.id.widget_multi_header, View.GONE)
    }

    val visibleCount = books.size.coerceIn(0, MULTI_BOOK_SLOTS.size)
    val isNarrowMulti = spec.widthDp < WIDE_THRESHOLD_DP
    val dynamicCoverWidthDp = computeDynamicMultiRowCoverWidthDp(
        spec = spec,
        visibleRowCount = visibleCount.coerceAtLeast(1),
    )
    val bitmapCornerRadiusPx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) 0f else 12f

    for (index in MULTI_BOOK_SLOTS.indices) {
        val slot = MULTI_BOOK_SLOTS[index]
        val book = books.getOrNull(index)
        if (book == null) {
            views.setViewVisibility(slot.rowId, View.GONE)
            slot.dividerId?.let { views.setViewVisibility(it, View.GONE) }
            continue
        }

        views.setViewVisibility(slot.rowId, View.VISIBLE)
        slot.dividerId?.let { views.setViewVisibility(it, View.VISIBLE) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                views.setViewLayoutWidth(
                    slot.coverId,
                    dynamicCoverWidthDp,
                    TypedValue.COMPLEX_UNIT_DIP,
                )
            }
        }

        val bookIntent = buildWidgetPendingIntent(context, book)
        views.setOnClickPendingIntent(slot.rowId, bookIntent)
        views.setTextViewText(slot.titleId, book.novelTitle)
        val subtitle = if (isNarrowMulti) {
            book.formattedChapterTitleOnly
        } else {
            book.formattedVolumeAndChapter
        }
        views.setTextViewText(slot.subtitleId, subtitle)
        views.setProgressBar(
            slot.progressId,
            1000,
            book.progressPermille.coerceIn(0, 1000),
            false,
        )
        views.setTextViewText(slot.percentId, book.progressPercentLabel)

        val coverBitmap = decodeWidgetCoverBitmap(
            localCoverFile = book.localCoverFile,
            aid = book.aid,
            targetW = 96,
            targetH = 136,
            cornerRadiusPx = bitmapCornerRadiusPx,
            coilDiskCache = coilDiskCache,
        )
        if (coverBitmap != null) {
            views.setImageViewBitmap(slot.coverId, coverBitmap)
        } else {
            views.setImageViewResource(slot.coverId, R.drawable.ic_launcher)
        }
    }

    return views
}

internal fun computeDynamicSingleCoverWidthDp(spec: WidgetRenderSpec): Float {
    return when (spec.mode) {
        ContinueReadingWidgetLayoutMode.COMPACT_2X1 -> {
            val innerH = (spec.heightDp - 12).coerceIn(40, 108)
            (innerH * BOOK_COVER_ASPECT_RATIO).coerceIn(36f, (spec.widthDp * 0.34f).coerceAtLeast(36f))
        }

        ContinueReadingWidgetLayoutMode.WIDE_1_ROW -> {
            val innerH = (spec.heightDp - 16).coerceIn(44, 104)
            (innerH * BOOK_COVER_ASPECT_RATIO).coerceIn(44f, 76f)
        }

        ContinueReadingWidgetLayoutMode.SINGLE_HERO_WIDE -> {
            val innerH = (spec.heightDp - 24).coerceIn(96, 260)
            (innerH * BOOK_COVER_ASPECT_RATIO).coerceIn(72f, (spec.widthDp * 0.42f).coerceAtLeast(72f))
        }

        ContinueReadingWidgetLayoutMode.SINGLE_HERO_NARROW -> {
            val topH = (spec.heightDp - 96).coerceIn(56, 180)
            (topH * BOOK_COVER_ASPECT_RATIO).coerceIn(44f, (spec.widthDp * 0.44f).coerceAtLeast(44f))
        }

        ContinueReadingWidgetLayoutMode.MULTI_BOOK -> 44f
    }
}

internal fun computeDynamicMultiRowCoverWidthDp(
    spec: WidgetRenderSpec,
    visibleRowCount: Int,
): Float {
    val rows = visibleRowCount.coerceIn(1, MAX_WIDGET_BOOKS)
    val headerReserve = if (spec.showMultiHeader) 22 else 0
    val dividerReserve = (rows - 1) * 5
    val rowInnerH = ((spec.heightDp - 14 - headerReserve - dividerReserve) / rows - 6).coerceIn(36, 120)
    val maxWidth = if (spec.widthDp < WIDE_THRESHOLD_DP) 48f else 68f
    return (rowInnerH * BOOK_COVER_ASPECT_RATIO).coerceIn(32f, maxWidth)
}

/**
 * Decodes and center-crops a local cover file (falling back to Coil 3's offline [DiskCache] using
 * [WenkuImageRequests.canonicalCoverCacheKey]) into a compact `targetW × targetH` `ARGB_8888`
 * [Bitmap] with optional anti-aliased rounded corners, staying strictly under Android's `1 MB`
 * Binder `RemoteViews` transaction limit.
 */
internal fun decodeWidgetCoverBitmap(
    localCoverFile: File?,
    aid: Int,
    targetW: Int,
    targetH: Int,
    cornerRadiusPx: Float = 0f,
    coilDiskCache: DiskCache? = null,
): Bitmap? {
    if (localCoverFile != null && localCoverFile.isFile && localCoverFile.length() > 0L) {
        decodeAndCropCoverFile(localCoverFile, targetW, targetH, cornerRadiusPx)?.let { return it }
    }
    if (coilDiskCache != null && aid > 0) {
        return runCatching {
            val cacheKey = WenkuImageRequests.canonicalCoverCacheKey(aid)
            coilDiskCache.openSnapshot(cacheKey)?.use { snapshot ->
                decodeAndCropCoverFile(snapshot.data.toFile(), targetW, targetH, cornerRadiusPx)
            }
        }.getOrNull()
    }
    return null
}

private fun decodeAndCropCoverFile(
    file: File,
    targetW: Int,
    targetH: Int,
    cornerRadiusPx: Float,
): Bitmap? {
    if (targetW <= 0 || targetH <= 0 || !file.isFile || file.length() <= 0L) return null
    return runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        var sampleSize = 1
        while ((boundsOpts.outWidth / (sampleSize * 2)) >= targetW &&
            (boundsOpts.outHeight / (sampleSize * 2)) >= targetH
        ) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = max(1, sampleSize)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return null
        try {
            val outBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(outBitmap)
            val scale = max(
                targetW.toFloat() / decoded.width.toFloat(),
                targetH.toFloat() / decoded.height.toFloat(),
            )
            val dx = (targetW - decoded.width * scale) * 0.5f
            val dy = (targetH - decoded.height * scale) * 0.5f
            val shaderMatrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                shader = BitmapShader(decoded, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(shaderMatrix)
                }
            }
            val rect = RectF(0f, 0f, targetW.toFloat(), targetH.toFloat())
            if (cornerRadiusPx > 0f) {
                canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, paint)
            } else {
                canvas.drawRect(rect, paint)
            }
            outBitmap
        } finally {
            decoded.recycle()
        }
    }.getOrNull()
}

private fun buildRemoteViewsForWidgetOptions(
    context: Context,
    books: List<ContinueReadingWidgetSnapshot.ActiveBook>,
    options: Bundle?,
    coilDiskCache: DiskCache?,
): RemoteViews {
    // On Android 12+ (API 31+), inspect OPTION_APPWIDGET_SIZES (typically 1-2 entries for
    // portrait & landscape) and emit RemoteViews(Map) only when they map to distinct buckets
    // so live orientation/resize transitions are instant while keeping Binder size <= ~416 KB.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && options != null) {
        val sizes = runCatching {
            BundleCompat.getParcelableArrayList(
                options,
                AppWidgetManager.OPTION_APPWIDGET_SIZES,
                SizeF::class.java,
            )
        }.getOrNull().orEmpty().filter { it.width > 0f && it.height > 0f }

        if (sizes.isNotEmpty()) {
            val distinctBuckets = LinkedHashMap<String, Pair<SizeF, WidgetRenderSpec>>()
            for (size in sizes) {
                val spec = resolveWidgetRenderSpec(
                    widthDp = size.width.roundToInt(),
                    heightDp = size.height.roundToInt(),
                    availableBookCount = books.size,
                )
                val bucketKey = "${spec.mode}:${spec.maxBooks}:${spec.showMultiHeader}:${spec.showWideRowCta}"
                distinctBuckets.putIfAbsent(bucketKey, size to spec)
            }
            if (distinctBuckets.size >= 2) {
                val mapped = LinkedHashMap<SizeF, RemoteViews>(2)
                for ((size, spec) in distinctBuckets.values.take(2)) {
                    mapped[size] = buildContinueReadingRemoteViews(
                        context = context,
                        books = books,
                        widthDp = spec.widthDp,
                        heightDp = spec.heightDp,
                        coilDiskCache = coilDiskCache,
                    )
                }
                return RemoteViews(mapped)
            }
            val primarySize = sizes.first()
            return buildContinueReadingRemoteViews(
                context = context,
                books = books,
                widthDp = primarySize.width.roundToInt(),
                heightDp = primarySize.height.roundToInt(),
                coilDiskCache = coilDiskCache,
            )
        }
    }

    val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val (widthDp, heightDp) = extractWidgetDimensionsDp(options, isLandscape = isLandscape)
    return buildContinueReadingRemoteViews(
        context = context,
        books = books,
        widthDp = widthDp,
        heightDp = heightDp,
        coilDiskCache = coilDiskCache,
    )
}

internal const val WIDGET_UPDATE_TIMEOUT_MS: Long = 8_000L

/**
 * Executes asynchronous `BroadcastReceiver.goAsync()` work safely inside Android's 10-second
 * broadcast window (`#280`):
 * - Bounds suspend work via [withTimeoutOrNull] at [timeoutMs] (default 8 s).
 * - Arms a parallel deadline watchdog so [onFinish] still fires at [timeoutMs] even if a blocking
 *   SQLite / Bitmap / Binder call is stalled in kernel I/O under Doze.
 * - Guarantees [onFinish] executes at most once via [AtomicBoolean] and swallows
 *   `IllegalStateException: Broadcast already finished` if Android already timed out the broadcast.
 * - Catches transient background DB/IPC errors cleanly so a widget refresh never crashes the app.
 */
internal fun runBoundedAsyncBroadcast(
    scope: CoroutineScope,
    timeoutMs: Long = WIDGET_UPDATE_TIMEOUT_MS,
    onFinish: () -> Unit,
    work: suspend () -> Unit,
): Job {
    val finished = AtomicBoolean(false)
    fun finishOnceSafely() {
        if (finished.compareAndSet(false, true)) {
            runCatching { onFinish() }
        }
    }
    val watchdogJob = scope.launch {
        delay(timeoutMs)
        finishOnceSafely()
    }
    return scope.launch {
        try {
            withTimeoutOrNull(timeoutMs) {
                work()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Best-effort background widget refresh; never crash host process on transient DB/IPC errors.
        } finally {
            watchdogJob.cancel()
            finishOnceSafely()
        }
    }
}

/**
 * Official Android Home-Screen Widget (`2×1` minimum, `4×1` default, resizable up to `4×4+`)
 * displaying 1–4 recently read light novels with rounded full-height covers, whole-book reading
 * progress bars, and 1-tap deep-links into `UnifiedReaderScreen`.
 */
class ContinueReadingAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        if (appWidgetIds.isEmpty()) return
        val appContext = context.applicationContext
        val application = appContext as? Wenku8V2Application ?: return
        val pendingResult: PendingResult? = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        runBoundedAsyncBroadcast(
            scope = scope,
            timeoutMs = WIDGET_UPDATE_TIMEOUT_MS,
            onFinish = { pendingResult?.finish() },
        ) {
            val books = resolveContinueReadingWidgetBooks(
                database = application.appContainer.database,
                assetRoots = application.appContainer.resolveLocalAssetRoots(),
                maxBooks = MAX_WIDGET_BOOKS,
            )
            val diskCache = runCatching { SingletonImageLoader.get(appContext).diskCache }.getOrNull()
            for (widgetId in appWidgetIds) {
                runCatching {
                    val options = runCatching { appWidgetManager.getAppWidgetOptions(widgetId) }.getOrNull()
                    val views = buildRemoteViewsForWidgetOptions(
                        context = appContext,
                        books = books,
                        options = options,
                        coilDiskCache = diskCache,
                    )
                    appWidgetManager.updateAppWidget(widgetId, views)
                }
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val appContext = context.applicationContext
        val application = appContext as? Wenku8V2Application ?: return
        val pendingResult: PendingResult? = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        runBoundedAsyncBroadcast(
            scope = scope,
            timeoutMs = WIDGET_UPDATE_TIMEOUT_MS,
            onFinish = { pendingResult?.finish() },
        ) {
            val books = resolveContinueReadingWidgetBooks(
                database = application.appContainer.database,
                assetRoots = application.appContainer.resolveLocalAssetRoots(),
                maxBooks = MAX_WIDGET_BOOKS,
            )
            val diskCache = runCatching { SingletonImageLoader.get(appContext).diskCache }.getOrNull()
            val views = buildRemoteViewsForWidgetOptions(
                context = appContext,
                books = books,
                options = newOptions,
                coilDiskCache = diskCache,
            )
            runCatching { appWidgetManager.updateAppWidget(appWidgetId, views) }
        }
    }

    companion object {
        const val ACTION_OPEN_FROM_WIDGET = "org.mewx.wenku8.action.OPEN_FROM_WIDGET"
        const val EXTRA_WIDGET_OPEN_BOOKSHELF = "widget_open_bookshelf"
        const val EXTRA_WIDGET_AID = "widget_aid"
        const val EXTRA_WIDGET_NOVEL_TITLE = "widget_novel_title"
        const val EXTRA_WIDGET_VID = "widget_vid"
        const val EXTRA_WIDGET_VOLUME_TITLE = "widget_volume_title"
        const val EXTRA_WIDGET_CID = "widget_cid"
        const val EXTRA_WIDGET_CHAPTER_TITLE = "widget_chapter_title"
        const val EXTRA_WIDGET_PARAGRAPH_INDEX = "widget_paragraph_index"
        const val EXTRA_WIDGET_CHAR_OFFSET = "widget_char_offset"
    }
}

/**
 * Helper triggered whenever reading progress is saved so placed home-screen widgets reflect the
 * latest book list, chapter & percentage immediately without waiting for `updatePeriodMillis`.
 */
object ContinueReadingWidgetUpdater {

    fun requestUpdate(context: Context) {
        val appContext = context.applicationContext
        val manager = runCatching { AppWidgetManager.getInstance(appContext) }.getOrNull() ?: return
        val component = ComponentName(appContext, ContinueReadingAppWidgetProvider::class.java)
        val widgetIds = runCatching { manager.getAppWidgetIds(component) }.getOrNull() ?: return
        if (widgetIds.isEmpty()) return

        val application = appContext as? Wenku8V2Application
        if (application != null) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching {
                    val books = resolveContinueReadingWidgetBooks(
                        database = application.appContainer.database,
                        assetRoots = application.appContainer.resolveLocalAssetRoots(),
                        maxBooks = MAX_WIDGET_BOOKS,
                    )
                    val diskCache = runCatching { SingletonImageLoader.get(appContext).diskCache }.getOrNull()
                    for (id in widgetIds) {
                        runCatching {
                            val options = runCatching { manager.getAppWidgetOptions(id) }.getOrNull()
                            val views = buildRemoteViewsForWidgetOptions(
                                context = appContext,
                                books = books,
                                options = options,
                                coilDiskCache = diskCache,
                            )
                            manager.updateAppWidget(id, views)
                        }
                    }
                }
            }
        } else {
            val updateIntent = Intent(appContext, ContinueReadingAppWidgetProvider::class.java).apply {
                action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, widgetIds)
            }
            runCatching { appContext.sendBroadcast(updateIntent) }
        }
    }
}
