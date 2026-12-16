package org.modafox.browser.browser

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.ui.SharpFavicon
import org.modafox.browser.ui.rememberModaFoxFavicon
import org.modafox.browser.ui.theme.LocalModaFoxColors

private data class ShortcutFaviconStyle(
    val backdrop: Color,
    val padded: Boolean
)

private val DarkFaviconBackdrop = Color(0xFF24292F)

private fun resolveShortcutFaviconStyle(bitmap: Bitmap): ShortcutFaviconStyle {
    return runCatching {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0 || bitmap.config == Bitmap.Config.HARDWARE) {
            return ShortcutFaviconStyle(Color.White, padded = true)
        }
        var transparentCount = 0
        var opaqueCount = 0
        var lumSum = 0f
        val steps = 10
        for (i in 0 until steps) {
            val x = ((i * w + w / 2) / steps).coerceIn(0, w - 1)
            for (j in 0 until steps) {
                val y = ((j * h + h / 2) / steps).coerceIn(0, h - 1)
                val px = bitmap.getPixel(x, y)
                val alpha = android.graphics.Color.alpha(px)
                if (alpha < 32) {
                    transparentCount++
                } else if (alpha >= 128) {
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    lumSum += (0.299f * r + 0.587f * g + 0.114f * b) / 255f
                    opaqueCount++
                }
            }
        }
        if (opaqueCount == 0) {
            return ShortcutFaviconStyle(Color.White, padded = true)
        }
        val avgLum = lumSum / opaqueCount
        val hasTransparency = transparentCount > 0
        val backdrop = when {
            hasTransparency && avgLum > 0.72f -> DarkFaviconBackdrop
            hasTransparency -> Color.White
            else -> Color.Transparent
        }
        ShortcutFaviconStyle(backdrop = backdrop, padded = hasTransparency)
    }.getOrElse { ShortcutFaviconStyle(Color.White, padded = true) }
}

private fun shortcutBadgeColor(shortcutId: String?, defaultPrimary: Color): Color = when (shortcutId) {
    "builtin_b" -> Color(0xFFFB542B)
    "builtin_g" -> Color(0xFF4285F4)
    "builtin_ddg" -> Color(0xFFDE5833)
    "builtin_e" -> Color(0xFF368E45)
    "builtin_w" -> Color(0xFF54595D)
    "builtin_gh" -> Color(0xFF24292F)
    "builtin_yt" -> Color(0xFFFF0033)
    else -> defaultPrimary
}

/** Displays a keyword shortcut's circular website icon with automatic backdrop contrast and badge fallback. */
@Composable
fun SearchShortcutIcon(
    shortcut: SearchShortcut,
    size: Dp,
    modifier: Modifier = Modifier
) {
    val homeUrl = remember(shortcut.searchUrlTemplate) { shortcut.homeUrl() }
    SearchShortcutIconVisual(
        homeUrl = homeUrl,
        label = shortcut.name,
        shortcutId = shortcut.id,
        size = size,
        modifier = modifier
    )
}

/** Displays a website icon preview for keyword shortcuts, supporting explicit fetched bitmaps and loading state. */
@Composable
fun SearchShortcutIconVisual(
    homeUrl: String,
    label: String,
    shortcutId: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    fetchedBitmap: Bitmap? = null,
    isFetching: Boolean = false
) {
    val colors = LocalModaFoxColors.current
    val loadedFavicon = if (homeUrl.isNotBlank()) rememberModaFoxFavicon(homeUrl) else null
    val resolvedBitmap = remember(loadedFavicon, fetchedBitmap) {
        SharpFavicon.pick(loadedFavicon, fetchedBitmap)
    }
    val badgeColor = remember(shortcutId, colors.primary) { shortcutBadgeColor(shortcutId, colors.primary) }
    val faviconStyle = remember(resolvedBitmap) { resolvedBitmap?.let(::resolveShortcutFaviconStyle) }
    val imageBitmap = remember(resolvedBitmap) { resolvedBitmap?.asImageBitmap() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(faviconStyle?.backdrop ?: badgeColor)
    ) {
        when {
            imageBitmap != null && faviconStyle != null -> {
                val inset = if (size >= 34.dp) 3.dp else 2.dp
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    contentScale = if (faviconStyle.padded) ContentScale.Fit else ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (faviconStyle.padded) Modifier.padding(inset) else Modifier)
                        .clip(CircleShape)
                )
            }
            isFetching -> {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(size * 0.48f)
                )
            }
            else -> {
                val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "@"
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = (size.value * 0.46f).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
