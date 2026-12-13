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
    val webView = ModaFoxWebView(this, isIncognito, if (isIncognito || profileId == WebProfiles.DEFAULT_ID) null else profileId, deferOpen && !isIncognito && adoptSession == null, adoptSession)
    if (!isIncognito) WebProfiles.bind(webView, profileId)
    val settings = webView.settings
    settings.javaScriptEnabled = prefs.getBoolean("javascript_enabled", true)
    settings.userAgentString = buildUserAgent()
    ModaFoxAutofill.apply(webView, isIncognito, prefs.getBoolean(ModaFoxAutofill.PREF_AUTOFILL_ENABLED, ModaFoxAutofill.DEFAULT_AUTOFILL_ENABLED))
    webView.addJavascriptInterface(NestedScrollBridge(), "NestedScrollBridge")
    webView.addJavascriptInterface(CanvasTouchBridge(), "CanvasTouchBridge")
    webView.addJavascriptInterface(BottomNavBridge(), "BottomNavBridge")
    webView.addJavascriptInterface(NotificationBridge(webView), "ModaFoxNotificationBridge")
    webView.clipboardPermissionHandler = { uri, onResult -> showWebClipboardPermission(webView, uri, onResult) }
    webView.clipboardDismissHandler = { dismissWebClipboardPermission() }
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
    webView.addJavascriptInterface(BlobDownloadBridge(), "BlobDownloadBridge")
    webView.addJavascriptInterface(DateTimePickerBridge(this, webView), "DateTimePickerBridge")
    webView.addJavascriptInterface(ColorPickerBridge(this, webView), "ColorPickerBridge")
    webView.addJavascriptInterface(org.modafox.browser.browser.video.VideoTakeoverBridge(this, webView), "ModaFoxVideoBridge")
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
            val safeUrl = url.replace("\\", "\\\\").replace("'", "\\'")
            val safeFilename = filename.replace("\\", "\\\\").replace("'", "\\'")
            val safeMime = mimetype.replace("\\", "\\\\").replace("'", "\\'")
            webView.evaluateJavascript("""
                (function(){
                    fetch('$safeUrl')
                        .then(function(r){return r.blob();})
                        .then(function(blob){
                            var reader=new FileReader();
                            reader.onloadend=function(){
                                var b64=reader.result.split(',')[1];
                                BlobDownloadBridge.receiveBlob(b64,'$safeFilename',blob.type||'$safeMime');
                            };
                            reader.readAsDataURL(blob);
                        })
                        .catch(function(e){BlobDownloadBridge.onError(e.toString());});
                })();
            """.trimIndent(), null)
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
    applyWebDarkMode(webView)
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

internal fun MainActivity.isDoNotTrackActive(): Boolean =
    prefs.getBoolean("do_not_track", true)

internal fun MainActivity.buildRequestHeaders(url: String? = null): Map<String, String>? = null

internal fun MainActivity.addDoNotTrackScript(tab: BrowserTab? = null) {
    ModaFoxGecko.setScript("dnt", if (isDoNotTrackActive()) loadJsAsset("do_not_track.js") else null)
}

internal fun MainActivity.reloadActiveTabWithHeaders() {
    ModaFoxGecko.pushConfig()
    val webView = tabManager.activeTab?.webView ?: return
    ModaFoxGecko.syncThen { webView.reload() }
}

internal fun MainActivity.applyDoNotTrackSettings() {
    org.modafox.browser.privacy.PrivacyPrefs.applyDoNotTrack(isDoNotTrackActive())
    tabManager.tabs.forEach { addDoNotTrackScript(it) }
    reloadActiveTabWithHeaders()
}

internal fun MainActivity.buildUserAgent(): String {
    if (!isDesktopMode) return ModaFoxGecko.defaultUserAgent()
    val major = ModaFoxGecko.geckoVersion.substringBefore('.')
    return "Mozilla/5.0 (X11; Linux x86_64; rv:$major.0) Gecko/20100101 Firefox/$major.0"
}

internal fun MainActivity.applyWebDarkMode(webView: ModaFoxWebView) {
    val theme = prefs.getString("app_theme", "system") ?: "system"
    val chrome = org.modafox.browser.ui.theme.resolveThemeChrome(
        this,
        if (ThemeMode.isLight(theme)) "light" else "dark",
        prefs.getString("accent_color", "material_you") ?: "material_you",
        prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
    )
    webView.setLoadingBackground(chrome.background, true)
    ModaFoxGecko.setDarkMode(
        when {
            ThemeMode.isLight(theme) -> 1
            theme == "dark" -> 2
            else -> 0
        }
    )
    ModaFoxGecko.applyColorFilter(this)
}

internal fun MainActivity.applyWebDarkModeToAllTabs() {
    tabManager.tabs.forEach { applyWebDarkMode(it.webView) }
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

internal fun MainActivity.applyUserAgentMetadata(webView: ModaFoxWebView) {}

internal fun MainActivity.applyUserAgent() {
    val ua = buildUserAgent()
    tabManager.tabs.forEach {
        it.webView.settings.userAgentString = ua
        applyUserAgentMetadata(it.webView)
    }
    tabManager.activeTab?.webView?.reload()
}

internal fun MainActivity.addDesktopScript(tab: BrowserTab? = null) {
    ModaFoxGecko.setScript("desktop", if (isDesktopMode) loadJsAsset("desktop_mode.js") else null)
}

internal fun MainActivity.removeDesktopScript(tab: BrowserTab? = null) {}

internal fun MainActivity.isDesktopModeSaveStateEnabled(): Boolean =
    prefs.getString(
        org.modafox.browser.settings.desktopmode.DesktopModeActivity.PREF_DESKTOP_MODE_SAVE_STATE,
        org.modafox.browser.settings.desktopmode.DesktopModeActivity.VALUE_SAVE_STATE
    ) == org.modafox.browser.settings.desktopmode.DesktopModeActivity.VALUE_SAVE_STATE

internal fun MainActivity.applyDesktopModeToTabs() {
    val ua = buildUserAgent()
    tabManager.tabs.forEach { tab ->
        tab.webView.settings.userAgentString = ua
        applyUserAgentMetadata(tab.webView)
    }
    addDesktopScript()
}

internal fun MainActivity.syncDesktopModeForUrl(url: String): Boolean {
    if (!url.startsWith("http") || org.modafox.browser.browser.home.isModaFoxHomeUrl(url)) return false
    val host = runCatching { android.net.Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return false
    val shouldSaveState = isDesktopModeSaveStateEnabled()
    val domain = registeredDomain(host)
    val optedOut = tabManager.activeTab?.isIncognito == true && domain in desktopModeOptOutDomains
    val isSaved = shouldSaveState && !optedOut &&
        org.modafox.browser.settings.sitepermissions.SitePermissionManager.getState(
            this, host, org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.TYPE_DESKTOP_MODE
        ) != null
    val lockedHost = desktopModeHost
    val enable = when {
        isSaved -> true
        !isDesktopMode -> false
        !shouldSaveState || lockedHost == null -> true
        else -> registeredDomain(lockedHost) == domain
    }
    desktopModeHost = if (enable) host else null
    if (enable == isDesktopMode) return false
    isDesktopMode = enable
    applyDesktopModeToTabs()
    return true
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

internal fun MainActivity.addBackgroundPlaybackScript() {
    val enabled = org.modafox.browser.media.MediaPlaybackSettings.isBackgroundPlaybackEnabled(this)
    ModaFoxGecko.setScript("backgroundPlayback", if (enabled) loadJsAsset("background_playback.js") else null)
}

internal fun MainActivity.syncGlobalScripts() {
    addBackgroundPlaybackScript()
    addVideoTakeoverScript()
    addDesktopScript()
    addDoNotTrackScript()
}
