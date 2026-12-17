package com.sonicdownloader.mobile

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Owns one local audio session. The player screen can disconnect without stopping music. */
class AudioPlaybackService : MediaSessionService() {
    inner class LocalBinder : Binder() {
        val service get() = this@AudioPlaybackService
    }

    private val binder = LocalBinder()
    private lateinit var session: MediaSession
    private val handler = Handler(Looper.getMainLooper())
    private var deadline = 0L
    private val sleep = Runnable {
        deadline = 0
        engine.pause()
    }
    lateinit var engine: ExoPlayer
        private set

    override fun onCreate() {
        super.onCreate()
        engine = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        session = MediaSession.Builder(this, engine).build()
        addSession(session)
        engine.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED || state == Player.STATE_IDLE) setTimer(0)
            }
        })
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == BIND_PLAYER) binder else super.onBind(intent)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun open(uri: Uri, title: String) {
        val reopen = Intent(this, PlayerActivity::class.java).setData(uri)
            .putExtra(PlayerActivity.EXTRA_IS_AUDIO, true)
            .putExtra(PlayerActivity.EXTRA_TITLE, title)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        session.setSessionActivity(PendingIntent.getActivity(this, 0, reopen,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        if (engine.currentMediaItem?.mediaId == uri.toString() && engine.playbackState != Player.STATE_IDLE) {
            if (engine.playbackState == Player.STATE_ENDED) {
                engine.seekTo(0)
                engine.play()
            }
            return
        }
        setTimer(0)
        val metadata = MediaMetadata.Builder().setTitle(title).setArtist("SONIC").build()
        engine.setMediaItem(MediaItem.Builder().setMediaId(uri.toString()).setUri(uri).setMediaMetadata(metadata).build())
        engine.prepare()
        engine.play()
    }

    fun setTimer(minutes: Int) {
        handler.removeCallbacks(sleep)
        deadline = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
        if (minutes > 0) handler.postDelayed(sleep, minutes * 60_000L)
    }

    fun minutesLeft(): Long = ((deadline - SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(0)

    fun stopAudio() {
        setTimer(0)
        engine.stop()
        engine.clearMediaItems()
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(sleep)
        session.release()
        engine.release()
        super.onDestroy()
    }

    companion object {
        const val BIND_PLAYER = "com.sonicdownloader.mobile.BIND_AUDIO_PLAYER"
    }
}
