package com.neta.player.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.neta.player.R
import com.neta.player.data.LibraryStore
import com.neta.player.playback.NetaPlayer
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun time(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

@Composable
fun NowPlayingScreen(onClose: () -> Unit) {
    val track = NetaPlayer.current ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val backdrop = rememberLayerBackdrop()
    val shape = RoundedCornerShape(32.dp)

    BackHandler(onBack = onClose)

    val url = track.thumbnailUrl?.replace(Regex("w\\d+-h\\d+"), "w544-h544")
    val image by produceState<ImageBitmap?>(null, url) {
        value = null
        if (url != null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    URL(url).openStream().use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
                }.getOrNull()
            }
        }
    }

    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(track.videoId) {
        drag = null
        while (true) {
            position = NetaPlayer.position()
            duration = NetaPlayer.duration()
            delay(500)
        }
    }
    val ready = duration > 0 && !NetaPlayer.loading
    val progress = if (ready) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    Surface(Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box {
            Box(Modifier.fillMaxSize().layerBackdrop(backdrop).background(colors.background)) {
                image?.let {
                    Image(it, null, Modifier.fillMaxSize().blur(60.dp), contentScale = ContentScale.Crop)
                }
                Box(Modifier.fillMaxSize().background(colors.background.copy(alpha = 0.55f)))
            }

            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_down), "Close")
                    }
                    val favorite = LibraryStore.isFavorite(track.videoId)
                    IconButton(onClick = { LibraryStore.toggleFavorite(track) }) {
                        Icon(
                            painterResource(if (favorite) R.drawable.ic_heart else R.drawable.ic_heart_outline),
                            if (favorite) "Remove from favorites" else "Add to favorites"
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f).clip(shape).background(colors.surfaceVariant)
                ) {
                    image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Spacer(Modifier.weight(1f))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { shape },
                            effects = {
                                vibrancy()
                                blur(8.dp.toPx())
                                lens(16.dp.toPx(), 32.dp.toPx())
                            },
                            onDrawSurface = { drawRect(colors.surface.copy(alpha = 0.4f)) }
                        )
                        .padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        track.title, style = MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = NetaPlayer.error ?: track.artist,
                        color = if (NetaPlayer.error != null) colors.error else colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Slider(
                        value = drag ?: progress,
                        onValueChange = { drag = it },
                        onValueChangeFinished = {
                            drag?.let {
                                position = (it * duration).toLong()
                                NetaPlayer.seekTo(position)
                            }
                            drag = null
                        },
                        enabled = ready
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            time(drag?.let { (it * duration).toLong() } ?: if (ready) position else 0L),
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(time(if (ready) duration else 0L), style = MaterialTheme.typography.labelMedium)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { NetaPlayer.previous() }) {
                            Icon(painterResource(R.drawable.ic_previous), "Previous", Modifier.size(34.dp))
                        }
                        if (NetaPlayer.loading) {
                            CircularProgressIndicator(Modifier.padding(12.dp).size(48.dp))
                        } else {
                            FilledIconButton(
                                onClick = { NetaPlayer.play(context, track) },
                                modifier = Modifier.size(72.dp)
                            ) {
                                Icon(
                                    painterResource(if (NetaPlayer.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                                    if (NetaPlayer.isPlaying) "Pause" else "Play",
                                    Modifier.size(38.dp)
                                )
                            }
                        }
                        IconButton(onClick = { NetaPlayer.next() }) {
                            Icon(painterResource(R.drawable.ic_next), "Next", Modifier.size(34.dp))
                        }
                    }
                }
            }
        }
    }
}
