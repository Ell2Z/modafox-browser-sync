package org.modafox.browser.browser.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
internal fun DevToolsNetworkTab(
    state: DevToolsUiState,
    onReloadPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val selected = remember(state.networkEntries, state.selectedNetworkId) {
        state.selectedNetworkId?.let { id -> state.networkEntries.firstOrNull { it.requestId == id } }
    }

    if (selected != null) {
        NetworkDetailPanel(
            entry = selected,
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground.copy(alpha = 0.6f))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.background)
                    .border(0.8.dp, colors.divider, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                if (state.networkFilterText.isEmpty()) {
                    Text(stringResource(R.string.devtools_filter_hint), fontSize = 11.sp, color = colors.secondaryText)
                }
                BasicTextField(
                    value = state.networkFilterText,
                    onValueChange = { DevToolsController.setNetworkFilter(text = it) },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            FilterChipButton(
                label = stringResource(R.string.devtools_disable_cache),
                selected = state.disableCache,
                onClick = { DevToolsController.setDisableCache(!state.disableCache) }
            )
            FilterChipButton(
                label = stringResource(R.string.devtools_preserve_log),
                selected = state.preserveLog,
                onClick = { DevToolsController.setPreserveLog(!state.preserveLog) }
            )
            IconButton(onClick = onReloadPage, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = colors.iconTint, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { DevToolsController.clearNetwork() }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.devtools_clear), tint = colors.iconTint, modifier = Modifier.size(16.dp))
            }
        }

        // Resource type filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground.copy(alpha = 0.35f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(
                NetworkFilterType.ALL to "All",
                NetworkFilterType.XHR to "Fetch/XHR",
                NetworkFilterType.JS to "JS",
                NetworkFilterType.CSS to "CSS",
                NetworkFilterType.IMG to "Img",
                NetworkFilterType.DOC to "Doc",
                NetworkFilterType.OTHER to "Other"
            ).forEach { (type, label) ->
                FilterChipButton(
                    label = label,
                    selected = state.networkFilterType == type,
                    onClick = { DevToolsController.setNetworkFilter(type = type) }
                )
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)

        LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (filtered.isEmpty()) {
                item(key = "net_empty") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.devtools_network_empty),
                            fontSize = 12.sp,
                            color = colors.secondaryText
                        )
                        FilterChipButton(
                            label = stringResource(R.string.devtools_reload_to_record),
                            selected = true,
                            onClick = onReloadPage
                        )
                    }
                }
            } else {
                items(filtered, key = { it.requestId }) { entry ->
                    NetworkEntryRow(
                        entry = entry,
                        minStartMs = minStartMs,
                        spanMs = spanMs,
                        onClick = { DevToolsController.selectNetworkRequest(entry.requestId) }
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = colors.divider.copy(alpha = 0.45f))
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground)
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.devtools_network_summary, filtered.size, formatBytesShort(totalBytes)),
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.secondaryText
            )
            Text(
                text = "${spanMs} ms",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.secondaryText
            )
        }
    }
}

@Composable
private fun NetworkEntryRow(
    entry: NetworkEntry,
    minStartMs: Long,
    spanMs: Long,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val statusColor = when {
        entry.errorText.isNotEmpty() || entry.statusCode >= 400 -> colors.colorError
        entry.statusCode in 300..399 -> colors.primary
        entry.statusCode in 200..299 -> if (colors.isLight) Color(0xFF047857) else Color(0xFF6EE7B7)
        else -> colors.secondaryText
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
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = statusLabel,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = statusColor,
                modifier = Modifier.width(34.dp)
            )
            Text(
                text = entry.method,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.secondaryText
            )
            Text(
                text = entry.displayName(),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (entry.fromCache) "(cache)" else if (entry.completed) "${entry.durationMs}ms" else "pending",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.secondaryText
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
                color = colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            // Mini waterfall timeline
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.divider.copy(alpha = 0.35f))
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (startFrac > 0f) Spacer(modifier = Modifier.weight(startFrac))
                    Box(
                        modifier = Modifier
                            .weight(durFrac)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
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
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    var subTab by remember { mutableIntStateOf(0) } // 0=Headers, 1=Payload, 2=Response, 3=Timing

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(30.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = colors.iconTint, modifier = Modifier.size(18.dp))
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
            FilterChipButton(
                label = stringResource(R.string.devtools_copy_curl),
                selected = false,
                onClick = { copyDevToolsText(context, entry.toCurl()) }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground.copy(alpha = 0.5f))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(
                0 to stringResource(R.string.devtools_net_headers),
                1 to stringResource(R.string.devtools_net_payload),
                2 to stringResource(R.string.devtools_net_response),
                3 to stringResource(R.string.devtools_net_timing)
            ).forEach { (idx, label) ->
                FilterChipButton(label = label, selected = subTab == idx, onClick = { subTab = idx })
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)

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
                        )
                    )
                    if (entry.responseHeaders.isNotEmpty()) {
                        HeaderSection(stringResource(R.string.devtools_net_res_headers), entry.responseHeaders)
                    }
                    if (entry.requestHeaders.isNotEmpty()) {
                        HeaderSection(stringResource(R.string.devtools_net_req_headers), entry.requestHeaders)
                    }
                }
                1 -> {
                    val body = entry.requestBody
                    if (body.isEmpty()) {
                        Text(stringResource(R.string.devtools_net_no_payload), fontSize = 12.sp, color = colors.secondaryText)
                    } else {
                        CopyableCodeCard(body) { copyDevToolsText(context, body) }
                    }
                }
                2 -> {
                    val pretty = entry.prettyResponseBody()
                    if (pretty.isEmpty()) {
                        Text(stringResource(R.string.devtools_net_no_response), fontSize = 12.sp, color = colors.secondaryText)
                    } else {
                        CopyableCodeCard(pretty) { copyDevToolsText(context, pretty) }
                    }
                }
                3 -> {
                    HeaderSection(
                        title = stringResource(R.string.devtools_net_timing),
                        rows = listOf(
                            HttpHeader("Waiting (TTFB)", "${entry.ttfbMs} ms"),
                            HttpHeader("Total Duration", "${entry.durationMs} ms"),
                            HttpHeader("Content Size", formatBytesShort(entry.contentLengthBytes()))
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderSection(title: String, rows: List<HttpHeader>) {
    val colors = LocalModaFoxColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.cardBackground)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        rows.forEach { h ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${h.name}:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.primary)
                Text(h.value, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface)
            }
        }
    }
}

@Composable
private fun CopyableCodeCard(text: String, onCopy: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.cardBackground)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = stringResource(R.string.action_copy),
                tint = colors.primary,
                modifier = Modifier.size(16.dp).clickable(onClick = onCopy)
            )
        }
        Text(
            text = text,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = colors.onSurface
        )
    }
}

private fun formatBytesShort(bytes: Long): String = when {
    bytes <= 0L -> "0 B"
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
}
