package org.modafox.browser.browser.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity

/**
 * Material You resizable home screen search pill widget with quick actions for
 * Search, Incognito, Voice Search, and QR Scanner. Resizing taller switches the
 * container and search pill to semi-rounded corners while keeping bar height fixed.
 */
class ModaFoxSearchWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            val options = appWidgetManager.getAppWidgetOptions(widgetId)
            updateWidget(context, appWidgetManager, widgetId, options)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        updateWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    private fun updateWidget(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        options: Bundle?
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_search_bar)
        val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320) ?: 320
        views.setViewVisibility(R.id.widget_search_label, if (minWidth >= 200) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_btn_qr, if (minWidth >= 165) View.VISIBLE else View.GONE)

        val semiRounded = isResizedTall(options)
        views.setInt(
            R.id.widget_container,
            "setBackgroundResource",
            if (semiRounded) R.drawable.bg_widget_container_semi else R.drawable.bg_widget_container
        )
        views.setInt(
            R.id.widget_btn_search,
            "setBackgroundResource",
            if (semiRounded) R.drawable.bg_widget_search_pill_semi else R.drawable.bg_widget_search_pill
        )

        views.setOnClickPendingIntent(
            R.id.widget_btn_search,
            actionPendingIntent(context, REQ_SEARCH, MainActivity.ACTION_SHORTCUT_SEARCH)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_incognito,
            actionPendingIntent(context, REQ_INCOGNITO, MainActivity.ACTION_SHORTCUT_INCOGNITO)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_mic,
            actionPendingIntent(context, REQ_VOICE, MainActivity.ACTION_SHORTCUT_VOICE_SEARCH)
        )
        views.setOnClickPendingIntent(
            R.id.widget_btn_qr,
            actionPendingIntent(context, REQ_QR, MainActivity.ACTION_SHORTCUT_QR_SCAN)
        )

        appWidgetManager.updateAppWidget(appWidgetId, views)
    }

    private fun isResizedTall(options: Bundle?): Boolean {
        if (options == null) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val sizes = options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            if (!sizes.isNullOrEmpty()) {
                return sizes.any { it.height >= TALL_SIZE_DP }
            }
        }
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return maxHeight >= TALL_MAX_HEIGHT_DP || minHeight >= TALL_MIN_HEIGHT_DP
    }

    private fun actionPendingIntent(context: Context, requestCode: Int, action: String): PendingIntent {
        val intent = Intent(action).apply {
            component = ComponentName(context, MainActivity::class.java)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private companion object {
        const val TALL_SIZE_DP = 125f
        const val TALL_MAX_HEIGHT_DP = 130
        const val TALL_MIN_HEIGHT_DP = 105
        const val REQ_SEARCH = 5201
        const val REQ_INCOGNITO = 5202
        const val REQ_VOICE = 5203
        const val REQ_QR = 5204
    }
}
