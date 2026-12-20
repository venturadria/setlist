package com.venturadria.setlist

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.data.Diag
import com.venturadria.setlist.data.Net
import com.venturadria.setlist.ui.AppBackground
import com.venturadria.setlist.ui.BoloScreen
import com.venturadria.setlist.ui.BottomNav
import com.venturadria.setlist.ui.C
import com.venturadria.setlist.ui.LockOverlay
import com.venturadria.setlist.ui.MetronomeScreen
import com.venturadria.setlist.ui.SetlistScreen
import com.venturadria.setlist.ui.SetlistTheme
import com.venturadria.setlist.ui.SettingsScreen
import com.venturadria.setlist.ui.SongEditor
import com.venturadria.setlist.ui.T
import com.venturadria.setlist.ui.Tab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Pantallas que se abren por encima de las pestañas. */
sealed interface Overlay {
    data class Edit(val index: Int) : Overlay   // -1 = canción nueva
    data object Settings : Overlay
}

class MainActivity : ComponentActivity() {

    private val player get() = (application as SetlistApp).player

    private var release by mutableStateOf<Net.Release?>(null)
    private var updateStatus by mutableStateOf<String?>(null)
    private var downloading by mutableStateOf<Float?>(null)
    private var incidents by mutableIntStateOf(0)

    // a qué responden el pedal/teclado ahora mismo
    private var keyTarget: Source? = Source.SETLIST

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(C.bg.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(C.bg.toArgb()),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        incidents = Diag.pendingIncidents()

        setContent {
            SetlistTheme {
                var tab by remember { mutableStateOf(Tab.LIVE) }
                var overlay by remember { mutableStateOf<Overlay?>(null) }
                var locked by remember { mutableStateOf(false) }
                val st by player.state.collectAsState()
                val scope = rememberCoroutineScope()

                fun checkUpdates(manual: Boolean) {
                    scope.launch {
                        updateStatus = "Buscando…"
                        updateStatus = try {
                            val r = Net.latestRelease()
                            if (r != null && Net.isNewer(r.version)) { release = r; "Hay una versión nueva: ${r.version}" }
                            else "Tienes la última versión (${BuildConfig.VERSION_NAME})"
                        } catch (e: Exception) {
                            if (manual) "No se ha podido comprobar (${e.message ?: "sin conexión"})" else null
                        }
                    }
                }
                LaunchedEffect(Unit) { checkUpdates(false) }

                SideEffect {
                    keyTarget = when {
                        overlay != null -> null
                        tab == Tab.METRO -> Source.FREE
                        tab == Tab.LIVE -> Source.SETLIST
                        else -> null
                    }
                }

                BackHandler(enabled = overlay != null || tab != Tab.LIVE || locked) {
                    when {
                        locked -> Unit
                        overlay != null -> overlay = null
                        else -> tab = Tab.LIVE
                    }
                }

                AppBackground {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            when (tab) {
                                Tab.LIVE -> BoloScreen(
                                    player,
                                    banner = { Banners(scope) },
                                    locked = locked,
                                    onLock = { locked = it },
                                    onOpenSettings = { overlay = Overlay.Settings },
                                    onFullEditor = { overlay = Overlay.Edit(it) },
                                )
                                Tab.LIST -> SetlistScreen(player, onBack = { tab = Tab.LIVE }, onEditSong = { overlay = Overlay.Edit(it) })
                                Tab.METRO -> MetronomeScreen(player) { overlay = Overlay.Settings }
                            }
                        }
                        val playingTab = if (!st.playing) null else if (st.source == Source.FREE) Tab.METRO else Tab.LIVE
                        BottomNav(tab, playingTab) { tab = it }
                    }

                    when (val ov = overlay) {
                        is Overlay.Edit -> Box(Modifier.fillMaxSize().background(C.bg)) { EditorOverlay(ov.index) { overlay = null } }
                        Overlay.Settings -> Box(Modifier.fillMaxSize().background(C.bg)) {
                            SettingsScreen(player, onBack = { overlay = null }, onCheckUpdates = { checkUpdates(true) }, updateStatus = updateStatus)
                        }
                        null -> Unit
                    }

                    if (locked) LockOverlay { locked = false }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as SetlistApp).sync.onForeground()
    }

    override fun onStop() {
        super.onStop()
        (application as SetlistApp).sync.onBackground()
    }

    override fun onResume() {
        super.onResume()
        incidents = Diag.pendingIncidents()
    }

    @Composable
    private fun EditorOverlay(index: Int, close: () -> Unit) {
        val settings by player.repo.settings.collectAsState()
        val sl = player.setlist()
        val song = sl?.songs?.getOrNull(index)
        SongEditor(
            initial = song,
            defaultCountIn = settings.defaultCountIn,
            player = player,
            onSave = { edited ->
                player.saveSong(if (song != null) index else -1, edited)
                close()
            },
            onDelete = if (song != null && sl != null) ({
                val curId = player.song()?.id
                val wasCurrent = curId == song.id
                if (wasCurrent && player.state.value.source == Source.SETLIST) player.stop()
                player.repo.update(sl.copy(songs = sl.songs.filterIndexed { i, _ -> i != index }))
                if (!wasCurrent && curId != null) player.followSong(curId)
                player.onDataChanged()
                close()
            }) else null,
            onCancel = close,
        )
    }

    /** Avisos arriba del directo: incidencias por enviar y actualización disponible. */
    @Composable
    private fun Banners(scope: CoroutineScope) {
        val st by player.state.collectAsState()
        if (incidents > 0 && !st.playing) {
            BannerRow(
                "La app ha registrado ${if (incidents == 1) "una incidencia" else "$incidents incidencias"}",
                "ENVIAR",
                onDismiss = { Diag.clearPendingCrash(); incidents = 0 },
            ) {
                Diag.sendReport(this, if (incidents == 1) "1 incidencia" else "$incidents incidencias")
                incidents = 0
            }
        }
        val r = release ?: return
        BannerRow(
            downloading?.let { "Descargando ${(it * 100).toInt()} %…" } ?: "Versión ${r.version} disponible",
            if (downloading == null && !st.playing) "ACTUALIZAR" else null,
        ) {
            scope.launch {
                downloading = 0f
                try {
                    val f = Net.downloadApk(this@MainActivity, r.apkUrl) { p -> downloading = p }
                    Net.install(this@MainActivity, f)
                } catch (e: Exception) {
                    Diag.incident("error al descargar la actualización: ${e.message}")
                    updateStatus = "Error al descargar: ${e.message}"
                }
                downloading = null
            }
        }
    }

    @Composable
    private fun BannerRow(text: String, action: String?, onDismiss: (() -> Unit)? = null, onAction: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp))
                .background(C.accentDim).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            T(text, 15.sp, C.text, FontWeight.Medium, modifier = Modifier.weight(1f))
            if (onDismiss != null) {
                T("✕", 16.sp, C.muted, FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(horizontal = 10.dp, vertical = 6.dp))
            }
            if (action != null) {
                T(action, 14.sp, Color.Black, FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(C.accent).clickable(onClick = onAction).padding(horizontal = 12.dp, vertical = 8.dp))
            }
        }
    }

    /** Pedales Bluetooth / teclado: funcionan incluso con la pantalla bloqueada en modo anti-toques. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val target = keyTarget ?: return super.dispatchKeyEvent(event)
        val action: () -> Unit = when (event.keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { { player.toggle(target) } }
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_NEXT -> { { player.next() } }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { { player.prev() } }
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) action()
        return true
    }
}
