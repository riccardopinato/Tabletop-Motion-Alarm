package com.riccardopinato.tabletopalarm

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Looper
import android.os.VibratorManager
import com.riccardopinato.tabletopalarm.sensor.MotionCalibration
import com.riccardopinato.tabletopalarm.service.AlarmForegroundService
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import java.time.Duration
import kotlinx.coroutines.runBlocking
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
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowCameraCharacteristics
import org.robolectric.shadows.ShadowSensor

/** Exercise real service commands, settings and sticky session state with synthetic sensors.
 * Android shadow calls are not evidence of audible, tactile or visible output on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TabletopAlarmApp::class, sdk = [35])
class AlarmOutputServiceTest {
    private val app get() = RuntimeEnvironment.getApplication() as TabletopAlarmApp
    private val store get() = app.container.sessionStateRepository
    private val phase get() = AlarmStateStore.state.value.phase
    private val audio get() = app.getSystemService(AudioManager::class.java)!!
    private val vibrator get() = app.getSystemService(VibratorManager::class.java)!!.defaultVibrator
    private val camera get() = app.getSystemService(CameraManager::class.java)!!
    private val sensors get() = shadowOf(app.getSystemService(SensorManager::class.java)!!)
    private lateinit var service: AlarmForegroundService
    private lateinit var accelerometer: Sensor

    @Before fun init() {
        AlarmStateStore.reset()
        store.clear()
        shadowOf(app).grantPermissions(
            Manifest.permission.WAKE_LOCK, Manifest.permission.VIBRATE, Manifest.permission.POST_NOTIFICATIONS
        )
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT, true)
        shadowOf(vibrator).setHasVibrator(true)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        accelerometer = ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER)
        sensors.addSensor(accelerometer)
        service = Robolectric.buildService(AlarmForegroundService::class.java).create().get()
    }

    @After fun cleanup() {
        if (::service.isInitialized) service.onDestroy()
        AlarmStateStore.reset()
    }

    private fun configure(sound: Boolean = false, vibration: Boolean = false, flash: Boolean = false) =
        runBlocking {
            with(app.container.settingsRepository) {
                setCountdown(3)
                setSoundEnabled(sound)
                setVibrationEnabled(vibration)
                setFlashEnabled(flash)
            }
        }

    private fun advance(ms: Long = 50) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun flashHardware(granted: Boolean = true) {
        val c = ShadowCameraCharacteristics.newCameraCharacteristics()
        shadowOf(c).set(CameraCharacteristics.FLASH_INFO_AVAILABLE, true)
        shadowOf(c).set(CameraCharacteristics.LENS_FACING, CameraCharacteristics.LENS_FACING_BACK)
        shadowOf(camera).addCamera("0", c)
        if (granted) shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
    }

    private fun motion(z: Float = 9.81f) {
        val event = SensorEventBuilder.newBuilder().setValues(floatArrayOf(0f, 0f, z))
            .setSensor(accelerometer).build()
        sensors.sendSensorEventToListeners(event, accelerometer)
        advance()
    }

    private fun awaitSession() {
        // DataStore's first emission runs on IO, not the virtual main looper.
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (sensors.listeners.isEmpty() && phase != AlarmPhase.TRIGGERED &&
            !shadowOf(service).isStoppedBySelf
        ) {
            check(System.nanoTime() < deadline) { "Service did not finish setup: $phase" }
            advance(100)
            Thread.yield()
        }
        repeat(40) { motion() }
    }

    private fun arm(mask: Int = 7) {
        AlarmForegroundService.arm(app, mask)
        val intent = checkNotNull(shadowOf(app).nextStartedService)
        service.onStartCommand(intent, 0, 1)
        awaitSession()
    }

    private fun restore(prior: AlarmPhase, mask: Int? = 7) {
        store.savePhase(prior, mask)
        if (prior == AlarmPhase.ARMED) {
            store.saveCalibration(MotionCalibration(0f, 0f, 9.81f, 0f))
        }
        service.onStartCommand(null, 0, 2)
        awaitSession()
    }

    private fun assertStopped() {
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(sensors.listeners.isEmpty())
        assertFalse(shadowOf(vibrator).isVibrating)
    }

    private fun assertRejected() {
        assertEquals(AlarmPhase.DISARMED, phase)
        assertNull(store.read())
        assertStopped()
    }

    private fun assertLocked() {
        assertEquals(AlarmPhase.OUTPUT_LOST, phase)
        assertEquals(AlarmPhase.OUTPUT_LOST, store.read()?.phase)
        assertEquals(0, store.read()?.outputMask)
        assertNull(store.read()?.calibration)
        assertStopped()
    }

    @Test fun revocationDuringCountdownCannotReachArmed() {
        flashHardware()
        configure(flash = true)
        AlarmForegroundService.arm(app, 4)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 1)
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (AlarmStateStore.state.value.countdownSeconds == 0) {
            check(System.nanoTime() < deadline) { "Countdown did not start" }
            advance(50)
            Thread.yield()
        }
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        awaitSession()
        assertRejected()
    }

    @Test fun activeCameraRevocationStopsWithoutWaitingForMotion() {
        flashHardware()
        configure(flash = true)
        arm()
        assertEquals(AlarmPhase.ARMED, phase)
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        advance(5_100)
        assertLocked()
    }

    @Test fun noConfiguredOutput() {
        configure()
        arm()
        assertRejected()
    }

    @Test fun deniedSoleFlash() {
        flashHardware(granted = false)
        configure(flash = true)
        arm()
        assertRejected()
    }

    @Test fun grantedButNoFlash() {
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        configure(flash = true)
        arm()
        assertRejected()
    }

    @Test fun noVibrator() {
        shadowOf(vibrator).setHasVibrator(false)
        configure(vibration = true)
        arm()
        assertRejected()
    }

    @Test fun noVibrationPermission() {
        shadowOf(app).denyPermissions(Manifest.permission.VIBRATE)
        configure(vibration = true)
        arm()
        assertRejected()
    }

    @Test fun noAudioHardware() {
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_AUDIO_OUTPUT, false)
        configure(sound = true)
        arm()
        assertRejected()
    }

    @Test fun zeroAlarmVolume() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        configure(sound = true)
        arm()
        assertRejected()
    }

    @Test fun volumeLostWhileArmed() {
        configure(sound = true)
        arm()
        assertEquals(AlarmPhase.ARMED, phase)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        advance(5_100)
        assertLocked()
    }

    @Test fun focusRefusedAtTriggerDoesNotPretendToSound() {
        configure(sound = true)
        arm()
        assertEquals(AlarmPhase.ARMED, phase)
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        repeat(5) { motion(32f) }
        assertLocked()
    }

    @Test fun failedSirenDoesNotSuppressEnabledVibration() {
        configure(sound = true, vibration = true)
        arm()
        shadowOf(audio).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        repeat(5) { motion(32f) }
        assertEquals(AlarmPhase.TRIGGERED, phase)
        assertEquals(2, store.read()?.outputMask)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    @Test fun grantedSoleFlashRequestsTorchOnMovement() {
        flashHardware()
        configure(flash = true)
        arm()
        assertEquals(AlarmPhase.ARMED, phase)
        repeat(5) { motion(32f) }
        assertEquals(AlarmPhase.TRIGGERED, phase)
        assertTrue(shadowOf(camera).getTorchMode("0"))
    }

    @Test fun permissionLostBeforeMovement() {
        flashHardware()
        configure(flash = true)
        arm()
        assertEquals(AlarmPhase.ARMED, phase)
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        repeat(5) { motion(32f) }
        assertLocked()
    }

    @Test fun revokedFlashCannotReturnWithoutANewArm() {
        flashHardware()
        configure(vibration = true, flash = true)
        arm()
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        advance(5_100)
        assertEquals(AlarmPhase.ARMED, phase)
        assertEquals(2, store.read()?.outputMask)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        repeat(5) { motion(32f) }
        assertEquals(2, store.read()?.outputMask)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    @Test fun deniedAtCallbackIsNotReenabledOnRecovery() {
        flashHardware()
        configure(flash = true, vibration = true)
        restore(AlarmPhase.TRIGGERED, mask = 2)
        assertEquals(2, store.read()?.outputMask)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    @Test fun recoveredWithCameraDenied() {
        flashHardware(granted = false)
        configure(flash = true)
        restore(AlarmPhase.ARMED)
        assertLocked()
    }

    @Test fun stickyCountdownNoOutputs() {
        configure()
        restore(AlarmPhase.ARMING)
        assertRejected()
    }

    @Test fun stickyCalibrationNoOutputs() {
        configure()
        restore(AlarmPhase.CALIBRATING)
        assertRejected()
    }

    @Test fun stickyTriggeredNoOutputs() {
        configure()
        restore(AlarmPhase.TRIGGERED)
        assertLocked()
    }

    @Test fun legacyArmedSessionRequiresUnlockAndExplicitRearm() {
        configure(vibration = true)
        restore(AlarmPhase.ARMED, mask = null)
        assertLocked()
    }

    @Test fun legacyTriggeredSessionDoesNotInferCameraAuthorization() {
        flashHardware()
        configure(flash = true)
        restore(AlarmPhase.TRIGGERED, mask = null)
        assertLocked()
    }

    @Test fun legacyCountdownHasNoAuthorizationToResume() {
        configure(vibration = true)
        restore(AlarmPhase.ARMING, mask = null)
        assertRejected()
    }

    @Test fun stickyOutputLostIsNotAnAutoRearm() {
        configure(vibration = true)
        restore(AlarmPhase.OUTPUT_LOST, mask = 0)
        assertLocked()
    }

    @Test fun viableVibration() {
        configure(vibration = true)
        arm()
        assertEquals(AlarmPhase.ARMED, phase)
        repeat(5) { motion(32f) }
        assertEquals(AlarmPhase.TRIGGERED, phase)
        assertTrue(shadowOf(vibrator).isVibrating)
    }

    @Test fun stickyViableVibration() {
        configure(vibration = true)
        restore(AlarmPhase.ARMED)
        assertEquals(AlarmPhase.ARMED, phase)
    }

    @Test fun stickyTriggeredVibration() {
        configure(vibration = true)
        restore(AlarmPhase.TRIGGERED)
        assertEquals(AlarmPhase.TRIGGERED, phase)
        assertTrue(shadowOf(vibrator).isVibrating)
    }
}
