package com.venturadria.setlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.R
import com.venturadria.setlist.data.Accent
import com.venturadria.setlist.data.Song
import kotlin.math.roundToInt

@Composable
fun SongEditor(initial: Song?, defaultCountIn: Int, player: com.venturadria.setlist.Player, onSave: (Song) -> Unit, onDelete: (() -> Unit)?, onCancel: () -> Unit) {
    val base = initial ?: Song(title = "")
    var title by remember { mutableStateOf(base.title) }
    var bpmText by remember { mutableStateOf(base.bpmLabel) }
    var beats by remember { mutableStateOf(base.beats) }
    var unit by remember { mutableStateOf(base.unit) }
    var subdivision by remember { mutableStateOf(base.subdivision) }
    val accents = remember { mutableStateListOf<Int>().apply { addAll(base.safeAccents()) } }
    var countIn by remember { mutableStateOf(base.countIn) }
    var volume by remember { mutableStateOf(base.volume) }
    var notes by remember { mutableStateOf(base.notes) }
    var sound by remember { mutableStateOf(base.sound) }
    var askDelete by remember { mutableStateOf(false) }
    val taps = remember { mutableStateListOf<Long>() }

    val bpm = bpmText.replace(',', '.').toDoubleOrNull()?.takeIf { it in 20.0..400.0 }

    fun setBeats(n: Int) {
        val nb = n.coerceIn(1, 16)
        while (accents.size < nb) accents.add(Accent.NORMAL)
        while (accents.size > nb) accents.removeAt(accents.lastIndex)
        beats = nb
    }

    fun nudge(d: Double) {
        val v = ((bpm ?: 120.0) + d).coerceIn(20.0, 400.0)
        bpmText = if (v % 1.0 == 0.0) v.toInt().toString() else "%.1f".format(v).replace(',', '.')
    }

    fun build() = base.copy(
        title = title.trim().ifBlank { "Sin título" },
        bpm = bpm ?: base.bpm,
        beats = beats, unit = unit, subdivision = subdivision,
        accents = accents.toList(), countIn = countIn, volume = volume, notes = notes.trimEnd(), sound = sound,
    )

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (initial == null) "Nueva canción" else "Editar canción", onBack = onCancel) {
            if (onDelete != null) IconBtn(R.drawable.ic_delete, { askDelete = true }, tint = C.stop)
            IconBtn(R.drawable.ic_check, { if (bpm != null) onSave(build()) }, tint = if (bpm != null) C.accent else C.dim)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            OutlinedTextField(
                title, { title = it }, label = { Text("Título") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.text),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )

            Section("Tempo") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepBtn("−5", Modifier.width(52.dp)) { nudge(-5.0) }
                    StepBtn("−1", Modifier.width(52.dp)) { nudge(-1.0) }
                    OutlinedTextField(
                        bpmText, { bpmText = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(5) },
                        modifier = Modifier.weight(1f), singleLine = true, isError = bpm == null,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Black, color = C.text, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        suffix = { Text("BPM", color = C.muted) },
                    )
                    StepBtn("+1", Modifier.width(52.dp)) { nudge(1.0) }
                    StepBtn("+5", Modifier.width(52.dp)) { nudge(5.0) }
                }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(12.dp)).background(C.surface2)
                        .border(1.dp, C.line, RoundedCornerShape(12.dp))
                        .clickable {
                            val now = System.currentTimeMillis()
                            if (taps.isNotEmpty() && now - taps.last() > 2000) taps.clear()
                            taps.add(now)
                            while (taps.size > 8) taps.removeAt(0)
                            if (taps.size >= 2) {
                                val avg = (taps.last() - taps.first()).toDouble() / (taps.size - 1)
                                bpmText = (60000.0 / avg).roundToInt().coerceIn(20, 400).toString()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { Text(if (taps.size < 2) "TAP TEMPO (toca al pulso)" else "TAP · ${taps.size} toques", color = C.text, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
            }

            Section("Compás") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepBtn("−", Modifier.width(52.dp)) { setBeats(beats - 1) }
                    Text("$beats", color = C.text, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(52.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    StepBtn("+", Modifier.width(52.dp)) { setBeats(beats + 1) }
                    Text("/", color = C.muted, fontSize = 30.sp, modifier = Modifier.padding(horizontal = 6.dp))
                    Segmented(listOf(4 to "4", 8 to "8", 2 to "2"), unit, { unit = it }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Text("El BPM se cuenta en la figura del denominador (en 6/8, corcheas).", color = C.dim, fontSize = 13.sp)
            }

            Section("Subdivisión") {
                Segmented(listOf(1 to "♩", 2 to "♫ 2", 3 to "3", 4 to "♬ 4"), subdivision, { subdivision = it }, Modifier.fillMaxWidth())
                Text(subdivisionLabel(subdivision), color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }

            Section("Acentos (toca para cambiar)") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    accents.forEachIndexed { i, a ->
                        Box(
                            Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(10.dp))
                                .background(when (a) { Accent.STRONG -> C.accent; Accent.NORMAL -> C.surface2; else -> C.bg })
                                .border(1.dp, if (a == Accent.STRONG) C.accent else C.line, RoundedCornerShape(10.dp))
                                .clickable { accents[i] = when (a) { Accent.STRONG -> Accent.NORMAL; Accent.NORMAL -> Accent.MUTE; else -> Accent.STRONG } },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("${i + 1}", color = if (a == Accent.STRONG) Color.Black else if (a == Accent.MUTE) C.dim else C.text, fontWeight = FontWeight.Black, fontSize = 18.sp)
                                Text(when (a) { Accent.STRONG -> ">"; Accent.NORMAL -> "·"; else -> "×" }, color = if (a == Accent.STRONG) Color.Black else C.muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Text("Ámbar = acento · gris = normal · negro = silencio", color = C.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }

            Section("Cuenta de entrada") {
                Segmented(
                    listOf<Pair<Int?, String>>(null to "Defecto ($defaultCountIn)", 0 to "No", 1 to "1 c.", 2 to "2 c."),
                    countIn, { countIn = it }, Modifier.fillMaxWidth(),
                )
            }

            Section("Volumen del click en esta canción · ${(volume * 100).roundToInt()} %") {
                Slider(volume, { volume = it }, valueRange = 0.1f..1f, colors = SliderDefaults.colors(thumbColor = C.accent, activeTrackColor = C.accent))
            }

            Section("Sonido de esta canción · toca para escucharlo") {
                SoundPicker(sound, player.repo.settings.value.sound, { sound = it }, { player.preview(it) })
            }

            Section("Notas") {
                OutlinedTextField(
                    notes, { notes = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                    placeholder = { Text("Estructura, cambios, entradas, quién arranca…") },
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 18.sp, color = C.text),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }

            Box(
                Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(14.dp)).background(if (bpm != null) C.accent else C.surface2)
                    .clickable(enabled = bpm != null) { onSave(build()) },
                contentAlignment = Alignment.Center,
            ) { Text("Guardar", color = if (bpm != null) Color.Black else C.dim, fontSize = 19.sp, fontWeight = FontWeight.Black) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (askDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { askDelete = false },
            containerColor = C.surface,
            title = { Text("¿Eliminar \"${base.title}\" del setlist?") },
            confirmButton = { TextButton({ askDelete = false; onDelete() }) { Text("Eliminar", color = C.stop, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ askDelete = false }) { Text("Cancelar", color = C.muted) } },
        )
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title.uppercase(), color = C.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 8.dp))
        content()
    }
}

