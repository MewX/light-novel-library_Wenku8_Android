package org.mewx.wenku8.data.update

import android.app.Application
import android.content.Context
import android.os.UserManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DirectApkVerifierAndInstallerTest {

    private lateinit var app: Application
    private lateinit var installer: AndroidDirectApkVerifierAndInstaller

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        installer = AndroidDirectApkVerifierAndInstaller(app)
        installer.updatesDir().deleteRecursively()
    }

    @After
    fun tearDown() {
        installer.updatesDir().deleteRecursively()
    }

    @Test
    fun pendingInstallMarkerRoundTripsWithinTtlAndConsumesOnce() {
        val baseTimeMs = 1_700_000_000_000L
        installer.savePendingInstallMarker(versionCode = 113, requestedAtEpochMs = baseTimeMs)

        val consumed = installer.consumeFreshPendingInstallMarker(
            nowEpochMs = baseTimeMs + 60_000L,
            maxAgeMs = AndroidDirectApkVerifierAndInstaller.PENDING_INSTALL_TTL_MS,
        )
        assertNotNull(consumed)
        assertEquals(113, consumed?.versionCode)
        assertEquals(baseTimeMs, consumed?.requestedAtEpochMs)

        // Marker is one-shot and deleted on consume.
        assertNull(
            installer.consumeFreshPendingInstallMarker(
                nowEpochMs = baseTimeMs + 61_000L,
                maxAgeMs = AndroidDirectApkVerifierAndInstaller.PENDING_INSTALL_TTL_MS,
            ),
        )
    }

    @Test
    fun pendingInstallMarkerExpiresBeyondTtlAndDeletesStaleFile() {
        val baseTimeMs = 1_700_000_000_000L
        installer.savePendingInstallMarker(versionCode = 113, requestedAtEpochMs = baseTimeMs)

        val expired = installer.consumeFreshPendingInstallMarker(
            nowEpochMs = baseTimeMs + AndroidDirectApkVerifierAndInstaller.PENDING_INSTALL_TTL_MS + 1_000L,
            maxAgeMs = AndroidDirectApkVerifierAndInstaller.PENDING_INSTALL_TTL_MS,
        )
        assertNull(expired)
        assertFalse(File(installer.updatesDir(), "pending_install.flag").exists())
    }

    @Test
    fun cleanupStaleArtifactsRemovesInstalledAndExpiredWhilePreservingNewerFiles() {
        val nowMs = System.currentTimeMillis()
        val updatesDir = installer.updatesDir().apply { mkdirs() }

        val oldInstalledApk = DirectApkDownloader.apkFileForVersion(updatesDir, 111).apply { writeText("old") }
        val currentInstalledApk = DirectApkDownloader.apkFileForVersion(updatesDir, 112).apply { writeText("cur") }
        val newerReadyApk = DirectApkDownloader.apkFileForVersion(updatesDir, 113).apply { writeText("new") }

        val stalePart = DirectApkDownloader.partFileForVersion(updatesDir, 113).apply {
            writeText("stale-part")
            setLastModified(nowMs - 48L * 60L * 60L * 1000L)
        }
        val staleMeta = DirectApkDownloader.metaFileForVersion(updatesDir, 113).apply {
            writeText("113\nabc\n10\netag")
            setLastModified(nowMs - 48L * 60L * 60L * 1000L)
        }
        val freshPart = DirectApkDownloader.partFileForVersion(updatesDir, 114).apply {
            writeText("active-part")
            setLastModified(nowMs - 1_000L)
        }

        installer.savePendingInstallMarker(versionCode = 112, requestedAtEpochMs = nowMs - 1_000L)
        installer.cleanupStaleArtifacts(currentVersionCode = 112, nowEpochMs = nowMs)

        assertFalse(oldInstalledApk.exists())
        assertFalse(currentInstalledApk.exists())
        assertFalse(stalePart.exists())
        assertFalse(staleMeta.exists())
        assertFalse(File(updatesDir, "pending_install.flag").exists())

        assertTrue(newerReadyApk.exists())
        assertTrue(freshPart.exists())
    }

    @Test
    fun unknownSourcesPolicyRestrictionReflectsUserManagerRestrictions() {
        val userManager = app.getSystemService(Context.USER_SERVICE) as UserManager
        val shadowUserManager = Shadows.shadowOf(userManager)

        assertFalse(installer.isUnknownSourcesRestrictedByPolicy())

        shadowUserManager.setUserRestriction(
            android.os.Process.myUserHandle(),
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            true,
        )
        assertTrue(installer.isUnknownSourcesRestrictedByPolicy())

        shadowUserManager.setUserRestriction(
            android.os.Process.myUserHandle(),
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
            false,
        )
        shadowUserManager.setUserRestriction(
            android.os.Process.myUserHandle(),
            UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY,
            true,
        )
        assertTrue(installer.isUnknownSourcesRestrictedByPolicy())
    }

    @Test
    fun verifyDownloadedApkRejectsMissingEmptyAndCorruptFiles() {
        val updatesDir = installer.updatesDir().apply { mkdirs() }

        val missing = File(updatesDir, "wenku8-update-113.apk")
        val missingRes = installer.verifyDownloadedApk(missing, expectedVersionCode = 113, currentVersionCode = 112)
        assertTrue(missingRes is ApkVerificationResult.Invalid)
        assertEquals("missing_or_empty_apk", (missingRes as ApkVerificationResult.Invalid).reason)

        val empty = File(updatesDir, "wenku8-update-113.apk").apply { writeBytes(ByteArray(0)) }
        val emptyRes = installer.verifyDownloadedApk(empty, expectedVersionCode = 113, currentVersionCode = 112)
        assertTrue(emptyRes is ApkVerificationResult.Invalid)
        assertEquals("missing_or_empty_apk", (emptyRes as ApkVerificationResult.Invalid).reason)

        val corrupt = File(updatesDir, "wenku8-update-113.apk").apply { writeText("not-a-valid-zip-apk") }
        val corruptRes = installer.verifyDownloadedApk(corrupt, expectedVersionCode = 113, currentVersionCode = 112)
        assertTrue(corruptRes is ApkVerificationResult.Invalid)
        assertEquals("unreadable_apk_archive", (corruptRes as ApkVerificationResult.Invalid).reason)
    }

    @Test
    fun launchInstallPermissionSettingsDispatchesUnknownAppSourcesIntent() {
        val launched = installer.launchInstallPermissionSettings()
        assertTrue(launched)

        val startedIntent = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(startedIntent)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, startedIntent.action)
        assertEquals("package:${app.packageName}", startedIntent.dataString)
    }
}
