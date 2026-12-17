package org.modafox.browser.settings.browser

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AddToHomeScreen
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.FindInPage
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.modafox.browser.R
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.settings.appearance.LanguageSelectorDialog
import org.modafox.browser.settings.appearance.languageSummaryText
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun BrowserSettingsScreen(
    state: BrowserSettingsUiState,
    onDefaultBrowserRowClicked: () -> Unit,
    onLanguageSelected: (String) -> Unit,
    onJavascriptRowClicked: () -> Unit,
    onBackgroundPlaybackRowClicked: () -> Unit,
    onVideoPlayerRowClicked: () -> Unit,
    onMediaCaptureRowClicked: () -> Unit,
    onAboutConfigRowClicked: () -> Unit,
    onWebInspectorRowClicked: () -> Unit,
    onRemoteDebuggingRowClicked: () -> Unit,
    onShortcutManagerRowClicked: () -> Unit,
    onProfilesRowClicked: () -> Unit,
    onTranslationsRowClicked: () -> Unit,
    onFindInPageRowClicked: () -> Unit
) {
    val colors = LocalModaFoxColors.current

    SettingsScreenScaffold(
        overlay = {
            if (state.languageDialogOpen) {
                LanguageSelectorDialog(
                    current = state.language,
                    hideStatusBar = state.hideStatusBar,
                    hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onLanguageSelected,
                    onDismiss = { state.languageDialogOpen = false }
                )
            }
        }
    ) {
        SettingsSectionLabel(stringResource(R.string.misc_section_app))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Language,
                title = stringResource(R.string.default_browser_title),
                summary = state.defaultBrowserSummary,
                colors = colors,
                onClick = onDefaultBrowserRowClicked
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Translate,
                title = stringResource(R.string.pref_language_title),
                summary = languageSummaryText(state.language),
                colors = colors,
                onClick = { state.languageDialogOpen = true }
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_web_content))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.DesktopWindows,
                title = stringResource(R.string.javascript_enabled),
                summary = stringResource(R.string.javascript_enabled_summary),
                colors = colors,
                onClick = onJavascriptRowClicked,
                trailing = { ModaFoxSwitch(checked = state.javascriptEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Headphones,
                title = stringResource(R.string.background_playback_title),
                summary = stringResource(R.string.background_playback_summary),
                colors = colors,
                onClick = onBackgroundPlaybackRowClicked,
                trailing = { ModaFoxSwitch(checked = state.backgroundPlayback) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.SmartDisplay,
                title = stringResource(R.string.video_player_title),
                summary = stringResource(R.string.video_player_summary),
                colors = colors,
                onClick = onVideoPlayerRowClicked,
                trailing = { ModaFoxSwitch(checked = state.videoPlayerEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.DownloadForOffline,
                title = stringResource(R.string.media_capture_settings_title),
                summary = stringResource(R.string.media_capture_settings_summary),
                colors = colors,
                onClick = onMediaCaptureRowClicked,
                trailing = { ModaFoxSwitch(checked = state.mediaCaptureEnabled) }
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_tools))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.AccountCircle,
                title = stringResource(R.string.profiles_title),
                summary = stringResource(R.string.profiles_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onProfilesRowClicked
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Translate,
                title = stringResource(R.string.translation_settings_title),
                summary = stringResource(R.string.translation_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onTranslationsRowClicked
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.AutoMirrored.Filled.AddToHomeScreen,
                title = stringResource(R.string.shortcut_manager_title),
                summary = stringResource(R.string.shortcut_manager_summary),
                colors = colors,
                showChevron = true,
                onClick = onShortcutManagerRowClicked
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.FindInPage,
                title = stringResource(R.string.find_settings_title),
                summary = stringResource(R.string.find_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onFindInPageRowClicked
            )
        }

        SettingsSectionLabel(stringResource(R.string.settings_group_advanced))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Tune,
                title = stringResource(R.string.about_config_title),
                summary = stringResource(R.string.about_config_summary),
                colors = colors,
                onClick = onAboutConfigRowClicked,
                trailing = { ModaFoxSwitch(checked = state.aboutConfigEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Code,
                title = stringResource(R.string.web_inspector_title),
                summary = stringResource(R.string.web_inspector_summary),
                colors = colors,
                onClick = onWebInspectorRowClicked,
                trailing = { ModaFoxSwitch(checked = state.webInspectorEnabled) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.DeveloperMode,
                title = stringResource(R.string.remote_debugging_title),
                summary = stringResource(R.string.remote_debugging_summary),
                colors = colors,
                onClick = onRemoteDebuggingRowClicked,
                trailing = { ModaFoxSwitch(checked = state.remoteDebuggingEnabled) }
            )
        }
    }
}
