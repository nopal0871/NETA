package com.neta.player.data

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

class AlbumRef(val id: String, val title: String, val info: String, val cover: String?)

class ArtistPage(
    val name: String,
    val cover: String?,
    val songs: List<Track>,
    val allSongsId: String?,
    val albums: List<AlbumRef>,
    val singles: List<AlbumRef>
)

object Artists {
    private const val V = "1.20250101.01.00"
    private const val ARTISTS_ONLY = "EgWKAQIgAWoKEAkQChAFEAMQBA=="
    private val DURATION = Regex("(\\d+:)?\\d{1,2}:\\d{2}")

    private fun post(path: String, body: JSONObject): JSONObject {
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", V)
            .put("hl", "en").put("gl", "ID")
        body.put("context", JSONObject().put("client", client))
        val c = URL("https://music.youtube.com/youtubei/v1/$path?prettyPrint=false").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Origin", "https://music.youtube.com")
            c.setRequestProperty("X-YouTube-Client-Name", "67")
            c.setRequestProperty("X-YouTube-Client-Version", V)
            YtAuth.apply(c)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }

    private fun JSONObject?.o(k: String): JSONObject? = this?.optJSONObject(k)

    private fun text(n: JSONObject?): String {
        val runs = n?.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private fun thumb(n: JSONObject?): String? {
        val a = n.o("musicThumbnailRenderer").o("thumbnail")?.optJSONArray("thumbnails") ?: return null
        return a.optJSONObject(a.length() - 1)?.optString("url")
    }

    private fun all(node: Any?, key: String, out: MutableList<JSONObject>) {
        if (node is JSONObject) {
            for (k in node.keys()) {
                val v = node.opt(k)
                if (k == key && v is JSONObject) out.add(v) else all(v, key, out)
            }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) all(node.opt(i), key, out)
        }
    }

    private fun find(node: Any?, key: String): List<JSONObject> = mutableListOf<JSONObject>().also { all(node, key, it) }

    private fun col(r: JSONObject, i: Int): String =
        text(r.optJSONArray("flexColumns")?.optJSONObject(i).o("musicResponsiveListItemFlexColumnRenderer").o("text"))

    private fun song(r: JSONObject, artist: String, cover: String?): Track? {
        val id = r.o("playlistItemData")?.optString("videoId").orEmpty().ifBlank {
            r.o("overlay").o("musicItemThumbnailOverlayRenderer").o("content").o("musicPlayButtonRenderer")
                .o("playNavigationEndpoint").o("watchEndpoint")?.optString("videoId").orEmpty()
        }
        val title = col(r, 0)
        if (id.isBlank() || title.isBlank()) return null
        val by = col(r, 1).split(" • ").firstOrNull { it.isNotBlank() && !it.contains("plays") } ?: artist
        val dur = text(
            r.optJSONArray("fixedColumns")?.optJSONObject(0)
                .o("musicResponsiveListItemFixedColumnRenderer").o("text")
        ).takeIf { it.matches(DURATION) }.orEmpty()
        return Track(id, title, by, dur, thumb(r.o("thumbnail")) ?: cover)
    }

    fun load(artist: String): ArtistPage? {
        val first = artist.split(Regex("(,| & | feat\\.| ft\\. )")).first().trim()
        var hits = search(artist)
        var hit = hits.firstOrNull { it.second.equals(artist, true) }
        if (hit == null && first != artist) hits = search(first)
        if (hit == null) hit = hits.firstOrNull { it.second.equals(first, true) } ?: hits.firstOrNull()
        val (id, name, cover) = hit ?: return null

        val root = post("browse", JSONObject().put("browseId", id))
        val shelf = find(root, "musicShelfRenderer").firstOrNull()
        val songs = find(shelf, "musicResponsiveListItemRenderer").mapNotNull { song(it, name, cover) }
            .distinctBy { it.videoId }
        val allId = find(shelf, "browseEndpoint").map { it.optString("browseId") }.firstOrNull { it.startsWith("VL") }
        var albums = emptyList<AlbumRef>()
        var singles = emptyList<AlbumRef>()
        for (c in find(root, "musicCarouselShelfRenderer")) {
            val title = text(c.o("header").o("musicCarouselShelfBasicHeaderRenderer").o("title"))
            val list = find(c, "musicTwoRowItemRenderer").mapNotNull { r ->
                val bid = r.o("navigationEndpoint").o("browseEndpoint")?.optString("browseId").orEmpty()
                if (!bid.startsWith("MPRE")) null
                else AlbumRef(bid, text(r.o("title")), text(r.o("subtitle")), thumb(r.o("thumbnailRenderer")))
            }
            if (title.startsWith("Album")) albums = list
            if (title.startsWith("Single")) singles = list
        }
        return ArtistPage(name, cover, songs, allId, albums, singles)
    }

    private fun search(q: String): List<Triple<String, String, String?>> {
        val root = post("search", JSONObject().put("query", q).put("params", ARTISTS_ONLY))
        return find(root, "musicResponsiveListItemRenderer").mapNotNull { r ->
            val id = r.o("navigationEndpoint").o("browseEndpoint")?.optString("browseId").orEmpty()
            val name = col(r, 0)
            if (!id.startsWith("UC") || name.isBlank()) null else Triple(id, name, thumb(r.o("thumbnail")))
        }
    }

    // Daftar lagu album atau daftar "semua lagu" artis (halaman pertama).
    fun tracks(browseId: String, artist: String, cover: String?): List<Track> {
        val root = post("browse", JSONObject().put("browseId", browseId))
        return find(root, "musicResponsiveListItemRenderer").mapNotNull { song(it, artist, cover) }
            .distinctBy { it.videoId }
    }
}
