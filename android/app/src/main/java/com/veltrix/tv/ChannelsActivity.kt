package com.veltrix.tv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader

class ChannelsActivity : Activity() {

    private var all: List<Channel> = emptyList()
    private var shown: List<Channel> = emptyList()
    private var groups: List<String> = emptyList()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var spinner: Spinner
    private lateinit var search: EditText
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_channels)

        findViewById<TextView>(R.id.title).text = intent.getStringExtra("name") ?: ""
        status = findViewById(R.id.status)
        spinner = findViewById(R.id.groups)
        search = findViewById(R.id.search)

        adapter = ArrayAdapter(this, R.layout.row, ArrayList<String>())
        val list = findViewById<ListView>(R.id.list)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            Session.playing = shown
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("index", pos))
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = refilter()
        })

        val url = intent.getStringExtra("url") ?: return finish()
        status.text = getString(R.string.loading)
        Thread {
            try {
                val channels = BufferedReader(InputStreamReader(Net.open(url, 30000), Charsets.UTF_8), 65536)
                    .use { M3u.parse(it) }
                runOnUiThread { setData(channels) }
            } catch (e: Exception) {
                runOnUiThread { status.text = getString(R.string.load_failed) + ": " + e.message }
            }
        }.start()
    }

    private fun setData(channels: List<Channel>) {
        all = channels
        groups = listOf(getString(R.string.all)) + channels.map { it.group }.distinct().sorted()
        val sa = ArrayAdapter(this, android.R.layout.simple_spinner_item, groups)
        sa.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = sa
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = refilter()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        refilter()
    }

    private fun refilter() {
        val q = search.text.toString().trim().lowercase()
        val g = spinner.selectedItemPosition.coerceAtLeast(0)
        shown = all.filter {
            (g == 0 || groups.getOrNull(g) == it.group) &&
                (q.isEmpty() || it.name.lowercase().contains(q))
        }
        adapter.clear()
        adapter.addAll(shown.map { it.name })
        status.text = if (all.isEmpty()) "" else "${shown.size} / ${all.size}"
    }
}
