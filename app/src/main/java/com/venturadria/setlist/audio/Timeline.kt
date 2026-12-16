package com.venturadria.setlist.audio

import com.venturadria.setlist.data.Accent
import com.venturadria.setlist.data.ClickSound
import kotlin.math.roundToLong

/** Lo que hay que tocar: se calcula a partir de la canción + ajustes. */
data class Program(
    val bpm: Double,
    val beats: Int,
    val subdivision: Int,
    val accents: List<Int>,
    val countInBars: Int,
    val sound: ClickSound,
    val accentGain: Float,
    val beatGain: Float,
    val subGain: Float,
)

/** Posición que se está oyendo AHORA (compensada con la latencia de salida). */
data class Position(
    val countIn: Boolean,
    val countInBarsLeft: Int,
    val bar: Int,          // compás (0 = primer compás tras la cuenta)
    val beat: Int,         // tiempo dentro del compás
    val sub: Int,          // subdivisión dentro del tiempo
    val beatPhase: Float,  // 0..1 dentro del tiempo actual
    val beats: Int,        // tiempos por compás del tramo que suena
)

/**
 * Tramo de la línea de tiempo con un programa fijo. Un cambio de tempo/compás en vivo
 * abre un tramo nuevo que empieza EXACTAMENTE en la muestra de un tiempo, así que no hay saltos.
 */
class Segment(
    val origin: Long,          // frame donde empieza el tramo
    val p: Program,
    sampleRate: Int,
    val countInTicks: Long,    // ticks de cuenta de entrada al empezar el tramo
    val countBeatStart: Int,   // tiempo del compás en el que empieza la cuenta
    val mainBeatStart: Int,    // tiempo del compás en el que empieza la parte principal
    val barBase: Int,          // compás en el que empieza la parte principal
) {
    /** Muestras por tick. El tick n cae en origin + round(n · fpt): sin acumulación de error. */
    val fpt = sampleRate * 60.0 / (p.bpm * p.subdivision)
    fun frameOf(tick: Long) = origin + (tick * fpt).roundToLong()

    class Info(val inCount: Boolean, val beat: Int, val sub: Int, val bar: Int, val countBarsLeft: Int)

    fun info(tick: Long): Info {
        val sub = p.subdivision
        return if (tick < countInTicks) {
            val beatsDone = tick / sub
            val beatsLeft = (countInTicks - tick + sub - 1) / sub
            Info(true, ((countBeatStart + beatsDone) % p.beats).toInt(), (tick % sub).toInt(), 0,
                ((beatsLeft + p.beats - 1) / p.beats).toInt())
        } else {
            val t2 = tick - countInTicks
            val beatAbs = mainBeatStart + t2 / sub
            Info(false, (beatAbs % p.beats).toInt(), (t2 % sub).toInt(), barBase + (beatAbs / p.beats).toInt(), 0)
        }
    }
}

/** Qué suena en un tick. level: 0 nada, 1 subdivisión, 2 tiempo, 3 acento. */
class Tick(val frame: Long, val level: Int, val p: Program)

/**
 * Línea de tiempo del click (pura, sin Android → se prueba en el PC).
 * El hilo de audio pregunta "¿cuándo es el siguiente tick?" y lo consume.
 */
class Timeline(sampleRate: Int, first: Program, leadInFrames: Long) {
    private val sr = sampleRate
    private var seg = Segment(leadInFrames, first, sr, first.countInBars.toLong() * first.beats * first.subdivision, 0, 0, 0)
    private var tick = 0L

    /** Cambio en vivo pendiente (lo pone la UI, lo aplica el hilo de audio en el siguiente tiempo). */
    @Volatile var pending: Program? = null

    /** Los dos últimos tramos, para que el indicador visual sepa qué está sonando. */
    @Volatile var segments: List<Segment> = listOf(seg)
        private set

    fun nextFrame(): Long = seg.frameOf(tick)

    fun next(): Tick {
        var info = seg.info(tick)
        val np = pending
        // los cambios entran justo en un tiempo (nunca a mitad de subdivisión)
        if (np != null && info.sub == 0) {
            pending = null
            val p = seg.p
            val sameMeter = np.beats == p.beats
            val countLeftBeats = if (info.inCount) (seg.countInTicks - tick) / p.subdivision else 0L
            val ns = Segment(
                origin = seg.frameOf(tick),
                p = np,
                sampleRate = sr,
                countInTicks = countLeftBeats * np.subdivision,
                countBeatStart = if (sameMeter) info.beat else 0,
                mainBeatStart = if (info.inCount) 0 else if (sameMeter) info.beat else 0,
                barBase = if (info.inCount) 0 else if (sameMeter) info.bar else info.bar + 1,
            )
            segments = listOf(seg, ns)
            seg = ns
            tick = 0
            info = seg.info(0)
        }
        val p = seg.p
        val frame = seg.frameOf(tick)
        val level = if (info.inCount) {
            if (info.sub != 0) 0 else if (info.beat == 0) 3 else 2
        } else {
            val a = p.accents.getOrElse(info.beat) { Accent.NORMAL }
            when {
                a == Accent.MUTE -> 0
                info.sub != 0 -> 1
                a == Accent.STRONG -> 3
                else -> 2
            }
        }
        tick++
        return Tick(frame, level, p)
    }

    /** Posición en un frame dado (para el indicador visual). */
    fun positionAt(f: Long): Position? {
        val segs = segments
        val s = segs.lastOrNull { it.origin <= f } ?: return null   // aún en el silencio inicial
        val tickD = (f - s.origin) / s.fpt
        val t = kotlin.math.floor(tickD).toLong()
        val info = s.info(t)
        val beatStart = t - info.sub
        val phase = ((tickD - beatStart) / s.p.subdivision).toFloat().coerceIn(0f, 1f)
        return Position(info.inCount, info.countBarsLeft, info.bar, info.beat, info.sub, phase, s.p.beats)
    }
}
