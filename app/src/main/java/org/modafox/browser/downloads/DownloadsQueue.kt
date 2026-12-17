package org.modafox.browser.downloads

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.modafox.browser.R
import org.modafox.browser.ui.theme.LocalModaFoxColors
import org.modafox.browser.util.formatFileSize
import org.modafox.browser.util.formatRelativeTimestamp

internal class ChipSpec(val text: String, val icon: ImageVector?, val emphasized: Boolean = false)

internal class StatusInfo(
    val headline: String,
    val detail: String?,
    val hint: String?,
    val chips: List<ChipSpec>,
    val progress: DownloadRowProgress,
    val percent: Int?,
    val muted: Boolean,
    val isError: Boolean,
    val actionIcon: ImageVector?,
    val actionLabel: String,
    val action: (() -> Unit)?
)

private const val DOT = " · "

@Composable
internal fun downloadStatusInfo(
    item: DownloadItem,
    onPause: (Int) -> Unit,
    onResume: (Int) -> Unit,
    onRetry: (Int) -> Unit
): StatusInfo {
    val context = LocalContext.current
    val appearance = LocalDownloadAppearance.current
    val pauseLabel = stringResource(R.string.downloads_action_pause)
    val resumeLabel = stringResource(R.string.downloads_action_resume)
    val retryLabel = stringResource(R.string.downloads_action_retry)
    val sizeText = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else null
    val bytesText = if (item.totalBytes > 0) {
        context.getString(R.string.downloads_bytes_of, formatFileSize(item.bytesDownloaded), formatFileSize(item.totalBytes))
    } else formatFileSize(item.bytesDownloaded)
    val elapsedMs = item.activeElapsedMs + if (item.activeStartedAt > 0L) System.currentTimeMillis() - item.activeStartedAt else 0L
    val elapsedChip = if (elapsedMs >= 1000L) ChipSpec(formatElapsed(elapsedMs / 1000L), Icons.Filled.Timer) else null
    val resumableChip = if (item.resumable) ChipSpec(context.getString(R.string.downloads_chip_resumable), Icons.Filled.Autorenew)
    else ChipSpec(context.getString(R.string.downloads_chip_not_resumable), Icons.Filled.Block)
    val pause = { onPause(item.id) }

    fun info(
        headline: String,
        progress: DownloadRowProgress = DownloadRowProgress.None,
        chips: List<ChipSpec> = emptyList(),
        detail: String? = null,
        hint: String? = null,
        percent: Int? = null,
        muted: Boolean = false,
        isError: Boolean = false,
        actionIcon: ImageVector? = null,
        actionLabel: String = "",
        action: (() -> Unit)? = null
    ) = StatusInfo(headline, detail, hint, chips, progress, percent, muted, isError, actionIcon, actionLabel, action)

    fun fraction(pct: Int): DownloadRowProgress = if (pct > 0) DownloadRowProgress.Determinate(pct / 100f) else DownloadRowProgress.Indeterminate

    return when (item.status) {
        DownloadStatus.QUEUED -> {
            val started = item.bytesDownloaded > 0L
            val pct = item.progressPercent
            val queuePosition = ModaFoxDownloadManager.downloadsFlow.value
                .filter { it.status == DownloadStatus.QUEUED }
                .sortedWith(compareBy<DownloadItem>({ it.queueOrder }, { it.id }))
                .indexOfFirst { it.id == item.id } + 1
            info(
                headline = context.getString(R.string.download_status_queued),
                progress = if (started && pct >= 0) DownloadRowProgress.Determinate(pct / 100f) else DownloadRowProgress.None,
                chips = listOfNotNull(
                    if (queuePosition > 0) ChipSpec(context.getString(R.string.downloads_queue_position, queuePosition), Icons.Filled.FormatListNumbered) else null,
                    if (started) ChipSpec(bytesText, Icons.Filled.Download) else sizeText?.let { ChipSpec(it, Icons.Filled.Download) },
                    elapsedChip,
                    if (started) resumableChip else null
                ),
                percent = pct.takeIf { started && it >= 0 },
                muted = true,
                actionIcon = Icons.Filled.Pause, actionLabel = pauseLabel, action = pause
            )
        }
        DownloadStatus.CONNECTING -> info(
            headline = context.getString(R.string.download_status_connecting),
            progress = DownloadRowProgress.Indeterminate,
            chips = listOfNotNull(sizeText?.let { ChipSpec(it, Icons.Filled.Download) }),
            actionIcon = Icons.Filled.Pause, actionLabel = pauseLabel, action = pause
        )
        DownloadStatus.ALLOCATING -> info(
            headline = context.getString(R.string.download_status_allocating, item.allocationProgress),
            progress = fraction(item.allocationProgress),
            chips = listOfNotNull(sizeText?.let { ChipSpec(it, Icons.Filled.Download) })
        )
        DownloadStatus.RETRYING -> info(
            headline = if (item.retryDelaySec > 0) context.getString(R.string.download_status_retrying_in, item.retryDelaySec)
            else context.getString(R.string.download_status_retrying),
            progress = DownloadRowProgress.Indeterminate,
            chips = listOfNotNull(if (item.bytesDownloaded > 0) ChipSpec(bytesText, Icons.Filled.Download) else null, elapsedChip),
            detail = item.errorMessage?.takeIf { it.isNotBlank() },
            hint = if (item.retryAttempt >= 5 || item.lastErrorWasServerError) context.getString(R.string.download_retry_hint) else null,
            muted = true,
            actionIcon = Icons.Filled.Pause, actionLabel = pauseLabel, action = pause
        )
        DownloadStatus.DOWNLOADING -> {
            val isSegmented = item.segmentsTotal > 0
            val pct = if (isSegmented) item.segmentsCompleted * 100 / item.segmentsTotal else item.progressPercent
            val speed = item.speedBytesPerSec
            val remaining = item.totalBytes - item.bytesDownloaded
            val etaSpeed = item.averageSpeedBytesPerSec().takeIf { it > 0L } ?: speed
            val chips = listOfNotNull(
                if (appearance.showSpeed && speed > 0L) ChipSpec(context.getString(R.string.download_speed_only, formatFileSize(speed)), Icons.Filled.Bolt, emphasized = true) else null,
                if (appearance.showEta && speed > 0L && item.totalBytes > 0L && remaining > 0L && etaSpeed > 0L)
                    ChipSpec(context.getString(R.string.downloads_eta_left, formatEta(context, remaining / etaSpeed)), Icons.Filled.Schedule, emphasized = true) else null,
                streamStageLabel(context, item)?.let { ChipSpec(it, Icons.Filled.Layers) },
                elapsedChip,
                resumableChip
            )
            info(
                headline = bytesText,
                progress = if (pct >= 0) DownloadRowProgress.Determinate(pct / 100f) else DownloadRowProgress.Indeterminate,
                chips = chips,
                percent = pct.takeIf { it >= 0 },
                actionIcon = if (item.resumable) Icons.Filled.Pause else null, actionLabel = pauseLabel,
                action = if (item.resumable) pause else null
            )
        }
        DownloadStatus.DECRYPTING -> {
            val total = item.segmentsTotal.coerceAtLeast(1)
            info(
                headline = context.getString(R.string.download_status_decrypting),
                progress = DownloadRowProgress.Determinate(item.segmentsCompleted.toFloat() / total),
                chips = listOf(ChipSpec(context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal), Icons.Filled.Layers))
            )
        }
        DownloadStatus.MUXING -> info(
            headline = muxStatusLabel(context, item),
            progress = muxProgressFraction(item)?.let { DownloadRowProgress.Determinate(it) } ?: DownloadRowProgress.Indeterminate,
            chips = listOfNotNull(sizeText?.let { ChipSpec(it, Icons.Filled.Download) })
        )
        DownloadStatus.CONVERTING -> info(
            headline = context.getString(R.string.download_status_converting, item.muxProgress),
            progress = fraction(item.muxProgress),
            chips = listOfNotNull(sizeText?.let { ChipSpec(it, Icons.Filled.Download) })
        )
        DownloadStatus.COPYING_TEMP -> info(
            headline = context.getString(R.string.download_status_copying_temp, item.copyProgress),
            progress = DownloadRowProgress.Determinate(item.copyProgress / 100f),
            chips = listOfNotNull(sizeText?.let { ChipSpec(it, Icons.Filled.Download) })
        )
        DownloadStatus.DELETING_TEMP -> info(
            headline = context.getString(R.string.download_status_deleting_temp),
            progress = DownloadRowProgress.Indeterminate
        )
        DownloadStatus.PAUSED -> {
            val pct = item.progressPercent
            val waiting = item.waitingForUnmetered || item.waitingForNetwork || item.waitingForSchedule || item.waitingForCustomSchedule
            val label = when {
                item.waitingForNetwork -> context.getString(R.string.download_paused_waiting_network)
                item.waitingForUnmetered -> context.getString(R.string.download_paused_waiting_unmetered)
                item.waitingForSchedule -> context.getString(R.string.download_paused_waiting_schedule)
                item.waitingForCustomSchedule -> context.getString(R.string.download_paused_waiting_custom_schedule, formatScheduledDateTime(context, item.scheduledStartAtMillis))
                else -> context.getString(R.string.download_paused)
            }
            info(
                headline = label,
                progress = if (pct >= 0) DownloadRowProgress.Determinate(pct / 100f) else DownloadRowProgress.None,
                chips = listOfNotNull(ChipSpec(bytesText, Icons.Filled.Download), elapsedChip, resumableChip),
                percent = pct.takeIf { it >= 0 },
                muted = true,
                actionIcon = if (waiting) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                actionLabel = if (waiting) pauseLabel else resumeLabel,
                action = if (waiting) pause else { { onResume(item.id) } }
            )
        }
        DownloadStatus.COMPLETE -> {
            val sizeStr = formatFileSize(item.bytesDownloaded)
            info(
                headline = if (item.startedAt > 0L) context.getString(R.string.download_info_with_time, sizeStr, formatRelativeTimestamp(item.startedAt)) else sizeStr,
                progress = DownloadRowProgress.Determinate(1f)
            )
        }
        DownloadStatus.FAILED -> {
            val failed = context.getString(R.string.download_status_failed_label)
            info(
                headline = if (item.startedAt > 0L) context.getString(R.string.download_info_with_time, failed, formatRelativeTimestamp(item.startedAt)) else failed,
                detail = item.errorMessage ?: context.getString(R.string.download_error_unknown),
                hint = if (item.lastErrorWasServerError) context.getString(R.string.download_retry_hint) else null,
                chips = listOfNotNull(if (item.bytesDownloaded > 0) ChipSpec(bytesText, Icons.Filled.Download) else null),
                isError = true,
                actionIcon = Icons.Filled.Refresh, actionLabel = retryLabel, action = { onRetry(item.id) }
            )
        }
    }
}

@Composable
internal fun InProgressHeader(
    count: Int,
    canPauseAll: Boolean,
    canResumeAll: Boolean,
    inset: Dp,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit
) {
    val colors = LocalModaFoxColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = inset, end = inset, top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "${stringResource(R.string.downloads_group_downloading)} · $count",
            color = colors.primary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.2.sp,
            modifier = Modifier.weight(1f)
        )
        if (count > 1 && canPauseAll) {
            Text(
                text = stringResource(R.string.downloads_pause_all),
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.12f))
                    .clickable(onClick = onPauseAll)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        } else if (count > 1 && canResumeAll) {
            Text(
                text = stringResource(R.string.downloads_resume_all),
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.primary.copy(alpha = 0.12f))
                    .clickable(onClick = onResumeAll)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActiveDownloadRow(
    item: DownloadItem,
    shape: Shape,
    isSelected: Boolean,
    isInSelectionMode: Boolean,
    onPause: (Int) -> Unit,
    onResume: (Int) -> Unit,
    onRetry: (Int) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMore: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalModaFoxColors.current
    val context = LocalContext.current
    val info = downloadStatusInfo(item, onPause, onResume, onRetry)
    val accent = when {
        info.isError -> colors.colorError
        info.muted -> colors.secondaryText
        else -> colors.primary
    }
    val cardColor by animateColorAsState(
        targetValue = if (isSelected) lerp(colors.cardBackground, colors.primary, 0.20f) else colors.cardBackground,
        label = "activeDownloadBg"
    )
    val subtitle = when (item.status) {
        DownloadStatus.DOWNLOADING -> buildList {
            add(info.headline)
            info.chips.filter { it.emphasized }.forEach { add(it.text) }
        }.joinToString(DOT)
        DownloadStatus.PAUSED -> buildList {
            add(info.headline)
            if (item.bytesDownloaded > 0L) {
                add(
                    if (item.totalBytes > 0L) {
                        context.getString(R.string.downloads_bytes_of, formatFileSize(item.bytesDownloaded), formatFileSize(item.totalBytes))
                    } else formatFileSize(item.bytesDownloaded)
                )
            }
        }.joinToString(DOT)
        DownloadStatus.QUEUED -> buildList {
            add(info.headline)
            if (item.totalBytes > 0L) add(formatFileSize(item.totalBytes))
        }.joinToString(DOT)
        DownloadStatus.FAILED -> info.detail?.takeIf { it.isNotBlank() } ?: info.headline
        else -> info.headline
    }

    SwipeActionsBox(
        enabled = !isInSelectionMode,
        shape = shape,
        startAction = if (info.action != null && info.actionIcon != null) {
            SwipeAction(info.actionLabel, info.actionIcon, colors.primary, colors.onPrimary, info.action)
        } else null,
        endAction = SwipeAction(stringResource(R.string.action_delete), Icons.Filled.Delete, colors.colorErrorContainer, colors.colorOnErrorContainer, onRemove),
        modifier = modifier.fillMaxWidth().padding(vertical = 1.5.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(cardColor)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(
                    start = 12.dp,
                    end = if (isInSelectionMode) 12.dp else 4.dp,
                    top = 10.dp,
                    bottom = 10.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DownloadThumb(
                item = item,
                modifier = Modifier.size(44.dp),
                requestPx = rememberPx(44.dp),
                corner = 12.dp,
                iconSize = 22.dp,
                selected = isSelected
            )
            Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.filename,
                        color = if (isSelected) colors.primary else colors.onSurface,
                        fontSize = 14.5.sp,
                        lineHeight = 19.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (info.percent != null) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${info.percent}%",
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(accent.copy(alpha = 0.12f))
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    color = if (info.isError) colors.colorError else colors.secondaryText,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
                if (info.progress != DownloadRowProgress.None) {
                    Spacer(Modifier.height(6.dp))
                    DownloadProgressBar(info.progress, accent)
                }
            }
            if (!isInSelectionMode) {
                if (info.action != null && info.actionIcon != null) {
                    Box(
                        modifier = Modifier
                            .padding(end = 2.dp)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.12f))
                            .clickable(onClick = info.action),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = info.actionIcon,
                            contentDescription = info.actionLabel,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = onMore, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.download_more_desc),
                        tint = colors.iconTint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadProgressBar(progress: DownloadRowProgress, color: Color) {
    val track = color.copy(alpha = 0.16f)
    val mod = Modifier.fillMaxWidth().height(3.5.dp).clip(CircleShape)
    when (progress) {
        DownloadRowProgress.None -> {}
        DownloadRowProgress.Indeterminate -> LinearProgressIndicator(modifier = mod, color = color, trackColor = track)
        is DownloadRowProgress.Determinate -> LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = mod, color = color, trackColor = track, drawStopIndicator = {})
    }
}

@Composable
internal fun PillButton(
    label: String,
    icon: ImageVector?,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false
) {
    val colors = LocalModaFoxColors.current
    val bg = when {
        danger -> colors.colorErrorContainer
        filled -> colors.primary
        else -> colors.surfaceVariant
    }
    val fg = when {
        danger -> colors.colorOnErrorContainer
        filled -> colors.onPrimary
        else -> colors.onSurface
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .height(42.dp)
            .clip(shape)
            .background(bg)
            .then(if (!filled && !danger) Modifier.border(1.dp, colors.divider, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DownloadsEmptyState(title: String, hint: String?, actionLabel: String?, onAction: () -> Unit) {
    val colors = LocalModaFoxColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(horizontal = 32.dp).padding(bottom = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            FoxInBoxIllustration(Modifier.width(176.dp))
            Text(
                title, color = colors.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 14.dp)
            )
            if (hint != null) {
                Text(
                    hint, color = colors.secondaryText, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            if (actionLabel != null) {
                PillButton(label = actionLabel, icon = null, filled = false, onClick = onAction, modifier = Modifier.padding(top = 20.dp))
            }
        }
    }
}
