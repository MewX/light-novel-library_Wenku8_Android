package org.mewx.wenku8.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.local.preferences.Wenku8UserPreferences
import org.mewx.wenku8.data.repository.BackupArchiveMode
import org.mewx.wenku8.data.repository.BackupArchiveRepository
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppScreenOrientationModeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun orientationMode_mapsToExpectedActivityInfoConstantsAndStrings() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            AppScreenOrientationMode.AUTO.toActivityInfoOrientation(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            AppScreenOrientationMode.PORTRAIT.toActivityInfoOrientation(),
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            AppScreenOrientationMode.LANDSCAPE.toActivityInfoOrientation(),
        )

        AppScreenOrientationMode.entries.forEach { mode ->
            assertTrue(
                "Expected non-blank localized label for $mode",
                context.getString(mode.labelResId).isNotBlank(),
            )
        }
    }

    @Test
    fun isSystemIgnoringAppOrientationLock_coversApiLevelWidthAndMultiWindowMatrix() {
        // Android 15 and below honor app orientation locks on both phones and tablets (full-screen).
        assertFalse(isSystemIgnoringAppOrientationLock(sdkInt = 35, smallestScreenWidthDp = 412, isInMultiWindowMode = false))
        assertFalse(isSystemIgnoringAppOrientationLock(sdkInt = 35, smallestScreenWidthDp = 720, isInMultiWindowMode = false))

        // Android 16+ honors locks on compact screens (sw < 600dp) and ignores them on large screens (sw >= 600dp).
        assertFalse(isSystemIgnoringAppOrientationLock(sdkInt = 36, smallestScreenWidthDp = 599, isInMultiWindowMode = false))
        assertTrue(isSystemIgnoringAppOrientationLock(sdkInt = 36, smallestScreenWidthDp = 600, isInMultiWindowMode = false))
        assertTrue(isSystemIgnoringAppOrientationLock(sdkInt = 37, smallestScreenWidthDp = 840, isInMultiWindowMode = false))

        // Multi-window / split-screen always delegates orientation to the system on every API level.
        assertTrue(isSystemIgnoringAppOrientationLock(sdkInt = 24, smallestScreenWidthDp = 360, isInMultiWindowMode = true))
        assertTrue(isSystemIgnoringAppOrientationLock(sdkInt = 34, smallestScreenWidthDp = 412, isInMultiWindowMode = true))
        assertTrue(isSystemIgnoringAppOrientationLock(sdkInt = 37, smallestScreenWidthDp = 412, isInMultiWindowMode = true))
    }

    @Test
    fun applyScreenOrientationMode_updatesIdempotentlyAndHandlesPlatformRejectionSafely() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

        assertFalse(activity.applyScreenOrientationMode(AppScreenOrientationMode.AUTO))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)

        assertTrue(activity.applyScreenOrientationMode(AppScreenOrientationMode.PORTRAIT))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
        assertFalse(activity.applyScreenOrientationMode(AppScreenOrientationMode.PORTRAIT))

        assertTrue(activity.applyScreenOrientationMode(AppScreenOrientationMode.LANDSCAPE))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
        assertFalse(activity.applyScreenOrientationMode(AppScreenOrientationMode.LANDSCAPE))

        assertTrue(activity.applyScreenOrientationMode(AppScreenOrientationMode.AUTO))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, activity.requestedOrientation)

        val throwingActivity = object : Activity() {
            override fun getRequestedOrientation(): Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            override fun setRequestedOrientation(requestedOrientation: Int) {
                throw IllegalStateException("Only fullscreen opaque activities can request orientation")
            }
        }
        assertFalse(throwingActivity.applyScreenOrientationMode(AppScreenOrientationMode.PORTRAIT))
    }

    @Test
    fun findOrientationHostActivity_unwrapsNestedContextWrappersAndReturnsNullForApplication() {
        val appContext = ApplicationProvider.getApplicationContext<Context>()
        assertNull(appContext.findOrientationHostActivity())

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertSame(activity, activity.findOrientationHostActivity())

        val nested = ContextWrapper(ContextWrapper(activity))
        assertSame(activity, nested.findOrientationHostActivity())
    }

    @Test
    fun userPreferencesRepository_persistsScreenOrientationAndSafelyFallsBackOnCorruptedValue() = runTest {
        val prefsFile = File(tempFolder.newFolder("prefs_orientation"), "settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { prefsFile },
        )
        val repository = UserPreferencesRepository(dataStore)

        // Defaults to AUTO.
        assertEquals(AppScreenOrientationMode.AUTO, repository.preferencesFlow.first().screenOrientationMode)

        repository.setScreenOrientationMode(AppScreenOrientationMode.PORTRAIT)
        assertEquals(AppScreenOrientationMode.PORTRAIT, repository.preferencesFlow.first().screenOrientationMode)

        repository.setScreenOrientationMode(AppScreenOrientationMode.LANDSCAPE)
        assertEquals(AppScreenOrientationMode.LANDSCAPE, repository.preferencesFlow.first().screenOrientationMode)

        // Unknown / corrupted string token falls back safely to AUTO.
        dataStore.edit { it[stringPreferencesKey("screen_orientation_mode")] = "UPSIDE_DOWN_BROKEN" }
        assertEquals(AppScreenOrientationMode.AUTO, repository.preferencesFlow.first().screenOrientationMode)

        // Portable import updates persisted mode.
        repository.applyImportedPortablePreferences(
            Wenku8UserPreferences(screenOrientationMode = AppScreenOrientationMode.PORTRAIT),
        )
        assertEquals(AppScreenOrientationMode.PORTRAIT, repository.preferencesFlow.first().screenOrientationMode)
    }

    @Test
    fun backupArchiveRepository_roundTripsScreenOrientationAndPreservesLocalFallbackForLegacyBackups() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceDbFile = File(tempFolder.newFolder("src_db"), "source.db")
        val destDbFile = File(tempFolder.newFolder("dst_db"), "dest.db")
        val sourceDb = Room.databaseBuilder(context, Wenku8Database::class.java, sourceDbFile.absolutePath)
            .allowMainThreadQueries()
            .build()
        val destDb = Room.databaseBuilder(context, Wenku8Database::class.java, destDbFile.absolutePath)
            .allowMainThreadQueries()
            .build()

        try {
            val sourcePrefs = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder("src_prefs"), "settings.preferences_pb") },
                ),
            )
            val destPrefs = UserPreferencesRepository(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(tempFolder.newFolder("dst_prefs"), "settings.preferences_pb") },
                ),
            )
            sourcePrefs.setScreenOrientationMode(AppScreenOrientationMode.LANDSCAPE)

            val srcRoot = tempFolder.newFolder("src_root")
            val dstRoot = tempFolder.newFolder("dst_root")
            val srcCache = tempFolder.newFolder("src_cache")
            val dstCache = tempFolder.newFolder("dst_cache")
            val sourceBackup = BackupArchiveRepository(
                database = sourceDb,
                userPreferencesRepository = sourcePrefs,
                cacheRootProvider = { srcCache },
                assetRootsProvider = { listOf(srcRoot) },
            )
            val destBackup = BackupArchiveRepository(
                database = destDb,
                userPreferencesRepository = destPrefs,
                cacheRootProvider = { dstCache },
                assetRootsProvider = { listOf(dstRoot) },
            )

            val exportedBytes = ByteArrayOutputStream()
            assertTrue(sourceBackup.exportBackupArchive(BackupArchiveMode.LIGHT_SAVE, exportedBytes).isSuccess)

            // Import into a clean destination -> restores LANDSCAPE.
            assertTrue(
                destBackup.importBackupArchiveSmartMerge(ByteArrayInputStream(exportedBytes.toByteArray())).isSuccess,
            )
            assertEquals(AppScreenOrientationMode.LANDSCAPE, destPrefs.preferencesFlow.first().screenOrientationMode)

            // Simulate an older backup archive whose settings.json predates screenOrientationMode:
            // importing it must keep the local preference (PORTRAIT) instead of crashing or resetting.
            destPrefs.setScreenOrientationMode(AppScreenOrientationMode.PORTRAIT)
            val legacyZipBytes = stripJsonFieldFromZipEntry(
                zipBytes = exportedBytes.toByteArray(),
                targetEntry = BackupArchiveRepository.ENTRY_SETTINGS_JSON,
                fieldToRemove = "screenOrientationMode",
            )
            assertTrue(destBackup.importBackupArchiveSmartMerge(ByteArrayInputStream(legacyZipBytes)).isSuccess)
            assertEquals(AppScreenOrientationMode.PORTRAIT, destPrefs.preferencesFlow.first().screenOrientationMode)
        } finally {
            sourceDb.close()
            destDb.close()
        }
    }

    private fun stripJsonFieldFromZipEntry(
        zipBytes: ByteArray,
        targetEntry: String,
        fieldToRemove: String,
    ): ByteArray {
        val output = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            ZipOutputStream(output).use { zos ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val bytes = zis.readBytes()
                    zos.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == targetEntry) {
                        val json = JSONObject(String(bytes, StandardCharsets.UTF_8))
                        json.remove(fieldToRemove)
                        zos.write(json.toString(2).toByteArray(StandardCharsets.UTF_8))
                    } else {
                        zos.write(bytes)
                    }
                    zos.closeEntry()
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        return output.toByteArray()
    }
}
