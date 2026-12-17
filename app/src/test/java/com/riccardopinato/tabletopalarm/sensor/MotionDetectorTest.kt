package com.riccardopinato.tabletopalarm.sensor

import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import com.riccardopinato.tabletopalarm.model.Sensitivity
import java.time.Duration
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.SensorEventBuilder
import org.robolectric.shadows.ShadowSensor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MotionDetectorTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val sensors get() = shadowOf(app.getSystemService(SensorManager::class.java)!!)
    private lateinit var accel: Sensor
    private var detector: MotionDetector? = null
    private val calibrations = mutableListOf<MotionCalibration>()
    private val triggers = mutableListOf<MotionTrigger>()

    @Before fun init() {
        accel = add(Sensor.TYPE_ACCELEROMETER)
    }

    @After fun cleanup() {
        detector?.stop()
    }

    private fun add(type: Int): Sensor = ShadowSensor.newInstance(type).also { sensors.addSensor(it) }

    private fun start(calibration: MotionCalibration? = null) {
        detector = MotionDetector(app, Sensitivity.HIGH, calibration,
            { calibrations.add(it) }, { triggers.add(it) })
        assertTrue(detector!!.start())
    }

    private fun elapsed(ms: Long) =
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun sample(sensor: Sensor, z: Float) {
        val event = SensorEventBuilder.newBuilder().setValues(floatArrayOf(0f, 0f, z))
            .setSensor(sensor).build()
        sensors.sendSensorEventToListeners(event, sensor)
        elapsed(50)
    }

    @Test fun stationaryPhoneCalibratesAndDoesNotTriggerThenTriggersOnlyOnceWhenMoved() {
        start()
        repeat(40) { sample(accel, 9.81f) }
        assertEquals(1, calibrations.size)
        assertEquals(9.81f, calibrations.single().baselineZ, 0.0001f)
        repeat(25) { sample(accel, if (it % 2 == 0) 9.74f else 9.88f) }
        assertTrue(triggers.isEmpty())
        sample(accel, 14f)
        assertTrue(triggers.isEmpty())
        sample(accel, 14f)
        assertEquals(1, triggers.size)
        repeat(10) { sample(accel, 14f) }
        assertEquals(1, triggers.size)
    }

    @Test fun separatedGyroSpikesDoNotAccumulateButTwoCloseSamplesTrigger() {
        val gyro = add(Sensor.TYPE_GYROSCOPE)
        start(MotionCalibration(0f, 0f, 9.81f, 0f))
        sample(gyro, 0.40f)
        elapsed(351)
        sample(gyro, 0.40f)
        assertTrue(triggers.isEmpty())
        sample(gyro, 0.40f)
        assertEquals(1, triggers.size)
        assertEquals(0.40f, triggers.single().gyroscopeMagnitude, 0.0001f)
    }

    @Test fun stopUnregistersSensorsAndSuppressesFurtherCallbacks() {
        start(MotionCalibration(0f, 0f, 9.81f, 0f))
        assertTrue(sensors.listeners.isNotEmpty())
        detector!!.stop()
        assertTrue(sensors.listeners.isEmpty())
        repeat(10) { sample(accel, 14f) }
        assertTrue(triggers.isEmpty())
    }
}
