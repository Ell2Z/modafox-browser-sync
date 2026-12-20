package org.modafox.browser.tabs

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLengthReject
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.ModaFoxCheckbox
import org.modafox.browser.ui.theme.LocalModaFoxColors

private val IncognitoGroupCardBg = Color(0xFF26262C)
private val IncognitoGroupSlotBg = Color(0xFF1A1A20)
private val IncognitoGroupOnCard = Color(0xFFEDEDF2)
private val IncognitoGroupOnCardSecondary = Color(0xFFAEAEBB)

@Composable
internal fun TabGroupCard(
    group: TabGroup,
    tabs: List<TabPreview>,
    containsActive: Boolean,
    highlighted: Boolean,
    selectionMode: Boolean,
    allSelected: Boolean,
    metrics: TabMenuMetrics,
    onOpenGroup: () -> Unit,
    onLongPress: () -> Unit,
    onToggleSelection: () -> Unit,
    onNewTab: () -> Unit,
    onEdit: () -> Unit,
    onSelectTabs: () -> Unit,
    onUngroup: () -> Unit,
    onCloseGroup: () -> Unit,
    modifier: Modifier = Modifier,
    longPressDragModifier: Modifier? = null
) {
    val colors = LocalModaFoxColors.current
    val accentColor = if (group.isIncognito) IncognitoAccent else colors.primary
    val onAccentColor = if (group.isIncognito) Color.White else colors.onPrimary
    val inactiveCardBg = if (group.isIncognito) IncognitoGroupCardBg else colors.cardBackground
    val inactiveOnCard = if (group.isIncognito) IncognitoGroupOnCard else colors.onSurface
    val inactiveOnCardSecondary = if (group.isIncognito) IncognitoGroupOnCardSecondary else colors.secondaryText

    val cardBg by animateColorAsState(
        if (containsActive) accentColor else inactiveCardBg,
        tween(180),
        label = "groupCardBg"
    )
    val titleColor by animateColorAsState(
        if (containsActive) onAccentColor else inactiveOnCard,
        tween(180),
        label = "groupCardTitle"
    )
    val menuIconColor by animateColorAsState(
        if (containsActive) onAccentColor.copy(alpha = 0.9f) else inactiveOnCardSecondary,
        tween(180),
        label = "groupCardMenuIcon"
    )
    val borderWidthDp = animateFloatAsState(
        when {
            highlighted -> 2.5f
            allSelected || containsActive -> 2f
            else -> 0f
        },
        label = "groupCardBorderWidth"
    )
    val borderColor = animateColorAsState(
        when {
            highlighted -> Color(group.color)
            allSelected || containsActive -> accentColor
            else -> Color.Transparent
        },
        tween(180),
        label = "groupCardBorderColor"
    )
    val scale = animateFloatAsState(
        if (highlighted) 1.04f else 1f,
        spring(dampingRatio = 0.6f),
        label = "groupCardScale"
    )
    val emptySlotColor = if (containsActive) {
        onAccentColor.copy(alpha = 0.14f)
    } else if (group.isIncognito) {
        IncognitoGroupSlotBg
    } else {
        colors.surfaceVariant.copy(alpha = 0.72f)
    }
    var menuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(TabMenuCardAspectRatio)
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .drawWithContent {
                drawContent()
                val strokePx = borderWidthDp.value.dp.toPx()
                val strokeColor = borderColor.value
                if (strokePx > 0.5f && strokeColor.alpha > 0.01f) {
                    val half = strokePx / 2f
                    val radius = (18.dp.toPx() - half).coerceAtLeast(0f)
                    drawRoundRect(
                        color = strokeColor,
                        topLeft = Offset(half, half),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(radius, radius),
                        style = Stroke(width = strokePx)
                    )
                }
            }
            .combinedClickable(
                onClick = { if (selectionMode) onToggleSelection() else onOpenGroup() },
                onLongClick = if (longPressDragModifier == null) ({ if (!selectionMode) onLongPress() }) else null
            )
            .then(longPressDragModifier ?: Modifier),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        shape = TabGroupCardShape
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(metrics.cardHeaderHeight)
                    .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode) {
                    ModaFoxCheckbox(
                        checked = allSelected,
                        onCheckedChange = { onToggleSelection() },
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Box(
                        Modifier
                            .size(17.dp)
                            .clip(CircleShape)
                            .background(Color(group.color))
                            .border(2.dp, if (containsActive) Color.White else colors.surface, CircleShape)
                    )
                }
                Text(
                    tabGroupDisplayName(group),
                    color = titleColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp, end = 2.dp)
                )
                if (!selectionMode) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.size(metrics.cardCloseButtonSize)
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.tab_group_options_desc),
                                tint = menuIconColor,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        TabGroupMenu(
                            expanded = menuExpanded,
                            collapsed = false,
                            onDismiss = { menuExpanded = false },
                            onNewTab = onNewTab,
                            onEdit = onEdit,
                            onToggleCollapsed = {},
                            onSelectTabs = onSelectTabs,
                            onUngroup = onUngroup,
                            onCloseGroup = onCloseGroup,
                            showCollapseOption = false
                        )
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(start = 6.dp, end = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    GroupMiniTile(
                        tab = tabs.getOrNull(0),
                        overflowCount = null,
                        emptyColor = emptySlotColor,
                        overflowTextColor = titleColor,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    GroupMiniTile(
                        tab = tabs.getOrNull(1),
                        overflowCount = null,
                        emptyColor = emptySlotColor,
                        overflowTextColor = titleColor,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
                Row(
                    Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    GroupMiniTile(
                        tab = tabs.getOrNull(2),
                        overflowCount = null,
                        emptyColor = emptySlotColor,
                        overflowTextColor = titleColor,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                    GroupMiniTile(
                        tab = if (tabs.size <= 4) tabs.getOrNull(3) else null,
                        overflowCount = if (tabs.size > 4) tabs.size - 3 else null,
                        emptyColor = emptySlotColor,
                        overflowTextColor = titleColor,
                        modifier = Modifier.weight(1f).fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupMiniTile(
    tab: TabPreview?,
    overflowCount: Int?,
    emptyColor: Color,
    overflowTextColor: Color,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val tileShape = RoundedCornerShape(10.dp)

    if (overflowCount != null) {
        Box(
            modifier.clip(tileShape).background(emptyColor),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "+$overflowCount",
                color = overflowTextColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
        return
    }

    if (tab == null) {
        Box(modifier.clip(tileShape).background(emptyColor))
        return
    }

    val thumbnail = rememberTabThumbnail(tab)
    val favicon = rememberTabFavicon(tab)

    Box(
        modifier
            .clip(tileShape)
            .background(if (tab.isIncognito) IncognitoGroupSlotBg else colors.surfaceVariant)
    ) {
        val thumb = thumbnail
        if (thumb != null) {
            val thumbBitmap = remember(thumb) { thumb.asImageBitmap() }
            Image(
                bitmap = thumbBitmap,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = if (tab.url.isBlank()) Alignment.Center else Alignment.TopCenter,
                filterQuality = FilterQuality.Medium
            )
        }
        Box(
            Modifier
                .align(Alignment.TopStart)
                .padding(5.dp)
                .size(24.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(Color.Black.copy(alpha = 0.62f)),
            contentAlignment = Alignment.Center
        ) {
            if (favicon != null && !tab.isIncognito) {
                val faviconBitmap = remember(favicon) { favicon.asImageBitmap() }
                Box(
                    Modifier.size(16.dp).clip(CircleShape).background(Color.White),
                    contentAlignment = Alignment.Center
                ) {
                    Image(faviconBitmap, contentDescription = null, modifier = Modifier.size(12.dp))
                }
            } else if (tab.isIncognito) {
                Icon(
                    org.modafox.browser.ui.IncognitoIcon,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            } else {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_menu_globe),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

private val TabGroupCardShape = RoundedCornerShape(18.dp)

@Composable
internal fun TabGroupModal(
    group: TabGroup,
    tabs: List<TabPreview>,
    activeTabId: String?,
    columns: Int,
    metrics: TabMenuMetrics,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onChangeColor: (Int) -> Unit,
    onNewTab: () -> Unit,
    onOpenTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onLongPressTab: (String) -> Unit,
    onToggleMute: (String) -> Unit,
    onEdit: () -> Unit,
    onSelectTabs: () -> Unit,
    onUngroup: () -> Unit,
    onCloseGroup: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val focusManager = LocalFocusManager.current
    val titleState = remember(group.id, group.name) { TextFieldState(group.name.take(TAB_GROUP_NAME_MAX_LENGTH)) }
    var titleFocused by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    fun commitTitle() {
        val trimmed = titleState.text.toString().trim()
        if (trimmed != group.name) onRename(trimmed)
    }

    val currentCommitTitle by rememberUpdatedState(::commitTitle)
    DisposableEffect(group.id) {
        onDispose { currentCommitTitle() }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .imePadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { commitTitle(); onDismiss() }
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 14.dp, vertical = 32.dp)
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            shape = RoundedCornerShape(24.dp),
            color = colors.popupBackground,
            border = BorderStroke(1.dp, colors.divider),
            shadowElevation = 12.dp
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 6.dp, end = 6.dp, top = 8.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { commitTitle(); onDismiss() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = colors.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { commitTitle(); onNewTab() }) {
                        Icon(
                            Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.tab_group_new_tab_in_group),
                            tint = colors.onSurface,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.tab_group_options_desc),
                                tint = colors.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        TabGroupMenu(
                            expanded = menuExpanded,
                            collapsed = false,
                            onDismiss = { menuExpanded = false },
                            onNewTab = { commitTitle(); onNewTab() },
                            onEdit = { commitTitle(); onEdit() },
                            onToggleCollapsed = {},
                            onSelectTabs = { commitTitle(); onSelectTabs() },
                            onUngroup = onUngroup,
                            onCloseGroup = onCloseGroup,
                            showCollapseOption = false
                        )
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val colorLabel = stringResource(R.string.tab_group_color_label)
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { showColorPicker = !showColorPicker }
                            .semantics { contentDescription = colorLabel },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(Color(group.color))
                                .then(
                                    if (showColorPicker) Modifier.border(2.dp, colors.onSurface, CircleShape)
                                    else Modifier
                                )
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Box(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                            if (titleState.text.isEmpty()) {
                                Text(
                                    stringResource(R.string.tab_group_untitled),
                                    color = colors.secondaryText.copy(alpha = 0.65f),
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                            BasicTextField(
                                state = titleState,
                                inputTransformation = InputTransformation.maxLengthReject(TAB_GROUP_NAME_MAX_LENGTH),
                                lineLimits = TextFieldLineLimits.SingleLine,
                                textStyle = TextStyle(
                                    color = colors.onSurface,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Normal
                                ),
                                cursorBrush = SolidColor(Color(group.color)),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                onKeyboardAction = {
                                    commitTitle()
                                    focusManager.clearFocus()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { state ->
                                        if (titleFocused && !state.isFocused) commitTitle()
                                        titleFocused = state.isFocused
                                    }
                            )
                        }
                        HorizontalDivider(
                            thickness = if (titleFocused) 1.5.dp else 1.dp,
                            color = if (titleFocused) Color(group.color) else colors.divider
                        )
                    }
                }

                AnimatedVisibility(
                    visible = showColorPicker,
                    enter = fadeIn(tween(160)) + expandVertically(),
                    exit = fadeOut(tween(120)) + shrinkVertically()
                ) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(TabGroupColor.entries, key = { it.name }) { option ->
                            val selected = group.color == option.argb
                            val label = stringResource(option.labelRes)
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color(option.argb))
                                    .then(if (selected) Modifier.border(2.dp, colors.onSurface, CircleShape) else Modifier)
                                    .clickable {
                                        onChangeColor(option.argb)
                                        showColorPicker = false
                                    }
                                    .semantics { contentDescription = label },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns.coerceAtLeast(2)),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 8.dp)
                ) {
                    items(tabs, key = { it.id }) { tab ->
                        Box(Modifier.fillMaxWidth().padding(5.dp)) {
                            SwipeToCloseContainer(
                                enabled = true,
                                onClose = { onCloseTab(tab.id) }
                            ) {
                                val thumbnail = rememberTabThumbnail(tab)
                                TabMenuCard(
                                    preview = tab,
                                    isActive = tab.id == activeTabId,
                                    thumbnail = thumbnail,
                                    selectionMode = false,
                                    selected = false,
                                    onOpen = { commitTitle(); onOpenTab(tab.id) },
                                    onEnterSelection = { commitTitle(); onLongPressTab(tab.id) },
                                    onToggleSelect = {},
                                    onClose = { onCloseTab(tab.id) },
                                    metrics = metrics,
                                    onToggleMute = { onToggleMute(tab.id) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
