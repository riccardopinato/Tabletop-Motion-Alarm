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
import com.riccardopinato.tabletopalarm.security.AutoLockAfterArm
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
    private var calibrationTimeout: Job? = null
    private var motionDetector:
        MotionDetector? = null
    private var wakeLock:
        PowerManager.WakeLock? = null
    private var outputCheck: Job? = null
    private var outputs = AlarmOutputs.fromMask(0)
    private var unlockRequired = false
    private var lockAttemptToken: String? = null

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
            ACTION_ARM -> beginArming(intent.getIntExtra(EXTRA_OUTPUTS, 0), intent.getStringExtra(EXTRA_AUTO_LOCK_REQUEST))
            ACTION_DISARM -> disarm()
            ACTION_CANCEL_ARMING -> {
                if (!cancelArmingIfUnprotected() &&
                    (AlarmStateStore.state.value.phase == AlarmPhase.DISARMED ||
                        AlarmStateStore.state.value.phase == AlarmPhase.OUTPUT_LOST)
                ) {
                    // A stale cancel may have started an otherwise idle
                    // service. Do not clear any retained locked session.
                    stopSelf(startId)
                    return START_NOT_STICKY
                }
            }
            null -> restorePersistedSession()
        }

        return START_STICKY
    }

    private fun beginArming(outputMask: Int, lockToken: String?) {
        if (
            AlarmStateStore.state
                .value.phase !=
            AlarmPhase.DISARMED
        ) {
            AutoLockAfterArm.cancel(lockToken)
            return
        }

        lockAttemptToken = lockToken
        AlarmStateStore.update(
            AlarmRuntimeState(
                phase = AlarmPhase.ARMING,
                countdownSeconds = 0,
                message = getString(R.string.locale_status_preparing)
            )
        )

        startAsForeground(
            phase = AlarmPhase.ARMING,
            title = getString(R.string.locale_notification_preparing_title),
            text = getString(R.string.locale_notification_prepare_body)
        )

        if (!container.sessionStateRepository.savePhase(AlarmPhase.ARMING, outputMask)) {
            failMonitoring(STORAGE_ERROR, R.string.locale_storage_error)
            return
        }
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
                                getString(R.string.locale_status_countdown, remaining)
                        )
                    )

                    updateNotification(
                        AlarmPhase.ARMING,
                        getString(R.string.locale_notification_preparing_title),
                        getString(R.string.locale_notification_countdown, remaining)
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
                            getString(R.string.locale_status_calibrating)
                    )
                )

                if (!container.sessionStateRepository.savePhase(AlarmPhase.CALIBRATING)) {
                    failMonitoring(STORAGE_ERROR, R.string.locale_storage_error)
                    return@launch
                }

                updateNotification(
                    AlarmPhase.CALIBRATING,
                    getString(R.string.locale_notification_calibrating_title),
                    getString(R.string.locale_notification_calibration_body)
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
        calibrationTimeout?.cancel()
        calibrationTimeout = null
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
                    calibrationTimeout?.cancel()
                    calibrationTimeout = null
                    if (!container.sessionStateRepository.savePhase(AlarmPhase.ARMED, outputs.mask, calibration)) {
                        failMonitoring(STORAGE_ERROR, R.string.locale_storage_error)
                        return@calibrated
                    }
                    unlockRequired = true

                    AlarmStateStore.update(
                        AlarmRuntimeState(
                            phase =
                                AlarmPhase.ARMED,
                            message =
                                getString(R.string.locale_status_armed)
                        )
                    )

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
                        getString(R.string.locale_notification_armed_title),
                        getString(R.string.locale_notification_armed_body)
                    )
                    // Only the fresh, successfully persisted session can request
                    // a one-shot lock, after the ongoing notification is posted.
                    val lockToken = lockAttemptToken
                    lockAttemptToken = null
                    if (lockToken != null) {
                        val monitorPermitted = runCatching {
                            notificationManager.areNotificationsEnabled() &&
                                notificationManager.getNotificationChannel(CHANNEL_MONITOR)?.let {
                                    it.importance != NotificationManager.IMPORTANCE_NONE
                                } == true
                        }.getOrDefault(false)
                        AutoLockAfterArm.complete(
                            context = this,
                            token = lockToken,
                            fresh = recordArmedEvent,
                            armedPersisted = true,
                            stillArmed = AlarmStateStore.state.value.phase == AlarmPhase.ARMED,
                            outputsAvailable = outputs.any,
                            monitorNotificationPermitted = monitorPermitted
                        )
                    }
                },
                onMovement = {
                    trigger ->
                    triggerAlarm(trigger)
                }
            )

        motionDetector = detector

        if (!detector.start()) {
            cancelAutoLock()
            if (unlockRequired) {
                failMonitoring("Accelerometro non disponibile.", R.string.locale_sensor_missing)
                return
            }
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
                        getString(R.string.locale_sensor_missing)
                )
            )

            updateNotification(
                AlarmPhase.ERROR,
                getString(R.string.locale_notification_sensor_error),
                getString(R.string.locale_sensor_missing)
            )

            serviceScope.launch {
                delay(2_000)
                // This timeout belongs only to the failed fresh detector.
                if (motionDetector === detector &&
                    AlarmStateStore.state.value.phase == AlarmPhase.ERROR
                ) {
                    cancelArmingIfUnprotected()
                }
            }
            return
        }

        // A registered sensor need not deliver samples. Bound the calibration
        // phase, but leave existing armed monitoring behavior unchanged.
        if (AlarmStateStore.state.value.phase == AlarmPhase.CALIBRATING) {
            calibrationTimeout = serviceScope.launch {
                delay(CALIBRATION_TIMEOUT_MS)
                if (motionDetector === detector &&
                    AlarmStateStore.state.value.phase == AlarmPhase.CALIBRATING
                ) {
                    failMonitoring("Calibrazione sensori non completata.", R.string.locale_calibration_timeout)
                }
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
                    getString(R.string.locale_status_triggered),
                lastMotionDelta =
                    trigger
                        .accelerationDelta,
                triggeredAt =
                    System.currentTimeMillis()
            )
        )

        // Movement has already occurred. Keep working local alerts even if
        // recovery cannot be committed, but never replay the old armed state.
        val saved = container.sessionStateRepository.savePhase(AlarmPhase.TRIGGERED, outputs.mask)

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
                getString(R.string.locale_notification_triggered_title),
            text = if (saved) {
                getString(R.string.locale_notification_triggered_body)
            } else {
                getString(R.string.locale_notification_triggered_no_recovery)
            }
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
            failMonitoring(AlarmOutputs.NONE_MESSAGE, R.string.ux_no_alarm_output)
            return false
        }
        if (next != outputs) {
            outputController.stopLost(outputs, next)
            outputs = next
            if (!container.sessionStateRepository.restrictOutputs(next.mask)) {
                failMonitoring(STORAGE_ERROR, R.string.locale_storage_error)
                return false
            }
        }
        return true
    }

    private fun cancelAutoLock() {
        AutoLockAfterArm.cancel(lockAttemptToken)
        lockAttemptToken = null
    }

    private fun stopMonitoring() {
        cancelAutoLock()
        armingJob?.cancel()
        armingJob = null
        calibrationTimeout?.cancel()
        calibrationTimeout = null
        outputCheck?.cancel()
        outputCheck = null
        motionDetector?.stop()
        motionDetector = null
        outputs = AlarmOutputs.fromMask(0)
        outputController.unwatchFlash()
        outputController.stop()
        releaseWakeLock()
    }

    private fun failMonitoring(reason: String, @androidx.annotation.StringRes reasonRes: Int) {
        stopMonitoring()
        val sessions = container.sessionStateRepository
        val saved = if (unlockRequired) sessions.savePhase(AlarmPhase.OUTPUT_LOST, 0) else sessions.clear()
        val detail = if (saved) reason else STORAGE_ERROR
        // Preserve the stored event text; only the current UI/notification is localized.
        val visibleDetail = getString(if (saved) reasonRes else R.string.locale_storage_error)
        container.eventRepository.add(AlarmEventType.ERROR, detail)
        // Interruption after arming is never an unauthenticated disarm.
        if (unlockRequired) {
            AlarmStateStore.outputLost(visibleDetail, getString(R.string.locale_unlock_hint))
        } else {
            AlarmStateStore.reset()
            Toast.makeText(this, visibleDetail, Toast.LENGTH_LONG).show()
        }
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (unlockRequired) {
            // POST_NOTIFICATIONS can be revoked while the service is running.
            runCatching {
                if (notificationManager.areNotificationsEnabled()) {
                    updateNotification(AlarmPhase.ERROR, getString(R.string.locale_notification_interrupted), visibleDetail)
                }
            }
        }
        stopSelf()
    }

    private fun cancelArmingIfUnprotected(): Boolean {
        val runtime = AlarmStateStore.state.value
        // UI cancellation is not authentication. Recheck the live service
        // phase because a countdown/calibration action may arrive after arming.
        if (unlockRequired || runtime.restoringLockedSession) return false
        if (runtime.phase != AlarmPhase.ARMING &&
            runtime.phase != AlarmPhase.CALIBRATING &&
            runtime.phase != AlarmPhase.ERROR
        ) return false
        disarm()
        return true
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

        if (!container.sessionStateRepository.clear()) {
            // The local alarm has stopped; a stale disk session may still
            // require authentication after restart, never claim a durable clear.
            Toast.makeText(this, getString(R.string.locale_stopped_storage_error), Toast.LENGTH_LONG).show()
        }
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
                getString(R.string.locale_channel_monitor),
                NotificationManager
                    .IMPORTANCE_LOW
            ).apply {
                description =
                    getString(R.string.locale_channel_monitor_description)
                setSound(null, null)
                enableVibration(false)
            }

        val alarm =
            NotificationChannel(
                CHANNEL_ALARM,
                getString(R.string.locale_channel_alarm),
                NotificationManager
                    .IMPORTANCE_HIGH
            ).apply {
                description =
                    getString(R.string.locale_channel_alarm_description)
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
        cancelAutoLock()
        val persisted =
            container.sessionStateRepository.read()
                ?: run {
                    stopSelf()
                    return
                }

        if (persisted.phase == AlarmPhase.OUTPUT_LOST) {
            AlarmStateStore.outputLost(getString(R.string.locale_output_lost_default), getString(R.string.locale_unlock_hint))
            stopSelf()
            return
        }
        unlockRequired = persisted.phase == AlarmPhase.TRIGGERED || persisted.phase == AlarmPhase.ARMED

        // START_STICKY recovery must enter foreground before suspend work.
        if (persisted.phase == AlarmPhase.TRIGGERED) {
            startAsForeground(
                phase = AlarmPhase.TRIGGERED,
                title = getString(R.string.locale_notification_triggered_title),
                text = getString(R.string.locale_notification_recover_triggered)
            )
        } else {
            startAsForeground(
                phase = AlarmPhase.CALIBRATING,
                title = getString(R.string.locale_notification_recover_title),
                text = getString(R.string.locale_notification_recover_body)
            )
        }

        acquireWakeLock()

        AlarmStateStore.update(
            AlarmRuntimeState(
                phase = AlarmPhase.CALIBRATING,
                message = getString(R.string.locale_status_checking_outputs),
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
                            message = getString(R.string.locale_status_triggered),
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
                                message = getString(R.string.locale_status_recovering),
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
                message = getString(R.string.locale_status_recalibrating),
                restoringLockedSession = unlockRequired
            )
        )

        if (!unlockRequired && !container.sessionStateRepository.savePhase(AlarmPhase.CALIBRATING)) {
            failMonitoring(STORAGE_ERROR, R.string.locale_storage_error)
            return
        }

        updateNotification(
            AlarmPhase.CALIBRATING,
            getString(R.string.locale_notification_recover_title),
            getString(R.string.locale_notification_recalibrating_body)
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
            if (unlockRequired) AlarmStateStore.outputLost(getString(R.string.locale_output_lost_default), getString(R.string.locale_unlock_hint)) else AlarmStateStore.reset()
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

        private const val ACTION_CANCEL_ARMING =
            "com.riccardopinato.tabletopalarm.action.CANCEL_ARMING"

        private const val NOTIFICATION_ID =
            4101

        private const val CHANNEL_MONITOR =
            "tabletop_monitor"

        private const val CHANNEL_ALARM =
            "tabletop_alarm"

        private const val EXTRA_OUTPUTS = "allowed_outputs"
        private const val EXTRA_AUTO_LOCK_REQUEST = "auto_lock_request"
        private const val CALIBRATION_TIMEOUT_MS = 10_000L
        private const val STORAGE_ERROR = "Impossibile salvare la sessione. Controlla la memoria."

        fun arm(context: Context, outputMask: Int, requestAutoLock: Boolean = false) {
            val lockToken = if (requestAutoLock) AutoLockAfterArm.prepare(context) else null
            val intent =
                Intent(
                    context,
                    AlarmForegroundService::class.java
                ).setAction(
                    ACTION_ARM
                ).putExtra(EXTRA_OUTPUTS, outputMask)
                    .putExtra(EXTRA_AUTO_LOCK_REQUEST, lockToken)

            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (error: RuntimeException) {
                AutoLockAfterArm.cancel(lockToken)
                throw error
            }
        }

        fun disarm(context: Context) {
            requestStop(context, ACTION_DISARM)
        }

        fun cancelArming(context: Context) {
            requestStop(context, ACTION_CANCEL_ARMING)
        }

        private fun requestStop(context: Context, action: String) {
            val intent =
                Intent(
                    context,
                    AlarmForegroundService::class.java
                ).setAction(action)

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
