package org.mewx.wenku8.data.update

import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import okhttp3.Call
import org.mewx.wenku8.data.local.preferences.UserPreferencesRepository
import org.mewx.wenku8.data.remote.diagnostics.RelayRouteController
import org.mewx.wenku8.data.repository.ServerNoticeAndUpdateRepository

/**
 * Flavor-scoped factory (`playstore` channel) providing [PlayStoreAppUpdateCoordinator].
 * Strictly ignores direct-download dependencies so Play builds remain 100% policy-compliant.
 */
object ChannelAppUpdateFactory {
    fun create(
        context: Context,
        @Suppress("UNUSED_PARAMETER")
        serverNoticeAndUpdateRepository: ServerNoticeAndUpdateRepository,
        userPreferencesRepository: UserPreferencesRepository,
        applicationScope: CoroutineScope,
        @Suppress("UNUSED_PARAMETER")
        directGetCallFactory: Call.Factory,
        @Suppress("UNUSED_PARAMETER")
        relayRouteController: RelayRouteController,
        @Suppress("UNUSED_PARAMETER")
        inAppDownloadEligibleFlow: StateFlow<Boolean>,
    ): AppUpdateCoordinator = PlayStoreAppUpdateCoordinator(
        appUpdateManager = AppUpdateManagerFactory.create(context.applicationContext),
        userPreferencesRepository = userPreferencesRepository,
        coordinatorScope = applicationScope,
    )
}
