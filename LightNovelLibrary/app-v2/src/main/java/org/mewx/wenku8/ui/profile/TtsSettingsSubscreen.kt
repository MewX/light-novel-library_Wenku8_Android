package org.mewx.wenku8.ui.profile

import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryAlert
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mewx.wenku8.R
import org.mewx.wenku8.Wenku8V2Application
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.tts.AndroidKeystoreTtsSecretVault
import org.mewx.wenku8.tts.KnownTtsEngineCatalog
import org.mewx.wenku8.tts.LightNovelUtteranceSegmenter
import org.mewx.wenku8.tts.SharedPreferencesTtsRemoteUsageTracker
import org.mewx.wenku8.tts.TtsAudioCacheStats
import org.mewx.wenku8.tts.TtsAudioDiskLruCache
import org.mewx.wenku8.tts.TtsBackendType
import org.mewx.wenku8.tts.TtsDiagnosticReason
import org.mewx.wenku8.tts.TtsEngineCategory
import org.mewx.wenku8.tts.TtsEngineDescriptor
import org.mewx.wenku8.tts.TtsEngineDiscovery
import org.mewx.wenku8.tts.TtsGuidanceAction
import org.mewx.wenku8.tts.TtsGuidanceItem
import org.mewx.wenku8.tts.TtsInitResult
import org.mewx.wenku8.tts.TtsMediaSkipAction
import org.mewx.wenku8.tts.TtsPermissionHelper
import org.mewx.wenku8.tts.TtsPronunciationRuleCodec
import org.mewx.wenku8.tts.TtsRemoteAudioSynthesizer
import org.mewx.wenku8.tts.TtsRemoteUsageTracker
import org.mewx.wenku8.tts.TtsSecretStore
import org.mewx.wenku8.tts.TtsSettingsJumpTier
import org.mewx.wenku8.tts.TtsSystemIntents
import org.mewx.wenku8.tts.TtsVoiceDescriptor
import org.mewx.wenku8.tts.TtsVoiceGender
import org.mewx.wenku8.tts.TtsVoiceGenderClassifier
import org.mewx.wenku8.tts.toTtsPlaybackConfig
import org.mewx.wenku8.ui.components.Wenku8ModalBottomSheet
import org.mewx.wenku8.ui.reader.AndroidTextToSpeechEngineAdapter
import org.mewx.wenku8.ui.reader.ReaderTtsUiState
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter
import org.mewx.wenku8.ui.reader.TtsUtteranceItem
import org.mewx.wenku8.ui.theme.einkHairlineBorder
import java.util.Locale
import kotlin.math.roundToInt

/** Grouped TTS preference write callbacks threaded cleanly from MainActivity into settings UI. */
data class TtsPreferencesActions(
    val onBackendTypeChanged: (org.mewx.wenku8.tts.TtsBackendType) -> Unit = {},
    val onPreferredEngineChanged: (String) -> Unit = {},
    val onFallbackEngineChanged: (String) -> Unit = {},
    val onAutoFallbackChanged: (Boolean) -> Unit = {},
    val onPreferredVoiceChanged: (String) -> Unit = {},
    val onSpeechRateChanged: (Float) -> Unit = {},
    val onPitchChanged: (Float) -> Unit = {},
    val onDefaultSleepTimerChanged: (Int) -> Unit = {},
    val onFollowReadingPageChanged: (Boolean) -> Unit = {},
    val onPauseOnAudioFocusLossChanged: (Boolean) -> Unit = {},
    val onMediaSkipActionChanged: (TtsMediaSkipAction) -> Unit = {},
    val onTextCleaningChanged: (Boolean) -> Unit = {},
    val onPronunciationRulesChanged: (List<org.mewx.wenku8.tts.TtsPronunciationRule>) -> Unit = {},
    val onDualVoiceChanged: (Boolean) -> Unit = {},
    val onDialogueGenderDetectionChanged: (Boolean) -> Unit = {},
    val onDialogueFemaleVoiceChanged: (String) -> Unit = {},
    val onDialogueMaleVoiceChanged: (String) -> Unit = {},
    val onDialogueFemalePitchBoostChanged: (Float) -> Unit = {},
    val onRemoteProfileChanged: (org.mewx.wenku8.tts.TtsRemoteProfile) -> Unit = {},
    val onResetDefaults: () -> Unit = {},
)

/** Semantic UI test tags for Robolectric & instrumented TTS Settings screen tests. */
object TtsSettingsTestTags {
    const val PREVIEW_CARD = "tts_settings_preview_card"
    const val PREVIEW_PLAY_STOP_BUTTON = "tts_settings_preview_play_stop_button"
    const val PREVIEW_REFRESH_BUTTON = "tts_settings_preview_refresh_button"
    const val PREVIEW_EDIT_TEXT_TOGGLE = "tts_settings_preview_edit_text_toggle"
    const val PREVIEW_CUSTOM_TEXT_FIELD = "tts_settings_preview_custom_text_field"
    const val PREVIEW_RESET_TEXT_BUTTON = "tts_settings_preview_reset_text_button"
    const val FALLBACK_BANNER = "tts_settings_fallback_banner"
    const val PROBING_PROGRESS_BAR = "tts_settings_probing_progress_bar"
    const val ONBOARDING_CARD = "tts_settings_onboarding_card"
    const val ONBOARDING_ITEM_PREFIX = "tts_settings_onboarding_item_"
    const val ONBOARDING_ACTION_PREFIX = "tts_settings_onboarding_action_"
    const val MORE_ENGINES_ROW = "tts_settings_more_engines_row"
    const val MORE_ENGINES_SHEET = "tts_settings_more_engines_sheet"
    const val MORE_ENGINES_SHEET_CLOSE = "tts_settings_more_engines_sheet_close"
    const val MORE_ENGINES_SHEET_STATUS = "tts_settings_more_engines_sheet_status"
    const val ENGINE_AUTO_ROW = "tts_settings_engine_auto_row"
    const val ENGINE_ROW_PREFIX = "tts_settings_engine_row_"
    const val BACKEND_SYSTEM_CHIP = "tts_settings_backend_system_chip"
    const val BACKEND_REMOTE_CHIP = "tts_settings_backend_remote_chip"
    const val HELP_BACKEND_OVERVIEW_BUTTON = "tts_settings_help_backend_overview_button"
    const val HELP_REMOTE_PROVIDER_BUTTON = "tts_settings_help_remote_provider_button"
    const val HELP_DUAL_VOICE_BUTTON = "tts_settings_help_dual_voice_button"
    const val REMOTE_AZURE_GET_KEY_HELP_BUTTON = "tts_settings_remote_azure_get_key_help_button"
    const val HELP_GUIDE_SHEET = "tts_settings_help_guide_sheet"
    const val HELP_GUIDE_SHEET_CLOSE = "tts_settings_help_guide_sheet_close"
    const val REMOTE_PROVIDER_OPENAI_CHIP = "tts_settings_remote_provider_openai_chip"
    const val REMOTE_PROVIDER_AZURE_CHIP = "tts_settings_remote_provider_azure_chip"
    const val REMOTE_PROVIDER_LEGADO_CHIP = "tts_settings_remote_provider_legado_chip"
    const val REMOTE_PRESET_KOKORO_BUTTON = "tts_settings_remote_preset_kokoro"
    const val REMOTE_PRESET_AZURE_XIAOYI_BUTTON = "tts_settings_remote_preset_azure_xiaoyi"
    const val REMOTE_QUOTA_STATUS_TEXT = "tts_settings_remote_quota_status_text"
    const val REMOTE_QUOTA_LIMIT_PREFIX = "tts_settings_remote_quota_limit_"
    const val REMOTE_QUOTA_RESET_BUTTON = "tts_settings_remote_quota_reset_button"
    const val REMOTE_WIFI_ONLY_SWITCH = "tts_settings_remote_wifi_only_switch"
    const val REMOTE_API_KEY_FIELD = "tts_settings_remote_api_key_field"
    const val REMOTE_API_KEY_SAVE_BUTTON = "tts_settings_remote_api_key_save"
    const val REMOTE_API_KEY_CLEAR_BUTTON = "tts_settings_remote_api_key_clear"
    const val REMOTE_API_KEY_STATUS = "tts_settings_remote_api_key_status"
    const val REMOTE_LEGADO_JSON_FIELD = "tts_settings_remote_legado_json_field"
    const val REMOTE_LEGADO_IMPORT_BUTTON = "tts_settings_remote_legado_import_button"
    const val REMOTE_TEST_CONNECTION_BUTTON = "tts_settings_remote_test_connection_button"
    const val REMOTE_TEST_RESULT_TEXT = "tts_settings_remote_test_result_text"
    const val VOICE_CHINESE_ONLY_CHIP = "tts_settings_voice_chinese_only_chip"
    const val VOICE_OFFLINE_ONLY_CHIP = "tts_settings_voice_offline_only_chip"
    const val VOICE_GENDER_ALL_CHIP = "tts_settings_voice_gender_all_chip"
    const val VOICE_GENDER_FEMALE_CHIP = "tts_settings_voice_gender_female_chip"
    const val VOICE_GENDER_MALE_CHIP = "tts_settings_voice_gender_male_chip"
    const val VOICE_AUTO_ROW = "tts_settings_voice_auto_row"
    const val VOICE_ROW_PREFIX = "tts_settings_voice_row_"
    const val VOICE_PREVIEW_PREFIX = "tts_settings_voice_preview_"
    const val DUAL_VOICE_SWITCH = "tts_settings_dual_voice_switch"
    const val CUTE_FEMALE_RECOMMEND_BUTTON = "tts_settings_cute_female_recommend_button"
    const val DIALOGUE_GENDER_DETECT_SWITCH = "tts_settings_dialogue_gender_detect_switch"
    const val FEMALE_PITCH_BOOST_SLIDER = "tts_settings_female_pitch_boost_slider"
    const val TEXT_CLEANING_SWITCH = "tts_settings_text_cleaning_switch"
    const val PRONUNCIATION_DICT_ROW = "tts_settings_pronunciation_dict_row"
    const val PRONUNCIATION_DICT_SHEET = "tts_settings_pronunciation_dict_sheet"
    const val PRONUNCIATION_LOAD_PRESETS_BUTTON = "tts_settings_pronunciation_load_presets"
    const val PRONUNCIATION_ADD_PATTERN_FIELD = "tts_settings_pronunciation_add_pattern"
    const val PRONUNCIATION_ADD_REPLACEMENT_FIELD = "tts_settings_pronunciation_add_replacement"
    const val PRONUNCIATION_ADD_SUBMIT_BUTTON = "tts_settings_pronunciation_add_submit"
    const val AUTO_FALLBACK_SWITCH = "tts_settings_auto_fallback_switch"
    const val SPEECH_RATE_SLIDER = "tts_settings_speech_rate_slider"
    const val PITCH_SLIDER = "tts_settings_pitch_slider"
    const val SLEEP_TIMER_CHIP_PREFIX = "tts_settings_sleep_timer_"
    const val FOLLOW_PAGE_SWITCH = "tts_settings_follow_page_switch"
    const val AUDIO_FOCUS_SWITCH = "tts_settings_audio_focus_switch"
    const val MEDIA_SKIP_SENTENCE_CHIP = "tts_settings_media_skip_sentence_chip"
    const val MEDIA_SKIP_CHAPTER_CHIP = "tts_settings_media_skip_chapter_chip"
    const val NOTIFICATION_PERMISSION_WARNING_ROW = "tts_settings_notification_permission_warning_row"
    const val APP_BATTERY_SETTINGS_ROW = "tts_settings_app_battery_settings_row"
    const val OPEN_SYSTEM_SETTINGS_ROW = "tts_settings_open_system_settings_row"
    const val DOWNLOAD_VOICE_DATA_ROW = "tts_settings_download_voice_data_row"
    const val CLEAR_AUDIO_CACHE_ROW = "tts_settings_clear_audio_cache_row"
    const val CLEAR_AUDIO_CACHE_BUTTON = "tts_settings_clear_audio_cache_button"
    const val OEM_KEEPALIVE_CARD = "tts_settings_oem_keepalive_card"
    const val RESET_DEFAULTS_ROW = "tts_settings_reset_defaults_row"
}

/**
 * Full Material 3 Expressive TTS settings & audition screen (`docs/designs/v2/tts/README.md`).
 *
 * Includes:
 * 1. Live engine health + light-novel voice preview card (SC/TC default sample + custom text)
 * 2. Channel-aware (`playstore` vs `default`) free/official onboarding card when engines are missing
 * 3. Installed engine discovery (standard Android `TTS_SERVICE` + open-source plugins) & voice picker
 *    with per-voice inline audition
 * 4. Multi-level fallback configuration (toggle + backup engine)
 * 5. Playback preferences (rate, pitch, default sleep timer, page follow, audio focus)
 * 6. System tools (download voice pack, 4-tier safe jump to system TTS settings, OEM keep-alive tips)
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun TtsSettingsBody(
    preferences: Wenku8UserPreferences,
    horizontalPadding: Dp,
    isPlayStoreChannel: Boolean,
    ttsPreferencesActions: TtsPreferencesActions,
    modifier: Modifier = Modifier,
    speechEngineAdapterFactory: ((Context) -> SpeechEngineAdapter)? = null,
    installedEnginesProvider: ((Context) -> List<TtsEngineDescriptor>)? = null,
    guidanceActionHandler: ((Context, TtsGuidanceAction) -> Boolean)? = null,
    onBeforePreviewSpeak: () -> Unit = {},
    notificationsEnabledProvider: ((Context) -> Boolean)? = null,
    onOpenNotificationSettings: ((Context) -> Boolean)? = null,
    onOpenAppDetailsSettings: ((Context) -> Boolean)? = null,
    manufacturerOverride: String? = null,
    secretStore: TtsSecretStore? = null,
    remoteSynthesizer: TtsRemoteAudioSynthesizer? = null,
    usageTracker: TtsRemoteUsageTracker? = null,
    audioCache: TtsAudioDiskLruCache? = null,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val resolvedSecretStore = remember(secretStore) {
        secretStore
            ?: (appContext as? Wenku8V2Application)?.appContainer?.ttsSecretStore
            ?: AndroidKeystoreTtsSecretVault(appContext)
    }
    val resolvedRemoteSynthesizer = remember(remoteSynthesizer) {
        remoteSynthesizer
            ?: (appContext as? Wenku8V2Application)?.appContainer?.ttsRemoteAudioSynthesizer
    }
    val resolvedUsageTracker = remember(usageTracker) {
        usageTracker
            ?: (appContext as? Wenku8V2Application)?.appContainer?.ttsRemoteUsageTracker
            ?: SharedPreferencesTtsRemoteUsageTracker(appContext)
    }
    val resolvedAudioCache = remember(audioCache) {
        audioCache
            ?: (appContext as? Wenku8V2Application)?.appContainer?.ttsAudioDiskLruCache
            ?: TtsAudioDiskLruCache(java.io.File(appContext.cacheDir, TtsAudioDiskLruCache.CACHE_SUBDIR))
    }
    var audioCacheRevision by remember { mutableIntStateOf(0) }
    var isClearingAudioCache by remember { mutableStateOf(false) }
    var audioCacheStats by remember {
        mutableStateOf(
            TtsAudioCacheStats(
                fileCount = 0,
                totalBytes = 0L,
                maxBytes = TtsAudioDiskLruCache.DEFAULT_MAX_BYTES,
            ),
        )
    }
    val adapter = remember(speechEngineAdapterFactory) {
        speechEngineAdapterFactory?.invoke(appContext)
            ?: (appContext as? Wenku8V2Application)?.appContainer?.createTtsSpeechEngineAdapter()
            ?: AndroidTextToSpeechEngineAdapter(appContext)
    }
    DisposableEffect(adapter) {
        onDispose { adapter.shutdown() }
    }

    var refreshEpoch by remember { mutableIntStateOf(0) }
    var secretRevision by remember { mutableIntStateOf(0) }
    var usageRevision by remember { mutableIntStateOf(0) }
    var activeHelpTopic by remember { mutableStateOf<TtsHelpTopic?>(null) }
    var installedEngines by remember {
        mutableStateOf(
            installedEnginesProvider?.invoke(appContext) ?: emptyList(),
        )
    }
    var isProbing by remember { mutableStateOf(true) }
    var initResult by remember { mutableStateOf<TtsInitResult?>(null) }
    var isPreviewSpeaking by remember { mutableStateOf(false) }
    var previewingVoiceName by remember { mutableStateOf<String?>(null) }
    var actionFeedbackMessage by remember { mutableStateOf<String?>(null) }
    var pendingPreviewQueue by remember { mutableStateOf<List<TtsUtteranceItem>>(emptyList()) }
    var activePreviewQueueIdx by remember { mutableIntStateOf(0) }

    val defaultSample = remember(preferences.appLanguage, preferences.ttsDualVoiceEnabled) {
        if (preferences.ttsDualVoiceEnabled) {
            KnownTtsEngineCatalog.defaultDualVoiceSampleText(preferences.appLanguage)
        } else {
            KnownTtsEngineCatalog.defaultLightNovelSampleText(preferences.appLanguage)
        }
    }
    var customSampleText by rememberSaveable(preferences.appLanguage, preferences.ttsDualVoiceEnabled) {
        mutableStateOf(defaultSample)
    }
    var isEditingPreviewText by rememberSaveable { mutableStateOf(false) }
    var filterChineseOnly by rememberSaveable { mutableStateOf(true) }
    var filterOfflineOnly by rememberSaveable { mutableStateOf(false) }
    var filterGenderName by rememberSaveable { mutableStateOf("ALL") }
    var showAllVoices by rememberSaveable { mutableStateOf(false) }
    var isMoreEnginesSheetOpen by rememberSaveable { mutableStateOf(false) }
    var isDictionarySheetOpen by rememberSaveable { mutableStateOf(false) }
    var lastLaunchedGuidanceId by remember { mutableStateOf<String?>(null) }
    var sheetStatusFeedback by remember { mutableStateOf<String?>(null) }
    var previewUtteranceSeq by remember { mutableIntStateOf(0) }

    fun showTransientFeedback(message: String) {
        actionFeedbackMessage = message
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    // Automatically re-scan engines when returning from Play Store or System Settings!
    var hasPassedFirstResume by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (hasPassedFirstResume) {
            refreshEpoch++
        } else {
            hasPassedFirstResume = true
        }
    }

    LaunchedEffect(resolvedAudioCache, refreshEpoch, audioCacheRevision) {
        audioCacheStats = withContext(Dispatchers.IO) {
            resolvedAudioCache.inspectStats()
        }
    }

    val effectiveConfig = remember(preferences) { preferences.toTtsPlaybackConfig() }

    fun speakPreviewQueueItem(index: Int, queue: List<TtsUtteranceItem>) {
        val item = queue.getOrNull(index)
        if (item == null) {
            isPreviewSpeaking = false
            previewingVoiceName = null
            pendingPreviewQueue = emptyList()
            return
        }
        val voices = initResult?.availableVoices.orEmpty()
        val resolvedVoice = TtsVoiceGenderClassifier.resolveVoiceNameForRole(
            role = item.speechRole,
            availableVoices = voices,
            config = effectiveConfig,
            appLanguage = preferences.appLanguage,
            isNetworkAvailable = true,
        )
        val resolvedPitch = TtsVoiceGenderClassifier.resolvePitchForRole(
            role = item.speechRole,
            config = effectiveConfig,
            resolvedVoiceName = resolvedVoice,
            activeNarratorVoiceName = initResult?.activeVoiceName.orEmpty().ifBlank { preferences.ttsPreferredVoiceName },
        )
        previewUtteranceSeq += 1
        val utteranceId = "wk8_tts_preview_$previewUtteranceSeq"
        val started = adapter.speakUtterance(
            item = item,
            utteranceId = utteranceId,
            voiceNameOverride = resolvedVoice,
            pitchOverride = resolvedPitch,
            speechRate = preferences.ttsSpeechRate,
        )
        if (started) {
            activePreviewQueueIdx = index
            isPreviewSpeaking = true
            previewingVoiceName = null
        } else {
            isPreviewSpeaking = false
            pendingPreviewQueue = emptyList()
            showTransientFeedback("启动试听失败，请检查所选语音引擎状态")
        }
    }

    LaunchedEffect(
        refreshEpoch,
        secretRevision,
        preferences.appLanguage,
        preferences.ttsBackendType,
        preferences.ttsPreferredEnginePackage,
        preferences.ttsFallbackEnginePackage,
        preferences.ttsAutoFallbackEnabled,
        preferences.ttsPreferredVoiceName,
        preferences.ttsRemoteProfileJson,
    ) {
        isProbing = true
        isPreviewSpeaking = false
        previewingVoiceName = null
        pendingPreviewQueue = emptyList()
        installedEngines = if (installedEnginesProvider != null) {
            installedEnginesProvider.invoke(appContext)
        } else {
            withContext(Dispatchers.IO) {
                TtsEngineDiscovery.discoverInstalledEngines(appContext)
            }
        }
        adapter.initializeConfigured(
            appLanguage = preferences.appLanguage,
            config = effectiveConfig,
            excludedEnginePackages = emptySet(),
            onInitialized = { result ->
                coroutineScope.launch {
                    isProbing = false
                    initResult = result
                    if (result.success) {
                        adapter.setSpeechRate(preferences.ttsSpeechRate)
                        adapter.setPitch(preferences.ttsPitch)
                    }
                }
            },
            onUtteranceStarted = {
                coroutineScope.launch { isPreviewSpeaking = true }
            },
            onUtteranceDone = {
                coroutineScope.launch {
                    val queue = pendingPreviewQueue
                    val nextIdx = activePreviewQueueIdx + 1
                    if (queue.isNotEmpty() && nextIdx < queue.size) {
                        speakPreviewQueueItem(nextIdx, queue)
                    } else {
                        isPreviewSpeaking = false
                        previewingVoiceName = null
                        pendingPreviewQueue = emptyList()
                    }
                }
            },
            onUtteranceError = {
                coroutineScope.launch {
                    isPreviewSpeaking = false
                    previewingVoiceName = null
                    pendingPreviewQueue = emptyList()
                    showTransientFeedback("试听播放失败，请尝试切换其他音色或引擎")
                }
            },
        )
    }

    // Apply live rate / pitch changes immediately to the bound preview adapter.
    LaunchedEffect(preferences.ttsSpeechRate, preferences.ttsPitch, initResult?.success) {
        if (initResult?.success == true) {
            adapter.setSpeechRate(preferences.ttsSpeechRate)
            adapter.setPitch(preferences.ttsPitch)
        }
    }

    fun startPreview(voiceOverride: String? = null) {
        if (initResult?.success != true) {
            showTransientFeedback(initResult?.diagnosticMessage ?: "当前暂无可用的中文语音引擎")
            return
        }
        // Pause any live background reading session first so two TTS bindings don't fight over the engine.
        onBeforePreviewSpeak()
        val textToSpeak = customSampleText.trim().ifBlank { defaultSample }
        actionFeedbackMessage = null

        if (voiceOverride == null && preferences.ttsDualVoiceEnabled) {
            val segmented = LightNovelUtteranceSegmenter.segmentParagraph(
                raw = textToSpeak,
                blockIndex = 0,
                bookAid = 0,
                config = effectiveConfig,
            ).mapIndexed { idx, seg ->
                TtsUtteranceItem(
                    utteranceIndex = idx,
                    blockIndex = seg.blockIndex,
                    text = seg.displayText,
                    spokenText = seg.spokenText,
                    startChar = seg.startChar,
                    endChar = seg.endChar,
                    speechRole = seg.speechRole,
                )
            }
            if (segmented.isNotEmpty()) {
                pendingPreviewQueue = segmented
                speakPreviewQueueItem(0, segmented)
                return
            }
        }

        pendingPreviewQueue = emptyList()
        adapter.setSpeechRate(preferences.ttsSpeechRate)
        adapter.setPitch(preferences.ttsPitch)
        previewUtteranceSeq += 1
        val utteranceId = "wk8_tts_preview_$previewUtteranceSeq"
        val started = adapter.speakWithVoiceOverride(
            text = textToSpeak,
            utteranceId = utteranceId,
            voiceNameOverride = voiceOverride,
        )
        if (started) {
            isPreviewSpeaking = true
            previewingVoiceName = voiceOverride
        } else {
            isPreviewSpeaking = false
            previewingVoiceName = null
            showTransientFeedback("启动试听失败，请检查所选语音引擎状态")
        }
    }

    fun stopPreview() {
        pendingPreviewQueue = emptyList()
        adapter.stop()
        isPreviewSpeaking = false
        previewingVoiceName = null
    }

    val manufacturer = manufacturerOverride ?: Build.MANUFACTURER.orEmpty()
    val oemGuidance = remember(manufacturer) { TtsSystemIntents.buildOemGuidance(manufacturer) }
    val currentDiagnostic = initResult?.diagnosticReason ?: TtsDiagnosticReason.NONE
    val isEngineReady = initResult?.success == true
    val activeEnginePkg = initResult?.activeEnginePackage.orEmpty()
    val guidanceItems = remember(
        isPlayStoreChannel,
        installedEngines,
        activeEnginePkg,
        currentDiagnostic,
        manufacturer,
    ) {
        TtsSystemIntents.buildChannelGuidanceOptions(
            isPlayStoreChannel = isPlayStoreChannel,
            installedEngines = installedEngines,
            activeEnginePackage = activeEnginePkg,
            diagnosticReason = currentDiagnostic,
            manufacturer = manufacturer,
        )
    }

    val handleGuidanceAction: (String?, TtsGuidanceAction) -> Unit = { itemId, action ->
        val channelTag = if (isPlayStoreChannel) "playstore" else "default"
        org.mewx.wenku8.util.AnalyticsTracker.logTtsOnboardingAction(
            channel = channelTag,
            action = itemId?.takeIf { it.isNotBlank() } ?: action::class.simpleName.orEmpty(),
        )
        val ok = guidanceActionHandler?.invoke(context, action)
            ?: TtsSystemIntents.executeGuidanceAction(context, action)
        if (ok) {
            lastLaunchedGuidanceId = itemId
            val feedback = TtsSystemIntents.describeActionLaunchFeedback(action)
            sheetStatusFeedback = feedback
            showTransientFeedback(feedback)
        } else {
            val failMsg = "无法直接打开目标界面，请手动前往：${oemGuidance.settingsPathHint}"
            sheetStatusFeedback = failMsg
            showTransientFeedback(failMsg)
        }
    }

    val allVoices = initResult?.availableVoices.orEmpty()
    val filteredVoices = remember(allVoices, filterChineseOnly, filterOfflineOnly, filterGenderName) {
        allVoices.filter { voice ->
            (!filterChineseOnly || voice.isChinese) &&
                (!filterOfflineOnly || !voice.isNetworkRequired) &&
                when (filterGenderName) {
                    "FEMALE" -> voice.gender == TtsVoiceGender.FEMALE
                    "MALE" -> voice.gender == TtsVoiceGender.MALE
                    else -> true
                }
        }
    }
    val visibleVoices = if (showAllVoices) filteredVoices else filteredVoices.take(8)
    val backupCandidates = remember(installedEngines, preferences.ttsPreferredEnginePackage) {
        installedEngines.filter {
            !it.isKnownUnsupportedChinese &&
                it.packageName != preferences.ttsPreferredEnginePackage.trim()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag(ProfileStudioTestTags.SUBSCREEN_LIST),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 16.dp,
                bottom = 84.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
        // 1. Top Live Engine Status & Light-Novel Voice Preview Card
        item(key = "tts_preview_card") {
            TtsStatusAndPreviewCard(
                isProbing = isProbing,
                installedEngineCount = installedEngines.size,
                initResult = initResult,
                isPreviewSpeaking = isPreviewSpeaking,
                sampleText = customSampleText,
                isEditingSampleText = isEditingPreviewText,
                speechRate = preferences.ttsSpeechRate,
                pitch = preferences.ttsPitch,
                feedbackMessage = actionFeedbackMessage,
                onToggleEditSample = { isEditingPreviewText = !isEditingPreviewText },
                onSampleTextChanged = { customSampleText = it },
                onResetSampleText = { customSampleText = defaultSample },
                onTogglePlayStop = {
                    if (isPreviewSpeaking) stopPreview() else startPreview(voiceOverride = null)
                },
                onRefresh = {
                    stopPreview()
                    actionFeedbackMessage = null
                    refreshEpoch++
                },
            )
        }

        // 2. Auto-surfaced Channel-Aware Free/Official Onboarding Card when TTS is unavailable
        if (!isProbing && !isEngineReady) {
            item(key = "tts_onboarding_urgent") {
                TtsChannelOnboardingCard(
                    isPlayStoreChannel = isPlayStoreChannel,
                    isUrgent = true,
                    items = guidanceItems,
                    lastLaunchedId = lastLaunchedGuidanceId,
                    onActionClicked = { item -> handleGuidanceAction(item.id, item.action) },
                )
            }
        }

        // 2.5 Synthesis Backend Selector (System/Offline vs Free Remote/Self-Hosted AI TTS)
        item(key = "tts_section_backend_selector") {
            TtsBackendSelectorSection(
                activeBackend = preferences.ttsBackendType,
                onSelectBackend = { backend ->
                    stopPreview()
                    ttsPreferencesActions.onBackendTypeChanged(backend)
                },
                onOpenHelp = { activeHelpTopic = TtsHelpTopic.OVERVIEW_COMPARE },
            )
        }

        // 3. Remote Provider Config OR Local Installed Engine Picker
        if (preferences.ttsBackendType == TtsBackendType.FREE_REMOTE_OR_SELF_HOSTED) {
            ttsRemoteProviderConfigItems(
                preferences = preferences,
                secretStore = resolvedSecretStore,
                secretRevision = secretRevision,
                remoteSynthesizer = resolvedRemoteSynthesizer,
                usageTracker = resolvedUsageTracker,
                usageRevision = usageRevision,
                onProfileChanged = { updatedProfile ->
                    stopPreview()
                    ttsPreferencesActions.onRemoteProfileChanged(updatedProfile)
                },
                onApplyCuteFemalePreset = { preset ->
                    stopPreview()
                    ttsPreferencesActions.onRemoteProfileChanged(preset)
                    ttsPreferencesActions.onDualVoiceChanged(true)
                    ttsPreferencesActions.onDialogueGenderDetectionChanged(true)
                },
                onSecretMutated = { secretRevision++ },
                onUsageMutated = { usageRevision++ },
                onOpenHelpTopic = { activeHelpTopic = it },
                onFeedback = { showTransientFeedback(it) },
            )
        } else {
        item(key = "tts_section_engines") {
            ProfileSegmentedListSection(title = "语音引擎与失效回退") {
                val engineRowCount = installedEngines.size + 1
                // Auto-select row
                val isAutoSelected = preferences.ttsPreferredEnginePackage.isBlank()
                ProfileSegmentedSettingRow(
                    index = 0,
                    count = engineRowCount,
                    icon = Icons.Outlined.AutoAwesome,
                    title = "自动优选可用中文引擎",
                    subtitle = if (isAutoSelected && isEngineReady) {
                        "当前自动匹配：${initResult?.activeEngineLabel.orEmpty()}"
                    } else {
                        "按官方插件 / Google / 开源离线 / 系统自带顺序智能匹配"
                    },
                    highlighted = isAutoSelected,
                    onClick = {
                        stopPreview()
                        ttsPreferencesActions.onPreferredEngineChanged("")
                    },
                    trailingContent = {
                        RadioButton(
                            selected = isAutoSelected,
                            onClick = {
                                stopPreview()
                                ttsPreferencesActions.onPreferredEngineChanged("")
                            },
                        )
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.ENGINE_AUTO_ROW),
                )

                installedEngines.forEachIndexed { idx, engine ->
                    val isSelected = preferences.ttsPreferredEnginePackage == engine.packageName
                    val isCurrentlyActive = activeEnginePkg == engine.packageName && isEngineReady
                    val badgeText = categoryBadgeLabel(engine.category)
                    val subtitleParts = buildList {
                        add(badgeText)
                        if (engine.isSystemDefault) add("系统默认")
                        if (isCurrentlyActive) add("正在使用")
                        engine.compatibilityHint?.let { add(it) }
                    }
                    ProfileSegmentedSettingRow(
                        index = idx + 1,
                        count = engineRowCount,
                        icon = if (engine.isKnownUnsupportedChinese) {
                            Icons.Outlined.ErrorOutline
                        } else {
                            Icons.Outlined.GraphicEq
                        },
                        title = engine.displayName,
                        subtitle = subtitleParts.joinToString(" · "),
                        highlighted = isSelected,
                        onClick = {
                            stopPreview()
                            ttsPreferencesActions.onPreferredEngineChanged(engine.packageName)
                        },
                        trailingContent = {
                            RadioButton(
                                selected = isSelected,
                                onClick = {
                                    stopPreview()
                                    ttsPreferencesActions.onPreferredEngineChanged(engine.packageName)
                                },
                            )
                        },
                        modifier = Modifier.testTag("${TtsSettingsTestTags.ENGINE_ROW_PREFIX}${engine.packageName}"),
                    )
                }
            }
        }
        }

        // 4. Fallback Controls (Auto-Fallback Toggle + Backup Engine Selector)
        item(key = "tts_section_fallback") {
            ProfileSegmentedListSection(title = "音源失效回退策略") {
                val hasBackupChoices = preferences.ttsAutoFallbackEnabled && backupCandidates.isNotEmpty()
                val totalRows = if (hasBackupChoices) 2 else 1
                ProfileSegmentedSwitchRow(
                    index = 0,
                    count = totalRows,
                    icon = Icons.Outlined.SwapHoriz,
                    title = "音源失效时自动回退",
                    subtitle = "首选引擎初始化失败、缺中文包或连续报错时，自动热切换至备用引擎并续播当前句",
                    checked = preferences.ttsAutoFallbackEnabled,
                    onCheckedChange = { enabled ->
                        org.mewx.wenku8.util.AnalyticsTracker.logTtsSettingChange(
                            setting = "auto_fallback",
                            value = enabled.toString(),
                        )
                        ttsPreferencesActions.onAutoFallbackChanged(enabled)
                    },
                    switchTestTag = TtsSettingsTestTags.AUTO_FALLBACK_SWITCH,
                )
                if (hasBackupChoices) {
                    ProfileSegmentedSettingRow(
                        index = 1,
                        count = totalRows,
                        icon = Icons.Outlined.Hearing,
                        title = "优先备用引擎",
                        subtitle = if (preferences.ttsFallbackEnginePackage.isBlank()) {
                            "自动按优先级尝试下一个可用中文引擎"
                        } else {
                            KnownTtsEngineCatalog.describe(preferences.ttsFallbackEnginePackage).displayName
                        },
                        bottomContent = {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(
                                    selected = preferences.ttsFallbackEnginePackage.isBlank(),
                                    onClick = { ttsPreferencesActions.onFallbackEngineChanged("") },
                                    label = { Text("自动轮询", maxLines = 1) },
                                )
                                backupCandidates.forEach { candidate ->
                                    FilterChip(
                                        selected = preferences.ttsFallbackEnginePackage == candidate.packageName,
                                        onClick = {
                                            ttsPreferencesActions.onFallbackEngineChanged(candidate.packageName)
                                        },
                                        label = {
                                            Text(
                                                text = candidate.displayName,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        }

        // 5. Voice Picker with Per-Voice Inline Audition
        if (isEngineReady && allVoices.isNotEmpty()) {
            item(key = "tts_section_voices") {
                ProfileSegmentedListSection(title = "朗读音色（支持行内试听）") {
                    val rowCount = visibleVoices.size + 2 + if (filteredVoices.size > 8) 1 else 0
                    // Filter bar row
                    ProfileSegmentedSettingRow(
                        index = 0,
                        count = rowCount,
                        icon = Icons.Outlined.Tune,
                        title = "音色筛选",
                        subtitle = "共发现 ${allVoices.size} 个音色，当前匹配 ${filteredVoices.size} 个",
                        bottomContent = {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                FilterChip(
                                    selected = filterChineseOnly,
                                    onClick = { filterChineseOnly = !filterChineseOnly },
                                    label = { Text("仅中文音色") },
                                    modifier = Modifier.testTag(TtsSettingsTestTags.VOICE_CHINESE_ONLY_CHIP),
                                )
                                FilterChip(
                                    selected = filterOfflineOnly,
                                    onClick = { filterOfflineOnly = !filterOfflineOnly },
                                    label = { Text("仅离线可用") },
                                    modifier = Modifier.testTag(TtsSettingsTestTags.VOICE_OFFLINE_ONLY_CHIP),
                                )
                                FilterChip(
                                    selected = filterGenderName == "ALL",
                                    onClick = { filterGenderName = "ALL" },
                                    label = { Text("全部性别") },
                                    modifier = Modifier.testTag(TtsSettingsTestTags.VOICE_GENDER_ALL_CHIP),
                                )
                                FilterChip(
                                    selected = filterGenderName == "FEMALE",
                                    onClick = { filterGenderName = "FEMALE" },
                                    label = { Text("女声") },
                                    modifier = Modifier.testTag(TtsSettingsTestTags.VOICE_GENDER_FEMALE_CHIP),
                                )
                                FilterChip(
                                    selected = filterGenderName == "MALE",
                                    onClick = { filterGenderName = "MALE" },
                                    label = { Text("男声") },
                                    modifier = Modifier.testTag(TtsSettingsTestTags.VOICE_GENDER_MALE_CHIP),
                                )
                            }
                        },
                    )

                    // Auto voice row
                    val isAutoVoice = preferences.ttsPreferredVoiceName.isBlank()
                    ProfileSegmentedSettingRow(
                        index = 1,
                        count = rowCount,
                        icon = Icons.Outlined.CheckCircle,
                        title = "自动选择最佳中文音色",
                        subtitle = "跟随简繁语言自动匹配，断网时优先使用离线音色",
                        highlighted = isAutoVoice,
                        onClick = {
                            stopPreview()
                            ttsPreferencesActions.onPreferredVoiceChanged("")
                        },
                        trailingContent = {
                            RadioButton(
                                selected = isAutoVoice,
                                onClick = {
                                    stopPreview()
                                    ttsPreferencesActions.onPreferredVoiceChanged("")
                                },
                            )
                        },
                        modifier = Modifier.testTag(TtsSettingsTestTags.VOICE_AUTO_ROW),
                    )

                    visibleVoices.forEachIndexed { idx, voice ->
                        val isSelected = preferences.ttsPreferredVoiceName == voice.name
                        val isThisPreviewing = isPreviewSpeaking && previewingVoiceName == voice.name
                        ProfileSegmentedSettingRow(
                            index = idx + 2,
                            count = rowCount,
                            icon = Icons.AutoMirrored.Outlined.VolumeUp,
                            title = voice.displayLabel,
                            subtitle = if (voice.isCuteFemaleStyle) {
                                "轻小说推荐 · 甜美女声 · ${voice.name}"
                            } else {
                                voice.name
                            },
                            highlighted = isSelected,
                            onClick = {
                                ttsPreferencesActions.onPreferredVoiceChanged(voice.name)
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            if (isThisPreviewing) {
                                                stopPreview()
                                            } else {
                                                startPreview(voiceOverride = voice.name)
                                            }
                                        },
                                        modifier = Modifier.testTag(
                                            "${TtsSettingsTestTags.VOICE_PREVIEW_PREFIX}${voice.name}",
                                        ),
                                    ) {
                                        Icon(
                                            imageVector = if (isThisPreviewing) {
                                                Icons.Outlined.Stop
                                            } else {
                                                Icons.Outlined.PlayArrow
                                            },
                                            contentDescription = if (isThisPreviewing) "停止试听" else "试听该音色",
                                        )
                                    }
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = {
                                            ttsPreferencesActions.onPreferredVoiceChanged(voice.name)
                                        },
                                    )
                                }
                            },
                            modifier = Modifier.testTag("${TtsSettingsTestTags.VOICE_ROW_PREFIX}${voice.name}"),
                        )
                    }

                    if (filteredVoices.size > 8) {
                        ProfileSegmentedSettingRow(
                            index = rowCount - 1,
                            count = rowCount,
                            icon = Icons.Outlined.Tune,
                            title = if (showAllVoices) {
                                "收起部分音色"
                            } else {
                                "展开全部 ${filteredVoices.size} 个音色"
                            },
                            onClick = { showAllVoices = !showAllVoices },
                        )
                    }
                }
            }
        }

        // 5.5 Light-Novel Dual-Voice (Narration / Dialogue) & Gender Recognition Section
        item(key = "tts_section_dual_voice") {
            TtsDualVoiceAndGenderSection(
                preferences = preferences,
                availableVoices = allVoices,
                ttsPreferencesActions = ttsPreferencesActions,
                onOpenHelp = { activeHelpTopic = TtsHelpTopic.DUAL_VOICE_GENDER },
                onFeedback = { showTransientFeedback(it) },
            )
        }

        // 5.6 Light-Novel Text Cleaning & Pronunciation Replacement Dictionary
        item(key = "tts_section_text_cleaning") {
            TtsTextCleaningAndDictionarySection(
                preferences = preferences,
                onTextCleaningChanged = ttsPreferencesActions.onTextCleaningChanged,
                onOpenDictionarySheet = { isDictionarySheetOpen = true },
            )
        }

        // 6. Playback Parameters & Sleep Timer Section
        item(key = "tts_section_playback") {
            ProfileSegmentedListSection(title = "朗读参数与定时偏好") {
                val formattedRate = formatOneOrTwoDecimals(preferences.ttsSpeechRate)
                val formattedPitch = formatOneOrTwoDecimals(preferences.ttsPitch)
                val playbackRowCount = 6

                ProfileSegmentedSettingRow(
                    index = 0,
                    count = playbackRowCount,
                    icon = Icons.Outlined.Speed,
                    title = "默认朗读语速：${formattedRate}x",
                    subtitle = "部分国产引擎会自动钳制到稳定语速区间（0.6x–2.0x）",
                    bottomContent = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            @Suppress("DEPRECATION")
                            Slider(
                                value = preferences.ttsSpeechRate,
                                onValueChange = { raw ->
                                    val snapped = (raw * 20f).roundToInt() / 20f
                                    ttsPreferencesActions.onSpeechRateChanged(snapped)
                                },
                                valueRange = Wenku8UserPreferences.MIN_TTS_SPEECH_RATE..Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag(TtsSettingsTestTags.SPEECH_RATE_SLIDER),
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ReaderTtsUiState.SUPPORTED_SPEECH_RATES.forEach { preset ->
                                    val selected = kotlin.math.abs(preferences.ttsSpeechRate - preset) < 0.03f
                                    FilterChip(
                                        selected = selected,
                                        onClick = { ttsPreferencesActions.onSpeechRateChanged(preset) },
                                        label = { Text("${formatOneOrTwoDecimals(preset)}x") },
                                    )
                                }
                            }
                        }
                    },
                )

                ProfileSegmentedSettingRow(
                    index = 1,
                    count = playbackRowCount,
                    icon = Icons.Outlined.Tune,
                    title = "朗读音调：${formattedPitch}x",
                    subtitle = "调整人声高低，默认 1.0x 为原声音调",
                    trailingContent = {
                        if (kotlin.math.abs(preferences.ttsPitch - 1.0f) >= 0.03f) {
                            TextButton(
                                onClick = {
                                    ttsPreferencesActions.onPitchChanged(Wenku8UserPreferences.DEFAULT_TTS_PITCH)
                                },
                            ) {
                                Text("重置")
                            }
                        }
                    },
                    bottomContent = {
                        @Suppress("DEPRECATION")
                        Slider(
                            value = preferences.ttsPitch,
                            onValueChange = { raw ->
                                val snapped = (raw * 20f).roundToInt() / 20f
                                ttsPreferencesActions.onPitchChanged(snapped)
                            },
                            valueRange = Wenku8UserPreferences.MIN_TTS_PITCH..Wenku8UserPreferences.MAX_TTS_PITCH,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(TtsSettingsTestTags.PITCH_SLIDER),
                        )
                    },
                )

                val sleepPresets = listOf(
                    Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF to "关闭",
                    15 to "15 分钟",
                    30 to "30 分钟",
                    60 to "60 分钟",
                    Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER to "读完本章",
                )
                ProfileSegmentedSettingRow(
                    index = 2,
                    count = playbackRowCount,
                    icon = Icons.Outlined.Timer,
                    title = "默认定时关闭",
                    subtitle = "启动听书时自动生效，可在阅读器中随时调整",
                    bottomContent = {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            sleepPresets.forEach { (minutes, label) ->
                                FilterChip(
                                    selected = preferences.ttsDefaultSleepTimerMinutes == minutes,
                                    onClick = { ttsPreferencesActions.onDefaultSleepTimerChanged(minutes) },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("${TtsSettingsTestTags.SLEEP_TIMER_CHIP_PREFIX}$minutes"),
                                )
                            }
                        }
                    },
                )

                ProfileSegmentedSwitchRow(
                    index = 3,
                    count = playbackRowCount,
                    icon = Icons.AutoMirrored.Outlined.MenuBook,
                    title = "朗读时自动跟随翻页",
                    subtitle = "跨页或滚动时自动对齐至当前朗读段落",
                    checked = preferences.ttsFollowReadingPage,
                    onCheckedChange = ttsPreferencesActions.onFollowReadingPageChanged,
                    switchTestTag = TtsSettingsTestTags.FOLLOW_PAGE_SWITCH,
                )

                ProfileSegmentedSwitchRow(
                    index = 4,
                    count = playbackRowCount,
                    icon = Icons.AutoMirrored.Outlined.VolumeUp,
                    title = "来电或媒体播放时自动暂停",
                    subtitle = "管理 Android 音频焦点，来电结束后可自动恢复朗读",
                    checked = preferences.ttsPauseOnAudioFocusLoss,
                    onCheckedChange = ttsPreferencesActions.onPauseOnAudioFocusLossChanged,
                    switchTestTag = TtsSettingsTestTags.AUDIO_FOCUS_SWITCH,
                )

                ProfileSegmentedSettingRow(
                    index = 5,
                    count = playbackRowCount,
                    icon = Icons.Outlined.SkipNext,
                    title = "锁屏 / 耳机切歌键功能",
                    subtitle = "设置锁屏媒体卡片、通知栏与蓝牙耳机「上一曲 / 下一曲」按钮的行为",
                    bottomContent = {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(
                                selected = preferences.ttsMediaSkipAction == TtsMediaSkipAction.SENTENCE,
                                onClick = {
                                    org.mewx.wenku8.util.AnalyticsTracker.logTtsSettingChange(
                                        setting = "media_skip_action",
                                        value = TtsMediaSkipAction.SENTENCE.name,
                                    )
                                    ttsPreferencesActions.onMediaSkipActionChanged(TtsMediaSkipAction.SENTENCE)
                                },
                                label = { Text("上一句 / 下一句") },
                                modifier = Modifier.testTag(TtsSettingsTestTags.MEDIA_SKIP_SENTENCE_CHIP),
                            )
                            FilterChip(
                                selected = preferences.ttsMediaSkipAction == TtsMediaSkipAction.CHAPTER,
                                onClick = {
                                    org.mewx.wenku8.util.AnalyticsTracker.logTtsSettingChange(
                                        setting = "media_skip_action",
                                        value = TtsMediaSkipAction.CHAPTER.name,
                                    )
                                    ttsPreferencesActions.onMediaSkipActionChanged(TtsMediaSkipAction.CHAPTER)
                                },
                                label = { Text("上一章 / 下一章") },
                                modifier = Modifier.testTag(TtsSettingsTestTags.MEDIA_SKIP_CHAPTER_CHIP),
                            )
                        }
                    },
                )
            }
        }

        // 7. System Tools, Permission Status, OEM Guidance, and Instant Free Engines Modal Sheet Trigger
        item(key = "tts_section_tools") {
            val notificationsEnabled = remember(refreshEpoch, notificationsEnabledProvider) {
                notificationsEnabledProvider?.invoke(appContext)
                    ?: TtsPermissionHelper.areNotificationsEnabled(appContext)
            }
            ProfileSegmentedListSection(title = "系统工具与防断播") {
                val toolCount = if (notificationsEnabled) 6 else 7
                var rowIdx = 0

                if (!notificationsEnabled) {
                    ProfileSegmentedSettingRow(
                        index = rowIdx++,
                        count = toolCount,
                        icon = Icons.Outlined.NotificationsOff,
                        title = "系统通知未开启 · 点击前往开启",
                        subtitle = "关闭通知不影响亮屏听读，但锁屏/通知栏媒体播控卡片可能不显示，部分机型亦可能限制息屏播放",
                        highlighted = true,
                        onClick = {
                            org.mewx.wenku8.util.AnalyticsTracker.logTtsOnboardingAction(
                                channel = if (isPlayStoreChannel) "playstore" else "default",
                                action = "open_notification_settings",
                            )
                            val opened = onOpenNotificationSettings?.invoke(context)
                                ?: TtsSystemIntents.openAppNotificationSettings(context)
                            showTransientFeedback(
                                if (opened) {
                                    "正在打开本应用通知设置，开启后返回即可生效"
                                } else {
                                    "无法直接跳转，请在系统设置中开启本应用通知权限"
                                },
                            )
                        },
                        modifier = Modifier.testTag(TtsSettingsTestTags.NOTIFICATION_PERMISSION_WARNING_ROW),
                    )
                }

                ProfileSegmentedSettingRow(
                    index = rowIdx++,
                    count = toolCount,
                    icon = Icons.Outlined.BatteryAlert,
                    title = "打开本应用电池与后台权限设置",
                    subtitle = "将省电策略设为「不受限制」以防息屏后被系统冻结",
                    onClick = {
                        org.mewx.wenku8.util.AnalyticsTracker.logTtsOnboardingAction(
                            channel = if (isPlayStoreChannel) "playstore" else "default",
                            action = "open_battery_settings",
                        )
                        val opened = onOpenAppDetailsSettings?.invoke(context)
                            ?: TtsSystemIntents.openAppDetailsSettings(context)
                        showTransientFeedback(
                            if (opened) {
                                "正在打开应用详情，请在「电池」中设为不受限制"
                            } else {
                                "无法直接跳转，请手动在系统应用设置中放开电池限制"
                            },
                        )
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.APP_BATTERY_SETTINGS_ROW),
                )

                ProfileSegmentedSettingRow(
                    index = rowIdx++,
                    count = toolCount,
                    icon = Icons.Outlined.Download,
                    title = "下载 / 管理当前引擎语音包",
                    subtitle = "若中文朗读无声或提示缺失语音数据，点击拉起引擎语音包下载页",
                    onClick = {
                        val targetPkg = activeEnginePkg.ifBlank { preferences.ttsPreferredEnginePackage }
                        handleGuidanceAction(null, TtsGuidanceAction.OpenInstallVoiceData(targetPkg))
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.DOWNLOAD_VOICE_DATA_ROW),
                )

                ProfileSegmentedSettingRow(
                    index = rowIdx++,
                    count = toolCount,
                    icon = Icons.Outlined.Settings,
                    title = "打开系统文字转语音 (TTS) 设置",
                    subtitle = "${oemGuidance.brandLabel}：${oemGuidance.settingsPathHint}",
                    onClick = {
                        org.mewx.wenku8.util.AnalyticsTracker.logTtsOnboardingAction(
                            channel = if (isPlayStoreChannel) "playstore" else "default",
                            action = "open_system_tts_settings",
                        )
                        val tier = TtsSystemIntents.openSystemTtsSettings(context)
                        if (tier != TtsSettingsJumpTier.DIRECT_TTS_SETTINGS) {
                            showTransientFeedback("已为您打开系统设置，请前往：${oemGuidance.settingsPathHint}")
                        } else {
                            showTransientFeedback("正在打开系统文字转语音设置")
                        }
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.OPEN_SYSTEM_SETTINGS_ROW),
                )

                ProfileSegmentedSettingRow(
                    index = rowIdx++,
                    count = toolCount,
                    icon = Icons.Outlined.AutoAwesome,
                    title = "获取更多官方 / 开源免费语音引擎",
                    subtitle = if (isPlayStoreChannel) {
                        "共 ${guidanceItems.size} 项官方免费方案与 Play 商店入口（点击立即查看）"
                    } else {
                        "共 ${guidanceItems.size} 项开源离线 / 社区免费方案（点击立即查看）"
                    },
                    onClick = {
                        sheetStatusFeedback = null
                        isMoreEnginesSheetOpen = true
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.MORE_ENGINES_ROW),
                )

                val hasAudioCache = audioCacheStats.fileCount > 0 || audioCacheStats.totalBytes > 0L
                val clearCacheAction: () -> Unit = {
                    if (!isClearingAudioCache && hasAudioCache) {
                        isClearingAudioCache = true
                        coroutineScope.launch {
                            try {
                                val res = withContext(Dispatchers.IO) {
                                    resolvedAudioCache.clearWithStats()
                                }
                                audioCacheRevision++
                                showTransientFeedback(
                                    context.getString(
                                        R.string.tts_clear_audio_cache_done_format,
                                        formatByteSize(res.reclaimedBytes),
                                    ),
                                )
                            } finally {
                                isClearingAudioCache = false
                            }
                        }
                    }
                }
                ProfileSegmentedSettingRow(
                    index = rowIdx++,
                    count = toolCount,
                    icon = Icons.Outlined.CleaningServices,
                    title = stringResource(R.string.tts_clear_audio_cache_title),
                    subtitle = if (hasAudioCache) {
                        stringResource(
                            R.string.tts_clear_audio_cache_summary_format,
                            formatByteSize(audioCacheStats.totalBytes),
                            formatByteSize(audioCacheStats.maxBytes),
                            audioCacheStats.fileCount,
                        )
                    } else {
                        stringResource(R.string.tts_clear_audio_cache_empty)
                    },
                    onClick = if (hasAudioCache) clearCacheAction else null,
                    trailingContent = {
                        OutlinedButton(
                            onClick = clearCacheAction,
                            enabled = hasAudioCache && !isClearingAudioCache,
                            modifier = Modifier.testTag(TtsSettingsTestTags.CLEAR_AUDIO_CACHE_BUTTON),
                        ) {
                            Text(
                                text = stringResource(R.string.tts_clear_audio_cache_action),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.CLEAR_AUDIO_CACHE_ROW),
                )

                ProfileSegmentedSettingRow(
                    index = rowIdx,
                    count = toolCount,
                    icon = Icons.Outlined.RestartAlt,
                    title = "恢复默认语音设置",
                    subtitle = "重置首选引擎为自动优选，语速与音调恢复 1.0x",
                    onClick = {
                        stopPreview()
                        ttsPreferencesActions.onResetDefaults()
                        showTransientFeedback("已恢复默认语音朗读设置")
                    },
                    modifier = Modifier.testTag(TtsSettingsTestTags.RESET_DEFAULTS_ROW),
                )
            }
        }

        // 8. OEM Background Keep-Alive Hint Card
        item(key = "tts_oem_keepalive_card") {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(MaterialTheme.shapes.large)
                    .testTag(TtsSettingsTestTags.OEM_KEEPALIVE_CARD),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BatteryAlert,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${oemGuidance.brandLabel} 防断播提示",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = oemGuidance.backgroundKeepAliveHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = horizontalPadding, vertical = 8.dp),
        )
    }

    if (isMoreEnginesSheetOpen) {
        TtsFreeEnginesGuideSheet(
            isPlayStoreChannel = isPlayStoreChannel,
            isProbing = isProbing,
            installedEngineCount = installedEngines.size,
            items = guidanceItems,
            lastLaunchedId = lastLaunchedGuidanceId,
            statusFeedback = sheetStatusFeedback,
            onActionClicked = { item -> handleGuidanceAction(item.id, item.action) },
            onDismiss = { isMoreEnginesSheetOpen = false },
        )
    }

    if (isDictionarySheetOpen) {
        val currentRules = remember(preferences.ttsPronunciationRulesJson) {
            TtsPronunciationRuleCodec.decode(preferences.ttsPronunciationRulesJson)
        }
        TtsPronunciationDictionarySheet(
            rules = currentRules,
            onRulesChanged = { updated ->
                ttsPreferencesActions.onPronunciationRulesChanged(updated)
            },
            onDismiss = { isDictionarySheetOpen = false },
            onFeedback = { showTransientFeedback(it) },
        )
    }

    activeHelpTopic?.let { topic ->
        TtsHelpGuideSheet(
            topic = topic,
            isPlayStoreChannel = isPlayStoreChannel,
            onDismiss = { activeHelpTopic = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TtsFreeEnginesGuideSheet(
    isPlayStoreChannel: Boolean,
    isProbing: Boolean,
    installedEngineCount: Int,
    items: List<TtsGuidanceItem>,
    lastLaunchedId: String?,
    statusFeedback: String?,
    onActionClicked: (TtsGuidanceItem) -> Unit,
    onDismiss: () -> Unit,
) {
    Wenku8ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag(TtsSettingsTestTags.MORE_ENGINES_SHEET),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isPlayStoreChannel) {
                            "官方免费语音引擎（Google Play）"
                        } else {
                            "官方与开源免费语音方案"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = if (isProbing) {
                            "正在检测本机已安装引擎…"
                        } else {
                            "方案列表已就绪（本地即时展示，无需等待联网）· 本机已发现 $installedEngineCount 个引擎"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag(TtsSettingsTestTags.MORE_ENGINES_SHEET_STATUS),
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag(TtsSettingsTestTags.MORE_ENGINES_SHEET_CLOSE),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                    )
                }
            }

            if (isProbing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TtsSettingsTestTags.PROBING_PROGRESS_BAR),
                )
            }

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = statusFeedback
                        ?: "点击下方任意方案即可前往安装或下载语音包；完成后返回本页会自动重新检测，也可随时关闭此窗口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }

            items.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                TtsGuidanceItemRow(
                    item = item,
                    wasLaunched = lastLaunchedId == item.id,
                    onClick = { onActionClicked(item) },
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("关闭")
            }
        }
    }
}

@Composable
private fun TtsGuidanceItemRow(
    item: TtsGuidanceItem,
    wasLaunched: Boolean,
    onClick: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${TtsSettingsTestTags.ONBOARDING_ITEM_PREFIX}${item.id}"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Text(
                    text = item.badge,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Text(
            text = item.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FilledTonalButton(
                onClick = onClick,
                modifier = Modifier.testTag("${TtsSettingsTestTags.ONBOARDING_ACTION_PREFIX}${item.id}"),
            ) {
                Text(item.actionLabel)
            }
            if (wasLaunched) {
                Text(
                    text = "已发起跳转，安装后返回自动检测",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TtsStatusAndPreviewCard(
    isProbing: Boolean,
    installedEngineCount: Int,
    initResult: TtsInitResult?,
    isPreviewSpeaking: Boolean,
    sampleText: String,
    isEditingSampleText: Boolean,
    speechRate: Float,
    pitch: Float,
    feedbackMessage: String?,
    onToggleEditSample: () -> Unit,
    onSampleTextChanged: (String) -> Unit,
    onResetSampleText: () -> Unit,
    onTogglePlayStop: () -> Unit,
    onRefresh: () -> Unit,
) {
    val ready = initResult?.success == true
    val statusContainer = when {
        isProbing -> MaterialTheme.colorScheme.surfaceContainerHigh
        ready && initResult.isFallbackActive -> MaterialTheme.colorScheme.secondaryContainer
        ready -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.errorContainer
    }
    val statusOnContainer = when {
        isProbing -> MaterialTheme.colorScheme.onSurface
        ready && initResult.isFallbackActive -> MaterialTheme.colorScheme.onSecondaryContainer
        ready -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onErrorContainer
    }

    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.extraLarge)
            .testTag(TtsSettingsTestTags.PREVIEW_CARD),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Engine health status pill
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = statusContainer,
                contentColor = statusOnContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(MaterialTheme.shapes.medium),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = if (ready) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isProbing -> "正在检测本机语音朗读引擎…"
                                ready -> initResult.activeEngineLabel.ifBlank { "语音引擎已就绪" }
                                else -> "当前无可用中文语音引擎"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detailLine = when {
                            isProbing -> if (installedEngineCount > 0) {
                                "已发现 $installedEngineCount 个系统引擎，正在逐项校验中文支持（请稍候）"
                            } else {
                                "正在扫描已安装的语音引擎与中文语音包…"
                            }
                            ready -> buildString {
                                append("语速 ${formatOneOrTwoDecimals(speechRate)}x · 音调 ${formatOneOrTwoDecimals(pitch)}x")
                                val voiceName = initResult.activeVoiceName
                                if (voiceName.isNotBlank()) {
                                    val voiceLabel = initResult.availableVoices
                                        .firstOrNull { it.name == voiceName }
                                        ?.displayLabel
                                        ?: voiceName
                                    append(" · $voiceLabel")
                                }
                            }
                            else -> initResult?.diagnosticMessage ?: "请参考下方免费方案完成配置"
                        }
                        Text(
                            text = detailLine,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (isProbing) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TtsSettingsTestTags.PROBING_PROGRESS_BAR),
                )
            }

            // Fallback warning strip if currently degraded to backup engine
            val fallbackMsg = initResult?.fallbackNoticeMessage
            if (ready && initResult.isFallbackActive && !fallbackMsg.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TtsSettingsTestTags.FALLBACK_BANNER),
                ) {
                    Text(
                        text = fallbackMsg,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }

            // Light-novel sample text preview / editor
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .einkHairlineBorder(MaterialTheme.shapes.medium),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "轻小说试听范文",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onToggleEditSample,
                            modifier = Modifier.testTag(TtsSettingsTestTags.PREVIEW_EDIT_TEXT_TOGGLE),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isEditingSampleText) "完成编辑" else "自定义文本")
                        }
                    }

                    if (isEditingSampleText) {
                        OutlinedTextField(
                            value = sampleText,
                            onValueChange = onSampleTextChanged,
                            minLines = 2,
                            maxLines = 4,
                            label = { Text("输入任意文本测试多音字或中英混读") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(TtsSettingsTestTags.PREVIEW_CUSTOM_TEXT_FIELD),
                        )
                        Row(
                            horizontalArrangement = Arrangement.End,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            TextButton(
                                onClick = onResetSampleText,
                                modifier = Modifier.testTag(TtsSettingsTestTags.PREVIEW_RESET_TEXT_BUTTON),
                            ) {
                                Text("恢复默认范文")
                            }
                        }
                    } else {
                        Text(
                            text = sampleText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            if (!feedbackMessage.isNullOrBlank()) {
                Text(
                    text = feedbackMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            // Action buttons (FlowRow guarantees clean wrap on 320dp @ 1.3x font scale)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isPreviewSpeaking) {
                    Button(
                        onClick = onTogglePlayStop,
                        modifier = Modifier.testTag(TtsSettingsTestTags.PREVIEW_PLAY_STOP_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("停止试听")
                    }
                } else {
                    FilledTonalButton(
                        onClick = onTogglePlayStop,
                        enabled = !isProbing && ready,
                        modifier = Modifier.testTag(TtsSettingsTestTags.PREVIEW_PLAY_STOP_BUTTON),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("试听朗读")
                    }
                }

                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier.testTag(TtsSettingsTestTags.PREVIEW_REFRESH_BUTTON),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("重新检测")
                }
            }
        }
    }
}

@Composable
private fun TtsChannelOnboardingCard(
    isPlayStoreChannel: Boolean,
    isUrgent: Boolean,
    items: List<TtsGuidanceItem>,
    lastLaunchedId: String?,
    onActionClicked: (TtsGuidanceItem) -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = if (isUrgent) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .einkHairlineBorder(MaterialTheme.shapes.extraLarge)
            .testTag(TtsSettingsTestTags.ONBOARDING_CARD),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (isPlayStoreChannel) {
                    "官方免费语音引擎安装引导（Google Play）"
                } else {
                    "官方与开源免费语音方案引导"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = if (isPlayStoreChannel) {
                    "推荐安装 Google 官方免费的 Speech Recognition & Synthesis；安装完成后返回本页将自动检测并启用。"
                } else {
                    "国行机型如缺失系统中文语音引擎，优先推荐使用开源免费纯离线 AI 语音引擎（无需 Google 服务），安装后返回本页即可直接选用。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            items.forEachIndexed { idx, item ->
                if (idx > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }
                TtsGuidanceItemRow(
                    item = item,
                    wasLaunched = lastLaunchedId == item.id,
                    onClick = { onActionClicked(item) },
                )
            }
        }
    }
}

internal fun categoryBadgeLabel(category: TtsEngineCategory): String = when (category) {
    TtsEngineCategory.OFFICIAL_PLUGIN -> "官方插件"
    TtsEngineCategory.OFFICIAL_FREE -> "官方免费"
    TtsEngineCategory.OPEN_SOURCE_OFFLINE -> "开源离线"
    TtsEngineCategory.OPEN_SOURCE_BRIDGE -> "开源扩展"
    TtsEngineCategory.SYSTEM_OEM -> "系统自带"
    TtsEngineCategory.THIRD_PARTY -> "第三方引擎"
    TtsEngineCategory.UNSUPPORTED_CHINESE -> "不支持中文"
}

private fun formatOneOrTwoDecimals(value: Float): String {
    val rounded = (value * 100f).roundToInt() / 100f
    return if (kotlin.math.abs(rounded * 10f - (rounded * 10f).roundToInt()) < 0.01f) {
        String.format(Locale.US, "%.1f", rounded)
    } else {
        String.format(Locale.US, "%.2f", rounded)
    }
}
