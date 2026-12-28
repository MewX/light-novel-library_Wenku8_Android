package org.mewx.wenku8.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButtonLayout
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.BitmapImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.R
import org.mewx.wenku8.data.download.NovelDownloadMode
import org.mewx.wenku8.data.download.NovelDownloadProgress
import org.mewx.wenku8.data.download.NovelDownloadRepository
import org.mewx.wenku8.data.download.NovelDownloadRequest
import org.mewx.wenku8.data.download.NovelDownloadRunState
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.media.WenkuCoverAsyncImage
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.data.repository.ChapterRowModel
import org.mewx.wenku8.data.repository.NovelDetailRefreshOutcome
import org.mewx.wenku8.data.repository.NovelDetailRepository
import org.mewx.wenku8.data.repository.NovelDetailSnapshot
import org.mewx.wenku8.data.repository.VolumeAccordionModel
import org.mewx.wenku8.domain.model.DiscoveryNovelCardItem
import org.mewx.wenku8.ui.bookshelf.Bookshelf3dGeometry
import org.mewx.wenku8.ui.bookshelf.bookshelf3dCoverPerspectiveMorph
import org.mewx.wenku8.ui.components.ActionTooltipBox
import org.mewx.wenku8.ui.components.TooltipIconButton
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.components.animateScrollToItemSafely
import org.mewx.wenku8.ui.discovery.bookStatusLeadingIcon
import org.mewx.wenku8.ui.discovery.formatBookStatusLabel
import org.mewx.wenku8.ui.profile.formatByteSize
import org.mewx.wenku8.ui.profile.openSafeBrowserUrl
import org.mewx.wenku8.ui.reader.ArtbookLightboxOverlay
import org.mewx.wenku8.ui.reader.ArtbookSourceAnchor
import org.mewx.wenku8.ui.reader.captureArtbookSourceAnchorFromCoordinates
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.LocalWenku8SharedTransition
import org.mewx.wenku8.ui.theme.Wenku8ColorSchemes
import org.mewx.wenku8.ui.theme.Wenku8SharedElementKeys
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import org.mewx.wenku8.ui.theme.expressiveSharedFloatSpec
import org.mewx.wenku8.ui.theme.wenku8SharedNovelCover
import org.mewx.wenku8.ui.theme.wenku8SharedNovelTitle
import java.io.File
import java.util.Locale

object NovelDetailTestTags {
    const val SCREEN_ROOT = "novel_detail_screen_root"
    const val BACK_BUTTON = "novel_detail_back_button"
    const val SHARE_BUTTON = "novel_detail_share_button"
    const val REFRESH_BUTTON = "novel_detail_refresh_button"
    const val OPEN_WEB_BUTTON = "novel_detail_open_web_button"
    const val COVER_IMAGE_TRIGGER = "novel_detail_cover_image_trigger"
    const val NOVEL_TITLE_TEXT = "novel_detail_title_text"
    const val BOOK_STATUS_BADGE = "novel_detail_book_status_badge"
    const val TITLE_DIALOG = "novel_detail_title_dialog"
    const val TITLE_DIALOG_COPY_BUTTON = "novel_detail_title_dialog_copy"
    const val AUTHOR_TRIGGER = "novel_detail_author_trigger"
    const val TAG_CHIP_PREFIX = "novel_detail_tag_"
    const val READ_LEADING_BUTTON = "novel_detail_read_leading_button"
    const val READ_TRAILING_BUTTON = "novel_detail_read_trailing_button"
    const val MENU_READ_BEGINNING = "novel_detail_menu_read_beginning"
    const val MENU_READ_LATEST = "novel_detail_menu_read_latest"
    const val MENU_READ_TTS = "novel_detail_menu_read_tts"
    const val SHELF_TOGGLE_BUTTON = "novel_detail_shelf_toggle_button"
    const val DOWNLOAD_OPEN_BUTTON = "novel_detail_download_open_button"
    const val REVIEWS_OPEN_BUTTON = "novel_detail_reviews_open_button"
    const val SYNOPSIS_TOGGLE_BUTTON = "novel_detail_synopsis_toggle_button"
    const val OFFLINE_PRESERVED_BANNER = "novel_detail_offline_preserved_banner"
    const val ACTIVE_DOWNLOAD_BANNER = "novel_detail_active_download_banner"
    const val CANCEL_DOWNLOAD_BUTTON = "novel_detail_cancel_download_button"
    const val SERVER_SUPPORT_AD_CARD = "novel_detail_server_support_ad_card"
    const val SERVER_SUPPORT_AD_SLOT = "novel_detail_server_support_ad_slot"
    const val TOC_SEARCH_TOGGLE = "novel_detail_toc_search_toggle"
    const val TOC_SEARCH_INPUT = "novel_detail_toc_search_input"
    const val TOC_ORDER_TOGGLE = "novel_detail_toc_order_toggle"
    const val TOC_LOCATE_LAST_READ_CHIP = "novel_detail_toc_locate_last_read"
    const val VOLUME_CARD_PREFIX = "novel_detail_volume_card_"
    const val VOLUME_HEADER_PREFIX = "novel_detail_volume_header_"
    const val VOLUME_LAST_READ_BADGE_PREFIX = "novel_detail_volume_last_read_badge_"
    const val VOLUME_MENU_BUTTON_PREFIX = "novel_detail_volume_menu_"
    const val VOLUME_MENU_CLEAR_CACHE = "novel_detail_volume_menu_clear_cache"
    const val VOLUME_MENU_REDOWNLOAD = "novel_detail_volume_menu_redownload"
    const val VOLUME_ILLUS_CHIP_PREFIX = "novel_detail_volume_illus_chip_"
    const val CHAPTER_ROW_PREFIX = "novel_detail_chapter_row_"
    const val CHAPTER_READING_BADGE_PREFIX = "novel_detail_chapter_reading_badge_"
    const val CHAPTER_READING_PROGRESS_BAR_PREFIX = "novel_detail_chapter_reading_progress_"
    const val CHAPTER_CACHED_BADGE_PREFIX = "novel_detail_chapter_cached_badge_"
    const val CLEAR_CACHE_CONFIRM_DIALOG = "novel_detail_clear_cache_confirm_dialog"
    const val CLEAR_CACHE_CONFIRM_BUTTON = "novel_detail_clear_cache_confirm_button"
    const val DOWNLOADER_SHEET = "novel_detail_downloader_sheet"
    const val DOWNLOAD_MODE_PREFIX = "novel_detail_download_mode_"
    const val DOWNLOAD_VOLUME_CHECK_PREFIX = "novel_detail_download_vol_"
    const val DOWNLOAD_OVERWRITE_SWITCH = "novel_detail_download_overwrite_switch"
    const val DOWNLOAD_START_BUTTON = "novel_detail_download_start_button"
}

data class ReaderLaunchRequest(
    val aid: Int,
    val vid: Int,
    val cid: Int,
    val novelTitle: String,
    val volumeTitle: String,
    val chapterTitle: String,
    val startWithTts: Boolean = false,
    val initialParagraphIndex: Int = -1,
    val initialCharOffset: Int = 0,
    val preserveReadingProgress: Boolean = false,
)

/**
 * Full Material 3 Expressive (`M3e`) `NovelDetailScreen` (`05-screen-by-screen-ui-specifications.md` §Screen 5).
 *
 * Inherits the active global [MaterialTheme] palette consistently across every theme mode
 * (including `Wenku8ThemeMode.SYSTEM` Material You dynamic colors and `LocalEinkMode`),
 * separates the primary reading `SplitButtonLayout` from the 3 secondary actions (`已在书架 / 加入书架`,
 * `离线缓存`, `书评`), embeds the single Zero-CLS `ServerSupportBannerAd` between Synopsis and Volume
 * Accordions, and surfaces 1-tap `🖼 插图章节` chips on collapsed volume rows.
 */
@OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun NovelDetailScreen(
    aid: Int,
    novelDetailRepository: NovelDetailRepository,
    bookshelfRepository: BookshelfRepository,
    novelDownloadRepository: NovelDownloadRepository,
    appLanguage: Wenku8API.AppLanguage,
    seedDiscoveryItem: DiscoveryNovelCardItem? = null,
    sharedTransitionOrigin: String = Wenku8SharedElementKeys.NOVEL_DEFAULT_ORIGIN,
    showBackButton: Boolean = true,
    onNavigateBack: () -> Unit = {},
    onOpenReader: (ReaderLaunchRequest) -> Unit = {},
    onOpenReviews: (aid: Int, novelTitle: String) -> Unit = { _, _ -> },
    onAuthorClicked: (String) -> Unit = {},
    onTagClicked: (String) -> Unit = {},
    onOpenNetworkDiagnostics: (() -> Unit)? = null,
    onOpenExternalUrl: ((String) -> Unit)? = null,
    onOpenCoverLightbox: ((title: String, coverUrl: String) -> Unit)? = null,
    onOpenCoverLightboxWithAnchor: (
        (
            title: String,
            coverUrl: String,
            anchor: ArtbookSourceAnchor?,
            liveAnchorProvider: () -> ArtbookSourceAnchor?,
        ) -> Unit
    )? = null,
    isExternalCoverLightboxHidingArtwork: Boolean = false,
    coverLightboxImageFileResolver: (suspend (String) -> File?)? = null,
    bannerPlacement: InlineBannerPlacement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
    bannerRequestNonce: Int = 0,
    isNetworkAvailableForAdOverride: Boolean? = null,
    isGmsAvailableForAdOverride: Boolean? = null,
    canRequestAdsForAdOverride: Boolean? = null,
    enableLiveAdViewInflation: Boolean = true,
    modifier: Modifier = Modifier,
) {
    if (showBackButton) {
        BackHandler(onBack = onNavigateBack)
    }

    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val isEinkMode = LocalEinkMode.current

    val initialCoverUrl = remember(aid, seedDiscoveryItem, novelDetailRepository) {
        seedDiscoveryItem?.coverUrl?.takeIf { it.isNotBlank() }
            ?: novelDetailRepository.resolveCoverUrl(aid)
    }
    val initialSnapshot = remember(aid, seedDiscoveryItem, initialCoverUrl, novelDetailRepository) {
        novelDetailRepository.peekCachedSnapshot(aid) ?: NovelDetailSnapshot(
            aid = aid,
            novel = seedDiscoveryItem?.let {
                NovelEntity(
                    aid = it.aid,
                    title = it.title,
                    author = it.author,
                    bookStatus = it.bookStatus,
                    lastUpdate = it.lastUpdate,
                    tagsCsv = it.tags.joinToString(" "),
                    introShort = it.introShort,
                )
            },
            coverUrl = initialCoverUrl,
            volumes = emptyList(),
            readingProgress = null,
            totalCachedChapters = 0,
            totalChapters = 0,
            tags = seedDiscoveryItem?.tags.orEmpty(),
        )
    }
    val detailFlow = remember(aid, novelDetailRepository) {
        novelDetailRepository.observeNovelDetail(aid)
    }
    val snapshot by detailFlow.collectAsStateWithLifecycle(
        initialValue = initialSnapshot,
    )

    val activeDownloadsMap by novelDownloadRepository.activeDownloadsFlow.collectAsStateWithLifecycle()
    val currentDownloadProgress = activeDownloadsMap[aid]

    var isRefreshing by rememberSaveable(aid) { mutableStateOf(false) }
    var isManualRefreshInFlight by rememberSaveable(aid) { mutableStateOf(false) }
    var showDebouncedAutoRefreshBar by remember(aid) { mutableStateOf(false) }
    var showOfflinePreservedBanner by rememberSaveable(aid) { mutableStateOf(false) }
    var showFullTitleDialog by rememberSaveable(aid) { mutableStateOf(false) }
    var showReadDropdownMenu by remember { mutableStateOf(false) }
    var isSynopsisExpanded by rememberSaveable(aid) { mutableStateOf(false) }
    var isChapterFilterVisible by rememberSaveable(aid) { mutableStateOf(false) }
    var chapterFilterQuery by rememberSaveable(aid) { mutableStateOf("") }
    var isReverseVolumeOrder by rememberSaveable(aid) { mutableStateOf(false) }
    var isDownloaderSheetOpen by rememberSaveable(aid) { mutableStateOf(false) }
    var locateReadingProgressNonce by remember(aid) { mutableStateOf(0) }
    val detailListState = rememberLazyListState()
    var showInlineCoverLightbox by rememberSaveable(aid) { mutableStateOf(false) }
    var inlineCoverLightboxAnchor by remember(aid) { mutableStateOf<ArtbookSourceAnchor?>(null) }
    var inlineCoverLiveAnchorProvider by remember(aid) { mutableStateOf<(() -> ArtbookSourceAnchor?)?>(null) }
    var isInlineCoverLightboxHidingArtwork by remember(aid) { mutableStateOf(false) }
    var pendingCacheClearTarget by remember(aid) { mutableStateOf<PendingDetailCacheClearTarget?>(null) }

    // Auto-expand either the volume containing reading progress or the first volume on the very
    // first frame `volumes` arrives so there is never a 1-frame collapsed-then-pop-open flash.
    var expandedVolumeIds by rememberSaveable(aid) { mutableStateOf<List<Int>>(emptyList()) }
    var initializedDefaultAccordion by rememberSaveable(aid) { mutableStateOf(false) }

    val defaultInitialExpandedVid = if (!initializedDefaultAccordion && snapshot.volumes.isNotEmpty()) {
        snapshot.readingProgress?.vid
            ?.takeIf { progressVid -> snapshot.volumes.any { it.vid == progressVid } }
            ?: snapshot.volumes.first().vid
    } else {
        null
    }
    val effectiveExpandedVolumeIds = if (defaultInitialExpandedVid != null) {
        listOf(defaultInitialExpandedVid)
    } else {
        expandedVolumeIds
    }

    LaunchedEffect(aid, defaultInitialExpandedVid) {
        if (defaultInitialExpandedVid != null && !initializedDefaultAccordion) {
            expandedVolumeIds = listOf(defaultInitialExpandedVid)
            initializedDefaultAccordion = true
        }
    }

    var loggedViewItemAid by rememberSaveable(aid) { mutableStateOf(0) }
    val resolvedAnalyticsTitle = snapshot.novel?.title?.takeIf { it.isNotBlank() }
        ?: seedDiscoveryItem?.title?.takeIf { it.isNotBlank() }
    LaunchedEffect(aid, resolvedAnalyticsTitle) {
        if (aid > 0 && loggedViewItemAid != aid && resolvedAnalyticsTitle != null) {
            loggedViewItemAid = aid
            org.mewx.wenku8.util.AnalyticsTracker.logViewNovel(
                aid = aid,
                title = resolvedAnalyticsTitle,
                from = sharedTransitionOrigin,
            )
        }
    }

    LaunchedEffect(isRefreshing, isManualRefreshInFlight, snapshot.volumes.isEmpty()) {
        if (!isRefreshing) {
            showDebouncedAutoRefreshBar = false
        } else if (isManualRefreshInFlight) {
            showDebouncedAutoRefreshBar = true
        } else if (snapshot.volumes.isEmpty()) {
            delay(220L)
            if (isRefreshing && snapshot.volumes.isEmpty()) {
                showDebouncedAutoRefreshBar = true
            }
        } else {
            showDebouncedAutoRefreshBar = false
        }
    }
    val showRefreshProgressBar = isRefreshing && (isManualRefreshInFlight || showDebouncedAutoRefreshBar)

    val runRefresh: (manual: Boolean) -> Unit = { manual ->
        coroutineScope.launch {
            isRefreshing = true
            if (manual) isManualRefreshInFlight = true
            try {
                when (
                    novelDetailRepository.refreshNovelDetail(
                        aid = aid,
                        appLanguage = appLanguage,
                        fallbackSeedItem = seedDiscoveryItem,
                        forceRefresh = manual,
                    )
                ) {
                    NovelDetailRefreshOutcome.Success,
                    NovelDetailRefreshOutcome.SkippedFreshCache,
                    -> {
                        showOfflinePreservedBanner = false
                    }
                    NovelDetailRefreshOutcome.OfflineOrCachedOnly -> {
                        novelDetailRepository.acknowledgeUnreadUpdateIfPresent(aid)
                        showOfflinePreservedBanner = true
                    }
                    NovelDetailRefreshOutcome.ApiNotConfigured,
                    is NovelDetailRefreshOutcome.Failed,
                    -> {
                        novelDetailRepository.acknowledgeUnreadUpdateIfPresent(aid)
                    }
                }
            } finally {
                isRefreshing = false
                isManualRefreshInFlight = false
            }
        }
    }

    val triggerRefresh: () -> Unit = { runRefresh(true) }

    LaunchedEffect(aid, appLanguage) {
        runRefresh(false)
    }

    val doneFormat = stringResource(R.string.download_done_snackbar_format)
    val partialFormat = stringResource(R.string.download_partial_snackbar_format)
    val partialImagesOnlyFormat = stringResource(R.string.download_partial_images_snackbar_format)
    val cancelledText = stringResource(R.string.download_cancelled_snackbar)
    val failedText = stringResource(R.string.download_failed_snackbar)
    val diagnosticsActionLabel = stringResource(R.string.action_network_diagnostics)

    LaunchedEffect(currentDownloadProgress?.state) {
        val dl = currentDownloadProgress ?: return@LaunchedEffect
        when (dl.state) {
            NovelDownloadRunState.SUCCEEDED -> {
                snackbarHostState.showSnackbar(
                    String.format(Locale.getDefault(), doneFormat, dl.completedChapters),
                )
                novelDownloadRepository.clearFinishedStatus(aid)
            }
            NovelDownloadRunState.PARTIAL_FAILURE -> {
                val msg = if (dl.failedChapters == 0 && dl.failedImages > 0) {
                    String.format(
                        Locale.getDefault(),
                        partialImagesOnlyFormat,
                        dl.completedChapters,
                        dl.failedImages,
                    )
                } else {
                    String.format(
                        Locale.getDefault(),
                        partialFormat,
                        dl.completedChapters,
                        dl.failedChapters,
                    )
                }
                snackbarHostState.showSnackbar(msg)
                novelDownloadRepository.clearFinishedStatus(aid)
            }
            NovelDownloadRunState.CANCELLED -> {
                snackbarHostState.showSnackbar(cancelledText)
                novelDownloadRepository.clearFinishedStatus(aid)
            }
            NovelDownloadRunState.FAILED -> {
                try {
                    val result = snackbarHostState.showSnackbar(
                        message = failedText,
                        actionLabel = if (onOpenNetworkDiagnostics != null) diagnosticsActionLabel else null,
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        onOpenNetworkDiagnostics?.invoke()
                    }
                } finally {
                    novelDownloadRepository.clearFinishedStatus(aid)
                }
            }
            NovelDownloadRunState.RUNNING -> Unit
        }
    }

    val displayTitle = snapshot.novel?.title?.ifBlank { null }
        ?: seedDiscoveryItem?.title?.ifBlank { null }
        ?: "AID #$aid"
    val displayAuthor = snapshot.novel?.author?.ifBlank { null }
        ?: seedDiscoveryItem?.author.orEmpty()
    val inBookshelf = snapshot.novel?.inBookshelf == true

    val invokeReaderTarget: (
        vid: Int,
        cid: Int,
        volumeTitle: String,
        chapterTitle: String,
        tts: Boolean,
        initialParagraphIndex: Int,
        initialCharOffset: Int,
    ) -> Unit = { vid, cid, volTitle, chapTitle, tts, initialParaIdx, initialCharOff ->
        val req = ReaderLaunchRequest(
            aid = aid,
            vid = vid,
            cid = cid,
            novelTitle = displayTitle,
            volumeTitle = volTitle,
            chapterTitle = chapTitle,
            startWithTts = tts,
            initialParagraphIndex = initialParaIdx,
            initialCharOffset = initialCharOff,
        )
        onOpenReader(req)
    }

    val filteredAndOrderedVolumes = remember(
        snapshot.volumes,
        chapterFilterQuery,
        isReverseVolumeOrder,
    ) {
        val baseOrdered = if (isReverseVolumeOrder) {
            snapshot.volumes.asReversed()
        } else {
            snapshot.volumes
        }
        val cleanFilter = chapterFilterQuery.trim()
        if (cleanFilter.isEmpty()) {
            baseOrdered
        } else {
            baseOrdered.mapNotNull { vol ->
                if (vol.volumeTitle.contains(cleanFilter, ignoreCase = true)) {
                    vol
                } else {
                    val matchedChapters = vol.chapters.filter {
                        it.chapterTitle.contains(cleanFilter, ignoreCase = true)
                    }
                    if (matchedChapters.isEmpty()) null else vol.copy(chapters = matchedChapters)
                }
            }
        }
    }

    val effectiveCoverUrl = snapshot.coverUrl.ifBlank { initialCoverUrl }

    Box(modifier = modifier.fillMaxSize()) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(NovelDetailTestTags.SCREEN_ROOT),
                contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.detail_top_bar_title_format, aid),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (showBackButton) {
                            val backLabel = stringResource(R.string.action_back)
                            TooltipIconButton(
                                tooltipText = backLabel,
                                onClick = onNavigateBack,
                                modifier = Modifier.testTag(NovelDetailTestTags.BACK_BUTTON),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = backLabel,
                                )
                            }
                        }
                    },
                    actions = {
                        val shareMessage = stringResource(
                            R.string.detail_share_text_format,
                            displayTitle,
                            displayAuthor.ifBlank { "-" },
                            aid,
                        )
                        val shareLabel = stringResource(R.string.detail_action_share)
                        TooltipIconButton(
                            tooltipText = shareLabel,
                            onClick = {
                                org.mewx.wenku8.util.AnalyticsTracker.logShareNovel(aid)
                                shareNovelExternally(context, shareMessage)
                            },
                            modifier = Modifier.testTag(NovelDetailTestTags.SHARE_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = shareLabel,
                            )
                        }
                        val refreshLabel = stringResource(R.string.detail_action_refresh)
                        TooltipIconButton(
                            tooltipText = refreshLabel,
                            onClick = triggerRefresh,
                            enabled = !isRefreshing,
                            modifier = Modifier.testTag(NovelDetailTestTags.REFRESH_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = refreshLabel,
                            )
                        }
                        val webBookUrl = remember(aid) { buildWenku8WebBookUrl(aid) }
                        if (webBookUrl != null) {
                            val openWebLabel = stringResource(R.string.detail_action_open_web)
                            TooltipIconButton(
                                tooltipText = openWebLabel,
                                onClick = {
                                    org.mewx.wenku8.util.AnalyticsTracker.logNovelWebOpen(
                                        aid = aid,
                                        source = "detail_top_bar",
                                    )
                                    if (onOpenExternalUrl != null) {
                                        onOpenExternalUrl(webBookUrl)
                                    } else {
                                        openSafeBrowserUrl(context, webBookUrl)
                                    }
                                },
                                modifier = Modifier.testTag(NovelDetailTestTags.OPEN_WEB_BUTTON),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.OpenInBrowser,
                                    contentDescription = openWebLabel,
                                )
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val bannerSlotWidthDp = (maxWidth - 32.dp).value.toInt().coerceAtLeast(160)
                val bannerAdHolder = rememberNovelDetailBannerAdHolder(
                    aid = aid,
                    placement = bannerPlacement,
                    requestNonce = bannerRequestNonce,
                    availableWidthDp = bannerSlotWidthDp,
                    isNetworkAvailableOverride = isNetworkAvailableForAdOverride,
                    isGmsAvailableOverride = isGmsAvailableForAdOverride,
                    canRequestAdsOverride = canRequestAdsForAdOverride,
                    enableLiveAdViewInflation = enableLiveAdViewInflation,
                )
                val runningDownloadProgress = currentDownloadProgress?.takeIf {
                    it.state == NovelDownloadRunState.RUNNING
                }
                val hasActiveRunningDownload = runningDownloadProgress != null
                val readingProgressVolume = snapshot.volumes.firstOrNull { it.containsReadingProgress }

                LaunchedEffect(locateReadingProgressNonce) {
                    if (locateReadingProgressNonce <= 0) return@LaunchedEffect
                    val volumeIdx = filteredAndOrderedVolumes.indexOfFirst { it.containsReadingProgress }
                    val targetIndex = computeVolumeLazyItemIndex(
                        showOfflinePreservedBanner = showOfflinePreservedBanner,
                        hasActiveRunningDownload = hasActiveRunningDownload,
                        showBannerAdCard = bannerAdHolder.shouldRenderVisibleCard,
                        volumeIndexInList = volumeIdx,
                    )
                    if (targetIndex >= 0) {
                        detailListState.animateScrollToItemSafely(
                            index = targetIndex,
                            preferImmediate = isEinkMode,
                        )
                    }
                }

                LazyColumn(
                    state = detailListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .testTag(NovelDetailTestTags.SCREEN_ROOT + "_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (showOfflinePreservedBanner) {
                        item(key = "detail_offline_banner") {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(NovelDetailTestTags.OFFLINE_PRESERVED_BANNER)
                                    .einkHairlineBorder(MaterialTheme.shapes.medium),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CloudOff,
                                        contentDescription = null,
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = stringResource(R.string.detail_offline_preserved_banner),
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    val dismissLabel = stringResource(R.string.action_dismiss_banner)
                                    TooltipIconButton(
                                        tooltipText = dismissLabel,
                                        onClick = { showOfflinePreservedBanner = false },
                                    ) {
                                        Icon(imageVector = Icons.Outlined.Close, contentDescription = dismissLabel)
                                    }
                                }
                            }
                        }
                    }

                    // 1. Editorial Hero Header with themed ambient glow & shared-element morph
                    item(key = "detail_hero_header") {
                        NovelHeroHeaderCard(
                            aid = aid,
                            title = displayTitle,
                            author = displayAuthor,
                            novel = snapshot.novel,
                            appLanguage = appLanguage,
                            coverUrl = effectiveCoverUrl,
                            tags = snapshot.tags,
                            isEinkMode = isEinkMode,
                            sharedTransitionOrigin = sharedTransitionOrigin,
                            isCoverHiddenForLightbox = isExternalCoverLightboxHidingArtwork ||
                                (showInlineCoverLightbox && isInlineCoverLightboxHidingArtwork),
                            onCoverClicked = { anchor, liveAnchorProvider ->
                                if (effectiveCoverUrl.isNotBlank()) {
                                    when {
                                        onOpenCoverLightboxWithAnchor != null -> {
                                            onOpenCoverLightboxWithAnchor(
                                                displayTitle,
                                                effectiveCoverUrl,
                                                anchor,
                                                liveAnchorProvider,
                                            )
                                        }
                                        onOpenCoverLightbox != null -> {
                                            onOpenCoverLightbox(displayTitle, effectiveCoverUrl)
                                        }
                                        else -> {
                                            inlineCoverLightboxAnchor = anchor
                                            inlineCoverLiveAnchorProvider = liveAnchorProvider
                                            showInlineCoverLightbox = true
                                        }
                                    }
                                }
                            },
                            onTitleClicked = { showFullTitleDialog = true },
                            onAuthorClicked = {
                                if (displayAuthor.isNotBlank()) onAuthorClicked(displayAuthor)
                            },
                            onTagClicked = onTagClicked,
                        )
                    }

                    // 2. 4-Column Stat Strip
                    item(key = "detail_stats_strip") {
                        NovelStatsStrip(novel = snapshot.novel)
                    }

                    // 3. Primary Reading-Only SplitButtonLayout + Secondary 3-Action Row
                    item(key = "detail_action_deck") {
                        NovelActionDeck(
                            snapshot = snapshot,
                            inBookshelf = inBookshelf,
                            activeDownload = currentDownloadProgress?.takeIf {
                                it.state == NovelDownloadRunState.RUNNING
                            },
                            showReadDropdownMenu = showReadDropdownMenu,
                            onShowReadDropdownMenuChange = { showReadDropdownMenu = it },
                            onResumeOrStartReading = {
                                val prog = snapshot.readingProgress
                                if (prog != null && prog.cid > 0) {
                                    invokeReaderTarget(
                                        prog.vid,
                                        prog.cid,
                                        prog.volumeTitle,
                                        prog.chapterTitle,
                                        false,
                                        prog.paragraphIndex.coerceAtLeast(0),
                                        prog.charOffset.coerceAtLeast(0),
                                    )
                                } else {
                                    val firstVol = snapshot.volumes.firstOrNull { it.chapters.isNotEmpty() }
                                    val firstChap = firstVol?.chapters?.firstOrNull()
                                    if (firstVol != null && firstChap != null) {
                                        invokeReaderTarget(
                                            firstVol.vid,
                                            firstChap.cid,
                                            firstVol.volumeTitle,
                                            firstChap.chapterTitle,
                                            false,
                                            0,
                                            0,
                                        )
                                    }
                                }
                            },
                            onStartFromBeginning = {
                                showReadDropdownMenu = false
                                val firstVol = snapshot.volumes.firstOrNull { it.chapters.isNotEmpty() }
                                val firstChap = firstVol?.chapters?.firstOrNull()
                                if (firstVol != null && firstChap != null) {
                                    invokeReaderTarget(
                                        firstVol.vid,
                                        firstChap.cid,
                                        firstVol.volumeTitle,
                                        firstChap.chapterTitle,
                                        false,
                                        0,
                                        0,
                                    )
                                }
                            },
                            onJumpToLatestChapter = {
                                showReadDropdownMenu = false
                                val lastVol = snapshot.volumes.lastOrNull { it.chapters.isNotEmpty() }
                                val lastChap = lastVol?.chapters?.lastOrNull()
                                if (lastVol != null && lastChap != null) {
                                    invokeReaderTarget(
                                        lastVol.vid,
                                        lastChap.cid,
                                        lastVol.volumeTitle,
                                        lastChap.chapterTitle,
                                        false,
                                        0,
                                        0,
                                    )
                                }
                            },
                            onReadAloudTts = {
                                showReadDropdownMenu = false
                                val prog = snapshot.readingProgress
                                val firstVol = snapshot.volumes.firstOrNull { it.chapters.isNotEmpty() }
                                val firstChap = firstVol?.chapters?.firstOrNull()
                                if (prog != null && prog.cid > 0) {
                                    invokeReaderTarget(
                                        prog.vid,
                                        prog.cid,
                                        prog.volumeTitle,
                                        prog.chapterTitle,
                                        true,
                                        prog.paragraphIndex.coerceAtLeast(0),
                                        prog.charOffset.coerceAtLeast(0),
                                    )
                                } else if (firstVol != null && firstChap != null) {
                                    invokeReaderTarget(
                                        firstVol.vid,
                                        firstChap.cid,
                                        firstVol.volumeTitle,
                                        firstChap.chapterTitle,
                                        true,
                                        0,
                                        0,
                                    )
                                }
                            },
                            onToggleBookshelf = {
                                val addedSnack = context.getString(R.string.detail_shelf_added_snackbar)
                                val removedSnack = context.getString(R.string.detail_shelf_removed_snackbar)
                                coroutineScope.launch {
                                    if (inBookshelf) {
                                        bookshelfRepository.removeNovelsFromBookshelf(
                                            aids = listOf(aid),
                                            removeFromCloudIfSignedIn = true,
                                            deleteOfflineCache = false,
                                        )
                                        snackbarHostState.showSnackbar(removedSnack)
                                    } else {
                                        val baseEntity = snapshot.novel ?: NovelEntity(
                                            aid = aid,
                                            title = displayTitle,
                                            author = displayAuthor,
                                        )
                                        bookshelfRepository.addNovelToBookshelf(
                                            novel = baseEntity,
                                            syncToCloudIfSignedIn = true,
                                        )
                                        snackbarHostState.showSnackbar(addedSnack)
                                    }
                                }
                            },
                            onOpenDownloader = { isDownloaderSheetOpen = true },
                            onOpenReviews = { onOpenReviews(aid, displayTitle) },
                        )
                    }

                    // 4. Active Download Progress Banner (when downloading this novel)
                    if (runningDownloadProgress != null) {
                        item(key = "detail_active_download_banner") {
                            ActiveNovelDownloadCard(
                                progress = runningDownloadProgress,
                                isEinkMode = isEinkMode,
                                onCancel = { novelDownloadRepository.cancelDownload(aid) },
                            )
                        }
                    }

                    // 5. Expandable Synopsis
                    item(key = "detail_synopsis_card") {
                        val synopsisText = snapshot.novel?.fullIntro?.ifBlank { null }
                            ?: snapshot.novel?.introShort?.ifBlank { null }
                            ?: seedDiscoveryItem?.introShort.orEmpty()
                        NovelSynopsisCard(
                            synopsis = synopsisText,
                            expanded = isSynopsisExpanded,
                            onToggleExpanded = { isSynopsisExpanded = !isSynopsisExpanded },
                        )
                    }

                    // 6. Single Inline Adaptive Banner (between Synopsis and Volume Directory)
                    if (bannerAdHolder.shouldRenderVisibleCard) {
                        item(key = "detail_server_support_ad") {
                            ServerSupportBannerAd(
                                holder = bannerAdHolder,
                                canRequestAdsOverride = canRequestAdsForAdOverride,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    }

                    // 7. Volume Directory Header + Filter + Order Controls
                    item(key = "detail_toc_header") {
                        VolumeDirectoryHeader(
                            volumeCount = snapshot.volumes.size,
                            isSearchVisible = isChapterFilterVisible,
                            searchQuery = chapterFilterQuery,
                            isReverseOrder = isReverseVolumeOrder,
                            hasReadingProgressLocation = readingProgressVolume != null,
                            onToggleSearch = {
                                isChapterFilterVisible = !isChapterFilterVisible
                                if (!isChapterFilterVisible) chapterFilterQuery = ""
                            },
                            onSearchQueryChange = { chapterFilterQuery = it },
                            onToggleReverseOrder = { isReverseVolumeOrder = !isReverseVolumeOrder },
                            onLocateReadingProgress = {
                                val targetVol = readingProgressVolume ?: return@VolumeDirectoryHeader
                                if (chapterFilterQuery.isNotBlank() &&
                                    filteredAndOrderedVolumes.none { it.vid == targetVol.vid }
                                ) {
                                    chapterFilterQuery = ""
                                    isChapterFilterVisible = false
                                }
                                val baseIds = effectiveExpandedVolumeIds
                                initializedDefaultAccordion = true
                                if (targetVol.vid !in baseIds) {
                                    expandedVolumeIds = baseIds + targetVol.vid
                                }
                                locateReadingProgressNonce += 1
                            },
                        )
                    }

                    if (filteredAndOrderedVolumes.isEmpty()) {
                        item(key = "detail_toc_empty") {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .einkHairlineBorder(MaterialTheme.shapes.medium),
                            ) {
                                Text(
                                    text = if (isRefreshing) {
                                        stringResource(R.string.detail_toc_empty_loading)
                                    } else {
                                        stringResource(R.string.detail_toc_empty_offline)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(18.dp),
                                )
                            }
                        }
                    } else {
                        items(
                            items = filteredAndOrderedVolumes,
                            key = { volume -> "volume_${volume.vid}" },
                        ) { volume ->
                            val isExpanded = chapterFilterQuery.isNotBlank() ||
                                volume.vid in effectiveExpandedVolumeIds
                            VolumeAccordionCard(
                                volume = volume,
                                isExpanded = isExpanded,
                                readingProgressPercent = snapshot.readingProgressPercent,
                                onToggleExpand = {
                                    val baseIds = effectiveExpandedVolumeIds
                                    initializedDefaultAccordion = true
                                    expandedVolumeIds = if (volume.vid in baseIds) {
                                        baseIds - volume.vid
                                    } else {
                                        baseIds + volume.vid
                                    }
                                },
                                onChapterClicked = { chap ->
                                    val prog = snapshot.readingProgress?.takeIf { it.cid == chap.cid }
                                    invokeReaderTarget(
                                        volume.vid,
                                        chap.cid,
                                        volume.volumeTitle,
                                        chap.chapterTitle,
                                        false,
                                        prog?.paragraphIndex ?: -1,
                                        prog?.charOffset ?: 0,
                                    )
                                },
                                onRequestClearVolumeCache = {
                                    val cachedCids = volume.chapters
                                        .filter { it.isCached }
                                        .map { it.cid }
                                    if (cachedCids.isNotEmpty()) {
                                        pendingCacheClearTarget = PendingDetailCacheClearTarget.Volume(
                                            vid = volume.vid,
                                            volumeTitle = volume.volumeTitle,
                                            cachedCids = cachedCids,
                                        )
                                    }
                                },
                                onRequestRedownloadVolume = {
                                    if (!inBookshelf) {
                                        coroutineScope.launch {
                                            val baseEntity = snapshot.novel ?: NovelEntity(
                                                aid = aid,
                                                title = displayTitle,
                                                author = displayAuthor,
                                            )
                                            bookshelfRepository.addNovelToBookshelf(
                                                novel = baseEntity,
                                                syncToCloudIfSignedIn = true,
                                            )
                                        }
                                    }
                                    novelDownloadRepository.startDownload(
                                        NovelDownloadRequest(
                                            aid = aid,
                                            appLanguage = appLanguage,
                                            mode = NovelDownloadMode.SELECT_VOLUMES,
                                            selectedVolumeIds = setOf(volume.vid),
                                            overwriteSelectedVolumes = true,
                                        ),
                                    )
                                },
                                onRequestClearChapterCache = { chap ->
                                    if (chap.isCached) {
                                        pendingCacheClearTarget = PendingDetailCacheClearTarget.Chapter(
                                            cid = chap.cid,
                                            chapterTitle = chap.chapterTitle,
                                        )
                                    }
                                },
                            )
                        }
                    }
                }

                if (showRefreshProgressBar) {
                    val overlayMod = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = innerPadding.calculateTopPadding())
                        .fillMaxWidth()
                    if (isEinkMode) {
                        LinearProgressIndicator(modifier = overlayMod)
                    } else {
                        LinearWavyProgressIndicator(modifier = overlayMod)
                    }
                }
            }
        }

        if (showFullTitleDialog) {
            val copiedSnack = stringResource(R.string.detail_title_copied_snackbar)
            AlertDialog(
                onDismissRequest = { showFullTitleDialog = false },
                modifier = Modifier.testTag(NovelDetailTestTags.TITLE_DIALOG),
                title = { Text(text = stringResource(R.string.detail_title_dialog_header)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (displayAuthor.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.detail_author_prefix_format, displayAuthor),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Text(
                            text = stringResource(R.string.detail_title_dialog_aid_format, aid),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                confirmButton = {
                    FilledTonalButton(
                        onClick = {
                            copyTextToClipboard(context, "$displayTitle (#$aid)")
                            showFullTitleDialog = false
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(copiedSnack)
                            }
                        },
                        modifier = Modifier.testTag(NovelDetailTestTags.TITLE_DIALOG_COPY_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.detail_title_dialog_copy))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showFullTitleDialog = false }) {
                        Text(text = stringResource(android.R.string.ok))
                    }
                },
            )
        }

        if (isDownloaderSheetOpen) {
            NovelDownloaderBottomSheet(
                aid = aid,
                volumes = snapshot.volumes,
                totalChapters = snapshot.totalChapters,
                totalCachedChapters = snapshot.totalCachedChapters,
                onDismiss = { isDownloaderSheetOpen = false },
                onStartDownload = { mode, selectedVids, overwriteSelected ->
                    isDownloaderSheetOpen = false
                    // Auto-add to local bookshelf when caching offline so the user's downloaded
                    // book is always reachable offline from Tab 1 · 书架 (matching v1.31 UX!).
                    if (!inBookshelf) {
                        coroutineScope.launch {
                            val baseEntity = snapshot.novel ?: NovelEntity(
                                aid = aid,
                                title = displayTitle,
                                author = displayAuthor,
                            )
                            bookshelfRepository.addNovelToBookshelf(
                                novel = baseEntity,
                                syncToCloudIfSignedIn = true,
                            )
                        }
                    }
                    novelDownloadRepository.startDownload(
                        NovelDownloadRequest(
                            aid = aid,
                            appLanguage = appLanguage,
                            mode = mode,
                            selectedVolumeIds = selectedVids,
                            overwriteSelectedVolumes = overwriteSelected,
                        ),
                    )
                },
            )
        }

            val activeCacheClear = pendingCacheClearTarget
            if (activeCacheClear != null) {
                val (dialogTitle, dialogBody, targetCids) = when (activeCacheClear) {
                    is PendingDetailCacheClearTarget.Volume -> Triple(
                        stringResource(R.string.detail_clear_volume_cache_dialog_title),
                        stringResource(
                            R.string.detail_clear_volume_cache_dialog_message_format,
                            activeCacheClear.volumeTitle,
                            activeCacheClear.cachedCids.size,
                        ),
                        activeCacheClear.cachedCids,
                    )
                    is PendingDetailCacheClearTarget.Chapter -> Triple(
                        stringResource(R.string.detail_clear_chapter_cache_dialog_title),
                        stringResource(
                            R.string.detail_clear_chapter_cache_dialog_message_format,
                            activeCacheClear.chapterTitle,
                        ),
                        listOf(activeCacheClear.cid),
                    )
                }
                AlertDialog(
                    onDismissRequest = { pendingCacheClearTarget = null },
                    modifier = Modifier.testTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_DIALOG),
                    title = { Text(text = dialogTitle) },
                    text = { Text(text = dialogBody) },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingCacheClearTarget = null
                                coroutineScope.launch {
                                    val result = bookshelfRepository.clearCachedChapters(targetCids)
                                    if (result.deletedChaptersCount > 0) {
                                        snackbarHostState.showSnackbar(
                                            context.getString(
                                                R.string.detail_clear_cache_success_snackbar_format,
                                                result.deletedChaptersCount,
                                                formatByteSize(result.reclaimedBytes),
                                            ),
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag(NovelDetailTestTags.CLEAR_CACHE_CONFIRM_BUTTON),
                        ) {
                            Text(
                                text = stringResource(R.string.detail_clear_cache_confirm_action),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingCacheClearTarget = null }) {
                            Text(text = stringResource(R.string.action_cancel))
                        }
                    },
                )
            }

            if (showInlineCoverLightbox && effectiveCoverUrl.isNotBlank()) {
                ArtbookLightboxOverlay(
                    novelTitle = displayTitle,
                    chapterTitle = displayTitle,
                    imageUrls = listOf(effectiveCoverUrl),
                    subtitleOverride = stringResource(R.string.detail_cover_lightbox_subtitle),
                    isSingleImagePreview = true,
                    saveFileNameSuffix = "cover",
                    imageFileResolver = coverLightboxImageFileResolver,
                    sourceAnchor = inlineCoverLightboxAnchor,
                    returnAnchorProvider = { _, _ -> inlineCoverLiveAnchorProvider?.invoke() },
                    onActiveHiddenImageChanged = { hiddenIndex, _ ->
                        isInlineCoverLightboxHidingArtwork = hiddenIndex != null
                    },
                    onDismiss = {
                        showInlineCoverLightbox = false
                        inlineCoverLightboxAnchor = null
                        inlineCoverLiveAnchorProvider = null
                        isInlineCoverLightboxHidingArtwork = false
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun NovelHeroHeaderCard(
    aid: Int,
    title: String,
    author: String,
    novel: NovelEntity?,
    appLanguage: Wenku8API.AppLanguage,
    coverUrl: String,
    tags: List<String>,
    isEinkMode: Boolean,
    sharedTransitionOrigin: String,
    isCoverHiddenForLightbox: Boolean,
    onCoverClicked: (ArtbookSourceAnchor?, () -> ArtbookSourceAnchor?) -> Unit,
    onTitleClicked: () -> Unit,
    onAuthorClicked: () -> Unit,
    onTagClicked: (String) -> Unit,
) {
    val gradientColors = if (isEinkMode) {
        listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surface)
    } else {
        listOf(
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
            MaterialTheme.colorScheme.surfaceContainerLow,
        )
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.large),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(gradientColors))
                .padding(16.dp),
        ) {
            // Inside 16dp outer LazyColumn padding + 16dp inner card padding:
            // 412dp phone -> maxWidth = 348dp (normal); <= 360dp phone -> maxWidth <= 296dp (narrow).
            val isNarrowHero = maxWidth < 312.dp
            val coverWidth = if (isNarrowHero) 96.dp else 116.dp
            val coverHeight = if (isNarrowHero) 136.dp else 164.dp
            val heroTagFlowRow: @Composable () -> Unit = {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tags.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onTagClicked(tag) }
                                .einkHairlineBorder(MaterialTheme.shapes.small)
                                .testTag(NovelDetailTestTags.TAG_CHIP_PREFIX + tag),
                        ) {
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (isNarrowHero) 12.dp else 16.dp),
                ) {
                    val heroCoverShape = MaterialTheme.shapes.medium
                    val isFrom3dShelf = sharedTransitionOrigin == Wenku8SharedElementKeys.NOVEL_BOOKSHELF_3D_ORIGIN
                    val sharedCtx = LocalWenku8SharedTransition.current
                    val enterSlantedFractionState = if (isFrom3dShelf && sharedCtx != null && !isEinkMode) {
                        sharedCtx.animatedVisibilityScope.transition.animateFloat(
                            transitionSpec = { expressiveSharedFloatSpec(isEinkMode = false) },
                            label = "detail_cover_3d_enter_slant",
                        ) { enterExitState ->
                            if (enterExitState == EnterExitState.PreEnter) 1f else 0f
                        }
                    } else {
                        null
                    }
                    val enterSlantedFractionProvider: () -> Float = remember(enterSlantedFractionState) {
                        { enterSlantedFractionState?.value ?: 0f }
                    }
                    val enterSlantedValue = enterSlantedFractionState?.value ?: 0f
                    val effectiveCoverShape = if (isFrom3dShelf && enterSlantedValue > 0.001f) {
                        RoundedCornerShape(
                            Bookshelf3dGeometry.interpolatedCoverCornerDp(enterSlantedValue).dp,
                        )
                    } else {
                        heroCoverShape
                    }
                    Box(
                        modifier = Modifier
                            .width(coverWidth)
                            .height(coverHeight)
                            .wenku8SharedNovelCover(
                                origin = sharedTransitionOrigin,
                                aid = aid,
                                clipShape = if (isFrom3dShelf) null else heroCoverShape,
                            ),
                    ) {
                        Surface(
                            shape = effectiveCoverShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            tonalElevation = if (isEinkMode) 0.dp else 4.dp,
                            modifier = Modifier
                                .fillMaxSize()
                                .bookshelf3dCoverPerspectiveMorph(
                                    enabled = isFrom3dShelf && !isEinkMode,
                                    slantedFractionProvider = enterSlantedFractionProvider,
                                )
                                .einkHairlineBorder(effectiveCoverShape),
                        ) {
                            val viewCoverLabel = stringResource(R.string.detail_cover_view_action)
                            val coverCornerRadiusDp = if (isEinkMode) 6f else 16f
                            val coverCoordsRef = remember(aid) { arrayOfNulls<LayoutCoordinates>(1) }
                            val coverBitmapRef = remember(aid, coverUrl) { arrayOfNulls<Bitmap>(1) }
                            DisposableEffect(aid) {
                                onDispose {
                                    coverCoordsRef[0] = null
                                }
                            }
                            val readLiveCoverAnchor: () -> ArtbookSourceAnchor? = {
                                captureArtbookSourceAnchorFromCoordinates(
                                    coordinates = coverCoordsRef[0],
                                    cornerRadiusDp = coverCornerRadiusDp,
                                    imageUrl = coverUrl,
                                    imageIndex = 0,
                                    coverAid = aid,
                                    cachedBitmap = coverBitmapRef[0],
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .onGloballyPositioned { coords ->
                                        coverCoordsRef[0] = coords
                                    }
                                    .testTag(NovelDetailTestTags.COVER_IMAGE_TRIGGER)
                                    .clickable(
                                        enabled = coverUrl.isNotBlank(),
                                        onClickLabel = viewCoverLabel,
                                        onClick = {
                                            onCoverClicked(readLiveCoverAnchor(), readLiveCoverAnchor)
                                        },
                                    ),
                            ) {
                                if (coverUrl.isNotBlank()) {
                                    WenkuCoverAsyncImage(
                                        aid = aid,
                                        coverUrl = coverUrl,
                                        contentDescription = title,
                                        contentScale = ContentScale.Crop,
                                        enableCrossfade = false,
                                        onSuccess = { success ->
                                            coverBitmapRef[0] = (success.result.image as? BitmapImage)?.bitmap
                                        },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                alpha = if (isCoverHiddenForLightbox) 0f else 1f
                                            },
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(
                                                imageVector = Icons.Outlined.AutoStories,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(36.dp),
                                            )
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text(
                                                text = "#$aid",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val pressId = novel?.pressId.orEmpty()
                        val displayBookStatus = formatBookStatusLabel(
                            rawStatus = novel?.bookStatus.orEmpty(),
                            appLanguage = appLanguage,
                        )
                        if (pressId.isNotBlank() || displayBookStatus.isNotBlank()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                if (pressId.isNotBlank()) {
                                    BadgePill(
                                        text = pressId,
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (displayBookStatus.isNotBlank()) {
                                    BadgePill(
                                        text = displayBookStatus,
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        leadingIcon = bookStatusLeadingIcon(displayBookStatus),
                                        modifier = Modifier.testTag(NovelDetailTestTags.BOOK_STATUS_BADGE),
                                    )
                                }
                            }
                        }

                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .wenku8SharedNovelTitle(
                                    origin = sharedTransitionOrigin,
                                    aid = aid,
                                )
                                .clip(MaterialTheme.shapes.small)
                                .clickable(onClick = onTitleClicked)
                                .padding(vertical = 2.dp)
                                .testTag(NovelDetailTestTags.NOVEL_TITLE_TEXT),
                        )

                        if (author.isNotBlank()) {
                            Surface(
                                color = Color.Transparent,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable(onClick = onAuthorClicked)
                                    .testTag(NovelDetailTestTags.AUTHOR_TRIGGER),
                            ) {
                                Text(
                                    text = "${stringResource(R.string.detail_author_prefix_format, author)} ›",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(vertical = 2.dp),
                                )
                            }
                        }

                        val lengthChars = novel?.bookLength ?: 0
                        val lastUpdate = novel?.lastUpdate.orEmpty()
                        val metaParts = buildList {
                            if (lengthChars >= 10_000) {
                                add(stringResource(R.string.detail_word_count_wan_format, lengthChars / 10_000f))
                            } else if (lengthChars > 0) {
                                add(stringResource(R.string.detail_word_count_char_format, lengthChars))
                            }
                            if (lastUpdate.isNotBlank()) {
                                add(stringResource(R.string.detail_last_update_format, lastUpdate))
                            }
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                text = metaParts.joinToString(" · "),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (!isNarrowHero && tags.isNotEmpty()) {
                            heroTagFlowRow()
                        }
                    }
                }

                if (isNarrowHero && tags.isNotEmpty()) {
                    heroTagFlowRow()
                }
            }
        }
    }
}

@Composable
private fun NovelStatsStrip(novel: NovelEntity?) {
    val totalHits = formatCompactCount(novel?.totalHits ?: 0)
    val dayHits = novel?.dayHits ?: 0
    val pushCount = formatCompactCount(novel?.pushCount ?: 0)
    val favCount = formatCompactCount(novel?.favCount ?: 0)
    val latestChapter = novel?.latestSectionName?.ifBlank { "—" } ?: "—"
    val totalHitsLabel = if (dayHits > 0) {
        "${stringResource(R.string.detail_stat_total_hits)} (${
            stringResource(R.string.detail_stat_day_hits_format, dayHits)
        })"
    } else {
        stringResource(R.string.detail_stat_total_hits)
    }
    val pushLabel = stringResource(R.string.detail_stat_push_count)
    val favLabel = stringResource(R.string.detail_stat_fav_count)
    val latestLabel = stringResource(R.string.detail_stat_latest_chapter)
    val fontScale = LocalDensity.current.fontScale

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.medium),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
        ) {
            if (maxWidth < 332.dp || fontScale > 1.1f) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatCell(
                            label = totalHitsLabel,
                            value = totalHits,
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = pushLabel,
                            value = pushCount,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatCell(
                            label = favLabel,
                            value = favCount,
                            modifier = Modifier.weight(1f),
                        )
                        StatCell(
                            label = latestLabel,
                            value = latestChapter,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatCell(
                        label = totalHitsLabel,
                        value = totalHits,
                        modifier = Modifier.weight(1f),
                    )
                    StatCell(
                        label = pushLabel,
                        value = pushCount,
                        modifier = Modifier.weight(0.85f),
                    )
                    StatCell(
                        label = favLabel,
                        value = favCount,
                        modifier = Modifier.weight(0.85f),
                    )
                    StatCell(
                        label = latestLabel,
                        value = latestChapter,
                        modifier = Modifier.weight(1.3f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun NovelActionDeck(
    snapshot: NovelDetailSnapshot,
    inBookshelf: Boolean,
    activeDownload: NovelDownloadProgress?,
    showReadDropdownMenu: Boolean,
    onShowReadDropdownMenuChange: (Boolean) -> Unit,
    onResumeOrStartReading: () -> Unit,
    onStartFromBeginning: () -> Unit,
    onJumpToLatestChapter: () -> Unit,
    onReadAloudTts: () -> Unit,
    onToggleBookshelf: () -> Unit,
    onOpenDownloader: () -> Unit,
    onOpenReviews: () -> Unit,
) {
    val hasReadableToc = snapshot.firstReadableChapter != null || snapshot.readingProgress != null
    val readingButtonLabel = snapshot.readingProgress?.let { prog ->
        val chapterLabel = prog.chapterTitle.ifBlank { prog.volumeTitle }.ifBlank { "#${prog.cid}" }
        stringResource(
            R.string.detail_read_continue_format,
            chapterLabel,
            snapshot.readingProgressPercent,
        )
    } ?: stringResource(R.string.detail_read_start_action)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            SplitButtonLayout(
                modifier = Modifier.fillMaxWidth(),
                leadingButton = {
                    SplitButtonDefaults.LeadingButton(
                        onClick = onResumeOrStartReading,
                        enabled = hasReadableToc,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(NovelDetailTestTags.READ_LEADING_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(SplitButtonDefaults.LeadingIconSize),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = readingButtonLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                trailingButton = {
                    val readMenuLabel = stringResource(R.string.detail_read_menu_description)
                    ActionTooltipBox(tooltipText = readMenuLabel) {
                        SplitButtonDefaults.TrailingButton(
                            checked = showReadDropdownMenu,
                            onCheckedChange = onShowReadDropdownMenuChange,
                            enabled = hasReadableToc,
                            modifier = Modifier.testTag(NovelDetailTestTags.READ_TRAILING_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = readMenuLabel,
                                modifier = Modifier.size(SplitButtonDefaults.TrailingIconSize),
                            )
                        }
                    }
                },
            )

            DropdownMenu(
                expanded = showReadDropdownMenu,
                onDismissRequest = { onShowReadDropdownMenuChange(false) },
            ) {
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.detail_read_from_beginning)) },
                    leadingIcon = { Icon(Icons.Outlined.RestartAlt, contentDescription = null) },
                    onClick = onStartFromBeginning,
                    modifier = Modifier.testTag(NovelDetailTestTags.MENU_READ_BEGINNING),
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.detail_read_jump_latest)) },
                    leadingIcon = { Icon(Icons.Outlined.SkipNext, contentDescription = null) },
                    onClick = onJumpToLatestChapter,
                    modifier = Modifier.testTag(NovelDetailTestTags.MENU_READ_LATEST),
                )
                DropdownMenuItem(
                    text = { Text(text = stringResource(R.string.detail_read_tts_current)) },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Outlined.VolumeUp, contentDescription = null)
                    },
                    onClick = onReadAloudTts,
                    modifier = Modifier.testTag(NovelDetailTestTags.MENU_READ_TTS),
                )
            }
        }

        // Balanced 3-Button Secondary Action Row: normal screens keep inline icon+label buttons;
        // small/narrow screens or enlarged fonts switch to 3-column icon-above-label tonal tiles.
        val fontScale = LocalDensity.current.fontScale
        val shelfLabel = stringResource(
            if (inBookshelf) R.string.detail_shelf_added else R.string.detail_shelf_add,
        )
        val shelfIcon = if (inBookshelf) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd
        val downloadIcon = if (snapshot.totalCachedChapters > 0 &&
            snapshot.totalCachedChapters >= snapshot.totalChapters &&
            snapshot.totalChapters > 0
        ) {
            Icons.Outlined.DownloadDone
        } else {
            Icons.Outlined.Download
        }
        val downloadLabel = if (activeDownload != null && activeDownload.totalChapters > 0) {
            "${activeDownload.completedChapters}/${activeDownload.totalChapters}"
        } else {
            stringResource(R.string.detail_action_download)
        }
        val reviewsLabel = stringResource(R.string.detail_action_reviews)

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useCompactStackedTiles = maxWidth < 348.dp || fontScale > 1.05f

            if (useCompactStackedTiles) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CompactStackedActionTile(
                        icon = shelfIcon,
                        label = shelfLabel,
                        isPrimarySelected = inBookshelf,
                        onClick = onToggleBookshelf,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(NovelDetailTestTags.SHELF_TOGGLE_BUTTON),
                    )
                    CompactStackedActionTile(
                        icon = downloadIcon,
                        label = downloadLabel,
                        isPrimarySelected = false,
                        onClick = onOpenDownloader,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(NovelDetailTestTags.DOWNLOAD_OPEN_BUTTON),
                    )
                    CompactStackedActionTile(
                        icon = Icons.AutoMirrored.Outlined.Chat,
                        label = reviewsLabel,
                        isPrimarySelected = false,
                        onClick = onOpenReviews,
                        modifier = Modifier
                            .weight(1f)
                            .testTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (inBookshelf) {
                        FilledTonalButton(
                            onClick = onToggleBookshelf,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag(NovelDetailTestTags.SHELF_TOGGLE_BUTTON),
                        ) {
                            Icon(
                                imageVector = shelfIcon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = shelfLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = onToggleBookshelf,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag(NovelDetailTestTags.SHELF_TOGGLE_BUTTON),
                        ) {
                            Icon(
                                imageVector = shelfIcon,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = shelfLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenDownloader,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag(NovelDetailTestTags.DOWNLOAD_OPEN_BUTTON),
                    ) {
                        Icon(
                            imageVector = downloadIcon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = downloadLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenReviews,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag(NovelDetailTestTags.REVIEWS_OPEN_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Chat,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = reviewsLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactStackedActionTile(
    icon: ImageVector,
    label: String,
    isPrimarySelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tileShape = MaterialTheme.shapes.medium
    val tileContent: @Composable () -> Unit = {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (isPrimarySelected) {
        FilledTonalButton(
            onClick = onClick,
            shape = tileShape,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
            modifier = modifier.minimumInteractiveComponentSize(),
        ) {
            tileContent()
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            shape = tileShape,
            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp),
            modifier = modifier.minimumInteractiveComponentSize(),
        ) {
            tileContent()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ActiveNovelDownloadCard(
    progress: NovelDownloadProgress,
    isEinkMode: Boolean,
    onCancel: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(NovelDetailTestTags.ACTIVE_DOWNLOAD_BANNER)
            .einkHairlineBorder(MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(
                        R.string.download_progress_running_format,
                        progress.completedChapters,
                        progress.totalChapters,
                        progress.currentChapterTitle.ifBlank { "…" },
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag(NovelDetailTestTags.CANCEL_DOWNLOAD_BUTTON),
                ) {
                    Text(
                        text = stringResource(R.string.download_cancel_action),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            val ratio = if (progress.totalChapters > 0) {
                (progress.completedChapters.toFloat() / progress.totalChapters.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            if (isEinkMode) {
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else if (progress.totalChapters > 0) {
                LinearWavyProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun NovelSynopsisCard(
    synopsis: String,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.detail_synopsis_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (synopsis.length > 90 || synopsis.count { it == '\n' } >= 3) {
                    TextButton(
                        onClick = onToggleExpanded,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag(NovelDetailTestTags.SYNOPSIS_TOGGLE_BUTTON),
                    ) {
                        Text(
                            text = if (expanded) {
                                stringResource(R.string.detail_synopsis_collapse)
                            } else {
                                stringResource(R.string.detail_synopsis_expand)
                            },
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Text(
                text = synopsis.ifBlank { stringResource(R.string.detail_synopsis_empty) },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun VolumeDirectoryHeader(
    volumeCount: Int,
    isSearchVisible: Boolean,
    searchQuery: String,
    isReverseOrder: Boolean,
    hasReadingProgressLocation: Boolean,
    onToggleSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onToggleReverseOrder: () -> Unit,
    onLocateReadingProgress: () -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val isEinkMode = LocalEinkMode.current
    val locateChip: @Composable () -> Unit = {
        AssistChip(
            onClick = onLocateReadingProgress,
            label = {
                Text(
                    text = stringResource(R.string.detail_toc_locate_reading_action),
                    maxLines = 1,
                    softWrap = false,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Outlined.Bookmark,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            },
            colors = if (isEinkMode) {
                AssistChipDefaults.assistChipColors()
            } else {
                AssistChipDefaults.assistChipColors(
                    leadingIconContentColor = MaterialTheme.colorScheme.primary,
                    labelColor = MaterialTheme.colorScheme.primary,
                )
            },
            border = if (isEinkMode) {
                BorderStroke(1.dp, Wenku8ColorSchemes.EinkHairlineBorderColor)
            } else {
                AssistChipDefaults.assistChipBorder(
                    enabled = true,
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                )
            },
            modifier = Modifier.testTag(NovelDetailTestTags.TOC_LOCATE_LAST_READ_CHIP),
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val inlineThresholdDp = if (hasReadingProgressLocation) 416.dp else 348.dp
            val useStackedActions = maxWidth < inlineThresholdDp || fontScale > 1.05f
            if (useStackedActions) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.detail_toc_header_format, volumeCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (hasReadingProgressLocation) {
                            locateChip()
                        }
                        FilterChip(
                            selected = isSearchVisible,
                            onClick = onToggleSearch,
                            label = {
                                Text(
                                    text = stringResource(R.string.detail_toc_search_action),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag(NovelDetailTestTags.TOC_SEARCH_TOGGLE),
                        )
                        AssistChip(
                            onClick = onToggleReverseOrder,
                            label = {
                                Text(
                                    text = if (isReverseOrder) {
                                        stringResource(R.string.detail_toc_order_desc)
                                    } else {
                                        stringResource(R.string.detail_toc_order_asc)
                                    },
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.SwapVert,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag(NovelDetailTestTags.TOC_ORDER_TOGGLE),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.detail_toc_header_format, volumeCount),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    if (hasReadingProgressLocation) {
                        locateChip()
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    FilterChip(
                        selected = isSearchVisible,
                        onClick = onToggleSearch,
                        label = {
                            Text(
                                text = stringResource(R.string.detail_toc_search_action),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag(NovelDetailTestTags.TOC_SEARCH_TOGGLE),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    AssistChip(
                        onClick = onToggleReverseOrder,
                        label = {
                            Text(
                                text = if (isReverseOrder) {
                                    stringResource(R.string.detail_toc_order_desc)
                                } else {
                                    stringResource(R.string.detail_toc_order_asc)
                                },
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.SwapVert,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        modifier = Modifier.testTag(NovelDetailTestTags.TOC_ORDER_TOGGLE),
                    )
                }
            }
        }

        if (isSearchVisible) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.detail_toc_search_placeholder),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        val clearLabel = stringResource(R.string.action_clear)
                        TooltipIconButton(
                            tooltipText = clearLabel,
                            onClick = { onSearchQueryChange("") },
                        ) {
                            Icon(Icons.Outlined.Close, contentDescription = clearLabel)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(NovelDetailTestTags.TOC_SEARCH_INPUT),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private sealed interface PendingDetailCacheClearTarget {
    data class Volume(
        val vid: Int,
        val volumeTitle: String,
        val cachedCids: List<Int>,
    ) : PendingDetailCacheClearTarget

    data class Chapter(
        val cid: Int,
        val chapterTitle: String,
    ) : PendingDetailCacheClearTarget
}

@OptIn(
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
private fun VolumeAccordionCard(
    volume: VolumeAccordionModel,
    isExpanded: Boolean,
    readingProgressPercent: Int,
    onToggleExpand: () -> Unit,
    onChapterClicked: (ChapterRowModel) -> Unit,
    onRequestClearVolumeCache: () -> Unit,
    onRequestRedownloadVolume: () -> Unit,
    onRequestClearChapterCache: (ChapterRowModel) -> Unit,
) {
    val fontScale = LocalDensity.current.fontScale
    val isEinkMode = LocalEinkMode.current
    var showVolumeMenu by remember(volume.vid) { mutableStateOf(false) }
    val hasVolumeCache = volume.cachedChapterCount > 0
    val isReadingVolume = volume.containsReadingProgress
    val volumeMoreActionsLabel = stringResource(R.string.detail_volume_more_actions)
    val cardContainerColor = when {
        isEinkMode -> MaterialTheme.colorScheme.surface
        isReadingVolume -> MaterialTheme.colorScheme.primaryContainer
            .copy(alpha = 0.22f)
            .compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val cardBorder = when {
        isEinkMode -> BorderStroke(
            width = if (isReadingVolume) 2.dp else 1.dp,
            color = Wenku8ColorSchemes.EinkHairlineBorderColor,
        )
        isReadingVolume -> BorderStroke(
            width = 1.5.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
        )
        else -> null
    }
    val volumeTitleColor = when {
        isEinkMode -> MaterialTheme.colorScheme.onSurface
        isReadingVolume -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val cachedPillContainerColor = if (isEinkMode) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val cachedPillContentColor = if (isEinkMode) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "volume_chevron_rotation_${volume.vid}",
    )

    Card(
        colors = CardDefaults.cardColors(
            containerColor = cardContainerColor,
        ),
        shape = MaterialTheme.shapes.medium,
        border = cardBorder,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(NovelDetailTestTags.VOLUME_CARD_PREFIX + volume.vid),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val useStackedBadges = maxWidth < 348.dp || fontScale > 1.05f
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .combinedClickable(
                            onClick = onToggleExpand,
                            onLongClick = {
                                if (hasVolumeCache) {
                                    onRequestClearVolumeCache()
                                }
                            },
                            hapticFeedbackEnabled = hasVolumeCache,
                        )
                        .testTag(NovelDetailTestTags.VOLUME_HEADER_PREFIX + volume.vid)
                        .padding(
                            start = 14.dp,
                            end = if (hasVolumeCache) 4.dp else 14.dp,
                            top = 12.dp,
                            bottom = 12.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (useStackedBadges) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                if (isReadingVolume) {
                                    Icon(
                                        imageVector = Icons.Outlined.Bookmark,
                                        contentDescription = null,
                                        tint = volumeTitleColor,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Text(
                                    text = volume.volumeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isReadingVolume) FontWeight.Bold else FontWeight.SemiBold,
                                    color = volumeTitleColor,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (isReadingVolume || volume.cachedChapterCount > 0) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (isReadingVolume) {
                                        BadgePill(
                                            text = stringResource(R.string.detail_volume_last_read_badge),
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            leadingIcon = Icons.Outlined.Bookmark,
                                            shape = CircleShape,
                                            fontWeight = FontWeight.SemiBold,
                                            applyEinkHairline = false,
                                            modifier = Modifier.testTag(
                                                NovelDetailTestTags.VOLUME_LAST_READ_BADGE_PREFIX + volume.vid,
                                            ),
                                        )
                                    }
                                    if (volume.cachedChapterCount > 0) {
                                        BadgePill(
                                            text = stringResource(
                                                R.string.detail_volume_cached_ratio_format,
                                                volume.cachedChapterCount,
                                                volume.totalChapterCount,
                                            ),
                                            containerColor = cachedPillContainerColor,
                                            contentColor = cachedPillContentColor,
                                            leadingIcon = Icons.Outlined.DownloadDone,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        if (isReadingVolume) {
                            Icon(
                                imageVector = Icons.Outlined.Bookmark,
                                contentDescription = null,
                                tint = volumeTitleColor,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Text(
                            text = volume.volumeTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isReadingVolume) FontWeight.Bold else FontWeight.SemiBold,
                            color = volumeTitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        if (isReadingVolume) {
                            BadgePill(
                                text = stringResource(R.string.detail_volume_last_read_badge),
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                leadingIcon = Icons.Outlined.Bookmark,
                                shape = CircleShape,
                                fontWeight = FontWeight.SemiBold,
                                applyEinkHairline = false,
                                modifier = Modifier.testTag(
                                    NovelDetailTestTags.VOLUME_LAST_READ_BADGE_PREFIX + volume.vid,
                                ),
                            )
                        }
                        if (volume.cachedChapterCount > 0) {
                            BadgePill(
                                text = stringResource(
                                    R.string.detail_volume_cached_ratio_format,
                                    volume.cachedChapterCount,
                                    volume.totalChapterCount,
                                ),
                                containerColor = cachedPillContainerColor,
                                contentColor = cachedPillContentColor,
                                leadingIcon = Icons.Outlined.DownloadDone,
                            )
                        }
                    }

                    Icon(
                        imageVector = Icons.Outlined.ExpandMore,
                        contentDescription = null,
                        tint = if (isReadingVolume && !isEinkMode) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                    )

                    if (hasVolumeCache) {
                        Box {
                            TooltipIconButton(
                                tooltipText = volumeMoreActionsLabel,
                                onClick = { showVolumeMenu = true },
                                modifier = Modifier.testTag(NovelDetailTestTags.VOLUME_MENU_BUTTON_PREFIX + volume.vid),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = volumeMoreActionsLabel,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            DropdownMenu(
                                expanded = showVolumeMenu,
                                onDismissRequest = { showVolumeMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.detail_volume_clear_cache_action),
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    },
                                    onClick = {
                                        showVolumeMenu = false
                                        onRequestClearVolumeCache()
                                    },
                                    modifier = Modifier.testTag(NovelDetailTestTags.VOLUME_MENU_CLEAR_CACHE),
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(text = stringResource(R.string.detail_volume_redownload_action))
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Download,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        showVolumeMenu = false
                                        onRequestRedownloadVolume()
                                    },
                                    modifier = Modifier.testTag(NovelDetailTestTags.VOLUME_MENU_REDOWNLOAD),
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = isExpanded && volume.chapters.isNotEmpty(),
                    enter = expandVertically(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    ) + fadeIn(
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    ),
                    exit = shrinkVertically(
                        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
                    ) + fadeOut(
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                    ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(
                            color = if (isReadingVolume && !isEinkMode) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        )
                        volume.chapters.forEachIndexed { index, chapter ->
                            val prevIsReading = index > 0 && volume.chapters[index - 1].isCurrentReadingChapter
                            if (index > 0 && !chapter.isCurrentReadingChapter && !prevIsReading) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                )
                            }
                            if (chapter.isCurrentReadingChapter) {
                                ActiveReadingChapterRow(
                                    chapter = chapter,
                                    readingProgressPercent = readingProgressPercent,
                                    useStackedBadges = useStackedBadges,
                                    isEinkMode = isEinkMode,
                                    onClick = { onChapterClicked(chapter) },
                                    onLongClick = {
                                        if (chapter.isCached) {
                                            onRequestClearChapterCache(chapter)
                                        }
                                    },
                                )
                            } else {
                                StandardChapterRow(
                                    chapter = chapter,
                                    useStackedBadges = useStackedBadges,
                                    cachedPillContainerColor = cachedPillContainerColor,
                                    cachedPillContentColor = cachedPillContentColor,
                                    onClick = { onChapterClicked(chapter) },
                                    onLongClick = {
                                        if (chapter.isCached) {
                                            onRequestClearChapterCache(chapter)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ActiveReadingChapterRow(
    chapter: ChapterRowModel,
    readingProgressPercent: Int,
    useStackedBadges: Boolean,
    isEinkMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val activeShape = MaterialTheme.shapes.medium
    val containerColor = if (isEinkMode) {
        MaterialTheme.colorScheme.surface
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = if (isEinkMode) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val border = if (isEinkMode) {
        BorderStroke(2.dp, Wenku8ColorSchemes.EinkHairlineBorderColor)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
    }
    val accentBarColor = if (isEinkMode) {
        Wenku8ColorSchemes.EinkHairlineBorderColor
    } else {
        MaterialTheme.colorScheme.primary
    }
    val readingBadge: @Composable () -> Unit = {
        BadgePill(
            text = stringResource(
                R.string.detail_chapter_reading_now_format,
                readingProgressPercent,
            ),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            leadingIcon = Icons.Outlined.AutoStories,
            shape = CircleShape,
            fontWeight = FontWeight.SemiBold,
            applyEinkHairline = false,
            modifier = Modifier.testTag(NovelDetailTestTags.CHAPTER_READING_BADGE_PREFIX + chapter.cid),
        )
    }
    val cachedBadge: @Composable () -> Unit = {
        BadgePill(
            text = stringResource(R.string.detail_chapter_cached_badge),
            containerColor = if (isEinkMode) MaterialTheme.colorScheme.surface else Color.Transparent,
            contentColor = if (isEinkMode) {
                MaterialTheme.colorScheme.onSurface
            } else {
                contentColor.copy(alpha = 0.9f)
            },
            leadingIcon = Icons.Outlined.DownloadDone,
            border = if (isEinkMode) {
                null
            } else {
                BorderStroke(1.dp, contentColor.copy(alpha = 0.35f))
            },
            modifier = Modifier.testTag(NovelDetailTestTags.CHAPTER_CACHED_BADGE_PREFIX + chapter.cid),
        )
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = activeShape,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .clip(activeShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                hapticFeedbackEnabled = chapter.isCached,
            )
            .testTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + chapter.cid),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        val barWidthPx = 4.dp.toPx()
                        val verticalInsetPx = 2.dp.toPx()
                        val barHeightPx = (size.height - verticalInsetPx * 2f).coerceAtLeast(barWidthPx)
                        drawRoundRect(
                            color = accentBarColor,
                            topLeft = Offset(0f, (size.height - barHeightPx) / 2f),
                            size = Size(barWidthPx, barHeightPx),
                            cornerRadius = CornerRadius(barWidthPx / 2f, barWidthPx / 2f),
                        )
                    }
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (chapter.isIllustrationChapter) {
                    Icon(
                        imageVector = Icons.Outlined.Image,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (useStackedBadges) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = chapter.chapterTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = contentColor,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            readingBadge()
                            if (chapter.isCached) {
                                cachedBadge()
                            }
                        }
                    }
                } else {
                    Text(
                        text = chapter.chapterTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    readingBadge()
                    if (chapter.isCached) {
                        cachedBadge()
                    }
                }
            }

            // M3e §3.5: static resting reading progress always uses flat LinearProgressIndicator.
            LinearProgressIndicator(
                progress = { (readingProgressPercent.coerceIn(0, 100)) / 100f },
                color = accentBarColor,
                trackColor = if (isEinkMode) {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                } else {
                    contentColor.copy(alpha = 0.18f)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .testTag(NovelDetailTestTags.CHAPTER_READING_PROGRESS_BAR_PREFIX + chapter.cid),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun StandardChapterRow(
    chapter: ChapterRowModel,
    useStackedBadges: Boolean,
    cachedPillContainerColor: Color,
    cachedPillContentColor: Color,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val hasChapterBadges = chapter.isIllustrationChapter || chapter.isCached
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
                hapticFeedbackEnabled = chapter.isCached,
            )
            .testTag(NovelDetailTestTags.CHAPTER_ROW_PREFIX + chapter.cid)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (chapter.isIllustrationChapter) {
            Icon(
                imageVector = Icons.Outlined.Image,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
            )
        }
        if (useStackedBadges) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = chapter.chapterTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (hasChapterBadges) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (chapter.isIllustrationChapter) {
                            BadgePill(
                                text = stringResource(R.string.detail_chapter_illustration_badge),
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        if (chapter.isCached) {
                            BadgePill(
                                text = stringResource(R.string.detail_chapter_cached_badge),
                                containerColor = cachedPillContainerColor,
                                contentColor = cachedPillContentColor,
                                leadingIcon = Icons.Outlined.DownloadDone,
                                modifier = Modifier.testTag(
                                    NovelDetailTestTags.CHAPTER_CACHED_BADGE_PREFIX + chapter.cid,
                                ),
                            )
                        }
                    }
                }
            }
        } else {
            Text(
                text = chapter.chapterTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (chapter.isIllustrationChapter) {
                BadgePill(
                    text = stringResource(R.string.detail_chapter_illustration_badge),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            if (chapter.isCached) {
                BadgePill(
                    text = stringResource(R.string.detail_chapter_cached_badge),
                    containerColor = cachedPillContainerColor,
                    contentColor = cachedPillContentColor,
                    leadingIcon = Icons.Outlined.DownloadDone,
                    modifier = Modifier.testTag(
                        NovelDetailTestTags.CHAPTER_CACHED_BADGE_PREFIX + chapter.cid,
                    ),
                )
            }
        }
    }
}

internal fun computeVolumeLazyItemIndex(
    showOfflinePreservedBanner: Boolean,
    hasActiveRunningDownload: Boolean,
    showBannerAdCard: Boolean,
    volumeIndexInList: Int,
): Int {
    if (volumeIndexInList < 0) return -1
    var prefix = 5 // hero_header + stats_strip + action_deck + synopsis_card + toc_header
    if (showOfflinePreservedBanner) prefix += 1
    if (hasActiveRunningDownload) prefix += 1
    if (showBannerAdCard) prefix += 1
    return prefix + volumeIndexInList
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NovelDownloaderBottomSheet(
    aid: Int,
    volumes: List<VolumeAccordionModel>,
    totalChapters: Int,
    totalCachedChapters: Int,
    onDismiss: () -> Unit,
    onStartDownload: (
        mode: NovelDownloadMode,
        selectedVolumeIds: Set<Int>,
        overwriteSelectedVolumes: Boolean,
    ) -> Unit,
) {
    var selectedMode by rememberSaveable(aid) { mutableStateOf(NovelDownloadMode.SMART_UPDATE) }
    var selectedVolumeIds by rememberSaveable(aid) {
        mutableStateOf(
            volumes.filter { it.cachedChapterCount < it.totalChapterCount }
                .map { it.vid }
                .ifEmpty { volumes.map { it.vid } },
        )
    }
    var overwriteSelectedVolumes by rememberSaveable(aid) { mutableStateOf(false) }

    Wenku8ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(NovelDetailTestTags.DOWNLOADER_SHEET),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "dl_header") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.download_sheet_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(
                            R.string.download_sheet_subtitle_format,
                            volumes.size,
                            totalChapters,
                            totalCachedChapters,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val modeEntries = listOf(
                Triple(
                    NovelDownloadMode.SMART_UPDATE,
                    R.string.download_mode_smart_update,
                    R.string.download_mode_smart_update_desc,
                ),
                Triple(
                    NovelDownloadMode.UNCACHED_ONLY,
                    R.string.download_mode_uncached_only,
                    R.string.download_mode_uncached_only_desc,
                ),
                Triple(
                    NovelDownloadMode.SELECT_VOLUMES,
                    R.string.download_mode_select_volumes,
                    R.string.download_mode_select_volumes_desc,
                ),
                Triple(
                    NovelDownloadMode.OVERWRITE_ALL,
                    R.string.download_mode_overwrite_all,
                    R.string.download_mode_overwrite_all_desc,
                ),
            )

            items(modeEntries, key = { it.first.name }) { (mode, titleRes, descRes) ->
                val isSelected = selectedMode == mode
                Surface(
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .clickable { selectedMode = mode }
                        .einkHairlineBorder(MaterialTheme.shapes.medium)
                        .testTag(NovelDetailTestTags.DOWNLOAD_MODE_PREFIX + mode.name),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = isSelected, onClick = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(titleRes),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = stringResource(descRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (selectedMode == NovelDownloadMode.SELECT_VOLUMES && volumes.isNotEmpty()) {
                item(key = "dl_select_volumes_controls") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.download_select_volumes_overwrite_toggle),
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = overwriteSelectedVolumes,
                                onCheckedChange = { overwriteSelectedVolumes = it },
                                modifier = Modifier.testTag(NovelDetailTestTags.DOWNLOAD_OVERWRITE_SWITCH),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                onClick = { selectedVolumeIds = volumes.map { it.vid } },
                            ) {
                                Text(text = stringResource(R.string.download_select_all_volumes))
                            }
                            TextButton(
                                onClick = { selectedVolumeIds = emptyList() },
                            ) {
                                Text(text = stringResource(R.string.download_clear_selected_volumes))
                            }
                        }
                    }
                }

                items(volumes, key = { "dl_vol_${it.vid}" }) { volume ->
                    val checked = volume.vid in selectedVolumeIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.small)
                            .clickable {
                                selectedVolumeIds = if (checked) {
                                    selectedVolumeIds - volume.vid
                                } else {
                                    selectedVolumeIds + volume.vid
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag(NovelDetailTestTags.DOWNLOAD_VOLUME_CHECK_PREFIX + volume.vid),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(checked = checked, onCheckedChange = null)
                        Text(
                            text = volume.volumeTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${volume.cachedChapterCount}/${volume.totalChapterCount}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            item(key = "dl_start_button") {
                val canSubmit = selectedMode != NovelDownloadMode.SELECT_VOLUMES ||
                    selectedVolumeIds.isNotEmpty()
                Button(
                    onClick = {
                        onStartDownload(
                            selectedMode,
                            selectedVolumeIds.toSet(),
                            overwriteSelectedVolumes,
                        )
                    },
                    enabled = canSubmit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(NovelDetailTestTags.DOWNLOAD_START_BUTTON),
                ) {
                    Icon(Icons.Outlined.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.download_start_button))
                }
            }
        }
    }
}

@Composable
private fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    leadingIcon: ImageVector? = null,
    shape: Shape = MaterialTheme.shapes.extraSmall,
    border: BorderStroke? = null,
    fontWeight: FontWeight? = null,
    applyEinkHairline: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val isEinkMode = LocalEinkMode.current
    val resolvedBorder = when {
        border != null -> border
        applyEinkHairline && isEinkMode -> BorderStroke(1.dp, Wenku8ColorSchemes.EinkHairlineBorderColor)
        else -> null
    }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = shape,
        border = resolvedBorder,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = fontWeight,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun formatCompactCount(count: Int): String {
    if (count <= 0) return "—"
    if (count >= 10_000) {
        return String.format(Locale.US, "%.1f 万", count / 10_000f)
    }
    return String.format(Locale.US, "%,d", count)
}

private fun copyTextToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Wenku8 Novel", text))
}

internal fun buildWenku8WebBookUrl(aid: Int): String? {
    if (aid <= 0) return null
    return "https://www.wenku8.com/book/$aid.htm"
}

private fun shareNovelExternally(context: Context, shareText: String) {
    runCatching {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        val chooser = Intent.createChooser(sendIntent, null).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }
}
