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
class Repository(private val ctx: Context) : LocalStore {
    private val dir = File(ctx.filesDir, "setlists").apply { mkdirs() }
    private val prefs = ctx.getSharedPreferences("setlist", Context.MODE_PRIVATE)
    /** La clave de GitHub va aparte y fuera de las copias de seguridad (ver res/xml/backup_rules.xml). */
    private val secret = ctx.getSharedPreferences("sync_secret", Context.MODE_PRIVATE)
    private val lock = Any()

    /** Avisa a la sincronización de que el usuario ha cambiado algo. */
    var onLocalChange: (() -> Unit)? = null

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
    private fun save(s: Setlist) = synchronized(lock) {
        writeFile(s)
        val cur = _setlists.value
        _setlists.value = if (cur.any { it.id == s.id }) cur.map { if (it.id == s.id) s else it } else cur + s
        persistOrder()
    }

    /** Guarda un cambio hecho por el usuario en el móvil (marca qué canciones han cambiado y cuándo). */
    fun update(s: Setlist) {
        synchronized(lock) {
            val stamped = SyncEngine.stampEdits(get(s.id), s, System.currentTimeMillis())
            save(stamped.copy(sync = stamped.sync.copy(dirty = true)))
        }
        onLocalChange?.invoke()
    }

    fun delete(id: String) {
        synchronized(lock) {
            val s = _setlists.value.find { it.id == id } ?: return
            File(dir, "${s.id}.json").delete()
            File(dir, "${s.id}.base").delete()
            s.sync.remoteFile?.let { f ->
                prefs.edit().putStringSet("deletedRemote", deletedRemote() + f).apply()
                if (syncEnabled && s.sync.remoteSha != null)
                    prefs.edit().putString("pendingDel:$f", s.sync.remoteSha).apply()
            }
            _setlists.value = _setlists.value.filter { it.id != id }
            persistOrder()
        }
        onLocalChange?.invoke()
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
            save(s.copy(sync = if (syncEnabled && adopted) SyncInfo(remoteFile = name, remoteSha = null, dirty = false)
                             else SyncInfo(remoteFile = name, remoteSha = gitBlobSha(text), dirty = false)))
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

    // ---------- sincronización entre móviles (repo privado) ----------

    var syncToken: String?
        get() = secret.getString("token", null)?.takeIf { it.isNotBlank() }
        set(v) { secret.edit().putString("token", v).apply() }
    val syncEnabled get() = syncToken != null

    override fun setlists() = _setlists.value

    override fun base(id: String): String? = runCatching { File(dir, "$id.base").readText() }.getOrNull()

    override fun putSynced(expected: Setlist?, s: Setlist, file: String, sha: String, baseText: String) = synchronized(lock) {
        val cur = get(s.id)
        if (expected != null && cur != null && cur != expected) return@synchronized   // el usuario lo ha tocado mientras: gana su cambio
        File(dir, "${s.id}.base").writeText(baseText)
        save(s.copy(sync = SyncInfo(file, sha, dirty = false)))
    }

    override fun removeLocal(id: String) = synchronized(lock) {
        File(dir, "$id.json").delete()
        File(dir, "$id.base").delete()
        _setlists.value = _setlists.value.filter { it.id != id }
        persistOrder()
    }

    override fun markUnlinked(id: String) = synchronized(lock) {
        get(id)?.let { save(it.copy(sync = SyncInfo(null, null, dirty = true))) }
        Unit
    }

    override fun pendingDeletes(): Map<String, String> =
        prefs.all.filterKeys { it.startsWith("pendingDel:") }.map { (k, v) -> k.removePrefix("pendingDel:") to v.toString() }.toMap()

    override fun clearPendingDelete(file: String) = prefs.edit().remove("pendingDel:$file").apply()

    override var unified: Boolean
        get() = prefs.getBoolean("syncUnified", false)
        set(v) = prefs.edit().putBoolean("syncUnified", v).apply()
    override var adopted: Boolean
        get() = prefs.getBoolean("syncAdopted", false)
        set(v) = prefs.edit().putBoolean("syncAdopted", v).apply()
    override var snapshotSha: String?
        get() = prefs.getString("snapshotSha", null)
        set(v) = prefs.edit().putString("snapshotSha", v).apply()

    /** Nombre de este móvil en el repo, p. ej. "Xiaomi Redmi Note 8 · 3fa2". */
    override val deviceName: String
        get() {
            val id = prefs.getString("deviceId", null) ?: java.util.UUID.randomUUID().toString().take(4).also { prefs.edit().putString("deviceId", it).apply() }
            val model = if (android.os.Build.MODEL.startsWith(android.os.Build.MANUFACTURER, ignoreCase = true)) android.os.Build.MODEL
                else "${android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${android.os.Build.MODEL}"
            return "$model · $id"
        }
    override val appVersion: String get() = com.venturadria.setlist.BuildConfig.VERSION_NAME

    /** Desconectar: se olvida la clave; los datos del móvil se quedan como están. */
    fun disconnectSync() {
        syncToken = null
        prefs.edit().remove("syncUnified").remove("syncAdopted").remove("snapshotSha").apply()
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
        val old = _settings.value
        val now = System.currentTimeMillis()
        val changed = sharedOf(old).filter { (k, v) -> sharedOf(s)[k] != v }.keys
        if (changed.isNotEmpty()) prefs.edit().apply { changed.forEach { putLong("setAt:$it", now) } }.apply()
        writeSettings(s)
        if (changed.isNotEmpty()) onLocalChange?.invoke()
    }

    /** Ajustes que comparten todos los móviles (los volúmenes no: cada móvil suena por un sitio). */
    private fun sharedOf(s: Settings) = mapOf(
        "sound" to s.sound.name,
        "accentEnabled" to s.accentEnabled.toString(),
        "defaultCountIn" to s.defaultCountIn.toString(),
        "autoPlay" to s.autoPlay.toString(),
    )

    override fun sharedSettings(): Map<String, Pair<String, Long>> =
        sharedOf(_settings.value).mapValues { (k, v) -> v to prefs.getLong("setAt:$k", 0) }

    override fun applySharedSettings(values: Map<String, Pair<String, Long>>) {
        var s = _settings.value
        for ((k, v) in values) {
            s = when (k) {
                "sound" -> ClickSound.entries.find { it.name == v.first }?.let { s.copy(sound = it) } ?: s
                "accentEnabled" -> s.copy(accentEnabled = v.first.toBoolean())
                "defaultCountIn" -> v.first.toIntOrNull()?.let { s.copy(defaultCountIn = it.coerceIn(0, 4)) } ?: s
                "autoPlay" -> s.copy(autoPlay = v.first.toBoolean())
                else -> s
            }
        }
        prefs.edit().apply { values.forEach { (k, v) -> putLong("setAt:$k", v.second) } }.apply()
        writeSettings(s)
    }

    private fun writeSettings(s: Settings) {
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
        fun gitBlobSha(text: String) = SyncEngine.gitBlobSha(text)
    }
}
