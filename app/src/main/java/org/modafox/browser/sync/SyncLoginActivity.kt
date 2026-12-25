package org.modafox.browser.sync

import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.feature.accounts.FxaCapability
import mozilla.components.feature.accounts.FxaWebChannelFeature
import mozilla.components.service.fxa.manager.FxaAccountManager
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import java.util.UUID

/** Firefox Account sign-in, remote tabs and Sync controls. */
class SyncLoginActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var authView: GeckoView? = null
    private var authSession: GeckoSession? = null
    private var authEngineSession: GeckoEngineSession? = null
    private var webChannelFeature: FxaWebChannelFeature? = null
    private var browserStore: BrowserStore? = null
    private var accountManager: FxaAccountManager? = null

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
                .onSuccess { manager ->
                    accountManager = manager
                    if (manager.authenticatedAccount() != null) showSignedIn()
                    else beginSignIn(manager)
                }
                .onFailure { showError("无法初始化 Firefox Sync：${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private fun showSignedIn() {
        stopAuthFlow()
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
                        .onSuccess { beginSignIn(accountManager ?: return@launch) }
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
                                Pair(
                                    "${client.id.take(8)} · ${active.title.ifBlank { active.url }}\n${active.url}",
                                    active.url,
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
                                startActivity(
                                    org.modafox.browser.browser.MainActivity.createOpenUrlsIntent(
                                        this@SyncLoginActivity,
                                        listOf(entries[index].second),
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

    private fun beginSignIn(manager: FxaAccountManager) {
        stopAuthFlow()
        root.removeAllViews()
        status = TextView(this).apply {
            text = "正在打开 Firefox 账户安全登录…"
            textSize = 15f
            setPadding(0, 8, 0, 12)
        }
        root.addView(status)

        runCatching {
            org.modafox.browser.browser.webview.ModaFoxGecko.init(this)
            val runtime = org.modafox.browser.browser.webview.ModaFoxGecko.runtime
            val nativeSession = GeckoSession()
            val engineSession = GeckoEngineSession(
                runtime = runtime,
                geckoSessionProvider = { nativeSession },
            )
            val engine = GeckoEngine(this, runtime = runtime)
            val tabId = UUID.randomUUID().toString()
            val tab = createTab(url = "about:blank", id = tabId, engineSession = engineSession)
            val store = BrowserStore(
                initialState = BrowserState(
                    tabs = listOf(tab),
                    selectedTabId = tabId,
                ),
            )
            val webChannel = FxaWebChannelFeature(
                customTabSessionId = null,
                runtime = engine,
                store = store,
                accountManager = manager,
                serverConfig = ModaFoxSync.serverConfig(),
                fxaCapabilities = setOf(
                    FxaCapability.ChooseWhatToSync,
                    FxaCapability.PairingV2,
                ),
            )
            val view = GeckoView(this).apply {
                setSession(nativeSession)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
            }

            authSession = nativeSession
            authEngineSession = engineSession
            browserStore = store
            authView = view
            webChannelFeature = webChannel
            webChannel.start()
            root.addView(view)

            lifecycleScope.launch {
                runCatching {
                    manager.beginAuthentication(
                        service = ModaFoxSync.SERVICE,
                        entrypoint = ModaFoxSync.EntryPoint.Settings,
                    )
                }.onSuccess { authUrl ->
                    if (authUrl.isNullOrBlank()) {
                        showError("无法启动 Firefox 账户授权，请检查网络后重试")
                    } else {
                        status.text = "请在下方页面登录 Firefox 账户"
                        engineSession.loadUrl(authUrl)
                        waitForWebChannelLogin(manager)
                    }
                }.onFailure {
                    showError("无法启动登录：${it.message ?: it.javaClass.simpleName}")
                }
            }
        }.onFailure {
            showError("无法创建 Firefox 安全登录页面：${it.message ?: it.javaClass.simpleName}")
        }
    }

    private suspend fun waitForWebChannelLogin(manager: FxaAccountManager) {
        repeat(180) {
            delay(1000)
            if (manager.authenticatedAccount() != null) {
                showSignedIn()
                return
            }
        }
        if (manager.authenticatedAccount() == null) {
            status.text = "登录仍未完成。完成账户授权后，此页面会自动更新。"
        }
    }

    private fun showError(message: String) {
        status.text = message
        status.setOnClickListener { finish() }
    }

    private fun stopAuthFlow() {
        webChannelFeature?.stop()
        webChannelFeature = null
        authView?.let { view ->
            view.releaseSession()
            (view.parent as? ViewGroup)?.removeView(view)
        }
        authView = null
        authEngineSession?.close()
        authEngineSession = null
        authSession = null
        browserStore = null
    }

    override fun onDestroy() {
        stopAuthFlow()
        super.onDestroy()
    }
}
