package com.neta.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.playback.NetaPlayer
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// Pitch & speed untuk lagu yang sedang diputar. Tidak disimpan: kembali normal saat lagu berganti.
@Composable
fun SpeedSheet(onDismiss: () -> Unit) {
    // Slider hanya mengubah tampilan; nilai dikirim ke pemutar sekali, setelah berhenti digeser.
    var speed by remember { mutableFloatStateOf(NetaPlayer.speedState.floatValue) }
    var pitch by remember { mutableIntStateOf(NetaPlayer.pitchState.intValue) }
    LaunchedEffect(speed, pitch) {
        delay(350)
        if (speed != NetaPlayer.speedState.floatValue || pitch != NetaPlayer.pitchState.intValue) {
            NetaPlayer.setSpeedPitch(speed, pitch)
        }
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxWidth(0.94f)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Pitch & speed", style = MaterialTheme.typography.titleLarge)
            Text(
                "Applies to the song that is playing now and resets when the song changes.",
                style = MaterialTheme.typography.bodySmall,
                color = muted
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Speed", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("%.2fx".format(speed), color = muted)
            }
            Slider(
                value = speed,
                onValueChange = { speed = (it * 20f).roundToInt() / 20f },
                valueRange = 0.5f..2f,
                steps = 29
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Pitch", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${if (pitch > 0) "+" else ""}$pitch semitones", color = muted)
            }
            Slider(
                value = pitch.toFloat(),
                onValueChange = { pitch = it.roundToInt() },
                valueRange = -6f..6f,
                steps = 11
            )
            Row {
                TextButton(onClick = {
                    speed = 1f
                    pitch = 0
                    NetaPlayer.setSpeedPitch(1f, 0)
                }) { Text("Reset") }
                Text("", Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("Done") }
            }
        }
    }
}
