package org.mewx.wenku8.data.donor

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.remote.transport.RelayPostResult
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Locale

/**
 * Current local verification state of this installation (independent of Wenku8 account login).
 */
sealed interface DonorEntitlementState {
    data object Unverified : DonorEntitlementState

    data class Verified(
        val donorId: Long,
        val maskedEmail: String,
        val serverCount: Int,
        val activeDevices: Int,
        val maxDevices: Int,
        val issuedAtMs: Long,
        val expiresAtMs: Long,
        val lastSyncedAtMs: Long,
    ) : DonorEntitlementState
}

/**
 * One-shot informational notices surfaced on the Profile screen when a silent renewal detects a
 * server-side entitlement or device-slot change.
 */
enum class DonorNoticeEvent {
    DEVICE_EVICTED,
    ENTITLEMENT_REVOKED,
}

sealed interface RequestOtpOutcome {
    data class Sent(val cooldownSec: Int) : RequestOtpOutcome
    data object InvalidEmail : RequestOtpOutcome
    data class Cooldown(val retryAfterSec: Int) : RequestOtpOutcome
    data object DailyLimitReached : RequestOtpOutcome
    data object RateLimited : RequestOtpOutcome
    data object EmailDeliveryFailed : RequestOtpOutcome
    data object UnavailableStub : RequestOtpOutcome
    data object UpgradeRequired : RequestOtpOutcome
    data object NetworkError : RequestOtpOutcome
}

sealed interface VerifyOtpOutcome {
    data class Activated(
        val state: DonorEntitlementState.Verified,
        val evictedOldestDevice: Boolean,
    ) : VerifyOtpOutcome

    data class InvalidOtp(val remainingAttempts: Int? = null) : VerifyOtpOutcome
    data object OtpExpired : VerifyOtpOutcome
    data object AttemptsExceeded : VerifyOtpOutcome
    data object VelocityLimited : VerifyOtpOutcome
    data object DeviceProofRejected : VerifyOtpOutcome
    data object UnavailableStub : VerifyOtpOutcome
    data object UpgradeRequired : VerifyOtpOutcome
    data object NetworkError : VerifyOtpOutcome
}

sealed interface RenewLeaseOutcome {
    data class Refreshed(val state: DonorEntitlementState.Verified) : RenewLeaseOutcome
    data object SkippedNotDue : RenewLeaseOutcome
    data object NotVerified : RenewLeaseOutcome
    data object DeviceEvicted : RenewLeaseOutcome
    data object EntitlementRevoked : RenewLeaseOutcome
    data object DeviceRevoked : RenewLeaseOutcome
    data object UnavailableStub : RenewLeaseOutcome
    data object NetworkError : RenewLeaseOutcome
}

@Serializable
private data class DonorApiJsonResponse(
    val ok: Boolean = false,
    val code: String? = null,
    val error: String? = null,
    val cooldownSec: Int? = null,
    val retryAfterSec: Int? = null,
    val remainingAttempts: Int? = null,
    val token: String? = null,
    val serverTimeMs: Long? = null,
    val evictedOldestDevice: Boolean = false,
)

/**
 * Coordinates email OTP verification, per-device offline lease verification (30-day TTL),
 * 24-hour silent background lease renewal, and explicit device sign-out.
 */
class DonorEntitlementRepository(
    private val transport: WenkuTransport,
    private val store: DonorEntitlementStore,
    private val keyProvider: DonorDeviceKeyProvider,
    private val tokenVerifier: DonorTokenVerifier = DonorTokenVerifier.production(),
    private val clockMs: () -> Long = { transport.currentAdjustedEpochMs() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val random: SecureRandom = SecureRandom(),
) {
    private val renewMutex = Mutex()
    private val _state = MutableStateFlow<DonorEntitlementState>(DonorEntitlementState.Unverified)
    val state: StateFlow<DonorEntitlementState> = _state.asStateFlow()

    private val _noticeEvent = MutableStateFlow<DonorNoticeEvent?>(null)
    val noticeEvent: StateFlow<DonorNoticeEvent?> = _noticeEvent.asStateFlow()

    init {
        restoreFromStoreSynchronously()
    }

    /** Synchronous cold-start check (`< 2ms`, zero network) for gating ad initialization. */
    fun isVerifiedNow(): Boolean = _state.value is DonorEntitlementState.Verified

    fun dismissNoticeEvent() {
        _noticeEvent.value = null
    }

    private fun restoreFromStoreSynchronously() {
        val stored = store.load()
        if (stored == null) {
            runCatching { keyProvider.purgeForeignKeyIfPresent() }
            return
        }
        val nowMs = clockMs()
        val fp = runCatching { keyProvider.getDeviceFingerprintHex() }.getOrNull() ?: return
        val result = tokenVerifier.verify(
            token = stored.token,
            expectedDeviceFingerprintHex = fp,
            currentEpochMs = nowMs,
            highWaterMarkEpochMs = stored.highWaterMarkEpochMs,
        )
        when (result) {
            is DonorTokenVerifyResult.Valid -> {
                val verified = result.payload.toVerifiedState(lastSyncedAtMs = stored.lastRenewalSuccessMs)
                _state.value = verified
                if (nowMs > stored.highWaterMarkEpochMs) {
                    runCatching {
                        store.save(stored.copy(highWaterMarkEpochMs = nowMs))
                    }
                }
            }
            is DonorTokenVerifyResult.Invalid -> {
                store.clear()
                _state.value = DonorEntitlementState.Unverified
            }
        }
    }

    suspend fun requestOtp(
        rawEmail: String,
        appLanguage: Wenku8API.AppLanguage = Wenku8API.AppLanguage.SC,
    ): RequestOtpOutcome = withContext(ioDispatcher) {
        if (!transport.isEndpointConfigured) return@withContext RequestOtpOutcome.UnavailableStub
        val trimmed = rawEmail.trim()
        if (!BASIC_EMAIL_REGEX.matches(trimmed)) {
            return@withContext RequestOtpOutcome.InvalidEmail
        }
        val langParam = if (appLanguage == Wenku8API.AppLanguage.TC) "tc" else "sc"
        val query = buildFormQuery(
            "action" to DONOR_ACTION_NAME,
            "do" to "request_otp",
            "email" to trimmed,
            "lang" to langParam,
        )
        when (val res = transport.postSealedAction(query, isIdempotentReadOnly = false)) {
            is RelayPostResult.Success -> parseRequestOtpResponse(res.bodyBytes)
            RelayPostResult.RateLimited -> RequestOtpOutcome.RateLimited
            is RelayPostResult.UpgradeRequired -> RequestOtpOutcome.UpgradeRequired
            RelayPostResult.AuthRejected,
            is RelayPostResult.NetworkFailure,
            -> RequestOtpOutcome.NetworkError
        }
    }

    suspend fun verifyOtp(
        rawEmail: String,
        rawOtp: String,
        deviceLabel: String = "",
    ): VerifyOtpOutcome = withContext(ioDispatcher) {
        if (!transport.isEndpointConfigured) return@withContext VerifyOtpOutcome.UnavailableStub
        val canonicalEmail = rawEmail.trim().lowercase(Locale.US)
        val cleanOtp = rawOtp.trim()
        if (!BASIC_EMAIL_REGEX.matches(canonicalEmail) || !OTP_SIX_DIGITS_REGEX.matches(cleanOtp)) {
            return@withContext VerifyOtpOutcome.InvalidOtp()
        }

        val tsMs = clockMs()
        val spkiB64Url = keyProvider.getPublicKeySpkiBase64Url()
        val fpHex = keyProvider.getDeviceFingerprintHex()
        val popMessage = "activate|$canonicalEmail|$cleanOtp|$tsMs"
        val popSigB64Url = DonorCryptoCodec.base64UrlEncode(
            keyProvider.signProofOfPossessionP1363(popMessage.toByteArray(Charsets.UTF_8)),
        )

        val pairs = mutableListOf(
            "action" to DONOR_ACTION_NAME,
            "do" to "verify_otp",
            "email" to canonicalEmail,
            "otp" to cleanOtp,
            "pub_spki" to spkiB64Url,
            "pop_sig" to popSigB64Url,
            "ts_ms" to tsMs.toString(),
        )
        if (deviceLabel.isNotBlank()) {
            pairs.add("device_label" to deviceLabel.trim().take(64))
        }

        when (val res = transport.postSealedAction(buildFormQuery(*pairs.toTypedArray()), isIdempotentReadOnly = false)) {
            is RelayPostResult.Success -> {
                val body = parseJson(res.bodyBytes) ?: return@withContext VerifyOtpOutcome.NetworkError
                if (body.ok && !body.token.isNullOrBlank()) {
                    val effectiveNow = maxOf(clockMs(), body.serverTimeMs ?: 0L)
                    when (
                        val verified = tokenVerifier.verify(
                            token = body.token,
                            expectedDeviceFingerprintHex = fpHex,
                            currentEpochMs = effectiveNow,
                            highWaterMarkEpochMs = effectiveNow,
                        )
                    ) {
                        is DonorTokenVerifyResult.Valid -> {
                            store.save(
                                StoredDonorEntitlement(
                                    token = body.token,
                                    lastRenewalSuccessMs = effectiveNow,
                                    lastRenewalAttemptMs = effectiveNow,
                                    highWaterMarkEpochMs = effectiveNow,
                                ),
                            )
                            val newState = verified.payload.toVerifiedState(lastSyncedAtMs = effectiveNow)
                            _state.value = newState
                            _noticeEvent.value = null
                            VerifyOtpOutcome.Activated(
                                state = newState,
                                evictedOldestDevice = body.evictedOldestDevice,
                            )
                        }
                        is DonorTokenVerifyResult.Invalid -> VerifyOtpOutcome.DeviceProofRejected
                    }
                } else {
                    when (body.code) {
                        "OTP_INVALID" -> VerifyOtpOutcome.InvalidOtp(body.remainingAttempts)
                        "OTP_EXPIRED" -> VerifyOtpOutcome.OtpExpired
                        "OTP_ATTEMPTS_EXCEEDED" -> VerifyOtpOutcome.AttemptsExceeded
                        "ACTIVATION_VELOCITY_LIMITED" -> VerifyOtpOutcome.VelocityLimited
                        "BAD_DEVICE_PROOF", "INVALID_PARAMS" -> VerifyOtpOutcome.DeviceProofRejected
                        else -> VerifyOtpOutcome.NetworkError
                    }
                }
            }
            RelayPostResult.RateLimited -> VerifyOtpOutcome.VelocityLimited
            is RelayPostResult.UpgradeRequired -> VerifyOtpOutcome.UpgradeRequired
            RelayPostResult.AuthRejected,
            is RelayPostResult.NetworkFailure,
            -> VerifyOtpOutcome.NetworkError
        }
    }

    /**
     * Silently renews the active lease when due (default: 24h background throttle with 1h failure
     * backoff; Profile-screen entry may pass a shorter [minIntervalMs] such as 15 minutes so newly
     * added contributions appear automatically when returning to the Profile tab), or immediately
     * when `force = true`.
     */
    suspend fun renewIfDue(
        force: Boolean = false,
        minIntervalMs: Long = RENEWAL_INTERVAL_MS,
        failureBackoffMs: Long = RENEWAL_FAILURE_BACKOFF_MS,
    ): RenewLeaseOutcome {
        // Fast-path zero-I/O, zero-network exit for non-verified users.
        if (_state.value !is DonorEntitlementState.Verified) {
            return RenewLeaseOutcome.NotVerified
        }
        return withContext(ioDispatcher) {
            renewMutex.withLock {
                if (!transport.isEndpointConfigured) return@withLock RenewLeaseOutcome.UnavailableStub
                val currentVerified = _state.value as? DonorEntitlementState.Verified
                    ?: return@withLock RenewLeaseOutcome.NotVerified
                val stored = store.load() ?: run {
                    _state.value = DonorEntitlementState.Unverified
                    return@withLock RenewLeaseOutcome.NotVerified
                }

                val nowMs = clockMs()
                if (!force) {
                    val sinceSuccess = nowMs - stored.lastRenewalSuccessMs
                    val sinceAttempt = nowMs - stored.lastRenewalAttemptMs
                    if (sinceSuccess in 0 until minIntervalMs ||
                        sinceAttempt in 0 until failureBackoffMs
                    ) {
                        return@withLock RenewLeaseOutcome.SkippedNotDue
                    }
                }

                val fpHex = keyProvider.getDeviceFingerprintHex()
                val nonceHex = generateRandomHex16Bytes()
                val popMessage = "renew|${currentVerified.donorId}|$fpHex|$nowMs|$nonceHex"
                val popSigB64Url = DonorCryptoCodec.base64UrlEncode(
                    keyProvider.signProofOfPossessionP1363(popMessage.toByteArray(Charsets.UTF_8)),
                )

                val query = buildFormQuery(
                    "action" to DONOR_ACTION_NAME,
                    "do" to "renew",
                    "donor_id" to currentVerified.donorId.toString(),
                    "device_fp" to fpHex,
                    "nonce" to nonceHex,
                    "ts_ms" to nowMs.toString(),
                    "pop_sig" to popSigB64Url,
                )

                // Record attempt timestamp before returning on transient faults.
                val nextHighWater = maxOf(stored.highWaterMarkEpochMs, nowMs)
                when (val res = transport.postSealedAction(query, isIdempotentReadOnly = true)) {
                    is RelayPostResult.Success -> {
                        val body = parseJson(res.bodyBytes)
                        if (body == null) {
                            store.save(stored.copy(lastRenewalAttemptMs = nowMs, highWaterMarkEpochMs = nextHighWater))
                            return@withLock RenewLeaseOutcome.NetworkError
                        }
                        if (body.ok && !body.token.isNullOrBlank()) {
                            val effectiveNow = maxOf(nextHighWater, body.serverTimeMs ?: nowMs)
                            when (
                                val verified = tokenVerifier.verify(
                                    token = body.token,
                                    expectedDeviceFingerprintHex = fpHex,
                                    currentEpochMs = effectiveNow,
                                    highWaterMarkEpochMs = effectiveNow,
                                )
                            ) {
                                is DonorTokenVerifyResult.Valid -> {
                                    store.save(
                                        StoredDonorEntitlement(
                                            token = body.token,
                                            lastRenewalSuccessMs = effectiveNow,
                                            lastRenewalAttemptMs = effectiveNow,
                                            highWaterMarkEpochMs = effectiveNow,
                                        ),
                                    )
                                    val refreshed = verified.payload.toVerifiedState(lastSyncedAtMs = effectiveNow)
                                    _state.value = refreshed
                                    RenewLeaseOutcome.Refreshed(refreshed)
                                }
                                is DonorTokenVerifyResult.Invalid -> {
                                    store.save(stored.copy(lastRenewalAttemptMs = nowMs, highWaterMarkEpochMs = nextHighWater))
                                    RenewLeaseOutcome.NetworkError
                                }
                            }
                        } else {
                            when (body.code) {
                                "DEVICE_EVICTED" -> {
                                    store.clear()
                                    _state.value = DonorEntitlementState.Unverified
                                    _noticeEvent.value = DonorNoticeEvent.DEVICE_EVICTED
                                    RenewLeaseOutcome.DeviceEvicted
                                }
                                "ENTITLEMENT_REVOKED" -> {
                                    store.clear()
                                    _state.value = DonorEntitlementState.Unverified
                                    _noticeEvent.value = DonorNoticeEvent.ENTITLEMENT_REVOKED
                                    RenewLeaseOutcome.EntitlementRevoked
                                }
                                "DEVICE_REVOKED" -> {
                                    store.clear()
                                    _state.value = DonorEntitlementState.Unverified
                                    _noticeEvent.value = DonorNoticeEvent.ENTITLEMENT_REVOKED
                                    RenewLeaseOutcome.DeviceRevoked
                                }
                                else -> {
                                    store.save(stored.copy(lastRenewalAttemptMs = nowMs, highWaterMarkEpochMs = nextHighWater))
                                    RenewLeaseOutcome.NetworkError
                                }
                            }
                        }
                    }
                    RelayPostResult.RateLimited,
                    is RelayPostResult.UpgradeRequired,
                    RelayPostResult.AuthRejected,
                    is RelayPostResult.NetworkFailure,
                    -> {
                        store.save(stored.copy(lastRenewalAttemptMs = nowMs, highWaterMarkEpochMs = nextHighWater))
                        RenewLeaseOutcome.NetworkError
                    }
                }
            }
        }
    }

    /**
     * Releases this device's slot on the remote service (best-effort) and always clears local
     * verification state immediately.
     */
    suspend fun logoutDevice() = withContext(ioDispatcher) {
        val current = _state.value as? DonorEntitlementState.Verified
        if (current != null && transport.isEndpointConfigured) {
            runCatching {
                val nowMs = clockMs()
                val fpHex = keyProvider.getDeviceFingerprintHex()
                val nonceHex = generateRandomHex16Bytes()
                val popMessage = "logout|${current.donorId}|$fpHex|$nowMs|$nonceHex"
                val popSigB64Url = DonorCryptoCodec.base64UrlEncode(
                    keyProvider.signProofOfPossessionP1363(popMessage.toByteArray(Charsets.UTF_8)),
                )
                val query = buildFormQuery(
                    "action" to DONOR_ACTION_NAME,
                    "do" to "logout",
                    "donor_id" to current.donorId.toString(),
                    "device_fp" to fpHex,
                    "nonce" to nonceHex,
                    "ts_ms" to nowMs.toString(),
                    "pop_sig" to popSigB64Url,
                )
                transport.postSealedAction(query, isIdempotentReadOnly = false)
            }
        }
        store.clear()
        _state.value = DonorEntitlementState.Unverified
        _noticeEvent.value = null
    }

    private fun parseRequestOtpResponse(bytes: ByteArray): RequestOtpOutcome {
        val body = parseJson(bytes) ?: return RequestOtpOutcome.NetworkError
        if (body.ok) {
            return RequestOtpOutcome.Sent(body.cooldownSec ?: DEFAULT_OTP_COOLDOWN_SEC)
        }
        return when (body.code) {
            "INVALID_EMAIL" -> RequestOtpOutcome.InvalidEmail
            "OTP_COOLDOWN" -> RequestOtpOutcome.Cooldown(body.retryAfterSec ?: DEFAULT_OTP_COOLDOWN_SEC)
            "OTP_DAILY_LIMIT" -> RequestOtpOutcome.DailyLimitReached
            "RATE_LIMITED" -> RequestOtpOutcome.RateLimited
            "EMAIL_SEND_FAILED" -> RequestOtpOutcome.EmailDeliveryFailed
            else -> RequestOtpOutcome.NetworkError
        }
    }

    private fun parseJson(bytes: ByteArray): DonorApiJsonResponse? = runCatching {
        JSON.decodeFromString(DonorApiJsonResponse.serializer(), bytes.toString(Charsets.UTF_8))
    }.getOrNull()

    private fun generateRandomHex16Bytes(): String {
        val buf = ByteArray(16)
        random.nextBytes(buf)
        return DonorCryptoCodec.bytesToHex(buf)
    }

    private fun buildFormQuery(vararg pairs: Pair<String, String>): String {
        return pairs.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    private fun DonorTokenPayload.toVerifiedState(lastSyncedAtMs: Long): DonorEntitlementState.Verified {
        return DonorEntitlementState.Verified(
            donorId = donorId,
            maskedEmail = maskedEmail,
            serverCount = serverCount,
            activeDevices = activeDevices,
            maxDevices = maxDevices,
            issuedAtMs = issuedAtMs,
            expiresAtMs = expiresAtMs,
            lastSyncedAtMs = lastSyncedAtMs,
        )
    }

    companion object {
        const val DONOR_ACTION_NAME: String = "mewx_donor"
        const val DEFAULT_OTP_COOLDOWN_SEC: Int = 60
        const val RENEWAL_INTERVAL_MS: Long = 24L * 60L * 60L * 1000L
        const val RENEWAL_FAILURE_BACKOFF_MS: Long = 60L * 60L * 1000L
        const val PROFILE_ENTRY_REFRESH_INTERVAL_MS: Long = 15L * 60L * 1000L
        const val PROFILE_ENTRY_FAILURE_BACKOFF_MS: Long = 15L * 60L * 1000L

        private val BASIC_EMAIL_REGEX = Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$")
        private val OTP_SIX_DIGITS_REGEX = Regex("^\\d{6}$")
        private val JSON = Json { ignoreUnknownKeys = true }
    }
}
