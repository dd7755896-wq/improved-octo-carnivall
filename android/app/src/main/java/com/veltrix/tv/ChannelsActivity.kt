package com.veltrix.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** تصفّح القنوات والأفلام والمسلسلات: قائمة علوية، أقسام بالأعداد، شبكة بوسترات، ومعاينة للمباشر. */
@androidx.annotation.OptIn(UnstableApi::class)
class ChannelsActivity : Activity() {

    private class Cat(val type: Int, val key: String?, val label: String, val count: Int)

    companion object {
        private const val T_RECENT = 0
        private const val T_ALL = 1
        private const val T_FAV = 2
        private const val T_ACCOUNT = 3
        private const val T_GROUP = 4
        private val YELLOW = 0xFFFFE600.toInt()
        private val WHITE = 0xFFFFFFFF.toInt()
    }

    private var kind = Kind.LIVE
    private var base: List<Channel> = emptyList()
    private var cats: List<Cat> = emptyList()
    private var catIdx = 1
    private var shown: List<Channel> = emptyList()
    private var favs: MutableSet<String> = HashSet()
    private var sortMode = 0
    private var previewIdx = -1
    private var attempt = 0
    private var rig: Stream.Rig? = null
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    private lateinit var search: EditText
    private lateinit var liveRoot: View
    private lateinit var vodRoot: View
    private lateinit var liveCats: ListView
    private lateinit var liveList: ListView
    private lateinit var vodCats: ListView
    private lateinit var grid: GridView
    private lateinit var preview: PlayerView
    private lateinit var pvTitle: TextView
    private lateinit var pvEpg: TextView
    private lateinit var btnFav: Button
    private lateinit var count: TextView
    private lateinit var sortSpinner: Spinner
    private lateinit var tabLive: TextView
    private lateinit var tabMovies: TextView
    private lateinit var tabSeries: TextView
    private lateinit var catAdapterLive: CatAdapter
    private lateinit var catAdapterVod: CatAdapter
    private lateinit var liveAdapter: LiveAdapter
    private lateinit var posterAdapter: PosterAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_channels)

        search = findViewById(R.id.search)
        liveRoot = findViewById(R.id.liveRoot)
        vodRoot = findViewById(R.id.vodRoot)
        liveCats = findViewById(R.id.liveCats)
        liveList = findViewById(R.id.liveList)
        vodCats = findViewById(R.id.vodCats)
        grid = findViewById(R.id.grid)
        preview = findViewById(R.id.preview)
        pvTitle = findViewById(R.id.pvTitle)
        pvEpg = findViewById(R.id.pvEpg)
        btnFav = findViewById(R.id.btnFav)
        count = findViewById(R.id.count)
        sortSpinner = findViewById(R.id.sort)
        tabLive = findViewById(R.id.tabLive)
        tabMovies = findViewById(R.id.tabMovies)
        tabSeries = findViewById(R.id.tabSeries)

        findViewById<TextView>(R.id.tabHome).setOnClickListener { finish() }
        tabLive.setOnClickListener { setKind(Kind.LIVE, null) }
        tabMovies.setOnClickListener { setKind(Kind.MOVIE, null) }
        tabSeries.setOnClickListener { setKind(Kind.SERIES, null) }
        findViewById<TextView>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.btnSearch).setOnClickListener { search.requestFocus() }

        catAdapterLive = CatAdapter()
        catAdapterVod = CatAdapter()
        liveAdapter = LiveAdapter()
        posterAdapter = PosterAdapter()
        liveCats.adapter = catAdapterLive
        vodCats.adapter = catAdapterVod
        liveList.adapter = liveAdapter
        grid.adapter = posterAdapter

        // تنقّل مباشر بالريموت: يمين من الباقات إلى العناصر، ويسار للعودة
        val toItems = View.OnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && shown.isNotEmpty()) {
                focusItems()
                true
            } else {
                false
            }
        }
        liveCats.setOnKeyListener(toItems)
        vodCats.setOnKeyListener(toItems)
        liveList.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                liveCats.requestFocus()
                true
            } else {
                false
            }
        }
        grid.setOnKeyListener { _, keyCode, event ->
            val nc = grid.numColumns.coerceAtLeast(1)
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
                grid.selectedItemPosition % nc <= 0
            ) {
                vodCats.requestFocus()
                true
            } else {
                false
            }
        }

        liveCats.setOnItemClickListener { _, _, pos, _ -> onCatClick(pos) }
        vodCats.setOnItemClickListener { _, _, pos, _ -> onCatClick(pos) }

        liveList.setOnItemClickListener { _, _, pos, _ ->
            if (pos == previewIdx && rig != null) {
                openFull(pos)
            } else {
                previewIdx = pos
                playPreview(shown[pos])
                liveAdapter.notifyDataSetChanged()
            }
        }
        liveList.setOnItemLongClickListener { _, _, pos, _ ->
            toggleFav(shown[pos])
            true
        }
        grid.setOnItemClickListener { _, _, pos, _ ->
            val ch = shown[pos]
            if (ch.url.startsWith("xseries://")) openSeries(ch) else openFull(pos)
        }
        grid.setOnItemLongClickListener { _, _, pos, _ ->
            toggleFav(shown[pos])
            true
        }
        preview.setOnClickListener { if (previewIdx >= 0) openFull(previewIdx) }
        findViewById<Button>(R.id.btnFull).setOnClickListener { if (previewIdx >= 0) openFull(previewIdx) }
        btnFav.setOnClickListener {
            if (previewIdx in shown.indices) toggleFav(shown[previewIdx])
        }

        val sortAdapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_item,
            listOf(getString(R.string.order_added), getString(R.string.order_az), getString(R.string.order_za))
        )
        sortAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        sortSpinner.adapter = sortAdapter
        sortSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != sortMode) {
                    sortMode = pos
                    refilter()
                }
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refilter()
        })

        val k = when (intent.getStringExtra("kind")) {
            "MOVIE" -> Kind.MOVIE
            "SERIES" -> Kind.SERIES
            else -> Kind.LIVE
        }
        setKind(k, if (intent.getBooleanExtra("fav", false)) T_FAV else null)
    }

    override fun onResume() {
        super.onResume()
        Epg.listener = { liveAdapter.notifyDataSetChanged() }
        favs = Favs.all(this)
        if (cats.isNotEmpty()) {
            buildCats()
            catAdapterLive.notifyDataSetChanged()
            catAdapterVod.notifyDataSetChanged()
            refilter()
        }
    }

    override fun onPause() {
        super.onPause()
        Epg.listener = null
    }

    override fun onStop() {
        super.onStop()
        releasePlayer()
    }

    // ---------- الأقسام ----------

    private fun setKind(k: Kind, startType: Int?) {
        kind = k
        releasePlayer()
        previewIdx = -1
        pvTitle.text = ""
        pvEpg.text = ""
        favs = Favs.all(this)
        buildCats()
        catIdx = cats.indexOfFirst { it.type == (startType ?: T_ALL) }.let { if (it < 0) 1 else it }
        liveRoot.visibility = if (k == Kind.LIVE) View.VISIBLE else View.GONE
        vodRoot.visibility = if (k == Kind.LIVE) View.GONE else View.VISIBLE
        tabLive.setTextColor(if (k == Kind.LIVE) YELLOW else WHITE)
        tabMovies.setTextColor(if (k == Kind.MOVIE) YELLOW else WHITE)
        tabSeries.setTextColor(if (k == Kind.SERIES) YELLOW else WHITE)
        search.setText("")
        catAdapterLive.notifyDataSetChanged()
        catAdapterVod.notifyDataSetChanged()
        refilter()
        (if (k == Kind.LIVE) liveCats else vodCats).requestFocus()
    }

    private fun buildCats() {
        base = Session.all.filter { it.kind == kind }
        val counts = base.groupingBy { it.group }.eachCount()
        val recent = Recents.all(this).toSet()
        val list = ArrayList<Cat>()
        list.add(
            Cat(
                T_RECENT, null,
                getString(if (kind == Kind.LIVE) R.string.recently_viewed else R.string.resume),
                base.count { it.url in recent }
            )
        )
        list.add(Cat(T_ALL, null, getString(R.string.all), base.size))
        list.add(Cat(T_FAV, null, getString(R.string.favorite), base.count { it.url in favs }))
        if (kind == Kind.LIVE) list.add(Cat(T_ACCOUNT, null, getString(R.string.account_info), 1))
        for ((g, n) in counts) list.add(Cat(T_GROUP, g, g, n))
        cats = list
    }

    private fun onCatClick(pos: Int) {
        val c = cats[pos]
        if (c.type == T_ACCOUNT) {
            showAccount()
            return
        }
        catIdx = pos
        catAdapterLive.notifyDataSetChanged()
        catAdapterVod.notifyDataSetChanged()
        refilter()
        focusItems()
    }

    private fun focusItems() {
        if (shown.isEmpty()) return
        if (kind == Kind.LIVE) {
            liveList.requestFocus()
            liveList.setSelection(0)
        } else {
            grid.requestFocus()
            grid.setSelection(0)
        }
    }

    private fun refilter() {
        if (cats.isEmpty()) return
        val q = search.text.toString().trim().lowercase()
        val cat = cats.getOrNull(catIdx)
        var l: List<Channel> = when (cat?.type) {
            T_RECENT -> {
                val m = base.associateBy { it.url }
                Recents.all(this).mapNotNull { m[it] }
            }
            T_FAV -> base.filter { it.url in favs }
            T_GROUP -> base.filter { it.group == cat?.key }
            else -> base
        }
        if (q.isNotEmpty()) l = l.filter { it.name.lowercase().contains(q) }
        if (kind != Kind.LIVE) {
            if (sortMode == 1) {
                l = l.sortedBy { it.name.lowercase() }
            } else if (sortMode == 2) {
                l = l.sortedByDescending { it.name.lowercase() }
            }
        }
        shown = l
        if (previewIdx >= shown.size) previewIdx = -1
        liveAdapter.notifyDataSetChanged()
        posterAdapter.notifyDataSetChanged()
        count.text = (cat?.label ?: "") + "(" + shown.size + ")"
    }

    // ---------- الإجراءات ----------

    private fun toggleFav(ch: Channel) {
        val added = favs.add(ch.url)
        if (!added) favs.remove(ch.url)
        Favs.save(this, favs)
        Toast.makeText(this, if (added) R.string.fav_added else R.string.fav_removed, Toast.LENGTH_SHORT).show()
        buildCats()
        catAdapterLive.notifyDataSetChanged()
        catAdapterVod.notifyDataSetChanged()
        refilter()
        updateFavButton(ch)
    }

    private fun updateFavButton(ch: Channel?) {
        btnFav.setText(if (ch != null && ch.url in favs) R.string.remove_fav else R.string.add_to_fav)
    }

    private fun openFull(pos: Int) {
        releasePlayer()
        Session.playing = shown
        startActivity(Intent(this, PlayerActivity::class.java).putExtra("index", pos))
    }

    private fun openSeries(ch: Channel) {
        val creds = Xtream.parse(Session.url) ?: return
        val id = ch.url.removePrefix("xseries://")
        Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val eps = Xtream.episodes(creds, id, ch)
                runOnUiThread {
                    if (eps.isEmpty()) {
                        Toast.makeText(this, R.string.load_failed, Toast.LENGTH_LONG).show()
                    } else {
                        AlertDialog.Builder(this)
                            .setTitle(ch.name)
                            .setAdapter(EpisodeAdapter(eps)) { _, which ->
                                Session.playing = eps
                                startActivity(
                                    Intent(this, PlayerActivity::class.java).putExtra("index", which)
                                )
                            }
                            .show()
                    }
                }
            } catch (e: Throwable) {
                runOnUiThread { Toast.makeText(this, R.string.load_failed, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun showAccount() {
        val c = Xtream.parse(Session.url)
        if (c == null) {
            AlertDialog.Builder(this).setTitle(R.string.account_info)
                .setMessage(R.string.no_account)
                .setPositiveButton(android.R.string.ok, null).show()
            return
        }
        Thread {
            try {
                val ui = JSONObject(Net.getText(c.api)).optJSONObject("user_info")
                val sb = StringBuilder()
                if (ui != null) {
                    val exp = ui.optString("exp_date").toLongOrNull()
                    val expTxt = if (exp != null) {
                        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(exp * 1000))
                    } else {
                        getString(R.string.unlimited)
                    }
                    sb.append(getString(R.string.user_lbl)).append(": ").append(ui.optString("username")).append('\n')
                    sb.append(getString(R.string.status_lbl)).append(": ").append(ui.optString("status")).append('\n')
                    sb.append(getString(R.string.expiry_lbl)).append(": ").append(expTxt).append('\n')
                    sb.append(getString(R.string.conn_lbl)).append(": ")
                        .append(ui.optString("active_cons")).append(" / ").append(ui.optString("max_connections"))
                }
                runOnUiThread {
                    AlertDialog.Builder(this).setTitle(R.string.account_info)
                        .setMessage(sb.toString())
                        .setPositiveButton(android.R.string.ok, null).show()
                }
            } catch (e: Throwable) {
                runOnUiThread { Toast.makeText(this, R.string.conn_failed, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    // ---------- معاينة المباشر ----------

    private fun playPreview(ch: Channel) {
        var r = rig
        if (r == null) {
            r = Stream.build(this)
            r.player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    val cur = shown.getOrNull(previewIdx)
                    if (cur != null && Stream.isFormatError(error) && attempt < 2) {
                        attempt++
                        rig?.let { Stream.start(it, cur, attempt) }
                    } else {
                        Toast.makeText(this@ChannelsActivity, error.errorCodeName, Toast.LENGTH_SHORT).show()
                    }
                }
            })
            rig = r
            preview.player = r.player
        }
        attempt = 0
        Stream.start(r, ch, 0)
        pvTitle.text = ch.name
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
        pvEpg.text = sb.toString()
        updateFavButton(ch)
    }

    private fun releasePlayer() {
        preview.player = null
        rig?.player?.release()
        rig = null
    }

    // ---------- المحوّلات ----------

    private inner class CatAdapter : BaseAdapter() {
        override fun getCount() = cats.size
        override fun getItem(position: Int): Any = cats[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.row_cat, parent, false)
            val c = cats[position]
            val color = if (position == catIdx) YELLOW else WHITE
            val n = v.findViewById<TextView>(R.id.catName)
            n.text = c.label
            n.setTextColor(color)
            val k = v.findViewById<TextView>(R.id.catCount)
            k.text = c.count.toString()
            k.setTextColor(color)
            return v
        }
    }

    private inner class LiveAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.row_live, parent, false)
            val ch = shown[position]
            v.findViewById<TextView>(R.id.liveNum).text = (position + 1).toString()
            Img.load(ch.logo, v.findViewById<ImageView>(R.id.liveLogo), R.drawable.placeholder)
            val name = v.findViewById<TextView>(R.id.liveName)
            name.text = ch.name
            name.setTextColor(if (position == previewIdx) YELLOW else WHITE)
            val epgTv = v.findViewById<TextView>(R.id.liveEpg)
            val now = Epg.now(ch.tvgId)
            if (now != null) {
                epgTv.visibility = View.VISIBLE
                epgTv.text = timeFmt.format(Date(now.start)) + "-" + timeFmt.format(Date(now.stop)) + "  " + now.title
            } else {
                epgTv.visibility = View.GONE
            }
            v.findViewById<TextView>(R.id.liveFav).visibility = if (ch.url in favs) View.VISIBLE else View.GONE
            return v
        }
    }

    private inner class PosterAdapter : BaseAdapter() {
        override fun getCount() = if (kind == Kind.LIVE) 0 else shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.item_poster, parent, false)
            val ch = shown[position]
            Img.load(ch.logo, v.findViewById<ImageView>(R.id.posterImg), R.drawable.placeholder)
            v.findViewById<TextView>(R.id.posterTitle).text = (if (ch.url in favs) "★ " else "") + ch.name
            return v
        }
    }

    private inner class EpisodeAdapter(private val items: List<Channel>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.row_panel, parent, false)
            val ch = items[position]
            Img.load(ch.logo, v.findViewById<ImageView>(R.id.pLogo), R.drawable.placeholder)
            v.findViewById<TextView>(R.id.pName).text = ch.name
            return v
        }
    }
}
