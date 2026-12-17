package org.modafox.browser.browser.devtools

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

@Composable
internal fun DevToolsPanel(
    state: DevToolsUiState,
    bottomInsetDp: androidx.compose.ui.unit.Dp,
    onReloadPage: () -> Unit,
    onPanelHeightPx: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height.toFloat().coerceAtLeast(1f)
    val screenHeightDp = with(density) { windowHeightPx.toDp() }
    var dockedFraction by remember { mutableFloatStateOf(0.46f) }

    if (state.dockMode == DevToolsDockMode.MINIMIZED) {
        onPanelHeightPx(0)
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = bottomInsetDp + 12.dp, start = 12.dp, end = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            if (state.pickerActive) {
                Surface(
                    color = colors.primary,
                    contentColor = colors.onPrimary,
                    shape = RoundedCornerShape(999.dp),
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.devtools_picker_banner),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = stringResource(R.string.action_cancel),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { DevToolsController.togglePicker(false) }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            } else {
                val errCount = state.consoleEntries.count { it.level == ConsoleLevel.ERROR || it.level == ConsoleLevel.EVAL_ERR }
                Surface(
                    color = colors.cardBackground,
                    contentColor = colors.onSurface,
                    shape = RoundedCornerShape(999.dp),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .border(1.dp, colors.divider.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                        .clickable { DevToolsController.setDockMode(DevToolsDockMode.DOCKED) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Code, contentDescription = null, tint = colors.primary, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.devtools_pill_status, state.consoleEntries.size, state.networkEntries.size),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (errCount > 0) {
                            Text(
                                text = "$errCount err",
                                fontSize = 11.sp,
                                color = colors.colorError,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = colors.secondaryText,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(CircleShape)
                                .clickable { DevToolsController.close() }
                        )
                    }
                }
            }
        }
        return
    }

    val panelHeightDp = if (state.dockMode == DevToolsDockMode.EXPANDED) {
        screenHeightDp * 0.86f
    } else {
        (screenHeightDp * dockedFraction).coerceIn(220.dp, screenHeightDp * 0.85f)
    }

    Surface(
        color = colors.background,
        contentColor = colors.onSurface,
        shadowElevation = 10.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomInsetDp)
            .height(panelHeightDp)
            .onGloballyPositioned { coords ->
                onPanelHeightPx(if (state.dockMode == DevToolsDockMode.DOCKED) coords.size.height else 0)
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Draggable split handle
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .background(colors.cardBackground)
                    .pointerInput(state.dockMode, windowHeightPx) {
                        detectVerticalDragGestures { _, dragAmount ->
                            if (state.dockMode == DevToolsDockMode.EXPANDED) {
                                DevToolsController.setDockMode(DevToolsDockMode.DOCKED)
                            }
                            dockedFraction = (dockedFraction - (dragAmount / windowHeightPx)).coerceIn(0.25f, 0.85f)
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.secondaryText.copy(alpha = 0.45f))
                )
            }

            // Header bar: Picker + Tabs + Dock controls
            val errorCount = state.consoleEntries.count { it.level == ConsoleLevel.ERROR || it.level == ConsoleLevel.EVAL_ERR }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.cardBackground)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { DevToolsController.togglePicker() },
                    enabled = state.isInspectablePage,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = stringResource(R.string.devtools_inspect_element),
                        tint = if (state.pickerActive) colors.primary else colors.iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DevToolsTabPill(
                        label = if (errorCount > 0) "${stringResource(R.string.devtools_tab_console)} ($errorCount)"
                        else stringResource(R.string.devtools_tab_console),
                        selected = state.activeTab == DevToolsTab.CONSOLE,
                        hasAlert = errorCount > 0,
                        onClick = { DevToolsController.selectTab(DevToolsTab.CONSOLE) }
                    )
                    DevToolsTabPill(
                        label = stringResource(R.string.devtools_tab_elements),
                        selected = state.activeTab == DevToolsTab.ELEMENTS,
                        onClick = { DevToolsController.selectTab(DevToolsTab.ELEMENTS) }
                    )
                    DevToolsTabPill(
                        label = if (state.networkEntries.isNotEmpty()) "${stringResource(R.string.devtools_tab_network)} (${state.networkEntries.size})"
                        else stringResource(R.string.devtools_tab_network),
                        selected = state.activeTab == DevToolsTab.NETWORK,
                        onClick = { DevToolsController.selectTab(DevToolsTab.NETWORK) }
                    )
                    DevToolsTabPill(
                        label = stringResource(R.string.devtools_tab_storage),
                        selected = state.activeTab == DevToolsTab.STORAGE,
                        onClick = { DevToolsController.selectTab(DevToolsTab.STORAGE) }
                    )
                }

                IconButton(
                    onClick = { DevToolsController.setDockMode(DevToolsDockMode.MINIMIZED) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.devtools_minimize),
                        tint = colors.iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = {
                        DevToolsController.setDockMode(
                            if (state.dockMode == DevToolsDockMode.EXPANDED) DevToolsDockMode.DOCKED else DevToolsDockMode.EXPANDED
                        )
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = if (state.dockMode == DevToolsDockMode.EXPANDED) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                        contentDescription = stringResource(R.string.devtools_expand_toggle),
                        tint = colors.iconTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
                IconButton(
                    onClick = { DevToolsController.close() },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = colors.iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(thickness = 0.8.dp, color = colors.divider)

            if (!state.isInspectablePage) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.devtools_unavailable_page),
                        color = colors.secondaryText,
                        fontSize = 13.sp
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 100.dp)
                ) {
                    when (state.activeTab) {
                        DevToolsTab.CONSOLE -> DevToolsConsoleTab(state = state)
                        DevToolsTab.ELEMENTS -> DevToolsElementsTab(state = state)
                        DevToolsTab.NETWORK -> DevToolsNetworkTab(state = state, onReloadPage = onReloadPage)
                        DevToolsTab.STORAGE -> DevToolsStorageTab(state = state)
                    }
                }
            }
        }
    }
}

@Composable
private fun DevToolsTabPill(
    label: String,
    selected: Boolean,
    hasAlert: Boolean = false,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val bg = if (selected) colors.primary.copy(alpha = 0.16f) else colors.cardBackground
    val fg = when {
        selected -> colors.primary
        hasAlert -> colors.colorError
        else -> colors.secondaryText
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
    }
}
