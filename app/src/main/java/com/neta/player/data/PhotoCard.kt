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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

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

    // x, y = titik tengah kartu (0..1). tilt dipakai untuk ayunan pada versi video.
    fun draw(
        c: Canvas, w: Float, h: Float, photo: Bitmap, soft: Bitmap, art: Bitmap?,
        title: String?, artist: String, x: Float, y: Float, scale: Float, tilt: Float = 0f, mark: Float = 1f
    ) {
        val smooth = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val full = RectF(0f, 0f, w, h)
        c.drawBitmap(photo, null, full, smooth)
        val unit = min(w, h)
        if (title != null) {
            val cw = unit * 0.78f * scale
            val ch = cw * 0.29f
            val box = RectF(x * w - cw / 2, y * h - ch / 2, x * w + cw / 2, y * h + ch / 2)
            val r = ch * 0.28f
            val shape = Path().apply { addRoundRect(box, r, r, Path.Direction.CW) }
            c.save()
            c.rotate(tilt, box.centerX(), box.centerY())

            val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
            shadow.color = 0x40000000
            shadow.setShadowLayer(ch * 0.2f, 0f, ch * 0.08f, 0x80000000.toInt())
            c.drawRoundRect(box, r, r, shadow)

            c.save()
            c.clipPath(shape)
            c.drawBitmap(soft, null, full, smooth)
            c.drawColor(0x30000000)
            val sheen = Paint()
            sheen.shader = LinearGradient(0f, box.top, 0f, box.bottom, 0x40FFFFFF, 0x0AFFFFFF, Shader.TileMode.CLAMP)
            c.drawRect(box, sheen)
            c.restore()

            val rim = Paint(Paint.ANTI_ALIAS_FLAG)
            rim.style = Paint.Style.STROKE
            rim.strokeWidth = ch * 0.015f
            rim.shader = LinearGradient(
                box.left, box.top, box.right, box.bottom,
                intArrayOf(0xE0FFFFFF.toInt(), 0x30FFFFFF, 0x90FFFFFF.toInt()), null, Shader.TileMode.CLAMP
            )
            c.drawRoundRect(box, r, r, rim)

            val pad = ch * 0.13f
            val cover = RectF(box.left + pad, box.top + pad, box.left + ch - pad, box.bottom - pad)
            c.save()
            c.clipPath(Path().apply { addRoundRect(cover, r * 0.7f, r * 0.7f, Path.Direction.CW) })
            if (art != null) {
                val side = min(art.width, art.height)
                val sx = (art.width - side) / 2
                val sy = (art.height - side) / 2
                c.drawBitmap(art, Rect(sx, sy, sx + side, sy + side), cover, smooth)
            } else c.drawColor(0x33FFFFFF)
            c.restore()

            val tx = cover.right + pad * 1.4f
            val room = box.right - pad * 1.4f - tx
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = ch * 0.23f
                typeface = Typeface.DEFAULT_BOLD
                setShadowLayer(ch * 0.04f, 0f, 0f, 0x80000000.toInt())
            }
            c.drawText(TextUtils.ellipsize(title, tp, room, TextUtils.TruncateAt.END).toString(), tx, box.centerY() - ch * 0.04f, tp)
            tp.textSize = ch * 0.18f
            tp.typeface = Typeface.DEFAULT
            tp.color = 0xD0FFFFFF.toInt()
            c.drawText(TextUtils.ellipsize(artist, tp, room, TextUtils.TruncateAt.END).toString(), tx, box.centerY() + ch * 0.24f, tp)
            c.restore()
        }
        watermark(c, w, h, unit, mark)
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
