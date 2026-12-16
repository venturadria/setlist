package com.venturadria.setlist

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.venturadria.setlist.audio.ClickEngine
import com.venturadria.setlist.audio.Position
import com.venturadria.setlist.audio.Program
import com.venturadria.setlist.data.Diag
import com.venturadria.setlist.data.Repository
import com.venturadria.setlist.data.Setlist
import com.venturadria.setlist.data.Song
import com.venturadria.setlist.service.MetronomeService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Source { SETLIST, FREE }

/** Estado de reproducción que comparten las pantallas y la notificación. */
data class PlayerState(
    val setlistId: String? = null,
    val index: Int = 0,
    val playing: Boolean = false,
    val source: Source = Source.SETLIST,
)

/**
 * Punto único de control: la UI, la notificación y los pedales/teclas llaman aquí.
 * Vive mientras viva el proceso (lo mantiene el servicio en primer plano).
 */
class Player(private val ctx: Context, val repo: Repository) {

    val engine = ClickEngine(ClickEngine.nativeRate(ctx.getSystemService(AudioManager::class.java)))
    private val main = Handler(Looper.getMainLooper())
    private val wakeLock = ctx.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "setlist:click").apply { setReferenceCounted(false) }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val _free = MutableStateFlow(repo.freeSong)
    /** La "canción" del modo Metrónomo libre. */
    val free: StateFlow<Song> = _free.asStateFlow()

    init {
        engine.onFatal = { msg ->
            main.post {
                Diag.incident("motor parado por error: $msg")
                stop()
            }
        }
        val id = repo.currentSetlistId?.takeIf { repo.get(it) != null } ?: repo.setlists.value.firstOrNull()?.id
        _state.value = PlayerState(id, repo.currentIndex.coerceIn(0, ((repo.get(id)?.songs?.size ?: 1) - 1).coerceAtLeast(0)))
    }

    fun setlist(): Setlist? = repo.get(_state.value.setlistId)
    fun song(): Song? = setlist()?.songs?.getOrNull(_state.value.index)
    fun nextSong(): Song? = setlist()?.songs?.getOrNull(_state.value.index + 1)
    fun position(): Position? = engine.position()

    /** Lo que suena (o sonaría) ahora según la fuente activa. */
    fun activeSong(): Song? = if (_state.value.source == Source.FREE) _free.value else song()

    fun selectSetlist(id: String) {
        if (_state.value.source == Source.SETLIST) stop()
        _state.value = _state.value.copy(setlistId = id, index = 0)
        repo.currentSetlistId = id
        repo.currentIndex = 0
    }

    fun load(index: Int, autoStart: Boolean) {
        val sl = setlist() ?: return
        if (sl.songs.isEmpty()) return
        val i = index.coerceIn(0, sl.songs.size - 1)
        _state.value = _state.value.copy(index = i, source = Source.SETLIST)
        repo.currentIndex = i
        Diag.log("carga ${i + 1}/${sl.songs.size}: ${sl.songs[i].title} (${sl.songs[i].bpmLabel} bpm) auto=$autoStart")
        if (autoStart) play(Source.SETLIST) else stop()
    }

    fun next() {
        if (_state.value.source == Source.FREE) return
        val sl = setlist() ?: return
        if (_state.value.index >= sl.songs.size - 1) return
        load(_state.value.index + 1, autoStart = repo.settings.value.autoPlay)
    }

    fun prev() {
        if (_state.value.source == Source.FREE) return
        if (_state.value.index <= 0) return
        load(_state.value.index - 1, autoStart = repo.settings.value.autoPlay)
    }

    fun toggle(source: Source = _state.value.source) {
        if (_state.value.playing && _state.value.source == source) stop() else play(source)
    }

    private fun programFor(s: Song, withCountIn: Boolean): Program {
        val st = repo.settings.value
        return Program(
            bpm = s.bpm,
            beats = s.beats,
            subdivision = s.subdivision,
            accents = s.safeAccents().map { if (!st.accentEnabled && it == 2) 1 else it },
            countInBars = if (withCountIn) (s.countIn ?: st.defaultCountIn) else 0,
            sound = s.sound ?: st.sound,
            accentGain = st.accentVolume * s.volume,
            beatGain = st.beatVolume * s.volume,
            subGain = st.subVolume * s.volume,
        )
    }

    fun play(source: Source = _state.value.source) {
        val s = (if (source == Source.FREE) _free.value else song()) ?: return
        engine.masterVolume = repo.settings.value.masterVolume
        try {
            engine.start(programFor(s, withCountIn = source == Source.SETLIST))
        } catch (e: Exception) {
            Diag.incident("no se pudo arrancar el audio:\n${Diag.stack(e)}")
            stop(); return
        }
        wakeLock.acquire(6 * 60 * 60 * 1000L)
        _state.value = _state.value.copy(playing = true, source = source)
        runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MetronomeService::class.java)) }
            .onFailure { Diag.incident("servicio en primer plano no arrancado: $it") }
    }

    fun stop() {
        engine.stop()
        if (wakeLock.isHeld) wakeLock.release()
        if (_state.value.playing) {
            _state.value = _state.value.copy(playing = false)
            Diag.log("stop")
        }
    }

    /** Si está sonando la fuente indicada, aplica el cambio en el siguiente tiempo sin cortar. */
    private fun liveApply(source: Source) {
        val st = _state.value
        if (!st.playing || st.source != source) return
        val s = activeSong() ?: return
        engine.masterVolume = repo.settings.value.masterVolume
        engine.update(programFor(s, withCountIn = false))
    }

    // ---- edición ----

    /** Guarda una canción del setlist actual (edición rápida o completa) y, si suena, la cambia en vivo. */
    fun saveSong(index: Int, edited: Song) {
        val sl = setlist() ?: return
        val songs = sl.songs.toMutableList()
        val old = songs.getOrNull(index)
        if (index in songs.indices) songs[index] = edited else songs.add(edited)
        repo.update(sl.copy(songs = songs))
        // solo se toca el audio si cambia algo que suena (no por el título o las notas)
        val audible = old == null || old.copy(title = "", notes = "") != edited.copy(title = "", notes = "")
        if (index == _state.value.index && audible) liveApply(Source.SETLIST)
    }

    fun updateFree(s: Song) {
        _free.value = s
        repo.freeSong = s
        liveApply(Source.FREE)
    }

    /** Ajustes de sonido cambiados: se aplican en caliente. */
    fun onSettingsChanged() {
        engine.masterVolume = repo.settings.value.masterVolume
        liveApply(_state.value.source)
    }

    /** Tras borrar/reordenar canciones o setlists: reajusta índices. */
    fun onDataChanged() {
        val sl = setlist()
        if (sl == null) {
            if (_state.value.source == Source.SETLIST) stop()
            _state.value = _state.value.copy(setlistId = repo.setlists.value.firstOrNull()?.id, index = 0)
            return
        }
        val i = _state.value.index.coerceIn(0, (sl.songs.size - 1).coerceAtLeast(0))
        _state.value = _state.value.copy(index = i)
        repo.currentIndex = i
        if (sl.songs.isEmpty() && _state.value.source == Source.SETLIST) stop()
    }

    /** Cuando se reordena: mantiene seleccionada la misma canción. */
    fun followSong(songId: String) {
        val i = setlist()?.songs?.indexOfFirst { it.id == songId } ?: -1
        if (i >= 0) { _state.value = _state.value.copy(index = i); repo.currentIndex = i }
    }

    private val previewer = com.venturadria.setlist.audio.SoundPreview(ClickEngine.nativeRate(ctx.getSystemService(AudioManager::class.java)))

    /** Escucha un sonido (un compás de 4 a 120 BPM) sin tocar lo que esté sonando. */
    fun preview(sound: com.venturadria.setlist.data.ClickSound) {
        val st = repo.settings.value
        previewer.play(sound, st.masterVolume, st.accentVolume, st.beatVolume)
    }
}
