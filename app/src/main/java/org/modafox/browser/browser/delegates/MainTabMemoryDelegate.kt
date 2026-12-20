package org.modafox.browser.browser.delegates

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.os.SystemClock
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.home.HomeTileIconFetcher
import org.modafox.browser.downloads.DownloadThumbnailLoader
import org.modafox.browser.tabs.TabThumbnailCache
import org.modafox.browser.ui.FaviconCache
import org.modafox.browser.ui.SharpFavicon

internal const val MAX_LIVE_BACKGROUND_TABS = 5
internal const val BACKGROUND_TRIM_KEEP_LIVE = 2
internal const val BACKGROUND_TRIM_KEEP_LIVE_LOW_RAM = 1
private const val GIB = 1024L * 1024L * 1024L
private const val PRESSURE_CHECK_INTERVAL_MS = 2000L
private const val TRIM_LEVEL_CRITICAL = 80

private var cachedLiveTabBudget = -1
private var lastPressureCheckAt = 0L
private var cachedPressureCap = MAX_LIVE_BACKGROUND_TABS

internal fun MainActivity.liveBackgroundTabBudget(): Int {
    if (cachedLiveTabBudget < 0) {
        val manager = getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo()
        manager?.getMemoryInfo(memory)
        cachedLiveTabBudget = when {
            manager == null -> 3
            manager.isLowRamDevice || memory.totalMem < 3 * GIB -> 1
            memory.totalMem < 5 * GIB -> 2
            memory.totalMem < 7 * GIB -> 3
            memory.totalMem < 11 * GIB -> 4
            else -> MAX_LIVE_BACKGROUND_TABS
        }
    }
    return cachedLiveTabBudget
}

internal fun MainActivity.backgroundTrimKeepLive(): Int =
    if (liveBackgroundTabBudget() <= 2) BACKGROUND_TRIM_KEEP_LIVE_LOW_RAM else BACKGROUND_TRIM_KEEP_LIVE

internal fun MainActivity.softBackgroundTrimDelayMs(): Long =
    if (liveBackgroundTabBudget() <= 2) 5000L else 15000L

internal fun MainActivity.deepBackgroundTrimDelayMs(): Long =
    if (liveBackgroundTabBudget() <= 2) 30000L else 60000L

private fun MainActivity.effectiveLiveTabBudget(): Int {
    val base = liveBackgroundTabBudget()
    val now = SystemClock.elapsedRealtime()
    if (now - lastPressureCheckAt >= PRESSURE_CHECK_INTERVAL_MS) {
        lastPressureCheckAt = now
        val manager = getSystemService(ActivityManager::class.java)
        if (manager != null) {
            val memory = ActivityManager.MemoryInfo()
            manager.getMemoryInfo(memory)
            cachedPressureCap = when {
                memory.lowMemory -> {
                    trimAppBitmapCaches(TRIM_LEVEL_CRITICAL)
                    0
                }
                memory.threshold > 0L && memory.availMem <= (memory.threshold * 7L) / 4L -> {
                    trimAppBitmapCaches(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
                    1
                }
                memory.totalMem > 0L && memory.availMem < memory.totalMem / 7L -> 2
                else -> MAX_LIVE_BACKGROUND_TABS
            }
        }
    }
    return minOf(base, cachedPressureCap)
}

internal fun trimAppBitmapCaches(level: Int) {
    TabThumbnailCache.trimMemory(level)
    FaviconCache.trimMemory(level)
    SharpFavicon.trimMemory(level)
    HomeTileIconFetcher.trimMemory(level)
    DownloadThumbnailLoader.trimMemory(level)
}

internal fun MainActivity.trimBackgroundTabs(keepLive: Int = MAX_LIVE_BACKGROUND_TABS) {
    val activeId = tabManager.activeTab?.id
    val budget = if (keepLive <= 0) 0 else minOf(keepLive, effectiveLiveTabBudget())
    tabManager.tabs
        .filter { it.id != activeId && it.webView.canHibernate() }
        .sortedWith(compareByDescending<org.modafox.browser.tabs.BrowserTab> { it.isPinned }.thenByDescending { it.lastActiveAt })
        .drop(budget)
        .forEach { it.webView.hibernate() }
}

internal fun MainActivity.hibernateActiveTabIfHidden() {
    if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
    tabManager.activeTab?.webView?.hibernate(force = true)
}

internal fun MainActivity.suspendInactiveTabs() {
    val setting = org.modafox.browser.tabs.TabSuspendPolicy.normalize(
        prefs.getString(org.modafox.browser.tabs.TabSuspendPolicy.PREF_SUSPEND_INACTIVE_TABS, null)
    )
    if (setting == org.modafox.browser.tabs.TabSuspendPolicy.NEVER) return
    tabManager.touchActive()
    val activeId = tabManager.activeTab?.id ?: return
    val threshold = org.modafox.browser.tabs.TabSuspendPolicy.thresholdMillis(setting)
    val now = System.currentTimeMillis()
    var count = 0
    tabManager.tabs.forEach { tab ->
        if (tab.id != activeId &&
            !tab.isIncognito &&
            !tab.isRefreshLinkTab &&
            !tabManager.isGhostTab(tab) &&
            now - tab.lastActiveAt >= threshold &&
            tab.webView.suspendTab()
        ) {
            count++
        }
    }
    if (count > 0) uiState.tabsRevision++
}

internal fun MainActivity.suspendTabs(tabIds: List<String>): Int {
    val activeId = tabManager.activeTab?.id
    val idSet = tabIds.toSet()
    var count = 0
    tabManager.tabs.forEach { tab ->
        if (tab.id in idSet && tab.id != activeId && !tabManager.isGhostTab(tab) && tab.webView.suspendTab()) {
            count++
        }
    }
    if (count > 0) uiState.tabsRevision++
    return count
}

internal fun MainActivity.suspendBackgroundTabs(): Int {
    val activeId = tabManager.activeTab?.id
    val candidates = tabManager.tabs
        .filter { it.id != activeId && !it.isIncognito && !it.isRefreshLinkTab && !tabManager.isGhostTab(it) }
        .map { it.id }
    return suspendTabs(candidates)
}
