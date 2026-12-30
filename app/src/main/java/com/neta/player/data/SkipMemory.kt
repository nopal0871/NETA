package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlin.math.abs

// Kebiasaan melewati intro/outro per lagu. Baru dipakai setelah dilakukan 2 kali di titik yang mirip.
object SkipMemory {
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs == null) prefs = context.applicationContext.getSharedPreferences("skips", Context.MODE_PRIVATE)
    }

    private fun read(key: String): Pair<Long, Int>? {
        val parts = prefs?.getString(key, null)?.split(",") ?: return null
        val ms = parts.getOrNull(0)?.toLongOrNull() ?: return null
        return ms to (parts.getOrNull(1)?.toIntOrNull() ?: 1)
    }

    private fun learn(key: String, ms: Long) {
        val old = read(key)
        val count = if (old != null && abs(old.first - ms) <= 10_000) old.second + 1 else 1
        prefs?.edit()?.putString(key, "$ms,$count")?.apply()
    }

    private fun learned(key: String): Long? =
        if (!UiPrefs.skipIntroOutro) null else read(key)?.takeIf { it.second >= 2 }?.first

    fun intro(id: String): Long? = learned("i:$id")
    fun outro(id: String): Long? = learned("o:$id")
    fun learnIntro(id: String, ms: Long) = learn("i:$id", ms)
    fun learnOutro(id: String, ms: Long) = learn("o:$id", ms)
    fun forgetIntro(id: String) { prefs?.edit()?.remove("i:$id")?.apply() }
    fun clear() { prefs?.edit()?.clear()?.apply() }
}
