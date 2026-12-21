package org.modafox.browser.bookmarks

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.AdaptiveWidthContainer
import org.modafox.browser.ui.listscreen.ListFastScroller
import org.modafox.browser.ui.listscreen.ListSortOrder
import org.modafox.browser.ui.listscreen.ModaFoxSearchField
import org.modafox.browser.ui.listscreen.SelectionOptionsMenu
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.formatRelativeTimestamp

private val GroupOuterRadius = 20.dp
private val GroupInnerRadius = 6.dp

private sealed interface BookmarksEntry {
    val key: String
    val sectionLetter: String

    data class SectionHeader(
        override val key: String,
        val label: String,
        override val sectionLetter: String
    ) : BookmarksEntry

    data class FolderItem(
        val folder: BookmarkFolder,
        val isFirst: Boolean,
        val isLast: Boolean,
        val pathLabel: String? = null
    ) : BookmarksEntry {
        override val key: String get() = "folder:${folder.id}"
        override val sectionLetter: String get() = sectionLetterForText(folder.name)
    }

    data class BookmarkItem(
        val bookmark: Bookmark,
        val isFirst: Boolean,
        val isLast: Boolean,
        val folderLabel: String? = null
    ) : BookmarksEntry {
        override val key: String get() = "bookmark:${bookmark.url}"
        override val sectionLetter: String get() = sectionLetterForText(bookmark.title.ifBlank { bookmark.url })
    }
}

@Composable
fun BookmarksScreen(
    state: BookmarksUiState,
    maxContentWidth: Dp?,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onExit: () -> Unit,
    onOpenItem: (Bookmark) -> Unit,
    onOpenInNewTab: (Bookmark) -> Unit,
    onOpenInIncognito: (Bookmark) -> Unit,
    onOpenUrlsInNewTabs: (List<String>) -> Unit,
    onOpenUrlsInIncognitoTabs: (List<String>) -> Unit,
    onDeleteSelectedClick: () -> Unit,
    onDeleteBookmark: (Bookmark) -> Unit,
    onDeleteFolder: (BookmarkFolder) -> Unit,
    onCreateFolder: (String) -> Unit,
    onAddBookmark: (String, String) -> Unit,
    onEditBookmark: (Bookmark, String, String) -> Unit,
    onCopyLink: (Bookmark) -> Unit,
    onShareBookmark: (Bookmark) -> Unit,
    onRenameFolder: (BookmarkFolder, String) -> Unit,
    onMoveConfirm: (Long?) -> Unit,
    onImportHtml: (android.net.Uri) -> Unit,
    onImportSqlite: (android.net.Uri) -> Unit,
    onExportHtml: (android.net.Uri) -> Unit,
    onExportSqlite: (android.net.Uri) -> Unit
) {
    val colors = LocalModaFoxColors.current

    val importHtmlLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportHtml) }
    val importSqliteLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportSqlite) }
    val exportHtmlLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/html")) { uri -> uri?.let(onExportHtml) }
    val exportSqliteLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> uri?.let(onExportSqlite) }

    val foldersById = remember(state.allFolders) { state.allFolders.associateBy { it.id } }

    val currentFolders = remember(state.allFolders, state.currentFolderId, state.sortKey, state.sortOrder) {
        val base = state.allFolders.filter { it.parentId == state.currentFolderId }.sortedBy { it.name.lowercase() }
        if (state.sortKey == BookmarksSortKey.TITLE && state.sortOrder == ListSortOrder.DESCENDING) base.reversed() else base
    }
    val currentBookmarks = remember(state.allBookmarks, state.currentFolderId, state.sortKey, state.sortOrder) {
        sortBookmarks(state.allBookmarks.filter { it.folderId == state.currentFolderId }, state.sortKey, state.sortOrder)
    }
    val searchFolders = remember(state.allFolders, state.searchQuery, state.isSearchMode) {
        if (!state.isSearchMode || state.searchQuery.isBlank()) emptyList()
        else {
            val q = state.searchQuery.trim().lowercase()
            state.allFolders.filter { it.name.lowercase().contains(q) }.sortedBy { it.name.lowercase() }
        }
    }
    val searchBookmarks = remember(state.allBookmarks, state.searchQuery, state.sortKey, state.sortOrder, state.isSearchMode) {
        if (!state.isSearchMode) emptyList()
        else filterAndSortBookmarks(state.allBookmarks, state.searchQuery, state.sortKey, state.sortOrder)
    }
    val breadcrumbPath = remember(state.allFolders, state.currentFolderId) {
        folderPathFor(state.allFolders, state.currentFolderId)
    }

    val foldersHeader = stringResource(R.string.bookmarks_section_folders)
    val bookmarksHeader = stringResource(R.string.bookmarks_section_bookmarks)

    val displayedFolders = if (state.isSearchMode) searchFolders else currentFolders
    val displayedBookmarks = if (state.isSearchMode) searchBookmarks else currentBookmarks

    val displayedEntries = remember(
        displayedFolders,
        displayedBookmarks,
        state.isSearchMode,
        foldersById,
        state.allFolders,
        foldersHeader,
        bookmarksHeader
    ) {
        buildList {
            val showSectionHeaders = displayedFolders.isNotEmpty() && displayedBookmarks.isNotEmpty()
            if (displayedFolders.isNotEmpty()) {
                if (showSectionHeaders) {
                    add(BookmarksEntry.SectionHeader("header:folders", foldersHeader, sectionLetterForText(displayedFolders.first().name)))
                }
                displayedFolders.forEachIndexed { index, folder ->
                    val pathLabel = if (state.isSearchMode && folder.parentId != null) {
                        folderPathFor(state.allFolders, folder.parentId).joinToString(" / ") { it.name }.takeIf { it.isNotEmpty() }
                    } else null
                    add(
                        BookmarksEntry.FolderItem(
                            folder = folder,
                            isFirst = index == 0,
                            isLast = index == displayedFolders.lastIndex,
                            pathLabel = pathLabel
                        )
                    )
                }
            }
            if (displayedBookmarks.isNotEmpty()) {
                if (showSectionHeaders) {
                    val first = displayedBookmarks.first()
                    add(
                        BookmarksEntry.SectionHeader(
                            "header:bookmarks",
                            bookmarksHeader,
                            sectionLetterForText(first.title.ifBlank { first.url })
                        )
                    )
                }
                displayedBookmarks.forEachIndexed { index, bookmark ->
                    val folderLabel = if (state.isSearchMode) bookmark.folderId?.let { foldersById[it]?.name } else null
                    add(
                        BookmarksEntry.BookmarkItem(
                            bookmark = bookmark,
                            isFirst = index == 0,
                            isLast = index == displayedBookmarks.lastIndex,
                            folderLabel = folderLabel
                        )
                    )
                }
            }
        }
    }

    val folderItemCounts = remember(state.allFolders, state.allBookmarks) {
        val folderCounts = state.allFolders.groupingBy { it.parentId }.eachCount()
        val bookmarkCounts = state.allBookmarks.groupingBy { it.folderId }.eachCount()
        (folderCounts.keys + bookmarkCounts.keys).filterNotNull()
            .associateWith { id -> (folderCounts[id] ?: 0) + (bookmarkCounts[id] ?: 0) }
    }

    val singleSelectedFolder = state.singleSelectedFolder
    val singleSelectedBookmark = state.singleSelectedBookmark

    fun folderBookmarkUrls(folderId: Long): List<String> {
        val scopeIds = setOf(folderId) + collectDescendantIds(state.allFolders, setOf(folderId))
        return state.allBookmarks
            .filter { it.folderId in scopeIds && !isBookmarkletUrl(it.url) }
            .map { it.url }
    }

    val selectedBookmarkUrls = remember(state.selectedKeys, state.allBookmarks, state.allFolders) {
        val directUrls = state.selectedKeys
            .filterIsInstance<BookmarkEntryKey.Item>()
            .map { it.url }
            .filterNot(::isBookmarkletUrl)
        val selectedFolderIds = state.selectedFolderIds
        val scopeFolderIds = if (selectedFolderIds.isEmpty()) emptySet()
        else selectedFolderIds + collectDescendantIds(state.allFolders, selectedFolderIds)
        val folderUrls = if (scopeFolderIds.isEmpty()) emptyList()
        else state.allBookmarks
            .filter { it.folderId in scopeFolderIds && !isBookmarkletUrl(it.url) }
            .map { it.url }
        (directUrls + folderUrls).distinct()
    }

    val listState = rememberLazyListState()
    val fastScrollerInteractive = !state.isSearchMode && state.sortKey == BookmarksSortKey.TITLE
    val showDeleteFab = state.isInSelectionMode && state.selectedKeys.isNotEmpty()

    fun handleBack() {
        when {
            state.isFabMenuOpen -> state.isFabMenuOpen = false
            state.isSearchMode -> { state.isSearchMode = false; state.searchQuery = "" }
            state.isInSelectionMode -> state.exitSelectionMode()
            state.currentFolderId != null -> state.navigateUp()
            else -> onExit()
        }
    }

    BackHandler(
        enabled = state.isFabMenuOpen || state.isSearchMode || state.isInSelectionMode || state.currentFolderId != null
    ) { handleBack() }

    fun openMoveDialog(singleKey: BookmarkEntryKey? = null) {
        state.pendingMoveKey = singleKey
        val excludedFolders = when (singleKey) {
            is BookmarkEntryKey.Folder -> setOf(singleKey.id)
            is BookmarkEntryKey.Item -> emptySet()
            null -> state.selectedFolderIds
        }
        val excludeIds = excludedFolders + collectDescendantIds(state.allFolders, excludedFolders)
        state.moveDialogTree = buildFolderTree(state.allFolders, excludeIds)
        state.moveDialogOpen = true
    }

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BookmarksToolbar(
                state = state,
                onBack = ::handleBack,
                onSelectAll = { state.selectAll(displayedFolders, displayedBookmarks) },
                onInvertSelection = { state.invertSelection(displayedFolders, displayedBookmarks) },
                openUrlCount = selectedBookmarkUrls.size,
                onOpenInNewTabsClick = {
                    val urls = selectedBookmarkUrls
                    state.exitSelectionMode()
                    onOpenUrlsInNewTabs(urls)
                },
                onOpenInIncognitoTabsClick = {
                    val urls = selectedBookmarkUrls
                    state.exitSelectionMode()
                    onOpenUrlsInIncognitoTabs(urls)
                },
                onMoveToClick = { openMoveDialog() },
                showRename = singleSelectedFolder != null,
                onRenameClick = { state.renameFolderTarget = singleSelectedFolder },
                showEditBookmark = singleSelectedBookmark != null,
                onEditBookmarkClick = { state.editBookmarkTarget = singleSelectedBookmark },
                showCopyLink = singleSelectedBookmark != null,
                onCopyLinkClick = { singleSelectedBookmark?.let(onCopyLink) },
                onImportClick = { state.importExportMode = BookmarksImportExportMode.IMPORT },
                onExportClick = { state.importExportMode = BookmarksImportExportMode.EXPORT }
            )

            if (!state.isSearchMode && breadcrumbPath.isNotEmpty()) {
                BookmarksBreadcrumb(
                    path = breadcrumbPath,
                    onRootClick = { state.currentFolderId = null },
                    onFolderClick = { id -> state.currentFolderId = id }
                )
                HorizontalDivider(color = colors.divider, thickness = 1.dp)
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.isLoading -> Unit
                    displayedEntries.isEmpty() -> BookmarksEmptyState(
                        isSearching = state.isSearchMode && state.searchQuery.isNotBlank(),
                        query = state.searchQuery.trim(),
                        isSubfolder = state.currentFolderId != null && !state.isSearchMode,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    else -> {
                        AdaptiveWidthContainer(maxContentWidth) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 96.dp)
                            ) {
                                items(displayedEntries, key = { it.key }, contentType = { it::class }) { entry ->
                                    when (entry) {
                                        is BookmarksEntry.SectionHeader -> BookmarksSectionHeader(
                                            label = entry.label,
                                            modifier = Modifier.animateItem()
                                        )
                                        is BookmarksEntry.FolderItem -> {
                                            val key = BookmarkEntryKey.Folder(entry.folder.id)
                                            val folderUrls = remember(entry.folder.id, state.allBookmarks, state.allFolders) {
                                                folderBookmarkUrls(entry.folder.id)
                                            }
                                            FolderRow(
                                                folder = entry.folder,
                                                itemCount = folderItemCounts[entry.folder.id] ?: 0,
                                                pathLabel = entry.pathLabel,
                                                shape = groupShape(entry.isFirst, entry.isLast),
                                                isSelected = key in state.selectedKeys,
                                                isInSelectionMode = state.isInSelectionMode,
                                                showOpenAll = folderUrls.isNotEmpty(),
                                                onOpenAllInNewTabs = { onOpenUrlsInNewTabs(folderUrls) },
                                                onClick = {
                                                    if (state.isInSelectionMode) {
                                                        state.toggleSelection(key)
                                                    } else {
                                                        if (state.isSearchMode) {
                                                            state.isSearchMode = false
                                                            state.searchQuery = ""
                                                        }
                                                        state.currentFolderId = entry.folder.id
                                                    }
                                                },
                                                onLongClick = {
                                                    if (!state.isInSelectionMode) state.enterSelectionWith(key)
                                                    else if (key !in state.selectedKeys) state.selectedKeys = state.selectedKeys + key
                                                },
                                                onRename = { state.renameFolderTarget = entry.folder },
                                                onMoveTo = { openMoveDialog(key) },
                                                onDelete = { onDeleteFolder(entry.folder) },
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                        is BookmarksEntry.BookmarkItem -> {
                                            val key = BookmarkEntryKey.Item(entry.bookmark.url)
                                            BookmarkRow(
                                                item = entry.bookmark,
                                                folderLabel = entry.folderLabel,
                                                shape = groupShape(entry.isFirst, entry.isLast),
                                                isSelected = key in state.selectedKeys,
                                                isInSelectionMode = state.isInSelectionMode,
                                                onClick = {
                                                    if (state.isInSelectionMode) state.toggleSelection(key) else onOpenItem(entry.bookmark)
                                                },
                                                onLongClick = {
                                                    if (!state.isInSelectionMode) state.enterSelectionWith(key)
                                                    else if (key !in state.selectedKeys) state.selectedKeys = state.selectedKeys + key
                                                },
                                                onOpenInNewTab = { onOpenInNewTab(entry.bookmark) },
                                                onOpenInIncognito = { onOpenInIncognito(entry.bookmark) },
                                                onEdit = { state.editBookmarkTarget = entry.bookmark },
                                                onCopyLink = { onCopyLink(entry.bookmark) },
                                                onShare = { onShareBookmark(entry.bookmark) },
                                                onMoveTo = { openMoveDialog(key) },
                                                onDelete = { onDeleteBookmark(entry.bookmark) },
                                                modifier = Modifier.animateItem()
                                            )
                                        }
                                    }
                                }
                            }
                            ListFastScroller(
                                listState = listState,
                                itemCount = displayedEntries.size,
                                isInteractive = fastScrollerInteractive,
                                sectionLetterAt = { index -> displayedEntries.getOrNull(index)?.sectionLetter ?: "#" },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                BookmarksFabMenu(
                    isOpen = state.isFabMenuOpen,
                    showDeleteFab = showDeleteFab,
                    showPrimaryFab = !state.isInSelectionMode && !state.isSearchMode,
                    onScrimClick = { state.isFabMenuOpen = false },
                    onToggleMenu = { state.isFabMenuOpen = !state.isFabMenuOpen },
                    onDeleteClick = onDeleteSelectedClick,
                    onAddFolderClick = { state.isFabMenuOpen = false; state.newFolderDialogOpen = true },
                    onAddBookmarkClick = { state.isFabMenuOpen = false; state.newBookmarkDialogOpen = true }
                )
            }
        }
    }

    if (state.newFolderDialogOpen) {
        CreateBookmarkFolderDialog(
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.newFolderDialogOpen = false },
            onConfirm = { name -> state.newFolderDialogOpen = false; onCreateFolder(name) }
        )
    }
    if (state.newBookmarkDialogOpen) {
        CreateBookmarkDialog(
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.newBookmarkDialogOpen = false },
            onConfirm = { title, url -> state.newBookmarkDialogOpen = false; onAddBookmark(title, url) }
        )
    }
    state.editBookmarkTarget?.let { target ->
        EditBookmarkDialog(
            bookmark = target,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.editBookmarkTarget = null },
            onConfirm = { title, url ->
                state.editBookmarkTarget = null
                onEditBookmark(target, title, url)
            }
        )
    }
    if (state.importExportMode == BookmarksImportExportMode.IMPORT) {
        BookmarksFormatPickerDialog(
            title = stringResource(R.string.bookmarks_import_title),
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.importExportMode = BookmarksImportExportMode.NONE },
            onSelectHtml = { state.importExportMode = BookmarksImportExportMode.NONE; importHtmlLauncher.launch(arrayOf("text/html", "text/plain", "*/*")) },
            onSelectSqlite = { state.importExportMode = BookmarksImportExportMode.NONE; importSqliteLauncher.launch(arrayOf("application/octet-stream", "application/vnd.sqlite3", "*/*")) }
        )
    }
    if (state.importExportMode == BookmarksImportExportMode.EXPORT) {
        BookmarksFormatPickerDialog(
            title = stringResource(R.string.bookmarks_export_title),
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.importExportMode = BookmarksImportExportMode.NONE },
            onSelectHtml = { state.importExportMode = BookmarksImportExportMode.NONE; exportHtmlLauncher.launch("bookmarks.html") },
            onSelectSqlite = { state.importExportMode = BookmarksImportExportMode.NONE; exportSqliteLauncher.launch("bookmarks_backup.db") }
        )
    }
    state.renameFolderTarget?.let { folder ->
        RenameBookmarkFolderDialog(
            folder = folder,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { state.renameFolderTarget = null },
            onConfirm = { newName -> state.renameFolderTarget = null; onRenameFolder(folder, newName) }
        )
    }
    if (state.moveDialogOpen) {
        MoveToFolderDialog(
            tree = state.moveDialogTree,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = {
                state.pendingMoveKey = null
                state.moveDialogOpen = false
            },
            onSelect = { targetId -> onMoveConfirm(targetId) },
            currentFolderId = state.currentFolderId,
            highlightCurrent = true,
            onCreateFolderClick = { state.newFolderDialogOpen = true }
        )
    }
}

@Composable
private fun BookmarksSectionHeader(label: String, modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    Text(
        text = label,
        color = colors.primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.3.sp,
        modifier = modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 6.dp)
    )
}

@Composable
private fun BookmarksEmptyState(
    isSearching: Boolean,
    query: String,
    isSubfolder: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val icon: ImageVector = when {
        isSearching -> Icons.Filled.SearchOff
        isSubfolder -> Icons.Filled.FolderOpen
        else -> Icons.Filled.Bookmarks
    }
    val headline = when {
        isSearching -> stringResource(R.string.bookmarks_no_results, query)
        isSubfolder -> stringResource(R.string.bookmarks_folder_empty)
        else -> stringResource(R.string.bookmarks_empty)
    }
    val hint = when {
        isSearching -> null
        isSubfolder -> stringResource(R.string.bookmarks_folder_empty_hint)
        else -> stringResource(R.string.bookmarks_empty_hint)
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 32.dp)
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(lerp(colors.background, colors.primary, 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(
            text = headline,
            color = colors.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = hint,
                color = colors.secondaryText,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun BookmarksBreadcrumb(
    path: List<BookmarkFolder>,
    onRootClick: () -> Unit,
    onFolderClick: (Long) -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            stringResource(R.string.bookmarks_title),
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onRootClick)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
        path.forEachIndexed { index, folder ->
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(16.dp)
            )
            val isLast = index == path.lastIndex
            val chipModifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .then(
                    if (isLast) Modifier.background(colors.primary.copy(alpha = 0.12f))
                    else Modifier.clickable { onFolderClick(folder.id) }
                )
                .padding(horizontal = 10.dp, vertical = 6.dp)
            Text(
                folder.name,
                color = if (isLast) colors.onSurface else colors.primary,
                fontSize = 13.sp,
                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = chipModifier
            )
        }
    }
}

@Composable
private fun BookmarksToolbar(
    state: BookmarksUiState,
    onBack: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    openUrlCount: Int,
    onOpenInNewTabsClick: () -> Unit,
    onOpenInIncognitoTabsClick: () -> Unit,
    onMoveToClick: () -> Unit,
    showRename: Boolean,
    onRenameClick: () -> Unit,
    showEditBookmark: Boolean,
    onEditBookmarkClick: () -> Unit,
    showCopyLink: Boolean,
    onCopyLinkClick: () -> Unit,
    onImportClick: () -> Unit,
    onExportClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val showToolbarIcons = !state.isInSelectionMode && !state.isSearchMode
    val toolbarColor by animateColorAsState(
        if (state.isInSelectionMode) lerp(colors.background, colors.primary, 0.14f) else colors.background,
        label = "bookmarksToolbarColor"
    )

    Surface(color = toolbarColor, modifier = Modifier.statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(
                    if (state.isInSelectionMode) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(if (state.isInSelectionMode) R.string.history_cancel_selection_desc else R.string.back),
                    tint = colors.onSurface
                )
            }

            if (state.isSearchMode) {
                ModaFoxSearchField(
                    query = state.searchQuery,
                    onQueryChange = { state.searchQuery = it },
                    hint = stringResource(R.string.bookmarks_search_hint),
                    onClose = { state.isSearchMode = false; state.searchQuery = "" }
                )
            } else {
                Text(
                    text = if (state.isInSelectionMode) stringResource(R.string.bookmarks_selected_count, state.selectedCount) else stringResource(R.string.bookmarks_title),
                    color = colors.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
            }

            if (showToolbarIcons) {
                IconButton(onClick = { state.isSearchMode = true }) {
                    Icon(Icons.Filled.Search, contentDescription = stringResource(R.string.bookmarks_search), tint = colors.iconTint)
                }
                Box {
                    IconButton(onClick = { state.sortMenuOpen = true }) {
                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.history_sort), tint = colors.iconTint)
                    }
                    BookmarksSortMenu(
                        expanded = state.sortMenuOpen,
                        onDismiss = { state.sortMenuOpen = false },
                        sortKey = state.sortKey, sortOrder = state.sortOrder,
                        onSortByTitle = { state.sortKey = BookmarksSortKey.TITLE; state.sortOrder = ListSortOrder.ASCENDING },
                        onSortByLastVisit = { state.sortKey = BookmarksSortKey.LAST_VISIT; state.sortOrder = ListSortOrder.DESCENDING },
                        onSortByDateAdded = { state.sortKey = BookmarksSortKey.DATE_ADDED; state.sortOrder = ListSortOrder.DESCENDING },
                        onSortAscending = { state.sortOrder = ListSortOrder.ASCENDING },
                        onSortDescending = { state.sortOrder = ListSortOrder.DESCENDING }
                    )
                }
                Box {
                    IconButton(onClick = { state.moreMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.history_more_options), tint = colors.iconTint)
                    }
                    BookmarksMoreMenu(
                        expanded = state.moreMenuOpen,
                        onDismiss = { state.moreMenuOpen = false },
                        onImportClick = onImportClick,
                        onExportClick = onExportClick
                    )
                }
            }
            if (state.isInSelectionMode) {
                Box {
                    IconButton(onClick = { state.selectionOptionsMenuOpen = true }) {
                        Icon(Icons.Filled.Checklist, contentDescription = stringResource(R.string.history_more_options), tint = colors.primary)
                    }
                    SelectionOptionsMenu(
                        expanded = state.selectionOptionsMenuOpen,
                        onDismiss = { state.selectionOptionsMenuOpen = false },
                        onSelectAll = onSelectAll,
                        onInvertSelection = onInvertSelection,
                        onDeselectAll = { state.deselectAll() }
                    )
                }
                Box {
                    IconButton(onClick = { state.selectionItemOptionsMenuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.history_more_options), tint = colors.primary)
                    }
                    BookmarksSelectionItemOptionsMenu(
                        expanded = state.selectionItemOptionsMenuOpen,
                        onDismiss = { state.selectionItemOptionsMenuOpen = false },
                        openUrlCount = openUrlCount,
                        onOpenInNewTabs = onOpenInNewTabsClick,
                        onOpenInIncognitoTabs = onOpenInIncognitoTabsClick,
                        onMoveTo = onMoveToClick,
                        showRename = showRename,
                        onRename = onRenameClick,
                        showEdit = showEditBookmark,
                        onEdit = onEditBookmarkClick,
                        showCopyLink = showCopyLink,
                        onCopyLink = onCopyLinkClick
                    )
                }
            }
        }
    }
}

@Composable
private fun FolderRow(
    folder: BookmarkFolder,
    itemCount: Int,
    pathLabel: String?,
    shape: Shape,
    isSelected: Boolean,
    isInSelectionMode: Boolean,
    showOpenAll: Boolean,
    onOpenAllInNewTabs: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onMoveTo: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    var menuOpen by remember(folder.id) { mutableStateOf(false) }
    val cardColor by animateColorAsState(
        if (isSelected) lerp(colors.cardBackground, colors.primary, 0.2f) else colors.cardBackground,
        label = "bookmarkFolderRowColor"
    )
    val countLabel = stringResource(R.string.bookmarks_folder_item_count, itemCount)
    val subtitle = if (pathLabel != null) "$pathLabel · $countLabel" else countLabel

    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(shape)
            .background(cardColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 64.dp)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(if (isSelected) CircleShape else RoundedCornerShape(12.dp))
                .background(if (isSelected) colors.primary else colors.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isSelected) Icons.Filled.Check else Icons.Filled.Folder,
                contentDescription = null,
                tint = if (isSelected) colors.onPrimary else colors.primary,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp)) {
            Text(
                folder.name,
                color = colors.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
            )
        }
        if (isInSelectionMode) {
            Spacer(Modifier.width(12.dp))
        } else {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.history_more_options),
                        tint = colors.secondaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                FolderItemContextMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    showOpenAll = showOpenAll,
                    onOpenAllInNewTabs = onOpenAllInNewTabs,
                    onRename = onRename,
                    onMoveTo = onMoveTo,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun BookmarkRow(
    item: Bookmark,
    folderLabel: String?,
    shape: Shape,
    isSelected: Boolean,
    isInSelectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onOpenInNewTab: () -> Unit,
    onOpenInIncognito: () -> Unit,
    onEdit: () -> Unit,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
    onMoveTo: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    var menuOpen by remember(item.url) { mutableStateOf(false) }
    val cardColor by animateColorAsState(
        if (isSelected) lerp(colors.cardBackground, colors.primary, 0.2f) else colors.cardBackground,
        label = "bookmarkRowColor"
    )
    val displayUrl = remember(item.url) { readableBookmarkUrl(item.url) }
    val subtitle = remember(folderLabel, displayUrl, item.lastVisit) {
        listOfNotNull(
            folderLabel?.takeIf { it.isNotBlank() },
            displayUrl.takeIf { it.isNotBlank() },
            item.lastVisit.takeIf { it > 0L }?.let { formatRelativeTimestamp(it) }
        ).joinToString(" · ")
    }

    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
            .clip(shape)
            .background(cardColor)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 64.dp)
            .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val isBookmarklet = remember(item.url) { isBookmarkletUrl(item.url) }
        val favicon = if (isBookmarklet) null else rememberModaFoxFavicon(item.url, item.faviconUrl)
        Box(
            Modifier
                .size(40.dp)
                .clip(if (isSelected) CircleShape else RoundedCornerShape(12.dp))
                .background(if (isSelected) colors.primary else colors.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            when {
                isSelected -> Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(22.dp)
                )
                isBookmarklet -> Icon(
                    Icons.Filled.Code,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(20.dp)
                )
                favicon != null -> {
                    val faviconBitmap = remember(favicon) { favicon.asImageBitmap() }
                    Image(
                        bitmap = faviconBitmap,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp).clip(RoundedCornerShape(4.dp))
                    )
                }
                else -> Icon(
                    Icons.Filled.Public,
                    contentDescription = null,
                    tint = colors.iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp)) {
            Text(
                item.title.ifBlank { displayUrl.ifBlank { item.url } },
                color = colors.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp)
                )
            }
        }
        if (isInSelectionMode) {
            Spacer(Modifier.width(12.dp))
        } else {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.history_more_options),
                        tint = colors.secondaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
                BookmarkItemContextMenu(
                    expanded = menuOpen,
                    onDismiss = { menuOpen = false },
                    showOpenInTabs = !isBookmarklet,
                    onOpenInNewTab = onOpenInNewTab,
                    onOpenInIncognito = onOpenInIncognito,
                    onEdit = onEdit,
                    onCopyLink = onCopyLink,
                    onShare = onShare,
                    onMoveTo = onMoveTo,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun BoxScope.BookmarksFabMenu(
    isOpen: Boolean,
    showDeleteFab: Boolean,
    showPrimaryFab: Boolean,
    onScrimClick: () -> Unit,
    onToggleMenu: () -> Unit,
    onDeleteClick: () -> Unit,
    onAddFolderClick: () -> Unit,
    onAddBookmarkClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val menuOpen = isOpen && showPrimaryFab
    val rotation by animateFloatAsState(if (menuOpen) 45f else 0f, label = "bookmarksFabMenuRotation")

    if (menuOpen) {
        Box(Modifier.fillMaxSize().background(colors.background.copy(alpha = 0.6f)).clickable(onClick = onScrimClick))
    }

    if (showDeleteFab) {
        ExtendedFloatingActionButton(
            onClick = onDeleteClick,
            containerColor = colors.buttonBackground,
            contentColor = colors.buttonIconTint,
            icon = { Icon(Icons.Filled.Delete, contentDescription = null) },
            text = { Text(stringResource(R.string.bookmarks_delete_selected), fontWeight = FontWeight.Medium) },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 24.dp, end = 20.dp)
        )
    }

    if (showPrimaryFab) {
        AnimatedVisibility(
            visible = menuOpen,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 96.dp, end = 20.dp),
            enter = fadeIn(), exit = fadeOut()
        ) {
            Column(horizontalAlignment = Alignment.End) {
                FabMenuPill(text = stringResource(R.string.bookmarks_fab_add_folder), icon = Icons.Filled.CreateNewFolder, onClick = onAddFolderClick)
                Spacer(Modifier.height(10.dp))
                FabMenuPill(text = stringResource(R.string.bookmarks_fab_add_bookmark), icon = Icons.Filled.BookmarkAdd, onClick = onAddBookmarkClick)
            }
        }

        FloatingActionButton(
            onClick = onToggleMenu,
            containerColor = colors.buttonBackground, contentColor = colors.buttonIconTint,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(bottom = 24.dp, end = 20.dp)
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = stringResource(R.string.bookmarks_add_fab_desc),
                modifier = Modifier.rotate(rotation)
            )
        }
    }
}

@Composable
private fun FabMenuPill(text: String, icon: ImageVector, onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Row(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colors.buttonBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, color = colors.buttonTextColor, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(end = 10.dp))
        Icon(icon, contentDescription = null, tint = colors.buttonIconTint, modifier = Modifier.size(18.dp))
    }
}

private fun groupShape(isFirst: Boolean, isLast: Boolean): Shape = RoundedCornerShape(
    topStart = if (isFirst) GroupOuterRadius else GroupInnerRadius,
    topEnd = if (isFirst) GroupOuterRadius else GroupInnerRadius,
    bottomStart = if (isLast) GroupOuterRadius else GroupInnerRadius,
    bottomEnd = if (isLast) GroupOuterRadius else GroupInnerRadius
)

private fun readableBookmarkUrl(url: String): String =
    url.removePrefix("https://").removePrefix("http://").removePrefix("www.").removeSuffix("/")

private fun sortBookmarks(items: List<Bookmark>, sortKey: BookmarksSortKey, sortOrder: ListSortOrder): List<Bookmark> {
    val sorted = when (sortKey) {
        BookmarksSortKey.TITLE -> items.sortedBy { it.title.ifBlank { it.url }.lowercase() }
        BookmarksSortKey.LAST_VISIT -> items.sortedBy { it.lastVisit }
        BookmarksSortKey.DATE_ADDED -> items.sortedBy { it.addedAt }
    }
    return if (sortOrder == ListSortOrder.DESCENDING) sorted.reversed() else sorted
}

private fun filterAndSortBookmarks(
    items: List<Bookmark>,
    query: String,
    sortKey: BookmarksSortKey,
    sortOrder: ListSortOrder
): List<Bookmark> {
    val filtered = if (query.isBlank()) items else {
        val q = query.trim().lowercase()
        items.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
    }
    return sortBookmarks(filtered, sortKey, sortOrder)
}

private fun sectionLetterForText(raw: String): String {
    val first = raw.trimStart().firstOrNull() ?: return "#"
    return if (first.isLetter()) first.uppercaseChar().toString() else if (first.isDigit()) first.toString() else "#"
}
