package com.neta.player.ui

import android.os.SystemClock
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.delay

// Isi popup menu lagu untuk sleep timer.
// Normal: berhenti tepat saat waktu habis. End of song: saat waktu habis, lagu dihabiskan dulu.
@Composable
internal fun SleepPanel() {
    val context = LocalContext.current
    val soft = Color.White.copy(alpha = 0.7f)
    var step by remember { mutableStateOf(0) }
    var finishSong by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val endsAt = NetaPlayer.sleepEndsAt
    LaunchedEffect(endsAt) {
        while (NetaPlayer.sleepEndsAt > 0L) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    fun done(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        TrackMenu.hide()
    }

    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Sleep timer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

        if (endsAt > 0L || NetaPlayer.sleepAtTrackEnd) {
            val status = if (endsAt > 0L) {
                val left = ((endsAt - now) / 1000).coerceAtLeast(0)
                val time = "%d:%02d".format(left / 60, left % 60)
                if (NetaPlayer.sleepFinishSong) "Timer ends in $time, then the song finishes"
                else "Stops in $time"
            } else "Stops after this song"
            Text(status, style = MaterialTheme.typography.bodyMedium, color = soft)
            TextButton(onClick = {
                NetaPlayer.cancelSleep()
                done("Sleep timer off")
            }) { Text("Turn off") }
        }

        if (step == 0) {
            SleepOption("Normal", "Stop at the exact time") {
                finishSong = false
                step = 1
            }
            SleepOption("End of song", "When time is up, finish the song first") {
                finishSong = true
                step = 1
            }
        } else {
            if (finishSong) {
                SleepOption("Right after this song", null) {
                    NetaPlayer.sleepAtEndOfTrack()
                    done("Music will stop after this song")
                }
            }
            listOf(15, 30, 45, 60, 90).forEach { minutes ->
                SleepOption("$minutes minutes", null) {
                    NetaPlayer.sleepAfter(minutes, finishSong)
                    done(
                        if (finishSong) "Sleep timer: $minutes min, then the song finishes"
                        else "Sleep timer: $minutes minutes"
                    )
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            if (step == 1) TextButton(onClick = { step = 0 }) { Text("Back") }
            TextButton(onClick = { TrackMenu.hide() }) { Text("Close") }
        }
    }
}

@Composable
private fun SleepOption(title: String, hint: String?, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.7f))
        }
    }
}
