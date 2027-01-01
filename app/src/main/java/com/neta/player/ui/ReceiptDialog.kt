package com.neta.player.ui

import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.neta.player.data.Receipt
import com.neta.player.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
internal fun ReceiptDialog(name: String, tracks: List<Track>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(name) }
    var code by remember { mutableIntStateOf(Receipt.QR) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(title, code, tracks) {
        image = null
        delay(250)
        image = withContext(Dispatchers.Default) { runCatching { Receipt.render(title, tracks, code) }.getOrNull() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receipt poster") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it.take(40) },
                    label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(code == Receipt.QR, { code = Receipt.QR })
                    Text("QR: playlist")
                    Spacer(Modifier.width(12.dp))
                    RadioButton(code == Receipt.BAR, { code = Receipt.BAR })
                    Text("Barcode: 1st song")
                }
                Box(Modifier.height(340.dp).aspectRatio(9f / 16f), contentAlignment = Alignment.Center) {
                    val shown = image
                    if (shown == null) CircularProgressIndicator()
                    else Image(shown.asImageBitmap(), "Receipt preview", Modifier.fillMaxSize())
                }
            }
        },
        confirmButton = {
            Row {
                if (Build.VERSION.SDK_INT >= 29) TextButton(
                    enabled = image != null,
                    onClick = {
                        image?.let {
                            val ok = Receipt.save(context, it)
                            Toast.makeText(context, if (ok) "Saved to Pictures/NETA" else "Could not save", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text("Save") }
                TextButton(
                    enabled = image != null,
                    onClick = { image?.let { runCatching { Receipt.share(context, it) } } }
                ) { Text("Share") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
