package com.venturadria.setlist.audio

import com.venturadria.setlist.data.ClickSound
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** Comprueba que cada sonido es limpio (sin saturar, sin "pop" al empezar/acabar) y lo exporta a WAV para escucharlo. */
class SoundBankTest {
    private val sr = 48000

    @Test fun sonidosLimpios() {
        val bank = SoundBank(sr)
        for (s in ClickSound.entries) {
            val set = bank.get(s)
            for ((name, a) in listOf("acento" to set.accent, "tiempo" to set.beat, "sub" to set.sub)) {
                val peak = a.maxOf { abs(it) }
                assertTrue("$s/$name sin NaN", a.none { it.isNaN() })
                assertTrue("$s/$name no satura ($peak)", peak <= 0.96f)
                assertTrue("$s/$name suena ($peak)", peak >= 0.3f)
                assertTrue("$s/$name empieza sin pop (${a[0]})", abs(a[0]) < 0.05f)
                assertTrue("$s/$name acaba en silencio (${a.last()})", abs(a.last()) < 0.01f)
                assertTrue("$s/$name corto (${a.size / sr.toDouble()} s)", a.size < sr * 0.3)
            }
        }
    }

    /** Exporta cada sonido como un compás de 4 a 100 BPM (acento + 3 tiempos, con corcheas suaves). */
    @Test fun exportarWav() {
        val bank = SoundBank(sr)
        val dir = File("build/sounds").apply { mkdirs() }
        for ((idx, s) in ClickSound.entries.withIndex()) {
            val set = bank.get(s)
            val beat = (sr * 0.6).toInt()
            val buf = FloatArray(beat * 8 + sr / 2)
            for (b in 0 until 8) {
                val main = if (b % 4 == 0) set.accent else set.beat
                val g = if (b % 4 == 0) 1f else 0.75f
                for (i in main.indices) buf[b * beat + i] += main[i] * g * 0.9f
                for (i in set.sub.indices) buf[b * beat + beat / 2 + i] += set.sub[i] * 0.45f * 0.9f
            }
            writeWav(File(dir, "%02d-%s.wav".format(idx + 1, s.label.replace(' ', '_').replace("+", "y"))), buf)
        }
        // muestrario: todos seguidos, con un silencio entre ellos
        val gap = FloatArray(sr)
        val all = ClickSound.entries.flatMap { s ->
            val set = bank.get(s)
            val beat = (sr * 0.6).toInt()
            val buf = FloatArray(beat * 8)
            for (b in 0 until 8) {
                val main = if (b % 4 == 0) set.accent else set.beat
                val g = if (b % 4 == 0) 1f else 0.75f
                for (i in main.indices) if (b * beat + i < buf.size) buf[b * beat + i] += main[i] * g * 0.9f
                for (i in set.sub.indices) if (b * beat + beat / 2 + i < buf.size) buf[b * beat + beat / 2 + i] += set.sub[i] * 0.45f * 0.9f
            }
            buf.toList() + gap.toList()
        }
        writeWav(File(dir, "Muestrario-sonidos.wav"), all.toFloatArray())
    }

    private fun writeWav(f: File, data: FloatArray) {
        DataOutputStream(FileOutputStream(f)).use { o ->
            fun i32(v: Int) { o.write(v and 0xff); o.write(v shr 8 and 0xff); o.write(v shr 16 and 0xff); o.write(v shr 24 and 0xff) }
            fun i16(v: Int) { o.write(v and 0xff); o.write(v shr 8 and 0xff) }
            o.writeBytes("RIFF"); i32(36 + data.size * 2); o.writeBytes("WAVE")
            o.writeBytes("fmt "); i32(16); i16(1); i16(1); i32(sr); i32(sr * 2); i16(2); i16(16)
            o.writeBytes("data"); i32(data.size * 2)
            for (v in data) i16((v.coerceIn(-1f, 1f) * 32767).toInt())
        }
    }
}
