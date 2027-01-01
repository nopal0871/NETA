@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.neta.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neta.player.data.LibraryStore
import com.neta.player.data.Playlist
import com.neta.player.playback.NetaPlayer

@Composable
fun LibraryScreen() {
    var tab by rememberSaveable { mutableStateOf(0) }
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val open = LibraryStore.playlists.firstOrNull { it.id == openId }

    BackHandler(enabled = open != null) { openId = null }

    if (open != null) {
        PlaylistDetail(open) { openId = null }
        return
    }

    // tampilan rak adalah bawaan; pilihan "List" diingat
    val prefs = LocalContext.current.getSharedPreferences("shelf", android.content.Context.MODE_PRIVATE)
    var shelf by remember { mutableStateOf(prefs.getBoolean("shelf", true)) }
    fun show(asShelf: Boolean) {
        shelf = asShelf
        prefs.edit().putBoolean("shelf", asShelf).apply()
    }
    if (shelf) {
        BookshelfScreen(onManage = { openId = it }, onList = { show(false) })
        return
    }

    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Library",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f).padding(vertical = 12.dp)
            )
            TextButton(onClick = { show(true) }) { Text("Shelf") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("Favorites", "Recent", "Playlists", "Downloads") +
                (if (com.neta.player.data.YtAuth.loggedIn) listOf("YouTube Music") else emptyList())).forEachIndexed { index, label ->
                FilterChip(selected = tab == index, onClick = { tab = index }, label = { Text(label) })
            }
        }
        when (tab) {
            2 -> {
                TextButton(onClick = { creating = true }) { Text("+ New playlist") }
                if (LibraryStore.playlists.isEmpty()) {
                    Text("No playlists yet", color = muted, modifier = Modifier.padding(vertical = 12.dp))
                }
                LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                    items(LibraryStore.playlists, key = { it.id }) { playlist ->
                        Column(
                            Modifier.fillMaxWidth().clickable { openId = playlist.id }.padding(vertical = 12.dp)
                        ) {
                            Text(playlist.name, style = MaterialTheme.typography.titleMedium)
                            Text("${playlist.tracks.size} songs", style = MaterialTheme.typography.bodySmall, color = muted)
                        }
                    }
                }
            }
            4 -> YtLibraryTab()
            else -> {
                val tracks = when (tab) {
                    1 -> LibraryStore.history
                    3 -> com.neta.player.data.Downloads.tracks
                    else -> LibraryStore.favorites
                }
                if (tracks.isEmpty() && !(tab == 3 && com.neta.player.data.Downloads.pending.isNotEmpty())) {
                    Text(
                        when (tab) {
                            1 -> "Songs you play will appear here"
                            3 -> "Long-press a song and choose Save to downloads"
                            else -> "Tap the star in Now Playing to save a song"
                        },
                        color = muted,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                        if (tab == 3) {
                            items(com.neta.player.data.Downloads.pending, key = { "p" + it.videoId }) {
                                DownloadingRow(it)
                            }
                        }
                        items(tracks, key = { it.videoId }) { track ->
                            if (tab == 3) {
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                TrackRow(track, onPlay = {
                                    NetaPlayer.playCycle(ctx, tracks, tracks.indexOf(track))
                                })
                            } else {
                                TrackRow(track)
                            }
                        }
                    }
                }
            }
        }
    }

    if (creating) {
        NewPlaylistDialog(
            onCreate = { name ->
                LibraryStore.createPlaylist(name)
                creating = false
            },
            onDismiss = { creating = false }
        )
    }
}

@Composable
private fun PlaylistDetail(playlist: Playlist, onBack: () -> Unit) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete playlist?") },
            text = { Text("If sync is on, it is also deleted from your YouTube Music account.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    LibraryStore.deletePlaylist(playlist.id)
                    onBack()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
    var renaming by remember { mutableStateOf(false) }
    if (renaming) RenamePlaylistDialog(playlist.id, playlist.name) { renaming = false }
    var receipt by remember { mutableStateOf(false) }
    if (receipt) ReceiptDialog(playlist.name, playlist.tracks) { receipt = false }
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("‹  Back") }
            TextButton(onClick = {
                confirmDelete = true
            }) { Text("Delete playlist") }
        }
        Text(
            "${playlist.name} \u270E",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.clickable { renaming = true }
        )
        Text("${playlist.tracks.size} songs", color = muted, modifier = Modifier.padding(bottom = 8.dp))
        Button(
            onClick = { NetaPlayer.playAll(context, playlist.tracks) },
            enabled = playlist.tracks.isNotEmpty()
        ) { Text("Play all") }
        TextButton(onClick = { receipt = true }, enabled = playlist.tracks.isNotEmpty()) { Text("Receipt poster") }
        if (playlist.tracks.isEmpty()) {
            Text(
                "Use ··· in Now Playing → Add to playlist",
                color = muted, modifier = Modifier.padding(vertical = 16.dp)
            )
        }
        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 210.dp)) {
            itemsIndexed(playlist.tracks, key = { _, t -> t.videoId }) { index, track ->
                Row(
                    Modifier.fillMaxWidth()
                        .menuHighlight(track, 12.dp)
                        .combinedClickable(
                            onClick = { NetaPlayer.playAll(context, playlist.tracks, index) },
                            onLongClick = { TrackMenu.show(track) }
                        )
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = muted
                        )
                    }
                    TextButton(onClick = { LibraryStore.removeFromPlaylist(playlist.id, track.videoId) }) {
                        Text("✕")
                    }
                }
            }
        }
    }
}


@Composable
private fun DownloadingRow(track: com.neta.player.data.Track) {
    val dl = com.neta.player.data.Downloads
    val context = LocalContext.current
    val progress = dl.progress[track.videoId] ?: 0f
    val paused = dl.paused[track.videoId] == true
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val percent = (progress * 100).toInt()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TrackCover(track.thumbnailUrl, 52.dp, 10.dp)
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (paused) "Paused  $percent%" else "Downloading  $percent%",
                style = MaterialTheme.typography.bodySmall, color = muted
            )
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
            )
        }
        TextButton(
            onClick = { if (paused) dl.start(context, track) else dl.pause(track.videoId) },
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) { Text(if (paused) "Resume" else "Pause") }
        TextButton(
            onClick = { dl.cancel(track.videoId) },
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) { Text("Cancel") }
    }
}
