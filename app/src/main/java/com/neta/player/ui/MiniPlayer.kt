package com.neta.player.ui

import com.neta.player.ui.theme.brutal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.neta.player.R
import com.neta.player.playback.NetaPlayer

internal var developerOpen by mutableStateOf(false)

@Composable
fun MiniPlayer(backdrop: Backdrop, onOpen: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val track = NetaPlayer.current ?: return
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(28.dp)
    val blurDp = com.neta.player.data.UiPrefs.miniBlur
    val dim = if (com.neta.player.ui.theme.LocalBrutal.current) 1f else com.neta.player.data.UiPrefs.miniDim

    Row(
        modifier = modifier
            .fillMaxWidth()
            .brutal(shape)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    if (blurDp > 0f) {
                        vibrancy()
                        blur(blurDp.dp.toPx())
                    }
                    lens(16.dp.toPx(), 32.dp.toPx())
                },
                onDrawSurface = {
                    drawRect(colors.surface.copy(alpha = dim))
                }
            )
            .clip(shape)
            .clickable(onClick = onOpen)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackCover(track.thumbnailUrl, 44.dp, 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = NetaPlayer.shownError ?: track.artist,
                color = if (NetaPlayer.shownError != null) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (NetaPlayer.shownError != null) 4 else 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (!compact) {
            IconButton(onClick = { NetaPlayer.previous() }) {
                Icon(painterResource(R.drawable.ic_previous), "Previous", tint = colors.onSurface)
            }
        }
        if (NetaPlayer.loading) {
            CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = { NetaPlayer.play(context, track) }) {
                Icon(
                    painterResource(if (NetaPlayer.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (NetaPlayer.isPlaying) "Pause" else "Play",
                    tint = colors.onSurface
                )
            }
        }
        if (!compact) {
            IconButton(onClick = { NetaPlayer.next() }) {
                Icon(painterResource(R.drawable.ic_next), "Next", tint = colors.onSurface)
            }
        }
    }
}
