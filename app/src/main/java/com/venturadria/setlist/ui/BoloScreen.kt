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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.Player
import com.venturadria.setlist.R
import com.venturadria.setlist.Source
import com.venturadria.setlist.audio.Position
import com.venturadria.setlist.data.Song
import kotlinx.coroutines.launch

@Composable
fun BoloScreen(
    player: Player,
    banner: @Composable () -> Unit,
    locked: Boolean,
    onLock: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onFullEditor: (Int) -> Unit,
) {
    val st by player.state.collectAsState()
    val setlists by player.repo.setlists.collectAsState()
    val settings by player.repo.settings.collectAsState()
    val sl = setlists.find { it.id == st.setlistId }
    val song = sl?.songs?.getOrNull(st.index)
    val next = sl?.songs?.getOrNull(st.index + 1)
    val playing = st.playing && st.source == Source.SETLIST
    var quickEdit by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var notesFocus by remember { mutableStateOf(player.repo.notesFocus) }
    val setFocus: (Boolean) -> Unit = { on ->
        notesFocus = on
        player.repo.notesFocus = on
        if (on && !settings.showNotes) player.repo.updateSettings(settings.copy(showNotes = true))
    }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // pantalla siempre encendida en modo directo
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val pos = rememberPosition(player, playing)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // --- cabecera ---
            Row(Modifier.fillMaxWidth().height(62.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).clickable(enabled = sl != null && sl.songs.isNotEmpty()) { picker = true },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Overline(sl?.name ?: "Sin setlist", C.muted)
                        if (sl != null && sl.songs.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.Bottom) {
                                T("${st.index + 1}", 26.sp, C.text, FontWeight.ExtraBold, display = true)
                                T(" / ${sl.songs.size}", 18.sp, C.dim, FontWeight.Bold, display = true, modifier = Modifier.padding(bottom = 2.dp))
                            }
                        }
                    }
                    if (sl != null && sl.songs.isNotEmpty()) Ico(R.drawable.ic_expand, C.muted, 26.dp)
                }
                IconBtn(R.drawable.ic_notes, {
                    val show = !settings.showNotes
                    player.repo.updateSettings(settings.copy(showNotes = show))
                    if (!show && notesFocus) setFocus(false)
                }, active = settings.showNotes)
                IconBtn(R.drawable.ic_lock, { onLock(true) })
                IconBtn(R.drawable.ic_settings, onOpenSettings)
            }
            if (sl != null) SetlistProgress(sl.songs.size, st.index, Modifier.padding(horizontal = 18.dp).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { if (sl.songs.isNotEmpty()) picker = true })
            banner()

            if (song == null) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    T(
                        if (sl == null) "No hay ningún setlist.\nCréalo en la pestaña Setlist." else "Este setlist está vacío.\nAñade canciones en la pestaña Setlist.",
                        18.sp, C.muted, align = TextAlign.Center,
                    )
                }
            } else if (notesFocus && landscape) {
                // notas en grande (horizontal): metrónomo compacto a la izquierda, notas a la derecha
                Row(Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(0.8f).fillMaxHeight()) {
                        MiniHero(song) { quickEdit = true }
                        Spacer(Modifier.height(10.dp))
                        BeatIndicator(song.safeAccents(), pos, 40.dp)
                        Spacer(Modifier.weight(1f))
                        NextPreview(next) { picker = true }
                        Spacer(Modifier.height(8.dp))
                        Controls(player, playing, st.index, sl!!.songs.size, Modifier.height(80.dp))
                    }
                    NotesArea(song, true, Modifier.weight(1.3f).fillMaxHeight(), big = true, focus = true, onFocus = setFocus)
                }
            } else if (notesFocus) {
                // notas en grande (vertical): franja con título/BPM/compás + tiempos, notas ocupando casi todo
                Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
                    Spacer(Modifier.height(10.dp))
                    MiniHero(song) { quickEdit = true }
                    Spacer(Modifier.height(10.dp))
                    BeatIndicator(song.safeAccents(), pos, 34.dp)
                    Spacer(Modifier.height(10.dp))
                    NotesArea(song, true, Modifier.weight(1f), big = true, focus = true, onFocus = setFocus)
                    NextPreview(next) { picker = true }
                    Spacer(Modifier.height(10.dp))
                    Controls(player, playing, st.index, sl!!.songs.size, Modifier.height(84.dp))
                    Spacer(Modifier.height(12.dp))
                }
            } else if (landscape) {
                Row(Modifier.weight(1f).padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column(Modifier.weight(1.1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
                        Hero(song, pos, compact = true) { quickEdit = true }
                        Spacer(Modifier.height(10.dp))
                        BeatIndicator(song.safeAccents(), pos, 50.dp)
                        CountLine(pos)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        NotesArea(song, settings.showNotes, Modifier.weight(1f), onFocus = setFocus)
                        NextPreview(next) { picker = true }
                        Spacer(Modifier.height(8.dp))
                        Controls(player, playing, st.index, sl!!.songs.size, Modifier.height(92.dp))
                    }
                }
            } else {
                Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
                    Spacer(Modifier.height(10.dp))
                    Hero(song, pos, compact = false) { quickEdit = true }
                    Spacer(Modifier.height(12.dp))
                    BeatIndicator(song.safeAccents(), pos)
                    CountLine(pos)
                    NotesArea(song, settings.showNotes, Modifier.weight(1f), onFocus = setFocus)
                    NextPreview(next) { picker = true }
                    Spacer(Modifier.height(10.dp))
                    Controls(player, playing, st.index, sl!!.songs.size, Modifier.height(112.dp))
                    Spacer(Modifier.height(12.dp))
                }
            }
        }

    }

    if (picker && sl != null && sl.songs.isNotEmpty()) {
        SongPickerSheet(
            setlist = sl,
            current = st.index,
            // igual que el botón "siguiente": carga la canción y arranca solo si está activado el autoplay
            onPick = { i -> picker = false; if (i != st.index) player.load(i, autoStart = settings.autoPlay) },
            onDismiss = { picker = false },
        )
    }

    if (quickEdit && song != null) {
        QuickEditSheet(
            song = song,
            defaultCountIn = settings.defaultCountIn,
            defaultSound = settings.sound,
            onChange = { player.saveSong(st.index, it) },
            onPreview = { player.preview(it) },
            onFullEditor = { quickEdit = false; onFullEditor(st.index) },
            onDismiss = { quickEdit = false },
        )
    }
}

/** Título + BPM gigante con resplandor que late. Tocar abre la edición rápida. */
@Composable
private fun Hero(song: Song, pos: Position?, compact: Boolean, onEdit: () -> Unit) {
    val accents = song.safeAccents()
    val titleSize = when {
        song.title.length > 30 -> if (compact) 28.sp else 32.sp
        song.title.length > 18 -> if (compact) 32.sp else 38.sp
        else -> if (compact) 38.sp else 46.sp
    }
    Column(
        Modifier.fillMaxWidth().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onEdit)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            T(song.title, titleSize, C.text, FontWeight.Bold, display = true, maxLines = 2, lineHeight = titleSize * 1.02f, modifier = Modifier.weight(1f))
            Box(Modifier.padding(top = 6.dp).size(34.dp).clip(RoundedCornerShape(10.dp)).background(C.surface2), contentAlignment = Alignment.Center) {
                Ico(R.drawable.ic_tune, C.muted, 18.dp)
            }
        }
        Box(contentAlignment = Alignment.CenterStart) {
            PulseGlow(pos, accents, Modifier.matchParentSize())
            Row(verticalAlignment = Alignment.Bottom) {
                T(song.bpmLabel, if (compact) 118.sp else 156.sp, C.text, FontWeight.ExtraBold, display = true, trim = true)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.padding(bottom = 4.dp)) {
                    T("BPM", 18.sp, C.muted, FontWeight.Bold, letterSpacing = 1.sp)
                    T(song.timeSignature, 44.sp, C.accent, FontWeight.ExtraBold, display = true, trim = true)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(subdivisionLabel(song.subdivision))
            Chip(tempoName(song.bpm), C.dim)
        }
    }
}

@Composable
private fun CountLine(pos: Position?) {
    Box(Modifier.fillMaxWidth().height(34.dp), contentAlignment = Alignment.CenterStart) {
        when {
            pos?.countIn == true -> T("CUENTA · ${pos.countInBarsLeft} ${if (pos.countInBarsLeft == 1) "compás" else "compases"}", 18.sp, C.accent, FontWeight.ExtraBold, display = true, letterSpacing = 1.sp)
            pos != null -> T("Compás ${pos.bar + 1}", 16.sp, C.muted, FontWeight.SemiBold)
        }
    }
}

/** Notas con los títulos de sección (líneas en MAYÚSCULAS) y los avisos ⚠ en ámbar, para leerlas de un vistazo. */
private fun notesText(notes: String) = androidx.compose.ui.text.buildAnnotatedString {
    notes.lines().forEachIndexed { i, line ->
        if (i > 0) append('\n')
        val t = line.trim()
        val letters = t.filter { it.isLetter() }
        val header = t.startsWith("⚠") ||
            (!t.startsWith("•") && letters.length >= 3 && letters == letters.uppercase() && t.length <= 48)
        if (header) withStyle(androidx.compose.ui.text.SpanStyle(color = C.accent, fontWeight = FontWeight.Bold)) { append(line) }
        else append(line)
    }
}

/** Franja compacta para el modo notas en grande: título, BPM y compás. Tocar abre la edición rápida. */
@Composable
private fun MiniHero(song: Song, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClick = onEdit),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val titleSize = if (song.title.length > 24) 24.sp else 30.sp
        T(song.title, titleSize, C.text, FontWeight.Bold, display = true, maxLines = 2, lineHeight = titleSize * 1.05f, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        T(song.bpmLabel, 54.sp, C.text, FontWeight.ExtraBold, display = true, trim = true)
        Spacer(Modifier.width(6.dp))
        Column {
            T("BPM", 13.sp, C.muted, FontWeight.Bold, letterSpacing = 1.sp)
            T(song.timeSignature, 24.sp, C.accent, FontWeight.ExtraBold, display = true, trim = true)
        }
    }
}

@Composable
private fun NotesArea(
    song: Song, show: Boolean, modifier: Modifier,
    big: Boolean = false, focus: Boolean = false, onFocus: (Boolean) -> Unit = {},
) {
    if (show && (song.notes.isNotBlank() || focus)) {
        // la posición del scroll vuelve arriba al cambiar de canción
        val scroll = androidx.compose.runtime.key(song.id) { rememberScrollState() }
        Box(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(18.dp))) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, top = 14.dp, bottom = 16.dp, end = 52.dp)) {
                if (song.notes.isBlank()) T("Esta canción no tiene notas.", 20.sp, C.dim)
                else androidx.compose.material3.Text(
                    notesText(song.notes), color = C.text, fontFamily = F.text,
                    fontSize = if (big) 24.sp else 21.sp, lineHeight = if (big) 33.sp else 29.sp,
                )
            }
            // botón para pasar a notas en grande / volver
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(42.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (focus) C.accentDim else C.surface2).clickable { onFocus(!focus) },
                contentAlignment = Alignment.Center,
            ) { Ico(if (focus) R.drawable.ic_fullscreen_exit else R.drawable.ic_fullscreen, if (focus) C.accent else C.muted, 24.dp) }
        }
    } else Spacer(modifier)
}

@Composable
private fun NextPreview(next: Song?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.lineSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Overline("Siguiente")
        Spacer(Modifier.width(12.dp))
        if (next != null) {
            T(next.title, 18.sp, C.text, FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            T("${next.bpmLabel}", 22.sp, C.accent, FontWeight.ExtraBold, display = true)
            T(" BPM", 13.sp, C.dim, FontWeight.Bold)
        } else {
            T("Fin del setlist", 16.sp, C.dim)
        }
    }
}

@Composable
private fun Controls(player: Player, playing: Boolean, index: Int, count: Int, modifier: Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NavButton(R.drawable.ic_prev, enabled = index > 0, modifier = Modifier.weight(0.75f)) { player.prev() }
        PlayButton(playing, count > 0, Modifier.weight(1.6f).fillMaxHeight()) { player.toggle(Source.SETLIST) }
        NavButton(R.drawable.ic_next, enabled = index < count - 1, modifier = Modifier.weight(0.75f)) { player.next() }
    }
}

@Composable
private fun NavButton(icon: Int, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.fillMaxHeight().clip(RoundedCornerShape(26.dp))
            .background(Brush.verticalGradient(listOf(C.surface3, C.surface2)))
            .border(1.dp, C.line, RoundedCornerShape(26.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, if (enabled) C.text else C.dim, 44.dp) }
}

/** Bloqueo anti-toques: mantener pulsado 1,2 s en cualquier sitio para desbloquear. */
@Composable
fun LockOverlay(onUnlock: () -> Unit) {
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.30f))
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
        contentAlignment = Alignment.TopCenter,
    ) {
        Row(
            Modifier.statusBarsPadding().padding(top = 70.dp).clip(RoundedCornerShape(30.dp)).background(C.surface2)
                .border(1.dp, C.accent.copy(alpha = 0.4f), RoundedCornerShape(30.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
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
            T("Bloqueado · mantén pulsado para desbloquear", 15.sp, C.text, FontWeight.SemiBold)
        }
    }
}
