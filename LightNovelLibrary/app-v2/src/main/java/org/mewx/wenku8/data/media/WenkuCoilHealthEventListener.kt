package org.mewx.wenku8.data.media

import coil3.EventListener
import coil3.decode.DataSource
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.HttpException
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult

/**
 * Coil 3 [EventListener] that:
 * 1. Feeds Wenku8 cover & illustration lifecycle events (`onStart`, `onCancel`, `onSuccess`,
 *    `onError`) into [ImageLoadHealthMonitor] with exact `DataSource.NETWORK` distinction.
 * 2. Self-heals corrupt / non-image Coil `DiskCache` entries on decode errors so poisoned files
 *    from prior versions or interrupted transfers never stay stuck forever.
 */
class WenkuCoilHealthEventListener(
    private val healthMonitor: ImageLoadHealthMonitor,
    private val diskCacheProvider: () -> DiskCache?,
    private val memoryCacheProvider: () -> MemoryCache? = { null },
) : EventListener() {

    private var trackedCategory: ImageAssetCategory? = null
    private var trackedCanonicalKey: String? = null
    private var trackedUrl: String? = null
    private var settled: Boolean = false

    override fun onStart(request: ImageRequest) {
        val url = extractUrlString(request) ?: return
        val classified = ImageLoadHealthMonitor.classifyAsset(url) ?: return
        trackedCategory = classified.first
        trackedCanonicalKey = classified.second
        trackedUrl = url
        settled = false
        healthMonitor.onLoadStarted(classified.first, classified.second)
    }

    override fun onCancel(request: ImageRequest) {
        val category = trackedCategory ?: return
        val key = trackedCanonicalKey ?: return
        if (settled) return
        settled = true
        healthMonitor.onLoadCancelled(category, key)
    }

    override fun onSuccess(request: ImageRequest, result: SuccessResult) {
        val category = trackedCategory ?: return
        val key = trackedCanonicalKey ?: return
        if (settled) return
        settled = true
        val fromNetwork = result.dataSource == DataSource.NETWORK
        healthMonitor.onLoadSucceeded(
            category = category,
            canonicalKey = key,
            fromNetwork = fromNetwork,
        )
    }

    override fun onError(request: ImageRequest, result: ErrorResult) {
        val category = trackedCategory
        val key = trackedCanonicalKey
        val url = trackedUrl ?: extractUrlString(request)

        val throwable = result.throwable
        val failureKind = classifyCoilError(throwable)

        // Self-heal poisoned/corrupt Coil DiskCache entries when decoding fails (e.g. a previously
        // cached captive-portal HTML body or truncated image file).
        val hadCorruptDiskEntry = if (url != null && throwable !is HttpException) {
            evictCorruptDiskCacheEntryIfInvalid(
                request = request,
                url = url,
                canonicalKey = key,
            )
        } else {
            false
        }

        if (category != null && key != null && !settled) {
            settled = true
            val effectiveKind = if (
                failureKind == ImageLoadFailureKind.IGNORED &&
                (hadCorruptDiskEntry || isLikelyNonImageNetworkDecodeError(throwable))
            ) {
                ImageLoadFailureKind.FAST_TRANSPORT_FAILURE
            } else {
                failureKind
            }
            healthMonitor.onLoadFailed(category, key, effectiveKind)
        }
    }

    private fun evictCorruptDiskCacheEntryIfInvalid(
        request: ImageRequest,
        url: String,
        canonicalKey: String?,
    ): Boolean {
        val diskCache = diskCacheProvider() ?: return false
        val candidateKeys = listOfNotNull(
            request.diskCacheKey,
            canonicalKey,
            WenkuImageRequests.canonicalCacheKeyForUrl(url),
            url.trim(),
        ).distinct()
        var evictedAny = false
        for (cacheKey in candidateKeys) {
            val snapshot = runCatching { diskCache.openSnapshot(cacheKey) }.getOrNull() ?: continue
            val isCorrupt = snapshot.use { snap ->
                val dataFile = snap.data.toFile()
                !dataFile.isFile || !WenkuImageValidator.hasValidImageStructure(dataFile)
            }
            if (isCorrupt) {
                runCatching { diskCache.remove(cacheKey) }
                runCatching { memoryCacheProvider()?.remove(MemoryCache.Key(cacheKey)) }
                evictedAny = true
            }
        }
        return evictedAny
    }

    class Factory(
        private val healthMonitor: ImageLoadHealthMonitor,
        private val diskCacheProvider: () -> DiskCache?,
        private val memoryCacheProvider: () -> MemoryCache? = { null },
    ) : EventListener.Factory {
        override fun create(request: ImageRequest): EventListener {
            return WenkuCoilHealthEventListener(
                healthMonitor = healthMonitor,
                diskCacheProvider = diskCacheProvider,
                memoryCacheProvider = memoryCacheProvider,
            )
        }
    }

    companion object {
        internal fun extractUrlString(request: ImageRequest): String? {
            return when (val data = request.data) {
                is String -> data.trim().takeIf { it.isNotEmpty() }
                is coil3.Uri -> data.toString().trim().takeIf { it.isNotEmpty() }
                is android.net.Uri -> data.toString().trim().takeIf { it.isNotEmpty() }
                is java.net.URI -> data.toString().trim().takeIf { it.isNotEmpty() }
                else -> null
            }
        }

        internal fun classifyCoilError(throwable: Throwable): ImageLoadFailureKind {
            var cursor: Throwable? = throwable
            var depth = 0
            while (cursor != null && depth < 8) {
                if (cursor is HttpException) {
                    return ImageLoadHealthMonitor.classifyHttpStatus(cursor.response.code)
                }
                cursor = cursor.cause
                depth++
            }
            return ImageLoadHealthMonitor.classifyThrowable(throwable)
        }

        private fun isLikelyNonImageNetworkDecodeError(throwable: Throwable): Boolean {
            val msg = throwable.message?.lowercase().orEmpty()
            return msg.contains("unable to decode") ||
                msg.contains("failed to create image decoder") ||
                msg.contains("incomplete") ||
                throwable is IllegalStateException
        }
    }
}
