package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf

// Geseran waktu lirik per lagu (ms). Positif = lirik tampil lebih lambat.
object LyricsOffset {
    private const val LIMIT = 10_000L
    private val map = mutableStateMapOf<String, Long>()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("lyric_offset", Context.MODE_PRIVATE)
        prefs = store
        store.all.forEach { (key, value) -> if (value is Long) map[key] = value }
    }

    fun of(videoId: String?): Long = if (videoId == null) 0L else map[videoId] ?: 0L

    fun set(videoId: String, ms: Long) {
        val value = ms.coerceIn(-LIMIT, LIMIT)
        if (value == 0L) {
            map.remove(videoId)
            prefs?.edit()?.remove(videoId)?.apply()
        } else {
            map[videoId] = value
            prefs?.edit()?.putLong(videoId, value)?.apply()
        }
    }
}
