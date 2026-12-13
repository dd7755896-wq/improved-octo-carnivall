package com.veltrix.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ChannelsActivity : Activity() {

    private var kind = "LIVE"
    private var base: List<Channel> = emptyList()
    private var groupKeys: List<String?> = emptyList()
    private var groupIdx = 0
    private var shown: List<Channel> = emptyList()
    private var favs: MutableSet<String> = HashSet()
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    private lateinit var search: EditText
    private lateinit var count: TextView
    private lateinit var grAdapter: ArrayAdapter<String>
    private lateinit var chAdapter: ChannelAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_channels)

        kind = intent.getStringExtra("kind") ?: "LIVE"
        favs = Favs.all(this)
        base = if (kind == "FAV") {
            Session.all.filter { it.url in favs }
        } else {
            Session.all.filter { it.kind.name == kind }
        }

        findViewById<TextView>(R.id.title).text = when (kind) {
            "LIVE" -> getString(R.string.live_tv)
            "MOVIE" -> getString(R.string.movies)
            "SERIES" -> getString(R.string.series)
            else -> getString(R.string.favorites)
        }
        count = findViewById(R.id.count)
        search = findViewById(R.id.search)

        val counts = base.groupingBy { it.group }.eachCount()
        val names = counts.keys.toList()
        groupKeys = listOf<String?>(null) + names
        val labels = ArrayList<String>()
        labels.add(getString(R.string.all) + " (" + base.size + ")")
        names.forEach { labels.add(it + " (" + counts[it] + ")") }

        val ctx = this
        grAdapter = object : ArrayAdapter<String>(ctx, R.layout.row, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val v = super.getView(position, convertView, parent) as TextView
                v.setTextColor(if (position == groupIdx) 0xFFFFC400.toInt() else Color.WHITE)
                return v
            }
        }
        val groupList = findViewById<ListView>(R.id.groups)
        groupList.adapter = grAdapter
        groupList.setOnItemClickListener { _, _, pos, _ ->
            groupIdx = pos
            grAdapter.notifyDataSetChanged()
            refilter()
        }

        chAdapter = ChannelAdapter()
        val list = findViewById<ListView>(R.id.list)
        list.adapter = chAdapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val ch = shown[pos]
            if (ch.url.startsWith("xseries://")) {
                openSeries(ch)
            } else {
                Session.playing = shown
                startActivity(Intent(this, PlayerActivity::class.java).putExtra("index", pos))
            }
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val ch = shown[pos]
            if (!favs.add(ch.url)) favs.remove(ch.url)
            Favs.save(this, favs)
            Toast.makeText(
                this,
                if (ch.url in favs) R.string.fav_added else R.string.fav_removed,
                Toast.LENGTH_SHORT
            ).show()
            chAdapter.notifyDataSetChanged()
            true
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refilter()
        })
        refilter()
    }

    override fun onResume() {
        super.onResume()
        Epg.listener = { chAdapter.notifyDataSetChanged() }
        chAdapter.notifyDataSetChanged()
    }

    override fun onPause() {
        super.onPause()
        Epg.listener = null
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
                            .setItems(eps.map { it.name }.toTypedArray()) { _, which ->
                                Session.playing = eps
                                startActivity(
                                    Intent(this, PlayerActivity::class.java).putExtra("index", which)
                                )
                            }
                            .show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, R.string.load_failed, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun refilter() {
        val q = search.text.toString().trim().lowercase()
        val key = groupKeys.getOrNull(groupIdx)
        shown = base.filter {
            (key == null || it.group == key) && (q.isEmpty() || it.name.lowercase().contains(q))
        }
        chAdapter.notifyDataSetChanged()
        count.text = shown.size.toString()
    }

    private inner class ChannelAdapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val v = convertView ?: layoutInflater.inflate(R.layout.row_channel, parent, false)
            val ch = shown[position]
            v.findViewById<TextView>(R.id.chName).text = ch.name
            Img.load(ch.logo, v.findViewById<ImageView>(R.id.chLogo), R.drawable.placeholder)

            val epgTv = v.findViewById<TextView>(R.id.chEpg)
            val now = if (ch.kind == Kind.LIVE) Epg.now(ch.tvgId) else null
            if (now != null) {
                epgTv.visibility = View.VISIBLE
                epgTv.text = timeFmt.format(Date(now.start)) + "-" + timeFmt.format(Date(now.stop)) + "  " + now.title
            } else {
                epgTv.visibility = View.GONE
            }
            v.findViewById<TextView>(R.id.chFav).visibility =
                if (ch.url in favs) View.VISIBLE else View.GONE
            return v
        }
    }
}
