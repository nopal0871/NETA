package com.neta.player.ui

import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.neta.player.R
import com.neta.player.data.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DeveloperScreen(onBack: () -> Unit) {
    val uri = LocalUriHandler.current
    val backdrop = rememberLayerBackdrop()
    DisposableEffect(Unit) {
        developerOpen = true
        onDispose { developerOpen = false }
    }
    val context = LocalContext.current.applicationContext
    val config by produceState(initialValue = cachedConfig(context)) {
        withContext(Dispatchers.IO) { fetchConfig(context) }?.let { value = it }
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop)) {
            key(config.videoUrl, config.muted, config.loop) {
                HeroVideo(config, Modifier.fillMaxSize())
            }
        }

        Glass(backdrop, Modifier.align(Alignment.TopStart).padding(16.dp), onBack) {
            Text("‹  Back", Modifier.padding(horizontal = 18.dp, vertical = 12.dp))
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Glass(backdrop, Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Image(
                        painter = remoteImage(config.avatarUrl, R.drawable.dev_avatar),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(64.dp).clip(CircleShape)
                    )
                    Column {
                        Text(config.name, style = MaterialTheme.typography.headlineSmall)
                        if (config.role.isNotBlank()) Text(config.role)
                        if (config.bio.isNotBlank()) {
                            Text(
                                config.bio,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            config.links.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (label, url) ->
                        Glass(backdrop, Modifier.weight(1f), { runCatching { uri.openUri(url) } }) {
                            Text(label, Modifier.align(Alignment.Center).padding(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Glass(
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier

    Box(
        modifier
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    vibrancy()
                    blur(4.dp.toPx())
                    lens(16.dp.toPx(), 32.dp.toPx())
                },
                onDrawSurface = { drawRect(colors.surface.copy(alpha = 0.4f)) }
            )
            .clip(shape)
            .then(click)
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            content()
        }
    }
}

@Composable
private fun HeroVideo(config: DeveloperConfig, modifier: Modifier) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var ratio by remember { mutableFloatStateOf(1f) }
    var ready by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            config.videoUrl?.let { setMediaItem(MediaItem.fromUri(it)) }
            volume = if (config.muted) 0f else 1f
            repeatMode = if (config.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            prepare()
        }
    }

    DisposableEffect(player, owner) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onRenderedFirstFrame() {
                ready = true
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) player.play()
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        player.addListener(listener)
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }

    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        val wide = ratio > maxWidth / maxHeight
        AndroidView(
            factory = { TextureView(it).also { view -> player.setVideoTextureView(view) } },
            modifier = Modifier.requiredSize(
                width = if (wide) maxHeight * ratio else maxWidth,
                height = if (wide) maxHeight else maxWidth / ratio
            )
        )
        if (!ready) {
            Image(
                painter = remoteImage(config.posterUrl, R.drawable.dev_hero),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        }
    }
}

@Composable
private fun remoteImage(url: String?, fallback: Int): Painter {
    val context = LocalContext.current.applicationContext
    val image by produceState<ImageBitmap?>(null, url) {
        value = null
        if (url != null) {
            withContext(Dispatchers.IO) { cachedImage(context, url) }?.let { value = it.asImageBitmap() }
            withContext(Dispatchers.IO) { fetchImage(context, url) }?.let { value = it.asImageBitmap() }
        }
    }
    return image?.let { BitmapPainter(it) } ?: painterResource(fallback)
}
