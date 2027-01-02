package org.mewx.wenku8.ui.reader

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent as AndroidKeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.NetworkCheck
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AppBarOverflowIndicator
import androidx.compose.material3.AppBarRow
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.MultiWindowModeChangedInfo
import androidx.core.app.OnMultiWindowModeChangedProvider
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.R
import org.mewx.wenku8.Wenku8V2Application
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.db.dao.OrderedChapterWithVolume
import org.mewx.wenku8.data.local.db.entity.BookmarkNoteEntity
import org.mewx.wenku8.data.local.db.entity.NovelEntity
import org.mewx.wenku8.data.local.db.entity.ReadingProgressEntity
import org.mewx.wenku8.data.local.db.entity.ReadingSessionEntity
import org.mewx.wenku8.util.launchSafSafely
import org.mewx.wenku8.widget.ContinueReadingWidgetUpdater
import org.mewx.wenku8.data.local.preferences.ReaderAppearanceConfig
import org.mewx.wenku8.data.local.preferences.ReaderCaptionLayoutConfig
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.media.LocalImageRouteRetryEpoch
import org.mewx.wenku8.data.media.rememberEffectiveRouteRetryEpoch
import org.mewx.wenku8.data.local.preferences.computeToggledReaderDayNightPreferences
import org.mewx.wenku8.data.local.preferences.resolveEffectiveTypographySliderRange
import org.mewx.wenku8.data.local.preferences.resolveReaderTypographyBounds
import org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel
import org.mewx.wenku8.data.remote.api.WenkuCatalogGateway
import org.mewx.wenku8.data.repository.CustomAssetSlot
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.StorageAndCacheRepository
import org.mewx.wenku8.reader.engine.ChapterBlock
import org.mewx.wenku8.reader.engine.ChapterWindowBuffer
import org.mewx.wenku8.reader.engine.ChapterWindowSlot
import org.mewx.wenku8.reader.engine.ParagraphLineBreaker
import org.mewx.wenku8.reader.engine.AndroidStaticLayoutLineBreaker
import org.mewx.wenku8.reader.engine.ReaderLayoutConfig
import org.mewx.wenku8.reader.engine.ReaderPage
import org.mewx.wenku8.reader.engine.ReaderPageElement
import org.mewx.wenku8.reader.engine.ReaderVerticalHingeBounds
import org.mewx.wenku8.reader.engine.ReaderWindowSnapshot
import org.mewx.wenku8.reader.engine.ReadingAnchor
import org.mewx.wenku8.reader.engine.StaticLayoutPaginator
import org.mewx.wenku8.reader.engine.WindowSlotRole
import org.mewx.wenku8.reader.engine.resolveReaderSpreadGeometry
import org.mewx.wenku8.reader.model.ReaderColumnMode
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.tts.toTtsPlaybackConfig
import org.mewx.wenku8.ui.components.ActionTooltipBox
import org.mewx.wenku8.ui.components.TooltipIconButton
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.components.horizontalScrollFadeEdge
import org.mewx.wenku8.ui.detail.ReaderLaunchRequest
import org.mewx.wenku8.ui.profile.openSafeBrowserUrl
import org.mewx.wenku8.ui.theme.AppScreenOrientationMode
import org.mewx.wenku8.ui.theme.LocalEinkMode
import org.mewx.wenku8.ui.theme.Wenku8ColorSchemes
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import org.mewx.wenku8.ui.theme.findOrientationHostActivity
import org.mewx.wenku8.ui.theme.isSystemIgnoringAppOrientationLock
import java.io.File
import java.time.LocalDate
import kotlin.math.roundToInt

/** Vertical padding of the bottom HUD `Column`; the typography-panel height cap reserves it on both sides. */
private val ReaderHudColumnVerticalPadding = 10.dp

/**
 * Grace period before a permanently unmeasured viewport (insets larger than the pane itself) falls
 * back to [MinUsableReaderViewport], so a collapsed freeform window cannot blank the reader forever.
 */
internal const val UNMEASURED_VIEWPORT_GRACE_MS = 2_000L

/** Best-effort pagination size for the degenerate-pane fallback; any real resize supersedes it. */
private val MinUsableReaderViewport = 160.dp

/** Semantic UI test tags for Robolectric & instrumented tests on `UnifiedReaderScreen` (`P5.2`). */
object ReaderTestTags {
    const val SCREEN = "reader_screen"
    const val VIEWPORT_CONTAINER = "reader_viewport_container"
    const val PAGED_HORIZONTAL_PAGER = "reader_paged_horizontal_pager"
    const val CONTINUOUS_SCROLL_LIST = "reader_continuous_scroll_list"
    const val PAGE_CANVAS_PREFIX = "reader_page_canvas_"
    const val DUAL_COLUMN_SPINE_DIVIDER = "reader_dual_column_spine_divider"
    const val INLINE_IMAGE_PREFIX = "reader_inline_image_"
    const val INLINE_IMAGE_LIGHTBOX_BUTTON_PREFIX = "reader_inline_image_lightbox_button_"
    const val LOADING_SLOT = "reader_loading_slot"
    const val ERROR_SLOT = "reader_error_slot"
    const val ERROR_OPEN_WEB_BUTTON = "reader_error_open_web_button"
    const val HUD_TOP_BAR = "reader_hud_top_bar"
    const val HUD_BACK_BUTTON = "reader_hud_back_button"
    const val HUD_BOOKMARK_TOGGLE = "reader_hud_bookmark_toggle"
    const val HUD_VIEW_ILLUSTRATIONS_CHIP = "reader_hud_view_illustrations_chip"
    const val HUD_PEEK_VOLUME_ILLUSTRATIONS_BUTTON = "reader_hud_peek_volume_illustrations_button"
    const val HUD_SCRUBBER_CARD = "reader_hud_scrubber_card"
    const val HUD_SCRUBBER_SLIDER = "reader_hud_scrubber_slider"
    const val HUD_PREV_CHAPTER_BUTTON = "reader_hud_prev_chapter_button"
    const val HUD_NEXT_CHAPTER_BUTTON = "reader_hud_next_chapter_button"
    const val UNDO_JUMP_PILL = "reader_undo_jump_pill"
    const val HUD_FLOATING_TOOLBAR = "reader_hud_floating_toolbar"
    const val ACTION_TOC = "reader_action_toc"
    const val ACTION_TYPOGRAPHY = "reader_action_typography"
    const val ACTION_PAGE_MODE = "reader_action_page_mode"
    const val ACTION_BOOKMARKS = "reader_action_bookmarks"
    const val ACTION_DAY_NIGHT = "reader_action_day_night"
    const val TYPOGRAPHY_PANEL = "reader_typography_panel"
    const val ACTIVE_SLIDER_OPAQUE_CAPSULE = "reader_active_slider_opaque_capsule"
    const val SLIDER_FONT_SIZE = "reader_slider_font_size"
    const val SLIDER_LINE_DISTANCE = "reader_slider_line_distance"
    const val SLIDER_PARAGRAPH_DISTANCE = "reader_slider_paragraph_distance"
    const val SLIDER_PAGE_EDGE = "reader_slider_page_edge"
    const val PAGE_MODE_ITEM_PREFIX = "reader_page_mode_item_"
    const val PAPER_PRESET_CHIP_PREFIX = "reader_paper_preset_"
    const val PAPER_CUSTOM_BG_CHIP = "reader_paper_custom_bg_chip"
    const val OPEN_APPEARANCE_STUDIO_BUTTON = "reader_open_appearance_studio_button"
    const val APPEARANCE_FULLSCREEN_PREVIEW = "reader_appearance_fullscreen_preview"
    const val APPEARANCE_STUDIO_CARD = "reader_appearance_studio_card"
    const val APPEARANCE_TAB_ROW = "reader_appearance_tab_row"
    const val APPEARANCE_TAB_PAPER = "reader_appearance_tab_paper"
    const val APPEARANCE_TAB_INK = "reader_appearance_tab_ink"
    const val APPEARANCE_TAB_PAPER_MODIFIED_DOT = "reader_appearance_tab_paper_modified_dot"
    const val APPEARANCE_TAB_INK_MODIFIED_DOT = "reader_appearance_tab_ink_modified_dot"
    const val APPEARANCE_PICK_BG_BUTTON = "reader_appearance_pick_bg_button"
    const val APPEARANCE_CLEAR_BG_BUTTON = "reader_appearance_clear_bg_button"
    const val APPEARANCE_BG_POLARITY_LIGHT = "reader_appearance_bg_polarity_light"
    const val APPEARANCE_BG_POLARITY_DARK = "reader_appearance_bg_polarity_dark"
    const val APPEARANCE_SCRIM_CHIP_PREFIX = "reader_appearance_scrim_"
    const val APPEARANCE_INK_FOLLOW_PRESET = "reader_appearance_ink_follow_preset"
    const val APPEARANCE_INK_CUSTOM_BUTTON = "reader_appearance_ink_custom_button"
    const val APPEARANCE_INK_SWATCH_PREFIX = "reader_appearance_ink_swatch_"
    const val APPEARANCE_LOW_CONTRAST_WARNING = "reader_appearance_low_contrast_warning"
    const val APPEARANCE_CUSTOM_COLOR_HEX_INPUT = "reader_appearance_custom_color_hex_input"
    const val APPEARANCE_CUSTOM_COLOR_CONFIRM_BUTTON = "reader_appearance_custom_color_confirm_button"
    const val APPEARANCE_STUDIO_RESET_BUTTON = "reader_appearance_studio_reset_button"
    const val APPEARANCE_STUDIO_DONE_BUTTON = "reader_appearance_studio_done_button"
    const val COLUMN_MODE_CHIP_PREFIX = "reader_column_mode_chip_"
    const val ORIENTATION_MODE_CHIP_PREFIX = "reader_orientation_mode_chip_"
    const val ORIENTATION_SYSTEM_MANAGED_NOTE = "reader_orientation_system_managed_note"
    const val TOC_SHEET = "reader_toc_sheet"
    const val TOC_HEADER_TITLE = "reader_toc_header_title"
    const val TOC_VOLUME_SUBTITLE = "reader_toc_volume_subtitle"
    const val TOC_CLOSE_BUTTON = "reader_toc_close_button"
    const val TOC_CHAPTER_ITEM_PREFIX = "reader_toc_chapter_"
    const val TOC_CURRENT_BADGE_PREFIX = "reader_toc_current_badge_"
    const val BOOKMARKS_SHEET = "reader_bookmarks_sheet"
    const val BRIGHTNESS_PILL = "reader_brightness_pill"
    const val VOLUME_PILL = "reader_volume_pill"
    const val HUD_BRIGHTNESS_CAPSULE = "reader_hud_brightness_capsule"
    const val HUD_BRIGHTNESS_SLIDER = "reader_hud_brightness_slider"
    const val HUD_BRIGHTNESS_AUTO_BUTTON = "reader_hud_brightness_auto_button"
    const val HUD_VOLUME_CAPSULE = "reader_hud_volume_capsule"
    const val HUD_VOLUME_SLIDER = "reader_hud_volume_slider"
    const val HUD_VOLUME_MUTE_BUTTON = "reader_hud_volume_mute_button"
    const val SWITCH_TEXT_JUSTIFY = "reader_switch_text_justify"
    const val SWITCH_VOLUME_KEYS = "reader_switch_volume_keys"
    const val SWITCH_KEEP_SCREEN_ON = "reader_switch_keep_screen_on"
    const val OPEN_CAPTION_CALIBRATION_BUTTON = "reader_open_caption_calibration_button"
    const val CAPTION_FULLSCREEN_PREVIEW = "reader_caption_fullscreen_preview"
    const val CAPTION_CALIBRATION_CARD = "reader_caption_calibration_card"
    const val CAPTION_TARGET_TAB_ROW = "reader_caption_target_tab_row"
    const val CAPTION_TARGET_FOOTER_CHIP = "reader_caption_target_footer_chip"
    const val CAPTION_TARGET_HEADER_CHIP = "reader_caption_target_header_chip"
    const val CAPTION_TARGET_FOOTER_MODIFIED_DOT = "reader_caption_target_footer_modified_dot"
    const val CAPTION_TARGET_HEADER_MODIFIED_DOT = "reader_caption_target_header_modified_dot"
    const val CAPTION_AUTO_AVOID_CORNERS_SWITCH = "reader_caption_auto_avoid_corners_switch"
    const val SLIDER_CAPTION_HORIZONTAL_INSET = "reader_slider_caption_horizontal_inset"
    const val SLIDER_CAPTION_VERTICAL_INSET = "reader_slider_caption_vertical_inset"
    const val CAPTION_HEADER_NEGATIVE_HINT = "reader_caption_header_negative_hint"
    const val CAPTION_CALIBRATION_RESET_BUTTON = "reader_caption_calibration_reset_button"
    const val CAPTION_CALIBRATION_DONE_BUTTON = "reader_caption_calibration_done_button"
    const val HUD_SEARCH_BUTTON = "reader_hud_search_button"
    const val ACTION_TTS = "reader_action_tts"
    const val SEARCH_SHEET = "reader_search_sheet"
    const val SEARCH_INPUT = "reader_search_input"
    const val SEARCH_SCOPE_CURRENT_CHIP = "reader_search_scope_current"
    const val SEARCH_SCOPE_CACHED_CHIP = "reader_search_scope_cached"
    const val SEARCH_RESULT_PREFIX = "reader_search_result_"
    const val TTS_CONTROLLER_BAR = "reader_tts_controller_bar"
    const val TTS_RATE_CHIP = "reader_tts_rate_chip"
    const val TTS_PREV_BUTTON = "reader_tts_prev_button"
    const val TTS_PLAY_PAUSE_BUTTON = "reader_tts_play_pause_button"
    const val TTS_NEXT_BUTTON = "reader_tts_next_button"
    const val TTS_STOP_BUTTON = "reader_tts_stop_button"
    const val TTS_SETTINGS_BUTTON = "reader_tts_settings_button"
    const val TTS_TIMER_BUTTON = "reader_tts_timer_button"
    const val TTS_TIMER_CHIP = "reader_tts_timer_chip"
    const val TTS_FIX_ENGINE_BUTTON = "reader_tts_fix_engine_button"
    const val TTS_INSTALL_GOOGLE_BUTTON = "reader_tts_install_google_button"
    const val READER_HEADER_CAPTION = "reader_header_caption"
    const val READER_HEADER_TITLE_LABEL = "reader_header_title_label"
    const val READER_HEADER_END_LABEL = "reader_header_end_label"
    const val READER_FOOTER_CAPTION = "reader_footer_caption"
    const val READER_FOOTER_PROGRESS_LABEL = "reader_footer_progress_label"
    const val READER_CLOCK_LABEL = "reader_clock_label"
    const val TTS_HIGHLIGHTED_BLOCK_PREFIX = "reader_tts_highlight_block_"
    const val TTS_HIGHLIGHTED_SPAN_PREFIX = "reader_tts_highlight_span_"
    const val TTS_RETURN_TO_POSITION_PILL = "reader_tts_return_to_position_pill"
    const val PARAGRAPH_QUICK_ACTIONS_SHEET = "reader_paragraph_quick_actions_sheet"
    const val PARAGRAPH_ACTION_START_TTS = "reader_paragraph_action_start_tts"
    const val PARAGRAPH_ACTION_ADD_PRONUNCIATION = "reader_paragraph_action_add_pronunciation"
    const val PARAGRAPH_ACTION_COPY = "reader_paragraph_action_copy"
    const val PARAGRAPH_PRONUNCIATION_DIALOG = "reader_paragraph_pronunciation_dialog"
    const val PARAGRAPH_PRONUNCIATION_PATTERN_FIELD = "reader_paragraph_pronunciation_pattern"
    const val PARAGRAPH_PRONUNCIATION_REPLACEMENT_FIELD = "reader_paragraph_pronunciation_replacement"
    const val PARAGRAPH_PRONUNCIATION_SAVE_BUTTON = "reader_paragraph_pronunciation_save"
    const val FOCAL_HIGHLIGHTED_BLOCK_PREFIX = "reader_focal_highlight_block_"
    const val BOOKMARK_ITEM_PREFIX = "reader_bookmark_item_"
    const val BOOKMARK_PEEK_PILL = "reader_bookmark_peek_pill"
    const val BOOKMARK_PEEK_HUD_BANNER = "reader_bookmark_peek_hud_banner"
    const val BOOKMARK_PEEK_RETURN_BUTTON = "reader_bookmark_peek_return_button"
    const val BOOKMARK_PEEK_COMMIT_BUTTON = "reader_bookmark_peek_commit_button"
    const val BOOKMARK_PEEK_MINIMIZE_BUTTON = "reader_bookmark_peek_minimize_button"
}

private data class LongPressParagraphTarget(
    val cid: Int,
    val blockIndex: Int,
    val text: String,
)

enum class ReaderTypographySliderField(val label: String) {
    FONT_SIZE("字号大小"),
    LINE_DISTANCE("行间距"),
    PARAGRAPH_DISTANCE("段间距"),
    PAGE_EDGE("页边距"),
}

private data class ReaderUndoJumpState(
    val cid: Int,
    val pageIndexOneBased: Int,
    val anchor: ReadingAnchor,
    val createdAtElapsedMs: Long,
)

internal enum class ReaderArtbookEntryMode {
    INLINE_CHAPTER_GALLERY,
    PURE_ILLUSTRATION_CHAPTER,
    TEMPORARY_VOLUME_PEEK,
}

internal data class ReaderActiveArtbookState(
    val cid: Int,
    val volumeVid: Int = 0,
    val chapterTitle: String,
    val imageUrls: List<String>,
    val initialIndex: Int,
    val entryMode: ReaderArtbookEntryMode = ReaderArtbookEntryMode.INLINE_CHAPTER_GALLERY,
)

/**
 * Type-safe [Saver] for nullable [ReaderActiveArtbookState] so Activity recreation (e.g. system
 * dark-mode toggle or process death) preserves an open illustration lightbox cleanly without
 * risking `ClassCastException` on malformed state bundles.
 */
internal val ReaderActiveArtbookStateNullableSaver: Saver<ReaderActiveArtbookState?, Any> = Saver(
    save = { state ->
        if (state == null) {
            null
        } else {
            arrayListOf<Any>(
                state.cid,
                state.volumeVid,
                state.chapterTitle,
                ArrayList(state.imageUrls),
                state.initialIndex,
                state.entryMode.name,
            )
        }
    },
    restore = { raw ->
        val saved = raw as? List<*> ?: return@Saver null
        if (saved.size < 6) return@Saver null
        val cid = saved[0] as? Int ?: return@Saver null
        val volumeVid = saved[1] as? Int ?: return@Saver null
        val chapterTitle = saved[2] as? String ?: return@Saver null
        val rawUrls = saved[3] as? List<*> ?: return@Saver null
        val imageUrls = rawUrls.mapNotNull { it as? String }
        if (imageUrls.size != rawUrls.size || imageUrls.isEmpty()) return@Saver null
        val initialIndex = saved[4] as? Int ?: return@Saver null
        val modeName = saved[5] as? String ?: return@Saver null
        val entryMode = ReaderArtbookEntryMode.entries.firstOrNull { it.name == modeName }
            ?: return@Saver null
        ReaderActiveArtbookState(
            cid = cid,
            volumeVid = volumeVid,
            chapterTitle = chapterTitle,
            imageUrls = imageUrls,
            initialIndex = initialIndex.coerceIn(0, imageUrls.lastIndex),
            entryMode = entryMode,
        )
    },
)

private data class ActiveFocalHighlightState(
    val cid: Int,
    val blockIndex: Int,
    val startChar: Int = -1,
    val endCharExclusive: Int = -1,
)

internal data class FlushableReadingSession(
    val cid: Int,
    val durationSeconds: Int,
    val charactersRead: Int,
)

/**
 * Compact sorted disjoint half-open interval set `[start, end)` tracking which chapter character
 * offsets have already been credited to reading statistics within the active reader session.
 *
 * Because [org.mewx.wenku8.reader.engine.ReaderPage.chapterCharStart] / `chapterCharEnd` are
 * invariant across font-size, spacing, orientation, dual-column, and vertical-mode reflows,
 * tracking credited character intervals prevents reflows and cross-chapter flip-backs from
 * double-counting characters (#243).
 */
internal class ChapterCharRangeSet {
    private data class Interval(var start: Int, var end: Int)

    private val intervals = ArrayList<Interval>()

    fun uncoveredCount(start: Int, end: Int): Int {
        if (start >= end) return 0
        var covered = 0
        for (iv in intervals) {
            if (iv.end <= start) continue
            if (iv.start >= end) break
            val overlapStart = maxOf(start, iv.start)
            val overlapEnd = minOf(end, iv.end)
            if (overlapEnd > overlapStart) {
                covered += (overlapEnd - overlapStart)
            }
        }
        return (end - start - covered).coerceAtLeast(0)
    }

    /**
     * Credits up to [maxCharsToCredit] currently-uncovered characters within `[start, end)` in
     * reading order and merges the credited sub-ranges into this set. Returns the exact count of
     * newly credited characters.
     */
    fun creditUncovered(start: Int, end: Int, maxCharsToCredit: Int): Int {
        if (start >= end || maxCharsToCredit <= 0) return 0
        var remaining = maxCharsToCredit
        var cursor = start
        val toAdd = ArrayList<Interval>(2)

        for (iv in intervals) {
            if (iv.end <= cursor) continue
            if (iv.start >= end) break
            if (iv.start > cursor) {
                val gapEnd = minOf(iv.start, end)
                val take = minOf(gapEnd - cursor, remaining)
                if (take > 0) {
                    toAdd.add(Interval(cursor, cursor + take))
                    remaining -= take
                }
                if (remaining <= 0) break
            }
            if (iv.end > cursor) {
                cursor = iv.end
            }
            if (cursor >= end) break
        }
        if (remaining > 0 && cursor < end) {
            val take = minOf(end - cursor, remaining)
            if (take > 0) {
                toAdd.add(Interval(cursor, cursor + take))
                remaining -= take
            }
        }

        if (toAdd.isEmpty()) return 0
        for (added in toAdd) {
            insertAndMerge(added.start, added.end)
        }
        return maxCharsToCredit - remaining
    }

    private fun insertAndMerge(start: Int, end: Int) {
        if (start >= end) return
        val merged = ArrayList<Interval>(intervals.size + 1)
        var newStart = start
        var newEnd = end
        var inserted = false
        for (iv in intervals) {
            when {
                iv.end < newStart -> merged.add(iv)
                iv.start > newEnd -> {
                    if (!inserted) {
                        merged.add(Interval(newStart, newEnd))
                        inserted = true
                    }
                    merged.add(iv)
                }
                else -> {
                    newStart = minOf(newStart, iv.start)
                    newEnd = maxOf(newEnd, iv.end)
                }
            }
        }
        if (!inserted) {
            merged.add(Interval(newStart, newEnd))
        }
        intervals.clear()
        intervals.addAll(merged)
    }
}

/**
 * Pure, deterministic foreground reading session stopwatch for [UnifiedReaderScreen].
 *
 * - Accumulates elapsed monotonic time strictly while the host lifecycle is `RESUMED` so
 *   backgrounding, task switching, lock-screen deep sleep, or unresumed Activity recreation never
 *   inflates `reading_sessions.duration_seconds` (#232).
 * - Defers page character credit until the user leaves the page / stops / switches chapter,
 *   requiring realistic foreground dwell time ([MIN_PAGE_DWELL_MS]) and capping credited
 *   characters at [MAX_CREDITED_CHARS_PER_SEC] (1,500 chars/min) so rapidly flipping previous
 *   chapters or fling-scrolling never inflates `characters_read` (#243).
 * - Deduplicates credited text via layout-invariant chapter character intervals cached across
 *   chapters within the session so typography reflows and cross-chapter flip-backs never
 *   double-count characters.
 * - Caps uninterrupted non-TTS foreground dwell on a single idle page at [MAX_IDLE_PAGE_DWELL_MS]
 *   (5 minutes), continuous TTS stretches at [MAX_IDLE_TTS_SEGMENT_MS] (2 hours), and any single
 *   flushed chapter session at [MAX_SINGLE_SESSION_DURATION_SECONDS] (6 hours) so unattended
 *   keep-screen-on or stalled TTS engines can never log impossible multi-day durations (#243, #246).
 */
internal class ReaderSessionDurationTracker(
    initialCid: Int,
    initiallyResumed: Boolean,
    initialElapsedMs: Long,
) {
    internal companion object {
        const val MIN_PAGE_DWELL_MS: Long = 1_500L
        const val MAX_CREDITED_CHARS_PER_SEC: Int = 25 // 1,500 chars/min
        const val MAX_IDLE_PAGE_DWELL_MS: Long = 300_000L // 5 min per idle non-TTS page
        const val MAX_IDLE_TTS_SEGMENT_MS: Long = 7_200_000L // 2 h per continuous TTS stretch (#246)
        const val MAX_SINGLE_SESSION_DURATION_SECONDS: Int = 21_600 // 6 h hard ceiling per flush (#246)
        const val MIN_UNCREDITED_SESSION_FLUSH_SECONDS: Int = 3
        const val MAX_TRACKED_CHAPTER_RANGE_CACHE: Int = 32
    }

    private data class PendingPageVisit(
        val cid: Int,
        val charStart: Int,
        val charEnd: Int,
        var dwellActiveMs: Long = 0L,
    )

    var activeCid: Int = initialCid
        private set

    private var activeSegmentStartElapsedMs: Long? =
        if (initiallyResumed) initialElapsedMs else null
    private var isTtsSpeaking: Boolean = false
    private var accumulatedActiveMs: Long = 0L
    private var accumulatedChars: Int = 0
    private var currentPageSegmentActiveMs: Long = 0L
    private var pendingPage: PendingPageVisit? = null
    private val creditedRangesByChapter = LinkedHashMap<Int, ChapterCharRangeSet>(16, 0.75f, true)

    val isRunning: Boolean
        get() = activeSegmentStartElapsedMs != null

    fun onResumed(nowElapsedMs: Long) {
        if (activeSegmentStartElapsedMs == null) {
            activeSegmentStartElapsedMs = nowElapsedMs
        }
    }

    fun onPaused(nowElapsedMs: Long) {
        foldRunningSegment(nowElapsedMs = nowElapsedMs, keepRunning = false)
    }

    /**
     * Records an explicit foreground reader interaction (tap, scroll, brightness drag) that proves
     * the reader is not unattended, refreshing the per-page idle duration cap.
     */
    fun onUserActivity(nowElapsedMs: Long) {
        foldRunningSegment(nowElapsedMs = nowElapsedMs, keepRunning = activeSegmentStartElapsedMs != null)
        currentPageSegmentActiveMs = 0L
    }

    /**
     * Updates whether TTS audio is actively speaking. While speaking, foreground duration is exempt
     * from [MAX_IDLE_PAGE_DWELL_MS] and instead bounded by [MAX_IDLE_TTS_SEGMENT_MS] (2 hours) and
     * [MAX_SINGLE_SESSION_DURATION_SECONDS] (6 hours).
     */
    fun onTtsSpeakingChanged(isSpeaking: Boolean, nowElapsedMs: Long) {
        if (isSpeaking == isTtsSpeaking) return
        foldRunningSegment(nowElapsedMs = nowElapsedMs, keepRunning = activeSegmentStartElapsedMs != null)
        isTtsSpeaking = isSpeaking
        currentPageSegmentActiveMs = 0L
    }

    /**
     * Records arrival on a page spanning layout-invariant `[charStart, charEnd)` within [cid].
     * Settles the previous pending page based on its actual foreground dwell time before starting
     * to track the newly entered page.
     */
    fun onPageEntered(
        cid: Int,
        charStart: Int,
        charEnd: Int,
        nowElapsedMs: Long,
    ) {
        if (cid <= 0 || cid != activeCid) return
        val safeStart = charStart.coerceAtLeast(0)
        val safeEnd = charEnd.coerceAtLeast(safeStart)
        val currentPending = pendingPage
        if (currentPending != null &&
            currentPending.cid == cid &&
            currentPending.charStart == safeStart &&
            currentPending.charEnd == safeEnd
        ) {
            return
        }

        foldRunningSegment(nowElapsedMs = nowElapsedMs, keepRunning = activeSegmentStartElapsedMs != null)

        var carriedDwellMs = 0L
        if (currentPending != null && currentPending.cid == cid) {
            val rangesOverlap = currentPending.charStart < safeEnd && safeStart < currentPending.charEnd
            if (rangesOverlap && currentPending.dwellActiveMs < MIN_PAGE_DWELL_MS) {
                // Typography/orientation reflow on the same reading position before the dwell
                // threshold was reached: preserve ongoing dwell instead of treating it as a rapid flip.
                carriedDwellMs = currentPending.dwellActiveMs
            } else {
                settlePendingPage()
            }
        } else if (currentPending != null) {
            settlePendingPage()
        }

        pendingPage = PendingPageVisit(
            cid = cid,
            charStart = safeStart,
            charEnd = safeEnd,
            dwellActiveMs = carriedDwellMs,
        )
        currentPageSegmentActiveMs = 0L
    }

    /**
     * Switches the tracked chapter to [nextCid]. When [nextCid] differs from [activeCid], flushes
     * any non-trivial foreground reading accumulated for the previous chapter while preserving the
     * session-wide LRU cache of credited character ranges so flipping back to recap an earlier
     * chapter never double-counts previously read text.
     */
    fun onChapterChanged(nextCid: Int, nowElapsedMs: Long): FlushableReadingSession? {
        if (nextCid <= 0 || nextCid == activeCid) return null
        val flushed = consumeFlushable(
            nowElapsedMs = nowElapsedMs,
            clearCreditedRanges = false,
            preserveSubSecondRemainder = false,
            stopRunning = false,
        )
        pendingPage = null
        currentPageSegmentActiveMs = 0L
        activeCid = nextCid
        return flushed
    }

    /**
     * Consumes accumulated foreground reading duration and qualified character count for [activeCid].
     *
     * - While running (foreground chapter switch or reader exit), folds the in-flight segment up to
     *   [nowElapsedMs], settles the active page's accumulated dwell, and restarts the active
     *   segment unless [stopRunning] is `true`.
     * - While paused (e.g. `ON_STOP` after `ON_PAUSE`, or `onDispose` while backgrounded), only
     *   previously accumulated foreground time and dwell are settled so background time is never
     *   added.
     * - Passing [clearCreditedRanges] `false` on `ON_STOP` / chapter switch preserves interval
     *   deduplication across app switches and chapter revisits within the same reader session.
     */
    fun consumeFlushable(
        nowElapsedMs: Long,
        clearCreditedRanges: Boolean,
        preserveSubSecondRemainder: Boolean = false,
        stopRunning: Boolean = false,
    ): FlushableReadingSession? {
        val cidToFlush = activeCid
        foldRunningSegment(nowElapsedMs = nowElapsedMs, keepRunning = !stopRunning)

        if (cidToFlush <= 0) {
            accumulatedActiveMs = 0L
            accumulatedChars = 0
            pendingPage = null
            currentPageSegmentActiveMs = 0L
            if (clearCreditedRanges) {
                creditedRangesByChapter.clear()
            }
            return null
        }

        settlePendingPage()

        if (clearCreditedRanges) {
            creditedRangesByChapter.clear()
            pendingPage = null
        }
        if (stopRunning) {
            currentPageSegmentActiveMs = 0L
        }

        val elapsedSec = (accumulatedActiveMs / 1000L).toInt().coerceAtLeast(0)
        val chars = accumulatedChars

        if (chars <= 0 && elapsedSec < MIN_UNCREDITED_SESSION_FLUSH_SECONDS) {
            if (!preserveSubSecondRemainder) {
                accumulatedActiveMs = 0L
            }
            return null
        }

        accumulatedChars = 0
        accumulatedActiveMs = if (preserveSubSecondRemainder && elapsedSec >= 1) {
            accumulatedActiveMs % 1000L
        } else {
            0L
        }

        return FlushableReadingSession(
            cid = cidToFlush,
            durationSeconds = elapsedSec.coerceIn(1, MAX_SINGLE_SESSION_DURATION_SECONDS),
            charactersRead = chars,
        )
    }

    private fun foldRunningSegment(nowElapsedMs: Long, keepRunning: Boolean) {
        val startedAt = activeSegmentStartElapsedMs ?: return
        val rawDeltaMs = (nowElapsedMs - startedAt).coerceAtLeast(0L)
        val segmentIdleCapMs = if (isTtsSpeaking) {
            MAX_IDLE_TTS_SEGMENT_MS
        } else {
            MAX_IDLE_PAGE_DWELL_MS
        }
        val remainingIdleBudget = (segmentIdleCapMs - currentPageSegmentActiveMs)
            .coerceAtLeast(0L)
        val maxSessionMs = MAX_SINGLE_SESSION_DURATION_SECONDS.toLong() * 1000L
        val remainingSessionBudget = (maxSessionMs - accumulatedActiveMs).coerceAtLeast(0L)
        val countedDeltaMs = rawDeltaMs
            .coerceAtMost(remainingIdleBudget)
            .coerceAtMost(remainingSessionBudget)
        accumulatedActiveMs += countedDeltaMs
        currentPageSegmentActiveMs += countedDeltaMs
        pendingPage?.let { pending ->
            if (pending.cid == activeCid) {
                pending.dwellActiveMs += countedDeltaMs
            }
        }
        activeSegmentStartElapsedMs = if (keepRunning) nowElapsedMs else null
    }

    private fun settlePendingPage() {
        val pending = pendingPage ?: return
        val dwellMs = pending.dwellActiveMs
        pending.dwellActiveMs = 0L
        if (pending.cid <= 0 || pending.charEnd <= pending.charStart || dwellMs <= 0L) return

        val rangeSet = getOrCreateChapterRangeSet(pending.cid)
        val uncovered = rangeSet.uncoveredCount(pending.charStart, pending.charEnd)
        if (uncovered <= 0) return

        val maxPlausibleChars = ((dwellMs * MAX_CREDITED_CHARS_PER_SEC.toLong()) / 1000L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        val isRapidFlip = dwellMs < MIN_PAGE_DWELL_MS && uncovered > maxPlausibleChars
        if (isRapidFlip || maxPlausibleChars <= 0) return

        val credited = rangeSet.creditUncovered(
            start = pending.charStart,
            end = pending.charEnd,
            maxCharsToCredit = maxPlausibleChars,
        )
        accumulatedChars += credited
    }

    private fun getOrCreateChapterRangeSet(cid: Int): ChapterCharRangeSet {
        creditedRangesByChapter[cid]?.let { return it }
        val created = ChapterCharRangeSet()
        creditedRangesByChapter[cid] = created
        if (creditedRangesByChapter.size > MAX_TRACKED_CHAPTER_RANGE_CACHE) {
            val eldestKey = creditedRangesByChapter.keys.firstOrNull()
            if (eldestKey != null && eldestKey != cid) {
                creditedRangesByChapter.remove(eldestKey)
            }
        }
        return created
    }
}

/**
 * Implemented by [org.mewx.wenku8.MainActivity] so hardware `KEYCODE_VOLUME_UP` / `DOWN` events
 * reach [UnifiedReaderScreen] reliably even when no Compose node holds explicit focus.
 */
interface HardwareVolumeKeyHost {
    var activeVolumeKeyInterceptor: ((AndroidKeyEvent) -> Boolean)?
}

/**
 * Pure, unit-testable hardware volume-key interceptor rule (`10-next-gen-reader-engine-architecture.md` §7):
 * - Consumes BOTH `ACTION_DOWN` and `ACTION_UP` for `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN`
 *   when [volumeKeyPagingEnabled] is `true` so Android's system volume HUD never intrudes.
 * - Emits a single page step strictly on `ACTION_DOWN` with `repeatCount == 0` (non-repeating).
 */
fun evaluateHardwareVolumeKeyPaging(
    volumeKeyPagingEnabled: Boolean,
    isModalOverlayOpen: Boolean,
    keyCode: Int,
    action: Int,
    repeatCount: Int,
): ReaderTapZoneAction? {
    if (!volumeKeyPagingEnabled || isModalOverlayOpen) return null
    val isVolumeUp = keyCode == AndroidKeyEvent.KEYCODE_VOLUME_UP
    val isVolumeDown = keyCode == AndroidKeyEvent.KEYCODE_VOLUME_DOWN
    if (!isVolumeUp && !isVolumeDown) return null
    if (action != AndroidKeyEvent.ACTION_DOWN || repeatCount != 0) {
        return null
    }
    return if (isVolumeUp) ReaderTapZoneAction.PREV_PAGE else ReaderTapZoneAction.NEXT_PAGE
}

fun shouldConsumeHardwareVolumeKeyEvent(
    volumeKeyPagingEnabled: Boolean,
    isModalOverlayOpen: Boolean,
    keyCode: Int,
): Boolean {
    if (!volumeKeyPagingEnabled || isModalOverlayOpen) return false
    return keyCode == AndroidKeyEvent.KEYCODE_VOLUME_UP ||
        keyCode == AndroidKeyEvent.KEYCODE_VOLUME_DOWN
}

/**
 * Full-screen Material 3 Expressive (`M3e`) `UnifiedReaderScreen` (`P5.2` + `P5.3`).
 *
 * Integrates:
 * - `ChapterWindowBuffer` (3-chapter continuous virtual paging + 70% pre-fetch + zero-IO reflow)
 * - 6 Official-AndroidX page-turn delegates (`ReaderViewportHost`)
 * - 9-zone tap matrix + Predictive-Back-safe (`24..72dp`) left-edge brightness drag
 * - Hardware `KEYCODE_VOLUME_UP` / `KEYCODE_VOLUME_DOWN` non-repeating page turning
 * - Contextual M3e `HorizontalFloatingToolbar` HUD + chapter scrubber + `5s` `"↩ 还原至第 N 页"` pill
 * - **Opaque Active-Slider Reflow Capsule** (`92%`-opaque `surfaceContainerHighest` pill while
 *   dragging `8–36 sp` font size or spacing sliders, zero text-on-text overlap)
 * - **In-Reader `ArtbookLightboxOverlay`** (`BitmapRegionDecoder` 4× tiling zoom + `跨页拼合` spreads)
 * - **In-Book Search** (`当前章节` & `已缓存全书`) and **System `TextToSpeech`** read-aloud (`P5.3`)
 * - Auto-saved `ReadingProgressDao` + `ReadingSessionDao` duration/character telemetry
 */
@OptIn(
    ExperimentalFoundationApi::class,
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
)
@Composable
fun UnifiedReaderScreen(
    launchRequest: ReaderLaunchRequest,
    database: Wenku8Database,
    catalogGateway: WenkuCatalogGateway,
    novelTocSyncRepository: NovelTocSyncRepository,
    preferences: Wenku8UserPreferences,
    storageAndCacheRepository: StorageAndCacheRepository? = null,
    onReaderTypographyChanged: (
        fontSizeSp: Int,
        lineDistanceDp: Int,
        paragraphDistanceDp: Int,
        pageEdgeDistanceDp: Int,
    ) -> Unit,
    onReaderCaptionLayoutChanged: (ReaderCaptionLayoutConfig) -> Unit = {},
    onReaderCustomFontPathChanged: (String) -> Unit = {},
    onReaderCustomBackgroundPathChanged: (String) -> Unit = {},
    onReaderPageTurnModeChanged: (ReaderPageTurnMode) -> Unit = {},
    onReaderColumnModeChanged: (ReaderColumnMode) -> Unit = {},
    onReaderTextJustifyChanged: (Boolean) -> Unit = {},
    onScreenOrientationModeSelected: (AppScreenOrientationMode) -> Unit = {},
    onReaderPaperPresetChanged: (ReaderPaperPreset) -> Unit = {},
    onReaderAppearanceChanged: ((ReaderAppearanceConfig) -> Unit)? = null,
    onToggleReaderDayNight: (() -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER")
    onThemeModeSelected: (Wenku8ThemeMode) -> Unit = {},
    onReaderKeepScreenOnChanged: (Boolean) -> Unit = {},
    onVolumeKeyPagingChanged: (Boolean) -> Unit = {},
    onTtsSpeechRateChanged: (Float) -> Unit = {},
    onTtsPronunciationRulesChanged: (List<org.mewx.wenku8.tts.TtsPronunciationRule>) -> Unit = {},
    onOpenTtsSettings: (() -> Unit)? = null,
    isPlayStoreChannel: Boolean = org.mewx.wenku8.BuildConfig.DISTRIBUTION_CHANNEL == "playstore",
    onIllustrationClicked: (
        chapterTitle: String,
        imageUrlsInChapter: List<String>,
        clickedIndex: Int,
    ) -> Unit = { _, _, _ -> },
    onOpenNetworkDiagnostics: () -> Unit = {},
    onOpenExternalUrl: ((String) -> Unit)? = null,
    onNavigateBack: () -> Unit,
    lineBreaker: ParagraphLineBreaker = AndroidStaticLayoutLineBreaker,
    speechEngineAdapter: SpeechEngineAdapter? = null,
    ttsPlaybackCoordinator: org.mewx.wenku8.tts.TtsPlaybackCoordinator? = null,
    artbookImageFileResolver: (suspend (String) -> File?)? = null,
    monotonicClockElapsedMs: () -> Long = SystemClock::elapsedRealtime,
    localEpochDayProvider: () -> Long = { LocalDate.now().toEpochDay() },
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val isEinkMode = LocalEinkMode.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val focusRequester = remember { FocusRequester() }

    val latestAppLang by rememberUpdatedState(preferences.appLanguage)
    val latestMonotonicClock by rememberUpdatedState(monotonicClockElapsedMs)
    val latestLocalEpochDay by rememberUpdatedState(localEpochDayProvider)

    // Scoped FLAG_KEEP_SCREEN_ON while inside Reader if enabled by user.
    DisposableEffect(context, preferences.readerKeepScreenOn) {
        val window = context.findHostActivity()?.window
        if (preferences.readerKeepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (preferences.readerKeepScreenOn) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Live typography working state (updated immediately during slider drag for 120fps live reflow).
    var liveFontSizeSp by remember(preferences.readerFontSizeSp) {
        mutableIntStateOf(preferences.readerFontSizeSp)
    }
    var liveLineDistanceDp by remember(preferences.readerLineDistanceDp) {
        mutableIntStateOf(preferences.readerLineDistanceDp)
    }
    var liveParagraphDistanceDp by remember(preferences.readerParagraphDistanceDp) {
        mutableIntStateOf(preferences.readerParagraphDistanceDp)
    }
    var livePageEdgeDistanceDp by remember(preferences.readerPageEdgeDistanceDp) {
        mutableIntStateOf(preferences.readerPageEdgeDistanceDp)
    }
    var liveCaptionLayoutConfig by remember(preferences.readerCaptionLayoutConfig) {
        mutableStateOf(preferences.readerCaptionLayoutConfig)
    }
    var liveAppearanceConfig by remember(preferences.readerAppearanceConfig) {
        mutableStateOf(preferences.readerAppearanceConfig)
    }

    // HUD & overlay panel states.
    var isHudVisible by rememberSaveable { mutableStateOf(false) }
    var isTypographyPanelOpen by rememberSaveable { mutableStateOf(false) }
    var isCaptionCalibrationOpen by rememberSaveable { mutableStateOf(false) }
    var isAppearanceStudioOpen by rememberSaveable { mutableStateOf(false) }
    var activeAppearanceStudioTab by rememberSaveable {
        mutableStateOf(ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND)
    }
    var activeCaptionCalibrationTarget by rememberSaveable {
        mutableStateOf(ReaderCaptionCalibrationTarget.FOOTER)
    }
    var activeDraggingSlider by remember { mutableStateOf<ReaderTypographySliderField?>(null) }
    var dragLockedAnchor by remember { mutableStateOf<ReadingAnchor?>(null) }

    var isTocSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isPageModeSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isBookmarksSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isSearchSheetOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(isTypographyPanelOpen) {
        if (isTypographyPanelOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("typography", "reader_menu")
        }
    }
    LaunchedEffect(isAppearanceStudioOpen) {
        if (isAppearanceStudioOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("appearance_studio", "reader_typography")
        }
    }
    LaunchedEffect(isCaptionCalibrationOpen) {
        if (isCaptionCalibrationOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("caption_calibration", "reader_typography")
        }
    }
    LaunchedEffect(isTocSheetOpen) {
        if (isTocSheetOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("toc", "reader_menu")
        }
    }
    LaunchedEffect(isPageModeSheetOpen) {
        if (isPageModeSheetOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("page_mode", "reader_menu")
        }
    }
    LaunchedEffect(isBookmarksSheetOpen) {
        if (isBookmarksSheetOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("bookmarks", "reader_menu")
        }
    }
    LaunchedEffect(isSearchSheetOpen) {
        if (isSearchSheetOpen) {
            org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen("in_book_search", "reader_menu")
        }
    }
    var activeArtbookState by rememberSaveable(
        launchRequest.aid,
        stateSaver = ReaderActiveArtbookStateNullableSaver,
    ) {
        mutableStateOf(null)
    }
    var activeArtbookSourceAnchor by remember(launchRequest.aid) {
        mutableStateOf<ArtbookSourceAnchor?>(null)
    }
    var hiddenInlineIllustrationKey by remember(launchRequest.aid) {
        mutableStateOf<Pair<Int, Int>?>(null)
    }
    val illustrationAnchorRegistry = remember(launchRequest.aid) {
        ReaderIllustrationAnchorRegistry()
    }
    // Live reading position persisted in saved instance state so Activity recreation (e.g. system
    // dark-mode/locale change or process death) restores the exact active chapter & anchor even
    // after reading across multiple chapters or jumping away from an initial bookmark anchor.
    var savedLiveCid by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableIntStateOf(0) }
    var savedLiveVid by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableIntStateOf(0) }
    var savedLiveVolumeTitle by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableStateOf("") }
    var savedLiveChapterTitle by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableStateOf("") }
    var savedLiveParagraphIndex by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableIntStateOf(-1) }
    var savedLiveCharOffset by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableIntStateOf(0) }
    var savedLiveProgressPermille by rememberSaveable(launchRequest.aid, launchRequest.cid) { mutableIntStateOf(0) }
    // Chapter IDs where the user tapped "小说阅读" inside an auto-opened pure-illustration chapter.
    var novelModeOverriddenCids by rememberSaveable(launchRequest.aid) { mutableStateOf(intArrayOf()) }
    var lastAutoOpenedGalleryCid by rememberSaveable(launchRequest.aid) { mutableIntStateOf(0) }
    val cachedVolumePeekUrlsByVid = remember(launchRequest.aid) { mutableMapOf<Int, List<String>>() }
    val lastVolumePeekIndexByVid = remember(launchRequest.aid) { mutableMapOf<Int, Int>() }
    var isPeekingVolumeIllustrationsLoading by remember { mutableStateOf(false) }

    // Continuous-scroll (`上下卷轴`) live anchor, progress, and imperative jump channel.
    var continuousScrollAnchor by remember(launchRequest.aid) { mutableStateOf(ReadingAnchor()) }
    var continuousScrollProgress by remember(launchRequest.aid) { mutableFloatStateOf(0f) }
    var scrollJumpRevision by remember { mutableLongStateOf(0L) }
    var continuousScrollJumpCommand by remember { mutableStateOf<ContinuousScrollJumpCommand?>(null) }
    fun dispatchContinuousScrollJump(cid: Int, paragraphIndex: Int, animated: Boolean = false) {
        scrollJumpRevision += 1L
        continuousScrollJumpCommand = ContinuousScrollJumpCommand(
            revision = scrollJumpRevision,
            cid = cid,
            paragraphIndex = paragraphIndex.coerceAtLeast(0),
            animated = animated,
        )
    }

    // Bookmark Peek Mode state (`Issue #283`): initialized synchronously on frame 0 when launched
    // with `preserveReadingProgress = true` so initial chapter hydration can never race ahead and
    // overwrite the novel's real `reading_progress` row in Room.
    var isInitialBookmarkPeekDismissed by rememberSaveable(
        launchRequest.aid,
        launchRequest.cid,
        launchRequest.preserveReadingProgress,
    ) {
        mutableStateOf(false)
    }
    var bookmarkPeekState by rememberSaveable(
        launchRequest.aid,
        launchRequest.cid,
        launchRequest.preserveReadingProgress,
        stateSaver = ReaderBookmarkPeekStateNullableSaver,
    ) {
        mutableStateOf(
            if (launchRequest.preserveReadingProgress && !isInitialBookmarkPeekDismissed) {
                ReaderBookmarkPeekState(
                    entryOrigin = BookmarkPeekEntryOrigin.EXTERNAL_BOOKMARKS_HUB,
                    originProgress = null,
                    originProgressLoaded = false,
                    bookmarkCid = launchRequest.cid,
                    bookmarkChapterTitle = launchRequest.chapterTitle,
                )
            } else {
                null
            },
        )
    }
    var isBookmarkPeekPillMinimized by rememberSaveable(
        launchRequest.aid,
        launchRequest.cid,
        launchRequest.preserveReadingProgress,
    ) {
        mutableStateOf(false)
    }

    // Search / Bookmark jump highlight state shared across all 6 page-turn modes.
    var activeFocalHighlight by remember(
        launchRequest.aid,
        launchRequest.cid,
        launchRequest.initialParagraphIndex,
        launchRequest.preserveReadingProgress,
    ) {
        mutableStateOf(
            if (launchRequest.preserveReadingProgress && launchRequest.initialParagraphIndex >= 0) {
                ActiveFocalHighlightState(
                    cid = launchRequest.cid,
                    blockIndex = launchRequest.initialParagraphIndex,
                )
            } else {
                null
            },
        )
    }

    val applyReaderAppearanceConfig: (ReaderAppearanceConfig) -> Unit = { updated ->
        val sanitized = updated.sanitized()
        val previous = liveAppearanceConfig
        liveAppearanceConfig = sanitized
        if (onReaderAppearanceChanged != null) {
            onReaderAppearanceChanged(sanitized)
        } else {
            if (sanitized.customBackgroundPath != previous.customBackgroundPath) {
                onReaderCustomBackgroundPathChanged(sanitized.customBackgroundPath)
            }
            if (!sanitized.isUsingCustomBackground &&
                (sanitized.paperPreset != previous.paperPreset || previous.isUsingCustomBackground)
            ) {
                onReaderPaperPresetChanged(sanitized.paperPreset)
            }
        }
    }

    val selectBuiltInPaperPreset: (ReaderPaperPreset) -> Unit = { nextPreset ->
        val updated = liveAppearanceConfig.copy(
            paperPreset = nextPreset,
            customBackgroundEnabled = false,
        )
        liveAppearanceConfig = updated
        if (onReaderAppearanceChanged != null) {
            onReaderAppearanceChanged(updated)
        } else {
            onReaderPaperPresetChanged(nextPreset)
        }
    }

    val performReaderDayNightToggle: () -> Unit = {
        if (onToggleReaderDayNight != null) {
            onToggleReaderDayNight()
        } else {
            val basePrefs = preferences.copy(
                readerPaperPreset = liveAppearanceConfig.paperPreset,
                readerCustomBackgroundPath = liveAppearanceConfig.customBackgroundPath,
                readerCustomBackgroundEnabled = liveAppearanceConfig.customBackgroundEnabled,
                readerCustomBackgroundIsDark = liveAppearanceConfig.customBackgroundIsDark,
                readerCustomBackgroundScrimLevel = liveAppearanceConfig.customBackgroundScrimLevel,
                readerDayTextColorArgb = liveAppearanceConfig.dayTextColorArgb,
                readerNightTextColorArgb = liveAppearanceConfig.nightTextColorArgb,
            )
            val toggled = computeToggledReaderDayNightPreferences(basePrefs)
            val toggledAppearance = toggled.readerAppearanceConfig
            liveAppearanceConfig = toggledAppearance
            if (onReaderAppearanceChanged != null) {
                onReaderAppearanceChanged(toggledAppearance)
            } else {
                onReaderPaperPresetChanged(toggledAppearance.paperPreset)
            }
        }
    }

    // Brightness & TTS media volume HUD state (#285).
    val initialHostWindowBrightness = remember(context) {
        context.findHostActivity()?.window?.attributes?.screenBrightness
            ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    var isFollowingSystemBrightness by remember(context) {
        mutableStateOf(initialHostWindowBrightness !in 0.01f..1f)
    }
    var brightnessFraction by remember(context) {
        mutableFloatStateOf(
            if (initialHostWindowBrightness in 0.01f..1f) {
                initialHostWindowBrightness
            } else {
                readSystemBrightnessFraction(context)
            },
        )
    }
    var brightnessDragTick by remember { mutableLongStateOf(0L) }
    var showBrightnessPill by remember { mutableStateOf(false) }

    val volumeBridgeOverride = LocalReaderMediaVolumeBridgeOverride.current
    val mediaVolumeBridge = remember(context, volumeBridgeOverride) {
        volumeBridgeOverride ?: AndroidReaderMediaVolumeBridge(context)
    }
    var mediaVolumeFraction by remember(mediaVolumeBridge) {
        mutableFloatStateOf(mediaVolumeBridge.getCurrentVolumeFraction())
    }
    var lastNonZeroVolumeFraction by remember(mediaVolumeBridge) {
        mutableFloatStateOf(mediaVolumeBridge.getCurrentVolumeFraction().takeIf { it > 0.05f } ?: 0.5f)
    }
    var volumeDragTick by remember { mutableLongStateOf(0L) }
    var showVolumePill by remember { mutableStateOf(false) }

    // Restore pre-reader window brightness on exit so manual reader brightness never leaks to the
    // rest of the app (#285).
    DisposableEffect(context) {
        onDispose {
            context.findHostActivity()?.window?.let { win ->
                val attrs = win.attributes
                attrs.screenBrightness = initialHostWindowBrightness
                win.attributes = attrs
            }
        }
    }

    fun applyManualBrightnessFraction(targetFraction: Float) {
        val updated = targetFraction.coerceIn(0.02f, 1f)
        isFollowingSystemBrightness = false
        brightnessFraction = updated
        showVolumePill = false
        showBrightnessPill = true
        brightnessDragTick += 1L
        context.findHostActivity()?.window?.let { win ->
            val attrs = win.attributes
            attrs.screenBrightness = updated
            win.attributes = attrs
        }
    }

    fun toggleFollowSystemBrightness() {
        if (isFollowingSystemBrightness) {
            applyManualBrightnessFraction(brightnessFraction)
        } else {
            isFollowingSystemBrightness = true
            brightnessFraction = readSystemBrightnessFraction(context)
            showVolumePill = false
            showBrightnessPill = true
            brightnessDragTick += 1L
            context.findHostActivity()?.window?.let { win ->
                val attrs = win.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = attrs
            }
        }
    }

    fun applyMediaVolumeFraction(targetFraction: Float) {
        val applied = mediaVolumeBridge.setVolumeFraction(targetFraction.coerceIn(0f, 1f))
        mediaVolumeFraction = applied
        if (applied > 0.05f) {
            lastNonZeroVolumeFraction = applied
        }
        showBrightnessPill = false
        showVolumePill = true
        volumeDragTick += 1L
    }

    fun toggleMuteMediaVolume() {
        if (mediaVolumeFraction > 0.005f) {
            lastNonZeroVolumeFraction = mediaVolumeFraction.coerceAtLeast(0.25f)
            applyMediaVolumeFraction(0f)
        } else {
            applyMediaVolumeFraction(lastNonZeroVolumeFraction.coerceIn(0.25f, 1f))
        }
    }

    LaunchedEffect(brightnessDragTick) {
        if (brightnessDragTick > 0L) {
            showBrightnessPill = true
            delay(1_200L)
            showBrightnessPill = false
        }
    }

    LaunchedEffect(volumeDragTick) {
        if (volumeDragTick > 0L) {
            showVolumePill = true
            delay(1_200L)
            showVolumePill = false
        }
    }

    // 5-second Undo Jump Pill state (`↩ 还原至第 N 页`).
    var undoJumpState by remember { mutableStateOf<ReaderUndoJumpState?>(null) }
    LaunchedEffect(undoJumpState) {
        val currentUndo = undoJumpState ?: return@LaunchedEffect
        delay(5_000L)
        if (undoJumpState === currentUndo) {
            undoJumpState = null
        }
    }

    val systemDarkTheme = isSystemInDarkTheme()
    val palette = remember(
        liveAppearanceConfig,
        isEinkMode,
        preferences.readerCustomFontPath,
    ) {
        resolveReaderVisualPalette(
            appearance = liveAppearanceConfig,
            isEinkMode = isEinkMode,
            customFontPath = preferences.readerCustomFontPath,
        )
    }
    val parchmentAssets = rememberReaderParchmentAssets(
        enabled = palette.useSimulatedParchmentTexture,
    )
    val isGlobalThemeDark = !isEinkMode && preferences.themeMode.isDarkEffective(systemDarkTheme)
    val readerChromeColorScheme = resolveReaderChromeColorScheme(
        globalColorScheme = MaterialTheme.colorScheme,
        isGlobalThemeDark = isGlobalThemeDark,
        isEinkMode = isEinkMode,
        isCanvasDark = palette.isDarkPalette,
        usePureAmoledChrome = !liveAppearanceConfig.isUsingCustomBackground &&
            liveAppearanceConfig.paperPreset == ReaderPaperPreset.PURE_AMOLED,
    )

    val windowBuffer = remember(launchRequest.aid) {
        ChapterWindowBuffer(
            aid = launchRequest.aid,
            appLanguageProvider = { latestAppLang },
            tocDao = database.tocDao(),
            chapterContentDao = database.chapterContentDao(),
            catalogGateway = catalogGateway,
            novelTocSyncRepository = novelTocSyncRepository,
            paginator = StaticLayoutPaginator(lineBreaker = lineBreaker),
            scope = coroutineScope,
            ioDispatcher = ioDispatcher,
            computeDispatcher = computeDispatcher,
        )
    }
    DisposableEffect(windowBuffer) {
        onDispose { windowBuffer.close() }
    }

    val snapshot by windowBuffer.snapshotFlow.collectAsStateWithLifecycle()
    val cachedChapterIdList by remember(launchRequest.aid) {
        database.chapterContentDao().observeCachedChapterIdsForNovel(launchRequest.aid)
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val cachedChapterIds = remember(cachedChapterIdList) { cachedChapterIdList.toHashSet() }

    val novelBookmarks by remember(launchRequest.aid) {
        database.bookmarkNoteDao().observeNotesForNovel(launchRequest.aid)
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    // Reading session telemetry (`READING_SESSIONS` table for Profile streak & heatmap).
    // Strictly pauses on `ON_PAUSE`, persists foreground reading on `ON_STOP` / chapter change /
    // exit, and resumes on `ON_RESUME` so background or screen-off time is never counted (#232).
    val sessionTracker = remember(launchRequest.aid) {
        ReaderSessionDurationTracker(
            initialCid = if (savedLiveCid > 0) savedLiveCid else launchRequest.cid,
            initiallyResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            initialElapsedMs = latestMonotonicClock(),
        )
    }

    suspend fun persistFlushedReadingSession(flushed: FlushableReadingSession) {
        val epochDay = latestLocalEpochDay()
        withContext(NonCancellable + ioDispatcher) {
            database.readingSessionDao().insertSession(
                ReadingSessionEntity(
                    aid = launchRequest.aid,
                    cid = flushed.cid,
                    dateEpochDay = epochDay,
                    durationSeconds = flushed.durationSeconds,
                    charactersRead = flushed.charactersRead,
                ),
            )
        }
    }

    suspend fun persistReadingProgress(
        chapter: OrderedChapterWithVolume,
        anchor: ReadingAnchor,
    ) {
        savedLiveCid = chapter.cid
        savedLiveVid = chapter.vid
        savedLiveVolumeTitle = chapter.volumeTitle
        savedLiveChapterTitle = chapter.chapterTitle
        savedLiveParagraphIndex = anchor.paragraphIndex.coerceAtLeast(0)
        savedLiveCharOffset = anchor.charOffset.coerceAtLeast(0)
        savedLiveProgressPermille = anchor.progressPermille.coerceIn(0, 1000)
        // Pause Room `reading_progress` persistence while inspecting a bookmark (`Issue #283`).
        if (bookmarkPeekState != null) return
        withContext(ioDispatcher) {
            val existingNovel = database.novelDao().getSyncHeader(launchRequest.aid)
            if (existingNovel == null) {
                database.novelDao().upsertNovel(
                    NovelEntity(
                        aid = launchRequest.aid,
                        contentLang = latestAppLang.name,
                        title = launchRequest.novelTitle.ifBlank { "AID #${launchRequest.aid}" },
                        metaSyncedAtMs = System.currentTimeMillis(),
                    ),
                )
            }
            database.readingProgressDao().upsertProgress(
                ReadingProgressEntity(
                    aid = launchRequest.aid,
                    vid = chapter.vid,
                    cid = chapter.cid,
                    volumeTitle = chapter.volumeTitle,
                    chapterTitle = chapter.chapterTitle,
                    paragraphIndex = anchor.paragraphIndex,
                    charOffset = anchor.charOffset,
                    legacyScrollPx = 0,
                    progressPermille = anchor.progressPermille,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    // Hydrate the preserved `originProgress` snapshot asynchronously when entering Bookmark Peek
    // from an external entry point (e.g. `ReadingFootprintScreen` -> Bookmarks Hub).
    LaunchedEffect(launchRequest.aid, launchRequest.preserveReadingProgress) {
        val currentPeek = bookmarkPeekState
        if (currentPeek != null && !currentPeek.originProgressLoaded) {
            val savedOrigin = try {
                withContext(ioDispatcher) {
                    database.readingProgressDao().getProgressForNovel(launchRequest.aid)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            bookmarkPeekState = bookmarkPeekState
                ?.takeIf { !it.originProgressLoaded }
                ?.copy(
                    originProgress = savedOrigin?.toReaderProgressSnapshot(),
                    originProgressLoaded = true,
                )
        }
    }

    // Pause reading timer on `ON_PAUSE`, persist foreground segment on `ON_STOP`, and resume on
    // `ON_RESUME` so background / lock-screen time is excluded while foreground reading survives
    // background process death.
    DisposableEffect(sessionTracker, lifecycleOwner) {
        val nowElapsed = latestMonotonicClock()
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            sessionTracker.onResumed(nowElapsed)
        } else {
            sessionTracker.onPaused(nowElapsed)
        }
        val sessionLifecycleObserver = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    sessionTracker.onResumed(latestMonotonicClock())
                }
                Lifecycle.Event.ON_PAUSE -> {
                    sessionTracker.onPaused(latestMonotonicClock())
                }
                Lifecycle.Event.ON_STOP -> {
                    val stopElapsed = latestMonotonicClock()
                    sessionTracker.onPaused(stopElapsed)
                    val flushed = sessionTracker.consumeFlushable(
                        nowElapsedMs = stopElapsed,
                        clearCreditedRanges = false,
                        preserveSubSecondRemainder = true,
                        stopRunning = true,
                    )
                    coroutineScope.launch(NonCancellable) {
                        if (flushed != null) {
                            persistFlushedReadingSession(flushed)
                        }
                        ContinueReadingWidgetUpdater.requestUpdate(context)
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(sessionLifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(sessionLifecycleObserver)
        }
    }

    // Flush remaining foreground reading session cleanly and refresh Home-Screen Widgets on exit.
    DisposableEffect(launchRequest.aid, sessionTracker) {
        onDispose {
            val flushed = sessionTracker.consumeFlushable(
                nowElapsedMs = latestMonotonicClock(),
                clearCreditedRanges = true,
                preserveSubSecondRemainder = false,
                stopRunning = true,
            )
            coroutineScope.launch(NonCancellable) {
                if (flushed != null) {
                    persistFlushedReadingSession(flushed)
                }
                ContinueReadingWidgetUpdater.requestUpdate(context)
            }
        }
    }

    // Track active page / chapter changes to auto-save `reading_progress` and accumulate read chars.
    LaunchedEffect(
        snapshot.activeChapter?.cid,
        snapshot.activePageIndexInCurrentChapter,
        (snapshot.currentSlot as? ChapterWindowSlot.Loaded)?.layout,
        preferences.readerPageTurnMode,
    ) {
        val activeChapter = snapshot.activeChapter ?: return@LaunchedEffect
        val flushedPreviousChapter = sessionTracker.onChapterChanged(
            nextCid = activeChapter.cid,
            nowElapsedMs = latestMonotonicClock(),
        )
        if (flushedPreviousChapter != null) {
            persistFlushedReadingSession(flushedPreviousChapter)
        }
        org.mewx.wenku8.util.CrashReporter.setKey(
            org.mewx.wenku8.util.CrashReporter.Keys.CHAPTER_CID,
            activeChapter.cid,
        )
        val activePage = snapshot.activeReaderPage ?: return@LaunchedEffect
        sessionTracker.onPageEntered(
            cid = activeChapter.cid,
            charStart = activePage.chapterCharStart,
            charEnd = activePage.chapterCharEnd,
            nowElapsedMs = latestMonotonicClock(),
        )
        if (preferences.readerPageTurnMode != ReaderPageTurnMode.CONTINUOUS_SCROLL) {
            persistReadingProgress(
                chapter = activeChapter,
                anchor = activePage.toBookmarkOrProgressAnchor(),
            )
        } else if (savedLiveCid != activeChapter.cid) {
            savedLiveCid = activeChapter.cid
            savedLiveVid = activeChapter.vid
            savedLiveVolumeTitle = activeChapter.volumeTitle
            savedLiveChapterTitle = activeChapter.chapterTitle
            savedLiveParagraphIndex = continuousScrollAnchor.paragraphIndex.coerceAtLeast(0)
            savedLiveCharOffset = continuousScrollAnchor.charOffset.coerceAtLeast(0)
            savedLiveProgressPermille = continuousScrollAnchor.progressPermille.coerceIn(0, 1000)
        }
    }

    // SAF custom `.ttf/.otf` font & custom day wallpaper pickers inside Typography Studio.
    val noFilePickerMessage = stringResource(R.string.saf_file_picker_unavailable)
    val customFontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && storageAndCacheRepository != null) {
            coroutineScope.launch {
                storageAndCacheRepository.importCustomAsset(
                    contentResolver = context.contentResolver,
                    sourceUri = uri,
                    slot = CustomAssetSlot.READER_FONT,
                ).onSuccess { file ->
                    onReaderCustomFontPathChanged(file.absolutePath)
                    snackbarHostState.showSnackbar("已应用自定义阅读字体")
                }.onFailure {
                    snackbarHostState.showSnackbar("字体文件无效，请选择标准 .ttf 或 .otf 字体")
                }
            }
        }
    }

    val bgImportedDarkMessage = stringResource(R.string.reader_appearance_bg_imported_dark)
    val bgImportedLightMessage = stringResource(R.string.reader_appearance_bg_imported_light)
    val bgImportFailedMessage = stringResource(R.string.reader_appearance_bg_import_failed)

    val customBackgroundPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null && storageAndCacheRepository != null) {
            coroutineScope.launch {
                storageAndCacheRepository.importCustomAsset(
                    contentResolver = context.contentResolver,
                    sourceUri = uri,
                    slot = CustomAssetSlot.READER_BACKGROUND,
                ).onSuccess { file ->
                    val detectedDark = withContext(ioDispatcher) {
                        analyzeCustomBackgroundIsDark(file)
                    }
                    applyReaderAppearanceConfig(
                        liveAppearanceConfig.copy(
                            customBackgroundPath = file.absolutePath,
                            customBackgroundEnabled = true,
                            customBackgroundIsDark = detectedDark,
                        ),
                    )
                    snackbarHostState.showSnackbar(
                        if (detectedDark) bgImportedDarkMessage else bgImportedLightMessage,
                    )
                }.onFailure {
                    snackbarHostState.showSnackbar(bgImportFailedMessage)
                }
            }
        }
    }

    val useSharedTtsCoordinator = ttsPlaybackCoordinator != null && speechEngineAdapter == null
    val activeTtsCoordinator = remember(launchRequest.aid, speechEngineAdapter, ttsPlaybackCoordinator) {
        if (ttsPlaybackCoordinator != null && speechEngineAdapter == null) {
            ttsPlaybackCoordinator
        } else {
            val adapter = speechEngineAdapter ?: AndroidTextToSpeechEngineAdapter(context.applicationContext)
            val audioFocus = if (speechEngineAdapter != null) {
                org.mewx.wenku8.tts.NoOpTtsAudioFocusController
            } else {
                org.mewx.wenku8.tts.AndroidTtsAudioFocusController(context.applicationContext)
            }
            val wakeLock = if (speechEngineAdapter != null) {
                org.mewx.wenku8.tts.NoOpTtsWakeLockController
            } else {
                org.mewx.wenku8.tts.AndroidTtsWakeLockController(context.applicationContext)
            }
            val fgsBridge = if (speechEngineAdapter != null) {
                org.mewx.wenku8.tts.NoOpTtsForegroundServiceBridge
            } else {
                org.mewx.wenku8.tts.AndroidTtsForegroundServiceBridge(context.applicationContext)
            }
            org.mewx.wenku8.tts.TtsPlaybackCoordinator(
                engineAdapter = adapter,
                audioFocusController = audioFocus,
                chapterLoader = org.mewx.wenku8.tts.RoomTtsChapterRepository(
                    database = database,
                    catalogGateway = catalogGateway,
                    ioDispatcher = ioDispatcher,
                    computeDispatcher = computeDispatcher,
                ),
                wakeLockController = wakeLock,
                foregroundServiceBridge = fgsBridge,
                initialPreferences = preferences,
                mainDispatcher = Dispatchers.Main.immediate,
            )
        }
    }
    DisposableEffect(activeTtsCoordinator, useSharedTtsCoordinator) {
        onDispose {
            // Shared process-scoped coordinator MUST survive screen-off, backgrounding, and
            // opening TTS Settings (#265, #267). Only dispose test-local / unshared instances.
            if (!useSharedTtsCoordinator) {
                activeTtsCoordinator.shutdown()
            }
        }
    }
    val rawTtsUiState by activeTtsCoordinator.uiState.collectAsStateWithLifecycle()
    val ttsUiState = if (rawTtsUiState.isSessionOpen &&
        rawTtsUiState.activeAid != 0 &&
        rawTtsUiState.activeAid != launchRequest.aid
    ) {
        ReaderTtsUiState(
            speechRate = rawTtsUiState.speechRate,
            pitch = rawTtsUiState.pitch,
        )
    } else {
        rawTtsUiState
    }

    val exitReaderAndStopTts: () -> Unit = {
        activeTtsCoordinator.stopIfSessionMatchesNovel(launchRequest.aid)
        onNavigateBack()
    }

    LaunchedEffect(sessionTracker, ttsUiState.isSpeaking) {
        sessionTracker.onTtsSpeakingChanged(
            isSpeaking = ttsUiState.isSpeaking,
            nowElapsedMs = latestMonotonicClock(),
        )
    }

    if (!useSharedTtsCoordinator) {
        LaunchedEffect(
            preferences.ttsBackendType,
            preferences.ttsPreferredEnginePackage,
            preferences.ttsFallbackEnginePackage,
            preferences.ttsAutoFallbackEnabled,
            preferences.ttsPreferredVoiceName,
            preferences.ttsSpeechRate,
            preferences.ttsPitch,
            preferences.ttsDefaultSleepTimerMinutes,
            preferences.ttsFollowReadingPage,
            preferences.ttsPauseOnAudioFocusLoss,
            preferences.ttsMediaSkipAction,
            preferences.ttsTextCleaningEnabled,
            preferences.ttsPronunciationRulesJson,
            preferences.ttsDualVoiceEnabled,
            preferences.ttsDialogueGenderDetectionEnabled,
            preferences.ttsDialogueFemaleVoiceName,
            preferences.ttsDialogueMaleVoiceName,
            preferences.ttsDialogueFemalePitchBoost,
            preferences.ttsRemoteProfileJson,
            latestAppLang,
        ) {
            activeTtsCoordinator.updateConfig(
                newConfig = preferences.toTtsPlaybackConfig(),
                appLanguage = latestAppLang,
            )
        }
    }

    var isUserDetachedFromTtsFollow by remember { mutableStateOf(false) }
    var returnToTtsAnchorTrigger by remember { mutableIntStateOf(0) }
    var lastProgrammaticTtsFollowElapsedMs by remember { mutableLongStateOf(0L) }
    var selectedLongPressParagraph by remember { mutableStateOf<LongPressParagraphTarget?>(null) }

    LaunchedEffect(ttsUiState.isSessionOpen) {
        if (!ttsUiState.isSessionOpen) {
            isUserDetachedFromTtsFollow = false
        }
    }
    LaunchedEffect(preferences.ttsFollowReadingPage) {
        if (preferences.ttsFollowReadingPage) {
            isUserDetachedFromTtsFollow = false
        }
    }

    LaunchedEffect(ttsUiState.fallbackNoticeMessage) {
        val msg = ttsUiState.fallbackNoticeMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        activeTtsCoordinator.clearFallbackNotice()
    }

    LaunchedEffect(ttsUiState.backgroundPlaybackNotice) {
        val msg = ttsUiState.backgroundPlaybackNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        activeTtsCoordinator.clearBackgroundPlaybackNotice()
    }

    val isAnyModalOpen =
        isTocSheetOpen || isPageModeSheetOpen || isBookmarksSheetOpen || isSearchSheetOpen ||
            selectedLongPressParagraph != null || activeArtbookState != null

    val latestReturnToBookmarkPeekOrigin = remember { arrayOfNulls<() -> Unit>(1) }

    BackHandler(enabled = activeArtbookState == null) {
        when {
            isAppearanceStudioOpen -> {
                isAppearanceStudioOpen = false
            }
            isCaptionCalibrationOpen -> {
                isCaptionCalibrationOpen = false
            }
            isTypographyPanelOpen -> {
                activeDraggingSlider = null
                dragLockedAnchor = null
                isTypographyPanelOpen = false
            }
            // Bare HUD stays transparent to system Back so summoning the 3-button nav bar
            // via HUD and tapping Back exits the reader cleanly instead of hiding Back again;
            // dismissing bare HUD without exiting is already a single tap on the page canvas.
            bookmarkPeekState?.entryOrigin == BookmarkPeekEntryOrigin.IN_READER_SHEET &&
                bookmarkPeekState?.originProgress != null &&
                latestReturnToBookmarkPeekOrigin[0] != null -> {
                latestReturnToBookmarkPeekOrigin[0]?.invoke()
            }
            else -> {
                exitReaderAndStopTts()
            }
        }
    }

    val latestVolumeKeyPagingEnabled by rememberUpdatedState(preferences.volumeKeyPagingEnabled)
    // Bypass volume-key page turning while any modal/artbook is open OR while TTS is actively
    // speaking so hardware volume keys naturally adjust speech audio volume!
    val latestIsModalOrStudioOpen by rememberUpdatedState(
        isAnyModalOpen || isTypographyPanelOpen || isCaptionCalibrationOpen ||
            isAppearanceStudioOpen || ttsUiState.isSpeaking,
    )
    val latestSnapshotForKey by rememberUpdatedState(snapshot)
    val latestPageTurnMode by rememberUpdatedState(preferences.readerPageTurnMode)
    val latestIsEinkMode by rememberUpdatedState(isEinkMode)
    val latestPagedStepHandler = remember { arrayOfNulls<(Int) -> Unit>(1) }

    val handleAndroidVolumeKeyEvent: (AndroidKeyEvent) -> Boolean = remember(windowBuffer, coroutineScope) {
        { nativeEvent ->
            val actionToRun = evaluateHardwareVolumeKeyPaging(
                volumeKeyPagingEnabled = latestVolumeKeyPagingEnabled,
                isModalOverlayOpen = latestIsModalOrStudioOpen,
                keyCode = nativeEvent.keyCode,
                action = nativeEvent.action,
                repeatCount = nativeEvent.repeatCount,
            )
            if (actionToRun != null) {
                val pagedStep = latestPagedStepHandler[0]
                if (latestPageTurnMode != ReaderPageTurnMode.CONTINUOUS_SCROLL && pagedStep != null) {
                    when (actionToRun) {
                        ReaderTapZoneAction.PREV_PAGE -> pagedStep(-1)
                        ReaderTapZoneAction.NEXT_PAGE -> pagedStep(+1)
                        ReaderTapZoneAction.TOGGLE_HUD -> Unit
                    }
                } else {
                    val snap = latestSnapshotForKey
                    val targetVirtual = when (actionToRun) {
                        ReaderTapZoneAction.PREV_PAGE -> snap.activeVirtualPageIndex - 1
                        ReaderTapZoneAction.NEXT_PAGE -> snap.activeVirtualPageIndex + 1
                        ReaderTapZoneAction.TOGGLE_HUD -> snap.activeVirtualPageIndex
                    }
                    if (targetVirtual in 0 until snap.totalVirtualPages) {
                        val originRevision = snap.coordinateRevision
                        val resolvedTarget = snap.resolveVirtualPage(targetVirtual)
                        coroutineScope.launch {
                            windowBuffer.onVirtualPageSettled(
                                virtualPageIndex = targetVirtual,
                                expectedCoordinateRevision = originRevision,
                            )
                            if (latestPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL &&
                                resolvedTarget?.page != null
                            ) {
                                dispatchContinuousScrollJump(
                                    cid = resolvedTarget.slot.chapter.cid,
                                    paragraphIndex = resolvedTarget.page.startAnchor.paragraphIndex,
                                    animated = !latestIsEinkMode,
                                )
                            }
                        }
                    }
                }
                true
            } else {
                shouldConsumeHardwareVolumeKeyEvent(
                    volumeKeyPagingEnabled = latestVolumeKeyPagingEnabled,
                    isModalOverlayOpen = latestIsModalOrStudioOpen,
                    keyCode = nativeEvent.keyCode,
                )
            }
        }
    }

    DisposableEffect(context, handleAndroidVolumeKeyEvent) {
        val host = context.findHostActivity() as? HardwareVolumeKeyHost
        host?.activeVolumeKeyInterceptor = handleAndroidVolumeKeyEvent
        onDispose {
            if (host?.activeVolumeKeyInterceptor === handleAndroidVolumeKeyEvent) {
                host.activeVolumeKeyInterceptor = null
            }
        }
    }

    val view = LocalView.current
    val surfaceBgLuminance = (
        0.299f * readerChromeColorScheme.surfaceContainer.red +
            0.587f * readerChromeColorScheme.surfaceContainer.green +
            0.114f * readerChromeColorScheme.surfaceContainer.blue
        )
    val shouldUseLightBarAppearance = when {
        activeArtbookState != null -> false
        isHudVisible && activeDraggingSlider == null -> surfaceBgLuminance > 0.5f
        else -> !palette.isDarkPalette
    }
    val shouldShowStatusBar = isHudVisible || activeArtbookState != null
    val shouldShowNavigationBar = (isHudVisible && activeDraggingSlider == null) || activeArtbookState != null
    val latestShouldUseLightBars by rememberUpdatedState(shouldUseLightBarAppearance)
    val latestShouldShowStatusBar by rememberUpdatedState(shouldShowStatusBar)
    val latestShouldShowNavigationBar by rememberUpdatedState(shouldShowNavigationBar)
    // In multi-window (split-screen / freeform / picture-in-picture) the system owns the bars (#37):
    // the reader neither hides them nor drives their icon appearance until it is fullscreen again.
    val isInMultiWindowMode = rememberIsInMultiWindowMode(context.findHostActivity())
    val readerSystemBars = remember(context, view) {
        ReaderSystemBars(context.findHostActivity()?.window, view)
    }

    DisposableEffect(readerSystemBars, view, lifecycleOwner) {
        readerSystemBars.apply(
            isInMultiWindowMode = isInMultiWindowMode.value,
            shouldUseLightBars = shouldUseLightBarAppearance,
            shouldShowStatusBar = shouldShowStatusBar,
            shouldShowNavigationBar = shouldShowNavigationBar,
        )

        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) {
                readerSystemBars.apply(
                    isInMultiWindowMode = isInMultiWindowMode.value,
                    shouldUseLightBars = latestShouldUseLightBars,
                    shouldShowStatusBar = latestShouldShowStatusBar,
                    shouldShowNavigationBar = latestShouldShowNavigationBar,
                )
            }
        }
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                readerSystemBars.apply(
                    isInMultiWindowMode = isInMultiWindowMode.value,
                    shouldUseLightBars = latestShouldUseLightBars,
                    shouldShowStatusBar = latestShouldShowStatusBar,
                    shouldShowNavigationBar = latestShouldShowNavigationBar,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            runCatching { view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener) }
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            readerSystemBars.restore()
        }
    }

    val currentOrientation = LocalConfiguration.current.orientation
    LaunchedEffect(
        shouldUseLightBarAppearance,
        shouldShowStatusBar,
        shouldShowNavigationBar,
        currentOrientation,
        isInMultiWindowMode.value,
    ) {
        readerSystemBars.apply(
            isInMultiWindowMode = isInMultiWindowMode.value,
            shouldUseLightBars = shouldUseLightBarAppearance,
            shouldShowStatusBar = shouldShowStatusBar,
            shouldShowNavigationBar = shouldShowNavigationBar,
        )
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    // Content insets. In multi-window the bars stay visible, so the text must avoid them as well as
    // the cutout. While fullscreen the reader hides the bars and their insets are transient (they
    // animate on every HUD toggle), so only the stable cutout and caption bar are applied there —
    // the caption bar is `0` on phones and covers maximized freeform / desktop windows instead.
    val readerSafeInsets = if (isInMultiWindowMode.value) {
        WindowInsets.systemBars.union(WindowInsets.displayCutout)
    } else {
        WindowInsets.displayCutout.union(WindowInsets.captionBar)
    }
    val safeLeftPx = readerSafeInsets.getLeft(density, androidx.compose.ui.unit.LayoutDirection.Ltr)
    val safeRightPx = readerSafeInsets.getRight(density, androidx.compose.ui.unit.LayoutDirection.Ltr)
    val safeTopPx = readerSafeInsets.getTop(density)
    val safeBottomPx = readerSafeInsets.getBottom(density)
    val maxHeaderTopCutoutLiftPx = if (isInMultiWindowMode.value) {
        0f
    } else {
        WindowInsets.displayCutout.getTop(density).toFloat()
    }
    val displayCornerRadiiPx = rememberReaderDisplayCornerRadiiPx()

    val verticalHingeBounds by produceState<ReaderVerticalHingeBounds?>(
        initialValue = null,
        key1 = context,
        key2 = safeLeftPx,
    ) {
        val activity = context.findHostActivity() ?: return@produceState
        runCatching {
            WindowInfoTracker.getOrCreate(activity)
                .windowLayoutInfo(activity)
                .collect { layoutInfo ->
                    val verticalFold = layoutInfo.displayFeatures
                        .filterIsInstance<FoldingFeature>()
                        .firstOrNull { it.orientation == FoldingFeature.Orientation.VERTICAL }
                    value = verticalFold?.let { fold ->
                        ReaderVerticalHingeBounds(
                            leftPx = (fold.bounds.left - safeLeftPx).toFloat(),
                            rightPx = (fold.bounds.right - safeLeftPx).toFloat(),
                        )
                    }
                }
        }
    }

    MaterialExpressiveTheme(
        colorScheme = readerChromeColorScheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawReaderPaperBackground(
                    paperBackground = palette.backgroundColor,
                    parchmentAssets = parchmentAssets,
                )
            }
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                handleAndroidVolumeKeyEvent(keyEvent.nativeKeyEvent)
            }
            .testTag(ReaderTestTags.SCREEN),
    ) {
        // No hard-coded px floors (#37): a short split-screen pane is paginated against its REAL
        // height. A pane is unmeasured (`0 x 0`) on the very first frame and again for a frame or two
        // while a split-screen divider settles or a freeform window is collapsed. Nothing is laid
        // out for such a frame, but everything below stays mounted: tearing it down mid-reading would
        // reset the pager, cancel the chapter open in flight and close an open lightbox or sheet.
        val rawViewportWidthPx = constraints.maxWidth - safeLeftPx - safeRightPx
        val rawViewportHeightPx = constraints.maxHeight - safeTopPx - safeBottomPx
        val paneMaxWidthDp = with(density) { constraints.maxWidth.toDp() }
        val paneMaxHeightDp = with(density) { constraints.maxHeight.toDp() }
        // Liveness fallback (#37 follow-up): a pane whose safe insets exceed its own size (a
        // freeform window collapsed below its caption bar, a divider slammed against the screen
        // edge) never reaches a positive viewport, and waiting forever would leave the reader blank
        // for as long as that window shape lasts. After a grace period — long enough to never catch
        // a settling divider — pagination falls back to [MinUsableReaderViewport] so the chapter
        // still opens and reading state stays live; the moment the real viewport turns positive,
        // pagination converges onto it. Positive (real) viewports are never fabricated: a valid but
        // tiny pane paginates against its true, small size.
        var degradeToMinimumViewport by remember { mutableStateOf(false) }
        val isViewportMeasuredNow = rememberUpdatedState(
            rawViewportWidthPx > 0 && rawViewportHeightPx > 0,
        )
        LaunchedEffect(Unit) {
            snapshotFlow { isViewportMeasuredNow.value }.collectLatest { measured ->
                if (measured) {
                    degradeToMinimumViewport = false
                } else {
                    delay(UNMEASURED_VIEWPORT_GRACE_MS)
                    degradeToMinimumViewport = true
                }
            }
        }
        val minUsableViewportPx = with(density) { MinUsableReaderViewport.toPx() }.roundToInt()
        val viewportWidthPx = if (degradeToMinimumViewport && rawViewportWidthPx <= 0) {
            minUsableViewportPx
        } else {
            rawViewportWidthPx
        }
        val viewportHeightPx = if (degradeToMinimumViewport && rawViewportHeightPx <= 0) {
            minUsableViewportPx
        } else {
            rawViewportHeightPx
        }
        val isViewportMeasured = viewportWidthPx > 0 && viewportHeightPx > 0

        val captionGeometry = remember(
            density.density,
            density.fontScale,
            displayCornerRadiiPx,
            safeLeftPx,
            safeTopPx,
            safeRightPx,
            safeBottomPx,
            maxHeaderTopCutoutLiftPx,
            viewportWidthPx,
            viewportHeightPx,
            liveCaptionLayoutConfig,
            layoutDirection,
        ) {
            resolveReaderCaptionGeometry(
                density = density,
                cornerRadiiPx = displayCornerRadiiPx,
                outerSafeInsetsPx = ReaderOuterSafeInsetsPx(
                    leftPx = safeLeftPx.toFloat(),
                    topPx = safeTopPx.toFloat(),
                    rightPx = safeRightPx.toFloat(),
                    bottomPx = safeBottomPx.toFloat(),
                ),
                maxHeaderTopCutoutLiftPx = maxHeaderTopCutoutLiftPx,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                captionLayout = liveCaptionLayoutConfig,
                layoutDirection = layoutDirection,
            )
        }

        val spreadGeometry = remember(
            preferences.readerColumnMode,
            viewportWidthPx,
            viewportHeightPx,
            density.density,
            liveFontSizeSp,
            livePageEdgeDistanceDp,
            verticalHingeBounds,
        ) {
            with(density) {
                resolveReaderSpreadGeometry(
                    columnMode = preferences.readerColumnMode,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    density = this.density,
                    fontSizePx = liveFontSizeSp.sp.toPx(),
                    pageEdgeDistancePx = livePageEdgeDistanceDp.dp.toPx(),
                    verticalHinge = verticalHingeBounds,
                )
            }
        }

        // `null` while the viewport is unmeasured: a frame without size has no layout, and a
        // fabricated one would only be thrown away and redone once real bounds arrive.
        val currentLayoutConfig: ReaderLayoutConfig? = remember(
            isViewportMeasured,
            viewportWidthPx,
            viewportHeightPx,
            density.density,
            density.fontScale,
            liveFontSizeSp,
            liveLineDistanceDp,
            liveParagraphDistanceDp,
            livePageEdgeDistanceDp,
            captionGeometry.headerEdgeReservePx,
            captionGeometry.footerEdgeReservePx,
            palette.customTypeface,
            preferences.readerPageTurnMode,
            preferences.readerTextJustifyEnabled,
            spreadGeometry,
        ) {
            if (!isViewportMeasured) {
                null
            } else {
                with(density) {
                    ReaderLayoutConfig(
                        viewportWidthPx = viewportWidthPx,
                        viewportHeightPx = viewportHeightPx,
                        fontSizePx = liveFontSizeSp.sp.toPx(),
                        lineDistancePx = liveLineDistanceDp.dp.toPx(),
                        paragraphDistancePx = liveParagraphDistanceDp.dp.toPx(),
                        pageEdgeDistancePx = livePageEdgeDistanceDp.dp.toPx(),
                        headerReservePx = captionGeometry.headerEdgeReservePx,
                        footerReservePx = captionGeometry.footerEdgeReservePx,
                        typeface = palette.customTypeface,
                        isVerticalBunkobon = preferences.readerPageTurnMode == ReaderPageTurnMode.VERTICAL_BUNKOBON,
                        justifyText = preferences.readerTextJustifyEnabled,
                        columnCount = spreadGeometry.columnCount,
                        columnGapPx = spreadGeometry.columnGapPx,
                        spineCenterXPx = spreadGeometry.spineCenterXPx,
                    )
                }
            }
        }

        val boundedInitialVirtualPage = if (snapshot.totalVirtualPages > 0) {
            snapshot.activeVirtualPageIndex.coerceIn(0, snapshot.totalVirtualPages - 1)
        } else {
            0
        }
        val pagerState = rememberPagerState(
            initialPage = boundedInitialVirtualPage,
        ) {
            snapshot.totalVirtualPages.coerceAtLeast(1)
        }

        var programmaticSnapCount by remember { mutableIntStateOf(0) }
        val inFlightStepRef = remember { arrayOfNulls<InFlightStepTarget>(1) }
        val interruptedStepRef = remember { arrayOfNulls<InFlightStepTarget>(1) }
        var stepAnimationJob by remember { mutableStateOf<Job?>(null) }
        val latestWindowSnapshot by rememberUpdatedState(snapshot)
        val syncedSnapshotTracker = remember {
            PagerCoordinateSyncTracker(
                revision = snapshot.coordinateRevision,
                currentCid = snapshot.currentSlot?.chapter?.cid ?: 0,
                currentSlotLoaded = snapshot.currentSlot is ChapterWindowSlot.Loaded,
                prevPageCount = snapshot.prevPageCount,
                activeVirtualPageIndex = snapshot.activeVirtualPageIndex,
                layoutConfig = snapshot.layoutConfig,
            )
        }

        val latestLayoutConfig by rememberUpdatedState(currentLayoutConfig)

        // Open requested chapter on initial mount (or restored live chapter/anchor after Activity
        // recreation) keyed strictly on chapter identity — NEVER on `currentLayoutConfig` — so
        // async immersive bar hides, display-cutout updates, rotations, or typography changes can
        // never cancel an in-flight open and leave the reader stranded on a blank viewport (#235).
        LaunchedEffect(windowBuffer, launchRequest.aid, launchRequest.cid) {
            val restoringFromSavedState = savedLiveCid > 0
            val targetCid = if (restoringFromSavedState) savedLiveCid else launchRequest.cid
            val targetVid = if (restoringFromSavedState && savedLiveVid > 0) {
                savedLiveVid
            } else {
                launchRequest.vid
            }
            val targetVolumeTitle = if (restoringFromSavedState && savedLiveVolumeTitle.isNotBlank()) {
                savedLiveVolumeTitle
            } else {
                launchRequest.volumeTitle
            }
            val targetChapterTitle = if (restoringFromSavedState && savedLiveChapterTitle.isNotBlank()) {
                savedLiveChapterTitle
            } else {
                launchRequest.chapterTitle
            }
            val resolvedInitialAnchor = if (restoringFromSavedState) {
                ReadingAnchor(
                    paragraphIndex = savedLiveParagraphIndex.coerceAtLeast(0),
                    charOffset = savedLiveCharOffset.coerceAtLeast(0),
                    progressPermille = savedLiveProgressPermille.coerceIn(0, 1000),
                )
            } else if (launchRequest.initialParagraphIndex >= 0) {
                ReadingAnchor(
                    paragraphIndex = launchRequest.initialParagraphIndex,
                    charOffset = launchRequest.initialCharOffset.coerceAtLeast(0),
                )
            } else {
                val saved = try {
                    withContext(ioDispatcher) {
                        database.readingProgressDao().getProgressForNovel(launchRequest.aid)
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    null
                }
                if (saved != null && saved.cid == launchRequest.cid) {
                    ReadingAnchor(
                        paragraphIndex = saved.paragraphIndex,
                        charOffset = saved.charOffset,
                        progressPermille = saved.progressPermille,
                    )
                } else {
                    ReadingAnchor()
                }
            }
            continuousScrollAnchor = resolvedInitialAnchor
            if (resolvedInitialAnchor.paragraphIndex > 0) {
                dispatchContinuousScrollJump(
                    cid = targetCid,
                    paragraphIndex = resolvedInitialAnchor.paragraphIndex,
                    animated = false,
                )
            }
            windowBuffer.openChapter(
                cid = targetCid,
                initialAnchor = resolvedInitialAnchor,
                layoutConfig = awaitMeasuredLayoutConfig { latestLayoutConfig },
                fallbackVid = targetVid,
                fallbackVolumeTitle = targetVolumeTitle,
                fallbackChapterTitle = targetChapterTitle,
            )
        }

        // Re-paginate in memory whenever `currentLayoutConfig` changes; if an initial `openChapter`
        // is still in flight, `ChapterWindowBuffer.updateLayoutConfig` records the newest config
        // without cancelling IO so `openChapter` converges directly onto the latest viewport (#235).
        LaunchedEffect(windowBuffer, currentLayoutConfig) {
            val layoutConfig = currentLayoutConfig ?: return@LaunchedEffect
            val snap = latestWindowSnapshot
            // Preserve any live/in-flight paged target (e.g. fast Page 1 -> Page 2 flip while
            // immersive system bars asynchronously hide and expand viewportHeightPx).
            // Anchor to `currentPage`, never `targetPage`: `targetPage` flips to the swipe target
            // once the drag crosses Pager's 56dp position threshold (~13-15% of a page) while the
            // page being read (`currentPage`, flips at 50%) still fills most of the viewport.
            val livePagedAnchor = if (preferences.readerPageTurnMode != ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                val stepTarget = (inFlightStepRef[0] ?: interruptedStepRef[0])
                    ?.takeIf { it.coordinateRevision == snap.coordinateRevision }
                    ?.targetVirtualPage
                val candidateVirtual = stepTarget
                    ?: if (syncedSnapshotTracker.revision == snap.coordinateRevision) {
                        pagerState.currentPage
                    } else {
                        null
                    }
                candidateVirtual
                    ?.let { snap.resolveVirtualPage(it) }
                    ?.takeIf { it.role == WindowSlotRole.CURRENT }
                    ?.page
                    ?.startAnchor
            } else {
                null
            }
            windowBuffer.updateLayoutConfig(
                newConfig = layoutConfig,
                lockedAnchorOverride = dragLockedAnchor ?: livePagedAnchor,
            )
        }

        val curLoadedSlotForSync = snapshot.currentSlot as? ChapterWindowSlot.Loaded
        val isPrevSlotTranslationOnly =
            syncedSnapshotTracker.currentSlotLoaded &&
                curLoadedSlotForSync != null &&
                syncedSnapshotTracker.currentCid == curLoadedSlotForSync.chapter.cid &&
                syncedSnapshotTracker.layoutConfig == snapshot.layoutConfig &&
                snapshot.prevPageCount != syncedSnapshotTracker.prevPageCount

        if (syncedSnapshotTracker.revision != snapshot.coordinateRevision) {
            val oldRevision = syncedSnapshotTracker.revision
            val deltaPrev = snapshot.prevPageCount - syncedSnapshotTracker.prevPageCount
            syncedSnapshotTracker.revision = snapshot.coordinateRevision
            syncedSnapshotTracker.currentCid = snapshot.currentSlot?.chapter?.cid ?: 0
            syncedSnapshotTracker.currentSlotLoaded = curLoadedSlotForSync != null
            syncedSnapshotTracker.prevPageCount = snapshot.prevPageCount
            syncedSnapshotTracker.activeVirtualPageIndex = snapshot.activeVirtualPageIndex
            syncedSnapshotTracker.layoutConfig = snapshot.layoutConfig
            syncedSnapshotTracker.lastRevisionWasPrevSlotTranslationOnly = isPrevSlotTranslationOnly

            if (snapshot.totalVirtualPages > 0) {
                val maxPage = snapshot.totalVirtualPages - 1
                if (isPrevSlotTranslationOnly) {
                    syncedSnapshotTracker.wasScrollingAtExplicitReset = false
                    val interruptedStep = interruptedStepRef[0]
                    if (interruptedStep != null && interruptedStep.coordinateRevision == oldRevision) {
                        interruptedStep.targetVirtualPage =
                            (interruptedStep.targetVirtualPage + deltaPrev).coerceIn(0, maxPage)
                        interruptedStep.coordinateRevision = snapshot.coordinateRevision
                    }
                    val activeStep = inFlightStepRef[0]
                    if (activeStep != null && activeStep.coordinateRevision == oldRevision) {
                        val shiftedStepTarget = (activeStep.targetVirtualPage + deltaPrev).coerceIn(0, maxPage)
                        activeStep.targetVirtualPage = shiftedStepTarget
                        activeStep.coordinateRevision = snapshot.coordinateRevision
                        val shiftedCurrent = (pagerState.currentPage + deltaPrev).coerceIn(0, maxPage)
                        pagerState.requestScrollToPage(
                            page = shiftedCurrent,
                            pageOffsetFraction = pagerState.currentPageOffsetFraction,
                        )
                        syncedSnapshotTracker.pendingPostSyncSettlePage = shiftedStepTarget
                        syncedSnapshotTracker.pendingPostSyncShouldAnimate = false
                    } else {
                        val shiftedCurrent = (pagerState.currentPage + deltaPrev).coerceIn(0, maxPage)
                        val wasScrolling = pagerState.isScrollInProgress
                        val shiftedTarget = if (wasScrolling) {
                            (pagerState.targetPage + deltaPrev).coerceIn(0, maxPage)
                        } else {
                            shiftedCurrent
                        }
                        val keepFraction = if (wasScrolling) {
                            pagerState.currentPageOffsetFraction
                        } else {
                            0f
                        }
                        if (pagerState.currentPage != shiftedCurrent ||
                            pagerState.currentPageOffsetFraction != keepFraction
                        ) {
                            pagerState.requestScrollToPage(
                                page = shiftedCurrent,
                                pageOffsetFraction = keepFraction,
                            )
                        }
                        val strandedNonZeroScroll = wasScrolling && kotlin.math.abs(keepFraction) > 0.0005f
                        syncedSnapshotTracker.pendingPostSyncSettlePage = when {
                            // `requestScrollToPage` cancels any in-flight swipe/fling (`stopScroll()`).
                            // Always schedule a post-sync settle back to `0f` so the pager never
                            // stays frozen at a fractional offset!
                            strandedNonZeroScroll -> shiftedTarget
                            !wasScrolling && shiftedCurrent != snapshot.activeVirtualPageIndex -> shiftedCurrent
                            else -> -1
                        }
                        syncedSnapshotTracker.pendingPostSyncShouldAnimate = strandedNonZeroScroll
                    }
                } else {
                    inFlightStepRef[0] = null
                    interruptedStepRef[0] = null
                    syncedSnapshotTracker.pendingPostSyncSettlePage = -1
                    syncedSnapshotTracker.pendingPostSyncShouldAnimate = false
                    syncedSnapshotTracker.wasScrollingAtExplicitReset = pagerState.isScrollInProgress
                    val target = snapshot.activeVirtualPageIndex.coerceIn(0, maxPage)
                    if (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f) {
                        pagerState.requestScrollToPage(page = target, pageOffsetFraction = 0f)
                    }
                }
            }
        }

        // Only realign programmatically when `coordinateRevision` shifts (never on background
        // `nextSlot` prefetch changing `totalVirtualPages` or post-settle `activeVirtualPageIndex`!).
        LaunchedEffect(snapshot.coordinateRevision) {
            val rev = snapshot.coordinateRevision
            if (snapshot.totalVirtualPages <= 0) return@LaunchedEffect
            val maxPage = snapshot.totalVirtualPages - 1

            if (syncedSnapshotTracker.lastRevisionWasPrevSlotTranslationOnly) {
                val settleTarget = syncedSnapshotTracker.pendingPostSyncSettlePage
                val shouldAnimateSettle = syncedSnapshotTracker.pendingPostSyncShouldAnimate
                if (settleTarget in 0..maxPage) {
                    syncedSnapshotTracker.pendingPostSyncSettlePage = -1
                    syncedSnapshotTracker.pendingPostSyncShouldAnimate = false
                    var settleInterrupted = false
                    if (pagerState.currentPage != settleTarget || pagerState.currentPageOffsetFraction != 0f) {
                        val instantFlip = latestIsEinkMode ||
                            latestPageTurnMode == ReaderPageTurnMode.EINK_INSTANT
                        programmaticSnapCount += 1
                        try {
                            if (shouldAnimateSettle && !instantFlip) {
                                try {
                                    pagerState.animateScrollToPage(settleTarget)
                                } catch (ce: CancellationException) {
                                    if (!currentCoroutineContext().isActive) throw ce
                                    settleInterrupted = true
                                }
                            } else {
                                pagerState.scrollToPage(settleTarget)
                            }
                        } finally {
                            programmaticSnapCount -= 1
                        }
                    }
                    if (!settleInterrupted) {
                        if (inFlightStepRef[0] == null) {
                            interruptedStepRef[0] = null
                        }
                        windowBuffer.onVirtualPageSettled(
                            virtualPageIndex = settleTarget,
                            expectedCoordinateRevision = rev,
                        )
                    }
                }
            } else {
                stepAnimationJob?.cancel()
                val target = snapshot.activeVirtualPageIndex.coerceIn(0, maxPage)
                val needsExplicitScrollCancel = syncedSnapshotTracker.wasScrollingAtExplicitReset &&
                    (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f)
                val driftedWhileIdle = !pagerState.isScrollInProgress &&
                    programmaticSnapCount == 0 &&
                    inFlightStepRef[0] == null &&
                    (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f)
                if (needsExplicitScrollCancel || driftedWhileIdle) {
                    programmaticSnapCount += 1
                    try {
                        pagerState.scrollToPage(target)
                    } finally {
                        programmaticSnapCount -= 1
                    }
                }
            }
        }

        // Realign `pagerState` when switching from `CONTINUOUS_SCROLL` back into any paged mode.
        var previousPageTurnMode by remember { mutableStateOf(preferences.readerPageTurnMode) }
        LaunchedEffect(preferences.readerPageTurnMode) {
            val wasContinuous = previousPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL
            previousPageTurnMode = preferences.readerPageTurnMode
            if (wasContinuous &&
                preferences.readerPageTurnMode != ReaderPageTurnMode.CONTINUOUS_SCROLL &&
                snapshot.totalVirtualPages > 0
            ) {
                val target = snapshot.activeVirtualPageIndex.coerceIn(0, snapshot.totalVirtualPages - 1)
                if (pagerState.currentPage != target || pagerState.currentPageOffsetFraction != 0f) {
                    programmaticSnapCount += 1
                    try {
                        pagerState.scrollToPage(target)
                    } finally {
                        programmaticSnapCount -= 1
                    }
                }
            }
        }

        var hasUserDraggedPager by remember { mutableStateOf(false) }
        LaunchedEffect(pagerState) {
            pagerState.interactionSource.interactions.collect { interaction ->
                if (interaction is DragInteraction.Start) {
                    hasUserDraggedPager = true
                }
            }
        }

        LaunchedEffect(pagerState) {
            snapshotFlow {
                IdlePagerObservation(
                    settledPage = pagerState.settledPage,
                    currentPage = pagerState.currentPage,
                    hasStrandedOffset = kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.0005f,
                    isScrolling = pagerState.isScrollInProgress,
                    coordinateRevision = latestWindowSnapshot.coordinateRevision,
                )
            }
                .distinctUntilChanged()
                .collect { obs ->
                    val curSnap = latestWindowSnapshot
                    if (!obs.isScrolling &&
                        programmaticSnapCount == 0 &&
                        inFlightStepRef[0] == null
                    ) {
                        interruptedStepRef[0] = null
                        if (obs.hasStrandedOffset &&
                            curSnap.totalVirtualPages > 0 &&
                            curSnap.coordinateRevision == obs.coordinateRevision &&
                            syncedSnapshotTracker.revision == obs.coordinateRevision
                        ) {
                            val snapPage = obs.currentPage.coerceIn(0, curSnap.totalVirtualPages - 1)
                            val instantFlip = latestIsEinkMode ||
                                latestPageTurnMode == ReaderPageTurnMode.EINK_INSTANT
                            programmaticSnapCount += 1
                            try {
                                if (instantFlip) {
                                    pagerState.scrollToPage(snapPage)
                                } else {
                                    try {
                                        pagerState.animateScrollToPage(snapPage)
                                    } catch (ce: CancellationException) {
                                        if (!currentCoroutineContext().isActive) throw ce
                                    }
                                }
                            } finally {
                                programmaticSnapCount -= 1
                            }
                            return@collect
                        }
                        if (curSnap.currentSlot != null &&
                            curSnap.coordinateRevision == obs.coordinateRevision &&
                            syncedSnapshotTracker.revision == obs.coordinateRevision &&
                            obs.currentPage == obs.settledPage &&
                            obs.settledPage != curSnap.activeVirtualPageIndex
                        ) {
                            val settledFromUserDrag = hasUserDraggedPager
                            hasUserDraggedPager = false
                            if (settledFromUserDrag && ttsUiState.isSessionOpen) {
                                isUserDetachedFromTtsFollow = true
                            }
                            if (obs.settledPage != windowBuffer.snapshotFlow.value.activeVirtualPageIndex) {
                                windowBuffer.onVirtualPageSettled(
                                    virtualPageIndex = obs.settledPage,
                                    expectedCoordinateRevision = obs.coordinateRevision,
                                )
                            }
                        } else if (!obs.isScrolling) {
                            hasUserDraggedPager = false
                        }
                    }
                }
        }

        fun stepPageBy(delta: Int) {
            if (snapshot.totalVirtualPages <= 0) return
            if (ttsUiState.isSessionOpen) {
                isUserDetachedFromTtsFollow = true
            }
            val originRevision = snapshot.coordinateRevision
            val existingStep = (inFlightStepRef[0] ?: interruptedStepRef[0])
                ?.takeIf { it.coordinateRevision == originRevision }
            interruptedStepRef[0] = null
            val wasScrollingBeforeStep = existingStep != null || pagerState.isScrollInProgress
            val basePage = existingStep?.targetVirtualPage
                ?: if (syncedSnapshotTracker.revision == originRevision &&
                    pagerState.currentPage in 0 until snapshot.totalVirtualPages
                ) {
                    if (pagerState.isScrollInProgress) pagerState.targetPage else pagerState.currentPage
                } else {
                    snapshot.activeVirtualPageIndex
                }
            val targetVirtual = basePage + delta
            if (targetVirtual !in 0 until snapshot.totalVirtualPages) return

            val stepRecord = InFlightStepTarget(
                targetVirtualPage = targetVirtual,
                coordinateRevision = originRevision,
            )
            inFlightStepRef[0] = stepRecord
            val previousJob = stepAnimationJob
            stepAnimationJob = coroutineScope.launch {
                previousJob?.cancel()
                val instantFlip = isEinkMode ||
                    preferences.readerPageTurnMode == ReaderPageTurnMode.EINK_INSTANT
                programmaticSnapCount += 1
                var cancelledOrInterrupted = false
                try {
                    if (wasScrollingBeforeStep) {
                        // Let `HorizontalPager`'s `DraggableNode` channel consumer process `DragStopped`
                        // and enqueue `ScrollingLogic.onDragStopped` (`MutatePriority.Default`) first so
                        // our new step animation preempts the 0-velocity snap-back instead of vice versa.
                        yield()
                        yield()
                    }
                    if (instantFlip) {
                        pagerState.scrollToPage(stepRecord.targetVirtualPage)
                    } else {
                        var retriedDefaultPreemption = false
                        while (true) {
                            val revBeforeAnimate = stepRecord.coordinateRevision
                            try {
                                pagerState.animateScrollToPage(stepRecord.targetVirtualPage)
                                break
                            } catch (ce: CancellationException) {
                                if (!currentCoroutineContext().isActive) {
                                    cancelledOrInterrupted = true
                                    throw ce
                                }
                                if (!retriedDefaultPreemption &&
                                    syncedSnapshotTracker.revision == revBeforeAnimate
                                ) {
                                    retriedDefaultPreemption = true
                                    continue
                                }
                                cancelledOrInterrupted = true
                                if (syncedSnapshotTracker.revision == stepRecord.coordinateRevision) {
                                    interruptedStepRef[0] = stepRecord
                                }
                                break
                            }
                        }
                    }
                } finally {
                    programmaticSnapCount -= 1
                    if (inFlightStepRef[0] === stepRecord) {
                        inFlightStepRef[0] = null
                    }
                }
                if (!cancelledOrInterrupted) {
                    windowBuffer.onVirtualPageSettled(
                        virtualPageIndex = stepRecord.targetVirtualPage,
                        expectedCoordinateRevision = stepRecord.coordinateRevision,
                    )
                }
            }
        }
        latestPagedStepHandler[0] = ::stepPageBy

        val bookmarkPeekReturnedSnackbar = stringResource(R.string.reader_bookmark_peek_returned_snackbar)
        val bookmarkPeekCommittedSnackbar = stringResource(R.string.reader_bookmark_peek_committed_snackbar)
        val bookmarkPeekTtsCommittedSnackbar = stringResource(R.string.reader_bookmark_peek_tts_committed_snackbar)
        val bookmarkPeekMinimizedSnackbar = stringResource(R.string.reader_bookmark_peek_minimized_snackbar)

        suspend fun navigateToChapterAnchor(
            targetCid: Int,
            targetAnchor: ReadingAnchor = ReadingAnchor(),
            fallbackVid: Int = launchRequest.vid,
            fallbackVolumeTitle: String = launchRequest.volumeTitle,
            fallbackChapterTitle: String = launchRequest.chapterTitle,
            persistIfScrollSameChapter: Boolean = true,
        ) {
            val prevChapter = snapshot.activeChapter
            val loadedCur = snapshot.currentSlot as? ChapterWindowSlot.Loaded
            if (prevChapter?.cid == targetCid && loadedCur != null) {
                if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                    continuousScrollAnchor = targetAnchor
                    continuousScrollProgress = (targetAnchor.progressPermille.coerceIn(0, 1000) / 1000f)
                    dispatchContinuousScrollJump(
                        cid = targetCid,
                        paragraphIndex = targetAnchor.paragraphIndex,
                        animated = false,
                    )
                    windowBuffer.syncActiveAnchorInCurrentChapter(targetAnchor)
                    if (persistIfScrollSameChapter) {
                        persistReadingProgress(prevChapter, targetAnchor)
                    }
                } else {
                    inFlightStepRef[0] = null
                    interruptedStepRef[0] = null
                    stepAnimationJob?.cancel()
                    val originRevision = snapshot.coordinateRevision
                    val resolvedLocal = loadedCur.layout.resolvePageIndexForAnchor(targetAnchor)
                    val targetVirtual = snapshot.prevPageCount + resolvedLocal
                    programmaticSnapCount += 1
                    try {
                        pagerState.scrollToPage(targetVirtual)
                    } finally {
                        programmaticSnapCount -= 1
                    }
                    windowBuffer.onVirtualPageSettled(
                        virtualPageIndex = targetVirtual,
                        expectedCoordinateRevision = originRevision,
                    )
                }
            } else {
                continuousScrollAnchor = targetAnchor
                continuousScrollProgress = (targetAnchor.progressPermille.coerceIn(0, 1000) / 1000f)
                dispatchContinuousScrollJump(
                    cid = targetCid,
                    paragraphIndex = targetAnchor.paragraphIndex,
                    animated = false,
                )
                val meta = snapshot.orderedToc.firstOrNull { it.cid == targetCid }
                windowBuffer.openChapter(
                    cid = targetCid,
                    initialAnchor = targetAnchor,
                    layoutConfig = awaitMeasuredLayoutConfig { latestLayoutConfig },
                    fallbackVid = meta?.vid ?: fallbackVid,
                    fallbackVolumeTitle = meta?.volumeTitle ?: fallbackVolumeTitle,
                    fallbackChapterTitle = meta?.chapterTitle ?: fallbackChapterTitle,
                )
            }
        }

        fun jumpToBookmarkInPeekMode(note: BookmarkNoteEntity) {
            if (ttsUiState.isSessionOpen) {
                isUserDetachedFromTtsFollow = true
            }
            undoJumpState = null
            isBookmarkPeekPillMinimized = false
            activeFocalHighlight = ActiveFocalHighlightState(
                cid = note.cid,
                blockIndex = note.startParagraph,
            )
            val existingPeek = bookmarkPeekState
            val preservedOrigin: ReaderProgressSnapshot? = if (existingPeek != null) {
                existingPeek.originProgress
            } else {
                val prevChapter = snapshot.activeChapter
                if (prevChapter != null) {
                    if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                        ReaderProgressSnapshot(
                            vid = prevChapter.vid,
                            cid = prevChapter.cid,
                            volumeTitle = prevChapter.volumeTitle,
                            chapterTitle = prevChapter.chapterTitle,
                            paragraphIndex = continuousScrollAnchor.paragraphIndex.coerceAtLeast(0),
                            charOffset = continuousScrollAnchor.charOffset.coerceAtLeast(0),
                            progressPermille = continuousScrollAnchor.progressPermille.coerceIn(0, 1000),
                            pageIndexOneBased = 0,
                        )
                    } else {
                        val prevPage = snapshot.activeReaderPage
                        val prevAnchor = prevPage?.toBookmarkOrProgressAnchor() ?: ReadingAnchor(
                            paragraphIndex = savedLiveParagraphIndex.coerceAtLeast(0),
                            charOffset = savedLiveCharOffset.coerceAtLeast(0),
                            progressPermille = savedLiveProgressPermille.coerceIn(0, 1000),
                        )
                        ReaderProgressSnapshot(
                            vid = prevChapter.vid,
                            cid = prevChapter.cid,
                            volumeTitle = prevChapter.volumeTitle,
                            chapterTitle = prevChapter.chapterTitle,
                            paragraphIndex = prevAnchor.paragraphIndex.coerceAtLeast(0),
                            charOffset = prevAnchor.charOffset.coerceAtLeast(0),
                            progressPermille = prevAnchor.progressPermille.coerceIn(0, 1000),
                            pageIndexOneBased = if (prevPage != null) prevPage.pageIndexInChapter + 1 else 0,
                        )
                    }
                } else {
                    null
                }
            }
            bookmarkPeekState = ReaderBookmarkPeekState(
                entryOrigin = existingPeek?.entryOrigin ?: BookmarkPeekEntryOrigin.IN_READER_SHEET,
                originProgress = preservedOrigin,
                originProgressLoaded = existingPeek?.originProgressLoaded ?: true,
                bookmarkCid = note.cid,
                bookmarkChapterTitle = note.chapterTitle,
            )
            val targetAnchor = ReadingAnchor(
                paragraphIndex = note.startParagraph.coerceAtLeast(0),
                charOffset = note.startChar.coerceAtLeast(0),
            )
            coroutineScope.launch {
                navigateToChapterAnchor(
                    targetCid = note.cid,
                    targetAnchor = targetAnchor,
                    fallbackVid = note.vid.takeIf { it > 0 } ?: launchRequest.vid,
                    fallbackVolumeTitle = launchRequest.volumeTitle,
                    fallbackChapterTitle = note.chapterTitle.ifBlank { launchRequest.chapterTitle },
                    persistIfScrollSameChapter = false,
                )
            }
        }

        fun returnToBookmarkPeekOrigin() {
            val origin = bookmarkPeekState?.originProgress ?: return
            isInitialBookmarkPeekDismissed = true
            bookmarkPeekState = null
            isBookmarkPeekPillMinimized = false
            isHudVisible = false
            undoJumpState = null
            activeFocalHighlight = null
            val targetAnchor = ReadingAnchor(
                paragraphIndex = origin.paragraphIndex.coerceAtLeast(0),
                charOffset = origin.charOffset.coerceAtLeast(0),
                progressPermille = origin.progressPermille.coerceIn(0, 1000),
            )
            coroutineScope.launch {
                navigateToChapterAnchor(
                    targetCid = origin.cid,
                    targetAnchor = targetAnchor,
                    fallbackVid = origin.vid.takeIf { it > 0 } ?: launchRequest.vid,
                    fallbackVolumeTitle = origin.volumeTitle.ifBlank { launchRequest.volumeTitle },
                    fallbackChapterTitle = origin.chapterTitle.ifBlank { launchRequest.chapterTitle },
                    persistIfScrollSameChapter = true,
                )
                snackbarHostState.showSnackbar(bookmarkPeekReturnedSnackbar)
            }
        }
        latestReturnToBookmarkPeekOrigin[0] = ::returnToBookmarkPeekOrigin

        fun commitBookmarkPeekAsReadingProgress(
            snackbarMessage: String? = bookmarkPeekCommittedSnackbar,
        ) {
            if (bookmarkPeekState == null) return
            isInitialBookmarkPeekDismissed = true
            bookmarkPeekState = null
            isBookmarkPeekPillMinimized = false
            isHudVisible = false
            val activeChapter = snapshot.activeChapter
            val currentAnchor = if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                continuousScrollAnchor
            } else {
                snapshot.activeReaderPage?.toBookmarkOrProgressAnchor()
            }
            coroutineScope.launch {
                if (activeChapter != null && currentAnchor != null) {
                    persistReadingProgress(activeChapter, currentAnchor)
                }
                if (snackbarMessage != null) {
                    snackbarHostState.showSnackbar(snackbarMessage)
                }
            }
        }

        fun jumpToChapterWithUndo(
            targetCid: Int,
            targetAnchor: ReadingAnchor = ReadingAnchor(),
            clearFocalHighlight: Boolean = true,
        ) {
            if (ttsUiState.isSessionOpen) {
                isUserDetachedFromTtsFollow = true
            }
            if (clearFocalHighlight) {
                activeFocalHighlight = null
            }
            val prevChapter = snapshot.activeChapter
            val prevPage = snapshot.activeReaderPage
            if (bookmarkPeekState == null && prevChapter != null && prevPage != null) {
                val savedOriginAnchor =
                    if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                        continuousScrollAnchor
                    } else {
                        prevPage.toBookmarkOrProgressAnchor()
                    }
                undoJumpState = ReaderUndoJumpState(
                    cid = prevChapter.cid,
                    pageIndexOneBased = prevPage.pageIndexInChapter + 1,
                    anchor = savedOriginAnchor,
                    createdAtElapsedMs = SystemClock.elapsedRealtime(),
                )
            }
            coroutineScope.launch {
                navigateToChapterAnchor(
                    targetCid = targetCid,
                    targetAnchor = targetAnchor,
                    persistIfScrollSameChapter = true,
                )
            }
        }

        val activeChapterAst = remember(snapshot.currentSlot) {
            (snapshot.currentSlot as? ChapterWindowSlot.Loaded)?.layout?.ast
        }

        val currentIllustrations = remember(activeChapterAst) {
            activeChapterAst?.illustrationBlocks?.map { it.imageUrl }.orEmpty()
        }

        fun openArtbookGallery(
            cid: Int,
            chapterTitle: String,
            urls: List<String>,
            clickedIdx: Int,
            isAutoEnteredForChapter: Boolean = false,
            sourceAnchor: ArtbookSourceAnchor? = null,
        ) {
            if (urls.isEmpty()) return
            val safeIdx = clickedIdx.coerceIn(0, urls.lastIndex)
            activeArtbookSourceAnchor = if (isAutoEnteredForChapter) null else sourceAnchor
            activeArtbookState = ReaderActiveArtbookState(
                cid = cid,
                chapterTitle = chapterTitle,
                imageUrls = urls,
                initialIndex = safeIdx,
                entryMode = if (isAutoEnteredForChapter) {
                    ReaderArtbookEntryMode.PURE_ILLUSTRATION_CHAPTER
                } else {
                    ReaderArtbookEntryMode.INLINE_CHAPTER_GALLERY
                },
            )
            if (!isAutoEnteredForChapter) {
                onIllustrationClicked(chapterTitle, urls, safeIdx)
            }
        }

        val sameVolumeIllustrationChapters = remember(
            snapshot.activeChapter?.vid,
            snapshot.activeChapter?.cid,
            snapshot.activeChapter?.isIllustrationChapter,
            activeChapterAst?.isPureIllustrationContent,
            snapshot.orderedToc,
        ) {
            val activeMeta = snapshot.activeChapter
            if (activeMeta == null ||
                activeMeta.isIllustrationChapter ||
                activeChapterAst?.isPureIllustrationContent == true
            ) {
                emptyList()
            } else {
                snapshot.orderedToc.filter { entry ->
                    entry.vid == activeMeta.vid &&
                        entry.cid != activeMeta.cid &&
                        entry.isIllustrationChapter
                }
            }
        }

        fun openSameVolumeIllustrationsPeek() {
            if (isPeekingVolumeIllustrationsLoading || sameVolumeIllustrationChapters.isEmpty()) {
                return
            }
            val targetChapters = sameVolumeIllustrationChapters
            val firstIllus = targetChapters.first()
            val targetVid = firstIllus.vid
            val baseLabel = "${firstIllus.volumeTitle} · ${firstIllus.chapterTitle}"
                .trim(' ', '·')
                .ifBlank { firstIllus.chapterTitle }
            val peekTitle = context.getString(R.string.artbook_temporary_peek_title_format, baseLabel)

            val cachedUrls = cachedVolumePeekUrlsByVid[targetVid]
            if (!cachedUrls.isNullOrEmpty()) {
                val rememberedIdx = (lastVolumePeekIndexByVid[targetVid] ?: 0)
                    .coerceIn(0, cachedUrls.lastIndex)
                isHudVisible = false
                activeArtbookSourceAnchor = null
                activeArtbookState = ReaderActiveArtbookState(
                    cid = firstIllus.cid,
                    volumeVid = targetVid,
                    chapterTitle = peekTitle,
                    imageUrls = cachedUrls,
                    initialIndex = rememberedIdx,
                    entryMode = ReaderArtbookEntryMode.TEMPORARY_VOLUME_PEEK,
                )
                return
            }

            coroutineScope.launch {
                isPeekingVolumeIllustrationsLoading = true
                try {
                    val result = windowBuffer.loadVolumeIllustrationUrlsForPeek(targetChapters)
                    val urls = result.getOrNull().orEmpty()
                    if (urls.isNotEmpty()) {
                        cachedVolumePeekUrlsByVid[targetVid] = urls
                        val rememberedIdx = (lastVolumePeekIndexByVid[targetVid] ?: 0)
                            .coerceIn(0, urls.lastIndex)
                        isHudVisible = false
                        activeArtbookSourceAnchor = null
                        activeArtbookState = ReaderActiveArtbookState(
                            cid = firstIllus.cid,
                            volumeVid = targetVid,
                            chapterTitle = peekTitle,
                            imageUrls = urls,
                            initialIndex = rememberedIdx,
                            entryMode = ReaderArtbookEntryMode.TEMPORARY_VOLUME_PEEK,
                        )
                    } else {
                        val errMsg = result.exceptionOrNull()?.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "未能在该插图章节中解析到图片"
                        snackbarHostState.showSnackbar(errMsg)
                    }
                } finally {
                    isPeekingVolumeIllustrationsLoading = false
                }
            }
        }

        // Automatically open the full-screen illustration gallery (`ArtbookLightboxOverlay`) when
        // the active chapter body consists purely of illustrations (no prose paragraphs), while
        // remembering per-chapter `"小说阅读"` overrides so the user can toggle back in 1 tap.
        LaunchedEffect(
            activeChapterAst?.cid,
            activeChapterAst?.isPureIllustrationContent,
            launchRequest.startWithTts,
        ) {
            val ast = activeChapterAst ?: return@LaunchedEffect
            if (lastAutoOpenedGalleryCid != 0 && ast.cid != lastAutoOpenedGalleryCid) {
                lastAutoOpenedGalleryCid = 0
            }
            if (ast.isPureIllustrationContent &&
                !launchRequest.startWithTts &&
                ast.cid !in novelModeOverriddenCids &&
                lastAutoOpenedGalleryCid != ast.cid
            ) {
                val urls = ast.illustrationBlocks.map { it.imageUrl }
                if (urls.isNotEmpty()) {
                    lastAutoOpenedGalleryCid = ast.cid
                    val resumedImgIdx = snapshot.activeReaderPage?.elements?.firstNotNullOfOrNull { el ->
                        (el as? ReaderPageElement.ImageSlot)?.imageIndexInChapter
                    } ?: 0
                    val resolvedTitle = snapshot.activeChapter?.chapterTitle
                        ?.takeIf { it.isNotBlank() }
                        ?: ast.chapterTitle.ifBlank { launchRequest.chapterTitle }
                    openArtbookGallery(
                        cid = ast.cid,
                        chapterTitle = resolvedTitle,
                        urls = urls,
                        clickedIdx = resumedImgIdx,
                        isAutoEnteredForChapter = true,
                    )
                }
            }
        }

        // Honor `ReaderLaunchRequest.startWithTts` from NovelDetailScreen's `"朗读本章 (TTS)"` action
        // without restarting an already-active background TTS session when returning from TTS Settings.
        var didAutoStartInitialTts by rememberSaveable(
            launchRequest.aid,
            launchRequest.cid,
            launchRequest.startWithTts,
        ) {
            mutableStateOf(false)
        }

        LaunchedEffect(activeChapterAst, launchRequest.startWithTts) {
            val ast = activeChapterAst ?: return@LaunchedEffect
            if (launchRequest.startWithTts && !didAutoStartInitialTts && ast.cid == launchRequest.cid) {
                didAutoStartInitialTts = true
                val alreadyActiveForThisNovel =
                    rawTtsUiState.isSessionOpen && rawTtsUiState.activeAid == launchRequest.aid
                if (!alreadyActiveForThisNovel) {
                    val startBlock =
                        if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                            continuousScrollAnchor.paragraphIndex
                        } else {
                            snapshot.activeReaderPage?.startAnchor?.paragraphIndex ?: 0
                        }
                    activeTtsCoordinator.startReadingSession(
                        ast = ast,
                        startFromBlockIndex = startBlock,
                        appLanguage = latestAppLang,
                        novelTitle = launchRequest.novelTitle,
                        volumeTitle = snapshot.activeChapter?.volumeTitle ?: ast.volumeTitle,
                        chapterTitle = snapshot.activeChapter?.chapterTitle ?: ast.chapterTitle,
                        analyticsSource = "detail_button",
                    )
                }
            }
        }

        // Split TTS auto-follow into two decoupled effects (#285):
        // 1) Cross-chapter catch-up keyed strictly on chapter identity (never `activeBlockIndex` /
        //    `activeUtteranceIndex`) so advancing past a short chapter title never cancels an
        //    in-flight `windowBuffer.openChapter(...)`.
        // 2) Intra-chapter sentence-level page/scroll follow keyed on `activeUtteranceIndex`,
        //    `activeBlockIndex`, `activeStartChar`, and `coordinateRevision` so multi-sentence
        //    paragraphs wrapping across pages always flip smoothly without falsely tripping
        //    `isUserDetachedFromTtsFollow`.
        val latestTtsUiState by rememberUpdatedState(ttsUiState)
        var handledChapterReturnTrigger by remember { mutableIntStateOf(0) }
        LaunchedEffect(
            ttsUiState.isSessionOpen,
            ttsUiState.activeAid,
            ttsUiState.activeCid,
            preferences.ttsFollowReadingPage,
            isUserDetachedFromTtsFollow,
            returnToTtsAnchorTrigger,
            (snapshot.currentSlot as? ChapterWindowSlot.Loaded)?.chapter?.cid,
        ) {
            val isExplicitReturn = returnToTtsAnchorTrigger > handledChapterReturnTrigger
            if (isExplicitReturn) {
                handledChapterReturnTrigger = returnToTtsAnchorTrigger
            }
            val shouldFollow = isExplicitReturn ||
                (preferences.ttsFollowReadingPage && !isUserDetachedFromTtsFollow)
            val liveTts = latestTtsUiState
            if (!shouldFollow ||
                !liveTts.isSessionOpen ||
                liveTts.activeCid <= 0 ||
                (liveTts.activeAid != 0 && liveTts.activeAid != launchRequest.aid)
            ) {
                return@LaunchedEffect
            }
            val loadedCur = snapshot.currentSlot as? ChapterWindowSlot.Loaded
            if (loadedCur == null || loadedCur.chapter.cid != liveTts.activeCid) {
                val spokenBlock = liveTts.activeBlockIndex.coerceAtLeast(0)
                val spokenAnchor = ReadingAnchor(
                    paragraphIndex = spokenBlock,
                    charOffset = liveTts.activeStartChar.coerceAtLeast(0),
                )
                val meta = snapshot.orderedToc.firstOrNull { it.cid == liveTts.activeCid }
                lastProgrammaticTtsFollowElapsedMs = latestMonotonicClock()
                continuousScrollAnchor = spokenAnchor
                continuousScrollProgress = 0f
                dispatchContinuousScrollJump(
                    cid = liveTts.activeCid,
                    paragraphIndex = spokenBlock,
                    animated = false,
                )
                windowBuffer.openChapter(
                    cid = liveTts.activeCid,
                    initialAnchor = spokenAnchor,
                    layoutConfig = awaitMeasuredLayoutConfig { latestLayoutConfig },
                    fallbackVid = meta?.vid ?: liveTts.activeVid.takeIf { it > 0 } ?: launchRequest.vid,
                    fallbackVolumeTitle = meta?.volumeTitle ?: liveTts.volumeTitle.ifBlank { launchRequest.volumeTitle },
                    fallbackChapterTitle = meta?.chapterTitle ?: liveTts.chapterTitle.ifBlank { launchRequest.chapterTitle },
                )
            }
        }

        var handledPageReturnTrigger by remember { mutableIntStateOf(0) }
        LaunchedEffect(
            ttsUiState.isSessionOpen,
            ttsUiState.activeAid,
            ttsUiState.activeCid,
            ttsUiState.activeUtteranceIndex,
            ttsUiState.activeBlockIndex,
            ttsUiState.activeStartChar,
            preferences.ttsFollowReadingPage,
            isUserDetachedFromTtsFollow,
            returnToTtsAnchorTrigger,
            preferences.readerPageTurnMode,
            (snapshot.currentSlot as? ChapterWindowSlot.Loaded)?.chapter?.cid,
            snapshot.coordinateRevision,
        ) {
            val loadedCur = snapshot.currentSlot as? ChapterWindowSlot.Loaded
            val isSameLoadedChapter = loadedCur != null && loadedCur.chapter.cid == ttsUiState.activeCid
            val isExplicitReturn = isSameLoadedChapter && returnToTtsAnchorTrigger > handledPageReturnTrigger
            if (isExplicitReturn) {
                handledPageReturnTrigger = returnToTtsAnchorTrigger
            }
            val shouldFollow = isExplicitReturn ||
                (preferences.ttsFollowReadingPage && !isUserDetachedFromTtsFollow)
            if (!shouldFollow ||
                !isSameLoadedChapter ||
                !ttsUiState.isSessionOpen ||
                ttsUiState.activeCid <= 0 ||
                (ttsUiState.activeAid != 0 && ttsUiState.activeAid != launchRequest.aid) ||
                ttsUiState.totalUtterances <= 0 ||
                ttsUiState.activeBlockIndex < 0
            ) {
                return@LaunchedEffect
            }
            val spokenAnchor = ReadingAnchor(
                paragraphIndex = ttsUiState.activeBlockIndex.coerceAtLeast(0),
                charOffset = ttsUiState.activeStartChar.coerceAtLeast(0),
            )
            if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                lastProgrammaticTtsFollowElapsedMs = latestMonotonicClock()
                dispatchContinuousScrollJump(
                    cid = ttsUiState.activeCid,
                    paragraphIndex = ttsUiState.activeBlockIndex,
                    animated = !isEinkMode,
                )
                windowBuffer.syncActiveAnchorInCurrentChapter(spokenAnchor)
            } else {
                val originRevision = snapshot.coordinateRevision
                val targetLocalPage = loadedCur.layout.resolvePageIndexForAnchor(spokenAnchor)
                val targetVirtual = snapshot.prevPageCount + targetLocalPage
                val needsPagerUpdate = targetVirtual in 0 until snapshot.totalVirtualPages &&
                    (targetLocalPage != snapshot.activePageIndexInCurrentChapter ||
                        pagerState.currentPage != targetVirtual ||
                        kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.0005f)
                if (needsPagerUpdate) {
                    lastProgrammaticTtsFollowElapsedMs = latestMonotonicClock()
                    inFlightStepRef[0] = null
                    stepAnimationJob?.cancel()
                    val instantFlip = isEinkMode ||
                        preferences.readerPageTurnMode == ReaderPageTurnMode.EINK_INSTANT
                    hasUserDraggedPager = false
                    programmaticSnapCount += 1
                    try {
                        if (instantFlip) {
                            pagerState.scrollToPage(targetVirtual)
                        } else {
                            try {
                                pagerState.animateScrollToPage(targetVirtual)
                            } catch (ce: CancellationException) {
                                if (!currentCoroutineContext().isActive) throw ce
                                if (!hasUserDraggedPager && !isUserDetachedFromTtsFollow) {
                                    pagerState.scrollToPage(targetVirtual)
                                }
                            }
                        }
                        if (!hasUserDraggedPager &&
                            !isUserDetachedFromTtsFollow &&
                            currentCoroutineContext().isActive
                        ) {
                            windowBuffer.onVirtualPageSettled(
                                virtualPageIndex = targetVirtual,
                                expectedCoordinateRevision = originRevision,
                            )
                        }
                    } finally {
                        programmaticSnapCount -= 1
                    }
                }
            }
        }

        val isViewportAwayFromTtsAnchor = remember(
            ttsUiState.isSessionOpen,
            ttsUiState.activeCid,
            ttsUiState.activeBlockIndex,
            ttsUiState.activeStartChar,
            snapshot.activeChapter?.cid,
            snapshot.activeReaderPage,
            preferences.readerPageTurnMode,
            continuousScrollAnchor.paragraphIndex,
        ) {
            if (!ttsUiState.isSessionOpen || ttsUiState.activeCid <= 0 || ttsUiState.activeBlockIndex < 0) {
                false
            } else if (snapshot.activeChapter?.cid != ttsUiState.activeCid) {
                true
            } else if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                kotlin.math.abs(continuousScrollAnchor.paragraphIndex - ttsUiState.activeBlockIndex) >= 2
            } else {
                val activePage = snapshot.activeReaderPage
                activePage != null && !isTtsAnchorVisibleOnReaderPage(
                    page = activePage,
                    blockIndex = ttsUiState.activeBlockIndex,
                    startChar = ttsUiState.activeStartChar,
                )
            }
        }

        val contentHighlight = remember(ttsUiState, activeFocalHighlight) {
            val showTts = ttsUiState.isSessionOpen &&
                ttsUiState.totalUtterances > 0 &&
                ttsUiState.activeBlockIndex >= 0
            ReaderContentHighlight(
                ttsCid = if (showTts) ttsUiState.activeCid else 0,
                ttsBlockIndex = if (showTts) ttsUiState.activeBlockIndex else -1,
                ttsStartChar = if (showTts) ttsUiState.activeStartChar else -1,
                ttsEndCharExclusive = if (showTts) ttsUiState.activeEndChar else -1,
                focalCid = activeFocalHighlight?.cid ?: 0,
                focalBlockIndex = activeFocalHighlight?.blockIndex ?: -1,
                focalStartChar = activeFocalHighlight?.startChar ?: -1,
                focalEndCharExclusive = activeFocalHighlight?.endCharExclusive ?: -1,
            )
        }

        val currentChapterBookmark = remember(
            novelBookmarks,
            snapshot.activeChapter?.cid,
            snapshot.activeReaderPage?.startAnchor,
            snapshot.activeReaderPage?.endAnchor,
            preferences.readerPageTurnMode,
            continuousScrollAnchor,
        ) {
            val curCid = snapshot.activeChapter?.cid ?: return@remember null
            if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                novelBookmarks.firstOrNull { note ->
                    note.cid == curCid && note.startParagraph == continuousScrollAnchor.paragraphIndex
                }
            } else {
                val curPage = snapshot.activeReaderPage ?: return@remember null
                novelBookmarks.firstOrNull { note ->
                    note.cid == curCid &&
                        ReadingAnchor(note.startParagraph, note.startChar) >= curPage.startAnchor &&
                        ReadingAnchor(note.startParagraph, note.startChar) <= curPage.endAnchor
                }
            }
        }

        val readerViewportRouteEpoch = rememberEffectiveRouteRetryEpoch(
            isOccluded = activeArtbookState != null,
        )
        CompositionLocalProvider(LocalImageRouteRetryEpoch provides readerViewportRouteEpoch) {
            ReaderViewportHost(
            pageTurnMode = preferences.readerPageTurnMode,
            snapshot = snapshot,
            pagerState = pagerState,
            palette = palette,
            fontSizeSp = liveFontSizeSp,
            lineDistanceDp = liveLineDistanceDp,
            paragraphDistanceDp = liveParagraphDistanceDp,
            pageEdgeDistanceDp = livePageEdgeDistanceDp,
            justifyText = preferences.readerTextJustifyEnabled,
            contentHighlight = contentHighlight,
            continuousScrollJumpCommand = continuousScrollJumpCommand,
            parchmentAssets = parchmentAssets,
            contentSafeInsets = readerSafeInsets,
            isInMultiWindowMode = isInMultiWindowMode.value,
            displayCornerRadiiPx = displayCornerRadiiPx,
            captionGeometry = captionGeometry,
            activeCaptionCalibrationTarget = if (isCaptionCalibrationOpen) activeCaptionCalibrationTarget else null,
            isDualColumnSpread = spreadGeometry.isDualColumn,
            dualColumnSpineCenterXPx = if (spreadGeometry.isDualColumn) {
                spreadGeometry.spineCenterXPx + safeLeftPx
            } else {
                null
            },
            novelTitle = launchRequest.novelTitle,
            onInstantPageSwipe = { delta ->
                sessionTracker.onUserActivity(latestMonotonicClock())
                stepPageBy(delta)
            },
            onTapZoneAction = { action ->
                sessionTracker.onUserActivity(latestMonotonicClock())
                if (isAppearanceStudioOpen) {
                    isAppearanceStudioOpen = false
                } else if (isCaptionCalibrationOpen) {
                    isCaptionCalibrationOpen = false
                } else if (isTypographyPanelOpen) {
                    interruptedStepRef[0] = null
                    activeDraggingSlider = null
                    dragLockedAnchor = null
                    isTypographyPanelOpen = false
                } else if (isHudVisible && action != ReaderTapZoneAction.TOGGLE_HUD) {
                    interruptedStepRef[0] = null
                    isHudVisible = false
                } else {
                    when (action) {
                        ReaderTapZoneAction.PREV_PAGE -> stepPageBy(-1)
                        ReaderTapZoneAction.NEXT_PAGE -> stepPageBy(+1)
                        ReaderTapZoneAction.TOGGLE_HUD -> {
                            interruptedStepRef[0] = null
                            isHudVisible = !isHudVisible
                        }
                    }
                }
            },
            onIllustrationClicked = { clickedUrl, clickedIdx ->
                val activeCid = snapshot.activeChapter?.cid ?: launchRequest.cid
                val urls = if (currentIllustrations.isNotEmpty()) {
                    currentIllustrations
                } else {
                    listOf(clickedUrl)
                }
                openArtbookGallery(
                    cid = activeCid,
                    chapterTitle = snapshot.activeChapter?.chapterTitle ?: launchRequest.chapterTitle,
                    urls = urls,
                    clickedIdx = clickedIdx,
                    sourceAnchor = illustrationAnchorRegistry.resolve(activeCid, clickedIdx),
                )
            },
            onIllustrationClickedWithAnchor = { clickedUrl, clickedIdx, anchor ->
                val activeCid = snapshot.activeChapter?.cid ?: launchRequest.cid
                val urls = if (currentIllustrations.isNotEmpty()) {
                    currentIllustrations
                } else {
                    listOf(clickedUrl)
                }
                openArtbookGallery(
                    cid = activeCid,
                    chapterTitle = snapshot.activeChapter?.chapterTitle ?: launchRequest.chapterTitle,
                    urls = urls,
                    clickedIdx = clickedIdx,
                    sourceAnchor = anchor ?: illustrationAnchorRegistry.resolve(activeCid, clickedIdx),
                )
            },
            hiddenIllustrationKey = hiddenInlineIllustrationKey,
            illustrationAnchorRegistry = illustrationAnchorRegistry,
            onContinuousScrollAnchorChanged = { scrollAnchor, progressFraction ->
                val nowElapsed = latestMonotonicClock()
                sessionTracker.onUserActivity(nowElapsed)
                continuousScrollAnchor = scrollAnchor
                continuousScrollProgress = progressFraction
                val activeChapter = snapshot.activeChapter
                if (activeChapter != null) {
                    coroutineScope.launch {
                        windowBuffer.syncActiveAnchorInCurrentChapter(scrollAnchor)
                        persistReadingProgress(activeChapter, scrollAnchor)
                    }
                }
            },
            onUserManualContinuousScroll = {
                if (ttsUiState.isSessionOpen) {
                    isUserDetachedFromTtsFollow = true
                }
            },
            onRequestNextChapterInContinuousMode = {
                snapshot.nextSlot?.chapter?.cid?.let { nextCid ->
                    jumpToChapterWithUndo(nextCid)
                }
            },
            onRequestPrevChapterInContinuousMode = {
                snapshot.prevSlot?.chapter?.cid?.let { prevCid ->
                    jumpToChapterWithUndo(prevCid)
                }
            },
            onRetryFailedSlot = { failedCid ->
                coroutineScope.launch { windowBuffer.retrySlot(failedCid) }
            },
            onOpenNetworkDiagnostics = onOpenNetworkDiagnostics,
            onOpenChapterInBrowser = { url ->
                if (onOpenExternalUrl != null) {
                    onOpenExternalUrl(url)
                } else {
                    openSafeBrowserUrl(context, url)
                }
            },
            onParagraphLongPressed = { pressedCid, blockIdx ->
                val ast = activeChapterAst
                if (ast != null && ast.cid == pressedCid) {
                    val blockText = when (val blk = ast.blocks.firstOrNull { it.blockIndex == blockIdx }) {
                        is ChapterBlock.TitleBlock -> blk.title
                        is ChapterBlock.ParagraphBlock -> blk.text
                        else -> ""
                    }.trim()
                    if (blockText.isNotEmpty()) {
                        selectedLongPressParagraph = LongPressParagraphTarget(
                            cid = pressedCid,
                            blockIndex = blockIdx,
                            text = blockText,
                        )
                        org.mewx.wenku8.util.AnalyticsTracker.logReaderPanelOpen(
                            panel = "paragraph_menu",
                            entryPoint = "reader_long_press",
                        )
                    }
                }
            },
        )
        }

        var topHudBarHeightPx by remember { mutableIntStateOf(0) }
        var bottomHudHeightPx by remember { mutableIntStateOf(0) }

        // Keep TTS volume capsule synced with physical hardware volume keys while HUD + TTS are active.
        LaunchedEffect(isHudVisible, ttsUiState.isSessionOpen, mediaVolumeBridge) {
            if (isHudVisible && ttsUiState.isSessionOpen) {
                val live = mediaVolumeBridge.getCurrentVolumeFraction()
                mediaVolumeFraction = live
                if (live > 0.05f) {
                    lastNonZeroVolumeFraction = live
                }
            }
        }
        ObserveMediaVolumeChanges(
            context = context,
            active = isHudVisible && ttsUiState.isSessionOpen,
            onVolumeExternallyChanged = {
                val live = mediaVolumeBridge.getCurrentVolumeFraction()
                mediaVolumeFraction = live
                if (live > 0.05f) {
                    lastNonZeroVolumeFraction = live
                }
            },
        )

        // Side vertical HUD capsules: Brightness on Start (Left) and, when TTS is active,
        // Reading Volume on End (Right), responsively bounded between Top & Bottom HUD (#285).
        val topHudReserveDpForCapsules = if (isHudVisible && activeDraggingSlider == null && topHudBarHeightPx > 0) {
            with(density) { topHudBarHeightPx.toDp() }
        } else {
            0.dp
        }
        val bottomHudReserveDpForCapsules = if (isHudVisible && bottomHudHeightPx > 0) {
            with(density) { bottomHudHeightPx.toDp() }
        } else {
            0.dp
        }
        ReaderSideControlCapsulesOverlay(
            visible = isHudVisible &&
                activeDraggingSlider == null &&
                !isTypographyPanelOpen &&
                !isCaptionCalibrationOpen &&
                !isAppearanceStudioOpen &&
                !isAnyModalOpen,
            paneWidthDp = paneMaxWidthDp,
            paneHeightDp = paneMaxHeightDp,
            topHudReserveDp = topHudReserveDpForCapsules,
            bottomHudReserveDp = bottomHudReserveDpForCapsules,
            brightnessFraction = brightnessFraction,
            isFollowingSystemBrightness = isFollowingSystemBrightness,
            onBrightnessFractionSelected = { fraction ->
                sessionTracker.onUserActivity(latestMonotonicClock())
                applyManualBrightnessFraction(fraction)
            },
            onToggleFollowSystemBrightness = {
                sessionTracker.onUserActivity(latestMonotonicClock())
                toggleFollowSystemBrightness()
            },
            showVolumeCapsule = ttsUiState.isSessionOpen,
            volumeFraction = mediaVolumeFraction,
            onVolumeFractionSelected = { fraction ->
                sessionTracker.onUserActivity(latestMonotonicClock())
                applyMediaVolumeFraction(fraction)
            },
            onToggleMuteVolume = {
                sessionTracker.onUserActivity(latestMonotonicClock())
                toggleMuteMediaVolume()
            },
        )

        // Floating brightness & volume indicator pills (sits below Top HUD when HUD is open).
        val feedbackPillModifier = if (isHudVisible && activeDraggingSlider == null && topHudBarHeightPx > 0) {
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = with(density) { topHudBarHeightPx.toDp() } + 10.dp)
        } else {
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 18.dp)
        }
        AnimatedVisibility(
            visible = showBrightnessPill,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = feedbackPillModifier,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.90f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier
                    .einkHairlineBorder(CircleShape)
                    .testTag(ReaderTestTags.BRIGHTNESS_PILL),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LightMode,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (isFollowingSystemBrightness) {
                            stringResource(R.string.reader_capsule_brightness_pill_auto)
                        } else {
                            stringResource(
                                R.string.reader_capsule_brightness_pill_format,
                                (brightnessFraction * 100f).roundToInt(),
                            )
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = showVolumePill,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = feedbackPillModifier,
        ) {
            val volPct = (mediaVolumeFraction.coerceIn(0f, 1f) * 100f).roundToInt()
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.90f),
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                modifier = Modifier
                    .einkHairlineBorder(CircleShape)
                    .testTag(ReaderTestTags.VOLUME_PILL),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Icon(
                        imageVector = if (volPct == 0) {
                            Icons.AutoMirrored.Outlined.VolumeOff
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeUp
                        },
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (volPct == 0) {
                            stringResource(R.string.reader_capsule_volume_pill_muted)
                        } else {
                            stringResource(R.string.reader_capsule_volume_pill_format, volPct)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        // Top HUD Bar (hidden while dragging a live-reflow slider).
        AnimatedVisibility(
            visible = isHudVisible && activeDraggingSlider == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (isEinkMode) 1f else 0.95f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 3.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { topHudBarHeightPx = it.height }
                    .einkHairlineBorder(MaterialTheme.shapes.extraSmall)
                    .testTag(ReaderTestTags.HUD_TOP_BAR),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .statusBarsPadding()
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    // Reserve 48dp for the back button and >= 112dp for the title/subtitle column
                    // so AppBarRow folds overflow actions cleanly into the `...` menu on narrow
                    // screens while showing all actions directly when everything fits.
                    val maxActionsWidth = (maxWidth - 48.dp - 112.dp).coerceAtLeast(48.dp)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        val backLabel = stringResource(R.string.action_back)
                        TooltipIconButton(
                            tooltipText = backLabel,
                            onClick = exitReaderAndStopTts,
                            modifier = Modifier.testTag(ReaderTestTags.HUD_BACK_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = backLabel,
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                        ) {
                            Text(
                                text = launchRequest.novelTitle,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                            )
                            val chapterSubtitle = snapshot.activeChapter?.let {
                                "${it.volumeTitle} · ${it.chapterTitle}".trim(' ', '·')
                            } ?: launchRequest.chapterTitle
                            Text(
                                text = chapterSubtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        val openCurrentIllustrations = {
                            val activeCid = snapshot.activeChapter?.cid ?: launchRequest.cid
                            val curImgIdx = resolveActiveIllustrationIndexForHud(
                                pageTurnMode = preferences.readerPageTurnMode,
                                activeReaderPage = snapshot.activeReaderPage,
                                continuousScrollParagraphIndex = continuousScrollAnchor.paragraphIndex,
                                illustrationBlocks = activeChapterAst?.illustrationBlocks.orEmpty(),
                            )
                            isHudVisible = false
                            openArtbookGallery(
                                cid = activeCid,
                                chapterTitle = snapshot.activeChapter?.chapterTitle ?: launchRequest.chapterTitle,
                                urls = currentIllustrations,
                                clickedIdx = curImgIdx,
                                sourceAnchor = illustrationAnchorRegistry.resolve(activeCid, curImgIdx),
                            )
                        }
                        val peekLabel = stringResource(R.string.reader_action_peek_volume_illustrations)
                        val peekTooltip = stringResource(R.string.reader_action_peek_volume_illustrations_tooltip)
                        val peekLoadingLabel = stringResource(R.string.reader_peek_volume_illustrations_loading)
                        val searchInBookLabel = stringResource(R.string.reader_action_search_in_book)
                        val bookmarkToggleLabel = if (currentChapterBookmark != null) {
                            stringResource(R.string.reader_action_remove_bookmark)
                        } else {
                            stringResource(R.string.reader_action_add_bookmark)
                        }
                        val networkDiagLabel = stringResource(R.string.reader_action_network_diagnostics)
                        val onToggleBookmark: () -> Unit = toggleBookmark@{
                            val curChapter = snapshot.activeChapter ?: return@toggleBookmark
                            val curPage = snapshot.activeReaderPage
                            val isScrollMode =
                                preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL
                            if (!isScrollMode && curPage == null) return@toggleBookmark
                            coroutineScope.launch {
                                if (currentChapterBookmark != null) {
                                    val removedNote = currentChapterBookmark
                                    if (activeFocalHighlight?.cid == removedNote.cid &&
                                        activeFocalHighlight?.blockIndex == removedNote.startParagraph
                                    ) {
                                        activeFocalHighlight = null
                                    }
                                    withContext(ioDispatcher) {
                                        database.bookmarkNoteDao()
                                            .deleteBookmarkNoteById(removedNote.id)
                                    }
                                    snackbarHostState.showSnackbar("已移除当前页书签")
                                } else {
                                    val startParagraph: Int
                                    val startChar: Int
                                    val endParagraph: Int
                                    val endChar: Int
                                    val snippet: String
                                    if (isScrollMode) {
                                        startParagraph = continuousScrollAnchor.paragraphIndex
                                        startChar = continuousScrollAnchor.charOffset
                                        endParagraph = startParagraph
                                        endChar = startChar
                                        val blockText = activeChapterAst?.blocks
                                            ?.firstOrNull { it.blockIndex >= startParagraph }
                                            ?.let { blk ->
                                                when (blk) {
                                                    is ChapterBlock.TitleBlock -> blk.title
                                                    is ChapterBlock.ParagraphBlock -> blk.formattedText.trim('\u3000')
                                                    is ChapterBlock.IllustrationBlock -> null
                                                }
                                            }
                                            ?.takeIf { it.isNotBlank() }
                                        snippet = blockText?.take(72) ?: curChapter.chapterTitle
                                    } else {
                                        val page = curPage ?: return@launch
                                        startParagraph = page.startAnchor.paragraphIndex
                                        startChar = page.startAnchor.charOffset
                                        endParagraph = page.endAnchor.paragraphIndex
                                        endChar = page.endAnchor.charOffset
                                        snippet = page.elements.firstNotNullOfOrNull { el ->
                                            when (el) {
                                                is ReaderPageElement.TextLine -> el.text.trim('\u3000')
                                                is ReaderPageElement.VerticalColumn -> el.verticalText.trim('\u3000')
                                                is ReaderPageElement.TitleLine -> el.text
                                                else -> null
                                            }?.takeIf { it.isNotBlank() }
                                        }?.take(72) ?: curChapter.chapterTitle
                                    }

                                    activeFocalHighlight = ActiveFocalHighlightState(
                                        cid = curChapter.cid,
                                        blockIndex = startParagraph,
                                    )

                                    withContext(ioDispatcher) {
                                        if (database.novelDao().getSyncHeader(launchRequest.aid) == null) {
                                            database.novelDao().upsertNovel(
                                                NovelEntity(
                                                    aid = launchRequest.aid,
                                                    contentLang = latestAppLang.name,
                                                    title = launchRequest.novelTitle.ifBlank { "AID #${launchRequest.aid}" },
                                                    metaSyncedAtMs = System.currentTimeMillis(),
                                                ),
                                            )
                                        }
                                        database.bookmarkNoteDao().upsertBookmarkNote(
                                            BookmarkNoteEntity(
                                                aid = launchRequest.aid,
                                                vid = curChapter.vid,
                                                cid = curChapter.cid,
                                                chapterTitle = "${curChapter.volumeTitle} · ${curChapter.chapterTitle}".trim(' ', '·'),
                                                startParagraph = startParagraph,
                                                startChar = startChar,
                                                endParagraph = endParagraph,
                                                endChar = endChar,
                                                snippetText = snippet,
                                                styleType = BookmarkNoteEntity.STYLE_BOOKMARK,
                                                createdAtMs = System.currentTimeMillis(),
                                            ),
                                        )
                                    }
                                    snackbarHostState.showSnackbar("已添加书签")
                                }
                            }
                        }

                        AppBarRow(
                            modifier = Modifier.widthIn(max = maxActionsWidth),
                            overflowIndicator = { menuState ->
                                Box(
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppBarOverflowIndicator(menuState)
                                }
                            },
                        ) {
                            if (currentIllustrations.isNotEmpty()) {
                                val illustrationsLabel = "插图 (${currentIllustrations.size})"
                                customItem(
                                    appbarContent = {
                                        Box(
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            AssistChip(
                                                onClick = openCurrentIllustrations,
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Outlined.Collections,
                                                        contentDescription = null,
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = illustrationsLabel,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                },
                                                modifier = Modifier
                                                    .padding(end = 2.dp)
                                                    .testTag(ReaderTestTags.HUD_VIEW_ILLUSTRATIONS_CHIP),
                                            )
                                        }
                                    },
                                    menuContent = { state ->
                                        DropdownMenuItem(
                                            text = { Text(illustrationsLabel) },
                                            leadingIcon = {
                                                Icon(Icons.Outlined.Collections, contentDescription = null)
                                            },
                                            onClick = {
                                                state.dismiss()
                                                openCurrentIllustrations()
                                            },
                                            modifier = Modifier.testTag(ReaderTestTags.HUD_VIEW_ILLUSTRATIONS_CHIP),
                                        )
                                    },
                                )
                            }

                            if (sameVolumeIllustrationChapters.isNotEmpty()) {
                                customItem(
                                    appbarContent = {
                                        Box(
                                            modifier = Modifier.heightIn(min = 48.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (currentIllustrations.isEmpty()) {
                                                ActionTooltipBox(tooltipText = peekTooltip) {
                                                    AssistChip(
                                                        onClick = { openSameVolumeIllustrationsPeek() },
                                                        enabled = !isPeekingVolumeIllustrationsLoading,
                                                        leadingIcon = {
                                                            if (isPeekingVolumeIllustrationsLoading) {
                                                                CircularProgressIndicator(
                                                                    strokeWidth = 2.dp,
                                                                    modifier = Modifier.size(16.dp),
                                                                )
                                                            } else {
                                                                Icon(
                                                                    imageVector = Icons.Outlined.PhotoLibrary,
                                                                    contentDescription = null,
                                                                    modifier = Modifier.size(18.dp),
                                                                )
                                                            }
                                                        },
                                                        label = {
                                                            Text(
                                                                text = if (isPeekingVolumeIllustrationsLoading) {
                                                                    peekLoadingLabel
                                                                } else {
                                                                    peekLabel
                                                                },
                                                                maxLines = 1,
                                                                softWrap = false,
                                                            )
                                                        },
                                                        modifier = Modifier
                                                            .padding(end = 2.dp)
                                                            .testTag(ReaderTestTags.HUD_PEEK_VOLUME_ILLUSTRATIONS_BUTTON),
                                                    )
                                                }
                                            } else {
                                                TooltipIconButton(
                                                    tooltipText = peekTooltip,
                                                    enabled = !isPeekingVolumeIllustrationsLoading,
                                                    onClick = { openSameVolumeIllustrationsPeek() },
                                                    modifier = Modifier.testTag(
                                                        ReaderTestTags.HUD_PEEK_VOLUME_ILLUSTRATIONS_BUTTON,
                                                    ),
                                                ) {
                                                    if (isPeekingVolumeIllustrationsLoading) {
                                                        CircularProgressIndicator(
                                                            strokeWidth = 2.dp,
                                                            modifier = Modifier.size(18.dp),
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Outlined.PhotoLibrary,
                                                            contentDescription = peekLabel,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    menuContent = { state ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    if (isPeekingVolumeIllustrationsLoading) {
                                                        peekLoadingLabel
                                                    } else {
                                                        peekLabel
                                                    },
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null)
                                            },
                                            enabled = !isPeekingVolumeIllustrationsLoading,
                                            onClick = {
                                                state.dismiss()
                                                openSameVolumeIllustrationsPeek()
                                            },
                                            modifier = Modifier.testTag(
                                                ReaderTestTags.HUD_PEEK_VOLUME_ILLUSTRATIONS_BUTTON,
                                            ),
                                        )
                                    },
                                )
                            }

                            customItem(
                                appbarContent = {
                                    Box(
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        TooltipIconButton(
                                            tooltipText = searchInBookLabel,
                                            onClick = { isSearchSheetOpen = true },
                                            modifier = Modifier.testTag(ReaderTestTags.HUD_SEARCH_BUTTON),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Search,
                                                contentDescription = searchInBookLabel,
                                            )
                                        }
                                    }
                                },
                                menuContent = { state ->
                                    DropdownMenuItem(
                                        text = { Text(searchInBookLabel) },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.Search, contentDescription = null)
                                        },
                                        onClick = {
                                            state.dismiss()
                                            isSearchSheetOpen = true
                                        },
                                        modifier = Modifier.testTag(ReaderTestTags.HUD_SEARCH_BUTTON),
                                    )
                                },
                            )

                            customItem(
                                appbarContent = {
                                    Box(
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        TooltipIconButton(
                                            tooltipText = bookmarkToggleLabel,
                                            onClick = onToggleBookmark,
                                            modifier = Modifier.testTag(ReaderTestTags.HUD_BOOKMARK_TOGGLE),
                                        ) {
                                            Icon(
                                                imageVector = if (currentChapterBookmark != null) {
                                                    Icons.Outlined.Bookmark
                                                } else {
                                                    Icons.Outlined.BookmarkBorder
                                                },
                                                contentDescription = bookmarkToggleLabel,
                                                tint = if (currentChapterBookmark != null) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            )
                                        }
                                    }
                                },
                                menuContent = { state ->
                                    DropdownMenuItem(
                                        text = { Text(bookmarkToggleLabel) },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (currentChapterBookmark != null) {
                                                    Icons.Outlined.Bookmark
                                                } else {
                                                    Icons.Outlined.BookmarkBorder
                                                },
                                                contentDescription = null,
                                            )
                                        },
                                        onClick = {
                                            state.dismiss()
                                            onToggleBookmark()
                                        },
                                        modifier = Modifier.testTag(ReaderTestTags.HUD_BOOKMARK_TOGGLE),
                                    )
                                },
                            )

                            customItem(
                                appbarContent = {
                                    Box(
                                        modifier = Modifier.heightIn(min = 48.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        TooltipIconButton(
                                            tooltipText = networkDiagLabel,
                                            onClick = onOpenNetworkDiagnostics,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.NetworkCheck,
                                                contentDescription = networkDiagLabel,
                                            )
                                        }
                                    }
                                },
                                menuContent = { state ->
                                    DropdownMenuItem(
                                        text = { Text(networkDiagLabel) },
                                        leadingIcon = {
                                            Icon(Icons.Outlined.NetworkCheck, contentDescription = null)
                                        },
                                        onClick = {
                                            state.dismiss()
                                            onOpenNetworkDiagnostics()
                                        },
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }

        // Bottom HUD: Snackbar + TTS Playback Bar + Undo Pill + Scrubber + M3e HorizontalFloatingToolbar OR Typography Studio!
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomHudHeightPx = it.height }
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = ReaderHudColumnVerticalPadding),
        ) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 8.dp),
            )

            val showReturnToTtsPill = ttsUiState.isSessionOpen &&
                ttsUiState.activeCid > 0 &&
                ttsUiState.activeBlockIndex >= 0 &&
                (isUserDetachedFromTtsFollow || (!preferences.ttsFollowReadingPage && isViewportAwayFromTtsAnchor)) &&
                activeDraggingSlider == null &&
                !isTypographyPanelOpen &&
                !isCaptionCalibrationOpen &&
                !isAppearanceStudioOpen
            if (showReturnToTtsPill) {
                val otherChapterHint = if (snapshot.activeChapter?.cid != ttsUiState.activeCid &&
                    ttsUiState.chapterTitle.isNotBlank()
                ) {
                    " · ${ttsUiState.chapterTitle.take(12)}"
                } else {
                    ""
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .einkHairlineBorder(CircleShape)
                        .clickable {
                            org.mewx.wenku8.util.AnalyticsTracker.logReaderAction(
                                action = "return_to_tts_anchor",
                                source = "reader",
                            )
                            isUserDetachedFromTtsFollow = false
                            returnToTtsAnchorTrigger += 1
                        }
                        .testTag(ReaderTestTags.TTS_RETURN_TO_POSITION_PILL),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GpsFixed,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "回到朗读位置$otherChapterHint",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (ttsUiState.isSessionOpen && activeDraggingSlider == null && !isTypographyPanelOpen && !isCaptionCalibrationOpen && !isAppearanceStudioOpen) {
                ReaderTtsFloatingBar(
                    state = ttsUiState,
                    onTogglePlayPause = { activeTtsCoordinator.togglePlayPause(latestAppLang) },
                    onSkipPrevious = { activeTtsCoordinator.skipPrevious(latestAppLang) },
                    onSkipNext = { activeTtsCoordinator.skipNext(latestAppLang) },
                    onCycleSpeechRate = {
                        val nextRate = activeTtsCoordinator.cycleSpeechRate(latestAppLang)
                        onTtsSpeechRateChanged(nextRate)
                    },
                    onStopAndDismiss = { activeTtsCoordinator.stopAndDismiss() },
                    onOpenTtsSettings = onOpenTtsSettings,
                    onCycleSleepTimer = {
                        val cycle = listOf(
                            Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
                            15,
                            30,
                            60,
                            Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER,
                        )
                        val curIdx = cycle.indexOf(ttsUiState.sleepTimerModeMinutes)
                        val next = cycle[(curIdx + 1) % cycle.size]
                        activeTtsCoordinator.setSleepTimer(next)
                        val label = when (next) {
                            Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF -> "已关闭定时停止"
                            Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER -> "将在本章朗读完毕后停止"
                            else -> "已设定 $next 分钟后自动停止朗读"
                        }
                        coroutineScope.launch { snackbarHostState.showSnackbar(label) }
                    },
                    isPlayStoreChannel = isPlayStoreChannel,
                    onQuickInstallGoogleTts = {
                        org.mewx.wenku8.tts.TtsSystemIntents.openPlayStoreApp(
                            context,
                            org.mewx.wenku8.tts.KnownTtsEngineCatalog.GOOGLE_TTS_PACKAGE,
                        )
                    },
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .padding(bottom = 8.dp),
                )
            }

            // Bookmark Peek Mode indicator (`Issue #283`): compact pill while HUD is hidden
            // (collapsible so the bottom text line is never permanently blocked) and full-context
            // banner whenever the HUD is open.
            val activeBookmarkPeek = bookmarkPeekState
            if (activeBookmarkPeek != null &&
                activeDraggingSlider == null &&
                !isTypographyPanelOpen &&
                !isCaptionCalibrationOpen &&
                !isAppearanceStudioOpen
            ) {
                if (isHudVisible) {
                    ReaderBookmarkPeekHudBanner(
                        peekState = activeBookmarkPeek,
                        onReturnToOrigin = ::returnToBookmarkPeekOrigin,
                        onCommitProgressHere = { commitBookmarkPeekAsReadingProgress() },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                } else if (!isBookmarkPeekPillMinimized) {
                    ReaderBookmarkPeekCompactPill(
                        peekState = activeBookmarkPeek,
                        onReturnToOrigin = ::returnToBookmarkPeekOrigin,
                        onCommitProgressHere = { commitBookmarkPeekAsReadingProgress() },
                        onMinimize = {
                            isBookmarkPeekPillMinimized = true
                            coroutineScope.launch {
                                snackbarHostState.showSnackbar(bookmarkPeekMinimizedSnackbar)
                            }
                        },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }

            // 5-second `"↩ 还原至第 N 页"` pill after scrubbing or jumping chapters.
            val activeUndo = undoJumpState
            if (activeUndo != null && activeDraggingSlider == null && bookmarkPeekState == null) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    tonalElevation = 4.dp,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .einkHairlineBorder(CircleShape)
                        .clickable {
                            val targetUndo = activeUndo
                            undoJumpState = null
                            activeFocalHighlight = null
                            coroutineScope.launch {
                                navigateToChapterAnchor(
                                    targetCid = targetUndo.cid,
                                    targetAnchor = targetUndo.anchor,
                                    persistIfScrollSameChapter = true,
                                )
                            }
                        }
                        .testTag(ReaderTestTags.UNDO_JUMP_PILL),
                ) {
                    Text(
                        text = "↩ 还原至第 ${activeUndo.pageIndexOneBased} 页",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            if (isTypographyPanelOpen) {
                val isContinuousScrollMode =
                    preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL
                // Cap the studio panel by the stricter of the landscape/portrait budget (#238)
                // and the measured, inset-aware pane height (#37): in short split-screen panes
                // the measured cap binds so the panel never overlaps the top HUD bar, while on
                // tall fullscreen phones the 460dp budget binds. The panel content scrolls
                // internally when capped. The bottom HUD `Column` chrome around the panel — the
                // navigation bar inset and the column's vertical padding on both sides — belongs
                // to the same stack, so it is reserved as well. A visible `SnackbarHost` or undo
                // pill above the panel can still push it higher in the rare case they are on
                // screen at once.
                val navBarBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
                val topHudReserveDp = if (isHudVisible && topHudBarHeightPx > 0) {
                    with(density) { topHudBarHeightPx.toDp() }
                } else {
                    0.dp
                }
                val measuredMaxPanelHeightDp = (
                    paneMaxHeightDp - topHudReserveDp - navBarBottomDp - ReaderHudColumnVerticalPadding * 2
                ).coerceAtLeast(0.dp)
                val panelMaxHeightDp = minOf(
                    resolveReaderTypographyPanelMaxHeightDp(paneMaxHeightDp),
                    measuredMaxPanelHeightDp,
                )
                ReaderTypographyReflowOverlay(
                    fontSizeSp = liveFontSizeSp,
                    lineDistanceDp = liveLineDistanceDp,
                    paragraphDistanceDp = liveParagraphDistanceDp,
                    pageEdgeDistanceDp = livePageEdgeDistanceDp,
                    activeDraggingSlider = activeDraggingSlider,
                    appearanceConfig = liveAppearanceConfig,
                    selectedColumnMode = preferences.readerColumnMode,
                    selectedScreenOrientationMode = preferences.screenOrientationMode,
                    panelMaxHeightDp = panelMaxHeightDp,
                    isDualColumnActive = spreadGeometry.isDualColumn && !isContinuousScrollMode,
                    isContinuousScrollMode = isContinuousScrollMode,
                    isBuiltinSerifFont = preferences.isBuiltinSerifFont,
                    hasCustomFont = preferences.hasCustomFontFile,
                    textJustifyEnabled = preferences.readerTextJustifyEnabled,
                    volumeKeyPagingEnabled = preferences.volumeKeyPagingEnabled,
                    keepScreenOnEnabled = preferences.readerKeepScreenOn,
                    captionLayoutConfig = liveCaptionLayoutConfig,
                    canImportCustomAssets = storageAndCacheRepository != null,
                    onSliderDragValueChanged = { field, newValue ->
                        if (activeDraggingSlider != field) {
                            activeDraggingSlider = field
                            dragLockedAnchor =
                                if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                                    continuousScrollAnchor
                                } else {
                                    snapshot.activeReaderPage?.startAnchor ?: ReadingAnchor()
                                }
                        }
                        when (field) {
                            ReaderTypographySliderField.FONT_SIZE -> liveFontSizeSp = newValue
                            ReaderTypographySliderField.LINE_DISTANCE -> liveLineDistanceDp = newValue
                            ReaderTypographySliderField.PARAGRAPH_DISTANCE -> liveParagraphDistanceDp = newValue
                            ReaderTypographySliderField.PAGE_EDGE -> livePageEdgeDistanceDp = newValue
                        }
                    },
                    onSliderDragFinished = {
                        activeDraggingSlider = null
                        dragLockedAnchor = null
                        onReaderTypographyChanged(
                            liveFontSizeSp,
                            liveLineDistanceDp,
                            liveParagraphDistanceDp,
                            livePageEdgeDistanceDp,
                        )
                    },
                    onSelectPaperPreset = selectBuiltInPaperPreset,
                    onSelectCustomBackground = {
                        applyReaderAppearanceConfig(
                            liveAppearanceConfig.copy(customBackgroundEnabled = true),
                        )
                    },
                    onSelectColumnMode = onReaderColumnModeChanged,
                    onTextJustifyChanged = onReaderTextJustifyChanged,
                    onSelectScreenOrientationMode = onScreenOrientationModeSelected,
                    onSelectBuiltinSerifFont = {
                        onReaderCustomFontPathChanged(Wenku8UserPreferences.BUILTIN_SERIF_FONT_TOKEN)
                    },
                    onPickCustomFont = {
                        customFontPicker.launchSafSafely(
                            arrayOf("font/*", "application/octet-stream", "*/*"),
                        ) {
                            coroutineScope.launch { snackbarHostState.showSnackbar(noFilePickerMessage) }
                        }
                    },
                    onResetCustomFont = { onReaderCustomFontPathChanged("") },
                    onOpenAppearanceStudio = {
                        activeDraggingSlider = null
                        dragLockedAnchor = null
                        isTypographyPanelOpen = false
                        isHudVisible = false
                        activeAppearanceStudioTab = ReaderAppearanceStudioTab.PAPER_AND_BACKGROUND
                        isAppearanceStudioOpen = true
                    },
                    onVolumeKeyPagingChanged = onVolumeKeyPagingChanged,
                    onKeepScreenOnChanged = onReaderKeepScreenOnChanged,
                    onOpenCaptionCalibration = {
                        activeDraggingSlider = null
                        dragLockedAnchor = null
                        isTypographyPanelOpen = false
                        isHudVisible = false
                        activeCaptionCalibrationTarget = ReaderCaptionCalibrationTarget.FOOTER
                        isCaptionCalibrationOpen = true
                    },
                )
            } else if (isAppearanceStudioOpen) {
                val studioMaxHeightDp = (paneMaxHeightDp * 0.58f)
                    .coerceIn(220.dp, 460.dp)
                ReaderAppearanceStudioCard(
                    config = liveAppearanceConfig,
                    activeTab = activeAppearanceStudioTab,
                    onSelectTab = { activeAppearanceStudioTab = it },
                    maxHeightDp = studioMaxHeightDp,
                    canImportCustomAssets = storageAndCacheRepository != null,
                    onConfigChanged = applyReaderAppearanceConfig,
                    onPickCustomBackground = {
                        customBackgroundPicker.launchSafSafely(arrayOf("image/*")) {
                            coroutineScope.launch { snackbarHostState.showSnackbar(noFilePickerMessage) }
                        }
                    },
                    onResetDefaults = {
                        applyReaderAppearanceConfig(
                            liveAppearanceConfig
                                .withActiveTextColorOverride(0L)
                                .copy(customBackgroundScrimLevel = ReaderBackgroundScrimLevel.SOFT),
                        )
                    },
                    onDone = {
                        isAppearanceStudioOpen = false
                    },
                )
            } else if (isHudVisible) {
                // Chapter Scrubber Card + M3e HorizontalFloatingToolbar
                val isContinuousScrollMode =
                    preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL
                val scrollBlocks = activeChapterAst?.blocks.orEmpty()
                val totalBlocks = scrollBlocks.size.coerceAtLeast(1)
                val curBlockPos = scrollBlocks
                    .indexOfFirst { it.blockIndex >= continuousScrollAnchor.paragraphIndex }
                    .let { if (it >= 0) it else 0 }
                var scrubBlockPreviewPos by remember(curBlockPos, totalBlocks) {
                    mutableFloatStateOf(curBlockPos.toFloat())
                }
                val previewPosInt = scrubBlockPreviewPos.roundToInt().coerceIn(0, totalBlocks - 1)
                val previewPct = if (totalBlocks <= 1) {
                    100
                } else {
                    ((previewPosInt.toFloat() / (totalBlocks - 1).toFloat()) * 100f)
                        .roundToInt()
                        .coerceIn(0, 100)
                }

                val totalPagesInCur = snapshot.currentPageCount.coerceAtLeast(1)
                val curPageZeroBased = snapshot.activePageIndexInCurrentChapter
                var scrubPreviewIndex by remember(curPageZeroBased, totalPagesInCur) {
                    mutableFloatStateOf(curPageZeroBased.toFloat())
                }

                val loadedCurLayout = (snapshot.currentSlot as? ChapterWindowSlot.Loaded)?.layout
                val previewSpreadPage = loadedCurLayout?.pages?.getOrNull(scrubPreviewIndex.roundToInt())
                val scrubberCaption = if (isContinuousScrollMode) {
                    "阅读进度 $previewPct% (${previewPosInt + 1} / $totalBlocks 段)"
                } else if (previewSpreadPage != null && previewSpreadPage.isDualColumnSpread) {
                    val startOneBased = previewSpreadPage.logicalStartPageIndex + 1
                    val endOneBased = previewSpreadPage.logicalEndPageIndex + 1
                    val totalLogical = previewSpreadPage.totalLogicalPagesInChapter
                        .coerceAtLeast(endOneBased)
                    if (endOneBased > startOneBased) {
                        "第 $startOneBased–$endOneBased / $totalLogical 页"
                    } else {
                        "第 $startOneBased / $totalLogical 页"
                    }
                } else {
                    "第 ${scrubPreviewIndex.roundToInt() + 1} / $totalPagesInCur 页"
                }

                val scrubberSlider: @Composable (Modifier) -> Unit = { sliderModifier ->
                    if (isContinuousScrollMode) {
                        Slider(
                            value = scrubBlockPreviewPos,
                            enabled = totalBlocks > 1,
                            valueRange = 0f..(totalBlocks - 1).coerceAtLeast(1).toFloat(),
                            onValueChange = { raw ->
                                scrubBlockPreviewPos = raw
                            },
                            onValueChangeFinished = {
                                val targetPos = scrubBlockPreviewPos.roundToInt()
                                    .coerceIn(0, totalBlocks - 1)
                                val targetBlock = scrollBlocks.getOrNull(targetPos)
                                if (targetBlock != null && targetPos != curBlockPos) {
                                    activeFocalHighlight = null
                                    val prevChapter = snapshot.activeChapter
                                    if (bookmarkPeekState == null && prevChapter != null) {
                                        undoJumpState = ReaderUndoJumpState(
                                            cid = prevChapter.cid,
                                            pageIndexOneBased = snapshot.activePageIndexInCurrentChapter + 1,
                                            anchor = continuousScrollAnchor,
                                            createdAtElapsedMs = SystemClock.elapsedRealtime(),
                                        )
                                    }
                                    val permille = if (totalBlocks <= 1) {
                                        1000
                                    } else {
                                        ((targetPos.toFloat() / (totalBlocks - 1).toFloat()) * 1000f)
                                            .roundToInt()
                                            .coerceIn(0, 1000)
                                    }
                                    val targetAnchor = ReadingAnchor(
                                        paragraphIndex = targetBlock.blockIndex,
                                        charOffset = 0,
                                        progressPermille = permille,
                                    )
                                    if (ttsUiState.isSessionOpen) {
                                        isUserDetachedFromTtsFollow = true
                                    }
                                    continuousScrollAnchor = targetAnchor
                                    continuousScrollProgress = permille / 1000f
                                    dispatchContinuousScrollJump(
                                        cid = activeChapterAst?.cid ?: launchRequest.cid,
                                        paragraphIndex = targetBlock.blockIndex,
                                        animated = false,
                                    )
                                    coroutineScope.launch {
                                        windowBuffer.syncActiveAnchorInCurrentChapter(targetAnchor)
                                        snapshot.activeChapter?.let { ch ->
                                            persistReadingProgress(ch, targetAnchor)
                                        }
                                    }
                                }
                            },
                            modifier = sliderModifier.testTag(ReaderTestTags.HUD_SCRUBBER_SLIDER),
                        )
                    } else {
                        Slider(
                            value = scrubPreviewIndex,
                            enabled = totalPagesInCur > 1,
                            valueRange = 0f..(totalPagesInCur - 1).coerceAtLeast(1).toFloat(),
                            onValueChange = { raw ->
                                scrubPreviewIndex = raw
                            },
                            onValueChangeFinished = {
                                val targetLocalPage = scrubPreviewIndex.roundToInt()
                                    .coerceIn(0, totalPagesInCur - 1)
                                if (targetLocalPage != curPageZeroBased) {
                                    if (ttsUiState.isSessionOpen) {
                                        isUserDetachedFromTtsFollow = true
                                    }
                                    activeFocalHighlight = null
                                    val prevChapter = snapshot.activeChapter
                                    val prevPage = snapshot.activeReaderPage
                                    if (bookmarkPeekState == null && prevChapter != null && prevPage != null) {
                                        undoJumpState = ReaderUndoJumpState(
                                            cid = prevChapter.cid,
                                            pageIndexOneBased = curPageZeroBased + 1,
                                            anchor = prevPage.toBookmarkOrProgressAnchor(),
                                            createdAtElapsedMs = SystemClock.elapsedRealtime(),
                                        )
                                    }
                                    val originRevision = snapshot.coordinateRevision
                                    val targetVirtual = snapshot.prevPageCount + targetLocalPage
                                    coroutineScope.launch {
                                        inFlightStepRef[0] = null
                                        interruptedStepRef[0] = null
                                        stepAnimationJob?.cancel()
                                        programmaticSnapCount += 1
                                        try {
                                            pagerState.scrollToPage(targetVirtual)
                                        } finally {
                                            programmaticSnapCount -= 1
                                        }
                                        windowBuffer.onVirtualPageSettled(
                                            virtualPageIndex = targetVirtual,
                                            expectedCoordinateRevision = originRevision,
                                        )
                                    }
                                }
                            },
                            modifier = sliderModifier.testTag(ReaderTestTags.HUD_SCRUBBER_SLIDER),
                        )
                    }
                }

                val hudFontScale = LocalDensity.current.fontScale
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                            alpha = if (isEinkMode) 1f else 0.95f,
                        ),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .einkHairlineBorder(MaterialTheme.shapes.large)
                        .testTag(ReaderTestTags.HUD_SCRUBBER_CARD),
                ) {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        // Inside the 12dp outer HUD padding, 320dp inner corresponds to ~344dp screen width
                        // so 360dp-412dp screens keep the exact single-row scrubber unchanged.
                        val useStackedScrubberCaption = maxWidth < 320.dp || hudFontScale > 1.1f
                        val chapterButtonPadding = if (useStackedScrubberCaption) {
                            PaddingValues(horizontal = 6.dp, vertical = 4.dp)
                        } else {
                            PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        }

                        if (useStackedScrubberCaption) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = scrubberCaption,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    TextButton(
                                        enabled = snapshot.prevSlot != null,
                                        onClick = {
                                            snapshot.prevSlot?.chapter?.cid?.let { jumpToChapterWithUndo(it) }
                                        },
                                        contentPadding = chapterButtonPadding,
                                        modifier = Modifier.testTag(ReaderTestTags.HUD_PREV_CHAPTER_BUTTON),
                                    ) {
                                        Text("上一章", maxLines = 1, softWrap = false)
                                    }
                                    scrubberSlider(Modifier.weight(1f))
                                    TextButton(
                                        enabled = snapshot.nextSlot != null,
                                        onClick = {
                                            snapshot.nextSlot?.chapter?.cid?.let { jumpToChapterWithUndo(it) }
                                        },
                                        contentPadding = chapterButtonPadding,
                                        modifier = Modifier.testTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON),
                                    ) {
                                        Text("下一章", maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                TextButton(
                                    enabled = snapshot.prevSlot != null,
                                    onClick = {
                                        snapshot.prevSlot?.chapter?.cid?.let { jumpToChapterWithUndo(it) }
                                    },
                                    contentPadding = chapterButtonPadding,
                                    modifier = Modifier.testTag(ReaderTestTags.HUD_PREV_CHAPTER_BUTTON),
                                ) {
                                    Text("上一章", maxLines = 1, softWrap = false)
                                }
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = scrubberCaption,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    scrubberSlider(Modifier)
                                }
                                TextButton(
                                    enabled = snapshot.nextSlot != null,
                                    onClick = {
                                        snapshot.nextSlot?.chapter?.cid?.let { jumpToChapterWithUndo(it) }
                                    },
                                    contentPadding = chapterButtonPadding,
                                    modifier = Modifier.testTag(ReaderTestTags.HUD_NEXT_CHAPTER_BUTTON),
                                ) {
                                    Text("下一章", maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }

                val onTtsToolbarClick = {
                    if (ttsUiState.isSessionOpen) {
                        activeTtsCoordinator.togglePlayPause(latestAppLang)
                    } else {
                        val ast = activeChapterAst
                        if (ast != null) {
                            val startBlock =
                                if (preferences.readerPageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
                                    continuousScrollAnchor.paragraphIndex
                                } else {
                                    snapshot.activeReaderPage?.startAnchor?.paragraphIndex ?: 0
                                }
                            if (bookmarkPeekState != null) {
                                commitBookmarkPeekAsReadingProgress(bookmarkPeekTtsCommittedSnackbar)
                            }
                            isHudVisible = false
                            isUserDetachedFromTtsFollow = false
                            activeTtsCoordinator.startReadingSession(
                                ast = ast,
                                startFromBlockIndex = startBlock,
                                appLanguage = latestAppLang,
                                novelTitle = launchRequest.novelTitle,
                                volumeTitle = snapshot.activeChapter?.volumeTitle ?: ast.volumeTitle,
                                chapterTitle = snapshot.activeChapter?.chapterTitle ?: ast.chapterTitle,
                            )
                        }
                    }
                }
                val isCurrentlyNight = liveAppearanceConfig.isDarkCanvas
                val onToggleDayNight = performReaderDayNightToggle
                val ttsLabel = if (ttsUiState.isSpeaking) "朗读中" else "朗读"
                val dayNightIcon = if (isCurrentlyNight) Icons.Outlined.LightMode else Icons.Outlined.DarkMode
                val dayNightLabel = if (isCurrentlyNight) "日间" else "夜间"

                HorizontalFloatingToolbar(
                    expanded = true,
                    colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier
                        .einkHairlineBorder(FloatingToolbarDefaults.ContainerShape)
                        .testTag(ReaderTestTags.HUD_FLOATING_TOOLBAR),
                ) {
                    AppBarRow(
                        overflowIndicator = { menuState ->
                            CompositionLocalProvider(
                                LocalContentColor provides MaterialTheme.colorScheme.primary,
                            ) {
                                Box(
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AppBarOverflowIndicator(menuState)
                                }
                            }
                        },
                    ) {
                        customItem(
                            appbarContent = {
                                ReaderToolbarActionButton(
                                    icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                                    label = "目录",
                                    tag = ReaderTestTags.ACTION_TOC,
                                    onClick = { isTocSheetOpen = true },
                                )
                            },
                            menuContent = { state ->
                                DropdownMenuItem(
                                    text = { Text("目录") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.AutoMirrored.Outlined.FormatListBulleted,
                                            contentDescription = null,
                                        )
                                    },
                                    onClick = {
                                        state.dismiss()
                                        isTocSheetOpen = true
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.ACTION_TOC),
                                )
                            },
                        )
                        customItem(
                            appbarContent = {
                                ReaderToolbarActionButton(
                                    icon = Icons.Outlined.TextFields,
                                    label = "排版",
                                    tag = ReaderTestTags.ACTION_TYPOGRAPHY,
                                    onClick = { isTypographyPanelOpen = true },
                                )
                            },
                            menuContent = { state ->
                                DropdownMenuItem(
                                    text = { Text("排版") },
                                    leadingIcon = { Icon(Icons.Outlined.TextFields, contentDescription = null) },
                                    onClick = {
                                        state.dismiss()
                                        isTypographyPanelOpen = true
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.ACTION_TYPOGRAPHY),
                                )
                            },
                        )
                        customItem(
                            appbarContent = {
                                ReaderToolbarActionButton(
                                    icon = Icons.Outlined.AutoStories,
                                    label = "模式",
                                    tag = ReaderTestTags.ACTION_PAGE_MODE,
                                    onClick = { isPageModeSheetOpen = true },
                                )
                            },
                            menuContent = { state ->
                                DropdownMenuItem(
                                    text = { Text("模式") },
                                    leadingIcon = { Icon(Icons.Outlined.AutoStories, contentDescription = null) },
                                    onClick = {
                                        state.dismiss()
                                        isPageModeSheetOpen = true
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.ACTION_PAGE_MODE),
                                )
                            },
                        )
                        customItem(
                            appbarContent = {
                                ReaderToolbarActionButton(
                                    icon = Icons.Outlined.BookmarkBorder,
                                    label = "书签",
                                    tag = ReaderTestTags.ACTION_BOOKMARKS,
                                    onClick = { isBookmarksSheetOpen = true },
                                )
                            },
                            menuContent = { state ->
                                DropdownMenuItem(
                                    text = { Text("书签") },
                                    leadingIcon = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = null) },
                                    onClick = {
                                        state.dismiss()
                                        isBookmarksSheetOpen = true
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.ACTION_BOOKMARKS),
                                )
                            },
                        )
                        customItem(
                            appbarContent = {
                                ReaderToolbarActionButton(
                                    icon = Icons.Outlined.GraphicEq,
                                    label = ttsLabel,
                                    tag = ReaderTestTags.ACTION_TTS,
                                    onClick = onTtsToolbarClick,
                                )
                            },
                            menuContent = { state ->
                                DropdownMenuItem(
                                    text = { Text(ttsLabel) },
                                    leadingIcon = { Icon(Icons.Outlined.GraphicEq, contentDescription = null) },
                                    onClick = {
                                        state.dismiss()
                                        onTtsToolbarClick()
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.ACTION_TTS),
                                )
                            },
                        )
                        customItem(
                            appbarContent = {
                                ReaderToolbarActionButton(
                                    icon = dayNightIcon,
                                    label = dayNightLabel,
                                    tag = ReaderTestTags.ACTION_DAY_NIGHT,
                                    onClick = onToggleDayNight,
                                )
                            },
                            menuContent = { state ->
                                DropdownMenuItem(
                                    text = { Text(dayNightLabel) },
                                    leadingIcon = { Icon(dayNightIcon, contentDescription = null) },
                                    onClick = {
                                        state.dismiss()
                                        onToggleDayNight()
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.ACTION_DAY_NIGHT),
                                )
                            },
                        )
                    }
                }
            }
        }

        // Centered Live Caption Calibration Card: leaves all four physical display corners,
        // running header, and running footer 100% unobstructed while adjusting (#257).
        if (isCaptionCalibrationOpen) {
            val captionReserveTotalDp = with(density) {
                (captionGeometry.headerEdgeReservePx + captionGeometry.footerEdgeReservePx).toDp()
            }
            val calibrationMaxHeightDp = (paneMaxHeightDp - captionReserveTotalDp - 32.dp)
                .coerceAtLeast(180.dp)
                .coerceAtMost(560.dp)
            val maxHeaderCutoutLiftDp = with(density) { maxHeaderTopCutoutLiftPx.toDp().value.roundToInt() }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp),
            ) {
                ReaderCaptionCalibrationCard(
                    config = liveCaptionLayoutConfig,
                    activeTarget = activeCaptionCalibrationTarget,
                    onSelectTarget = { activeCaptionCalibrationTarget = it },
                    hasDetectedRoundedCorners = displayCornerRadiiPx.hasAnyRoundedCorner,
                    isCornerApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    maxHeaderCutoutLiftDp = maxHeaderCutoutLiftDp,
                    maxHeightDp = calibrationMaxHeightDp,
                    onConfigChanged = { liveCaptionLayoutConfig = it },
                    onCommitChanges = {
                        onReaderCaptionLayoutChanged(liveCaptionLayoutConfig)
                    },
                    onResetDefaults = {
                        liveCaptionLayoutConfig = ReaderCaptionLayoutConfig.Default
                        onReaderCaptionLayoutChanged(ReaderCaptionLayoutConfig.Default)
                    },
                    onDone = {
                        onReaderCaptionLayoutChanged(liveCaptionLayoutConfig)
                        isCaptionCalibrationOpen = false
                    },
                )
            }
        }

        // Current-Volume Chapter TOC ModalBottomSheet
        if (isTocSheetOpen) {
            val activeChapter = snapshot.activeChapter
            val activeVid = activeChapter?.vid ?: launchRequest.vid
            val activeVolumeTitle = activeChapter?.volumeTitle
                ?.ifBlank { launchRequest.volumeTitle }
                ?: launchRequest.volumeTitle
            val currentVolumeToc = remember(snapshot.orderedToc, activeVid, activeVolumeTitle) {
                val filtered = when {
                    activeVid > 0 -> snapshot.orderedToc.filter { it.vid == activeVid }
                    activeVolumeTitle.isNotBlank() -> {
                        snapshot.orderedToc.filter { it.volumeTitle == activeVolumeTitle }
                    }
                    else -> emptyList()
                }
                filtered.ifEmpty { snapshot.orderedToc }
            }
            val activeIndexInVolume = remember(currentVolumeToc, activeChapter?.cid) {
                currentVolumeToc.indexOfFirst { it.cid == activeChapter?.cid }.coerceAtLeast(0)
            }
            val tocListState = rememberLazyListState(
                initialFirstVisibleItemIndex = (activeIndexInVolume - 2).coerceAtLeast(0),
            )
            Wenku8ModalBottomSheet(
                onDismissRequest = { isTocSheetOpen = false },
                sheetGesturesEnabled = false,
                dragHandle = null,
                modifier = Modifier.testTag(ReaderTestTags.TOC_SHEET),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(
                                    R.string.reader_toc_current_volume_header_format,
                                    currentVolumeToc.size,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.testTag(ReaderTestTags.TOC_HEADER_TITLE),
                            )
                            if (activeVolumeTitle.isNotBlank()) {
                                Text(
                                    text = activeVolumeTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .padding(top = 2.dp)
                                        .testTag(ReaderTestTags.TOC_VOLUME_SUBTITLE),
                                )
                            }
                        }
                        val closeLabel = stringResource(R.string.action_close)
                        TooltipIconButton(
                            tooltipText = closeLabel,
                            onClick = { isTocSheetOpen = false },
                            modifier = Modifier.testTag(ReaderTestTags.TOC_CLOSE_BUTTON),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = closeLabel,
                            )
                        }
                    }
                    LazyColumn(
                        state = tocListState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(
                            items = currentVolumeToc,
                            key = { it.cid },
                        ) { entry ->
                            val isCurrent = entry.cid == activeChapter?.cid
                            val isCached = entry.cid in cachedChapterIds
                            val isEinkToc = LocalEinkMode.current
                            val rowContainerColor = when {
                                !isCurrent -> Color.Transparent
                                isEinkToc -> MaterialTheme.colorScheme.surface
                                else -> MaterialTheme.colorScheme.primaryContainer
                            }
                            val rowContentColor = when {
                                !isCurrent -> MaterialTheme.colorScheme.onSurface
                                isEinkToc -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onPrimaryContainer
                            }
                            val rowBorder = when {
                                !isCurrent -> null
                                isEinkToc -> BorderStroke(2.dp, Wenku8ColorSchemes.EinkHairlineBorderColor)
                                else -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                            }
                            val accentBarColor = if (isEinkToc) {
                                Wenku8ColorSchemes.EinkHairlineBorderColor
                            } else {
                                MaterialTheme.colorScheme.primary
                            }
                            Surface(
                                color = rowContainerColor,
                                contentColor = rowContentColor,
                                shape = MaterialTheme.shapes.medium,
                                border = rowBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        isTocSheetOpen = false
                                        isHudVisible = false
                                        if (!isCurrent) {
                                            jumpToChapterWithUndo(entry.cid)
                                        }
                                    }
                                    .testTag("${ReaderTestTags.TOC_CHAPTER_ITEM_PREFIX}${entry.cid}"),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp)
                                        .then(
                                            if (isCurrent) {
                                                Modifier
                                                    .drawBehind {
                                                        val barWidthPx = 4.dp.toPx()
                                                        val verticalInsetPx = 2.dp.toPx()
                                                        val barHeightPx = (size.height - verticalInsetPx * 2f)
                                                            .coerceAtLeast(barWidthPx)
                                                        drawRoundRect(
                                                            color = accentBarColor,
                                                            topLeft = Offset(0f, (size.height - barHeightPx) / 2f),
                                                            size = Size(barWidthPx, barHeightPx),
                                                            cornerRadius = CornerRadius(
                                                                barWidthPx / 2f,
                                                                barWidthPx / 2f,
                                                            ),
                                                        )
                                                    }
                                                    .padding(start = 12.dp)
                                            } else {
                                                Modifier
                                            },
                                        ),
                                ) {
                                    Text(
                                        text = entry.chapterTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        color = rowContentColor,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (isCurrent) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary,
                                            shape = CircleShape,
                                            modifier = Modifier
                                                .padding(start = 8.dp)
                                                .testTag("${ReaderTestTags.TOC_CURRENT_BADGE_PREFIX}${entry.cid}"),
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.AutoStories,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Text(
                                                    text = stringResource(R.string.reader_toc_current_badge),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                    if (entry.isIllustrationChapter) {
                                        Text(
                                            text = stringResource(R.string.reader_toc_illustration_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isCurrent) {
                                                rowContentColor
                                            } else {
                                                MaterialTheme.colorScheme.tertiary
                                            },
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(start = 8.dp),
                                        )
                                    }
                                    if (isCached) {
                                        Text(
                                            text = stringResource(R.string.reader_toc_cached_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isCurrent) {
                                                rowContentColor.copy(alpha = 0.8f)
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(start = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6 Page-Turn Modes Selector ModalBottomSheet
        if (isPageModeSheetOpen) {
            Wenku8ModalBottomSheet(
                onDismissRequest = { isPageModeSheetOpen = false },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "翻页引擎模式",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    ReaderPageTurnMode.entries.forEach { mode ->
                        val selected = preferences.readerPageTurnMode == mode
                        Surface(
                            color = if (selected) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                Color.Transparent
                            },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .einkHairlineBorder(MaterialTheme.shapes.medium)
                                .clickable {
                                    if (mode == ReaderPageTurnMode.CONTINUOUS_SCROLL &&
                                        preferences.readerPageTurnMode != ReaderPageTurnMode.CONTINUOUS_SCROLL
                                    ) {
                                        val curAnchor = snapshot.activeReaderPage?.startAnchor ?: ReadingAnchor()
                                        continuousScrollAnchor = curAnchor
                                        snapshot.activeChapter?.cid?.let { curCid ->
                                            dispatchContinuousScrollJump(
                                                cid = curCid,
                                                paragraphIndex = curAnchor.paragraphIndex,
                                                animated = false,
                                            )
                                        }
                                    }
                                    onReaderPageTurnModeChanged(mode)
                                    isPageModeSheetOpen = false
                                }
                                .testTag("${ReaderTestTags.PAGE_MODE_ITEM_PREFIX}${mode.name}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                RadioButton(selected = selected, onClick = null)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = mode.displayTitle,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = mode.shortSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }

        // Bookmarks & Notes Sheet (`BOOKMARKS_NOTES` quick jump & delete)
        if (isBookmarksSheetOpen) {
            Wenku8ModalBottomSheet(
                onDismissRequest = { isBookmarksSheetOpen = false },
                modifier = Modifier.testTag(ReaderTestTags.BOOKMARKS_SHEET),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = "本书书签 (${novelBookmarks.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                    if (novelBookmarks.isEmpty()) {
                        Text(
                            text = "暂无书签，点击顶部工具栏书签图标即可随时记录阅读锚点。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp),
                        )
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(
                                items = novelBookmarks,
                                key = { _, note -> note.id },
                            ) { index, note ->
                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .einkHairlineBorder(MaterialTheme.shapes.medium)
                                        .clickable {
                                            isBookmarksSheetOpen = false
                                            isHudVisible = false
                                            jumpToBookmarkInPeekMode(note)
                                        }
                                        .testTag("${ReaderTestTags.BOOKMARK_ITEM_PREFIX}$index"),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = note.chapterTitle,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = note.snippetText,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        val deleteBookmarkLabel = stringResource(R.string.footprint_bookmarks_delete_desc)
                                        TooltipIconButton(
                                            tooltipText = deleteBookmarkLabel,
                                            onClick = {
                                                if (activeFocalHighlight?.cid == note.cid &&
                                                    activeFocalHighlight?.blockIndex == note.startParagraph
                                                ) {
                                                    activeFocalHighlight = null
                                                }
                                                coroutineScope.launch(ioDispatcher) {
                                                    database.bookmarkNoteDao().deleteBookmarkNoteById(note.id)
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Delete,
                                                contentDescription = deleteBookmarkLabel,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // In-Book Search Sheet (`当前章节` & `已缓存全书`)
        if (isSearchSheetOpen) {
            ReaderInBookSearchSheet(
                activeChapterAst = activeChapterAst,
                orderedToc = snapshot.orderedToc,
                cachedChapterIds = cachedChapterIds,
                chapterContentDao = database.chapterContentDao(),
                ioDispatcher = ioDispatcher,
                onJumpToResult = { hit ->
                    isSearchSheetOpen = false
                    isHudVisible = false
                    activeFocalHighlight = ActiveFocalHighlightState(
                        cid = hit.cid,
                        blockIndex = hit.match.blockIndex,
                        startChar = hit.match.startCharOffset,
                        endCharExclusive = hit.match.endCharOffsetExclusive,
                    )
                    jumpToChapterWithUndo(
                        targetCid = hit.cid,
                        targetAnchor = ReadingAnchor(
                            paragraphIndex = hit.match.blockIndex,
                            charOffset = hit.match.startCharOffset,
                        ),
                        clearFocalHighlight = false,
                    )
                },
                onDismiss = { isSearchSheetOpen = false },
            )
        }

        // Full-Screen Artbook Lightbox (`BitmapRegionDecoder` 4x Tiling + `跨页拼合` Spreads)
        val openArtbook = activeArtbookState
        if (openArtbook != null) {
            val appAssetRoots = remember(context) {
                (context.applicationContext as? Wenku8V2Application)
                    ?.appContainer
                    ?.resolveLocalAssetRoots()
                    ?: listOf(context.filesDir)
            }
            val isTempPeek = openArtbook.entryMode == ReaderArtbookEntryMode.TEMPORARY_VOLUME_PEEK
            val isAutoEntered =
                openArtbook.entryMode == ReaderArtbookEntryMode.PURE_ILLUSTRATION_CHAPTER
            val isPureIllustrationChapter = !isTempPeek &&
                activeChapterAst?.cid == openArtbook.cid &&
                activeChapterAst.isPureIllustrationContent
            val canShowChapterControls = !isTempPeek && (isAutoEntered || isPureIllustrationChapter)
            val prevChapterCid = snapshot.prevSlot?.chapter?.cid
            val nextChapterCid = snapshot.nextSlot?.chapter?.cid
            ArtbookLightboxOverlay(
                novelTitle = launchRequest.novelTitle,
                chapterTitle = openArtbook.chapterTitle,
                imageUrls = openArtbook.imageUrls,
                initialImageIndex = openArtbook.initialIndex,
                isAutoEnteredIllustrationChapter = isAutoEntered,
                isTemporaryPeek = isTempPeek,
                onPrimaryImageIndexChanged = if (isTempPeek) {
                    { idx -> lastVolumePeekIndexByVid[openArtbook.volumeVid] = idx }
                } else {
                    null
                },
                onSwitchToNovelReadingMode = if (canShowChapterControls) {
                    { currentImgIdx ->
                        if (openArtbook.cid > 0) {
                            novelModeOverriddenCids =
                                (novelModeOverriddenCids + openArtbook.cid).distinct().toIntArray()
                        }
                        activeArtbookState = null
                        activeArtbookSourceAnchor = null
                        hiddenInlineIllustrationKey = null
                        val loadedCur = snapshot.currentSlot as? ChapterWindowSlot.Loaded
                        if (loadedCur != null && loadedCur.chapter.cid == openArtbook.cid) {
                            val targetLocalPage = loadedCur.layout.pages.indexOfFirst { page ->
                                page.elements.any { el ->
                                    el is ReaderPageElement.ImageSlot &&
                                        el.imageIndexInChapter == currentImgIdx
                                }
                            }
                            if (targetLocalPage >= 0 && targetLocalPage != snapshot.activePageIndexInCurrentChapter) {
                                val originRevision = snapshot.coordinateRevision
                                val targetVirtual = snapshot.prevPageCount + targetLocalPage
                                if (targetVirtual in 0 until snapshot.totalVirtualPages) {
                                    coroutineScope.launch {
                                        inFlightStepRef[0] = null
                                        interruptedStepRef[0] = null
                                        stepAnimationJob?.cancel()
                                        programmaticSnapCount += 1
                                        try {
                                            pagerState.scrollToPage(targetVirtual)
                                        } finally {
                                            programmaticSnapCount -= 1
                                        }
                                        windowBuffer.onVirtualPageSettled(
                                            virtualPageIndex = targetVirtual,
                                            expectedCoordinateRevision = originRevision,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                onPreviousChapter = if (canShowChapterControls && prevChapterCid != null) {
                    {
                        activeArtbookState = null
                        activeArtbookSourceAnchor = null
                        hiddenInlineIllustrationKey = null
                        jumpToChapterWithUndo(prevChapterCid)
                    }
                } else {
                    null
                },
                onNextChapter = if (canShowChapterControls && nextChapterCid != null) {
                    {
                        activeArtbookState = null
                        activeArtbookSourceAnchor = null
                        hiddenInlineIllustrationKey = null
                        jumpToChapterWithUndo(nextChapterCid)
                    }
                } else {
                    null
                },
                assetSearchRoots = appAssetRoots,
                imageFileResolver = artbookImageFileResolver,
                ioDispatcher = ioDispatcher,
                sourceAnchor = if (isAutoEntered || isTempPeek) null else activeArtbookSourceAnchor,
                returnAnchorProvider = if (isAutoEntered || isTempPeek) {
                    null
                } else {
                    { imgIdx, _ ->
                        illustrationAnchorRegistry.resolve(openArtbook.cid, imgIdx)
                    }
                },
                onActiveHiddenImageChanged = { hiddenImgIdx, _ ->
                    hiddenInlineIllustrationKey = if (!isAutoEntered && !isTempPeek && hiddenImgIdx != null) {
                        openArtbook.cid to hiddenImgIdx
                    } else {
                        null
                    }
                },
                skipEnterExitAnimation = isAutoEntered,
                onDismiss = {
                    activeArtbookState = null
                    activeArtbookSourceAnchor = null
                    hiddenInlineIllustrationKey = null
                    if (isAutoEntered) {
                        exitReaderAndStopTts()
                    }
                },
            )
        }

        // Long-press paragraph quick action sheet (`#201` Option A: avoids accidental read-aloud triggers),
        // with smooth in-place pronunciation rule editor so users never experience dialog-over-sheet flicker.
        val paragraphTarget = selectedLongPressParagraph
        if (paragraphTarget != null) {
            var isAddingPronunciationRule by remember(paragraphTarget) { mutableStateOf(false) }
            val suggestedSeed = remember(paragraphTarget.text) {
                paragraphTarget.text
                    .trim()
                    .trim('「', '」', '『', '』', '“', '”', '（', '）', ' ')
                    .take(6)
            }
            var patternInput by remember(paragraphTarget) { mutableStateOf(suggestedSeed) }
            var replacementInput by remember(paragraphTarget) { mutableStateOf("") }
            var scopeToCurrentBook by remember(paragraphTarget) { mutableStateOf(true) }

            Wenku8ModalBottomSheet(
                onDismissRequest = { selectedLongPressParagraph = null },
                modifier = Modifier.testTag(ReaderTestTags.PARAGRAPH_QUICK_ACTIONS_SHEET),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                        .navigationBarsPadding(),
                ) {
                    if (!isAddingPronunciationRule) {
                        Text(
                            text = "段落快捷操作",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = paragraphTarget.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val ast = activeChapterAst
                                    val target = paragraphTarget
                                    selectedLongPressParagraph = null
                                    if (ast != null && ast.cid == target.cid) {
                                        if (bookmarkPeekState != null) {
                                            commitBookmarkPeekAsReadingProgress(bookmarkPeekTtsCommittedSnackbar)
                                        }
                                        isHudVisible = false
                                        isUserDetachedFromTtsFollow = false
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderAction(
                                            action = "start_tts_from_paragraph",
                                            source = "paragraph_menu",
                                        )
                                        activeTtsCoordinator.startReadingSession(
                                            ast = ast,
                                            startFromBlockIndex = target.blockIndex,
                                            appLanguage = latestAppLang,
                                            novelTitle = launchRequest.novelTitle,
                                            volumeTitle = snapshot.activeChapter?.volumeTitle ?: ast.volumeTitle,
                                            chapterTitle = snapshot.activeChapter?.chapterTitle ?: ast.chapterTitle,
                                            analyticsSource = "long_press_paragraph",
                                        )
                                    }
                                }
                                .testTag(ReaderTestTags.PARAGRAPH_ACTION_START_TTS),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Icon(Icons.Outlined.RecordVoiceOver, contentDescription = null)
                                Column {
                                    Text(
                                        text = "从此处开始朗读",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "立即从本段定位并开始语音听书",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { isAddingPronunciationRule = true }
                                .testTag(ReaderTestTags.PARAGRAPH_ACTION_ADD_PRONUNCIATION),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Icon(Icons.Outlined.Translate, contentDescription = null)
                                Column {
                                    Text(
                                        text = "加入发音替换词典",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Text(
                                        text = "纠正多音字、人名或外来词的朗读读音",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val copiedText = paragraphTarget.text
                                    selectedLongPressParagraph = null
                                    runCatching {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("Wenku8 Paragraph", copiedText))
                                    }
                                    org.mewx.wenku8.util.AnalyticsTracker.logReaderAction(
                                        action = "copy_paragraph",
                                        source = "paragraph_menu",
                                    )
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("已复制本段正文")
                                    }
                                }
                                .testTag(ReaderTestTags.PARAGRAPH_ACTION_COPY),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                            ) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null)
                                Text(
                                    text = "复制本段",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    } else {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_DIALOG),
                        ) {
                            Text(
                                text = "加入发音替换词典",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = paragraphTarget.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            OutlinedTextField(
                                value = patternInput,
                                onValueChange = { patternInput = it },
                                label = { Text("原词（如多音字 / 人名）") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_PATTERN_FIELD),
                            )
                            OutlinedTextField(
                                value = replacementInput,
                                onValueChange = { replacementInput = it },
                                label = { Text("改读为（如拼音或同音字）") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_REPLACEMENT_FIELD),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = scopeToCurrentBook,
                                    onClick = { scopeToCurrentBook = true },
                                    label = { Text("仅本书有效") },
                                )
                                FilterChip(
                                    selected = !scopeToCurrentBook,
                                    onClick = { scopeToCurrentBook = false },
                                    label = { Text("全局通用") },
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.End,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                TextButton(onClick = { isAddingPronunciationRule = false }) {
                                    Text("返回")
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    enabled = patternInput.trim().isNotEmpty() && replacementInput.trim().isNotEmpty(),
                                    onClick = {
                                        val existing = org.mewx.wenku8.tts.TtsPronunciationRuleCodec.decode(
                                            preferences.ttsPronunciationRulesJson,
                                        )
                                        val newRule = org.mewx.wenku8.tts.TtsPronunciationRule(
                                            id = "rule_${System.currentTimeMillis()}_${existing.size}",
                                            pattern = patternInput.trim(),
                                            replacement = replacementInput.trim(),
                                            isRegex = false,
                                            enabled = true,
                                            bookAid = if (scopeToCurrentBook) launchRequest.aid else 0,
                                            note = if (scopeToCurrentBook) launchRequest.novelTitle.take(16) else "",
                                        )
                                        onTtsPronunciationRulesChanged(existing + newRule)
                                        org.mewx.wenku8.util.AnalyticsTracker.logReaderAction(
                                            action = "add_pronunciation_rule",
                                            source = "paragraph_menu",
                                        )
                                        selectedLongPressParagraph = null
                                        coroutineScope.launch {
                                            snackbarHostState.showSnackbar("已加入发音替换词典：${newRule.pattern} → ${newRule.replacement}")
                                        }
                                    },
                                    modifier = Modifier.testTag(ReaderTestTags.PARAGRAPH_PRONUNCIATION_SAVE_BUTTON),
                                ) {
                                    Text("保存")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Resolves which illustration index the reader top-bar `"插图 (N)"` action should open on,
 * supporting both paged modes (active page's `ImageSlot`) and [ReaderPageTurnMode.CONTINUOUS_SCROLL].
 */
internal fun resolveActiveIllustrationIndexForHud(
    pageTurnMode: ReaderPageTurnMode,
    activeReaderPage: ReaderPage?,
    continuousScrollParagraphIndex: Int,
    illustrationBlocks: List<ChapterBlock.IllustrationBlock>,
): Int {
    if (illustrationBlocks.isEmpty()) return 0
    if (pageTurnMode == ReaderPageTurnMode.CONTINUOUS_SCROLL) {
        val nearest = illustrationBlocks.lastOrNull { it.blockIndex <= continuousScrollParagraphIndex }
            ?: illustrationBlocks.first()
        return nearest.imageIndexInChapter
    }
    return activeReaderPage?.elements?.firstNotNullOfOrNull { el ->
        (el as? ReaderPageElement.ImageSlot)?.imageIndexInChapter
    } ?: 0
}

@Composable
private fun ReaderToolbarActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = Modifier.testTag(tag),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(imageVector = icon, contentDescription = label)
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Typography & Paper Studio featuring the **Opaque Active-Slider Reflow Capsule**
 * (`10-next-gen-reader-engine-architecture.md` §6):
 *
 * When [activeDraggingSlider] is non-null, all non-active rows hide completely and ONLY the active
 * slider renders inside a **`92%`-opaque `surfaceContainerHighest` pill capsule** so the reader
 * watches live Bunkobon text reflow underneath with zero text-on-text overlap!
 */
/**
 * Caps the Reader Typography & Paper Studio overlay height so landscape phones (`360–412dp` tall)
 * never overlap the top HUD bar while portrait phones and tablets retain the full `460.dp` budget.
 */
internal fun resolveReaderTypographyPanelMaxHeightDp(viewportHeightDp: Dp): Dp {
    val topHudReserveDp = 108.dp
    val availableHeightDp = (viewportHeightDp - topHudReserveDp).coerceAtLeast(140.dp)
    return minOf(460.dp, availableHeightDp)
}

@Composable
private fun ReaderTypographyReflowOverlay(
    fontSizeSp: Int,
    lineDistanceDp: Int,
    paragraphDistanceDp: Int,
    pageEdgeDistanceDp: Int,
    activeDraggingSlider: ReaderTypographySliderField?,
    appearanceConfig: ReaderAppearanceConfig,
    selectedColumnMode: ReaderColumnMode,
    selectedScreenOrientationMode: AppScreenOrientationMode,
    panelMaxHeightDp: Dp,
    isDualColumnActive: Boolean,
    isContinuousScrollMode: Boolean,
    isBuiltinSerifFont: Boolean,
    hasCustomFont: Boolean,
    textJustifyEnabled: Boolean,
    volumeKeyPagingEnabled: Boolean,
    keepScreenOnEnabled: Boolean,
    captionLayoutConfig: ReaderCaptionLayoutConfig,
    canImportCustomAssets: Boolean,
    onSliderDragValueChanged: (ReaderTypographySliderField, Int) -> Unit,
    onSliderDragFinished: () -> Unit,
    onSelectPaperPreset: (ReaderPaperPreset) -> Unit,
    onSelectCustomBackground: () -> Unit,
    onSelectColumnMode: (ReaderColumnMode) -> Unit,
    onTextJustifyChanged: (Boolean) -> Unit,
    onSelectScreenOrientationMode: (AppScreenOrientationMode) -> Unit,
    onSelectBuiltinSerifFont: () -> Unit,
    onPickCustomFont: () -> Unit,
    onResetCustomFont: () -> Unit,
    onOpenAppearanceStudio: () -> Unit,
    onVolumeKeyPagingChanged: (Boolean) -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onOpenCaptionCalibration: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val isOrientationSystemManaged = isSystemIgnoringAppOrientationLock(
        sdkInt = Build.VERSION.SDK_INT,
        smallestScreenWidthDp = configuration.smallestScreenWidthDp,
        isInMultiWindowMode = context.findOrientationHostActivity()?.isInMultiWindowMode == true,
    )
    val isEinkMode = LocalEinkMode.current
    val isCapsuleMode = activeDraggingSlider != null
    val panelScrollState = rememberScrollState()
    val containerShape = if (isCapsuleMode) CircleShape else MaterialTheme.shapes.extraLarge
    val containerColor = if (isCapsuleMode) {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(
            alpha = if (isEinkMode) 1f else 0.92f,
        )
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
            alpha = if (isEinkMode) 1f else 0.96f,
        )
    }

    val typographyBounds = resolveReaderTypographyBounds(
        smallestScreenWidthDp = configuration.smallestScreenWidthDp,
        screenWidthDp = configuration.screenWidthDp,
        screenHeightDp = configuration.screenHeightDp,
    )
    val sliderDefinitions = listOf(
        ReaderTypographySliderField.FONT_SIZE to SliderSpec(
            value = fontSizeSp,
            baseRange = typographyBounds.fontSizeSpRange,
            absoluteMax = Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP,
            unit = "sp",
            tag = ReaderTestTags.SLIDER_FONT_SIZE,
        ),
        ReaderTypographySliderField.LINE_DISTANCE to SliderSpec(
            value = lineDistanceDp,
            baseRange = typographyBounds.lineDistanceDpRange,
            absoluteMax = Wenku8UserPreferences.MAX_READER_LINE_DISTANCE_DP,
            unit = "dp",
            tag = ReaderTestTags.SLIDER_LINE_DISTANCE,
        ),
        ReaderTypographySliderField.PARAGRAPH_DISTANCE to SliderSpec(
            value = paragraphDistanceDp,
            baseRange = typographyBounds.paragraphDistanceDpRange,
            absoluteMax = Wenku8UserPreferences.MAX_READER_PARAGRAPH_DISTANCE_DP,
            unit = "dp",
            tag = ReaderTestTags.SLIDER_PARAGRAPH_DISTANCE,
        ),
        ReaderTypographySliderField.PAGE_EDGE to SliderSpec(
            value = pageEdgeDistanceDp,
            baseRange = typographyBounds.pageEdgeDistanceDpRange,
            absoluteMax = Wenku8UserPreferences.MAX_READER_PAGE_EDGE_DISTANCE_DP,
            unit = "dp",
            tag = ReaderTestTags.SLIDER_PAGE_EDGE,
        ),
    )

    Surface(
        shape = containerShape,
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = if (isCapsuleMode) 6.dp else 3.dp,
        modifier = Modifier
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            .then(
                if (isCapsuleMode) {
                    Modifier
                } else {
                    Modifier.heightIn(max = panelMaxHeightDp)
                },
            )
            .einkHairlineBorder(containerShape)
            .testTag(
                if (isCapsuleMode) {
                    ReaderTestTags.ACTIVE_SLIDER_OPAQUE_CAPSULE
                } else {
                    ReaderTestTags.TYPOGRAPHY_PANEL
                },
            ),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(if (isCapsuleMode) 4.dp else 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(panelScrollState, enabled = !isCapsuleMode)
                .padding(
                    horizontal = if (isCapsuleMode) 20.dp else 16.dp,
                    vertical = if (isCapsuleMode) 10.dp else 16.dp,
                ),
        ) {
            if (!isCapsuleMode) {
                Text(
                    text = stringResource(R.string.reader_typography_studio_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )

                // Paper preset swatches (+ optional saved custom-image chip, decoupled from global theme)
                ReaderPaperPresetChipRow(
                    config = appearanceConfig,
                    fadeColor = containerColor,
                    onSelectPaperPreset = onSelectPaperPreset,
                    onSelectCustomBackground = onSelectCustomBackground,
                )

                if (isEinkMode) {
                    Text(
                        text = stringResource(R.string.reader_appearance_eink_override_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // 3-way column layout selector (Auto Dual / Single / Dual)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.profile_reader_column_mode_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val columnScrollState = rememberScrollState()
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScrollFadeEdge(
                                scrollState = columnScrollState,
                                fadeColor = containerColor,
                                isEink = isEinkMode,
                                einkIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
                            )
                            .horizontalScroll(columnScrollState),
                    ) {
                        ReaderColumnMode.entries.forEach { mode ->
                            val labelRes = when (mode) {
                                ReaderColumnMode.AUTO -> R.string.profile_reader_column_mode_auto
                                ReaderColumnMode.SINGLE -> R.string.profile_reader_column_mode_single
                                ReaderColumnMode.DUAL -> R.string.profile_reader_column_mode_dual
                            }
                            FilterChip(
                                selected = selectedColumnMode == mode,
                                onClick = { onSelectColumnMode(mode) },
                                label = { Text(stringResource(labelRes), maxLines = 1, softWrap = false) },
                                modifier = Modifier.testTag("${ReaderTestTags.COLUMN_MODE_CHIP_PREFIX}${mode.name}"),
                            )
                        }
                    }
                    Text(
                        text = when {
                            isContinuousScrollMode -> "上下卷轴在大屏下自动居中最佳行宽"
                            isDualColumnActive -> "当前为双栏书页对开排版"
                            selectedColumnMode == ReaderColumnMode.DUAL -> "当前屏幕较窄，自动回退单栏以保证阅读舒适度"
                            else -> stringResource(R.string.profile_reader_column_mode_desc)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            sliderDefinitions.forEach { (field, spec) ->
                androidx.compose.runtime.key(field) {
                    if (activeDraggingSlider == null || activeDraggingSlider == field) {
                        TypographySliderRow(
                            label = if (isCapsuleMode) {
                                "${field.label} ${spec.value} ${spec.unit}"
                            } else {
                                "${field.label} (${spec.value} ${spec.unit})"
                            },
                            value = spec.value,
                            baseRange = spec.baseRange,
                            absoluteMax = spec.absoluteMax,
                            sliderTag = spec.tag,
                            isCapsuleMode = isCapsuleMode,
                            onValueChange = { onSliderDragValueChanged(field, it) },
                            onValueChangeFinished = onSliderDragFinished,
                        )
                    }
                }
            }

            if (!isCapsuleMode) {
                ReaderToggleSettingRow(
                    title = stringResource(R.string.reader_text_justify_title),
                    subtitle = stringResource(R.string.reader_text_justify_desc),
                    checked = textJustifyEnabled,
                    switchTag = ReaderTestTags.SWITCH_TEXT_JUSTIFY,
                    onCheckedChange = onTextJustifyChanged,
                )

                HorizontalDivider()

                // Reader Font Selector (`系统无衬线` / `系统衬线` / `自定义 .ttf/.otf…`)
                Text(
                    text = stringResource(R.string.profile_reader_font_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val fontScrollState = rememberScrollState()
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScrollFadeEdge(
                            scrollState = fontScrollState,
                            fadeColor = containerColor,
                            isEink = isEinkMode,
                            einkIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
                        )
                        .horizontalScroll(fontScrollState),
                ) {
                    FilterChip(
                        selected = !isBuiltinSerifFont && !hasCustomFont,
                        onClick = onResetCustomFont,
                        label = {
                            Text(
                                text = stringResource(R.string.profile_reader_font_default),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                    FilterChip(
                        selected = isBuiltinSerifFont,
                        onClick = onSelectBuiltinSerifFont,
                        label = {
                            Text(
                                text = stringResource(R.string.profile_reader_font_serif),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                    FilterChip(
                        selected = hasCustomFont,
                        enabled = canImportCustomAssets,
                        onClick = onPickCustomFont,
                        label = {
                            Text(
                                text = stringResource(
                                    if (hasCustomFont) {
                                        R.string.profile_reader_font_custom_active
                                    } else {
                                        R.string.profile_reader_font_pick
                                    },
                                ),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                }

                // Quiet progressive-disclosure entry for custom background image & text color (#254, #122)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAppearanceStudio)
                        .padding(vertical = 4.dp),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.reader_appearance_entry_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = resolveReaderAppearanceSummaryText(
                                config = appearanceConfig,
                                isEinkMode = isEinkMode,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenAppearanceStudio,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag(ReaderTestTags.OPEN_APPEARANCE_STUDIO_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.reader_appearance_entry_action),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                HorizontalDivider()

                // 3-way global screen orientation selector (Auto / Portrait / Landscape)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.setting_screen_orientation_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val orientationScrollState = rememberScrollState()
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScrollFadeEdge(
                                scrollState = orientationScrollState,
                                fadeColor = containerColor,
                                isEink = isEinkMode,
                                einkIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
                            )
                            .horizontalScroll(orientationScrollState),
                    ) {
                        AppScreenOrientationMode.entries.forEach { mode ->
                            FilterChip(
                                selected = selectedScreenOrientationMode == mode,
                                onClick = { onSelectScreenOrientationMode(mode) },
                                label = { Text(stringResource(mode.labelResId), maxLines = 1, softWrap = false) },
                                modifier = Modifier.testTag("${ReaderTestTags.ORIENTATION_MODE_CHIP_PREFIX}${mode.name}"),
                            )
                        }
                    }
                    Text(
                        text = stringResource(
                            if (isOrientationSystemManaged) {
                                R.string.setting_screen_orientation_system_managed_note
                            } else {
                                R.string.setting_screen_orientation_reader_desc
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (isOrientationSystemManaged) {
                            Modifier.testTag(ReaderTestTags.ORIENTATION_SYSTEM_MANAGED_NOTE)
                        } else {
                            Modifier
                        },
                    )
                }

                HorizontalDivider()

                // Quiet progressive-disclosure entry for running header/footer & corner calibration (#257)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenCaptionCalibration)
                        .padding(vertical = 4.dp),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.reader_caption_layout_title),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = resolveReaderCaptionLayoutSummaryText(captionLayoutConfig),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (isContinuousScrollMode) {
                            Text(
                                text = stringResource(R.string.reader_caption_layout_scroll_mode_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenCaptionCalibration,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag(ReaderTestTags.OPEN_CAPTION_CALIBRATION_BUTTON),
                    ) {
                        Text(
                            text = stringResource(R.string.reader_caption_layout_adjust_action),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                HorizontalDivider()

                ReaderToggleSettingRow(
                    title = "音量键翻页",
                    subtitle = "单步不连跳，自动拦截系统音量弹窗",
                    checked = volumeKeyPagingEnabled,
                    switchTag = ReaderTestTags.SWITCH_VOLUME_KEYS,
                    onCheckedChange = onVolumeKeyPagingChanged,
                )
                ReaderToggleSettingRow(
                    title = "阅读时屏幕常亮",
                    subtitle = "仅在阅读器界面内保持屏幕唤醒",
                    checked = keepScreenOnEnabled,
                    switchTag = ReaderTestTags.SWITCH_KEEP_SCREEN_ON,
                    onCheckedChange = onKeepScreenOnChanged,
                )
            }
        }
    }
}

@Composable
internal fun TypographySliderRow(
    label: String,
    value: Int,
    baseRange: IntRange,
    absoluteMax: Int,
    sliderTag: String,
    isCapsuleMode: Boolean,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    var activeDragMax by remember(baseRange, absoluteMax) { mutableStateOf<Int?>(null) }
    val effectiveRange = resolveEffectiveTypographySliderRange(
        baseRange = baseRange,
        currentValue = value,
        absoluteMax = absoluteMax,
        lockedDragMax = if (isCapsuleMode) activeDragMax else null,
    )
    val min = effectiveRange.first
    val sliderMax = effectiveRange.last
    val maxStepperValue = maxOf(sliderMax, absoluteMax)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isCapsuleMode) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!isCapsuleMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        enabled = value > min,
                        onClick = {
                            activeDragMax = null
                            onValueChange((value - 1).coerceAtLeast(min))
                            onValueChangeFinished()
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("${sliderTag}_dec"),
                    ) {
                        Text(
                            text = "−",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (value > min) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                        )
                    }
                    IconButton(
                        enabled = value < maxStepperValue,
                        onClick = {
                            activeDragMax = null
                            onValueChange((value + 1).coerceAtMost(maxStepperValue))
                            onValueChangeFinished()
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .testTag("${sliderTag}_inc"),
                    ) {
                        Text(
                            text = "+",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (value < maxStepperValue) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                        )
                    }
                }
            }
        }
        Slider(
            value = value.coerceIn(min, sliderMax).toFloat(),
            valueRange = min.toFloat()..sliderMax.toFloat(),
            onValueChange = { rawFloat ->
                val lockedMax = activeDragMax ?: sliderMax
                activeDragMax = lockedMax
                onValueChange(rawFloat.roundToInt().coerceIn(min, lockedMax))
            },
            onValueChangeFinished = {
                activeDragMax = null
                onValueChangeFinished()
            },
            modifier = Modifier.testTag(sliderTag),
        )
    }
}

@Composable
internal fun ReaderToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    switchTag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(switchTag),
        )
    }
}

private data class SliderSpec(
    val value: Int,
    val baseRange: IntRange,
    val absoluteMax: Int,
    val unit: String,
    val tag: String,
)

private class PagerCoordinateSyncTracker(
    var revision: Long,
    var currentCid: Int,
    var currentSlotLoaded: Boolean,
    var prevPageCount: Int,
    var activeVirtualPageIndex: Int,
    var layoutConfig: ReaderLayoutConfig?,
    var lastRevisionWasPrevSlotTranslationOnly: Boolean = false,
    var wasScrollingAtExplicitReset: Boolean = false,
    var pendingPostSyncSettlePage: Int = -1,
    var pendingPostSyncShouldAnimate: Boolean = false,
)

private data class IdlePagerObservation(
    val settledPage: Int,
    val currentPage: Int,
    val hasStrandedOffset: Boolean,
    val isScrolling: Boolean,
    val coordinateRevision: Long,
)

private class InFlightStepTarget(
    var targetVirtualPage: Int,
    var coordinateRevision: Long,
)

/**
 * Suspends until a real (non-empty) viewport exists and returns its layout config.
 *
 * A pane is unmeasured (`0 x 0`) on its first frame and again for a frame or two while a
 * split-screen divider settles or a freeform window is collapsed. Opening a chapter against a
 * fabricated viewport would only have to be redone once real bounds arrive, so callers wait for them.
 */
private suspend fun awaitMeasuredLayoutConfig(
    currentLayoutConfig: () -> ReaderLayoutConfig?,
): ReaderLayoutConfig = snapshotFlow { currentLayoutConfig() }.filterNotNull().first()

/**
 * Whether [activity]'s window is in multi-window mode (split-screen, freeform / desktop windowing,
 * picture-in-picture), as reactive state.
 *
 * `Activity.isInMultiWindowMode` is a plain query, so it is read once here and kept current through
 * `OnMultiWindowModeChangedProvider`: the manifest's `configChanges` keeps the Activity alive across
 * split-screen entry and exit, so nothing else would tell Compose that the mode has changed.
 */
@Composable
internal fun rememberIsInMultiWindowMode(activity: Activity?): State<Boolean> {
    val isInMultiWindowMode = remember(activity) {
        mutableStateOf(activity?.isInMultiWindowMode == true)
    }
    DisposableEffect(activity) {
        val provider = activity as? OnMultiWindowModeChangedProvider
            ?: return@DisposableEffect onDispose { }
        val listener = Consumer<MultiWindowModeChangedInfo> { change ->
            isInMultiWindowMode.value = change.isInMultiWindowMode
        }
        provider.addOnMultiWindowModeChangedListener(listener)
        onDispose { provider.removeOnMultiWindowModeChangedListener(listener) }
    }
    return isInMultiWindowMode
}

/**
 * Everything the reader changes about its window's system bars while it is on screen.
 *
 * - **Fullscreen** ([apply] with `isInMultiWindowMode = false`): the reader owns the bars while
 *   keeping edge-to-edge layout (`decorFitsSystemWindows = false`) stable so showing/hiding system
 *   bars with the HUD overlays the canvas without resizing the window or reflowing text (#285).
 *   Both the status bar and navigation bar follow the HUD / lightbox visibility and take the
 *   reader-driven light/dark icon appearance.
 * - **Multi-window** ([apply] with `isInMultiWindowMode = true`): the system owns the bars, because
 *   hiding them clips the pane against its sibling app and makes the insets jitter on every focus
 *   change (#37). The reader releases them: both bars are shown again and the appearance it found
 *   on taking over is put back.
 * - [restore]: puts that appearance back for good when the reader leaves the composition.
 *
 * The found state is captured right before the first mutation of each takeover, so a
 * fullscreen -> multi-window -> fullscreen round trip ends up restoring the same state as a reader
 * that never left fullscreen.
 */
internal class ReaderSystemBars(private val window: Window?, private val view: View) {
    private val controller: WindowInsetsControllerCompat? =
        window?.let { WindowCompat.getInsetsController(it, view) }

    private var foundLightStatusBars: Boolean? = null
    private var foundLightNavigationBars: Boolean? = null
    private var foundSystemBarsBehavior: Int? = null
    private var foundNavigationBarContrastEnforced: Boolean? = null

    /** `true` while the reader owns the bars: since the last takeover and until the next release. */
    private var isTakenOver = false

    fun apply(
        isInMultiWindowMode: Boolean,
        shouldUseLightBars: Boolean,
        shouldShowStatusBar: Boolean,
        shouldShowNavigationBar: Boolean = false,
    ) {
        val insetsController = controller ?: return
        val hostWindow = window ?: return
        if (isInMultiWindowMode) {
            release(insetsController, hostWindow)
            return
        }
        if (!isTakenOver) {
            foundLightStatusBars = insetsController.isAppearanceLightStatusBars
            foundLightNavigationBars = insetsController.isAppearanceLightNavigationBars
            foundSystemBarsBehavior = insetsController.systemBarsBehavior
            foundNavigationBarContrastEnforced = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                hostWindow.isNavigationBarContrastEnforced
            } else {
                null
            }
            isTakenOver = true
        }
        // Keep edge-to-edge layout flags pinned on API < 30 (e.g. Android 9) so toggling 3-button
        // navigation bar visibility with the HUD overlays the reader without resizing the window
        // or reflowing paginated novel text (#285).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            WindowCompat.setDecorFitsSystemWindows(hostWindow, false)
        }
        insetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.isAppearanceLightStatusBars = shouldUseLightBars
        insetsController.isAppearanceLightNavigationBars = shouldUseLightBars
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            hostWindow.isNavigationBarContrastEnforced = false
        }
        // Hide bottom navigation bar during distraction-free reading, and reveal it alongside the
        // HUD / Artbook chrome so Android 9 / 3-button navigation users have instant Back/Home/Recents
        // access without triggering content reflow (#285).
        if (shouldShowNavigationBar) {
            insetsController.show(WindowInsetsCompat.Type.navigationBars())
        } else {
            insetsController.hide(WindowInsetsCompat.Type.navigationBars())
        }
        if (shouldShowStatusBar) {
            insetsController.show(WindowInsetsCompat.Type.statusBars())
        } else {
            insetsController.hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    /** Restores the pre-reader state when the reader leaves the composition. */
    fun restore() {
        val insetsController = controller ?: return
        val hostWindow = window ?: return
        release(insetsController, hostWindow)
    }

    /** Hands the bars back to the system. A no-op unless the reader currently owns them. */
    private fun release(insetsController: WindowInsetsControllerCompat, hostWindow: Window) {
        if (!isTakenOver) return
        isTakenOver = false
        val contrastEnforced = foundNavigationBarContrastEnforced
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && contrastEnforced != null) {
            hostWindow.isNavigationBarContrastEnforced = contrastEnforced
        }
        foundSystemBarsBehavior?.let { insetsController.systemBarsBehavior = it }
        foundLightStatusBars?.let { insetsController.isAppearanceLightStatusBars = it }
        foundLightNavigationBars?.let { insetsController.isAppearanceLightNavigationBars = it }
        insetsController.show(WindowInsetsCompat.Type.systemBars())
    }
}

internal fun isTtsAnchorVisibleOnReaderPage(
    page: ReaderPage,
    blockIndex: Int,
    startChar: Int,
): Boolean {
    if (blockIndex < 0) return true
    if (startChar >= 0) {
        val target = ReadingAnchor(paragraphIndex = blockIndex, charOffset = startChar)
        if (target >= page.startAnchor && target <= page.endAnchor) {
            return true
        }
    }
    return page.elements.any { el ->
        el !is ReaderPageElement.ImageSlot &&
            el.blockIndex == blockIndex &&
            (startChar < 0 || startChar in el.rawStartChar..el.rawEndChar)
    }
}

internal fun Context.findHostActivity(): Activity? {
    var cur: Context? = this
    while (cur is ContextWrapper) {
        if (cur is Activity) return cur
        cur = cur.baseContext
    }
    return null
}
