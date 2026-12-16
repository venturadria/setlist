package com.venturadria.setlist.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Todo vive en local (filesDir/setlists/ (ficheros .json) + SharedPreferences).
 * Cada escritura es atómica (fichero temporal + rename) para no corromper nada si se corta.
 */
class Repository(private val ctx: Context) {
    private val dir = File(ctx.filesDir, "setlists").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("setlist", Context.MODE_PRIVATE)

    private val _setlists = MutableStateFlow<List<Setlist>>(emptyList())
    val setlists: StateFlow<List<Setlist>> = _setlists.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    init {
        _setlists.value = loadAll()
        importSeed()
        if (_setlists.value.isEmpty()) {
            save(Setlist(name = "Ejemplo", songs = listOf(
                Song(title = "Canción de prueba", bpm = 120.0, notes = "Pulsa ✎ en la lista para editar.\nLos setlists reales llegan al sincronizar."),
                Song(title = "Balada 6/8", bpm = 66.0, beats = 6, unit = 8, accents = listOf(2, 1, 1, 2, 1, 1)),
            )))
        }
    }

    // ---------- setlists ----------

    private fun order(): List<String> = prefs.getString("order", "")!!.split(",").filter { it.isNotBlank() }

    private fun loadAll(): List<Setlist> {
        val list = dir.listFiles { f -> f.name.endsWith(".json") }.orEmpty().mapNotNull { f ->
            runCatching { Setlist.fromJson(JSONObject(f.readText())) }.getOrNull()
        }
        val ord = order()
        return list.sortedWith(compareBy({ ord.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }, { it.name }))
    }

    private fun persistOrder() = prefs.edit().putString("order", _setlists.value.joinToString(",") { it.id }).apply()

    private fun writeFile(s: Setlist) {
        val f = File(dir, "${s.id}.json")
        val tmp = File(dir, "${s.id}.json.tmp")
        tmp.writeText(s.toLocalJson().toString(2))
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }

    /** Guarda sin tocar la marca de cambios (uso interno / sincronización). */
    private fun save(s: Setlist) {
        writeFile(s)
        val cur = _setlists.value
        _setlists.value = if (cur.any { it.id == s.id }) cur.map { if (it.id == s.id) s else it } else cur + s
        persistOrder()
    }

    /** Guarda un cambio hecho por el usuario en el móvil. */
    fun update(s: Setlist) = save(s.copy(sync = s.sync.copy(dirty = true)))

    fun delete(id: String) {
        val s = _setlists.value.find { it.id == id } ?: return
        File(dir, "${s.id}.json").delete()
        s.sync.remoteFile?.let { ignored -> prefs.edit().putStringSet("deletedRemote", deletedRemote() + ignored).apply() }
        _setlists.value = _setlists.value.filter { it.id != id }
        persistOrder()
    }

    private fun deletedRemote(): Set<String> = prefs.getStringSet("deletedRemote", emptySet())!!

    fun get(id: String?): Setlist? = _setlists.value.find { it.id == id }

    // ---------- setlists empaquetados en la APK ----------

    private fun importSeed() {
        val names = runCatching { ctx.assets.list("setlists") }.getOrNull().orEmpty().filter { it.endsWith(".json") }
        val known = _setlists.value.mapNotNull { it.sync.remoteFile }.toSet() + deletedRemote()
        for (name in names) {
            if (name in known) continue
            val text = runCatching { ctx.assets.open("setlists/$name").bufferedReader().readText() }.getOrNull() ?: continue
            val s = runCatching { Setlist.fromJson(JSONObject(text), name.removeSuffix(".json")) }.getOrNull() ?: continue
            save(s.copy(sync = SyncInfo(remoteFile = name, remoteSha = gitBlobSha(text), dirty = false)))
            adoptIfDemo(s.id)
        }
    }

    /** Si lo que hay abierto es el setlist de ejemplo (o nada), abre el setlist real que acaba de llegar. */
    private fun adoptIfDemo(id: String) {
        val cur = currentSetlistId?.let { get(it) }
        if (cur == null || (cur.name == "Ejemplo" && cur.sync.remoteFile == null)) {
            currentSetlistId = id
            currentIndex = 0
        }
    }

    // ---------- sincronización ----------

    fun knownShas(): Set<String> = _setlists.value.mapNotNull { it.sync.remoteSha }.toSet()

    data class RemoteFile(val name: String, val sha: String, val content: String)

    /**
     * Reglas:
     *  - Fichero nuevo en GitHub → se añade.
     *  - Sin cambios en el móvil → se sustituye por la versión de GitHub.
     *  - Cambios en el móvil y GitHub sin cambios → se conserva lo del móvil.
     *  - Cambios en los dos sitios → se guardan LAS DOS versiones y se avisa.
     */
    fun applyRemote(files: List<RemoteFile>): List<String> {
        val report = mutableListOf<String>()
        var added = 0; var updated = 0; var kept = 0
        for (rf in files) {
            if (_setlists.value.any { it.sync.remoteFile == rf.name && it.sync.remoteSha == rf.sha }) { kept++; continue }
            if (rf.content.isEmpty()) continue
            val remote = runCatching { Setlist.fromJson(JSONObject(rf.content), rf.name.removeSuffix(".json")) }.getOrElse {
                report += "⚠ ${rf.name}: JSON no válido, ignorado"; null
            } ?: continue
            val local = _setlists.value.find { it.sync.remoteFile == rf.name }
            when {
                local == null -> {
                    save(remote.copy(sync = SyncInfo(rf.name, rf.sha, dirty = false)))
                    prefs.edit().putStringSet("deletedRemote", deletedRemote() - rf.name).apply()
                    added++
                }
                !local.sync.dirty -> {
                    save(remote.copy(id = local.id, sync = SyncInfo(rf.name, rf.sha, dirty = false)))
                    updated++
                }
                else -> {
                    // conflicto: lo del móvil se queda como copia aparte, GitHub pasa a ser el "oficial"
                    save(local.copy(name = "${local.name} (móvil)", sync = SyncInfo(dirty = true)))
                    save(remote.copy(sync = SyncInfo(rf.name, rf.sha, dirty = false)))
                    report += "⚠ \"${remote.name}\" había cambiado en el móvil y en GitHub: se han guardado las dos versiones"
                }
            }
        }
        report.add(0, "Sincronizado: $added nuevos, $updated actualizados, $kept sin cambios")
        return report
    }

    // ---------- ajustes y estado ----------

    private fun loadSettings() = Settings(
        sound = runCatching { ClickSound.valueOf(prefs.getString("sound", ClickSound.WOOD.name)!!) }.getOrDefault(ClickSound.WOOD),
        masterVolume = prefs.getFloat("masterVolume", 0.9f),
        accentEnabled = prefs.getBoolean("accentEnabled", true),
        accentVolume = prefs.getFloat("accentVolume", 1f),
        beatVolume = prefs.getFloat("beatVolume", 0.75f),
        subVolume = prefs.getFloat("subVolume", 0.45f),
        defaultCountIn = prefs.getInt("defaultCountIn", 1),
        autoPlay = prefs.getBoolean("autoPlay", false),
        showNotes = prefs.getBoolean("showNotes", true),
    )

    fun updateSettings(s: Settings) {
        _settings.value = s
        prefs.edit()
            .putString("sound", s.sound.name)
            .putFloat("masterVolume", s.masterVolume)
            .putBoolean("accentEnabled", s.accentEnabled)
            .putFloat("accentVolume", s.accentVolume)
            .putFloat("beatVolume", s.beatVolume)
            .putFloat("subVolume", s.subVolume)
            .putInt("defaultCountIn", s.defaultCountIn)
            .putBoolean("autoPlay", s.autoPlay)
            .putBoolean("showNotes", s.showNotes)
            .apply()
    }

    var currentSetlistId: String?
        get() = prefs.getString("currentSetlist", null)
        set(v) = prefs.edit().putString("currentSetlist", v).apply()

    /** Modo "notas en grande" del Directo. */
    var notesFocus: Boolean
        get() = prefs.getBoolean("notesFocus", false)
        set(v) = prefs.edit().putBoolean("notesFocus", v).apply()

    var currentIndex: Int
        get() = prefs.getInt("currentIndex", 0)
        set(v) = prefs.edit().putInt("currentIndex", v).apply()

    var freeSong: Song
        get() = runCatching { Song.fromJson(JSONObject(prefs.getString("freeSong", null)!!)) }.getOrElse { Song(title = "Metrónomo", bpm = 100.0) }
        set(v) = prefs.edit().putString("freeSong", v.toJson().toString()).apply()

    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0)
        set(v) = prefs.edit().putLong("lastUpdateCheck", v).apply()

    companion object {
        /** Mismo sha que calcula git para un blob, así se compara directamente con la API de GitHub. */
        fun gitBlobSha(text: String): String {
            val bytes = text.toByteArray(Charsets.UTF_8)
            val md = MessageDigest.getInstance("SHA-1")
            md.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
            md.update(bytes)
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
