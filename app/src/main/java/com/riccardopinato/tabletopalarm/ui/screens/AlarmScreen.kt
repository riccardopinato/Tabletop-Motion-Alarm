package com.riccardopinato.tabletopalarm.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import com.riccardopinato.tabletopalarm.security.AutoLockAfterArm
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import com.riccardopinato.tabletopalarm.R
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riccardopinato.tabletopalarm.data.SecurityRepository
import com.riccardopinato.tabletopalarm.data.SettingsRepository
import com.riccardopinato.tabletopalarm.hardware.AlarmOutputs
import com.riccardopinato.tabletopalarm.hardware.HardwareDiagnostics
import com.riccardopinato.tabletopalarm.hardware.HardwareSnapshot
import com.riccardopinato.tabletopalarm.model.AppSettings
import com.riccardopinato.tabletopalarm.model.Sensitivity
import com.riccardopinato.tabletopalarm.service.AlarmForegroundService
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmRuntimeState
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import com.riccardopinato.tabletopalarm.ui.components.AlarmStatusCard
import com.riccardopinato.tabletopalarm.ui.components.PermissionInfoDialog
import com.riccardopinato.tabletopalarm.ui.components.SetPinDialog
import com.riccardopinato.tabletopalarm.ui.components.SettingSwitchRow
import com.riccardopinato.tabletopalarm.ui.components.UtilityChoice
import com.riccardopinato.tabletopalarm.ui.components.UtilityPanel
import com.riccardopinato.tabletopalarm.ui.components.UtilityPrimaryAction
import com.riccardopinato.tabletopalarm.ui.components.UtilitySectionHeader
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent
import kotlinx.coroutines.launch

@Composable
fun AlarmScreen(
    diagnostics: HardwareDiagnostics,
    settingsRepository: SettingsRepository,
    securityRepository: SecurityRepository,
    hardware: HardwareSnapshot,
    runtime: AlarmRuntimeState,
    onRequestDisarm: () -> Unit,
    widgetArmPending: Boolean = false,
    onWidgetArmConsumed: () -> Boolean = { false }
) {
    val context = LocalContext.current
    val noAlarmOutputMessage = stringResource(R.string.ux_no_alarm_output)
    val scope = rememberCoroutineScope()

    val settingsSnapshot by
        settingsRepository.settings.collectAsStateWithLifecycle(initialValue = null)
    val settings = settingsSnapshot ?: AppSettings()

    val hasPinSnapshot by
        securityRepository.hasPin.collectAsStateWithLifecycle(initialValue = null)
    val hasPin = hasPinSnapshot == true
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()

    var showSetPin by remember { mutableStateOf(false) }
    var showPermissionInfo by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        onDispose { AutoLockAfterArm.invalidateActivity(context) }
    }

    fun armIfAvailable(cameraRefused: Boolean = false, requestAutoLock: Boolean = false) {
        val selected = AlarmOutputs.selected(settings)
        val outputs = diagnostics.availableOutputs(
            selected.copy(flash = selected.flash && !cameraRefused)
        )
        if (outputs.any) {
            AlarmForegroundService.arm(context, outputs.mask, requestAutoLock)
        } else {
            Toast.makeText(context, noAlarmOutputMessage, Toast.LENGTH_LONG).show()
        }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { result ->
            armIfAvailable(cameraRefused = result[Manifest.permission.CAMERA] == false)
        }

    fun missingPermissions(): List<String> = buildList {
        if (
            hardware.hasFlash && settings.flashEnabled &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            add(Manifest.permission.CAMERA)
        }

        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            add(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun requestArm() {
        if (!hasPin) {
            showSetPin = true
            return
        }

        val missing = missingPermissions()

        val canRequestFlash = Manifest.permission.CAMERA in missing
        if (missing.isNotEmpty() &&
            (canRequestFlash || diagnostics.availableOutputs(AlarmOutputs.selected(settings)).any)
        ) {
            showPermissionInfo = true
        } else {
            armIfAvailable(requestAutoLock = true)
        }
    }

    // Do not start a service from a receiver or a background activity. Consume a
    // valid tap only once, then use the exact same setup/permission path as the button.
    LaunchedEffect(widgetArmPending, settingsSnapshot, hasPinSnapshot, lifecycleState, runtime.phase) {
        if (widgetArmPending && settingsSnapshot != null && hasPinSnapshot != null &&
            lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            val validTap = onWidgetArmConsumed()
            if (validTap && settings.onboardingCompleted && hardware.hasAccelerometer &&
                AlarmStateStore.state.value.phase == AlarmPhase.DISARMED &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            ) {
                requestArm()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = "TABLETOP",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = OmniAccent
            )

            Text(
                text = "Motion Alarm",
                style = MaterialTheme.typography.headlineLarge
            )
        }

        AlarmStatusCard(
            runtime = runtime,
            countdownTotal = settings.countdownSeconds,
            hardware = hardware
        )

        if (hasPinSnapshot == false && runtime.phase == AlarmPhase.DISARMED) {
            UtilityPanel(
                containerColor = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.security_pin_required),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )

                    Text(
                        text = stringResource(R.string.security_pin_setup_required),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )

                    UtilityPrimaryAction(
                        label = stringResource(R.string.security_set_pin),
                        enabled = true,
                        onClick = { showSetPin = true }
                    )
                }
            }
        }

        UtilityPrimaryAction(
            label = actionLabel(runtime),
            // Only starting a new alarm depends on sensor enumeration.
            enabled = runtime.phase != AlarmPhase.DISARMED ||
                (hardware.hasAccelerometer && settingsSnapshot != null && hasPinSnapshot != null),
            destructive = runtime.phase == AlarmPhase.TRIGGERED,
            onClick = {
                when (runtime.phase) {
                    AlarmPhase.DISARMED -> requestArm()

                    AlarmPhase.CALIBRATING ->
                        if (runtime.restoringLockedSession) onRequestDisarm()
                        else AlarmForegroundService.cancelArming(context)

                    AlarmPhase.ARMING,
                    AlarmPhase.ERROR ->
                        AlarmForegroundService.cancelArming(context)

                    AlarmPhase.OUTPUT_LOST,
                    AlarmPhase.ARMED,
                    AlarmPhase.TRIGGERED ->
                        onRequestDisarm()
                }
            }
        )

        UtilitySectionHeader(
            title = stringResource(R.string.ux_countdown),
            trailing = stringResource(R.string.ux_seconds, settings.countdownSeconds)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(3, 5, 10, 15).forEach { seconds ->
                UtilityChoice(
                    label = stringResource(R.string.ux_seconds, seconds),
                    selected = settings.countdownSeconds == seconds,
                    enabled = runtime.phase == AlarmPhase.DISARMED,
                    onClick = {
                        scope.launch {
                            settingsRepository.setCountdown(seconds)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        UtilitySectionHeader(
            title = stringResource(R.string.ux_sensitivity),
            trailing = sensitivityLabel(settings.sensitivity)
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Sensitivity.entries.forEach { sensitivity ->
                UtilityChoice(
                    label = sensitivityLabel(sensitivity),
                    selected = settings.sensitivity == sensitivity,
                    enabled = runtime.phase == AlarmPhase.DISARMED,
                    onClick = {
                        scope.launch {
                            settingsRepository.setSensitivity(sensitivity)
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        UtilityPanel {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                SettingSwitchRow(
                    title = stringResource(R.string.ux_siren),
                    subtitle = stringResource(R.string.ux_siren_hint),
                    checked = settings.soundEnabled,
                    enabled = runtime.phase == AlarmPhase.DISARMED,
                    onCheckedChange = {
                        scope.launch {
                            settingsRepository.setSoundEnabled(it)
                        }
                    }
                )

                SettingSwitchRow(
                    title = stringResource(R.string.ux_vibration),
                    subtitle = stringResource(R.string.ux_vibration_hint),
                    checked = settings.vibrationEnabled,
                    enabled =
                        runtime.phase == AlarmPhase.DISARMED &&
                            hardware.hasVibrator,
                    onCheckedChange = {
                        scope.launch {
                            settingsRepository.setVibrationEnabled(it)
                        }
                    }
                )

                SettingSwitchRow(
                    title = stringResource(R.string.ux_flash_led),
                    subtitle =
                        if (hardware.hasFlash) {
                            stringResource(R.string.ux_flash_hint)
                        } else {
                            stringResource(R.string.ux_flash_unavailable)
                        },
                    checked = settings.flashEnabled && hardware.hasFlash,
                    enabled =
                        runtime.phase == AlarmPhase.DISARMED &&
                            hardware.hasFlash,
                    onCheckedChange = {
                        scope.launch {
                            settingsRepository.setFlashEnabled(it)
                        }
                    }
                )
            }
        }

        Spacer(Modifier.height(76.dp))
    }

    LaunchedEffect(runtime.phase) {
        if (runtime.phase != AlarmPhase.DISARMED) showSetPin = false
    }

    if (showSetPin && runtime.phase == AlarmPhase.DISARMED) {
        SetPinDialog(
            onDismiss = { showSetPin = false },
            onSave = { pin ->
                scope.launch {
                    securityRepository.setPinIfDisarmed(pin)
                    showSetPin = false
                }
            }
        )
    }

    if (showPermissionInfo) {
        val missing = missingPermissions()

        PermissionInfoDialog(
            needsCamera = missing.contains(Manifest.permission.CAMERA),
            needsNotifications =
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    missing.contains(Manifest.permission.POST_NOTIFICATIONS),
            onContinue = {
                showPermissionInfo = false
                permissionLauncher.launch(missing.toTypedArray())
            },
            onDismiss = { showPermissionInfo = false }
        )
    }
}

@Composable
private fun actionLabel(
    runtime: AlarmRuntimeState
): String =
    when (runtime.phase) {
        AlarmPhase.DISARMED -> stringResource(R.string.alarm_action_arm)
        AlarmPhase.ARMING -> stringResource(R.string.alarm_action_cancel_countdown, runtime.countdownSeconds)
        AlarmPhase.CALIBRATING ->
            if (runtime.restoringLockedSession) stringResource(R.string.alarm_action_unlock_disarm) else stringResource(R.string.alarm_action_cancel_calibration)
        AlarmPhase.ARMED -> stringResource(R.string.alarm_action_disarm)
        AlarmPhase.OUTPUT_LOST,
        AlarmPhase.TRIGGERED -> stringResource(R.string.alarm_action_unlock_disarm)
        AlarmPhase.ERROR -> stringResource(R.string.alarm_action_close)
    }

@Composable
private fun sensitivityLabel(sensitivity: Sensitivity): String =
    stringResource(
        when (sensitivity) {
            Sensitivity.LOW -> R.string.ux_sensitivity_low
            Sensitivity.MEDIUM -> R.string.ux_sensitivity_medium
            Sensitivity.HIGH -> R.string.ux_sensitivity_high
        }
    )
