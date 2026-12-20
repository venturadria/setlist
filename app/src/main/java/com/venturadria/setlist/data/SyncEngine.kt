package com.venturadria.setlist.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Repositorio de datos (GitHub). Separado para poder probar la sincronización sin red. */
interface RemoteStore {
    data class Entry(val name: String, val sha: String)
    class Conflict(msg: String) : Exception(msg)

    /** Ficheros de una carpeta (vacío si no existe). */
    fun list(dir: String): List<Entry>
    /** Contenido de un fichero por su sha (inmutable). */
    fun read(sha: String): String
    /** Crea ([sha] null) o sustituye un fichero; devuelve el sha nuevo. [Conflict] si alguien lo ha cambiado antes. */
    fun write(path: String, text: String, sha: String?, message: String): String
}

/** Lo que la sincronización necesita del almacenamiento del móvil. */
interface LocalStore {
    fun setlists(): List<Setlist>
    /** Texto de la última versión común con GitHub (para la fusión a tres bandas). */
    fun base(id: String): String?
    /**
     * Guarda [s] como sincronizado con [file]@[sha]. Si mientras tanto el usuario ha tocado el setlist
     * (ya no es igual a [expected]), NO pisa su cambio: solo apunta la nueva base y lo deja pendiente.
     */
    fun putSynced(expected: Setlist?, s: Setlist, file: String, sha: String, baseText: String)
    fun removeLocal(id: String)
    /** Lo desvincula de GitHub (se subirá como setlist nuevo). */
    fun markUnlinked(id: String)
    /** Setlists borrados en este móvil que hay que borrar en GitHub: fichero → sha que se conocía. */
    fun pendingDeletes(): Map<String, String>
    fun clearPendingDelete(file: String)
    /** Ajustes que se comparten entre móviles: clave → (valor, cuándo se cambió en ms). */
    fun sharedSettings(): Map<String, Pair<String, Long>>
    /** Aplica ajustes que vienen de otro móvil (con su fecha, para no volver a subirlos). */
    fun applySharedSettings(values: Map<String, Pair<String, Long>>)
    var unified: Boolean
    var adopted: Boolean
    var snapshotSha: String?
    val deviceName: String
    val appVersion: String
}

/**
 * Sincronización de setlists entre todos los móviles a través del repo privado.
 *
 *   estado.json       → {"unificado": true/false}. Hasta que se unifican los datos a mano, los móviles
 *                        solo suben su copia (no se mezcla nada).
 *   moviles/X.json    → copia completa de lo que tiene cada móvil (también sirve de copia de seguridad).
 *   setlists/X.json   → los setlists compartidos. Un setlist borrado queda como {"deleted": true}.
 */
class SyncEngine(private val remote: RemoteStore, private val local: LocalStore) {

    enum class Result { WAITING_UNIFY, OK }

    data class Report(val result: Result, val changedLocal: Boolean, val pushed: Int, val pending: Int, val changedSettings: Boolean = false)

    /**
     * Una pasada completa. [deferId] = setlist que está sonando: si llega un cambio suyo de otro móvil
     * se aplica en la siguiente pasada con el click parado (nunca cambia el tempo a mitad de canción).
     */
    fun sync(deferId: String? = null): Report {
        uploadSnapshot()
        val root = remote.list("")
        if (!local.unified) {
            val estado = root.find { it.name == "estado.json" }
            local.unified = estado != null && JSONObject(remote.read(estado.sha)).optBoolean("unificado", false)
            if (!local.unified) return Report(Result.WAITING_UNIFY, false, 0, 0)
        }
        val entries = remote.list("setlists").filter { it.name.endsWith(".json") }
        var changed = false
        if (!local.adopted) { changed = adopt(entries) or changed; local.adopted = true }
        val changedSettings = syncSettings(root.find { it.name == "ajustes.json" })
        return reconcile(entries, deferId, changed).copy(changedSettings = changedSettings)
    }

    /**
     * Ajustes compartidos (ajustes.json): por cada ajuste gana el cambio más reciente.
     * Los volúmenes NO van aquí: dependen de cada móvil (auriculares, minijack…).
     */
    private fun syncSettings(entry: RemoteStore.Entry?): Boolean {
        val rem = HashMap<String, Pair<String, Long>>()
        if (entry != null) runCatching {
            val o = JSONObject(remote.read(entry.sha))
            for (k in o.keys()) o.optJSONObject(k)?.let { rem[k] = it.optString("value") to it.optLong("updatedAt", 0) }
        }
        val loc = local.sharedSettings()
        val merged = HashMap(rem)
        val toApply = HashMap<String, Pair<String, Long>>()
        for ((k, l) in loc) {
            val r = rem[k]
            when {
                r == null || l.second > r.second -> merged[k] = l          // lo de aquí es más nuevo: se sube
                r.first != l.first || r.second != l.second -> toApply[k] = r   // lo de GitHub es más nuevo (o empate): se aplica aquí
            }
        }
        if (merged != rem) {
            val text = JSONObject().apply {
                merged.toSortedMap().forEach { (k, v) -> put(k, JSONObject().put("value", v.first).put("updatedAt", v.second)) }
            }.toString(2) + "\n"
            try { remote.write("ajustes.json", text, entry?.sha, "Ajustes (${local.deviceName})") }
            catch (_: RemoteStore.Conflict) { /* otro móvil se ha adelantado: siguiente pasada */ }
        }
        if (toApply.isNotEmpty()) local.applySharedSettings(toApply)
        return toApply.any { (k, v) -> loc[k]?.first != v.first }
    }

    /**
     * Primera vez tras unificar: lo que ya está en GitHub manda (ahí está todo lo revisado y unificado).
     * Los setlists de este móvil que coinciden (por fichero o por nombre) se sustituyen conservando su id;
     * el de ejemplo se quita; el resto se sube como nuevo.
     */
    private fun adopt(entries: List<RemoteStore.Entry>): Boolean {
        val remotes = entries.mapNotNull { e ->
            val text = remote.read(e.sha)
            if (isTombstone(text)) null else Triple(e, text, Setlist.fromJson(JSONObject(text), e.name.removeSuffix(".json")))
        }
        var changed = false
        for (s in local.setlists()) {
            val match = remotes.find { it.first.name == s.sync.remoteFile }
                ?: remotes.find { it.third.name.trim().equals(s.name.trim(), ignoreCase = true) }
            when {
                match != null -> local.putSynced(s, match.third.copy(id = s.id), match.first.name, match.first.sha, match.second)
                s.name == "Ejemplo" && s.sync.remoteSha == null -> local.removeLocal(s.id)
                else -> { local.markUnlinked(s.id); continue }
            }
            changed = true
        }
        return changed
    }

    private fun reconcile(entries: List<RemoteStore.Entry>, deferId: String?, changedBefore: Boolean): Report {
        var changed = changedBefore
        var pushed = 0
        var pending = 0
        val byName = entries.associateBy { it.name }
        val deletes = local.pendingDeletes()

        for (e in entries) {
            val loc = local.setlists().find { it.sync.remoteFile == e.name }
            val del = deletes[e.name]
            if (del != null && loc == null) {
                if (del == e.sha) {
                    // nadie lo ha tocado desde que lo teníamos: se borra para todos
                    try {
                        remote.write("setlists/${e.name}", tombstone(e.name), e.sha, "Borrado: ${e.name} (${local.deviceName})")
                        local.clearPendingDelete(e.name); pushed++
                    } catch (_: RemoteStore.Conflict) { pending++ }
                    continue
                }
                // otro móvil lo ha cambiado después: no se borra, vuelve a aparecer aquí
                local.clearPendingDelete(e.name)
            }
            if (loc != null && loc.sync.remoteSha == e.sha) {
                if (loc.sync.dirty) { if (push(loc, e.name, e.sha)) pushed++ else pending++ }
                continue
            }
            val text = remote.read(e.sha)
            if (isTombstone(text)) {
                if (loc != null) {
                    if (loc.sync.dirty && loc.sync.remoteSha != null) { if (push(loc, e.name, e.sha)) pushed++ else pending++ }   // editado aquí: se recupera
                    else if (loc.id != deferId) { local.removeLocal(loc.id); changed = true }
                }
                continue
            }
            val rem = Setlist.fromJson(JSONObject(text), e.name.removeSuffix(".json"))
            when {
                loc == null -> { local.putSynced(null, rem, e.name, e.sha, text); changed = true }
                loc.id == deferId -> pending++
                !loc.sync.dirty -> { local.putSynced(loc, rem.copy(id = loc.id), e.name, e.sha, text); changed = true }
                else -> {
                    val base = loc.sync.remoteSha?.let { local.base(loc.id) }?.let { runCatching { Setlist.fromJson(JSONObject(it)) }.getOrNull() }
                    val merged = Merge.merge3(base, loc, rem)
                    if (push(loc, e.name, e.sha, merged)) { pushed++; changed = true } else pending++
                }
            }
        }

        deletes.keys.filter { it !in byName }.forEach { local.clearPendingDelete(it) }

        // lo que solo existe en este móvil
        for (s in local.setlists()) {
            val f = s.sync.remoteFile
            if (f != null && f in byName) continue
            if (f != null && s.sync.remoteSha != null && !s.sync.dirty) {
                // estaba sincronizado y el fichero ha desaparecido de GitHub (borrado a mano): fuera
                if (s.id != deferId) { local.removeLocal(s.id); changed = true }
                continue
            }
            val name = f ?: fileNameFor(s, byName.keys)
            if (push(s, name, null)) pushed++ else pending++
        }
        return Report(Result.OK, changed, pushed, pending)
    }

    /** Sube [content] (por defecto lo que hay en el móvil). false si otro móvil se ha adelantado: se reintenta luego. */
    private fun push(loc: Setlist, file: String, sha: String?, content: Setlist = loc): Boolean {
        val text = repoText(content)
        return try {
            val newSha = remote.write("setlists/$file", text, sha, "${content.name} (${local.deviceName})")
            local.putSynced(loc, content, file, newSha, text)
            true
        } catch (_: RemoteStore.Conflict) { false }
    }

    private fun uploadSnapshot() {
        val text = JSONObject().apply {
            put("movil", local.deviceName)
            put("version", local.appVersion)
            put("setlists", JSONArray().apply { local.setlists().forEach { put(it.toRepoJson()) } })
        }.toString(2)
        val sha = gitBlobSha(text)
        if (sha == local.snapshotSha) return
        val path = "moviles/${slug(local.deviceName)}.json"
        val current = remote.list("moviles").find { "moviles/${it.name}" == path }?.sha
        if (current == sha) { local.snapshotSha = sha; return }
        try {
            remote.write(path, text, current, "Copia de ${local.deviceName}")
            local.snapshotSha = sha
        } catch (_: RemoteStore.Conflict) { /* se reintenta en la siguiente pasada */ }
    }

    companion object {
        /** Marca con [now] las canciones que el usuario ha cambiado (para decidir conflictos). */
        fun stampEdits(old: Setlist?, new: Setlist, now: Long): Setlist {
            val prev = old?.songs?.associateBy { it.id }.orEmpty()
            return new.copy(songs = new.songs.map { s -> if (s.sameAs(prev[s.id])) s else s.copy(updatedAt = now) })
        }

        fun repoText(s: Setlist) = s.toRepoJson().toString(2) + "\n"
        fun tombstone(name: String) = JSONObject().put("deleted", true).put("file", name).toString(2) + "\n"
        fun isTombstone(text: String) = runCatching { JSONObject(text).optBoolean("deleted", false) }.getOrDefault(false)

        fun slug(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "setlist" }

        fun fileNameFor(s: Setlist, taken: Set<String>): String {
            val b = slug(listOf(s.band, s.name).filter { it.isNotBlank() }.joinToString(" "))
            var n = "$b.json"; var i = 2
            while (n in taken) n = "$b-${i++}.json"
            return n
        }

        /** Mismo sha que calcula git para un fichero, así se compara directamente con GitHub. */
        fun gitBlobSha(text: String): String {
            val bytes = text.toByteArray(Charsets.UTF_8)
            val md = MessageDigest.getInstance("SHA-1")
            md.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
            md.update(bytes)
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
