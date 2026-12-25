package org.modafox.browser.sync

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.Switch
import android.graphics.BitmapFactory
import java.net.HttpURLConnection
import java.net.URL
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.feature.accounts.FxaCapability
import mozilla.components.feature.accounts.FxaWebChannelFeature
import mozilla.components.service.fxa.manager.FxaAccountManager
import mozilla.components.concept.sync.SyncEngine
import mozilla.components.service.fxa.manager.SyncEnginesStorage
import mozilla.components.service.fxa.sync.SyncReason
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import java.util.UUID

/** Firefox Account sign-in and Sync dashboard. */
class SyncLoginActivity : AppCompatActivity() {
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var authView: GeckoView? = null
    private var authSession: GeckoSession? = null
    private var authEngineSession: GeckoEngineSession? = null
    private var webChannelFeature: FxaWebChannelFeature? = null
    private var browserStore: BrowserStore? = null
    private var accountManager: FxaAccountManager? = null
    private var syncing = false

    private val pageBackground get() = themeColor(android.R.attr.colorBackground, 0xFFF7F7FB.toInt())
    private val surfaceColor get() = themeColor(android.R.attr.colorBackgroundFloating, 0xFFFFFFFF.toInt())
    private val primaryText get() = themeColor(android.R.attr.textColorPrimary, 0xFF202124.toInt())
    private val secondaryText get() = themeColor(android.R.attr.textColorSecondary, 0xFF656875.toInt())
    private val accent get() = themeColor(android.R.attr.colorAccent, 0xFF6750A4.toInt())
    private val dividerColor get() = (secondaryText and 0x00FFFFFF) or 0x33000000

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pageBackground)
            clipToPadding = false
        }
        status = text("正在连接 Firefox 账户服务…", 14, secondaryText)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)
        WindowInsetsControllerCompat(window, root).apply {
            val lightBars = (android.graphics.Color.red(pageBackground) * 0.299 +
                android.graphics.Color.green(pageBackground) * 0.587 +
                android.graphics.Color.blue(pageBackground) * 0.114) > 150
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
        setContentView(root)
        lifecycleScope.launch {
            runCatching { ModaFoxSync.start() }
                .onSuccess { manager ->
                    accountManager = manager
                    if (manager.authenticatedAccount() != null) showSignedIn() else beginSignIn(manager)
                }
                .onFailure { showError("无法初始化 Firefox Sync：${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private fun showSignedIn() {
        stopAuthFlow()
        root.removeAllViews()
        root.addView(topBar("Firefox Sync", "账户与同步"))
        val scroll = ScrollView(this).apply { clipToPadding = false; isFillViewport = true }
        val content = column().apply { setPadding(dp(20), dp(12), dp(20), dp(28)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val manager = requireNotNull(accountManager)
        val profile = manager.accountProfile()
        val accountName = profile?.let { reflectedProfileValue(it, "displayName", "name") }
            ?.takeIf { it.isNotBlank() } ?: profile?.email.orEmpty()
        val accountCard = card().apply {
            orientation = LinearLayout.VERTICAL
            addView(row().apply {
                gravity = Gravity.CENTER_VERTICAL
                val avatar = ImageView(this@SyncLoginActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = rounded(0x1F6750A4, 24)
                    clipToOutline = true
                    setImageDrawable(android.graphics.drawable.ColorDrawable(accent))
                }
                addView(avatar, LinearLayout.LayoutParams(dp(52), dp(52)))
                val identity = column().apply {
                    setPadding(dp(14), 0, 0, 0)
                    addView(text(accountName.ifBlank { "Firefox 账户" }, 17, primaryText, true))
                    addView(text(profile?.email.orEmpty(), 13, secondaryText).apply { setPadding(0, dp(4), 0, 0) })
                }
                addView(identity, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(this@SyncLoginActivity).apply {
                    text = "已连接"; textSize = 12f; setTextColor(0xFF16794B.toInt())
                    background = rounded(0x1F16A05D, 30); setPadding(dp(10), dp(6), dp(10), dp(6))
                })
                loadAccountAvatar(profile, avatar)
            })
        }
        content.addView(accountCard)

        content.addView(sectionTitle("同步内容"))
        val features = listOf(
            Triple("书签", SyncEngine.Bookmarks, "收藏的网站与文件夹"),
            Triple("浏览历史", SyncEngine.History, "最近访问过的网页"),
            Triple("密码", SyncEngine.Passwords, "已保存的登录信息"),
            Triple("打开的标签页", SyncEngine.Tabs, "在其他设备继续浏览"),
            Triple("地址", SyncEngine.Addresses, "表单中保存的地址"),
            Triple("付款方式", SyncEngine.CreditCards, "保存的信用卡信息"),
        )
        val enabledEngines = SyncEnginesStorage(this).getStatus()
        val featureCard = card().apply {
            orientation = LinearLayout.VERTICAL
            features.forEachIndexed { index, item ->
                addView(row().apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@SyncLoginActivity).apply {
                        text = listOf("▣", "◷", "⚿", "▤", "⌖", "▱")[index]
                        textSize = 19f; gravity = Gravity.CENTER; setTextColor(accent)
                        background = rounded(0x1F6750A4, 12)
                    }, LinearLayout.LayoutParams(dp(40), dp(40)))
                    addView(column().apply {
                        setPadding(dp(12), 0, 0, 0)
                        addView(text(item.first, 15, primaryText, true))
                        addView(text(item.third, 12, secondaryText).apply { setPadding(0, dp(3), 0, 0) })
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    val toggle = Switch(this@SyncLoginActivity).apply {
                        isChecked = enabledEngines[item.second] ?: true
                        isEnabled = manager.supportedSyncEngines()?.contains(item.second) == true
                        setOnCheckedChangeListener { _, checked -> updateSyncEngine(item.second, checked, this) }
                    }
                    addView(toggle)
                })
                if (index != features.lastIndex) addView(View(this@SyncLoginActivity).apply {
                    setBackgroundColor(dividerColor)
                }, LinearLayout.LayoutParams(-1, dp(1)).apply {
                    topMargin = dp(12); bottomMargin = dp(12); marginStart = dp(52)
                })
            }
        }
        content.addView(featureCard)
        content.addView(sectionTitle("设备之间无缝衔接"))
        val tabsCard = card().apply {
            orientation = LinearLayout.VERTICAL
            addView(text("在其他设备上打开的网页，也可以从这里接着浏览。", 13, secondaryText))
            addView(actionButton("查看其他设备的标签页", filled = false) { showRemoteTabs() }.apply {
                layoutParams = LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(14) }
            })
        }
        content.addView(tabsCard)

        val syncButton = actionButton("⟳   立即同步", filled = true) {
            if (syncing) return@actionButton
            syncing = true
            it?.isEnabled = false
            lifecycleScope.launch {
                runCatching { ModaFoxSync.syncNow() }
                    .onSuccess { showMessageDialog("同步请求已提交", "ModaFox 已向 Firefox Sync 请求同步。数据会在后台继续处理。") }
                    .onFailure { showMessageDialog("同步失败", it.message ?: it.javaClass.simpleName) }
                syncing = false
                it?.isEnabled = true
            }
        }
        content.addView(syncButton, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(20) })
        content.addView(actionButton("退出 Firefox 账户", filled = false) {
            AlertDialog.Builder(this)
                .setTitle("退出 Firefox 账户？")
                .setMessage("退出后，此设备将停止与 Firefox 账户同步。")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出登录") { _, _ ->
                    lifecycleScope.launch {
                        runCatching { ModaFoxSync.logout() }
                            .onSuccess {
                                accountManager?.let { beginSignIn(it) } ?: showError("Firefox 账户管理器尚未初始化")
                            }
                            .onFailure { showMessageDialog("退出登录失败", it.message ?: it.javaClass.simpleName) }
                    }
                }.show()
        }.apply {
            setTextColor(secondaryText)
            background = rounded(surfaceColor, 14, dividerColor)
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })

        content.addView(text("同步仅适用于默认配置文件。其他配置文件和隐私标签页不会加入同步。", 12, secondaryText).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(18), dp(8), 0)
        })
    }

    private fun beginSignIn(manager: FxaAccountManager) {
        stopAuthFlow()
        root.removeAllViews()
        root.addView(topBar("连接 Firefox 账户", "安全登录"))
        val webFrame = FrameLayout(this).apply {
            background = rounded(surfaceColor, 18)
            clipToOutline = true
        }
        root.addView(webFrame, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            setMargins(dp(16), dp(12), dp(16), dp(12))
        })
        status = text("正在准备 Mozilla 安全登录页面…", 12, secondaryText).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(surfaceColor, 10, dividerColor)
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(20), 0, dp(20), dp(8))
        })
        runCatching {
            org.modafox.browser.browser.webview.ModaFoxGecko.init(this)
            val runtime = org.modafox.browser.browser.webview.ModaFoxGecko.runtime
            val nativeSession = GeckoSession()
            val engineSession = GeckoEngineSession(runtime = runtime, geckoSessionProvider = { nativeSession })
            val engine = GeckoEngine(this, runtime = runtime)
            val tabId = UUID.randomUUID().toString()
            val tab = createTab(url = "about:blank", id = tabId, engineSession = engineSession)
            val store = BrowserStore(initialState = BrowserState(tabs = listOf(tab), selectedTabId = tabId))
            val webChannel = FxaWebChannelFeature(
                customTabSessionId = null,
                runtime = engine,
                store = store,
                accountManager = manager,
                serverConfig = ModaFoxSync.serverConfig(),
                fxaCapabilities = setOf(FxaCapability.ChooseWhatToSync),
                onCommandExecuted = {
                    lifecycleScope.launch { if (manager.authenticatedAccount() != null) showSignedIn() }
                },
            )
            val view = GeckoView(this).apply {
                setSession(nativeSession)
                setBackgroundColor(surfaceColor)
            }
            authSession = nativeSession
            authEngineSession = engineSession
            browserStore = store
            authView = view
            webChannelFeature = webChannel
            webChannel.start()
            webFrame.addView(view, FrameLayout.LayoutParams(-1, -1))
            lifecycleScope.launch {
                runCatching {
                    manager.beginAuthentication(
                        service = ModaFoxSync.SERVICE,
                        entrypoint = ModaFoxSync.EntryPoint.Settings,
                    )
                }.onSuccess { authUrl ->
                    if (authUrl.isNullOrBlank()) showError("无法启动 Firefox 账户授权，请检查网络后重试")
                    else {
                        status.visibility = View.GONE
                        nativeSession.loadUri(authUrl)
                    }
                }.onFailure { showError("无法启动登录：${it.message ?: it.javaClass.simpleName}") }
            }
        }.onFailure { showError("无法创建 Firefox 安全登录页面：${it.message ?: it.javaClass.simpleName}") }
    }

    private fun showRemoteTabs() {
        lifecycleScope.launch {
            runCatching { ModaFoxSync.remoteTabsStorage().getAll() }
                .onSuccess { devices ->
                    val entries = devices.flatMap { (client, tabs) ->
                        tabs.mapNotNull { tab ->
                            val active = tab.active()
                            if (!active.url.startsWith("http://", true) && !active.url.startsWith("https://", true)) null
                            else Pair("${client.id.take(8)} · ${active.title.ifBlank { active.url }}\n${active.url}", active.url)
                        }
                    }
                    if (entries.isEmpty()) {
                        showMessageDialog("还没有其他设备的标签页", "当你在其他已登录 Firefox 账户的设备上打开网页后，这些标签页会显示在这里。")
                    } else {
                        AlertDialog.Builder(this@SyncLoginActivity)
                            .setTitle("其他设备的标签页")
                            .setItems(entries.map { it.first }.toTypedArray()) { _, index ->
                                startActivity(org.modafox.browser.browser.MainActivity.createOpenUrlsIntent(
                                    this@SyncLoginActivity, listOf(entries[index].second),
                                    org.modafox.browser.browser.MainActivity.OPEN_TARGET_NEW_TAB,
                                ))
                            }
                            .setNegativeButton("关闭", null)
                            .show()
                    }
                }
                .onFailure { showMessageDialog("读取失败", it.message ?: it.javaClass.simpleName) }
        }
    }

    private fun reflectedProfileValue(profile: Any, vararg propertyNames: String): String? {
        val methods = profile.javaClass.methods
        return propertyNames.firstNotNullOfOrNull { property ->
            val getter = "get" + property.replaceFirstChar { it.uppercase() }
            runCatching { methods.firstOrNull { it.name == getter && it.parameterCount == 0 }?.invoke(profile)?.toString() }.getOrNull()
        }
    }

    private fun loadAccountAvatar(profile: Any?, target: ImageView) {
        val url = profile?.let { reflectedProfileValue(it, "avatar", "avatarUrl") } ?: return
        if (!url.startsWith("https://")) return
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                runCatching {
                    val connection = URL(url).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000
                        connection.instanceFollowRedirects = false
                        if (connection.responseCode !in 200..299 ||
                            !connection.contentType.orEmpty().startsWith("image/")) null
                        else connection.inputStream.use { stream -> BitmapFactory.decodeStream(stream) }
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()
            }
            if (bitmap != null && !isFinishing && !isDestroyed) target.setImageBitmap(bitmap)
        }
    }

    private fun updateSyncEngine(engine: SyncEngine, enabled: Boolean, toggle: Switch) {
        toggle.isEnabled = false
        lifecycleScope.launch {
            runCatching {
                getSharedPreferences(SyncEnginesStorage.SYNC_ENGINES_KEY, MODE_PRIVATE).edit().putBoolean(engine.nativeName, enabled).apply()
                requireNotNull(accountManager).syncNow(SyncReason.User)
            }.onSuccess { toggle.isEnabled = true }
                .onFailure { error ->
                    toggle.setOnCheckedChangeListener(null)
                    toggle.isChecked = !enabled
                    toggle.setOnCheckedChangeListener { _, value -> updateSyncEngine(engine, value, toggle) }
                    toggle.isEnabled = true
                    showMessageDialog("无法更新同步设置", error.message ?: error.javaClass.simpleName)
                }
        }
    }
    private fun showError(message: String) {
        if (::status.isInitialized) {
            status.visibility = View.VISIBLE
            status.text = message
            status.setOnClickListener {
                showMessageDialog("Firefox Sync", message)
            }
        } else {
            showMessageDialog("Firefox Sync", message)
        }
    }

    private fun topBar(title: String, subtitle: String): View = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(12))
        addView(TextView(this@SyncLoginActivity).apply {
            text = "‹"
            textSize = 30f
            setTextColor(primaryText)
            gravity = Gravity.CENTER
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(36), dp(44)))
        addView(column().apply {
            setPadding(dp(10), 0, 0, 0)
            addView(text(title, 18, primaryText, true))
            addView(text(subtitle, 12, secondaryText).apply { setPadding(0, dp(2), 0, 0) })
        })
    }

    private fun sectionTitle(value: String) = text(value, 16, primaryText, true).apply {
        setPadding(dp(2), dp(22), dp(2), dp(10))
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(surfaceColor, 18, dividerColor)
        elevation = dp(1).toFloat()
    }.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2) }

    private fun actionButton(label: String, filled: Boolean, onAction: (Button?) -> Unit) =
        Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            setTextColor(if (filled) 0xFFFFFFFF.toInt() else primaryText)
            background = rounded(if (filled) accent else surfaceColor, 14,
                if (filled) null else dividerColor)
            setOnClickListener { onAction(this) }
        }

    private fun showMessageDialog(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("确定", null).show()
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    private fun text(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            includeFontPadding = true
        }

    private fun rounded(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        stroke?.let { setStroke(dp(1), it) }
    }

    private fun themeColor(attribute: Int, fallback: Int): Int {
        val value = android.util.TypedValue()
        return if (theme.resolveAttribute(attribute, value, true)) {
            if (value.resourceId != 0) runCatching { getColor(value.resourceId) }.getOrDefault(value.data) else value.data
        } else fallback
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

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
