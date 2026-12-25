// TARGET: app/src/main/java/com/riccardopinato/tabletopalarm/TabletopAlarmApp.kt
package com.riccardopinato.tabletopalarm

import android.app.Application
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmStateStore

class TabletopAlarmApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        // A persisted session is not proof of running monitoring. Until a sticky
        // service actually restores it, allow unlock but never a second arm.
        when (container.sessionStateRepository.read()?.phase) {
            AlarmPhase.ARMED, AlarmPhase.TRIGGERED, AlarmPhase.OUTPUT_LOST -> AlarmStateStore.outputLost(
                getString(R.string.locale_output_lost_default),
                getString(R.string.locale_unlock_hint)
            )
            else -> Unit
        }
    }
}
