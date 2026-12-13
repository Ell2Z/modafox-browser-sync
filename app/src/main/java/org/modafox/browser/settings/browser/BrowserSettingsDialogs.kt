package org.modafox.browser.settings.browser
import org.modafox.browser.browser.home.HOMEPAGE_SEARCH_ENGINE
import org.modafox.browser.tabs.InactiveTabsPolicy
import org.modafox.browser.browser.home.HOMEPAGE_MODAFOX
import org.modafox.browser.browser.home.HOMEPAGE_CUSTOM
import org.modafox.browser.browser.home.normalizeCustomHomepageUrl
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import org.modafox.browser.browser.home.HOMEPAGE_DESIGN_EXTENDED
import org.modafox.browser.browser.home.HOMEPAGE_DESIGN_SIMPLE
import org.modafox.browser.browser.home.defaultHomepageDesign

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import org.modafox.browser.ui.ModaFoxRadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.settings.common.SettingsPickerOptionBottomSpacing
import org.modafox.browser.settings.common.SettingsPickerOptionContentPadding
import org.modafox.browser.setup.DefaultChip
import org.modafox.browser.setup.SelectableCard
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
private fun SameAsNormalOption(selected: Boolean, descRes: Int, onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    SelectableCard(
        selected = selected, onClick = onClick,
        cardBackground = colors.surfaceVariant, primary = colors.primary,
        contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
    ) {
        ModaFoxRadioButton(selected = selected)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(stringResource(R.string.search_same_as_normal), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(stringResource(descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        }
        DefaultChip(stringResource(R.string.default_label), colors.primary)
    }
}

@Composable
fun SearchEngineDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    titleRes: Int = R.string.choose_search_engine,
    showSameAsNormal: Boolean = false
) {
    val colors = LocalModaFoxColors.current
    var selected by remember(current) { mutableStateOf(current) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { androidx.preference.PreferenceManager.getDefaultSharedPreferences(context) }
    var customEngines by remember { mutableStateOf(org.modafox.browser.browser.customSearchEngines(prefs)) }
    var editorTarget by remember { mutableStateOf<org.modafox.browser.browser.CustomSearchEngine?>(null) }
    var customEditorOpen by remember { mutableStateOf(false) }
    val fallback = if (showSameAsNormal) org.modafox.browser.browser.SameAsNormalMode else org.modafox.browser.browser.DefaultSearchEngine

    if (customEditorOpen) {
        CustomEngineEditorDialog(
            initial = editorTarget,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onSave = { engine ->
                org.modafox.browser.browser.saveCustomSearchEngine(prefs, engine)
                customEngines = org.modafox.browser.browser.customSearchEngines(prefs)
                selected = engine.key
                customEditorOpen = false
            },
            onDismiss = { customEditorOpen = false }
        )
    }

    ModaFoxDialog(
        title = stringResource(titleRes),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { onConfirm(selected) }) {
                    Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        if (showSameAsNormal) {
            SameAsNormalOption(
                selected = selected == org.modafox.browser.browser.SameAsNormalMode,
                descRes = R.string.search_engine_same_as_normal_desc,
                onClick = { selected = org.modafox.browser.browser.SameAsNormalMode }
            )
        }
        data class EngineOption(val key: String, val titleRes: Int, val descRes: Int, val showDefault: Boolean)
        listOf(
            EngineOption("brave", R.string.engine_brave, R.string.engine_brave_desc, true),
            EngineOption("google", R.string.engine_google, R.string.engine_google_desc, false),
            EngineOption("duckduckgo", R.string.engine_duckduckgo, R.string.engine_duckduckgo_desc, false),
            EngineOption("ecosia", R.string.engine_ecosia, R.string.engine_ecosia_desc, false)
        ).forEach { option ->
            val sel = selected == option.key
            SelectableCard(
                selected = sel, onClick = { selected = option.key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                if (option.showDefault && !showSameAsNormal) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
        CustomEngineOptions(
            engines = customEngines.filter { it.hasSearch },
            selected = selected,
            onSelect = { selected = it },
            onEdit = { editorTarget = it; customEditorOpen = true },
            onDelete = { engine ->
                org.modafox.browser.browser.removeCustomSearchEngine(prefs, engine)
                customEngines = org.modafox.browser.browser.customSearchEngines(prefs)
                if (selected == engine.key) selected = fallback
            },
            onAdd = { editorTarget = null; customEditorOpen = true }
        )
    }
}

@Composable
fun HomepageDialog(
    current: String,
    currentCustomUrl: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var selected by remember(current) { mutableStateOf(current) }
    var customUrl by remember(currentCustomUrl) { mutableStateOf(currentCustomUrl) }
    var customUrlError by remember { mutableStateOf(false) }

    ModaFoxDialog(
        title = stringResource(R.string.choose_homepage),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(
                    onClick = {
                        if (selected == HOMEPAGE_CUSTOM) {
                            val normalized = normalizeCustomHomepageUrl(customUrl)
                            if (normalized == null) customUrlError = true else onConfirm(selected, normalized)
                        } else {
                            onConfirm(selected, currentCustomUrl)
                        }
                    }
                ) {
                    Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        data class HomepageOption(val key: String, val titleRes: Int, val descRes: Int, val showDefault: Boolean)
        listOf(
            HomepageOption(HOMEPAGE_MODAFOX, R.string.homepage_modafox, R.string.homepage_modafox_desc, true),
            HomepageOption(HOMEPAGE_SEARCH_ENGINE, R.string.homepage_search_engine, R.string.homepage_search_engine_desc, false),
            HomepageOption(HOMEPAGE_CUSTOM, R.string.homepage_custom, R.string.homepage_custom_desc, false)
        ).forEach { option ->
            val sel = selected == option.key
            SelectableCard(
                selected = sel, onClick = { selected = option.key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                if (option.showDefault) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
            if (option.key == HOMEPAGE_CUSTOM && sel) {
                ModaFoxOutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it; customUrlError = false },
                    label = { Text(stringResource(R.string.homepage_custom_url_hint)) },
                    singleLine = true,
                    isError = customUrlError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    supportingText = {
                        Text(
                            stringResource(if (customUrlError) R.string.homepage_custom_url_error else R.string.homepage_custom_url_helper),
                            color = if (customUrlError) colors.colorError else colors.secondaryText,
                            fontSize = 12.sp
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp)
                )
            }
        }
    }
}

@Composable
fun InactiveTabsDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var selected by remember(current) { mutableStateOf(current) }

    ModaFoxDialog(
        title = stringResource(R.string.delete_inactive_tabs_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { onConfirm(selected) }) {
                    Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Text(
            stringResource(R.string.delete_inactive_tabs_dialog_desc),
            color = colors.secondaryText, fontSize = 13.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        )
        data class InactiveTabsOption(val key: String, val titleRes: Int)
        listOf(
            InactiveTabsOption(InactiveTabsPolicy.NEVER, R.string.delete_inactive_tabs_summary_never),
            InactiveTabsOption(InactiveTabsPolicy.AFTER_1_DAY, R.string.delete_inactive_tabs_summary_1_day),
            InactiveTabsOption(InactiveTabsPolicy.AFTER_1_WEEK, R.string.delete_inactive_tabs_summary_1_week),
            InactiveTabsOption(InactiveTabsPolicy.AFTER_1_MONTH, R.string.delete_inactive_tabs_summary_1_month)
        ).forEach { option ->
            val sel = selected == option.key
            SelectableCard(
                selected = sel, onClick = { selected = option.key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                if (option.key == InactiveTabsPolicy.DEFAULT) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
    }
}

@Composable
fun SuspendInactiveTabsDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var selected by remember(current) { mutableStateOf(current) }

    ModaFoxDialog(
        title = stringResource(R.string.suspend_inactive_tabs_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { onConfirm(selected) }) {
                    Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Text(
            stringResource(R.string.suspend_inactive_tabs_dialog_desc),
            color = colors.secondaryText, fontSize = 13.sp,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
        )
        data class SuspendOption(val key: String, val titleRes: Int)
        listOf(
            SuspendOption(org.modafox.browser.tabs.TabSuspendPolicy.NEVER, R.string.suspend_inactive_tabs_never),
            SuspendOption(org.modafox.browser.tabs.TabSuspendPolicy.AFTER_15_MIN, R.string.suspend_inactive_tabs_15_min),
            SuspendOption(org.modafox.browser.tabs.TabSuspendPolicy.AFTER_1_HOUR, R.string.suspend_inactive_tabs_1_hour),
            SuspendOption(org.modafox.browser.tabs.TabSuspendPolicy.AFTER_6_HOURS, R.string.suspend_inactive_tabs_6_hours),
            SuspendOption(org.modafox.browser.tabs.TabSuspendPolicy.AFTER_1_DAY, R.string.suspend_inactive_tabs_1_day)
        ).forEach { option ->
            val sel = selected == option.key
            SelectableCard(
                selected = sel, onClick = { selected = option.key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                if (option.key == org.modafox.browser.tabs.TabSuspendPolicy.DEFAULT) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
    }
}

@Composable
fun HomepageDesignDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val defaultDesign = remember(context) { defaultHomepageDesign(context) }
    var selected by remember(current) { mutableStateOf(current) }

    ModaFoxDialog(
        title = stringResource(R.string.choose_homepage_design),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { onConfirm(selected) }) {
                    Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        data class DesignOption(val key: String, val titleRes: Int, val descRes: Int)
        listOf(
            DesignOption(HOMEPAGE_DESIGN_SIMPLE, R.string.homepage_design_simple, R.string.homepage_design_simple_desc),
            DesignOption(HOMEPAGE_DESIGN_EXTENDED, R.string.homepage_design_extended, R.string.homepage_design_extended_desc)
        ).forEach { option ->
            val sel = selected == option.key
            SelectableCard(
                selected = sel, onClick = { selected = option.key },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
            ) {
                ModaFoxRadioButton(selected = sel)
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                if (option.key == defaultDesign) DefaultChip(stringResource(R.string.default_label), colors.primary)
            }
        }
    }
}
