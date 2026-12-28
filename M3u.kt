package com.veltrix.tv

import java.io.BufferedReader
import java.net.URLDecoder

enum class Kind { LIVE, MOVIE, SERIES }

data class Channel(
    val name: String,
    val group: String,
    val logo: String,
    val url: String,
    val tvgId: String,
    val kind: Kind,
    val headers: Map<String, String> = emptyMap()
)

class Parsed(val channels: List<Channel>, val epgUrl: String?)

object M3u {
    private val groupRe = Regex("group-title=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val logoRe = Regex("tvg-logo=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val idRe = Regex("tvg-id=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val epgRe = Regex("(?:url-tvg|x-tvg-url)=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val epRe = Regex("\\bS\\d{1,2}\\s*[._-]?\\s*E\\d{1,3}\\b", RegexOption.IGNORE_CASE)

    private fun kindOf(url: String, group: String, name: String): Kind {
        val u = url.lowercase()
        val g = group.lowercase()
        return when {
            "/series/" in u -> Kind.SERIES
            "/movie/" in u -> Kind.MOVIE
            g.contains("serie") || g.contains("season") || g.contains("مسلسل") ||
                g.contains("دراما") || g.contains("episode") -> Kind.SERIES
            epRe.containsMatchIn(name) -> Kind.SERIES
            g.contains("movie") || g.contains("film") || g.contains("vod") ||
                g.contains("cinema") || g.contains("أفلام") || g.contains("افلام") ||
                g.contains("فيلم") || g.contains("سينما") -> Kind.MOVIE
            u.substringBefore('?').let {
                it.endsWith(".mp4") || it.endsWith(".mkv") || it.endsWith(".avi") || it.endsWith(".mov")
            } -> Kind.MOVIE
            else -> Kind.LIVE
        }
    }

    private fun prefixGroup(name: String): String {
        val i = name.indexOfAny(charArrayOf(':', '|'))
        if (i in 2..14) {
            val p = name.substring(0, i).trim().trim('[', ']', '(', ')', ' ')
            if (p.isNotEmpty() && p.length <= 12) return p.uppercase()
        }
        return "Other"
    }

    /** أول فاصلة خارج علامات الاقتباس: ما بعدها هو اسم القناة. */
    private fun titleOf(line: String): String {
        var inQuote = false
        var quote = '"'
        for (i in line.indices) {
            val ch = line[i]
            if (inQuote) {
                if (ch == quote) inQuote = false
            } else if (ch == '"' || ch == '\'') {
                inQuote = true
                quote = ch
            } else if (ch == ',') {
                return line.substring(i + 1).trim()
            }
        }
        return ""
    }

    private fun canonical(key: String): String {
        val k = key.trim()
        return when (k.lowercase()) {
            "user-agent", "useragent", "http-user-agent" -> "User-Agent"
            "referer", "referrer", "http-referrer", "http-referer" -> "Referer"
            "origin", "http-origin" -> "Origin"
            "cookie", "http-cookie" -> "Cookie"
            else -> k
        }
    }

    /** يفصل الرابط عن الترويسات في الصيغة: url|User-Agent=x&Referer=y */
    private fun splitPipe(raw: String): Pair<String, Map<String, String>> {
        val i = raw.indexOf('|')
        if (i < 0 || !raw.substring(i + 1).contains('=')) return Pair(raw, emptyMap())
        val h = LinkedHashMap<String, String>()
        raw.substring(i + 1).split('&').forEach { part ->
            val j = part.indexOf('=')
            if (j > 0) {
                val v = try { URLDecoder.decode(part.substring(j + 1), "UTF-8") } catch (e: Exception) { part.substring(j + 1) }
                h[canonical(part.substring(0, j))] = v
            }
        }
        return Pair(raw.substring(0, i), h)
    }

    fun parse(reader: BufferedReader, sourceUrl: String? = null): Parsed {
        val out = ArrayList<Channel>()
        var epg: String? = null
        var name = ""
        var group = ""
        var logo = ""
        var tvgId = ""
        var pending = false
        var hls = false
        var headers = LinkedHashMap<String, String>()

        while (true) {
            val l = (reader.readLine() ?: break).trim().removePrefix("\uFEFF")
            if (l.isEmpty()) continue
            if (l.startsWith("#EXTM3U")) {
                epg = epgRe.find(l)?.groupValues?.get(1)?.split(',')?.firstOrNull()?.trim()?.ifEmpty { null }
            } else if (l.startsWith("#EXT-X-STREAM-INF") || l.startsWith("#EXT-X-TARGETDURATION")) {
                hls = true
            } else if (l.startsWith("#EXTINF")) {
                name = titleOf(l)
                group = groupRe.find(l)?.groupValues?.get(1)?.trim().orEmpty()
                logo = logoRe.find(l)?.groupValues?.get(1).orEmpty()
                tvgId = idRe.find(l)?.groupValues?.get(1).orEmpty()
                headers = LinkedHashMap()
                pending = true
            } else if (l.startsWith("#EXTGRP:")) {
                group = l.substringAfter(':').trim()
            } else if (l.startsWith("#EXTVLCOPT:")) {
                val kv = l.substringAfter(':')
                val j = kv.indexOf('=')
                if (j > 0) {
                    val key = kv.substring(0, j).trim().lowercase()
                    val v = kv.substring(j + 1).trim()
                    if (key == "http-user-agent" || key == "http-referrer" || key == "http-referer" ||
                        key == "http-origin" || key == "http-cookie"
                    ) headers[canonical(key)] = v
                }
            } else if (l.startsWith("#")) {
                // تعليقات وخيارات أخرى
            } else {
                val (url, extra) = splitPipe(l)
                if (pending) {
                    val nm = name.ifEmpty { url.substringBefore('?').substringAfterLast('/') }
                    val g = group.ifEmpty { prefixGroup(nm) }
                    val h = LinkedHashMap<String, String>(headers)
                    h.putAll(extra)
                    out.add(Channel(nm, g, logo, url, tvgId, kindOf(url, g, nm), h))
                    pending = false
                } else if (url.contains("://")) {
                    // رابط مجرد بلا #EXTINF
                    val nm = url.substringBefore('?').trimEnd('/').substringAfterLast('/').ifEmpty { url }
                    out.add(Channel(nm, "Other", "", url, "", kindOf(url, "", nm), extra))
                }
            }
        }

        // الملف نفسه قائمة HLS لقناة واحدة (وليس قائمة قنوات)
        if (hls && sourceUrl != null) {
            val nm = sourceUrl.substringBefore('?').trimEnd('/').substringAfterLast('/').ifEmpty { "Stream" }
            return Parsed(listOf(Channel(nm, "Other", "", sourceUrl, "", Kind.LIVE)), null)
        }
        return Parsed(out, epg)
    }
}
