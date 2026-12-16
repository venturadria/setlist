package com.venturadria.setlist.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object C {
    val bg = Color(0xFF0B0D10)
    val surface = Color(0xFF15181D)
    val surface2 = Color(0xFF1E232A)
    val line = Color(0xFF2A3038)
    val text = Color(0xFFF2F4F7)
    val muted = Color(0xFF8A93A0)
    val dim = Color(0xFF5A626D)
    val accent = Color(0xFFFFB020)   // tiempo fuerte / acento
    val accentDim = Color(0xFF4A3510)
    val beat = Color(0xFFE6EAF0)
    val stop = Color(0xFFE5484D)
    val ok = Color(0xFF3DD68C)
}

@Composable
fun SetlistTheme(content: @Composable () -> Unit) {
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
            surfaceContainerHigh = C.surface2,
            surfaceContainerHighest = C.surface2,
        ),
        content = content,
    )
}

@Composable
fun Ico(@DrawableRes id: Int, tint: Color = C.text, size: Dp = 24.dp) =
    Icon(painterResource(id), contentDescription = null, tint = tint, modifier = Modifier.size(size))

/** Botón cuadrado con icono, con área de toque generosa. */
@Composable
fun IconBtn(@DrawableRes id: Int, onClick: () -> Unit, tint: Color = C.text, size: Dp = 52.dp, active: Boolean = false) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) C.accentDim else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(id, if (active) C.accent else tint, size * 0.5f) }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, subtitle: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn(com.venturadria.setlist.R.drawable.ic_back, onBack)
        else Box(Modifier.size(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
            Text(title, color = C.text, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, color = C.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Selector de opciones en forma de "pastillas". */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(C.surface2).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (v, label) ->
            val sel = v == selected
            Box(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(9.dp))
                    .background(if (sel) C.accent else Color.Transparent)
                    .clickable { onSelect(v) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (sel) Color.Black else C.text, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp, maxLines = 1)
            }
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(16.dp)) { content() }
}

fun subdivisionLabel(s: Int) = when (s) {
    1 -> "Negras"
    2 -> "Corcheas"
    3 -> "Tresillos"
    4 -> "Semicorcheas"
    else -> "×$s"
}

fun subdivisionSymbol(s: Int) = when (s) {
    1 -> "♩"
    2 -> "♫"
    3 -> "3"
    4 -> "♬"
    else -> ""
}
