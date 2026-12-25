package org.modafox.browser.settings.appearance

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.WebAsset
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.modafox.browser.R
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun AppearanceScreen(
    state: AppearanceUiState,
    onThemeSelected: (String) -> Unit,
    onAccentSelected: (String) -> Unit,
    onIntensitySelected: (String) -> Unit,
    onWebsiteAppearanceSelected: (String) -> Unit,
    onAddressBarPositionSelected: (String) -> Unit,
    onScrollHideModeSelected: (String) -> Unit,
    onHideStatusBarRowClicked: () -> Unit,
    onHideSystemNavigationRowClicked: () -> Unit,
    onShowHomeButtonRowClicked: () -> Unit,
    onCustomizeMenuRowClicked: () -> Unit,
    onCustomizeToolbarRowClicked: () -> Unit,
    onHomepageRowClicked: () -> Unit
) {
    val colors = LocalModaFoxColors.current

    SettingsScreenScaffold(
        overlay = {
            when (state.openDialog) {
                AppearanceDialog.THEME -> ThemeSelectorDialog(
                    current = state.theme, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onThemeSelected, onDismiss = { state.openDialog = null }
                )
                AppearanceDialog.ACCENT -> AccentColorDialog(
                    current = state.accent, theme = state.theme, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onAccentSelected, onDismiss = { state.openDialog = null }
                )
                AppearanceDialog.SURFACE_INTENSITY -> SurfaceIntensityDialog(
                    current = state.intensity, theme = state.theme, accent = state.accent, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onIntensitySelected, onDismiss = { state.openDialog = null }
                )
                AppearanceDialog.WEBSITE_APPEARANCE -> WebsiteAppearanceDialog(
                    current = state.websiteAppearance,
                    hideStatusBar = state.hideStatusBar,
                    hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onWebsiteAppearanceSelected,
                    onDismiss = { state.openDialog = null }
                )
                AppearanceDialog.ADDRESS_BAR_POSITION -> AddressBarPositionDialog(
                    current = state.addressBarPosition, theme = state.theme, accent = state.accent, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onAddressBarPositionSelected, onDismiss = { state.openDialog = null }
                )
                AppearanceDialog.SCROLL_HIDE_MODE -> ScrollHideModeDialog(
                    current = state.scrollHideMode, addressBarPosition = state.addressBarPosition, theme = state.theme, accent = state.accent,
                    hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation, onSelect = onScrollHideModeSelected, onDismiss = { state.openDialog = null }
                )
                null -> {}
            }
        }
    ) {
        SettingsSectionLabel(stringResource(R.string.pref_category_appearance))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Palette,
                title = stringResource(R.string.pref_app_theme_title),
                summary = stringResource(themeSummaryRes(state.theme)),
                colors = colors,
                onClick = { state.openDialog = AppearanceDialog.THEME }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Contrast,
                title = stringResource(R.string.pref_website_appearance_title),
                summary = stringResource(websiteAppearanceSummaryRes(state.websiteAppearance)),
                colors = colors,
                onClick = { state.openDialog = AppearanceDialog.WEBSITE_APPEARANCE }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Brush,
                title = stringResource(R.string.pref_accent_color_title),
                summary = stringResource(accentSummaryRes(state.accent)),
                colors = colors,
                onClick = { state.openDialog = AppearanceDialog.ACCENT }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Contrast,
                title = stringResource(R.string.pref_surface_intensity_title),
                summary = stringResource(intensitySummaryRes(state.intensity)),
                colors = colors,
                onClick = { state.openDialog = AppearanceDialog.SURFACE_INTENSITY }
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_homepage))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Home,
                title = stringResource(R.string.homepage_title),
                summary = stringResource(R.string.homepage_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onHomepageRowClicked
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_address_bar))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.WebAsset,
                title = stringResource(R.string.pref_address_bar_position_title),
                summary = stringResource(addressBarPositionSummaryRes(state.addressBarPosition)),
                colors = colors,
                onClick = { state.openDialog = AppearanceDialog.ADDRESS_BAR_POSITION }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.SwapVert,
                title = stringResource(R.string.pref_nested_scroll_title),
                summary = stringResource(nestedScrollSummaryRes(state.scrollHideMode)),
                colors = colors,
                onClick = { state.openDialog = AppearanceDialog.SCROLL_HIDE_MODE }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Home,
                title = stringResource(R.string.pref_show_home_button_title),
                summary = stringResource(R.string.pref_show_home_button_summary),
                colors = colors,
                onClick = onShowHomeButtonRowClicked,
                trailing = { ModaFoxSwitch(checked = state.showHomeButton) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Reorder,
                title = stringResource(R.string.toolbar_customization_title),
                summary = stringResource(R.string.toolbar_customization_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onCustomizeToolbarRowClicked
            )
        }

        SettingsSectionLabel(stringResource(R.string.menu))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Reorder,
                title = stringResource(R.string.menu_customization_title),
                summary = stringResource(R.string.menu_customization_settings_summary),
                colors = colors,
                showChevron = true,
                onClick = onCustomizeMenuRowClicked
            )
        }

        SettingsSectionLabel(stringResource(R.string.pref_category_fullscreen))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = Icons.Filled.Fullscreen,
                title = stringResource(R.string.hide_status_bar),
                summary = stringResource(R.string.hide_status_bar_summary),
                colors = colors,
                onClick = onHideStatusBarRowClicked,
                trailing = { ModaFoxSwitch(checked = state.hideStatusBar) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = Icons.Filled.Fullscreen,
                title = stringResource(R.string.hide_system_navigation),
                summary = stringResource(R.string.hide_system_navigation_summary),
                colors = colors,
                onClick = onHideSystemNavigationRowClicked,
                trailing = { ModaFoxSwitch(checked = state.hideSystemNavigation) }
            )
        }
    }
}

private fun themeSummaryRes(theme: String): Int = when (theme) {
    "light" -> R.string.theme_light
    "dark" -> R.string.theme_dark
    else -> R.string.theme_system
}

private fun accentSummaryRes(accent: String): Int = when (accent) {
    "material_you" -> R.string.accent_material_you
    "blue" -> R.string.accent_blue
    "indigo" -> R.string.accent_indigo
    "purple" -> R.string.accent_purple
    "pink" -> R.string.accent_pink
    "crimson" -> R.string.accent_crimson
    "orange" -> R.string.accent_orange
    "amber" -> R.string.accent_amber
    "emerald" -> R.string.accent_emerald
    "teal" -> R.string.accent_teal
    "slate" -> R.string.accent_slate
    else -> R.string.accent_default
}

private fun intensitySummaryRes(intensity: String): Int = when (intensity) {
    "amoled_no_tint" -> R.string.surface_intensity_amoled_no_tint
    "no_tint" -> R.string.surface_intensity_no_tint
    "strong_tint" -> R.string.surface_intensity_strong
    "pure_mode" -> R.string.surface_intensity_pure
    else -> R.string.surface_intensity_soft
}

private fun nestedScrollSummaryRes(mode: String): Int =
    if (mode == "off") R.string.nested_scroll_off else R.string.nested_scroll_search_bar

private fun addressBarPositionSummaryRes(position: String): Int =
    if (position == "bottom") R.string.address_bar_position_bottom else R.string.address_bar_position_top

@Composable
fun languageSummaryText(language: String): String {
    val option = languageOptions.firstOrNull { it.tag == language }
    return stringResource(option?.nameRes ?: R.string.language_system)
}

private fun websiteAppearanceSummaryRes(value: String): Int = when (value) {
    "light" -> R.string.website_appearance_light
    "dark" -> R.string.website_appearance_dark
    else -> R.string.website_appearance_browser
}
