package org.modafox.browser.settings.browser

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import kotlinx.coroutines.delay
import org.modafox.browser.R
import org.modafox.browser.browser.DefaultSearchShortcuts
import org.modafox.browser.browser.SearchShortcut
import org.modafox.browser.browser.SearchShortcutIcon
import org.modafox.browser.browser.SearchShortcutIconVisual
import org.modafox.browser.browser.deleteSearchShortcut
import org.modafox.browser.browser.home.HomeTileIconFetcher
import org.modafox.browser.browser.isSearchShortcutsEnabled
import org.modafox.browser.browser.isValidSearchShortcutUrl
import org.modafox.browser.browser.isValidShortcutKeyword
import org.modafox.browser.browser.newSearchShortcutId
import org.modafox.browser.browser.normalizeShortcutKeyword
import org.modafox.browser.browser.resetDefaultSearchShortcuts
import org.modafox.browser.browser.searchShortcuts
import org.modafox.browser.browser.setSearchShortcutsEnabled
import org.modafox.browser.browser.shortcutHomeUrl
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
            .heightIn(min = 66.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SearchShortcutIcon(
            shortcut = shortcut,
            size = 38.dp,
            modifier = Modifier.alpha(if (dimmed) 0.5f else 1f)
        )
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = shortcut.name,
                    color = colors.onSurface.copy(alpha = if (dimmed) 0.65f else 1f),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (dimmed) colors.surfaceVariant else colors.primary.copy(alpha = 0.14f)
                        )
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = shortcut.keyword,
                        color = if (dimmed) colors.secondaryText else colors.primary,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1
                    )
                }
            }
            Text(
                text = shortcut.searchUrlTemplate,
                color = colors.secondaryText,
                fontSize = 12.5.sp,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp)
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
    val context = LocalContext.current
    val colors = LocalModaFoxColors.current
    var keyword by remember { mutableStateOf(initial?.keyword.orEmpty()) }
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var urlTemplate by remember { mutableStateOf(initial?.searchUrlTemplate.orEmpty()) }
    var nameManuallyEdited by remember { mutableStateOf(initial != null) }
    var keywordError by remember { mutableStateOf<String?>(null) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var urlError by remember { mutableStateOf<String?>(null) }

    val previewOrigin = remember(urlTemplate) { shortcutHomeUrl(urlTemplate, assumeHttps = true) }
    val previewHost = remember(previewOrigin) {
        if (previewOrigin.isEmpty()) "" else Uri.parse(previewOrigin).host.orEmpty().removePrefix("www.")
    }
    var debouncedOrigin by remember { mutableStateOf(previewOrigin) }
    var liveIcon by remember { mutableStateOf<Bitmap?>(null) }
    var isFetching by remember { mutableStateOf(false) }

    LaunchedEffect(previewOrigin) {
        if (previewOrigin.isEmpty()) {
            debouncedOrigin = ""
            liveIcon = null
            isFetching = false
            return@LaunchedEffect
        }
        val cached = HomeTileIconFetcher.cached(previewOrigin)
        if (cached != null) liveIcon = cached
        delay(360L)
        debouncedOrigin = previewOrigin
        val needTitle = initial == null && !nameManuallyEdited
        isFetching = true
        val (fetchedIcon, fetchedTitle) = HomeTileIconFetcher.loadPreview(
            context = context,
            pageUrl = previewOrigin,
            needTitle = needTitle
        )
        if (fetchedIcon != null) liveIcon = fetchedIcon
        if (needTitle && !fetchedTitle.isNullOrBlank()) {
            name = fetchedTitle
            nameError = null
        }
        isFetching = false
    }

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
            val previewTitle = name.trim().ifBlank {
                previewHost.ifBlank { stringResource(R.string.search_shortcuts_preview_placeholder) }
            }
            val previewKeyword = normalizeShortcutKeyword(keyword)
            val previewSubtitle = when {
                isFetching -> stringResource(R.string.search_shortcuts_preview_fetching)
                previewKeyword.isNotEmpty() && previewHost.isNotEmpty() -> "$previewKeyword · $previewHost"
                previewHost.isNotEmpty() -> previewHost
                else -> stringResource(R.string.search_shortcuts_preview_hint)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SearchShortcutIconVisual(
                    homeUrl = debouncedOrigin,
                    label = previewTitle,
                    shortcutId = initial?.id,
                    size = 42.dp,
                    fetchedBitmap = liveIcon,
                    isFetching = isFetching
                )
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = previewTitle,
                        color = colors.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = previewSubtitle,
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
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
                onValueChange = {
                    name = it
                    nameManuallyEdited = it.isNotBlank()
                    nameError = null
                },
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
