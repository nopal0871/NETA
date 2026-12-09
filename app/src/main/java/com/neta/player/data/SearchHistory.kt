package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray

object SearchHistory {
    var items by mutableStateOf(emptyList<String>())
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("search", Context.MODE_PRIVATE)
        prefs = store
        items = runCatching {
            val array = JSONArray(store.getString("items", "[]"))
            (0 until array.length()).map { array.getString(it) }
        }.getOrDefault(emptyList())
    }

    fun add(query: String) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        items = (listOf(clean) + items.filter { !it.equals(clean, ignoreCase = true) }).take(20)
        save()
    }

    fun remove(query: String) {
        items = items.filter { it != query }
        save()
    }

    fun clear() {
        items = emptyList()
        save()
    }

    private fun save() {
        prefs?.edit()?.putString("items", JSONArray(items).toString())?.apply()
    }
}
