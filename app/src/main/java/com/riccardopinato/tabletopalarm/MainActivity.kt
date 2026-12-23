// TARGET: app/src/main/java/com/riccardopinato/tabletopalarm/MainActivity.kt
package com.riccardopinato.tabletopalarm

import android.os.Bundle
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.riccardopinato.tabletopalarm.widget.WidgetArmRequest
import com.riccardopinato.tabletopalarm.security.AutoLockAfterArm
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.riccardopinato.tabletopalarm.auth.BiometricAuthManager
import com.riccardopinato.tabletopalarm.ui.TabletopAlarmRoot
import com.riccardopinato.tabletopalarm.ui.theme.TabletopAlarmTheme

open class MainActivity : FragmentActivity() {

    protected open val acceptsWidgetArm: Boolean = false
    private var widgetArmId by mutableStateOf<Int?>(null)

    private fun acceptWidgetArm(intent: Intent, fresh: Boolean) {
        if (acceptsWidgetArm) {
            widgetArmId = WidgetArmRequest.activeWidgetId(this, intent, fresh)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        acceptWidgetArm(intent, fresh = true)
    }

    override fun onPause() {
        // A tap that never reached the visible arming screen must not fire later.
        widgetArmId = null
        AutoLockAfterArm.invalidateActivity(this)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) AutoLockAfterArm.invalidateActivity(this)
    }

    override fun onDestroy() {
        AutoLockAfterArm.invalidateActivity(this)
        super.onDestroy()
    }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(
            savedInstanceState
        )

        acceptWidgetArm(intent, fresh = savedInstanceState == null)
        enableEdgeToEdge()

        val container =
            (application as TabletopAlarmApp)
                .container

        val biometricAuthManager =
            BiometricAuthManager(this)

        setContent {
            TabletopAlarmTheme {
                TabletopAlarmRoot(
                    container = container,
                    biometricAuthManager =
                        biometricAuthManager,
                    widgetArmPending = widgetArmId != null,
                    onWidgetArmConsumed = {
                        val id = widgetArmId
                        widgetArmId = null
                        id != null && WidgetArmRequest.isBound(this, id)
                    }
                )
            }
        }
    }
}
