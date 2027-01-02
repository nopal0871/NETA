package com.neta.player.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.neta.player.data.MonthStats
import com.neta.player.data.PlayStats
import com.neta.player.playback.NetaPlayer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

private fun monthName(key: String): String = runCatching {
    SimpleDateFormat("MMMM yyyy", Locale.US).format(SimpleDateFormat("yyyy-MM", Locale.US).parse(key)!!)
}.getOrDefault(key)

private fun listened(seconds: Long): String =
    if (seconds >= 3600) "${seconds / 3600} h ${seconds / 60 % 60} min" else "${seconds / 60} min"

@Composable
fun StatsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val months = remember(PlayStats.version) { PlayStats.months() }
    var index by remember { mutableStateOf(0) }
    val key = months[index.coerceIn(0, months.lastIndex)]
    val stats = remember(key, PlayStats.version) { PlayStats.month(key) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val ink = MaterialTheme.colorScheme.onBackground

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(bottom = 210.dp)
    ) {
        item {
            TextButton(onClick = onBack) { Text("‹  Back") }
            Text("Monthly stats", style = MaterialTheme.typography.headlineMedium, color = ink)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { index++ }, enabled = index < months.lastIndex) { Text("‹") }
                Text(monthName(key), Modifier.weight(1f), color = ink, style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { index-- }, enabled = index > 0) { Text("›") }
            }
            Text(listened(stats.seconds), style = MaterialTheme.typography.displaySmall, color = ink)
            Text("${stats.plays} plays · ${stats.unique} different songs", color = muted)
            if (stats.plays == 0) Text(
                "Play a song for at least 30 seconds and it shows up here.",
                color = muted, modifier = Modifier.padding(vertical = 16.dp)
            ) else {
                Button(
                    onClick = { runCatching { share(context, monthName(key), stats) } },
                    modifier = Modifier.padding(top = 12.dp)
                ) { Text("Share image") }
                Text("Top artists", color = ink, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp))
                stats.artists.forEachIndexed { i, (name, plays) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("${i + 1}. $name", Modifier.weight(1f), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$plays×", color = muted)
                    }
                }
                Text("Top songs", color = ink, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 20.dp))
            }
        }
        itemsIndexed(stats.songs) { i, (track, plays) ->
            Row(
                Modifier.fillMaxWidth()
                    .clickable { NetaPlayer.playAll(context, stats.songs.map { it.first }, i) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("${i + 1}", color = muted, modifier = Modifier.width(22.dp))
                TrackCover(track.thumbnailUrl, 46.dp, 8.dp)
                Column(Modifier.weight(1f)) {
                    Text(track.title, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        track.artist, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Text("$plays×", color = muted)
            }
        }
    }
}

// Gambar 9:16 untuk dibagikan.
private fun share(context: Context, month: String, stats: MonthStats) {
    val image = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(image)
    canvas.drawColor(0xFF1B1B1E.toInt())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    fun text(value: String, y: Float, size: Float, bold: Boolean = false, color: Int = 0xFFF2F2F0.toInt()) {
        paint.textSize = size
        paint.color = color
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        val fits = paint.breakText(value, true, 900f, null)
        canvas.drawText(if (fits < value.length) value.take(fits - 1) + "…" else value, 90f, y, paint)
    }
    val gray = 0xFF9A9A97.toInt()
    text("NETA", 150f, 48f, true, gray)
    text(month, 260f, 80f, true)
    text(listened(stats.seconds), 420f, 120f, true)
    text("${stats.plays} plays · ${stats.unique} different songs", 490f, 42f, color = gray)
    text("TOP ARTISTS", 620f, 44f, true, gray)
    stats.artists.take(5).forEachIndexed { i, (name, _) -> text("${i + 1}  $name", 700f + i * 72f, 50f) }
    text("TOP SONGS", 1140f, 44f, true, gray)
    stats.songs.take(5).forEachIndexed { i, (track, _) ->
        text("${i + 1}  ${track.title}", 1220f + i * 112f, 50f, true)
        text("     ${track.artist}", 1264f + i * 112f, 36f, color = gray)
    }

    val file = File(context.cacheDir, "share/neta-stats.png").apply { parentFile?.mkdirs() }
    file.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Share stats"))
}
