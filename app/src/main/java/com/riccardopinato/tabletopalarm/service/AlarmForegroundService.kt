// TARGET: app/src/main/java/com/riccardopinato/tabletopalarm/service/AlarmForegroundService.kt
package com.riccardopinato.tabletopalarm.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.riccardopinato.tabletopalarm.MainActivity
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.TabletopAlarmApp
import com.riccardopinato.tabletopalarm.hardware.AlarmOutputs
import com.riccardopinato.tabletopalarm.model.AlarmEventType
import com.riccardopinato.tabletopalarm.model.AppSettings
import com.riccardopinato.tabletopalarm.sensor.MotionCalibration
import com.riccardopinato.tabletopalarm.sensor.MotionDetector
import com.riccardopinato.tabletopalarm.sensor.MotionTrigger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

class AlarmForegroundService : Service() {

    private val serviceScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Main.immediate
        )

    private lateinit var outputController:
        AlarmOutputController

    private lateinit var notificationManager:
        NotificationManager

    private val container by lazy {
        (application as TabletopAlarmApp)
            .container
    }

    private var armingJob: Job? = null
    private var motionDetector:
        MotionDetector? = null
    private var wakeLock:
        PowerManager.WakeLock? = null
    private var outputCheck: Job? = null
    private var outputs = AlarmOutputs.fromMask(0)
    private var unlockRequired = false

    override fun onCreate() {
        super.onCreate()

        outputController =
            AlarmOutputController(applicationContext, container.hardwareDiagnostics, serviceScope) {
                if (outputs.flash) narrowOutputs(outputs.copy(flash = false))
            }

        notificationManager =
            getSystemService(
                NotificationManager::class.java
            )

        createNotificationChannels()
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {
        when (intent?.action) {
            ACTION_ARM -> beginArming(intent.getIntExtra(EXTRA_OUTPUTS, 0))
            ACTION_DISARM -> disarm()
            null -> restorePersistedSession()
        }

        return START_STICKY
    }

    private fun beginArming(outputMask: Int) {
        if (
            AlarmStateStore.state
                .value.phase !=
            AlarmPhase.DISARMED
        ) {
            return
        }

        AlarmStateStore.update(
            AlarmRuntimeState(
                phase = AlarmPhase.ARMING,
                countdownSeconds = 0,
                message = "Preparazione allarme…"
            )
        )

        container.sessionStateRepository.savePhase(AlarmPhase.ARMING, outputMask)

        startAsForeground(
            phase = AlarmPhase.ARMING,
            title = "Preparazione allarme",
            text = "Appoggia il telefono e non muoverlo."
        )

        acquireWakeLock()

        armingJob?.cancel()

        armingJob =
            serviceScope.launch {
                val settings =
                    container
                        .settingsRepository
                        .settings
                        .first()

                if (!prepareOutputs(settings, outputMask)) return@launch

                container.eventRepository.add(
                    AlarmEventType
                        .ARMING_STARTED,
                    "Countdown " +
                        "${settings.countdownSeconds}s - " +
                        "sensibilità " +
                        settings.sensitivity.label
                )

                for (
                    remaining in
                    settings.countdownSeconds
                        downTo 1
                ) {
                    if (
                        AlarmStateStore.state
                            .value.phase !=
                        AlarmPhase.ARMING
                    ) {
                        return@launch
                    }

                    AlarmStateStore.update(
                        AlarmRuntimeState(
                            phase =
                                AlarmPhase.ARMING,
                            countdownSeconds =
                                remaining,
                            message =
                                "Appoggia il telefono. " +
                                "Attivazione in " +
                                "${remaining}s"
                        )
                    )

                    updateNotification(
                        AlarmPhase.ARMING,
                        "Preparazione allarme",
                        "Attivazione in ${remaining}s"
                    )

                    delay(1_000)
                }

                if (
                    AlarmStateStore.state
                        .value.phase !=
                    AlarmPhase.ARMING
                ) {
                    return@launch
                }

                AlarmStateStore.update(
                    AlarmRuntimeState(
                        phase =
                            AlarmPhase
                                .CALIBRATING,
                        message =
                            "Calibrazione sensori… " +
                            "non muovere il telefono."
                    )
                )

                container.sessionStateRepository.savePhase(AlarmPhase.CALIBRATING)

                updateNotification(
                    AlarmPhase.CALIBRATING,
                    "Calibrazione",
                    "Non muovere il telefono."
                )

                startMotionMonitoring(
                    settings
                )
            }
    }

    private fun startMotionMonitoring(
        settings: AppSettings,
        initialCalibration:
            MotionCalibration? = null,
        recordArmedEvent:
            Boolean = true
    ) {
        motionDetector?.stop()

        val detector =
            MotionDetector(
                context =
                    applicationContext,
                sensitivity =
                    settings.sensitivity,
                initialCalibration =
                    initialCalibration,
                onCalibrated = calibrated@{
                    calibration ->
                    if (AlarmStateStore.state.value.phase != AlarmPhase.CALIBRATING ||
                        !checkOutputs()
                    ) return@calibrated
                    unlockRequired = true

                    AlarmStateStore.update(
                        AlarmRuntimeState(
                            phase =
                                AlarmPhase.ARMED,
                            message =
                                "Protezione attiva. " +
                                "Non muovere il dispositivo."
                        )
                    )

                    container.sessionStateRepository.savePhase(AlarmPhase.ARMED)
                    container.sessionStateRepository.saveCalibration(calibration)

                    if (recordArmedEvent) {
                        container
                            .eventRepository
                            .add(
                                AlarmEventType.ARMED,
                                "Noise floor " +
                                    String.format(
                                        Locale.US,
                                        "%.3f m/s²",
                                        calibration.noiseFloor
                                    )
                            )
                    }

                    updateNotification(
                        AlarmPhase.ARMED,
                        "Protezione attiva",
                        "Il movimento del telefono " +
                            "farà scattare l'allarme."
                    )
                },
                onMovement = {
                    trigger ->
                    triggerAlarm(trigger)
                }
            )

        motionDetector = detector

        if (!detector.start()) {
            container
                .eventRepository
                .add(
                    AlarmEventType.ERROR,
                    "Accelerometro non disponibile."
                )

            AlarmStateStore.update(
                AlarmRuntimeState(
                    phase =
                        AlarmPhase.ERROR,
                    message =
                        "Accelerometro non disponibile."
                )
            )

            updateNotification(
                AlarmPhase.ERROR,
                "Errore sensore",
                "Accelerometro non disponibile."
            )

            serviceScope.launch {
                delay(2_000)
                disarm()
            }
        }
    }

    private fun triggerAlarm(
        trigger: MotionTrigger
    ) {
        if (
            AlarmStateStore.state
                .value.phase !=
            AlarmPhase.ARMED
        ) {
            return
        }

        if (!checkOutputs()) return

        AlarmStateStore.update(
            AlarmRuntimeState(
                phase =
                    AlarmPhase.TRIGGERED,
                message =
                    "Movimento rilevato!",
                lastMotionDelta =
                    trigger
                        .accelerationDelta,
                triggeredAt =
                    System.currentTimeMillis()
            )
        )

        container.sessionStateRepository.savePhase(AlarmPhase.TRIGGERED)

        container
            .eventRepository
            .add(
                AlarmEventType.TRIGGERED,
                "Accel=" +
                    String.format(
                        Locale.US,
                        "%.2f",
                        trigger
                            .accelerationDelta
                    ) +
                    " m/s²; Gyro=" +
                    String.format(
                        Locale.US,
                        "%.2f",
                        trigger
                            .gyroscopeMagnitude
                    ) +
                    " rad/s"
            )

        startAsForeground(
            phase =
                AlarmPhase.TRIGGERED,
            title =
                "⚠ Movimento rilevato",
            text =
                "Apri l'app e autenticati " +
                "per fermare l'allarme."
        )

        narrowOutputs(outputController.start(outputs))
    }

    private fun prepareOutputs(settings: AppSettings, mask: Int): Boolean {
        outputs = AlarmOutputs.fromMask(mask)
        val selected = AlarmOutputs.selected(settings).restrictTo(outputs)
        if (!narrowOutputs(container.hardwareDiagnostics.availableOutputs(selected))) return false
        if (outputs.flash && !outputController.watchFlash()) {
            if (!narrowOutputs(outputs.copy(flash = false))) return false
        }

        // Detect in-session permission or volume loss without querying hardware
        // on the hot sensor path. Activation and delivery also recheck immediately.
        outputCheck?.cancel()
        outputCheck = serviceScope.launch {
            while (true) {
                delay(5_000)
                if (!checkOutputs()) break
            }
        }
        return true
    }

    private fun checkOutputs(): Boolean =
        narrowOutputs(container.hardwareDiagnostics.availableOutputs(outputs))

    private fun narrowOutputs(next: AlarmOutputs): Boolean {
        if (!next.any) {
            failWithoutOutputs()
            return false
        }
        if (next != outputs) {
            outputController.stopLost(outputs, next)
            outputs = next
            if (!container.sessionStateRepository.restrictOutputs(next.mask)) {
                failWithoutOutputs()
                return false
            }
        }
        return true
    }

    private fun stopMonitoring() {
        armingJob?.cancel()
        armingJob = null
        outputCheck?.cancel()
        outputCheck = null
        motionDetector?.stop()
        motionDetector = null
        outputs = AlarmOutputs.fromMask(0)
        outputController.unwatchFlash()
        outputController.stop()
        releaseWakeLock()
    }

    private fun failWithoutOutputs() {
        stopMonitoring()
        container.eventRepository.add(AlarmEventType.ERROR, AlarmOutputs.NONE_MESSAGE)
        // Losing the last output after arming must not become an unauthenticated
        // disarm. Keep only a locked error, never a resumable armed session.
        if (unlockRequired) {
            container.sessionStateRepository.savePhase(AlarmPhase.OUTPUT_LOST, 0)
            AlarmStateStore.outputLost()
        } else {
            container.sessionStateRepository.clear()
            AlarmStateStore.reset()
            Toast.makeText(this, AlarmOutputs.NONE_MESSAGE, Toast.LENGTH_LONG).show()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (unlockRequired) {
            // POST_NOTIFICATIONS can be revoked while the service is running.
            runCatching {
                if (notificationManager.areNotificationsEnabled()) {
                    updateNotification(AlarmPhase.ERROR, "Monitoraggio interrotto", AlarmOutputs.NONE_MESSAGE)
                }
            }
        }
        stopSelf()
    }

    private fun disarm() {
        val previous =
            AlarmStateStore.state
                .value.phase

        stopMonitoring()
        unlockRequired = false
        notificationManager.cancel(NOTIFICATION_ID)

        when (previous) {
            AlarmPhase.ARMING,
            AlarmPhase.CALIBRATING ->
                container
                    .eventRepository
                    .add(
                        AlarmEventType.CANCELED,
                        "Armamento annullato."
                    )

            AlarmPhase.ARMED,
            AlarmPhase.OUTPUT_LOST,
            AlarmPhase.TRIGGERED ->
                container
                    .eventRepository
                    .add(
                        AlarmEventType.DISARMED,
                        "Allarme disattivato."
                    )

            else -> Unit
        }

        container.sessionStateRepository.clear()
        AlarmStateStore.reset()

        ServiceCompat.stopForeground(
            this,
            ServiceCompat
                .STOP_FOREGROUND_REMOVE
        )

        stopSelf()
    }

    private fun startAsForeground(
        phase: AlarmPhase,
        title: String,
        text: String
    ) {
        val notification =
            buildNotification(
                phase,
                title,
                text
            )

        val serviceType =
            if (
                Build.VERSION.SDK_INT >=
                Build.VERSION_CODES
                    .UPSIDE_DOWN_CAKE
            ) {
                ServiceInfo
                    .FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }

        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            serviceType
        )
    }

    private fun updateNotification(
        phase: AlarmPhase,
        title: String,
        text: String
    ) {
        notificationManager.notify(
            NOTIFICATION_ID,
            buildNotification(
                phase,
                title,
                text
            )
        )
    }

    private fun buildNotification(
        phase: AlarmPhase,
        title: String,
        text: String
    ): Notification {

        val openAppIntent =
            Intent(
                this,
                MainActivity::class.java
            ).apply {
                flags =
                    Intent
                        .FLAG_ACTIVITY_SINGLE_TOP or
                    Intent
                        .FLAG_ACTIVITY_CLEAR_TOP
            }

        val pendingIntent =
            PendingIntent.getActivity(
                this,
                100,
                openAppIntent,
                PendingIntent
                    .FLAG_UPDATE_CURRENT or
                    PendingIntent
                        .FLAG_IMMUTABLE
            )

        val channelId =
            if (
                phase ==
                AlarmPhase.TRIGGERED
            ) {
                CHANNEL_ALARM
            } else {
                CHANNEL_MONITOR
            }

        return NotificationCompat
            .Builder(
                this,
                channelId
            )
            .setSmallIcon(
                R.drawable.ic_stat_shield
            )
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(
                pendingIntent
            )
            .setOngoing(
                phase != AlarmPhase.ERROR
            )
            .setOnlyAlertOnce(
                phase !=
                    AlarmPhase.TRIGGERED
            )
            .setCategory(
                if (
                    phase ==
                    AlarmPhase.TRIGGERED
                ) {
                    NotificationCompat
                        .CATEGORY_ALARM
                } else {
                    NotificationCompat
                        .CATEGORY_SERVICE
                }
            )
            .setPriority(
                if (
                    phase ==
                    AlarmPhase.TRIGGERED
                ) {
                    NotificationCompat
                        .PRIORITY_HIGH
                } else {
                    NotificationCompat
                        .PRIORITY_LOW
                }
            )
            .build()
    }

    private fun createNotificationChannels() {
        val monitor =
            NotificationChannel(
                CHANNEL_MONITOR,
                "Monitoraggio antifurto",
                NotificationManager
                    .IMPORTANCE_LOW
            ).apply {
                description =
                    "Mostrata mentre l'allarme " +
                    "da tavolo è armato."
                setSound(null, null)
                enableVibration(false)
            }

        val alarm =
            NotificationChannel(
                CHANNEL_ALARM,
                "Allarme movimento",
                NotificationManager
                    .IMPORTANCE_HIGH
            ).apply {
                description =
                    "Notifica quando viene " +
                    "rilevato movimento."
                setSound(null, null)
                enableVibration(false)
            }

        notificationManager
            .createNotificationChannels(
                listOf(
                    monitor,
                    alarm
                )
            )
    }

    private fun acquireWakeLock() {
        if (
            wakeLock?.isHeld == true
        ) {
            return
        }

        val powerManager =
            getSystemService(
                Context.POWER_SERVICE
            ) as PowerManager

        wakeLock =
            powerManager.newWakeLock(
                PowerManager
                    .PARTIAL_WAKE_LOCK,
                "TabletopAlarm:" +
                    "MotionMonitoring"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                runCatching {
                    it.release()
                }
            }
        }

        wakeLock = null
    }


    private fun restorePersistedSession() {
        val persisted =
            container.sessionStateRepository.read()
                ?: run {
                    stopSelf()
                    return
                }

        if (persisted.phase == AlarmPhase.OUTPUT_LOST) {
            AlarmStateStore.outputLost()
            stopSelf()
            return
        }
        unlockRequired = persisted.phase == AlarmPhase.TRIGGERED || persisted.phase == AlarmPhase.ARMED

        // START_STICKY recovery must enter foreground before suspend work.
        if (persisted.phase == AlarmPhase.TRIGGERED) {
            startAsForeground(
                phase = AlarmPhase.TRIGGERED,
                title = "⚠ Movimento rilevato",
                text = "Ripristino allarme. Apri l'app per disattivarlo."
            )
        } else {
            startAsForeground(
                phase = AlarmPhase.CALIBRATING,
                title = "Ripristino protezione",
                text = "Riattivazione monitoraggio sensori."
            )
        }

        acquireWakeLock()

        AlarmStateStore.update(
            AlarmRuntimeState(
                phase = AlarmPhase.CALIBRATING,
                message = "Verifica degli avvisi…",
                restoringLockedSession = unlockRequired
            )
        )
        armingJob = serviceScope.launch {
            val settings =
                container.settingsRepository.settings.first()

            if (!prepareOutputs(settings, persisted.outputMask)) return@launch

            when (persisted.phase) {
                AlarmPhase.TRIGGERED -> {
                    AlarmStateStore.update(
                        AlarmRuntimeState(
                            phase = AlarmPhase.TRIGGERED,
                            message = "Movimento rilevato!",
                            triggeredAt = persisted.updatedAtWallClock
                        )
                    )

                    narrowOutputs(outputController.start(outputs))
                }

                AlarmPhase.ARMED -> {
                    val calibration = persisted.calibration

                    if (calibration != null) {
                        AlarmStateStore.update(
                            AlarmRuntimeState(
                                phase = AlarmPhase.CALIBRATING,
                                message = "Ripristino protezione…",
                                restoringLockedSession = true
                            )
                        )

                        startMotionMonitoring(
                            settings = settings,
                            initialCalibration = calibration,
                            recordArmedEvent = false
                        )
                    } else {
                        restartWithFreshCalibration(settings)
                    }
                }

                AlarmPhase.ARMING,
                AlarmPhase.CALIBRATING -> {
                    restartWithFreshCalibration(settings)
                }

                AlarmPhase.DISARMED,
                AlarmPhase.OUTPUT_LOST,
                AlarmPhase.ERROR -> {
                    container.sessionStateRepository.clear()
                    releaseWakeLock()
                    stopSelf()
                }
            }
        }
    }

    private fun restartWithFreshCalibration(
        settings: AppSettings
    ) {
        AlarmStateStore.update(
            AlarmRuntimeState(
                phase = AlarmPhase.CALIBRATING,
                message = "Ripristino protezione e ricalibrazione…",
                restoringLockedSession = unlockRequired
            )
        )

        if (!unlockRequired) {
            container.sessionStateRepository.savePhase(AlarmPhase.CALIBRATING)
        }

        updateNotification(
            AlarmPhase.CALIBRATING,
            "Ripristino protezione",
            "Ricalibrazione sensori in corso."
        )

        startMotionMonitoring(
            settings = settings,
            recordArmedEvent = false
        )
    }

    override fun onDestroy() {
        stopMonitoring()
        serviceScope.cancel()

        if (AlarmStateStore.state.value.phase != AlarmPhase.OUTPUT_LOST) {
            AlarmStateStore.reset()
        }

        super.onDestroy()
    }

    override fun onBind(
        intent: Intent?
    ): IBinder? = null

    companion object {
        private const val ACTION_ARM =
            "com.riccardopinato.tabletopalarm.action.ARM"

        private const val ACTION_DISARM =
            "com.riccardopinato.tabletopalarm.action.DISARM"

        private const val NOTIFICATION_ID =
            4101

        private const val CHANNEL_MONITOR =
            "tabletop_monitor"

        private const val CHANNEL_ALARM =
            "tabletop_alarm"

        private const val EXTRA_OUTPUTS = "allowed_outputs"

        fun arm(context: Context, outputMask: Int) {
            val intent =
                Intent(
                    context,
                    AlarmForegroundService::class.java
                ).setAction(
                    ACTION_ARM
                ).putExtra(EXTRA_OUTPUTS, outputMask)

            ContextCompat
                .startForegroundService(
                    context,
                    intent
                )
        }

        fun disarm(context: Context) {
            val intent =
                Intent(
                    context,
                    AlarmForegroundService::class.java
                ).setAction(
                    ACTION_DISARM
                )

            // Il disarmo viene richiesto dall'Activity visibile mentre
            // il servizio è già attivo. Non avviare un nuovo FGS solo
            // per spegnerlo, altrimenti Android potrebbe richiedere una
            // nuova chiamata a startForeground().
            runCatching {
                context.startService(intent)
            }
        }
    }
}
