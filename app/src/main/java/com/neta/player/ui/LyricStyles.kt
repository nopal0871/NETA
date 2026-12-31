package com.neta.player.ui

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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

// Gaya Focus, Stage, dan Bounce. Baris aktif dikunci di tengah daftar.

@Composable
internal fun StyledLyricsList(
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
    val density = LocalDensity.current
    var viewH by remember { mutableIntStateOf(0) }
    val active by remember(entries, videoId) {
        derivedStateOf {
            val now = clock.longValue + LEAD_MS - LyricsOffset.of(videoId)
            entries.indexOfLast { it.start <= now }
        }
    }
    // Saat pengguna menggeser daftar, efek jarak dilepas supaya semua baris terbaca.
    var browsing by remember { mutableStateOf(false) }
    LaunchedEffect(dragged) {
        if (dragged) browsing = true else {
            delay(2500)
            browsing = false
        }
    }

    // Mengikuti baris aktif terus-menerus: tata letak yang bergeser (padding, ruang jeda, ukuran)
    // selalu dikoreksi. Gulir manual ditunda sampai 2,5 dtk setelah dilepas.
    LaunchedEffect(Unit) {
        // Baris aktif dibawa ke tengah terus-menerus. Di awal lagu baris pertama tetap di atas
        // (daftar tak bisa digulir lebih atas); di akhir lagu ruang kosong bawah menjaganya di tengah.
        var last = 0L
        while (true) {
            val frame = withFrameNanos { it }
            val dt = if (last == 0L) 0.016f else ((frame - last) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
            last = frame
            val idx = active
            val h = state.layoutInfo.viewportSize.height
            if (idx < 0 || dragged || browsing || h == 0 || viewH == 0) continue
            // item.offset diukur dari setelah padding atas, jadi tengah = separuh tinggi - padding atas.
            val target = (h * anchor).toInt() - state.layoutInfo.beforeContentPadding
            val item = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }
            if (item == null) {
                state.scrollToItem(idx, -target)
                continue
            }
            val delta = (item.offset + item.size / 2 - target).toFloat()
            if (abs(delta) >= 1f) state.scrollBy(delta * (1f - exp(-dt / 0.16f)))
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            state = state,
            modifier = Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewH = it.height },
            // Ruang kosong di atas dan bawah seukuran separuh layar: baris pertama dan terakhir pun bisa di tengah.
            contentPadding = PaddingValues(
                start = 24.dp,
                end = 24.dp,
                top = 24.dp,
                bottom = with(density) { (viewH * (1f - anchor)).toDp() }
            )
        ) {
            itemsIndexed(entries) { index, entry ->
                when (entry) {
                    is Entry.Line -> Column {
                        line(entry, abs(index - active), clock, videoId, browsing)
                        // Gaya Reveal tidak boleh membocorkan baris yang belum dinyanyikan.
                        if (com.neta.player.data.UiPrefs.lyricsStyle != 1 || index <= active || browsing) {
                            Translated(entry.text, align, index == active)
                        }
                    }
                    is Entry.Gap -> GapItem(entry, index == active, clock, videoId, align)
                }
            }
        }
        CreditLine(lyrics)
    }
}

// Teks satu baris: kata digambar satu per satu; kata yang sudah dinyanyikan makin terang.
// liftDp > 0: tiap kata naik sedikit saat dinyanyikan (Bounce).
@Composable
private fun SungText(
    line: Entry.Line,
    clock: MutableLongState,
    videoId: String?,
    textAlign: TextAlign,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    activeBase: Float,
    liftDp: Float,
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
                if (rest > 0.001f) drawText(result, color = Color.White.copy(alpha = rest))
                return@drawWithContent
            }
            val now = (clock.longValue + LEAD_MS - LyricsOffset.of(videoId)).toFloat()
            val start = line.start.toFloat()
            val dur = (line.end - line.start).coerceAtLeast(1).toFloat()
            val pad = 3.dp.toPx()
            val lift = liftDp.dp.toPx()
            val base = rest * (1f - g) + activeBase * g
            spans.forEachIndexed { i, word ->
                val wordStart = start + dur * word.from
                val wordEnd = start + dur * word.to
                val wordDur = (wordEnd - wordStart).coerceAtLeast(1f)
                val sung = ((now - wordStart) / wordDur).coerceIn(0f, 1f)
                val alpha = (base + (1f - base) * sung * g).coerceIn(0f, 1f)
                val hop = ((now - wordStart) / (wordDur + 250f)).coerceIn(0f, 1f)
                val dy = if (lift > 0f) -lift * sin(PI.toFloat() * hop) * g else 0f
                val r = rects[i]
                translate(top = dy) {
                    clipRect(r.left - pad, r.top - lift, r.right + pad, r.bottom) {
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

private fun originOf(align: Int) = TransformOrigin(
    when (align) { 1 -> 0.5f; 2 -> 1f; else -> 0f }, 0.5f
)

private fun textAlignOf(align: Int) =
    when (align) { 1 -> TextAlign.Center; 2 -> TextAlign.End; else -> TextAlign.Start }

// ---- Focus: baris aktif besar dan terang; baris lain mengecil dan meredup menurut jarak ----
@Composable
internal fun FocusList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    StyledLyricsList(lyrics, entries, align, 0.5f) { line, dist, clock, videoId, browsing ->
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
    val origin = originOf(align)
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
        SungText(
            line, clock, videoId, textAlignOf(align), 28.sp, 34.sp,
            activeBase = 0.5f, liftDp = 0f, restAlpha = { rest }, glow = { glow }
        )
    }
}

// ---- Stage: hanya tiga baris yang tampil (sebelumnya, aktif, berikutnya) ----
@Composable
internal fun StageList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    StyledLyricsList(lyrics, entries, align, 0.5f) { line, dist, clock, videoId, browsing ->
        StageLine(line, dist, clock, videoId, align, browsing)
    }
}

@Composable
private fun StageLine(
    line: Entry.Line,
    dist: Int,
    clock: MutableLongState,
    videoId: String?,
    align: Int,
    browsing: Boolean
) {
    val isActive = dist == 0
    val visible = isActive || browsing || dist == 1
    val scale by animateFloatAsState(
        if (isActive || browsing) 1f else 0.78f,
        spring(dampingRatio = 0.85f, stiffness = if (isActive) 170f else 100f),
        label = "stageScale"
    )
    val glow by animateFloatAsState(
        if (isActive) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = if (isActive) 170f else 80f),
        label = "stageGlow"
    )
    val rest by animateFloatAsState(
        when {
            isActive -> 1f
            browsing -> 0.7f
            dist == 1 -> 0.4f
            else -> 0f
        },
        spring(dampingRatio = 1f, stiffness = 90f),
        label = "stageRest"
    )
    val origin = originOf(align)
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .clickable(enabled = visible) {
                NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0))
            }
            .padding(vertical = 10.dp)
    ) {
        SungText(
            line, clock, videoId, textAlignOf(align), 30.sp, 36.sp,
            activeBase = 0.5f, liftDp = 0f, restAlpha = { rest }, glow = { glow }
        )
    }
}

// ---- Bounce: tiap kata naik sedikit saat dinyanyikan ----
@Composable
internal fun BounceList(lyrics: Lyrics, entries: List<Entry>, align: Int) {
    StyledLyricsList(lyrics, entries, align, 0.5f) { line, dist, clock, videoId, browsing ->
        BounceLine(line, dist, clock, videoId, align, browsing)
    }
}

@Composable
private fun BounceLine(
    line: Entry.Line,
    dist: Int,
    clock: MutableLongState,
    videoId: String?,
    align: Int,
    browsing: Boolean
) {
    val isActive = dist == 0
    val scale by animateFloatAsState(
        if (isActive) 1f else 0.92f,
        spring(dampingRatio = 0.85f, stiffness = if (isActive) 170f else 100f),
        label = "bounceScale"
    )
    val glow by animateFloatAsState(
        if (isActive) 1f else 0f,
        spring(dampingRatio = 1f, stiffness = if (isActive) 170f else 80f),
        label = "bounceGlow"
    )
    val rest by animateFloatAsState(
        if (isActive) 1f else if (browsing) 0.7f else 0.45f,
        spring(dampingRatio = 1f, stiffness = 90f),
        label = "bounceRest"
    )
    val origin = originOf(align)
    Box(
        Modifier.fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
            }
            .clickable { NetaPlayer.seekTo((line.start + LyricsOffset.of(videoId)).coerceAtLeast(0)) }
            .padding(vertical = 12.dp)
    ) {
        SungText(
            line, clock, videoId, textAlignOf(align), 28.sp, 34.sp,
            activeBase = 0.45f, liftDp = 7f, restAlpha = { rest }, glow = { glow }
        )
    }
}
