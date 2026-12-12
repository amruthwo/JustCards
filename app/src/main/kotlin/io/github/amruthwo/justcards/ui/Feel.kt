// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.justcards.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import io.github.amruthwo.justcards.R
import io.github.amruthwo.justcards.Settings
import kotlin.math.sqrt

/** Sound effects and vibration, each switchable in settings. Sounds are made by tools/make-sounds.py. */
object Feel {
    enum class Sound(val res: Int) { CARD(R.raw.card), SHUFFLE(R.raw.shuffle), TURN(R.raw.turn), WIN(R.raw.win), NOPE(R.raw.nope) }
    enum class Buzz { TICK, TURN, NOPE }

    private var pool: SoundPool? = null
    private val ids = HashMap<Sound, Int>()
    private var vibrator: Vibrator? = null
    private var lastCard = 0L

    fun init(c: Context) {
        val p = SoundPool.Builder().setMaxStreams(4)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        for (s in Sound.entries) ids[s] = p.load(c, s.res, 1)
        pool = p
        vibrator = c.getSystemService(VibratorManager::class.java)?.defaultVibrator
    }

    fun play(s: Sound, volume: Float = 0.8f) {
        if (!Settings.sound.value) return
        // Many cards at once (a deal) sound like a few, not a buzz.
        if (s == Sound.CARD) { val now = SystemClock.elapsedRealtime(); if (now - lastCard < 45) return; lastCard = now }
        pool?.play(ids[s] ?: return, volume, volume, 1, 0, 1f)
    }

    fun buzz(b: Buzz) {
        if (!Settings.haptics.value) return
        val v = vibrator ?: return
        val effect = when (b) {
            Buzz.TICK -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            Buzz.TURN -> VibrationEffect.createWaveform(longArrayOf(0, 40, 80, 60), -1)
            Buzz.NOPE -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
        }
        runCatching { v.vibrate(effect) }
    }

    /** Calls [onShake] when the phone is given a good shake (not a bump), at most once a second. */
    class ShakeDetector(c: Context, private val onShake: () -> Unit) : SensorEventListener {
        private val sm = c.getSystemService(SensorManager::class.java)
        private var hits = 0
        private var firstHit = 0L
        private var lastShake = 0L
        fun start() { sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
        fun stop() { sm?.unregisterListener(this) }
        override fun onSensorChanged(e: SensorEvent) {
            val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
            val now = SystemClock.elapsedRealtime()
            if (g < 14f) return
            if (now - firstHit > 600) { firstHit = now; hits = 0 }
            if (++hits >= 3 && now - lastShake > 1000) { lastShake = now; hits = 0; onShake() }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }
}
