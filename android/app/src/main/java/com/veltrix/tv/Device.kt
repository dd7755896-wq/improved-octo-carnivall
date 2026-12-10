package com.veltrix.tv

import android.content.Context
import java.security.SecureRandom

/** هوية الجهاز: معرّف بصيغة MAC عشوائي + مفتاح من 8 رموز، يُحفظان محليًا. */
object Device {
    private const val PREFS = "veltrix"
    private val rnd = SecureRandom()

    fun mac(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString("mac", null)?.let { return it }
        val b = ByteArray(6).also { rnd.nextBytes(it) }
        b[0] = ((b[0].toInt() and 0xFE) or 0x02).toByte() // locally administered, unicast
        val mac = b.joinToString(":") { "%02x".format(it) }
        p.edit().putString("mac", mac).apply()
        return mac
    }

    fun key(ctx: Context): String {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.getString("key", null)?.let { return it }
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val key = (1..8).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        p.edit().putString("key", key).apply()
        return key
    }
}
