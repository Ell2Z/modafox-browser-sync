package org.modafox.browser.downloads

import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.FragmentManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.modafox.browser.R
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.ui.ModaFoxDialogStatusBarEffect
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import org.modafox.browser.ui.ModaFoxScheduleDateTimeRows
import org.modafox.browser.ui.ModaFoxSheetWindowInsets
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.rememberModaFoxBottomSheetState
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.formatFileSize
import java.util.Calendar

data class DownloadRequestSubmission(
    val filename: String,
    val retryEnabled: Boolean,
    val unmeteredOnly: Boolean,
    val speedLimitBytesPerSec: Long,
    val locationMode: String,
    val customLocationUri: String?,
    val categorizeEnabled: Boolean,
    val scheduledStartAtMillis: Long,
    val startPaused: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadRequestDialog(
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    url: String,
    onCopyLink: () -> Unit,
    initialFilename: String,
    contentLengthBytes: Long,
    fileSizeDisplayOverride: String? = null,
    fetchUrl: String? = null,
    fetchUserAgent: String = "",
    checkStorage: Boolean,
    showOptions: Boolean,
    showSchedule: Boolean = showOptions,
    showStorageInfo: Boolean = showOptions,
    initialLocationMode: String,
    initialCustomUri: Uri?,
    initialCategorizeEnabled: Boolean? = null,
    initialRetryEnabled: Boolean = false,
    initialUnmeteredOnly: Boolean = false,
    initialSpeedLimitAmount: Int = 0,
    initialSpeedLimitUnit: String = DEFAULT_SPEED_LIMIT_UNIT,
    showAddButton: Boolean = true,
    batchCount: Int = 0,
    largestFileBytes: Long = -1L,
    allowExternalDownloader: Boolean = false,
    externalUserAgent: String = fetchUserAgent,
    externalReferer: String = "",
    externalCookies: String = "",
    onPlay: ((filename: String) -> Unit)? = null,
    fragmentManager: FragmentManager,
    onLaunchFolderPicker: (onPicked: (Uri) -> Unit) -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (DownloadRequestSubmission, onDismiss: () -> Unit, onRename: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalModaFoxColors.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val filenameFocusRequester = remember { FocusRequester() }
    val sheetState = rememberModaFoxBottomSheetState(skipPartiallyExpanded = true)

    val dot = initialFilename.lastIndexOf('.')
    var filename by remember { mutableStateOf(if (dot > 0) initialFilename.substring(0, dot) else initialFilename) }
    var extension by remember { mutableStateOf(if (dot > 0) initialFilename.substring(dot + 1) else "") }
    var nameEdited by remember { mutableStateOf(false) }

    var effectiveContentLength by remember { mutableStateOf(contentLengthBytes) }
    var probedContentType by remember { mutableStateOf<String?>(null) }
    var isProbing by remember { mutableStateOf(fetchUrl != null) }

    LaunchedEffect(fetchUrl) {
        if (fetchUrl == null) return@LaunchedEffect
        val ua = fetchUserAgent.ifEmpty { "Mozilla/5.0" }
        val probe = withContext(Dispatchers.IO) {
            probeDownload(fetchUrl, ua, externalReferer, externalCookies, initialFilename)
        }
        if (!nameEdited && probe.filename != initialFilename) {
            val refinedDot = probe.filename.lastIndexOf('.')
            filename = if (refinedDot > 0) probe.filename.substring(0, refinedDot) else probe.filename
            extension = if (refinedDot > 0) probe.filename.substring(refinedDot + 1) else ""
        }
        effectiveContentLength = probe.size
        probedContentType = probe.mimeType
        isProbing = false
    }

    val sizePillText = remember(fileSizeDisplayOverride, isProbing, effectiveContentLength) {
        when {
            fileSizeDisplayOverride != null -> fileSizeDisplayOverride
            isProbing -> context.getString(R.string.download_sheet_size_checking)
            effectiveContentLength > 0L -> formatFileSize(effectiveContentLength)
            else -> context.getString(R.string.download_sheet_size_unknown)
        }
    }
    val resolvedMimeType = remember(extension, probedContentType) {
        probedContentType?.substringBefore(';')?.trim()?.takeIf { it.isNotBlank() }
            ?: extension.trim().lowercase().takeIf { it.isNotEmpty() }?.let { ext ->
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            }
            ?: "application/octet-stream"
    }

    var locationMode by remember { mutableStateOf(initialLocationMode) }
    var customUri by remember { mutableStateOf(initialCustomUri) }
    var locationMenuOpen by remember { mutableStateOf(false) }
    var optionsExpanded by remember { mutableStateOf(false) }
    var storageInfoText by remember { mutableStateOf("") }
    LaunchedEffect(showStorageInfo, optionsExpanded, locationMode, customUri) {
        if (!showStorageInfo || !optionsExpanded) return@LaunchedEffect
        storageInfoText = withContext(Dispatchers.IO) {
            resolveStorageInfoText(context, locationMode, customUri)
        }
    }
    val categorizeEnabled = remember(initialCategorizeEnabled) { initialCategorizeEnabled ?: DownloadCategories.isEnabled(context) }
    val destinationPreviewText = remember(locationMode, customUri, filename, extension, categorizeEnabled) {
        if (!categorizeEnabled || batchCount > 0) return@remember null
        val resolvedFilename = if (extension.isNotBlank()) "$filename.$extension" else filename
        val basePath = if (locationMode == DownloadSettingsKeys.MODE_CUSTOM) customUri?.let { uriToDisplayPath(it) } else DEFAULT_DOWNLOAD_PATH
        basePath?.let { it.trimEnd('/') + "/" + DownloadCategories.categorySubpathDisplay(categorizeEnabled, resolvedFilename) + resolvedFilename }
    }
    val savePathSummary = remember(locationMode, customUri, categorizeEnabled) {
        val basePath = if (locationMode == DownloadSettingsKeys.MODE_CUSTOM && customUri != null) {
            uriToDisplayPath(customUri!!)
        } else {
            DEFAULT_DOWNLOAD_PATH
        }
        if (categorizeEnabled) "$basePath (${context.getString(R.string.download_categorize_title)})" else basePath
    }

    var retryEnabled by remember { mutableStateOf(initialRetryEnabled) }
    var unmeteredOnly by remember { mutableStateOf(initialUnmeteredOnly) }

    var speedLimitText by remember { mutableStateOf(if (initialSpeedLimitAmount > 0) initialSpeedLimitAmount.toString() else "") }
    val kbLabel = stringResource(R.string.speed_limit_unit_kb)
    val mbLabel = stringResource(R.string.speed_limit_unit_mb)
    var speedUnitLabel by remember { mutableStateOf(if (initialSpeedLimitUnit == SPEED_LIMIT_UNIT_MB) mbLabel else kbLabel) }
    var speedUnitMenuOpen by remember { mutableStateOf(false) }

    var scheduleEnabled by remember { mutableStateOf(false) }
    var scheduledMillis by remember { mutableStateOf(0L) }
    var blockingError by remember { mutableStateOf<ConfirmDialogConfig?>(null) }
    var externalPickerOptions by remember { mutableStateOf<List<ExternalDownloaderOption>?>(null) }

    fun pickCustomFolder() {
        onLaunchFolderPicker { uri ->
            DownloadSavedLocations.add(context, uri)
            customUri = uri
        }
    }

    val canSubmit = batchCount > 0 || filename.isNotBlank()

    fun resolvedFullFilename(): String {
        val cleanName = filename.trim()
        val cleanExt = extension.trim().trimStart('.')
        return if (cleanExt.isNotEmpty()) "$cleanName.$cleanExt" else cleanName
    }

    fun submitRequest(startPaused: Boolean = false) {
        if (!canSubmit) return
        val resolvedFilename = resolvedFullFilename()
        if (checkStorage) {
            val storageError = checkStorageAvailable(context, effectiveContentLength, locationMode, customUri)
            if (storageError != null) {
                blockingError = ConfirmDialogConfig(
                    title = context.getString(R.string.download_error_storage_title),
                    message = storageError,
                    positiveLabel = context.getString(R.string.action_ok)
                )
                return
            }
        }
        val fat32Error = checkFat32FileSizeLimit(context, largestFileBytes.takeIf { it > 0L } ?: effectiveContentLength, locationMode, customUri)
        if (fat32Error != null) {
            blockingError = ConfirmDialogConfig(
                title = context.getString(R.string.download_error_fat32_title),
                message = fat32Error,
                positiveLabel = context.getString(R.string.action_ok)
            )
            return
        }
        val effectiveScheduledMillis = if (showSchedule && scheduleEnabled) scheduledMillis else 0L
        if (!startPaused && effectiveScheduledMillis > 0L && effectiveScheduledMillis <= System.currentTimeMillis()) {
            blockingError = ConfirmDialogConfig(
                title = context.getString(R.string.download_schedule_invalid_title),
                message = context.getString(R.string.download_schedule_past_time_error),
                positiveLabel = context.getString(R.string.action_ok)
            )
            return
        }
        val speedAmount = speedLimitText.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val speedUnit = if (speedUnitLabel == mbLabel) SPEED_LIMIT_UNIT_MB else SPEED_LIMIT_UNIT_KB
        val speedLimitBytesPerSec = resolveSpeedLimitBytesPerSec(context, speedAmount, speedUnit)
        val submission = DownloadRequestSubmission(
            filename = resolvedFilename,
            retryEnabled = retryEnabled,
            unmeteredOnly = unmeteredOnly,
            speedLimitBytesPerSec = speedLimitBytesPerSec,
            locationMode = locationMode,
            customLocationUri = customUri?.toString(),
            categorizeEnabled = categorizeEnabled,
            scheduledStartAtMillis = if (startPaused) 0L else effectiveScheduledMillis,
            startPaused = startPaused
        )
        onSubmit(submission, onDismiss) {
            if (batchCount == 0) {
                filenameFocusRequester.requestFocus()
                keyboardController?.show()
            }
        }
    }

    fun launchWithOption(option: ExternalDownloaderOption) {
        val launched = launchExternalDownloader(
            context = context,
            option = option,
            url = url,
            filename = resolvedFullFilename(),
            mimeType = resolvedMimeType,
            userAgent = externalUserAgent,
            referer = externalReferer,
            cookies = externalCookies
        )
        if (launched) {
            Toast.makeText(context, context.getString(R.string.download_sheet_external_opening, option.label), Toast.LENGTH_SHORT).show()
            externalPickerOptions = null
            onDismiss()
        } else {
            Toast.makeText(context, context.getString(R.string.download_sheet_external_failed, option.label), Toast.LENGTH_SHORT).show()
        }
    }

    val canPlay = onPlay != null && batchCount == 0 && isStreamableWebUrl(url) && isPlayableVideoExtension(extension)
    val isExternalEligible = allowExternalDownloader &&
        batchCount == 0 &&
        !url.startsWith("blob:", ignoreCase = true) &&
        !url.startsWith("data:", ignoreCase = true)
    var externalDownloaders by remember { mutableStateOf<List<ExternalDownloaderOption>>(emptyList()) }
    LaunchedEffect(isExternalEligible, url) {
        externalDownloaders = if (isExternalEligible) {
            withContext(Dispatchers.IO) { findInstalledExternalDownloaders(context, url) }
        } else {
            emptyList()
        }
    }

    fun openExternalDownloaderFlow() {
        when {
            externalDownloaders.size == 1 -> launchWithOption(externalDownloaders.first())
            externalDownloaders.size > 1 -> externalPickerOptions = externalDownloaders
        }
    }

    val sourceHost = remember(url) {
        runCatching { Uri.parse(url).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: url
    }
    val extBadgeLabel = extension.trim().uppercase().take(5).ifBlank { "FILE" }
    val cardBorder = if (colors.cardBackground == colors.background) {
        BorderStroke(1.dp, colors.divider.copy(alpha = 0.45f))
    } else {
        null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { ModaFoxSheetWindowInsets },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.background,
        contentColor = colors.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.secondaryText.copy(alpha = 0.4f)) }
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp, end = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.download_sheet_title),
                        color = colors.onSurface,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (batchCount > 0) {
                            stringResource(R.string.media_capture_selected_count, batchCount)
                        } else {
                            stringResource(R.string.download_sheet_subtitle)
                        },
                        color = colors.secondaryText,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = colors.secondaryText
                    )
                }
            }

            // Scrollable Info & Options Content
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Card 1: File Details
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardBackground,
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (batchCount > 0) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.media_capture_selected_count, batchCount),
                                color = colors.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = sizePillText,
                                color = colors.secondaryText,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    } else {
                        Column(Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.primary.copy(alpha = 0.12f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = extBadgeLabel,
                                        color = colors.primary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 12.dp)
                                ) {
                                    ModaFoxOutlinedTextField(
                                        value = filename,
                                        onValueChange = { filename = it; nameEdited = true },
                                        modifier = Modifier.weight(1f).focusRequester(filenameFocusRequester),
                                        label = { Text(stringResource(R.string.download_dialog_filename_hint)) },
                                        singleLine = true
                                    )
                                    ModaFoxOutlinedTextField(
                                        value = extension,
                                        onValueChange = { extension = it; nameEdited = true },
                                        modifier = Modifier.width(104.dp).padding(start = 8.dp),
                                        label = {
                                            Text(
                                                stringResource(R.string.download_dialog_extension_hint),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        singleLine = true
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = colors.surfaceVariant
                                ) {
                                    Text(
                                        text = sizePillText,
                                        color = colors.onSurface,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                                Text(
                                    text = resolvedMimeType,
                                    color = colors.secondaryText,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(start = 10.dp)
                                )
                                if (canPlay) {
                                    DownloadPlayButton(onClick = { onPlay.invoke(resolvedFullFilename()) })
                                }
                            }
                        }
                    }
                }

                // Card 2: Website / Source Info
                if (batchCount == 0) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = colors.cardBackground,
                        border = cardBorder,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Public,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = sourceHost,
                                    color = colors.onSurface,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
                                )
                                IconButton(
                                    onClick = onCopyLink,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentCopy,
                                        contentDescription = stringResource(R.string.download_dialog_link_clip_label),
                                        tint = colors.secondaryText,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = url,
                                color = colors.secondaryText,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                    }
                }

                // Card 3: Collapsible Save Location & Download Options
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = colors.cardBackground,
                    border = cardBorder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        val chevronRotation by animateFloatAsState(if (optionsExpanded) 180f else 0f, label = "optionsChevron")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { optionsExpanded = !optionsExpanded }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Folder,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                Text(
                                    text = stringResource(R.string.download_sheet_more_options),
                                    color = colors.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = savePathSummary,
                                    color = colors.secondaryText,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.MiddleEllipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.ExpandMore,
                                contentDescription = null,
                                tint = colors.secondaryText,
                                modifier = Modifier.size(20.dp).rotate(chevronRotation)
                            )
                        }

                        AnimatedVisibility(visible = optionsExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
                            ) {
                                HorizontalDivider(color = colors.divider.copy(alpha = 0.5f), modifier = Modifier.padding(bottom = 10.dp))

                                var locationAnchorWidthPx by remember { mutableStateOf(0) }
                                val density = LocalDensity.current
                                Box(Modifier.onGloballyPositioned { coordinates -> locationAnchorWidthPx = coordinates.size.width }) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable { locationMenuOpen = true }.padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.download_location_label), color = colors.secondaryText, fontSize = 11.sp)
                                            Text(
                                                if (locationMode == DownloadSettingsKeys.MODE_CUSTOM) {
                                                    stringResource(R.string.download_location_option_custom)
                                                } else {
                                                    stringResource(R.string.download_location_option_default)
                                                },
                                                color = colors.onSurface,
                                                fontSize = 14.sp,
                                                modifier = Modifier.padding(top = 2.dp)
                                            )
                                        }
                                        Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = colors.iconTint)
                                    }
                                    DropdownMenu(
                                        expanded = locationMenuOpen,
                                        onDismissRequest = { locationMenuOpen = false },
                                        modifier = Modifier.width(with(density) { locationAnchorWidthPx.toDp() }),
                                        shape = PopupShape,
                                        containerColor = colors.popupBackground,
                                        border = BorderStroke(1.dp, colors.popupStroke)
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.download_location_option_default), color = colors.onSurface) },
                                            onClick = { locationMode = DownloadSettingsKeys.MODE_DEFAULT; locationMenuOpen = false }
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.download_location_option_custom), color = colors.onSurface) },
                                            onClick = {
                                                locationMenuOpen = false
                                                locationMode = DownloadSettingsKeys.MODE_CUSTOM
                                                if (customUri == null) pickCustomFolder()
                                            }
                                        )
                                    }
                                }

                                if (locationMode == DownloadSettingsKeys.MODE_CUSTOM) {
                                    SavedLocationFolderRow(
                                        customUri = customUri,
                                        onSelect = { customUri = it },
                                        onAddNew = { pickCustomFolder() }
                                    )
                                }
                                if (showStorageInfo && storageInfoText.isNotEmpty()) {
                                    Text(storageInfoText, color = colors.secondaryText, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                                }
                                destinationPreviewText?.let {
                                    Text(
                                        it, color = colors.secondaryText, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp)
                                    )
                                }

                                if (showOptions) {
                                    Row(
                                        Modifier.fillMaxWidth().clickable { retryEnabled = !retryEnabled }.padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.download_retry_enabled_title), color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                            Text(stringResource(R.string.download_retry_enabled_summary), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                                        }
                                        ModaFoxSwitch(checked = retryEnabled)
                                    }
                                    Row(
                                        Modifier.fillMaxWidth().clickable { unmeteredOnly = !unmeteredOnly }.padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(stringResource(R.string.download_unmetered_only_title), color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                            Text(stringResource(R.string.download_dialog_unmetered_summary), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                                        }
                                        ModaFoxSwitch(checked = unmeteredOnly)
                                    }

                                    Text(
                                        stringResource(R.string.download_dialog_speed_limit_title), color = colors.onSurface,
                                        fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp)
                                    )
                                    Text(
                                        stringResource(R.string.download_dialog_speed_limit_desc), color = colors.secondaryText,
                                        fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ModaFoxOutlinedTextField(
                                            value = speedLimitText,
                                            onValueChange = { speedLimitText = it.filter { c -> c.isDigit() } },
                                            modifier = Modifier.weight(1f),
                                            label = { Text(stringResource(R.string.download_dialog_speed_limit_hint)) },
                                            singleLine = true
                                        )
                                        Box(Modifier.padding(start = 8.dp)) {
                                            Row(
                                                Modifier.clickable { speedUnitMenuOpen = true }.padding(horizontal = 12.dp, vertical = 14.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(speedUnitLabel, color = colors.onSurface, fontSize = 14.sp)
                                                Icon(Icons.Filled.ExpandMore, contentDescription = null, tint = colors.iconTint, modifier = Modifier.padding(start = 2.dp))
                                            }
                                            DropdownMenu(
                                                expanded = speedUnitMenuOpen, onDismissRequest = { speedUnitMenuOpen = false },
                                                shape = PopupShape, containerColor = colors.popupBackground, border = BorderStroke(1.dp, colors.popupStroke),
                                                modifier = Modifier.width(120.dp)
                                            ) {
                                                DropdownMenuItem(text = { Text(kbLabel, color = colors.onSurface) }, onClick = { speedUnitLabel = kbLabel; speedUnitMenuOpen = false })
                                                DropdownMenuItem(text = { Text(mbLabel, color = colors.onSurface) }, onClick = { speedUnitLabel = mbLabel; speedUnitMenuOpen = false })
                                            }
                                        }
                                    }

                                    if (showSchedule) {
                                        Row(
                                            Modifier.fillMaxWidth().clickable {
                                                scheduleEnabled = !scheduleEnabled
                                                if (scheduleEnabled) {
                                                    scheduledMillis = Calendar.getInstance().apply { add(Calendar.MINUTE, 1) }.timeInMillis
                                                    if (needsExactAlarmPermissionRationale(context)) blockingError = exactAlarmPermissionDialogConfig(context)
                                                }
                                            }.padding(vertical = 6.dp).padding(top = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(stringResource(R.string.download_schedule_this_title), color = colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                                Text(stringResource(R.string.download_schedule_this_summary), color = colors.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
                                            }
                                            ModaFoxSwitch(checked = scheduleEnabled)
                                        }
                                        if (scheduleEnabled) {
                                            ModaFoxScheduleDateTimeRows(
                                                scheduledMillis = scheduledMillis,
                                                onScheduledMillisChange = { scheduledMillis = it },
                                                hideStatusBar = hideStatusBar,
                                                hideSystemNavigation = hideSystemNavigation
                                            )
                                        }
                                    }
                                }

                                if (showAddButton && !(showSchedule && scheduleEnabled)) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable(enabled = canSubmit) { submitRequest(startPaused = true) }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        val addTint = if (canSubmit) colors.primary else colors.secondaryText.copy(alpha = 0.5f)
                                        Icon(
                                            imageVector = Icons.Filled.PauseCircleOutline,
                                            contentDescription = null,
                                            tint = addTint,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.download_sheet_add_paused),
                                            color = addTint,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(start = 8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Action Buttons: Download, External Downloader, Cancel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 14.dp)
            ) {
                Button(
                    onClick = { submitRequest() },
                    enabled = canSubmit,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_download),
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (externalDownloaders.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { openExternalDownloaderFlow() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, colors.divider),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.onSurface)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            tint = colors.iconTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.download_sheet_external_button),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .height(42.dp)
                ) {
                    Text(
                        text = stringResource(R.string.action_cancel),
                        color = colors.secondaryText,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }

    externalPickerOptions?.let { options ->
        ExternalDownloaderPickerSheet(
            options = options,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onSelect = ::launchWithOption,
            onDismiss = { externalPickerOptions = null }
        )
    }

    ConfirmDialogHost(blockingError, hideStatusBar, hideSystemNavigation) { blockingError = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExternalDownloaderPickerSheet(
    options: List<ExternalDownloaderOption>,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onSelect: (ExternalDownloaderOption) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val sheetState = rememberModaFoxBottomSheetState(skipPartiallyExpanded = true)
    val iconSizePx = with(LocalDensity.current) { 40.dp.roundToPx() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        contentWindowInsets = { ModaFoxSheetWindowInsets },
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = colors.background,
        contentColor = colors.onSurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.secondaryText.copy(alpha = 0.4f)) }
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.download_sheet_external_picker_title),
                        color = colors.onSurface,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.download_sheet_external_picker_subtitle),
                        color = colors.secondaryText,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_cancel),
                        tint = colors.secondaryText
                    )
                }
            }

            val pickerCardBorder = if (colors.cardBackground == colors.background) {
                BorderStroke(1.dp, colors.divider.copy(alpha = 0.45f))
            } else {
                null
            }
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { option ->
                    val bitmap = remember(option.packageName, option.icon) {
                        option.icon?.let { runCatching { it.toBitmap(iconSizePx, iconSizePx).asImageBitmap() }.getOrNull() }
                    }
                    Surface(
                        onClick = { onSelect(option) },
                        shape = RoundedCornerShape(14.dp),
                        color = colors.cardBackground,
                        border = pickerCardBorder,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (bitmap != null) {
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(colors.surfaceVariant),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(
                                    text = option.label,
                                    color = colors.onSurface,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = option.packageName,
                                    color = colors.secondaryText,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                tint = colors.secondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DownloadPlayButton(onClick: () -> Unit) {
    val colors = LocalModaFoxColors.current
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = null,
            tint = colors.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = stringResource(R.string.action_play),
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 4.dp)
        )
    }
}

private class DownloadProbeResult(val size: Long, val filename: String, val mimeType: String?)

private fun probeDownload(
    url: String,
    userAgent: String,
    referer: String,
    cookies: String,
    initialFilename: String
): DownloadProbeResult {
    var size = -1L
    var contentType: String? = null
    var contentDisposition: String? = null
    fun okhttp3.Request.Builder.withProbeHeaders(): okhttp3.Request.Builder = apply {
        header("User-Agent", userAgent)
        if (referer.isNotBlank()) header("Referer", referer)
        if (cookies.isNotBlank()) header("Cookie", cookies)
    }
    try {
        val request = okhttp3.Request.Builder().url(url).head().withProbeHeaders().build()
        ModaFoxDownloadManager.httpClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                size = response.header("Content-Length")?.toLongOrNull() ?: -1L
                contentType = response.header("Content-Type")
                contentDisposition = response.header("Content-Disposition")
            }
        }
    } catch (_: Throwable) {
    }
    var filename = DownloadFilenameResolver.refine(
        DownloadFilenameResolver.applyContentDisposition(initialFilename, contentDisposition),
        contentType,
        null
    )
    if (size > 0L && !DownloadFilenameResolver.needsSniffing(filename)) return DownloadProbeResult(size, filename, contentType)
    try {
        val request = okhttp3.Request.Builder().url(url).get()
            .withProbeHeaders()
            .header("Range", "bytes=0-${DownloadFilenameResolver.SNIFF_BYTES - 1}")
            .build()
        ModaFoxDownloadManager.httpClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                if (size <= 0L) {
                    size = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                        ?: response.header("Content-Length")?.toLongOrNull()?.takeIf { response.code == 200 } ?: -1L
                }
                contentType = contentType ?: response.header("Content-Type")
                val head = runCatching { DownloadFilenameResolver.readHead(response.body.byteStream()) }.getOrNull()
                filename = DownloadFilenameResolver.refine(
                    DownloadFilenameResolver.applyContentDisposition(filename, contentDisposition ?: response.header("Content-Disposition")),
                    contentType,
                    head
                )
            }
        }
    } catch (_: Throwable) {
    }
    return DownloadProbeResult(size, filename, contentType)
}
