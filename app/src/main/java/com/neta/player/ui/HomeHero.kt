package com.neta.player.ui

import com.neta.player.ui.theme.brutal

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.neta.player.data.HeroStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun HomeHero() {
    val context = LocalContext.current
    HeroStore.init(context)
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val error = withContext(Dispatchers.IO) { HeroStore.save(context, uri) }
            if (error != null) Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            else if (HeroStore.needsEdit()) editing = true
        }
    }
    val pick = {
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }

    val path = HeroStore.path
    Box(
        Modifier
            .padding(horizontal = 20.dp)
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .brutal(RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(
                onClick = { if (path == null) pick() },
                onLongClick = { if (path != null) menu = true }
            )
    ) {
        if (path == null) {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Add a photo or video", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    "Videos loop 10 seconds, muted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (HeroStore.isVideo) {
            HeroVideoView(path, HeroStore.durationMs, HeroStore.startMs, HeroStore.zoom, HeroStore.cx, HeroStore.cy)
        } else {
            HeroPhotoView(path, HeroStore.zoom, HeroStore.cx, HeroStore.cy)
        }

        if (editing && HeroStore.path != null) HeroEditor { editing = false }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Adjust") }, onClick = {
                menu = false
                editing = true
            })
            DropdownMenuItem(text = { Text("Change") }, onClick = {
                menu = false
                pick()
            })
            DropdownMenuItem(text = { Text("Remove") }, onClick = {
                menu = false
                HeroStore.clear()
            })
        }
    }
}

@Composable
private fun HeroPhoto(path: String) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { decode(path) }.getOrNull() }
    }
    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

private fun decode(path: String): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 1280) sample *= 2
    val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val rotation = when (
        android.media.ExifInterface(path).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
    ) {
        6 -> 90f
        3 -> 180f
        8 -> 270f
        else -> 0f
    }
    if (rotation == 0f) return bitmap.asImageBitmap()
    val matrix = Matrix().apply { postRotate(rotation) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).asImageBitmap()
}

@Composable
private fun HeroVideo(path: String, durationMs: Long) {
    val context = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(context).build().apply {
            val item = MediaItem.Builder().setUri(Uri.fromFile(File(path)))
            if (durationMs > 10_000) {
                item.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder().setEndPositionMs(10_000).build()
                )
            }
            setMediaItem(item.build())
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            playWhenReady = true
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(player, owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> player.play()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.release()
        }
    }
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            TextureView(ctx).also { view ->
                var size = VideoSize.UNKNOWN
                view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> cover(view, size) }
                player.addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        size = videoSize
                        cover(view, videoSize)
                    }
                })
                player.setVideoTextureView(view)
            }
        }
    )
}

// TextureView meregangkan video; matriks ini membuatnya memenuhi kotak (center-crop).
private fun cover(view: TextureView, size: VideoSize) {
    val videoWidth = size.width * size.pixelWidthHeightRatio
    val videoHeight = size.height.toFloat()
    if (videoWidth <= 0f || videoHeight <= 0f || view.width == 0 || view.height == 0) return
    val w = view.width.toFloat()
    val h = view.height.toFloat()
    val scale = maxOf(w / videoWidth, h / videoHeight)
    val matrix = Matrix()
    matrix.setScale(videoWidth * scale / w, videoHeight * scale / h, w / 2f, h / 2f)
    view.setTransform(matrix)
}
