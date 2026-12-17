package org.modafox.browser.downloads

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors

private val GroupOuterRadius = 18.dp
private val GroupInnerRadius = 6.dp
private val CompactOuterRadius = 14.dp
private val CompactInnerRadius = 4.dp
private val GridCardRadius = 16.dp

internal fun libraryGroupShape(isFirst: Boolean, isLast: Boolean, compact: Boolean): Shape {
    val outer = if (compact) CompactOuterRadius else GroupOuterRadius
    val inner = if (compact) CompactInnerRadius else GroupInnerRadius
    val top = if (isFirst) outer else inner
    val bottom = if (isLast) outer else inner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryListRow(
    item: DownloadItem,
    bucket: LibraryBucket?,
    compact: Boolean,
    shape: Shape,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShowSheet: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val thumbSize = if (compact) 36.dp else 44.dp
    val thumbCorner = if (compact) 10.dp else 12.dp
    val iconSize = if (compact) 18.dp else 22.dp
    val requestPx = rememberPx(thumbSize)
    val thumbnail = rememberDownloadThumbnail(item, requestPx)
    val meta = rememberDownloadRowMeta(item, thumbnail, bucket)
    val visual = fileTypeVisual(item.filename, colors.isLight, colors.primary)
    val cardColor by animateColorAsState(
        targetValue = if (selected) lerp(colors.cardBackground, colors.primary, 0.20f) else colors.cardBackground,
        label = "downloadRowBg"
    )

    SwipeActionsBox(
        enabled = !selectionMode,
        shape = shape,
        startAction = SwipeAction(
            label = stringResource(R.string.download_menu_share),
            icon = Icons.Filled.Share,
            background = colors.primary,
            content = colors.onPrimary,
            onTrigger = onShare
        ),
        endAction = SwipeAction(
            label = stringResource(R.string.action_delete),
            icon = Icons.Filled.Delete,
            background = colors.colorErrorContainer,
            content = colors.colorOnErrorContainer,
            onTrigger = onRemove
        ),
        modifier = modifier.fillMaxWidth().padding(vertical = 1.5.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(cardColor)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .heightIn(min = if (compact) 54.dp else 68.dp)
                .padding(
                    start = if (compact) 10.dp else 12.dp,
                    end = if (selectionMode) 12.dp else 4.dp,
                    top = if (compact) 7.dp else 10.dp,
                    bottom = if (compact) 7.dp else 10.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DownloadThumb(
                item = item,
                modifier = Modifier.size(thumbSize),
                requestPx = requestPx,
                corner = thumbCorner,
                iconSize = iconSize,
                showDuration = false,
                selected = selected,
                thumbnail = thumbnail
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (compact) 10.dp else 12.dp, end = 8.dp)
            ) {
                Text(
                    text = meta.title,
                    color = if (selected) colors.primary else colors.onSurface,
                    fontSize = if (compact) 13.5.sp else 14.5.sp,
                    lineHeight = if (compact) 18.sp else 19.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                if (meta.subtitle.isNotEmpty()) {
                    Text(
                        text = meta.subtitle,
                        color = colors.secondaryText,
                        fontSize = if (compact) 11.sp else 12.sp,
                        lineHeight = if (compact) 14.sp else 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            if (compact) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = meta.sizeText,
                        color = colors.secondaryText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    meta.extension?.let { ext ->
                        ExtensionPill(
                            text = ext,
                            accent = if (item.status == DownloadStatus.FAILED) colors.colorError else visual.accent,
                            container = if (item.status == DownloadStatus.FAILED) colors.colorErrorContainer else visual.container,
                            compact = true
                        )
                    }
                }
            } else {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = meta.sizeText,
                        color = colors.onSurface.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                    meta.extension?.let { ext ->
                        Spacer(Modifier.size(3.dp))
                        ExtensionPill(
                            text = ext,
                            accent = if (item.status == DownloadStatus.FAILED) colors.colorError else visual.accent,
                            container = if (item.status == DownloadStatus.FAILED) colors.colorErrorContainer else visual.container,
                            compact = false
                        )
                    }
                }
            }

            if (!selectionMode) {
                IconButton(
                    onClick = onShowSheet,
                    modifier = Modifier.size(if (compact) 34.dp else 38.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.download_more_desc),
                        tint = colors.iconTint,
                        modifier = Modifier.size(if (compact) 18.dp else 20.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibraryGridCard(
    item: DownloadItem,
    bucket: LibraryBucket?,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShowSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val requestPx = rememberPx(160.dp)
    val thumbnail = rememberDownloadThumbnail(item, requestPx)
    val meta = rememberDownloadRowMeta(item, thumbnail, bucket)
    val visual = fileTypeVisual(item.filename, colors.isLight, colors.primary)
    val shape = RoundedCornerShape(GridCardRadius)
    val cardColor by animateColorAsState(
        targetValue = if (selected) lerp(colors.cardBackground, colors.primary, 0.16f) else colors.cardBackground,
        label = "downloadGridBg"
    )
    val appBitmap = thumbnail?.bitmap
    val hasBitmap = appBitmap != null
    val isApp = downloadFileKind(item.filename) == DownloadFileKind.APP
    val fullBleedMedia = hasBitmap && !isApp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(cardColor)
            .then(if (selected) Modifier.border(2.dp, colors.primary, shape) else Modifier)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.22f)
        ) {
            if (isApp && appBitmap != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(visual.container),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = appBitmap,
                        contentDescription = stringResource(R.string.download_icon_desc),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    if (selected) {
                        Box(
                            Modifier.fillMaxSize().background(colors.primary.copy(alpha = 0.72f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = colors.onPrimary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            } else {
                DownloadThumb(
                    item = item,
                    modifier = Modifier.fillMaxSize(),
                    requestPx = requestPx,
                    corner = 0.dp,
                    iconSize = 34.dp,
                    showDuration = true,
                    selected = selected,
                    thumbnail = thumbnail
                )
            }

            meta.extension?.let { ext ->
                val pillBg = if (fullBleedMedia) Color.Black.copy(alpha = 0.58f) else colors.surface.copy(alpha = 0.88f)
                val pillFg = if (fullBleedMedia) Color.White else visual.accent
                Text(
                    text = ext,
                    color = pillFg,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(pillBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            if (!selectionMode) {
                val btnBg = if (fullBleedMedia) Color.Black.copy(alpha = 0.45f) else colors.surface.copy(alpha = 0.75f)
                val btnFg = if (fullBleedMedia) Color.White else colors.iconTint
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(btnBg)
                        .clickable(onClick = onShowSheet),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.download_more_desc),
                        tint = btnFg,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 9.dp)
        ) {
            Text(
                text = meta.title,
                color = if (selected) colors.primary else colors.onSurface,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )
            Text(
                text = meta.gridSubtitle,
                color = colors.secondaryText,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }
}

@Composable
private fun ExtensionPill(
    text: String,
    accent: Color,
    container: Color,
    compact: Boolean
) {
    Text(
        text = text,
        color = accent,
        fontSize = if (compact) 9.5.sp else 10.sp,
        lineHeight = 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(
                horizontal = if (compact) 5.dp else 6.dp,
                vertical = if (compact) 1.dp else 2.dp
            )
    )
}
