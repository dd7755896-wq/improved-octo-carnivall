package com.veltrix.tv

import android.content.Context
import android.net.Uri

object Panel {
    /** يسجّل الجهاز في الموقع (MAC + المفتاح) ليتمكن العميل من إضافة قوائمه من صفحة الويب. */
    fun register(ctx: Context) {
        val app = ctx.applicationContext
        Thread {
            try {
                val u = Config.PANEL_URL + "/api/playlists?mac=" + Uri.encode(Device.mac(app)) +
                    "&key=" + Uri.encode(Device.key(app))
                Net.getText(u)
            } catch (e: Throwable) {
            }
        }.start()
    }
}
