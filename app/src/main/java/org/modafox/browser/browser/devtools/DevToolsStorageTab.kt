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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import org.modafox.browser.ui.ModaFoxCheckbox
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun formatCookieExpiry(expirationSec: Double): String {
    if (expirationSec <= 0.0) return "Session"
    val ms = (expirationSec * 1000.0).toLong()
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
    }.getOrDefault("Session")
}

private fun formatDpr(dpr: Float): String =
    String.format(Locale.US, "%.2f", dpr).trimEnd('0').trimEnd('.')

@Composable
internal fun DevToolsStorageTab(
    state: DevToolsUiState,
    theme: DevToolsTheme,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var editKvTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var addKvOpen by remember { mutableStateOf(false) }
    var editCookieTarget by remember { mutableStateOf<CookieItem?>(null) }
    var addCookieOpen by remember { mutableStateOf(false) }
    var confirmClearSite by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(theme.cardSurface.copy(alpha = 0.65f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DevToolsFilterChip(
                label = "Cookies (${state.cookies.size})",
                selected = state.storageSubTab == StorageSubTab.COOKIES,
                theme = theme,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.COOKIES) }
            )
            DevToolsFilterChip(
                label = "localStorage (${state.localStorage.size})",
                selected = state.storageSubTab == StorageSubTab.LOCAL_STORAGE,
                theme = theme,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.LOCAL_STORAGE) }
            )
            DevToolsFilterChip(
                label = "sessionStorage (${state.sessionStorage.size})",
                selected = state.storageSubTab == StorageSubTab.SESSION_STORAGE,
                theme = theme,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.SESSION_STORAGE) }
            )
            DevToolsFilterChip(
                label = stringResource(R.string.devtools_storage_app),
                selected = state.storageSubTab == StorageSubTab.APP,
                theme = theme,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.APP) }
            )
            DevToolsFilterChip(
                label = stringResource(R.string.devtools_page_info),
                selected = state.storageSubTab == StorageSubTab.PAGE_INFO,
                theme = theme,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.PAGE_INFO) }
            )
        }

        if (state.storageSubTab != StorageSubTab.PAGE_INFO && state.storageSubTab != StorageSubTab.APP) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(theme.cardSurface.copy(alpha = 0.4f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DevToolsSearchField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = stringResource(R.string.devtools_filter_hint),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )

                IconButton(
                    onClick = {
                        if (state.storageSubTab == StorageSubTab.COOKIES) addCookieOpen = true
                        else addKvOpen = true
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.devtools_add_entry), tint = theme.accent, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = { DevToolsController.refreshActiveStorage() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = theme.colors.iconTint, modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        when (state.storageSubTab) {
                            StorageSubTab.COOKIES -> DevToolsController.clearDomainCookies()
                            StorageSubTab.LOCAL_STORAGE -> DevToolsController.storageOp("local", "clear")
                            StorageSubTab.SESSION_STORAGE -> DevToolsController.storageOp("session", "clear")
                            StorageSubTab.APP, StorageSubTab.PAGE_INFO -> {}
                        }
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.devtools_clear), tint = theme.colors.iconTint, modifier = Modifier.size(16.dp))
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = theme.colors.divider)

        when (state.storageSubTab) {
            StorageSubTab.COOKIES -> {
                val list = remember(state.cookies, search) {
                    val q = search.trim()
                    if (q.isEmpty()) state.cookies
                    else state.cookies.filter {
                        it.name.contains(q, ignoreCase = true) ||
                            it.value.contains(q, ignoreCase = true) ||
                            it.domain.contains(q, ignoreCase = true)
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (list.isEmpty()) {
                        item(key = "ck_empty", contentType = "empty") {
                            DevToolsEmptyState(
                                icon = Icons.Filled.Storage,
                                message = stringResource(R.string.devtools_cookies_empty),
                                theme = theme
                            )
                        }
                    } else {
                        items(
                            items = list,
                            key = { "${it.name}|${it.domain}|${it.path}|${it.storeId}|${it.firstPartyDomain}|${it.partitionKeyJson}" },
                            contentType = { "cookie_row" }
                        ) { ck ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editCookieTarget = ck }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(ck.name, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = theme.accent)
                                    if (ck.httpOnly) BadgeChip("HttpOnly", theme)
                                    if (ck.secure) BadgeChip("Secure", theme)
                                    if (ck.sameSite.isNotBlank() && ck.sameSite != "unspecified") {
                                        BadgeChip("SameSite=${ck.sameSite}", theme)
                                    }
                                }
                                Text(
                                    text = ck.value,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = theme.colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ck.domain}${ck.path} · ${formatCookieExpiry(ck.expirationDate)}",
                                    fontSize = 10.sp,
                                    color = theme.colors.secondaryText
                                )
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider.copy(alpha = 0.45f))
                        }
                    }
                }
            }

            StorageSubTab.LOCAL_STORAGE, StorageSubTab.SESSION_STORAGE -> {
                val kind = if (state.storageSubTab == StorageSubTab.SESSION_STORAGE) "session" else "local"
                val rawList = if (kind == "session") state.sessionStorage else state.localStorage
                val list = remember(rawList, search) {
                    val q = search.trim()
                    if (q.isEmpty()) rawList
                    else rawList.filter { it.key.contains(q, ignoreCase = true) || it.value.contains(q, ignoreCase = true) }
                }
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (list.isEmpty()) {
                        item(key = "st_empty", contentType = "empty") {
                            DevToolsEmptyState(
                                icon = Icons.Filled.Storage,
                                message = stringResource(R.string.devtools_storage_empty),
                                theme = theme
                            )
                        }
                    } else {
                        items(list, key = { it.key }, contentType = { "kv_row" }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editKvTarget = item.key to item.value }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.key, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = theme.accent)
                                    Text(
                                        text = item.value,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = theme.colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { DevToolsController.storageOp(kind, "del", item.key) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = theme.colors.secondaryText, modifier = Modifier.size(15.dp))
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = theme.colors.divider.copy(alpha = 0.45f))
                        }
                    }
                }
            }

            StorageSubTab.APP -> {
                val app = state.appSnapshot
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "app_actions") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DevToolsFilterChip(
                                label = stringResource(R.string.devtools_clear_site_data),
                                selected = false,
                                accentOverride = theme.colors.colorError,
                                theme = theme,
                                onClick = { confirmClearSite = true }
                            )
                            DevToolsFilterChip(
                                label = stringResource(R.string.refresh),
                                selected = false,
                                theme = theme,
                                onClick = { DevToolsController.refreshAppSnapshot() }
                            )
                        }
                    }
                    if (app == null) {
                        item(key = "app_loading") {
                            DevToolsEmptyState(
                                icon = Icons.Filled.Storage,
                                message = stringResource(R.string.devtools_dom_loading),
                                theme = theme
                            )
                        }
                    } else {
                        item(key = "app_sw") {
                            DevToolsCard(theme = theme) {
                                Text("Service Workers (${app.serviceWorkers.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                                if (app.serviceWorkers.isEmpty()) {
                                    Text(stringResource(R.string.devtools_storage_empty), fontSize = 11.sp, color = theme.colors.secondaryText)
                                } else {
                                    app.serviceWorkers.forEach { sw ->
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(sw.scope, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${sw.state} · ${sw.scriptUrl}", fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.colors.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                            IconButton(onClick = { DevToolsController.runAppOp("unregisterSw", sw.scope) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = theme.colors.colorError, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item(key = "app_caches") {
                            DevToolsCard(theme = theme) {
                                Text("Cache Storage (${app.caches.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                                if (app.caches.isEmpty()) {
                                    Text(stringResource(R.string.devtools_storage_empty), fontSize = 11.sp, color = theme.colors.secondaryText)
                                } else {
                                    app.caches.forEach { c ->
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("${c.name} (${c.count})", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            IconButton(onClick = { DevToolsController.runAppOp("deleteCache", c.name) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = theme.colors.colorError, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        item(key = "app_idb") {
                            DevToolsCard(theme = theme) {
                                Text("IndexedDB (${app.indexedDbs.size})", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                                if (app.indexedDbs.isEmpty()) {
                                    Text(stringResource(R.string.devtools_storage_empty), fontSize = 11.sp, color = theme.colors.secondaryText)
                                } else {
                                    app.indexedDbs.forEach { db ->
                                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("${db.name} (v${db.version})", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            IconButton(onClick = { DevToolsController.runAppOp("deleteIdb", db.name) }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = theme.colors.colorError, modifier = Modifier.size(15.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (app.manifestUrl.isNotEmpty()) {
                            item(key = "app_manifest") {
                                DevToolsCard(theme = theme) {
                                    Text("Manifest", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
                                    Text(app.manifestUrl, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = theme.accent, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (app.manifestJson.isNotEmpty()) {
                                        Text(
                                            text = app.manifestJson.take(2000),
                                            fontSize = 10.5.sp,
                                            fontFamily = FontFamily.Monospace,
                                            color = theme.colors.onSurface,
                                            modifier = Modifier.clickable { copyDevToolsText(context, app.manifestJson) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            StorageSubTab.PAGE_INFO -> {
                val info = state.pageInfo
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (info == null) {
                        item(key = "pi_loading") {
                            DevToolsEmptyState(
                                icon = Icons.Filled.Storage,
                                message = stringResource(R.string.devtools_dom_loading),
                                theme = theme
                            )
                        }
                    } else {
                        item(key = "pi_doc") {
                            PageInfoCard(
                                title = stringResource(R.string.devtools_info_document),
                                pairs = listOf(
                                    "URL" to info.url,
                                    "Origin" to info.origin,
                                    "Title" to info.title,
                                    "Charset" to info.charset,
                                    "Mode" to info.compatMode,
                                    "Viewport" to "${info.viewportWidth} × ${info.viewportHeight} (${formatDpr(info.dpr)}x DPR)",
                                    "Service Workers" to info.swCount.toString()
                                ),
                                theme = theme,
                                onCopy = { copyDevToolsText(context, it) }
                            )
                        }
                        info.timing?.let { t ->
                            item(key = "pi_perf") {
                                PageInfoCard(
                                    title = stringResource(R.string.devtools_info_timing),
                                    pairs = listOf(
                                        "Navigation" to t.type,
                                        "DNS Lookup" to "${t.dnsMs} ms",
                                        "TCP/TLS" to "${t.tcpMs} ms",
                                        "TTFB" to "${t.ttfbMs} ms",
                                        "DOMContentLoaded" to "${t.dclMs} ms",
                                        "Load Event" to "${t.loadMs} ms"
                                    ),
                                    theme = theme,
                                    onCopy = { copyDevToolsText(context, it) }
                                )
                            }
                        }
                        item(key = "pi_ua") {
                            PageInfoCard(
                                title = "User-Agent",
                                pairs = listOf("UA" to info.userAgent),
                                theme = theme,
                                onCopy = { copyDevToolsText(context, it) }
                            )
                        }
                    }
                }
            }
        }
    }

    val kvTarget = editKvTarget
    val activeStorageKind = if (state.storageSubTab == StorageSubTab.SESSION_STORAGE) "session" else "local"
    if (kvTarget != null) {
        StorageKvDialog(
            initialKey = kvTarget.first,
            initialVal = kvTarget.second,
            keyEditable = false,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { editKvTarget = null },
            onSave = { k, v ->
                editKvTarget = null
                DevToolsController.storageOp(activeStorageKind, "set", k, v)
            }
        )
    }
    if (addKvOpen) {
        StorageKvDialog(
            initialKey = "",
            initialVal = "",
            keyEditable = true,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { addKvOpen = false },
            onSave = { k, v ->
                addKvOpen = false
                if (k.isNotBlank()) DevToolsController.storageOp(activeStorageKind, "set", k, v)
            }
        )
    }

    val ckTarget = editCookieTarget
    if (ckTarget != null) {
        CookieEditDialog(
            initial = ckTarget,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { editCookieTarget = null },
            onSave = { name, value, path, secure, httpOnly ->
                editCookieTarget = null
                DevToolsController.saveCookie(name, value, path, secure, httpOnly, initial = ckTarget)
            }
        )
    }
    if (addCookieOpen) {
        CookieEditDialog(
            initial = null,
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { addCookieOpen = false },
            onSave = { name, value, path, secure, httpOnly ->
                addCookieOpen = false
                DevToolsController.saveCookie(name, value, path, secure, httpOnly)
            }
        )
    }

    if (confirmClearSite) {
        ModaFoxDialog(
            title = stringResource(R.string.devtools_clear_site_data),
            hideStatusBar = hideStatusBar,
            hideSystemNavigation = hideSystemNavigation,
            onDismiss = { confirmClearSite = false },
            footer = {
                ModaFoxDialogActionFooter(
                    onCancel = { confirmClearSite = false },
                    positiveLabel = stringResource(R.string.action_delete),
                    onPositive = {
                        confirmClearSite = false
                        DevToolsController.runAppOp("clearSiteData")
                    }
                )
            }
        ) {
            Text(
                text = stringResource(R.string.devtools_clear_site_data_body),
                fontSize = 13.sp,
                color = theme.colors.onSurface,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun BadgeChip(label: String, theme: DevToolsTheme) {
    Text(
        text = label,
        fontSize = 9.5.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        color = theme.accent,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(theme.accent.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun PageInfoCard(
    title: String,
    pairs: List<Pair<String, String>>,
    theme: DevToolsTheme,
    onCopy: (String) -> Unit
) {
    DevToolsCard(theme = theme) {
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = theme.colors.onSurface)
        pairs.forEach { (k, v) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onCopy(v) }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("$k:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.accent)
                Text(v, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = theme.colors.onSurface)
            }
        }
    }
}

@Composable
private fun StorageKvDialog(
    initialKey: String,
    initialVal: String,
    keyEditable: Boolean,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var key by remember { mutableStateOf(initialKey) }
    var value by remember { mutableStateOf(initialVal) }
    ModaFoxDialog(
        title = stringResource(R.string.devtools_edit_storage),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.action_save),
                positiveEnabled = key.isNotBlank(),
                onPositive = { onSave(key, value) }
            )
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModaFoxOutlinedTextField(
                value = key,
                onValueChange = { if (keyEditable) key = it },
                enabled = keyEditable,
                label = { Text(stringResource(R.string.devtools_storage_key)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            ModaFoxOutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.devtools_storage_value)) },
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun CookieEditDialog(
    initial: CookieItem?,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var value by remember { mutableStateOf(initial?.value.orEmpty()) }
    var path by remember { mutableStateOf(initial?.path ?: "/") }
    var secure by remember { mutableStateOf(initial?.secure ?: true) }
    var httpOnly by remember { mutableStateOf(initial?.httpOnly ?: false) }

    ModaFoxDialog(
        title = stringResource(R.string.devtools_edit_cookie),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.action_save),
                positiveEnabled = name.isNotBlank(),
                onPositive = { onSave(name.trim(), value, path, secure, httpOnly) }
            )
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ModaFoxOutlinedTextField(
                value = name,
                onValueChange = { if (initial == null) name = it },
                enabled = initial == null,
                label = { Text(stringResource(R.string.devtools_storage_key)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            ModaFoxOutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.devtools_storage_value)) },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            ModaFoxOutlinedTextField(
                value = path,
                onValueChange = { path = it },
                label = { Text("Path") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModaFoxCheckbox(checked = secure, onCheckedChange = { secure = it })
                Text("Secure", fontSize = 13.sp)
                ModaFoxCheckbox(checked = httpOnly, onCheckedChange = { httpOnly = it })
                Text("HttpOnly", fontSize = 13.sp)
            }
            if (initial != null) {
                val metaParts = buildList {
                    if (initial.domain.isNotBlank()) add(if (initial.hostOnly) "${initial.domain} (host-only)" else initial.domain)
                    if (initial.sameSite.isNotBlank() && initial.sameSite != "unspecified") add("SameSite=${initial.sameSite}")
                    add(formatCookieExpiry(initial.expirationDate))
                }
                Text(
                    text = metaParts.joinToString(" · "),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (initial.httpOnly || initial.secure) {
                    Text(
                        text = stringResource(R.string.devtools_cookie_protected_warning),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}
