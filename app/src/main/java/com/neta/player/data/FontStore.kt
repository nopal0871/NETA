package com.neta.player.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import java.io.File

// Font impor milik pengguna (.ttf / .otf). Disalin ke penyimpanan aplikasi, jadi tetap ada
// walau file asli dihapus. selected == null berarti font bawaan NETA.
object FontStore {
    private const val MAX_BYTES = 15L * 1024 * 1024

    class UserFont(val id: String, val name: String)

    var fonts by mutableStateOf<List<UserFont>>(emptyList())
        private set
    var selected by mutableStateOf<String?>(null)
        private set

    private var dir: File? = null
    private var prefs: SharedPreferences? = null
    private val cache = HashMap<String, FontFamily>()

    // Keluarga font yang dipakai tema; null = bawaan.
    val family: FontFamily?
        get() = selected?.let { familyOf(it) }

    fun familyOf(id: String): FontFamily? {
        cache[id]?.let { return it }
        val file = File(dir ?: return null, id)
        if (!file.exists()) return null
        // Font rusak ditolak di sini, bukan saat menggambar teks.
        if (runCatching { Typeface.createFromFile(file) }.isFailure) return null
        val made = runCatching { FontFamily(Font(file)) }.getOrNull() ?: return null
        cache[id] = made
        return made
    }

    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        prefs = app.getSharedPreferences("fonts", Context.MODE_PRIVATE)
        dir = File(app.filesDir, "fonts").apply { mkdirs() }
        refresh()
        val saved = prefs?.getString("selected", null)
        selected = if (saved != null && fonts.any { it.id == saved }) saved else null
    }

    private fun refresh() {
        fonts = (dir?.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension.lowercase() in setOf("ttf", "otf") }
            .sortedBy { it.name.lowercase() }
            .map { UserFont(it.name, it.nameWithoutExtension) }
    }

    fun choose(id: String?) {
        selected = id
        prefs?.edit()?.putString("selected", id)?.apply()
    }

    fun remove(id: String) {
        dir?.let { File(it, id).delete() }
        cache.remove(id)
        if (selected == id) choose(null)
        refresh()
    }

    // Panggil dari thread IO. Mengembalikan pesan untuk ditampilkan.
    fun import(context: Context, uris: List<Uri>): String {
        val target = dir ?: return "Fonts are not ready yet"
        val resolver = context.applicationContext.contentResolver
        var added = 0
        var skipped = 0
        for (uri in uris) {
            val display = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull() ?: "font"
            val ext = display.substringAfterLast('.', "").lowercase()
            if (ext != "ttf" && ext != "otf") {
                skipped++
                continue
            }
            val base = display.substringBeforeLast('.')
                .replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "font" }
            var file = File(target, "$base.$ext")
            var n = 2
            while (file.exists()) {
                file = File(target, "$base ($n).$ext")
                n++
            }
            val ok = try {
                resolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { input.copyTo(it) }
                } != null && file.length() in 1..MAX_BYTES && validHeader(file) &&
                    runCatching { Typeface.createFromFile(file) }.isSuccess
            } catch (e: Exception) {
                false
            }
            if (ok) added++ else {
                file.delete()
                skipped++
            }
        }
        refresh()
        return when {
            added > 0 && skipped == 0 -> "Imported $added font${if (added > 1) "s" else ""}"
            added > 0 -> "Imported $added, skipped $skipped (only .ttf or .otf, max 15 MB)"
            else -> "No font imported (only .ttf or .otf, max 15 MB)"
        }
    }

    // Tanda awal berkas TrueType / OpenType (CFF).
    private fun validHeader(file: File): Boolean {
        val head = ByteArray(4)
        val read = file.inputStream().use { it.read(head) }
        if (read < 4) return false
        val tag = String(head, Charsets.ISO_8859_1)
        return tag == "OTTO" || tag == "true" ||
            (head[0].toInt() == 0 && head[1].toInt() == 1 && head[2].toInt() == 0 && head[3].toInt() == 0)
    }
}
