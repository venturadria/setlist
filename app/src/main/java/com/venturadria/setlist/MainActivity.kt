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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.venturadria.setlist.data.Net
import com.venturadria.setlist.ui.BoloScreen
import com.venturadria.setlist.ui.C
import com.venturadria.setlist.ui.SetlistScreen
import com.venturadria.setlist.ui.SetlistTheme
import com.venturadria.setlist.ui.SettingsScreen
import com.venturadria.setlist.ui.SongEditor
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Bolo : Screen
    data object List : Screen
    data class Edit(val index: Int) : Screen   // -1 = canción nueva
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {

    private val player get() = (application as SetlistApp).player

    // estado de actualizaciones (sobrevive a recomposiciones; la actividad no se recrea al girar)
    private var release by mutableStateOf<Net.Release?>(null)
    private var updateStatus by mutableStateOf<String?>(null)
    private var downloading by mutableStateOf<Float?>(null)
    private var keysActive = true

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(C.bg.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(C.bg.toArgb()),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        setContent {
            SetlistTheme {
                var screen by androidx.compose.runtime.remember { mutableStateOf<Screen>(Screen.Bolo) }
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
                var crashAsk by androidx.compose.runtime.remember { mutableStateOf(com.venturadria.setlist.data.Diag.hasPendingCrash()) }
                if (crashAsk) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { crashAsk = false; com.venturadria.setlist.data.Diag.clearPendingCrash() },
                        containerColor = C.surface,
                        title = { Text("La app se cerró por un error") },
                        text = { Text("¿Enviar el informe? Se abrirá GitHub con el registro ya rellenado; solo tienes que pulsar enviar.") },
                        confirmButton = { androidx.compose.material3.TextButton({ crashAsk = false; com.venturadria.setlist.data.Diag.sendReport(this@MainActivity, "cierre inesperado") }) { Text("Enviar", color = C.accent, fontWeight = FontWeight.Bold) } },
                        dismissButton = { androidx.compose.material3.TextButton({ crashAsk = false; com.venturadria.setlist.data.Diag.clearPendingCrash() }) { Text("Ahora no", color = C.muted) } },
                    )
                }
                androidx.compose.runtime.SideEffect { keysActive = screen == Screen.Bolo }

                BackHandler(enabled = screen != Screen.Bolo) {
                    screen = if (screen is Screen.Edit) Screen.List else Screen.Bolo
                }

                Box(Modifier.fillMaxSize().background(C.bg)) {
                    when (val sc = screen) {
                        Screen.Bolo -> BoloScreen(
                            player,
                            updateBanner = { UpdateBanner(scope) },
                            onOpenList = { screen = Screen.List },
                            onOpenSettings = { screen = Screen.Settings },
                        )
                        Screen.List -> SetlistScreen(player, onBack = { screen = Screen.Bolo }, onEditSong = { screen = Screen.Edit(it) })
                        is Screen.Edit -> {
                            val sl = player.setlist()
                            val settings by player.repo.settings.collectAsState()
                            val song = sl?.songs?.getOrNull(sc.index)
                            SongEditor(
                                initial = song,
                                defaultCountIn = settings.defaultCountIn,
                                onSave = { edited ->
                                    if (sl != null) {
                                        val songs = sl.songs.toMutableList()
                                        val isCurrent = sc.index >= 0 && sc.index == player.state.value.index
                                        if (sc.index in songs.indices) songs[sc.index] = edited else songs.add(edited)
                                        player.repo.update(sl.copy(songs = songs))
                                        player.onDataChanged(restartIfPlaying = isCurrent)
                                    }
                                    screen = Screen.List
                                },
                                onDelete = if (song != null && sl != null) ({
                                    val wasCurrent = sc.index == player.state.value.index
                                    player.repo.update(sl.copy(songs = sl.songs.filterIndexed { i, _ -> i != sc.index }))
                                    if (sc.index < player.state.value.index) player.followSong(sl.songs[player.state.value.index].id)
                                    if (wasCurrent) player.stop()
                                    player.onDataChanged(false)
                                    screen = Screen.List
                                }) else null,
                                onCancel = { screen = Screen.List },
                            )
                        }
                        Screen.Settings -> SettingsScreen(player, onBack = { screen = Screen.Bolo }, onCheckUpdates = { checkUpdates(true) }, updateStatus = updateStatus)
                    }
                }
            }
        }
    }

    @Composable
    private fun UpdateBanner(scope: kotlinx.coroutines.CoroutineScope) {
        val r = release ?: return
        val st by player.state.collectAsState()
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                .background(C.accentDim).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                downloading?.let { "Descargando ${(it * 100).toInt()} %…" } ?: "Versión ${r.version} disponible",
                color = C.text, fontSize = 15.sp, modifier = Modifier.weight(1f),
            )
            if (downloading == null) {
                Text(
                    "ACTUALIZAR", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 14.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(C.accent)
                        .clickable(enabled = !st.playing) {
                            scope.launch {
                                downloading = 0f
                                try {
                                    val f = Net.downloadApk(this@MainActivity, r.apkUrl) { p -> downloading = p }
                                    Net.install(this@MainActivity, f)
                                } catch (e: Exception) {
                                    updateStatus = "Error al descargar: ${e.message}"
                                }
                                downloading = null
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }

    /** Pedales Bluetooth / teclado: funcionan incluso con la pantalla bloqueada en modo anti-toques. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!keysActive) return super.dispatchKeyEvent(event)
        val action = when (event.keyCode) {
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> { -> player.toggle() }
            KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_NEXT -> { -> player.next() }
            KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { -> player.prev() }
            else -> null
        } ?: return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) action()
        return true
    }
}
