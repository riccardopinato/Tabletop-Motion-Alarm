// TARGET: app/src/main/java/com/riccardopinato/tabletopalarm/service/AlarmOutputController.kt
package com.riccardopinato.tabletopalarm.service

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.VibrationAttributes
import androidx.core.content.ContextCompat
import com.riccardopinato.tabletopalarm.hardware.AlarmOutputs
import com.riccardopinato.tabletopalarm.hardware.HardwareDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

internal class AlarmOutputController(
    private val context: Context,
    private val diagnostics: HardwareDiagnostics,
    private val scope: CoroutineScope,
    private val onFlashLost: () -> Unit
) {
    private var watchedFlashId: String? = null
    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == watchedFlashId) onFlashLost()
        }
    }

    fun watchFlash(): Boolean {
        val id = diagnostics.findFlashCameraId() ?: return false
        watchedFlashId = id
        return runCatching {
            cameraManager.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
            true
        }.getOrDefault(false)
    }

    fun unwatchFlash() {
        if (watchedFlashId == null) return
        watchedFlashId = null
        runCatching { cameraManager.unregisterTorchCallback(torchCallback) }
    }

    private val cameraManager
        get() = requireNotNull(context.getSystemService(CameraManager::class.java))
    private val audioManager
        get() = requireNotNull(context.getSystemService(AudioManager::class.java))

    private var flashJob: Job? = null
    private var audioTrack: AudioTrack? = null
    private var audioFocusRequest:
        AudioFocusRequest? = null

    fun start(outputs: AlarmOutputs): AlarmOutputs {
        stop()
        val accepted = outputs.attempt(::startSiren, ::startVibration, ::startFlash)
        if (!accepted.sound) stopSiren()
        return accepted
    }

    fun stop() {
        stopFlash()
        runCatching { diagnostics.getVibrator()?.cancel() }
        stopSiren()
    }

    private fun startSiren(): Boolean {
        return runCatching {
            val attributes =
                AudioAttributes.Builder()
                    .setUsage(
                        AudioAttributes.USAGE_ALARM
                    )
                    .setContentType(
                        AudioAttributes
                            .CONTENT_TYPE_SONIFICATION
                    )
                    .build()

            val focusRequest =
                AudioFocusRequest.Builder(
                    AudioManager
                        .AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
                )
                    .setAudioAttributes(attributes)
                    .build()

            audioFocusRequest = focusRequest
            check(audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

            val samples =
                createSirenSamples()

            val track =
                AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(
                                SAMPLE_RATE
                            )
                            .setEncoding(
                                AudioFormat
                                    .ENCODING_PCM_16BIT
                            )
                            .setChannelMask(
                                AudioFormat
                                    .CHANNEL_OUT_MONO
                            )
                            .build()
                    )
                    .setTransferMode(
                        AudioTrack.MODE_STATIC
                    )
                    .setBufferSizeInBytes(
                        samples.size * 2
                    )
                    .build()

            audioTrack = track
            check(track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING) == samples.size)
            check(track.setLoopPoints(0, samples.size, -1) == AudioTrack.SUCCESS)
            check(track.setVolume(1.0f) == AudioTrack.SUCCESS)
            track.play()
            track.playState == AudioTrack.PLAYSTATE_PLAYING
        }.getOrDefault(false)
    }

    private fun stopSiren() {
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.release() }
        audioTrack = null

        audioFocusRequest?.let {
            runCatching {
                audioManager
                    .abandonAudioFocusRequest(it)
            }
        }

        audioFocusRequest = null
    }

    private fun createSirenSamples():
        ShortArray {

        val totalSamples = SAMPLE_RATE

        return ShortArray(totalSamples) {
            index ->

            val segment =
                index / (SAMPLE_RATE / 4)

            val frequency =
                if (segment % 2 == 0) {
                    880.0
                } else {
                    660.0
                }

            val time =
                index.toDouble() /
                    SAMPLE_RATE.toDouble()

            val sample =
                sin(
                    2.0 *
                        PI *
                        frequency *
                        time
                )

            (
                sample *
                    Short.MAX_VALUE *
                    0.62
                )
                .toInt()
                .toShort()
        }
    }

    private fun startVibration(): Boolean {
        val vibrator = diagnostics.getVibrator() ?: return false
        if (!vibrator.hasVibrator()) return false
        val timings = longArrayOf(0,650,180,650,180)
        val amplitudes = intArrayOf(0,255,0,255,0)
        val effect = if (vibrator.hasAmplitudeControl()) VibrationEffect.createWaveform(timings, amplitudes, 0) else VibrationEffect.createWaveform(timings, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build())
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        }
        return true
    }

    private fun startFlash(): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        val id = watchedFlashId ?: return false
        cameraManager.setTorchMode(id, true)
        flashJob = scope.launch {
            try {
                while (isActive) {
                    delay(220)
                    cameraManager.setTorchMode(id, false)
                    delay(180)
                    cameraManager.setTorchMode(id, true)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                onFlashLost()
            } finally {
                runCatching { cameraManager.setTorchMode(id, false) }
            }
        }
        return true
    }

    fun stopLost(previous: AlarmOutputs, next: AlarmOutputs) {
        if (previous.flash && !next.flash) {
            stopFlash()
            unwatchFlash()
        }
        if (previous.sound && !next.sound) stopSiren()
        if (previous.vibration && !next.vibration) {
            runCatching { diagnostics.getVibrator()?.cancel() }
        }
    }

    private fun stopFlash() {
        flashJob?.cancel()
        flashJob = null
    }

    private companion object {
        const val SAMPLE_RATE = 44_100
    }
}
