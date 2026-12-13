package com.veltrix.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {

    private data class Pl(val name: String, val url: String, val local: Boolean)

    private var lists: List<Pl> = emptyList()
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var status: TextView

    companion object {
        private const val REQ_FILE = 11
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<TextView>(R.id.mac).text = Device.mac(this)
        findViewById<TextView>(R.id.key).text = Device.key(this)
        status = findViewById(R.id.status)

        val waLink = "https://wa.me/" + Config.WHATSAPP
        try {
            findViewById<ImageView>(R.id.qrWa).setImageBitmap(qr(waLink, 360))
        } catch (e: Exception) {
        }

        adapter = ArrayAdapter(this, R.layout.row, ArrayList<String>())
        val list = findViewById<ListView>(R.id.list)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ ->
            val p = lists[pos]
            startActivity(
                Intent(this, SectionsActivity::class.java)
                    .putExtra("name", p.name)
                    .putExtra("url", p.url)
            )
        }
        list.setOnItemLongClickListener { _, _, pos, _ ->
            val p = lists[pos]
            if (p.local) confirmDelete(p)
            true
        }

        findViewById<Button>(R.id.btnRefresh).setOnClickListener { load() }
        findViewById<Button>(R.id.btnAdd).setOnClickListener { addChooser() }
        findViewById<Button>(R.id.btnWa).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waLink)))
        }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun qr(text: String, px: Int): Bitmap {
        val m = QRCodeWriter().encode(
            text, BarcodeFormat.QR_CODE, px, px,
            mapOf(EncodeHintType.MARGIN to 1)
        )
        val w = m.width
        val h = m.height
        val pixels = IntArray(w * h) { i -> if (m.get(i % w, i / w)) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun prefs() = getSharedPreferences("veltrix", MODE_PRIVATE)

    private fun localLists(): List<Pl> {
        val a = JSONArray(prefs().getString("local", "[]"))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Pl(o.getString("name"), o.getString("url"), true)
        }
    }

    private fun saveLocal(l: List<Pl>) {
        val a = JSONArray()
        l.forEach { a.put(JSONObject().put("name", it.name).put("url", it.url)) }
        prefs().edit().putString("local", a.toString()).apply()
    }

    private fun load() {
        status.text = getString(R.string.loading)
        val mac = Device.mac(this)
        val key = Device.key(this)
        Thread {
            var remote: List<Pl> = emptyList()
            var err: String? = null
            try {
                val u = "${Config.PANEL_URL}/api/playlists?mac=${Uri.encode(mac)}&key=${Uri.encode(key)}"
                val arr = JSONObject(Net.getText(u)).getJSONArray("playlists")
                remote = (0 until arr.length()).map {
                    val o = arr.getJSONObject(it)
                    Pl(o.getString("name"), o.getString("url"), false)
                }
            } catch (e: Exception) {
                err = e.message
            }
            val all = remote + localLists()
            runOnUiThread {
                lists = all
                adapter.clear()
                adapter.addAll(all.map { if (it.local) it.name + "  (local)" else it.name })
                status.text = when {
                    all.isEmpty() && err != null -> getString(R.string.offline)
                    all.isEmpty() -> getString(R.string.no_playlists)
                    else -> ""
                }
            }
        }.start()
    }

    private fun addChooser() {
        AlertDialog.Builder(this)
            .setTitle(R.string.add_playlist)
            .setItems(arrayOf(getString(R.string.from_url), getString(R.string.from_file))) { _, which ->
                if (which == 0) urlDialog() else pickFile()
            }
            .show()
    }

    private fun urlDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val name = EditText(this).apply { hint = getString(R.string.pl_name); setSingleLine() }
        val url = EditText(this).apply { hint = getString(R.string.pl_url); setSingleLine() }
        box.addView(name)
        box.addView(url)
        AlertDialog.Builder(this)
            .setTitle(R.string.add_by_url)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val u = url.text.toString().trim()
                if (!u.startsWith("http://") && !u.startsWith("https://")) {
                    Toast.makeText(this, R.string.bad_url, Toast.LENGTH_LONG).show()
                } else {
                    val n = name.text.toString().trim().ifEmpty { "Playlist" }
                    saveLocal(localLists() + Pl(n, u, true))
                    load()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pickFile() {
        try {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
            startActivityForResult(i, REQ_FILE)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.no_picker, Toast.LENGTH_LONG).show()
        }
    }

    private fun displayName(uri: Uri): String? {
        return contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (i >= 0) c.getString(i) else null
            } else {
                null
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        Thread {
            try {
                val raw = displayName(uri) ?: "Local playlist"
                val name = raw.removeSuffix(".m3u8").removeSuffix(".m3u").removeSuffix(".txt")
                val f = File(filesDir, "pl_" + System.currentTimeMillis() + ".m3u")
                contentResolver.openInputStream(uri)!!.use { input ->
                    f.outputStream().use { out -> input.copyTo(out) }
                }
                runOnUiThread {
                    saveLocal(localLists() + Pl(name, "file://" + f.absolutePath, true))
                    load()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, R.string.file_failed, Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun confirmDelete(p: Pl) {
        AlertDialog.Builder(this)
            .setTitle(p.name)
            .setMessage(R.string.delete_q)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                if (p.url.startsWith("file:")) {
                    try { File(Uri.parse(p.url).path ?: "").delete() } catch (e: Exception) { }
                }
                saveLocal(localLists().filterNot { it.name == p.name && it.url == p.url })
                load()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
