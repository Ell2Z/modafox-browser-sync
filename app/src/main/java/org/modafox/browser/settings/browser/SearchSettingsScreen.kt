package org.modafox.browser.settings.browser

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.DefaultSearchEngine
import org.modafox.browser.browser.IncognitoSearchEngineKey
import org.modafox.browser.browser.IncognitoSearchSuggestionsEnabledKey
import org.modafox.browser.browser.SameAsNormalMode
import org.modafox.browser.browser.SearchEngineKey
import org.modafox.browser.browser.SearchSuggestionsEnabledKey
import org.modafox.browser.browser.customSearchEngineFor
import org.modafox.browser.browser.enabledSearchShortcuts
import org.modafox.browser.browser.incognitoSearchEngineSetting
import org.modafox.browser.browser.isIncognitoSearchSuggestionsEnabled
import org.modafox.browser.browser.isSearchShortcutsEnabled
import org.modafox.browser.browser.isSearchSuggestionsEnabled
import org.modafox.browser.browser.migrateLegacyCustomEngines
import org.modafox.browser.settings.SettingsActivity
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.ui.IncognitoIcon
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun SearchSettingsPane(
    activity: SettingsActivity,
    onSuggestionsClick: () -> Unit,
    onShortcutsClick: () -> Unit = {}
) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity).also { migrateLegacyCustomEngines(it) } }
    var searchEngine by remember { mutableStateOf(prefs.getString(SearchEngineKey, DefaultSearchEngine) ?: DefaultSearchEngine) }
    var searchSuggestionsEnabled by remember { mutableStateOf(isSearchSuggestionsEnabled(prefs)) }
    var shortcutsEnabled by remember { mutableStateOf(isSearchShortcutsEnabled(prefs)) }
    var activeShortcuts by remember { mutableStateOf(enabledSearchShortcuts(prefs)) }
    var incognitoSearchEngine by remember { mutableStateOf(incognitoSearchEngineSetting(prefs)) }
    var incognitoSearchSuggestionsEnabled by remember { mutableStateOf(isIncognitoSearchSuggestionsEnabled(prefs)) }
    var incognitoSearchHistory by remember { mutableStateOf(prefs.getBoolean("incognito_search_history_enabled", false)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        shortcutsEnabled = isSearchShortcutsEnabled(prefs)
        activeShortcuts = enabledSearchShortcuts(prefs)
    }
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }

    var searchEngineDialogOpen by remember { mutableStateOf(false) }
    var incognitoSearchEngineDialogOpen by remember { mutableStateOf(false) }

    val colors = LocalModaFoxColors.current
    val effectiveIncognitoEngine = if (incognitoSearchEngine == SameAsNormalMode) searchEngine else incognitoSearchEngine

    SettingsScreenScaffold(
        overlay = {
            if (searchEngineDialogOpen) {
                SearchEngineDialog(
                    current = searchEngine,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { selected ->
                        searchEngineDialogOpen = false
                        prefs.edit().putString(SearchEngineKey, selected).apply()
                        searchEngine = selected
                    },
                    onDismiss = { searchEngineDialogOpen = false }
                )
            }
            if (incognitoSearchEngineDialogOpen) {
                SearchEngineDialog(
                    current = incognitoSearchEngine,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { selected ->
                        incognitoSearchEngineDialogOpen = false
                        prefs.edit().putString(IncognitoSearchEngineKey, selected).apply()
                        incognitoSearchEngine = selected
                    },
                    onDismiss = { incognitoSearchEngineDialogOpen = false },
                    titleRes = R.string.incognito_search_engine_title,
                    showSameAsNormal = true
                )
            }
        }
    ) {
        SettingsSectionLabel(stringResource(R.string.pref_category_search))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Search,
                title = stringResource(R.string.search_engine),
                summary = searchEngineLabel(searchEngine),
                colors = colors,
                onClick = { searchEngineDialogOpen = true }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.ManageSearch,
                title = stringResource(R.string.search_suggestions_toggle_title),
                summary = if (searchSuggestionsEnabled) {
                    stringResource(R.string.search_suggestions_using_summary, searchEngineLabel(searchEngine))
                } else {
                    stringResource(R.string.search_suggestions_off_summary)
                },
                colors = colors,
                onClick = {
                    val newValue = !searchSuggestionsEnabled
                    prefs.edit().putBoolean(SearchSuggestionsEnabledKey, newValue).apply()
                    searchSuggestionsEnabled = newValue
                },
                trailing = { ModaFoxSwitch(checked = searchSuggestionsEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.ViewAgenda,
                title = stringResource(R.string.pref_category_suggestions),
                summary = stringResource(R.string.suggestions_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onSuggestionsClick
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.AlternateEmail,
                title = stringResource(R.string.search_shortcuts_title),
                summary = if (shortcutsEnabled && activeShortcuts.isNotEmpty()) {
                    stringResource(
                        R.string.search_shortcuts_summary_active,
                        activeShortcuts.size,
                        activeShortcuts.take(3).joinToString(", ") { it.keyword }
                    )
                } else {
                    stringResource(R.string.search_shortcuts_summary_off)
                },
                colors = colors,
                showChevron = true,
                onClick = onShortcutsClick
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_incognito))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Search,
                title = stringResource(R.string.incognito_search_engine_title),
                summary = if (incognitoSearchEngine == SameAsNormalMode) {
                    stringResource(R.string.search_same_as_normal_summary, searchEngineLabel(searchEngine))
                } else {
                    searchEngineLabel(incognitoSearchEngine)
                },
                colors = colors,
                onClick = { incognitoSearchEngineDialogOpen = true }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.ManageSearch,
                title = stringResource(R.string.incognito_search_suggestions_toggle_title),
                summary = if (incognitoSearchSuggestionsEnabled) {
                    stringResource(R.string.search_suggestions_using_summary, searchEngineLabel(effectiveIncognitoEngine))
                } else {
                    stringResource(R.string.search_suggestions_off_summary)
                },
                colors = colors,
                onClick = {
                    val newValue = !incognitoSearchSuggestionsEnabled
                    prefs.edit().putBoolean(IncognitoSearchSuggestionsEnabledKey, newValue).apply()
                    incognitoSearchSuggestionsEnabled = newValue
                },
                trailing = { ModaFoxSwitch(checked = incognitoSearchSuggestionsEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = IncognitoIcon,
                title = stringResource(R.string.incognito_search_history_title),
                summary = stringResource(R.string.incognito_search_history_summary),
                colors = colors,
                onClick = {
                    val newValue = !incognitoSearchHistory
                    prefs.edit().putBoolean("incognito_search_history_enabled", newValue).apply()
                    incognitoSearchHistory = newValue
                },
                trailing = { ModaFoxSwitch(checked = incognitoSearchHistory) }
            )
        }
    }
}

@Composable
private fun searchEngineLabel(engine: String): String {
    val context = LocalContext.current
    return when (engine) {
        "brave" -> stringResource(R.string.engine_brave)
        "duckduckgo" -> stringResource(R.string.engine_duckduckgo)
        "ecosia" -> stringResource(R.string.engine_ecosia)
        "google" -> stringResource(R.string.engine_google)
        else -> customSearchEngineFor(PreferenceManager.getDefaultSharedPreferences(context), engine)?.name
            ?: stringResource(R.string.engine_brave)
    }
}
