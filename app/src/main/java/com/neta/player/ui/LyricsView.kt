package com.neta.player.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.R
import com.neta.player.data.Lyrics
import com.neta.player.data.LyricsOffset
import com.neta.player.data.UiPrefs
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp

internal const val LEAD_MS = 250L
private const val INTRO_GAP_MS = 4000L
private const val MARKED_GAP_MS = 3000L
private const val ESTIMATED_GAP_MS = 5500L

// Titik jeda baru muncul sesudah baris selesai, supaya peralihannya tidak mendadak.
private const val GAP_DELAY_MS = 450L

// Susunan layar lirik berwaktu: baris nyanyian dan jeda instrumental di antaranya.
internal sealed interface Entry {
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
        if (nextStart != null && nextStart - end >= needed) out.add(Entry.Gap(end + GAP_DELAY_MS, nextStart))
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
    var showTranslate by remember { mutableStateOf(false) }
    val translate = com.neta.player.data.LyricTranslate
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { translate.init(context) }
    LaunchedEffect(lyrics, translate.lang) {
        translate.load(lyrics?.lines?.map { it.text } ?: emptyList(), translate.lang)
    }
    var showCard by remember { mutableStateOf(false) }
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
                OffsetControl(it, Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 40.dp))
            }
        }
        if (lyrics != null && lyrics.lines.isNotEmpty()) {
            Text(
                "Share ▾",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 20.dp, top = 8.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .clickable { showCard = true }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
            val song = NetaPlayer.current
            if (showCard && song != null) LyricCardSheet(song, lyrics) { showCard = false }
        }
        if (lyrics != null && lyrics.lines.isNotEmpty()) {
            Icon(
                painterResource(R.drawable.ic_translate),
                "Translate lyrics",
                tint = if (translate.lang.isEmpty()) Color.White.copy(alpha = 0.7f) else Color(0xFF4FA3FF),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 24.dp, bottom = 40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable { showTranslate = true }
                    .padding(8.dp)
                    .size(22.dp)
            )
        }
        if (translate.note.isNotEmpty()) {
            Text(
                translate.note,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 12.dp)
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
    if (showTranslate) TranslateDialog { showTranslate = false }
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
    if (entries.isEmpty()) PlainList(lyrics, align)
    else if (UiPrefs.lyricsStyle == 1) RevealList(lyrics, entries, align)
    else if (UiPrefs.lyricsStyle == 2) FocusList(lyrics, entries, align)
    else if (UiPrefs.lyricsStyle == 3) StageList(lyrics, entries, align)
    else if (UiPrefs.lyricsStyle == 4) BounceList(lyrics, entries, align)
    else SyncedList(lyrics, entries, align)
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
                    Translated(line.text, align, true)
                }
            }
        }
        CreditLine(lyrics)
    }
}

@Composable
internal fun CreditLine(lyrics: Lyrics) {
    Text(
        "Lyrics by ${lyrics.source}",
        style = MaterialTheme.typography.labelMedium,
        color = Color.White.copy(alpha = 0.7f),
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
    )
}

@Composable
private fun SyncedList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    // Sama dengan gaya lain: baris aktif dikunci di tengah.
    StyledLyricsList(lyrics, entries, align, 0.5f) { entry, dist, clock, videoId, _ ->
        LineItem(entry, dist == 0, clock, videoId, align)
    }
}

// Jam lirik yang mulus: maju sebesar waktu antar-frame, lalu dikoreksi pelan oleh posisi
// pemutar. Posisi pemutar sendiri naik per langkah kasar, jadi tidak dipakai mentah-mentah.
// Melompat langsung hanya saat dijeda, di-seek, atau selisihnya besar.
@Composable
internal fun rememberLyricClock(): MutableLongState {
    val clock = remember { mutableLongStateOf(NetaPlayer.position()) }
    LaunchedEffect(Unit) {
        var shown = NetaPlayer.position().toDouble()
        var lastFrame = 0L
        while (true) {
            withFrameNanos { frame ->
                val reported = NetaPlayer.position()
                val dtMs = if (lastFrame == 0L) 0.0 else ((frame - lastFrame) / 1_000_000.0).coerceIn(0.0, 100.0)
                lastFrame = frame
                if (!NetaPlayer.isPlaying) {
                    shown = reported.toDouble()
                } else {
                    shown += dtMs
                    val error = reported - shown
                    if (abs(error) > 500.0) shown = reported.toDouble() else shown += error * 0.05
                }
                clock.longValue = shown.toLong()
            }
        }
    }
    return clock
}

// Rentang tiap kata dalam teks beserta bagiannya (0..1) dari durasi baris.
internal class WordSpan(val start: Int, val end: Int, val from: Float, val to: Float)

internal fun wordSpans(text: String): List<WordSpan> {
    val found = Regex("\\S+").findAll(text).toList()
    if (found.isEmpty()) return emptyList()
    val total = found.sumOf { it.value.length + 1 }.toFloat()
    var passed = 0
    return found.map { match ->
        val from = passed / total
        passed += match.value.length + 1
        WordSpan(match.range.first, match.range.last + 1, from, passed / total)
    }
}

// Teks dasar redup; lapisan terang di atasnya disapu per kata mengikuti nyanyian.
// Sapuan digambar di tahap gambar saja, tanpa menyusun ulang teks tiap frame.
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
        spring(dampingRatio = 0.85f, stiffness = if (isActive) 170f else 100f),
        label = "lineScale"
    )
    val glow by animateFloatAsState(
        if (isActive) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = if (isActive) 170f else 80f),
        label = "lineGlow"
    )
    val origin = TransformOrigin(
        when (align) { 1 -> 0.5f; 2 -> 1f; else -> 0f }, 0.5f
    )
    val textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
    val spans = remember(line.text) { wordSpans(line.text) }
    var rects by remember(line.text) { mutableStateOf<List<Rect>>(emptyList()) }

    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .clickable { NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0)) }
            .padding(vertical = 8.dp)
    ) {
        Text(
            line.text,
            color = Color.White.copy(alpha = 0.4f),
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth(),
            onTextLayout = { result ->
                rects = spans.map { result.getPathForRange(it.start, it.end).getBounds() }
            }
        )
        Text(
            line.text,
            color = Color.White,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
            modifier = Modifier.matchParentSize()
                .graphicsLayer { alpha = glow }
                .drawWithContent {
                    if (glow <= 0.01f || rects.size != spans.size) return@drawWithContent
                    val now = clock.longValue + LEAD_MS - LyricsOffset.of(videoId)
                    val span = (line.end - line.start).coerceAtLeast(1).toFloat()
                    val progress = ((now - line.start) / span).coerceIn(0f, 1f)
                    val lit = Path()
                    spans.forEachIndexed { i, word ->
                        val part = ((progress - word.from) / (word.to - word.from)).coerceIn(0f, 1f)
                        if (part > 0f) {
                            val r = rects[i]
                            lit.addRect(Rect(r.left, r.top, r.left + r.width * part, r.bottom))
                        }
                    }
                    clipPath(lit) { this@drawWithContent.drawContent() }
                }
        )
    }
}

// Tiga titik saat instrumental: terisi satu per satu menuju baris berikutnya.
@Composable
internal fun GapItem(gap: Entry.Gap, isActive: Boolean, clock: MutableLongState, videoId: String?, align: Int) {
    val visible by animateFloatAsState(if (isActive) 1f else 0f, tween(if (isActive) 600 else 350), label = "gapShow")
    val rowHeight by animateDpAsState(
        if (isActive) 48.dp else 0.dp,
        tween(if (isActive) 700 else 450, easing = FastOutSlowInEasing),
        label = "gapHeight"
    )
    val pulse by rememberInfiniteTransition(label = "gapPulse").animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "gapScale"
    )
    Canvas(Modifier.fillMaxWidth().height(rowHeight).clipToBounds().graphicsLayer { alpha = visible }) {
        if (visible <= 0.01f) return@Canvas
        val now = clock.longValue + LEAD_MS - LyricsOffset.of(videoId)
        val progress = ((now - gap.start).toFloat() / (gap.end - gap.start).coerceAtLeast(1)).coerceIn(0f, 1f)
        val radius = 6.dp.toPx()
        val step = 22.dp.toPx()
        val total = step * 2 + radius * 2
        val pad = 5.dp.toPx()
        val startX = when (align) {
            1 -> (size.width - total) / 2f
            2 -> size.width - total - pad
            else -> pad
        }
        repeat(3) { i ->
            val fill = (progress * 3f - i).coerceIn(0f, 1f)
            drawCircle(
                color = Color.White.copy(alpha = 0.3f + 0.7f * fill),
                radius = radius * pulse,
                center = Offset(startX + radius + step * i, size.height / 2f)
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
