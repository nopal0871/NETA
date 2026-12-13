package com.neta.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neta.player.data.BestPartRepo
import com.neta.player.data.Track
import com.neta.player.data.UiPrefs
import com.neta.player.playback.NetaPlayer

private fun parseDuration(text: String): Long {
    val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
    if (parts.isEmpty()) return 0L
    return parts.fold(0L) { total, part -> total * 60 + part } * 1000
}

// Tombol "Best part" dan lencana kualitas audio di bawah judul Now Playing.
@Composable
fun BestPartRow(track: Track, positionMs: Long, durationMs: Long) {
    val wantPart = UiPrefs.showBestPart
    val wantQuality = UiPrefs.showQuality
    if (!wantPart && !wantQuality) return

    val start by produceState<Long?>(null, track.videoId, wantPart) {
        value = null
        if (wantPart) {
            val total = durationMs.takeIf { it > 0 } ?: parseDuration(track.duration)
            value = BestPartRepo.startFor(track.videoId, total)
        }
    }
    var heard by remember(track.videoId) { mutableStateOf(false) }
    val at = start
    // Hanya playhead yang berada di dalam best part yang dihitung sudah mendengarnya.
    val inside = at != null && positionMs in (at - 400)..(at + 20_000)
    LaunchedEffect(inside) { if (inside) heard = true }
    val show = wantPart && at != null && positionMs < at - 400 && !heard
    val info = if (wantQuality) NetaPlayer.audioInfo(track.videoId) else null

    Row(
        Modifier.fillMaxWidth().padding(top = if (show || info != null) 8.dp else 0.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        AnimatedVisibility(
            visible = show,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Row(
                Modifier.clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable {
                        val target = at ?: return@clickable
                        heard = true
                        NetaPlayer.seekTo(target)
                    }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("\u266A", color = Color.White, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(6.dp))
                Text(
                    "Best part", color = Color.White, maxLines = 1,
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold
                )
            }
        }
        if (show && info != null) Spacer(Modifier.width(12.dp))
        if (info != null) {
            Text(
                info, maxLines = 1,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.55f)
            )
        }
    }
}
