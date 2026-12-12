package com.neta.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.Color
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Warna paling pekat (jenuh dan terang) dari cover; null bila gagal dimuat.
internal suspend fun coverTint(url: String): Color? = withContext(Dispatchers.IO) {
    runCatching {
        val small = url.replace(Regex("w\\d+-h\\d+"), "w120-h120")
        val bitmap = com.neta.player.data.CoverDisk.open(small).use { BitmapFactory.decodeStream(it) }
            ?: return@runCatching null
        val tiny = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        val hsv = FloatArray(3)
        var best = 0f
        var pick = tiny.getPixel(8, 8)
        for (y in 0 until 16) {
            for (x in 0 until 16) {
                val pixel = tiny.getPixel(x, y)
                android.graphics.Color.colorToHSV(pixel, hsv)
                val score = hsv[1] * hsv[2]
                if (score > best) {
                    best = score
                    pick = pixel
                }
            }
        }
        Color(pick)
    }.getOrNull()
}
