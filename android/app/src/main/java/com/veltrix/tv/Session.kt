package com.veltrix.tv

object Session {
    var url: String = ""
    var all: List<Channel> = emptyList()
    var playing: List<Channel> = emptyList()

    fun set(u: String, c: List<Channel>) {
        url = u
        all = c
        Epg.clear()
    }
}
