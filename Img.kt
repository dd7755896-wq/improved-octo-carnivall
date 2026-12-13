package com.veltrix.tv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.util.concurrent.Executors

/** تحميل شعارات القنوات مع كاش بسيط. */
object Img {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val bad = HashSet<String>()
    private val pool = Executors.newFixedThreadPool(4)
    private val ui = Handler(Looper.getMainLooper())

    fun load(url: String, view: ImageView, placeholder: Int) {
        view.tag = url
        if (url.isEmpty() || bad.contains(url)) {
            view.setImageResource(placeholder)
            return
        }
        val hit = cache.get(url)
        if (hit != null) {
            view.setImageBitmap(hit)
            return
        }
        view.setImageResource(placeholder)
        pool.execute {
            try {
                val bytes = Net.open(url, 10000).use { it.readBytes() }
                if (bytes.size > 3_000_000) throw RuntimeException("too big")
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1
                while (o.outWidth / (s * 2) >= 128 && o.outHeight / (s * 2) >= 128) s *= 2
                val o2 = BitmapFactory.Options().apply { inSampleSize = s }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o2)
                    ?: throw RuntimeException("decode")
                cache.put(url, bmp)
                ui.post { if (view.tag == url) view.setImageBitmap(bmp) }
            } catch (e: Exception) {
                synchronized(bad) { bad.add(url) }
            }
        }
    }
}
