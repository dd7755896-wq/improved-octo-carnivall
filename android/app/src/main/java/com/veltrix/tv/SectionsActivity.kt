package com.veltrix.tv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader

/** الشاشة الرئيسية: بطاقات القنوات والأفلام والمسلسلات والمفضلة والقوائم وإضافة قائمة. */
class SectionsActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var cLive: TextView
    private lateinit var cMovies: TextView
    private lateinit var cSeries: TextView
    private lateinit var cFav: TextView
    private var kindTiles: List<View> = emptyList()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun addTile(
        row: LinearLayout, icon: Int, title: Int, bg: Int, withCount: Boolean, onClick: () -> Unit
    ): View {
        val v = layoutInflater.inflate(R.layout.tile, row, false)
        v.setBackgroundResource(bg)
        v.findViewById<ImageView>(R.id.tileIcon).setImageResource(icon)
        v.findViewById<TextView>(R.id.tileTitle).setText(title)
        if (!withCount) v.findViewById<TextView>(R.id.tileCount).visibility = View.GONE
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        lp.setMargins(dp(5), dp(5), dp(5), dp(5))
        v.layoutParams = lp
        v.setOnClickListener { onClick() }
        row.addView(v)
        return v
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sections)

        findViewById<TextView>(R.id.title).text = intent.getStringExtra("name") ?: ""
        findViewById<TextView>(R.id.devInfo).text =
            "MAC  " + Device.mac(this) + "     KEY  " + Device.key(this)
        status = findViewById(R.id.status)
        progress = findViewById(R.id.progress)
        findViewById<Button>(R.id.btnWa).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + Config.WHATSAPP)))
        }

        val row1 = findViewById<LinearLayout>(R.id.row1)
        val row2 = findViewById<LinearLayout>(R.id.row2)

        val tLive = addTile(row1, R.drawable.ic_tile_live, R.string.live_tv, R.drawable.tile_blue, true) { open("LIVE") }
        val tMovies = addTile(row1, R.drawable.ic_tile_movie, R.string.movies, R.drawable.tile_orange, true) { open("MOVIE") }
        val tSeries = addTile(row1, R.drawable.ic_tile_series, R.string.series, R.drawable.tile_purple, true) { open("SERIES") }
        val tFav = addTile(row2, R.drawable.ic_tile_fav, R.string.favorites, R.drawable.tile_gold, true) { openFavs() }
        addTile(row2, R.drawable.ic_tile_list, R.string.playlists, R.drawable.tile_teal, false) {
            startActivity(Intent(this, MainActivity::class.java).putExtra("manage", true))
        }
        addTile(row2, R.drawable.ic_tile_add, R.string.add_playlist, R.drawable.tile_green, false) {
            startActivity(
                Intent(this, MainActivity::class.java).putExtra("manage", true).putExtra("add", true)
            )
        }
        cLive = tLive.findViewById(R.id.tileCount)
        cMovies = tMovies.findViewById(R.id.tileCount)
        cSeries = tSeries.findViewById(R.id.tileCount)
        cFav = tFav.findViewById(R.id.tileCount)
        kindTiles = listOf(tLive, tMovies, tSeries, tFav)
        setTilesEnabled(false)

        val url = intent.getStringExtra("url") ?: return finish()
        if (Session.url == url && Session.all.isNotEmpty()) {
            bind()
        } else {
            load(url)
        }
    }

    override fun onResume() {
        super.onResume()
        Panel.register(this)
        if (Session.all.isNotEmpty()) bind()
    }

    private fun openFavs() {
        val favs = Favs.all(this)
        val k = when {
            Session.all.any { it.kind == Kind.LIVE && it.url in favs } -> "LIVE"
            Session.all.any { it.kind == Kind.MOVIE && it.url in favs } -> "MOVIE"
            Session.all.any { it.kind == Kind.SERIES && it.url in favs } -> "SERIES"
            else -> "LIVE"
        }
        startActivity(Intent(this, ChannelsActivity::class.java).putExtra("kind", k).putExtra("fav", true))
    }

    private fun open(kind: String) {
        startActivity(Intent(this, ChannelsActivity::class.java).putExtra("kind", kind))
    }

    private fun setTilesEnabled(on: Boolean) {
        kindTiles.forEach { it.isEnabled = on; it.alpha = if (on) 1f else 0.55f }
    }

    private fun load(url: String) {
        status.text = getString(R.string.loading)
        progress.visibility = View.VISIBLE
        Thread {
            try {
                var list: List<Channel>? = null
                var epgUrl: String? = null
                val x = Xtream.parse(url)
                if (x != null) {
                    try {
                        val l = Xtream.load(x)
                        if (l.isNotEmpty()) list = l
                    } catch (e: Throwable) {
                    }
                }
                if (list == null) {
                    val res = BufferedReader(InputStreamReader(Net.open(url, 30000), Charsets.UTF_8), 65536)
                        .use { M3u.parse(it, url) }
                    list = res.channels
                    epgUrl = res.epgUrl
                }
                Session.set(url, list ?: emptyList())
                val epg = epgUrl ?: deriveEpg(url)
                if (epg != null) {
                    Thread { try { Epg.load(epg) } catch (e: Throwable) { } }.start()
                }
                runOnUiThread { bind() }
            } catch (e: Throwable) {
                runOnUiThread {
                    progress.visibility = View.GONE
                    status.text = getString(R.string.load_failed) + ": " + (e.message ?: e.javaClass.simpleName)
                }
            }
        }.start()
    }

    /** لقوائم Xtream: نبني رابط XMLTV من رابط get.php. */
    private fun deriveEpg(url: String): String? {
        if (!url.contains("get.php")) return null
        val u = Uri.parse(url)
        val user = u.getQueryParameter("username") ?: return null
        val pass = u.getQueryParameter("password") ?: return null
        val base = url.substringBefore("get.php")
        return base + "xmltv.php?username=" + Uri.encode(user) + "&password=" + Uri.encode(pass)
    }

    private fun bind() {
        progress.visibility = View.GONE
        val all = Session.all
        val favs = Favs.all(this)
        cLive.text = all.count { it.kind == Kind.LIVE }.toString()
        cMovies.text = all.count { it.kind == Kind.MOVIE }.toString()
        cSeries.text = all.count { it.kind == Kind.SERIES }.toString()
        cFav.text = all.count { it.url in favs }.toString()
        status.text = ""
        setTilesEnabled(true)
        kindTiles.firstOrNull()?.requestFocus()
    }
}
