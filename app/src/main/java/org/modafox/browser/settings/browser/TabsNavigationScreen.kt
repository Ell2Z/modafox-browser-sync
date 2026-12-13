package org.modafox.browser.settings.browser

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoDelete
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material.icons.filled.Workspaces
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.browser.delegates.PREF_REMEMBER_BROWSING_MODE
import org.modafox.browser.settings.SettingsActivity
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.settings.appearance.BackCloseTabDialog
import org.modafox.browser.settings.appearance.ExitConfirmationDialog
import org.modafox.browser.settings.appearance.TabBarPositionDialog
import org.modafox.browser.tabs.InactiveTabsPolicy
import org.modafox.browser.tabs.TabSuspendPolicy
import org.modafox.browser.tabs.TabBarPlacement
import org.modafox.browser.tabs.TabGroupPrefs
import org.modafox.browser.tabs.TabStripPrefs
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.ui.theme.LocalModaFoxColors

private enum class TabsNavDialog {
    TAB_STRIP_POSITION, TAB_GROUP_BAR_POSITION, INACTIVE_TABS, SUSPEND_TABS, EXIT_CONFIRMATION, BACK_CLOSE_TAB
}

@Composable
fun TabsNavigationPane(activity: SettingsActivity) {
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    var showTabStrip by remember { mutableStateOf(TabStripPrefs.isEnabled(activity, prefs)) }
    var tabStripPosition by remember { mutableStateOf(TabBarPlacement.normalize(prefs.getString(TabBarPlacement.PREF_TAB_STRIP_POSITION, null))) }
    var tabGroupsEnabled by remember { mutableStateOf(TabGroupPrefs.isEnabled(prefs)) }
    var tabGroupBarPosition by remember { mutableStateOf(TabBarPlacement.normalize(prefs.getString(TabBarPlacement.PREF_TAB_GROUP_BAR_POSITION, null))) }
    var deleteInactiveTabs by remember { mutableStateOf(InactiveTabsPolicy.normalize(prefs.getString(InactiveTabsPolicy.PREF_DELETE_INACTIVE_TABS, null))) }
    var suspendInactiveTabs by remember { mutableStateOf(TabSuspendPolicy.normalize(prefs.getString(TabSuspendPolicy.PREF_SUSPEND_INACTIVE_TABS, null))) }
    var exitConfirmation by remember { mutableStateOf(prefs.getString("exit_confirmation", "toast") ?: "toast") }
    var backCloseTab by remember { mutableStateOf(prefs.getString("back_close_tab", "opener") ?: "opener") }
    var rememberBrowsingMode by remember { mutableStateOf(prefs.getBoolean(PREF_REMEMBER_BROWSING_MODE, false)) }
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }

    var openDialog by remember { mutableStateOf<TabsNavDialog?>(null) }
    var confirmDialog by remember { mutableStateOf<ConfirmDialogConfig?>(null) }
    val colors = LocalModaFoxColors.current

    SettingsScreenScaffold(
        overlay = {
            when (openDialog) {
                TabsNavDialog.TAB_STRIP_POSITION -> TabBarPositionDialog(
                    title = stringResource(R.string.pref_tab_strip_position_title),
                    current = tabStripPosition,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onSelect = { value ->
                        prefs.edit().putString(TabBarPlacement.PREF_TAB_STRIP_POSITION, value).apply()
                        tabStripPosition = value
                        openDialog = null
                    },
                    onDismiss = { openDialog = null }
                )
                TabsNavDialog.TAB_GROUP_BAR_POSITION -> TabBarPositionDialog(
                    title = stringResource(R.string.pref_tab_group_bar_position_title),
                    current = tabGroupBarPosition,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onSelect = { value ->
                        prefs.edit().putString(TabBarPlacement.PREF_TAB_GROUP_BAR_POSITION, value).apply()
                        tabGroupBarPosition = value
                        openDialog = null
                    },
                    onDismiss = { openDialog = null }
                )
                TabsNavDialog.INACTIVE_TABS -> InactiveTabsDialog(
                    current = deleteInactiveTabs,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { selected ->
                        prefs.edit().putString(InactiveTabsPolicy.PREF_DELETE_INACTIVE_TABS, selected).apply()
                        deleteInactiveTabs = selected
                        openDialog = null
                    },
                    onDismiss = { openDialog = null }
                )
                TabsNavDialog.SUSPEND_TABS -> SuspendInactiveTabsDialog(
                    current = suspendInactiveTabs,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { selected ->
                        prefs.edit().putString(TabSuspendPolicy.PREF_SUSPEND_INACTIVE_TABS, selected).apply()
                        suspendInactiveTabs = selected
                        openDialog = null
                    },
                    onDismiss = { openDialog = null }
                )
                TabsNavDialog.EXIT_CONFIRMATION -> ExitConfirmationDialog(
                    current = exitConfirmation,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onConfirm = { value ->
                        prefs.edit().putString("exit_confirmation", value).apply()
                        exitConfirmation = value
                        openDialog = null
                    },
                    onDismiss = { openDialog = null }
                )
                TabsNavDialog.BACK_CLOSE_TAB -> BackCloseTabDialog(
                    current = backCloseTab,
                    hideStatusBar = hideStatusBar,
                    hideSystemNavigation = hideSystemNavigation,
                    onSelect = { value ->
                        prefs.edit().putString("back_close_tab", value).apply()
                        backCloseTab = value
                        openDialog = null
                    },
                    onDismiss = { openDialog = null }
                )
                null -> {}
            }
        }
    ) {
        SettingsSectionLabel(stringResource(R.string.pref_category_tabs))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Tab,
                title = stringResource(R.string.pref_tab_strip_title),
                summary = stringResource(R.string.pref_tab_strip_summary),
                colors = colors,
                onClick = {
                    val newValue = !showTabStrip
                    prefs.edit().putBoolean(TabStripPrefs.PREF_SHOW_TAB_STRIP, newValue).apply()
                    showTabStrip = newValue
                },
                trailing = { ModaFoxSwitch(checked = showTabStrip) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.VerticalAlignTop,
                title = stringResource(R.string.pref_tab_strip_position_title),
                summary = stringResource(tabBarPositionSummary(tabStripPosition)),
                colors = colors,
                enabled = showTabStrip,
                onClick = { if (showTabStrip) openDialog = TabsNavDialog.TAB_STRIP_POSITION }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Workspaces,
                title = stringResource(R.string.pref_tab_groups_title),
                summary = stringResource(R.string.pref_tab_groups_summary),
                colors = colors,
                onClick = {
                    if (!tabGroupsEnabled) {
                        prefs.edit().putBoolean(TabGroupPrefs.PREF_TAB_GROUPS_ENABLED, true).apply()
                        tabGroupsEnabled = true
                    } else {
                        confirmDialog = ConfirmDialogConfig(
                            title = activity.getString(R.string.pref_tab_groups_disable_title),
                            message = activity.getString(R.string.pref_tab_groups_disable_message),
                            positiveLabel = activity.getString(R.string.pref_tab_groups_disable_confirm),
                            onPositive = {
                                prefs.edit().putBoolean(TabGroupPrefs.PREF_TAB_GROUPS_ENABLED, false).apply()
                                tabGroupsEnabled = false
                            },
                            negativeLabel = activity.getString(R.string.action_cancel)
                        )
                    }
                },
                trailing = { ModaFoxSwitch(checked = tabGroupsEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Layers,
                title = stringResource(R.string.pref_tab_group_bar_position_title),
                summary = stringResource(tabBarPositionSummary(tabGroupBarPosition)),
                colors = colors,
                enabled = tabGroupsEnabled,
                onClick = { if (tabGroupsEnabled) openDialog = TabsNavDialog.TAB_GROUP_BAR_POSITION }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.AutoDelete,
                title = stringResource(R.string.delete_inactive_tabs_title),
                summary = stringResource(inactiveTabsSummary(deleteInactiveTabs)),
                colors = colors,
                onClick = { openDialog = TabsNavDialog.INACTIVE_TABS }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Outlined.Bedtime,
                title = stringResource(R.string.suspend_inactive_tabs_title),
                summary = stringResource(suspendInactiveTabsSummary(suspendInactiveTabs)),
                colors = colors,
                onClick = { openDialog = TabsNavDialog.SUSPEND_TABS }
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_navigation))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Tab,
                title = stringResource(R.string.back_close_tab_title),
                summary = stringResource(backCloseTabSummary(backCloseTab)),
                colors = colors,
                onClick = { openDialog = TabsNavDialog.BACK_CLOSE_TAB }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Close,
                title = stringResource(R.string.exit_confirmation_title),
                summary = stringResource(exitConfirmationSummary(exitConfirmation)),
                colors = colors,
                onClick = { openDialog = TabsNavDialog.EXIT_CONFIRMATION }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Restore,
                title = stringResource(R.string.remember_browsing_mode_title),
                summary = stringResource(R.string.remember_browsing_mode_summary),
                colors = colors,
                onClick = {
                    val newValue = !rememberBrowsingMode
                    prefs.edit().putBoolean(PREF_REMEMBER_BROWSING_MODE, newValue).apply()
                    rememberBrowsingMode = newValue
                },
                trailing = { ModaFoxSwitch(checked = rememberBrowsingMode) }
            )
        }
    }
    ConfirmDialogHost(confirmDialog, hideStatusBar, hideSystemNavigation) { confirmDialog = null }
}

private fun tabBarPositionSummary(position: String): Int = when (position) {
    TabBarPlacement.TOP -> R.string.address_bar_position_top
    TabBarPlacement.BOTTOM -> R.string.address_bar_position_bottom
    else -> R.string.tab_bar_position_follow
}

private fun inactiveTabsSummary(value: String): Int = when (value) {
    InactiveTabsPolicy.AFTER_1_DAY -> R.string.delete_inactive_tabs_summary_1_day
    InactiveTabsPolicy.AFTER_1_WEEK -> R.string.delete_inactive_tabs_summary_1_week
    InactiveTabsPolicy.AFTER_1_MONTH -> R.string.delete_inactive_tabs_summary_1_month
    else -> R.string.delete_inactive_tabs_summary_never
}

private fun suspendInactiveTabsSummary(value: String): Int = when (value) {
    TabSuspendPolicy.AFTER_15_MIN -> R.string.suspend_inactive_tabs_15_min
    TabSuspendPolicy.AFTER_1_HOUR -> R.string.suspend_inactive_tabs_1_hour
    TabSuspendPolicy.AFTER_6_HOURS -> R.string.suspend_inactive_tabs_6_hours
    TabSuspendPolicy.AFTER_1_DAY -> R.string.suspend_inactive_tabs_1_day
    else -> R.string.suspend_inactive_tabs_never
}

private fun exitConfirmationSummary(value: String): Int = when (value) {
    "off" -> R.string.exit_confirmation_off
    "dialog" -> R.string.exit_confirmation_dialog
    else -> R.string.exit_confirmation_toast
}

private fun backCloseTabSummary(value: String): Int = when (value) {
    "any" -> R.string.back_close_tab_any
    "never" -> R.string.back_close_tab_never
    else -> R.string.back_close_tab_opener
}
