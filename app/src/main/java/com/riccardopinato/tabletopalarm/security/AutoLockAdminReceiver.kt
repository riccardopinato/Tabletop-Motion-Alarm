package com.riccardopinato.tabletopalarm.security

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/** System-protected receiver with a single force-lock policy. No other admin powers used. */
class AutoLockAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        AutoLockAfterArm.onAdminEnabled(context)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        AutoLockAfterArm.onAdminRevoked(context)
    }
}
