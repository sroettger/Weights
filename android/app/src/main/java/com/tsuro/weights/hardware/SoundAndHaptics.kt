package com.tsuro.weights.hardware

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tsuro.weights.MainActivity
import com.tsuro.weights.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

class SoundAndHaptics(private val context: Context) {
    companion object {
        const val REST_CHANNEL_ID = "weights_rest_timer"
        private const val REST_NOTIFICATION_ID = 4101
        private const val SAMPLE_RATE = 22050
    }

    private val audioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        createNotificationChannel()
    }

    fun release() {
        audioScope.cancel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                REST_CHANNEL_ID,
                "Workout Rest Timer",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Alerts when ATP-PCr / Heart-Rate recovery rest reaches 0:00"
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    private fun vibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun vibrateOneShot(ms: Long) {
        val vib = vibrator() ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(ms)
            }
        }
    }

    private fun vibrateWaveform(timings: LongArray) {
        val vib = vibrator() ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(timings, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(timings, -1)
            }
        }
    }

    @Volatile private var activeChimeJob: kotlinx.coroutines.Job? = null

    /**
     * Synthesizes crisp sine/harmonic tones directly in memory (zero bundled MP3/WAV bloat),
     * matching `js/audio.js` frequencies (D5->A5 set logged, E5 tick, G5->C6->E6 completion).
     */
    private fun playToneSequence(notes: List<Triple<Double, Int, Int>>) {
        activeChimeJob?.cancel()
        activeChimeJob = audioScope.launch {
            var track: AudioTrack? = null
            try {
                val totalMs = notes.maxOf { it.second + it.third } + 30
                val totalSamples = (SAMPLE_RATE * totalMs) / 1000
                val pcm = ShortArray(totalSamples)

                for ((freqHz, startMs, durMs) in notes) {
                    val startIdx = (SAMPLE_RATE * startMs) / 1000
                    val lenSamples = (SAMPLE_RATE * durMs) / 1000
                    for (i in 0 until lenSamples) {
                        val outIdx = startIdx + i
                        if (outIdx >= totalSamples) break
                        val t = i.toDouble() / SAMPLE_RATE
                        val attack = (i.toDouble() / (SAMPLE_RATE * 0.008)).coerceAtMost(1.0)
                        val release = ((lenSamples - i).toDouble() / (SAMPLE_RATE * 0.025)).coerceAtMost(1.0)
                        val env = attack * release
                        val wave = sin(2.0 * PI * freqHz * t)
                        val mixed = pcm[outIdx].toInt() + (wave * env * 9500.0).toInt()
                        pcm[outIdx] = mixed.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }
                }

                val byteCount = pcm.size * 2
                val built = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setBufferSizeInBytes(byteCount.coerceAtLeast(2048))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track = built
                if (built.state != AudioTrack.STATE_INITIALIZED) return@launch

                built.write(pcm, 0, pcm.size)
                built.play()
                // Allow ~260ms tail margin so Bluetooth A2DP headphones finish rendering short chimes
                delay((totalMs + 260).toLong())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort non-fatal audio chime
            } finally {
                track?.let { t ->
                    runCatching {
                        if (t.playState == AudioTrack.PLAYSTATE_PLAYING) t.stop()
                    }
                    runCatching { t.release() }
                }
            }
        }
    }

    fun playSetLogged(soundEnabled: Boolean) {
        vibrateOneShot(25L)
        if (soundEnabled) {
            playToneSequence(
                listOf(
                    Triple(587.33, 0, 90), // D5
                    Triple(880.00, 60, 120), // A5
                ),
            )
        }
    }

    fun playCountdownTick(soundEnabled: Boolean) {
        if (soundEnabled) {
            playToneSequence(listOf(Triple(659.25, 0, 70))) // E5
        }
    }

    fun playRestComplete(soundEnabled: Boolean, stationTitle: String, showBackgroundAlert: Boolean) {
        vibrateWaveform(longArrayOf(0, 180, 90, 180, 90, 260))
        if (soundEnabled) {
            playToneSequence(
                listOf(
                    Triple(783.99, 0, 110), // G5
                    Triple(1046.50, 95, 115), // C6
                    Triple(1318.51, 190, 180), // E6
                ),
            )
        }
        if (showBackgroundAlert) {
            postRestReadyNotification(stationTitle)
        }
    }

    /**
     * Distinct two-stage chime + double-pulse vibration played when a hang finishes
     * AND the upcoming interval switches grip, hold edge, or hand (e.g. Half-Crimp -> Front-3 Drag).
     */
    fun playGripSwitchAlert(soundEnabled: Boolean) {
        vibrateWaveform(longArrayOf(0, 160, 70, 160, 120, 280, 90, 280))
        if (soundEnabled) {
            playToneSequence(
                listOf(
                    Triple(783.99, 0, 95), // G5 (hang complete)
                    Triple(1046.50, 85, 100), // C6
                    Triple(1318.51, 175, 130), // E6
                    Triple(880.00, 400, 110), // A5 (attention: switch grip!)
                    Triple(1174.66, 520, 160), // D6
                ),
            )
        }
    }

    /** Gentle descending double chime + double pulse when HR drifts above Zone 2 ceiling. */
    fun playZone2TooHigh(soundEnabled: Boolean) {
        vibrateWaveform(longArrayOf(0, 90, 80, 140))
        if (soundEnabled) {
            playToneSequence(
                listOf(
                    Triple(740.0, 0, 110), // F#5
                    Triple(554.37, 130, 160), // C#5 (ease off)
                ),
            )
        }
    }

    /** Gentle ascending double chime + short pulse when HR sits below Zone 2 floor. */
    fun playZone2TooLow(soundEnabled: Boolean) {
        vibrateOneShot(70L)
        if (soundEnabled) {
            playToneSequence(
                listOf(
                    Triple(523.25, 0, 100), // C5
                    Triple(659.25, 115, 130), // E5 (nudge pace up)
                ),
            )
        }
    }

    /** Subtle pleasant single chime when returning cleanly into Zone 2. */
    fun playZone2InZone(soundEnabled: Boolean) {
        vibrateOneShot(30L)
        if (soundEnabled) {
            playToneSequence(listOf(Triple(783.99, 0, 110))) // G5
        }
    }

    fun cancelRestNotification() {
        runCatching { NotificationManagerCompat.from(context).cancel(REST_NOTIFICATION_ID) }
    }

    private fun postRestReadyNotification(stationTitle: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(context, REST_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_weights)
            .setContentTitle("Rest Complete · Ready for Next Set")
            .setContentText(stationTitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(REST_NOTIFICATION_ID, notif) }
    }
}
