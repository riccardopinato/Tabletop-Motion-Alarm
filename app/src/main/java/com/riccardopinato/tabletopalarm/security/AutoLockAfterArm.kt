package com.riccardopinato.tabletopalarm.security

import android.app.KeyguardManager
import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.Build
import android.os.UserManager
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import java.lang.ref.WeakReference

/** Local, optional force-lock. All callers run on the app main looper. */
internal object AutoLockAfterArm {
    private const val PREFS = "auto_lock_consent"
    private const val CONSENT = "enabled"
    private val gate = ArmAutoLockGate()
    private var sourceActivity = WeakReference<FragmentActivity>(null)
    private var pendingToken: String? = null
    // Fail closed within this process even if consent removal cannot be written.
    private var suppressed = false
    private var activationInitiatedHere = false
    private var pendingActivationResult = false

    private fun manager(context: Context) = context.getSystemService(DevicePolicyManager::class.java)
    private fun admin(context: Context) = ComponentName(context, AutoLockAdminReceiver::class.java)
    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isSupported(context: Context): Boolean = runCatching {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_DEVICE_ADMIN) &&
            context.getSystemService(UserManager::class.java)?.isManagedProfile == false &&
            manager(context) != null
    }.getOrDefault(false)

    fun isAdminActive(context: Context): Boolean =
        runCatching { manager(context)?.isAdminActive(admin(context)) == true }.getOrDefault(false)

    private fun hasForceLock(context: Context): Boolean =
        isSupported(context) && isAdminActive(context) &&
            runCatching {
                manager(context)?.hasGrantedPolicy(admin(context), DeviceAdminInfo.USES_POLICY_FORCE_LOCK) == true
            }.getOrDefault(false)

    private fun optedIn(context: Context): Boolean =
        !suppressed && runCatching { prefs(context).getBoolean(CONSENT, false) }.getOrDefault(false)

    fun isEnabled(context: Context): Boolean = optedIn(context) && hasForceLock(context)

    fun activationIntent(context: Context): Intent {
        // Old consent is not carried through a new system activation flow.
        clearConsent(context)
        activationInitiatedHere = true
        pendingActivationResult = true
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin(context))
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, context.getString(R.string.auto_lock_admin_explanation))
        }
    }

    fun activationCanceled() {
        activationInitiatedHere = false
        pendingActivationResult = false
    }

    /** Consume the outstanding explicit activation request. Late results do
     * not resurrect consent after revoke, cancellation, or process restart. */
    fun enableFromActivationResult(context: Context, accepted: Boolean): Boolean {
        if (!pendingActivationResult) return false
        pendingActivationResult = false
        if (!accepted) {
            activationInitiatedHere = false
            return false
        }
        return enableAfterGrant(context)
    }

    /** Called only by the explicit UI toggle after actual platform grant. */
    fun enableAfterGrant(context: Context): Boolean {
        if (!hasForceLock(context) || AlarmStateStore.state.value.phase != AlarmPhase.DISARMED) return false
        // SharedPreferences can change its in-memory map even if disk commit fails.
        suppressed = true
        val committed = runCatching { prefs(context).edit().putBoolean(CONSENT, true).commit() }.getOrDefault(false)
        if (committed) suppressed = false
        return committed
    }

    private fun clearConsent(context: Context): Boolean {
        suppressed = true
        cancel(pendingToken)
        return runCatching { prefs(context).edit().remove(CONSENT).commit() }.getOrDefault(false)
    }

    fun disable(context: Context): Boolean {
        activationCanceled()
        val cleared = clearConsent(context)
        val revoked = runCatching {
            val dpm = manager(context) ?: return@runCatching false
            if (dpm.isAdminActive(admin(context))) dpm.removeActiveAdmin(admin(context))
            true
        }.getOrDefault(false)
        return cleared && revoked
    }

    fun onAdminEnabled(context: Context) {
        // The system activation broadcast may arrive before or after the
        // Activity result. A fresh request already cleared old consent.
        if (!activationInitiatedHere) clearConsent(context)
        activationInitiatedHere = false
    }

    fun onAdminRevoked(context: Context) {
        activationCanceled()
        clearConsent(context)
    }

    private fun activity(context: Context): FragmentActivity? {
        var current = context
        repeat(12) {
            if (current is FragmentActivity) return current as FragmentActivity
            val wrapped = current as? ContextWrapper ?: return null
            val next = wrapped.baseContext
            if (next === current) return null
            current = next
        }
        return null
    }

    private fun resumed(activity: FragmentActivity) =
        !activity.isFinishing && !activity.isDestroyed &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    fun prepare(context: Context): String? {
        if (!optedIn(context)) return null
        val source = runCatching { activity(context) }.getOrNull() ?: return null
        val token = gate.begin(
            optIn = true,
            adminGranted = hasForceLock(context),
            disarmed = AlarmStateStore.state.value.phase == AlarmPhase.DISARMED,
            visible = runCatching { resumed(source) }.getOrDefault(false)
        ) ?: return null
        sourceActivity = WeakReference(source)
        pendingToken = token
        return token
    }

    fun invalidateActivity(context: Context) {
        if (sourceActivity.get() === runCatching { activity(context) }.getOrNull()) cancel(pendingToken)
    }

    fun cancel(token: String?) {
        gate.invalidate(token)
        if (token != null && token == pendingToken) {
            pendingToken = null
            sourceActivity.clear()
        }
    }

    fun complete(
        context: Context,
        token: String,
        fresh: Boolean,
        armedPersisted: Boolean,
        stillArmed: Boolean,
        outputsAvailable: Boolean,
        monitorNotificationPermitted: Boolean
    ) {
        val source = sourceActivity.get()
        val matching = token == pendingToken
        val visible = runCatching {
            source != null && resumed(source) && source.hasWindowFocus() &&
                context.getSystemService(PowerManager::class.java)?.isInteractive == true &&
                context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == false
        }.getOrDefault(false)
        val allowed = gate.tryConsume(
            token, fresh, armedPersisted, stillArmed, outputsAvailable,
            monitorNotificationPermitted, visible, optedIn(context), hasForceLock(context)
        )
        if (matching) {
            pendingToken = null
            sourceActivity.clear()
        }
        if (!allowed) {
            if (matching && visible) Toast.makeText(context, R.string.auto_lock_not_applied, Toast.LENGTH_LONG).show()
            return
        }
        // No scheduling, no retry. Android owns the lock-screen behavior.
        try {
            manager(context)?.lockNow()
        } catch (_: RuntimeException) {
            Toast.makeText(context, R.string.auto_lock_not_applied, Toast.LENGTH_LONG).show()
        }
    }
}
