package org.modafox.browser.browser.delegates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.core.app.NotificationCompat
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity
import org.modafox.browser.ui.theme.resolveNotificationAccentColor
import org.modafox.browser.settings.sitepermissions.SitePermissionDatabase
import org.modafox.browser.settings.sitepermissions.SitePermissionManager
import org.modafox.browser.ui.WebPermissionDialogRequest
import org.modafox.browser.ui.WebPermissionKind

internal const val WEB_NOTIFICATION_CHANNEL_ID = "modafox_web_notifications"

internal fun MainActivity.createWebNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(
            WEB_NOTIFICATION_CHANNEL_ID,
            getString(R.string.web_notification_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = getString(R.string.web_notification_channel_desc)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}

private fun MainActivity.ensureSystemNotificationPermission(onResult: (Boolean) -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        !isSystemPermissionGranted(Manifest.permission.POST_NOTIFICATIONS)
    ) {
        requestAndroidPermissionsWithRationale(
            permissions = arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            rationaleTitleRes = R.string.notification_permission_title,
            rationaleMessageRes = R.string.notification_permission_message,
            onResult = onResult
        )
    } else {
        onResult(true)
    }
}

internal fun MainActivity.requestNativeWebNotificationPermission(
    rawOrigin: String,
    isIncognito: Boolean,
    isSecure: Boolean = true,
    tabId: String? = null,
    onResult: (Boolean) -> Unit
) {
    var answered = false
    fun finish(granted: Boolean) {
        if (answered) return
        answered = true
        onResult(granted)
    }

    when (resolveSitePermissionDecision(rawOrigin, SitePermissionDatabase.TYPE_NOTIFICATION, isIncognito)) {
        SiteRuleDecision.ALLOW -> {
            ensureSystemNotificationPermission { granted -> finish(granted) }
            return
        }
        SiteRuleDecision.DENY -> {
            finish(false)
            return
        }
        SiteRuleDecision.ASK -> {}
    }

    val displayOrigin = rawOrigin.ifEmpty { getString(R.string.notification_web_request_origin_unknown) }
    enqueueWebPermissionDialog(
        WebPermissionDialogRequest(
            kind = WebPermissionKind.NOTIFICATIONS,
            title = getString(R.string.notification_web_request_title),
            host = displayOrigin,
            message = getString(R.string.notification_web_request_message, displayOrigin),
            isIncognito = isIncognito,
            isSecure = isSecure,
            canRemember = true,
            tabId = tabId,
            onAllow = { remember ->
                ensureSystemNotificationPermission { granted ->
                    if (granted && remember && !isIncognito) {
                        SitePermissionManager.setState(
                            this,
                            rawOrigin,
                            SitePermissionDatabase.TYPE_NOTIFICATION,
                            SitePermissionDatabase.STATE_ALLOW
                        )
                    }
                    finish(granted)
                }
            },
            onDeny = { remember ->
                if (remember && !isIncognito) {
                    SitePermissionManager.setState(
                        this,
                        rawOrigin,
                        SitePermissionDatabase.TYPE_NOTIFICATION,
                        SitePermissionDatabase.STATE_DENY
                    )
                }
                finish(false)
            }
        )
    )
}

internal fun MainActivity.postWebNotification(title: String, body: String, tag: String, origin: String) {
    val displayTitle = if (origin.isNotEmpty()) "$origin: $title" else title
    val builder = NotificationCompat.Builder(this, WEB_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification_24)
        .setColor(resolveNotificationAccentColor(this))
        .setContentTitle(displayTitle)
        .setAutoCancel(true)
    if (body.isNotEmpty()) builder.setContentText(body)
    val notifId = if (tag.isNotEmpty()) (origin + tag).hashCode() else System.currentTimeMillis().toInt()
    getSystemService(NotificationManager::class.java).notify(notifId, builder.build())
}
