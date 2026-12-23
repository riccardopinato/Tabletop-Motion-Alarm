package com.riccardopinato.tabletopalarm.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.riccardopinato.tabletopalarm.MainActivity

// The ordinary exported MainActivity never honors the widget action.
class WidgetArmActivity : MainActivity() {
    override val acceptsWidgetArm: Boolean = true
}

internal object WidgetArmRequest {
    const val ACTION = "com.riccardopinato.tabletopalarm.widget.ARM"

    private fun identity(context: Context, id: Int): Uri = Uri.Builder()
        .scheme("tabletop-widget")
        .authority(context.packageName)
        .appendPath(id.toString())
        .build()

    fun intent(context: Context, id: Int): Intent =
        Intent(context, WidgetArmActivity::class.java)
            .setAction(ACTION)
            .setData(identity(context, id))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            // Discard any old in-app PIN or unlock dialog before the new arm.
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    fun isBound(context: Context, id: Int): Boolean =
        id > AppWidgetManager.INVALID_APPWIDGET_ID &&
            id in AppWidgetManager.getInstance(context.applicationContext)
                .getAppWidgetIds(ComponentName(context, ArmWidgetProvider::class.java))

    fun activeWidgetId(context: Context, intent: Intent, fresh: Boolean): Int? {
        if (!fresh || intent.action != ACTION ||
            (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        ) return null
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        return id.takeIf { intent.data == identity(context, it) && isBound(context, it) }
    }
}
