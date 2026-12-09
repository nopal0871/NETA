package com.neta.player.data

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

object Suggest {
    suspend fun forQuery(query: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = URL(
                "https://suggestqueries.google.com/complete/search?client=firefox&ds=yt&q=" +
                    URLEncoder.encode(query, "UTF-8")
            )
            val connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
            }
            val text = try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally {
                connection.disconnect()
            }
            val array = JSONArray(text).getJSONArray(1)
            (0 until array.length()).map { array.getString(it) }.take(8)
        }.getOrDefault(emptyList())
    }
}
