package org.modafox.browser.browser.delegates
import org.modafox.browser.browser.webview.*
import org.modafox.browser.browser.MainActivity

import android.view.View
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

internal fun MainActivity.onShowCustomView(view: View, callback: CustomViewCallback) {
    val current = fullscreenView
    if (current != null && current !== view) { callback.onCustomViewHidden(); return }
    fullscreenCallback = callback
    if (current === view) return
    fullscreenView = view
    uiState.isFullscreen = true
    updateMainContentInsets()
    val ctrl = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
    ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    ctrl.hide(WindowInsetsCompat.Type.systemBars())
    window.decorView.post {
        if (!isFinishing && !isDestroyed && fullscreenView === view) {
            applySystemUiVisibility()
            applyFullscreenOrientation(view, retry = true)
        }
    }
}

private fun MainActivity.applyFullscreenOrientation(view: View, retry: Boolean) {
    if (isFinishing || isDestroyed || fullscreenView !== view) return
    val canForceOrientation = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.BAKLAVA ||
        resources.configuration.smallestScreenWidthDp < 600
    if (!canForceOrientation) return
    val webView = tabManager.activeTab?.webView ?: return
    webView.queryVideoSize { result ->
        if (isFinishing || isDestroyed || fullscreenView !== view) return@queryVideoSize
        val parts = result?.trim('"')?.split(",")
        val vw = parts?.getOrNull(0)?.toIntOrNull() ?: 0
        val vh = parts?.getOrNull(1)?.toIntOrNull() ?: 0
        if ((vw <= 0 || vh <= 0) && retry) {
            view.postDelayed({
                if (!isFinishing && !isDestroyed && fullscreenView === view) applyFullscreenOrientation(view, retry = false)
            }, 400)
            return@queryVideoSize
        }
        requestedOrientation = when {
            vw > 0 && vh > 0 && vh > vw -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}

internal fun MainActivity.exitFullscreen() {
    fullscreenCallback?.onCustomViewHidden()
    fullscreenCallback = null
    fullscreenView = null
    uiState.isFullscreen = false
    onVideoTakeoverEnded()
    bottomBarAnimator2?.cancel()
    uiState.topBarFraction = 0f
    uiState.bottomBarFraction = 0f
    nestedScrollActive = false
    canvasTouchActive = false
    hasWebBottomNav = false
    updateMainContentInsets()
    swipeRefreshView.isEnabled = true
    val ctrl = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
    ctrl.show(WindowInsetsCompat.Type.navigationBars())
    applySystemUiVisibility()
    window.decorView.post {
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        uiState.topBarFullHeightPx = 0
        uiState.bottomBarFullHeightPx = 0
    }
}

internal fun MainActivity.applySystemUiVisibility() {
    val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (uiState.isFullscreen || fullscreenView != null) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
        return
    }
    val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
    val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
    uiState.hideStatusBar = hideStatusBar
    uiState.hideSystemNavigation = hideSystemNavigation
    if (hideStatusBar) {
        controller.hide(WindowInsetsCompat.Type.statusBars())
    } else {
        controller.show(WindowInsetsCompat.Type.statusBars())
    }
    if (hideSystemNavigation) {
        controller.hide(WindowInsetsCompat.Type.navigationBars())
    } else {
        controller.show(WindowInsetsCompat.Type.navigationBars())
    }
}
