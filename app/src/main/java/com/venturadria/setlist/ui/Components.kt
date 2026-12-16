package com.venturadria.setlist.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.Player
import com.venturadria.setlist.R
import com.venturadria.setlist.audio.Position
import com.venturadria.setlist.data.Accent

/** Posición audible actual, refrescada a cada fotograma mientras suena. */
@Composable
fun rememberPosition(player: Player, playing: Boolean): Position? {
    var pos by remember { mutableStateOf<Position?>(null) }
    LaunchedEffect(playing) {
        if (!playing) { pos = null; return@LaunchedEffect }
        while (true) { withFrameNanos { }; pos = player.position() }
    }
    return pos
}

/** Intensidad del destello (1 al caer el tiempo → 0) y si el tiempo actual es fuerte. */
fun flash(pos: Position?, accents: List<Int>): Pair<Float, Boolean> {
    if (pos == null) return 0f to false
    val strong = if (pos.countIn) pos.beat == 0 else accents.getOrNull(pos.beat) == Accent.STRONG
    val muted = !pos.countIn && accents.getOrNull(pos.beat) == Accent.MUTE
    if (muted) return 0f to false
    return (1f - pos.beatPhase * 1.4f).coerceIn(0f, 1f) to strong
}

/** Resplandor radial detrás del BPM que late con el tiempo (ámbar en el acento). */
@Composable
fun PulseGlow(pos: Position?, accents: List<Int>, modifier: Modifier) {
    val (f, strong) = flash(pos, accents)
    Canvas(modifier) {
        if (f <= 0f) return@Canvas
        val c = if (strong) C.accent else C.beat
        val r = size.height * (0.95f + 0.15f * f)
        drawCircle(
            Brush.radialGradient(listOf(c.copy(alpha = (if (strong) 0.42f else 0.18f) * f), Color.Transparent), center, r),
            r, center,
        )
    }
}

/** Fila de tiempos del compás: se ilumina el que suena; el acento en ámbar. */
@Composable
fun BeatIndicator(accents: List<Int>, pos: Position?, height: Dp = 58.dp) {
    val counting = pos?.countIn == true
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(if (accents.size > 8) 4.dp else 7.dp)) {
        accents.forEachIndexed { i, level ->
            val active = pos != null && pos.beat == i && pos.beats == accents.size
            val strong = if (counting) i == 0 else level == Accent.STRONG
            val mute = !counting && level == Accent.MUTE
            val base = when {
                mute -> C.bg
                strong -> C.accentDim
                else -> C.surface2
            }
            val lit = if (strong) C.accent else C.beat
            val fade = if (active && !mute) (1f - pos!!.beatPhase * 0.9f).coerceIn(0f, 1f) else 0f
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp))
                    .background(lerp(base, lit, fade))
                    .border(1.dp, if (strong) C.accent.copy(alpha = 0.55f + 0.45f * fade) else if (fade > 0f) C.beat else C.line, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                T(
                    if (mute) "×" else "${i + 1}",
                    if (accents.size > 8) 15.sp else 21.sp,
                    if (fade > 0.45f) Color.Black else if (mute) C.dim else if (strong) C.accent else C.muted,
                    FontWeight.Bold, display = true,
                )
            }
        }
    }
}

/** Botón PLAY/STOP grande. */
@Composable
fun PlayButton(playing: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val brush = when {
        !enabled -> Brush.verticalGradient(listOf(C.surface2, C.surface2))
        playing -> Brush.verticalGradient(listOf(C.stopHi, C.stop))
        else -> Brush.verticalGradient(listOf(C.accentHi, C.accent))
    }
    Box(
        modifier.clip(RoundedCornerShape(26.dp)).background(brush).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(if (playing) R.drawable.ic_stop else R.drawable.ic_play, if (playing) Color.White else Color.Black, 46.dp)
            Spacer(Modifier.width(4.dp))
            T(if (playing) "STOP" else "PLAY", 34.sp, if (playing) Color.White else Color.Black, FontWeight.ExtraBold, display = true, letterSpacing = 1.sp)
        }
    }
}

enum class Tab(val label: String, val icon: Int) {
    LIVE("Directo", R.drawable.ic_live),
    LIST("Setlist", R.drawable.ic_list),
    METRO("Metrónomo", R.drawable.ic_metronome),
}

@Composable
fun BottomNav(selected: Tab, playingTab: Tab?, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.bg)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.lineSoft))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp)) {
            Tab.entries.forEach { t ->
                val sel = t == selected
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box {
                        Box(
                            Modifier.clip(RoundedCornerShape(50)).background(if (sel) C.accentDim else Color.Transparent)
                                .padding(horizontal = 18.dp, vertical = 4.dp)
                        ) { Ico(t.icon, if (sel) C.accent else C.muted, 22.dp) }
                        if (playingTab == t) {
                            Canvas(Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = 10.dp).width(7.dp).height(7.dp)) {
                                drawCircle(C.ok, size.minDimension / 2, Offset(size.width / 2, size.height / 2))
                            }
                        }
                    }
                    T(t.label, 12.sp, if (sel) C.accent else C.muted, if (sel) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

/** Banda fina de progreso del setlist (una muesca por canción). */
@Composable
fun SetlistProgress(count: Int, index: Int, modifier: Modifier = Modifier) {
    if (count <= 0) return
    Row(modifier.fillMaxWidth().height(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(count) { i ->
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp))
                    .background(if (i < index) C.accent.copy(alpha = 0.45f) else if (i == index) C.accent else C.surface3)
            )
        }
    }
}

/** Interruptor de padding solo para reutilizar en pantallas. */
@Suppress("unused")
@Composable
fun Gap(h: Dp) = Spacer(Modifier.height(h).padding(0.dp))

/**
 * Selector de sonido en rejilla de 2 columnas. Al tocar uno se selecciona y se escucha.
 * Si [defaultSound] no es null, aparece la opción "Por defecto" (para canciones).
 */
@Composable
fun SoundPicker(
    selected: com.venturadria.setlist.data.ClickSound?,
    defaultSound: com.venturadria.setlist.data.ClickSound?,
    onSelect: (com.venturadria.setlist.data.ClickSound?) -> Unit,
    onPreview: (com.venturadria.setlist.data.ClickSound) -> Unit,
) {
    val items: List<com.venturadria.setlist.data.ClickSound?> =
        (if (defaultSound != null) listOf(null) else emptyList<com.venturadria.setlist.data.ClickSound?>()) + com.venturadria.setlist.data.ClickSound.entries
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { snd ->
                    val sel = snd == selected
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                            .background(if (sel) C.accentDim else C.surface)
                            .border(1.dp, if (sel) C.accent else C.line, RoundedCornerShape(14.dp))
                            .clickable { onSelect(snd); onPreview(snd ?: defaultSound!!) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        T(snd?.label ?: "Por defecto", 16.sp, if (sel) C.accent else C.text, FontWeight.Bold, maxLines = 1)
                        T(snd?.desc ?: "Usa el de Ajustes (${defaultSound?.label})", 12.sp, C.muted, maxLines = 1)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
