package org.modafox.browser.browser.menu

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.extensions.ModaFoxExtensions
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.LocalModaFoxColors

private val OuterCorner = 24.dp
private val InnerCorner = 4.dp
private val GroupShape = RoundedCornerShape(OuterCorner)
private val ItemInnerShape = RoundedCornerShape(InnerCorner)

private val QuickTabItems = setOf(
    CustomizableMenuItem.NEW_TAB,
    CustomizableMenuItem.NEW_INCOGNITO_TAB,
    CustomizableMenuItem.NEW_PROFILE_TAB
)

private val LibraryItems = setOf(
    CustomizableMenuItem.HISTORY,
    CustomizableMenuItem.BOOKMARKS,
    CustomizableMenuItem.DOWNLOADS
)

private val PrimaryToolOrder = listOf(
    CustomizableMenuItem.BOOKMARK_PAGE,
    CustomizableMenuItem.FIND_IN_PAGE,
    CustomizableMenuItem.DESKTOP_MODE,
    CustomizableMenuItem.TRANSLATE,
    CustomizableMenuItem.EXTENSIONS
)

private val SecondaryMoreOrder = listOf(
    CustomizableMenuItem.MEDIA_CAPTURE,
    CustomizableMenuItem.READER_MODE,
    CustomizableMenuItem.CREATE_FAVORITE,
    CustomizableMenuItem.CREATE_SHORTCUT,
    CustomizableMenuItem.OPEN_IN_APP,
    CustomizableMenuItem.COOKIES_CONTROL,
    CustomizableMenuItem.MUTE_TAB,
    CustomizableMenuItem.QR_CODE,
    CustomizableMenuItem.SHARE
)

private val MappedMenuItems = QuickTabItems + LibraryItems + PrimaryToolOrder + SecondaryMoreOrder

/**
 * ModaFox Material 3 Expressive 3-dot bottom sheet menu layout,
 * preserving every ModaFox browser option, toggle, extension panel, long-press shortcut,
 * and user menu customization (hidden items & nav slots).
 */
@Composable
internal fun ModaFoxSheetMenuLayout(
    snapshot: BrowserMenuSnapshot,
    actions: BrowserMenuActions,
    entriesByItem: Map<CustomizableMenuItem, MenuEntryUi>,
    extensionsExpanded: Boolean,
    extensionsPanel: @Composable () -> Unit,
    preview: Boolean,
    modifier: Modifier = Modifier
) {
    val rowHeight = 54.dp
    val groupGap = 12.dp
    var moreExpanded by remember { mutableStateOf(false) }

    val grouped = remember(entriesByItem) {
        val quickTabs = listOf(
            CustomizableMenuItem.NEW_TAB,
            CustomizableMenuItem.NEW_INCOGNITO_TAB,
            CustomizableMenuItem.NEW_PROFILE_TAB
        ).mapNotNull { entriesByItem[it] }
        val library = listOf(
            CustomizableMenuItem.HISTORY,
            CustomizableMenuItem.BOOKMARKS,
            CustomizableMenuItem.DOWNLOADS
        ).mapNotNull { entriesByItem[it] }
        val primary = PrimaryToolOrder.mapNotNull { entriesByItem[it] }
        val secondary = SecondaryMoreOrder.mapNotNull { entriesByItem[it] }
        val extra = entriesByItem.entries
            .filter { it.key !in MappedMenuItems }
            .map { it.value }
        Triple(quickTabs, library, primary to (secondary + extra))
    }
    val quickTabEntries = grouped.first
    val libraryEntries = grouped.second
    val primaryToolEntries = grouped.third.first
    val allMoreEntries = grouped.third.second

    val extensionCount = if (preview) 2 else ModaFoxExtensions.extensions.size
    val extensionsDesc = if (extensionCount > 0) {
        stringResource(R.string.menu_extensions_count, extensionCount)
    } else {
        stringResource(R.string.menu_extensions_none)
    }

    val showNavBar = snapshot.showNavRow && snapshot.layout.showNavBar

    Column(
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(groupGap)
    ) {
        // 1. Compact webpage header (favicon, title, host, site info)
        if (snapshot.isWebPage) {
            MenuSheetPageHeaderCard(snapshot = snapshot, preview = preview, onSiteInfo = actions.onSiteInfo)
        }

        // 2. Navigation bar at top when address bar is at top (for top toolbar)
        if (showNavBar && !snapshot.isBottomToolbar) {
            MenuSheetNavigation(snapshot = snapshot, actions = actions)
        }

        // 3. Quick Tabs segmented row (New tab | Incognito | Profiles)
        if (quickTabEntries.isNotEmpty()) {
            MenuSheetSegmentedRow(entries = quickTabEntries)
        }

        // 4. Primary Tools & Page Actions grouped container 
        if (primaryToolEntries.isNotEmpty() || allMoreEntries.isNotEmpty()) {
            MenuSheetGroup {
                primaryToolEntries.forEach { entry ->
                    val isExtensions = entry.item == CustomizableMenuItem.EXTENSIONS
                    MenuSheetRow(
                        entry = entry,
                        height = rowHeight,
                        description = menuRowDescription(entry.item, snapshot, extensionsDesc)
                    )
                    if (isExtensions) {
                        MenuSheetInlineExpandContainer(visible = extensionsExpanded) {
                            extensionsPanel()
                        }
                    }
                }

                // Expandable "More" submenu 
                if (allMoreEntries.isNotEmpty()) {
                    MenuSheetMoreToggleRow(
                        expanded = moreExpanded,
                        height = rowHeight,
                        onClick = { moreExpanded = !moreExpanded }
                    )
                    AnimatedVisibility(
                        visible = moreExpanded,
                        enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            allMoreEntries.forEach { entry ->
                                MenuSheetRow(
                                    entry = entry,
                                    height = rowHeight,
                                    description = menuRowDescription(entry.item, snapshot, extensionsDesc)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Library segmented row (History | Bookmarks | Downloads)
        if (libraryEntries.isNotEmpty()) {
            MenuSheetSegmentedRow(entries = libraryEntries)
        }

        // 6. DevTools (when enabled in Settings) + Settings
        MenuSheetGroup {
            if (snapshot.isDevToolsEnabled) {
                MenuSheetRow(
                    entry = MenuEntryUi(
                        item = null,
                        icon = Icons.Filled.Code,
                        label = stringResource(R.string.devtools_title),
                        onClick = actions.onDevTools
                    ),
                    height = rowHeight
                )
            }
            MenuSheetRow(
                entry = MenuEntryUi(
                    item = null,
                    icon = Icons.Filled.Settings,
                    label = stringResource(R.string.settings),
                    onClick = actions.onSettings
                ),
                height = rowHeight
            )
        }

        // 7. Bottom Navigation bar for thumb-friendly bottom-toolbar users (for top toolbar)
        if (showNavBar && snapshot.isBottomToolbar) {
            HorizontalDivider(
                color = LocalModaFoxColors.current.divider.copy(alpha = 0.6f),
                modifier = Modifier.padding(top = 2.dp)
            )
            MenuSheetNavigation(snapshot = snapshot, actions = actions)
        }
    }
}

@Composable
private fun menuRowDescription(
    item: CustomizableMenuItem?,
    snapshot: BrowserMenuSnapshot,
    extensionsDesc: String
): String? = when (item) {
    CustomizableMenuItem.EXTENSIONS -> extensionsDesc
    CustomizableMenuItem.MEDIA_CAPTURE -> when {
        !snapshot.isMediaCaptureEnabled -> stringResource(R.string.media_capture_menu_desc_disabled)
        snapshot.mediaCaptureCount > 0 -> stringResource(R.string.media_capture_count_label, snapshot.mediaCaptureCount)
        else -> stringResource(R.string.media_capture_menu_desc_idle)
    }
    else -> null
}

@Composable
internal fun MenuSheetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(GroupShape),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content
    )
}

@Composable
internal fun MenuSheetNavigation(
    snapshot: BrowserMenuSnapshot,
    actions: BrowserMenuActions,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    Surface(
        color = colors.cardBackground,
        shape = GroupShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            snapshot.layout.navSlots.forEach { slot ->
                val label = stringResource(slot.titleRes())
                when (slot) {
                    MenuNavSlot.BACK -> MenuSheetNavAction(
                        icon = slot.icon(),
                        label = label,
                        enabled = snapshot.canGoBack,
                        active = false,
                        onClick = actions.onGoBack,
                        modifier = Modifier.weight(1f)
                    )
                    MenuNavSlot.FORWARD -> MenuSheetNavAction(
                        icon = slot.icon(),
                        label = label,
                        enabled = snapshot.canGoForward,
                        active = false,
                        onClick = actions.onGoForward,
                        modifier = Modifier.weight(1f)
                    )
                    MenuNavSlot.HOME -> MenuSheetNavAction(
                        icon = slot.icon(),
                        label = label,
                        enabled = true,
                        active = false,
                        onClick = actions.onHome,
                        modifier = Modifier.weight(1f)
                    )
                    MenuNavSlot.RELOAD -> MenuSheetNavAction(
                        icon = if (snapshot.isLoading) Icons.Filled.Close else slot.icon(),
                        label = label,
                        enabled = true,
                        active = false,
                        onClick = actions.onRefreshOrStop,
                        modifier = Modifier.weight(1f)
                    )
                    MenuNavSlot.BOOKMARK -> MenuSheetNavAction(
                        icon = if (snapshot.page.isBookmarked) Icons.Filled.Bookmark else slot.icon(),
                        label = label,
                        enabled = true,
                        active = snapshot.page.isBookmarked,
                        onClick = actions.onToggleBookmark,
                        modifier = Modifier.weight(1f)
                    )
                    MenuNavSlot.SHARE -> MenuSheetNavAction(
                        icon = slot.icon(),
                        label = label,
                        enabled = snapshot.isWebPage,
                        active = false,
                        onClick = actions.onShare,
                        modifier = Modifier.weight(1f)
                    )
                    MenuNavSlot.NEW_TAB -> MenuSheetNavAction(
                        icon = slot.icon(),
                        label = label,
                        enabled = true,
                        active = false,
                        onClick = actions.onNewTab,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MenuSheetNavAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val tint = when {
        !enabled -> colors.iconTint.copy(alpha = 0.36f)
        active -> colors.primary
        else -> colors.iconTint
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            color = if (enabled) (if (active) colors.primary else colors.popupText) else colors.secondaryText.copy(alpha = 0.45f),
            fontSize = 11.sp,
            lineHeight = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MenuSheetSegmentedRow(
    entries: List<MenuEntryUi>,
    modifier: Modifier = Modifier
) {
    val count = entries.size
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEachIndexed { index, entry ->
            val shape: Shape = when {
                count == 1 -> GroupShape
                index == 0 -> RoundedCornerShape(
                    topStart = OuterCorner,
                    bottomStart = OuterCorner,
                    topEnd = InnerCorner,
                    bottomEnd = InnerCorner
                )
                index == count - 1 -> RoundedCornerShape(
                    topStart = InnerCorner,
                    bottomStart = InnerCorner,
                    topEnd = OuterCorner,
                    bottomEnd = OuterCorner
                )
                else -> ItemInnerShape
            }
            MenuSheetSegmentedTile(
                entry = entry,
                shape = shape,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MenuSheetSegmentedTile(
    entry: MenuEntryUi,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    Surface(
        color = colors.cardBackground,
        shape = shape,
        modifier = modifier
            .clip(shape)
            .then(
                if (entry.enabled) {
                    Modifier.combinedClickable(
                        role = Role.Button,
                        onClick = entry.onClick,
                        onLongClick = entry.onLongClick
                    )
                } else Modifier
            )
            .alpha(if (entry.enabled) 1f else 0.38f)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 13.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = if (entry.active) colors.primary else colors.iconTint,
                    modifier = Modifier.size(22.dp)
                )
                entry.badge?.let { badge ->
                    MenuSheetCountBadge(
                        text = badge,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 10.dp, y = (-6).dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = entry.label,
                color = colors.popupText,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MenuSheetRow(
    entry: MenuEntryUi,
    height: Dp,
    description: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val toggle = entry.checked
    val isActive = entry.active

    val clickMod = if (entry.enabled) {
        Modifier.combinedClickable(
            role = if (toggle != null) Role.Switch else Role.Button,
            onClick = entry.onClick,
            onLongClick = entry.onLongClick
        )
    } else Modifier

    val semMod = if (toggle != null) {
        Modifier.semantics { toggleableState = ToggleableState(toggle) }
    } else Modifier

    Surface(
        color = colors.cardBackground,
        shape = ItemInnerShape,
        modifier = modifier
            .fillMaxWidth()
            .clip(ItemInnerShape)
            .then(semMod)
            .then(clickMod)
            .alpha(if (entry.enabled) 1f else 0.38f)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = if (description != null) height + 4.dp else height)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = if (isActive) colors.primary else colors.iconTint,
                    modifier = Modifier.size(22.dp)
                )
                entry.badge?.let { badge ->
                    MenuSheetCountBadge(
                        text = badge,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 8.dp, y = (-6).dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = entry.label,
                    color = if (isActive) colors.primary else colors.popupText,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (description != null) {
                    Text(
                        text = description,
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            when {
                entry.expanded != null -> MenuSheetChevronPill(expanded = entry.expanded)
                toggle != null -> MenuSheetStatusPill(enabled = toggle)
            }
        }
    }
}

@Composable
private fun MenuSheetMoreToggleRow(
    expanded: Boolean,
    height: Dp,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Surface(
        color = colors.cardBackground,
        shape = ItemInnerShape,
        modifier = Modifier
            .fillMaxWidth()
            .clip(ItemInnerShape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = height)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.MoreHoriz,
                contentDescription = null,
                tint = if (expanded) colors.primary else colors.iconTint,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = stringResource(R.string.menu_more_tools),
                color = if (expanded) colors.primary else colors.popupText,
                fontSize = 15.sp,
                fontWeight = if (expanded) FontWeight.SemiBold else FontWeight.Medium,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            )
            MenuSheetChevronPill(expanded = expanded)
        }
    }
}

@Composable
private fun MenuSheetStatusPill(enabled: Boolean) {
    val colors = LocalModaFoxColors.current
    val container by animateColorAsState(
        if (enabled) colors.primary else colors.surfaceVariant,
        label = "menu_status_bg"
    )
    val content by animateColorAsState(
        if (enabled) colors.onPrimary else colors.secondaryText,
        label = "menu_status_fg"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(CircleShape)
            .background(container)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            text = stringResource(if (enabled) R.string.menu_state_on else R.string.menu_state_off),
            color = content,
            fontSize = 11.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun MenuSheetChevronPill(expanded: Boolean) {
    val colors = LocalModaFoxColors.current
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "menu_chevron")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (expanded) colors.primary.copy(alpha = 0.16f) else colors.surfaceVariant)
    ) {
        Icon(
            imageVector = Icons.Filled.ExpandMore,
            contentDescription = null,
            tint = if (expanded) colors.primary else colors.iconTint,
            modifier = Modifier
                .size(18.dp)
                .rotate(rotation)
        )
    }
}

@Composable
private fun MenuSheetInlineExpandContainer(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    val colors = LocalModaFoxColors.current
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(220)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(120))
    ) {
        Surface(
            color = colors.cardBackground,
            shape = ItemInnerShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun MenuSheetPageHeaderCard(
    snapshot: BrowserMenuSnapshot,
    preview: Boolean,
    onSiteInfo: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val favicon = if (preview) null else rememberModaFoxFavicon(snapshot.url, isIncognito = snapshot.isIncognito)
    val host = remember(snapshot.url) {
        runCatching { Uri.parse(snapshot.url).host }.getOrNull().orEmpty().removePrefix("www.")
    }
    Surface(
        color = colors.cardBackground,
        shape = GroupShape,
        modifier = Modifier
            .fillMaxWidth()
            .clip(GroupShape)
            .clickable(role = Role.Button, onClick = onSiteInfo)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (favicon != null) {
                    val faviconBitmap = remember(favicon) { favicon.asImageBitmap() }
                    Image(faviconBitmap, contentDescription = null, modifier = Modifier.size(22.dp))
                } else {
                    Text(
                        host.firstOrNull()?.uppercase().orEmpty(),
                        color = colors.primary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    snapshot.title.ifBlank { host },
                    color = colors.popupText,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
                    Icon(
                        if (snapshot.isSecure) Icons.Filled.Lock else Icons.Filled.LockOpen,
                        contentDescription = null,
                        tint = if (snapshot.isSecure) colors.secondaryText else colors.colorError,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        host,
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
            IconButton(
                onClick = onSiteInfo,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceVariant)
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = stringResource(R.string.site_info_title),
                    tint = colors.iconTint,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun MenuSheetCountBadge(text: String, modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .defaultMinSize(minWidth = 17.dp)
            .height(17.dp)
            .clip(RoundedCornerShape(8.5.dp))
            .background(colors.primary)
            .border(1.5.dp, colors.cardBackground, RoundedCornerShape(8.5.dp))
            .padding(horizontal = 4.dp)
    ) {
        Text(
            text = text,
            color = colors.onPrimary,
            fontSize = 9.5.sp,
            lineHeight = 9.5.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
        )
    }
}
