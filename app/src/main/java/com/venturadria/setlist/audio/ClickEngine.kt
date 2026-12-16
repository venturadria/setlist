package com.venturadria.setlist.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import com.venturadria.setlist.data.Diag

/**
 * Motor de click:
 *  - AudioTrack en streaming (PCM float, mono) alimentado por un único hilo con prioridad URGENT_AUDIO.
 *  - Los clicks se colocan contando muestras (ver [Timeline]): sin temporizadores → sin deriva.
 *  - Arranque limpio: silencio inicial corto y búfer lleno antes de sonar → el primer click nunca sale troceado.
 *  - Cambios de tempo/compás/sonido en vivo: entran en el siguiente tiempo, sin cortar.
 *  - Si Android invalida la salida (auriculares, Bluetooth, llamada…) se crea una salida nueva
 *    al vuelo y el click CONTINÚA desde la misma muestra de la línea de tiempo.
 */
class ClickEngine(private val sampleRate: Int) {

    private val bank = SoundBank(sampleRate)
    private val lock = Any()

    @Volatile private var track: AudioTrack? = null
    @Volatile private var trackBase = 0L
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile private var timeline: Timeline? = null
    @Volatile var masterVolume: Float = 0.9f

    /** Se llama (desde el hilo de audio) si el motor no puede seguir. */
    @Volatile var onFatal: ((String) -> Unit)? = null

    val isRunning get() = running

    private fun createTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        // buffer holgado (≥ 200 ms) = margen contra cortes aunque el sistema vaya cargado o con pantalla apagada.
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
        bank.get(p.sound)   // sonido listo antes de arrancar el hilo de audio
        val t = createTrack()
        val tl = Timeline(sampleRate, p, sampleRate * LEAD_IN_MS / 1000L)
        synchronized(lock) {
            track = t
            trackBase = 0L
            timeline = tl
            running = true
        }
        val th = Thread({ loop(tl) }, "click-engine")
        thread = th
        th.start()
        Diag.log("play ${p.bpm} bpm ${p.beats}x${p.subdivision} cuenta=${p.countInBars} sonido=${p.sound} sr=$sampleRate")
    }

    /** Cambia tempo/compás/sonido sin parar: se aplica en el siguiente tiempo. */
    fun update(p: Program) {
        if (!running) return
        bank.get(p.sound)   // se prepara aquí, no en el hilo de audio
        timeline?.pending = p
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

    private fun loop(tl: Timeline) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = 256
        val buf = FloatArray(chunk)
        val voices = ArrayList<Voice>(8)
        var written = 0L
        var t = track ?: return
        var lastUnderruns = 0
        var nextUnderrunCheck = sampleRate.toLong() * 2
        var rebuilds = 0
        var started = false   // no se da play hasta tener el búfer lleno
        try {
            while (running) {
                java.util.Arrays.fill(buf, 0f)
                val end = written + chunk
                while (tl.nextFrame() < end) {
                    val ev = tl.next()
                    if (ev.level == 0) continue
                    val set = bank.get(ev.p.sound)
                    val offset = (ev.frame - written).toInt()
                    voices += when (ev.level) {
                        3 -> Voice(set.accent, -offset, ev.p.accentGain)
                        2 -> Voice(set.beat, -offset, ev.p.beatGain)
                        else -> Voice(set.sub, -offset, ev.p.subGain)
                    }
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
                    val mode = if (started) AudioTrack.WRITE_BLOCKING else AudioTrack.WRITE_NON_BLOCKING
                    val n = t.write(buf, off, chunk - off, mode)
                    if (n >= 0) {
                        off += n
                        if (!started && off < chunk) { t.play(); started = true }   // búfer lleno: a sonar
                        continue
                    }
                    if (!running) break
                    Diag.incident("salida de audio invalidada (código $n): recreando")
                    if (++rebuilds > 20) throw IllegalStateException("demasiados fallos de salida de audio")
                    t = rebuild(t, written) ?: break
                    started = true
                    off = 0
                }
                written = end
                if (!started && written >= sampleRate / 2) { t.play(); started = true }

                if (written >= nextUnderrunCheck) {
                    nextUnderrunCheck = written + sampleRate * 5L
                    val u = runCatching { t.underrunCount }.getOrDefault(0)
                    if (u > lastUnderruns) Diag.incident("underrun (corte de audio): ${u - lastUnderruns} nuevos (total $u)")
                    lastUnderruns = u
                }
            }
        } catch (e: Throwable) {
            if (running) {
                running = false
                Diag.incident("ERROR motor de audio:\n${Diag.stack(e)}")
                onFatal?.invoke(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private val ts = AudioTimestamp()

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
        val tl = timeline ?: return null
        if (!running) return null
        val f = audibleFrame(t, trackBase)
        if (f < 0) return null
        return tl.positionAt(f)
    }

    companion object {
        /** Silencio antes del primer click (la salida de audio se estabiliza al salir de reposo). */
        const val LEAD_IN_MS = 120

        fun nativeRate(am: AudioManager): Int =
            am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 22050..192000 } ?: 48000
    }
}
