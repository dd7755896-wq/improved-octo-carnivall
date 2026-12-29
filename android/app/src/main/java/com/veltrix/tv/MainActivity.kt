package com.veltrix.tv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** شاشة الاشتراكات: بطاقات القوائم + إضافة قائمة + بيانات الجهاز. */
class MainActivity : Activity() {

    private data class Pl(val name: String, val url: String, val local: Boolean)

    private var lists: List<Pl> = emptyList()
    private lateinit var adapter: PlAdapter
    private lateinit var status: TextView
    private lateinit var grid: GridView

    companion object {
        private const val REQ_FILE = 11
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // إن كانت هناك قائمة مستعملة سابقًا نفتح الشاشة الرئيسية مباشرة
        if (!intent.getBooleanExtra("manage", false) && !File(filesDir, "crash.txt").exists()) {
            val sp = getSharedPreferences("veltrix", MODE_PRIVATE)
            val lastUrl = sp.getString("last_url", null)
            if (lastUrl != null) {
                startActivity(
                    Intent(this, SectionsActivity::class.java)
                        .putExtra("name", sp.getString("last_name", ""))
                        .putExtra("url", lastUrl)
                )
                finish()
                return
            }
        }
        setContentView(R.layout.activity_main)

        findViewById<TextView>(R.id.mac).text = Device.mac(this)
        findViewById<TextView>(R.id.key).text = Device.key(this)
        status = findViewById(R.id.status)
        grid = findViewById(R.id.grid)

        val waLink = "https://wa.me/" + Config.WHATSAPP
        try {
            findViewById<ImageView>(R.id.qrWa).setImageBitmap(qr(waLink, 360))
        } catch (e: Exception) {
        }
        findViewById<TextView>(R.id.webLink).apply {
            text = Config.PANEL_URL.removePrefix("https://").removePrefix("http://")
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Config.PANEL_URL)))
            }
        }

        adapter = PlAdapter()
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, pos, _ ->
            if (pos >= lists.size) addChooser() else openPlaylist(lists[pos])
        }
        grid.setOnItemLongClickListener { _, _, pos, _ ->
            if (pos < lists.size && lists[pos].local) confirmDelete(lists[pos])
            true
        }

        findViewById<Button>(R.id.btnAddMain).setOnClickListener { addChooser() }
        findViewById<Button>(R.id.btnRefreshMain).setOnClickListener {
            Panel.register(this)
            load()
        }
        findViewById<TextView>(R.id.btnWa).setOnClickListener {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waLink)))
        }
        showLastCrash()
        if (intent.getBooleanExtra("add", false)) addChooser()
    }

    override fun onResume() {
        super.onResume()
        if (::grid.isInitialized) load()
    }

    private fun openPlaylist(p: Pl) {
        prefs().edit().putString("last_name", p.name).putString("last_url", p.url).apply()
        startActivity(
            Intent(this, SectionsActivity::class.java)
                .putExtra("name", p.name)
                .putExtra("url", p.url)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    private fun showLastCrash() {
        val f = File(filesDir, "crash.txt")
        if (!f.exists()) return
        val txt = try { f.readText() } catch (e: Exception) { "" }
        f.delete()
        if (txt.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Crash report")
                .setMessage(txt.take(1800))
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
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
                adapter.notifyDataSetChanged()
                status.text = when {
                    all.isEmpty() && err != null -> getString(R.string.offline)
                    all.isEmpty() -> getString(R.string.no_playlists)
                    else -> ""
                }
            }
        }.start()
    }

    private inner class PlAdapter : BaseAdapter() {
        override fun getCount() = lists.size + 1
        override fun getItem(position: Int): Any = position
        override fun getItemId(position: Int) = position.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(position: Int) = if (position == lists.size) 1 else 0

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            if (position == lists.size) {
                return convertView ?: layoutInflater.inflate(R.layout.item_add, parent, false)
            }
            val v = convertView ?: layoutInflater.inflate(R.layout.item_playlist, parent, false)
            val p = lists[position]
            v.findViewById<TextView>(R.id.plName).text = p.name
            v.findViewById<TextView>(R.id.plUrl).text = p.url
            v.findViewById<TextView>(R.id.plBadge).visibility =
                if (prefs().getString("last_url", null) == p.url) View.VISIBLE else View.GONE
            return v
        }
    }

    private fun addChooser() {
        AlertDialog.Builder(this)
            .setTitle(R.string.add_playlist)
            .setItems(
                arrayOf(
                    getString(R.string.from_url),
                    getString(R.string.xtream_login),
                    getString(R.string.from_file)
                )
            ) { _, which ->
                when (which) {
                    0 -> urlDialog()
                    1 -> xtreamDialog()
                    else -> pickFile()
                }
            }
            .show()
    }

    private fun xtreamDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }
        val name = EditText(this).apply { hint = getString(R.string.pl_name); setSingleLine() }
        val server = EditText(this).apply {
            hint = getString(R.string.server_url)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val user = EditText(this).apply { hint = getString(R.string.username); setSingleLine() }
        val pass = EditText(this).apply { hint = getString(R.string.password); setSingleLine() }
        box.addView(name)
        box.addView(server)
        box.addView(user)
        box.addView(pass)
        AlertDialog.Builder(this)
            .setTitle(R.string.xtream_login)
            .setView(box)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                addXtream(
                    name.text.toString().trim(),
                    server.text.toString().trim(),
                    user.text.toString().trim(),
                    pass.text.toString().trim()
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** يتحقق من حساب Xtream ثم يحفظه كقائمة (رابط get.php) ويعرض تاريخ الانتهاء. */
    private fun addXtream(nameIn: String, serverIn: String, user: String, pass: String) {
        if (serverIn.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            Toast.makeText(this, R.string.fields_required, Toast.LENGTH_LONG).show()
            return
        }
        var sv = serverIn
        if (!sv.startsWith("http://") && !sv.startsWith("https://")) sv = "http://" + sv
        val u = Uri.parse(sv)
        val host = u.host
        if (host == null) {
            Toast.makeText(this, R.string.bad_url, Toast.LENGTH_LONG).show()
            return
        }
        val port = if (u.port > 0) ":" + u.port else ""
        val base = u.scheme + "://" + host + port + "/"
        val api = base + "player_api.php?username=" + Uri.encode(user) + "&password=" + Uri.encode(pass)
        status.text = getString(R.string.loading)
        Thread {
            try {
                val info = JSONObject(Net.getText(api))
                val ui = info.optJSONObject("user_info")
                if (ui == null || ui.optString("auth") != "1") {
                    runOnUiThread {
                        status.text = ""
                        Toast.makeText(this, R.string.bad_login, Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }
                val exp = ui.optString("exp_date").toLongOrNull()
                val expTxt = if (exp != null) SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(exp * 1000)) else null
                val link = base + "get.php?username=" + Uri.encode(user) +
                    "&password=" + Uri.encode(pass) + "&type=m3u_plus"
                val n = nameIn.ifEmpty { host }
                runOnUiThread {
                    saveLocal(localLists() + Pl(n, link, true))
                    load()
                    Toast.makeText(
                        this,
                        if (expTxt != null) getString(R.string.expires) + ": " + expTxt else getString(R.string.saved),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = ""
                    Toast.makeText(this, R.string.conn_failed, Toast.LENGTH_LONG).show()
                }
            }
        }.start()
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
                if (prefs().getString("last_url", null) == p.url) {
                    prefs().edit().remove("last_url").remove("last_name").apply()
                }
                load()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
