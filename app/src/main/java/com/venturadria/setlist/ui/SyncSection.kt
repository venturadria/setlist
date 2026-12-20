package com.venturadria.setlist.ui

import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.BuildConfig
import com.venturadria.setlist.SetlistApp
import com.venturadria.setlist.SyncManager.Phase
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ajustes → Sincronizar móviles. */
@Composable
fun SyncSection() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as SetlistApp
    val sync = app.sync
    val st by sync.status.collectAsState()
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(5000); now = System.currentTimeMillis() } }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (st.phase == Phase.OFF) {
            var token by remember { mutableStateOf("") }
            var error by remember { mutableStateOf<String?>(null) }
            var busy by remember { mutableStateOf(false) }

            T("Todos tus móviles con lo mismo", 18.sp, C.text, FontWeight.Bold)
            T("Cambia un BPM o una nota en un móvil y aparece sola en los demás. Se hace una vez en cada móvil:", 14.sp, C.muted)

            Step("1", "Crea la clave en GitHub") {
                val model = android.os.Build.MODEL.take(28)
                val url = "https://github.com/settings/personal-access-tokens/new" +
                    "?name=" + Uri.encode("Setlist $model") +
                    "&description=" + Uri.encode("Sincronización de la app Setlist en $model") +
                    "&expires_in=none&contents=write"
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            }
            T("En la página que se abre, todo viene ya rellenado salvo una cosa: en «Repository access» marca «Only select repositories» y elige «${BuildConfig.DATA_REPO.substringAfter('/')}». Después pulsa «Generate token» y cópiala.", 13.sp, C.dim)

            Step("2", "Pegar la clave copiada") {
                val cm = ctx.getSystemService(ClipboardManager::class.java)
                token = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
            }
            OutlinedTextField(
                token, { token = it.trim(); error = null },
                singleLine = true,
                placeholder = { Text("github_pat_…", color = C.dim) },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = C.accent, unfocusedBorderColor = C.line, focusedTextColor = C.text, unfocusedTextColor = C.text, cursorColor = C.accent),
            )
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (token.isNotBlank() && !busy) C.accent else C.surface2)
                    .clickable(enabled = token.isNotBlank() && !busy) {
                        busy = true
                        scope.launch { error = sync.connect(token); busy = false; if (error == null) token = "" }
                    }.padding(14.dp),
                contentAlignment = Alignment.Center,
            ) { T(if (busy) "Comprobando…" else "3 · Conectar", 17.sp, if (token.isNotBlank() && !busy) Color.Black else C.dim, FontWeight.Bold) }
            error?.let { T(it, 14.sp, C.stop) }
        } else {
            val (dot, title) = when (st.phase) {
                Phase.SYNCING -> C.accent to "Sincronizando…"
                Phase.OK -> C.ok to if (st.pending > 0) "Sincronizado (algo espera a que pares el click)" else "Sincronizado"
                Phase.WAITING_UNIFY -> C.accent to "Conectado · esperando la unificación"
                Phase.OFFLINE -> C.dim to "Sin conexión"
                Phase.ERROR -> C.stop to "No se ha podido sincronizar"
                Phase.OFF -> C.dim to ""
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(dot))
                T(title, 17.sp, C.text, FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
            }
            val detail = buildList {
                if (st.phase == Phase.WAITING_UNIFY) add("Tu copia ya está subida. Cuando se junten los datos de todos los móviles, este se pondrá al día solo.")
                st.message?.let { add(it) }
                if (st.lastOk > 0) add("Última vez: " + ago(now - st.lastOk))
                add("Este móvil: ${app.repo.deviceName}")
            }
            detail.forEach { T(it, 14.sp, C.muted) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("Sincronizar ahora", Modifier.weight(1f)) { scope.launch { sync.runOnce() } }
                Chip("Desconectar", Modifier.weight(1f)) { sync.disconnect() }
            }
            T("Funciona solo: al abrir la app, tras cada cambio y cada 30 s. Si está sonando el click, los cambios de esa canción esperan a que pares.", 13.sp, C.dim)
        }
    }
}

private fun ago(ms: Long) = when {
    ms < 10_000 -> "ahora mismo"
    ms < 60_000 -> "hace ${ms / 1000} s"
    ms < 3_600_000 -> "hace ${ms / 60_000} min"
    else -> "hace ${ms / 3_600_000} h"
}

@Composable
private fun Step(n: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T(n, 18.sp, C.accent, FontWeight.ExtraBold, display = true, modifier = Modifier.padding(end = 12.dp))
        T(label, 16.sp, C.text, FontWeight.SemiBold)
    }
}

@Composable
private fun Chip(label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(C.surface2).border(1.dp, C.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(12.dp),
        contentAlignment = Alignment.Center,
    ) { T(label, 15.sp, C.text, FontWeight.SemiBold) }
}
