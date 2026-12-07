package dev.yummyglass.app

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.isVisible
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

@UnstableApi
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var topBar: LinearLayout
    private lateinit var controls: LinearLayout
    private lateinit var playButton: Button
    private lateinit var backButton: Button
    private lateinit var forwardButton: Button
    private lateinit var speedButton: Button
    private lateinit var fitButton: Button
    private lateinit var tracksButton: Button
    private lateinit var seek: SeekBar
    private lateinit var time: TextView
    private lateinit var stateLabel: TextView
    private lateinit var retryButton: Button
    private var asset: PlaybackAsset? = null
    private var offlineOnly = false
    private var checkpoint: PlaybackCheckpoint? = null
    private var saveGate: CheckpointSaveGate? = null
    private var resumePlayback = true
    private var playbackSpeed = 1f
    private var zoomed = false
    private var trackParameters: TrackSelectionParameters? = null
    private var scrubbing = false
    private var playbackFailed = false
    private var hideAt = Long.MAX_VALUE
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (player == null) return
            refreshControls()
            persist()
            if (player?.isPlaying == true && !scrubbing && SystemClock.elapsedRealtime() >= hideAt) {
                val accessibility = getSystemService(AccessibilityManager::class.java)
                if (accessibility?.isTouchExplorationEnabled != true) setControlsVisible(false)
            }
            handler.postDelayed(this, 250)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private fun glass(radius: Int = 24, selected: Boolean = false) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        if (selected) intArrayOf(0xE0637088.toInt(), 0xD8364258.toInt())
        else intArrayOf(0xDC353D50.toInt(), 0xE01B2331.toInt())
    ).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1).coerceAtLeast(1), 0x72FFFFFF)
    }

    private fun label(value: String, size: Float, color: Int = Color.WHITE) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun control(value: String, description: String = value, selected: Boolean = false, action: () -> Unit) =
        Button(this).apply {
            text = value
            contentDescription = description
            textSize = 14f
            isAllCaps = false
            minHeight = dp(48)
            minimumHeight = dp(48)
            minimumWidth = 0
            minWidth = 0
            setPadding(dp(6), 0, dp(6), 0)
            setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
                intArrayOf(0x80FFFFFF.toInt(), Color.WHITE)))
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(0x44FFFFFF), glass(18, selected), null)
            setOnClickListener { showControls(); action(); refreshControls() }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asset = PlaybackCatalog.find(intent.getStringExtra("asset"))
        offlineOnly = intent.getBooleanExtra("offline", false)
        val media = asset ?: run { finish(); return }
        val position = savedInstanceState?.getLong("position", OfflineMedia.position(this, media.id)) ?: OfflineMedia.position(this, media.id)
        checkpoint = PlaybackCheckpoint(position)
        saveGate = CheckpointSaveGate(5000, position)
        resumePlayback = savedInstanceState?.getBoolean("resumePlayback", true) ?: true
        playbackSpeed = savedInstanceState?.getFloat("speed", 1f) ?: 1f
        zoomed = savedInstanceState?.getBoolean("zoomed", false) ?: false
        trackParameters = savedInstanceState?.getBundle("tracks")?.let(TrackSelectionParameters::fromBundle)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        playerView = PlayerView(this).apply {
            useController = false
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
            resizeMode = if (zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            contentDescription = "Показать или скрыть управление"
            setOnClickListener {
                if (controls.isVisible && player?.isPlaying == true) setControlsVisible(false)
                else showControls()
            }
        }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glass()
            setPadding(dp(14), dp(6), dp(6), dp(6))
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(media.title, 18f).apply {
                setTypeface(typeface, Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(label(if (offlineOnly) "Загружено · ${media.quality}" else media.quality, 12f, 0xFFD4DCE9.toInt()))
        }
        topBar.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        topBar.addView(control("×", "Закрыть") { persist(force = true); finish() },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(topBar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            setMargins(dp(12), dp(12), dp(12), 0)
        })

        controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glass()
            setPadding(dp(12), dp(10), dp(12), dp(12))
        }
        stateLabel = label("Подготовка видео", 13f, 0xFFD4DCE9.toInt())
        controls.addView(stateLabel)
        retryButton = control("Повторить воспроизведение") { retryPlayback() }.apply { visibility = View.GONE }
        controls.addView(retryButton, LinearLayout.LayoutParams(-1, dp(48)))
        seek = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(0xFFE0EAFF.toInt())
            progressBackgroundTintList = ColorStateList.valueOf(0x58FFFFFF)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            contentDescription = "Позиция воспроизведения"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onStartTrackingTouch(bar: SeekBar) { scrubbing = true; showControls() }
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val duration = player?.duration ?: 0L
                        if (duration > 0) {
                            val target = duration * progress / bar.max
                            time.text = getString(R.string.playback_time, playbackTime(target), playbackTime(duration))
                            if (!scrubbing) seekTo(target)
                        }
                    }
                }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    val duration = player?.duration ?: 0L
                    scrubbing = false
                    if (duration > 0) seekTo(duration * bar.progress / bar.max)
                    showControls()
                }
            })
        }
        controls.addView(seek, LinearLayout.LayoutParams(-1, dp(40)))
        time = label("00:00 / 00:00", 13f)
        controls.addView(time, LinearLayout.LayoutParams(-1, -2))
        val transport = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        backButton = control("−10 с", "Назад на 10 секунд") { seekRelative(-10_000) }
        playButton = control("Пауза", selected = true) {
            val p = player ?: return@control
            when {
                playbackFailed -> retryPlayback()
                p.playbackState == Player.STATE_ENDED -> { p.seekTo(0); p.play() }
                p.playWhenReady -> { p.pause(); persist(force = true) }
                else -> p.play()
            }
        }
        forwardButton = control("+10 с", "Вперёд на 10 секунд") { seekRelative(10_000) }
        listOf(backButton, playButton, forwardButton).forEachIndexed { index, button ->
            transport.addView(button, LinearLayout.LayoutParams(0, dp(52), if (index == 1) 1.4f else 1f).apply {
                setMargins(dp(3), dp(6), dp(3), dp(3))
            })
        }

        val options = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        speedButton = control(speedText(), "Скорость воспроизведения") {
            playbackSpeed = nextPlaybackSpeed(playbackSpeed)
            player?.setPlaybackSpeed(playbackSpeed)
        }
        fitButton = control(if (zoomed) "Вписать" else "Заполнить", "Масштаб изображения") {
            zoomed = !zoomed
            playerView.resizeMode = if (zoomed) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        tracksButton = control("Дорожки") { player?.let { PlayerTrackMenu.show(this, it) } }
        listOf(speedButton, fitButton, tracksButton).forEach { button ->
            options.addView(button, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(3), dp(3), dp(3), 0) })
        }
        if (resources.configuration.screenWidthDp >= 600 && resources.configuration.screenHeightDp < 500) {
            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(transport, LinearLayout.LayoutParams(0, -2, 1.15f))
                addView(options, LinearLayout.LayoutParams(0, -2, 1f))
            }
            controls.addView(actions, LinearLayout.LayoutParams(-1, -2))
        } else {
            controls.addView(transport, LinearLayout.LayoutParams(-1, -2))
            controls.addView(options, LinearLayout.LayoutParams(-1, -2))
        }
        root.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(12), 0, dp(12), dp(12))
        })
        setContentView(root)
        enterFullscreen()
        showControls()
    }

    private fun speedText() = "${playbackSpeed.toString().removeSuffix(".0")}×"

    private fun enterFullscreen() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.apply {
                hide(WindowInsets.Type.systemBars())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun setControlsVisible(visible: Boolean) {
        if (!::controls.isInitialized) return
        val visibility = if (visible) View.VISIBLE else View.GONE
        topBar.visibility = visibility
        controls.visibility = visibility
    }

    private fun showControls() {
        setControlsVisible(true)
        hideAt = SystemClock.elapsedRealtime() + 4500
    }

    private fun seekTo(position: Long) {
        val p = player ?: return
        if (!p.isCurrentMediaItemSeekable || p.duration <= 0) return
        p.seekTo(position.coerceIn(0, p.duration))
        persist(force = true)
    }

    private fun seekRelative(delta: Long) {
        player?.let { seekTo(it.currentPosition + delta) }
    }

    private fun refreshControls() {
        if (!::controls.isInitialized) return
        val p = player
        val duration = p?.duration?.coerceAtLeast(0) ?: 0L
        val current = p?.currentPosition?.coerceAtLeast(0) ?: 0L
        if (!scrubbing) {
            seek.progress = if (duration > 0) (current.coerceAtMost(duration) * seek.max / duration).toInt() else 0
            time.text = getString(R.string.playback_time, playbackTime(current), playbackTime(duration))
        }
        val canSeek = !playbackFailed && p?.isCurrentMediaItemSeekable == true && duration > 0
        seek.isEnabled = canSeek
        backButton.isEnabled = canSeek
        forwardButton.isEnabled = canSeek
        playButton.isEnabled = p != null && !playbackFailed
        speedButton.isEnabled = p != null && !playbackFailed
        tracksButton.isEnabled = p?.currentTracks?.groups?.isNotEmpty() == true && !playbackFailed
        val playing = p?.playWhenReady == true && p.playbackState != Player.STATE_ENDED
        playButton.text = if (playing) "Пауза" else "Смотреть"
        playButton.contentDescription = if (playing) "Пауза" else "Смотреть"
        speedButton.text = speedText()
        fitButton.text = if (zoomed) "Вписать" else "Заполнить"
        retryButton.visibility = if (playbackFailed) View.VISIBLE else View.GONE
        stateLabel.text = when {
            playbackFailed -> if (offlineOnly) "Не удалось прочитать загрузку" else "Не удалось воспроизвести видео"
            p?.playbackState == Player.STATE_BUFFERING -> "Буферизация"
            p?.playbackState == Player.STATE_ENDED -> "Просмотр завершён"
            p?.playbackState == Player.STATE_READY -> if (playing) "" else "Пауза"
            else -> "Подготовка видео"
        }
        stateLabel.visibility = if (stateLabel.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun retryPlayback() {
        val p = player ?: return
        if (!playbackFailed) return
        playbackFailed = false
        p.seekTo(checkpoint?.positionMs ?: 0)
        p.prepare()
        p.playWhenReady = resumePlayback
        showControls()
    }

    override fun onStart() {
        super.onStart()
        val media = asset ?: return
        val download = if (offlineOnly) runCatching {
            OfflineMedia.manager(this).downloadIndex.getDownload(media.id)
        }.getOrNull() else null
        if (offlineOnly && download?.state != Download.STATE_COMPLETED) {
            Toast.makeText(this, "Загрузка не завершена", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val item = download?.request?.toMediaItem() ?: OfflineMedia.item(media)
        val factory = OfflineMedia.cachedFactory(this, offlineOnly)
        playbackFailed = false
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(factory))
            .build()
        player = p
        playerView.player = p
        p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        p.setHandleAudioBecomingNoisy(true)
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) persist(force = true)
                if (playbackState == Player.STATE_ENDED) showControls()
                refreshControls()
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    showControls()
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    showControls()
                    persist(force = true)
                }
                refreshControls()
            }
            override fun onPlayerError(error: PlaybackException) {
                resumePlayback = p.playWhenReady
                playbackFailed = true
                showControls()
                refreshControls()
            }
        })
        p.setMediaItem(item)
        p.seekTo(checkpoint?.positionMs ?: 0)
        trackParameters?.let { p.trackSelectionParameters = it }
        p.setPlaybackSpeed(playbackSpeed)
        p.prepare()
        p.playWhenReady = resumePlayback
        handler.post(tick)
    }

    override fun onResume() {
        super.onResume()
        if (!playbackFailed) player?.playWhenReady = resumePlayback
        enterFullscreen()
    }

    override fun onPause() {
        player?.let {
            if (!playbackFailed) resumePlayback = it.playWhenReady
            persist(force = true)
            it.pause()
        }
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("resumePlayback", if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !playbackFailed) {
            player?.playWhenReady ?: resumePlayback
        } else resumePlayback)
        persist(force = true)
        outState.putLong("position", checkpoint?.positionMs ?: 0L)
        (player?.trackSelectionParameters ?: trackParameters)?.let { outState.putBundle("tracks", it.toBundle()) }
        outState.putFloat("speed", playbackSpeed)
        outState.putBoolean("zoomed", zoomed)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        handler.removeCallbacks(tick)
        persist(force = true)
        if (::playerView.isInitialized) playerView.player = null
        val p = player
        trackParameters = p?.trackSelectionParameters ?: trackParameters
        player = null
        p?.release()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    private fun persist(force: Boolean = false) {
        val p = player ?: return
        val media = asset ?: return
        val state = checkpoint ?: return
        state.capture(p.currentPosition, p.duration, p.playbackState == Player.STATE_READY && !playbackFailed,
            p.playbackState == Player.STATE_ENDED)
        if (saveGate?.shouldSave(state.positionMs, SystemClock.elapsedRealtime(), force) == true)
            OfflineMedia.savePosition(this, media.id, state.positionMs, 0L)
    }

    companion object {
        internal fun open(context: Context, asset: PlaybackAsset, offline: Boolean) {
            context.startActivity(Intent(context, PlayerActivity::class.java)
                .putExtra("asset", asset.id).putExtra("offline", offline))
        }
    }
}
