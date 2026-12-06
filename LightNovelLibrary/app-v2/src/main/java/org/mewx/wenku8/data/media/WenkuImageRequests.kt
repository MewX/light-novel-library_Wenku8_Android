package org.mewx.wenku8.data.media

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import coil3.Extras
import coil3.Uri
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.key.Keyer
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.crossfade
import coil3.size.Size
import okhttp3.Interceptor
import okhttp3.Response
import org.mewx.wenku8.data.remote.parser.WenkuXmlParsers
import org.mewx.wenku8.ui.theme.LocalEinkMode

/**
 * Monotonic generation counter emitted whenever a new preferred Cloudflare edge route activates.
 *
 * Scoped via `CompositionLocalProvider` so full-screen overlays (e.g. cover lightbox or Artbook
 * lightbox) can freeze the epoch for occluded underlying layers, preventing invisible background
 * screens from reloading while covered.
 */
val LocalImageRouteRetryEpoch = compositionLocalOf { 0L }

/**
 * Returns the live [LocalImageRouteRetryEpoch] while visible, or freezes at the last non-occluded
 * epoch while [isOccluded] is `true` so hidden layers underneath overlays never reload images
 * until the overlay closes.
 */
@Composable
fun rememberEffectiveRouteRetryEpoch(isOccluded: Boolean): Long {
    val liveEpoch = LocalImageRouteRetryEpoch.current
    var frozenEpoch by remember { mutableLongStateOf(liveEpoch) }
    if (!isOccluded) {
        frozenEpoch = liveEpoch
    }
    return if (isOccluded) frozenEpoch else liveEpoch
}

/**
 * Per-image-slot state machine enforcing **strictly viewport-only, failed-only** auto-reload when
 * [LocalImageRouteRetryEpoch] advances after network optimization succeeds:
 * - Already-loaded images (`hasFailed == false`) keep their original [appliedEpoch] and NEVER reload.
 * - Off-screen items (scrolled past in `LazyColumn` / `LazyRow`, off-screen `HorizontalPager`
 *   pages, or disposed tabs/scenes) have `isInViewport == false` and NEVER reload while off-screen.
 * - When an off-screen failed item later enters the viewport (e.g. user swipes onto that pager page)
 *   after the route epoch advanced, it reloads immediately on entry.
 * - When an in-flight request started on an old route fails AFTER a new route activated while still
 *   in viewport, [onLoadError] sees `latestObservedRouteEpoch > appliedEpoch` and retries cleanly.
 */
@Stable
class ViewportAwareImageRetryState internal constructor(
    initialEpoch: Long = 0L,
) {
    var appliedEpoch: Long by mutableLongStateOf(initialEpoch)
        private set
    var hasFailed: Boolean by mutableStateOf(false)
        private set
    var isInViewport: Boolean by mutableStateOf(false)
        private set
    internal var latestObservedRouteEpoch: Long by mutableLongStateOf(initialEpoch)
        private set

    fun onLoadingStarted() {
        hasFailed = false
    }

    fun onLoadSuccess() {
        hasFailed = false
    }

    fun onLoadError() {
        hasFailed = true
        tryAdvanceEpochIfEligible()
    }

    fun updateViewportVisibility(visible: Boolean) {
        if (isInViewport == visible) return
        isInViewport = visible
        if (visible) {
            tryAdvanceEpochIfEligible()
        }
    }

    fun onRouteEpochObserved(liveEpoch: Long) {
        if (liveEpoch <= latestObservedRouteEpoch) return
        latestObservedRouteEpoch = liveEpoch
        tryAdvanceEpochIfEligible()
    }

    private fun tryAdvanceEpochIfEligible() {
        if (isInViewport && hasFailed && latestObservedRouteEpoch > appliedEpoch) {
            appliedEpoch = latestObservedRouteEpoch
            hasFailed = false
        }
    }
}

@Composable
fun rememberViewportAwareImageRetryState(
    requestKey: Any?,
): ViewportAwareImageRetryState {
    val liveEpoch = LocalImageRouteRetryEpoch.current
    val state = remember(requestKey) { ViewportAwareImageRetryState(initialEpoch = liveEpoch) }
    LaunchedEffect(state, liveEpoch) {
        state.onRouteEpochObserved(liveEpoch)
    }
    DisposableEffect(state) {
        onDispose {
            state.updateViewportVisibility(false)
        }
    }
    return state
}

internal fun isLayoutCoordinatesVisibleInViewport(coords: LayoutCoordinates): Boolean {
    if (!coords.isAttached) return false
    val clippedBounds = coords.boundsInRoot()
    if (clippedBounds.width < 1f || clippedBounds.height < 1f) return false
    val rootSize = coords.findRootCoordinates().size
    if (rootSize.width <= 0 || rootSize.height <= 0) return false
    return clippedBounds.right > 0f &&
        clippedBounds.bottom > 0f &&
        clippedBounds.left < rootSize.width.toFloat() &&
        clippedBounds.top < rootSize.height.toFloat()
}

fun Modifier.trackImageViewportVisibility(
    state: ViewportAwareImageRetryState,
): Modifier = this.onGloballyPositioned { coords ->
    state.updateViewportVisibility(isLayoutCoordinatesVisibleInViewport(coords))
}

/**
 * Drop-in cover [AsyncImage] wrapper enforcing strictly viewport-only, failed-only auto-reload
 * whenever [LocalImageRouteRetryEpoch] advances after network optimization activates.
 *
 * Uses `key(retryState.appliedEpoch)` around [AsyncImage] because Coil 3's default model equality
 * delegate ignores `ImageRequest.extras`:
 * - Already-loaded images keep `appliedEpoch` constant (`key` unchanged -> zero recomposition/flash).
 * - Only visible failed slots advance `appliedEpoch`, triggering a clean fresh Coil fetch on the
 *   newly activated route while keeping canonical `memoryCacheKey` / `diskCacheKey` intact.
 */
@Composable
fun WenkuCoverAsyncImage(
    aid: Int,
    coverUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    enableCrossfade: Boolean = false,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
) {
    val retryState = rememberViewportAwareImageRetryState(requestKey = aid to coverUrl)
    val appliedEpoch = retryState.appliedEpoch
    val model = WenkuImageRequests.rememberCoverImageRequest(
        aid = aid,
        coverUrl = coverUrl,
        enableCrossfade = enableCrossfade,
        retryEpoch = appliedEpoch,
    )
    key(appliedEpoch) {
        AsyncImage(
            model = model,
            contentDescription = contentDescription,
            contentScale = contentScale,
            onLoading = { retryState.onLoadingStarted() },
            onSuccess = { state ->
                retryState.onLoadSuccess()
                onSuccess?.invoke(state)
            },
            onError = { retryState.onLoadError() },
            modifier = modifier.trackImageViewportVisibility(retryState),
        )
    }
}

/**
 * Centralized Wenku8 image cache-key normalizer, Coil 3 [Keyer], immutable CDN cache-header
 * interceptor, and Compose [ImageRequest] helpers.
 *
 * Goals:
 * 1. **Minimize Wenku8 Server Load**: Normalize novel covers (`wenku8_cover_{aid}`) and chapter
 *    illustrations (`wenku8_illus_{legacyFileName}`) across `http`/`https` and mirror hosts
 *    (`img.wenku8.com`, `pic.wenku8.com`, `pic.wenku8.cn`, relay endpoints) so any asset fetched
 *    once is reused across MemoryCache, DiskCache (`256 MB`), Artbook Lightbox, and Offline Downloads.
 * 2. **Eliminate Shared-Element Cover Flash**: Decode compact Wenku8 `{aid}s.jpg` covers at
 *    [Size.ORIGINAL] with matching `memoryCacheKey` + `placeholderMemoryCacheKey` and `crossfade(false)`
 *    so `DiscoveryNovelCard` / `Bookshelf` / `Search` -> `NovelDetailScreen` transitions render the
 *    cached bitmap synchronously on Frame 1 with zero blank frames.
 */
object WenkuImageRequests {

    const val COIL_DISK_CACHE_DIR_NAME: String = "coil_image_cache"
    const val ARTBOOK_CACHE_DIR_NAME: String = "artbook_images"
    const val COIL_DISK_CACHE_MAX_BYTES: Long = 256L * 1024L * 1024L // 256 MiB
    const val IMMUTABLE_CACHE_CONTROL_HEADER: String = "public, max-age=31536000, immutable"
    const val NO_STORE_CACHE_CONTROL_HEADER: String = "no-store"
    val WENKU_ROUTE_RETRY_EPOCH_EXTRA_KEY: Extras.Key<Long> = Extras.Key(default = 0L)

    private val WENKU_COVER_URL_REGEX =
        Regex("/image/\\d+/(\\d+)/\\1s?\\.jpg", RegexOption.IGNORE_CASE)
    private val WENKU_AVATAR_URL_REGEX =
        Regex("/avatars?/([^?#]+)", RegexOption.IGNORE_CASE)

    fun canonicalCoverCacheKey(aid: Int): String = "wenku8_cover_$aid"

    fun extractCoverAidFromUrl(imageUrl: String): Int? {
        return WENKU_COVER_URL_REGEX.find(imageUrl)
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
    }

    fun canonicalIllustrationCacheKey(imageUrl: String): String? {
        val clean = imageUrl.substringBefore('?').trim()
        if (clean.contains("/pictures/", ignoreCase = true)) {
            val legacyFileName = WenkuXmlParsers.generateLegacyImageFileName(clean)
            return if (legacyFileName.isNotEmpty()) {
                "wenku8_illus_$legacyFileName"
            } else {
                null
            }
        }
        // Also normalize direct mirror URLs without `/pictures/` (e.g. `https://pic.777743.xyz/3/3770/...`)
        // to the exact same canonical illustration cache key as `http://pic.wenku8.com/pictures/3/3770/...`!
        val parsed = runCatching { java.net.URI(clean) }.getOrNull() ?: return null
        val host = parsed.host?.trim()?.lowercase().orEmpty()
        if (!WenkuImageUrlPolicy.isIllustrationPoolHost(host)) return null
        val relPath = WenkuImageUrlPolicy.extractCanonicalPictureRelativePath(parsed.rawPath.orEmpty())
            ?: return null
        val normalizedLegacyName = "pictures" + relPath.replace("/", "")
        return "wenku8_illus_$normalizedLegacyName"
    }

    /**
     * Computes a deterministic, scheme- and mirror-independent cache key for Wenku8 image URLs.
     * Returns `null` for non-HTTP(S) URIs or unrecognized third-party URLs so Coil's default
     * keyer handles them normally.
     */
    fun canonicalCacheKeyForUrl(imageUrl: String): String? {
        val trimmed = imageUrl.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }

        extractCoverAidFromUrl(trimmed)?.let { aid ->
            return canonicalCoverCacheKey(aid)
        }

        canonicalIllustrationCacheKey(trimmed)?.let { illusKey ->
            return illusKey
        }

        WENKU_AVATAR_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { avatarTail ->
            return "wenku8_avatar_${avatarTail.lowercase()}"
        }

        return null
    }

    fun isImmutableWenkuStaticAssetUrl(url: String): Boolean {
        return extractCoverAidFromUrl(url) != null ||
            canonicalIllustrationCacheKey(url) != null
    }

    /**
     *Builds a shared-element-safe cover [ImageRequest] guaranteed to share the exact same
     * [Size.ORIGINAL] `MemoryCache` bitmap across list thumbnails (`76x110.dp`) and
     * `NovelDetailScreen`'s hero cover (`116x164.dp`).
     */
    fun buildCoverImageRequest(
        context: Context,
        aid: Int,
        coverUrl: String,
        enableCrossfade: Boolean = false,
        retryEpoch: Long = 0L,
    ): ImageRequest? {
        val trimmedUrl = coverUrl.trim()
        if (trimmedUrl.isEmpty()) return null
        val normalizedUrl = WenkuImageUrlPolicy.upgradeToHttpsIfSupported(trimmedUrl)
        val resolvedAid = if (aid > 0) aid else (extractCoverAidFromUrl(normalizedUrl) ?: 0)
        val cacheKey = if (resolvedAid > 0) {
            canonicalCoverCacheKey(resolvedAid)
        } else {
            canonicalCacheKeyForUrl(normalizedUrl) ?: normalizedUrl
        }
        return ImageRequest.Builder(context)
            .data(normalizedUrl)
            .memoryCacheKey(cacheKey)
            .diskCacheKey(cacheKey)
            .placeholderMemoryCacheKey(cacheKey)
            .size(Size.ORIGINAL)
            .crossfade(enableCrossfade)
            .apply {
                if (retryEpoch > 0L) {
                    extras[WENKU_ROUTE_RETRY_EPOCH_EXTRA_KEY] = retryEpoch
                }
            }
            .build()
    }

    @Composable
    fun rememberCoverImageRequest(
        aid: Int,
        coverUrl: String,
        enableCrossfade: Boolean = false,
        retryEpoch: Long = 0L,
    ): ImageRequest? {
        val context = LocalContext.current
        val isEink = LocalEinkMode.current
        val effectiveCrossfade = enableCrossfade && !isEink
        return remember(context, aid, coverUrl, effectiveCrossfade, retryEpoch) {
            buildCoverImageRequest(
                context = context,
                aid = aid,
                coverUrl = coverUrl,
                enableCrossfade = effectiveCrossfade,
                retryEpoch = retryEpoch,
            )
        }
    }

    fun buildIllustrationImageRequest(
        context: Context,
        imageUrl: String,
        enableCrossfade: Boolean = false,
        retryEpoch: Long = 0L,
    ): ImageRequest? {
        val trimmedUrl = imageUrl.trim()
        if (trimmedUrl.isEmpty()) return null
        val normalizedUrl = WenkuImageUrlPolicy.upgradeToHttpsIfSupported(trimmedUrl)
        val cacheKey = canonicalIllustrationCacheKey(normalizedUrl)
            ?: canonicalCacheKeyForUrl(normalizedUrl)
        return ImageRequest.Builder(context)
            .data(normalizedUrl)
            .apply {
                if (cacheKey != null) {
                    memoryCacheKey(cacheKey)
                    diskCacheKey(cacheKey)
                    placeholderMemoryCacheKey(cacheKey)
                }
                if (retryEpoch > 0L) {
                    extras[WENKU_ROUTE_RETRY_EPOCH_EXTRA_KEY] = retryEpoch
                }
            }
            .crossfade(enableCrossfade)
            .build()
    }

    @Composable
    fun rememberIllustrationImageRequest(
        imageUrl: String,
        enableCrossfade: Boolean = false,
        retryEpoch: Long = 0L,
    ): ImageRequest? {
        val context = LocalContext.current
        val isEink = LocalEinkMode.current
        val effectiveCrossfade = enableCrossfade && !isEink
        return remember(context, imageUrl, effectiveCrossfade, retryEpoch) {
            buildIllustrationImageRequest(
                context = context,
                imageUrl = imageUrl,
                enableCrossfade = effectiveCrossfade,
                retryEpoch = retryEpoch,
            )
        }
    }
}

/**
 * Coil 3 [Keyer] registered globally in `AppContainer.buildOfflineFirstImageLoader()` so every
 * Wenku8 cover, illustration, and avatar `Uri` maps to a canonical mirror-agnostic cache key.
 */
object WenkuCanonicalUriKeyer : Keyer<Uri> {
    override fun key(data: Uri, options: Options): String? {
        return WenkuImageRequests.canonicalCacheKeyForUrl(data.toString())
    }
}

/**
 * OkHttp network response interceptor that stamps long-lived `Cache-Control` headers onto static
 * Wenku8 cover & chapter illustration responses when origin servers omit or shorten `max-age`,
 * preventing Coil's `DiskCache` from issuing redundant revalidation requests.
 */
object WenkuImmutableImageCacheInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isSuccessful || !request.method.equals("GET", ignoreCase = true)) {
            return response
        }
        val urlString = request.url.toString()
        if (!WenkuImageRequests.isImmutableWenkuStaticAssetUrl(urlString)) {
            return response
        }
        val contentType = response.header("Content-Type")
        val contentLength = response.body.contentLength()
        val hasValidHeader = response.code == 200 &&
            WenkuImageValidator.isValidImageContentType(contentType) &&
            contentLength != 0L &&
            runCatching {
                WenkuImageValidator.hasValidImageHeaderPrefix(response.peekBody(16L).bytes())
            }.getOrDefault(false)
        if (!hasValidHeader) {
            // Never let ISP captive portals (`HTTP 200 text/html`), mislabeled HTML error pages,
            // or 0-byte responses poison Coil's DiskCache for a year.
            return response.newBuilder()
                .removeHeader("Pragma")
                .removeHeader("Expires")
                .removeHeader("ETag")
                .removeHeader("Last-Modified")
                .header("Cache-Control", WenkuImageRequests.NO_STORE_CACHE_CONTROL_HEADER)
                .build()
        }
        return response.newBuilder()
            .removeHeader("Pragma")
            .removeHeader("Expires")
            .header("Cache-Control", WenkuImageRequests.IMMUTABLE_CACHE_CONTROL_HEADER)
            .build()
    }
}
