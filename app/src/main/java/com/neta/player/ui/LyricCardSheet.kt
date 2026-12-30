package com.neta.player.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.data.LyricCard
import com.neta.player.data.Lyrics
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun LyricCardSheet(track: Track, lyrics: Lyrics, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lines = remember(lyrics) { lyrics.lines.filter { it.text.isNotBlank() } }
    val start = remember(lyrics) {
        if (!lyrics.synced) 0
        else lines.indexOfLast { it.timeMs <= NetaPlayer.position() }.coerceAtLeast(0)
    }
    var picked by remember { mutableStateOf(setOf(start)) }
    var art by remember { mutableStateOf<Bitmap?>(null) }
    var card by remember { mutableStateOf<Bitmap?>(null) }
    var note by remember { mutableStateOf("Tap lines one by one (up to 5). Tap again to remove.") }
    var reel by remember { mutableStateOf(false) }
    if (reel) LyricReelSheet(track, lyrics) { reel = false }

    LaunchedEffect(track.videoId) { art = withContext(Dispatchers.IO) { LyricCard.cover(track.thumbnailUrl) } }
    LaunchedEffect(picked, art) {
        val chosen = picked.sorted().mapNotNull { lines.getOrNull(it)?.text }
        card = if (chosen.isEmpty()) null
        else withContext(Dispatchers.Default) { LyricCard.render(track, art, chosen) }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            card?.let {
                Image(
                    it.asImageBitmap(), null,
                    Modifier.height(320.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp))
                )
            }
            Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = androidx.compose.foundation.lazy.rememberLazyListState(start)
            ) {
                itemsIndexed(lines) { i, line ->
                    val on = i in picked
                    Text(
                        (if (on) "\u2713  " else "     ") + line.text,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.fillMaxWidth().clickable {
                            if (on) picked = picked - i
                            else if (picked.size < 5) picked = picked + i
                            else note = "Up to 5 lines. Tap a checked line to remove it."
                        }.padding(vertical = 10.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("Close") }
                TextButton(onClick = {
                    card?.let { note = if (LyricCard.save(context, it)) "Saved to Pictures/NETA" else "Could not save, use Share" }
                }) { Text("Save") }
                if (lyrics.synced) TextButton(onClick = { reel = true }) { Text("Video") }
                Button(onClick = { card?.let { runCatching { LyricCard.share(context, it) }.onFailure { note = "Share failed" } } }) {
                    Text("Share")
                }
            }
        }
    }
}
