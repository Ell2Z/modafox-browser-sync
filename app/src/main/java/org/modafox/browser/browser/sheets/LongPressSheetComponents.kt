package org.modafox.browser.browser.sheets

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.ui.theme.LocalModaFoxColors

internal val LongPressCardCorner = 20.dp
private val LongPressInnerCorner = 4.dp
internal val LongPressGroupShape = RoundedCornerShape(LongPressCardCorner)
private val LongPressInnerShape = RoundedCornerShape(LongPressInnerCorner)
internal val LongPressSheetShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)

internal val LongPressContentMaxWidth = 480.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LongPressSheetDragHandle() {
    val colors = LocalModaFoxColors.current
    BottomSheetDefaults.DragHandle(color = colors.secondaryText.copy(alpha = 0.4f))
}

internal data class LongPressQuickAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit
)

@Composable
internal fun LongPressSheetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(LongPressGroupShape),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content
    )
}

@Composable
internal fun LongPressQuickActionRow(
    actions: List<LongPressQuickAction>,
    modifier: Modifier = Modifier
) {
    if (actions.isEmpty()) return
    val colors = LocalModaFoxColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(LongPressGroupShape),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        actions.forEach { action ->
            Surface(
                color = colors.cardBackground,
                shape = LongPressInnerShape,
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = action.onClick)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 11.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = action.icon,
                        contentDescription = action.label,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = action.label,
                        color = colors.onSurface,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
internal fun LongPressModeSwitcher(
    linkLabel: String,
    imageLabel: String,
    showImage: Boolean,
    onSelectImage: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val pillShape = RoundedCornerShape(16.dp)
    Surface(
        color = colors.cardBackground,
        shape = LongPressGroupShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SwitcherSegment(
                icon = Icons.Filled.Link,
                label = linkLabel,
                selected = !showImage,
                shape = pillShape,
                onClick = { onSelectImage(false) },
                modifier = Modifier.weight(1f)
            )
            SwitcherSegment(
                icon = Icons.Filled.Image,
                label = imageLabel,
                selected = showImage,
                shape = pillShape,
                onClick = { onSelectImage(true) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SwitcherSegment(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val bg by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.16f) else Color.Transparent,
        animationSpec = tween(160),
        label = "lp_switcher_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.secondaryText,
        animationSpec = tween(160),
        label = "lp_switcher_fg"
    )
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .background(bg)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = fg,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun LongPressFaviconChip(
    favicon: Bitmap?,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val chipShape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(chipShape)
            .background(colors.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        if (favicon != null) {
            val bitmap = remember(favicon) { favicon.asImageBitmap() }
            Image(bitmap, contentDescription = null, modifier = Modifier.size(22.dp))
        } else {
            Icon(Icons.Filled.Link, contentDescription = null, tint = colors.iconTint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun LongPressActionRow(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Surface(
        color = colors.cardBackground,
        shape = LongPressInnerShape,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(18.dp))
            }
            Text(
                text = text,
                color = colors.onSurface,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 12.dp)
            )
        }
    }
}
