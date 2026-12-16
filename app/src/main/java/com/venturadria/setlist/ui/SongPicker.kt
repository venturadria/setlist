package com.venturadria.setlist.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.data.Setlist

/** Lista rápida del setlist desde el Directo: un toque y se carga esa canción. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongPickerSheet(setlist: Setlist, current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // abre con la canción actual a la vista (un par de filas por encima)
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (current - 2).coerceAtLeast(0))
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = C.surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = C.dim) },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.85f).navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Overline("Ir a canción", C.accent)
                    T(setlist.name, 26.sp, C.text, FontWeight.Bold, display = true, maxLines = 1)
                }
                T("${current + 1} / ${setlist.songs.size}", 18.sp, C.muted, FontWeight.Bold, display = true)
            }
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                itemsIndexed(setlist.songs, key = { _, s -> s.id }) { i, s ->
                    val isCur = i == current
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier.fillMaxWidth().height(60.dp).clip(shape)
                            .background(if (isCur) C.accentDim else C.surface2)
                            .border(1.dp, if (isCur) C.accent else C.lineSoft, shape)
                            .clickable { onPick(i) }
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        T("${i + 1}", 20.sp, if (isCur) C.accent else C.dim, FontWeight.ExtraBold, display = true, modifier = Modifier.width(36.dp))
                        T(s.title, 19.sp, C.text, if (isCur) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        if (s.notes.trimStart().startsWith("⚠")) T("⚠ ", 16.sp, C.accent)
                        T(s.bpmLabel, 24.sp, if (isCur) C.accent else C.text, FontWeight.ExtraBold, display = true)
                        T(" ${s.timeSignature}", 14.sp, C.dim, FontWeight.Bold)
                    }
                }
            }
        }
    }
}
