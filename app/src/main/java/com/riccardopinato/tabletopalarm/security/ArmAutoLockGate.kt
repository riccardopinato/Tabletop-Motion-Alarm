package com.riccardopinato.tabletopalarm.security

import java.util.UUID

/** Ephemeral, per-process, main-looper request gate; no permission or OS calls. */
internal class ArmAutoLockGate {
    private var pending: String? = null

    fun begin(optIn: Boolean, adminGranted: Boolean, disarmed: Boolean, visible: Boolean): String? {
        if (pending != null || !optIn || !adminGranted || !disarmed || !visible) return null
        return UUID.randomUUID().toString().also { pending = it }
    }

    fun invalidate(token: String?) {
        if (token != null && pending == token) pending = null
    }

    fun tryConsume(
        token: String?,
        freshSession: Boolean,
        armedPersisted: Boolean,
        stillArmed: Boolean,
        outputsAvailable: Boolean,
        monitorNotificationPermitted: Boolean,
        visible: Boolean,
        optInStillActive: Boolean,
        adminStillGranted: Boolean
    ): Boolean {
        if (token == null || token != pending) return false
        // Consume even a rejected matching completion; never retry a lock.
        pending = null
        return freshSession && armedPersisted && stillArmed && outputsAvailable &&
            monitorNotificationPermitted && visible && optInStillActive && adminStillGranted
    }
}
