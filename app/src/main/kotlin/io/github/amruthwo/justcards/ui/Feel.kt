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
    /**
     * Real card and chip recordings (Kenney's Casino Audio, CC0), trimmed to start on the sound and leveled.
     * Every single-card sound is one hit; a sound with several takes picks one at random.
     */
    enum class Sound(vararg val res: Int) {
        CARD(R.raw.card_place_1, R.raw.card_place_2, R.raw.card_place_4),
        DRAW(R.raw.card_slide_1, R.raw.card_slide_2, R.raw.card_slide_3, R.raw.card_slide_4),
        RIFFLE(R.raw.card_riffle),
        SHUFFLE(R.raw.card_shuffle),
        TURN(R.raw.turn_click),
        /** Our own synthesized ding-dong (tools/make-doorbell.py): the turn alert if chosen, and every nudge. */
        DOORBELL(R.raw.turn_doorbell),
        WIN(R.raw.card_fan),
        CHIPS(R.raw.chips_win),
        BET(R.raw.chip_lay),
        NOPE(R.raw.card_shove),
        /** Kenney's Music Jingles (CC0): a rising steel-drum run for a win, a falling sax for a loss. */
        JINGLE(R.raw.win_jingle),
        WOMP(R.raw.lose_womp),
    }

    /** One sound to play [delay] ms from now. */
    data class Cue(val sound: Sound, val delay: Long = 0, val volume: Float = 0.8f)

    /**
     * The sounds for what just happened, matched to how many cards moved: one card is one hit, two are two,
     * a run or a whole pile is a riffle, and a deal is one slide per card in time with the dealing animation.
     *
     * Who hears it: tidying your own hand (sort, reorder, moving cards within it) is heard only by you. Other
     * table moves are heard by everyone, a little quieter when someone else made them. Deals and shuffles are
     * heard by everyone at full volume. [me] is null on a shared table screen, which hears everything public.
     * Mirrors cuesFor in web/src/sound.ts.
     */
    fun cuesFor(type: String?, count: Int, stagger: Long, by: String? = null, from: String? = null, to: String? = null, me: String? = null): List<Cue> {
        val mine = by == null || by == me
        val ownHand = by != null && from == "hand:$by" && (to == null || to == from)
        if ((type == "sort" || type == "reorder" || ownHand) && !mine) return emptyList()
        val v = if (mine || me == null) 1f else 0.6f
        return baseCues(type, count, stagger).map { if (type == "deal" || type == "shuffle") it else it.copy(volume = it.volume * v) }
    }

    private fun baseCues(type: String?, count: Int, stagger: Long): List<Cue> = when (type) {
        "deal" -> List(minOf(count, 12)) { Cue(Sound.DRAW, it * stagger, 0.6f) }
        "draw" -> List(minOf(count.coerceAtLeast(1), 6)) { Cue(Sound.DRAW, it * 80L) }
        "move", "flip" -> when {
            count <= 1 -> listOf(Cue(Sound.CARD))
            count == 2 -> listOf(Cue(Sound.CARD), Cue(Sound.CARD, 90))
            else -> listOf(Cue(Sound.RIFFLE))
        }
        "gather", "sort", "turnover" -> listOf(Cue(Sound.RIFFLE, volume = 0.7f))
        "reorder" -> listOf(Cue(Sound.CARD, volume = 0.5f))
        "shuffle" -> listOf(Cue(Sound.SHUFFLE))
        "bet" -> listOf(Cue(Sound.BET))
        else -> emptyList()
    }

    enum class Buzz { TICK, TURN, NOPE }

    private var pool: SoundPool? = null
    private val ids = HashMap<Sound, List<Int>>()
    private var vibrator: Vibrator? = null
    private var lastCard = 0L

    fun init(c: Context) {
        val p = SoundPool.Builder().setMaxStreams(8)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
        for (s in Sound.entries) ids[s] = s.res.map { p.load(c, it, 1) }
        pool = p
        // VibratorManager is Android 12 and up; Android 10 and 11 (the SM-P200) have only the old service.
        vibrator = if (android.os.Build.VERSION.SDK_INT >= 31) c.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") c.getSystemService(Vibrator::class.java)
    }

    fun play(s: Sound, volume: Float = 0.8f) {
        if (!Settings.sound.value) return
        // Never two card hits closer than 40 ms: they would blur into one buzz.
        if (s == Sound.CARD || s == Sound.DRAW) { val now = SystemClock.elapsedRealtime(); if (now - lastCard < 40) return; lastCard = now }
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
