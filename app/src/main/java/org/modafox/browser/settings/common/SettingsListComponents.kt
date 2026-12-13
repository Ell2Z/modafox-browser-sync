package org.modafox.browser.settings.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.modafox.browser.ui.rememberMaxContentWidth
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.ui.theme.ModaFoxColors

@Composable
fun SettingsScreenScaffold(
    overlay: @Composable () -> Unit = {},
    header: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalModaFoxColors.current
    Surface(color = colors.background, modifier = Modifier.fillMaxSize()) {
        val maxContentWidth = rememberMaxContentWidth(LocalContext.current)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            CompositionLocalProvider(LocalSettingsDividerInset provides SettingsRowDividerInset) {
                if (header == null) {
                    Column(
                        Modifier
                            .then(if (maxContentWidth != null) Modifier.widthIn(max = maxContentWidth) else Modifier.fillMaxWidth())
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding()
                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                        content = content
                    )
                } else {
                    Column(
                        Modifier
                            .then(if (maxContentWidth != null) Modifier.widthIn(max = maxContentWidth) else Modifier.fillMaxWidth())
                            .fillMaxHeight()
                            .navigationBarsPadding()
                    ) {
                        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) { header() }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                            content = content
                        )
                    }
                }
            }
        }
        overlay()
    }
}

val ModaFoxColors.dialogSectionBackground: Color
    get() = lerp(popupBackground, Color.White, 0.08f)

val SettingsRowDividerInset = 68.dp

val LocalSettingsDividerInset = compositionLocalOf { 0.dp }

@Composable
fun SettingsSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        color = LocalModaFoxColors.current.secondaryText,
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.75.sp,
        modifier = modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp)
    )
}

@Composable
fun SettingsIconTile(icon: ImageVector, colors: ModaFoxColors, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(38.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(colors.primary.copy(alpha = 0.11f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun SettingsChevron(colors: ModaFoxColors = LocalModaFoxColors.current) {
    Icon(
        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = colors.secondaryText.copy(alpha = 0.6f),
        modifier = Modifier.size(20.dp)
    )
}

@Composable
fun SettingsSection(
    background: Color,
    modifier: Modifier = Modifier,
    elevation: Dp = 0.dp,
    bottomSpacing: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = LocalModaFoxColors.current
    Card(
        modifier.fillMaxWidth().padding(bottom = bottomSpacing),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = background),
        border = if (background == colors.background) BorderStroke(1.dp, colors.divider.copy(alpha = 0.45f)) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = elevation)
    ) {
        Column(content = content)
    }
}

@Composable
fun RowDivider(color: Color) {
    val inset = LocalSettingsDividerInset.current
    if (inset > 0.dp) {
        Box(Modifier.fillMaxWidth().padding(start = inset, end = 16.dp).height(1.dp).background(color.copy(alpha = color.alpha * 0.55f)))
    } else {
        Box(Modifier.fillMaxWidth().height(1.dp).background(color.copy(alpha = color.alpha * 0.7f)))
    }
}

class SettingsSearchTarget(val title: String) {
    var consumed = false
}

val LocalSettingsSearchTarget = compositionLocalOf<SettingsSearchTarget?> { null }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.settingsSearchHighlight(title: String, highlightColor: Color): Modifier {
    val target = LocalSettingsSearchTarget.current
    val requester = remember { BringIntoViewRequester() }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(target) {
        if (target != null && !target.consumed && target.title == title) {
            target.consumed = true
            delay(350)
            requester.bringIntoView()
            flash.snapTo(1f)
            flash.animateTo(0f, tween(durationMillis = 1600))
        }
    }
    return this
        .bringIntoViewRequester(requester)
        .drawBehind { drawRect(highlightColor.copy(alpha = 0.22f * flash.value)) }
}

@Composable
fun SettingsRow(
    icon: ImageVector,
    title: String,
    summary: String,
    colors: ModaFoxColors,
    onClick: () -> Unit,
    enabled: Boolean = true,
    selected: Boolean = false,
    showChevron: Boolean = false,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .settingsSearchHighlight(title, colors.primary)
            .then(if (selected) Modifier.background(colors.primary.copy(alpha = 0.12f)) else Modifier)
            .clickable(onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 64.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SettingsIconTile(icon, colors)
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
            Text(title, color = colors.onSurface, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
            if (summary.isNotEmpty()) {
                Text(summary, color = colors.secondaryText, fontSize = 13.sp, lineHeight = 17.5.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (trailing != null) {
            trailing()
        } else if (showChevron) {
            SettingsChevron(colors)
        }
    }
}

@Composable
fun CollapsibleSettingsSection(
    icon: ImageVector,
    title: String,
    summary: String,
    colors: ModaFoxColors = LocalModaFoxColors.current,
    searchTitles: Set<String> = emptySet(),
    bottomSpacing: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val searchTarget = LocalSettingsSearchTarget.current
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(searchTarget) {
        if (searchTarget != null && !searchTarget.consumed && searchTarget.title in searchTitles) {
            expanded = true
        }
    }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(200), label = "collapsibleChevron")

    SettingsSection(colors.cardBackground, bottomSpacing = bottomSpacing) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .heightIn(min = 64.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SettingsIconTile(icon, colors)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 10.dp)) {
                Text(title, color = colors.onSurface, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
                if (summary.isNotEmpty()) {
                    Text(summary, color = colors.secondaryText, fontSize = 13.sp, lineHeight = 17.5.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(22.dp).rotate(rotation)
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
        ) {
            Column {
                RowDivider(colors.divider)
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsStatusBanner(
    icon: ImageVector,
    title: String,
    pills: List<String>,
    colors: ModaFoxColors = LocalModaFoxColors.current,
    bottomSpacing: Dp = 18.dp
) {
    Card(
        Modifier.fillMaxWidth().padding(bottom = bottomSpacing),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = colors.primary.copy(alpha = 0.09f)),
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.22f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = colors.primary, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(title, color = colors.onSurface, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                if (pills.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        pills.forEach { label ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.cardBackground)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(label, color = colors.onSurface, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}
