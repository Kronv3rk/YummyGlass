package dev.yummyglass.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.TextView
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

@UnstableApi
class PlayerActivity : ComponentActivity() {
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private var asset: PlaybackAsset? = null
    private var offlineOnly = false
    private var checkpoint: PlaybackCheckpoint? = null
    private var resumePlayback = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asset = PlaybackCatalog.find(intent.getStringExtra("asset"))
        offlineOnly = intent.getBooleanExtra("offline", false)
        val media = asset ?: run { finish(); return }
        checkpoint = PlaybackCheckpoint(OfflineMedia.position(this, media.id))
        resumePlayback = savedInstanceState?.getBoolean("resumePlayback", true) ?: true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        playerView = PlayerView(this).apply { useController = true; controllerShowTimeoutMs = 3000; setBackgroundColor(Color.BLACK); setShutterBackgroundColor(Color.BLACK) }
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        root.addView(playerView, FrameLayout.LayoutParams(-1, -1))
        val density = resources.displayMetrics.density
        val close = TextView(this).apply {
            text = "×"
            contentDescription = "Закрыть"
            textSize = 30f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xB33A404D.toInt())
                setStroke((density).toInt().coerceAtLeast(1), 0x66FFFFFF)
            }
            setOnClickListener { finish() }
        }
        root.addView(close, FrameLayout.LayoutParams((48 * density).toInt(), (48 * density).toInt(), Gravity.TOP or Gravity.END).apply { setMargins(0, (12 * density).toInt(), (12 * density).toInt(), 0) })
        setContentView(root)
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
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(factory))
            .build().also { p ->
                playerView.player = p
                p.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                p.setHandleAudioBecomingNoisy(true)
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) persist()
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        Toast.makeText(this@PlayerActivity, "Не удалось воспроизвести видео", Toast.LENGTH_LONG).show()
                    }
                })
                p.setMediaItem(item)
                p.seekTo(checkpoint?.positionMs ?: 0L)
                p.prepare()
                p.playWhenReady = resumePlayback
            }
    }

    override fun onResume() {
        super.onResume()
        player?.playWhenReady = resumePlayback
    }

    override fun onPause() {
        player?.let {
            resumePlayback = it.playWhenReady
            persist()
            it.pause()
        }
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("resumePlayback", if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            player?.playWhenReady ?: resumePlayback
        } else resumePlayback)
        super.onSaveInstanceState(outState)
    }

    override fun onStop() {
        persist()
        if (::playerView.isInitialized) playerView.player = null
        player?.release()
        player = null
        super.onStop()
    }

    private fun persist() {
        val p = player ?: return
        val media = asset ?: return
        val state = checkpoint ?: return
        state.capture(p.currentPosition, p.duration, p.playbackState == Player.STATE_READY,
            p.playbackState == Player.STATE_ENDED)
        OfflineMedia.savePosition(this, media.id, state.positionMs, 0L)
    }

    companion object {
        internal fun open(context: Context, asset: PlaybackAsset, offline: Boolean) {
            context.startActivity(Intent(context, PlayerActivity::class.java)
                .putExtra("asset", asset.id).putExtra("offline", offline))
        }
    }
}
