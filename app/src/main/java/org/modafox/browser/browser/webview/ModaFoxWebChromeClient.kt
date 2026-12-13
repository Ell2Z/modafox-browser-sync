package org.modafox.browser.browser.webview

import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.webkit.ValueCallback
import org.modafox.browser.browser.dialogs.JsDialogRequest
import org.modafox.browser.browser.dialogs.JsDialogType

class ModaFoxWebChromeClient(
    private val isActive: () -> Boolean = { true },
    private val onTitleChanged: (String) -> Unit = {},
    private val onProgressChanged: (Int) -> Unit = {},
    private val onUrlChanged: (String) -> Unit = {},
    private val onFullscreenShow: (View, CustomViewCallback) -> Unit = { _, _ -> },
    private val onFullscreenHide: () -> Unit = {},
    private val onFileChooser: (ValueCallback<Array<Uri>>, FileChooserParams) -> Boolean = { _, _ -> false },
    private val onNewWindowRequest: (String) -> Unit = {},
    private val onPopupWindowRequest: ((ModaFoxPopupWindow) -> Unit)? = null,
    private val onCloseWindowRequest: () -> Unit = {},
    private val isFullscreenActive: () -> Boolean = { false },
    private val onWebPermissionRequest: (ModaFoxPermissionRequest) -> Unit = { it.deny() },
    private val onGeolocationRequest: (String, GeolocationCallback) -> Unit = { _, cb -> cb.invoke("", false, false) },
    private val onJsDialog: (JsDialogRequest) -> Unit = {}
) {

    private var fullscreenExitedAtMs = 0L

    fun onProgressChanged(view: ModaFoxWebView, newProgress: Int) {
        if (isActive()) onProgressChanged(newProgress)
    }

    fun onReceivedTitle(view: ModaFoxWebView, title: String) {
        onTitleChanged(title)
        if (isActive()) onUrlChanged(view.url ?: "")
    }

    fun onShowCustomView(view: View, callback: CustomViewCallback) {
        onFullscreenShow(view, callback)
    }

    fun onHideCustomView() {
        fullscreenExitedAtMs = SystemClock.elapsedRealtime()
        onFullscreenHide()
    }

    fun onShowFileChooser(filePathCallback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean =
        onFileChooser(filePathCallback, params)

    fun onPermissionRequest(request: ModaFoxPermissionRequest) {
        if (!isActive()) {
            request.deny()
            return
        }
        onWebPermissionRequest(request)
    }

    fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationCallback) {
        if (!isActive()) {
            callback.invoke(origin, false, false)
            return
        }
        onGeolocationRequest(origin, callback)
    }

    fun dispatchJsDialog(
        type: JsDialogType,
        url: String,
        message: String,
        defaultValue: String,
        onConfirm: (String) -> Unit,
        onCancel: () -> Unit
    ) {
        if (!isActive()) {
            onCancel()
            return
        }
        onJsDialog(
            JsDialogRequest(
                type = type,
                url = url,
                message = message,
                defaultValue = defaultValue,
                onConfirm = onConfirm,
                onCancel = onCancel
            )
        )
    }

    fun acceptsNewWindow(uri: String): Boolean {
        val hijackedFullscreenExit = SystemClock.elapsedRealtime() - fullscreenExitedAtMs < FULLSCREEN_EXIT_POPUP_GUARD_MS
        if (isFullscreenActive() || hijackedFullscreenExit) return false
        return !(uri.isBlank() || uri == "about:blank")
    }

    fun onCloseWindow() {
        onCloseWindowRequest()
    }

    fun onPopupWindow(popup: ModaFoxPopupWindow) {
        if (!acceptsNewWindow(popup.url)) {
            popup.decline()
            return
        }
        val handler = onPopupWindowRequest
        if (handler != null) {
            handler(popup)
        } else {
            popup.decline()
            onNewWindowRequest(popup.url)
        }
    }

    companion object {
        private const val FULLSCREEN_EXIT_POPUP_GUARD_MS = 700L
    }
}
