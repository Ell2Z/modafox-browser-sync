package org.modafox.browser.settings.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.RestartAlt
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.DefaultSearchShortcuts
import org.modafox.browser.browser.SearchShortcut
import org.modafox.browser.browser.deleteSearchShortcut
import org.modafox.browser.browser.isSearchShortcutsEnabled
import org.modafox.browser.browser.isValidSearchShortcutUrl
import org.modafox.browser.browser.isValidShortcutKeyword
import org.modafox.browser.browser.newSearchShortcutId
import org.modafox.browser.browser.normalizeShortcutKeyword
import org.modafox.browser.browser.resetDefaultSearchShortcuts
import org.modafox.browser.browser.searchShortcuts
import org.modafox.browser.browser.setSearchShortcutsEnabled
import org.modafox.browser.browser.upsertSearchShortcut
import org.modafox.browser.settings.SettingsActivity
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun SearchShortcutsPane(activity: SettingsActivity) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val colors = LocalModaFoxColors.current
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }

    var enabled by remember { mutableStateOf(isSearchShortcutsEnabled(prefs)) }
    var shortcuts by remember { mutableStateOf(searchShortcuts(prefs)) }
    var editingShortcut by remember { mutableStateOf<SearchShortcut?>(null) }
    var addingShortcut by remember { mutableStateOf(false) }

    val defaultsDiffer = remember(shortcuts) {
        val currentBuiltIns = shortcuts.filter { it.isBuiltIn }
        currentBuiltIns != DefaultSearchShortcuts
    }

    SettingsScreenScaffold(
        overlay = {
            if (addingShortcut || editingShortcut != null) {
                SearchShortcutEditorDialog(
                    initial = editingShortcut,
                    existingShortcuts = shortcuts,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onSave = { saved ->
                        shortcuts = upsertSearchShortcut(prefs, saved)
                        addingShortcut = false
                        editingShortcut = null
                    },
                    onDelete = editingShortcut?.takeIf { !it.isBuiltIn }?.let { target ->
                        {
                            shortcuts = deleteSearchShortcut(prefs, target.id)
                            editingShortcut = null
                        }
                    },
                    onDismiss = {
                        addingShortcut = false
                        editingShortcut = null
                    }
                )
            }
        }
    ) {
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.AlternateEmail,
                title = stringResource(R.string.search_shortcuts_enable_title),
                summary = stringResource(R.string.search_shortcuts_enable_summary),
                colors = colors,
                onClick = {
                    val next = !enabled
                    setSearchShortcutsEnabled(prefs, next)
                    enabled = next
                },
                trailing = { ModaFoxSwitch(checked = enabled) }
            )
        }

        SettingsSectionLabel(stringResource(R.string.search_shortcuts_section_list))
        SettingsSection(colors.cardBackground) {
            shortcuts.forEachIndexed { index, shortcut ->
                if (index > 0) RowDivider(colors.divider)
                ShortcutRow(
                    shortcut = shortcut,
                    masterEnabled = enabled,
                    onClick = { editingShortcut = shortcut },
                    onToggle = {
                        shortcuts = upsertSearchShortcut(prefs, shortcut.copy(enabled = !shortcut.enabled))
                    }
                )
            }
            if (shortcuts.isNotEmpty()) RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Add,
                title = stringResource(R.string.search_shortcuts_add),
                summary = stringResource(R.string.search_shortcuts_add_summary),
                colors = colors,
                onClick = { addingShortcut = true }
            )
            if (defaultsDiffer) {
                RowDivider(colors.divider)
                SettingsRow(
                    icon = Icons.Filled.RestartAlt,
                    title = stringResource(R.string.search_shortcuts_reset),
                    summary = "",
                    colors = colors,
                    onClick = { shortcuts = resetDefaultSearchShortcuts(prefs) }
                )
            }
        }
    }
}

@Composable
private fun ShortcutRow(
    shortcut: SearchShortcut,
    masterEnabled: Boolean,
    onClick: () -> Unit,
    onToggle: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val dimmed = !masterEnabled || !shortcut.enabled
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (dimmed) colors.surfaceVariant else colors.primary.copy(alpha = 0.14f)
                )
                .border(
                    width = 1.dp,
                    color = if (dimmed) colors.divider else colors.primary.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(8.dp)
                )
                .padding(horizontal = 8.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = shortcut.keyword,
                color = if (dimmed) colors.secondaryText else colors.primary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
            Text(
                text = shortcut.name,
                color = colors.onSurface,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 20.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = shortcut.searchUrlTemplate,
                color = colors.secondaryText,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable(onClick = onToggle)
                .padding(4.dp)
        ) {
            ModaFoxSwitch(checked = shortcut.enabled)
        }
    }
}

@Composable
private fun SearchShortcutEditorDialog(
    initial: SearchShortcut?,
    existingShortcuts: List<SearchShortcut>,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onSave: (SearchShortcut) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var keyword by remember { mutableStateOf(initial?.keyword.orEmpty()) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var urlTemplate by remember { mutableStateOf(initial?.searchUrlTemplate.orEmpty()) }
    var keywordError by remember { mutableStateOf<String?>(null) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }

    val invalidKeywordMsg = stringResource(R.string.search_shortcuts_keyword_invalid)
    val duplicateKeywordMsg = stringResource(R.string.search_shortcuts_keyword_duplicate)
    val nameRequiredMsg = stringResource(R.string.search_shortcuts_name_required)
    val urlInvalidMsg = stringResource(R.string.search_shortcuts_url_invalid)

    ModaFoxDialog(
        title = stringResource(
            if (initial == null) R.string.search_shortcuts_dialog_add_title else R.string.search_shortcuts_dialog_edit_title
        ),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            stringResource(R.string.action_delete),
                            color = colors.colorError,
                            fontWeight = FontWeight.Medium
                        )
                    }
                } else {
                    Spacer(Modifier)
                }
                Row {
                    TextButton(onClick = onDismiss) {
                        Text(
                            stringResource(R.string.action_cancel),
                            color = colors.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    TextButton(
                        onClick = {
                            val normKw = normalizeShortcutKeyword(keyword)
                            val trimmedName = name.trim()
                            val trimmedUrl = urlTemplate.trim()
                            val duplicate = existingShortcuts.any {
                                it.id != initial?.id && it.keyword == normKw
                            }
                            keywordError = when {
                                !isValidShortcutKeyword(normKw) -> invalidKeywordMsg
                                duplicate -> duplicateKeywordMsg
                                else -> null
                            }
                            nameError = if (trimmedName.isEmpty()) nameRequiredMsg else null
                            urlError = if (!isValidSearchShortcutUrl(trimmedUrl)) urlInvalidMsg else null
                            if (keywordError == null && nameError == null && urlError == null) {
                                onSave(
                                    SearchShortcut(
                                        id = initial?.id ?: newSearchShortcutId(),
                                        keyword = normKw,
                                        name = trimmedName,
                                        searchUrlTemplate = trimmedUrl,
                                        enabled = initial?.enabled ?: true,
                                        isBuiltIn = initial?.isBuiltIn ?: false
                                    )
                                )
                            }
                        }
                    ) {
                        Text(
                            stringResource(R.string.action_save),
                            color = colors.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
            ModaFoxOutlinedTextField(
                value = keyword,
                onValueChange = { keyword = it; keywordError = null },
                label = { Text(stringResource(R.string.search_shortcuts_keyword_label)) },
                singleLine = true,
                isError = keywordError != null,
                supportingText = keywordError?.let { err -> { Text(err, color = colors.colorError, fontSize = 12.sp) } },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            ModaFoxOutlinedTextField(
                value = name,
                onValueChange = { name = it; nameError = null },
                label = { Text(stringResource(R.string.search_shortcuts_name_label)) },
                singleLine = true,
                isError = nameError != null,
                supportingText = nameError?.let { err -> { Text(err, color = colors.colorError, fontSize = 12.sp) } },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            ModaFoxOutlinedTextField(
                value = urlTemplate,
                onValueChange = { urlTemplate = it; urlError = null },
                label = { Text(stringResource(R.string.search_shortcuts_url_label)) },
                singleLine = true,
                isError = urlError != null,
                supportingText = urlError?.let { err -> { Text(err, color = colors.colorError, fontSize = 12.sp) } },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
