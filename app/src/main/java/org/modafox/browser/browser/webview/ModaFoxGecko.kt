package org.modafox.browser.browser.webview

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoPreferenceController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.modafox.browser.util.runQuietly

object ModaFoxGecko {

    private const val EXT_ID = "modafox@modafox.org"
    private const val EXT_URI = "resource://android/assets/modafox-ext/"
    private const val BG_APP = "modafoxBg"
    const val CONTENT_APP = "modafox"
    private const val READY_TIMEOUT_MS = 8000L
    private const val MAX_PENDING_BINDINGS = 64
    private const val RUNNING_CRITICAL = 15
    private const val TRIM_MEMORY_UI_HIDDEN_LEVEL = 20
    private const val TRIM_MEMORY_BACKGROUND_LEVEL = 40
    private const val TRIM_MEMORY_MODERATE_LEVEL = 60
    private const val TRIM_DEBOUNCE_MS = 5000L
    private const val EXTENSION_RESPAWN_COOLDOWN_MS = 30000L
    private const val EXTENSION_STABLE_MS = 300000L
    private const val MAX_FOREGROUND_RESPAWNS = 4
    private const val BACKGROUND_IMAGE_TRIM_DELAY_MS = 60000L
    private const val COOKIE_OP_TIMEOUT_MS = 8000L
    private const val UNSIGNED_INSTALL_TIMEOUT_MS = 30000L
    private const val MAX_QUEUED_OBSERVATION_TABS = 16
    private const val MAX_QUEUED_OBSERVATIONS = 48
    private const val OBSERVATION_BIND_GRACE_MS = 4000L
    const val PREF_WEBSITE_ISOLATION = "website_isolation_enabled"
    const val DEFAULT_WEBSITE_ISOLATION = false
    const val PREF_DEVTOOLS = "web_inspector_enabled"
    const val PREF_REMOTE_DEBUGGING = "remote_debugging_enabled"
    private const val PREF_TELEMETRY_SYNCED_VERSION = "gecko_telemetry_synced_version"

    private lateinit var appContext: Context
    internal fun appContextOrNull(): Context? = if (::appContext.isInitialized) appContext else null
    private var runtimeRef: GeckoRuntime? = null
    val runtime: GeckoRuntime get() = runtimeRef!!

    val main = Handler(Looper.getMainLooper())
    val io: ExecutorService = idlePool(3)
    val bridgeExecutor: ExecutorService = idlePool(1)

    private fun idlePool(size: Int): ExecutorService =
        ThreadPoolExecutor(size, size, 30L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>()).apply {
            allowCoreThreadTimeOut(true)
        }

    @Volatile var isReady = false
        private set
    private val waiters = ArrayList<() -> Unit>()
    @Volatile var extension: WebExtension? = null
        private set
    private var bgPort: WebExtension.Port? = null
    @Volatile private var devToolsAgentJs: String? = null
    @Volatile private var devToolsAgentPushed = false

    private val views = Collections.synchronizedMap(WeakHashMap<GeckoSession, WeakReference<ModaFoxWebView>>())
    private val pendingNonces = ConcurrentHashMap<String, WeakReference<ModaFoxWebView>>()
    private val pendingTabs = ConcurrentHashMap<String, Pair<Int, String>>()
    private val tabByExt = ConcurrentHashMap<Int, WeakReference<ModaFoxWebView>>()
    private val queuedObservations = LinkedHashMap<Int, MutableList<JSONObject>>()
    private val storeByProfile = ConcurrentHashMap<String, String>()
    private val cookieWaiters = ConcurrentHashMap<Int, (String) -> Unit>()
    private val cookieSeq = AtomicInteger()
    private val cookieOpWaiters = ConcurrentHashMap<Int, (Any?) -> Unit>()
    private val unsignedWaiters = ConcurrentHashMap<Int, (JSONObject?) -> Unit>()
    private val unsignedQueue = ArrayList<JSONObject>()

    @Volatile var foregroundView: WeakReference<ModaFoxWebView>? = null

    @Volatile var configProvider: (() -> JSONObject)? = null
    @Volatile private var pendingActivityDelegate: GeckoRuntime.ActivityDelegate? = null

    fun setActivityDelegate(delegate: GeckoRuntime.ActivityDelegate?) {
        pendingActivityDelegate = delegate
        runtimeRef?.activityDelegate = delegate
    }

    fun clearActivityDelegate(delegate: GeckoRuntime.ActivityDelegate) {
        if (pendingActivityDelegate === delegate) pendingActivityDelegate = null
        val rt = runtimeRef
        if (rt != null && rt.activityDelegate === delegate) rt.activityDelegate = null
    }

    private class ScriptEntry(val code: String, val topOnly: Boolean)

    private data class BridgeMethodKey(val type: Class<*>, val name: String, val arity: Int)

    private val scripts = LinkedHashMap<String, ScriptEntry>()
    private val specs = ConcurrentHashMap<String, List<Pair<String, String>>>()
    private val specRefs = ConcurrentHashMap<String, WeakReference<Any>>()
    private val interfaceMethodNames = ConcurrentHashMap<Class<*>, List<String>>()
    private val bridgeMethods = ConcurrentHashMap<BridgeMethodKey, Method>()
    private var bundleSeq = 0
    private var bundleScheduled = false
    @Volatile private var runtimeJs: String? = null
    @Volatile var devToolsNetListener: ((Int, JSONObject) -> Unit)? = null
    @Volatile private var lastTrimAt = 0L
    private var extensionSpawningDisabled = false
    private var spawningDisabledInForeground = false
    private var spawningDisabledAt = 0L
    private var lastExtensionRespawnAt = 0L
    private var foregroundRespawns = 0
    private var startedActivities = 0
    private val extensionRespawn = Runnable { respawnExtensionProcess() }
    private val backgroundImageTrim = Runnable { if (startedActivities == 0) clearImageCache() }
    @Volatile private var bundleInFlight = false
    private val syncWaiters = ArrayList<() -> Unit>()

    private val kinds = mapOf(
        "ModaFoxNotificationBridge.getPermissionState" to "p"
    )

    val geckoVersion: String by lazy {
        runCatching {
            Class.forName("org.mozilla.geckoview.BuildConfig").getField("MOZ_APP_VERSION").get(null) as String
        }.getOrDefault("162.0")
    }

    fun nativeUserAgent(): String {
        val major = geckoVersion.substringBefore('.')
        return "Mozilla/5.0 (Android ${Build.VERSION.RELEASE}; Mobile; rv:$major.0) Gecko/$major.0 Firefox/$major.0"
    }

    fun genericUserAgent(): String {
        val major = geckoVersion.substringBefore('.')
        return "Mozilla/5.0 (Android 10; Mobile; rv:$major.0) Gecko/$major.0 Firefox/$major.0"
    }

    fun isGenericUserAgentEnabled(): Boolean {
        if (!::appContext.isInitialized) return true
        val context = appContext
        return runCatching {
            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("custom_user_agent", true)
        }.getOrDefault(true)
    }

    fun defaultUserAgent(): String =
        if (isGenericUserAgentEnabled()) genericUserAgent() else nativeUserAgent()

    fun init(context: Context) {
        if (runtimeRef != null) return
        appContext = context.applicationContext
        val startupPrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
        val aboutConfigEnabled = startupPrefs.getBoolean("about_config_enabled", false)
        val websiteIsolationEnabled = startupPrefs.getBoolean(PREF_WEBSITE_ISOLATION, DEFAULT_WEBSITE_ISOLATION)
        val remoteDebuggingEnabled = startupPrefs.getBoolean(PREF_REMOTE_DEBUGGING, false)
        val settings = GeckoRuntimeSettings.Builder()
            .javaScriptEnabled(true)
            .aboutConfigEnabled(aboutConfigEnabled)
            .fissionEnabled(websiteIsolationEnabled)
            .remoteDebuggingEnabled(remoteDebuggingEnabled)
            .extensionsWebAPIEnabled(true)
            .extensionsProcessEnabled(true)
            .consoleOutput(false)
            .crashHandler(org.modafox.browser.crash.GeckoCrashService::class.java)
            .build()
        runtimeRef = GeckoRuntime.create(appContext, settings).also { rt ->
            val autofillEnabled = {
                org.modafox.browser.profiles.ActiveProfile.current() ==
                    org.modafox.browser.profiles.WebProfiles.DEFAULT_ID &&
                    startupPrefs.getBoolean(
                        org.modafox.browser.browser.webview.ModaFoxAutofill.PREF_AUTOFILL_ENABLED,
                        org.modafox.browser.browser.webview.ModaFoxAutofill.DEFAULT_AUTOFILL_ENABLED,
                    )
            }
            rt.autocompleteStorageDelegate =
                mozilla.components.browser.engine.gecko.autofill.GeckoAutocompleteStorageDelegate(
                    creditCardsAddressesStorageDelegate =
                        mozilla.components.service.sync.autofill.GeckoCreditCardsAddressesStorageDelegate(
                            storage = lazy { org.modafox.browser.sync.ModaFoxSync.autofillStorage() },
                            isCreditCardAutofillEnabled = autofillEnabled,
                            isAddressAutofillEnabled = autofillEnabled,
                        ),
                    loginStorageDelegate =
                        mozilla.components.service.sync.logins.GeckoLoginStorageDelegate(
                            loginStorage = lazy { org.modafox.browser.sync.ModaFoxSync.loginsStorage() },
                            isLoginAutofillEnabled = autofillEnabled,
                        ),
                    applicationScope = org.modafox.browser.sync.ModaFoxSync.applicationScope(),
                )
            pendingActivityDelegate?.let { rt.activityDelegate = it }
            rt.webNotificationDelegate = GeckoWebNotifications
        }
        // Clear any leftover temporary fullscreen override from a prior process crash.
        runQuietly { GeckoPreferenceController.clearGeckoUserPref("full-screen-api.allow-trusted-requests-only") }
        // Enable HTMLMediaElement.audioTracks / videoTracks for multi-track media playback.
        runQuietly { GeckoPreferenceController.setGeckoPref("media.track.enabled", true, GeckoPreferenceController.PREF_BRANCH_USER) }
        videoTakeoverEnabled = org.modafox.browser.browser.video.VideoPlayerSettings.isEnabled(appContext)
        disableTelemetryIfNeeded(startupPrefs)
        setPreferredWebsiteAppearance(startupPrefs.getString("website_appearance", "browser") ?: "browser")
        applyFindColors()
        applyFontSize(appContext)
        applyForceZoom(appContext)
        applyColorFilter(appContext)
        org.modafox.browser.translation.ModaFoxTranslations.applyPrefs(appContext)
        SecureDns.apply(appContext)
        setCookiePolicy(org.modafox.browser.privacy.PrivacyPrefs.cookiePolicy(startupPrefs))
        applyTrackingProtection(appContext)
        org.modafox.browser.privacy.PrivacyGuard.onRuntimeReady(appContext)
        org.modafox.browser.extensions.ModaFoxExtensions.init(appContext, runtime)
        installExtension()
        main.postDelayed({ markReady() }, READY_TIMEOUT_MS)
        io.execute {
            runQuietly { loadRuntime() }
            runQuietly { "https://www.example.com/".toHttpUrlOrNull()?.topPrivateDomain() }
        }
        main.postDelayed({ org.modafox.browser.translation.ModaFoxTranslations.warmup(appContext) }, 600L)
    }

    private val telemetryOffBooleans = listOf(
        "datareporting.healthreport.uploadEnabled",
        "datareporting.policy.dataSubmissionEnabled",
        "datareporting.usage.uploadEnabled",
        "toolkit.telemetry.enabled",
        "toolkit.telemetry.unified",
        "toolkit.telemetry.archive.enabled",
        "toolkit.telemetry.newProfilePing.enabled",
        "toolkit.telemetry.shutdownPingSender.enabled",
        "toolkit.telemetry.updatePing.enabled",
        "toolkit.telemetry.bhrPing.enabled",
        "toolkit.telemetry.firstShutdownPing.enabled",
        "toolkit.telemetry.coverage.opt-out",
        "toolkit.coverage.opt-out",
        "browser.ping-centre.telemetry",
        "browser.discovery.enabled",
        "browser.crashReports.unsubmittedCheck.enabled",
        "browser.crashReports.unsubmittedCheck.autoSubmit2",
        "app.shield.optoutstudies.enabled",
        "app.normandy.enabled",
        "messaging-system.rsexperimentloader.enabled",
        "network.captive-portal-service.enabled",
        "network.connectivity-service.enabled"
    )

    private val telemetryOffStrings = mapOf(
        "toolkit.telemetry.server" to "data:,",
        "toolkit.telemetry.server_owner" to "",
        "toolkit.coverage.endpoint.base" to "",
        "datareporting.healthreport.about.reportUrl" to ""
    )

    private val findColorPrefs = mapOf(
        "ui.textHighlightBackground" to "#%06x".format(org.modafox.browser.browser.find.FIND_MATCH_RGB),
        "ui.textHighlightForeground" to "#000000",
        "ui.textSelectAttentionBackground" to "#%06x".format(org.modafox.browser.browser.find.FIND_CURRENT_RGB)
    )

    private fun applyFindColors() {
        findColorPrefs.forEach { (pref, value) ->
            runQuietly { GeckoPreferenceController.setGeckoPref(pref, value, GeckoPreferenceController.PREF_BRANCH_USER) }
        }
    }

    private fun disableTelemetryIfNeeded(prefs: android.content.SharedPreferences) {
        val currentVersion = org.modafox.browser.BuildConfig.VERSION_CODE
        if (prefs.getInt(PREF_TELEMETRY_SYNCED_VERSION, -1) == currentVersion) return
        disableTelemetry()
        prefs.edit().putInt(PREF_TELEMETRY_SYNCED_VERSION, currentVersion).apply()
    }

    private fun disableTelemetry() {
        telemetryOffBooleans.forEach { pref ->
            runQuietly { GeckoPreferenceController.setGeckoPref(pref, false, GeckoPreferenceController.PREF_BRANCH_USER) }
        }
        telemetryOffStrings.forEach { (pref, value) ->
            runQuietly { GeckoPreferenceController.setGeckoPref(pref, value, GeckoPreferenceController.PREF_BRANCH_USER) }
        }
    }

    fun whenReady(action: () -> Unit) {
        if (isReady) {
            action()
            return
        }
        synchronized(waiters) { waiters.add(action) }
    }

    private fun markReady() {
        if (isReady) return
        isReady = true
        val list = synchronized(waiters) { ArrayList(waiters).also { waiters.clear() } }
        list.forEach { it() }
    }

    private fun installExtension() {
        runtime.webExtensionController.ensureBuiltIn(EXT_URI, EXT_ID).accept(
            { ext ->
                if (ext != null) {
                    extension = ext
                    ext.setMessageDelegate(backgroundDelegate, BG_APP)
                    synchronized(views) { views.values.toList() }.forEach { it.get()?.attachExtension(ext) }
                }
                markReady()
            },
            { markReady() }
        )
    }

    private val backgroundDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            bgPort = port
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    (message as? JSONObject)?.let { onBackgroundPortMessage(it) }
                }

                override fun onDisconnect(port: WebExtension.Port) {
                    if (bgPort !== port) return
                    bgPort = null
                    bundleInFlight = false
                    devToolsAgentPushed = false
                    flushSyncWaiters()
                }
            })
        }

        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val msg = message as? JSONObject ?: return null
            return when (msg.optString("k")) {
                "obs" -> {
                    handleObservation(msg)
                    null
                }
                "tab" -> {
                    onTabInfo(msg.optString("n"), msg.optInt("tabId", -1), msg.optString("storeId"))
                    null
                }
                else -> null
            }
        }
    }

    private fun onBackgroundPortMessage(msg: JSONObject) {
        when (msg.optString("k")) {
            "ready" -> {
                devToolsAgentPushed = false
                pushConfig()
                pushBundle()
                flushUnsignedQueue()
                syncAllDevToolsWatches()
                org.modafox.browser.extensions.ModaFoxExtensions.onBridgeReady()
            }
            "unsignedRes" -> unsignedWaiters.remove(msg.optInt("id"))?.invoke(msg.optJSONObject("res"))
            "bundleOk" -> {
                if (msg.optInt("seq") >= synchronized(this) { bundleSeq }) {
                    bundleInFlight = false
                    flushSyncWaiters()
                }
                markReady()
            }
            "cookiesRes" -> cookieWaiters.remove(msg.optInt("id"))?.invoke(msg.optString("cookie"))
            "ckRes" -> cookieOpWaiters.remove(msg.optInt("id"))?.invoke(msg.opt("res")?.takeIf { it !== JSONObject.NULL })
            "dtNet" -> {
                val extTabId = msg.optInt("tab", -1)
                if (extTabId >= 0) devToolsNetListener?.invoke(extTabId, msg)
            }
        }
    }

    private fun postToBackground(msg: JSONObject) {
        main.post { bgPort?.postMessage(msg) }
    }

    fun registerView(view: ModaFoxWebView) {
        views[view.session] = WeakReference(view)
        org.modafox.browser.extensions.ModaFoxExtensions.onSessionCreated(view.session)
        extension?.let { view.attachExtension(it) }
    }

    fun unregisterView(view: ModaFoxWebView) {
        views.remove(view.session)
        tabByExt.entries.removeAll { it.value.get() === view || it.value.get() == null }
        pendingNonces.entries.removeAll { it.value.get() === view || it.value.get() == null }
    }

    fun setForeground(view: ModaFoxWebView) {
        if (foregroundView?.get() !== view) foregroundView = WeakReference(view)
    }

    fun clearForeground(view: ModaFoxWebView) {
        if (foregroundView?.get() === view) foregroundView = null
    }

    private fun <V : Any> ConcurrentHashMap<String, V>.capAt(limit: Int) {
        var excess = size - limit
        if (excess <= 0) return
        val iter = keys.iterator()
        while (excess > 0 && iter.hasNext()) {
            remove(iter.next())
            excess--
        }
    }

    fun trimMemory(level: Int) {
        if (runtimeRef == null) return
        if (level >= TRIM_MEMORY_UI_HIDDEN_LEVEL) {
            runtimeJs = null
        }
        when {
            level >= TRIM_MEMORY_MODERATE_LEVEL || level == RUNNING_CRITICAL -> clearImageCache()
            level >= TRIM_MEMORY_UI_HIDDEN_LEVEL -> {
                main.removeCallbacks(backgroundImageTrim)
                main.postDelayed(backgroundImageTrim, BACKGROUND_IMAGE_TRIM_DELAY_MS)
            }
        }
    }

    private fun clearImageCache() {
        val rt = runtimeRef ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTrimAt < TRIM_DEBOUNCE_MS) return
        lastTrimAt = now
        runQuietly { rt.storageController.clearData(StorageController.ClearFlags.IMAGE_CACHE) }
    }

    fun onAppForeground() {
        startedActivities++
        if (startedActivities != 1) return
        main.removeCallbacks(backgroundImageTrim)
        if (foregroundRespawns > MAX_FOREGROUND_RESPAWNS) foregroundRespawns = MAX_FOREGROUND_RESPAWNS
        scheduleExtensionRespawn()
    }

    fun onAppBackground() {
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0) main.removeCallbacks(extensionRespawn)
    }

    fun onExtensionProcessDisabled() {
        val now = android.os.SystemClock.elapsedRealtime()
        extensionSpawningDisabled = true
        spawningDisabledAt = now
        spawningDisabledInForeground = startedActivities > 0
        if (spawningDisabledInForeground) {
            if (now - lastExtensionRespawnAt > EXTENSION_STABLE_MS) foregroundRespawns = 0
            foregroundRespawns++
        }
        scheduleExtensionRespawn()
    }

    fun onExtensionProcessReset() {
        extensionSpawningDisabled = false
        foregroundRespawns = 0
        main.removeCallbacks(extensionRespawn)
    }

    private fun scheduleExtensionRespawn() {
        if (!extensionSpawningDisabled || startedActivities == 0) return
        main.removeCallbacks(extensionRespawn)
        if (!spawningDisabledInForeground) {
            main.post(extensionRespawn)
            return
        }
        if (foregroundRespawns > MAX_FOREGROUND_RESPAWNS) {
            org.modafox.browser.extensions.ModaFoxExtensions.onProcessRespawnExhausted()
            return
        }
        val backoff = EXTENSION_RESPAWN_COOLDOWN_MS shl (foregroundRespawns - 1).coerceAtLeast(0)
        val wait = spawningDisabledAt + backoff - android.os.SystemClock.elapsedRealtime()
        main.postDelayed(extensionRespawn, wait.coerceAtLeast(0L))
    }

    private fun respawnExtensionProcess() {
        if (!extensionSpawningDisabled || startedActivities == 0 || runtimeRef == null) return
        extensionSpawningDisabled = false
        lastExtensionRespawnAt = android.os.SystemClock.elapsedRealtime()
        runQuietly { runtime.webExtensionController.enableExtensionProcessSpawning() }
    }

    fun noteNonce(nonce: String, view: ModaFoxWebView) {
        val tab = pendingTabs.remove(nonce)
        if (tab != null) {
            bindTab(tab.first, tab.second, view)
        } else {
            pendingNonces[nonce] = WeakReference(view)
            pendingNonces.capAt(MAX_PENDING_BINDINGS)
        }
    }

    private fun onTabInfo(nonce: String, tabId: Int, storeId: String) {
        val view = pendingNonces.remove(nonce)?.get()
        if (view != null) {
            bindTab(tabId, storeId, view)
        } else {
            pendingTabs[nonce] = tabId to storeId
            pendingTabs.capAt(MAX_PENDING_BINDINGS)
        }
    }

    private fun bindTab(tabId: Int, storeId: String, view: ModaFoxWebView) {
        if (tabId >= 0) {
            view.onExtTabBound(tabId)
            val queued = synchronized(queuedObservations) {
                tabByExt[tabId] = WeakReference(view)
                queuedObservations.remove(tabId)
            }
            queued?.forEach { handleObservation(it) }
        }
        if (storeId.isNotEmpty()) {
            view.cookieStoreId = storeId
            storeByProfile[view.profileId ?: ""] = storeId
        }
    }

    private fun viewForPage(pageUrl: String): ModaFoxWebView? {
        if (pageUrl.isEmpty()) return null
        val matches = synchronized(views) {
            views.values.mapNotNull { ref -> ref.get()?.takeIf { it.url == pageUrl || it.rawUrl == pageUrl } }
        }
        val foreground = foregroundView?.get()
        return matches.firstOrNull { it === foreground } ?: matches.singleOrNull()
    }

    private fun siteOf(url: String?): String? =
        url?.toHttpUrlOrNull()?.let { it.topPrivateDomain() ?: it.host }

    private fun viewForSite(pageUrl: String): ModaFoxWebView? {
        viewForPage(pageUrl)?.let { return it }
        val site = siteOf(pageUrl) ?: return null
        return foregroundView?.get()?.takeIf { siteOf(it.url) == site }
    }

    private fun resolveObservation(msg: JSONObject): ModaFoxWebView? {
        val tabId = msg.optInt("tab", -1)
        if (tabId < 0) return viewForSite(msg.optString("page"))
        synchronized(queuedObservations) {
            tabByExt[tabId]?.get()?.let { return it }
            val queue = queuedObservations[tabId]
            if (queue != null) {
                if (queue.size < MAX_QUEUED_OBSERVATIONS) queue.add(msg)
                return null
            }
            if (queuedObservations.size >= MAX_QUEUED_OBSERVATION_TABS) {
                queuedObservations.remove(queuedObservations.keys.first())
            }
            queuedObservations[tabId] = mutableListOf(msg)
        }
        main.postDelayed({ releaseQueuedObservations(tabId) }, OBSERVATION_BIND_GRACE_MS)
        return null
    }

    private fun releaseQueuedObservations(tabId: Int) {
        val queued = synchronized(queuedObservations) { queuedObservations.remove(tabId) } ?: return
        io.execute {
            queued.forEach { msg ->
                runQuietly {
                    val view = tabByExt[tabId]?.get() ?: viewForPage(msg.optString("page"))
                    if (view != null) deliverObservation(view, msg)
                }
            }
        }
    }

    private fun deliverObservation(view: ModaFoxWebView, msg: JSONObject) {
        val client = view.webViewClient ?: return
        val headers = LinkedHashMap<String, String>()
        msg.optJSONObject("h")?.let { h -> h.keys().forEach { k -> headers[k] = h.optString(k) } }
        val request = ModaFoxRequest.fromExtension(
            msg.optString("u"),
            msg.optString("mt", "GET"),
            msg.optString("t", "other"),
            headers,
            msg.optString("ct").takeIf { it.isNotBlank() }
        )
        val page = msg.optString("page").takeIf { it.isNotEmpty() && msg.optInt("tab", -1) >= 0 }
        client.onMediaObserved(request, page)
    }

    private fun handleObservation(msg: JSONObject) {
        io.execute {
            runQuietly { resolveObservation(msg)?.let { deliverObservation(it, msg) } }
        }
    }

    fun pushConfig() {
        val cfg = runCatching { configProvider?.invoke() }.getOrNull() ?: return
        postToBackground(JSONObject().put("k", "cfg").put("cfg", cfg))
    }

    fun setScript(id: String, code: String?, topOnly: Boolean = false) {
        val changed = synchronized(scripts) {
            if (code == null) scripts.remove(id) != null
            else {
                val prev = scripts[id]
                scripts[id] = ScriptEntry(code, topOnly)
                prev == null || prev.code != code || prev.topOnly != topOnly
            }
        }
        if (changed) scheduleBundle()
    }

    fun scriptCode(id: String): String? = synchronized(scripts) { scripts[id]?.code }

    @Volatile private var videoTakeoverEnabled = true

    fun isVideoTakeoverEnabled(): Boolean = videoTakeoverEnabled

    fun setVideoTakeoverEnabled(enabled: Boolean) {
        if (videoTakeoverEnabled == enabled) return
        videoTakeoverEnabled = enabled
        scheduleBundle()
    }

    fun interfaceSpecJson(name: String): JSONObject? {
        val methods = specs[name] ?: return null
        val arr = JSONArray()
        for ((m, kind) in methods) {
            arr.put(JSONObject().put("n", m).put("k", kind))
        }
        return JSONObject().put("n", name).put("m", arr)
    }

    fun registerInterface(name: String, obj: Any) {
        val names = interfaceMethodNames.getOrPut(obj.javaClass) {
            obj.javaClass.methods.filter { it.isAnnotationPresent(JavascriptInterface::class.java) }.map { it.name }.distinct()
        }
        val list = names.map { it to (kinds["$name.$it"] ?: "v") }
        val changed = specs.put(name, list) != list
        specRefs[name] = WeakReference(obj)
        if (changed) scheduleBundle()
    }

    fun bridgeMethod(type: Class<*>, name: String, arity: Int): Method? {
        val key = BridgeMethodKey(type, name, arity)
        bridgeMethods[key]?.let { return it }
        val method = type.methods.firstOrNull {
            it.name == name && it.parameterTypes.size == arity && it.isAnnotationPresent(JavascriptInterface::class.java)
        } ?: return null
        method.isAccessible = true
        bridgeMethods[key] = method
        return method
    }

    fun syncThen(action: () -> Unit) {
        val pending = synchronized(this) { bundleScheduled } || bundleInFlight
        if (!pending) {
            main.postDelayed({ action() }, 120)
            return
        }
        val fired = java.util.concurrent.atomic.AtomicBoolean(false)
        val run: () -> Unit = { if (fired.compareAndSet(false, true)) action() }
        synchronized(syncWaiters) { syncWaiters.add(run) }
        main.postDelayed({ run() }, 1500)
    }

    private fun flushSyncWaiters() {
        val list = synchronized(syncWaiters) { ArrayList(syncWaiters).also { syncWaiters.clear() } }
        list.forEach { task -> main.post { task() } }
    }

    fun scheduleBundle() {
        synchronized(this) {
            if (bundleScheduled) return
            bundleScheduled = true
        }
        main.postDelayed({
            synchronized(this) { bundleScheduled = false }
            pushBundle()
        }, 150)
    }

    private fun pushBundle() {
        if (bgPort == null) return
        io.execute {
            val code = runCatching { buildBundle() }.getOrNull() ?: return@execute
            val seq = synchronized(this) { ++bundleSeq }
            bundleInFlight = true
            postToBackground(JSONObject().put("k", "bundle").put("seq", seq).put("code", code))
        }
    }

    private fun loadRuntime(): String =
        runtimeJs ?: (
            appContext.assets.open("JavaScript/modafox_runtime.js").bufferedReader().use { it.readText() } + "\n" +
                appContext.assets.open("JavaScript/readability.js").bufferedReader().use { it.readText() } + "\n" +
                appContext.assets.open("JavaScript/media_scanner.js").bufferedReader().use { it.readText() } + "\n" +
                appContext.assets.open("JavaScript/image_hit_test.js").bufferedReader().use { it.readText() } + "\n" +
                appContext.assets.open("JavaScript/video_takeover.js").bufferedReader().use { it.readText() }
            ).also { runtimeJs = it }

    private fun loadDevToolsAgent(): String =
        devToolsAgentJs ?: appContext.assets.open("JavaScript/devtools_agent.js")
            .bufferedReader()
            .use { it.readText() }
            .also { devToolsAgentJs = it }

    fun injectDevToolsAgent(extTabId: Int) {
        if (extTabId < 0 || bgPort == null) return
        if (devToolsAgentPushed) {
            postToBackground(JSONObject().put("k", "dtInject").put("tabId", extTabId))
            return
        }
        io.execute {
            val code = runCatching { loadDevToolsAgent() }.getOrNull() ?: return@execute
            main.post {
                val port = bgPort ?: return@post
                val msg = JSONObject().put("k", "dtInject").put("tabId", extTabId)
                if (!devToolsAgentPushed) {
                    msg.put("code", code)
                    devToolsAgentPushed = true
                }
                port.postMessage(msg)
            }
        }
    }

    fun setDevToolsWatch(extTabId: Int, enabled: Boolean, disableCache: Boolean) {
        if (extTabId < 0) return
        postToBackground(
            JSONObject()
                .put("k", "dtWatch")
                .put("tabId", extTabId)
                .put("on", enabled)
                .put("noCache", disableCache)
        )
    }

    fun updateDevToolsCache(extTabId: Int, disableCache: Boolean) {
        if (extTabId < 0) return
        postToBackground(
            JSONObject()
                .put("k", "dtCache")
                .put("tabId", extTabId)
                .put("noCache", disableCache)
        )
    }

    private fun syncAllDevToolsWatches() {
        val active = synchronized(views) { views.values.mapNotNull { it.get() } }
        active.forEach { it.resyncDevToolsWatch() }
    }

    fun viewForExtTab(extTabId: Int): ModaFoxWebView? = tabByExt[extTabId]?.get()

    private fun buildBundle(): String {
        val cfg = JSONObject()
        val ifaces = JSONArray()
        val snap = JSONObject()
        for ((name, methods) in specs) {
            val spec = JSONObject().put("n", name)
            val arr = JSONArray()
            for ((m, kind) in methods) {
                arr.put(JSONObject().put("n", m).put("k", kind))
                if (kind == "c") {
                    val instance = specRefs[name]?.get()
                    val value = runCatching {
                        instance?.javaClass?.getMethod(m)?.also { it.isAccessible = true }?.invoke(instance)
                    }.getOrNull()
                    snap.put("$name.$m", value ?: true)
                }
            }
            ifaces.put(spec.put("m", arr))
        }
        cfg.put("ifaces", ifaces)
        cfg.put("snap", snap)

        cfg.put("perm", JSONObject())
        cfg.put("credMan", ModaFoxAutofill.isPlatformPasskeyAvailable(appContext))
        cfg.put("vt", videoTakeoverEnabled)
        colorFilter?.let { cfg.put("cfx", JSONObject(it.toString())) }

        val list = JSONArray()
        synchronized(scripts) {
            scripts.forEach { (_, e) -> list.put(JSONObject().put("c", e.code).put("top", e.topOnly)) }
        }
        cfg.put("scripts", list)

        val json = cfg.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
        return "(function(){var CFG=$json;\n${loadRuntime()}\n})();"
    }

    fun cookiesAsync(url: String, storeId: String?, callback: (String) -> Unit) {
        val id = cookieSeq.incrementAndGet()
        cookieWaiters[id] = callback
        val msg = JSONObject().put("k", "cookies").put("id", id).put("url", url)
        if (!storeId.isNullOrEmpty()) msg.put("storeId", storeId)
        postToBackground(msg)
        main.postDelayed({ cookieWaiters.remove(id)?.invoke("") }, 3000)
    }

    fun cookieOpAsync(op: String, url: String, storeId: String?, payload: JSONObject?, callback: (Any?) -> Unit) {
        val id = cookieSeq.incrementAndGet()
        cookieOpWaiters[id] = callback
        val msg = JSONObject().put("k", "ck").put("id", id).put("op", op).put("url", url)
        if (!storeId.isNullOrEmpty()) msg.put("storeId", storeId)
        payload?.keys()?.forEach { key -> msg.put(key, payload.get(key)) }
        postToBackground(msg)
        main.postDelayed({ cookieOpWaiters.remove(id)?.invoke(null) }, COOKIE_OP_TIMEOUT_MS)
    }

    fun allowScriptedFullscreen(action: () -> Unit) {
        val pref = "full-screen-api.allow-trusted-requests-only"
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        val run = { if (done.compareAndSet(false, true)) action() }
        main.removeCallbacks(restoreFullscreenGate)
        runCatching {
            GeckoPreferenceController.setGeckoPref(pref, false, GeckoPreferenceController.PREF_BRANCH_USER)
                .accept({ main.post(run) }, { main.post(run) })
        }.onFailure { main.post(run) }
        main.postDelayed(run, 600)
        main.postDelayed(restoreFullscreenGate, 2000)
    }

    private val restoreFullscreenGate = Runnable {
        runQuietly { GeckoPreferenceController.clearGeckoUserPref("full-screen-api.allow-trusted-requests-only") }
    }

    fun installUnsignedAsync(path: String, callback: (JSONObject?) -> Unit) {
        main.post {
            val id = cookieSeq.incrementAndGet()
            unsignedWaiters[id] = callback
            val msg = JSONObject().put("k", "unsigned").put("id", id).put("path", path)
            val port = bgPort
            if (port != null) port.postMessage(msg) else unsignedQueue.add(msg)
            main.postDelayed({
                unsignedQueue.remove(msg)
                unsignedWaiters.remove(id)?.invoke(null)
            }, UNSIGNED_INSTALL_TIMEOUT_MS)
        }
    }

    private fun flushUnsignedQueue() {
        val port = bgPort ?: return
        val pending = ArrayList(unsignedQueue)
        unsignedQueue.clear()
        pending.forEach { port.postMessage(it) }
    }

    fun cookieStoreFor(profileId: String?): String? = storeByProfile[profileId ?: ""]

    fun cookiesBlocking(url: String, profileId: String? = null): String {
        if (Looper.myLooper() == Looper.getMainLooper()) return ""
        val latch = CountDownLatch(1)
        var out = ""
        cookiesAsync(url, cookieStoreFor(profileId)) {
            out = it
            latch.countDown()
        }
        latch.await(3500, TimeUnit.MILLISECONDS)
        return out
    }

    fun isRuntimeReady(): Boolean = runtimeRef != null

    fun clearData(flags: Long, onDone: () -> Unit) {
        val started = runCatching {
            runtime.storageController.clearData(flags).accept({ onDone() }, { onDone() })
        }
        if (started.isFailure) onDone()
    }

    fun clearDataFromBaseDomain(baseDomain: String, flags: Long, onDone: () -> Unit) {
        val started = runCatching {
            runtime.storageController.clearDataFromBaseDomain(baseDomain, flags).accept({ onDone() }, { onDone() })
        }
        if (started.isFailure) onDone()
    }

    fun clearCache() {
        runtime.storageController.clearData(StorageController.ClearFlags.ALL_CACHES)
    }

    fun clearContextData(contextId: String) {
        runtime.storageController.clearDataForSessionContext(contextId)
    }

    fun setCookiePolicy(policy: String) {
        val behavior = when (policy) {
            org.modafox.browser.privacy.PrivacyPrefs.COOKIE_POLICY_ALLOW_ALL -> ContentBlocking.CookieBehavior.ACCEPT_ALL
            org.modafox.browser.privacy.PrivacyPrefs.COOKIE_POLICY_BLOCK_THIRD_PARTY -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
            else -> ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
        }
        val privateBehavior = if (behavior == ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY) {
            ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY
        } else {
            ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
        }
        runQuietly {
            runtime.settings.contentBlocking
                .setCookieBehavior(behavior)
                .setCookieBehaviorPrivateMode(privateBehavior)
        }
    }

    @Volatile
    var trackingProtectionLevel: String = org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_ETP_LEVEL
        private set

    val isTrackingProtectionEnabled: Boolean
        get() = trackingProtectionLevel != org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_OFF

    fun blocksTrackingContent(isPrivate: Boolean): Boolean = when (trackingProtectionLevel) {
        org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STRICT -> true
        org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STANDARD -> isPrivate
        else -> false
    }

    fun applyTrackingProtection(context: Context) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val level = org.modafox.browser.privacy.PrivacyPrefs.etpLevel(prefs)
        val fingerprinting = prefs.getBoolean(
            org.modafox.browser.privacy.PrivacyPrefs.FINGERPRINTING_PROTECTION,
            org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_FINGERPRINTING_PROTECTION
        )
        trackingProtectionLevel = level
        val categories = when (level) {
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STRICT -> ContentBlocking.AntiTracking.STRICT
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STANDARD ->
                ContentBlocking.AntiTracking.DEFAULT or ContentBlocking.AntiTracking.CRYPTOMINING or ContentBlocking.AntiTracking.STP
            else -> ContentBlocking.AntiTracking.NONE
        }
        val antiTracking = if (fingerprinting) {
            categories or ContentBlocking.AntiTracking.FINGERPRINTING
        } else {
            categories and ContentBlocking.AntiTracking.FINGERPRINTING.inv()
        }
        val etpLevel = when (level) {
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STRICT -> ContentBlocking.EtpLevel.STRICT
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STANDARD -> ContentBlocking.EtpLevel.DEFAULT
            else -> ContentBlocking.EtpLevel.NONE
        }
        val category = when (level) {
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STRICT -> ContentBlocking.EtpCategory.STRICT
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STANDARD -> ContentBlocking.EtpCategory.STANDARD
            else -> ContentBlocking.EtpCategory.CUSTOM
        }
        runQuietly {
            runtime.settings.contentBlocking
                .setEnhancedTrackingProtectionLevel(etpLevel)
                .setEnhancedTrackingProtectionCategory(category)
                .setAntiTracking(antiTracking)
                .setStrictSocialTrackingProtection(level == org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_STRICT)
                .setEmailTrackerBlockingPrivateBrowsing(level != org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL_OFF)
        }
        org.modafox.browser.privacy.PrivacyPrefs.applyGeckoPrefs(context)
    }

    fun applyFontSize(context: Context) {
        val rt = runtimeRef ?: return
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val auto = org.modafox.browser.settings.accessibility.AccessibilityPrefs.autoFontSize(prefs)
        val percent = org.modafox.browser.settings.accessibility.AccessibilityPrefs.fontSizePercent(prefs)
        runQuietly {
            rt.settings.setAutomaticFontSizeAdjustment(auto)
            if (!auto) rt.settings.setFontSizeFactor(percent / 100f)
        }
    }

    fun applyForceZoom(context: Context) {
        val rt = runtimeRef ?: return
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val enabled = org.modafox.browser.settings.accessibility.AccessibilityPrefs.forceZoom(prefs)
        runQuietly { rt.settings.setForceUserScalableEnabled(enabled) }
    }

    fun applyRemoteDebugging(context: Context) {
        val rt = runtimeRef ?: return
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val enabled = prefs.getBoolean(PREF_REMOTE_DEBUGGING, false)
        runQuietly { rt.settings.remoteDebuggingEnabled = enabled }
    }

    @Volatile
    private var colorFilter: JSONObject? = null

    fun applyColorFilter(context: Context) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
        val mode = org.modafox.browser.settings.accessibility.AccessibilityPrefs.colorFilter(prefs)
        val next = if (mode == org.modafox.browser.settings.accessibility.AccessibilityPrefs.COLOR_FILTER_OFF) null else {
            JSONObject().put("m", mode).also {
                if (mode == org.modafox.browser.settings.accessibility.AccessibilityPrefs.COLOR_FILTER_MONOCHROME) {
                    it.put("t", colorFilterTint(context, prefs))
                }
            }
        }
        if (next?.toString() == colorFilter?.toString()) return
        colorFilter = next
        scheduleBundle()
        val message = next ?: JSONObject()
        synchronized(views) { views.values.toList() }.forEach { it.get()?.applyColorFilter(message) }
    }

    private fun colorFilterTint(context: Context, prefs: android.content.SharedPreferences): JSONArray {
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val primary = runCatching {
            org.modafox.browser.ui.theme.resolveThemeChrome(
                context,
                if (org.modafox.browser.ui.theme.ThemeMode.isLight(theme)) "light" else "dark",
                prefs.getString("accent_color", "material_you") ?: "material_you",
                prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
            ).primary
        }.getOrDefault(0xFF3F6FD8.toInt())
        return JSONArray()
            .put(android.graphics.Color.red(primary) / 255.0)
            .put(android.graphics.Color.green(primary) / 255.0)
            .put(android.graphics.Color.blue(primary) / 255.0)
    }

    fun setPreferredWebsiteAppearance(appearance: String) {
        val value = when (appearance) {
            "dark" -> 0
            "light" -> 1
            else -> 2
        }
        runCatching {
            if (appearance == "browser") {
                val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
                val appTheme = prefs.getString("app_theme", "system") ?: "system"
                runtimeRef?.settings?.preferredColorScheme = when (appTheme) {
                    "light" -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                    "dark" -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
                    else -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
                }
            }
            GeckoPreferenceController.setGeckoPref(
                "layout.css.prefers-color-scheme.content-override",
                value,
                GeckoPreferenceController.PREF_BRANCH_USER
            )
        }
    }

    @Volatile
    private var lastDarkMode: Int = -1

    fun setDarkMode(mode: Int) {
        if (lastDarkMode == mode) return
        lastDarkMode = mode
        runtime.settings.preferredColorScheme = when (mode) {
            1 -> GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            2 -> GeckoRuntimeSettings.COLOR_SCHEME_DARK
            else -> GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }
    }
}
