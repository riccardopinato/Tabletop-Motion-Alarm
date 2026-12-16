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
        // The FGS stops when the last output is lost. Keep the existing unlock
        // requirement even if Android subsequently recreates the process.
        if (container.sessionStateRepository.read()?.phase == AlarmPhase.OUTPUT_LOST) {
            AlarmStateStore.outputLost()
        }
    }
}
