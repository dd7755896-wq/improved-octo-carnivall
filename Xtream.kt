package com.veltrix.tv

import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStreamReader

class XCreds(val base: String, val user: String, val pass: String, val pref: String? = null) {
    val api: String
        get() = base + "player_api.php?username=" + Uri.encode(user) + "&password=" + Uri.encode(pass)
    val path: String
        get() = Uri.encode(user) + "/" + Uri.encode(pass) + "/"
}

/** يقرأ قوائم Xtream عبر الـ API لنحصل على الباقات والأفلام والمسلسلات مصنّفة من الخادم. */
object Xtream {

    fun parse(url: String): XCreds? {
        if (!url.contains("get.php")) return null
        val u = Uri.parse(url)
        val user = u.getQueryParameter("username") ?: return null
        val pass = u.getQueryParameter("password") ?: return null
        val pref = when (u.getQueryParameter("output")?.lowercase()) {
            "ts", "mpegts" -> "ts"
            "hls", "m3u8" -> "m3u8"
            else -> null
        }
        return XCreds(url.substringBefore("get.php"), user, pass, pref)
    }

    private fun str(o: JSONObject, k: String): String = if (o.isNull(k)) "" else o.optString(k)

    private fun readValue(r: JsonReader): String {
        return when (r.peek()) {
            JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
            JsonToken.BOOLEAN -> r.nextBoolean().toString()
            JsonToken.NULL -> { r.nextNull(); "" }
            else -> { r.skipValue(); "" }
        }
    }

    /** يقرأ مصفوفة JSON عنصرًا عنصرًا ويحتفظ بالحقول المطلوبة فقط، لتجنّب نفاد الذاكرة. */
    private fun streamArray(url: String, keys: Set<String>, onItem: (Map<String, String>) -> Unit) {
        JsonReader(InputStreamReader(Net.open(url, 90000), Charsets.UTF_8)).use { r ->
            r.isLenient = true
            if (r.peek() != JsonToken.BEGIN_ARRAY) return
            r.beginArray()
            while (r.hasNext()) {
                if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                val m = HashMap<String, String>(8)
                r.beginObject()
                while (r.hasNext()) {
                    val k = r.nextName()
                    if (keys.contains(k)) m[k] = readValue(r) else r.skipValue()
                }
                r.endObject()
                onItem(m)
            }
            r.endArray()
        }
    }

    private fun cats(c: XCreds, action: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        try {
            streamArray(c.api + "&action=" + action, setOf("category_id", "category_name")) { m ->
                out[m["category_id"] ?: ""] = m["category_name"] ?: ""
            }
        } catch (e: Throwable) {
        }
        return out
    }

    private fun byCategoryOrder(list: List<Channel>, cat: Map<String, String>): List<Channel> {
        val order = HashMap<String, Int>()
        cat.values.forEachIndexed { i, n -> if (!order.containsKey(n)) order[n] = i }
        return list.sortedBy { order[it.group] ?: Int.MAX_VALUE }
    }

    fun load(c: XCreds): List<Channel> {
        var ext = c.pref ?: "m3u8"
        if (c.pref == null) try {
            val info = JSONObject(Net.getText(c.api))
            val fm = info.optJSONObject("user_info")?.optJSONArray("allowed_output_formats")
            if (fm != null && fm.length() > 0) {
                val l = (0 until fm.length()).map { fm.getString(it) }
                ext = if (l.contains("m3u8")) "m3u8" else l[0]
            }
        } catch (e: Exception) {
        }

        val out = ArrayList<Channel>()

        // القنوات المباشرة
        try {
            val cat = cats(c, "get_live_categories")
            val tmp = ArrayList<Channel>()
            streamArray(
                c.api + "&action=get_live_streams",
                setOf("name", "stream_id", "stream_icon", "epg_channel_id", "category_id")
            ) { m ->
                val id = m["stream_id"] ?: ""
                if (id.isNotEmpty()) {
                    tmp.add(
                        Channel(
                            m["name"] ?: "",
                            cat[m["category_id"] ?: ""] ?: "Other",
                            m["stream_icon"] ?: "",
                            c.base + "live/" + c.path + id + "." + ext,
                            m["epg_channel_id"] ?: "",
                            Kind.LIVE
                        )
                    )
                }
            }
            out.addAll(byCategoryOrder(tmp, cat))
        } catch (e: Throwable) {
        }

        // الأفلام
        try {
            val cat = cats(c, "get_vod_categories")
            val tmp = ArrayList<Channel>()
            streamArray(
                c.api + "&action=get_vod_streams",
                setOf("name", "stream_id", "stream_icon", "category_id", "container_extension")
            ) { m ->
                val id = m["stream_id"] ?: ""
                if (id.isNotEmpty()) {
                    val e = (m["container_extension"] ?: "").ifEmpty { "mp4" }
                    tmp.add(
                        Channel(
                            m["name"] ?: "",
                            cat[m["category_id"] ?: ""] ?: "Other",
                            m["stream_icon"] ?: "",
                            c.base + "movie/" + c.path + id + "." + e,
                            "",
                            Kind.MOVIE
                        )
                    )
                }
            }
            out.addAll(byCategoryOrder(tmp, cat))
        } catch (e: Throwable) {
        }

        // المسلسلات (تُفتح حلقاتها عند الضغط)
        try {
            val cat = cats(c, "get_series_categories")
            val tmp = ArrayList<Channel>()
            streamArray(
                c.api + "&action=get_series",
                setOf("name", "series_id", "cover", "category_id")
            ) { m ->
                val id = m["series_id"] ?: ""
                if (id.isNotEmpty()) {
                    tmp.add(
                        Channel(
                            m["name"] ?: "",
                            cat[m["category_id"] ?: ""] ?: "Other",
                            m["cover"] ?: "",
                            "xseries://" + id,
                            "",
                            Kind.SERIES
                        )
                    )
                }
            }
            out.addAll(byCategoryOrder(tmp, cat))
        } catch (e: Throwable) {
        }

        return out
    }

    /** حلقات مسلسل واحد. */
    fun episodes(c: XCreds, seriesId: String, series: Channel): List<Channel> {
        val root = JSONObject(Net.getText(c.api + "&action=get_series_info&series_id=" + Uri.encode(seriesId)))
        val eps = root.optJSONObject("episodes") ?: return emptyList()
        val seasons = ArrayList<String>()
        val it = eps.keys()
        while (it.hasNext()) seasons.add(it.next())
        seasons.sortBy { s -> s.toIntOrNull() ?: Int.MAX_VALUE }
        val out = ArrayList<Channel>()
        for (s in seasons) {
            val arr = eps.optJSONArray(s) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val id = str(o, "id")
                if (id.isEmpty()) continue
                val e = str(o, "container_extension").ifEmpty { "mp4" }
                val num = str(o, "episode_num")
                val title = str(o, "title")
                out.add(
                    Channel(
                        "S" + s + " E" + num + "  " + title,
                        series.name,
                        series.logo,
                        c.base + "series/" + c.path + id + "." + e,
                        "",
                        Kind.SERIES
                    )
                )
            }
        }
        return out
    }
}
