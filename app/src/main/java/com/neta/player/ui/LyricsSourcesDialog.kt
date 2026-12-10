package com.neta.player.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.neta.player.data.LyricsPrefs

@Composable
private fun SourceRow(label: String, note: String?, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (chosen) "✓" else "",
            modifier = Modifier.width(28.dp),
            color = MaterialTheme.colorScheme.primary
        )
        Text(label, modifier = Modifier.weight(1f))
        if (note != null) {
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
internal fun LyricsSourcesDialog(current: String?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lyrics source") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "Auto picks the best source for each song.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
                SourceRow(
                    "Auto",
                    if (LyricsPrefs.selected == null && current != null) "now: $current" else null,
                    LyricsPrefs.selected == null
                ) {
                    LyricsPrefs.select(null)
                    onDismiss()
                }
                LyricsPrefs.ALL.forEach { name ->
                    SourceRow(name, null, LyricsPrefs.selected == name) {
                        LyricsPrefs.select(name)
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
