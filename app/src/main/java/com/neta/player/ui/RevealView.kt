package com.neta.player.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.data.Lyrics
import com.neta.player.data.LyricsOffset
import com.neta.player.playback.NetaPlayer
import kotlin.math.abs
import kotlin.math.exp

// Lamanya sebuah kata naik dan muncul sebelum saatnya dinyanyikan.
private const val REVEAL_ENTER_MS = 450f

// Terang kata yang sudah muncul tetapi belum dinyanyikan.
private const val REVEAL_DIM = 0.4f

// Gaya Reveal: layar mulai kosong, tiap kata naik dari bawah, pudar lalu terang
// saat dinyanyikan. Baris yang lewat tetap terlihat tetapi meredup.
@Composable
internal fun RevealList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    val state = rememberLazyListState()
    val videoId = NetaPlayer.current?.videoId
    val dragged by state.interactionSource.collectIsDraggedAsState()
    val clock = rememberLyricClock()
    val active by remember(entries, videoId) {
        derivedStateOf {
            val now = clock.longValue + LEAD_MS - LyricsOffset.of(videoId)
            entries.indexOfLast { it.start <= now }
        }
    }

    LaunchedEffect(active) {
        if (active < 0) return@LaunchedEffect
        var last = 0L
        var settled = 0
        while (settled < 30) {
            val frame = withFrameNanos { it }
            val dt = if (last == 0L) 0.016f else ((frame - last) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
            last = frame
            if (dragged) return@LaunchedEffect
            val height = state.layoutInfo.viewportSize.height
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
            if (item == null) {
                state.scrollToItem(active, -(height / 4))
                continue
            }
            val delta = (item.offset - height / 4).toFloat()
            if (abs(delta) < 1f) {
                settled++
            } else {
                settled = 0
                state.scrollBy(delta * (1f - exp(-dt / 0.16f)))
            }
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
                    is Entry.Line -> RevealLine(entry, index == active, clock, videoId, align)
                    is Entry.Gap -> GapItem(entry, index == active, clock, videoId, align)
                }
            }
        }
        CreditLine(lyrics)
    }
}

@Composable
private fun RevealLine(
    line: Entry.Line,
    isActive: Boolean,
    clock: MutableLongState,
    videoId: String?,
    align: Int
) {
    val scale by animateFloatAsState(
        if (isActive) 1f else 0.86f,
        spring(dampingRatio = 0.85f, stiffness = if (isActive) 170f else 100f),
        label = "revealScale"
    )
    val glow by animateFloatAsState(
        if (isActive) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = if (isActive) 170f else 80f),
        label = "revealGlow"
    )
    val origin = TransformOrigin(
        when (align) { 1 -> 0.5f; 2 -> 1f; else -> 0f }, 0.5f
    )
    val textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
    val spans = remember(line.text) { wordSpans(line.text) }
    var layout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    var rects by remember(line.text) { mutableStateOf<List<Rect>>(emptyList()) }
    // Baru bisa diketuk setelah kata pertama mulai muncul; hanya berubah sekali, tanpa susun ulang per frame.
    val revealed by remember(line, videoId) {
        derivedStateOf {
            clock.longValue + LEAD_MS - LyricsOffset.of(videoId) >= line.start - REVEAL_ENTER_MS.toLong()
        }
    }

    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .clickable(enabled = revealed) { NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0)) }
            .padding(vertical = 8.dp)
    ) {
        // Teks hanya untuk tata letak (transparan); kata digambar sendiri di tahap draw.
        androidx.compose.material3.Text(
            line.text,
            color = Color.Transparent,
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth().drawWithContent {
                val result = layout ?: return@drawWithContent
                if (rects.size != spans.size) return@drawWithContent
                val now = (clock.longValue + LEAD_MS - LyricsOffset.of(videoId)).toFloat()
                val start = line.start.toFloat()
                val dur = (line.end - line.start).coerceAtLeast(1).toFloat()
                val factor = 0.45f + 0.55f * glow
                val rise = 40.dp.toPx()
                val pad = 3.dp.toPx()
                spans.forEachIndexed { i, word ->
                    val wordStart = start + dur * word.from
                    val wordEnd = start + dur * word.to
                    val enter = ((now - (wordStart - REVEAL_ENTER_MS)) / REVEAL_ENTER_MS).coerceIn(0f, 1f)
                    if (enter <= 0f) return@forEachIndexed
                    val eased = FastOutSlowInEasing.transform(enter)
                    val sung = ((now - wordStart) / (wordEnd - wordStart).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val alpha = ((REVEAL_DIM + (1f - REVEAL_DIM) * sung) * eased * factor).coerceIn(0f, 1f)
                    val r = rects[i]
                    translate(top = rise * (1f - eased)) {
                        clipRect(r.left - pad, r.top, r.right + pad, r.bottom) {
                            drawText(result, color = Color.White.copy(alpha = alpha))
                        }
                    }
                }
            },
            onTextLayout = { result ->
                layout = result
                rects = spans.map { result.getPathForRange(it.start, it.end).getBounds() }
            }
        )
    }
}
