package org.modafox.browser.settings.toolbarcustomization

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import org.modafox.browser.R
import org.modafox.browser.browser.toolbar.ToolbarButton
import org.modafox.browser.browser.toolbar.ToolbarLayout
import org.modafox.browser.browser.toolbar.icon
import org.modafox.browser.browser.toolbar.titleRes
import org.modafox.browser.ui.AdaptiveWidthContainer
import org.modafox.browser.ui.ModaFoxSwitch
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlin.math.roundToInt

private val ReorderRowHeight = 56.dp

class ToolbarCustomizationUiState(layout: ToolbarLayout) {
    val order = mutableStateListOf<ToolbarButton>()
    val hidden = mutableStateListOf<ToolbarButton>()

    init {
        load(layout)
    }

    fun load(layout: ToolbarLayout) {
        order.clear()
        order.addAll(layout.order)
        hidden.clear()
        hidden.addAll(layout.hidden)
    }

    fun toLayout() = ToolbarLayout(order.toList(), hidden.toSet())

    fun toggleHidden(button: ToolbarButton) {
        if (!hidden.remove(button)) hidden.add(button)
    }
}

@Composable
fun ToolbarCustomizationScreen(
    state: ToolbarCustomizationUiState,
    maxContentWidth: Dp?,
    onExit: () -> Unit,
    onChanged: () -> Unit,
    onResetClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current

    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Surface(color = colors.background, modifier = Modifier.statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onExit) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back), tint = colors.onSurface)
                    }
                    Text(
                        stringResource(R.string.toolbar_customization_title),
                        color = colors.onSurface,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 4.dp)
                    )
                    IconButton(onClick = onResetClick) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = stringResource(R.string.menu_customization_reset_desc), tint = colors.iconTint)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                AdaptiveWidthContainer(maxContentWidth) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 12.dp, end = 12.dp, top = 4.dp)
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp)
                    ) {
                        SectionLabel(stringResource(R.string.toolbar_customization_top_section))
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.cardBackground).padding(12.dp)
                        ) {
                            Text(
                                stringResource(R.string.toolbar_customization_top_desc),
                                color = colors.secondaryText,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp)
                            )
                            ReorderableList(
                                items = state.order,
                                onChanged = onChanged,
                                icon = { it.icon() },
                                title = { stringResource(it.titleRes()) }
                            ) { button ->
                                if (button.canHide) {
                                    val on = button !in state.hidden
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .toggleable(value = on, role = Role.Switch, onValueChange = {
                                                state.toggleHidden(button)
                                                onChanged()
                                            })
                                            .padding(8.dp)
                                    ) { ModaFoxSwitch(checked = on) }
                                } else {
                                    Text(
                                        stringResource(R.string.toolbar_customization_always_shown),
                                        color = colors.secondaryText,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val colors = LocalModaFoxColors.current
    Text(
        text,
        color = colors.primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 18.dp, bottom = 8.dp)
    )
}

@Composable
private fun <T : Any> ReorderableList(
    items: MutableList<T>,
    onChanged: () -> Unit,
    icon: (T) -> ImageVector,
    title: @Composable (T) -> String,
    trailing: @Composable (T) -> Unit
) {
    val colors = LocalModaFoxColors.current
    val rowHeightPx = with(LocalDensity.current) { ReorderRowHeight.toPx() }
    var dragging by remember { mutableStateOf<T?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    Column {
        items.toList().forEach { item ->
            key(item) {
                val isDragging = dragging == item
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(ReorderRowHeight)
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffset else 0f
                            val lift = if (isDragging) 1.03f else 1f
                            scaleX = lift
                            scaleY = lift
                        }
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isDragging) colors.surface else colors.surfaceVariant)
                        .padding(start = 4.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .pointerInput(item) {
                                detectDragGestures(
                                    onDragStart = {
                                        dragging = item
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount.y
                                        val current = items.indexOf(item)
                                        val target = (current + (dragOffset / rowHeightPx).roundToInt()).coerceIn(0, items.lastIndex)
                                        if (current != -1 && target != current) {
                                            items.add(target, items.removeAt(current))
                                            dragOffset -= (target - current) * rowHeightPx
                                        }
                                    },
                                    onDragEnd = {
                                        dragging = null
                                        dragOffset = 0f
                                        onChanged()
                                    },
                                    onDragCancel = {
                                        dragging = null
                                        dragOffset = 0f
                                        onChanged()
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.DragIndicator,
                            contentDescription = stringResource(R.string.menu_customization_drag_handle_desc),
                            tint = colors.secondaryText,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon(item), contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        title(item),
                        color = colors.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
                    )
                    trailing(item)
                }
            }
        }
    }
}
