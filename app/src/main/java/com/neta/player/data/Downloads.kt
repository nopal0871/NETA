package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

// Lagu yang diunduh (audio + lirik + cover) disimpan di folder app dan diputar tanpa internet.
object Downloads {
    var tracks by mutableStateOf(emptyList<Track>())
        private set

    // Lagu yang sedang diunduh atau dijeda.
    var pending by mutableStateOf(emptyList<Track>())
        private set

    // videoId -> progres 0..1 selama diunduh atau dijeda.
    val progress = mutableStateMapOf<String, Float>()
    val paused = mutableStateMapOf<String, Boolean>()

    private var dir: File? = null
    private var prefs: SharedPreferences? = null
    private var appCtx: Context? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // "pause" atau "cancel" untuk unduhan yang sedang berjalan.
    private val stopRequest = ConcurrentHashMap<String, String>()

    fun init(context: Context) {
        if (dir != null) return
        val app = context.applicationContext
        appCtx = app
        val folder = File(app.filesDir, "downloads").also { it.mkdirs() }
        File(folder, "lyrics").mkdirs()
        folder.listFiles()?.filter { it.name.endsWith(".part") }?.forEach { it.delete() }
        dir = folder
        val store = app.getSharedPreferences("downloads", Context.MODE_PRIVATE)
        prefs = store
        tracks = try {
            val array = JSONArray(store.getString("list", "[]"))
            (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
                .filter { present(it.videoId) }
        } catch (_: Exception) {
            emptyList()
        }
    
        scope.launch { migrate() }
    }

    private fun audioFile(id: String) = dir?.let { File(it, "$id.audio") }


    // ---- Penyimpanan publik: Download/NETA ----
    // Format dikenali dari byte awal berkas: (ekstensi, mime).
    private fun sniffExt(file: File): Pair<String, String>? {
        val head = ByteArray(12)
        val n = try {
            file.inputStream().use { it.read(head) }
        } catch (_: Exception) {
            return null
        }
        if (n < 8) return null
        if (String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") return "m4a" to "audio/mp4"
        if ((head[0].toInt() and 0xFF) == 0x1A && (head[1].toInt() and 0xFF) == 0x45 &&
            (head[2].toInt() and 0xFF) == 0xDF && (head[3].toInt() and 0xFF) == 0xA3
        ) return "webm" to "audio/webm"
        if (String(head, 0, 4, Charsets.ISO_8859_1) == "OggS") return "ogg" to "audio/ogg"
        if (String(head, 0, 3, Charsets.ISO_8859_1) == "ID3") return "mp3" to "audio/mpeg"
        return null
    }

    private fun safeName(track: Track): String {
        val raw = (track.title + " - " + track.artist)
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
        return raw.take(120).ifEmpty { track.videoId }
    }

    // Salin audio ke Download/NETA. Mengembalikan alamatnya, atau null bila gagal (berkas tetap di folder aplikasi).
    // Tag di dalam berkas M4A: judul, artis, cover, lirik. Gagal = berkas tetap utuh tanpa tag.
    private suspend fun embedTags(track: Track, file: File, lyrics: Lyrics?) {
        if (sniffExt(file)?.first != "m4a") return
        var cover: ByteArray? = null
        track.thumbnailUrl?.let { u ->
            val big = u.replace(Regex("w\\d+-h\\d+"), "w544-h544")
            cover = runCatching {
                CoverDisk.prefetch(big)
                CoverDisk.open(big)?.use { it.readBytes() }
            }.getOrNull()
        }
        val ok = M4aTagger.tag(file, track.title, track.artist, M4aTagger.lyricsText(lyrics), cover)
        android.util.Log.d("NetaTag", "tag ${track.videoId}: $ok cover=${cover?.size} lirik=${lyrics?.lines?.size}")
    }

    private fun publish(track: Track, source: File): android.net.Uri? {
        val app = appCtx ?: return null
        val (ext, mime) = sniffExt(source) ?: return null
        val name = safeName(track) + "." + ext
        return try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val resolver = app.contentResolver
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(
                        android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS + "/NETA"
                    )
                    put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                try {
                    val out = resolver.openOutputStream(uri) ?: throw IOException("no stream")
                    out.use { o -> source.inputStream().use { it.copyTo(o) } }
                    values.clear()
                    values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    return null
                }
                uri
            } else {
                if (app.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) return null
                val folder = File(
                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
                    "NETA"
                ).also { it.mkdirs() }
                var out = File(folder, name)
                var n = 1
                while (out.exists()) {
                    out = File(folder, safeName(track) + " (" + n + ")." + ext)
                    n++
                }
                source.copyTo(out)
                android.media.MediaScannerConnection.scanFile(app, arrayOf(out.path), null, null)
                android.net.Uri.fromFile(out)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun publicUri(id: String): android.net.Uri? =
        prefs?.getString("uri_$id", null)?.let { android.net.Uri.parse(it) }

    private fun publicExists(uri: android.net.Uri): Boolean {
        val app = appCtx ?: return false
        return try {
            if (uri.scheme == "file") {
                File(uri.path ?: return false).exists()
            } else {
                app.contentResolver.query(
                    uri, arrayOf(android.provider.MediaStore.MediaColumns._ID), null, null, null
                )?.use { it.moveToFirst() } == true
            }
        } catch (_: Exception) {
            false
        }
    }

    // Berkas ada di folder aplikasi atau di Download/NETA.
    private fun present(id: String): Boolean =
        audioFile(id)?.exists() == true || publicUri(id)?.let { publicExists(it) } == true

    // Alamat audio untuk diputar: folder aplikasi (lama) atau Download/NETA.
    fun uriFor(id: String): android.net.Uri? {
        if (!isDownloaded(id)) return null
        audioFile(id)?.takeIf { it.exists() }?.let { return android.net.Uri.fromFile(it) }
        return publicUri(id)?.takeIf { publicExists(it) }
    }

    // Pindahkan unduhan lama ke Download/NETA (di latar, sekali per lagu).
    private fun migrate() {
        for (t in tracks) {
            val id = t.videoId
            if (publicUri(id) != null) continue
            if (NetaPlayer.current?.videoId == id) continue
            val file = audioFile(id)?.takeIf { it.exists() } ?: continue
            val uri = publish(t, file) ?: continue
            prefs?.edit()?.putString("uri_$id", uri.toString())?.apply()
            file.delete()
        }
    }

    private fun partFile(id: String) = audioFile(id)?.let { File(it.path + ".part") }

    fun isDownloaded(id: String) = tracks.any { it.videoId == id }

    // Format audio yang dipakai saat lagu ini diunduh, misalnya "Opus \u00B7 160 kbps".
    fun qualityOf(id: String): String? = prefs?.getString("q_$id", null)

    fun fileFor(id: String): File? =
        if (isDownloaded(id)) audioFile(id)?.takeIf { it.exists() } else null

    fun lyricsFor(id: String): Lyrics? {
        val file = dir?.let { File(it, "lyrics/$id.json") } ?: return null
        if (!file.exists()) return null
        return try {
            val o = JSONObject(file.readText())
            val a = o.getJSONArray("lines")
            Lyrics(
                (0 until a.length()).map {
                    val row = a.getJSONArray(it)
                    LyricLine(row.getLong(0), row.getString(1))
                },
                o.getBoolean("synced"),
                o.optString("source")
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun saveLyrics(id: String, lyrics: Lyrics) {
        val file = dir?.let { File(it, "lyrics/$id.json") } ?: return
        val lines = JSONArray()
        lyrics.lines.forEach { lines.put(JSONArray().put(it.timeMs).put(it.text)) }
        file.writeText(
            JSONObject().put("synced", lyrics.synced).put("source", lyrics.source).put("lines", lines).toString()
        )
    }

    // Mulai unduhan baru, atau lanjutkan yang dijeda.
    fun start(context: Context, track: Track) {
        init(context)
        val id = track.videoId
        if (isDownloaded(id)) return
        if (progress.containsKey(id) && paused[id] != true) return
        val part = partFile(id) ?: return
        val target = audioFile(id) ?: return
        paused.remove(id)
        stopRequest.remove(id)
        if (pending.none { it.videoId == id }) pending = pending + track
        if (!progress.containsKey(id)) progress[id] = 0f
        try {
            val app = context.applicationContext
            androidx.core.content.ContextCompat.startForegroundService(
                app, android.content.Intent(app, com.neta.player.playback.DownloadService::class.java)
            )
        } catch (_: Exception) {
        }
        scope.launch {
            try {
                val offset = if (part.exists()) part.length() else 0L
                NetaPlayer.downloadTo(id, part, { stopRequest.containsKey(id) }, offset) { progress[id] = it }
                if (!part.renameTo(target)) throw IOException("rename failed")
                val lyr = runCatching { LyricsRepo.load(track) }.getOrNull()
                runCatching {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { embedTags(track, target, lyr) }
                }
                publish(track, target)?.let { uri ->
                    prefs?.edit()?.putString("uri_$id", uri.toString())?.apply()
                    target.delete()
                }
                NetaPlayer.takeDownloadInfo(id)?.let { prefs?.edit()?.putString("q_$id", it)?.apply() }
                runCatching { lyr?.let { saveLyrics(id, it) } }
                track.thumbnailUrl?.let { u ->
                    CoverDisk.prefetch(u)
                    CoverDisk.prefetch(u.replace(Regex("w\\d+-h\\d+"), "w544-h544"))
                }
                tracks = listOf(track) + tracks.filter { it.videoId != id }
                persist()
                clearState(id)
                say("Saved: ${track.title}")
            } catch (_: Exception) {
                when (stopRequest.remove(id)) {
                    "pause" -> paused[id] = true
                    "cancel" -> {
                        part.delete()
                        clearState(id)
                        say("Download canceled")
                    }
                    else -> {
                        part.delete()
                        clearState(id)
                        say("Download failed")
                    }
                }
            }
        }
    }

    fun pause(id: String) {
        if (progress.containsKey(id) && paused[id] != true) stopRequest[id] = "pause"
    }

    fun cancel(id: String) {
        if (!progress.containsKey(id)) return
        if (paused[id] == true) {
            partFile(id)?.delete()
            clearState(id)
        } else {
            stopRequest[id] = "cancel"
        }
    }

    private fun clearState(id: String) {
        progress.remove(id)
        paused.remove(id)
        pending = pending.filter { it.videoId != id }
    }

    fun remove(id: String) {
        audioFile(id)?.delete()
        publicUri(id)?.let { uri ->
            runCatching {
                if (uri.scheme == "file") File(uri.path ?: "").delete()
                else appCtx?.contentResolver?.delete(uri, null, null)
            }
        }
        prefs?.edit()?.remove("uri_$id")?.apply()
        dir?.let { File(it, "lyrics/$id.json").delete() }
        prefs?.edit()?.remove("q_$id")?.apply()
        tracks = tracks.filter { it.videoId != id }
        persist()
    }

    private fun persist() {
        val array = JSONArray()
        tracks.forEach { array.put(toJson(it)) }
        prefs?.edit()?.putString("list", array.toString())?.apply()
    }

    private fun say(message: String) {
        val context = appCtx ?: return
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun toJson(t: Track) = JSONObject()
        .put("id", t.videoId).put("title", t.title).put("artist", t.artist)
        .put("duration", t.duration).put("thumb", t.thumbnailUrl ?: "").put("video", t.isVideo)

    private fun fromJson(o: JSONObject) = Track(
        videoId = o.getString("id"),
        title = o.optString("title"),
        artist = o.optString("artist"),
        duration = o.optString("duration"),
        thumbnailUrl = o.optString("thumb").ifEmpty { null },
        isVideo = o.optBoolean("video")
    )
}
