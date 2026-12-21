package org.modafox.browser.browser.delegates
import org.modafox.browser.browser.find.closeFindForTab
import org.modafox.browser.browser.MainActivity

import android.annotation.SuppressLint
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.modafox.browser.R
import org.modafox.browser.browser.localfile.LocalFilePayload
import org.modafox.browser.browser.localfile.LocalFileRequest
import org.modafox.browser.browser.localfile.LocalFileViewer
import org.modafox.browser.tabs.BrowserTab
import org.modafox.browser.profiles.WebProfiles
import org.modafox.browser.tabs.InactiveTabsPolicy
import org.modafox.browser.tabs.SavedTab
import org.modafox.browser.tabs.TabGroupPrefs
import org.modafox.browser.tabs.TabSessionManager
import org.modafox.browser.tabs.TabThumbnailCache
import org.modafox.browser.browser.webview.ModaFoxAutofill
import org.modafox.browser.browser.webview.ModaFoxWebChromeClient
import org.modafox.browser.browser.webview.ModaFoxWebViewClient
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.browser.webview.ModaFoxPopupWindow

internal const val PREF_REMEMBER_BROWSING_MODE = "remember_browsing_mode"
internal const val PREF_LAST_BROWSING_MODE_INCOGNITO = "last_browsing_mode_incognito"

internal fun MainActivity.recordBrowsingMode() {
    val tab = tabManager.activeTab ?: return
    if (tab.isRefreshLinkTab || tab.shortcutId != null || tabManager.isGhostTab(tab)) return
    prefs.edit().putBoolean(PREF_LAST_BROWSING_MODE_INCOGNITO, tab.isIncognito).apply()
}

internal fun MainActivity.shouldReopenInIncognito(): Boolean =
    prefs.getBoolean(PREF_REMEMBER_BROWSING_MODE, false) &&
        prefs.getBoolean(PREF_LAST_BROWSING_MODE_INCOGNITO, false)

internal fun MainActivity.closeAllIncognitoTabs() {
    if (tabManager.activeTab?.isIncognito == true) {
        val target = tabManager.tabs
            .filter { !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it) }
            .maxByOrNull { it.lastActiveAt }
        if (target != null) {
            tabManager.switchTo(tabManager.tabs.indexOf(target))
            attachActiveWebView()
        }
    }
    tabManager.tabs.filter { it.isIncognito }.map { it.id }.forEach { id ->
        val index = tabManager.tabs.indexOfFirst { it.id == id }
        if (index >= 0) onTabClosed(index)
    }
    if (tabManager.activeTab?.isIncognito != false && !uiState.tabSwitcherOpen) switchToTabMode(false)
    if (tabManager.tabs.none { it.isIncognito }) {
        org.modafox.browser.privacy.PrivacyGuard.onIncognitoTabsCleared()
    }
    onTabGroupsChanged()
    recordBrowsingMode()
    if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
        tabManager.activeTab?.webView?.onBackground()
    }
}

private const val SESSION_STATE_SAVE_DEBOUNCE_MS = 1500L

internal fun MainActivity.scheduleSaveTabs() {
    if (isFinishing || isDestroyed) return
    if (org.modafox.browser.privacy.PrivacyPrefs.closesTabsOnExit(prefs)) return
    saveTabsHandler.removeCallbacks(debouncedSaveTabsRunnable)
    saveTabsHandler.postDelayed(debouncedSaveTabsRunnable, SESSION_STATE_SAVE_DEBOUNCE_MS)
}

internal fun MainActivity.cancelScheduledSaveTabs() {
    saveTabsHandler.removeCallbacks(debouncedSaveTabsRunnable)
}

internal fun MainActivity.saveTabs() {
    flushDeferredTabRestore()
    cancelScheduledSaveTabs()
    tabManager.touchActive()
    val activeTab = tabManager.activeTab
    val restoreActiveId = if (activeTab != null && tabManager.isFramelessGhost(activeTab)) {
        activeTab.previousTabId
    } else {
        null
    }
    val savedTabs = tabManager.tabs
        .filter { !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isFramelessGhost(it) }
        .mapIndexedNotNull { index, tab ->
            val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.url.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: return@mapIndexedNotNull null
            val sessionState = if (org.modafox.browser.browser.home.isModaFoxHomeUrl(url)) {
                null
            } else {
                tab.pendingSessionState ?: tab.webView.serializedSessionState()
            }
            SavedTab(
                position = index,
                url = url,
                title = tab.title,
                isActive = if (restoreActiveId != null) tab.id == restoreActiveId else tab == tabManager.activeTab,
                tabId = tab.id,
                shortcutId = tab.shortcutId,
                lastActiveAt = tab.lastActiveAt,
                profileId = tab.profileId,
                groupId = tab.groupId,
                isPinned = tab.isPinned,
                sessionState = sessionState
            )
        }
    val savedGroupIds = savedTabs.mapNotNull { it.groupId }.toSet()
    val savedGroups = tabManager.groups.filter { !it.isIncognito && it.id in savedGroupIds }
    TabSessionManager.saveAsync(this, savedTabs, savedGroups)
    persistAllShortcutTabGroups()
}

internal fun MainActivity.discardSavedTabs() {
    deferredTabRestore = null
    cancelScheduledSaveTabs()
    TabSessionManager.awaitPendingWrites()
    TabSessionManager.clear(this)
    TabSessionManager.clearClosed(this)
    TabThumbnailCache.pruneDisk(this, emptySet())
}

internal fun MainActivity.discardSavedTabsAsync() {
    deferredTabRestore = null
    cancelScheduledSaveTabs()
    TabSessionManager.clearAsync(this)
    TabSessionManager.clearClosedAsync(this)
    TabThumbnailCache.pruneDisk(this, emptySet())
}

internal fun MainActivity.restoreTabs(deferAll: Boolean = false): Boolean {
    val preloaded = TabSessionManager.consumePreloaded(this)
    val groupsEnabled = TabGroupPrefs.isEnabled(prefs)
    val savedTabs: List<SavedTab>
    val allGroups: List<org.modafox.browser.tabs.TabGroup>
    if (preloaded != null) {
        savedTabs = preloaded.tabs.filter { it.shortcutId == null }
        allGroups = preloaded.groups
    } else {
        TabSessionManager.awaitPendingWrites()
        migrateTabsFromPrefsIfNeeded()
        savedTabs = TabSessionManager.load(this).filter { it.shortcutId == null }
        allGroups = if (groupsEnabled) TabSessionManager.loadGroups(this) else emptyList()
    }
    if (savedTabs.isEmpty()) {
        TabThumbnailCache.pruneDisk(this, emptySet())
        return false
    }
    val referencedGroupIds = savedTabs.mapNotNull { it.groupId }.toSet()
    val filteredGroups = if (groupsEnabled) allGroups.filter { it.id in referencedGroupIds } else emptyList()
    filteredGroups.forEach { tabManager.restoreGroup(it) }
    if (deferAll) {
        deferredTabRestore = MainActivity.DeferredTabRestore(
            allSavedTabs = savedTabs,
            groups = filteredGroups,
            groupsEnabled = groupsEnabled,
            skipTabId = null,
            insertBeforeForeground = true
        )
        updateTabCount()
        return true
    }
    val activeIndex = savedTabs.indexOfFirst { it.isActive }.coerceAtLeast(0)
    val activeSaved = savedTabs[activeIndex]
    val activeTab = createRestoredTab(activeSaved, deferLoad = false, groupsEnabled = groupsEnabled)
    tabManager.add(activeTab)
    activeTab.lastActiveAt = activeSaved.lastActiveAt
    tabManager.switchTo(tabManager.tabs.indexOfFirst { it.id == activeSaved.tabId }.coerceAtLeast(0))
    attachActiveWebView()
    if (savedTabs.size > 1) {
        deferredTabRestore = MainActivity.DeferredTabRestore(
            allSavedTabs = savedTabs,
            groups = filteredGroups,
            groupsEnabled = groupsEnabled,
            skipTabId = activeSaved.tabId,
            insertBeforeForeground = false
        )
        updateTabCount()
    } else {
        tabManager.pruneEmptyGroups()
        TabThumbnailCache.pruneDisk(this, savedTabs.map { it.tabId }.toSet())
    }
    return true
}

internal fun MainActivity.flushDeferredTabRestore() {
    val pending = deferredTabRestore ?: return
    deferredTabRestore = null
    if (isFinishing || isDestroyed) return
    val currentActiveId = tabManager.activeTab?.id
    val before = ArrayList<BrowserTab>()
    val after = ArrayList<BrowserTab>()
    var seenSkipped = false
    pending.allSavedTabs.forEach { saved ->
        if (pending.skipTabId != null && saved.tabId == pending.skipTabId) {
            seenSkipped = true
            return@forEach
        }
        if (tabManager.tabs.any { it.id == saved.tabId }) return@forEach
        val tab = createRestoredTab(saved, deferLoad = true, groupsEnabled = pending.groupsEnabled)
        tab.lastActiveAt = saved.lastActiveAt
        if (pending.insertBeforeForeground || !seenSkipped) before.add(tab) else after.add(tab)
    }
    pending.groups.forEach { tabManager.restoreGroup(it) }
    tabManager.insertRestoredBatch(before, after, currentActiveId)
    TabThumbnailCache.pruneDisk(this, pending.allSavedTabs.map { it.tabId }.toSet())
    updateTabCount()
}

internal fun MainActivity.closeInactiveTabs() {
    val setting = InactiveTabsPolicy.normalize(prefs.getString(InactiveTabsPolicy.PREF_DELETE_INACTIVE_TABS, null))
    if (setting == InactiveTabsPolicy.NEVER) return
    tabManager.touchActive()
    val activeId = tabManager.activeTab?.id ?: return
    val threshold = InactiveTabsPolicy.thresholdMillis(setting)
    val now = System.currentTimeMillis()
    val expired = tabManager.tabs.filter { tab ->
        tab.id != activeId &&
            !tab.isRefreshLinkTab &&
            !tabManager.isGhostTab(tab) &&
            !tab.isPinned &&
            !tab.webView.isMediaPlaying &&
            now - tab.lastActiveAt >= threshold
    }
    if (expired.isEmpty()) return
    recordClosedTabs(expired, now)
    expired.forEach { tab ->
        org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(tab.id)
        org.modafox.browser.mediacapture.MediaCaptureStore.removeTab(tab.id)
        if (!tab.isIncognito) org.modafox.browser.ui.FaviconCache.evict(this, tab.url)
        TabThumbnailCache.evict(this, tab.id)
        val index = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (index != -1) tabManager.closeTab(index)
    }
    val activeIndex = tabManager.tabs.indexOfFirst { it.id == activeId }
    if (activeIndex != -1) tabManager.activeIndex = activeIndex
    updateTabCount()
    saveTabs()
}

internal fun MainActivity.captureActiveTabThumbnail() {
    if (uiState.isHomePage) {
        uiState.homeThumbnailCapture?.invoke()
        return
    }
    val tab = tabManager.activeTab ?: return
    TabThumbnailCache.capture(tab.id, tab.webView, tab.isIncognito)
}

private fun MainActivity.migrateTabsFromPrefsIfNeeded() {
    if (!prefs.contains("saved_tab_urls")) return
    if (!TabSessionManager.isEmpty(this)) return
    val savedUrls = prefs.getString("saved_tab_urls", null)
        ?.split("\n")
        ?.filter { it.isNotEmpty() }
        ?: return
    if (savedUrls.isEmpty()) return
    val activeIdx = prefs.getInt("saved_tab_active", 0).coerceIn(0, savedUrls.lastIndex)
    val migratedTabs = savedUrls.mapIndexed { index, url ->
        SavedTab(
            position = index,
            url = url,
            title = "",
            isActive = index == activeIdx,
            tabId = java.util.UUID.randomUUID().toString()
        )
    }
    TabSessionManager.save(this, migratedTabs)
    prefs.edit()
        .remove("saved_tab_urls")
        .remove("saved_tab_active")
        .apply()
}

private fun MainActivity.createRestoredTab(
    saved: SavedTab,
    deferLoad: Boolean,
    groupsEnabled: Boolean
): BrowserTab = buildSilentTab(
    url = saved.url,
    id = saved.tabId,
    shortcutId = saved.shortcutId,
    deferLoad = deferLoad,
    title = saved.title,
    profileId = saved.profileId,
    groupId = saved.groupId.takeIf { groupsEnabled },
    isPinned = saved.isPinned,
    isIncognito = false,
    sessionState = saved.sessionState
)

@SuppressLint("SetJavaScriptEnabled")
private fun MainActivity.buildSilentTab(
    url: String,
    id: String = java.util.UUID.randomUUID().toString(),
    shortcutId: String? = null,
    deferLoad: Boolean = false,
    title: String? = null,
    profileId: String = WebProfiles.DEFAULT_ID,
    groupId: String? = null,
    isPinned: Boolean = false,
    isIncognito: Boolean = false,
    sessionState: String? = null
): BrowserTab {
    val resolvedProfile = if (isIncognito) WebProfiles.DEFAULT_ID else WebProfiles.resolve(this, profileId)
    val shouldDefer = deferLoad && !isIncognito
    val deferSessionOpen = shouldDefer || org.modafox.browser.browser.home.isModaFoxHomeUrl(url)
    val webView = createModaFoxWebView(isIncognito, resolvedProfile, deferSessionOpen)
    val tab = BrowserTab(
        id = id,
        url = url,
        isIncognito = isIncognito,
        shortcutId = shortcutId,
        profileId = WebProfiles.profileOf(webView),
        groupId = groupId,
        isPinned = isPinned,
        webView = webView
    )
    if (!title.isNullOrBlank()) tab.title = title
    webView.webViewClient = ModaFoxWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { u -> if (tabManager.activeTab?.id == tab.id) onPageStarted(u) },
        onPageFinishedCallback = { u -> if (tabManager.activeTab?.id == tab.id) onPageFinished(u) },
        onTabUrlUpdatedCallback = { wv, u -> onTabUrlUpdated(wv, u) },
        onNavigationStateChangedCallback = { if (tabManager.activeTab?.id == tab.id) updateNavigationState() },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ModaFoxWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { t ->
            tab.title = t
            if (tabManager.activeTab?.id == tab.id) updateTabCount() else if (uiState.tabStrip != null) refreshTabStrip()
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { u -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(u) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, tab.isIncognito, tab.id)
        },
        onCloseWindowRequest = {
            if ((tab.webView.url ?: tab.url).startsWith("moz-extension://", true)) {
                org.modafox.browser.browser.webview.ModaFoxGecko.main.post {
                    if (tabManager.activeTab?.id == tab.id) closePopupTabToOpener(tab)
                    else {
                        val idx = tabManager.tabs.indexOfFirst { it.id == tab.id }
                        if (idx >= 0) onTabClosed(idx)
                    }
                }
            }
        }
    )
    if (shouldDefer) {
        tab.pendingUrl = url
        tab.pendingSessionState = sessionState
    } else if (!sessionState.isNullOrBlank() && !isIncognito && !org.modafox.browser.browser.home.isModaFoxHomeUrl(url)) {
        webView.restoreSessionState(sessionState, url)
    } else {
        webView.loadUrl(url)
    }
    return tab
}

@SuppressLint("SetJavaScriptEnabled")
internal fun MainActivity.openNewTabSilent(
    url: String,
    id: String = java.util.UUID.randomUUID().toString(),
    shortcutId: String? = null,
    deferLoad: Boolean = false,
    title: String? = null,
    profileId: String = WebProfiles.DEFAULT_ID,
    groupId: String? = null,
    isPinned: Boolean = false,
    isIncognito: Boolean = false,
    sessionState: String? = null
) {
    val tab = buildSilentTab(url, id, shortcutId, deferLoad, title, profileId, groupId, isPinned, isIncognito, sessionState)
    tabManager.add(tab)
}

internal fun MainActivity.openNewTabInBackground(
    url: String,
    openerTabId: String? = null,
    isIncognitoOverride: Boolean? = null,
    discarded: Boolean = false
): BrowserTab {
    val sourceTab = openerTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } } ?: tabManager.activeTab
    val isIncognito = isIncognitoOverride ?: (sourceTab?.isIncognito == true)
    val sourceProfile = if (isIncognito) {
        org.modafox.browser.profiles.WebProfiles.DEFAULT_ID
    } else {
        sourceTab?.takeIf { !it.isIncognito }?.profileId ?: tabManager.activeProfileId
    }
    val webView = createModaFoxWebView(isIncognito, WebProfiles.resolve(this, sourceProfile))
    val inheritedGroupId = sourceTab?.groupId
    val tab = BrowserTab(url = url, isIncognito = isIncognito, openerTabId = openerTabId, profileId = WebProfiles.profileOf(webView), groupId = inheritedGroupId, webView = webView)
    tabManager.addInBackground(tab)
    webView.webViewClient = ModaFoxWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageStarted(url) },
        onPageFinishedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageFinished(url) },
        onTabUrlUpdatedCallback = { wv, url -> onTabUrlUpdated(wv, url) },
        onNavigationStateChangedCallback = { if (tabManager.activeTab?.id == tab.id) updateNavigationState() },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ModaFoxWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            tab.title = title
            if (tabManager.activeTab?.id == tab.id) updateTabCount() else if (uiState.tabStrip != null) refreshTabStrip()
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { url -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(url) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, tab.isIncognito, tab.id)
        },
        onCloseWindowRequest = {
            if ((tab.webView.url ?: tab.url).startsWith("moz-extension://", true)) {
                org.modafox.browser.browser.webview.ModaFoxGecko.main.post {
                    if (tabManager.activeTab?.id == tab.id) closePopupTabToOpener(tab)
                    else {
                        val idx = tabManager.tabs.indexOfFirst { it.id == tab.id }
                        if (idx >= 0) onTabClosed(idx)
                    }
                }
            }
        }
    )
    val resolvedUrl = prepareTabUrlForDesktopMode(tab, url)
    tab.url = resolvedUrl
    if (discarded) {
        tab.pendingUrl = resolvedUrl
    } else {
        webView.loadUrl(resolvedUrl)
    }
    webView.onPause()
    trimBackgroundTabs()
    updateTabCount()
    return tab
}

internal fun MainActivity.activeProfileId(): String = tabManager.activeProfileId

internal fun MainActivity.applyActiveProfile(profileId: String) {
    val resolved = WebProfiles.resolve(this, profileId)
    tabManager.activeProfileId = resolved
    org.modafox.browser.profiles.ActiveProfile.set(this, resolved)
    org.modafox.browser.extensions.ModaFoxExtensions.applyProfile(resolved)
    uiState.profileRevision++
}

internal fun MainActivity.syncProfileToActiveTab(tab: BrowserTab) {
    if (tab.isIncognito || tabManager.effectiveShortcutId(tab) != null) return
    if (tab.profileId != tabManager.activeProfileId) applyActiveProfile(tab.profileId)
}

internal fun MainActivity.switchProfile(profileId: String) {
    flushDeferredTabRestore()
    val resolved = WebProfiles.resolve(this, profileId)
    val active = tabManager.activeTab
    if (active != null && !active.isIncognito && active.profileId == resolved) return
    captureActiveTabThumbnail()
    val index = tabManager.lastActiveTabIndexIn(resolved)
    if (index == -1) {
        openNewTab(isIncognito = false, profileId = resolved)
    } else {
        tabManager.switchTo(index)
        attachActiveWebView()
    }
    onTabGroupsChanged()
    if (uiState.tabStrip != null) refreshTabStrip()
    saveTabs()
}

internal fun MainActivity.wipeTemporaryIfUnused(profileId: String) {
    if (profileId == WebProfiles.DEFAULT_ID) return
    if (tabManager.tabs.any { !it.isIncognito && it.profileId == profileId }) return
    if (org.modafox.browser.profiles.ProfileRepository.get(this, profileId)?.temporary != true) return
    org.modafox.browser.profiles.ProfileWiper.eraseData(this, profileId, keepDownloads = false)
}

internal fun MainActivity.openNewTab(isIncognito: Boolean, url: String = getHomepageUrl(isIncognito), openerTabId: String? = null, shortcutId: String? = null, previousTabId: String? = null, profileId: String? = null, groupId: String? = null, popupWindow: ModaFoxPopupWindow? = null, localFile: LocalFilePayload? = null, pendingLocalFileName: String? = null, skipInitialAppPrompt: Boolean = false): BrowserTab {
    captureActiveTabThumbnail()
    val resolvedGroupId = groupId ?: openerTabId
        ?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
        ?.takeIf { it.isIncognito == isIncognito && shortcutId == null }
        ?.groupId
    val requestedProfile = when {
        isIncognito -> WebProfiles.DEFAULT_ID
        profileId != null -> profileId
        else -> openerTabId
            ?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
            ?.takeIf { !it.isIncognito }
            ?.profileId
            ?: tabManager.activeProfileId
    }
    val resolvedProfile = WebProfiles.resolve(this, requestedProfile)
    val inShortcut = shortcutId != null || openerTabId
        ?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
        ?.let { tabManager.effectiveShortcutId(it) } != null
    if (!isIncognito && !inShortcut && resolvedProfile != tabManager.activeProfileId) applyActiveProfile(resolvedProfile)
    val adoptSession = popupWindow?.session
    val deferHomeOpen = adoptSession == null && localFile == null && pendingLocalFileName == null && org.modafox.browser.browser.home.isModaFoxHomeUrl(url)
    val webView = createModaFoxWebView(isIncognito, resolvedProfile, deferOpen = deferHomeOpen, adoptSession = adoptSession)
    if (isIncognito && tabManager.tabs.none { it.isIncognito }) {
        org.modafox.browser.privacy.PrivacyGuard.unlockIncognito()
    }
    val tab = BrowserTab(
        isIncognito = isIncognito,
        url = if (deferHomeOpen) url else "",
        openerTabId = openerTabId,
        shortcutId = shortcutId,
        previousTabId = previousTabId,
        profileId = WebProfiles.profileOf(webView),
        groupId = resolvedGroupId,
        webView = webView
    )
    val index = tabManager.add(tab)
    webView.webViewClient = ModaFoxWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageStarted(url) },
        onPageFinishedCallback = { url -> if (tabManager.activeTab?.id == tab.id) onPageFinished(url) },
        onTabUrlUpdatedCallback = { wv, url -> onTabUrlUpdated(wv, url) },
        onNavigationStateChangedCallback = { if (tabManager.activeTab?.id == tab.id) updateNavigationState() },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ModaFoxWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            tab.title = title
            if (tabManager.activeTab?.id == tab.id) updateTabCount() else if (uiState.tabStrip != null) refreshTabStrip()
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { url -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(url) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, isIncognito, tab.id)
        },
        onCloseWindowRequest = {
            val isExtensionTab = (tab.webView.url ?: tab.url).startsWith("moz-extension://", true)
            if (adoptSession != null || isExtensionTab) {
                org.modafox.browser.browser.webview.ModaFoxGecko.main.post {
                    if (tabManager.activeTab?.id == tab.id) closePopupTabToOpener(tab)
                    else if (isExtensionTab) {
                        val idx = tabManager.tabs.indexOfFirst { it.id == tab.id }
                        if (idx >= 0) onTabClosed(idx)
                    }
                }
            }
        }
    )
    val localDisplayName = localFile?.displayName ?: pendingLocalFileName
    if (localDisplayName != null) {
        val displayUrl = "file:///$localDisplayName"
        tab.url = displayUrl
        tab.title = localDisplayName
        webView.prepareLocalDocument(localDisplayName)
    }
    tabManager.switchTo(index)
    attachActiveWebView()
    if (localFile != null) {
        popupWindow?.decline()
        val displayUrl = "file:///${localFile.displayName}"
        uiState.isHomePage = false
        updateAddressBar(displayUrl)
        updateTabCount()
        webView.loadLocalDocument(localFile)
    } else if (pendingLocalFileName != null) {
        popupWindow?.decline()
        val displayUrl = "file:///$pendingLocalFileName"
        uiState.isHomePage = false
        updateAddressBar(displayUrl)
        updateTabCount()
    } else if (popupWindow != null && adoptSession != null) {
        tab.url = url
        uiState.isHomePage = false
        updateAddressBar(url)
        popupWindow.accept()
        webView.bindAdoptedSession(url, popupWindow.title, popupWindow.isLoaded)
    } else {
        popupWindow?.decline()
        if (skipInitialAppPrompt) webView.webViewClient?.suppressInitialOpenInApp(url)
        loadUrl(url)
    }
    return tab
}

internal fun MainActivity.openLocalFile(request: LocalFileRequest, ensureFallbackTab: Boolean = false) {
    // content:// PDFs require no disk read; load immediately without hopping to Dispatchers.IO.
    if (request.kind == org.modafox.browser.browser.localfile.LocalFileKind.PDF &&
        request.uri.scheme.equals("content", ignoreCase = true)
    ) {
        openNewTab(
            isIncognito = false,
            localFile = LocalFilePayload.DirectUri(
                uri = request.uri.toString(),
                displayName = request.displayName,
                isContentUri = true
            )
        )
        return
    }
    val themePref = prefs.getString("app_theme", "system") ?: "system"
    val systemNight = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    val isDark = when (themePref) {
        "dark" -> true
        "light" -> false
        else -> systemNight
    }
    // Open the tab and GeckoSession immediately so Gecko boots its child processes in parallel
    // with the first UI frame and background file read/render.
    val tab = openNewTab(isIncognito = false, pendingLocalFileName = request.displayName)
    lifecycleScope.launch {
        val payload = withContext(Dispatchers.IO) {
            LocalFileViewer.prepare(applicationContext, request, isDark)
        }
        if (isFinishing || isDestroyed) return@launch
        val tabIdx = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (payload != null) {
            if (tabIdx != -1) tab.webView.loadLocalDocument(payload)
        } else {
            if (tabIdx != -1) {
                org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(tab.id)
                tabManager.closeTab(tabIdx)
            }
            if (tabManager.tabs.isEmpty()) {
                if (ensureFallbackTab) openNewTab(isIncognito = false, url = getHomepageUrl(false))
                else detachEmptyWebViewState()
            } else {
                attachActiveWebView()
            }
            android.widget.Toast.makeText(this@openLocalFile, R.string.local_file_open_failed, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun MainActivity.switchToTabMode(incognito: Boolean) {
    val index = tabManager.tabs.indexOfLast {
        it.isIncognito == incognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it)
    }
    if (index == -1) {
        openNewTab(isIncognito = incognito)
        return
    }
    captureActiveTabThumbnail()
    tabManager.switchTo(index)
    attachActiveWebView()
}

internal fun MainActivity.detachEmptyWebViewState() {
    dismissWebPermissionsForTab(exceptTabId = null)
    ModaFoxAutofill.cancel(this)
    webContainer.removeAllViews()
    org.modafox.browser.extensions.ModaFoxExtensions.setActiveSession(null)
    uiState.activeTabId = null
    uiState.isIncognito = false
    uiState.isDesktopMode = false
    org.modafox.browser.privacy.PrivacyGuard.refreshScreenGuard(this)
    uiState.isHomePage = true
    uiState.hasActiveUrl = false
    uiState.isBookmarked = false
    uiState.canGoBack = false
    uiState.canGoForward = false
    uiState.translateBarRequest = null
    resetProgressBar()
    updateAddressBar("")
    updateTabCount()
}

internal fun MainActivity.attachActiveWebView() {
    val tab = tabManager.activeTab ?: return
    dismissWebPermissionsForTab(exceptTabId = tab.id)
    closeFindForTab(tab.webView)
    val fullscreenWebView = fullscreenView as? ModaFoxWebView
    if (fullscreenWebView != null && fullscreenWebView !== tab.webView) {
        fullscreenWebView.broadcastScript("window.__modafoxVt&&window.__modafoxVt.release()")
        exitFullscreen()
    }
    tab.lastActiveAt = System.currentTimeMillis()
    ModaFoxAutofill.cancel(this)
    webContainer.removeAllViews()
    (tab.webView.parent as? android.view.ViewGroup)?.removeView(tab.webView)
    webContainer.addView(tab.webView, android.view.ViewGroup.LayoutParams(
        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        android.view.ViewGroup.LayoutParams.MATCH_PARENT
    ))
    autoDesktopPendingReload = null
    syncDesktopModeForUrl(tab.pendingUrl ?: tab.webView.url ?: tab.url, tab)
    val pendingUrl = tab.pendingUrl
    val pendingState = tab.pendingSessionState
    if (pendingUrl != null || pendingState != null) {
        tab.pendingUrl = null
        tab.pendingSessionState = null
        if (!pendingState.isNullOrBlank() && pendingUrl != null && !org.modafox.browser.browser.home.isModaFoxHomeUrl(pendingUrl)) {
            tab.webView.restoreSessionState(pendingState, pendingUrl)
        } else if (pendingUrl != null) {
            val resolvedUrl = prepareTabUrlForDesktopMode(tab, pendingUrl)
            tab.url = resolvedUrl
            tab.webView.webViewClient?.suppressInitialOpenInApp(resolvedUrl)
            tab.webView.loadUrl(resolvedUrl)
        }
    }
    updateIncognitoState(tab.isIncognito)
    uiState.activeTabId = tab.id
    org.modafox.browser.browser.devtools.DevToolsController.onActiveTabChanged(tab.id, tab.webView, tab.webView.url ?: tab.url)
    org.modafox.browser.extensions.ModaFoxExtensions.setActiveSession(tab.webView.session)
    updateSwipeRefreshColors(tab.isIncognito)
    syncProfileToActiveTab(tab)
    updateTabCount()
    val activeUrl = tab.webView.url ?: tab.url
    updateAddressBar(activeUrl)
    if (org.modafox.browser.browser.home.isModaFoxHomeUrl(activeUrl)) {
        uiState.pageLoadProgress = 100
        uiState.isPageLoading = false
    } else {
        uiState.pageLoadProgress = tab.webView.progress
        uiState.isPageLoading = tab.webView.progress < 100
    }
    updateNavigationState()
    updateBookmarkIcon()
    nestedScrollActive = false
    canvasTouchActive = false
    hasWebBottomNav = false
    animateBottomBarTo(0f, animated = false)
    attachScrollListener(tab.webView)
    syncTabPlayback()
    refreshVideoCandidates(tab.webView)
}

internal fun MainActivity.syncTabPlayback() {
    val activeId = tabManager.activeTab?.id
    tabManager.tabs.forEach { tab ->
        if (tab.id == activeId) {
            tab.webView.onResume()
        } else if (tab.pendingUrl == null) {
            tab.webView.onPause()
        }
    }
    trimBackgroundTabs()
}

internal fun MainActivity.focusTabById(tabId: String) {
    val index = tabManager.tabs.indexOfFirst { it.id == tabId }
    if (index < 0 || index == tabManager.activeIndex) return
    onTabSelected(index)
}

internal fun MainActivity.toggleTabMute(tabId: String) {
    val tab = tabManager.tabs.firstOrNull { it.id == tabId } ?: return
    tab.webView.setAudioMuted(!tab.webView.audioState.muted)
}

@SuppressLint("SetJavaScriptEnabled")
internal fun MainActivity.openRefreshLinkTab(url: String) {
    captureActiveTabThumbnail()
    val webView = createModaFoxWebView(false)
    val tab = BrowserTab(url = url, isRefreshLinkTab = true, webView = webView)
    val index = tabManager.add(tab)
    webView.webViewClient = ModaFoxWebViewClient(
        prefs = prefs,
        isActive = { tabManager.activeTab?.id == tab.id },
        onPageStartedCallback = { u -> if (tabManager.activeTab?.id == tab.id) onPageStarted(u) },
        onPageFinishedCallback = { u -> if (tabManager.activeTab?.id == tab.id) onPageFinished(u) },
        onTabUrlUpdatedCallback = { wv, u -> onTabUrlUpdated(wv, u) },
        onNavigationStateChangedCallback = { if (tabManager.activeTab?.id == tab.id) updateNavigationState() },
        getDesktopHeaders = { buildRequestHeaders() },
        getTabId = { tab.id },
        isIncognito = { tab.isIncognito },
        onHttpAuthRequest = { request -> onHttpAuthRequest(request) },
        onSslWarning = { request -> onSslWarningRequest(request) },
        onHttpsOnlyBlocked = { request -> onHttpsOnlyBlockedRequest(request) }
    )
    webView.webChromeClient = ModaFoxWebChromeClient(
        isActive = { tabManager.activeTab?.id == tab.id },
        onTitleChanged = { title ->
            tab.title = title
            if (tabManager.activeTab?.id == tab.id) updateTabCount() else if (uiState.tabStrip != null) refreshTabStrip()
        },
        onProgressChanged = { progress -> if (tabManager.activeTab?.id == tab.id) onProgressChanged(progress) },
        onUrlChanged = { u -> if (tabManager.activeTab?.id == tab.id) updateAddressBar(u) },
        onFullscreenShow = { view, cb -> onShowCustomView(view, cb) },
        onFullscreenHide = { onPageFullscreenHidden() },
        onFileChooser = { callback, params -> onShowFileChooser(callback, params) },
        onWebPermissionRequest = { request -> onWebPermissionRequest(request) },
        onGeolocationRequest = { origin, callback -> onWebGeolocationRequest(origin, callback) },
        onJsDialog = { request -> onJsDialogRequest(request) },
        isFullscreenActive = { uiState.isFullscreen },
        onPopupWindowRequest = { popup ->
            showPopupAlertDialog(popup, false, tab.id)
        }
    )
    tabManager.switchTo(index)
    attachActiveWebView()
    loadUrl(url)
}

internal fun MainActivity.cleanupRefreshLinkTabs() {
    val previousIndex = refreshLinkSession?.previousTabIndex ?: -1
    val indices = tabManager.tabs.indices.filter { tabManager.tabs[it].isRefreshLinkTab }.reversed()
    for (i in indices) {
        tabManager.tabs.getOrNull(i)?.let { org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(it.id) }
        tabManager.closeTab(i)
    }
    resetProgressBar()
    if (tabManager.tabs.isEmpty()) {
        openNewTab(isIncognito = false, url = getHomepageUrl(false))
        return
    }
    val targetIndex = when {
        previousIndex in tabManager.tabs.indices -> previousIndex
        else -> (tabManager.tabs.size - 1).coerceAtLeast(0)
    }
    tabManager.switchTo(targetIndex)
    attachActiveWebView()
}

internal fun MainActivity.closePopupTabToOpener(tab: BrowserTab): Boolean {
    val openerId = tab.openerTabId ?: return false
    return closeTabAndSwitchTo(tab, openerId)
}

internal fun MainActivity.closeTabOnBack(tab: BrowserTab): Boolean =
    when (prefs.getString("back_close_tab", "opener") ?: "opener") {
        "never" -> false
        "any" -> closePopupTabToOpener(tab) || closeTabToLastUsed(tab)
        else -> closePopupTabToOpener(tab)
    }

private fun MainActivity.closeTabToLastUsed(tab: BrowserTab): Boolean {
    if (tab.isPinned || tab.isRefreshLinkTab) return false
    val shortcutId = tabManager.effectiveShortcutId(tab)
    val target = tabManager.tabs
        .filter {
            it.id != tab.id && !it.isRefreshLinkTab &&
                it.isIncognito == tab.isIncognito &&
                (tab.isIncognito || it.profileId == tab.profileId) &&
                tabManager.effectiveShortcutId(it) == shortcutId
        }
        .maxByOrNull { it.lastActiveAt } ?: return false
    return closeTabAndSwitchTo(tab, target.id)
}

private fun MainActivity.closeTabAndSwitchTo(tab: BrowserTab, targetId: String): Boolean {
    if (tabManager.tabs.none { it.id == targetId }) return false
    val closingIndex = tabManager.tabs.indexOfFirst { it.id == tab.id }
    if (closingIndex !in tabManager.tabs.indices) return false

    org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(tab.id)
    uiState.megaOffers.remove(tab.id)
    org.modafox.browser.mediacapture.MediaCaptureStore.removeTab(tab.id)
    if (!tab.isIncognito) org.modafox.browser.ui.FaviconCache.evict(this, tab.url)
    TabThumbnailCache.evict(this, tab.id)
    tabManager.closeTab(closingIndex)
    resetProgressBar()

    val restoredIndex = tabManager.tabs.indexOfFirst { it.id == targetId }
    if (restoredIndex !in tabManager.tabs.indices) return false
    tabManager.switchTo(restoredIndex)
    attachActiveWebView()
    return true
}
