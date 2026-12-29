package com.veltrix.tv

import android.app.Application
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** يحفظ سبب أي إغلاق مفاجئ ليُعرض عند فتح التطبيق مرة أخرى. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Panel.register(this)
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                File(filesDir, "crash.txt").writeText(sw.toString().take(6000))
            } catch (x: Throwable) {
            }
            prev?.uncaughtException(t, e)
        }
    }
}
