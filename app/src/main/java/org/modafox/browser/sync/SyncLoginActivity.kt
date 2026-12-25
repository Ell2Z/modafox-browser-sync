package org.modafox.browser.sync

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AlertDialog
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import mozilla.components.service.fxa.FxaAuthData
import mozilla.components.service.fxa.toAuthType

/** Firefox Account sign-in and Sync controls. */
class SyncLoginActivity : AppCompatActivity() {
    private var webView: WebView? = null
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var callbackHandled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 20)
        }
        status = TextView(this).apply { textSize = 15f }
        root.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ))
        setContentView(root)

        lifecycleScope.launch {
            runCatching { ModaFoxSync.start() }
                .onSuccess {
                    if (ModaFoxSync.isSignedIn()) showSignedIn()
                    else beginSignIn()
                }
                .onFailure { showError("无法初始化 Firefox Sync：${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private fun showSignedIn() {
        destroyWebView()
        root.removeAllViews()
        status = TextView(this).apply {
            text = "已连接 Firefox 账户。书签、历史、密码、标签页和自动填充数据已加入同步队列。"
            textSize = 16f
            setPadding(0, 12, 0, 20)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "立即同步"
            setOnClickListener {
                isEnabled = false
                lifecycleScope.launch {
                    runCatching { ModaFoxSync.syncNow() }
                        .onSuccess { status.text = "已提交同步请求。同步将在后台继续执行。" }
                        .onFailure { status.text = "同步失败：${it.message ?: it.javaClass.simpleName}" }
                    isEnabled = true
                }
            }
        })
        root.addView(Button(this).apply {
            text = "查看其他设备标签页"
            setOnClickListener { showRemoteTabs() }
        })
        root.addView(Button(this).apply {
            text = "退出 Firefox 账户"
            setOnClickListener {
                isEnabled = false
                lifecycleScope.launch {
                    runCatching { ModaFoxSync.logout() }
                        .onSuccess { beginSignIn() }
                        .onFailure { showError("退出登录失败：${it.message ?: it.javaClass.simpleName}") }
                }
            }
        })
    }

    private fun showRemoteTabs() {
        lifecycleScope.launch {
            runCatching { ModaFoxSync.remoteTabsStorage().getAll() }
                .onSuccess { devices ->
                    val entries = devices.flatMap { (client, tabs) ->
                        tabs.mapNotNull { tab ->
                            val active = tab.active()
                            if (!active.url.startsWith("http://", true) && !active.url.startsWith("https://", true)) {
                                null
                            } else {
                                Triple(
                                    "${client.id.take(8)} · ${active.title.ifBlank { active.url }}\n${active.url}",
                                    active.url,
                                    active.title,
                                )
                            }
                        }
                    }
                    if (entries.isEmpty()) {
                        AlertDialog.Builder(this@SyncLoginActivity)
                            .setMessage("目前没有从其他设备同步到的标签页。")
                            .setPositiveButton("确定", null)
                            .show()
                    } else {
                        AlertDialog.Builder(this@SyncLoginActivity)
                            .setTitle("其他设备的标签页")
                            .setItems(entries.map { it.first }.toTypedArray()) { _, index ->
                                val url = entries[index].second
                                startActivity(
                                    org.modafox.browser.browser.MainActivity.createOpenUrlsIntent(
                                        this@SyncLoginActivity,
                                        listOf(url),
                                        org.modafox.browser.browser.MainActivity.OPEN_TARGET_NEW_TAB,
                                    ),
                                )
                            }
                            .setNegativeButton("关闭", null)
                            .show()
                    }
                }
                .onFailure {
                    status.text = "读取其他设备标签页失败：${it.message ?: it.javaClass.simpleName}"
                }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun beginSignIn() {
        destroyWebView()
        root.removeAllViews()
        status = TextView(this).apply {
            text = "正在连接 Firefox 账户…"
            textSize = 15f
            setPadding(0, 8, 0, 12)
        }
        root.addView(status)
        val browser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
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
        webView = browser
        root.addView(browser, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f,
        ))
        lifecycleScope.launch {
            runCatching {
                val manager = ModaFoxSync.start()
                manager.beginAuthentication(
                    service = ModaFoxSync.SERVICE,
                    entrypoint = ModaFoxSync.EntryPoint.Settings,
                )
            }.onSuccess { authUrl ->
                if (authUrl.isNullOrBlank()) {
                    showError("无法启动 Firefox 账户授权，请检查网络后重试")
                } else {
                    status.text = "请登录 Firefox 账户"
                    browser.loadUrl(authUrl)
                }
            }.onFailure {
                showError("无法启动登录：${it.message ?: it.javaClass.simpleName}")
            }
        }
    }

    private fun consumeRedirect(url: String): Boolean {
        val redirect = org.modafox.browser.BuildConfig.FXA_REDIRECT_URI
        if (!url.startsWith("$redirect?") && !url.startsWith("$redirect&")) return false
        if (callbackHandled) return true

        val uri = runCatching { url.toUri() }.getOrNull() ?: return true
        val code = uri.getQueryParameter("code")
        val state = uri.getQueryParameter("state")
        val action = uri.getQueryParameter("action")
        if (code.isNullOrBlank() || state.isNullOrBlank() || action.isNullOrBlank()) {
            showError("Firefox 账户返回了不完整的授权结果")
            return true
        }

        callbackHandled = true
        status.text = "正在验证授权并初始化同步…"
        lifecycleScope.launch {
            runCatching {
                ModaFoxSync.finishAuthentication(
                    FxaAuthData(
                        authType = action.toAuthType(),
                        code = code,
                        state = state,
                    ),
                )
            }.onSuccess {
                if (ModaFoxSync.isSignedIn()) showSignedIn()
                else showError("授权未完成，请重新登录")
            }.onFailure {
                showError("授权验证失败：${it.message ?: it.javaClass.simpleName}")
            }
        }
        return true
    }

    private fun showError(message: String) {
        status.text = message
        status.setOnClickListener { finish() }
    }

    private fun destroyWebView() {
        webView?.let {
            it.stopLoading()
            it.webViewClient = WebViewClient()
            (it.parent as? ViewGroup)?.removeView(it)
            it.destroy()
        }
        webView = null
    }

    override fun onDestroy() {
        destroyWebView()
        super.onDestroy()
    }
}
