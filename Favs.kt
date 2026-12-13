package com.veltrix.tv

import android.content.Context

object Favs {
    private const val KEY = "favs"

    fun all(ctx: Context): MutableSet<String> {
        val s = ctx.getSharedPreferences("veltrix", Context.MODE_PRIVATE).getStringSet(KEY, emptySet())
        return HashSet(s ?: emptySet())
    }

    fun save(ctx: Context, set: Set<String>) {
        ctx.getSharedPreferences("veltrix", Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, HashSet(set)).apply()
    }
}
