package com.venturadria.setlist.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.venturadria.setlist.MainActivity
import com.venturadria.setlist.R
import com.venturadria.setlist.SetlistApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano (mediaPlayback): mantiene vivo el proceso y el click sonando
 * con la pantalla bloqueada o con otra app delante. Notificación con play/stop, siguiente y cerrar.
 */
class MetronomeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val player get() = SetlistApp.instance.player
    private var started = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Metrónomo", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServiceCompat.startForeground(
            this, NOTIF_ID, build(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
        if (!started) {
            started = true
            scope.launch {
                combine(player.state, player.repo.setlists) { _, _ -> }.collect {
                    getSystemService(NotificationManager::class.java).notify(NOTIF_ID, build())
                }
            }
        }
        when (intent?.action) {
            ACTION_TOGGLE -> player.toggle()
            ACTION_NEXT -> player.next()
            ACTION_PREV -> player.prev()
            ACTION_CLOSE -> {
                player.stop()
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // si deslizas la app en recientes y no está sonando, se cierra todo; si suena, sigue
        if (!player.state.value.playing) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun pi(action: String, req: Int) = PendingIntent.getService(
        this, req, Intent(this, MetronomeService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun build(): Notification {
        val st = player.state.value
        val sl = player.setlist()
        val song = player.song()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val pos = if (sl != null && sl.songs.isNotEmpty()) "${st.index + 1}/${sl.songs.size}" else ""
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(song?.title ?: "Setlist")
            .setContentText(
                listOfNotNull(song?.let { "${it.bpmLabel} BPM · ${it.timeSignature}" }, pos.ifBlank { null },
                    if (st.playing) "▶ sonando" else "parado").joinToString("  ·  ")
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(R.drawable.ic_prev, "Anterior", pi(ACTION_PREV, 1))
            .addAction(
                if (st.playing) R.drawable.ic_stop else R.drawable.ic_play,
                if (st.playing) "Stop" else "Play", pi(ACTION_TOGGLE, 2)
            )
            .addAction(R.drawable.ic_next, "Siguiente", pi(ACTION_NEXT, 3))
            .addAction(R.drawable.ic_close, "Cerrar", pi(ACTION_CLOSE, 4))
            .build()
    }

    companion object {
        const val CHANNEL = "metronome"
        const val NOTIF_ID = 1
        const val ACTION_TOGGLE = "toggle"
        const val ACTION_NEXT = "next"
        const val ACTION_PREV = "prev"
        const val ACTION_CLOSE = "close"
    }
}
