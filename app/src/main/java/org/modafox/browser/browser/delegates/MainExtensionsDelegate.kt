package org.modafox.browser.browser.delegates

import org.modafox.browser.browser.MainActivity
import org.modafox.browser.extensions.ModaFoxExtensions

internal fun MainActivity.setupExtensions() {
    ModaFoxExtensions.tabOpenerOwner = this
    ModaFoxExtensions.tabOpener = { req ->
        runCatching {
            val openerId = tabManager.activeTab?.id
            val resolvedUrl = if (req.url == "about:blank") getHomepageUrl(req.isPrivate) else req.url
            val profileId = if (req.isPrivate) {
                org.modafox.browser.profiles.WebProfiles.DEFAULT_ID
            } else {
                activeProfileId()
            }
            val tab = if (req.active) {
                openNewTab(
                    isIncognito = req.isPrivate,
                    url = resolvedUrl,
                    openerTabId = openerId,
                    profileId = profileId
                )
            } else {
                openNewTabInBackground(
                    url = resolvedUrl,
                    openerTabId = openerId,
                    isIncognitoOverride = req.isPrivate
                )
            }
            if (req.pinned && !tab.isPinned) {
                tabManager.setPinned(listOf(tab.id), true)
                onTabGroupsChanged()
            }
            req.index?.let { targetIndex ->
                val scopeTabs = tabManager.tabs.filter {
                    it.isIncognito == tab.isIncognito && (tab.isIncognito || it.profileId == tab.profileId)
                }
                val currentPos = scopeTabs.indexOfFirst { it.id == tab.id }
                if (currentPos != -1 && scopeTabs.size > 1) {
                    val clamped = targetIndex.coerceIn(0, scopeTabs.lastIndex)
                    if (clamped != currentPos) {
                        val reordered = scopeTabs.map { it.id }.toMutableList()
                        reordered.removeAt(currentPos)
                        reordered.add(clamped, tab.id)
                        tabManager.reorderTo(reordered)
                        onTabGroupsChanged()
                    }
                }
            }
            tab.webView.session
        }.getOrNull()
    }
    ModaFoxExtensions.tabCloser = { session ->
        val index = tabManager.tabs.indexOfFirst { it.webView.session === session }
        if (index != -1) {
            onTabClosed(index)
            true
        } else {
            false
        }
    }
    ModaFoxExtensions.tabUpdater = { session, details ->
        val tab = tabManager.tabs.firstOrNull { it.webView.session === session }
        if (tab == null) {
            false
        } else {
            details.url?.takeIf { it.isNotBlank() }?.let { newUrl ->
                tab.webView.loadUrl(newUrl)
            }
            details.muted?.let { wantMuted ->
                if (tab.webView.audioState.muted != wantMuted) tab.webView.setAudioMuted(wantMuted)
            }
            details.pinned?.let { wantPinned ->
                if (tab.isPinned != wantPinned) {
                    tabManager.setPinned(listOf(tab.id), wantPinned)
                    onTabGroupsChanged()
                }
            }
            if (details.active == true && tabManager.activeTab?.id != tab.id) {
                focusTabById(tab.id)
            }
            true
        }
    }
}

internal fun MainActivity.teardownExtensions() {
    if (ModaFoxExtensions.tabOpenerOwner === this) {
        ModaFoxExtensions.tabOpener = null
        ModaFoxExtensions.tabCloser = null
        ModaFoxExtensions.tabUpdater = null
        ModaFoxExtensions.tabOpenerOwner = null
    }
}
