package com.veltrix.tv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader

class SectionsActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var tLive: Button
    private lateinit var tMovies: Button
    private lateinit var tSeries: Button
    private lateinit var tFav: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sections)

        findViewById<TextView>(R.id.title).text = intent.getStringExtra("name") ?: ""
        status = findViewById(R.id.status)
        progress = findViewById(R.id.progress)
        tLive = findViewById(R.id.tileLive)
        tMovies = findViewById(R.id.tileMovies)
        tSeries = findViewById(R.id.tileSeries)
        tFav = findViewById(R.id.tileFav)

        tLive.setOnClickListener { open("LIVE") }
        tMovies.setOnClickListener { open("MOVIE") }
        tSeries.setOnClickListener { open("SERIES") }
        tFav.setOnClickListener { open("FAV") }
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
        if (Session.all.isNotEmpty()) bind()
    }

    private fun open(kind: String) {
        startActivity(Intent(this, ChannelsActivity::class.java).putExtra("kind", kind))
    }

    private fun setTilesEnabled(on: Boolean) {
        listOf(tLive, tMovies, tSeries, tFav).forEach { it.isEnabled = on; it.alpha = if (on) 1f else 0.4f }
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
                    } catch (e: Exception) {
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
                    Thread { try { Epg.load(epg) } catch (e: Exception) { } }.start()
                }
                runOnUiThread { bind() }
            } catch (e: Exception) {
                runOnUiThread {
                    progress.visibility = View.GONE
                    status.text = getString(R.string.load_failed) + ": " + e.message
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
        tLive.text = getString(R.string.live_tv) + "\n" + all.count { it.kind == Kind.LIVE }
        tMovies.text = getString(R.string.movies) + "\n" + all.count { it.kind == Kind.MOVIE }
        tSeries.text = getString(R.string.series) + "\n" + all.count { it.kind == Kind.SERIES }
        tFav.text = getString(R.string.favorites) + "\n" + all.count { it.url in favs }
        status.text = ""
        setTilesEnabled(true)
        tLive.requestFocus()
    }
}
