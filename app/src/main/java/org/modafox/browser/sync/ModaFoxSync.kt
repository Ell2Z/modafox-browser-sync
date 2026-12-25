package org.modafox.browser.sync

import android.content.Context
import mozilla.appservices.fxaclient.FxaServer
import mozilla.components.concept.fxa.FxaService
import mozilla.components.concept.sync.DeviceConfig
import mozilla.components.concept.sync.DeviceType
import mozilla.components.concept.sync.FxAEntryPoint
import mozilla.components.service.fxa.ServerConfig
import mozilla.components.service.fxa.manager.FxaAccountManager
import mozilla.components.service.fxa.manager.SCOPE_SYNC
import mozilla.components.support.AppServicesInitializer
import mozilla.components.support.rusthttp.RustHttpConfig
import mozilla.components.lib.fetch.httpurlconnection.HttpUrlConnectionClient

/**
 * Application-scoped Firefox Account bridge.
 *
 * Sync engines deliberately remain disabled here. This first stage validates FxA authorization
 * independently; browser data stores must be migrated before enabling any engine.
 */
object ModaFoxSync {
    private const val DEVICE_NAME = "ModaFox Android"

    @Volatile
    private var manager: FxaAccountManager? = null

    fun initialize() {
        AppServicesInitializer.init(AppServicesInitializer.Config(null))
        RustHttpConfig.setClient(lazy { HttpUrlConnectionClient() })
    }

    fun accountManager(context: Context): FxaAccountManager {
        manager?.let { return it }
        return synchronized(this) {
            manager ?: FxaAccountManager(
                context.applicationContext,
                ServerConfig(
                    FxaServer.Release,
                    BuildConfigValues.clientId,
                    BuildConfigValues.redirectUri,
                ),
                DeviceConfig(
                    name = DEVICE_NAME,
                    type = DeviceType.MOBILE,
                    capabilities = emptySet(),
                    secureStateAtRest = true,
                ),
                syncConfig = null,
                applicationScopes = setOf(SCOPE_SYNC),
            ).also { manager = it }
        }
    }

    suspend fun start(context: Context): FxaAccountManager {
        val accountManager = accountManager(context)
        accountManager.start()
        return accountManager
    }

    fun isConfigured(): Boolean =
        BuildConfigValues.clientId.isNotBlank() && BuildConfigValues.redirectUri.isNotBlank()

    private object BuildConfigValues {
        val clientId: String get() = org.modafox.browser.BuildConfig.FXA_CLIENT_ID
        val redirectUri: String get() = org.modafox.browser.BuildConfig.FXA_REDIRECT_URI
    }

    enum class EntryPoint(override val entryName: String) : FxAEntryPoint {
        Settings("settings"),
    }

    const val SERVICE = FxaService.Sync.identifier
}
