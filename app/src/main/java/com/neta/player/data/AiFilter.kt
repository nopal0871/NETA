package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import org.json.JSONObject

// Menyaring lagu AI: daftar artis AI buatan komunitas + kata kunci + blokiran sendiri.
// Sumber (MIT): mankidev/aimusic-blocklist dan CennoxX/spotify-ai-blocker.
object AiFilter {
    private const val MUSIC = "https://raw.githubusercontent.com/mankidev/aimusic-blocklist/main/data/blocklist.json"
    private const val SPOTIFY = "https://raw.githubusercontent.com/CennoxX/spotify-ai-blocker/main/SpotifyAiArtists.csv"
    private const val WEEK = 7L * 24 * 60 * 60 * 1000
    private val keywords = Regex(
        "\\b(ai cover|cover ai|ai version|versi ai|ai generated|ai music|ai song|lagu ai|suno ai|made with suno|udio ai)\\b|\\(ai\\)|\\[ai\\]",
        RegexOption.IGNORE_CASE
    )

    @Volatile private var listed: Set<String> = emptySet()
    @Volatile private var mine: Set<String> = emptySet()
    @Volatile private var allowed: Set<String> = emptySet()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val store = app.getSharedPreferences("aifilter", Context.MODE_PRIVATE)
        prefs = store
        mine = store.getStringSet("blocked", emptySet())?.toSet() ?: emptySet()
        allowed = store.getStringSet("allowed", emptySet())?.toSet() ?: emptySet()
        thread {
            val file = File(app.filesDir, "ai_artists.txt")
            runCatching { if (file.exists()) listed = file.readLines().toHashSet() }
            if (!file.exists() || System.currentTimeMillis() - file.lastModified() > WEEK) {
                runCatching {
                    val fresh = download()
                    file.writeText(fresh.joinToString("\n"))
                    listed = fresh
                }
            }
        }
    }

    private fun read(address: String): String {
        val http = URL(address).openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 15_000
            http.readTimeout = 30_000
            check(http.responseCode == 200) { "HTTP ${http.responseCode}" }
            return http.inputStream.bufferedReader().use { it.readText() }
        } finally {
            http.disconnect()
        }
    }

    // Dari daftar pertama hanya entri kuat, supaya penyanyi asli tidak ikut tersaring.
    private fun download(): HashSet<String> {
        val out = HashSet<String>()
        val artists = JSONObject(read(MUSIC)).getJSONArray("artists")
        for (i in 0 until artists.length()) {
            val a = artists.getJSONObject(i)
            val strong = a.optInt("score") >= 9 || a.optJSONArray("signals")?.toString()?.contains("disclosed") == true
            if (strong) out.add(key(a.optString("name")))
        }
        read(SPOTIFY).lineSequence().drop(1).forEach { out.add(key(it.substringBeforeLast(",").trim('"'))) }
        out.removeAll { it.length < 3 }
        return out
    }

    private fun key(name: String) = name.trim().lowercase()

    private fun names(artist: String): List<String> =
        (listOf(artist) + artist.split(Regex(",| feat\\.? | ft\\.? ", RegexOption.IGNORE_CASE))).map { key(it) }

    fun blocked(track: Track): Boolean {
        val names = names(track.artist)
        if (names.any { it in allowed }) return false
        if (names.any { it in mine }) return true
        if (!UiPrefs.hideAi) return false
        return keywords.containsMatchIn("${track.title} ${track.artist}") || names.any { it in listed }
    }

    fun block(artist: String) {
        mine = mine + key(artist)
        allowed = allowed - key(artist)
        save()
    }

    fun allow(artist: String) {
        allowed = allowed + key(artist)
        mine = mine - key(artist)
        save()
    }

    private fun save() {
        prefs?.edit()?.putStringSet("blocked", mine)?.putStringSet("allowed", allowed)?.apply()
    }
}
