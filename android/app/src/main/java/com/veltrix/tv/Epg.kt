package com.veltrix.tv

import android.os.Handler
import android.os.Looper
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedInputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

data class Prog(val start: Long, val stop: Long, val title: String)

/** دليل البرامج (XMLTV). يحمّل الساعات القادمة فقط لتوفير الذاكرة. */
object Epg {
    @Volatile private var map: Map<String, List<Prog>> = emptyMap()
    @Volatile var loading = false
    var listener: (() -> Unit)? = null
    private val ui = Handler(Looper.getMainLooper())

    fun clear() { map = emptyMap() }

    fun now(id: String): Prog? {
        if (id.isEmpty()) return null
        val t = System.currentTimeMillis()
        return map[id.lowercase()]?.firstOrNull { t >= it.start && t < it.stop }
    }

    fun next(id: String): Prog? {
        if (id.isEmpty()) return null
        val t = System.currentTimeMillis()
        return map[id.lowercase()]?.firstOrNull { it.start >= t }
    }

    private fun parseTime(s: String?, f1: SimpleDateFormat, f2: SimpleDateFormat): Long {
        if (s == null) return 0L
        return try {
            val x = s.trim()
            if (x.length > 14) f1.parse(x)!!.time else f2.parse(x)!!.time
        } catch (e: Exception) {
            0L
        }
    }

    fun load(url: String) {
        loading = true
        try {
            val raw = BufferedInputStream(Net.open(url, 60000), 65536)
            raw.mark(2)
            val b1 = raw.read()
            val b2 = raw.read()
            raw.reset()
            val stream = if (b1 == 0x1f && b2 == 0x8b) GZIPInputStream(raw, 65536) else raw

            val p = XmlPullParserFactory.newInstance().newPullParser()
            p.setInput(InputStreamReader(stream, Charsets.UTF_8))

            val f1 = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
            val f2 = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val now = System.currentTimeMillis()
            val from = now - 3 * 3600_000L
            val to = now + 36 * 3600_000L

            val tmp = HashMap<String, ArrayList<Prog>>()
            var ch = ""
            var st = 0L
            var sp = 0L
            var title: String? = null
            var inProg = false

            var ev = p.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG) {
                    if (p.name == "programme") {
                        inProg = true
                        title = null
                        ch = (p.getAttributeValue(null, "channel") ?: "").lowercase()
                        st = parseTime(p.getAttributeValue(null, "start"), f1, f2)
                        sp = parseTime(p.getAttributeValue(null, "stop"), f1, f2)
                    } else if (p.name == "title" && inProg && title == null) {
                        title = p.nextText()
                    }
                } else if (ev == XmlPullParser.END_TAG && p.name == "programme") {
                    val t = title
                    if (inProg && ch.isNotEmpty() && st > 0 && sp > from && st < to && t != null) {
                        val l = tmp.getOrPut(ch) { ArrayList() }
                        if (l.size < 24) l.add(Prog(st, sp, t.trim()))
                    }
                    inProg = false
                }
                ev = p.next()
            }
            tmp.values.forEach { l -> l.sortBy { it.start } }
            map = tmp
        } finally {
            loading = false
            ui.post { listener?.invoke() }
        }
    }
}
