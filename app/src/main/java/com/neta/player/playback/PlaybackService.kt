package com.neta.player.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.neta.player.MainActivity

class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, QueuePlayer(NetaPlayer.exo(this)))
            .setSessionActivity(openApp)
            .build()
    }

    companion object {
        @Volatile private var instance: PlaybackService? = null

        // Dipanggil saat crossfade menukar pemutar aktif.
        fun moveSession(player: androidx.media3.common.Player) {
            val s = instance?.session ?: return
            s.player = QueuePlayer(player)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onDestroy() {
        instance = null
        session?.release()
        session = null
        super.onDestroy()
    }
}
