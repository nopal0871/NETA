package com.neta.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.neta.player.data.UiPrefs

@Composable
fun PlaybackScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "\u2190",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.clickable(onClick = onBack).padding(end = 16.dp)
            )
            Text(
                "Playback",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Now Playing style", style = MaterialTheme.typography.titleMedium)
            AlignRow("Cover", UiPrefs.coverStyle == 0) { UiPrefs.chooseCoverStyle(0) }
            AlignRow("CD", UiPrefs.coverStyle == 1) { UiPrefs.chooseCoverStyle(1) }
        }
        SwitchRow(
            "Hide AI songs",
            "Filters known AI artists from search, radio and recommendations. Not every AI song can be detected.",
            UiPrefs.hideAi
        ) { UiPrefs.chooseHideAi(it) }
        SwitchRow(
            "Show best part",
            "A Best part button appears under the title and jumps to the most replayed moment of a song.",
            UiPrefs.showBestPart
        ) { UiPrefs.chooseShowBestPart(it) }
        SwitchRow(
            "Show audio quality",
            "Shows the audio format and bitrate in use, such as Opus \u00B7 160 kbps, in Now Playing.",
            UiPrefs.showQuality
        ) { UiPrefs.chooseShowQuality(it) }
        SwitchRow(
            "Skip intro and outro",
            "Learns from you: skip forward at the start, or press Next near the end, twice on the same song and NETA does it for you.",
            UiPrefs.skipIntroOutro
        ) { UiPrefs.chooseSkipIntroOutro(it) }
        androidx.compose.material3.TextButton(onClick = { com.neta.player.data.SkipMemory.clear() }) {
            Text("Forget learned skips")
        }
        SwitchRow(
            "Skip silence",
            "Cuts silent gaps inside and between songs.",
            UiPrefs.skipSilence
        ) {
            UiPrefs.chooseSkipSilence(it)
            com.neta.player.playback.NetaPlayer.applyPlaybackToggles()
        }
        SwitchRow(
            "Pause when headphones disconnect",
            "Stops the music when wired or Bluetooth headphones are removed.",
            UiPrefs.headsetPause
        ) {
            UiPrefs.chooseHeadsetPause(it)
            com.neta.player.playback.NetaPlayer.applyPlaybackToggles()
        }
        SwitchRow(
            "Resume when reconnected",
            "Continues the song if headphones come back within 10 minutes. Needs the switch above.",
            UiPrefs.headsetResume
        ) { UiPrefs.chooseHeadsetResume(it) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Double-tap skip", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${UiPrefs.skipSec} s", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "Double-tap the left or right side of the cover in Now Playing to go back or forward.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            androidx.compose.material3.Slider(
                value = UiPrefs.skipSec.toFloat(),
                onValueChange = { UiPrefs.chooseSkipSec(Math.round(it)) },
                valueRange = 5f..30f,
                steps = 24
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Lyrics position", style = MaterialTheme.typography.titleMedium)
            AlignRow("Left", UiPrefs.lyricsAlign == 0) { UiPrefs.chooseLyricsAlign(0) }
            AlignRow("Center", UiPrefs.lyricsAlign == 1) { UiPrefs.chooseLyricsAlign(1) }
            AlignRow("Right", UiPrefs.lyricsAlign == 2) { UiPrefs.chooseLyricsAlign(2) }
            Text("Lyrics style", style = MaterialTheme.typography.titleMedium)
            AlignRow("Classic", UiPrefs.lyricsStyle == 0) { UiPrefs.chooseLyricsStyle(0) }
            AlignRow("Reveal", UiPrefs.lyricsStyle == 1) { UiPrefs.chooseLyricsStyle(1) }
            AlignRow("Focus", UiPrefs.lyricsStyle == 2) { UiPrefs.chooseLyricsStyle(2) }
            AlignRow("Stage", UiPrefs.lyricsStyle == 3) { UiPrefs.chooseLyricsStyle(3) }
            AlignRow("Bounce", UiPrefs.lyricsStyle == 4) { UiPrefs.chooseLyricsStyle(4) }
        }
    }
}

@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun AlignRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
