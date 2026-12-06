package org.mewx.wenku8.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.mewx.wenku8.BuildConfig
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.remote.diagnostics.IpLiteralParser
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import java.io.File
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

data class NoticeActionLink(
    val label: String,
    val url: String,
)

data class ParsedServerNotice(
    val rawHtml: String,
    val plainDisplayText: String,
    val links: List<NoticeActionLink>,
    val contentHash: String,
)

/**
 * Validated release artifact metadata parsed from `https://wenku8.app/update.json` (with
 * automatic mirror failover to `https://wenku8.mewx.org/update.json`).
 */
data class AppUpdateReleaseInfo(
    val versionCode: Int,
    val versionName: String? = null,
    val apkUrl: String? = null,
    val apkMirrorUrls: List<String> = emptyList(),
    val sha256: String? = null,
    val sizeBytes: Long? = null,
    val releaseNotesSc: String? = null,
    val releaseNotesTc: String? = null,
    val releasePageUrl: String = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
) {
    val allTrustedApkUrls: List<String>
        get() = buildList {
            apkUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            for (mirror in apkMirrorUrls) {
                if (mirror.isNotBlank() && mirror !in this) {
                    add(mirror)
                }
            }
        }

    val supportsInAppDownload: Boolean
        get() = allTrustedApkUrls.isNotEmpty() && !sha256.isNullOrBlank()

    fun localizedReleaseNotes(appLanguage: Wenku8API.AppLanguage): String? = when (appLanguage) {
        Wenku8API.AppLanguage.SC -> releaseNotesSc?.takeIf { it.isNotBlank() }
            ?: releaseNotesTc?.takeIf { it.isNotBlank() }
        Wenku8API.AppLanguage.TC -> releaseNotesTc?.takeIf { it.isNotBlank() }
            ?: releaseNotesSc?.takeIf { it.isNotBlank() }
    }
}

sealed interface AppVersionCheckResult {
    data class UpToDate(
        val currentVersionCode: Int,
        val latestVersionCode: Int,
    ) : AppVersionCheckResult

    data class UpdateAvailable(
        val currentVersionCode: Int,
        val latestVersionCode: Int,
        val downloadPageUrl: String = ServerNoticeAndUpdateRepository.BLOG_DOWNLOAD_URL,
        val releaseInfo: AppUpdateReleaseInfo? = null,
        val apkMissingOnServer: Boolean = false,
    ) : AppVersionCheckResult

    data object NetworkOrParseFailure : AppVersionCheckResult
}

@Serializable
private data class RawAppUpdateManifestDto(
    @SerialName("schema") val schema: Int = 0,
    @SerialName("versionCode") val versionCode: Int = 0,
    @SerialName("versionName") val versionName: String? = null,
    @SerialName("apkUrl") val apkUrl: String? = null,
    @SerialName("apkMirrorUrls") val apkMirrorUrls: List<String> = emptyList(),
    @SerialName("sha256") val sha256: String? = null,
    @SerialName("sizeBytes") val sizeBytes: Long? = null,
    @SerialName("releaseNotesSc") val releaseNotesSc: String? = null,
    @SerialName("releaseNotesTc") val releaseNotesTc: String? = null,
    @SerialName("releasePageUrl") val releasePageUrl: String? = null,
)

/**
 * Coroutine replacement for legacy `UpdateNotificationMessage` (`notice_sc` / `notice_tc` +
 * `saves/notice.wk8` + `Wenku8API.NoticeString`) and `CheckAppNewVersion` (`/update.json` +
 * legacy `/version` fallback), riding `CloudflareAcceleratedCallFactory` with dual-domain
 * `wenku8.app` -> `wenku8.mewx.org` failover.
 */
class ServerNoticeAndUpdateRepository(
    private val transport: WenkuTransport,
    private val assetRootsProvider: () -> List<File>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val updateManifestUrls: List<String> = UPDATE_MANIFEST_URLS,
    private val versionCheckUrls: List<String> = VERSION_CHECK_URLS,
    private val trustedApkHosts: Set<String> = TRUSTED_UPDATE_APK_HOSTS,
    private val allowCleartextApkForTesting: Boolean = false,
) {
    companion object {
        const val BLOG_DOWNLOAD_URL: String = "https://wenku8.app/"
        const val UPDATE_MANIFEST_URL: String = "https://wenku8.app/update.json"
        const val UPDATE_MANIFEST_FALLBACK_URL: String = "https://wenku8.mewx.org/update.json"
        val UPDATE_MANIFEST_URLS: List<String> = listOf(
            UPDATE_MANIFEST_URL,
            UPDATE_MANIFEST_FALLBACK_URL,
        )

        const val VERSION_CHECK_PRIMARY_URL: String = "https://wenku8.app/version"
        const val VERSION_CHECK_URL: String = "https://wenku8.mewx.org/version"
        val VERSION_CHECK_URLS: List<String> = listOf(
            VERSION_CHECK_PRIMARY_URL,
            VERSION_CHECK_URL,
        )

        const val NOTICE_URL_SC_PRIMARY: String = "https://wenku8.app/args/notice_sc"
        const val NOTICE_URL_TC_PRIMARY: String = "https://wenku8.app/args/notice_tc"
        const val NOTICE_URL_SC: String = "https://wenku8.mewx.org/args/notice_sc"
        const val NOTICE_URL_TC: String = "https://wenku8.mewx.org/args/notice_tc"
        val NOTICE_URLS_SC: List<String> = listOf(NOTICE_URL_SC_PRIMARY, NOTICE_URL_SC)
        val NOTICE_URLS_TC: List<String> = listOf(NOTICE_URL_TC_PRIMARY, NOTICE_URL_TC)

        const val MAX_UPDATE_APK_BYTES: Long = 150L * 1024L * 1024L
        const val SUPPORTED_MANIFEST_SCHEMA: Int = 1
        val TRUSTED_UPDATE_APK_HOSTS: Set<String> = setOf(
            "wenku8.app",
            "dl.wenku8.app",
            "wenku8.mewx.org",
        )

        const val SAVES_DIR_NAME: String = "saves"
        const val NOTICE_FILE_NAME: String = "notice.wk8"
        private const val DISMISSED_NOTICE_HASH_FILE: String = "notice_dismissed.sha256"

        private val SHA256_HEX_REGEX = Regex("^[0-9a-fA-F]{64}$")
        private val lenientJson = Json { ignoreUnknownKeys = true }

        private val ANCHOR_TAG_REGEX = Regex(
            pattern = """<a\s+[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""",
            options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
        )
        private val LINE_BREAK_TAG_REGEX = Regex("""<\s*(br\s*/?|/p|/div)\s*>""", RegexOption.IGNORE_CASE)
        private val ANY_HTML_TAG_REGEX = Regex("""<[^>]+>""")

        /**
         * Validates that [rawUrl] is a strictly trusted update APK download URL:
         * - HTTPS only (unless [allowCleartextForTesting] is true in unit tests),
         * - No embedded userinfo (`user:pass@`),
         * - Host in [allowedHosts] (rejecting raw IP literals unless explicitly included in tests),
         * - Non-empty path ending in `.apk`.
         */
        fun isTrustedUpdateApkUrl(
            rawUrl: String?,
            allowedHosts: Set<String> = TRUSTED_UPDATE_APK_HOSTS,
            allowCleartextForTesting: Boolean = false,
        ): Boolean {
            val trimmed = rawUrl?.trim().orEmpty()
            if (trimmed.isEmpty()) return false
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
            val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
            val validScheme = scheme == "https" || (allowCleartextForTesting && scheme == "http")
            if (!validScheme) return false
            if (!uri.rawUserInfo.isNullOrEmpty()) return false
            val host = uri.host?.trim()?.trimEnd('.')?.lowercase(Locale.ROOT).orEmpty()
            if (host.isEmpty()) return false
            if (!allowCleartextForTesting &&
                IpLiteralParser.parseNumericIpBytes(host, requirePublicUnicast = false) != null
            ) {
                return false
            }
            if (host !in allowedHosts) return false
            val path = uri.rawPath.orEmpty()
            return path.length > 5 && path.lowercase(Locale.ROOT).endsWith(".apk")
        }

        /**
         * Parses and validates a raw `update.json` payload.
         *
         * If `apkUrl`/`sha256`/`sizeBytes` are omitted or fail validation, the returned
         * [AppUpdateReleaseInfo] preserves `versionCode` + `releasePageUrl` with
         * `supportsInAppDownload == false` so the client degrades cleanly to the release page
         * instead of failing version detection.
         */
        fun parseUpdateManifestOrNull(
            rawJson: String?,
            allowedHosts: Set<String> = TRUSTED_UPDATE_APK_HOSTS,
            allowCleartextForTesting: Boolean = false,
        ): AppUpdateReleaseInfo? {
            val trimmed = rawJson?.trim().orEmpty()
            if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null
            val dto = runCatching {
                lenientJson.decodeFromString(RawAppUpdateManifestDto.serializer(), trimmed)
            }.getOrNull() ?: return null

            if (dto.schema != SUPPORTED_MANIFEST_SCHEMA || dto.versionCode <= 0) {
                return null
            }

            val releasePageUrl = dto.releasePageUrl
                ?.trim()
                ?.takeIf {
                    it.startsWith("https://", ignoreCase = true) ||
                        it.startsWith("http://", ignoreCase = true)
                }
                ?: BLOG_DOWNLOAD_URL

            val candidateUrls = buildList {
                dto.apkUrl?.trim()?.takeIf {
                    isTrustedUpdateApkUrl(it, allowedHosts, allowCleartextForTesting)
                }?.let { add(it) }
                for (mirror in dto.apkMirrorUrls) {
                    val clean = mirror.trim()
                    if (isTrustedUpdateApkUrl(clean, allowedHosts, allowCleartextForTesting) &&
                        clean !in this
                    ) {
                        add(clean)
                    }
                }
            }

            val validSha256 = dto.sha256
                ?.trim()
                ?.takeIf { SHA256_HEX_REGEX.matches(it) }
                ?.lowercase(Locale.ROOT)

            val validSize = dto.sizeBytes?.takeIf { it in 1L..MAX_UPDATE_APK_BYTES }
            val hasCompleteBinaryMetadata = candidateUrls.isNotEmpty() && validSha256 != null

            return AppUpdateReleaseInfo(
                versionCode = dto.versionCode,
                versionName = dto.versionName?.trim()?.takeIf { it.isNotEmpty() },
                apkUrl = if (hasCompleteBinaryMetadata) candidateUrls.first() else null,
                apkMirrorUrls = if (hasCompleteBinaryMetadata) candidateUrls.drop(1) else emptyList(),
                sha256 = if (hasCompleteBinaryMetadata) validSha256 else null,
                sizeBytes = validSize,
                releaseNotesSc = dto.releaseNotesSc?.trim()?.takeIf { it.isNotEmpty() },
                releaseNotesTc = dto.releaseNotesTc?.trim()?.takeIf { it.isNotEmpty() },
                releasePageUrl = releasePageUrl,
            )
        }

        /**
         * Parses a raw `NoticeString` payload (plain text or lightweight HTML containing `<a href>`)
         * into clean display text + safe `http`/`https` [NoticeActionLink]s. Returns `null` for
         * empty or `"Unknown"` stub values.
         */
        fun parseNoticeHtmlOrNull(rawNotice: String?): ParsedServerNotice? {
            val trimmed = rawNotice?.trim().orEmpty()
            if (trimmed.isEmpty() || trimmed.equals(Wenku8API.UNKNOWN, ignoreCase = true)) {
                return null
            }

            val extractedLinks = ArrayList<NoticeActionLink>()
            ANCHOR_TAG_REGEX.findAll(trimmed).forEach { match ->
                val rawHref = decodeBasicHtmlEntities(match.groupValues[1].trim())
                val rawLabel = decodeBasicHtmlEntities(
                    ANY_HTML_TAG_REGEX.replace(match.groupValues[2], "").trim(),
                )
                if (rawHref.startsWith("https://", ignoreCase = true) ||
                    rawHref.startsWith("http://", ignoreCase = true)
                ) {
                    extractedLinks.add(
                        NoticeActionLink(
                            label = rawLabel.ifEmpty { rawHref },
                            url = rawHref,
                        ),
                    )
                }
            }

            val withAnchorText = ANCHOR_TAG_REGEX.replace(trimmed) { match ->
                val inner = ANY_HTML_TAG_REGEX.replace(match.groupValues[2], "").trim()
                inner.ifEmpty { match.groupValues[1].trim() }
            }
            val withNewlines = LINE_BREAK_TAG_REGEX.replace(withAnchorText, "\n")
            val stripped = decodeBasicHtmlEntities(ANY_HTML_TAG_REGEX.replace(withNewlines, ""))
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")

            if (stripped.isEmpty() && extractedLinks.isEmpty()) return null

            return ParsedServerNotice(
                rawHtml = trimmed,
                plainDisplayText = stripped,
                links = extractedLinks.distinctBy { it.url },
                contentHash = sha256Hex(trimmed),
            )
        }

        private fun decodeBasicHtmlEntities(text: String): String {
            return text
                .replace("&nbsp;", " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(StandardCharsets.UTF_8))
            return buildString(digest.size * 2) {
                for (b in digest) {
                    append(String.format("%02x", b))
                }
            }
        }
    }

    private val _activeNotice = MutableStateFlow<ParsedServerNotice?>(null)
    val activeNotice: StateFlow<ParsedServerNotice?> = _activeNotice.asStateFlow()

    private val _latestUpdateResult = MutableStateFlow<AppVersionCheckResult?>(null)
    val latestUpdateResult: StateFlow<AppVersionCheckResult?> = _latestUpdateResult.asStateFlow()

    /**
     * Loads any cached `saves/notice.wk8` immediately, then fetches the latest language-matched
     * notice (`notice_sc` vs `notice_tc`) over [transport] with `wenku8.app` -> `wenku8.mewx.org`
     * failover. Like `v1`, the notice remains visible whenever the server announcement is non-empty.
     */
    suspend fun loadAndRefreshNotice(appLanguage: Wenku8API.AppLanguage): ParsedServerNotice? =
        withContext(ioDispatcher) {
            cleanupLegacyDismissedHashFile()
            val cachedRaw = readCachedNoticeText()
            parseNoticeHtmlOrNull(cachedRaw)?.let { cachedParsed ->
                syncLegacyNoticeStatic(cachedParsed.rawHtml)
                _activeNotice.value = cachedParsed
            }

            val candidateUrls = if (appLanguage == Wenku8API.AppLanguage.SC) {
                NOTICE_URLS_SC
            } else {
                NOTICE_URLS_TC
            }
            var downloadedBytes: ByteArray? = null
            for (url in candidateUrls) {
                downloadedBytes = transport.getBytes(url)
                if (downloadedBytes != null) break
            }
            val bytes = downloadedBytes ?: return@withContext _activeNotice.value
            val downloadedText = String(bytes, StandardCharsets.UTF_8).trim()
            if (downloadedText.isEmpty() || downloadedText.equals(Wenku8API.UNKNOWN, ignoreCase = true)) {
                clearCachedNoticeText()
                syncLegacyNoticeStatic("")
                _activeNotice.value = null
                return@withContext null
            }
            val freshParsed = parseNoticeHtmlOrNull(downloadedText) ?: return@withContext _activeNotice.value

            writeCachedNoticeText(freshParsed.rawHtml)
            syncLegacyNoticeStatic(freshParsed.rawHtml)
            _activeNotice.value = freshParsed
            freshParsed
        }

    /**
     * Checks `https://wenku8.app/update.json` (failing over to `https://wenku8.mewx.org/update.json`,
     * and gracefully falling back to legacy `/version` if `update.json` is not yet deployed)
     * against [currentVersionCode].
     *
     * When a newer manifest includes trusted APK metadata, performs a lightweight `HEAD` pre-flight
     * probe to guard against manifest/binary desync (e.g. version bumped before binary propagated).
     */
    suspend fun checkForAppUpdate(
        currentVersionCode: Int = BuildConfig.VERSION_CODE,
    ): AppVersionCheckResult = withContext(ioDispatcher) {
        // 1. Prefer structured `update.json` manifest across trusted hosts.
        var parsedManifest: AppUpdateReleaseInfo? = null
        for (manifestUrl in updateManifestUrls) {
            val rawBytes = transport.getBytes(manifestUrl) ?: continue
            val rawJson = String(rawBytes, StandardCharsets.UTF_8)
            val candidate = parseUpdateManifestOrNull(
                rawJson = rawJson,
                allowedHosts = trustedApkHosts,
                allowCleartextForTesting = allowCleartextApkForTesting,
            )
            if (candidate != null) {
                parsedManifest = candidate
                break
            }
        }

        if (parsedManifest != null) {
            val result = if (parsedManifest.versionCode > currentVersionCode) {
                val (reorderedInfo, missingOnServer) = preflightVerifyBinaryAvailability(parsedManifest)
                AppVersionCheckResult.UpdateAvailable(
                    currentVersionCode = currentVersionCode,
                    latestVersionCode = reorderedInfo.versionCode,
                    downloadPageUrl = reorderedInfo.releasePageUrl,
                    releaseInfo = reorderedInfo,
                    apkMissingOnServer = missingOnServer,
                )
            } else {
                AppVersionCheckResult.UpToDate(
                    currentVersionCode = currentVersionCode,
                    latestVersionCode = parsedManifest.versionCode,
                )
            }
            _latestUpdateResult.value = result
            return@withContext result
        }

        // 2. Legacy plain-integer `/version` fallback (`wenku8.app/version` -> `wenku8.mewx.org/version`).
        var remoteCode: Int? = null
        for (versionUrl in versionCheckUrls) {
            val rawBytes = transport.getBytes(versionUrl) ?: continue
            val parsedCode = String(rawBytes, StandardCharsets.UTF_8).trim().toIntOrNull()
            if (parsedCode != null && parsedCode > 0) {
                remoteCode = parsedCode
                break
            }
        }

        val resolvedCode = remoteCode
            ?: return@withContext AppVersionCheckResult.NetworkOrParseFailure.also {
                _latestUpdateResult.value = it
            }

        val result = if (resolvedCode > currentVersionCode) {
            AppVersionCheckResult.UpdateAvailable(
                currentVersionCode = currentVersionCode,
                latestVersionCode = resolvedCode,
                downloadPageUrl = BLOG_DOWNLOAD_URL,
                releaseInfo = null,
                apkMissingOnServer = false,
            )
        } else {
            AppVersionCheckResult.UpToDate(
                currentVersionCode = currentVersionCode,
                latestVersionCode = resolvedCode,
            )
        }
        _latestUpdateResult.value = result
        result
    }

    /**
     * Lightweight zero-body `HEAD` pre-flight check across [releaseInfo.allTrustedApkUrls].
     *
     * - Returns `apkMissingOnServer = true` ONLY when **every** trusted APK mirror definitively
     *   responds `404` / `410` (eliminating false positives on transient timeouts or proxies that
     *   return `405 Method Not Allowed`).
     * - If a secondary mirror answers `200` while the primary answered `404`, promotes the healthy
     *   mirror to `apkUrl` so subsequent downloads succeed on the first try.
     */
    private suspend fun preflightVerifyBinaryAvailability(
        releaseInfo: AppUpdateReleaseInfo,
    ): Pair<AppUpdateReleaseInfo, Boolean> {
        val urls = releaseInfo.allTrustedApkUrls
        if (!releaseInfo.supportsInAppDownload || urls.isEmpty()) {
            return releaseInfo to false
        }

        var definitiveMissingCount = 0
        var firstConfirmedHealthyUrl: String? = null
        for (url in urls) {
            val head = transport.headResource(url) ?: continue
            when (head.statusCode) {
                200 -> {
                    val isHtmlSpaFallback = head.contentType
                        ?.trim()
                        ?.startsWith("text/html", ignoreCase = true) == true
                    val finalUrlTrusted = isTrustedUpdateApkUrl(
                        rawUrl = head.finalUrl,
                        allowedHosts = trustedApkHosts,
                        allowCleartextForTesting = allowCleartextApkForTesting,
                    )
                    val sizeMatches = releaseInfo.sizeBytes == null ||
                        head.contentLength <= 0L ||
                        head.contentLength == releaseInfo.sizeBytes
                    if (!isHtmlSpaFallback && finalUrlTrusted && sizeMatches) {
                        firstConfirmedHealthyUrl = url
                        break
                    } else if (isHtmlSpaFallback || !sizeMatches) {
                        definitiveMissingCount++
                    }
                }
                405 -> {
                    // Strict proxy disallows HEAD; proceed with GET.
                    return releaseInfo to false
                }
                404, 410 -> {
                    definitiveMissingCount++
                }
            }
        }

        if (firstConfirmedHealthyUrl != null) {
            if (firstConfirmedHealthyUrl == releaseInfo.apkUrl) {
                return releaseInfo to false
            }
            val reorderedMirrors = urls.filter { it != firstConfirmedHealthyUrl }
            return releaseInfo.copy(
                apkUrl = firstConfirmedHealthyUrl,
                apkMirrorUrls = reorderedMirrors,
            ) to false
        }

        val allMirrorsDefinitivelyMissing = definitiveMissingCount == urls.size
        return releaseInfo to allMirrorsDefinitivelyMissing
    }

    private fun readCachedNoticeText(): String? {
        for (root in assetRootsProvider()) {
            val file = File(File(root, SAVES_DIR_NAME), NOTICE_FILE_NAME)
            if (file.isFile && file.canRead()) {
                val content = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()
                if (!content.isNullOrBlank()) return content
            }
        }
        return null
    }

    private fun writeCachedNoticeText(noticeText: String) {
        val primaryRoot = assetRootsProvider().firstOrNull() ?: return
        val savesDir = File(primaryRoot, SAVES_DIR_NAME).apply { mkdirs() }
        runCatching {
            File(savesDir, NOTICE_FILE_NAME).writeText(noticeText, StandardCharsets.UTF_8)
        }
    }

    private fun clearCachedNoticeText() {
        for (root in assetRootsProvider()) {
            val file = File(File(root, SAVES_DIR_NAME), NOTICE_FILE_NAME)
            if (file.isFile) {
                runCatching { file.delete() }
            }
        }
    }

    private fun cleanupLegacyDismissedHashFile() {
        for (root in assetRootsProvider()) {
            val legacyFile = File(File(root, SAVES_DIR_NAME), DISMISSED_NOTICE_HASH_FILE)
            if (legacyFile.isFile) {
                runCatching { legacyFile.delete() }
            }
        }
    }

    private fun syncLegacyNoticeStatic(rawNotice: String) {
        runCatching {
            Wenku8API.NoticeString = rawNotice
        }
    }
}
