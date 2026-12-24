package com.riccardopinato.tabletopalarm.ui.screens

import android.Manifest
import android.app.Activity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.riccardopinato.tabletopalarm.security.AutoLockAfterArm
import com.riccardopinato.tabletopalarm.service.AlarmStateStore
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.BuildConfig
import com.riccardopinato.tabletopalarm.auth.BiometricAuthManager
import com.riccardopinato.tabletopalarm.data.SecurityRepository
import com.riccardopinato.tabletopalarm.data.SettingsRepository
import com.riccardopinato.tabletopalarm.hardware.BatteryDiagnostics
import com.riccardopinato.tabletopalarm.hardware.HardwareDiagnostics
import com.riccardopinato.tabletopalarm.hardware.HardwareSnapshot
import com.riccardopinato.tabletopalarm.model.AppSettings
import com.riccardopinato.tabletopalarm.ui.components.SetPinDialog
import com.riccardopinato.tabletopalarm.ui.components.SettingSwitchRow
import com.riccardopinato.tabletopalarm.ui.components.UtilityPanel
import com.riccardopinato.tabletopalarm.ui.components.UtilitySecondaryAction
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent
import com.riccardopinato.tabletopalarm.ui.theme.OmniDanger
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    settingsRepository: SettingsRepository,
    securityRepository: SecurityRepository,
    biometricAuthManager: BiometricAuthManager,
    batteryDiagnostics: BatteryDiagnostics,
    onOpenAboutPrivacy: () -> Unit,
    diagnostics: HardwareDiagnostics,
    hardware: HardwareSnapshot,
    alarmRunning: Boolean
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val flashTestMessage = stringResource(R.string.ux_flash_test)
    val flashTestFailedMessage = stringResource(R.string.ux_flash_test_failed)
    val cameraDeniedMessage = stringResource(R.string.ux_camera_denied)
    val audioStartedMessage = stringResource(R.string.ux_audio_started)
    val vibrationTestMessage = stringResource(R.string.ux_vibration_test)
    val vibrationUnavailableMessage = stringResource(R.string.ux_vibration_unavailable)
    val batteryOpenedMessage = stringResource(R.string.ux_battery_opened)
    val batteryOpenFailedMessage = stringResource(R.string.ux_battery_open_failed)
    val pinUpdatedMessage = stringResource(R.string.ux_pin_updated)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lockFailure = stringResource(R.string.auto_lock_not_applied)
    var autoLockEnabled by remember { mutableStateOf(AutoLockAfterArm.isEnabled(context)) }
    var adminActive by remember { mutableStateOf(AutoLockAfterArm.isAdminActive(context)) }

    fun refreshAutoLock() {
        autoLockEnabled = AutoLockAfterArm.isEnabled(context)
        adminActive = AutoLockAfterArm.isAdminActive(context)
    }

    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshAutoLock()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val settings by
        settingsRepository.settings.collectAsStateWithLifecycle(
            initialValue = AppSettings()
        )

    val hasPin by
        securityRepository.hasPin.collectAsStateWithLifecycle(
            initialValue = false
        )

    var showSetPin by remember {
        mutableStateOf(false)
    }

    var statusMessage by remember {
        mutableStateOf<String?>(null)
    }

    val adminLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val accepted = result.resultCode == Activity.RESULT_OK
        if (!AutoLockAfterArm.enableFromActivationResult(context, accepted) && accepted) {
            // A stale/failed result cannot restore consent or revoke a later
            // independent grant. Profile still offers explicit revocation.
            statusMessage = lockFailure
        }
        refreshAutoLock()
    }

    fun disableAutoLock() {
        if (!AutoLockAfterArm.disable(context)) statusMessage = lockFailure
        refreshAutoLock()
    }

    val flashPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                scope.launch {
                    statusMessage =
                        if (diagnostics.testFlash()) {
                            flashTestMessage
                        } else {
                            flashTestFailedMessage
                        }
                }
            } else {
                statusMessage = cameraDeniedMessage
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
                text = stringResource(R.string.ux_settings),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = OmniAccent
            )

            Text(
                text = stringResource(R.string.ux_profile_title),
                style = MaterialTheme.typography.headlineLarge
            )
        }

        UtilityPanel {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionTitle(stringResource(R.string.ux_security))

                StatusLine(
                    label = "PIN",
                    ready = hasPin,
                    readyText = stringResource(R.string.ux_configured),
                    missingText = stringResource(R.string.ux_not_configured)
                )

                UtilitySecondaryAction(
                    label = if (hasPin) stringResource(R.string.ux_change_pin) else stringResource(R.string.security_set_pin),
                    enabled = !alarmRunning,
                    onClick = { showSetPin = true }
                )

                SettingSwitchRow(
                    title = stringResource(R.string.ux_biometrics),
                    subtitle = stringResource(R.string.ux_biometrics_hint),
                    checked = settings.biometricEnabled,
                    enabled =
                        hasPin &&
                            biometricAuthManager.isAvailable() &&
                            !alarmRunning,
                    onCheckedChange = {
                        scope.launch {
                            settingsRepository.setBiometricEnabled(it)
                        }
                    }
                )

                SettingSwitchRow(
                    title = stringResource(R.string.auto_lock_title),
                    subtitle = stringResource(R.string.auto_lock_explanation),
                    checked = autoLockEnabled,
                    enabled = autoLockEnabled ||
                        (!alarmRunning && AutoLockAfterArm.isSupported(context)),
                    onCheckedChange = { enabled ->
                        if (!enabled) {
                            disableAutoLock()
                        } else if (AlarmStateStore.state.value.phase == AlarmPhase.DISARMED) {
                            if (AutoLockAfterArm.isAdminActive(context)) {
                                if (!AutoLockAfterArm.enableAfterGrant(context)) statusMessage = lockFailure
                                refreshAutoLock()
                            } else {
                                try {
                                    adminLauncher.launch(AutoLockAfterArm.activationIntent(context))
                                } catch (_: RuntimeException) {
                                    AutoLockAfterArm.activationCanceled()
                                    statusMessage = lockFailure
                                }
                            }
                        }
                    }
                )

                if (adminActive) {
                    UtilitySecondaryAction(
                        label = stringResource(R.string.auto_lock_revoke),
                        onClick = { disableAutoLock() }
                    )
                }

                if (!AutoLockAfterArm.isSupported(context) && !adminActive) {
                    Text(
                        text = stringResource(R.string.auto_lock_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!biometricAuthManager.isAvailable()) {
                    Text(
                        text = stringResource(R.string.ux_biometrics_unavailable),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        UtilityPanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                SectionTitle(stringResource(R.string.ux_hardware_diagnostics))

                HardwareLine(stringResource(R.string.ux_accelerometer), hardware.hasAccelerometer)
                HardwareLine(stringResource(R.string.ux_gyroscope), hardware.hasGyroscope)
                HardwareLine(stringResource(R.string.ux_flash), hardware.hasFlash)
                HardwareLine(stringResource(R.string.ux_vibration), hardware.hasVibrator)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    UtilitySecondaryAction(
                        label = stringResource(R.string.ux_audio),
                        enabled = !alarmRunning,
                        onClick = {
                            diagnostics.testSound()
                            statusMessage = audioStartedMessage
                        },
                        modifier = Modifier.weight(1f)
                    )

                    UtilitySecondaryAction(
                        label = stringResource(R.string.ux_vibrate),
                        enabled = !alarmRunning && hardware.hasVibrator,
                        onClick = {
                            statusMessage =
                                if (diagnostics.testVibration()) {
                                    vibrationTestMessage
                                } else {
                                    vibrationUnavailableMessage
                                }
                        },
                        modifier = Modifier.weight(1f)
                    )

                    UtilitySecondaryAction(
                        label = stringResource(R.string.ux_flash),
                        enabled = !alarmRunning && hardware.hasFlash,
                        onClick = {
                            flashPermissionLauncher.launch(
                                Manifest.permission.CAMERA
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        UtilityPanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionTitle(stringResource(R.string.ux_background))

                val unrestricted =
                    batteryDiagnostics.isIgnoringBatteryOptimizations()

                StatusLine(
                    label = stringResource(R.string.ux_battery_optimization),
                    ready = unrestricted,
                    readyText = stringResource(R.string.ux_battery_exempt),
                    missingText = stringResource(R.string.ux_battery_standard),
                    neutralWhenMissing = true
                )

                Text(
                    text = stringResource(R.string.ux_battery_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                UtilitySecondaryAction(
                    label = stringResource(R.string.ux_battery_settings),
                    enabled = !alarmRunning,
                    onClick = {
                        val opened =
                            batteryDiagnostics.openBatteryOptimizationSettings()

                        statusMessage =
                            if (opened) {
                                batteryOpenedMessage
                            } else {
                                batteryOpenFailedMessage
                            }
                    }
                )
            }
        }

        UtilityPanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionTitle(stringResource(R.string.ux_data_info))

                Text(
                    text = stringResource(R.string.ux_backup_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                UtilitySecondaryAction(
                    label = stringResource(R.string.about_title),
                    onClick = onOpenAboutPrivacy
                )
            }
        }

        statusMessage?.let { message ->
            UtilityPanel(
                containerColor = MaterialTheme.colorScheme.primaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = message,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )

                    Text(
                        text = "OK",
                        modifier = Modifier
                            .clip(MaterialTheme.shapes.small)
                            .clickable { statusMessage = null }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = OmniAccent
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.ux_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    LaunchedEffect(alarmRunning) {
        if (alarmRunning) showSetPin = false
    }

    if (showSetPin && !alarmRunning) {
        SetPinDialog(
            onDismiss = { showSetPin = false },
            onSave = { pin ->
                scope.launch {
                    if (securityRepository.setPinIfDisarmed(pin)) {
                        statusMessage = pinUpdatedMessage
                    }
                    showSetPin = false
                }
            }
        )
    }
}

@Composable
private fun SectionTitle(
    title: String
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun StatusLine(
    label: String,
    ready: Boolean,
    readyText: String,
    missingText: String,
    neutralWhenMissing: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            style = MaterialTheme.typography.bodyMedium
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            ready -> OmniAccent
                            neutralWhenMissing -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> OmniDanger
                        }
                    )
            )

            Text(
                text = if (ready) readyText else missingText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HardwareLine(
    label: String,
    available: Boolean
) {
    StatusLine(
        label = label,
        ready = available,
        readyText = "OK",
        missingText = stringResource(R.string.ux_not_present)
    )
}
