// Format request dan parsing merujuk BitChord (GPL-3.0, github.com/kushagrasinghx/BitChord).
package com.neta.player.data

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

data class Track(
    val videoId: String,
    val title: String,
    val artist: String,
    val duration: String,
    val thumbnailUrl: String?,
    val isVideo: Boolean = false
)

private const val VERSION = "1.20250101.01.00"
private const val SONGS_ONLY = "EgWKAQIIAWoKEAkQChAFEAMQBA=="
private const val VIDEOS_ONLY = "EgWKAQIQAWoKEAkQChAFEAMQBA=="
private val DURATION = Regex("(\\d+:)?\\d{1,2}:\\d{2}")

fun searchSongs(query: String, videos: Boolean = false): List<Track> {
    val client = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", VERSION)
        .put("hl", "en")
        .put("gl", "ID")
    val body = JSONObject()
        .put("context", JSONObject().put("client", client))
        .put("query", query)
        .put("params", if (videos) VIDEOS_ONLY else SONGS_ONLY)

    val connection = URL("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
        .openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Origin", "https://music.youtube.com")
        connection.setRequestProperty("X-YouTube-Client-Name", "67")
        connection.setRequestProperty("X-YouTube-Client-Version", VERSION)
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
        val text = connection.inputStream.bufferedReader().use { it.readText() }

        val rows = mutableListOf<JSONObject>()
        collect(JSONObject(text), rows)
        return rows.mapNotNull(::toTrack).filterNot { AiFilter.blocked(it) }.distinctBy { it.videoId }.map { it.copy(isVideo = videos) }
    } finally {
        connection.disconnect()
    }
}

private fun collect(node: Any?, out: MutableList<JSONObject>) {
    if (node is JSONObject) {
        node.keys().forEach { key ->
            if (key == "musicResponsiveListItemRenderer") node.optJSONObject(key)?.let { out.add(it) }
            else collect(node.opt(key), out)
        }
    } else if (node is JSONArray) {
        for (i in 0 until node.length()) collect(node.opt(i), out)
    }
}

private fun JSONObject?.obj(key: String): JSONObject? = this?.optJSONObject(key)

private fun column(row: JSONObject, index: Int): String {
    val runs = row.optJSONArray("flexColumns")?.optJSONObject(index)
        .obj("musicResponsiveListItemFlexColumnRenderer").obj("text")
        ?.optJSONArray("runs") ?: return ""
    return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
}

private fun toTrack(row: JSONObject): Track? {
    val videoId = row.obj("playlistItemData")?.optString("videoId").orEmpty().ifBlank {
        row.obj("overlay").obj("musicItemThumbnailOverlayRenderer").obj("content")
            .obj("musicPlayButtonRenderer").obj("playNavigationEndpoint")
            .obj("watchEndpoint")?.optString("videoId").orEmpty()
    }
    val title = column(row, 0)
    if (videoId.isBlank() || title.isBlank()) return null

    val parts = column(row, 1).split(" • ").filter { it.isNotBlank() }
    val thumbnails = row.obj("thumbnail").obj("musicThumbnailRenderer")
        .obj("thumbnail")?.optJSONArray("thumbnails")

    return Track(
        videoId = videoId,
        title = title,
        artist = parts.firstOrNull().orEmpty(),
        duration = parts.lastOrNull()?.takeIf { it.matches(DURATION) }.orEmpty(),
        thumbnailUrl = thumbnails?.optJSONObject(thumbnails.length() - 1)?.optString("url")
    )
}
