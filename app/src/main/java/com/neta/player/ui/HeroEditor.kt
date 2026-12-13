package com.neta.player.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.neta.player.data.HeroStore
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CLIP_MS = 10_000L

// Letak gambar sumber di dalam bingkai: memenuhi bingkai (cover), diperbesar zoom,
// dengan titik (cx, cy) dari gambar (0..1) diusahakan di tengah bingkai.
internal class HeroFrame(val left: Float, val top: Float, val width: Float, val height: Float)

internal fun heroFrame(w: Float, h: Float, srcW: Float, srcH: Float, zoom: Float, cx: Float, cy: Float): HeroFrame {
    val scale = maxOf(w / srcW, h / srcH) * zoom
    val sw = srcW * scale
    val sh = srcH * scale
    val left = (w / 2f - cx * sw).coerceIn(w - sw, 0f)
    val top = (h / 2f - cy * sh).coerceIn(h - sh, 0f)
    return HeroFrame(left, top, sw, sh)
}

private fun clockText(ms: Long): String = "%d:%02d".format(ms / 60000, (ms / 1000) % 60)

@Composable
internal fun HeroEditor(onClose: () -> Unit) {
    val path = HeroStore.path ?: return
    val isVideo = HeroStore.isVideo
    val durationMs = HeroStore.durationMs
    var zoom by remember { mutableFloatStateOf(HeroStore.zoom) }
    var cx by remember { mutableFloatStateOf(HeroStore.cx) }
    var cy by remember { mutableFloatStateOf(HeroStore.cy) }
    var start by remember { mutableLongStateOf(HeroStore.startMs) }
    var slider by remember { mutableFloatStateOf(HeroStore.startMs.toFloat()) }
    val maxStart = (durationMs - CLIP_MS).coerceAtLeast(0L)
    val srcAspect = if (HeroStore.srcWidth > 0 && HeroStore.srcHeight > 0) {
        HeroStore.srcWidth.toFloat() / HeroStore.srcHeight
    } else 16f / 9f
    val hint = buildList {
        if (!HeroStore.ratioOk) add("This is not 16:9. Drag and pinch to choose what shows.")
        if (HeroStore.tooLong) add("Longer than 10 s. Choose the part that loops.")
        if (isEmpty()) add("Drag and pinch to frame it.")
    }.joinToString(" ")

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.statusBarsPadding().navigationBarsPadding().padding(20.dp)) {
                Text("Adjust", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .pointerInput(srcAspect) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                val frameAspect = 16f / 9f
                                val newZoom = (zoom * zoomChange).coerceIn(1f, 5f)
                                val sw = size.width * maxOf(1f, srcAspect / frameAspect) * newZoom
                                val sh = size.height * maxOf(1f, frameAspect / srcAspect) * newZoom
                                zoom = newZoom
                                cx = (cx - pan.x / sw).coerceIn(0f, 1f)
                                cy = (cy - pan.y / sh).coerceIn(0f, 1f)
                            }
                        }
                ) {
                    if (isVideo) HeroVideoView(path, durationMs, start, zoom, cx, cy)
                    else HeroPhotoView(path, zoom, cx, cy)
                }
                if (isVideo && maxStart > 0) {
                    Spacer(Modifier.height(16.dp))
                    Text(
                        "Loop part: ${clockText(start)} - ${clockText(start + CLIP_MS)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = slider,
                        onValueChange = { slider = it },
                        onValueChangeFinished = { start = slider.toLong() },
                        valueRange = 0f..maxStart.toFloat()
                    )
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onClose) { Text("Cancel") }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = {
                        HeroStore.applyEdit(start, zoom, cx, cy)
                        onClose()
                    }) { Text("Done") }
                }
            }
        }
    }
}

@Composable
internal fun HeroPhotoView(path: String, zoom: Float, cx: Float, cy: Float) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) { runCatching { decodeHero(path) }.getOrNull() }
    }
    val img = image ?: return
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        val f = heroFrame(size.width, size.height, img.width.toFloat(), img.height.toFloat(), zoom, cx, cy)
        drawImage(
            img,
            dstOffset = IntOffset(f.left.roundToInt(), f.top.roundToInt()),
            dstSize = IntSize(f.width.roundToInt(), f.height.roundToInt())
        )
    }
}

private fun decodeHero(path: String): ImageBitmap? {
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

private class VideoHolder {
    var size: VideoSize = VideoSize.UNKNOWN
}

private fun lifecycleOf(context: Context): Lifecycle? {
    var c: Context = context
    while (c is ContextWrapper) {
        if (c is LifecycleOwner) return c.lifecycle
        c = c.baseContext
    }
    return null
}

@Composable
internal fun HeroVideoView(path: String, durationMs: Long, startMs: Long, zoom: Float, cx: Float, cy: Float) {
    val context = LocalContext.current
    val player = remember(path, startMs) {
        ExoPlayer.Builder(context).build().apply {
            val item = MediaItem.Builder().setUri(Uri.fromFile(File(path)))
            if (durationMs > CLIP_MS) {
                item.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(startMs + CLIP_MS)
                        .build()
                )
            }
            setMediaItem(item.build())
            repeatMode = Player.REPEAT_MODE_ONE
            volume = 0f
            prepare()
            playWhenReady = true
        }
    }
    val lifecycle = remember(context) { lifecycleOf(context) }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> player.pause()
                Lifecycle.Event.ON_RESUME -> player.play()
                else -> {}
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            player.release()
        }
    }
    val holder = remember(player) { VideoHolder() }
    val look by rememberUpdatedState(Triple(zoom, cx, cy))
    key(player) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                TextureView(ctx).also { view ->
                    view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                        heroCover(view, holder.size, look.first, look.second, look.third)
                    }
                    player.addListener(object : Player.Listener {
                        override fun onVideoSizeChanged(videoSize: VideoSize) {
                            holder.size = videoSize
                            heroCover(view, videoSize, look.first, look.second, look.third)
                        }
                    })
                    player.setVideoTextureView(view)
                }
            },
            update = { view -> heroCover(view, holder.size, zoom, cx, cy) }
        )
    }
}

// TextureView meregangkan video ke seluruh kotak; matriks ini menaruhnya sesuai crop.
private fun heroCover(view: TextureView, size: VideoSize, zoom: Float, cx: Float, cy: Float) {
    val vw = size.width * size.pixelWidthHeightRatio
    val vh = size.height.toFloat()
    if (vw <= 0f || vh <= 0f || view.width == 0 || view.height == 0) return
    val w = view.width.toFloat()
    val h = view.height.toFloat()
    val f = heroFrame(w, h, vw, vh, zoom, cx, cy)
    val matrix = Matrix()
    matrix.setScale(f.width / w, f.height / h)
    matrix.postTranslate(f.left, f.top)
    view.setTransform(matrix)
}
