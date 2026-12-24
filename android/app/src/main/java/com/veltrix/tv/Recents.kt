package com.veltrix.tv

import android.content.Context
import org.json.JSONArray

/** آخر العناصر التي شغّلها المستخدم (الأحدث أولًا). */
object Recents {
    private const val KEY = "recent"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("veltrix", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<String> {
        return try {
            val a = JSONArray(prefs(ctx).getString(KEY, "[]"))
            (0 until a.length()).map { a.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(ctx: Context, url: String) {
        val l = ArrayList<String>(all(ctx))
        l.remove(url)
        l.add(0, url)
        while (l.size > 60) l.removeAt(l.size - 1)
        val a = JSONArray()
        l.forEach { a.put(it) }
        prefs(ctx).edit().putString(KEY, a.toString()).apply()
    }
}
