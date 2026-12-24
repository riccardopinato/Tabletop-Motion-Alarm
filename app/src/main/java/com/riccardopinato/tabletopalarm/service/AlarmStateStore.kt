// TARGET: app/src/main/java/com/riccardopinato/tabletopalarm/service/AlarmStateStore.kt
package com.riccardopinato.tabletopalarm.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AlarmPhase {
    DISARMED,
    ARMING,
    CALIBRATING,
    ARMED,
    TRIGGERED,
    OUTPUT_LOST,
    ERROR
}

data class AlarmRuntimeState(
    val phase: AlarmPhase = AlarmPhase.DISARMED,
    val countdownSeconds: Int = 0,
    val message: String = "Pronto",
    val lastMotionDelta: Float = 0f,
    val triggeredAt: Long? = null,
    val restoringLockedSession: Boolean = false
)

object AlarmStateStore {

    private val _state =
        MutableStateFlow(AlarmRuntimeState())

    val state: StateFlow<AlarmRuntimeState> =
        _state.asStateFlow()

    fun update(value: AlarmRuntimeState) {
        _state.value = value
    }

    fun outputLost(
        reason: String = "Protezione non confermata.",
        unlockHint: String = "Sblocca prima di riattivare."
    ) {
        update(
            AlarmRuntimeState(
                phase = AlarmPhase.OUTPUT_LOST,
                message = "$reason $unlockHint"
            )
        )
    }

    fun reset() {
        _state.value = AlarmRuntimeState()
    }
}
