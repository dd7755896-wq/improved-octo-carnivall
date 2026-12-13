package com.veltrix.tv

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : Activity() {

    private lateinit var view: PlayerView
    private lateinit var osd: View
    private lateinit var osdName: TextView
    private lateinit var osdEpg: TextView
    private lateinit var btnAspect: Button
    private var downX = 0f
    private var downY = 0f
    private var lastTap = 0L

    private var player: ExoPlayer? = null
    private var idx = 0
    private var modeIdx = 0
    private val modes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL
    )
    private val handler = Handler(Looper.getMainLooper())
    private val hideOsd = Runnable { osd.visibility = View.GONE }
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        view = findViewById(R.id.player)
        osd = findViewById(R.id.osd)
        osdName = findViewById(R.id.osdName)
        osdEpg = findViewById(R.id.osdEpg)
        btnAspect = findViewById(R.id.btnAspect)
        idx = intent.getIntExtra("index", 0)

        view.setShowNextButton(false)
        view.setShowPreviousButton(false)
        view.controllerShowTimeoutMs = 3500
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { vis ->
            btnAspect.visibility = if (vis == View.VISIBLE) View.VISIBLE else View.GONE
        })
        btnAspect.setOnClickListener { toggleAspect() }
    }

    override fun onStart() {
        super.onStart()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("VeltrixTV/1.0")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(this@PlayerActivity, error.errorCodeName, Toast.LENGTH_LONG).show()
            }
        })
        player = p
        view.player = p
        play()
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(hideOsd)
        view.player = null
        player?.release()
        player = null
    }

    private fun isLive(): Boolean = Session.playing.getOrNull(idx)?.kind == Kind.LIVE

    private fun step(d: Int) {
        idx += d
        play()
    }

    private fun play() {
        val l = Session.playing
        if (l.isEmpty()) { finish(); return }
        idx = ((idx % l.size) + l.size) % l.size
        val ch = l[idx]
        player?.apply {
            setMediaItem(MediaItem.fromUri(ch.url))
            prepare()
            playWhenReady = true
        }
        showOsd(ch)
    }

    private fun showOsd(ch: Channel) {
        osdName.text = (idx + 1).toString() + ". " + ch.name
        val now = Epg.now(ch.tvgId)
        val next = Epg.next(ch.tvgId)
        val sb = StringBuilder()
        if (now != null) {
            sb.append(timeFmt.format(Date(now.start))).append("-").append(timeFmt.format(Date(now.stop)))
                .append("  ").append(now.title)
        }
        if (next != null) {
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(timeFmt.format(Date(next.start))).append("  ").append(next.title)
        }
        osdEpg.text = sb.toString()
        osdEpg.visibility = if (sb.isEmpty()) View.GONE else View.VISIBLE
        osd.visibility = View.VISIBLE
        handler.removeCallbacks(hideOsd)
        handler.postDelayed(hideOsd, 4000)
    }

    private fun toggleAspect() {
        modeIdx = (modeIdx + 1) % modes.size
        view.resizeMode = modes[modeIdx]
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_UP -> {
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (isLive() && abs(dy) > 150 && abs(dy) > abs(dx) * 1.5f) {
                    step(if (dy < 0) 1 else -1)
                } else if (abs(dx) < 20 && abs(dy) < 20) {
                    val t = ev.eventTime
                    if (t - lastTap < 300) {
                        toggleAspect()
                        lastTap = 0L
                    } else {
                        lastTap = t
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN && !view.isControllerFullyVisible) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { step(1); return true }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { step(-1); return true }
                KeyEvent.KEYCODE_DPAD_UP -> if (isLive()) { step(1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (isLive()) { step(-1); return true }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { toggleAspect(); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }
}
