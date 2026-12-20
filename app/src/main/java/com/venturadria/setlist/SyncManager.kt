package com.venturadria.setlist

import android.os.Handler
import android.os.Looper
import com.venturadria.setlist.data.Diag
import com.venturadria.setlist.data.GitHubStore
import com.venturadria.setlist.data.Repository
import com.venturadria.setlist.data.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Sincroniza solo, sin botones:
 *  - al abrir la app y al volver a ella,
 *  - 3 s después de cualquier cambio (se juntan varios cambios seguidos en una subida),
 *  - y cada 30 s mientras la app está en pantalla, para recoger lo de los otros móviles.
 * Sin conexión no pasa nada: los cambios quedan guardados en el móvil y se suben al volver la red.
 */
class SyncManager(private val repo: Repository, private val player: Player) {

    enum class Phase { OFF, SYNCING, OK, WAITING_UNIFY, OFFLINE, ERROR }
    data class Status(val phase: Phase, val lastOk: Long = 0, val message: String? = null, val pending: Int = 0)

    private val _status = MutableStateFlow(Status(if (repo.syncEnabled) Phase.OK else Phase.OFF))
    val status: StateFlow<Status> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val main = Handler(Looper.getMainLooper())
    private var debounce: Job? = null
    private var loop: Job? = null

    init {
        repo.onLocalChange = { request(3000) }
    }

    /** La app está en pantalla: sincroniza ya y luego cada 30 s. */
    fun onForeground() {
        loop?.cancel()
        loop = scope.launch {
            while (true) { runOnce(); delay(30_000) }
        }
    }

    fun onBackground() {
        loop?.cancel(); loop = null
        request(0)   // sube lo pendiente antes de dormirse
    }

    fun request(delayMs: Long) {
        debounce?.cancel()
        debounce = scope.launch { delay(delayMs); runOnce() }
    }

    /** Guarda y comprueba la clave; si vale, sincroniza al momento. Devuelve el error (o null). */
    suspend fun connect(token: String): String? {
        val t = token.trim()
        if (t.length < 20) return "Eso no parece una clave de GitHub (empieza por github_pat_)"
        return try {
            kotlinx.coroutines.withContext(Dispatchers.IO) { GitHubStore(t).verify() }
            repo.syncToken = t
            Diag.log("sincronización conectada (${repo.deviceName})")
            runOnce()
            null
        } catch (e: GitHubStore.AuthError) { e.message }
        catch (e: Exception) { "No se ha podido conectar (${e.message ?: "sin conexión"})" }
    }

    fun disconnect() {
        repo.disconnectSync()
        _status.value = Status(Phase.OFF)
    }

    suspend fun runOnce() {
        val token = repo.syncToken ?: run { _status.value = Status(Phase.OFF); return }
        mutex.withLock {
            val prev = _status.value
            _status.value = prev.copy(phase = Phase.SYNCING)
            _status.value = try {
                val st = player.state.value
                val playingId = if (st.playing && st.source == Source.SETLIST) st.setlistId else null
                val r = SyncEngine(GitHubStore(token), repo).sync(deferId = playingId)
                if (r.changedLocal) main.post { player.onDataChanged() }
                if (r.changedSettings) main.post { player.onSettingsChanged() }
                if (r.pushed > 0 || r.changedLocal) Diag.log("sync: subidos ${r.pushed}, cambios recibidos ${r.changedLocal}, pendientes ${r.pending}")
                when (r.result) {
                    SyncEngine.Result.WAITING_UNIFY -> Status(Phase.WAITING_UNIFY, System.currentTimeMillis())
                    SyncEngine.Result.OK -> Status(Phase.OK, System.currentTimeMillis(), pending = r.pending)
                }
            } catch (e: GitHubStore.AuthError) {
                Status(Phase.ERROR, prev.lastOk, e.message)
            } catch (e: java.io.IOException) {
                Status(Phase.OFFLINE, prev.lastOk, "Sin conexión: los cambios se suben en cuanto vuelva")
            } catch (e: Exception) {
                Diag.log("sync falló: ${e.javaClass.simpleName}: ${e.message}")
                Status(Phase.ERROR, prev.lastOk, e.message ?: e.javaClass.simpleName)
            }
        }
    }
}
