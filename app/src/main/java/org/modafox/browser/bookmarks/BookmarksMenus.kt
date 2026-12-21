package org.modafox.browser.bookmarks

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Abc
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.modafox.browser.R
import org.modafox.browser.ui.IncognitoIcon
import org.modafox.browser.ui.listscreen.ListMenuItem
import org.modafox.browser.ui.listscreen.ListSortOrder
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun BookmarksSortMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    sortKey: BookmarksSortKey,
    sortOrder: ListSortOrder,
    onSortByTitle: () -> Unit,
    onSortByLastVisit: () -> Unit,
    onSortByDateAdded: () -> Unit,
    onSortAscending: () -> Unit,
    onSortDescending: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground
    ) {
        ListMenuItem(Icons.Filled.Abc, stringResource(R.string.history_sort_by_title), sortKey == BookmarksSortKey.TITLE) {
            onDismiss(); onSortByTitle()
        }
        ListMenuItem(Icons.Filled.DateRange, stringResource(R.string.history_sort_by_last_visit), sortKey == BookmarksSortKey.LAST_VISIT) {
            onDismiss(); onSortByLastVisit()
        }
        ListMenuItem(Icons.Filled.BookmarkBorder, stringResource(R.string.bookmarks_sort_by_date_added), sortKey == BookmarksSortKey.DATE_ADDED) {
            onDismiss(); onSortByDateAdded()
        }
        HorizontalDivider(color = colors.divider)
        ListMenuItem(Icons.Filled.ArrowUpward, stringResource(R.string.history_sort_ascending), sortOrder == ListSortOrder.ASCENDING) {
            onDismiss(); onSortAscending()
        }
        ListMenuItem(Icons.Filled.ArrowDownward, stringResource(R.string.history_sort_descending), sortOrder == ListSortOrder.DESCENDING) {
            onDismiss(); onSortDescending()
        }
    }
}

@Composable
fun BookmarksMoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onImportClick: () -> Unit,
    onExportClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground
    ) {
        ListMenuItem(Icons.Filled.FileUpload, stringResource(R.string.bookmarks_import), checked = false) {
            onDismiss(); onImportClick()
        }
        HorizontalDivider(color = colors.divider)
        ListMenuItem(Icons.Filled.FileDownload, stringResource(R.string.bookmarks_export), checked = false) {
            onDismiss(); onExportClick()
        }
    }
}

@Composable
fun BookmarksSelectionItemOptionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    openUrlCount: Int,
    onOpenInNewTabs: () -> Unit,
    onOpenInIncognitoTabs: () -> Unit,
    onMoveTo: () -> Unit,
    showRename: Boolean,
    onRename: () -> Unit,
    showEdit: Boolean,
    onEdit: () -> Unit,
    showCopyLink: Boolean,
    onCopyLink: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground
    ) {
        if (openUrlCount > 0) {
            ListMenuItem(
                Icons.AutoMirrored.Filled.OpenInNew,
                stringResource(if (openUrlCount > 1) R.string.open_in_new_tabs else R.string.link_open_in_new_tab),
                checked = false
            ) {
                onDismiss(); onOpenInNewTabs()
            }
            ListMenuItem(
                IncognitoIcon,
                stringResource(if (openUrlCount > 1) R.string.open_in_incognito_tabs else R.string.link_open_incognito),
                checked = false
            ) {
                onDismiss(); onOpenInIncognitoTabs()
            }
            HorizontalDivider(color = colors.divider)
        }
        ListMenuItem(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.bookmarks_move_to), checked = false) {
            onDismiss(); onMoveTo()
        }
        if (showRename) {
            HorizontalDivider(color = colors.divider)
            ListMenuItem(Icons.Filled.Edit, stringResource(R.string.bookmarks_rename_folder), checked = false) {
                onDismiss(); onRename()
            }
        }
        if (showEdit) {
            HorizontalDivider(color = colors.divider)
            ListMenuItem(Icons.Filled.Edit, stringResource(R.string.bookmarks_edit_bookmark), checked = false) {
                onDismiss(); onEdit()
            }
        }
        if (showCopyLink) {
            HorizontalDivider(color = colors.divider)
            ListMenuItem(Icons.Filled.ContentCopy, stringResource(R.string.bookmarks_copy_link), checked = false) {
                onDismiss(); onCopyLink()
            }
        }
    }
}

@Composable
fun BookmarkItemContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    showOpenInTabs: Boolean = true,
    onOpenInNewTab: () -> Unit,
    onOpenInIncognito: () -> Unit,
    onEdit: () -> Unit,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
    onMoveTo: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground
    ) {
        if (showOpenInTabs) {
            ListMenuItem(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.link_open_in_new_tab), checked = false) {
                onDismiss(); onOpenInNewTab()
            }
            ListMenuItem(IncognitoIcon, stringResource(R.string.link_open_incognito), checked = false) {
                onDismiss(); onOpenInIncognito()
            }
            HorizontalDivider(color = colors.divider)
        }
        ListMenuItem(Icons.Filled.Edit, stringResource(R.string.bookmarks_edit_bookmark), checked = false) {
            onDismiss(); onEdit()
        }
        ListMenuItem(Icons.Filled.ContentCopy, stringResource(R.string.bookmarks_copy_link), checked = false) {
            onDismiss(); onCopyLink()
        }
        ListMenuItem(Icons.Filled.Share, stringResource(R.string.bookmarks_share), checked = false) {
            onDismiss(); onShare()
        }
        ListMenuItem(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.bookmarks_move_to), checked = false) {
            onDismiss(); onMoveTo()
        }
        HorizontalDivider(color = colors.divider)
        ListMenuItem(Icons.Filled.Delete, stringResource(R.string.action_delete), checked = false) {
            onDismiss(); onDelete()
        }
    }
}

@Composable
fun FolderItemContextMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    showOpenAll: Boolean,
    onOpenAllInNewTabs: () -> Unit,
    onRename: () -> Unit,
    onMoveTo: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground
    ) {
        if (showOpenAll) {
            ListMenuItem(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.bookmarks_open_all_in_new_tabs), checked = false) {
                onDismiss(); onOpenAllInNewTabs()
            }
            HorizontalDivider(color = colors.divider)
        }
        ListMenuItem(Icons.Filled.Edit, stringResource(R.string.bookmarks_rename_folder), checked = false) {
            onDismiss(); onRename()
        }
        ListMenuItem(Icons.AutoMirrored.Filled.DriveFileMove, stringResource(R.string.bookmarks_move_to), checked = false) {
            onDismiss(); onMoveTo()
        }
        HorizontalDivider(color = colors.divider)
        ListMenuItem(Icons.Filled.Delete, stringResource(R.string.action_delete), checked = false) {
            onDismiss(); onDelete()
        }
    }
}
