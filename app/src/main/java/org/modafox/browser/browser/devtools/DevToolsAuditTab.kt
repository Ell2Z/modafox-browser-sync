package org.modafox.browser.browser.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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

private val WidthPresets = listOf(0 to "Auto", 360 to "360px", 390 to "390px", 412 to "412px", 768 to "768px", 1024 to "1024px")

private val SecurityHeaders = listOf(
    "content-security-policy",
    "strict-transport-security",
    "x-frame-options",
    "x-content-type-options",
    "referrer-policy",
    "permissions-policy",
    "cross-origin-opener-policy"
)

@Composable
internal fun DevToolsAuditTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_audit_vitals),
                    selected = state.auditSubTab == AuditSubTab.VITALS,
                    theme = theme,
                    onClick = { DevToolsController.setAuditSubTab(AuditSubTab.VITALS) }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_audit_security),
                    selected = state.auditSubTab == AuditSubTab.SECURITY,
                    theme = theme,
                    onClick = { DevToolsController.setAuditSubTab(AuditSubTab.SECURITY) }
                )
                DevToolsFilterChip(
                    label = stringResource(R.string.devtools_audit_emulate),
                    selected = state.auditSubTab == AuditSubTab.EMULATE,
                    theme = theme,
                    onClick = { DevToolsController.setAuditSubTab(AuditSubTab.EMULATE) }
                )
            }
            if (state.auditSubTab != AuditSubTab.EMULATE) {
                IconButton(
                    onClick = { DevToolsController.refreshAudit() },
                    modifier = Modifier.size(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.refresh),
                        tint = theme.colors.iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        when (state.auditSubTab) {
            AuditSubTab.VITALS -> VitalsPanel(state.auditSnapshot, theme, Modifier.weight(1f))
            AuditSubTab.SECURITY -> SecurityPanel(
                snap = state.auditSnapshot,
                networkEntries = state.networkEntries,
                pageUrl = state.pageUrl,
                theme = theme,
                onCopy = { copyDevToolsText(context, it) },
                modifier = Modifier.weight(1f)
            )
            AuditSubTab.EMULATE -> EmulatePanel(state.emulation, theme, Modifier.weight(1f))
        }
    }
}

@Composable
private fun VitalsPanel(
    snap: AuditSnapshot?,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    if (snap == null) {
        DevToolsEmptyState(
            icon = Icons.Filled.Speed,
            message = stringResource(R.string.devtools_dom_loading),
            theme = theme,
            modifier = modifier
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "vitals_grid") {
            DevToolsCard(theme = theme) {
                Text("Web Vitals", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VitalMetricChip(
                        label = "FCP",
                        value = if (snap.fcpMs >= 0) "${snap.fcpMs} ms" else "–",
                        good = snap.fcpMs in 0..1800,
                        theme = theme,
                        modifier = Modifier.weight(1f)
                    )
                    VitalMetricChip(
                        label = "LCP",
                        value = if (snap.lcpMs >= 0) "${snap.lcpMs} ms" else "–",
                        good = snap.lcpMs in 0..2500,
                        theme = theme,
                        modifier = Modifier.weight(1f)
                    )
                    VitalMetricChip(
                        label = "CLS",
                        value = "%.3f".format(snap.cls),
                        good = snap.cls <= 0.1f,
                        theme = theme,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VitalMetricChip(
                        label = "DOM",
                        value = snap.domNodes.toString(),
                        good = snap.domNodes <= 1500,
                        theme = theme,
                        modifier = Modifier.weight(1f)
                    )
                    VitalMetricChip(
                        label = "Long tasks",
                        value = snap.longTasks.toString(),
                        good = snap.longTasks == 0,
                        theme = theme,
                        modifier = Modifier.weight(1f)
                    )
                    VitalMetricChip(
                        label = "<h1>",
                        value = snap.h1Count.toString(),
                        good = snap.h1Count == 1,
                        theme = theme,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        item(key = "audit_checks") {
            DevToolsCard(theme = theme) {
                Text(stringResource(R.string.devtools_audit_page_checks), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                AuditCheckRow("HTTPS", snap.isHttps, if (snap.isHttps) "Secure" else "HTTP", theme)
                AuditCheckRow("Mixed content", snap.mixedContent == 0, "${snap.mixedContent}", theme)
                AuditCheckRow("Broken images", snap.brokenImgs == 0, "${snap.brokenImgs}", theme)
                AuditCheckRow("Images missing alt", snap.missingAlt == 0, "${snap.missingAlt}", theme)
                AuditCheckRow("Unlabeled inputs", snap.unlabeledInputs == 0, "${snap.unlabeledInputs}", theme)
                AuditCheckRow("<title>", snap.hasTitle, if (snap.hasTitle) "OK" else "Missing", theme)
                AuditCheckRow("Meta description", snap.hasDesc, if (snap.hasDesc) "OK" else "Missing", theme)
                AuditCheckRow("Viewport meta", snap.hasViewport, if (snap.hasViewport) "OK" else "Missing", theme)
                AuditCheckRow("html[lang]", snap.hasLang, if (snap.hasLang) "OK" else "Missing", theme)
            }
        }
    }
}

@Composable
private fun VitalMetricChip(
    label: String,
    value: String,
    good: Boolean,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    val accent = if (good) theme.success else theme.warning
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(accent.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(label, fontSize = 10.sp, color = theme.colors.secondaryText)
        Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = accent)
    }
}

@Composable
private fun AuditCheckRow(label: String, ok: Boolean, detail: String, theme: DevToolsTheme) {
    val tint = if (ok) theme.success else theme.warning
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = if (ok) Icons.Filled.CheckCircle else Icons.Filled.Warning,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp)
        )
        Text(label, fontSize = 11.sp, color = theme.colors.onSurface, modifier = Modifier.weight(1f))
        Text(detail, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = tint)
    }
}

@Composable
private fun SecurityPanel(
    snap: AuditSnapshot?,
    networkEntries: List<NetworkEntry>,
    pageUrl: String,
    theme: DevToolsTheme,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val docEntry = remember(networkEntries, pageUrl) {
        val basePageUrl = pageUrl.substringBefore('#')
        networkEntries.lastOrNull { it.resourceType == "document" && it.url.substringBefore('#') == basePageUrl }
            ?: networkEntries.lastOrNull { it.resourceType == "document" }
    }
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "sec_headers") {
            DevToolsCard(theme = theme) {
                Text(stringResource(R.string.devtools_audit_security_headers), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                if (docEntry == null) {
                    Text(
                        text = stringResource(R.string.devtools_reload_to_record),
                        fontSize = 11.sp,
                        color = theme.colors.secondaryText
                    )
                } else {
                    SecurityHeaders.forEach { headerName ->
                        val found = docEntry.responseHeaders.firstOrNull { it.name.equals(headerName, ignoreCase = true) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(enabled = found != null) { found?.let { onCopy("${it.name}: ${it.value}") } }
                                .padding(vertical = 2.dp)
                        ) {
                            AuditCheckRow(headerName, found != null, if (found != null) "Present" else "Missing", theme)
                            if (found != null) {
                                Text(
                                    text = found.value,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = theme.colors.secondaryText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = 20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        if (snap != null && snap.metas.isNotEmpty()) {
            item(key = "sec_metas") {
                DevToolsCard(theme = theme) {
                    Text(stringResource(R.string.devtools_audit_meta_og, snap.metas.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                    snap.metas.forEach { m ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onCopy(m.value) }
                                .padding(vertical = 1.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("${m.key}:", fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                            Text(m.value, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (snap != null && snap.jsonLd.isNotEmpty()) {
            item(key = "sec_jsonld") {
                DevToolsCard(theme = theme) {
                    Text("JSON-LD (${snap.jsonLd.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                    snap.jsonLd.forEach { raw ->
                        Text(
                            text = raw.take(1500),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = theme.colors.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(6.dp))
                                .background(theme.inputSurface)
                                .clickable { onCopy(raw) }
                                .padding(6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmulatePanel(
    emulation: EmulationState,
    theme: DevToolsTheme,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "emu_width") {
            DevToolsCard(theme = theme) {
                Text(stringResource(R.string.devtools_emulate_viewport_width), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    WidthPresets.forEach { (px, label) ->
                        DevToolsFilterChip(
                            label = label,
                            selected = emulation.maxWidthPx == px,
                            theme = theme,
                            onClick = { DevToolsController.updateEmulation { it.copy(maxWidthPx = px) } }
                        )
                    }
                }
            }
        }
        item(key = "emu_scheme") {
            DevToolsCard(theme = theme) {
                Text("prefers-color-scheme", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "" to stringResource(R.string.reader_theme_auto),
                        "light" to stringResource(R.string.reader_theme_light),
                        "dark" to stringResource(R.string.reader_theme_dark)
                    ).forEach { (valKey, label) ->
                        DevToolsFilterChip(
                            label = label,
                            selected = emulation.colorScheme == valKey,
                            theme = theme,
                            onClick = { DevToolsController.updateEmulation { it.copy(colorScheme = valKey) } }
                        )
                    }
                }
            }
        }
        item(key = "emu_media") {
            DevToolsCard(theme = theme) {
                Text(stringResource(R.string.devtools_emulate_media_features), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DevToolsFilterChip(
                        label = stringResource(R.string.devtools_emulate_reduced_motion),
                        selected = emulation.reducedMotion,
                        theme = theme,
                        onClick = { DevToolsController.updateEmulation { it.copy(reducedMotion = !it.reducedMotion) } }
                    )
                    DevToolsFilterChip(
                        label = stringResource(R.string.devtools_emulate_print_media),
                        selected = emulation.printMedia,
                        theme = theme,
                        onClick = { DevToolsController.updateEmulation { it.copy(printMedia = !it.printMedia) } }
                    )
                    DevToolsFilterChip(
                        label = stringResource(R.string.devtools_reset),
                        selected = false,
                        theme = theme,
                        onClick = { DevToolsController.updateEmulation { EmulationState() } }
                    )
                }
            }
        }
    }
}
