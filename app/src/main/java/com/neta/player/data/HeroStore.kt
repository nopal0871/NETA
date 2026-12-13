package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import java.io.File

object HeroStore {
    private const val MAX_BYTES = 30L * 1024 * 1024

    var path by mutableStateOf<String?>(null)
        private set
    var isVideo by mutableStateOf(false)
        private set
    var durationMs by mutableStateOf(0L)
        private set

    var startMs by mutableStateOf(0L)
        private set
    var zoom by mutableStateOf(1f)
        private set
    var cx by mutableStateOf(0.5f)
        private set
    var cy by mutableStateOf(0.5f)
        private set
    var srcWidth by mutableStateOf(0)
        private set
    var srcHeight by mutableStateOf(0)
        private set

    // Rasio dianggap pas bila dekat 16:9; ukuran yang tak diketahui dianggap pas.
    val ratioOk: Boolean
        get() = srcWidth <= 0 || srcHeight <= 0 ||
            abs(srcWidth.toFloat() / srcHeight - 16f / 9f) < 0.03f
    val tooLong: Boolean
        get() = isVideo && durationMs > 10_500L

    // Layar atur hanya muncul bila rasio atau durasinya berbeda.
    fun needsEdit(): Boolean = !ratioOk || tooLong

    fun applyEdit(start: Long, newZoom: Float, newCx: Float, newCy: Float) {
        startMs = start
        zoom = newZoom
        cx = newCx
        cy = newCy
        prefs?.edit()
            ?.putLong("startMs", start)
            ?.putFloat("zoom", newZoom)
            ?.putFloat("cx", newCx)
            ?.putFloat("cy", newCy)
            ?.apply()
    }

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
            startMs = store.getLong("startMs", 0L)
            zoom = store.getFloat("zoom", 1f)
            cx = store.getFloat("cx", 0.5f)
            cy = store.getFloat("cy", 0.5f)
            srcWidth = store.getInt("srcW", 0)
            srcHeight = store.getInt("srcH", 0)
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
        val (sw, sh) = readSize(target, video)
        prefs?.edit()
            ?.putString("path", target.path)
            ?.putBoolean("video", video)
            ?.putLong("duration", duration)
            ?.putLong("startMs", 0L)
            ?.putFloat("zoom", 1f)
            ?.putFloat("cx", 0.5f)
            ?.putFloat("cy", 0.5f)
            ?.putInt("srcW", sw)
            ?.putInt("srcH", sh)
            ?.apply()
        path = target.path
        isVideo = video
        durationMs = duration
        startMs = 0L
        zoom = 1f
        cx = 0.5f
        cy = 0.5f
        srcWidth = sw
        srcHeight = sh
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

    // Ukuran tampil (sudah memperhitungkan rotasi); (0, 0) bila tidak terbaca.
    private fun readSize(file: File, video: Boolean): Pair<Int, Int> {
        return try {
            if (video) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.path)
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rot == 90 || rot == 270) Pair(h, w) else Pair(w, h)
                } finally {
                    runCatching { retriever.release() }
                }
            } else {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(file.path, bounds)
                val orientation = android.media.ExifInterface(file.path)
                    .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                if (orientation == 6 || orientation == 8) Pair(bounds.outHeight, bounds.outWidth)
                else Pair(bounds.outWidth, bounds.outHeight)
            }
        } catch (e: Exception) {
            Pair(0, 0)
        }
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
