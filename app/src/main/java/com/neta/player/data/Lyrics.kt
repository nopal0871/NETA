package com.neta.player.data

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

// timeMs = -1 untuk lirik tanpa sinkron.
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String)

object LyricsRepo {
    private val found = ConcurrentHashMap<String, Lyrics>()
    private val missed = ConcurrentHashMap.newKeySet<String>()

    suspend fun load(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        found[track.videoId]?.let { return@withContext it }
        if (track.videoId in missed) return@withContext null

        val title = cleanTitle(track.title, track.artist)
        val artist = firstArtist(track.artist)
        val seconds = seconds(track.duration)

        val sources = listOf<Pair<String, () -> Lyrics?>>(
            "SimpMusic" to { simp(track.videoId) },
            "LRCLIB" to { lrclib(title, artist, seconds) },
            "KuGou" to { kugou(title, artist, seconds) }
        )

        var plain: Lyrics? = null
        for ((name, fetch) in sources) {
            val result = runCatching { fetch() }.getOrNull() ?: continue
            val lyrics = result.copy(source = name)
            if (lyrics.synced) {
                found[track.videoId] = lyrics
                return@withContext lyrics
            }
            if (plain == null) plain = lyrics
        }
        val fallback = plain
        if (fallback != null) found[track.videoId] = fallback else missed.add(track.videoId)
        fallback
    }

    // ---- Sumber ----

    private fun simp(videoId: String): Lyrics? {
        val body = httpGet("https://api-lyrics.simpmusic.org/v1/${enc(videoId)}") ?: return null
        val data = JSONObject(body).optJSONArray("data") ?: return null
        for (i in 0 until data.length()) {
            val item = data.getJSONObject(i)
            build(text(item, "syncedLyrics"), text(item, "plainLyric"))?.let { return it }
        }
        return null
    }

    private fun lrclib(title: String, artist: String, seconds: Int): Lyrics? {
        val duration = if (seconds > 0) "&duration=$seconds" else ""
        val direct = httpGet(
            "https://lrclib.net/api/get?track_name=${enc(title)}&artist_name=${enc(artist)}$duration"
        )
        if (direct != null) fromLrclib(JSONObject(direct))?.let { return it }

        val body = httpGet(
            "https://lrclib.net/api/search?track_name=${enc(title)}&artist_name=${enc(artist)}"
        ) ?: return null
        val list = JSONArray(body)
        for (i in 0 until list.length()) {
            val item = list.getJSONObject(i)
            if (seconds > 0 && Math.abs(item.optDouble("duration", 0.0) - seconds) > 3) continue
            fromLrclib(item)?.let { return it }
        }
        return null
    }

    private fun fromLrclib(item: JSONObject): Lyrics? {
        if (item.optBoolean("instrumental")) return null
        return build(text(item, "syncedLyrics"), text(item, "plainLyrics"))
    }

    // Endpoint KuGou ditulis dari ingatan: kalau meleset, sumber ini dilewati begitu saja.
    private fun kugou(title: String, artist: String, seconds: Int): Lyrics? {
        val keyword = enc("$artist $title")
        val duration = if (seconds > 0) "&duration=${seconds * 1000}" else ""
        val search = httpGet(
            "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$keyword$duration"
        ) ?: return null
        val candidates = JSONObject(search).optJSONArray("candidates") ?: return null
        for (i in 0 until candidates.length()) {
            val c = candidates.getJSONObject(i)
            val ms = c.optLong("duration", 0L)
            if (seconds > 0 && ms > 0 && Math.abs(ms / 1000 - seconds) > 3) continue
            val id = c.optString("id")
            val key = c.optString("accesskey")
            if (id.isEmpty() || key.isEmpty()) continue
            val download = httpGet(
                "https://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(id)}" +
                    "&accesskey=${enc(key)}&fmt=lrc&charset=utf8"
            ) ?: continue
            val content = JSONObject(download).optString("content")
            if (content.isEmpty()) continue
            val lrc = String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8).removePrefix("\uFEFF")
            build(lrc, "")?.let { return it }
        }
        return null
    }

    // ---- Pembantu ----

    private fun build(synced: String, plain: String): Lyrics? {
        if (synced.isNotBlank()) {
            val lines = parseLrc(synced)
            if (lines.size >= 2) return Lyrics(lines, true, "")
        }
        if (plain.isNotBlank()) {
            return Lyrics(plain.lines().map { LyricLine(-1L, it.trim()) }, false, "")
        }
        return null
    }

    internal fun parseLrc(content: String): List<LyricLine> {
        val stamp = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        val out = mutableListOf<LyricLine>()
        for (raw in content.lines()) {
            val marks = stamp.findAll(raw).toList()
            if (marks.isEmpty()) continue
            val line = raw.substring(marks.last().range.last + 1).trim()
            for (m in marks) {
                val minutes = m.groupValues[1].toLong()
                val secs = m.groupValues[2].toLong()
                val frac = m.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out.add(LyricLine(minutes * 60_000 + secs * 1_000 + ms, line))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun seconds(text: String): Int = runCatching {
        text.trim().split(":").map { it.toInt() }.fold(0) { acc, n -> acc * 60 + n }
    }.getOrDefault(0)

    private fun firstArtist(artist: String): String =
        artist.replace(" - Topic", "")
            .split(Regex("\\s*(,|&|;| x | feat\\.?| ft\\.?)\\s*", RegexOption.IGNORE_CASE))
            .first().trim()

    private fun cleanTitle(title: String, artist: String): String {
        var t = title.replace(
            Regex(
                "[(\\[][^)\\]]*(official|lyric|video|audio|visualizer|remaster|\\bmv\\b|\\bhd\\b|4k)[^)\\]]*[)\\]]",
                RegexOption.IGNORE_CASE
            ),
            " "
        )
        val name = firstArtist(artist).lowercase()
        val parts = t.split(" - ", limit = 2)
        if (parts.size == 2 && name.isNotEmpty() && parts[0].lowercase().contains(name)) t = parts[1]
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private fun text(item: JSONObject, key: String): String =
        if (item.isNull(key)) "" else item.optString(key)

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(address: String): String? {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 6000
        connection.setRequestProperty("User-Agent", "NETA/1.0 (https://github.com/nopal0871/NETA)")
        return try {
            if (connection.responseCode == 200) connection.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            connection.disconnect()
        }
    }
}
