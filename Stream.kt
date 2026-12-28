package com.veltrix.tv

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory

/** إنشاء المشغّل وتشغيل الروابط (يستعمله المشغّل الكامل ومعاينة القنوات). */
@androidx.annotation.OptIn(UnstableApi::class)
object Stream {
    class Rig(val player: ExoPlayer, val http: DefaultHttpDataSource.Factory)

    fun build(ctx: Context): Rig {
        val h = DefaultHttpDataSource.Factory()
            .setUserAgent(Net.UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(true)
        val p = ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, h), extractors))
            .build()
        return Rig(p, h)
    }

    private fun mimeHint(url: String): String? {
        val u = url.lowercase()
        val path = u.substringBefore('?')
        return when {
            path.endsWith(".m3u8") || u.contains("output=hls") || u.contains("type=m3u8") ||
                u.contains("format=m3u8") || u.contains("/hls/") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            path.endsWith(".ts") || u.contains("output=ts") || u.contains("output=mpegts") ||
                u.contains("type=ts") -> MimeTypes.VIDEO_MP2T
            else -> null
        }
    }

    fun start(rig: Rig, ch: Channel, attempt: Int) {
        rig.http.setUserAgent(ch.headers["User-Agent"] ?: Net.UA)
        rig.http.setDefaultRequestProperties(ch.headers.filterKeys { it != "User-Agent" })
        val mime = when (attempt) {
            1 -> MimeTypes.APPLICATION_M3U8
            2 -> MimeTypes.VIDEO_MP2T
            else -> mimeHint(ch.url)
        }
        val item = MediaItem.Builder().setUri(ch.url).apply { if (mime != null) setMimeType(mime) }.build()
        rig.player.setMediaItem(item)
        rig.player.prepare()
        rig.player.playWhenReady = true
    }

    fun isFormatError(error: PlaybackException): Boolean {
        val c = error.errorCode
        return c == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            c == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
            c == PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ||
            c == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED
    }
}
