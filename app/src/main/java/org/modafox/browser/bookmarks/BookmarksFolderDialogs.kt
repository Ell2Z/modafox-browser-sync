package org.modafox.browser.bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Storage

import org.modafox.browser.R

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogCancelFooter
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun CreateBookmarkFolderDialog(
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = LocalModaFoxColors.current
    var name by remember { mutableStateOf("") }

    ModaFoxDialog(
        title = stringResource(R.string.bookmarks_new_folder_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }, enabled = name.isNotBlank()) {
                    Text(stringResource(R.string.bookmarks_folder_create), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        ModaFoxOutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.bookmarks_folder_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun CreateBookmarkDialog(
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit
) {
    BookmarkUrlDialog(
        dialogTitle = stringResource(R.string.bookmarks_new_bookmark_title),
        confirmLabel = stringResource(R.string.action_add),
        initialTitle = "",
        initialUrl = "",
        key = Unit,
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

@Composable
fun EditBookmarkDialog(
    bookmark: Bookmark,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit
) {
    BookmarkUrlDialog(
        dialogTitle = stringResource(R.string.bookmarks_edit_bookmark),
        confirmLabel = stringResource(R.string.action_save),
        initialTitle = bookmark.title,
        initialUrl = bookmark.url,
        key = bookmark.url,
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}

@Composable
private fun BookmarkUrlDialog(
    dialogTitle: String,
    confirmLabel: String,
    initialTitle: String,
    initialUrl: String,
    key: Any,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit
) {
    val colors = LocalModaFoxColors.current
    var title by remember(key) { mutableStateOf(initialTitle) }
    var url by remember(key) { mutableStateOf(initialUrl) }

    ModaFoxDialog(
        title = dialogTitle,
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { if (url.isNotBlank()) onConfirm(title.trim(), url.trim()) }, enabled = url.isNotBlank()) {
                    Text(confirmLabel, color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Column(Modifier.fillMaxWidth()) {
            ModaFoxOutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.bookmarks_bookmark_title_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
            ModaFoxOutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text(stringResource(R.string.bookmarks_bookmark_url_hint)) },
                singleLine = false,
                maxLines = 4,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
fun RenameBookmarkFolderDialog(
    folder: BookmarkFolder,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = LocalModaFoxColors.current
    var name by remember(folder.id) { mutableStateOf(folder.name) }

    ModaFoxDialog(
        title = stringResource(R.string.bookmarks_rename_folder),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { if (name.isNotBlank()) onConfirm(name.trim()) }, enabled = name.isNotBlank()) {
                    Text(stringResource(R.string.action_save), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        ModaFoxOutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text(stringResource(R.string.bookmarks_folder_name_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun MoveToFolderDialog(
    tree: List<FolderTreeEntry>,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit,
    title: String = stringResource(R.string.bookmarks_move_to_title),
    currentFolderId: Long? = null,
    highlightCurrent: Boolean = false,
    onCreateFolderClick: (() -> Unit)? = null
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = title,
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            if (onCreateFolderClick == null) {
                ModaFoxDialogCancelFooter(onDismiss)
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onCreateFolderClick) {
                        Text(stringResource(R.string.bookmarks_new_folder_title), color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    ) {
        Column(Modifier.fillMaxWidth()) {
            MoveToFolderRow(
                name = stringResource(R.string.bookmarks_title),
                depth = 0,
                isCurrent = highlightCurrent && currentFolderId == null
            ) { onSelect(null) }
            if (tree.isNotEmpty()) {
                HorizontalDivider(color = colors.divider, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            tree.forEach { entry ->
                MoveToFolderRow(
                    name = entry.folder.name,
                    depth = entry.depth + 1,
                    isCurrent = highlightCurrent && currentFolderId == entry.folder.id
                ) { onSelect(entry.folder.id) }
            }
        }
    }
}

@Composable
fun BookmarksFormatPickerDialog(
    title: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSelectHtml: () -> Unit,
    onSelectSqlite: () -> Unit
) {
    ModaFoxDialog(
        title = title,
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = { ModaFoxDialogCancelFooter(onDismiss) }
    ) {
        Column(Modifier.fillMaxWidth()) {
            BookmarksFormatRow(
                icon = androidx.compose.material.icons.Icons.Filled.Description,
                name = stringResource(R.string.bookmarks_format_html),
                description = stringResource(R.string.bookmarks_format_html_desc),
                onClick = onSelectHtml
            )
            BookmarksFormatRow(
                icon = androidx.compose.material.icons.Icons.Filled.Storage,
                name = stringResource(R.string.bookmarks_format_sqlite),
                description = stringResource(R.string.bookmarks_format_sqlite_desc),
                onClick = onSelectSqlite
            )
        }
    }
}

@Composable
private fun BookmarksFormatRow(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, description: String, onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(22.dp))
        Column(Modifier.padding(start = 14.dp)) {
            Text(name, color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(description, color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun MoveToFolderRow(name: String, depth: Int, isCurrent: Boolean, onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(if (isCurrent) Modifier.background(colors.primary.copy(alpha = 0.12f)) else Modifier)
            .clickable(onClick = onClick)
            .padding(start = (12 + depth * 18).dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
    ) {
        Icon(
            androidx.compose.material.icons.Icons.Filled.Folder,
            contentDescription = null,
            tint = if (isCurrent) colors.primary else colors.iconTint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            name,
            color = if (isCurrent) colors.primary else colors.onSurface,
            fontSize = 14.sp,
            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)
        )
        if (isCurrent) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.Check,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
