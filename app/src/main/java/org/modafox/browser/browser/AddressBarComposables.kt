package org.modafox.browser.browser

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.launch
import org.modafox.browser.R
import org.modafox.browser.browser.delegates.clipboardHasText
import org.modafox.browser.browser.delegates.copyCurrentPageLink
import org.modafox.browser.browser.delegates.handleVoiceSearchTap
import org.modafox.browser.browser.delegates.navGoBack
import org.modafox.browser.browser.delegates.navGoForward
import org.modafox.browser.browser.delegates.navGoToHistoryIndex
import org.modafox.browser.browser.delegates.navRefreshOrStop
import org.modafox.browser.browser.delegates.openTranslatePage
import org.modafox.browser.browser.delegates.pasteAndGo
import org.modafox.browser.browser.delegates.pasteIntoSearch
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.extensions.ExtensionIconTile
import org.modafox.browser.extensions.ExtensionInfo
import org.modafox.browser.extensions.ExtensionStatus
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxPalette
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AddressBarRow(
    activity: MainActivity,
    isIncognito: Boolean,
    addressBarText: String,
    isSecure: Boolean,
    tabCountText: String,
    activeTabId: String?,
    onAddressBarClick: () -> Unit,
    onTabCountClick: () -> Unit,
    onSwipeTabChange: (Int) -> Boolean,
    onSiteInfoClick: () -> Unit = {},
    showHomeButton: Boolean = false,
    onHomeClick: () -> Unit = {},
    hasTabStrip: Boolean = false,
    openTabsSwipeDirection: Int = 0,
    isBottomBar: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val isWideToolbar = screenWidthDp >= 600

    var engineRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(activity.prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == SearchEngineKey || key == IncognitoSearchEngineKey || key == CustomSearchEnginesKey) {
                engineRevision++
            }
        }
        activity.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { activity.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val currentEngineKey = remember(isIncognito, engineRevision) {
        searchEngineFor(activity.prefs, isIncognito)
    }
    val customEngineName = remember(isIncognito, engineRevision) {
        customSearchEngineName(activity.prefs, isIncognito)
    }
    val customEngines = remember(engineRevision) {
        customSearchEngines(activity.prefs).filter { it.hasSearch }
    }
    val braveName = engineDisplayName("brave", customEngineName)
    val duckName = engineDisplayName("duckduckgo", customEngineName)
    val ecosiaName = engineDisplayName("ecosia", customEngineName)
    val googleName = engineDisplayName("google", customEngineName)
    val currentEngineName = engineDisplayName(currentEngineKey, customEngineName)
    val engines = remember(braveName, duckName, ecosiaName, googleName, customEngines, engineRevision) {
        buildList {
            add(SearchEngineOption("brave", braveName, "https://search.brave.com"))
            add(SearchEngineOption("google", googleName, "https://www.google.com"))
            add(SearchEngineOption("duckduckgo", duckName, "https://duckduckgo.com"))
            add(SearchEngineOption("ecosia", ecosiaName, "https://www.ecosia.org"))
            customEngines.forEach {
                add(SearchEngineOption(it.key, it.name, searchHomeUrlFor(activity.prefs, it.key)))
            }
        }
    }
    val activeEngine = remember(engines, currentEngineKey, currentEngineName, engineRevision) {
        engines.firstOrNull { it.key == currentEngineKey }
            ?: SearchEngineOption(
                currentEngineKey,
                currentEngineName,
                searchHomeUrlFor(activity.prefs, currentEngineKey)
            )
    }
    var engineMenuOpen by remember { mutableStateOf(false) }

    val addressBarHint = stringResource(R.string.search_bar_hint_short, currentEngineName)
    val haptic = LocalHapticFeedback.current
    var showEditMenu by remember { mutableStateOf(false) }
    var canPaste by remember { mutableStateOf(false) }
    val activeWebView = remember(activeTabId, activity.uiState.tabsRevision) {
        activity.tabManager.tabs.firstOrNull { it.id == activeTabId }?.webView
    }
    val translationState by (activeWebView?.translator?.state ?: org.modafox.browser.translation.EmptyPageTranslationState).collectAsState()
    val showTranslateButton = activity.uiState.showTranslateButton && addressBarText.isNotEmpty() &&
        (translationState.canTranslate || translationState.isRequested)
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var swipeDirection by remember { mutableIntStateOf(0) }
    var crossedSwipeThreshold by remember { mutableStateOf(false) }
    val swipeThresholdPx = with(density) { 56.dp.toPx() }
    val maxDragPx = with(density) { 72.dp.toPx() }
    var verticalDrag by remember { mutableFloatStateOf(0f) }
    val openTabsThresholdPx = with(density) { 40.dp.toPx() }
    val openTabsFlingPx = with(density) { 600.dp.toPx() }
    val maxVerticalNudgePx = with(density) { 10.dp.toPx() }
    val verticalDragState = rememberDraggableState { delta -> verticalDrag += delta }
    LaunchedEffect(addressBarText) {
        if (swipeDirection != 0) {
            kotlinx.coroutines.delay(240)
            swipeDirection = 0
        }
    }

    val barShape = RoundedCornerShape(50)
    val iconTint = colors.onSurface.copy(alpha = 0.9f)
    val hasSiteInfo = addressBarText.isNotEmpty()
    val isLoading = activity.uiState.isPageLoading && hasSiteInfo

    val effectiveButtons = remember(activity.uiState.toolbarLayout.visibleButtons, hasTabStrip) {
        if (hasTabStrip) {
            activity.uiState.toolbarLayout.visibleButtons.filterNot { it == org.modafox.browser.browser.toolbar.ToolbarButton.NEW_TAB }
        } else {
            activity.uiState.toolbarLayout.visibleButtons
        }
    }
    val hasNewTabButton = org.modafox.browser.browser.toolbar.ToolbarButton.NEW_TAB in effectiveButtons
    val actionWidth = if (hasSiteInfo || hasNewTabButton) 38.dp else 40.dp
    val actionHeight = if (isWideToolbar) 40.dp else 46.dp
    val barHeight = if (isWideToolbar) 40.dp else 48.dp
    val pillButtonShape = RoundedCornerShape(50)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = if (isWideToolbar || showHomeButton) 6.dp else 10.dp,
                end = if (isWideToolbar) 6.dp else 4.dp,
                top = if (isWideToolbar) 4.dp else 6.dp,
                bottom = if (isWideToolbar) 5.dp else 6.dp
            )
    ) {
        if (isWideToolbar) {
            val canBack = activity.uiState.canGoBack
            val canForward = activity.uiState.canGoForward
            val navHaptics = LocalHapticFeedback.current
            var backHistoryMenuItems by remember { mutableStateOf<List<org.modafox.browser.browser.webview.TabHistoryItem>>(emptyList()) }
            var forwardHistoryMenuItems by remember { mutableStateOf<List<org.modafox.browser.browser.webview.TabHistoryItem>>(emptyList()) }
            Box(contentAlignment = Alignment.Center) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 36.dp, height = actionHeight)
                        .clip(pillButtonShape)
                        .combinedClickable(
                            enabled = canBack,
                            onClickLabel = stringResource(R.string.back),
                            onClick = { activity.navGoBack() },
                            onLongClick = {
                                val items = activity.tabManager.activeTab?.webView?.backHistoryItems().orEmpty().take(12)
                                if (items.isNotEmpty()) {
                                    navHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    backHistoryMenuItems = items
                                }
                            }
                        )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.back),
                        tint = iconTint.copy(alpha = if (canBack) 0.9f else 0.32f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                TabHistoryDropdownMenu(
                    items = backHistoryMenuItems,
                    isIncognito = isIncognito,
                    onSelect = { entry ->
                        backHistoryMenuItems = emptyList()
                        activity.navGoToHistoryIndex(entry.index)
                    },
                    onDismiss = { backHistoryMenuItems = emptyList() }
                )
            }
            Box(contentAlignment = Alignment.Center) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(width = 36.dp, height = actionHeight)
                        .clip(pillButtonShape)
                        .combinedClickable(
                            enabled = canForward,
                            onClickLabel = stringResource(R.string.forward),
                            onClick = { activity.navGoForward() },
                            onLongClick = {
                                val items = activity.tabManager.activeTab?.webView?.forwardHistoryItems().orEmpty().take(12)
                                if (items.isNotEmpty()) {
                                    navHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    forwardHistoryMenuItems = items
                                }
                            }
                        )
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = stringResource(R.string.forward),
                        tint = iconTint.copy(alpha = if (canForward) 0.9f else 0.32f),
                        modifier = Modifier.size(20.dp)
                    )
                }
                TabHistoryDropdownMenu(
                    items = forwardHistoryMenuItems,
                    isIncognito = isIncognito,
                    onSelect = { entry ->
                        forwardHistoryMenuItems = emptyList()
                        activity.navGoToHistoryIndex(entry.index)
                    },
                    onDismiss = { forwardHistoryMenuItems = emptyList() }
                )
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = 36.dp, height = actionHeight)
                    .clip(pillButtonShape)
                    .clickable(
                        enabled = hasSiteInfo,
                        onClickLabel = stringResource(R.string.refresh),
                        onClick = { activity.navRefreshOrStop() }
                    )
            ) {
                Icon(
                    imageVector = if (isLoading) Icons.Filled.Close else Icons.Outlined.Refresh,
                    contentDescription = stringResource(R.string.refresh),
                    tint = iconTint.copy(alpha = if (hasSiteInfo) 0.9f else 0.32f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        if (showHomeButton) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(width = if (isWideToolbar) 36.dp else 40.dp, height = actionHeight)
                    .clip(pillButtonShape)
                    .clickable(
                        onClickLabel = stringResource(R.string.home),
                        onClick = onHomeClick
                    )
            ) {
                Icon(
                    imageVector = Icons.Outlined.Home,
                    contentDescription = stringResource(R.string.home),
                    tint = iconTint,
                    modifier = Modifier.size(if (isWideToolbar) 21.dp else 26.dp)
                )
            }
        }
        if (isWideToolbar) Spacer(Modifier.width(4.dp))

        Surface(
            color = colors.addressBarColor,
            shape = barShape,
            modifier = Modifier
                .weight(1f)
                .height(barHeight)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = if (hasSiteInfo) 4.dp else 6.dp)
            ) {
                if (!hasSiteInfo) {
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(colors.background.copy(alpha = 0.72f))
                                .clickable(
                                    onClickLabel = activeEngine.name,
                                    onClick = { engineMenuOpen = true }
                                )
                                .padding(start = 5.dp, end = 4.dp)
                        ) {
                            EngineIcon(activeEngine, 20.dp)
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.secondaryText,
                                modifier = Modifier.padding(start = 2.dp).size(16.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = engineMenuOpen,
                            onDismissRequest = { engineMenuOpen = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = colors.popupBackground
                        ) {
                            engines.forEach { engine ->
                                DropdownMenuItem(
                                    text = { Text(engine.name, color = colors.popupText, fontSize = 15.sp) },
                                    leadingIcon = { EngineIcon(engine, 22.dp) },
                                    trailingIcon = if (engine.key == activeEngine.key) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp)) }
                                    } else null,
                                    onClick = {
                                        val prefKey = if (isIncognito && incognitoSearchEngineSetting(activity.prefs) != SameAsNormalMode) {
                                            IncognitoSearchEngineKey
                                        } else {
                                            SearchEngineKey
                                        }
                                        activity.prefs.edit().putString(prefKey, engine.key).apply()
                                        engineRevision++
                                        engineMenuOpen = false
                                    }
                                )
                            }
                        }
                    }
                } else {
                    val isLocalDoc = addressBarText.startsWith("file:///", ignoreCase = true)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = 36.dp, height = 42.dp)
                            .clip(pillButtonShape)
                            .then(
                                if (isLocalDoc) Modifier else Modifier.clickable(
                                    onClickLabel = stringResource(R.string.site_info_title),
                                    onClick = onSiteInfoClick
                                )
                            )
                    ) {
                        Icon(
                            imageVector = when {
                                isLocalDoc -> Icons.Outlined.Description
                                isSecure -> Icons.Outlined.VerifiedUser
                                else -> Icons.Outlined.LockOpen
                            },
                            contentDescription = if (isLocalDoc) null else stringResource(R.string.site_info_title),
                            tint = if (isLocalDoc || isSecure) iconTint else colors.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                if (isIncognito) {
                    Icon(
                        imageVector = org.modafox.browser.ui.IncognitoIcon,
                        contentDescription = stringResource(R.string.incognito),
                        tint = ModaFoxPalette.incognitoAccent,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .size(18.dp)
                    )
                }

                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(16.dp))
                        .combinedClickable(
                            onClick = onAddressBarClick,
                            onLongClick = {
                                canPaste = activity.clipboardHasText()
                                if (addressBarText.isNotEmpty() || canPaste) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showEditMenu = true
                                }
                            }
                        )
                        .draggable(
                            orientation = Orientation.Horizontal,
                            state = rememberDraggableState { delta ->
                                val candidate = dragOffset + delta
                                val dir = if (candidate < 0f) -1 else 1
                                val hasTarget = activity.peekSwipeTab(dir) != null
                                val limit = if (hasTarget) maxDragPx else maxDragPx * 0.3f
                                dragOffset = candidate.coerceIn(-limit, limit)
                                val atThreshold = hasTarget && abs(dragOffset) >= swipeThresholdPx
                                if (atThreshold && !crossedSwipeThreshold) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    crossedSwipeThreshold = true
                                } else if (!atThreshold) {
                                    crossedSwipeThreshold = false
                                }
                            },
                            onDragStopped = {
                                crossedSwipeThreshold = false
                                val value = dragOffset
                                val settle: suspend (Float) -> Unit = { start ->
                                    androidx.compose.animation.core.animate(start, 0f, animationSpec = tween(220)) { v, _ -> dragOffset = v }
                                }
                                when {
                                    value <= -swipeThresholdPx -> {
                                        swipeDirection = -1
                                        if (onSwipeTabChange(-1)) dragOffset = 0f else settle(value)
                                    }
                                    value >= swipeThresholdPx -> {
                                        swipeDirection = 1
                                        if (onSwipeTabChange(1)) dragOffset = 0f else settle(value)
                                    }
                                    else -> settle(value)
                                }
                            }
                        )
                        .draggable(
                            orientation = Orientation.Vertical,
                            enabled = openTabsSwipeDirection != 0,
                            state = verticalDragState,
                            onDragStopped = { velocity ->
                                val distance = verticalDrag * openTabsSwipeDirection
                                val fling = velocity * openTabsSwipeDirection
                                verticalDrag = 0f
                                if (distance >= openTabsThresholdPx || (distance > 0f && fling >= openTabsFlingPx)) onTabCountClick()
                            }
                        )
                        .padding(start = if (hasSiteInfo) 6.dp else 8.dp, end = 4.dp)
                ) {
                    if (showEditMenu) {
                        AddressBarEditMenu(
                            above = isBottomBar,
                            showCopy = addressBarText.isNotEmpty(),
                            showPaste = canPaste,
                            onCopy = {
                                showEditMenu = false
                                activity.copyCurrentPageLink(addressBarText)
                            },
                            onPaste = {
                                showEditMenu = false
                                activity.pasteIntoSearch(isBottomBar)
                            },
                            onPasteAndGo = {
                                showEditMenu = false
                                activity.pasteAndGo(isBottomBar)
                            },
                            onDismiss = { showEditMenu = false }
                        )
                    }
                    AnimatedContent(
                        targetState = addressBarText,
                        transitionSpec = {
                            if (swipeDirection < 0) {
                                (slideInHorizontally(tween(220)) { it } + fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(220)) { -it } + fadeOut(tween(220)))
                            } else if (swipeDirection > 0) {
                                (slideInHorizontally(tween(220)) { -it } + fadeIn(tween(220))) togetherWith
                                    (slideOutHorizontally(tween(220)) { it } + fadeOut(tween(220)))
                            } else {
                                fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                translationX = dragOffset
                                translationY = (verticalDrag * openTabsSwipeDirection).coerceIn(0f, maxVerticalNudgePx) * openTabsSwipeDirection
                            }
                    ) { text ->
                        Text(
                            text = if (text.isEmpty()) addressBarHint else org.modafox.browser.util.stripUrlForDisplay(text),
                            color = if (text.isEmpty()) colors.secondaryText else colors.onSurface,
                            fontSize = if (text.isEmpty()) 15.5.sp else 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (abs(dragOffset) > 10f) {
                        val previewDir = if (dragOffset < 0f) -1 else 1
                        val previewTab = remember(previewDir, activeTabId, activity.uiState.tabsRevision) {
                            activity.peekSwipeTab(previewDir)
                        }
                        if (previewTab != null) {
                            val progress = (abs(dragOffset) / swipeThresholdPx).coerceIn(0f, 1f)
                            val previewFavicon = rememberModaFoxFavicon(previewTab.url, isIncognito = previewTab.isIncognito)
                            Surface(
                                color = if (crossedSwipeThreshold) colors.primary.copy(alpha = 0.16f) else colors.surfaceVariant,
                                shape = CircleShape,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (crossedSwipeThreshold) colors.primary else colors.popupStroke.copy(alpha = 0.45f)
                                ),
                                modifier = Modifier
                                    .align(if (previewDir > 0) Alignment.CenterStart else Alignment.CenterEnd)
                                    .graphicsLayer {
                                        alpha = progress
                                        val s = 0.85f + 0.15f * progress
                                        scaleX = s
                                        scaleY = s
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    if (previewDir > 0) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                            contentDescription = null,
                                            tint = if (crossedSwipeThreshold) colors.primary else colors.iconTint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    if (previewFavicon != null) {
                                        Image(
                                            bitmap = previewFavicon.asImageBitmap(),
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp).clip(CircleShape)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Public,
                                            contentDescription = null,
                                            tint = if (crossedSwipeThreshold) colors.primary else colors.secondaryText,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    if (previewDir < 0) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                            contentDescription = null,
                                            tint = if (crossedSwipeThreshold) colors.primary else colors.iconTint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (!hasSiteInfo) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = 38.dp, height = 42.dp)
                            .clip(pillButtonShape)
                            .clickable(
                                onClickLabel = stringResource(R.string.voice_search),
                                onClick = { activity.handleVoiceSearchTap() }
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Mic,
                            contentDescription = stringResource(R.string.voice_search),
                            tint = colors.onSurface.copy(alpha = 0.86f),
                            modifier = Modifier.size(21.dp)
                        )
                    }
                } else {
                    if (showTranslateButton) {
                        val pulseScale = remember { Animatable(1f) }
                        LaunchedEffect(activeTabId, translationState.hasQuietOffer) {
                            if (translationState.hasQuietOffer && activeWebView?.translator?.consumeQuietOfferPulse() == true) {
                                pulseScale.animateTo(1.18f, tween(180))
                                pulseScale.animateTo(1f, tween(220))
                            } else {
                                pulseScale.snapTo(1f)
                            }
                        }
                        val accentTranslate = translationState.isTranslated || translationState.hasQuietOffer
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 36.dp, height = 42.dp)
                                .clip(pillButtonShape)
                                .clickable(
                                    onClickLabel = stringResource(R.string.translation_menu_translate),
                                    onClick = { activity.openTranslatePage() }
                                )
                        ) {
                            if (translationState.isTranslating) {
                                CircularProgressIndicator(
                                    color = colors.primary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Translate,
                                    contentDescription = stringResource(R.string.translation_menu_translate),
                                    tint = if (accentTranslate) colors.primary else colors.iconTint,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .graphicsLayer {
                                            scaleX = pulseScale.value
                                            scaleY = pulseScale.value
                                        }
                                )
                            }
                        }
                    }
                    if (isWideToolbar) {
                        val bookmarked = activity.uiState.isBookmarked
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 34.dp, height = 36.dp)
                                .clip(pillButtonShape)
                                .clickable(
                                    onClickLabel = stringResource(R.string.content_desc_bookmark),
                                    onClick = { activity.onMenuToggleBookmark() }
                                )
                        ) {
                            Icon(
                                imageVector = if (bookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = stringResource(R.string.content_desc_bookmark),
                                tint = if (bookmarked) colors.primary else colors.onSurface.copy(alpha = 0.84f),
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(width = 36.dp, height = 42.dp)
                                .clip(pillButtonShape)
                                .clickable(
                                    onClickLabel = stringResource(R.string.refresh),
                                    onClick = { activity.navRefreshOrStop() }
                                )
                        ) {
                            Icon(
                                imageVector = if (isLoading) Icons.Filled.Close else Icons.Outlined.Refresh,
                                contentDescription = stringResource(R.string.refresh),
                                tint = colors.onSurface.copy(alpha = 0.84f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.width(if (isWideToolbar) 4.dp else 2.dp))

        effectiveButtons.forEach { button ->
            when (button) {
                org.modafox.browser.browser.toolbar.ToolbarButton.EXTENSIONS -> {
                    val pinnedExtensions = visiblePinnedExtensions(isIncognito)
                    val pinnedLimit = maxVisiblePinnedExtensions(
                        screenWidthDp = screenWidthDp,
                        showHomeButton = showHomeButton,
                        isIncognito = isIncognito,
                        hasSiteInfo = hasSiteInfo,
                        visibleButtons = effectiveButtons,
                        pinnedCount = pinnedExtensions.size,
                        buttonPinned = ModaFoxExtensions.buttonPinned
                    )
                    val overflowIds = pinnedExtensions.drop(pinnedLimit).map { it.id }.toSet()
                    PinnedExtensionButtons(activity, pinnedExtensions.take(pinnedLimit))
                    if (ModaFoxExtensions.buttonPinned || overflowIds.isNotEmpty()) {
                        org.modafox.browser.browser.menu.ExtensionsSearchBarButton(activity, overflowIds)
                    }
                }
                org.modafox.browser.browser.toolbar.ToolbarButton.PROFILE -> {
                    if (!isIncognito) org.modafox.browser.profiles.ProfileToolbarButton(activity)
                }
                org.modafox.browser.browser.toolbar.ToolbarButton.NEW_TAB -> {
                    val newTabLabel = stringResource(if (isIncognito) R.string.new_incognito_tab else R.string.new_tab)
                    val addSpin = remember { Animatable(0f) }
                    val scope = rememberCoroutineScope()
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = actionWidth, height = actionHeight)
                            .clip(pillButtonShape)
                            .clickable(
                                onClickLabel = newTabLabel,
                                onClick = {
                                    scope.launch {
                                        addSpin.snapTo(0f)
                                        addSpin.animateTo(90f, tween(200, easing = FastOutSlowInEasing))
                                    }
                                    if (isIncognito) activity.onNewIncognitoTab() else activity.onNewTab()
                                }
                            )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = newTabLabel,
                            tint = if (isIncognito) ModaFoxPalette.incognitoAccent else iconTint,
                            modifier = Modifier
                                .size(26.dp)
                                .graphicsLayer { rotationZ = addSpin.value }
                        )
                    }
                }
                org.modafox.browser.browser.toolbar.ToolbarButton.TAB_COUNT -> {
                    val tabBoxColor = if (isIncognito) ModaFoxPalette.incognitoAccent else iconTint
                    val badgeScale = remember { Animatable(1f) }
                    var settledTabCount by remember { mutableStateOf<String?>(null) }
                    var countIncreasing by remember { mutableStateOf(true) }
                    LaunchedEffect(tabCountText) {
                        val previous = settledTabCount
                        if (previous != null && previous != tabCountText) {
                            val prevNum = previous.toIntOrNull()
                            val nextNum = tabCountText.toIntOrNull()
                            countIncreasing = if (prevNum != null && nextNum != null) nextNum >= prevNum else true
                            badgeScale.animateTo(1.16f, tween(90, easing = FastOutSlowInEasing))
                            badgeScale.animateTo(
                                1f,
                                spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
                            )
                        }
                        settledTabCount = tabCountText
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = actionWidth, height = actionHeight)
                            .clip(pillButtonShape)
                            .combinedClickable(
                                onClick = onTabCountClick,
                                onLongClickLabel = stringResource(if (isIncognito) R.string.new_incognito_tab else R.string.new_tab),
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (isIncognito) activity.onNewIncognitoTab() else activity.onNewTab()
                                }
                            )
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .graphicsLayer {
                                    scaleX = badgeScale.value
                                    scaleY = badgeScale.value
                                }
                                .defaultMinSize(
                                    minWidth = 27.dp,
                                    minHeight = 25.dp
                                )
                                .clip(RoundedCornerShape(7.dp))
                                .border(
                                    width = 1.9.dp,
                                    color = tabBoxColor,
                                    shape = RoundedCornerShape(7.dp)
                                )
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            AnimatedContent(
                                targetState = tabCountText,
                                transitionSpec = {
                                    val dir = if (countIncreasing) 1 else -1
                                    (slideInVertically(tween(150)) { dir * it / 2 } + fadeIn(tween(120)))
                                        .togetherWith(slideOutVertically(tween(130)) { -dir * it / 2 } + fadeOut(tween(100)))
                                },
                                label = "tabCountFlip"
                            ) { count ->
                                Text(
                                    text = count,
                                    color = tabBoxColor,
                                    fontSize = 13.5.sp,
                                    lineHeight = 13.5.sp,
                                    letterSpacing = 0.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    softWrap = false,
                                    style = LocalTextStyle.current.copy(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        lineHeightStyle = LineHeightStyle(
                                            alignment = LineHeightStyle.Alignment.Center,
                                            trim = LineHeightStyle.Trim.Both
                                        )
                                    )
                                )
                            }
                        }
                    }
                }
                org.modafox.browser.browser.toolbar.ToolbarButton.MENU -> {
                    org.modafox.browser.browser.menu.MenuTriggerButton(
                        activity = activity,
                        compact = true,
                        iconSize = 26.dp,
                        touchWidth = 40.dp,
                        touchHeight = actionHeight
                    )
                }
            }
        }
    }
}

private data class RightChromeMetrics(
    val rightChromeDp: Int,
    val inlinePinnedCount: Int
)

private fun computeRightChromeMetrics(
    screenWidthDp: Int,
    showHomeButton: Boolean,
    isIncognito: Boolean,
    hasSiteInfo: Boolean,
    visibleButtons: List<org.modafox.browser.browser.toolbar.ToolbarButton>,
    pinnedCount: Int,
    buttonPinned: Boolean
): RightChromeMetrics {
    val staticLimit = ModaFoxExtensions.pinnedLimit(screenWidthDp)
    val hasNewTab = org.modafox.browser.browser.toolbar.ToolbarButton.NEW_TAB in visibleButtons
    val tabWidth = if (hasSiteInfo || hasNewTab) 38 else 40
    var baseRightDp = 2 + 4
    visibleButtons.forEach { button ->
        baseRightDp += when (button) {
            org.modafox.browser.browser.toolbar.ToolbarButton.EXTENSIONS -> 0
            org.modafox.browser.browser.toolbar.ToolbarButton.PROFILE -> if (isIncognito) 0 else 38
            org.modafox.browser.browser.toolbar.ToolbarButton.NEW_TAB -> 38
            org.modafox.browser.browser.toolbar.ToolbarButton.TAB_COUNT -> tabWidth
            org.modafox.browser.browser.toolbar.ToolbarButton.MENU -> 40
        }
    }
    if (org.modafox.browser.browser.toolbar.ToolbarButton.EXTENSIONS !in visibleButtons || pinnedCount == 0) {
        val extButtonDp = if (org.modafox.browser.browser.toolbar.ToolbarButton.EXTENSIONS in visibleButtons && buttonPinned) 38 else 0
        return RightChromeMetrics(baseRightDp + extButtonDp, 0)
    }
    val startChromeDp = if (screenWidthDp >= 600) {
        (if (showHomeButton) 36 else 0) + 108 + 10
    } else {
        if (showHomeButton) 44 else 10
    }
    val minPillDp = 164
    val extBudgetDp = (screenWidthDp - startChromeDp - baseRightDp - minPillDp).coerceAtLeast(0)
    val slotDp = 38
    val maxSlots = extBudgetDp / slotDp
    val inlineCap = if (!buttonPinned && pinnedCount <= maxSlots) {
        pinnedCount
    } else {
        ((extBudgetDp - slotDp) / slotDp).coerceAtLeast(0)
    }
    val shownInline = minOf(staticLimit, inlineCap)
    val hasOverflowButton = buttonPinned || shownInline < pinnedCount
    val extTotalDp = shownInline * slotDp + if (hasOverflowButton) slotDp else 0
    return RightChromeMetrics(baseRightDp + extTotalDp, shownInline)
}

internal fun addressBarRightChromeDp(
    screenWidthDp: Int,
    showHomeButton: Boolean,
    isIncognito: Boolean,
    hasSiteInfo: Boolean,
    visibleButtons: List<org.modafox.browser.browser.toolbar.ToolbarButton>,
    hasTabStrip: Boolean = false
): Int = computeRightChromeMetrics(
    screenWidthDp = screenWidthDp,
    showHomeButton = showHomeButton,
    isIncognito = isIncognito,
    hasSiteInfo = hasSiteInfo,
    visibleButtons = if (hasTabStrip) visibleButtons.filterNot { it == org.modafox.browser.browser.toolbar.ToolbarButton.NEW_TAB } else visibleButtons,
    pinnedCount = visiblePinnedExtensions(isIncognito).size,
    buttonPinned = ModaFoxExtensions.buttonPinned
).rightChromeDp

private fun maxVisiblePinnedExtensions(
    screenWidthDp: Int,
    showHomeButton: Boolean,
    isIncognito: Boolean,
    hasSiteInfo: Boolean,
    visibleButtons: List<org.modafox.browser.browser.toolbar.ToolbarButton>,
    pinnedCount: Int,
    buttonPinned: Boolean
): Int = computeRightChromeMetrics(
    screenWidthDp = screenWidthDp,
    showHomeButton = showHomeButton,
    isIncognito = isIncognito,
    hasSiteInfo = hasSiteInfo,
    visibleButtons = visibleButtons,
    pinnedCount = pinnedCount,
    buttonPinned = buttonPinned
).inlinePinnedCount

private fun visiblePinnedExtensions(isIncognito: Boolean): List<ExtensionInfo> {
    val pinnedIds = ModaFoxExtensions.pinnedIds
    if (pinnedIds.isEmpty()) return emptyList()
    return ModaFoxExtensions.extensions.filter {
        it.id in pinnedIds && it.status == ExtensionStatus.ON && (!isIncognito || it.allowedInPrivate)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedExtensionButtons(activity: MainActivity, pinned: List<ExtensionInfo>) {
    val colors = LocalModaFoxColors.current
    pinned.forEach { info ->
        val action = ModaFoxExtensions.actionFor(info.id)
        val actionable = action != null && action.enabled != false
        val badge = action?.badgeText?.takeIf { it.isNotBlank() }
        val bitmap = ModaFoxExtensions.actionIconFor(info.id)
        Box(
            modifier = Modifier
                .size(width = 38.dp, height = 46.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(50))
                    .combinedClickable(
                        onClickLabel = info.name,
                        onClick = { activity.onMenuExtensionClick(info.id, actionable) },
                        onLongClick = { activity.onMenuOpenExtensionSettings(info.id) }
                    )
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = info.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(22.dp).alpha(if (actionable || action == null) 1f else 0.5f)
                    )
                } else {
                    ExtensionIconTile(null, info.id, info.name, 22.dp)
                }
            }
            if (badge != null) {
                val badgeBg = action.badgeBackgroundColor?.let { Color(it) } ?: colors.primary
                val badgeFg = action.badgeTextColor?.let { Color(it) }
                    ?: if (action.badgeBackgroundColor != null) {
                        if (badgeBg.luminance() > 0.5f) Color.Black else Color.White
                    } else {
                        colors.onPrimary
                    }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-1).dp, y = 5.dp)
                        .defaultMinSize(minWidth = 13.dp)
                        .height(13.dp)
                        .clip(RoundedCornerShape(6.5.dp))
                        .background(badgeBg)
                        .padding(horizontal = 3.dp)
                ) {
                    Text(
                        text = badge,
                        color = badgeFg,
                        fontSize = 9.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private class AddressBarEditMenuPositionProvider(
    private val above: Boolean,
    private val gapPx: Int,
    private val insetPx: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val x = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left + insetPx
        } else {
            anchorBounds.right - insetPx - popupContentSize.width
        }
        val y = if (above) anchorBounds.top - gapPx - popupContentSize.height else anchorBounds.bottom + gapPx
        return IntOffset(
            x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        )
    }
}

@Composable
private fun AddressBarEditMenu(
    above: Boolean,
    showCopy: Boolean,
    showPaste: Boolean,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onPasteAndGo: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    val positionProvider = remember(above, density) {
        with(density) {
            AddressBarEditMenuPositionProvider(above, 6.dp.roundToPx(), 16.dp.roundToPx())
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Surface(
            color = colors.popupBackground,
            contentColor = colors.popupText,
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 6.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                if (showCopy) AddressBarEditMenuAction(stringResource(R.string.action_copy), onCopy)
                if (showPaste) {
                    AddressBarEditMenuAction(stringResource(R.string.address_bar_paste), onPaste)
                    AddressBarEditMenuAction(stringResource(R.string.address_bar_paste_and_go), onPasteAndGo)
                }
            }
        }
    }
}

@Composable
private fun AddressBarEditMenuAction(text: String, onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = text,
            color = colors.popupText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun TabHistoryDropdownMenu(
    items: List<org.modafox.browser.browser.webview.TabHistoryItem>,
    isIncognito: Boolean,
    onSelect: (org.modafox.browser.browser.webview.TabHistoryItem) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = items.isNotEmpty(),
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(16.dp),
        containerColor = colors.popupBackground,
        modifier = Modifier.widthIn(min = 200.dp, max = 300.dp)
    ) {
        items.forEach { entry ->
            val isHome = org.modafox.browser.browser.home.isModaFoxHomeUrl(entry.url)
            val favicon = if (isHome) null else rememberModaFoxFavicon(entry.url, isIncognito = isIncognito)
            val subtitle = if (isHome) null else entry.url
                .removePrefix("https://")
                .removePrefix("http://")
                .removeSuffix("/")
                .takeIf { it.isNotBlank() && it != entry.title }
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            text = entry.title,
                            color = colors.popupText,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (subtitle != null) {
                            Text(
                                text = subtitle,
                                color = colors.secondaryText,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                leadingIcon = {
                    if (isHome) {
                        Icon(
                            imageVector = Icons.Outlined.Home,
                            contentDescription = null,
                            tint = colors.iconTint,
                            modifier = Modifier.size(18.dp)
                        )
                    } else if (favicon != null) {
                        val bmp = remember(favicon) { favicon.asImageBitmap() }
                        Image(
                            bitmap = bmp,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp).clip(RoundedCornerShape(4.dp))
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = null,
                            tint = colors.iconTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                },
                onClick = { onSelect(entry) }
            )
        }
    }
}
