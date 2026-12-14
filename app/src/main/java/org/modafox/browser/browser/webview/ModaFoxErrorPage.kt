package org.modafox.browser.browser.webview

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.text.TextUtils
import android.util.Base64
import android.view.View
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.searchEngineFor
import org.modafox.browser.browser.searchQueryUrlFor
import org.modafox.browser.privacy.PrivacyPrefs
import org.modafox.browser.ui.theme.ModaFoxColors
import org.modafox.browser.ui.theme.ThemeMode
import org.modafox.browser.ui.theme.resolveModaFoxColors
import org.modafox.browser.util.LocaleHelper
import org.json.JSONObject
import org.mozilla.geckoview.WebRequestError

internal object ModaFoxErrorPage {

    private enum class Illustration(val svg: String) {
        PLUG(ModaFoxErrorIllustrations.PLUG_ERROR_SVG),
        ALERT(ModaFoxErrorIllustrations.ALERT_FOX_SVG)
    }

    private class Spec(
        val code: String,
        val illustration: Illustration,
        val title: Int,
        val message: Int,
        val messageHasHost: Boolean = true,
        val tips: List<Int> = emptyList(),
        val danger: Boolean = false,
        val proceed: Boolean = false,
        val offline: Boolean = false,
        val autoRetry: Boolean = false,
        val searchFallback: Boolean = false
    )

    private class ThemeStyle(val palette: String, val colorScheme: String)

    private val connectionTips = listOf(R.string.error_page_tip_connection, R.string.error_page_tip_later)

    private fun offlineSpec(code: String) = Spec(
        code, Illustration.PLUG, R.string.error_page_offline_title, R.string.error_page_offline_message,
        messageHasHost = false,
        tips = listOf(R.string.error_page_tip_airplane, R.string.error_page_tip_connection),
        offline = true,
        autoRetry = true
    )

    fun isOfflineNow(context: Context): Boolean = isDeviceOffline(context)

    fun shouldAutoRetryOnNetwork(context: Context, error: WebRequestError): Boolean =
        specFor(error, strictCertificates = false, deviceOffline = error.code == WebRequestError.ERROR_UNKNOWN_HOST && isDeviceOffline(context)).autoRetry

    private val crashedSpec = Spec(
        "ERROR_CONTENT_CRASHED", Illustration.ALERT, R.string.error_page_crashed_title, R.string.error_page_crashed_message,
        messageHasHost = false
    )

    private fun isDeviceOffline(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return runCatching {
            val capabilities = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
            capabilities == null || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    private fun specFor(error: WebRequestError, strictCertificates: Boolean, deviceOffline: Boolean): Spec {
        if (deviceOffline && error.code == WebRequestError.ERROR_UNKNOWN_HOST) return offlineSpec("ERROR_UNKNOWN_HOST")
        return specForCode(error, strictCertificates)
    }

    private fun specForCode(error: WebRequestError, strictCertificates: Boolean): Spec = when (error.code) {
        WebRequestError.ERROR_OFFLINE -> offlineSpec("ERROR_OFFLINE")
        WebRequestError.ERROR_UNKNOWN_HOST -> Spec(
            "ERROR_UNKNOWN_HOST", Illustration.PLUG, R.string.error_page_dns_title, R.string.error_page_dns_message,
            tips = listOf(R.string.error_page_tip_spelling, R.string.error_page_tip_connection, R.string.error_page_tip_secure_dns),
            autoRetry = true,
            searchFallback = true
        )
        WebRequestError.ERROR_CONNECTION_REFUSED -> Spec(
            "ERROR_CONNECTION_REFUSED", Illustration.PLUG, R.string.error_page_connection_title, R.string.error_page_refused_message,
            tips = connectionTips,
            autoRetry = true,
            searchFallback = true
        )
        WebRequestError.ERROR_NET_RESET -> Spec(
            "ERROR_NET_RESET", Illustration.PLUG, R.string.error_page_connection_title, R.string.error_page_reset_message,
            tips = connectionTips,
            autoRetry = true,
            searchFallback = true
        )
        WebRequestError.ERROR_NET_INTERRUPT -> Spec(
            "ERROR_NET_INTERRUPT", Illustration.PLUG, R.string.error_page_connection_title, R.string.error_page_interrupted_message,
            tips = connectionTips,
            autoRetry = true,
            searchFallback = true
        )
        WebRequestError.ERROR_UNKNOWN_SOCKET_TYPE -> Spec(
            "ERROR_UNKNOWN_SOCKET_TYPE", Illustration.PLUG, R.string.error_page_connection_title, R.string.error_page_message,
            tips = connectionTips,
            autoRetry = true
        )
        WebRequestError.ERROR_NET_TIMEOUT -> Spec(
            "ERROR_NET_TIMEOUT", Illustration.PLUG, R.string.error_page_timeout_title, R.string.error_page_timeout_message,
            tips = connectionTips,
            autoRetry = true,
            searchFallback = true
        )
        WebRequestError.ERROR_REDIRECT_LOOP -> Spec(
            "ERROR_REDIRECT_LOOP", Illustration.ALERT, R.string.error_page_redirect_title, R.string.error_page_redirect_message,
            tips = listOf(R.string.error_page_tip_cookies)
        )
        WebRequestError.ERROR_PROXY_CONNECTION_REFUSED -> Spec(
            "ERROR_PROXY_CONNECTION_REFUSED", Illustration.PLUG, R.string.error_page_proxy_title, R.string.error_page_proxy_message,
            messageHasHost = false,
            tips = listOf(R.string.error_page_tip_proxy)
        )
        WebRequestError.ERROR_UNKNOWN_PROXY_HOST -> Spec(
            "ERROR_UNKNOWN_PROXY_HOST", Illustration.PLUG, R.string.error_page_proxy_title, R.string.error_page_proxy_message,
            messageHasHost = false,
            tips = listOf(R.string.error_page_tip_proxy)
        )
        WebRequestError.ERROR_SECURITY_BAD_CERT -> Spec(
            "ERROR_SECURITY_BAD_CERT", Illustration.ALERT, R.string.error_page_cert_title,
            if (strictCertificates) R.string.error_page_cert_strict_message else R.string.error_page_cert_message,
            danger = true,
            proceed = !strictCertificates
        )
        WebRequestError.ERROR_SECURITY_SSL -> Spec(
            "ERROR_SECURITY_SSL", Illustration.ALERT, R.string.error_page_ssl_title, R.string.error_page_ssl_message,
            danger = true
        )
        WebRequestError.ERROR_BAD_HSTS_CERT -> Spec(
            "ERROR_BAD_HSTS_CERT", Illustration.ALERT, R.string.error_page_ssl_title, R.string.error_page_hsts_message,
            danger = true
        )
        WebRequestError.ERROR_HTTPS_ONLY -> Spec(
            "ERROR_HTTPS_ONLY", Illustration.ALERT, R.string.error_page_https_only_title, R.string.error_page_https_only_message
        )
        WebRequestError.ERROR_SAFEBROWSING_MALWARE_URI -> Spec(
            "ERROR_SAFEBROWSING_MALWARE_URI", Illustration.ALERT, R.string.error_page_malware_title, R.string.error_page_malware_message,
            danger = true
        )
        WebRequestError.ERROR_SAFEBROWSING_UNWANTED_URI -> Spec(
            "ERROR_SAFEBROWSING_UNWANTED_URI", Illustration.ALERT, R.string.error_page_malware_title, R.string.error_page_unwanted_message,
            danger = true
        )
        WebRequestError.ERROR_SAFEBROWSING_HARMFUL_URI -> Spec(
            "ERROR_SAFEBROWSING_HARMFUL_URI", Illustration.ALERT, R.string.error_page_malware_title, R.string.error_page_harmful_message,
            danger = true
        )
        WebRequestError.ERROR_SAFEBROWSING_PHISHING_URI -> Spec(
            "ERROR_SAFEBROWSING_PHISHING_URI", Illustration.ALERT, R.string.error_page_phishing_title, R.string.error_page_phishing_message,
            danger = true
        )
        WebRequestError.ERROR_HARMFULADDON_URI -> Spec(
            "ERROR_HARMFULADDON_URI", Illustration.ALERT, R.string.error_page_harmful_addon_title, R.string.error_page_harmful_addon_message,
            messageHasHost = false,
            danger = true
        )
        WebRequestError.ERROR_CORRUPTED_CONTENT -> Spec(
            "ERROR_CORRUPTED_CONTENT", Illustration.ALERT, R.string.error_page_content_title, R.string.error_page_content_message
        )
        WebRequestError.ERROR_INVALID_CONTENT_ENCODING -> Spec(
            "ERROR_INVALID_CONTENT_ENCODING", Illustration.ALERT, R.string.error_page_content_title, R.string.error_page_content_message
        )
        WebRequestError.ERROR_UNSAFE_CONTENT_TYPE -> Spec(
            "ERROR_UNSAFE_CONTENT_TYPE", Illustration.ALERT, R.string.error_page_content_title, R.string.error_page_unsafe_type_message
        )
        WebRequestError.ERROR_CONTENT_CRASHED -> Spec(
            "ERROR_CONTENT_CRASHED", Illustration.ALERT, R.string.error_page_crashed_title, R.string.error_page_crashed_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_MALFORMED_URI -> Spec(
            "ERROR_MALFORMED_URI", Illustration.ALERT, R.string.error_page_invalid_address_title, R.string.error_page_invalid_address_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_UNKNOWN_PROTOCOL -> Spec(
            "ERROR_UNKNOWN_PROTOCOL", Illustration.ALERT, R.string.error_page_protocol_title, R.string.error_page_protocol_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_DATA_URI_TOO_LONG -> Spec(
            "ERROR_DATA_URI_TOO_LONG", Illustration.ALERT, R.string.error_page_too_long_title, R.string.error_page_too_long_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_FILE_NOT_FOUND -> Spec(
            "ERROR_FILE_NOT_FOUND", Illustration.ALERT, R.string.error_page_file_title, R.string.error_page_file_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_FILE_ACCESS_DENIED -> Spec(
            "ERROR_FILE_ACCESS_DENIED", Illustration.ALERT, R.string.error_page_file_denied_title, R.string.error_page_file_denied_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_PORT_BLOCKED -> Spec(
            "ERROR_PORT_BLOCKED", Illustration.ALERT, R.string.error_page_port_title, R.string.error_page_port_message,
            messageHasHost = false
        )
        WebRequestError.ERROR_LOCAL_NETWORK_ACCESS_DENIED -> Spec(
            "ERROR_LOCAL_NETWORK_ACCESS_DENIED", Illustration.ALERT, R.string.error_page_local_network_title, R.string.error_page_local_network_message
        )
        else -> Spec(
            "ERROR_UNKNOWN", Illustration.ALERT, R.string.error_page_title, R.string.error_page_message
        )
    }

    private fun searchFallbackQuery(uri: String): String {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return uri
        val hostPart = parsed.host?.removePrefix("www.")?.takeIf { it.isNotBlank() }
        val pathPart = parsed.path?.trim('/')?.takeIf { it.isNotBlank() && it.length <= 40 }
            ?.replace('-', ' ')?.replace('_', ' ')?.replace('/', ' ')
        return listOfNotNull(hostPart, pathPart).joinToString(" ").ifBlank { uri }
    }

    fun build(context: Context, uri: String, error: WebRequestError, isPrivate: Boolean = false): String {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val spec = specFor(
            error,
            prefs.getBoolean(PrivacyPrefs.STRICT_CERTIFICATES, PrivacyPrefs.DEFAULT_STRICT_CERTIFICATES),
            error.code == WebRequestError.ERROR_UNKNOWN_HOST && isDeviceOffline(context)
        )
        return render(context, uri, spec, isPrivate)
    }

    fun buildCrashed(context: Context, uri: String, isPrivate: Boolean = false): String =
        render(context, uri, crashedSpec, isPrivate)

    private fun render(context: Context, uri: String, spec: Spec, isPrivate: Boolean): String {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val host = runCatching { Uri.parse(uri).host }.getOrNull().orEmpty().ifEmpty { uri }
        val title = context.getString(spec.title)
        val message = if (spec.messageHasHost) context.getString(spec.message, host) else context.getString(spec.message)
        val locale = LocaleHelper.resolveEffectiveLocale(context)
        val dir = if (TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL) "rtl" else "ltr"
        val theme = themeStyle(context)

        val retryIcon = "<svg class=\"btn-ico\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M21 12a9 9 0 1 1-2.64-6.36\"/><path d=\"M21 3v6h-6\"/></svg>"
        val searchIcon = "<svg class=\"btn-ico\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><circle cx=\"11\" cy=\"11\" r=\"7\"/><path d=\"m20 20-3.5-3.5\"/></svg>"
        val backIcon = "<svg class=\"btn-ico ico-flip\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"M19 12H5\"/><path d=\"m12 19-7-7 7-7\"/></svg>"

        val retry = "<a id=\"retry\" class=\"btn ${if (spec.danger) "secondary" else "primary"}\" href=\"${enc(uri)}\">$retryIcon<span>${enc(context.getString(R.string.error_page_retry))}</span></a>"
        val searchFallbackBtn = if (spec.searchFallback && (uri.startsWith("http://") || uri.startsWith("https://"))) {
            val searchUrl = searchQueryUrlFor(prefs, searchEngineFor(prefs, isPrivate), Uri.encode(searchFallbackQuery(uri)))
            "<a id=\"search\" class=\"btn secondary\" href=\"${enc(searchUrl)}\">$searchIcon<span>${enc(context.getString(R.string.error_page_search_web))}</span></a>"
        } else ""
        val actions = if (spec.danger) {
            val back = "<button id=\"back\" class=\"btn primary\" hidden>$backIcon<span>${enc(context.getString(R.string.error_page_back))}</span></button>"
            back + retry
        } else {
            retry + searchFallbackBtn
        }

        val autoRetryNote = if (spec.offline) {
            "<p class=\"auto-retry\"><span class=\"dot\" aria-hidden=\"true\"></span><span>${enc(context.getString(R.string.error_page_auto_retry_waiting))}</span></p>"
        } else ""

        val tips = if (spec.tips.isEmpty()) "" else {
            "<section class=\"tips\">" +
                "<p>${enc(context.getString(R.string.error_page_tips_title))}</p>" +
                "<ul>" +
                spec.tips.joinToString("") { "<li>${enc(context.getString(it))}</li>" } +
                "</ul></section>"
        }

        val proceed = if (spec.proceed) {
            "<button id=\"proceed\" class=\"btn proceed\" hidden>${enc(context.getString(R.string.error_page_proceed))}</button>"
        } else ""

        val chevron = "<svg class=\"chev\" viewBox=\"0 0 24 24\" aria-hidden=\"true\"><path d=\"m6 9 6 6 6-6\"/></svg>"
        val bodyClass = if (spec.danger) " class=\"danger\"" else ""

        val html = "<!doctype html><html lang=\"${enc(locale.toLanguageTag())}\" dir=\"$dir\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1,viewport-fit=cover\">" +
            "<meta name=\"color-scheme\" content=\"${theme.colorScheme}\">" +
            "<title>${enc(title)}</title><style>${theme.palette}$STYLE</style></head><body$bodyClass><main>" +
            "<div class=\"illustration\">${spec.illustration.svg}</div>" +
            "<h1>${enc(title)}</h1>" +
            "<p class=\"msg\">${enc(message)}</p>" +
            autoRetryNote +
            tips +
            "<div class=\"actions\">$actions</div>" +
            "<details class=\"advanced\">" +
            "<summary><span>${enc(context.getString(R.string.error_page_details))}</span>$chevron</summary>" +
            "<div class=\"advanced-panel\">" +
            "<p class=\"code\">${enc(context.getString(R.string.error_page_error_code, spec.code))}</p>" +
            "<p class=\"url\">${enc(uri)}</p>" +
            proceed +
            "</div></details>" +
            "</main><script>${script(uri, spec.offline)}</script>" +
            "</body></html>"
        return ModaFoxWebView.ERROR_PAGE_PREFIX + Base64.encodeToString(html.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    }

    private fun themeStyle(context: Context): ThemeStyle {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val theme = prefs.getString("app_theme", ThemeMode.SYSTEM) ?: ThemeMode.SYSTEM
        val accent = prefs.getString("accent_color", "material_you") ?: "material_you"
        val intensity = prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
        val palette = when (theme) {
            ThemeMode.LIGHT -> ":root{${cssVars(resolveModaFoxColors(context, true, accent, intensity))}}"
            ThemeMode.DARK -> ":root{${cssVars(resolveModaFoxColors(context, false, accent, intensity))}}"
            else -> ":root{${cssVars(resolveModaFoxColors(context, true, accent, intensity))}}" +
                "@media (prefers-color-scheme:dark){:root{${cssVars(resolveModaFoxColors(context, false, accent, intensity))}}}"
        }
        val colorScheme = when (theme) {
            ThemeMode.LIGHT -> "light"
            ThemeMode.DARK -> "dark"
            else -> "light dark"
        }
        return ThemeStyle(palette, colorScheme)
    }

    private fun enc(value: String): String = TextUtils.htmlEncode(value)

    private fun css(color: Color): String {
        val argb = color.toArgb()
        val alpha = ((argb ushr 24) and 0xFF) / 255f
        return "rgba(${(argb shr 16) and 0xFF},${(argb shr 8) and 0xFF},${argb and 0xFF},${"%.3f".format(java.util.Locale.US, alpha)})"
    }

    private fun cssVars(colors: ModaFoxColors): String {
        val onError = if (colors.colorError.luminance() > 0.45f) Color(0xFF1C1B1F) else Color.White
        return "--bg:${css(colors.background)};" +
            "--panel:${css(colors.cardBackground)};" +
            "--stroke:${css(colors.popupStroke)};" +
            "--fg:${css(colors.onSurface)};" +
            "--fg2:${css(colors.secondaryText)};" +
            "--primary:${css(colors.primary)};" +
            "--on-primary:${css(colors.onPrimary)};" +
            "--secondary-bg:${css(colors.surfaceVariant)};" +
            "--error:${css(colors.colorError)};" +
            "--on-error:${css(onError)};" +
            "--error-bg:${css(colors.colorErrorContainer)};" +
            "--on-error-bg:${css(colors.colorOnErrorContainer)};"
    }

    private fun script(uri: String, autoRetryOnline: Boolean): String {
        val target = JSONObject.quote(uri).replace("<", "\\u003c")
        val onlineHook = if (autoRetryOnline) {
            "window.addEventListener('online',function(){location.replace(u)});"
        } else ""
        return "var u=$target;" +
            "document.getElementById('retry').onclick=function(e){e.preventDefault();location.replace(u)};" +
            "var b=document.getElementById('back');" +
            "if(b&&history.length>1){b.hidden=false;b.onclick=function(){history.back()}}" +
            "var p=document.getElementById('proceed');" +
            "if(p){p.hidden=false;p.onclick=function(){document.addCertException(false).then(function(){location.replace(u)})}}" +
            onlineHook
    }

    private const val STYLE =
        "*{box-sizing:border-box}" +
            "html{-webkit-text-size-adjust:100%;text-size-adjust:100%}" +
            "html,body{margin:0;min-height:100%;background:var(--bg);color:var(--fg)}" +
            "body{min-height:100dvh;font-family:system-ui,-apple-system,Roboto,\"Noto Sans\",sans-serif;font-size:1rem;line-height:1.55;" +
            "padding:max(24px,env(safe-area-inset-top)) max(24px,env(safe-area-inset-right)) max(32px,env(safe-area-inset-bottom)) max(24px,env(safe-area-inset-left))}" +
            "main{width:100%;max-width:480px;margin:0 auto;padding-top:min(6vh,48px)}" +
            ".illustration{display:flex;justify-content:center;margin-bottom:22px}" +
            ".illustration svg{display:block;height:auto;max-width:100%}" +
            ".illustration svg.ill-wide{width:176px}" +
            ".illustration svg.ill-square{width:140px}" +
            "h1{font-size:1.45rem;line-height:1.25;font-weight:600;letter-spacing:-.02em;margin:0 0 10px;overflow-wrap:anywhere}" +
            ".msg{margin:0 0 16px;color:var(--fg2);font-size:.94rem;line-height:1.55;overflow-wrap:anywhere}" +
            ".auto-retry{display:flex;align-items:center;gap:8px;margin:-4px 0 18px;color:var(--fg2);font-size:.84rem;line-height:1.4}" +
            ".dot{width:7px;height:7px;border-radius:999px;background:var(--primary);flex-shrink:0;animation:pulse 1.8s ease-in-out infinite}" +
            "@keyframes pulse{0%,100%{opacity:1}50%{opacity:.3}}" +
            ".tips{margin:0 0 24px;color:var(--fg2);font-size:.9rem}" +
            ".tips p{margin:0 0 6px;color:var(--fg2);font-weight:500}" +
            ".tips ul{margin:0;padding-inline-start:18px;display:flex;flex-direction:column;gap:5px}" +
            ".tips li{line-height:1.45}" +
            ".actions{display:flex;flex-wrap:wrap;gap:10px;margin-top:4px}" +
            ".btn{font:inherit;font-size:.9rem;font-weight:600;min-height:44px;padding:0 20px;border:0;border-radius:999px;" +
            "cursor:pointer;-webkit-tap-highlight-color:transparent;display:inline-flex;align-items:center;justify-content:center;gap:7px;" +
            "text-decoration:none;transition:opacity .12s ease,transform .1s ease}" +
            ".btn[hidden]{display:none}" +
            ".btn:active{opacity:.85;transform:scale(.98)}" +
            ".btn-ico{width:17px;height:17px;flex-shrink:0;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round}" +
            "[dir=\"rtl\"] .ico-flip{transform:scaleX(-1)}" +
            ".primary{background:var(--primary);color:var(--on-primary)}" +
            "body.danger .primary{background:var(--error);color:var(--on-error)}" +
            ".secondary{background:var(--secondary-bg);color:var(--fg)}" +
            ".btn:focus-visible,summary:focus-visible{outline:2px solid var(--primary);outline-offset:2px}" +
            ".advanced{margin-top:24px}" +
            ".advanced summary{list-style:none;cursor:pointer;display:inline-flex;align-items:center;gap:6px;" +
            "padding:8px 0;color:var(--fg2);font-size:.88rem;font-weight:500;-webkit-tap-highlight-color:transparent}" +
            ".advanced summary::-webkit-details-marker{display:none}" +
            ".chev{width:16px;height:16px;fill:none;stroke:currentColor;stroke-width:2;stroke-linecap:round;stroke-linejoin:round;transition:transform .18s ease}" +
            ".advanced[open] .chev{transform:rotate(180deg)}" +
            ".advanced-panel{margin-top:8px;padding:14px 16px;border-radius:16px;background:var(--panel);border:1px solid var(--stroke);" +
            "display:flex;flex-direction:column;gap:8px}" +
            ".code{margin:0;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:.8rem;font-weight:600;color:var(--fg)}" +
            ".url{margin:0;font-family:ui-monospace,SFMono-Regular,Menlo,monospace;font-size:.76rem;line-height:1.45;color:var(--fg2);word-break:break-all}" +
            ".proceed{margin-top:6px;align-self:flex-start;background:var(--error-bg);color:var(--on-error-bg);min-height:40px;font-size:.86rem}" +
            "@media (min-width:600px){main{max-width:520px;padding-top:min(9vh,76px)}h1{font-size:1.65rem}}" +
            "@media (max-height:480px){main{padding-top:12px}.illustration{margin-bottom:12px}.illustration svg.ill-wide{width:116px}.illustration svg.ill-square{width:96px}}" +
            "@media (prefers-reduced-motion:reduce){.btn,.chev{transition:none}.dot{animation:none}}"
}
