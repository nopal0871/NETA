package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences

// Lagu yang tidak mau didengar lagi lewat radio / AutoPlay / rekomendasi.
object Dislikes {
    private val ids: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("dislikes", Context.MODE_PRIVATE)
        prefs = store
        ids.addAll(store.getStringSet("ids", emptySet()) ?: emptySet())
    }

    fun has(id: String) = id in ids

    fun add(id: String) {
        ids.add(id)
        save()
    }

    fun remove(id: String) {
        ids.remove(id)
        save()
    }

    private fun save() {
        prefs?.edit()?.putStringSet("ids", HashSet(ids))?.apply()
    }
}
