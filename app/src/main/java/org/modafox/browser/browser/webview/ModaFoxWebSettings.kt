package org.modafox.browser.browser.webview

class ModaFoxWebSettings(private val view: ModaFoxWebView) {

    var javaScriptEnabled: Boolean = true
        set(value) {
            field = value
            view.session.settings.allowJavascript = value
        }

    var mediaPlaybackRequiresUserGesture: Boolean = false

    var desktopMode: Boolean = false
        set(value) {
            field = value
            view.applyDesktopMode(value)
            syncUserAgentOverride()
        }

    var userAgentString: String = ModaFoxGecko.defaultUserAgent()
        set(value) {
            field = value
            syncUserAgentOverride()
        }

    private fun syncUserAgentOverride() {
        if (desktopMode) {
            // Let GeckoView generate the authentic desktop UA, navigator.platform, and WebCompat overrides.
            view.applyUserAgentOverride(null)
        } else {
            val v = userAgentString
            view.applyUserAgentOverride(if (v.isEmpty() || v == ModaFoxGecko.nativeUserAgent()) null else v)
        }
    }
}
