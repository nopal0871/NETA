package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Pilihan sumber lirik. Bawaan: Auto (null) = semua sumber, urutan standar.
object LyricsPrefs {
    val ALL = listOf(
        "SimpMusic", "BetterLyrics", "BiniLyrics", "lrc.red", "LyricsPlus",
        "LRCLIB", "KuGou", "Unison", "YouTube Music", "Megalobiz", "YouTube captions"
    )

    var selected by mutableStateOf<String?>(null)
        private set
    var version by mutableStateOf(0)
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("lyrics", Context.MODE_PRIVATE)
        prefs = store
        selected = store.getString("selected", null)?.takeIf { it in ALL }
    }

    fun active(): List<String> = selected?.let { listOf(it) } ?: ALL

    fun select(name: String?) {
        if (name == selected) return
        selected = name
        val editor = prefs?.edit()
        if (name == null) editor?.remove("selected") else editor?.putString("selected", name)
        editor?.apply()
        LyricsRepo.clearCache()
        version++
    }
}
