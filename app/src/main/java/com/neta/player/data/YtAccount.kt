package com.neta.player.data

import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

// Data akun YouTube Music (Home personal, Liked songs, playlist). Hanya jalan bila sudah login.
object YtAccount {
    private const val V = "1.20250101.01.00"
    private val DURATION = Regex("(\\d+:)?\\d{1,2}:\\d{2}")
    private val TYPE_WORDS = setOf("Song", "Video", "Single", "EP", "Album", "Playlist", "Artist")

    class YtPlaylist(val id: String, val title: String, val info: String)

    @Volatile var lastCode = 0

    private fun post(path: String, body: JSONObject, query: String = ""): JSONObject? {
        lastCode = -1
        if (!YtAuth.loggedIn) return null
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", V)
            .put("hl", "en").put("gl", "ID")
        body.put("context", JSONObject().put("client", client))
        val c = URL("${YtAuth.ORIGIN}/youtubei/v1/$path?prettyPrint=false$query").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10000
            c.readTimeout = 15000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("Origin", YtAuth.ORIGIN)
            c.setRequestProperty("X-YouTube-Client-Name", "67")
            c.setRequestProperty("X-YouTube-Client-Version", V)
            YtAuth.apply(c)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            lastCode = c.responseCode
            if (lastCode != 200) return null
            val raw = c.inputStream.bufferedReader().use { it.readText() }
            return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        } finally {
            c.disconnect()
        }
    }

    private fun JSONObject?.o(k: String): JSONObject? = this?.optJSONObject(k)

    private fun text(n: JSONObject?): String {
        val runs = n?.optJSONArray("runs") ?: return ""
        return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }
    }

    private fun lastThumb(t: JSONObject?): String? {
        val a = t.o("thumbnail")?.optJSONArray("thumbnails") ?: return null
        return a.optJSONObject(a.length() - 1)?.optString("url")
    }

    private fun col(row: JSONObject, i: Int): String =
        text(row.optJSONArray("flexColumns")?.optJSONObject(i).o("musicResponsiveListItemFlexColumnRenderer").o("text"))

    private fun listItem(r: JSONObject): Track? {
        val id = r.o("playlistItemData")?.optString("videoId").orEmpty().ifBlank {
            r.o("overlay").o("musicItemThumbnailOverlayRenderer").o("content").o("musicPlayButtonRenderer")
                .o("playNavigationEndpoint").o("watchEndpoint")?.optString("videoId").orEmpty()
        }
        val title = col(r, 0)
        if (id.isBlank() || title.isBlank()) return null
        val artist = col(r, 1).split(" • ").firstOrNull { it.isNotBlank() }.orEmpty()
        val dur = text(
            r.optJSONArray("fixedColumns")?.optJSONObject(0)
                .o("musicResponsiveListItemFixedColumnRenderer").o("text")
        ).takeIf { it.matches(DURATION) }.orEmpty()
        return Track(id, title, artist, dur, lastThumb(r.o("thumbnail").o("musicThumbnailRenderer")))
    }

    private fun twoRow(r: JSONObject): Track? {
        val id = r.o("navigationEndpoint").o("watchEndpoint")?.optString("videoId").orEmpty()
        val title = text(r.o("title"))
        if (id.isBlank() || title.isBlank()) return null
        val artist = text(r.o("subtitle")).split(" • ").map { it.trim() }
            .firstOrNull { it.isNotBlank() && it !in TYPE_WORDS }.orEmpty()
        return Track(id, title, artist, "", lastThumb(r.o("thumbnailRenderer").o("musicThumbnailRenderer")))
    }

    private fun items(node: Any?, out: MutableList<Track>) {
        if (node is JSONObject) {
            for (k in node.keys()) {
                val v = node.opt(k)
                when {
                    k == "musicResponsiveListItemRenderer" && v is JSONObject -> listItem(v)?.let { out.add(it) }
                    k == "musicTwoRowItemRenderer" && v is JSONObject -> twoRow(v)?.let { out.add(it) }
                    else -> items(v, out)
                }
            }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) items(node.opt(i), out)
        }
    }

    private fun shelves(node: Any?, out: MutableList<JSONObject>) {
        if (node is JSONObject) {
            for (k in node.keys()) {
                val v = node.opt(k)
                if (k == "musicCarouselShelfRenderer" && v is JSONObject) out.add(v) else shelves(v, out)
            }
        } else if (node is JSONArray) {
            for (i in 0 until node.length()) shelves(node.opt(i), out)
        }
    }

    fun homeShelves(): List<Pair<String, List<Track>>> {
        val root = post("browse", JSONObject().put("browseId", "FEmusic_home")) ?: return emptyList()
        val found = mutableListOf<JSONObject>()
        shelves(root, found)
        val result = mutableListOf<Pair<String, List<Track>>>()
        for (s in found) {
            val title = text(s.o("header").o("musicCarouselShelfBasicHeaderRenderer").o("title"))
            if (title.isBlank()) continue
            val tracks = mutableListOf<Track>()
            items(s.opt("contents"), tracks)
            val list = tracks.distinctBy { it.videoId }.take(15)
            if (list.size >= 3) result.add(title to list)
            if (result.size >= 10) break
        }
        return result
    }

    // Halaman pertama saja (sekitar 100 lagu).
    fun liked(): List<Track> {
        val root = post("browse", JSONObject().put("browseId", "VLLM")) ?: return emptyList()
        val out = mutableListOf<Track>()
        items(root, out)
        return out.distinctBy { it.videoId }
    }

    fun playlistTracks(id: String): List<Track> {
        val root = post("browse", JSONObject().put("browseId", id)) ?: return emptyList()
        val out = mutableListOf<Track>()
        items(root, out)
        return out.distinctBy { it.videoId }
    }

    private fun token(n: Any?): String? {
        if (n is JSONObject) {
            n.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotBlank() }?.let { return it }
            n.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }?.let { return it }
            for (k in n.keys()) token(n.opt(k))?.let { return it }
        } else if (n is JSONArray) {
            for (i in 0 until n.length()) token(n.opt(i))?.let { return it }
        }
        return null
    }

    // Semua Liked songs (berhalaman). Boolean = daftar lengkap terunduh.
    fun likedAll(): Pair<List<Track>, Boolean> {
        var root = post("browse", JSONObject().put("browseId", "VLLM")) ?: return emptyList<Track>() to false
        val out = mutableListOf<Track>()
        var last: String? = null
        var pages = 0
        while (true) {
            items(root, out)
            val t = token(root) ?: return out.distinctBy { it.videoId } to true
            if (t == last || ++pages > 60) return out.distinctBy { it.videoId } to false
            last = t
            root = post("browse", JSONObject().put("continuation", t), "&ctoken=$t&continuation=$t&type=next")
                ?: return out.distinctBy { it.videoId } to false
        }
    }

    fun rate(videoId: String, like: Boolean): Boolean = runCatching {
        post(if (like) "like/like" else "like/removelike", JSONObject().put("target", JSONObject().put("videoId", videoId))) != null
    }.getOrDefault(false)

    fun playlists(): List<YtPlaylist> {
        val root = post("browse", JSONObject().put("browseId", "FEmusic_liked_playlists")) ?: return emptyList()
        val out = mutableListOf<YtPlaylist>()
        fun walk(n: Any?) {
            if (n is JSONObject) {
                for (k in n.keys()) {
                    val v = n.opt(k)
                    if (k == "musicTwoRowItemRenderer" && v is JSONObject) {
                        val id = v.o("navigationEndpoint").o("browseEndpoint")?.optString("browseId").orEmpty()
                        val title = text(v.o("title"))
                        if (id.startsWith("VL") && id != "VLLM" && title.isNotBlank()) {
                            out.add(YtPlaylist(id, title, text(v.o("subtitle"))))
                        }
                    } else walk(v)
                }
            } else if (n is JSONArray) {
                for (i in 0 until n.length()) walk(n.opt(i))
            }
        }
        walk(root)
        return out.distinctBy { it.id }
    }
}
