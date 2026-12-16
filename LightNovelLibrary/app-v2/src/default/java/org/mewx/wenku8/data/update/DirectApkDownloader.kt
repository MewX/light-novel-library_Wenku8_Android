package org.mewx.wenku8.data.update

import android.os.StatFs
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.mewx.wenku8.data.remote.diagnostics.OkHttpProbeTransport
import org.mewx.wenku8.data.remote.transport.CloudflareAcceleratedCallFactory
import org.mewx.wenku8.data.repository.AppUpdateReleaseInfo
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlin.coroutines.resume

sealed interface DirectApkDownloadOutcome {
    data class Success(
        val apkFile: File,
        val versionCode: Int,
        val sha256: String,
        val sizeBytes: Long,
    ) : DirectApkDownloadOutcome

    /**
     * All mirrors returned `404`/`410` or final integrity verification failed due to artifact
     * rotation — signals the coordinator to re-fetch `update.json` once before failing.
     */
    data object ArtifactSupersededOrMissing : DirectApkDownloadOutcome

    data object InsufficientStorage : DirectApkDownloadOutcome

    data class NetworkFailure(val debugReason: String? = null) : DirectApkDownloadOutcome

    data object Cancelled : DirectApkDownloadOutcome
}

fun interface DirectApkDownloadGateway {
    suspend fun downloadVerifiedApk(
        releaseInfo: AppUpdateReleaseInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    ): DirectApkDownloadOutcome
}

/**
 * Streaming, resumable (`Range` + `If-Range`), Cloudflare-accelerated APK downloader for the
 * standalone `default` flavor.
 *
 * ### Safety & Resilience Guarantees
 * 1. **Trusted-Host Enforcement on Every Redirect**: Uses non-redirecting calls and validates
 *    every redirect target against [allowedHosts] before connecting.
 * 2. **Strict `versionCode + sha256 + ETag` Resume Keying**: Partial `.part` bytes from one
 *    release can never be concatenated onto a different release.
 * 3. **Cloudflare Preferred-IP + Mid-Body Failover**: Rides [CloudflareAcceleratedCallFactory]'s
 *    verified preferred Cloudflare IP when `"自动优化连接"` is active; if a pinned IPv6 edge stalls
 *    mid-body, reports `reportPinnedBodyReadFailure` and resumes from the saved `.part` byte
 *    offset over System DNS without losing downloaded progress.
 * 4. **Pre-Download Disk Space Guard & Fail-Closed SHA-256 Verification**: Checks free space
 *    upfront, verifies full-file SHA-256 + declared size before atomically promoting `.part` -> `.apk`,
 *    and prunes superseded older APKs.
 */
class DirectApkDownloader(
    private val callFactory: Call.Factory,
    private val updatesDirProvider: () -> File,
    private val allowedHosts: Set<String> = ServerNoticeAndUpdateRepository.TRUSTED_UPDATE_APK_HOSTS,
    private val allowCleartextForTesting: Boolean = false,
    private val availableSpaceBytesProvider: (File) -> Long = ::defaultAvailableSpaceBytes,
    private val monotonicClockMillis: () -> Long = { SystemClock.elapsedRealtime() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DirectApkDownloadGateway {

    companion object {
        const val UPDATES_DIR_NAME: String = "updates"
        const val APK_FILE_PREFIX: String = "wenku8-update-"
        const val APK_FILE_SUFFIX: String = ".apk"
        const val PART_FILE_SUFFIX: String = ".apk.part"
        const val META_FILE_SUFFIX: String = ".meta"

        private const val COPY_BUFFER_BYTES: Int = 32 * 1024
        private const val PROGRESS_EMIT_MIN_INTERVAL_MS: Long = 120L
        private const val PROGRESS_EMIT_MIN_BYTES: Long = 64L * 1024L
        private const val MAX_ATTEMPTS_PER_URL: Int = 3
        private const val MAX_REDIRECTS: Int = 3
        private const val MIN_REQUIRED_FREE_SPACE_BYTES: Long = 50L * 1024L * 1024L
        private const val INSTALL_UNPACK_OVERHEAD_BYTES: Long = 20L * 1024L * 1024L
        private const val DEFAULT_FALLBACK_ESTIMATED_APK_BYTES: Long = 15L * 1024L * 1024L

        private val CONTENT_RANGE_REGEX = Regex(
            pattern = """^bytes\s+(\d+)-(\d+)/(\d+|\*)$""",
            option = RegexOption.IGNORE_CASE,
        )

        fun apkFileForVersion(updatesDir: File, versionCode: Int): File =
            File(updatesDir, "$APK_FILE_PREFIX$versionCode$APK_FILE_SUFFIX")

        fun partFileForVersion(updatesDir: File, versionCode: Int): File =
            File(updatesDir, "$APK_FILE_PREFIX$versionCode$PART_FILE_SUFFIX")

        fun metaFileForVersion(updatesDir: File, versionCode: Int): File =
            File(updatesDir, "$APK_FILE_PREFIX$versionCode$META_FILE_SUFFIX")

        fun parseVersionCodeFromArtifactName(fileName: String): Int? {
            if (!fileName.startsWith(APK_FILE_PREFIX)) return null
            val rest = fileName.removePrefix(APK_FILE_PREFIX)
            val numeric = when {
                rest.endsWith(PART_FILE_SUFFIX) -> rest.removeSuffix(PART_FILE_SUFFIX)
                rest.endsWith(APK_FILE_SUFFIX) -> rest.removeSuffix(APK_FILE_SUFFIX)
                rest.endsWith(META_FILE_SUFFIX) -> rest.removeSuffix(META_FILE_SUFFIX)
                else -> return null
            }
            return numeric.toIntOrNull()?.takeIf { it > 0 }
        }

        fun computeFileSha256Hex(file: File): String? {
            if (!file.isFile || !file.canRead()) return null
            return runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                    }
                }
                buildString(64) {
                    for (b in digest.digest()) {
                        append(String.format(Locale.ROOT, "%02x", b))
                    }
                }
            }.getOrNull()
        }

        private fun defaultAvailableSpaceBytes(dir: File): Long {
            return runCatching {
                dir.mkdirs()
                val target = if (dir.exists()) dir else (dir.parentFile ?: dir)
                StatFs(target.absolutePath).availableBytes
            }.getOrDefault(Long.MAX_VALUE)
        }
    }

    private val downloadMutex = Mutex()

    @androidx.annotation.VisibleForTesting
    internal var beforePromoteHookForTesting: ((partFile: File, finalApkFile: File) -> Unit)? = null

    private data class PartResumeMeta(
        val versionCode: Int,
        val sha256: String,
        val sizeBytes: Long,
        val etag: String,
    )

    private sealed interface SingleAttemptOutcome {
        data object Completed : SingleAttemptOutcome
        data object RetrySameUrl : SingleAttemptOutcome
        data object DefinitiveMissing : SingleAttemptOutcome
        data class SwitchMirror(val reason: String) : SingleAttemptOutcome
    }

    override suspend fun downloadVerifiedApk(
        releaseInfo: AppUpdateReleaseInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    ): DirectApkDownloadOutcome = withContext(ioDispatcher) {
        downloadMutex.withLock {
            downloadVerifiedApkSerialized(releaseInfo, onProgress)
        }
    }

    private suspend fun downloadVerifiedApkSerialized(
        releaseInfo: AppUpdateReleaseInfo,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    ): DirectApkDownloadOutcome {
        val expectedSha256 = releaseInfo.sha256?.trim()?.lowercase(Locale.ROOT)
        val candidateUrls = releaseInfo.allTrustedApkUrls.filter {
            ServerNoticeAndUpdateRepository.isTrustedUpdateApkUrl(
                rawUrl = it,
                allowedHosts = allowedHosts,
                allowCleartextForTesting = allowCleartextForTesting,
            )
        }
        if (expectedSha256.isNullOrBlank() || candidateUrls.isEmpty()) {
            return DirectApkDownloadOutcome.ArtifactSupersededOrMissing
        }

        val updatesDir = updatesDirProvider().apply { mkdirs() }
        val finalApkFile = apkFileForVersion(updatesDir, releaseInfo.versionCode)
        val partFile = partFileForVersion(updatesDir, releaseInfo.versionCode)
        val metaFile = metaFileForVersion(updatesDir, releaseInfo.versionCode)
        val expectedSize = releaseInfo.sizeBytes?.takeIf { it > 0L }

        // 1. Reuse already-downloaded, fully verified APK on disk if present.
        tryReuseVerifiedFinalApk(
            finalApkFile = finalApkFile,
            expectedSize = expectedSize,
            expectedSha256 = expectedSha256,
            versionCode = releaseInfo.versionCode,
            onProgress = onProgress,
        )?.let { return it }
        if (finalApkFile.exists()) {
            runCatching { finalApkFile.delete() }
        }

        // 2. Validate existing `.part` against `.meta` (`versionCode + sha256`), discarding stale bytes.
        val existingMeta = readPartMeta(metaFile)
        val validExistingPartBytes = if (partFile.isFile &&
            existingMeta != null &&
            existingMeta.versionCode == releaseInfo.versionCode &&
            existingMeta.sha256 == expectedSha256 &&
            (expectedSize == null || partFile.length() < expectedSize)
        ) {
            partFile.length().coerceAtLeast(0L)
        } else {
            runCatching { partFile.delete() }
            runCatching { metaFile.delete() }
            0L
        }

        // 3. Pre-download free-space check (2x APK + 20 MiB unpack overhead, floor 50 MiB).
        val estimatedApkBytes = expectedSize ?: DEFAULT_FALLBACK_ESTIMATED_APK_BYTES
        val requiredFreeBytes = maxOf(
            estimatedApkBytes * 2L + INSTALL_UNPACK_OVERHEAD_BYTES,
            MIN_REQUIRED_FREE_SPACE_BYTES,
        ) - validExistingPartBytes
        val availableBytes = availableSpaceBytesProvider(updatesDir)
        if (availableBytes < requiredFreeBytes.coerceAtLeast(0L)) {
            return DirectApkDownloadOutcome.InsufficientStorage
        }

        var definitiveMissingCount = 0
        var sawIntegrityMismatch = false
        var lastErrorReason: String? = null

        for (candidateUrl in candidateUrls) {
            currentCoroutineContext().ensureActive()
            var useDirectSystemDns = false
            var attempt = 0
            while (attempt < MAX_ATTEMPTS_PER_URL) {
                attempt++
                currentCoroutineContext().ensureActive()
                val outcome = try {
                    executeSingleStreamingAttempt(
                        initialUrl = candidateUrl,
                        releaseInfo = releaseInfo,
                        expectedSha256 = expectedSha256,
                        expectedSize = expectedSize,
                        partFile = partFile,
                        metaFile = metaFile,
                        useDirectSystemDns = useDirectSystemDns,
                        onPinnedBodyStall = { useDirectSystemDns = true },
                        onProgress = onProgress,
                    )
                } catch (cancelled: CancellationException) {
                    return DirectApkDownloadOutcome.Cancelled
                }

                when (outcome) {
                    SingleAttemptOutcome.Completed -> {
                        currentCoroutineContext().ensureActive()
                        if (!partFile.isFile) {
                            // External OS cache eviction or concurrent cleanup removed `.part` before
                            // verification: check if a verified `.apk` already exists, else retry (#280).
                            tryReuseVerifiedFinalApk(
                                finalApkFile = finalApkFile,
                                expectedSize = expectedSize,
                                expectedSha256 = expectedSha256,
                                versionCode = releaseInfo.versionCode,
                                onProgress = onProgress,
                            )?.let { return it }
                            runCatching {
                                updatesDir.mkdirs()
                                metaFile.delete()
                            }
                            lastErrorReason = "part_file_evicted"
                            continue
                        }

                        val sizeOk = expectedSize == null || partFile.length() == expectedSize
                        val actualSha256 = if (sizeOk) computeFileSha256Hex(partFile) else null
                        if (!partFile.isFile) {
                            tryReuseVerifiedFinalApk(
                                finalApkFile = finalApkFile,
                                expectedSize = expectedSize,
                                expectedSha256 = expectedSha256,
                                versionCode = releaseInfo.versionCode,
                                onProgress = onProgress,
                            )?.let { return it }
                            runCatching {
                                updatesDir.mkdirs()
                                metaFile.delete()
                            }
                            lastErrorReason = "part_file_evicted"
                            continue
                        }

                        if (sizeOk && actualSha256 == expectedSha256) {
                            currentCoroutineContext().ensureActive()
                            beforePromoteHookForTesting?.invoke(partFile, finalApkFile)
                            val promoteError = try {
                                promoteVerifiedPartToFinal(
                                    partFile = partFile,
                                    metaFile = metaFile,
                                    finalApkFile = finalApkFile,
                                    updatesDir = updatesDir,
                                    keepVersionCode = releaseInfo.versionCode,
                                )
                                null
                            } catch (ioError: IOException) {
                                ioError
                            }
                            if (promoteError == null) {
                                val finalSize = finalApkFile.length()
                                onProgress(finalSize, finalSize)
                                return DirectApkDownloadOutcome.Success(
                                    apkFile = finalApkFile,
                                    versionCode = releaseInfo.versionCode,
                                    sha256 = expectedSha256,
                                    sizeBytes = finalSize,
                                )
                            }

                            // Promotion failed (e.g. NoSuchFileException after OS cache eviction or
                            // disk full). Reuse verified final APK if present, report low storage,
                            // or clean up and retry cleanly without crashing (#280).
                            tryReuseVerifiedFinalApk(
                                finalApkFile = finalApkFile,
                                expectedSize = expectedSize,
                                expectedSha256 = expectedSha256,
                                versionCode = releaseInfo.versionCode,
                                onProgress = onProgress,
                            )?.let { return it }
                            runCatching {
                                partFile.delete()
                                metaFile.delete()
                                updatesDir.mkdirs()
                            }
                            if (availableSpaceBytesProvider(updatesDir) < estimatedApkBytes) {
                                return DirectApkDownloadOutcome.InsufficientStorage
                            }
                            lastErrorReason = "promote_io_error"
                            continue
                        } else {
                            // Hash or declared size mismatch -> purge corrupt `.part` and try next mirror.
                            runCatching { partFile.delete() }
                            runCatching { metaFile.delete() }
                            sawIntegrityMismatch = true
                            lastErrorReason = if (!sizeOk) "size_mismatch" else "sha256_mismatch"
                            break
                        }
                    }

                    SingleAttemptOutcome.RetrySameUrl -> {
                        continue
                    }

                    SingleAttemptOutcome.DefinitiveMissing -> {
                        definitiveMissingCount++
                        lastErrorReason = "http_404_410"
                        break
                    }

                    is SingleAttemptOutcome.SwitchMirror -> {
                        lastErrorReason = outcome.reason
                        break
                    }
                }
            }
        }

        if (definitiveMissingCount == candidateUrls.size || sawIntegrityMismatch) {
            runCatching { partFile.delete() }
            runCatching { metaFile.delete() }
            return DirectApkDownloadOutcome.ArtifactSupersededOrMissing
        }

        return DirectApkDownloadOutcome.NetworkFailure(lastErrorReason)
    }

    private fun tryReuseVerifiedFinalApk(
        finalApkFile: File,
        expectedSize: Long?,
        expectedSha256: String,
        versionCode: Int,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    ): DirectApkDownloadOutcome.Success? {
        if (!finalApkFile.isFile) return null
        val size = finalApkFile.length()
        if (expectedSize != null && size != expectedSize) return null
        if (computeFileSha256Hex(finalApkFile) != expectedSha256) return null
        onProgress(size, size)
        return DirectApkDownloadOutcome.Success(
            apkFile = finalApkFile,
            versionCode = versionCode,
            sha256 = expectedSha256,
            sizeBytes = size,
        )
    }

    private suspend fun executeSingleStreamingAttempt(
        initialUrl: String,
        releaseInfo: AppUpdateReleaseInfo,
        expectedSha256: String,
        expectedSize: Long?,
        partFile: File,
        metaFile: File,
        useDirectSystemDns: Boolean,
        onPinnedBodyStall: () -> Unit,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    ): SingleAttemptOutcome {
        val existingMeta = readPartMeta(metaFile)
        val resumeOffset = if (partFile.isFile &&
            existingMeta != null &&
            existingMeta.versionCode == releaseInfo.versionCode &&
            existingMeta.sha256 == expectedSha256 &&
            (expectedSize == null || partFile.length() < expectedSize)
        ) {
            partFile.length().coerceAtLeast(0L)
        } else {
            0L
        }
        val resumeEtag = existingMeta?.etag?.takeIf { it.isNotBlank() && resumeOffset > 0L }

        val cfFactory = callFactory as? CloudflareAcceleratedCallFactory
        var currentUrl = initialUrl
        var redirectsFollowed = 0

        while (true) {
            currentCoroutineContext().ensureActive()
            val reqBuilder = Request.Builder()
                .url(currentUrl)
                .header("Accept-Encoding", "identity")
                .get()
            if (resumeOffset > 0L) {
                reqBuilder.header("Range", "bytes=$resumeOffset-")
                if (resumeEtag != null) {
                    reqBuilder.header("If-Range", resumeEtag)
                }
            }
            val request = reqBuilder.build()
            val pinnedFamily = if (!useDirectSystemDns) {
                cfFactory?.activePinnedFamilyForHostOrNull(request.url.host)
            } else {
                null
            }
            val call = if (cfFactory != null) {
                cfFactory.newStreamingDownloadCall(
                    request = request,
                    directSystemDnsOnly = useDirectSystemDns,
                )
            } else {
                callFactory.newCall(request)
            }

            val response = try {
                awaitCall(call)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (ioError: IOException) {
                if (cfFactory != null && pinnedFamily != null) {
                    cfFactory.reportPinnedBodyReadFailure(request.url.host, pinnedFamily)
                    onPinnedBodyStall()
                }
                return SingleAttemptOutcome.RetrySameUrl
            }

            response.use { resp ->
                if (resp.code in setOf(301, 302, 303, 307, 308)) {
                    val rawLocation = resp.header("Location")?.trim()
                        ?: return SingleAttemptOutcome.SwitchMirror("empty_redirect_location")
                    val resolved = resp.request.url.resolve(rawLocation)?.toString()
                        ?: return SingleAttemptOutcome.SwitchMirror("invalid_redirect_url")
                    if (!ServerNoticeAndUpdateRepository.isTrustedUpdateApkUrl(
                            rawUrl = resolved,
                            allowedHosts = allowedHosts,
                            allowCleartextForTesting = allowCleartextForTesting,
                        )
                    ) {
                        return SingleAttemptOutcome.SwitchMirror("untrusted_redirect_host")
                    }
                    redirectsFollowed++
                    if (redirectsFollowed > MAX_REDIRECTS) {
                        return SingleAttemptOutcome.SwitchMirror("too_many_redirects")
                    }
                    currentUrl = resolved
                    return@use
                }

                when (resp.code) {
                    404, 410 -> return SingleAttemptOutcome.DefinitiveMissing

                    416 -> {
                        partFile.delete()
                        metaFile.delete()
                        return SingleAttemptOutcome.RetrySameUrl
                    }

                    200, 206 -> {
                        val contentType = resp.header("Content-Type")?.trim()
                        if (contentType != null && contentType.startsWith("text/html", ignoreCase = true)) {
                            // Cloudflare Pages / Workers Static Assets SPA fallback returns 200 text/html
                            // (`index.html`) when a requested `.apk` path does not exist.
                            return SingleAttemptOutcome.DefinitiveMissing
                        }
                        val isPartial = resp.code == 206
                        val appendStartOffset: Long
                        val resolvedTotalBytes: Long
                        if (isPartial) {
                            val parsedRange = parseContentRange(resp.header("Content-Range"))
                            if (parsedRange == null || parsedRange.first != resumeOffset) {
                                partFile.delete()
                                metaFile.delete()
                                return SingleAttemptOutcome.RetrySameUrl
                            }
                            if (expectedSize != null && parsedRange.second > 0L && parsedRange.second != expectedSize) {
                                partFile.delete()
                                metaFile.delete()
                                return SingleAttemptOutcome.DefinitiveMissing
                            }
                            appendStartOffset = resumeOffset
                            resolvedTotalBytes = when {
                                parsedRange.second > 0L -> parsedRange.second
                                expectedSize != null -> expectedSize
                                resp.body.contentLength() > 0L -> resumeOffset + resp.body.contentLength()
                                else -> 0L
                            }
                        } else {
                            appendStartOffset = 0L
                            val contentLen = resp.body.contentLength()
                            resolvedTotalBytes = when {
                                expectedSize != null -> expectedSize
                                contentLen > 0L -> contentLen
                                else -> 0L
                            }
                        }

                        val responseEtag = resp.header("ETag")?.trim().orEmpty()
                        writePartMeta(
                            metaFile = metaFile,
                            meta = PartResumeMeta(
                                versionCode = releaseInfo.versionCode,
                                sha256 = expectedSha256,
                                sizeBytes = expectedSize ?: resolvedTotalBytes,
                                etag = responseEtag,
                            ),
                        )

                        return try {
                            streamBodyToPartFile(
                                response = resp,
                                partFile = partFile,
                                append = isPartial && appendStartOffset > 0L,
                                initialBytesWritten = appendStartOffset,
                                totalBytes = resolvedTotalBytes,
                                onProgress = onProgress,
                            )
                            SingleAttemptOutcome.Completed
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (ioError: IOException) {
                            if (cfFactory != null && pinnedFamily != null) {
                                cfFactory.reportPinnedBodyReadFailure(resp.request.url.host, pinnedFamily)
                                onPinnedBodyStall()
                            }
                            SingleAttemptOutcome.RetrySameUrl
                        }
                    }

                    else -> return SingleAttemptOutcome.SwitchMirror("http_${resp.code}")
                }
            }
        }
    }

    private suspend fun streamBodyToPartFile(
        response: Response,
        partFile: File,
        append: Boolean,
        initialBytesWritten: Long,
        totalBytes: Long,
        onProgress: (bytesDownloaded: Long, totalBytes: Long) -> Unit,
    ) {
        val expectedRemainingWireBytes = response.body.contentLength()
        var bytesWrittenThisResponse = 0L
        var totalWritten = initialBytesWritten
        var lastEmitMonoMs = 0L
        var lastEmitBytes = initialBytesWritten
        val buffer = ByteArray(COPY_BUFFER_BYTES)

        onProgress(totalWritten, totalBytes)

        partFile.parentFile?.mkdirs()
        if (append && (!partFile.isFile || partFile.length() != initialBytesWritten)) {
            runCatching { partFile.delete() }
            throw IOException("Partial APK file missing or size changed before resume")
        }

        response.body.byteStream().use { input ->
            FileOutputStream(partFile, append).use { output ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read == -1) break
                    if (read == 0) continue
                    output.write(buffer, 0, read)
                    bytesWrittenThisResponse += read
                    totalWritten += read

                    val nowMono = monotonicClockMillis()
                    if (nowMono - lastEmitMonoMs >= PROGRESS_EMIT_MIN_INTERVAL_MS ||
                        totalWritten - lastEmitBytes >= PROGRESS_EMIT_MIN_BYTES
                    ) {
                        lastEmitMonoMs = nowMono
                        lastEmitBytes = totalWritten
                        onProgress(totalWritten, totalBytes)
                    }
                }
                output.flush()
            }
        }

        if (expectedRemainingWireBytes > 0L && bytesWrittenThisResponse != expectedRemainingWireBytes) {
            throw IOException(
                "Truncated APK stream: expected $expectedRemainingWireBytes bytes, got $bytesWrittenThisResponse",
            )
        }
        onProgress(totalWritten, totalBytes)
    }

    private fun parseContentRange(header: String?): Pair<Long, Long>? {
        val trimmed = header?.trim().orEmpty()
        val match = CONTENT_RANGE_REGEX.matchEntire(trimmed) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        if (end < start) return null
        val total = match.groupValues[3].let { raw ->
            if (raw == "*") -1L else raw.toLongOrNull() ?: return null
        }
        return start to total
    }

    private fun promoteVerifiedPartToFinal(
        partFile: File,
        metaFile: File,
        finalApkFile: File,
        updatesDir: File,
        keepVersionCode: Int,
    ) {
        updatesDir.mkdirs()
        if (!partFile.isFile) {
            throw NoSuchFileException(
                file = partFile,
                reason = "The verified .part file no longer exists before promotion.",
            )
        }
        if (finalApkFile.exists()) {
            finalApkFile.delete()
        }
        if (!partFile.renameTo(finalApkFile)) {
            val tempFinal = File(updatesDir, "${finalApkFile.name}.promoting")
            try {
                partFile.copyTo(tempFinal, overwrite = true)
                if (finalApkFile.exists()) {
                    finalApkFile.delete()
                }
                if (!tempFinal.renameTo(finalApkFile)) {
                    tempFinal.copyTo(finalApkFile, overwrite = true)
                    runCatching { tempFinal.delete() }
                }
            } catch (ioError: IOException) {
                runCatching { tempFinal.delete() }
                runCatching { finalApkFile.delete() }
                throw ioError
            }
            runCatching { partFile.delete() }
        }
        if (!finalApkFile.isFile || finalApkFile.length() <= 0L) {
            runCatching { finalApkFile.delete() }
            throw IOException("Promoted APK missing or empty after rename/copy")
        }
        runCatching { metaFile.delete() }

        // Remove superseded older update artifacts so `cacheDir/updates/` never accumulates multiple APKs.
        runCatching {
            updatesDir.listFiles()?.forEach { child ->
                val code = parseVersionCodeFromArtifactName(child.name) ?: return@forEach
                if (code < keepVersionCode) {
                    runCatching { child.delete() }
                }
            }
        }
    }

    private fun readPartMeta(metaFile: File): PartResumeMeta? {
        if (!metaFile.isFile || !metaFile.canRead()) return null
        return runCatching {
            val map = LinkedHashMap<String, String>()
            metaFile.readLines().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                }
            }
            val versionCode = map["versionCode"]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
            val sha256 = map["sha256"]?.lowercase(Locale.ROOT)?.takeIf { it.length == 64 } ?: return null
            val sizeBytes = map["sizeBytes"]?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val etag = map["etag"].orEmpty()
            PartResumeMeta(versionCode, sha256, sizeBytes, etag)
        }.getOrNull()
    }

    private fun writePartMeta(metaFile: File, meta: PartResumeMeta) {
        runCatching {
            metaFile.parentFile?.mkdirs()
            val content = buildString {
                append("versionCode=").append(meta.versionCode).append('\n')
                append("sha256=").append(meta.sha256).append('\n')
                append("sizeBytes=").append(meta.sizeBytes).append('\n')
                append("etag=").append(meta.etag).append('\n')
            }
            metaFile.writeText(content)
        }
    }

    private suspend fun awaitCall(call: Call): Response =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                OkHttpProbeTransport.cancelCallSafely(
                    call = call,
                    fallbackExecutor = OkHttpProbeTransport.defaultSharedBaseOkHttpClient().dispatcher.executorService,
                )
            }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isActive) {
                            continuation.resumeWith(Result.failure(e))
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (continuation.isActive) {
                            continuation.resume(response)
                        } else {
                            response.close()
                        }
                    }
                },
            )
        }
}
