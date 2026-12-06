package org.mewx.wenku8.data.update

import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Policy compliance guard for the `playstore` flavor:
 * Verifies Google Play builds NEVER declare `android.permission.REQUEST_INSTALL_PACKAGES`
 * and NEVER register `UpdateApkFileProvider`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayStoreUpdatePolicyIsolationTest {

    @Test
    fun playStoreFlavorManifestContainsNoRequestInstallPackagesPermissionOrApkProvider() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        @Suppress("DEPRECATION")
        val pkgInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_PROVIDERS,
        )
        val requestedPermissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertFalse(
            "playstore flavor MUST NEVER declare REQUEST_INSTALL_PACKAGES",
            requestedPermissions.contains("android.permission.REQUEST_INSTALL_PACKAGES"),
        )
        val providerNames = pkgInfo.providers?.map { it.name }.orEmpty()
        assertFalse(
            "playstore flavor MUST NEVER register UpdateApkFileProvider",
            providerNames.any { it.contains("UpdateApkFileProvider") },
        )

        // Also double-check source main manifest stays clean
        val mainManifest = File("src/main/AndroidManifest.xml")
        if (mainManifest.isFile) {
            val content = mainManifest.readText()
            assertTrue(
                "src/main/AndroidManifest.xml must not contain REQUEST_INSTALL_PACKAGES",
                !content.contains("REQUEST_INSTALL_PACKAGES"),
            )
        }
    }
}
