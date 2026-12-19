package org.modafox.browser.browser.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter

private val NetworkTypeChips = listOf(
    NetworkFilterType.ALL to "All",
    NetworkFilterType.XHR to "Fetch/XHR",
    NetworkFilterType.JS to "JS",
    NetworkFilterType.CSS to "CSS",
    NetworkFilterType.IMG to "Img",
    NetworkFilterType.DOC to "Doc",
    NetworkFilterType.OTHER to "Other"
)

@Composable
internal fun DevToolsNetworkTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onReloadPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selected = remember(state.networkEntries, state.selectedNetworkId) {
        state.selectedNetworkId?.let { id -> state.networkEntries.firstOrNull { it.requestId == id } }
    }

    if (selected != null) {
        NetworkDetailPanel(
            entry = selected,
            redactSecrets = state.redactSecrets,
            theme = theme,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onBack = { DevToolsController.selectNetworkRequest(null) },
            modifier = modifier
        )
        return
    }

    val filtered = remember(state.networkEntries, state.networkFilterType, state.networkFilterText) {
        val q = state.networkFilterText.trim()
        state.networkEntries.filter { entry ->
            entry.matchesType(state.networkFilterType) &&
                (q.isEmpty() || entry.url.contains(q, ignoreCase = true) || entry.method.contains(q, ignoreCase = true))
        }
    }

    val minStartMs = remember(filtered) { filtered.minOfOrNull { it.startTimeMs } ?: 0L }
    val maxEndMs = remember(filtered) {
        filtered.maxOfOrNull { it.startTimeMs + it.durationMs.coerceAtLeast(1L) } ?: (minStartMs + 1L)
    }
    val spanMs = (maxEndMs - minStartMs).coerceAtLeast(1L)
    val totalBytes = remember(filtered) { filtered.sumOf { it.contentLengthBytes() } }

    Column(modifier = modifier.fillMaxSize()) {
        // Search + options bar
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DevToolsSearchField(
                    value = state.networkFilterText,
                    onValueChange = { DevToolsController.setNetworkFilter(text = it) },
                    placeholder = stringResource(R.string.devtools_filter_hint),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_disable_cache),
                    selected = state.disableCache,
                    theme = theme,
                    onClick = { DevToolsController.setDisableCache(!state.disableCache) }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_preserve_log),
                    selected = state.preserveLog,
                    theme = theme,
                    onClick = { DevToolsController.setPreserveLog(!state.preserveLog) }
                )
                IconButton(onClick = onReloadPage, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = theme.colors.iconTint, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { DevToolsController.clearNetwork() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.devtools_clear), tint = theme.colors.iconTint, modifier = Modifier.size(16.dp))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                NetworkTypeChips.forEach { (type, label) ->
                    DevToolsFilterChip(
                        label = label,
                        selected = state.networkFilterType == type,
                        theme = theme,
                        onClick = { DevToolsController.setNetworkFilter(type = type) }
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (filtered.isEmpty()) {
                item(key = "net_empty", contentType = "empty") {
                    DevToolsEmptyState(
                        icon = Icons.Filled.SwapVert,
                        message = stringResource(R.string.devtools_network_empty),
                        theme = theme
                    ) {
                        DevToolsFilterChip(
                            label = stringResource(R.string.devtools_reload_to_record),
                            selected = true,
                            theme = theme,
                            onClick = onReloadPage
                        )
                    }
                }
            } else {
                items(filtered, key = { it.requestId }, contentType = { "net_row" }) { entry ->
                    NetworkEntryRow(
                        entry = entry,
                        minStartMs = minStartMs,
                        spanMs = spanMs,
                        theme = theme,
                        onClick = { DevToolsController.selectNetworkRequest(entry.requestId) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider.copy(alpha = 0.45f))
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.devtools_network_summary, filtered.size, formatBytesShort(totalBytes)),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.secondaryText
            )
            Text(
                text = "${spanMs} ms",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.secondaryText
            )
        }
    }
}

@Composable
private fun NetworkEntryRow(
    entry: NetworkEntry,
    minStartMs: Long,
    spanMs: Long,
    theme: DevToolsTheme,
    onClick: () -> Unit
) {
    val statusColor = when {
        entry.errorText.isNotEmpty() || entry.statusCode >= 400 -> theme.colors.colorError
        entry.statusCode in 300..399 -> theme.accent
        entry.statusCode in 200..299 -> theme.success
        else -> theme.colors.secondaryText
    }
    val statusLabel = when {
        entry.errorText.isNotEmpty() -> "ERR"
        entry.statusCode > 0 -> entry.statusCode.toString()
        else -> "…"
    }

    val startFrac = ((entry.startTimeMs - minStartMs).toFloat() / spanMs.toFloat()).coerceIn(0f, 0.96f)
    val durFrac = (entry.durationMs.coerceAtLeast(1L).toFloat() / spanMs.toFloat()).coerceIn(0.03f, 1f - startFrac)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(statusColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = statusLabel,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
            }
            Text(
                text = entry.method,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = theme.colors.secondaryText
            )
            Text(
                text = entry.displayName(),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (entry.fromCache) "(cache)" else if (entry.completed) "${entry.durationMs}ms" else "pending",
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.secondaryText
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${entry.resourceType} · ${entry.displayHost()}",
                fontSize = 10.sp,
                color = theme.colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Box(
                modifier = Modifier
                    .width(76.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(theme.colors.divider.copy(alpha = 0.35f))
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (startFrac > 0f) Spacer(modifier = Modifier.weight(startFrac))
                    Box(
                        modifier = Modifier
                            .weight(durFrac)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(statusColor)
                    )
                    val rem = (1f - startFrac - durFrac).coerceAtLeast(0f)
                    if (rem > 0f) Spacer(modifier = Modifier.weight(rem))
                }
            }
        }
    }
}

@Composable
private fun NetworkDetailPanel(
    entry: NetworkEntry,
    redactSecrets: Boolean,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var subTab by remember { mutableIntStateOf(0) } // 0=Headers, 1=Payload, 2=Response, 3=Timing
    var confirmRawCopy by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface)
                .padding(horizontal = 6.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = theme.colors.iconTint, modifier = Modifier.size(18.dp))
            }
            Text(
                text = "${entry.method} ${entry.displayName()}",
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            DevToolsFilterChip(
                label = stringResource(R.string.devtools_copy_curl),
                selected = false,
                theme = theme,
                onClick = {
                    if (!redactSecrets && entry.hasSecrets()) {
                        confirmRawCopy = true
                    } else {
                        copyDevToolsText(context, entry.toCurl(redactSecrets = redactSecrets))
                    }
                }
            )
        }

        if (confirmRawCopy) {
            ModaFoxDialog(
                title = stringResource(R.string.devtools_copy_raw_secrets_title),
                hideStatusBar = hideStatusBar,
                hideSystemNavigation = hideSystemNavigation,
                onDismiss = { confirmRawCopy = false },
                footer = {
                    ModaFoxDialogActionFooter(
                        onCancel = { confirmRawCopy = false },
                        positiveLabel = stringResource(R.string.action_copy),
                        onPositive = {
                            confirmRawCopy = false
                            copyDevToolsText(context, entry.toCurl(redactSecrets = false))
                        }
                    )
                }
            ) {
                Text(
                    text = stringResource(R.string.devtools_copy_raw_secrets_body),
                    fontSize = 13.sp,
                    color = theme.colors.onSurface,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.55f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to stringResource(R.string.devtools_net_headers),
                1 to stringResource(R.string.devtools_net_payload),
                2 to stringResource(R.string.devtools_net_response),
                3 to stringResource(R.string.devtools_net_timing)
            ).forEach { (idx, label) ->
                DevToolsFilterChip(label = label, selected = subTab == idx, theme = theme, onClick = { subTab = idx })
            }
            DevToolsFilterChip(
                label = stringResource(R.string.devtools_redact_secrets),
                selected = redactSecrets,
                theme = theme,
                onClick = { DevToolsController.setRedactSecrets(!redactSecrets) }
            )
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (subTab) {
                0 -> {
                    HeaderSection(
                        title = stringResource(R.string.devtools_net_general),
                        rows = listOfNotNull(
                            HttpHeader("Request URL", entry.url),
                            HttpHeader("Request Method", entry.method),
                            HttpHeader("Status Code", if (entry.statusCode > 0) "${entry.statusCode} ${entry.statusLine}" else (entry.errorText.ifEmpty { "Pending" })),
                            HttpHeader("Resource Type", entry.resourceType),
                            if (entry.ip.isNotEmpty()) HttpHeader("Remote Address", entry.ip) else null,
                            HttpHeader("From Cache", entry.fromCache.toString())
                        ),
                        theme = theme
                    )
                    if (entry.responseHeaders.isNotEmpty()) {
                        HeaderSection(stringResource(R.string.devtools_net_res_headers), entry.responseHeaders, theme)
                    }
                    if (entry.requestHeaders.isNotEmpty()) {
                        HeaderSection(stringResource(R.string.devtools_net_req_headers), entry.requestHeaders, theme)
                    }
                    val queryParams = remember(entry.url) { parseQueryParams(entry.url) }
                    if (queryParams.isNotEmpty()) {
                        HeaderSection(stringResource(R.string.devtools_net_query_params), queryParams, theme)
                    }
                }
                1 -> {
                    val body = entry.requestBody
                    if (body.isEmpty()) {
                        Text(stringResource(R.string.devtools_net_no_payload), fontSize = 12.sp, color = theme.colors.secondaryText)
                    } else {
                        CopyableCodeCard(body, theme) { copyDevToolsText(context, body) }
                    }
                }
                2 -> {
                    val pretty = entry.prettyResponseBody()
                    if (pretty.isEmpty()) {
                        Text(stringResource(R.string.devtools_net_no_response), fontSize = 12.sp, color = theme.colors.secondaryText)
                    } else {
                        CopyableCodeCard(pretty, theme) { copyDevToolsText(context, pretty) }
                    }
                }
                3 -> {
                    HeaderSection(
                        title = stringResource(R.string.devtools_net_timing),
                        rows = listOf(
                            HttpHeader("Waiting (TTFB)", "${entry.ttfbMs} ms"),
                            HttpHeader("Total Duration", "${entry.durationMs} ms"),
                            HttpHeader("Content Size", formatBytesShort(entry.contentLengthBytes()))
                        ),
                        theme = theme
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderSection(title: String, rows: List<HttpHeader>, theme: DevToolsTheme) {
    DevToolsCard(theme = theme) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                rows.forEach { h ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${h.name}:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                        Text(h.value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
                    }
                }
            }
        }
    }
}

@Composable
private fun CopyableCodeCard(text: String, theme: DevToolsTheme, onCopy: () -> Unit) {
    DevToolsCard(theme = theme) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = stringResource(R.string.action_copy),
                tint = theme.accent,
                modifier = Modifier
                    .size(16.dp)
                    .clickable(onClick = onCopy)
            )
        }
        SelectionContainer {
            Text(
                text = text,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = theme.colors.onSurface
            )
        }
    }
}

private fun parseQueryParams(url: String): List<HttpHeader> {
    val raw = runCatching { java.net.URI(url).rawQuery }.getOrNull().orEmpty()
    if (raw.isEmpty()) return emptyList()
    return raw.split("&").mapNotNull { pair ->
        if (pair.isEmpty()) return@mapNotNull null
        val eq = pair.indexOf('=')
        val key = if (eq >= 0) pair.substring(0, eq) else pair
        val value = if (eq >= 0) pair.substring(eq + 1) else ""
        fun dec(s: String) = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
        HttpHeader(dec(key), dec(value))
    }
}

private fun formatBytesShort(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
