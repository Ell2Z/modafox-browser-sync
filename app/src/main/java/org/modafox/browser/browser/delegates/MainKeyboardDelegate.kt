package org.modafox.browser.browser.delegates

import android.view.KeyEvent
import org.modafox.browser.browser.AddressBarPosition
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.find.handleFindShortcut
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.privacy.PrivacyGuard
import org.modafox.browser.tabs.TabSessionManager

internal fun MainActivity.handleKeyboardShortcut(event: KeyEvent): Boolean {
    if (event.action != KeyEvent.ACTION_DOWN) return false
    if (uiState.isIncognito && PrivacyGuard.isIncognitoLocked(uiState.hasIncognitoTabs)) return false
    if (uiState.qrScannerOpen) return false
    if (hasBlockingBrowserDialog()) return false

    if (handleFindShortcut(event)) return true

    val ctrl = event.isCtrlPressed
    val shift = event.isShiftPressed
    val alt = event.isAltPressed
    val isRepeat = event.repeatCount > 0

    // Fullscreen video player shortcuts (tablets / Chromebooks / hardware keyboards)
    if (uiState.isFullscreen && uiState.video.active && !uiState.video.inPip && !ctrl && !alt) {
        val skip = org.modafox.browser.browser.video.VideoPlayerSettings.DEFAULT_SKIP_SECONDS
        when {
            !shift && (event.keyCode == KeyEvent.KEYCODE_SPACE || event.keyCode == KeyEvent.KEYCODE_K) -> {
                if (!isRepeat) setVideoPaused(!uiState.video.paused)
                return true
            }
            !shift && (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT || event.keyCode == KeyEvent.KEYCODE_J) -> {
                skipVideo(-skip)
                return true
            }
            !shift && (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || event.keyCode == KeyEvent.KEYCODE_L) -> {
                skipVideo(skip)
                return true
            }
            !shift && event.keyCode == KeyEvent.KEYCODE_M -> {
                if (!isRepeat) setVideoMuted(!uiState.video.muted)
                return true
            }
            shift && event.keyCode == KeyEvent.KEYCODE_N && uiState.video.canNext -> {
                if (!isRepeat) videoPlayerController().playNext()
                return true
            }
            shift && event.keyCode == KeyEvent.KEYCODE_P && uiState.video.canPrevious -> {
                if (!isRepeat) videoPlayerController().playPrevious()
                return true
            }
            !shift && (event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_F) -> {
                if (!isRepeat) exitFullscreen()
                return true
            }
        }
    }

    // Global tab, search, and reopen shortcuts
    when {
        ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_T -> {
            if (isRepeat) return true
            openTabWithAddressFocus(isIncognito = false)
            return true
        }
        ctrl && !alt && shift && event.keyCode == KeyEvent.KEYCODE_N -> {
            if (isRepeat) return true
            openTabWithAddressFocus(isIncognito = true)
            return true
        }
        ctrl && !alt && shift && event.keyCode == KeyEvent.KEYCODE_T -> {
            if (isRepeat) return true
            reopenLastClosedTabShortcut()
            return true
        }
        (ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_L) ||
            (alt && !ctrl && !shift && event.keyCode == KeyEvent.KEYCODE_D) ||
            (!ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_F6) -> {
            if (isRepeat) return true
            focusAddressBarAndSelectAll()
            return true
        }
    }

    if (uiState.tabSwitcherOpen) return false

    // Active tab navigation, close, reload, and tab cycling shortcuts
    return when {
        ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_W -> {
            if (!isRepeat) closeActiveTabShortcut()
            true
        }
        (ctrl && !alt && event.keyCode == KeyEvent.KEYCODE_R) ||
            (!ctrl && !alt && event.keyCode == KeyEvent.KEYCODE_F5) -> {
            if (!isRepeat) reloadActiveTabShortcut(bypassCache = shift)
            true
        }
        ctrl && !alt && event.keyCode == KeyEvent.KEYCODE_TAB -> {
            cycleTab(if (shift) -1 else 1)
            true
        }
        ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_PAGE_DOWN -> {
            cycleTab(1)
            true
        }
        ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_PAGE_UP -> {
            cycleTab(-1)
            true
        }
        alt && !ctrl && !shift && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
            !uiState.searchOverlayOpen && !uiState.find.open -> {
            navGoBack()
            true
        }
        ((alt && !ctrl && !shift && event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) ||
            (!ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_FORWARD)) &&
            !uiState.searchOverlayOpen && !uiState.find.open -> {
            navGoForward()
            true
        }
        ((!ctrl && !alt && !shift && event.keyCode == KeyEvent.KEYCODE_F12) ||
            (ctrl && shift && !alt && (event.keyCode == KeyEvent.KEYCODE_I || event.keyCode == KeyEvent.KEYCODE_J || event.keyCode == KeyEvent.KEYCODE_C))) &&
            prefs.getBoolean(ModaFoxGecko.PREF_DEVTOOLS, false) -> {
            if (!isRepeat) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_J -> onMenuDevTools(org.modafox.browser.browser.devtools.DevToolsTab.CONSOLE, false)
                    KeyEvent.KEYCODE_C -> onMenuDevTools(org.modafox.browser.browser.devtools.DevToolsTab.ELEMENTS, true)
                    else -> {
                        val activeId = tabManager.activeTab?.id
                        if (org.modafox.browser.browser.devtools.DevToolsController.isOpenFor(activeId)) {
                            org.modafox.browser.browser.devtools.DevToolsController.close(activeId)
                        } else {
                            onMenuDevTools()
                        }
                    }
                }
            }
            true
        }
        else -> false
    }
}

private fun MainActivity.hasBlockingBrowserDialog(): Boolean =
    uiState.jsDialogRequest != null ||
        uiState.httpAuthRequest != null ||
        uiState.sslWarningRequest != null ||
        uiState.httpsOnlyRequest != null ||
        uiState.webPermissionDialogRequest != null

private fun MainActivity.openTabWithAddressFocus(isIncognito: Boolean) {
    if (isIncognito) {
        runAfterIncognitoUnlock {
            clearTransientBrowserUi()
            openNewTab(isIncognito = true, url = getHomepageUrl(true))
            openSearchOverlay(isBottom = uiState.addressBarPosition == AddressBarPosition.BOTTOM)
        }
        return
    }
    clearTransientBrowserUi()
    openNewTab(isIncognito = false, url = getHomepageUrl(false))
    openSearchOverlay(isBottom = uiState.addressBarPosition == AddressBarPosition.BOTTOM)
}

private fun MainActivity.focusAddressBarAndSelectAll() {
    clearTransientBrowserUi()
    val isBottom = uiState.addressBarPosition == AddressBarPosition.BOTTOM
    if (uiState.searchOverlayOpen) {
        uiState.searchOverlaySelectAllTick++
        return
    }
    if (tabManager.activeTab == null) {
        openNewTab(isIncognito = false, url = getHomepageUrl(false))
    }
    val currentUrl = tabManager.activeTab?.webView?.url
        ?.takeUnless { it.isBlank() || isModaFoxHomeUrl(it) }
        .orEmpty()
    openSearchOverlay(isBottom = isBottom, initialText = currentUrl)
}

private fun MainActivity.closeActiveTabShortcut() {
    val active = tabManager.activeTab ?: return
    if (uiState.searchOverlayOpen) closeSearchOverlay()
    if (active.isRefreshLinkTab || tabManager.isGhostTab(active)) {
        val index = tabManager.tabs.indexOfFirst { it.id == active.id }
        if (index >= 0) onTabClosed(index)
        return
    }
    closeTabsWithUndo(listOf(active.id))
}

private fun MainActivity.reopenLastClosedTabShortcut() {
    ModaFoxGecko.io.execute {
        val latest = TabSessionManager.loadClosed(this).firstOrNull() ?: return@execute
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                clearTransientBrowserUi()
                reopenClosedTab(latest)
            }
        }
    }
}

private fun MainActivity.reloadActiveTabShortcut(bypassCache: Boolean) {
    val tab = tabManager.activeTab ?: return
    val url = tab.webView.url
    if (!url.isNullOrEmpty() && !isModaFoxHomeUrl(url)) {
        reloadTabWithDesktopSync(tab, bypassCache)
    }
}

private fun MainActivity.cycleTab(delta: Int) {
    val incognitoLocked = PrivacyGuard.isIncognitoLocked(uiState.hasIncognitoTabs)
    val visibleIndices = tabManager.tabs.indices.filter { idx ->
        val tab = tabManager.tabs[idx]
        !tabManager.isGhostTab(tab) && (!incognitoLocked || !tab.isIncognito)
    }
    if (visibleIndices.size <= 1) return
    val currentPos = visibleIndices.indexOf(tabManager.activeIndex).takeIf { it >= 0 } ?: 0
    val nextPos = (currentPos + delta).mod(visibleIndices.size)
    onTabSelected(visibleIndices[nextPos])
}
