package com.neta.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.data.Track
import com.neta.player.data.UiPrefs
import com.neta.player.playback.FadeCurve
import com.neta.player.playback.NetaPlayer
import com.neta.player.playback.Waveform
import com.neta.player.playback.WaveformFull

private val BoxBlue = Color(0xFF3B82F6)
private val CurveYellow = Color(0xFFFFD54F)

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
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val soft = Color.White.copy(alpha = 0.65f)
    val items = NetaPlayer.items
    val idx = items.indexOfFirst { it.videoId == track.videoId }
    val next = if (idx >= 0) items.getOrNull(idx + 1) else null
    val nextId = next?.videoId
    val curDur = NetaPlayer.duration().takeIf { it > 0 } ?: parseMs(track.duration)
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

    Column(
        Modifier.verticalScroll(rememberScrollState()).heightIn(max = 700.dp).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (UiPrefs.crossfadeStyle != 2) {
            Text("Crossfade", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Choose \"Curve crossfade\" in Settings > Crossfade to edit the curve and timing here.",
                style = MaterialTheme.typography.bodyMedium,
                color = soft
            )
        } else if (next == null) {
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

            SongLine(track, curDur)
            WaveRow(
                curWave, curDur, outMs - fadeSec * 500f, fadeSec * 1000L, true, UiPrefs.crossfadeCurve,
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
            WaveRow(
                nxtWave, nextDur, inMs + fadeSec * 500f, fadeSec * 1000L, false, UiPrefs.crossfadeCurve,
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
                        if (existing != null) "Applies to the next transition only"
                        else "Default: end of song, next song starts at 0:00",
                        style = MaterialTheme.typography.bodySmall,
                        color = soft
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
                "Drag a waveform to move it under the box. Drag or tap the pill to change the fade length." +
                    if (curReal && nxtReal) "" else " Waveforms are approximate until both songs are downloaded.",
                style = MaterialTheme.typography.bodySmall,
                color = soft
            )

            Text("Curve", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FadeCurve.names.forEachIndexed { id, name ->
                Row(
                    Modifier.fillMaxWidth().clickable { UiPrefs.chooseCrossfadeCurve(id) }.padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = UiPrefs.crossfadeCurve == id, onClick = null)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        Text(FadeCurve.details[id], style = MaterialTheme.typography.bodySmall, color = soft)
                    }
                }
            }
        }
    }
}

// Satu baris gelombang: lagu bergeser di bawah kotak biru tetap di tengah (lebar kotak = lama fade).
@Composable
private fun WaveRow(
    wave: FloatArray,
    totalMs: Long,
    centerMs: Float,
    fadeMs: Long,
    isOut: Boolean,
    preset: Int,
    modifier: Modifier
) {
    Canvas(modifier.fillMaxWidth().height(130.dp)) {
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
            val g = if (isOut) FadeCurve.outGain(preset, t) else FadeCurve.inGain(preset, t)
            val x = boxL + boxW * t
            val y = h * 0.08f + h * 0.84f * (1f - g)
            if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, CurveYellow, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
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
