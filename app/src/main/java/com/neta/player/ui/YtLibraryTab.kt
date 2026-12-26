package com.neta.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.neta.player.data.Track
import com.neta.player.data.YtAccount
import com.neta.player.data.YtAuth
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Tab Library untuk akun YouTube Music: Liked songs dan playlist akun.
@Composable
internal fun YtLibraryTab() {
    val ctx = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val loggedIn = YtAuth.loggedIn
    var open by remember { mutableStateOf<Pair<String, String>?>(null) }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var lists by remember { mutableStateOf<List<YtAccount.YtPlaylist>?>(null) }

    BackHandler(enabled = open != null) { open = null }

    LaunchedEffect(loggedIn) {
        lists = if (loggedIn) withContext(Dispatchers.IO) { runCatching { YtAccount.playlists() }.getOrNull() } else null
    }
    LaunchedEffect(open) {
        tracks = null
        val o = open ?: return@LaunchedEffect
        tracks = withContext(Dispatchers.IO) {
            runCatching { if (o.first == "LM") YtAccount.liked() else YtAccount.playlistTracks(o.first) }
                .getOrDefault(emptyList())
        }
    }

    if (!loggedIn) {
        Text("Sign in from Profile > YouTube Music", color = muted, modifier = Modifier.padding(vertical = 24.dp))
        return
    }
    val o = open
    if (o == null) {
        LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
            item {
                Column(Modifier.fillMaxWidth().clickable { open = "LM" to "Liked songs" }.padding(vertical = 12.dp)) {
                    Text("Liked songs", style = MaterialTheme.typography.titleMedium)
                    Text("Your likes on YouTube Music", style = MaterialTheme.typography.bodySmall, color = muted)
                }
            }
            if (lists == null) {
                item { Text("Loading playlists...", color = muted, modifier = Modifier.padding(vertical = 12.dp)) }
            }
            items(lists.orEmpty(), key = { it.id }) { p ->
                Column(Modifier.fillMaxWidth().clickable { open = p.id to p.title }.padding(vertical = 12.dp)) {
                    Text(p.title, style = MaterialTheme.typography.titleMedium)
                    if (p.info.isNotBlank()) {
                        Text(p.info, style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
            }
        }
    } else {
        val list = tracks
        Text(
            "< ${o.second}",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.clickable { open = null }.padding(vertical = 12.dp)
        )
        when {
            list == null -> Text("Loading...", color = muted)
            list.isEmpty() -> Text("Nothing here, or it could not be loaded. Try again later.", color = muted)
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                items(list, key = { it.videoId }) { track ->
                    TrackRow(track, onPlay = { NetaPlayer.playCycle(ctx, list, list.indexOf(track)) })
                }
            }
        }
    }
}
