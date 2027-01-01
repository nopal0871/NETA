package com.neta.player.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.neta.player.data.LibraryStore

@Composable
internal fun RenamePlaylistDialog(id: String, current: String, onDone: () -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Playlist name") },
        text = { OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { LibraryStore.renamePlaylist(id, name); onDone() }, enabled = name.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } }
    )
}
