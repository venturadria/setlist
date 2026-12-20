package com.venturadria.setlist.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** GitHub de mentira, en memoria, con la misma regla de concurrencia (sha) que la API real. */
class FakeRemote : RemoteStore {
    val files = LinkedHashMap<String, String>()
    var failNextWrite = false

    override fun list(dir: String): List<RemoteStore.Entry> {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        return files.filterKeys { it.startsWith(prefix) && !it.removePrefix(prefix).contains('/') }
            .map { (k, v) -> RemoteStore.Entry(k.removePrefix(prefix), SyncEngine.gitBlobSha(v)) }
    }

    override fun read(sha: String) = files.values.first { SyncEngine.gitBlobSha(it) == sha }

    override fun write(path: String, text: String, sha: String?, message: String): String {
        val cur = files[path]?.let { SyncEngine.gitBlobSha(it) }
        if (cur != sha) throw RemoteStore.Conflict("sha $sha != $cur")
        files[path] = text
        return SyncEngine.gitBlobSha(text)
    }
}

/** Un móvil: misma semántica que Repository (incluido no pisar una edición hecha durante la subida). */
class FakePhone(override val deviceName: String, val remote: FakeRemote) : LocalStore {
    var list = mutableListOf<Setlist>()
    val bases = HashMap<String, String>()
    val deletes = HashMap<String, String>()
    val settings = HashMap<String, Pair<String, Long>>()
    override fun sharedSettings() = settings.toMap()
    override fun applySharedSettings(values: Map<String, Pair<String, Long>>) { settings.putAll(values) }
    fun setSetting(k: String, v: String) { settings[k] = v to ++clock }
    override var unified = false
    override var adopted = false
    override var snapshotSha: String? = null
    override val appVersion = "test"
    val engine = SyncEngine(remote, this)

    override fun setlists() = list.toList()
    override fun base(id: String) = bases[id]
    override fun putSynced(expected: Setlist?, s: Setlist, file: String, sha: String, baseText: String) {
        val cur = list.find { it.id == s.id }
        if (expected != null && cur != null && cur != expected) return
        val v = s.copy(sync = SyncInfo(file, sha, dirty = false))
        if (cur == null) list.add(v) else list[list.indexOf(cur)] = v
        bases[s.id] = baseText
    }
    override fun removeLocal(id: String) { list.removeAll { it.id == id }; bases.remove(id) }
    override fun markUnlinked(id: String) {
        list.replaceAll { if (it.id == id) it.copy(sync = SyncInfo(null, null, dirty = true)) else it }
    }
    override fun pendingDeletes() = deletes.toMap()
    override fun clearPendingDelete(file: String) { deletes.remove(file) }

    var clock = 1000L
    /** Edición del usuario (como Repository.update). */
    fun edit(name: String, f: (Setlist) -> Setlist) {
        val old = list.first { it.name == name }
        val new = SyncEngine.stampEdits(old, f(old), ++clock).let { it.copy(sync = it.sync.copy(dirty = true)) }
        list[list.indexOf(old)] = new
    }
    fun delete(name: String) {
        val s = list.first { it.name == name }
        if (s.sync.remoteFile != null && s.sync.remoteSha != null) deletes[s.sync.remoteFile] = s.sync.remoteSha
        list.remove(s)
    }
    fun song(setlist: String, title: String) = list.first { it.name == setlist }.songs.first { it.title == title }
    fun sync(defer: String? = null) = engine.sync(defer)
}

class SyncEngineTest {
    private lateinit var gh: FakeRemote
    private lateinit var a: FakePhone
    private lateinit var b: FakePhone

    private fun seed() = Setlist(
        name = "Moll de la Fusta", band = "Les Faranduliers",
        songs = listOf(
            Song(title = "Wellerman", bpm = 120.0, notes = "intro"),
            Song(title = "Skyfall", bpm = 75.0),
            Song(title = "Space Oddity", bpm = 75.0, notes = "fade"),
        ),
    )

    @Before fun setUp() {
        gh = FakeRemote()
        gh.files["estado.json"] = """{"unificado": true}"""
        val unified = seed()
        gh.files["setlists/moll.json"] = SyncEngine.repoText(unified)
        a = FakePhone("Personal", gh)
        b = FakePhone("Directo", gh)
        // cada móvil tiene su copia antigua (la de la APK, con otros ids): al adoptar manda GitHub
        a.list += seed(); b.list += seed()
        a.sync(); b.sync()
    }

    @Test fun adoptarSustituyePorLoUnificadoYConservaElId() {
        val idAntes = Setlist(name = "Moll de la Fusta")
        val p = FakePhone("Nuevo", gh).apply { list += idAntes.copy(songs = listOf(Song(title = "vieja"))) }
        p.sync()
        assertEquals(1, p.list.size)
        assertEquals(idAntes.id, p.list[0].id)
        assertEquals(listOf("Wellerman", "Skyfall", "Space Oddity"), p.list[0].songs.map { it.title })
        assertEquals(a.list[0].songs.map { it.id }, p.list[0].songs.map { it.id })
    }

    @Test fun cambioDeBpmLlegaAlOtroMovil() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Skyfall") it.copy(bpm = 78.0) else it }) }
        a.sync(); b.sync()
        assertEquals(78.0, b.song("Moll de la Fusta", "Skyfall").bpm, 0.0)
        assertTrue(b.list.none { it.sync.dirty })
    }

    @Test fun cambiosDistintosEnLosDosSeJuntan() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Skyfall") it.copy(bpm = 78.0) else it }) }
        b.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Skyfall") it.copy(notes = "nota nueva") else it }) }
        a.sync(); b.sync(); a.sync()
        for (p in listOf(a, b)) {
            val s = p.song("Moll de la Fusta", "Skyfall")
            assertEquals(78.0, s.bpm, 0.0)
            assertEquals("nota nueva", s.notes)
        }
    }

    @Test fun mismoCampoGanaLoMasReciente() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Wellerman") it.copy(bpm = 118.0) else it }) }
        b.clock = 5000
        b.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Wellerman") it.copy(bpm = 124.0) else it }) }
        a.sync(); b.sync(); a.sync()
        assertEquals(124.0, a.song("Moll de la Fusta", "Wellerman").bpm, 0.0)
        assertEquals(124.0, b.song("Moll de la Fusta", "Wellerman").bpm, 0.0)
    }

    @Test fun cancionNuevaYReordenEnLadosDistintos() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.reversed()) }
        b.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.take(1) + Song(title = "Starman", bpm = 120.0) + s.songs.drop(1)) }
        a.sync(); b.sync(); a.sync()
        val t = a.list[0].songs.map { it.title }
        assertEquals(t, b.list[0].songs.map { it.title })
        assertEquals(listOf("Space Oddity", "Skyfall", "Wellerman", "Starman"), t)
    }

    @Test fun cancionBorradaEnUnoSeBorraEnElOtro() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.filter { it.title != "Skyfall" }) }
        a.sync(); b.sync()
        assertEquals(listOf("Wellerman", "Space Oddity"), b.list[0].songs.map { it.title })
    }

    @Test fun setlistNuevoYBorrado() {
        a.list += Setlist(name = "Mangrooves · Ensayo", songs = listOf(Song(title = "Uno")))
        a.sync(); b.sync()
        assertNotNull(b.list.find { it.name == "Mangrooves · Ensayo" })
        b.delete("Mangrooves · Ensayo")
        b.sync(); a.sync()
        assertNull(a.list.find { it.name == "Mangrooves · Ensayo" })
        assertNull(b.list.find { it.name == "Mangrooves · Ensayo" })
    }

    @Test fun noCambiaLaCancionQueEstaSonando() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Skyfall") it.copy(bpm = 78.0) else it }) }
        a.sync()
        val r = b.sync(defer = b.list[0].id)
        assertEquals(75.0, b.song("Moll de la Fusta", "Skyfall").bpm, 0.0)
        assertEquals(1, r.pending)
        b.sync()
        assertEquals(78.0, b.song("Moll de la Fusta", "Skyfall").bpm, 0.0)
    }

    @Test fun antesDeUnificarSoloSubeLaCopia() {
        val repo = FakeRemote().apply { files["estado.json"] = """{"unificado": false}""" }
        val p = FakePhone("Xiaomi Redmi", repo).apply { list += seed() }
        p.edit("Moll de la Fusta") { s -> s.copy(name = s.name) }
        val r = p.sync()
        assertEquals(SyncEngine.Result.WAITING_UNIFY, r.result)
        assertTrue(repo.files.containsKey("moviles/xiaomi-redmi.json"))
        assertTrue(repo.files.keys.none { it.startsWith("setlists/") })
        assertEquals(1, p.list.size)
    }

    @Test fun ajustesCompartidosGanaElCambioMasReciente() {
        a.settings["sound"] = "WOOD" to 0L; a.settings["autoPlay"] = "false" to 0L
        b.settings["sound"] = "CLICK" to 0L; b.settings["autoPlay"] = "false" to 0L
        a.sync(); b.sync()
        // empate (nadie ha tocado nada): se queda lo primero que llegó a GitHub
        assertEquals("WOOD", b.settings["sound"]!!.first)
        b.clock = 9000
        b.setSetting("sound", "COWBELL")
        a.setSetting("autoPlay", "true")
        b.sync(); a.sync(); b.sync()
        for (p in listOf(a, b)) {
            assertEquals("COWBELL", p.settings["sound"]!!.first)
            assertEquals("true", p.settings["autoPlay"]!!.first)
        }
        assertTrue(gh.files.containsKey("ajustes.json"))
    }

    @Test fun otroMovilSeAdelantaYSeReintenta() {
        a.edit("Moll de la Fusta") { s -> s.copy(songs = s.songs.map { if (it.title == "Skyfall") it.copy(bpm = 80.0) else it }) }
        b.edit("Moll de la Fusta") { s -> s.copy(date = "22 dic") }
        a.sync()
        // b tenía el sha viejo: la primera subida choca, fusiona con lo nuevo y sube el resultado
        b.sync(); a.sync()
        assertEquals("22 dic", a.list[0].date)
        assertEquals(80.0, b.song("Moll de la Fusta", "Skyfall").bpm, 0.0)
        assertTrue(a.list.none { it.sync.dirty } && b.list.none { it.sync.dirty })
    }
}
