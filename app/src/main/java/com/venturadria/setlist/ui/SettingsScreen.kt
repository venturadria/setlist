package com.venturadria.setlist.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.venturadria.setlist.BuildConfig
import com.venturadria.setlist.Player
import com.venturadria.setlist.data.ClickSound
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@SuppressLint("BatteryLife")
@Composable
fun SettingsScreen(player: Player, onBack: () -> Unit, onCheckUpdates: () -> Unit, updateStatus: String?) {
    val ctx = LocalContext.current
    val repo = player.repo
    val s: com.venturadria.setlist.data.Settings by repo.settings.collectAsState()
    val st by player.state.collectAsState()
    val scope = rememberCoroutineScope()

    fun preview() {
        if (st.playing) { player.play(); return }   // si ya suena, reinicia con el sonido nuevo
        player.play()
        scope.launch { delay(2200); if (player.state.value.playing) player.stop() }
    }

    Column(Modifier.fillMaxSize().background(C.bg)) {
        TopBar("Ajustes", onBack = onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Section("Sonido del click (toca para escucharlo)") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ClickSound.entries.forEach { snd ->
                        val sel = snd == s.sound
                        Row(
                            Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (sel) C.accentDim else C.surface)
                                .border(1.dp, if (sel) C.accent else C.line, RoundedCornerShape(12.dp))
                                .clickable { repo.updateSettings(s.copy(sound = snd)); preview() }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(snd.label, color = if (sel) C.accent else C.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (sel) Text("✓", color = C.accent, fontSize = 20.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            Section("Volumen") {
                VolumeRow("General", s.masterVolume) { repo.updateSettings(s.copy(masterVolume = it)); player.applyMasterVolume() }
                VolumeRow("Acento (tiempo 1)", s.accentVolume) { repo.updateSettings(s.copy(accentVolume = it)) }
                VolumeRow("Tiempos", s.beatVolume) { repo.updateSettings(s.copy(beatVolume = it)) }
                VolumeRow("Subdivisiones", s.subVolume) { repo.updateSettings(s.copy(subVolume = it)) }
                Text("El volumen general cambia al momento; el resto se aplica al dar a play.", color = C.dim, fontSize = 13.sp)
            }

            SwitchRow("Acentuar el tiempo fuerte", "Si lo apagas, todos los tiempos suenan igual.", s.accentEnabled) { repo.updateSettings(s.copy(accentEnabled = it)) }

            Section("Cuenta de entrada por defecto") {
                Segmented(listOf(0 to "No", 1 to "1 compás", 2 to "2 compases"), s.defaultCountIn, { repo.updateSettings(s.copy(defaultCountIn = it)) }, Modifier.fillMaxWidth())
            }

            SwitchRow(
                "Auto-play al pasar de canción",
                "Con ANTERIOR/SIGUIENTE arranca sola la siguiente (con su cuenta). Si está apagado, se carga y espera a PLAY.",
                s.autoPlay,
            ) { repo.updateSettings(s.copy(autoPlay = it)) }

            Section("Que el móvil no cierre la app") {
                val pm = ctx.getSystemService(PowerManager::class.java)
                val ignoring = pm.isIgnoringBatteryOptimizations(ctx.packageName)
                ActionRow(if (ignoring) "✓ Sin optimización de batería" else "Quitar optimización de batería") {
                    runCatching {
                        ctx.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
                    }
                }
                Spacer(Modifier.height(6.dp))
                ActionRow("Abrir ajustes de la app (Ahorro de batería → Sin restricciones, Inicio automático)") {
                    ctx.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
                }
            }

            Section("Diagnóstico") {
                ActionRow("Enviar informe de errores a Claude") { com.venturadria.setlist.data.Diag.sendReport(ctx, "informe manual") }
                Text("Abre GitHub en el navegador con el registro de la app ya rellenado: solo tienes que pulsar enviar. Úsalo si algo suena raro o falla.", color = C.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }

            Section("Actualizaciones") {
                ActionRow("Buscar actualizaciones") { onCheckUpdates() }
                if (updateStatus != null) Text(updateStatus, color = C.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                Text("Versión ${BuildConfig.VERSION_NAME}", color = C.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }

            Section("Pedal / teclado Bluetooth") {
                Text("Espacio o Enter = play/stop · → o AvPág = siguiente · ← o RePág = anterior", color = C.muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun VolumeRow(label: String, value: Float, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = C.text, fontSize = 15.sp, modifier = Modifier.width(140.dp))
        Slider(value, onChange, valueRange = 0f..1f, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = C.accent, activeTrackColor = C.accent, inactiveTrackColor = C.surface2))
        Text("${(value * 100).roundToInt()}", color = C.muted, fontSize = 14.sp, modifier = Modifier.width(36.dp).padding(start = 6.dp))
    }
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = C.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Text(desc, color = C.muted, fontSize = 13.sp)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.accent, checkedThumbColor = Color.Black))
    }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.surface).border(1.dp, C.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(16.dp),
    ) { Text(label, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Medium) }
}
