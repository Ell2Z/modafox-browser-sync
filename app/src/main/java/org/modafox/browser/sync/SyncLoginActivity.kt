package org.modafox.browser.sync

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import mozilla.components.service.fxa.FxaAuthData
import mozilla.components.service.fxa.toAuthType

/**
 * FxA sign-in surface based on the flow used by Mozilla's Android Components sync sample.
 * The callback is consumed in-app; it is never opened as a general browser URL.
 */
class SyncLoginActivity : AppCompatActivity() {
    private lateinit var webView: WebView
    private lateinit var status: TextView
    private var callbackHandled = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            text = "正在连接 Firefox 账户…"
            textSize = 15f
            setPadding(24, 24, 24, 24)
        }
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            CookieManager.getInstance().setAcceptCookie(true)
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    if (url != null) consumeRedirect(url)
                }

                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    return consumeRedirect(url)
                }

                @Deprecated("Deprecated in Android API")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean =
                    url?.let(::consumeRedirect) ?: false
            }
        }
        val root = FrameLayout(this)
        root.addView(webView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ))
        root.addView(status, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        setContentView(root)

        if (!ModaFoxSync.isConfigured()) {
            fail("Firefox 账户配置缺失")
            return
        }

        lifecycleScope.launch {
            runCatching {
                val manager = ModaFoxSync.start(this@SyncLoginActivity)
                manager.beginAuthentication(
                    service = ModaFoxSync.SERVICE,
                    entrypoint = ModaFoxSync.EntryPoint.Settings,
                )
            }.onSuccess { authUrl ->
                if (authUrl.isNullOrBlank()) {
                    fail("无法启动 Firefox 账户授权，请检查网络后重试")
                } else {
                    status.text = "请登录 Firefox 账户"
                    webView.loadUrl(authUrl)
                }
            }.onFailure { error ->
                fail("无法启动登录：${error.message ?: error.javaClass.simpleName}")
            }
        }
    }

    private fun consumeRedirect(url: String): Boolean {
        val redirect = org.modafox.browser.BuildConfig.FXA_REDIRECT_URI
        if (!url.startsWith(redirect)) return false
        if (callbackHandled) return true

        val uri = runCatching { url.toUri() }.getOrNull() ?: return true
        val code = uri.getQueryParameter("code")
        val state = uri.getQueryParameter("state")
        val action = uri.getQueryParameter("action")
        if (code.isNullOrBlank() || state.isNullOrBlank() || action.isNullOrBlank()) {
            fail("Firefox 账户返回了不完整的授权结果")
            return true
        }

        callbackHandled = true
        status.text = "正在验证授权…"
        lifecycleScope.launch {
            runCatching {
                val manager = ModaFoxSync.accountManager(this@SyncLoginActivity)
                manager.finishAuthentication(
                    FxaAuthData(
                        authType = action.toAuthType(),
                        code = code,
                        state = state,
                    ),
                )
                manager.authenticatedAccount()
            }.onSuccess { account ->
                if (account == null) {
                    fail("授权未完成，请重新登录")
                } else {
                    setResult(RESULT_OK)
                    finish()
                }
            }.onFailure { error ->
                fail("授权验证失败：${error.message ?: error.javaClass.simpleName}")
            }
        }
        return true
    }

    private fun fail(message: String) {
        status.text = message
        status.setOnClickListener { finish() }
    }

    override fun onDestroy() {
        webView.stopLoading()
        webView.webViewClient = WebViewClient()
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
        super.onDestroy()
    }
}
