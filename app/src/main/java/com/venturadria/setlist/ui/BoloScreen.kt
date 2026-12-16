package com.venturadria.setlist.ui

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.Player
import com.venturadria.setlist.R
import com.venturadria.setlist.audio.Position
import com.venturadria.setlist.data.Accent
import com.venturadria.setlist.data.Song
import kotlinx.coroutines.launch

@Composable
fun BoloScreen(
    player: Player,
    updateBanner: @Composable () -> Unit,
    onOpenList: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val st by player.state.collectAsState()
    val setlists by player.repo.setlists.collectAsState()
    val settings by player.repo.settings.collectAsState()
    val sl = setlists.find { it.id == st.setlistId }
    val song = sl?.songs?.getOrNull(st.index)
    val next = sl?.songs?.getOrNull(st.index + 1)
    var locked by remember { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // pantalla siempre encendida en modo bolo
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    // posición del pulso, sincronizada con lo que se OYE (no con lo que se escribe al buffer)
    var pos by remember { mutableStateOf<Position?>(null) }
    LaunchedEffect(st.playing) {
        if (!st.playing) { pos = null; return@LaunchedEffect }
        while (true) { withFrameNanos { }; pos = player.position() }
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // --- cabecera ---
            Row(Modifier.fillMaxWidth().height(60.dp).padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sl?.name ?: "Sin setlist", color = C.muted, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (sl != null && sl.songs.isNotEmpty()) {
                        Text("${st.index + 1} / ${sl.songs.size}", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                }
                IconBtn(R.drawable.ic_notes, { player.repo.updateSettings(settings.copy(showNotes = !settings.showNotes)) }, active = settings.showNotes)
                IconBtn(R.drawable.ic_lock, { locked = true })
                IconBtn(R.drawable.ic_list, onOpenList)
                IconBtn(R.drawable.ic_settings, onOpenSettings)
            }
            updateBanner()

            if (song == null) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        if (sl == null) "No hay ningún setlist.\nCrea uno desde la lista." else "Este setlist está vacío.\nAñade canciones desde la lista.",
                        color = C.muted, fontSize = 18.sp, textAlign = TextAlign.Center,
                    )
                }
                Controls(player, st.playing, st.index, sl?.songs?.size ?: 0, Modifier.padding(16.dp))
            } else if (landscape) {
                Row(Modifier.weight(1f).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1.1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                        SongHeader(song, pos, compact = true)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight().padding(bottom = 12.dp)) {
                        NotesArea(song, settings.showNotes, Modifier.weight(1f))
                        NextPreview(next)
                        Spacer(Modifier.height(8.dp))
                        Controls(player, st.playing, st.index, sl!!.songs.size, Modifier, height = 96)
                    }
                }
            } else {
                Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    SongHeader(song, pos, compact = false)
                    Spacer(Modifier.height(12.dp))
                    NotesArea(song, settings.showNotes, Modifier.weight(1f))
                    NextPreview(next)
                    Spacer(Modifier.height(10.dp))
                    Controls(player, st.playing, st.index, sl!!.songs.size, Modifier.padding(bottom = 12.dp))
                }
            }
        }

        if (locked) LockOverlay { locked = false }
    }
}

@Composable
private fun ColumnScope.SongHeader(song: Song, pos: Position?, compact: Boolean) {
    val titleSize = when {
        song.title.length > 34 -> if (compact) 26.sp else 30.sp
        song.title.length > 20 -> if (compact) 30.sp else 36.sp
        else -> if (compact) 36.sp else 44.sp
    }
    Text(song.title, color = C.text, fontSize = titleSize, lineHeight = titleSize * 1.08f, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(song.bpmLabel, color = C.text, fontSize = if (compact) 96.sp else 120.sp, lineHeight = if (compact) 96.sp else 120.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.padding(bottom = if (compact) 14.dp else 20.dp)) {
            Text("BPM", color = C.muted, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(song.timeSignature, color = C.accent, fontSize = 30.sp, fontWeight = FontWeight.Black)
        }
    }
    Text(
        listOf(subdivisionLabel(song.subdivision)).joinToString("  ·  "),
        color = C.muted, fontSize = 17.sp, fontWeight = FontWeight.Medium,
    )
    Spacer(Modifier.height(14.dp))
    BeatIndicator(song, pos)
}

@Composable
private fun BeatIndicator(song: Song, pos: Position?) {
    val accents = song.safeAccents()
    val counting = pos?.countIn == true
    Column {
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            accents.forEachIndexed { i, level ->
                val active = pos != null && pos.beat == i
                val strong = if (counting) i == 0 else level == Accent.STRONG
                val base = when {
                    !counting && level == Accent.MUTE -> C.surface
                    strong -> C.accentDim
                    else -> C.surface2
                }
                val lit = if (strong) C.accent else C.beat
                val fade = if (active) (1f - pos!!.beatPhase * 0.85f).coerceIn(0f, 1f) else 0f
                val color = androidx.compose.ui.graphics.lerp(base, lit, fade)
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(color)
                        .border(1.dp, if (strong) C.accent.copy(alpha = 0.5f) else C.line, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "${i + 1}",
                        color = if (fade > 0.5f) Color.Black else if (level == Accent.MUTE && !counting) C.dim else C.muted,
                        fontSize = if (accents.size > 8) 14.sp else 20.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.CenterStart) {
            when {
                counting -> Text("CUENTA · faltan ${pos!!.countInBarsLeft}", color = C.accent, fontSize = 18.sp, fontWeight = FontWeight.Black)
                pos != null -> Text("Compás ${pos.bar + 1}", color = C.muted, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun NotesArea(song: Song, show: Boolean, modifier: Modifier) {
    if (show && song.notes.isNotBlank()) {
        Box(
            modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(14.dp))
                .verticalScroll(rememberScrollState()).padding(14.dp)
        ) {
            Text(song.notes, color = C.text, fontSize = 21.sp, lineHeight = 28.sp)
        }
    } else Spacer(modifier)
}

@Composable
private fun NextPreview(next: Song?) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("SIGUIENTE", color = C.dim, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(10.dp))
        if (next != null) {
            Text(next.title, color = C.muted, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("${next.bpmLabel} BPM", color = C.muted, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        } else {
            Text("— fin del setlist —", color = C.dim, fontSize = 16.sp)
        }
    }
}

@Composable
private fun Controls(player: Player, playing: Boolean, index: Int, count: Int, modifier: Modifier, height: Int = 120) {
    Row(modifier.fillMaxWidth().height(height.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NavButton(R.drawable.ic_prev, enabled = index > 0, modifier = Modifier.weight(0.8f)) { player.prev() }
        Box(
            Modifier.weight(1.5f).fillMaxHeight().clip(RoundedCornerShape(22.dp))
                .background(if (playing) C.stop else C.accent)
                .clickable(enabled = count > 0) { player.toggle() },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ico(if (playing) R.drawable.ic_stop else R.drawable.ic_play, if (playing) Color.White else Color.Black, 48.dp)
                Spacer(Modifier.width(6.dp))
                Text(if (playing) "STOP" else "PLAY", color = if (playing) Color.White else Color.Black, fontSize = 28.sp, fontWeight = FontWeight.Black)
            }
        }
        NavButton(R.drawable.ic_next, enabled = index < count - 1, modifier = Modifier.weight(0.8f)) { player.next() }
    }
}

@Composable
private fun NavButton(icon: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxHeight().clip(RoundedCornerShape(22.dp)).background(C.surface2)
            .border(1.dp, C.line, RoundedCornerShape(22.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, if (enabled) C.text else C.dim, 44.dp) }
}

/** Bloqueo anti-toques: mantener pulsado 1,2 s en cualquier sitio para desbloquear. */
@Composable
private fun LockOverlay(onUnlock: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        progress.animateTo(1f, tween(1200, easing = LinearEasing))
                        onUnlock()
                    }
                    tryAwaitRelease()
                    job.cancel()
                    scope.launch { progress.snapTo(0f) }
                })
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            Modifier.navigationBarsPadding().padding(bottom = 150.dp).clip(RoundedCornerShape(30.dp)).background(C.surface2)
                .border(1.dp, C.line, RoundedCornerShape(30.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(34.dp)) {
                    drawArc(C.line, 0f, 360f, false, style = Stroke(4.dp.toPx()))
                    drawArc(C.accent, -90f, 360f * progress.value, false, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round))
                }
                Ico(R.drawable.ic_lock, C.accent, 16.dp)
            }
            Spacer(Modifier.width(12.dp))
            Text("Bloqueado · mantén pulsado para desbloquear", color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
    }
}

