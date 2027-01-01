// Memakai radio YouTube Music (RDAMVM), merujuk BitChord (GPL-3.0).
package com.neta.player.data

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

private const val CLIENT_VERSION = "1.20250101.01.00"

fun radioFor(videoId: String): List<Track> {
    val client = JSONObject()
        .put("clientName", "WEB_REMIX")
        .put("clientVersion", CLIENT_VERSION)
        .put("hl", "en")
        .put("gl", "ID")
    val body = JSONObject()
        .put("context", JSONObject().put("client", client))
        .put("videoId", videoId)
        .put("playlistId", "RDAMVM$videoId")
        .put("isAudioOnly", true)

    val connection = URL("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
        .openConnection() as HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("Origin", "https://music.youtube.com")
        connection.setRequestProperty("X-YouTube-Client-Name", "67")
        connection.setRequestProperty("X-YouTube-Client-Version", CLIENT_VERSION)
        connection.outputStream.use { it.write(body.toString().toByteArray()) }
        check(connection.responseCode == 200) { "HTTP ${connection.responseCode}" }
        val text = connection.inputStream.bufferedReader().use { it.readText() }

        val tracks = mutableListOf<Track>()
        walk(JSONObject(text), tracks)
        return tracks.filter { it.videoId == videoId || !AiFilter.blocked(it) }.distinctBy { it.videoId }
    } finally {
        connection.disconnect()
    }
}

private fun walk(node: Any?, out: MutableList<Track>) {
    if (node is JSONObject) {
        node.keys().forEach { key ->
            val child = node.opt(key)
            when (key) {
                // Abaikan versi pasangan (lagu/video) agar tidak dobel.
                "playlistPanelVideoWrapperRenderer" ->
                    walk((child as? JSONObject)?.optJSONObject("primaryRenderer"), out)
                "playlistPanelVideoRenderer" ->
                    (child as? JSONObject)?.let { panelTrack(it) }?.let { out.add(it) }
                else -> walk(child, out)
            }
        }
    } else if (node is JSONArray) {
        for (i in 0 until node.length()) walk(node.opt(i), out)
    }
}

private fun runsOf(node: JSONObject?): List<String> {
    val runs = node?.optJSONArray("runs") ?: return emptyList()
    return (0 until runs.length()).map { runs.optJSONObject(it)?.optString("text").orEmpty() }
}

private fun panelTrack(item: JSONObject): Track? {
    val videoId = item.optString("videoId")
    val title = runsOf(item.optJSONObject("title")).joinToString("")
    if (videoId.isBlank() || title.isBlank()) return null
    val thumbnails = item.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
    return Track(
        videoId = videoId,
        title = title,
        artist = runsOf(item.optJSONObject("longBylineText"))
            .takeWhile { !it.contains("•") }.joinToString("").trim(),
        isVideo = runsOf(item.optJSONObject("longBylineText")).any { it.contains("views") },
        duration = runsOf(item.optJSONObject("lengthText")).joinToString(""),
        thumbnailUrl = thumbnails?.optJSONObject(thumbnails.length() - 1)?.optString("url")
    )
}
