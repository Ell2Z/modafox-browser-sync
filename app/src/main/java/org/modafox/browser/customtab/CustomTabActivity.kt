package org.modafox.browser.customtab

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.preference.PreferenceManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mozilla.components.browser.engine.gecko.GeckoEngine
import mozilla.components.browser.engine.gecko.GeckoEngineSession
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.browser.state.store.BrowserStore
import mozilla.components.feature.accounts.FxaCapability
import mozilla.components.feature.accounts.FxaWebChannelFeature
import org.modafox.browser.sync.ModaFoxSync
import java.util.UUID
import org.modafox.browser.R
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.menu.ExtensionsMenuPanel
import org.modafox.browser.extensions.ExtensionHost
import org.modafox.browser.extensions.ExtensionsActivity
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.browser.delegates.DownloadFolderPickerHost
import org.modafox.browser.browser.delegates.applyWebDarkMode
import org.modafox.browser.browser.delegates.downloadFolderPickerIntent
import org.modafox.browser.browser.delegates.showPopupWindowPrompt
import org.modafox.browser.browser.dialogs.HttpsOnlyDialog
import org.modafox.browser.browser.dialogs.HttpsOnlyRequest
import org.modafox.browser.browser.dialogs.JsDialog
import org.modafox.browser.browser.dialogs.JsDialogRequest
import org.modafox.browser.browser.webview.CustomViewCallback
import org.modafox.browser.browser.webview.FileChooserParams
import org.modafox.browser.browser.webview.ModaFoxGecko
import org.modafox.browser.browser.webview.ModaFoxWebChromeClient
import org.modafox.browser.browser.webview.ModaFoxWebView
import org.modafox.browser.browser.webview.ModaFoxWebViewClient
import org.modafox.browser.settings.desktopmode.DesktopModeActivity
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import org.modafox.browser.ui.ConfirmDialogHostActivity
import org.modafox.browser.ui.ModaFoxSnackbarHost
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.SnackbarHostActivity
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.ui.listscreen.ListMenuItem
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.runQuietly

class CustomTabActivity : ModaFoxActivity(), OverlayHostActivity, SnackbarHostActivity, ConfirmDialogHostActivity, DownloadFolderPickerHost {

    override var overlayContent by mutableStateOf<(@Composable () -> Unit)?>(null)
    override val snackbarHostState = SnackbarHostState()
    override var confirmDialogConfig by mutableStateOf<ConfirmDialogConfig?>(null)

    private var webView: ModaFoxWebView? = null
    private var fxaWebChannelFeature: FxaWebChannelFeature? = null
    private var fxaCompletionPending = false
    private var previousActiveExtSession: org.mozilla.geckoview.GeckoSession? = null
    private var pageTitle by mutableStateOf("")
    private var pageUrl by mutableStateOf("")
    private var pageProgress by mutableIntStateOf(0)
    private var extensionsExpanded by mutableStateOf(false)
    private var isDesktopMode by mutableStateOf(false)
    private var preDesktopUrl: String? = null
    private var desktopReloadHost: String? = null
    private var jsDialogRequest by mutableStateOf<JsDialogRequest?>(null)
    private var httpsOnlyRequest by mutableStateOf<HttpsOnlyRequest?>(null)
    private var isFullscreen by mutableStateOf(false)
    private var fullscreenCallback: CustomViewCallback? = null
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var folderPickerCallback: ((Uri) -> Unit)? = null

    private val fileChooserLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        filePathCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data))
        filePathCallback = null
    }

    private val folderPickerLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.takeIf { result.resultCode == RESULT_OK }?.let { folderPickerCallback?.invoke(it) }
        folderPickerCallback = null
    }

    override fun pickDownloadFolder(onPicked: (Uri) -> Unit) {
        folderPickerCallback = onPicked
        folderPickerLauncher.launch(downloadFolderPickerIntent())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.data
        val scheme = data?.scheme?.lowercase()
        val startUrl = data?.toString()?.takeIf { scheme == "http" || scheme == "https" }
        if (startUrl == null) {
            finish()
            return
        }
        pageUrl = startUrl
        ModaFoxGecko.init(this)
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        val toolbarAtBottom = prefs.getString("address_bar_position", "top") == "bottom"

        val view = ModaFoxWebView(this)
        view.settings.javaScriptEnabled = prefs.getBoolean("javascript_enabled", true)
        settleDesktopModeForUrl(startUrl, reloadIfChanged = false, view = view)
        applyWebDarkMode(view)
        bindDownloads(view)
        view.webViewClient = ModaFoxWebViewClient(
            prefs = prefs,
            onPageStartedCallback = { url -> settleDesktopModeForUrl(url, reloadIfChanged = true, view = view) },
            onTabUrlUpdatedCallback = { _, url -> pageUrl = url },
            getTabId = { "custom_tab" },
            onHttpsOnlyBlocked = { req ->
                runOnUiThread {
                    httpsOnlyRequest?.cancel()
                    httpsOnlyRequest = req
                }
            }
        )
        view.webChromeClient = ModaFoxWebChromeClient(
            onTitleChanged = { pageTitle = it },
            onProgressChanged = { pageProgress = it },
            onUrlChanged = { if (it.isNotEmpty()) pageUrl = it },
            onNewWindowRequest = { view.loadUrl(it) },
            onPopupWindowRequest = { popup ->
                if (isFullscreen) {
                    popup.decline()
                } else {
                    showPopupWindowPrompt(popup, view.url) {
                        val uri = Uri.parse(popup.url)
                        val scheme = uri.scheme?.lowercase()
                        val client = view.webViewClient
                        popup.decline()
                        if ((scheme != "http" && scheme != "https") || client == null || !client.tryOpenInApp(view, uri)) {
                            view.loadUrl(popup.url)
                        }
                    }
                }
            },
            onFullscreenShow = { _, callback -> enterFullscreen(callback) },
            onFullscreenHide = { leaveFullscreen() },
            isFullscreenActive = { isFullscreen },
            onFileChooser = { callback, params -> launchFileChooser(callback, params) },
            onJsDialog = { jsDialogRequest?.cancel(); jsDialogRequest = it }
        )
        webView = view
        if (intent.getBooleanExtra(EXTRA_FXA_AUTH, false)) attachFirefoxAccountChannel(view)
        view.loadUrl(startUrl)

        setContent {
            ModaFoxComposeTheme(theme = theme) {
                val colors = LocalModaFoxColors.current
                BackHandler {
                    when {
                        isFullscreen -> fullscreenCallback?.onCustomViewHidden()
                        view.canGoBack() -> view.goBack()
                        else -> finish()
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(colors.background)
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .then(if (isFullscreen) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing))
                    ) {
                        if (!isFullscreen) {
                            if (!toolbarAtBottom) {
                                CustomTabBar(
                                    title = pageTitle,
                                    url = pageUrl,
                                    isDesktopMode = isDesktopMode,
                                    extensionsExpanded = extensionsExpanded,
                                    onToggleExtensions = { extensionsExpanded = !extensionsExpanded },
                                    onClose = { finish() },
                                    onShare = { shareCurrent() },
                                    onCopy = { copyCurrent() },
                                    onDesktopMode = { toggleDesktopMode() },
                                    onOpenInModaFox = { openInModaFox() }
                                )
                                ExtensionsMenuPanel(
                                    expanded = extensionsExpanded,
                                    onExtensionClick = { id, actionable ->
                                        extensionsExpanded = false
                                        if (actionable) ModaFoxExtensions.clickAction(id)
                                        else ExtensionsActivity.launch(this@CustomTabActivity, id)
                                    },
                                    onExtensionSettings = { id ->
                                        extensionsExpanded = false
                                        ExtensionsActivity.launch(this@CustomTabActivity, id)
                                    },
                                    onManage = {
                                        extensionsExpanded = false
                                        ExtensionsActivity.launch(this@CustomTabActivity)
                                    }
                                )
                                if (pageProgress in 1..99) {
                                    LinearProgressIndicator(
                                        progress = { pageProgress / 100f },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = colors.primary,
                                        trackColor = colors.divider
                                    )
                                }
                            }
                        }
                        AndroidView(
                            factory = { view },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        )
                        if (!isFullscreen && toolbarAtBottom) {
                            ExtensionsMenuPanel(
                                expanded = extensionsExpanded,
                                onExtensionClick = { id, actionable ->
                                    extensionsExpanded = false
                                    if (actionable) ModaFoxExtensions.clickAction(id)
                                    else ExtensionsActivity.launch(this@CustomTabActivity, id)
                                },
                                onExtensionSettings = { id ->
                                    extensionsExpanded = false
                                    ExtensionsActivity.launch(this@CustomTabActivity, id)
                                },
                                onManage = {
                                    extensionsExpanded = false
                                    ExtensionsActivity.launch(this@CustomTabActivity)
                                }
                            )
                            CustomTabBar(
                                title = pageTitle,
                                url = pageUrl,
                                isDesktopMode = isDesktopMode,
                                extensionsExpanded = extensionsExpanded,
                                onToggleExtensions = { extensionsExpanded = !extensionsExpanded },
                                onClose = { finish() },
                                onShare = { shareCurrent() },
                                onCopy = { copyCurrent() },
                                onDesktopMode = { toggleDesktopMode() },
                                onOpenInModaFox = { openInModaFox() }
                            )
                            if (pageProgress in 1..99) {
                                LinearProgressIndicator(
                                    progress = { pageProgress / 100f },
                                    modifier = Modifier.fillMaxWidth(),
                                    color = colors.primary,
                                    trackColor = colors.divider
                                )
                            }
                        }
                    }
                    overlayContent?.invoke()
                    jsDialogRequest?.let { request ->
                        JsDialog(request, hideStatusBar, hideSystemNavigation) { jsDialogRequest = null }
                    }
                    httpsOnlyRequest?.let { req ->
                        HttpsOnlyDialog(req, hideStatusBar, hideSystemNavigation) { httpsOnlyRequest = null }
                    }
                    ConfirmDialogHost(confirmDialogConfig, hideStatusBar, hideSystemNavigation) { confirmDialogConfig = null }
                    ModaFoxSnackbarHost(snackbarHostState)
                    ExtensionHost()
                }
            }
        }
    }

    private fun isSaveDesktopStateEnabled(): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        return prefs.getString(DesktopModeActivity.PREF_DESKTOP_MODE_SAVE_STATE, DesktopModeActivity.VALUE_SAVE_STATE) ==
            DesktopModeActivity.VALUE_SAVE_STATE
    }

    private fun defaultDesktopMode(): Boolean =
        DesktopModeActivity.isAutoLargeScreenEnabled(this, PreferenceManager.getDefaultSharedPreferences(this))

    private fun settleDesktopModeForUrl(url: String, reloadIfChanged: Boolean, view: ModaFoxWebView) {
        val host = runCatching { Uri.parse(url).host }.getOrNull()?.takeIf { it.isNotEmpty() && url.startsWith("http") }
            ?: run {
                view.settings.desktopMode = isDesktopMode
                return
            }
        val pendingHost = desktopReloadHost
        if (pendingHost != null && org.modafox.browser.util.registeredDomain(pendingHost) == org.modafox.browser.util.registeredDomain(host)) {
            desktopReloadHost = null
            return
        }
        val defaultDesktop = defaultDesktopMode()
        val savedState = if (isSaveDesktopStateEnabled()) {
            SitePermissionManager.getState(this, host, SitePermissionDatabase.TYPE_DESKTOP_MODE)
        } else null
        val targetDesktop = when (savedState) {
            SitePermissionDatabase.STATE_ALLOW -> true
            SitePermissionDatabase.STATE_DENY -> false
            else -> defaultDesktop
        }
        val changed = targetDesktop != isDesktopMode
        if (changed) isDesktopMode = targetDesktop
        view.settings.desktopMode = isDesktopMode
        if (reloadIfChanged && changed) {
            val targetUrl = if (isDesktopMode) {
                preDesktopUrl = url
                org.modafox.browser.util.stripMobileSubdomain(url)
            } else {
                val saved = preDesktopUrl
                preDesktopUrl = null
                if (saved != null && org.modafox.browser.util.matchesPreDesktopUrl(saved, url)) saved else url
            }
            desktopReloadHost = runCatching { Uri.parse(targetUrl).host }.getOrNull() ?: host
            view.stopLoading()
            view.loadUrl(targetUrl, bypassCache = true)
        }
    }

    private fun toggleDesktopMode() {
        val view = webView ?: return
        isDesktopMode = !isDesktopMode
        val currentUrl = view.url.orEmpty()
        val savedPreDesktopUrl = preDesktopUrl
        val targetUrl = when {
            isDesktopMode -> {
                preDesktopUrl = currentUrl
                org.modafox.browser.util.stripMobileSubdomain(currentUrl)
            }
            savedPreDesktopUrl != null &&
                org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentUrl) -> {
                preDesktopUrl = null
                savedPreDesktopUrl
            }
            else -> {
                preDesktopUrl = null
                currentUrl
            }
        }
        val host = runCatching { Uri.parse(targetUrl).host }.getOrNull()?.takeIf { it.isNotEmpty() && targetUrl.startsWith("http") }
            ?: runCatching { Uri.parse(currentUrl).host }.getOrNull()?.takeIf { it.isNotEmpty() && currentUrl.startsWith("http") }
        if (host != null && isSaveDesktopStateEnabled()) {
            val defaultDesktop = defaultDesktopMode()
            if (isDesktopMode == defaultDesktop) {
                SitePermissionManager.deleteEntryAsync(this, host, SitePermissionDatabase.TYPE_DESKTOP_MODE)
            } else {
                val state = if (isDesktopMode) SitePermissionDatabase.STATE_ALLOW else SitePermissionDatabase.STATE_DENY
                SitePermissionManager.setStateAsync(this, host, SitePermissionDatabase.TYPE_DESKTOP_MODE, state)
            }
        }
        view.settings.desktopMode = isDesktopMode
        if (targetUrl != currentUrl && targetUrl.isNotEmpty()) {
            desktopReloadHost = host
            view.loadUrl(targetUrl, bypassCache = true)
        } else {
            view.reload(bypassCache = true)
        }
    }

    override fun isImmersiveFullscreen(): Boolean = isFullscreen

    private fun enterFullscreen(callback: CustomViewCallback) {
        fullscreenCallback = callback
        isFullscreen = true
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun leaveFullscreen() {
        fullscreenCallback = null
        isFullscreen = false
        WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    private fun launchFileChooser(callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback
        val mimeTypes = params.acceptTypes.orEmpty().filter { it.contains('/') }
        val content = Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeTypes.singleOrNull() ?: "*/*"
            if (mimeTypes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes.toTypedArray())
            if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        return try {
            fileChooserLauncher.launch(Intent.createChooser(content, null))
            true
        } catch (_: ActivityNotFoundException) {
            filePathCallback = null
            false
        }
    }

    private fun currentUrl(): String = pageUrl.ifEmpty { webView?.url ?: intent.data?.toString().orEmpty() }

    private fun shareCurrent() {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, currentUrl())
        runQuietly { startActivity(Intent.createChooser(send, null)) }
    }

    private fun copyCurrent() {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("", currentUrl()))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.download_menu_link_copied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openInModaFox() {
        openInModaFoxUrl(currentUrl())
        finish()
    }

    internal fun openInModaFoxUrl(url: String) {
        // Use a trusted in-app navigation intent instead of ACTION_VIEW. The latter can be
        // resolved back to CustomTabLauncherActivity and reopen this Custom Tab indefinitely.
        val open = MainActivity.createOpenUrlsIntent(
            this,
            listOf(url),
            MainActivity.OPEN_TARGET_NEW_TAB,
            fxaAuth = intent.getBooleanExtra(EXTRA_FXA_AUTH, false)
        )
        runQuietly { startActivity(open) }
    }

    override fun onResume() {
        super.onResume()
        webView?.let { view ->
            view.onResume()
            val prev = org.modafox.browser.extensions.ModaFoxExtensions.activeSessionOrNull()
            if (prev !== view.session) previousActiveExtSession = prev
            org.modafox.browser.extensions.ModaFoxExtensions.setActiveSession(view.session)
        }
    }

    override fun onPause() {
        webView?.let { view ->
            if (org.modafox.browser.extensions.ModaFoxExtensions.activeSessionOrNull() === view.session) {
                val restore = previousActiveExtSession?.takeIf { it.isOpen }
                org.modafox.browser.extensions.ModaFoxExtensions.setActiveSession(restore)
            }
            view.onPause()
        }
        super.onPause()
    }

    private fun attachFirefoxAccountChannel(view: ModaFoxWebView) {
        runCatching {
            val manager = ModaFoxSync.accountManager(this)
            val runtime = ModaFoxGecko.runtime
            val engineSession = GeckoEngineSession(
                runtime = runtime,
                geckoSessionProvider = { view.session },
                openGeckoSession = false,
            )
            val engine = GeckoEngine(this, runtime = runtime)
            val tabId = UUID.randomUUID().toString()
            val tab = createTab(url = "about:blank", id = tabId, engineSession = engineSession)
            val store = BrowserStore(initialState = BrowserState(tabs = listOf(tab), selectedTabId = tabId))
            FxaWebChannelFeature(
                customTabSessionId = null,
                runtime = engine,
                store = store,
                accountManager = manager,
                serverConfig = ModaFoxSync.serverConfig(),
                fxaCapabilities = setOf(FxaCapability.ChooseWhatToSync),
                onCommandExecuted = {
                    if (!fxaCompletionPending) {
                        fxaCompletionPending = true
                        lifecycleScope.launch {
                            repeat(40) {
                                if (manager.authenticatedAccount() != null) {
                                    ModaFoxSync.onAuthenticationCompleted()
                                    setResult(RESULT_OK)
                                    finish()
                                    return@launch
                                }
                                delay(500L)
                            }
                            fxaCompletionPending = false
                        }
                    }
                },
            ).also {
                fxaWebChannelFeature = it
                it.start()
            }
        }.onFailure { error ->
            android.widget.Toast.makeText(this, "无法初始化 Firefox 账户授权：" + (error.message ?: error.javaClass.simpleName), android.widget.Toast.LENGTH_LONG).show()
            setResult(RESULT_CANCELED)
            finish()
        }
    }
    override fun onDestroy() {
        fxaWebChannelFeature?.stop()
        fxaWebChannelFeature = null
        previousActiveExtSession = null
        jsDialogRequest?.cancel()
        filePathCallback?.onReceiveValue(null)
        webView?.destroy()
        webView = null
        super.onDestroy()
    }
    companion object {
        const val EXTRA_FXA_AUTH = "org.modafox.browser.customtab.EXTRA_FXA_AUTH"
    }
}

@Composable
private fun CustomTabBar(
    title: String,
    url: String,
    isDesktopMode: Boolean,
    extensionsExpanded: Boolean,
    onToggleExtensions: () -> Unit,
    onClose: () -> Unit,
    onShare: () -> Unit,
    onCopy: () -> Unit,
    onDesktopMode: () -> Unit,
    onOpenInModaFox: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var menuOpen by remember { mutableStateOf(false) }
    val host = remember(url) { runCatching { Uri.parse(url).host }.getOrNull().orEmpty() }
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = colors.iconTint)
        }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(
                text = title.ifEmpty { host },
                color = colors.onSurface,
                fontSize = 15.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = host,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onToggleExtensions) {
            Icon(
                Icons.Filled.Extension,
                contentDescription = stringResource(R.string.ext_title),
                tint = if (extensionsExpanded) colors.primary else colors.iconTint
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.shortcut_manager_more_options), tint = colors.iconTint)
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                shape = PopupShape,
                containerColor = colors.popupBackground
            ) {
                ListMenuItem(Icons.Filled.Share, stringResource(R.string.download_menu_share), checked = false) {
                    menuOpen = false; onShare()
                }
                ListMenuItem(Icons.Filled.ContentCopy, stringResource(R.string.downloads_sheet_copy_link), checked = false) {
                    menuOpen = false; onCopy()
                }
                ListMenuItem(Icons.Filled.DesktopWindows, stringResource(R.string.desktop_mode), checked = isDesktopMode) {
                    menuOpen = false; onDesktopMode()
                }
                ListMenuItem(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.custom_tab_open_in_modafox), checked = false) {
                    menuOpen = false; onOpenInModaFox()
                }
            }
        }
    }
}
