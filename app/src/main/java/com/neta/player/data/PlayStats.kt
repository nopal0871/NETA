package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.neta.player.playback.NetaPlayer
import java.util.Calendar
import org.json.JSONObject

// Hitungan putar per tahun (untuk buku tahunan) dan waktu terakhir diputar (untuk debu).
object PlayStats {
    private const val COUNT_AFTER = 30_000L
    private const val DAY = 86_400_000L

    var version by mutableIntStateOf(0)
        private set

    private var prefs: SharedPreferences? = null
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var pending: Runnable? = null
    private var counted: String? = null
    private var countedAt = 0L
    private val last = HashMap<String, Long>()
    private var since = 0L
    private var books: Pair<String, List<Pair<Int, List<Track>>>>? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("stats", Context.MODE_PRIVATE)
        prefs = store
        since = store.getLong("since", 0L)
        if (since == 0L) {
            since = System.currentTimeMillis()
            store.edit().putLong("since", since).apply()
        }
        runCatching {
            val json = JSONObject(store.getString("last", "{}")!!)
            json.keys().forEach { last[it] = json.getLong(it) }
        }
    }

    // Dipanggil saat lagu mulai; baru dihitung kalau masih diputar 30 detik kemudian.
    fun started(track: Track) {
        pending?.let { handler.removeCallbacks(it) }
        val job = Runnable {
            val now = System.currentTimeMillis()
            if (NetaPlayer.current?.videoId == track.videoId && NetaPlayer.isPlaying &&
                (counted != track.videoId || now - countedAt > 600_000L)
            ) {
                counted = track.videoId
                countedAt = now
                add(track, now)
            }
        }
        pending = job
        handler.postDelayed(job, COUNT_AFTER)
    }

    private fun add(track: Track, now: Long) {
        val store = prefs ?: return
        last[track.videoId] = now
        val key = "y:" + year(now)
        val all = runCatching { JSONObject(store.getString(key, "{}")!!) }.getOrDefault(JSONObject())
        val item = all.optJSONObject(track.videoId) ?: JSONObject()
            .put("title", track.title).put("artist", track.artist)
            .put("duration", track.duration).put("thumb", track.thumbnailUrl ?: "")
            .put("video", track.isVideo)
        item.put("n", item.optInt("n") + 1)
        all.put(track.videoId, item)
        store.edit().putString(key, all.toString())
            .putString("last", JSONObject(last as Map<*, *>).toString()).apply()
        version++
    }

    private fun year(time: Long) = Calendar.getInstance().apply { timeInMillis = time }.get(Calendar.YEAR)

    // Buku tahun berjalan terbit di bulan Desember; tahun-tahun lalu selalu ada.
    fun yearbooks(limit: Int = 30): List<Pair<Int, List<Track>>> {
        val store = prefs ?: return emptyList()
        val now = Calendar.getInstance()
        val thisYear = now.get(Calendar.YEAR)
        val stamp = "$version-$thisYear-${now.get(Calendar.MONTH)}-$limit"
        books?.let { if (it.first == stamp) return it.second }
        return store.all.keys.mapNotNull { it.removePrefix("y:").takeIf { _ -> it.startsWith("y:") }?.toIntOrNull() }
            .filter { it < thisYear || (it == thisYear && now.get(Calendar.MONTH) == Calendar.DECEMBER) }
            .sorted()
            .map { y ->
                val all = runCatching { JSONObject(store.getString("y:$y", "{}")!!) }.getOrDefault(JSONObject())
                val tracks = all.keys().asSequence().map { id -> id to all.getJSONObject(id) }
                    .sortedByDescending { it.second.optInt("n") }
                    .take(limit)
                    .map { (id, o) ->
                        Track(
                            videoId = id, title = o.optString("title"), artist = o.optString("artist"),
                            duration = o.optString("duration"), thumbnailUrl = o.optString("thumb").ifBlank { null },
                            isVideo = o.optBoolean("video")
                        )
                    }.toList()
                y to tracks
            }
            .filter { it.second.isNotEmpty() }
            .also { books = stamp to it }
    }

    fun wiped(bookKey: String) {
        prefs?.edit()?.putLong("wiped:$bookKey", System.currentTimeMillis())?.apply()
        version++
    }

    // 0 = bersih. Debu muncul setelah 14 hari tidak diputar, penuh di 60 hari.
    fun dust(bookKey: String, tracks: List<Track>, createdAt: Long = 0L): Float {
        if (tracks.isEmpty()) return 0f
        var recent = maxOf(since, createdAt, prefs?.getLong("wiped:$bookKey", 0L) ?: 0L)
        tracks.forEach { t -> last[t.videoId]?.let { if (it > recent) recent = it } }
        val days = (System.currentTimeMillis() - recent) / DAY
        return if (days < 14) 0f else (0.45f + (days - 14) / 46f * 0.55f).coerceAtMost(1f)
    }
}
