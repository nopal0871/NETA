package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

// Awal "best part" sebuah lagu, dari kurva "Most replayed" milik YouTube.
object BestPartRepo {
    private const val NONE = -1L
    private const val WEB_VERSION = "2.20250101.00.00"
    private const val MIN_SONG_MS = 60_000L
    private const val SKIP_HEAD_MS = 5_000L
    private const val SKIP_TAIL_MS = 30_000L

    private val memory = ConcurrentHashMap<String, Long>()
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("bestpart", Context.MODE_PRIVATE)
    }

    // Null bila tidak ada best part yang jelas atau pengambilan data gagal.
    suspend fun startFor(videoId: String, durationMs: Long): Long? = withContext(Dispatchers.IO) {
        memory[videoId]?.let { return@withContext it.takeIf { v -> v >= 0 } }
        val saved = prefs
        if (saved != null && saved.contains(videoId)) {
            val value = saved.getLong(videoId, NONE)
            memory[videoId] = value
            return@withContext value.takeIf { it >= 0 }
        }
        val answer = try {
            fetch(videoId)
        } catch (_: Exception) {
            return@withContext null // gagal jaringan: coba lagi lain kali, jangan disimpan
        }
        val found = try {
            peakOf(answer, durationMs)
        } catch (_: Exception) {
            null
        }
        val value = found ?: NONE
        memory[videoId] = value
        saved?.edit()?.putLong(videoId, value)?.apply()
        found
    }

    private fun fetch(videoId: String): JSONObject {
        val client = JSONObject()
            .put("clientName", "WEB")
            .put("clientVersion", WEB_VERSION)
            .put("hl", "en")
            .put("gl", "ID")
        val body = JSONObject()
            .put("context", JSONObject().put("client", client))
            .put("videoId", videoId)
        val connection = URL("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
            .openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Origin", "https://www.youtube.com")
            connection.setRequestProperty("X-YouTube-Client-Name", "1")
            connection.setRequestProperty("X-YouTube-Client-Version", WEB_VERSION)
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }

    private fun collect(node: Any?, key: String, out: MutableList<JSONObject>) {
        when (node) {
            is JSONObject -> {
                val names = node.keys()
                while (names.hasNext()) {
                    val name = names.next()
                    val child = node.opt(name)
                    if (name == key && child is JSONObject) out.add(child) else collect(child, key, out)
                }
            }
            is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), key, out)
        }
    }

    private fun peakOf(answer: JSONObject, durationMs: Long): Long? {
        val entities = mutableListOf<JSONObject>()
        collect(answer, "macroMarkersListEntity", entities)
        val list = entities
            .mapNotNull { it.optJSONObject("markersList") }
            .firstOrNull { it.optString("markerType") == "MARKER_TYPE_HEATMAP" } ?: return null
        val markers = list.optJSONArray("markers") ?: return null

        val starts = ArrayList<Long>()
        val lengths = ArrayList<Long>()
        val heat = ArrayList<Float>()
        for (i in 0 until markers.length()) {
            val m = markers.optJSONObject(i) ?: continue
            val s = m.optString("startMillis").toLongOrNull() ?: continue
            val l = m.optString("durationMillis").toLongOrNull() ?: continue
            val h = m.optString("intensityScoreNormalized").toFloatOrNull() ?: continue
            starts.add(s)
            lengths.add(l)
            heat.add(h.coerceIn(0f, 1f))
        }
        val n = heat.size
        if (n < 10) return null
        val segment = lengths.sorted()[n / 2]
        if (segment <= 0) return null
        val total = if (durationMs > 0) durationMs else segment * n
        if (total < MIN_SONG_MS) return null

        // Haluskan kurva, lalu bandingkan tiap titik dengan median di sekitarnya (tren).
        val radius = maxOf(1, (4500L / segment).toInt())
        val smooth = FloatArray(n) { i ->
            val lo = maxOf(0, i - radius)
            val hi = minOf(n - 1, i + radius)
            var sum = 0f
            for (j in lo..hi) sum += heat[j]
            sum / (hi - lo + 1)
        }
        val wide = maxOf(3, (45_000L / segment).toInt())
        val trend = FloatArray(n) { i ->
            val lo = maxOf(1, i - wide)
            val hi = minOf(n - 1, i + wide)
            val window = (lo..hi).map { smooth[it] }.sorted()
            window[window.size / 2]
        }
        fun lift(i: Int) = smooth[i] / maxOf(trend[i], 0.05f) - 1f

        val earliest = maxOf(SKIP_HEAD_MS, 2 * segment)
        val latest = total - SKIP_TAIL_MS
        val candidates = (0 until n).filter { starts[it] in earliest..latest }
        val top = candidates.maxByOrNull { lift(it) } ?: return null
        if (lift(top) < 0.08f || smooth[top] - trend[top] < 0.03f) return null

        // Mundur dari puncak sampai kenaikan baru mulai (setengah tinggi lonjakan): awal reff.
        val half = lift(top) * 0.5f
        var first = top
        while (first - 1 in candidates && lift(first - 1) >= half) first--
        return starts[first]
    }
}
