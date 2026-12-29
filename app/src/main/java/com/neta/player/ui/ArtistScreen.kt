package com.neta.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.data.AlbumRef
import com.neta.player.data.ArtistPage
import com.neta.player.data.Artists
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ArtistScreen(artist: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var page by remember { mutableStateOf<ArtistPage?>(null) }
    var loading by remember { mutableStateOf(true) }
    var album by remember { mutableStateOf<AlbumRef?>(null) }
    var albumTracks by remember { mutableStateOf<List<Track>?>(null) }
    var starting by remember { mutableStateOf(false) }

    LaunchedEffect(artist) {
        loading = true
        page = withContext(Dispatchers.IO) { runCatching { Artists.load(artist) }.getOrNull() }
        loading = false
    }
    LaunchedEffect(album) {
        albumTracks = null
        val a = album ?: return@LaunchedEffect
        albumTracks = withContext(Dispatchers.IO) {
            runCatching { Artists.tracks(a.id, page?.name ?: artist, a.cover) }.getOrDefault(emptyList())
        }
    }

    Dialog(
        onDismissRequest = { if (album != null) album = null else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().padding(horizontal = 20.dp)
        ) {
            Text(
                "\u2190 Back",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { if (album != null) album = null else onClose() }.padding(vertical = 16.dp)
            )
            val p = page
            val a = album
            when {
                loading -> Text("Loading...", color = muted)
                p == null -> Text("Could not open this artist. Check your connection and try again.", color = muted)
                a != null -> {
                    val list = albumTracks
                    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                        item {
                            Text(a.title, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                            Text(a.info, color = muted, modifier = Modifier.padding(bottom = 12.dp))
                            if (list == null) Text("Loading...", color = muted)
                            else if (list.isEmpty()) Text("No songs found", color = muted)
                            else Button(onClick = { NetaPlayer.playAll(context, list, 0) }) { Text("Play all") }
                        }
                        itemsIndexed(list.orEmpty()) { i, t ->
                            SongRow(t) { NetaPlayer.playAll(context, list.orEmpty(), i) }
                        }
                    }
                }
                else -> LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TrackCover(p.cover, 96.dp, 48.dp)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                Text(p.name, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
                                if (p.songs.isNotEmpty()) {
                                    Button(onClick = {
                                        if (!starting) {
                                            starting = true
                                            scope.launch {
                                                val full = withContext(Dispatchers.IO) {
                                                    p.allSongsId?.let {
                                                        runCatching { Artists.tracks(it, p.name, p.cover) }.getOrNull()
                                                    }
                                                }
                                                NetaPlayer.playAll(context, full?.takeIf { it.isNotEmpty() } ?: p.songs, 0)
                                                starting = false
                                            }
                                        }
                                    }) { Text(if (starting) "Loading..." else "Play all") }
                                }
                            }
                        }
                    }
                    if (p.songs.isNotEmpty()) item { Header("Popular songs") }
                    itemsIndexed(p.songs) { i, t -> SongRow(t) { NetaPlayer.playAll(context, p.songs, i) } }
                    if (p.albums.isNotEmpty()) item { Header("Albums"); AlbumRow(p.albums) { album = it } }
                    if (p.singles.isNotEmpty()) item { Header("Singles"); AlbumRow(p.singles) { album = it } }
                }
            }
        }
    }
}

@Composable
private fun Header(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp)
    )
}

@Composable
private fun SongRow(track: Track, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackCover(track.thumbnailUrl, 52.dp, 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
            Text(
                track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(track.duration, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AlbumRow(albums: List<AlbumRef>, onOpen: (AlbumRef) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums) { a ->
            Column(Modifier.width(120.dp).clickable { onOpen(a) }) {
                TrackCover(a.cover, 120.dp, 14.dp)
                Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                Text(
                    a.info, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
