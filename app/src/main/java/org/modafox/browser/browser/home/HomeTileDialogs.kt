package org.modafox.browser.browser.home

import android.content.ClipboardManager
import android.graphics.Bitmap
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.ui.ModaFoxDialog
import org.modafox.browser.ui.ModaFoxDialogActionFooter
import org.modafox.browser.ui.ModaFoxOutlinedTextField
import org.modafox.browser.ui.listscreen.ListMenuItem
import org.modafox.browser.ui.listscreen.PopupShape
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.LocalModaFoxColors

internal class HomeMenuEntry(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
internal fun HomeTileMenu(entries: List<HomeMenuEntry>, onDismiss: () -> Unit) {
    val colors = LocalModaFoxColors.current
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        shape = PopupShape,
        containerColor = colors.popupBackground,
        border = BorderStroke(1.dp, colors.popupStroke)
    ) {
        entries.forEach { entry ->
            ListMenuItem(entry.icon, entry.label, checked = false) {
                onDismiss()
                entry.onClick()
            }
        }
    }
}

internal class HomeEditRequest(val site: HomeSiteTile?, val url: String = "", val title: String = "")

@Composable
internal fun HomeSiteEditDialog(
    activity: MainActivity,
    request: HomeEditRequest,
    iconVersion: Int,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (url: String, title: String, customIcon: Bitmap?, resetIcon: Boolean) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalModaFoxColors.current
    val urlFocusRequester = remember { FocusRequester() }

    val site = request.site
    val isEdit = site != null
    var address by remember(request) { mutableStateOf(site?.url ?: request.url) }
    var name by remember(request) { mutableStateOf(site?.title ?: request.title) }
    var nameManuallyEdited by remember(request) { mutableStateOf(isEdit || request.title.isNotBlank()) }
    var pickedIcon by remember(request) { mutableStateOf<Bitmap?>(null) }
    var resetIcon by remember(request) { mutableStateOf(false) }

    var suggestions by remember(request) { mutableStateOf<List<PopularShortcutSite>>(emptyList()) }
    var liveIcon by remember(request) { mutableStateOf<Bitmap?>(null) }
    var isFetching by remember(request) { mutableStateOf(false) }
    var debouncedUrl by remember(request) { mutableStateOf<String?>(null) }

    val normalized = normalizeCustomHomepageUrl(address)
    val displayHost = remember(normalized) {
        normalized?.let { PopularSitesProvider.normalizeHost(it) }.orEmpty()
    }
    val showError = address.isNotBlank() && normalized == null && suggestions.isEmpty()
    val hasCustom = pickedIcon != null || (site?.customIcon == true && !resetIcon)

    DisposableEffect(Unit) {
        onDispose { activity.pendingShortcutIconCallback = null }
    }

    LaunchedEffect(request) {
        if (!isEdit && address.isEmpty()) {
            delay(120L)
            try {
                urlFocusRequester.requestFocus()
            } catch (_: IllegalStateException) {
            }
        }
    }

    LaunchedEffect(address) {
        val trimmed = address.trim()
        if (trimmed.length < 2) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(100L)
        suggestions = PopularSitesProvider.search(context, trimmed, limit = 4)
    }

    LaunchedEffect(normalized) {
        if (normalized == null) {
            debouncedUrl = null
            liveIcon = null
            isFetching = false
            if (!nameManuallyEdited) name = ""
            return@LaunchedEffect
        }
        val cachedIcon = HomeTileIconFetcher.cached(normalized)
        if (cachedIcon != null) liveIcon = cachedIcon

        val popular = PopularSitesProvider.findByUrl(context, normalized)
        if (popular != null && !nameManuallyEdited) {
            name = popular.title
        }

        delay(360L)
        debouncedUrl = normalized
        val needTitle = !nameManuallyEdited && popular == null
        isFetching = true
        val (fetchedIcon, fetchedTitle) = HomeTileIconFetcher.loadPreview(
            context = context,
            pageUrl = normalized,
            needTitle = needTitle
        )
        if (fetchedIcon != null) liveIcon = fetchedIcon
        if (needTitle) {
            name = fetchedTitle?.takeIf { it.isNotBlank() } ?: defaultTitleFromHost(displayHost)
        }
        isFetching = false
    }

    val fallbackFavicon = debouncedUrl?.let { rememberModaFoxFavicon(pageUrl = it) }
    val resolvedPreviewIcon = liveIcon ?: fallbackFavicon

    fun submit() {
        normalized?.let { url ->
            val finalTitle = name.trim().ifBlank { defaultTitleFromHost(displayHost) }
            onDismiss()
            onSave(url, finalTitle, pickedIcon, resetIcon && pickedIcon == null)
        }
    }

    fun pasteFromClipboard() {
        val clip = context.getSystemService(ClipboardManager::class.java)
            ?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            ?.trim()
        if (!clip.isNullOrEmpty()) {
            address = clip
        }
    }

    ModaFoxDialog(
        title = stringResource(if (isEdit) R.string.home_tile_edit_title else R.string.home_tile_add_title),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = onDismiss,
                positiveLabel = stringResource(if (isEdit) R.string.action_save else R.string.action_add),
                onPositive = ::submit,
                positiveEnabled = normalized != null
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.surfaceVariant)
                        .clickable {
                            activity.pendingShortcutIconCallback = { picked ->
                                if (picked != null) {
                                    pickedIcon = picked
                                    resetIcon = false
                                }
                            }
                            activity.shortcutIconPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val picked = pickedIcon
                    when {
                        picked != null -> Image(
                            bitmap = picked.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier.fillMaxSize()
                        )
                        site != null && normalized == site.url && !resetIcon && site.customIcon -> HomeTileVisual(
                            tile = site.copy(title = name, customIcon = true),
                            size = 64.dp,
                            corner = 18.dp,
                            background = colors.surfaceVariant,
                            iconVersion = iconVersion
                        )
                        resolvedPreviewIcon != null -> Image(
                            bitmap = resolvedPreviewIcon.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(9.dp))
                        )
                        isFetching -> CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        name.isNotBlank() || displayHost.isNotBlank() -> Text(
                            text = (name.trim().ifBlank { displayHost }).take(1).uppercase(),
                            color = colors.primary,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        else -> Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = null,
                            tint = colors.iconTint,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(2.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(colors.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.create_shortcut_change_icon),
                            tint = colors.onPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f).padding(start = 16.dp)) {
                    ModaFoxOutlinedTextField(
                        value = name,
                        onValueChange = {
                            name = it
                            nameManuallyEdited = it.isNotBlank()
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.home_tile_name_hint)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
                    )
                }
            }

            ModaFoxOutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .focusRequester(urlFocusRequester),
                label = { Text(stringResource(R.string.home_tile_url_hint)) },
                singleLine = true,
                isError = showError,
                trailingIcon = {
                    if (address.isEmpty()) {
                        IconButton(onClick = ::pasteFromClipboard) {
                            Icon(
                                imageVector = Icons.Filled.ContentPaste,
                                contentDescription = stringResource(R.string.address_bar_paste),
                                tint = colors.secondaryText,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    } else {
                        IconButton(onClick = {
                            address = ""
                            if (!nameManuallyEdited) name = ""
                        }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_clear_search),
                                tint = colors.secondaryText,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next
                )
            )

            if (showError) {
                Text(
                    text = stringResource(R.string.home_tile_url_invalid),
                    color = colors.colorError,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp)
                )
            }

            AnimatedVisibility(visible = isFetching) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                ) {
                    CircularProgressIndicator(
                        color = colors.primary,
                        strokeWidth = 1.8.dp,
                        modifier = Modifier.size(12.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.home_tile_fetching),
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            AnimatedVisibility(visible = suggestions.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    items(suggestions, key = { it.host }) { suggestion ->
                        SiteSuggestionChip(
                            site = suggestion,
                            onClick = {
                                address = suggestion.url
                                if (!nameManuallyEdited) name = suggestion.title
                                suggestions = emptyList()
                            }
                        )
                    }
                }
            }

            if (hasCustom) {
                TextButton(
                    onClick = {
                        pickedIcon = null
                        resetIcon = true
                    },
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_tile_reset_icon),
                        color = colors.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun SiteSuggestionChip(
    site: PopularShortcutSite,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val favicon = rememberModaFoxFavicon(pageUrl = site.url)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceVariant
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
        ) {
            if (favicon != null) {
                Image(
                    bitmap = favicon.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .size(16.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(site.accent.copy(alpha = 0.2f))
                ) {
                    Text(
                        text = site.title.take(1).uppercase(),
                        color = site.accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = site.title,
                color = colors.onSurface,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = site.host,
                color = colors.secondaryText,
                fontSize = 11.5.sp,
                maxLines = 1
            )
        }
    }
}

private fun defaultTitleFromHost(host: String): String {
    val bare = host.removePrefix("www.").substringBefore('.')
    if (bare.isBlank()) return host
    return bare.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
}

@Composable
internal fun HomeFolderDialog(
    folder: HomeFolderTile,
    iconVersion: Int,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onOpen: (HomeSiteTile) -> Unit,
    onReorder: (List<HomeSiteTile>) -> Unit,
    onRename: () -> Unit,
    siteMenu: (HomeSiteTile) -> List<HomeMenuEntry>
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = folder.name.ifBlank { stringResource(R.string.home_folder_default_name) },
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        titleAlign = androidx.compose.ui.text.style.TextAlign.Center,
        footer = {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp)) {
                TextButton(onClick = onRename) {
                    Text(stringResource(R.string.home_folder_rename), color = colors.primary, fontWeight = FontWeight.Medium)
                }
                Box(Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close), color = colors.primary, fontWeight = FontWeight.Medium)
                }
            }
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            val columns = (maxWidth / 84.dp).toInt().coerceIn(3, 5)
            HomeTileGrid(
                tiles = folder.sites,
                columns = columns,
                iconVersion = iconVersion,
                allowMerge = false,
                showAdd = false,
                onOpen = { tile -> (tile as? HomeSiteTile)?.let(onOpen) },
                onDrop = { order, _, _ -> onReorder(order.filterIsInstance<HomeSiteTile>()) },
                onAdd = {},
                menu = { tile, dismiss ->
                    (tile as? HomeSiteTile)?.let { HomeTileMenu(siteMenu(it), dismiss) }
                }
            )
        }
    }
}

@Composable
internal fun HomeFolderNameDialog(
    initialName: String,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    ModaFoxDialog(
        title = stringResource(R.string.home_folder_rename),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss,
        footer = {
            ModaFoxDialogActionFooter(
                onCancel = onDismiss,
                positiveLabel = stringResource(R.string.action_save),
                onPositive = {
                    onDismiss()
                    onSave(name.trim())
                },
                positiveEnabled = name.isNotBlank()
            )
        }
    ) {
        ModaFoxOutlinedTextField(
            value = name,
            onValueChange = { name = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            label = { Text(stringResource(R.string.home_folder_name_hint)) },
            singleLine = true
        )
    }
}

@Composable
internal fun HomeMoveToFolderDialog(
    folders: List<HomeFolderTile>,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onPick: (folderId: String?) -> Unit
) {
    val colors = LocalModaFoxColors.current
    ModaFoxDialog(
        title = stringResource(R.string.home_tile_move_to_folder),
        hideStatusBar = hideStatusBar,
        hideSystemNavigation = hideSystemNavigation,
        onDismiss = onDismiss
    ) {
        folders.forEach { folder ->
            HomeFolderRow(Icons.Filled.Folder, folder.name.ifBlank { stringResource(R.string.home_folder_default_name) }) {
                onDismiss()
                onPick(folder.id)
            }
        }
        HomeFolderRow(Icons.Filled.CreateNewFolder, stringResource(R.string.home_folder_new), colors.primary) {
            onDismiss()
            onPick(null)
        }
    }
}

@Composable
private fun HomeFolderRow(
    icon: ImageVector,
    label: String,
    textColor: androidx.compose.ui.graphics.Color = LocalModaFoxColors.current.onSurface,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            color = textColor,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 16.dp)
        )
    }
}
