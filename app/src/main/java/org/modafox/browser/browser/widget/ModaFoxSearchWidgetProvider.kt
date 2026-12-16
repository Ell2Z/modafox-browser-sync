package org.modafox.browser.browser.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.LayoutRes
import org.modafox.browser.R
import org.modafox.browser.browser.MainActivity

/**
 * Shared AppWidgetProvider implementation for ModaFox home screen search bars
 * with Search, Incognito, Voice Search, and QR Scanner quick actions.
 */
abstract class BaseModaFoxSearchWidgetProvider(
    @param:LayoutRes private val layoutResId: Int
) : AppWidgetProvider() {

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
        val views = RemoteViews(context.packageName, layoutResId)
        val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320) ?: 320
        views.setViewVisibility(R.id.widget_search_label, if (minWidth >= 200) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_btn_qr, if (minWidth >= 165) View.VISIBLE else View.GONE)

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
        const val REQ_SEARCH = 5201
        const val REQ_INCOGNITO = 5202
        const val REQ_VOICE = 5203
        const val REQ_QR = 5204
    }
}

/** Pill-shaped Material You home screen search widget. */
class ModaFoxSearchWidgetProvider : BaseModaFoxSearchWidgetProvider(R.layout.widget_search_bar)

/** Semi-rounded squircle Material You home screen search widget. */
class ModaFoxRoundedSearchWidgetProvider : BaseModaFoxSearchWidgetProvider(R.layout.widget_search_bar_rounded)
