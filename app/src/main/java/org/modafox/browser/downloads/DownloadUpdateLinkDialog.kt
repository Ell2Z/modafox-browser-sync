package org.modafox.browser.downloads

import org.modafox.browser.R

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.unit.dp
import org.modafox.browser.settings.common.dialogSectionBackground
import org.modafox.browser.settings.common.SettingsSection
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SIZE_TOLERANCE_MIN_BYTES = 64L * 1024
private const val SIZE_TOLERANCE_MAX_BYTES = 10L * 1024 * 1024
private const val SIZE_TOLERANCE_FRACTION = 0.001

private fun sizesWithinTolerance(a: Long, b: Long): Boolean {
    val diff = kotlin.math.abs(a - b)
    val tolerance = (maxOf(a, b) * SIZE_TOLERANCE_FRACTION).toLong()
        .coerceIn(SIZE_TOLERANCE_MIN_BYTES, SIZE_TOLERANCE_MAX_BYTES)
    return diff <= tolerance
}

private class LinkProbe(val size: Long, val isWebPage: Boolean)

private fun isWebPageType(contentType: String?): Boolean {
    val type = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return false
    return type == "text/html" || type == "application/xhtml+xml"
}

private fun sameHttpOrigin(a: String, b: String): Boolean {
    val ua = runCatching { android.net.Uri.parse(a) }.getOrNull() ?: return false
    val ub = runCatching { android.net.Uri.parse(b) }.getOrNull() ?: return false
    val sa = ua.scheme?.lowercase() ?: return false
    val sb = ub.scheme?.lowercase() ?: return false
    if (sa != sb || (sa != "http" && sa != "https")) return false
    val ha = ua.host ?: return false
    val hb = ub.host ?: return false
    val defaultPort = if (sa == "https") 443 else 80
    val pa = if (ua.port > 0) ua.port else defaultPort
    val pb = if (ub.port > 0) ub.port else defaultPort
    return ha.equals(hb, ignoreCase = true) && pa == pb
}

private fun linkProbeRequest(item: DownloadItem, url: String): okhttp3.Request.Builder =
    okhttp3.Request.Builder().url(url)
        .header("Accept", "*/*")
        .header("Accept-Encoding", "identity")
        .apply {
            if (item.userAgent.isNotBlank()) header("User-Agent", item.userAgent)
            if (sameHttpOrigin(item.url, url)) {
                if (item.referer.isNotBlank()) header("Referer", item.referer)
                if (item.cookies.isNotBlank()) header("Cookie", item.cookies)
            }
        }

private fun probeLink(item: DownloadItem, url: String): LinkProbe? {
    val head = runCatching {
        ModaFoxDownloadManager.httpClient.newCall(linkProbeRequest(item, url).head().build()).execute().use { response ->
            if (!response.isSuccessful) null
            else LinkProbe(response.header("Content-Length")?.toLongOrNull() ?: -1L, isWebPageType(response.header("Content-Type")))
        }
    }.getOrNull()
    if (head != null && (head.size >= 0 || head.isWebPage)) return head
    val ranged = runCatching {
        ModaFoxDownloadManager.httpClient.newCall(linkProbeRequest(item, url).get().header("Range", "bytes=0-0").build()).execute().use { response ->
            if (!response.isSuccessful) null
            else {
                val size = if (response.code == 206) {
                    response.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
                } else {
                    response.header("Content-Length")?.toLongOrNull() ?: -1L
                }
                LinkProbe(size, isWebPageType(response.header("Content-Type")))
            }
        }
    }.getOrNull()
    return ranged ?: head
}

@Composable
fun DownloadUpdateLinkDialog(item: DownloadItem, hideStatusBar: Boolean, hideSystemNavigation: Boolean, onDismiss: () -> Unit) {
    if (item.isStream) {
        StreamUpdateLinkDialog(item, hideStatusBar, hideSystemNavigation, onDismiss)
        return
    }
    val context = LocalContext.current
    val colors = LocalModaFoxColors.current

    var text by remember(item.id) { mutableStateOf(item.url) }
    var checking by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var helperText by remember { mutableStateOf<String?>(null) }
    var verifiedUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(text) {
        verifiedUrl = null
        val typed = text.trim()
        if (typed.isEmpty() || typed == item.url) {
            checking = false
            errorText = null
            helperText = null
            return@LaunchedEffect
        }
        errorText = null
        helperText = null
        checking = true
        delay(600)
        val probe = withContext(Dispatchers.IO) { probeLink(item, typed) }
        val remoteSize = probe?.size ?: -1L
        val expectsWebPage = item.filename.endsWith(".html", ignoreCase = true) || item.filename.endsWith(".htm", ignoreCase = true)
        checking = false
        when {
            probe == null -> {
                helperText = null
                errorText = context.getString(R.string.download_update_link_dialog_fetch_failed)
            }
            probe.isWebPage && !expectsWebPage -> {
                helperText = null
                errorText = context.getString(R.string.download_update_link_dialog_not_a_file)
            }
            remoteSize < 0 -> {
                errorText = null
                helperText = context.getString(R.string.download_update_link_dialog_size_unverifiable)
                verifiedUrl = typed
            }
            item.totalBytes <= 0 || sizesWithinTolerance(remoteSize, item.totalBytes) -> {
                errorText = null
                helperText = null
                verifiedUrl = typed
            }
            else -> {
                helperText = null
                errorText = context.getString(R.string.download_update_link_dialog_size_mismatch, remoteSize, item.totalBytes)
            }
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    ModaFoxDialog(
        title = stringResource(R.string.download_update_link_dialog_title),
        hideStatusBar = hideStatusBar, hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.download_update_link_dialog_positive),
                positiveEnabled = verifiedUrl != null,
                onPositive = {
                    val url = verifiedUrl ?: return@ModaFoxDialogActionFooter
                    ModaFoxDownloadManager.updateDownloadUrl(item.id, url)
                    onDismiss()
                }
            )
        }
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            SettingsSection(colors.dialogSectionBackground) {
                Column(Modifier.padding(16.dp)) {
                    ModaFoxOutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        singleLine = true,
                        isError = errorText != null,
                        trailingIcon = if (checking) {
                            { CircularProgressIndicator(modifier = Modifier.size(20.dp), color = colors.primary, strokeWidth = 2.dp) }
                        } else null,
                        supportingText = when {
                            errorText != null -> { { Text(errorText!!, color = colors.colorError) } }
                            helperText != null -> { { Text(helperText!!, color = colors.secondaryText) } }
                            else -> null
                        }
                    )
                }
            }
        }
    }
}
