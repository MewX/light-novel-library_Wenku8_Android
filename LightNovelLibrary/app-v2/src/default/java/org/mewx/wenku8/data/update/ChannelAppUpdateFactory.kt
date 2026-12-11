package org.mewx.wenku8.data.update

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import okhttp3.Call
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.remote.diagnostics.RelayRouteController
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository

/**
 * Flavor-scoped factory (`default` channel) providing [DirectAppUpdateCoordinator] wired with
 * Cloudflare-accelerated streaming APK downloads, APK signature verification, and install-permission
 * handling.
 */
object ChannelAppUpdateFactory {
    fun create(
        context: Context,
        serverNoticeAndUpdateRepository: ServerNoticeAndUpdateRepository,
        userPreferencesRepository: UserPreferencesRepository,
        applicationScope: CoroutineScope,
        directGetCallFactory: Call.Factory,
        relayRouteController: RelayRouteController,
        inAppDownloadEligibleFlow: StateFlow<Boolean>,
    ): AppUpdateCoordinator {
        val platformBridge = AndroidDirectApkVerifierAndInstaller(context.applicationContext)
        val downloader = DirectApkDownloader(
            callFactory = directGetCallFactory,
            updatesDirProvider = platformBridge::updatesDir,
        )
        return DirectAppUpdateCoordinator(
            serverNoticeAndUpdateRepository = serverNoticeAndUpdateRepository,
            userPreferencesRepository = userPreferencesRepository,
            apkDownloader = downloader,
            platformBridge = platformBridge,
            routeHelper = RelayRouteControllerDirectHelper(relayRouteController),
            inAppDownloadEligibleFlow = inAppDownloadEligibleFlow,
            coordinatorScope = applicationScope,
        )
    }
}
