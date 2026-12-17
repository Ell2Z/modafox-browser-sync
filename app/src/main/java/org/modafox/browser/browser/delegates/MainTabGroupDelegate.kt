package org.modafox.browser.browser.delegates

import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.home.isModaFoxHomeUrl
import org.modafox.browser.profiles.ProfileRepository
import org.modafox.browser.profiles.WebProfiles
import org.modafox.browser.tabs.BrowserTab
import org.modafox.browser.tabs.ClosedTab
import org.modafox.browser.tabs.TabGroup
import org.modafox.browser.tabs.TabGroupBarState
import org.modafox.browser.tabs.TabGroupPrefs
import org.modafox.browser.tabs.TabSessionManager
import org.modafox.browser.ui.UNDO_SNACKBAR_TIMEOUT_MS
import org.modafox.browser.ui.showModaFoxSnackbar

private data class ClosedTabSnapshot(
    val url: String,
    val title: String,
    val isIncognito: Boolean,
    val profileId: String,
    val groupId: String?,
    val index: Int,
    val isPinned: Boolean = false,
    val wasActive: Boolean = false
)

internal fun MainActivity.closedTabDisplayTitle(tab: BrowserTab): String {
    val rawTitle = tab.title.trim()
    val newTabLabel = getString(R.string.new_tab)
    val rawUrl = (tab.pendingUrl ?: tab.webView.url ?: tab.url).trim()
    val meaningfulUrl = rawUrl.takeUnless {
        it.isEmpty() || it.equals("about:blank", ignoreCase = true) || isModaFoxHomeUrl(it)
    }
    return when {
        rawTitle.isNotBlank() && !rawTitle.equals("New Tab", ignoreCase = true) && !rawTitle.equals(newTabLabel, ignoreCase = true) -> rawTitle
        meaningfulUrl != null -> runCatching { android.net.Uri.parse(meaningfulUrl).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: meaningfulUrl
        else -> newTabLabel
    }
}

private fun MainActivity.closedTabsToastMessage(targets: List<BrowserTab>, customMessage: String?): String = when {
    customMessage != null -> customMessage
    targets.size == 1 -> getString(R.string.tab_closed_toast, closedTabDisplayTitle(targets.first()))
    else -> resources.getQuantityString(R.plurals.tab_menu_closed_tabs, targets.size, targets.size)
}

internal fun MainActivity.refreshTabGroupBar() {
    val active = tabManager.activeTab
    val group = tabManager.groupOf(active)
    if (active == null || group == null || tabManager.isGhostTab(active)) {
        uiState.tabGroupBar = null
        return
    }
    val members = tabManager.previews().filter { it.groupId == group.id }
    uiState.tabGroupBar = TabGroupBarState(group, members, active.id)
}

internal fun MainActivity.applyTabGroupsSetting() {
    if (TabGroupPrefs.isEnabled(prefs) || tabManager.groups.isEmpty()) {
        updateTabCount()
        return
    }
    tabManager.removeFromGroup(tabManager.tabs.filter { it.groupId != null }.map { it.id })
    tabManager.groups.clear()
    uiState.tabMenuFocusGroupId = null
    onTabGroupsChanged()
}

internal fun MainActivity.onTabGroupsChanged() {
    updateTabCount()
    saveTabs()
    uiState.tabsRevision++
}

internal fun MainActivity.openNewTabInGroup(groupId: String) {
    val group = tabManager.group(groupId) ?: return
    val profileId = tabManager.tabsInGroup(groupId).lastOrNull()?.takeIf { !it.isIncognito }?.profileId
    openNewTab(isIncognito = group.isIncognito, profileId = profileId, groupId = groupId)
    onTabGroupsChanged()
}

internal fun MainActivity.createTabGroupWithNewTab(name: String, color: Int, isIncognito: Boolean = false) {
    openNewTab(isIncognito = isIncognito)
    val tabId = tabManager.activeTab?.id ?: return
    tabManager.createGroup(name, color, listOf(tabId))
    onTabGroupsChanged()
}

internal fun MainActivity.closeTabsWithUndo(
    ids: List<String>,
    message: String? = null,
    onUndoPrompt: ((message: String, onUndo: () -> Unit) -> Unit)? = null
) {
    val targets = ids.distinct().mapNotNull { id -> tabManager.tabs.firstOrNull { it.id == id } }
    if (targets.isEmpty()) return
    val previousActiveId = tabManager.activeTab?.id
    val allowEmpty = uiState.tabSwitcherOpen
    val closingAll = !allowEmpty && targets.map { it.id }.toSet().containsAll(tabManager.previews().map { it.id })
    val toastMessage = closedTabsToastMessage(targets, message)
    val snapshots = targets
        .filter { !it.isRefreshLinkTab && !tabManager.isGhostTab(it) }
        .map { tab ->
            val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.url.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: getHomepageUrl(tab.isIncognito)
            ClosedTabSnapshot(
                url = url,
                title = tab.title,
                isIncognito = tab.isIncognito,
                profileId = tab.profileId,
                groupId = tab.groupId,
                index = tabManager.tabs.indexOf(tab),
                isPinned = tab.isPinned,
                wasActive = tab.id == previousActiveId
            )
        }
        .sortedBy { it.index }
    val closedGroups = snapshots.mapNotNull { it.groupId }.distinct().mapNotNull { tabManager.group(it) }
    val activeWasClosed = targets.any { it.id == previousActiveId }
    val closedAt = System.currentTimeMillis()
    recordClosedTabs(targets, closedAt)
    targets.forEach { tab ->
        val index = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (index >= 0) onTabClosed(index, allowEmpty = allowEmpty)
    }
    val placeholderTabId = if (closingAll) tabManager.activeTab?.id else null
    onTabGroupsChanged()
    if (snapshots.isEmpty()) return
    val performUndo: () -> Unit = {
        TabSessionManager.removeClosedBatchAsync(this, closedAt)
        reopenClosedTabs(snapshots, closedGroups, placeholderTabId, if (activeWasClosed) null else previousActiveId)
    }
    if (onUndoPrompt != null) {
        onUndoPrompt(toastMessage, performUndo)
    } else {
        showModaFoxSnackbar(toastMessage, getString(R.string.action_undo), timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS, onAction = performUndo)
    }
}

internal fun MainActivity.closeTabsSilently(ids: List<String>) {
    val targetIds = ids.distinct().toSet()
    if (targetIds.isEmpty()) return
    val targets = tabManager.tabs.filter { it.id in targetIds }
    if (targets.isEmpty()) return
    val activeWasClosed = tabManager.activeTab?.id in targetIds
    val closedProfiles = LinkedHashSet<String>()
    targets.forEach { tab ->
        removeDesktopScript(tab)
        org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(tab.id)
        uiState.megaOffers.remove(tab.id)
        org.modafox.browser.mediacapture.MediaCaptureStore.removeTab(tab.id)
        if (!tab.isIncognito) {
            org.modafox.browser.ui.FaviconCache.evict(this, tab.url)
            closedProfiles.add(tab.profileId)
        }
        org.modafox.browser.tabs.TabThumbnailCache.evict(this, tab.id)
        val index = tabManager.tabs.indexOfFirst { it.id == tab.id }
        if (index >= 0) tabManager.closeTab(index)
    }
    if (tabManager.tabs.none { it.isIncognito }) {
        org.modafox.browser.privacy.PrivacyGuard.onIncognitoTabsCleared()
    }
    resetProgressBar()
    if (tabManager.previews().isEmpty()) {
        if (uiState.tabSwitcherOpen) {
            detachEmptyWebViewState()
        } else {
            openNewTab(false, profileId = WebProfiles.DEFAULT_ID)
        }
    } else {
        val activeTab = tabManager.activeTab
        if (activeTab != null && tabManager.isGhostTab(activeTab)) {
            val idx = tabManager.tabs.indexOfFirst { !tabManager.isGhostTab(it) }
            if (idx != -1) {
                tabManager.switchTo(idx)
                attachActiveWebView()
            } else if (uiState.tabSwitcherOpen) {
                detachEmptyWebViewState()
            } else {
                openNewTab(false, profileId = WebProfiles.DEFAULT_ID)
            }
        } else if (activeWasClosed) {
            attachActiveWebView()
        }
    }
    closedProfiles.forEach { wipeTemporaryIfUnused(it) }
    onTabGroupsChanged()
    snackbarHostState.currentSnackbarData?.dismiss()
}

private fun MainActivity.closedTabEntries(tabs: List<BrowserTab>, closedAt: Long): List<ClosedTab> =
    tabs
        .filter {
            !it.isIncognito &&
                !it.isRefreshLinkTab &&
                !tabManager.isGhostTab(it) &&
                (it.profileId == WebProfiles.DEFAULT_ID || ProfileRepository.get(this, it.profileId)?.temporary != true)
        }
        .mapNotNull { tab ->
            val url = tab.pendingUrl?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.webView.url?.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: tab.url.takeIf { it.isNotEmpty() && it != "about:blank" }
                ?: return@mapNotNull null
            if (isModaFoxHomeUrl(url)) return@mapNotNull null
            val group = tabManager.group(tab.groupId)
            tabManager.tabs.indexOf(tab) to ClosedTab(
                url = url,
                title = tab.title,
                profileId = tab.profileId,
                groupName = group?.name,
                groupColor = group?.color,
                closedAt = closedAt
            )
        }
        .sortedBy { it.first }
        .map { it.second }

internal fun MainActivity.recordClosedTabs(tabs: List<BrowserTab>, closedAt: Long) {
    TabSessionManager.addClosedAsync(this, closedTabEntries(tabs, closedAt))
}

internal fun MainActivity.reopenClosedTab(entry: ClosedTab) {
    val profileId = if (entry.profileId == WebProfiles.DEFAULT_ID || ProfileRepository.get(this, entry.profileId) != null) {
        entry.profileId
    } else {
        WebProfiles.DEFAULT_ID
    }
    val groupName = entry.groupName
    val groupColor = entry.groupColor
    val grouped = TabGroupPrefs.isEnabled(prefs) && groupName != null && groupColor != null
    val match = if (grouped) {
        tabManager.groups.firstOrNull { !it.isIncognito && it.name == groupName && it.color == groupColor }
    } else {
        null
    }
    openNewTab(isIncognito = false, url = entry.url, profileId = profileId, groupId = match?.id)
    if (grouped && match == null) {
        tabManager.activeTab?.id?.let { tabManager.createGroup(groupName, groupColor, listOf(it)) }
    }
    TabSessionManager.removeClosedAsync(this, entry.id)
    onTabGroupsChanged()
}

private fun MainActivity.reopenClosedTabs(
    snapshots: List<ClosedTabSnapshot>,
    groups: List<TabGroup>,
    placeholderTabId: String?,
    keepActiveId: String?
) {
    val groupsEnabled = TabGroupPrefs.isEnabled(prefs)
    if (groupsEnabled) groups.forEach { tabManager.restoreGroup(it) }
    val currentActiveId = tabManager.activeTab?.id
    val reopenedIds = snapshots.map { snapshot ->
        val id = java.util.UUID.randomUUID().toString()
        val profileId = when {
            snapshot.isIncognito -> WebProfiles.DEFAULT_ID
            snapshot.profileId == WebProfiles.DEFAULT_ID || ProfileRepository.get(this, snapshot.profileId) != null -> snapshot.profileId
            else -> WebProfiles.DEFAULT_ID
        }
        openNewTabSilent(
            url = snapshot.url,
            id = id,
            deferLoad = true,
            title = snapshot.title,
            profileId = profileId,
            groupId = snapshot.groupId.takeIf { groupsEnabled },
            isPinned = snapshot.isPinned,
            isIncognito = snapshot.isIncognito
        )
        id
    }
    val order = tabManager.tabs.map { it.id }.filterNot { it in reopenedIds }.toMutableList()
    snapshots.zip(reopenedIds).forEach { (snapshot, id) -> order.add(snapshot.index.coerceIn(0, order.size), id) }
    tabManager.reorderTo(order)
    tabManager.normalizeGroups()
    val placeholder = placeholderTabId?.let { id -> tabManager.tabs.firstOrNull { it.id == id } }
    val placeholderUntouched = placeholder != null && isModaFoxHomeUrl(placeholder.webView.url ?: placeholder.url) && !placeholder.webView.canGoBack()
    if (placeholderUntouched) {
        org.modafox.browser.browser.devtools.DevToolsController.onTabClosed(placeholder.id)
        tabManager.closeTab(tabManager.tabs.indexOf(placeholder))
    }
    val activeReopenedId = snapshots.indexOfFirst { it.wasActive }.takeIf { it >= 0 }?.let { reopenedIds[it] } ?: reopenedIds.first()
    val targetId = when {
        keepActiveId != null && tabManager.tabs.any { it.id == keepActiveId } -> keepActiveId
        placeholderUntouched || keepActiveId == null -> activeReopenedId
        else -> currentActiveId
    }
    val targetIndex = tabManager.tabs.indexOfFirst { it.id == targetId }
    if (targetIndex >= 0) tabManager.switchTo(targetIndex)
    attachActiveWebView()
    onTabGroupsChanged()
}
