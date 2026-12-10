package com.veltrix.tv

import java.io.BufferedReader

data class Channel(val name: String, val group: String, val logo: String, val url: String)

object M3u {
    private val groupRe = Regex("group-title=\"([^\"]*)\"")
    private val logoRe = Regex("tvg-logo=\"([^\"]*)\"")

    fun parse(reader: BufferedReader): List<Channel> {
        val out = ArrayList<Channel>()
        var name = ""
        var group = ""
        var logo = ""
        var pending = false
        while (true) {
            val l = (reader.readLine() ?: break).trim()
            if (l.isEmpty()) continue
            if (l.startsWith("#EXTINF")) {
                name = l.substringAfterLast(',', "").trim()
                group = groupRe.find(l)?.groupValues?.get(1)?.trim().orEmpty()
                logo = logoRe.find(l)?.groupValues?.get(1).orEmpty()
                pending = true
            } else if (l.startsWith("#")) {
                if (l.startsWith("#EXTGRP:")) group = l.substringAfter(':').trim()
            } else if (pending) {
                out.add(
                    Channel(
                        name.ifEmpty { l },
                        group.ifEmpty { "Other" },
                        logo,
                        l
                    )
                )
                pending = false
            }
        }
        return out
    }
}
