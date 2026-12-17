package org.modafox.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxPalette

private val PopupMenuShape = RoundedCornerShape(22.dp)
private val QuickTileOuter = 16.dp
private val QuickTileInner = 6.dp
private val MenuItemShape = RoundedCornerShape(12.dp)
private val DangerItemShape = RoundedCornerShape(14.dp)

@Immutable
internal data class TabPopupPalette(
    val container: Color,
    val tileBackground: Color,
    val accent: Color,
    val text: Color,
    val divider: Color,
    val dangerContainer: Color,
    val dangerContent: Color
)

@Composable
internal fun rememberTabPopupPalette(isIncognito: Boolean): TabPopupPalette {
    val colors = LocalModaFoxColors.current
    val accent = if (isIncognito) ModaFoxPalette.incognitoAccent else colors.primary
    val container = if (isIncognito) {
        lerp(colors.popupBackground, ModaFoxPalette.incognitoAccent, 0.08f)
    } else {
        colors.popupBackground
    }
    val tileBackground = if (isIncognito) {
        lerp(container, accent, 0.16f)
    } else {
        lerp(container, colors.onSurface, if (colors.isLight) 0.045f else 0.075f)
    }
    val divider = if (isIncognito) accent.copy(alpha = 0.16f) else colors.divider
    val dangerContainer = colors.colorErrorContainer.copy(alpha = if (colors.isLight) 0.72f else 0.44f)
    return TabPopupPalette(
        container = container,
        tileBackground = tileBackground,
        accent = accent,
        text = colors.popupText,
        divider = divider,
        dangerContainer = dangerContainer,
        dangerContent = colors.colorError
    )
}

private data class QuickTileSpec(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit
)

@Composable
fun TabMenuOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onNewTab: () -> Unit,
    onNewIncognitoTab: () -> Unit,
    onCloseAllTabs: (() -> Unit)? = null,
    onSelectTabs: (() -> Unit)? = null,
    showProfileTab: Boolean = false,
    onNewProfileTab: () -> Unit = {},
    onNewTabGroup: (() -> Unit)? = null,
    onSortTabs: (() -> Unit)? = null,
    onGroupBySite: (() -> Unit)? = null,
    onRecentlyClosed: (() -> Unit)? = null,
    onSuspendBackgroundTabs: (() -> Unit)? = null,
    isIncognito: Boolean = false
) {
    val palette = rememberTabPopupPalette(isIncognito)
    val newTabLabel = stringResource(R.string.new_tab)
    val incognitoLabel = stringResource(R.string.incognito)
    val profileLabel = stringResource(R.string.shortcut_profile_title)
    val quickTiles = buildList {
        add(QuickTileSpec(Icons.Filled.Add, newTabLabel) { onDismiss(); onNewTab() })
        add(QuickTileSpec(IncognitoIcon, incognitoLabel) { onDismiss(); onNewIncognitoTab() })
        if (showProfileTab) {
            add(QuickTileSpec(Icons.Filled.AccountCircle, profileLabel) { onDismiss(); onNewProfileTab() })
        }
    }
    val hasOrganize = onNewTabGroup != null || onSelectTabs != null || onSortTabs != null || onGroupBySite != null
    val hasHistoryOrMemory = onRecentlyClosed != null || onSuspendBackgroundTabs != null

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupMenuShape,
        containerColor = palette.container,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .width(268.dp)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                quickTiles.forEachIndexed { index, spec ->
                    val shape = when {
                        quickTiles.size == 1 -> RoundedCornerShape(QuickTileOuter)
                        index == 0 -> RoundedCornerShape(
                            topStart = QuickTileOuter, bottomStart = QuickTileOuter,
                            topEnd = QuickTileInner, bottomEnd = QuickTileInner
                        )
                        index == quickTiles.lastIndex -> RoundedCornerShape(
                            topStart = QuickTileInner, bottomStart = QuickTileInner,
                            topEnd = QuickTileOuter, bottomEnd = QuickTileOuter
                        )
                        else -> RoundedCornerShape(QuickTileInner)
                    }
                    QuickPopupTile(
                        icon = spec.icon,
                        label = spec.label,
                        shape = shape,
                        palette = palette,
                        onClick = spec.onClick,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }

            if (hasOrganize) {
                HorizontalDivider(color = palette.divider, modifier = Modifier.padding(vertical = 6.dp))
                onNewTabGroup?.let { action ->
                    ExpressivePopupRow(Icons.Filled.CreateNewFolder, stringResource(R.string.tab_group_new), palette) {
                        onDismiss(); action()
                    }
                }
                onSelectTabs?.let { action ->
                    ExpressivePopupRow(Icons.Filled.SelectAll, stringResource(R.string.tab_menu_select_mode_desc), palette) {
                        onDismiss(); action()
                    }
                }
                onSortTabs?.let { action ->
                    ExpressivePopupRow(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.tab_menu_sort_tabs), palette) {
                        onDismiss(); action()
                    }
                }
                onGroupBySite?.let { action ->
                    ExpressivePopupRow(Icons.Filled.Language, stringResource(R.string.tab_menu_group_by_site), palette) {
                        onDismiss(); action()
                    }
                }
            }

            if (hasHistoryOrMemory) {
                HorizontalDivider(color = palette.divider, modifier = Modifier.padding(vertical = 6.dp))
                onRecentlyClosed?.let { action ->
                    ExpressivePopupRow(Icons.Filled.History, stringResource(R.string.tab_menu_recently_closed), palette) {
                        onDismiss(); action()
                    }
                }
                onSuspendBackgroundTabs?.let { action ->
                    ExpressivePopupRow(Icons.Outlined.Bedtime, stringResource(R.string.tab_menu_suspend_background), palette) {
                        onDismiss(); action()
                    }
                }
            }

            onCloseAllTabs?.let { action ->
                Spacer(Modifier.height(6.dp))
                ExpressivePopupDangerRow(
                    icon = Icons.Filled.Close,
                    label = stringResource(R.string.tab_menu_close_all_tabs),
                    palette = palette
                ) {
                    onDismiss(); action()
                }
            }
        }
    }
}

@Composable
fun TabSelectionOverflowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onSuspendSelected: (() -> Unit)? = null,
    onDeleteSelected: (() -> Unit)? = null,
    isIncognito: Boolean = false
) {
    val palette = rememberTabPopupPalette(isIncognito)
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = PopupMenuShape,
        containerColor = palette.container,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .width(248.dp)
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            ExpressivePopupRow(Icons.Filled.SelectAll, stringResource(R.string.tab_menu_select_all), palette) {
                onDismiss(); onSelectAll()
            }
            ExpressivePopupRow(Icons.Filled.SwapHoriz, stringResource(R.string.tab_menu_invert_selection), palette) {
                onDismiss(); onInvertSelection()
            }
            onSuspendSelected?.let { action ->
                HorizontalDivider(color = palette.divider, modifier = Modifier.padding(vertical = 6.dp))
                ExpressivePopupRow(Icons.Outlined.Bedtime, stringResource(R.string.tab_menu_suspend_selected), palette) {
                    onDismiss(); action()
                }
            }
            onDeleteSelected?.let { action ->
                Spacer(Modifier.height(6.dp))
                ExpressivePopupDangerRow(Icons.Filled.Delete, stringResource(R.string.tab_menu_delete_selected), palette) {
                    onDismiss(); action()
                }
            }
        }
    }
}

@Composable
private fun QuickPopupTile(
    icon: ImageVector,
    label: String,
    shape: Shape,
    palette: TabPopupPalette,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(shape)
            .background(palette.tileBackground)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = palette.text,
            fontSize = 11.5.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
internal fun ExpressivePopupRow(
    icon: ImageVector,
    label: String,
    palette: TabPopupPalette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MenuItemShape)
            .clickable(onClick = onClick)
            .heightIn(min = 42.dp)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.accent.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(17.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = palette.text,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
internal fun ExpressivePopupDangerRow(
    icon: ImageVector,
    label: String,
    palette: TabPopupPalette,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(DangerItemShape)
            .background(palette.dangerContainer)
            .clickable(onClick = onClick)
            .heightIn(min = 42.dp)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.dangerContent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            color = palette.dangerContent,
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
