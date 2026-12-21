package org.modafox.browser.browser.delegates
import androidx.compose.ui.graphics.toArgb
import org.modafox.browser.ui.theme.ThemeMode
import org.modafox.browser.browser.find.openFind
import org.modafox.browser.browser.webview.*
import org.modafox.browser.browser.MainActivity

import android.annotation.SuppressLint
import android.content.SharedPreferences
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.DownloadFilenameResolver
import org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF
import org.modafox.browser.mediacapture.MediaCaptureDetector
import org.modafox.browser.mediacapture.MediaCaptureStore
import org.modafox.browser.tabs.BrowserTab
import org.modafox.browser.profiles.WebProfiles
import org.modafox.browser.util.registeredDomain
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@SuppressLint("SetJavaScriptEnabled")
internal fun MainActivity.createModaFoxWebView(isIncognito: Boolean, profileId: String = WebProfiles.DEFAULT_ID, deferOpen: Boolean = false, adoptSession: org.mozilla.geckoview.GeckoSession? = null): ModaFoxWebView {
    val webView = ModaFoxWebView(this, isIncognito, if (isIncognito || profileId == WebProfiles.DEFAULT_ID) null else profileId, deferOpen && adoptSession == null, adoptSession)
    if (!isIncognito) WebProfiles.bind(webView, profileId)
    val settings = webView.settings
    settings.javaScriptEnabled = prefs.getBoolean("javascript_enabled", true)
    settings.userAgentString = buildUserAgent()
    ModaFoxAutofill.apply(webView, isIncognito, prefs.getBoolean(ModaFoxAutofill.PREF_AUTOFILL_ENABLED, ModaFoxAutofill.DEFAULT_AUTOFILL_ENABLED))
    webView.addJavascriptInterface(NestedScrollBridge(webView), "NestedScrollBridge")
    webView.addJavascriptInterface(CanvasTouchBridge(webView), "CanvasTouchBridge")
    webView.addJavascriptInterface(BottomNavBridge(webView), "BottomNavBridge")
    webView.addJavascriptInterface(NotificationBridge(webView), "ModaFoxNotificationBridge")
    webView.clipboardPermissionHandler = { uri, onResult -> showWebClipboardPermission(webView, uri, onResult) }
    webView.clipboardDismissHandler = { dismissWebClipboardPermission() }
    if (!isIncognito) webView.sessionStateChangeHandler = { scheduleSaveTabs() }
    webView.findRequestHandler = { text -> if (tabManager.activeTab?.webView === webView) openFind(text) }
    webView.androidPermissionsHandler = { permissions, onResult ->
        if (tabManager.activeTab?.webView !== webView || isFinishing || isDestroyed) {
            onResult(false)
        } else {
            requestGeckoAndroidPermissions(permissions, onResult)
        }
    }
    webView.desktopNotificationPermissionHandler = { uri, isPrivate, onResult ->
        val activeTab = tabManager.activeTab
        if (activeTab?.webView !== webView || isFinishing || isDestroyed) {
            onResult(false)
        } else {
            val origin = originFromUriString(uri)
            requestNativeWebNotificationPermission(
                rawOrigin = origin,
                isIncognito = isPrivate || isIncognito,
                isSecure = isSecureOriginString(uri),
                tabId = activeTab.id,
                onResult = onResult
            )
        }
    }
    webView.contentPermissionPromptHandler = { permission, uri, thirdPartyOrigin, isPrivate, onResult ->
        val activeTab = tabManager.activeTab
        if (activeTab?.webView !== webView || isFinishing || isDestroyed) {
            onResult(false)
        } else {
            val siteHost = originFromUriString(uri)
            val embeddedHost = originFromUriString(thirdPartyOrigin).ifBlank { siteHost }
            val promptSpec = when (permission) {
                org.mozilla.geckoview.GeckoSession.PermissionDelegate.PERMISSION_LOCAL_NETWORK_ACCESS -> Triple(
                    org.modafox.browser.ui.WebPermissionKind.LOCAL_NETWORK,
                    getString(org.modafox.browser.R.string.perm_local_network_title),
                    getString(org.modafox.browser.R.string.perm_local_network_message, siteHost)
                )
                org.mozilla.geckoview.GeckoSession.PermissionDelegate.PERMISSION_LOCAL_DEVICE_ACCESS -> Triple(
                    org.modafox.browser.ui.WebPermissionKind.LOCAL_DEVICE,
                    getString(org.modafox.browser.R.string.perm_local_device_title),
                    getString(org.modafox.browser.R.string.perm_local_device_message, siteHost)
                )
                org.mozilla.geckoview.GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS -> Triple(
                    org.modafox.browser.ui.WebPermissionKind.STORAGE_ACCESS,
                    getString(org.modafox.browser.R.string.perm_storage_access_title),
                    getString(org.modafox.browser.R.string.perm_storage_access_message, embeddedHost, siteHost)
                )
                else -> null
            }
            if (promptSpec == null) {
                onResult(false)
            } else {
                val (kind, title, message) = promptSpec
                enqueueWebPermissionDialog(
                    org.modafox.browser.ui.WebPermissionDialogRequest(
                        kind = kind,
                        title = title,
                        host = if (kind == org.modafox.browser.ui.WebPermissionKind.STORAGE_ACCESS) embeddedHost else siteHost,
                        message = message,
                        isIncognito = isPrivate || isIncognito,
                        isSecure = isSecureOriginString(uri),
                        canRemember = false,
                        tabId = activeTab.id,
                        onAllow = { onResult(true) },
                        onDeny = { onResult(false) }
                    )
                )
            }
        }
    }
    webView.sharePromptHandler = { title, text, uri, onResult ->
        if (isFinishing || isDestroyed) {
            onResult(org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt.Result.ABORT)
        } else {
            val body = listOfNotNull(
                text?.takeIf { it.isNotBlank() },
                uri?.takeIf { it.isNotBlank() }
            ).joinToString("\n").ifBlank { title.orEmpty() }
            if (body.isBlank()) {
                onResult(org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt.Result.ABORT)
            } else {
                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, body)
                    title?.takeIf { it.isNotBlank() }?.let { putExtra(android.content.Intent.EXTRA_SUBJECT, it) }
                }
                val chooserTitle = title?.takeIf { it.isNotBlank() } ?: getString(org.modafox.browser.R.string.download_menu_share)
                val ok = runCatching {
                    startActivity(android.content.Intent.createChooser(shareIntent, chooserTitle))
                    true
                }.getOrDefault(false)
                onResult(
                    if (ok) org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt.Result.SUCCESS
                    else org.mozilla.geckoview.GeckoSession.PromptDelegate.SharePrompt.Result.FAILURE
                )
            }
        }
    }
    webView.repostConfirmHandler = { onResult ->
        if (tabManager.activeTab?.webView !== webView || isFinishing || isDestroyed) {
            onResult(false)
        } else {
            var answered = false
            fun finish(allow: Boolean) {
                if (answered) return
                answered = true
                onResult(allow)
            }
            uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
                title = getString(org.modafox.browser.R.string.repost_confirm_title),
                message = getString(org.modafox.browser.R.string.repost_confirm_message),
                positiveLabel = getString(org.modafox.browser.R.string.repost_confirm_action),
                onPositive = { finish(true) },
                negativeLabel = getString(org.modafox.browser.R.string.action_cancel),
                onNegative = { finish(false) },
                cancelable = false
            )
        }
    }
    webView.folderUploadHandler = { directoryName, onResult ->
        if (tabManager.activeTab?.webView !== webView || isFinishing || isDestroyed) {
            onResult(false)
        } else {
            var answered = false
            fun finish(allow: Boolean) {
                if (answered) return
                answered = true
                onResult(allow)
            }
            val displayName = directoryName.ifBlank { getString(org.modafox.browser.R.string.folder_upload_unknown_name) }
            uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
                title = getString(org.modafox.browser.R.string.folder_upload_title),
                message = getString(org.modafox.browser.R.string.folder_upload_message, displayName),
                positiveLabel = getString(org.modafox.browser.R.string.folder_upload_action),
                onPositive = { finish(true) },
                negativeLabel = getString(org.modafox.browser.R.string.action_cancel),
                onNegative = { finish(false) },
                cancelable = false
            )
        }
    }
    webView.webAuthnRelatedOriginHandler = { origin, rpId, isCreate, onResult ->
        if (tabManager.activeTab?.webView !== webView || isFinishing || isDestroyed) {
            onResult(false)
        } else {
            val host = runCatching { android.net.Uri.parse(origin).host }.getOrNull()?.ifBlank { origin } ?: origin
            val messageRes = if (isCreate) {
                org.modafox.browser.R.string.webauthn_related_origin_create_message
            } else {
                org.modafox.browser.R.string.webauthn_related_origin_use_message
            }
            var answered = false
            fun finish(allow: Boolean) {
                if (answered) return
                answered = true
                onResult(allow)
            }
            uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
                title = getString(org.modafox.browser.R.string.webauthn_related_origin_title),
                message = getString(messageRes, host, rpId),
                positiveLabel = getString(org.modafox.browser.R.string.action_allow),
                onPositive = { finish(true) },
                negativeLabel = getString(org.modafox.browser.R.string.action_deny),
                onNegative = { finish(false) },
                cancelable = false
            )
        }
    }
    webView.addJavascriptInterface(BlobDownloadBridge(webView), "BlobDownloadBridge")
    webView.addJavascriptInterface(DateTimePickerBridge(this, webView), "DateTimePickerBridge")
    webView.addJavascriptInterface(ColorPickerBridge(this, webView), "ColorPickerBridge")
    webView.videoTakeoverListener = { msg -> onVideoTakeoverMessage(webView, msg) }
    webView.selectPromptHandler = { title, options, multiple, onConfirm, onCancel ->
        if (tabManager.activeTab?.webView !== webView) {
            onCancel()
        } else {
            uiState.selectPickerRequest?.onCancel?.invoke()
            uiState.selectPickerRequest = org.modafox.browser.browser.dialogs.SelectPickerRequest(
                System.nanoTime().toString(), title, options, multiple, java.lang.ref.WeakReference(webView), onConfirm, onCancel
            )
        }
    }
    webView.downloadListener = ModaFoxDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
        if (tabManager.activeTab?.webView !== webView) return@ModaFoxDownloadListener
        val mimetype = mimeType ?: ""
        if (url.startsWith("blob:")) {
            val filename = DownloadFilenameResolver.resolve(url, contentDisposition, mimetype)
            webView.evaluateJavascript(blobDownloadScript(url, filename, mimetype), null)
            return@ModaFoxDownloadListener
        }
        val finalName = DownloadFilenameResolver.resolve(url, contentDisposition, mimetype)
        val referer = webView.url ?: ""
        WebProfiles.cookieForAsync(webView, url) { cookies ->
            val session = refreshLinkSession
            if (session != null && tabManager.activeTab?.isRefreshLinkTab == true && isRelatedToSession(url, referer, session)) {
                showRefreshLinkDownloadDialog(url, finalName, userAgent, referer, cookies, session)
            } else {
                showDownloadDialog(url, finalName, userAgent, referer, cookies)
            }
        }
    }
    applyTabLoadingBackground(webView)
    setupImageLongPress(webView)
    return webView
}

internal fun MainActivity.syncBaseScripts() {
    val names = listOf(
        "link_touch_tracker" to "link_touch_tracker.js",
        "image_hit_test" to "image_hit_test.js",
        "notification_bridge" to "web_notification_bridge.js",
        "date_time_picker" to "date_time_picker.js",
        "color_picker" to "color_picker.js",
        "fullscreen_popup_guard" to "fullscreen_popup_guard.js"
    )
    names.forEach { (id, file) -> ModaFoxGecko.setScript(id, loadJsAsset(file)) }
}

internal fun MainActivity.buildRequestConfig(): org.json.JSONObject =
    org.json.JSONObject()
        .put("media", prefs.getBoolean(MEDIA_CAPTURE_ENABLED_PREF, true))

internal fun MainActivity.buildRequestHeaders(url: String? = null): Map<String, String>? = null

internal fun MainActivity.buildUserAgent(): String = ModaFoxGecko.defaultUserAgent()

private fun android.content.Context.resolveLoadingBackgroundColor(): Int {
    val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
    val theme = prefs.getString("app_theme", "system") ?: "system"
    return org.modafox.browser.ui.theme.resolveThemeChrome(
        this,
        if (ThemeMode.isLight(theme)) "light" else "dark",
        prefs.getString("accent_color", "material_you") ?: "material_you",
        prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
    ).background
}

internal fun android.content.Context.applyTabLoadingBackground(webView: ModaFoxWebView, color: Int = resolveLoadingBackgroundColor()) {
    webView.setLoadingBackground(color, true)
}

internal fun android.content.Context.syncWebDarkModeGlobal() {
    val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
    val theme = prefs.getString("app_theme", "system") ?: "system"
    ModaFoxGecko.setDarkMode(
        when {
            ThemeMode.isLight(theme) -> 1
            theme == "dark" -> 2
            else -> 0
        }
    )
    ModaFoxGecko.applyColorFilter(this)
}

internal fun android.content.Context.applyWebDarkMode(webView: ModaFoxWebView) {
    applyTabLoadingBackground(webView)
    syncWebDarkModeGlobal()
}

internal fun MainActivity.applyWebDarkModeToAllTabs() {
    val backgroundColor = resolveLoadingBackgroundColor()
    tabManager.tabs.forEach { applyTabLoadingBackground(it.webView, backgroundColor) }
    syncWebDarkModeGlobal()
}

internal fun MainActivity.applyJavaScript() {
    val enabled = prefs.getBoolean("javascript_enabled", true)
    tabManager.tabs.forEach { it.webView.settings.javaScriptEnabled = enabled }
    tabManager.activeTab?.webView?.reload()
}

internal fun MainActivity.applyCookiePolicy() {
    ModaFoxGecko.setCookiePolicy(org.modafox.browser.privacy.PrivacyPrefs.cookiePolicy(prefs))
    tabManager.activeTab?.webView?.reload()
}

internal fun MainActivity.applyTrackingProtectionSettings() {
    ModaFoxGecko.applyTrackingProtection(this)
    tabManager.tabs.forEach { it.webView.applyTrackingProtection() }
    tabManager.activeTab?.webView?.reload()
}

internal fun MainActivity.applyAutofillSettings() {
    val enabled = prefs.getBoolean(ModaFoxAutofill.PREF_AUTOFILL_ENABLED, ModaFoxAutofill.DEFAULT_AUTOFILL_ENABLED)
    tabManager.tabs.forEach { ModaFoxAutofill.apply(it.webView, it.isIncognito, enabled) }
    ModaFoxAutofill.cancel(this)
}

internal fun MainActivity.applyUserAgent() {
    val ua = buildUserAgent()
    tabManager.tabs.forEach {
        it.webView.settings.userAgentString = ua
    }
    tabManager.activeTab?.webView?.reload(bypassCache = true)
}

internal fun MainActivity.isDesktopModeSaveStateEnabled(): Boolean =
    prefs.getString(
        org.modafox.browser.settings.desktopmode.DesktopModeActivity.PREF_DESKTOP_MODE_SAVE_STATE,
        org.modafox.browser.settings.desktopmode.DesktopModeActivity.VALUE_SAVE_STATE
    ) == org.modafox.browser.settings.desktopmode.DesktopModeActivity.VALUE_SAVE_STATE

internal fun MainActivity.applyDesktopModeToTab(tab: BrowserTab, enabled: Boolean) {
    tab.isDesktopMode = enabled
    tab.webView.settings.desktopMode = enabled
    if (tabManager.activeTab === tab) {
        isDesktopMode = enabled
    }
}

internal fun MainActivity.syncDesktopModeForUrl(url: String, tab: BrowserTab? = tabManager.activeTab): Boolean {
    if (tab == null) {
        isDesktopMode = false
        return false
    }
    if (!url.startsWith("http") || org.modafox.browser.browser.home.isModaFoxHomeUrl(url)) {
        if (tabManager.activeTab === tab) isDesktopMode = tab.isDesktopMode
        return false
    }
    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: run {
        if (tabManager.activeTab === tab) isDesktopMode = tab.isDesktopMode
        return false
    }
    val defaultDesktop = org.modafox.browser.settings.desktopmode.DesktopModeActivity.isAutoLargeScreenEnabled(this, prefs)
    val shouldSaveState = isDesktopModeSaveStateEnabled()
    val domain = registeredDomain(host)
    val savedState = if (shouldSaveState) {
        org.modafox.browser.settings.sitepermissions.SitePermissionManager.getState(
            this, host, org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.TYPE_DESKTOP_MODE
        )
    } else null
    val savedChoice = when (savedState) {
        org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_ALLOW -> true
        org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_DENY -> false
        else -> null
    }
    val incognitoOverride = if (tab.isIncognito && shouldSaveState) desktopModeIncognitoOverrides[domain] else null
    val lockedHost = tab.desktopModeHost
    val sameLockedDomain = lockedHost != null && registeredDomain(lockedHost) == domain
    val enable = when {
        incognitoOverride != null -> incognitoOverride
        shouldSaveState -> savedChoice ?: defaultDesktop
        sameLockedDomain -> tab.isDesktopMode
        else -> defaultDesktop
    }
    val preDesktopHost = tab.preDesktopUrl?.let { runCatching { android.net.Uri.parse(it).host }.getOrNull() }
    if (preDesktopHost != null && registeredDomain(preDesktopHost) != domain) {
        tab.preDesktopUrl = null
    }
    tab.desktopModeHost = if (enable != defaultDesktop) host else null
    if (enable == tab.isDesktopMode) {
        if (tab.webView.settings.desktopMode != enable) tab.webView.settings.desktopMode = enable
        if (tabManager.activeTab === tab) isDesktopMode = enable
        return false
    }
    applyDesktopModeToTab(tab, enable)
    return true
}

internal fun MainActivity.prepareTabUrlForDesktopMode(tab: BrowserTab, url: String): String {
    if (!url.startsWith("http") || org.modafox.browser.browser.home.isModaFoxHomeUrl(url)) return url
    val enabled = syncDesktopModeForUrl(url, tab)
    if (!tab.isDesktopMode) return url
    val currentPre = tab.preDesktopUrl
    if (enabled || currentPre == null || !org.modafox.browser.util.matchesPreDesktopUrl(currentPre, url)) {
        tab.preDesktopUrl = url
    }
    val desktopUrl = org.modafox.browser.util.stripMobileSubdomain(url)
    if (desktopUrl != url) {
        val defaultDesktop = org.modafox.browser.settings.desktopmode.DesktopModeActivity.isAutoLargeScreenEnabled(this, prefs)
        tab.desktopModeHost = if (tab.isDesktopMode != defaultDesktop) {
            runCatching { android.net.Uri.parse(desktopUrl).host }.getOrNull()?.takeIf { it.isNotEmpty() }
        } else null
    }
    return desktopUrl
}

internal fun MainActivity.syncActiveTabDesktopModeOnResume(tab: BrowserTab) {
    if (tab.pendingUrl != null || tab.webView.isSuspended) return
    val currentUrl = tab.webView.url ?: tab.url
    if (currentUrl.isEmpty() || org.modafox.browser.browser.home.isModaFoxHomeUrl(currentUrl) ||
        (!currentUrl.startsWith("http://") && !currentUrl.startsWith("https://"))
    ) {
        syncDesktopModeForUrl(currentUrl, tab)
        return
    }
    val savedPreDesktopUrl = tab.preDesktopUrl
    val changed = syncDesktopModeForUrl(currentUrl, tab)
    if (!changed) return
    val targetUrl = when {
        tab.isDesktopMode -> {
            if (savedPreDesktopUrl == null || !org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentUrl)) {
                tab.preDesktopUrl = currentUrl
            }
            org.modafox.browser.util.stripMobileSubdomain(currentUrl)
        }
        savedPreDesktopUrl != null && org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentUrl) -> {
            tab.preDesktopUrl = null
            savedPreDesktopUrl
        }
        else -> {
            tab.preDesktopUrl = null
            currentUrl
        }
    }
    if (targetUrl != currentUrl) {
        autoDesktopPendingReload = targetUrl
        tab.webView.webViewClient?.suppressInitialOpenInApp(targetUrl)
        tab.webView.loadUrl(targetUrl, bypassCache = true)
    } else {
        tab.webView.reload(bypassCache = true)
    }
}

internal fun MainActivity.reloadTabWithDesktopSync(tab: BrowserTab, bypassCache: Boolean = true) {
    val wv = tab.webView
    val currentUrl = wv.url.orEmpty()
    if (currentUrl.isEmpty() || org.modafox.browser.browser.home.isModaFoxHomeUrl(currentUrl) ||
        (!currentUrl.startsWith("http://") && !currentUrl.startsWith("https://"))
    ) {
        wv.reload(bypassCache)
        return
    }
    val savedPreDesktopUrl = tab.preDesktopUrl
    val changed = syncDesktopModeForUrl(currentUrl, tab)
    val targetUrl = when {
        tab.isDesktopMode && changed -> {
            if (savedPreDesktopUrl == null || !org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentUrl)) {
                tab.preDesktopUrl = currentUrl
            }
            org.modafox.browser.util.stripMobileSubdomain(currentUrl)
        }
        !tab.isDesktopMode -> {
            tab.preDesktopUrl = null
            if (savedPreDesktopUrl != null && org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentUrl)) {
                savedPreDesktopUrl
            } else {
                currentUrl
            }
        }
        else -> currentUrl
    }
    if (targetUrl != currentUrl) {
        autoDesktopPendingReload = targetUrl
        wv.webViewClient?.suppressInitialOpenInApp(targetUrl)
        wv.loadUrl(targetUrl, bypassCache = bypassCache)
    } else {
        wv.reload(bypassCache)
    }
}

internal fun MainActivity.getHomepageUrl(incognito: Boolean = tabManager.activeTab?.isIncognito == true): String {
    val homepage = prefs.getString(org.modafox.browser.browser.home.PREF_HOMEPAGE, org.modafox.browser.browser.home.HOMEPAGE_MODAFOX)
    return when (homepage) {
        org.modafox.browser.browser.home.HOMEPAGE_SEARCH_ENGINE -> getSearchEngineHomeUrl(incognito)
        org.modafox.browser.browser.home.HOMEPAGE_CUSTOM -> org.modafox.browser.browser.home.normalizeCustomHomepageUrl(
            prefs.getString(org.modafox.browser.browser.home.PREF_HOMEPAGE_CUSTOM_URL, "") ?: ""
        ) ?: org.modafox.browser.browser.home.MODAFOX_HOME_URL
        else -> org.modafox.browser.browser.home.MODAFOX_HOME_URL
    }
}

internal fun MainActivity.getSearchEngineHomeUrl(incognito: Boolean = tabManager.activeTab?.isIncognito == true): String =
    org.modafox.browser.browser.searchHomeUrlFor(prefs, org.modafox.browser.browser.searchEngineFor(prefs, incognito))

internal fun MainActivity.getSearchQueryUrl(
    query: String,
    incognito: Boolean = tabManager.activeTab?.isIncognito == true,
    engine: String = org.modafox.browser.browser.searchEngineFor(prefs, incognito)
): String = org.modafox.browser.browser.searchQueryUrlFor(prefs, engine, android.net.Uri.encode(query))

internal fun isRelatedToSession(
    downloadUrl: String,
    pageUrl: String,
    session: MainActivity.RefreshLinkSession
): Boolean {
    val originalDownloadDomain = session.originalUrl.toHttpUrlOrNull()?.host
        ?.let { registeredDomain(it) }
    val originalRefererDomain = session.originalReferer.toHttpUrlOrNull()?.host
        ?.let { registeredDomain(it) }
    val originalPageDomain = session.pageUrl.toHttpUrlOrNull()?.host
        ?.let { registeredDomain(it) }

    if (originalDownloadDomain == null && originalRefererDomain == null && originalPageDomain == null) return true

    val newDownloadDomain = downloadUrl.toHttpUrlOrNull()?.host
        ?.let { registeredDomain(it) }
    val newPageDomain = pageUrl.toHttpUrlOrNull()?.host
        ?.let { registeredDomain(it) }

    val originalDomains = setOfNotNull(originalDownloadDomain, originalRefererDomain, originalPageDomain)
    return newDownloadDomain in originalDomains || newPageDomain in originalDomains
}

@Volatile private var lastBackgroundPlaybackEnabled: Boolean? = null

internal fun MainActivity.addBackgroundPlaybackScript(force: Boolean = false) {
    val enabled = org.modafox.browser.media.MediaPlaybackSettings.isBackgroundPlaybackEnabled(this)
    if (!force && lastBackgroundPlaybackEnabled == enabled) return
    lastBackgroundPlaybackEnabled = enabled
    ModaFoxGecko.setScript("backgroundPlayback", if (enabled) loadJsAsset("background_playback.js") else null)
}

internal fun MainActivity.syncGlobalScripts() {
    addBackgroundPlaybackScript(force = true)
    addVideoTakeoverScript(force = true)
    ModaFoxGecko.setScript("desktop", null)
}
