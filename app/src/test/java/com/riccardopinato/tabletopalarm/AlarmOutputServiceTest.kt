package com.riccardopinato.tabletopalarm

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Looper
import android.os.VibratorManager
import android.util.AtomicFile
import com.riccardopinato.tabletopalarm.data.EventRepository
import com.riccardopinato.tabletopalarm.model.AlarmEventType
import com.riccardopinato.tabletopalarm.sensor.MotionCalibration
import com.riccardopinato.tabletopalarm.service.AlarmForegroundService
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.CoroutineContext
import java.time.Duration
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import org.robolectric.util.ReflectionHelpers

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

    private fun awaitSensorRegistration() {
        // DataStore's first emission runs on IO, not the virtual main looper.
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (sensors.listeners.isEmpty() && phase != AlarmPhase.TRIGGERED &&
            !shadowOf(service).isStoppedBySelf
        ) {
            check(System.nanoTime() < deadline) { "Service did not finish setup: $phase" }
            advance(100)
            Thread.yield()
        }
    }

    private fun awaitSession() {
        awaitSensorRegistration()
        repeat(40) { motion() }
    }

    private fun arm(mask: Int = 7) {
        AlarmForegroundService.arm(app, mask)
        val intent = checkNotNull(shadowOf(app).nextStartedService)
        service.onStartCommand(intent, 0, 1)
        awaitSession()
    }

    private fun restore(prior: AlarmPhase, mask: Int? = 7) {
        val calibration = if (prior == AlarmPhase.ARMED) MotionCalibration(0f, 0f, 9.81f, 0f) else null
        assertTrue(store.savePhase(prior, mask, calibration))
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

    @Test fun registeredSensorWithoutSamplesTimesOutFreshCalibration() {
        configure(vibration = true)
        AlarmForegroundService.arm(app, 2)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 1)
        awaitSensorRegistration()
        assertEquals(AlarmPhase.CALIBRATING, phase)
        assertTrue(sensors.listeners.isNotEmpty())
        advance(10_100)
        assertRejected()
    }

    @Test fun lockedRecoveryWithoutCalibrationAndSamplesRetainsUnlockOnTimeout() {
        configure(vibration = true)
        assertTrue(store.savePhase(AlarmPhase.ARMED, 2, null))
        service.onStartCommand(null, 0, 2)
        awaitSensorRegistration()
        assertEquals(AlarmPhase.CALIBRATING, phase)
        assertTrue(AlarmStateStore.state.value.restoringLockedSession)
        assertTrue(sensors.listeners.isNotEmpty())
        advance(10_100)
        assertLocked()
    }

    @Test fun successfulCalibrationCancelsItsDeadline() {
        configure(vibration = true)
        arm(2)
        assertEquals(AlarmPhase.ARMED, phase)
        advance(10_100)
        assertEquals(AlarmPhase.ARMED, phase)
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertTrue(sensors.listeners.isNotEmpty())
    }

    @Test fun delayedFreshCancelCannotDisarmAfterArmed() {
        configure(vibration = true)
        AlarmForegroundService.arm(app, 2)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 1)
        assertEquals(AlarmPhase.ARMING, phase)

        // Capture the same unauthenticated cancellation command as the UI,
        // but deliver it only after calibration has durably entered ARMED.
        AlarmForegroundService.cancelArming(app)
        val delayed = checkNotNull(shadowOf(app).nextStartedService)
        awaitSession()
        assertEquals(AlarmPhase.ARMED, phase)
        assertEquals(AlarmPhase.ARMED, store.read()?.phase)

        service.onStartCommand(delayed, 0, 2)
        assertEquals(AlarmPhase.ARMED, phase)
        assertEquals(AlarmPhase.ARMED, store.read()?.phase)
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertTrue(sensors.listeners.isNotEmpty())

        // The authorized disarm command remains distinct and functional.
        disarmViaCommand()
        assertRejected()
    }

    @Test fun freshCountdownCancelStillStopsProtectionSetup() {
        configure(vibration = true)
        AlarmForegroundService.arm(app, 2)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 1)
        assertEquals(AlarmPhase.ARMING, phase)
        AlarmForegroundService.cancelArming(app)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 2)
        assertRejected()
    }

    @Test fun cancelCannotDisarmLockedRecoveryCalibration() {
        configure(vibration = true)
        assertTrue(store.savePhase(AlarmPhase.ARMED, 2, null))
        service.onStartCommand(null, 0, 1)
        awaitSensorRegistration()
        assertEquals(AlarmPhase.CALIBRATING, phase)
        assertTrue(AlarmStateStore.state.value.restoringLockedSession)

        AlarmForegroundService.cancelArming(app)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 2)
        assertEquals(AlarmPhase.CALIBRATING, phase)
        assertTrue(AlarmStateStore.state.value.restoringLockedSession)
        assertEquals(AlarmPhase.ARMED, store.read()?.phase)
        assertFalse(shadowOf(service).isStoppedBySelf)
        assertTrue(sensors.listeners.isNotEmpty())

        disarmViaCommand()
        assertRejected()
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

    private val sessionPrefs get() = app.getSharedPreferences("alarm_runtime_session", Context.MODE_PRIVATE)

    // Fail actual Android 35 SharedPreferences writes in this test's private sandbox:
    // a regular file cannot act as the XML's parent. commit() still changes the RAM map.
    private fun withoutSessionWrites(block: () -> Unit) {
        val prefs = sessionPrefs
        val original = ReflectionHelpers.getField<File>(prefs, "mFile")
        val invalidParent = File.createTempFile("session", ".tmp", app.cacheDir)
        try {
            ReflectionHelpers.setField(prefs, "mFile", File(invalidParent, "session.xml"))
            assertFalse(prefs.edit().putBoolean("write_probe", true).commit())
            assertTrue(prefs.getBoolean("write_probe", false))
            block()
        } finally {
            ReflectionHelpers.setField(prefs, "mFile", original)
        }
    }

    // Exercise disk recovery, not a second read of the same failed in-memory editor.
    // Recreate the service/container and clear process-local state. Not an OEM kill.
    private fun restartFromDisk(sticky: Boolean = true) {
        service.onDestroy()
        AlarmStateStore.reset()
        ReflectionHelpers.callInstanceMethod<Unit>(sessionPrefs, "startLoadFromDisk")
        assertFalse(sessionPrefs.contains("write_probe"))
        app.onCreate()
        service = Robolectric.buildService(AlarmForegroundService::class.java).create().get()
        if (sticky) {
            service.onStartCommand(null, 0, 3)
            awaitSession()
        }
    }

    private fun disarmViaCommand() {
        AlarmForegroundService.disarm(app)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 4)
    }

    @Test fun failedInitialSessionWriteNeverShowsArmed() {
        configure(vibration = true)
        withoutSessionWrites { arm(2) }
        assertRejected()
    }

    @Test fun failedRestrictionCannotReviveWiderMaskFromDisk() {
        flashHardware()
        configure(vibration = true, flash = true)
        arm(6)
        assertEquals(6, store.read()?.outputMask)
        withoutSessionWrites {
            shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
            advance(5_100)
            assertEquals(AlarmPhase.OUTPUT_LOST, phase)
            assertStopped()
        }
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        restartFromDisk()
        assertLocked()
    }

    @Test fun failedLastOutputWriteCannotResurrectAlarmAfterRestart() {
        configure(vibration = true)
        arm(2)
        assertEquals(AlarmPhase.ARMED, phase)
        repeat(5) { motion(32f) }
        assertEquals(AlarmPhase.TRIGGERED, phase)
        withoutSessionWrites {
            shadowOf(vibrator).setHasVibrator(false)
            advance(5_100)
            assertEquals(AlarmPhase.OUTPUT_LOST, phase)
            assertStopped()
        }
        shadowOf(vibrator).setHasVibrator(true)
        restartFromDisk()
        assertLocked()
    }

    @Test fun failedDisarmCommitCannotResumeMonitoring() {
        configure(vibration = true)
        arm(2)
        assertEquals(AlarmPhase.ARMED, phase)
        withoutSessionWrites { disarmViaCommand() }
        assertStopped()
        restartFromDisk()
        assertNotEquals(AlarmPhase.ARMED, phase)
        assertStopped()
    }

    @Test fun restoredArmedSensorFailureRetainsUnlock() {
        configure(vibration = true)
        sensors.removeSensor(accelerometer)
        restore(AlarmPhase.ARMED, 2)
        advance(2_500)
        assertLocked()
        disarmViaCommand()
        assertRejected()
    }

    @Test fun coldLaunchWithoutServiceNeverExposesANewArm() {
        configure(vibration = true)
        arm(2)
        assertEquals(AlarmPhase.ARMED, phase)
        restartFromDisk(sticky = false)
        assertEquals(AlarmPhase.OUTPUT_LOST, phase)
        assertTrue(sensors.listeners.isEmpty())
        disarmViaCommand()
        assertRejected()
    }

    @Test fun successfulRestrictionSurvivesFreshSessionRead() {
        flashHardware()
        configure(vibration = true, flash = true)
        arm(6)
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        advance(5_100)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        restartFromDisk()
        assertEquals(AlarmPhase.ARMED, phase)
        assertEquals(2, store.read()?.outputMask)
        repeat(5) { motion(32f) }
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(2, store.read()?.outputMask)
    }

    @Config(qualifiers = "it")
    @Test fun lastAlertLostReplacesProtectionNotificationAndRemainsLocked() {
        configure(vibration = true)
        arm(2)
        val manager = app.getSystemService(NotificationManager::class.java)!!
        fun title() = shadowOf(manager).getNotification(4101)?.extras?.getString(Notification.EXTRA_TITLE)
        assertEquals("Protezione attiva", title())
        shadowOf(vibrator).setHasVibrator(false)
        advance(5_100)
        assertLocked()
        assertNotEquals("Protezione attiva", title())
        restartFromDisk()
        assertLocked()
        disarmViaCommand()
        assertNull(title())
        assertRejected()
    }

    @Test fun triggerWriteFailureKeepsTheLocalAlertButCannotRestoreArmed() {
        configure(vibration = true)
        arm(2)
        assertEquals(AlarmPhase.ARMED, phase)
        withoutSessionWrites {
            repeat(5) { motion(32f) }
            assertEquals(AlarmPhase.TRIGGERED, phase)
            assertTrue(shadowOf(vibrator).isVibrating)
        }
        restartFromDisk()
        assertLocked()
    }

    @Test fun failureAtCalibrationCannotAdvertiseProtection() {
        configure(vibration = true)
        AlarmForegroundService.arm(app, 2)
        service.onStartCommand(checkNotNull(shadowOf(app).nextStartedService), 0, 1)
        val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
        while (sensors.listeners.isEmpty()) {
            check(System.nanoTime() < deadline)
            advance(100)
            Thread.yield()
        }
        assertEquals(AlarmPhase.CALIBRATING, phase)
        withoutSessionWrites { repeat(40) { motion() } }
        assertRejected()
        restartFromDisk()
        assertRejected()
    }

    @Test fun interruptedLockedServiceDoesNotReenableArmingOnTeardown() {
        configure(vibration = true)
        restore(AlarmPhase.ARMED, 2)
        assertEquals(AlarmPhase.ARMED, phase)
        service.onDestroy()
        assertEquals(AlarmPhase.OUTPUT_LOST, phase)
        assertEquals(AlarmPhase.ARMED, store.read()?.phase)
    }

    private class HistoryDispatcher : CoroutineDispatcher() {
        private val pending = ConcurrentLinkedQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { pending.add(block) }
        fun hasPending() = pending.isNotEmpty()
        fun drain() {
            while (true) {
                val next = pending.poll() ?: break
                next.run()
            }
        }
    }

    private fun historyFixture(directory: File, scope: CoroutineScope) = EventRepository(
        object : ContextWrapper(app) {
            override fun getFilesDir(): File = directory
        }, scope, { System.currentTimeMillis() }
    )

    @Test fun unwritableHistoryMustNotCrashTheLockedInterruption() {
        configure(vibration = true)
        restore(AlarmPhase.ARMED, 2)
        assertEquals(AlarmPhase.ARMED, phase)
        val originalHistory = app.container.eventRepository
        val failures = mutableListOf<Throwable>()
        val observer = CoroutineExceptionHandler { _, error -> failures.add(error) }
        val directory = Files.createTempDirectory("tabletop-history-service-").toFile()
        val dispatcher = HistoryDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher + observer)
        val history = historyFixture(directory, scope)
        val invalidParent = File.createTempFile("events", ".tmp", directory)
        try {
            // Start the actual FIFO consumer before injecting the failed writer.
            dispatcher.drain()
            ReflectionHelpers.setField(history, "atomicFile", AtomicFile(File(invalidParent, "events.json")))
            ReflectionHelpers.setField(app.container, "eventRepository", history)
            shadowOf(vibrator).setHasVibrator(false)
            advance(5_100)
            assertLocked()
            assertTrue("Service must enqueue the failed history write", dispatcher.hasPending())
            dispatcher.drain()
            assertTrue("Uncaught history failures: $failures", failures.isEmpty())
            assertTrue(history.events.value.isEmpty())
        } finally {
            ReflectionHelpers.setField(app.container, "eventRepository", originalHistory)
            scope.cancel()
            dispatcher.drain()
            directory.deleteRecursively()
        }
    }

    @Test fun failedHistoryClearRetainsEventsAndAllowsRetry() {
        val failures = mutableListOf<Throwable>()
        val observer = CoroutineExceptionHandler { _, error -> failures.add(error) }
        val directory = Files.createTempDirectory("tabletop-history-clear-").toFile()
        val dispatcher = HistoryDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher + observer)
        val history = historyFixture(directory, scope)
        val originalFile = ReflectionHelpers.getField<AtomicFile>(history, "atomicFile")
        val invalidParent = File.createTempFile("events-clear", ".tmp", directory)
        val blockedDestination = File.createTempFile("events-rename", ".tmp", directory)
        assertTrue(blockedDestination.delete())
        assertTrue(blockedDestination.mkdir())
        File(blockedDestination, "fixture.txt").writeText("blocks replacement of directory")
        try {
            history.add(AlarmEventType.ARMED, "synthetic history")
            dispatcher.drain()
            val before = history.events.value
            assertTrue(before.any { it.detail == "synthetic history" })
            val beforeDisk = originalFile.openRead().bufferedReader().use { it.readText() }

            // Real AtomicFile invalid-parent failure on user-initiated deletion.
            ReflectionHelpers.setField(history, "atomicFile", AtomicFile(File(invalidParent, "events.json")))
            history.clear()
            dispatcher.drain()
            assertTrue(history.clearFailed.value)
            assertEquals(before, history.events.value)
            assertTrue("Uncaught history failures: $failures", failures.isEmpty())

            // Nonempty directory blocks rename after a staged write succeeds.
            ReflectionHelpers.setField(history, "atomicFile", AtomicFile(blockedDestination))
            history.clear()
            dispatcher.drain()
            assertTrue(history.clearFailed.value)
            assertEquals(before, history.events.value)
            assertTrue("Uncaught history failures: $failures", failures.isEmpty())
            assertEquals(beforeDisk, originalFile.openRead().bufferedReader().use { it.readText() })

            ReflectionHelpers.setField(history, "atomicFile", originalFile)
            history.clear()
            dispatcher.drain()
            assertFalse(history.clearFailed.value)
            assertTrue(history.events.value.isEmpty())
            assertEquals("[]", originalFile.openRead().bufferedReader().use { it.readText() })
            assertTrue("Uncaught history failures: $failures", failures.isEmpty())
        } finally {
            ReflectionHelpers.setField(history, "atomicFile", originalFile)
            scope.cancel()
            dispatcher.drain()
            directory.deleteRecursively()
        }
    }

    @Test fun interruptedGenerationCannotRestoreOrDropALock() {
        configure(vibration = true)
        arm(2)
        assertEquals(AlarmPhase.ARMED, phase)
        // Model termination after writing the session but before completing
        // its corresponding private confirmation, not a physical process kill.
        File(app.noBackupFilesDir, "alarm_runtime_session.ready").writeText("incomplete")
        restartFromDisk()
        assertLocked()
        disarmViaCommand()
        assertRejected()
    }

    @Test fun lostGrantDuringTriggeredSessionDoesNotResumeAfterRegrant() {
        flashHardware()
        configure(vibration = true, flash = true)
        arm(6)
        repeat(5) { motion(32f) }
        assertEquals(AlarmPhase.TRIGGERED, phase)
        shadowOf(app).denyPermissions(Manifest.permission.CAMERA)
        advance(5_100)
        assertEquals(2, store.read()?.outputMask)
        shadowOf(app).grantPermissions(Manifest.permission.CAMERA)
        restartFromDisk()
        assertEquals(AlarmPhase.TRIGGERED, phase)
        assertTrue(shadowOf(vibrator).isVibrating)
        assertEquals(2, store.read()?.outputMask)
        assertFalse(shadowOf(camera).getTorchMode("0"))
    }
}
