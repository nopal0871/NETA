package com.neta.player.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.neta.player.data.LyricsOffset
import com.neta.player.data.Track
import com.neta.player.data.UiPrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LyricReelSheet(track: Track, lyrics: Lyrics, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember(lyrics) { lyrics.lines.filter { it.text.isNotBlank() && it.timeMs >= 0 } }
    var seconds by remember { mutableIntStateOf(20) }
    var first by remember { mutableIntStateOf(LyricReel.chorus(lines, 20_000L)) }
    var scene by remember { mutableStateOf<LyricReel.Scene?>(null) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
    var note by remember { mutableStateOf("The chorus is picked for you. Tap another line to start there.") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(track.videoId) {
        scene = withContext(Dispatchers.IO) {
            val art = LyricCard.cover(track.thumbnailUrl)
            LyricReel.Scene(track, art, lines, UiPrefs.lyricsStyle, UiPrefs.lyricsAlign)
        }
    }
    LaunchedEffect(scene, first) {
        val s = scene ?: return@LaunchedEffect
        val at = lines.getOrNull(first)?.timeMs ?: return@LaunchedEffect
        picture = withContext(Dispatchers.Default) { s.preview(at + 1200) }
    }
    val start = (lines.getOrNull(first)?.timeMs ?: 0L)
    val end = start + seconds * 1000L

    fun make(save: Boolean) {
        val s = scene ?: return
        if (busy) return
        busy = true
        val offset = LyricsOffset.of(track.videoId).toLong()
        scope.launch {
            try {
                val file = withContext(Dispatchers.Default) {
                    LyricReel.video(context, s, (start + offset - 300).coerceAtLeast(0), end + offset, offset) { note = it }
                }
                note = if (!save) {
                    LyricReel.share(context, file)
                    "Ready"
                } else if (LyricReel.save(context, file)) "Saved to Movies/NETA"
                else "Could not save, use Share"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note = "Failed: ${e.message}"
            }
            busy = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            picture?.let {
                Image(
                    it.asImageBitmap(), null,
                    Modifier.height(320.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(12.dp))
                )
            }
            Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(15, 20, 30).forEach {
                    FilterChip(selected = seconds == it, onClick = { seconds = it }, label = { Text("${it}s") })
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = rememberLazyListState((first - 1).coerceAtLeast(0))) {
                itemsIndexed(lines) { i, line ->
                    val inside = line.timeMs >= start && line.timeMs < end
                    Text(
                        line.text,
                        color = if (inside) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) { first = i }.padding(vertical = 10.dp)
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("Close") }
                TextButton(enabled = !busy && scene != null, onClick = { make(true) }) { Text("Save video") }
                Button(enabled = !busy && scene != null, onClick = { make(false) }) { Text("Share video") }
            }
        }
    }
}
