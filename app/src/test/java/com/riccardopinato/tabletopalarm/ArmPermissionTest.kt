package com.riccardopinato.tabletopalarm

import android.Manifest
import android.content.Intent
import android.appwidget.AppWidgetManager
import com.riccardopinato.tabletopalarm.widget.ArmWidgetProvider
import com.riccardopinato.tabletopalarm.widget.WidgetArmActivity
import com.riccardopinato.tabletopalarm.widget.WidgetArmRequest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Looper
import android.os.VibratorManager
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.core.view.descendants
import com.riccardopinato.tabletopalarm.service.AlarmForegroundService
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmRuntimeState
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = TabletopAlarmApp::class, qualifiers = "en-w412dp-h915dp-xxhdpi")
class ArmPermissionTest {
    private val app get() = RuntimeEnvironment.getApplication() as TabletopAlarmApp

    private fun advance() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    private fun click(view: View, label: String) {
        val seen = linkedSetOf<String>()
        fun find(node: SemanticsNode): SemanticsNode? {
            seen.addAll(node.config.getOrNull(SemanticsProperties.Text)?.map { it.text } ?: emptyList())
            if (node.config.contains(SemanticsActions.OnClick) &&
                node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true
            ) return node
            return node.children.firstNotNullOfOrNull(::find)
        }
        repeat(60) {
            val roots = (view as ViewGroup).descendants.filterIsInstance<ViewRootForTest>()
            val item = roots.firstNotNullOfOrNull { find(it.semanticsOwner.rootSemanticsNode) }
            if (item != null) {
                assertFalse(label, item.config.contains(SemanticsProperties.Disabled))
                assertTrue(label, item.config[SemanticsActions.OnClick].action!!.invoke())
                advance()
                return
            }
            advance()
        }
        error("Compose action not available: $label; seen=$seen")
    }

    private enum class ArmEntry { BUTTON, WIDGET, FORGED_PUBLIC }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun launch(vibrate: Boolean, flash: Boolean, camera: Boolean,
        entry: ArmEntry = ArmEntry.BUTTON, pinConfigured: Boolean = true,
        initialPhase: AlarmPhase = AlarmPhase.DISARMED, check: (MainActivity) -> Unit) {
        AlarmStateStore.reset()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.VIBRATE)
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        shadowOf(app.getSystemService(SensorManager::class.java)!!)
            .addSensor(ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        shadowOf(app.getSystemService(VibratorManager::class.java)!!.defaultVibrator).setHasVibrator(true)
        if (camera && app.getSystemService(CameraManager::class.java)!!.cameraIdList.isEmpty()) {
            val c = ShadowCameraCharacteristics.newCameraCharacteristics()
            shadowOf(c).set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
            shadowOf(c).set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK)
            shadowOf(app.getSystemService(CameraManager::class.java)!!).addCamera("0", c)
        }
        runBlocking {
            with(app.container.settingsRepository) {
                setOnboardingCompleted(true)
                setSoundEnabled(false)
                setVibrationEnabled(vibrate)
                setFlashEnabled(flash)
            }
            if (pinConfigured) app.container.securityRepository.setPin("1234")
            else app.container.securityRepository.clearPin()
        }
        AlarmStateStore.update(AlarmRuntimeState(phase = initialPhase))
        WindowRecomposerPolicy.withFactory({ view ->
            view.createLifecycleAwareWindowRecomposer(Dispatchers.Main.immediate)
        }) { activate(check, entry) }
    }

    private fun activate(check: (MainActivity) -> Unit, entry: ArmEntry) {
        shadowOf(app).clearStartedServices()
        val controller = when (entry) {
            ArmEntry.BUTTON -> Robolectric.buildActivity(MainActivity::class.java)
            ArmEntry.WIDGET -> {
                val manager = AppWidgetManager.getInstance(app)
                val id = shadowOf(manager).createWidget(ArmWidgetProvider::class.java, R.layout.widget_arm)
                Robolectric.buildActivity(WidgetArmActivity::class.java, WidgetArmRequest.intent(app, id))
            }
            ArmEntry.FORGED_PUBLIC -> Robolectric.buildActivity(MainActivity::class.java,
                Intent(app, MainActivity::class.java).setAction(WidgetArmRequest.ACTION))
        }.setup()
        try {
            val activity = controller.get()
            repeat(10) { advance() }
            if (entry == ArmEntry.BUTTON) {
                shadowOf(app).clearStartedServices()
                click(activity.window.decorView, activity.getString(R.string.alarm_action_arm))
            } else repeat(30) { advance() }
            check(activity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun denyCamera(activity: MainActivity) {
        val dialog = checkNotNull(ShadowDialog.getLatestDialog())
        click(checkNotNull(dialog.window).decorView, activity.getString(R.string.permission_continue))
        val request = checkNotNull(shadowOf(activity).lastRequestedPermission)
        assertArrayEquals(arrayOf(Manifest.permission.CAMERA), request.requestedPermissions)
        activity.onRequestPermissionsResult(
            request.requestCode, request.requestedPermissions, intArrayOf(PackageManager.PERMISSION_DENIED)
        )
        advance()
    }

    // Exercise all launches under one application, matching the lifetime of the
    // production process-scoped DataStore delegate.
    @Test fun outputChoicesAndPermissionResultsControlTheServiceIntent() {
        noConfiguredOutputDoesNotLaunchService()
        unavailableFlashDoesNotPromptForCamera()
        deniedOnlyOutputNeverStartsService()
        deniedCameraDoesNotEnableAnyOtherOutput()
        lostOutputCanStillBeUnlockedWithoutAccelerometer()
        lockedRecoveryAcceptsOnlyTheCorrectPinEvenWithNoAccelerometer()
        widgetUsesSameGuardsAndPublicIntentCannotArm()
    }

    private fun widgetUsesSameGuardsAndPublicIntentCannotArm() {
        launch(vibrate = true, flash = false, camera = false, entry = ArmEntry.WIDGET) {
            assertEquals(2, checkNotNull(shadowOf(app).nextStartedService).getIntExtra("allowed_outputs", -1))
            assertNull(shadowOf(app).nextStartedService)
        }
        launch(vibrate = false, flash = false, camera = false, entry = ArmEntry.WIDGET) {
            assertNull(shadowOf(app).nextStartedService)
        }
        launch(vibrate = true, flash = false, camera = false, entry = ArmEntry.WIDGET, pinConfigured = false) {
            assertNull(shadowOf(app).nextStartedService)
        }
        launch(vibrate = true, flash = false, camera = false, entry = ArmEntry.WIDGET, initialPhase = AlarmPhase.ARMED) {
            assertNull(shadowOf(app).nextStartedService)
            assertEquals(AlarmPhase.ARMED, AlarmStateStore.state.value.phase)
            runBlocking {
                // The same admission guard used by either PIN dialog rejects a stale save.
                assertFalse(app.container.securityRepository.setPinIfDisarmed("5678"))
                assertTrue(app.container.securityRepository.verifyPin("1234"))
                assertFalse(app.container.securityRepository.verifyPin("5678"))
            }
        }
        launch(vibrate = true, flash = false, camera = false, entry = ArmEntry.FORGED_PUBLIC) {
            assertNull(shadowOf(app).nextStartedService)
        }
    }

    private fun noConfiguredOutputDoesNotLaunchService() {
        launch(vibrate = false, flash = false, camera = false) {
            assertNull(shadowOf(app).nextStartedService)
            assertEquals(app.getString(R.string.ux_no_alarm_output), ShadowToast.getTextOfLatestToast())
        }
    }

    private fun deniedOnlyOutputNeverStartsService() {
        launch(vibrate = false, flash = true, camera = true) { activity ->
            denyCamera(activity)
            assertNull(shadowOf(app).nextStartedService)
            assertEquals(AlarmPhase.DISARMED, AlarmStateStore.state.value.phase)
            assertEquals(app.getString(R.string.ux_no_alarm_output), ShadowToast.getTextOfLatestToast())
        }
    }

    private fun deniedCameraDoesNotEnableAnyOtherOutput() {
        launch(vibrate = true, flash = true, camera = true) { activity ->
            denyCamera(activity)
            val intent = checkNotNull(shadowOf(app).nextStartedService)
            assertEquals(2, intent.getIntExtra("allowed_outputs", -1))
        }
    }

    private fun unavailableFlashDoesNotPromptForCamera() {
        launch(vibrate = true, flash = true, camera = false) { activity ->
            assertNull(shadowOf(activity).lastRequestedPermission)
            assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
            val intent = checkNotNull(shadowOf(app).nextStartedService)
            assertEquals(2, intent.getIntExtra("allowed_outputs", -1))
        }
    }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun lostOutputCanStillBeUnlockedWithoutAccelerometer() {
        val manager = app.getSystemService(SensorManager::class.java)!!
        manager.getSensorList(Sensor.TYPE_ACCELEROMETER).toList().forEach {
            shadowOf(manager).removeSensor(it)
        }
        assertFalse(app.container.hardwareDiagnostics.snapshot().hasAccelerometer)
        AlarmStateStore.outputLost()
        WindowRecomposerPolicy.withFactory({ view ->
            view.createLifecycleAwareWindowRecomposer(Dispatchers.Main.immediate)
        }) {
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            try {
                repeat(10) { advance() }
                shadowOf(app).clearStartedServices()
                click(controller.get().window.decorView, controller.get().getString(R.string.alarm_action_unlock_disarm))
                val dialog = checkNotNull(ShadowDialog.getLatestDialog())
                assertTrue(dialog.isShowing)
                click(checkNotNull(dialog.window).decorView, controller.get().getString(R.string.security_close))
                assertEquals(AlarmPhase.OUTPUT_LOST, AlarmStateStore.state.value.phase)
                assertNull(shadowOf(app).nextStartedService)
            } finally {
                controller.pause().stop().destroy()
                AlarmStateStore.reset()
            }
        }
    }

    private fun awaitResult(label: String, result: () -> Boolean) {
        // DataStore does real IO; advancing the virtual clock alone cannot await it.
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (!result()) {
            check(System.nanoTime() < deadline) { label }
            advance()
            Thread.yield()
        }
    }

    private fun hasPinError(view: View): Boolean {
        fun find(node: SemanticsNode): Boolean =
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == view.context.getString(R.string.security_wrong_pin) } == true ||
                node.children.any(::find)
        return (view as ViewGroup).descendants.filterIsInstance<ViewRootForTest>()
            .any { find(it.semanticsOwner.rootSemanticsNode) }
    }

    private fun enterPin(view: View, pin: String) {
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.contains(SemanticsActions.SetText)) return node
            return node.children.firstNotNullOfOrNull(::find)
        }
        val roots = (view as ViewGroup).descendants.filterIsInstance<ViewRootForTest>()
        val field = checkNotNull(roots.firstNotNullOfOrNull { find(it.semanticsOwner.rootSemanticsNode) })
        assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(pin)))
        advance()
        click(view, view.context.getString(R.string.security_unlock))
    }

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun lockedRecoveryAcceptsOnlyTheCorrectPinEvenWithNoAccelerometer() {
        runBlocking {
            app.container.settingsRepository.setOnboardingCompleted(true)
            app.container.securityRepository.setPin("1234")
        }
        val manager = app.getSystemService(SensorManager::class.java)!!
        manager.getSensorList(Sensor.TYPE_ACCELEROMETER).toList().forEach {
            shadowOf(manager).removeSensor(it)
        }
        assertFalse(app.container.hardwareDiagnostics.snapshot().hasAccelerometer)
        val sessions = app.container.sessionStateRepository
        sessions.savePhase(AlarmPhase.ARMED, 2)
        AlarmStateStore.update(AlarmRuntimeState(phase = AlarmPhase.ARMED))
        WindowRecomposerPolicy.withFactory({ view ->
            view.createLifecycleAwareWindowRecomposer(Dispatchers.Main.immediate)
        }) {
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            try {
                repeat(10) { advance() }
                shadowOf(app).clearStartedServices()
                click(controller.get().window.decorView, controller.get().getString(R.string.alarm_action_disarm))
                val dialog = checkNotNull(ShadowDialog.getLatestDialog())
                val root = checkNotNull(dialog.window).decorView
                enterPin(root, "55555")
                awaitResult("No rejected PIN feedback") { hasPinError(root) }
                assertTrue(dialog.isShowing)
                assertNull(shadowOf(app).nextStartedService)
                // Losing the last output while the dialog is open must not
                // prevent authentication and must never disarm on its own.
                sessions.savePhase(AlarmPhase.OUTPUT_LOST, 0)
                AlarmStateStore.outputLost()
                advance()
                assertNull(shadowOf(app).nextStartedService)
                enterPin(root, "1234")
                awaitResult("Successful PIN did not request disarm") {
                    shadowOf(app).peekNextStartedService() != null
                }
                val intent = checkNotNull(shadowOf(app).nextStartedService)
                val service = Robolectric.buildService(AlarmForegroundService::class.java).create().get()
                try {
                    service.onStartCommand(intent, 0, 1)
                    assertTrue(shadowOf(service).isStoppedBySelf)
                    assertNull(sessions.read())
                    assertEquals(AlarmPhase.DISARMED, AlarmStateStore.state.value.phase)
                } finally {
                    service.onDestroy()
                }
            } finally {
                controller.pause().stop().destroy()
                AlarmStateStore.reset()
            }
        }
    }
}
