package org.modafox.browser.browser.delegates

import androidx.activity.ComponentActivity
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.webview.ModaFoxPopupWindow
import org.modafox.browser.browser.webview.isSameOriginUrl
import org.modafox.browser.ui.SnackbarHostActivity
import org.modafox.browser.ui.showModaFoxDestinationSnackbar

internal fun MainActivity.showPopupAlertDialog(popup: ModaFoxPopupWindow, isIncognito: Boolean, sourceTabId: String? = null) {
    if (uiState.isFullscreen) {
        popup.decline()
        return
    }
    val sourceTab = sourceTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } } ?: tabManager.activeTab
    val sourceUrl = sourceTab?.webView?.url
    showPopupWindowPrompt(popup, sourceUrl) {
        val newUrl = popup.url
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
}

/** Prompts before opening cross-origin popup windows while auto-allowing trusted or same-origin targets. */
internal fun <A> A.showPopupWindowPrompt(
    popup: ModaFoxPopupWindow,
    sourceUrl: String?,
    onAllow: () -> Unit
) where A : ComponentActivity, A : SnackbarHostActivity {
    val newUrl = popup.url
    if (popup.skipPrompt || newUrl == "about:blank" || isSameOriginUrl(sourceUrl, newUrl)) {
        onAllow()
        return
    }
    val sourceHost = sourceUrl
        ?.let { android.net.Uri.parse(it).host?.takeIf { h -> h.isNotEmpty() } ?: it }
        ?: getString(R.string.popup_alert_source_unknown)

    showModaFoxDestinationSnackbar(
        message = getString(R.string.popup_alert_snackbar_message, sourceHost),
        destination = newUrl,
        actionLabel = getString(R.string.popup_alert_snackbar_action),
        onAction = onAllow,
        onDismissed = { popup.decline() }
    )
}
