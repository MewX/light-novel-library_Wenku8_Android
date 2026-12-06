package org.mewx.wenku8.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.net.Uri
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.security.MessageDigest
import java.util.Locale

sealed interface ApkVerificationResult {
    data class Valid(val versionCode: Int) : ApkVerificationResult
    data class Invalid(val reason: String) : ApkVerificationResult
}

data class VerifiedCachedApk(
    val file: File,
    val versionCode: Int,
)

data class PendingInstallMarker(
    val versionCode: Int,
    val requestedAtEpochMs: Long,
)

/**
 * Flavor-isolated platform bridge abstracting APK archive verification, unknown-sources
 * permission checks, policy restriction detection, `pending_install` process-kill persistence,
 * and `FileProvider` PackageInstaller handoff for unit testability.
 */
interface DirectApkPlatformBridge {
    fun updatesDir(): File
    fun verifyDownloadedApk(apkFile: File, expectedVersionCode: Int, currentVersionCode: Int): ApkVerificationResult
    fun findLatestVerifiedCachedApk(currentVersionCode: Int): VerifiedCachedApk?
    fun cleanupStaleArtifacts(currentVersionCode: Int, nowEpochMs: Long)
    fun canRequestPackageInstalls(): Boolean
    fun isUnknownSourcesRestrictedByPolicy(): Boolean
    fun launchInstallPermissionSettings(): Boolean
    fun launchPackageInstaller(apkFile: File): Boolean
    fun savePendingInstallMarker(versionCode: Int, requestedAtEpochMs: Long)
    fun consumeFreshPendingInstallMarker(nowEpochMs: Long, maxAgeMs: Long): PendingInstallMarker?
    fun clearPendingInstallMarker()
}

class AndroidDirectApkVerifierAndInstaller(
    context: Context,
) : DirectApkPlatformBridge {

    private val appContext: Context = context.applicationContext

    companion object {
        private const val PENDING_INSTALL_MARKER_FILE: String = "pending_install.flag"
        private const val STALE_PART_MAX_AGE_MS: Long = 24L * 60L * 60L * 1000L
        const val PENDING_INSTALL_TTL_MS: Long = 5L * 60L * 1000L
    }

    override fun updatesDir(): File = File(appContext.cacheDir, DirectApkDownloader.UPDATES_DIR_NAME)

    override fun verifyDownloadedApk(
        apkFile: File,
        expectedVersionCode: Int,
        currentVersionCode: Int,
    ): ApkVerificationResult {
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return ApkVerificationResult.Invalid("missing_or_empty_apk")
        }
        val pm = appContext.packageManager
        val archiveInfo = getPackageArchiveInfoCompat(pm, apkFile.absolutePath)
            ?: return ApkVerificationResult.Invalid("unreadable_apk_archive")

        if (archiveInfo.packageName != appContext.packageName) {
            return ApkVerificationResult.Invalid("package_name_mismatch")
        }
        val archiveVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        if (archiveVersionCode <= currentVersionCode.toLong() ||
            archiveVersionCode < expectedVersionCode.toLong()
        ) {
            return ApkVerificationResult.Invalid("version_downgrade_or_mismatch")
        }

        val installedCerts = getInstalledSigningCertSha256Set(pm, appContext.packageName)
        val archiveCerts = extractSigningCertSha256Set(archiveInfo)
        if (installedCerts.isEmpty() || archiveCerts.isEmpty()) {
            return ApkVerificationResult.Invalid("missing_signing_certificates")
        }
        if (archiveCerts.none { it in installedCerts }) {
            return ApkVerificationResult.Invalid("signing_certificate_mismatch")
        }

        return ApkVerificationResult.Valid(versionCode = archiveVersionCode.toInt())
    }

    override fun findLatestVerifiedCachedApk(currentVersionCode: Int): VerifiedCachedApk? {
        val dir = updatesDir()
        if (!dir.isDirectory) return null
        val candidates = dir.listFiles()
            ?.mapNotNull { file ->
                if (!file.isFile || !file.name.endsWith(DirectApkDownloader.APK_FILE_SUFFIX)) {
                    return@mapNotNull null
                }
                val code = DirectApkDownloader.parseVersionCodeFromArtifactName(file.name)
                    ?: return@mapNotNull null
                if (code <= currentVersionCode) return@mapNotNull null
                code to file
            }
            ?.sortedByDescending { it.first }
            .orEmpty()

        for ((code, file) in candidates) {
            when (val verified = verifyDownloadedApk(file, expectedVersionCode = code, currentVersionCode = currentVersionCode)) {
                is ApkVerificationResult.Valid -> {
                    return VerifiedCachedApk(file = file, versionCode = verified.versionCode)
                }
                is ApkVerificationResult.Invalid -> {
                    runCatching { file.delete() }
                }
            }
        }
        return null
    }

    override fun cleanupStaleArtifacts(currentVersionCode: Int, nowEpochMs: Long) {
        val dir = updatesDir()
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            if (!child.isFile) return@forEach
            if (child.name == PENDING_INSTALL_MARKER_FILE) {
                val marker = readPendingInstallMarker(child)
                if (marker == null ||
                    marker.versionCode <= currentVersionCode ||
                    nowEpochMs - marker.requestedAtEpochMs > PENDING_INSTALL_TTL_MS ||
                    nowEpochMs < marker.requestedAtEpochMs
                ) {
                    runCatching { child.delete() }
                }
                return@forEach
            }
            val artifactVersion = DirectApkDownloader.parseVersionCodeFromArtifactName(child.name)
            if (artifactVersion != null && artifactVersion <= currentVersionCode) {
                runCatching { child.delete() }
                return@forEach
            }
            if ((child.name.endsWith(DirectApkDownloader.PART_FILE_SUFFIX) ||
                    child.name.endsWith(DirectApkDownloader.META_FILE_SUFFIX)) &&
                nowEpochMs - child.lastModified() > STALE_PART_MAX_AGE_MS
            ) {
                runCatching { child.delete() }
            }
        }
    }

    override fun canRequestPackageInstalls(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
        return runCatching {
            appContext.packageManager.canRequestPackageInstalls()
        }.getOrDefault(false)
    }

    override fun isUnknownSourcesRestrictedByPolicy(): Boolean {
        val userManager = appContext.getSystemService(Context.USER_SERVICE) as? UserManager
            ?: return false
        return runCatching {
            val userRestricted = userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
            val globallyRestricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                userManager.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY)
            userRestricted || globallyRestricted
        }.getOrDefault(false)
    }

    override fun launchInstallPermissionSettings(): Boolean {
        val packageUri = Uri.parse("package:${appContext.packageName}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val unknownSourcesIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launched = runCatching {
                appContext.startActivity(unknownSourcesIntent)
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        // Fallback for stripped/e-ink ROMs lacking ACTION_MANAGE_UNKNOWN_APP_SOURCES
        val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(appDetailsIntent)
            true
        }.getOrDefault(false)
    }

    override fun launchPackageInstaller(apkFile: File): Boolean {
        if (!apkFile.isFile) return false
        return runCatching {
            val authority = "${appContext.packageName}.update.fileprovider"
            val contentUri = FileProvider.getUriForFile(appContext, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override fun savePendingInstallMarker(versionCode: Int, requestedAtEpochMs: Long) {
        runCatching {
            val dir = updatesDir().apply { mkdirs() }
            File(dir, PENDING_INSTALL_MARKER_FILE).writeText("$versionCode:$requestedAtEpochMs")
        }
    }

    override fun consumeFreshPendingInstallMarker(nowEpochMs: Long, maxAgeMs: Long): PendingInstallMarker? {
        val file = File(updatesDir(), PENDING_INSTALL_MARKER_FILE)
        val marker = readPendingInstallMarker(file)
        runCatching { if (file.exists()) file.delete() }
        if (marker == null) return null
        val age = nowEpochMs - marker.requestedAtEpochMs
        return if (age in 0L..maxAgeMs) marker else null
    }

    override fun clearPendingInstallMarker() {
        val file = File(updatesDir(), PENDING_INSTALL_MARKER_FILE)
        runCatching { if (file.exists()) file.delete() }
    }

    private fun readPendingInstallMarker(file: File): PendingInstallMarker? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            val raw = file.readText().trim()
            val parts = raw.split(':')
            if (parts.size != 2) return null
            val versionCode = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
            val requestedAt = parts[1].toLongOrNull()?.takeIf { it > 0L } ?: return null
            PendingInstallMarker(versionCode = versionCode, requestedAtEpochMs = requestedAt)
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getPackageArchiveInfoCompat(pm: PackageManager, apkPath: String): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    apkPath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun getInstalledSigningCertSha256Set(pm: PackageManager, packageName: String): Set<String> {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
            }
        }.getOrNull() ?: return emptySet()
        return extractSigningCertSha256Set(info)
    }

    @Suppress("DEPRECATION")
    private fun extractSigningCertSha256Set(info: PackageInfo): Set<String> {
        val signatures: List<Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo != null) {
                val apkSigners = signingInfo.apkContentsSigners?.toList().orEmpty()
                val history = signingInfo.signingCertificateHistory?.toList().orEmpty()
                (apkSigners + history).distinctBy { it.toCharsString() }
            } else {
                info.signatures?.toList().orEmpty()
            }
        } else {
            info.signatures?.toList().orEmpty()
        }
        return signatures.mapNotNullTo(LinkedHashSet()) { sig ->
            runCatching {
                val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
                buildString(64) {
                    for (b in digest) {
                        append(String.format(Locale.ROOT, "%02x", b))
                    }
                }
            }.getOrNull()
        }
    }
}
