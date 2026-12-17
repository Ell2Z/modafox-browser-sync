package org.modafox.browser.downloads

import org.modafox.browser.util.formatFileSize

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import android.os.SystemClock
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.app.NotificationCompat
import androidx.preference.PreferenceManager
import org.modafox.browser.R
import org.modafox.browser.ui.theme.resolveNotificationAccentColor
import org.modafox.browser.ui.theme.resolveNotificationErrorColor
import org.modafox.browser.util.runQuietly
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object DownloadNotificationHelper {

    const val DOWNLOAD_GROUP_KEY = "org.modafox.browser.downloads.GROUP"
    private const val COMPLETE_TAG = "org.modafox.browser.downloads.COMPLETE"
    private const val PROGRESS_NOTIFY_INTERVAL_MS = 1000L
    private const val GLOBAL_WINDOW_MS = 1000L
    private const val GLOBAL_PROGRESS_POSTS_PER_WINDOW = 4
    private const val REPOST_DELAY_MS = 1500L
    private const val COMPLETE_THUMB_PX = 192
    private const val DOT = " · "

    private val lastProgressPostAt = ConcurrentHashMap<Int, Long>()
    private val recentPosts = ArrayDeque<Long>()

    private fun recordPost(enforceLimit: Boolean): Boolean = synchronized(recentPosts) {
        val now = SystemClock.elapsedRealtime()
        while (recentPosts.isNotEmpty() && now - recentPosts.first() >= GLOBAL_WINDOW_MS) recentPosts.removeFirst()
        val withinBudget = recentPosts.size < GLOBAL_PROGRESS_POSTS_PER_WINDOW
        if (withinBudget || !enforceLimit) recentPosts.addLast(now)
        withinBudget
    }

    private fun takeGlobalSlot(force: Boolean): Boolean = recordPost(enforceLimit = !force)

    private fun stateKey(item: DownloadItem): String =
        "${item.status}|${item.waitingForNetwork}|${item.waitingForUnmetered}|${item.waitingForSchedule}|${item.waitingForCustomSchedule}"

    private fun activeWorkingItems(): List<DownloadItem> =
        ModaFoxDownloadManager.downloadsFlow.value.filter { it.status in DownloadStatus.ACTIVELY_WORKING }

    private fun isStillWorking(id: Int): Boolean {
        val status = ModaFoxDownloadManager.downloadsFlow.value.firstOrNull { it.id == id }?.status ?: return false
        return status in DownloadStatus.ACTIVELY_WORKING
    }

    private fun targetNotificationIdForActive(itemId: Int): Int {
        val active = activeWorkingItems()
        return if (active.size == 1 && active[0].id == itemId) {
            DownloadForegroundService.FOREGROUND_ID
        } else {
            itemId
        }
    }

    private fun shouldPostProgress(id: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        val last = lastProgressPostAt[id]
        if (last != null && now - last < PROGRESS_NOTIFY_INTERVAL_MS) return false
        if (!isStillWorking(id)) return false
        if (!takeGlobalSlot(force = false)) return false
        lastProgressPostAt[id] = now
        return true
    }

    fun showProgressNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postProgressNotification(context, item)
    }

    fun showCopyingTempNotificationThrottled(context: Context, item: DownloadItem) {
        if (shouldPostProgress(item.id)) postCopyingTempNotification(context, item)
    }

    private fun notifyReplacing(nm: NotificationManager, item: DownloadItem, notification: Notification) {
        val calm = takeGlobalSlot(force = true)
        nm.cancel(item.id)
        nm.notify(item.id, notification)
        if (calm) return
        val expected = stateKey(item)
        ModaFoxDownloadManager.applicationScope.launch {
            delay(REPOST_DELAY_MS)
            val latest = ModaFoxDownloadManager.downloadsFlow.value.firstOrNull { it.id == item.id } ?: return@launch
            if (!ModaFoxDownloadManager.isRemoved(item.id) && stateKey(latest) == expected) {
                takeGlobalSlot(force = true)
                nm.notify(item.id, notification)
            }
        }
    }

    fun cancelCompleteNotification(context: Context, id: Int) {
        context.getSystemService(NotificationManager::class.java).cancel(COMPLETE_TAG, id)
    }

    fun createNotificationChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        runQuietly { nm.deleteNotificationChannel(ModaFoxDownloadManager.LEGACY_CHANNEL_ID) }
        val progressChannel = NotificationChannel(
            ModaFoxDownloadManager.CHANNEL_ID,
            context.getString(R.string.download_notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.download_notification_channel_desc)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        nm.createNotificationChannel(progressChannel)
        val eventChannel = NotificationChannel(
            ModaFoxDownloadManager.EVENT_CHANNEL_ID,
            context.getString(R.string.download_event_notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.download_event_notification_channel_desc)
        }
        nm.createNotificationChannel(eventChannel)
    }

    fun buildForegroundNotification(context: Context): Notification {
        val active = activeWorkingItems()
        val single = active.singleOrNull()
        return if (single != null) {
            buildProgressNotificationForItem(context, single, grouped = false)
        } else {
            buildSummaryNotification(context, active.size)
        }
    }

    fun syncActiveForegroundTransition(context: Context, nm: NotificationManager?) {
        val active = activeWorkingItems()
        if (active.size == 1) {
            val single = active[0]
            nm?.cancel(single.id)
            nm?.notify(DownloadForegroundService.FOREGROUND_ID, buildProgressNotificationForItem(context, single, grouped = false))
        } else if (active.size > 1) {
            nm?.notify(DownloadForegroundService.FOREGROUND_ID, buildSummaryNotification(context, active.size))
            active.forEach { item ->
                nm?.notify(item.id, buildProgressNotificationForItem(context, item, grouped = true))
            }
        }
    }

    fun buildSummaryNotification(context: Context, activeCount: Int): Notification {
        val downloadsPi = downloadsPendingIntent(context, 0)
        val text = if (activeCount > 0)
            context.resources.getQuantityString(R.plurals.download_notification_group_summary, activeCount, activeCount)
        else
            context.getString(R.string.download_foreground_notification_text)
        return NotificationCompat.Builder(context, ModaFoxDownloadManager.CHANNEL_ID)
            .setContentTitle(context.getString(R.string.download_foreground_notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_download_24)
            .setColor(resolveNotificationAccentColor(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(downloadsPi)
            .setGroup(DOWNLOAD_GROUP_KEY)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
            .build()
    }

    fun showQueuedNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        val builder = NotificationCompat.Builder(context, ModaFoxDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download_24)
            .setColor(resolveNotificationAccentColor(context))
            .setContentTitle(item.filename)
            .setContentText(context.getString(R.string.download_status_queued))
            .setContentIntent(downloadsPendingIntent(context, item.id + 50000))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setProgress(0, 0, false)
        if (activeWorkingItems().size > 1) {
            builder.setGroup(DOWNLOAD_GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        }
        if (appearance(context).notifActions) {
            builder.addAction(0, context.getString(R.string.action_pause), pausePendingIntent(context, item.id))
            builder.addAction(0, context.getString(R.string.action_cancel), cancelPendingIntent(context, item.id))
        }
        nm.notify(item.id, builder.build())
    }

    fun showProgressNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        postProgressNotification(context, item)
    }

    private fun postProgressNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        val nm = context.getSystemService(NotificationManager::class.java)
        val targetId = targetNotificationIdForActive(item.id)
        val grouped = targetId != DownloadForegroundService.FOREGROUND_ID
        if (!grouped) nm.cancel(item.id)
        nm.notify(targetId, buildProgressNotificationForItem(context, item, grouped = grouped))
    }

    private fun buildProgressNotificationForItem(
        context: Context,
        item: DownloadItem,
        grouped: Boolean
    ): Notification {
        val appearance = appearance(context)
        val statusText: String
        val subText: String?
        val metaText: String?
        val indeterminate: Boolean
        val progress: Int
        val showPause: Boolean

        when (item.status) {
            DownloadStatus.CONNECTING -> {
                val sizeStr = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else null
                statusText = sizeStr ?: context.getString(R.string.download_status_connecting)
                subText = context.getString(R.string.download_status_connecting)
                metaText = null
                indeterminate = true
                progress = 0
                showPause = true
            }
            DownloadStatus.ALLOCATING -> {
                val pct = item.allocationProgress
                val allocStr = context.getString(R.string.download_status_allocating, pct)
                statusText = if (item.totalBytes > 0) formatFileSize(item.totalBytes) else allocStr
                subText = if (pct > 0) "$pct%" else allocStr
                metaText = if (item.totalBytes > 0) allocStr else null
                indeterminate = pct == 0
                progress = pct
                showPause = false
            }
            DownloadStatus.RETRYING -> {
                val pct = item.progressPercent
                val sizeStr = when {
                    item.bytesDownloaded > 0 && pct >= 0 && item.totalBytes > 0 ->
                        context.getString(R.string.download_status_progress, pct, formatFileSize(item.bytesDownloaded), formatFileSize(item.totalBytes))
                    item.bytesDownloaded > 0 && pct >= 0 ->
                        context.getString(R.string.download_status_progress_unknown_total, pct, formatFileSize(item.bytesDownloaded))
                    item.bytesDownloaded > 0 ->
                        context.getString(R.string.download_status_progress_indeterminate, formatFileSize(item.bytesDownloaded))
                    item.totalBytes > 0 -> formatFileSize(item.totalBytes)
                    else -> null
                }
                val retryStr = if (item.retryDelaySec > 0)
                    context.getString(R.string.download_status_retrying_in, item.retryDelaySec)
                else
                    context.getString(R.string.download_status_retrying)
                statusText = sizeStr ?: retryStr
                subText = retryStr
                metaText = if (sizeStr != null) retryStr else null
                indeterminate = true
                progress = 0
                showPause = true
            }
            DownloadStatus.DECRYPTING -> {
                val total = item.segmentsTotal.coerceAtLeast(1)
                val pct = item.segmentsCompleted * 100 / total
                statusText = context.getString(R.string.download_status_decrypting)
                subText = "$pct%"
                metaText = context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal)
                indeterminate = false
                progress = pct
                showPause = false
            }
            DownloadStatus.MUXING -> {
                statusText = muxStatusLabel(context, item)
                metaText = null
                val muxFraction = muxProgressFraction(item)
                indeterminate = muxFraction == null
                progress = ((muxFraction ?: 0f) * 100).toInt()
                subText = if (!indeterminate) "$progress%" else statusText
                showPause = false
            }
            DownloadStatus.CONVERTING -> {
                val pct = item.muxProgress
                statusText = context.getString(R.string.download_status_converting, pct)
                subText = if (pct > 0) "$pct%" else statusText
                metaText = null
                indeterminate = pct <= 0
                progress = pct
                showPause = false
            }
            DownloadStatus.COPYING_TEMP -> {
                val pct = item.copyProgress
                statusText = context.getString(R.string.download_copying_temp_notification, pct)
                subText = if (pct > 0) "$pct%" else statusText
                metaText = null
                indeterminate = pct == 0
                progress = pct
                showPause = false
            }
            DownloadStatus.DELETING_TEMP -> {
                statusText = context.getString(R.string.download_deleting_temp_notification)
                subText = statusText
                metaText = null
                indeterminate = true
                progress = 0
                showPause = false
            }
            else -> {
                val pct = item.progressPercent
                val downloaded = formatFileSize(item.bytesDownloaded)
                statusText = if (item.totalBytes > 0) {
                    context.getString(R.string.downloads_bytes_of, downloaded, formatFileSize(item.totalBytes))
                } else {
                    downloaded
                }
                val speedEtaText = if (appearance.notifSpeed) buildSpeedEtaText(context, item) else null
                val etaOnly = if (appearance.notifSpeed) buildEtaOnly(context, item) else null
                val segmentText = if (item.segmentsTotal > 0) context.getString(R.string.download_status_segment_progress, item.segmentsCompleted, item.segmentsTotal) else null
                val combinedMeta = listOfNotNull(streamStageLabel(context, item), segmentText, speedEtaText)
                metaText = if (combinedMeta.isEmpty()) null else combinedMeta.joinToString(DOT)
                subText = listOfNotNull(
                    pct.takeIf { it >= 0 }?.let { "$it%" },
                    etaOnly
                ).joinToString(DOT).takeIf { it.isNotEmpty() }
                indeterminate = pct < 0
                progress = pct.coerceAtLeast(0)
                showPause = item.resumable
            }
        }

        val downloadsPi = downloadsPendingIntent(context, item.id + 50000)
        val contentText = if (metaText != null) "$statusText$DOT$metaText" else statusText

        if (appearance.notifLiveUpdate && canPostLiveUpdates(context)) {
            val live = runCatching {
                buildLiveProgressNotification(
                    context = context,
                    item = item,
                    appearance = appearance,
                    contentText = contentText,
                    subText = subText,
                    progress = progress,
                    indeterminate = indeterminate,
                    showPause = showPause,
                    grouped = grouped,
                    contentIntent = downloadsPi
                )
            }.getOrNull()
            if (live != null) return live
        }

        val builder = NotificationCompat.Builder(context, ModaFoxDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download_24)
            .setColor(resolveNotificationAccentColor(context))
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setSubText(subText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(downloadsPi)

        if (grouped) {
            builder.setGroup(DOWNLOAD_GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        }

        if (appearance.notifProgress) {
            builder.setProgress(100, progress, indeterminate)
        }

        if (appearance.notifActions) {
            if (showPause) {
                builder.addAction(0, context.getString(R.string.action_pause), pausePendingIntent(context, item.id))
            }
            builder.addAction(0, context.getString(R.string.action_cancel), cancelPendingIntent(context, item.id))
        }

        return builder.build()
    }

    fun showAllocationNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        postProgressNotification(context, item)
    }

    fun showCopyingTempNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        postCopyingTempNotification(context, item)
    }

    private fun postCopyingTempNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        lastProgressPostAt[item.id] = SystemClock.elapsedRealtime()
        val nm = context.getSystemService(NotificationManager::class.java)
        val targetId = targetNotificationIdForActive(item.id)
        val grouped = targetId != DownloadForegroundService.FOREGROUND_ID
        if (!grouped) nm.cancel(item.id)
        nm.notify(targetId, buildProgressNotificationForItem(context, item, grouped = grouped))
    }

    fun showDeletingTempNotification(context: Context, item: DownloadItem) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        takeGlobalSlot(force = true)
        val nm = context.getSystemService(NotificationManager::class.java)
        val targetId = targetNotificationIdForActive(item.id)
        val grouped = targetId != DownloadForegroundService.FOREGROUND_ID
        if (!grouped) nm.cancel(item.id)
        nm.notify(targetId, buildProgressNotificationForItem(context, item, grouped = grouped))
    }

    fun showPausedNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_paused),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_resume),
            actionPendingIntent = resumePendingIntent(context, item.id)
        )
    }

    fun showWaitingUnmeteredNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_waiting_unmetered),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    fun showWaitingNetworkNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_waiting_network),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    fun showWaitingScheduleNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(R.string.download_notification_waiting_schedule),
            includeElapsed = true,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    fun showWaitingCustomScheduleNotification(context: Context, item: DownloadItem) {
        showWaitingStateNotification(
            context, item,
            label = context.getString(
                R.string.download_notification_waiting_custom_schedule,
                formatScheduledDateTime(context, item.scheduledStartAtMillis)
            ),
            includeElapsed = false,
            actionLabel = context.getString(R.string.action_pause),
            actionPendingIntent = pausePendingIntent(context, item.id)
        )
    }

    private fun showWaitingStateNotification(
        context: Context,
        item: DownloadItem,
        label: String,
        includeElapsed: Boolean,
        actionLabel: String,
        actionPendingIntent: PendingIntent
    ) {
        if (ModaFoxDownloadManager.isRemoved(item.id)) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val pct = item.progressPercent
        val progressText = buildPausedProgressText(context, item)
        val metaLabel = if (includeElapsed) {
            val elapsedSec = item.activeElapsedMs / 1000L
            if (elapsedSec >= 1L) "$label$DOT${formatElapsed(elapsedSec)}" else label
        } else label
        val contentText = if (progressText != null) "$progressText$DOT$metaLabel" else metaLabel

        val appearance = appearance(context)
        val builder = NotificationCompat.Builder(context, ModaFoxDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download_pause_24)
            .setColor(resolveNotificationAccentColor(context))
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setContentIntent(downloadsPendingIntent(context, item.id + 50000))
            .setOngoing(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
        if (appearance.notifProgress) {
            builder.setProgress(100, pct.coerceAtLeast(0), false)
        }
        if (appearance.notifActions) {
            builder.addAction(0, actionLabel, actionPendingIntent)
            builder.addAction(0, context.getString(R.string.action_cancel), cancelPendingIntent(context, item.id))
        }
        notifyReplacing(nm, item, builder.build())
    }

    fun showCompleteNotification(context: Context, item: DownloadItem) {
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(item.id)
        if (item.file == null && item.contentUri == null) {
            return
        }

        val openIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(DownloadsActivity.EXTRA_OPEN_ID, item.id)
        }
        val openPi = PendingIntent.getActivity(
            context, item.id + 10000, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val downloadsPi = downloadsPendingIntent(context, item.id + 20000)

        val completeLabel = context.getString(R.string.download_notification_complete)
        val sizeSubText = if (item.bytesDownloaded > 0L) formatFileSize(item.bytesDownloaded) else null

        val appearance = appearance(context)
        fun buildComplete(thumb: Bitmap?): Notification {
            val builder = NotificationCompat.Builder(
                context,
                if (appearance.notifQuietComplete) ModaFoxDownloadManager.CHANNEL_ID else ModaFoxDownloadManager.EVENT_CHANNEL_ID
            )
                .setSmallIcon(R.drawable.ic_stat_download_done_24)
                .setColor(resolveNotificationAccentColor(context))
                .setContentTitle(item.filename)
                .setContentText(completeLabel)
                .setSubText(sizeSubText)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setOngoing(false)
                .setOnlyAlertOnce(true)
                .setContentIntent(downloadsPi)
            if (thumb != null) {
                builder.setLargeIcon(thumb)
                if (downloadFileKind(item.filename) == DownloadFileKind.IMAGE) {
                    builder.setStyle(
                        NotificationCompat.BigPictureStyle()
                            .bigPicture(thumb)
                            .bigLargeIcon(null as Bitmap?)
                    )
                }
            }
            if (appearance.notifActions) {
                builder.addAction(0, context.getString(R.string.action_open), openPi)
            }
            return builder.build()
        }
        takeGlobalSlot(force = true)
        nm.notify(COMPLETE_TAG, item.id, buildComplete(null))

        val thumbKey = DownloadThumbnailLoader.keyFor(item, COMPLETE_THUMB_PX)
        if (thumbKey != null) {
            val appCtx = context.applicationContext
            ModaFoxDownloadManager.applicationScope.launch(Dispatchers.IO) {
                val bmp = DownloadThumbnailLoader.load(appCtx, item, thumbKey, COMPLETE_THUMB_PX)
                    ?.bitmap?.asAndroidBitmap() ?: return@launch
                if (ModaFoxDownloadManager.isRemoved(item.id)) return@launch
                if (nm.activeNotifications.none { it.tag == COMPLETE_TAG && it.id == item.id }) return@launch
                nm.notify(COMPLETE_TAG, item.id, buildComplete(bmp))
            }
        }
    }

    fun showFailedNotification(context: Context, item: DownloadItem) {
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        val downloadsPi = downloadsPendingIntent(context, item.id + 30000)
        val baseLabel = context.getString(R.string.download_notification_failed)
        val reason = item.errorMessage?.takeIf { it.isNotBlank() }
        val contentText = if (reason != null) "$baseLabel$DOT$reason" else baseLabel
        val builder = NotificationCompat.Builder(context, ModaFoxDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download_error_24)
            .setColor(resolveNotificationErrorColor(context))
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(downloadsPi)
        if (appearance(context).notifActions) {
            builder.addAction(0, context.getString(R.string.downloads_action_retry), retryPendingIntent(context, item.id))
        }
        notifyReplacing(nm, item, builder.build())
    }

    fun showRetryingNotification(context: Context, item: DownloadItem) {
        lastProgressPostAt.remove(item.id)
        val nm = context.getSystemService(NotificationManager::class.java)
        val downloadsPi = downloadsPendingIntent(context, item.id + 60000)
        val retryText = if (item.retryDelaySec > 0)
            context.getString(R.string.download_notification_retrying_in, item.retryDelaySec)
        else
            context.getString(R.string.download_notification_retrying)
        val targetId = targetNotificationIdForActive(item.id)
        val grouped = targetId != DownloadForegroundService.FOREGROUND_ID
        if (!grouped) nm.cancel(item.id)
        val builder = NotificationCompat.Builder(context, ModaFoxDownloadManager.EVENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download_pause_24)
            .setColor(resolveNotificationAccentColor(context))
            .setContentTitle(item.filename)
            .setContentText(retryText)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(downloadsPi)
        if (grouped) {
            builder.setGroup(DOWNLOAD_GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
        }
        if (appearance(context).notifActions) {
            builder.addAction(0, context.getString(R.string.action_pause), pausePendingIntent(context, item.id))
            builder.addAction(0, context.getString(R.string.action_cancel), cancelPendingIntent(context, item.id))
        }
        takeGlobalSlot(force = true)
        nm.notify(targetId, builder.build())
    }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun supportsLiveUpdates(): Boolean {
        if (isXiaomiHyperOs()) return false
        return when {
            Build.VERSION.SDK_INT > Build.VERSION_CODES.BAKLAVA -> true
            Build.VERSION.SDK_INT == Build.VERSION_CODES.BAKLAVA -> sdkIntFull() >= Build.VERSION_CODES_FULL.BAKLAVA_1
            else -> false
        }
    }

    private fun isXiaomiHyperOs(): Boolean {
        val brand = Build.BRAND.lowercase()
        val manufacturer = Build.MANUFACTURER.lowercase()
        return manufacturer == "xiaomi" || brand == "xiaomi" || brand == "redmi" || brand == "poco"
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun sdkIntFull(): Int = runCatching { Build.VERSION.SDK_INT_FULL }.getOrDefault(0)

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.BAKLAVA)
    fun canPostLiveUpdates(context: Context): Boolean =
        supportsLiveUpdates() &&
            runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrDefault(false)

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildLiveProgressNotification(
        context: Context,
        item: DownloadItem,
        appearance: DownloadAppearance,
        contentText: String,
        subText: String?,
        progress: Int,
        indeterminate: Boolean,
        showPause: Boolean,
        grouped: Boolean,
        contentIntent: PendingIntent
    ): Notification {
        val builder = Notification.Builder(context, ModaFoxDownloadManager.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download_24)
            .setColor(resolveNotificationAccentColor(context))
            .setContentTitle(item.filename)
            .setContentText(contentText)
            .setSubText(subText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentIntent(contentIntent)
            .setRequestPromotedOngoing(true)

        if (grouped) {
            builder.setGroup(DOWNLOAD_GROUP_KEY)
                .setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        }

        if (!indeterminate) {
            builder.setShortCriticalText("$progress%")
        }

        if (appearance.notifProgress) {
            builder.setStyle(
                Notification.ProgressStyle()
                    .setProgress(progress)
                    .setProgressIndeterminate(indeterminate)
            )
        } else {
            builder.setStyle(Notification.BigTextStyle().bigText(contentText))
        }

        if (appearance.notifActions) {
            if (showPause) {
                builder.addAction(
                    liveAction(context, android.R.drawable.ic_media_pause, R.string.action_pause, pausePendingIntent(context, item.id))
                )
            }
            builder.addAction(
                liveAction(context, android.R.drawable.ic_menu_close_clear_cancel, R.string.action_cancel, cancelPendingIntent(context, item.id))
            )
        }

        return builder.build()
    }

    private fun liveAction(context: Context, iconRes: Int, labelRes: Int, intent: PendingIntent): Notification.Action =
        Notification.Action.Builder(Icon.createWithResource(context, iconRes), context.getString(labelRes), intent).build()

    private fun appearance(context: Context): DownloadAppearance =
        DownloadAppearance.read(PreferenceManager.getDefaultSharedPreferences(context))

    private fun downloadsPendingIntent(context: Context, requestCode: Int): PendingIntent {
        val downloadsIntent = Intent(context, DownloadsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            context, requestCode, downloadsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun pausePendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 40000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_PAUSE
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun resumePendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 50000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_RESUME
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun cancelPendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 70000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_CANCEL
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun retryPendingIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id + 80000,
            Intent(context, DownloadActionReceiver::class.java).apply {
                action = DownloadActionReceiver.ACTION_RETRY
                putExtra(DownloadActionReceiver.EXTRA_ID, id)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun buildPausedProgressText(context: Context, item: DownloadItem): String? {
        val pct = item.progressPercent
        return when {
            pct >= 0 && item.totalBytes > 0 ->
                context.getString(R.string.download_status_progress, pct, formatFileSize(item.bytesDownloaded), formatFileSize(item.totalBytes))
            pct >= 0 ->
                context.getString(R.string.download_status_progress_unknown_total, pct, formatFileSize(item.bytesDownloaded))
            item.bytesDownloaded > 0 ->
                context.getString(R.string.download_status_progress_indeterminate, formatFileSize(item.bytesDownloaded))
            else -> null
        }
    }

    private fun buildEtaOnly(context: Context, item: DownloadItem): String? {
        val speed = item.speedBytesPerSec
        if (speed <= 0L || item.totalBytes <= 0L) return null
        val remaining = item.totalBytes - item.bytesDownloaded
        if (remaining <= 0L) return null
        val etaSpeed = item.averageSpeedBytesPerSec().takeIf { it > 0L } ?: speed
        return formatEta(context, remaining / etaSpeed)
    }

    private fun buildSpeedEtaText(context: Context, item: DownloadItem): String? {
        val speed = item.speedBytesPerSec
        val elapsedMs = item.activeElapsedMs +
            if (item.activeStartedAt > 0L) System.currentTimeMillis() - item.activeStartedAt else 0L
        val elapsedStr = if (elapsedMs >= 1000L) formatElapsed(elapsedMs / 1000L) else null
        if (speed <= 0L) return elapsedStr
        val remaining = item.totalBytes - item.bytesDownloaded
        val speedEta = if (item.totalBytes <= 0L || remaining <= 0L)
            context.getString(R.string.download_speed_only, formatFileSize(speed))
        else {
            val etaSpeed = item.averageSpeedBytesPerSec().takeIf { it > 0L } ?: speed
            context.getString(R.string.download_speed_eta, formatFileSize(speed), formatEta(context, remaining / etaSpeed))
        }
        return if (elapsedStr != null) "$speedEta$DOT$elapsedStr" else speedEta
    }

    private fun formatElapsed(seconds: Long): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
        else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    }

    private fun formatEta(context: Context, seconds: Long): String = when {
        seconds < 60 -> context.getString(R.string.download_eta_seconds, seconds)
        seconds < 3600 -> context.getString(R.string.download_eta_minutes, seconds / 60, seconds % 60)
        else -> context.getString(R.string.download_eta_hours, seconds / 3600, (seconds % 3600) / 60)
    }
}
