package org.modafox.browser.browser.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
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
internal fun DevToolsStorageTab(
    state: DevToolsUiState,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var editKvTarget by remember { mutableStateOf<Pair<String, String>?>(null) }
    var addKvOpen by remember { mutableStateOf(false) }
    var editCookieTarget by remember { mutableStateOf<CookieItem?>(null) }
    var addCookieOpen by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.cardBackground.copy(alpha = 0.6f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChipButton(
                label = "Cookies (${state.cookies.size})",
                selected = state.storageSubTab == StorageSubTab.COOKIES,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.COOKIES) }
            )
            FilterChipButton(
                label = "localStorage (${state.localStorage.size})",
                selected = state.storageSubTab == StorageSubTab.LOCAL_STORAGE,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.LOCAL_STORAGE) }
            )
            FilterChipButton(
                label = "sessionStorage (${state.sessionStorage.size})",
                selected = state.storageSubTab == StorageSubTab.SESSION_STORAGE,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.SESSION_STORAGE) }
            )
            FilterChipButton(
                label = stringResource(R.string.devtools_page_info),
                selected = state.storageSubTab == StorageSubTab.PAGE_INFO,
                onClick = { DevToolsController.setStorageSubTab(StorageSubTab.PAGE_INFO) }
            )
        }

        if (state.storageSubTab != StorageSubTab.PAGE_INFO) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.cardBackground.copy(alpha = 0.35f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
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
                    if (search.isEmpty()) {
                        Text(stringResource(R.string.devtools_filter_hint), fontSize = 11.sp, color = colors.secondaryText)
                    }
                    BasicTextField(
                        value = search,
                        onValueChange = { search = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.onSurface, fontSize = 11.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(colors.primary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                IconButton(
                    onClick = {
                        if (state.storageSubTab == StorageSubTab.COOKIES) addCookieOpen = true
                        else addKvOpen = true
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.devtools_add_entry), tint = colors.primary, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = { DevToolsController.refreshActiveStorage() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.refresh), tint = colors.iconTint, modifier = Modifier.size(16.dp))
                }
                IconButton(
                    onClick = {
                        when (state.storageSubTab) {
                            StorageSubTab.COOKIES -> DevToolsController.clearDomainCookies()
                            StorageSubTab.LOCAL_STORAGE -> DevToolsController.storageOp("local", "clear")
                            StorageSubTab.SESSION_STORAGE -> DevToolsController.storageOp("session", "clear")
                            else -> {}
                        }
                    },
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.devtools_clear), tint = colors.iconTint, modifier = Modifier.size(16.dp))
                }
            }
        }

        HorizontalDivider(thickness = 0.6.dp, color = colors.divider)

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
                        item(key = "ck_empty") {
                            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.devtools_cookies_empty), fontSize = 12.sp, color = colors.secondaryText)
                            }
                        }
                    } else {
                        items(list, key = { "${it.name}|${it.domain}|${it.path}" }) { ck ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editCookieTarget = ck }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(ck.name, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = colors.primary)
                                    if (ck.httpOnly) BadgeChip("HttpOnly")
                                    if (ck.secure) BadgeChip("Secure")
                                }
                                Text(
                                    text = ck.value,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${ck.domain}${ck.path}",
                                    fontSize = 10.sp,
                                    color = colors.secondaryText
                                )
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = colors.divider.copy(alpha = 0.45f))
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
                        item(key = "st_empty") {
                            Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                Text(stringResource(R.string.devtools_storage_empty), fontSize = 12.sp, color = colors.secondaryText)
                            }
                        }
                    } else {
                        items(list, key = { it.key }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { editKvTarget = item.key to item.value }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.key, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = colors.primary)
                                    Text(
                                        text = item.value,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        color = colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { DevToolsController.storageOp(kind, "del", item.key) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete), tint = colors.secondaryText, modifier = Modifier.size(15.dp))
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = colors.divider.copy(alpha = 0.45f))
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
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (info == null) {
                        item(key = "pi_loading") {
                            Text(stringResource(R.string.devtools_dom_loading), fontSize = 12.sp, color = colors.secondaryText)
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
                                    "Viewport" to "${info.viewportWidth} × ${info.viewportHeight} (${info.dpr}x DPR)",
                                    "Service Workers" to info.swCount.toString()
                                ),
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
                                    onCopy = { copyDevToolsText(context, it) }
                                )
                            }
                        }
                        item(key = "pi_ua") {
                            PageInfoCard(
                                title = "User-Agent",
                                pairs = listOf("UA" to info.userAgent),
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
            onDismiss = { editCookieTarget = null },
            onSave = { name, value, path, secure, httpOnly ->
                editCookieTarget = null
                DevToolsController.saveCookie(name, value, path, secure, httpOnly)
            }
        )
    }
    if (addCookieOpen) {
        CookieEditDialog(
            initial = null,
            onDismiss = { addCookieOpen = false },
            onSave = { name, value, path, secure, httpOnly ->
                addCookieOpen = false
                DevToolsController.saveCookie(name, value, path, secure, httpOnly)
            }
        )
    }
}

@Composable
private fun BadgeChip(label: String) {
    val colors = LocalModaFoxColors.current
    Text(
        text = label,
        fontSize = 9.sp,
        fontFamily = FontFamily.Monospace,
        color = colors.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(colors.primary.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    )
}

@Composable
private fun PageInfoCard(
    title: String,
    pairs: List<Pair<String, String>>,
    onCopy: (String) -> Unit
) {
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
        pairs.forEach { (k, v) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCopy(v) },
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("$k:", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.primary)
                Text(v, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = colors.onSurface)
            }
        }
    }
}

@Composable
private fun StorageKvDialog(
    initialKey: String,
    initialVal: String,
    keyEditable: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var key by remember { mutableStateOf(initialKey) }
    var value by remember { mutableStateOf(initialVal) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.devtools_edit_storage)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = key,
                    onValueChange = { if (keyEditable) key = it },
                    enabled = keyEditable,
                    label = { Text(stringResource(R.string.devtools_storage_key)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.devtools_storage_value)) },
                    maxLines = 5
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(key, value) }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun CookieEditDialog(
    initial: CookieItem?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Boolean, Boolean) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name.orEmpty()) }
    var value by remember { mutableStateOf(initial?.value.orEmpty()) }
    var path by remember { mutableStateOf(initial?.path ?: "/") }
    var secure by remember { mutableStateOf(initial?.secure ?: true) }
    var httpOnly by remember { mutableStateOf(initial?.httpOnly ?: false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.devtools_edit_cookie)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (initial == null) name = it },
                    enabled = initial == null,
                    label = { Text(stringResource(R.string.devtools_storage_key)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text(stringResource(R.string.devtools_storage_value)) },
                    maxLines = 3
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    label = { Text("Path") },
                    singleLine = true
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = secure, onCheckedChange = { secure = it })
                    Text("Secure", fontSize = 13.sp)
                    Checkbox(checked = httpOnly, onCheckedChange = { httpOnly = it })
                    Text("HttpOnly", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onSave(name.trim(), value, path, secure, httpOnly) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}
