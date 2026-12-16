package com.venturadria.setlist.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.venturadria.setlist.data.ClickSound
import java.util.concurrent.Executors

/** Escucha previa de un sonido: un compás de 4 a 120 BPM en una salida aparte (no toca el click principal). */
class SoundPreview(private val sampleRate: Int) {
    private val bank = SoundBank(sampleRate)
    private val exec = Executors.newSingleThreadExecutor()
    @Volatile private var current: AudioTrack? = null

    fun play(sound: ClickSound, master: Float, accentGain: Float, beatGain: Float) {
        exec.execute {
            runCatching {
                current?.let { runCatching { it.stop(); it.release() } }
                val set = bank.get(sound)
                val lead = sampleRate / 10
                val beat = sampleRate / 2
                val buf = FloatArray(lead + beat * 4)
                for (b in 0 until 4) {
                    val src = if (b == 0) set.accent else set.beat
                    val g = (if (b == 0) accentGain else beatGain) * master
                    val off = lead + b * beat
                    for (i in src.indices) if (off + i < buf.size) buf[off + i] += src[i] * g
                }
                for (i in buf.indices) buf[i] = buf[i].coerceIn(-1f, 1f)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(buf.size * 4)
                    .build()
                t.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
                t.play()
                current = t
            }
        }
    }
}
