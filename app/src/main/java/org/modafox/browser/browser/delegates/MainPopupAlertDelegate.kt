package org.modafox.browser.browser.delegates

import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.webview.ModaFoxPopupWindow
import org.modafox.browser.browser.webview.isSameOriginUrl
import org.modafox.browser.ui.showModaFoxDestinationSnackbar

internal fun MainActivity.showPopupAlertDialog(popup: ModaFoxPopupWindow, isIncognito: Boolean, sourceTabId: String? = null) {
    if (uiState.isFullscreen) {
        popup.decline()
        return
    }
    val newUrl = popup.url
    val sourceTab = sourceTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } } ?: tabManager.activeTab
    val sourceUrl = sourceTab?.webView?.url
    val sourceHost = sourceUrl
        ?.let { android.net.Uri.parse(it).host?.takeIf { h -> h.isNotEmpty() } ?: it }
        ?: getString(R.string.popup_alert_source_unknown)

    val onAllow: () -> Unit = {
        val uri = android.net.Uri.parse(newUrl)
        val scheme = uri.scheme?.lowercase()
        val activeWebView = tabManager.activeTab?.webView
        val client = activeWebView?.webViewClient
        if ((scheme == "http" || scheme == "https") && client != null && client.tryOpenInApp(activeWebView, uri)) {
            popup.decline()
        } else {
            openNewTab(isIncognito = isIncognito, url = newUrl, openerTabId = sourceTabId, popupWindow = popup)
        }
    }

    if (popup.skipPrompt || isSameOriginUrl(sourceUrl, newUrl)) {
        onAllow()
        return
    }

    showModaFoxDestinationSnackbar(
        message = getString(R.string.popup_alert_snackbar_message, sourceHost),
        destination = newUrl,
        actionLabel = getString(R.string.popup_alert_snackbar_action),
        onAction = onAllow,
        onDismissed = { popup.decline() }
    )
}
