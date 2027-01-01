@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package com.neta.player.ui

import com.neta.player.ui.theme.brutal

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

private val covers = LruCache<String, ImageBitmap>(80)

// Ukuran rak mengikuti pengaturan Appearance > Shelf size.
private class ShelfDims(
    val big: Dp,
    val bigPx: Int,
    val grid: Dp,
    val gridPx: Int,
    val quickCover: Dp,
    val quickWidth: Dp,
    val featured: Float
)

private val dims: ShelfDims
    get() = when (com.neta.player.data.UiPrefs.shelfSize) {
        0 -> ShelfDims(140.dp, 400, 100.dp, 260, 46.dp, 250.dp, 2.0f)
        2 -> ShelfDims(250.dp, 700, 172.dp, 400, 64.dp, 330.dp, 1.3f)
        else -> ShelfDims(200.dp, 544, 140.dp, 300, 56.dp, 290.dp, 1.6f)
    }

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
    val seed = recent.firstOrNull()?.videoId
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
    val quick = (recent + favorites + discover.flatMap { it.second }).distinctBy { it.videoId }.take(12)

    // Nuansa: warna dominan dari cover lagu yang terakhir diputar.
    val seedUrl = recent.firstOrNull()?.thumbnailUrl
        ?: discover.firstOrNull()?.second?.firstOrNull()?.thumbnailUrl
    val tint by produceState<Color?>(null, seedUrl) { value = seedUrl?.let { dominant(it) } }
    val glow by animateColorAsState(tint ?: Color.Transparent, tween(900), label = "homeTint")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 210.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp)
    ) {
        item {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent)))
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        greeting,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                    CommandButton()
                }
                HomeHero()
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
        if (quick.size >= 4) {
            item { QuickPicks("Quick picks", quick) { NetaPlayer.playAll(context, quick, it) } }
        }
        if (recent.isNotEmpty()) {
            val list = recent.take(12)
            item { BigShelf("Recently played", list) { NetaPlayer.select(context, list[it]) } }
        }
        if (forYou.size > 2) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ShelfTitle("Made for you")
                    Featured(forYou.first()) { NetaPlayer.playAll(context, forYou, 0) }
                    GridShelf(null, forYou.drop(1)) { NetaPlayer.playAll(context, forYou, it + 1) }
                }
            }
        }
        if (favorites.isNotEmpty()) {
            item { GridShelf("Favorites", favorites) { NetaPlayer.playAll(context, favorites, it) } }
        }
        itemsIndexed(discover, key = { _, shelf -> shelf.first }) { index, shelf ->
            val (title, tracks) = shelf
            if (index % 2 == 0) {
                GridShelf(title, tracks) { NetaPlayer.playAll(context, tracks, it) }
            } else {
                BigShelf(title, tracks) { NetaPlayer.playAll(context, tracks, it) }
            }
        }
    }
}

@Composable
private fun ShelfTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 20.dp, bottom = 4.dp)
    )
}

// Cover besar, satu baris.
@Composable
private fun BigShelf(title: String, tracks: List<Track>, onPlay: (Int) -> Unit) {
    Column {
        ShelfTitle(title)
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(tracks) { index, track -> Tile(track, dims.big, dims.bigPx, 22.dp) { onPlay(index) } }
        }
    }
}

// Cover sedang, dua baris ke bawah, digeser mendatar.
@Composable
private fun GridShelf(title: String?, tracks: List<Track>, onPlay: (Int) -> Unit) {
    Column {
        if (title != null) {
            ShelfTitle(title)
            Spacer(Modifier.height(8.dp))
        }
        LazyHorizontalGrid(
            rows = GridCells.Fixed(2),
            modifier = Modifier.fillMaxWidth().height((dims.grid + 56.dp) * 2 + 22.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(tracks) { index, track -> Tile(track, dims.grid, dims.gridPx, 16.dp) { onPlay(index) } }
        }
    }
}

@Composable
private fun Tile(track: Track, size: Dp, px: Int, radius: Dp, onClick: () -> Unit) {
    Column(
        Modifier.width(size).menuHighlight(track, 18.dp)
            .combinedClickable(onClick = onClick, onLongClick = { TrackMenu.show(track) })
    ) {
        Cover(track.thumbnailUrl, px, radius, Modifier.size(size))
        Text(
            track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onBackground,
            style = if (size < 120.dp) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// Daftar kompak, tiga baris, digeser mendatar.
@Composable
private fun QuickPicks(title: String, tracks: List<Track>, onPlay: (Int) -> Unit) {
    Column {
        ShelfTitle(title)
        Spacer(Modifier.height(8.dp))
        LazyHorizontalGrid(
            rows = GridCells.Fixed(3),
            modifier = Modifier.fillMaxWidth().height((dims.quickCover + 4.dp) * 3 + 24.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            itemsIndexed(tracks) { index, track ->
                Row(
                    Modifier.width(dims.quickWidth).menuHighlight(track, 12.dp).clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { onPlay(index) }, onLongClick = { TrackMenu.show(track) })
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Cover(track.thumbnailUrl, 200, 10.dp, Modifier.size(dims.quickCover))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "⋮", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.clickable { TrackMenu.show(track) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

// Kartu lebar dengan judul di atas cover.
@Composable
private fun Featured(track: Track, onPlay: () -> Unit) {
    Box(
        Modifier.padding(horizontal = 20.dp).fillMaxWidth().aspectRatio(dims.featured)
            .menuHighlight(track, 26.dp)
            .brutal(RoundedCornerShape(26.dp)).clip(RoundedCornerShape(26.dp))
            .combinedClickable(onClick = onPlay, onLongClick = { TrackMenu.show(track) })
    ) {
        Cover(track.thumbnailUrl, 544, 0.dp, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))
            )
        )
        Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
            Text(
                track.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold
            )
            Text(
                track.artist, color = Color.White.copy(alpha = 0.8f),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun Cover(url: String?, px: Int, radius: Dp, modifier: Modifier) {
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
    Box(
        modifier.clip(RoundedCornerShape(radius))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

// Warna paling pekat (jenuh dan terang) dari cover; abu-abu jika tidak ada.
private suspend fun dominant(url: String): Color? = withContext(Dispatchers.IO) {
    runCatching {
        val small = url.replace(Regex("w\\d+-h\\d+"), "w120-h120")
        val bitmap = com.neta.player.data.CoverDisk.open(small).use { BitmapFactory.decodeStream(it) }
            ?: return@runCatching null
        val tiny = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
        val hsv = FloatArray(3)
        var best = 0f
        var pick = tiny.getPixel(8, 8)
        for (y in 0 until 16) {
            for (x in 0 until 16) {
                val pixel = tiny.getPixel(x, y)
                android.graphics.Color.colorToHSV(pixel, hsv)
                val score = hsv[1] * hsv[2]
                if (score > best) {
                    best = score
                    pick = pixel
                }
            }
        }
        Color(pick)
    }.getOrNull()
}
