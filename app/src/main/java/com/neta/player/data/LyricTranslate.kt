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
            note = "Translation failed: ${e.message ?: e.javaClass.simpleName}"
        } catch (e: org.json.JSONException) {
            note = "Translation is not available right now."
        }
    }

    private const val AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"

    // Alamat utama; kalau ditolak, coba alamat cadangan.
    private fun request(text: String, to: String): String {
        val q = "q=" + URLEncoder.encode(text, "UTF-8")
        val main = runCatching {
            val body = fetch("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t&tl=$to", q)
            val parts = JSONArray(body).getJSONArray(0)
            (0 until parts.length()).joinToString("") { parts.getJSONArray(it).getString(0) }
        }
        main.getOrNull()?.let { return it }
        return runCatching {
            val root = JSONArray(fetch("https://clients5.google.com/translate_a/t?client=dict-chrome-ex&sl=auto&tl=$to&$q", null))
            val first = root.get(0)
            if (first is JSONArray) first.getString(0) else first.toString()
        }.getOrElse { throw main.exceptionOrNull() ?: it }
    }

    private fun fetch(address: String, form: String?): String {
        val http = URL(address).openConnection() as HttpURLConnection
        try {
            http.connectTimeout = 10_000
            http.readTimeout = 10_000
            http.setRequestProperty("User-Agent", AGENT)
            if (form != null) {
                http.requestMethod = "POST"
                http.doOutput = true
                http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                http.outputStream.use { it.write(form.toByteArray()) }
            }
            val code = http.responseCode
            if (code != 200) throw java.io.IOException("HTTP $code")
            return http.inputStream.bufferedReader().use { it.readText() }
        } finally {
            http.disconnect()
        }
    }
}
