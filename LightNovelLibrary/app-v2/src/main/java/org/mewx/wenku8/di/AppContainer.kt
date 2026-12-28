package org.mewx.wenku8.di

import android.content.Context
import android.os.Environment
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath
import org.mewx.wenku8.data.donor.AndroidDonorDeviceKeyManager
import org.mewx.wenku8.data.donor.DonorEntitlementRepository
import org.mewx.wenku8.data.donor.DonorEntitlementState
import org.mewx.wenku8.data.donor.DonorEntitlementStore
import org.mewx.wenku8.data.donor.DonorTokenVerifier
import org.mewx.wenku8.data.local.db.Wenku8Database
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.media.ImageLoadHealthMonitor
import org.mewx.wenku8.data.media.OfflineFirstWenkuImageFetcher
import org.mewx.wenku8.data.media.WenkuCanonicalUriKeyer
import org.mewx.wenku8.data.media.WenkuCoilHealthEventListener
import org.mewx.wenku8.data.media.WenkuImageRequests
import org.mewx.wenku8.data.media.WenkuImmutableImageCacheInterceptor
import org.mewx.wenku8.data.migration.LegacyMigrationCoordinator
import org.mewx.wenku8.data.migration.LegacyMigrationProgress
import org.mewx.wenku8.data.migration.LegacyV1StorageMigrator
import org.mewx.wenku8.api.Wenku8API
import org.mewx.wenku8.data.remote.api.WenkuApiClient
import org.mewx.wenku8.data.remote.api.WenkuApiResult
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsEndpointConfig
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsEndpointResolution
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsNetworkMonitor
import org.mewx.wenku8.data.remote.diagnostics.DiagnosticsRunner
import org.mewx.wenku8.data.remote.diagnostics.ManifestRepository
import org.mewx.wenku8.data.remote.diagnostics.OkHttpProbeTransport
import org.mewx.wenku8.data.remote.diagnostics.ReadOnlyApiDiagnosticCapability
import org.mewx.wenku8.data.remote.diagnostics.RelayRouteController
import org.mewx.wenku8.data.remote.diagnostics.RoutingLocalStore
import org.mewx.wenku8.data.remote.diagnostics.StalledDnsGuard
import org.mewx.wenku8.data.remote.transport.CloudflareAcceleratedCallFactory
import org.mewx.wenku8.data.remote.transport.RelayHttpTransport
import org.mewx.wenku8.data.remote.transport.WenkuTransport
import org.mewx.wenku8.data.repository.DiscoveryRepository
import org.mewx.wenku8.data.repository.NovelTocSyncRepository
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository
import org.mewx.wenku8.data.repository.UserSessionRepository
import org.mewx.wenku8.data.update.AppUpdateCoordinator
import org.mewx.wenku8.data.update.ChannelAppUpdateFactory
import org.mewx.wenku8.tts.AndroidKeystoreTtsSecretVault
import org.mewx.wenku8.tts.AndroidTtsAudioFocusController
import org.mewx.wenku8.tts.AndroidTtsForegroundServiceBridge
import org.mewx.wenku8.tts.AndroidTtsWakeLockController
import org.mewx.wenku8.tts.AndroidTtsWifiChecker
import org.mewx.wenku8.tts.ExoPlayerAudioSpeechAdapter
import org.mewx.wenku8.tts.HybridTtsSpeechEngineAdapter
import org.mewx.wenku8.tts.Media3ExoPlayerFileAudioPlayer
import org.mewx.wenku8.tts.OkHttpTtsRemoteSynthesizer
import org.mewx.wenku8.tts.RoomTtsChapterRepository
import org.mewx.wenku8.tts.SharedPreferencesTtsRemoteUsageTracker
import org.mewx.wenku8.tts.TtsAudioDiskLruCache
import org.mewx.wenku8.tts.TtsPlaybackCoordinator
import org.mewx.wenku8.tts.TtsRemoteAudioSynthesizer
import org.mewx.wenku8.tts.TtsRemoteUsageTracker
import org.mewx.wenku8.tts.TtsSecretStore
import org.mewx.wenku8.ui.diagnostics.NetworkDiagnosticsViewModel
import org.mewx.wenku8.ui.reader.AndroidTextToSpeechEngineAdapter
import org.mewx.wenku8.ui.reader.SpeechEngineAdapter
import android.os.SystemClock
import java.io.File

/**
 * Lightweight, explicit constructor-injection graph for Wenku8 `:app-v2`.
 */
class AppContainer(context: Context) {

    private val appContext: Context = context.applicationContext

    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: Wenku8Database by lazy {
        Wenku8Database.createWalDatabase(appContext)
    }

    val userPreferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository.create(appContext, applicationScope)
    }

    val adConsentManager: org.mewx.wenku8.util.AdConsentManager by lazy {
        org.mewx.wenku8.util.UmpAdConsentManager(appContext)
    }

    private val hasStartedConsentGatedAdWarmUp = java.util.concurrent.atomic.AtomicBoolean(false)

    val sharedBaseOkHttpClient: OkHttpClient by lazy {
        OkHttpProbeTransport.defaultSharedBaseOkHttpClient()
    }

    /**
     * Shared [Call.Factory] for all direct app `GET` traffic: Coil 3 covers & chapter illustrations
     * (`img.wenku8.com`, `pic.wenku8.com`, `pic.wenku8.cn`, and redirect targets like
     * `pic.777743.xyz`), Artbook high-res downloads, offline novel downloads, user avatars, and
     * notice/version checks (`wenku8.mewx.org` / `wenku8.app`).
     *
     * When `"自动优化连接"` has an active verified Cloudflare IP in [relayRouteController], requests
     * automatically ride that preferred Cloudflare Anycast IP on an isolated connection pool with
     * transparent per-host fallback to [Dns.SYSTEM] (never polluting the relay lease).
     */
    @Volatile
    private var initializedDirectGetCallFactory: CloudflareAcceleratedCallFactory? = null

    val sharedDirectGetCallFactory: CloudflareAcceleratedCallFactory by lazy {
        CloudflareAcceleratedCallFactory(
            baseOkHttpClient = sharedBaseOkHttpClient,
            edgeRouteProvider = relayRouteController,
            systemDns = Dns.SYSTEM,
            networkInterceptors = listOf(WenkuImmutableImageCacheInterceptor),
            dynamicPictureMirrorsProvider = { manifestRepository.currentDynamicPictureMirrorsOrEmpty() },
            onDirectMediaNetworkFailure = { relayRouteController.triggerRecoveryIfEnabledWithoutLease() },
        ).also { factory ->
            initializedDirectGetCallFactory = factory
        }
    }

    // =========================================================================
    // Network Diagnostics & Anti-Blocking Relay Routing Stack
    // =========================================================================
    // - `manifestRepository`: Resolves live rotated Cloudflare /24 & /48 Anycast subnets from
    //   `_network_cfg.wenku8.app` via pure-IP domestic HTTPS DoH (`223.5.5.5`, `1.12.12.12`, etc.),
    //   falling back to `routingLocalStore` cache and 24 bundled Cloudflare subnets offline.
    // - `relayRouteController`: Runs bounded diagnostics tournaments & bootstrap recovery when
    //   Default System DNS is poisoned/degraded, promoting verified Cloudflare IPs with warm HTTP/2
    //   connection pools while respecting user opt-in (`autoOptimizeConnectionEnabled`) and 24h budgets.
    // - `wenkuTransport` (`RelayHttpTransport`): Executes all Wenku8 relay POST calls over the
    //   active route with full TLS hostname verification and automatic pre-send fallback to System DNS
    //   if a pinned candidate IP ever becomes unreachable, and routes direct GETs (images, avatars,
    //   notices, version checks) through `sharedDirectGetCallFactory`.
    val stalledDnsGuard: StalledDnsGuard by lazy {
        StalledDnsGuard(maxConcurrentProbePermits = 2)
    }

    val diagnosticsNetworkMonitor: DiagnosticsNetworkMonitor by lazy {
        DiagnosticsNetworkMonitor(appContext)
    }

    val routingLocalStore: RoutingLocalStore by lazy {
        RoutingLocalStore.create(appContext, applicationScope)
    }

    val manifestRepository: ManifestRepository by lazy {
        ManifestRepository(
            localStore = routingLocalStore,
            baseOkHttpClient = sharedBaseOkHttpClient,
            dohTxtDomain = ManifestRepository.DEFAULT_DOH_TXT_CONFIG_DOMAIN,
            dohEndpoints = ManifestRepository.defaultDomesticDohEndpoints(),
            bundledCandidateSpecs = ManifestRepository.defaultVerifiedCloudflareSubnetSpecs(),
        ).also { repo ->
            // Warm any locally persisted manifest (including dynamic `pm=` picture mirrors)
            // asynchronously so cold-start image loads can pick them up immediately.
            applicationScope.launch {
                val resolved = DiagnosticsEndpointConfig.resolveFromCompiledApi()
                if (resolved is DiagnosticsEndpointResolution.Available) {
                    runCatching { repo.loadCachedOrInMemoryManifest(resolved.endpoint.relayHost) }
                }
            }
        }
    }

    val okHttpProbeTransport: OkHttpProbeTransport by lazy {
        OkHttpProbeTransport(baseOkHttpClient = sharedBaseOkHttpClient)
    }

    val diagnosticsRunner: DiagnosticsRunner by lazy {
        DiagnosticsRunner(
            probeTransport = okHttpProbeTransport,
            networkObserver = diagnosticsNetworkMonitor,
            stalledDnsGuard = stalledDnsGuard,
        )
    }

    val relayRouteController: RelayRouteController by lazy {
        RelayRouteController(
            applicationScope = applicationScope,
            endpointResolutionProvider = { DiagnosticsEndpointConfig.resolveFromCompiledApi() },
            probeTransport = okHttpProbeTransport,
            manifestRepository = manifestRepository,
            routingLocalStore = routingLocalStore,
            networkObserver = diagnosticsNetworkMonitor,
            stalledDnsGuard = stalledDnsGuard,
            allowBootstrapRecoveryOnDefaultFailure = true,
            allowAutoSelectOnEnable = true,
            onRouteBypassesShouldClear = { initializedDirectGetCallFactory?.clearHostBypasses() },
        ).also { controller ->
            applicationScope.launch {
                userPreferencesRepository.preferencesFlow
                    .map { it.autoOptimizeConnectionEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        controller.setAutoOptimizeEnabled(enabled)
                        initializedImageLoadHealthMonitor?.onRouteChangedOrAutoOptimizeToggled(enabled)
                    }
            }
        }
    }

    @Volatile
    private var initializedImageLoadHealthMonitor: ImageLoadHealthMonitor? = null

    val imageLoadHealthMonitor: ImageLoadHealthMonitor by lazy {
        ImageLoadHealthMonitor(
            isOnlineProvider = { diagnosticsNetworkMonitor.currentSnapshot().isUsableForOptimizationPrompt },
            isAutoOptimizeEnabledProvider = {
                val state = relayRouteController.uiState.value
                state !is org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState.DisabledByUser &&
                    state !is org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState.UnavailableStub
            },
            isOptimizationAvailableProvider = {
                DiagnosticsEndpointConfig.resolveFromCompiledApi() is DiagnosticsEndpointResolution.Available
            },
            isDiagnosticsRunningProvider = {
                relayRouteController.uiState.value is org.mewx.wenku8.data.remote.diagnostics.AutoRoutingModeState.ComparingConnections
            },
        ).also { monitor ->
            initializedImageLoadHealthMonitor = monitor
            applicationScope.launch {
                var previousSnapshot: org.mewx.wenku8.data.remote.diagnostics.NetworkSnapshot? = null
                diagnosticsNetworkMonitor.observeDefaultNetworkSnapshots().collect { snapshot ->
                    val prev = previousSnapshot
                    previousSnapshot = snapshot
                    if (prev != null && snapshot.hasTransitionedFrom(prev)) {
                        monitor.onNetworkTransition()
                    }
                }
            }
            applicationScope.launch {
                var lastGeneration = 0L
                relayRouteController.activeEdgeRouteGeneration.collect { generation ->
                    if (generation > lastGeneration) {
                        lastGeneration = generation
                        monitor.onRouteChangedOrAutoOptimizeToggled(enabled = true)
                    }
                }
            }
        }
    }

    /**
     * Eagerly starts observing the persisted `"自动优化连接"` preference on cold start so route
     * discovery begins immediately instead of racing lazily behind first-frame cover/API requests.
     */
    fun triggerStartupNetworkRoutingSync() {
        // Touching `relayRouteController` starts its DataStore preference & network-transition
        // collectors immediately on `applicationScope`.
        relayRouteController
    }

    private val hasTriggeredSoftUpdateHintCheck = java.util.concurrent.atomic.AtomicBoolean(false)

    val wenkuTransport: WenkuTransport by lazy {
        RelayHttpTransport(
            baseOkHttpClient = sharedBaseOkHttpClient,
            routeProvider = relayRouteController,
            directGetCallFactory = sharedDirectGetCallFactory,
            onUpgradeRequired = { minVersionCode, minVersionName ->
                appUpdateCoordinator.onServerUpgradeRequired(minVersionCode, minVersionName)
            },
            onSoftUpdateHint = { minVersionCode ->
                appUpdateCoordinator.onServerUpdateHint(minVersionCode)
                if (hasTriggeredSoftUpdateHintCheck.compareAndSet(false, true)) {
                    applicationScope.launch {
                        runCatching {
                            appUpdateCoordinator.checkForUpdate(isUserInitiated = false)
                        }
                    }
                }
            },
        )
    }

    val wenkuApiClient: WenkuApiClient by lazy {
        WenkuApiClient(transport = wenkuTransport)
    }

    val readOnlyApiDiagnosticCapability: ReadOnlyApiDiagnosticCapability by lazy {
        object : ReadOnlyApiDiagnosticCapability {
            override val isSupportedInCurrentBuild: Boolean
                get() = DiagnosticsEndpointConfig.resolveFromCompiledApi() is DiagnosticsEndpointResolution.Available &&
                    wenkuApiClient.isApiConfigured

            override suspend fun runBoundedReadOnlyApiSample(): Result<Long> {
                if (!isSupportedInCurrentBuild) {
                    return Result.failure(IllegalStateException("此版本不支持实际接口检测"))
                }
                val startMs = SystemClock.elapsedRealtime()
                return when (
                    val res = wenkuApiClient.fetchNovelListPage(
                        sortedBy = Wenku8API.NovelSortedBy.lastUpdate,
                        pageNumber = 1,
                        appLanguage = Wenku8API.AppLanguage.SC,
                    )
                ) {
                    is WenkuApiResult.Success -> Result.success((SystemClock.elapsedRealtime() - startMs).coerceAtLeast(0L))
                    WenkuApiResult.ApiNotConfigured -> Result.failure(IllegalStateException("此版本不支持实际接口检测"))
                    is WenkuApiResult.UpgradeRequired -> Result.failure(IllegalStateException("upgrade_required_426"))
                    WenkuApiResult.AuthRejected -> Result.failure(IllegalStateException("auth_rejected_403"))
                    is WenkuApiResult.NetworkError -> Result.failure(IllegalStateException(res.debugDetail ?: "network_error"))
                    is WenkuApiResult.ServerErrorCode -> Result.failure(IllegalStateException("server_code_${res.numericCode}"))
                    WenkuApiResult.EmptyResponse -> Result.failure(IllegalStateException("empty_response"))
                    is WenkuApiResult.ParseError -> Result.failure(IllegalStateException("parse_error"))
                }
            }
        }
    }

    val networkDiagnosticsViewModelFactory: NetworkDiagnosticsViewModel.Factory by lazy {
        NetworkDiagnosticsViewModel.Factory(
            endpointResolutionProvider = { DiagnosticsEndpointConfig.resolveFromCompiledApi() },
            diagnosticsRunner = diagnosticsRunner,
            relayRouteController = relayRouteController,
            networkObserver = diagnosticsNetworkMonitor,
            readOnlyApiCapability = readOnlyApiDiagnosticCapability,
        )
    }

    val discoveryRepository: DiscoveryRepository by lazy {
        DiscoveryRepository(
            database = database,
            apiClient = wenkuApiClient,
        )
    }

    val novelTocSyncRepository: NovelTocSyncRepository by lazy {
        NovelTocSyncRepository(database)
    }

    val ttsChapterRepository: RoomTtsChapterRepository by lazy {
        RoomTtsChapterRepository(
            database = database,
            catalogGateway = wenkuApiClient,
        )
    }

    /** Device-bound Android Keystore AES-GCM vault for BYOK / self-hosted TTS API keys (`#201`). */
    val ttsSecretStore: TtsSecretStore by lazy {
        AndroidKeystoreTtsSecretVault(appContext)
    }

    /** Bounded 64 MiB disk LRU cache for pre-synthesized remote TTS utterance audio (`#201`). */
    val ttsAudioDiskLruCache: TtsAudioDiskLruCache by lazy {
        TtsAudioDiskLruCache(
            cacheDir = File(appContext.cacheDir, TtsAudioDiskLruCache.CACHE_SUBDIR),
        )
    }

    /** Local monthly character usage counter per remote TTS provider (`#201` quota guardrail). */
    val ttsRemoteUsageTracker: TtsRemoteUsageTracker by lazy {
        SharedPreferencesTtsRemoteUsageTracker(appContext)
    }

    /** OkHttp remote audio synthesizer (OpenAI-compatible / Azure Speech F0 / safe Legado HTTP). */
    val ttsRemoteAudioSynthesizer: TtsRemoteAudioSynthesizer by lazy {
        OkHttpTtsRemoteSynthesizer(
            callFactory = sharedBaseOkHttpClient,
            secretStore = ttsSecretStore,
            usageTracker = ttsRemoteUsageTracker,
            isWifiConnectedProvider = { AndroidTtsWifiChecker.isWifiConnected(appContext) },
        )
    }

    /** Creates a unified local + remote [SpeechEngineAdapter] with look-ahead caching and fallback. */
    fun createTtsSpeechEngineAdapter(): SpeechEngineAdapter = HybridTtsSpeechEngineAdapter(
        localAdapter = AndroidTextToSpeechEngineAdapter(appContext),
        remoteAdapter = ExoPlayerAudioSpeechAdapter(
            synthesizer = ttsRemoteAudioSynthesizer,
            diskCache = ttsAudioDiskLruCache,
            audioPlayer = Media3ExoPlayerFileAudioPlayer(appContext),
        ),
    )

    @Volatile
    private var initializedTtsPlaybackCoordinator: TtsPlaybackCoordinator? = null

    /**
     * Process-scoped TTS playback coordinator shared across `UnifiedReaderScreen`,
     * `TtsPlaybackService` (`mediaPlayback` FGS + Media3 `MediaSession`), and `TtsSettingsSubscreen`.
     */
    val ttsPlaybackCoordinator: TtsPlaybackCoordinator by lazy {
        TtsPlaybackCoordinator(
            engineAdapter = createTtsSpeechEngineAdapter(),
            audioFocusController = AndroidTtsAudioFocusController(appContext),
            chapterLoader = ttsChapterRepository,
            wakeLockController = AndroidTtsWakeLockController(appContext),
            foregroundServiceBridge = AndroidTtsForegroundServiceBridge(appContext),
            preferencesFlow = userPreferencesRepository.preferencesFlow,
        ).also { initializedTtsPlaybackCoordinator = it }
    }

    val userSessionRepository: UserSessionRepository by lazy {
        UserSessionRepository(
            transport = wenkuTransport,
            assetRootsProvider = ::resolveLocalAssetRoots,
        )
    }

    val donorEntitlementRepository: DonorEntitlementRepository by lazy {
        DonorEntitlementRepository(
            transport = wenkuTransport,
            store = DonorEntitlementStore(appContext.filesDir),
            keyProvider = AndroidDonorDeviceKeyManager.create(appContext),
            tokenVerifier = DonorTokenVerifier.production(),
        )
    }

    /**
     * Effective ad eligibility combining UMP consent and verified supporter preference.
     * When a verified installation enables hiding ads, preloading and inline banner slots
     * stay collapsed with zero network requests.
     */
    val effectiveCanRequestAds: StateFlow<Boolean> by lazy {
        combine(
            adConsentManager.canRequestAds,
            donorEntitlementRepository.state,
            userPreferencesRepository.preferencesFlow
                .map { it.donorHideAdsEnabled }
                .distinctUntilChanged(),
        ) { consentAllows, donorState, hideAds ->
            val suppressed = (donorState is DonorEntitlementState.Verified) && hideAds
            consentAllows && !suppressed
        }.stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )
    }

    /**
     * Effective direct-channel in-app APK update eligibility: enabled ONLY when the current
     * installation holds a verified supporter lease AND the supporter keeps in-app updates on.
     * Ignored completely by the `playstore` flavor's [ChannelAppUpdateFactory].
     */
    val effectiveDirectInAppUpdateEnabled: StateFlow<Boolean> by lazy {
        combine(
            donorEntitlementRepository.state,
            userPreferencesRepository.preferencesFlow
                .map { it.donorInAppUpdateEnabled }
                .distinctUntilChanged(),
        ) { donorState, enabled ->
            (donorState is DonorEntitlementState.Verified) && enabled
        }.stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = false,
        )
    }

    val serverNoticeAndUpdateRepository: ServerNoticeAndUpdateRepository by lazy {
        ServerNoticeAndUpdateRepository(
            transport = wenkuTransport,
            assetRootsProvider = ::resolveLocalAssetRoots,
        )
    }

    val appUpdateCoordinator: AppUpdateCoordinator by lazy {
        ChannelAppUpdateFactory.create(
            context = appContext,
            serverNoticeAndUpdateRepository = serverNoticeAndUpdateRepository,
            userPreferencesRepository = userPreferencesRepository,
            applicationScope = applicationScope,
            directGetCallFactory = sharedDirectGetCallFactory,
            relayRouteController = relayRouteController,
            inAppDownloadEligibleFlow = effectiveDirectInAppUpdateEnabled,
        )
    }

    val storageAndCacheRepository: org.mewx.wenku8.data.repository.StorageAndCacheRepository by lazy {
        org.mewx.wenku8.data.repository.StorageAndCacheRepository(
            database = database,
            cacheRootProvider = { appContext.cacheDir },
            assetRootsProvider = ::resolveLocalAssetRoots,
            appContext = appContext,
            coverUrlProvider = wenkuApiClient::resolveCoverUrl,
            ttsAudioDiskLruCacheProvider = { ttsAudioDiskLruCache },
        )
    }

    val backupArchiveRepository: org.mewx.wenku8.data.repository.BackupArchiveRepository by lazy {
        org.mewx.wenku8.data.repository.BackupArchiveRepository(
            database = database,
            userPreferencesRepository = userPreferencesRepository,
            cacheRootProvider = { appContext.cacheDir },
            assetRootsProvider = ::resolveLocalAssetRoots,
            applicationScope = applicationScope,
        )
    }

    val reviewsRepository: org.mewx.wenku8.data.repository.ReviewsRepository by lazy {
        org.mewx.wenku8.data.repository.ReviewsRepository(
            database = database,
            catalogGateway = wenkuApiClient,
            userSessionRepository = userSessionRepository,
        )
    }

    val novelDownloadRepository: org.mewx.wenku8.data.download.NovelDownloadRepository by lazy {
        org.mewx.wenku8.data.download.NovelDownloadRepository(
            database = database,
            catalogGateway = wenkuApiClient,
            novelTocSyncRepository = novelTocSyncRepository,
            assetRootsProvider = ::resolveLocalAssetRoots,
            applicationScope = applicationScope,
            appContext = appContext,
            imageLoadHealthMonitor = imageLoadHealthMonitor,
        )
    }

    val bookshelfRepository: org.mewx.wenku8.data.repository.BookshelfRepository by lazy {
        org.mewx.wenku8.data.repository.BookshelfRepository(
            database = database,
            catalogGateway = wenkuApiClient,
            novelTocSyncRepository = novelTocSyncRepository,
            userSessionRepository = userSessionRepository,
            assetRootsProvider = ::resolveLocalAssetRoots,
            cacheRootProvider = { appContext.cacheDir },
            appContext = appContext,
            applicationScope = applicationScope,
            novelDownloadRepository = novelDownloadRepository,
        )
    }

    val novelDetailRepository: org.mewx.wenku8.data.repository.NovelDetailRepository by lazy {
        org.mewx.wenku8.data.repository.NovelDetailRepository(
            database = database,
            catalogGateway = wenkuApiClient,
            novelTocSyncRepository = novelTocSyncRepository,
        )
    }

    val legacyV1StorageMigrator: LegacyV1StorageMigrator by lazy {
        LegacyV1StorageMigrator(database, userPreferencesRepository)
    }

    val legacyMigrationCoordinator: LegacyMigrationCoordinator by lazy {
        LegacyMigrationCoordinator(
            appContext = appContext,
            applicationScope = applicationScope,
            migrator = legacyV1StorageMigrator,
            userPreferencesRepository = userPreferencesRepository,
            assetRootsProvider = ::resolveLocalAssetRoots,
        )
    }

    val migrationProgressFlow: StateFlow<LegacyMigrationProgress?>
        get() = legacyMigrationCoordinator.progressFlow

    /**
     * Ordered local asset roots (`filesDir` first, optional legacy `/sdcard/wenku8` second)
     * searched by [OfflineFirstWenkuImageFetcher] and [InternalFileSaveSource].
     */
    fun resolveLocalAssetRoots(): List<File> {
        val legacyExternalDir = runCatching {
            File(Environment.getExternalStorageDirectory(), "wenku8")
        }.getOrNull()
        return listOfNotNull(
            appContext.filesDir,
            legacyExternalDir?.takeIf { it.isDirectory && it.canRead() },
        )
    }

    fun buildOfflineFirstImageLoader(): ImageLoader {
        var builtLoader: ImageLoader? = null
        val loader = ImageLoader.Builder(appContext)
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(appContext, 0.25)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(
                        File(
                            appContext.cacheDir,
                            WenkuImageRequests.COIL_DISK_CACHE_DIR_NAME,
                        ).toOkioPath(),
                    )
                    .maxSizeBytes(WenkuImageRequests.COIL_DISK_CACHE_MAX_BYTES)
                    .build()
            }
            .eventListenerFactory(
                WenkuCoilHealthEventListener.Factory(
                    healthMonitor = imageLoadHealthMonitor,
                    diskCacheProvider = { builtLoader?.diskCache },
                    memoryCacheProvider = { builtLoader?.memoryCache },
                ),
            )
            .components {
                add(WenkuCanonicalUriKeyer)
                add(
                    OfflineFirstWenkuImageFetcher.Factory(
                        assetSearchRootsProvider = ::resolveLocalAssetRoots,
                        cacheRootProvider = { appContext.cacheDir },
                    ),
                )
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = { sharedDirectGetCallFactory },
                    ),
                )
            }
            .build()
        builtLoader = loader
        return loader
    }

    /**
     * Observes [effectiveCanRequestAds] continuously:
     * - Mirrors every transition into [ServerSupportBannerPreloader] so GDPR revocation or enabling
     *   the ad-free preference immediately calls `BannerAdPreloader.destroyAll()`.
     * - Warms up the Next-Gen Google Mobile Ads SDK in the background at most once, strictly after
     *   [effectiveCanRequestAds] becomes `true`.
     */
    fun triggerConsentGatedAdWarmUp() {
        if (!hasStartedConsentGatedAdWarmUp.compareAndSet(false, true)) return
        applicationScope.launch {
            var hasWarmedUpSdk = false
            effectiveCanRequestAds.collect { canRequest ->
                org.mewx.wenku8.ui.detail.ServerSupportBannerPreloader.onConsentStateChanged(canRequest)
                if (canRequest && !hasWarmedUpSdk) {
                    hasWarmedUpSdk = true
                    org.mewx.wenku8.ui.detail.ServerSupportAdInitializer.warmUpInBackground(
                        context = appContext,
                        scope = applicationScope,
                    )
                }
            }
        }
    }

    /**
     * Triggers daily (24h throttled) silent lease renewal in the background when this device holds
     * a verified offline token.
     */
    fun triggerStartupDonorLeaseRenewal() {
        if (!donorEntitlementRepository.isVerifiedNow()) return
        applicationScope.launch {
            runCatching {
                donorEntitlementRepository.renewIfDue(force = false)
            }
        }
    }

    /**
     * Restores any saved `saves/cert.wk8` session and keeps `NoticeString` synchronized with the
     * user's active Simplified/Traditional Chinese language preference in the background.
     */
    fun triggerStartupAccountAndNoticeSync() {
        applicationScope.launch {
            userSessionRepository.initializeSessionOnStartup()
        }
        applicationScope.launch {
            userPreferencesRepository.preferencesFlow
                .map { it.appLanguage }
                .distinctUntilChanged()
                .collect { appLanguage ->
                    serverNoticeAndUpdateRepository.loadAndRefreshNotice(appLanguage)
                }
        }
    }

    /**
     * Keeps Crashlytics custom keys and GA4 non-PII user properties synchronized with the user's
     * active preferences and authentication state (boolean only — never account names).
     */
    fun triggerTelemetryStateSync() {
        applicationScope.launch {
            userPreferencesRepository.preferencesFlow
                .map { prefs ->
                    val paperPresetTag = if (prefs.readerAppearanceConfig.isUsingCustomBackground) {
                        "custom_bg"
                    } else {
                        prefs.readerPaperPreset.name.lowercase()
                    }
                    listOf(
                        prefs.appLanguage.name,
                        prefs.themeMode.name.lowercase(),
                        prefs.readerPageTurnMode.name.lowercase(),
                        prefs.readerColumnMode.name.lowercase(),
                        prefs.einkModeEnabled.toString(),
                        prefs.autoOptimizeConnectionEnabled.toString(),
                        paperPresetTag,
                        prefs.readerFontSizeSp.toString(),
                        prefs.ttsBackendType.name.lowercase(),
                        prefs.ttsMediaSkipAction.name.lowercase(),
                        prefs.ttsDualVoiceEnabled.toString(),
                    )
                }
                .distinctUntilChanged()
                .collect { snapshot ->
                    val language = snapshot[0]
                    val themeMode = snapshot[1]
                    val readerMode = snapshot[2]
                    val readerColumns = snapshot[3]
                    val einkEnabled = snapshot[4].toBoolean()
                    val autoRouting = snapshot[5].toBoolean()
                    val paperPresetTag = snapshot[6]
                    val fontSizeSp = snapshot[7].toIntOrNull()
                    val ttsBackend = snapshot[8]
                    val ttsMediaSkip = snapshot[9]
                    val ttsDualVoice = snapshot[10].toBoolean()

                    org.mewx.wenku8.util.CrashReporter.setKey(
                        org.mewx.wenku8.util.CrashReporter.Keys.LANGUAGE,
                        language,
                    )
                    org.mewx.wenku8.util.CrashReporter.setKey(
                        org.mewx.wenku8.util.CrashReporter.Keys.THEME_MODE,
                        themeMode,
                    )
                    org.mewx.wenku8.util.CrashReporter.setKey(
                        org.mewx.wenku8.util.CrashReporter.Keys.READER_MODE,
                        readerMode,
                    )
                    org.mewx.wenku8.util.CrashReporter.setKey(
                        org.mewx.wenku8.util.CrashReporter.Keys.READER_COLUMNS,
                        readerColumns,
                    )
                    org.mewx.wenku8.util.CrashReporter.setKey(
                        org.mewx.wenku8.util.CrashReporter.Keys.AUTO_ROUTING,
                        autoRouting,
                    )
                    org.mewx.wenku8.util.AnalyticsTracker.syncUserPreferenceProperties(
                        appLanguage = language,
                        themeMode = themeMode,
                        readerTurnMode = readerMode,
                        readerColumnMode = readerColumns,
                        einkModeEnabled = einkEnabled,
                        distributionChannel = org.mewx.wenku8.BuildConfig.DISTRIBUTION_CHANNEL,
                        readerPaperPreset = paperPresetTag,
                        readerFontSizeSp = fontSizeSp,
                        ttsBackendType = ttsBackend,
                        ttsMediaSkipAction = ttsMediaSkip,
                        ttsDualVoiceEnabled = ttsDualVoice,
                    )
                }
        }
        applicationScope.launch {
            userSessionRepository.sessionState
                .map { it is org.mewx.wenku8.data.repository.AccountSessionState.SignedIn }
                .distinctUntilChanged()
                .collect { loggedIn ->
                    org.mewx.wenku8.util.CrashReporter.setLoggedIn(loggedIn)
                }
        }
    }

    /**
     * Runs automatic non-blocking `v1.x -> v2.x` internal-storage migration & intelligent
     * incomplete-migration detection/repair on cold start (#256).
     */
    fun triggerAutomaticInternalMigrationIfNeeded() {
        legacyMigrationCoordinator.triggerAutomaticInternalMigrationIfNeeded()
    }

    /**
     * Cancels application-scoped startup/sync coroutines during emulated/Robolectric teardown
     * (`Application.onTerminate`) so background tasks do not continue writing into the test dataDir
     * after a test completes.
     */
    fun shutdown() {
        initializedTtsPlaybackCoordinator?.shutdown()
        initializedTtsPlaybackCoordinator = null
        applicationScope.cancel()
    }
}
