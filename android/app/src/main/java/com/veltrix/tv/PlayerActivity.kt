package com.veltrix.tv

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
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
    private lateinit var topBar: View
    private lateinit var panel: View
    private lateinit var panelGroups: ListView
    private lateinit var panelList: ListView
    private lateinit var gAdapter: ArrayAdapter<String>
    private lateinit var lAdapter: ArrayAdapter<String>

    private var player: ExoPlayer? = null
    private var http: DefaultHttpDataSource.Factory? = null
    private var attempt = 0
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

    private var downX = 0f
    private var downY = 0f
    private var lastTap = 0L

    private var panelKind = Kind.LIVE
    private var panelKindList: List<Channel> = emptyList()
    private var panelGroupNames: List<String> = emptyList()
    private var panelGroupIdx = 0
    private var panelItems: List<Channel> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        view = findViewById(R.id.player)
        osd = findViewById(R.id.osd)
        osdName = findViewById(R.id.osdName)
        osdEpg = findViewById(R.id.osdEpg)
        topBar = findViewById(R.id.topBar)
        panel = findViewById(R.id.panel)
        panelGroups = findViewById(R.id.panelGroups)
        panelList = findViewById(R.id.panelList)
        idx = intent.getIntExtra("index", 0)

        view.setShowNextButton(false)
        view.setShowPreviousButton(false)
        view.controllerShowTimeoutMs = 3500
        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { vis ->
            topBar.visibility = if (vis == View.VISIBLE) View.VISIBLE else View.GONE
        })
        findViewById<Button>(R.id.btnAspect).setOnClickListener { toggleAspect() }
        findViewById<Button>(R.id.btnList).setOnClickListener { showPanel() }

        val ctx = this
        gAdapter = object : ArrayAdapter<String>(ctx, R.layout.row, ArrayList<String>()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.textSize = 15f
                v.setTextColor(if (position == panelGroupIdx) 0xFFFFC400.toInt() else Color.WHITE)
                return v
            }
        }
        lAdapter = object : ArrayAdapter<String>(ctx, R.layout.row, ArrayList<String>()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.textSize = 15f
                val cur = Session.playing.getOrNull(idx)?.url
                v.setTextColor(if (panelItems.getOrNull(position)?.url == cur) 0xFFFFC400.toInt() else Color.WHITE)
                return v
            }
        }
        panelGroups.adapter = gAdapter
        panelList.adapter = lAdapter
        panelGroups.setOnItemClickListener { _, _, pos, _ ->
            panelGroupIdx = pos
            gAdapter.notifyDataSetChanged()
            fillChannels()
        }
        panelList.setOnItemClickListener { _, _, pos, _ ->
            Session.playing = panelItems
            idx = pos
            hidePanel()
            play()
        }
        findViewById<Button>(R.id.tabLive).setOnClickListener { switchKind(Kind.LIVE) }
        findViewById<Button>(R.id.tabMovies).setOnClickListener { switchKind(Kind.MOVIE) }
        findViewById<Button>(R.id.tabSeries).setOnClickListener { switchKind(Kind.SERIES) }
    }

    override fun onStart() {
        super.onStart()
        val h = DefaultHttpDataSource.Factory()
            .setUserAgent(Net.UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        http = h
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(true)
        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, h), extractors))
            .build()
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (retryWithOtherFormat(error)) return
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
        attempt = 0
        startStream(ch)
        showOsd(ch)
    }

    /** نوع البث المتوقع من الرابط؛ null يعني ندع المشغّل يكتشفه. */
    private fun mimeHint(url: String): String? {
        val u = url.lowercase()
        val path = u.substringBefore('?')
        return when {
            path.endsWith(".m3u8") || u.contains("output=hls") || u.contains("type=m3u8") ||
                u.contains("format=m3u8") || u.contains("/hls/") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            path.endsWith(".ts") || u.contains("output=ts") || u.contains("output=mpegts") ||
                u.contains("type=ts") -> MimeTypes.VIDEO_MP2T
            else -> null
        }
    }

    private fun startStream(ch: Channel) {
        val f = http
        if (f != null) {
            f.setUserAgent(ch.headers["User-Agent"] ?: Net.UA)
            f.setDefaultRequestProperties(ch.headers.filterKeys { it != "User-Agent" })
        }
        val mime = when (attempt) {
            1 -> MimeTypes.APPLICATION_M3U8
            2 -> MimeTypes.VIDEO_MP2T
            else -> mimeHint(ch.url)
        }
        val item = MediaItem.Builder().setUri(ch.url).apply { if (mime != null) setMimeType(mime) }.build()
        player?.apply {
            setMediaItem(item)
            prepare()
            playWhenReady = true
        }
    }

    /** روابط بلا امتداد أو بتوكن: نجرّب HLS ثم MPEG-TS إذا فشل اكتشاف الصيغة. */
    private fun retryWithOtherFormat(error: PlaybackException): Boolean {
        val formatError = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
            error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
        if (!formatError || attempt >= 2) return false
        val ch = Session.playing.getOrNull(idx) ?: return false
        attempt++
        startStream(ch)
        return true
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

    // ---------- لوحة القنوات داخل المشغّل ----------

    private fun showPanel() {
        val cur = Session.playing.getOrNull(idx)
        panelKind = cur?.kind ?: Kind.LIVE
        fillGroups(cur?.group)
        panel.visibility = View.VISIBLE
        osd.visibility = View.GONE
        view.hideController()
        panelList.requestFocus()
    }

    private fun hidePanel() {
        panel.visibility = View.GONE
    }

    private fun switchKind(k: Kind) {
        panelKind = k
        fillGroups(null)
    }

    private fun fillGroups(select: String?) {
        panelKindList = Session.all.filter { it.kind == panelKind && !it.url.startsWith("xseries://") }
        panelGroupNames = panelKindList.map { it.group }.distinct()
        val i = if (select == null) 0 else panelGroupNames.indexOf(select)
        panelGroupIdx = if (i < 0) 0 else i
        gAdapter.clear()
        gAdapter.addAll(panelGroupNames)
        gAdapter.notifyDataSetChanged()
        panelGroups.setSelection(panelGroupIdx)
        fillChannels()
    }

    private fun fillChannels() {
        val key = panelGroupNames.getOrNull(panelGroupIdx)
        panelItems = if (key == null) emptyList() else panelKindList.filter { it.group == key }
        lAdapter.clear()
        lAdapter.addAll(panelItems.map { it.name })
        lAdapter.notifyDataSetChanged()
        val cur = Session.playing.getOrNull(idx)?.url
        val pos = panelItems.indexOfFirst { it.url == cur }
        if (pos >= 0) panelList.setSelection(pos)
    }

    override fun onBackPressed() {
        if (panel.visibility == View.VISIBLE) hidePanel() else super.onBackPressed()
    }

    // ---------- اللمس والأزرار ----------

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (panel.visibility == View.VISIBLE) return super.dispatchTouchEvent(ev)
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
                } else if (isLive() && dx > 200 && dx > abs(dy) * 1.5f) {
                    showPanel()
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
        if (panel.visibility == View.VISIBLE) return super.dispatchKeyEvent(e)
        if (e.action == KeyEvent.ACTION_DOWN && !view.isControllerFullyVisible) {
            when (e.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { step(1); return true }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { step(-1); return true }
                KeyEvent.KEYCODE_DPAD_UP -> if (isLive()) { step(1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (isLive()) { step(-1); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_LEFT ->
                    if (isLive()) { showPanel(); return true }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { toggleAspect(); return true }
            }
        }
        return super.dispatchKeyEvent(e)
    }
}
