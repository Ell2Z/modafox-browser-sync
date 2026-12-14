package org.modafox.browser.browser.webview

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.delegates.WEB_NOTIFICATION_CHANNEL_ID
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

object GeckoWebNotifications : WebNotificationDelegate {

    const val ACTION_CLICK = "org.modafox.browser.WEB_NOTIFICATION_CLICK"
    const val ACTION_DISMISS = "org.modafox.browser.WEB_NOTIFICATION_DISMISS"
    const val EXTRA_KEY = "org.modafox.browser.EXTRA_WEB_NOTIFICATION_KEY"
    const val EXTRA_URL = "org.modafox.browser.EXTRA_WEB_NOTIFICATION_URL"

    private const val NOTIF_TAG_PREFIX = "modafox_web_notif:"
    private val idSeq = AtomicInteger(20_000)

    private data class ActiveNotification(
        val id: Int,
        val tag: String,
        val notification: WebNotification
    )

    private val active = ConcurrentHashMap<String, ActiveNotification>()

    private fun appContextOrNull(): Context? = ModaFoxGecko.appContextOrNull()

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(WEB_NOTIFICATION_CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                WEB_NOTIFICATION_CHANNEL_ID,
                context.getString(R.string.web_notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.web_notification_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun keyFor(notification: WebNotification): String {
        val origin = notification.origin.orEmpty()
        val tag = notification.tag.orEmpty()
        return if (tag.isNotEmpty()) "$origin|$tag" else "$origin|${System.identityHashCode(notification)}"
    }

    override fun onShowNotification(notification: WebNotification) {
        val context = appContextOrNull() ?: run {
            runCatching { notification.dismiss() }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runCatching { notification.dismiss() }
            return
        }

        ensureChannel(context)
        val key = keyFor(notification)
        val existing = active[key]
        val notifId = existing?.id ?: idSeq.incrementAndGet()
        val notifTag = "$NOTIF_TAG_PREFIX$key"
        active[key] = ActiveNotification(notifId, notifTag, notification)

        val originUrl = notification.origin.orEmpty()
        val host = runCatching { Uri.parse(originUrl).host }.getOrNull().orEmpty()
        val targetUrl = notification.source?.takeIf { it.startsWith("http", ignoreCase = true) }
            ?: originUrl.takeIf { it.startsWith("http", ignoreCase = true) }
        val title = notification.title?.takeIf { it.isNotBlank() } ?: host.ifBlank { context.getString(R.string.app_name) }
        val body = notification.text.orEmpty()

        val clickIntent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_CLICK
            putExtra(MainActivity.EXTRA_INTERNAL_TOKEN, MainActivity.INTERNAL_LAUNCH_TOKEN)
            putExtra(EXTRA_KEY, key)
            if (!targetUrl.isNullOrBlank()) putExtra(EXTRA_URL, targetUrl)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val clickPending = PendingIntent.getActivity(
            context,
            notifId,
            clickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, WebNotificationDismissReceiver::class.java).apply {
            action = ACTION_DISMISS
            putExtra(EXTRA_KEY, key)
        }
        val dismissPending = PendingIntent.getBroadcast(
            context,
            notifId,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, WEB_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setSilent(notification.silent)
            .setContentIntent(clickPending)
            .setDeleteIntent(dismissPending)
        if (host.isNotBlank()) builder.setSubText(host)
        if (body.isNotBlank()) {
            builder.setContentText(body)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(body))
        }

        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm == null) {
            active.remove(key)
            runCatching { notification.dismiss() }
            return
        }
        nm.notify(notifTag, notifId, builder.build())
        runCatching { notification.show() }
    }

    override fun onCloseNotification(notification: WebNotification) {
        val context = appContextOrNull()
        val key = keyFor(notification)
        val entry = active.remove(key)
        if (entry != null && context != null) {
            context.getSystemService(NotificationManager::class.java)?.cancel(entry.tag, entry.id)
        }
    }

    fun handleClick(key: String): Boolean {
        val entry = active.remove(key) ?: return false
        runCatching { entry.notification.click() }
        return true
    }

    fun handleDismiss(key: String) {
        val entry = active.remove(key) ?: return
        runCatching { entry.notification.dismiss() }
    }
}

class WebNotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != GeckoWebNotifications.ACTION_DISMISS) return
        val key = intent.getStringExtra(GeckoWebNotifications.EXTRA_KEY) ?: return
        GeckoWebNotifications.handleDismiss(key)
    }
}
