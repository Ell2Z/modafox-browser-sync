package org.modafox.browser.tabs

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.IncognitoIcon
import org.modafox.browser.ui.ModaFoxCheckbox
import org.modafox.browser.ui.FaviconCache
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.sign

private val IncognitoCardBackground = Color(0xFF26262C)
private val IncognitoOnCard = Color(0xFFEDEDF2)
private val IncognitoOnCardSecondary = Color(0xFFAEAEBB)
internal const val TabMenuCardAspectRatio = 0.78f
internal val IncognitoAccent = Color(0xFF9D8CF5)

internal data class TabMenuToast(
    val token: Long,
    val message: String,
    val isIncognito: Boolean = false,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
    val secondaryActionLabel: String? = null,
    val onSecondaryAction: (() -> Unit)? = null,
    val timeoutMs: Long = 4500L
)

internal data class TabMenuMetrics(
    val topBarHeight: Dp,
    val topIconButtonSize: Dp,
    val topSearchIconSize: Dp,
    val topOverflowIconSize: Dp,
    val modeSwitchHeight: Dp,
    val modeSwitchSegmentSize: Dp,
    val modeSwitchPadding: Dp,
    val modeSwitchOuterRadius: Dp,
    val modeSwitchInnerRadius: Dp,
    val countBoxSize: Dp,
    val incognitoIconSize: Dp,
    val bottomBarHorizontalPadding: Dp,
    val bottomBarTopPadding: Dp,
    val bottomBarBottomPadding: Dp,
    val bottomSideButtonSize: Dp,
    val bottomSideRadius: Dp,
    val bottomSideIconSize: Dp,
    val bottomFabSize: Dp,
    val bottomFabIconSize: Dp,
    val cardHeaderHeight: Dp,
    val cardFaviconOuterSize: Dp,
    val cardFaviconInnerSize: Dp,
    val cardCloseButtonSize: Dp,
    val cardCloseIconSize: Dp
)

internal fun tabMenuMetricsFor(screenWidth: Dp): TabMenuMetrics = when {
    screenWidth < 360.dp -> TabMenuMetrics(
        topBarHeight = 54.dp,
        topIconButtonSize = 44.dp,
        topSearchIconSize = 23.dp,
        topOverflowIconSize = 23.dp,
        modeSwitchHeight = 40.dp,
        modeSwitchSegmentSize = 34.dp,
        modeSwitchPadding = 3.dp,
        modeSwitchOuterRadius = 12.dp,
        modeSwitchInnerRadius = 9.dp,
        countBoxSize = 18.dp,
        incognitoIconSize = 17.dp,
        bottomBarHorizontalPadding = 16.dp,
        bottomBarTopPadding = 8.dp,
        bottomBarBottomPadding = 10.dp,
        bottomSideButtonSize = 40.dp,
        bottomSideRadius = 12.dp,
        bottomSideIconSize = 20.dp,
        bottomFabSize = 46.dp,
        bottomFabIconSize = 22.dp,
        cardHeaderHeight = 38.dp,
        cardFaviconOuterSize = 18.dp,
        cardFaviconInnerSize = 13.dp,
        cardCloseButtonSize = 36.dp,
        cardCloseIconSize = 15.dp
    )
    screenWidth >= 600.dp -> TabMenuMetrics(
        topBarHeight = 62.dp,
        topIconButtonSize = 52.dp,
        topSearchIconSize = 27.dp,
        topOverflowIconSize = 27.dp,
        modeSwitchHeight = 48.dp,
        modeSwitchSegmentSize = 42.dp,
        modeSwitchPadding = 3.dp,
        modeSwitchOuterRadius = 14.dp,
        modeSwitchInnerRadius = 11.dp,
        countBoxSize = 21.dp,
        incognitoIconSize = 20.dp,
        bottomBarHorizontalPadding = 28.dp,
        bottomBarTopPadding = 10.dp,
        bottomBarBottomPadding = 12.dp,
        bottomSideButtonSize = 48.dp,
        bottomSideRadius = 14.dp,
        bottomSideIconSize = 22.dp,
        bottomFabSize = 56.dp,
        bottomFabIconSize = 26.dp,
        cardHeaderHeight = 42.dp,
        cardFaviconOuterSize = 21.dp,
        cardFaviconInnerSize = 15.dp,
        cardCloseButtonSize = 40.dp,
        cardCloseIconSize = 17.dp
    )
    else -> TabMenuMetrics(
        topBarHeight = 56.dp,
        topIconButtonSize = 48.dp,
        topSearchIconSize = 25.dp,
        topOverflowIconSize = 25.dp,
        modeSwitchHeight = 44.dp,
        modeSwitchSegmentSize = 38.dp,
        modeSwitchPadding = 3.dp,
        modeSwitchOuterRadius = 13.dp,
        modeSwitchInnerRadius = 10.dp,
        countBoxSize = 20.dp,
        incognitoIconSize = 19.dp,
        bottomBarHorizontalPadding = 20.dp,
        bottomBarTopPadding = 8.dp,
        bottomBarBottomPadding = 10.dp,
        bottomSideButtonSize = 44.dp,
        bottomSideRadius = 13.dp,
        bottomSideIconSize = 21.dp,
        bottomFabSize = 50.dp,
        bottomFabIconSize = 24.dp,
        cardHeaderHeight = 40.dp,
        cardFaviconOuterSize = 19.dp,
        cardFaviconInnerSize = 14.dp,
        cardCloseButtonSize = 38.dp,
        cardCloseIconSize = 16.dp
    )
}

@Composable
internal fun TabMenuCard(
    preview: TabPreview,
    isActive: Boolean,
    thumbnail: Bitmap?,
    selectionMode: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onEnterSelection: () -> Unit,
    onToggleSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    metrics: TabMenuMetrics = tabMenuMetricsFor(400.dp),
    onToggleMute: () -> Unit = {},
    mergeHighlighted: Boolean = false,
    longPressDragModifier: Modifier? = null
) {
    val colors = LocalModaFoxColors.current
    val favicon = rememberTabFavicon(preview)
    val profile = rememberTabProfile(preview)
    val interactionSource = remember { MutableInteractionSource() }
    val pressScale = rememberTabPressScale(interactionSource, mergeHighlighted)
    val accentColor = if (preview.isIncognito) IncognitoAccent else colors.primary
    val onAccentColor = if (preview.isIncognito) Color.White else colors.onPrimary
    val inactiveHeaderBg = when {
        preview.isIncognito -> IncognitoCardBackground
        colors.isLight -> colors.addressBarColor
        else -> colors.cardBackground
    }
    val previewBg = when {
        preview.isIncognito -> Color(0xFF1A1A20)
        colors.isLight -> colors.surface
        else -> colors.cardBackground
    }
    val onCard = if (preview.isIncognito) IncognitoOnCard else colors.onSurface
    val onCardSecondary = if (preview.isIncognito) IncognitoOnCardSecondary else colors.secondaryText
    val domain = remember(preview.url) {
        if (preview.url.isBlank()) ""
        else runCatching { android.net.Uri.parse(preview.url).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: preview.url
    }

    val borderWidth by animateDpAsState(
        when {
            mergeHighlighted -> 3.dp
            isActive || selected -> 2.dp
            else -> 0.dp
        },
        label = "cardBorderWidth"
    )
    val borderColor by animateColorAsState(
        if (mergeHighlighted || isActive || selected) accentColor else Color.Transparent,
        tween(180),
        label = "cardBorderColor"
    )
    val headerBg by animateColorAsState(
        if (isActive) accentColor else inactiveHeaderBg,
        tween(180),
        label = "cardHeaderBg"
    )
    val headerTitleColor by animateColorAsState(
        if (isActive) onAccentColor else onCard,
        tween(180),
        label = "cardHeaderTitleColor"
    )
    val headerIconColor by animateColorAsState(
        if (isActive) onAccentColor.copy(alpha = 0.94f) else onCardSecondary,
        tween(180),
        label = "cardHeaderIconColor"
    )
    val cardShape = RoundedCornerShape(18.dp)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(TabMenuCardAspectRatio)
            .graphicsLayer {
                val s = pressScale.value
                scaleX = s
                scaleY = s
            }
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = { if (selectionMode) onToggleSelect() else onOpen() },
                onLongClick = if (longPressDragModifier == null) ({ if (!selectionMode) onEnterSelection() }) else null
            )
            .then(longPressDragModifier ?: Modifier),
        colors = CardDefaults.cardColors(containerColor = previewBg),
        border = if (borderWidth > 0.dp) BorderStroke(borderWidth, borderColor) else null,
        shape = cardShape
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(metrics.cardHeaderHeight)
                    .background(headerBg)
                    .padding(start = 10.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.6f),
                    exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.6f)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ModaFoxCheckbox(checked = selected, onCheckedChange = { onToggleSelect() }, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                    }
                }
                AnimatedVisibility(
                    visible = !selectionMode,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.6f),
                    exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.6f)
                ) {
                    if (favicon != null && !preview.isIncognito) {
                        val faviconBitmap = remember(favicon) { favicon.asImageBitmap() }
                        val faviconShape = RoundedCornerShape(6.dp)
                        Box(
                            Modifier
                                .size(metrics.cardFaviconOuterSize)
                                .clip(faviconShape)
                                .background(Color.White.copy(alpha = 0.92f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(faviconBitmap, contentDescription = null, modifier = Modifier.size(metrics.cardFaviconInnerSize))
                        }
                    } else if (preview.isIncognito) {
                        Icon(
                            org.modafox.browser.ui.IncognitoIcon,
                            contentDescription = null,
                            tint = if (isActive) onAccentColor else IncognitoAccent,
                            modifier = Modifier.size(17.dp)
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_tab_menu_globe),
                            contentDescription = null,
                            tint = if (isActive) onAccentColor else onCardSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                if (preview.isPinned) {
                    Icon(
                        Icons.Rounded.PushPin,
                        contentDescription = stringResource(R.string.tab_pinned),
                        tint = if (isActive) onAccentColor else accentColor,
                        modifier = Modifier.padding(start = 5.dp).size(12.dp)
                    )
                }
                Text(
                    preview.title.ifBlank { stringResource(R.string.new_tab) },
                    color = headerTitleColor,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp, end = 2.dp)
                )
                AnimatedVisibility(visible = !selectionMode, enter = fadeIn(tween(150)), exit = fadeOut(tween(120))) {
                    IconButton(onClick = onClose, modifier = Modifier.size(metrics.cardCloseButtonSize)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.close_tab),
                            tint = headerIconColor,
                            modifier = Modifier.size(metrics.cardCloseIconSize)
                        )
                    }
                }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(previewBg)
            ) {
                if (thumbnail != null && preview.url.isNotBlank()) {
                    val thumbBitmap = remember(thumbnail) { thumbnail.asImageBitmap() }
                    Image(
                        thumbBitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().alpha(if (preview.isSuspended && !isActive) 0.72f else 1f),
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        filterQuality = FilterQuality.Medium
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (preview.isIncognito) {
                            Icon(
                                org.modafox.browser.ui.IncognitoIcon,
                                contentDescription = null,
                                tint = onCardSecondary.copy(alpha = 0.34f),
                                modifier = Modifier.size(40.dp)
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_launcher_monochrome),
                                contentDescription = null,
                                tint = onCardSecondary.copy(alpha = 0.34f),
                                modifier = Modifier.size(66.dp)
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = domain.ifEmpty { stringResource(R.string.new_tab) },
                            color = onCardSecondary.copy(alpha = if (domain.isNotEmpty()) 0.6f else 0.52f),
                            fontSize = 11.sp,
                            fontWeight = if (domain.isEmpty()) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (preview.isSuspended && !isActive) {
                    Row(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(7.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Bedtime,
                            contentDescription = stringResource(R.string.tab_suspend_badge),
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            stringResource(R.string.tab_suspend_badge),
                            color = Color.White.copy(alpha = 0.92f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }

                if (profile != null) {
                    Row(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(Color.Black.copy(alpha = 0.62f))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(profile.color)))
                        Text(
                            profile.name,
                            color = Color.White,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 5.dp).widthIn(max = 90.dp)
                        )
                    }
                }

                val audio = preview.audio
                if (!selectionMode && audio != null && (audio.audible || audio.muted)) {
                    Box(
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f))
                            .clickable(onClick = onToggleMute),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (audio.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(if (audio.muted) R.string.tab_unmute_desc else R.string.tab_mute_desc),
                            tint = if (audio.muted) Color.White.copy(alpha = 0.7f) else accentColor,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberTabPressScale(interactionSource: MutableInteractionSource, mergeHighlighted: Boolean): androidx.compose.runtime.State<Float> {
    var pressed by remember { mutableStateOf(false) }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> pressed = true
                is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
            }
        }
    }
    return animateFloatAsState(
        when {
            mergeHighlighted -> 0.9f
            pressed -> 0.95f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.6f),
        label = "cardPressScale"
    )
}

@Composable
internal fun SwipeToCloseContainer(
    enabled: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var offset by remember { mutableFloatStateOf(0f) }
    var width by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val flingThreshold = with(LocalDensity.current) { 900.dp.toPx() }

    fun settleTo(target: Float, onSettled: (() -> Unit)? = null) {
        settleJob?.cancel()
        settleJob = scope.launch {
            animate(offset, target, animationSpec = if (target == 0f) spring(dampingRatio = 0.7f) else tween(160)) { value, _ -> offset = value }
            if (onSettled != null) {
                onSettled()
                delay(600)
                offset = 0f
            }
        }
    }

    LaunchedEffect(enabled) {
        if (!enabled && offset != 0f) settleTo(0f)
    }

    val draggableState = rememberDraggableState { delta -> offset += delta }
    Box(
        modifier
            .onSizeChanged { width = it.width }
            .graphicsLayer {
                translationX = offset
                alpha = if (width > 0) (1f - abs(offset) / width).coerceIn(0f, 1f) else 1f
            }
            .draggable(
                state = draggableState,
                orientation = Orientation.Horizontal,
                enabled = enabled,
                onDragStarted = { settleJob?.cancel() },
                onDragStopped = { velocity ->
                    val direction = if (offset != 0f) sign(offset) else sign(velocity)
                    val flung = abs(velocity) > flingThreshold && sign(velocity) == direction
                    if (width > 0 && direction != 0f && (abs(offset) > width * 0.4f || flung)) {
                        settleTo(direction * width, onClose)
                    } else {
                        settleTo(0f)
                    }
                }
            )
    ) {
        content()
    }
}

@Composable
private fun rememberTabProfile(preview: TabPreview): org.modafox.browser.profiles.BrowserProfile? {
    val appContext = LocalContext.current
    return remember(preview.profileId) {
        if (preview.profileId == org.modafox.browser.profiles.WebProfiles.DEFAULT_ID) null
        else org.modafox.browser.profiles.ProfileRepository.get(appContext, preview.profileId)
    }
}

@Composable
internal fun TabMenuSectionHeader(isIncognitoSection: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    Row(
        modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp, start = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isIncognitoSection) {
            Icon(
                org.modafox.browser.ui.IncognitoIcon,
                contentDescription = null,
                tint = IncognitoAccent,
                modifier = Modifier.size(14.dp)
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_tab_menu_globe),
                contentDescription = null,
                tint = colors.secondaryText,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            stringResource(if (isIncognitoSection) R.string.tabs_section_incognito else R.string.tabs_section_normal),
            color = if (isIncognitoSection) IncognitoAccent else colors.secondaryText,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}

@Composable
internal fun TabModeSwitch(
    normalCount: Int,
    incognitoCount: Int,
    selectedIncognito: Boolean,
    onSelectMode: (Boolean) -> Unit,
    metrics: TabMenuMetrics,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val normalBg by animateColorAsState(if (!selectedIncognito) colors.primary else Color.Transparent, tween(180), label = "normalSegBg")
    val normalTint by animateColorAsState(if (!selectedIncognito) colors.onPrimary else colors.secondaryText, tween(180), label = "normalSegTint")
    val incogBg by animateColorAsState(if (selectedIncognito) IncognitoAccent else Color.Transparent, tween(180), label = "incogSegBg")
    val incogTint by animateColorAsState(if (selectedIncognito) Color.White else colors.secondaryText, tween(180), label = "incogSegTint")
    val outerShape = RoundedCornerShape(metrics.modeSwitchOuterRadius)
    val segmentShape = RoundedCornerShape(metrics.modeSwitchInnerRadius)

    Row(
        modifier = modifier
            .height(metrics.modeSwitchHeight)
            .clip(outerShape)
            .background(colors.cardBackground)
            .padding(metrics.modeSwitchPadding),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(metrics.modeSwitchSegmentSize)
                .clip(segmentShape)
                .background(normalBg)
                .clickable { onSelectMode(false) },
            contentAlignment = Alignment.Center
        ) {
            TabCountBoxIcon(count = normalCount, size = metrics.countBoxSize, tint = normalTint)
        }
        Box(
            Modifier
                .size(metrics.modeSwitchSegmentSize)
                .clip(segmentShape)
                .background(incogBg)
                .clickable { onSelectMode(true) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                org.modafox.browser.ui.IncognitoIcon,
                contentDescription = stringResource(R.string.incognito),
                tint = incogTint,
                modifier = Modifier.size(metrics.incognitoIconSize)
            )
            if (incognitoCount > 0) {
                val incogLabel = if (incognitoCount > 99) "∞" else incognitoCount.toString()
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 2.dp, end = 2.dp)
                        .defaultMinSize(minWidth = 14.dp, minHeight = 14.dp)
                        .clip(CircleShape)
                        .background(if (selectedIncognito) Color.Black.copy(alpha = 0.28f) else IncognitoAccent)
                        .padding(horizontal = 3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = incogLabel,
                        color = Color.White,
                        fontSize = 8.5.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        style = LocalTextStyle.current.copy(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun TabCountBoxIcon(count: Int, size: Dp, tint: Color) {
    val label = if (count > 99) "∞" else count.toString()
    val fixedFontSize = with(LocalDensity.current) { (if (label.length >= 2) 9.5.dp else 11.dp).toSp() }
    Box(
        Modifier
            .size(size)
            .border(1.6.dp, tint, RoundedCornerShape(5.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = tint,
            fontSize = fixedFontSize,
            lineHeight = fixedFontSize,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            style = LocalTextStyle.current.copy(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
        )
    }
}

@Composable
internal fun TabMenuBottomBar(
    isIncognitoMode: Boolean,
    canCloseAll: Boolean,
    onDeleteBrowsingData: () -> Unit,
    onNewTab: () -> Unit,
    onCloseAll: () -> Unit,
    metrics: TabMenuMetrics,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val fabBg by animateColorAsState(if (isIncognitoMode) IncognitoAccent else colors.primary, tween(180), label = "tabFabBg")
    val fabContent by animateColorAsState(if (isIncognitoMode) Color.White else colors.onPrimary, tween(180), label = "tabFabContent")
    val sideShape = RoundedCornerShape(metrics.bottomSideRadius)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = metrics.bottomBarHorizontalPadding,
                end = metrics.bottomBarHorizontalPadding,
                top = metrics.bottomBarTopPadding,
                bottom = metrics.bottomBarBottomPadding
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onDeleteBrowsingData,
            shape = sideShape,
            color = colors.cardBackground,
            modifier = Modifier.size(metrics.bottomSideButtonSize)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_menu_trash),
                    contentDescription = stringResource(R.string.delete_data_title),
                    tint = colors.onSurface,
                    modifier = Modifier.size(metrics.bottomSideIconSize)
                )
            }
        }

        Surface(
            onClick = onNewTab,
            shape = CircleShape,
            color = fabBg,
            shadowElevation = 4.dp,
            modifier = Modifier.size(metrics.bottomFabSize)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = stringResource(if (isIncognitoMode) R.string.new_incognito_tab else R.string.new_tab),
                    tint = fabContent,
                    modifier = Modifier.size(metrics.bottomFabIconSize)
                )
            }
        }

        Surface(
            onClick = onCloseAll,
            enabled = canCloseAll,
            shape = sideShape,
            color = colors.cardBackground,
            modifier = Modifier.size(metrics.bottomSideButtonSize).alpha(if (canCloseAll) 1f else 0.42f)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_tab_menu_close_all),
                    contentDescription = stringResource(R.string.tab_menu_close_all_tabs),
                    tint = colors.onSurface,
                    modifier = Modifier.size(metrics.bottomSideIconSize)
                )
            }
        }
    }
}

@Composable
internal fun TabMenuEmptyState(isIncognito: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    Column(
        modifier = modifier.padding(horizontal = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isIncognito) {
            Icon(
                org.modafox.browser.ui.IncognitoIcon,
                contentDescription = null,
                tint = IncognitoAccent.copy(alpha = 0.48f),
                modifier = Modifier.size(56.dp)
            )
            Spacer(Modifier.height(14.dp))
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_launcher_monochrome),
                contentDescription = null,
                tint = colors.secondaryText.copy(alpha = 0.35f),
                modifier = Modifier.size(92.dp)
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            text = stringResource(if (isIncognito) R.string.incognito else R.string.no_tabs_open),
            color = colors.onSurface,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(if (isIncognito) R.string.home_incognito_message else R.string.tap_plus_to_open_tab),
            color = colors.secondaryText,
            fontSize = 14.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun TabMenuToastHost(
    toast: TabMenuToast?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    var lastToast by remember { mutableStateOf(toast) }
    if (toast != null) lastToast = toast

    AnimatedVisibility(
        visible = toast != null,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(180)),
        modifier = modifier
            .widthIn(max = 600.dp)
            .fillMaxWidth()
    ) {
        val current = lastToast ?: return@AnimatedVisibility
        val isIncognitoAccent = current.isIncognito
        val accent = if (isIncognitoAccent) IncognitoAccent else colors.primary
        val containerColor = if (isIncognitoAccent) IncognitoCardBackground else colors.popupBackground
        val contentColor = if (isIncognitoAccent) IncognitoOnCard else colors.popupText
        val borderColor = if (isIncognitoAccent) IncognitoAccent.copy(alpha = 0.32f) else colors.popupStroke
        key(current.token) {
            SwipeToCloseContainer(
                enabled = toast != null,
                onClose = onDismiss
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = containerColor,
                    border = BorderStroke(1.dp, borderColor),
                    shadowElevation = 8.dp,
                    tonalElevation = 0.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.14f))
                        ) {
                            Icon(
                                imageVector = if (isIncognitoAccent) IncognitoIcon else Icons.Rounded.Tab,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        Text(
                            text = current.message,
                            color = contentColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp, end = 6.dp)
                        )

                        if (current.secondaryActionLabel != null || current.actionLabel != null) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                current.secondaryActionLabel?.let { secLabel ->
                                    TabMenuToastActionButton(
                                        label = secLabel,
                                        accent = accent,
                                        tonal = false,
                                        onClick = {
                                            val action = current.onSecondaryAction
                                            onDismiss()
                                            action?.invoke()
                                        }
                                    )
                                }
                                current.actionLabel?.let { actLabel ->
                                    TabMenuToastActionButton(
                                        label = actLabel,
                                        accent = accent,
                                        tonal = true,
                                        leadingIcon = Icons.AutoMirrored.Filled.Undo,
                                        onClick = {
                                            val action = current.onAction
                                            onDismiss()
                                            action?.invoke()
                                        }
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
private fun TabMenuToastActionButton(
    label: String,
    accent: Color,
    tonal: Boolean,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(CircleShape)
            .then(if (tonal) Modifier.background(accent.copy(alpha = 0.14f)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = if (tonal) 12.dp else 10.dp, vertical = 7.dp)
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = label,
            color = accent,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun rememberTabThumbnail(tab: TabPreview): Bitmap? {
    val context = LocalContext.current
    val thumbnail by produceState(
        if (tab.url.isBlank()) null else TabThumbnailCache.peek(tab.id),
        tab.id,
        tab.url
    ) {
        if (tab.url.isNotBlank() && value == null) {
            value = withContext(Dispatchers.IO) { TabThumbnailCache.get(context, tab.id) }
        }
    }
    return thumbnail
}

@Composable
internal fun rememberTabFavicon(tab: TabPreview): Bitmap? {
    val context = LocalContext.current
    var bitmap by remember(tab.url, tab.isIncognito) { mutableStateOf<Bitmap?>(null) }
    var sharp by remember(tab.url, tab.isIncognito) {
        mutableStateOf(if (tab.isIncognito) null else org.modafox.browser.ui.SharpFavicon.cached(tab.url))
    }
    LaunchedEffect(tab.url, tab.isIncognito) {
        val faviconUrl = FaviconCache.faviconUrlFor(tab.url)
        if (faviconUrl.isEmpty()) return@LaunchedEffect
        if (tab.isIncognito) {
            FaviconCache.loadMemoryOnly(context, faviconUrl) { bmp -> bitmap = bmp }
        } else {
            FaviconCache.load(context, faviconUrl) { bmp -> bitmap = bmp }
        }
    }
    LaunchedEffect(tab.url, tab.isIncognito) {
        if (!tab.isIncognito && sharp == null) sharp = org.modafox.browser.ui.SharpFavicon.load(context, tab.url)
    }
    return org.modafox.browser.ui.SharpFavicon.pick(bitmap, sharp)
}

@Composable
internal fun CloseAllTabsDialog(
    count: Int,
    isIncognito: Boolean,
    hideStatusBar: Boolean,
    hideSystemNavigation: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val accent = if (isIncognito) IncognitoAccent else colors.primary
    val accentOnColor = if (isIncognito) Color.White else colors.onPrimary

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        org.modafox.browser.ui.ModaFoxDialogStatusBarEffect(hideStatusBar, hideSystemNavigation)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .widthIn(max = 360.dp),
            shape = RoundedCornerShape(28.dp),
            color = colors.popupBackground,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 24.dp, height = 19.dp)
                            .border(1.9.dp, accent, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(
                        if (isIncognito) R.string.tab_menu_close_all_incognito_confirm_title
                        else R.string.tab_menu_close_all_confirm_title
                    ),
                    color = colors.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 18.dp)
                )

                Text(
                    text = androidx.compose.ui.res.pluralStringResource(
                        if (isIncognito) R.plurals.tab_menu_close_all_incognito_confirm_message
                        else R.plurals.tab_menu_close_all_confirm_message,
                        count
                    ),
                    color = colors.secondaryText,
                    fontSize = 14.5.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp)
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceVariant,
                    modifier = Modifier.padding(top = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Layers,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = androidx.compose.ui.res.pluralStringResource(
                                if (isIncognito) R.plurals.tab_menu_close_all_incognito_count_badge
                                else R.plurals.tab_menu_close_all_count_badge,
                                count,
                                count
                            ),
                            color = colors.onSurface,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        onClick = onDismiss,
                        shape = CircleShape,
                        color = colors.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                color = colors.onSurface,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }

                    Surface(
                        onClick = {
                            onDismiss()
                            onConfirm()
                        },
                        shape = CircleShape,
                        color = accent,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.tab_menu_close_all_confirm_action),
                                color = accentOnColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
