package com.neta.player.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

// Terjemahan lirik lewat Google Translate (endpoint publik, tanpa kunci).
object LyricTranslate {
    var lang by mutableStateOf("")
        private set
    var lines by mutableStateOf(emptyMap<String, String>())
    var note by mutableStateOf("")
    private val cache = HashMap<String, String>()

    fun init(context: Context) {
        lang = context.getSharedPreferences("translate", Context.MODE_PRIVATE).getString("lang", "") ?: ""
    }

    fun choose(context: Context, code: String) {
        lang = code
        context.getSharedPreferences("translate", Context.MODE_PRIVATE).edit().putString("lang", code).apply()
    }

    suspend fun load(texts: List<String>, to: String) {
        lines = emptyMap()
        note = ""
        if (to.isEmpty()) return
        val wanted = texts.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        try {
            withContext(Dispatchers.IO) {
                wanted.filter { "$to|$it" !in cache }.chunked(25).forEach { part ->
                    var out = request(part.joinToString("\n"), to).trim().split("\n")
                    if (out.size != part.size) out = part.map { request(it, to) }
                    part.zip(out).forEach { (from, result) -> cache["$to|$from"] = result.trim() }
                }
            }
            lines = wanted.mapNotNull { text ->
                val result = cache["$to|$text"]
                if (result.isNullOrEmpty() || result.equals(text, true)) null else text to result
            }.toMap()
        } catch (e: java.io.IOException) {
            note = "Translation failed. Check your connection."
        } catch (e: org.json.JSONException) {
            note = "Translation is not available right now."
        }
    }

    private fun request(text: String, to: String): String {
        val link = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t&tl=$to")
        val http = link.openConnection() as HttpURLConnection
        try {
            http.requestMethod = "POST"
            http.connectTimeout = 10_000
            http.readTimeout = 10_000
            http.doOutput = true
            http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            http.outputStream.use { it.write(("q=" + URLEncoder.encode(text, "UTF-8")).toByteArray()) }
            val parts = JSONArray(http.inputStream.bufferedReader().use { it.readText() }).getJSONArray(0)
            return (0 until parts.length()).joinToString("") { parts.getJSONArray(it).getString(0) }
        } finally {
            http.disconnect()
        }
    }
}
