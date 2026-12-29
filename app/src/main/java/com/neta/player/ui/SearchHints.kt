package com.neta.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neta.player.data.SearchHistory
import com.neta.player.data.Suggest
import com.neta.player.data.Track
import com.neta.player.data.searchSongs
import com.neta.player.playback.NetaPlayer
import androidx.compose.ui.platform.LocalFocusManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay

@Composable
internal fun SearchHints(query: String, onPick: (String) -> Unit) {
    val context = LocalContext.current
    SearchHistory.init(context)
    var suggestions by remember { mutableStateOf(emptyList<String>()) }

    LaunchedEffect(query) {
        if (query.isBlank()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        suggestions = Suggest.forQuery(query.trim())
    }

    // Saran lagu dengan cover; dipisah dari saran kata supaya saran kata tidak ikut menunggu.
    var songs by remember { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            songs = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        songs = withContext(Dispatchers.IO) {
            runCatching { searchSongs(query.trim(), false).take(4) }.getOrDefault(emptyList())
        }
    }
    val focus = LocalFocusManager.current

    val blank = query.isBlank()
    val list = if (blank) SearchHistory.items else suggestions
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
        if (blank && list.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Recent searches",
                        style = MaterialTheme.typography.titleSmall,
                        color = muted
                    )
                    TextButton(onClick = { SearchHistory.clear() }) { Text("Clear") }
                }
            }
        }
        if (!blank) {
            items(songs, key = { "song-" + it.videoId }) { track ->
                TrackRow(track, onPlay = {
                    focus.clearFocus()
                    NetaPlayer.select(context, track)
                })
            }
        }
        items(list) { text ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(text) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (blank) {
                    TextButton(onClick = { SearchHistory.remove(text) }) { Text("✕") }
                }
            }
        }
    }
}
