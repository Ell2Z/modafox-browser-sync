package org.modafox.browser.browser.webview

import android.content.Context
import android.app.Activity
import androidx.appcompat.app.AlertDialog
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import org.modafox.browser.R
import org.modafox.browser.browser.dialogs.JsDialogType
import org.modafox.browser.browser.home.MODAFOX_HOME_URL
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.media.MediaPlaybackController
import org.modafox.browser.media.TabAudioState
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.BasicSelectionActionDelegate
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.ContentBlockingController
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.PanZoomController
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.WebResponse
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.modafox.browser.util.runQuietly

typealias PromptResponse = GeckoSession.PromptDelegate.PromptResponse

data class TabHistoryItem(
    val index: Int,
    val title: String,
    val url: String
)

fun interface ModaFoxDownloadListener {
    fun onDownloadStart(url: String, userAgent: String, contentDisposition: String?, mimeType: String?, contentLength: Long)
}

class ModaFoxWebView(
    context: Context,
    val isPrivate: Boolean = false,
    val profileId: String? = null,
    deferOpen: Boolean = false,
    adoptSession: GeckoSession? = null
) : FrameLayout(context) {

    val geckoView = object : GeckoView(context) {
        override fun onCreateInputConnection(outAttrs: android.view.inputmethod.EditorInfo): android.view.inputmethod.InputConnection? {
            val connection = super.onCreateInputConnection(outAttrs)
            if (isPrivate && org.modafox.browser.privacy.IncognitoKeyboard.isEnabled(context)) {
                org.modafox.browser.privacy.IncognitoKeyboard.apply(outAttrs)
            }
            return connection
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked != MotionEvent.ACTION_DOWN) return super.onTouchEvent(event)
            val downTime = event.downTime
            touchDownTime = downTime
            touchPullAllowed = null
            dragScrollAllowed = null
            if (this.session == null) {
                touchPullAllowed = false
                dragScrollAllowed = false
                return false
            }
            onTouchEventForDetailResult(event).accept(
                { detail ->
                    if (touchDownTime == downTime) {
                        touchPullAllowed = detail != null && allowsPullToRefresh(detail)
                        dragScrollAllowed = detail != null && allowsDragScroll(detail)
                    }
                },
                {
                    if (touchDownTime == downTime) {
                        touchPullAllowed = false
                        dragScrollAllowed = false
                    }
                }
            )
            return true
        }
    }
    private var touchDownTime = -1L
    private var touchPullAllowed: Boolean? = null
    private var dragScrollAllowed: Boolean? = false
    private var dragPointerId = MotionEvent.INVALID_POINTER_ID
    private var dragStartY = 0f
    private var dragLastY = 0f
    private var dragging = false
    private val dragTouchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    val session: GeckoSession
    val translator: org.modafox.browser.translation.PageTranslator
    private val cover = android.view.View(context).apply {
        visibility = android.view.View.GONE
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val hideCoverRunnable = Runnable { hideCover() }
    private val detachDeactivateRunnable = Runnable {
        if (!destroyed && session.isOpen && !isAttachedToWindow && !isMediaPlaying) deactivateSession()
    }
    private var loadingBackground = 0
    private var coverEnabled = false
    private var initialCoverPending = true
    private var pagePainted = false
    private var surfaceComposited = false
    val settings = ModaFoxWebSettings(this)

    var webViewClient: ModaFoxWebViewClient? = null
    var webChromeClient: ModaFoxWebChromeClient? = null
    var downloadListener: ModaFoxDownloadListener? = null
    var contextMenuListener: ((ContextMenuInfo) -> Unit)? = null
    var scrollListener: ((Int, Int) -> Unit)? = null
    var dragScrollListener: ((Int) -> Unit)? = null
    var touchObserver: ((MotionEvent) -> Unit)? = null
    var cookieStoreId: String? = null
    private var htmlDataUri: String? = null
    @Volatile internal var allowedContentUri: String? = null
        private set
    private var localDocumentDisplayUrl: String? = null
    private var localDocumentSourceUri: String? = null
    private var awaitingLocalDataUri = false
    internal val isLocalDocument: Boolean get() = localDocumentDisplayUrl != null

    internal fun isOwnLocalDocumentUri(uri: String): Boolean {
        if (localDocumentDisplayUrl == null) return false
        if (awaitingLocalDataUri && uri.startsWith("data:", ignoreCase = true)) return true
        val base = uri.substringBefore('#')
        val allowed = allowedContentUri?.substringBefore('#')
        val source = localDocumentSourceUri?.substringBefore('#')
        return (allowed != null && base == allowed) || (source != null && base == source)
    }
    var selectPromptHandler: ((String, List<org.modafox.browser.browser.dialogs.SelectPickerOption>, Boolean, (List<String>) -> Unit, () -> Unit) -> Unit)? = null
    var autofillAllowed: Boolean = true
        set(value) {
            field = value
            geckoView.setAutofillEnabled(value)
            geckoView.importantForAutofill = if (value) {
                android.view.View.IMPORTANT_FOR_AUTOFILL_YES
            } else {
                android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            }
        }
    var clipboardPermissionHandler: ((String, (Boolean) -> Unit) -> Unit)? = null
    var clipboardDismissHandler: (() -> Unit)? = null
    var findRequestHandler: ((String) -> Unit)? = null
    var webAuthnRelatedOriginHandler: ((origin: String, rpId: String, isCreate: Boolean, onResult: (Boolean) -> Unit) -> Unit)? = null
    var androidPermissionsHandler: ((Array<String>, (Boolean) -> Unit) -> Unit)? = null
    var contentPermissionPromptHandler: ((permission: Int, uri: String, thirdPartyOrigin: String, isPrivate: Boolean, onResult: (Boolean) -> Unit) -> Unit)? = null
    var desktopNotificationPermissionHandler: ((uri: String, isPrivate: Boolean, onResult: (Boolean) -> Unit) -> Unit)? = null
    var sharePromptHandler: ((title: String?, text: String?, uri: String?, onResult: (Int) -> Unit) -> Unit)? = null
    var repostConfirmHandler: ((onResult: (Boolean) -> Unit) -> Unit)? = null
    var folderUploadHandler: ((directoryName: String, onResult: (Boolean) -> Unit) -> Unit)? = null

    @Volatile var rawUrl: String? = null
        private set
    @Volatile private var currentUrl: String? = null
    private var currentTitle: String? = null
    private var lastFailedUrl: String? = null
    private var networkRetryCallback: ConnectivityManager.NetworkCallback? = null
    private var awaitingRealLoad = false
    private var homeShown = false
    private var homeInSessionHistory = false
    var progress: Int = 0
        private set
    var isSecure: Boolean = false
        private set
    var securityInfo: GeckoSession.ProgressDelegate.SecurityInformation? = null
        private set
    private var canGoBackState = false
    private var canGoForwardState = false
    private var historyEntries: List<TabHistoryItem> = emptyList()
    private var historyCurrentIndex: Int = -1
    private var scrollYValue = 0
    private var destroyed = false
    private var extensionAttached = false
    var sessionStateChangeHandler: (() -> Unit)? = null
    private var lastSessionState: GeckoSession.SessionState? = null
    private var recoveryPending = false
    private var neverOpened = deferOpen
    private var paused = false
    private var sessionDeactivated = false
    private val recentCrashes = ArrayDeque<Long>()
    private var crashLoop = false
    private var crashRestoreState: GeckoSession.SessionState? = null

    val url: String? get() = currentUrl
    val originalUrl: String? get() = currentUrl
    val title: String? get() = currentTitle
    val bridges = ConcurrentHashMap<String, Any>()
    val audioState = TabAudioState()
    val isMediaPlaying: Boolean get() = MediaPlaybackController.isPlaying(this)

    private val evalSeq = AtomicInteger()
    private val pendingEval = ConcurrentHashMap<String, (String?) -> Unit>()
    private val pendingDtCmds = ConcurrentHashMap<String, (JSONObject?) -> Unit>()
    private val queuedEvals = ArrayList<JSONObject>()
    private var topPort: WebExtension.Port? = null
    private val ports = ArrayList<WebExtension.Port>()
    private val pendingPopups = ArrayList<ModaFoxPopupWindow>()
    @Volatile var extTabId: Int = -1
        private set
    @Volatile var devToolsActive: Boolean = false
        private set
    @Volatile var devToolsDisableCache: Boolean = false
        private set
    @Volatile var devToolsPreserveLog: Boolean = false
    var devToolsEventListener: ((JSONObject) -> Unit)? = null
    var videoTakeoverListener: ((JSONObject) -> Unit)? = null

    fun attachExtension(ext: WebExtension) {
        if (extensionAttached || destroyed) return
        extensionAttached = true
        session.webExtensionController.setMessageDelegate(ext, contentMessageDelegate, ModaFoxGecko.CONTENT_APP)
    }

    private val contentMessageDelegate = object : WebExtension.MessageDelegate {
        override fun onConnect(port: WebExtension.Port) {
            val top = runCatching { port.sender.isTopLevel }.getOrDefault(false)
            ports.add(port)
            if (audioState.muted) port.postMessage(muteMessage(true))
            if (webViewClient?.isMediaCaptureEnabled() == true) port.postMessage(mediaScanMessage(false))
            runQuietly { port.postMessage(videoTakeoverEnableMessage(ModaFoxGecko.isVideoTakeoverEnabled())) }
            port.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    (message as? JSONObject)?.let { handleDevToolsMessage(it) }
                }
                override fun onDisconnect(port: WebExtension.Port) {
                    ports.remove(port)
                    if (topPort === port) topPort = null
                }
            })
            if (top) {
                topPort = port
                if (devToolsActive) {
                    if (extTabId >= 0) ModaFoxGecko.injectDevToolsAgent(extTabId)
                    runQuietly {
                        port.postMessage(JSONObject().put("k", "dtInit").put("preserve", devToolsPreserveLog))
                    }
                }
                val queued = ArrayList(queuedEvals)
                queuedEvals.clear()
                queued.forEach { port.postMessage(it) }
            }
        }

        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val msg = message as? JSONObject ?: return null
            return when (msg.optString("k")) {
                "call" -> handleCall(msg, sender)
                "evalRes" -> {
                    pendingEval.remove(msg.optString("id"))?.invoke(msg.optString("v"))
                    null
                }
                "media" -> {
                    webViewClient?.onPageMediaFound(msg)
                    null
                }
                "nonce" -> {
                    ModaFoxGecko.noteNonce(msg.optString("n"), this@ModaFoxWebView)
                    null
                }
                "lang" -> {
                    translator.applyEarlyLanguageHint(context, msg.optString("v"))
                    null
                }
                "icons" -> {
                    if (sender.isTopLevel) handlePageIconsMessage(msg)
                    null
                }
                "vt" -> {
                    ModaFoxGecko.main.post { videoTakeoverListener?.invoke(msg) }
                    null
                }
                else -> {
                    if (msg.optString("k").startsWith("dt")) handleDevToolsMessage(msg)
                    null
                }
            }
        }
    }

    private fun handleDevToolsMessage(msg: JSONObject) {
        val kind = msg.optString("k")
        if (kind == "dtCmdRes") {
            pendingDtCmds.remove(msg.optString("id"))?.invoke(msg)
            return
        }
        if (kind.startsWith("dt")) {
            ModaFoxGecko.main.post { devToolsEventListener?.invoke(msg) }
        }
    }

    fun onExtTabBound(tabId: Int) {
        extTabId = tabId
        if (devToolsActive) {
            ModaFoxGecko.setDevToolsWatch(tabId, true, devToolsDisableCache)
            ModaFoxGecko.injectDevToolsAgent(tabId)
        }
    }

    fun resyncDevToolsWatch() {
        val id = extTabId
        if (devToolsActive && id >= 0) {
            ModaFoxGecko.setDevToolsWatch(id, true, devToolsDisableCache)
            ModaFoxGecko.injectDevToolsAgent(id)
        }
    }

    fun setDevToolsEnabled(enabled: Boolean, disableCache: Boolean, preserveLog: Boolean) {
        devToolsActive = enabled
        devToolsDisableCache = disableCache
        devToolsPreserveLog = preserveLog
        if (extTabId >= 0) {
            ModaFoxGecko.setDevToolsWatch(extTabId, enabled, disableCache)
            if (enabled) ModaFoxGecko.injectDevToolsAgent(extTabId)
        }
        val msg = if (enabled) {
            JSONObject().put("k", "dtInit").put("preserve", preserveLog)
        } else {
            JSONObject().put("k", "dtDispose")
        }
        topPort?.let { runQuietly { it.postMessage(msg) } }
    }

    fun setDevToolsDisableCache(disableCache: Boolean) {
        devToolsDisableCache = disableCache
        if (devToolsActive && extTabId >= 0) {
            ModaFoxGecko.updateDevToolsCache(extTabId, disableCache)
        }
    }

    fun evalDevTools(cmdId: String, code: String) {
        dispatchToPage(JSONObject().put("k", "dtEval").put("id", cmdId).put("code", code))
    }

    fun sendDevToolsCmd(cmd: String, payload: JSONObject = JSONObject(), callback: ((JSONObject?) -> Unit)? = null) {
        val id = if (callback != null) evalSeq.incrementAndGet().toString() else ""
        if (callback != null) {
            pendingDtCmds[id] = callback
            ModaFoxGecko.main.postDelayed({ pendingDtCmds.remove(id)?.invoke(null) }, 6000)
        }
        payload.put("k", "dtCmd").put("cmd", cmd).put("id", id)
        dispatchToPage(payload)
    }

    private fun handlePageIconsMessage(msg: JSONObject) {
        val pageUrl = msg.optString("u").trim()
        if (!pageUrl.startsWith("http://", ignoreCase = true) && !pageUrl.startsWith("https://", ignoreCase = true)) return
        val manifest = msg.optString("m").trim().takeIf { it.isNotEmpty() }
        val arr = msg.optJSONArray("i")
        val items = ArrayList<org.modafox.browser.browser.home.HomeTileIconFetcher.DomIconItem>(arr?.length() ?: 0)
        if (arr != null) {
            for (idx in 0 until arr.length()) {
                val obj = arr.optJSONObject(idx) ?: continue
                val iconUrl = obj.optString("u").trim()
                val rel = obj.optString("r").trim()
                if (iconUrl.isEmpty() || rel.isEmpty()) continue
                items.add(
                    org.modafox.browser.browser.home.HomeTileIconFetcher.DomIconItem(
                        url = iconUrl,
                        rel = rel,
                        sizes = obj.optString("s").trim().takeIf { it.isNotEmpty() },
                        type = obj.optString("t").trim().takeIf { it.isNotEmpty() }
                    )
                )
            }
        }
        org.modafox.browser.browser.home.HomeTileIconFetcher.registerDomIcons(
            context = context,
            pageUrl = pageUrl,
            items = items,
            manifestUrl = manifest,
            isPrivate = isPrivate
        )
    }

    private fun handleCall(msg: JSONObject, sender: WebExtension.MessageSender): GeckoResult<Any> {
        val result = GeckoResult<Any>()
        val iface = msg.optString("i")
        val method = msg.optString("m")
        val args = msg.optJSONArray("a") ?: JSONArray()
        if (iface in TOP_LEVEL_ONLY_BRIDGES) {
            if (!sender.isTopLevel) {
                result.complete(JSONObject())
                return result
            }
            if (iface == "ModaFoxNotificationBridge") {
                val senderHost = runCatching { android.net.Uri.parse(sender.url).host }.getOrNull()
                val pageHost = runCatching { android.net.Uri.parse(url.orEmpty()).host }.getOrNull()
                if (senderHost.isNullOrEmpty() || !senderHost.equals(pageHost, ignoreCase = true)) {
                    result.complete(JSONObject())
                    return result
                }
            }
        }
        ModaFoxGecko.bridgeExecutor.execute {
            val out = JSONObject()
            runQuietly {
                val value = invokeBridge(iface, method, args)
                if (value != null) out.put("r", value)
            }
            result.complete(out)
        }
        return result
    }

    private fun invokeBridge(iface: String, method: String, args: JSONArray): Any? {
        val target = bridges[iface] ?: return null
        val m = ModaFoxGecko.bridgeMethod(target.javaClass, method, args.length()) ?: return null
        val params = Array<Any?>(args.length()) { i ->
            val raw = args.opt(i)
            val isNull = raw == null || raw == JSONObject.NULL
            when (m.parameterTypes[i]) {
                String::class.java -> if (isNull) null else raw.toString()
                Boolean::class.javaPrimitiveType, Boolean::class.javaObjectType -> if (isNull) false else (raw as? Boolean ?: raw.toString().toBoolean())
                Int::class.javaPrimitiveType, Int::class.javaObjectType -> args.optInt(i)
                Long::class.javaPrimitiveType, Long::class.javaObjectType -> args.optLong(i)
                Double::class.javaPrimitiveType, Double::class.javaObjectType -> args.optDouble(i)
                Float::class.javaPrimitiveType, Float::class.javaObjectType -> args.optDouble(i).toFloat()
                else -> raw
            }
        }
        return m.invoke(target, *params)
    }

    fun addJavascriptInterface(obj: Any, name: String) {
        bridges[name] = obj
        ModaFoxGecko.registerInterface(name, obj)
    }

    private fun muteMessage(muted: Boolean): JSONObject =
        JSONObject().put("k", "eval").put("code", TabMediaControl.muteScript(muted)).put("id", "")

    private fun mediaScanMessage(full: Boolean): JSONObject =
        JSONObject().put("k", "mediaScan").put("full", full)

    private fun videoTakeoverEnableMessage(enabled: Boolean): JSONObject =
        JSONObject().put("k", "vt").put("cmd", "enable").put("on", enabled)

    fun setVideoTakeoverEnabled(enabled: Boolean) {
        val message = videoTakeoverEnableMessage(enabled)
        val activePorts = ArrayList(ports)
        if (activePorts.isEmpty()) {
            dispatchToPage(message)
        } else {
            activePorts.forEach { runQuietly { it.postMessage(message) } }
        }
    }

    fun sendVideoTakeover(cmd: String, arg: Any? = null, id: String? = null) {
        val message = JSONObject().put("k", "vt").put("cmd", cmd)
        if (arg != null) message.put("a", arg)
        if (id != null) message.put("id", id)
        val activePorts = ArrayList(ports)
        if (activePorts.isEmpty()) {
            dispatchToPage(message)
        } else {
            activePorts.forEach { runQuietly { it.postMessage(message) } }
        }
    }

    fun ensureVideoTakeover() {
        setVideoTakeoverEnabled(true)
    }

    fun rescanMedia() {
        val message = mediaScanMessage(true)
        ArrayList(ports).forEach { runQuietly { it.postMessage(message) } }
    }

    fun setAudioMuted(muted: Boolean) {
        audioState.muted = muted
        MediaPlaybackController.applyNativeMute(this, muted)
        val message = muteMessage(muted)
        ArrayList(ports).forEach { runQuietly { it.postMessage(message) } }
    }

    fun reapplyAudioMute() {
        if (audioState.muted) MediaPlaybackController.applyNativeMute(this, true)
    }

    fun onMediaIdle() {
        if (!destroyed && session.isOpen && (paused || !isAttachedToWindow)) deactivateSession()
    }

    fun evaluateJavascript(script: String, callback: ((String?) -> Unit)?) {
        val id = if (callback != null) evalSeq.incrementAndGet().toString() else ""
        if (callback != null) {
            pendingEval[id] = callback
            ModaFoxGecko.main.postDelayed({ pendingEval.remove(id)?.invoke(null) }, 5000)
        }
        dispatchToPage(JSONObject().put("k", "eval").put("code", script).put("id", id))
    }

    fun applyColorFilter(cfx: JSONObject) {
        dispatchToPage(JSONObject().put("k", "cfx").put("cfx", cfx))
    }

    fun broadcastScript(script: String) {
        val message = JSONObject().put("k", "eval").put("code", script).put("id", "")
        ArrayList(ports).forEach { runQuietly { it.postMessage(message) } }
    }

    fun queryVideoSize(callback: (String?) -> Unit) {
        val id = evalSeq.incrementAndGet().toString()
        pendingEval[id] = callback
        ModaFoxGecko.main.postDelayed({ pendingEval.remove(id)?.invoke(null) }, 5000)
        dispatchToPage(JSONObject().put("k", "videoSize").put("id", id))
    }

    fun queryLinkText(callback: (String?) -> Unit) {
        val id = evalSeq.incrementAndGet().toString()
        pendingEval[id] = callback
        ModaFoxGecko.main.postDelayed({ pendingEval.remove(id)?.invoke(null) }, 1500)
        dispatchToPage(JSONObject().put("k", "linkText").put("id", id))
    }

    fun extractReaderContent(callback: (String?) -> Unit) {
        val id = evalSeq.incrementAndGet().toString()
        pendingEval[id] = callback
        ModaFoxGecko.main.postDelayed({ pendingEval.remove(id)?.invoke(null) }, 8000)
        dispatchToPage(JSONObject().put("k", "reader").put("id", id))
    }

    fun findInPage(query: String, flags: Int, callback: (GeckoSession.FinderResult?) -> Unit) {
        if (destroyed || !session.isOpen) {
            callback(null)
            return
        }
        session.finder.find(query, flags).accept(
            { result -> ModaFoxGecko.main.post { callback(result) } },
            { ModaFoxGecko.main.post { callback(null) } }
        )
    }

    fun clearFind() {
        if (destroyed || !session.isOpen) return
        session.finder.clear()
    }

    fun setFindDisplay(dimPage: Boolean) {
        if (destroyed || !session.isOpen) return
        var flags = GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL or GeckoSession.FINDER_DISPLAY_DRAW_LINK_OUTLINE
        if (dimPage) flags = flags or GeckoSession.FINDER_DISPLAY_DIM_PAGE
        session.finder.setDisplayFlags(flags)
    }

    fun scanPage(query: String, regex: Boolean, matchCase: Boolean, wholeWord: Boolean, callback: (String?) -> Unit) {
        val id = evalSeq.incrementAndGet().toString()
        pendingEval[id] = callback
        ModaFoxGecko.main.postDelayed({ pendingEval.remove(id)?.invoke(null) }, 8000)
        dispatchToPage(
            JSONObject().put("k", "find").put("id", id).put("q", query)
                .put("regex", regex).put("mc", matchCase).put("ww", wholeWord)
        )
    }

    fun selectScanned(index: Int, callback: (Boolean) -> Unit) {
        val id = evalSeq.incrementAndGet().toString()
        pendingEval[id] = { callback(it == "1") }
        ModaFoxGecko.main.postDelayed({ pendingEval.remove(id)?.invoke(null) }, 5000)
        dispatchToPage(JSONObject().put("k", "findGo").put("id", id).put("i", index))
    }

    fun clearScanned() {
        dispatchToPage(JSONObject().put("k", "findClear"))
    }

    private fun dispatchToPage(msg: JSONObject) {
        val port = topPort
        if (port != null) {
            port.postMessage(msg)
        } else {
            if (queuedEvals.size >= 20) queuedEvals.removeAt(0)
            queuedEvals.add(msg)
        }
    }

    fun loadUrl(url: String, bypassCache: Boolean = false) {
        if (!destroyed) doLoad(url, bypassCache)
    }

    fun runBookmarklet(url: String) {
        val scriptUrl = url.trim()
        if (destroyed || !session.isOpen || homeShown || isModaFoxHomeUrl(currentUrl)) return
        if (!scriptUrl.startsWith("javascript:", ignoreCase = true)) return
        session.loadUri(scriptUrl)
    }

    fun serializedSessionState(): String? {
        if (isPrivate || destroyed || homeShown || localDocumentDisplayUrl != null || isModaFoxHomeUrl(currentUrl)) return null
        val serialized = runCatching { lastSessionState?.toString() }.getOrNull() ?: return null
        return serialized.takeIf { it.isNotBlank() && it.length <= MAX_SESSION_STATE_CHARS }
    }

    fun restoreSessionState(serializedState: String, fallbackUrl: String) {
        if (destroyed) return
        if (isModaFoxHomeUrl(fallbackUrl)) {
            showHome()
            return
        }
        val parsed = runCatching { GeckoSession.SessionState.fromString(serializedState) }.getOrNull()
        if (parsed == null) {
            doLoad(fallbackUrl)
            return
        }
        clearNetworkRetryWatcher()
        htmlDataUri = null
        localDocumentDisplayUrl = null
        localDocumentSourceUri = null
        allowedContentUri = null
        awaitingLocalDataUri = false
        homeShown = false
        lastFailedUrl = null
        crashRestoreState = null
        rawUrl = null
        progress = 0
        lastSessionState = parsed
        awaitingRealLoad = true
        if (!pagePainted) showCover()
        ensureOpen()
        session.restoreState(parsed)
    }

    fun loadUrl(url: String, headers: Map<String, String>) = loadUrl(url)

    fun loadUrlDeferred(url: String) {
        ModaFoxGecko.main.post { loadUrl(url) }
    }

    fun loadHtml(html: String, fragment: String? = null) {
        ModaFoxGecko.whenReady {
            if (destroyed) return@whenReady
            ensureOpen()
            val encoded = Base64.encodeToString(html.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val uri = ERROR_PAGE_PREFIX + encoded
            htmlDataUri = uri
            session.load(GeckoSession.Loader().uri(if (fragment.isNullOrEmpty()) uri else "$uri#$fragment"))
        }
    }

    fun updateHtmlFragment(fragment: String) {
        ModaFoxGecko.whenReady {
            val base = htmlDataUri ?: return@whenReady
            if (destroyed || !session.isOpen) return@whenReady
            session.load(GeckoSession.Loader().uri("$base#$fragment").flags(GeckoSession.LOAD_FLAGS_REPLACE_HISTORY))
        }
    }

    fun prepareLocalDocument(displayName: String) {
        if (destroyed) return
        clearNetworkRetryWatcher()
        htmlDataUri = null
        homeShown = false
        lastFailedUrl = null
        crashRestoreState = null
        awaitingRealLoad = true
        val displayUrl = "file:///$displayName"
        localDocumentDisplayUrl = displayUrl
        currentUrl = displayUrl
        currentTitle = displayName
        if (!pagePainted) showCover()
        ensureOpen()
    }

    fun loadLocalDocument(payload: org.modafox.browser.browser.localfile.LocalFilePayload) {
        if (destroyed) return
        clearNetworkRetryWatcher()
        htmlDataUri = null
        homeShown = false
        lastFailedUrl = null
        crashRestoreState = null
        awaitingRealLoad = true
        val displayUrl = "file:///${payload.displayName}"
        localDocumentDisplayUrl = displayUrl
        currentUrl = displayUrl
        currentTitle = payload.displayName
        when (payload) {
            is org.modafox.browser.browser.localfile.LocalFilePayload.DirectUri -> {
                allowedContentUri = if (payload.isContentUri) payload.uri else null
                localDocumentSourceUri = payload.uri
                awaitingLocalDataUri = false
            }
            is org.modafox.browser.browser.localfile.LocalFilePayload.SandboxedData -> {
                allowedContentUri = null
                localDocumentSourceUri = null
                awaitingLocalDataUri = true
            }
        }
        if (!pagePainted) showCover()
        ensureOpen()
        when (payload) {
            is org.modafox.browser.browser.localfile.LocalFilePayload.DirectUri -> {
                session.settings.allowJavascript = settings.javaScriptEnabled
                session.load(
                    GeckoSession.Loader()
                        .uri(payload.uri)
                        .flags(GeckoSession.LOAD_FLAGS_EXTERNAL)
                )
            }
            is org.modafox.browser.browser.localfile.LocalFilePayload.SandboxedData -> {
                val disableJs = payload.mimeType in setOf(
                    "image/svg+xml",
                    "application/xml",
                    "text/xml",
                    "application/json"
                )
                session.settings.allowJavascript = if (disableJs) false else settings.javaScriptEnabled
                session.load(GeckoSession.Loader().data(payload.bytes, payload.mimeType))
            }
        }
    }

    private fun doLoad(url: String, bypassCache: Boolean = false) {
        session.settings.allowJavascript = settings.javaScriptEnabled
        clearNetworkRetryWatcher()
        htmlDataUri = null
        localDocumentDisplayUrl = null
        localDocumentSourceUri = null
        allowedContentUri = null
        awaitingLocalDataUri = false
        if (isModaFoxHomeUrl(url)) {
            showHome()
            return
        }
        homeShown = false
        lastFailedUrl = null
        crashRestoreState = null
        awaitingRealLoad = true
        if (!pagePainted) showCover()
        ensureOpen()
        if (bypassCache) {
            session.load(GeckoSession.Loader().uri(url).flags(GeckoSession.LOAD_FLAGS_BYPASS_CACHE))
        } else {
            session.loadUri(url)
        }
    }

    private fun clearNetworkRetryWatcher() {
        val cb = networkRetryCallback ?: return
        networkRetryCallback = null
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        runQuietly { manager.unregisterNetworkCallback(cb) }
    }

    private fun scheduleNetworkRetryWatcher(targetUrl: String, wasOffline: Boolean) {
        clearNetworkRetryWatcher()
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            @Volatile private var sawDrop = wasOffline
            @Volatile private var triggered = false

            private fun maybeReload(caps: NetworkCapabilities?) {
                if (triggered || !sawDrop || caps == null) return
                val ready = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (!ready) return
                triggered = true
                ModaFoxGecko.main.postDelayed({
                    if (!destroyed && lastFailedUrl == targetUrl &&
                        (currentUrl == null || currentUrl?.startsWith(ERROR_PAGE_PREFIX) == true || rawUrl?.startsWith(ERROR_PAGE_PREFIX) == true)
                    ) {
                        clearNetworkRetryWatcher()
                        loadUrl(targetUrl)
                    }
                }, 350L)
            }

            override fun onLost(network: Network) {
                sawDrop = true
            }

            override fun onAvailable(network: Network) {
                maybeReload(runCatching { manager.getNetworkCapabilities(network) }.getOrNull())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                maybeReload(networkCapabilities)
            }
        }
        networkRetryCallback = callback
        runCatching { manager.registerNetworkCallback(request, callback) }
            .onFailure { networkRetryCallback = null }
    }

    private fun showHome() {
        clearNetworkRetryWatcher()
        localDocumentDisplayUrl = null
        localDocumentSourceUri = null
        allowedContentUri = null
        awaitingLocalDataUri = false
        homeShown = true
        pagePainted = false
        awaitingRealLoad = false
        progress = 100
        currentUrl = MODAFOX_HOME_URL
        rawUrl = "about:blank"
        currentTitle = context.getString(R.string.new_tab)
        lastFailedUrl = null
        if (session.isOpen) {
            homeInSessionHistory = true
            session.loadUri("about:blank")
        }
        ModaFoxGecko.main.post {
            if (destroyed) return@post
            webViewClient?.onPageStarted(this, MODAFOX_HOME_URL)
            webChromeClient?.onReceivedTitle(this, currentTitle.orEmpty())
            webChromeClient?.onProgressChanged(this, 100)
            webViewClient?.onPageFinished(this, MODAFOX_HOME_URL)
        }
    }

    fun reload(bypassCache: Boolean = false) {
        if (isModaFoxHomeUrl(currentUrl)) return
        clearNetworkRetryWatcher()
        if (recoverIfNeeded()) return
        if (destroyed || !session.isOpen) return
        if (restoreAfterCrash()) return
        if (bypassCache) session.reload(org.mozilla.geckoview.GeckoSession.LOAD_FLAGS_BYPASS_CACHE) else session.reload()
    }

    fun stopLoading() {
        if (!destroyed && session.isOpen) session.stop()
    }

    fun canGoBack(): Boolean = canGoBackState
    fun canGoForward(): Boolean = canGoForwardState
    fun goBack() {
        if (!destroyed && session.isOpen) session.goBack()
    }

    fun goForward() {
        if (!destroyed && session.isOpen) session.goForward()
    }

    fun backHistoryItems(): List<TabHistoryItem> {
        val current = historyCurrentIndex
        if (current <= 0 || historyEntries.isEmpty()) return emptyList()
        return historyEntries.subList(0, minOf(current, historyEntries.size)).asReversed()
    }

    fun forwardHistoryItems(): List<TabHistoryItem> {
        val current = historyCurrentIndex
        if (current < 0 || current >= historyEntries.lastIndex) return emptyList()
        return historyEntries.subList(current + 1, historyEntries.size)
    }

    fun goToHistoryIndex(index: Int) {
        if (!destroyed && session.isOpen && index in historyEntries.indices) {
            session.gotoHistoryIndex(index)
        }
    }

    fun pauseTimers() {}
    fun resumeTimers() {}

    fun onResume() {
        if (destroyed) return
        paused = false
        ModaFoxGecko.setForeground(this)
        if (recoverIfNeeded()) return
        if (!session.isOpen) return
        activateSession()
    }

    fun onPause() {
        paused = true
        ModaFoxGecko.clearForeground(this)
        if (destroyed || !session.isOpen) return
        session.setFocused(false)
        if (!isMediaPlaying) deactivateSession()
    }

    fun onBackground() {
        ModaFoxGecko.clearForeground(this)
        if (destroyed || !session.isOpen) return
        session.setFocused(false)
    }

    private fun activateSession() {
        sessionDeactivated = false
        session.setActive(true)
        session.setFocused(true)
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH)
    }

    private fun deactivateSession() {
        if (sessionDeactivated) return
        sessionDeactivated = true
        session.setActive(false)
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
    }

    fun setLoadingBackground(color: Int, enabled: Boolean) {
        loadingBackground = color
        coverEnabled = enabled
        if (!enabled) hideCover()
        cover.setBackgroundColor(color)
        setBackgroundColor(color)
        geckoView.setBackgroundColor(color)
        if (!surfaceComposited) coverSurface()
        if (enabled && color != 0 && initialCoverPending) {
            initialCoverPending = false
            showCover()
            removeCallbacks(hideCoverRunnable)
            postDelayed(hideCoverRunnable, 10000)
        }
    }

    private fun coverSurface() {
        if (destroyed || loadingBackground == 0) return
        surfaceComposited = false
        runQuietly { geckoView.coverUntilFirstPaint(loadingBackground) }
    }

    private fun showCover() {
        if (destroyed || !coverEnabled || loadingBackground == 0) return
        removeCallbacks(hideCoverRunnable)
        cover.animate().cancel()
        cover.alpha = 1f
        cover.visibility = android.view.View.VISIBLE
        postDelayed(hideCoverRunnable, 4000)
    }

    private fun hideCover() {
        removeCallbacks(hideCoverRunnable)
        if (cover.visibility != android.view.View.VISIBLE) return
        cover.animate().cancel()
        cover.animate().alpha(0f).setDuration(120).withEndAction {
            cover.visibility = android.view.View.GONE
            cover.alpha = 1f
        }.start()
    }

    val isSuspended: Boolean
        get() = !destroyed && !homeShown && (recoveryPending || (!session.isOpen && !neverOpened))

    fun canHibernate(force: Boolean = false): Boolean =
        !destroyed && !isPrivate && session.isOpen && !recoveryPending &&
            lastSessionState != null && progress >= 100 && (force || !isAttachedToWindow) && !isMediaPlaying

    fun canSuspend(force: Boolean = false): Boolean {
        if (destroyed || isPrivate || !session.isOpen || recoveryPending || isMediaPlaying) return false
        if (!force && isAttachedToWindow) return false
        val target = currentUrl
        return !target.isNullOrBlank() && !isModaFoxHomeUrl(target)
    }

    fun hibernate(force: Boolean = false): Boolean {
        if (!canHibernate(force)) return false
        return performSuspend()
    }

    fun suspendTab(force: Boolean = false): Boolean {
        if (!canSuspend(force)) return false
        return performSuspend()
    }

    private fun performSuspend(): Boolean {
        translator.captureForSuspend()
        recoveryPending = true
        pagePainted = false
        topPort = null
        ports.clear()
        queuedEvals.clear()
        ModaFoxGecko.clearForeground(this)
        MediaPlaybackController.onViewReleased(this)
        runQuietly { geckoView.releaseSession() }
        runQuietly { session.close() }
        return true
    }

    fun clearHistory() {
        if (destroyed || !session.isOpen) return
        session.purgeHistory()
    }

    fun clearCache(includeDiskFiles: Boolean = true) {
        if (!isPrivate) ModaFoxGecko.clearCache()
    }

    fun applyUserAgentOverride(userAgent: String?) {
        if (destroyed) return
        session.settings.userAgentOverride = userAgent
    }

    fun applyDesktopMode(enabled: Boolean) {
        session.settings.userAgentMode =
            if (enabled) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
        session.settings.viewportMode =
            if (enabled) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
    }

    fun captureBitmap(callback: (Bitmap?) -> Unit) {
        val result = runCatching { geckoView.capturePixels() }.getOrNull()
        if (result == null) {
            callback(null)
            return
        }
        result.accept({ bmp -> callback(bmp) }, { callback(null) })
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        clearNetworkRetryWatcher()
        removeCallbacks(hideCoverRunnable)
        ModaFoxGecko.main.removeCallbacks(detachDeactivateRunnable)
        pendingEval.clear()
        pendingDtCmds.clear()
        queuedEvals.clear()
        if (devToolsActive && extTabId >= 0) {
            ModaFoxGecko.setDevToolsWatch(extTabId, false, false)
        }
        devToolsActive = false
        devToolsEventListener = null
        pendingPopups.toList().forEach { it.decline() }
        pendingPopups.clear()
        ports.clear()
        topPort = null
        bridges.clear()
        sessionStateChangeHandler = null
        lastSessionState = null
        localDocumentDisplayUrl = null
        localDocumentSourceUri = null
        allowedContentUri = null
        awaitingLocalDataUri = false
        MediaPlaybackController.onViewReleased(this)
        org.modafox.browser.extensions.ModaFoxExtensions.onSessionDestroyed(session)
        ModaFoxGecko.clearForeground(this)
        ModaFoxGecko.unregisterView(this)
        runQuietly { geckoView.releaseSession() }
        runQuietly { session.close() }
        runQuietly {
            session.contentDelegate = null
            session.navigationDelegate = null
            session.historyDelegate = null
            session.progressDelegate = null
            session.permissionDelegate = null
            session.promptDelegate = null
            session.scrollDelegate = null
            session.mediaSessionDelegate = null
            session.selectionActionDelegate = null
            session.translationsSessionDelegate = null
        }
        webViewClient = null
        webChromeClient = null
        downloadListener = null
        contextMenuListener = null
        scrollListener = null
        htmlDataUri = null
        dragScrollListener = null
        touchObserver = null
        selectPromptHandler = null
        clipboardPermissionHandler = null
        clipboardDismissHandler = null
        findRequestHandler = null
        removeAllViews()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ModaFoxGecko.main.removeCallbacks(detachDeactivateRunnable)
        coverSurface()
        paused = false
        if (!destroyed && !(isWindowActive() && recoverIfNeeded()) && session.isOpen) {
            activateSession()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == android.view.View.VISIBLE && isAttachedToWindow) recoverIfNeeded()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        ModaFoxGecko.main.removeCallbacks(detachDeactivateRunnable)
        if (!destroyed && session.isOpen) ModaFoxGecko.main.postDelayed(detachDeactivateRunnable, DETACH_DEACTIVATE_DELAY_MS)
    }

    private var dynamicToolbarMaxHeight = 0
    private var dynamicToolbarClipping = 0

    fun setDynamicToolbar(maxHeight: Int, clipping: Int) {
        val max = maxHeight.coerceAtLeast(0)
        val clip = clipping.coerceIn(-max, 0)
        if (max != dynamicToolbarMaxHeight) {
            dynamicToolbarMaxHeight = max
            dynamicToolbarClipping = 0
            runQuietly { geckoView.setDynamicToolbarMaxHeight(max) }
        }
        if (clip != dynamicToolbarClipping) {
            dynamicToolbarClipping = clip
            runQuietly { geckoView.setVerticalClipping(clip) }
        }
    }

    override fun canScrollVertically(direction: Int): Boolean =
        if (direction < 0) scrollYValue > 0 else true

    fun pullToRefreshVerdict(downTime: Long): Boolean? =
        if (downTime == touchDownTime) touchPullAllowed else null

    private fun allowsPullToRefresh(detail: PanZoomController.InputResultDetail): Boolean {
        if ((detail.scrollableDirections() and PanZoomController.SCROLLABLE_FLAG_TOP) != 0) return false
        return when (detail.handledResult()) {
            PanZoomController.INPUT_RESULT_HANDLED ->
                (detail.overscrollDirections() and PanZoomController.OVERSCROLL_FLAG_VERTICAL) != 0
            PanZoomController.INPUT_RESULT_UNHANDLED -> true
            else -> false
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        touchObserver?.invoke(ev)
        trackDragScroll(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun allowsDragScroll(detail: PanZoomController.InputResultDetail): Boolean {
        if (detail.handledResult() != PanZoomController.INPUT_RESULT_HANDLED) return false
        val vertical = PanZoomController.SCROLLABLE_FLAG_TOP or PanZoomController.SCROLLABLE_FLAG_BOTTOM
        return (detail.scrollableDirections() and vertical) != 0
    }

    private fun trackDragScroll(ev: MotionEvent) {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragPointerId = ev.getPointerId(0)
                dragStartY = ev.rawY
                dragLastY = ev.rawY
                dragging = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> dragPointerId = MotionEvent.INVALID_POINTER_ID
            MotionEvent.ACTION_MOVE -> {
                if (dragPointerId == MotionEvent.INVALID_POINTER_ID || ev.pointerCount != 1 || ev.getPointerId(0) != dragPointerId) return
                val y = ev.rawY
                if (!dragging) {
                    if (kotlin.math.abs(y - dragStartY) < dragTouchSlop) return
                    dragging = true
                    dragLastY = y
                    return
                }
                val delta = (dragLastY - y).toInt()
                if (delta == 0) return
                dragLastY -= delta
                if (dragScrollAllowed != false) dragScrollListener?.invoke(delta)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragPointerId = MotionEvent.INVALID_POINTER_ID
                dragging = false
            }
        }
    }

    private fun mapUrl(raw: String?): String? {
        if (raw == null) return null
        rawUrl = raw
        if (raw == "about:blank") return if (homeShown || homeInSessionHistory) MODAFOX_HOME_URL else null
        if (raw.startsWith(ERROR_PAGE_PREFIX) && lastFailedUrl != null) return lastFailedUrl
        localDocumentDisplayUrl?.let { displayUrl ->
            val baseRaw = raw.substringBefore('#')
            if (awaitingLocalDataUri && raw.startsWith("data:", ignoreCase = true)) {
                awaitingLocalDataUri = false
                localDocumentSourceUri = baseRaw
                return displayUrl
            }
            if (baseRaw == allowedContentUri?.substringBefore('#') ||
                baseRaw == localDocumentSourceUri?.substringBefore('#')
            ) {
                return displayUrl
            }
            localDocumentDisplayUrl = null
            localDocumentSourceUri = null
            allowedContentUri = null
            awaitingLocalDataUri = false
        }
        return raw
    }

    var trackingPermission: GeckoSession.PermissionDelegate.ContentPermission? = null
        private set

    val hasTrackingProtectionException: Boolean
        get() = trackingPermission?.value == GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW

    fun applyTrackingProtection() {
        runQuietly { session.settings.useTrackingProtection = ModaFoxGecko.blocksTrackingContent(isPrivate) }
    }

    fun loadContentBlockingLog(onResult: (List<ContentBlockingController.LogEntry>) -> Unit) {
        val result = runCatching { ModaFoxGecko.runtime.contentBlockingController.getLog(session) }.getOrNull()
        if (result == null) {
            onResult(emptyList())
            return
        }
        result.accept({ onResult(it.orEmpty()) }, { onResult(emptyList()) })
    }

    fun setTrackingProtectionException(exception: Boolean): Boolean {
        val permission = trackingPermission ?: return false
        val value = if (exception) {
            GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
        } else {
            GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
        }
        return runCatching { ModaFoxGecko.runtime.storageController.setPermission(permission, value) }.isSuccess
    }

    private val historyDelegate = object : GeckoSession.HistoryDelegate {
        override fun onHistoryStateChange(
            session: GeckoSession,
            historyList: GeckoSession.HistoryDelegate.HistoryList
        ) {
            val current = historyList.currentIndex
            val homeLabel = context.getString(R.string.new_tab)
            val items = ArrayList<TabHistoryItem>(historyList.size)
            for (i in 0 until historyList.size) {
                val item = historyList[i]
                val raw = item.uri
                val isHomeEntry = raw == "about:blank" && homeInSessionHistory
                val mappedUrl = if (isHomeEntry) MODAFOX_HOME_URL else raw
                val title = when {
                    isHomeEntry -> homeLabel
                    !item.title.isNullOrBlank() -> item.title.trim()
                    else -> mappedUrl
                }
                items.add(TabHistoryItem(index = i, title = title, url = mappedUrl))
            }
            historyEntries = items
            historyCurrentIndex = current
            webViewClient?.onNavigationStateChanged(this@ModaFoxWebView)
        }
    }

    private val navigationDelegate = object : GeckoSession.NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: List<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            if (url == "about:blank" && (awaitingRealLoad || recoveryPending || !session.isOpen)) return
            if (url != null && url != "about:blank") {
                awaitingRealLoad = false
                homeShown = false
            } else if (url == "about:blank" && homeInSessionHistory) {
                homeShown = true
                currentTitle = context.getString(R.string.new_tab)
                webChromeClient?.onReceivedTitle(this@ModaFoxWebView, currentTitle.orEmpty())
            }
            val mapped = mapUrl(url) ?: return
            trackingPermission = perms.firstOrNull { it.permission == GeckoSession.PermissionDelegate.PERMISSION_TRACKING }
            currentUrl = mapped
            webViewClient?.doUpdateVisitedHistory(this@ModaFoxWebView, mapped)
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            if (canGoBackState != canGoBack) {
                canGoBackState = canGoBack
                webViewClient?.onNavigationStateChanged(this@ModaFoxWebView)
            }
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            if (canGoForwardState != canGoForward) {
                canGoForwardState = canGoForward
                webViewClient?.onNavigationStateChanged(this@ModaFoxWebView)
            }
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            if (crashRestoreState != null && request.uri == lastFailedUrl &&
                request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_CURRENT
            ) {
                ModaFoxGecko.main.post { restoreAfterCrash() }
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
            if (request.hasUserGesture &&
                isAttachedToWindow &&
                request.uri.startsWith("https://", ignoreCase = true) &&
                org.modafox.browser.extensions.ModaFoxExtensions.isXpiUrl(request.uri) &&
                org.modafox.browser.extensions.ModaFoxExtensions.installFromWeb(request.uri)
            ) {
                return GeckoResult.fromValue(AllowOrDeny.DENY)
            }
            if (request.target == GeckoSession.NavigationDelegate.TARGET_WINDOW_NEW) {
                if (isLocalDocument) {
                    val s = Uri.parse(request.uri).scheme?.lowercase()
                    if (s != "http" && s != "https") return GeckoResult.fromValue(AllowOrDeny.DENY)
                }
                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            }
            val client = webViewClient ?: return GeckoResult.fromValue(AllowOrDeny.ALLOW)
            val deny = runCatching {
                client.shouldOverrideUrlLoading(
                    this@ModaFoxWebView,
                    Uri.parse(request.uri),
                    request.isRedirect,
                    request.hasUserGesture,
                    request.isDirectNavigation
                )
            }.getOrDefault(false)
            return GeckoResult.fromValue(if (deny) AllowOrDeny.DENY else AllowOrDeny.ALLOW)
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val chrome = webChromeClient ?: return GeckoResult.fromValue(null)
            val targetUri = uri.ifBlank { "about:blank" }
            if (destroyed || !chrome.acceptsNewWindow(targetUri)) return GeckoResult.fromValue(null)
            val trusted = org.modafox.browser.extensions.ModaFoxExtensions.hasRequestBlocker(isPrivate)
            val (popup, result) = createPopupWindow(targetUri, skipPrompt = trusted)
            chrome.onPopupWindow(popup)
            return result
        }

        override fun onLoadError(session: GeckoSession, uri: String?, error: WebRequestError): GeckoResult<String>? {
            val target = uri ?: return null
            val parsed = Uri.parse(target)
            val lookup = error.code == WebRequestError.ERROR_UNKNOWN_HOST
            if (webViewClient?.onReceivedError(this@ModaFoxWebView, parsed, lookup) == true) return null
            lastFailedUrl = target
            if (ModaFoxErrorPage.shouldAutoRetryOnNetwork(context, error)) {
                val offlineNow = ModaFoxErrorPage.isOfflineNow(context) || error.code == WebRequestError.ERROR_OFFLINE
                scheduleNetworkRetryWatcher(target, offlineNow)
            } else {
                clearNetworkRetryWatcher()
            }
            return GeckoResult.fromValue(ModaFoxErrorPage.build(context, target, error, isPrivate))
        }
    }

    private val progressDelegate = object : GeckoSession.ProgressDelegate {
        override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
            lastSessionState = sessionState
            if (!isPrivate) sessionStateChangeHandler?.invoke()
        }

        override fun onPageStart(session: GeckoSession, url: String) {
            if (url == "about:blank" && (awaitingRealLoad || recoveryPending || !session.isOpen)) return
            if (url == "about:blank" && homeInSessionHistory) {
                homeShown = true
            } else if (url != "about:blank") {
                homeShown = false
            }
            progress = 0
            translator.reset()
            if (url.startsWith(ERROR_PAGE_PREFIX)) hideCover() else if (url != "about:blank" && !isModaFoxHomeUrl(url) && !pagePainted) showCover()
            if (!url.startsWith(ERROR_PAGE_PREFIX)) {
                lastFailedUrl = null
                clearNetworkRetryWatcher()
            }
            val mapped = mapUrl(url) ?: return
            webViewClient?.onPageStarted(this@ModaFoxWebView, mapped)
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            if ((awaitingRealLoad && (rawUrl.isNullOrEmpty() || rawUrl == "about:blank" || currentUrl.isNullOrEmpty() || isModaFoxHomeUrl(currentUrl))) || recoveryPending || !session.isOpen) return
            awaitingRealLoad = false
            progress = 100
            if (!isModaFoxHomeUrl(currentUrl)) hideCover()
            webChromeClient?.onProgressChanged(this@ModaFoxWebView, 100)
            val completedUrl = currentUrl.orEmpty()
            if (success && !isPrivate && !isModaFoxHomeUrl(completedUrl)) {
                org.modafox.browser.sync.ModaFoxSync.recordPageVisit(profileId, completedUrl, currentTitle)
            }
            webViewClient?.onPageFinished(this@ModaFoxWebView, completedUrl)
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            if (awaitingRealLoad && (rawUrl.isNullOrEmpty() || rawUrl == "about:blank")) return
            this@ModaFoxWebView.progress = progress
            webChromeClient?.onProgressChanged(this@ModaFoxWebView, progress)
        }

        override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) {
            isSecure = securityInfo.isSecure
            this@ModaFoxWebView.securityInfo = securityInfo
        }
    }

    private val mediaDelegate = object : MediaSession.Delegate {
        override fun onActivated(session: GeckoSession, mediaSession: MediaSession) {
            MediaPlaybackController.onActivated(this@ModaFoxWebView, mediaSession)
        }

        override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
            MediaPlaybackController.onDeactivated(this@ModaFoxWebView)
        }

        override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) {
            MediaPlaybackController.onMetadata(this@ModaFoxWebView, mediaSession, meta.title, meta.artist, meta.album, meta.artwork)
        }

        override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) {
            MediaPlaybackController.onFeatures(this@ModaFoxWebView, mediaSession, features)
        }

        override fun onPlay(session: GeckoSession, mediaSession: MediaSession) {
            MediaPlaybackController.onPlay(this@ModaFoxWebView, mediaSession)
        }

        override fun onPause(session: GeckoSession, mediaSession: MediaSession) {
            MediaPlaybackController.onPause(this@ModaFoxWebView, mediaSession)
        }

        override fun onStop(session: GeckoSession, mediaSession: MediaSession) {
            MediaPlaybackController.onPause(this@ModaFoxWebView, mediaSession)
        }

        override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) {
            MediaPlaybackController.onPositionState(this@ModaFoxWebView, mediaSession, state.duration, state.position, state.playbackRate)
        }
    }

    private val scrollDelegate = object : GeckoSession.ScrollDelegate {
        override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
            val old = scrollYValue
            scrollYValue = scrollY
            scrollListener?.invoke(scrollY, old)
        }
    }

    private val contentDelegate = object : GeckoSession.ContentDelegate {
        override fun onFirstComposite(session: GeckoSession) {
            surfaceComposited = true
        }

        override fun onFirstContentfulPaint(session: GeckoSession) {
            if (!isModaFoxHomeUrl(currentUrl)) {
                pagePainted = true
                hideCover()
            }
        }

        override fun onTitleChange(session: GeckoSession, title: String?) {
            if (isModaFoxHomeUrl(currentUrl)) return
            currentTitle = title.orEmpty()
            webChromeClient?.onReceivedTitle(this@ModaFoxWebView, currentTitle.orEmpty())
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            if (fullScreen) {
                webChromeClient?.onShowCustomView(this@ModaFoxWebView, CustomViewCallback { session.exitFullScreen() })
            } else {
                webChromeClient?.onHideCustomView()
            }
        }

        override fun onContextMenu(
            session: GeckoSession,
            screenX: Int,
            screenY: Int,
            element: GeckoSession.ContentDelegate.ContextElement
        ) {
            contextMenuListener?.invoke(
                ContextMenuInfo(element.type, element.linkUri, element.srcUri, element.title, element.altText)
            )
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            val headers = response.headers
            fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value
            if (org.modafox.browser.downloads.ResponseDownloads.isInline(response.uri) &&
                (response.body != null || !response.uri.startsWith("blob:", true))
            ) {
                if (!org.modafox.browser.downloads.ResponseDownloads.save(context, response)) {
                    android.widget.Toast.makeText(context, R.string.download_response_failed, android.widget.Toast.LENGTH_SHORT).show()
                }
                return
            }
            if (isAttachedToWindow &&
                response.uri.startsWith("https://", ignoreCase = true) &&
                org.modafox.browser.extensions.ModaFoxExtensions.isXpiMime(
                    header("Content-Type")?.substringBefore(';')?.trim(),
                    header("Content-Disposition"),
                    response.uri
                ) && org.modafox.browser.extensions.ModaFoxExtensions.installFromWebResponse(response)
            ) return
            runQuietly { response.body?.close() }
            downloadListener?.onDownloadStart(
                response.uri,
                settings.userAgentString,
                header("Content-Disposition"),
                header("Content-Type")?.substringBefore(';')?.trim(),
                header("Content-Length")?.toLongOrNull() ?: -1L
            )
        }

        override fun onCloseRequest(session: GeckoSession) {
            webChromeClient?.onCloseWindow()
        }

        override fun onCrash(session: GeckoSession) {
            org.modafox.browser.crash.GeckoCrashReports.onContentProcessGone(context, killed = false)
            markForRecovery()
        }

        override fun onKill(session: GeckoSession) {
            org.modafox.browser.crash.GeckoCrashReports.onContentProcessGone(context, killed = true)
            markForRecovery()
        }
    }

    private fun isWindowActive(): Boolean =
        isAttachedToWindow && windowVisibility == android.view.View.VISIBLE

    private fun markForRecovery() {
        if (destroyed) return
        val now = android.os.SystemClock.elapsedRealtime()
        while (recentCrashes.isNotEmpty() && now - recentCrashes.first() > CRASH_LOOP_WINDOW_MS) {
            recentCrashes.removeFirst()
        }
        recentCrashes.addLast(now)
        crashLoop = recentCrashes.size > MAX_AUTO_RECOVERIES
        recoveryPending = true
        ModaFoxGecko.main.post {
            if (!destroyed && recoveryPending && isWindowActive()) recoverNow()
        }
    }

    private fun reopenSession() {
        neverOpened = false
        pagePainted = false
        sessionDeactivated = false
        runQuietly { geckoView.releaseSession() }
        if (!session.isOpen) session.open(ModaFoxGecko.runtime)
        geckoView.setSession(session)
        coverSurface()
        extensionAttached = false
        ModaFoxGecko.registerView(this)
        org.modafox.browser.extensions.ModaFoxExtensions.onSessionReopened(session)
        if (isWindowActive() && !paused) activateSession()
    }

    private fun recoverNow() {
        if (destroyed) return
        recoveryPending = false
        reopenSession()
        val target = currentUrl
        if (!target.isNullOrEmpty() && !isModaFoxHomeUrl(target)) showCover()
        val state = lastSessionState
        if (crashLoop && !target.isNullOrEmpty() && !isModaFoxHomeUrl(target)) {
            crashLoop = false
            showCrashedPage(target, state)
            activateSession()
            return
        }
        crashLoop = false
        awaitingRealLoad = !(target.isNullOrEmpty() || isModaFoxHomeUrl(target))
        when {
            target.isNullOrEmpty() || isModaFoxHomeUrl(target) -> session.loadUri("about:blank")
            state != null -> session.restoreState(state)
            else -> session.loadUri(target)
        }
        activateSession()
    }

    private fun showCrashedPage(target: String, state: GeckoSession.SessionState?) {
        crashRestoreState = state
        lastFailedUrl = target
        awaitingRealLoad = false
        hideCover()
        session.load(GeckoSession.Loader().uri(ModaFoxErrorPage.buildCrashed(context, target, isPrivate)))
    }

    private fun restoreAfterCrash(): Boolean {
        val state = crashRestoreState ?: return false
        if (destroyed || !session.isOpen) return false
        crashRestoreState = null
        awaitingRealLoad = true
        showCover()
        session.restoreState(state)
        return true
    }

    private fun ensureOpen() {
        if (destroyed || session.isOpen) return
        recoveryPending = false
        reopenSession()
    }

    private fun recoverIfNeeded(): Boolean {
        if (destroyed || neverOpened) return false
        if (recoveryPending || !session.isOpen) {
            recoverNow()
            return true
        }
        return false
    }

    private val permissionDelegate = object : GeckoSession.PermissionDelegate {
        override fun onContentPermissionRequest(
            session: GeckoSession,
            perm: GeckoSession.PermissionDelegate.ContentPermission
        ): GeckoResult<Int>? {
            val allow = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
            val deny = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
            return when (perm.permission) {
                GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> {
                    val result = GeckoResult<Int>()
                    val client = webChromeClient
                    if (client == null) {
                        result.complete(deny)
                    } else {
                        client.onGeolocationPermissionsShowPrompt(perm.uri, GeolocationCallback { _, ok, _ ->
                            result.complete(if (ok) allow else deny)
                        })
                    }
                    result
                }
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ->
                    GeckoResult.fromValue(allow)
                GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ->
                    GeckoResult.fromValue(if (settings.mediaPlaybackRequiresUserGesture) deny else allow)
                GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE,
                GeckoSession.PermissionDelegate.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS ->
                    GeckoResult.fromValue(allow)
                GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> {
                    val handler = desktopNotificationPermissionHandler ?: return GeckoResult.fromValue(deny)
                    val result = GeckoResult<Int>()
                    handler(perm.uri.orEmpty(), perm.privateMode) { ok ->
                        result.complete(if (ok) allow else deny)
                    }
                    result
                }
                GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS,
                GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS,
                GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS -> {
                    val handler = contentPermissionPromptHandler ?: return GeckoResult.fromValue(deny)
                    val result = GeckoResult<Int>()
                    handler(perm.permission, perm.uri.orEmpty(), perm.thirdPartyOrigin.orEmpty(), perm.privateMode) { ok ->
                        result.complete(if (ok) allow else deny)
                    }
                    result
                }
                else -> GeckoResult.fromValue(deny)
            }
        }

        override fun onAndroidPermissionsRequest(
            session: GeckoSession,
            permissions: Array<out String>?,
            callback: GeckoSession.PermissionDelegate.Callback
        ) {
            val requested = permissions?.filter { it.isNotBlank() }?.toTypedArray() ?: emptyArray()
            if (requested.isEmpty()) {
                callback.grant()
                return
            }
            val allGranted = requested.all {
                ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
            if (allGranted) {
                callback.grant()
                return
            }
            val handler = androidPermissionsHandler
            if (handler == null) {
                callback.reject()
                return
            }
            handler(requested) { granted ->
                if (granted) callback.grant() else callback.reject()
            }
        }

        override fun onMediaPermissionRequest(
            session: GeckoSession,
            uri: String,
            video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
            callback: GeckoSession.PermissionDelegate.MediaCallback
        ) {
            val client = webChromeClient
            val resources = ArrayList<String>()
            if (!video.isNullOrEmpty()) resources.add(ModaFoxPermissionRequest.RESOURCE_VIDEO_CAPTURE)
            if (!audio.isNullOrEmpty()) resources.add(ModaFoxPermissionRequest.RESOURCE_AUDIO_CAPTURE)
            if (client == null || resources.isEmpty()) {
                callback.reject()
                return
            }
            client.onPermissionRequest(
                ModaFoxPermissionRequest(
                    origin = Uri.parse(uri),
                    resources = resources.toTypedArray(),
                    onGrant = { granted ->
                        val v = if (ModaFoxPermissionRequest.RESOURCE_VIDEO_CAPTURE in granted) video?.firstOrNull() else null
                        val a = if (ModaFoxPermissionRequest.RESOURCE_AUDIO_CAPTURE in granted) audio?.firstOrNull() else null
                        if (v == null && a == null) callback.reject() else callback.grant(v, a)
                    },
                    onDeny = { callback.reject() }
                )
            )
        }
    }

    private val promptDelegate = object : GeckoSession.PromptDelegate {
        override fun onLoginSave(
            session: GeckoSession,
            request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSaveOption>,
        ): GeckoResult<PromptResponse>? {
            if (isPrivate || (profileId != null && profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) || context !is Activity) {
                return GeckoResult.fromValue(request.dismiss())
            }
            val option = request.options.firstOrNull() ?: return GeckoResult.fromValue(request.dismiss())
            val login = option.value
            val result = GeckoResult<PromptResponse>()
            val host = runCatching { Uri.parse(login.origin).host }.getOrNull() ?: login.origin
            AlertDialog.Builder(context)
                .setTitle("Save password?")
                .setMessage("Save the login for $host?\nUsername: ${login.username}")
                .setPositiveButton("Save") { _, _ ->
                    if (!request.isComplete) result.complete(request.confirm(option))
                }
                .setNegativeButton("Not now") { _, _ ->
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .setOnCancelListener {
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .show()
            return result
        }

        override fun onLoginSelect(
            session: GeckoSession,
            request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.LoginSelectOption>,
        ): GeckoResult<PromptResponse>? {
            if (isPrivate || (profileId != null && profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) || context !is Activity) {
                return GeckoResult.fromValue(request.dismiss())
            }
            val options = request.options
            if (options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
            val result = GeckoResult<PromptResponse>()
            val labels = options.map { option ->
                option.value.username.ifBlank { option.value.origin }
            }.toTypedArray()
            AlertDialog.Builder(context)
                .setTitle("Choose a saved login")
                .setItems(labels) { _, which ->
                    if (!request.isComplete && which in options.indices) {
                        result.complete(request.confirm(options[which]))
                    }
                }
                .setOnCancelListener {
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .show()
            return result
        }

        override fun onCreditCardSave(
            session: GeckoSession,
            request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.CreditCardSaveOption>,
        ): GeckoResult<PromptResponse>? {
            if (isPrivate || (profileId != null && profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) || context !is Activity) return GeckoResult.fromValue(request.dismiss())
            val option = request.options.firstOrNull() ?: return GeckoResult.fromValue(request.dismiss())
            val number = option.value.number.orEmpty()
            val result = GeckoResult<PromptResponse>()
            AlertDialog.Builder(context)
                .setTitle("Save credit card?")
                .setMessage("Save the card ending in ${number.takeLast(4)}?")
                .setPositiveButton("Save") { _, _ ->
                    if (!request.isComplete) result.complete(request.confirm(option))
                }
                .setNegativeButton("Not now") { _, _ ->
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .setOnCancelListener {
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .show()
            return result
        }

        override fun onCreditCardSelect(
            session: GeckoSession,
            request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.CreditCardSelectOption>,
        ): GeckoResult<PromptResponse>? {
            if (isPrivate || (profileId != null && profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) || context !is Activity) return GeckoResult.fromValue(request.dismiss())
            val options = request.options
            if (options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
            val result = GeckoResult<PromptResponse>()
            val labels = options.map { option ->
                "${option.value.name.orEmpty()} •••• ${option.value.number.orEmpty().takeLast(4)}"
            }.toTypedArray()
            AlertDialog.Builder(context)
                .setTitle("Choose a credit card")
                .setItems(labels) { _, which ->
                    if (!request.isComplete && which in options.indices) result.complete(request.confirm(options[which]))
                }
                .setOnCancelListener {
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .show()
            return result
        }

        override fun onAddressSave(
            session: GeckoSession,
            request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.AddressSaveOption>,
        ): GeckoResult<PromptResponse>? {
            if (isPrivate || (profileId != null && profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) || context !is Activity) return GeckoResult.fromValue(request.dismiss())
            val option = request.options.firstOrNull() ?: return GeckoResult.fromValue(request.dismiss())
            val address = option.value
            val result = GeckoResult<PromptResponse>()
            AlertDialog.Builder(context)
                .setTitle("Save address?")
                .setMessage(listOfNotNull(address.name, address.streetAddress, address.country).joinToString("\n"))
                .setPositiveButton("Save") { _, _ ->
                    if (!request.isComplete) result.complete(request.confirm(option))
                }
                .setNegativeButton("Not now") { _, _ ->
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .setOnCancelListener {
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .show()
            return result
        }

        override fun onAddressSelect(
            session: GeckoSession,
            request: GeckoSession.PromptDelegate.AutocompleteRequest<Autocomplete.AddressSelectOption>,
        ): GeckoResult<PromptResponse>? {
            if (isPrivate || (profileId != null && profileId != org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) || context !is Activity) return GeckoResult.fromValue(request.dismiss())
            val options = request.options
            if (options.isEmpty()) return GeckoResult.fromValue(request.dismiss())
            val result = GeckoResult<PromptResponse>()
            val labels = options.map { option ->
                listOfNotNull(option.value.name, option.value.streetAddress, option.value.country)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
            }.toTypedArray()
            AlertDialog.Builder(context)
                .setTitle("Choose an address")
                .setItems(labels) { _, which ->
                    if (!request.isComplete && which in options.indices) result.complete(request.confirm(options[which]))
                }
                .setOnCancelListener {
                    if (!request.isComplete) result.complete(request.dismiss())
                }
                .show()
            return result
        }
        private fun dialog(
            type: JsDialogType,
            message: String?,
            default: String,
            onConfirm: (String) -> Unit,
            onCancel: () -> Unit
        ) {
            val client = webChromeClient
            if (client == null) {
                onCancel()
                return
            }
            client.dispatchJsDialog(type, currentUrl.orEmpty(), message.orEmpty(), default, onConfirm, onCancel)
        }

        override fun onAlertPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.AlertPrompt): GeckoResult<PromptResponse>? {
            val result = GeckoResult<PromptResponse>()
            dialog(JsDialogType.Alert, prompt.message, "", { result.complete(prompt.dismiss()) }, { result.complete(prompt.dismiss()) })
            return result
        }

        override fun onButtonPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ButtonPrompt): GeckoResult<PromptResponse>? {
            val result = GeckoResult<PromptResponse>()
            dialog(
                JsDialogType.Confirm, prompt.message, "",
                { result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE)) },
                { result.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE)) }
            )
            return result
        }

        override fun onTextPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.TextPrompt): GeckoResult<PromptResponse>? {
            val result = GeckoResult<PromptResponse>()
            dialog(
                JsDialogType.Prompt, prompt.message, prompt.defaultValue.orEmpty(),
                { value -> result.complete(prompt.confirm(value)) },
                { result.complete(prompt.dismiss()) }
            )
            return result
        }

        override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse>? {
            val result = GeckoResult<PromptResponse>()
            dialog(
                JsDialogType.BeforeUnload, prompt.title, "",
                { result.complete(prompt.confirm(AllowOrDeny.ALLOW)) },
                { result.complete(prompt.confirm(AllowOrDeny.DENY)) }
            )
            return result
        }

        override fun onPopupPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.PopupPrompt): GeckoResult<PromptResponse>? =
            GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

        override fun onAuthPrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.AuthPrompt): GeckoResult<PromptResponse>? {
            val result = GeckoResult<PromptResponse>()
            val client = webClientOrNull()
            if (client == null) {
                result.complete(prompt.dismiss())
                return result
            }
            val host = runCatching { Uri.parse(prompt.authOptions.uri).host }.getOrNull() ?: currentUrl.orEmpty()
            client.onAuthRequest(
                this@ModaFoxWebView, host, prompt.message,
                { user, pass -> result.complete(prompt.confirm(user, pass)) },
                { result.complete(prompt.dismiss()) }
            )
            return result
        }

        override fun onChoicePrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.ChoicePrompt): GeckoResult<PromptResponse>? {
            val handler = selectPromptHandler ?: return null
            if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MENU) return null
            val multiple = prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE
            val options = ArrayList<org.modafox.browser.browser.dialogs.SelectPickerOption>()
            for (choice in prompt.choices) {
                val children = choice.items
                if (children != null && children.isNotEmpty()) {
                    for (child in children) {
                        if (child.separator) continue
                        options.add(org.modafox.browser.browser.dialogs.SelectPickerOption(child.id, child.label.orEmpty(), child.selected, child.disabled || choice.disabled, choice.label.orEmpty()))
                    }
                } else if (!choice.separator) {
                    options.add(org.modafox.browser.browser.dialogs.SelectPickerOption(choice.id, choice.label.orEmpty(), choice.selected, choice.disabled, null))
                }
            }
            if (options.isEmpty()) return null
            val result = GeckoResult<PromptResponse>()
            val finished = java.util.concurrent.atomic.AtomicBoolean(false)
            handler(
                prompt.title.orEmpty(),
                options,
                multiple,
                { values ->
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
                {
                    if (finished.compareAndSet(false, true)) result.complete(prompt.dismiss())
                }
            )
            return result
        }

        override fun onFilePrompt(session: GeckoSession, prompt: GeckoSession.PromptDelegate.FilePrompt): GeckoResult<PromptResponse>? {
            val result = GeckoResult<PromptResponse>()
            val client = webChromeClient
            val multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
            val callback = ValueCallback<Array<Uri>> { uris ->
                if (uris == null || uris.isEmpty()) {
                    result.complete(prompt.dismiss())
                    return@ValueCallback
                }
                UploadCache.copyAsync(context, uris) { files ->
                    when {
                        files.isEmpty() -> result.complete(prompt.dismiss())
                        multiple -> result.complete(prompt.confirm(context, files))
                        else -> result.complete(prompt.confirm(context, files[0]))
                    }
                }
            }
            val params = FileChooserParams(
                prompt.mimeTypes?.let { arrayOf(*it) },
                if (multiple) FileChooserParams.MODE_OPEN_MULTIPLE else FileChooserParams.MODE_OPEN,
                prompt.capture != GeckoSession.PromptDelegate.FilePrompt.Capture.NONE
            )
            if (client == null || !client.onShowFileChooser(callback, params)) callback.onReceiveValue(null)
            return result
        }

        override fun onWebAuthnRelatedOriginPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.WebAuthnRelatedOriginPrompt
        ): GeckoResult<PromptResponse> {
            val handler = webAuthnRelatedOriginHandler
                ?: return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
            val result = GeckoResult<PromptResponse>()
            handler(prompt.origin.orEmpty(), prompt.rpId.orEmpty(), prompt.isCreate) { allow ->
                result.complete(prompt.confirm(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
            }
            return result
        }

        override fun onSharePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.SharePrompt
        ): GeckoResult<PromptResponse> {
            val handler = sharePromptHandler
                ?: return GeckoResult.fromValue(prompt.confirm(GeckoSession.PromptDelegate.SharePrompt.Result.ABORT))
            val result = GeckoResult<PromptResponse>()
            handler(prompt.title, prompt.text, prompt.uri) { code ->
                result.complete(prompt.confirm(code))
            }
            return result
        }

        override fun onRepostConfirmPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.RepostConfirmPrompt
        ): GeckoResult<PromptResponse> {
            val handler = repostConfirmHandler
                ?: return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
            val result = GeckoResult<PromptResponse>()
            handler { allow ->
                result.complete(prompt.confirm(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
            }
            return result
        }

        override fun onFolderUploadPrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.FolderUploadPrompt
        ): GeckoResult<PromptResponse> {
            val handler = folderUploadHandler
                ?: return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
            val result = GeckoResult<PromptResponse>()
            handler(prompt.directoryName.orEmpty()) { allow ->
                result.complete(prompt.confirm(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY))
            }
            return result
        }

        private fun webClientOrNull(): ModaFoxWebViewClient? = webViewClient
    }

    private inner class ClipboardSelectionDelegate(activity: android.app.Activity) : BasicSelectionActionDelegate(activity) {
        private var pending: GeckoResult<AllowOrDeny>? = null

        private fun finish(result: GeckoResult<AllowOrDeny>, allow: Boolean) {
            if (pending !== result) return
            pending = null
            result.complete(if (allow) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }

        override fun onShowClipboardPermissionRequest(
            session: GeckoSession,
            permission: GeckoSession.SelectionActionDelegate.ClipboardPermission
        ): GeckoResult<AllowOrDeny>? {
            val handler = clipboardPermissionHandler ?: return super.onShowClipboardPermissionRequest(session, permission)
            pending?.let { finish(it, false) }
            val result = GeckoResult<AllowOrDeny>()
            pending = result
            handler(this@ModaFoxWebView.url.orEmpty()) { allow -> finish(result, allow) }
            return result
        }

        override fun onDismissClipboardPermissionRequest(session: GeckoSession) {
            val result = pending
            if (result == null) {
                super.onDismissClipboardPermissionRequest(session)
                return
            }
            finish(result, false)
            clipboardDismissHandler?.invoke()
        }

        override fun onPrepareActionMode(actionMode: android.view.ActionMode, menu: android.view.Menu): Boolean {
            val changed = super.onPrepareActionMode(actionMode, menu)
            val selection = getSelection()
            val show = findRequestHandler != null && selection != null && selection.text.isNotBlank() &&
                (selection.flags and GeckoSession.SelectionActionDelegate.FLAG_IS_PASSWORD) == 0
            val existing = menu.findItem(FIND_MENU_ID)
            if (show && existing == null) {
                menu.add(android.view.Menu.NONE, FIND_MENU_ID, FIND_MENU_ORDER, this@ModaFoxWebView.context.getString(R.string.menu_find_in_page))
                    .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_NEVER)
                return true
            }
            if (!show && existing != null) {
                menu.removeItem(FIND_MENU_ID)
                return true
            }
            return changed
        }

        override fun onActionItemClicked(actionMode: android.view.ActionMode, menuItem: android.view.MenuItem): Boolean {
            if (menuItem.itemId != FIND_MENU_ID) return super.onActionItemClicked(actionMode, menuItem)
            val text = getSelection()?.text?.replace(Regex("\\s+"), " ")?.trim()?.take(FIND_SELECTION_MAX_CHARS).orEmpty()
            clearSelection()
            if (text.isNotEmpty()) findRequestHandler?.invoke(text)
            return true
        }
    }

    private fun findActivity(): android.app.Activity? {
        var ctx: Context? = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is android.app.Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    init {
        ModaFoxGecko.init(context)
        session = adoptSession ?: GeckoSession(sessionSettings(isPrivate, profileId))
        if (adoptSession != null) neverOpened = true
        session.contentDelegate = contentDelegate
        session.navigationDelegate = navigationDelegate
        session.historyDelegate = historyDelegate
        session.progressDelegate = progressDelegate
        session.permissionDelegate = permissionDelegate
        session.promptDelegate = promptDelegate
        session.scrollDelegate = scrollDelegate
        session.mediaSessionDelegate = mediaDelegate
        session.contentBlockingDelegate = object : ContentBlocking.Delegate {}
        translator = org.modafox.browser.translation.PageTranslator(
            session = session,
            onOffer = { org.modafox.browser.translation.ModaFoxTranslations.offerHandler?.invoke(this@ModaFoxWebView) },
            onStateChanged = { state -> org.modafox.browser.translation.ModaFoxTranslations.stateChangeHandler?.invoke(this@ModaFoxWebView, state) }
        )
        session.translationsSessionDelegate = translator.delegate
        findActivity()?.let { session.selectionActionDelegate = ClipboardSelectionDelegate(it) }
        geckoView.setActivityContextDelegate { findActivity() }
        autofillAllowed = !isPrivate
        if (!deferOpen && adoptSession == null) {
            session.open(ModaFoxGecko.runtime)
            geckoView.setSession(session)
        }
        addView(geckoView, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(cover, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (!deferOpen && adoptSession == null) ModaFoxGecko.registerView(this)
    }

    fun bindAdoptedSession(url: String, title: String?, loaded: Boolean, attempt: Int = 0) {
        if (destroyed || !neverOpened) return
        if (!session.isOpen) {
            if (attempt < ADOPT_MAX_ATTEMPTS) {
                ModaFoxGecko.main.postDelayed({ bindAdoptedSession(url, title, loaded, attempt + 1) }, ADOPT_RETRY_MS)
            } else {
                neverOpened = false
                loadUrl(url)
            }
            return
        }
        neverOpened = false
        geckoView.setSession(session)
        ModaFoxGecko.registerView(this)
        if (loaded) {
            rawUrl = url
            currentUrl = url
            pagePainted = true
            progress = 100
            hideCover()
            webViewClient?.doUpdateVisitedHistory(this, url)
            if (!title.isNullOrEmpty()) {
                currentTitle = title
                webChromeClient?.onReceivedTitle(this, title)
            }
            webChromeClient?.onProgressChanged(this, 100)
        }
        if (isWindowActive() && !paused) activateSession() else if (paused && !isMediaPlaying) deactivateSession()
    }

    private fun trackPopup(popup: ModaFoxPopupWindow) {
        pendingPopups.add(popup)
    }

    private fun createPopupWindow(uri: String, skipPrompt: Boolean): Pair<ModaFoxPopupWindow, GeckoResult<GeckoSession>> {
        val result = GeckoResult<GeckoSession>()
        val popupSession = GeckoSession(sessionSettings(isPrivate, profileId))
        lateinit var popup: ModaFoxPopupWindow
        popup = ModaFoxPopupWindow(
            url = uri,
            session = popupSession,
            isLoaded = false,
            skipPrompt = skipPrompt,
            titleProvider = { null },
            onAccept = {
                pendingPopups.remove(popup)
                result.complete(popupSession)
            },
            onDecline = {
                pendingPopups.remove(popup)
                result.complete(null)
            }
        )
        trackPopup(popup)
        return popup to result
    }

    companion object {
        private val TOP_LEVEL_ONLY_BRIDGES = setOf(
            "ModaFoxNotificationBridge",
            "BlobDownloadBridge",
            "NestedScrollBridge",
            "CanvasTouchBridge",
            "BottomNavBridge"
        )
        private const val MAX_SESSION_STATE_CHARS = 512 * 1024
        fun sessionSettings(isPrivate: Boolean, profileId: String?): GeckoSessionSettings {
            val builder = GeckoSessionSettings.Builder()
                .usePrivateMode(isPrivate)
                .allowJavascript(true)
                .useTrackingProtection(ModaFoxGecko.blocksTrackingContent(isPrivate))
            if (!profileId.isNullOrEmpty()) builder.contextId(profileId)
            return builder.build()
        }

        private const val ADOPT_RETRY_MS = 50L
        private const val ADOPT_MAX_ATTEMPTS = 40
        const val ERROR_PAGE_PREFIX = "data:text/html;charset=utf-8;base64,"
        private const val DETACH_DEACTIVATE_DELAY_MS = 500L
        private const val CRASH_LOOP_WINDOW_MS = 60000L
        private const val MAX_AUTO_RECOVERIES = 2
        private const val FIND_MENU_ID = 0x4C46
        private const val FIND_MENU_ORDER = 100
        private const val FIND_SELECTION_MAX_CHARS = 200
    }
}
