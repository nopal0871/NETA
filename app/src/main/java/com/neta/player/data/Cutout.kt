package com.neta.player.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions

// Potong orang dari foto, sepenuhnya di HP. Panggil di luar main thread.
object Cutout {
    fun mask(src: Bitmap): Bitmap? {
        val input = if (src.config == Bitmap.Config.ARGB_8888) src else src.copy(Bitmap.Config.ARGB_8888, false)
        val segmenter = Segmentation.getClient(
            SelfieSegmenterOptions.Builder().setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE).build()
        )
        return try {
            val result = Tasks.await(segmenter.process(InputImage.fromBitmap(input, 0)))
            val buffer = result.buffer
            buffer.rewind()
            val px = IntArray(result.width * result.height)
            var solid = 0
            for (i in px.indices) {
                val a = ((buffer.float - 0.35f) / 0.4f).coerceIn(0f, 1f)
                if (a > 0.5f) solid++
                px[i] = (a * 255).toInt() shl 24
            }
            if (solid < px.size / 200) null
            else Bitmap.createBitmap(px, result.width, result.height, Bitmap.Config.ARGB_8888)
        } finally {
            segmenter.close()
        }
    }

    fun apply(photo: Bitmap, mask: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(photo, 0f, 0f, null)
        val keep = Paint(Paint.FILTER_BITMAP_FLAG)
        keep.xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        c.drawBitmap(mask, null, Rect(0, 0, photo.width, photo.height), keep)
        return out
    }
}
