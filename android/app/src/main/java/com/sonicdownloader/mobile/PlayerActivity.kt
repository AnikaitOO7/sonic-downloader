package com.sonicdownloader.mobile

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.IBinder
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.net.toUri
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

class PlayerActivity : Activity() {
    private lateinit var uri: Uri
    private lateinit var filename: String
    private var audio = false
    private var reconnect = false
    private var requestedQueue: List<AudioTrack>? = null
    private lateinit var trackTitle: TextView
    private lateinit var queueRow: LinearLayout
    private lateinit var queueButton: TextView
    private var queueDialog: AlertDialog? = null
    private lateinit var previous: ImageButton
    private lateinit var next: ImageButton
    private var motion = false
    private var video: ExoPlayer? = null
    private var service: AudioPlaybackService? = null
    private var bound = false
    private var playingBeforeStop = true
    private var seeking = false
    private lateinit var disc: SonicDisc
    private lateinit var play: TextView
    private lateinit var speed: TextView
    private lateinit var timer: TextView
    private lateinit var repeat: TextView
    private lateinit var elapsed: TextView
    private lateinit var length: TextView
    private lateinit var seek: SeekBar
    private val cyan = Color.rgb(115, 245, 255)
    private val white = Color.rgb(238, 247, 255)
    private val muted = Color.rgb(169, 187, 217)
    private val preferences by lazy { getSharedPreferences("player", MODE_PRIVATE) }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (audio) refreshAudio()
            else window.decorView.keepScreenOn = player.isPlaying
        }

        override fun onPlayerError(error: PlaybackException) {
            Toast.makeText(this@PlayerActivity, "Unable to play this file (${error.errorCodeName}).", Toast.LENGTH_LONG).show()
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            if (!bound) return
            val owner = (binder as AudioPlaybackService.LocalBinder).service
            service = owner
            owner.engine.addListener(listener)
            // Returning from the background must not rewind to the original track.
            if (!reconnect || owner.engine.mediaItemCount == 0) {
                val tracks = requestedQueue
                owner.open(tracks ?: listOf(AudioTrack(uri.toString(), filename)), tracks != null)
                requestedQueue = null
            }
            reconnect = true
            refreshAudio()
        }
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent.data
        if (source == null || source.scheme != "content" || source.authority != "media") {
            finish()
            return
        }
        uri = source
        filename = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "Now playing" }
        audio = intent.getBooleanExtra(EXTRA_IS_AUDIO, false)
        reconnect = intent.getBooleanExtra(EXTRA_REOPEN, false) || savedInstanceState?.getBoolean(EXTRA_REOPEN) == true
        if (intent.hasExtra(EXTRA_QUEUE) && intent.getLongExtra(EXTRA_QUEUE, 0) == requestNumber) {
            requestedQueue = pendingQueue
            pendingQueue = null
        }
        motion = ValueAnimator.areAnimatorsEnabled() && !preferences.getBoolean("still", false)
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff102338.toInt(), 0xff080c1c.toInt(), 0xff21102f.toInt()))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { container, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            container.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        if (audio) buildAudio(root) else buildVideo(root)
        setContentView(root)
        if (motion) {
            root.alpha = 0f
            root.translationY = dp(8).toFloat()
            root.animate().alpha(1f).translationY(0f).setDuration(240).start()
        }
    }

    private fun header(): LinearLayout = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(10), 0)
        addView(control("‹", "Back to Sonic", 33f) { finish() }, dp(48), dp(52))
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(if (audio) "SONIC  /  NOW PLAYING" else "SONIC  /  VIDEO", 10f, cyan).apply {
                letterSpacing = .13f
                gravity = Gravity.START
            })
            trackTitle = label(filename, 15f, white).apply {
                gravity = Gravity.START
                setPadding(0, dp(3), 0, 0)
                ellipsize = TextUtils.TruncateAt.END
            }
            addView(trackTitle)
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (audio) addView(control("■", "Stop playback", 19f) {
            service?.stopAudio()
            finish()
        }, dp(48), dp(52))
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun buildVideo(root: FrameLayout) {
        val engine = ExoPlayer.Builder(this).setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true).build()
        video = engine
        val top = header().apply { setBackgroundColor(0xbb080c1c.toInt()) }
        val view = PlayerView(this).apply {
            player = engine
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { top.visibility = it })
        }
        root.addView(view, MATCH_PARENT, MATCH_PARENT)
        root.addView(top, FrameLayout.LayoutParams(MATCH_PARENT, dp(64), Gravity.TOP))
        engine.addListener(listener)
        engine.setMediaItem(MediaItem.fromUri(uri), preferences.getLong(uri.toString(), 0))
        engine.prepare()
    }

    private fun buildAudio(root: FrameLayout) {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(panel, MATCH_PARENT, MATCH_PARENT)
        panel.addView(header(), MATCH_PARENT, dp(60))
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        panel.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        disc = SonicDisc(this)
        body.addView(disc, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(8))
        }
        val scroll = ScrollView(this).apply { addView(controls, MATCH_PARENT, WRAP_CONTENT) }
        body.addView(scroll, MATCH_PARENT, WRAP_CONTENT)
        body.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            val wide = view.width >= dp(560) && view.width > view.height
            if (wide != (body.orientation == LinearLayout.HORIZONTAL)) {
                body.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                disc.layoutParams = if (wide) weighted() else LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
                scroll.layoutParams = if (wide) LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.25f)
                    else LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                scroll.scrollTo(0, 0)
            }
        }
        previous = skipButton(android.R.drawable.ic_media_previous, "Previous track", -1)
        next = skipButton(android.R.drawable.ic_media_next, "Next track", 1)
        queueButton = control("Queue", "View play queue", 14f) {
            val engine = service?.engine ?: return@control
            val titles = List(engine.mediaItemCount) { index ->
                "${index + 1}. ${engine.getMediaItemAt(index).mediaMetadata.title}"
            }
            queueDialog = pick("Play queue", titles, engine.currentMediaItemIndex) { index -> service?.jump(index) }
                .also { dialog -> dialog.setOnDismissListener { queueDialog = null } }
        }.apply {
            background = GradientDrawable().apply {
                setColor(0xff10263c.toInt())
                setStroke(dp(1), 0xff28566e.toInt())
                cornerRadius = dp(24).toFloat()
            }
        }
        queueRow = row().apply {
            visibility = View.GONE
            addView(previous, weighted())
            addView(queueButton, LinearLayout.LayoutParams(0, MATCH_PARENT, 2f))
            addView(next, weighted())
        }
        controls.addView(queueRow, MATCH_PARENT, dp(48))
        seek = SeekBar(this).apply {
            max = 1000
            contentDescription = "Playback position"
            progressTintList = android.content.res.ColorStateList.valueOf(cyan)
            thumbTintList = android.content.res.ColorStateList.valueOf(cyan)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) { seeking = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    seeking = false
                    seekToFraction(bar.progress)
                }
                override fun onProgressChanged(bar: SeekBar, value: Int, user: Boolean) {
                    if (!user) return
                    val duration = service?.engine?.duration ?: return
                    if (duration > 0) elapsed.text = clock(duration * value / 1000)
                    if (!seeking) seekToFraction(value)
                }
            })
        }
        elapsed = label("0:00", 12f, muted)
        length = label("–:––", 12f, muted)
        controls.addView(row().apply {
            addView(elapsed, dp(50), MATCH_PARENT)
            addView(seek, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
            addView(length, dp(50), MATCH_PARENT)
        }, MATCH_PARENT, dp(48))
        play = control("▶", "Play", 26f) {
            service?.engine?.apply {
                if (isPlaying || (playWhenReady && playbackState == Player.STATE_BUFFERING)) pause()
                else {
                    if (playbackState == Player.STATE_ENDED) seekToDefaultPosition(0)
                    if (playbackState == Player.STATE_IDLE) prepare()
                    play()
                }
            }
        }.apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(cyan, 0xffbb9fff.toInt())).apply {
                shape = GradientDrawable.OVAL
            }
            setTextColor(0xff081225.toInt())
            elevation = dp(6).toFloat()
        }
        controls.addView(row().apply {
            addView(control("−10 s", "Back ten seconds") {
                service?.engine?.apply { seekTo((currentPosition - 10000).coerceAtLeast(0)) }
            }, weighted())
            addView(play, dp(66), dp(66))
            addView(control("+10 s", "Forward ten seconds") {
                service?.engine?.apply { if (duration > 0) seekTo((currentPosition + 10000).coerceAtMost(duration)) }
            }, weighted())
        }, MATCH_PARENT, dp(82))
        speed = control("1×", "Playback speed") {
            val speeds = floatArrayOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f)
            pick("Playback speed", speeds.map { speedLabel(it) }) { service?.engine?.setPlaybackSpeed(speeds[it]) }
        }
        repeat = control("Loop", "Repeat track") {
            service?.engine?.apply {
                repeatMode = when (repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE
                    Player.REPEAT_MODE_ONE -> if (mediaItemCount > 1) Player.REPEAT_MODE_ALL else Player.REPEAT_MODE_OFF
                    else -> Player.REPEAT_MODE_OFF
                }
            }
        }
        timer = control("Sleep", "Sleep timer") {
            val times = listOf(0, 1, 5, 15, 30, 45, 60)
            pick("Pause playback after", times.map { when (it) {
                0 -> "Timer off"
                1 -> "1 minute"
                else -> "$it minutes"
            } }) {
                service?.setTimer(times[it])
                refreshAudio()
            }
        }
        controls.addView(row().apply {
            addView(speed, weighted())
            addView(repeat, weighted())
            addView(timer, weighted())
        }, MATCH_PARENT, dp(52))
    }

    private fun skipButton(icon: Int, description: String, delta: Int) = ImageButton(this).apply {
        setImageResource(icon)
        setColorFilter(cyan)
        setBackgroundResource(android.R.drawable.list_selector_background)
        contentDescription = description
        setOnClickListener {
            val owner = service ?: return@setOnClickListener
            val index = if (delta < 0) owner.engine.previousMediaItemIndex else owner.engine.nextMediaItemIndex
            owner.jump(index)
        }
    }

    private fun seekToFraction(value: Int) {
        service?.engine?.apply { if (duration > 0) seekTo(duration * value / 1000) }
    }

    private fun pick(title: String, items: List<String>, current: Int? = null, choose: (Int) -> Unit): AlertDialog {
        val builder = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setCustomTitle(label(title, 18f, cyan).apply {
                setPadding(dp(20), dp(20), dp(20), dp(12))
                gravity = Gravity.START
            })
        if (current == null) builder.setItems(items.toTypedArray()) { _, index -> choose(index) }
        else builder.setSingleChoiceItems(items.toTypedArray(), current) { dialog, index ->
            dialog.dismiss()
            choose(index)
        }
        val dialog = builder.show()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(0xff101b31.toInt())
            setStroke(dp(1), 0xff336179.toInt())
            cornerRadius = dp(20).toFloat()
        })
        return dialog
    }

    private val tick = Runnable { updateTime() }

    private fun updateTime() {
        seek.removeCallbacks(tick)
        val owner = service ?: return
        val engine = owner.engine
        val duration = engine.duration
        seek.isEnabled = duration > 0 && engine.isCurrentMediaItemSeekable
        if (!seeking) {
            elapsed.text = clock(engine.currentPosition)
            length.text = if (duration > 0) clock(duration) else "–:––"
            seek.progress = if (duration > 0) (engine.currentPosition * 1000 / duration).toInt() else 0
        }
        val minutes = owner.minutesLeft()
        timer.text = if (minutes > 0) "$minutes min" else "Sleep"
        timer.contentDescription = if (minutes > 0) "Sleep timer, $minutes min left" else "Sleep timer"
        if (engine.isPlaying || minutes > 0) seek.postDelayed(tick, if (engine.isPlaying) 500 else 10000)
    }

    private fun refreshAudio() {
        val engine = service?.engine ?: return
        val title = engine.currentMediaItem?.mediaMetadata?.title
        if (title != null && title != trackTitle.text) {
            trackTitle.text = title
            if (motion) {
                trackTitle.alpha = .35f
                trackTitle.animate().alpha(1f).setDuration(180).start()
            }
        }
        val count = engine.mediaItemCount
        queueRow.visibility = if (count > 1) View.VISIBLE else View.GONE
        if (count > 1) {
            val position = engine.currentMediaItemIndex + 1
            queueButton.text = getString(R.string.queue_position, position, count)
            queueButton.contentDescription = getString(R.string.queue_description, position, count)
            queueDialog?.listView?.let { list ->
                if (list.checkedItemPosition != engine.currentMediaItemIndex) list.setItemChecked(engine.currentMediaItemIndex, true)
            }
            previous.isEnabled = engine.hasPreviousMediaItem()
            next.isEnabled = engine.hasNextMediaItem()
            previous.alpha = if (previous.isEnabled) 1f else .25f
            next.alpha = if (next.isEnabled) 1f else .25f
        }
        val active = engine.isPlaying || (engine.playWhenReady && engine.playbackState == Player.STATE_BUFFERING)
        play.text = if (active) "Ⅱ" else "▶"
        play.contentDescription = if (active) "Pause" else "Play"
        disc.spinning(motion && engine.isPlaying)
        speed.text = speedLabel(engine.playbackParameters.speed)
        val looping = engine.repeatMode != Player.REPEAT_MODE_OFF
        repeat.text = when (engine.repeatMode) {
            Player.REPEAT_MODE_ONE -> "Loop one"
            Player.REPEAT_MODE_ALL -> "Loop all"
            else -> "Loop"
        }
        repeat.contentDescription = "Repeat mode: " + if (looping) repeat.text else "off"
        repeat.isSelected = looping
        repeat.setTextColor(if (looping) cyan else muted)
        updateTime()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXTRA_REOPEN, reconnect)
    }

    override fun onStart() {
        super.onStart()
        if (audio) {
            bound = bindService(Intent(this, AudioPlaybackService::class.java).setAction(AudioPlaybackService.BIND_PLAYER),
                connection, Context.BIND_AUTO_CREATE)
            if (!bound) finish()
        } else video?.playWhenReady = playingBeforeStop
    }

    override fun onStop() {
        if (bound) {
            seek.removeCallbacks(tick)
            disc.spinning(false)
            service?.engine?.removeListener(listener)
            unbindService(connection)
            bound = false
            service = null
        }
        video?.let {
            playingBeforeStop = it.playWhenReady
            it.pause()
            val resume = it.currentPosition.takeIf { pos -> pos > 3000 && it.duration - pos > 3000 } ?: 0L
            preferences.edit().apply {
                if (resume == 0L) remove(uri.toString()) else putLong(uri.toString(), resume)
            }.apply()
        }
        super.onStop()
    }

    override fun onDestroy() {
        queueDialog?.dismiss()
        video?.release()
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER }
    private fun weighted() = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f)
    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        maxLines = 1
        gravity = Gravity.CENTER
        setTextColor(color)
    }
    private fun control(value: String, description: String, size: Float = 14f, action: () -> Unit) =
        label(value, size, cyan).apply {
            contentDescription = description
            isFocusable = true
            setOnClickListener {
                if (motion) animate().scaleX(.92f).scaleY(.92f).setDuration(75).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(125).start()
                }.start()
                action()
            }
        }
    private fun speedLabel(speed: Float) = speed.toString().removeSuffix(".0") + "×"
    private fun clock(ms: Long): String {
        val seconds = ms.coerceAtLeast(0) / 1000
        return "${seconds / 60}:" + (seconds % 60).toString().padStart(2, '0')
    }
    companion object {
        const val EXTRA_REOPEN = "com.sonicdownloader.mobile.player.REOPEN"
        private const val EXTRA_QUEUE = "com.sonicdownloader.mobile.player.QUEUE"
        // Main-thread one-shot handoff, so large libraries never travel in an Intent.
        private var pendingQueue: List<AudioTrack>? = null
        private var requestNumber = 0L

        internal fun startQueue(activity: Activity, tracks: List<AudioTrack>) {
            pendingQueue = tracks
            activity.startActivity(Intent(activity, PlayerActivity::class.java)
                .setData(tracks.first().id.toUri())
                .putExtra(EXTRA_TITLE, tracks.first().title)
                .putExtra(EXTRA_IS_AUDIO, true)
                .putExtra(EXTRA_QUEUE, ++requestNumber))
        }

        const val EXTRA_TITLE = "com.sonicdownloader.mobile.player.TITLE"
        const val EXTRA_IS_AUDIO = "com.sonicdownloader.mobile.player.IS_AUDIO"
    }
}
