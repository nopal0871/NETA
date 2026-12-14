package com.neta.player.ui

import com.neta.player.ui.theme.brutal

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val trackCovers = LruCache<String, ImageBitmap>(120)

// Cover kecil untuk daftar dan mini player. Aman dipakai ulang antar lagu.
@Composable
fun TrackCover(url: String?, size: Dp, radius: Dp = 10.dp, px: Int = 200, modifier: Modifier = Modifier) {
    val key = url?.let { "$it@$px" }
    val image by produceState<ImageBitmap?>(key?.let { trackCovers.get(it) }, key) {
        value = key?.let { trackCovers.get(it) }
        if (url == null || key == null || value != null) return@produceState
        val sized = url.replace(Regex("w\\d+-h\\d+"), "w$px-h$px")
        value = withContext(Dispatchers.IO) {
            runCatching {
                com.neta.player.data.CoverDisk.open(sized).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }?.also { trackCovers.put(key, it) }
    }
    Box(
        modifier.size(size).brutal(RoundedCornerShape(radius)).clip(RoundedCornerShape(radius))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        image?.let { Image(it, null, Modifier.size(size), contentScale = ContentScale.Crop) }
    }
}
