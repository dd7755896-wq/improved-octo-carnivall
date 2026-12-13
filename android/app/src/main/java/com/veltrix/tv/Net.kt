package com.veltrix.tv

import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

object Net {
    const val UA = "VLC/3.0.18 LibVLC/3.0.18"

    /** يفتح الرابط ويتبع التحويلات (حتى بين http و https). */
    fun open(url: String, timeoutMs: Int = 20000): InputStream {
        if (url.startsWith("file:")) {
            val path = Uri.parse(url).path ?: throw IOException("Bad file path")
            return FileInputStream(File(path))
        }
        var current = url
        repeat(6) {
            val c = URL(current).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", UA)
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw IOException("Bad redirect")
                current = URL(URL(current), loc).toString()
                c.disconnect()
                return@repeat
            }
            if (code !in 200..299) throw IOException("HTTP $code")
            return c.inputStream
        }
        throw IOException("Too many redirects")
    }

    fun getText(url: String): String = open(url).bufferedReader().use { it.readText() }
}
