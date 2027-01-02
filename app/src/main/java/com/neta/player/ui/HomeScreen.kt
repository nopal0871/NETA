@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.neta.player.ui

import com.neta.player.ui.theme.brutal

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.neta.player.data.LibraryStore
import com.neta.player.data.Track
import com.neta.player.data.radioFor
import com.neta.player.playback.NetaPlayer
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object HomeState {
    var seed by mutableStateOf<String?>(null)
    var forYou by mutableStateOf(emptyList<Track>())
}

private val covers = LruCache<String, ImageBitmap>(80)

private val homeRadioCache = java.util.concurrent.ConcurrentHashMap<String, List<Track>>()

// Benih rak "Made for you": lagu terbaru dulu, lalu beberapa artis berbeda dari riwayat,
// ditambah satu favorit (berganti tiap hari) agar selera lama tetap ikut.
private fun homeSeeds(recent: List<Track>, favorites: List<Track>): List<String> {
    val out = ArrayList<Track>()
    for (t in recent) {
        if (out.size >= 4) break
        if (out.none { it.videoId == t.videoId || it.artist == t.artist }) out.add(t)
    }
    val fav = favorites.filter { f -> out.none { it.videoId == f.videoId || it.artist == f.artist } }
    if (fav.isNotEmpty()) {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        out.add(fav[day % fav.size])
    }
    return out.map { it.videoId }
}

// Selang-seling hasil radio tiap benih. Benih terbaru dapat 2 slot per putaran, yang lain 1 slot.
private fun mixHome(seedIds: List<String>, lists: List<List<Track>>): List<Track> {
    val skip = seedIds.toHashSet()
    val queues = lists.map { l ->
        l.filter { it.videoId !in skip && !com.neta.player.data.Dislikes.has(it.videoId) }.toMutableList()
    }
    val order = ArrayList<Int>()
    for (i in queues.indices) {
        if (i == 0) { order.add(0); order.add(0) } else order.add(i)
    }
    val out = ArrayList<Track>()
    val seen = HashSet<String>()
    var guard = 0
    while (out.size < 30 && queues.any { it.isNotEmpty() } && guard++ < 400) {
        for (i in order) {
            val q = queues[i]
            while (q.isNotEmpty()) {
                val t = q.removeAt(0)
                if (seen.add(t.videoId)) { out.add(t); break }
            }
            if (out.size >= 30) break
        }
    }
    return out
}

@Composable
fun HomeScreen() {
    val context = LocalContext.current
    val recent = LibraryStore.history
    val favorites = LibraryStore.favorites
    val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when (hour) {
        in 4..10 -> "Good morning"
        in 11..14 -> "Good afternoon"
        in 15..17 -> "Good evening"
        else -> "Good night"
    }

    LaunchedEffect(com.neta.player.data.YtAuth.loggedIn) { Discover.load() }

    // "Made for you": campuran beberapa benih (lagu terbaru + selera sebelumnya), bukan hanya lagu terakhir.
    val seedIds = homeSeeds(recent, favorites)
    val seedKey = seedIds.joinToString(",")
    LaunchedEffect(seedKey) {
        if (seedIds.isEmpty() || HomeState.seed == seedKey) return@LaunchedEffect
        val lists = withContext(Dispatchers.IO) {
            seedIds.map { id ->
                homeRadioCache[id] ?: runCatching { radioFor(id) }.getOrDefault(emptyList())
                    .also { if (it.isNotEmpty()) homeRadioCache[id] = it }
            }
        }
        val mixed = mixHome(seedIds, lists)
        if (mixed.isNotEmpty()) {
            HomeState.seed = seedKey
            HomeState.forYou = mixed
        }
    }

    val forYou = HomeState.forYou
    val discover = Discover.shelves.map { shelf -> shelf.first to shelf.second.filterNot { com.neta.player.data.AiFilter.blocked(it) } }
    val listening = recent.take(3)
    val shown = listening.map { it.videoId }.toSet()
    val quick = (forYou + favorites + recent + discover.flatMap { it.second })
        .filter { it.videoId !in shown }.distinctBy { it.videoId }.take(6)
    // Foto artis diambil dari cover lagunya.
    val artists = (recent + favorites).filter { it.artist.isNotBlank() }.distinctBy { it.artist }.take(4)
    var more by rememberSaveable { mutableStateOf(false) }
    var artist by rememberSaveable { mutableStateOf<String?>(null) }
    artist?.let { ArtistScreen(it) { artist = null } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 210.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        greeting,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                    CommandButton()
                }
                if (com.neta.player.data.UiPrefs.showHero) HomeHero()
            }
        }
        if (recent.isEmpty() && favorites.isEmpty() && discover.isEmpty()) {
            item {
                Text(
                    "Search for a song to get started",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
        if (quick.isNotEmpty()) {
            item { QuickGrid(quick) { NetaPlayer.playAll(context, quick, it) } }
        }
        if (listening.isNotEmpty()) {
            item { KeepListening(listening) { NetaPlayer.select(context, it) } }
        }
        if (artists.size > 1) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ShelfTitle("Your artists")
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        artists.forEach { track ->
                            Column(
                                Modifier.weight(1f).clickable { artist = track.artist },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Cover(track.thumbnailUrl, 300, Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape))
                                Text(
                                    track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                        }
                        repeat(4 - artists.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (forYou.isNotEmpty() || discover.isNotEmpty()) {
            item {
                TextButton(onClick = { more = !more }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (more) "Show less" else "More for you")
                }
            }
        }
        if (more) {
            if (forYou.isNotEmpty()) {
                item { RowShelf("Made for you", forYou) { NetaPlayer.playAll(context, forYou, it) } }
            }
            items(discover, key = { it.first }) { (title, tracks) ->
                RowShelf(title, tracks) { NetaPlayer.playAll(context, tracks, it) }
            }
        }
    }
}

@Composable
private fun ShelfTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 20.dp)
    )
}

private fun Modifier.playable(track: Track, onPlay: () -> Unit) =
    combinedClickable(onClick = onPlay, onLongClick = { TrackMenu.show(track) })

// Enam kotak kecil, dua kolom, tidak digeser.
@Composable
private fun QuickGrid(tracks: List<Track>, onPlay: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfTitle("Quick picks")
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tracks.chunked(2).forEachIndexed { row, pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEachIndexed { column, track ->
                        Row(
                            Modifier.weight(1f).menuHighlight(track, 10.dp).clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f))
                                .playable(track) { onPlay(row * 2 + column) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Cover(track.thumbnailUrl, 200, Modifier.size(52.dp))
                            Text(
                                track.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

// Satu cover besar dan dua kecil.
@Composable
private fun KeepListening(tracks: List<Track>, onPlay: (Track) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfTitle("Keep listening")
        BoxWithConstraints(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
            val gap = 10.dp
            val small = (maxWidth - gap) / 3
            val big = maxWidth - gap - small
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                val first = tracks.first()
                Box(
                    Modifier.size(big).menuHighlight(first, 20.dp)
                        .brutal(RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                        .playable(first) { onPlay(first) }
                ) {
                    Cover(first.thumbnailUrl, 544, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xCC000000))))
                    Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                        Text(first.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            first.artist, color = Color(0xCCFFFFFF), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
                Column(Modifier.height(big), verticalArrangement = Arrangement.SpaceBetween) {
                    tracks.drop(1).forEach { track ->
                        val side: Dp = minOf(small, (big - gap) / 2)
                        Cover(
                            track.thumbnailUrl, 300,
                            Modifier.size(side).clip(RoundedCornerShape(14.dp)).playable(track) { onPlay(track) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowShelf(title: String, tracks: List<Track>, onPlay: (Int) -> Unit) {
    val size = when (com.neta.player.data.UiPrefs.shelfSize) {
        0 -> 104.dp
        2 -> 168.dp
        else -> 132.dp
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ShelfTitle(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(tracks) { index, track ->
                Column(Modifier.width(size).menuHighlight(track, 14.dp).playable(track) { onPlay(index) }) {
                    Cover(track.thumbnailUrl, 400, Modifier.size(size).clip(RoundedCornerShape(14.dp)))
                    Text(
                        track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(top = 6.dp)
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
private fun Cover(url: String?, px: Int, modifier: Modifier) {
    val key = url?.let { "$it@$px" }
    val image by produceState<ImageBitmap?>(key?.let { covers.get(it) }, key) {
        // Kotak bisa dipakai ulang untuk lagu lain: selalu reset ke cache (atau kosong).
        value = key?.let { covers.get(it) }
        if (url == null || key == null || value != null) return@produceState
        val sized = url.replace(Regex("w\\d+-h\\d+"), "w$px-h$px")
        value = withContext(Dispatchers.IO) {
            runCatching {
                com.neta.player.data.CoverDisk.open(sized).use { BitmapFactory.decodeStream(it) }?.asImageBitmap()
            }.getOrNull()
        }?.also { covers.put(key, it) }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
