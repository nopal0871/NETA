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
