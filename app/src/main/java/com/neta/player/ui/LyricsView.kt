package com.neta.player.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.R
import com.neta.player.data.Lyrics
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.delay

// Indeks baris yang sedang dinyanyikan; diperbarui 10x per detik hanya selama dipakai.
@Composable
private fun lyricIndex(lyrics: Lyrics): Int {
    var index by remember(lyrics) { mutableStateOf(-1) }
    LaunchedEffect(lyrics) {
        while (true) {
            val now = NetaPlayer.position() + 250
            val next = if (lyrics.synced) lyrics.lines.indexOfLast { it.timeMs <= now } else -1
            if (next != index) index = next
            delay(100)
        }
    }
    return index
}

@Composable
internal fun LyricsView(lyrics: Lyrics?, loading: Boolean, modifier: Modifier = Modifier) {
    var showSources by remember { mutableStateOf(false) }
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            lyrics != null && lyrics.lines.isNotEmpty() -> LyricsList(lyrics)
            loading -> CircularProgressIndicator(color = Color.White)
            else -> Text(
                if (com.neta.player.data.LyricsPrefs.selected != null)
                    "No lyrics from ${com.neta.player.data.LyricsPrefs.selected}.\nChoose Auto in Sources."
                else "Lyrics not available",
                color = Color.White.copy(alpha = 0.6f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
        Text(
            "Sources ▾",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .clickable { showSources = true }
        )
    }
    if (showSources) LyricsSourcesDialog(lyrics?.source) { showSources = false }
}

@Composable
private fun LyricsList(lyrics: Lyrics) {
    val state = rememberLazyListState()
    val active = lyricIndex(lyrics)

    LaunchedEffect(active) {
        if (active < 0 || state.isScrollInProgress) return@LaunchedEffect
        val height = state.layoutInfo.viewportSize.height
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        if (item != null) {
            state.animateScrollBy(
                (item.offset - height / 4).toFloat(),
                tween(durationMillis = 800, easing = FastOutSlowInEasing)
            )
        } else {
            state.animateScrollToItem(active, -(height / 4))
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 160.dp)
        ) {
            itemsIndexed(lyrics.lines) { index, line ->
                if (line.text.isBlank()) {
                    Spacer(Modifier.height(18.dp))
                } else {
                    val lit = !lyrics.synced || index == active
                    val alpha by animateFloatAsState(if (lit) 1f else 0.4f, tween(600), label = "lyric")
                    Text(
                        line.text,
                        color = Color.White.copy(alpha = alpha),
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = lyrics.synced && line.timeMs >= 0) {
                                NetaPlayer.seekTo(line.timeMs)
                            }
                            .padding(vertical = 8.dp)
                    )
                }
            }
        }
        Text(
            "Lyrics by ${lyrics.source}",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.7f),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
        )
    }
}

// Satu baris pratinjau di atas seekbar; ketuk untuk membuka tampilan lirik.
@Composable
internal fun LyricPreview(lyrics: Lyrics?, onOpen: () -> Unit) {
    if (lyrics == null || lyrics.lines.isEmpty()) return
    val index = lyricIndex(lyrics)
    val line = if (lyrics.synced) {
        lyrics.lines.getOrNull(index)?.text.orEmpty()
    } else {
        lyrics.lines.firstOrNull { it.text.isNotBlank() }?.text.orEmpty()
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(R.drawable.ic_lyrics), null,
            Modifier.size(18.dp), tint = Color.White.copy(alpha = 0.7f)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            line.ifBlank { "♪" },
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White.copy(alpha = 0.8f)
        )
        Text("›", color = Color.White.copy(alpha = 0.7f))
    }
}
