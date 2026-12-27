package org.mewx.wenku8.ui.navigation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.R
import org.mewx.wenku8.data.donor.DonorEntitlementRepository
import org.mewx.wenku8.data.donor.DonorEntitlementState
import org.mewx.wenku8.data.donor.DonorEntryMode
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.preferences.DonorBadgeNotificationMode
import org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig
import org.mewx.wenku8.data.local.preferences.ReaderCaptionLayoutConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.media.ImageAssetCategory
import org.mewx.wenku8.data.media.ImageLoadHealthMonitor
import org.mewx.wenku8.data.media.ImageNetworkOptimizationPrompt
import org.mewx.wenku8.data.media.LocalImageRouteRetryEpoch
import org.mewx.wenku8.data.media.rememberEffectiveRouteRetryEpoch
import org.mewx.wenku8.data.migration.LegacyMigrationCoordinator
import org.mewx.wenku8.data.migration.LegacyV1StorageMigrator
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState
import org.mewx.wenku8.data.remote.diagnostics.RelayRouteController
import org.mewx.wenku8.data.download.NovelDownloadRepository
import org.mewx.wenku8.data.repository.BackupArchiveRepository
import org.mewx.wenku8.data.repository.BookshelfItemModel
import org.mewx.wenku8.data.repository.BookshelfRepository
import org.mewx.wenku8.data.repository.BookshelfSortMode
import org.mewx.wenku8.data.repository.BookshelfViewMode
import org.mewx.wenku8.data.repository.DiscoveryRepository
import org.mewx.wenku8.data.repository.NovelDetailRepository
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ReviewThreadCardItem
import org.mewx.wenku8.data.repository.ReviewsRepository
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository
import org.mewx.wenku8.data.repository.StorageAndCacheRepository
import org.mewx.wenku8.data.repository.UserSessionRepository
import org.mewx.wenku8.data.update.AppUpdateAutoPrompt
import org.mewx.wenku8.data.update.AppUpdateCoordinator
import org.mewx.wenku8.data.update.AppUpdateUiState
import org.mewx.wenku8.domain.model.DiscoveryNovelCardItem
import org.mewx.wenku8.domain.model.UnifiedSearchMode
import org.mewx.wenku8.reader.model.ReaderColumnMode
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.ui.bookshelf.BookshelfScreen
import org.mewx.wenku8.ui.components.TooltipIconButton
import org.mewx.wenku8.ui.detail.InlineBannerPlacement
import org.mewx.wenku8.ui.detail.LocalAdConsentCanRequestAds
import org.mewx.wenku8.ui.detail.LocalDiscoveryFeedInlineAdPool
import org.mewx.wenku8.ui.detail.NovelDetailScreen
import org.mewx.wenku8.ui.detail.PostReadingAdElevationToken
import org.mewx.wenku8.ui.detail.PostReadingAdElevationTracker
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.detail.ServerSupportBannerPreloader
import org.mewx.wenku8.ui.detail.rememberDiscoveryFeedInlineAdPool
import org.mewx.wenku8.ui.diagnostics.NetworkDiagnosticsScreen
import org.mewx.wenku8.ui.diagnostics.NetworkDiagnosticsViewModel
import org.mewx.wenku8.ui.discovery.LatestScreen
import org.mewx.wenku8.ui.discovery.PersistentSearchEntryPill
import org.mewx.wenku8.ui.discovery.RankingsScreen
import org.mewx.wenku8.ui.profile.AccountLoginBottomSheet
import org.mewx.wenku8.ui.profile.DirectUpdateAvailableDialog
import org.mewx.wenku8.ui.profile.InstallPermissionRequiredDialog
import org.mewx.wenku8.ui.profile.ProfileAndStudioScreen
import org.mewx.wenku8.ui.profile.ProfileSettingsSection
import org.mewx.wenku8.ui.profile.ProfileSettingsSubscreen
import org.mewx.wenku8.ui.profile.TtsPreferencesActions
import org.mewx.wenku8.ui.profile.ReadingFootprintScreen
import org.mewx.wenku8.ui.profile.ReadingFootprintTab
import org.mewx.wenku8.ui.profile.ServerUpgradeRequiredDialog
import org.mewx.wenku8.ui.profile.openPlayStoreListing
import org.mewx.wenku8.ui.profile.openSafeBrowserUrl
import org.mewx.wenku8.ui.reader.ArtbookLightboxOverlay
import org.mewx.wenku8.ui.reader.ArtbookSourceAnchor
import org.mewx.wenku8.ui.reader.UnifiedReaderScreen
import org.mewx.wenku8.ui.reviews.ReviewListScreen
import org.mewx.wenku8.ui.reviews.ReviewThreadScreen
import org.mewx.wenku8.ui.search.UnifiedSearchScreen
import org.mewx.wenku8.ui.theme.AppScreenOrientationMode
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.ProvideWenku8SharedTransition
import org.mewx.wenku8.ui.theme.Wenku8OptionalSharedTransitionLayout
import org.mewx.wenku8.ui.theme.Wenku8ScreenTransitions
import org.mewx.wenku8.ui.theme.Wenku8ScreenTransitions.hierarchicalScreenTransform
import org.mewx.wenku8.ui.theme.Wenku8SharedElementKeys
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder

/** Semantic UI test tags used by Robolectric & instrumented Compose tests. */
object MainScaffoldTestTags {
    const val COMPACT_SHORT_NAV_BAR = "main_compact_short_nav_bar"
    const val EXPANDED_WIDE_NAV_RAIL = "main_expanded_wide_nav_rail"
    const val OFFLINE_FALLBACK_BANNER = "main_offline_fallback_banner"
    const val DISMISS_OFFLINE_BANNER_BUTTON = "main_dismiss_offline_banner"
    const val DESTINATION_SCREEN_PREFIX = "destination_screen_"
    const val NAV_ITEM_PREFIX = "nav_item_"
    const val PROFILE_UPDATE_BADGE = "main_profile_update_badge"
    const val UPDATE_READY_SNACKBAR = "main_update_ready_snackbar"
    const val IMAGE_HEALTH_OPTIMIZE_SNACKBAR = "main_image_health_optimize_snackbar"
    const val LEGACY_MIGRATION_PROGRESS_BANNER = "main_legacy_migration_progress_banner"
}

private val MediumWindowWidthBreakpoint = 600.dp
private val ExpandedWindowWidthBreakpoint = 840.dp
private val TwoPaneDetailWindowWidthBreakpoint = 960.dp

@OptIn(ExperimentalSharedTransitionApi::class)
private sealed interface ScaffoldSceneState {
    val depth: Int

    data object HomeShell : ScaffoldSceneState {
        override val depth: Int = 0
    }

    data class SearchStudio(
        val sessionId: Int,
        val initialQuery: String,
        val initialMode: UnifiedSearchMode,
        val searchBarOrigin: String,
    ) : ScaffoldSceneState {
        override val depth: Int = 1
    }

    data class ReadingFootprint(
        val initialTab: ReadingFootprintTab,
    ) : ScaffoldSceneState {
        override val depth: Int = 1
    }

    data class ProfileSettings(
        val section: ProfileSettingsSection,
    ) : ScaffoldSceneState {
        override val depth: Int = 1
    }

    data class CompactNovelDetail(
        val aid: Int,
        val sharedOrigin: String,
    ) : ScaffoldSceneState {
        override val depth: Int = 2
    }

    data class ReviewList(
        val sessionId: Int,
        val aid: Int,
        val novelTitle: String,
    ) : ScaffoldSceneState {
        override val depth: Int = 3
    }

    data class ReviewThread(
        val aid: Int,
        val novelTitle: String,
        val thread: ReviewThreadCardItem,
    ) : ScaffoldSceneState {
        override val depth: Int = 4
    }

    data class Reader(
        val request: ReaderLaunchRequest,
    ) : ScaffoldSceneState {
        override val depth: Int = 5
    }

    data object NetworkDiagnostics : ScaffoldSceneState {
        override val depth: Int = 6
    }
}

private fun ScaffoldSceneState.saveableKey(): String = when (this) {
    ScaffoldSceneState.HomeShell -> "scene_home"
    is ScaffoldSceneState.SearchStudio -> {
        "scene_search_${sessionId}_${initialMode.name}_${searchBarOrigin}_$initialQuery"
    }
    is ScaffoldSceneState.ReadingFootprint -> "scene_footprint_${initialTab.name}"
    is ScaffoldSceneState.ProfileSettings -> "scene_profile_settings_${section.name}"
    is ScaffoldSceneState.CompactNovelDetail -> "scene_detail_${aid}_$sharedOrigin"
    is ScaffoldSceneState.ReviewList -> "scene_review_list_${sessionId}_$aid"
    is ScaffoldSceneState.ReviewThread -> "scene_review_thread_${aid}_${thread.rid}"
    is ScaffoldSceneState.Reader -> {
        "scene_reader_${request.aid}_${request.vid}_${request.cid}_${request.startWithTts}_" +
            "${request.initialParagraphIndex}_${request.initialCharOffset}_${request.preserveReadingProgress}"
    }
    ScaffoldSceneState.NetworkDiagnostics -> "scene_diagnostics"
}

/**
 * Type-safe [Saver] for nullable [ReaderLaunchRequest] so Activity recreation (e.g. system dark
 * mode toggle, locale change, or process death) never drops the active reading screen back to the
 * previous screen (`#229`). Uses strictly safe casts to avoid `ClassCastException` across upgrades.
 */
internal val ReaderLaunchRequestNullableSaver: Saver<ReaderLaunchRequest?, Any> = Saver(
    save = { request ->
        if (request == null) {
            null
        } else {
            arrayListOf<Any>(
                request.aid,
                request.vid,
                request.cid,
                request.novelTitle,
                request.volumeTitle,
                request.chapterTitle,
                request.startWithTts,
                request.initialParagraphIndex,
                request.initialCharOffset,
                request.preserveReadingProgress,
            )
        }
    },
    restore = { raw ->
        val saved = raw as? List<*> ?: return@Saver null
        if (saved.size < 9) return@Saver null
        val aid = saved[0] as? Int ?: return@Saver null
        val vid = saved[1] as? Int ?: return@Saver null
        val cid = saved[2] as? Int ?: return@Saver null
        val novelTitle = saved[3] as? String ?: return@Saver null
        val volumeTitle = saved[4] as? String ?: return@Saver null
        val chapterTitle = saved[5] as? String ?: return@Saver null
        val startWithTts = saved[6] as? Boolean ?: return@Saver null
        val initialParagraphIndex = saved[7] as? Int ?: return@Saver null
        val initialCharOffset = saved[8] as? Int ?: return@Saver null
        val preserveReadingProgress = if (saved.size >= 10) {
            saved[9] as? Boolean ?: return@Saver null
        } else {
            false
        }
        ReaderLaunchRequest(
            aid = aid,
            vid = vid,
            cid = cid,
            novelTitle = novelTitle,
            volumeTitle = volumeTitle,
            chapterTitle = chapterTitle,
            startWithTts = startWithTts,
            initialParagraphIndex = initialParagraphIndex,
            initialCharOffset = initialCharOffset,
            preserveReadingProgress = preserveReadingProgress,
        )
    },
)

/**
 * Type-safe [Saver] for nullable [ReviewThreadCardItem] so Activity recreation inside a book review
 * thread preserves the active thread instead of falling back to the review list.
 */
internal val ReviewThreadCardItemNullableSaver: Saver<ReviewThreadCardItem?, Any> = Saver(
    save = { thread ->
        if (thread == null) {
            null
        } else {
            arrayListOf<Any>(
                thread.rid,
                thread.title,
                thread.uid,
                thread.userName,
                thread.avatarUrl,
                thread.replyCount,
                thread.postTimeFormatted,
                thread.lastReplyTimeFormatted,
            )
        }
    },
    restore = { raw ->
        val saved = raw as? List<*> ?: return@Saver null
        if (saved.size < 8) return@Saver null
        val rid = saved[0] as? Int ?: return@Saver null
        val title = saved[1] as? String ?: return@Saver null
        val uid = saved[2] as? Int ?: return@Saver null
        val userName = saved[3] as? String ?: return@Saver null
        val avatarUrl = saved[4] as? String ?: return@Saver null
        val replyCount = saved[5] as? Int ?: return@Saver null
        val postTimeFormatted = saved[6] as? String ?: return@Saver null
        val lastReplyTimeFormatted = saved[7] as? String ?: return@Saver null
        ReviewThreadCardItem(
            rid = rid,
            title = title,
            uid = uid,
            userName = userName,
            avatarUrl = avatarUrl,
            replyCount = replyCount,
            postTimeFormatted = postTimeFormatted,
            lastReplyTimeFormatted = lastReplyTimeFormatted,
        )
    },
)

/**
 * Adaptive Material 3 Expressive (`M3e`) 4-destination shell for Wenku8 `:app-v2`.
 *
 * Layout adaptation (`02-information-architecture-and-navigation.md` §3):
 * - **Compact width (`< 600.dp`, portrait phones)**: Renders M3e [ShortNavigationBar] at the bottom.
 * - **Medium / Expanded width (`>= 600.dp`, foldables, tablets, landscape)**: Switches seamlessly
 *   to M3e [WideNavigationRail] (collapsed on `600..839.dp`, expanded with labels on `>= 840.dp`)
 *   while preserving active destination state.
 * - **Shared-Element & Hierarchical Motion**: Encloses both the 4-tab home shell and full-screen
 *   sub-destinations in [SharedTransitionLayout] + [AnimatedContent] so the Searchbox pill/input
 *   and Light Novel Cover + Title morph smoothly across screens (and snap in `0ms` in E-Ink mode).
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun AdaptiveMainScaffold(
    preferredHomeDestination: DefaultHomeDestination,
    isNetworkAvailableOnColdStart: Boolean,
    currentThemeMode: Wenku8ThemeMode,
    onThemeModeSelected: (Wenku8ThemeMode) -> Unit,
    onDefaultHomeSelected: (DefaultHomeDestination) -> Unit,
    modifier: Modifier = Modifier,
    userPreferences: Wenku8UserPreferences? = null,
    database: Wenku8Database? = null,
    catalogGateway: WenkuCatalogGateway? = null,
    novelTocSyncRepository: NovelTocSyncRepository? = null,
    relayRouteController: RelayRouteController? = null,
    imageLoadHealthMonitor: ImageLoadHealthMonitor? = null,
    imageRouteRetryEpochOverride: Long = 0L,
    discoveryRepository: DiscoveryRepository? = null,
    userSessionRepository: UserSessionRepository? = null,
    donorEntitlementRepository: DonorEntitlementRepository? = null,
    donorEntryMode: DonorEntryMode = DonorEntryMode.fromConfigValue(),
    onDonorHideAdsChanged: (Boolean) -> Unit = {},
    onDonorInAppUpdateChanged: (Boolean) -> Unit = {},
    onDonorCardCollapsedChanged: (Boolean) -> Unit = {},
    onDonorBadgeNotificationModeChanged: (DonorBadgeNotificationMode) -> Unit = {},
    serverNoticeAndUpdateRepository: ServerNoticeAndUpdateRepository? = null,
    onMarkNoticeSeen: (String) -> Unit = {},
    onMarkUpdateVersionSeen: (Int) -> Unit = {},
    appUpdateCoordinator: AppUpdateCoordinator? = null,
    onLaunchPlayFlexibleUpdate: (() -> Boolean)? = null,
    onOpenDirectUpdateUrl: ((String) -> Unit)? = null,
    storageAndCacheRepository: StorageAndCacheRepository? = null,
    backupArchiveRepository: BackupArchiveRepository? = null,
    reviewsRepository: ReviewsRepository? = null,
    bookshelfRepository: BookshelfRepository? = null,
    novelDetailRepository: NovelDetailRepository? = null,
    novelDownloadRepository: NovelDownloadRepository? = null,
    legacyV1StorageMigrator: LegacyV1StorageMigrator? = null,
    legacyMigrationCoordinator: LegacyMigrationCoordinator? = null,
    isPrivacyOptionsRequired: Boolean = false,
    onOpenPrivacyOptions: () -> Unit = {},
    appLanguage: Wenku8API.AppLanguage = Wenku8API.AppLanguage.SC,
    networkDiagnosticsViewModelFactory: NetworkDiagnosticsViewModel.Factory? = null,
    autoOptimizeConnectionEnabled: Boolean = false,
    onAutoOptimizeConnectionChanged: (Boolean) -> Unit = {},
    onBookshelfViewModeSelected: (BookshelfViewMode) -> Unit = {},
    onBookshelfSortModeSelected: (BookshelfSortMode) -> Unit = {},
    onAppLanguageSelected: (Wenku8API.AppLanguage) -> Unit = {},
    onEinkModeChanged: (Boolean) -> Unit = {},
    onScreenOrientationModeSelected: (AppScreenOrientationMode) -> Unit = {},
    onReaderTypographyChanged: (
        fontSizeSp: Int,
        lineDistanceDp: Int,
        paragraphDistanceDp: Int,
        pageEdgeDistanceDp: Int,
    ) -> Unit = { _, _, _, _ -> },
    onReaderCaptionLayoutChanged: (ReaderCaptionLayoutConfig) -> Unit = {},
    onReaderCustomFontPathChanged: (String) -> Unit = {},
    onReaderCustomBackgroundPathChanged: (String) -> Unit = {},
    onReaderPageTurnModeChanged: (ReaderPageTurnMode) -> Unit = {},
    onReaderColumnModeChanged: (ReaderColumnMode) -> Unit = {},
    onReaderTextJustifyChanged: (Boolean) -> Unit = {},
    onReaderPaperPresetChanged: (ReaderPaperPreset) -> Unit = {},
    onReaderAppearanceChanged: (ReaderAppearanceConfig) -> Unit = {},
    onToggleReaderDayNight: (() -> Unit)? = null,
    onReaderKeepScreenOnChanged: (Boolean) -> Unit = {},
    onReaderEdgeBrightnessDragChanged: (Boolean) -> Unit = {},
    onVolumeKeyPagingChanged: (Boolean) -> Unit = {},
    ttsPreferencesActions: TtsPreferencesActions = TtsPreferencesActions(),
    ttsPlaybackCoordinator: org.mewx.wenku8.tts.TtsPlaybackCoordinator? = null,
    initialOpenReviewsAid: Int = 0,
    initialOpenReviewsTitle: String = "",
    externalReaderLaunchRequest: ReaderLaunchRequest? = null,
    externalOpenBookshelf: Boolean = false,
    externalOpenNovelAid: Int = 0,
    externalOpenActiveTtsReader: Boolean = false,
    onExternalLaunchConsumed: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onNovelClicked: (DiscoveryNovelCardItem) -> Unit = {},
    onOpenReader: (ReaderLaunchRequest) -> Unit = {},
    onOpenNetworkDiagnostics: () -> Unit = {},
    exitBackClockMonoMs: () -> Long = SystemClock::elapsedRealtime,
    readerSessionClockMonoMs: () -> Long = SystemClock::elapsedRealtime,
    readerIoDispatcher: CoroutineDispatcher = Dispatchers.IO,
    readerComputeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    onReaderSessionEndedAnalytics: (aid: Int, durationSec: Long) -> Unit =
        org.mewx.wenku8.util.AnalyticsTracker::logReaderSessionEnd,
    onRequestExitApp: (() -> Unit)? = null,
) {
    val effectivePreferences = userPreferences ?: Wenku8UserPreferences(
        appLanguage = appLanguage,
        themeMode = currentThemeMode,
        einkModeEnabled = currentThemeMode == Wenku8ThemeMode.E_INK,
        defaultHomeDestination = preferredHomeDestination,
        autoOptimizeConnectionEnabled = autoOptimizeConnectionEnabled,
    )

    val initialResolution = rememberSaveable(
        inputs = arrayOf(preferredHomeDestination.name),
        saver = androidx.compose.runtime.saveable.Saver(
            save = { listOf(it.initialDestination.name, it.triggeredOfflineFallbackToBookshelf) },
            restore = { saved ->
                InitialHomeResolution(
                    initialDestination = TopLevelDestination.valueOf(saved[0] as String),
                    triggeredOfflineFallbackToBookshelf = saved[1] as Boolean,
                )
            },
        ),
    ) {
        resolveInitialHomeDestination(
            preferredHome = preferredHomeDestination,
            isNetworkAvailable = isNetworkAvailableOnColdStart,
        )
    }

    var selectedDestination by rememberSaveable {
        mutableStateOf(initialResolution.initialDestination)
    }
    var showOfflineFallbackBanner by rememberSaveable {
        mutableStateOf(initialResolution.triggeredOfflineFallbackToBookshelf)
    }
    val sceneSaveableStateHolder = rememberSaveableStateHolder()
    val homeTabSaveableStateHolder = rememberSaveableStateHolder()

    var localBookshelfViewMode by rememberSaveable(effectivePreferences.bookshelfViewMode) {
        mutableStateOf(effectivePreferences.bookshelfViewMode)
    }
    var localBookshelfSortMode by rememberSaveable(effectivePreferences.bookshelfSortMode) {
        mutableStateOf(effectivePreferences.bookshelfSortMode)
    }
    var bookshelfLocalQuery by rememberSaveable {
        mutableStateOf("")
    }
    var bookshelfActiveFilterKey by rememberSaveable {
        mutableStateOf("all")
    }
    var isSearchStudioOpen by rememberSaveable {
        mutableStateOf(false)
    }
    var searchSessionId by rememberSaveable {
        mutableIntStateOf(0)
    }
    var searchInitialQuery by rememberSaveable {
        mutableStateOf("")
    }
    var searchInitialMode by rememberSaveable {
        mutableStateOf(UnifiedSearchMode.NOVEL_TITLE)
    }
    var activeSearchBarOrigin by rememberSaveable {
        mutableStateOf(Wenku8SharedElementKeys.SEARCH_BAR_DEFAULT_ORIGIN)
    }
    var isNetworkDiagnosticsOpen by rememberSaveable {
        mutableStateOf(false)
    }
    var isLoginBottomSheetOpen by rememberSaveable {
        mutableStateOf(false)
    }
    var isDonorVerificationSheetOpen by rememberSaveable {
        mutableStateOf(false)
    }
    var activeDetailNovelAid by rememberSaveable {
        mutableStateOf(0)
    }
    var activeDetailSharedOrigin by rememberSaveable {
        mutableStateOf(Wenku8SharedElementKeys.NOVEL_DEFAULT_ORIGIN)
    }
    var activeDetailSeedItem by androidx.compose.runtime.remember {
        mutableStateOf<DiscoveryNovelCardItem?>(null)
    }
    var reviewsSessionId by rememberSaveable {
        mutableIntStateOf(0)
    }
    var activeReviewsAid by rememberSaveable {
        mutableStateOf(initialOpenReviewsAid)
    }
    var activeReviewsNovelTitle by rememberSaveable {
        mutableStateOf(initialOpenReviewsTitle)
    }
    var activeReviewThread by rememberSaveable(stateSaver = ReviewThreadCardItemNullableSaver) {
        mutableStateOf<ReviewThreadCardItem?>(null)
    }
    var activeReaderRequest by rememberSaveable(stateSaver = ReaderLaunchRequestNullableSaver) {
        mutableStateOf<ReaderLaunchRequest?>(null)
    }
    var activeFootprintTab by rememberSaveable {
        mutableStateOf<ReadingFootprintTab?>(null)
    }
    var activeProfileSettingsSection by rememberSaveable {
        mutableStateOf<ProfileSettingsSection?>(null)
    }
    var homeTabReselectCounter by androidx.compose.runtime.remember {
        mutableIntStateOf(0)
    }
    var activeCoverLightboxTitle by rememberSaveable {
        mutableStateOf("")
    }
    var activeCoverLightboxUrl by rememberSaveable {
        mutableStateOf("")
    }
    var activeCoverLightboxAnchor by remember {
        mutableStateOf<ArtbookSourceAnchor?>(null)
    }
    var activeCoverLightboxLiveAnchorProvider by remember {
        mutableStateOf<(() -> ArtbookSourceAnchor?)?>(null)
    }
    var isCoverLightboxHidingSourceArtwork by remember {
        mutableStateOf(false)
    }

    val scaffoldLifecycleOwner = LocalLifecycleOwner.current
    val latestReaderSessionClock by rememberUpdatedState(readerSessionClockMonoMs)
    val latestOnReaderSessionEndedAnalytics by rememberUpdatedState(onReaderSessionEndedAnalytics)
    val postReadingAdTracker = remember { PostReadingAdElevationTracker() }
    var postReadingElevationToken by remember {
        mutableStateOf<PostReadingAdElevationToken?>(null)
    }
    var activeReaderAccumulatedForegroundMs by rememberSaveable { mutableLongStateOf(0L) }
    var activeReaderSegmentStartedAtMonoMs by remember { mutableStateOf<Long?>(null) }
    var activeReaderSessionNonce by rememberSaveable { mutableIntStateOf(0) }
    var isHostResumed by remember(scaffoldLifecycleOwner) {
        mutableStateOf(scaffoldLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var hostResumeGeneration by remember { mutableIntStateOf(0) }

    val clearActiveCoverLightbox: () -> Unit = {
        activeCoverLightboxUrl = ""
        activeCoverLightboxTitle = ""
        activeCoverLightboxAnchor = null
        activeCoverLightboxLiveAnchorProvider = null
        isCoverLightboxHidingSourceArtwork = false
    }

    val handleOpenCoverLightbox: (String, String) -> Unit = { title, coverUrl ->
        if (coverUrl.isNotBlank()) {
            activeCoverLightboxTitle = title
            activeCoverLightboxUrl = coverUrl
            activeCoverLightboxAnchor = null
            activeCoverLightboxLiveAnchorProvider = null
            isCoverLightboxHidingSourceArtwork = false
        }
    }

    val handleOpenCoverLightboxWithAnchor: (
        String,
        String,
        ArtbookSourceAnchor?,
        () -> ArtbookSourceAnchor?,
    ) -> Unit = { title, coverUrl, anchor, liveAnchorProvider ->
        if (coverUrl.isNotBlank()) {
            activeCoverLightboxTitle = title
            activeCoverLightboxUrl = coverUrl
            activeCoverLightboxAnchor = anchor
            activeCoverLightboxLiveAnchorProvider = liveAnchorProvider
            isCoverLightboxHidingSourceArtwork = false
        }
    }

    val clearActiveReviewsSession: () -> Unit = {
        if (activeReviewsAid > 0) {
            sceneSaveableStateHolder.removeState(
                ScaffoldSceneState.ReviewList(
                    sessionId = reviewsSessionId,
                    aid = activeReviewsAid,
                    novelTitle = activeReviewsNovelTitle,
                ).saveableKey(),
            )
            activeReviewThread?.let { thread ->
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.ReviewThread(
                        aid = activeReviewsAid,
                        novelTitle = activeReviewsNovelTitle,
                        thread = thread,
                    ).saveableKey(),
                )
            }
        }
        reviewsRepository?.resetThreadListSession()
        activeReviewsAid = 0
        activeReviewsNovelTitle = ""
        activeReviewThread = null
    }

    val handleOpenReviews: (Int, String) -> Unit = { aid, title ->
        clearActiveReviewsSession()
        reviewsSessionId++
        activeReviewsAid = aid
        activeReviewsNovelTitle = title
        activeReviewThread = null
    }

    val handleOpenReader: (ReaderLaunchRequest) -> Unit = { request ->
        onOpenReader(request)
        if (database != null && catalogGateway != null && novelTocSyncRepository != null) {
            clearActiveCoverLightbox()
            val nowMono = latestReaderSessionClock()
            val hostResumedNow = scaffoldLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            isHostResumed = hostResumedNow
            activeReaderAccumulatedForegroundMs = 0L
            activeReaderSegmentStartedAtMonoMs = if (hostResumedNow) nowMono else null
            activeReaderSessionNonce += 1
            postReadingAdTracker.onReaderSessionStarted(
                aid = request.aid,
                nowMonoMs = nowMono,
                isForeground = hostResumedNow,
            )
            val launchSource = when {
                externalReaderLaunchRequest != null -> "widget"
                activeFootprintTab != null -> "footprint"
                activeDetailNovelAid > 0 -> "detail"
                selectedDestination == TopLevelDestination.BOOKSHELF -> "bookshelf"
                else -> "other"
            }
            org.mewx.wenku8.util.AnalyticsTracker.logReaderOpen(
                aid = request.aid,
                cid = request.cid,
                pageTurnMode = effectivePreferences.readerPageTurnMode.name.lowercase(),
                columnMode = effectivePreferences.readerColumnMode.name.lowercase(),
                startWithTts = request.startWithTts,
                source = launchSource,
            )
            activeReaderRequest = request
        }
    }

    LaunchedEffect(
        externalReaderLaunchRequest,
        externalOpenBookshelf,
        externalOpenNovelAid,
        externalOpenActiveTtsReader,
    ) {
        if (externalOpenActiveTtsReader) {
            // Returning via lock-screen / media notification: dismiss covering overlays and bring
            // the active reading session to the foreground WITHOUT recreating an already-open Reader!
            isNetworkDiagnosticsOpen = false
            activeProfileSettingsSection?.let { section ->
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.ProfileSettings(section).saveableKey(),
                )
            }
            activeProfileSettingsSection = null
            isLoginBottomSheetOpen = false
            clearActiveCoverLightbox()

            val ttsState = ttsPlaybackCoordinator?.uiState?.value
            if (ttsState != null && ttsState.isSessionOpen && ttsState.activeAid > 0 && ttsState.activeCid > 0) {
                if (activeReaderRequest?.aid != ttsState.activeAid) {
                    handleOpenReader(
                        ReaderLaunchRequest(
                            aid = ttsState.activeAid,
                            novelTitle = ttsState.novelTitle,
                            vid = ttsState.activeVid,
                            volumeTitle = ttsState.volumeTitle,
                            cid = ttsState.activeCid,
                            chapterTitle = ttsState.chapterTitle,
                            initialParagraphIndex = ttsState.activeBlockIndex.coerceAtLeast(0),
                            startWithTts = false,
                        ),
                    )
                }
            }
            onExternalLaunchConsumed()
        } else if (externalOpenNovelAid > 0) {
            ttsPlaybackCoordinator?.stopAndDismiss()
            if (activeDetailNovelAid > 0 && activeDetailNovelAid != externalOpenNovelAid) {
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.CompactNovelDetail(
                        aid = activeDetailNovelAid,
                        sharedOrigin = activeDetailSharedOrigin,
                    ).saveableKey(),
                )
            }
            if (isSearchStudioOpen) {
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.SearchStudio(
                        sessionId = searchSessionId,
                        initialQuery = searchInitialQuery,
                        initialMode = searchInitialMode,
                        searchBarOrigin = activeSearchBarOrigin,
                    ).saveableKey(),
                )
                discoveryRepository?.resetOnlineSearchSession()
                isSearchStudioOpen = false
                searchInitialQuery = ""
            }
            activeFootprintTab?.let { tab ->
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.ReadingFootprint(tab).saveableKey(),
                )
            }
            activeFootprintTab = null
            activeProfileSettingsSection?.let { section ->
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.ProfileSettings(section).saveableKey(),
                )
            }
            activeProfileSettingsSection = null
            isNetworkDiagnosticsOpen = false
            postReadingAdTracker.resetActiveSession()
            activeReaderAccumulatedForegroundMs = 0L
            activeReaderSegmentStartedAtMonoMs = null
            activeReaderRequest = null
            clearActiveReviewsSession()
            isLoginBottomSheetOpen = false
            clearActiveCoverLightbox()

            if (novelDetailRepository != null &&
                bookshelfRepository != null &&
                novelDownloadRepository != null
            ) {
                activeDetailSeedItem = null
                activeDetailSharedOrigin = Wenku8SharedElementKeys.NOVEL_DEFAULT_ORIGIN
                activeDetailNovelAid = externalOpenNovelAid
            }
            onExternalLaunchConsumed()
        } else if (externalReaderLaunchRequest != null) {
            handleOpenReader(externalReaderLaunchRequest)
            onExternalLaunchConsumed()
        } else if (externalOpenBookshelf) {
            selectedDestination = TopLevelDestination.BOOKSHELF
            onExternalLaunchConsumed()
        }
    }

    val handleOpenSearchWithOrigin: (String) -> Unit = { barOrigin ->
        onOpenSearch()
        if (discoveryRepository != null) {
            if (isSearchStudioOpen) {
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.SearchStudio(
                        sessionId = searchSessionId,
                        initialQuery = searchInitialQuery,
                        initialMode = searchInitialMode,
                        searchBarOrigin = activeSearchBarOrigin,
                    ).saveableKey(),
                )
            }
            discoveryRepository.resetOnlineSearchSession()
            searchSessionId++
            activeSearchBarOrigin = barOrigin
            searchInitialQuery = ""
            searchInitialMode = UnifiedSearchMode.NOVEL_TITLE
            isSearchStudioOpen = true
        }
    }

    val handleOpenSearch = {
        val inferredOrigin = if (selectedDestination == TopLevelDestination.BOOKSHELF) {
            Wenku8SharedElementKeys.SEARCH_BAR_BOOKSHELF_ORIGIN
        } else {
            Wenku8SharedElementKeys.SEARCH_BAR_DEFAULT_ORIGIN
        }
        handleOpenSearchWithOrigin(inferredOrigin)
    }

    val handleOpenSearchWithSeed: (String, UnifiedSearchMode) -> Unit = { query, mode ->
        onOpenSearch()
        if (discoveryRepository != null) {
            if (activeDetailNovelAid > 0) {
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.CompactNovelDetail(
                        aid = activeDetailNovelAid,
                        sharedOrigin = activeDetailSharedOrigin,
                    ).saveableKey(),
                )
            }
            if (isSearchStudioOpen) {
                sceneSaveableStateHolder.removeState(
                    ScaffoldSceneState.SearchStudio(
                        sessionId = searchSessionId,
                        initialQuery = searchInitialQuery,
                        initialMode = searchInitialMode,
                        searchBarOrigin = activeSearchBarOrigin,
                    ).saveableKey(),
                )
            }
            discoveryRepository.resetOnlineSearchSession()
            searchSessionId++
            activeDetailNovelAid = 0
            activeDetailSeedItem = null
            activeSearchBarOrigin = if (selectedDestination == TopLevelDestination.BOOKSHELF) {
                Wenku8SharedElementKeys.SEARCH_BAR_BOOKSHELF_ORIGIN
            } else {
                Wenku8SharedElementKeys.SEARCH_BAR_DEFAULT_ORIGIN
            }
            searchInitialQuery = query
            searchInitialMode = mode
            isSearchStudioOpen = true
        }
    }

    val handleNovelClickedWithOrigin: (DiscoveryNovelCardItem, String) -> Unit = { item, origin ->
        onNovelClicked(item)
        if (novelDetailRepository != null && bookshelfRepository != null && novelDownloadRepository != null) {
            activeDetailSeedItem = item
            activeDetailSharedOrigin = origin
            activeDetailNovelAid = item.aid
        }
    }

    val handleNovelClicked: (DiscoveryNovelCardItem) -> Unit = { item ->
        handleNovelClickedWithOrigin(item, Wenku8SharedElementKeys.NOVEL_DEFAULT_ORIGIN)
    }

    val handleContinueReadingClicked: (BookshelfItemModel) -> Unit = { item ->
        val prog = item.readingProgress
        if (prog != null && prog.cid > 0 &&
            database != null && catalogGateway != null && novelTocSyncRepository != null
        ) {
            handleOpenReader(
                ReaderLaunchRequest(
                    aid = item.aid,
                    vid = prog.vid,
                    cid = prog.cid,
                    novelTitle = item.novel.title,
                    volumeTitle = prog.volumeTitle,
                    chapterTitle = prog.chapterTitle,
                    initialParagraphIndex = prog.paragraphIndex,
                    initialCharOffset = prog.charOffset,
                ),
            )
        } else {
            handleNovelClickedWithOrigin(
                DiscoveryNovelCardItem(
                    aid = item.aid,
                    title = item.novel.title,
                    coverUrl = item.coverUrl,
                    author = item.novel.author,
                    bookStatus = item.novel.bookStatus,
                    lastUpdate = item.novel.lastUpdate,
                    tags = item.tags,
                    introShort = item.novel.introShort,
                ),
                Wenku8SharedElementKeys.NOVEL_BOOKSHELF_CAROUSEL_ORIGIN,
            )
        }
    }

    val handleOpenNetworkDiagnostics = {
        onOpenNetworkDiagnostics()
        if (networkDiagnosticsViewModelFactory != null) {
            isNetworkDiagnosticsOpen = true
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isCompactWidth = maxWidth < MediumWindowWidthBreakpoint
        val isExpandedRailWidth = maxWidth >= ExpandedWindowWidthBreakpoint
        val isEink = LocalEinkMode.current
        val showTwoPaneExpandedDetail = maxWidth >= TwoPaneDetailWindowWidthBreakpoint &&
            !isSearchStudioOpen &&
            activeDetailNovelAid > 0 &&
            novelDetailRepository != null &&
            bookshelfRepository != null &&
            novelDownloadRepository != null

        val activeScene: ScaffoldSceneState = when {
            isNetworkDiagnosticsOpen && networkDiagnosticsViewModelFactory != null -> {
                ScaffoldSceneState.NetworkDiagnostics
            }
            activeProfileSettingsSection == ProfileSettingsSection.TTS_SETTINGS -> {
                ScaffoldSceneState.ProfileSettings(ProfileSettingsSection.TTS_SETTINGS)
            }
            activeReaderRequest != null &&
                database != null &&
                catalogGateway != null &&
                novelTocSyncRepository != null -> {
                ScaffoldSceneState.Reader(activeReaderRequest!!)
            }
            activeReviewsAid > 0 && reviewsRepository != null -> {
                val thread = activeReviewThread
                if (thread != null) {
                    ScaffoldSceneState.ReviewThread(
                        aid = activeReviewsAid,
                        novelTitle = activeReviewsNovelTitle,
                        thread = thread,
                    )
                } else {
                    ScaffoldSceneState.ReviewList(
                        sessionId = reviewsSessionId,
                        aid = activeReviewsAid,
                        novelTitle = activeReviewsNovelTitle,
                    )
                }
            }
            activeDetailNovelAid > 0 &&
                !showTwoPaneExpandedDetail &&
                novelDetailRepository != null &&
                bookshelfRepository != null &&
                novelDownloadRepository != null -> {
                ScaffoldSceneState.CompactNovelDetail(
                    aid = activeDetailNovelAid,
                    sharedOrigin = activeDetailSharedOrigin,
                )
            }
            activeFootprintTab != null && database != null -> {
                ScaffoldSceneState.ReadingFootprint(activeFootprintTab!!)
            }
            activeProfileSettingsSection != null -> {
                ScaffoldSceneState.ProfileSettings(activeProfileSettingsSection!!)
            }
            isSearchStudioOpen && discoveryRepository != null -> {
                ScaffoldSceneState.SearchStudio(
                    sessionId = searchSessionId,
                    initialQuery = searchInitialQuery,
                    initialMode = searchInitialMode,
                    searchBarOrigin = activeSearchBarOrigin,
                )
            }
            else -> ScaffoldSceneState.HomeShell
        }

        val activeTelemetryScreenName: String = when {
            activeCoverLightboxUrl.isNotBlank() -> "ArtbookLightboxOverlay"
            isDonorVerificationSheetOpen -> "DonorVerificationBottomSheet"
            isLoginBottomSheetOpen -> "AccountLoginBottomSheet"
            else -> when (val s = activeScene) {
                ScaffoldSceneState.HomeShell -> if (showTwoPaneExpandedDetail && activeDetailNovelAid > 0) {
                    "NovelDetailTwoPaneScreen"
                } else {
                    when (selectedDestination) {
                        TopLevelDestination.LATEST -> "LatestScreen"
                        TopLevelDestination.RANKINGS -> "RankingsScreen"
                        TopLevelDestination.BOOKSHELF -> "BookshelfScreen"
                        TopLevelDestination.PROFILE -> "ProfileAndStudioScreen"
                    }
                }
                is ScaffoldSceneState.SearchStudio -> "UnifiedSearchScreen"
                is ScaffoldSceneState.ReadingFootprint -> "ReadingFootprintScreen"
                is ScaffoldSceneState.ProfileSettings -> "ProfileSettings_${s.section.name}"
                is ScaffoldSceneState.CompactNovelDetail -> "NovelDetailScreen"
                is ScaffoldSceneState.ReviewList -> "ReviewListScreen"
                is ScaffoldSceneState.ReviewThread -> "ReviewThreadScreen"
                is ScaffoldSceneState.Reader -> "UnifiedReaderScreen"
                ScaffoldSceneState.NetworkDiagnostics -> "NetworkDiagnosticsScreen"
            }
        }
        val activeTelemetryNovelAid: Int = when (val s = activeScene) {
            is ScaffoldSceneState.Reader -> s.request.aid
            is ScaffoldSceneState.CompactNovelDetail -> s.aid
            is ScaffoldSceneState.ReviewList -> s.aid
            is ScaffoldSceneState.ReviewThread -> s.aid
            ScaffoldSceneState.HomeShell -> if (showTwoPaneExpandedDetail) activeDetailNovelAid else 0
            else -> 0
        }
        val activeTelemetryChapterCid: Int = (activeScene as? ScaffoldSceneState.Reader)?.request?.cid ?: 0
        LaunchedEffect(activeTelemetryScreenName) {
            org.mewx.wenku8.util.AnalyticsTracker.logScreenView(activeTelemetryScreenName)
        }
        LaunchedEffect(activeTelemetryScreenName, activeTelemetryNovelAid, activeTelemetryChapterCid) {
            org.mewx.wenku8.util.CrashReporter.setScreen(activeTelemetryScreenName, "enter")
            org.mewx.wenku8.util.CrashReporter.setKey(
                org.mewx.wenku8.util.CrashReporter.Keys.NOVEL_AID,
                activeTelemetryNovelAid,
            )
            org.mewx.wenku8.util.CrashReporter.setKey(
                org.mewx.wenku8.util.CrashReporter.Keys.CHAPTER_CID,
                activeTelemetryChapterCid,
            )
        }

        // Preserve v1's classic double-back-to-exit (`MainActivity.exitBy2Click`, 2000ms window).
        // Registered outer-most so inner BackHandlers (child scenes, two-pane detail, bookshelf
        // multi-select/local filter, bottom sheets, and dialogs) always take precedence first.
        val scaffoldContext = LocalContext.current
        val scaffoldCoroutineScope = rememberCoroutineScope()
        val canRequestAds = LocalAdConsentCanRequestAds.current
        val detailReadyBannerCount by ServerSupportBannerPreloader
            .readyCountFlow(InlineBannerPlacement.NOVEL_DETAIL_STANDARD)
            .collectAsStateWithLifecycle()
        // Shared Discovery inline ad pool scoped ABOVE AnimatedContent so navigating into
        // CompactNovelDetail and returning to Latest/Rankings preserves already-displayed feed
        // banners intact with 0ms re-attach and zero refresh.
        val sharedDiscoveryFeedAdPool = rememberDiscoveryFeedInlineAdPool(
            poolScopeKey = "scaffold_discovery_shared",
        )
        val estimatedDetailBannerWidthDp = remember(maxWidth) {
            if (maxWidth >= TwoPaneDetailWindowWidthBreakpoint) {
                ((maxWidth.value - 80f) * 0.56f - 32f).toInt().coerceAtLeast(160)
            } else {
                (maxWidth.value - 32f).toInt().coerceAtLeast(160)
            }
        }
        val estimatedDiscoveryBannerWidthDp = remember(maxWidth, isExpandedRailWidth, showTwoPaneExpandedDetail) {
            when {
                showTwoPaneExpandedDetail ->
                    ((maxWidth.value - 80f) * 0.44f - 32f).toInt().coerceAtLeast(160)
                isExpandedRailWidth ->
                    (maxWidth.value - 80f - 32f).toInt().coerceAtLeast(160)
                else ->
                    (maxWidth.value - 32f).toInt().coerceAtLeast(160)
            }
        }
        val shouldPreloadStandardDetailBanner = canRequestAds && when (activeScene) {
            ScaffoldSceneState.HomeShell ->
                selectedDestination != TopLevelDestination.PROFILE || showTwoPaneExpandedDetail
            is ScaffoldSceneState.SearchStudio,
            is ScaffoldSceneState.ReadingFootprint,
            is ScaffoldSceneState.CompactNovelDetail -> true
            else -> false
        }
        // Priority 1: Always warm Novel Detail standard banners (`bufferSize = 3`) first so opening
        // any book achieves maximum 0ms cache-hit reliability.
        LaunchedEffect(shouldPreloadStandardDetailBanner, estimatedDetailBannerWidthDp) {
            if (!shouldPreloadStandardDetailBanner) return@LaunchedEffect
            withFrameNanos { }
            ServerSupportBannerPreloader.ensurePreloading(
                context = scaffoldContext,
                placement = InlineBannerPlacement.NOVEL_DETAIL_STANDARD,
                availableWidthDp = estimatedDetailBannerWidthDp,
                canRequestAds = canRequestAds,
            )
        }
        val shouldPreloadDiscoveryFeedBanner = canRequestAds &&
            detailReadyBannerCount >= 1 &&
            activeScene == ScaffoldSceneState.HomeShell &&
            (selectedDestination == TopLevelDestination.LATEST ||
                selectedDestination == TopLevelDestination.RANKINGS)
        // Priority 2: Start Discovery feed preloader (`bufferSize = 2`) only after at least one
        // Novel Detail banner is cached so cold-start detail reliability is never starved.
        LaunchedEffect(shouldPreloadDiscoveryFeedBanner, estimatedDiscoveryBannerWidthDp) {
            if (!shouldPreloadDiscoveryFeedBanner) return@LaunchedEffect
            withFrameNanos { }
            ServerSupportBannerPreloader.ensurePreloading(
                context = scaffoldContext,
                placement = InlineBannerPlacement.DISCOVERY_FEED_INLINE,
                availableWidthDp = estimatedDiscoveryBannerWidthDp,
                canRequestAds = canRequestAds,
            )
        }
        val isReaderSceneActive = activeScene is ScaffoldSceneState.Reader
        val latestIsReaderSceneActive by rememberUpdatedState(isReaderSceneActive)
        val latestActiveReaderAid by rememberUpdatedState(activeReaderRequest?.aid ?: 0)

        // Pause both analytics and post-reading ad-elevation timers synchronously at `ON_PAUSE`
        // (before Compose stops rendering frames in the background) and resume at `ON_RESUME` only
        // when the Reader scene is currently visible (#232).
        DisposableEffect(scaffoldLifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE -> {
                        isHostResumed = false
                        val nowMono = latestReaderSessionClock()
                        postReadingAdTracker.onHostPaused(nowMono)
                        activeReaderSegmentStartedAtMonoMs?.let { startedAt ->
                            activeReaderAccumulatedForegroundMs += (nowMono - startedAt).coerceAtLeast(0L)
                            activeReaderSegmentStartedAtMonoMs = null
                        }
                    }
                    Lifecycle.Event.ON_RESUME -> {
                        isHostResumed = true
                        hostResumeGeneration += 1
                        if (latestIsReaderSceneActive && latestActiveReaderAid > 0) {
                            val nowMono = latestReaderSessionClock()
                            if (!postReadingAdTracker.hasActiveSessionFor(latestActiveReaderAid)) {
                                postReadingAdTracker.onReaderSessionStarted(
                                    aid = latestActiveReaderAid,
                                    nowMonoMs = nowMono,
                                    isForeground = true,
                                    initialAccumulatedForegroundMs = activeReaderAccumulatedForegroundMs,
                                )
                            } else {
                                postReadingAdTracker.onHostResumed(nowMono)
                            }
                            if (activeReaderSegmentStartedAtMonoMs == null) {
                                activeReaderSegmentStartedAtMonoMs = nowMono
                            }
                        }
                    }
                    else -> Unit
                }
            }
            scaffoldLifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                scaffoldLifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        // Also pause/resume when temporarily navigating from Reader into TTS Settings or Network
        // Diagnostics overlays (and re-seed `postReadingAdTracker` cleanly after Activity recreation).
        DisposableEffect(isReaderSceneActive, activeReaderRequest?.aid) {
            val aid = activeReaderRequest?.aid ?: 0
            val nowMono = latestReaderSessionClock()
            val hostResumedNow = scaffoldLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            isHostResumed = hostResumedNow
            if (aid > 0) {
                val activeInForeground = isReaderSceneActive && hostResumedNow
                if (!postReadingAdTracker.hasActiveSessionFor(aid)) {
                    postReadingAdTracker.onReaderSessionStarted(
                        aid = aid,
                        nowMonoMs = nowMono,
                        isForeground = activeInForeground,
                        initialAccumulatedForegroundMs = activeReaderAccumulatedForegroundMs,
                    )
                } else if (activeInForeground) {
                    postReadingAdTracker.onHostResumed(nowMono)
                } else {
                    postReadingAdTracker.onHostPaused(nowMono)
                }
                if (activeInForeground) {
                    if (activeReaderSegmentStartedAtMonoMs == null) {
                        activeReaderSegmentStartedAtMonoMs = nowMono
                    }
                } else {
                    activeReaderSegmentStartedAtMonoMs?.let { startedAt ->
                        activeReaderAccumulatedForegroundMs += (nowMono - startedAt).coerceAtLeast(0L)
                        activeReaderSegmentStartedAtMonoMs = null
                    }
                }
            }
            onDispose {}
        }

        // Priority 3: Mid-session one-shot preload (`bufferSize = 1`, total 3+2+1=6) for the 250dp
        // post-reading banner once foreground reading crosses 10 min (outside 30-min cooldown) and
        // Detail already has cached inventory ready.
        LaunchedEffect(
            activeScene,
            activeDetailNovelAid,
            activeReaderSessionNonce,
            isHostResumed,
            hostResumeGeneration,
            canRequestAds,
            detailReadyBannerCount,
        ) {
            if (!isHostResumed ||
                !canRequestAds ||
                activeScene !is ScaffoldSceneState.Reader ||
                activeDetailNovelAid <= 0 ||
                detailReadyBannerCount < 1
            ) {
                return@LaunchedEffect
            }
            val remainingMs = postReadingAdTracker.remainingMsUntilPreloadEligible(
                nowMonoMs = latestReaderSessionClock(),
            ) ?: return@LaunchedEffect
            if (remainingMs > 0L) {
                delay(remainingMs)
            }
            val stillEligible = postReadingAdTracker.remainingMsUntilPreloadEligible(
                nowMonoMs = latestReaderSessionClock(),
            ) == 0L
            if (stillEligible) {
                ServerSupportBannerPreloader.ensurePreloading(
                    context = scaffoldContext,
                    placement = InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE,
                    availableWidthDp = estimatedDetailBannerWidthDp,
                    canRequestAds = canRequestAds,
                )
            }
        }
        var lastExitBackPressMonoMs by remember { mutableLongStateOf(-DOUBLE_BACK_EXIT_WINDOW_MS) }
        var activeExitToast by remember { mutableStateOf<Toast?>(null) }
        val isAtRootHomeShell = activeScene == ScaffoldSceneState.HomeShell &&
            !showTwoPaneExpandedDetail &&
            !isLoginBottomSheetOpen

        val appUpdateUiState: AppUpdateUiState = if (appUpdateCoordinator != null) {
            val state by appUpdateCoordinator.uiState.collectAsStateWithLifecycle()
            state
        } else {
            AppUpdateUiState.Idle
        }
        val pendingAutoUpdatePrompt: AppUpdateAutoPrompt? = if (appUpdateCoordinator != null) {
            val prompt by appUpdateCoordinator.pendingAutoPrompt.collectAsStateWithLifecycle()
            prompt
        } else {
            null
        }
        val showProfileUpdateBadge: Boolean = if (appUpdateCoordinator != null) {
            val badge by appUpdateCoordinator.showProfileUpdateBadge.collectAsStateWithLifecycle()
            badge
        } else {
            false
        }
        val activeServerNotice = if (serverNoticeAndUpdateRepository != null) {
            val notice by serverNoticeAndUpdateRepository.activeNotice.collectAsStateWithLifecycle()
            notice
        } else {
            null
        }
        val donorEntitlementState: DonorEntitlementState = if (donorEntitlementRepository != null) {
            val state by donorEntitlementRepository.state.collectAsStateWithLifecycle()
            state
        } else {
            DonorEntitlementState.Unverified
        }
        val effectiveBadgeMode: DonorBadgeNotificationMode =
            if (donorEntitlementState is DonorEntitlementState.Verified) {
                effectivePreferences.donorBadgeNotificationMode
            } else {
                DonorBadgeNotificationMode.DEFAULT
            }

        var locallyMarkedSeenNoticeHash by rememberSaveable { mutableStateOf("") }
        var firstVisitHighlightedNoticeHash by rememberSaveable { mutableStateOf<String?>(null) }
        var locallyMarkedSeenUpdateVersionCode by rememberSaveable { mutableIntStateOf(0) }
        var lastObservedUpdateVersionCode by rememberSaveable { mutableIntStateOf(0) }
        var firstVisitHighlightUpdateBadge by rememberSaveable { mutableStateOf(false) }
        var firstVisitAutoExpandUpdateNotes by rememberSaveable { mutableStateOf(false) }
        var locallyDismissedVersionlessUpdateBadge by rememberSaveable { mutableStateOf(false) }
        var previousShowProfileUpdateBadge by rememberSaveable { mutableStateOf(false) }

        LaunchedEffect(appUpdateUiState) {
            if (appUpdateUiState is AppUpdateUiState.UpdateAvailable && appUpdateUiState.targetVersionCode > 0) {
                lastObservedUpdateVersionCode = appUpdateUiState.targetVersionCode
            } else if (appUpdateUiState is AppUpdateUiState.UpToDate) {
                lastObservedUpdateVersionCode = 0
            }
        }
        LaunchedEffect(showProfileUpdateBadge) {
            if (showProfileUpdateBadge && !previousShowProfileUpdateBadge) {
                locallyDismissedVersionlessUpdateBadge = false
            }
            previousShowProfileUpdateBadge = showProfileUpdateBadge
        }

        val canRenderNoticeInProfile = serverNoticeAndUpdateRepository != null && activeServerNotice != null
        val canRenderUpdateInProfile = appUpdateCoordinator != null

        val hasUnreadNoticeRaw: Boolean = canRenderNoticeInProfile &&
            activeServerNotice.contentHash.isNotEmpty() &&
            activeServerNotice.contentHash != effectivePreferences.lastSeenNoticeHash &&
            activeServerNotice.contentHash != locallyMarkedSeenNoticeHash

        val pendingUpdateVersionCode: Int = when (appUpdateUiState) {
            is AppUpdateUiState.UpdateAvailable -> appUpdateUiState.targetVersionCode
            AppUpdateUiState.ReadyToInstall -> lastObservedUpdateVersionCode.takeIf { it > 0 }
                ?: effectivePreferences.lastKnownAvailableUpdateVersionCode
                    .takeIf { it > org.mewx.wenku8.BuildConfig.VERSION_CODE }
                ?: 0
            else -> 0
        }

        val hasUpdateSignal: Boolean = canRenderUpdateInProfile &&
            appUpdateUiState !is AppUpdateUiState.UpToDate && (
                showProfileUpdateBadge ||
                    appUpdateUiState is AppUpdateUiState.UpdateAvailable ||
                    appUpdateUiState is AppUpdateUiState.ReadyToInstall
                )

        val effectiveSeenUpdateVersionCode: Int = maxOf(
            effectivePreferences.lastSeenUpdateVersionCode,
            locallyMarkedSeenUpdateVersionCode,
        )

        val hasUnseenUpdateVersion: Boolean = hasUpdateSignal && (
            if (pendingUpdateVersionCode > 0) {
                pendingUpdateVersionCode > effectiveSeenUpdateVersionCode
            } else {
                !locallyDismissedVersionlessUpdateBadge
            }
        )

        val isOnProfileHome = activeScene == ScaffoldSceneState.HomeShell &&
            selectedDestination == TopLevelDestination.PROFILE

        val showNoticeTabBadge: Boolean =
            effectiveBadgeMode != DonorBadgeNotificationMode.OFF && hasUnreadNoticeRaw

        val showUpdateTabBadge: Boolean = when (effectiveBadgeMode) {
            DonorBadgeNotificationMode.DEFAULT -> hasUpdateSignal
            DonorBadgeNotificationMode.SHOW_ONCE -> hasUnseenUpdateVersion
            DonorBadgeNotificationMode.OFF -> false
        }

        val showProfileNavBadge: Boolean = showNoticeTabBadge || showUpdateTabBadge

        var hasTriggeredColdStartUpdateCheck by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(appUpdateCoordinator, isNetworkAvailableOnColdStart) {
            if (appUpdateCoordinator != null &&
                isNetworkAvailableOnColdStart &&
                !hasTriggeredColdStartUpdateCheck
            ) {
                hasTriggeredColdStartUpdateCheck = true
                appUpdateCoordinator.checkForUpdate(isUserInitiated = false)
            }
        }

        LaunchedEffect(
            appUpdateCoordinator,
            activeScene,
            selectedDestination,
            effectiveBadgeMode,
            activeServerNotice?.contentHash,
            hasUnreadNoticeRaw,
            hasUnseenUpdateVersion,
            pendingUpdateVersionCode,
        ) {
            if (activeScene == ScaffoldSceneState.HomeShell &&
                selectedDestination == TopLevelDestination.PROFILE
            ) {
                if (hasUnreadNoticeRaw) {
                    val seenHash = activeServerNotice.contentHash
                    if (effectiveBadgeMode != DonorBadgeNotificationMode.OFF) {
                        firstVisitHighlightedNoticeHash = seenHash
                    }
                    locallyMarkedSeenNoticeHash = seenHash
                    onMarkNoticeSeen(seenHash)
                }
                if (hasUnseenUpdateVersion) {
                    if (effectiveBadgeMode != DonorBadgeNotificationMode.OFF) {
                        firstVisitAutoExpandUpdateNotes = true
                    }
                    if (effectiveBadgeMode == DonorBadgeNotificationMode.SHOW_ONCE) {
                        firstVisitHighlightUpdateBadge = true
                    }
                    if (pendingUpdateVersionCode > 0) {
                        locallyMarkedSeenUpdateVersionCode = pendingUpdateVersionCode
                        onMarkUpdateVersionSeen(pendingUpdateVersionCode)
                    } else {
                        locallyDismissedVersionlessUpdateBadge = true
                    }
                }
            }
        }

        LaunchedEffect(selectedDestination) {
            if (selectedDestination != TopLevelDestination.PROFILE) {
                firstVisitHighlightedNoticeHash = null
                firstVisitHighlightUpdateBadge = false
                firstVisitAutoExpandUpdateNotes = false
            }
        }

        val showUnreadNoticeBadgeInProfile: Boolean =
            effectiveBadgeMode != DonorBadgeNotificationMode.OFF &&
                activeServerNotice != null &&
                serverNoticeAndUpdateRepository != null && (
                    activeServerNotice.contentHash == firstVisitHighlightedNoticeHash ||
                        (isOnProfileHome && hasUnreadNoticeRaw)
                    )
        val autoExpandNoticeInProfile: Boolean = showUnreadNoticeBadgeInProfile

        val showUpdateEntryBadgeInProfile: Boolean = when (effectiveBadgeMode) {
            DonorBadgeNotificationMode.DEFAULT -> hasUpdateSignal
            DonorBadgeNotificationMode.SHOW_ONCE ->
                canRenderUpdateInProfile && (
                    firstVisitHighlightUpdateBadge ||
                        (isOnProfileHome && hasUnseenUpdateVersion)
                    )
            DonorBadgeNotificationMode.OFF -> false
        }
        val autoExpandUpdateNotesInProfile: Boolean =
            effectiveBadgeMode != DonorBadgeNotificationMode.OFF &&
                canRenderUpdateInProfile && (
                    firstVisitAutoExpandUpdateNotes ||
                        (isOnProfileHome && hasUnseenUpdateVersion)
                    )

        val canSurfaceAppUpdatePrompt = isAtRootHomeShell &&
            externalReaderLaunchRequest == null &&
            externalOpenNovelAid <= 0

        LaunchedEffect(appUpdateCoordinator, pendingAutoUpdatePrompt, canSurfaceAppUpdatePrompt) {
            if (appUpdateCoordinator != null &&
                canSurfaceAppUpdatePrompt &&
                pendingAutoUpdatePrompt is AppUpdateAutoPrompt.PlayStoreFlexible
            ) {
                onLaunchPlayFlexibleUpdate?.invoke()
            }
        }

        val updateSnackbarHostState = remember { SnackbarHostState() }
        val imageHealthSnackbarHostState = remember { SnackbarHostState() }
        val liveRouteRetryEpoch: Long = if (relayRouteController != null) {
            val gen by relayRouteController.activeEdgeRouteGeneration.collectAsStateWithLifecycle()
            gen
        } else {
            imageRouteRetryEpochOverride
        }
        val liveAutoRoutingUiState: AutoRoutingModeState? = if (relayRouteController != null) {
            val state by relayRouteController.uiState.collectAsStateWithLifecycle()
            state
        } else {
            null
        }
        val activeImageHealthPrompt: ImageNetworkOptimizationPrompt? = if (imageLoadHealthMonitor != null) {
            val prompt by imageLoadHealthMonitor.activePrompt.collectAsStateWithLifecycle()
            prompt
        } else {
            null
        }
        var isRunningInPlaceOptimization by remember { mutableStateOf(false) }
        var inPlaceOptBaselineEpoch by remember { mutableLongStateOf(0L) }
        val latestLiveRouteRetryEpoch by rememberUpdatedState(liveRouteRetryEpoch)
        val latestAutoRoutingUiState by rememberUpdatedState(liveAutoRoutingUiState)
        val latestActiveScene by rememberUpdatedState(activeScene)
        val isPlayStoreUpdateChannel = appUpdateCoordinator?.isPlayStoreChannel
            ?: (org.mewx.wenku8.BuildConfig.DISTRIBUTION_CHANNEL == "playstore")
        val readyToInstallMessage = stringResource(
            if (isPlayStoreUpdateChannel) {
                R.string.update_ready_to_install
            } else {
                R.string.update_ready_to_install_direct
            },
        )
        val restartInstallLabel = stringResource(
            if (isPlayStoreUpdateChannel) {
                R.string.update_action_restart_install
            } else {
                R.string.update_action_install_now
            },
        )
        val profileBadgeContentDescription = when {
            showUpdateTabBadge && showNoticeTabBadge ->
                stringResource(R.string.profile_badge_notice_and_update_content_desc)
            showUpdateTabBadge ->
                stringResource(R.string.update_badge_content_desc)
            else ->
                stringResource(R.string.notice_badge_content_desc)
        }
        val canShowReadyUpdateSnackbar = appUpdateUiState is AppUpdateUiState.ReadyToInstall &&
            activeScene !is ScaffoldSceneState.Reader

        LaunchedEffect(appUpdateCoordinator) {
            appUpdateCoordinator?.transientNoticeEvent?.collect { messageRes ->
                updateSnackbarHostState.showSnackbar(
                    message = scaffoldContext.getString(messageRes),
                    duration = SnackbarDuration.Short,
                )
            }
        }

        val legacyMigrationProgress = if (legacyMigrationCoordinator != null) {
            val state by legacyMigrationCoordinator.progressFlow.collectAsStateWithLifecycle()
            state
        } else {
            null
        }
        val legacyAutoRecoveryNotice = if (legacyMigrationCoordinator != null) {
            val notice by legacyMigrationCoordinator.autoRecoveryNoticeFlow.collectAsStateWithLifecycle()
            notice
        } else {
            null
        }

        LaunchedEffect(legacyAutoRecoveryNotice, activeScene) {
            val report = legacyAutoRecoveryNotice ?: return@LaunchedEffect
            if (activeScene is ScaffoldSceneState.Reader) return@LaunchedEffect
            val message = if (report.migratedBookshelfNovelsCount == 0 &&
                report.migratedChaptersCount == 0 &&
                report.migratedReadingProgressCount > 0
            ) {
                scaffoldContext.getString(
                    R.string.profile_legacy_auto_recovery_progress_only_snackbar_format,
                    report.migratedReadingProgressCount,
                )
            } else {
                scaffoldContext.getString(
                    R.string.profile_legacy_auto_recovery_snackbar_format,
                    report.migratedReadingProgressCount,
                    report.migratedBookshelfNovelsCount,
                    report.migratedChaptersCount,
                )
            }
            updateSnackbarHostState.showSnackbar(
                message = message,
                duration = SnackbarDuration.Long,
            )
            legacyMigrationCoordinator?.dismissAutoRecoveryNotice()
        }

        LaunchedEffect(canShowReadyUpdateSnackbar, readyToInstallMessage, restartInstallLabel) {
            if (canShowReadyUpdateSnackbar) {
                val snackbarResult = updateSnackbarHostState.showSnackbar(
                    message = readyToInstallMessage,
                    actionLabel = restartInstallLabel,
                    duration = SnackbarDuration.Indefinite,
                )
                if (snackbarResult == SnackbarResult.ActionPerformed) {
                    appUpdateCoordinator?.completeUpdate()
                }
            } else {
                updateSnackbarHostState.currentSnackbarData?.dismiss()
            }
        }

        val shouldDisplayImageHealthPrompt = activeImageHealthPrompt != null &&
            activeScene != ScaffoldSceneState.NetworkDiagnostics &&
            !canShowReadyUpdateSnackbar &&
            !isRunningInPlaceOptimization

        LaunchedEffect(
            shouldDisplayImageHealthPrompt,
            activeImageHealthPrompt?.promptId,
            effectivePreferences.autoOptimizeConnectionEnabled,
        ) {
            if (!shouldDisplayImageHealthPrompt) {
                if (!isRunningInPlaceOptimization) {
                    imageHealthSnackbarHostState.currentSnackbarData?.dismiss()
                }
                return@LaunchedEffect
            }
            val prompt = activeImageHealthPrompt
            val autoOptimizeAlreadyOn = effectivePreferences.autoOptimizeConnectionEnabled ||
                prompt.autoOptimizeAlreadyEnabled
            val messageRes = when (prompt.category) {
                ImageAssetCategory.COVER -> if (autoOptimizeAlreadyOn) {
                    R.string.image_health_cover_failed_already_enabled_prompt
                } else {
                    R.string.image_health_cover_failed_prompt
                }
                ImageAssetCategory.ILLUSTRATION -> if (autoOptimizeAlreadyOn) {
                    R.string.image_health_illustration_failed_already_enabled_prompt
                } else {
                    R.string.image_health_illustration_failed_prompt
                }
            }
            val actionRes = if (autoOptimizeAlreadyOn) {
                R.string.action_network_diagnostics
            } else {
                R.string.image_health_action_enable_optimize
            }
            val result = imageHealthSnackbarHostState.showSnackbar(
                message = scaffoldContext.getString(messageRes),
                actionLabel = scaffoldContext.getString(actionRes),
                withDismissAction = true,
                duration = SnackbarDuration.Indefinite,
            )
            when (result) {
                SnackbarResult.ActionPerformed -> {
                    imageLoadHealthMonitor?.onOptimizationActionTriggered()
                    if (autoOptimizeAlreadyOn) {
                        handleOpenNetworkDiagnostics()
                    } else {
                        inPlaceOptBaselineEpoch = latestLiveRouteRetryEpoch
                        isRunningInPlaceOptimization = true
                        relayRouteController?.onUserToggledAutoOptimize(true)
                        onAutoOptimizeConnectionChanged(true)
                    }
                }
                SnackbarResult.Dismissed -> {
                    if (imageLoadHealthMonitor?.activePrompt?.value?.promptId == prompt.promptId) {
                        imageLoadHealthMonitor.dismissCurrentPromptForSession()
                    }
                }
            }
        }

        LaunchedEffect(isRunningInPlaceOptimization) {
            if (!isRunningInPlaceOptimization) return@LaunchedEffect
            var userDismissedProgress = false
            val progressJob = launch {
                if (latestLiveRouteRetryEpoch <= inPlaceOptBaselineEpoch &&
                    latestActiveScene != ScaffoldSceneState.NetworkDiagnostics
                ) {
                    val progressResult = imageHealthSnackbarHostState.showSnackbar(
                        message = scaffoldContext.getString(R.string.image_health_optimizing_progress),
                        withDismissAction = true,
                        duration = SnackbarDuration.Indefinite,
                    )
                    if (progressResult == SnackbarResult.Dismissed) {
                        userDismissedProgress = true
                    }
                }
            }
            val outcome = withTimeoutOrNull(22_000L) {
                var sawComparing = latestAutoRoutingUiState is AutoRoutingModeState.ComparingConnections
                snapshotFlow { latestLiveRouteRetryEpoch to latestAutoRoutingUiState }
                    .first { (epoch, routingState) ->
                        when {
                            epoch > inPlaceOptBaselineEpoch -> true
                            routingState is AutoRoutingModeState.ComparingConnections -> {
                                sawComparing = true
                                false
                            }
                            routingState is AutoRoutingModeState.OptimizedRouteActive -> true
                            routingState is AutoRoutingModeState.UnavailableStub -> true
                            sawComparing && (
                                routingState is AutoRoutingModeState.EnabledUsingDefault ||
                                    routingState is AutoRoutingModeState.RestoredDefaultAfterFallback ||
                                    routingState is AutoRoutingModeState.DisabledByUser
                                ) -> true
                            else -> false
                        }
                    }
            }
            progressJob.cancel()
            imageHealthSnackbarHostState.currentSnackbarData?.dismiss()
            val activated = (outcome?.first ?: latestLiveRouteRetryEpoch) > inPlaceOptBaselineEpoch ||
                (outcome?.second ?: latestAutoRoutingUiState) is AutoRoutingModeState.OptimizedRouteActive
            try {
                if (latestActiveScene != ScaffoldSceneState.NetworkDiagnostics && !userDismissedProgress) {
                    if (activated) {
                        imageHealthSnackbarHostState.showSnackbar(
                            message = scaffoldContext.getString(R.string.image_health_optimized_reloading),
                            duration = SnackbarDuration.Short,
                        )
                    } else {
                        val fallbackResult = imageHealthSnackbarHostState.showSnackbar(
                            message = scaffoldContext.getString(R.string.image_health_optimize_no_node_found),
                            actionLabel = scaffoldContext.getString(R.string.action_network_diagnostics),
                            withDismissAction = true,
                            duration = SnackbarDuration.Long,
                        )
                        if (fallbackResult == SnackbarResult.ActionPerformed) {
                            handleOpenNetworkDiagnostics()
                        }
                    }
                }
            } finally {
                isRunningInPlaceOptimization = false
            }
        }

        LaunchedEffect(isAtRootHomeShell, selectedDestination) {
            lastExitBackPressMonoMs = -DOUBLE_BACK_EXIT_WINDOW_MS
        }

        BackHandler(enabled = isAtRootHomeShell) {
            val nowMono = exitBackClockMonoMs()
            if (nowMono - lastExitBackPressMonoMs in 0L until DOUBLE_BACK_EXIT_WINDOW_MS) {
                lastExitBackPressMonoMs = -DOUBLE_BACK_EXIT_WINDOW_MS
                activeExitToast?.cancel()
                activeExitToast = null
                if (onRequestExitApp != null) {
                    onRequestExitApp()
                } else {
                    scaffoldContext.findScaffoldHostActivity()?.finish()
                }
            } else {
                lastExitBackPressMonoMs = nowMono
                activeExitToast?.cancel()
                activeExitToast = Toast.makeText(
                    scaffoldContext,
                    scaffoldContext.getText(R.string.press_twice_to_exit),
                    Toast.LENGTH_SHORT,
                ).also { it.show() }
            }
        }

        val isCoverLightboxOpen = activeCoverLightboxUrl.isNotBlank()
        CompositionLocalProvider(LocalImageRouteRetryEpoch provides liveRouteRetryEpoch) {
        val underlyingSceneRouteEpoch = rememberEffectiveRouteRetryEpoch(isOccluded = isCoverLightboxOpen)
        CompositionLocalProvider(
            LocalDiscoveryFeedInlineAdPool provides sharedDiscoveryFeedAdPool,
            LocalImageRouteRetryEpoch provides underlyingSceneRouteEpoch,
        ) {
        Wenku8OptionalSharedTransitionLayout(modifier = Modifier.fillMaxSize()) { sharedTransitionScope ->
            AnimatedContent(
                targetState = activeScene,
                transitionSpec = {
                    val isSearchMorph = initialState is ScaffoldSceneState.SearchStudio ||
                        targetState is ScaffoldSceneState.SearchStudio
                    val isReaderMorph = initialState is ScaffoldSceneState.Reader ||
                        targetState is ScaffoldSceneState.Reader
                    hierarchicalScreenTransform(
                        initialDepth = initialState.depth,
                        targetDepth = targetState.depth,
                        isEinkMode = isEink,
                        isSearchTransition = isSearchMorph,
                        isReaderTransition = isReaderMorph,
                    )
                },
                label = "Wenku8HierarchicalSceneTransition",
                modifier = Modifier.fillMaxSize(),
            ) { scene ->
                sceneSaveableStateHolder.SaveableStateProvider(key = scene.saveableKey()) {
                    ProvideWenku8SharedTransition(
                        sharedTransitionScope = sharedTransitionScope,
                        animatedVisibilityScope = this@AnimatedContent,
                    ) {
                    when (scene) {
                        ScaffoldSceneState.HomeShell -> {
                            if (isCompactWidth) {
                                Scaffold(
                                    contentWindowInsets = WindowInsets.safeDrawing,
                                    bottomBar = {
                                        ShortNavigationBar(
                                            modifier = Modifier
                                                .testTag(MainScaffoldTestTags.COMPACT_SHORT_NAV_BAR)
                                                .einkHairlineBorder(MaterialTheme.shapes.extraSmall),
                                        ) {
                                            TopLevelDestination.entries.forEach { destination ->
                                                val isSelected = destination == selectedDestination
                                                val labelText = stringResource(destination.labelResId)
                                                ShortNavigationBarItem(
                                                    selected = isSelected,
                                                    onClick = {
                                                        if (destination == selectedDestination) {
                                                            if (destination == TopLevelDestination.BOOKSHELF &&
                                                                bookshelfLocalQuery.isNotEmpty()
                                                            ) {
                                                                bookshelfLocalQuery = ""
                                                            }
                                                            homeTabReselectCounter++
                                                        } else {
                                                            selectedDestination = destination
                                                        }
                                                    },
                                                    icon = {
                                                        val navIcon: @Composable () -> Unit = {
                                                            Icon(
                                                                imageVector = if (isSelected) {
                                                                    destination.selectedIcon
                                                                } else {
                                                                    destination.unselectedIcon
                                                                },
                                                                contentDescription = labelText,
                                                            )
                                                        }
                                                        if (destination == TopLevelDestination.PROFILE &&
                                                            showProfileNavBadge
                                                        ) {
                                                            BadgedBox(
                                                                badge = {
                                                                    Badge(
                                                                        modifier = Modifier
                                                                            .testTag(MainScaffoldTestTags.PROFILE_UPDATE_BADGE)
                                                                            .semantics {
                                                                                contentDescription = profileBadgeContentDescription
                                                                            },
                                                                    )
                                                                },
                                                            ) {
                                                                navIcon()
                                                            }
                                                        } else {
                                                            navIcon()
                                                        }
                                                    },
                                                    label = {
                                                        Text(
                                                            text = labelText,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    },
                                                    modifier = Modifier.testTag(
                                                        MainScaffoldTestTags.NAV_ITEM_PREFIX + destination.routeKey,
                                                    ),
                                                )
                                            }
                                        }
                                    },
                                ) { innerPadding ->
                                    AnimatedContent(
                                        targetState = selectedDestination,
                                        transitionSpec = {
                                            Wenku8ScreenTransitions.topLevelTabTransform(
                                                initialOrdinal = initialState.ordinal,
                                                targetOrdinal = targetState.ordinal,
                                                isEinkMode = isEink,
                                            )
                                        },
                                        label = "Wenku8CompactTabTransition",
                                        modifier = Modifier.fillMaxSize(),
                                    ) { destination ->
                                        homeTabSaveableStateHolder.SaveableStateProvider(
                                            key = "home_tab_${destination.routeKey}",
                                        ) {
                                            MainDestinationBody(
                                                selectedDestination = destination,
                                                reselectScrollToTopTrigger = homeTabReselectCounter,
                                                showOfflineFallbackBanner = showOfflineFallbackBanner,
                                                onDismissOfflineBanner = { showOfflineFallbackBanner = false },
                                                preferences = effectivePreferences,
                                                onThemeModeSelected = onThemeModeSelected,
                                                onDefaultHomeSelected = onDefaultHomeSelected,
                                                onScreenOrientationModeSelected = onScreenOrientationModeSelected,
                                                onAutoOptimizeConnectionChanged = onAutoOptimizeConnectionChanged,
                                                onAppLanguageSelected = onAppLanguageSelected,
                                                onEinkModeChanged = onEinkModeChanged,
                                                onReaderTypographyChanged = onReaderTypographyChanged,
                                                onReaderCaptionLayoutChanged = onReaderCaptionLayoutChanged,
                                                onReaderAppearanceChanged = onReaderAppearanceChanged,
                                                onReaderCustomFontPathChanged = onReaderCustomFontPathChanged,
                                                onReaderCustomBackgroundPathChanged = onReaderCustomBackgroundPathChanged,
                                                onReaderTextJustifyChanged = onReaderTextJustifyChanged,
                                                onVolumeKeyPagingChanged = onVolumeKeyPagingChanged,
                                                ttsPreferencesActions = ttsPreferencesActions,
                                                database = database,
                                                relayRouteController = relayRouteController,
                                                discoveryRepository = discoveryRepository,
                                                userSessionRepository = userSessionRepository,
                                                donorEntitlementRepository = donorEntitlementRepository,
                                                donorEntryMode = donorEntryMode,
                                                onDonorHideAdsChanged = onDonorHideAdsChanged,
                                                onDonorInAppUpdateChanged = onDonorInAppUpdateChanged,
                                                onDonorCardCollapsedChanged = onDonorCardCollapsedChanged,
                                                onDonorBadgeNotificationModeChanged = onDonorBadgeNotificationModeChanged,
                                                onOpenDonorVerificationSheet = { isDonorVerificationSheetOpen = true },
                                                serverNoticeAndUpdateRepository = serverNoticeAndUpdateRepository,
                                                appUpdateCoordinator = appUpdateCoordinator,
                                                showUnreadNoticeBadge = showUnreadNoticeBadgeInProfile,
                                                autoExpandNotice = autoExpandNoticeInProfile,
                                                showUpdateEntryBadge = showUpdateEntryBadgeInProfile,
                                                autoExpandUpdateNotes = autoExpandUpdateNotesInProfile,
                                                storageAndCacheRepository = storageAndCacheRepository,
                                                backupArchiveRepository = backupArchiveRepository,
                                                bookshelfRepository = bookshelfRepository,
                                                bookshelfViewMode = localBookshelfViewMode,
                                                onBookshelfViewModeSelected = { mode ->
                                                    localBookshelfViewMode = mode
                                                    onBookshelfViewModeSelected(mode)
                                                },
                                                bookshelfSortMode = localBookshelfSortMode,
                                                onBookshelfSortModeSelected = { sort ->
                                                    localBookshelfSortMode = sort
                                                    onBookshelfSortModeSelected(sort)
                                                },
                                                bookshelfLocalQuery = bookshelfLocalQuery,
                                                onBookshelfLocalQueryChanged = { bookshelfLocalQuery = it },
                                                bookshelfActiveFilterKey = bookshelfActiveFilterKey,
                                                onBookshelfActiveFilterKeyChanged = { bookshelfActiveFilterKey = it },
                                                legacyV1StorageMigrator = legacyV1StorageMigrator,
                                                legacyMigrationCoordinator = legacyMigrationCoordinator,
                                                appLanguage = appLanguage,
                                                onOpenSearch = handleOpenSearch,
                                                onOpenSearchWithOrigin = handleOpenSearchWithOrigin,
                                                onOpenSearchWithSeed = handleOpenSearchWithSeed,
                                                onOpenLoginSheet = { isLoginBottomSheetOpen = true },
                                                onOpenReadingFootprint = { tab -> activeFootprintTab = tab },
                                                onOpenProfileSettingsSection = { section ->
                                                    org.mewx.wenku8.util.AnalyticsTracker.logSettingsSectionOpen(
                                                        section = section.name,
                                                        entryPoint = "profile_menu",
                                                    )
                                                    activeProfileSettingsSection = section
                                                },
                                                onNovelClicked = handleNovelClicked,
                                                onNovelClickedWithOrigin = handleNovelClickedWithOrigin,
                                                onContinueReadingClicked = handleContinueReadingClicked,
                                                onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                                contentPadding = innerPadding,
                                            )
                                        }
                                    }
                                }
                            } else {
                                val shouldExpandRail = isExpandedRailWidth && !showTwoPaneExpandedDetail
                                val railState = rememberWideNavigationRailState(
                                    initialValue = if (shouldExpandRail) {
                                        WideNavigationRailValue.Expanded
                                    } else {
                                        WideNavigationRailValue.Collapsed
                                    },
                                )
                                LaunchedEffect(shouldExpandRail) {
                                    if (shouldExpandRail) {
                                        railState.expand()
                                    } else {
                                        railState.collapse()
                                    }
                                }
                                Row(modifier = Modifier.fillMaxSize()) {
                                    WideNavigationRail(
                                        state = railState,
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .testTag(MainScaffoldTestTags.EXPANDED_WIDE_NAV_RAIL)
                                            .einkHairlineBorder(MaterialTheme.shapes.extraSmall),
                                    ) {
                                        TopLevelDestination.entries.forEach { destination ->
                                            val isSelected = destination == selectedDestination
                                            val labelText = stringResource(destination.labelResId)
                                            WideNavigationRailItem(
                                                railExpanded = railState.targetValue == WideNavigationRailValue.Expanded,
                                                selected = isSelected,
                                                onClick = {
                                                    if (destination == selectedDestination) {
                                                        if (destination == TopLevelDestination.BOOKSHELF &&
                                                            bookshelfLocalQuery.isNotEmpty()
                                                        ) {
                                                            bookshelfLocalQuery = ""
                                                        }
                                                        homeTabReselectCounter++
                                                    } else {
                                                        selectedDestination = destination
                                                        activeDetailNovelAid = 0
                                                        activeDetailSeedItem = null
                                                    }
                                                },
                                                icon = {
                                                    val navIcon: @Composable () -> Unit = {
                                                        Icon(
                                                            imageVector = if (isSelected) {
                                                                destination.selectedIcon
                                                            } else {
                                                                destination.unselectedIcon
                                                            },
                                                            contentDescription = labelText,
                                                        )
                                                    }
                                                    if (destination == TopLevelDestination.PROFILE &&
                                                        showProfileNavBadge
                                                    ) {
                                                        BadgedBox(
                                                            badge = {
                                                                Badge(
                                                                    modifier = Modifier
                                                                        .testTag(MainScaffoldTestTags.PROFILE_UPDATE_BADGE)
                                                                        .semantics {
                                                                            contentDescription = profileBadgeContentDescription
                                                                        },
                                                                )
                                                            },
                                                        ) {
                                                            navIcon()
                                                        }
                                                    } else {
                                                        navIcon()
                                                    }
                                                },
                                                label = {
                                                    Text(
                                                        text = labelText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                                modifier = Modifier.testTag(
                                                    MainScaffoldTestTags.NAV_ITEM_PREFIX + destination.routeKey,
                                                ),
                                            )
                                        }
                                    }

                                    Scaffold(
                                        modifier = Modifier.weight(if (showTwoPaneExpandedDetail) 0.44f else 1f),
                                        contentWindowInsets = WindowInsets.safeDrawing.only(
                                            WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.End,
                                        ),
                                    ) { innerPadding ->
                                        AnimatedContent(
                                            targetState = selectedDestination,
                                            transitionSpec = {
                                                Wenku8ScreenTransitions.topLevelTabTransform(
                                                    initialOrdinal = initialState.ordinal,
                                                    targetOrdinal = targetState.ordinal,
                                                    isEinkMode = isEink,
                                                )
                                            },
                                            label = "Wenku8ExpandedTabTransition",
                                            modifier = Modifier.fillMaxSize(),
                                        ) { destination ->
                                            homeTabSaveableStateHolder.SaveableStateProvider(
                                                key = "home_tab_${destination.routeKey}",
                                            ) {
                                                MainDestinationBody(
                                                    selectedDestination = destination,
                                                    reselectScrollToTopTrigger = homeTabReselectCounter,
                                                    showOfflineFallbackBanner = showOfflineFallbackBanner,
                                                    onDismissOfflineBanner = { showOfflineFallbackBanner = false },
                                                    preferences = effectivePreferences,
                                                    onThemeModeSelected = onThemeModeSelected,
                                                    onDefaultHomeSelected = onDefaultHomeSelected,
                                                    onScreenOrientationModeSelected = onScreenOrientationModeSelected,
                                                    onAutoOptimizeConnectionChanged = onAutoOptimizeConnectionChanged,
                                                    onAppLanguageSelected = onAppLanguageSelected,
                                                    onEinkModeChanged = onEinkModeChanged,
                                                    onReaderTypographyChanged = onReaderTypographyChanged,
                                                    onReaderCaptionLayoutChanged = onReaderCaptionLayoutChanged,
                                                    onReaderAppearanceChanged = onReaderAppearanceChanged,
                                                    onReaderCustomFontPathChanged = onReaderCustomFontPathChanged,
                                                    onReaderCustomBackgroundPathChanged = onReaderCustomBackgroundPathChanged,
                                                    onReaderTextJustifyChanged = onReaderTextJustifyChanged,
                                                    onVolumeKeyPagingChanged = onVolumeKeyPagingChanged,
                                                    ttsPreferencesActions = ttsPreferencesActions,
                                                    database = database,
                                                    relayRouteController = relayRouteController,
                                                    discoveryRepository = discoveryRepository,
                                                    userSessionRepository = userSessionRepository,
                                                    donorEntitlementRepository = donorEntitlementRepository,
                                                    donorEntryMode = donorEntryMode,
                                                    onDonorHideAdsChanged = onDonorHideAdsChanged,
                                                    onDonorInAppUpdateChanged = onDonorInAppUpdateChanged,
                                                    onDonorCardCollapsedChanged = onDonorCardCollapsedChanged,
                                                    onDonorBadgeNotificationModeChanged = onDonorBadgeNotificationModeChanged,
                                                    onOpenDonorVerificationSheet = { isDonorVerificationSheetOpen = true },
                                                    serverNoticeAndUpdateRepository = serverNoticeAndUpdateRepository,
                                                    appUpdateCoordinator = appUpdateCoordinator,
                                                    showUnreadNoticeBadge = showUnreadNoticeBadgeInProfile,
                                                    autoExpandNotice = autoExpandNoticeInProfile,
                                                    showUpdateEntryBadge = showUpdateEntryBadgeInProfile,
                                                    autoExpandUpdateNotes = autoExpandUpdateNotesInProfile,
                                                    storageAndCacheRepository = storageAndCacheRepository,
                                                    backupArchiveRepository = backupArchiveRepository,
                                                    bookshelfRepository = bookshelfRepository,
                                                    bookshelfViewMode = localBookshelfViewMode,
                                                    onBookshelfViewModeSelected = { mode ->
                                                        localBookshelfViewMode = mode
                                                        onBookshelfViewModeSelected(mode)
                                                    },
                                                    bookshelfSortMode = localBookshelfSortMode,
                                                    onBookshelfSortModeSelected = { sort ->
                                                        localBookshelfSortMode = sort
                                                        onBookshelfSortModeSelected(sort)
                                                    },
                                                    bookshelfLocalQuery = bookshelfLocalQuery,
                                                    onBookshelfLocalQueryChanged = { bookshelfLocalQuery = it },
                                                    bookshelfActiveFilterKey = bookshelfActiveFilterKey,
                                                    onBookshelfActiveFilterKeyChanged = { bookshelfActiveFilterKey = it },
                                                    legacyV1StorageMigrator = legacyV1StorageMigrator,
                                                    legacyMigrationCoordinator = legacyMigrationCoordinator,
                                                    appLanguage = appLanguage,
                                                    onOpenSearch = handleOpenSearch,
                                                    onOpenSearchWithOrigin = handleOpenSearchWithOrigin,
                                                    onOpenSearchWithSeed = handleOpenSearchWithSeed,
                                                    onOpenLoginSheet = { isLoginBottomSheetOpen = true },
                                                    onOpenReadingFootprint = { tab -> activeFootprintTab = tab },
                                                    onOpenProfileSettingsSection = { section ->
                                                        org.mewx.wenku8.util.AnalyticsTracker.logSettingsSectionOpen(
                                                            section = section.name,
                                                            entryPoint = "profile_menu",
                                                        )
                                                        activeProfileSettingsSection = section
                                                    },
                                                    onNovelClicked = handleNovelClicked,
                                                    onNovelClickedWithOrigin = handleNovelClickedWithOrigin,
                                                    onContinueReadingClicked = handleContinueReadingClicked,
                                                    onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                                    contentPadding = innerPadding,
                                                )
                                            }
                                        }
                                    }

                                    AnimatedVisibility(
                                        visible = showTwoPaneExpandedDetail,
                                        enter = if (isEink) {
                                            androidx.compose.animation.EnterTransition.None
                                        } else {
                                            fadeIn(tween(180)) + slideInHorizontally(
                                                animationSpec = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 420f),
                                                initialOffsetX = { it / 6 },
                                            )
                                        },
                                        exit = if (isEink) {
                                            androidx.compose.animation.ExitTransition.None
                                        } else {
                                            fadeOut(tween(140)) + slideOutHorizontally(
                                                animationSpec = spring<IntOffset>(dampingRatio = 0.9f, stiffness = 420f),
                                                targetOffsetX = { it / 6 },
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(0.56f)
                                            .fillMaxHeight(),
                                    ) {
                                        if (novelDetailRepository != null &&
                                            bookshelfRepository != null &&
                                            novelDownloadRepository != null &&
                                            activeDetailNovelAid > 0
                                        ) {
                                            val activeElevation = postReadingElevationToken?.takeIf {
                                                it.isFreshAt(SystemClock.elapsedRealtime())
                                            }
                                            NovelDetailScreen(
                                                aid = activeDetailNovelAid,
                                                novelDetailRepository = novelDetailRepository,
                                                bookshelfRepository = bookshelfRepository,
                                                novelDownloadRepository = novelDownloadRepository,
                                                appLanguage = appLanguage,
                                                seedDiscoveryItem = activeDetailSeedItem?.takeIf {
                                                    it.aid == activeDetailNovelAid
                                                },
                                                sharedTransitionOrigin = activeDetailSharedOrigin,
                                                showBackButton = true,
                                                onNavigateBack = {
                                                    if (activeElevation != null) {
                                                        postReadingElevationToken = null
                                                    }
                                                    activeDetailNovelAid = 0
                                                    activeDetailSeedItem = null
                                                },
                                                onOpenReader = handleOpenReader,
                                                onOpenReviews = handleOpenReviews,
                                                onAuthorClicked = { author ->
                                                    handleOpenSearchWithSeed(author, UnifiedSearchMode.AUTHOR_NAME)
                                                },
                                                onTagClicked = { tag ->
                                                    handleOpenSearchWithSeed(tag, UnifiedSearchMode.NOVEL_TITLE)
                                                },
                                                onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                                onOpenCoverLightbox = handleOpenCoverLightbox,
                                                onOpenCoverLightboxWithAnchor = handleOpenCoverLightboxWithAnchor,
                                                isExternalCoverLightboxHidingArtwork = activeCoverLightboxUrl.isNotBlank() &&
                                                    isCoverLightboxHidingSourceArtwork,
                                                bannerPlacement = if (activeElevation != null) {
                                                    InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE
                                                } else {
                                                    InlineBannerPlacement.NOVEL_DETAIL_STANDARD
                                                },
                                                bannerRequestNonce = activeElevation?.nonce ?: 0,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        is ScaffoldSceneState.SearchStudio -> {
                            if (discoveryRepository != null) {
                                UnifiedSearchScreen(
                                    discoveryRepository = discoveryRepository,
                                    appLanguage = appLanguage,
                                    initialQuery = scene.initialQuery,
                                    initialMode = scene.initialMode,
                                    searchBarSharedOrigin = scene.searchBarOrigin,
                                    onNavigateBack = {
                                        sceneSaveableStateHolder.removeState(scene.saveableKey())
                                        discoveryRepository.resetOnlineSearchSession()
                                        isSearchStudioOpen = false
                                        searchInitialQuery = ""
                                    },
                                    onNovelClicked = handleNovelClicked,
                                    onNovelClickedWithOrigin = handleNovelClickedWithOrigin,
                                    onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                )
                            }
                        }

                        is ScaffoldSceneState.ReadingFootprint -> {
                            if (database != null) {
                                ReadingFootprintScreen(
                                    database = database,
                                    initialTab = scene.initialTab,
                                    onNavigateBack = {
                                        sceneSaveableStateHolder.removeState(scene.saveableKey())
                                        activeFootprintTab = null
                                    },
                                    onOpenReader = handleOpenReader,
                                    onOpenNovelDetail = { item ->
                                        if (isExpandedRailWidth) {
                                            sceneSaveableStateHolder.removeState(scene.saveableKey())
                                            activeFootprintTab = null
                                        }
                                        handleNovelClickedWithOrigin(
                                            item,
                                            Wenku8SharedElementKeys.NOVEL_FOOTPRINT_HISTORY_ORIGIN,
                                        )
                                    },
                                )
                            }
                        }

                        is ScaffoldSceneState.ProfileSettings -> {
                            val isDonorVerified = if (donorEntitlementRepository != null) {
                                val state by donorEntitlementRepository.state.collectAsStateWithLifecycle()
                                state is DonorEntitlementState.Verified
                            } else {
                                false
                            }
                            ProfileSettingsSubscreen(
                                section = scene.section,
                                preferences = effectivePreferences,
                                onNavigateBack = {
                                    sceneSaveableStateHolder.removeState(scene.saveableKey())
                                    activeProfileSettingsSection = null
                                },
                                onThemeModeSelected = { mode ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "theme_mode",
                                        value = mode.name,
                                        source = "profile_settings",
                                    )
                                    onThemeModeSelected(mode)
                                },
                                onDefaultHomeSelected = { dest ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "default_home",
                                        value = dest.name,
                                        source = "profile_settings",
                                    )
                                    onDefaultHomeSelected(dest)
                                },
                                onScreenOrientationModeSelected = { mode ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "screen_orientation",
                                        value = mode.name,
                                        source = "profile_settings",
                                    )
                                    onScreenOrientationModeSelected(mode)
                                },
                                onAppLanguageSelected = { lang ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "app_language",
                                        value = lang.name,
                                        source = "profile_settings",
                                    )
                                    onAppLanguageSelected(lang)
                                },
                                onEinkModeChanged = { enabled ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "eink_mode",
                                        value = enabled.toString(),
                                        source = "profile_settings",
                                    )
                                    onEinkModeChanged(enabled)
                                },
                                onReaderTypographyChanged = { fontSp, lineDp, paraDp, edgeDp ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "typography",
                                        value = "sp${fontSp}_ln${lineDp}_p${paraDp}_m${edgeDp}",
                                        source = "profile_reader_settings",
                                    )
                                    onReaderTypographyChanged(fontSp, lineDp, paraDp, edgeDp)
                                },
                                onReaderCaptionLayoutChanged = { cfg ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "caption_layout",
                                        value = if (cfg.isCustomized) "customized" else "default",
                                        source = "profile_reader_settings",
                                    )
                                    onReaderCaptionLayoutChanged(cfg)
                                },
                                onReaderAppearanceChanged = { cfg ->
                                    val presetValue = if (cfg.isUsingCustomBackground) {
                                        "custom_bg"
                                    } else {
                                        cfg.paperPreset.name
                                    }
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "appearance",
                                        value = presetValue,
                                        source = "profile_reader_settings",
                                    )
                                    onReaderAppearanceChanged(cfg)
                                },
                                onReaderCustomFontPathChanged = { path ->
                                    val fontKind = when {
                                        path.isBlank() -> "system_default"
                                        path == Wenku8UserPreferences.BUILTIN_SERIF_FONT_TOKEN -> "builtin_serif"
                                        else -> "custom_file"
                                    }
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "custom_font",
                                        value = fontKind,
                                        source = "profile_reader_settings",
                                    )
                                    onReaderCustomFontPathChanged(path)
                                },
                                onReaderCustomBackgroundPathChanged = { path ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "custom_bg",
                                        value = if (path.isBlank()) "cleared" else "custom_file",
                                        source = "profile_reader_settings",
                                    )
                                    onReaderCustomBackgroundPathChanged(path)
                                },
                                onVolumeKeyPagingChanged = { enabled ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "volume_key_paging",
                                        value = enabled.toString(),
                                        source = "profile_reader_settings",
                                    )
                                    onVolumeKeyPagingChanged(enabled)
                                },
                                onReaderColumnModeChanged = { mode ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "column_mode",
                                        value = mode.name,
                                        source = "profile_reader_settings",
                                    )
                                    onReaderColumnModeChanged(mode)
                                },
                                onReaderTextJustifyChanged = { enabled ->
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                        setting = "text_justify",
                                        value = enabled.toString(),
                                        source = "profile_reader_settings",
                                    )
                                    onReaderTextJustifyChanged(enabled)
                                },
                                ttsPreferencesActions = ttsPreferencesActions,
                                onBeforeTtsPreviewSpeak = {
                                    ttsPlaybackCoordinator?.pauseForAudition()
                                },
                                storageAndCacheRepository = storageAndCacheRepository,
                                backupArchiveRepository = backupArchiveRepository,
                                legacyV1StorageMigrator = legacyV1StorageMigrator,
                                legacyMigrationCoordinator = legacyMigrationCoordinator,
                                isPlayStoreChannel = appUpdateCoordinator?.isPlayStoreChannel
                                    ?: (org.mewx.wenku8.BuildConfig.DISTRIBUTION_CHANNEL == "playstore"),
                                isPrivacyOptionsRequired = isPrivacyOptionsRequired,
                                onOpenPrivacyOptions = onOpenPrivacyOptions,
                                donorEntryMode = donorEntryMode,
                                isDonorVerified = isDonorVerified,
                                onTriggerHiddenDonorVerification = {
                                    if (!isDonorVerified) {
                                        isDonorVerificationSheetOpen = true
                                    }
                                },
                            )
                        }

                        is ScaffoldSceneState.CompactNovelDetail -> {
                            if (novelDetailRepository != null &&
                                bookshelfRepository != null &&
                                novelDownloadRepository != null
                            ) {
                                val activeElevation = postReadingElevationToken?.takeIf {
                                    it.isFreshAt(SystemClock.elapsedRealtime())
                                }
                                NovelDetailScreen(
                                    aid = scene.aid,
                                    novelDetailRepository = novelDetailRepository,
                                    bookshelfRepository = bookshelfRepository,
                                    novelDownloadRepository = novelDownloadRepository,
                                    appLanguage = appLanguage,
                                    seedDiscoveryItem = activeDetailSeedItem?.takeIf { it.aid == scene.aid },
                                    sharedTransitionOrigin = scene.sharedOrigin,
                                    onNavigateBack = {
                                        if (activeElevation != null) {
                                            postReadingElevationToken = null
                                        }
                                        sceneSaveableStateHolder.removeState(scene.saveableKey())
                                        activeDetailNovelAid = 0
                                        activeDetailSeedItem = null
                                    },
                                    onOpenReader = handleOpenReader,
                                    onOpenReviews = handleOpenReviews,
                                    onAuthorClicked = { author ->
                                        handleOpenSearchWithSeed(author, UnifiedSearchMode.AUTHOR_NAME)
                                    },
                                    onTagClicked = { tag ->
                                        handleOpenSearchWithSeed(tag, UnifiedSearchMode.NOVEL_TITLE)
                                    },
                                    onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                    onOpenCoverLightbox = handleOpenCoverLightbox,
                                    onOpenCoverLightboxWithAnchor = handleOpenCoverLightboxWithAnchor,
                                    isExternalCoverLightboxHidingArtwork = activeCoverLightboxUrl.isNotBlank() &&
                                        isCoverLightboxHidingSourceArtwork,
                                    bannerPlacement = if (activeElevation != null) {
                                        InlineBannerPlacement.NOVEL_DETAIL_POST_READING_LARGE
                                    } else {
                                        InlineBannerPlacement.NOVEL_DETAIL_STANDARD
                                    },
                                    bannerRequestNonce = activeElevation?.nonce ?: 0,
                                )
                            }
                        }

                        is ScaffoldSceneState.ReviewList -> {
                            if (reviewsRepository != null) {
                                ReviewListScreen(
                                    aid = scene.aid,
                                    novelTitle = scene.novelTitle,
                                    reviewsRepository = reviewsRepository,
                                    appLanguage = appLanguage,
                                    userSessionRepository = userSessionRepository,
                                    onNavigateBack = clearActiveReviewsSession,
                                    onOpenThread = { thread -> activeReviewThread = thread },
                                    onOpenLoginSheet = { isLoginBottomSheetOpen = true },
                                    onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                )
                            }
                        }

                        is ScaffoldSceneState.ReviewThread -> {
                            if (reviewsRepository != null) {
                                ReviewThreadScreen(
                                    aid = scene.aid,
                                    novelTitle = scene.novelTitle,
                                    thread = scene.thread,
                                    reviewsRepository = reviewsRepository,
                                    appLanguage = appLanguage,
                                    userSessionRepository = userSessionRepository,
                                    onNavigateBack = {
                                        sceneSaveableStateHolder.removeState(scene.saveableKey())
                                        activeReviewThread = null
                                    },
                                    onOpenLoginSheet = { isLoginBottomSheetOpen = true },
                                    onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                )
                            }
                        }

                        is ScaffoldSceneState.Reader -> {
                            if (database != null &&
                                catalogGateway != null &&
                                novelTocSyncRepository != null
                            ) {
                                UnifiedReaderScreen(
                                    launchRequest = scene.request,
                                    database = database,
                                    catalogGateway = catalogGateway,
                                    novelTocSyncRepository = novelTocSyncRepository,
                                    preferences = effectivePreferences,
                                    storageAndCacheRepository = storageAndCacheRepository,
                                    onReaderTypographyChanged = { fontSp, lineDp, paraDp, edgeDp ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "typography",
                                            value = "sp${fontSp}_ln${lineDp}_p${paraDp}_m${edgeDp}",
                                            source = "in_reader_sheet",
                                        )
                                        onReaderTypographyChanged(fontSp, lineDp, paraDp, edgeDp)
                                    },
                                    onReaderCaptionLayoutChanged = { cfg ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "caption_layout",
                                            value = if (cfg.isCustomized) "customized" else "default",
                                            source = "in_reader_sheet",
                                        )
                                        onReaderCaptionLayoutChanged(cfg)
                                    },
                                    onReaderCustomFontPathChanged = { path ->
                                        val fontKind = when {
                                            path.isBlank() -> "system_default"
                                            path == Wenku8UserPreferences.BUILTIN_SERIF_FONT_TOKEN -> "builtin_serif"
                                            else -> "custom_file"
                                        }
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "custom_font",
                                            value = fontKind,
                                            source = "in_reader_sheet",
                                        )
                                        onReaderCustomFontPathChanged(path)
                                    },
                                    onReaderCustomBackgroundPathChanged = { path ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "custom_bg",
                                            value = if (path.isBlank()) "cleared" else "custom_file",
                                            source = "in_reader_sheet",
                                        )
                                        onReaderCustomBackgroundPathChanged(path)
                                    },
                                    onReaderPageTurnModeChanged = { mode ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "page_turn_mode",
                                            value = mode.name,
                                            source = "in_reader_sheet",
                                        )
                                        onReaderPageTurnModeChanged(mode)
                                    },
                                    onReaderColumnModeChanged = { mode ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "column_mode",
                                            value = mode.name,
                                            source = "in_reader_sheet",
                                        )
                                        onReaderColumnModeChanged(mode)
                                    },
                                    onReaderTextJustifyChanged = { enabled ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "text_justify",
                                            value = enabled.toString(),
                                            source = "in_reader_sheet",
                                        )
                                        onReaderTextJustifyChanged(enabled)
                                    },
                                    onScreenOrientationModeSelected = { mode ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "screen_orientation",
                                            value = mode.name,
                                            source = "in_reader_sheet",
                                        )
                                        onScreenOrientationModeSelected(mode)
                                    },
                                    onReaderPaperPresetChanged = { preset ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "paper_preset",
                                            value = preset.name,
                                            source = "in_reader_sheet",
                                        )
                                        onReaderPaperPresetChanged(preset)
                                    },
                                    onReaderAppearanceChanged = { cfg ->
                                        val presetValue = if (cfg.isUsingCustomBackground) {
                                            "custom_bg"
                                        } else {
                                            cfg.paperPreset.name
                                        }
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "appearance",
                                            value = presetValue,
                                            source = "in_reader_sheet",
                                        )
                                        onReaderAppearanceChanged(cfg)
                                    },
                                    onToggleReaderDayNight = onToggleReaderDayNight?.let { toggle ->
                                        {
                                            org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                                setting = "day_night_toggle",
                                                value = if (effectivePreferences.readerAppearanceConfig.isDarkCanvas) "to_day" else "to_night",
                                                source = "in_reader_sheet",
                                            )
                                            toggle()
                                        }
                                    },
                                    onThemeModeSelected = onThemeModeSelected,
                                    onReaderKeepScreenOnChanged = { enabled ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "keep_screen_on",
                                            value = enabled.toString(),
                                            source = "in_reader_sheet",
                                        )
                                        onReaderKeepScreenOnChanged(enabled)
                                    },
                                    onReaderEdgeBrightnessDragChanged = { enabled ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "edge_brightness_drag",
                                            value = enabled.toString(),
                                            source = "in_reader_sheet",
                                        )
                                        onReaderEdgeBrightnessDragChanged(enabled)
                                    },
                                    onVolumeKeyPagingChanged = { enabled ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderSettingChange(
                                            setting = "volume_key_paging",
                                            value = enabled.toString(),
                                            source = "in_reader_sheet",
                                        )
                                        onVolumeKeyPagingChanged(enabled)
                                    },
                                    onTtsSpeechRateChanged = { rate ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logTtsSettingChange(
                                            setting = "speech_rate",
                                            value = "${rate}x",
                                            source = "reader_tts_bar",
                                        )
                                        ttsPreferencesActions.onSpeechRateChanged(rate)
                                    },
                                    onTtsPronunciationRulesChanged = { rules ->
                                        org.mewx.wenku8.util.AnalyticsTracker.logTtsSettingChange(
                                            setting = "pronunciation_rules",
                                            value = rules.size.toString(),
                                            source = "reader_paragraph_menu",
                                        )
                                        ttsPreferencesActions.onPronunciationRulesChanged(rules)
                                    },
                                    onOpenTtsSettings = {
                                        org.mewx.wenku8.util.AnalyticsTracker.logSettingsSectionOpen(
                                            section = ProfileSettingsSection.TTS_SETTINGS.name,
                                            entryPoint = "reader_tts_bar",
                                        )
                                        activeProfileSettingsSection = ProfileSettingsSection.TTS_SETTINGS
                                    },
                                    ttsPlaybackCoordinator = ttsPlaybackCoordinator,
                                    isPlayStoreChannel = appUpdateCoordinator?.isPlayStoreChannel
                                        ?: (org.mewx.wenku8.BuildConfig.DISTRIBUTION_CHANNEL == "playstore"),
                                    onOpenNetworkDiagnostics = handleOpenNetworkDiagnostics,
                                    monotonicClockElapsedMs = latestReaderSessionClock,
                                    ioDispatcher = readerIoDispatcher,
                                    computeDispatcher = readerComputeDispatcher,
                                    onNavigateBack = {
                                        ttsPlaybackCoordinator?.stopIfSessionMatchesNovel(scene.request.aid)
                                        val nowMono = latestReaderSessionClock()
                                        activeReaderSegmentStartedAtMonoMs?.let { startedAt ->
                                            activeReaderAccumulatedForegroundMs += (nowMono - startedAt).coerceAtLeast(0L)
                                            activeReaderSegmentStartedAtMonoMs = null
                                        }
                                        val durationSec = (activeReaderAccumulatedForegroundMs / 1000L)
                                            .coerceAtLeast(0L)
                                        if (durationSec > 0L) {
                                            latestOnReaderSessionEndedAnalytics(
                                                scene.request.aid,
                                                durationSec,
                                            )
                                        }
                                        activeReaderAccumulatedForegroundMs = 0L
                                        postReadingAdTracker.onReaderSessionEnded(
                                            nowMonoMs = nowMono,
                                        )?.let { elevatedToken ->
                                            postReadingElevationToken = elevatedToken
                                        }
                                        sceneSaveableStateHolder.removeState(scene.saveableKey())
                                        activeReaderRequest = null
                                    },
                                )
                            }
                        }

                        ScaffoldSceneState.NetworkDiagnostics -> {
                            if (networkDiagnosticsViewModelFactory != null) {
                                val diagnosticsViewModel: NetworkDiagnosticsViewModel = viewModel(
                                    factory = networkDiagnosticsViewModelFactory,
                                )
                                NetworkDiagnosticsScreen(
                                    viewModel = diagnosticsViewModel,
                                    autoOptimizeEnabled = effectivePreferences.autoOptimizeConnectionEnabled,
                                    onAutoOptimizeChanged = onAutoOptimizeConnectionChanged,
                                    onNavigateBack = {
                                        sceneSaveableStateHolder.removeState(scene.saveableKey())
                                        isNetworkDiagnosticsOpen = false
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

        if (isLoginBottomSheetOpen && userSessionRepository != null) {
            AccountLoginBottomSheet(
                registerPageUrl = userSessionRepository.registerPageUrl,
                onSubmitLogin = { identifier, password ->
                    userSessionRepository.loginWithCredentials(identifier, password)
                },
                onDismiss = { isLoginBottomSheetOpen = false },
                onLoginSuccess = { isLoginBottomSheetOpen = false },
            )
        }

        if (isDonorVerificationSheetOpen && donorEntitlementRepository != null && donorEntryMode.isEnabled) {
            val isPlayChannel = appUpdateCoordinator?.isPlayStoreChannel
                ?: (org.mewx.wenku8.BuildConfig.DISTRIBUTION_CHANNEL == "playstore")
            org.mewx.wenku8.ui.profile.DonorOtpVerificationSheet(
                entryMode = donorEntryMode,
                isPlayStoreChannel = isPlayChannel,
                onRequestOtp = { email ->
                    donorEntitlementRepository.requestOtp(email, appLanguage)
                },
                onVerifyOtp = { email, otp, deviceLabel ->
                    donorEntitlementRepository.verifyOtp(email, otp, deviceLabel)
                },
                onDismiss = { isDonorVerificationSheetOpen = false },
                onActivated = { activated ->
                    isDonorVerificationSheetOpen = false
                    onDonorHideAdsChanged(true)
                    onDonorInAppUpdateChanged(true)
                    onDonorCardCollapsedChanged(false)
                    val msgRes = if (activated.evictedOldestDevice) {
                        R.string.donor_activated_evicted_snackbar
                    } else {
                        R.string.donor_activated_snackbar
                    }
                    scaffoldCoroutineScope.launch {
                        updateSnackbarHostState.showSnackbar(
                            message = scaffoldContext.getString(msgRes),
                            duration = SnackbarDuration.Short,
                        )
                    }
                },
            )
        }

        if (canSurfaceAppUpdatePrompt &&
            pendingAutoUpdatePrompt is AppUpdateAutoPrompt.DirectDownloadDialog &&
            appUpdateCoordinator != null
        ) {
            val localizedNotes = if (appLanguage == Wenku8API.AppLanguage.TC) {
                pendingAutoUpdatePrompt.releaseNotesTc?.takeIf { it.isNotBlank() }
                    ?: pendingAutoUpdatePrompt.releaseNotesSc
            } else {
                pendingAutoUpdatePrompt.releaseNotesSc?.takeIf { it.isNotBlank() }
                    ?: pendingAutoUpdatePrompt.releaseNotesTc
            }
            DirectUpdateAvailableDialog(
                currentVersionCode = pendingAutoUpdatePrompt.currentVersionCode,
                latestVersionCode = pendingAutoUpdatePrompt.targetVersionCode,
                downloadPageUrl = pendingAutoUpdatePrompt.downloadPageUrl,
                versionName = pendingAutoUpdatePrompt.versionName,
                sizeBytes = pendingAutoUpdatePrompt.sizeBytes,
                releaseNotes = localizedNotes,
                supportsInAppDownload = pendingAutoUpdatePrompt.supportsInAppDownload,
                onDismiss = {
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = true)
                    }
                },
                onStartInAppDownload = {
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = true)
                    }
                    appUpdateCoordinator.startDirectUpdateDownload()
                },
                onOpenDownloadUrl = { url ->
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = true)
                    }
                    if (onOpenDirectUpdateUrl != null) {
                        onOpenDirectUpdateUrl(url)
                    } else {
                        openSafeBrowserUrl(scaffoldContext, url)
                    }
                },
            )
        }

        if (activeScene !is ScaffoldSceneState.Reader &&
            pendingAutoUpdatePrompt is AppUpdateAutoPrompt.InstallPermissionRequired &&
            appUpdateCoordinator != null
        ) {
            InstallPermissionRequiredDialog(
                restrictedByDevicePolicy = pendingAutoUpdatePrompt.restrictedByDevicePolicy,
                fallbackDownloadPageUrl = pendingAutoUpdatePrompt.fallbackDownloadPageUrl,
                onDismiss = {
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = false)
                    }
                },
                onOpenInstallSettings = {
                    appUpdateCoordinator.openInstallPermissionSettings()
                },
                onOpenFallbackUrl = { url ->
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = false)
                    }
                    if (onOpenDirectUpdateUrl != null) {
                        onOpenDirectUpdateUrl(url)
                    } else {
                        openSafeBrowserUrl(scaffoldContext, url)
                    }
                },
            )
        }

        if (activeScene !is ScaffoldSceneState.Reader &&
            pendingAutoUpdatePrompt is AppUpdateAutoPrompt.RequiredUpgradeDialog &&
            appUpdateCoordinator != null
        ) {
            ServerUpgradeRequiredDialog(
                minVersionName = pendingAutoUpdatePrompt.minVersionName,
                targetVersionCode = pendingAutoUpdatePrompt.targetVersionCode,
                isPlayStoreChannel = pendingAutoUpdatePrompt.isPlayStoreChannel,
                downloadPageUrl = pendingAutoUpdatePrompt.downloadPageUrl,
                supportsInAppDownload = pendingAutoUpdatePrompt.supportsInAppDownload,
                onDismiss = {
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = false)
                    }
                },
                onUpgradeAction = {
                    scaffoldCoroutineScope.launch {
                        appUpdateCoordinator.dismissAutoPrompt(suppressForThisVersion = false)
                    }
                    if (pendingAutoUpdatePrompt.isPlayStoreChannel) {
                        openPlayStoreListing(scaffoldContext)
                    } else {
                        val startedInApp = pendingAutoUpdatePrompt.supportsInAppDownload &&
                            appUpdateCoordinator.startDirectUpdateDownload()
                        if (!startedInApp) {
                            val url = pendingAutoUpdatePrompt.downloadPageUrl.orEmpty()
                            if (url.isNotBlank()) {
                                if (onOpenDirectUpdateUrl != null) {
                                    onOpenDirectUpdateUrl(url)
                                } else {
                                    openSafeBrowserUrl(scaffoldContext, url)
                                }
                            }
                        }
                    }
                },
            )
        }

        val isOnStorageSettingsSubscreen = activeScene is ScaffoldSceneState.ProfileSettings &&
            activeScene.section == ProfileSettingsSection.STORAGE_AND_BACKUP
        if (legacyMigrationProgress != null &&
            activeScene !is ScaffoldSceneState.Reader &&
            !isOnStorageSettingsSubscreen
        ) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.large,
                tonalElevation = 3.dp,
                shadowElevation = if (isEink) 0.dp else 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = if (activeScene == ScaffoldSceneState.HomeShell && isCompactWidth) 88.dp else 16.dp,
                    )
                    .fillMaxWidth()
                    .testTag(MainScaffoldTestTags.LEGACY_MIGRATION_PROGRESS_BANNER)
                    .einkHairlineBorder(MaterialTheme.shapes.large),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        val bannerText = if (legacyMigrationProgress.totalChapters > 0) {
                            stringResource(
                                R.string.profile_legacy_migration_running_chapters_format,
                                legacyMigrationProgress.stageDescription,
                                legacyMigrationProgress.processedChapters,
                                legacyMigrationProgress.totalChapters,
                            )
                        } else {
                            stringResource(
                                R.string.profile_legacy_migration_running_format,
                                legacyMigrationProgress.stageDescription,
                            )
                        }
                        Text(
                            text = bannerText,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (legacyMigrationProgress.totalChapters > 0) {
                        LinearProgressIndicator(
                            progress = {
                                (legacyMigrationProgress.processedChapters.toFloat() /
                                    legacyMigrationProgress.totalChapters.toFloat()).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        SnackbarHost(
            hostState = updateSnackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    start = 16.dp,
                    end = 16.dp,
                    bottom = if (activeScene == ScaffoldSceneState.HomeShell && isCompactWidth) 88.dp else 16.dp,
                )
                .testTag(MainScaffoldTestTags.UPDATE_READY_SNACKBAR),
        ) { snackbarData ->
            Snackbar(
                snackbarData = snackbarData,
                modifier = Modifier.einkHairlineBorder(MaterialTheme.shapes.small),
            )
        }

        if (activeCoverLightboxUrl.isNotBlank()) {
            ArtbookLightboxOverlay(
                novelTitle = activeCoverLightboxTitle,
                chapterTitle = activeCoverLightboxTitle,
                imageUrls = listOf(activeCoverLightboxUrl),
                subtitleOverride = stringResource(R.string.detail_cover_lightbox_subtitle),
                isSingleImagePreview = true,
                saveFileNameSuffix = "cover",
                sourceAnchor = activeCoverLightboxAnchor,
                returnAnchorProvider = { _, _ ->
                    activeCoverLightboxLiveAnchorProvider?.invoke() ?: activeCoverLightboxAnchor
                },
                onActiveHiddenImageChanged = { hiddenIndex, _ ->
                    isCoverLightboxHidingSourceArtwork = hiddenIndex != null
                },
                onDismiss = clearActiveCoverLightbox,
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (activeScene != ScaffoldSceneState.NetworkDiagnostics) {
            SnackbarHost(
                hostState = imageHealthSnackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = if (activeScene == ScaffoldSceneState.HomeShell && isCompactWidth) 88.dp else 16.dp,
                    )
                    .testTag(MainScaffoldTestTags.IMAGE_HEALTH_OPTIMIZE_SNACKBAR),
            ) { snackbarData ->
                Snackbar(
                    snackbarData = snackbarData,
                    modifier = Modifier.einkHairlineBorder(MaterialTheme.shapes.small),
                )
            }
        }
        }
    }
}

@Composable
private fun MainDestinationBody(
    selectedDestination: TopLevelDestination,
    reselectScrollToTopTrigger: Int,
    showOfflineFallbackBanner: Boolean,
    onDismissOfflineBanner: () -> Unit,
    preferences: Wenku8UserPreferences,
    onThemeModeSelected: (Wenku8ThemeMode) -> Unit,
    onDefaultHomeSelected: (DefaultHomeDestination) -> Unit,
    onScreenOrientationModeSelected: (AppScreenOrientationMode) -> Unit,
    onAutoOptimizeConnectionChanged: (Boolean) -> Unit,
    onAppLanguageSelected: (Wenku8API.AppLanguage) -> Unit,
    onEinkModeChanged: (Boolean) -> Unit,
    onReaderTypographyChanged: (
        fontSizeSp: Int,
        lineDistanceDp: Int,
        paragraphDistanceDp: Int,
        pageEdgeDistanceDp: Int,
    ) -> Unit,
    onReaderCaptionLayoutChanged: (ReaderCaptionLayoutConfig) -> Unit = {},
    onReaderAppearanceChanged: (ReaderAppearanceConfig) -> Unit = {},
    onReaderCustomFontPathChanged: (String) -> Unit,
    onReaderCustomBackgroundPathChanged: (String) -> Unit,
    onReaderTextJustifyChanged: (Boolean) -> Unit = {},
    onVolumeKeyPagingChanged: (Boolean) -> Unit,
    ttsPreferencesActions: TtsPreferencesActions,
    database: Wenku8Database?,
    relayRouteController: RelayRouteController?,
    discoveryRepository: DiscoveryRepository?,
    userSessionRepository: UserSessionRepository?,
    donorEntitlementRepository: DonorEntitlementRepository?,
    donorEntryMode: DonorEntryMode,
    onDonorHideAdsChanged: (Boolean) -> Unit,
    onDonorInAppUpdateChanged: (Boolean) -> Unit,
    onDonorCardCollapsedChanged: (Boolean) -> Unit,
    onDonorBadgeNotificationModeChanged: (DonorBadgeNotificationMode) -> Unit,
    onOpenDonorVerificationSheet: () -> Unit,
    serverNoticeAndUpdateRepository: ServerNoticeAndUpdateRepository?,
    appUpdateCoordinator: AppUpdateCoordinator?,
    showUnreadNoticeBadge: Boolean = false,
    autoExpandNotice: Boolean = false,
    showUpdateEntryBadge: Boolean = false,
    autoExpandUpdateNotes: Boolean = false,
    storageAndCacheRepository: StorageAndCacheRepository?,
    backupArchiveRepository: BackupArchiveRepository?,
    bookshelfRepository: BookshelfRepository?,
    bookshelfViewMode: BookshelfViewMode,
    onBookshelfViewModeSelected: (BookshelfViewMode) -> Unit,
    bookshelfSortMode: BookshelfSortMode,
    onBookshelfSortModeSelected: (BookshelfSortMode) -> Unit,
    bookshelfLocalQuery: String,
    onBookshelfLocalQueryChanged: (String) -> Unit,
    bookshelfActiveFilterKey: String,
    onBookshelfActiveFilterKeyChanged: (String) -> Unit,
    legacyV1StorageMigrator: LegacyV1StorageMigrator?,
    legacyMigrationCoordinator: LegacyMigrationCoordinator?,
    appLanguage: Wenku8API.AppLanguage,
    onOpenSearch: () -> Unit,
    onOpenSearchWithOrigin: (String) -> Unit,
    onOpenSearchWithSeed: (String, UnifiedSearchMode) -> Unit,
    onOpenLoginSheet: () -> Unit,
    onOpenReadingFootprint: (ReadingFootprintTab) -> Unit,
    onOpenProfileSettingsSection: (ProfileSettingsSection) -> Unit,
    onNovelClicked: (DiscoveryNovelCardItem) -> Unit,
    onNovelClickedWithOrigin: (DiscoveryNovelCardItem, String) -> Unit,
    onContinueReadingClicked: (BookshelfItemModel) -> Unit,
    onOpenNetworkDiagnostics: () -> Unit,
    contentPadding: PaddingValues,
) {
    if (bookshelfRepository != null && selectedDestination == TopLevelDestination.BOOKSHELF) {
        BookshelfScreen(
            bookshelfRepository = bookshelfRepository,
            appLanguage = appLanguage,
            viewMode = bookshelfViewMode,
            onViewModeSelected = onBookshelfViewModeSelected,
            sortMode = bookshelfSortMode,
            onSortModeSelected = onBookshelfSortModeSelected,
            showOfflineFallbackBanner = showOfflineFallbackBanner,
            onDismissOfflineBanner = onDismissOfflineBanner,
            onOpenSearch = {
                onOpenSearchWithOrigin(Wenku8SharedElementKeys.SEARCH_BAR_BOOKSHELF_ORIGIN)
            },
            onOpenOnlineSearch = { rawQuery ->
                val trimmed = rawQuery.trim()
                if (trimmed.isNotEmpty()) {
                    onOpenSearchWithSeed(trimmed, UnifiedSearchMode.NOVEL_TITLE)
                } else {
                    onOpenSearchWithOrigin(Wenku8SharedElementKeys.SEARCH_BAR_BOOKSHELF_ORIGIN)
                }
            },
            onOpenLoginSheet = onOpenLoginSheet,
            onNovelClicked = onNovelClicked,
            onNovelClickedWithOrigin = onNovelClickedWithOrigin,
            onContinueReadingClicked = onContinueReadingClicked,
            localQueryOverride = bookshelfLocalQuery,
            onLocalQueryChanged = onBookshelfLocalQueryChanged,
            activeFilterKeyOverride = bookshelfActiveFilterKey,
            onActiveFilterKeyChanged = onBookshelfActiveFilterKeyChanged,
            reselectScrollToTopTrigger = reselectScrollToTopTrigger,
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .testTag(MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + selectedDestination.routeKey),
        )
        return
    }

    if (discoveryRepository != null && selectedDestination == TopLevelDestination.LATEST) {
        LatestScreen(
            discoveryRepository = discoveryRepository,
            appLanguage = appLanguage,
            onOpenSearch = {
                onOpenSearchWithOrigin(Wenku8SharedElementKeys.SEARCH_BAR_DEFAULT_ORIGIN)
            },
            onNovelClicked = { item ->
                onNovelClickedWithOrigin(item, Wenku8SharedElementKeys.NOVEL_DEFAULT_ORIGIN)
            },
            onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
            reselectScrollToTopTrigger = reselectScrollToTopTrigger,
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .testTag(MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + selectedDestination.routeKey),
        )
        return
    }

    if (discoveryRepository != null && selectedDestination == TopLevelDestination.RANKINGS) {
        RankingsScreen(
            discoveryRepository = discoveryRepository,
            appLanguage = appLanguage,
            onOpenSearch = {
                onOpenSearchWithOrigin(Wenku8SharedElementKeys.SEARCH_BAR_DEFAULT_ORIGIN)
            },
            onNovelClicked = { item ->
                onNovelClickedWithOrigin(item, Wenku8SharedElementKeys.NOVEL_DEFAULT_ORIGIN)
            },
            onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
            reselectScrollToTopTrigger = reselectScrollToTopTrigger,
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .testTag(MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + selectedDestination.routeKey),
        )
        return
    }

    if (selectedDestination == TopLevelDestination.PROFILE) {
        val totalReadingSeconds = if (database != null) {
            val s by database.readingSessionDao()
                .observeTotalReadingSeconds()
                .collectAsStateWithLifecycle(initialValue = 0L)
            s
        } else {
            0L
        }
        val totalCharactersRead = if (database != null) {
            val c by database.readingSessionDao()
                .observeTotalCharactersRead()
                .collectAsStateWithLifecycle(initialValue = 0L)
            c
        } else {
            0L
        }
        val totalBookmarkNotes = if (database != null) {
            val n by database.bookmarkNoteDao()
                .observeTotalBookmarkNoteCount()
                .collectAsStateWithLifecycle(initialValue = 0)
            n
        } else {
            0
        }
        val autoRoutingState = if (relayRouteController != null) {
            val r by relayRouteController.uiState.collectAsStateWithLifecycle()
            r
        } else if (preferences.autoOptimizeConnectionEnabled) {
            AutoRoutingModeState.EnabledUsingDefault
        } else {
            AutoRoutingModeState.DisabledByUser
        }
        val recordedCandidate = if (relayRouteController != null) {
            val rec by relayRouteController.recordedCandidateSummary.collectAsStateWithLifecycle()
            rec
        } else {
            null
        }

        ProfileAndStudioScreen(
            preferences = preferences,
            onThemeModeSelected = onThemeModeSelected,
            onDefaultHomeSelected = onDefaultHomeSelected,
            onScreenOrientationModeSelected = onScreenOrientationModeSelected,
            showOfflineFallbackBanner = showOfflineFallbackBanner,
            onDismissOfflineBanner = onDismissOfflineBanner,
            totalReadingSeconds = totalReadingSeconds,
            totalCharactersRead = totalCharactersRead,
            totalBookmarkNoteCount = totalBookmarkNotes,
            onOpenReadingFootprint = onOpenReadingFootprint,
            autoRoutingState = autoRoutingState,
            recordedCandidate = recordedCandidate,
            onAutoOptimizeConnectionChanged = { enabled ->
                relayRouteController?.onUserToggledAutoOptimize(enabled)
                onAutoOptimizeConnectionChanged(enabled)
            },
            onResetDefaultConnection = {
                relayRouteController?.resetToDefaultAndReevaluate(triggerTournamentNow = false)
            },
            onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
            onAppLanguageSelected = onAppLanguageSelected,
            onEinkModeChanged = onEinkModeChanged,
            onReaderTypographyChanged = onReaderTypographyChanged,
            onReaderCaptionLayoutChanged = onReaderCaptionLayoutChanged,
            onReaderAppearanceChanged = onReaderAppearanceChanged,
            onReaderCustomFontPathChanged = onReaderCustomFontPathChanged,
            onReaderCustomBackgroundPathChanged = onReaderCustomBackgroundPathChanged,
            onReaderTextJustifyChanged = onReaderTextJustifyChanged,
            onVolumeKeyPagingChanged = onVolumeKeyPagingChanged,
            ttsPreferencesActions = ttsPreferencesActions,
            userSessionRepository = userSessionRepository,
            donorEntitlementRepository = donorEntitlementRepository,
            donorEntryMode = donorEntryMode,
            onDonorHideAdsChanged = onDonorHideAdsChanged,
            onDonorInAppUpdateChanged = onDonorInAppUpdateChanged,
            onDonorCardCollapsedChanged = onDonorCardCollapsedChanged,
            onDonorBadgeNotificationModeChanged = onDonorBadgeNotificationModeChanged,
            onOpenDonorVerificationSheet = onOpenDonorVerificationSheet,
            serverNoticeAndUpdateRepository = serverNoticeAndUpdateRepository,
            appUpdateCoordinator = appUpdateCoordinator,
            showUnreadNoticeBadge = showUnreadNoticeBadge,
            autoExpandNotice = autoExpandNotice,
            showUpdateEntryBadge = showUpdateEntryBadge,
            autoExpandUpdateNotes = autoExpandUpdateNotes,
            storageAndCacheRepository = storageAndCacheRepository,
            backupArchiveRepository = backupArchiveRepository,
            legacyV1StorageMigrator = legacyV1StorageMigrator,
            legacyMigrationCoordinator = legacyMigrationCoordinator,
            onOpenLoginSheet = onOpenLoginSheet,
            onOpenSettingsSection = onOpenProfileSettingsSection,
            reselectScrollToTopTrigger = reselectScrollToTopTrigger,
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .testTag(MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + selectedDestination.routeKey),
        )
        return
    }

    val headlineText = when (selectedDestination) {
        TopLevelDestination.BOOKSHELF -> stringResource(R.string.bookshelf_headline)
        TopLevelDestination.LATEST -> stringResource(R.string.latest_headline)
        TopLevelDestination.RANKINGS -> stringResource(R.string.rankings_headline)
        TopLevelDestination.PROFILE -> stringResource(R.string.nav_profile)
    }
    val subtitleText = when (selectedDestination) {
        TopLevelDestination.BOOKSHELF -> stringResource(R.string.bookshelf_subtitle)
        TopLevelDestination.LATEST -> stringResource(R.string.latest_subtitle)
        TopLevelDestination.RANKINGS -> stringResource(R.string.rankings_subtitle)
        TopLevelDestination.PROFILE -> ""
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .testTag(MainScaffoldTestTags.DESTINATION_SCREEN_PREFIX + selectedDestination.routeKey),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (showOfflineFallbackBanner) {
            item(key = "offline_fallback_banner") {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(MainScaffoldTestTags.OFFLINE_FALLBACK_BANNER)
                        .einkHairlineBorder(MaterialTheme.shapes.medium),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudOff,
                            contentDescription = null,
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.offline_fallback_bookshelf_banner),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                        )
                        val dismissLabel = stringResource(R.string.action_dismiss_banner)
                        TooltipIconButton(
                            tooltipText = dismissLabel,
                            onClick = onDismissOfflineBanner,
                            modifier = Modifier.testTag(
                                MainScaffoldTestTags.DISMISS_OFFLINE_BANNER_BUTTON,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = dismissLabel,
                            )
                        }
                    }
                }
            }
        }

        item(key = "persistent_search_pill") {
            PersistentSearchEntryPill(onOpenSearch = onOpenSearch)
        }

        item(key = "destination_editorial_header") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(MaterialTheme.shapes.large),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = headlineText,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    AssistChip(
                        onClick = onOpenNetworkDiagnostics,
                        label = { Text(text = stringResource(R.string.action_network_diagnostics)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.NetworkCheck,
                                contentDescription = null,
                            )
                        },
                    )
                }
            }
        }
    }
}

internal const val DOUBLE_BACK_EXIT_WINDOW_MS = 2_000L

private tailrec fun Context.findScaffoldHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findScaffoldHostActivity()
    else -> null
}
