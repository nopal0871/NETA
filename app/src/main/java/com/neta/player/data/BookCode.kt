package com.neta.player.data

import android.graphics.Bitmap
import android.util.Base64
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject

// Isi buku yang dipinjamkan, dikemas ke QR. Tanpa server.
object BookCode {
    private const val PREFIX = "NETA1:"
    private const val MAX_TEXT = 2300
    private const val MAX_SONGS = 100
    private val videoId = Regex("[A-Za-z0-9_-]{11}")

    class Lent(val name: String, val tracks: List<Track>)

    private fun pack(name: String, tracks: List<Track>): String {
        val songs = JSONArray()
        tracks.forEach {
            songs.put(JSONArray().put(it.videoId).put(it.title.take(60)).put(it.artist.take(40)).put(it.duration))
        }
        val json = JSONObject().put("n", name.take(40)).put("t", songs).toString()
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(json.toByteArray()) }
        return PREFIX + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    // Mengembalikan teks QR dan jumlah lagu yang muat.
    fun encode(name: String, tracks: List<Track>): Pair<String, Int>? {
        var count = tracks.count { videoId.matches(it.videoId) }.coerceAtMost(MAX_SONGS)
        val usable = tracks.filter { videoId.matches(it.videoId) }
        while (count > 0) {
            val text = pack(name, usable.take(count))
            if (text.length <= MAX_TEXT) return text to count
            count -= maxOf(1, count / 10)
        }
        return null
    }

    // Isi QR berasal dari orang lain: batasi ukuran dan periksa tiap ID.
    fun decode(text: String): Lent? = runCatching {
        require(text.startsWith(PREFIX) && text.length < 6000)
        val packed = Base64.decode(text.removePrefix(PREFIX), Base64.URL_SAFE)
        val out = ByteArrayOutputStream()
        GZIPInputStream(packed.inputStream()).use { input ->
            val chunk = ByteArray(4096)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) break
                out.write(chunk, 0, n)
                require(out.size() < 100_000)
            }
        }
        val json = JSONObject(out.toString("UTF-8"))
        val songs = json.getJSONArray("t")
        val tracks = (0 until minOf(songs.length(), MAX_SONGS)).mapNotNull { i ->
            val s = songs.getJSONArray(i)
            val id = s.getString(0)
            if (!videoId.matches(id)) null
            else Track(
                videoId = id, title = s.optString(1).take(60), artist = s.optString(2).take(40),
                duration = s.optString(3).take(10), thumbnailUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
                isVideo = false
            )
        }
        require(tracks.isNotEmpty())
        Lent(json.optString("n").take(40).ifBlank { "Borrowed book" }, tracks.distinctBy { it.videoId })
    }.getOrNull()

    private const val SONG = "NETAS:"
    private val artHosts = listOf("https://lh3.googleusercontent.com/", "https://i.ytimg.com/", "https://yt3.ggpht.com/")

    // Satu lagu untuk dibagikan.
    fun encodeSong(track: Track): String {
        require(videoId.matches(track.videoId))
        val art = track.thumbnailUrl?.takeIf { url -> url.length < 300 && artHosts.any { url.startsWith(it) } }.orEmpty()
        val json = JSONArray().put(track.videoId).put(track.title.take(80)).put(track.artist.take(60))
            .put(track.duration).put(art).toString()
        return SONG + Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE)
    }

    fun decodeSong(text: String): Track? = runCatching {
        require(text.startsWith(SONG) && text.length < 2000)
        val s = JSONArray(String(Base64.decode(text.removePrefix(SONG), Base64.URL_SAFE)))
        val id = s.getString(0)
        require(videoId.matches(id))
        val art = s.optString(4).takeIf { url -> artHosts.any { url.startsWith(it) } }
        Track(
            videoId = id, title = s.optString(1).take(80), artist = s.optString(2).take(60),
            duration = s.optString(3).take(10),
            thumbnailUrl = art ?: "https://i.ytimg.com/vi/$id/mqdefault.jpg", isVideo = false
        )
    }.getOrNull()

    // Barcode garis (Code 128): hanya ID satu lagu.
    private const val BAR = "NP:"

    fun encodeBar(track: Track): String? = if (videoId.matches(track.videoId)) BAR + track.videoId else null

    fun decodeBar(text: String): String? =
        text.takeIf { it.startsWith(BAR) }?.removePrefix(BAR)?.takeIf { videoId.matches(it) }

    fun qr(text: String): Bitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 3))
        val w = matrix.width
        val px = IntArray(w * w) { if (matrix.get(it % w, it / w)) -0x1000000 else -1 }
        return Bitmap.createBitmap(px, w, w, Bitmap.Config.ARGB_8888)
    }

    // Membaca QR dari screenshot atau foto.
    fun read(image: Bitmap): String? {
        val bitmap = if (image.config == Bitmap.Config.ARGB_8888) image else image.copy(Bitmap.Config.ARGB_8888, false)
        val px = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(px, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, px)
        val hints = mapOf(DecodeHintType.TRY_HARDER to true)
        return sequenceOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))
            .mapNotNull { runCatching { MultiFormatReader().decode(BinaryBitmap(it), hints).text }.getOrNull() }
            .firstOrNull()
    }
}
