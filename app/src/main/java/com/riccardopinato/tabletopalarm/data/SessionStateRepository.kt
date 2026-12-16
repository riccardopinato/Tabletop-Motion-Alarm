package com.riccardopinato.tabletopalarm.data

import android.content.Context
import android.os.SystemClock
import com.riccardopinato.tabletopalarm.sensor.MotionCalibration
import com.riccardopinato.tabletopalarm.service.AlarmPhase
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.abs

data class PersistedAlarmSession(
    val phase: AlarmPhase,
    val updatedAtWallClock: Long,
    val calibration: MotionCalibration?,
    val outputMask: Int
)

internal object SessionRecoveryPolicy {
    private const val BOOT_MARKER_TOLERANCE_MS = 120_000L

    fun sameBoot(
        savedBootMarker: Long,
        currentBootMarker: Long
    ): Boolean {
        if (savedBootMarker <= 0L || currentBootMarker <= 0L) {
            return false
        }

        return abs(savedBootMarker - currentBootMarker) <=
            BOOT_MARKER_TOLERANCE_MS
    }
}

class SessionStateRepository(
    context: Context
) {
    private val prefs =
        context.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

    // A failed SharedPreferences.commit() may still update its in-memory map.
    // Revoke the prior generation *before* touching disk. Only a completed
    // synchronous write is eligible for sticky recovery. The private marker
    // contains no alarm data and cannot grant outputs independently.
    private val permit = File(context.noBackupFilesDir, "alarm_runtime_session.ready")

    private fun commit(editor: android.content.SharedPreferences.Editor, resumable: Boolean): Boolean {
        return try {
            val revoked = !permit.exists() || permit.delete()
            if (!revoked && resumable) return false
            val generation = if (resumable) UUID.randomUUID().toString() else null
            if (!editor.putString(KEY_GENERATION, generation).commit()) return false
            if (generation != null) permit.writeText(generation)
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun canResume(): Boolean {
        val generation = prefs.getString(KEY_GENERATION, null) ?: return false
        return try {
            permit.isFile && permit.readText() == generation
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun savePhase(
        phase: AlarmPhase,
        outputMask: Int? = null,
        calibration: MotionCalibration? = null
    ): Boolean {
        if (phase == AlarmPhase.DISARMED || phase == AlarmPhase.ERROR) return clear()
        val editor = prefs.edit()
            .putString(KEY_PHASE, phase.name)
            .putLong(KEY_UPDATED_AT, System.currentTimeMillis())
            .putLong(KEY_BOOT_MARKER, currentBootMarker())

        if (phase == AlarmPhase.ARMED && calibration != null) {
            editor.putFloat(KEY_BASELINE_X, calibration.baselineX)
                .putFloat(KEY_BASELINE_Y, calibration.baselineY)
                .putFloat(KEY_BASELINE_Z, calibration.baselineZ)
                .putFloat(KEY_NOISE_FLOOR, calibration.noiseFloor)
                .putBoolean(KEY_HAS_CALIBRATION, true)
        } else if (phase != AlarmPhase.TRIGGERED) {
            removeCalibration(editor)
        }
        outputMask?.let { editor.putInt(KEY_OUTPUT_MASK, it) }
        return commit(editor, resumable = phase != AlarmPhase.OUTPUT_LOST)
    }

    fun restrictOutputs(mask: Int): Boolean =
        commit(prefs.edit().putInt(KEY_OUTPUT_MASK, mask), resumable = true)

    fun read():
        PersistedAlarmSession? {

        val phaseName =
            prefs.getString(
                KEY_PHASE,
                null
            ) ?: return null

        val phase =
            runCatching {
                AlarmPhase.valueOf(
                    phaseName
                )
            }.getOrNull()
                ?: run {
                    clear()
                    return null
                }

        if (
            phase == AlarmPhase.DISARMED ||
            phase == AlarmPhase.ERROR
        ) {
            clear()
            return null
        }

        val savedBootMarker =
            prefs.getLong(
                KEY_BOOT_MARKER,
                0L
            )

        if (
            !SessionRecoveryPolicy.sameBoot(
                savedBootMarker,
                currentBootMarker()
            )
        ) {
            clear()
            return null
        }

        val updatedAt = prefs.getLong(KEY_UPDATED_AT, 0L)
        if (phase == AlarmPhase.OUTPUT_LOST || !canResume()) {
            // A stale locked session cannot re-arm or become an implicit disarm.
            return when (phase) {
                AlarmPhase.ARMED, AlarmPhase.TRIGGERED, AlarmPhase.OUTPUT_LOST ->
                    PersistedAlarmSession(AlarmPhase.OUTPUT_LOST, updatedAt, null, 0)
                else -> null
            }
        }

        val calibration =
            if (
                prefs.getBoolean(
                    KEY_HAS_CALIBRATION,
                    false
                )
            ) {
                MotionCalibration(
                    baselineX =
                        prefs.getFloat(
                            KEY_BASELINE_X,
                            0f
                        ),
                    baselineY =
                        prefs.getFloat(
                            KEY_BASELINE_Y,
                            0f
                        ),
                    baselineZ =
                        prefs.getFloat(
                            KEY_BASELINE_Z,
                            0f
                        ),
                    noiseFloor =
                        prefs.getFloat(
                            KEY_NOISE_FLOOR,
                            0f
                        )
                )
            } else {
                null
            }

        return PersistedAlarmSession(
            phase = phase,
            updatedAtWallClock = updatedAt,
            calibration = calibration,
            // An older session has no record of which outputs were actually
            // authorized. Do not infer consent from current settings or grants.
            outputMask = prefs.getInt(KEY_OUTPUT_MASK, 0)
        )
    }

    fun clear(): Boolean = commit(prefs.edit().clear(), resumable = false)

    private fun currentBootMarker(): Long =
        System.currentTimeMillis() -
            SystemClock.elapsedRealtime()

    private fun removeCalibration(
        editor: android.content.SharedPreferences.Editor
    ) {
        editor
            .remove(KEY_BASELINE_X)
            .remove(KEY_BASELINE_Y)
            .remove(KEY_BASELINE_Z)
            .remove(KEY_NOISE_FLOOR)
            .putBoolean(KEY_HAS_CALIBRATION, false)
    }

    private companion object {
        const val PREFS_NAME =
            "alarm_runtime_session"

        const val KEY_GENERATION = "committed_generation"
        const val KEY_OUTPUT_MASK = "allowed_outputs"

        const val KEY_PHASE =
            "phase"

        const val KEY_UPDATED_AT =
            "updated_at"

        const val KEY_BOOT_MARKER =
            "boot_marker"

        const val KEY_HAS_CALIBRATION =
            "has_calibration"

        const val KEY_BASELINE_X =
            "baseline_x"

        const val KEY_BASELINE_Y =
            "baseline_y"

        const val KEY_BASELINE_Z =
            "baseline_z"

        const val KEY_NOISE_FLOOR =
            "noise_floor"
    }
}
