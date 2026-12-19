package com.neta.player.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.data.Lyrics
import com.neta.player.data.LyricsOffset
import com.neta.player.playback.NetaPlayer
import com.neta.player.ui.theme.LocalBrutal
import com.neta.player.ui.theme.brutal
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp

// Gaya Focus dan Card. Daftar, jam, scroll halus, dan klik baris sama seperti Reveal.

@Composable
private fun StyledLyricsList(
    lyrics: Lyrics,
    entries: List<Entry>,
    align: Int,
    anchor: Float,
    line: @Composable (Entry.Line, Int, MutableLongState, String?, Boolean) -> Unit
) {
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
    // Saat pengguna menggeser daftar, efek jarak (blur/redup) dilepas supaya semua baris terbaca.
    var browsing by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) browsing = true else {
            delay(2500)
            browsing = false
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
            val top = (state.layoutInfo.viewportSize.height * anchor).toInt()
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
            if (item == null) {
                state.scrollToItem(active, -top)
                continue
            }
            val delta = (item.offset - top).toFloat()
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
                    is Entry.Line -> line(entry, abs(index - active), clock, videoId, browsing)
                    is Entry.Gap -> GapItem(entry, index == active, clock, videoId, align)
                }
            }
        }
        CreditLine(lyrics)
    }
}

// Teks satu baris: kata digambar satu per satu; kata yang sudah dinyanyikan makin terang.
@Composable
private fun SungText(
    line: Entry.Line,
    clock: MutableLongState,
    videoId: String?,
    textAlign: TextAlign,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    activeBase: Float,
    restAlpha: () -> Float,
    glow: () -> Float
) {
    val spans = remember(line.text) { wordSpans(line.text) }
    var layout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    var rects by remember(line.text) { mutableStateOf<List<Rect>>(emptyList()) }
    Text(
        line.text,
        color = Color.Transparent,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = FontWeight.Bold,
        textAlign = textAlign,
        modifier = Modifier.fillMaxWidth().drawWithContent {
            val result = layout ?: return@drawWithContent
            val rest = restAlpha().coerceIn(0f, 1f)
            val g = glow().coerceIn(0f, 1f)
            // Baris tidak aktif: digambar utuh, tanpa membaca jam (tidak digambar ulang tiap frame).
            if (g <= 0.001f || rects.size != spans.size) {
                drawText(result, color = color.copy(alpha = rest))
                return@drawWithContent
            }
            val now = (clock.longValue + LEAD_MS - LyricsOffset.of(videoId)).toFloat()
            val start = line.start.toFloat()
            val dur = (line.end - line.start).coerceAtLeast(1).toFloat()
            val pad = 3.dp.toPx()
            val base = rest * (1f - g) + activeBase * g
            spans.forEachIndexed { i, word ->
                val wordStart = start + dur * word.from
                val wordEnd = start + dur * word.to
                val sung = ((now - wordStart) / (wordEnd - wordStart).coerceAtLeast(1f)).coerceIn(0f, 1f)
                val alpha = (base + (1f - base) * sung * g).coerceIn(0f, 1f)
                val r = rects[i]
                clipRect(r.left - pad, r.top, r.right + pad, r.bottom) {
                    drawText(result, color = color.copy(alpha = alpha))
                }
            }
        },
        onTextLayout = { result ->
            layout = result
            rects = spans.map { result.getPathForRange(it.start, it.end).getBounds() }
        }
    )
}

// ---- Focus: baris aktif tajam dan besar, baris lain mengecil, meredup, dan buram menurut jarak ----
@Composable
internal fun FocusList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    StyledLyricsList(lyrics, entries, align, 0.3f) { line, dist, clock, videoId, browsing ->
        FocusLine(line, dist, clock, videoId, align, browsing)
    }
}

@Composable
private fun FocusLine(
    line: Entry.Line,
    dist: Int,
    clock: MutableLongState,
    videoId: String?,
    align: Int,
    browsing: Boolean
) {
    val isActive = dist == 0
    val scale by animateFloatAsState(
        if (isActive) 1f else 0.9f - 0.02f * minOf(dist, 3),
        spring(dampingRatio = 0.85f, stiffness = if (isActive) 170f else 100f),
        label = "focusScale"
    )
    val glow by animateFloatAsState(
        if (isActive) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = if (isActive) 170f else 80f),
        label = "focusGlow"
    )
    val rest by animateFloatAsState(
        when {
            isActive -> 1f
            browsing -> 0.7f
            dist == 1 -> 0.55f
            dist == 2 -> 0.38f
            else -> 0.26f
        },
        spring(dampingRatio = 1f, stiffness = 90f),
        label = "focusRest"
    )
    val blurR by animateFloatAsState(
        when {
            isActive || browsing -> 0f
            dist == 1 -> 1.5f
            dist == 2 -> 3f
            else -> 5f
        },
        spring(dampingRatio = 1f, stiffness = 90f),
        label = "focusBlur"
    )
    val origin = TransformOrigin(when (align) { 1 -> 0.5f; 2 -> 1f; else -> 0f }, 0.5f)
    val textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            // Blur hanya berlaku di Android 12 ke atas; di bawahnya diabaikan dan hanya meredup.
            .then(if (blurR > 0.05f) Modifier.blur(blurR.dp, BlurredEdgeTreatment.Unbounded) else Modifier)
            .clickable { NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0)) }
            .padding(vertical = 8.dp)
    ) {
        SungText(
            line, clock, videoId, textAlign, Color.White, 28.sp, 34.sp,
            activeBase = 0.5f, restAlpha = { rest }, glow = { glow }
        )
    }
}

// ---- Card: tiap baris berupa kartu; kartu aktif solid dan sedikit naik ----
@Composable
internal fun CardList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    StyledLyricsList(lyrics, entries, align, 0.25f) { line, dist, clock, videoId, _ ->
        CardLine(line, dist, clock, videoId, align)
    }
}

@Composable
private fun CardLine(
    line: Entry.Line,
    dist: Int,
    clock: MutableLongState,
    videoId: String?,
    align: Int
) {
    val isActive = dist == 0
    val brutal = LocalBrutal.current
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val scale by animateFloatAsState(
        if (isActive) 1f else 0.95f,
        spring(dampingRatio = 0.85f, stiffness = if (isActive) 170f else 100f),
        label = "cardScale"
    )
    val glow by animateFloatAsState(
        if (isActive) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = if (isActive) 170f else 80f),
        label = "cardGlow"
    )
    val fill by animateColorAsState(
        when {
            isActive && brutal -> scheme.primary
            isActive -> Color.White.copy(alpha = 0.22f)
            brutal -> Color.Black.copy(alpha = 0.45f)
            else -> Color.White.copy(alpha = 0.08f)
        },
        label = "cardFill"
    )
    val textColor by animateColorAsState(
        if (isActive && brutal) scheme.onPrimary else Color.White,
        label = "cardText"
    )
    val origin = TransformOrigin(when (align) { 1 -> 0.5f; 2 -> 1f; else -> 0f }, 0.5f)
    val textAlign = when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }
    Box(
        Modifier.fillMaxWidth()
            .padding(end = if (brutal) 4.dp else 0.dp, top = 5.dp, bottom = if (brutal) 9.dp else 5.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .brutal(shape)
            .clip(shape)
            .background(fill)
            .clickable { NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0)) }
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        SungText(
            line, clock, videoId, textAlign, textColor, 22.sp, 28.sp,
            activeBase = 0.6f, restAlpha = { 0.78f }, glow = { glow }
        )
    }
}
