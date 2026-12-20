package org.modafox.browser.browser.devtools

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.HighlightAlt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import kotlin.math.roundToInt

private val SheetCornerRadius = 20.dp
private val SheetTopShape = RoundedCornerShape(topStart = SheetCornerRadius, topEnd = SheetCornerRadius)

@Composable
internal fun DevToolsPanel(
    state: DevToolsUiState,
    isIncognito: Boolean,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    bottomInsetDp: Dp,
    onReloadPage: () -> Unit,
    onPanelHeightPx: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = rememberDevToolsTheme(isIncognito)
    val density = LocalDensity.current
    val windowHeightPx = LocalWindowInfo.current.containerSize.height.toFloat().coerceAtLeast(1f)
    val screenHeightDp = with(density) { windowHeightPx.toDp() }
    var dockedFraction by remember { mutableFloatStateOf(0.46f) }
    var isDragging by remember { mutableStateOf(false) }

    LaunchedEffect(state.dockMode) {
        if (state.dockMode == DevToolsDockMode.MINIMIZED) {
            onPanelHeightPx(0)
        }
    }

    if (state.dockMode == DevToolsDockMode.MINIMIZED) {
        BackHandler(enabled = state.pickerActive) {
            DevToolsController.togglePicker(false)
        }
        Box(
            modifier = modifier
                .fillMaxWidth()
                .padding(bottom = bottomInsetDp + 12.dp, start = 12.dp, end = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            if (state.pickerActive) {
                Surface(
                    color = theme.accent,
                    contentColor = theme.onAccent,
                    shape = RoundedCornerShape(999.dp),
                    shadowElevation = 8.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.HighlightAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(
                            text = stringResource(R.string.devtools_picker_banner),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.action_cancel),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(theme.onAccent.copy(alpha = 0.14f))
                                .clickable { DevToolsController.togglePicker(false) }
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            } else {
                val errCount = remember(state.consoleEntries) {
                    state.consoleEntries.count { it.level == ConsoleLevel.ERROR || it.level == ConsoleLevel.EVAL_ERR }
                }
                Surface(
                    color = theme.colors.popupBackground,
                    contentColor = theme.colors.onSurface,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.8.dp, theme.colors.popupStroke),
                    shadowElevation = 8.dp,
                    modifier = Modifier.clickable { DevToolsController.setDockMode(DevToolsDockMode.DOCKED) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (state.isInspectablePage) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(theme.accent.copy(alpha = 0.14f))
                                    .clickable { DevToolsController.togglePicker(true) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.HighlightAlt,
                                    contentDescription = stringResource(R.string.devtools_inspect_element),
                                    tint = theme.accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        } else {
                            Icon(Icons.Filled.Code, contentDescription = null, tint = theme.accent, modifier = Modifier.size(16.dp))
                        }
                        Text(
                            text = stringResource(R.string.devtools_pill_status, state.consoleEntries.size, state.networkEntries.size),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        if (errCount > 0) {
                            Text(
                                text = "$errCount err",
                                fontSize = 11.sp,
                                color = theme.colors.colorError,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(theme.colors.colorErrorContainer.copy(alpha = 0.45f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { DevToolsController.close() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = theme.colors.secondaryText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
        return
    }

    val minDockedHeightDp = 160.dp
    val maxAvailableHeightDp = (screenHeightDp - bottomInsetDp - 64.dp).coerceAtLeast(minDockedHeightDp)
    val maxDockedHeightDp = minOf(screenHeightDp * 0.85f, maxAvailableHeightDp).coerceAtLeast(minDockedHeightDp)
    val targetHeightDp = if (state.dockMode == DevToolsDockMode.EXPANDED) {
        (screenHeightDp * 0.87f).coerceAtMost(maxAvailableHeightDp).coerceAtLeast(minDockedHeightDp)
    } else {
        (screenHeightDp * dockedFraction).coerceIn(minDockedHeightDp, maxDockedHeightDp)
    }
    val panelHeightDp by animateDpAsState(
        targetValue = targetHeightDp,
        animationSpec = tween(durationMillis = if (isDragging) 0 else 120),
        label = "dtPanelHeight"
    )
    LaunchedEffect(state.dockMode, targetHeightDp, isDragging) {
        if (state.dockMode == DevToolsDockMode.DOCKED && !isDragging) {
            val px = with(density) { (targetHeightDp - SheetCornerRadius).coerceAtLeast(0.dp).toPx().roundToInt() }
            onPanelHeightPx(px)
        } else if (state.dockMode != DevToolsDockMode.DOCKED) {
            onPanelHeightPx(0)
        }
    }

    Surface(
        color = theme.panelSurface,
        contentColor = theme.colors.onSurface,
        shape = SheetTopShape,
        border = BorderStroke(0.8.dp, theme.colors.divider.copy(alpha = 0.55f)),
        shadowElevation = 12.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = bottomInsetDp)
            .height(panelHeightDp)
            .clip(SheetTopShape)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Expressive drag handle + Header bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(SheetTopShape)
                    .background(theme.cardSurface)
            ) {
                val latestDockMode by rememberUpdatedState(state.dockMode)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .pointerInput(windowHeightPx) {
                            detectVerticalDragGestures(
                                onDragStart = { isDragging = true },
                                onDragEnd = { isDragging = false },
                                onDragCancel = { isDragging = false },
                                onVerticalDrag = { _, dragAmount ->
                                    if (latestDockMode == DevToolsDockMode.EXPANDED) {
                                        DevToolsController.setDockMode(DevToolsDockMode.DOCKED)
                                    }
                                    dockedFraction = (dockedFraction - (dragAmount / windowHeightPx)).coerceIn(0.25f, 0.85f)
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(theme.colors.secondaryText.copy(alpha = 0.38f))
                    )
                }

                val errorCount = remember(state.consoleEntries) {
                    state.consoleEntries.count { it.level == ConsoleLevel.ERROR || it.level == ConsoleLevel.EVAL_ERR }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, end = 2.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (state.pickerActive) theme.accent.copy(alpha = 0.16f) else theme.panelSurface.copy(alpha = 0.5f))
                            .clickable(enabled = state.isInspectablePage) { DevToolsController.togglePicker() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HighlightAlt,
                            contentDescription = stringResource(R.string.devtools_inspect_element),
                            tint = when {
                                !state.isInspectablePage -> theme.colors.secondaryText.copy(alpha = 0.4f)
                                state.pickerActive -> theme.accent
                                else -> theme.colors.iconTint
                            },
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    val tabScrollState = rememberScrollState()
                    val showRightFade = tabScrollState.canScrollForward
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                if (showRightFade) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startX = size.width - 28.dp.toPx(),
                                            endX = size.width
                                        ),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            }
                            .horizontalScroll(tabScrollState),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DevToolsHeaderTab(
                            icon = Icons.Filled.Terminal,
                            label = stringResource(R.string.devtools_tab_console),
                            badgeCount = errorCount,
                            selected = state.activeTab == DevToolsTab.CONSOLE,
                            hasAlert = errorCount > 0,
                            theme = theme,
                            onClick = { DevToolsController.selectTab(DevToolsTab.CONSOLE) }
                        )
                        DevToolsHeaderTab(
                            icon = Icons.Filled.Code,
                            label = stringResource(R.string.devtools_tab_elements),
                            selected = state.activeTab == DevToolsTab.ELEMENTS,
                            theme = theme,
                            onClick = { DevToolsController.selectTab(DevToolsTab.ELEMENTS) }
                        )
                        DevToolsHeaderTab(
                            icon = Icons.Filled.SwapVert,
                            label = stringResource(R.string.devtools_tab_network),
                            badgeCount = state.networkEntries.size,
                            selected = state.activeTab == DevToolsTab.NETWORK,
                            theme = theme,
                            onClick = { DevToolsController.selectTab(DevToolsTab.NETWORK) }
                        )
                        DevToolsHeaderTab(
                            icon = Icons.Filled.Description,
                            label = stringResource(R.string.devtools_tab_sources),
                            selected = state.activeTab == DevToolsTab.SOURCES,
                            theme = theme,
                            onClick = { DevToolsController.selectTab(DevToolsTab.SOURCES) }
                        )
                        DevToolsHeaderTab(
                            icon = Icons.Filled.Storage,
                            label = stringResource(R.string.devtools_tab_storage),
                            selected = state.activeTab == DevToolsTab.STORAGE,
                            theme = theme,
                            onClick = { DevToolsController.selectTab(DevToolsTab.STORAGE) }
                        )
                        DevToolsHeaderTab(
                            icon = Icons.Filled.Speed,
                            label = stringResource(R.string.devtools_tab_audit),
                            selected = state.activeTab == DevToolsTab.AUDIT,
                            theme = theme,
                            onClick = { DevToolsController.selectTab(DevToolsTab.AUDIT) }
                        )
                    }

                    IconButton(
                        onClick = { DevToolsController.setDockMode(DevToolsDockMode.MINIMIZED) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.devtools_minimize),
                            tint = theme.colors.iconTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            DevToolsController.setDockMode(
                                if (state.dockMode == DevToolsDockMode.EXPANDED) DevToolsDockMode.DOCKED else DevToolsDockMode.EXPANDED
                            )
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (state.dockMode == DevToolsDockMode.EXPANDED) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull,
                            contentDescription = stringResource(R.string.devtools_expand_toggle),
                            tint = theme.colors.iconTint,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    IconButton(
                        onClick = { DevToolsController.close() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = theme.colors.iconTint,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            HorizontalDivider(thickness = 0.7.dp, color = theme.colors.divider)

            if (!state.isInspectablePage) {
                DevToolsEmptyState(
                    icon = Icons.Filled.Code,
                    message = stringResource(R.string.devtools_unavailable_page),
                    theme = theme,
                    modifier = Modifier.weight(1f)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .heightIn(min = 100.dp)
                ) {
                    when (state.activeTab) {
                        DevToolsTab.CONSOLE -> DevToolsConsoleTab(state = state, theme = theme)
                        DevToolsTab.ELEMENTS -> DevToolsElementsTab(
                            state = state,
                            theme = theme
                        )
                        DevToolsTab.NETWORK -> DevToolsNetworkTab(
                            state = state,
                            theme = theme,
                            hideStatusBar = hideStatusBar,
                            hideSystemNavigation = hideSystemNavigation,
                            onReloadPage = onReloadPage
                        )
                        DevToolsTab.SOURCES -> DevToolsSourcesTab(
                            state = state,
                            theme = theme
                        )
                        DevToolsTab.STORAGE -> DevToolsStorageTab(
                            state = state,
                            theme = theme,
                            hideStatusBar = hideStatusBar,
                            hideSystemNavigation = hideSystemNavigation
                        )
                        DevToolsTab.AUDIT -> DevToolsAuditTab(
                            state = state,
                            theme = theme
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DevToolsHeaderTab(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    theme: DevToolsTheme,
    badgeCount: Int = 0,
    hasAlert: Boolean = false,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) theme.accent.copy(alpha = 0.16f) else theme.panelSurface.copy(alpha = 0.45f),
        animationSpec = tween(140),
        label = "dtTabBg"
    )
    val fg = when {
        selected -> theme.accent
        hasAlert -> theme.colors.colorError
        else -> theme.colors.secondaryText
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1
        )
        if (badgeCount > 0) {
            val badgeBg = if (hasAlert) theme.colors.colorError.copy(alpha = 0.16f) else theme.accent.copy(alpha = 0.16f)
            val badgeFg = if (hasAlert) theme.colors.colorError else theme.accent
            Text(
                text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = badgeFg,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(badgeBg)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}
