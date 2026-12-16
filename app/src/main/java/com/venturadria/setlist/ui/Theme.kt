package com.venturadria.setlist.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.R
import kotlin.math.roundToInt

object C {
    val bg = Color(0xFF08090B)
    val bgTop = Color(0xFF12151B)
    val surface = Color(0xFF13161B)
    val surface2 = Color(0xFF1B1F26)
    val surface3 = Color(0xFF242932)
    val line = Color(0xFF262B34)
    val lineSoft = Color(0xFF1C2028)
    val text = Color(0xFFF4F5F7)
    val muted = Color(0xFF9097A3)
    val dim = Color(0xFF5B616C)
    val accent = Color(0xFFFFB21E)     // tiempo fuerte / acento / acción principal
    val accentHi = Color(0xFFFFD36B)
    val accentDim = Color(0xFF3A2A0C)
    val beat = Color(0xFFE9EDF3)
    val stop = Color(0xFFFF4D57)
    val stopHi = Color(0xFFFF7A82)
    val ok = Color(0xFF3DD68C)
}

/** Barlow para texto, Barlow Condensed para números y titulares (legible desde lejos). */
object F {
    val text = FontFamily(
        Font(R.font.barlow_regular, FontWeight.Normal),
        Font(R.font.barlow_medium, FontWeight.Medium),
        Font(R.font.barlow_semibold, FontWeight.SemiBold),
        Font(R.font.barlow_bold, FontWeight.Bold),
    )
    val display = FontFamily(
        Font(R.font.barlowcondensed_semibold, FontWeight.SemiBold),
        Font(R.font.barlowcondensed_bold, FontWeight.Bold),
        Font(R.font.barlowcondensed_extrabold, FontWeight.ExtraBold),
    )
}

@Composable
fun SetlistTheme(content: @Composable () -> Unit) {
    val base = Typography()
    val t = TextStyle(fontFamily = F.text)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.accent,
            onPrimary = Color.Black,
            secondary = C.beat,
            background = C.bg,
            surface = C.surface,
            surfaceVariant = C.surface2,
            onSurface = C.text,
            onSurfaceVariant = C.muted,
            onBackground = C.text,
            outline = C.line,
            error = C.stop,
            surfaceContainer = C.surface,
            surfaceContainerLow = C.surface,
            surfaceContainerHigh = C.surface2,
            surfaceContainerHighest = C.surface2,
        ),
        typography = Typography(
            bodyLarge = base.bodyLarge.merge(t), bodyMedium = base.bodyMedium.merge(t), bodySmall = base.bodySmall.merge(t),
            titleLarge = base.titleLarge.merge(t), titleMedium = base.titleMedium.merge(t), titleSmall = base.titleSmall.merge(t),
            labelLarge = base.labelLarge.merge(t), labelMedium = base.labelMedium.merge(t), labelSmall = base.labelSmall.merge(t),
            headlineSmall = base.headlineSmall.merge(t), headlineMedium = base.headlineMedium.merge(t),
        ),
        content = content,
    )
}

/** Texto de la app con la fuente de la marca. */
@Composable
fun T(
    text: String,
    size: TextUnit = 16.sp,
    color: Color = C.text,
    weight: FontWeight = FontWeight.Normal,
    display: Boolean = false,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    /** Recorta el aire de la tipografía por arriba/abajo (para números gigantes). */
    trim: Boolean = false,
) = Text(
    text, modifier = modifier, color = color, fontSize = size, fontWeight = weight,
    fontFamily = if (display) F.display else F.text, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    textAlign = align, lineHeight = if (trim) size * 0.74f else lineHeight, letterSpacing = letterSpacing,
    style = if (trim) TextStyle(lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center, androidx.compose.ui.text.style.LineHeightStyle.Trim.Both)) else androidx.compose.material3.LocalTextStyle.current,
)

/** Etiqueta pequeña en mayúsculas (estilo "overline"). */
@Composable
fun Overline(text: String, color: Color = C.dim, modifier: Modifier = Modifier) =
    T(text.uppercase(), 12.sp, color, FontWeight.Bold, modifier = modifier, letterSpacing = 1.4.sp, maxLines = 1)

/** Fondo con degradado sutil. */
@Composable
fun AppBackground(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.bgTop, C.bg, C.bg))), content = content)
}

@Composable
fun Ico(@DrawableRes id: Int, tint: Color = C.text, size: Dp = 24.dp) =
    Icon(painterResource(id), contentDescription = null, tint = tint, modifier = Modifier.size(size))

/** Botón con icono, área de toque generosa. */
@Composable
fun IconBtn(@DrawableRes id: Int, onClick: () -> Unit, tint: Color = C.text, size: Dp = 48.dp, active: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) C.accentDim else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(id, if (active) C.accent else tint, size * 0.48f) }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(68.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn(R.drawable.ic_back, onBack) else Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            T(title, 26.sp, C.text, FontWeight.Bold, display = true, maxLines = 1)
            if (subtitle != null) T(subtitle, 14.sp, C.muted, maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Selector de opciones en forma de "pastillas". */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, height: Dp = 46.dp) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(C.surface2).border(1.dp, C.lineSoft, RoundedCornerShape(14.dp)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (v, label) ->
            val sel = v == selected
            Box(
                Modifier.weight(1f).height(height).clip(RoundedCornerShape(10.dp))
                    .background(if (sel) Brush.verticalGradient(listOf(C.accentHi, C.accent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { onSelect(v) },
                contentAlignment = Alignment.Center,
            ) {
                T(label, 16.sp, if (sel) Color.Black else C.text, if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(20.dp))
            .background(Brush.verticalGradient(listOf(C.surface2, C.surface)))
            .border(1.dp, C.line, RoundedCornerShape(20.dp)).padding(padding)
    ) { content() }
}

/** Pastilla informativa pequeña. */
@Composable
fun Chip(text: String, color: Color = C.muted, bg: Color = C.surface2, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(50)).background(bg).border(1.dp, C.lineSoft, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp)) {
        T(text, 14.sp, color, FontWeight.SemiBold, maxLines = 1)
    }
}

/** Botón de paso (−5, +1…). */
@Composable
fun StepBtn(label: String, modifier: Modifier = Modifier, height: Dp = 54.dp, onClick: () -> Unit) {
    Box(
        modifier.height(height).clip(RoundedCornerShape(14.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(14.dp)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { T(label, 19.sp, C.text, FontWeight.Bold, display = true) }
}

/** Botón principal con degradado. */
@Composable
fun PrimaryButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 58.dp, onClick: () -> Unit) {
    Box(
        modifier.height(height).clip(RoundedCornerShape(16.dp))
            .background(if (enabled) Brush.verticalGradient(listOf(C.accentHi, C.accent)) else Brush.verticalGradient(listOf(C.surface2, C.surface2)))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { T(label, 19.sp, if (enabled) Color.Black else C.dim, FontWeight.Bold) }
}

/** Botón de TAP tempo: media de los últimos toques, se reinicia tras 2 s sin tocar. */
@Composable
fun TapTempo(modifier: Modifier = Modifier, height: Dp = 54.dp, onBpm: (Double) -> Unit) {
    val taps = remember { mutableStateListOf<Long>() }
    Box(
        modifier.height(height).clip(RoundedCornerShape(14.dp)).background(C.accentDim).border(1.dp, C.accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
            .clickable {
                val now = System.nanoTime() / 1_000_000
                if (taps.isNotEmpty() && now - taps.last() > 2000) taps.clear()
                taps.add(now)
                while (taps.size > 8) taps.removeAt(0)
                if (taps.size >= 2) {
                    val avg = (taps.last() - taps.first()).toDouble() / (taps.size - 1)
                    onBpm((60000.0 / avg).roundToInt().coerceIn(20, 400).toDouble())
                }
            },
        contentAlignment = Alignment.Center,
    ) { T(if (taps.size < 2) "TAP" else "TAP · ${taps.size}", 18.sp, C.accent, FontWeight.Bold, display = true, letterSpacing = 1.sp) }
}

/** Fila −5 −1 [TAP] +1 +5 para ajustar el tempo. */
@Composable
fun BpmNudgeRow(bpm: Double, onChange: (Double) -> Unit, modifier: Modifier = Modifier) {
    fun set(v: Double) = onChange(Math.round(v.coerceIn(20.0, 400.0) * 10) / 10.0)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StepBtn("−5", Modifier.weight(1f)) { set(bpm - 5) }
        StepBtn("−1", Modifier.weight(1f)) { set(bpm - 1) }
        TapTempo(Modifier.weight(1.4f)) { set(it) }
        StepBtn("+1", Modifier.weight(1f)) { set(bpm + 1) }
        StepBtn("+5", Modifier.weight(1f)) { set(bpm + 5) }
    }
}

/** Fila de acentos: toca para alternar acento → normal → silencio. */
@Composable
fun AccentRow(accents: List<Int>, onChange: (List<Int>) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        accents.forEachIndexed { i, a ->
            val strong = a == com.venturadria.setlist.data.Accent.STRONG
            val mute = a == com.venturadria.setlist.data.Accent.MUTE
            Box(
                Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (strong) Brush.verticalGradient(listOf(C.accentHi, C.accent)) else Brush.verticalGradient(listOf(if (mute) C.bg else C.surface3, if (mute) C.bg else C.surface2)))
                    .border(1.dp, if (strong) C.accent else C.line, RoundedCornerShape(12.dp))
                    .clickable {
                        val n = accents.toMutableList()
                        n[i] = when (a) { 2 -> 1; 1 -> 0; else -> 2 }
                        onChange(n)
                    },
                contentAlignment = Alignment.Center,
            ) {
                T(if (mute) "×" else "${i + 1}", 20.sp, if (strong) Color.Black else if (mute) C.dim else C.text, FontWeight.Bold, display = true)
            }
        }
    }
}

fun subdivisionLabel(s: Int) = when (s) {
    1 -> "Negras"
    2 -> "Corcheas"
    3 -> "Tresillos"
    4 -> "Semicorcheas"
    else -> "×$s"
}

/** Nombre clásico del tempo, como en los metrónomos de toda la vida. */
fun tempoName(bpm: Double) = when {
    bpm < 40 -> "Grave"
    bpm < 60 -> "Largo"
    bpm < 66 -> "Larghetto"
    bpm < 76 -> "Adagio"
    bpm < 108 -> "Andante"
    bpm < 120 -> "Moderato"
    bpm < 156 -> "Allegro"
    bpm < 176 -> "Vivace"
    bpm < 200 -> "Presto"
    else -> "Prestissimo"
}
