package com.venturadria.setlist.audio

import com.venturadria.setlist.data.ClickSound
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Banco de sonidos de click sintetizados con técnicas de instrumento (resonadores modales,
 * filtros biquad y ruido modelado). Ataque inmediato y colas cortas: cortan bien por in-ears
 * y no se emborronan a tempos altos. Cada sonido tiene 3 variantes: acento, tiempo y subdivisión.
 */
class SoundBank(private val sr: Int) {

    class Set(val accent: FloatArray, val beat: FloatArray, val sub: FloatArray)

    private val cache = HashMap<ClickSound, Set>()

    @Synchronized
    fun get(s: ClickSound): Set = cache.getOrPut(s) { build(s) }

    private fun build(s: ClickSound): Set = when (s) {
        ClickSound.CLASSIC -> Set(beep(1568.0), beep(1046.5), beep(784.0, 0.035))
        ClickSound.CLICK -> Set(digital(4200.0), digital(3000.0), digital(2400.0, 0.6))
        ClickSound.WOOD -> Set(woodblock(1480.0), woodblock(1060.0), woodblock(1060.0, 0.6))
        ClickSound.CLAVE -> Set(clave(2900.0), clave(2450.0), clave(2450.0, 0.6))
        ClickSound.STICK -> Set(sticks(1.25), sticks(1.0), sticks(1.0, 0.55))
        ClickSound.RIM -> Set(rim(1.2), rim(1.0), rim(1.0, 0.55))
        ClickSound.COWBELL -> Set(cowbell(1.12), cowbell(1.0), cowbell(1.0, 0.55, 0.05))
        ClickSound.HIHAT -> Set(hat(0.060, 1.0), hat(0.030, 0.9), hat(0.018, 0.7))
        ClickSound.SHAKER -> Set(shaker(1.0, 0.07), shaker(0.85, 0.05), shaker(0.6, 0.035))
        ClickSound.DRUMS -> Set(kick(), hat(0.030, 0.9), hat(0.018, 0.6))
        ClickSound.PING -> Set(bell(2093.0, 1.0), bell(1568.0, 0.9), bell(1568.0, 0.55, 0.05))
        ClickSound.MECHANICAL -> Set(mechBell(), tock(1.0), tock(0.55))
    }

    // ------------------------------------------------------------------ utilidades

    private fun n(sec: Double) = (sec * sr).toInt().coerceAtLeast(32)
    private fun t(i: Int) = i.toDouble() / sr

    /** Fundido de entrada de ~0,25 ms: sin "pop" y sin perder pegada. */
    private fun atk(i: Int, ms: Double = 0.25) = (i / (sr * ms / 1000.0)).coerceAtMost(1.0)

    private fun normalize(a: DoubleArray, peak: Double): FloatArray {
        var m = 0.0
        for (v in a) if (abs(v) > m) m = abs(v)
        // fundido final de 2 ms: nunca acaba en seco (evita clics al cortar la cola)
        val fade = (sr * 0.002).toInt().coerceAtMost(a.size)
        for (i in 0 until fade) a[a.size - 1 - i] *= i.toDouble() / fade
        return FloatArray(a.size) { if (m > 0) (a[it] / m * peak).toFloat() else 0f }
    }

    /** Resonador modal: seno amortiguado (así vibran madera, metal o una clave). */
    private fun mode(a: DoubleArray, f: Double, amp: Double, tau: Double, phase: Double = 0.0) {
        val w = 2 * PI * f / sr
        for (i in a.indices) a[i] += amp * sin(w * i + phase) * exp(-t(i) / tau)
    }

    private fun noise(len: Int, seed: Int) = Random(seed).let { r -> DoubleArray(len) { r.nextDouble(-1.0, 1.0) } }

    /** Filtro biquad (RBJ). type: 0 paso banda, 1 paso alto, 2 paso bajo. */
    private fun biquad(x: DoubleArray, type: Int, f: Double, q: Double): DoubleArray {
        val w0 = 2 * PI * f / sr
        val c = cos(w0)
        val alpha = sin(w0) / (2 * q)
        val (b0, b1, b2) = when (type) {
            0 -> Triple(alpha, 0.0, -alpha)
            1 -> Triple((1 + c) / 2, -(1 + c), (1 + c) / 2)
            else -> Triple((1 - c) / 2, 1 - c, (1 - c) / 2)
        }
        val a0 = 1 + alpha; val a1 = -2 * c; val a2 = 1 - alpha
        val y = DoubleArray(x.size)
        var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
        for (i in x.indices) {
            val v = (b0 * x[i] + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2) / a0
            x2 = x1; x1 = x[i]; y2 = y1; y1 = v; y[i] = v
        }
        return y
    }

    private fun env(a: DoubleArray, tau: Double, attackMs: Double = 0.25) {
        for (i in a.indices) a[i] *= exp(-t(i) / tau) * atk(i, attackMs)
    }

    private fun mix(dst: DoubleArray, src: DoubleArray, g: Double) {
        for (i in dst.indices) if (i < src.size) dst[i] += src[i] * g
    }

    // ------------------------------------------------------------------ sonidos

    /** Beep de DAW: seno con un pelín de 2º armónico, limpio y definido. */
    private fun beep(f: Double, dur: Double = 0.05): FloatArray {
        val a = DoubleArray(n(dur))
        mode(a, f, 1.0, 0.016)
        mode(a, f * 2, 0.12, 0.008)
        for (i in a.indices) a[i] *= atk(i, 0.6)
        return normalize(a, 0.95)
    }

    /** Click digital ultracorto (el de los metrónomos de estudio): máxima precisión. */
    private fun digital(f: Double, gain: Double = 1.0): FloatArray {
        val a = DoubleArray(n(0.018))
        mode(a, f, 1.0, 0.0022)
        val hp = biquad(noise(a.size, 11), 1, 6000.0, 0.7)
        env(hp, 0.0007, 0.05)
        mix(a, hp, 0.5)
        for (i in a.indices) a[i] *= atk(i, 0.08)
        return normalize(a, 0.95 * gain)
    }

    /** Woodblock modal: tres modos inarmónicos + golpe de baqueta. */
    private fun woodblock(f: Double, gain: Double = 1.0): FloatArray {
        val a = DoubleArray(n(0.07))
        mode(a, f, 1.0, 0.020)
        mode(a, f * 2.05, 0.42, 0.009)
        mode(a, f * 3.31, 0.18, 0.005)
        val strike = biquad(noise(a.size, 3), 0, f * 2.4, 1.2)
        env(strike, 0.0012, 0.05)
        mix(a, strike, 0.6)
        for (i in a.indices) a[i] *= atk(i)
        return normalize(a, 0.95 * gain)
    }

    /** Clave: un modo muy afinado y brillante, golpe seco. */
    private fun clave(f: Double, gain: Double = 1.0): FloatArray {
        val a = DoubleArray(n(0.06))
        mode(a, f, 1.0, 0.018)
        mode(a, f * 4.1, 0.08, 0.003)
        val strike = biquad(noise(a.size, 5), 1, 5000.0, 0.8)
        env(strike, 0.0006, 0.05)
        mix(a, strike, 0.35)
        for (i in a.indices) a[i] *= atk(i, 0.15)
        return normalize(a, 0.95 * gain)
    }

    /** Baquetas chocando: ruido filtrado + resonancias de la madera de la baqueta. */
    private fun sticks(pitch: Double, gain: Double = 1.0): FloatArray {
        val a = DoubleArray(n(0.045))
        val bp = biquad(noise(a.size, 7), 0, 3200.0 * pitch, 2.5)
        env(bp, 0.004, 0.05)
        mix(a, bp, 1.6)
        mode(a, 2350.0 * pitch, 0.55, 0.011)
        mode(a, 3790.0 * pitch, 0.35, 0.007)
        mode(a, 5210.0 * pitch, 0.18, 0.004)
        return normalize(a, 0.95 * gain)
    }

    /** Aro de caja (cross-stick): cuerpo grave + "crack" del aro. */
    private fun rim(pitch: Double, gain: Double = 1.0): FloatArray {
        val a = DoubleArray(n(0.06))
        mode(a, 420.0 * pitch, 0.7, 0.014)
        mode(a, 1350.0 * pitch, 0.6, 0.016)
        mode(a, 2760.0 * pitch, 0.25, 0.006)
        val crack = biquad(noise(a.size, 13), 0, 1900.0 * pitch, 1.6)
        env(crack, 0.006, 0.05)
        mix(a, crack, 1.4)
        for (i in a.indices) a[i] *= atk(i, 0.1)
        return normalize(a, 0.95 * gain)
    }

    /** Cencerro tipo 808: dos osciladores cuadrados por un paso banda. */
    private fun cowbell(pitch: Double, gain: Double = 1.0, dur: Double = 0.11): FloatArray {
        val len = n(dur)
        val f1 = 587.0 * pitch; val f2 = 845.0 * pitch
        val raw = DoubleArray(len) { i ->
            (if (sin(2 * PI * f1 * t(i)) >= 0) 1.0 else -1.0) + (if (sin(2 * PI * f2 * t(i)) >= 0) 1.0 else -1.0)
        }
        val a = biquad(raw, 0, 1300.0 * pitch, 1.4)
        for (i in a.indices) a[i] *= (0.7 * exp(-t(i) / 0.010) + 0.3 * exp(-t(i) / 0.05)) * atk(i)
        return normalize(a, 0.95 * gain)
    }

    /** Hi-hat cerrado metálico: 6 osciladores inarmónicos + ruido, filtrado agudo. */
    private fun hat(dur: Double, gain: Double): FloatArray {
        val len = n(dur * 3)
        val fs = doubleArrayOf(205.3, 304.4, 369.6, 522.7, 540.0, 800.0).map { it * 1.7 }
        val nz = noise(len, 17)
        val raw = DoubleArray(len) { i ->
            var s = 0.0
            for (f in fs) s += if (sin(2 * PI * f * t(i)) >= 0) 1.0 else -1.0
            s / 6 * 0.6 + nz[i] * 0.4
        }
        val a = biquad(biquad(raw, 0, 9500.0, 0.9), 1, 7000.0, 0.7)
        env(a, dur / 2.2, 0.1)
        return normalize(a, 0.95 * gain)
    }

    /** Shaker: ruido agudo con ataque suave (marca el pulso sin agresividad). */
    private fun shaker(gain: Double, dur: Double): FloatArray {
        val len = n(dur * 1.6)
        val a = biquad(biquad(noise(len, 19), 0, 6500.0, 1.1), 1, 4000.0, 0.7)
        for (i in a.indices) {
            val x = t(i)
            val rise = (x / 0.006).coerceAtMost(1.0)
            a[i] *= rise * rise * exp(-x / (dur / 2.5))
        }
        return normalize(a, 0.95 * gain)
    }

    /** Bombo: seno con caída de afinación + click de pegada. */
    private fun kick(): FloatArray {
        val len = n(0.22)
        val a = DoubleArray(len)
        var ph = 0.0
        for (i in 0 until len) {
            val x = t(i)
            val f = 48.0 + 130.0 * exp(-x / 0.03)
            ph += 2 * PI * f / sr
            a[i] = sin(ph) * exp(-x / 0.09)
        }
        val click = biquad(noise(len, 23), 0, 3500.0, 1.0)
        env(click, 0.0015, 0.05)
        mix(a, click, 0.35)
        for (i in a.indices) a[i] *= atk(i, 0.15)
        return normalize(a, 0.95)
    }

    /** Campana (ping): parciales de campana, muy limpia y audible encima de la banda. */
    private fun bell(f: Double, gain: Double, dur: Double = 0.09): FloatArray {
        val a = DoubleArray(n(dur))
        mode(a, f, 1.0, 0.030)
        mode(a, f * 2.76, 0.35, 0.014)
        mode(a, f * 5.40, 0.12, 0.006)
        for (i in a.indices) a[i] *= atk(i, 0.3)
        return normalize(a, 0.95 * gain)
    }

    /** "Tock" de metrónomo mecánico. */
    private fun tock(gain: Double): FloatArray {
        val a = DoubleArray(n(0.04))
        mode(a, 1900.0, 1.0, 0.006)
        mode(a, 3150.0, 0.5, 0.004)
        val strike = biquad(noise(a.size, 29), 0, 2600.0, 1.5)
        env(strike, 0.002, 0.05)
        mix(a, strike, 0.9)
        for (i in a.indices) a[i] *= atk(i, 0.1)
        return normalize(a, 0.95 * gain)
    }

    /** Campanita del metrónomo mecánico (el "1") + su tock. */
    private fun mechBell(): FloatArray {
        val a = DoubleArray(n(0.16))
        mode(a, 2637.0, 1.0, 0.06)
        mode(a, 2637.0 * 2.0, 0.3, 0.03)
        mode(a, 2637.0 * 3.0, 0.12, 0.015)
        val tk = tock(0.6)
        for (i in tk.indices) if (i < a.size) a[i] += tk[i] * 0.8
        for (i in a.indices) a[i] *= atk(i, 0.2)
        return normalize(a, 0.95)
    }
}
