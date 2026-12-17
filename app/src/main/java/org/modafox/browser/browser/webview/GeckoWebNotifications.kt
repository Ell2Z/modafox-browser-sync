package org.modafox.browser.browser.webview

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.browser.delegates.WEB_NOTIFICATION_CHANNEL_ID
import org.modafox.browser.ui.FaviconCache
import org.modafox.browser.ui.theme.resolveNotificationAccentColor
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import org.modafox.browser.util.runQuietly

object GeckoWebNotifications : WebNotificationDelegate {

    const val ACTION_CLICK = "org.modafox.browser.WEB_NOTIFICATION_CLICK"
    const val ACTION_DISMISS = "org.modafox.browser.WEB_NOTIFICATION_DISMISS"
    const val EXTRA_KEY = "org.modafox.browser.EXTRA_WEB_NOTIFICATION_KEY"
    const val EXTRA_URL = "org.modafox.browser.EXTRA_WEB_NOTIFICATION_URL"

    private const val NOTIF_TAG_PREFIX = "modafox_web_notif:"
    private const val MAX_ICON_BYTES = 1024 * 1024
    private const val MAX_ICON_PX = 192
    private val idSeq = AtomicInteger(20_000)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
            runQuietly { notification.dismiss() }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            runQuietly { notification.dismiss() }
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

        val accentColor = if (notification.privateBrowsing) {
            ContextCompat.getColor(context, R.color.notif_accent_incognito)
        } else {
            resolveNotificationAccentColor(context)
        }

        fun buildNotif(largeIcon: Bitmap?) = NotificationCompat.Builder(context, WEB_NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_24)
            .setColor(accentColor)
            .setContentTitle(title)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setSilent(notification.silent)
            .setContentIntent(clickPending)
            .setDeleteIntent(dismissPending)
            .apply {
                if (host.isNotBlank()) setSubText(host)
                if (largeIcon != null) setLargeIcon(largeIcon)
                if (body.isNotBlank()) {
                    setContentText(body)
                    setStyle(NotificationCompat.BigTextStyle().bigText(body))
                }
            }
            .build()

        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm == null) {
            active.remove(key)
            runQuietly { notification.dismiss() }
            return
        }
        nm.notify(notifTag, notifId, buildNotif(null))
        runQuietly { notification.show() }

        if (!notification.privateBrowsing) {
            val imageUrl = notification.imageUrl.orEmpty()
            if (imageUrl.isNotBlank()) {
                scope.launch {
                    val bmp = fetchBitmap(imageUrl) ?: return@launch
                    if (active[key]?.id == notifId) {
                        nm.notify(notifTag, notifId, buildNotif(bmp))
                    }
                }
            } else if (originUrl.isNotBlank()) {
                val faviconUrl = FaviconCache.faviconUrlFor(originUrl)
                if (faviconUrl.isNotEmpty()) {
                    FaviconCache.load(context.applicationContext, faviconUrl, cacheOnly = true) { bmp ->
                        if (bmp != null && active[key]?.id == notifId) {
                            nm.notify(notifTag, notifId, buildNotif(bmp))
                        }
                    }
                }
            }
        }
    }

    private fun fetchBitmap(rawUrl: String): Bitmap? = runCatching {
        val bytes = when {
            rawUrl.startsWith("data:", ignoreCase = true) -> {
                val comma = rawUrl.indexOf(',')
                if (comma < 0) return null
                val header = rawUrl.substring(0, comma)
                val payload = rawUrl.substring(comma + 1)
                if (header.contains(";base64", ignoreCase = true)) {
                    Base64.decode(payload, Base64.DEFAULT)
                } else {
                    java.net.URLDecoder.decode(payload, "UTF-8").toByteArray()
                }
            }
            rawUrl.startsWith("https://", ignoreCase = true) || rawUrl.startsWith("http://", ignoreCase = true) -> {
                val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    instanceFollowRedirects = true
                }
                try {
                    if (conn.responseCode !in 200..299) return null
                    conn.inputStream.use { stream ->
                        val buffer = ByteArray(8192)
                        val out = java.io.ByteArrayOutputStream()
                        var total = 0
                        while (true) {
                            val read = stream.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_ICON_BYTES) return null
                            out.write(buffer, 0, read)
                        }
                        out.toByteArray()
                    }
                } finally {
                    conn.disconnect()
                }
            }
            else -> return null
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_ICON_PX * 2 || bounds.outHeight / sample > MAX_ICON_PX * 2) {
            sample *= 2
        }
        BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    }.getOrNull()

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
        runQuietly { entry.notification.click() }
        return true
    }

    fun handleDismiss(key: String) {
        val entry = active.remove(key) ?: return
        runQuietly { entry.notification.dismiss() }
    }
}

class WebNotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != GeckoWebNotifications.ACTION_DISMISS) return
        val key = intent.getStringExtra(GeckoWebNotifications.EXTRA_KEY) ?: return
        GeckoWebNotifications.handleDismiss(key)
    }
}
