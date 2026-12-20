package com.drivecloud.app.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.drivecloud.app.ui.HapticLevel
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The "landed" cue, played when a download or upload reaches its place in the dock.
 * One sound and one vibration, built from the same two beats: a soft note up to a brighter one,
 * and a light tap followed by a firmer one. They start on the same frame, so they read as one.
 */
private const val RATE = 44_100

/** Two notes: E6 for 70 ms, then A6 for 160 ms, each with a quick attack and a soft fade. */
private val chime: ShortArray by lazy {
    val notes = listOf(1318.5 to 0.070, 1760.0 to 0.160)
    val samples = mutableListOf<Short>()
    for ((freq, seconds) in notes) {
        val n = (RATE * seconds).toInt()
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val attack = (i / (RATE * 0.004)).coerceAtMost(1.0)
            val fade = exp(-t * 14.0)
            // A pure note with a soft octave above, like a small bell
            val wave = sin(2 * PI * freq * t) + 0.25 * sin(2 * PI * freq * 2 * t)
            samples.add((wave * attack * fade * 0.42 * Short.MAX_VALUE).toInt().toShort())
        }
    }
    samples.toShortArray()
}

/** Plays the chime and gives the matching tap. Nothing happens if haptics are off. */
fun playLanded(context: Context, level: HapticLevel) {
    playChime()
    if (level != HapticLevel.OFF) vibrate(context)
}

private fun playChime() {
    try {
        val data = chime
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(data.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(data, 0, data.size)
        track.play()
        Handler(Looper.getMainLooper()).postDelayed({ track.release() }, 600)
    } catch (e: Exception) {
        // Sound is optional
    }
}

private fun vibrate(context: Context) {
    try {
        // Light tap, pause, firmer tap: follows the two notes
        val timings = longArrayOf(0, 22, 70, 34)
        val strengths = intArrayOf(0, 110, 0, 255)
        val effect = VibrationEffect.createWaveform(timings, strengths, -1)
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        vibrator?.vibrate(effect)
    } catch (e: Exception) {
        // Vibration is optional
    }
}
