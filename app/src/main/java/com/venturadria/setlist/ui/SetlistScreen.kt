package com.venturadria.setlist.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.venturadria.setlist.Player
import com.venturadria.setlist.R
import com.venturadria.setlist.data.Net
import com.venturadria.setlist.data.Setlist
import com.venturadria.setlist.data.SyncInfo
import kotlinx.coroutines.launch

@Composable
fun SetlistScreen(player: Player, onBack: () -> Unit, onEditSong: (Int) -> Unit) {
    val ctx = LocalContext.current
    val repo = player.repo
    val st by player.state.collectAsState()
    val setlists by repo.setlists.collectAsState()
    val sl = setlists.find { it.id == st.setlistId }
    val scope = rememberCoroutineScope()

    var pickerOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var editMeta by remember { mutableStateOf<Setlist?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var syncing by remember { mutableStateOf(false) }
    var syncReport by remember { mutableStateOf<List<String>?>(null) }

    fun sync() {
        if (syncing) return
        syncing = true
        scope.launch {
            val app = ctx.applicationContext as com.venturadria.setlist.SetlistApp
            if (repo.syncEnabled) {
                app.sync.runOnce()
                val st = app.sync.status.value
                syncReport = listOf(when (st.phase) {
                    com.venturadria.setlist.SyncManager.Phase.OK -> "Todo sincronizado con tus otros móviles."
                    com.venturadria.setlist.SyncManager.Phase.WAITING_UNIFY -> "Tu copia está subida; falta unificar los datos de los móviles."
                    else -> st.message ?: "No se ha podido sincronizar."
                })
                syncing = false
                return@launch
            }
            syncReport = try {
                val files = Net.fetchSetlists(repo.knownShas())
                repo.applyRemote(files).also { player.onDataChanged() }
            } catch (e: Exception) {
                listOf("No se ha podido sincronizar (${e.message ?: "sin conexión"}).", "Todo lo que tienes en el móvil sigue intacto.")
            }
            syncing = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            title = sl?.name ?: "Setlists",
            subtitle = sl?.let { listOf(it.band, it.date, "${it.songs.size} canciones").filter(String::isNotBlank).joinToString(" · ") },
            onBack = null,
        ) {
            Box {
                IconBtn(R.drawable.ic_expand, { pickerOpen = true })
                DropdownMenu(pickerOpen, { pickerOpen = false }, containerColor = C.surface2) {
                    setlists.forEach { s ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(s.name, color = if (s.id == sl?.id) C.accent else C.text, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                                    val sub = listOf(s.band, "${s.songs.size} canciones", if (s.sync.dirty) "cambios en el móvil" else "").filter(String::isNotBlank)
                                    Text(sub.joinToString(" · "), color = C.muted, fontSize = 13.sp)
                                }
                            },
                            onClick = { pickerOpen = false; player.selectSetlist(s.id) },
                        )
                    }
                    HorizontalDivider(color = C.line)
                    DropdownMenuItem(text = { Text("＋ Nuevo setlist", color = C.accent, fontWeight = FontWeight.Bold) }, onClick = {
                        pickerOpen = false; editMeta = Setlist(name = "")
                    })
                }
            }
            if (syncing) Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = C.accent, strokeWidth = 3.dp) }
            else IconBtn(R.drawable.ic_sync, { sync() })
            Box {
                IconBtn(R.drawable.ic_more, { menuOpen = true })
                DropdownMenu(menuOpen, { menuOpen = false }, containerColor = C.surface2) {
                    if (sl != null) {
                        DropdownMenuItem(text = { Text("Editar nombre / grupo / fecha") }, onClick = { menuOpen = false; editMeta = sl })
                        DropdownMenuItem(text = { Text("Duplicar setlist") }, onClick = {
                            menuOpen = false
                            val copy = sl.copy(id = java.util.UUID.randomUUID().toString(), name = "${sl.name} (copia)", sync = SyncInfo(),
                                songs = sl.songs.map { it.copy(id = java.util.UUID.randomUUID().toString()) })
                            repo.update(copy); player.selectSetlist(copy.id)
                        })
                        DropdownMenuItem(text = { Text("Compartir (JSON)") }, onClick = {
                            menuOpen = false
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_SUBJECT, sl.name)
                                .putExtra(Intent.EXTRA_TEXT, sl.toRepoJson().toString(2)), "Compartir setlist"))
                        })
                        DropdownMenuItem(text = { Text("Eliminar setlist", color = C.stop) }, onClick = { menuOpen = false; confirmDelete = true })
                    }
                    DropdownMenuItem(text = { Text("Sincronizar con GitHub") }, onClick = { menuOpen = false; sync() })
                }
            }
        }

        if (sl == null) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton({ editMeta = Setlist(name = "") }) { Text("＋ Crear setlist", color = C.accent, fontSize = 18.sp) }
            }
        } else {
            SongList(player, sl, st.index, onEditSong, onBack, Modifier.weight(1f))
        }
    }

    // ---- diálogos ----
    editMeta?.let { m ->
        var name by remember(m.id) { mutableStateOf(m.name) }
        var band by remember(m.id) { mutableStateOf(m.band) }
        var date by remember(m.id) { mutableStateOf(m.date) }
        val isNew = setlists.none { it.id == m.id }
        AlertDialog(
            onDismissRequest = { editMeta = null },
            containerColor = C.surface,
            title = { Text(if (isNew) "Nuevo setlist" else "Editar setlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nombre (ej. Sala Apolo 20/12)") }, singleLine = true)
                    OutlinedTextField(band, { band = it }, label = { Text("Grupo") }, singleLine = true)
                    OutlinedTextField(date, { date = it }, label = { Text("Fecha (opcional)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton({
                    val s = m.copy(name = name.ifBlank { "Setlist" }, band = band.trim(), date = date.trim())
                    repo.update(s)
                    if (isNew) player.selectSetlist(s.id)
                    editMeta = null
                }) { Text("Guardar", color = C.accent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton({ editMeta = null }) { Text("Cancelar", color = C.muted) } },
        )
    }

    if (confirmDelete && sl != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = C.surface,
            title = { Text("¿Eliminar \"${sl.name}\"?") },
            text = { Text("Se borra del móvil. Si viene de GitHub, no volverá a bajarse hasta que cambie allí.") },
            confirmButton = {
                TextButton({
                    confirmDelete = false
                    repo.delete(sl.id)
                    player.onDataChanged()
                    repo.setlists.value.firstOrNull()?.let { player.selectSetlist(it.id) }
                }) { Text("Eliminar", color = C.stop, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar", color = C.muted) } },
        )
    }

    syncReport?.let { lines ->
        AlertDialog(
            onDismissRequest = { syncReport = null },
            containerColor = C.surface,
            title = { Text("Sincronización") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { lines.forEach { Text(it, color = if (it.startsWith("⚠")) C.accent else C.text) } } },
            confirmButton = { TextButton({ syncReport = null }) { Text("OK", color = C.accent) } },
        )
    }
}

@Composable
private fun SongList(player: Player, sl: Setlist, current: Int, onEditSong: (Int) -> Unit, onBack: () -> Unit, modifier: Modifier) {
    val items = remember(sl.id, sl.songs) { sl.songs.toMutableStateList() }
    var dragKey by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val listState = rememberLazyListState()

    fun commit() {
        if (items.map { it.id } != sl.songs.map { it.id }) {
            val currentId = sl.songs.getOrNull(current)?.id
            player.repo.update(sl.copy(songs = items.toList()))
            currentId?.let { player.followSong(it) }
        }
        dragKey = null
        dragOffset = 0f
    }

    LazyColumn(modifier.fillMaxWidth(), state = listState, contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 24.dp)) {
        itemsIndexed(items, key = { _, s -> s.id }) { i, song ->
            val dragging = song.id == dragKey
            val isCurrent = sl.songs.getOrNull(current)?.id == song.id
            Row(
                Modifier
                    .zIndex(if (dragging) 1f else 0f)
                    .graphicsLayer { translationY = if (dragging) dragOffset else 0f; if (dragging) { scaleX = 1.02f; scaleY = 1.02f } }
                    .padding(vertical = 4.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (dragging) C.surface2 else if (isCurrent) C.accentDim else C.surface)
                    .border(1.dp, if (isCurrent) C.accent.copy(alpha = 0.6f) else C.line, RoundedCornerShape(14.dp))
                    .clickable {
                        player.load(i, autoStart = false)
                        onBack()
                    }
                    .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // asa para arrastrar
                Box(
                    Modifier.size(48.dp).pointerInput(song.id) {
                        detectDragGestures(
                            onDragStart = { dragKey = song.id; dragOffset = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                val info = listState.layoutInfo.visibleItemsInfo
                                val cur = info.firstOrNull { it.key == dragKey } ?: return@detectDragGestures
                                val center = cur.offset + dragOffset + cur.size / 2f
                                val target = info.firstOrNull { it.key != dragKey && center > it.offset && center < it.offset + it.size }
                                if (target != null) {
                                    val from = items.indexOfFirst { it.id == dragKey }
                                    if (from >= 0) {
                                        items.add(target.index, items.removeAt(from))
                                        dragOffset += (cur.offset - target.offset)
                                    }
                                }
                            },
                            onDragEnd = { commit() },
                            onDragCancel = { commit() },
                        )
                    },
                    contentAlignment = Alignment.Center,
                ) { Ico(R.drawable.ic_drag, C.dim, 26.dp) }
                Text("${i + 1}", color = if (isCurrent) C.accent else C.muted, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(30.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, color = C.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val extra = listOfNotNull(
                        song.timeSignature,
                        if (song.subdivision > 1) subdivisionLabel(song.subdivision) else null,
                        if (song.notes.isNotBlank()) "notas" else null,
                    )
                    Text(extra.joinToString(" · "), color = C.muted, fontSize = 14.sp, maxLines = 1)
                }
                T(song.bpmLabel, 28.sp, if (isCurrent) C.accent else C.text, FontWeight.ExtraBold, display = true)
                Spacer(Modifier.width(4.dp))
                IconBtn(R.drawable.ic_edit, { onEditSong(i) }, tint = C.muted, size = 48.dp)
            }
        }
        item(key = "add") {
            Box(
                Modifier.padding(top = 10.dp).fillMaxWidth().height(60.dp).clip(RoundedCornerShape(14.dp))
                    .border(1.dp, C.line, RoundedCornerShape(14.dp)).clickable { onEditSong(-1) },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Ico(R.drawable.ic_add, C.accent)
                    Spacer(Modifier.width(8.dp))
                    Text("Añadir canción", color = C.accent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        item(key = "pad") { Spacer(Modifier.navigationBarsPadding()) }
    }
}

