package org.modafox.browser.tabs

import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.profiles.WebProfiles
import java.util.UUID

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "New Tab",
    var url: String = "",
    val isIncognito: Boolean = false,
    val isRefreshLinkTab: Boolean = false,
    val openerTabId: String? = null,
    val shortcutId: String? = null,
    val previousTabId: String? = null,
    var pendingUrl: String? = null,
    var pendingSessionState: String? = null,
    val profileId: String = WebProfiles.DEFAULT_ID,
    var groupId: String? = null,
    var isPinned: Boolean = false,
    var isDesktopMode: Boolean = false,
    var desktopModeHost: String? = null,
    var preDesktopUrl: String? = null,
    var pendingReaderMode: Boolean = false,
    val webView: ModaFoxWebView
) {
    var lastActiveAt: Long = System.currentTimeMillis()

    init {
        WebProfiles.registerTab(id, profileId)
    }
}
