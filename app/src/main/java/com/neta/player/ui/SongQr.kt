package com.neta.player.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.neta.player.data.BookCode
import com.neta.player.data.PhotoCard
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SongQrDialog(track: Track, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val code = remember(track.videoId) { runCatching { BookCode.qr(BookCode.encodeSong(track)) }.getOrNull() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(track.title, maxLines = 2) },
        text = {
            if (code == null) Text("Could not make a code for this song")
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    code.asImageBitmap(), "QR code", filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                )
                Text("Scan it from Search in NETA", modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            if (code != null) TextButton(onClick = { runCatching { shareQr(context, code) } }) { Text("Share image") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

// Lagu yang ter-scan langsung diputar, tanpa konfirmasi.
@Composable
internal fun SongScanButtons() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    fun play(text: String?) {
        val track = text?.let { BookCode.decodeSong(it) }
        val bar = text?.let { BookCode.decodeBar(it) }
        when {
            track != null -> NetaPlayer.select(context, track)
            bar != null -> com.neta.player.data.LinkOpen.open(context, "https://youtu.be/$bar")
            text?.let { BookCode.decode(it) } != null ->
                Toast.makeText(context, "Playlist code: use Scan on the Library shelf", Toast.LENGTH_LONG).show()
            else -> Toast.makeText(context, "No NETA song code found", Toast.LENGTH_SHORT).show()
        }
    }
    val camera = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.contents != null) play(result.contents)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            play(withContext(Dispatchers.Default) {
                runCatching { PhotoCard.load(context, uri)?.let { BookCode.read(it) } }.getOrNull()
            })
        }
    }

    Row {
        TextButton(onClick = {
            camera.launch(
                ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE, ScanOptions.CODE_128)
                    .setPrompt("Point at a NETA song code")
                    .setBeepEnabled(false).setOrientationLocked(false)
            )
        }) { Text("Scan code") }
        TextButton(onClick = { gallery.launch("image/*") }) { Text("Code from image") }
    }
}
