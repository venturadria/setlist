package com.venturadria.setlist.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import com.venturadria.setlist.data.Accent
import com.venturadria.setlist.data.ClickSound
import com.venturadria.setlist.data.Diag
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
 *  - AudioTrack en streaming (PCM float, mono) alimentado por un único hilo con prioridad URGENT_AUDIO.
 *  - Los clicks se colocan contando muestras: el tick n cae exactamente en round(n · muestrasPorTick).
 *    No hay temporizadores → no hay deriva aunque toques 3 horas.
 *  - Si Android invalida la salida (conectar/desconectar auriculares, Bluetooth, llamada…) se crea
 *    una salida nueva al vuelo y el click CONTINÚA desde la misma muestra de la línea de tiempo.
 */
class ClickEngine(private val sampleRate: Int) {

    private val bank = SoundBank(sampleRate)
    private val lock = Any()

    @Volatile private var track: AudioTrack? = null
    @Volatile private var trackBase = 0L          // frame de la línea de tiempo en el que empezó la salida actual
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var program: Program? = null
    @Volatile var masterVolume: Float = 0.9f

    /** Se llama (desde el hilo de audio) si el motor no puede seguir. */
    @Volatile var onFatal: ((String) -> Unit)? = null

    val isRunning get() = running

    private fun createTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        // buffer holgado (≥ 200 ms) = margen contra cortes aunque el sistema vaya cargado o con pantalla apagada.
        // No afecta al tempo ni al indicador visual (que se sincroniza con getTimestamp).
        val bufBytes = maxOf(minBuf * 4, sampleRate / 5 * 4)
        return AudioTrack.Builder()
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
            .also { check(it.state == AudioTrack.STATE_INITIALIZED) { "AudioTrack no inicializado" } }
    }

    fun start(p: Program) {
        stop()
        program = p
        val t = createTrack()
        synchronized(lock) {
            track = t
            trackBase = 0L
            running = true
        }
        val th = Thread({ loop(p) }, "click-engine")
        thread = th
        th.start()
        Diag.log("play ${p.bpm} bpm ${p.beats}x${p.subdivision} cuenta=${p.countInBars} sonido=${p.sound} sr=$sampleRate")
    }

    fun stop() {
        val t: AudioTrack?
        synchronized(lock) {
            running = false
            t = track
            track = null
        }
        runCatching { t?.pause(); t?.flush() }   // desbloquea un write() en curso
        thread?.join(800)
        thread = null
        runCatching { t?.stop() }
        runCatching { t?.release() }
    }

    /** Sustituye la salida muerta por una nueva. Devuelve null si estamos parando. */
    private fun rebuild(old: AudioTrack, timelineFrame: Long): AudioTrack? {
        synchronized(lock) {
            if (!running) return null
            runCatching { old.release() }
            val t = createTrack()
            trackBase = timelineFrame
            track = t
            t.play()
            return t
        }
    }

    private class Voice(val data: FloatArray, var pos: Int, val gain: Float)

    private fun loop(p: Program) {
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
        var t = track ?: return
        var lastUnderruns = 0
        var nextUnderrunCheck = sampleRate.toLong() * 2
        var rebuilds = 0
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

                // escribir (con recuperación si la salida muere)
                var off = 0
                while (off < chunk && running) {
                    val n = t.write(buf, off, chunk - off, AudioTrack.WRITE_BLOCKING)
                    if (n >= 0) { off += n; continue }
                    if (!running) break
                    Diag.log("salida de audio invalidada (código $n) en compás ~${(tick - countInTicks).coerceAtLeast(0) / ticksPerBar + 1}: recreando")
                    if (++rebuilds > 20) throw IllegalStateException("demasiados fallos de salida de audio")
                    t = rebuild(t, written) ?: break
                    off = 0   // el bloque entero va a la salida nueva
                }
                written = end

                // vigilar cortes (underruns): si los hay, quedan registrados
                if (written >= nextUnderrunCheck) {
                    nextUnderrunCheck = written + sampleRate * 5L
                    val u = runCatching { t.underrunCount }.getOrDefault(0)
                    if (u > lastUnderruns) Diag.log("⚠ underrun: ${u - lastUnderruns} nuevos (total $u)")
                    lastUnderruns = u
                }
            }
        } catch (e: Throwable) {
            if (running) {
                running = false
                Diag.log("ERROR motor de audio:\n${Diag.stack(e)}")
                onFatal?.invoke(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private val ts = AudioTimestamp()

    /** Frame de la línea de tiempo que suena ahora mismo por el altavoz/auriculares. */
    private fun audibleFrame(t: AudioTrack, base: Long): Long {
        return try {
            if (t.getTimestamp(ts)) {
                val elapsedNs = System.nanoTime() - ts.nanoTime
                base + ts.framePosition + elapsedNs * sampleRate / 1_000_000_000L
            } else {
                base + (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
            }
        } catch (_: Throwable) { -1 }
    }

    fun position(): Position? {
        val t = track ?: return null
        val p = program ?: return null
        if (!running) return null
        val f = audibleFrame(t, trackBase)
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
    }
}
