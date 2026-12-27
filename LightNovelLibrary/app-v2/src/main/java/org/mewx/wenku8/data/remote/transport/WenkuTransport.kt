package org.mewx.wenku8.data.remote.transport

/**
 * Typed result of a lightweight `HEAD` availability probe via [WenkuTransport.headResource].
 */
data class HeadResourceResult(
    val statusCode: Int,
    val contentLength: Long,
    val finalUrl: String,
    val contentType: String? = null,
)

/**
 * HTTP 200 binary payload returned by [WenkuTransport.getBytesWithMetadata].
 *
 * @property bytes Complete decoded response payload.
 * @property hasVerifiedContentLength `true` ONLY when the HTTP response declared a positive
 *   uncompressed `Content-Length` and the received wire byte count matched it exactly, proving
 *   the payload was delivered verbatim from origin rather than truncated mid-stream.
 * @property contentType Raw HTTP `Content-Type` header if present.
 */
data class VerifiedBinaryPayload(
    val bytes: ByteArray,
    val hasVerifiedContentLength: Boolean,
    val contentType: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is VerifiedBinaryPayload) return false
        return bytes.contentEquals(other.bytes) &&
            hasVerifiedContentLength == other.hasVerifiedContentLength &&
            contentType == other.contentType
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + hasVerifiedContentLength.hashCode()
        result = 31 * result + (contentType?.hashCode() ?: 0)
        return result
    }
}

/**
 * Typed result of a sealed `WK8-RNE-1` POST request against `/v2/api`.
 */
sealed interface RelayPostResult {
    /** HTTP 200 with decoded UTF-8/binary response body. */
    data class Success(val bodyBytes: ByteArray) : RelayPostResult {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is Success) return false
            return bodyBytes.contentEquals(other.bodyBytes)
        }

        override fun hashCode(): Int = bodyBytes.contentHashCode()
    }

    /** HTTP 426 Upgrade Required (`SCHEME_RETIRED` or `VERSION_TOO_OLD`). Never retried. */
    data class UpgradeRequired(
        val minVersionCode: Int? = null,
        val minVersionName: String? = null,
    ) : RelayPostResult

    /** HTTP 403 Forbidden (or non-clock-skew 401) — request rejected by server policy/auth. */
    data object AuthRejected : RelayPostResult

    /** HTTP 429 Too Many Requests. Never retried or rotated. */
    data object RateLimited : RelayPostResult

    /** Transport I/O failure, timeout, non-200 server error, or unavailable native sealer. */
    data class NetworkFailure(val debugDetail: String? = null) : RelayPostResult
}

/**
 * Pluggable HTTP transport boundary for Wenku8 `:app-v2` calls.
 *
 * All relay API actions route uniformly through [postSealedAction] (`POST /v2/api` sealed via
 * `:api`'s `WK8-RNE-1` native envelope), while [getBytes] handles direct unauthenticated GETs
 * (covers, illustrations, server notices, and direct-channel version metadata).
 */
interface WenkuTransport {
    /**
     * True when the compiled `:api` module provides a real relay endpoint rather than
     * `:api-stub`'s `"Unknown"` placeholder.
     */
    val isEndpointConfigured: Boolean

    /**
     * Seals [rawActionQuery] (binding the active `PHPSESSID` cookie header if present) and POSTs
     * the binary envelope to `/v2/api`.
     *
     * Audited read-only calls may pass `isIdempotentReadOnly = true` to permit at-most-once
     * post-send fallback replay when a pinned candidate IP fails mid-flight. Every retry mints a
     * fresh sealed envelope with a new nonce and timestamp.
     */
    suspend fun postSealedAction(
        rawActionQuery: String,
        isIdempotentReadOnly: Boolean = false,
    ): RelayPostResult

    /**
     * Fetches raw HTTP 200 payload bytes via GET (used for server notices, version checks, and
     * account avatars / cover images) without attaching session cookies to third-party or CDN hosts.
     */
    suspend fun getBytes(url: String): ByteArray? = null

    /**
     * Fetches raw HTTP 200 payload bytes alongside `Content-Length` verification metadata so
     * image pipelines can distinguish origin-truncated assets from mid-stream network drops.
     */
    suspend fun getBytesWithMetadata(url: String): VerifiedBinaryPayload? {
        val bytes = getBytes(url) ?: return null
        return VerifiedBinaryPayload(
            bytes = bytes,
            hasVerifiedContentLength = false,
        )
    }

    /**
     * Probes [url] with an HTTP `HEAD` request (riding any active Cloudflare preferred IP) to
     * check artifact availability and declared `Content-Length` without downloading the body.
     * Returns `null` on transport error or in lightweight test fakes.
     */
    suspend fun headResource(url: String): HeadResourceResult? = null

    /**
     * Clears any active `PHPSESSID` session cookie held by the transport so explicit logout never
     * leaks a prior session token onto subsequent requests.
     */
    fun clearSessionCookie() {}

    /**
     * Returns current epoch time adjusted by any learned transport clock-skew offset so signed
     * client proofs stay aligned with sealed envelope timestamps even on drifted device clocks.
     */
    fun currentAdjustedEpochMs(): Long = System.currentTimeMillis()

    companion object {
        const val UNKNOWN_ENDPOINT_SENTINEL: String = "Unknown"
    }
}
