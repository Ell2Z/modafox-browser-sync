package org.modafox.browser.browser.video

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ClosedCaptionOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.MainUiState
import org.modafox.browser.browser.delegates.downloadPlayingVideo
import org.modafox.browser.browser.delegates.enterVideoTakeover
import org.modafox.browser.browser.delegates.isYouTubeUrl
import org.modafox.browser.mediacapture.MediaCaptureStore
import org.modafox.browser.mediacapture.formatMediaPreviewClock
import org.modafox.browser.ui.status.formatCompactCount
import org.modafox.browser.ui.theme.LocalModaFoxColors
import kotlinx.coroutines.delay
import java.text.NumberFormat
import kotlin.math.abs
import kotlin.math.roundToInt
import org.modafox.browser.util.runQuietly

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)

private enum class VideoPanel { SPEED, FIT, QUALITY, AUDIO, SUBTITLES, PLAYLIST }

private sealed interface PlayerFeedback {
    data class Skip(val forward: Boolean, val text: String) : PlayerFeedback
    data class Level(val icon: ImageVector, val text: String, val fraction: Float) : PlayerFeedback
    data class Seek(val text: String) : PlayerFeedback
    data class Switch(val next: Boolean, val text: String) : PlayerFeedback
    data class Fit(val text: String) : PlayerFeedback
}

private fun formatRate(rate: Float): String =
    NumberFormat.getInstance().apply { maximumFractionDigits = 2 }.format(rate)

private val FloatingPillShape = RoundedCornerShape(50)

@Composable
internal fun VideoFloatingBar(activity: MainActivity, state: MainUiState) {
    val video = state.video
    val liveCandidate = video.candidate?.takeIf { it.tabId == state.activeTabId }
    var renderCandidate by remember { mutableStateOf<VideoCandidate?>(null) }
    LaunchedEffect(state.activeTabId) { renderCandidate = null }
    LaunchedEffect(liveCandidate) {
        if (liveCandidate != null) {
            renderCandidate = liveCandidate
        } else if (renderCandidate != null) {
            delay(320)
            renderCandidate = null
        }
    }
    val candidate = liveCandidate ?: renderCandidate
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    var barSize by remember { mutableStateOf(IntSize.Zero) }
    var savedFraction by remember { mutableStateOf(VideoPlayerSettings.savedFloatingPosition(activity)) }
    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableStateOf<Offset?>(null) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var autoHidden by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned {
                val p = it.positionInWindow()
                origin = IntOffset(p.x.roundToInt(), p.y.roundToInt())
                bounds = it.size
            }
    ) {
        if (candidate == null || bounds.width == 0 || bounds.height == 0) return@Box
        val margin = with(density) { 8.dp.roundToPx() }
        val minX = margin.toFloat()
        val maxX = (bounds.width - barSize.width - margin).coerceAtLeast(margin).toFloat()
        val minY = (state.contentPaddingTopPx + margin).toFloat()
        val maxY = (bounds.height - state.contentPaddingBottomPx - barSize.height - margin)
            .coerceAtLeast(state.contentPaddingTopPx + margin)
            .toFloat()

        val left = candidate.left - origin.x
        val top = candidate.top - origin.y
        val right = candidate.right - origin.x
        val bottom = candidate.bottom - origin.y
        val defaultBottomReserve = if (savedFraction == null && (bottom - top) >= with(density) { 140.dp.roundToPx() }) {
            with(density) { 56.dp.roundToPx() }
        } else {
            0
        }
        val anchorMinX = maxOf((left + margin).toFloat(), minX)
        val anchorMaxX = minOf((right - barSize.width - margin).toFloat(), maxX)
        val anchorMinY = maxOf((top + margin).toFloat(), minY)
        val anchorMaxY = minOf((bottom - barSize.height - margin - defaultBottomReserve).toFloat(), maxY)
        val fitsAnchor = anchorMaxX >= anchorMinX && anchorMaxY >= anchorMinY

        val activeDrag = dragPos
        val saved = savedFraction
        val x: Int
        val y: Int
        if (activeDrag != null) {
            x = activeDrag.x.coerceIn(minX, maxX).roundToInt()
            y = activeDrag.y.coerceIn(minY, maxY).roundToInt()
        } else if (saved != null) {
            val (fx, fy) = saved
            x = (minX + fx * (maxX - minX)).roundToInt().coerceIn(minX.roundToInt(), maxX.roundToInt())
            y = (minY + fy * (maxY - minY)).roundToInt().coerceIn(minY.roundToInt(), maxY.roundToInt())
        } else {
            x = anchorMaxX.coerceAtLeast(anchorMinX).roundToInt().coerceIn(minX.roundToInt(), maxX.roundToInt())
            y = anchorMaxY.coerceAtLeast(anchorMinY).roundToInt().coerceIn(minY.roundToInt(), maxY.roundToInt())
        }

        val inView = liveCandidate != null && (fitsAnchor || activeDrag != null) && !state.isFullscreen
        LaunchedEffect(
            liveCandidate?.id,
            inView,
            dragging,
            interactionTick,
            video.floatingWakeTick
        ) {
            autoHidden = false
            if (inView && !dragging) {
                delay(3500L)
                autoHidden = true
            }
        }
        val shouldShow = inView && !autoHidden

        val latestX by rememberUpdatedState(x.toFloat())
        val latestY by rememberUpdatedState(y.toFloat())
        val latestMinX by rememberUpdatedState(minX)
        val latestMaxX by rememberUpdatedState(maxX)
        val latestMinY by rememberUpdatedState(minY)
        val latestMaxY by rememberUpdatedState(maxY)

        val candidateTabId = candidate.tabId
        val mediaItems by if (state.isMediaCaptureEnabled && candidateTabId != null) {
            MediaCaptureStore.observe(candidateTabId).collectAsState()
        } else {
            remember { mutableStateOf(emptyList()) }
        }
        val mediaCaptureCount = mediaItems.size
        LaunchedEffect(candidate.id, candidateTabId, state.isMediaCaptureEnabled) {
            if (state.isMediaCaptureEnabled && mediaCaptureCount == 0 && candidateTabId != null) {
                activity.tabManager.tabs.firstOrNull { it.id == candidateTabId }?.webView?.rescanMedia()
            }
        }
        val activeUrl = remember(candidate.id, candidateTabId, state.addressBarTextTop, state.isPageLoading) {
            activity.tabManager.tabs.firstOrNull { it.id == candidateTabId }?.webView?.url.orEmpty()
        }
        val showDownload = state.isMediaCaptureEnabled && (mediaCaptureCount > 0 || isYouTubeUrl(activeUrl))
        val dragElevation = animateFloatAsState(if (dragging) 12f else 6f, label = "vt_bar_elev")
        val dragScale = animateFloatAsState(if (dragging) 1.03f else 1f, label = "vt_bar_scale")

        AnimatedVisibility(
            visible = shouldShow,
            enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.92f),
            exit = fadeOut(tween(280)) + scaleOut(tween(280), targetScale = 0.94f),
            modifier = Modifier.offset { IntOffset(x, y) }
        ) {
            Surface(
                color = colors.popupBackground.copy(alpha = 0.94f),
                shape = FloatingPillShape,
                modifier = Modifier
                    .graphicsLayer {
                        val s = dragScale.value
                        scaleX = s
                        scaleY = s
                        shadowElevation = dragElevation.value.dp.toPx()
                        shape = FloatingPillShape
                        clip = false
                    }
                    .onSizeChanged { barSize = it }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            interactionTick++
                            val anchor = down.position
                            var curX = latestX
                            var curY = latestY
                            val dragStart = awaitTouchSlopOrCancellation(down.id) { change, _ ->
                                change.consume()
                                dragging = true
                                curX = (curX + (change.position.x - anchor.x)).coerceIn(latestMinX, latestMaxX)
                                curY = (curY + (change.position.y - anchor.y)).coerceIn(latestMinY, latestMaxY)
                                dragPos = Offset(curX, curY)
                            }
                            if (dragStart != null) {
                                try {
                                    drag(dragStart.id) { change ->
                                        change.consume()
                                        curX = (curX + (change.position.x - anchor.x)).coerceIn(latestMinX, latestMaxX)
                                        curY = (curY + (change.position.y - anchor.y)).coerceIn(latestMinY, latestMaxY)
                                        dragPos = Offset(curX, curY)
                                    }
                                    val spanX = (latestMaxX - latestMinX).coerceAtLeast(1f)
                                    val spanY = (latestMaxY - latestMinY).coerceAtLeast(1f)
                                    val fx = ((curX - latestMinX) / spanX).coerceIn(0f, 1f)
                                    val fy = ((curY - latestMinY) / spanY).coerceIn(0f, 1f)
                                    savedFraction = fx to fy
                                    VideoPlayerSettings.saveFloatingPosition(activity, fx, fy)
                                } finally {
                                    dragPos = null
                                    dragging = false
                                }
                            }
                        }
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(start = 6.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                ) {
                    Icon(
                        Icons.Filled.DragIndicator,
                        contentDescription = null,
                        tint = colors.iconTint.copy(alpha = if (dragging) 0.9f else 0.45f),
                        modifier = Modifier
                            .padding(start = 2.dp, end = 2.dp)
                            .size(16.dp)
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        savedFraction = null
                                        dragPos = null
                                        VideoPlayerSettings.clearFloatingPosition(activity)
                                        interactionTick++
                                    }
                                )
                            }
                    )
                    AnimatedVisibility(
                        visible = showDownload,
                        enter = expandHorizontally(tween(180)) + fadeIn(tween(150)),
                        exit = shrinkHorizontally(tween(150)) + fadeOut(tween(120))
                    ) {
                        MediaDownloadPillButton(
                            count = mediaCaptureCount,
                            fillColor = colors.primary.copy(alpha = 0.14f),
                            iconTint = colors.primary,
                            badgeBorderColor = colors.popupBackground,
                            touchSize = 36.dp,
                            wellSize = 34.dp,
                            iconSize = 19.dp,
                            onClick = {
                                interactionTick++
                                activity.downloadPlayingVideo()
                            }
                        )
                    }
                    if (activity.canEnterVideoPip()) {
                        FloatingPillIconButton(
                            icon = Icons.Filled.PictureInPictureAlt,
                            contentDescription = stringResource(R.string.video_player_popup),
                            tint = colors.iconTint,
                            iconSize = 19.dp
                        ) {
                            interactionTick++
                            activity.enterVideoTakeover(pip = true)
                        }
                    }
                    FloatingPillIconButton(
                        icon = Icons.Filled.Fullscreen,
                        contentDescription = stringResource(R.string.video_player_fullscreen),
                        tint = colors.iconTint,
                        iconSize = 21.dp
                    ) {
                        interactionTick++
                        activity.enterVideoTakeover(pip = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatingPillIconButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    iconSize: Dp = 20.dp,
    touchSize: Dp = 36.dp,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(touchSize)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(iconSize))
    }
}

/** Accent circular download button with an optional compact stream count badge. */
@Composable
private fun MediaDownloadPillButton(
    count: Int,
    fillColor: Color,
    iconTint: Color,
    badgeBorderColor: Color,
    touchSize: Dp,
    wellSize: Dp,
    iconSize: Dp = 20.dp,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val downloadLabel = stringResource(R.string.media_capture_download)
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(touchSize)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(wellSize)
                .clip(CircleShape)
                .background(fillColor)
                .clickable(role = Role.Button, onClickLabel = downloadLabel, onClick = onClick)
        ) {
            Icon(
                Icons.Filled.Download,
                contentDescription = downloadLabel,
                tint = iconTint,
                modifier = Modifier.size(iconSize)
            )
        }
        if (count > 1) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 1.dp, y = (-1).dp)
                    .defaultMinSize(minWidth = 15.dp)
                    .height(15.dp)
                    .clip(RoundedCornerShape(7.5.dp))
                    .background(colors.primary)
                    .border(1.5.dp, badgeBorderColor, RoundedCornerShape(7.5.dp))
                    .padding(horizontal = 3.dp)
            ) {
                Text(
                    text = formatCompactCount(count.toLong()),
                    color = colors.onPrimary,
                    fontSize = 8.5.sp,
                    lineHeight = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
                )
            }
        }
    }
}

@Composable
internal fun VideoPlayerOverlay(
    video: VideoUiState,
    controller: VideoPlayerController,
    onControlsVisibilityChanged: (Boolean) -> Unit = {},
    onPanelOpenChanged: (Boolean) -> Unit = {}
) {
    VideoPlayerOverlayContent(video, controller, onControlsVisibilityChanged, onPanelOpenChanged)
}

@Composable
private fun VideoPlayerOverlayContent(
    video: VideoUiState,
    controller: VideoPlayerController,
    onControlsVisibilityChanged: (Boolean) -> Unit,
    onPanelOpenChanged: (Boolean) -> Unit
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val isLargeScreen = config.smallestScreenWidthDp >= 600 || config.screenWidthDp >= 840
    val topBtnSize = if (isLargeScreen) 44.dp else 40.dp
    val bottomBtnSize = if (isLargeScreen) 42.dp else 38.dp
    val skipBtnSize = if (isLargeScreen) 56.dp else 48.dp
    val skipIconSize = if (isLargeScreen) 30.dp else 26.dp
    val playBtnSize = if (isLargeScreen) 76.dp else 64.dp
    val playIconSize = if (isLargeScreen) 42.dp else 36.dp
    val centerGap = if (isLargeScreen) 48.dp else 32.dp
    val barHorizPad = if (isLargeScreen) 24.dp else 14.dp
    val skipChipPad = if (isLargeScreen) maxOf(84.dp, (config.screenWidthDp * 0.16f).dp) else 84.dp
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val skip = VideoPlayerSettings.DEFAULT_SKIP_SECONDS
    val hideDelayMs = VideoPlayerSettings.DEFAULT_HIDE_DELAY_MS
    val edgeExclusionPx = with(density) { 28.dp.toPx() }
    val canPip = controller.canPip
    val canBackground = controller.canBackground
    val canRotate = Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA || config.smallestScreenWidthDp < 600
    var controlsVisible by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<VideoPanel?>(null) }
    var feedback by remember { mutableStateOf<PlayerFeedback?>(null) }
    var feedbackStamp by remember { mutableIntStateOf(0) }
    var touchStamp by remember { mutableIntStateOf(0) }
    var scrubMs by remember { mutableStateOf<Long?>(null) }
    var boosting by remember { mutableStateOf(false) }
    var boostRate by remember { mutableFloatStateOf(2f) }
    var boostRestore by remember { mutableFloatStateOf(1f) }
    var isPinching by remember { mutableStateOf(false) }
    var lastSkipAt by remember { mutableLongStateOf(0L) }
    var lastSkipForward by remember { mutableStateOf(true) }
    var skipAccumSeconds by remember { mutableIntStateOf(0) }
    val title = controller.title

    val topBarInsets = WindowInsets.statusBars
        .only(WindowInsetsSides.Top)
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .union(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
    val bottomBarInsets = WindowInsets.navigationBars
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
    val lockInsets = WindowInsets.displayCutout
        .only(WindowInsetsSides.End)
        .union(WindowInsets.navigationBars.only(WindowInsetsSides.End))
    val topChipInsets = WindowInsets.statusBars
        .only(WindowInsetsSides.Top)
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))
    val horizontalSideInsets = WindowInsets.displayCutout
        .only(WindowInsetsSides.Horizontal)
        .union(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))

    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        controlsVisible = true
    }

    LaunchedEffect(controlsVisible, locked) {
        onControlsVisibilityChanged(controlsVisible && !locked)
    }

    LaunchedEffect(controlsVisible, locked, panel) {
        onPanelOpenChanged(controlsVisible && !locked && panel != null)
    }

    LaunchedEffect(video.audioTracks, video.qualities, video.playlistItems) {
        if ((panel == VideoPanel.AUDIO && video.audioTracks.size <= 1) ||
            (panel == VideoPanel.QUALITY && video.qualities.size <= 1) ||
            (panel == VideoPanel.PLAYLIST && video.playlistItems.size <= 1)
        ) {
            panel = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            if (boosting) {
                boosting = false
                controller.setRate(boostRestore)
            }
        }
    }

    BackHandler(enabled = panel != null || locked) {
        if (panel != null) {
            panel = null
            touchStamp++
        } else if (locked) {
            controlsVisible = true
            touchStamp++
        }
    }

    LaunchedEffect(controlsVisible, video.paused, touchStamp, panel, locked, scrubMs) {
        if (controlsVisible && panel == null && scrubMs == null && (locked || !video.paused)) {
            delay(if (locked) 2000L else hideDelayMs)
            controlsVisible = false
        }
    }
    LaunchedEffect(feedbackStamp) {
        if (feedback != null) {
            delay(850)
            feedback = null
        }
    }

    fun showFeedback(next: PlayerFeedback) {
        feedback = next
        feedbackStamp++
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(locked) {
                    if (locked) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var zoomAccum = 1f
                        var applied = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.count { it.pressed }
                            if (pressed >= 2) {
                                isPinching = true
                                val zoom = event.calculateZoom()
                                if (zoom != 1f) {
                                    zoomAccum *= zoom
                                    if (!applied && zoomAccum > 1.18f) {
                                        applied = true
                                        if (video.fit != VideoFit.ZOOM) controller.setFit(VideoFit.ZOOM)
                                        showFeedback(PlayerFeedback.Fit(context.getString(VideoFit.ZOOM.label)))
                                    } else if (!applied && zoomAccum < 0.84f) {
                                        applied = true
                                        if (video.fit != VideoFit.FIT) controller.setFit(VideoFit.FIT)
                                        showFeedback(PlayerFeedback.Fit(context.getString(VideoFit.FIT.label)))
                                    }
                                }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        isPinching = false
                    }
                }
                .pointerInput(locked) {
                    detectTapGestures(
                        onTap = {
                            controlsVisible = !controlsVisible
                            panel = null
                            touchStamp++
                        },
                        onDoubleTap = if (locked) null else ({ offset ->
                            val frac = if (size.width > 0) offset.x / size.width.toFloat() else 0.5f
                            if (frac in 0.38f..0.62f) {
                                controller.setPaused(!video.paused)
                                touchStamp++
                            } else {
                                val forward = frac > 0.5f
                                val now = SystemClock.elapsedRealtime()
                                val accumulated = if (now - lastSkipAt <= 850L && lastSkipForward == forward) {
                                    skipAccumSeconds + skip
                                } else {
                                    skip
                                }
                                lastSkipAt = now
                                lastSkipForward = forward
                                skipAccumSeconds = accumulated
                                controller.skip(if (forward) skip else -skip)
                                showFeedback(
                                    PlayerFeedback.Skip(
                                        forward = forward,
                                        text = context.getString(
                                            if (forward) R.string.video_player_skip_forward else R.string.video_player_skip_back,
                                            accumulated
                                        )
                                    )
                                )
                            }
                        }),
                        onLongPress = if (locked) null else ({
                            if (!video.paused && !boosting && !isPinching) {
                                val target = when {
                                    video.rate < 2f -> 2f
                                    video.rate < 3f -> 3f
                                    else -> null
                                }
                                if (target != null) {
                                    boostRestore = video.rate
                                    boostRate = target
                                    boosting = true
                                    controller.setRate(target)
                                }
                            }
                        }),
                        onPress = {
                            try {
                                tryAwaitRelease()
                            } finally {
                                if (boosting) {
                                    boosting = false
                                    controller.setRate(boostRestore)
                                }
                            }
                        }
                    )
                }
                .pointerInput(locked) {
                    if (locked) return@pointerInput
                    var mode = 0
                    var start = Offset.Zero
                    var total = Offset.Zero
                    var baseline = Offset.Zero
                    var startPosition = 0L
                    var startBrightness = 0f
                    var startVolume = 0
                    var ignoredEdge = false
                    detectDragGestures(
                        onDragStart = {
                            start = it
                            total = Offset.Zero
                            baseline = Offset.Zero
                            mode = 0
                            ignoredEdge = isPinching ||
                                it.x < edgeExclusionPx ||
                                it.x > size.width - edgeExclusionPx ||
                                it.y < edgeExclusionPx ||
                                it.y > size.height - edgeExclusionPx
                        },
                        onDragEnd = {
                            if (mode == 1 && !isPinching) scrubMs?.let { controller.seek(it) }
                            scrubMs = null
                            mode = 0
                        },
                        onDragCancel = {
                            scrubMs = null
                            mode = 0
                        },
                        onDrag = { change, amount ->
                            if (ignoredEdge || isPinching) {
                                scrubMs = null
                                mode = 0
                                return@detectDragGestures
                            }
                            change.consume()
                            total += amount
                            if (mode == 0) {
                                mode = when {
                                    abs(total.x) > abs(total.y) -> if (video.durationMs > 0) 1 else -1
                                    start.x < size.width / 2f -> 2
                                    else -> 3
                                }
                                baseline = total
                                startPosition = video.positionMs
                                startBrightness = controller.brightness()
                                startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                            }
                            val delta = total - baseline
                            when (mode) {
                                1 -> {
                                    val duration = video.durationMs.coerceAtLeast(0L)
                                    val spanMs = duration.coerceIn(30_000L, 180_000L).toFloat()
                                    val offsetMs = (delta.x / size.width.coerceAtLeast(1) * spanMs).toLong()
                                    val target = (startPosition + offsetMs).coerceIn(0L, duration)
                                    val actualDeltaSec = ((target - startPosition) / 1000L)
                                    val sign = if (actualDeltaSec >= 0) "+" else "-"
                                    scrubMs = target
                                    val deltaStr = "$sign${formatMediaPreviewClock(abs(actualDeltaSec) * 1000L)}"
                                    showFeedback(
                                        PlayerFeedback.Seek(
                                            "${formatMediaPreviewClock(target)} / ${formatMediaPreviewClock(duration)} ($deltaStr)"
                                        )
                                    )
                                }
                                2 -> {
                                    val value = (startBrightness - delta.y / size.height.coerceAtLeast(1)).coerceIn(0.01f, 1f)
                                    controller.setBrightness(value)
                                    showFeedback(
                                        PlayerFeedback.Level(
                                            Icons.Filled.BrightnessHigh,
                                            context.getString(R.string.video_player_brightness, (value * 100).roundToInt()),
                                            value
                                        )
                                    )
                                }
                                3 -> {
                                    val value = (startVolume - delta.y / size.height.coerceAtLeast(1) * maxVolume * 1.2f)
                                        .roundToInt()
                                        .coerceIn(0, maxVolume)
                                    runQuietly { audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0) }
                                    val icon = if (value == 0) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp
                                    showFeedback(
                                        PlayerFeedback.Level(
                                            icon,
                                            context.getString(R.string.video_player_volume, value * 100 / maxVolume),
                                            value.toFloat() / maxVolume
                                        )
                                    )
                                }
                            }
                        }
                    )
                }
        )

        AnimatedVisibility(
            visible = controlsVisible && !locked,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Black.copy(alpha = 0.78f),
                                0.65f to Color.Black.copy(alpha = 0.34f),
                                1f to Color.Transparent
                            )
                        )
                        .windowInsetsPadding(topBarInsets)
                        .padding(start = barHorizPad, end = barHorizPad, top = if (isLargeScreen) 14.dp else 10.dp, bottom = 24.dp)
                ) {
                    PlayerCircleIconButton(
                        icon = Icons.AutoMirrored.Filled.ArrowBack,
                        description = stringResource(R.string.video_player_exit),
                        size = topBtnSize,
                        iconSize = if (isLargeScreen) 24.dp else 22.dp
                    ) { controller.exit() }
                    Spacer(Modifier.width(if (isLargeScreen) 14.dp else 10.dp))
                    Text(
                        text = title,
                        color = Color.White,
                        fontSize = if (isLargeScreen) 17.sp else 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    val subtitleEnabled = video.subtitles.any { it.selected && it.id != VIDEO_TRACK_OFF }
                    val showSubtitlesButton = video.subtitles.size > 1 || controller.canLoadSubtitle
                    if (video.playlistItems.size > 1) {
                        Spacer(Modifier.width(if (isLargeScreen) 8.dp else 6.dp))
                        PlayerCircleIconButton(
                            icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                            description = stringResource(R.string.video_player_episodes),
                            active = panel == VideoPanel.PLAYLIST,
                            size = topBtnSize,
                            iconSize = if (isLargeScreen) 24.dp else 22.dp
                        ) {
                            touchStamp++
                            panel = if (panel == VideoPanel.PLAYLIST) null else VideoPanel.PLAYLIST
                        }
                    }
                    if (showSubtitlesButton) {
                        Spacer(Modifier.width(if (isLargeScreen) 8.dp else 6.dp))
                        PlayerCircleIconButton(
                            icon = if (subtitleEnabled) Icons.Filled.ClosedCaption else Icons.Filled.ClosedCaptionOff,
                            description = stringResource(R.string.video_player_subtitles),
                            active = panel == VideoPanel.SUBTITLES || subtitleEnabled,
                            size = topBtnSize,
                            iconSize = if (isLargeScreen) 22.dp else 20.dp
                        ) {
                            touchStamp++
                            panel = if (panel == VideoPanel.SUBTITLES) null else VideoPanel.SUBTITLES
                        }
                    }
                    val trackButtons = listOf(
                        Triple(VideoPanel.AUDIO, Icons.Filled.Audiotrack, R.string.video_player_audio) to video.audioTracks,
                        Triple(VideoPanel.QUALITY, Icons.Filled.HighQuality, R.string.video_player_quality) to video.qualities
                    )
                    trackButtons.forEach { (button, options) ->
                        if (options.size > 1) {
                            Spacer(Modifier.width(if (isLargeScreen) 8.dp else 6.dp))
                            PlayerCircleIconButton(
                                icon = button.second,
                                description = stringResource(button.third),
                                active = panel == button.first,
                                size = topBtnSize,
                                iconSize = if (isLargeScreen) 22.dp else 20.dp
                            ) {
                                touchStamp++
                                panel = if (panel == button.first) null else button.first
                            }
                        }
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(centerGap),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    PlayerCircleIconButton(
                        icon = Icons.Filled.Replay10,
                        description = stringResource(R.string.video_player_rewind),
                        size = skipBtnSize,
                        iconSize = skipIconSize,
                        wellAlpha = 0.42f
                    ) {
                        touchStamp++
                        controller.skip(-skip)
                    }
                    val playPauseLabel = stringResource(if (video.paused) R.string.media_action_play else R.string.media_action_pause)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(playBtnSize)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.56f))
                            .clickable(role = Role.Button, onClickLabel = playPauseLabel) {
                                touchStamp++
                                controller.setPaused(!video.paused)
                            }
                    ) {
                        AnimatedContent(
                            targetState = video.paused,
                            transitionSpec = {
                                (fadeIn(tween(130)) + scaleIn(initialScale = 0.84f, animationSpec = tween(130)))
                                    .togetherWith(fadeOut(tween(110)) + scaleOut(targetScale = 0.84f, animationSpec = tween(110)))
                            },
                            label = "play_pause_icon"
                        ) { paused ->
                            Icon(
                                imageVector = if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                contentDescription = stringResource(if (paused) R.string.media_action_play else R.string.media_action_pause),
                                tint = Color.White,
                                modifier = Modifier.size(playIconSize)
                            )
                        }
                        if (video.buffering && !video.paused && !video.ended) {
                            CircularProgressIndicator(
                                color = colors.primary,
                                trackColor = Color.White.copy(alpha = 0.22f),
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(playBtnSize - 4.dp)
                            )
                        }
                    }
                    PlayerCircleIconButton(
                        icon = Icons.Filled.Forward10,
                        description = stringResource(R.string.video_player_forward),
                        size = skipBtnSize,
                        iconSize = skipIconSize,
                        wellAlpha = 0.42f
                    ) {
                        touchStamp++
                        controller.skip(skip)
                    }
                }

                Box(
                    contentAlignment = Alignment.BottomCenter,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.35f to Color.Black.copy(alpha = 0.42f),
                                1f to Color.Black.copy(alpha = 0.84f)
                            )
                        )
                        .windowInsetsPadding(bottomBarInsets)
                        .padding(start = barHorizPad, end = barHorizPad, top = 28.dp, bottom = if (isLargeScreen) 16.dp else 10.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 1040.dp)
                    ) {
                    AnimatedVisibility(
                        visible = panel != null,
                        enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(tween(150)),
                        exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut(tween(120))
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                            modifier = Modifier
                                .then(
                                    if (isLargeScreen) Modifier.wrapContentWidth().widthIn(max = 760.dp)
                                    else Modifier.fillMaxWidth()
                                )
                                .padding(bottom = 10.dp)
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                                when (panel) {
                                    VideoPanel.SPEED -> ChoiceRow(
                                        options = SPEEDS,
                                        selected = { it == video.rate },
                                        label = { stringResource(R.string.video_player_speed_value, formatRate(it)) },
                                        onSelect = {
                                            touchStamp++
                                            controller.setRate(it)
                                        }
                                    )
                                    VideoPanel.FIT -> ChoiceRow(
                                        options = VideoFit.entries,
                                        selected = { it == video.fit },
                                        label = { stringResource(it.label) },
                                        onSelect = {
                                            touchStamp++
                                            controller.setFit(it)
                                        }
                                    )
                                    VideoPanel.QUALITY -> TrackChoiceRow(video.qualities) {
                                        touchStamp++
                                        controller.selectQuality(it)
                                    }
                                    VideoPanel.AUDIO -> TrackChoiceRow(video.audioTracks) {
                                        touchStamp++
                                        controller.selectAudio(it)
                                    }
                                    VideoPanel.SUBTITLES -> SubtitlePanelContent(
                                        video = video,
                                        canLoadSubtitle = controller.canLoadSubtitle,
                                        canStyleSubtitles = controller.canStyleSubtitles,
                                        onSelectSubtitle = {
                                            touchStamp++
                                            controller.selectSubtitle(it)
                                        },
                                        onLoadLocal = {
                                            touchStamp++
                                            panel = null
                                            controller.loadLocalSubtitle()
                                        },
                                        onSelectSize = {
                                            touchStamp++
                                            controller.setSubtitleSize(it)
                                        },
                                        onSelectStyle = {
                                            touchStamp++
                                            controller.setSubtitleStyle(it)
                                        }
                                    )
                                    VideoPanel.PLAYLIST -> ChoiceRow(
                                        options = video.playlistItems,
                                        selected = { it.current },
                                        label = { it.label },
                                        onSelect = { item ->
                                            touchStamp++
                                            panel = null
                                            if (!item.current) {
                                                showFeedback(
                                                    PlayerFeedback.Switch(
                                                        next = true,
                                                        text = item.label
                                                    )
                                                )
                                                controller.selectPlaylistItem(item.id)
                                            }
                                        }
                                    )
                                    null -> Unit
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp)
                    ) {
                        val position = scrubMs ?: video.positionMs
                        if (video.durationMs > 0) {
                            val timeStyle = LocalTextStyle.current.copy(
                                fontFeatureSettings = "tnum",
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            )
                            Text(
                                text = formatMediaPreviewClock(position),
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                style = timeStyle
                            )
                            Spacer(Modifier.width(10.dp))
                            VideoSeekBar(
                                progress = (position.toFloat() / video.durationMs).coerceIn(0f, 1f),
                                bufferedProgress = (video.bufferedMs.toFloat() / video.durationMs).coerceIn(0f, 1f),
                                scrubbing = scrubMs != null,
                                onSeekChange = { fraction ->
                                    touchStamp++
                                    scrubMs = (fraction * video.durationMs).toLong()
                                },
                                onSeekFinished = {
                                    scrubMs?.let { controller.seek(it) }
                                    scrubMs = null
                                },
                                onSeekCancelled = {
                                    scrubMs = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                        text = formatMediaPreviewClock(video.durationMs),
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Normal,
                        style = timeStyle
                    )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.55f))
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFFEF5350))
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.video_player_live),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.weight(1f))
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())
                        ) {
                            PlayerCircleIconButton(
                                icon = if (video.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                description = stringResource(if (video.muted) R.string.video_player_unmute else R.string.video_player_mute),
                                active = video.muted,
                                size = bottomBtnSize,
                                iconSize = 20.dp
                            ) {
                                touchStamp++
                                controller.setMuted(!video.muted)
                            }
                            if (video.canPrevious || video.canNext) {
                                PlayerCircleIconButton(
                                    icon = Icons.Filled.SkipPrevious,
                                    description = stringResource(R.string.media_action_previous),
                                    enabled = video.canPrevious,
                                    size = bottomBtnSize,
                                    iconSize = 22.dp
                                ) {
                                    touchStamp++
                                    val label = video.previousLabel
                                    showFeedback(
                                        PlayerFeedback.Switch(
                                            next = false,
                                            text = if (!label.isNullOrBlank()) {
                                                context.getString(R.string.video_player_switching_previous, label)
                                            } else {
                                                context.getString(R.string.media_action_previous)
                                            }
                                        )
                                    )
                                    controller.playPrevious()
                                }
                                PlayerCircleIconButton(
                                    icon = Icons.Filled.SkipNext,
                                    description = stringResource(R.string.media_action_next),
                                    enabled = video.canNext,
                                    size = bottomBtnSize,
                                    iconSize = 22.dp
                                ) {
                                    touchStamp++
                                    val label = video.nextLabel
                                    showFeedback(
                                        PlayerFeedback.Switch(
                                            next = true,
                                            text = if (!label.isNullOrBlank()) {
                                                context.getString(R.string.video_player_switching_next, label)
                                            } else {
                                                context.getString(R.string.media_action_next)
                                            }
                                        )
                                    )
                                    controller.playNext()
                                }
                            }
                            PlayerControlPill(
                                label = stringResource(R.string.video_player_speed_value, formatRate(video.rate)),
                                icon = Icons.Filled.Speed,
                                active = panel == VideoPanel.SPEED || video.rate != 1f
                            ) {
                                touchStamp++
                                panel = if (panel == VideoPanel.SPEED) null else VideoPanel.SPEED
                            }
                            PlayerControlPill(
                                label = stringResource(video.fit.label),
                                icon = Icons.Filled.AspectRatio,
                                active = panel == VideoPanel.FIT || video.fit != VideoFit.FIT
                            ) {
                                touchStamp++
                                panel = if (panel == VideoPanel.FIT) null else VideoPanel.FIT
                            }
                        }

                        Spacer(Modifier.width(8.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val mediaTabId = controller.mediaTabId
                            val fullscreenMedia by if (controller.canDownloadMedia && mediaTabId != null) {
                                MediaCaptureStore.observe(mediaTabId).collectAsState()
                            } else {
                                remember { mutableStateOf(emptyList()) }
                            }
                            if (controller.canDownloadMedia && (fullscreenMedia.isNotEmpty() || controller.isYouTubePage)) {
                                MediaDownloadPillButton(
                                    count = fullscreenMedia.size,
                                    fillColor = colors.primary.copy(alpha = 0.28f),
                                    iconTint = Color.White,
                                    badgeBorderColor = Color.Black.copy(alpha = 0.85f),
                                    touchSize = bottomBtnSize,
                                    wellSize = bottomBtnSize,
                                    iconSize = 20.dp,
                                    onClick = {
                                        touchStamp++
                                        controller.downloadMedia()
                                    }
                                )
                            }
                            if (canPip) {
                                PlayerCircleIconButton(
                                    icon = Icons.Filled.PictureInPictureAlt,
                                    description = stringResource(R.string.video_player_popup),
                                    size = bottomBtnSize,
                                    iconSize = 20.dp
                                ) { controller.enterPip() }
                            }
                            if (canBackground) {
                                PlayerCircleIconButton(
                                    icon = Icons.Filled.Headphones,
                                    description = stringResource(R.string.video_player_background),
                                    size = bottomBtnSize,
                                    iconSize = 20.dp
                                ) { controller.playInBackground() }
                            }
                            if (canRotate) {
                                PlayerCircleIconButton(
                                    icon = Icons.Filled.ScreenRotation,
                                    description = stringResource(R.string.video_player_rotate),
                                    size = bottomBtnSize,
                                    iconSize = 20.dp
                                ) {
                                    touchStamp++
                                    controller.toggleRotation()
                                }
                            }
                        }
                    }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(180)),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .windowInsetsPadding(lockInsets)
                .padding(end = if (isLargeScreen) 24.dp else 14.dp)
        ) {
            PlayerCircleIconButton(
                icon = if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                description = stringResource(if (locked) R.string.video_player_unlock else R.string.video_player_lock),
                active = locked,
                size = if (isLargeScreen) 46.dp else 42.dp,
                iconSize = if (isLargeScreen) 22.dp else 20.dp,
                wellAlpha = 0.46f
            ) {
                locked = !locked
                panel = null
                touchStamp++
            }
        }

        AnimatedVisibility(
            visible = video.ended && video.canNext && !locked,
            enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.92f),
            exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.94f),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = if (isLargeScreen) 144.dp else 124.dp)
        ) {
            val nextText = video.nextLabel?.let { stringResource(R.string.video_player_up_next, it) }
                ?: stringResource(R.string.media_action_next)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(colors.primary)
                    .clickable(role = Role.Button, onClickLabel = nextText) {
                        touchStamp++
                        controller.playNext()
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Icon(
                    Icons.Filled.SkipNext,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = nextText,
                    color = colors.onPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        AnimatedVisibility(
            visible = video.buffering && !video.paused && !video.ended && (!controlsVisible || locked),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(140)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(playBtnSize)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f))
            ) {
                CircularProgressIndicator(
                    color = colors.primary,
                    trackColor = Color.White.copy(alpha = 0.22f),
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(if (isLargeScreen) 38.dp else 34.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = boosting,
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .windowInsetsPadding(topChipInsets)
                .padding(top = 56.dp)
        ) {
            OverlayChip(
                text = stringResource(R.string.video_player_speed_value, formatRate(boostRate)),
                icon = Icons.Filled.FastForward
            )
        }

        when (val activeFeedback = feedback) {
            is PlayerFeedback.Skip -> {
                OverlayChip(
                    text = activeFeedback.text,
                    icon = if (activeFeedback.forward) Icons.Filled.Forward10 else Icons.Filled.Replay10,
                    modifier = Modifier
                        .align(if (activeFeedback.forward) Alignment.CenterEnd else Alignment.CenterStart)
                        .windowInsetsPadding(horizontalSideInsets)
                        .padding(horizontal = skipChipPad)
                )
            }
            is PlayerFeedback.Level -> {
                GestureLevelChip(
                    icon = activeFeedback.icon,
                    text = activeFeedback.text,
                    fraction = activeFeedback.fraction,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(topChipInsets)
                        .padding(top = if (boosting) 104.dp else 56.dp)
                )
            }
            is PlayerFeedback.Seek -> {
                OverlayChip(
                    text = activeFeedback.text,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(bottom = 112.dp)
                )
            }
            is PlayerFeedback.Switch -> {
                OverlayChip(
                    text = activeFeedback.text,
                    icon = if (activeFeedback.next) Icons.Filled.SkipNext else Icons.Filled.SkipPrevious,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(topChipInsets)
                        .padding(top = 56.dp)
                )
            }
            is PlayerFeedback.Fit -> {
                OverlayChip(
                    text = activeFeedback.text,
                    icon = Icons.Filled.AspectRatio,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .windowInsetsPadding(topChipInsets)
                        .padding(top = if (boosting) 104.dp else 56.dp)
                )
            }
            null -> Unit
        }
    }
}

@Composable
private fun VideoSeekBar(
    progress: Float,
    bufferedProgress: Float,
    scrubbing: Boolean,
    onSeekChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    onSeekCancelled: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val density = LocalDensity.current
    var trackWidthPx by remember { mutableIntStateOf(1) }
    var dragging by remember { mutableStateOf(false) }
    val active = scrubbing || dragging
    val trackHeight by animateDpAsState(if (active) 5.5.dp else 3.5.dp, tween(140), label = "seek_track_h")
    val thumbSize by animateDpAsState(if (active) 16.dp else 11.dp, tween(140), label = "seek_thumb_sz")
    val haloSize by animateDpAsState(if (active) 28.dp else 0.dp, tween(140), label = "seek_halo_sz")
    val fraction = progress.coerceIn(0f, 1f)
    val buffered = bufferedProgress.coerceIn(fraction, 1f)
    val latestOnSeekChange by rememberUpdatedState(onSeekChange)
    val latestOnSeekFinished by rememberUpdatedState(onSeekFinished)
    val latestOnSeekCancelled by rememberUpdatedState(onSeekCancelled)
    val thumbBoxHalfPx = with(density) { 14.dp.roundToPx() }
    val edgePadPx = with(density) { 8.dp.roundToPx() }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .height(34.dp)
            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val usable = (trackWidthPx - edgePadPx * 2).coerceAtLeast(1)
                    val f = ((offset.x - edgePadPx) / usable).coerceIn(0f, 1f)
                    latestOnSeekChange(f)
                    latestOnSeekFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        val usable = (trackWidthPx - edgePadPx * 2).coerceAtLeast(1)
                        latestOnSeekChange(((offset.x - edgePadPx) / usable).coerceIn(0f, 1f))
                    },
                    onDragEnd = {
                        dragging = false
                        latestOnSeekFinished()
                    },
                    onDragCancel = {
                        dragging = false
                        latestOnSeekCancelled()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val usable = (trackWidthPx - edgePadPx * 2).coerceAtLeast(1)
                        latestOnSeekChange(((change.position.x - edgePadPx) / usable).coerceIn(0f, 1f))
                    }
                )
            }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .height(trackHeight)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.24f))
        ) {
            if (buffered > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(buffered)
                        .fillMaxHeight()
                        .background(Color.White.copy(alpha = 0.44f))
                )
            }
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .background(colors.primary)
                )
            }
        }
        val usableWidth = (trackWidthPx - edgePadPx * 2).coerceAtLeast(0)
        val thumbCenterX = edgePadPx + (fraction * usableWidth).roundToInt()
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset(thumbCenterX - thumbBoxHalfPx, 0) }
                .size(28.dp)
        ) {
            if (haloSize > 0.dp) {
                Box(
                    Modifier
                        .size(haloSize)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.28f))
                )
            }
            Box(
                Modifier
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(colors.primary)
                    .border(1.5.dp, Color.White, CircleShape)
            )
        }
    }
}

@Composable
private fun PlayerCircleIconButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    wellAlpha: Float = 0.38f,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    val contentAlpha = if (enabled) 1f else 0.38f
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                if (active) colors.primary
                else Color.Black.copy(alpha = if (enabled) wellAlpha else wellAlpha * 0.65f)
            )
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = (if (active) colors.onPrimary else Color.White).copy(alpha = contentAlpha),
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
private fun PlayerControlPill(
    label: String,
    icon: ImageVector,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(38.dp)
            .clip(RoundedCornerShape(50))
            .background(if (active) colors.primary.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.38f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (active) colors.primary else Color.White,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            style = LocalTextStyle.current.copy(
                fontFeatureSettings = "tnum",
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )
    }
}

@Composable
private fun OverlayChip(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.72f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
            .padding(horizontal = 15.dp, vertical = 8.dp)
    ) {
        if (icon != null) {
            Icon(icon, null, tint = LocalModaFoxColors.current.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun GestureLevelChip(icon: ImageVector, text: String, fraction: Float, modifier: Modifier = Modifier) {
    val colors = LocalModaFoxColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = 0.74f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = colors.primary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = text,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
            )
        }
        Spacer(Modifier.height(7.dp))
        Box(
            Modifier
                .width(120.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.22f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .background(colors.primary)
            )
        }
    }
}

@Composable
private fun SubtitlePanelContent(
    video: VideoUiState,
    canLoadSubtitle: Boolean,
    canStyleSubtitles: Boolean,
    onSelectSubtitle: (String) -> Unit,
    onLoadLocal: () -> Unit,
    onSelectSize: (SubtitleTextSize) -> Unit,
    onSelectStyle: (SubtitleVisualStyle) -> Unit
) {
    val colors = LocalModaFoxColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp)
        ) {
            if (video.subtitles.size > 1) {
                video.subtitles.forEach { option ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (option.selected) colors.primary else Color.White.copy(alpha = 0.14f))
                            .clickable(role = Role.Button) { onSelectSubtitle(option.id) }
                            .padding(horizontal = 14.dp)
                    ) {
                        Text(
                            option.label,
                            color = if (option.selected) colors.onPrimary else Color.White,
                            fontSize = 13.sp,
                            fontWeight = if (option.selected) FontWeight.Bold else FontWeight.Medium,
                            style = LocalTextStyle.current.copy(
                                fontFeatureSettings = "tnum",
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            )
                        )
                    }
                }
            } else {
                Text(
                    stringResource(R.string.video_player_no_subtitles),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
            if (canLoadSubtitle) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                        .clickable(role = Role.Button, onClick = onLoadLocal)
                        .padding(horizontal = 12.dp)
                ) {
                    Icon(
                        Icons.Filled.FolderOpen,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.video_player_load_subtitle),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
                    )
                }
            }
        }
        if (canStyleSubtitles) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(top = 2.dp, bottom = 4.dp)
            ) {
                SubtitleTextSize.entries.forEach { size ->
                    val selected = video.subtitleSize == size
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) colors.primary.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f))
                            .clickable(role = Role.Button) { onSelectSize(size) }
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            stringResource(size.label),
                            color = if (selected) colors.onPrimary else Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                }
                Box(
                    Modifier
                        .width(1.dp)
                        .height(18.dp)
                        .background(Color.White.copy(alpha = 0.22f))
                )
                SubtitleVisualStyle.entries.forEach { style ->
                    val selected = video.subtitleStyle == style
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) colors.primary.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.10f))
                            .clickable(role = Role.Button) { onSelectStyle(style) }
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            stringResource(style.label),
                            color = if (selected) colors.onPrimary else Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            style = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackChoiceRow(options: List<VideoTrackOption>, onSelect: (String) -> Unit) {
    ChoiceRow(
        options = options,
        selected = { it.selected },
        label = { it.label },
        onSelect = { onSelect(it.id) }
    )
}

@Composable
private fun <T> ChoiceRow(
    options: List<T>,
    selected: (T) -> Boolean,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 6.dp)
    ) {
        options.forEach { option ->
            val isSelected = selected(option)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(34.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) colors.primary else Color.White.copy(alpha = 0.14f))
                    .clickable(role = Role.Button) { onSelect(option) }
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    label(option),
                    color = if (isSelected) colors.onPrimary else Color.White,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    style = LocalTextStyle.current.copy(
                        fontFeatureSettings = "tnum",
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}
