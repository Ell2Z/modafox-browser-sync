package org.modafox.browser.backup

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.modafox.browser.R
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.privacy.AuthGateResult
import org.modafox.browser.privacy.DeviceAuthGate
import org.modafox.browser.privacy.PrivacyPrefs
import org.modafox.browser.settings.SettingsActivity
import org.modafox.browser.settings.common.RowDivider
import org.modafox.browser.settings.common.SettingsScreenScaffold
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.common.SettingsSectionLabel
import org.modafox.browser.settings.common.settingsSearchHighlight
import org.modafox.browser.ui.ModaFoxCheckbox
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter
import org.modafox.browser.ui.ModaFoxOutlinedPasswordField
import org.modafox.browser.ui.ModaFoxRadioButton
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.showModaFoxSnackbar
import org.modafox.browser.ui.theme.LocalModaFoxColors
import java.text.DateFormat
import java.util.Date

@Composable
internal fun BackupSettingsPane(activity: SettingsActivity) {
    val colors = LocalModaFoxColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(activity) }
    val hideStatusBar = remember { prefs.getBoolean("hide_status_bar", false) }
    val hideSystemNavigation = remember { prefs.getBoolean("hide_system_navigation", false) }

    var currentCounts by remember { mutableStateOf(BackupCounts()) }
    var countsLoaded by remember { mutableStateOf(false) }
    var exportSelection by remember { mutableStateOf(BackupSelection()) }
    var encryptEnabled by remember { mutableStateOf(false) }
    var exportPassword by remember { mutableStateOf("") }
    var exportConfirm by remember { mutableStateOf("") }
    var exportPasswordVisible by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    var pendingEncryptedUri by remember { mutableStateOf<Uri?>(null) }
    var unlockPassword by remember { mutableStateOf("") }
    var unlockPasswordVisible by remember { mutableStateOf(false) }
    var unlockError by remember { mutableStateOf<String?>(null) }

    var restorePreview by remember { mutableStateOf<BackupPreview?>(null) }
    var restoreSelection by remember { mutableStateOf(BackupSelection()) }
    var restoreMode by remember { mutableStateOf(BackupRestoreMode.MERGE) }

    var restoreResult by remember { mutableStateOf<BackupRestoreResult?>(null) }
    var reinstallingExtensions by remember { mutableStateOf(false) }
    var reinstallTriggered by remember { mutableStateOf(false) }

    val liveExtensionCount = ModaFoxExtensions.extensions.count { !it.temporary }
    val installsInFlight = ModaFoxExtensions.installsInFlight

    BackHandler(enabled = busy) {}

    fun reloadCounts() {
        scope.launch {
            currentCounts = withContext(Dispatchers.IO) { BackupExporter.inspectCurrentData(activity) }
            countsLoaded = true
        }
    }

    LaunchedEffect(Unit) {
        if (!ModaFoxExtensions.loaded) ModaFoxExtensions.refresh()
        reloadCounts()
    }

    val allExportSelected = exportSelection.bookmarks &&
        exportSelection.favorites &&
        exportSelection.settings &&
        exportSelection.profilesAndPermissions &&
        exportSelection.tabs &&
        exportSelection.history &&
        exportSelection.extensions

    val passwordValid = !encryptEnabled || (exportPassword.length >= 4 && exportPassword == exportConfirm)
    val canExport = !busy && exportSelection.hasAny && passwordValid

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE)
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        val sel = exportSelection
        val pw = if (encryptEnabled) exportPassword.toCharArray() else null
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { BackupExporter.exportToUri(activity, uri, sel, pw) }
            }
            pw?.fill('\u0000')
            busy = false
            outcome.onSuccess {
                exportPassword = ""
                exportConfirm = ""
                activity.showModaFoxSnackbar(
                    message = activity.getString(R.string.backup_export_success),
                    icon = Icons.Filled.CheckCircle
                )
            }.onFailure {
                activity.showModaFoxSnackbar(message = activity.getString(R.string.backup_export_failed))
            }
        }
    }

    fun startExportFlow() {
        scope.launch {
            if (PrivacyPrefs.appLockMode(prefs) == PrivacyPrefs.APP_LOCK_MODE_APP &&
                DeviceAuthGate.isAuthenticationAvailable(activity)
            ) {
                val auth = DeviceAuthGate.authenticate(
                    activity = activity,
                    title = activity.getString(R.string.backup_export_auth_title),
                    subtitle = activity.getString(R.string.backup_export_auth_subtitle)
                )
                if (auth != AuthGateResult.Success) return@launch
            }
            exportLauncher.launch(BackupExporter.suggestedFileName())
        }
    }

    fun inspectBackupFile(uri: Uri, password: CharArray? = null) {
        busy = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { BackupImporter.inspectUri(activity, uri, password) }
            password?.fill('\u0000')
            busy = false
            when (result) {
                is BackupInspectResult.Ready -> {
                    pendingEncryptedUri = null
                    unlockPassword = ""
                    unlockError = null
                    val c = result.preview.counts
                    restoreSelection = BackupSelection(
                        bookmarks = c.bookmarks > 0 || c.bookmarkFolders > 0,
                        favorites = c.favorites > 0,
                        settings = c.hasSettings,
                        profilesAndPermissions = c.profilesAndPermissionsTotal > 0,
                        tabs = c.tabs > 0,
                        history = c.history > 0,
                        extensions = result.preview.extensions.isNotEmpty()
                    )
                    restoreMode = BackupRestoreMode.MERGE
                    restorePreview = result.preview
                }
                BackupInspectResult.NeedsPassword -> {
                    pendingEncryptedUri = uri
                    unlockPassword = ""
                    unlockError = null
                }
                BackupInspectResult.WrongPassword -> {
                    pendingEncryptedUri = uri
                    unlockError = activity.getString(R.string.backup_wrong_password)
                }
                is BackupInspectResult.NewerVersion -> {
                    pendingEncryptedUri = null
                    activity.showModaFoxSnackbar(message = activity.getString(R.string.backup_newer_version_error))
                }
                is BackupInspectResult.Invalid -> {
                    pendingEncryptedUri = null
                    activity.showModaFoxSnackbar(message = activity.getString(R.string.backup_invalid_file))
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) inspectBackupFile(uri, null)
    }

    fun executeRestore(preview: BackupPreview, selection: BackupSelection, mode: BackupRestoreMode) {
        scope.launch {
            val lockMode = PrivacyPrefs.appLockMode(prefs)
            if (lockMode != PrivacyPrefs.APP_LOCK_MODE_OFF && DeviceAuthGate.isAuthenticationAvailable(activity)) {
                val auth = DeviceAuthGate.authenticate(
                    activity = activity,
                    title = activity.getString(R.string.backup_restore_auth_title),
                    subtitle = activity.getString(R.string.backup_restore_auth_subtitle)
                )
                if (auth != AuthGateResult.Success) return@launch
            }
            restorePreview = null
            busy = true
            val outcome = withContext(Dispatchers.IO) {
                runCatching { BackupImporter.restore(activity, preview, selection, mode) }
            }
            busy = false
            outcome.onSuccess { res ->
                reloadCounts()
                reinstallTriggered = false
                restoreResult = res
            }.onFailure {
                activity.showModaFoxSnackbar(message = activity.getString(R.string.backup_restore_failed))
            }
        }
    }

    SettingsScreenScaffold {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            SettingsSectionLabel(
                stringResource(R.string.backup_section_export),
                modifier = Modifier.weight(1f)
            )
            TextButton(
                enabled = !busy,
                onClick = {
                    val target = !allExportSelected
                    exportSelection = BackupSelection(
                        bookmarks = target,
                        favorites = target,
                        settings = target,
                        profilesAndPermissions = target,
                        tabs = target,
                        history = target,
                        extensions = target
                    )
                }
            ) {
                Text(
                    stringResource(if (allExportSelected) R.string.backup_deselect_all else R.string.backup_select_all),
                    color = colors.primary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        SettingsSection(colors.cardBackground) {
            BackupCheckRow(
                icon = Icons.Filled.Bookmarks,
                title = stringResource(R.string.backup_item_bookmarks),
                countText = if (countsLoaded) currentCounts.bookmarks.toString() else null,
                countZero = countsLoaded && currentCounts.bookmarks == 0,
                checked = exportSelection.bookmarks,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(bookmarks = it) }
            RowDivider(colors.divider)
            BackupCheckRow(
                icon = Icons.Filled.Star,
                title = stringResource(R.string.backup_item_favorites),
                countText = if (countsLoaded) currentCounts.favorites.toString() else null,
                countZero = countsLoaded && currentCounts.favorites == 0,
                checked = exportSelection.favorites,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(favorites = it) }
            RowDivider(colors.divider)
            BackupCheckRow(
                icon = Icons.Filled.Tune,
                title = stringResource(R.string.backup_item_settings),
                countText = null,
                countZero = false,
                checked = exportSelection.settings,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(settings = it) }
            RowDivider(colors.divider)
            BackupCheckRow(
                icon = Icons.Filled.ManageAccounts,
                title = stringResource(R.string.backup_item_profiles_permissions),
                countText = if (countsLoaded) currentCounts.profilesAndPermissionsTotal.toString() else null,
                countZero = countsLoaded && currentCounts.profilesAndPermissionsTotal == 0,
                checked = exportSelection.profilesAndPermissions,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(profilesAndPermissions = it) }
            RowDivider(colors.divider)
            BackupCheckRow(
                icon = Icons.Filled.Tab,
                title = stringResource(R.string.backup_item_tabs),
                countText = if (countsLoaded) currentCounts.tabs.toString() else null,
                countZero = countsLoaded && currentCounts.tabs == 0,
                checked = exportSelection.tabs,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(tabs = it) }
            RowDivider(colors.divider)
            BackupCheckRow(
                icon = Icons.Filled.History,
                title = stringResource(R.string.backup_item_history),
                countText = if (countsLoaded) currentCounts.history.toString() else null,
                countZero = countsLoaded && currentCounts.history == 0,
                checked = exportSelection.history,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(history = it) }
            RowDivider(colors.divider)
            BackupCheckRow(
                icon = Icons.Filled.Extension,
                title = stringResource(R.string.backup_item_extensions),
                countText = if (ModaFoxExtensions.loaded) liveExtensionCount.toString() else null,
                countZero = ModaFoxExtensions.loaded && liveExtensionCount == 0,
                checked = exportSelection.extensions,
                enabled = !busy
            ) { exportSelection = exportSelection.copy(extensions = it) }
            RowDivider(colors.divider)

            val encryptTitle = stringResource(R.string.backup_encrypt_title)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .settingsSearchHighlight(encryptTitle, colors.primary)
                    .clickable(enabled = !busy) {
                        val next = !encryptEnabled
                        encryptEnabled = next
                        if (!next) {
                            exportPassword = ""
                            exportConfirm = ""
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.primary.copy(alpha = 0.12f))
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(encryptTitle, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(
                        stringResource(R.string.backup_encrypt_summary),
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp
                    )
                }
                Spacer(Modifier.width(12.dp))
                ModaFoxSwitch(checked = encryptEnabled)
            }

            AnimatedVisibility(visible = encryptEnabled) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                ) {
                    ModaFoxOutlinedPasswordField(
                        value = exportPassword,
                        onValueChange = { exportPassword = it },
                        passwordVisible = exportPasswordVisible,
                        label = { Text(stringResource(R.string.backup_password_hint)) },
                        isError = exportPassword.isNotEmpty() && exportPassword.length < 4,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                        trailingIcon = {
                            IconButton(onClick = { exportPasswordVisible = !exportPasswordVisible }) {
                                Icon(
                                    if (exportPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = null
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    ModaFoxOutlinedPasswordField(
                        value = exportConfirm,
                        onValueChange = { exportConfirm = it },
                        passwordVisible = exportPasswordVisible,
                        label = { Text(stringResource(R.string.backup_password_confirm_hint)) },
                        isError = exportConfirm.isNotEmpty() && exportConfirm != exportPassword,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (exportPassword.isNotEmpty() && exportPassword.length < 4) {
                        Text(
                            stringResource(R.string.backup_password_too_short),
                            color = colors.colorError,
                            fontSize = 12.sp
                        )
                    } else if (exportConfirm.isNotEmpty() && exportConfirm != exportPassword) {
                        Text(
                            stringResource(R.string.backup_password_mismatch),
                            color = colors.colorError,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)) {
                val exportTitle = stringResource(R.string.backup_export_button)
                Button(
                    onClick = ::startExportFlow,
                    enabled = canExport,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .settingsSearchHighlight(exportTitle, colors.primary)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            color = colors.onPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(exportTitle, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        SettingsSectionLabel(stringResource(R.string.backup_section_restore))
        SettingsSection(colors.cardBackground) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth().padding(16.dp)
            ) {
                Text(
                    stringResource(R.string.backup_restore_description),
                    color = colors.secondaryText,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
                val restoreTitle = stringResource(R.string.backup_choose_file_button)
                OutlinedButton(
                    onClick = { importLauncher.launch(arrayOf("*/*")) },
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .settingsSearchHighlight(restoreTitle, colors.primary)
                ) {
                    Icon(Icons.Filled.FileOpen, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(restoreTitle, color = colors.primary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        Surface(
            color = colors.surfaceVariant.copy(alpha = 0.5f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.padding(14.dp)
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = colors.secondaryText,
                    modifier = Modifier.padding(top = 1.dp).size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.backup_privacy_note),
                    color = colors.secondaryText,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }

    pendingEncryptedUri?.let { uri ->
        ModaFoxDialog(
            title = stringResource(R.string.backup_unlock_title),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = {
                pendingEncryptedUri = null
                unlockPassword = ""
                unlockError = null
            },
            footer = {
                ModaFoxDialogActionFooter(
                    onCancel = {
                        pendingEncryptedUri = null
                        unlockPassword = ""
                        unlockError = null
                    },
                    positiveLabel = stringResource(R.string.backup_unlock_button),
                    positiveEnabled = unlockPassword.isNotEmpty() && !busy,
                    onPositive = { inspectBackupFile(uri, unlockPassword.toCharArray()) }
                )
            }
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                Text(
                    stringResource(R.string.backup_unlock_message),
                    color = colors.secondaryText,
                    fontSize = 13.5.sp
                )
                ModaFoxOutlinedPasswordField(
                    value = unlockPassword,
                    onValueChange = {
                        unlockPassword = it
                        unlockError = null
                    },
                    passwordVisible = unlockPasswordVisible,
                    label = { Text(stringResource(R.string.backup_password_hint)) },
                    isError = unlockError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    trailingIcon = {
                        IconButton(onClick = { unlockPasswordVisible = !unlockPasswordVisible }) {
                            Icon(
                                if (unlockPasswordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                unlockError?.let { err ->
                    Text(err, color = colors.colorError, fontSize = 12.5.sp)
                }
            }
        }
    }

    restorePreview?.let { preview ->
        val c = preview.counts
        val hasAnyItems = (c.bookmarks > 0 || c.bookmarkFolders > 0) ||
            c.favorites > 0 ||
            c.hasSettings ||
            c.profilesAndPermissionsTotal > 0 ||
            c.tabs > 0 ||
            c.history > 0 ||
            preview.extensions.isNotEmpty()
        val dateText = remember(preview.createdAtMillis) {
            if (preview.createdAtMillis > 0L) {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(preview.createdAtMillis))
            } else {
                ""
            }
        }
        ModaFoxDialog(
            title = stringResource(R.string.backup_preview_title),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { restorePreview = null },
            footer = {
                ModaFoxDialogActionFooter(
                    onCancel = { restorePreview = null },
                    positiveLabel = stringResource(R.string.backup_restore_confirm_button),
                    positiveEnabled = hasAnyItems && restoreSelection.hasAny && !busy,
                    onPositive = { executeRestore(preview, restoreSelection, restoreMode) }
                )
            }
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)) {
                val meta = buildString {
                    if (preview.appVersion.isNotBlank()) append("ModaFox v${preview.appVersion}")
                    if (dateText.isNotBlank()) {
                        if (isNotEmpty()) append(" · ")
                        append(dateText)
                    }
                }
                if (meta.isNotEmpty() || preview.encrypted) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(start = 4.dp, bottom = 10.dp)
                    ) {
                        if (meta.isNotEmpty()) {
                            Text(meta, color = colors.secondaryText, fontSize = 12.5.sp)
                        }
                        if (preview.encrypted) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.primary.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    stringResource(R.string.backup_encrypted_badge),
                                    color = colors.primary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                if (!hasAnyItems) {
                    Text(
                        stringResource(R.string.backup_empty_preview),
                        color = colors.secondaryText,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp)
                    )
                } else {
                    if (c.bookmarks > 0 || c.bookmarkFolders > 0) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_bookmarks),
                            count = c.bookmarks,
                            checked = restoreSelection.bookmarks
                        ) { restoreSelection = restoreSelection.copy(bookmarks = it) }
                    }
                    if (c.favorites > 0) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_favorites),
                            count = c.favorites,
                            checked = restoreSelection.favorites
                        ) { restoreSelection = restoreSelection.copy(favorites = it) }
                    }
                    if (c.hasSettings) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_settings),
                            count = null,
                            checked = restoreSelection.settings
                        ) { restoreSelection = restoreSelection.copy(settings = it) }
                    }
                    if (c.profilesAndPermissionsTotal > 0) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_profiles_permissions),
                            count = c.profilesAndPermissionsTotal,
                            checked = restoreSelection.profilesAndPermissions
                        ) { restoreSelection = restoreSelection.copy(profilesAndPermissions = it) }
                    }
                    if (c.tabs > 0) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_tabs),
                            count = c.tabs,
                            checked = restoreSelection.tabs
                        ) { restoreSelection = restoreSelection.copy(tabs = it) }
                    }
                    if (c.history > 0) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_history),
                            count = c.history,
                            checked = restoreSelection.history
                        ) { restoreSelection = restoreSelection.copy(history = it) }
                    }
                    if (preview.extensions.isNotEmpty()) {
                        PreviewCheckItem(
                            title = stringResource(R.string.backup_item_extensions),
                            count = preview.extensions.size,
                            checked = restoreSelection.extensions
                        ) { restoreSelection = restoreSelection.copy(extensions = it) }
                    }

                    Spacer(Modifier.height(10.dp))
                    RowDivider(colors.divider)
                    Spacer(Modifier.height(10.dp))

                    Text(
                        stringResource(R.string.backup_restore_mode_label),
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                    RestoreModeOption(
                        title = stringResource(R.string.backup_mode_merge_title),
                        summary = stringResource(R.string.backup_mode_merge_summary),
                        selected = restoreMode == BackupRestoreMode.MERGE,
                        destructive = false
                    ) { restoreMode = BackupRestoreMode.MERGE }
                    Spacer(Modifier.height(4.dp))
                    RestoreModeOption(
                        title = stringResource(R.string.backup_mode_replace_title),
                        summary = stringResource(R.string.backup_mode_replace_summary),
                        selected = restoreMode == BackupRestoreMode.REPLACE,
                        destructive = true
                    ) { restoreMode = BackupRestoreMode.REPLACE }
                }
            }
        }
    }

    restoreResult?.let { result ->
        val installsActive = reinstallingExtensions || (reinstallTriggered && installsInFlight > 0)
        val summaryLines = buildList {
            if (result.bookmarksRestored > 0) {
                add("${stringResource(R.string.backup_item_bookmarks)}: ${result.bookmarksRestored}")
            }
            if (result.favoritesRestored > 0) {
                add("${stringResource(R.string.backup_item_favorites)}: ${result.favoritesRestored}")
            }
            if (result.tabsRestored > 0) {
                add("${stringResource(R.string.backup_item_tabs)}: ${result.tabsRestored}")
            }
            if (result.historyRestored > 0) {
                add("${stringResource(R.string.backup_item_history)}: ${result.historyRestored}")
            }
            if (result.profilesRestored > 0 || result.permissionsRestored > 0) {
                add("${stringResource(R.string.backup_item_profiles_permissions)}: ${result.profilesRestored + result.permissionsRestored}")
            }
            if (result.settingsRestored) {
                add(stringResource(R.string.backup_item_settings))
            }
        }
        ModaFoxDialog(
            title = stringResource(R.string.backup_restore_done_title),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            cancelable = !installsActive,
            onDismiss = {
                if (!installsActive) {
                    restoreResult = null
                }
            },
            footer = {
                if (result.needsRestart) {
                    ModaFoxDialogActionFooter(
                        onCancel = {
                            if (!installsActive) restoreResult = null
                        },
                        cancelLabel = stringResource(R.string.backup_restore_later),
                        positiveLabel = stringResource(R.string.backup_restart_now),
                        positiveEnabled = !installsActive,
                        onPositive = {
                            restoreResult = null
                            activity.restartAppAfterRestore()
                        }
                    )
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { restoreResult = null },
                            enabled = !installsActive
                        ) {
                            Text(
                                stringResource(R.string.action_ok),
                                color = if (!installsActive) colors.primary else colors.secondaryText,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)
            ) {
                Text(
                    stringResource(
                        if (result.needsRestart) R.string.backup_restore_done_restart_message
                        else R.string.backup_restore_done_message
                    ),
                    color = colors.secondaryText,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
                if (summaryLines.isNotEmpty()) {
                    Surface(
                        color = colors.surfaceVariant.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            summaryLines.joinToString("\n"),
                            color = colors.onSurface,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
                if (result.missingExtensions.isNotEmpty()) {
                    Surface(
                        color = colors.surfaceVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            Text(
                                stringResource(
                                    R.string.backup_missing_extensions_title,
                                    result.missingExtensions.size
                                ),
                                color = colors.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                result.missingExtensions.joinToString(", ") { it.name },
                                color = colors.secondaryText,
                                fontSize = 12.sp,
                                lineHeight = 17.sp
                            )
                            OutlinedButton(
                                onClick = {
                                    reinstallingExtensions = true
                                    reinstallTriggered = true
                                    scope.launch {
                                        val started = BackupImporter.reinstallMissingExtensions(result.missingExtensions)
                                        reinstallingExtensions = false
                                        if (started == 0) reinstallTriggered = false
                                        activity.showModaFoxSnackbar(
                                            message = activity.getString(
                                                if (started > 0) R.string.backup_reinstall_started
                                                else R.string.backup_reinstall_none_found,
                                                started
                                            ),
                                            icon = Icons.Filled.Restore
                                        )
                                    }
                                },
                                enabled = !installsActive,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (installsActive) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.backup_installing_extensions_wait))
                                } else {
                                    Icon(Icons.Filled.Extension, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.backup_reinstall_extensions_button))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupCheckRow(
    icon: ImageVector,
    title: String,
    countText: String?,
    countZero: Boolean,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.primary.copy(alpha = 0.12f))
        ) {
            Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        Text(
            title,
            color = colors.onSurface,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        if (countText != null) {
            Text(
                countText,
                color = if (countZero) colors.secondaryText.copy(alpha = 0.55f) else colors.secondaryText,
                fontSize = 13.sp,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        ModaFoxCheckbox(checked = checked, onCheckedChange = { if (enabled) onCheckedChange(it) })
    }
}

@Composable
private fun PreviewCheckItem(
    title: String,
    count: Int?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        ModaFoxCheckbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(
            title,
            color = colors.onSurface,
            fontSize = 14.sp,
            modifier = Modifier.weight(1f)
        )
        if (count != null) {
            Text(count.toString(), color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(end = 6.dp))
        }
    }
}

@Composable
private fun RestoreModeOption(
    title: String,
    summary: String,
    selected: Boolean,
    destructive: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val highlightDestructive = destructive && selected
    val bgColor = if (highlightDestructive) colors.colorError.copy(alpha = 0.10f) else Color.Transparent
    val borderMod = if (highlightDestructive) {
        Modifier.border(1.dp, colors.colorError.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
    } else {
        Modifier
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .then(borderMod)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp)
    ) {
        ModaFoxRadioButton(selected = selected)
        Column(Modifier.weight(1f).padding(start = 6.dp)) {
            Text(
                title,
                color = if (highlightDestructive) colors.colorError else colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                summary,
                color = if (highlightDestructive) colors.colorError.copy(alpha = 0.85f) else colors.secondaryText,
                fontSize = 12.sp,
                lineHeight = 16.sp
            )
        }
    }
}
