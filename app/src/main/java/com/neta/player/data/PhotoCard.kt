package com.neta.player.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

object PhotoCard {
    private const val MAX = 1920

    fun load(context: Context, uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = max(info.size.width, info.size.height)
                if (long > MAX) d.setTargetSize(info.size.width * MAX / long, info.size.height * MAX / long)
            }
        } else {
            val cr = context.contentResolver
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (max(o.outWidth, o.outHeight) / sample > MAX) sample *= 2
            val raw = cr.openInputStream(uri)!!.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }!!
            val turn = cr.openInputStream(uri)!!.use {
                when (android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)) {
                    6 -> 90f
                    3 -> 180f
                    8 -> 270f
                    else -> 0f
                }
            }
            if (turn == 0f) raw
            else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(turn) }, true)
        }
    }.getOrNull()

    // filter: 0 normal, 1 mono, 2 sepia. exposure -1..1, gamma 0.5..2, saturation 0..2.
    fun adjust(src: Bitmap, exposure: Float, gamma: Float, saturation: Float, filter: Int): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        val gain = 2f.pow(exposure)
        val lut = IntArray(256) {
            ((it / 255f * gain).coerceIn(0f, 1f).pow(1f / gamma) * 255f).toInt().coerceIn(0, 255)
        }
        val sat = if (filter == 0) saturation else 0f
        for (i in px.indices) {
            val c = px[i]
            var r = lut[(c shr 16) and 255].toFloat()
            var g = lut[(c shr 8) and 255].toFloat()
            var b = lut[c and 255].toFloat()
            val y = 0.299f * r + 0.587f * g + 0.114f * b
            r = y + (r - y) * sat
            g = y + (g - y) * sat
            b = y + (b - y) * sat
            if (filter == 2) {
                r = y * 1.08f + 12f
                g = y * 0.95f + 4f
                b = y * 0.76f
            }
            px[i] = Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), b.toInt().coerceIn(0, 255))
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    fun blur(src: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(src, max(2, src.width / 40), max(2, src.height / 40), true)
        return Bitmap.createScaledBitmap(small, small.width * 6, small.height * 6, true)
    }

    // x, y = titik tengah kartu (0..1), angle dalam derajat.
    class Item(
        val title: String, val artist: String, val art: Bitmap?, val x: Float, val y: Float,
        val scale: Float, val angle: Float, val big: Boolean, val behind: Boolean
    )

    private fun box(i: Item, w: Float, h: Float): RectF {
        val cw = min(w, h) * (if (i.big) 0.62f else 0.78f) * i.scale
        val ch = cw * (if (i.big) 1.515f else 0.29f)
        return RectF(i.x * w - cw / 2, i.y * h - ch / 2, i.x * w + cw / 2, i.y * h + ch / 2)
    }

    fun hit(i: Item, px: Float, py: Float, w: Float, h: Float): Boolean {
        val b = box(i, w, h)
        val point = floatArrayOf(px, py)
        Matrix().apply { setRotate(-i.angle, b.centerX(), b.centerY()) }.mapPoints(point)
        return b.contains(point[0], point[1])
    }

    // Garis penanda kartu terpilih, hanya untuk pratinjau.
    fun outline(c: Canvas, i: Item, w: Float, h: Float) {
        val b = box(i, w, h)
        val gap = min(w, h) * 0.012f
        b.inset(-gap, -gap)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = gap * 0.35f
            color = Color.WHITE
            pathEffect = android.graphics.DashPathEffect(floatArrayOf(gap * 1.5f, gap), 0f)
        }
        c.save()
        c.rotate(i.angle, b.centerX(), b.centerY())
        c.drawRoundRect(b, gap * 3, gap * 3, p)
        c.restore()
    }

    // Urutan: foto, kartu di belakang orang, potongan orang, kartu depan, watermark.
    // phase != null dipakai untuk ayunan pada versi video.
    fun draw(
        c: Canvas, w: Float, h: Float, photo: Bitmap, soft: Bitmap, cards: List<Item>,
        front: Bitmap?, phase: Float? = null, mark: Float = 1f
    ) {
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val full = RectF(0f, 0f, w, h)
        c.drawBitmap(photo, null, full, smooth)
        fun one(n: Int, i: Item) {
            val lift = if (phase == null) 0f else sin(phase + n * 1.3f) * 0.014f * h
            val tilt = if (phase == null) 0f else cos(phase + n * 1.3f) * 2f
            val b = box(i, w, h)
            b.offset(0f, lift)
            card(c, full, soft, i, b, i.angle + tilt)
        }
        cards.forEachIndexed { n, i -> if (i.behind) one(n, i) }
        if (front != null) c.drawBitmap(front, null, full, smooth)
        cards.forEachIndexed { n, i -> if (!i.behind) one(n, i) }
        watermark(c, w, h, min(w, h), mark)
    }

    private fun card(c: Canvas, full: RectF, soft: Bitmap, i: Item, box: RectF, angle: Float) {
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val cw = box.width()
        val edge = if (i.big) cw * 0.16f else box.height()
        val r = if (i.big) cw * 0.13f else box.height() * 0.28f
        val shape = Path().apply { addRoundRect(box, r, r, Path.Direction.CW) }
        c.save()
        c.rotate(angle, box.centerX(), box.centerY())

        val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        shadow.color = 0x40000000
        shadow.setShadowLayer(edge * 0.2f, 0f, edge * 0.08f, 0x80000000.toInt())
        c.drawRoundRect(box, r, r, shadow)

        // Potongan ikut berputar, tapi isi blur tetap tegak mengikuti foto.
        c.save()
        c.clipPath(shape)
        c.rotate(-angle, box.centerX(), box.centerY())
        c.drawBitmap(soft, null, full, smooth)
        c.drawColor(if (i.big) 0x70000000 else 0x30000000)
        c.restore()

        val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
        sheen.shader = LinearGradient(0f, box.top, 0f, box.bottom, if (i.big) 0x26FFFFFF else 0x40FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP)
        c.drawRoundRect(box, r, r, sheen)

        val rim = Paint(Paint.ANTI_ALIAS_FLAG)
        rim.style = Paint.Style.STROKE
        rim.strokeWidth = edge * 0.015f
        rim.shader = LinearGradient(
            box.left, box.top, box.right, box.bottom,
            intArrayOf(0xE0FFFFFF.toInt(), 0x30FFFFFF, 0x90FFFFFF.toInt()), null, Shader.TileMode.CLAMP
        )
        c.drawRoundRect(box, r, r, rim)

        if (i.big) large(c, i, box) else small(c, i, box, r)
        c.restore()
    }

    private fun picture(c: Canvas, art: Bitmap?, into: RectF, r: Float) {
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.save()
        c.clipPath(Path().apply { addRoundRect(into, r, r, Path.Direction.CW) })
        if (art != null) {
            val side = min(art.width, art.height)
            val sx = (art.width - side) / 2
            val sy = (art.height - side) / 2
            c.drawBitmap(art, Rect(sx, sy, sx + side, sy + side), into, smooth)
        } else c.drawColor(0x33FFFFFF)
        c.restore()
    }

    private fun words(size: Float, tint: Int, bold: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setShadowLayer(size * 0.18f, 0f, 0f, 0x80000000.toInt())
    }

    private fun fit(text: String, p: TextPaint, room: Float) =
        TextUtils.ellipsize(text, p, room, TextUtils.TruncateAt.END).toString()

    private fun small(c: Canvas, i: Item, box: RectF, r: Float) {
        val ch = box.height()
        val pad = ch * 0.13f
        val cover = RectF(box.left + pad, box.top + pad, box.left + ch - pad, box.bottom - pad)
        picture(c, i.art, cover, r * 0.7f)
        val tx = cover.right + pad * 1.4f
        val room = box.right - pad * 1.4f - tx
        val title = words(ch * 0.23f, Color.WHITE, true)
        c.drawText(fit(i.title, title, room), tx, box.centerY() - ch * 0.04f, title)
        val artist = words(ch * 0.18f, 0xD0FFFFFF.toInt(), false)
        c.drawText(fit(i.artist, artist, room), tx, box.centerY() + ch * 0.24f, artist)
    }

    // Semua ukuran relatif terhadap lebar kartu (u).
    private fun large(c: Canvas, i: Item, box: RectF) {
        val u = box.width()
        val pad = u * 0.075f
        val left = box.left + pad
        val right = box.right - pad
        val top = box.top
        picture(c, i.art, RectF(left, top + pad, right, top + pad + (right - left)), u * 0.06f)

        val room = right - left - u * 0.12f
        val title = words(u * 0.062f, Color.WHITE, true)
        c.drawText(fit(i.title, title, room), left, top + u * 1.02f, title)
        val artist = words(u * 0.052f, 0xB0FFFFFF.toInt(), false)
        c.drawText(fit(i.artist, artist, room), left, top + u * 1.09f, artist)

        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val dim = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x50FFFFFF }
        fun bar(x0: Float, x1: Float, y: Float, done: Float) {
            val t = u * 0.009f
            c.drawRoundRect(RectF(x0, y - t, x1, y + t), t, t, dim)
            c.drawRoundRect(RectF(x0, y - t, x0 + (x1 - x0) * done, y + t), t, t, fill)
        }
        fun shape(vararg v: Float, paint: Paint = fill) {
            val path = Path()
            path.moveTo(v[0], v[1])
            for (k in 2 until v.size step 2) path.lineTo(v[k], v[k + 1])
            path.close()
            c.drawPath(path, paint)
        }

        // ikon gelombang
        floatArrayOf(0.35f, 0.75f, 1f, 0.55f, 0.3f).forEachIndexed { n, level ->
            val x = right - u * 0.075f + n * u * 0.018f
            val half = u * 0.035f * level
            val y = top + u * 1.035f
            c.drawRoundRect(RectF(x, y - half, x + u * 0.009f, y + half), u * 0.005f, u * 0.005f, fill)
        }

        bar(left, right, top + u * 1.155f, 0.28f)
        val time = words(u * 0.036f, 0x90FFFFFF.toInt(), false)
        c.drawText("1:12", left, top + u * 1.215f, time)
        c.drawText("-3:11", right - time.measureText("-3:11"), top + u * 1.215f, time)

        val y = top + u * 1.32f
        val mid = box.centerX()
        // bintang
        val star = Path()
        for (k in 0 until 10) {
            val rad = u * (if (k % 2 == 0) 0.038f else 0.017f)
            val a = (-Math.PI / 2 + k * Math.PI / 5).toFloat()
            val x = left + u * 0.038f + cos(a) * rad
            val py = y + sin(a) * rad
            if (k == 0) star.moveTo(x, py) else star.lineTo(x, py)
        }
        star.close()
        c.drawPath(star, Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = u * 0.007f
            strokeJoin = Paint.Join.ROUND
        })
        // mundur, jeda, maju
        val t = u * 0.042f
        for (side in intArrayOf(-1, 1)) {
            val x = mid + side * u * 0.21f
            shape(x - side * t * 1.2f, y - t, x - side * t * 1.2f, y + t, x, y)
            shape(x, y - t, x, y + t, x + side * t * 1.2f, y)
        }
        for (side in intArrayOf(-1, 1)) {
            val x = mid + side * u * 0.027f
            c.drawRoundRect(RectF(x - u * 0.016f, y - u * 0.055f, x + u * 0.016f, y + u * 0.055f), u * 0.008f, u * 0.008f, fill)
        }

        // volume
        val vy = top + u * 1.44f
        val k = u * 0.014f
        fun speaker(x: Float) = shape(x, vy - k, x + k, vy - k, x + k * 2.3f, vy - k * 2, x + k * 2.3f, vy + k * 2, x + k, vy + k, x, vy + k)
        speaker(left)
        speaker(right - u * 0.075f)
        val wave = Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = u * 0.006f
            strokeCap = Paint.Cap.ROUND
        }
        for (n in 1..2) {
            val rad = u * 0.017f * n
            val x = right - u * 0.045f
            c.drawArc(RectF(x - rad, vy - rad, x + rad, vy + rad), -45f, 90f, false, wave)
        }
        bar(left + u * 0.065f, right - u * 0.11f, vy, 0.55f)
    }

    // mark 0..1: naik dari bawah sambil berubah dari transparan ke solid.
    private fun watermark(c: Canvas, w: Float, h: Float, unit: Float, mark: Float) {
        if (mark <= 0f) return
        val s = unit * 0.05f
        c.saveLayerAlpha(0f, 0f, w, h, (mark * 255).toInt().coerceIn(0, 255))
        c.translate(0f, (1f - mark) * s * 2.5f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = s * 0.55f
            setShadowLayer(s * 0.15f, 0f, 0f, 0xA0000000.toInt())
        }
        val base = h - s * 1.05f
        c.drawText("generated from", s * 0.8f, base, p)
        val x = s * 0.8f + p.measureText("generated from") + s * 0.3f
        LyricCard.logo(c, x, h - s * 1.75f, s)
        p.textSize = s * 0.72f
        p.typeface = Typeface.DEFAULT_BOLD
        c.drawText("NETA", x + s * 1.25f, base, p)
        c.restore()
    }

    fun save(context: Context, image: Bitmap, png: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "neta-photo-${System.currentTimeMillis()}" + if (png) ".png" else ".jpg")
                put(MediaStore.Images.Media.MIME_TYPE, if (png) "image/png" else "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NETA")
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use {
                image.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it)
            }
        }.isSuccess
    }
}
