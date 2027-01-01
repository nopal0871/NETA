package com.neta.player.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Foto sampul buku pilihan pengguna, disalin kecil ke penyimpanan aplikasi.
object BookCovers {
    val images = mutableStateMapOf<String, ImageBitmap?>()

    private fun file(context: Context, key: String) = File(context.filesDir, "covers/$key.jpg")

    suspend fun load(context: Context, key: String) {
        if (key in images) return
        images[key] = withContext(Dispatchers.IO) {
            runCatching { BitmapFactory.decodeFile(file(context, key).path)?.asImageBitmap() }.getOrNull()
        }
    }

    suspend fun save(context: Context, key: String, uri: Uri): Boolean {
        val saved = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val raw = resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }!!
                val turn = resolver.openInputStream(uri)!!.use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                        3 -> 180f
                        6 -> 90f
                        8 -> 270f
                        else -> 0f
                    }
                }
                val scale = (1100f / maxOf(raw.width, raw.height)).coerceAtMost(1f)
                val matrix = Matrix().apply { postScale(scale, scale); postRotate(turn) }
                val small = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                val target = file(context, key)
                target.parentFile?.mkdirs()
                target.outputStream().use { small.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                small.asImageBitmap()
            }.getOrNull()
        } ?: return false
        images[key] = saved
        return true
    }

    fun remove(context: Context, key: String) {
        file(context, key).delete()
        images[key] = null
    }
}
