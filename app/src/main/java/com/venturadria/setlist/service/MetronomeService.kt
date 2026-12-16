package com.venturadria.setlist.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.venturadria.setlist.MainActivity
import com.venturadria.setlist.R
import com.venturadria.setlist.SetlistApp
import com.venturadria.setlist.Source
import com.venturadria.setlist.data.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Servicio en primer plano (mediaPlayback): mantiene vivo el proceso y el click sonando
 * con la pantalla bloqueada o con otra app delante.
 * Usa una sesión multimedia: la notificación queda FIJADA ARRIBA (zona de reproductores),
 * sale en la pantalla de bloqueo y los botones de auriculares/Bluetooth controlan el click.
 */
class MetronomeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val player get() = SetlistApp.instance.player
    private var started = false
    private lateinit var session: MediaSession

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Metrónomo", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
            }
        )
        session = MediaSession(this, "setlist").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.stop()
                override fun onStop() = player.stop()
                override fun onSkipToNext() = player.next()
                override fun onSkipToPrevious() = player.prev()
            })
            setSessionActivity(openApp())
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshSession()
        ServiceCompat.startForeground(
            this, NOTIF_ID, build(),
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        )
        if (!started) {
            started = true
            scope.launch {
                combine(player.state, player.repo.setlists, player.free) { _, _, _ -> }.collect {
                    refreshSession()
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
        runCatching { session.isActive = false; session.release() }
        super.onDestroy()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE
    )

    private fun pi(action: String, req: Int) = PendingIntent.getService(
        this, req, Intent(this, MetronomeService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun texts(): Pair<String, String> {
        val st = player.state.value
        val song = player.activeSong()
        return if (st.source == Source.FREE) {
            "Metrónomo · ${song?.bpmLabel ?: ""} BPM" to "${song?.timeSignature ?: ""}  ·  modo libre"
        } else {
            val sl = player.setlist()
            val pos = if (sl != null && sl.songs.isNotEmpty()) "${st.index + 1}/${sl.songs.size}" else ""
            (song?.title ?: "Setlist") to listOfNotNull(song?.let { "${it.bpmLabel} BPM · ${it.timeSignature}" }, pos.ifBlank { null }, sl?.name).joinToString("  ·  ")
        }
    }

    private fun refreshSession() = runCatching {
        val st = player.state.value
        val (title, sub) = texts()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
                .build()
        )
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (st.source == Source.SETLIST) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(if (st.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build()
        )
    }.onFailure { Diag.log("sesión multimedia: $it") }

    private fun action(icon: Int, label: String, pi: PendingIntent) =
        Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build()

    private fun build(): Notification {
        val st = player.state.value
        val (title, sub) = texts()
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(sub)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(0xFFFFB21E.toInt())
            .setColorized(true)
            .addAction(action(R.drawable.ic_prev, "Anterior", pi(ACTION_PREV, 1)))
            .addAction(action(if (st.playing) R.drawable.ic_stop else R.drawable.ic_play, if (st.playing) "Stop" else "Play", pi(ACTION_TOGGLE, 2)))
            .addAction(action(R.drawable.ic_next, "Siguiente", pi(ACTION_NEXT, 3)))
            .addAction(action(R.drawable.ic_close, "Cerrar", pi(ACTION_CLOSE, 4)))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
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
