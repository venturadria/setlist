package com.venturadria.setlist.audio

import com.venturadria.setlist.data.ClickSound
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Sonidos de click sintetizados (no hay ficheros de audio): ataque inmediato y caída rápida,
 * para que corten bien por in-ears y no se emborronen a tempos altos.
 * Cada sonido tiene 3 variantes: acento (tiempo 1), tiempo normal y subdivisión.
 */
class SoundBank(private val sr: Int) {

    class Set(val accent: FloatArray, val beat: FloatArray, val sub: FloatArray)

    private val cache = HashMap<ClickSound, Set>()

    fun get(s: ClickSound): Set = cache.getOrPut(s) { build(s) }

    private fun build(s: ClickSound): Set = when (s) {
        ClickSound.CLASSIC -> Set(
            tone(1760.0, 0.035, 0.010),
            tone(1175.0, 0.035, 0.010),
            tone(880.0, 0.025, 0.007),
        )
        ClickSound.WOOD -> Set(
            wood(1900.0, 0.045),
            wood(1350.0, 0.045),
            wood(1100.0, 0.030),
        )
        ClickSound.STICK -> Set(
            stick(3600.0, 1.0f),
            stick(2600.0, 0.9f),
            stick(2200.0, 0.7f),
        )
        ClickSound.COWBELL -> Set(
            cowbell(1.15),
            cowbell(1.0),
            cowbell(0.85, 0.04),
        )
        ClickSound.HIHAT -> Set(
            hat(0.07, 1.0f),
            hat(0.045, 0.85f),
            hat(0.03, 0.7f),
        )
    }

    private fun len(sec: Double) = (sec * sr).toInt().coerceAtLeast(16)

    /** Pequeño fundido de entrada (≈0,3 ms) para evitar el "pop" sin perder pegada. */
    private fun attack(i: Int): Double = (i / (sr * 0.0003)).coerceAtMost(1.0)

    private fun normalize(a: FloatArray, peak: Float = 0.95f): FloatArray {
        var m = 0f
        for (v in a) if (kotlin.math.abs(v) > m) m = kotlin.math.abs(v)
        if (m > 0f) for (i in a.indices) a[i] = a[i] / m * peak
        return a
    }

    private fun tone(freq: Double, dur: Double, tau: Double): FloatArray {
        val n = len(dur)
        return normalize(FloatArray(n) { i ->
            val t = i.toDouble() / sr
            (sin(2 * PI * freq * t) * exp(-t / tau) * attack(i)).toFloat()
        })
    }

    private fun wood(freq: Double, dur: Double): FloatArray {
        val n = len(dur)
        return normalize(FloatArray(n) { i ->
            val t = i.toDouble() / sr
            val body = sin(2 * PI * freq * t) * exp(-t / 0.012)
            val ring = 0.45 * sin(2 * PI * freq * 2.76 * t) * exp(-t / 0.005)
            val knock = 0.3 * sin(2 * PI * freq * 0.5 * t) * exp(-t / 0.008)
            ((body + ring + knock) * attack(i)).toFloat()
        })
    }

    private fun stick(freq: Double, gain: Float): FloatArray {
        val n = len(0.020)
        val rnd = Random(7)
        var lp = 0.0
        val a = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            val noise = rnd.nextDouble(-1.0, 1.0)
            lp += 0.5 * (noise - lp)
            val hp = noise - lp
            (((0.6 * hp * exp(-t / 0.0025)) + sin(2 * PI * freq * t) * exp(-t / 0.004)) * attack(i)).toFloat()
        }
        return normalize(a, 0.95f * gain)
    }

    private fun cowbell(pitch: Double, dur: Double = 0.08): FloatArray {
        val n = len(dur)
        val f1 = 587.0 * pitch
        val f2 = 845.0 * pitch
        return normalize(FloatArray(n) { i ->
            val t = i.toDouble() / sr
            val sq1 = if (sin(2 * PI * f1 * t) >= 0) 1.0 else -1.0
            val sq2 = if (sin(2 * PI * f2 * t) >= 0) 1.0 else -1.0
            val env = 0.7 * exp(-t / 0.009) + 0.3 * exp(-t / 0.045)
            ((sq1 + sq2) * 0.5 * env * attack(i)).toFloat()
        })
    }

    private fun hat(dur: Double, gain: Float): FloatArray {
        val n = len(dur)
        val rnd = Random(3)
        var prev = 0.0
        val a = FloatArray(n) { i ->
            val t = i.toDouble() / sr
            val noise = rnd.nextDouble(-1.0, 1.0)
            val hp = noise - prev   // paso alto sencillo → brillo
            prev = noise
            (hp * exp(-t / (dur / 4)) * attack(i)).toFloat()
        }
        return normalize(a, 0.95f * gain)
    }
}
