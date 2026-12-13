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
                .filter { audioFile(it.videoId)?.exists() == true }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun audioFile(id: String) = dir?.let { File(it, "$id.audio") }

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
                NetaPlayer.takeDownloadInfo(id)?.let { prefs?.edit()?.putString("q_$id", it)?.apply() }
                runCatching { LyricsRepo.load(track)?.let { saveLyrics(id, it) } }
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
