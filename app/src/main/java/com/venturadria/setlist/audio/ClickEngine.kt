package com.venturadria.setlist.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import android.os.SystemClock
import com.venturadria.setlist.data.Accent
import com.venturadria.setlist.data.ClickSound
import kotlin.math.floor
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
)

/**
 * Motor de click:
 *  - AudioTrack en streaming (PCM float, mono).
 *  - Un único hilo de audio con prioridad URGENT_AUDIO que rellena el buffer.
 *  - Los clicks se colocan contando muestras: el tick n cae exactamente en round(n · muestrasPorTick).
 *    No hay temporizadores, así que no hay deriva acumulada aunque toques 3 horas.
 */
class ClickEngine(private val sampleRate: Int) {

    private val bank = SoundBank(sampleRate)

    @Volatile private var track: AudioTrack? = null
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var program: Program? = null
    @Volatile var masterVolume: Float = 0.9f

    val isRunning get() = running

    fun start(p: Program) {
        stop()
        program = p
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        // buffer holgado = cero cortes; la latencia no importa porque el click empieza en la muestra 0
        // y el indicador visual se sincroniza con getTimestamp().
        val bufBytes = (minBuf * 4).coerceAtLeast(sampleRate / 10 * 4)
        val t = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(bufBytes)
            .build()
        track = t
        running = true
        val th = Thread({ loop(t, p) }, "click-engine")
        thread = th
        th.start()
    }

    fun stop() {
        running = false
        val t = track
        track = null
        thread?.let { th ->
            runCatching { t?.pause(); t?.flush() }
            th.join(500)
        }
        thread = null
        runCatching { t?.stop() }
        runCatching { t?.release() }
    }

    private class Voice(val data: FloatArray, var pos: Int, val gain: Float)

    private fun loop(t: AudioTrack, p: Program) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = 256
        val buf = FloatArray(chunk)
        val sounds = bank.get(p.sound)
        val framesPerTick = sampleRate * 60.0 / (p.bpm * p.subdivision)
        val ticksPerBar = p.beats * p.subdivision
        val countInTicks = p.countInBars.toLong() * ticksPerBar
        val voices = ArrayList<Voice>(8)
        var tick = 0L
        var written = 0L
        var nextTickFrame = 0L
        try {
            t.play()
            while (running) {
                java.util.Arrays.fill(buf, 0f)
                val end = written + chunk
                // programar todos los ticks que caen dentro de este bloque
                while (nextTickFrame < end) {
                    val offset = (nextTickFrame - written).toInt()
                    val inCount = tick < countInTicks
                    val t2 = if (inCount) tick else tick - countInTicks
                    val subIdx = (t2 % p.subdivision).toInt()
                    val beatIdx = ((t2 / p.subdivision) % p.beats).toInt()
                    if (inCount) {
                        if (subIdx == 0) {
                            if (beatIdx == 0) voices += Voice(sounds.accent, -offset, p.accentGain)
                            else voices += Voice(sounds.beat, -offset, p.beatGain)
                        }
                    } else {
                        val level = p.accents.getOrElse(beatIdx) { Accent.NORMAL }
                        if (subIdx == 0) {
                            when (level) {
                                Accent.STRONG -> voices += Voice(sounds.accent, -offset, p.accentGain)
                                Accent.NORMAL -> voices += Voice(sounds.beat, -offset, p.beatGain)
                            }
                        } else if (level != Accent.MUTE) {
                            voices += Voice(sounds.sub, -offset, p.subGain)
                        }
                    }
                    tick++
                    nextTickFrame = (tick * framesPerTick).roundToLong()
                }
                // mezclar
                val mv = masterVolume
                val it = voices.iterator()
                while (it.hasNext()) {
                    val v = it.next()
                    var i = 0
                    while (i < chunk) {
                        val sIdx = v.pos + i
                        if (sIdx >= v.data.size) break
                        if (sIdx >= 0) buf[i] += v.data[sIdx] * v.gain * mv
                        i++
                    }
                    v.pos += chunk
                    if (v.pos >= v.data.size) it.remove()
                }
                for (i in 0 until chunk) buf[i] = buf[i].coerceIn(-1f, 1f)
                var off = 0
                while (off < chunk && running) {
                    val n = t.write(buf, off, chunk - off, AudioTrack.WRITE_BLOCKING)
                    if (n < 0) { running = false; break }
                    off += n
                }
                written = end
            }
        } catch (_: Throwable) {
            running = false
        }
    }

    private val ts = AudioTimestamp()

    /** Frame que suena ahora mismo por el altavoz/auriculares. */
    private fun audibleFrame(t: AudioTrack): Long {
        return try {
            if (t.getTimestamp(ts)) {
                val elapsedNs = System.nanoTime() - ts.nanoTime
                ts.framePosition + elapsedNs * sampleRate / 1_000_000_000L
            } else {
                t.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            }
        } catch (_: Throwable) { -1 }
    }

    fun position(): Position? {
        val t = track ?: return null
        val p = program ?: return null
        if (!running) return null
        val f = audibleFrame(t)
        if (f < 0) return null
        val framesPerTick = sampleRate * 60.0 / (p.bpm * p.subdivision)
        val tickD = f / framesPerTick
        val tick = floor(tickD).toLong()
        val ticksPerBar = p.beats * p.subdivision
        val countInTicks = p.countInBars.toLong() * ticksPerBar
        val inCount = tick < countInTicks
        val t2 = if (inCount) tick else tick - countInTicks
        val beatsTotal = t2 / p.subdivision
        val phase = ((tickD - (tick - (t2 % p.subdivision))) / p.subdivision).toFloat().coerceIn(0f, 1f)
        return Position(
            countIn = inCount,
            countInBarsLeft = if (inCount) (p.countInBars - (tick / ticksPerBar)).toInt() else 0,
            bar = (beatsTotal / p.beats).toInt(),
            beat = (beatsTotal % p.beats).toInt(),
            sub = (t2 % p.subdivision).toInt(),
            beatPhase = phase,
        )
    }

    companion object {
        fun nativeRate(am: AudioManager): Int =
            am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 22050..192000 } ?: 48000

        @Suppress("unused") private fun now() = SystemClock.elapsedRealtime()
    }
}
