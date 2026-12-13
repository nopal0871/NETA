package com.neta.player.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.R
import com.neta.player.data.Lyrics
import com.neta.player.data.LyricsOffset
import com.neta.player.data.UiPrefs
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.delay

private const val LEAD_MS = 250L
private const val INTRO_GAP_MS = 4000L
private const val MARKED_GAP_MS = 3000L
private const val ESTIMATED_GAP_MS = 5500L

// Susunan layar lirik berwaktu: baris nyanyian dan jeda instrumental di antaranya.
private sealed interface Entry {
    val start: Long

    class Line(val text: String, override val start: Long, val end: Long) : Entry
    class Gap(override val start: Long, val end: Long) : Entry
}

private fun estimateSung(text: String) = (text.length * 90L).coerceIn(1500L, 8000L)

private fun buildEntries(lyrics: Lyrics): List<Entry> {
    if (!lyrics.synced) return emptyList()
    val all = lyrics.lines
    val real = all.withIndex().filter { it.value.text.isNotBlank() && it.value.timeMs >= 0 }
    if (real.isEmpty()) return emptyList()
    val out = ArrayList<Entry>()
    val first = real.first().value.timeMs
    if (first >= INTRO_GAP_MS) out.add(Entry.Gap(0L, first))
    for (k in real.indices) {
        val cur = real[k]
        val start = cur.value.timeMs
        val nextStart = real.getOrNull(k + 1)?.value?.timeMs
        // Baris kosong bertanda waktu tepat sesudahnya = akhir nyanyian yang pasti.
        val marker = all.getOrNull(cur.index + 1)?.takeIf { it.text.isBlank() && it.timeMs > start }?.timeMs
        var end = marker ?: minOf((nextStart ?: Long.MAX_VALUE) - 80, start + estimateSung(cur.value.text))
        if (nextStart != null) end = minOf(end, nextStart)
        end = maxOf(end, start + 600)
        out.add(Entry.Line(cur.value.text, start, end))
        val needed = if (marker != null) MARKED_GAP_MS else ESTIMATED_GAP_MS
        if (nextStart != null && nextStart - end >= needed) out.add(Entry.Gap(end, nextStart))
    }
    return out
}

// Indeks baris untuk pratinjau; diperbarui 10x per detik hanya selama dipakai.
@Composable
private fun lyricIndex(lyrics: Lyrics): Int {
    var index by remember(lyrics) { mutableStateOf(-1) }
    val videoId = NetaPlayer.current?.videoId
    LaunchedEffect(lyrics, videoId) {
        while (true) {
            val now = NetaPlayer.position() + LEAD_MS - LyricsOffset.of(videoId)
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
                textAlign = TextAlign.Center
            )
        }
        if (lyrics != null && lyrics.synced && lyrics.lines.isNotEmpty()) {
            NetaPlayer.current?.videoId?.let {
                OffsetControl(it, Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 40.dp))
            }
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

// Geser waktu lirik per lagu: - lebih cepat, + lebih lambat.
@Composable
private fun OffsetControl(videoId: String, modifier: Modifier) {
    val offset = LyricsOffset.of(videoId)
    val label = (if (offset > 0) "+" else "") + String.format(java.util.Locale.US, "%.1f s", offset / 1000.0)
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "\u2212", color = Color.White, fontSize = 20.sp,
            modifier = Modifier.clickable { LyricsOffset.set(videoId, offset - 100) }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
        Text(
            label, color = Color.White, style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 48.dp).clickable { LyricsOffset.set(videoId, 0) }
        )
        Text(
            "+", color = Color.White, fontSize = 20.sp,
            modifier = Modifier.clickable { LyricsOffset.set(videoId, offset + 100) }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun LyricsList(lyrics: Lyrics) {
    val entries = remember(lyrics) { buildEntries(lyrics) }
    val align = UiPrefs.lyricsAlign
    if (entries.isEmpty()) PlainList(lyrics, align) else SyncedList(lyrics, entries, align)
}

@Composable
private fun PlainList(lyrics: Lyrics, align: Int) {
    val textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 160.dp)
        ) {
            itemsIndexed(lyrics.lines) { _, line ->
                if (line.text.isBlank()) {
                    Spacer(Modifier.height(18.dp))
                } else {
                    Text(
                        line.text,
                        color = Color.White,
                        fontSize = 28.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = textAlign,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    )
                }
            }
        }
        CreditLine(lyrics)
    }
}

@Composable
private fun CreditLine(lyrics: Lyrics) {
    Text(
        "Lyrics by ${lyrics.source}",
        style = MaterialTheme.typography.labelMedium,
        color = Color.White.copy(alpha = 0.7f),
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

@Composable
private fun SyncedList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    val state = rememberLazyListState()
    val videoId = NetaPlayer.current?.videoId
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { clock.longValue = NetaPlayer.position() }
        }
    }
    val active by remember(entries, videoId) {
        derivedStateOf {
            val now = clock.longValue + LEAD_MS - LyricsOffset.of(videoId)
            entries.indexOfLast { it.start <= now }
        }
    }

    LaunchedEffect(active) {
        if (active < 0 || state.isScrollInProgress) return@LaunchedEffect
        delay(40) // tunggu ruang jeda yang menutup selesai diukur
        val height = state.layoutInfo.viewportSize.height
        val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
        if (item != null) {
            state.animateScrollBy(
                (item.offset - height / 4).toFloat(),
                spring(dampingRatio = 1f, stiffness = 140f)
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
            itemsIndexed(entries) { index, entry ->
                when (entry) {
                    is Entry.Line -> LineItem(entry, index == active, clock, videoId, align)
                    is Entry.Gap -> GapItem(entry, index == active, clock, videoId, align)
                }
            }
        }
        CreditLine(lyrics)
    }
}

// Kata yang sudah dinyanyikan terang; kata yang sedang dinyanyikan terisi bertahap.
private fun wordsText(line: Entry.Line, now: Long): AnnotatedString {
    val words = line.text.split(" ").filter { it.isNotEmpty() }
    val total = words.sumOf { it.length + 1 }.toFloat()
    val span = (line.end - line.start).coerceAtLeast(1).toFloat()
    val progress = ((now - line.start) / span).coerceIn(0f, 1f)
    var passed = 0
    return buildAnnotatedString {
        words.forEachIndexed { i, word ->
            val from = passed / total
            passed += word.length + 1
            val to = passed / total
            val part = ((progress - from) / (to - from)).coerceIn(0f, 1f)
            val eased = part * part * (3f - 2f * part)
            withStyle(SpanStyle(color = Color.White.copy(alpha = 0.4f + 0.6f * eased))) { append(word) }
            if (i < words.lastIndex) append(" ")
        }
    }
}

@Composable
private fun LineItem(
    line: Entry.Line,
    isActive: Boolean,
    clock: MutableLongState,
    videoId: String?,
    align: Int
) {
    val scale by animateFloatAsState(
        if (isActive) 1f else 0.86f,
        spring(dampingRatio = 0.85f, stiffness = 170f),
        label = "lineScale"
    )
    val alpha by animateFloatAsState(
        if (isActive) 1f else 0.4f,
        spring(dampingRatio = 1f, stiffness = 200f),
        label = "lineAlpha"
    )
    val origin = TransformOrigin(
        when (align) { 1 -> 0.5f; 2 -> 1f; else -> 0f }, 0.5f
    )
    val textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
    val text = if (isActive) {
        wordsText(line, clock.longValue + LEAD_MS - LyricsOffset.of(videoId))
    } else {
        AnnotatedString(line.text)
    }
    Text(
        text,
        color = Color.White.copy(alpha = alpha),
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
        textAlign = textAlign,
        modifier = Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .clickable { NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0)) }
            .padding(vertical = 8.dp)
    )
}

// Tiga titik saat instrumental: terisi satu per satu menuju baris berikutnya.
@Composable
private fun GapItem(gap: Entry.Gap, isActive: Boolean, clock: MutableLongState, videoId: String?, align: Int) {
    val visible by animateFloatAsState(if (isActive) 1f else 0f, tween(400), label = "gapShow")
    // Ruang jeda terbuka halus saat jeda terjadi dan menutup seketika sesudahnya.
    val rowHeight by animateDpAsState(
        if (isActive) 48.dp else 0.dp, tween(if (isActive) 350 else 0), label = "gapHeight"
    )
    val pulse by rememberInfiniteTransition(label = "gapPulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "gapScale"
    )
    val progress = if (isActive) {
        val now = clock.longValue + LEAD_MS - LyricsOffset.of(videoId)
        ((now - gap.start).toFloat() / (gap.end - gap.start).coerceAtLeast(1)).coerceIn(0f, 1f)
    } else 0f
    Row(
        Modifier.fillMaxWidth().height(rowHeight).clipToBounds().alpha(visible),
        horizontalArrangement = when (align) {
            1 -> Arrangement.Center
            2 -> Arrangement.End
            else -> Arrangement.Start
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { i ->
            val fill = (progress * 3f - i).coerceIn(0f, 1f)
            Box(
                Modifier.padding(horizontal = 5.dp).size(12.dp)
                    .graphicsLayer {
                        scaleX = pulse
                        scaleY = pulse
                    }
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.3f + 0.7f * fill))
            )
        }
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
