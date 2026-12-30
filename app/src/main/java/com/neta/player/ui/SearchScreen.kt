@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.neta.player.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neta.player.data.Track
import com.neta.player.data.searchSongs
import com.neta.player.playback.NetaPlayer
import androidx.compose.ui.platform.LocalContext
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object SearchState {
    var query by mutableStateOf("")
    var submitted by mutableStateOf("")
    var loaded by mutableStateOf("")
    var attempt by mutableIntStateOf(0)
    var videos by mutableStateOf(false)
    var results by mutableStateOf(emptyList<Track>())
    var message by mutableStateOf("Search for a song or artist")
}

private val artwork = LruCache<String, ImageBitmap>(60)

@Composable
fun SearchScreen() {
    val focus = LocalFocusManager.current
    val state = SearchState
    com.neta.player.data.SearchHistory.init(androidx.compose.ui.platform.LocalContext.current)

    LaunchedEffect(state.attempt, state.submitted) {
        val query = state.submitted
        if (query.isEmpty() || state.loaded == query) return@LaunchedEffect
        try {
            state.results = withContext(Dispatchers.IO) { searchSongs(query, state.videos) }
            state.message = if (state.results.isEmpty()) "No results" else ""
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.results = emptyList()
            state.message = "Search failed: ${e.message}"
        }
        state.loaded = query
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = { state.query = it },
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
            placeholder = { Text("Search songs") },
            singleLine = true,
            shape = if (com.neta.player.ui.theme.LocalBrutal.current) RoundedCornerShape(8.dp) else RoundedCornerShape(28.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focus.clearFocus()
                state.submitted = state.query.trim()
                state.loaded = ""
                state.attempt++
                com.neta.player.data.SearchHistory.add(state.query)
            })
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Songs" to false, "Videos" to true).forEach { (label, videos) ->
                FilterChip(
                    selected = state.videos == videos,
                    onClick = {
                        if (state.videos != videos) {
                            state.videos = videos
                            state.results = emptyList()
                            state.loaded = ""
                            state.attempt++
                        }
                    },
                    label = { Text(label) }
                )
            }
        }

        SongScanButtons()

        val loading = state.submitted.isNotEmpty() && state.loaded != state.submitted
        val showHints = state.query.isBlank() || state.query.trim() != state.submitted
        if (showHints) {
            if (state.query.isBlank() && com.neta.player.data.SearchHistory.items.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("Search for a song or artist", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                SearchHints(state.query) { picked ->
                    focus.clearFocus()
                    state.query = picked
                    state.submitted = picked.trim()
                    state.loaded = ""
                    state.attempt++
                    com.neta.player.data.SearchHistory.add(picked)
                }
            }
        } else if (loading || state.message.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                if (loading) CircularProgressIndicator()
                else Text(state.message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 210.dp)) {
                items(state.results, key = { it.videoId }) { TrackRow(it) }
            }
        }
    }
}

@Composable
internal fun TrackRow(track: Track, onPlay: (() -> Unit)? = null) {
    val image by produceState(track.thumbnailUrl?.let { artwork.get(it) }, track.thumbnailUrl) {
        val url = track.thumbnailUrl ?: return@produceState
        value = artwork.get(url) ?: withContext(Dispatchers.IO) {
            runCatching {
                com.neta.player.data.CoverDisk.open(url).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }?.also { artwork.put(url, it) }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val context = LocalContext.current

    Row(
        modifier = Modifier.fillMaxWidth().menuHighlight(track, 12.dp)
            .combinedClickable(
                onClick = { if (onPlay != null) onPlay() else NetaPlayer.select(context, track) },
                onLongClick = { TrackMenu.show(track) }
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = muted
            )
        }
        Text(track.duration, style = MaterialTheme.typography.bodySmall, color = muted)
        Text(
            "\u22EE", color = muted,
            modifier = Modifier.clickable { TrackMenu.show(track) }.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}
