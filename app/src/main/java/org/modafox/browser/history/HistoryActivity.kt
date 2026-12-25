package org.modafox.browser.history

import org.modafox.browser.R

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.SnackbarHostState
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.privacy.BrowsingDataCleaner
import org.modafox.browser.profiles.ActiveProfile
import org.modafox.browser.tabs.ClosedTab
import org.modafox.browser.tabs.TabSessionManager
import org.modafox.browser.ui.ModaFoxSnackbarHost
import org.modafox.browser.ui.SnackbarHostActivity
import org.modafox.browser.ui.UNDO_SNACKBAR_TIMEOUT_MS
import org.modafox.browser.ui.showModaFoxSnackbar
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.ui.rememberMaxContentWidth
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mozilla.components.concept.storage.PageVisit
import mozilla.components.concept.storage.VisitType
import org.modafox.browser.sync.ModaFoxSync

class HistoryActivity : ModaFoxActivity(), SnackbarHostActivity {

    override val snackbarHostState = SnackbarHostState()

    private lateinit var uiState: HistoryUiState
    private lateinit var prefs: android.content.SharedPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        uiState = HistoryUiState()
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)

        loadHistory()

        setContent {
            ModaFoxComposeTheme(theme = theme) {
                val maxContentWidth = rememberMaxContentWidth(this)

                HistoryScreen(
                    state = uiState,
                    maxContentWidth = maxContentWidth,
                    onExit = { finish() },
                    onOpenItem = { item -> openHistoryItem(item) },
                    onOpenInNewTab = { item -> openHistoryItems(listOf(item), org.modafox.browser.browser.MainActivity.OPEN_TARGET_NEW_TAB) },
                    onOpenInIncognito = { item -> openHistoryItems(listOf(item), org.modafox.browser.browser.MainActivity.OPEN_TARGET_INCOGNITO) },
                    onOpenSelectedInNewTabs = { items -> openHistoryItems(items, org.modafox.browser.browser.MainActivity.OPEN_TARGET_NEW_TAB) },
                    onOpenSelectedInIncognitoTabs = { items -> openHistoryItems(items, org.modafox.browser.browser.MainActivity.OPEN_TARGET_INCOGNITO) },
                    onDeleteItem = { item -> deleteItem(item) },
                    onDeleteSelectedClick = { showDeleteConfirm() },
                    onClearAllClick = { showClearAllConfirm() },
                    onDeleteBrowsingDataClick = {
                        startActivity(Intent(this, org.modafox.browser.privacy.DeleteBrowsingDataActivity::class.java))
                    }
                )

                ConfirmDialogHost(uiState.deleteConfirm, hideStatusBar, hideSystemNavigation) { uiState.deleteConfirm = null }
                ConfirmDialogHost(uiState.clearAllConfirm, hideStatusBar, hideSystemNavigation) { uiState.clearAllConfirm = null }
                ModaFoxSnackbarHost(hostState = snackbarHostState)
            }
        }
    }

    override fun onRestart() {
        super.onRestart()
        loadHistory()
    }

    override fun onResume() {
        super.onResume()
        if (BrowsingDataCleaner.consumeDeletedSnackbarPending()) {
            showModaFoxSnackbar(
                message = getString(R.string.delete_data_done),
                timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS,
                icon = Icons.Rounded.DeleteSweep
            )
        }
    }

    private fun loadHistory() {
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                val searchItems = SearchHistoryManager.getAll(this@HistoryActivity)
                val syncedVisits = if (ActiveProfile.id(this@HistoryActivity) == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) {
                    runCatching {
                        ModaFoxSync.historyStorage().getVisitsPaginated(0L, 1000L)
                            .map { HistoryItem(it.url, it.title.orEmpty(), it.visitTime) }
                    }.getOrDefault(emptyList())
                } else emptyList()
                (searchItems + syncedVisits)
                    .groupBy { it.query }
                    .values
                    .map { group -> group.maxBy { it.timestamp } }
                    .sortedByDescending { it.timestamp }
            }
            uiState.items = items
            uiState.isLoading = false
        }
    }

    private fun resolveHistoryUrl(item: HistoryItem): String =
        if (item.query.startsWith("http")) {
            item.query
        } else {
            org.modafox.browser.browser.searchQueryUrlFor(prefs, org.modafox.browser.browser.searchEngineFor(prefs), Uri.encode(item.query))
        }

    private fun openHistoryItem(item: HistoryItem) {
        openHistoryItems(listOf(item), org.modafox.browser.browser.MainActivity.OPEN_TARGET_CURRENT)
    }

    private fun openHistoryItems(items: List<HistoryItem>, target: String) {
        val urls = items.map(::resolveHistoryUrl).filter { it.isNotBlank() }.distinct()
        if (urls.isEmpty()) return
        startActivity(org.modafox.browser.browser.MainActivity.createOpenUrlsIntent(this, urls, target))
        finish()
    }

    private fun deleteItem(item: HistoryItem) {
        performDeleteItem(item)
    }

    private fun performDeleteItem(item: HistoryItem) {
        uiState.items = uiState.items.filterNot { it.query == item.query }
        lifecycleScope.launch {
            val removedClosed = withContext(Dispatchers.IO) {
                SearchHistoryManager.delete(this@HistoryActivity, item.query)
                if (ActiveProfile.id(this@HistoryActivity) == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID &&
                    (item.query.startsWith("http://") || item.query.startsWith("https://"))
                ) {
                    runCatching { ModaFoxSync.historyStorage().deleteVisitsFor(item.query) }
                }
                TabSessionManager.deleteClosedMatching(
                    this@HistoryActivity,
                    setOf(item.query),
                    ActiveProfile.id(this@HistoryActivity)
                )
            }
            showModaFoxSnackbar(
                message = getString(R.string.history_items_deleted),
                actionLabel = getString(R.string.action_undo),
                timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS,
                icon = Icons.Rounded.History,
                actionIcon = Icons.AutoMirrored.Filled.Undo
            ) { restoreItem(item, removedClosed) }
        }
    }

    private fun restoreItems(items: List<HistoryItem>, removedClosed: List<ClosedTab>) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                SearchHistoryManager.restoreAll(this@HistoryActivity, items)
                if (ActiveProfile.id(this@HistoryActivity) == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) {
                    items.filter { it.query.startsWith("http://") || it.query.startsWith("https://") }
                        .forEach { item ->
                            runCatching {
                                ModaFoxSync.historyStorage().recordVisit(item.query, PageVisit(VisitType.TYPED))
                            }
                        }
                }
                if (removedClosed.isNotEmpty()) {
                    TabSessionManager.addClosed(this@HistoryActivity, removedClosed)
                }
            }
            val existingQueries = uiState.items.mapTo(HashSet()) { it.query }
            val toAdd = items.filter { it.query !in existingQueries }
            if (toAdd.isNotEmpty()) {
                uiState.items = (uiState.items + toAdd).sortedByDescending { it.timestamp }
            }
        }
    }

    private fun restoreItem(item: HistoryItem, removedClosed: List<ClosedTab>) {
        restoreItems(listOf(item), removedClosed)
    }

    private fun showDeleteConfirm() {
        val count = uiState.selectedCount
        if (count == 0) return
        uiState.deleteConfirm = ConfirmDialogConfig(
            title = getString(R.string.history_delete_confirm_title),
            message = getString(R.string.history_delete_confirm_message, count),
            negativeLabel = getString(R.string.action_cancel),
            positiveLabel = getString(R.string.history_delete_selected),
            onPositive = { deleteSelected() }
        )
    }

    private fun deleteSelected() {
        val toDelete = uiState.selectedKeys
        val removedItems = uiState.items.filter { it.query in toDelete }
        if (removedItems.isEmpty()) return
        uiState.items = uiState.items.filterNot { it.query in toDelete }
        uiState.exitSelectionMode()
        lifecycleScope.launch {
            val removedClosed = withContext(Dispatchers.IO) {
                for (query in toDelete) {
                    SearchHistoryManager.delete(this@HistoryActivity, query)
                    if (ActiveProfile.id(this@HistoryActivity) == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID &&
                        (query.startsWith("http://") || query.startsWith("https://"))
                    ) {
                        runCatching { ModaFoxSync.historyStorage().deleteVisitsFor(query) }
                    }
                }
                TabSessionManager.deleteClosedMatching(
                    this@HistoryActivity,
                    toDelete,
                    ActiveProfile.id(this@HistoryActivity)
                )
            }
            showModaFoxSnackbar(
                message = getString(R.string.history_items_deleted),
                actionLabel = getString(R.string.action_undo),
                timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS,
                icon = Icons.Rounded.History,
                actionIcon = Icons.AutoMirrored.Filled.Undo
            ) { restoreItems(removedItems, removedClosed) }
        }
    }

    private fun showClearAllConfirm() {
        if (uiState.items.isEmpty()) return
        uiState.clearAllConfirm = ConfirmDialogConfig(
            title = getString(R.string.history_clear_all),
            message = getString(R.string.history_clear_all_confirm_message),
            negativeLabel = getString(R.string.action_cancel),
            positiveLabel = getString(R.string.history_clear_all),
            onPositive = { clearAllHistory() }
        )
    }

    private fun clearAllHistory() {
        val snapshotItems = uiState.items
        if (snapshotItems.isEmpty()) return
        uiState.items = emptyList()
        uiState.exitSelectionMode()
        lifecycleScope.launch {
            val removedClosed = withContext(Dispatchers.IO) {
                SearchHistoryManager.clear(this@HistoryActivity)
                if (ActiveProfile.id(this@HistoryActivity) == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) {
                    runCatching { ModaFoxSync.historyStorage().deleteEverything() }
                }
                TabSessionManager.clearClosedForProfile(
                    this@HistoryActivity,
                    ActiveProfile.id(this@HistoryActivity)
                )
            }
            BrowsingDataCleaner.markDataCleared()
            showModaFoxSnackbar(
                message = getString(R.string.history_all_cleared),
                actionLabel = getString(R.string.action_undo),
                timeoutMs = UNDO_SNACKBAR_TIMEOUT_MS,
                icon = Icons.Rounded.History,
                actionIcon = Icons.AutoMirrored.Filled.Undo
            ) { restoreItems(snapshotItems, removedClosed) }
        }
    }
}
