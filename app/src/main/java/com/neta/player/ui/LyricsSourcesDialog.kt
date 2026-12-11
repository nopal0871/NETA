package com.neta.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neta.player.data.Lyrics
import com.neta.player.data.LyricsPrefs
import com.neta.player.data.LyricsRepo
import com.neta.player.playback.NetaPlayer

private enum class Avail { Unknown, Checking, Synced, Plain, None }

@Composable
private fun Mark(symbol: String, tag: String?, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (tag != null) {
            Text(
                tag,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(symbol, color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SourceRow(label: String, note: String?, chosen: Boolean, avail: Avail, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = chosen, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
        Text(
            label,
            modifier = Modifier.weight(1f).alpha(if (avail == Avail.None) 0.5f else 1f)
        )
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        when (avail) {
            Avail.Checking -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Avail.Synced -> Mark("✓", "synced", Color(0xFF4CAF50))
            Avail.Plain -> Mark("✓", "plain", Color(0xFF4CAF50))
            Avail.None -> Mark("✕", null, MaterialTheme.colorScheme.error)
            Avail.Unknown -> {}
        }
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
internal fun LyricsSourcesDialog(current: String?, onDismiss: () -> Unit) {
    val track = NetaPlayer.current
    // Kunci ada = sudah dicek (nilai null = tidak ada lirik); kunci belum ada = masih dicek.
    val results = remember(track?.videoId) { mutableStateMapOf<String, Lyrics?>() }

    LaunchedEffect(track?.videoId) {
        if (track == null) return@LaunchedEffect
        val cached = LyricsRepo.probedFor(track.videoId)
        if (cached != null) {
            results.putAll(cached)
            return@LaunchedEffect
        }
        LyricsRepo.probe(track) { name, found -> results[name] = found }
    }

    fun availOf(name: String): Avail {
        if (track == null) return Avail.Unknown
        if (!results.containsKey(name)) return Avail.Checking
        val found = results[name] ?: return Avail.None
        return if (found.synced) Avail.Synced else Avail.Plain
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lyrics source") },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Auto picks the best source for each song. ✓ means lyrics were found for this song, ✕ means none.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                SourceRow(
                    "Auto",
                    if (LyricsPrefs.selected == null && current != null) "now: $current" else null,
                    LyricsPrefs.selected == null,
                    Avail.Unknown
                ) {
                    LyricsPrefs.select(null)
                    onDismiss()
                }
                LyricsPrefs.ALL.forEach { name ->
                    SourceRow(name, null, LyricsPrefs.selected == name, availOf(name)) {
                        LyricsPrefs.select(name)
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
