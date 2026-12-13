package com.veltrix.tv

import java.io.BufferedReader

enum class Kind { LIVE, MOVIE, SERIES }

data class Channel(
    val name: String,
    val group: String,
    val logo: String,
    val url: String,
    val tvgId: String,
    val kind: Kind
)

class Parsed(val channels: List<Channel>, val epgUrl: String?)

object M3u {
    private val groupRe = Regex("group-title=\"([^\"]*)\"")
    private val logoRe = Regex("tvg-logo=\"([^\"]*)\"")
    private val idRe = Regex("tvg-id=\"([^\"]*)\"")
    private val epgRe = Regex("(?:url-tvg|x-tvg-url)=\"([^\"]*)\"")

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
            u.endsWith(".mp4") || u.endsWith(".mkv") || u.endsWith(".avi") || u.endsWith(".mov") -> Kind.MOVIE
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

    fun parse(reader: BufferedReader): Parsed {
        val out = ArrayList<Channel>()
        var epg: String? = null
        var name = ""
        var group = ""
        var logo = ""
        var tvgId = ""
        var pending = false
        while (true) {
            val l = (reader.readLine() ?: break).trim()
            if (l.isEmpty()) continue
            if (l.startsWith("#EXTM3U")) {
                epg = epgRe.find(l)?.groupValues?.get(1)?.split(',')?.firstOrNull()?.trim()?.ifEmpty { null }
            } else if (l.startsWith("#EXTINF")) {
                name = l.substringAfterLast(',', "").trim()
                group = groupRe.find(l)?.groupValues?.get(1)?.trim().orEmpty()
                logo = logoRe.find(l)?.groupValues?.get(1).orEmpty()
                tvgId = idRe.find(l)?.groupValues?.get(1).orEmpty()
                pending = true
            } else if (l.startsWith("#")) {
                if (l.startsWith("#EXTGRP:")) group = l.substringAfter(':').trim()
            } else if (pending) {
                val g = group.ifEmpty { prefixGroup(name.ifEmpty { l }) }
                out.add(Channel(name.ifEmpty { l }, g, logo, l, tvgId, kindOf(l, g, name.ifEmpty { l })))
                pending = false
            }
        }
        return Parsed(out, epg)
    }
}
