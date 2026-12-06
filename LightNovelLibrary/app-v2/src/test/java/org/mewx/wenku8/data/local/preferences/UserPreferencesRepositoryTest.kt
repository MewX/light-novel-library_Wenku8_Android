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
    fun readerPaperPresetAndGlobalThemeModeStaySynchronizedBidirectionally() = runTest(UnconfinedTestDispatcher()) {
        val repository = createRepository(this)

        // Default starts on Classic Blue + Parchment
        val initial = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, initial.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PARCHMENT, initial.readerPaperPreset)

        // Pick Eye-Care Green day paper + Archival Day global theme
        repository.setReaderPaperPreset(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN)
        repository.setThemeMode(Wenku8ThemeMode.ARCHIVAL_DAY)
        val dayCustom = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.ARCHIVAL_DAY, dayCustom.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, dayCustom.readerPaperPreset)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, dayCustom.lastDayPaperPreset)
        assertEquals(Wenku8ThemeMode.ARCHIVAL_DAY, dayCustom.lastDayThemeMode)

        // Switching to Carbon Night inside Reader updates global themeMode atomically
        repository.setReaderPaperPreset(org.mewx.wenku8.reader.model.ReaderPaperPreset.CARBON_NIGHT)
        val carbonNight = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CARBON_NIGHT, carbonNight.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.CARBON_NIGHT, carbonNight.readerPaperPreset)

        // Switching to Pure AMOLED inside Reader updates global themeMode to PURE_AMOLED
        repository.setReaderPaperPreset(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED)
        val pureAmoled = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.PURE_AMOLED, pureAmoled.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.PURE_AMOLED, pureAmoled.readerPaperPreset)

        // Switching back to day paper restores remembered day global theme (ARCHIVAL_DAY)
        repository.setReaderPaperPreset(pureAmoled.lastDayPaperPreset)
        val restoredDay = repository.preferencesFlow.first()
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, restoredDay.readerPaperPreset)
        assertEquals(Wenku8ThemeMode.ARCHIVAL_DAY, restoredDay.themeMode)

        // Switching global theme to CARBON_NIGHT and back to CLASSIC_BLUE also syncs reader paper preset
        repository.setThemeMode(Wenku8ThemeMode.CARBON_NIGHT)
        assertEquals(
            org.mewx.wenku8.reader.model.ReaderPaperPreset.CARBON_NIGHT,
            repository.preferencesFlow.first().readerPaperPreset,
        )
        repository.setThemeMode(Wenku8ThemeMode.CLASSIC_BLUE)
        val backToBlue = repository.preferencesFlow.first()
        assertEquals(Wenku8ThemeMode.CLASSIC_BLUE, backToBlue.themeMode)
        assertEquals(org.mewx.wenku8.reader.model.ReaderPaperPreset.EYE_CARE_GREEN, backToBlue.readerPaperPreset)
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
}
