package com.neta.player.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neta.player.data.LibraryStore
import com.neta.player.data.Track
import com.neta.player.data.radioFor
import com.neta.player.playback.NetaPlayer
import java.net.URL
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object HomeState {
    var seed by mutableStateOf<String?>(null)
    var forYou by mutableStateOf(emptyList<Track>())
}

private val covers = LruCache<String, ImageBitmap>(60)

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val recent = LibraryStore.history
    val favorites = LibraryStore.favorites
    val seed = recent.firstOrNull()?.videoId
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when (hour) {
        in 4..10 -> "Good morning"
        in 11..14 -> "Good afternoon"
        in 15..17 -> "Good evening"
        else -> "Good night"
    }

    LaunchedEffect(Unit) { Discover.load() }

    LaunchedEffect(seed) {
        if (seed == null || HomeState.seed == seed) return@LaunchedEffect
        val more = withContext(Dispatchers.IO) { runCatching { radioFor(seed) }.getOrDefault(emptyList()) }
        if (more.isNotEmpty()) {
            HomeState.seed = seed
            HomeState.forYou = more.filter { it.videoId != seed }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 210.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            Text(
                greeting,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
        item { HomeHero() }
        if (recent.isEmpty() && favorites.isEmpty()) {
            item {
                Text(
                    "Search for a song to get started",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
        if (recent.isNotEmpty()) {
            val list = recent.take(12)
            item { Shelf("Recently played", list) { NetaPlayer.select(context, list[it]) } }
        }
        val forYou = HomeState.forYou
        if (forYou.isNotEmpty()) {
            item { Shelf("Made for you", forYou) { NetaPlayer.playAll(context, forYou, it) } }
        }
        if (favorites.isNotEmpty()) {
            item { Shelf("Favorites", favorites) { NetaPlayer.playAll(context, favorites, it) } }
        }
        items(Discover.shelves, key = { it.first }) { (title, tracks) ->
            Shelf(title, tracks) { NetaPlayer.playAll(context, tracks, it) }
        }
    }
}

@Composable
private fun Shelf(title: String, tracks: List<Track>, onPlay: (Int) -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(start = 20.dp, bottom = 10.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(tracks) { index, track ->
                Column(Modifier.width(140.dp).clickable { onPlay(index) }) {
                    Cover(track.thumbnailUrl)
                    Text(
                        track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    Text(
                        track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun Cover(url: String?) {
    val image by produceState(url?.let { covers.get(it) }, url) {
        if (url == null || value != null) return@produceState
        val big = url.replace(Regex("w\\d+-h\\d+"), "w300-h300")
        value = withContext(Dispatchers.IO) {
            runCatching {
                URL(big).openStream().use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }?.also { covers.put(url, it) }
    }
    Box(
        Modifier.size(140.dp).clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
