package com.neta.player.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.data.Track
import com.neta.player.data.UiPrefs
import com.neta.player.playback.FadeCurve
import com.neta.player.playback.NetaPlayer
import com.neta.player.playback.Waveform
import com.neta.player.playback.WaveformFull
import kotlinx.coroutines.delay

private val BoxBlue = Color(0xFF3B82F6)
private val CurveYellow = Color(0xFFFFD54F)
private val PlayRed = Color(0xFFFF5252)

// Sheet lebar penuh untuk editor crossfade (dibuka dari menu ···).
@Composable
internal fun CrossfadeSheet(track: Track, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF0E0E10),
            contentColor = Color.White
        ) {
            CrossfadePanel(track)
        }
    }
}

private fun approxWave(id: String, durMs: Long): FloatArray =
    Waveform.decorative(id, ((durMs / 1000L).toInt() * WaveformFull.PER_SEC).coerceIn(20, 4000))

@Composable
internal fun CrossfadePanel(track: Track) {
    val soft = Color.White.copy(alpha = 0.65f)
    val items = NetaPlayer.items
    // Ikuti lagu yang sedang diputar; berganti hanya setelah fade selesai.
    var playingId by remember { mutableStateOf(NetaPlayer.current?.videoId ?: track.videoId) }
    LaunchedEffect(Unit) {
        while (true) {
            if (!NetaPlayer.isCrossfading()) {
                val id = NetaPlayer.current?.videoId
                if (id != null && id != playingId) playingId = id
            }
            delay(250)
        }
    }
    val playing = items.firstOrNull { it.videoId == playingId } ?: track
    val cfg = LocalConfiguration.current
    val maxH = (cfg.screenHeightDp * 0.92f).dp
    val free = cfg.screenHeightDp * 0.92f - 500f
    val curveH = (free * 0.38f).coerceIn(90f, 160f)
    val waveH = ((free - curveH) / 2f).coerceIn(48f, 120f).dp
    var fadeT by remember { mutableStateOf<Float?>(null) }

    Column(
        Modifier.heightIn(max = maxH).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (UiPrefs.crossfadeStyle != 2) {
            Text("Crossfade", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Choose \"Curve crossfade\" in Settings > Crossfade to edit the curve and timing here.",
                style = MaterialTheme.typography.bodyMedium,
                color = soft
            )
        } else {
            AnimatedContent(
                targetState = playing,
                contentKey = { it.videoId },
                transitionSpec = {
                    (slideInVertically(initialOffsetY = { it / 2 }) + fadeIn()) togetherWith
                        (slideOutVertically(targetOffsetY = { -it / 2 }) + fadeOut())
                },
                label = "crossfadeEditor"
            ) { t ->
                CrossfadeEditor(t, soft, waveH) { fadeT = it }
            }
            CurvePicker(soft, curveH.dp, fadeT)
        }
    }
}

@Composable
private fun CrossfadeEditor(track: Track, soft: Color, waveH: Dp, onFade: (Float?) -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val items = NetaPlayer.items
    val idx = items.indexOfFirst { it.videoId == track.videoId }
    val next = if (idx >= 0) items.getOrNull(idx + 1) else null
    val nextId = next?.videoId
    val curDur = remember(track.videoId) {
        (if (NetaPlayer.current?.videoId == track.videoId) NetaPlayer.duration() else 0L)
            .takeIf { it > 0 } ?: parseMs(track.duration)
    }
    val nextDur = parseMs(next?.duration)
    val existing = NetaPlayer.nextTransition?.takeIf { it.fromId == track.videoId && it.toId == nextId }
    var outMs by remember(track.videoId, nextId) { mutableStateOf(existing?.outMs ?: curDur) }
    var inMs by remember(track.videoId, nextId) { mutableStateOf(existing?.inMs ?: 0L) }
    var fadeSec by remember(track.videoId, nextId) { mutableStateOf(((existing?.fadeMs ?: 10_000L) / 1000L).toInt()) }

    var curWave by remember(track.videoId, curDur) { mutableStateOf(approxWave(track.videoId, curDur)) }
    var curReal by remember(track.videoId) { mutableStateOf(false) }
    var nxtWave by remember(nextId, nextDur) { mutableStateOf(approxWave(nextId ?: "", nextDur)) }
    var nxtReal by remember(nextId) { mutableStateOf(false) }
    LaunchedEffect(track.videoId) {
        val w = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { WaveformFull.load(context, track) }
        if (w != null) {
            curWave = w
            curReal = true
        }
    }
    LaunchedEffect(nextId) {
        if (next != null) {
            val w = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { WaveformFull.load(context, next) }
            if (w != null) {
                nxtWave = w
                nxtReal = true
            }
        }
    }

    var nowMs by remember { mutableStateOf(0L) }
    var nowId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = NetaPlayer.position().toLong()
            nowId = NetaPlayer.current?.videoId
            delay(100)
        }
    }

    val curve = UiPrefs.crossfadeCurve
    val bezier = UiPrefs.crossfadeBezier

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (next == null) {
            SideEffect { onFade(null) }
            Text("Crossfade", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("There is no next song in the queue.", style = MaterialTheme.typography.bodyMedium, color = soft)
        } else {
            fun clampOut(v: Long): Long {
                val lo = minOf(curDur, fadeSec * 1000L + 2_000L)
                return v.coerceIn(lo, maxOf(lo, curDur))
            }
            fun clampIn(v: Long): Long = v.coerceIn(0L, maxOf(0L, nextDur - fadeSec * 1000L - 2_000L))
            val commit: () -> Unit = {
                NetaPlayer.setNextTransition(track.videoId, next.videoId, outMs, inMs, fadeSec * 1000L)
            }
            fun setFade(v: Int) {
                val nv = v.coerceIn(2, 30)
                if (nv != fadeSec) {
                    fadeSec = nv
                    outMs = clampOut(outMs)
                    inMs = clampIn(inMs)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }

            val fadeMs = fadeSec * 1000L
            val fadeStart = outMs - fadeMs
            val onNext = nowId == next.videoId
            val onThis = nowId == track.videoId
            val posA: Long? = if (onNext) fadeStart + (nowMs - inMs) else if (onThis) nowMs else null
            val posB: Long? = if (onNext) nowMs else if (onThis && nowMs >= fadeStart) inMs + (nowMs - fadeStart) else null
            val phase = when {
                posA == null -> ""
                onNext || posA >= outMs -> "Finishing the fade\u2026"
                posA >= fadeStart -> "Fading \u00B7 ${((outMs - posA) / 1000L).coerceAtLeast(0L)} s left"
                else -> "Fade starts in ${fmtMs(fadeStart - posA)}"
            }
            val ft: Float? = if (posA != null && posA >= fadeStart) ((posA - fadeStart).toFloat() / fadeMs).coerceIn(0f, 1f) else null
            SideEffect { onFade(ft) }

            SongLine(track, curDur)
            WaveRow(
                curWave, curDur, outMs - fadeSec * 500f, fadeMs, true, curve, bezier, waveH, posA,
                Modifier.pointerInput(curDur) {
                    detectHorizontalDragGestures(onDragEnd = { commit() }, onDragCancel = { commit() }) { change, dx ->
                        change.consume()
                        val pxPerMs = size.width / maxOf(fadeSec * 1500f, 12_000f)
                        var v = outMs - (dx / pxPerMs).toLong()
                        if (curDur - v < 1_500L) v = curDur
                        v = clampOut(v)
                        if (v / 1000L != outMs / 1000L) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        outMs = v
                    }
                }
            )
            OverviewBar(curWave, curDur, outMs - fadeMs, outMs, posA, onSeek = { center ->
                var v = center + fadeSec * 500L
                if (curDur - v < 3_000L) v = curDur
                outMs = clampOut(v)
            }, onCommit = commit)

            WaveRow(
                nxtWave, nextDur, inMs + fadeSec * 500f, fadeMs, false, curve, bezier, waveH, posB,
                Modifier.pointerInput(nextDur) {
                    detectHorizontalDragGestures(onDragEnd = { commit() }, onDragCancel = { commit() }) { change, dx ->
                        change.consume()
                        val pxPerMs = size.width / maxOf(fadeSec * 1500f, 12_000f)
                        var v = inMs - (dx / pxPerMs).toLong()
                        if (v < 1_500L) v = 0L
                        v = clampIn(v)
                        if (v / 1000L != inMs / 1000L) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        inMs = v
                    }
                }
            )
            OverviewBar(nxtWave, nextDur, inMs, inMs + fadeMs, posB, onSeek = { center ->
                var v = center - fadeSec * 500L
                if (v < 3_000L) v = 0L
                inMs = clampIn(v)
            }, onCommit = commit)

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF2A2A2D))
                        .pointerInput(curDur, nextDur) {
                            detectTapGestures {
                                val steps = listOf(5, 10, 15, 20, 30)
                                setFade(steps.firstOrNull { it > fadeSec } ?: steps.first())
                                commit()
                            }
                        }
                        .pointerInput(curDur, nextDur) {
                            var acc = 0f
                            detectHorizontalDragGestures(
                                onDragEnd = { acc = 0f; commit() },
                                onDragCancel = { acc = 0f; commit() }
                            ) { change, dx ->
                                change.consume()
                                acc += dx
                                val stepPx = 22.dp.toPx()
                                val steps = (acc / stepPx).toInt()
                                if (steps != 0) {
                                    acc -= steps * stepPx
                                    setFade(fadeSec + steps)
                                }
                            }
                        }
                        .padding(horizontal = 26.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("\u2039", style = MaterialTheme.typography.titleMedium, color = soft)
                    Spacer(Modifier.width(14.dp))
                    Text("$fadeSec s", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(14.dp))
                    Text("\u203A", style = MaterialTheme.typography.titleMedium, color = soft)
                }
            }
            SongLine(next, nextDur)

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Out ${fmtMs(outMs)} \u00B7 In ${fmtMs(inMs)} \u00B7 Fade $fadeSec s",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (phase.isNotEmpty()) phase
                        else if (existing != null) "Applies to the next transition only"
                        else "Default: end of song, next song starts at 0:00",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (phase.isNotEmpty()) CurveYellow else soft
                    )
                }
                TextButton(onClick = {
                    NetaPlayer.clearNextTransition()
                    outMs = curDur
                    inMs = 0L
                    fadeSec = 10
                }) { Text("Reset") }
            }
            Text(
                "Drag a waveform to fine-tune; tap or drag the thin bar to jump. Drag or tap the pill for the fade length." +
                    if (curReal && nxtReal) "" else " Waveforms are approximate until both songs are downloaded.",
                style = MaterialTheme.typography.bodySmall,
                color = soft
            )
        }
    }
}// Satu baris gelombang: lagu bergeser di bawah kotak biru tetap di tengah (lebar kotak = lama fade).
@Composable
private fun WaveRow(
    wave: FloatArray,
    totalMs: Long,
    centerMs: Float,
    fadeMs: Long,
    isOut: Boolean,
    preset: Int,
    bezier: FadeCurve.Bezier,
    height: Dp,
    playMs: Long?,
    modifier: Modifier
) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        val visibleMs = maxOf(fadeMs * 1.5f, 12_000f)
        val pxPerMs = w / visibleMs
        val boxW = fadeMs * pxPerMs
        val boxL = (w - boxW) / 2f
        val boxR = boxL + boxW

        drawRect(Color(0xFF1E1E21), Offset(boxL, 0f), Size(boxW, h))

        if (wave.isNotEmpty() && totalMs > 0L) {
            val n = wave.size
            val barMs = totalMs.toFloat() / n
            val first = maxOf(0, ((centerMs - visibleMs / 2f) / barMs).toInt() - 1)
            val last = minOf(n - 1, ((centerMs + visibleMs / 2f) / barMs).toInt() + 1)
            val stroke = maxOf(1.5f, barMs * pxPerMs * 0.55f)
            for (i in first..last) {
                val x = w / 2f + (i * barMs + barMs / 2f - centerMs) * pxPerMs
                val bh = wave[i] * h * 0.62f
                val inBox = x >= boxL && x <= boxR
                val cut = if (isOut) x > boxR else x < boxL
                val a = if (inBox) 0.9f else if (cut) 0.22f else 0.5f
                drawLine(
                    Color.White.copy(alpha = a),
                    Offset(x, h / 2f - bh / 2f),
                    Offset(x, h / 2f + bh / 2f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }

        drawRect(BoxBlue, Offset(boxL, 0f), Size(boxW, h), style = Stroke(width = 2.dp.toPx()))

        val path = Path()
        for (k in 0..48) {
            val t = k / 48f
            val g = if (preset == FadeCurve.CUSTOM) {
                if (isOut) bezier.gain(1f - t) else bezier.gain(t)
            } else {
                if (isOut) FadeCurve.outGain(preset, t) else FadeCurve.inGain(preset, t)
            }
            val x = boxL + boxW * t
            val y = h * 0.08f + h * 0.84f * (1f - g)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, CurveYellow, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

        if (playMs != null) {
            val x = w / 2f + (playMs - centerMs) * pxPerMs
            if (x >= 0f && x <= w) {
                drawLine(PlayRed, Offset(x, 0f), Offset(x, h), strokeWidth = 2.dp.toPx())
                drawCircle(PlayRed, radius = 4.dp.toPx(), center = Offset(x, 4.dp.toPx()))
            } else {
                val left = x < 0f
                val ex = if (left) 8.dp.toPx() else w - 8.dp.toPx()
                val dir = if (left) -1f else 1f
                val tri = Path()
                tri.moveTo(ex + dir * 6.dp.toPx(), h / 2f)
                tri.lineTo(ex - dir * 4.dp.toPx(), h / 2f - 8.dp.toPx())
                tri.lineTo(ex - dir * 4.dp.toPx(), h / 2f + 8.dp.toPx())
                tri.close()
                drawPath(tri, PlayRed)
            }
        }
    }
}

// Ringkasan seluruh lagu: ketuk atau seret untuk melompat jauh; kotak biru = posisi fade.
@Composable
private fun OverviewBar(
    wave: FloatArray,
    totalMs: Long,
    boxStart: Long,
    boxEnd: Long,
    playMs: Long?,
    onSeek: (Long) -> Unit,
    onCommit: () -> Unit
) {
    val seek = rememberUpdatedState(onSeek)
    val commit = rememberUpdatedState(onCommit)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .pointerInput(totalMs) {
                detectTapGestures { off ->
                    if (totalMs > 0L && size.width > 0) {
                        seek.value((off.x.coerceIn(0f, size.width.toFloat()) / size.width * totalMs).toLong())
                        commit.value()
                    }
                }
            }
            .pointerInput(totalMs) {
                detectHorizontalDragGestures(
                    onDragEnd = { commit.value() },
                    onDragCancel = { commit.value() }
                ) { change, _ ->
                    change.consume()
                    if (totalMs > 0L && size.width > 0) {
                        seek.value((change.position.x.coerceIn(0f, size.width.toFloat()) / size.width * totalMs).toLong())
                    }
                }
            }
    ) {
        val w = size.width
        val h = size.height
        if (wave.isNotEmpty() && totalMs > 0L) {
            val step = 3.dp.toPx()
            val count = (w / step).toInt().coerceAtLeast(1)
            for (c in 0 until count) {
                val i0 = c * wave.size / count
                val i1 = maxOf(i0 + 1, (c + 1) * wave.size / count).coerceAtMost(wave.size)
                var m = 0f
                for (i in i0 until i1) if (wave[i] > m) m = wave[i]
                val x = c * step + step / 2f
                val bh = m * h * 0.85f
                drawLine(
                    Color.White.copy(alpha = 0.32f),
                    Offset(x, h / 2f - bh / 2f),
                    Offset(x, h / 2f + bh / 2f),
                    strokeWidth = 1.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
            val bl = boxStart.coerceAtLeast(0L).toFloat() / totalMs * w
            val br = boxEnd.coerceAtMost(totalMs).toFloat() / totalMs * w
            val bw = maxOf(br - bl, 3f)
            drawRect(BoxBlue.copy(alpha = 0.28f), Offset(bl, 0f), Size(bw, h))
            drawRect(BoxBlue, Offset(bl, 0f), Size(bw, h), style = Stroke(width = 1.5.dp.toPx()))
            if (playMs != null) {
                val x = (playMs.toFloat() / totalMs * w).coerceIn(0f, w)
                drawLine(PlayRed, Offset(x, 0f), Offset(x, h), strokeWidth = 2.dp.toPx())
            }
        }
    }
}

@Composable
private fun SongLine(t: Track, durMs: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TrackCover(t.thumbnailUrl, 40.dp, 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                t.artist,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(fmtMs(durMs), style = MaterialTheme.typography.bodyMedium)
    }
}

private fun parseMs(s: String?): Long {
    val parts = s?.split(":")?.mapNotNull { it.trim().toLongOrNull() } ?: return 0L
    if (parts.isEmpty() || parts.size > 3) return 0L
    return parts.fold(0L) { acc, v -> acc * 60 + v } * 1000L
}

private fun fmtMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(sec / 60, sec % 60)
}
