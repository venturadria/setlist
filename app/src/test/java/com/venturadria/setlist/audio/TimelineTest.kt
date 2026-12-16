package com.venturadria.setlist.audio

import com.venturadria.setlist.data.ClickSound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Pruebas del cálculo del tempo: que nunca derive, que la cuenta y los acentos sean correctos y que los cambios en vivo caigan en su sitio. */
class TimelineTest {
    private val sr = 48000
    private val lead = 5760L   // 120 ms

    private fun prog(bpm: Double, beats: Int = 4, sub: Int = 1, count: Int = 0, accents: List<Int>? = null) = Program(
        bpm, beats, sub, accents ?: List(beats) { if (it == 0) 2 else 1 }, count, ClickSound.WOOD, 1f, 1f, 1f,
    )

    @Test fun sinDerivaEnTresHoras() {
        val tl = Timeline(sr, prog(120.0), lead)
        var last: Tick? = null
        repeat(21600) { last = tl.next() }   // 3 h a 120 BPM
        // el tiempo 21600 (índice 21599) cae EXACTAMENTE en su muestra
        assertEquals(lead + 21599L * 24000L, last!!.frame)
    }

    @Test fun tempoNoEnteroSinErrorAcumulado() {
        val bpm = 133.7
        val tl = Timeline(sr, prog(bpm, sub = 3), lead)
        val fpt = sr * 60.0 / (bpm * 3)
        var prev = -1L
        for (n in 0 until 1_000_000) {
            val t = tl.next()
            assertTrue("monótono", t.frame > prev)
            prev = t.frame
            assertTrue("error < 1 muestra en el tick $n", abs(t.frame - (lead + n * fpt)) <= 0.5 + 1e-6)
        }
    }

    @Test fun acentosYSubdivisiones() {
        val tl = Timeline(sr, prog(100.0, beats = 3, sub = 2, accents = listOf(2, 1, 0)), lead)
        val levels = List(12) { tl.next().level }
        // 1: acento+sub · 2: tiempo+sub · 3: silencio (y su subdivisión también)
        assertEquals(listOf(3, 1, 2, 1, 0, 0, 3, 1, 2, 1, 0, 0), levels)
    }

    @Test fun cuentaDeEntrada() {
        val tl = Timeline(sr, prog(120.0, sub = 2, count = 1, accents = listOf(1, 1, 1, 1)), lead)
        val levels = List(12) { tl.next().level }
        // cuenta: solo tiempos (sin subdivisiones), 1 acentuado; luego la canción con sus acentos (sin acento en el 1)
        assertEquals(listOf(3, 0, 2, 0, 2, 0, 2, 0, 2, 1, 2, 1), levels)
        val p = tl.positionAt(lead + 100)!!
        assertTrue(p.countIn)
        assertEquals(1, p.countInBarsLeft)
    }

    @Test fun cambioDeTempoEnVivoSinSaltos() {
        val tl = Timeline(sr, prog(120.0), lead)            // 24000 muestras por tiempo
        val a = List(6) { tl.next() }                      // tiempos 1,2,3,4 | 1,2
        tl.pending = prog(150.0)                           // 19200 muestras por tiempo
        val b = List(6) { tl.next() }
        // el primer tiempo nuevo cae justo donde tocaba el siguiente del tempo viejo
        assertEquals(a.last().frame + 24000, b[0].frame)
        // y a partir de ahí, el nuevo intervalo exacto
        for (i in 1 until b.size) assertEquals(19200L, b[i].frame - b[i - 1].frame)
        // el compás continúa: venía del tiempo 2 → sigue 3, 4, y el 1 vuelve a ser acento
        assertEquals(listOf(2, 2, 3, 2, 2, 2), b.map { it.level })
    }

    @Test fun cambioEnVivoEsperaAlTiempo() {
        val tl = Timeline(sr, prog(120.0, sub = 4), lead)
        repeat(2) { tl.next() }                            // a mitad del tiempo 1
        tl.pending = prog(90.0, sub = 4)
        val c = List(3) { tl.next() }                      // subdivisiones 3 y 4 del tempo viejo, luego cambia
        assertEquals(6000L, c[1].frame - c[0].frame)       // sigue a 120 hasta acabar el tiempo
        assertEquals(6000L, c[2].frame - c[1].frame)
        val d = tl.next()
        assertEquals(8000L, d.frame - c[2].frame)          // ya a 90 (8000 por semicorchea)
    }

    @Test fun cambioDeCompasEmpiezaEnUno() {
        val tl = Timeline(sr, prog(120.0), lead)
        repeat(2) { tl.next() }
        tl.pending = prog(120.0, beats = 3)
        val l = List(4) { tl.next().level }
        assertEquals(listOf(3, 2, 2, 3), l)
    }

    @Test fun indicadorVisual() {
        val tl = Timeline(sr, prog(120.0), lead)
        assertNull("durante el silencio inicial no se ilumina nada", tl.positionAt(lead - 1))
        val p = tl.positionAt(lead + 24000 * 5 + 12000)!!  // mitad del tiempo 2 del compás 2
        assertEquals(1, p.beat)
        assertEquals(1, p.bar)
        assertEquals(0.5f, p.beatPhase, 0.001f)
    }
}
