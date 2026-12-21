package org.modafox.browser.settings.desktopmode

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import org.modafox.browser.ui.ModaFoxRadioButton
import org.modafox.browser.ui.ModaFoxSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.base.ModaFoxActivity
import org.modafox.browser.setup.SectionLabel
import org.modafox.browser.setup.SelectableCard
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import org.modafox.browser.ui.rememberMaxContentWidth
import org.modafox.browser.settings.site.AddSiteModeDialog
import org.modafox.browser.settings.site.SiteEntry
import org.modafox.browser.settings.site.SiteListDeleteConfirmDialog
import org.modafox.browser.settings.site.SiteListScreen
import org.modafox.browser.settings.site.SiteListUiState
import org.modafox.browser.ui.theme.ModaFoxComposeTheme
import org.modafox.browser.ui.theme.LocalModaFoxColors

class DesktopModeActivity : ModaFoxActivity() {

    companion object {
        const val PREF_DESKTOP_MODE_SAVE_STATE = "desktop_mode_save_state"
        const val VALUE_SAVE_STATE = "save"
        const val VALUE_DO_NOT_SAVE = "do_not_save"
        const val PREF_DESKTOP_MODE_AUTO_LARGE_SCREEN = "desktop_mode_auto_large_screen"

        fun isAutoLargeScreenEnabled(context: Context, prefs: SharedPreferences): Boolean =
            context.resources.configuration.smallestScreenWidthDp >= 600 &&
                prefs.getBoolean(PREF_DESKTOP_MODE_AUTO_LARGE_SCREEN, true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val type = SitePermissionDatabase.TYPE_DESKTOP_MODE
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val theme = prefs.getString("app_theme", "system") ?: "system"
        val hideStatusBar = prefs.getBoolean("hide_status_bar", false)
        val hideSystemNavigation = prefs.getBoolean("hide_system_navigation", false)

        val listState = SiteListUiState()
        fun reload() {
            listState.allItems = SitePermissionManager.getAllByType(this, type).map { SiteEntry(it.first, it.second, it.third) }
        }
        reload()

        setContent {
            ModaFoxComposeTheme(theme = theme) {
                val colors = LocalModaFoxColors.current
                val maxContentWidth = rememberMaxContentWidth(this)
                var saveState by remember {
                    mutableStateOf(prefs.getString(PREF_DESKTOP_MODE_SAVE_STATE, VALUE_SAVE_STATE) ?: VALUE_SAVE_STATE)
                }
                var autoLargeScreen by remember {
                    mutableStateOf(prefs.getBoolean(PREF_DESKTOP_MODE_AUTO_LARGE_SCREEN, true))
                }

                Box {
                    SiteListScreen(
                        state = listState,
                        maxContentWidth = maxContentWidth,
                        title = stringResource(R.string.site_settings_desktop_mode),
                        searchHint = stringResource(R.string.desktop_mode_search_hint),
                        emptyText = stringResource(R.string.desktop_mode_no_saved_sites),
                        stateLabel = { state ->
                            if (state == SitePermissionDatabase.STATE_DENY) {
                                stringResource(R.string.desktop_mode_state_off) to colors.secondaryText
                            } else {
                                stringResource(R.string.desktop_mode_state_on) to colors.primary
                            }
                        },
                        onExit = { finish() },
                        onAddClick = { listState.addDialogOpen = true },
                        onDeleteClick = { listState.deleteConfirmOpen = true },
                        header = {
                            SelectableCard(
                                selected = false,
                                onClick = {
                                    val next = !autoLargeScreen
                                    prefs.edit().putBoolean(PREF_DESKTOP_MODE_AUTO_LARGE_SCREEN, next).apply()
                                    autoLargeScreen = next
                                },
                                cardBackground = colors.cardBackground, primary = colors.primary,
                                modifier = Modifier.padding(horizontal = 12.dp),
                                contentPadding = 14.dp, bottomSpacing = 12.dp
                            ) {
                                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text(
                                        stringResource(R.string.desktop_mode_auto_large_screen_title),
                                        color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        stringResource(R.string.desktop_mode_auto_large_screen_desc),
                                        color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                                ModaFoxSwitch(checked = autoLargeScreen)
                            }
                            listOf(
                                Triple(VALUE_SAVE_STATE, R.string.desktop_mode_save_state, R.string.desktop_mode_save_state_desc),
                                Triple(VALUE_DO_NOT_SAVE, R.string.desktop_mode_do_not_save_state, R.string.desktop_mode_do_not_save_state_desc)
                            ).forEach { (value, titleRes, descRes) ->
                                val selected = saveState == value
                                SelectableCard(
                                    selected = selected,
                                    onClick = {
                                        prefs.edit().putString(PREF_DESKTOP_MODE_SAVE_STATE, value).apply()
                                        saveState = value
                                    },
                                    cardBackground = colors.cardBackground, primary = colors.primary,
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    contentPadding = 14.dp, bottomSpacing = 8.dp
                                ) {
                                    ModaFoxRadioButton(selected = selected)
                                    Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
                                        Text(stringResource(titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        Text(stringResource(descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                                    }
                                }
                            }
                            SectionLabel(
                                stringResource(R.string.desktop_mode_saved_sites), colors.primary,
                                Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp)
                            )
                        }
                    )

                    if (listState.addDialogOpen) {
                        AddSiteModeDialog(
                            title = stringResource(R.string.desktop_mode_add_site),
                            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                            options = listOf(
                                SitePermissionDatabase.STATE_ALLOW to R.string.desktop_mode_state_on,
                                SitePermissionDatabase.STATE_DENY to R.string.desktop_mode_state_off
                            ),
                            onConfirm = { origin, state ->
                                SitePermissionManager.setState(this@DesktopModeActivity, origin, type, state)
                                reload()
                                listState.addDialogOpen = false
                            },
                            onDismiss = { listState.addDialogOpen = false }
                        )
                    }
                    if (listState.deleteConfirmOpen) {
                        SiteListDeleteConfirmDialog(
                            title = stringResource(R.string.desktop_mode_delete_confirm_title),
                            message = stringResource(R.string.desktop_mode_delete_confirm_message, listState.selectedOrigins.size),
                            hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
                            onConfirm = {
                                listState.selectedOrigins.forEach { origin -> SitePermissionManager.deleteEntry(this@DesktopModeActivity, origin, type) }
                                listState.removeSelectedItems()
                                listState.deleteConfirmOpen = false
                                Toast.makeText(this@DesktopModeActivity, getString(R.string.desktop_mode_items_deleted), Toast.LENGTH_SHORT).show()
                            },
                            onDismiss = { listState.deleteConfirmOpen = false }
                        )
                    }
                }
            }
        }
    }
}
