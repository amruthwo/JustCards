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

/** Sound effects and vibration, each switchable in settings. */
object Feel {
    /** Real card and chip recordings (Kenney's Casino Audio, CC0). A sound with several takes picks one at random. */
    enum class Sound(vararg val res: Int) {
        CARD(R.raw.card_place_1, R.raw.card_place_2, R.raw.card_place_3, R.raw.card_place_4),
        DRAW(R.raw.card_slide_1, R.raw.card_slide_2, R.raw.card_slide_3),
        SHUFFLE(R.raw.card_shuffle),
        TURN(R.raw.card_fan_1),
        WIN(R.raw.card_fan_2),
        CHIPS(R.raw.chips_stack_1),
        BET(R.raw.chip_lay_1),
        NOPE(R.raw.card_shove_1),
    }
    enum class Buzz { TICK, TURN, NOPE }

    private var pool: SoundPool? = null
    private val ids = HashMap<Sound, List<Int>>()
    private var vibrator: Vibrator? = null
    private var lastCard = 0L

    fun init(c: Context) {
        val p = SoundPool.Builder().setMaxStreams(4)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        for (s in Sound.entries) ids[s] = s.res.map { p.load(c, it, 1) }
        pool = p
        vibrator = c.getSystemService(VibratorManager::class.java)?.defaultVibrator
    }

    fun play(s: Sound, volume: Float = 0.8f) {
        if (!Settings.sound.value) return
        // Many cards at once (a deal) sound like a few, not a buzz.
        if (s == Sound.CARD || s == Sound.DRAW) { val now = SystemClock.elapsedRealtime(); if (now - lastCard < 45) return; lastCard = now }
        val take = ids[s]?.randomOrNull() ?: return
        pool?.play(take, volume, volume, 1, 0, 1f)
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
