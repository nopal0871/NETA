package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Pengaturan tampilan. theme: 0 = ikuti sistem, 1 = terang, 2 = gelap.
object UiPrefs {
    private var prefs: SharedPreferences? = null

    var theme by mutableStateOf(0)
        private set
    var navBlur by mutableStateOf(true)
        private set
    var miniBlur by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
        prefs = p
        theme = p.getInt("theme", 0)
        navBlur = p.getBoolean("navBlur", true)
        miniBlur = p.getBoolean("miniBlur", true)
    }

    fun chooseTheme(value: Int) {
        theme = value
        prefs?.edit()?.putInt("theme", value)?.apply()
    }

    fun chooseNavBlur(value: Boolean) {
        navBlur = value
        prefs?.edit()?.putBoolean("navBlur", value)?.apply()
    }

    fun chooseMiniBlur(value: Boolean) {
        miniBlur = value
        prefs?.edit()?.putBoolean("miniBlur", value)?.apply()
    }

    fun summary(): String {
        val t = when (theme) {
            1 -> "Light"
            2 -> "Dark"
            else -> "System theme"
        }
        return t + " · " + (if (navBlur) "Blur" else "Transparent") + " bars"
    }
}
