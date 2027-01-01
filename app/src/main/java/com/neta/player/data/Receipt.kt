package com.neta.player.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.oned.Code128Writer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Poster playlist bergaya struk belanja, ukuran tetap 9:16.
object Receipt {
    const val QR = 0
    const val BAR = 1
    private const val W = 1080
    private const val H = 1920
    private const val LEFT = 110f
    private const val RIGHT = 970f
    private const val INK = 0xFF222222.toInt()
    private const val GRAY = 0xFF55534E.toInt()

    private fun seconds(text: String): Int =
        text.split(":").fold(0) { total, part -> total * 60 + (part.trim().toIntOrNull() ?: 0) }

    private fun clock(s: Int) =
        if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)

    private fun fit(text: String, paint: Paint, width: Float): String {
        if (paint.measureText(text) <= width) return text
        val n = paint.breakText(text, true, width - paint.measureText("\u2026"), null)
        return text.take(n).trimEnd() + "\u2026"
    }

    fun render(title: String, tracks: List<Track>, code: Int): Bitmap {
        val image = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(image)
        c.drawColor(0xFF1B1B1E.toInt())

        // Kertas dengan tepi bergerigi.
        val paper = Path().apply {
            moveTo(60f, 70f)
            var x = 60f
            while (x < 1020f) {
                lineTo(x + 20f, 50f)
                lineTo(x + 40f, 70f)
                x += 40f
            }
            lineTo(1020f, 1850f)
            while (x > 60f) {
                lineTo(x - 20f, 1870f)
                lineTo(x - 40f, 1850f)
                x -= 40f
            }
            close()
        }
        c.drawPath(paper, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD6D5D0.toInt() })

        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
        fun text(s: String, x: Float, y: Float, size: Float, align: Paint.Align = Paint.Align.LEFT, color: Int = INK, bold: Boolean = false) {
            ink.textSize = size
            ink.textAlign = align
            ink.color = color
            ink.typeface = Typeface.create(Typeface.MONOSPACE, if (bold) Typeface.BOLD else Typeface.NORMAL)
            c.drawText(s, x, y, ink)
        }
        val dash = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = INK
            pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
        }
        fun rule(y: Float) = c.drawPath(Path().apply { moveTo(LEFT, y); lineTo(RIGHT, y) }, dash)

        LyricCard.logo(c, 480f, 100f, 120f)
        text("NETA", 540f, 280f, 72f, Paint.Align.CENTER, bold = true)
        text("TOKO LAGU \u00B7 BUKA 24 JAM", 540f, 330f, 30f, Paint.Align.CENTER)
        ink.textSize = 50f
        ink.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        text(fit(title.trim().ifEmpty { "PLAYLIST" }.uppercase(), ink, RIGHT - LEFT), 540f, 405f, 50f, Paint.Align.CENTER, bold = true)
        text(SimpleDateFormat("dd/MM/yyyy  HH:mm", Locale.US).format(Date()), LEFT, 465f, 30f)
        text("NO. %04d".format(tracks.size), RIGHT, 465f, 30f, Paint.Align.RIGHT)
        rule(495f)

        // Kode di bagian bawah menentukan berapa lagu yang muat di atasnya.
        val footer = if (code == QR) 1025f else 1340f
        val room = ((footer - 570f) / 84f).toInt()
        tracks.take(room).forEachIndexed { i, t ->
            val y = 552f + i * 84f
            ink.textSize = 34f
            ink.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            text(fit("%02d %s".format(i + 1, t.title.uppercase()), ink, 690f), LEFT, y, 34f)
            text(t.duration, RIGHT, y, 34f, Paint.Align.RIGHT)
            ink.textSize = 28f
            text(fit(t.artist, ink, 690f), LEFT + 62f, y + 34f, 28f, color = GRAY)
        }
        if (tracks.size > room) {
            text("+ ${tracks.size - room} lagu lainnya", 540f, 552f + room * 84f, 32f, Paint.Align.CENTER, GRAY)
        }

        val top = tracks.filter { it.artist.isNotBlank() }.groupBy { it.artist }.maxByOrNull { it.value.size }?.key ?: "-"
        rule(footer)
        text("JUMLAH LAGU", LEFT, footer + 50f, 32f)
        text("${tracks.size}", RIGHT, footer + 50f, 32f, Paint.Align.RIGHT)
        text("ARTIS TERBANYAK", LEFT, footer + 96f, 32f)
        ink.textSize = 32f
        text(fit(top.uppercase(), ink, 520f), RIGHT, footer + 96f, 32f, Paint.Align.RIGHT)
        text("TOTAL DURASI", LEFT, footer + 156f, 42f, bold = true)
        text(clock(tracks.sumOf { seconds(it.duration) }), RIGHT, footer + 156f, 42f, Paint.Align.RIGHT, bold = true)
        rule(footer + 188f)

        val sharp = Paint().apply { isFilterBitmap = false }
        if (code == QR) {
            val made = BookCode.encode(title.trim().ifEmpty { "Playlist" }, tracks)
            if (made != null) {
                val qr = BookCode.qr(made.first)
                val side = qr.width * maxOf(1, 495 / qr.width)
                val x = (W - side) / 2f
                val y = footer + 205f
                c.drawBitmap(qr, Rect(0, 0, qr.width, qr.height), RectF(x, y, x + side, y + side), sharp)
                val note = if (made.second < tracks.size) "QR: ${made.second} dari ${tracks.size} lagu" else "QR: semua lagu"
                text(note, 540f, footer + 735f, 30f, Paint.Align.CENTER, GRAY)
            }
        } else {
            // Barcode garis hanya muat sedikit data: berisi lagu pertama.
            val first = tracks.firstOrNull { BookCode.encodeBar(it) != null }
            val value = first?.let { BookCode.encodeBar(it) }
            if (value != null) {
                val m = Code128Writer().encode(value, BarcodeFormat.CODE_128, 0, 1, mapOf(EncodeHintType.MARGIN to 10))
                val unit = maxOf(1, 840 / m.width)
                val x0 = (W - m.width * unit) / 2f
                val bar = Paint().apply { color = INK }
                for (i in 0 until m.width) {
                    if (m.get(i, 0)) c.drawRect(x0 + i * unit, footer + 220f, x0 + (i + 1) * unit, footer + 380f, bar)
                }
                ink.textSize = 30f
                text(fit("SCAN: " + first.title, ink, RIGHT - LEFT), 540f, footer + 425f, 30f, Paint.Align.CENTER, GRAY)
            }
        }
        text("TERIMA KASIH SUDAH MENDENGAR", 540f, 1815f, 32f, Paint.Align.CENTER)
        return image
    }

    fun share(context: Context, image: Bitmap) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "neta-receipt.png")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri("receipt", uri)
        context.startActivity(Intent.createChooser(send, "Share receipt").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // Simpan ke Pictures/NETA (Android 10 ke atas).
    fun save(context: Context, image: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "neta-receipt-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NETA")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.isSuccess
    }
}
