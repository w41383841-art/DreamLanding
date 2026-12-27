package com.dreamlanding.android.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.dreamlanding.android.MainActivity
import com.dreamlanding.android.R
import com.dreamlanding.android.data.ConfigStore
import com.dreamlanding.android.data.DreamApiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DreamWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            renderWidget(context, appWidgetManager, id)
        }
        syncAndRefresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            syncAndRefresh(context)
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.dreamlanding.android.ACTION_REFRESH_WIDGET"

        fun refreshAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, DreamWidgetProvider::class.java))
            for (id in ids) {
                renderWidget(context, mgr, id)
            }
        }

        private fun syncAndRefresh(context: Context) {
            val config = ConfigStore(context)
            if (!config.isConfigured()) return
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    DreamApiClient(config).fetchSummary()
                } catch (_: Exception) {
                }
                refreshAll(context)
            }
        }

        private fun renderWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val config = ConfigStore(context)
            val views = RemoteViews(context.packageName, R.layout.dream_widget)
            views.setTextViewText(R.id.widget_title, "${config.companionName} · 小纸条")
            views.setTextViewText(R.id.widget_note, config.cachedNote)
            views.setTextViewText(R.id.widget_parcels, "包裹 ${config.cachedParcelsCount}")
            views.setTextViewText(R.id.widget_todos, "待办 ${config.cachedTodosCount}")
            views.setTextViewText(R.id.widget_sleep, config.cachedSleepLabel)

            val openIntent = Intent(context, MainActivity::class.java)
            val openPending = PendingIntent.getActivity(
                context, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPending)

            val refreshIntent = Intent(context, DreamWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPending = PendingIntent.getBroadcast(
                context, 1, refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPending)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
