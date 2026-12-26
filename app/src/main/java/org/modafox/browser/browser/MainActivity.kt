package org.modafox.browser.browser
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.browser.delegates.*
import org.modafox.browser.browser.find.*
import org.modafox.browser.browser.reader.ReaderArticle
import org.modafox.browser.browser.reader.ReaderSettings
import org.modafox.browser.browser.reader.toHtml
import org.modafox.browser.browser.sheets.*
import org.modafox.browser.browser.suggestions.*
import org.modafox.browser.browser.webview.*

import android.Manifest
import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import kotlin.math.abs
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.R
import org.modafox.browser.BuildConfig
import org.modafox.browser.crash.CrashHandler
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.tabs.TabManager
import org.modafox.browser.ui.ModaFoxSnackbarHost
import org.modafox.browser.ui.ConfirmDialogHostActivity
import org.modafox.browser.browser.delegates.DownloadFolderPickerHost
import org.modafox.browser.browser.delegates.launchDownloadDialogFolderPicker
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.SnackbarHostActivity
import org.modafox.browser.ui.UNDO_SNACKBAR_TIMEOUT_MS
import org.modafox.browser.ui.showModaFoxSnackbar
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.ui.theme.ThemeMode
import org.modafox.browser.update.UpdateChecker
import org.modafox.browser.util.runQuietly

class MainActivity : ModaFoxActivity(), OverlayHostActivity, SnackbarHostActivity, ConfirmDialogHostActivity, DownloadFolderPickerHost {

    companion object {
        private const val TRIM_MEMORY_UI_HIDDEN_LEVEL = 20
        private const val TRIM_MEMORY_BACKGROUND_LEVEL = 40
        private const val TRIM_MEMORY_MODERATE_LEVEL = 60
        const val EXTRA_REFRESH_LINK_MODE = "extra_refresh_link_mode"
        const val EXTRA_REFRESH_LINK_DOWNLOAD_ID = "extra_refresh_link_download_id"
        const val EXTRA_REFRESH_LINK_FILENAME = "extra_refresh_link_filename"
        const val EXTRA_REFRESH_LINK_ORIGINAL_URL = "extra_refresh_link_original_url"
        const val EXTRA_REFRESH_LINK_ORIGINAL_REFERER = "extra_refresh_link_original_referer"
        const val EXTRA_REFRESH_LINK_PAGE_URL = "extra_refresh_link_page_url"
        const val EXTRA_SHORTCUT_ID = "extra_shortcut_id"
        const val ACTION_SHORTCUT_SEARCH = "org.modafox.browser.ACTION_SHORTCUT_SEARCH"
        const val ACTION_SHORTCUT_INCOGNITO = "org.modafox.browser.ACTION_SHORTCUT_INCOGNITO"
        const val ACTION_SHORTCUT_QR_SCAN = "org.modafox.browser.ACTION_SHORTCUT_QR_SCAN"
        const val ACTION_SHORTCUT_VOICE_SEARCH = "org.modafox.browser.ACTION_SHORTCUT_VOICE_SEARCH"
        const val ACTION_SHOW_QR_CODE = "org.modafox.browser.ACTION_SHOW_QR_CODE"
        const val ACTION_OPEN_UPDATE = "org.modafox.browser.ACTION_OPEN_UPDATE"
        const val EXTRA_QR_URL = "extra_qr_url"
        const val EXTRA_QR_TITLE = "extra_qr_title"
        const val ACTION_OPEN_URLS = "org.modafox.browser.ACTION_OPEN_URLS"
        const val EXTRA_OPEN_URLS = "extra_open_urls"
        const val EXTRA_OPEN_TARGET = "extra_open_target"
        const val OPEN_TARGET_CURRENT = "current"
        const val OPEN_TARGET_NEW_TAB = "new_tab"
        const val OPEN_TARGET_INCOGNITO = "incognito"
        private const val SHARE_ACTION_COPY_REQUEST_CODE = 4101
        private const val SHARE_ACTION_QR_REQUEST_CODE = 4102
        const val EXTRA_INTERNAL_TOKEN = "org.modafox.browser.EXTRA_INTERNAL_TOKEN"
        internal val INTERNAL_LAUNCH_TOKEN: String = java.util.UUID.randomUUID().toString()
        internal fun isTrustedInternalIntent(intent: android.content.Intent?): Boolean =
            intent?.getStringExtra(EXTRA_INTERNAL_TOKEN) == INTERNAL_LAUNCH_TOKEN

        fun createOpenUrlsIntent(
            context: android.content.Context,
            urls: List<String>,
            target: String = OPEN_TARGET_CURRENT,
            fxaAuth: Boolean = false
        ): android.content.Intent = android.content.Intent(context, MainActivity::class.java).apply {
            action = ACTION_OPEN_URLS
            addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_INTERNAL_TOKEN, INTERNAL_LAUNCH_TOKEN)
            putStringArrayListExtra(EXTRA_OPEN_URLS, ArrayList(urls))
            putExtra(EXTRA_OPEN_TARGET, target)
            if (fxaAuth) putExtra(org.modafox.browser.customtab.CustomTabActivity.EXTRA_FXA_AUTH, true)
        }
    }

    data class RefreshLinkSession(
        val downloadId: Int,
        val filename: String,
        val originalUrl: String,
        val originalReferer: String,
        val previousTabIndex: Int,
        val pageUrl: String = ""
    )

    internal data class DeferredTabRestore(
        val allSavedTabs: List<org.modafox.browser.tabs.SavedTab>,
        val groups: List<org.modafox.browser.tabs.TabGroup>,
        val groupsEnabled: Boolean,
        val skipTabId: String?,
        val insertBeforeForeground: Boolean
    )

    internal var refreshLinkSession: RefreshLinkSession? = null
    internal var pendingLockedIncognitoTask: (() -> Unit)? = null
    internal var deferredTabRestore: DeferredTabRestore? = null
    private var initialResumePending = true
    private var fxaWebChannelFeature: mozilla.components.feature.accounts.FxaWebChannelFeature? = null
    private var fxaAuthCompletionPending = false

    internal val uiState = MainUiState()

    override var confirmDialogConfig: org.modafox.browser.ui.listscreen.ConfirmDialogConfig?
        get() = uiState.confirmDialogConfig
        set(value) { uiState.confirmDialogConfig = value }

    override var overlayContent by mutableStateOf<(@Composable () -> Unit)?>(null)

    override val snackbarHostState = SnackbarHostState()

    internal lateinit var webContainer: FrameLayout
    internal lateinit var swipeRefreshView: ModaFoxSwipeRefreshLayout

    internal lateinit var prefs: SharedPreferences
    internal val tabManager = TabManager()
    internal var isDesktopMode: Boolean
        get() = uiState.isDesktopMode
        set(value) { uiState.isDesktopMode = value }
    internal var autoDesktopPendingReload: String? = null
    internal val desktopModeIncognitoOverrides = mutableMapOf<String, Boolean>()

    internal var bottomBarAnimator2: android.animation.ValueAnimator? = null
    internal var hasWebBottomNav: Boolean = false
    internal var nestedScrollActive = false
    internal var canvasTouchActive = false
    internal var swipeGuardBlocked = false
    internal var contentInsetsUpdatePosted = false
    private var swipeGuardInitX = 0f
    private var swipeGuardInitY = 0f

    internal var fullscreenView: View? = null
    internal var fullscreenCallback: org.modafox.browser.browser.webview.CustomViewCallback? = null
    internal var videoPipReceiver: android.content.BroadcastReceiver? = null

    internal var suggestionFetcher: SuggestionFetcher? = null
    internal var suggestionsBgThread: android.os.HandlerThread? = null
    internal var suggestionsBgHandler: android.os.Handler? = null
    internal var lastOnlineSuggestions: List<String> = emptyList()

    private var backPressedOnce = false
    private val backPressHandler = Handler(Looper.getMainLooper())
    private val requestConfigProvider: () -> org.json.JSONObject = { buildRequestConfig() }

    internal var pendingFileChooserCallback: android.webkit.ValueCallback<Array<android.net.Uri>>? = null
    internal var pendingFileChooserParams: org.modafox.browser.browser.webview.FileChooserParams? = null
    internal var filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>? = null
    internal var cameraImageUri: android.net.Uri? = null
    internal var cameraVideoUri: android.net.Uri? = null

    internal data class PendingDownload(
        val url: String,
        val filename: String,
        val userAgent: String,
        val referer: String,
        val cookies: String,
        val pageUrl: String = "",
        val startPaused: Boolean = false
    )

    internal var pendingDownload: PendingDownload? = null
    internal var downloadDialogFolderPickerCallback: ((android.net.Uri) -> Unit)? = null
    internal val webPermissionQueue = ArrayDeque<org.modafox.browser.ui.WebPermissionDialogRequest>()
    internal val saveTabsHandler = android.os.Handler(android.os.Looper.getMainLooper())
    internal val debouncedSaveTabsRunnable = Runnable {
        if (!isFinishing && !isDestroyed) saveTabs()
    }

    internal val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingDownload
        pendingDownload = null
        if (granted && pending != null) {
            ModaFoxDownloadManager.enqueue(this, pending.url, pending.filename, pending.userAgent, pending.referer, pending.cookies, pageUrl = pending.pageUrl, startPaused = pending.startPaused)
            if (pending.startPaused) showDownloadAddedSnackbar(pending.filename)
            else showDownloadStartedSnackbar(pending.filename, org.modafox.browser.settings.downloads.DownloadSettingsKeys.MODE_DEFAULT, null)
        }
    }

    internal var pendingStoragePermissionAction: (() -> Unit)? = null

    internal val storagePermissionActionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingStoragePermissionAction
        pendingStoragePermissionAction = null
        if (granted) action?.invoke()
    }

    internal val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    internal val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val cb = pendingFileChooserCallback
        val params = pendingFileChooserParams
        pendingFileChooserCallback = null
        pendingFileChooserParams = null
        if (cb != null && params != null && !launchFileChooser(cb, params)) cb.onReceiveValue(null)
    }

    internal val voiceSearchLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val forFind = uiState.find.voicePending
        uiState.find.voicePending = false
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)
            matches?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { if (forFind) openFind(it.trim()) else onSearchSubmitted(it) }
        }
    }

    internal val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = if (result.resultCode == android.app.Activity.RESULT_OK) {
            val data = result.data
            when {
                data?.clipData != null -> {
                    val clip = data.clipData!!
                    Array(clip.itemCount) { clip.getItemAt(it).uri }
                }
                data?.data != null -> arrayOf(data.data!!)
                cameraImageUri != null -> arrayOf(cameraImageUri!!)
                else -> null
            }
        } else {
            null
        }
        cameraImageUri?.takeIf { uris?.contains(it) != true }?.let { runQuietly { contentResolver.delete(it, null, null) } }
        filePathCallback?.onReceiveValue(uris)
        filePathCallback = null
        cameraImageUri = null
        cameraVideoUri = null
    }

    internal val downloadDialogFolderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@registerForActivityResult
            downloadDialogFolderPickerCallback?.invoke(uri)
        }
        downloadDialogFolderPickerCallback = null
    }

    override fun pickDownloadFolder(onPicked: (android.net.Uri) -> Unit) {
        downloadDialogFolderPickerCallback = onPicked
        launchDownloadDialogFolderPicker()
    }

    internal var pendingShortcutIconCallback: ((android.graphics.Bitmap?) -> Unit)? = null

    internal val shortcutIconPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val callback = pendingShortcutIconCallback
        pendingShortcutIconCallback = null
        val bitmap = uri?.let { picked ->
            runCatching { contentResolver.openInputStream(picked)?.use { android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()
        }
        callback?.invoke(bitmap)
    }

    internal val videoSubtitlePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importInBrowserLocalSubtitle(uri)
    }

    private var pendingGeckoAndroidPermCallback: ((Boolean) -> Unit)? = null
    private val pendingAndroidPermQueue = ArrayDeque<Pair<Array<String>, (Boolean) -> Unit>>()

    private val geckoAndroidPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cb = pendingGeckoAndroidPermCallback
        pendingGeckoAndroidPermCallback = null
        val isLocationPair = results.keys.contains(Manifest.permission.ACCESS_FINE_LOCATION) &&
            results.keys.contains(Manifest.permission.ACCESS_COARSE_LOCATION) &&
            results.size == 2
        val granted = results.isNotEmpty() && if (isLocationPair) results.values.any { it } else results.values.all { it }
        cb?.invoke(granted)
        drainPendingAndroidPermissions()
    }

    private fun drainPendingAndroidPermissions() {
        while (pendingGeckoAndroidPermCallback == null && pendingAndroidPermQueue.isNotEmpty()) {
            val (permissions, onResult) = pendingAndroidPermQueue.removeFirst()
            if (isFinishing || isDestroyed || permissions.isEmpty()) {
                onResult(false)
                continue
            }
            val missing = permissions.filter {
                ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }.toTypedArray()
            if (missing.isEmpty()) {
                onResult(true)
                continue
            }
            pendingGeckoAndroidPermCallback = onResult
            try {
                geckoAndroidPermissionLauncher.launch(missing)
            } catch (_: Exception) {
                if (pendingGeckoAndroidPermCallback === onResult) pendingGeckoAndroidPermCallback = null
                onResult(false)
            }
        }
    }

    internal fun requestGeckoAndroidPermissions(permissions: Array<String>, onResult: (Boolean) -> Unit) {
        runOnUiThread {
            if (isFinishing || isDestroyed || permissions.isEmpty()) {
                onResult(false)
                return@runOnUiThread
            }
            val missing = permissions.filter {
                ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
            }.toTypedArray()
            if (missing.isEmpty()) {
                onResult(true)
                return@runOnUiThread
            }
            pendingAndroidPermQueue.addLast(missing to onResult)
            drainPendingAndroidPermissions()
        }
    }

    private var pendingWebAuthnResult: org.mozilla.geckoview.GeckoResult<android.content.Intent>? = null

    private val webAuthnLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val pending = pendingWebAuthnResult
        pendingWebAuthnResult = null
        if (pending == null) return@registerForActivityResult
        val data = result.data
        if (result.resultCode == android.app.Activity.RESULT_OK && data != null) {
            pending.complete(data)
        } else {
            pending.completeExceptionally(RuntimeException("WebAuthn cancelled"))
        }
    }

    private val geckoActivityDelegate = org.mozilla.geckoview.GeckoRuntime.ActivityDelegate { pendingIntent ->
        val result = org.mozilla.geckoview.GeckoResult<android.content.Intent>()
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                result.completeExceptionally(IllegalStateException("Activity not available"))
                return@runOnUiThread
            }
            pendingWebAuthnResult?.completeExceptionally(RuntimeException("Replaced by newer request"))
            pendingWebAuthnResult = result
            if (uiState.isFullscreen) exitFullscreen()
            try {
                webAuthnLauncher.launch(
                    androidx.activity.result.IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                )
            } catch (e: Exception) {
                if (pendingWebAuthnResult === result) pendingWebAuthnResult = null
                result.completeExceptionally(e)
            }
        }
        result
    }

    private val closeIncognitoTabsHandler: () -> Unit = { closeAllIncognitoTabs() }

    private val downloadIncognitoSource: () -> Boolean = {
        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) && tabManager.activeTab?.isIncognito == true
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "javascript_enabled" -> applyJavaScript()
            org.modafox.browser.privacy.PrivacyPrefs.COOKIE_POLICY -> applyCookiePolicy()
            org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL, org.modafox.browser.privacy.PrivacyPrefs.FINGERPRINTING_PROTECTION -> applyTrackingProtectionSettings()
            org.modafox.browser.browser.webview.ModaFoxAutofill.PREF_AUTOFILL_ENABLED -> applyAutofillSettings()
            "custom_user_agent" -> applyUserAgent()
            org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF -> updateMediaCaptureEnabledState()
            "show_home_button" -> updateHomeButtonState()
            org.modafox.browser.tabs.TabStripPrefs.PREF_SHOW_TAB_STRIP -> updateTabCount()
            org.modafox.browser.tabs.TabGroupPrefs.PREF_TAB_GROUPS_ENABLED -> applyTabGroupsSetting()
            org.modafox.browser.tabs.TabBarPlacement.PREF_TAB_STRIP_POSITION, org.modafox.browser.tabs.TabBarPlacement.PREF_TAB_GROUP_BAR_POSITION -> updateTabBarPositions()
            "hide_bars_on_scroll" -> {
                if (!prefs.getBoolean("hide_bars_on_scroll", true)) {
                    animateBottomBarTo(0f, animated = false)
                }
            }
            "scroll_hide_mode", "address_bar_position" -> animateBottomBarTo(0f, animated = false)
        }
        if (org.modafox.browser.browser.toolbar.ToolbarCustomizationStore.isLayoutKey(key)) updateToolbarLayout()
        onTranslationPrefChanged(key)
        org.modafox.browser.browser.webview.ModaFoxGecko.pushConfig()
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashHandler.install(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        webContainer = FrameLayout(this)
        swipeRefreshView = ModaFoxSwipeRefreshLayout(this).apply {
            addView(webContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }

        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        tabManager.activeProfileId = org.modafox.browser.profiles.ActiveProfile.id(this)
        if (!prefs.getBoolean("setup_complete", false)) {
            startActivity(android.content.Intent(this, org.modafox.browser.setup.SetupActivity::class.java))
            finish()
            return
        }
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        org.modafox.browser.media.MediaPlaybackController.tabIdResolver = { view -> tabManager.tabs.firstOrNull { it.webView === view }?.id }
        org.modafox.browser.media.MediaPlaybackController.onPlaybackChanged = { onVideoPlaybackChanged() }
        org.modafox.browser.media.MediaPlaybackController.pauseHandler = { view -> pauseVideoTakeover(view) }
        org.modafox.browser.browser.webview.ModaFoxGecko.init(this)
        org.modafox.browser.browser.webview.ModaFoxGecko.setActivityDelegate(geckoActivityDelegate)
        org.modafox.browser.browser.webview.ModaFoxGecko.configProvider = requestConfigProvider
        org.modafox.browser.browser.webview.ModaFoxGecko.pushConfig()
        ModaFoxDownloadManager.incognitoSource = downloadIncognitoSource
        setupExtensions()
        syncWebDarkModeGlobal()
        lifecycleScope.launch(Dispatchers.IO) {
            syncBaseScripts()
            syncGlobalScripts()
        }
        updateMediaCaptureEnabledState()
        updateHomeButtonState()
        uiState.toolbarLayout = org.modafox.browser.browser.toolbar.ToolbarCustomizationStore.read(prefs)
        updateTabBarPositions()
        setupTranslations()
        val launchingShortcut = isTrustedInternalIntent(intent) && intent.hasExtra(EXTRA_SHORTCUT_ID)
        if (launchingShortcut) {
            tabManager.framelessShortcutIds = org.modafox.browser.shortcuts.ShortcutStore.framelessIds(this)
        } else {
            lifecycleScope.launch {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    org.modafox.browser.shortcuts.ShortcutStore.framelessIds(this@MainActivity)
                }
                if (!isFinishing && !isDestroyed) {
                    syncFramelessShortcuts()
                }
            }
        }
        applySystemUiVisibility()

        val startTheme = prefs.getString("app_theme", "system") ?: "system"
        setContent {
            ModaFoxComposeTheme(theme = startTheme) {
                MainScreen(activity = this, state = uiState)
                overlayContent?.invoke()
                val density = LocalDensity.current
                val snackbarBottomOffset = with(density) { maxOf(uiState.contentPaddingBottomPx, uiState.imeInsetPx).toDp() } + 12.dp
                org.modafox.browser.extensions.ExtensionHost(bottomOffset = snackbarBottomOffset)
                ModaFoxSnackbarHost(hostState = snackbarHostState, bottomOffset = snackbarBottomOffset)
            }
        }

        migrateScrollHideMode()
        migrateLegacyTabMenuStyle()
        setupSwipeRefresh()
        applyAddressBarPosition()
        if (savedInstanceState == null && org.modafox.browser.privacy.PrivacyPrefs.closesTabsOnExit(prefs)) discardSavedTabs()
        org.modafox.browser.privacy.IncognitoNotification.closeTabsHandler = closeIncognitoTabsHandler
        if (savedInstanceState == null) org.modafox.browser.profiles.ProfileWiper.purgeTemporary(this, synchronous = true)
        window.decorView.post {
            if (isFinishing || isDestroyed) return@post
            flushDeferredTabRestore()
            android.os.Looper.myQueue().addIdleHandler {
                if (!isFinishing && !isDestroyed) {
                    org.modafox.browser.browser.delegates.KnownPublicTlds.prewarm(this)
                    ModaFoxDownloadManager.init(this)
                    createWebNotificationChannel()
                    org.modafox.browser.shortcuts.ShortcutPinner.migrateLaunchIntents(this)
                }
                false
            }
        }
        val trustedInternal = isTrustedInternalIntent(intent)
        val isOpenUrls = trustedInternal && intent.action == ACTION_OPEN_URLS
        val isOpenUpdate = intent.action == ACTION_OPEN_UPDATE
        val isWebNotifClick = trustedInternal && intent.action == org.modafox.browser.browser.webview.GeckoWebNotifications.ACTION_CLICK
        val isRefreshLinkMode = trustedInternal && intent.getBooleanExtra(EXTRA_REFRESH_LINK_MODE, false)
        val shortcutId = if (trustedInternal) intent.getStringExtra(EXTRA_SHORTCUT_ID) else null
        applyShortcutFrameless(shortcutId)
        if (isOpenUrls) {
            val urls = extractOpenUrls(intent)
            val target = intent.getStringExtra(EXTRA_OPEN_TARGET) ?: OPEN_TARGET_CURRENT
            val fxaAuth = intent.getBooleanExtra(org.modafox.browser.customtab.CustomTabActivity.EXTRA_FXA_AUTH, false)
            setIntent(android.content.Intent())
            val restored = restoreTabs()
            if (urls.isNotEmpty()) {
                if (fxaAuth) {
                    openNewTab(isIncognito = false, url = "about:blank", skipInitialAppPrompt = true)
                    window.decorView.post { attachFxaWebChannelToActiveTab(urls.first()) }
                } else {
                    openUrlsFromLibrary(urls, target)
                }
            } else if (!restored) {
                openNewTab(isIncognito = false, url = getHomepageUrl(false))
            }
        } else if (isOpenUpdate) {
            setIntent(android.content.Intent())
            if (!restoreTabs()) {
                openNewTab(isIncognito = false, url = getHomepageUrl(false))
            }
            window.decorView.post {
                if (!isFinishing && !isDestroyed) {
                    UpdateChecker.openActiveOrReadyUpdate(this)
                }
            }
        } else if (isWebNotifClick) {
            val notifKey = intent.getStringExtra(org.modafox.browser.browser.webview.GeckoWebNotifications.EXTRA_KEY)
            val notifUrl = intent.getStringExtra(org.modafox.browser.browser.webview.GeckoWebNotifications.EXTRA_URL)
            setIntent(android.content.Intent())
            val restored = restoreTabs()
            val dispatched = notifKey != null && org.modafox.browser.browser.webview.GeckoWebNotifications.handleClick(notifKey)
            if (!dispatched && !notifUrl.isNullOrBlank()) {
                openNewTab(isIncognito = false, url = notifUrl)
            } else if (!restored) {
                openNewTab(isIncognito = false, url = getHomepageUrl(false))
            }
        } else if (isRefreshLinkMode) {
            val downloadId = intent.getIntExtra(EXTRA_REFRESH_LINK_DOWNLOAD_ID, -1)
            val filename = intent.getStringExtra(EXTRA_REFRESH_LINK_FILENAME) ?: ""
            val originalUrl = intent.getStringExtra(EXTRA_REFRESH_LINK_ORIGINAL_URL) ?: ""
            val originalReferer = intent.getStringExtra(EXTRA_REFRESH_LINK_ORIGINAL_REFERER) ?: ""
            val pageUrl = intent.getStringExtra(EXTRA_REFRESH_LINK_PAGE_URL) ?: ""
            setIntent(android.content.Intent())
            if (downloadId != -1) {
                restoreTabs()
                refreshLinkSession = RefreshLinkSession(downloadId, filename, originalUrl, originalReferer, tabManager.activeIndex, pageUrl)
                openRefreshLinkTab(refreshLinkStartUrl(pageUrl, originalReferer, originalUrl))
            } else if (!restoreTabs()) {
                openNewTab(isIncognito = false, url = getHomepageUrl(false))
            }
        } else if (shortcutId != null) {
            val fallbackUrl = getUrlFromIntent(intent)
            setIntent(android.content.Intent())
            restoreTabs()
            openOrResumeShortcutTab(shortcutId, fallbackUrl)
        } else {
            val xpiUri = extractXpiUri(intent)
            val localFileReq = if (xpiUri == null) {
                org.modafox.browser.browser.localfile.LocalFileViewer.extractRequest(this, intent, trustedInternal)
            } else null
            if (xpiUri != null) {
                setIntent(android.content.Intent())
                val restored = restoreTabs()
                if (!restored) openNewTab(isIncognito = false, url = getHomepageUrl(false))
                window.decorView.post {
                    if (!isFinishing && !isDestroyed) {
                        org.modafox.browser.extensions.ModaFoxExtensions.installFromFile(this, xpiUri)
                    }
                }
            } else if (localFileReq != null) {
                setIntent(android.content.Intent())
                val restored = restoreTabs(deferAll = true)
                openLocalFile(localFileReq, ensureFallbackTab = !restored)
            } else {
                val searchOrAssist = extractSearchOrAssistIntent(intent)
                val isIncognitoShare = isIncognitoShareIntent(intent)
                val intentUrl = if (searchOrAssist == null) getUrlFromIntent(intent) else null
                setIntent(android.content.Intent())
                when (searchOrAssist) {
                    is SearchOrAssistIntent.Search -> {
                        restoreTabs(deferAll = true)
                        openNewTab(isIncognito = false, url = searchOrAssist.url, skipInitialAppPrompt = true)
                    }
                    SearchOrAssistIntent.Assist -> {
                        restoreTabs(deferAll = true)
                        launchAssistSearch()
                    }
                    SearchOrAssistIntent.IncognitoAssist -> {
                        restoreTabs(deferAll = true)
                        launchIncognitoAssistSearch()
                    }
                    SearchOrAssistIntent.QrScan -> {
                        restoreTabs(deferAll = true)
                        launchQrScannerShortcut()
                    }
                    SearchOrAssistIntent.VoiceSearch -> {
                        restoreTabs(deferAll = true)
                        launchVoiceSearchShortcut()
                    }
                    null -> if (!intentUrl.isNullOrEmpty()) {
                        openIncognitoOrDirectTab(isIncognitoShare, intentUrl)
                        restoreTabs(deferAll = true)
                    } else {
                        val restored = restoreTabs()
                        if (shouldReopenInIncognito()) {
                            openNewTab(isIncognito = true, url = getHomepageUrl(true))
                        } else if (!restored) {
                            openNewTab(isIncognito = false, url = getHomepageUrl(false))
                        }
                    }
                }
            }
        }
        setupBackPressedDispatcher()
    }

    private fun extractXpiUri(intent: android.content.Intent?): android.net.Uri? {
        if (intent?.action != android.content.Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "content" && scheme != "file") return null
        if (org.modafox.browser.browser.localfile.LocalFileViewer.isBlockedExternalUri(this, uri)) return null
        if (intent.type.equals("application/x-xpinstall", ignoreCase = true)) return uri
        val path = uri.lastPathSegment ?: uri.path ?: ""
        if (path.endsWith(".xpi", ignoreCase = true)) return uri
        if (scheme == "content") {
            val name = runCatching {
                contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            if (name?.endsWith(".xpi", ignoreCase = true) == true) return uri
        }
        return null
    }

    private fun refreshLinkStartUrl(pageUrl: String, referer: String, originalUrl: String): String =
        pageUrl.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: referer.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: originalUrl.ifEmpty { getHomepageUrl(false) }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        flushDeferredTabRestore()
        val trustedInternal = isTrustedInternalIntent(intent)
        if (intent.action == ACTION_OPEN_UPDATE) {
            setIntent(android.content.Intent())
            UpdateChecker.openActiveOrReadyUpdate(this)
            return
        }
        if (trustedInternal && intent.action == ACTION_OPEN_URLS) {
            val urls = extractOpenUrls(intent)
            val target = intent.getStringExtra(EXTRA_OPEN_TARGET) ?: OPEN_TARGET_CURRENT
            val fxaAuth = intent.getBooleanExtra(org.modafox.browser.customtab.CustomTabActivity.EXTRA_FXA_AUTH, false)
            setIntent(android.content.Intent())
            if (urls.isNotEmpty()) {
                if (fxaAuth) {
                    openNewTab(isIncognito = false, url = "about:blank", skipInitialAppPrompt = true)
                    window.decorView.post { attachFxaWebChannelToActiveTab(urls.first()) }
                } else {
                    openUrlsFromLibrary(urls, target)
                }
            }
            return
        }
        if (trustedInternal && intent.action == ACTION_SHOW_QR_CODE) {
            val qrUrl = intent.getStringExtra(EXTRA_QR_URL)?.takeIf { it.isNotBlank() }
            val qrTitle = intent.getStringExtra(EXTRA_QR_TITLE).orEmpty()
            setIntent(android.content.Intent())
            if (qrUrl != null) {
                if (uiState.searchOverlayOpen) closeSearchOverlay()
                uiState.qrCodeRequest = org.modafox.browser.browser.qr.QrCodeRequest(qrUrl, qrTitle)
            }
            return
        }
        if (trustedInternal && intent.action == org.modafox.browser.browser.webview.GeckoWebNotifications.ACTION_CLICK) {
            val notifKey = intent.getStringExtra(org.modafox.browser.browser.webview.GeckoWebNotifications.EXTRA_KEY)
            val notifUrl = intent.getStringExtra(org.modafox.browser.browser.webview.GeckoWebNotifications.EXTRA_URL)
            setIntent(android.content.Intent())
            uiState.tabSwitcherOpen = false
            val dispatched = notifKey != null && org.modafox.browser.browser.webview.GeckoWebNotifications.handleClick(notifKey)
            if (!dispatched && !notifUrl.isNullOrBlank()) openNewTab(isIncognito = false, url = notifUrl)
            return
        }
        val mediaTabId = if (trustedInternal) intent.getStringExtra(org.modafox.browser.media.MediaPlaybackService.EXTRA_TAB_ID) else null
        if (mediaTabId != null) {
            setIntent(android.content.Intent())
            uiState.tabSwitcherOpen = false
            focusTabById(mediaTabId)
            return
        }
        syncFramelessShortcuts()
        val isRefreshLinkMode = trustedInternal && intent.getBooleanExtra(EXTRA_REFRESH_LINK_MODE, false)
        val shortcutId = if (trustedInternal) intent.getStringExtra(EXTRA_SHORTCUT_ID) else null
        val wasShortcutFrameless = uiState.isShortcutFrameless
        applyShortcutFrameless(shortcutId)
        if (isRefreshLinkMode) {
            val downloadId = intent.getIntExtra(EXTRA_REFRESH_LINK_DOWNLOAD_ID, -1)
            val filename = intent.getStringExtra(EXTRA_REFRESH_LINK_FILENAME) ?: ""
            val originalUrl = intent.getStringExtra(EXTRA_REFRESH_LINK_ORIGINAL_URL) ?: ""
            val originalReferer = intent.getStringExtra(EXTRA_REFRESH_LINK_ORIGINAL_REFERER) ?: ""
            val pageUrl = intent.getStringExtra(EXTRA_REFRESH_LINK_PAGE_URL) ?: ""
            setIntent(android.content.Intent())
            uiState.tabSwitcherOpen = false
            if (downloadId != -1) {
                refreshLinkSession = RefreshLinkSession(downloadId, filename, originalUrl, originalReferer, tabManager.activeIndex, pageUrl)
                openRefreshLinkTab(refreshLinkStartUrl(pageUrl, originalReferer, originalUrl))
            }
            return
        }
        if (shortcutId != null) {
            val fallbackUrl = getUrlFromIntent(intent)
            setIntent(android.content.Intent())
            uiState.tabSwitcherOpen = false
            openOrResumeShortcutTab(shortcutId, fallbackUrl)
            return
        }
        extractXpiUri(intent)?.let { xpiUri ->
            setIntent(android.content.Intent())
            uiState.tabSwitcherOpen = false
            org.modafox.browser.extensions.ModaFoxExtensions.installFromFile(this, xpiUri)
            return
        }
        org.modafox.browser.browser.localfile.LocalFileViewer.extractRequest(this, intent, trustedInternal)?.let { localFileReq ->
            setIntent(android.content.Intent())
            if (wasShortcutFrameless) exitShortcutFramelessToNormal()
            uiState.tabSwitcherOpen = false
            openLocalFile(localFileReq, ensureFallbackTab = false)
            return
        }
        val searchOrAssist = extractSearchOrAssistIntent(intent)
        val isIncognitoShare = isIncognitoShareIntent(intent)
        val url = if (searchOrAssist == null) getUrlFromIntent(intent) else null
        setIntent(android.content.Intent())
        if (wasShortcutFrameless) {
            exitShortcutFramelessToNormal()
        }
        when (searchOrAssist) {
            is SearchOrAssistIntent.Search -> {
                clearTransientBrowserUi()
                openNewTab(isIncognito = false, url = searchOrAssist.url, skipInitialAppPrompt = true)
            }
            SearchOrAssistIntent.Assist -> launchAssistSearch()
            SearchOrAssistIntent.IncognitoAssist -> launchIncognitoAssistSearch()
            SearchOrAssistIntent.QrScan -> launchQrScannerShortcut()
            SearchOrAssistIntent.VoiceSearch -> launchVoiceSearchShortcut()
            null -> if (!url.isNullOrEmpty()) {
                clearTransientBrowserUi()
                openIncognitoOrDirectTab(isIncognitoShare, url)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        org.modafox.browser.privacy.PrivacyGuard.refreshLockMode(this)
        ModaFoxDownloadManager.resumeTimeoutPaused(this)
        org.modafox.browser.extensions.ModaFoxExtensions.reassertActiveSession()
        if (initialResumePending) {
            initialResumePending = false
        } else {
            lifecycleScope.launch(Dispatchers.IO) {
                addBackgroundPlaybackScript()
                addVideoTakeoverScript()
            }
        }
        syncFramelessShortcuts()
        val storedProfile = org.modafox.browser.profiles.ActiveProfile.id(this)
        if (storedProfile != tabManager.activeProfileId) switchProfile(storedProfile)
        if (org.modafox.browser.privacy.BrowsingDataCleaner.consumeDismissUndoRequest()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            uiState.tabMenuToastDismissTick++
        }
        org.modafox.browser.privacy.BrowsingDataCleaner.consumeCloseTabsRequest()?.let { since ->
            val activeTabId = tabManager.activeTab?.id
            val ids = tabManager.tabs
                .filter {
                    !tabManager.isGhostTab(it) &&
                        org.modafox.browser.privacy.BrowsingDataCleaner.isTabInRange(it.lastActiveAt, it.id == activeTabId, since)
                }
                .map { it.id }
            if (ids.isNotEmpty()) closeTabsSilently(ids)
        }
        if (org.modafox.browser.privacy.BrowsingDataCleaner.consumeDeletedSnackbarPending()) {
            val msg = getString(R.string.delete_data_done)
            if (uiState.tabSwitcherOpen) {
                uiState.tabMenuPendingToastMessage = msg
            } else {
                showModaFoxSnackbar(
                    message = msg,
                    timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS,
                    icon = Icons.Rounded.DeleteSweep
                )
            }
        }
        closeInactiveTabs()
        suspendInactiveTabs()
        tabManager.activeTab?.let { syncActiveTabDesktopModeOnResume(it) }
        updateTabCount()
        if (::swipeRefreshView.isInitialized) updateSwipeRefreshColors(uiState.isIncognito)
        bottomBarAnimator2?.cancel()
        uiState.topBarFraction = 0f
        uiState.bottomBarFraction = 0f
        nestedScrollActive = false
        canvasTouchActive = false
        hasWebBottomNav = false
        swipeRefreshView.isEnabled = true
        updateMainContentInsets()
        uiState.homepageRefresh++
        uiState.profileRevision++
    }

    override fun isImmersiveFullscreen(): Boolean = uiState.isFullscreen || fullscreenView != null

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemUiVisibility()
    }

    private val softBackgroundTrim = Runnable {
        if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
            trimBackgroundTabs(backgroundTrimKeepLive())
        }
    }

    private val deepBackgroundTrim = Runnable {
        trimBackgroundTabs(0)
        hibernateActiveTabIfHidden()
    }

    private fun scheduleBackgroundTrims(includeSoftTrim: Boolean) {
        val main = org.modafox.browser.browser.webview.ModaFoxGecko.main
        main.removeCallbacks(softBackgroundTrim)
        main.removeCallbacks(deepBackgroundTrim)
        if (includeSoftTrim) main.postDelayed(softBackgroundTrim, softBackgroundTrimDelayMs())
        main.postDelayed(deepBackgroundTrim, deepBackgroundTrimDelayMs())
    }

    override fun onStart() {
        super.onStart()
        val main = org.modafox.browser.browser.webview.ModaFoxGecko.main
        main.removeCallbacks(softBackgroundTrim)
        main.removeCallbacks(deepBackgroundTrim)
        org.modafox.browser.browser.webview.ModaFoxGecko.setActivityDelegate(geckoActivityDelegate)
        tabManager.activeTab?.webView?.onResume()
        if (!isFinishing && !BuildConfig.IS_FOSS && !BuildConfig.DEBUG && prefs.getBoolean("setup_complete", false)) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) {
                    UpdateChecker.check(this, silent = true)
                }
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        onVideoUserLeaveHint()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        onVideoPipModeChanged(isInPictureInPictureMode)
    }

    override fun onStop() {
        super.onStop()
        if (isInPictureInPictureMode || uiState.video.inPip) scheduleVideoPipDismissCheck()
        recordBrowsingMode()
        if (isFinishing && org.modafox.browser.privacy.PrivacyPrefs.closesTabsOnExit(prefs)) {
            discardSavedTabsAsync()
        } else {
            saveTabs()
        }
        tabManager.activeTab?.webView?.onBackground()
        if (!isChangingConfigurations && !isInPictureInPictureMode && !uiState.video.inPip) {
            scheduleBackgroundTrims(includeSoftTrim = true)
        }
        if (refreshLinkSession != null) {
            cleanupRefreshLinkTabs()
            refreshLinkSession = null
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= TRIM_MEMORY_MODERATE_LEVEL -> {
                org.modafox.browser.browser.webview.ModaFoxGecko.main.removeCallbacks(softBackgroundTrim)
                org.modafox.browser.browser.webview.ModaFoxGecko.main.removeCallbacks(deepBackgroundTrim)
                trimBackgroundTabs(0)
                hibernateActiveTabIfHidden()
            }
            level >= TRIM_MEMORY_BACKGROUND_LEVEL || level >= TRIM_MEMORY_UI_HIDDEN_LEVEL -> {
                trimBackgroundTabs(backgroundTrimKeepLive())
                scheduleBackgroundTrims(includeSoftTrim = false)
            }
            level == 10 || level == 15 -> trimBackgroundTabs(0)
        }
    }

    override fun onSystemThemeChanged() {
        applyWebDarkModeToAllTabs()
        if (::swipeRefreshView.isInitialized) updateSwipeRefreshColors(uiState.isIncognito)
    }

    override fun onDestroy() {
        fullscreenView = null
        fullscreenCallback = null
        org.modafox.browser.browser.webview.ModaFoxGecko.main.removeCallbacks(softBackgroundTrim)
        org.modafox.browser.browser.webview.ModaFoxGecko.main.removeCallbacks(deepBackgroundTrim)
        if (isFinishing) org.modafox.browser.profiles.ProfileWiper.purgeTemporary(this, synchronous = false)
        releaseVideoPipReceiver()
        fxaWebChannelFeature?.stop()
        fxaWebChannelFeature = null
        teardownExtensions()
        teardownTranslations()
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        org.modafox.browser.browser.webview.ModaFoxGecko.clearActivityDelegate(geckoActivityDelegate)
        cancelScheduledSaveTabs()
        dismissWebPermissionsForTab(exceptTabId = null)
        pendingGeckoAndroidPermCallback?.invoke(false)
        pendingGeckoAndroidPermCallback = null
        while (pendingAndroidPermQueue.isNotEmpty()) {
            pendingAndroidPermQueue.removeFirst().second(false)
        }
        pendingWebAuthnResult?.completeExceptionally(IllegalStateException("Activity destroyed"))
        pendingWebAuthnResult = null
        if (org.modafox.browser.browser.webview.ModaFoxGecko.configProvider === requestConfigProvider) {
            org.modafox.browser.browser.webview.ModaFoxGecko.configProvider = null
        }
        org.modafox.browser.media.MediaPlaybackController.tabIdResolver = null
        org.modafox.browser.media.MediaPlaybackController.onPlaybackChanged = null
        org.modafox.browser.media.MediaPlaybackController.pauseHandler = null
        if (refreshLinkSession != null) {
            cleanupRefreshLinkTabs()
            refreshLinkSession = null
        }
        if (ModaFoxDownloadManager.incognitoSource === downloadIncognitoSource) {
            ModaFoxDownloadManager.incognitoSource = null
        }
        if (org.modafox.browser.privacy.IncognitoNotification.closeTabsHandler === closeIncognitoTabsHandler) {
            org.modafox.browser.privacy.IncognitoNotification.closeTabsHandler = null
        }
        org.modafox.browser.browser.webview.ModaFoxGecko.main.removeCallbacks(softBackgroundTrim)
        org.modafox.browser.browser.webview.ModaFoxGecko.main.removeCallbacks(deepBackgroundTrim)
        tabManager.destroyAll()
        org.modafox.browser.privacy.IncognitoNotification.sync(this, false)
        suggestionFetcher?.cancel()
        suggestionsBgThread?.quitSafely()
        super.onDestroy()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeGuardInitX = ev.x
                swipeGuardInitY = ev.y
                swipeGuardBlocked = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!swipeGuardBlocked) {
                    swipeGuardBlocked = true
                    swipeRefreshView.isEnabled = false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swipeGuardBlocked) {
                    val dx = abs(ev.x - swipeGuardInitX)
                    val dy = abs(ev.y - swipeGuardInitY)
                    if (dx > slop && dx >= dy) {
                        swipeGuardBlocked = true
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swipeGuardBlocked) {
                    swipeGuardBlocked = false
                    updateMainContentInsets()
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (handleKeyboardShortcut(event)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun setupBackPressedDispatcher() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (uiState.isFullscreen || fullscreenView != null) {
                    exitFullscreen()
                    return
                }
                if (uiState.find.open && !uiState.searchOverlayOpen) {
                    if (uiState.find.listOpen) uiState.find.listOpen = false else closeFind()
                    return
                }
                if (uiState.searchOverlayOpen) {
                    closeSearchOverlay()
                    return
                }
                if (uiState.translateBarRequest != null) {
                    uiState.translateBarRequest = null
                    return
                }
                val dt = org.modafox.browser.browser.devtools.DevToolsController.state.value
                if (dt.isOpen && dt.dockMode != org.modafox.browser.browser.devtools.DevToolsDockMode.MINIMIZED) {
                    when {
                        dt.pickerActive -> org.modafox.browser.browser.devtools.DevToolsController.togglePicker(false)
                        dt.dockMode == org.modafox.browser.browser.devtools.DevToolsDockMode.EXPANDED ->
                            org.modafox.browser.browser.devtools.DevToolsController.setDockMode(
                                org.modafox.browser.browser.devtools.DevToolsDockMode.DOCKED
                            )
                        else -> org.modafox.browser.browser.devtools.DevToolsController.close()
                    }
                    return
                }
                val activeTab = tabManager.activeTab
                val wv = activeTab?.webView
                if (wv?.canGoBack() == true) {
                    wv.goBack()
                    return
                }
                if (activeTab != null && closeTabOnBack(activeTab)) {
                    return
                }
                handleExitConfirmation()
            }
        })
    }

    private fun handleExitConfirmation() {
        val mode = prefs.getString("exit_confirmation", "toast") ?: "toast"
        when (mode) {
            "off" -> finish()
            "dialog" -> showExitDialog()
            else -> handleToastExit()
        }
    }

    private fun handleToastExit() {
        if (backPressedOnce) {
            backPressHandler.removeCallbacksAndMessages(null)
            finish()
            return
        }
        backPressedOnce = true
        Toast.makeText(this, getString(R.string.exit_tap_again), Toast.LENGTH_SHORT).show()
        backPressHandler.postDelayed({ backPressedOnce = false }, 2000L)
    }

    private fun showExitDialog() {
        uiState.confirmDialogConfig = org.modafox.browser.ui.listscreen.ConfirmDialogConfig(
            title = getString(R.string.exit_dialog_title),
            message = getString(R.string.exit_dialog_message),
            cancelable = false,
            positiveLabel = getString(R.string.exit_dialog_confirm),
            onPositive = { finish() },
            negativeLabel = getString(R.string.action_cancel)
        )
    }

    fun onTabSelected(index: Int) { captureActiveTabThumbnail(); tabManager.switchTo(index); attachActiveWebView() }
    private fun swipeTargetIndex(direction: Int): Int? {
        val incognitoLocked = org.modafox.browser.privacy.PrivacyGuard.isIncognitoLocked(uiState.hasIncognitoTabs)
        val visibleIndices = tabManager.tabs.indices.filter { idx ->
            val tab = tabManager.tabs[idx]
            !tabManager.isGhostTab(tab) && (!incognitoLocked || !tab.isIncognito)
        }
        val currentPos = visibleIndices.indexOf(tabManager.activeIndex)
        if (currentPos == -1) return null
        return visibleIndices.getOrNull(currentPos - direction)
    }
    fun peekSwipeTab(direction: Int): org.modafox.browser.tabs.BrowserTab? =
        swipeTargetIndex(direction)?.let { tabManager.tabs.getOrNull(it) }
    fun onSwipeTabChange(direction: Int): Boolean {
        val target = swipeTargetIndex(direction) ?: return false
        onTabSelected(target)
        return true
    }
    fun releaseShortcutGroupTabs(ids: List<String>) {
        ids.forEach { id ->
            val index = tabManager.tabs.indexOfFirst { it.id == id }
            val tab = tabManager.tabs.getOrNull(index) ?: return@forEach
            org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(tab.id)
            org.modafox.browser.mediacapture.MediaCaptureStore.removeTab(tab.id)
            org.modafox.browser.ui.FaviconCache.evict(this, tab.url)
            org.modafox.browser.tabs.TabThumbnailCache.evict(this, tab.id)
            tabManager.closeTab(index)
        }
    }

    fun onTabClosed(index: Int, allowEmpty: Boolean = uiState.tabSwitcherOpen) {
        val tab = tabManager.tabs.getOrNull(index)
        tab?.let {
            org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(it.id)
            uiState.megaOffers.remove(it.id)
            org.modafox.browser.mediacapture.MediaCaptureStore.removeTab(it.id)
            if (!it.isIncognito) org.modafox.browser.ui.FaviconCache.evict(this, it.url)
            org.modafox.browser.tabs.TabThumbnailCache.evict(this, it.id)
        }
        val wasActive = index == tabManager.activeIndex
        val closedIncognito = tab?.isIncognito == true
        val closedProfile = tab?.takeIf { !it.isIncognito }?.profileId
        tabManager.closeTab(index)
        if (closedIncognito && tabManager.tabs.none { it.isIncognito }) {
            org.modafox.browser.ui.FaviconCache.clearPrivate()
            org.modafox.browser.ui.SharpFavicon.clearPrivate()
            org.modafox.browser.browser.home.HomeTileIconFetcher.clearPrivate()
            org.modafox.browser.privacy.PrivacyGuard.onIncognitoTabsCleared()
        }
        resetProgressBar()
        if (tabManager.previews().isEmpty()) {
            if (allowEmpty) {
                detachEmptyWebViewState()
            } else {
                openNewTab(false, profileId = org.modafox.browser.profiles.WebProfiles.DEFAULT_ID)
            }
            closedProfile?.let { wipeTemporaryIfUnused(it) }
            return
        }
        val activeTab = tabManager.activeTab
        if (activeTab != null && tabManager.isGhostTab(activeTab)) {
            val idx = tabManager.tabs.indexOfFirst { !tabManager.isGhostTab(it) }
            if (idx != -1) {
                tabManager.switchTo(idx)
                attachActiveWebView()
            } else if (allowEmpty) {
                detachEmptyWebViewState()
            } else {
                openNewTab(false, profileId = org.modafox.browser.profiles.WebProfiles.DEFAULT_ID)
            }
        } else if (wasActive) attachActiveWebView()
        else updateTabCount()
        closedProfile?.let { wipeTemporaryIfUnused(it) }
    }
    fun onNewTab() { openNewTab(false) }
    fun onSwitchProfile(profileId: String) { switchProfile(profileId) }
    fun onNewIncognitoTab() { openNewTab(true) }

    fun onMenuGoBack() { navGoBack() }
    fun onMenuGoForward() { navGoForward() }
    fun onMenuHome() { navGoHome() }
    fun onMenuRefreshOrStop() { navRefreshOrStop() }
    fun onMenuToggleBookmark() { navToggleBookmark() }
    fun onMenuNewTab() { openNewTab(false) }
    fun onMenuIncognito() { openNewTab(true) }
    fun onMenuOpenDesktopModeSettings() {
        startActivity(android.content.Intent(this, org.modafox.browser.settings.desktopmode.DesktopModeActivity::class.java))
    }
    fun onMenuOpenShortcutManager() {
        startActivity(android.content.Intent(this, org.modafox.browser.settings.shortcutmanager.ShortcutManagerActivity::class.java))
    }
    fun onMenuOpenProfiles() {
        startActivity(android.content.Intent(this, org.modafox.browser.profiles.ProfilesActivity::class.java))
    }
    fun onMenuNewProfileTab() {
        if (org.modafox.browser.profiles.ProfileRepository.all(this).isEmpty()) {
            startActivity(android.content.Intent(this, org.modafox.browser.profiles.ProfilesActivity::class.java))
        } else {
            uiState.profilePickerOpen = true
        }
    }
    fun onMenuShare() {
        val tab = tabManager.activeTab ?: return
        val shareUrl = tab.webView.url
        if (shareUrl.isNullOrBlank() || isModaFoxHomeUrl(shareUrl)) return
        val title = tab.title.trim()
        val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, shareUrl)
            if (title.isNotBlank()) putExtra(android.content.Intent.EXTRA_TITLE, title)
        }
        val chooser = android.content.Intent.createChooser(sendIntent, getString(R.string.share_url))
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val piFlags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            val copyIntent = android.content.Intent(this, ShareActionReceiver::class.java).apply {
                action = ShareActionReceiver.ACTION_COPY_LINK
                putExtra(ShareActionReceiver.EXTRA_URL, shareUrl)
            }
            val copyPending = android.app.PendingIntent.getBroadcast(
                this,
                SHARE_ACTION_COPY_REQUEST_CODE,
                copyIntent,
                piFlags
            )
            val copyAction = android.service.chooser.ChooserAction.Builder(
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_share_copy_24),
                getString(R.string.address_bar_copy_link),
                copyPending
            ).build()

            val qrIntent = android.content.Intent(this, MainActivity::class.java).apply {
                action = ACTION_SHOW_QR_CODE
                addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                putExtra(EXTRA_INTERNAL_TOKEN, INTERNAL_LAUNCH_TOKEN)
                putExtra(EXTRA_QR_URL, shareUrl)
                putExtra(EXTRA_QR_TITLE, title)
            }
            val qrPending = android.app.PendingIntent.getActivity(
                this,
                SHARE_ACTION_QR_REQUEST_CODE,
                qrIntent,
                piFlags
            )
            val qrAction = android.service.chooser.ChooserAction.Builder(
                android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_share_qr_24),
                getString(R.string.qr_code_title),
                qrPending
            ).build()

            chooser.putExtra(android.content.Intent.EXTRA_CHOOSER_CUSTOM_ACTIONS, arrayOf(copyAction, qrAction))
        }
        startActivity(chooser)
    }
    fun onMenuQrCode() {
        val tab = tabManager.activeTab ?: return
        val shareUrl = tab.webView.url
        if (shareUrl.isNullOrBlank() || isModaFoxHomeUrl(shareUrl)) return
        if (uiState.searchOverlayOpen) closeSearchOverlay()
        uiState.qrCodeRequest = org.modafox.browser.browser.qr.QrCodeRequest(shareUrl, tab.title.trim())
    }
    fun onMenuOpenInApp() {
        val currentUrl = tabManager.activeTab?.webView?.url?.takeUnless { isModaFoxHomeUrl(it) } ?: return
        val currentUri = runCatching { android.net.Uri.parse(currentUrl) }.getOrNull() ?: return
        val webClient = tabManager.activeTab?.webView?.webViewClient ?: return
        val appMatches = webClient.resolveAppMatches(currentUri, this)
        if (appMatches.size == 1) {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, currentUri)
                .setPackage(appMatches[0].activityInfo.packageName)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runQuietly { startActivity(intent) }
        } else {
            webClient.tryOpenInApp(tabManager.activeTab?.webView ?: return, currentUri, force = true)
        }
    }
    fun onMenuCreateShortcut() {
        val tab = tabManager.activeTab ?: return
        val url = tab.webView.url
        if (url.isNullOrEmpty() || isModaFoxHomeUrl(url)) return
        uiState.createShortcutRequest = org.modafox.browser.browser.dialogs.CreateShortcutRequest(
            pageUrl = url,
            initialName = tab.title.ifBlank { url }
        )
    }
    fun onMenuCreateFavorite() { openCreateFavorite() }
    fun onMenuDownloads() { startActivity(android.content.Intent(this, org.modafox.browser.downloads.DownloadsActivity::class.java)) }
    fun onMenuBookmarks() { startActivity(android.content.Intent(this, org.modafox.browser.bookmarks.BookmarksActivity::class.java)) }
    fun onMenuHistory() { startActivity(android.content.Intent(this, org.modafox.browser.history.HistoryActivity::class.java)) }
    fun onMenuDesktopMode() {
        val activeTab = tabManager.activeTab ?: return
        val wv = activeTab.webView
        val currentWebUrl = wv.url
        if (currentWebUrl.isNullOrEmpty() || isModaFoxHomeUrl(currentWebUrl) ||
            (!currentWebUrl.startsWith("http://") && !currentWebUrl.startsWith("https://"))
        ) return

        val nextEnabled = !activeTab.isDesktopMode
        val savedPreDesktopUrl = activeTab.preDesktopUrl
        val targetUrl = when {
            nextEnabled -> {
                if (savedPreDesktopUrl == null ||
                    !org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentWebUrl)
                ) {
                    activeTab.preDesktopUrl = currentWebUrl
                }
                org.modafox.browser.util.stripMobileSubdomain(currentWebUrl)
            }
            savedPreDesktopUrl != null &&
                org.modafox.browser.util.matchesPreDesktopUrl(savedPreDesktopUrl, currentWebUrl) -> {
                activeTab.preDesktopUrl = null
                savedPreDesktopUrl
            }
            else -> {
                activeTab.preDesktopUrl = null
                currentWebUrl
            }
        }
        val host = runCatching { android.net.Uri.parse(targetUrl).host }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: runCatching { android.net.Uri.parse(currentWebUrl).host }.getOrNull()?.takeIf { it.isNotEmpty() }

        val defaultDesktop = org.modafox.browser.settings.desktopmode.DesktopModeActivity.isAutoLargeScreenEnabled(this, prefs)
        activeTab.desktopModeHost = if (nextEnabled != defaultDesktop) host else null
        autoDesktopPendingReload = null

        if (host != null && isDesktopModeSaveStateEnabled()) {
            val domain = org.modafox.browser.util.registeredDomain(host)
            if (activeTab.isIncognito) {
                desktopModeIncognitoOverrides[domain] = nextEnabled
            } else if (nextEnabled == defaultDesktop) {
                desktopModeIncognitoOverrides.remove(domain)
                org.modafox.browser.settings.sitepermissions.SitePermissionManager.deleteEntryAsync(
                    this, host,
                    org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.TYPE_DESKTOP_MODE
                )
            } else {
                desktopModeIncognitoOverrides.remove(domain)
                val state = if (nextEnabled) {
                    org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_ALLOW
                } else {
                    org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_DENY
                }
                org.modafox.browser.settings.sitepermissions.SitePermissionManager.setStateAsync(
                    this, host,
                    org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.TYPE_DESKTOP_MODE,
                    state
                )
            }
        }

        applyDesktopModeToTab(activeTab, nextEnabled)

        if (targetUrl != currentWebUrl) {
            autoDesktopPendingReload = targetUrl
            wv.webViewClient?.suppressInitialOpenInApp(targetUrl)
            wv.loadUrl(targetUrl, bypassCache = true)
        } else {
            wv.reload(bypassCache = true)
        }
    }
    fun onMenuSettings() { startActivity(android.content.Intent(this, org.modafox.browser.settings.SettingsActivity::class.java)) }
    fun onMenuOpenDownloadSettings() {
        startActivity(android.content.Intent(this, org.modafox.browser.settings.SettingsActivity::class.java)
            .putExtra(org.modafox.browser.settings.SettingsActivity.EXTRA_OPEN_FRAGMENT, "download_settings"))
    }
    fun onMenuExtensionClick(id: String, actionable: Boolean) {
        if (actionable) org.modafox.browser.extensions.ModaFoxExtensions.clickAction(id)
        else org.modafox.browser.extensions.ExtensionsActivity.launch(this, id)
    }
    fun onMenuOpenExtensionSettings(id: String) {
        org.modafox.browser.extensions.ExtensionsActivity.launch(this, id)
    }
    fun onMenuOpenExtensionsSettings() {
        org.modafox.browser.extensions.ExtensionsActivity.launch(this)
    }
    fun onMenuMediaCapture() {
        if (prefs.getBoolean(org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, true)) {
            mountMediaCaptureDialog()
        } else {
            onMenuOpenBrowserSettings()
        }
    }
    fun onMenuOpenBrowserSettings() {
        startActivity(android.content.Intent(this, org.modafox.browser.settings.SettingsActivity::class.java)
            .putExtra(org.modafox.browser.settings.SettingsActivity.EXTRA_OPEN_FRAGMENT, "browser"))
    }
    fun onMenuToggleTabMute() {
        val tab = tabManager.activeTab ?: return
        tab.webView.setAudioMuted(!tab.webView.audioState.muted)
    }
    fun onMenuCookiesControl() {
        openCookiesControl()
    }
    fun onMenuTranslate() {
        openTranslatePage()
    }
    fun onMenuOpenTranslationSettings() {
        openTranslationSettings()
    }

    fun onMenuFindInPage() {
        openFind()
    }

    fun onMenuDevTools(
        initialTab: org.modafox.browser.browser.devtools.DevToolsTab? = null,
        startPicker: Boolean = false
    ) {
        val tab = tabManager.activeTab ?: return
        org.modafox.browser.browser.devtools.DevToolsController.open(
            tabId = tab.id,
            webView = tab.webView,
            pageUrl = tab.webView.url ?: tab.url,
            isIncognito = tab.isIncognito,
            initialTab = initialTab,
            startPicker = startPicker
        )
    }

    fun onMenuReaderMode() {
        val wv = tabManager.activeTab?.webView ?: return
        val pageUrl = wv.url ?: return
        wv.extractReaderContent { raw ->
            if (isFinishing) return@extractReaderContent
            val article = ReaderArticle.parse(pageUrl, raw)
            if (article == null) {
                runOnUiThread { Toast.makeText(this, R.string.reader_mode_unavailable, Toast.LENGTH_SHORT).show() }
                return@extractReaderContent
            }
            val prefs = PreferenceManager.getDefaultSharedPreferences(this)
            val theme = prefs.getString("app_theme", "system") ?: "system"
            val settings = ReaderSettings.load(prefs)
            val html = article.toHtml(this, settings, theme)
            runOnUiThread {
                uiState.contentPreviewRequest = ContentPreviewRequest.forReaderMode(
                    pageUrl = pageUrl,
                    pageTitle = article.title,
                    html = html,
                    initialFragment = settings.fragment(theme)
                )
            }
        }
    }

    inner class NestedScrollBridge(private val webView: org.modafox.browser.browser.webview.ModaFoxWebView) {
        @android.webkit.JavascriptInterface
        fun onNestedScroll(active: Boolean) {
            runOnUiThread {
                if (tabManager.activeTab?.webView === webView) nestedScrollActive = active
            }
        }
    }

    inner class CanvasTouchBridge(private val webView: org.modafox.browser.browser.webview.ModaFoxWebView) {
        @android.webkit.JavascriptInterface
        fun onCanvasTouch(active: Boolean) {
            runOnUiThread {
                if (tabManager.activeTab?.webView === webView) canvasTouchActive = active
            }
        }
    }

    inner class BottomNavBridge(private val webView: org.modafox.browser.browser.webview.ModaFoxWebView) {
        @android.webkit.JavascriptInterface
        fun onBottomNavDetected(detected: Boolean) {
            runOnUiThread {
                if (tabManager.activeTab?.webView === webView && detected && !hasWebBottomNav) {
                    hasWebBottomNav = true
                }
            }
        }
    }

    inner class NotificationBridge(private val webView: org.modafox.browser.browser.webview.ModaFoxWebView) {
        private fun trustedPageHost(): Pair<String, Boolean>? {
            val rawUrl = webView.url ?: return null
            val uri = runCatching { android.net.Uri.parse(rawUrl) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "http" && scheme != "https") return null
            val host = uri.host?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return host to (scheme == "https")
        }

        @android.webkit.JavascriptInterface
        fun getPermissionState(@Suppress("UNUSED_PARAMETER") origin: String): String {
            val tab = tabManager.tabs.find { it.webView == webView }
            if (tab?.isIncognito == true) return "denied"
            val (host, _) = trustedPageHost() ?: return "denied"
            return when (org.modafox.browser.settings.sitepermissions.SitePermissionManager.getState(
                this@MainActivity, host,
                org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.TYPE_NOTIFICATION
            )) {
                org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_ALLOW -> "granted"
                org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_DENY -> "denied"
                else -> "default"
            }
        }

        @android.webkit.JavascriptInterface
        fun requestPermission(callbackId: String, @Suppress("UNUSED_PARAMETER") origin: String) {
            runOnUiThread {
                val tab = tabManager.tabs.find { it.webView == webView }
                val safeIdJson = org.json.JSONObject.quote(callbackId)
                val pageInfo = trustedPageHost()
                if (tab == null || tab.isIncognito || tabManager.activeTab?.webView !== webView || pageInfo == null) {
                    webView.evaluateJavascript("window._ModaFoxResolvePermission($safeIdJson,'denied')", null)
                    return@runOnUiThread
                }
                val (host, isSecure) = pageInfo
                requestNativeWebNotificationPermission(
                    rawOrigin = host,
                    isIncognito = false,
                    isSecure = isSecure,
                    tabId = tab.id
                ) { granted ->
                    webView.evaluateJavascript(
                        "window._ModaFoxResolvePermission($safeIdJson,'${if (granted) "granted" else "denied"}')",
                        null
                    )
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun postNotification(title: String, body: String, tag: String, @Suppress("UNUSED_PARAMETER") origin: String) {
            runOnUiThread {
                val tab = tabManager.tabs.find { it.webView == webView }
                if (tab?.isIncognito == true) return@runOnUiThread
                val (host, _) = trustedPageHost() ?: return@runOnUiThread
                val stored = org.modafox.browser.settings.sitepermissions.SitePermissionManager.getState(
                    this@MainActivity, host,
                    org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.TYPE_NOTIFICATION
                )
                if (stored != org.modafox.browser.settings.sitepermissions.SitePermissionDatabase.STATE_ALLOW) return@runOnUiThread
                postWebNotification(title, body, tag, host)
            }
        }
    }

    inner class BlobDownloadBridge(private val webView: org.modafox.browser.browser.webview.ModaFoxWebView) {
        @android.webkit.JavascriptInterface
        fun receiveBlob(token: String, base64: String, filename: String, mimeType: String) {
            if (!org.modafox.browser.downloads.DownloadBlobStore.consumeToken(token)) return
            org.modafox.browser.browser.webview.ModaFoxGecko.io.execute {
                val blob = org.modafox.browser.downloads.DownloadBlobStore.fromBase64(applicationContext, base64)
                runOnUiThread {
                    if (blob == null) {
                        Toast.makeText(this@MainActivity, R.string.download_response_failed, Toast.LENGTH_SHORT).show()
                    } else if (isFinishing || isDestroyed || tabManager.activeTab?.webView !== webView) {
                        blob.delete()
                    } else {
                        showDownloadDialogForBlob(blob, filename, mimeType)
                    }
                }
            }
        }

        @android.webkit.JavascriptInterface
        fun onError(token: String, error: String) {
            if (!org.modafox.browser.downloads.DownloadBlobStore.consumeToken(token)) return
            runOnUiThread {
                Toast.makeText(this@MainActivity, R.string.download_response_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    internal fun isNetworkMetered(): Boolean {
        val cm = getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        return cm.isActiveNetworkMetered
    }

    private fun migrateScrollHideMode() {
        val rawPosition = prefs.getString("address_bar_position", "top") ?: "top"
        if (rawPosition != "top" && rawPosition != "bottom") {
            prefs.edit().putString("address_bar_position", "top").apply()
        }
        when (prefs.getString("scroll_hide_mode", "off")) {
            "top_only", "bottom_only", "navigation_bar", "both" ->
                prefs.edit().putString("scroll_hide_mode", "search_bar").apply()
        }
    }

    private fun migrateLegacyTabMenuStyle() {
        val editor = prefs.edit()
        var changed = false
        if (prefs.contains("tab_menu_style")) { editor.remove("tab_menu_style"); changed = true }
        if (prefs.contains("menu_style")) { editor.remove("menu_style"); changed = true }
        if (changed) editor.apply()
    }

    fun onImageOpenInNewTab(imageUrl: String) { handleImageOpenInNewTab(imageUrl) }
    fun onImageOpenIncognito(imageUrl: String) { openNewTab(isIncognito = true, url = imageUrl) }
    fun onImageOpenInNormalTab(imageUrl: String) { handleLinkOpenInNormalTab(imageUrl) }
    fun onImageOpenInCurrentTab(imageUrl: String) { dismissContentPreview(); loadUrl(imageUrl) }
    fun onImagePreview(imageUrl: String) { handleImagePreview(imageUrl) }
    fun onImageCopy(imageUrl: String) { handleImageCopy(imageUrl) }
    fun onImageDownload(imageUrl: String, altText: String) { handleImageDownload(imageUrl, altText) }
    fun onImageShare(imageUrl: String) { handleImageShare(imageUrl) }

    fun onLinkOpenInNewTab(url: String) { handleLinkOpenInNewTab(url) }
    fun onLinkOpenIncognito(url: String) { handleLinkOpenIncognito(url) }
    fun onLinkOpenInNormalTab(url: String) { handleLinkOpenInNormalTab(url) }
    fun onLinkOpenNewTabBackground(url: String) { handleLinkOpenNewTabBackground(url) }
    fun onLinkOpenInNewTabInGroup(url: String) { handleLinkOpenInNewTabInGroup(url) }
    fun isIncognitoActive(): Boolean = tabManager.activeTab?.isIncognito == true
    fun isTabGroupsEnabled(): Boolean = org.modafox.browser.tabs.TabGroupPrefs.isEnabled(prefs)
    fun onLinkPreviewPage(url: String) { handleLinkPreviewPage(url) }
    fun onLinkCopyAddress(url: String) { handleLinkCopyAddress(url) }
    fun onLinkCopyText(url: String, text: String) { handleLinkCopyText(text) }
    fun onLinkShare(url: String) { handleLinkShare(url) }

    fun onPreviewOpenInNewTab(url: String) { handleLinkOpenInNewTab(url) }

    fun onPreviewLinkOpenInNewTab(url: String) { dismissContentPreview(); handleLinkOpenInNewTab(url) }
    fun onPreviewLinkOpenIncognito(url: String) { dismissContentPreview(); handleLinkOpenIncognito(url) }
    fun onPreviewLinkOpenInNormalTab(url: String) { dismissContentPreview(); handleLinkOpenInNormalTab(url) }
    fun onPreviewLinkOpenInCurrentTab(url: String) { dismissContentPreview(); loadUrl(url) }
    fun onPreviewLinkCopyAddress(url: String) { handleLinkCopyAddress(url) }
    fun onPreviewLinkCopyText(url: String, text: String) { handleLinkCopyText(text) }
    fun onPreviewLinkShare(url: String) { handleLinkShare(url) }

    private fun dismissContentPreview() {
        uiState.contentPreviewRequest = null
    }

    private sealed class SearchOrAssistIntent {
        data class Search(val url: String) : SearchOrAssistIntent()
        data object Assist : SearchOrAssistIntent()
        data object IncognitoAssist : SearchOrAssistIntent()
        data object QrScan : SearchOrAssistIntent()
        data object VoiceSearch : SearchOrAssistIntent()
    }

    internal fun hasBlockedExternalScheme(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.startsWith("javascript:") || lower.startsWith("data:") ||
            lower.startsWith("file:") || lower.startsWith("content:") ||
            lower.startsWith("about:") || lower.startsWith("vbscript:") ||
            lower.startsWith("moz-extension:")
    }

    private fun resolveExternalSearchOrUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (hasBlockedExternalScheme(trimmed)) getSearchQueryUrl(trimmed) else formatUrl(trimmed)
    }

    private fun extractSearchOrAssistIntent(intent: android.content.Intent?): SearchOrAssistIntent? {
        if (intent == null) return null
        return when (intent.action) {
            android.content.Intent.ACTION_PROCESS_TEXT -> {
                // Always treat external text selection as a read-only search trigger.
                intent.getBooleanExtra(android.content.Intent.EXTRA_PROCESS_TEXT_READONLY, false)
                val query = intent.getCharSequenceExtra(android.content.Intent.EXTRA_PROCESS_TEXT)
                    ?.toString()
                    ?.replace(Regex("\\s*[\\r\\n]+\\s*"), " ")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: return null
                SearchOrAssistIntent.Search(resolveExternalSearchOrUrl(query))
            }
            android.content.Intent.ACTION_WEB_SEARCH,
            android.content.Intent.ACTION_SEARCH -> {
                val query = (intent.getStringExtra(android.app.SearchManager.QUERY) ?: intent.dataString)
                    ?.replace(Regex("\\s*[\\r\\n]+\\s*"), " ")
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                if (query != null) SearchOrAssistIntent.Search(resolveExternalSearchOrUrl(query)) else SearchOrAssistIntent.Assist
            }
            android.content.Intent.ACTION_ASSIST,
            ACTION_SHORTCUT_SEARCH -> SearchOrAssistIntent.Assist
            ACTION_SHORTCUT_INCOGNITO -> SearchOrAssistIntent.IncognitoAssist
            ACTION_SHORTCUT_QR_SCAN -> SearchOrAssistIntent.QrScan
            ACTION_SHORTCUT_VOICE_SEARCH -> SearchOrAssistIntent.VoiceSearch
            else -> null
        }
    }

    internal fun clearTransientBrowserUi() {
        if (uiState.isFullscreen) exitFullscreen()
        if (uiState.find.open) closeFind()
        uiState.tabSwitcherOpen = false
        uiState.contentPreviewRequest = null
        uiState.linkLongPressRequest = null
        uiState.imageLongPressRequest = null
        uiState.siteInfoRequest = null
    }

    private fun ensureEmptyNormalTabForAssist() {
        clearTransientBrowserUi()
        val activeTab = tabManager.activeTab
        val isCurrentEmptyNormal = activeTab != null &&
            !activeTab.isIncognito &&
            !activeTab.isRefreshLinkTab &&
            !tabManager.isGhostTab(activeTab) &&
            (activeTab.url.isBlank() || org.modafox.browser.browser.home.isModaFoxHomeUrl(activeTab.url))
        if (!isCurrentEmptyNormal) {
            openNewTab(isIncognito = false, url = getHomepageUrl(false))
        } else if (activeTab.webView.parent !== webContainer) {
            attachActiveWebView()
        }
    }

    private fun launchAssistSearch() {
        ensureEmptyNormalTabForAssist()
        val isBottom = uiState.addressBarPosition == AddressBarPosition.BOTTOM
        openSearchOverlay(isBottom = isBottom)
    }

    internal fun runAfterIncognitoUnlock(action: () -> Unit) {
        val hasIncognito = tabManager.tabs.any { it.isIncognito }
        if (org.modafox.browser.privacy.PrivacyGuard.isIncognitoLocked(hasIncognito)) {
            pendingLockedIncognitoTask = action
            clearTransientBrowserUi()
            switchToTabMode(true)
        } else {
            action()
        }
    }

    internal fun consumePendingLockedIncognitoTask() {
        val task = pendingLockedIncognitoTask ?: return
        pendingLockedIncognitoTask = null
        task()
    }

    internal fun clearPendingLockedIncognitoTask() {
        pendingLockedIncognitoTask = null
    }

    private fun extractOpenUrls(intent: android.content.Intent): List<String> =
        intent.getStringArrayListExtra(EXTRA_OPEN_URLS)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

    internal fun runBookmarkletOnActiveTab(url: String) {
        val active = tabManager.activeTab ?: return
        if (tabManager.isGhostTab(active)) return
        active.webView.runBookmarklet(url)
    }

    private fun openUrlsFromLibrary(urls: List<String>, target: String) {
        when (target) {
            OPEN_TARGET_INCOGNITO -> {
                val webUrls = urls.filterNot { org.modafox.browser.bookmarks.isBookmarkletUrl(it) }
                if (webUrls.isEmpty()) return
                runAfterIncognitoUnlock {
                    clearTransientBrowserUi()
                    if (uiState.isShortcutFrameless) exitShortcutFramelessToNormal()
                    openNewTab(isIncognito = true, url = webUrls.first(), skipInitialAppPrompt = true)
                    webUrls.drop(1).forEach { nextUrl ->
                        openNewTabInBackground(url = nextUrl, isIncognitoOverride = true, discarded = true)
                    }
                }
            }
            OPEN_TARGET_NEW_TAB -> {
                val webUrls = urls.filterNot { org.modafox.browser.bookmarks.isBookmarkletUrl(it) }
                if (webUrls.isEmpty()) return
                clearTransientBrowserUi()
                if (uiState.isShortcutFrameless) exitShortcutFramelessToNormal()
                openNewTab(isIncognito = false, url = webUrls.first(), skipInitialAppPrompt = true)
                webUrls.drop(1).forEach { nextUrl ->
                    openNewTabInBackground(url = nextUrl, isIncognitoOverride = false, discarded = true)
                }
            }
            else -> {
                clearTransientBrowserUi()
                val firstUrl = urls.first()
                if (org.modafox.browser.bookmarks.isBookmarkletUrl(firstUrl)) {
                    runBookmarkletOnActiveTab(firstUrl)
                    return
                }
                val active = tabManager.activeTab
                if (active != null && !tabManager.isGhostTab(active) && !uiState.isShortcutFrameless) {
                    active.webView.webViewClient?.suppressInitialOpenInApp(firstUrl)
                    loadUrl(firstUrl)
                } else {
                    if (uiState.isShortcutFrameless) exitShortcutFramelessToNormal()
                    openNewTab(isIncognito = false, url = firstUrl, skipInitialAppPrompt = true)
                }
            }
        }
    }

    private fun attachFxaWebChannelToActiveTab(authUrl: String, attempt: Int = 0) {
        if (isFinishing || isDestroyed) return
        val view = tabManager.activeTab?.webView
        if (view == null || !view.session.isOpen) {
            if (attempt < 40) window.decorView.postDelayed({ attachFxaWebChannelToActiveTab(authUrl, attempt + 1) }, 200L)
            return
        }
        runCatching {
            fxaWebChannelFeature?.stop()
            val manager = org.modafox.browser.sync.ModaFoxSync.accountManager(this)
            val runtime = ModaFoxGecko.runtime
            val engineSession = mozilla.components.browser.engine.gecko.GeckoEngineSession(
                runtime = runtime,
                geckoSessionProvider = { view.session },
                openGeckoSession = false
            )
            val engine = mozilla.components.browser.engine.gecko.GeckoEngine(this, runtime = runtime)
            val tabId = java.util.UUID.randomUUID().toString()
            val tab = mozilla.components.browser.state.state.createTab(
                url = view.url ?: "about:blank",
                id = tabId,
                engineSession = engineSession
            )
            val store = mozilla.components.browser.state.store.BrowserStore(
                initialState = mozilla.components.browser.state.state.BrowserState(
                    tabs = listOf(tab),
                    selectedTabId = tabId
                )
            )
            mozilla.components.feature.accounts.FxaWebChannelFeature(
                customTabSessionId = null,
                runtime = engine,
                store = store,
                accountManager = manager,
                serverConfig = org.modafox.browser.sync.ModaFoxSync.serverConfig(),
                fxaCapabilities = setOf(mozilla.components.feature.accounts.FxaCapability.ChooseWhatToSync),
                onCommandExecuted = {
                    if (!fxaAuthCompletionPending) {
                        fxaAuthCompletionPending = true
                        lifecycleScope.launch {
                            repeat(40) {
                                if (manager.authenticatedAccount() != null) {
                                    org.modafox.browser.sync.ModaFoxSync.onAuthenticationCompleted()
                                    fxaWebChannelFeature?.stop()
                                    fxaWebChannelFeature = null
                                    return@launch
                                }
                                kotlinx.coroutines.delay(500L)
                            }
                            fxaAuthCompletionPending = false
                        }
                    }
                }
            ).also {
                fxaWebChannelFeature = it
                it.start()
                view.loadUrl(authUrl)
            }
        }.onFailure {
            Toast.makeText(this, "无法在浏览器标签页中继续 Firefox 账户授权：${it.message ?: it.javaClass.simpleName}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openIncognitoOrDirectTab(isIncognito: Boolean, url: String) {
        if (isIncognito) {
            runAfterIncognitoUnlock {
                openNewTab(isIncognito = true, url = url, skipInitialAppPrompt = true)
            }
        } else {
            openNewTab(isIncognito = false, url = url, skipInitialAppPrompt = true)
        }
    }

    private fun launchIncognitoAssistSearch() {
        runAfterIncognitoUnlock {
            clearTransientBrowserUi()
            openNewTab(isIncognito = true, url = getHomepageUrl(true))
            openSearchOverlay(isBottom = uiState.addressBarPosition == AddressBarPosition.BOTTOM)
        }
    }

    private fun launchQrScannerShortcut() {
        ensureEmptyNormalTabForAssist()
        window.decorView.post {
            if (!isFinishing && !isDestroyed) handleQrScanTap()
        }
    }

    private fun launchVoiceSearchShortcut() {
        ensureEmptyNormalTabForAssist()
        window.decorView.post {
            if (!isFinishing && !isDestroyed) handleVoiceSearchTap()
        }
    }

    private fun isIncognitoShareIntent(intent: android.content.Intent?): Boolean =
        intent?.action == android.content.Intent.ACTION_SEND &&
            intent.component?.className == org.modafox.browser.privacy.IncognitoShareTarget.ALIAS_CLASS_NAME

    private fun getUrlFromIntent(intent: android.content.Intent?): String? {
        if (intent == null) return null
        if (intent.action == android.content.Intent.ACTION_SEND) {
            val raw = intent.getStringExtra(android.content.Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            if (hasBlockedExternalScheme(raw)) return null
            val matcher = android.util.Patterns.WEB_URL.matcher(raw)
            val candidate = if (matcher.find()) {
                matcher.group().takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: raw
            } else raw
            return formatUrl(candidate)
        }
        val uri = intent.data ?: return null
        val scheme = uri.scheme?.lowercase()
        return if (scheme == "http" || scheme == "https") uri.toString() else null
    }
}
