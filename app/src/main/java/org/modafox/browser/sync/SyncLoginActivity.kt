package org.modafox.browser.sync

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import org.modafox.browser.browser.MainActivity
import mozilla.components.feature.accounts.FxaCapability
import mozilla.components.feature.qr.QrFeature
import mozilla.components.feature.accounts.FxaWebChannelFeature
import mozilla.components.service.fxa.manager.FxaAccountManager
import mozilla.components.service.fxa.manager.SCOPE_PROFILE
import mozilla.components.service.fxa.manager.SCOPE_SESSION
import mozilla.components.service.fxa.manager.SCOPE_SYNC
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
    private var qrFeature: QrFeature? = null
    private var qrContainerId: Int = View.NO_ID

    private companion object {
        const val QR_CAMERA_PERMISSION_REQUEST_CODE = 1
    }

    private val modaFoxColors get(): org.modafox.browser.ui.theme.ModaFoxColors {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val themeName = prefs.getString("app_theme", "system") ?: "system"
        val accentName = prefs.getString("accent_color", "material_you") ?: "material_you"
        val intensity = prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
        return org.modafox.browser.ui.theme.resolveModaFoxColors(
            this, org.modafox.browser.ui.theme.ThemeMode.isLight(themeName), accentName, intensity
        )
    }
    private val pageBackground get() = modaFoxColors.background.toArgb()
    private val surfaceColor get() = modaFoxColors.cardBackground.toArgb()
    private val primaryText get() = modaFoxColors.onSurface.toArgb()
    private val secondaryText get() = modaFoxColors.secondaryText.toArgb()
    private val accent get() = modaFoxColors.primary.toArgb()
    private val dividerColor get() = modaFoxColors.divider.toArgb()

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
                    if (manager.authenticatedAccount() != null) showSignedIn() else showSignInOptions(manager)
                }
                .onFailure { showError("无法初始化 Firefox Sync：${it.message ?: it.javaClass.simpleName}") }
        }
    }

    private var accountNameView: TextView? = null
    private var accountEmailView: TextView? = null
    private var deviceNameSummary: TextView? = null
    private var authCompletionPending = false

    private fun showSignedIn() {
        stopAuthFlow()
        root.removeAllViews()
        root.addView(topBar("账户与同步", ""))

        val manager = requireNotNull(accountManager)
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val themeName = prefs.getString("app_theme", "system") ?: "system"
        val accentName = prefs.getString("accent_color", "material_you") ?: "material_you"
        val intensity = prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint"
        val colors = org.modafox.browser.ui.theme.resolveModaFoxColors(
            this, org.modafox.browser.ui.theme.ThemeMode.isLight(themeName), accentName, intensity
        )
        root.setBackgroundColor(colors.background.toArgb())
        WindowInsetsControllerCompat(window, root).apply {
            isAppearanceLightStatusBars = colors.isLight
            isAppearanceLightNavigationBars = colors.isLight
        }

        val scroll = ScrollView(this).apply { clipToPadding = false; isFillViewport = true }
        val content = column().apply { setPadding(dp(24), dp(8), dp(24), dp(24)) }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val profile = manager.accountProfile()
        val identityRow = row().apply {
            gravity = Gravity.CENTER_VERTICAL
            val identity = column().apply {
                accountNameView = text(
                    profile?.displayName?.takeIf { it.isNotBlank() } ?: "未设置显示名称",
                    16, colors.onSurface.toArgb(), true
                )
                accountEmailView = text(profile?.email.orEmpty(), 13, colors.secondaryText.toArgb())
                addView(accountNameView)
                addView(accountEmailView.apply { setPadding(0, dp(4), 0, 0) })
            }
            addView(identity, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.addView(identityRow, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(8); bottomMargin = dp(16)
        })
        refreshAccountIdentity(manager)

        content.addView(settingRow("管理账户", "更改密码、管理账户设置或删除账户", colors) {
            runCatching {
                startActivity(MainActivity.createOpenUrlsIntent(
                    this,
                    listOf("https://accounts.firefox.com/settings"),
                    MainActivity.OPEN_TARGET_NEW_TAB,
                ))
            }.onFailure { showMessageDialog("无法在 ModaFox 中打开账户设置", it.message ?: "请稍后重试") }
        })
        content.addView(settingDivider(colors.divider.toArgb()))

        val lastSync = ModaFoxSync.syncState.value.lastRequestedAt ?: 0L
        val lastSyncText = if (lastSync > 0L) {
            val elapsed = (System.currentTimeMillis() - lastSync).coerceAtLeast(0L)
            when {
                elapsed < 60_000L -> "刚刚同步"
                elapsed < 3_600_000L -> "上次同步：${elapsed / 60_000L} 分钟前"
                else -> "上次同步：${elapsed / 3_600_000L} 小时前"
            }
        } else "尚未同步"
        content.addView(settingRow("立即同步", lastSyncText, colors) {
            if (syncing) return@settingRow
            syncing = true
            lifecycleScope.launch {
                runCatching { ModaFoxSync.syncNow() }
                    .onSuccess { showMessageDialog("同步已启动", "Firefox Sync 正在后台同步。") }
                    .onFailure { showMessageDialog("同步失败", it.message ?: it.javaClass.simpleName) }
                syncing = false
            }
        })
        content.addView(settingDivider(colors.divider.toArgb()))
        val savedDeviceName = getSharedPreferences("modafox_sync", MODE_PRIVATE)
            .getString(ModaFoxSync.PREF_DEVICE_NAME, "ModaFox Android") ?: "ModaFox Android"
        content.addView(settingRow("设备名称", savedDeviceName, colors) { showDeviceNameDialog() })
        content.addView(settingDivider(colors.divider.toArgb()))
        content.addView(settingRow("退出登录", null, colors) {
            AlertDialog.Builder(this)
                .setTitle("退出 Firefox 账户？")
                .setMessage("退出后，此设备将停止与 Firefox 账户同步。")
                .setNegativeButton("取消", null)
                .setPositiveButton("退出登录") { _, _ ->
                    lifecycleScope.launch {
                        runCatching { ModaFoxSync.logout() }
                            .onSuccess {
                                accountManager?.let { showSignInOptions(it) }
                                    ?: showError("Firefox 账户管理器尚未初始化")
                            }
                            .onFailure { showMessageDialog("退出登录失败", it.message ?: it.javaClass.simpleName) }
                    }
                }.show()
        })

        content.addView(View(this).apply { setBackgroundColor(colors.divider.toArgb()) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(12) })
        content.addView(text("选择要同步的项目", 14, colors.onSurface.toArgb(), true).apply {
            setPadding(0, dp(18), 0, dp(10))
        })

        val features = listOf(
            "书签" to SyncEngine.Bookmarks,
            "付款方式" to SyncEngine.CreditCards,
            "历史记录" to SyncEngine.History,
            "密码" to SyncEngine.Passwords,
            "打开的标签页" to SyncEngine.Tabs,
            "地址" to SyncEngine.Addresses,
        )
        val storage = SyncEnginesStorage(this)
        val enabledEngines = storage.getStatus()
        features.forEach { (label, engine) ->
            val check = android.widget.CheckBox(this).apply {
                text = label
                textSize = 16f
                setTextColor(colors.onSurface.toArgb())
                buttonTintList = android.content.res.ColorStateList.valueOf(colors.primary.toArgb())
                isChecked = enabledEngines[engine] ?: true
                isEnabled = manager.supportedSyncEngines()?.contains(engine) == true
                setPadding(0, dp(4), 0, dp(4))
                minHeight = dp(48)
                setOnCheckedChangeListener { _, checked ->
                    updateSyncEngine(engine, checked, this, storage)
                }
            }
            content.addView(check, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun refreshAccountIdentity(manager: FxaAccountManager) {
        lifecycleScope.launch {
            repeat(6) {
                val profile = manager.accountProfile()
                if (profile != null) {
                    accountNameView?.text =
                        profile.displayName?.takeIf { it.isNotBlank() } ?: "未设置显示名称"
                    accountEmailView?.text = profile.email
                    return@launch
                }
                kotlinx.coroutines.delay(700L)
            }
        }
    }

    private fun settingRow(
        title: String,
        summary: String?,
        colors: org.modafox.browser.ui.theme.ModaFoxColors,
        onClick: () -> Unit,
    ) = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(if (summary == null) 52 else 64)
        isClickable = true
        isFocusable = true
        addView(column().apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(title, 16, colors.onSurface.toArgb()))
            summary?.let {
                val summaryView = text(it, 14, colors.secondaryText.toArgb()).apply { setPadding(0, dp(3), 0, 0) }
                if (title == "设备名称") deviceNameSummary = summaryView
                addView(summaryView)
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        setOnClickListener { onClick() }
    }

    private fun settingDivider(color: Int) = View(this).apply {
        setBackgroundColor(color)
        layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply {  }
    }

    /**
     * A small native entry screen, matching Fenix's two supported FxA sign-in routes:
     * QR pairing and email authentication. Both routes converge on the same
     * FxaAccountManager + FxaWebChannelFeature flow below.
     */
    private fun showSignInOptions(manager: FxaAccountManager) {
        stopAuthFlow()
        root.removeAllViews()
        root.setBackgroundColor(pageBackground)
        root.addView(topBar("连接 Firefox 账户", "选择登录方式") { finish() })

        val content = column().apply {
            setPadding(dp(24), dp(20), dp(24), dp(28))
        }
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        content.addView(text("同步你的 Firefox 数据", 22, primaryText, true))
        content.addView(text(
            "连接已有的 Mozilla 账户，在设备之间同步书签、密码、历史记录和标签页。",
            14, secondaryText
        ).apply { setPadding(0, dp(8), 0, dp(24)) })

        content.addView(card().apply {
            addView(text("使用电脑 Firefox 扫码", 16, primaryText, true))
            addView(text(
                "在电脑上打开 firefox.com/pair，使用此设备扫描屏幕上的二维码，无需在手机上输入密码。",
                13, secondaryText
            ).apply { setPadding(0, dp(6), 0, dp(16)) })
            addView(actionButton("扫码连接", true) { showQrScanner(manager) },
                LinearLayout.LayoutParams(-1, dp(48)))
        })
        content.addView(View(this).apply { setBackgroundColor(dividerColor) },
            LinearLayout.LayoutParams(-1, dp(1)).apply {
                topMargin = dp(18); bottomMargin = dp(18)
            })
        content.addView(card().apply {
            addView(text("使用邮箱登录", 16, primaryText, true))
            addView(text(
                "通过 Mozilla 官方账户页面输入邮箱，并按提示完成密码或邮箱验证。",
                13, secondaryText
            ).apply { setPadding(0, dp(6), 0, dp(16)) })
            addView(actionButton("使用邮箱继续", false) { beginSignIn(manager) },
                LinearLayout.LayoutParams(-1, dp(48)))
        })
    }

    @Suppress("DEPRECATION")
    private fun showQrScanner(manager: FxaAccountManager) {
        stopAuthFlow()
        qrFeature?.let { feature ->
            feature.onBackPressed()
            feature.stop()
        }
        qrFeature = null
        root.removeAllViews()
        root.setBackgroundColor(pageBackground)
        root.addView(topBar("扫码连接", "扫描电脑 Firefox 上的配对二维码") {
            qrFeature?.let { feature ->
                feature.onBackPressed()
                feature.stop()
            }
            qrFeature = null
            showSignInOptions(manager)
        })
        root.addView(text(
            "在电脑 Firefox 中访问 firefox.com/pair，显示二维码后，将二维码放入扫描框内。",
            14, secondaryText
        ).apply { setPadding(dp(24), dp(8), dp(24), dp(16)) })

        val scanner = FrameLayout(this).apply {
            id = View.generateViewId()
            qrContainerId = id
            background = rounded(surfaceColor, 18)
            clipToOutline = true
        }
        root.addView(scanner, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            setMargins(dp(16), 0, dp(16), dp(20))
        })

        val feature = QrFeature(
            context = this,
            fragmentManager = supportFragmentManager,
            onScanResult = { pairingUrl ->
                if (!isValidPairingUrl(pairingUrl)) {
                    showMessageDialog("二维码无效", "请扫描 Firefox 桌面版 firefox.com/pair 页面生成的配对二维码。")
                    showQrScanner(manager)
                    return@QrFeature
                }
                qrFeature?.stop()
                qrFeature = null
                beginSignIn(manager, pairingUrl)
            },
            onNeedToRequestPermissions = { permissions ->
                requestPermissions(permissions, QR_CAMERA_PERMISSION_REQUEST_CODE)
            },
        )
        qrFeature = feature
        feature.start()
        feature.scan(scanner.id)
    }

    private fun isValidPairingUrl(value: String): Boolean = runCatching {
        val uri = android.net.Uri.parse(value)
        uri.scheme == "https" &&
            uri.host.equals("accounts.firefox.com", ignoreCase = true) &&
            uri.path.orEmpty().startsWith("/pair")
    }.getOrDefault(false)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != QR_CAMERA_PERMISSION_REQUEST_CODE) return

        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            qrFeature?.onPermissionsResult(permissions, grantResults)
        } else {
            qrFeature?.stop()
            qrFeature = null
            showMessageDialog("无法使用扫码登录", "需要允许 ModaFox 使用摄像头才能扫描 Firefox 配对二维码。你也可以改用邮箱登录。")
            accountManager?.let { showSignInOptions(it) }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val feature = qrFeature
        if (feature != null) {
            feature.onBackPressed()
            feature.stop()
            qrFeature = null
            accountManager?.let { showSignInOptions(it) } ?: finish()
        } else {
            super.onBackPressed()
        }
    }

    private fun beginSignIn(manager: FxaAccountManager, pairingUrl: String? = null) {
        qrFeature?.let { it.stop(); it.onBackPressed() }
        qrFeature = null
        stopAuthFlow()
        root.removeAllViews()
        root.addView(topBar(
            if (pairingUrl == null) "邮箱登录" else "扫码登录",
            "由 Mozilla 安全认证"
        ) {
            stopAuthFlow()
            showSignInOptions(manager)
        })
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
                    if (!authCompletionPending) {
                        authCompletionPending = true
                        lifecycleScope.launch {
                            repeat(40) {
                                if (manager.authenticatedAccount() != null) {
                                    ModaFoxSync.onAuthenticationCompleted()
                                    showSignedIn()
                                    return@launch
                                }
                                kotlinx.coroutines.delay(500L)
                            }
                            authCompletionPending = false
                        }
                    }
                },
            )
            val view = GeckoView(this).apply {
                setSession(nativeSession)
                setBackgroundColor(surfaceColor)
            }
            // Keep the authentication session on the same runtime extension lifecycle
            // as normal tabs, while retaining a dedicated GeckoSession for FxA.
            org.modafox.browser.extensions.ModaFoxExtensions.onSessionCreated(nativeSession)
            org.modafox.browser.extensions.ModaFoxExtensions.setActiveSession(nativeSession)
            authSession = nativeSession
            authEngineSession = engineSession
            browserStore = store
            authView = view
            webChannelFeature = webChannel
            webChannel.start()
            webFrame.addView(view, FrameLayout.LayoutParams(-1, -1))
            applyLoginPageColorScheme {
                runtime.webExtensionController.ensureBuiltIn(
                    "resource://android/assets/fxa-theme/",
                    "fxa-theme@modafox.org",
                ).accept(
                    {
                        lifecycleScope.launch {
                            runCatching {
                                manager.beginAuthentication(
                                    pairingUrl = pairingUrl,
                                    service = ModaFoxSync.SERVICE,
                                    entrypoint = ModaFoxSync.EntryPoint.Settings,
                                    authScopes = if (pairingUrl == null) {
                                        setOf(SCOPE_PROFILE, SCOPE_SYNC)
                                    } else {
                                        setOf(SCOPE_PROFILE, SCOPE_SYNC, SCOPE_SESSION)
                                    },
                                )
                            }.onSuccess { authUrl ->
                                if (authUrl.isNullOrBlank()) {
                                    showError("无法启动 Firefox 账户授权，请检查网络后重试")
                                } else {
                                    status.visibility = View.GONE
                                    nativeSession.loadUri(authUrl)
                                }
                            }.onFailure {
                                showError("无法启动登录：${it.message ?: it.javaClass.simpleName}")
                            }
                        }
                    },
                    { error ->
                        showError("无法加载 Firefox 账户主题：${error?.message ?: error?.javaClass?.simpleName ?: "未知错误"}")
                    },
                )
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

    private fun showDeviceNameDialog() {
        val input = android.widget.EditText(this).apply {
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setText(getSharedPreferences("modafox_sync", MODE_PRIVATE)
                .getString(ModaFoxSync.PREF_DEVICE_NAME, "ModaFox Android") ?: "ModaFox Android")
            setSelection(text.length)
        }
        val container = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input, FrameLayout.LayoutParams(-1, -2))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("设备名称")
            .setMessage("此名称会显示在其他 Firefox 设备的同步列表中。")
            .setView(container)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text.toString().trim()
                if (name.isBlank() || name.length > 50) {
                    input.error = "请输入 1–50 个字符"
                    return@setOnClickListener
                }
                dialog.dismiss()
                lifecycleScope.launch {
                    runCatching { ModaFoxSync.updateDeviceName(this@SyncLoginActivity, name) }
                        .onSuccess {
                            deviceNameSummary?.text = name
                            showMessageDialog("设备名称已更新", "新名称将在 Firefox Sync 设备列表中生效。")
                        }
                        .onFailure { showMessageDialog("更新失败", it.message ?: it.javaClass.simpleName) }
                }
            }
        }
        dialog.show()
    }

    private fun updateSyncEngine(
        engine: SyncEngine,
        enabled: Boolean,
        toggle: android.widget.CheckBox,
        storage: SyncEnginesStorage,
    ) {
        toggle.isEnabled = false
        lifecycleScope.launch {
            runCatching {
                getSharedPreferences(SyncEnginesStorage.SYNC_ENGINES_KEY, MODE_PRIVATE).edit().putBoolean(engine.nativeName, enabled).apply()
                requireNotNull(accountManager).syncNow(SyncReason.User)
            }.onSuccess { toggle.isEnabled = true }
                .onFailure { error ->
                    toggle.setOnCheckedChangeListener(null)
                    toggle.isChecked = !enabled
                    toggle.setOnCheckedChangeListener { _, value ->
                        updateSyncEngine(engine, value, toggle, storage)
                    }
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

    private fun topBar(title: String, subtitle: String, onBack: () -> Unit = { finish() }): View = row().apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(16), dp(20), dp(12))
        addView(TextView(this@SyncLoginActivity).apply {
            text = "‹"
            textSize = 30f
            setTextColor(primaryText)
            gravity = Gravity.CENTER
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(dp(36), dp(44)))
        addView(column().apply {
            setPadding(dp(10), 0, 0, 0)
            addView(text(title, 18, primaryText, true))
            if (subtitle.isNotBlank()) {
                addView(text(subtitle, 12, secondaryText).apply { setPadding(0, dp(2), 0, 0) })
            }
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

    private fun applyLoginPageColorScheme(onApplied: () -> Unit) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val themeName = prefs.getString("app_theme", "system") ?: "system"
        val isLight = org.modafox.browser.ui.theme.ThemeMode.isLight(themeName)
        val runtime = org.modafox.browser.browser.webview.ModaFoxGecko.runtime
        runtime.settings.preferredColorScheme = when (themeName) {
            org.modafox.browser.ui.theme.ThemeMode.LIGHT -> org.mozilla.geckoview.GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
            org.modafox.browser.ui.theme.ThemeMode.DARK -> org.mozilla.geckoview.GeckoRuntimeSettings.COLOR_SCHEME_DARK
            else -> org.mozilla.geckoview.GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
        }

        // The FxA page reads CSS prefers-color-scheme. These Gecko prefs are async,
        // so wait for every write before navigating to the first login document.
        val overrides = listOf(
            "layout.css.prefers-color-scheme.content-override" to
                (if (themeName == org.modafox.browser.ui.theme.ThemeMode.SYSTEM) 2 else if (isLight) 0 else 1),
            "ui.systemUsesDarkTheme" to (if (isLight) 0 else 1),
        )
        val remaining = java.util.concurrent.atomic.AtomicInteger(overrides.size)
        val finishOne: () -> Unit = {
            if (remaining.decrementAndGet() == 0) onApplied()
        }
        overrides.forEach { (name, value) ->
            runCatching {
                org.mozilla.geckoview.GeckoPreferenceController.setGeckoPref(
                    name, value, org.mozilla.geckoview.GeckoPreferenceController.PREF_BRANCH_USER
                ).accept({ finishOne() }, { finishOne() })
            }.onFailure { finishOne() }
        }
    }

    private fun applyBrowserColorScheme() {
        val gecko = org.modafox.browser.browser.webview.ModaFoxGecko
        if (!gecko.isRuntimeReady()) return
        runCatching {
            org.mozilla.geckoview.GeckoPreferenceController.clearGeckoUserPref(
                "layout.css.prefers-color-scheme.content-override"
            )
            org.mozilla.geckoview.GeckoPreferenceController.clearGeckoUserPref("ui.systemUsesDarkTheme")
        }
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val themeName = prefs.getString("app_theme", "system") ?: "system"
        gecko.runtime.settings.preferredColorScheme =
            when (themeName) {
                org.modafox.browser.ui.theme.ThemeMode.LIGHT -> org.mozilla.geckoview.GeckoRuntimeSettings.COLOR_SCHEME_LIGHT
                org.modafox.browser.ui.theme.ThemeMode.DARK -> org.mozilla.geckoview.GeckoRuntimeSettings.COLOR_SCHEME_DARK
                else -> org.mozilla.geckoview.GeckoRuntimeSettings.COLOR_SCHEME_SYSTEM
            }
    }

    private fun stopAuthFlow() {
        qrFeature?.let { feature ->
            feature.onBackPressed()
            feature.stop()
        }
        qrFeature = null
        applyBrowserColorScheme()
        authCompletionPending = false
        webChannelFeature?.stop()
        webChannelFeature = null
        authSession?.let { session ->
            org.modafox.browser.extensions.ModaFoxExtensions.setActiveSession(null)
            org.modafox.browser.extensions.ModaFoxExtensions.onSessionDestroyed(session)
        }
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
