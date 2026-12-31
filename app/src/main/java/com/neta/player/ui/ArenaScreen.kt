package com.neta.player.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.data.IntroClip
import com.neta.player.data.LibraryStore
import com.neta.player.data.Track
import com.neta.player.data.radioFor
import com.neta.player.data.searchSongs
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val STEPS = listOf(0.2f, 0.5f, 1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f, 9f, 10f)
private val WIDE = listOf(
    "lagu indonesia hits", "top hits global", "lagu viral", "pop 2000s", "lagu galau indonesia",
    "rock classics", "k-pop hits", "90s hits", "dangdut populer", "r&b hits"
)

private fun clean(text: String) = text.lowercase().substringBefore("(").substringBefore("[").filter { it.isLetterOrDigit() }

private fun same(a: Track, b: Track): Boolean {
    if (a.videoId == b.videoId) return true
    val one = clean(a.artist.substringBefore(",").substringBefore("&"))
    val two = clean(b.artist.substringBefore(",").substringBefore("&"))
    return clean(a.title) == clean(b.title) && (one.contains(two) || two.contains(one))
}

private fun label(seconds: Float) = if (seconds < 1f) "${seconds}s" else "${seconds.toInt()}s"

@Composable
internal fun ArenaScreen(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("arena", Context.MODE_PRIVATE) }
    var wide by remember { mutableStateOf(prefs.getBoolean("wide", false)) }
    var round by remember { mutableIntStateOf(0) }
    var answer by remember { mutableStateOf<Track?>(null) }
    var clip by remember { mutableStateOf<IntroClip?>(null) }
    var level by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var score by remember { mutableIntStateOf(0) }
    var best by remember { mutableIntStateOf(prefs.getInt("best", 0)) }
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf(emptyList<Track>()) }
    val pool = remember { mutableListOf<Track>() }
    val used = remember { mutableSetOf<String>() }

    LaunchedEffect(Unit) { if (NetaPlayer.isPlaying) NetaPlayer.toggle() }
    DisposableEffect(Unit) { onDispose { clip?.stop() } }

    LaunchedEffect(round, wide) {
        clip?.stop()
        clip = null
        answer = null
        result = null
        level = 0
        query = ""
        note = "Picking a song..."
        LibraryStore.init(context)
        var tries = 0
        while (clip == null && tries < 6) {
            tries++
            try {
                if (pool.isEmpty()) {
                    val seeds = (LibraryStore.history.take(30) + LibraryStore.favorites).distinctBy { it.videoId }
                    val found = withContext(Dispatchers.IO) {
                        if (wide || seeds.isEmpty()) searchSongs(WIDE.random())
                        else seeds.shuffled().take(3).flatMap { listOf(it) + radioFor(it.videoId) }
                    }
                    pool.addAll(found.distinctBy { clean(it.title) }.filter { it.videoId !in used }.shuffled())
                }
                val next = pool.removeFirstOrNull() ?: continue
                used.add(next.videoId)
                clip = IntroClip.load(context, next)
                answer = next
                note = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note = "Trying another song..."
            }
        }
        if (clip == null) note = "Could not load a song. Check your connection."
    }

    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            hits = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        hits = withContext(Dispatchers.IO) { runCatching { searchSongs(query.trim()) }.getOrDefault(emptyList()) }.take(8)
    }

    fun finish(points: Int) {
        score = if (points > 0) score + points else 0
        if (score > best) {
            best = score
            prefs.edit().putInt("best", best).apply()
        }
        result = if (points > 0) "Correct! +$points" else "Streak over"
        hits = emptyList()
        query = ""
    }

    fun guess(track: Track) {
        val right = answer ?: return
        when {
            same(track, right) -> finish(STEPS.size - level)
            level == STEPS.lastIndex -> finish(0)
            else -> {
                level++
                note = "Not ${track.title}. You now get ${label(STEPS[level])}."
                query = ""
                hits = emptyList()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .statusBarsPadding().navigationBarsPadding().imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val color = MaterialTheme.colorScheme.onBackground
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Arena \u00B7 Guess the intro", Modifier.weight(1f), color = color, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            Text("Streak $score \u00B7 Best $best", color = color)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "My taste", true to "Anything").forEach { (value, name) ->
                    FilterChip(
                        selected = wide == value,
                        onClick = {
                            if (wide != value) {
                                pool.clear()
                                wide = value
                                prefs.edit().putBoolean("wide", value).apply()
                            }
                        },
                        label = { Text(name) }
                    )
                }
            }
            if (note.isNotEmpty()) Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val song = answer
            if (song == null) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else if (result != null) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(result ?: "", color = color, style = MaterialTheme.typography.headlineSmall)
                    TrackCover(song.thumbnailUrl, 200.dp, px = 500)
                    Text(song.title, color = color, style = MaterialTheme.typography.titleMedium)
                    Text(song.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { round++ }) { Text("Next song") }
                    TextButton(onClick = {
                        clip?.stop()
                        NetaPlayer.select(context, song)
                        onDismiss()
                    }) { Text("Play full song") }
                }
            } else {
                Button(onClick = { clip?.play(STEPS[level]) }, Modifier.fillMaxWidth().height(64.dp)) {
                    Text("\u25B6  Play ${label(STEPS[level])}")
                }
                Row {
                    TextButton(enabled = level < STEPS.lastIndex, onClick = {
                        level++
                        note = ""
                        clip?.play(STEPS[level])
                    }) { Text("Longer") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { finish(0) }) { Text("Give up") }
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("Type the song title") }, modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(Modifier.weight(1f)) {
                    items(hits) { hit ->
                        Row(
                            Modifier.fillMaxWidth().clickable { guess(hit) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackCover(hit.thumbnailUrl, 48.dp)
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(hit.title, color = color, maxLines = 1)
                                Text(hit.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
