package org.modafox.browser.extensions

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.modafox.browser.R
import org.modafox.browser.app.ModaFoxApplication
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.dialogs.ColorPickerRequest
import org.modafox.browser.browser.dialogs.DateTimePickerRequest
import org.modafox.browser.browser.dialogs.DateTimePickerType
import org.modafox.browser.browser.dialogs.HttpAuthRequest
import org.modafox.browser.browser.dialogs.JsDialogRequest
import org.modafox.browser.browser.dialogs.JsDialogType
import org.modafox.browser.browser.dialogs.SelectPickerOption
import org.modafox.browser.browser.dialogs.SelectPickerRequest
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.browser.webview.UploadCache
import org.modafox.browser.downloads.ResponseDownloads
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.Image
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtension.InstallException.ErrorCodes
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebResponse
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.modafox.browser.util.runQuietly

data class ExtensionNewTabRequest(
    val url: String?,
    val active: Boolean = true,
    val isPrivate: Boolean = false,
    val pinned: Boolean = false,
    val index: Int? = null,
    val discarded: Boolean = false,
    val openInReaderMode: Boolean = false
)

object ModaFoxExtensions {

    const val BUILT_IN_ID = "modafox@modafox.org"
    const val STORE_URL = "https://addons.mozilla.org/android/"
    private const val UNSIGNED_PREFS = "modafox_unsigned_extensions"
    private const val UNSIGNED_STATE_PREFS = "modafox_unsigned_state"
    private const val MAX_UNSIGNED_BYTES = 256L * 1024L * 1024L
    private const val MAX_PARALLEL_UPDATES = 4
    private const val TEMP_XPI_STALE_MS = 10L * 60L * 1000L
    private const val PINNED_PREF = "pinned_extensions"
    private const val BUTTON_PINNED_PREF = "extensions_button_pinned"

    private lateinit var appContext: Context
    private var controller: WebExtensionController? = null
    private var downloadDelegate: WebExtension.DownloadDelegate? = null
    private var browsingDataDelegate: WebExtension.BrowsingDataDelegate? = null
    private val main = Handler(Looper.getMainLooper())

    val extensions = mutableStateListOf<ExtensionInfo>()
    val icons = mutableStateMapOf<String, ImageBitmap>()
    val actionIcons = mutableStateMapOf<String, ImageBitmap>()

    var loaded by mutableStateOf(false)
        private set
    var pinnedIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var buttonPinned by mutableStateOf(false)
        private set
    var checkingAll by mutableStateOf(false)
        private set
    var busyIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var prompt by mutableStateOf<ExtensionPrompt?>(null)
        private set
    var popup by mutableStateOf<ExtensionPopup?>(null)
        private set
    var popupFileRequest by mutableStateOf<ExtensionFileRequest?>(null)
        private set
    var popupDialog by mutableStateOf<JsDialogRequest?>(null)
        private set
    var popupSelect by mutableStateOf<SelectPickerRequest?>(null)
        private set
    var popupColor by mutableStateOf<ColorPickerRequest?>(null)
        private set
    var popupDateTime by mutableStateOf<DateTimePickerRequest?>(null)
        private set
    var popupAuth by mutableStateOf<HttpAuthRequest?>(null)
        private set
    var popupPermission by mutableStateOf<ExtensionPopupPermissionRequest?>(null)
        private set
    var popupAndroidPermission by mutableStateOf<ExtensionAndroidPermissionRequest?>(null)
        private set
    var unsignedRequest by mutableStateOf<UnsignedInstallRequest?>(null)
        private set
    var processDisabledPrompt by mutableStateOf(false)
        private set
    val pendingUpdatePrompts = mutableStateMapOf<String, ExtensionPrompt.Update>()
    @Volatile private var backgroundUpdateActive = false
    private var backgroundCheckScheduled = false
    private var actionVersion by mutableIntStateOf(0)
    var installsInFlight by mutableIntStateOf(0)
        private set
    var installingName by mutableStateOf<String?>(null)
        private set
    val isInstallingIndicatorVisible: Boolean
        get() = prompt == null && unsignedRequest == null && (installsInFlight > 0 || installingName != null)
    private var unsignedPromptAt = 0L
    private var unsignedRestored = false

    @Volatile var tabOpener: ((ExtensionNewTabRequest) -> GeckoSession?)? = null
    @Volatile var tabCloser: ((GeckoSession) -> Boolean)? = null
    @Volatile var tabUpdater: ((GeckoSession, WebExtension.UpdateTabDetails) -> Boolean)? = null
    @Volatile var tabOpenerOwner: Any? = null

    private val promptQueue = ArrayDeque<ExtensionPrompt>()
    private val hosts = ArrayList<Any>()
    var activeHost by mutableStateOf<Any?>(null)
        private set

    private val defaultActions = HashMap<String, WebExtension.Action>()
    private val sessionActions = WeakHashMap<GeckoSession, HashMap<String, WebExtension.Action>>()
    private val defaultPageActions = HashMap<String, WebExtension.Action>()
    private val sessionPageActions = WeakHashMap<GeckoSession, HashMap<String, WebExtension.Action>>()
    private val sessionActionIcons = WeakHashMap<GeckoSession, HashMap<String, ImageBitmap>>()
    private val sessions = WeakHashMap<GeckoSession, Boolean>()
    private var activeSession: GeckoSession? = null
    private var refreshPosted = false
    private val recentToasts = HashMap<String, Long>()

    fun init(context: Context, runtime: GeckoRuntime) {
        if (controller != null) return
        appContext = context.applicationContext
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
        pinnedIds = prefs.getStringSet(PINNED_PREF, null)?.toSet().orEmpty()
        buttonPinned = prefs.getBoolean(BUTTON_PINNED_PREF, false)
        val c = runtime.webExtensionController
        controller = c
        downloadDelegate = ExtensionDownloadBridge.createDelegate(appContext, c)
        browsingDataDelegate = ExtensionBrowsingDataBridge.createDelegate(appContext)
        c.setPromptDelegate(promptDelegate)
        c.setAddonManagerDelegate(addonDelegate)
        c.setExtensionProcessDelegate(extensionProcessDelegate)
        c.setDebuggerDelegate(debuggerDelegate)
        org.modafox.browser.browser.webview.ModaFoxGecko.io.execute {
            runQuietly { ExtensionUpdateWorker.schedule(appContext) }
        }
        refresh()
    }

    fun isInitialized(): Boolean = controller != null && loaded

    fun restartExtensionProcess() {
        processDisabledPrompt = false
        org.modafox.browser.browser.webview.ModaFoxGecko.onExtensionProcessReset()
        runQuietly { controller?.enableExtensionProcessSpawning() }
        refresh()
    }

    fun keepExtensionProcessDisabled() {
        processDisabledPrompt = false
        org.modafox.browser.browser.webview.ModaFoxGecko.onExtensionProcessReset()
        runQuietly { controller?.disableExtensionProcessSpawning() }
    }

    internal fun onProcessRespawnExhausted() {
        main.post { processDisabledPrompt = true }
    }

    fun registerHost(token: Any) {
        hosts.remove(token)
        hosts.add(token)
        activeHost = token
    }

    fun unregisterHost(token: Any) {
        hosts.remove(token)
        activeHost = hosts.lastOrNull()
    }

    fun pinnedLimit(screenWidthDp: Int): Int = when {
        screenWidthDp >= 840 -> 6
        screenWidthDp >= 600 -> 4
        else -> 2
    }

    fun setPinned(id: String, pinned: Boolean, limit: Int = Int.MAX_VALUE) {
        if (pinned && id !in pinnedIds && pinnedIds.size >= limit) {
            toastOnce("pin_limit", R.string.ext_pin_limit_reached, limit)
            return
        }
        val next = if (pinned) pinnedIds + id else pinnedIds - id
        if (next == pinnedIds) return
        pinnedIds = next
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
            .edit().putStringSet(PINNED_PREF, next).apply()
    }

    fun setExtensionsButtonPinned(pinned: Boolean) {
        if (buttonPinned == pinned) return
        buttonPinned = pinned
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
            .edit().putBoolean(BUTTON_PINNED_PREF, pinned).apply()
    }

    private fun isBuiltIn(ext: WebExtension) = ext.isBuiltIn || ext.id == BUILT_IN_ID

    fun isXpiUrl(url: String?): Boolean {
        if (url == null) return false
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return false
        return url.substringBefore('#').substringBefore('?').endsWith(".xpi", true)
    }

    fun isXpiMime(mime: String?, disposition: String?, url: String?): Boolean {
        if (mime != null && mime.equals("application/x-xpinstall", true)) return true
        if (disposition != null && Regex("filename\\*?=[^;]*\\.xpi", RegexOption.IGNORE_CASE).containsMatchIn(disposition.replace("\"", ""))) return true
        return isXpiUrl(url)
    }

    fun installFromWeb(url: String): Boolean {
        if (controller == null) return false
        install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER)
        return true
    }

    fun installFromWebResponse(response: WebResponse): Boolean {
        if (controller == null) {
            runQuietly { response.body?.close() }
            return false
        }
        val body = response.body
        if (body == null) {
            install(response.uri, WebExtensionController.INSTALLATION_METHOD_MANAGER)
            return true
        }
        val appCtx = appContext
        val fallbackUri = response.uri
        installsInFlight++
        Thread {
            val staged = runCatching {
                val dir = java.io.File(appCtx.cacheDir, "extensions").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - TEMP_XPI_STALE_MS
                dir.listFiles()?.forEach { existing ->
                    if (existing.lastModified() < cutoff) existing.delete()
                }
                val file = java.io.File(dir, "web-${System.currentTimeMillis()}-${java.util.UUID.randomUUID()}.xpi")
                var total = 0L
                val ok = body.use { input ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            total += read
                            if (total > MAX_UNSIGNED_BYTES) return@use false
                            out.write(buffer, 0, read)
                        }
                        true
                    }
                }
                if (ok && total > 0L) file else {
                    file.delete()
                    null
                }
            }.getOrNull()
            main.post {
                installsInFlight = (installsInFlight - 1).coerceAtLeast(0)
                if (staged != null) {
                    install(
                        uri = Uri.fromFile(staged).toString(),
                        method = WebExtensionController.INSTALLATION_METHOD_MANAGER,
                        tempFileToClean = staged
                    )
                } else {
                    install(fallbackUri, WebExtensionController.INSTALLATION_METHOD_MANAGER)
                }
            }
        }.start()
        return true
    }

    fun refresh() {
        if (controller == null || refreshPosted) return
        refreshPosted = true
        main.postDelayed({
            refreshPosted = false
            val c = controller ?: return@postDelayed
            c.list().accept(
                { list -> applyList(list.orEmpty()) },
                { loaded = true }
            )
        }, 60)
    }

    private fun applyList(list: List<WebExtension>) {
        val visible = list.filter { !isBuiltIn(it) }
        visible.forEach { register(it) }
        val infos = visible.mapNotNull { runCatching { ExtensionInfo.from(it) }.getOrNull() }
            .sortedBy { it.name.lowercase() }
        extensions.clear()
        extensions.addAll(infos)
        val ids = infos.map { it.id }.toSet()
        icons.keys.retainAll(ids)
        actionIcons.keys.retainAll(ids)
        for (info in infos) {
            if (icons[info.id] == null) {
                loadIcon(runCatching { info.raw.metaData.icon }.getOrNull(), 144) { icons[info.id] = it }
            }
        }
        loaded = true
        if (!profileApplied) {
            profileApplied = true
            applyProfile(activeProfileId())
        }
        if (!backgroundCheckScheduled && ExtensionUpdateWorker.consumePendingCheck(appContext)) {
            backgroundCheckScheduled = true
            main.postDelayed({ checkAllUpdatesInBackground() }, 4000L)
        }
    }

    private fun loadIcon(image: Image?, size: Int, onDone: (ImageBitmap) -> Unit) {
        if (image == null) return
        runQuietly {
            image.getBitmap(size).accept(
                { bitmap -> if (bitmap != null) onDone(bitmap.asImageBitmap()) },
                { }
            )
        }
    }

    private fun register(ext: WebExtension) {
        if (isBuiltIn(ext)) return
        ext.setActionDelegate(actionDelegate)
        ext.setTabDelegate(tabDelegate)
        downloadDelegate?.let { runQuietly { ext.setDownloadDelegate(it) } }
        browsingDataDelegate?.let { runQuietly { ext.setBrowsingDataDelegate(it) } }
        val known = synchronized(sessions) { sessions.keys.toList() }
        known.forEach {
            runQuietly { it.webExtensionController.setActionDelegate(ext, sessionActionDelegate) }
            runQuietly { it.webExtensionController.setTabDelegate(ext, sessionTabDelegate) }
        }
    }

    fun onSessionCreated(session: GeckoSession) {
        synchronized(sessions) { sessions[session] = true }
        if (controller == null) return
        extensions.forEach { info ->
            runQuietly { session.webExtensionController.setActionDelegate(info.raw, sessionActionDelegate) }
            runQuietly { session.webExtensionController.setTabDelegate(info.raw, sessionTabDelegate) }
        }
    }

    fun hasRequestBlocker(isPrivate: Boolean): Boolean =
        extensions.toList().any { info ->
            info.status == ExtensionStatus.ON &&
                (!isPrivate || info.allowedInPrivate) &&
                "webRequestBlocking" in info.permissions
        }

    fun onSessionReopened(session: GeckoSession) {
        sessionActions.remove(session)
        sessionPageActions.remove(session)
        sessionActionIcons.remove(session)
        onSessionCreated(session)
        if (activeSession === session) {
            val c = controller
            if (c != null) {
                runQuietly { c.setTabActive(session, false) }
                runQuietly { c.setTabActive(session, true) }
            }
        }
        actionVersion++
    }

    fun onSessionDestroyed(session: GeckoSession) {
        synchronized(sessions) { sessions.remove(session) }
        sessionActions.remove(session)
        sessionPageActions.remove(session)
        sessionActionIcons.remove(session)
        if (activeSession !== session) return
        activeSession = null
        actionVersion++
    }

    fun reassertActiveSession() {
        val c = controller ?: return
        val session = activeSession ?: return
        if (!session.isOpen) return
        runQuietly { c.setTabActive(session, true) }
        actionVersion++
    }

    fun setActiveSession(session: GeckoSession?) {
        val c = controller ?: return
        val previous = activeSession
        if (previous === session) return
        activeSession = session
        previous?.let { if (it.isOpen) runQuietly { c.setTabActive(it, false) } }
        session?.let { if (it.isOpen) runQuietly { c.setTabActive(it, true) } }
        actionVersion++
    }

    fun activeSessionOrNull(): GeckoSession? = activeSession

    fun actionFor(id: String): WebExtension.Action? {
        val version = actionVersion
        if (version < 0) return null
        val defaultBrowser = defaultActions[id]
        val sessionBrowser = activeSession?.let { sessionActions[it]?.get(id) }
        val browserAction = when {
            defaultBrowser != null && sessionBrowser != null -> runCatching { sessionBrowser.withDefault(defaultBrowser) }.getOrDefault(sessionBrowser)
            else -> sessionBrowser ?: defaultBrowser
        }
        if (browserAction != null && browserAction.enabled != false) return browserAction

        val defaultPage = defaultPageActions[id]
        val sessionPage = activeSession?.let { sessionPageActions[it]?.get(id) }
        val pageAction = when {
            defaultPage != null && sessionPage != null -> runCatching { sessionPage.withDefault(defaultPage) }.getOrDefault(sessionPage)
            else -> sessionPage ?: defaultPage
        }
        return pageAction?.takeIf { it.enabled == true } ?: browserAction
    }

    fun actionIconFor(id: String): ImageBitmap? {
        val version = actionVersion
        if (version < 0) return null
        val sessionIcon = activeSession?.let { sessionActionIcons[it]?.get(id) }
        return sessionIcon ?: actionIcons[id] ?: icons[id]
    }

    fun clickAction(id: String) {
        val action = actionFor(id) ?: return
        if (action.enabled == false) return
        runQuietly { action.click() }
    }

    private fun toast(res: Int, vararg args: Any) {
        Toast.makeText(appContext, appContext.getString(res, *args), Toast.LENGTH_SHORT).show()
    }

    private fun toastOnce(key: String, res: Int, vararg args: Any) {
        val now = System.currentTimeMillis()
        val last = recentToasts[key]
        if (last != null && now - last < 2500) return
        recentToasts[key] = now
        toast(res, *args)
    }

    private fun setBusy(id: String, busy: Boolean) {
        busyIds = if (busy) busyIds + id else busyIds - id
    }

    fun install(
        uri: String,
        method: String? = WebExtensionController.INSTALLATION_METHOD_MANAGER,
        tempFileToClean: java.io.File? = null,
        onInstalled: ((WebExtension) -> Unit)? = null
    ): Boolean {
        val c = controller ?: return false
        installsInFlight++
        c.install(uri, method).accept(
            { ext ->
                installsInFlight = (installsInFlight - 1).coerceAtLeast(0)
                if (installsInFlight == 0) installingName = null
                tempFileToClean?.let { runQuietly { it.delete() } }
                if (ext != null) {
                    register(ext)
                    recordProfileEnabled(ext.id, ext.metaData.enabled)
                    toastOnce("installed:${ext.id}", R.string.ext_toast_installed, ext.metaData.name ?: ext.id)
                    onInstalled?.invoke(ext)
                }
                refresh()
            },
            { error ->
                installsInFlight = (installsInFlight - 1).coerceAtLeast(0)
                if (installsInFlight == 0) installingName = null
                refresh()
                if ((error as? WebExtension.InstallException)?.code == ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED) {
                    offerUnsigned(uri, tempFileToClean)
                } else {
                    tempFileToClean?.let { runQuietly { it.delete() } }
                    reportFailure(error, null)
                }
            }
        )
        return true
    }

    fun applyRestoredState(ext: WebExtension, enabled: Boolean, allowedInPrivate: Boolean) {
        val c = controller ?: return
        val supportsPrivate = !ext.metaData.incognito.equals("not_allowed", ignoreCase = true)
        val applyEnabledState: (WebExtension) -> Unit = { target ->
            if (enabled != target.metaData.enabled) {
                recordProfileEnabled(target.id, enabled)
                saveUnsignedEnabled(target.id, enabled)
                val res = if (enabled) {
                    c.enable(target, WebExtensionController.EnableSource.USER)
                } else {
                    c.disable(target, WebExtensionController.EnableSource.USER)
                }
                res.accept(
                    { updated -> updated?.let { register(it) }; refresh() },
                    { refresh() }
                )
            } else {
                refresh()
            }
        }
        if (supportsPrivate && allowedInPrivate != ext.metaData.allowedInPrivateBrowsing) {
            saveUnsignedPrivate(ext.id, allowedInPrivate)
            c.setAllowedInPrivateBrowsing(ext, allowedInPrivate).accept(
                { updated ->
                    val next = updated ?: ext
                    register(next)
                    applyEnabledState(next)
                },
                { applyEnabledState(ext) }
            )
        } else {
            applyEnabledState(ext)
        }
    }

    private data class UnsignedManifestInfo(
        val name: String,
        val version: String,
        val id: String,
        val permissions: List<String>
    )

    private fun inspectUnsignedManifest(file: java.io.File): UnsignedManifestInfo? = runCatching {
        java.util.zip.ZipFile(file).use { zip ->
            val entry = zip.getEntry("manifest.json") ?: return@runCatching null
            if (entry.size > 512 * 1024) return@runCatching null
            val raw = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { reader ->
                val buf = CharArray(512 * 1024 + 1)
                var total = 0
                while (total < buf.size) {
                    val read = reader.read(buf, total, buf.size - total)
                    if (read < 0) break
                    total += read
                }
                if (total <= 0 || total >= buf.size) return@runCatching null
                String(buf, 0, total)
            }
            val json = org.json.JSONObject(raw)
            // Hard-reject privileged WebExtension experiment / GeckoView internal manifest keys.
            if (json.has("experiment_apis")) return@runCatching null
            val bss = json.optJSONObject("browser_specific_settings")
                ?: json.optJSONObject("applications")
            val gecko = bss?.optJSONObject("gecko")
            val id = gecko?.optString("id").orEmpty().trim()
            if (id.equals(BUILT_IN_ID, ignoreCase = true)) return@runCatching null
            val perms = ArrayList<String>()
            val allRequested = ArrayList<String>()
            val blockedPerms = setOf("geckoViewAddons", "mozillaAddons", "nativeMessagingFromContent")
            fun collectArray(arr: org.json.JSONArray?, includeInSummary: Boolean) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i).trim()
                    if (p.isNotEmpty()) {
                        allRequested.add(p)
                        if (includeInSummary) perms.add(p)
                    }
                }
            }
            collectArray(json.optJSONArray("permissions"), includeInSummary = true)
            collectArray(json.optJSONArray("host_permissions"), includeInSummary = true)
            collectArray(json.optJSONArray("optional_permissions"), includeInSummary = false)
            if (allRequested.any { it in blockedPerms }) return@runCatching null
            UnsignedManifestInfo(
                name = json.optString("name").trim(),
                version = json.optString("version").trim(),
                id = id,
                permissions = perms.distinct()
            )
        }
    }.getOrNull()

    private fun offerUnsigned(uri: String, tempFileToClean: java.io.File?) {
        if (unsignedRequest != null) {
            tempFileToClean?.let { runQuietly { it.delete() } }
            return
        }
        val appCtx = appContext
        installsInFlight++
        Thread {
            val staged = runCatching { stageUnsigned(appCtx, uri, tempFileToClean) }.getOrNull()
            tempFileToClean?.let { runQuietly { it.delete() } }
            val info = staged?.let { inspectUnsignedManifest(it) }
            if (staged != null && info == null) {
                runQuietly { staged.delete() }
            }
            main.post {
                installsInFlight = (installsInFlight - 1).coerceAtLeast(0)
                if (staged == null || info == null) {
                    toast(R.string.ext_unsigned_failed)
                    return@post
                }
                if (unsignedRequest != null) {
                    runQuietly { staged.delete() }
                    return@post
                }
                unsignedPromptAt = System.currentTimeMillis()
                unsignedRequest = UnsignedInstallRequest(
                    uri = uri,
                    stagedFile = staged,
                    name = info.name,
                    version = info.version,
                    extensionId = info.id,
                    permissions = info.permissions
                )
            }
        }.start()
    }

    fun answerUnsigned(request: UnsignedInstallRequest, allow: Boolean) {
        if (unsignedRequest === request) unsignedRequest = null
        if (!allow) {
            runQuietly { request.stagedFile.delete() }
            return
        }
        installsInFlight++
        ModaFoxGecko.installUnsignedAsync(request.stagedFile.absolutePath) { res ->
            installsInFlight = (installsInFlight - 1).coerceAtLeast(0)
            onUnsignedInstalled(request.stagedFile, res)
        }
    }

    private fun unsignedDir(context: Context): java.io.File =
        java.io.File(context.filesDir, "unsigned-extensions").apply { mkdirs() }

    private fun unsignedPrefs(context: Context) =
        context.getSharedPreferences(UNSIGNED_PREFS, Context.MODE_PRIVATE)

    private fun unsignedStatePrefs(context: Context) =
        context.getSharedPreferences(UNSIGNED_STATE_PREFS, Context.MODE_PRIVATE)

    private fun isUnsignedTracked(id: String): Boolean =
        ::appContext.isInitialized && unsignedPrefs(appContext).contains(id)

    private fun saveUnsignedEnabled(id: String, enabled: Boolean) {
        if (!isUnsignedTracked(id)) return
        unsignedStatePrefs(appContext).edit().putBoolean("enabled:$id", enabled).apply()
    }

    private fun saveUnsignedPrivate(id: String, allowed: Boolean) {
        if (!isUnsignedTracked(id)) return
        unsignedStatePrefs(appContext).edit().putBoolean("private:$id", allowed).apply()
    }

    private fun clearUnsignedState(id: String) {
        if (!::appContext.isInitialized) return
        unsignedStatePrefs(appContext).edit()
            .remove("enabled:$id")
            .remove("private:$id")
            .apply()
    }

    private fun copyBounded(input: java.io.InputStream, target: java.io.File): Boolean {
        var total = 0L
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        input.use { src ->
            target.outputStream().use { out ->
                while (true) {
                    val read = src.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_UNSIGNED_BYTES) return false
                    out.write(buffer, 0, read)
                }
            }
        }
        return total > 0L
    }

    private fun stageUnsigned(context: Context, uri: String, existingFile: java.io.File? = null): java.io.File? {
        val target = java.io.File(unsignedDir(context), "${java.util.UUID.randomUUID()}.xpi")
        val parsed = Uri.parse(uri)
        val copied = runCatching {
            if (existingFile != null && existingFile.isFile) {
                return@runCatching copyBounded(existingFile.inputStream(), target)
            }
            when (parsed.scheme?.lowercase()) {
                "file" -> {
                    val src = java.io.File(parsed.path ?: return@runCatching false)
                    val cacheExtDir = java.io.File(context.cacheDir, "extensions").canonicalFile
                    val canonical = src.canonicalFile
                    val inInternalCache = canonical.path.startsWith(cacheExtDir.path + java.io.File.separator)
                    val isAllowedPublic = org.modafox.browser.browser.localfile.LocalFileViewer.resolveAllowedPublicFile(context, parsed.path) != null
                    if (!inInternalCache && !isAllowedPublic) return@runCatching false
                    copyBounded(canonical.inputStream(), target)
                }
                "content" -> {
                    if (org.modafox.browser.browser.localfile.LocalFileViewer.isBlockedExternalUri(context, parsed)) {
                        return@runCatching false
                    }
                    val input = context.contentResolver.openInputStream(parsed) ?: return@runCatching false
                    copyBounded(input, target)
                }
                "https" -> {
                    val request = okhttp3.Request.Builder().url(uri).build()
                    org.modafox.browser.downloads.ModaFoxDownloadManager.httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@runCatching false
                        val body = response.body
                        val length = body.contentLength()
                        if (length > MAX_UNSIGNED_BYTES) return@runCatching false
                        copyBounded(body.byteStream(), target)
                    }
                }
                else -> false
            }
        }.getOrDefault(false)
        val valid = copied && runCatching {
            java.util.zip.ZipFile(target).use { it.getEntry("manifest.json") != null }
        }.getOrDefault(false)
        if (!valid) {
            target.delete()
            return null
        }
        return target
    }

    private fun installedId(res: org.json.JSONObject?): String? =
        res?.takeIf { !it.has("error") }?.optString("id")?.takeIf { it.isNotBlank() }

    private fun rememberUnsigned(id: String, file: java.io.File) {
        val prefs = unsignedPrefs(appContext)
        val editor = prefs.edit()
        prefs.all.forEach { (key, value) ->
            if (key == id || value == file.name) {
                if (value != file.name) java.io.File(unsignedDir(appContext), value.toString()).delete()
                editor.remove(key)
            }
        }
        editor.putString(id, file.name).apply()
    }

    private fun onUnsignedInstalled(staged: java.io.File, res: org.json.JSONObject?) {
        val id = installedId(res)
        if (id == null) {
            staged.delete()
            toast(R.string.ext_unsigned_failed)
            refresh()
            return
        }
        rememberUnsigned(id, staged)
        saveUnsignedEnabled(id, true)
        recordProfileEnabled(id, true)
        toastOnce("installed:$id", R.string.ext_toast_installed, res?.optString("name")?.ifBlank { id } ?: id)
        refresh()
    }

    fun onBridgeReady() {
        if (unsignedRestored || !::appContext.isInitialized) return
        unsignedRestored = true
        val dir = unsignedDir(appContext)
        val entries = unsignedPrefs(appContext).all.mapNotNull { (id, value) -> (value as? String)?.let { id to it } }
        val known = entries.map { it.second }.toSet()
        dir.listFiles().orEmpty().filter { it.isFile && it.name !in known }.forEach { it.delete() }
        val valid = entries.filter { (id, name) ->
            val file = java.io.File(dir, name)
            if (!file.isFile) {
                unsignedPrefs(appContext).edit().remove(id).apply()
                clearUnsignedState(id)
                false
            } else true
        }
        if (valid.isEmpty()) return
        val remaining = AtomicInteger(valid.size)
        val restoredIds = java.util.Collections.synchronizedList(ArrayList<String>())
        valid.forEach { (id, name) ->
            val file = java.io.File(dir, name)
            ModaFoxGecko.installUnsignedAsync(file.absolutePath) { res ->
                val newId = installedId(res)
                if (newId != null) {
                    if (newId != id) rememberUnsigned(newId, file)
                    restoredIds.add(newId)
                }
                if (remaining.decrementAndGet() == 0) {
                    restoreUnsignedStates(restoredIds.toSet())
                }
            }
        }
    }

    private fun restoreUnsignedStates(restoredIds: Set<String>) {
        val c = controller ?: return
        val statePrefs = unsignedStatePrefs(appContext)
        val profileTarget = ProfileExtensions.read(appContext, activeProfileId())
        c.list().accept(
            { list ->
                val restored = list.orEmpty().filter { it.id in restoredIds }
                restored.forEach { ext ->
                    register(ext)
                    val wantPrivate = statePrefs.getBoolean("private:${ext.id}", false)
                    if (wantPrivate && !ext.metaData.allowedInPrivateBrowsing) {
                        c.setAllowedInPrivateBrowsing(ext, true).accept(
                            { updated -> updated?.let { register(it) }; refresh() },
                            { refresh() }
                        )
                    }
                    val savedEnabled = statePrefs.getBoolean("enabled:${ext.id}", true)
                    val profileAllows = profileTarget == null || ext.id in profileTarget
                    val wantEnabled = savedEnabled && profileAllows
                    if (!wantEnabled && ext.metaData.enabled) {
                        c.disable(ext, WebExtensionController.EnableSource.USER).accept(
                            { refresh() },
                            { refresh() }
                        )
                    }
                }
                refresh()
            },
            { refresh() }
        )
    }

    private fun forgetUnsigned(id: String) {
        if (!::appContext.isInitialized) return
        clearUnsignedState(id)
        val prefs = unsignedPrefs(appContext)
        val name = prefs.getString(id, null) ?: return
        runQuietly { java.io.File(unsignedDir(appContext), name).delete() }
        prefs.edit().remove(id).apply()
    }

    fun installFromFile(context: Context, source: Uri) {
        val appCtx = context.applicationContext
        if (org.modafox.browser.browser.localfile.LocalFileViewer.isBlockedExternalUri(appCtx, source)) {
            toast(R.string.ext_toast_file_failed)
            return
        }
        installsInFlight++
        Thread {
            val target = runCatching {
                val dir = java.io.File(appCtx.cacheDir, "extensions").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - TEMP_XPI_STALE_MS
                dir.listFiles()?.forEach { existing ->
                    if (existing.lastModified() < cutoff) existing.delete()
                }
                val file = java.io.File(dir, "install-${System.currentTimeMillis()}-${java.util.UUID.randomUUID()}.xpi")
                val input = appCtx.contentResolver.openInputStream(source) ?: return@runCatching null
                if (!copyBounded(input, file)) {
                    file.delete()
                    return@runCatching null
                }
                file
            }.getOrNull()
            main.post {
                installsInFlight = (installsInFlight - 1).coerceAtLeast(0)
                if (target == null) {
                    toast(R.string.ext_toast_file_failed)
                } else {
                    install(
                        uri = Uri.fromFile(target).toString(),
                        method = WebExtensionController.INSTALLATION_METHOD_FROM_FILE,
                        tempFileToClean = target
                    )
                }
            }
        }.start()
    }

    fun uninstall(info: ExtensionInfo) {
        performUninstall(info)
    }

    private fun clearExtensionCaches(id: String) {
        defaultActions.remove(id)
        defaultPageActions.remove(id)
        actionIcons.remove(id)
        sessionActions.values.forEach { it.remove(id) }
        sessionPageActions.values.forEach { it.remove(id) }
        sessionActionIcons.values.forEach { it.remove(id) }
        actionVersion++
    }

    private fun performUninstall(info: ExtensionInfo) {
        val c = controller ?: return
        setBusy(info.id, true)
        c.uninstall(info.raw).accept(
            {
                setBusy(info.id, false)
                clearExtensionCaches(info.id)
                forgetUnsigned(info.id)
                ProfileExtensions.forgetExtension(appContext, info.id)
                toastOnce("removed:${info.id}", R.string.ext_toast_removed, info.name)
                refresh()
            },
            {
                setBusy(info.id, false)
                refresh()
            }
        )
    }

    fun setEnabled(info: ExtensionInfo, enabled: Boolean) {
        performSetEnabled(info, enabled)
    }

    private fun activeProfileId(): String = org.modafox.browser.profiles.ActiveProfile.id(appContext)

    private fun liveEnabledIds(): Set<String> = extensions.filter { it.enabled }.map { it.id }.toSet()

    private var profileApplied = false

    fun applyProfile(profileId: String) {
        val c = controller ?: return
        c.list().accept(
            { list ->
                val users = list.orEmpty().filter { !isBuiltIn(it) }
                val live = users.filter { it.metaData.enabled }.map { it.id }.toSet()
                ProfileExtensions.snapshotDefault(appContext, live)
                val target = ProfileExtensions.read(appContext, profileId) ?: emptySet()
                var changed = false
                users.forEach { ext ->
                    val info = runCatching { ExtensionInfo.from(ext) }.getOrNull() ?: return@forEach
                    if (info.status != ExtensionStatus.ON && info.status != ExtensionStatus.OFF) return@forEach
                    val want = ext.id in target
                    if (want != info.enabled) {
                        changed = true
                        val result = if (want) {
                            c.enable(ext, WebExtensionController.EnableSource.USER)
                        } else {
                            c.disable(ext, WebExtensionController.EnableSource.USER)
                        }
                        result.accept(
                            { updated -> updated?.let { register(it) }; refresh() },
                            { refresh() }
                        )
                    }
                }
                if (!changed) refresh()
            },
            { }
        )
    }

    private fun recordProfileEnabled(extensionId: String, enabled: Boolean) {
        val profileId = activeProfileId()
        if (ProfileExtensions.read(appContext, profileId) != null ||
            profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID ||
            loaded
        ) {
            ProfileExtensions.set(appContext, profileId, extensionId, enabled, liveEnabledIds())
            return
        }
        val c = controller ?: return
        c.list().accept(
            { list ->
                val live = list.orEmpty()
                    .filter { !isBuiltIn(it) && it.metaData.enabled }
                    .map { it.id }
                    .toSet()
                ProfileExtensions.set(appContext, profileId, extensionId, enabled, live)
            },
            {
                ProfileExtensions.set(appContext, profileId, extensionId, enabled, liveEnabledIds())
            }
        )
    }

    private fun performSetEnabled(info: ExtensionInfo, enabled: Boolean) {
        val c = controller ?: return
        recordProfileEnabled(info.id, enabled)
        saveUnsignedEnabled(info.id, enabled)
        setBusy(info.id, true)
        val result = if (enabled) {
            c.enable(info.raw, WebExtensionController.EnableSource.USER)
        } else {
            c.disable(info.raw, WebExtensionController.EnableSource.USER)
        }
        result.accept(
            { ext ->
                ext?.let { register(it) }
                setBusy(info.id, false)
                refresh()
            },
            {
                setBusy(info.id, false)
                refresh()
            }
        )
    }

    fun setAllowedInPrivate(info: ExtensionInfo, allowed: Boolean) {
        if (!info.supportsPrivateBrowsing) return
        performSetAllowedInPrivate(info, allowed)
    }

    private fun performSetAllowedInPrivate(info: ExtensionInfo, allowed: Boolean) {
        val c = controller ?: return
        saveUnsignedPrivate(info.id, allowed)
        setBusy(info.id, true)
        c.setAllowedInPrivateBrowsing(info.raw, allowed).accept(
            { ext ->
                ext?.let { register(it) }
                setBusy(info.id, false)
                refresh()
            },
            {
                setBusy(info.id, false)
                refresh()
            }
        )
    }

    fun setOptionalAccess(
        info: ExtensionInfo,
        permission: String?,
        origin: String?,
        granted: Boolean,
        dataCollection: String? = null
    ) {
        performSetOptionalAccess(info, permission, origin, granted, dataCollection)
    }

    fun grantOptionalOrigins(info: ExtensionInfo, origins: List<String>) {
        val c = controller ?: return
        val missing = origins.filter { it !in info.grantedOptionalOrigins }.distinct()
        if (missing.isEmpty()) return
        setBusy(info.id, true)
        c.addOptionalPermissions(info.id, emptyArray(), missing.toTypedArray(), emptyArray()).accept(
            { ext ->
                ext?.let { register(it) }
                setBusy(info.id, false)
                refresh()
            },
            {
                setBusy(info.id, false)
                refresh()
            }
        )
    }

    private fun performSetOptionalAccess(
        info: ExtensionInfo,
        permission: String?,
        origin: String?,
        granted: Boolean,
        dataCollection: String?
    ) {
        val c = controller ?: return
        val perms = if (permission != null) arrayOf(permission) else emptyArray<String>()
        val origins = if (origin != null) arrayOf(origin) else emptyArray<String>()
        val data = if (dataCollection != null) arrayOf(dataCollection) else emptyArray<String>()
        setBusy(info.id, true)
        val result = if (granted) {
            c.addOptionalPermissions(info.id, perms, origins, data)
        } else {
            c.removeOptionalPermissions(info.id, perms, origins, data)
        }
        result.accept(
            { ext ->
                ext?.let { register(it) }
                setBusy(info.id, false)
                refresh()
            },
            {
                setBusy(info.id, false)
                refresh()
            }
        )
    }

    fun checkUpdate(info: ExtensionInfo, onDone: (() -> Unit)? = null, silent: Boolean = false) {
        val c = controller ?: return
        setBusy(info.id, true)
        c.update(info.raw).accept(
            { ext ->
                setBusy(info.id, false)
                if (ext != null) register(ext)
                val newVersion = ext?.metaData?.version
                if (!silent) {
                    if (newVersion != null && newVersion != info.version) {
                        toast(R.string.ext_toast_updated, info.name, newVersion)
                    } else {
                        toast(R.string.ext_toast_up_to_date, info.name)
                    }
                }
                refresh()
                onDone?.invoke()
            },
            { error ->
                setBusy(info.id, false)
                if (!silent) {
                    val code = (error as? WebExtension.InstallException)?.code
                    if (code == ErrorCodes.ERROR_USER_CANCELED ||
                        code == ErrorCodes.ERROR_POSTPONED
                    ) {
                        toast(R.string.ext_toast_up_to_date, info.name)
                    } else {
                        toast(R.string.ext_toast_update_failed)
                    }
                }
                refresh()
                onDone?.invoke()
            }
        )
    }

    fun reviewPendingUpdate(id: String) {
        val pending = pendingUpdatePrompts.remove(id) ?: return
        enqueue(pending)
    }

    fun checkAllUpdatesInBackground(onDone: (() -> Unit)? = null) {
        main.post {
            val c = controller
            if (c == null || checkingAll || backgroundUpdateActive) {
                onDone?.invoke()
                return@post
            }
            val targets = extensions.filter { !it.temporary && it.id !in pendingUpdatePrompts }
            if (targets.isEmpty()) {
                onDone?.invoke()
                return@post
            }
            backgroundUpdateActive = true
            var nextIndex = 0
            var active = 0
            var anyUpdated = false
            fun finishIfDone() {
                if (active == 0 && nextIndex >= targets.size && backgroundUpdateActive) {
                    backgroundUpdateActive = false
                    if (anyUpdated) refresh()
                    onDone?.invoke()
                }
            }
            fun pump() {
                while (active < MAX_PARALLEL_UPDATES && nextIndex < targets.size) {
                    val info = targets[nextIndex++]
                    val ctrl = controller
                    if (ctrl == null) {
                        nextIndex = targets.size
                        break
                    }
                    active++
                    ctrl.update(info.raw).accept(
                        { ext ->
                            if (ext != null) {
                                register(ext)
                                if (ext.metaData.version != info.version) anyUpdated = true
                            }
                            active--
                            pump()
                            finishIfDone()
                        },
                        {
                            active--
                            pump()
                            finishIfDone()
                        }
                    )
                }
                finishIfDone()
            }
            pump()
        }
    }

    fun checkAllUpdates() {
        if (checkingAll) return
        val targets = extensions.filter { !it.temporary }
        if (targets.isEmpty()) {
            toast(R.string.ext_toast_no_extensions)
            return
        }
        checkingAll = true
        var nextIndex = 0
        var active = 0
        var updated = 0
        fun finishIfDone() {
            if (active == 0 && nextIndex >= targets.size && checkingAll) {
                checkingAll = false
                toast(R.string.ext_toast_all_checked, targets.size, updated)
                refresh()
            }
        }
        fun pump() {
            while (active < MAX_PARALLEL_UPDATES && nextIndex < targets.size) {
                val info = targets[nextIndex++]
                val c = controller
                if (c == null) {
                    nextIndex = targets.size
                    break
                }
                active++
                setBusy(info.id, true)
                c.update(info.raw).accept(
                    { ext ->
                        setBusy(info.id, false)
                        if (ext != null) {
                            register(ext)
                            if (ext.metaData.version != info.version) updated++
                        }
                        active--
                        pump()
                        finishIfDone()
                    },
                    {
                        setBusy(info.id, false)
                        active--
                        pump()
                        finishIfDone()
                    }
                )
            }
            finishIfDone()
        }
        pump()
    }

    private fun reportFailure(error: Throwable?, name: String?) {
        val ex = error as? WebExtension.InstallException
        val code = ex?.code
        if (code == ErrorCodes.ERROR_USER_CANCELED || code == ErrorCodes.ERROR_POSTPONED) return
        if (code == ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED &&
            (installsInFlight > 0 || unsignedRequest != null || System.currentTimeMillis() - unsignedPromptAt < 5000)
        ) return
        val res = when (code) {
            ErrorCodes.ERROR_NETWORK_FAILURE -> R.string.ext_err_network
            ErrorCodes.ERROR_CORRUPT_FILE, ErrorCodes.ERROR_INCORRECT_HASH -> R.string.ext_err_corrupt
            ErrorCodes.ERROR_FILE_ACCESS -> R.string.ext_err_file
            ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> R.string.ext_err_unsigned
            ErrorCodes.ERROR_UNEXPECTED_ADDON_TYPE, ErrorCodes.ERROR_UNSUPPORTED_ADDON_TYPE -> R.string.ext_err_unsupported
            ErrorCodes.ERROR_BLOCKLISTED, ErrorCodes.ERROR_SOFT_BLOCKED -> R.string.ext_err_blocked
            ErrorCodes.ERROR_INCOMPATIBLE, ErrorCodes.ERROR_UNEXPECTED_ADDON_VERSION -> R.string.ext_err_incompatible
            ErrorCodes.ERROR_INVALID_DOMAIN -> R.string.ext_err_insecure
            else -> R.string.ext_err_generic
        }
        toastOnce("fail:$res", res)
    }

    private fun enqueue(p: ExtensionPrompt) {
        if (prompt == null) prompt = p else promptQueue.addLast(p)
    }

    private fun advancePrompt() {
        prompt = promptQueue.removeFirstOrNull()
    }

    fun answerInstall(p: ExtensionPrompt.Install, allow: Boolean, allowPrivate: Boolean) {
        if (allow) installingName = p.name
        p.result.complete(WebExtension.PermissionPromptResponse(allow, allow && allowPrivate, allow))
        advancePrompt()
    }

    fun answer(p: ExtensionPrompt, allow: Boolean) {
        val decision = if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY
        when (p) {
            is ExtensionPrompt.Update -> p.result.complete(decision)
            is ExtensionPrompt.Optional -> p.result.complete(decision)
            is ExtensionPrompt.Install -> {
                if (allow) installingName = p.name
                p.result.complete(WebExtension.PermissionPromptResponse(allow, false, allow))
            }
        }
        advancePrompt()
    }

    private val promptDelegate = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>
        ): GeckoResult<WebExtension.PermissionPromptResponse>? {
            val result = GeckoResult<WebExtension.PermissionPromptResponse>()
            enqueue(ExtensionPrompt.Install(extension, permissions.toList(), origins.toList(), dataCollectionPermissions.toList(), result))
            return result
        }

        override fun onUpdatePrompt(
            extension: WebExtension,
            newPermissions: Array<String>,
            newOrigins: Array<String>,
            newDataCollectionPermissions: Array<String>
        ): GeckoResult<AllowOrDeny>? {
            val result = GeckoResult<AllowOrDeny>()
            val updatePrompt = ExtensionPrompt.Update(
                extension,
                newPermissions.toList(),
                newOrigins.toList(),
                newDataCollectionPermissions.toList(),
                result
            )
            if (backgroundUpdateActive) {
                pendingUpdatePrompts[extension.id] = updatePrompt
            } else {
                pendingUpdatePrompts.remove(extension.id)
                enqueue(updatePrompt)
            }
            return result
        }

        override fun onOptionalPrompt(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>
        ): GeckoResult<AllowOrDeny>? {
            val result = GeckoResult<AllowOrDeny>()
            enqueue(ExtensionPrompt.Optional(extension, permissions.toList(), origins.toList(), dataCollectionPermissions.toList(), result))
            return result
        }
    }

    private val addonDelegate = object : WebExtensionController.AddonManagerDelegate {
        override fun onInstalling(extension: WebExtension) {
            if (isBuiltIn(extension)) return
            installingName = extension.metaData.name?.takeIf { it.isNotBlank() } ?: extension.id
        }

        override fun onInstalled(extension: WebExtension) {
            if (isBuiltIn(extension)) return
            val alreadyInstalled = extensions.any { it.id == extension.id }
            installingName = null
            pendingUpdatePrompts.remove(extension.id)
            register(extension)
            if (!alreadyInstalled) {
                if (extension.metaData.enabled) recordProfileEnabled(extension.id, true)
                toastOnce("installed:${extension.id}", R.string.ext_toast_installed, extension.metaData.name ?: extension.id)
            }
            refresh()
        }

        override fun onUninstalled(extension: WebExtension) {
            if (isBuiltIn(extension)) return
            pendingUpdatePrompts.remove(extension.id)
            clearExtensionCaches(extension.id)
            setPinned(extension.id, false)
            refresh()
        }

        override fun onEnabled(extension: WebExtension) {
            if (!isBuiltIn(extension)) refresh()
        }

        override fun onDisabled(extension: WebExtension) {
            if (!isBuiltIn(extension)) refresh()
        }

        override fun onReady(extension: WebExtension) {
            if (!isBuiltIn(extension)) refresh()
        }

        override fun onOptionalPermissionsChanged(extension: WebExtension) {
            if (!isBuiltIn(extension)) refresh()
        }

        override fun onInstallationFailed(extension: WebExtension?, installException: WebExtension.InstallException) {
            installingName = null
            reportFailure(installException, extension?.metaData?.name)
        }
    }

    private fun storeAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
        if (session == null) {
            defaultActions[extension.id] = action
            loadIcon(action.icon, 96) { actionIcons[extension.id] = it }
        } else {
            sessionActions.getOrPut(session) { HashMap() }[extension.id] = action
            if (action.icon != null) {
                loadIcon(action.icon, 96) { bitmap ->
                    sessionActionIcons.getOrPut(session) { HashMap() }[extension.id] = bitmap
                    actionVersion++
                }
            }
        }
        actionVersion++
    }

    private fun storePageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
        if (session == null) {
            defaultPageActions[extension.id] = action
            if (extension.id !in actionIcons) {
                loadIcon(action.icon, 96) { actionIcons[extension.id] = it }
            }
        } else {
            sessionPageActions.getOrPut(session) { HashMap() }[extension.id] = action
            if (action.icon != null) {
                loadIcon(action.icon, 96) { bitmap ->
                    if (extension.id !in actionIcons) actionIcons[extension.id] = bitmap
                    sessionActionIcons.getOrPut(session) { HashMap() }[extension.id] = bitmap
                    actionVersion++
                }
            }
        }
        actionVersion++
    }

    private val debuggerDelegate = object : WebExtensionController.DebuggerDelegate {
        override fun onExtensionListUpdated() {
            refresh()
        }
    }

    private val extensionProcessDelegate = object : WebExtensionController.ExtensionProcessDelegate {
        override fun onDisabledProcessSpawning() {
            org.modafox.browser.browser.webview.ModaFoxGecko.onExtensionProcessDisabled()
        }
    }

    private val actionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            storeAction(extension, session, action)
        }

        override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            storePageAction(extension, session, action)
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? =
            openApprovedPopup(extension)

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action): GeckoResult<GeckoSession>? =
            openApprovedPopup(extension)
    }

    private fun openApprovedPopup(extension: WebExtension): GeckoResult<GeckoSession>? {
        return openSession(extension, false)
    }

    private val sessionActionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            storeAction(extension, session, action)
        }

        override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            storePageAction(extension, session, action)
        }
    }

    private val sessionTabDelegate = object : WebExtension.SessionTabDelegate {
        override fun onCloseTab(source: WebExtension?, session: GeckoSession): GeckoResult<AllowOrDeny> {
            val handled = tabCloser?.invoke(session) == true
            return if (handled) GeckoResult.allow() else GeckoResult.deny()
        }

        override fun onUpdateTab(
            source: WebExtension,
            session: GeckoSession,
            details: WebExtension.UpdateTabDetails
        ): GeckoResult<AllowOrDeny> {
            val handled = tabUpdater?.invoke(session, details) == true
            return if (handled) GeckoResult.allow() else GeckoResult.deny()
        }
    }

    private val tabDelegate = object : WebExtension.TabDelegate {
        override fun onNewTab(source: WebExtension, createDetails: WebExtension.CreateTabDetails): GeckoResult<GeckoSession>? {
            val opener = tabOpener ?: return null
            val url = createDetails.url?.takeIf { it.isNotBlank() }
            val isPrivate = createDetails.cookieStoreId?.startsWith("firefox-private") == true
            if (isPrivate && !source.metaData.allowedInPrivateBrowsing) return null
            val active = createDetails.active != false
            val session = opener(
                ExtensionNewTabRequest(
                    url = url,
                    active = active,
                    isPrivate = isPrivate,
                    pinned = createDetails.pinned == true,
                    index = createDetails.index,
                    discarded = createDetails.discarded == true,
                    openInReaderMode = createDetails.openInReaderMode == true
                )
            )
            if (active && session != null) {
                closePopup()
                bringMainActivityToFrontIfNeeded()
            }
            return GeckoResult.fromValue(session)
        }

        override fun onOpenOptionsPage(source: WebExtension) {
            showOptions(source)
        }
    }

    private fun bringMainActivityToFrontIfNeeded() {
        val current = (appContext as? ModaFoxApplication)?.currentActivity
        if (current is MainActivity) return
        val host = current ?: appContext
        val intent = Intent(host, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (host !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runQuietly { host.startActivity(intent) }
    }

    fun showOptions(extension: WebExtension, context: Context? = null) {
        val url = extension.metaData.optionsPageUrl?.takeIf { it.isNotBlank() } ?: return
        if (extension.metaData.openOptionsPageInTab) {
            closePopup()
            openInTab(url, context)
            return
        }
        val result = openSession(extension, true)
        result.accept({ session -> session?.loadUri(url) }, { })
    }

    fun showOptions(info: ExtensionInfo, context: Context? = null) = showOptions(info.raw, context)

    private fun openSession(extension: WebExtension, fullScreen: Boolean): GeckoResult<GeckoSession> {
        closePopup()
        val isPrivateContext = extension.metaData.allowedInPrivateBrowsing &&
            activeSession?.settings?.usePrivateMode == true
        val session = GeckoSession(
            GeckoSessionSettings.Builder()
                .allowJavascript(true)
                .build()
        )
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) {
                val clean = title?.trim()?.takeIf { it.isNotEmpty() } ?: return
                popup?.takeIf { it.session === session }?.title = clean
            }

            override fun onCloseRequest(session: GeckoSession) {
                closePopup()
            }

            override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
                saveDownload(response)
            }
        }
        session.promptDelegate = popupPromptDelegate
        session.permissionDelegate = popupPermissionDelegate
        session.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
                popup?.takeIf { it.session === session }?.canGoBack = canGoBack
            }

            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                val target = uri.ifBlank { "about:blank" }
                val opener = tabOpener
                val linked = opener?.invoke(ExtensionNewTabRequest(url = target, active = true, isPrivate = isPrivateContext))
                if (linked != null) {
                    bringMainActivityToFrontIfNeeded()
                    closePopup()
                    return GeckoResult.fromValue(linked)
                }
                openInTab(target, isPrivate = isPrivateContext)
                closePopup()
                return null
            }

            override fun onLoadRequest(
                session: GeckoSession,
                request: GeckoSession.NavigationDelegate.LoadRequest
            ): GeckoResult<AllowOrDeny>? {
                if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                }
                val target = request.uri
                if (request.hasUserGesture && !request.isRedirect &&
                    (target.startsWith("http://", true) || target.startsWith("https://", true))
                ) {
                    openInTab(target, isPrivate = isPrivateContext)
                    closePopup()
                    return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
        }
        session.open(ModaFoxGecko.runtime)
        popup = ExtensionPopup(extension.id, extension.metaData.name ?: extension.id, session, fullScreen)
        return GeckoResult.fromValue(session)
    }

    fun closePopup() {
        val current = popup ?: return
        popup = null
        finishFilePick(emptyList())
        finishAndroidPermission(false)
        popupDialog?.cancel()
        popupDialog = null
        popupSelect?.onCancel?.invoke()
        popupSelect = null
        popupColor?.onCancel?.invoke()
        popupColor = null
        popupDateTime?.onCancel?.invoke()
        popupDateTime = null
        popupAuth?.cancel()
        popupAuth = null
        popupPermission?.decide(false)
        popupPermission = null
        main.postDelayed({ runQuietly { current.session.close() } }, 400)
    }

    fun finishFilePick(uris: List<Uri>) {
        val request = popupFileRequest ?: return
        popupFileRequest = null
        request.onResult(uris)
    }

    fun finishAndroidPermission(granted: Boolean) {
        val request = popupAndroidPermission ?: return
        popupAndroidPermission = null
        request.onResult(granted)
    }

    fun answerPopupPermission(request: ExtensionPopupPermissionRequest, allow: Boolean) {
        request.decide(allow)
        if (popupPermission === request) popupPermission = null
    }

    fun dismissPopupDialog(request: JsDialogRequest) {
        request.cancel()
        if (popupDialog === request) popupDialog = null
    }

    fun dismissPopupSelect(request: SelectPickerRequest) {
        if (popupSelect === request) popupSelect = null
    }

    fun dismissPopupColor(request: ColorPickerRequest) {
        if (popupColor === request) popupColor = null
    }

    fun dismissPopupDateTime(request: DateTimePickerRequest) {
        if (popupDateTime === request) popupDateTime = null
    }

    fun dismissPopupAuth(request: HttpAuthRequest) {
        request.cancel()
        if (popupAuth === request) popupAuth = null
    }

    private fun pickerMimeTypes(raw: Array<String>?): Array<String> {
        val types = raw.orEmpty().mapNotNull { token ->
            val value = token.trim().lowercase()
            when {
                value.isEmpty() -> null
                value.startsWith(".") -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(value.removePrefix(".")) ?: "*/*"
                value.contains('/') -> value
                else -> "*/*"
            }
        }.distinct()
        return if (types.isEmpty() || "*/*" in types) arrayOf("*/*") else types.toTypedArray()
    }

    private fun saveDownload(response: WebResponse) {
        val uri = response.uri
        if (!ResponseDownloads.isInline(uri) && (uri.startsWith("http://", true) || uri.startsWith("https://", true))) {
            runQuietly { response.body?.close() }
            openInTab(uri)
            return
        }
        if (!ResponseDownloads.save(currentActivityContext(), response)) toast(R.string.download_response_failed)
    }

    private val popupPermissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onAndroidPermissionsRequest(
            session: GeckoSession,
            permissions: Array<String>?,
            callback: GeckoSession.PermissionDelegate.Callback
        ) {
            val perms = permissions.orEmpty().filter { it.isNotBlank() }.toTypedArray()
            if (perms.isEmpty() || perms.all { ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED }) {
                callback.grant()
                return
            }
            if (popup == null || popup?.session !== session) {
                callback.reject()
                return
            }
            finishAndroidPermission(false)
            popupAndroidPermission = ExtensionAndroidPermissionRequest(perms) { granted ->
                if (granted) callback.grant() else callback.reject()
            }
        }

        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission
        ): GeckoResult<Int> {
            val current = popup
            if (current == null || current.session !== session) {
                return GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
            }
            return when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE,
                GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS ->
                    GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION,
                GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION,
                GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS,
                GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> {
                    val messageRes = when (perm.permission) {
                        GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> R.string.ext_perm_geolocation
                        GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> R.string.ext_perm_notifications
                        else -> R.string.ext_popup_perm_local_network
                    }
                    val result = GeckoResult<Int>()
                    popupPermission?.decide(false)
                    popupPermission = ExtensionPopupPermissionRequest(current.title, messageRes) { allow ->
                        result.complete(
                            if (allow) GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                            else GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                        )
                    }
                    result
                }
                else -> GeckoResult.fromValue(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
            }
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback
        ) {
            val current = popup
            if (current == null || current.session !== session || (video.isNullOrEmpty() && audio.isNullOrEmpty())) {
                callback.reject()
                return
            }
            val messageRes = when {
                !video.isNullOrEmpty() && !audio.isNullOrEmpty() -> R.string.ext_popup_perm_camera_mic
                !video.isNullOrEmpty() -> R.string.ext_popup_perm_camera
                else -> R.string.ext_popup_perm_mic
            }
            popupPermission?.decide(false)
            popupPermission = ExtensionPopupPermissionRequest(current.title, messageRes) { allow ->
                if (allow) callback.grant(video?.firstOrNull(), audio?.firstOrNull()) else callback.reject()
            }
        }
    }

    private val popupPromptDelegate = object : GeckoSession.PromptDelegate {
        private fun dialog(
            session: GeckoSession,
            type: JsDialogType,
            message: String?,
            default: String,
            onConfirm: (String) -> Unit,
            onCancel: () -> Unit
        ) {
            val current = popup
            if (current == null || current.session !== session) {
                onCancel()
                return
            }
            popupDialog?.cancel()
            popupDialog = JsDialogRequest(type, current.title, message.orEmpty(), default, onConfirm, onCancel)
        }

        override fun onAlertPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.AlertPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            dialog(session, JsDialogType.Alert, prompt.message, "", { result.complete(prompt.dismiss()) }, { result.complete(prompt.dismiss()) })
            return result
        }

        override fun onButtonPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ButtonPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            dialog(
                session, JsDialogType.Confirm, prompt.message, "",
                { result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE)) },
                { result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
            )
            return result
        }

        override fun onTextPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.TextPrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            dialog(
                session, JsDialogType.Prompt, prompt.message, prompt.defaultValue.orEmpty(),
                { value -> result.complete(prompt.confirm(value)) },
                { result.complete(prompt.dismiss()) }
            )
            return result
        }

        override fun onBeforeUnloadPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            dialog(
                session, JsDialogType.BeforeUnload, prompt.title, "",
                { result.complete(prompt.confirm(AllowOrDeny.ALLOW)) },
                { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            )
            return result
        }

        override fun onPopupPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.PopupPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? =
            GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

        override fun onAuthPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.AuthPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val current = popup
            if (current == null || current.session !== session) return GeckoResult.fromValue(prompt.dismiss())
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val uri = prompt.authOptions.uri.orEmpty()
            val host = runCatching { Uri.parse(uri).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: current.title
            val secure = uri.startsWith("https://", true) || uri.startsWith("moz-extension://", true)
            popupAuth?.cancel()
            popupAuth = HttpAuthRequest(
                host = host,
                realm = prompt.message.orEmpty(),
                isSecure = secure,
                onSignIn = { user, pass -> result.complete(prompt.confirm(user, pass)) },
                onCancel = { result.complete(prompt.dismiss()) }
            )
            return result
        }

        override fun onChoicePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ChoicePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val current = popup
            if (current == null || current.session !== session) return null
            if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MENU) return null
            val multiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
            val options = ArrayList<SelectPickerOption>()
            for (choice in prompt.choices) {
                val children = choice.items
                if (children != null && children.isNotEmpty()) {
                    for (child in children) {
                        if (child.separator) continue
                        options.add(
                            SelectPickerOption(
                                value = child.id,
                                label = child.label.orEmpty(),
                                selected = child.selected,
                                disabled = child.disabled || choice.disabled,
                                group = choice.label.orEmpty()
                            )
                        )
                    }
                } else if (!choice.separator) {
                    options.add(
                        SelectPickerOption(
                            value = choice.id,
                            label = choice.label.orEmpty(),
                            selected = choice.selected,
                            disabled = choice.disabled,
                            group = null
                        )
                    )
                }
            }
            if (options.isEmpty()) return null
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val finished = AtomicBoolean(false)
            popupSelect?.onCancel?.invoke()
            popupSelect = SelectPickerRequest(
                id = "ext_select_${SystemClock.elapsedRealtimeNanos()}",
                title = prompt.title.orEmpty(),
                options = options,
                multiple = multiple,
                onApply = { values ->
                    if (finished.compareAndSet(false, true)) {
                        result.complete(
                            when {
                                multiple -> prompt.confirm(values.toTypedArray())
                                values.isNotEmpty() -> prompt.confirm(values[0])
                                else -> prompt.dismiss()
                            }
                        )
                    }
                },
                onCancel = {
                    if (finished.compareAndSet(false, true)) result.complete(prompt.dismiss())
                }
            )
            return result
        }

        override fun onColorPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.ColorPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val current = popup
            if (current == null || current.session !== session) return GeckoResult.fromValue(prompt.dismiss())
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val finished = AtomicBoolean(false)
            popupColor?.onCancel?.invoke()
            popupColor = ColorPickerRequest(
                id = "ext_color_${SystemClock.elapsedRealtimeNanos()}",
                value = prompt.defaultValue.orEmpty(),
                onApply = { color ->
                    if (finished.compareAndSet(false, true)) result.complete(prompt.confirm(color))
                },
                onCancel = {
                    if (finished.compareAndSet(false, true)) result.complete(prompt.dismiss())
                }
            )
            return result
        }

        override fun onDateTimePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.DateTimePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val current = popup
            if (current == null || current.session !== session) return GeckoResult.fromValue(prompt.dismiss())
            val pickerType = when (prompt.type) {
                GeckoSession.PromptDelegate.DateTimePrompt.Type.DATE -> DateTimePickerType.Date
                GeckoSession.PromptDelegate.DateTimePrompt.Type.TIME -> DateTimePickerType.Time
                GeckoSession.PromptDelegate.DateTimePrompt.Type.MONTH -> DateTimePickerType.Month
                GeckoSession.PromptDelegate.DateTimePrompt.Type.WEEK -> DateTimePickerType.Week
                else -> DateTimePickerType.DateTimeLocal
            }
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val finished = AtomicBoolean(false)
            popupDateTime?.onCancel?.invoke()
            popupDateTime = DateTimePickerRequest(
                id = "ext_dt_${SystemClock.elapsedRealtimeNanos()}",
                type = pickerType,
                value = prompt.defaultValue.orEmpty(),
                onApply = { value ->
                    if (finished.compareAndSet(false, true)) result.complete(prompt.confirm(value))
                },
                onCancel = {
                    if (finished.compareAndSet(false, true)) result.complete(prompt.dismiss())
                }
            )
            return result
        }

        override fun onSharePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.SharePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val content = listOfNotNull(
                prompt.text?.takeIf { it.isNotBlank() },
                prompt.uri?.takeIf { it.isNotBlank() }
            ).joinToString("\n")
            if (content.isBlank()) {
                return GeckoResult.fromValue(prompt.confirm(GeckoSession.PromptDelegate.SharePrompt.Result.ABORT))
            }
            val host = currentActivityContext()
            val send = Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, content)
            prompt.title?.takeIf { it.isNotBlank() }?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
            val chooser = Intent.createChooser(send, null).apply {
                if (host !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val ok = runCatching { host.startActivity(chooser) }.isSuccess
            return GeckoResult.fromValue(
                prompt.confirm(
                    if (ok) GeckoSession.PromptDelegate.SharePrompt.Result.SUCCESS
                    else GeckoSession.PromptDelegate.SharePrompt.Result.FAILURE
                )
            )
        }

        override fun onFolderUploadPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.FolderUploadPrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val dirName = prompt.directoryName.orEmpty().ifBlank { "folder" }
            dialog(
                session,
                JsDialogType.Confirm,
                appContext.getString(R.string.folder_upload_message, dirName),
                "",
                { result.complete(prompt.confirm(AllowOrDeny.ALLOW)) },
                { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            )
            return result
        }

        override fun onFilePrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.FilePrompt): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val current = popup
            if (current == null || current.session !== session) return GeckoResult.fromValue(prompt.dismiss())
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
            finishFilePick(emptyList())
            popupFileRequest = ExtensionFileRequest(pickerMimeTypes(prompt.mimeTypes), multiple) { uris ->
                if (uris.isEmpty()) {
                    result.complete(prompt.dismiss())
                } else {
                    UploadCache.copyAsync(appContext, uris.toTypedArray()) { files ->
                        when {
                            files.isEmpty() -> {
                                toast(R.string.ext_toast_file_failed)
                                result.complete(prompt.dismiss())
                            }
                            multiple -> result.complete(prompt.confirm(appContext, files))
                            else -> result.complete(prompt.confirm(appContext, files[0]))
                        }
                    }
                }
            }
            return result
        }
    }

    fun openInTab(url: String, context: Context? = null, isPrivate: Boolean = false) {
        val current = (appContext as? ModaFoxApplication)?.currentActivity
        val opener = tabOpener
        if (opener != null && current is MainActivity && opener(ExtensionNewTabRequest(url = url, active = true, isPrivate = isPrivate)) != null) {
            return
        }
        val host = context ?: current ?: appContext
        val intent = MainActivity.createOpenUrlsIntent(
            context = host,
            urls = listOf(url),
            target = if (isPrivate) MainActivity.OPEN_TARGET_INCOGNITO else MainActivity.OPEN_TARGET_NEW_TAB
        )
        if (host !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runQuietly { host.startActivity(intent) }
    }

    fun currentActivityContext(): Context =
        (appContext as? ModaFoxApplication)?.currentActivity ?: appContext
}
