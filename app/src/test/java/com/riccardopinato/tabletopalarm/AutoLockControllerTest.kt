package com.riccardopinato.tabletopalarm

import android.app.Application
import android.app.KeyguardManager
import android.app.admin.DeviceAdminInfo
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.UserManager
import androidx.fragment.app.FragmentActivity
import com.riccardopinato.tabletopalarm.security.AutoLockAdminReceiver
import com.riccardopinato.tabletopalarm.security.AutoLockAfterArm
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmRuntimeState
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutoLockControllerTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val admin get() = ComponentName(app, AutoLockAdminReceiver::class.java)
    private val dpm get() = checkNotNull(app.getSystemService(DevicePolicyManager::class.java))
    private val keyguard get() = checkNotNull(app.getSystemService(KeyguardManager::class.java))
    private val userManager get() = checkNotNull(app.getSystemService(UserManager::class.java))

    @Before fun init() {
        AlarmStateStore.reset()
        AutoLockAfterArm.disable(app)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_DEVICE_ADMIN, true)
        shadowOf(userManager).setManagedProfile(false)
        shadowOf(app.getSystemService(PowerManager::class.java)!!).setIsInteractive(true)
        shadowOf(keyguard).setIsDeviceLocked(false)
        shadowOf(keyguard).setKeyguardLocked(false)
    }

    @After fun cleanup() {
        AutoLockAfterArm.disable(app)
        AlarmStateStore.reset()
    }

    private fun grant() {
        shadowOf(dpm).setActiveAdmin(admin)
        shadowOf(dpm).grantPolicy(admin, DeviceAdminInfo.USES_POLICY_FORCE_LOCK)
    }

    private fun enabledBroadcast() {
        AutoLockAdminReceiver().onEnabled(app, Intent(DeviceAdminReceiverAction))
    }

    @Test fun platformGrantAloneDoesNotOptInAndDenialDoesNotEnable() {
        grant()
        enabledBroadcast()
        assertTrue(AutoLockAfterArm.isAdminActive(app))
        assertFalse(AutoLockAfterArm.isEnabled(app))
        AutoLockAfterArm.disable(app)
        val intent = AutoLockAfterArm.activationIntent(app)
        assertEquals(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN, intent.action)
        assertEquals(admin, intent.getParcelableExtra<ComponentName>(DevicePolicyManager.EXTRA_DEVICE_ADMIN))
        assertFalse(AutoLockAfterArm.enableFromActivationResult(app, false))
        assertFalse(AutoLockAfterArm.enableFromActivationResult(app, true))
        assertFalse(AutoLockAfterArm.isEnabled(app))
    }

    @Test fun freshGrantAcceptsEitherCallbackOrderAndRevocationClearsConsent() {
        for (broadcastFirst in listOf(true, false)) {
            AutoLockAfterArm.disable(app)
            AutoLockAfterArm.activationIntent(app)
            grant()
            if (broadcastFirst) enabledBroadcast()
            assertTrue(AutoLockAfterArm.enableFromActivationResult(app, true))
            if (!broadcastFirst) enabledBroadcast()
            assertTrue(AutoLockAfterArm.isEnabled(app))
            assertTrue(AutoLockAfterArm.disable(app))
            assertFalse(AutoLockAfterArm.isAdminActive(app))
            assertFalse(AutoLockAfterArm.isEnabled(app))
        }
        AutoLockAfterArm.activationIntent(app)
        grant()
        enabledBroadcast()
        assertTrue(AutoLockAfterArm.enableFromActivationResult(app, true))
        dpm.removeActiveAdmin(admin)
        AutoLockAdminReceiver().onDisabled(app, Intent("android.app.action.DEVICE_ADMIN_DISABLED"))
        grant()
        enabledBroadcast()
        assertFalse(AutoLockAfterArm.isEnabled(app))
    }

    @Test fun staleResultAfterDisableNeverRestoresConsent() {
        AutoLockAfterArm.activationIntent(app)
        grant()
        enabledBroadcast()
        AutoLockAfterArm.disable(app)
        grant() // delayed platform activation or unrelated system Settings grant
        enabledBroadcast()
        assertFalse(AutoLockAfterArm.enableFromActivationResult(app, true))
        assertFalse(AutoLockAfterArm.isEnabled(app))
    }

    @Test fun unsupportedProfileAndConsentOffDoNotCreateLockRequest() {
        val controller = Robolectric.buildActivity(FragmentActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertNull(AutoLockAfterArm.prepare(activity))
            AutoLockAfterArm.activationIntent(app)
            grant()
            enabledBroadcast()
            assertTrue(AutoLockAfterArm.enableFromActivationResult(app, true))
            shadowOf(userManager).setManagedProfile(true)
            assertFalse(AutoLockAfterArm.isEnabled(app))
            assertNull(AutoLockAfterArm.prepare(activity))
            shadowOf(userManager).setManagedProfile(false)
            assertTrue(AutoLockAfterArm.isEnabled(app))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun onlyMatchingFreshPersistedCompletionCanLockAndOnlyOnce() {
        AutoLockAfterArm.activationIntent(app)
        grant()
        enabledBroadcast()
        assertTrue(AutoLockAfterArm.enableFromActivationResult(app, true))
        val controller = Robolectric.buildActivity(FragmentActivity::class.java).setup().windowFocusChanged(true)
        try {
            val activity = controller.get()
            assertTrue(activity.hasWindowFocus())
            fun request(): String {
                AlarmStateStore.reset()
                return checkNotNull(AutoLockAfterArm.prepare(activity))
            }
            fun complete(token: String, fresh: Boolean = true, persisted: Boolean = true,
                armed: Boolean = true, outputs: Boolean = true, notification: Boolean = true) {
                AlarmStateStore.update(AlarmRuntimeState(phase = if (armed) AlarmPhase.ARMED else AlarmPhase.TRIGGERED))
                AutoLockAfterArm.complete(app, token, fresh, persisted, armed, outputs, notification)
            }

            val first = request()
            complete("stale")
            assertFalse(keyguard.isDeviceLocked)
            complete(first)
            assertTrue(keyguard.isDeviceLocked)
            shadowOf(keyguard).setIsDeviceLocked(false)
            shadowOf(keyguard).setKeyguardLocked(false)
            complete(first)
            assertFalse(keyguard.isDeviceLocked)

            complete(request(), fresh = false); assertFalse(keyguard.isDeviceLocked)
            complete(request(), persisted = false); assertFalse(keyguard.isDeviceLocked)
            complete(request(), armed = false); assertFalse(keyguard.isDeviceLocked)
            complete(request(), outputs = false); assertFalse(keyguard.isDeviceLocked)
            complete(request(), notification = false); assertFalse(keyguard.isDeviceLocked)
            val canceled = request()
            AutoLockAfterArm.invalidateActivity(activity)
            complete(canceled)
            assertFalse(keyguard.isDeviceLocked)
            val revoked = request()
            AutoLockAfterArm.disable(app)
            complete(revoked)
            assertFalse(keyguard.isDeviceLocked)
        } finally { controller.pause().stop().destroy() }
    }

    private companion object {
        const val DeviceAdminReceiverAction = "android.app.action.DEVICE_ADMIN_ENABLED"
    }
}
