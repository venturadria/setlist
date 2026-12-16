package com.venturadria.setlist.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.data.Accent
import com.venturadria.setlist.data.Song

/**
 * Edición rápida desde el directo: tempo, compás, subdivisión, acentos, cuenta y notas.
 * Cada cambio se guarda al momento y, si la canción está sonando, entra en el siguiente tiempo sin cortar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickEditSheet(
    song: Song, defaultCountIn: Int, defaultSound: com.venturadria.setlist.data.ClickSound,
    onChange: (Song) -> Unit, onPreview: (com.venturadria.setlist.data.ClickSound) -> Unit,
    onFullEditor: () -> Unit, onDismiss: () -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var notes by remember(song.id) { mutableStateOf(song.notes) }

    fun commitNotes() { if (notes != song.notes) onChange(song.copy(notes = notes)) }

    ModalBottomSheet(
        onDismissRequest = { commitNotes(); onDismiss() },
        sheetState = state,
        containerColor = C.surface,
        dragHandle = { androidx.compose.material3.BottomSheetDefaults.DragHandle(color = C.dim) },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Overline("Edición rápida", C.accent)
                    T(song.title, 26.sp, C.text, FontWeight.Bold, display = true, maxLines = 1)
                }
                androidx.compose.material3.TextButton({ commitNotes(); onFullEditor() }) {
                    T("Editor completo", 15.sp, C.muted, FontWeight.SemiBold)
                }
            }

            // tempo
            Column {
                Row(verticalAlignment = Alignment.Bottom) {
                    T(song.bpmLabel, 72.sp, C.text, FontWeight.ExtraBold, display = true, trim = true)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.padding(bottom = 2.dp)) {
                        T("BPM", 16.sp, C.muted, FontWeight.Bold)
                        T(tempoName(song.bpm), 15.sp, C.dim, FontWeight.Medium)
                    }
                }
                Spacer(Modifier.height(8.dp))
                BpmNudgeRow(song.bpm, { onChange(song.copy(bpm = it)) })
            }

            Column {
                Overline("Compás")
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepBtn("−", Modifier.width(54.dp)) { if (song.beats > 1) onChange(withBeats(song, song.beats - 1)) }
                    T("${song.beats}", 34.sp, C.text, FontWeight.ExtraBold, display = true, modifier = Modifier.width(40.dp), align = androidx.compose.ui.text.style.TextAlign.Center)
                    StepBtn("+", Modifier.width(54.dp)) { if (song.beats < 16) onChange(withBeats(song, song.beats + 1)) }
                    T("/", 28.sp, C.dim, display = true, modifier = Modifier.padding(horizontal = 4.dp))
                    Segmented(listOf(4 to "4", 8 to "8", 2 to "2"), song.unit, { onChange(song.copy(unit = it)) }, Modifier.weight(1f))
                }
            }

            Column {
                Overline("Subdivisión · ${subdivisionLabel(song.subdivision)}")
                Spacer(Modifier.height(8.dp))
                Segmented(listOf(1 to "♩", 2 to "♫", 3 to "3", 4 to "♬"), song.subdivision, { onChange(song.copy(subdivision = it)) }, Modifier.fillMaxWidth())
            }

            Column {
                Overline("Acentos · toca para cambiar")
                Spacer(Modifier.height(8.dp))
                AccentRow(song.safeAccents(), { onChange(song.copy(accents = it)) })
            }

            Column {
                Overline("Cuenta de entrada")
                Spacer(Modifier.height(8.dp))
                Segmented(
                    listOf<Pair<Int?, String>>(null to "Defecto ($defaultCountIn)", 0 to "No", 1 to "1 c.", 2 to "2 c."),
                    song.countIn, { onChange(song.copy(countIn = it)) }, Modifier.fillMaxWidth(),
                )
            }

            Column {
                Overline("Sonido de esta canción")
                Spacer(Modifier.height(8.dp))
                SoundPicker(song.sound, defaultSound, { onChange(song.copy(sound = it)) }, onPreview)
            }

            Column {
                Overline("Notas")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    notes, { notes = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp),
                    textStyle = TextStyle(fontFamily = F.text, fontSize = 18.sp, color = C.text),
                    placeholder = { T("Estructura, cambios, entradas…", 16.sp, C.dim) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }

            PrimaryButton("Listo", Modifier.fillMaxWidth()) { commitNotes(); onDismiss() }
            Spacer(Modifier.height(12.dp))
        }
    }
}

/** Cambia el número de tiempos conservando los acentos que ya había. */
fun withBeats(s: Song, n: Int): Song {
    val acc = s.safeAccents().toMutableList()
    while (acc.size < n) acc.add(Accent.NORMAL)
    while (acc.size > n) acc.removeAt(acc.lastIndex)
    return s.copy(beats = n, accents = acc)
}
