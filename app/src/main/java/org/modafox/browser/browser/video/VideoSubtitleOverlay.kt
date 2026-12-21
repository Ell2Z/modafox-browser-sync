package org.modafox.browser.browser.video

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Unified native Compose subtitle renderer shared by both in-browser fullscreen playback and
 * [org.modafox.browser.mediacapture.VideoPreviewActivity]. Decoupled from video surface scaling so
 * subtitles never clip in Original / 16:9 / 4:3 fit modes and smoothly avoid controls & cutouts.
 */
@Composable
internal fun VideoSubtitleOverlay(
    cues: List<LiveSubtitleCue>,
    size: SubtitleTextSize,
    style: SubtitleVisualStyle,
    controlsVisible: Boolean,
    panelOpen: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (cues.isEmpty()) return
    val topCues = remember(cues) { cues.filter { it.top } }
    val bottomCues = remember(cues) { cues.filterNot { it.top } }
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val isLargeScreen = config.smallestScreenWidthDp >= 600 || config.screenWidthDp >= 840
    val baseViewportDp = minOf(config.screenHeightDp, config.screenWidthDp).coerceAtLeast(320)
    // Damped large-screen scaling keeps S/M/L/XL clearly distinct on 10"-13" tablets without clamping together.
    val effectiveViewportDp = if (baseViewportDp <= 480) {
        baseViewportDp.toFloat()
    } else {
        480f + (baseViewportDp - 480) * 0.35f
    }
    val fontSp = (effectiveViewportDp * size.fractionalSize * 0.92f).coerceIn(13f, 44f).sp
    val lineHeightSp = (fontSp.value * 1.28f).sp
    val strokeWidthPx = with(density) { (fontSp.value * 0.14f).dp.toPx().coerceIn(2.5f, 7.5f) }
    val maxLineWidth = if (isLargeScreen) 840.dp else 680.dp

    val targetBottom = when {
        controlsVisible && panelOpen -> if (isLargeScreen) 232.dp else 212.dp
        controlsVisible -> if (isLargeScreen) 132.dp else 118.dp
        else -> if (isLargeScreen) 28.dp else 20.dp
    }
    val bottomClearance by animateDpAsState(
        targetValue = targetBottom,
        animationSpec = tween(180),
        label = "subtitle_bottom_pad"
    )
    val topClearance by animateDpAsState(
        targetValue = if (controlsVisible) (if (isLargeScreen) 80.dp else 68.dp) else 18.dp,
        animationSpec = tween(180),
        label = "subtitle_top_pad"
    )
    val horizontalInsets = WindowInsets.displayCutout
        .only(WindowInsetsSides.Horizontal)
        .union(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
    val bottomInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    val topInsets = WindowInsets.statusBars
        .only(WindowInsetsSides.Top)
        .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top))

    Box(modifier = modifier.fillMaxSize()) {
        if (topCues.isNotEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(horizontalInsets.union(topInsets))
                    .padding(top = topClearance, start = 20.dp, end = 20.dp)
            ) {
                topCues.forEach { cue ->
                    SubtitleCuePill(
                        text = cue.text,
                        fontSp = fontSp,
                        lineHeightSp = lineHeightSp,
                        strokeWidthPx = strokeWidthPx,
                        maxLineWidth = maxLineWidth,
                        style = style
                    )
                }
            }
        }
        if (bottomCues.isNotEmpty()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(horizontalInsets.union(bottomInsets))
                    .padding(bottom = bottomClearance, start = 20.dp, end = 20.dp)
            ) {
                bottomCues.forEach { cue ->
                    SubtitleCuePill(
                        text = cue.text,
                        fontSp = fontSp,
                        lineHeightSp = lineHeightSp,
                        strokeWidthPx = strokeWidthPx,
                        maxLineWidth = maxLineWidth,
                        style = style
                    )
                }
            }
        }
    }
}

@Composable
private fun SubtitleCuePill(
    text: String,
    fontSp: androidx.compose.ui.unit.TextUnit,
    lineHeightSp: androidx.compose.ui.unit.TextUnit,
    strokeWidthPx: Float,
    maxLineWidth: androidx.compose.ui.unit.Dp,
    style: SubtitleVisualStyle
) {
    val styled = remember(text) { parseBasicCueMarkup(text) }
    val fgColor = when (style) {
        SubtitleVisualStyle.YELLOW -> Color(0xFFFFEB3B)
        SubtitleVisualStyle.BOX, SubtitleVisualStyle.OUTLINE -> Color.White
    }
    val weight = when (style) {
        SubtitleVisualStyle.BOX -> FontWeight.Medium
        SubtitleVisualStyle.OUTLINE, SubtitleVisualStyle.YELLOW -> FontWeight.Bold
    }
    val baseStyle = TextStyle(
        fontSize = fontSp,
        lineHeight = lineHeightSp,
        fontWeight = weight,
        textAlign = TextAlign.Center
    )
    if (style == SubtitleVisualStyle.BOX) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .widthIn(max = maxLineWidth)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = styled,
                color = fgColor,
                style = baseStyle
            )
        }
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .widthIn(max = maxLineWidth)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = styled,
                color = Color.Black,
                style = baseStyle.copy(
                    drawStyle = Stroke(width = strokeWidthPx, join = StrokeJoin.Round)
                )
            )
            Text(
                text = styled,
                color = fgColor,
                style = baseStyle
            )
        }
    }
}

private val SIMPLE_STYLE_TAG = Regex("""<(/?)([ibu])>""", RegexOption.IGNORE_CASE)

private fun parseBasicCueMarkup(raw: String): AnnotatedString {
    if ('<' !in raw) return AnnotatedString(raw)
    return buildAnnotatedString {
        var italic = 0
        var bold = 0
        var underline = 0
        var cursor = 0
        for (m in SIMPLE_STYLE_TAG.findAll(raw)) {
            if (m.range.first > cursor) {
                val segment = raw.substring(cursor, m.range.first)
                appendStyled(segment, italic > 0, bold > 0, underline > 0)
            }
            val closing = m.groupValues[1] == "/"
            when (m.groupValues[2].lowercase()) {
                "i" -> italic = (italic + if (closing) -1 else 1).coerceAtLeast(0)
                "b" -> bold = (bold + if (closing) -1 else 1).coerceAtLeast(0)
                "u" -> underline = (underline + if (closing) -1 else 1).coerceAtLeast(0)
            }
            cursor = m.range.last + 1
        }
        if (cursor < raw.length) {
            appendStyled(raw.substring(cursor), italic > 0, bold > 0, underline > 0)
        }
    }
}

private fun AnnotatedString.Builder.appendStyled(text: String, italic: Boolean, bold: Boolean, underline: Boolean) {
    if (!italic && !bold && !underline) {
        append(text)
        return
    }
    pushStyle(
        SpanStyle(
            fontStyle = if (italic) FontStyle.Italic else null,
            fontWeight = if (bold) FontWeight.Bold else null,
            textDecoration = if (underline) TextDecoration.Underline else null
        )
    )
    append(text)
    pop()
}
