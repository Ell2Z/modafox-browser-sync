package org.modafox.browser.settings.browser

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_ORDER
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_BOOKMARKS
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_ENGINES
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_FAVORITES
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_HISTORY
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_PASTE
import org.modafox.browser.browser.suggestions.PREF_SUGGESTIONS_SHOW_TABS
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_BOOKMARKS
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_HISTORY
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_MIXED
import org.modafox.browser.browser.suggestions.SUGGESTIONS_ORDER_WEB
import org.modafox.browser.settings.common.SettingsPickerOptionBottomSpacing
import org.modafox.browser.settings.common.SettingsPickerOptionContentPadding
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.setup.DefaultChip
import org.modafox.browser.setup.SelectableCard
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxRadioButton
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors

private class SuggestionChoice<T>(val value: T, val label: String, val description: String? = null)

@Composable
fun SuggestionSettingsSection(hideStatusBar: Boolean, hideSystemNavigation: Boolean) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val showHistory = rememberBooleanPref(prefs, PREF_SUGGESTIONS_SHOW_HISTORY, true)
    val showBookmarks = rememberBooleanPref(prefs, PREF_SUGGESTIONS_SHOW_BOOKMARKS, true)

    SettingsSectionLabel(stringResource(R.string.pref_category_suggestions))
    SettingsSection(colors.cardBackground) {
        SuggestionChoiceRow(
            icon = Icons.AutoMirrored.Filled.Sort,
            title = stringResource(R.string.suggestions_order_title),
            initial = prefs.getString(PREF_SUGGESTIONS_ORDER, SUGGESTIONS_ORDER_BOOKMARKS) ?: SUGGESTIONS_ORDER_BOOKMARKS,
            defaultValue = SUGGESTIONS_ORDER_BOOKMARKS,
            choices = listOf(
                SuggestionChoice(SUGGESTIONS_ORDER_BOOKMARKS, stringResource(R.string.suggestions_order_bookmarks)),
                SuggestionChoice(SUGGESTIONS_ORDER_HISTORY, stringResource(R.string.suggestions_order_history)),
                SuggestionChoice(SUGGESTIONS_ORDER_WEB, stringResource(R.string.suggestions_order_web)),
                SuggestionChoice(SUGGESTIONS_ORDER_MIXED, stringResource(R.string.suggestions_order_mixed), stringResource(R.string.suggestions_order_mixed_desc))
            ),
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onSave = { prefs.edit().putString(PREF_SUGGESTIONS_ORDER, it).apply() }
        )
        SuggestionSwitchRow(Icons.Filled.Bookmark, R.string.suggestions_show_bookmarks_title, R.string.suggestions_show_bookmarks_summary, showBookmarks, prefs, PREF_SUGGESTIONS_SHOW_BOOKMARKS)
        SuggestionSwitchRow(Icons.Filled.History, R.string.suggestions_show_history_title, R.string.suggestions_show_history_summary, showHistory, prefs, PREF_SUGGESTIONS_SHOW_HISTORY)
        SuggestionSwitchRow(Icons.Filled.Tab, R.string.suggestions_show_tabs_title, R.string.suggestions_show_tabs_summary, rememberBooleanPref(prefs, PREF_SUGGESTIONS_SHOW_TABS, true), prefs, PREF_SUGGESTIONS_SHOW_TABS)
        SuggestionSwitchRow(Icons.Filled.Star, R.string.suggestions_show_favorites_title, R.string.suggestions_show_favorites_summary, rememberBooleanPref(prefs, PREF_SUGGESTIONS_SHOW_FAVORITES, true), prefs, PREF_SUGGESTIONS_SHOW_FAVORITES)
        SuggestionSwitchRow(Icons.Filled.ContentPaste, R.string.suggestions_show_paste_title, R.string.suggestions_show_paste_summary, rememberBooleanPref(prefs, PREF_SUGGESTIONS_SHOW_PASTE, true), prefs, PREF_SUGGESTIONS_SHOW_PASTE)
        SuggestionSwitchRow(Icons.Filled.TravelExplore, R.string.suggestions_show_engines_title, R.string.suggestions_show_engines_summary, rememberBooleanPref(prefs, PREF_SUGGESTIONS_SHOW_ENGINES, true), prefs, PREF_SUGGESTIONS_SHOW_ENGINES)
    }
}

@Composable
private fun rememberBooleanPref(prefs: SharedPreferences, key: String, defaultValue: Boolean): MutableState<Boolean> =
    remember(key) { mutableStateOf(prefs.getBoolean(key, defaultValue)) }

@Composable
private fun SuggestionSwitchRow(
    icon: ImageVector,
    titleRes: Int,
    summaryRes: Int,
    state: MutableState<Boolean>,
    prefs: SharedPreferences,
    key: String
) {
    SettingsRow(
        icon = icon,
        title = stringResource(titleRes),
        summary = stringResource(summaryRes),
        colors = LocalModaFoxColors.current,
        onClick = {
            state.value = !state.value
            prefs.edit().putBoolean(key, state.value).apply()
        },
        trailing = { ModaFoxSwitch(checked = state.value) }
    )
}

@Composable
private fun <T> SuggestionChoiceRow(
    icon: ImageVector,
    title: String,
    initial: T,
    defaultValue: T,
    choices: List<SuggestionChoice<T>>,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onSave: (T) -> Unit
) {
    val colors = LocalModaFoxColors.current
    var current by remember { mutableStateOf(initial) }
    var dialogOpen by remember { mutableStateOf(false) }

    SettingsRow(
        icon = icon,
        title = title,
        summary = choices.firstOrNull { it.value == current }?.label ?: "",
        colors = colors,
        onClick = { dialogOpen = true }
    )

    if (dialogOpen) {
        var selected by remember { mutableStateOf(current) }
        ModaFoxDialog(
            title = title,
            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
            onDismiss = { dialogOpen = false },
            footer = {
                Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { dialogOpen = false }) {
                        Text(stringResource(android.R.string.cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                    TextButton(onClick = {
                        current = selected
                        onSave(selected)
                        dialogOpen = false
                    }) {
                        Text(stringResource(android.R.string.ok), color = colors.primary, fontWeight = FontWeight.Medium)
                    }
                }
            }
        ) {
            choices.forEach { choice ->
                val sel = selected == choice.value
                SelectableCard(
                    selected = sel, onClick = { selected = choice.value },
                    cardBackground = colors.surfaceVariant, primary = colors.primary,
                    contentPadding = SettingsPickerOptionContentPadding, bottomSpacing = SettingsPickerOptionBottomSpacing
                ) {
                    ModaFoxRadioButton(selected = sel)
                    Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                        Text(choice.label, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        if (choice.description != null) {
                            Text(choice.description, color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                    if (choice.value == defaultValue) DefaultChip(stringResource(R.string.default_label), colors.primary)
                }
            }
        }
    }
}
