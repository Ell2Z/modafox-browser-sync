package org.modafox.browser.update

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.downloads.ModaFoxDownloadManager
import org.modafox.browser.ui.theme.resolveNotificationAccentColor
import org.modafox.browser.ui.theme.resolveNotificationErrorColor
import org.modafox.browser.util.LocaleHelper
import org.modafox.browser.util.runQuietly

class UpdateDownloadService : Service() {

    companion object {
        internal const val ACTION_CANCEL_UPDATE = "org.modafox.browser.UPDATE_CANCEL"
        private const val ACTION_STOP = "org.modafox.browser.UPDATE_SERVICE_STOP"
        private const val PROGRESS_NOTIFICATION_ID = 9050
        private const val RESULT_NOTIFICATION_ID = 9051
        private const val WAKE_LOCK_TIMEOUT_MS = 30 * 60 * 1000L

        @Volatile
        private var running = false

        fun start(context: Context) {
            val appCtx = context.applicationContext
            ModaFoxDownloadManager.createNotificationChannel(appCtx)
            val intent = Intent(appCtx, UpdateDownloadService::class.java)
            runQuietly { ContextCompat.startForegroundService(appCtx, intent) }
        }

        fun stop(context: Context) {
            val appCtx = context.applicationContext
            if (!running) {
                appCtx.getSystemService(NotificationManager::class.java)?.cancel(PROGRESS_NOTIFICATION_ID)
                return
            }
            runQuietly {
                appCtx.startService(
                    Intent(appCtx, UpdateDownloadService::class.java).apply { action = ACTION_STOP }
                )
            }
        }

        fun updateProgressNotification(
            context: Context,
            version: String,
            statusText: String,
            subText: String,
            percentage: Int,
            indeterminate: Boolean
        ) {
            val appCtx = context.applicationContext
            ModaFoxDownloadManager.createNotificationChannel(appCtx)
            val notification = buildProgressNotification(
                context = appCtx,
                version = version,
                statusText = statusText,
                subText = subText,
                percentage = percentage,
                indeterminate = indeterminate
            )
            runQuietly {
                appCtx.getSystemService(NotificationManager::class.java)
                    ?.notify(PROGRESS_NOTIFICATION_ID, notification)
            }
        }

        fun showReadyToInstallNotification(context: Context, version: String) {
            val appCtx = context.applicationContext
            ModaFoxDownloadManager.createNotificationChannel(appCtx)
            val openPi = openUpdatePendingIntent(appCtx, 9051)
            val notification = NotificationCompat.Builder(appCtx, ModaFoxDownloadManager.EVENT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download_done_24)
                .setColor(resolveNotificationAccentColor(appCtx))
                .setContentTitle(appCtx.getString(R.string.update_notification_ready_title, version))
                .setContentText(appCtx.getString(R.string.update_notification_ready_message))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .addAction(0, appCtx.getString(R.string.update_install_now), openPi)
                .build()
            runQuietly {
                appCtx.getSystemService(NotificationManager::class.java)
                    ?.notify(RESULT_NOTIFICATION_ID, notification)
            }
        }

        fun showFailedNotification(context: Context, checksumMismatch: Boolean) {
            val appCtx = context.applicationContext
            ModaFoxDownloadManager.createNotificationChannel(appCtx)
            val openPi = openUpdatePendingIntent(appCtx, 9052)
            val message = appCtx.getString(
                if (checksumMismatch) R.string.update_checksum_failed_message
                else R.string.update_download_failed_message
            )
            val notification = NotificationCompat.Builder(appCtx, ModaFoxDownloadManager.EVENT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download_error_24)
                .setColor(resolveNotificationErrorColor(appCtx))
                .setContentTitle(appCtx.getString(R.string.update_download_failed_title))
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setContentIntent(openPi)
                .setAutoCancel(true)
                .build()
            runQuietly {
                appCtx.getSystemService(NotificationManager::class.java)
                    ?.notify(RESULT_NOTIFICATION_ID, notification)
            }
        }

        fun cancelResultNotification(context: Context) {
            runQuietly {
                context.applicationContext
                    .getSystemService(NotificationManager::class.java)
                    ?.cancel(RESULT_NOTIFICATION_ID)
            }
        }

        private fun openUpdatePendingIntent(context: Context, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                action = MainActivity.ACTION_OPEN_UPDATE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun cancelPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, UpdateActionReceiver::class.java).apply {
                action = ACTION_CANCEL_UPDATE
            }
            return PendingIntent.getBroadcast(
                context,
                9053,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        internal fun buildProgressNotification(
            context: Context,
            version: String,
            statusText: String,
            subText: String,
            percentage: Int,
            indeterminate: Boolean
        ): Notification {
            val title = if (version.isNotEmpty()) {
                context.getString(R.string.update_notification_downloading_title, version)
            } else {
                context.getString(R.string.update_download_dialog_title)
            }
            val contentText = subText.ifEmpty { statusText }
            val builder = NotificationCompat.Builder(context, ModaFoxDownloadManager.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_download_24)
                .setColor(resolveNotificationAccentColor(context))
                .setContentTitle(title)
                .setContentText(contentText)
                .setContentIntent(openUpdatePendingIntent(context, 9050))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setProgress(100, percentage.coerceIn(0, 100), indeterminate)
                .addAction(0, context.getString(R.string.action_cancel), cancelPendingIntent(context))
            if (subText.isNotEmpty() && statusText.isNotEmpty() && statusText != subText) {
                builder.setSubText(if (indeterminate) null else "$percentage%")
            }
            return builder.build()
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ModaFoxDownloadManager.createNotificationChannel(this)
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ModaFox:updateDownload")?.apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !UpdateChecker.isDownloadActive()) {
            running = false
            releaseWakeLock()
            runQuietly { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
            return START_NOT_STICKY
        }

        val snapshot = UpdateChecker.activeNotificationSnapshot(this)
        val notification = buildProgressNotification(
            context = this,
            version = snapshot.version,
            statusText = snapshot.statusText,
            subText = snapshot.subText,
            percentage = snapshot.percentage,
            indeterminate = snapshot.indeterminate
        )

        val promoted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(PROGRESS_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(PROGRESS_NOTIFICATION_ID, notification)
            }
        }.isSuccess

        if (!promoted) {
            running = false
            stopSelf()
            return START_NOT_STICKY
        }

        running = true
        wakeLock?.let { if (!it.isHeld) it.acquire(WAKE_LOCK_TIMEOUT_MS) }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        running = false
        releaseWakeLock()
        runQuietly { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        releaseWakeLock()
        super.onDestroy()
    }

    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) runQuietly { it.release() } }
    }
}

class UpdateActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == UpdateDownloadService.ACTION_CANCEL_UPDATE) {
            UpdateChecker.cancelActiveDownload(context)
        }
    }
}
