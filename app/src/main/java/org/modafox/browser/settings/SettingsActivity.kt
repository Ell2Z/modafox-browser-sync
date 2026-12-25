package org.modafox.browser.settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.AnimatedPane
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneAdaptedValue
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth
import androidx.compose.material3.adaptive.navigation.BackNavigationBehavior
import androidx.compose.material3.adaptive.navigation.NavigableListDetailPaneScaffold
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import org.modafox.browser.BuildConfig
import org.modafox.browser.R
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.settings.common.LocalSettingsSearchTarget
import org.modafox.browser.settings.common.SettingsSearchTarget
import org.modafox.browser.settings.main.MainSettingsEntry
import org.modafox.browser.settings.main.MainSettingsScreen
import org.modafox.browser.settings.search.SettingsSearchResults
import org.modafox.browser.settings.search.SettingsSearchToolbar
import org.modafox.browser.ui.ModaFoxSnackbarHost
import org.modafox.browser.ui.OverlayHostActivity
import org.modafox.browser.ui.SnackbarHostActivity
import org.modafox.browser.ui.UNDO_SNACKBAR_TIMEOUT_MS
import org.modafox.browser.ui.showModaFoxSnackbar
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.ui.theme.LocalModaFoxColors

internal const val DEST_APPEARANCE = "appearance"
internal const val DEST_BROWSER = "browser"
internal const val DEST_SEARCH = "search"
internal const val DEST_TABS_NAV = "tabs_nav"
internal const val DEST_PRIVACY = "privacy"
internal const val DEST_SITE_SETTINGS = "site_settings"
internal const val DEST_ACCESSIBILITY = "accessibility"
internal const val DEST_DOWNLOADS = "downloads"
internal const val DEST_DOWNLOAD_ENGINE = "download_engine"
internal const val DEST_EXTENSIONS = "extensions"
internal const val DEST_BACKUP = "backup"
internal const val DEST_TRANSLATIONS = "translations"
internal const val DEST_FIND_IN_PAGE = "find_in_page"
internal const val DEST_HOMEPAGE = "homepage"
internal const val DEST_SUGGESTIONS = "suggestions"
internal const val DEST_SEARCH_SHORTCUTS = "search_shortcuts"
internal const val DEST_ABOUT = "about"

class SettingsActivity : ModaFoxActivity(), OverlayHostActivity, SnackbarHostActivity {

    override val snackbarHostState = SnackbarHostState()
    override var overlayContent by mutableStateOf<(@Composable () -> Unit)?>(null)

    var pendingRestart = false

    var pendingHideStatusBar: Boolean? = null
    var pendingHideSystemNavigation: Boolean? = null

    private var hideStatusBarAtLaunch = false
    private var hideSystemNavigationAtLaunch = false
    private var addressBarPositionAtLaunch = "top"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        hideStatusBarAtLaunch = prefs.getBoolean("hide_status_bar", false)
        hideSystemNavigationAtLaunch = prefs.getBoolean("hide_system_navigation", false)
        addressBarPositionAtLaunch = if (prefs.getString("address_bar_position", "top") == "bottom") "bottom" else "top"
        val theme = prefs.getString("app_theme", "system") ?: "system"

        val initialDestination = when (intent.getStringExtra(EXTRA_OPEN_FRAGMENT)) {
            "browser" -> DEST_BROWSER
            "privacy" -> DEST_PRIVACY
            "download_settings" -> DEST_DOWNLOADS
            "site_settings" -> DEST_SITE_SETTINGS
            "translations" -> DEST_TRANSLATIONS
            else -> null
        }

        setContent {
            ModaFoxComposeTheme(theme = theme) {
                SettingsNavHost(activity = this, initialDestination = initialDestination)
                overlayContent?.invoke()
                org.modafox.browser.extensions.ExtensionHost()
                ModaFoxSnackbarHost(hostState = snackbarHostState)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (org.modafox.browser.privacy.BrowsingDataCleaner.consumeDeletedSnackbarPending()) {
            showModaFoxSnackbar(
                message = getString(R.string.delete_data_done),
                timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS,
                icon = Icons.Rounded.DeleteSweep
            )
        }
    }

    fun scheduleRestartIfChanged() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val effectiveHideStatusBar = pendingHideStatusBar ?: prefs.getBoolean("hide_status_bar", false)
        val effectiveHideSystemNavigation = pendingHideSystemNavigation ?: prefs.getBoolean("hide_system_navigation", false)
        val statusBarChanged = effectiveHideStatusBar != hideStatusBarAtLaunch
        val navigationChanged = effectiveHideSystemNavigation != hideSystemNavigationAtLaunch
        val positionChanged = (if (prefs.getString("address_bar_position", "top") == "bottom") "bottom" else "top") != addressBarPositionAtLaunch
        pendingRestart = statusBarChanged || navigationChanged || positionChanged
    }

    fun restartApp() {
        pendingRestart = false
        val editor = PreferenceManager.getDefaultSharedPreferences(this).edit()
        var shouldCommit = false
        pendingHideStatusBar?.let { pending ->
            editor.putBoolean("hide_status_bar", pending)
            pendingHideStatusBar = null
            shouldCommit = true
        }
        pendingHideSystemNavigation?.let { pending ->
            editor.putBoolean("hide_system_navigation", pending)
            pendingHideSystemNavigation = null
            shouldCommit = true
        }
        if (shouldCommit) editor.apply()
        val restartIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        restartIntent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(restartIntent)
    }

    override fun onStop() {
        super.onStop()
        if (pendingRestart) restartApp()
    }

    fun restartAppAfterRestore() {
        val restartIntent = packageManager.getLaunchIntentForPackage(packageName)
        restartIntent?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (restartIntent != null) startActivity(restartIntent)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    companion object {
        const val EXTRA_OPEN_FRAGMENT = "extra_open_fragment"
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun SettingsNavHost(activity: SettingsActivity, initialDestination: String?) {
    val initialHistory = remember(initialDestination) {
        if (initialDestination != null) {
            listOf(ThreePaneScaffoldDestinationItem(ListDetailPaneScaffoldRole.Detail, initialDestination))
        } else {
            listOf(ThreePaneScaffoldDestinationItem<String>(ListDetailPaneScaffoldRole.List, null))
        }
    }
    val directive = calculatePaneScaffoldDirectiveWithTwoPanesOnMediumWidth(currentWindowAdaptiveInfoV2())
    val navigator = rememberListDetailPaneScaffoldNavigator<String>(
        scaffoldDirective = directive,
        initialDestinationHistory = initialHistory
    )
    val scope = rememberCoroutineScope()
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchTarget by remember { mutableStateOf<SettingsSearchTarget?>(null) }
    val isTwoPane = navigator.scaffoldValue[ListDetailPaneScaffoldRole.List] == PaneAdaptedValue.Expanded &&
        navigator.scaffoldValue[ListDetailPaneScaffoldRole.Detail] == PaneAdaptedValue.Expanded
    val selectedDestination = navigator.currentDestination?.contentKey

    val navigate: (String, String?) -> Unit = { destination, targetTitle ->
        searchTarget = targetTitle?.let { SettingsSearchTarget(it) }
        scope.launch {
            navigator.navigateTo(ListDetailPaneScaffoldRole.Detail, destination)
        }
    }

    val handleDetailBack: () -> Unit = {
        scope.launch {
            if (!navigator.navigateBack(BackNavigationBehavior.PopUntilContentChange)) {
                activity.finish()
            }
        }
    }

    NavigableListDetailPaneScaffold(
        navigator = navigator,
        defaultBackBehavior = BackNavigationBehavior.PopUntilContentChange,
        listPane = {
            AnimatedPane {
                SettingsListPane(
                    activity = activity,
                    selectedDestination = if (isTwoPane) selectedDestination else null,
                    searchActive = searchActive,
                    searchQuery = searchQuery,
                    onSearchActiveChange = { active ->
                        searchActive = active
                        if (!active) searchQuery = ""
                    },
                    onSearchQueryChange = { searchQuery = it },
                    onNavigate = navigate
                )
            }
        },
        detailPane = {
            AnimatedPane {
                SettingsDetailPane(
                    activity = activity,
                    destination = selectedDestination,
                    searchTarget = searchTarget,
                    onNavigate = { navigate(it, null) },
                    onBack = handleDetailBack
                )
            }
        }
    )
}

@Composable
private fun SettingsListPane(
    activity: SettingsActivity,
    selectedDestination: String?,
    searchActive: Boolean,
    searchQuery: String,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onNavigate: (String, String?) -> Unit
) {
    val versionName = remember {
        activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
    }
    BackHandler(enabled = searchActive) { onSearchActiveChange(false) }
    Column(Modifier.fillMaxSize()) {
        if (searchActive) {
            SettingsSearchToolbar(
                query = searchQuery,
                onQueryChange = onSearchQueryChange,
                onClose = { onSearchActiveChange(false) }
            )
            Box(Modifier.weight(1f)) {
                SettingsSearchResults(query = searchQuery) { result ->
                    if (result.destination == DEST_EXTENSIONS) {
                        org.modafox.browser.extensions.ExtensionsActivity.launch(activity)
                    } else {
                        onNavigate(result.destination, result.highlightTitle)
                    }
                }
            }
        } else {
            SettingsToolbar(
                title = stringResource(R.string.settings),
                onBack = { activity.finish() }
            )
            Box(Modifier.weight(1f)) {
                MainSettingsScreen(
                    versionName = versionName,
                    selectedEntry = selectedDestination?.let(::mainEntryFor),
                    onSearchClick = { onSearchActiveChange(true) },
                    onGeneralClick = { onNavigate(DEST_BROWSER, null) },
                    onSearchSettingsClick = { onNavigate(DEST_SEARCH, null) },
                    onTabsNavClick = { onNavigate(DEST_TABS_NAV, null) },
                    onAppearanceClick = { onNavigate(DEST_APPEARANCE, null) },
                    onAccessibilityClick = { onNavigate(DEST_ACCESSIBILITY, null) },
                    onPrivacyClick = { onNavigate(DEST_PRIVACY, null) },
                    onSiteSettingsClick = { onNavigate(DEST_SITE_SETTINGS, null) },
                    onDownloadsClick = { onNavigate(DEST_DOWNLOADS, null) },
                    onExtensionsClick = { org.modafox.browser.extensions.ExtensionsActivity.launch(activity) },
                    onBackupClick = { onNavigate(DEST_BACKUP, null) },
                    onSyncClick = { activity.startActivity(android.content.Intent(activity, org.modafox.browser.sync.SyncLoginActivity::class.java)) },
                    onAboutClick = { onNavigate(DEST_ABOUT, null) }
                )
            }
        }
    }
}

@Composable
private fun SettingsDetailPane(
    activity: SettingsActivity,
    destination: String?,
    searchTarget: SettingsSearchTarget?,
    onNavigate: (String) -> Unit,
    onBack: () -> Unit
) {
    if (destination == null) {
        SettingsEmptyDetailPane()
        return
    }
    Column(Modifier.fillMaxSize()) {
        SettingsToolbar(title = stringResource(destinationTitleRes(destination)), onBack = onBack)
        Box(Modifier.weight(1f)) {
            CompositionLocalProvider(LocalSettingsSearchTarget provides searchTarget) {
                when (destination) {
                    DEST_APPEARANCE -> AppearancePane(activity, onHomepageClick = { onNavigate(DEST_HOMEPAGE) })
                    DEST_ACCESSIBILITY -> AccessibilityPane(activity)
                    DEST_BROWSER -> BrowserSettingsPane(activity, onTranslationsClick = { onNavigate(DEST_TRANSLATIONS) }, onFindInPageClick = { onNavigate(DEST_FIND_IN_PAGE) })
                    DEST_SEARCH -> org.modafox.browser.settings.browser.SearchSettingsPane(
                        activity,
                        onSuggestionsClick = { onNavigate(DEST_SUGGESTIONS) },
                        onShortcutsClick = { onNavigate(DEST_SEARCH_SHORTCUTS) }
                    )
                    DEST_TABS_NAV -> org.modafox.browser.settings.browser.TabsNavigationPane(activity)
                    DEST_PRIVACY -> PrivacySettingsPane(activity)
                    DEST_SITE_SETTINGS -> SiteSettingsPane(activity)
                    DEST_DOWNLOADS -> DownloadSettingsPane(activity, onEngineClick = { onNavigate(DEST_DOWNLOAD_ENGINE) })
                    DEST_DOWNLOAD_ENGINE -> DownloadEnginePane(activity)
                    DEST_TRANSLATIONS -> org.modafox.browser.settings.translations.TranslationsSettingsPane(activity)
                    DEST_FIND_IN_PAGE -> org.modafox.browser.settings.find.FindSettingsPane(activity)
                    DEST_HOMEPAGE -> org.modafox.browser.settings.browser.HomepageSettingsPane(activity)
                    DEST_SUGGESTIONS -> org.modafox.browser.settings.browser.SuggestionsSettingsPane(activity)
                    DEST_SEARCH_SHORTCUTS -> org.modafox.browser.settings.browser.SearchShortcutsPane(activity)
                    DEST_BACKUP -> org.modafox.browser.backup.BackupSettingsPane(activity)
                    DEST_ABOUT -> AboutPane(activity)
                }
            }
        }
    }
}

private fun mainEntryFor(destination: String): MainSettingsEntry? = when (destination) {
    DEST_BROWSER, DEST_TRANSLATIONS, DEST_FIND_IN_PAGE -> MainSettingsEntry.GENERAL
    DEST_SEARCH, DEST_SUGGESTIONS, DEST_SEARCH_SHORTCUTS -> MainSettingsEntry.SEARCH
    DEST_TABS_NAV -> MainSettingsEntry.TABS_NAV
    DEST_APPEARANCE, DEST_HOMEPAGE -> MainSettingsEntry.APPEARANCE
    DEST_ACCESSIBILITY -> MainSettingsEntry.ACCESSIBILITY
    DEST_PRIVACY -> MainSettingsEntry.PRIVACY
    DEST_SITE_SETTINGS -> MainSettingsEntry.SITE_SETTINGS
    DEST_DOWNLOADS, DEST_DOWNLOAD_ENGINE -> MainSettingsEntry.DOWNLOADS
    DEST_BACKUP -> MainSettingsEntry.BACKUP
    DEST_ABOUT -> MainSettingsEntry.ABOUT
    else -> null
}

private fun destinationTitleRes(destination: String): Int = when (destination) {
    DEST_APPEARANCE -> R.string.pref_category_appearance
    DEST_ACCESSIBILITY -> R.string.accessibility_title
    DEST_BROWSER -> R.string.settings_general_title
    DEST_SEARCH -> R.string.pref_category_search
    DEST_TABS_NAV -> R.string.settings_tabs_nav_title
    DEST_PRIVACY -> R.string.privacy_settings
    DEST_SITE_SETTINGS -> R.string.site_settings
    DEST_DOWNLOADS -> R.string.download_settings_title
    DEST_DOWNLOAD_ENGINE -> R.string.download_engine_title
    DEST_TRANSLATIONS -> R.string.translation_settings_title
    DEST_FIND_IN_PAGE -> R.string.find_settings_title
    DEST_HOMEPAGE -> R.string.homepage_title
    DEST_SUGGESTIONS -> R.string.pref_category_suggestions
    DEST_SEARCH_SHORTCUTS -> R.string.search_shortcuts_title
    DEST_BACKUP -> R.string.backup_title
    DEST_ABOUT -> R.string.about
    else -> R.string.settings
}

@Composable
private fun SettingsToolbar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val colors = LocalModaFoxColors.current
    Surface(color = colors.background, modifier = Modifier.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = colors.onSurface)
            }
            Text(
                title,
                color = colors.onSurface,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp)
            )
            actions()
        }
    }
}

@Composable
private fun SettingsEmptyDetailPane() {
    val colors = LocalModaFoxColors.current
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
                Box(
                    Modifier.size(88.dp).clip(CircleShape).background(colors.primary.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        androidx.compose.material.icons.Icons.Filled.Tune,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(40.dp)
                    )
                }
                Text(
                    stringResource(R.string.settings_select_category),
                    color = colors.secondaryText,
                    fontSize = 15.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(top = 20.dp)
                )
            }
        }
    }
}
