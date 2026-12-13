package org.modafox.browser.settings

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import org.modafox.browser.browser.webview.ModaFoxGecko
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.preference.PreferenceManager
import org.modafox.browser.BuildConfig
import org.modafox.browser.R
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.DEFAULT_SPEED_LIMIT_UNIT
import org.modafox.browser.downloads.DownloadSavedLocations
import org.modafox.browser.downloads.DownloadScheduleMonitor
import org.modafox.browser.history.HistoryActivity
import org.modafox.browser.settings.about.AboutScreen
import org.modafox.browser.settings.browser.BrowserSettingsScreen
import org.modafox.browser.settings.browser.BrowserSettingsUiState
import org.modafox.browser.settings.accessibility.AccessibilityPrefs
import org.modafox.browser.settings.accessibility.AccessibilityScreen
import org.modafox.browser.settings.accessibility.AccessibilityUiState
import org.modafox.browser.settings.desktopmode.DesktopModeActivity
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.settings.downloads.DownloadSettingsScreen
import org.modafox.browser.settings.downloads.DownloadSettingsUiState
import org.modafox.browser.settings.appearance.AppearanceScreen
import org.modafox.browser.settings.appearance.AppearanceUiState
import org.modafox.browser.settings.privacy.PrivacySettingsScreen
import org.modafox.browser.settings.privacy.PrivacySettingsUiState
import org.modafox.browser.settings.site.SiteSettingsScreen
import org.modafox.browser.settings.site.SiteSettingsUiState
import org.modafox.browser.settings.sitepermissions.SitePermissionActivity
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.update.UpdateSettingsScreen
import org.modafox.browser.settings.update.UpdateSettingsUiState
import org.modafox.browser.ui.ModaFoxTimePickerDialog
import org.modafox.browser.ui.DocumentViewer
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.util.LocaleHelper
import kotlinx.coroutines.launch

private const val PREF_CUSTOM_USER_AGENT = "custom_user_agent"
private const val PREF_HTTPS_ONLY = "https_only"
private const val DEFAULT_CUSTOM_USER_AGENT = true
private const val DEFAULT_HTTPS_ONLY = true

private const val PREF_CHECK_UPDATE_ON_LAUNCH = "check_update_on_launch"
private const val PREF_SKIP_UPDATE_ON_METERED = "skip_update_on_metered"
private const val DEFAULT_CHECK_UPDATE_ON_LAUNCH = true
private const val DEFAULT_SKIP_UPDATE_ON_METERED = true

@Composable
private fun OnResume(action: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    val currentAction by rememberUpdatedState(action)
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) currentAction()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
fun AppearancePane(activity: SettingsActivity, onHomepageClick: () -> Unit) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val uiState = remember {
        AppearanceUiState(
            initialTheme = prefs.getString("app_theme", "system") ?: "system",
            initialAccent = prefs.getString("accent_color", "material_you") ?: "material_you",
            initialIntensity = prefs.getString("surface_intensity", "soft_tint") ?: "soft_tint",
            initialScrollHideMode = prefs.getString("scroll_hide_mode", "off") ?: "off",
            initialAddressBarPosition = if (prefs.getString("address_bar_position", "top") == "bottom") "bottom" else "top",
            initialHideStatusBar = prefs.getBoolean("hide_status_bar", false),
            initialHideSystemNavigation = prefs.getBoolean("hide_system_navigation", false),
            initialShowHomeButton = prefs.getBoolean("show_home_button", true),
            initialStripUrlScheme = prefs.getBoolean(org.modafox.browser.util.PREF_STRIP_URL_SCHEME, true)
        )
    }
    var confirmDialog by remember { mutableStateOf<ConfirmDialogConfig?>(null) }

    OnResume {
        uiState.scrollHideMode = prefs.getString("scroll_hide_mode", "off") ?: "off"
        uiState.addressBarPosition = if (prefs.getString("address_bar_position", "top") == "bottom") "bottom" else "top"
        uiState.hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        uiState.hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        uiState.showHomeButton = prefs.getBoolean("show_home_button", true)
        uiState.stripUrlScheme = prefs.getBoolean(org.modafox.browser.util.PREF_STRIP_URL_SCHEME, true)
    }

    fun applyScrollHideMode(mode: String) {
        prefs.edit()
            .putString("scroll_hide_mode", mode)
            .putString("scroll_hide_mode_${uiState.addressBarPosition}", mode)
            .apply()
        uiState.scrollHideMode = mode
    }

    fun selectScrollHideMode(slotKind: String) {
        val position = uiState.addressBarPosition
        val mode = if (slotKind == "navigation_bar" && position == "bottom") "search_bar" else slotKind
        applyScrollHideMode(mode)
        uiState.openDialog = null
    }

    fun selectAddressBarPosition(newPosition: String) {
        val current = uiState.addressBarPosition
        if (newPosition == current) {
            uiState.openDialog = null
            return
        }
        val currentMode = prefs.getString("scroll_hide_mode", "off") ?: "off"
        val savedModeForNew = prefs.getString("scroll_hide_mode_$newPosition", "off") ?: "off"
        val validModeForNew = if (savedModeForNew == "off" || savedModeForNew == "search_bar") savedModeForNew else "off"
        prefs.edit()
            .putString("scroll_hide_mode_$current", currentMode)
            .putString("address_bar_position", newPosition)
            .putString("scroll_hide_mode", validModeForNew)
            .apply()
        uiState.addressBarPosition = newPosition
        uiState.scrollHideMode = validModeForNew
        uiState.openDialog = null

        confirmDialog = ConfirmDialogConfig(
            title = activity.getString(R.string.restart_required_title),
            message = activity.getString(R.string.restart_required_message),
            cancelable = false,
            positiveLabel = activity.getString(R.string.action_later),
            onPositive = { activity.scheduleRestartIfChanged() },
            negativeLabel = activity.getString(R.string.action_cancel),
            onNegative = {
                prefs.edit()
                    .putString("address_bar_position", current)
                    .putString("scroll_hide_mode", currentMode)
                    .apply()
                uiState.addressBarPosition = current
                uiState.scrollHideMode = currentMode
                activity.pendingRestart = false
            },
            neutralLabel = activity.getString(R.string.restart_required_confirm),
            onNeutral = { activity.restartApp() }
        )
    }

    fun onShowHomeButtonRowClicked() {
        val newValue = !uiState.showHomeButton
        prefs.edit().putBoolean("show_home_button", newValue).apply()
        uiState.showHomeButton = newValue
    }

    fun onStripUrlSchemeRowClicked() {
        val newValue = !uiState.stripUrlScheme
        prefs.edit().putBoolean(org.modafox.browser.util.PREF_STRIP_URL_SCHEME, newValue).apply()
        uiState.stripUrlScheme = newValue
    }

    fun onHideStatusBarRowClicked() {
        val newValue = !uiState.hideStatusBar
        confirmDialog = ConfirmDialogConfig(
            title = activity.getString(R.string.restart_required_title),
            message = activity.getString(R.string.restart_required_message),
            cancelable = false,
            positiveLabel = activity.getString(R.string.action_later),
            onPositive = {
                uiState.hideStatusBar = newValue
                activity.pendingHideStatusBar = newValue
                activity.scheduleRestartIfChanged()
            },
            negativeLabel = activity.getString(R.string.action_cancel),
            onNegative = { activity.pendingRestart = false },
            neutralLabel = activity.getString(R.string.restart_required_confirm),
            onNeutral = {
                uiState.hideStatusBar = newValue
                activity.pendingHideStatusBar = newValue
                activity.restartApp()
            }
        )
    }

    fun onHideSystemNavigationRowClicked() {
        val newValue = !uiState.hideSystemNavigation
        confirmDialog = ConfirmDialogConfig(
            title = activity.getString(R.string.restart_required_title),
            message = activity.getString(R.string.restart_required_message),
            cancelable = false,
            positiveLabel = activity.getString(R.string.action_later),
            onPositive = {
                uiState.hideSystemNavigation = newValue
                activity.pendingHideSystemNavigation = newValue
                activity.scheduleRestartIfChanged()
            },
            negativeLabel = activity.getString(R.string.action_cancel),
            onNegative = { activity.pendingRestart = false },
            neutralLabel = activity.getString(R.string.restart_required_confirm),
            onNeutral = {
                uiState.hideSystemNavigation = newValue
                activity.pendingHideSystemNavigation = newValue
                activity.restartApp()
            }
        )
    }

    AppearanceScreen(
        state = uiState,
        onThemeSelected = { newTheme -> uiState.openDialog = null; activity.captureAndRecreate(newTheme) },
        onAccentSelected = { newAccent -> uiState.openDialog = null; activity.captureAndApplyAccentColor(newAccent) },
        onIntensitySelected = { newIntensity -> uiState.openDialog = null; activity.captureAndApplySurfaceIntensity(newIntensity) },
        onAddressBarPositionSelected = ::selectAddressBarPosition,
        onScrollHideModeSelected = ::selectScrollHideMode,
        onHideStatusBarRowClicked = ::onHideStatusBarRowClicked,
        onHideSystemNavigationRowClicked = ::onHideSystemNavigationRowClicked,
        onShowHomeButtonRowClicked = ::onShowHomeButtonRowClicked,
        onStripUrlSchemeRowClicked = ::onStripUrlSchemeRowClicked,
        onCustomizeMenuRowClicked = {
            activity.startActivity(Intent(activity, org.modafox.browser.settings.menucustomization.MenuCustomizationActivity::class.java))
        },
        onCustomizeToolbarRowClicked = {
            activity.startActivity(Intent(activity, org.modafox.browser.settings.toolbarcustomization.ToolbarCustomizationActivity::class.java))
        },
        onHomepageRowClicked = onHomepageClick
    )
    ConfirmDialogHost(confirmDialog, uiState.hideStatusBar, uiState.hideSystemNavigation) { confirmDialog = null }
}

@Composable
fun BrowserSettingsPane(
    activity: SettingsActivity,
    onTranslationsClick: () -> Unit,
    onFindInPageClick: () -> Unit
) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val uiState = remember {
        BrowserSettingsUiState(
            initialDefaultBrowserSummary = defaultBrowserSummaryText(activity),
            initialLanguage = prefs.getString(LocaleHelper.PREF_APP_LANGUAGE, LocaleHelper.LANGUAGE_SYSTEM) ?: LocaleHelper.LANGUAGE_SYSTEM,
            initialJavascriptEnabled = prefs.getBoolean("javascript_enabled", true),
            initialHideStatusBar = prefs.getBoolean("hide_status_bar", false),
            initialHideSystemNavigation = prefs.getBoolean("hide_system_navigation", false),
            initialBackgroundPlayback = org.modafox.browser.media.MediaPlaybackSettings.isBackgroundPlaybackEnabled(activity),
            initialVideoPlayerEnabled = org.modafox.browser.browser.video.VideoPlayerSettings.isEnabled(activity),
            initialMediaCaptureEnabled = prefs.getBoolean(org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, true),
            initialAboutConfigEnabled = prefs.getBoolean("about_config_enabled", false)
        )
    }
    var confirmDialog by remember { mutableStateOf<ConfirmDialogConfig?>(null) }

    val browserRoleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        uiState.defaultBrowserSummary = defaultBrowserSummaryText(activity)
    }

    fun openDefaultBrowserPicker() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val roleManager = activity.getSystemService(RoleManager::class.java)
                if (!roleManager.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    browserRoleLauncher.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_BROWSER))
                    return
                }
            } catch (_: Exception) {}
        }
        activity.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
    }

    OnResume {
        uiState.defaultBrowserSummary = defaultBrowserSummaryText(activity)
        uiState.language = prefs.getString(LocaleHelper.PREF_APP_LANGUAGE, LocaleHelper.LANGUAGE_SYSTEM) ?: LocaleHelper.LANGUAGE_SYSTEM
        uiState.javascriptEnabled = prefs.getBoolean("javascript_enabled", true)
        uiState.hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        uiState.hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        uiState.backgroundPlayback = org.modafox.browser.media.MediaPlaybackSettings.isBackgroundPlaybackEnabled(activity)
        uiState.videoPlayerEnabled = org.modafox.browser.browser.video.VideoPlayerSettings.isEnabled(activity)
        uiState.mediaCaptureEnabled = prefs.getBoolean(org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, true)
        uiState.aboutConfigEnabled = prefs.getBoolean("about_config_enabled", false)
    }

    fun onJavascriptRowClicked() {
        val current = prefs.getBoolean("javascript_enabled", true)
        if (current) {
            confirmDialog = ConfirmDialogConfig(
                title = activity.getString(R.string.js_warning_title),
                message = activity.getString(R.string.js_warning_message),
                positiveLabel = activity.getString(R.string.action_turn_off_anyway),
                onPositive = {
                    prefs.edit().putBoolean("javascript_enabled", false).apply()
                    uiState.javascriptEnabled = false
                },
                negativeLabel = activity.getString(R.string.action_cancel)
            )
        } else {
            prefs.edit().putBoolean("javascript_enabled", true).apply()
            uiState.javascriptEnabled = true
        }
    }

    fun onBackgroundPlaybackRowClicked() {
        val newValue = !uiState.backgroundPlayback
        prefs.edit().putBoolean(org.modafox.browser.media.MediaPlaybackSettings.PREF_BACKGROUND_PLAYBACK, newValue).apply()
        uiState.backgroundPlayback = newValue
    }

    fun onVideoPlayerRowClicked() {
        val newValue = !uiState.videoPlayerEnabled
        prefs.edit().putBoolean(org.modafox.browser.browser.video.VideoPlayerSettings.PREF_ENABLED, newValue).apply()
        uiState.videoPlayerEnabled = newValue
    }

    fun onMediaCaptureRowClicked() {
        val newValue = !uiState.mediaCaptureEnabled
        prefs.edit().putBoolean(org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, newValue).apply()
        uiState.mediaCaptureEnabled = newValue
    }

    fun applyAboutConfig(newValue: Boolean) {
        val previous = !newValue
        prefs.edit().putBoolean("about_config_enabled", newValue).commit()
        uiState.aboutConfigEnabled = newValue
        confirmDialog = ConfirmDialogConfig(
            title = activity.getString(R.string.restart_required_title),
            message = activity.getString(R.string.restart_required_message),
            cancelable = false,
            positiveLabel = activity.getString(R.string.action_later),
            negativeLabel = activity.getString(R.string.action_cancel),
            onNegative = {
                prefs.edit().putBoolean("about_config_enabled", previous).commit()
                uiState.aboutConfigEnabled = previous
            },
            neutralLabel = activity.getString(R.string.restart_required_confirm),
            onNeutral = { activity.restartAppAfterRestore() }
        )
    }

    fun onAboutConfigRowClicked() {
        if (uiState.aboutConfigEnabled) {
            applyAboutConfig(false)
        } else {
            confirmDialog = ConfirmDialogConfig(
                title = activity.getString(R.string.about_config_warning_title),
                message = activity.getString(R.string.about_config_warning_message),
                positiveLabel = activity.getString(R.string.action_enable_anyway),
                onPositive = { applyAboutConfig(true) },
                negativeLabel = activity.getString(R.string.action_cancel)
            )
        }
    }

    BrowserSettingsScreen(
        state = uiState,
        onDefaultBrowserRowClicked = ::openDefaultBrowserPicker,
        onLanguageSelected = { newLanguage -> uiState.languageDialogOpen = false; activity.captureAndApplyLanguage(newLanguage) },
        onJavascriptRowClicked = ::onJavascriptRowClicked,
        onBackgroundPlaybackRowClicked = ::onBackgroundPlaybackRowClicked,
        onVideoPlayerRowClicked = ::onVideoPlayerRowClicked,
        onMediaCaptureRowClicked = ::onMediaCaptureRowClicked,
        onAboutConfigRowClicked = ::onAboutConfigRowClicked,
        onShortcutManagerRowClicked = {
            activity.startActivity(Intent(activity, org.modafox.browser.settings.shortcutmanager.ShortcutManagerActivity::class.java))
        },
        onProfilesRowClicked = {
            activity.startActivity(Intent(activity, org.modafox.browser.profiles.ProfilesActivity::class.java))
        },
        onTranslationsRowClicked = onTranslationsClick,
        onFindInPageRowClicked = onFindInPageClick
    )
    ConfirmDialogHost(confirmDialog, uiState.hideStatusBar, uiState.hideSystemNavigation) { confirmDialog = null }
}

@Composable
fun PrivacySettingsPane(activity: SettingsActivity) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val uiState = remember {
        PrivacySettingsUiState(
            initialEtpLevel = org.modafox.browser.privacy.PrivacyPrefs.etpLevel(prefs),
            initialCookiePolicy = org.modafox.browser.privacy.PrivacyPrefs.cookiePolicy(prefs),
            initialCustomUserAgent = prefs.getBoolean(PREF_CUSTOM_USER_AGENT, DEFAULT_CUSTOM_USER_AGENT),
            initialHttpsOnly = prefs.getBoolean(PREF_HTTPS_ONLY, DEFAULT_HTTPS_ONLY),
            initialDoNotTrack = prefs.getBoolean(PREF_DO_NOT_TRACK, DEFAULT_DO_NOT_TRACK),
            initialStrictCertificates = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.STRICT_CERTIFICATES, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_STRICT_CERTIFICATES),
            initialWebsiteIsolation = prefs.getBoolean(org.modafox.browser.browser.webview.ModaFoxGecko.PREF_WEBSITE_ISOLATION, org.modafox.browser.browser.webview.ModaFoxGecko.DEFAULT_WEBSITE_ISOLATION),
            initialStripTrackingParams = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.STRIP_TRACKING_PARAMS, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_STRIP_TRACKING_PARAMS),
            initialGlobalPrivacyControl = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.GLOBAL_PRIVACY_CONTROL, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_GLOBAL_PRIVACY_CONTROL),
            initialFingerprintingProtection = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.FINGERPRINTING_PROTECTION, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_FINGERPRINTING_PROTECTION),
            initialWebRtcProtection = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.WEBRTC_PROTECTION, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_WEBRTC_PROTECTION),
            initialClearOnExit = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT),
            initialClearHistory = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_HISTORY, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_HISTORY),
            initialClearCookies = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_COOKIES, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_COOKIES),
            initialClearCache = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_CACHE, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_CACHE),
            initialClearTabs = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_TABS, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_CLEAR_ON_EXIT_TABS),
            initialAppLock = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.APP_LOCK, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_APP_LOCK),
            initialAppLockTimeout = prefs.getInt(org.modafox.browser.privacy.PrivacyPrefs.APP_LOCK_TIMEOUT, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_APP_LOCK_TIMEOUT),
            initialScreenshotBlocking = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.SCREENSHOT_BLOCKING, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_SCREENSHOT_BLOCKING),
            initialIncognitoKeyboard = prefs.getBoolean(org.modafox.browser.privacy.PrivacyPrefs.INCOGNITO_KEYBOARD, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_INCOGNITO_KEYBOARD),
            initialClipboardClearSeconds = prefs.getInt(org.modafox.browser.privacy.PrivacyPrefs.CLIPBOARD_CLEAR_SECONDS, org.modafox.browser.privacy.PrivacyPrefs.DEFAULT_CLIPBOARD_CLEAR_SECONDS),
            initialAutofillEnabled = prefs.getBoolean(org.modafox.browser.browser.webview.ModaFoxAutofill.PREF_AUTOFILL_ENABLED, org.modafox.browser.browser.webview.ModaFoxAutofill.DEFAULT_AUTOFILL_ENABLED),
            initialAutofillServiceActive = org.modafox.browser.browser.webview.ModaFoxAutofill.hasService(activity),
            autofillSupported = org.modafox.browser.browser.webview.ModaFoxAutofill.isSupported(activity),
            initialSecureDnsMode = prefs.getString(org.modafox.browser.browser.webview.SecureDns.PREF_MODE, org.modafox.browser.browser.webview.SecureDns.MODE_OFF) ?: org.modafox.browser.browser.webview.SecureDns.MODE_OFF,
            initialSecureDnsProvider = prefs.getString(org.modafox.browser.browser.webview.SecureDns.PREF_PROVIDER, org.modafox.browser.browser.webview.SecureDns.PROVIDER_CLOUDFLARE) ?: org.modafox.browser.browser.webview.SecureDns.PROVIDER_CLOUDFLARE,
            initialSecureDnsCustomUrl = prefs.getString(org.modafox.browser.browser.webview.SecureDns.PREF_CUSTOM_URL, "") ?: "",
            hideStatusBar = prefs.getBoolean("hide_status_bar", false),
            hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        )
    }
    var confirmDialog by remember { mutableStateOf<ConfirmDialogConfig?>(null) }

    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
        uiState.autofillServiceActive = org.modafox.browser.browser.webview.ModaFoxAutofill.hasService(activity)
    }

    fun toggle(prefKey: String, current: Boolean, apply: (Boolean) -> Unit) {
        val newValue = !current
        prefs.edit().putBoolean(prefKey, newValue).apply()
        apply(newValue)
    }

    fun onWebsiteIsolationClick() {
        val previous = uiState.websiteIsolation
        val newValue = !previous
        prefs.edit().putBoolean(org.modafox.browser.browser.webview.ModaFoxGecko.PREF_WEBSITE_ISOLATION, newValue).commit()
        uiState.websiteIsolation = newValue
        confirmDialog = ConfirmDialogConfig(
            title = activity.getString(R.string.restart_required_title),
            message = activity.getString(R.string.restart_required_message),
            cancelable = false,
            positiveLabel = activity.getString(R.string.action_later),
            negativeLabel = activity.getString(R.string.action_cancel),
            onNegative = {
                prefs.edit().putBoolean(org.modafox.browser.browser.webview.ModaFoxGecko.PREF_WEBSITE_ISOLATION, previous).commit()
                uiState.websiteIsolation = previous
            },
            neutralLabel = activity.getString(R.string.restart_required_confirm),
            onNeutral = { activity.restartAppAfterRestore() }
        )
    }

    fun applySecureDnsMode(mode: String) {
        prefs.edit().putString(org.modafox.browser.browser.webview.SecureDns.PREF_MODE, mode).apply()
        uiState.secureDnsMode = mode
        org.modafox.browser.browser.webview.SecureDns.apply(activity)
    }

    fun onSecureDnsModeConfirmed(mode: String) {
        uiState.secureDnsModeDialogOpen = false
        if (mode == org.modafox.browser.browser.webview.SecureDns.MODE_MAX && uiState.secureDnsMode != mode) {
            confirmDialog = ConfirmDialogConfig(
                title = activity.getString(R.string.secure_dns_max_warning_title),
                message = activity.getString(R.string.secure_dns_max_warning_message),
                positiveLabel = activity.getString(R.string.action_enable_anyway),
                onPositive = { applySecureDnsMode(mode) },
                negativeLabel = activity.getString(R.string.action_cancel)
            )
        } else {
            applySecureDnsMode(mode)
        }
    }

    fun onSecureDnsProviderConfirmed(provider: String, customUrl: String) {
        prefs.edit()
            .putString(org.modafox.browser.browser.webview.SecureDns.PREF_PROVIDER, provider)
            .putString(org.modafox.browser.browser.webview.SecureDns.PREF_CUSTOM_URL, customUrl)
            .apply()
        uiState.secureDnsProvider = provider
        uiState.secureDnsCustomUrl = customUrl
        uiState.secureDnsProviderDialogOpen = false
        org.modafox.browser.browser.webview.SecureDns.apply(activity)
    }

    PrivacySettingsScreen(
        state = uiState,
        onEtpLevelConfirmed = { level ->
            prefs.edit().putString(org.modafox.browser.privacy.PrivacyPrefs.ETP_LEVEL, level).apply()
            uiState.etpLevel = level
            uiState.etpDialogOpen = false
        },
        onCookiePolicyConfirmed = { policy ->
            org.modafox.browser.privacy.PrivacyPrefs.setCookiePolicy(prefs, policy)
            uiState.cookiePolicy = policy
            uiState.cookiePolicyDialogOpen = false
        },
        onCustomUserAgentClick = { toggle(PREF_CUSTOM_USER_AGENT, uiState.customUserAgent) { uiState.customUserAgent = it } },
        onHttpsOnlyClick = { toggle(PREF_HTTPS_ONLY, uiState.httpsOnly) { uiState.httpsOnly = it } },
        onDoNotTrackClick = {
            toggle(PREF_DO_NOT_TRACK, uiState.doNotTrack) { uiState.doNotTrack = it }
            org.modafox.browser.privacy.PrivacyPrefs.applyGeckoPrefs(activity)
        },
        onStrictCertificatesClick = { toggle(org.modafox.browser.privacy.PrivacyPrefs.STRICT_CERTIFICATES, uiState.strictCertificates) { uiState.strictCertificates = it } },
        onWebsiteIsolationClick = ::onWebsiteIsolationClick,
        onStripTrackingParamsClick = { toggle(org.modafox.browser.privacy.PrivacyPrefs.STRIP_TRACKING_PARAMS, uiState.stripTrackingParams) { uiState.stripTrackingParams = it } },
        onGlobalPrivacyControlClick = {
            toggle(org.modafox.browser.privacy.PrivacyPrefs.GLOBAL_PRIVACY_CONTROL, uiState.globalPrivacyControl) { uiState.globalPrivacyControl = it }
            org.modafox.browser.privacy.PrivacyPrefs.applyGeckoPrefs(activity)
        },
        onFingerprintingProtectionClick = {
            toggle(org.modafox.browser.privacy.PrivacyPrefs.FINGERPRINTING_PROTECTION, uiState.fingerprintingProtection) { uiState.fingerprintingProtection = it }
            org.modafox.browser.privacy.PrivacyPrefs.applyGeckoPrefs(activity)
        },
        onWebRtcProtectionClick = {
            toggle(org.modafox.browser.privacy.PrivacyPrefs.WEBRTC_PROTECTION, uiState.webRtcProtection) { uiState.webRtcProtection = it }
            org.modafox.browser.privacy.PrivacyPrefs.applyGeckoPrefs(activity)
        },
        onClearOnExitClick = {
            toggle(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT, uiState.clearOnExit) { uiState.clearOnExit = it }
        },
        onClearOnExitConfirmed = { history, cookies, cache, tabs ->
            prefs.edit()
                .putBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_HISTORY, history)
                .putBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_COOKIES, cookies)
                .putBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_CACHE, cache)
                .putBoolean(org.modafox.browser.privacy.PrivacyPrefs.CLEAR_ON_EXIT_TABS, tabs)
                .apply()
            uiState.clearHistory = history
            uiState.clearCookies = cookies
            uiState.clearCache = cache
            uiState.clearTabs = tabs
            uiState.clearOnExitDialogOpen = false
        },
        onAppLockClick = {
            if (!uiState.appLock && !org.modafox.browser.privacy.DeviceAuthGate.isAuthenticationAvailable(activity)) {
                android.widget.Toast.makeText(activity, R.string.app_lock_unavailable, android.widget.Toast.LENGTH_LONG).show()
            } else {
                toggle(org.modafox.browser.privacy.PrivacyPrefs.APP_LOCK, uiState.appLock) { uiState.appLock = it }
            }
        },
        onAppLockTimeoutConfirmed = { seconds ->
            prefs.edit().putInt(org.modafox.browser.privacy.PrivacyPrefs.APP_LOCK_TIMEOUT, seconds).apply()
            uiState.appLockTimeout = seconds
            uiState.appLockTimeoutDialogOpen = false
        },
        onScreenshotBlockingClick = {
            toggle(org.modafox.browser.privacy.PrivacyPrefs.SCREENSHOT_BLOCKING, uiState.screenshotBlocking) { uiState.screenshotBlocking = it }
            org.modafox.browser.privacy.PrivacyGuard.refreshScreenGuard(activity)
        },
        onIncognitoKeyboardClick = { toggle(org.modafox.browser.privacy.PrivacyPrefs.INCOGNITO_KEYBOARD, uiState.incognitoKeyboard) { uiState.incognitoKeyboard = it } },
        onClipboardClearConfirmed = { seconds ->
            prefs.edit().putInt(org.modafox.browser.privacy.PrivacyPrefs.CLIPBOARD_CLEAR_SECONDS, seconds).apply()
            uiState.clipboardClearSeconds = seconds
            uiState.clipboardDialogOpen = false
        },
        onSecureDnsModeConfirmed = ::onSecureDnsModeConfirmed,
        onSecureDnsProviderConfirmed = ::onSecureDnsProviderConfirmed,
        onAutofillClick = { toggle(org.modafox.browser.browser.webview.ModaFoxAutofill.PREF_AUTOFILL_ENABLED, uiState.autofillEnabled) { uiState.autofillEnabled = it } },
        onAutofillServiceClick = {
            if (!org.modafox.browser.browser.webview.ModaFoxAutofill.openServicePicker(activity)) {
                android.widget.Toast.makeText(activity, R.string.autofill_service_open_failed, android.widget.Toast.LENGTH_LONG).show()
            }
        },
        onHistoryClick = { activity.startActivity(Intent(activity, HistoryActivity::class.java)) },
        onDeleteBrowsingDataClick = { activity.startActivity(Intent(activity, org.modafox.browser.privacy.DeleteBrowsingDataActivity::class.java)) }
    )
    ConfirmDialogHost(confirmDialog, uiState.hideStatusBar, uiState.hideSystemNavigation) { confirmDialog = null }
}

@Composable
fun SiteSettingsPane(activity: SettingsActivity) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }

    fun behaviorFor(type: String): String =
        prefs.getString("site_perm_default_$type", SitePermissionActivity.PREF_VALUE_ASK) ?: SitePermissionActivity.PREF_VALUE_ASK

    fun desktopModeSaveState(): String =
        prefs.getString(DesktopModeActivity.PREF_DESKTOP_MODE_SAVE_STATE, DesktopModeActivity.VALUE_SAVE_STATE) ?: DesktopModeActivity.VALUE_SAVE_STATE

    val uiState = remember {
        SiteSettingsUiState(
            initialCameraBehavior = behaviorFor(SitePermissionDatabase.TYPE_CAMERA),
            initialMicBehavior = behaviorFor(SitePermissionDatabase.TYPE_MIC),
            initialLocationBehavior = behaviorFor(SitePermissionDatabase.TYPE_LOCATION),
            initialNotificationsBehavior = behaviorFor(SitePermissionDatabase.TYPE_NOTIFICATION),
            initialClipboardBehavior = behaviorFor(SitePermissionDatabase.TYPE_CLIPBOARD),
            initialDesktopModeSaveState = desktopModeSaveState(),
            initialOpenInAppBehavior = behaviorFor(SitePermissionDatabase.TYPE_OPEN_IN_APP)
        )
    }

    fun openPermission(type: String) {
        activity.startActivity(Intent(activity, SitePermissionActivity::class.java).putExtra(SitePermissionActivity.EXTRA_TYPE, type))
    }

    OnResume {
        uiState.cameraBehavior = behaviorFor(SitePermissionDatabase.TYPE_CAMERA)
        uiState.micBehavior = behaviorFor(SitePermissionDatabase.TYPE_MIC)
        uiState.locationBehavior = behaviorFor(SitePermissionDatabase.TYPE_LOCATION)
        uiState.notificationsBehavior = behaviorFor(SitePermissionDatabase.TYPE_NOTIFICATION)
        uiState.clipboardBehavior = behaviorFor(SitePermissionDatabase.TYPE_CLIPBOARD)
        uiState.desktopModeSaveState = desktopModeSaveState()
        uiState.openInAppBehavior = behaviorFor(SitePermissionDatabase.TYPE_OPEN_IN_APP)
    }

    SiteSettingsScreen(
        state = uiState,
        onCameraClick = { openPermission(SitePermissionDatabase.TYPE_CAMERA) },
        onMicClick = { openPermission(SitePermissionDatabase.TYPE_MIC) },
        onLocationClick = { openPermission(SitePermissionDatabase.TYPE_LOCATION) },
        onNotificationsClick = { openPermission(SitePermissionDatabase.TYPE_NOTIFICATION) },
        onClipboardClick = { openPermission(SitePermissionDatabase.TYPE_CLIPBOARD) },
        onOpenInAppClick = { openPermission(SitePermissionDatabase.TYPE_OPEN_IN_APP) },
        onDesktopModeClick = { activity.startActivity(Intent(activity, DesktopModeActivity::class.java)) }
    )
}

@Composable
fun AccessibilityPane(activity: SettingsActivity) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val uiState = remember {
        AccessibilityUiState(
            initialAutoFontSize = AccessibilityPrefs.autoFontSize(prefs),
            initialFontSizePercent = AccessibilityPrefs.fontSizePercent(prefs),
            initialForceZoom = AccessibilityPrefs.forceZoom(prefs),
            initialColorFilter = AccessibilityPrefs.colorFilter(prefs)
        )
    }
    var showColorFilterDialog by remember { mutableStateOf(false) }

    if (showColorFilterDialog) {
        org.modafox.browser.settings.accessibility.WebsiteColorFilterDialog(
            current = uiState.colorFilter,
            hideStatusBar = prefs.getBoolean("hide_status_bar", false),
            hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false),
            onSelect = { value ->
                showColorFilterDialog = false
                if (value != uiState.colorFilter) {
                    prefs.edit().putString(AccessibilityPrefs.PREF_COLOR_FILTER, value).apply()
                    uiState.colorFilter = value
                    ModaFoxGecko.applyColorFilter(activity)
                }
            },
            onDismiss = { showColorFilterDialog = false }
        )
    }

    AccessibilityScreen(
        state = uiState,
        onAutoFontSizeClick = {
            val newValue = !uiState.autoFontSize
            prefs.edit().putBoolean(AccessibilityPrefs.PREF_AUTO_FONT_SIZE, newValue).apply()
            uiState.autoFontSize = newValue
            ModaFoxGecko.applyFontSize(activity)
        },
        onFontSizeChange = { percent ->
            if (!uiState.autoFontSize) uiState.fontSizePercent = percent
        },
        onFontSizeChangeFinished = {
            if (!uiState.autoFontSize) {
                prefs.edit().putInt(AccessibilityPrefs.PREF_FONT_SIZE_PERCENT, uiState.fontSizePercent).apply()
                ModaFoxGecko.applyFontSize(activity)
            }
        },
        onForceZoomClick = {
            val newValue = !uiState.forceZoom
            prefs.edit().putBoolean(AccessibilityPrefs.PREF_FORCE_ZOOM, newValue).apply()
            uiState.forceZoom = newValue
            ModaFoxGecko.applyForceZoom(activity)
        },
        onColorFilterClick = { showColorFilterDialog = true }
    )
}

@Composable
fun UpdateSettingsPane(activity: SettingsActivity) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val uiState = remember {
        val versionName = runCatching {
            activity.packageManager.getPackageInfo(activity.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
        UpdateSettingsUiState(
            initialCheckOnLaunch = prefs.getBoolean(PREF_CHECK_UPDATE_ON_LAUNCH, DEFAULT_CHECK_UPDATE_ON_LAUNCH),
            initialSkipOnMetered = prefs.getBoolean(PREF_SKIP_UPDATE_ON_METERED, DEFAULT_SKIP_UPDATE_ON_METERED),
            versionName = versionName.ifEmpty { "1.0.0" },
            initialArchLabel = android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "universal",
            initialLastCheckedAt = org.modafox.browser.update.UpdateChecker.lastCheckedAt(activity),
            initialSkippedVersionName = org.modafox.browser.update.UpdateChecker.skippedVersionName(activity)
        )
    }
    androidx.compose.runtime.LaunchedEffect(activity) {
        uiState.archLabel = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            org.modafox.browser.update.UpdateChecker.installedArchLabel(activity)
        }
    }

    fun toggle(prefKey: String, current: Boolean, apply: (Boolean) -> Unit) {
        val newValue = !current
        prefs.edit().putBoolean(prefKey, newValue).apply()
        apply(newValue)
    }

    fun refreshSkipped() {
        uiState.skippedVersionName = org.modafox.browser.update.UpdateChecker.skippedVersionName(activity)
    }

    UpdateSettingsScreen(
        state = uiState,
        onCheckOnLaunchClick = { toggle(PREF_CHECK_UPDATE_ON_LAUNCH, uiState.checkOnLaunch) { uiState.checkOnLaunch = it } },
        onSkipOnMeteredClick = {
            if (uiState.checkOnLaunch) toggle(PREF_SKIP_UPDATE_ON_METERED, uiState.skipOnMetered) { uiState.skipOnMetered = it }
        },
        onCheckForUpdatesClick = {
            if (uiState.isChecking) return@UpdateSettingsScreen
            uiState.isChecking = true
            org.modafox.browser.update.UpdateChecker.check(
                activity = activity,
                silent = false,
                inline = true,
                onOutcome = { outcome -> uiState.checkOutcome = outcome },
                onSkipped = { refreshSkipped() },
                onFinished = {
                    uiState.isChecking = false
                    uiState.lastCheckedAt = org.modafox.browser.update.UpdateChecker.lastCheckedAt(activity)
                    refreshSkipped()
                }
            )
        },
        onOpenAvailableUpdate = { available ->
            org.modafox.browser.update.UpdateChecker.showAvailable(
                activity = activity,
                available = available,
                onSkipped = { refreshSkipped() }
            )
        },
        onResetSkippedClick = {
            org.modafox.browser.update.UpdateChecker.clearSkippedVersion(activity)
            uiState.skippedVersionName = null
        },
        onViewChangelogClick = {
            DocumentViewer.show(activity, activity.getString(R.string.document_viewer_changelog_title), DocumentViewer.CHANGELOG_URL)
        }
    )
}

private fun defaultBrowserSummaryText(context: Context): String {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://"))
    val resolveInfo = context.packageManager.resolveActivity(intent, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
    return resolveInfo?.loadLabel(context.packageManager)?.toString() ?: context.getString(R.string.default_browser_none)
}

@Composable
fun AboutPane(activity: SettingsActivity, onUpdatesClick: () -> Unit = {}) {
    var buildInfo by remember { mutableStateOf(aboutBuildInfo(activity)) }
    androidx.compose.runtime.LaunchedEffect(activity) {
        val detectedArch = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            org.modafox.browser.update.UpdateChecker.installedArchLabel(activity)
        }
        if (detectedArch != buildInfo.arch) {
            buildInfo = buildInfo.copy(arch = detectedArch)
        }
    }
    AboutScreen(
        buildInfo = buildInfo,
        showUpdatesAction = !BuildConfig.IS_FOSS,
        onCopyDiagnostics = {
            val text = activity.getString(
                R.string.about_diagnostics_template,
                buildInfo.versionName,
                buildInfo.versionCode,
                buildInfo.geckoVersion,
                buildInfo.arch,
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                "${Build.MANUFACTURER} ${Build.MODEL}".trim()
            )
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(activity.getString(R.string.app_name), text))
        },
        onUpdatesClick = onUpdatesClick,
        onChangelogClick = {
            DocumentViewer.show(activity, activity.getString(R.string.document_viewer_changelog_title), DocumentViewer.CHANGELOG_URL)
        },
        onLinkClick = { url -> aboutOpenLink(activity, url) },
        onLicenseClick = {
            DocumentViewer.show(activity, activity.getString(R.string.about_section_license), DocumentViewer.LICENSE_URL)
        },
        onPrivacyPolicyClick = {
            DocumentViewer.show(activity, activity.getString(R.string.document_viewer_privacy_policy_title), DocumentViewer.PRIVACY_POLICY_URL)
        },
        onTermsClick = {
            DocumentViewer.show(activity, activity.getString(R.string.document_viewer_terms_title), DocumentViewer.TERMS_URL)
        }
    )
}

private fun aboutBuildInfo(context: Context): org.modafox.browser.settings.about.AboutBuildInfo {
    val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    val versionCode = PackageInfoCompat.getLongVersionCode(packageInfo)
    val arch = Build.SUPPORTED_ABIS.firstOrNull() ?: "universal"
    return org.modafox.browser.settings.about.AboutBuildInfo(
        versionName = packageInfo.versionName.orEmpty().ifEmpty { "1.0.0" },
        versionCode = versionCode,
        geckoVersion = ModaFoxGecko.geckoVersion,
        arch = arch
    )
}

private fun aboutOpenLink(context: Context, url: String) {
    val intent = if (url.startsWith("mailto:")) {
        Intent(Intent.ACTION_SENDTO, Uri.parse(url)).apply { putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.app_name)) }
    } else {
        Intent(Intent.ACTION_VIEW, Uri.parse(url))
    }
    runCatching { context.startActivity(intent) }
}

private fun showGrantAllFilesAccessRow(): Boolean =
    !BuildConfig.IS_FOSS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

private fun isAllFilesAccessGranted(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

private fun isIgnoringBatteryOptimizations(context: Context): Boolean {
    val pm = context.getSystemService(PowerManager::class.java)
    return pm.isIgnoringBatteryOptimizations(context.packageName)
}

@Composable
fun DownloadEnginePane(activity: SettingsActivity) {
    DownloadSettingsPane(activity = activity, onEngineClick = {}, showEngineOnly = true)
}

@Composable
fun DownloadSettingsPane(
    activity: SettingsActivity,
    onEngineClick: () -> Unit = {},
    showEngineOnly: Boolean = false
) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val uiState = remember {
        DownloadSettingsUiState(
            initialLocationMode = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT,
            initialCustomUri = prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) },
            initialSavedLocations = DownloadSavedLocations.list(activity),
            initialCategorizeDownloads = prefs.getBoolean(DownloadSettingsKeys.PREF_CATEGORIZE_DOWNLOADS, DownloadSettingsKeys.DEFAULT_CATEGORIZE_DOWNLOADS),
            initialDuplicateHandling = prefs.getString(DownloadSettingsKeys.PREF_DUPLICATE_HANDLING, DownloadSettingsKeys.DEFAULT_DUPLICATE_HANDLING) ?: DownloadSettingsKeys.DEFAULT_DUPLICATE_HANDLING,
            initialUnmeteredOnly = prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY),
            initialScheduleEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_SCHEDULE_ENABLED, DownloadSettingsKeys.DEFAULT_SCHEDULE_ENABLED),
            initialScheduleStartMinutes = prefs.getInt(DownloadSettingsKeys.PREF_SCHEDULE_START_MINUTES, DownloadSettingsKeys.DEFAULT_SCHEDULE_START_MINUTES),
            initialScheduleEndMinutes = prefs.getInt(DownloadSettingsKeys.PREF_SCHEDULE_END_MINUTES, DownloadSettingsKeys.DEFAULT_SCHEDULE_END_MINUTES),
            initialConcurrentDownloads = prefs.getInt(DownloadSettingsKeys.PREF_CONCURRENT_DOWNLOADS, DownloadSettingsKeys.DEFAULT_CONCURRENT_DOWNLOADS),
            initialSpeedLimitAmount = prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT),
            initialSpeedLimitUnit = prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, DEFAULT_SPEED_LIMIT_UNIT) ?: DEFAULT_SPEED_LIMIT_UNIT,
            initialTotalSpeedLimitAmount = prefs.getInt(DownloadSettingsKeys.PREF_TOTAL_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_TOTAL_SPEED_LIMIT_AMOUNT),
            initialTotalSpeedLimitUnit = prefs.getString(DownloadSettingsKeys.PREF_TOTAL_SPEED_LIMIT_UNIT, DEFAULT_SPEED_LIMIT_UNIT) ?: DEFAULT_SPEED_LIMIT_UNIT,
            initialRetryEnabled = prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED),
            initialIgnoringBatteryOptimizations = isIgnoringBatteryOptimizations(activity),
            initialShowGrantAllFilesAccessRow = showGrantAllFilesAccessRow(),
            initialAllFilesAccessGranted = isAllFilesAccessGranted(),
            initialHistoryIncognito = prefs.getBoolean(DownloadSettingsKeys.PREF_HISTORY_INCOGNITO, DownloadSettingsKeys.DEFAULT_HISTORY_INCOGNITO),
            initialKeepScreenOn = prefs.getBoolean(DownloadSettingsKeys.PREF_KEEP_SCREEN_ON, DownloadSettingsKeys.DEFAULT_KEEP_SCREEN_ON),
            initialQuickDownload = prefs.getBoolean(DownloadSettingsKeys.PREF_QUICK_DOWNLOAD, DownloadSettingsKeys.DEFAULT_QUICK_DOWNLOAD),
            initialQuickDownloadImages = prefs.getBoolean(DownloadSettingsKeys.PREF_QUICK_DOWNLOAD_IMAGES, DownloadSettingsKeys.DEFAULT_QUICK_DOWNLOAD_IMAGES),
            initialDetectMegaLinks = prefs.getBoolean(DownloadSettingsKeys.PREF_DETECT_MEGA_LINKS, DownloadSettingsKeys.DEFAULT_DETECT_MEGA_LINKS),
            initialHideStatusBar = prefs.getBoolean("hide_status_bar", false),
            initialHideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
        )
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            runCatching {
                activity.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            DownloadSavedLocations.setDefault(activity, uri)
            prefs.edit().putString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_CUSTOM).apply()
            uiState.locationMode = DownloadSettingsKeys.MODE_CUSTOM
            uiState.customUri = uri
            uiState.savedLocations = DownloadSavedLocations.list(activity)
            uiState.openDialog = null
        }
    }

    fun openFolderPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
        folderPickerLauncher.launch(intent)
    }

    OnResume {

        uiState.ignoringBatteryOptimizations = isIgnoringBatteryOptimizations(activity)
        if (uiState.showGrantAllFilesAccessRow) {
            uiState.allFilesAccessGranted = isAllFilesAccessGranted()
        }
        uiState.hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        uiState.hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)
    }

    var timePickerTarget by remember { mutableStateOf<Boolean?>(null) }

    timePickerTarget?.let { isStart ->
        val initialMinutes = if (isStart) uiState.scheduleStartMinutes else uiState.scheduleEndMinutes
        ModaFoxTimePickerDialog(
            title = stringResource(R.string.download_schedule_picker_title),
            initialHour = initialMinutes / 60,
            initialMinute = initialMinutes % 60,
            hideStatusBar = uiState.hideStatusBar,
            hideSystemNavigation = uiState.hideSystemNavigation,
            onDismiss = { timePickerTarget = null }
        ) { hour, minute ->
            val minutes = hour * 60 + minute
            if (isStart) {
                prefs.edit().putInt(DownloadSettingsKeys.PREF_SCHEDULE_START_MINUTES, minutes).apply()
                uiState.scheduleStartMinutes = minutes
            } else {
                prefs.edit().putInt(DownloadSettingsKeys.PREF_SCHEDULE_END_MINUTES, minutes).apply()
                uiState.scheduleEndMinutes = minutes
            }
            DownloadScheduleMonitor.onScheduleChanged(activity)
        }
    }

    DownloadSettingsScreen(
        state = uiState,
        onLocationModeSelected = { newMode ->
            prefs.edit().putString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, newMode).apply()
            uiState.locationMode = newMode
            uiState.openDialog = null
        },
        onFolderRowClick = { openFolderPicker() },
        onSavedLocationSelected = { uri ->
            prefs.edit().putString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_CUSTOM).apply()
            DownloadSavedLocations.setDefault(activity, uri)
            uiState.locationMode = DownloadSettingsKeys.MODE_CUSTOM
            uiState.customUri = uri
            uiState.openDialog = null
        },
        onSavedLocationRemoved = { uri ->
            uiState.customUri = DownloadSavedLocations.remove(activity, uri)
            uiState.savedLocations = DownloadSavedLocations.list(activity)
            if (uiState.savedLocations.isEmpty() || uiState.customUri == null) {
                prefs.edit().putString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT).apply()
                uiState.locationMode = DownloadSettingsKeys.MODE_DEFAULT
            }
        },
        onCategorizeDownloadsClick = {
            val newValue = !uiState.categorizeDownloads
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_CATEGORIZE_DOWNLOADS, newValue).apply()
            uiState.categorizeDownloads = newValue
        },
        onDuplicateHandlingSelected = { value ->
            prefs.edit().putString(DownloadSettingsKeys.PREF_DUPLICATE_HANDLING, value).apply()
            uiState.duplicateHandling = value
            uiState.openDialog = null
        },
        showEngineOnly = showEngineOnly,
        onEngineClick = onEngineClick,
        onUnmeteredOnlyClick = {
            val newValue = !uiState.unmeteredOnly
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, newValue).apply()
            uiState.unmeteredOnly = newValue
            ModaFoxDownloadManager.onUnmeteredOnlyChanged(activity, newValue)
        },
        onScheduleEnabledClick = {
            val newValue = !uiState.scheduleEnabled
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_SCHEDULE_ENABLED, newValue).apply()
            uiState.scheduleEnabled = newValue
            DownloadScheduleMonitor.onScheduleChanged(activity)
        },
        onScheduleStartClick = { timePickerTarget = true },
        onScheduleEndClick = { timePickerTarget = false },
        onConcurrentDownloadsChange = { value ->
            if (value != uiState.concurrentDownloads) {
                prefs.edit().putInt(DownloadSettingsKeys.PREF_CONCURRENT_DOWNLOADS, value).apply()
                uiState.concurrentDownloads = value
                ModaFoxDownloadManager.applyConcurrentLimit(activity)
            }
        },
        onTotalSpeedLimitConfirm = { amount, unit ->
            prefs.edit().putInt(DownloadSettingsKeys.PREF_TOTAL_SPEED_LIMIT_AMOUNT, amount).putString(DownloadSettingsKeys.PREF_TOTAL_SPEED_LIMIT_UNIT, unit).apply()
            uiState.totalSpeedLimitAmount = amount
            uiState.totalSpeedLimitUnit = unit
            uiState.openDialog = null
        },
        onSpeedLimitConfirm = { amount, unit ->
            prefs.edit().putInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, amount).putString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, unit).apply()
            uiState.speedLimitAmount = amount
            uiState.speedLimitUnit = unit
            uiState.openDialog = null
        },
        onRetryEnabledClick = {
            val newValue = !uiState.retryEnabled
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, newValue).apply()
            uiState.retryEnabled = newValue
        },
        onIgnoreBatteryOptClick = {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${activity.packageName}")
            }
            activity.startActivity(intent)
        },
        onGrantAllFilesAccessClick = {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = Uri.parse("package:${activity.packageName}")
            }
            activity.startActivity(intent)
        },
        onHistoryIncognitoClick = {
            val newValue = !uiState.historyIncognito
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_HISTORY_INCOGNITO, newValue).apply()
            uiState.historyIncognito = newValue
        },
        onKeepScreenOnClick = {
            val newValue = !uiState.keepScreenOn
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_KEEP_SCREEN_ON, newValue).apply()
            uiState.keepScreenOn = newValue
        },
        onQuickDownloadClick = {
            val newValue = !uiState.quickDownload
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_QUICK_DOWNLOAD, newValue).apply()
            uiState.quickDownload = newValue
        },
        onQuickDownloadImagesClick = {
            val newValue = !uiState.quickDownloadImages
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_QUICK_DOWNLOAD_IMAGES, newValue).apply()
            uiState.quickDownloadImages = newValue
        },
        onDetectMegaLinksClick = {
            val newValue = !uiState.detectMegaLinks
            prefs.edit().putBoolean(DownloadSettingsKeys.PREF_DETECT_MEGA_LINKS, newValue).apply()
            uiState.detectMegaLinks = newValue
        }
    )
}
