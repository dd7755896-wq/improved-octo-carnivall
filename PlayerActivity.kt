package com.veltrix.tv

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : Activity() {

    private lateinit var view: PlayerView
    private lateinit var controls: View
    private lateinit var btnPlay: ImageView
    private lateinit var btnFavP: ImageView
    private lateinit var btnUnlock: ImageView
    private lateinit var chLogo: ImageView
    private lateinit var chTitle: TextView
    private lateinit var epgNow: TextView
    private lateinit var epgNext: TextView
    private lateinit var badge: TextView
    private lateinit var seekProg: SeekBar
    private lateinit var panel: View
    private lateinit var panelGroups: ListView
    private lateinit var panelList: ListView
    private lateinit var panelSearch: EditText
    private lateinit var gAdapter: ArrayAdapter<String>
    private lateinit var lAdapter: PanelAdapter

    private var rig: Stream.Rig? = null
    private var attempt = 0
    private var idx = 0
    private var modeIdx = 0
    private val modes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
        AspectRatioFrameLayout.RESIZE_MODE_FILL
    )
    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private var controlsVisible = false
    private var locked = false
    private var userSeeking = false
    private var downX = 0f
    private var downY = 0f

    private var panelKind = Kind.LIVE
    private var panelKindList: List<Channel> = emptyList()
    private var panelGroupNames: List<String> = emptyList()
    private var panelGroupIdx = 0
    private var panelItems: List<Channel> = emptyList()

    private val hideControlsTask = Runnable { hideControls() }
    private val hideUnlockTask = Runnable { btnUnlock.visibility = View.GONE }
    private val ticker = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        view = findViewById(R.id.player)
        controls = findViewById(R.id.controls)
        btnPlay = findViewById(R.id.btnPlay)
        btnFavP = findViewById(R.id.btnFavP)
        btnUnlock = findViewById(R.id.btnUnlock)
        chLogo = findViewById(R.id.chLogo)
        chTitle = findViewById(R.id.chTitle)
        epgNow = findViewById(R.id.epgNow)
        epgNext = findViewById(R.id.epgNext)
        badge = findViewById(R.id.badge)
        seekProg = findViewById(R.id.seekProg)
        panel = findViewById(R.id.panel)
        panelGroups = findViewById(R.id.panelGroups)
        panelList = findViewById(R.id.panelList)
        panelSearch = findViewById(R.id.panelSearch)
        idx = intent.getIntExtra("index", 0)

        findViewById<View>(R.id.tapLayer).setOnClickListener {
            if (panel.visibility == View.VISIBLE) {
                hidePanel()
            } else if (locked) {
                btnUnlock.visibility = View.VISIBLE
                handler.removeCallbacks(hideUnlockTask)
                handler.postDelayed(hideUnlockTask, 3000)
            } else if (controlsVisible) {
                hideControls()
            } else {
                showControls()
            }
        }
        btnUnlock.setOnClickListener {
            locked = false
            btnUnlock.visibility = View.GONE
            showControls()
        }

        findViewById<ImageView>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<ImageView>(R.id.btnList).setOnClickListener { showPanel(false) }
        findViewById<ImageView>(R.id.btnSearchP).setOnClickListener { showPanel(true) }
        findViewById<ImageView>(R.id.btnAspect).setOnClickListener { toggleAspect(); scheduleHide() }
        findViewById<ImageView>(R.id.btnLock).setOnClickListener {
            locked = true
            hideControls()
            Toast.makeText(this, R.string.locked, Toast.LENGTH_SHORT).show()
        }
        btnFavP.setOnClickListener { toggleFav(); scheduleHide() }
        btnPlay.setOnClickListener {
            rig?.player?.let { it.playWhenReady = !it.playWhenReady }
            updateProgress()
            scheduleHide()
        }
        findViewById<ImageView>(R.id.btnPrev).setOnClickListener { skip(-1) }
        findViewById<ImageView>(R.id.btnNext).setOnClickListener { skip(1) }

        setupSliders()
        seekProg.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser && !isLive()) {
                    rig?.player?.seekTo(p * 1000L)
                    scheduleHide()
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(s: SeekBar?) { userSeeking = false }
        })

        setupPanel()
    }

    private fun setupSliders() {
        val seekBright = findViewById<SeekBar>(R.id.seekBright)
        val seekVol = findViewById<SeekBar>(R.id.seekVol)

        seekBright.max = 100
        var b = window.attributes.screenBrightness
        if (b < 0f) {
            b = try {
                Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
            } catch (e: Exception) {
                0.5f
            }
        }
        seekBright.progress = (b * 100).toInt()
        seekBright.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    val lp = window.attributes
                    lp.screenBrightness = (p / 100f).coerceIn(0.03f, 1f)
                    window.attributes = lp
                    scheduleHide()
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        seekVol.max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        seekVol.progress = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        seekVol.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0)
                    scheduleHide()
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }

    override fun onStart() {
        super.onStart()
        val r = Stream.build(this)
        r.player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                val ch = Session.playing.getOrNull(idx)
                if (ch != null && Stream.isFormatError(error) && attempt < 2) {
                    attempt++
                    rig?.let { Stream.start(it, ch, attempt) }
                } else {
                    Toast.makeText(this@PlayerActivity, error.errorCodeName, Toast.LENGTH_LONG).show()
                }
            }
        })
        rig = r
        view.player = r.player
        play()
        handler.post(ticker)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(hideControlsTask)
        view.player = null
        rig?.player?.release()
        rig = null
    }

    // ---------- التشغيل ----------

    private fun isLive(): Boolean = Session.playing.getOrNull(idx)?.kind == Kind.LIVE

    private fun step(d: Int) {
        idx += d
        play()
    }

    private fun skip(dir: Int) {
        if (isLive()) {
            step(dir)
        } else {
            rig?.player?.let { it.seekTo((it.currentPosition + dir * 10000L).coerceAtLeast(0L)) }
        }
        scheduleHide()
    }

    private fun play() {
        val l = Session.playing
        if (l.isEmpty()) { finish(); return }
        idx = ((idx % l.size) + l.size) % l.size
        val ch = l[idx]
        attempt = 0
        Recents.add(this, ch.url)
        rig?.let { Stream.start(it, ch, 0) }
        seekProg.isEnabled = ch.kind != Kind.LIVE
        updateInfo(ch)
        if (!locked) showControls()
    }

    private fun updateInfo(ch: Channel) {
        chTitle.text = (idx + 1).toString() + "  " + ch.name
        Img.load(ch.logo, chLogo, R.drawable.placeholder)
        val noInfo = getString(R.string.no_information)
        val now = Epg.now(ch.tvgId)
        val next = Epg.next(ch.tvgId)
        epgNow.text = if (now != null) {
            timeFmt.format(Date(now.start)) + "-" + timeFmt.format(Date(now.stop)) + "  " + now.title
        } else {
            noInfo
        }
        epgNext.text = if (next != null) timeFmt.format(Date(next.start)) + "  " + next.title else noInfo
        btnFavP.setImageResource(
            if (ch.url in Favs.all(this)) R.drawable.ic_heart else R.drawable.ic_heart_border
        )
    }

    private fun toggleFav() {
        val ch = Session.playing.getOrNull(idx) ?: return
        val f = Favs.all(this)
        val added = f.add(ch.url)
        if (!added) f.remove(ch.url)
        Favs.save(this, f)
        Toast.makeText(this, if (added) R.string.fav_added else R.string.fav_removed, Toast.LENGTH_SHORT).show()
        updateInfo(ch)
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).toInt()
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
        } else {
            String.format(Locale.US, "%02d:%02d", m, sec)
        }
    }

    private fun updateProgress() {
        val p = rig?.player ?: return
        val ch = Session.playing.getOrNull(idx) ?: return
        btnPlay.setImageResource(if (p.playWhenReady) R.drawable.ic_pause else R.drawable.ic_play)
        val vs = p.videoSize
        val res = if (vs.width > 0) vs.width.toString() + "x" + vs.height else ""
        if (ch.kind == Kind.LIVE) {
            val now = Epg.now(ch.tvgId)
            seekProg.max = 1000
            seekProg.progress = if (now != null && now.stop > now.start) {
                (((System.currentTimeMillis() - now.start) * 1000) / (now.stop - now.start)).toInt().coerceIn(0, 1000)
            } else {
                0
            }
            val txt = "● LIVE" + (if (res.isNotEmpty()) "  |  " + res else "")
            val sp = SpannableString(txt)
            sp.setSpan(ForegroundColorSpan(Color.parseColor("#FF3B30")), 0, 6, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            badge.text = sp
        } else {
            val dur = p.duration
            if (dur > 0 && !userSeeking) {
                seekProg.max = (dur / 1000).toInt()
                seekProg.progress = (p.currentPosition / 1000).toInt()
            }
            badge.text = fmt(p.currentPosition) + " / " + (if (dur > 0) fmt(dur) else "--:--") +
                (if (res.isNotEmpty()) "  |  " + res else "")
        }
    }

    private fun toggleAspect() {
        modeIdx = (modeIdx + 1) % modes.size
        view.resizeMode = modes[modeIdx]
    }

    // ---------- أزرار التحكم ----------

    private fun showControls() {
        controls.visibility = View.VISIBLE
        controlsVisible = true
        scheduleHide()
        btnPlay.requestFocus()
    }

    private fun hideControls() {
        controls.visibility = View.GONE
        controlsVisible = false
        handler.removeCallbacks(hideControlsTask)
    }

    private fun scheduleHide() {
        handler.removeCallbacks(hideControlsTask)
        handler.postDelayed(hideControlsTask, 5000)
    }

    // ---------- لوحة القنوات ----------

    private fun setupPanel() {
        val ctx = this
        gAdapter = object : ArrayAdapter<String>(ctx, R.layout.row, ArrayList<String>()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.textSize = 15f
                v.setTextColor(if (position == panelGroupIdx) 0xFFFFE600.toInt() else Color.WHITE)
                return v
            }
        }
        lAdapter = PanelAdapter()
        panelGroups.adapter = gAdapter
        panelList.adapter = lAdapter
        panelGroups.setOnItemClickListener { _, _, pos, _ ->
            panelGroupIdx = pos
            gAdapter.notifyDataSetChanged()
            fillChannels()
            panelList.requestFocus()
        }
        panelGroups.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                panelList.requestFocus()
                true
            } else {
                false
            }
        }
        panelList.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                panelGroups.requestFocus()
                true
            } else {
                false
            }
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
        panelSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = fillChannels()
        })
    }

    private fun showPanel(focusSearch: Boolean) {
        val cur = Session.playing.getOrNull(idx)
        panelKind = cur?.kind ?: Kind.LIVE
        panelSearch.setText("")
        fillGroups(cur?.group)
        panel.visibility = View.VISIBLE
        hideControls()
        if (focusSearch) panelSearch.requestFocus() else panelList.requestFocus()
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
        val q = panelSearch.text.toString().trim().lowercase()
        val key = panelGroupNames.getOrNull(panelGroupIdx)
        var items: List<Channel> = if (q.isNotEmpty()) {
            panelKindList
        } else if (key == null) {
            emptyList()
        } else {
            panelKindList.filter { it.group == key }
        }
        if (q.isNotEmpty()) items = items.filter { it.name.lowercase().contains(q) }
        panelItems = items
        lAdapter.notifyDataSetChanged()
        val cur = Session.playing.getOrNull(idx)?.url
        val pos = panelItems.indexOfFirst { it.url == cur }
        if (pos >= 0) panelList.setSelection(pos)
    }

    override fun onBackPressed() {
        when {
            panel.visibility == View.VISIBLE -> hidePanel()
            locked -> {
                btnUnlock.visibility = View.VISIBLE
                handler.removeCallbacks(hideUnlockTask)
                handler.postDelayed(hideUnlockTask, 3000)
            }
            controlsVisible -> hideControls()
            else -> super.onBackPressed()
        }
    }

    // ---------- اللمس والأزرار ----------

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (panel.visibility != View.VISIBLE && !locked) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.x
                    downY = ev.y
                }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    // السحب العمودي في وسط الشاشة فقط، حتى لا يتعارض مع المنزلقين الجانبيين
                    val mid = downX > view.width * 0.2f && downX < view.width * 0.8f
                    if (isLive() && mid && abs(dy) > 150 && abs(dy) > abs(dx) * 1.5f) {
                        step(if (dy < 0) 1 else -1)
                    } else if (isLive() && downX < view.width * 0.2f && dx > 200 && dx > abs(dy) * 1.5f) {
                        showPanel(false)
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (panel.visibility == View.VISIBLE) return super.dispatchKeyEvent(e)
        if (e.keyCode == KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(e)
        if (locked) return true
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (controlsVisible) {
                scheduleHide()
            } else {
                when (e.keyCode) {
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { step(1); return true }
                    KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { step(-1); return true }
                    KeyEvent.KEYCODE_DPAD_UP -> if (isLive()) { step(1); return true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (isLive()) { step(-1); return true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (isLive()) { showPanel(false); return true }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        showControls()
                        return true
                    }
                    KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { toggleAspect(); return true }
                }
            }
        }
        return super.dispatchKeyEvent(e)
    }

    private inner class PanelAdapter : BaseAdapter() {
        override fun getCount() = panelItems.size
        override fun getItem(position: Int): Any = panelItems[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.row_panel, parent, false)
            val ch = panelItems[position]
            Img.load(ch.logo, v.findViewById<ImageView>(R.id.pLogo), R.drawable.placeholder)
            val t = v.findViewById<TextView>(R.id.pName)
            t.text = ch.name
            val cur = Session.playing.getOrNull(idx)?.url
            t.setTextColor(if (ch.url == cur) 0xFFFFE600.toInt() else Color.WHITE)
            return v
        }
    }
}
