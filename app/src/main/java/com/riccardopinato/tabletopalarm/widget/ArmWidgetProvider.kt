package com.riccardopinato.tabletopalarm.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import com.riccardopinato.tabletopalarm.R

class ArmWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val start = PendingIntent.getActivity(
                context, id, WidgetArmRequest.intent(context, id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val views = RemoteViews(context.packageName, R.layout.widget_arm)
            views.setOnClickPendingIntent(R.id.widget_arm_action, start)
            manager.updateAppWidget(id, views)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            PendingIntent.getActivity(
                context, id, WidgetArmRequest.intent(context, id),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )?.cancel()
        }
        super.onDeleted(context, appWidgetIds)
    }

    override fun onRestored(context: Context, oldWidgetIds: IntArray, newWidgetIds: IntArray) {
        onDeleted(context, oldWidgetIds.filterNot { it in newWidgetIds }.toIntArray())
        super.onRestored(context, oldWidgetIds, newWidgetIds)
    }
}
