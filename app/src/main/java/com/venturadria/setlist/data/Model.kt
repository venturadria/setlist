package com.venturadria.setlist.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Nivel de cada tiempo del compás. */
object Accent {
    const val MUTE = 0
    const val NORMAL = 1
    const val STRONG = 2
}

data class Song(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Nueva canción",
    val bpm: Double = 120.0,
    val beats: Int = 4,          // numerador del compás
    val unit: Int = 4,           // denominador (4 = negra, 8 = corchea)
    val subdivision: Int = 1,    // 1 = sin subdivisión, 2 = corcheas, 3 = tresillos, 4 = semicorcheas
    val accents: List<Int> = defaultAccents(4),
    val countIn: Int? = null,    // compases de cuenta de entrada; null = usar el valor por defecto
    val volume: Float = 1f,      // volumen del click de esta canción (0..1)
    val sound: ClickSound? = null, // sonido propio de la canción; null = el de Ajustes
    val notes: String = "",
    val updatedAt: Long = 0,     // última edición (ms); decide los conflictos al sincronizar
) {
    /** Mismo contenido, sin contar la fecha de edición. */
    fun sameAs(o: Song?) = o != null && copy(updatedAt = 0) == o.copy(updatedAt = 0)

    val timeSignature get() = "$beats/$unit"
    val bpmLabel: String get() = if (bpm % 1.0 == 0.0) bpm.toInt().toString() else "%.1f".format(bpm)

    /** Acentos ajustados al número de tiempos (por si el JSON viene corto o largo). */
    fun safeAccents(): List<Int> = List(beats) { i -> accents.getOrElse(i) { if (i == 0) Accent.STRONG else Accent.NORMAL } }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        if (updatedAt > 0) put("updatedAt", updatedAt)
        put("title", title)
        put("bpm", if (bpm % 1.0 == 0.0) bpm.toInt() else bpm)
        put("timeSignature", timeSignature)
        put("subdivision", subdivision)
        if (countIn != null) put("countIn", countIn)
        if (safeAccents() != defaultAccents(beats)) put("accents", JSONArray(safeAccents()))
        if (volume != 1f) put("volume", volume.toDouble())
        if (sound != null) put("sound", sound.name)
        put("notes", notes)
    }

    companion object {
        fun defaultAccents(beats: Int) = List(beats) { if (it == 0) Accent.STRONG else Accent.NORMAL }

        fun fromJson(o: JSONObject): Song {
            val ts = o.optString("timeSignature", "4/4").split("/")
            val beats = ts.getOrNull(0)?.trim()?.toIntOrNull()?.coerceIn(1, 32) ?: 4
            val unit = ts.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it in listOf(2, 4, 8, 16) } ?: 4
            val acc = o.optJSONArray("accents")?.let { a -> List(a.length()) { a.optInt(it, 1).coerceIn(0, 2) } }
            return Song(
                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                updatedAt = o.optLong("updatedAt", 0),
                title = o.optString("title", "Sin título"),
                bpm = o.optDouble("bpm", 120.0).coerceIn(20.0, 400.0),
                beats = beats,
                unit = unit,
                subdivision = o.optInt("subdivision", 1).coerceIn(1, 4),
                accents = acc ?: defaultAccents(beats),
                countIn = if (o.has("countIn") && !o.isNull("countIn")) o.optInt("countIn", 1).coerceIn(0, 4) else null,
                volume = o.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f),
                sound = o.optString("sound", "").let { n -> ClickSound.entries.find { it.name.equals(n, ignoreCase = true) } },
                notes = o.optString("notes", ""),
            )
        }
    }
}

/** Estado de sincronización local de un setlist (no se sube al repo). */
data class SyncInfo(
    val remoteFile: String? = null,  // nombre del fichero en setlists/ del repo
    val remoteSha: String? = null,   // sha del fichero la última vez que se bajó
    val dirty: Boolean = true,       // hay cambios hechos en el móvil desde la última sincronización
)

data class Setlist(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Nuevo setlist",
    val band: String = "",
    val date: String = "",
    val songs: List<Song> = emptyList(),
    val sync: SyncInfo = SyncInfo(),
) {
    /** Formato del repo: setlists/ (ficheros .json) */
    fun toRepoJson(): JSONObject = JSONObject().apply {
        put("name", name)
        if (band.isNotBlank()) put("band", band)
        if (date.isNotBlank()) put("date", date)
        put("songs", JSONArray().apply { songs.forEach { put(it.toJson()) } })
    }

    fun toLocalJson(): JSONObject = toRepoJson().apply {
        put("_id", id)
        put("_sync", JSONObject().apply {
            sync.remoteFile?.let { put("remoteFile", it) }
            sync.remoteSha?.let { put("remoteSha", it) }
            put("dirty", sync.dirty)
        })
    }

    companion object {
        fun fromJson(o: JSONObject, fallbackName: String = "Setlist"): Setlist {
            val arr = o.optJSONArray("songs") ?: JSONArray()
            val songs = List(arr.length()) { Song.fromJson(arr.getJSONObject(it)) }
            val s = o.optJSONObject("_sync")
            return Setlist(
                id = o.optString("_id").ifBlank { UUID.randomUUID().toString() },
                name = o.optString("name", fallbackName).ifBlank { fallbackName },
                band = o.optString("band", ""),
                date = o.optString("date", ""),
                songs = songs,
                sync = if (s == null) SyncInfo() else SyncInfo(
                    remoteFile = s.optString("remoteFile").ifBlank { null },
                    remoteSha = s.optString("remoteSha").ifBlank { null },
                    dirty = s.optBoolean("dirty", true),
                ),
            )
        }
    }
}

enum class ClickSound(val label: String, val desc: String) {
    WOOD("Woodblock", "Madera, cálido y definido"),
    CLICK("Click de estudio", "Ultracorto, máxima precisión"),
    CLASSIC("Beep digital", "El clásico de DAW"),
    STICK("Baquetas", "Dos baquetas chocando"),
    RIM("Aro de caja", "Cross-stick, corta mucho"),
    CLAVE("Clave", "Brillante y afinada"),
    COWBELL("Cencerro 808", "Se oye por encima de todo"),
    HIHAT("Hi-hat", "Metálico y cerrado"),
    SHAKER("Shaker", "Suave, para temas tranquilos"),
    DRUMS("Bombo + hi-hat", "El 1 es un bombo"),
    PING("Campana", "Limpia, muy audible"),
    MECHANICAL("Metrónomo mecánico", "Tic-tac con campanita"),
}

data class Settings(
    val sound: ClickSound = ClickSound.WOOD,
    val masterVolume: Float = 0.9f,
    val accentEnabled: Boolean = true,
    val accentVolume: Float = 1f,
    val beatVolume: Float = 0.75f,
    val subVolume: Float = 0.45f,
    val defaultCountIn: Int = 1,
    val autoPlay: Boolean = false,
    val showNotes: Boolean = true,
)
