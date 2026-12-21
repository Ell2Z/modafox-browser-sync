package org.modafox.browser.browser
import org.modafox.browser.browser.home.ModaFoxHomeScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward

import org.modafox.browser.browser.find.FindBar
import org.modafox.browser.browser.find.onSuggestionFindChosen
import org.modafox.browser.browser.delegates.*

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import org.modafox.browser.tabs.TabMenuScreen
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import kotlinx.coroutines.delay
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.viewinterop.AndroidView
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
internal fun MainScreen(activity: MainActivity, state: MainUiState) {
    val density = LocalDensity.current
    val colors = LocalModaFoxColors.current
    val tabSwitcherOpen = state.tabSwitcherOpen
    val hideStatusBar = state.hideStatusBar
    val hideSystemNavigation = state.hideSystemNavigation
    val rawStatusBarPx = WindowInsets.statusBars.getTop(density)
    val rawNavBarPx = WindowInsets.navigationBars.getBottom(density)
    @OptIn(ExperimentalLayoutApi::class)
    val imeTargetPx = WindowInsets.imeAnimationTarget.getBottom(density)

    LaunchedEffect(rawStatusBarPx) {
        if (rawStatusBarPx > 0) state.cachedStatusBarInsetPx = rawStatusBarPx
    }
    LaunchedEffect(imeTargetPx, state.searchOverlayOpen) {
        val nextImeInset = if (state.searchOverlayOpen) 0 else imeTargetPx
        if (state.imeInsetPx != nextImeInset) {
            state.imeInsetPx = nextImeInset
            activity.updateMainContentInsets()
        }
    }
    LaunchedEffect(rawNavBarPx) {
        if (rawNavBarPx > 0) state.navBarInsetPx = rawNavBarPx
    }
    val effectiveStatusBarPx = if (hideStatusBar) {
        0
    } else {
        rawStatusBarPx.takeIf { it > 0 } ?: state.cachedStatusBarInsetPx
    }
    val effectiveNavBarPx = if (hideSystemNavigation) 0 else state.navBarInsetPx
    val systemNavPx = if (hideSystemNavigation || state.isFullscreen) 0 else rawNavBarPx
    LaunchedEffect(systemNavPx) {
        state.systemNavInsetPx = systemNavPx
        activity.updateMainContentInsets()
    }
    LaunchedEffect(effectiveStatusBarPx) {
        state.statusBarInsetPx = effectiveStatusBarPx
        activity.updateMainContentInsets()
    }
    LaunchedEffect(state.activeTabId) {
        activity.applyWebContentLayout()
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.surface)) {

        AndroidView(
            factory = { activity.swipeRefreshView },
            modifier = Modifier.fillMaxSize()
        )

        if (state.isHomePage && !state.isFullscreen) {
            ModaFoxHomeScreen(
                activity = activity,
                state = state,
                topInset = with(density) { state.contentPaddingTopPx.toDp() },
                bottomInset = with(density) { state.contentPaddingBottomPx.toDp() },
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!state.isFullscreen && !state.isHomePage && !state.searchOverlayOpen && !tabSwitcherOpen) {
            org.modafox.browser.browser.video.VideoFloatingBar(activity, state)
        }
        org.modafox.browser.downloads.mega.MegaDownloadFab(
            activity = activity,
            state = state,
            visible = !state.isFullscreen && !state.isHomePage && !state.searchOverlayOpen && !tabSwitcherOpen,
            modifier = Modifier.align(Alignment.BottomEnd)
        )
        if (state.isFullscreen && state.video.active && !state.video.inPip) {
            var videoControlsVisible by remember { mutableStateOf(true) }
            var videoPanelOpen by remember { mutableStateOf(false) }
            val lastInterpolatedSubPos = remember(state.video.activeLoadedSubtitleId) { longArrayOf(-1L) }
            LaunchedEffect(
                state.video.activeLoadedSubtitleId,
                state.video.paused,
                state.video.buffering,
                state.video.ended,
                state.video.positionMs,
                state.video.rate
            ) {
                val trackId = state.video.activeLoadedSubtitleId ?: return@LaunchedEffect
                val track = state.video.loadedSubtitles.firstOrNull { it.id == trackId } ?: return@LaunchedEffect
                val reportedPos = state.video.positionMs
                val playing = !state.video.paused && !state.video.buffering && !state.video.ended
                val prev = lastInterpolatedSubPos[0]
                // Avoid tiny backward jumps caused by 500ms JS->Kotlin IPC latency during normal forward playback.
                val basePos = if (playing && prev >= 0L && reportedPos in (prev - 350L)..prev) prev else reportedPos
                val baseReal = android.os.SystemClock.elapsedRealtime()
                val speed = state.video.rate.coerceAtLeast(0.1f)
                lastInterpolatedSubPos[0] = basePos
                state.video.activeCues = org.modafox.browser.browser.video.SubtitleCueEngine.activeCuesAt(track.cues, basePos)
                if (!playing) return@LaunchedEffect
                while (true) {
                    kotlinx.coroutines.delay(100)
                    val est = basePos + ((android.os.SystemClock.elapsedRealtime() - baseReal) * speed).toLong()
                    lastInterpolatedSubPos[0] = est
                    state.video.activeCues = org.modafox.browser.browser.video.SubtitleCueEngine.activeCuesAt(track.cues, est)
                }
            }
            org.modafox.browser.browser.video.VideoSubtitleOverlay(
                cues = state.video.activeCues,
                size = state.video.subtitleSize,
                style = state.video.subtitleStyle,
                controlsVisible = videoControlsVisible,
                panelOpen = videoPanelOpen
            )
            org.modafox.browser.browser.video.VideoPlayerOverlay(
                video = state.video,
                controller = remember { activity.videoPlayerController() },
                onControlsVisibilityChanged = { videoControlsVisible = it },
                onPanelOpenChanged = { videoPanelOpen = it }
            )
        }

        val openTabSwitcher: () -> Unit = {
            activity.flushDeferredTabRestore()
            activity.captureActiveTabThumbnail()
            state.tabSwitcherOpen = true
        }
        val openTabGroup: (String) -> Unit = { groupId ->
            state.tabMenuFocusGroupId = groupId
            openTabSwitcher()
        }
        val tabStripAtTop = resolveTabBarAtTop(state.tabStripPosition, state.addressBarPosition)
        val tabGroupBarAtTop = resolveTabBarAtTop(state.tabGroupBarPosition, state.addressBarPosition)
        val chromeVisible = !state.isFullscreen && !state.isShortcutFrameless

        if (!state.isFullscreen && !state.isShortcutFrameless && state.addressBarPosition == AddressBarPosition.TOP) {
            TopToolbar(
                activity = activity,
                state = state,
                statusBarPaddingPx = effectiveStatusBarPx,
                onTabCountClick = openTabSwitcher,
                onOpenTabGroup = openTabGroup,
                showTabStrip = tabStripAtTop,
                showTabGroupBar = tabGroupBarAtTop,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        if (!state.isFullscreen && !state.isShortcutFrameless && state.addressBarPosition == AddressBarPosition.BOTTOM) {
            BottomToolbar(
                activity = activity,
                state = state,
                navBarPaddingPx = effectiveNavBarPx,
                onTabCountClick = openTabSwitcher,
                onOpenTabGroup = openTabGroup,
                showTabStrip = !tabStripAtTop,
                showTabGroupBar = !tabGroupBarAtTop,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }

        if (chromeVisible && state.addressBarPosition == AddressBarPosition.BOTTOM && (tabStripAtTop || tabGroupBarAtTop)) {
            TopTabBarsAccessory(
                activity = activity,
                state = state,
                statusBarPaddingPx = effectiveStatusBarPx,
                showTabStrip = tabStripAtTop,
                showTabGroupBar = tabGroupBarAtTop,
                onOpenTabGroup = openTabGroup,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }

        if (chromeVisible && state.addressBarPosition == AddressBarPosition.TOP && (!tabStripAtTop || !tabGroupBarAtTop)) {
            BottomTabBarsAccessory(
                activity = activity,
                state = state,
                navBarPaddingPx = effectiveNavBarPx,
                showTabStrip = !tabStripAtTop,
                showTabGroupBar = !tabGroupBarAtTop,
                onOpenTabGroup = openTabGroup,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }

        FindBar(activity, state, tabSwitcherOpen)

        val hideStatusBarPref = remember { androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_status_bar", false) }
        val hideSystemNavigationPref = remember { androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity).getBoolean("hide_system_navigation", false) }

        val devToolsState by org.modafox.browser.browser.devtools.DevToolsController.state.collectAsState()
        val devToolsVisible = devToolsState.isOpen && !state.isFullscreen && !state.searchOverlayOpen && !tabSwitcherOpen
        LaunchedEffect(devToolsVisible, devToolsState.dockMode, state.devToolsPanelHeightPx) {
            if (!devToolsVisible || devToolsState.dockMode != org.modafox.browser.browser.devtools.DevToolsDockMode.DOCKED) {
                if (state.devToolsPanelHeightPx != 0) state.devToolsPanelHeightPx = 0
            }
            activity.updateMainContentInsets()
        }
        if (devToolsVisible) {
            val dtBottomInsetPx = maxOf(state.contentPaddingBottomPx, state.imeInsetPx)
            org.modafox.browser.browser.devtools.DevToolsPanel(
                state = devToolsState,
                isIncognito = state.isIncognito,
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                bottomInsetDp = with(density) { dtBottomInsetPx.toDp() },
                onReloadPage = { activity.tabManager.activeTab?.let { activity.reloadTabWithDesktopSync(it, bypassCache = true) } },
                onPanelHeightPx = { px ->
                    if (state.devToolsPanelHeightPx != px) {
                        state.devToolsPanelHeightPx = px
                    }
                },
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        val translateAtBottom = state.addressBarPosition == AddressBarPosition.BOTTOM
        org.modafox.browser.translation.TranslateBar(
            request = state.translateBarRequest,
            visible = !state.isFullscreen && !state.searchOverlayOpen && !tabSwitcherOpen,
            activeTabId = state.activeTabId,
            anchorBottom = translateAtBottom,
            onTranslate = { view, from, to -> activity.translatePage(view, from, to) },
            onRestore = { view -> activity.restoreTranslatedPage(view) },
            onOpenSettings = { activity.openTranslationSettings() },
            onDismiss = { state.translateBarRequest = null },
            modifier = Modifier
                .align(if (translateAtBottom) Alignment.BottomCenter else Alignment.TopCenter)
                .padding(
                    top = if (translateAtBottom) 0.dp else with(density) { state.contentPaddingTopPx.toDp() } + 8.dp,
                    bottom = if (translateAtBottom) with(density) { state.contentPaddingBottomPx.toDp() } + 8.dp else 0.dp,
                    start = 12.dp,
                    end = 12.dp
                )
        )

        AnimatedVisibility(
            visible = tabSwitcherOpen,
            enter = fadeIn(tween(220)) + scaleIn(initialScale = 0.92f, animationSpec = tween(220)),
            exit = fadeOut(tween(160)) + scaleOut(targetScale = 0.94f, animationSpec = tween(160))
        ) {
            TabMenuScreen(activity = activity, onDismiss = { state.tabSwitcherOpen = false })
        }

        AnimatedVisibility(
            visible = state.searchOverlayOpen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.align(if (state.searchOverlayIsBottom) Alignment.BottomStart else Alignment.TopStart)
        ) {
            val overlayIncognito = if (state.searchOverlayOpenInNewTab) state.searchOverlayNewTabIncognito else state.isIncognito
            val currentEngine = remember(overlayIncognito, state.searchOverlayOpen) {
                searchEngineFor(activity.prefs, overlayIncognito)
            }
            val customEngine = remember(overlayIncognito, state.searchOverlayOpen) {
                customSearchEngineName(activity.prefs, overlayIncognito)
            }
            val braveName = engineDisplayName("brave", customEngine)
            val duckName = engineDisplayName("duckduckgo", customEngine)
            val ecosiaName = engineDisplayName("ecosia", customEngine)
            val googleName = engineDisplayName("google", customEngine)
            val engines = remember(braveName, duckName, ecosiaName, googleName, state.searchOverlayOpen) {
                buildList {
                    add(SearchEngineOption("brave", braveName, "https://search.brave.com"))
                    add(SearchEngineOption("google", googleName, "https://www.google.com"))
                    add(SearchEngineOption("duckduckgo", duckName, "https://duckduckgo.com"))
                    add(SearchEngineOption("ecosia", ecosiaName, "https://www.ecosia.org"))
                    customSearchEngines(activity.prefs).filter { it.hasSearch }.forEach {
                        add(SearchEngineOption(it.key, it.name, searchHomeUrlFor(activity.prefs, it.key)))
                    }
                }
            }
            val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
            val clipboardSuggestion by produceState(ClipboardSuggestionState(), state.searchOverlayOpen, windowFocused) {
                if (state.searchOverlayOpen && windowFocused) {
                    var meta = withContext(Dispatchers.IO) {
                        runCatching { activity.clipboardSuggestionState() }.getOrDefault(ClipboardSuggestionState())
                    }
                    value = meta
                    if (meta.pendingClassification) {
                        kotlinx.coroutines.delay(90)
                        value = withContext(Dispatchers.IO) {
                            runCatching { activity.clipboardSuggestionState() }.getOrDefault(meta)
                        }
                    }
                }
            }
            val activeTab = remember(state.activeTabId, state.searchOverlayOpen, state.isHomePage, state.searchOverlayOpenInNewTab) {
                if (state.searchOverlayOpenInNewTab) null
                else activity.tabManager.activeTab?.takeUnless { state.isHomePage || org.modafox.browser.browser.home.isModaFoxHomeUrl(it.url) }
            }
            val currentPageUrl = activeTab?.webView?.url
                ?.takeIf {
                    !org.modafox.browser.browser.home.isModaFoxHomeUrl(it) &&
                        (it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true))
                }
                .orEmpty()
            val currentPageTitle = activeTab?.title.orEmpty()
            val overlayEndPaddingDp = if (state.searchOverlayOpenInNewTab) {
                10
            } else {
                addressBarRightChromeDp(
                    screenWidthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
                    showHomeButton = state.showHomeButton,
                    isIncognito = overlayIncognito,
                    hasSiteInfo = currentPageUrl.isNotEmpty(),
                    visibleButtons = state.toolbarLayout.visibleButtons,
                    hasTabStrip = state.tabStrip != null
                )
            }
            SearchOverlay(
                fieldShape = RoundedCornerShape(50),
                initialText = state.searchQuery,
                isBottom = state.searchOverlayIsBottom,
                hint = stringResource(R.string.search_bar_hint, engineDisplayName(currentEngine, customEngine)),
                suggestions = state.suggestions,
                statusBarPaddingPx = effectiveStatusBarPx,
                display = remember { org.modafox.browser.browser.suggestions.readSuggestionDisplay(activity.prefs) },
                navBarPaddingPx = effectiveNavBarPx,
                onQueryChange = { query, suppressOnline -> activity.onSearchQueryChanged(query, suppressOnline) },
                onSubmit = { activity.onSearchSubmitted(it) },
                onVoiceSearch = { activity.handleVoiceSearchTap() },
                onQrScan = { activity.handleQrScanTap() },
                onClose = { activity.closeSearchOverlay() },
                onSuggestionClick = { item ->
                    val tabId = item.tabId
                    if (item.type == SuggestionType.FIND_IN_PAGE) {
                        activity.onSuggestionFindChosen(item.query)
                    } else if (tabId != null) {
                        activity.onSuggestionTabChosen(tabId)
                    } else if (item.type == SuggestionType.BOOKMARK && org.modafox.browser.bookmarks.isBookmarkletUrl(item.query)) {
                        activity.onBookmarkletSuggestionChosen(item.query)
                    } else {
                        activity.onSuggestionChosen(item.query)
                    }
                },
                onSuggestionDelete = { activity.onSuggestionHistoryDelete(it) },
                modifier = Modifier.fillMaxSize(),
                isIncognito = overlayIncognito,
                incognitoKeyboard = overlayIncognito && org.modafox.browser.privacy.IncognitoKeyboard.isEnabled(activity),
                engines = engines,
                currentEngine = currentEngine,
                onSearchWithEngine = { query, engine -> activity.onSearchSubmitted(query, engine = engine) },
                onSearchWithShortcut = { query, shortcut -> activity.onSearchSubmitted(query, shortcut = shortcut) },
                clipboardSuggestion = clipboardSuggestion,
                onReadClipboard = {
                    withContext(Dispatchers.IO) { runCatching { activity.clipboardText() }.getOrNull() }
                },
                isUrlCheck = { text -> activity.isClipboardTextUrl(text) },
                showHomeButton = state.showHomeButton && !state.searchOverlayOpenInNewTab,
                onHomeClick = {
                    activity.closeSearchOverlay()
                    activity.navGoHome()
                },
                currentPageUrl = currentPageUrl,
                currentPageTitle = currentPageTitle,
                onOpenCurrentPage = {
                    activity.closeSearchOverlay()
                    activity.loadUrl(currentPageUrl)
                },
                onCopyCurrentPage = {
                    activity.copyCurrentPageLink(currentPageUrl)
                },
                onShareCurrentPage = {
                    activity.onMenuShare()
                },
                pendingFillText = state.pendingQrSearchText,
                onConsumePendingFillText = { state.pendingQrSearchText = null },
                selectAllTick = state.searchOverlaySelectAllTick,
                collapsedEndPaddingDp = overlayEndPaddingDp,
                isVisible = state.searchOverlayOpen
            )
        }

        state.imageLongPressRequest?.let { req ->
            org.modafox.browser.browser.sheets.ImageLongPressSheet(request = req, activity = activity, onDismiss = { state.imageLongPressRequest = null })
        }
        state.linkLongPressRequest?.let { req ->
            org.modafox.browser.browser.sheets.LinkLongPressSheet(request = req, activity = activity, onDismiss = { state.linkLongPressRequest = null })
        }
        state.contentPreviewRequest?.let { req ->
            org.modafox.browser.browser.sheets.ContentPreviewSheet(request = req, activity = activity, onDismiss = { state.contentPreviewRequest = null })
        }

        org.modafox.browser.ui.listscreen.ConfirmDialogHost(state.confirmDialogConfig, hideStatusBarPref, hideSystemNavigationPref) { state.confirmDialogConfig = null }
        state.conflictDialogRequest?.let { req ->
            org.modafox.browser.downloads.DownloadConflictDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.conflictDialogRequest = null }
        }
        state.webPermissionDialogRequest?.let { req ->
            org.modafox.browser.ui.WebPermissionDialog(req, hideStatusBarPref, hideSystemNavigationPref) {
                activity.advanceWebPermissionDialog(req)
            }
        }
        state.selectPickerRequest?.let { req ->
            org.modafox.browser.browser.dialogs.SelectPickerDialog(req, hideStatusBarPref, hideSystemNavigationPref) {
                req.onCancel?.invoke()
                if (state.selectPickerRequest === req) state.selectPickerRequest = null
            }
        }
        state.dateTimePickerRequest?.let { req ->
            org.modafox.browser.browser.dialogs.DateTimePickerDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.dateTimePickerRequest = null }
        }
        state.colorPickerRequest?.let { req ->
            org.modafox.browser.browser.dialogs.ColorPickerDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.colorPickerRequest = null }
        }
        state.jsDialogRequest?.let { req ->
            org.modafox.browser.browser.dialogs.JsDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.jsDialogRequest = null }
        }
        state.httpAuthRequest?.let { req ->
            org.modafox.browser.browser.dialogs.HttpAuthDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.httpAuthRequest = null }
        }
        state.sslWarningRequest?.let { req ->
            org.modafox.browser.browser.dialogs.SslWarningDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.sslWarningRequest = null }
        }
        state.httpsOnlyRequest?.let { req ->
            org.modafox.browser.browser.dialogs.HttpsOnlyDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.httpsOnlyRequest = null }
        }
        state.refreshLinkDialogRequest?.let { req ->
            org.modafox.browser.browser.dialogs.RefreshLinkDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.refreshLinkDialogRequest = null }
        }
        state.siteInfoRequest?.let { req ->
            org.modafox.browser.browser.siteinfo.SiteInfoSheet(
                request = req,
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                onPermissionChange = { type, newState -> activity.changeSiteInfoPermission(req.host, type, newState) },
                onResetPermissions = { activity.resetSiteInfoPermissions(req.host) },
                onTrackingProtectionChange = { enabled -> activity.setSiteInfoTrackingProtection(req.host, enabled) },
                onCookiesClick = { activity.openSiteInfoCookies() },
                onSiteSettingsClick = { activity.openSiteInfoSiteSettings() },
                onDismiss = { state.siteInfoRequest = null }
            )
        }
        state.cookiesControlRequest?.let { req ->
            org.modafox.browser.browser.dialogs.CookiesControlDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.cookiesControlRequest = null }
        }
        state.cookiesControlExportRequest?.let { req ->
            org.modafox.browser.browser.dialogs.CookiesControlExportDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.cookiesControlExportRequest = null }
        }
        state.cookiesControlImportRequest?.let { req ->
            org.modafox.browser.browser.dialogs.CookiesControlImportDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.cookiesControlImportRequest = null }
        }
        if (state.profilePickerOpen) {
            org.modafox.browser.profiles.ProfilePickerDialog(
                profiles = remember { org.modafox.browser.profiles.ProfileRepository.all(activity) },
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                onPick = { id -> state.profilePickerOpen = false; activity.onSwitchProfile(id) },
                selectedId = activity.tabManager.activeProfileId,
                onManage = {
                    state.profilePickerOpen = false
                    activity.startActivity(android.content.Intent(activity, org.modafox.browser.profiles.ProfilesActivity::class.java))
                },
                onDismiss = { state.profilePickerOpen = false }
            )
        }
        state.tabStripNewGroupTabId?.let { tabId ->
            org.modafox.browser.tabs.TabGroupEditorDialog(
                title = stringResource(R.string.tab_group_new),
                positiveLabel = stringResource(R.string.tab_group_create),
                initialName = "",
                initialColor = remember(tabId) { org.modafox.browser.tabs.TabGroupColor.next(activity.tabManager.groups.map { it.color }) },
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                onDismiss = { state.tabStripNewGroupTabId = null },
                onConfirm = { name, color ->
                    state.tabStripNewGroupTabId = null
                    activity.addTabToNewGroup(tabId, name, color)
                }
            )
        }
        state.createShortcutRequest?.let { req ->
            org.modafox.browser.browser.dialogs.CreateShortcutDialog(req, activity, hideStatusBarPref, hideSystemNavigationPref) { state.createShortcutRequest = null }
        }
        state.favoriteRequest?.let { req ->
            org.modafox.browser.browser.home.HomeSiteEditDialog(
                activity = activity,
                request = req,
                iconVersion = 0,
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                onDismiss = { state.favoriteRequest = null }
            ) { url, title, icon, _ -> activity.saveFavorite(url, title, icon) }
        }
        state.openInAppRequest?.let { req ->
            org.modafox.browser.browser.webview.OpenInAppDialog(req, hideStatusBarPref, hideSystemNavigationPref) { state.openInAppRequest = null }
        }
        state.qrCodeRequest?.let { req ->
            org.modafox.browser.browser.qr.QrCodeDialog(
                request = req,
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                onDismiss = { state.qrCodeRequest = null }
            )
        }
        if (state.qrScannerOpen) {
            org.modafox.browser.browser.qr.QrScannerDialog(
                hideStatusBar = hideStatusBarPref,
                hideSystemNavigation = hideSystemNavigationPref,
                onResult = { decoded ->
                    state.qrScannerOpen = false
                    activity.handleQrScanResult(decoded)
                },
                onDismiss = { state.qrScannerOpen = false }
            )
        }
        if (state.bookmarkFolderDialogOpen) {
            org.modafox.browser.bookmarks.MoveToFolderDialog(
                tree = state.bookmarkFolderTree,
                hideStatusBar = hideStatusBarPref, hideSystemNavigation = hideSystemNavigationPref,
                onDismiss = { activity.dismissBookmarkFolderDialog() },
                onSelect = { folderId -> activity.confirmPendingBookmark(folderId) },
                title = stringResource(R.string.bookmarks_save_to_title)
            )
        }

        if (!state.isFullscreen && !state.isHomePage && !state.searchOverlayOpen && effectiveStatusBarPx > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .height(with(density) { effectiveStatusBarPx.toDp() })
                    .background(colors.background)
            )
        }

        val incognitoUnlocked = org.modafox.browser.privacy.PrivacyGuard.incognitoUnlocked
        LaunchedEffect(incognitoUnlocked) {
            if (incognitoUnlocked) activity.consumePendingLockedIncognitoTask()
        }

        val incognitoLockedOnActiveTab = !tabSwitcherOpen &&
            state.isIncognito &&
            org.modafox.browser.privacy.PrivacyGuard.isIncognitoLocked(state.hasIncognitoTabs)
        if (incognitoLockedOnActiveTab) {
            org.modafox.browser.privacy.IncognitoLockOverlay(
                activity = activity,
                showSwitchToNormal = true,
                interceptBack = true,
                onSwitchToNormal = {
                    activity.clearPendingLockedIncognitoTask()
                    activity.switchToTabMode(false)
                }
            )
        }
    }
}

@Composable
private fun TopToolbar(
    activity: MainActivity,
    state: MainUiState,
    statusBarPaddingPx: Int,
    onTabCountClick: () -> Unit,
    onOpenTabGroup: (String) -> Unit,
    showTabStrip: Boolean,
    showTabGroupBar: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val contentBarHeight = (state.topBarFullHeightPx - state.statusBarInsetPx).toFloat()
                translationY = -state.topBarFraction * contentBarHeight
            }
            .onGloballyPositioned { coordinates ->
                val h = coordinates.size.height
                if (h > 0 && state.topBarFullHeightPx != h) {
                    state.topBarFullHeightPx = h
                    activity.swipeRefreshView.setProgressViewOffset(false, h + 4, h + 72)
                    activity.updateMainContentInsets()
                }
            }
            .background(if (state.isHomePage) Color.Transparent else colors.background)
            .padding(top = with(density) { statusBarPaddingPx.toDp() })
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showTabStrip) TabStripSlot(activity, state, onOpenTabGroup)
            AddressBarRow(
                activity = activity,
                isIncognito = state.isIncognito,
                addressBarText = state.addressBarTextTop,
                isSecure = state.addressBarSecureTop,
                tabCountText = state.tabCountText,
                activeTabId = state.activeTabId,
                onAddressBarClick = { activity.openSearchOverlay(isBottom = false) },
                onTabCountClick = onTabCountClick,
                showHomeButton = state.showHomeButton,
                onHomeClick = { activity.navGoHome() },
                hasTabStrip = state.tabStrip != null,
                onSwipeTabChange = { direction -> activity.onSwipeTabChange(direction) },
                onSiteInfoClick = { if (!activity.openSiteInfo()) activity.openSearchOverlay(isBottom = false) },
                openTabsSwipeDirection = 1
            )
            if (showTabGroupBar) TabGroupBarSlot(activity, state, onOpenTabGroup)
            androidx.compose.material3.HorizontalDivider(
                thickness = 0.5.dp,
                color = if (state.isHomePage) Color.Transparent else colors.divider.copy(alpha = 0.35f)
            )
        }
        PageLoadProgress(
            state = state,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

private fun resolveTabBarAtTop(position: String, addressBarPosition: AddressBarPosition): Boolean =
    when (org.modafox.browser.tabs.TabBarPlacement.normalize(position)) {
        org.modafox.browser.tabs.TabBarPlacement.TOP -> true
        org.modafox.browser.tabs.TabBarPlacement.BOTTOM -> false
        else -> addressBarPosition != AddressBarPosition.BOTTOM
    }

@Composable
private fun TopTabBarsAccessory(
    activity: MainActivity,
    state: MainUiState,
    statusBarPaddingPx: Int,
    showTabStrip: Boolean,
    showTabGroupBar: Boolean,
    onOpenTabGroup: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    DisposableEffect(Unit) {
        onDispose {
            state.topBarFullHeightPx = 0
            activity.updateMainContentInsets()
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val contentBarHeight = (state.topBarFullHeightPx - state.statusBarInsetPx).toFloat()
                translationY = -state.topBarFraction * contentBarHeight
            }
            .onGloballyPositioned { coordinates ->
                val h = coordinates.size.height
                if (state.topBarFullHeightPx != h) {
                    state.topBarFullHeightPx = h
                    activity.swipeRefreshView.setProgressViewOffset(false, h + 4, h + 72)
                    activity.updateMainContentInsets()
                }
            }
            .background(if (state.isHomePage) androidx.compose.ui.graphics.Color.Transparent else colors.background)
            .padding(top = with(density) { statusBarPaddingPx.toDp() })
    ) {
        if (showTabStrip) TabStripSlot(activity, state, onOpenTabGroup)
        if (showTabGroupBar) TabGroupBarSlot(activity, state, onOpenTabGroup)
    }
}

@Composable
private fun BottomTabBarsAccessory(
    activity: MainActivity,
    state: MainUiState,
    navBarPaddingPx: Int,
    showTabStrip: Boolean,
    showTabGroupBar: Boolean,
    onOpenTabGroup: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    DisposableEffect(Unit) {
        onDispose {
            state.bottomBarFullHeightPx = 0
            activity.updateMainContentInsets()
        }
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = state.bottomBarFraction * state.bottomBarFullHeightPx }
            .onGloballyPositioned { coordinates ->
                val h = coordinates.size.height
                if (state.bottomBarFullHeightPx != h) {
                    state.bottomBarFullHeightPx = h
                    activity.updateMainContentInsets()
                }
            }
            .background(colors.surface)
            .padding(bottom = with(density) { navBarPaddingPx.toDp() })
    ) {
        if (showTabGroupBar) TabGroupBarSlot(activity, state, onOpenTabGroup)
        if (showTabStrip) TabStripSlot(activity, state, onOpenTabGroup)
    }
}

@Composable
private fun TabStripSlot(activity: MainActivity, state: MainUiState, onOpenTabGroup: (String) -> Unit) {
    val strip = state.tabStrip
    AnimatedVisibility(
        visible = strip != null,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(110))
    ) {
        val lastStrip = remember { mutableStateOf(strip) }
        if (strip != null) lastStrip.value = strip
        lastStrip.value?.let { shown ->
            org.modafox.browser.tabs.TabStrip(
                state = shown,
                onSelectTab = { id -> activity.focusTabById(id) },
                onCloseTab = { id -> activity.closeTabFromStrip(id) },
                onCloseOtherTabs = { id -> activity.closeOtherTabsFromStrip(id) },
                onNewTab = { activity.openNewTabFromStrip() },
                onNewTabInGroup = { groupId -> activity.openNewTabInGroup(groupId) },
                onAddToNewGroup = { id -> state.tabStripNewGroupTabId = id },
                onRemoveFromGroup = { id -> activity.removeTabFromGroup(id) },
                onToggleGroup = { groupId -> activity.toggleTabGroupCollapsed(groupId) },
                onOpenGroup = onOpenTabGroup,
                onTogglePinTab = { id ->
                    val pinned = shown.tabs.firstOrNull { it.id == id }?.isPinned == true
                    activity.setTabsPinned(listOf(id), !pinned)
                }
            )
        }
    }
}

@Composable
private fun TabGroupBarSlot(activity: MainActivity, state: MainUiState, onOpenTabGroup: (String) -> Unit) {
    val bar = state.tabGroupBar
    AnimatedVisibility(
        visible = bar != null,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(110))
    ) {
        val lastBar = remember { mutableStateOf(bar) }
        if (bar != null) lastBar.value = bar
        lastBar.value?.let { shown ->
            org.modafox.browser.tabs.TabGroupBar(
                state = shown,
                onSelectTab = { id -> activity.focusTabById(id) },
                onCloseTab = { id -> activity.closeTabFromStrip(id) },
                onRemoveFromGroup = { id -> activity.removeTabFromGroup(id) },
                onNewTab = { activity.openNewTabInGroup(shown.group.id) },
                onOpenGroup = { onOpenTabGroup(shown.group.id) }
            )
        }
    }
}

@Composable
private fun PageLoadProgress(
    state: MainUiState,
    modifier: Modifier = Modifier
) {
    val isLoading = state.isPageLoading && !state.isHomePage
    var visible by remember { mutableStateOf(isLoading) }
    var wasLoading by remember { mutableStateOf(isLoading) }
    val progressAnim = remember {
        Animatable(if (isLoading) state.pageLoadProgress.coerceIn(8, 96) / 100f else 0f)
    }
    val alphaAnim = remember { Animatable(if (isLoading) 1f else 0f) }

    LaunchedEffect(state.activeTabId, state.isHomePage) {
        if (isLoading) {
            visible = true
            wasLoading = true
            progressAnim.snapTo(state.pageLoadProgress.coerceIn(8, 96) / 100f)
            alphaAnim.snapTo(1f)
        } else {
            wasLoading = false
            alphaAnim.snapTo(0f)
            progressAnim.snapTo(0f)
            visible = false
        }
    }

    LaunchedEffect(isLoading, state.activeTabId) {
        if (isLoading) {
            if (!wasLoading) {
                visible = true
                wasLoading = true
                progressAnim.snapTo(0.06f)
                alphaAnim.snapTo(0f)
            }
            alphaAnim.animateTo(1f, tween(durationMillis = 100, easing = FastOutSlowInEasing))
        } else if (wasLoading) {
            wasLoading = false
            progressAnim.animateTo(1f, tween(durationMillis = 160, easing = FastOutSlowInEasing))
            delay(70L)
            alphaAnim.animateTo(0f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
            visible = false
            progressAnim.snapTo(0f)
        }
    }

    LaunchedEffect(isLoading, state.pageLoadProgress, state.activeTabId) {
        if (!isLoading) return@LaunchedEffect
        val target = state.pageLoadProgress.coerceIn(10, 96) / 100f
        if (target < progressAnim.value - 0.15f) {
            progressAnim.snapTo(target.coerceAtMost(0.12f))
        }
        progressAnim.animateTo(target, tween(durationMillis = 220, easing = FastOutSlowInEasing))
        if (target < 0.90f) {
            progressAnim.animateTo(
                targetValue = (target + 0.08f).coerceAtMost(0.92f),
                animationSpec = tween(durationMillis = 3200, easing = LinearOutSlowInEasing)
            )
        }
    }

    if (!visible) return

    val shimmerTransition = rememberInfiniteTransition(label = "pageLoadShimmer")
    val shimmerPhase by shimmerTransition.animateFloat(
        initialValue = -0.35f,
        targetValue = 1.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pageLoadShimmerPhase"
    )

    val colors = LocalModaFoxColors.current
    val base = if (state.isIncognito) org.modafox.browser.ui.theme.ModaFoxPalette.incognitoAccent else colors.primary
    val startColor = lerp(base, Color.Black, 0.22f)
    val midColor = base
    val tipColor = lerp(base, Color.White, 0.35f)

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(2.5.dp)
            .graphicsLayer { alpha = alphaAnim.value }
    ) {
        val barHeight = size.height
        val radius = CornerRadius(barHeight / 2f, barHeight / 2f)
        drawRect(color = midColor.copy(alpha = 0.14f))

        val fillWidth = (size.width * progressAnim.value.coerceIn(0f, 1f)).coerceAtLeast(barHeight)
        val gradientBrush = Brush.horizontalGradient(
            colors = listOf(startColor, midColor, tipColor),
            startX = 0f,
            endX = fillWidth
        )
        drawRoundRect(
            brush = gradientBrush,
            topLeft = Offset.Zero,
            size = Size(fillWidth, barHeight),
            cornerRadius = radius
        )

        val sheenHalfWidth = size.width * 0.16f
        val sheenCenter = size.width * shimmerPhase
        if (sheenCenter + sheenHalfWidth > 0f && sheenCenter - sheenHalfWidth < fillWidth) {
            clipRect(left = 0f, top = 0f, right = fillWidth, bottom = barHeight) {
                val sheenBrush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.48f), Color.Transparent),
                    startX = sheenCenter - sheenHalfWidth,
                    endX = sheenCenter + sheenHalfWidth
                )
                drawRect(
                    brush = sheenBrush,
                    topLeft = Offset(sheenCenter - sheenHalfWidth, 0f),
                    size = Size(sheenHalfWidth * 2f, barHeight)
                )
            }
        }
    }
}

@Composable
private fun BottomToolbar(
    activity: MainActivity,
    state: MainUiState,
    navBarPaddingPx: Int,
    onTabCountClick: () -> Unit,
    onOpenTabGroup: (String) -> Unit,
    showTabStrip: Boolean,
    showTabGroupBar: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    val imePaddingInsets = if (state.searchOverlayOpen) {
        WindowInsets(0, 0, 0, 0)
    } else {
        WindowInsets.ime.exclude(WindowInsets(bottom = navBarPaddingPx))
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(imePaddingInsets)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer { translationY = state.bottomBarFraction * state.bottomBarFullHeightPx }
                .onGloballyPositioned { coordinates ->
                    val h = coordinates.size.height
                    if (h > 0 && state.bottomBarFullHeightPx != h) {
                        state.bottomBarFullHeightPx = h
                        activity.updateMainContentInsets()
                    }
                }
                .background(if (state.isHomePage) Color.Transparent else colors.background)
                .padding(bottom = with(density) { navBarPaddingPx.toDp() })
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                androidx.compose.material3.HorizontalDivider(
                    thickness = 0.5.dp,
                    color = if (state.isHomePage) Color.Transparent else colors.divider.copy(alpha = 0.35f)
                )
                if (showTabGroupBar) TabGroupBarSlot(activity, state, onOpenTabGroup)
                if (showTabStrip) TabStripSlot(activity, state, onOpenTabGroup)
                AddressBarRow(
                    activity = activity,
                    isIncognito = state.isIncognito,
                    addressBarText = state.addressBarTextBottom,
                    isSecure = state.addressBarSecureBottom,
                    tabCountText = state.tabCountText,
                    activeTabId = state.activeTabId,
                    onAddressBarClick = { activity.openSearchOverlay(isBottom = true) },
                    onTabCountClick = onTabCountClick,
                    showHomeButton = state.showHomeButton,
                    onHomeClick = { activity.navGoHome() },
                    hasTabStrip = state.tabStrip != null,
                    onSwipeTabChange = { direction -> activity.onSwipeTabChange(direction) },
                    onSiteInfoClick = { if (!activity.openSiteInfo()) activity.openSearchOverlay(isBottom = true) },
                    openTabsSwipeDirection = -1,
                    isBottomBar = true
                )
            }
            PageLoadProgress(
                state = state,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

@Composable
internal fun engineDisplayName(engine: String, customName: String): String = when (engine) {
    "brave" -> stringResource(R.string.engine_brave)
    "duckduckgo" -> stringResource(R.string.engine_duckduckgo)
    "ecosia" -> stringResource(R.string.engine_ecosia)
    "google" -> stringResource(R.string.engine_google)
    else -> if (isCustomEngineKey(engine)) customName.ifBlank { stringResource(R.string.engine_custom) } else stringResource(R.string.engine_brave)
}
