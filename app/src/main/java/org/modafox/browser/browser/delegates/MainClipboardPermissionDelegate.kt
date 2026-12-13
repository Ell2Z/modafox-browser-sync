package org.modafox.browser.browser.delegates

import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import org.modafox.browser.ui.WebPermissionDialogRequest
import org.modafox.browser.ui.WebPermissionKind

internal fun MainActivity.showWebClipboardPermission(
    webView: ModaFoxWebView,
    uri: String,
    onResult: (Boolean) -> Unit
) {
    val activeTab = tabManager.activeTab
    if (webView.isPrivate || activeTab?.webView !== webView) {
        onResult(false)
        return
    }
    val origin = originFromUriString(uri)
    when (resolveSitePermissionDecision(origin, SitePermissionDatabase.TYPE_CLIPBOARD, isIncognito = false)) {
        SiteRuleDecision.ALLOW -> {
            onResult(true)
            return
        }
        SiteRuleDecision.DENY -> {
            onResult(false)
            return
        }
        SiteRuleDecision.ASK -> {}
    }

    val displayOrigin = origin.ifEmpty { getString(R.string.clipboard_web_request_origin_unknown) }
    enqueueWebPermissionDialog(
        WebPermissionDialogRequest(
            kind = WebPermissionKind.CLIPBOARD,
            title = getString(R.string.clipboard_web_request_title),
            host = displayOrigin,
            message = getString(R.string.clipboard_web_request_message, displayOrigin),
            isIncognito = false,
            isSecure = isSecureOriginString(uri),
            canRemember = true,
            tabId = activeTab.id,
            onAllow = { remember ->
                if (remember) {
                    SitePermissionManager.setState(
                        this,
                        origin,
                        SitePermissionDatabase.TYPE_CLIPBOARD,
                        SitePermissionDatabase.STATE_ALLOW
                    )
                }
                onResult(true)
            },
            onDeny = { remember ->
                if (remember) {
                    SitePermissionManager.setState(
                        this,
                        origin,
                        SitePermissionDatabase.TYPE_CLIPBOARD,
                        SitePermissionDatabase.STATE_DENY
                    )
                }
                onResult(false)
            }
        )
    )
}

internal fun MainActivity.dismissWebClipboardPermission() {
    dismissWebPermissionByKind(WebPermissionKind.CLIPBOARD)
}
