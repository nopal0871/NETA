package com.neta.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neta.player.data.Track
import com.neta.player.data.UiPrefs
import com.neta.player.playback.FadeCurve
import com.neta.player.playback.NetaPlayer
import com.neta.player.playback.Waveform

private val styleNames = listOf("Fade", "Sweep", "Curve crossfade")

// Panel Crossfade di menu ···: pilihan gaya, dan untuk Curve crossfade pratinjau dua lagu + kurva.
@Composable
internal fun CrossfadePanel(track: Track) {
    val context = LocalContext.current
    val soft = Color.White.copy(alpha = 0.7f)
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

    // Gelombang: PERKIRAAN (hiasan) dulu, diganti yang ASLI bila lagunya sudah diunduh dan terbaca.
    var cur by remember(track.videoId) { mutableStateOf(Waveform.decorative(track.videoId, 60)) }
    var curReal by remember(track.videoId) { mutableStateOf(false) }
    var nxt by remember(nextId) { mutableStateOf(Waveform.decorative(nextId ?: "", 40)) }
    var nxtReal by remember(nextId) { mutableStateOf(false) }
    LaunchedEffect(track.videoId) {
        val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Waveform.peaks(context, track, true, 30_000L, 60)
        }
        if (p != null) {
            cur = p
            curReal = true
        }
    }
    LaunchedEffect(nextId) {
        if (next != null) {
            val p = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                Waveform.peaks(context, next, false, 20_000L, 40)
            }
            if (p != null) {
                nxt = p
                nxtReal = true
            }
        }
    }

    Column(
        Modifier.verticalScroll(rememberScrollState()).heightIn(max = 560.dp).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Crossfade", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        styleNames.forEachIndexed { id, name ->
            Row(
                Modifier.fillMaxWidth().clickable { UiPrefs.chooseCrossfadeStyle(id) }.padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(selected = UiPrefs.crossfadeStyle == id, onClick = null)
                Spacer(Modifier.width(10.dp))
                Text(name, style = MaterialTheme.typography.bodyMedium)
            }
        }

        if (UiPrefs.crossfadeStyle == 2 && next != null) {
            SongLine("Now", track, soft)
            SongLine("Next", next, soft)
            Canvas(Modifier.fillMaxWidth().height(110.dp)) {
                val w = size.width
                val h = size.height
                val unit = w / 80f // 80 slot = 40 detik (2 slot per detik)
                val maxBar = h / 2f * 0.9f
                val preset = UiPrefs.crossfadeCurve
                val a = cur
                val b = nxt
                // Lagu sekarang: 30 detik terakhir, slot 0..60 (separuh atas).
                for (i in a.indices) {
                    val bh = a[i] * maxBar
                    drawRect(
                        Color.White.copy(alpha = 0.6f),
                        Offset(unit * i + unit * 0.15f, h * 0.25f - bh / 2f),
                        Size(unit * 0.7f, bh)
                    )
                }
                // Lagu berikutnya: 20 detik pertama, slot 40..80 (separuh bawah).
                for (i in b.indices) {
                    val bh = b[i] * maxBar
                    drawRect(
                        Color(0xFFB39DFF).copy(alpha = 0.7f),
                        Offset(unit * (40 + i) + unit * 0.15f, h * 0.75f - bh / 2f),
                        Size(unit * 0.7f, bh)
                    )
                }
                // Area tumpang tindih: 10 detik (slot 40..60).
                val x0 = unit * 40f
                val bw = unit * 20f
                drawRect(Color(0xFF3B82F6).copy(alpha = 0.22f), Offset(x0, 0f), Size(bw, h))
                drawRect(Color(0xFF3B82F6).copy(alpha = 0.85f), Offset(x0, 0f), Size(bw, h), style = Stroke(width = 2f))
                // Kurva: putih = lagu keluar, kuning = lagu masuk.
                fun curve(f: (Float) -> Float, color: Color) {
                    val p = Path()
                    for (k in 0..40) {
                        val t = k / 40f
                        val x = x0 + bw * t
                        val y = h * 0.06f + h * 0.88f * (1f - f(t))
                        if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                    drawPath(p, color, style = Stroke(width = 3f, cap = StrokeCap.Round))
                }
                curve({ FadeCurve.outGain(preset, it) }, Color.White)
                curve({ FadeCurve.inGain(preset, it) }, Color(0xFFFFD54F))
            }
            Text(
                if (curReal && nxtReal) "Crossfade length: 10 s"
                else "Crossfade length: 10 s \u00B7 waveform is approximate until both songs are downloaded",
                style = MaterialTheme.typography.bodySmall,
                color = soft
            )
            Text("This transition only", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            TimeStepper("End current song at", outMs, 5_000L, minOf(curDur, fadeSec * 1000L + 2_000L), curDur, soft) { outMs = it }
            TimeStepper("Start next song at", inMs, 5_000L, 0L, maxOf(0L, nextDur - fadeSec * 1000L - 2_000L), soft) { inMs = it }
            TimeStepper("Fade length", fadeSec * 1000L, 1_000L, 2_000L, 30_000L, soft) { fadeSec = (it / 1000L).toInt() }
            Row {
                TextButton(onClick = {
                    NetaPlayer.setNextTransition(track.videoId, next.videoId, outMs, inMs, fadeSec * 1000L)
                    android.widget.Toast.makeText(context, "Set for the next transition only", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("Apply") }
                TextButton(onClick = {
                    NetaPlayer.clearNextTransition()
                    outMs = curDur
                    inMs = 0L
                    fadeSec = 10
                }) { Text("Reset") }
            }
            Text(
                if (existing != null) "Set: applies to the next transition only"
                else "Default: end of song, next starts from 0:00",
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
        } else {
            Text("Length: " + UiPrefs.crossfadeSummary(), style = MaterialTheme.typography.bodySmall, color = soft)
        }
    }
}

@Composable
private fun SongLine(label: String, t: Track, soft: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TrackCover(t.thumbnailUrl, 34.dp, 6.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = soft)
            Text(t.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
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

@Composable
private fun TimeStepper(label: String, valueMs: Long, stepMs: Long, minMs: Long, maxMs: Long, soft: Color, onChange: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = soft, modifier = Modifier.weight(1f))
        TextButton(onClick = { onChange((valueMs - stepMs).coerceIn(minMs, maxOf(minMs, maxMs))) }) { Text("\u2212") }
        Text(fmtMs(valueMs), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { onChange((valueMs + stepMs).coerceIn(minMs, maxOf(minMs, maxMs))) }) { Text("+") }
    }
}
