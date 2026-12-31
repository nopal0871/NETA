package com.neta.player.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AppUpdate {
    class Release(val build: Long, val url: String)
    var found by mutableStateOf<Release?>(null)
    var auto by mutableStateOf(true)
        private set

    private fun prefs(c: Context) = c.getSharedPreferences("update", Context.MODE_PRIVATE)
    fun init(c: Context) { auto = prefs(c).getBoolean("auto", true) }
    fun toggle(c: Context) {
        auto = !auto
        prefs(c).edit().putBoolean("auto", auto).apply()
    }

    // Otomatis paling sering 6 jam sekali; hasil = pesan untuk pemeriksaan manual.
    suspend fun check(c: Context, manual: Boolean): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!manual && (!auto || now - prefs(c).getLong("last", 0L) < 6 * 3_600_000L)) return@withContext ""
        try {
            val link = java.net.URL("https://api.github.com/repos/nopal0871/NETA/releases/latest")
            val http = link.openConnection() as java.net.HttpURLConnection
            http.connectTimeout = 10_000
            http.readTimeout = 10_000
            http.setRequestProperty("User-Agent", "NETA")
            val json = org.json.JSONObject(http.inputStream.bufferedReader().use { it.readText() })
            prefs(c).edit().putLong("last", now).apply()
            val build = json.getString("tag_name").removePrefix("build-").toLong()
            val mine = PackageInfoCompat.getLongVersionCode(c.packageManager.getPackageInfo(c.packageName, 0))
            val url = json.getJSONArray("assets").getJSONObject(0).getString("browser_download_url")
            if (build <= mine) return@withContext "NETA is up to date"
            found = Release(build, url)
            ""
        } catch (e: Exception) {
            "Could not check for updates"
        }
    }
}
