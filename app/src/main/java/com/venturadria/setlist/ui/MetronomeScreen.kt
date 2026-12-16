package com.venturadria.setlist.ui

import android.content.res.Configuration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.Player
import com.venturadria.setlist.R
import com.venturadria.setlist.Source
import com.venturadria.setlist.data.Song
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MIN_BPM = 20.0
private const val MAX_BPM = 300.0

/** Metrónomo libre: sin setlist, tempo a mano. Todo cambio entra en vivo sin cortar. */
@Composable
fun MetronomeScreen(player: Player, onOpenSettings: () -> Unit) {
    val st by player.state.collectAsState()
    val song by player.free.collectAsState()
    val playing = st.playing && st.source == Source.FREE
    val pos = rememberPosition(player, playing)
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun set(s: Song) = player.updateFree(s)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(62.dp).padding(start = 18.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Overline("Modo libre", C.muted)
                T("Metrónomo", 26.sp, C.text, FontWeight.Bold, display = true)
            }
            IconBtn(R.drawable.ic_settings, onOpenSettings)
        }

        if (landscape) {
            Row(Modifier.weight(1f).padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Dial(song, pos, Modifier.fillMaxHeight().aspectRatio(1f)) { set(song.copy(bpm = it)) }
                }
                Column(Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spacer(Modifier.height(4.dp))
                    Controls(player, song, ::set)
                    PlayButton(playing, true, Modifier.fillMaxWidth().height(84.dp)) { player.toggle(Source.FREE) }
                    Spacer(Modifier.height(8.dp))
                }
            }
        } else {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Dial(song, pos, Modifier.widthIn(max = 340.dp).fillMaxWidth(0.86f).aspectRatio(1f)) { set(song.copy(bpm = it)) }
                BeatIndicator(song.safeAccents(), pos, 44.dp)
                Controls(player, song, ::set)
                Spacer(Modifier.height(2.dp))
            }
            PlayButton(playing, true, Modifier.padding(horizontal = 18.dp, vertical = 12.dp).fillMaxWidth().height(96.dp)) { player.toggle(Source.FREE) }
        }
    }
}

@Composable
private fun Controls(player: Player, song: Song, set: (Song) -> Unit) {
    BpmNudgeRow(song.bpm, { set(song.copy(bpm = it.coerceIn(MIN_BPM, MAX_BPM))) })
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StepBtn("−", Modifier.width(52.dp)) { if (song.beats > 1) set(withBeats(song, song.beats - 1)) }
        T(song.timeSignature, 30.sp, C.accent, FontWeight.ExtraBold, display = true, modifier = Modifier.width(64.dp), align = TextAlign.Center)
        StepBtn("+", Modifier.width(52.dp)) { if (song.beats < 16) set(withBeats(song, song.beats + 1)) }
        Segmented(listOf(1 to "♩", 2 to "♫", 3 to "3", 4 to "♬"), song.subdivision, { set(song.copy(subdivision = it)) }, Modifier.weight(1f))
    }
    Overline("Acentos · toca para cambiar", modifier = Modifier.padding(top = 6.dp))
    AccentRow(song.safeAccents(), { set(song.copy(accents = it)) })
    Overline("Sonido · toca para escucharlo", modifier = Modifier.padding(top = 6.dp))
    SoundPicker(song.sound, player.repo.settings.value.sound, { set(song.copy(sound = it)) }, { player.preview(it) })
}

/**
 * Rueda de tempo: arrastra en círculo para subir/bajar (≈3° por BPM). Arco ámbar = tempo dentro del rango,
 * punto que gira con cada tiempo, número enorme en el centro.
 */
@Composable
private fun Dial(song: Song, pos: com.venturadria.setlist.audio.Position?, modifier: Modifier, onBpm: (Double) -> Unit) {
    val current by rememberUpdatedState(song.bpm)
    val change by rememberUpdatedState(onBpm)
    var acc by remember { mutableFloatStateOf(0f) }
    val (f, strong) = flash(pos, song.safeAccents())

    Box(
        modifier.pointerInput(Unit) {
            var last = 0f
            var base = 0
            detectDragGestures(
                onDragStart = { o -> last = angle(o, size.width / 2f, size.height / 2f); acc = 0f; base = current.roundToInt() },
                onDrag = { change2, _ ->
                    change2.consume()
                    val a = angle(change2.position, size.width / 2f, size.height / 2f)
                    var d = a - last
                    if (d > 180f) d -= 360f
                    if (d < -180f) d += 360f
                    last = a
                    acc += d / 3f
                    val steps = acc.toInt()
                    if (steps != 0) {
                        acc -= steps
                        base = (base + steps).coerceIn(MIN_BPM.toInt(), MAX_BPM.toInt())
                        change(base.toDouble())
                    }
                },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = size.minDimension * 0.055f
            val r = size.minDimension / 2f - stroke
            val tl = Offset(center.x - r, center.y - r)
            val sz = Size(r * 2, r * 2)
            // resplandor del pulso
            if (f > 0f) {
                val c = if (strong) C.accent else C.beat
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = (if (strong) 0.35f else 0.14f) * f), c.copy(alpha = 0f)), center, r * 1.05f), r * 1.05f, center)
            }
            // pista + progreso (de 135° a 405°)
            drawArc(C.surface3, 135f, 270f, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            val frac = ((song.bpm - MIN_BPM) / (MAX_BPM - MIN_BPM)).toFloat().coerceIn(0f, 1f)
            drawArc(Brush.sweepGradient(listOf(C.accent, C.accentHi, C.accent), center), 135f, 270f * frac, false, tl, sz, style = Stroke(stroke, cap = StrokeCap.Round))
            // marcas
            for (i in 0..27) {
                val ang = (135f + i * 10f) * PI.toFloat() / 180f
                val r1 = r - stroke * 1.4f
                val r2 = r1 - if (i % 3 == 0) stroke * 0.9f else stroke * 0.45f
                drawLine(C.line, Offset(center.x + r1 * cos(ang), center.y + r1 * sin(ang)), Offset(center.x + r2 * cos(ang), center.y + r2 * sin(ang)), 2.dp.toPx())
            }
            // mando
            val ka = (135f + 270f * frac) * PI.toFloat() / 180f
            drawCircle(C.text, stroke * 0.75f, Offset(center.x + r * cos(ka), center.y + r * sin(ka)))
            // punto de pulso girando con el compás
            if (pos != null && pos.beats > 0) {
                val beatAng = ((pos.beat + pos.beatPhase) / pos.beats * 360f - 90f) * PI.toFloat() / 180f
                val rr = r - stroke * 3.2f
                drawCircle(if (strong) C.accent else C.beat, stroke * 0.35f, Offset(center.x + rr * cos(beatAng), center.y + rr * sin(beatAng)))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(song.bpmLabel, 96.sp, C.text, FontWeight.ExtraBold, display = true, trim = true)
            T("BPM · ${tempoName(song.bpm).uppercase()}", 15.sp, C.muted, FontWeight.Bold, letterSpacing = 1.4.sp)
        }
    }
}

private fun angle(p: Offset, cx: Float, cy: Float): Float =
    (atan2(p.y - cy, p.x - cx) * 180f / PI.toFloat())
