package com.neta.player.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.core.content.ContextCompat
import com.neta.player.R
import com.neta.player.data.LyricCard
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

// Warna tiap tahap durasi pada bar.
private val BAR = listOf(
    0xFFFF3B30, 0xFFFF6B2C, 0xFFFF9500, 0xFFFFCC00, 0xFFB8E02A, 0xFF30D158,
    0xFF00C7BE, 0xFF32ADE6, 0xFF0A84FF, 0xFF5E5CE6, 0xFFAF52DE, 0xFFFF2D92
)

// Warna api: 0 abu, 3 kuning, 10 jingga, 50 merah, lalu ganti tiap 100.
private fun flame(streak: Int): Long = when {
    streak < 3 -> 0xFF8E8E93
    streak < 10 -> 0xFFFFD60A
    streak < 50 -> 0xFFFF8A00
    streak < 100 -> 0xFFFF3B30
    else -> listOf(0xFFAF52DE, 0xFF0A84FF, 0xFF00D1D1, 0xFF30D158, 0xFFFF2D92)[(streak / 100 - 1) % 5]
}

private fun poster(context: Context, streak: Int, best: Int): Bitmap {
    val out = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    val color = flame(streak).toInt()
    c.drawColor(0xFF0B0B0F.toInt())
    val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    glow.shader = RadialGradient(540f, 700f, 900f, (color and 0x00FFFFFF) or 0x77000000, 0, Shader.TileMode.CLAMP)
    c.drawRect(0f, 0f, 1080f, 1920f, glow)
    val icon = ContextCompat.getDrawable(context, R.drawable.ic_flame)!!.mutate()
    icon.setTint(color)
    icon.setBounds(210, 260, 870, 920)
    icon.draw(c)
    val text = Paint(Paint.ANTI_ALIAS_FLAG)
    text.textAlign = Paint.Align.CENTER
    fun line(value: String, y: Float, size: Float, tint: Int) {
        text.textSize = size
        text.color = tint
        c.drawText(value, 540f, y, text)
    }
    text.typeface = Typeface.DEFAULT_BOLD
    line(streak.toString(), 1260f, 320f, -1)
    line("STREAK", 1370f, 72f, color)
    line("Best $best", 1500f, 56f, -1)
    text.typeface = Typeface.DEFAULT
    line("Arena \u00B7 Guess the intro", 1600f, 44f, 0xB0FFFFFF.toInt())
    LyricCard.logo(c, 480f, 1700f, 120f)
    return out
}

@Composable
private fun DurationBar(level: Int, played: Float) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        STEPS.forEachIndexed { i, end ->
            val begin = if (i == 0) 0f else STEPS[i - 1]
            val fill = ((played - begin) / (end - begin)).coerceIn(0f, 1f)
            val tint = Color(BAR[i])
            Box(
                Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(50))
                    .background(if (i <= level) tint.copy(alpha = 0.3f) else Color.Gray.copy(alpha = 0.2f))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fill).background(tint))
            }
        }
    }
}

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
    var streak by remember { mutableIntStateOf(prefs.getInt("streak", 0)) }
    var best by remember { mutableIntStateOf(prefs.getInt("bestStreak", 0)) }
    var ended by remember { mutableIntStateOf(0) }
    var played by remember { mutableFloatStateOf(0f) }
    var token by remember { mutableIntStateOf(0) }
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
        token = 0
        played = 0f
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

    LaunchedEffect(token) {
        if (token == 0) return@LaunchedEffect
        val length = STEPS[level]
        val start = withFrameNanos { it }
        do {
            played = minOf((withFrameNanos { it } - start) / 1_000_000_000f, length)
        } while (played < length)
    }

    fun play() {
        clip?.play(STEPS[level])
        played = 0f
        token++
    }

    fun finish(correct: Boolean) {
        ended = if (correct) 0 else streak
        streak = if (correct) streak + 1 else 0
        best = maxOf(best, streak)
        prefs.edit().putInt("streak", streak).putInt("bestStreak", best).apply()
        result = if (correct) "Correct!" else "Missed. Streak was $ended"
        hits = emptyList()
        query = ""
    }

    fun guess(track: Track) {
        val right = answer ?: return
        when {
            same(track, right) -> finish(true)
            level == STEPS.lastIndex -> finish(false)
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
            val shown = if (streak > 0) streak else ended
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Arena \u00B7 Guess the intro", Modifier.weight(1f), color = color, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            if (query.isEmpty()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(R.drawable.ic_flame), "Streak", Modifier.size(52.dp), tint = Color(flame(streak)))
                        Text("$streak", color = Color(flame(streak)), style = MaterialTheme.typography.headlineSmall)
                    }
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Best", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("$best", color = color, style = MaterialTheme.typography.headlineSmall)
                        TextButton(onClick = {
                            runCatching { LyricCard.share(context, poster(context, shown, best)) }
                                .onFailure { note = "Share failed" }
                        }) { Text("Share poster") }
                    }
                }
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
                DurationBar(level, played)
                Text(label(STEPS[level]), Modifier.align(Alignment.CenterHorizontally), color = Color(BAR[level]))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = level < STEPS.lastIndex, modifier = Modifier.weight(1f), onClick = {
                        level++
                        note = ""
                        play()
                    }) { Text("Longer") }
                    FilledIconButton(
                        onClick = { play() },
                        modifier = Modifier.size(84.dp),
                        shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(BAR[level]), contentColor = Color.White)
                    ) { Icon(painterResource(R.drawable.ic_play), "Play", Modifier.size(44.dp)) }
                    TextButton(modifier = Modifier.weight(1f), onClick = { finish(false) }) { Text("Give up") }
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
