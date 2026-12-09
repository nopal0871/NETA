package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

object HeroStore {
    private const val MAX_BYTES = 30L * 1024 * 1024

    var path by mutableStateOf<String?>(null)
        private set
    var isVideo by mutableStateOf(false)
        private set
    var durationMs by mutableStateOf(0L)
        private set

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val store = context.applicationContext.getSharedPreferences("hero", Context.MODE_PRIVATE)
        prefs = store
        val saved = store.getString("path", null)
        if (saved != null && File(saved).exists()) {
            path = saved
            isVideo = store.getBoolean("video", false)
            durationMs = store.getLong("duration", 0L)
        }
    }

    // Panggil dari thread IO. Mengembalikan pesan error, atau null kalau berhasil.
    fun save(context: Context, uri: Uri): String? {
        val app = context.applicationContext
        val resolver = app.contentResolver
        val video = resolver.getType(uri)?.startsWith("video") == true
        val size = runCatching { resolver.openFileDescriptor(uri, "r")?.use { it.statSize } }
            .getOrNull() ?: -1L
        if (size > MAX_BYTES) return "File too large (max 30 MB)"

        val dir = File(app.filesDir, "hero").apply { mkdirs() }
        val target = File(dir, "hero_${System.currentTimeMillis()}.${if (video) "mp4" else "jpg"}")
        try {
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { input.copyTo(it) }
            } ?: return "Could not open file"
        } catch (e: Exception) {
            target.delete()
            return "Could not copy file"
        }
        if (target.length() > MAX_BYTES) {
            target.delete()
            return "File too large (max 30 MB)"
        }

        val duration = if (video) readDuration(target) else 0L
        prefs?.edit()
            ?.putString("path", target.path)
            ?.putBoolean("video", video)
            ?.putLong("duration", duration)
            ?.apply()
        path = target.path
        isVideo = video
        durationMs = duration
        dir.listFiles()?.filter { it != target }?.forEach { it.delete() }
        return null
    }

    fun clear() {
        path?.let { File(it).delete() }
        prefs?.edit()?.clear()?.apply()
        path = null
        isVideo = false
        durationMs = 0L
    }

    private fun readDuration(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }
}
