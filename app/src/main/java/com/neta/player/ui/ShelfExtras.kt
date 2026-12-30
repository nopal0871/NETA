package com.neta.player.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.neta.player.data.BookCode
import com.neta.player.data.LibraryStore
import com.neta.player.data.PhotoCard
import com.neta.player.data.Track
import com.neta.player.playback.Beat
import com.neta.player.playback.NetaPlayer
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun shareQr(context: Context, code: Bitmap) {
    val side = code.width * maxOf(1, 1000 / code.width)
    val big = Bitmap.createScaledBitmap(code, side, side, false)
    val file = File(File(context.cacheDir, "share").apply { mkdirs() }, "neta-book.png")
    file.outputStream().use { big.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
    val intent = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData = ClipData.newRawUri("neta", uri)
    context.startActivity(Intent.createChooser(intent, "Share book").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@Composable
internal fun LendDialog(title: String, tracks: List<Track>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val made = remember(title, tracks) {
        BookCode.encode(title, tracks)?.let { BookCode.qr(it.first) to it.second }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lend this book") },
        text = {
            if (made == null) Text("There is nothing in this book to lend")
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    made.first.asImageBitmap(), "QR code", filterQuality = FilterQuality.None,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                )
                Text(
                    if (made.second < tracks.size) "Holds the first ${made.second} of ${tracks.size} songs. Scan it from NETA."
                    else "${made.second} songs. Scan it from NETA.",
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        },
        confirmButton = {
            if (made != null) TextButton(onClick = { runCatching { shareQr(context, made.first) } }) { Text("Share image") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

// Tombol "Scan": kamera atau gambar di galeri, lalu konfirmasi sebelum masuk rak.
@Composable
internal fun ScanButton() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<BookCode.Lent?>(null) }
    var failed by remember { mutableStateOf(false) }

    fun take(text: String?) {
        found = text?.let { BookCode.decode(it) }
        failed = found == null
    }
    val camera = rememberLauncherForActivityResult(ScanContract()) { result ->
        if (result.contents != null) take(result.contents)
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.Default) {
                runCatching { PhotoCard.load(context, uri)?.let { BookCode.read(it) } }.getOrNull()
            }
            take(text)
        }
    }

    TextButton(onClick = { choosing = true }) { Text("Scan") }

    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Borrow a book") },
        text = { Text("Scan a friend's NETA QR code") },
        confirmButton = {
            TextButton(onClick = {
                choosing = false
                camera.launch(
                    ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setPrompt("Point at a NETA book code")
                        .setBeepEnabled(false).setOrientationLocked(false)
                )
            }) { Text("Camera") }
        },
        dismissButton = {
            TextButton(onClick = {
                choosing = false
                gallery.launch("image/*")
            }) { Text("From screenshot") }
        }
    )
    found?.let { book ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text("Add \"${book.name}\"?") },
            text = {
                Text("${book.tracks.size} songs, starting with:\n" +
                    book.tracks.take(3).joinToString("\n") { "• ${it.title} - ${it.artist}" })
            },
            confirmButton = {
                TextButton(onClick = {
                    LibraryStore.addBook(book.name, book.tracks)
                    found = null
                }) { Text("Add to shelf") }
            },
            dismissButton = { TextButton(onClick = { found = null }) { Text("Cancel") } }
        )
    }
    if (failed) AlertDialog(
        onDismissRequest = { failed = false },
        title = { Text("Not a NETA book") },
        text = { Text("No NETA book code was found. Try a sharper or less cropped image.") },
        confirmButton = { TextButton(onClick = { failed = false }) { Text("OK") } }
    )
}

// Rak paling atas berisi pajangan yang dipilih.
@Composable
internal fun Ornaments(plant: Boolean, vinyl: Boolean, lamp: Boolean) {
    var glow by remember { mutableFloatStateOf(0f) }
    var angle by remember { mutableFloatStateOf(0f) }
    DisposableEffect(lamp) {
        Beat.on = lamp
        onDispose { Beat.on = false }
    }
    LaunchedEffect(lamp, vinyl) {
        var average = 0f
        var last = 0L
        while (true) {
            withFrameMillis { now ->
                val step = if (last == 0L) 16L else now - last
                last = now
                val playing = NetaPlayer.isPlaying
                val level = if (playing) Beat.level else 0f
                average += (level - average) * 0.02f
                val pulse = ((level - average * 0.9f) * 6f).coerceIn(0f, 1f)
                glow = maxOf(pulse, glow * 0.88f)
                if (playing) angle = (angle + step * 0.09f) % 360f
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(Color(0xFF2A1D14))) {
        Canvas(Modifier.fillMaxWidth().height(100.dp)) {
            if (plant) drawPlant(Offset(48.dp.toPx(), size.height))
            if (vinyl) drawVinyl(Offset(size.width / 2, size.height - 44.dp.toPx()), angle)
            if (lamp) drawLamp(Offset(size.width - 52.dp.toPx(), size.height), glow)
        }
        Box(
            Modifier.fillMaxWidth().height(14.dp)
                .background(Brush.verticalGradient(listOf(Color(0xFFA77B55), Color(0xFF5A3D28))))
        )
    }
}

private fun DrawScope.drawPlant(base: Offset) {
    val u = 1.dp.toPx()
    for ((i, tilt) in listOf(-60f, -30f, 0f, 32f, 62f).withIndex()) {
        rotate(tilt, Offset(base.x, base.y - 30 * u)) {
            drawOval(
                if (i % 2 == 0) Color(0xFF3F7D4A) else Color(0xFF5A9A5C),
                Offset(base.x - 7 * u, base.y - (if (i == 2) 82 else 72) * u),
                Size(14 * u, 46 * u)
            )
        }
    }
    val pot = Path().apply {
        moveTo(base.x - 20 * u, base.y - 32 * u)
        lineTo(base.x + 20 * u, base.y - 32 * u)
        lineTo(base.x + 14 * u, base.y)
        lineTo(base.x - 14 * u, base.y)
        close()
    }
    drawPath(pot, Color(0xFFB5603C))
}

private fun DrawScope.drawVinyl(center: Offset, angle: Float) {
    val u = 1.dp.toPx()
    drawCircle(Color(0xFF111114), 42 * u, center)
    for (r in intArrayOf(36, 30, 24)) {
        drawCircle(Color(0x33FFFFFF), r * u, center, style = androidx.compose.ui.graphics.drawscope.Stroke(u * 0.6f))
    }
    rotate(angle, center) {
        drawCircle(Color(0xFFC62F3A), 15 * u, center)
        drawCircle(Color.White, 2.5f * u, Offset(center.x + 9 * u, center.y))
    }
    drawCircle(Color(0xFFDDDDDD), 2 * u, center)
}

private fun DrawScope.drawLamp(base: Offset, glow: Float) {
    val u = 1.dp.toPx()
    val head = Offset(base.x, base.y - 58 * u)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFFFFD27A).copy(alpha = 0.25f + 0.6f * glow), Color.Transparent),
            center = head, radius = (44 + 26 * glow) * u
        ),
        (44 + 26 * glow) * u, head
    )
    drawRect(Color(0xFFBFA274), Offset(base.x - 2 * u, base.y - 50 * u), Size(4 * u, 46 * u))
    drawOval(Color(0xFFBFA274), Offset(base.x - 16 * u, base.y - 7 * u), Size(32 * u, 7 * u))
    val shade = Path().apply {
        moveTo(base.x - 14 * u, base.y - 76 * u)
        lineTo(base.x + 14 * u, base.y - 76 * u)
        lineTo(base.x + 24 * u, base.y - 48 * u)
        lineTo(base.x - 24 * u, base.y - 48 * u)
        close()
    }
    drawPath(shade, Color(0xFFE8C98C))
    drawPath(shade, Color.White.copy(alpha = 0.45f * glow))
}
