package com.openreader

import android.app.*
import android.content.Intent
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder

internal class SpeechService : Service() {
    companion object { internal var active: Narrator? = null }
    private lateinit var session: MediaSession
    private val channel = "reading"

    override fun onCreate() {
        super.onCreate()
        val labels = readerLabels()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, labels.getString(R.string.listen), NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this, channel).apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPause() { active?.pause() }
                override fun onStop() { active?.stop() }
            })
            setPlaybackState(PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
                .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f).build())
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val labels = readerLabels()
        fun command(action: String) = PendingIntent.getService(this, 0,
            Intent(this, SpeechService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        val notice = Notification.Builder(this, channel).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("OpenLekt · " + labels.getString(R.string.listen)).setOngoing(true)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .addAction(android.R.drawable.ic_media_pause, labels.getString(R.string.speech_pause), command("pause"))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, labels.getString(R.string.speech_stop), command("stop"))
            .build()
        startForeground(701, notice)
        when (intent?.action) {
            "pause" -> active?.pause()
            "stop" -> active?.stop()
        }
        if (active == null) stopSelf()
        return START_NOT_STICKY
    }
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() { session.release(); super.onDestroy() }
}
