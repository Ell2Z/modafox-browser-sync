package org.modafox.browser.sync

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import mozilla.appservices.fxaclient.FxaServer
import mozilla.components.browser.storage.sync.PlacesBookmarksStorage
import mozilla.components.browser.storage.sync.PlacesHistoryStorage
import mozilla.components.browser.storage.sync.RemoteTabsStorage
import mozilla.components.browser.storage.sync.Tab
import mozilla.components.browser.storage.sync.TabEntry
import mozilla.components.concept.base.crash.Breadcrumb
import mozilla.components.concept.base.crash.CrashReporting
import mozilla.components.service.fxa.FxaService
import mozilla.components.concept.sync.DeviceConfig
import mozilla.components.concept.sync.DeviceType
import mozilla.components.concept.sync.FxAEntryPoint
import mozilla.components.concept.storage.PageObservation
import mozilla.components.concept.storage.PageVisit
import mozilla.components.concept.storage.VisitType
import mozilla.components.concept.sync.PeriodicSyncConfig
import mozilla.components.concept.sync.SyncConfig
import mozilla.components.concept.sync.SyncEngine
import mozilla.components.lib.dataprotect.SecureAbove22Preferences
import mozilla.components.lib.fetch.httpurlconnection.HttpURLConnectionClient
import mozilla.components.service.fxa.FxaAuthData
import mozilla.components.service.fxa.ServerConfig
import mozilla.components.service.fxa.manager.FxaAccountManager
import mozilla.components.service.fxa.manager.SCOPE_SYNC
import mozilla.components.service.fxa.sync.GlobalSyncableStoreProvider
import mozilla.components.service.fxa.sync.SyncReason
import mozilla.components.service.sync.autofill.AutofillCreditCardsAddressesStorage
import mozilla.components.service.sync.logins.SyncableLoginsStorage
import mozilla.components.support.AppServicesInitializer
import mozilla.components.support.rusthttp.RustHttpConfig
import kotlinx.coroutines.Job

/**
 * Application-scoped Firefox Sync integration.
 *
 * The Mozilla Places, Logins and Autofill stores are the canonical sync stores for new data.
 * Existing ModaFox databases are intentionally not imported into them.
 */
object ModaFoxSync {
    const val PREF_DEVICE_NAME = "sync_device_name"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    fun applicationScope(): CoroutineScope = scope
    private val startMutex = Mutex()

    @Volatile private var appContext: Context? = null
    @Volatile private var manager: FxaAccountManager? = null
    @Volatile private var fxaServerConfig: ServerConfig? = null
    @Volatile private var history: PlacesHistoryStorage? = null
    @Volatile private var bookmarks: PlacesBookmarksStorage? = null
    @Volatile private var logins: SyncableLoginsStorage? = null
    @Volatile private var autofill: AutofillCreditCardsAddressesStorage? = null
    @Volatile private var remoteTabs: RemoteTabsStorage? = null

    private val _syncState = MutableStateFlow(SyncUiState())
    val syncState: StateFlow<SyncUiState> = _syncState.asStateFlow()

    private val noOpCrashReporter = object : CrashReporting {
        override fun submitCaughtException(throwable: Throwable): Job = Job().also { it.complete() }
        override fun recordCrashBreadcrumb(breadcrumb: Breadcrumb) = Unit
    }

    fun initialize(context: Context) {
        val app = context.applicationContext
        if (appContext != null) return
        synchronized(this) {
            if (appContext != null) return
            AppServicesInitializer.init(AppServicesInitializer.Config(null))
            RustHttpConfig.setClient(lazy { HttpURLConnectionClient() })
            configureStores(app)
            fxaServerConfig = ServerConfig(
                FxaServer.Release,
                BuildConfigValues.clientId,
                BuildConfigValues.redirectUri,
            )
            manager = createAccountManager(app)
            appContext = app
        }
        scope.launch {
            runCatching { start() }
                .onFailure { _syncState.value = _syncState.value.copy(error = it.message ?: it.javaClass.simpleName) }
        }
    }

    private fun configureStores(context: Context) {
        val securePreferences = lazy { SecureAbove22Preferences(context, "modafox_sync_keystore") }
        val historyStorage = lazy { PlacesHistoryStorage(context) }
        val bookmarksStorage = lazy { PlacesBookmarksStorage(context) }
        val passwordsStorage = lazy { SyncableLoginsStorage(context, securePreferences) }
        val autofillStorage = lazy { AutofillCreditCardsAddressesStorage(context, securePreferences) }
        val remoteTabsStorage = lazy { RemoteTabsStorage(context, noOpCrashReporter) }

        history = historyStorage.value
        bookmarks = bookmarksStorage.value
        logins = passwordsStorage.value
        autofill = autofillStorage.value
        remoteTabs = remoteTabsStorage.value

        GlobalSyncableStoreProvider.configureStore(SyncEngine.History to historyStorage)
        GlobalSyncableStoreProvider.configureStore(SyncEngine.Bookmarks to bookmarksStorage)
        GlobalSyncableStoreProvider.configureStore(
            storePair = SyncEngine.Passwords to passwordsStorage,
            keyProvider = lazy { passwordsStorage.value.crypto },
        )
        GlobalSyncableStoreProvider.configureStore(SyncEngine.Tabs to remoteTabsStorage)
        GlobalSyncableStoreProvider.configureStore(
            storePair = SyncEngine.CreditCards to autofillStorage,
            keyProvider = lazy { autofillStorage.value.crypto },
        )
        GlobalSyncableStoreProvider.configureStore(SyncEngine.Addresses to autofillStorage)
    }

    private fun createAccountManager(context: Context) = FxaAccountManager(
        context,
        requireNotNull(fxaServerConfig),
        DeviceConfig(
            name = context.getSharedPreferences("modafox_sync", Context.MODE_PRIVATE)
                .getString(PREF_DEVICE_NAME, "ModaFox Android") ?: "ModaFox Android",
            type = DeviceType.MOBILE,
            capabilities = emptySet(),
            secureStateAtRest = true,
        ),
        SyncConfig(
            supportedEngines = setOf(
                SyncEngine.History,
                SyncEngine.Bookmarks,
                SyncEngine.Passwords,
                SyncEngine.Tabs,
                SyncEngine.CreditCards,
                SyncEngine.Addresses,
            ),
            periodicSyncConfig = PeriodicSyncConfig(periodMinutes = 240, initialDelayMinutes = 5),
        ),
        applicationScopes = setOf(SCOPE_SYNC),
    )

    suspend fun start(): FxaAccountManager {
        val accountManager = requireNotNull(manager) { "ModaFox Sync has not been initialized" }
        startMutex.withLock {
            if (!_syncState.value.started) {
                accountManager.start()
                _syncState.value = _syncState.value.copy(started = true)
            }
        }
        _syncState.value = _syncState.value.copy(
            signedIn = accountManager.authenticatedAccount() != null,
            error = null,
        )
        return accountManager
    }

    fun serverConfig(): ServerConfig = requireNotNull(fxaServerConfig)

    fun accountManager(context: Context): FxaAccountManager {
        if (manager == null) initialize(context)
        return requireNotNull(manager)
    }

    suspend fun finishAuthentication(authData: FxaAuthData) {
        val accountManager = requireNotNull(manager) { "ModaFox Sync has not been initialized" }
        accountManager.finishAuthentication(authData)
        val signedIn = accountManager.authenticatedAccount() != null
        _syncState.value = _syncState.value.copy(signedIn = signedIn, error = null)
        if (signedIn) syncNow()
    }

    suspend fun syncNow() {
        val accountManager = requireNotNull(manager) { "ModaFox Sync has not been initialized" }
        if (accountManager.authenticatedAccount() == null) {
            _syncState.value = _syncState.value.copy(signedIn = false, error = "请先登录 Firefox 账户")
            return
        }
        _syncState.value = _syncState.value.copy(syncing = true, error = null)
        runCatching { accountManager.syncNow(SyncReason.User) }
            .onSuccess {
                _syncState.value = _syncState.value.copy(syncing = false, signedIn = true, lastRequestedAt = System.currentTimeMillis())
            }
            .onFailure {
                _syncState.value = _syncState.value.copy(syncing = false, error = it.message ?: it.javaClass.simpleName)
                throw it
            }
    }

    suspend fun logout() {
        requireNotNull(manager) { "ModaFox Sync has not been initialized" }.logout()
        _syncState.value = SyncUiState(started = true)
    }

    fun onAuthenticationCompleted() {
        val signedIn = manager?.authenticatedAccount() != null
        _syncState.value = _syncState.value.copy(signedIn = signedIn, error = null)
    }

    suspend fun updateDeviceName(context: Context, name: String) {
        val normalized = name.trim().take(50)
        require(normalized.isNotBlank()) { "设备名称不能为空" }
        val app = context.applicationContext
        app.getSharedPreferences("modafox_sync", Context.MODE_PRIVATE)
            .edit().putString(PREF_DEVICE_NAME, normalized).apply()

        startMutex.withLock {
            manager?.close()
            val replacement = createAccountManager(app)
            manager = replacement
            replacement.start()
            _syncState.value = _syncState.value.copy(
                started = true,
                signedIn = replacement.authenticatedAccount() != null,
                error = null,
            )
        }
    }

    fun isSignedIn(): Boolean = manager?.authenticatedAccount() != null

    fun updateLocalTabs(tabs: List<org.modafox.browser.tabs.SavedTab>) {
        val storage = remoteTabs ?: return
        val eligible = tabs.filter {
            it.profileId == "default" &&
                (it.url.startsWith("http://", true) || it.url.startsWith("https://", true))
        }
        scope.launch {
            runCatching {
                storage.store(
                    eligible.map { tab ->
                        Tab(
                            history = listOf(TabEntry(tab.title, tab.url, null)),
                            active = 0,
                            lastUsed = tab.lastActiveAt,
                            inactive = !tab.isActive,
                        )
                    },
                )
            }
        }
    }

    fun recordPageVisit(profileId: String?, url: String, title: String?) {
        // Web Profiles are isolated in ModaFox. Until per-profile account managers are implemented,
        // only the default profile is eligible for Firefox Sync; never merge another profile into it.
        if (profileId != null && profileId != "default") return
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return
        val storage = history ?: return
        scope.launch {
            runCatching {
                if (!storage.canAddUri(url)) return@runCatching
                storage.recordVisit(url, PageVisit(VisitType.LINK))
                storage.recordObservation(url, PageObservation(title = title?.takeIf { it.isNotBlank() }))
            }
        }
    }

    fun historyStorage(): PlacesHistoryStorage = requireNotNull(history)
    fun bookmarksStorage(): PlacesBookmarksStorage = requireNotNull(bookmarks)
    fun loginsStorage(): SyncableLoginsStorage = requireNotNull(logins)
    fun autofillStorage(): AutofillCreditCardsAddressesStorage = requireNotNull(autofill)
    fun remoteTabsStorage(): RemoteTabsStorage = requireNotNull(remoteTabs)

    val SERVICE = FxaService.Sync.identifier

    fun isConfigured(): Boolean =
        BuildConfigValues.clientId.isNotBlank() && BuildConfigValues.redirectUri.isNotBlank()

    private object BuildConfigValues {
        val clientId: String get() = org.modafox.browser.BuildConfig.FXA_CLIENT_ID
        val redirectUri: String get() = org.modafox.browser.BuildConfig.FXA_REDIRECT_URI
    }

    enum class EntryPoint(override val entryName: String) : FxAEntryPoint {
        Settings("settings"),
    }
}

data class SyncUiState(
    val started: Boolean = false,
    val signedIn: Boolean = false,
    val syncing: Boolean = false,
    val lastRequestedAt: Long? = null,
    val error: String? = null,
)
