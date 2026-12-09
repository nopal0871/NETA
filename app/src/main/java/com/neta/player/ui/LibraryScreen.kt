package com.neta.player.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.neta.player.data.LibraryStore

@Composable
fun LibraryScreen() {
    var recent by rememberSaveable { mutableStateOf(false) }
    val tracks = if (recent) LibraryStore.history else LibraryStore.favorites

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text(
            "Library",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(vertical = 12.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !recent, onClick = { recent = false }, label = { Text("Favorites") })
            FilterChip(selected = recent, onClick = { recent = true }, label = { Text("Recent") })
        }
        if (tracks.isEmpty()) {
            Text(
                if (recent) "Songs you play will appear here" else "Tap the heart in Now Playing to save a song",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                items(tracks, key = { it.videoId }) { TrackRow(it) }
            }
        }
    }
}
