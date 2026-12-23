package com.riccardopinato.tabletopalarm

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.ComponentName
import com.riccardopinato.tabletopalarm.widget.ArmWidgetProvider
import com.riccardopinato.tabletopalarm.widget.WidgetArmActivity
import com.riccardopinato.tabletopalarm.widget.WidgetArmRequest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WidgetArmEntryTest {
    @Test fun widgetTargetsPrivateActivityAndRequiresFreshBoundTap() {
        val app = RuntimeEnvironment.getApplication()
        val manager = AppWidgetManager.getInstance(app)
        val id = shadowOf(manager).createWidget(ArmWidgetProvider::class.java, R.layout.widget_arm)
        val widgetIntent = WidgetArmRequest.intent(app, id)
        assertEquals(ComponentName(app, WidgetArmActivity::class.java), widgetIntent.component)
        assertFalse(app.packageManager.getActivityInfo(widgetIntent.component!!, 0).exported)
        assertTrue(widgetIntent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue(widgetIntent.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertEquals(id, WidgetArmRequest.activeWidgetId(app, widgetIntent, true))
        assertNull(WidgetArmRequest.activeWidgetId(app, widgetIntent, false))
        val historical = Intent(widgetIntent).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertNull(WidgetArmRequest.activeWidgetId(app, historical, true))
        assertNull(WidgetArmRequest.activeWidgetId(app, Intent(widgetIntent).setAction("invalid"), true))
        assertNull(WidgetArmRequest.activeWidgetId(app, WidgetArmRequest.intent(app, id + 999), true))
        assertNull(WidgetArmRequest.activeWidgetId(app, Intent(widgetIntent).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id + 1), true))
    }

    @Test fun deletingWidgetCancelsOnlyItsOwnPendingIntent() {
        val app = RuntimeEnvironment.getApplication()
        val manager = AppWidgetManager.getInstance(app)
        val ids = shadowOf(manager).createWidgets(ArmWidgetProvider::class.java, R.layout.widget_arm, 2)
        fun token(id: Int) = PendingIntent.getActivity(app, id, WidgetArmRequest.intent(app, id),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
        assertNotNull(token(ids[0]))
        assertNotNull(token(ids[1]))
        ArmWidgetProvider().onDeleted(app, intArrayOf(ids[0]))
        assertNull(token(ids[0]))
        assertNotNull(token(ids[1]))
    }
}
