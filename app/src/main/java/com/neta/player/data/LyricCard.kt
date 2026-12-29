package com.neta.player.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import java.io.File

// Kartu lirik 1080x1920 dengan watermark "generated from [logo] NETA".
object LyricCard {
    private const val W = 1080
    private const val H = 1920

    fun cover(url: String?): Bitmap? {
        val u = url?.replace(Regex("w\\d+-h\\d+"), "w544-h544") ?: return null
        return runCatching { CoverDisk.open(u).use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    private fun square(b: Bitmap): Rect {
        val s = minOf(b.width, b.height)
        val x = (b.width - s) / 2
        val y = (b.height - s) / 2
        return Rect(x, y, x + s, y + s)
    }

    private fun logo(c: Canvas, x: Float, y: Float, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(x, y, x + s, y + s, 0xFF7C4DFF.toInt(), 0xFF00C8D7.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(x, y, x + s, y + s), s * 0.26f, s * 0.26f, p)
        p.shader = null
        p.color = Color.WHITE
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * 0.11f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        val n = Path()
        n.moveTo(x + s * 0.30f, y + s * 0.72f)
        n.lineTo(x + s * 0.30f, y + s * 0.28f)
        n.lineTo(x + s * 0.70f, y + s * 0.72f)
        n.lineTo(x + s * 0.70f, y + s * 0.28f)
        c.drawPath(n, p)
    }

    private fun layout(text: String, paint: TextPaint, width: Int, lines: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, 1.15f)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    private fun textPaint(size: Float, bold: Boolean, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        this.color = color
    }

    fun render(track: Track, art: Bitmap?, lines: List<String>): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawColor(0xFF2A1C3C.toInt())
        if (art != null) {
            val s = square(art)
            val cut = Bitmap.createBitmap(art, s.left, s.top, s.width(), s.height())
            val tiny = Bitmap.createScaledBitmap(cut, 8, 8, true)
            val soft = Bitmap.createScaledBitmap(tiny, 96, 96, true)
            c.drawBitmap(soft, null, Rect((W - H) / 2, 0, (W + H) / 2, H), smooth)
        }
        c.drawColor(0x80000000.toInt())

        val box = RectF(90f, 260f, 310f, 480f)
        c.save()
        c.clipPath(Path().apply { addRoundRect(box, 36f, 36f, Path.Direction.CW) })
        if (art != null) c.drawBitmap(art, square(art), box, smooth)
        else c.drawColor(0x33FFFFFF)
        c.restore()

        val title = layout(track.title, textPaint(52f, true, Color.WHITE), 645, 2)
        val artist = layout(track.artist, textPaint(38f, false, 0xB3FFFFFF.toInt()), 645, 1)
        c.save()
        c.translate(345f, 370f - (title.height + artist.height) / 2f)
        title.draw(c)
        c.translate(0f, title.height.toFloat() + 8f)
        artist.draw(c)
        c.restore()

        // Ukuran huruf lirik mengecil sampai muat.
        val body = lines.joinToString("\n")
        var size = 76f
        var lyric = layout(body, textPaint(size, true, Color.WHITE), W - 180, 30)
        while (lyric.height > 1080 && size > 36f) {
            size -= 4f
            lyric = layout(body, textPaint(size, true, Color.WHITE), W - 180, 30)
        }
        c.save()
        c.translate(90f, 600f)
        lyric.draw(c)
        c.restore()

        val small = textPaint(34f, false, 0xC0FFFFFF.toInt())
        val brand = textPaint(44f, true, Color.WHITE)
        val label = "generated from"
        c.drawText(label, 90f, 1826f, small)
        val x = 90f + small.measureText(label) + 18f
        logo(c, x, 1782f, 64f)
        c.drawText("NETA", x + 80f, 1830f, brand)
        return out
    }

    fun share(context: Context, card: Bitmap) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val file = File(dir, "neta-lyrics.png")
        file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
        val send = Intent(Intent.ACTION_SEND).setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri("lyrics", uri)
        context.startActivity(Intent.createChooser(send, "Share lyrics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // Simpan ke Pictures/NETA (Android 10 ke atas).
    fun save(context: Context, card: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "neta-lyrics-${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NETA")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }.isSuccess
    }
}
