package com.neta.player.data

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest

// Cover disimpan ke penyimpanan supaya tetap tampil saat offline.
object CoverDisk {
    private const val LIMIT_BYTES = 120L * 1024 * 1024
    private var dir: File? = null
    private val sizePart = Regex("w\\d+-h\\d+")

    fun init(context: Context) {
        if (dir != null) return
        val folder = File(context.applicationContext.filesDir, "covers").also { it.mkdirs() }
        dir = folder
        Thread { prune(folder) }.start()
    }

    private fun prune(folder: File) {
        try {
            val files = folder.listFiles()?.sortedBy { it.lastModified() } ?: return
            var total = files.sumOf { it.length() }
            for (file in files) {
                if (total <= LIMIT_BYTES) break
                total -= file.length()
                file.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun key(text: String): String =
        MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun exact(url: String) = dir?.let { File(it, key(url)) }

    private fun base(url: String) = dir?.let { File(it, "b_" + key(url.replace(sizePart, "w0-h0"))) }

    private fun File?.ready(): File? = this?.takeIf { it.exists() && it.length() > 0 }

    // Berkas cover yang tersimpan untuk URL ini (ukuran apa pun), atau null.
    fun cachedFile(url: String): File? = exact(url).ready() ?: base(url).ready()

    fun open(url: String): InputStream {
        exact(url).ready()?.let {
            it.setLastModified(System.currentTimeMillis())
            return it.inputStream()
        }
        val bytes = try {
            URL(url).openStream().use { it.readBytes() }
        } catch (e: Exception) {
            base(url).ready()?.let { return it.inputStream() }
            throw e
        }
        try {
            exact(url)?.writeBytes(bytes)
            base(url)?.let { if (!it.exists() || bytes.size > it.length()) it.writeBytes(bytes) }
        } catch (_: Exception) {
        }
        return ByteArrayInputStream(bytes)
    }

    fun prefetch(url: String) {
        runCatching { open(url).close() }
    }
}
