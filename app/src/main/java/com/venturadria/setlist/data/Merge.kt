package com.venturadria.setlist.data

/**
 * Fusión a tres bandas de un setlist: [base] es la última versión que los dos lados tenían en común,
 * [local] lo de este móvil y [remote] lo que hay en GitHub (lo que han subido los otros móviles).
 *
 *  - Lo que solo ha cambiado en un lado, se queda.
 *  - Si los dos cambian campos distintos de la misma canción (uno el BPM, otro las notas), se juntan.
 *  - Si los dos cambian el MISMO campo, gana la edición más reciente de esa canción.
 *  - Canción borrada en un lado y editada en el otro → se conserva (mejor sobrar que perder notas).
 *  - Sin [base] (primera vez que se juntan) todo cuenta como conflicto: gana lo más reciente.
 */
object Merge {

    fun merge3(base: Setlist?, local: Setlist, remote: Setlist): Setlist {
        val b = base?.songs?.associateBy { it.id }.orEmpty()
        val l = local.songs.associateBy { it.id }
        val r = remote.songs.associateBy { it.id }

        val result = LinkedHashMap<String, Song>()
        for (id in (local.songs.map { it.id } + remote.songs.map { it.id }).distinct()) {
            val ls = l[id]; val rs = r[id]; val bs = b[id]
            val merged = when {
                ls != null && rs != null -> mergeSong(bs, ls, rs)
                ls != null -> if (bs == null || !ls.sameAs(bs)) ls else null   // borrada en GitHub: fuera, salvo que aquí se haya editado
                rs != null -> if (bs == null || !rs.sameAs(bs)) rs else null   // borrada aquí: fuera, salvo que allí se haya editado
                else -> null
            }
            if (merged != null) result[id] = merged
        }

        return Setlist(
            id = local.id,
            name = pick(base?.name, local.name, remote.name, localWins = false),
            band = pick(base?.band, local.band, remote.band, localWins = false),
            date = pick(base?.date, local.date, remote.date, localWins = false),
            songs = order(base?.songs.orEmpty().map { it.id }, local.songs.map { it.id }, remote.songs.map { it.id }, result.keys)
                .map { result.getValue(it) },
            sync = local.sync,
        )
    }

    private fun <T> pick(b: T?, l: T, r: T, localWins: Boolean): T = when {
        l == r -> l
        b != null && b == l -> r
        b != null && b == r -> l
        else -> if (localWins) l else r
    }

    private fun mergeSong(b: Song?, l: Song, r: Song): Song {
        if (l.sameAs(r)) return if (l.updatedAt >= r.updatedAt) l else r
        val lw = l.updatedAt > r.updatedAt
        // compás y acentos van juntos (los acentos dependen del número de tiempos)
        val meter = pick(b?.let { Triple(it.beats, it.unit, it.safeAccents()) },
            Triple(l.beats, l.unit, l.safeAccents()), Triple(r.beats, r.unit, r.safeAccents()), lw)
        return Song(
            id = l.id,
            title = pick(b?.title, l.title, r.title, lw),
            bpm = pick(b?.bpm, l.bpm, r.bpm, lw),
            beats = meter.first, unit = meter.second, accents = meter.third,
            subdivision = pick(b?.subdivision, l.subdivision, r.subdivision, lw),
            countIn = if (b != null) pick(b.countIn, l.countIn, r.countIn, lw) else if (lw) l.countIn else r.countIn,
            volume = pick(b?.volume, l.volume, r.volume, lw),
            sound = if (b != null) pick(b.sound, l.sound, r.sound, lw) else if (lw) l.sound else r.sound,
            notes = pick(b?.notes, l.notes, r.notes, lw),
            updatedAt = maxOf(l.updatedAt, r.updatedAt),
        )
    }

    /**
     * Orden de las canciones: si solo un lado ha reordenado, manda ese; si los dos, manda este móvil.
     * Las canciones nuevas del otro lado se colocan detrás de la que tenían delante allí.
     */
    private fun order(base: List<String>, local: List<String>, remote: List<String>, keep: Set<String>): List<String> {
        fun rel(list: List<String>, among: Set<String>) = list.filter { it in among }
        val common = keep.filter { it in base.toSet() }.toSet()
        val localReordered = rel(local, common) != rel(base, common)
        val (primary, secondary) = if (localReordered) local to remote else remote to local
        val out = rel(primary, keep).toMutableList()
        for ((i, id) in secondary.withIndex()) {
            if (id !in keep || id in out) continue
            val before = secondary.subList(0, i).lastOrNull { it in out }
            out.add(if (before == null) 0 else out.indexOf(before) + 1, id)
        }
        keep.filter { it !in out }.forEach { out.add(it) }
        return out
    }
}
