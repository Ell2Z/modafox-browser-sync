package org.modafox.browser.settings.downloads
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FileCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import org.modafox.browser.ui.ModaFoxSlider
import org.modafox.browser.ui.ModaFoxSwitch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.downloads.DEFAULT_DOWNLOAD_PATH
import org.modafox.browser.downloads.SPEED_LIMIT_UNIT_MB
import org.modafox.browser.downloads.resolveStorageInfoText
import org.modafox.browser.downloads.uriToDisplayPath
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsRow
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.settingsSearchHighlight
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.ui.theme.ModaFoxColors
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
fun DownloadSettingsScreen(
    state: DownloadSettingsUiState,
    onLocationModeSelected: (String) -> Unit,
    onFolderRowClick: () -> Unit,
    onSavedLocationSelected: (android.net.Uri) -> Unit,
    onSavedLocationRemoved: (android.net.Uri) -> Unit,
    onCategorizeDownloadsClick: () -> Unit,
    onUnmeteredOnlyClick: () -> Unit,
    onScheduleEnabledClick: () -> Unit,
    onScheduleStartClick: () -> Unit,
    onScheduleEndClick: () -> Unit,
    onConcurrentDownloadsChange: (Int) -> Unit,
    onSpeedLimitConfirm: (amount: Int, unit: String) -> Unit,
    onTotalSpeedLimitConfirm: (amount: Int, unit: String) -> Unit,
    onRetryEnabledClick: () -> Unit,
    onIgnoreBatteryOptClick: () -> Unit,
    onGrantAllFilesAccessClick: () -> Unit,
    onHistoryIncognitoClick: () -> Unit,
    onKeepScreenOnClick: () -> Unit,
    onQuickDownloadClick: () -> Unit,
    onQuickDownloadImagesClick: () -> Unit,
    onDetectMegaLinksClick: () -> Unit,
    onDuplicateHandlingSelected: (String) -> Unit,
    showEngineOnly: Boolean = false,
    onEngineClick: () -> Unit = {}
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current

    val storageInfoText = remember(state.locationMode, state.customUri) {
        resolveStorageInfoText(context, state.locationMode, state.customUri)
    }
    val activeLocationPath = if (state.locationMode == DownloadSettingsKeys.MODE_CUSTOM && state.customUri != null) {
        uriToDisplayPath(state.customUri!!)
    } else {
        DEFAULT_DOWNLOAD_PATH
    }
    val locationSummary = if (storageInfoText.isNotBlank()) "$activeLocationPath • $storageInfoText" else activeLocationPath
    val scheduleStartText = remember(state.scheduleStartMinutes) { formatMinutesOfDay(context, state.scheduleStartMinutes) }
    val scheduleEndText = remember(state.scheduleEndMinutes) { formatMinutesOfDay(context, state.scheduleEndMinutes) }

    SettingsScreenScaffold(
        overlay = {
            when (state.openDialog) {
                DownloadSettingsDialog.LOCATION -> DownloadLocationDialog(
                    locationMode = state.locationMode,
                    customUri = state.customUri,
                    savedLocations = state.savedLocations,
                    storageInfoText = storageInfoText,
                    hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onSelectDefault = { onLocationModeSelected(DownloadSettingsKeys.MODE_DEFAULT) },
                    onSelectSaved = onSavedLocationSelected,
                    onRemoveSaved = onSavedLocationRemoved,
                    onAddFolder = onFolderRowClick,
                    onDismiss = { state.openDialog = null }
                )
                DownloadSettingsDialog.SPEED_LIMIT -> SpeedLimitDialog(
                    currentAmount = state.speedLimitAmount, currentUnit = state.speedLimitUnit, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onConfirm = onSpeedLimitConfirm, onDismiss = { state.openDialog = null }
                )
                DownloadSettingsDialog.TOTAL_SPEED_LIMIT -> SpeedLimitDialog(
                    currentAmount = state.totalSpeedLimitAmount, currentUnit = state.totalSpeedLimitUnit, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onConfirm = onTotalSpeedLimitConfirm, onDismiss = { state.openDialog = null }
                )
                DownloadSettingsDialog.DUPLICATE_HANDLING -> DuplicateHandlingDialog(
                    current = state.duplicateHandling, hideStatusBar = state.hideStatusBar, hideSystemNavigation = state.hideSystemNavigation,
                    onSelect = onDuplicateHandlingSelected, onDismiss = { state.openDialog = null }
                )
                null -> {}
            }
        }
    ) {
        if (!showEngineOnly) {
            SettingsSectionLabel(stringResource(R.string.download_section_location))
            SettingsSection(colors.cardBackground) {
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.Folder,
                    title = stringResource(R.string.download_location_label),
                    summary = locationSummary,
                    colors = colors,
                    onClick = { state.openDialog = DownloadSettingsDialog.LOCATION }
                )
                RowDivider(colors.divider)
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.Category,
                    title = stringResource(R.string.download_categorize_title),
                    summary = stringResource(R.string.download_categorize_summary),
                    colors = colors,
                    onClick = onCategorizeDownloadsClick,
                    trailing = { ModaFoxSwitch(checked = state.categorizeDownloads) }
                )
            }

            SettingsSectionLabel(stringResource(R.string.download_section_general))
            SettingsSection(colors.cardBackground) {
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.FlashOn,
                    title = stringResource(R.string.download_quick_download_title),
                    summary = stringResource(R.string.download_quick_download_summary),
                    colors = colors,
                    onClick = onQuickDownloadClick,
                    trailing = { ModaFoxSwitch(checked = state.quickDownload) }
                )
                RowDivider(colors.divider)
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.Image,
                    title = stringResource(R.string.download_quick_download_images_title),
                    summary = stringResource(R.string.download_quick_download_images_summary),
                    colors = colors,
                    enabled = !state.quickDownload,
                    onClick = { if (!state.quickDownload) onQuickDownloadImagesClick() },
                    trailing = { ModaFoxSwitch(checked = state.quickDownloadImages && !state.quickDownload) }
                )
            }

            SettingsSectionLabel(stringResource(R.string.download_section_history))
            SettingsSection(colors.cardBackground) {
                SettingsRow(
                    icon = org.modafox.browser.ui.IncognitoIcon,
                    title = stringResource(R.string.download_history_incognito_title),
                    summary = stringResource(R.string.download_history_incognito_summary),
                    colors = colors,
                    onClick = onHistoryIncognitoClick,
                    trailing = { ModaFoxSwitch(checked = state.historyIncognito) }
                )
            }

            SettingsSectionLabel(stringResource(R.string.settings_group_advanced))
            SettingsSection(colors.cardBackground) {
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.Tune,
                    title = stringResource(R.string.download_engine_title),
                    summary = stringResource(R.string.download_engine_summary),
                    colors = colors,
                    showChevron = true,
                    onClick = onEngineClick
                )
            }
            return@SettingsScreenScaffold
        }

        SettingsSectionLabel(stringResource(R.string.download_section_network))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.Wifi,
                title = stringResource(R.string.download_unmetered_only_title),
                summary = stringResource(R.string.download_unmetered_only_summary),
                colors = colors,
                onClick = onUnmeteredOnlyClick,
                trailing = { ModaFoxSwitch(checked = state.unmeteredOnly) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.DateRange,
                title = stringResource(R.string.download_schedule_enabled_title),
                summary = stringResource(R.string.download_schedule_enabled_summary, scheduleStartText, scheduleEndText),
                colors = colors,
                onClick = onScheduleEnabledClick,
                trailing = { ModaFoxSwitch(checked = state.scheduleEnabled) }
            )
            if (state.scheduleEnabled) {
                RowDivider(colors.divider)
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.HourglassEmpty,
                    title = stringResource(R.string.download_schedule_start_title),
                    summary = scheduleStartText,
                    colors = colors,
                    onClick = onScheduleStartClick
                )
                RowDivider(colors.divider)
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.HourglassEmpty,
                    title = stringResource(R.string.download_schedule_end_title),
                    summary = scheduleEndText,
                    colors = colors,
                    onClick = onScheduleEndClick
                )
            }
        }

        SettingsSectionLabel(stringResource(R.string.download_section_concurrent))
        SettingsSection(colors.cardBackground) {
            SliderSettingsCard(
                icon = androidx.compose.material.icons.Icons.Filled.HourglassBottom,
                title = stringResource(R.string.download_concurrent_title),
                description = stringResource(R.string.download_concurrent_desc),
                value = state.concurrentDownloads,
                valueRange = 1..24,
                summary = if (state.concurrentDownloads == 24) {
                    stringResource(R.string.download_concurrent_value_easter_egg)
                } else {
                    pluralStringResource(R.plurals.download_concurrent_value, state.concurrentDownloads, state.concurrentDownloads)
                },
                colors = colors,
                onValueChange = onConcurrentDownloadsChange
            )
        }

        SettingsSectionLabel(stringResource(R.string.download_section_speed_limit))
        SettingsSection(colors.cardBackground) {
            val unitLabel = stringResource(if (state.speedLimitUnit == SPEED_LIMIT_UNIT_MB) R.string.speed_limit_unit_mb else R.string.speed_limit_unit_kb)
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.Speed,
                title = stringResource(R.string.download_speed_limit_title),
                summary = if (state.speedLimitAmount <= 0) {
                    stringResource(R.string.download_speed_limit_unlimited)
                } else {
                    stringResource(R.string.download_speed_limit_value, state.speedLimitAmount, unitLabel)
                },
                colors = colors,
                onClick = { state.openDialog = DownloadSettingsDialog.SPEED_LIMIT }
            )
            RowDivider(colors.divider)
            val totalUnitLabel = stringResource(if (state.totalSpeedLimitUnit == SPEED_LIMIT_UNIT_MB) R.string.speed_limit_unit_mb else R.string.speed_limit_unit_kb)
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.Speed,
                title = stringResource(R.string.download_total_speed_limit_title),
                summary = if (state.totalSpeedLimitAmount <= 0) {
                    stringResource(R.string.download_total_speed_limit_unlimited)
                } else {
                    stringResource(R.string.download_speed_limit_value, state.totalSpeedLimitAmount, totalUnitLabel)
                },
                colors = colors,
                onClick = { state.openDialog = DownloadSettingsDialog.TOTAL_SPEED_LIMIT }
            )
        }

        SettingsSectionLabel(stringResource(R.string.download_section_retry))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.RestartAlt,
                title = stringResource(R.string.download_retry_enabled_title),
                summary = stringResource(R.string.download_retry_enabled_summary),
                colors = colors,
                onClick = onRetryEnabledClick,
                trailing = { ModaFoxSwitch(checked = state.retryEnabled) }
            )
        }

        SettingsSectionLabel(stringResource(R.string.download_section_general))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.FileCopy,
                title = stringResource(R.string.download_duplicate_handling_title),
                summary = stringResource(duplicateHandlingLabelRes(state.duplicateHandling)),
                colors = colors,
                onClick = { state.openDialog = DownloadSettingsDialog.DUPLICATE_HANDLING }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.CloudDownload,
                title = stringResource(R.string.download_detect_mega_title),
                summary = stringResource(R.string.download_detect_mega_summary),
                colors = colors,
                onClick = onDetectMegaLinksClick,
                trailing = { ModaFoxSwitch(checked = state.detectMegaLinks) }
            )
            RowDivider(colors.divider)
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.Visibility,
                title = stringResource(R.string.download_keep_screen_on_title),
                summary = stringResource(R.string.download_keep_screen_on_summary),
                colors = colors,
                onClick = onKeepScreenOnClick,
                trailing = { ModaFoxSwitch(checked = state.keepScreenOn) }
            )
        }

        SettingsSectionLabel(stringResource(R.string.download_section_permissions))
        SettingsSection(colors.cardBackground) {
            SettingsRow(
                icon = androidx.compose.material.icons.Icons.Filled.BatterySaver,
                title = stringResource(R.string.download_ignore_battery_opt_title),
                summary = stringResource(if (state.ignoringBatteryOptimizations) R.string.download_ignore_battery_opt_granted else R.string.download_ignore_battery_opt_summary),
                colors = colors,
                enabled = !state.ignoringBatteryOptimizations,
                onClick = { if (!state.ignoringBatteryOptimizations) onIgnoreBatteryOptClick() }
            )
            if (state.showGrantAllFilesAccessRow) {
                RowDivider(colors.divider)
                SettingsRow(
                    icon = androidx.compose.material.icons.Icons.Filled.Folder,
                    title = stringResource(R.string.download_grant_all_files_access_title),
                    summary = stringResource(if (state.allFilesAccessGranted) R.string.download_grant_all_files_access_granted else R.string.download_grant_all_files_access_summary),
                    colors = colors,
                    enabled = !state.allFilesAccessGranted,
                    onClick = { if (!state.allFilesAccessGranted) onGrantAllFilesAccessClick() }
                )
            }
        }
    }
}

@Composable
private fun SliderSettingsCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    description: String,
    value: Int,
    valueRange: IntRange,
    summary: String,
    colors: ModaFoxColors,
    onValueChange: (Int) -> Unit
) {
    Column(Modifier.fillMaxWidth().settingsSearchHighlight(title, colors.primary).padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(title, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(description, color = colors.secondaryText, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        ModaFoxSlider(
            value = value.toFloat(),
            onValueChange = { onValueChange(it.toInt()) },
            valueRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
            steps = (valueRange.last - valueRange.first - 1).coerceAtLeast(0),
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
        )
        Text(summary, color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 4.dp))
    }
}

private fun formatMinutesOfDay(context: android.content.Context, minutes: Int): String {
    val cal = java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.HOUR_OF_DAY, minutes / 60)
        set(java.util.Calendar.MINUTE, minutes % 60)
    }
    return android.text.format.DateFormat.getTimeFormat(context).format(cal.time)
}
