package com.neta.player.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.neta.player.data.UiPrefs
import kotlin.math.roundToInt

// Layar pengaturan crossfade: sakelar nyala/mati dan durasi 0-10 detik.
// Menggeser durasi ke 0 tidak mematikan sakelar; hanya pengguna yang bisa mematikannya.
@Composable
internal fun CrossfadeScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val on = UiPrefs.crossfadeOn
    val seconds = UiPrefs.crossfadeSec
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "\u2039",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp)
            )
            Text(
                "Crossfade",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Row(
            Modifier.fillMaxWidth().clickable { UiPrefs.chooseCrossfadeOn(!on) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Crossfade", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Fade songs into each other near the end",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = on, onCheckedChange = null)
        }

        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Duration", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (seconds == 0) "0 s (no overlap)" else "$seconds s",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Slider(
                value = seconds.toFloat(),
                onValueChange = { UiPrefs.chooseCrossfadeSec(it.roundToInt()) },
                valueRange = 0f..10f,
                steps = 9,
                enabled = on
            )
        }

        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Style", style = MaterialTheme.typography.titleMedium)
            listOf(
                0 to ("Fade" to "Volume fades smoothly between songs"),
                1 to ("Sweep" to "The old song dims through a filter as the new one comes in")
            ).forEach { (id, text) ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = on) { UiPrefs.chooseCrossfadeStyle(id) },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(selected = UiPrefs.crossfadeStyle == id, onClick = null, enabled = on)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(text.first, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text.second,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Text(
            "Skipped for the last song in the queue, repeat one and the sleep timer's " +
                "\"End of song\" mode. The next song is fetched a little earlier, " +
                "so it uses a few extra seconds of data.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
