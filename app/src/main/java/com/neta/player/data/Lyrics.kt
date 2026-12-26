package com.neta.player.data

import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.innertubex.transcriptCues
import io.ktor.client.statement.bodyAsText

import android.util.Base64
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

// timeMs = -1 untuk lirik tanpa sinkron.
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String)

object LyricsRepo {
    private const val RETRY_AFTER_MS = 120_000L

    private val found = ConcurrentHashMap<String, Lyrics>()
    private val missed = ConcurrentHashMap<String, Long>()

    fun clearCache() {
        found.clear()
        missed.clear()
    }

    suspend fun load(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        found[track.videoId]?.let { return@withContext it }
        Downloads.lyricsFor(track.videoId)?.let { return@withContext it }
        val missedAt = missed[track.videoId]
        if (missedAt != null && System.currentTimeMillis() - missedAt < RETRY_AFTER_MS) {
            return@withContext null
        }

        val title = cleanTitle(track.title, track.artist)
        val titles = titleVariants(title)
        val artist = firstArtist(track.artist)
        val seconds = seconds(track.duration)

        // Pilihan pengguna: Auto = semua sumber berurutan; atau satu sumber saja.
        // Tiga teratas langsung dipanggil, tiga berikutnya setelah 1 detik, sisanya 2,5 detik;
        // yang bawah batal kalau yang atas sudah berhasil.
        val registry: Map<String, (String) -> Lyrics?> = mapOf(
            "SimpMusic" to { _: String -> simp(track.videoId, seconds) },
            "BetterLyrics" to { t: String -> betterLyrics(t, artist, seconds) },
            "BiniLyrics" to { t: String -> bini(t, artist, seconds) },
            "lrc.red" to { t: String -> lrcRed(t, artist, seconds) },
            "LyricsPlus" to { t: String -> lyricsPlus(t, artist, seconds) },
            "LRCLIB" to { t: String -> lrclib(t, artist, seconds) },
            "KuGou" to { t: String -> kugou(t, artist, seconds) },
            "Unison" to { t: String -> unison(t, artist, seconds) },
            "Megalobiz" to { t: String -> megalobiz(t, artist) },
            "YouTube Music" to { _: String -> ytMusic(track.videoId) },
            "YouTube captions" to { _: String -> ytCaptions(track.videoId) }
        )
        val sources = LyricsPrefs.active().mapIndexedNotNull { index, name ->
            registry[name]?.let { fetch ->
                // Tiap sumber mencoba varian judul berurutan sampai ada yang berhasil.
                val variants = if (name == "SimpMusic" || name == "YouTube Music" || name == "YouTube captions") titles.take(1) else titles
                val run: () -> Lyrics? = { variants.firstNotNullOfOrNull { t -> fetch(t) } }
                Triple(name, if (index < 3) 0L else if (index < 6) 1000L else 2500L, run)
            }
        }

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val result = try {
            val jobs = sources.map { (name, wait, fetch) ->
                name to scope.async {
                    if (wait > 0) delay(wait)
                    runCatching { fetch() }.getOrNull()
                }
            }
            var plain: Lyrics? = null
            var captions: Lyrics? = null
            var best: Lyrics? = null
            for ((name, job) in jobs) {
                val got = withTimeoutOrNull(9000) { job.await() } ?: continue
                val lyrics = got.copy(source = name)
                if (name == "YouTube captions") {
                    captions = lyrics
                    continue
                }
                if (lyrics.synced) {
                    best = lyrics
                    break
                }
                if (plain == null) plain = lyrics
            }
            best ?: plain ?: captions
        } finally {
            scope.cancel()
        }

        if (result != null) {
            found[track.videoId] = result
            missed.remove(track.videoId)
        } else {
            missed[track.videoId] = System.currentTimeMillis()
        }
        result
    }

    private val probed = ConcurrentHashMap<String, Map<String, Lyrics?>>()

    fun probedFor(videoId: String): Map<String, Lyrics?>? = probed[videoId]

    // Cek semua sumber sekaligus untuk satu lagu. onResult dipanggil begitu tiap sumber selesai:
    // Lyrics = ada, null = tidak ada / gagal / lebih dari 9 detik.
    suspend fun probe(track: Track, onResult: (String, Lyrics?) -> Unit): Map<String, Lyrics?> =
        withContext(Dispatchers.IO) {
            val title = cleanTitle(track.title, track.artist)
            val titles = titleVariants(title)
            val artist = firstArtist(track.artist)
            val seconds = seconds(track.duration)
            val registry: Map<String, (String) -> Lyrics?> = mapOf(
                "SimpMusic" to { _: String -> simp(track.videoId, seconds) },
                "BetterLyrics" to { t: String -> betterLyrics(t, artist, seconds) },
                "BiniLyrics" to { t: String -> bini(t, artist, seconds) },
                "lrc.red" to { t: String -> lrcRed(t, artist, seconds) },
                "LyricsPlus" to { t: String -> lyricsPlus(t, artist, seconds) },
                "LRCLIB" to { t: String -> lrclib(t, artist, seconds) },
                "KuGou" to { t: String -> kugou(t, artist, seconds) },
                "Unison" to { t: String -> unison(t, artist, seconds) },
                "Megalobiz" to { t: String -> megalobiz(t, artist) },
                "YouTube Music" to { _: String -> ytMusic(track.videoId) },
                "YouTube captions" to { _: String -> ytCaptions(track.videoId) }
            )
            val out = java.util.Collections.synchronizedMap(HashMap<String, Lyrics?>())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                LyricsPrefs.ALL.mapNotNull { name ->
                    val fetch = registry[name] ?: return@mapNotNull null
                    scope.async {
                        val variants = if (name == "SimpMusic" || name == "YouTube Music" || name == "YouTube captions") titles.take(1) else titles
                        val work = scope.async {
                            runCatching { variants.firstNotNullOfOrNull { t -> fetch(t) } }.getOrNull()
                        }
                        val got = withTimeoutOrNull(9000) { work.await() }?.copy(source = name)
                        out[name] = got
                        onResult(name, got)
                    }
                }.forEach { it.await() }
            } finally {
                scope.cancel()
            }
            val done = HashMap(out)
            // Hasil kosong semua (misalnya offline) tidak disimpan, supaya dicek ulang nanti.
            if (done.values.any { it != null }) probed[track.videoId] = done
            done
        }

    // ---- Sumber ----

    private fun simp(videoId: String, seconds: Int): Lyrics? {
        val body = httpGet("https://api-lyrics.simpmusic.org/v1/${enc(videoId)}") ?: return null
        val data = JSONObject(body).optJSONArray("data") ?: return null
        var best: JSONObject? = null
        var gap = Int.MAX_VALUE
        for (i in 0 until data.length()) {
            val item = data.getJSONObject(i)
            val diff = if (seconds > 0 && !item.isNull("duration")) {
                Math.abs(item.optInt("duration", 0) - seconds)
            } else 0
            if (seconds > 0 && diff > 10) continue
            if (diff < gap) {
                gap = diff
                best = item
            }
        }
        val item = best ?: return null
        val plain = text(item, "plainLyrics").ifBlank { text(item, "plainLyric") }
        return build(text(item, "syncedLyrics"), plain)
    }

    // Jawabannya TTML dari Apple Music; bungkusnya (JSON atau mentah) ditangani fromBody.
    private fun betterLyrics(title: String, artist: String, seconds: Int): Lyrics? {
        val duration = if (seconds > 0) "&d=$seconds" else ""
        val body = httpGet(
            "https://lyrics-api.boidu.dev/getLyrics?s=${enc(title)}&a=${enc(artist)}$duration"
        ) ?: return null
        return fromBody(body)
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

    // KuGou: cari lagunya di katalog (dapat hash) lalu ambil lirik berdasarkan hash;
    // cadangan: cari lirik langsung dengan kata kunci.
    private fun kugou(title: String, artist: String, seconds: Int): Lyrics? {
        val keyword = enc("$artist $title")
        val songs = httpGet(
            "https://mobileservice.kugou.com/api/v3/search/song?format=json&page=1&pagesize=10&keyword=$keyword"
        )
        val infos = runCatching { JSONObject(songs ?: "").optJSONObject("data")?.optJSONArray("info") }.getOrNull()
        if (infos != null) {
            val wantTitle = norm(title)
            val wantArtists = artistSet(artist)
            val hashes = (0 until infos.length()).mapNotNull { infos.optJSONObject(it) }.filter { o ->
                val d = o.optInt("duration", 0)
                val name = norm(o.optString("songname"))
                val nameOk = (name.isNotEmpty() && wantTitle.isNotEmpty() && (name.contains(wantTitle) || wantTitle.contains(name))) ||
                    artistSet(o.optString("singername")).intersect(wantArtists).isNotEmpty()
                o.optString("hash").isNotEmpty() && nameOk && (seconds <= 0 || d <= 0 || Math.abs(d - seconds) <= 4)
            }.sortedBy { if (seconds > 0) Math.abs(it.optInt("duration", seconds) - seconds) else 0 }
                .map { it.optString("hash") }
                .take(3)
            for (hash in hashes) {
                val search = httpGet(
                    "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&hash=${enc(hash)}"
                ) ?: continue
                kugouFirst(search, 0, 0)?.let { return it }
            }
        }
        val duration = if (seconds > 0) "&duration=${seconds * 1000}" else ""
        val search = httpGet(
            "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$keyword$duration"
        ) ?: return null
        return kugouFirst(search, seconds, 3)
    }

    // Ambil kandidat pertama yang bisa diunduh dari hasil pencarian lirik KuGou.
    private fun kugouFirst(search: String, seconds: Int, tolerance: Int): Lyrics? {
        val candidates = runCatching { JSONObject(search).optJSONArray("candidates") }.getOrNull() ?: return null
        for (i in 0 until candidates.length()) {
            val c = candidates.optJSONObject(i) ?: continue
            val ms = c.optLong("duration", 0L)
            if (tolerance > 0 && seconds > 0 && ms > 0 && Math.abs(ms / 1000 - seconds) > tolerance) continue
            val id = c.optString("id")
            val key = c.optString("accesskey")
            if (id.isEmpty() || key.isEmpty()) continue
            val download = httpGet(
                "https://lyrics.kugou.com/download?ver=1&client=pc&id=${enc(id)}" +
                    "&accesskey=${enc(key)}&fmt=lrc&charset=utf8"
            ) ?: continue
            val content = runCatching { JSONObject(download).optString("content") }.getOrDefault("")
            if (content.isEmpty()) continue
            val lrc = String(Base64.decode(content, Base64.DEFAULT), Charsets.UTF_8).removePrefix("\uFEFF")
            build(lrc, "")?.let { return it }
        }
        return null
    }

    private val plusHosts = listOf(
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.prjktla.my.id",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyricsplus-seven.vercel.app",
        "https://lyrics-plus-backend.vercel.app"
    )

    // Server komunitas dengan beberapa cadangan; dicoba berurutan sampai ada yang berisi lirik.
    private fun lyricsPlus(title: String, artist: String, seconds: Int): Lyrics? {
        val duration = if (seconds > 0) "&duration=$seconds" else ""
        for (host in plusHosts) {
            val body = httpGet(
                "$host/v2/lyrics/get?title=${enc(title)}&artist=${enc(artist)}$duration"
            ) ?: continue
            val items = runCatching { JSONObject(body).optJSONArray("lyrics") }.getOrNull() ?: continue
            val lines = mutableListOf<LyricLine>()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                var line = text(item, "text")
                if (line.isBlank()) {
                    val syllables = item.optJSONArray("syllabus")
                    if (syllables != null) {
                        line = (0 until syllables.length()).joinToString("") {
                            text(syllables.getJSONObject(it), "text")
                        }
                    }
                }
                lines.add(LyricLine(item.optLong("time", 0L), line.trim()))
            }
            val sorted = lines.sortedBy { it.timeMs }
            if (sorted.size >= 2 && sorted.any { it.timeMs > 0 }) return Lyrics(sorted, true, "")
        }
        return null
    }

    // HTML dari situs komunitas: paling rapuh dan tidak disaring durasi, jadi paling akhir.
    private fun megalobiz(title: String, artist: String): Lyrics? {
        val query = enc("$artist $title".trim())
        val results = httpGet("https://www.megalobiz.com/searchall?qry=$query", "text/html") ?: return null
        val link = Regex("""href=["'](/lrc/maker/download/[^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(results)?.groupValues?.get(1) ?: return null
        val page = httpGet("https://www.megalobiz.com" + link.replace("&amp;", "&"), "text/html")
            ?: return null
        val raw = Regex(
            """id=["']lrc_[^"']*_details["'][^>]*>(.*?)</span>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).find(page)?.groupValues?.get(1) ?: return null
        val lrc = decodeEntities(
            raw.replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")
        )
        val lines = parseLrc(lrc)
        return if (lines.size >= 2 && lines.any { it.text.isNotBlank() }) Lyrics(lines, true, "") else null
    }

    private val versionWords = setOf(
        "live", "remix", "acoustic", "instrumental", "karaoke", "cover",
        "demo", "sped", "slowed", "reverb", "nightcore"
    )

    // ---- YouTube Music (tab lirik) dan caption YouTube ----

    private suspend fun ytClient(): com.metrolist.innertubex.InnerTube {
        val tube = com.neta.player.playback.NetaPlayer.lyricsInnerTube()
        if (tube.visitorData == null) {
            runCatching { tube.visitorData = tube.fetchFreshVisitorData() }
        }
        return tube
    }

    private fun findLyricsBrowseId(node: Any?): String? {
        when (node) {
            is JSONObject -> {
                val id = node.optString("browseId")
                if (id.startsWith("MPLYt")) return id
                val keys = node.keys()
                while (keys.hasNext()) findLyricsBrowseId(node.opt(keys.next()))?.let { return it }
            }
            is org.json.JSONArray -> for (i in 0 until node.length()) findLyricsBrowseId(node.opt(i))?.let { return it }
        }
        return null
    }

    private fun findObject(node: Any?, key: String): JSONObject? {
        when (node) {
            is JSONObject -> {
                node.optJSONObject(key)?.let { return it }
                val keys = node.keys()
                while (keys.hasNext()) findObject(node.opt(keys.next()), key)?.let { return it }
            }
            is org.json.JSONArray -> for (i in 0 until node.length()) findObject(node.opt(i), key)?.let { return it }
        }
        return null
    }

    // Lirik tab "Lyrics" di YouTube Music: teks polos (tanpa waktu).
    private fun ytMusic(videoId: String): Lyrics? = kotlinx.coroutines.runBlocking<Lyrics?> {
        val tube = ytClient()
        val nextBody = runCatching { tube.next(YouTubeClient.WEB_REMIX, videoId).bodyAsText() }.getOrNull()
            ?: return@runBlocking null
        val browseId = findLyricsBrowseId(JSONObject(nextBody)) ?: return@runBlocking null
        val body = runCatching { tube.browse(YouTubeClient.WEB_REMIX, browseId).bodyAsText() }.getOrNull()
            ?: return@runBlocking null
        val shelf = findObject(JSONObject(body), "musicDescriptionShelfRenderer") ?: return@runBlocking null
        val runs = shelf.optJSONObject("description")?.optJSONArray("runs") ?: return@runBlocking null
        val sb = StringBuilder()
        for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text").orEmpty())
        val text = sb.toString().trim()
        if (text.length < 20) null else build("", text)
    }

    private fun isSoundCue(t: String): Boolean =
        (t.startsWith("[") && t.endsWith("]")) ||
            (t.startsWith("(") && t.endsWith(")")) ||
            t.all { it == '\u266A' || it == '\u266B' || it == ' ' }

    // Caption/transkrip berwaktu dari video yang sama. Cadangan terakhir.
    private fun ytCaptions(videoId: String): Lyrics? = kotlinx.coroutines.runBlocking<Lyrics?> {
        val tube = ytClient()
        var cues: List<com.metrolist.innertubex.TranscriptCue> = emptyList()
        for (client in listOf(YouTubeClient.WEB, YouTubeClient.WEB_REMIX)) {
            cues = runCatching { tube.transcriptCues(client, videoId) }.getOrDefault(emptyList())
            if (cues.isNotEmpty()) break
        }
        val rows = cues.mapNotNull { cue ->
            val t = decodeEntities(cue.text.replace("\n", " ")).trim()
            if (t.isEmpty() || isSoundCue(t)) null else cue.startMs to t
        }.sortedBy { it.first }
        if (rows.size < 8) return@runBlocking null
        val lrc = rows.joinToString("\n") { (ms, t) ->
            "[%02d:%02d.%02d]%s".format(ms / 60000L, (ms / 1000L) % 60L, (ms % 1000L) / 10L, t)
        }
        build(lrc, "")
    }

    private fun norm(value: String): String =
        value.lowercase()
            .replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ")
            .substringBefore(" - ")
            .replace(Regex("[^\\p{L}\\p{N}]+"), "")

    private fun versionOf(value: String): Set<String> =
        Regex("\\p{L}+").findAll(value.lowercase()).map { it.value }.filter { it in versionWords }.toSet()

    private fun artistSet(value: String): Set<String> =
        value.lowercase()
            .split(Regex("\\s*(,|&|;|/| x | feat\\.?| ft\\.?| and )\\s*"))
            .map { norm(it) }
            .filter { it.isNotEmpty() }
            .toSet()

    // Hanya terima rekaman yang pasti sama: judul, versi, artis, dan durasi (maks 4 detik) cocok.
    private fun pickHit(
        hits: JSONArray, title: String, artist: String, seconds: Int,
        titleKeys: List<String>, artistKeys: List<String>
    ): JSONObject? {
        val wantTitle = norm(title)
        val wantVersion = versionOf(title)
        val wantArtists = artistSet(artist)
        var best: JSONObject? = null
        var gap = Double.MAX_VALUE
        for (i in 0 until hits.length()) {
            val hit = hits.optJSONObject(i) ?: continue
            val hitTitle = titleKeys.map { text(hit, it) }.firstOrNull { it.isNotBlank() } ?: continue
            if (norm(hitTitle) != wantTitle || versionOf(hitTitle) != wantVersion) continue
            val hitArtist = artistKeys.map { text(hit, it) }.firstOrNull { it.isNotBlank() } ?: continue
            if (artistSet(hitArtist).intersect(wantArtists).isEmpty()) continue
            val duration = hit.optDouble("duration", 0.0)
            val known = seconds > 0 && duration > 0
            val diff = if (known) Math.abs(duration - seconds) else 0.0
            if (known && diff > 4) continue
            if (diff < gap) {
                gap = diff
                best = hit
            }
        }
        return best
    }

    // Pencarian kecil yang menunjuk dokumen TTML Apple Music (per suku kata).
    private fun bini(title: String, artist: String, seconds: Int): Lyrics? {
        val duration = if (seconds > 0) "&duration=$seconds" else ""
        val body = httpGet(
            "https://lyrics-api.binimum.org/?track=${enc(title)}&artist=${enc(artist)}$duration"
        ) ?: return null
        val hits = JSONObject(body).optJSONArray("results") ?: return null
        val hit = pickHit(hits, title, artist, seconds, listOf("track_name"), listOf("artist_name"))
            ?: return null
        val url = text(hit, "lyricsUrl")
        if (url.isBlank()) return null
        return httpGet(url, "*/*")?.let { fromBody(it) }
    }

    // Dokumen TTML disimpan per kode ISRC: cari dulu rekamannya, lalu unduh dokumennya.
    private fun lrcRed(title: String, artist: String, seconds: Int): Lyrics? {
        val body = httpGet("https://lrc.red/search.json?q=${enc("$title $artist".trim())}") ?: return null
        val root = JSONObject(body)
        val hits = root.optJSONArray("hits") ?: root.optJSONArray("results") ?: return null
        val hit = pickHit(
            hits, title, artist, seconds,
            listOf("title", "track_name", "name"), listOf("artist", "artist_name")
        ) ?: return null
        val isrc = text(hit, "isrc").trim().uppercase()
        if (!Regex("[A-Z]{2}[A-Z0-9]{3}\\d{7}").matches(isrc)) return null
        return httpGet("https://lrc.red/s/$isrc.ttml", "*/*")?.let { fromBody(it) }
    }

    // Database kiriman komunitas: cakupan tipis, makanya prioritas terakhir.
    private fun unison(title: String, artist: String, seconds: Int): Lyrics? {
        val duration = if (seconds > 0) "&duration=$seconds" else ""
        val body = httpGet(
            "https://unison.boidu.dev/lyrics?song=${enc(title)}&artist=${enc(artist)}$duration"
        ) ?: return null
        val root = JSONObject(body)
        if (!root.optBoolean("success")) return null
        val data = root.optJSONObject("data") ?: return null
        val content = text(data, "lyrics")
        if (content.isBlank()) return null
        val format = text(data, "format")
        val sync = text(data, "syncType")
        return when {
            format.equals("ttml", ignoreCase = true) ->
                parseTtml(content).takeIf { it.size >= 2 }?.let { Lyrics(it, true, "") }
            sync.equals("plain", ignoreCase = true) -> build("", content)
            else -> build(content, content)
        }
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

    // Jawaban bisa TTML mentah, atau JSON yang membungkus TTML/LRC di salah satu field.
    private fun fromBody(body: String): Lyrics? {
        val trimmed = body.trim()
        val candidates = mutableListOf<String>()
        if (trimmed.startsWith("{")) {
            collect(runCatching { JSONObject(trimmed) }.getOrNull(), candidates)
        } else if (trimmed.startsWith("[")) {
            collect(runCatching { JSONArray(trimmed) }.getOrNull(), candidates)
        } else {
            candidates.add(trimmed)
        }
        candidates.firstOrNull { it.contains("<tt") }?.let { xml ->
            val lines = parseTtml(xml)
            if (lines.size >= 2) return Lyrics(lines, true, "")
        }
        val stamp = Regex("\\[\\d{1,3}:\\d{2}")
        return candidates.firstOrNull { stamp.containsMatchIn(it) }?.let { build(it, "") }
    }

    private fun collect(node: Any?, out: MutableList<String>) {
        when (node) {
            is JSONObject -> node.keys().forEach { collect(node.opt(it), out) }
            is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), out)
            is String -> out.add(node)
        }
    }

    // TTML (format Apple): satu <p> per baris, waktu mulai di atribut begin.
    internal fun parseTtml(xml: String): List<LyricLine> {
        val paragraph = Regex("<p\\b([^>]*)>(.*?)</p>", RegexOption.DOT_MATCHES_ALL)
        val begin = Regex("\\bbegin=\"([^\"]+)\"")
        val tags = Regex("<[^>]+>")
        val out = mutableListOf<LyricLine>()
        for (m in paragraph.findAll(xml)) {
            val start = begin.find(m.groupValues[1])?.groupValues?.get(1)?.let { ttmlTime(it) } ?: continue
            val line = decodeEntities(tags.replace(m.groupValues[2], ""))
                .replace(Regex("\\s+"), " ").trim()
            out.add(LyricLine(start, line))
        }
        return out.sortedBy { it.timeMs }
    }

    private fun ttmlTime(value: String): Long? {
        val v = value.trim()
        if (v.endsWith("ms")) return v.removeSuffix("ms").toDoubleOrNull()?.toLong()
        if (v.endsWith("s")) return v.removeSuffix("s").toDoubleOrNull()?.let { (it * 1000).toLong() }
        var total = 0.0
        for (part in v.split(":")) total = total * 60 + (part.toDoubleOrNull() ?: return null)
        return (total * 1000).toLong()
    }

    private fun decodeEntities(value: String): String {
        var out = value
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) {
            it.groupValues[1].toInt(16).toChar().toString()
        }
        return Regex("&#(\\d+);").replace(out) { it.groupValues[1].toInt().toChar().toString() }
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

    // Judul YouTube sering berbentuk "Judul asli - Romaji"; coba juga tiap bagiannya.
    private fun titleVariants(title: String): List<String> {
        val parts = title.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        return (listOf(title) + parts).distinct().take(3)
    }

    // Nama artis tanpa keterangan di kurung, mis. "Nama (CV: ...)" menjadi "Nama".
    private fun firstArtist(artist: String): String =
        artist.replace(" - Topic", "")
            .replace(Regex("\\s*[(\\[][^)\\]]*[)\\]]"), "")
            .split(Regex("\\s*(,|&|;| x | feat\\.?| ft\\.?)\\s*", RegexOption.IGNORE_CASE))
            .first().trim()
            .ifBlank { artist.trim() }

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

    private fun httpGet(address: String, accept: String = "application/json"): String? {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 4000
        connection.readTimeout = 6000
        connection.setRequestProperty("User-Agent", "NETA/1.0 (https://github.com/nopal0871/NETA)")
        connection.setRequestProperty("Accept", accept)
        return try {
            if (connection.responseCode == 200) connection.inputStream.bufferedReader().use { it.readText() } else null
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}
