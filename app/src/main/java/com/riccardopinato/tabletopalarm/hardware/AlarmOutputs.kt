package com.riccardopinato.tabletopalarm.hardware

import com.riccardopinato.tabletopalarm.model.AppSettings

// An output is eligible only when selected AND currently available.
// The mask can only narrow during a session, including after a sticky restart.
internal data class AlarmOutputs(
    val sound: Boolean,
    val vibration: Boolean,
    val flash: Boolean
) {
    val any get() = sound || vibration || flash

    val mask get() = (if (sound) 1 else 0) or
        (if (vibration) 2 else 0) or (if (flash) 4 else 0)

    fun restrictTo(other: AlarmOutputs) = AlarmOutputs(
        sound && other.sound,
        vibration && other.vibration,
        flash && other.flash
    )

    // Try all selected outputs independently. A returned true is only an
    // accepted API request, never proof that a physical alert was perceived.
    fun attempt(
        startSound: () -> Boolean,
        startVibration: () -> Boolean,
        startFlash: () -> Boolean
    ) = AlarmOutputs(
        sound && tryOutput(startSound),
        vibration && tryOutput(startVibration),
        flash && tryOutput(startFlash)
    )

    private fun tryOutput(block: () -> Boolean) = try {
        block()
    } catch (_: Exception) {
        false
    }

    companion object {
        const val NONE_MESSAGE =
            "Nessun avviso disponibile. Controlla volume allarme, vibrazione o permesso del flash."

        fun selected(settings: AppSettings) = AlarmOutputs(
            settings.soundEnabled, settings.vibrationEnabled, settings.flashEnabled
        )

        fun fromMask(mask: Int) = if (mask in 0..7) {
            AlarmOutputs(mask and 1 != 0, mask and 2 != 0, mask and 4 != 0)
        } else {
            AlarmOutputs(false, false, false)
        }
    }
}
