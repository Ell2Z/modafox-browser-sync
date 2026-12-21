package org.modafox.browser.browser.menu

import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.bookmarks.BookmarkManager
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.delegates.openSiteInfo
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.browser.sheets.LongPressContentMaxWidth
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.downloads.DownloadStatus
import org.modafox.browser.ui.ModaFoxDialogStatusBarEffect
import org.modafox.browser.ui.ModaFoxSheetWindowInsets
import org.modafox.browser.ui.rememberSheetFlingConnection
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class BrowserMenuPageState(
    val isBookmarked: Boolean,
    val openInAppEnabled: Boolean,
    val openInAppLabel: String?
)

internal data class BrowserMenuSnapshot(
    val url: String,
    val title: String,
    val isSecure: Boolean,
    val isWebPage: Boolean,
    val isBottomToolbar: Boolean,
    val showNavRow: Boolean,
    val canGoBack: Boolean,
    val canGoForward: Boolean,
    val page: BrowserMenuPageState,
    val isLoading: Boolean,
    val isDesktopMode: Boolean,
    val pendingDownloadCount: Long,
    val isMediaCaptureEnabled: Boolean,
    val mediaCaptureCount: Int,
    val canCreateShortcut: Boolean,
    val canToggleTabMute: Boolean,
    val isTabMuted: Boolean,
    val canUseCookiesControl: Boolean,
    val canTranslatePage: Boolean,
    val isPageTranslated: Boolean,
    val layout: BrowserMenuLayout,
    val isIncognito: Boolean = false,
    val isDevToolsEnabled: Boolean = false
)

internal class BrowserMenuActions(
    val onGoBack: () -> Unit = {},
    val onGoForward: () -> Unit = {},
    val onHome: () -> Unit = {},
    val onRefreshOrStop: () -> Unit = {},
    val onToggleBookmark: () -> Unit = {},
    val onNewTab: () -> Unit = {},
    val onIncognito: () -> Unit = {},
    val onNewProfileTab: () -> Unit = {},
    val onOpenProfiles: () -> Unit = {},
    val onShare: () -> Unit = {},
    val onQrCode: () -> Unit = {},
    val onOpenInApp: () -> Unit = {},
    val onCreateShortcut: () -> Unit = {},
    val onCreateFavorite: () -> Unit = {},
    val onOpenShortcutManager: () -> Unit = {},
    val onDownloads: () -> Unit = {},
    val onOpenDownloadSettings: () -> Unit = {},
    val onMediaCapture: () -> Unit = {},
    val onOpenMediaCaptureSettings: () -> Unit = {},
    val onExtensionClick: (String, Boolean) -> Unit = { _, _ -> },
    val onOpenExtensionSettings: (String) -> Unit = {},
    val onOpenExtensionsSettings: () -> Unit = {},
    val onBookmarks: () -> Unit = {},
    val onHistory: () -> Unit = {},
    val onDesktopMode: () -> Unit = {},
    val onSettings: () -> Unit = {},
    val onReaderMode: () -> Unit = {},
    val onFindInPage: () -> Unit = {},
    val onOpenDesktopModeSettings: () -> Unit = {},
    val onToggleTabMute: () -> Unit = {},
    val onCookiesControl: () -> Unit = {},
    val onTranslate: () -> Unit = {},
    val onOpenTranslationSettings: () -> Unit = {},
    val onSiteInfo: () -> Unit = {},
    val onDevTools: () -> Unit = {}
)

internal fun MainActivity.buildMenuSnapshot(previous: BrowserMenuSnapshot?): BrowserMenuSnapshot {
    val position = prefs.getString("address_bar_position", "top") ?: "top"
    val tab = tabManager.activeTab
    val wv = tab?.webView
    val currentUrl = wv?.url ?: ""
    val cachedPage = previous?.takeIf { it.url == currentUrl }?.page
    val page = BrowserMenuPageState(
        isBookmarked = currentUrl.isNotEmpty() && uiState.hasActiveUrl && uiState.isBookmarked,
        openInAppEnabled = cachedPage?.openInAppEnabled ?: false,
        openInAppLabel = cachedPage?.openInAppLabel
    )
    val isHttp = currentUrl.startsWith("http://") || currentUrl.startsWith("https://")

    return BrowserMenuSnapshot(
        url = currentUrl,
        title = tab?.title.orEmpty(),
        isSecure = currentUrl.startsWith("https://"),
        isWebPage = isHttp && !isModaFoxHomeUrl(currentUrl),
        isBottomToolbar = position == "bottom",
        showNavRow = true,
        canGoBack = wv?.canGoBack() == true,
        canGoForward = wv?.canGoForward() == true,
        page = page,
        isLoading = uiState.isPageLoading,
        isDesktopMode = isDesktopMode,
        pendingDownloadCount = ModaFoxDownloadManager.downloadsFlow.value
            .count { it.status in DownloadStatus.RUNNING_OR_QUEUED }.toLong(),
        isMediaCaptureEnabled = prefs.getBoolean(org.modafox.browser.mediacapture.MEDIA_CAPTURE_ENABLED_PREF, true),
        mediaCaptureCount = tab?.id?.let { org.modafox.browser.mediacapture.MediaCaptureStore.observe(it).value.size } ?: 0,
        canCreateShortcut = isHttp && !isModaFoxHomeUrl(currentUrl),
        canToggleTabMute = wv != null && (wv.audioState.audible || wv.audioState.muted),
        isTabMuted = wv?.audioState?.muted == true,
        canUseCookiesControl = tab?.isIncognito == false && isHttp,
        canTranslatePage = isHttp,
        isPageTranslated = wv != null && wv.translator.state.value.isRequested,
        layout = BrowserMenuCustomizationStore.readLayout(prefs),
        isIncognito = tab?.isIncognito == true,
        isDevToolsEnabled = prefs.getBoolean(org.modafox.browser.browser.webview.ModaFoxGecko.PREF_DEVTOOLS, false)
    )
}

internal suspend fun MainActivity.loadMenuPageState(url: String): BrowserMenuPageState {
    val webClient = tabManager.activeTab?.webView?.webViewClient
    val appContext = applicationContext
    return withContext(Dispatchers.IO) {
        val uri = url.takeIf { it.isNotEmpty() }?.let { runCatching { Uri.parse(it) }.getOrNull() }
        val appMatches = if (uri != null && webClient != null && (uri.scheme == "http" || uri.scheme == "https")) {
            runCatching { webClient.resolveAppMatches(uri, appContext) }.getOrDefault(emptyList())
        } else emptyList()
        val openInAppLabel = if (appMatches.size == 1) {
            val appLabel = runCatching { appMatches[0].loadLabel(appContext.packageManager).toString() }.getOrNull()
            appLabel?.let { getString(R.string.menu_open_in_named_app, it) }
        } else null
        BrowserMenuPageState(
            isBookmarked = url.isNotEmpty() && runCatching { BookmarkManager.isBookmarked(appContext, url) }.getOrDefault(false),
            openInAppEnabled = appMatches.isNotEmpty(),
            openInAppLabel = openInAppLabel
        )
    }
}

internal fun MainActivity.buildMenuActions(dismiss: () -> Unit): BrowserMenuActions = BrowserMenuActions(
    onGoBack = { dismiss(); onMenuGoBack() },
    onGoForward = { dismiss(); onMenuGoForward() },
    onHome = { dismiss(); onMenuHome() },
    onRefreshOrStop = { dismiss(); onMenuRefreshOrStop() },
    onToggleBookmark = { dismiss(); onMenuToggleBookmark() },
    onNewTab = { dismiss(); onMenuNewTab() },
    onIncognito = { dismiss(); onMenuIncognito() },
    onNewProfileTab = { dismiss(); onMenuNewProfileTab() },
    onOpenProfiles = { dismiss(); onMenuOpenProfiles() },
    onShare = { dismiss(); onMenuShare() },
    onQrCode = { dismiss(); onMenuQrCode() },
    onOpenInApp = { dismiss(); onMenuOpenInApp() },
    onCreateShortcut = { dismiss(); onMenuCreateShortcut() },
    onCreateFavorite = { dismiss(); onMenuCreateFavorite() },
    onOpenShortcutManager = { dismiss(); onMenuOpenShortcutManager() },
    onDownloads = { dismiss(); onMenuDownloads() },
    onOpenDownloadSettings = { dismiss(); onMenuOpenDownloadSettings() },
    onMediaCapture = { dismiss(); onMenuMediaCapture() },
    onOpenMediaCaptureSettings = { dismiss(); onMenuOpenBrowserSettings() },
    onExtensionClick = { id, actionable -> dismiss(); onMenuExtensionClick(id, actionable) },
    onOpenExtensionSettings = { id -> dismiss(); onMenuOpenExtensionSettings(id) },
    onOpenExtensionsSettings = { dismiss(); onMenuOpenExtensionsSettings() },
    onBookmarks = { dismiss(); onMenuBookmarks() },
    onHistory = { dismiss(); onMenuHistory() },
    onDesktopMode = { dismiss(); onMenuDesktopMode() },
    onSettings = { dismiss(); onMenuSettings() },
    onReaderMode = { dismiss(); onMenuReaderMode() },
    onFindInPage = { dismiss(); onMenuFindInPage() },
    onOpenDesktopModeSettings = { dismiss(); onMenuOpenDesktopModeSettings() },
    onToggleTabMute = { dismiss(); onMenuToggleTabMute() },
    onCookiesControl = { dismiss(); onMenuCookiesControl() },
    onTranslate = { dismiss(); onMenuTranslate() },
    onOpenTranslationSettings = { dismiss(); onMenuOpenTranslationSettings() },
    onSiteInfo = { dismiss(); openSiteInfo() },
    onDevTools = { dismiss(); onMenuDevTools() }
)

@Composable
internal fun MenuTriggerButton(
    activity: MainActivity,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    iconSize: Dp = 24.dp,
    touchSize: Dp = 40.dp,
    touchWidth: Dp = touchSize,
    touchHeight: Dp = touchSize
) {
    var expanded by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<BrowserMenuSnapshot?>(null) }
    val colors = LocalModaFoxColors.current
    val actions = remember(activity) { activity.buildMenuActions(dismiss = { expanded = false }) }

    LaunchedEffect(expanded) {
        if (!expanded) return@LaunchedEffect
        val url = snapshot?.url ?: return@LaunchedEffect
        val page = activity.loadMenuPageState(url)
        snapshot = snapshot?.let { current -> if (current.url == url) current.copy(page = page) else current }
    }

    val openMenu: () -> Unit = {
        snapshot = activity.buildMenuSnapshot(snapshot)
        expanded = true
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (compact) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = touchWidth, height = touchHeight)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClickLabel = stringResource(R.string.menu), onClick = openMenu)
            ) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.menu),
                    tint = colors.onSurface.copy(alpha = 0.9f),
                    modifier = Modifier.size(iconSize)
                )
            }
        } else {
            IconButton(onClick = openMenu) {
                Icon(
                    imageVector = Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.menu),
                    tint = colors.iconTint
                )
            }
        }

        val currentSnapshot = snapshot
        if (expanded && currentSnapshot != null) {
            BrowserMenuBottomSheet(currentSnapshot, actions, onDismissRequest = { expanded = false })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserMenuBottomSheet(
    snapshot: BrowserMenuSnapshot,
    actions: BrowserMenuActions,
    onDismissRequest: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val hideStatusBar = remember {
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean("hide_status_bar", false)
    }
    val hideSystemNavigation = remember {
        PreferenceManager.getDefaultSharedPreferences(context).getBoolean("hide_system_navigation", false)
    }
    val listState = rememberLazyListState()

    val isPortrait = configuration.orientation == Configuration.ORIENTATION_PORTRAIT
    val maxSheetHeight = if (isPortrait) {
        (configuration.screenHeightDp.dp * 0.85f).coerceAtLeast(320.dp)
    } else {
        (configuration.screenHeightDp.dp - 96.dp).coerceAtLeast(320.dp)
    }
    val sheetState = org.modafox.browser.ui.rememberModaFoxBottomSheetState(skipPartiallyExpanded = true)
    val flingBoundaryConnection = rememberSheetFlingConnection(sheetState)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        contentWindowInsets = { ModaFoxSheetWindowInsets },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.background,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.secondaryText.copy(alpha = 0.4f)) }
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = maxSheetHeight).nestedScroll(flingBoundaryConnection),
            state = listState
        ) {
            item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    BrowserMenuContent(
                        snapshot,
                        actions,
                        modifier = Modifier.fillMaxWidth().widthIn(max = LongPressContentMaxWidth)
                    )
                }
            }
        }
    }
}

@Composable
internal fun BrowserMenuPreview(layout: BrowserMenuLayout, modifier: Modifier = Modifier) {
    val snapshot = BrowserMenuSnapshot(
        url = "https://example.com",
        title = stringResource(R.string.app_name),
        isSecure = true,
        isWebPage = true,
        isBottomToolbar = false,
        showNavRow = true,
        canGoBack = true,
        canGoForward = false,
        page = BrowserMenuPageState(isBookmarked = false, openInAppEnabled = false, openInAppLabel = null),
        isLoading = false,
        isDesktopMode = false,
        pendingDownloadCount = 2L,
        isMediaCaptureEnabled = true,
        mediaCaptureCount = 2,
        canCreateShortcut = true,
        canToggleTabMute = true,
        isTabMuted = false,
        canUseCookiesControl = true,
        canTranslatePage = true,
        isPageTranslated = false,
        layout = layout
    )
    val actions = remember { BrowserMenuActions() }
    Box(modifier.clearAndSetSemantics {}) {
        BrowserMenuContent(snapshot, actions, preview = true, modifier = Modifier.fillMaxWidth())
        Box(
            Modifier.matchParentSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent()
                }
            }
        )
    }
}

internal class MenuEntryUi(
    val item: CustomizableMenuItem?,
    val icon: ImageVector,
    val label: String,
    val enabled: Boolean = true,
    val checked: Boolean? = null,
    val expanded: Boolean? = null,
    val highlighted: Boolean = false,
    val badge: String? = null,
    val onClick: () -> Unit,
    val onLongClick: (() -> Unit)? = null
) {
    val active: Boolean get() = checked == true || expanded == true || highlighted
}

@Composable
private fun menuEntryFor(
    item: CustomizableMenuItem,
    snapshot: BrowserMenuSnapshot,
    actions: BrowserMenuActions,
    extensionsExpanded: Boolean,
    onToggleExtensions: () -> Unit
): MenuEntryUi? {
    val label = stringResource(item.titleRes())
    return when (item) {
        CustomizableMenuItem.NEW_TAB -> MenuEntryUi(item, item.icon(), label, onClick = actions.onNewTab)
        CustomizableMenuItem.NEW_INCOGNITO_TAB -> MenuEntryUi(item, item.icon(), label, onClick = actions.onIncognito)
        CustomizableMenuItem.NEW_PROFILE_TAB -> if (org.modafox.browser.profiles.WebProfiles.isSupported()) {
            MenuEntryUi(item, item.icon(), label, onClick = actions.onNewProfileTab, onLongClick = actions.onOpenProfiles)
        } else null
        CustomizableMenuItem.SHARE -> MenuEntryUi(item, item.icon(), label, enabled = snapshot.isWebPage, onClick = actions.onShare)
        CustomizableMenuItem.QR_CODE -> MenuEntryUi(item, item.icon(), label, enabled = snapshot.isWebPage, onClick = actions.onQrCode)
        CustomizableMenuItem.OPEN_IN_APP -> MenuEntryUi(
            item, item.icon(), snapshot.page.openInAppLabel ?: label,
            enabled = snapshot.page.openInAppEnabled,
            onClick = actions.onOpenInApp
        )
        CustomizableMenuItem.CREATE_SHORTCUT -> MenuEntryUi(
            item, item.icon(), label,
            enabled = snapshot.canCreateShortcut,
            onClick = actions.onCreateShortcut,
            onLongClick = actions.onOpenShortcutManager
        )
        CustomizableMenuItem.CREATE_FAVORITE -> MenuEntryUi(
            item, item.icon(), label,
            enabled = snapshot.isWebPage,
            onClick = actions.onCreateFavorite
        )
        CustomizableMenuItem.DOWNLOADS -> MenuEntryUi(
            item, item.icon(), label,
            badge = if (snapshot.pendingDownloadCount > 0L) org.modafox.browser.ui.status.formatCompactCount(snapshot.pendingDownloadCount) else null,
            onClick = actions.onDownloads,
            onLongClick = actions.onOpenDownloadSettings
        )
        CustomizableMenuItem.MEDIA_CAPTURE -> MenuEntryUi(
            item, item.icon(), label,
            enabled = snapshot.isWebPage,
            badge = if (snapshot.isMediaCaptureEnabled && snapshot.mediaCaptureCount > 0) {
                org.modafox.browser.ui.status.formatCompactCount(snapshot.mediaCaptureCount.toLong())
            } else null,
            onClick = actions.onMediaCapture,
            onLongClick = actions.onOpenMediaCaptureSettings
        )
        CustomizableMenuItem.EXTENSIONS -> MenuEntryUi(
            item, item.icon(), label,
            expanded = extensionsExpanded,
            onClick = onToggleExtensions,
            onLongClick = actions.onOpenExtensionsSettings
        )
        CustomizableMenuItem.BOOKMARKS -> MenuEntryUi(item, item.icon(), label, onClick = actions.onBookmarks)
        CustomizableMenuItem.HISTORY -> MenuEntryUi(item, item.icon(), label, onClick = actions.onHistory)
        CustomizableMenuItem.READER_MODE -> MenuEntryUi(item, item.icon(), label, onClick = actions.onReaderMode)
        CustomizableMenuItem.BOOKMARK_PAGE -> {
            val navBarHasBookmark = snapshot.showNavRow &&
                snapshot.layout.showNavBar &&
                MenuNavSlot.BOOKMARK in snapshot.layout.navSlots
            if (navBarHasBookmark) null
            else {
                val bookmarked = snapshot.isWebPage && snapshot.page.isBookmarked
                MenuEntryUi(
                    item = item,
                    icon = if (bookmarked) Icons.Filled.Bookmark else item.icon(),
                    label = stringResource(if (bookmarked) R.string.menu_remove_bookmark else item.titleRes()),
                    enabled = snapshot.isWebPage,
                    highlighted = bookmarked,
                    onClick = actions.onToggleBookmark
                )
            }
        }
        CustomizableMenuItem.FIND_IN_PAGE -> MenuEntryUi(item, item.icon(), label, enabled = snapshot.isWebPage, onClick = actions.onFindInPage)
        CustomizableMenuItem.TRANSLATE -> MenuEntryUi(
            item, item.icon(), label,
            enabled = snapshot.canTranslatePage,
            checked = snapshot.isPageTranslated,
            onClick = actions.onTranslate,
            onLongClick = actions.onOpenTranslationSettings
        )
        CustomizableMenuItem.DESKTOP_MODE -> MenuEntryUi(
            item, item.icon(), label,
            enabled = snapshot.isWebPage,
            checked = snapshot.isWebPage && snapshot.isDesktopMode,
            onClick = actions.onDesktopMode,
            onLongClick = actions.onOpenDesktopModeSettings
        )
        CustomizableMenuItem.MUTE_TAB -> if (snapshot.canToggleTabMute) {
            MenuEntryUi(
                item,
                if (snapshot.isTabMuted) Icons.AutoMirrored.Filled.VolumeUp else item.icon(),
                stringResource(if (snapshot.isTabMuted) R.string.menu_unmute_tab else item.titleRes()),
                onClick = actions.onToggleTabMute
            )
        } else null
        CustomizableMenuItem.COOKIES_CONTROL -> MenuEntryUi(
            item, item.icon(), label,
            enabled = snapshot.canUseCookiesControl,
            onClick = actions.onCookiesControl
        )
    }
}

@Composable
private fun BrowserMenuContent(
    snapshot: BrowserMenuSnapshot,
    actions: BrowserMenuActions,
    modifier: Modifier = Modifier,
    preview: Boolean = false
) {
    val context = LocalContext.current
    val menuPrefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    var extensionsExpanded by remember { mutableStateOf(!preview && menuPrefs.getBoolean("extensions_menu_expanded", false)) }
    val toggleExtensions: () -> Unit = {
        extensionsExpanded = !extensionsExpanded
        if (!preview) menuPrefs.edit().putBoolean("extensions_menu_expanded", extensionsExpanded).apply()
    }
    val layout = snapshot.layout
    val grid = layout.itemsIn(MenuSection.GRID).mapNotNull { menuEntryFor(it, snapshot, actions, extensionsExpanded, toggleExtensions) }
    val toggles = layout.itemsIn(MenuSection.TOGGLES).mapNotNull { menuEntryFor(it, snapshot, actions, extensionsExpanded, toggleExtensions) }
    val list = layout.itemsIn(MenuSection.LIST).mapNotNull { menuEntryFor(it, snapshot, actions, extensionsExpanded, toggleExtensions) }
    val extensionsPanel: @Composable () -> Unit = {
        if (!preview) {
            ExtensionsMenuPanel(
                expanded = extensionsExpanded,
                onExtensionClick = actions.onExtensionClick,
                onExtensionSettings = actions.onOpenExtensionSettings,
                onManage = actions.onOpenExtensionsSettings
            )
        }
    }
    val visibleEntries = (grid + toggles + list).mapNotNull { entry ->
        entry.item?.let { it to entry }
    }.toMap()
    ModaFoxSheetMenuLayout(
        snapshot = snapshot,
        actions = actions,
        entriesByItem = visibleEntries,
        extensionsExpanded = extensionsExpanded,
        extensionsPanel = extensionsPanel,
        preview = preview,
        modifier = modifier
    )
}
