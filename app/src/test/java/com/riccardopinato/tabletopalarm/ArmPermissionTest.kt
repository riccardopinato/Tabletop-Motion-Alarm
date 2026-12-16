package com.riccardopinato.tabletopalarm

import android.Manifest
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
import androidx.compose.ui.platform.WindowRecomposerPolicy
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.compose.ui.platform.ViewRootForTest
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.semantics.*
import androidx.core.view.descendants
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.*

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = TabletopAlarmApp::class, qualifiers = "w412dp-h915dp-xxhdpi")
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

    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    private fun launch(vibrate: Boolean, flash: Boolean, camera: Boolean, check: (MainActivity) -> Unit) {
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
            app.container.securityRepository.setPin("1234")
        }
        WindowRecomposerPolicy.withFactory({ view ->
            view.createLifecycleAwareWindowRecomposer(Dispatchers.Main.immediate)
        }) { activate(check) }
    }

    private fun activate(check: (MainActivity) -> Unit) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            repeat(10) { advance() }
            shadowOf(app).clearStartedServices()
            click(activity.window.decorView, "ATTIVA ALLARME")
            check(activity)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun denyCamera(activity: MainActivity) {
        val dialog = checkNotNull(ShadowDialog.getLatestDialog())
        click(checkNotNull(dialog.window).decorView, "Continua")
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
    }

    private fun noConfiguredOutputDoesNotLaunchService() {
        launch(vibrate = false, flash = false, camera = false) {
            assertNull(shadowOf(app).nextStartedService)
            assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Nessun avviso"))
        }
    }

    private fun deniedOnlyOutputNeverStartsService() {
        launch(vibrate = false, flash = true, camera = true) { activity ->
            denyCamera(activity)
            assertNull(shadowOf(app).nextStartedService)
            assertEquals(AlarmPhase.DISARMED, AlarmStateStore.state.value.phase)
            assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Nessun avviso"))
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
                click(controller.get().window.decorView, "SBLOCCA E DISATTIVA")
                val dialog = checkNotNull(ShadowDialog.getLatestDialog())
                assertTrue(dialog.isShowing)
                click(checkNotNull(dialog.window).decorView, "Chiudi")
                assertEquals(AlarmPhase.OUTPUT_LOST, AlarmStateStore.state.value.phase)
                assertNull(shadowOf(app).nextStartedService)
            } finally {
                controller.pause().stop().destroy()
                AlarmStateStore.reset()
            }
        }
    }
}
