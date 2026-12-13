package org.modafox.browser.downloads
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Folder

import org.modafox.browser.R

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import org.modafox.browser.ui.ModaFoxDialogStatusBarEffect
import org.modafox.browser.ui.rememberModaFoxBottomSheetState
import android.webkit.URLUtil
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.mediacapture.DetectedMedia
import org.modafox.browser.mediacapture.HlsSegmentEstimator
import org.modafox.browser.mediacapture.MEDIA_CAPTURE_CONVERT_TS_TO_MP4_DEFAULT
import org.modafox.browser.mediacapture.MEDIA_CAPTURE_CONVERT_TS_TO_MP4_PREF
import org.modafox.browser.mediacapture.ManifestType
import org.modafox.browser.mediacapture.MediaKind
import org.modafox.browser.mediacapture.MediaManifestParser
import org.modafox.browser.mediacapture.pickPairedAudio
import org.modafox.browser.mediacapture.download.HlsPlaylistFetcher
import org.modafox.browser.mediacapture.download.StreamContainerFormat
import org.modafox.browser.mediacapture.download.TrackKind
import org.modafox.browser.settings.common.dialogSectionBackground
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.settings.downloads.DownloadSettingsKeys
import org.modafox.browser.ui.ModaFoxScheduleDateTimeRows
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.listscreen.ConfirmDialogConfig
import org.modafox.browser.ui.listscreen.ConfirmDialogHost
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

data class ManualDownloadSubmission(
    val url: String,
    val filename: String,
    val retryEnabled: Boolean,
    val unmeteredOnly: Boolean,
    val speedLimitBytesPerSec: Long,
    val locationMode: String,
    val customLocationUri: String?,
    val categorizeEnabled: Boolean,
    val scheduledStartAtMillis: Long,
    val isStream: Boolean = false,
    val streamFormat: StreamContainerFormat? = null,
    val streamVideoUrl: String? = null,
    val streamAudioUrl: String? = null,
    val streamVideoWidth: Int? = null,
    val streamVideoHeight: Int? = null,
    val streamVideoBandwidth: Long? = null,
    val streamAudioBandwidth: Long? = null,
    val streamPrimaryIsAudio: Boolean = false,
    val estimatedTotalBytes: Long = 0L,
    val convertTsToMp4: Boolean = false,
    val startPaused: Boolean = false,
    val userAgent: String = "",
    val referer: String = "",
    val cookies: String = ""
)

private fun okhttp3.Request.Builder.sessionHeaders(userAgent: String, referer: String, cookies: String): okhttp3.Request.Builder = apply {
    header("User-Agent", userAgent)
    if (referer.isNotEmpty()) header("Referer", referer)
    if (cookies.isNotEmpty()) header("Cookie", cookies)
}

private data class ManualStreamPlan(
    val format: StreamContainerFormat,
    val videoUrl: String?,
    val audioUrl: String?,
    val videoWidth: Int?,
    val videoHeight: Int?,
    val videoBandwidth: Long?,
    val audioBandwidth: Long?,
    val primaryIsAudio: Boolean,
    val estimatedTotalBytes: Long,
    val containerExtension: String,
    val convertTsToMp4: Boolean = false
)

private const val MANUAL_MANIFEST_MAX_CHARS = 3 * 1024 * 1024

private fun manualManifestTypeFromExtension(url: String): ManifestType? {
    val path = url.substringBefore('?').substringBefore('#')
    return when (path.substringAfterLast('.', "").lowercase()) {
        "m3u8" -> ManifestType.HLS
        "mpd" -> ManifestType.DASH
        else -> null
    }
}

private fun manualManifestTypeFromContentType(contentType: String?): ManifestType? {
    val ct = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
    return when {
        ct.contains("mpegurl") -> ManifestType.HLS
        ct == "application/dash+xml" -> ManifestType.DASH
        else -> null
    }
}

private fun manualHeadContentType(url: String, userAgent: String, referer: String, cookies: String): String? = try {
    val request = okhttp3.Request.Builder().url(url).head().sessionHeaders(userAgent, referer, cookies).build()
    ModaFoxDownloadManager.httpClient.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful && resp.code != 405) null else resp.header("Content-Type")
    }
} catch (_: Exception) { null }

private fun fetchManualManifestText(url: String, userAgent: String, referer: String, cookies: String): String? = try {
    val request = okhttp3.Request.Builder().url(url).sessionHeaders(userAgent, referer, cookies).build()
    ModaFoxDownloadManager.httpClient.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful) null
        else resp.body.byteStream().bufferedReader().use { reader ->
            val buffer = CharArray(8 * 1024)
            val sb = StringBuilder()
            var total = 0
            while (total < MANUAL_MANIFEST_MAX_CHARS) {
                val read = reader.read(buffer)
                if (read == -1) break
                sb.append(buffer, 0, read)
                total += read
            }
            sb.toString()
        }
    }
} catch (_: Exception) { null }

private fun resolveManualHlsPlan(url: String, userAgent: String, referer: String, cookies: String, convertTsToMp4Pref: Boolean): ManualStreamPlan? {
    val text = fetchManualManifestText(url, userAgent, referer, cookies) ?: return null
    val entries = MediaManifestParser.parseHls(text, url)
    if (entries.isEmpty()) return null
    val isLeaf = entries.size == 1 && entries[0].groupUrl == null
    val chosen: DetectedMedia?
    val pairedAudio: DetectedMedia?
    if (isLeaf) {
        chosen = entries[0]
        pairedAudio = null
    } else {
        chosen = entries.filter { it.kind == MediaKind.VIDEO }.maxByOrNull { it.bandwidthBitsPerSec ?: 0L }
            ?: entries.filter { it.kind == MediaKind.AUDIO }.maxByOrNull { it.bandwidthBitsPerSec ?: 0L }
        pairedAudio = chosen?.takeIf { it.kind == MediaKind.VIDEO }?.let { pickPairedAudio(it, entries) }
    }
    if (chosen == null) return null
    val primaryIsAudio = chosen.kind == MediaKind.AUDIO
    val trackKind = if (primaryIsAudio) TrackKind.AUDIO else TrackKind.VIDEO
    val track = HlsPlaylistFetcher.fetch(chosen.url, referer, cookies, userAgent, trackKind) ?: return null
    val estimatedBytes = HlsSegmentEstimator.estimate(chosen, track, url).estimatedBytes ?: 0L
    val hasAudio = pairedAudio != null
    val convertTsToMp4 = convertTsToMp4Pref
    val finalExtension = when {
        hasAudio -> "mp4"
        primaryIsAudio -> when (track.containerHintExtension) {
            "mp4" -> "m4a"
            "ts" -> if (convertTsToMp4) "aac" else "ts"
            else -> track.containerHintExtension
        }
        track.containerHintExtension == "mp4" || convertTsToMp4 -> "mp4"
        else -> track.containerHintExtension
    }
    return ManualStreamPlan(
        format = StreamContainerFormat.HLS,
        videoUrl = if (!primaryIsAudio) chosen.url else null,
        audioUrl = pairedAudio?.url ?: (if (primaryIsAudio) chosen.url else null),
        videoWidth = if (!primaryIsAudio) chosen.width else null,
        videoHeight = if (!primaryIsAudio) chosen.height else null,
        videoBandwidth = if (!primaryIsAudio) chosen.bandwidthBitsPerSec else null,
        audioBandwidth = pairedAudio?.bandwidthBitsPerSec,
        primaryIsAudio = primaryIsAudio,
        estimatedTotalBytes = estimatedBytes,
        containerExtension = finalExtension,
        convertTsToMp4 = convertTsToMp4
    )
}

private fun resolveManualDashPlan(url: String, userAgent: String, referer: String, cookies: String): ManualStreamPlan? {
    val text = fetchManualManifestText(url, userAgent, referer, cookies) ?: return null
    val entries = MediaManifestParser.parseDash(text, url)
    if (entries.isEmpty()) return null
    val videoCandidate = entries.filter { it.kind == MediaKind.VIDEO }.maxByOrNull { it.bandwidthBitsPerSec ?: 0L }
    val primaryIsAudio = videoCandidate == null
    val chosen = videoCandidate
        ?: entries.filter { it.kind == MediaKind.AUDIO }.maxByOrNull { it.bandwidthBitsPerSec ?: 0L }
        ?: return null
    val pairedAudio = if (!primaryIsAudio) entries.filter { it.kind == MediaKind.AUDIO }.maxByOrNull { it.bandwidthBitsPerSec ?: 0L } else null
    val duration = chosen.durationSeconds
    val totalBandwidth = (chosen.bandwidthBitsPerSec ?: 0L) + (pairedAudio?.bandwidthBitsPerSec ?: 0L)
    val estimatedBytes = if (duration != null && duration > 0.0 && totalBandwidth > 0L) {
        ((duration * totalBandwidth) / 8.0).toLong()
    } else 0L
    return ManualStreamPlan(
        format = StreamContainerFormat.DASH,
        videoUrl = if (!primaryIsAudio) url else null,
        audioUrl = pairedAudio?.url ?: (if (primaryIsAudio) url else null),
        videoWidth = if (!primaryIsAudio) chosen.width else null,
        videoHeight = if (!primaryIsAudio) chosen.height else null,
        videoBandwidth = if (!primaryIsAudio) chosen.bandwidthBitsPerSec else null,
        audioBandwidth = pairedAudio?.bandwidthBitsPerSec,
        primaryIsAudio = primaryIsAudio,
        estimatedTotalBytes = estimatedBytes,
        containerExtension = if (primaryIsAudio) "m4a" else "mp4"
    )
}

private fun resolveManualStreamPlan(url: String, userAgent: String, referer: String, cookies: String, convertTsToMp4Pref: Boolean): ManualStreamPlan? {
    val type = manualManifestTypeFromExtension(url) ?: manualManifestTypeFromContentType(manualHeadContentType(url, userAgent, referer, cookies))
    return when (type) {
        ManifestType.HLS -> resolveManualHlsPlan(url, userAgent, referer, cookies, convertTsToMp4Pref)
        ManifestType.DASH -> resolveManualDashPlan(url, userAgent, referer, cookies)
        null -> null
    }
}

@Composable
fun DownloadManualDialog(
    hideStatusBar: Boolean, hideSystemNavigation: Boolean,
    prefillUrl: String? = null,
    session: IncomingDownloadSession? = null,
    onDismiss: () -> Unit,
    onSubmit: (ManualDownloadSubmission, onDismiss: () -> Unit, onRename: () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val activity = context as DownloadsActivity
    val colors = LocalModaFoxColors.current
    val scope = rememberCoroutineScope()
    val prefs = remember { androidx.preference.PreferenceManager.getDefaultSharedPreferences(context) }

    var url by remember { mutableStateOf(prefillUrl ?: "") }
    var isFetching by remember { mutableStateOf(false) }
    var isFetched by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }
    var filename by remember { mutableStateOf("") }
    var extension by remember { mutableStateOf("") }
    var fileSizeText by remember { mutableStateOf<String?>(null) }
    var fetchedContentLength by remember { mutableStateOf(-1L) }
    var streamPlan by remember { mutableStateOf<ManualStreamPlan?>(null) }

    var locationMode by remember {
        mutableStateOf(prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_LOCATION_MODE, DownloadSettingsKeys.MODE_DEFAULT) ?: DownloadSettingsKeys.MODE_DEFAULT)
    }
    var customUri by remember {
        mutableStateOf(prefs.getString(DownloadSettingsKeys.PREF_DOWNLOAD_CUSTOM_URI, null)?.let { Uri.parse(it) })
    }
    var locationMenuOpen by remember { mutableStateOf(false) }
    val categorizeEnabled = remember { DownloadCategories.isEnabled(context) }
    val destinationPreviewText = remember(locationMode, customUri, filename, extension, categorizeEnabled) {
        if (!categorizeEnabled) return@remember null
        val resolvedFilename = if (extension.isNotBlank()) "$filename.$extension" else filename
        val basePath = if (locationMode == DownloadSettingsKeys.MODE_CUSTOM) customUri?.let { uriToDisplayPath(it) } else DEFAULT_DOWNLOAD_PATH
        basePath?.let { it.trimEnd('/') + "/" + DownloadCategories.categorySubpathDisplay(categorizeEnabled, resolvedFilename) + resolvedFilename }
    }

    var retryEnabled by remember { mutableStateOf(prefs.getBoolean(DownloadSettingsKeys.PREF_RETRY_ENABLED, DownloadSettingsKeys.DEFAULT_RETRY_ENABLED)) }
    var unmeteredOnly by remember { mutableStateOf(prefs.getBoolean(DownloadSettingsKeys.PREF_UNMETERED_ONLY, DownloadSettingsKeys.DEFAULT_UNMETERED_ONLY)) }

    val initSpeedLimitAmount = remember { prefs.getInt(DownloadSettingsKeys.PREF_SPEED_LIMIT_AMOUNT, DownloadSettingsKeys.DEFAULT_SPEED_LIMIT_AMOUNT) }
    val initSpeedLimitUnit = remember { prefs.getString(DownloadSettingsKeys.PREF_SPEED_LIMIT_UNIT, DEFAULT_SPEED_LIMIT_UNIT) ?: DEFAULT_SPEED_LIMIT_UNIT }
    var speedLimitText by remember { mutableStateOf(if (initSpeedLimitAmount > 0) initSpeedLimitAmount.toString() else "") }
    val kbLabel = stringResource(R.string.speed_limit_unit_kb)
    val mbLabel = stringResource(R.string.speed_limit_unit_mb)
    var speedUnitLabel by remember { mutableStateOf(if (initSpeedLimitUnit == SPEED_LIMIT_UNIT_MB) mbLabel else kbLabel) }
    var speedUnitMenuOpen by remember { mutableStateOf(false) }

    var scheduleEnabled by remember { mutableStateOf(false) }
    var scheduledMillis by remember { mutableStateOf(0L) }
    var blockingError by remember { mutableStateOf<ConfirmDialogConfig?>(null) }
    var fetchedUserAgent by remember { mutableStateOf("") }
    var fetchedReferer by remember { mutableStateOf("") }
    var fetchedCookies by remember { mutableStateOf("") }

    fun doFetch() {
        val typed = url.trim()
        if (!URLUtil.isValidUrl(typed)) {
            urlError = context.getString(R.string.download_manual_error_invalid_url)
            return
        }
        urlError = null
        isFetching = true
        val activeSession = session?.takeIf {
            val prefillHost = prefillUrl?.let { p -> Uri.parse(p.trim()).host }
            prefillHost != null && prefillHost.equals(Uri.parse(typed).host, ignoreCase = true)
        }
        scope.launch {
            val ua = activeSession?.userAgent?.takeIf { it.isNotBlank() } ?: org.modafox.browser.browser.webview.ModaFoxGecko.defaultUserAgent()
            val referer = activeSession?.referer.orEmpty()
            val cookies = activeSession?.cookies.orEmpty()
            fetchedUserAgent = ua
            fetchedReferer = referer
            fetchedCookies = cookies
            val convertTsToMp4Pref = prefs.getBoolean(MEDIA_CAPTURE_CONVERT_TS_TO_MP4_PREF, MEDIA_CAPTURE_CONVERT_TS_TO_MP4_DEFAULT)
            val plan = withContext(Dispatchers.IO) { resolveManualStreamPlan(typed, ua, referer, cookies, convertTsToMp4Pref) }
            if (plan != null) {
                isFetching = false
                isFetched = true
                streamPlan = plan
                fetchedContentLength = plan.estimatedTotalBytes
                val urlName = Uri.parse(typed).lastPathSegment?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "download"
                filename = urlName
                extension = plan.containerExtension
                fileSizeText = if (plan.estimatedTotalBytes > 0L)
                    context.getString(R.string.download_dialog_file_size_estimated, formatFileSize(plan.estimatedTotalBytes))
                else context.getString(R.string.download_dialog_file_size_unknown)
                return@launch
            }
            streamPlan = null
            val result = withContext(Dispatchers.IO) {
                try {
                    val headRequest = okhttp3.Request.Builder().url(typed).head().sessionHeaders(ua, referer, cookies).build()
                    val headResponse = ModaFoxDownloadManager.httpClient.newCall(headRequest).execute()
                    headResponse.use { resp ->
                        if (!resp.isSuccessful && resp.code != 405) return@withContext null
                        val contentDisposition = resp.header("Content-Disposition") ?: ""
                        val contentType = resp.header("Content-Type")?.substringBefore(";")?.trim() ?: ""
                        var contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                        if (contentLength <= 0L) {
                            try {
                                val rangeRequest = okhttp3.Request.Builder().url(typed).get()
                                    .sessionHeaders(ua, referer, cookies).header("Range", "bytes=0-0").build()
                                val rangeResponse = ModaFoxDownloadManager.httpClient.newCall(rangeRequest).execute()
                                contentLength = rangeResponse.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                                    ?: rangeResponse.header("Content-Length")?.toLongOrNull() ?: -1L
                                rangeResponse.close()
                            } catch (_: Exception) { }
                        }
                        resolveFilename(typed, contentDisposition, contentType) to contentLength
                    }
                } catch (_: Exception) { null }
            }
            isFetching = false
            if (result == null) {
                urlError = context.getString(R.string.download_manual_error_network)
                return@launch
            }
            val (headName, contentLength) = result
            val resolvedName = activeSession?.filename?.takeIf { it.isNotBlank() } ?: headName
            isFetched = true
            fetchedContentLength = contentLength
            val dot = resolvedName.lastIndexOf('.')
            filename = if (dot > 0) resolvedName.substring(0, dot) else resolvedName
            extension = if (dot > 0) resolvedName.substring(dot + 1) else ""
            fileSizeText = if (contentLength > 0L) context.getString(R.string.download_dialog_file_size_value, formatFileSize(contentLength))
                else context.getString(R.string.download_dialog_file_size_unknown)
        }
    }

    fun resetFetchState() {
        if (isFetched) {
            isFetched = false
            filename = ""
            extension = ""
            fileSizeText = null
            fetchedContentLength = -1L
            streamPlan = null
        }
    }

    LaunchedEffect(Unit) {
        if (!prefillUrl.isNullOrBlank()) doFetch()
    }

    fun submitManual(startPaused: Boolean) {
        val resolvedFilename = if (extension.isNotBlank()) "$filename.$extension" else filename
        val storageError = checkStorageAvailable(context, fetchedContentLength, locationMode, customUri)
        if (storageError != null) {
            blockingError = ConfirmDialogConfig(
                title = context.getString(R.string.download_error_storage_title),
                message = storageError,
                positiveLabel = context.getString(R.string.action_ok)
            )
            return
        }
        val fat32Error = checkFat32FileSizeLimit(context, fetchedContentLength, locationMode, customUri)
        if (fat32Error != null) {
            blockingError = ConfirmDialogConfig(
                title = context.getString(R.string.download_error_fat32_title),
                message = fat32Error,
                positiveLabel = context.getString(R.string.action_ok)
            )
            return
        }
        val effectiveScheduledMillis = if (scheduleEnabled) scheduledMillis else 0L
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
        val plan = streamPlan
        val submission = ManualDownloadSubmission(
            url = url.trim(),
            filename = resolvedFilename,
            retryEnabled = retryEnabled,
            unmeteredOnly = unmeteredOnly,
            speedLimitBytesPerSec = speedLimitBytesPerSec,
            locationMode = locationMode,
            customLocationUri = customUri?.toString(),
            categorizeEnabled = categorizeEnabled,
            scheduledStartAtMillis = if (startPaused) 0L else effectiveScheduledMillis,
            isStream = plan != null,
            streamFormat = plan?.format,
            streamVideoUrl = plan?.videoUrl,
            streamAudioUrl = plan?.audioUrl,
            streamVideoWidth = plan?.videoWidth,
            streamVideoHeight = plan?.videoHeight,
            streamVideoBandwidth = plan?.videoBandwidth,
            streamAudioBandwidth = plan?.audioBandwidth,
            streamPrimaryIsAudio = plan?.primaryIsAudio ?: false,
            estimatedTotalBytes = plan?.estimatedTotalBytes ?: 0L,
            convertTsToMp4 = plan?.convertTsToMp4 ?: false,
            startPaused = startPaused,
            userAgent = fetchedUserAgent,
            referer = fetchedReferer,
            cookies = fetchedCookies
        )
        onSubmit(submission, onDismiss) {}
    }

    val addEnabled = isFetched && !isFetching && url.isNotBlank() && !scheduleEnabled
    val primaryEnabled = url.isNotBlank() && !isFetching
    val primaryLabel = when {
        isFetching -> stringResource(R.string.download_manual_fetching)
        isFetched -> stringResource(R.string.action_download)
        else -> stringResource(R.string.download_manual_fetch)
    }
    val onPrimary = { if (!isFetched) doFetch() else submitManual(startPaused = false) }
    val onAddPaused = { submitManual(startPaused = true) }

    ManualDownloadSheet(
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        addEnabled = addEnabled, onAddPaused = onAddPaused,
        primaryEnabled = primaryEnabled, primaryLabel = primaryLabel, onPrimary = onPrimary
    ) {
            ManualSection(stringResource(R.string.download_dialog_section_link)) {
                ModaFoxOutlinedTextField(
                    value = url,
                    onValueChange = { url = it; urlError = null; resetFetchState() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.download_manual_url_hint)) },
                    singleLine = true,
                    isError = urlError != null,
                    trailingIcon = if (isFetching) { { CircularProgressIndicator(modifier = Modifier.size(20.dp), color = colors.primary, strokeWidth = 2.dp) } } else null,
                    supportingText = urlError?.let { err -> { Text(err, color = colors.colorError) } }
                )
            }

            AnimatedVisibility(visible = isFetched) {
                Column {
                    ManualDivider()
                    ManualSection(stringResource(R.string.download_dialog_section_file)) {
                        val fullName = if (extension.isNotBlank()) "$filename.$extension" else filename
                        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.primary.copy(alpha = 0.10f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(fileTypePainter(fullName), contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
                            }
                            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                                Text(fullName, color = colors.onSurface, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                fileSizeText?.let { Text(it, color = colors.secondaryText, fontSize = 13.sp, modifier = Modifier.padding(top = 1.dp)) }
                            }
                        }
                        Row(Modifier.fillMaxWidth()) {
                            ModaFoxOutlinedTextField(
                                value = filename, onValueChange = { filename = it },
                                modifier = Modifier.weight(1f),
                                label = { Text(stringResource(R.string.download_dialog_filename_hint)) }, singleLine = true
                            )
                            ModaFoxOutlinedTextField(
                                value = extension, onValueChange = { extension = it },
                                modifier = Modifier.width(104.dp).padding(start = 8.dp),
                                label = { Text(stringResource(R.string.download_dialog_extension_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) }, singleLine = true
                            )
                        }
                    }
                }
            }

            ManualDivider()
            ManualSection(stringResource(R.string.download_dialog_section_location)) {
                var locationAnchorWidthPx by remember { mutableStateOf(0) }
                val density = LocalDensity.current
                Box(Modifier.onGloballyPositioned { coordinates -> locationAnchorWidthPx = coordinates.size.width }) {
                    ManualRow(
                        icon = Icons.Filled.Folder,
                        title = stringResource(R.string.download_location_label),
                        summary = if (locationMode == DownloadSettingsKeys.MODE_CUSTOM) stringResource(R.string.download_location_option_custom) else stringResource(R.string.download_location_option_default),
                        onClick = { locationMenuOpen = true }
                    ) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = null, tint = colors.iconTint)
                    }
                    DropdownMenu(
                        expanded = locationMenuOpen, onDismissRequest = { locationMenuOpen = false },
                        modifier = Modifier.width(with(density) { locationAnchorWidthPx.toDp() }),
                        shape = PopupShape, containerColor = colors.popupBackground, border = BorderStroke(1.dp, colors.popupStroke)
                    ) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.download_location_option_default), color = colors.onSurface) }, onClick = {
                            locationMode = DownloadSettingsKeys.MODE_DEFAULT; locationMenuOpen = false
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.download_location_option_custom), color = colors.onSurface) }, onClick = {
                            locationMode = DownloadSettingsKeys.MODE_CUSTOM; locationMenuOpen = false
                            if (customUri == null) {
                                activity.launchManualFolderPicker { uri ->
                                    DownloadSavedLocations.add(context, uri)
                                    customUri = uri
                                }
                            }
                        })
                    }
                }
                if (locationMode == DownloadSettingsKeys.MODE_CUSTOM) {
                    SavedLocationFolderRow(
                        customUri = customUri,
                        onSelect = { customUri = it },
                        onAddNew = {
                            activity.launchManualFolderPicker { uri ->
                                DownloadSavedLocations.add(context, uri)
                                customUri = uri
                            }
                        }
                    )
                }
                destinationPreviewText?.let {
                    Text(
                        it, color = colors.secondaryText, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 40.dp, top = 2.dp)
                    )
                }
            }

            ManualDivider()
            ManualSection(stringResource(R.string.download_dialog_section_options)) {
                ManualRow(
                    icon = Icons.Filled.Refresh,
                    title = stringResource(R.string.download_retry_enabled_title),
                    summary = stringResource(R.string.download_retry_enabled_summary),
                    onClick = { retryEnabled = !retryEnabled }
                ) { ModaFoxSwitch(checked = retryEnabled) }
                ManualRow(
                    icon = Icons.Filled.Wifi,
                    title = stringResource(R.string.download_unmetered_only_title),
                    summary = stringResource(R.string.download_dialog_unmetered_summary),
                    onClick = { unmeteredOnly = !unmeteredOnly }
                ) { ModaFoxSwitch(checked = unmeteredOnly) }

                ManualRow(
                    icon = Icons.Filled.Speed,
                    title = stringResource(R.string.download_dialog_speed_limit_title),
                    summary = stringResource(R.string.download_dialog_speed_limit_desc)
                ) {}
                Row(Modifier.padding(start = 40.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ModaFoxOutlinedTextField(
                        value = speedLimitText,
                        onValueChange = { speedLimitText = it.filter { c -> c.isDigit() } },
                        modifier = Modifier.weight(1f),
                        label = { Text(stringResource(R.string.download_dialog_speed_limit_hint)) },
                        singleLine = true
                    )
                    Box(Modifier.padding(start = 8.dp)) {
                        Row(
                            Modifier.clip(RoundedCornerShape(12.dp)).clickable { speedUnitMenuOpen = true }.padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(speedUnitLabel, color = colors.onSurface, fontSize = 14.sp)
                            Icon(Icons.Filled.ArrowDownward, contentDescription = null, tint = colors.iconTint, modifier = Modifier.padding(start = 2.dp))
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

                ManualRow(
                    icon = Icons.Filled.Schedule,
                    title = stringResource(R.string.download_schedule_this_title),
                    summary = stringResource(R.string.download_schedule_this_summary),
                    onClick = {
                        scheduleEnabled = !scheduleEnabled
                        if (scheduleEnabled) {
                            scheduledMillis = Calendar.getInstance().apply { add(Calendar.MINUTE, 1) }.timeInMillis
                            if (needsExactAlarmPermissionRationale(context)) blockingError = exactAlarmPermissionDialogConfig(context)
                        }
                    }
                ) { ModaFoxSwitch(checked = scheduleEnabled) }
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

    ConfirmDialogHost(blockingError, hideStatusBar, hideSystemNavigation) { blockingError = null }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualDownloadSheet(
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    addEnabled: Boolean,
    onAddPaused: () -> Unit,
    primaryEnabled: Boolean,
    primaryLabel: String,
    onPrimary: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalModaFoxColors.current
    val sheetState = rememberModaFoxBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.popupBackground,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.divider) }
    ) {
        ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding()) {
            Text(
                stringResource(R.string.download_manual_fab_desc),
                color = colors.onSurface, fontSize = 22.sp, fontWeight = FontWeight.Normal,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 10.dp)
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
            HorizontalDivider(color = colors.divider)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_cancel), color = colors.secondaryText, fontWeight = FontWeight.Medium)
                }
                FilledTonalButton(
                    onClick = onAddPaused, enabled = addEnabled,
                    modifier = Modifier.height(48.dp), shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.primary.copy(alpha = 0.14f), contentColor = colors.primary)
                ) { Text(stringResource(R.string.action_add), fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = onPrimary, enabled = primaryEnabled,
                    modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary)
                ) { Text(primaryLabel, fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun ManualSection(label: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalModaFoxColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(
            label, color = colors.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp,
            modifier = Modifier.padding(bottom = 10.dp)
        )
        content()
    }
}

@Composable
private fun ManualDivider() {
    HorizontalDivider(color = LocalModaFoxColors.current.divider.copy(alpha = 0.6f), modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable
private fun ManualRow(
    icon: ImageVector,
    title: String,
    summary: String?,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = colors.iconTint, modifier = Modifier.width(40.dp).size(22.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (summary != null) Text(summary, color = colors.secondaryText, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
        }
        trailing()
    }
}
