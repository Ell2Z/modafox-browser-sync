package org.modafox.browser.bookmarks

import org.modafox.browser.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.ui.rememberMaxContentWidth
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class BookmarksActivity : ModaFoxActivity() {

    private lateinit var uiState: BookmarksUiState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        onBackPressedDispatcher.addCallback(this) {
            when {
                uiState.isFabMenuOpen -> uiState.isFabMenuOpen = false
                uiState.isSearchMode -> { uiState.isSearchMode = false; uiState.searchQuery = "" }
                uiState.isInSelectionMode -> uiState.exitSelectionMode()
                uiState.currentFolderId != null -> uiState.navigateUp()
                else -> { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        }

        uiState = BookmarksUiState()
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)

        loadBookmarks()

        setContent {
            ModaFoxComposeTheme(theme = theme) {
                val maxContentWidth = rememberMaxContentWidth(this)

                BookmarksScreen(
                    state = uiState,
                    maxContentWidth = maxContentWidth,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onExit = { finish() },
                    onOpenItem = { item -> openBookmark(item) },
                    onOpenInNewTab = { item -> openUrls(listOf(item.url), org.modafox.browser.browser.MainActivity.OPEN_TARGET_NEW_TAB) },
                    onOpenInIncognito = { item -> openUrls(listOf(item.url), org.modafox.browser.browser.MainActivity.OPEN_TARGET_INCOGNITO) },
                    onOpenUrlsInNewTabs = { urls -> openUrls(urls, org.modafox.browser.browser.MainActivity.OPEN_TARGET_NEW_TAB) },
                    onOpenUrlsInIncognitoTabs = { urls -> openUrls(urls, org.modafox.browser.browser.MainActivity.OPEN_TARGET_INCOGNITO) },
                    onDeleteSelectedClick = { showDeleteConfirm() },
                    onDeleteBookmark = { item -> deleteSingleBookmark(item) },
                    onDeleteFolder = { folder -> showDeleteSingleFolderConfirm(folder) },
                    onCreateFolder = { name -> createFolder(name) },
                    onAddBookmark = { title, url -> addBookmark(title, url) },
                    onEditBookmark = { item, title, url -> editBookmark(item, title, url) },
                    onCopyLink = { item -> copyBookmarkLink(item) },
                    onShareBookmark = { item -> shareBookmark(item) },
                    onRenameFolder = { folder, name -> renameFolder(folder, name) },
                    onMoveConfirm = { targetFolderId -> moveSelected(targetFolderId) },
                    onImportHtml = { uri -> importHtml(uri) },
                    onImportSqlite = { uri -> importSqlite(uri) },
                    onExportHtml = { uri -> exportHtml(uri) },
                    onExportSqlite = { uri -> exportSqlite(uri) }
                )

                ConfirmDialogHost(uiState.deleteConfirm, hideStatusBar, hideSystemNavigation) { uiState.deleteConfirm = null }
            }
        }
    }

    private fun loadBookmarks() {
        lifecycleScope.launch {
            val bookmarks = withContext(Dispatchers.IO) { BookmarkManager.getAll(this@BookmarksActivity) }
            val folders = withContext(Dispatchers.IO) { BookmarkManager.getAllFoldersFlat(this@BookmarksActivity) }
            uiState.allBookmarks = bookmarks
            uiState.allFolders = folders
            uiState.isLoading = false
        }
    }

    private fun openBookmark(item: Bookmark) {
        openUrls(listOf(item.url), org.modafox.browser.browser.MainActivity.OPEN_TARGET_CURRENT)
    }

    private fun openUrls(urls: List<String>, target: String) {
        val clean = urls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isEmpty()) return
        startActivity(org.modafox.browser.browser.MainActivity.createOpenUrlsIntent(this, clean, target))
        finish()
    }

    private fun createFolder(name: String) {
        val parentId = uiState.currentFolderId
        lifecycleScope.launch {
            val newId = withContext(Dispatchers.IO) { BookmarkManager.createFolder(applicationContext, name, parentId) }
            val updated = uiState.allFolders + BookmarkFolder(
                id = newId, name = name, parentId = parentId, createdAt = System.currentTimeMillis()
            )
            uiState.allFolders = updated
            if (uiState.moveDialogOpen) {
                val excluded = when (val pending = uiState.pendingMoveKey) {
                    is BookmarkEntryKey.Folder -> setOf(pending.id) + collectDescendantIds(updated, setOf(pending.id))
                    is BookmarkEntryKey.Item -> emptySet()
                    null -> uiState.selectedFolderIds + collectDescendantIds(updated, uiState.selectedFolderIds)
                }
                uiState.moveDialogTree = buildFolderTree(updated, excluded)
            }
        }
    }

    private fun normalizeBookmarkUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) ||
                isBookmarkletUrl(trimmed) -> trimmed
            else -> "https://$trimmed"
        }
    }

    private fun addBookmark(title: String, url: String) {
        val folderId = uiState.currentFolderId
        val normalizedUrl = normalizeBookmarkUrl(url)
        val bookmark = Bookmark(
            url = normalizedUrl,
            title = title.ifBlank { normalizedUrl },
            addedAt = System.currentTimeMillis(),
            folderId = folderId
        )
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { BookmarkManager.add(applicationContext, bookmark) }
            uiState.allBookmarks = uiState.allBookmarks + bookmark
        }
    }

    private fun editBookmark(bookmark: Bookmark, newTitle: String, newUrl: String) {
        val normalizedUrl = normalizeBookmarkUrl(newUrl)
        val resolvedTitle = newTitle.ifBlank { normalizedUrl }
        lifecycleScope.launch {
            val updated = withContext(Dispatchers.IO) {
                BookmarkManager.updateBookmark(applicationContext, bookmark.url, resolvedTitle, normalizedUrl)
            }
            if (!updated) {
                Toast.makeText(this@BookmarksActivity, getString(R.string.bookmarks_edit_duplicate_url), Toast.LENGTH_SHORT).show()
                return@launch
            }
            uiState.allBookmarks = uiState.allBookmarks.map {
                if (it.url == bookmark.url) it.copy(title = resolvedTitle, url = normalizedUrl) else it
            }
            if (uiState.isInSelectionMode) uiState.exitSelectionMode()
        }
    }

    private fun copyBookmarkLink(bookmark: Bookmark) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(bookmark.title.ifBlank { bookmark.url }, bookmark.url))
        Toast.makeText(this, getString(R.string.bookmarks_link_copied), Toast.LENGTH_SHORT).show()
    }

    private fun shareBookmark(bookmark: Bookmark) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, bookmark.title)
            putExtra(Intent.EXTRA_TEXT, bookmark.url)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.bookmarks_share)))
    }

    private fun deleteSingleBookmark(bookmark: Bookmark) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { BookmarkManager.remove(applicationContext, bookmark.url) }
            uiState.allBookmarks = uiState.allBookmarks.filterNot { it.url == bookmark.url }
            Toast.makeText(this@BookmarksActivity, getString(R.string.bookmarks_item_deleted), Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDeleteSingleFolderConfirm(folder: BookmarkFolder) {
        uiState.deleteConfirm = ConfirmDialogConfig(
            title = getString(R.string.bookmarks_delete_confirm_title),
            message = getString(R.string.bookmarks_delete_confirm_message_folders, 1),
            negativeLabel = getString(R.string.action_cancel),
            positiveLabel = getString(R.string.bookmarks_delete_selected),
            onPositive = { deleteEntries(setOf(folder.id), emptySet()) }
        )
    }

    private fun renameFolder(folder: BookmarkFolder, newName: String) {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { BookmarkManager.renameFolder(applicationContext, folder.id, newName) }
            uiState.allFolders = uiState.allFolders.map { if (it.id == folder.id) it.copy(name = newName) else it }
            uiState.exitSelectionMode()
        }
    }

    private fun showDeleteConfirm() {
        val count = uiState.selectedCount
        if (count == 0) return
        val hasFolders = uiState.selectedFolderIds.isNotEmpty()
        uiState.deleteConfirm = ConfirmDialogConfig(
            title = getString(R.string.bookmarks_delete_confirm_title),
            message = if (hasFolders) {
                getString(R.string.bookmarks_delete_confirm_message_folders, count)
            } else {
                getString(R.string.bookmarks_delete_confirm_message, count)
            },
            negativeLabel = getString(R.string.action_cancel),
            positiveLabel = getString(R.string.bookmarks_delete_selected),
            onPositive = { deleteSelected() }
        )
    }

    private fun deleteSelected() {
        deleteEntries(uiState.selectedFolderIds, uiState.selectedItemUrls, exitSelection = true)
    }

    private fun deleteEntries(
        selectedFolderIds: Set<Long>,
        selectedUrls: Set<String>,
        exitSelection: Boolean = false
    ) {
        val descendantIds = collectDescendantIds(uiState.allFolders, selectedFolderIds)
        val removedFolderIds = selectedFolderIds + descendantIds
        val removedUrls = selectedUrls + uiState.allBookmarks
            .filter { it.folderId != null && it.folderId in removedFolderIds }
            .map { it.url }

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                selectedFolderIds.forEach { BookmarkManager.deleteFolderRecursive(applicationContext, it) }
                selectedUrls.forEach { BookmarkManager.remove(applicationContext, it) }
            }
            uiState.allFolders = uiState.allFolders.filterNot { it.id in removedFolderIds }
            uiState.allBookmarks = uiState.allBookmarks.filterNot { it.url in removedUrls }
            val openFolderId = uiState.currentFolderId
            if (openFolderId != null && openFolderId in removedFolderIds) uiState.currentFolderId = null
            if (exitSelection) uiState.exitSelectionMode()
            Toast.makeText(this@BookmarksActivity, getString(R.string.bookmarks_items_deleted), Toast.LENGTH_SHORT).show()
        }
    }

    private fun moveSelected(targetFolderId: Long?) {
        val pending = uiState.pendingMoveKey
        val selectedFolderIds = if (pending is BookmarkEntryKey.Folder) setOf(pending.id) else if (pending == null) uiState.selectedFolderIds else emptySet()
        val selectedUrls = if (pending is BookmarkEntryKey.Item) setOf(pending.url) else if (pending == null) uiState.selectedItemUrls else emptySet()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                selectedFolderIds.forEach { BookmarkManager.moveFolder(applicationContext, it, targetFolderId) }
                selectedUrls.forEach { BookmarkManager.moveBookmark(applicationContext, it, targetFolderId) }
            }
            uiState.allFolders = uiState.allFolders.map {
                if (it.id in selectedFolderIds) it.copy(parentId = targetFolderId) else it
            }
            uiState.allBookmarks = uiState.allBookmarks.map {
                if (it.url in selectedUrls) it.copy(folderId = targetFolderId) else it
            }
            uiState.pendingMoveKey = null
            uiState.moveDialogOpen = false
            if (pending == null) uiState.exitSelectionMode()
        }
    }

    private fun importHtml(uri: Uri) {
        val rootFolderId = uiState.currentFolderId
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        BookmarksHtmlFormat.import(applicationContext, input.bufferedReader().readText(), rootFolderId)
                    } ?: throw IllegalStateException("Unable to open input stream")
                }
            }
            handleImportResult(result)
        }
    }

    private fun importSqlite(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        BookmarksSqliteFormat.import(applicationContext, input)
                    } ?: throw IllegalStateException("Unable to open input stream")
                }
            }
            handleImportResult(result)
        }
    }

    private fun handleImportResult(result: Result<Int>) {
        result.onSuccess { count ->
            loadBookmarks()
            Toast.makeText(this, getString(R.string.bookmarks_import_success, count), Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, getString(R.string.bookmarks_import_error), Toast.LENGTH_SHORT).show()
        }
    }

    private fun exportHtml(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val html = BookmarksHtmlFormat.export(
                        BookmarkManager.getAllFoldersFlat(applicationContext),
                        BookmarkManager.getAll(applicationContext)
                    )
                    contentResolver.openOutputStream(uri)?.use { out -> out.write(html.toByteArray(Charsets.UTF_8)) }
                        ?: throw IllegalStateException("Unable to open output stream")
                }
            }
            handleExportResult(result)
        }
    }

    private fun exportSqlite(uri: Uri) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { out -> BookmarksSqliteFormat.export(applicationContext, out) }
                        ?: throw IllegalStateException("Unable to open output stream")
                }
            }
            handleExportResult(result)
        }
    }

    private fun handleExportResult(result: Result<Unit>) {
        result.onSuccess {
            Toast.makeText(this, getString(R.string.bookmarks_export_success), Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(this, getString(R.string.bookmarks_export_error), Toast.LENGTH_SHORT).show()
        }
    }
}
