package com.venturadria.setlist

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.venturadria.setlist.audio.ClickEngine
import com.venturadria.setlist.audio.Position
import com.venturadria.setlist.audio.Program
import com.venturadria.setlist.data.Repository
import com.venturadria.setlist.data.Setlist
import com.venturadria.setlist.data.Song
import com.venturadria.setlist.service.MetronomeService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado de reproducción que comparten la pantalla y la notificación. */
data class PlayerState(
    val setlistId: String? = null,
    val index: Int = 0,
    val playing: Boolean = false,
)

/**
 * Punto único de control: la UI, la notificación y los pedales/teclas llaman aquí.
 * Vive mientras viva el proceso (lo mantiene el servicio en primer plano).
 */
class Player(private val ctx: Context, val repo: Repository) {

    val engine = ClickEngine(ClickEngine.nativeRate(ctx.getSystemService(AudioManager::class.java)))
    private val wakeLock = ctx.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "setlist:click").apply { setReferenceCounted(false) }

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    init {
        engine.onFatal = { msg ->
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                com.venturadria.setlist.data.Diag.log("motor parado por error: $msg")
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

    fun selectSetlist(id: String) {
        stop()
        _state.value = PlayerState(id, 0)
        repo.currentSetlistId = id
        repo.currentIndex = 0
    }

    fun load(index: Int, autoStart: Boolean) {
        val sl = setlist() ?: return
        if (sl.songs.isEmpty()) return
        val i = index.coerceIn(0, sl.songs.size - 1)
        _state.value = _state.value.copy(index = i)
        repo.currentIndex = i
        com.venturadria.setlist.data.Diag.log("carga ${i + 1}/${sl.songs.size}: ${sl.songs[i].title} (${sl.songs[i].bpmLabel} bpm) auto=$autoStart")
        if (autoStart) play() else stop()
    }

    fun next() {
        val sl = setlist() ?: return
        if (_state.value.index >= sl.songs.size - 1) return
        load(_state.value.index + 1, autoStart = repo.settings.value.autoPlay)
    }

    fun prev() {
        if (_state.value.index <= 0) return
        load(_state.value.index - 1, autoStart = repo.settings.value.autoPlay)
    }

    fun toggle() = if (_state.value.playing) stop() else play()

    fun play() {
        val s = song() ?: return
        val st = repo.settings.value
        val prog = Program(
            bpm = s.bpm,
            beats = s.beats,
            subdivision = s.subdivision,
            accents = s.safeAccents().map { if (!st.accentEnabled && it == 2) 1 else it },
            countInBars = s.countIn ?: st.defaultCountIn,
            sound = st.sound,
            accentGain = st.accentVolume * s.volume,
            beatGain = st.beatVolume * s.volume,
            subGain = st.subVolume * s.volume,
        )
        engine.masterVolume = st.masterVolume
        try { engine.start(prog) } catch (e: Exception) {
            com.venturadria.setlist.data.Diag.log("no se pudo arrancar el audio:\n${com.venturadria.setlist.data.Diag.stack(e)}")
            stop(); return
        }
        wakeLock.acquire(6 * 60 * 60 * 1000L)
        _state.value = _state.value.copy(playing = true)
        runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, MetronomeService::class.java)) }
            .onFailure { com.venturadria.setlist.data.Diag.log("servicio en primer plano no arrancado: $it") }
    }

    fun stop() {
        engine.stop()
        if (wakeLock.isHeld) wakeLock.release()
        if (_state.value.playing) { _state.value = _state.value.copy(playing = false); com.venturadria.setlist.data.Diag.log("stop") }
    }

    /** Tras editar canciones/setlists: reajusta índices y, si sonaba la actual, la recarga. */
    fun onDataChanged(restartIfPlaying: Boolean) {
        val sl = setlist()
        if (sl == null) {
            stop()
            _state.value = PlayerState(repo.setlists.value.firstOrNull()?.id, 0)
            return
        }
        val i = _state.value.index.coerceIn(0, (sl.songs.size - 1).coerceAtLeast(0))
        _state.value = _state.value.copy(index = i)
        repo.currentIndex = i
        if (sl.songs.isEmpty()) stop()
        else if (restartIfPlaying && _state.value.playing) play()
    }

    /** Cuando se reordena: mantiene seleccionada la misma canción. */
    fun followSong(songId: String) {
        val i = setlist()?.songs?.indexOfFirst { it.id == songId } ?: -1
        if (i >= 0) { _state.value = _state.value.copy(index = i); repo.currentIndex = i }
    }

    /** Cambios de volumen en ajustes se aplican en caliente. */
    fun applyMasterVolume() { engine.masterVolume = repo.settings.value.masterVolume }
}
