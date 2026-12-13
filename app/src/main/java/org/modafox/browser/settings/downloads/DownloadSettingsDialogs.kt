package org.modafox.browser.settings.downloads
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import org.modafox.browser.ui.ModaFoxOutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.setup.CheckSlot
import org.modafox.browser.setup.SelectableCard
import org.modafox.browser.settings.common.dialogSectionBackground
import org.modafox.browser.settings.common.SettingsPickerOptionBottomSpacing
import org.modafox.browser.settings.common.SettingsPickerOptionContentPadding
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.downloads.DEFAULT_DOWNLOAD_PATH
import org.modafox.browser.downloads.SPEED_LIMIT_UNIT_KB
import org.modafox.browser.downloads.SPEED_LIMIT_UNIT_MB
import org.modafox.browser.downloads.uriToDisplayPath
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.theme.LocalModaFoxColors

private val OptionContentPadding = SettingsPickerOptionContentPadding
private val OptionBottomSpacing = SettingsPickerOptionBottomSpacing

@Composable
fun DownloadLocationDialog(
    locationMode: String,
    customUri: android.net.Uri?,
    savedLocations: List<android.net.Uri>,
    storageInfoText: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelectDefault: () -> Unit,
    onSelectSaved: (android.net.Uri) -> Unit,
    onRemoveSaved: (android.net.Uri) -> Unit,
    onAddFolder: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val isDefault = locationMode != DownloadSettingsKeys.MODE_CUSTOM || customUri == null
    ModaFoxDialog(
        title = stringResource(R.string.download_location_label),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss
    ) {
        if (storageInfoText.isNotBlank()) {
            Text(
                storageInfoText,
                color = colors.secondaryText,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp)
            )
        }
        SelectableCard(
            selected = isDefault,
            onClick = onSelectDefault,
            cardBackground = colors.surfaceVariant,
            primary = colors.primary,
            contentPadding = OptionContentPadding,
            bottomSpacing = OptionBottomSpacing
        ) {
            Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                Text(
                    stringResource(R.string.download_location_option_default),
                    color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold
                )
                Text(
                    DEFAULT_DOWNLOAD_PATH,
                    color = colors.secondaryText, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            CheckSlot(isDefault, colors.primary)
        }
        savedLocations.forEach { uri ->
            val selected = !isDefault && uri == customUri
            SelectableCard(
                selected = selected,
                onClick = { onSelectSaved(uri) },
                cardBackground = colors.surfaceVariant,
                primary = colors.primary,
                contentPadding = OptionContentPadding,
                bottomSpacing = OptionBottomSpacing
            ) {
                Text(
                    uriToDisplayPath(uri),
                    color = colors.onSurface, fontSize = 13.5.sp, fontFamily = FontFamily.Monospace,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp, end = 4.dp)
                )
                IconButton(
                    onClick = { onRemoveSaved(uri) },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        androidx.compose.material.icons.Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.download_location_remove),
                        tint = colors.iconTint,
                        modifier = Modifier.size(19.dp)
                    )
                }
                CheckSlot(selected, colors.primary)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onAddFolder)
                .padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                androidx.compose.material.icons.Icons.Filled.CreateNewFolder,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                stringResource(R.string.download_location_add_new),
                color = colors.primary, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}

@Composable
fun DuplicateHandlingDialog(
    current: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(title = stringResource(R.string.download_duplicate_handling_title), hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation, onDismiss = onDismiss) {
        data class Option(val key: String, val titleRes: Int, val descRes: Int)
        listOf(
            Option(DownloadSettingsKeys.DUPLICATE_ASK, R.string.download_duplicate_handling_ask, R.string.download_duplicate_handling_ask_desc),
            Option(DownloadSettingsKeys.DUPLICATE_ADD, R.string.download_duplicate_handling_add, R.string.download_duplicate_handling_add_desc),
            Option(DownloadSettingsKeys.DUPLICATE_OVERWRITE, R.string.download_duplicate_handling_overwrite, R.string.download_duplicate_handling_overwrite_desc)
        ).forEach { option ->
            SelectableCard(
                selected = current == option.key, onClick = { onSelect(option.key) },
                cardBackground = colors.surfaceVariant, primary = colors.primary,
                contentPadding = OptionContentPadding, bottomSpacing = OptionBottomSpacing
            ) {
                Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                    Text(stringResource(option.titleRes), color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(stringResource(option.descRes), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                }
                CheckSlot(current == option.key, colors.primary)
            }
        }
    }
}

internal fun duplicateHandlingLabelRes(value: String): Int = when (value) {
    DownloadSettingsKeys.DUPLICATE_ADD -> R.string.download_duplicate_handling_add
    DownloadSettingsKeys.DUPLICATE_OVERWRITE -> R.string.download_duplicate_handling_overwrite
    else -> R.string.download_duplicate_handling_ask
}

@Composable
fun SpeedLimitDialog(
    currentAmount: Int,
    currentUnit: String,
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    onConfirm: (amount: Int, unit: String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    var amountText by remember { mutableStateOf(if (currentAmount > 0) currentAmount.toString() else "") }
    var unit by remember { mutableStateOf(currentUnit) }
    var unitMenuExpanded by remember { mutableStateOf(false) }

    ModaFoxDialog(
        title = stringResource(R.string.download_speed_limit_dialog_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            Row(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                TextButton(onClick = { onConfirm(amountText.toIntOrNull()?.coerceAtLeast(0) ?: 0, unit) }) {
                    Text(stringResource(R.string.action_ok), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(
                stringResource(R.string.download_speed_limit_dialog_message),
                color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp)
            )
            SettingsSection(colors.dialogSectionBackground) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ModaFoxOutlinedTextField(
                        value = amountText,
                        onValueChange = { new -> if (new.all { it.isDigit() }) amountText = new },
                        label = { Text(stringResource(R.string.download_speed_limit_dialog_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.padding(start = 8.dp)) {
                        val unitLabel = stringResource(if (unit == SPEED_LIMIT_UNIT_MB) R.string.speed_limit_unit_mb else R.string.speed_limit_unit_kb)
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { unitMenuExpanded = true }
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(unitLabel, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Icon(
                                androidx.compose.material.icons.Icons.Filled.ArrowDownward, contentDescription = null,
                                tint = colors.iconTint, modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = unitMenuExpanded,
                            onDismissRequest = { unitMenuExpanded = false },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = colors.popupBackground
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.speed_limit_unit_kb)) },
                                onClick = { unit = SPEED_LIMIT_UNIT_KB; unitMenuExpanded = false }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.speed_limit_unit_mb)) },
                                onClick = { unit = SPEED_LIMIT_UNIT_MB; unitMenuExpanded = false }
                            )
                        }
                    }
                }
            }
        }
    }
}
