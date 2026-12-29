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

    internal fun logo(c: Canvas, x: Float, y: Float, s: Float) {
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

    // Warna solid diambil dari cover (piksel berwarna diberi bobot lebih), lalu digelapkan.
    private fun tone(art: Bitmap?): Int {
        if (art == null) return 0xFF3A2A5C.toInt()
        val small = Bitmap.createScaledBitmap(art, 24, 24, true)
        val hsv = FloatArray(3)
        var r = 0f
        var g = 0f
        var b = 0f
        var sum = 0f
        for (x in 0 until 24) for (y in 0 until 24) {
            val px = small.getPixel(x, y)
            Color.colorToHSV(px, hsv)
            val w = 0.05f + hsv[1] * hsv[2]
            r += Color.red(px) * w
            g += Color.green(px) * w
            b += Color.blue(px) * w
            sum += w
        }
        Color.colorToHSV(Color.rgb((r / sum).toInt(), (g / sum).toInt(), (b / sum).toInt()), hsv)
        hsv[1] = (hsv[1] * 1.3f).coerceIn(0.3f, 0.8f)
        hsv[2] = 0.42f
        return Color.HSVToColor(hsv)
    }

    private fun round(box: RectF, r: Float) = Path().apply { addRoundRect(box, r, r, Path.Direction.CW) }

    fun render(track: Track, art: Bitmap?, lines: List<String>): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val base = tone(art)
        c.drawColor(base)

        fun centered(text: String, size: Float, bold: Boolean, color: Int, max: Int) =
            StaticLayout.Builder.obtain(text, 0, text.length, textPaint(size, bold, color), 820)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(0f, 1.2f)
                .setMaxLines(max)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()

        val title = centered(track.title, 52f, true, Color.WHITE, 2)
        val artist = centered(track.artist, 36f, false, 0xB8FFFFFF.toInt(), 1)
        val fixed = 60 + 420 + 44 + title.height + artist.height + 56 + 60
        val body = lines.joinToString("\n")
        var size = 60f
        var lyric = centered(body, size, true, Color.WHITE, 30)
        while (lyric.height > 1580 - fixed && size > 32f) {
            size -= 4f
            lyric = centered(body, size, true, Color.WHITE, 30)
        }
        val panel = (fixed + lyric.height).toFloat()
        val top = maxOf(100f, (1720f - panel) / 2f)
        val box = RectF(70f, top, 1010f, top + panel)

        // Bayangan panel.
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        shadow.color = base
        shadow.setShadowLayer(60f, 0f, 24f, 0x80000000.toInt())
        c.drawRoundRect(box, 64f, 64f, shadow)

        // Isi kaca: cover yang diburamkan, lapisan putih tipis, dan kilau di atas.
        c.save()
        c.clipPath(round(box, 64f))
        if (art != null) {
            val s = square(art)
            val cut = Bitmap.createBitmap(art, s.left, s.top, s.width(), s.height())
            val soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(cut, 8, 8, true), 96, 96, true)
            val blur = Paint(smooth)
            blur.alpha = 125
            c.drawBitmap(soft, null, Rect((W - H) / 2, 0, (W + H) / 2, H), blur)
        }
        c.drawColor(0x1AFFFFFF)
        val sheen = Paint()
        sheen.shader = LinearGradient(0f, top, 0f, top + 320f, 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(box.left, top, box.right, top + 320f, sheen)
        c.restore()

        val rim = Paint(Paint.ANTI_ALIAS_FLAG)
        rim.style = Paint.Style.STROKE
        rim.strokeWidth = 3f
        rim.shader = LinearGradient(
            box.left, box.top, box.right, box.bottom,
            intArrayOf(0xCCFFFFFF.toInt(), 0x22FFFFFF, 0x88FFFFFF.toInt()), null, Shader.TileMode.CLAMP
        )
        c.drawRoundRect(box, 64f, 64f, rim)

        // Cover besar berbingkai kaca.
        val cover = RectF(330f, top + 60f, 750f, top + 480f)
        shadow.setShadowLayer(48f, 0f, 22f, 0x99000000.toInt())
        c.drawRoundRect(cover, 56f, 56f, shadow)
        c.save()
        c.clipPath(round(cover, 56f))
        if (art != null) c.drawBitmap(art, square(art), cover, smooth) else c.drawColor(0x33FFFFFF)
        val gloss = Paint()
        gloss.shader = LinearGradient(cover.left, cover.top, cover.centerX(), cover.centerY(), 0x44FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawRect(cover, gloss)
        c.restore()
        rim.strokeWidth = 4f
        rim.shader = LinearGradient(
            cover.left, cover.top, cover.right, cover.bottom,
            intArrayOf(0xE6FFFFFF.toInt(), 0x33FFFFFF, 0x99FFFFFF.toInt()), null, Shader.TileMode.CLAMP
        )
        c.drawRoundRect(cover, 56f, 56f, rim)

        c.save()
        c.translate(130f, cover.bottom + 44f)
        title.draw(c)
        c.translate(0f, title.height.toFloat())
        artist.draw(c)
        c.translate(0f, artist.height + 56f)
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
