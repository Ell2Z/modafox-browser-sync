package org.modafox.browser.tabs

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.modafox.browser.R
import org.modafox.browser.browser.AddressBarPosition
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.delegates.closeTabsWithUndo
import org.modafox.browser.browser.delegates.createTabGroupWithNewTab
import org.modafox.browser.browser.delegates.onTabGroupsChanged
import org.modafox.browser.browser.delegates.openNewTabInGroup
import org.modafox.browser.browser.delegates.openSearchOverlayForNewTab
import org.modafox.browser.browser.delegates.saveTabs
import org.modafox.browser.browser.delegates.suspendBackgroundTabs
import org.modafox.browser.browser.delegates.suspendTabs
import org.modafox.browser.browser.delegates.toggleTabMute
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.TabMenuOverflowMenu
import org.modafox.browser.ui.TabSelectionOverflowMenu
import org.modafox.browser.ui.theme.LocalModaFoxColors

private val GridEdgePadding = 7.dp
private val CellPadding = 5.dp
private val CellMinWidth = 160.dp
private val GroupCorner = 18.dp

private sealed class TabMenuItem {
    abstract val key: String
    open val fullSpan: Boolean = false

    data class SectionHeader(val isIncognitoSection: Boolean) : TabMenuItem() {
        override val key: String get() = "section:$isIncognitoSection"
        override val fullSpan: Boolean get() = true
    }

    data class GroupHeader(val group: TabGroup, val tabs: List<TabPreview>) : TabMenuItem() {
        override val key: String get() = groupHeaderKey(group.id)
        override val fullSpan: Boolean get() = true
    }

    data class GroupCard(val group: TabGroup, val tabs: List<TabPreview>) : TabMenuItem() {
        override val key: String get() = groupHeaderKey(group.id)
    }

    data class Tab(val preview: TabPreview, val group: TabGroup?) : TabMenuItem() {
        override val key: String get() = tabItemKey(preview.id)
    }

    data class GroupFiller(val group: TabGroup, val slot: Int) : TabMenuItem() {
        override val key: String get() = groupFillerKey(group.id, slot)
    }

    data class GroupFooter(val group: TabGroup) : TabMenuItem() {
        override val key: String get() = groupFooterKey(group.id)
        override val fullSpan: Boolean get() = true
    }
}

private fun <T> padPartialRow(items: List<T>, columns: Int, filler: (Int) -> T): List<T> {
    val remainder = items.size % columns
    if (remainder == 0) return items
    return items + List(columns - remainder, filler)
}

private sealed class TabGroupEditorRequest {
    data class CreateWithNewTab(val isIncognito: Boolean) : TabGroupEditorRequest()
    data class CreateFromTabs(val tabIds: List<String>) : TabGroupEditorRequest()
    data class Edit(val group: TabGroup) : TabGroupEditorRequest()
}

private fun buildRenderList(
    tabs: List<TabPreview>,
    groups: List<TabGroup>,
    columns: Int,
    forceCollapsed: Boolean = false,
    forceExpanded: Boolean = false,
    groupAsCard: Boolean = false
): List<TabMenuItem> {
    val hasBothSections = tabs.any { !it.isIncognito } && tabs.any { it.isIncognito }
    val groupsById = groups.associateBy { it.id }
    val result = mutableListOf<TabMenuItem>()
    for (incognitoSection in listOf(false, true)) {
        val sectionTabs = tabs.filter { it.isIncognito == incognitoSection }
        if (sectionTabs.isEmpty()) continue
        if (hasBothSections) result.add(TabMenuItem.SectionHeader(incognitoSection))
        val emitted = mutableSetOf<String>()
        val membersByGroup = sectionTabs.groupBy { it.groupId }
        val looseRun = mutableListOf<TabMenuItem>()
        fun flushLooseRun() {
            if (looseRun.isEmpty()) return
            result.addAll(looseRun)
            looseRun.clear()
        }
        sectionTabs.forEach { preview ->
            val group = preview.groupId?.let { groupsById[it] }?.takeIf { it.isIncognito == incognitoSection }
            if (group == null) {
                looseRun.add(TabMenuItem.Tab(preview, null))
            } else if (emitted.add(group.id)) {
                val members = membersByGroup[group.id].orEmpty()
                if (groupAsCard) {
                    looseRun.add(TabMenuItem.GroupCard(group, members))
                } else {
                    flushLooseRun()
                    val collapsed = forceCollapsed || (group.collapsed && !forceExpanded)
                    result.add(TabMenuItem.GroupHeader(if (collapsed != group.collapsed) group.copy(collapsed = collapsed) else group, members))
                    if (!collapsed) {
                        result.addAll(
                            padPartialRow(members.map { TabMenuItem.Tab(it, group) }, columns) { slot ->
                                TabMenuItem.GroupFiller(group, slot)
                            }
                        )
                        result.add(TabMenuItem.GroupFooter(group))
                    }
                }
            }
        }
        flushLooseRun()
    }
    return result
}

private fun visibleGroups(tabs: List<TabPreview>, groups: List<TabGroup>): List<TabGroup> {
    val used = tabs.mapNotNull { it.groupId }.toSet()
    return groups.filter { it.id in used }.sortedBy { if (it.isIncognito) 1 else 0 }
}

private fun canMergeTabs(dragged: TabPreview, target: TabPreview): Boolean =
    dragged.id != target.id && dragged.isIncognito == target.isIncognito &&
        (target.groupId == null || target.groupId != dragged.groupId)

@Composable
fun TabMenuScreen(activity: MainActivity, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    val tabManager = activity.tabManager
    val uiState = remember { TabMenuUiState() }
    val tabs = remember { mutableStateListOf<TabPreview>().apply { addAll(tabManager.previews()) } }
    val groups = remember { mutableStateListOf<TabGroup>().apply { addAll(tabManager.groups) } }
    var activeTabId by remember { mutableStateOf(tabManager.activeTab?.id) }
    val prefs = remember { androidx.preference.PreferenceManager.getDefaultSharedPreferences(activity) }
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }
    val groupsEnabled = remember { TabGroupPrefs.isEnabled(prefs) }
    var editorRequest by remember { mutableStateOf<TabGroupEditorRequest?>(null) }
    var showMovePicker by remember { mutableStateOf(false) }
    var showRecentlyClosed by remember { mutableStateOf(false) }
    var closeAllRequest by remember { mutableStateOf<Pair<List<String>, Boolean>?>(null) }
    var scrollToGroupId by remember { mutableStateOf<String?>(null) }
    var activeToast by remember { mutableStateOf<TabMenuToast?>(null) }
    val focusGroupId = remember {
        val requested = activity.uiState.tabMenuFocusGroupId
        activity.uiState.tabMenuFocusGroupId = null
        if (requested != null && tabManager.group(requested)?.collapsed == true) {
            tabManager.updateGroup(requested) { it.copy(collapsed = false) }
            groups.clear(); groups.addAll(tabManager.groups)
            activity.saveTabs()
        }
        requested
    }
    var selectedIncognito by remember {
        mutableStateOf(
            focusGroupId?.let { tabManager.group(it)?.isIncognito }
                ?: (tabManager.activeTab?.isIncognito == true)
        )
    }
    val accessibilityManager = remember {
        activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
    }

    fun showToast(
        message: String,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
        secondaryActionLabel: String? = null,
        onSecondaryAction: (() -> Unit)? = null,
        timeoutMs: Long = 4500L
    ) {
        val effectiveTimeout = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && accessibilityManager != null) {
            accessibilityManager.getRecommendedTimeoutMillis(
                timeoutMs.toInt(),
                android.view.accessibility.AccessibilityManager.FLAG_CONTENT_TEXT or
                    android.view.accessibility.AccessibilityManager.FLAG_CONTENT_CONTROLS
            ).toLong()
        } else {
            timeoutMs
        }
        activeToast = TabMenuToast(
            token = System.nanoTime(),
            message = message,
            isIncognito = selectedIncognito,
            actionLabel = actionLabel,
            onAction = onAction,
            secondaryActionLabel = secondaryActionLabel,
            onSecondaryAction = onSecondaryAction,
            timeoutMs = effectiveTimeout
        )
    }

    LaunchedEffect(activeToast?.token) {
        val current = activeToast ?: return@LaunchedEffect
        delay(current.timeoutMs)
        if (activeToast?.token == current.token) activeToast = null
    }

    LaunchedEffect(activity.uiState.tabMenuToastDismissTick) {
        if (activity.uiState.tabMenuToastDismissTick > 0) activeToast = null
    }

    DisposableEffect(Unit) {
        onDispose { activeToast = null }
    }

    fun syncFromManager() {
        val hadSelection = uiState.selectedIds.isNotEmpty()
        tabs.clear(); tabs.addAll(tabManager.previews())
        groups.clear(); groups.addAll(tabManager.groups)
        activeTabId = tabManager.activeTab?.id
        uiState.retainExisting(tabs.map { it.id })
        if (uiState.selectionMode && uiState.selectedIds.isEmpty() && (hadSelection || tabs.isEmpty())) {
            uiState.exitSelectionMode()
        }
    }

    fun commitGroups(change: TabManager.() -> Unit) {
        tabManager.change()
        activity.onTabGroupsChanged()
        syncFromManager()
    }

    var openGroupId by remember { mutableStateOf(focusGroupId) }
    val normalTabs by remember { derivedStateOf { tabs.filter { !it.isIncognito } } }
    val incognitoTabs by remember { derivedStateOf { tabs.filter { it.isIncognito } } }
    val modeTabs by remember { derivedStateOf { if (selectedIncognito) incognitoTabs else normalTabs } }
    val incognitoLocked = selectedIncognito &&
        org.modafox.browser.privacy.PrivacyGuard.isIncognitoLocked(incognitoTabs.isNotEmpty())

    LaunchedEffect(incognitoLocked) {
        if (incognitoLocked && uiState.selectionMode) uiState.exitSelectionMode()
    }

    LaunchedEffect(activity.uiState.tabsRevision) { syncFromManager() }

    fun dismissMenu(ensureTabIfAllClosed: Boolean = true) {
        activeToast = null
        if (ensureTabIfAllClosed && tabManager.previews().isEmpty()) {
            if (selectedIncognito) activity.onNewIncognitoTab() else activity.onNewTab()
        }
        onDismiss()
    }

    fun openTab(tabId: String) {
        val idx = tabManager.tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        activity.onTabSelected(idx)
        dismissMenu(ensureTabIfAllClosed = false)
    }

    fun closeTabs(ids: List<String>, message: String? = null) {
        if (ids.isEmpty()) return
        activity.closeTabsWithUndo(
            ids = ids,
            message = message,
            onUndoPrompt = { toastMsg, undoAction ->
                showToast(
                    message = toastMsg,
                    actionLabel = activity.getString(R.string.action_undo),
                    onAction = {
                        if (selectedIncognito) org.modafox.browser.privacy.PrivacyGuard.unlockIncognito()
                        undoAction()
                        syncFromManager()
                    }
                )
            }
        )
        syncFromManager()
    }

    fun requestCloseAllTabs(ids: List<String>, isIncognito: Boolean) {
        if (ids.isEmpty()) return
        closeAllRequest = ids to isIncognito
    }

    fun toggleCollapsed(group: TabGroup) {
        commitGroups { updateGroup(group.id) { it.copy(collapsed = !it.collapsed) } }
    }

    val backProgress = remember { Animatable(0f) }
    var backSwipeEdge by remember { mutableIntStateOf(0) }

    BackHandler(enabled = openGroupId != null || uiState.selectionMode) {
        when {
            openGroupId != null -> openGroupId = null
            uiState.selectionMode -> uiState.exitSelectionMode()
        }
    }
    PredictiveBackHandler(enabled = openGroupId == null && !uiState.selectionMode) { progress ->
        try {
            progress.collect { event ->
                backSwipeEdge = event.swipeEdge
                backProgress.snapTo(event.progress)
            }
            dismissMenu()
        } catch (_: CancellationException) {
            backProgress.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 420f))
        }
    }

    var showSortDialog by remember { mutableStateOf(false) }

    fun undoArrangement(
        previousOrder: List<String>,
        previousAssignments: Map<String, String?>,
        previousGroups: List<TabGroup>
    ) {
        commitGroups {
            previousGroups.forEach { restoreGroup(it) }
            val currentIds = this.tabs.map { it.id }
            val currentSet = currentIds.toSet()
            val previousSet = previousOrder.toSet()
            applyArrangement(previousOrder.filter { it in currentSet } + currentIds.filter { it !in previousSet }, previousAssignments)
        }
    }

    fun sortTabsWithUndo(mode: TabSortMode) {
        val previousOrder = tabManager.tabs.map { it.id }
        val previousAssignments = tabManager.tabs.associate { it.id to it.groupId }
        val previousGroups = tabManager.groups.toList()
        commitGroups { sortTabs(mode) }
        showToast(
            message = activity.getString(R.string.tab_menu_tabs_sorted),
            actionLabel = activity.getString(R.string.action_undo),
            onAction = { undoArrangement(previousOrder, previousAssignments, previousGroups) }
        )
    }

    fun groupBySiteWithUndo() {
        val previousOrder = tabManager.tabs.map { it.id }
        val previousAssignments = tabManager.tabs.associate { it.id to it.groupId }
        val previousGroups = tabManager.groups.toList()
        var created = 0
        commitGroups { created = groupBySite() }
        if (created > 0) {
            showToast(
                message = activity.resources.getQuantityString(R.plurals.tab_menu_grouped_by_site, created, created),
                actionLabel = activity.getString(R.string.action_undo),
                onAction = { undoArrangement(previousOrder, previousAssignments, previousGroups) }
            )
        } else {
            showToast(message = activity.getString(R.string.tab_menu_nothing_to_group))
        }
    }

    if (showSortDialog) {
        ModaFoxDialog(
            title = stringResource(R.string.tab_menu_sort_tabs),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { showSortDialog = false }
        ) {
            listOf(
                TabSortMode.LAST_USED to R.string.tab_sort_last_used,
                TabSortMode.SITE to R.string.tab_sort_site,
                TabSortMode.TITLE to R.string.tab_sort_title
            ).forEach { (mode, label) ->
                Text(
                    stringResource(label),
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSortDialog = false; sortTabsWithUndo(mode) }
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                )
            }
        }
    }

    var showProfilePicker by remember { mutableStateOf(false) }
    val profiles by produceState<List<org.modafox.browser.profiles.BrowserProfile>?>(null, showProfilePicker) {
        if (showProfilePicker) {
            value = withContext(Dispatchers.IO) { org.modafox.browser.profiles.ProfileRepository.all(activity) }
        }
    }
    LaunchedEffect(showProfilePicker, profiles) {
        if (showProfilePicker && profiles != null && profiles!!.isEmpty()) {
            showProfilePicker = false
            activity.startActivity(android.content.Intent(activity, org.modafox.browser.profiles.ProfilesActivity::class.java))
            dismissMenu(ensureTabIfAllClosed = false)
        }
    }
    if (showProfilePicker && !profiles.isNullOrEmpty()) {
        org.modafox.browser.profiles.ProfilePickerDialog(
            profiles = profiles.orEmpty(),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onPick = { id -> showProfilePicker = false; activity.onSwitchProfile(id); dismissMenu(ensureTabIfAllClosed = false) },
            selectedId = activity.tabManager.activeProfileId,
            onManage = {
                showProfilePicker = false
                activity.startActivity(android.content.Intent(activity, org.modafox.browser.profiles.ProfilesActivity::class.java))
                dismissMenu(ensureTabIfAllClosed = false)
            },
            onDismiss = { showProfilePicker = false }
        )
    }

    if (showRecentlyClosed) {
        RecentlyClosedSheet(activity, onDismiss = { showRecentlyClosed = false }, onReopened = { dismissMenu(ensureTabIfAllClosed = false) })
    }

    editorRequest?.let { request ->
        val usedColors = groups.map { it.color }
        val initialName = when (request) {
            is TabGroupEditorRequest.Edit -> request.group.name
            is TabGroupEditorRequest.CreateFromTabs -> remember(request) {
                suggestGroupName(request.tabIds.mapNotNull { id -> tabs.firstOrNull { it.id == id }?.url?.takeIf { url -> url.isNotEmpty() } })
            }
            is TabGroupEditorRequest.CreateWithNewTab -> ""
        }
        val initialColor = when (request) {
            is TabGroupEditorRequest.Edit -> request.group.color
            else -> TabGroupColor.next(usedColors)
        }
        TabGroupEditorDialog(
            title = stringResource(if (request is TabGroupEditorRequest.Edit) R.string.tab_group_edit_title else R.string.tab_group_new),
            positiveLabel = stringResource(if (request is TabGroupEditorRequest.Edit) R.string.action_save else R.string.tab_group_create),
            initialName = initialName,
            initialColor = initialColor,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { editorRequest = null },
            onConfirm = { name, color ->
                editorRequest = null
                when (request) {
                    is TabGroupEditorRequest.Edit -> commitGroups { updateGroup(request.group.id) { it.copy(name = name, color = color) } }
                    is TabGroupEditorRequest.CreateFromTabs -> {
                        var createdId: String? = null
                        commitGroups { createdId = createGroup(name, color, request.tabIds)?.id }
                        uiState.exitSelectionMode()
                        createdId?.let { scrollToGroupId = it }
                    }
                    is TabGroupEditorRequest.CreateWithNewTab -> {
                        activity.createTabGroupWithNewTab(name, color, request.isIncognito)
                        dismissMenu(ensureTabIfAllClosed = false)
                    }
                }
            }
        )
    }

    if (showMovePicker) {
        val selected = uiState.selectedIds.toList()
        val selectedModes = tabs.filter { it.id in selected }.map { it.isIncognito }.toSet()
        val candidates = visibleGroups(tabs, groups).filter { it.isIncognito in selectedModes }
        TabGroupPickerDialog(
            groups = candidates,
            counts = tabs.groupingBy { it.groupId ?: "" }.eachCount(),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onPick = { groupId ->
                showMovePicker = false
                commitGroups { addToGroup(selected, groupId) }
                uiState.exitSelectionMode()
                scrollToGroupId = groupId
            },
            onNewGroup = {
                showMovePicker = false
                editorRequest = TabGroupEditorRequest.CreateFromTabs(selected)
            },
            onDismiss = { showMovePicker = false }
        )
    }

    Surface(
        color = colors.background,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = backProgress.value
                if (p > 0f) {
                    val s = 1f - (p * 0.06f)
                    scaleX = s
                    scaleY = s
                    alpha = 1f - (p * 0.28f)
                    val dir = if (backSwipeEdge == 0) 1f else -1f
                    translationX = dir * p * 28.dp.toPx()
                }
            }
    ) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .then(if (hideStatusBar) Modifier else Modifier.statusBarsPadding())
            .then(if (hideSystemNavigation) Modifier else Modifier.navigationBarsPadding())
            .imePadding()
    ) {
        val metrics = remember(maxWidth) { tabMenuMetricsFor(maxWidth) }
        val columns = ((maxWidth - GridEdgePadding * 2) / CellMinWidth).toInt().coerceAtLeast(1)
        val initialIndex = remember {
            val initialModeTabs = tabs.filter { it.isIncognito == selectedIncognito }
            val renderList = buildRenderList(initialModeTabs, groups, columns, groupAsCard = true)
            val activeGroupId = initialModeTabs.firstOrNull { it.id == activeTabId }?.groupId
            val focusIndex = focusGroupId?.let { id -> renderList.indexOfFirst { it.key == groupHeaderKey(id) } } ?: -1
            val activeIndex = renderList.indexOfFirst { it is TabMenuItem.Tab && it.preview.id == activeTabId }
            val activeGroupIndex = activeGroupId?.let { id -> renderList.indexOfFirst { it.key == groupHeaderKey(id) } } ?: -1
            when {
                focusIndex >= 0 -> focusIndex
                activeIndex >= 0 -> activeIndex
                else -> activeGroupIndex.coerceAtLeast(0)
            }
        }
        val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = initialIndex)
        val dragState = remember(gridState) { TabDragState(gridState) }
        val renderList by remember(columns) {
            derivedStateOf {
                val scoped = if (selectedIncognito) tabs.filter { it.isIncognito } else tabs.filter { !it.isIncognito }
                buildRenderList(
                    scoped,
                    groups,
                    columns,
                    forceCollapsed = dragState.draggingGroupId != null,
                    groupAsCard = true
                )
            }
        }
        val dragAllowed = !uiState.selectionMode
        val draggingPreview = dragState.draggingId?.let { id -> tabs.find { it.id == id } }
        val collapsedGroupIds = groups.filter { it.collapsed }.map { it.id }.toSet()
        SideEffect {
            dragState.collapsedGroupIds = collapsedGroupIds
            dragState.columns = columns
            dragState.mergeEnabled = groupsEnabled
            dragState.groupIsTile = true
        }

        var previousMode by remember { mutableStateOf(selectedIncognito) }
        LaunchedEffect(selectedIncognito) {
            if (previousMode != selectedIncognito) {
                previousMode = selectedIncognito
                val activeIdx = renderList.indexOfFirst { it is TabMenuItem.Tab && it.preview.id == activeTabId }
                gridState.scrollToItem(activeIdx.coerceAtLeast(0))
            }
        }

        LaunchedEffect(scrollToGroupId, renderList.size) {
            val target = scrollToGroupId ?: return@LaunchedEffect
            val index = renderList.indexOfFirst { it.key == groupHeaderKey(target) }
            if (index >= 0) gridState.animateScrollToItem(index)
            scrollToGroupId = null
        }

        val haptic = LocalHapticFeedback.current

        fun orderedHoverKey(): String? = dragState.hoverKey as? String

        fun endDropIndex(others: List<TabPreview>, incognito: Boolean): Int =
            others.indexOfLast { it.isIncognito == incognito } + 1

        fun onDragMoved() {
            val draggedId = dragState.draggingId ?: return
            val dragged = tabs.find { it.id == draggedId } ?: return
            val hoverKey = orderedHoverKey() ?: return
            val others = tabs.filter { it.id != draggedId }
            var targetGroupId: String? = null
            fun sameModeGroup(groupId: String): Boolean =
                groups.any { it.id == groupId && it.isIncognito == dragged.isIncognito }
            val insertAt = when {
                hoverKey == END_DROP_KEY -> endDropIndex(others, dragged.isIncognito)
                hoverKey.startsWith("before:") -> {
                    val groupId = hoverKey.removePrefix("before:")
                    if (!sameModeGroup(groupId)) return
                    others.indexOfFirst { it.groupId == groupId }.takeIf { it >= 0 } ?: return
                }
                hoverKey.startsWith("after:") -> {
                    val groupId = hoverKey.removePrefix("after:")
                    if (!sameModeGroup(groupId)) return
                    (others.indexOfLast { it.groupId == groupId }.takeIf { it >= 0 } ?: return) + 1
                }
                hoverKey.startsWith("tabBefore:") || hoverKey.startsWith("tabAfter:") -> {
                    val after = hoverKey.startsWith("tabAfter:")
                    val targetId = hoverKey.substringAfter(':')
                    val target = others.find { it.id == targetId } ?: return
                    if (target.isIncognito != dragged.isIncognito) return
                    targetGroupId = target.groupId
                    others.indexOf(target) + if (after) 1 else 0
                }
                else -> return
            }
            val arranged = others.toMutableList().apply { add(insertAt.coerceIn(0, size), dragged.copy(groupId = targetGroupId)) }
            if (arranged.map { it.id to it.groupId } != tabs.map { it.id to it.groupId }) {
                tabs.clear()
                tabs.addAll(arranged)
            }
        }

        fun commitDrag() {
            val draggedId = dragState.draggingId
            val dropKey = dragState.hoverKey
            dragState.end()
            if (draggedId == null) return
            val dragged = tabs.find { it.id == draggedId }
            val mergeTarget = mergeTargetTabId(dropKey)?.let { id -> tabs.find { it.id == id } }
                ?.takeIf { groupsEnabled && dragged != null && canMergeTabs(dragged, it) }
            val dropGroupId = dropTargetGroupId(dropKey) ?: mergeTarget?.groupId
            val previousOrder = tabManager.tabs.map { it.id }
            val previousAssignments = tabManager.tabs.associate { it.id to it.groupId }
            val previousGroups = tabManager.groups.toList()
            val orderedIds = tabs.map { it.id }
            val assignments = tabs.associate { it.id to it.groupId }
            var createdGroupId: String? = null
            commitGroups {
                applyArrangement(orderedIds, assignments)
                if (dropGroupId != null) {
                    addToGroup(listOf(draggedId), dropGroupId)
                } else if (mergeTarget != null && dragged != null) {
                    createdGroupId = createGroup(
                        suggestGroupName(listOf(mergeTarget.url, dragged.url).filter { it.isNotEmpty() }),
                        TabGroupColor.next(groups.map { it.color }),
                        listOf(mergeTarget.id, draggedId)
                    )?.id
                }
            }
            val newGroupId = createdGroupId
            if (newGroupId != null) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scrollToGroupId = newGroupId
                showToast(
                    message = activity.getString(R.string.tab_group_created_message),
                    actionLabel = activity.getString(R.string.action_undo),
                    onAction = {
                        commitGroups {
                            previousGroups.forEach { restoreGroup(it) }
                            val currentIds = this.tabs.map { it.id }
                            val currentSet = currentIds.toSet()
                            val previousSet = previousOrder.toSet()
                            applyArrangement(previousOrder.filter { it in currentSet } + currentIds.filter { it !in previousSet }, previousAssignments)
                        }
                    },
                    secondaryActionLabel = activity.getString(R.string.action_edit),
                    onSecondaryAction = { tabManager.group(newGroupId)?.let { editorRequest = TabGroupEditorRequest.Edit(it) } }
                )
            } else if (dropGroupId != null && tabManager.group(dropGroupId)?.collapsed == true) {
                scrollToGroupId = dropGroupId
            }
        }

        fun onGroupDragMoved() {
            val groupId = dragState.draggingGroupId ?: return
            val group = groups.find { it.id == groupId } ?: return
            val hoverKey = orderedHoverKey() ?: return
            val members = tabs.filter { it.groupId == groupId }
            if (members.isEmpty()) return
            val others = tabs.filter { it.groupId != groupId }
            val insertAt = when {
                hoverKey == END_DROP_KEY -> endDropIndex(others, group.isIncognito)
                hoverKey.startsWith("before:") -> {
                    val targetId = hoverKey.removePrefix("before:")
                    others.indexOfFirst { it.groupId == targetId && it.isIncognito == group.isIncognito }.takeIf { it >= 0 } ?: return
                }
                hoverKey.startsWith("after:") -> {
                    val targetId = hoverKey.removePrefix("after:")
                    (others.indexOfLast { it.groupId == targetId && it.isIncognito == group.isIncognito }.takeIf { it >= 0 } ?: return) + 1
                }
                hoverKey.startsWith("tabBefore:") || hoverKey.startsWith("tabAfter:") -> {
                    val targetId = hoverKey.substringAfter(':')
                    val target = others.find { it.id == targetId } ?: return
                    if (target.isIncognito != group.isIncognito || target.groupId != null) return
                    others.indexOf(target) + if (hoverKey.startsWith("tabAfter:")) 1 else 0
                }
                else -> return
            }
            val arranged = others.toMutableList().apply { addAll(insertAt.coerceIn(0, size), members) }
            if (arranged.map { it.id } != tabs.map { it.id }) {
                tabs.clear()
                tabs.addAll(arranged)
            }
        }

        fun commitGroupDrag() {
            val groupId = dragState.draggingGroupId
            dragState.end()
            if (groupId == null) return
            val orderedIds = tabs.map { it.id }
            val assignments = tabs.associate { it.id to it.groupId }
            commitGroups { applyArrangement(orderedIds, assignments) }
            scrollToGroupId = groupId
        }

        val autoScrollEdgePx = with(density) { 72.dp.toPx() }
        val autoScrollMaxStepPx = with(density) { 20.dp.toPx() }
        LaunchedEffect(dragState.active) {
            if (!dragState.active) return@LaunchedEffect
            while (dragState.active) {
                withFrameNanos { }
                val step = dragState.autoScrollStep(autoScrollEdgePx, autoScrollMaxStepPx)
                if (step != 0f && gridState.scrollBy(step) != 0f) {
                    dragState.drag(Offset.Zero)
                    if (dragState.draggingGroupId != null) onGroupDragMoved() else onDragMoved()
                }
            }
        }

        LaunchedEffect(dragState.hoverKey) {
            val key = dragState.hoverKey as? String ?: return@LaunchedEffect
            val isDropZone = key.startsWith("group:") || key.startsWith("chip:") || key.startsWith("before:") ||
                key.startsWith("after:") || key.startsWith("merge:") || key == END_DROP_KEY
            if (dragState.active && isDropZone) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }

        fun cancelDrag() {
            dragState.end()
            syncFromManager()
        }

        fun Modifier.longPressDrag(
            originKey: String,
            isLifted: () -> Boolean,
            onLift: (Offset) -> Unit,
            onMove: () -> Unit,
            onDrop: () -> Unit,
            onLongPress: () -> Unit
        ): Modifier = onGloballyPositioned { dragState.handleOrigins[originKey] = it.positionInRoot() }
            .pointerInput(originKey) {
                var touchStart = Offset.Zero
                var pending = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        touchStart = offset
                        pending = Offset.Zero
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        if (isLifted()) {
                            dragState.drag(amount)
                            onMove()
                        } else {
                            pending += amount
                            if (pending.getDistance() > viewConfiguration.touchSlop) {
                                onLift(touchStart)
                                if (isLifted()) {
                                    dragState.drag(pending)
                                    onMove()
                                }
                            }
                        }
                    },
                    onDragEnd = { if (isLifted()) onDrop() else onLongPress() },
                    onDragCancel = { if (isLifted()) cancelDrag() }
                )
            }

        val topBar: @Composable () -> Unit = {
            TabMenuTopBar(
                metrics = metrics,
                normalCount = normalTabs.size,
                selectedIncognito = selectedIncognito,
                onSelectMode = { incognito ->
                    if (selectedIncognito != incognito) {
                        activeToast = null
                        selectedIncognito = incognito
                        if (uiState.selectionMode) uiState.exitSelectionMode()
                    }
                },
                selectionMode = uiState.selectionMode,
                selectedCount = uiState.selectedIds.size,
                onExitSelectionMode = { uiState.exitSelectionMode() },
                groupsEnabled = groupsEnabled,
                onOpenSearch = if (!incognitoLocked) ({
                    activeToast = null
                    activity.openSearchOverlayForNewTab(
                        isBottom = activity.uiState.addressBarPosition == AddressBarPosition.BOTTOM,
                        isIncognito = selectedIncognito
                    )
                    onDismiss()
                }) else null,
                onSortTabs = if (!incognitoLocked && modeTabs.size >= 2) ({ showSortDialog = true }) else null,
                onGroupBySite = if (!incognitoLocked && groupsEnabled && modeTabs.size >= 2) ({ groupBySiteWithUndo() }) else null,
                onRecentlyClosed = { showRecentlyClosed = true },
                onToggleSelectionMode = if (!incognitoLocked && modeTabs.isNotEmpty()) ({ uiState.selectionMode = true }) else null,
                onSelectAll = {
                    uiState.selectAll(modeTabs.map { it.id })
                },
                onInvertSelection = {
                    uiState.invertSelection(modeTabs.map { it.id })
                },
                onSuspendSelected = if (!selectedIncognito && uiState.selectedIds.any { it != activeTabId }) ({
                    val count = activity.suspendTabs(uiState.selectedIds.toList())
                    uiState.exitSelectionMode()
                    syncFromManager()
                    showToast(
                        if (count > 0) activity.resources.getQuantityString(R.plurals.tab_menu_suspended_tabs, count, count)
                        else activity.getString(R.string.tab_menu_nothing_to_suspend)
                    )
                }) else null,
                onDeleteSelected = if (uiState.selectedIds.isNotEmpty()) ({
                    closeTabs(uiState.selectedIds.toList())
                    uiState.exitSelectionMode()
                }) else null,
                onSuspendBackgroundTabs = if (!selectedIncognito && modeTabs.any { it.id != activeTabId && !it.isSuspended }) ({
                    val count = activity.suspendBackgroundTabs()
                    syncFromManager()
                    showToast(
                        if (count > 0) activity.resources.getQuantityString(R.plurals.tab_menu_suspended_tabs, count, count)
                        else activity.getString(R.string.tab_menu_nothing_to_suspend)
                    )
                }) else null,
                onNewTab = { activity.onNewTab(); dismissMenu(ensureTabIfAllClosed = false) },
                onNewIncognitoTab = { activity.onNewIncognitoTab(); dismissMenu(ensureTabIfAllClosed = false) },
                onNewTabGroup = if (groupsEnabled && !incognitoLocked) ({ editorRequest = TabGroupEditorRequest.CreateWithNewTab(selectedIncognito) }) else null,
                onNewProfileTab = { showProfilePicker = true },
                onCloseAllTabs = if (!incognitoLocked && modeTabs.any { !it.isPinned }) ({
                    requestCloseAllTabs(modeTabs.filter { !it.isPinned }.map { it.id }, selectedIncognito)
                }) else null
            )
        }

        var bottomBarHeightPx by remember { mutableIntStateOf(0) }

        Column(Modifier.fillMaxSize()) {
            topBar()

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onGloballyPositioned { dragState.gridOriginInRoot = it.positionInRoot() }
            ) {
                if (incognitoLocked) {
                    org.modafox.browser.privacy.IncognitoLockOverlay(
                        activity = activity,
                        showSwitchToNormal = false,
                        useIncognitoStyling = true,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (modeTabs.isEmpty()) {
                    TabMenuEmptyState(
                        isIncognito = selectedIncognito,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(GridEdgePadding),
                        verticalArrangement = Arrangement.Top
                    ) {
                        items(
                            items = renderList,
                            key = { it.key },
                            span = { item -> if (item.fullSpan) GridItemSpan(maxLineSpan) else GridItemSpan(1) },
                            contentType = { it::class }
                        ) { item ->
                            AnimatedGridItem {
                                when (item) {
                                    is TabMenuItem.SectionHeader -> TabMenuSectionHeader(
                                        isIncognitoSection = item.isIncognitoSection,
                                        modifier = Modifier.padding(horizontal = CellPadding)
                                    )
                                    is TabMenuItem.GroupHeader -> {
                                        val group = item.group
                                        val groupTabIds = item.tabs.map { it.id }
                                        val isDraggingGroup = dragState.draggingGroupId == group.id
                                        val pinnableContainer = LocalPinnableContainer.current
                                        DisposableEffect(isDraggingGroup) {
                                            val pinHandle = if (isDraggingGroup) pinnableContainer?.pin() else null
                                            onDispose { pinHandle?.release() }
                                        }
                                        val headerAlpha = animateFloatAsState(if (isDraggingGroup) 0.25f else 1f, label = "groupGhostAlpha")
                                        TabGroupHeader(
                                            group = group,
                                            tabs = item.tabs,
                                            containsActive = groupTabIds.contains(activeTabId),
                                            highlighted = dragState.draggingId != null && dropTargetGroupId(dragState.hoverKey) == group.id,
                                            selectionMode = uiState.selectionMode,
                                            allSelected = groupTabIds.isNotEmpty() && groupTabIds.all { uiState.selectedIds.contains(it) },
                                            onToggleCollapsed = { toggleCollapsed(group) },
                                            onLongPress = { uiState.setSelected(groupTabIds, true) },
                                            onToggleSelection = {
                                                uiState.setSelected(groupTabIds, !groupTabIds.all { uiState.selectedIds.contains(it) })
                                            },
                                            onNewTab = { activity.openNewTabInGroup(group.id); dismissMenu(ensureTabIfAllClosed = false) },
                                            onEdit = { editorRequest = TabGroupEditorRequest.Edit(group) },
                                            onSelectTabs = { uiState.setSelected(groupTabIds, true) },
                                            onUngroup = { commitGroups { ungroup(group.id) } },
                                            onCloseGroup = {
                                                closeTabs(
                                                    groupTabIds,
                                                    activity.getString(R.string.tab_group_closed_message, group.name.ifBlank { activity.getString(R.string.tab_group_untitled) })
                                                )
                                            },
                                            modifier = Modifier
                                                .padding(top = 6.dp, bottom = if (group.collapsed) 6.dp else 0.dp)
                                                .graphicsLayer { alpha = headerAlpha.value },
                                            dragHandleModifier = Modifier
                                                .onGloballyPositioned { dragState.handleOrigins[groupHeaderKey(group.id)] = it.positionInRoot() }
                                                .pointerInput(group.id) {
                                                    detectDragGestures(
                                                        onDragStart = { offset -> dragState.startGroup(group.id, offset) },
                                                        onDrag = { change, amount -> change.consume(); dragState.drag(amount); onGroupDragMoved() },
                                                        onDragEnd = { commitGroupDrag() },
                                                        onDragCancel = { cancelDrag() }
                                                    )
                                                },
                                            longPressDragModifier = if (dragAllowed) {
                                                val groupId = group.id
                                                Modifier.longPressDrag(
                                                    originKey = groupCardOriginKey(groupId),
                                                    isLifted = { dragState.draggingGroupId == groupId },
                                                    onLift = { offset -> dragState.startGroup(groupId, offset, groupCardOriginKey(groupId)) },
                                                    onMove = { onGroupDragMoved() },
                                                    onDrop = { commitGroupDrag() },
                                                    onLongPress = { uiState.setSelected(tabs.filter { it.groupId == groupId }.map { it.id }, true) }
                                                )
                                            } else {
                                                null
                                            }
                                        )
                                    }
                                    is TabMenuItem.GroupCard -> {
                                        val group = item.group
                                        val groupTabIds = item.tabs.map { it.id }
                                        val isDraggingGroup = dragState.draggingGroupId == group.id
                                        val pinnableContainer = LocalPinnableContainer.current
                                        DisposableEffect(isDraggingGroup) {
                                            val pinHandle = if (isDraggingGroup) pinnableContainer?.pin() else null
                                            onDispose { pinHandle?.release() }
                                        }
                                        val cardAlpha = animateFloatAsState(if (isDraggingGroup) 0.25f else 1f, label = "groupCardGhostAlpha")
                                        Box(Modifier.fillMaxWidth().padding(CellPadding)) {
                                            TabGroupCard(
                                                group = group,
                                                tabs = item.tabs,
                                                containsActive = groupTabIds.contains(activeTabId),
                                                highlighted = dragState.draggingId != null && dropTargetGroupId(dragState.hoverKey) == group.id,
                                                selectionMode = uiState.selectionMode,
                                                allSelected = groupTabIds.isNotEmpty() && groupTabIds.all { uiState.selectedIds.contains(it) },
                                                metrics = metrics,
                                                onOpenGroup = { openGroupId = group.id },
                                                onLongPress = { uiState.setSelected(groupTabIds, true) },
                                                onToggleSelection = {
                                                    uiState.setSelected(groupTabIds, !groupTabIds.all { uiState.selectedIds.contains(it) })
                                                },
                                                onNewTab = { activity.openNewTabInGroup(group.id); dismissMenu(ensureTabIfAllClosed = false) },
                                                onEdit = { editorRequest = TabGroupEditorRequest.Edit(group) },
                                                onSelectTabs = { uiState.setSelected(groupTabIds, true) },
                                                onUngroup = { commitGroups { ungroup(group.id) } },
                                                onCloseGroup = {
                                                    closeTabs(
                                                        groupTabIds,
                                                        activity.getString(R.string.tab_group_closed_message, group.name.ifBlank { activity.getString(R.string.tab_group_untitled) })
                                                    )
                                                },
                                                modifier = Modifier.graphicsLayer { alpha = cardAlpha.value },
                                                longPressDragModifier = if (dragAllowed) {
                                                    val groupId = group.id
                                                    Modifier.longPressDrag(
                                                        originKey = groupCardOriginKey(groupId),
                                                        isLifted = { dragState.draggingGroupId == groupId },
                                                        onLift = { offset -> dragState.startGroup(groupId, offset, groupCardOriginKey(groupId)) },
                                                        onMove = { onGroupDragMoved() },
                                                        onDrop = { commitGroupDrag() },
                                                        onLongPress = { uiState.setSelected(tabs.filter { it.groupId == groupId }.map { it.id }, true) }
                                                    )
                                                } else {
                                                    null
                                                }
                                            )
                                        }
                                    }
                                    is TabMenuItem.GroupFiller -> Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .background(tabGroupTint(item.group.color, colors.isLight))
                                            .padding(CellPadding)
                                    ) {
                                        Spacer(Modifier.fillMaxWidth().aspectRatio(TabMenuCardAspectRatio))
                                    }
                                    is TabMenuItem.GroupFooter -> Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 6.dp)
                                            .height(10.dp)
                                            .background(
                                                tabGroupTint(item.group.color, colors.isLight),
                                                RoundedCornerShape(bottomStart = GroupCorner, bottomEnd = GroupCorner)
                                            )
                                    )
                                    is TabMenuItem.Tab -> {
                                        val preview = item.preview
                                        val isDragging = dragState.draggingId == preview.id
                                        val pinnableContainer = LocalPinnableContainer.current
                                        DisposableEffect(isDragging) {
                                            val pinHandle = if (isDragging) pinnableContainer?.pin() else null
                                            onDispose { pinHandle?.release() }
                                        }
                                        val ghostAlpha = animateFloatAsState(if (isDragging) 0.25f else 1f, label = "ghostAlpha")
                                        val mergeHighlighted = draggingPreview != null &&
                                            mergeTargetTabId(dragState.hoverKey) == preview.id &&
                                            canMergeTabs(draggingPreview, preview)
                                        val cardDragModifier = if (dragAllowed) {
                                            val tabId = preview.id
                                            Modifier.longPressDrag(
                                                originKey = tabCardOriginKey(tabId),
                                                isLifted = { dragState.draggingId == tabId },
                                                onLift = { offset -> dragState.start(tabId, offset, tabCardOriginKey(tabId)) },
                                                onMove = { onDragMoved() },
                                                onDrop = { commitDrag() },
                                                onLongPress = { uiState.enterSelectionMode(tabId) }
                                            )
                                        } else {
                                            null
                                        }
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .then(item.group?.let { Modifier.background(tabGroupTint(it.color, colors.isLight)) } ?: Modifier)
                                                .padding(CellPadding)
                                        ) {
                                            SwipeToCloseContainer(
                                                enabled = !uiState.selectionMode && !dragState.active,
                                                onClose = { closeTabs(listOf(preview.id)) }
                                            ) {
                                                val thumbnail = rememberTabThumbnail(preview)
                                                TabMenuCard(
                                                    preview = preview,
                                                    isActive = preview.id == activeTabId,
                                                    thumbnail = thumbnail,
                                                    selectionMode = uiState.selectionMode,
                                                    selected = uiState.selectedIds.contains(preview.id),
                                                    onOpen = { openTab(preview.id) },
                                                    onEnterSelection = { uiState.enterSelectionMode(preview.id) },
                                                    onToggleSelect = { uiState.toggleSelected(preview.id) },
                                                    onClose = { closeTabs(listOf(preview.id)) },
                                                    metrics = metrics,
                                                    onToggleMute = { activity.toggleTabMute(preview.id) },
                                                    mergeHighlighted = mergeHighlighted,
                                                    longPressDragModifier = cardDragModifier,
                                                    modifier = Modifier.graphicsLayer { alpha = ghostAlpha.value }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val gridEdgePx = with(density) { GridEdgePadding.toPx() }
                    val draggedPreview = draggingPreview
                    if (draggedPreview != null) {
                        val cardWidth = with(density) { dragState.originSize.width.toDp() }
                        val cardHeight = with(density) { dragState.originSize.height.toDp() }
                        var lifted by remember(draggedPreview.id) { mutableStateOf(false) }
                        LaunchedEffect(draggedPreview.id) { lifted = true }
                        val liftScale = animateFloatAsState(if (lifted) 1.06f else 1f, animationSpec = spring(dampingRatio = 0.55f), label = "dragLiftScale")
                        Box(
                            Modifier
                                .size(cardWidth, cardHeight)
                                .padding(CellPadding)
                                .graphicsLayer {
                                    translationX = dragState.originOffset.x + dragState.dragOffset.x + gridEdgePx
                                    translationY = dragState.originOffset.y + dragState.dragOffset.y + gridEdgePx
                                    scaleX = liftScale.value
                                    scaleY = liftScale.value
                                    shadowElevation = 12.dp.toPx()
                                    shape = TabCardDragShape
                                    clip = false
                                }
                                .zIndex(10f)
                        ) {
                            val thumbnail = rememberTabThumbnail(draggedPreview)
                            TabMenuCard(
                                preview = draggedPreview,
                                isActive = draggedPreview.id == activeTabId,
                                thumbnail = thumbnail,
                                selectionMode = false,
                                selected = false,
                                onOpen = {},
                                onEnterSelection = {},
                                onToggleSelect = {},
                                onClose = {},
                                metrics = metrics
                            )
                        }
                    }

                    val draggedGroup = dragState.draggingGroupId?.let { id -> groups.find { it.id == id } }
                    if (draggedGroup != null) {
                        val members = remember(tabs, draggedGroup.id) { tabs.filter { it.groupId == draggedGroup.id } }
                        val headerWidth = with(density) { dragState.originSize.width.toDp() }
                        val headerHeight = with(density) { dragState.originSize.height.toDp() }
                        var groupLifted by remember(draggedGroup.id) { mutableStateOf(false) }
                        LaunchedEffect(draggedGroup.id) { groupLifted = true }
                        val liftScale = animateFloatAsState(if (groupLifted) 1.04f else 1f, animationSpec = spring(dampingRatio = 0.55f), label = "groupDragLiftScale")
                        Box(
                            Modifier
                                .size(headerWidth, headerHeight)
                                .padding(CellPadding)
                                .graphicsLayer {
                                    translationX = dragState.originOffset.x + dragState.dragOffset.x + gridEdgePx
                                    translationY = dragState.originOffset.y + dragState.dragOffset.y + gridEdgePx
                                    scaleX = liftScale.value
                                    scaleY = liftScale.value
                                    shadowElevation = 12.dp.toPx()
                                    shape = TabCardDragShape
                                    clip = false
                                }
                                .zIndex(10f)
                        ) {
                            TabGroupCard(
                                group = draggedGroup,
                                tabs = members,
                                containsActive = members.any { it.id == activeTabId },
                                highlighted = false,
                                selectionMode = false,
                                allSelected = false,
                                metrics = metrics,
                                onOpenGroup = {},
                                onLongPress = {},
                                onToggleSelection = {},
                                onNewTab = {},
                                onEdit = {},
                                onSelectTabs = {},
                                onUngroup = {},
                                onCloseGroup = {}
                            )
                        }
                    }
                }
            }

            if (!incognitoLocked) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.background.copy(alpha = 0.96f))
                        .onGloballyPositioned { bottomBarHeightPx = it.size.height }
                ) {
                    AnimatedContent(
                        targetState = uiState.selectionMode,
                        transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                        label = "tabMenuBottomBar"
                    ) { inSelectionMode ->
                        if (inSelectionMode) {
                            val selectedIds = uiState.selectedIds.toList()
                            val selectedTabs = tabs.filter { it.id in selectedIds }
                            val allPinned = selectedTabs.isNotEmpty() && selectedTabs.all { it.isPinned }
                            TabSelectionActionBar(
                                hasSelection = selectedIds.isNotEmpty(),
                                canUngroup = selectedTabs.any { it.groupId != null },
                                allPinned = allPinned,
                                groupsEnabled = groupsEnabled,
                                onGroup = { editorRequest = TabGroupEditorRequest.CreateFromTabs(selectedIds) },
                                onMove = { showMovePicker = true },
                                onUngroup = {
                                    commitGroups { removeFromGroup(selectedIds) }
                                    uiState.exitSelectionMode()
                                },
                                onTogglePin = {
                                    commitGroups { setPinned(selectedIds, !allPinned) }
                                    uiState.exitSelectionMode()
                                },
                                onClose = {
                                    closeTabs(selectedIds)
                                    uiState.exitSelectionMode()
                                }
                            )
                        } else {
                            val closeableIds = modeTabs.filter { !it.isPinned }.map { it.id }
                            TabMenuBottomBar(
                                isIncognitoMode = selectedIncognito,
                                canCloseAll = closeableIds.isNotEmpty(),
                                onDeleteBrowsingData = {
                                    activity.startActivity(
                                        android.content.Intent(activity, org.modafox.browser.privacy.DeleteBrowsingDataActivity::class.java)
                                    )
                                },
                                onNewTab = {
                                    if (selectedIncognito) activity.onNewIncognitoTab() else activity.onNewTab()
                                    dismissMenu(ensureTabIfAllClosed = false)
                                },
                                onCloseAll = { requestCloseAllTabs(closeableIds, selectedIncognito) },
                                metrics = metrics
                            )
                        }
                    }
                }
            }
        }

        val activeModalGroup = openGroupId?.let { id -> groups.firstOrNull { it.id == id } }
        val activeModalTabs by remember {
            derivedStateOf {
                openGroupId?.let { id -> tabs.filter { it.groupId == id } }.orEmpty()
            }
        }
        LaunchedEffect(openGroupId, activeModalGroup, activeModalTabs.size) {
            if (openGroupId != null && (activeModalGroup == null || activeModalTabs.isEmpty())) {
                openGroupId = null
            }
        }
        AnimatedVisibility(
            visible = !incognitoLocked && activeModalGroup != null && activeModalTabs.isNotEmpty(),
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize().zIndex(20f)
        ) {
            val modalGroup = activeModalGroup ?: return@AnimatedVisibility
            TabGroupModal(
                group = modalGroup,
                tabs = activeModalTabs,
                activeTabId = activeTabId,
                columns = columns.coerceAtLeast(2),
                metrics = metrics,
                onDismiss = { openGroupId = null },
                onRename = { newName ->
                    commitGroups { updateGroup(modalGroup.id) { it.copy(name = newName) } }
                },
                onChangeColor = { newColor ->
                    commitGroups { updateGroup(modalGroup.id) { it.copy(color = newColor) } }
                },
                onNewTab = {
                    openGroupId = null
                    activity.openNewTabInGroup(modalGroup.id)
                    dismissMenu(ensureTabIfAllClosed = false)
                },
                onOpenTab = { tabId ->
                    openGroupId = null
                    openTab(tabId)
                },
                onCloseTab = { tabId -> closeTabs(listOf(tabId)) },
                onLongPressTab = { tabId ->
                    openGroupId = null
                    uiState.enterSelectionMode(tabId)
                },
                onToggleMute = { tabId -> activity.toggleTabMute(tabId) },
                onEdit = { editorRequest = TabGroupEditorRequest.Edit(modalGroup) },
                onSelectTabs = {
                    openGroupId = null
                    uiState.setSelected(activeModalTabs.map { it.id }, true)
                },
                onUngroup = {
                    openGroupId = null
                    commitGroups { ungroup(modalGroup.id) }
                },
                onCloseGroup = {
                    openGroupId = null
                    closeTabs(
                        activeModalTabs.map { it.id },
                        activity.getString(R.string.tab_group_closed_message, modalGroup.name.ifBlank { activity.getString(R.string.tab_group_untitled) })
                    )
                }
            )
        }
        val modalVisible = activeModalGroup != null && activeModalTabs.isNotEmpty()
        val toastBottomPadding = if (modalVisible) {
            42.dp
        } else {
            with(density) { bottomBarHeightPx.toDp() } + 10.dp
        }
        TabMenuToastHost(
            toast = activeToast,
            onDismiss = { activeToast = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(30f)
                .padding(start = 16.dp, end = 16.dp, bottom = toastBottomPadding)
        )
        closeAllRequest?.let { (ids, isIncognito) ->
            CloseAllTabsDialog(
                count = ids.size,
                isIncognito = isIncognito,
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = { closeAllRequest = null },
                onConfirm = { closeTabs(ids) }
            )
        }
    }
    }
}

private val TabCardDragShape = RoundedCornerShape(18.dp)

@Composable
private fun LazyGridItemScope.AnimatedGridItem(content: @Composable () -> Unit) {
    Box(
        Modifier.animateItem(
            fadeInSpec = tween(220),
            placementSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
            fadeOutSpec = tween(150)
        )
    ) {
        content()
    }
}

@Composable
private fun TabMenuTopBar(
    metrics: TabMenuMetrics,
    normalCount: Int,
    selectedIncognito: Boolean,
    onSelectMode: (Boolean) -> Unit,
    selectionMode: Boolean,
    selectedCount: Int,
    onExitSelectionMode: () -> Unit,
    groupsEnabled: Boolean,
    onOpenSearch: (() -> Unit)?,
    onSortTabs: (() -> Unit)?,
    onGroupBySite: (() -> Unit)?,
    onRecentlyClosed: () -> Unit,
    onToggleSelectionMode: (() -> Unit)?,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onSuspendSelected: (() -> Unit)?,
    onDeleteSelected: (() -> Unit)?,
    onSuspendBackgroundTabs: (() -> Unit)?,
    onNewTab: () -> Unit,
    onNewIncognitoTab: () -> Unit,
    onNewTabGroup: (() -> Unit)?,
    onNewProfileTab: () -> Unit,
    onCloseAllTabs: (() -> Unit)?
) {
    val colors = LocalModaFoxColors.current
    var overflowMenuExpanded by remember { mutableStateOf(false) }

    AnimatedContent(
        targetState = selectionMode,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
        label = "tabMenuTopBar"
    ) { inSelectionMode ->
        if (inSelectionMode) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(metrics.topBarHeight)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onExitSelectionMode, modifier = Modifier.size(metrics.topIconButtonSize)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = colors.onSurface,
                        modifier = Modifier.size(metrics.topOverflowIconSize)
                    )
                }
                Text(
                    pluralStringResource(R.plurals.tab_menu_selected_count, selectedCount, selectedCount),
                    color = colors.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 6.dp)
                )
                Box {
                    IconButton(onClick = { overflowMenuExpanded = true }, modifier = Modifier.size(metrics.topIconButtonSize)) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.tab_menu_overflow_desc),
                            tint = colors.onSurface,
                            modifier = Modifier.size(metrics.topOverflowIconSize)
                        )
                    }
                    TabSelectionOverflowMenu(
                        expanded = overflowMenuExpanded,
                        onDismiss = { overflowMenuExpanded = false },
                        onSelectAll = onSelectAll,
                        onInvertSelection = onInvertSelection,
                        onSuspendSelected = onSuspendSelected,
                        onDeleteSelected = onDeleteSelected,
                        isIncognito = selectedIncognito
                    )
                }
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(metrics.topBarHeight)
                    .padding(horizontal = 10.dp)
            ) {
                if (onOpenSearch != null) {
                    IconButton(
                        onClick = onOpenSearch,
                        modifier = Modifier.align(Alignment.CenterStart).size(metrics.topIconButtonSize)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_tab_menu_search),
                            contentDescription = stringResource(R.string.pref_category_search),
                            tint = colors.onSurface,
                            modifier = Modifier.size(metrics.topSearchIconSize)
                        )
                    }
                }

                TabModeSwitch(
                    normalCount = normalCount,
                    selectedIncognito = selectedIncognito,
                    onSelectMode = onSelectMode,
                    metrics = metrics,
                    modifier = Modifier.align(Alignment.Center)
                )

                Box(Modifier.align(Alignment.CenterEnd)) {
                    IconButton(
                        onClick = { overflowMenuExpanded = true },
                        modifier = Modifier.size(metrics.topIconButtonSize)
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.tab_menu_overflow_desc),
                            tint = colors.onSurface,
                            modifier = Modifier.size(metrics.topOverflowIconSize)
                        )
                    }
                    TabMenuOverflowMenu(
                        expanded = overflowMenuExpanded,
                        onDismiss = { overflowMenuExpanded = false },
                        onNewTab = onNewTab,
                        onNewIncognitoTab = onNewIncognitoTab,
                        onCloseAllTabs = onCloseAllTabs,
                        onSelectTabs = onToggleSelectionMode,
                        showProfileTab = org.modafox.browser.profiles.WebProfiles.isSupported(),
                        onNewProfileTab = onNewProfileTab,
                        onNewTabGroup = onNewTabGroup,
                        onSortTabs = onSortTabs,
                        onGroupBySite = onGroupBySite,
                        onRecentlyClosed = onRecentlyClosed,
                        onSuspendBackgroundTabs = onSuspendBackgroundTabs,
                        isIncognito = selectedIncognito
                    )
                }
            }
        }
    }
}
