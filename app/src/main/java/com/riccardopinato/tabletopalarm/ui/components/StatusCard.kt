package com.riccardopinato.tabletopalarm.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.riccardopinato.tabletopalarm.R
import com.riccardopinato.tabletopalarm.hardware.HardwareSnapshot
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import com.riccardopinato.tabletopalarm.service.AlarmRuntimeState
import com.riccardopinato.tabletopalarm.ui.theme.OmniAccent
import com.riccardopinato.tabletopalarm.ui.theme.OmniDanger
import com.riccardopinato.tabletopalarm.ui.theme.OmniHero
import com.riccardopinato.tabletopalarm.ui.theme.OmniHeroMuted
import com.riccardopinato.tabletopalarm.ui.theme.OmniHeroSoft
import com.riccardopinato.tabletopalarm.ui.theme.OmniHeroText
import com.riccardopinato.tabletopalarm.ui.theme.OmniWarning

@Composable
fun AlarmStatusCard(
    runtime: AlarmRuntimeState,
    countdownTotal: Int,
    hardware: HardwareSnapshot
) {
    if (runtime.phase == AlarmPhase.DISARMED) {
        HardwarePanel(hardware, countdownTotal)
    } else {
        ActiveAlarmPanel(
            runtime = runtime,
            countdownTotal = countdownTotal
        )
    }
}

@Composable
private fun HardwarePanel(
    hardware: HardwareSnapshot,
    countdownTotal: Int
) {
    val missingOptional = unavailableOptionalHardware(hardware)
    val missingLabels = missingOptional.map { stringResource(it) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = OmniHero,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.ux_alarm_idle),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = OmniHeroText
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (hardware.hasAccelerometer) OmniAccent else OmniDanger)
                )
                Text(
                    text = stringResource(
                        if (hardware.hasAccelerometer) R.string.ux_accelerometer_ready
                        else R.string.ux_accelerometer_required
                    ),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmniHeroText
                )
            }

            if (missingLabels.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.ux_optional_missing, missingLabels.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmniHeroMuted
                )
            }

            if (hardware.hasAccelerometer) {
                Text(
                    text = stringResource(R.string.ux_arm_explanation, countdownTotal),
                    style = MaterialTheme.typography.bodySmall,
                    color = OmniHeroMuted
                )
            }
        }
    }
}

// Report every missing optional component, without treating it as a missing
// mandatory accelerometer or claiming that alarm output permissions are granted.
internal fun unavailableOptionalHardware(hardware: HardwareSnapshot): List<Int> = buildList {
    if (!hardware.hasGyroscope) add(R.string.ux_gyroscope)
    if (!hardware.hasFlash) add(R.string.ux_flash)
    if (!hardware.hasVibrator) add(R.string.ux_vibration)
}

@Composable
private fun ActiveAlarmPanel(
    runtime: AlarmRuntimeState,
    countdownTotal: Int
) {
    val isTriggered = runtime.phase == AlarmPhase.TRIGGERED
    val accent = when (runtime.phase) {
        AlarmPhase.ARMED -> OmniAccent
        AlarmPhase.ARMING,
        AlarmPhase.CALIBRATING -> OmniWarning
        AlarmPhase.TRIGGERED,
        AlarmPhase.OUTPUT_LOST,
        AlarmPhase.ERROR -> OmniDanger
        AlarmPhase.DISARMED -> OmniAccent
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = if (isTriggered) Color(0xFF38191D) else OmniHero,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accent)
                )

                Text(
                    text = phaseTitle(runtime.phase),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = OmniHeroText
                )
            }

            if (runtime.message.isNotBlank()) {
                Text(
                    text = runtime.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmniHeroMuted
                )
            }

            when (runtime.phase) {
                AlarmPhase.ARMING -> {
                    val progress =
                        if (countdownTotal > 0) {
                            1f - runtime.countdownSeconds.toFloat() / countdownTotal.toFloat()
                        } else {
                            0f
                        }

                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = accent,
                        trackColor = OmniHeroSoft
                    )
                }

                AlarmPhase.CALIBRATING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        color = accent,
                        trackColor = OmniHeroSoft,
                        strokeWidth = 3.dp
                    )
                }

                else -> Unit
            }
        }
    }
}

@Composable
private fun phaseTitle(
    phase: AlarmPhase
): String =
    when (phase) {
        AlarmPhase.DISARMED -> stringResource(R.string.ux_alarm_idle)
        AlarmPhase.ARMING -> stringResource(R.string.ux_phase_arming)
        AlarmPhase.CALIBRATING -> stringResource(R.string.ux_phase_calibrating)
        AlarmPhase.ARMED -> stringResource(R.string.ux_phase_armed)
        AlarmPhase.TRIGGERED -> stringResource(R.string.triggered_motion_detected)
        AlarmPhase.OUTPUT_LOST -> stringResource(R.string.ux_phase_output_lost)
        AlarmPhase.ERROR -> stringResource(R.string.ux_phase_error)
    }
