package org.mewx.wenku8.data.local.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.ui.navigation.DefaultHomeDestination
import org.mewx.wenku8.ui.theme.Wenku8ThemeMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserPreferencesRepositoryTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun createRepository(scope: TestScope): UserPreferencesRepository {
        val testFile = File(temporaryFolder.newFolder(), "test_settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope.backgroundScope,
            produceFile = { testFile },
        )
        return UserPreferencesRepository(dataStore)
    }

    @Test
    fun defaultPreferencesMatchV1ParityAndDefaultLatestHome() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)
        val defaults = repository.preferencesFlow.first()

        assertEquals(Wenku8API.AppLanguage.SC, defaults.appLanguage)
        assertEquals(DefaultHomeDestination.LATEST, defaults.defaultHomeDestination)
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, defaults.themeMode)
        assertFalse(defaults.einkModeEnabled)
        assertEquals(18, defaults.readerFontSizeSp)
        assertEquals(16, defaults.readerLineDistanceDp)
        assertEquals(20, defaults.readerParagraphDistanceDp)
        assertEquals(8, defaults.readerPageEdgeDistanceDp)
        assertTrue(defaults.readerCaptionAutoAvoidCorners)
        assertEquals(0, defaults.readerCaptionHeaderHorizontalInsetDp)
        assertEquals(0, defaults.readerCaptionHeaderVerticalInsetDp)
        assertEquals(0, defaults.readerCaptionFooterHorizontalInsetDp)
        assertEquals(0, defaults.readerCaptionFooterVerticalInsetDp)
        assertTrue(defaults.volumeKeyPagingEnabled)
        assertFalse(defaults.autoOptimizeConnectionEnabled)
        assertEquals(org.mewx.wenku8.reader.model.ReaderColumnMode.AUTO, defaults.readerColumnMode)
        assertFalse(defaults.readerTextJustifyEnabled)
    }

    @Test
    fun readerTextJustifyEnabledPersistsAndImportsPortably() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)
        assertFalse(repository.preferencesFlow.first().readerTextJustifyEnabled)

        repository.setReaderTextJustifyEnabled(true)
        assertTrue(repository.preferencesFlow.first().readerTextJustifyEnabled)

        repository.setReaderTextJustifyEnabled(false)
        assertFalse(repository.preferencesFlow.first().readerTextJustifyEnabled)

        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(readerTextJustifyEnabled = true),
        )
        assertTrue(repository.preferencesFlow.first().readerTextJustifyEnabled)
    }

    @Test
    fun readerColumnModePersistsAndImportsPortably() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderColumnMode.AUTO,
            repository.preferencesFlow.first().readerColumnMode,
        )

        repository.setReaderColumnMode(org.mewx.wenku8.reader.model.ReaderColumnMode.SINGLE)
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderColumnMode.SINGLE,
            repository.preferencesFlow.first().readerColumnMode,
        )

        repository.setReaderColumnMode(org.mewx.wenku8.reader.model.ReaderColumnMode.DUAL)
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderColumnMode.DUAL,
            repository.preferencesFlow.first().readerColumnMode,
        )

        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(readerColumnMode = org.mewx.wenku8.reader.model.ReaderColumnMode.AUTO),
        )
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderColumnMode.AUTO,
            repository.preferencesFlow.first().readerColumnMode,
        )
    }

    @Test
    fun legacyV1SettingsMigrationPreservesAllElevenSettingItemsAndClampsBounds() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)

        val legacyMap = mapOf(
            "version" to "1",
            "language" to "TC",
            "eink_mode" to "1",
            "menu_bg_id" to "0",
            "menu_bg_path" to "/data/user/0/org.mewx.wenku8/files/custom/banner.png",
            "reader_font_size" to "26",
            "reader_line_distance" to "22",
            "reader_paragraph_distance" to "34",
            "reader_paragraph_edge_distance" to "14",
            "reader_font_path" to "/data/user/0/org.mewx.wenku8/files/custom/LXGWWenKai.ttf",
            "reader_background_path" to "0",
        )

        repository.applyMigratedLegacyV1Settings(
            migratedSettings = legacyMap,
            cachedNoticeText = "文库公告测试",
        )
        repository.setDefaultHomeDestination(DefaultHomeDestination.BOOKSHELF)

        val migrated = repository.preferencesFlow.first()
        assertEquals(Wenku8API.AppLanguage.TC, migrated.appLanguage)
        assertTrue(migrated.einkModeEnabled)
        assertEquals(Wenku8ThemeMode.E_INK, migrated.themeMode)
        assertEquals(26, migrated.readerFontSizeSp)
        assertEquals(22, migrated.readerLineDistanceDp)
        assertEquals(34, migrated.readerParagraphDistanceDp)
        assertEquals(14, migrated.readerPageEdgeDistanceDp)
        assertEquals("/data/user/0/org.mewx.wenku8/files/custom/LXGWWenKai.ttf", migrated.readerCustomFontPath)
        assertEquals("", migrated.readerCustomBackgroundPath)
        assertEquals("文库公告测试", migrated.cachedNoticeText)
        assertEquals(DefaultHomeDestination.BOOKSHELF, migrated.defaultHomeDestination)
        // Applying legacy settings must NOT prematurely stamp LEGACY_V1_MIGRATION_VERSION (#256).
        assertEquals(0, migrated.legacyV1InternalMigrationVersion)

        repository.markLegacyV1MigrationCompleted(UserPreferencesRepository.INITIAL_V1_MIGRATION_VERSION)
        assertEquals(
            UserPreferencesRepository.INITIAL_V1_MIGRATION_VERSION,
            repository.preferencesFlow.first().legacyV1InternalMigrationVersion,
        )
        repository.markLegacyV1MigrationCompleted(UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION)
        assertEquals(
            UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
            repository.preferencesFlow.first().legacyV1InternalMigrationVersion,
        )
        // Version stamp must be strictly monotonic and never regress.
        repository.markLegacyV1MigrationCompleted(UserPreferencesRepository.INITIAL_V1_MIGRATION_VERSION)
        assertEquals(
            UserPreferencesRepository.CURRENT_V1_MIGRATION_VERSION,
            repository.preferencesFlow.first().legacyV1InternalMigrationVersion,
        )

        // Out-of-range typography inputs clamp cleanly to global caps [8..72], [0..64], [0..96], [0..96].
        repository.setReaderTypography(
            fontSizeSp = 99,
            lineDistanceDp = -5,
            paragraphDistanceDp = 999,
            pageEdgeDistanceDp = 128,
        )
        val clamped = repository.preferencesFlow.first()
        assertEquals(72, clamped.readerFontSizeSp)
        assertEquals(0, clamped.readerLineDistanceDp)
        assertEquals(96, clamped.readerParagraphDistanceDp)
        assertEquals(96, clamped.readerPageEdgeDistanceDp)

        // Large-screen tablet / accessibility values persist losslessly without truncation
        repository.setReaderTypography(
            fontSizeSp = 56,
            lineDistanceDp = 48,
            paragraphDistanceDp = 72,
            pageEdgeDistanceDp = 64,
        )
        val tabletSized = repository.preferencesFlow.first()
        assertEquals(56, tabletSized.readerFontSizeSp)
        assertEquals(48, tabletSized.readerLineDistanceDp)
        assertEquals(72, tabletSized.readerParagraphDistanceDp)
        assertEquals(64, tabletSized.readerPageEdgeDistanceDp)

        // Portable backup import also preserves tablet values and clamps corrupted extremes safely
        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(
                readerFontSizeSp = 64,
                readerLineDistanceDp = 54,
                readerParagraphDistanceDp = 84,
                readerPageEdgeDistanceDp = 80,
            ),
        )
        val importedTablet = repository.preferencesFlow.first()
        assertEquals(64, importedTablet.readerFontSizeSp)
        assertEquals(54, importedTablet.readerLineDistanceDp)
        assertEquals(84, importedTablet.readerParagraphDistanceDp)
        assertEquals(80, importedTablet.readerPageEdgeDistanceDp)

        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(
                readerFontSizeSp = 200,
                readerLineDistanceDp = 150,
                readerParagraphDistanceDp = -12,
                readerPageEdgeDistanceDp = 300,
            ),
        )
        val importedClamped = repository.preferencesFlow.first()
        assertEquals(72, importedClamped.readerFontSizeSp)
        assertEquals(64, importedClamped.readerLineDistanceDp)
        assertEquals(0, importedClamped.readerParagraphDistanceDp)
        assertEquals(96, importedClamped.readerPageEdgeDistanceDp)
    }

    @Test
    fun readerPaperPresetAndGlobalThemeModeStayCompletelyDecoupled() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)

        // Default starts on Classic Blue + Parchment
        val initial = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, initial.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT, initial.readerPaperPreset)

        // Issue #254: Switching global theme to CARBON_NIGHT or PURE_AMOLED never overwrites Parchment paper!
        repository.setThemeMode(Wenku8ThemeMode.CARBON_NIGHT)
        val darkAppWithParchment = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CARBON_NIGHT, darkAppWithParchment.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT, darkAppWithParchment.readerPaperPreset)

        repository.setThemeMode(Wenku8ThemeMode.PURE_AMOLED)
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT,
            repository.preferencesFlow.first().readerPaperPreset,
        )

        // Picking Eye-Care Green or Pure AMOLED inside Reader NEVER alters global themeMode!
        repository.setReaderPaperPreset(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN)
        val greenPaperDarkGlobal = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.PURE_AMOLED, greenPaperDarkGlobal.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, greenPaperDarkGlobal.readerPaperPreset)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, greenPaperDarkGlobal.lastDayPaperPreset)

        repository.setReaderPaperPreset(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED)
        val amoledPaperStillAmoledGlobal = repository.preferencesFlow.first()
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED, amoledPaperStillAmoledGlobal.readerPaperPreset)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED, amoledPaperStillAmoledGlobal.lastNightPaperPreset)

        // Changing global theme back to CLASSIC_BLUE leaves reader on PURE_AMOLED!
        repository.setThemeMode(Wenku8ThemeMode.CLASSIC_BLUE)
        val lightGlobalNightPaper = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, lightGlobalNightPaper.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED, lightGlobalNightPaper.readerPaperPreset)

        // Toggling Reader Day/Night round-trips remembered day (EYE_CARE_GREEN) <-> night (PURE_AMOLED) without touching themeMode!
        repository.toggleReaderDayNight()
        val toggledToDay = repository.preferencesFlow.first()
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, toggledToDay.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, toggledToDay.themeMode)

        repository.toggleReaderDayNight()
        val toggledBackToNight = repository.preferencesFlow.first()
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED, toggledBackToNight.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, toggledBackToNight.themeMode)
    }

    @Test
    fun readerAppearanceConfigPersistsDarkCustomBgPerPolarityInkAndImportsPortably() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)
        repository.setThemeMode(Wenku8ThemeMode.CARBON_NIGHT)

        // Issue #122: Configure dark custom background image + pure white night ink + NONE scrim
        val darkCustomAppearance = ReaderAppearanceConfig(
            paperPreset = org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT,
            customBackgroundPath = "/data/user/0/org.mewx.wenku8/files/custom/reader_background",
            customBackgroundEnabled = true,
            customBackgroundIsDark = true,
            customBackgroundScrimLevel = org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel.NONE,
            dayTextColorArgb = 0xFF3B2E1EL,
            nightTextColorArgb = 0xFFFFFFFFL,
        )
        repository.setReaderAppearanceConfig(darkCustomAppearance)
        val saved = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CARBON_NIGHT, saved.themeMode)
        assertEquals(darkCustomAppearance, saved.readerAppearanceConfig)
        assertTrue(saved.readerAppearanceConfig.isDarkCanvas)
        assertEquals(0xFFFFFFFFL, saved.readerAppearanceConfig.activeTextColorOverrideArgb)

        // Toggling Day switches to Parchment with customBackgroundEnabled=false (day ink = 0xFF3B2E1E),
        // and toggling Night restores the dark custom background image with white ink!
        repository.toggleReaderDayNight()
        val dayAfterToggle = repository.preferencesFlow.first()
        assertFalse(dayAfterToggle.readerCustomBackgroundEnabled)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT, dayAfterToggle.readerPaperPreset)
        assertEquals(0xFF3B2E1EL, dayAfterToggle.readerAppearanceConfig.activeTextColorOverrideArgb)

        repository.toggleReaderDayNight()
        val nightRestored = repository.preferencesFlow.first()
        assertTrue(nightRestored.readerCustomBackgroundEnabled)
        assertTrue(nightRestored.readerCustomBackgroundIsDark)
        assertEquals(0xFFFFFFFFL, nightRestored.readerAppearanceConfig.activeTextColorOverrideArgb)

        // Selecting a built-in preset keeps the saved background path intact while switching away cleanly
        repository.setReaderPaperPreset(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN)
        val afterPresetTap = repository.preferencesFlow.first()
        assertFalse(afterPresetTap.readerCustomBackgroundEnabled)
        assertTrue(afterPresetTap.readerAppearanceConfig.hasSavedCustomBackground)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, afterPresetTap.readerPaperPreset)

        // Portable import restores all appearance fields atomically
        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(
                themeMode = Wenku8ThemeMode.PURE_AMOLED,
                readerPaperPreset = org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT,
                readerCustomBackgroundPath = "/custom/dark_star.png",
                readerCustomBackgroundEnabled = true,
                readerCustomBackgroundIsDark = true,
                readerCustomBackgroundScrimLevel = org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel.HIGH_CONTRAST,
                readerDayTextColorArgb = 0xFF1A1B1EL,
                readerNightTextColorArgb = 0xFFE8DEC8L,
            ),
        )
        val imported = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.PURE_AMOLED, imported.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT, imported.readerPaperPreset)
        assertTrue(imported.readerCustomBackgroundEnabled)
        assertTrue(imported.readerCustomBackgroundIsDark)
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderBackgroundScrimLevel.HIGH_CONTRAST,
            imported.readerCustomBackgroundScrimLevel,
        )
        assertEquals(0xFF1A1B1EL, imported.readerDayTextColorArgb)
        assertEquals(0xFFE8DEC8L, imported.readerNightTextColorArgb)
    }

    @Test
    fun updateCheckPreferencesPersistAndClampNegativeValues() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)
        val initial = repository.preferencesFlow.first()
        assertEquals(0L, initial.lastAutoUpdateCheckEpochMs)
        assertEquals(0, initial.dismissedUpdateVersionCode)

        repository.recordAutoUpdateCheck(1_700_000_000_000L)
        repository.setDismissedUpdateVersionCode(105)
        val updated = repository.preferencesFlow.first()
        assertEquals(1_700_000_000_000L, updated.lastAutoUpdateCheckEpochMs)
        assertEquals(105, updated.dismissedUpdateVersionCode)

        repository.recordAutoUpdateCheck(-42L)
        repository.setDismissedUpdateVersionCode(-7)
        val clamped = repository.preferencesFlow.first()
        assertEquals(0L, clamped.lastAutoUpdateCheckEpochMs)
        assertEquals(0, clamped.dismissedUpdateVersionCode)
    }

    @Test
    fun readerCaptionLayoutPreferencesPersistClampAndImportPortably() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)
        val defaults = repository.preferencesFlow.first()
        assertEquals(ReaderCaptionLayoutConfig.Default, defaults.readerCaptionLayoutConfig)

        repository.setReaderCaptionLayout(
            ReaderCaptionLayoutConfig(
                autoAvoidCorners = false,
                headerHorizontalInsetDp = 4,
                headerVerticalInsetDp = -18,
                footerHorizontalInsetDp = 18,
                footerVerticalInsetDp = 10,
            ),
        )
        val updated = repository.preferencesFlow.first()
        assertFalse(updated.readerCaptionAutoAvoidCorners)
        assertEquals(4, updated.readerCaptionHeaderHorizontalInsetDp)
        assertEquals(-18, updated.readerCaptionHeaderVerticalInsetDp)
        assertTrue(updated.readerCaptionLayoutConfig.hasHeaderOffsets)
        assertTrue(updated.readerCaptionLayoutConfig.isCustomized)
        assertEquals(18, updated.readerCaptionFooterHorizontalInsetDp)
        assertEquals(10, updated.readerCaptionFooterVerticalInsetDp)

        // Out-of-range writes clamp safely into supported bounds per edge (header vertical allows down to -48dp).
        repository.setReaderCaptionLayout(
            ReaderCaptionLayoutConfig(
                autoAvoidCorners = true,
                headerHorizontalInsetDp = -8,
                headerVerticalInsetDp = -120,
                footerHorizontalInsetDp = 999,
                footerVerticalInsetDp = -12,
            ),
        )
        val clamped = repository.preferencesFlow.first()
        assertTrue(clamped.readerCaptionAutoAvoidCorners)
        assertEquals(Wenku8UserPreferences.MIN_READER_CAPTION_HORIZONTAL_INSET_DP, clamped.readerCaptionHeaderHorizontalInsetDp)
        assertEquals(Wenku8UserPreferences.MIN_READER_CAPTION_HEADER_VERTICAL_INSET_DP, clamped.readerCaptionHeaderVerticalInsetDp)
        assertEquals(Wenku8UserPreferences.MAX_READER_CAPTION_HORIZONTAL_INSET_DP, clamped.readerCaptionFooterHorizontalInsetDp)
        assertEquals(Wenku8UserPreferences.MIN_READER_CAPTION_VERTICAL_INSET_DP, clamped.readerCaptionFooterVerticalInsetDp)

        // Portable import clamps and restores all five fields atomically (including negative header lift).
        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(
                readerCaptionAutoAvoidCorners = false,
                readerCaptionHeaderHorizontalInsetDp = 6,
                readerCaptionHeaderVerticalInsetDp = -24,
                readerCaptionFooterHorizontalInsetDp = 26,
                readerCaptionFooterVerticalInsetDp = 99,
            ),
        )
        val imported = repository.preferencesFlow.first()
        assertFalse(imported.readerCaptionAutoAvoidCorners)
        assertEquals(6, imported.readerCaptionHeaderHorizontalInsetDp)
        assertEquals(-24, imported.readerCaptionHeaderVerticalInsetDp)
        assertEquals(26, imported.readerCaptionFooterHorizontalInsetDp)
        assertEquals(Wenku8UserPreferences.MAX_READER_CAPTION_VERTICAL_INSET_DP, imported.readerCaptionFooterVerticalInsetDp)
    }

    @Test
    fun `lastSeenNoticeHash defaults to empty and persists trimmed digest`() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)

        assertEquals("", repository.preferencesFlow.first().lastSeenNoticeHash)

        repository.setLastSeenNoticeHash("  abc123def456  ")
        assertEquals("abc123def456", repository.preferencesFlow.first().lastSeenNoticeHash)

        repository.setLastSeenNoticeHash("")
        assertEquals("", repository.preferencesFlow.first().lastSeenNoticeHash)
    }

    @Test
    fun `donorBadgeNotificationMode and known or seen update versions default safely and persist`() =
        runTest(UnconfinedTestDispatcher()) {
            val repository = createRepository(this)

            val defaults = repository.preferencesFlow.first()
            assertEquals(DonorBadgeNotificationMode.DEFAULT, defaults.donorBadgeNotificationMode)
            assertEquals(0, defaults.lastKnownAvailableUpdateVersionCode)
            assertEquals("", defaults.lastKnownAvailableUpdateVersionName)
            assertEquals(0, defaults.lastSeenUpdateVersionCode)

            repository.setDonorBadgeNotificationMode(DonorBadgeNotificationMode.SHOW_ONCE)
            assertEquals(
                DonorBadgeNotificationMode.SHOW_ONCE,
                repository.preferencesFlow.first().donorBadgeNotificationMode,
            )
            repository.setDonorBadgeNotificationMode(DonorBadgeNotificationMode.OFF)
            assertEquals(
                DonorBadgeNotificationMode.OFF,
                repository.preferencesFlow.first().donorBadgeNotificationMode,
            )
            repository.setDonorBadgeNotificationMode(DonorBadgeNotificationMode.DEFAULT)
            assertEquals(
                DonorBadgeNotificationMode.DEFAULT,
                repository.preferencesFlow.first().donorBadgeNotificationMode,
            )

            // Record known available update with version name, preserve name on null re-record of same code
            repository.recordKnownAvailableUpdate(116, "  2.3.3  ")
            var snapshot = repository.preferencesFlow.first()
            assertEquals(116, snapshot.lastKnownAvailableUpdateVersionCode)
            assertEquals("2.3.3", snapshot.lastKnownAvailableUpdateVersionName)

            repository.recordKnownAvailableUpdate(116, null)
            snapshot = repository.preferencesFlow.first()
            assertEquals(116, snapshot.lastKnownAvailableUpdateVersionCode)
            assertEquals("2.3.3", snapshot.lastKnownAvailableUpdateVersionName)

            // Recording a newer version without a name clears stale name from older version
            repository.recordKnownAvailableUpdate(117, null)
            snapshot = repository.preferencesFlow.first()
            assertEquals(117, snapshot.lastKnownAvailableUpdateVersionCode)
            assertEquals("", snapshot.lastKnownAvailableUpdateVersionName)

            // Clear resets both fields; negative values clamp to 0
            repository.clearKnownAvailableUpdate()
            snapshot = repository.preferencesFlow.first()
            assertEquals(0, snapshot.lastKnownAvailableUpdateVersionCode)
            assertEquals("", snapshot.lastKnownAvailableUpdateVersionName)

            repository.recordKnownAvailableUpdate(-5, "bad")
            snapshot = repository.preferencesFlow.first()
            assertEquals(0, snapshot.lastKnownAvailableUpdateVersionCode)
            assertEquals("", snapshot.lastKnownAvailableUpdateVersionName)

            // Seen update version clamps negative values and persists positive version codes
            repository.setLastSeenUpdateVersionCode(-10)
            assertEquals(0, repository.preferencesFlow.first().lastSeenUpdateVersionCode)
            repository.setLastSeenUpdateVersionCode(117)
            assertEquals(117, repository.preferencesFlow.first().lastSeenUpdateVersionCode)
        }
}
