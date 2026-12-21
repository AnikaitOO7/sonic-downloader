package com.sonicdownloader.mobile

import android.app.PendingIntent
import android.content.Intent
import androidx.core.net.toUri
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
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem != null) updatePlayerLink(mediaItem)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED || state == Player.STATE_IDLE) setTimer(0)
            }
        })
    }

    override fun onBind(intent: Intent?): IBinder? =
        if (intent?.action == BIND_PLAYER) binder else super.onBind(intent)

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    internal fun playerIntent(item: MediaItem) =
        Intent(this, PlayerActivity::class.java).setData(item.mediaId.toUri())
            .putExtra(PlayerActivity.EXTRA_IS_AUDIO, true)
            .putExtra(PlayerActivity.EXTRA_TITLE, item.mediaMetadata.title.toString())
            .putExtra(PlayerActivity.EXTRA_REOPEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun updatePlayerLink(item: MediaItem) {
        session.setSessionActivity(PendingIntent.getActivity(this, 0, playerIntent(item),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    private fun mediaItem(track: AudioTrack): MediaItem {
        val metadata = MediaMetadata.Builder().setTitle(track.title).setArtist("SONIC").build()
        return MediaItem.Builder().setMediaId(track.id).setUri(track.id).setMediaMetadata(metadata).build()
    }

    internal fun open(tracks: List<AudioTrack>, queue: Boolean) {
        if (!queue && engine.mediaItemCount == 1 && engine.currentMediaItem?.mediaId == tracks.first().id &&
            engine.playbackState != Player.STATE_IDLE) {
            if (engine.playbackState == Player.STATE_ENDED) {
                engine.seekTo(0)
                engine.play()
            }
            return
        }
        setTimer(0)
        if (queue || engine.repeatMode == Player.REPEAT_MODE_ALL) engine.repeatMode = Player.REPEAT_MODE_OFF
        engine.shuffleModeEnabled = false
        engine.setMediaItems(tracks.map(::mediaItem))
        engine.prepare()
        engine.play()
    }

    internal fun playNext(track: AudioTrack): String {
        val current = engine.currentMediaItem ?: return "Start playback first."
        if (current.mediaId == track.id) return "Already playing this song."
        val index = engine.currentMediaItemIndex
        val existing = (0 until engine.mediaItemCount).firstOrNull { engine.getMediaItemAt(it).mediaId == track.id }
        when {
            existing == null -> engine.addMediaItem(index + 1, mediaItem(track))
            existing < index -> engine.moveMediaItem(existing, index)
            existing > index + 1 -> engine.moveMediaItem(existing, index + 1)
        }
        if (engine.repeatMode == Player.REPEAT_MODE_ONE) engine.repeatMode = Player.REPEAT_MODE_OFF
        return "Up next · ${track.title}"
    }

    fun togglePlayback() {
        with(engine) {
            if (isPlaying || (playWhenReady && playbackState == Player.STATE_BUFFERING)) pause()
            else {
                if (playbackState == Player.STATE_ENDED) seekToDefaultPosition(0)
                if (playbackState == Player.STATE_IDLE) prepare()
                play()
            }
        }
    }

    fun jump(index: Int) {
        if (index !in 0 until engine.mediaItemCount) return
        engine.seekToDefaultPosition(index)
        if (engine.playbackState == Player.STATE_IDLE) engine.prepare()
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
