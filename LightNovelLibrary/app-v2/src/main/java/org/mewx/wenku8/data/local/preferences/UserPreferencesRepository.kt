package org.mewx.wenku8.data.local.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.repository.BookshelfSortMode
import org.mewx.wenku8.data.repository.BookshelfViewMode
import org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel
import org.mewx.wenku8.reader.model.ReaderColumnMode
import org.mewx.wenku8.reader.model.ReaderPageTurnMode
import org.mewx.wenku8.reader.model.ReaderPaperPreset
import org.mewx.wenku8.tts.TtsBackendType
import org.mewx.wenku8.tts.TtsMediaSkipAction
import org.mewx.wenku8.ui.navigation.DefaultHomeDestination
import org.mewx.wenku8.ui.theme.AppScreenOrientationMode
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import java.io.IOException

/**
 * Immutable snapshot of all user-configurable Wenku8 `v2.0` settings (`settings.preferences_pb`).
 *
 * Covers legacy `v1.31` `GlobalConfig.SettingItems` (`settings.wk8`) plus `v2.0` additions:
 * - `language` (`SC` / `TC`) -> [appLanguage]
 * - `eink_mode` (`0` / `1`) -> [einkModeEnabled]
 * - `reader_font_size` (`8..72` sp persisted, adaptive UI caps `36`/`56`/`72` sp; covering `v1.31`'s `8..32` sp) -> [readerFontSizeSp]
 * - `reader_line_distance` (`0..64` dp persisted, adaptive UI caps `32`/`48`/`64` dp) -> [readerLineDistanceDp]
 * - `reader_paragraph_distance` (`0..96` dp persisted, adaptive UI caps `48`/`72`/`96` dp) -> [readerParagraphDistanceDp]
 * - `reader_paragraph_edge_distance` (`0..96` dp persisted, adaptive UI caps `32`/`64`/`96` dp) -> [readerPageEdgeDistanceDp]
 * - `reader_font_path` (`""` = system default) -> [readerCustomFontPath]
 * - `reader_background_path` (`""` = system default) -> [readerCustomBackgroundPath]
 * - Plus `v2.0`: [themeMode] (where [Wenku8ThemeMode.SYSTEM] unifies system Day/Night + Material You
 *   dynamic color), [defaultHomeDestination] (`LATEST` default / `BOOKSHELF`), [bookshelfViewMode],
 *   [bookshelfSortMode], [readerPageTurnMode], [readerColumnMode], [readerPaperPreset],
 *   [readerKeepScreenOn], [readerEdgeBrightnessDragEnabled], [volumeKeyPagingEnabled],
 *   [autoOptimizeConnectionEnabled], and [legacyV1InternalMigrationVersion].
 */
/**
 * Notification red-dot display mode exclusively configurable by verified supporters inside
 * `DonorHonorCard`:
 * - [DEFAULT]: New server notices clear once seen; app updates keep their badge lit until updated.
 * - [SHOW_ONCE]: Both new server notices and each new app version clear after first visit to Profile.
 * - [OFF]: Completely suppresses Profile tab, notice card, and update entry red dots.
 */
enum class DonorBadgeNotificationMode {
    DEFAULT,
    SHOW_ONCE,
    OFF,
}

/**
 * Independent running header & footer manual inset offsets (`dp`) plus automatic hardware
 * rounded-corner avoidance toggle (`Issue #257`).
 */
data class ReaderCaptionLayoutConfig(
    val autoAvoidCorners: Boolean = Wenku8UserPreferences.DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS,
    val headerHorizontalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP,
    val headerVerticalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP,
    val footerHorizontalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP,
    val footerVerticalInsetDp: Int = Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP,
) {
    val hasHeaderOffsets: Boolean
        get() = headerHorizontalInsetDp != 0 || headerVerticalInsetDp != 0

    val hasFooterOffsets: Boolean
        get() = footerHorizontalInsetDp != 0 || footerVerticalInsetDp != 0

    val hasAnyManualOffset: Boolean
        get() = hasHeaderOffsets || hasFooterOffsets

    val isCustomized: Boolean
        get() = autoAvoidCorners != Wenku8UserPreferences.DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS ||
            hasAnyManualOffset

    fun clamped(): ReaderCaptionLayoutConfig = copy(
        headerHorizontalInsetDp = headerHorizontalInsetDp.coerceIn(
            Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP,
            Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
        ),
        headerVerticalInsetDp = headerVerticalInsetDp.coerceIn(
            Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP,
            Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
        ),
        footerHorizontalInsetDp = footerHorizontalInsetDp.coerceIn(
            Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP,
            Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
        ),
        footerVerticalInsetDp = footerVerticalInsetDp.coerceIn(
            Wenku8UserPreferences.MIN_READER_CAPTION_VERTICAL_INSET_DP,
            Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
        ),
    )

    companion object {
        val Default = ReaderCaptionLayoutConfig()
    }
}

/**
 * Reader-local canvas appearance configuration decoupled from global [Wenku8ThemeMode] (`#254`, `#122`).
 *
 * - [paperPreset]: Active built-in paper palette (`PARCHMENT`, `PURE_WHITE`, `EYE_CARE_GREEN`,
 *   `CARBON_NIGHT`, `PURE_AMOLED`).
 * - [customBackgroundPath] / [customBackgroundEnabled]: Optional user-selected background image
 *   that can be toggled on/off without deleting the imported file.
 * - [customBackgroundIsDark]: Polarity of the custom background image (auto-detected from image
 *   luminance on import, and manually switchable between light-ground/dark-ink and dark-ground/light-ink).
 * - [customBackgroundScrimLevel]: 3-level readability veil (`NONE`, `SOFT`, `HIGH_CONTRAST`).
 * - [dayTextColorArgb] / [nightTextColorArgb]: Per-polarity custom primary text color overrides
 *   (`0L` = follow preset/auto), ensuring toggling Day/Night never produces white-on-white or
 *   black-on-black invisible text.
 */
data class ReaderAppearanceConfig(
    val paperPreset: ReaderPaperPreset = ReaderPaperPreset.PARCHMENT,
    val customBackgroundPath: String = "",
    val customBackgroundEnabled: Boolean = false,
    val customBackgroundIsDark: Boolean = false,
    val customBackgroundScrimLevel: ReaderBackgroundScrimLevel = ReaderBackgroundScrimLevel.SOFT,
    val dayTextColorArgb: Long = 0L,
    val nightTextColorArgb: Long = 0L,
) {
    val hasSavedCustomBackground: Boolean
        get() = customBackgroundPath.isNotBlank()

    val isUsingCustomBackground: Boolean
        get() = customBackgroundEnabled && hasSavedCustomBackground

    val isDarkCanvas: Boolean
        get() = if (isUsingCustomBackground) customBackgroundIsDark else paperPreset.isDark

    val activeTextColorOverrideArgb: Long
        get() = if (isDarkCanvas) nightTextColorArgb else dayTextColorArgb

    val hasActiveTextColorOverride: Boolean
        get() = activeTextColorOverrideArgb != 0L

    val hasAnyCustomBackgroundTuning: Boolean
        get() = isUsingCustomBackground

    val isCustomizedForCurrentCanvas: Boolean
        get() = hasActiveTextColorOverride ||
            (isUsingCustomBackground && customBackgroundScrimLevel != ReaderBackgroundScrimLevel.SOFT)

    fun withActiveTextColorOverride(colorArgb: Long): ReaderAppearanceConfig {
        val normalized = normalizeOpaqueArgbOrZero(colorArgb)
        return if (isDarkCanvas) {
            copy(nightTextColorArgb = normalized)
        } else {
            copy(dayTextColorArgb = normalized)
        }
    }

    fun sanitized(): ReaderAppearanceConfig {
        val normalizedPath = if (customBackgroundPath == "0") "" else customBackgroundPath.trim()
        val normalizedEnabled = customBackgroundEnabled && normalizedPath.isNotBlank()
        return copy(
            customBackgroundPath = normalizedPath,
            customBackgroundEnabled = normalizedEnabled,
            dayTextColorArgb = normalizeOpaqueArgbOrZero(dayTextColorArgb),
            nightTextColorArgb = normalizeOpaqueArgbOrZero(nightTextColorArgb),
        )
    }

    companion object {
        val Default = ReaderAppearanceConfig()

        fun normalizeOpaqueArgbOrZero(raw: Long): Long {
            if (raw == 0L) return 0L
            return (raw and 0x00FFFFFFL) or 0xFF000000L
        }
    }
}

/**
 * Pure day/night reader-canvas toggle transition decoupled from global [Wenku8ThemeMode] (`#254`).
 *
 * Preserves the user's last day and night canvas choices (including whether that polarity used
 * a custom background image or a built-in preset like `EYE_CARE_GREEN` / `PURE_AMOLED`) so
 * repeated taps on the reader toolbar Day/Night button always round-trip predictably.
 */
fun computeToggledReaderDayNightPreferences(
    current: Wenku8UserPreferences,
): Wenku8UserPreferences {
    val curConfig = current.readerAppearanceConfig
    val hasBgFile = curConfig.hasSavedCustomBackground
    val isUsingCustomBg = curConfig.isUsingCustomBackground
    val isCurrentlyDark = curConfig.isDarkCanvas
    val safeDayPreset = current.lastDayPaperPreset.takeIf { !it.isDark } ?: ReaderPaperPreset.PARCHMENT
    val safeNightPreset = current.lastNightPaperPreset.takeIf { it.isDark } ?: ReaderPaperPreset.CARBON_NIGHT

    return if (isCurrentlyDark) {
        val updatedNightPreset = if (!isUsingCustomBg && curConfig.paperPreset.isDark) {
            curConfig.paperPreset
        } else {
            safeNightPreset
        }
        val updatedNightUsesCustom = isUsingCustomBg
        val restoreDayCustomBg = current.lastDayUsesCustomBackground && hasBgFile && !curConfig.customBackgroundIsDark
        if (restoreDayCustomBg) {
            current.copy(
                readerCustomBackgroundEnabled = true,
                lastNightPaperPreset = updatedNightPreset,
                lastNightUsesCustomBackground = updatedNightUsesCustom,
            )
        } else {
            current.copy(
                readerPaperPreset = safeDayPreset,
                readerCustomBackgroundEnabled = false,
                lastNightPaperPreset = updatedNightPreset,
                lastNightUsesCustomBackground = updatedNightUsesCustom,
            )
        }
    } else {
        val updatedDayPreset = if (!isUsingCustomBg && !curConfig.paperPreset.isDark) {
            curConfig.paperPreset
        } else {
            safeDayPreset
        }
        val updatedDayUsesCustom = isUsingCustomBg
        val restoreNightCustomBg = current.lastNightUsesCustomBackground && hasBgFile && curConfig.customBackgroundIsDark
        if (restoreNightCustomBg) {
            current.copy(
                readerCustomBackgroundEnabled = true,
                lastDayPaperPreset = updatedDayPreset,
                lastDayUsesCustomBackground = updatedDayUsesCustom,
            )
        } else {
            current.copy(
                readerPaperPreset = safeNightPreset,
                readerCustomBackgroundEnabled = false,
                lastDayPaperPreset = updatedDayPreset,
                lastDayUsesCustomBackground = updatedDayUsesCustom,
            )
        }
    }
}

data class Wenku8UserPreferences(
    val appLanguage: Wenku8API.AppLanguage = Wenku8API.AppLanguage.SC,
    val themeMode: Wenku8ThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
    val einkModeEnabled: Boolean = false,
    val defaultHomeDestination: DefaultHomeDestination = DefaultHomeDestination.LATEST,
    val screenOrientationMode: AppScreenOrientationMode = AppScreenOrientationMode.AUTO,
    val bookshelfViewMode: BookshelfViewMode = BookshelfViewMode.GRID,
    val bookshelfSortMode: BookshelfSortMode = BookshelfSortMode.MANUAL_ORDER,
    val readerFontSizeSp: Int = DEFAULT_READER_FONT_SIZE_SP,
    val readerLineDistanceDp: Int = DEFAULT_READER_LINE_DISTANCE_DP,
    val readerParagraphDistanceDp: Int = DEFAULT_READER_PARAGRAPH_DISTANCE_DP,
    val readerPageEdgeDistanceDp: Int = DEFAULT_READER_PAGE_EDGE_DISTANCE_DP,
    val readerCaptionAutoAvoidCorners: Boolean = DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS,
    val readerCaptionHeaderHorizontalInsetDp: Int = DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP,
    val readerCaptionHeaderVerticalInsetDp: Int = DEFAULT_READER_CAPTION_VERTICAL_INSET_DP,
    val readerCaptionFooterHorizontalInsetDp: Int = DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP,
    val readerCaptionFooterVerticalInsetDp: Int = DEFAULT_READER_CAPTION_VERTICAL_INSET_DP,
    val readerCustomFontPath: String = "",
    val readerCustomBackgroundPath: String = "",
    val readerCustomBackgroundEnabled: Boolean = false,
    val readerCustomBackgroundIsDark: Boolean = false,
    val readerCustomBackgroundScrimLevel: ReaderBackgroundScrimLevel = ReaderBackgroundScrimLevel.SOFT,
    val readerDayTextColorArgb: Long = 0L,
    val readerNightTextColorArgb: Long = 0L,
    val readerPageTurnMode: ReaderPageTurnMode = ReaderPageTurnMode.COVER_SLIDE,
    val readerColumnMode: ReaderColumnMode = ReaderColumnMode.AUTO,
    val readerTextJustifyEnabled: Boolean = DEFAULT_READER_TEXT_JUSTIFY_ENABLED,
    val readerPaperPreset: ReaderPaperPreset = ReaderPaperPreset.PARCHMENT,
    val lastDayThemeMode: Wenku8ThemeMode = Wenku8ThemeMode.CLASSIC_BLUE,
    val lastDayPaperPreset: ReaderPaperPreset = ReaderPaperPreset.PARCHMENT,
    val lastNightPaperPreset: ReaderPaperPreset = ReaderPaperPreset.CARBON_NIGHT,
    val lastDayUsesCustomBackground: Boolean = false,
    val lastNightUsesCustomBackground: Boolean = false,
    val readerKeepScreenOn: Boolean = false,
    val readerEdgeBrightnessDragEnabled: Boolean = false,
    val volumeKeyPagingEnabled: Boolean = true,
    val autoOptimizeConnectionEnabled: Boolean = false,
    val cachedNoticeText: String = "",
    val lastSeenNoticeHash: String = "",
    val legacyV1InternalMigrationVersion: Int = 0,
    val lastAutoUpdateCheckEpochMs: Long = 0L,
    val dismissedUpdateVersionCode: Int = 0,
    val lastKnownAvailableUpdateVersionCode: Int = 0,
    val lastKnownAvailableUpdateVersionName: String = "",
    val lastSeenUpdateVersionCode: Int = 0,
    val ttsBackendType: TtsBackendType = TtsBackendType.SYSTEM,
    val ttsPreferredEnginePackage: String = "",
    val ttsFallbackEnginePackage: String = "",
    val ttsAutoFallbackEnabled: Boolean = true,
    val ttsPreferredVoiceName: String = "",
    val ttsSpeechRate: Float = DEFAULT_TTS_SPEECH_RATE,
    val ttsPitch: Float = DEFAULT_TTS_PITCH,
    val ttsDefaultSleepTimerMinutes: Int = 0,
    val ttsFollowReadingPage: Boolean = true,
    val ttsPauseOnAudioFocusLoss: Boolean = true,
    val ttsMediaSkipAction: TtsMediaSkipAction = TtsMediaSkipAction.SENTENCE,
    val ttsTextCleaningEnabled: Boolean = true,
    val ttsPronunciationRulesJson: String = "",
    val ttsDualVoiceEnabled: Boolean = false,
    val ttsDialogueGenderDetectionEnabled: Boolean = false,
    val ttsDialogueFemaleVoiceName: String = "",
    val ttsDialogueMaleVoiceName: String = "",
    val ttsDialogueFemalePitchBoost: Float = DEFAULT_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
    val ttsRemoteProfileJson: String = "",
    val donorHideAdsEnabled: Boolean = true,
    val donorInAppUpdateEnabled: Boolean = true,
    val donorCardCollapsed: Boolean = false,
    val donorBadgeNotificationMode: DonorBadgeNotificationMode = DonorBadgeNotificationMode.DEFAULT,
) {
    val isBuiltinSerifFont: Boolean
        get() = readerCustomFontPath == BUILTIN_SERIF_FONT_TOKEN

    val hasCustomFontFile: Boolean
        get() = readerCustomFontPath.isNotBlank() && readerCustomFontPath != BUILTIN_SERIF_FONT_TOKEN

    val readerCaptionLayoutConfig: ReaderCaptionLayoutConfig
        get() = ReaderCaptionLayoutConfig(
            autoAvoidCorners = readerCaptionAutoAvoidCorners,
            headerHorizontalInsetDp = readerCaptionHeaderHorizontalInsetDp,
            headerVerticalInsetDp = readerCaptionHeaderVerticalInsetDp,
            footerHorizontalInsetDp = readerCaptionFooterHorizontalInsetDp,
            footerVerticalInsetDp = readerCaptionFooterVerticalInsetDp,
        )

    val readerAppearanceConfig: ReaderAppearanceConfig
        get() = ReaderAppearanceConfig(
            paperPreset = readerPaperPreset,
            customBackgroundPath = readerCustomBackgroundPath,
            customBackgroundEnabled = readerCustomBackgroundEnabled,
            customBackgroundIsDark = readerCustomBackgroundIsDark,
            customBackgroundScrimLevel = readerCustomBackgroundScrimLevel,
            dayTextColorArgb = readerDayTextColorArgb,
            nightTextColorArgb = readerNightTextColorArgb,
        ).sanitized()

    companion object {
        const val BUILTIN_SERIF_FONT_TOKEN = "builtin:serif"

        const val MIN_READER_FONT_SIZE_SP = 8
        const val MAX_READER_FONT_SIZE_SP = 72
        const val DEFAULT_READER_FONT_SIZE_SP = 18

        const val MIN_READER_LINE_DISTANCE_DP = 0
        const val MAX_READER_LINE_DISTANCE_DP = 64
        const val DEFAULT_READER_LINE_DISTANCE_DP = 16

        const val MIN_READER_PARAGRAPH_DISTANCE_DP = 0
        const val MAX_READER_PARAGRAPH_DISTANCE_DP = 96
        const val DEFAULT_READER_PARAGRAPH_DISTANCE_DP = 20

        const val MIN_READER_PAGE_EDGE_DISTANCE_DP = 0
        const val MAX_READER_PAGE_EDGE_DISTANCE_DP = 96
        const val DEFAULT_READER_PAGE_EDGE_DISTANCE_DP = 8

        const val DEFAULT_READER_TEXT_JUSTIFY_ENABLED = false

        const val DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS = true
        const val MIN_READER_CAPTION_HORIZONTAL_INSET_DP = 0
        const val MAX_READER_CAPTION_HORIZONTAL_INSET_DP = 48
        const val DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP = 0
        const val MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP = -48
        const val MIN_READER_CAPTION_VERTICAL_INSET_DP = 0
        const val MAX_READER_CAPTION_VERTICAL_INSET_DP = 24
        const val DEFAULT_READER_CAPTION_VERTICAL_INSET_DP = 0

        const val MIN_TTS_SPEECH_RATE = 0.5f
        const val MAX_TTS_SPEECH_RATE = 2.5f
        const val DEFAULT_TTS_SPEECH_RATE = 1.0f

        const val MIN_TTS_PITCH = 0.5f
        const val MAX_TTS_PITCH = 2.0f
        const val DEFAULT_TTS_PITCH = 1.0f

        const val TTS_SLEEP_TIMER_OFF = 0
        const val TTS_SLEEP_TIMER_END_OF_CHAPTER = -1
        const val MAX_TTS_SLEEP_TIMER_MINUTES = 240

        const val MIN_TTS_DIALOGUE_FEMALE_PITCH_BOOST = 0.0f
        const val MAX_TTS_DIALOGUE_FEMALE_PITCH_BOOST = 0.30f
        const val DEFAULT_TTS_DIALOGUE_FEMALE_PITCH_BOOST = 0.08f
    }
}

/**
 * Atomic, corruption-resistant Jetpack Preferences DataStore repository (`settings.preferences_pb`)
 * replacing `v1.31`'s unescaped `||||` / `::::` `SettingsStore`.
 */
class UserPreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {

    val preferencesFlow: Flow<Wenku8UserPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs -> mapPreferences(prefs) }

    suspend fun setAppLanguage(language: Wenku8API.AppLanguage) {
        try {
            Wenku8API.CurrentLang = language
        } catch (_: LinkageError) {
            // Ignored on host-JVM unit tests without Android JNI
        }
        dataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setThemeMode(themeMode: Wenku8ThemeMode) {
        dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.name
            if (themeMode == Wenku8ThemeMode.CLASSIC_BLUE || themeMode == Wenku8ThemeMode.ARCHIVAL_DAY) {
                prefs[Keys.LAST_DAY_THEME_MODE] = themeMode.name
            }

            // Selecting E_INK directly in the theme switcher also syncs the legacy eink_mode flag
            // so Reader and Profile toggles stay 100% consistent. Global theme never overwrites
            // the independent reader paper preset (#254).
            if (themeMode == Wenku8ThemeMode.E_INK) {
                prefs[Keys.EINK_MODE_ENABLED] = true
            } else if (prefs[Keys.EINK_MODE_ENABLED] == true) {
                prefs[Keys.EINK_MODE_ENABLED] = false
            }
        }
    }

    suspend fun setEinkModeEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.EINK_MODE_ENABLED] = enabled
            if (!enabled && prefs[Keys.THEME_MODE] == Wenku8ThemeMode.E_INK.name) {
                prefs[Keys.THEME_MODE] = Wenku8ThemeMode.CLASSIC_BLUE.name
            }
        }
    }

    suspend fun setDonorHideAdsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DONOR_HIDE_ADS_ENABLED] = enabled }
    }

    suspend fun setDonorInAppUpdateEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DONOR_IN_APP_UPDATE_ENABLED] = enabled }
    }

    suspend fun setDonorCardCollapsed(collapsed: Boolean) {
        dataStore.edit { it[Keys.DONOR_CARD_COLLAPSED] = collapsed }
    }

    suspend fun setDonorBadgeNotificationMode(mode: DonorBadgeNotificationMode) {
        dataStore.edit { it[Keys.DONOR_BADGE_NOTIFICATION_MODE] = mode.name }
    }

    suspend fun setDefaultHomeDestination(destination: DefaultHomeDestination) {
        dataStore.edit { it[Keys.DEFAULT_HOME_DESTINATION] = destination.name }
    }

    suspend fun setScreenOrientationMode(mode: AppScreenOrientationMode) {
        dataStore.edit { it[Keys.SCREEN_ORIENTATION_MODE] = mode.name }
    }

    suspend fun setBookshelfViewMode(viewMode: BookshelfViewMode) {
        dataStore.edit { it[Keys.BOOKSHELF_VIEW_MODE] = viewMode.name }
    }

    suspend fun setBookshelfSortMode(sortMode: BookshelfSortMode) {
        dataStore.edit { it[Keys.BOOKSHELF_SORT_MODE] = sortMode.name }
    }

    suspend fun setReaderTypography(
        fontSizeSp: Int,
        lineDistanceDp: Int,
        paragraphDistanceDp: Int,
        pageEdgeDistanceDp: Int,
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.READER_FONT_SIZE_SP] = fontSizeSp.coerceIn(
                Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP,
                Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP,
            )
            prefs[Keys.READER_LINE_DISTANCE_DP] = lineDistanceDp.coerceIn(
                Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_LINE_DISTANCE_DP,
            )
            prefs[Keys.READER_PARAGRAPH_DISTANCE_DP] = paragraphDistanceDp.coerceIn(
                Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_PARAGRAPH_DISTANCE_DP,
            )
            prefs[Keys.READER_PAGE_EDGE_DISTANCE_DP] = pageEdgeDistanceDp.coerceIn(
                Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_PAGE_EDGE_DISTANCE_DP,
            )
        }
    }

    suspend fun setReaderCaptionLayout(config: ReaderCaptionLayoutConfig) {
        val clamped = config.clamped()
        dataStore.edit { prefs ->
            prefs[Keys.READER_CAPTION_AUTO_AVOID_CORNERS] = clamped.autoAvoidCorners
            prefs[Keys.READER_CAPTION_HEADER_HORIZONTAL_INSET_DP] = clamped.headerHorizontalInsetDp
            prefs[Keys.READER_CAPTION_HEADER_VERTICAL_INSET_DP] = clamped.headerVerticalInsetDp
            prefs[Keys.READER_CAPTION_FOOTER_HORIZONTAL_INSET_DP] = clamped.footerHorizontalInsetDp
            prefs[Keys.READER_CAPTION_FOOTER_VERTICAL_INSET_DP] = clamped.footerVerticalInsetDp
        }
    }

    suspend fun setReaderCustomFontPath(path: String) {
        val normalized = if (path == "0") "" else path.trim()
        dataStore.edit { it[Keys.READER_CUSTOM_FONT_PATH] = normalized }
    }

    suspend fun setReaderCustomBackgroundPath(path: String) {
        val normalized = if (path == "0") "" else path.trim()
        dataStore.edit { prefs ->
            prefs[Keys.READER_CUSTOM_BG_PATH] = normalized
            prefs[Keys.READER_CUSTOM_BG_ENABLED] = normalized.isNotBlank()
            if (normalized.isBlank()) {
                prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = false
                prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = false
            }
        }
    }

    suspend fun setReaderPageTurnMode(mode: ReaderPageTurnMode) {
        dataStore.edit { it[Keys.READER_PAGE_TURN_MODE] = mode.name }
    }

    suspend fun setReaderColumnMode(mode: ReaderColumnMode) {
        dataStore.edit { it[Keys.READER_COLUMN_MODE] = mode.name }
    }

    suspend fun setReaderTextJustifyEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.READER_TEXT_JUSTIFY_ENABLED] = enabled }
    }

    /**
     * Selects a built-in [ReaderPaperPreset] strictly for the reader canvas without altering the
     * global app [Wenku8ThemeMode] (`#254`). Any saved custom background image is kept on disk and
     * simply deactivated (`READER_CUSTOM_BG_ENABLED = false`) so tapping a built-in paper takes
     * effect immediately and users can switch back to their custom image in one tap.
     */
    suspend fun setReaderPaperPreset(preset: ReaderPaperPreset) {
        dataStore.edit { prefs ->
            val curPaperPreset = enumValueOrDefault(
                raw = prefs[Keys.READER_PAPER_PRESET],
                default = ReaderPaperPreset.PARCHMENT,
            )
            if (!curPaperPreset.isDark) {
                prefs[Keys.LAST_DAY_PAPER_PRESET] = curPaperPreset.name
            } else {
                prefs[Keys.LAST_NIGHT_PAPER_PRESET] = curPaperPreset.name
            }

            prefs[Keys.READER_PAPER_PRESET] = preset.name
            prefs[Keys.READER_CUSTOM_BG_ENABLED] = false
            if (!preset.isDark) {
                prefs[Keys.LAST_DAY_PAPER_PRESET] = preset.name
                prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = false
            } else {
                prefs[Keys.LAST_NIGHT_PAPER_PRESET] = preset.name
                prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = false
            }
        }
    }

    /**
     * Atomically persists reader-local appearance settings (paper preset, custom background image,
     * light/dark canvas polarity, scrim level, and per-polarity custom text colors) without ever
     * touching global [Wenku8ThemeMode] (`#254`, `#122`).
     */
    suspend fun setReaderAppearanceConfig(config: ReaderAppearanceConfig) {
        val sanitized = config.sanitized()
        dataStore.edit { prefs ->
            prefs[Keys.READER_PAPER_PRESET] = sanitized.paperPreset.name
            prefs[Keys.READER_CUSTOM_BG_PATH] = sanitized.customBackgroundPath
            prefs[Keys.READER_CUSTOM_BG_ENABLED] = sanitized.customBackgroundEnabled
            prefs[Keys.READER_CUSTOM_BG_IS_DARK] = sanitized.customBackgroundIsDark
            prefs[Keys.READER_CUSTOM_BG_SCRIM_LEVEL] = sanitized.customBackgroundScrimLevel.name
            prefs[Keys.READER_DAY_TEXT_COLOR_ARGB] = sanitized.dayTextColorArgb
            prefs[Keys.READER_NIGHT_TEXT_COLOR_ARGB] = sanitized.nightTextColorArgb

            if (!sanitized.hasSavedCustomBackground) {
                prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = false
                prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = false
            }
            if (sanitized.isUsingCustomBackground) {
                if (sanitized.customBackgroundIsDark) {
                    prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = true
                    prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = false
                } else {
                    prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = true
                    prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = false
                }
            } else if (!sanitized.paperPreset.isDark) {
                prefs[Keys.LAST_DAY_PAPER_PRESET] = sanitized.paperPreset.name
                prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = false
            } else {
                prefs[Keys.LAST_NIGHT_PAPER_PRESET] = sanitized.paperPreset.name
                prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = false
            }
        }
    }

    /**
     * Toggles the reader canvas between remembered Day and Night appearances without modifying the
     * global app [Wenku8ThemeMode] (`#254`).
     */
    suspend fun toggleReaderDayNight() {
        dataStore.edit { prefs ->
            val current = mapPreferences(prefs)
            val next = computeToggledReaderDayNightPreferences(current)
            prefs[Keys.READER_PAPER_PRESET] = next.readerPaperPreset.name
            prefs[Keys.READER_CUSTOM_BG_ENABLED] = next.readerCustomBackgroundEnabled
            prefs[Keys.LAST_DAY_PAPER_PRESET] = next.lastDayPaperPreset.name
            prefs[Keys.LAST_NIGHT_PAPER_PRESET] = next.lastNightPaperPreset.name
            prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = next.lastDayUsesCustomBackground
            prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = next.lastNightUsesCustomBackground
        }
    }

    suspend fun setReaderKeepScreenOn(enabled: Boolean) {
        dataStore.edit { it[Keys.READER_KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setReaderEdgeBrightnessDragEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.READER_EDGE_BRIGHTNESS_DRAG] = enabled }
    }

    suspend fun setVolumeKeyPagingEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.VOLUME_KEY_PAGING_ENABLED] = enabled }
    }

    suspend fun setAutoOptimizeConnectionEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_OPTIMIZE_CONNECTION_ENABLED] = enabled }
    }

    suspend fun setCachedNoticeText(noticeText: String) {
        dataStore.edit { it[Keys.CACHED_NOTICE_TEXT] = noticeText }
    }

    suspend fun setLastSeenNoticeHash(noticeHash: String) {
        dataStore.edit { it[Keys.LAST_SEEN_NOTICE_HASH] = noticeHash.trim() }
    }

    suspend fun recordAutoUpdateCheck(epochMs: Long) {
        dataStore.edit { it[Keys.LAST_AUTO_UPDATE_CHECK_EPOCH_MS] = epochMs.coerceAtLeast(0L) }
    }

    suspend fun setDismissedUpdateVersionCode(versionCode: Int) {
        dataStore.edit { it[Keys.DISMISSED_UPDATE_VERSION_CODE] = versionCode.coerceAtLeast(0) }
    }

    suspend fun recordKnownAvailableUpdate(versionCode: Int, versionName: String? = null) {
        dataStore.edit { prefs ->
            val sanitizedCode = versionCode.coerceAtLeast(0)
            val priorCode = prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_CODE] ?: 0
            prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_CODE] = sanitizedCode
            when {
                sanitizedCode == 0 -> prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_NAME] = ""
                versionName != null -> prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_NAME] = versionName.trim()
                priorCode != sanitizedCode -> prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_NAME] = ""
            }
        }
    }

    suspend fun clearKnownAvailableUpdate() {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_CODE] = 0
            prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_NAME] = ""
        }
    }

    suspend fun setLastSeenUpdateVersionCode(versionCode: Int) {
        dataStore.edit { it[Keys.LAST_SEEN_UPDATE_VERSION_CODE] = versionCode.coerceAtLeast(0) }
    }

    suspend fun setTtsBackendType(backendType: TtsBackendType) {
        dataStore.edit { it[Keys.TTS_BACKEND_TYPE] = backendType.name }
    }

    suspend fun setTtsPreferredEnginePackage(packageName: String) {
        dataStore.edit { prefs ->
            val trimmed = packageName.trim()
            val previous = prefs[Keys.TTS_PREFERRED_ENGINE_PACKAGE].orEmpty()
            prefs[Keys.TTS_PREFERRED_ENGINE_PACKAGE] = trimmed
            if (previous != trimmed) {
                // Voice IDs are engine-specific; clear voice override when switching engines.
                prefs[Keys.TTS_PREFERRED_VOICE_NAME] = ""
            }
        }
    }

    suspend fun setTtsFallbackEnginePackage(packageName: String) {
        dataStore.edit { it[Keys.TTS_FALLBACK_ENGINE_PACKAGE] = packageName.trim() }
    }

    suspend fun setTtsAutoFallbackEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TTS_AUTO_FALLBACK_ENABLED] = enabled }
    }

    suspend fun setTtsPreferredVoiceName(voiceName: String) {
        dataStore.edit { it[Keys.TTS_PREFERRED_VOICE_NAME] = voiceName.trim() }
    }

    suspend fun setTtsSpeechRate(rate: Float) {
        dataStore.edit {
            it[Keys.TTS_SPEECH_RATE] = rate.coerceIn(
                Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
                Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
            )
        }
    }

    suspend fun setTtsPitch(pitch: Float) {
        dataStore.edit {
            it[Keys.TTS_PITCH] = pitch.coerceIn(
                Wenku8UserPreferences.MIN_TTS_PITCH,
                Wenku8UserPreferences.MAX_TTS_PITCH,
            )
        }
    }

    suspend fun setTtsDefaultSleepTimerMinutes(minutes: Int) {
        val sanitized = sanitizeSleepTimerMinutes(minutes)
        dataStore.edit { it[Keys.TTS_DEFAULT_SLEEP_TIMER_MINUTES] = sanitized }
    }

    suspend fun setTtsFollowReadingPage(enabled: Boolean) {
        dataStore.edit { it[Keys.TTS_FOLLOW_READING_PAGE] = enabled }
    }

    suspend fun setTtsPauseOnAudioFocusLoss(enabled: Boolean) {
        dataStore.edit { it[Keys.TTS_PAUSE_ON_AUDIO_FOCUS_LOSS] = enabled }
    }

    suspend fun setTtsMediaSkipAction(action: TtsMediaSkipAction) {
        dataStore.edit { it[Keys.TTS_MEDIA_SKIP_ACTION] = action.name }
    }

    suspend fun setTtsTextCleaningEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TTS_TEXT_CLEANING_ENABLED] = enabled }
    }

    suspend fun setTtsPronunciationRulesJson(rulesJson: String) {
        dataStore.edit { it[Keys.TTS_PRONUNCIATION_RULES_JSON] = rulesJson.trim() }
    }

    suspend fun setTtsDualVoiceEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TTS_DUAL_VOICE_ENABLED] = enabled }
    }

    suspend fun setTtsDialogueGenderDetectionEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TTS_DIALOGUE_GENDER_DETECTION_ENABLED] = enabled }
    }

    suspend fun setTtsDialogueFemaleVoiceName(voiceName: String) {
        dataStore.edit { it[Keys.TTS_DIALOGUE_FEMALE_VOICE_NAME] = voiceName.trim() }
    }

    suspend fun setTtsDialogueMaleVoiceName(voiceName: String) {
        dataStore.edit { it[Keys.TTS_DIALOGUE_MALE_VOICE_NAME] = voiceName.trim() }
    }

    suspend fun setTtsDialogueFemalePitchBoost(boost: Float) {
        val clamped = boost.coerceIn(
            Wenku8UserPreferences.MIN_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
            Wenku8UserPreferences.MAX_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
        )
        dataStore.edit { it[Keys.TTS_DIALOGUE_FEMALE_PITCH_BOOST] = clamped }
    }

    suspend fun setTtsRemoteProfileJson(profileJson: String) {
        dataStore.edit { it[Keys.TTS_REMOTE_PROFILE_JSON] = profileJson.trim() }
    }

    suspend fun resetTtsDefaults() {
        dataStore.edit { prefs ->
            prefs[Keys.TTS_BACKEND_TYPE] = TtsBackendType.SYSTEM.name
            prefs[Keys.TTS_PREFERRED_ENGINE_PACKAGE] = ""
            prefs[Keys.TTS_FALLBACK_ENGINE_PACKAGE] = ""
            prefs[Keys.TTS_AUTO_FALLBACK_ENABLED] = true
            prefs[Keys.TTS_PREFERRED_VOICE_NAME] = ""
            prefs[Keys.TTS_SPEECH_RATE] = Wenku8UserPreferences.DEFAULT_TTS_SPEECH_RATE
            prefs[Keys.TTS_PITCH] = Wenku8UserPreferences.DEFAULT_TTS_PITCH
            prefs[Keys.TTS_DEFAULT_SLEEP_TIMER_MINUTES] = Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF
            prefs[Keys.TTS_FOLLOW_READING_PAGE] = true
            prefs[Keys.TTS_PAUSE_ON_AUDIO_FOCUS_LOSS] = true
            prefs[Keys.TTS_MEDIA_SKIP_ACTION] = TtsMediaSkipAction.SENTENCE.name
            prefs[Keys.TTS_TEXT_CLEANING_ENABLED] = true
            prefs[Keys.TTS_PRONUNCIATION_RULES_JSON] = ""
            prefs[Keys.TTS_DUAL_VOICE_ENABLED] = false
            prefs[Keys.TTS_DIALOGUE_GENDER_DETECTION_ENABLED] = true
            prefs[Keys.TTS_DIALOGUE_FEMALE_VOICE_NAME] = ""
            prefs[Keys.TTS_DIALOGUE_MALE_VOICE_NAME] = ""
            prefs[Keys.TTS_DIALOGUE_FEMALE_PITCH_BOOST] =
                Wenku8UserPreferences.DEFAULT_TTS_DIALOGUE_FEMALE_PITCH_BOOST
            prefs[Keys.TTS_REMOTE_PROFILE_JSON] = ""
        }
    }

    /**
     * Atomically writes all settings parsed from a legacy `v1.31` `settings.wk8` file (`P0.3`).
     *
     * Note: Does **NOT** stamp `LEGACY_V1_MIGRATION_VERSION` unless [migrationVersion] is explicitly
     * provided, so an interrupted migration (e.g. killed during bulk offline chapter import) never
     * marks itself complete before reading progress and bookshelf entries finish migrating (#256).
     */
    suspend fun applyMigratedLegacyV1Settings(
        migratedSettings: Map<String, String>,
        cachedNoticeText: String?,
        migrationVersion: Int? = null,
    ) {
        dataStore.edit { prefs ->
            migratedSettings["language"]?.let { rawLang ->
                val resolvedLang = if (rawLang.equals("TC", ignoreCase = true)) {
                    Wenku8API.AppLanguage.TC
                } else {
                    Wenku8API.AppLanguage.SC
                }
                try {
                    Wenku8API.CurrentLang = resolvedLang
                } catch (_: LinkageError) {
                    // Ignored on host-JVM unit tests without Android JNI
                }
                prefs[Keys.APP_LANGUAGE] = resolvedLang.name
            }

            migratedSettings["eink_mode"]?.toIntOrNull()?.let { rawEink ->
                val einkEnabled = rawEink == 1
                prefs[Keys.EINK_MODE_ENABLED] = einkEnabled
                if (einkEnabled) {
                    prefs[Keys.THEME_MODE] = Wenku8ThemeMode.E_INK.name
                }
            }

            migratedSettings["reader_font_size"]?.toIntOrNull()?.let { rawSize ->
                prefs[Keys.READER_FONT_SIZE_SP] = rawSize.coerceIn(
                    Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP,
                    Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP,
                )
            }
            migratedSettings["reader_line_distance"]?.toIntOrNull()?.let { rawLine ->
                prefs[Keys.READER_LINE_DISTANCE_DP] = rawLine.coerceIn(
                    Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP,
                    Wenku8UserPreferences.MAX_READER_LINE_DISTANCE_DP,
                )
            }
            migratedSettings["reader_paragraph_distance"]?.toIntOrNull()?.let { rawPara ->
                prefs[Keys.READER_PARAGRAPH_DISTANCE_DP] = rawPara.coerceIn(
                    Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP,
                    Wenku8UserPreferences.MAX_READER_PARAGRAPH_DISTANCE_DP,
                )
            }
            migratedSettings["reader_paragraph_edge_distance"]?.toIntOrNull()?.let { rawEdge ->
                prefs[Keys.READER_PAGE_EDGE_DISTANCE_DP] = rawEdge.coerceIn(
                    Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP,
                    Wenku8UserPreferences.MAX_READER_PAGE_EDGE_DISTANCE_DP,
                )
            }
            migratedSettings["reader_font_path"]?.let { rawFont ->
                prefs[Keys.READER_CUSTOM_FONT_PATH] = if (rawFont == "0") "" else rawFont
            }
            migratedSettings["reader_background_path"]?.let { rawReaderBg ->
                val normalizedBg = if (rawReaderBg == "0") "" else rawReaderBg.trim()
                prefs[Keys.READER_CUSTOM_BG_PATH] = normalizedBg
                prefs[Keys.READER_CUSTOM_BG_ENABLED] = normalizedBg.isNotBlank()
            }

            if (!cachedNoticeText.isNullOrBlank()) {
                prefs[Keys.CACHED_NOTICE_TEXT] = cachedNoticeText
            }
            if (migrationVersion != null) {
                val existingVersion = prefs[Keys.LEGACY_V1_MIGRATION_VERSION] ?: 0
                prefs[Keys.LEGACY_V1_MIGRATION_VERSION] = maxOf(existingVersion, migrationVersion)
            }
        }
    }

    /**
     * Stamps the completed `v1 -> v2` internal-storage migration version strictly **after** all
     * migration stages (settings, bookshelf, reading progress, search history, and offline chapters)
     * succeed without error or cancellation (#256).
     */
    suspend fun markLegacyV1MigrationCompleted(
        migrationVersion: Int = CURRENT_V1_MIGRATION_VERSION,
    ) {
        dataStore.edit { prefs ->
            val existingVersion = prefs[Keys.LEGACY_V1_MIGRATION_VERSION] ?: 0
            prefs[Keys.LEGACY_V1_MIGRATION_VERSION] = maxOf(existingVersion, migrationVersion)
        }
    }

    /**
     * Atomically applies portable user preferences imported from a `.wk8backup.zip` archive.
     */
    suspend fun applyImportedPortablePreferences(imported: Wenku8UserPreferences) {
        try {
            Wenku8API.CurrentLang = imported.appLanguage
        } catch (_: LinkageError) {
            // Ignored on host-JVM unit tests without Android JNI
        }
        dataStore.edit { prefs ->
            prefs[Keys.APP_LANGUAGE] = imported.appLanguage.name
            prefs[Keys.THEME_MODE] = imported.themeMode.name
            prefs[Keys.EINK_MODE_ENABLED] = imported.einkModeEnabled
            prefs[Keys.DEFAULT_HOME_DESTINATION] = imported.defaultHomeDestination.name
            prefs[Keys.SCREEN_ORIENTATION_MODE] = imported.screenOrientationMode.name
            prefs[Keys.BOOKSHELF_VIEW_MODE] = imported.bookshelfViewMode.name
            prefs[Keys.BOOKSHELF_SORT_MODE] = imported.bookshelfSortMode.name
            prefs[Keys.READER_FONT_SIZE_SP] = imported.readerFontSizeSp.coerceIn(
                Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP,
                Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP,
            )
            prefs[Keys.READER_LINE_DISTANCE_DP] = imported.readerLineDistanceDp.coerceIn(
                Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_LINE_DISTANCE_DP,
            )
            prefs[Keys.READER_PARAGRAPH_DISTANCE_DP] = imported.readerParagraphDistanceDp.coerceIn(
                Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_PARAGRAPH_DISTANCE_DP,
            )
            prefs[Keys.READER_PAGE_EDGE_DISTANCE_DP] = imported.readerPageEdgeDistanceDp.coerceIn(
                Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_PAGE_EDGE_DISTANCE_DP,
            )
            val clampedCaption = imported.readerCaptionLayoutConfig.clamped()
            prefs[Keys.READER_CAPTION_AUTO_AVOID_CORNERS] = clampedCaption.autoAvoidCorners
            prefs[Keys.READER_CAPTION_HEADER_HORIZONTAL_INSET_DP] = clampedCaption.headerHorizontalInsetDp
            prefs[Keys.READER_CAPTION_HEADER_VERTICAL_INSET_DP] = clampedCaption.headerVerticalInsetDp
            prefs[Keys.READER_CAPTION_FOOTER_HORIZONTAL_INSET_DP] = clampedCaption.footerHorizontalInsetDp
            prefs[Keys.READER_CAPTION_FOOTER_VERTICAL_INSET_DP] = clampedCaption.footerVerticalInsetDp
            val sanitizedAppearance = imported.readerAppearanceConfig.sanitized()
            prefs[Keys.READER_CUSTOM_FONT_PATH] = imported.readerCustomFontPath
            prefs[Keys.READER_CUSTOM_BG_PATH] = sanitizedAppearance.customBackgroundPath
            prefs[Keys.READER_CUSTOM_BG_ENABLED] = sanitizedAppearance.customBackgroundEnabled
            prefs[Keys.READER_CUSTOM_BG_IS_DARK] = sanitizedAppearance.customBackgroundIsDark
            prefs[Keys.READER_CUSTOM_BG_SCRIM_LEVEL] = sanitizedAppearance.customBackgroundScrimLevel.name
            prefs[Keys.READER_DAY_TEXT_COLOR_ARGB] = sanitizedAppearance.dayTextColorArgb
            prefs[Keys.READER_NIGHT_TEXT_COLOR_ARGB] = sanitizedAppearance.nightTextColorArgb
            prefs[Keys.READER_PAGE_TURN_MODE] = imported.readerPageTurnMode.name
            prefs[Keys.READER_COLUMN_MODE] = imported.readerColumnMode.name
            prefs[Keys.READER_TEXT_JUSTIFY_ENABLED] = imported.readerTextJustifyEnabled
            prefs[Keys.READER_PAPER_PRESET] = sanitizedAppearance.paperPreset.name
            prefs[Keys.LAST_DAY_PAPER_PRESET] = (imported.lastDayPaperPreset.takeIf { !it.isDark }
                ?: ReaderPaperPreset.PARCHMENT).name
            prefs[Keys.LAST_NIGHT_PAPER_PRESET] = (imported.lastNightPaperPreset.takeIf { it.isDark }
                ?: ReaderPaperPreset.CARBON_NIGHT).name
            prefs[Keys.LAST_DAY_USES_CUSTOM_BG] = imported.lastDayUsesCustomBackground &&
                sanitizedAppearance.hasSavedCustomBackground && !sanitizedAppearance.customBackgroundIsDark
            prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] = imported.lastNightUsesCustomBackground &&
                sanitizedAppearance.hasSavedCustomBackground && sanitizedAppearance.customBackgroundIsDark
            prefs[Keys.READER_KEEP_SCREEN_ON] = imported.readerKeepScreenOn
            prefs[Keys.READER_EDGE_BRIGHTNESS_DRAG] = imported.readerEdgeBrightnessDragEnabled
            prefs[Keys.VOLUME_KEY_PAGING_ENABLED] = imported.volumeKeyPagingEnabled
            prefs[Keys.AUTO_OPTIMIZE_CONNECTION_ENABLED] = imported.autoOptimizeConnectionEnabled
            prefs[Keys.TTS_AUTO_FALLBACK_ENABLED] = imported.ttsAutoFallbackEnabled
            prefs[Keys.TTS_SPEECH_RATE] = imported.ttsSpeechRate.coerceIn(
                Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
                Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
            )
            prefs[Keys.TTS_PITCH] = imported.ttsPitch.coerceIn(
                Wenku8UserPreferences.MIN_TTS_PITCH,
                Wenku8UserPreferences.MAX_TTS_PITCH,
            )
            prefs[Keys.TTS_DEFAULT_SLEEP_TIMER_MINUTES] =
                sanitizeSleepTimerMinutes(imported.ttsDefaultSleepTimerMinutes)
            prefs[Keys.TTS_FOLLOW_READING_PAGE] = imported.ttsFollowReadingPage
            prefs[Keys.TTS_PAUSE_ON_AUDIO_FOCUS_LOSS] = imported.ttsPauseOnAudioFocusLoss
            prefs[Keys.TTS_MEDIA_SKIP_ACTION] = imported.ttsMediaSkipAction.name
            prefs[Keys.TTS_TEXT_CLEANING_ENABLED] = imported.ttsTextCleaningEnabled
            prefs[Keys.TTS_PRONUNCIATION_RULES_JSON] = imported.ttsPronunciationRulesJson.trim()
            prefs[Keys.TTS_DUAL_VOICE_ENABLED] = imported.ttsDualVoiceEnabled
            prefs[Keys.TTS_DIALOGUE_GENDER_DETECTION_ENABLED] = imported.ttsDialogueGenderDetectionEnabled
            prefs[Keys.TTS_DIALOGUE_FEMALE_PITCH_BOOST] = imported.ttsDialogueFemalePitchBoost.coerceIn(
                Wenku8UserPreferences.MIN_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
                Wenku8UserPreferences.MAX_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
            )
            prefs[Keys.TTS_REMOTE_PROFILE_JSON] = imported.ttsRemoteProfileJson.trim()
        }
    }

    private fun mapPreferences(prefs: Preferences): Wenku8UserPreferences {
        val language = enumValueOrDefault(
            raw = prefs[Keys.APP_LANGUAGE],
            default = Wenku8API.AppLanguage.SC,
        )
        val themeMode = enumValueOrDefault(
            raw = prefs[Keys.THEME_MODE],
            default = Wenku8ThemeMode.CLASSIC_BLUE,
        )
        val defaultHome = enumValueOrDefault(
            raw = prefs[Keys.DEFAULT_HOME_DESTINATION],
            default = DefaultHomeDestination.LATEST,
        )
        val screenOrientationMode = enumValueOrDefault(
            raw = prefs[Keys.SCREEN_ORIENTATION_MODE],
            default = AppScreenOrientationMode.AUTO,
        )
        val bookshelfView = enumValueOrDefault(
            raw = prefs[Keys.BOOKSHELF_VIEW_MODE],
            default = BookshelfViewMode.GRID,
        )
        val bookshelfSort = enumValueOrDefault(
            raw = prefs[Keys.BOOKSHELF_SORT_MODE],
            default = BookshelfSortMode.MANUAL_ORDER,
        )
        val pageTurnMode = enumValueOrDefault(
            raw = prefs[Keys.READER_PAGE_TURN_MODE],
            default = ReaderPageTurnMode.COVER_SLIDE,
        )
        val columnMode = enumValueOrDefault(
            raw = prefs[Keys.READER_COLUMN_MODE],
            default = ReaderColumnMode.AUTO,
        )
        val paperPreset = enumValueOrDefault(
            raw = prefs[Keys.READER_PAPER_PRESET],
            default = ReaderPaperPreset.PARCHMENT,
        )
        val lastDayTheme = enumValueOrDefault(
            raw = prefs[Keys.LAST_DAY_THEME_MODE],
            default = Wenku8ThemeMode.CLASSIC_BLUE,
        ).takeIf {
            it == Wenku8ThemeMode.CLASSIC_BLUE || it == Wenku8ThemeMode.ARCHIVAL_DAY
        } ?: Wenku8ThemeMode.CLASSIC_BLUE
        val lastDayPaper = enumValueOrDefault(
            raw = prefs[Keys.LAST_DAY_PAPER_PRESET],
            default = ReaderPaperPreset.PARCHMENT,
        ).takeIf { !it.isDark } ?: ReaderPaperPreset.PARCHMENT
        val lastNightPaper = enumValueOrDefault(
            raw = prefs[Keys.LAST_NIGHT_PAPER_PRESET],
            default = ReaderPaperPreset.CARBON_NIGHT,
        ).takeIf { it.isDark } ?: ReaderPaperPreset.CARBON_NIGHT
        val customBgPath = prefs[Keys.READER_CUSTOM_BG_PATH] ?: ""
        val customBgEnabled = (prefs[Keys.READER_CUSTOM_BG_ENABLED] ?: customBgPath.isNotBlank()) &&
            customBgPath.isNotBlank()
        val customBgIsDark = prefs[Keys.READER_CUSTOM_BG_IS_DARK] ?: false
        val customBgScrimLevel = enumValueOrDefault(
            raw = prefs[Keys.READER_CUSTOM_BG_SCRIM_LEVEL],
            default = ReaderBackgroundScrimLevel.SOFT,
        )
        val dayTextColorArgb = ReaderAppearanceConfig.normalizeOpaqueArgbOrZero(
            prefs[Keys.READER_DAY_TEXT_COLOR_ARGB] ?: 0L,
        )
        val nightTextColorArgb = ReaderAppearanceConfig.normalizeOpaqueArgbOrZero(
            prefs[Keys.READER_NIGHT_TEXT_COLOR_ARGB] ?: 0L,
        )
        val einkEnabled = prefs[Keys.EINK_MODE_ENABLED] ?: (themeMode == Wenku8ThemeMode.E_INK)

        return Wenku8UserPreferences(
            appLanguage = language,
            themeMode = themeMode,
            einkModeEnabled = einkEnabled,
            defaultHomeDestination = defaultHome,
            screenOrientationMode = screenOrientationMode,
            bookshelfViewMode = bookshelfView,
            bookshelfSortMode = bookshelfSort,
            readerFontSizeSp = (prefs[Keys.READER_FONT_SIZE_SP]
                ?: Wenku8UserPreferences.DEFAULT_READER_FONT_SIZE_SP).coerceIn(
                Wenku8UserPreferences.MIN_READER_FONT_SIZE_SP,
                Wenku8UserPreferences.MAX_READER_FONT_SIZE_SP,
            ),
            readerLineDistanceDp = (prefs[Keys.READER_LINE_DISTANCE_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_LINE_DISTANCE_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_LINE_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_LINE_DISTANCE_DP,
            ),
            readerParagraphDistanceDp = (prefs[Keys.READER_PARAGRAPH_DISTANCE_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_PARAGRAPH_DISTANCE_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_PARAGRAPH_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_PARAGRAPH_DISTANCE_DP,
            ),
            readerPageEdgeDistanceDp = (prefs[Keys.READER_PAGE_EDGE_DISTANCE_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_PAGE_EDGE_DISTANCE_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_PAGE_EDGE_DISTANCE_DP,
                Wenku8UserPreferences.MAX_READER_PAGE_EDGE_DISTANCE_DP,
            ),
            readerCaptionAutoAvoidCorners = prefs[Keys.READER_CAPTION_AUTO_AVOID_CORNERS]
                ?: Wenku8UserPreferences.DEFAULT_READER_CAPTION_AUTO_AVOID_CORNERS,
            readerCaptionHeaderHorizontalInsetDp = (prefs[Keys.READER_CAPTION_HEADER_HORIZONTAL_INSET_DP]
                ?: prefs[Keys.LEGACY_READER_CAPTION_HORIZONTAL_INSET_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP,
                Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
            ),
            readerCaptionHeaderVerticalInsetDp = (prefs[Keys.READER_CAPTION_HEADER_VERTICAL_INSET_DP]
                ?: prefs[Keys.LEGACY_READER_CAPTION_VERTICAL_INSET_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP,
                Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
            ),
            readerCaptionFooterHorizontalInsetDp = (prefs[Keys.READER_CAPTION_FOOTER_HORIZONTAL_INSET_DP]
                ?: prefs[Keys.LEGACY_READER_CAPTION_HORIZONTAL_INSET_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_CAPTION_HORIZONTAL_INSET_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP,
                Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP,
            ),
            readerCaptionFooterVerticalInsetDp = (prefs[Keys.READER_CAPTION_FOOTER_VERTICAL_INSET_DP]
                ?: prefs[Keys.LEGACY_READER_CAPTION_VERTICAL_INSET_DP]
                ?: Wenku8UserPreferences.DEFAULT_READER_CAPTION_VERTICAL_INSET_DP).coerceIn(
                Wenku8UserPreferences.MIN_READER_CAPTION_VERTICAL_INSET_DP,
                Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP,
            ),
            readerCustomFontPath = prefs[Keys.READER_CUSTOM_FONT_PATH] ?: "",
            readerCustomBackgroundPath = customBgPath,
            readerCustomBackgroundEnabled = customBgEnabled,
            readerCustomBackgroundIsDark = customBgIsDark,
            readerCustomBackgroundScrimLevel = customBgScrimLevel,
            readerDayTextColorArgb = dayTextColorArgb,
            readerNightTextColorArgb = nightTextColorArgb,
            readerPageTurnMode = pageTurnMode,
            readerColumnMode = columnMode,
            readerTextJustifyEnabled = prefs[Keys.READER_TEXT_JUSTIFY_ENABLED]
                ?: Wenku8UserPreferences.DEFAULT_READER_TEXT_JUSTIFY_ENABLED,
            readerPaperPreset = paperPreset,
            lastDayThemeMode = lastDayTheme,
            lastDayPaperPreset = lastDayPaper,
            lastNightPaperPreset = lastNightPaper,
            lastDayUsesCustomBackground = prefs[Keys.LAST_DAY_USES_CUSTOM_BG] ?: false,
            lastNightUsesCustomBackground = prefs[Keys.LAST_NIGHT_USES_CUSTOM_BG] ?: false,
            readerKeepScreenOn = prefs[Keys.READER_KEEP_SCREEN_ON] ?: false,
            readerEdgeBrightnessDragEnabled = prefs[Keys.READER_EDGE_BRIGHTNESS_DRAG] ?: false,
            volumeKeyPagingEnabled = prefs[Keys.VOLUME_KEY_PAGING_ENABLED] ?: true,
            autoOptimizeConnectionEnabled = prefs[Keys.AUTO_OPTIMIZE_CONNECTION_ENABLED] ?: false,
            cachedNoticeText = prefs[Keys.CACHED_NOTICE_TEXT] ?: "",
            lastSeenNoticeHash = prefs[Keys.LAST_SEEN_NOTICE_HASH].orEmpty().trim(),
            legacyV1InternalMigrationVersion = prefs[Keys.LEGACY_V1_MIGRATION_VERSION] ?: 0,
            lastAutoUpdateCheckEpochMs = (prefs[Keys.LAST_AUTO_UPDATE_CHECK_EPOCH_MS] ?: 0L).coerceAtLeast(0L),
            dismissedUpdateVersionCode = (prefs[Keys.DISMISSED_UPDATE_VERSION_CODE] ?: 0).coerceAtLeast(0),
            lastKnownAvailableUpdateVersionCode =
                (prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_CODE] ?: 0).coerceAtLeast(0),
            lastKnownAvailableUpdateVersionName =
                prefs[Keys.LAST_KNOWN_AVAILABLE_UPDATE_VERSION_NAME].orEmpty().trim(),
            lastSeenUpdateVersionCode = (prefs[Keys.LAST_SEEN_UPDATE_VERSION_CODE] ?: 0).coerceAtLeast(0),
            ttsBackendType = enumValueOrDefault(
                raw = prefs[Keys.TTS_BACKEND_TYPE],
                default = TtsBackendType.SYSTEM,
            ),
            ttsPreferredEnginePackage = prefs[Keys.TTS_PREFERRED_ENGINE_PACKAGE].orEmpty().trim(),
            ttsFallbackEnginePackage = prefs[Keys.TTS_FALLBACK_ENGINE_PACKAGE].orEmpty().trim(),
            ttsAutoFallbackEnabled = prefs[Keys.TTS_AUTO_FALLBACK_ENABLED] ?: true,
            ttsPreferredVoiceName = prefs[Keys.TTS_PREFERRED_VOICE_NAME].orEmpty().trim(),
            ttsSpeechRate = (prefs[Keys.TTS_SPEECH_RATE]
                ?: Wenku8UserPreferences.DEFAULT_TTS_SPEECH_RATE).coerceIn(
                Wenku8UserPreferences.MIN_TTS_SPEECH_RATE,
                Wenku8UserPreferences.MAX_TTS_SPEECH_RATE,
            ),
            ttsPitch = (prefs[Keys.TTS_PITCH]
                ?: Wenku8UserPreferences.DEFAULT_TTS_PITCH).coerceIn(
                Wenku8UserPreferences.MIN_TTS_PITCH,
                Wenku8UserPreferences.MAX_TTS_PITCH,
            ),
            ttsDefaultSleepTimerMinutes = sanitizeSleepTimerMinutes(
                prefs[Keys.TTS_DEFAULT_SLEEP_TIMER_MINUTES] ?: Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF,
            ),
            ttsFollowReadingPage = prefs[Keys.TTS_FOLLOW_READING_PAGE] ?: true,
            ttsPauseOnAudioFocusLoss = prefs[Keys.TTS_PAUSE_ON_AUDIO_FOCUS_LOSS] ?: true,
            ttsMediaSkipAction = enumValueOrDefault(
                raw = prefs[Keys.TTS_MEDIA_SKIP_ACTION],
                default = TtsMediaSkipAction.SENTENCE,
            ),
            ttsTextCleaningEnabled = prefs[Keys.TTS_TEXT_CLEANING_ENABLED] ?: true,
            ttsPronunciationRulesJson = prefs[Keys.TTS_PRONUNCIATION_RULES_JSON].orEmpty().trim(),
            ttsDualVoiceEnabled = prefs[Keys.TTS_DUAL_VOICE_ENABLED] ?: false,
            ttsDialogueGenderDetectionEnabled = prefs[Keys.TTS_DIALOGUE_GENDER_DETECTION_ENABLED] ?: false,
            ttsDialogueFemaleVoiceName = prefs[Keys.TTS_DIALOGUE_FEMALE_VOICE_NAME].orEmpty().trim(),
            ttsDialogueMaleVoiceName = prefs[Keys.TTS_DIALOGUE_MALE_VOICE_NAME].orEmpty().trim(),
            ttsDialogueFemalePitchBoost = (prefs[Keys.TTS_DIALOGUE_FEMALE_PITCH_BOOST]
                ?: Wenku8UserPreferences.DEFAULT_TTS_DIALOGUE_FEMALE_PITCH_BOOST).coerceIn(
                Wenku8UserPreferences.MIN_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
                Wenku8UserPreferences.MAX_TTS_DIALOGUE_FEMALE_PITCH_BOOST,
            ),
            ttsRemoteProfileJson = prefs[Keys.TTS_REMOTE_PROFILE_JSON].orEmpty().trim(),
            donorHideAdsEnabled = prefs[Keys.DONOR_HIDE_ADS_ENABLED] ?: true,
            donorInAppUpdateEnabled = prefs[Keys.DONOR_IN_APP_UPDATE_ENABLED] ?: true,
            donorCardCollapsed = prefs[Keys.DONOR_CARD_COLLAPSED] ?: false,
            donorBadgeNotificationMode = enumValueOrDefault(
                raw = prefs[Keys.DONOR_BADGE_NOTIFICATION_MODE],
                default = DonorBadgeNotificationMode.DEFAULT,
            ),
        )
    }

    private fun sanitizeSleepTimerMinutes(raw: Int): Int = when {
        raw == Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER ->
            Wenku8UserPreferences.TTS_SLEEP_TIMER_END_OF_CHAPTER
        raw <= 0 -> Wenku8UserPreferences.TTS_SLEEP_TIMER_OFF
        else -> raw.coerceAtMost(Wenku8UserPreferences.MAX_TTS_SLEEP_TIMER_MINUTES)
    }

    private inline fun <reified E : Enum<E>> enumValueOrDefault(raw: String?, default: E): E {
        if (raw.isNullOrBlank()) return default
        return runCatching { enumValueOf<E>(raw) }.getOrDefault(default)
    }

    private object Keys {
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val EINK_MODE_ENABLED = booleanPreferencesKey("eink_mode_enabled")
        val DEFAULT_HOME_DESTINATION = stringPreferencesKey("default_home_destination")
        val SCREEN_ORIENTATION_MODE = stringPreferencesKey("screen_orientation_mode")
        val BOOKSHELF_VIEW_MODE = stringPreferencesKey("bookshelf_view_mode")
        val BOOKSHELF_SORT_MODE = stringPreferencesKey("bookshelf_sort_mode")
        val READER_FONT_SIZE_SP = intPreferencesKey("reader_font_size_sp")
        val READER_LINE_DISTANCE_DP = intPreferencesKey("reader_line_distance_dp")
        val READER_PARAGRAPH_DISTANCE_DP = intPreferencesKey("reader_paragraph_distance_dp")
        val READER_PAGE_EDGE_DISTANCE_DP = intPreferencesKey("reader_page_edge_distance_dp")
        val READER_CAPTION_AUTO_AVOID_CORNERS = booleanPreferencesKey("reader_caption_auto_avoid_corners")
        val READER_CAPTION_HEADER_HORIZONTAL_INSET_DP = intPreferencesKey("reader_caption_header_horizontal_inset_dp")
        val READER_CAPTION_HEADER_VERTICAL_INSET_DP = intPreferencesKey("reader_caption_header_vertical_inset_dp")
        val READER_CAPTION_FOOTER_HORIZONTAL_INSET_DP = intPreferencesKey("reader_caption_footer_horizontal_inset_dp")
        val READER_CAPTION_FOOTER_VERTICAL_INSET_DP = intPreferencesKey("reader_caption_footer_vertical_inset_dp")
        val LEGACY_READER_CAPTION_HORIZONTAL_INSET_DP = intPreferencesKey("reader_caption_horizontal_inset_dp")
        val LEGACY_READER_CAPTION_VERTICAL_INSET_DP = intPreferencesKey("reader_caption_vertical_inset_dp")
        val READER_CUSTOM_FONT_PATH = stringPreferencesKey("reader_custom_font_path")
        val READER_CUSTOM_BG_PATH = stringPreferencesKey("reader_custom_bg_path")
        val READER_CUSTOM_BG_ENABLED = booleanPreferencesKey("reader_custom_bg_enabled")
        val READER_CUSTOM_BG_IS_DARK = booleanPreferencesKey("reader_custom_bg_is_dark")
        val READER_CUSTOM_BG_SCRIM_LEVEL = stringPreferencesKey("reader_custom_bg_scrim_level")
        val READER_DAY_TEXT_COLOR_ARGB = longPreferencesKey("reader_day_text_color_argb")
        val READER_NIGHT_TEXT_COLOR_ARGB = longPreferencesKey("reader_night_text_color_argb")
        val READER_PAGE_TURN_MODE = stringPreferencesKey("reader_page_turn_mode")
        val READER_COLUMN_MODE = stringPreferencesKey("reader_column_mode")
        val READER_TEXT_JUSTIFY_ENABLED = booleanPreferencesKey("reader_text_justify_enabled")
        val READER_PAPER_PRESET = stringPreferencesKey("reader_paper_preset")
        val LAST_DAY_THEME_MODE = stringPreferencesKey("last_day_theme_mode")
        val LAST_DAY_PAPER_PRESET = stringPreferencesKey("last_day_paper_preset")
        val LAST_NIGHT_PAPER_PRESET = stringPreferencesKey("last_night_paper_preset")
        val LAST_DAY_USES_CUSTOM_BG = booleanPreferencesKey("last_day_uses_custom_bg")
        val LAST_NIGHT_USES_CUSTOM_BG = booleanPreferencesKey("last_night_uses_custom_bg")
        val READER_KEEP_SCREEN_ON = booleanPreferencesKey("reader_keep_screen_on")
        val READER_EDGE_BRIGHTNESS_DRAG = booleanPreferencesKey("reader_edge_brightness_drag")
        val VOLUME_KEY_PAGING_ENABLED = booleanPreferencesKey("volume_key_paging_enabled")
        val AUTO_OPTIMIZE_CONNECTION_ENABLED = booleanPreferencesKey("auto_optimize_connection_enabled")
        val CACHED_NOTICE_TEXT = stringPreferencesKey("cached_notice_text")
        val LAST_SEEN_NOTICE_HASH = stringPreferencesKey("last_seen_notice_hash")
        val LEGACY_V1_MIGRATION_VERSION = intPreferencesKey("legacy_v1_internal_migrated_version")
        val LAST_AUTO_UPDATE_CHECK_EPOCH_MS = longPreferencesKey("last_auto_update_check_epoch_ms")
        val DISMISSED_UPDATE_VERSION_CODE = intPreferencesKey("dismissed_update_version_code")
        val LAST_KNOWN_AVAILABLE_UPDATE_VERSION_CODE = intPreferencesKey("last_known_available_update_version_code")
        val LAST_KNOWN_AVAILABLE_UPDATE_VERSION_NAME = stringPreferencesKey("last_known_available_update_version_name")
        val LAST_SEEN_UPDATE_VERSION_CODE = intPreferencesKey("last_seen_update_version_code")
        val TTS_BACKEND_TYPE = stringPreferencesKey("tts_backend_type")
        val TTS_PREFERRED_ENGINE_PACKAGE = stringPreferencesKey("tts_preferred_engine_package")
        val TTS_FALLBACK_ENGINE_PACKAGE = stringPreferencesKey("tts_fallback_engine_package")
        val TTS_AUTO_FALLBACK_ENABLED = booleanPreferencesKey("tts_auto_fallback_enabled")
        val TTS_PREFERRED_VOICE_NAME = stringPreferencesKey("tts_preferred_voice_name")
        val TTS_SPEECH_RATE = floatPreferencesKey("tts_speech_rate")
        val TTS_PITCH = floatPreferencesKey("tts_pitch")
        val TTS_DEFAULT_SLEEP_TIMER_MINUTES = intPreferencesKey("tts_default_sleep_timer_minutes")
        val TTS_FOLLOW_READING_PAGE = booleanPreferencesKey("tts_follow_reading_page")
        val TTS_PAUSE_ON_AUDIO_FOCUS_LOSS = booleanPreferencesKey("tts_pause_on_audio_focus_loss")
        val TTS_MEDIA_SKIP_ACTION = stringPreferencesKey("tts_media_skip_action")
        val TTS_TEXT_CLEANING_ENABLED = booleanPreferencesKey("tts_text_cleaning_enabled")
        val TTS_PRONUNCIATION_RULES_JSON = stringPreferencesKey("tts_pronunciation_rules_json")
        val TTS_DUAL_VOICE_ENABLED = booleanPreferencesKey("tts_dual_voice_enabled")
        val TTS_DIALOGUE_GENDER_DETECTION_ENABLED = booleanPreferencesKey("tts_dialogue_gender_detection_enabled")
        val TTS_DIALOGUE_FEMALE_VOICE_NAME = stringPreferencesKey("tts_dialogue_female_voice_name")
        val TTS_DIALOGUE_MALE_VOICE_NAME = stringPreferencesKey("tts_dialogue_male_voice_name")
        val TTS_DIALOGUE_FEMALE_PITCH_BOOST = floatPreferencesKey("tts_dialogue_female_pitch_boost")
        val TTS_REMOTE_PROFILE_JSON = stringPreferencesKey("tts_remote_profile_json")
        val DONOR_HIDE_ADS_ENABLED = booleanPreferencesKey("donor_hide_ads_enabled")
        val DONOR_IN_APP_UPDATE_ENABLED = booleanPreferencesKey("donor_in_app_update_enabled")
        val DONOR_CARD_COLLAPSED = booleanPreferencesKey("donor_card_collapsed")
        val DONOR_BADGE_NOTIFICATION_MODE = stringPreferencesKey("donor_badge_notification_mode")
    }

    companion object {
        const val SETTINGS_DATASTORE_NAME = "settings"
        const val INITIAL_V1_MIGRATION_VERSION = 2
        const val CURRENT_V1_MIGRATION_VERSION = 3

        fun create(
            context: Context,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        ): UserPreferencesRepository {
            val appContext = context.applicationContext
            val store = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { appContext.preferencesDataStoreFile(SETTINGS_DATASTORE_NAME) },
            )
            return UserPreferencesRepository(store)
        }
    }
}
