package com.sonicdownloader.mobile

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.widget.Toast
import androidx.media3.common.Player
import org.json.JSONObject

/** Observes an existing local session only while the main screen is visible. */
internal class PlaybackBarConnection(
    private val activity: Activity,
    private val send: (JSONObject?) -> Unit
) : ServiceConnection, Player.Listener {
    private var bound = false
    private var owner: AudioPlaybackService? = null

    fun start() {
        send(null)
        val intent = Intent(activity, AudioPlaybackService::class.java).setAction(AudioPlaybackService.BIND_PLAYER)
        // No BIND_AUTO_CREATE: opening the app shouldn't start an audio engine.
        bound = activity.bindService(intent, this, 0)
    }

    fun stop() {
        owner?.engine?.removeListener(this)
        owner = null
        if (bound) activity.unbindService(this)
        bound = false
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        if (!bound) return
        val service = (binder as AudioPlaybackService.LocalBinder).service
        owner = service
        service.engine.addListener(this)
        publish()
    }

    override fun onServiceDisconnected(name: ComponentName) {
        owner = null
        send(null)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (player === owner?.engine) publish()
    }

    fun publish() {
        val engine = owner?.engine
        val item = engine?.currentMediaItem
        if (engine == null || item == null) return send(null)
        val state = when {
            engine.playerError != null -> "Error"
            engine.playbackState == Player.STATE_ENDED -> "Finished"
            engine.isPlaying -> "Playing"
            engine.playWhenReady && engine.playbackState == Player.STATE_BUFFERING -> "Loading"
            else -> "Paused"
        }
        send(JSONObject().put("id", item.mediaId).put("title", item.mediaMetadata.title.toString())
            .put("state", state).put("index", engine.currentMediaItemIndex).put("count", engine.mediaItemCount)
            .put("previous", engine.hasPreviousMediaItem()).put("next", engine.hasNextMediaItem())
            .put("position", engine.currentPosition).put("duration", engine.duration)
            .put("speed", engine.playbackParameters.speed.toDouble()))
    }

    fun control(action: String) {
        if (action == "sync") return publish()
        val service = owner ?: return send(null)
        val player = service.engine
        val current = player.currentMediaItem ?: return send(null)
        when (action) {
            "open" -> activity.startActivity(service.playerIntent(current))
            "toggle" -> service.togglePlayback()
            "previous" -> service.jump(player.previousMediaItemIndex)
            "next" -> service.jump(player.nextMediaItemIndex)
            "stop" -> service.stopAudio()
        }
    }

    fun playNext(track: AudioTrack) {
        val message = owner?.playNext(track) ?: "Start playback first."
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}
