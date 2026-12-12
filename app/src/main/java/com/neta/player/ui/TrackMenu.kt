package com.neta.player.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer

// Menu lagu yang dipakai di mana pun: panggil TrackMenu.show(track).
object TrackMenu {
    var target by mutableStateOf<Track?>(null)
        private set
    var showInfo by mutableStateOf(false)
        private set

    fun show(track: Track) {
        showInfo = false
        target = track
    }

    fun hide() {
        target = null
        showInfo = false
    }

    fun openInfo() {
        showInfo = true
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

@Composable
fun TrackMenuHost() {
    val track = TrackMenu.target ?: return
    val context = LocalContext.current
    val soft = Color.White.copy(alpha = 0.6f)

    // Fitur yang belum dibangun: menu tampil dulu.
    fun soon() {
        TrackMenu.hide()
        toast(context, "Coming soon")
    }

    Dialog(
        onDismissRequest = { TrackMenu.hide() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.9f).widthIn(max = 420.dp),
            shape = RoundedCornerShape(28.dp),
            color = Color(0xFF18161D),
            contentColor = Color.White
        ) {
            if (TrackMenu.showInfo) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Song info", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    InfoLine("Title", track.title, soft)
                    InfoLine("Artist", track.artist, soft)
                    InfoLine("Video ID", track.videoId, soft)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { TrackMenu.hide() }) { Text("Close") }
                    }
                }
            } else {
                Column(
                    Modifier.heightIn(max = 680.dp).verticalScroll(rememberScrollState())
                        .padding(vertical = 18.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackCover(track.thumbnailUrl, 52.dp, 12.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium, color = soft
                            )
                        }
                    }

                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ActionTile("like", "Like", Modifier.weight(1f)) { soon() }
                        ActionTile("dislike", "Dislike", Modifier.weight(1f)) { soon() }
                        ActionTile("share", "Share", Modifier.weight(1f)) {
                            TrackMenu.hide()
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "${track.title} - ${track.artist}\nhttps://music.youtube.com/watch?v=${track.videoId}"
                                )
                            }
                            context.startActivity(
                                Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }

                    MenuRow("video", "Convert to video") { soon() }
                    MenuRow("playlist", "Add to playlist") { soon() }
                    Rule()
                    MenuRow("radio", "Start radio") {
                        TrackMenu.hide()
                        NetaPlayer.select(context, track)
                    }
                    MenuRow("next", "Play next") {
                        TrackMenu.hide()
                        toast(
                            context,
                            if (NetaPlayer.enqueue(track, next = true)) "Will play next" else "Play something first"
                        )
                    }
                    MenuRow("queue", "Add to queue") {
                        TrackMenu.hide()
                        toast(
                            context,
                            if (NetaPlayer.enqueue(track, next = false)) "Added to queue" else "Play something first"
                        )
                    }
                    Rule()
                    MenuRow("download", "Save to downloads") { soon() }
                    MenuRow("cache", "Remove from cache") { soon() }
                    Rule()
                    MenuRow("artist", "Open artist", track.artist) { soon() }
                    MenuRow("info", "Song info") { TrackMenu.openInfo() }
                }
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, soft: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = soft)
        Text(value)
    }
}

@Composable
private fun Rule() {
    Box(
        Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().height(1.dp)
            .background(Color.White.copy(alpha = 0.08f))
    )
}

@Composable
private fun ActionTile(kind: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MenuIcon(kind, Color.White, 24.dp)
        Spacer(Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun MenuRow(kind: String, label: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) { MenuIcon(kind, Color.White, 20.dp) }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(label)
            if (subtitle != null) {
                Text(
                    subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f)
                )
            }
        }
    }
}

// Ikon garis buatan NETA, digambar lewat kode (satu gaya, bukan salinan dari aplikasi lain).
@Composable
internal fun MenuIcon(kind: String, tint: Color, boxSize: Dp = 22.dp) {
    Canvas(Modifier.size(boxSize)) {
        val w = size.width
        val sw = w * 0.085f
        val line = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(w * x, w * y)
        fun seg(a: Offset, b: Offset, width: Float = sw) =
            drawLine(tint, a, b, strokeWidth = width, cap = StrokeCap.Round)

        when (kind) {
            "like" -> {
                val star = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 0.44f else 0.19f
                    val a = Math.toRadians((-90 + i * 36).toDouble())
                    val x = w * (0.5f + r * Math.cos(a).toFloat())
                    val y = w * (0.54f + r * Math.sin(a).toFloat())
                    if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                drawPath(star, tint, style = line)
            }
            "dislike" -> {
                drawCircle(tint, radius = w * 0.4f, center = p(0.5f, 0.5f), style = line)
                seg(p(0.78f, 0.22f), p(0.22f, 0.78f))
            }
            "share" -> {
                seg(p(0.75f, 0.22f), p(0.25f, 0.5f))
                seg(p(0.25f, 0.5f), p(0.75f, 0.78f))
                drawCircle(tint, radius = w * 0.11f, center = p(0.75f, 0.22f))
                drawCircle(tint, radius = w * 0.11f, center = p(0.25f, 0.5f))
                drawCircle(tint, radius = w * 0.11f, center = p(0.75f, 0.78f))
            }
            "video" -> {
                drawRoundRect(
                    tint, topLeft = p(0.1f, 0.22f), size = Size(w * 0.8f, w * 0.56f),
                    cornerRadius = CornerRadius(w * 0.12f), style = line
                )
                val tri = Path().apply {
                    moveTo(w * 0.42f, w * 0.38f)
                    lineTo(w * 0.42f, w * 0.62f)
                    lineTo(w * 0.64f, w * 0.5f)
                    close()
                }
                drawPath(tri, tint)
            }
            "playlist" -> {
                drawRoundRect(
                    tint, topLeft = p(0.14f, 0.14f), size = Size(w * 0.72f, w * 0.72f),
                    cornerRadius = CornerRadius(w * 0.14f), style = line
                )
                seg(p(0.5f, 0.3f), p(0.5f, 0.7f))
                seg(p(0.3f, 0.5f), p(0.7f, 0.5f))
            }
            "radio" -> {
                drawCircle(tint, radius = w * 0.09f, center = p(0.5f, 0.5f))
                drawCircle(tint, radius = w * 0.27f, center = p(0.5f, 0.5f), style = line)
                drawCircle(tint, radius = w * 0.43f, center = p(0.5f, 0.5f), style = line)
            }
            "next" -> {
                val tri = Path().apply {
                    moveTo(w * 0.2f, w * 0.24f)
                    lineTo(w * 0.2f, w * 0.76f)
                    lineTo(w * 0.62f, w * 0.5f)
                    close()
                }
                drawPath(tri, tint)
                seg(p(0.76f, 0.26f), p(0.76f, 0.74f), sw * 1.4f)
            }
            "queue" -> {
                val tri = Path().apply {
                    moveTo(w * 0.1f, w * 0.36f)
                    lineTo(w * 0.1f, w * 0.64f)
                    lineTo(w * 0.28f, w * 0.5f)
                    close()
                }
                drawPath(tri, tint)
                seg(p(0.4f, 0.3f), p(0.9f, 0.3f))
                seg(p(0.4f, 0.5f), p(0.9f, 0.5f))
                seg(p(0.4f, 0.7f), p(0.9f, 0.7f))
            }
            "download" -> {
                seg(p(0.5f, 0.12f), p(0.5f, 0.62f))
                seg(p(0.5f, 0.62f), p(0.3f, 0.42f))
                seg(p(0.5f, 0.62f), p(0.7f, 0.42f))
                seg(p(0.2f, 0.85f), p(0.8f, 0.85f))
            }
            "cache" -> {
                drawCircle(tint, radius = w * 0.4f, center = p(0.5f, 0.5f), style = line)
                seg(p(0.36f, 0.36f), p(0.64f, 0.64f))
                seg(p(0.64f, 0.36f), p(0.36f, 0.64f))
            }
            "artist" -> {
                drawCircle(tint, radius = w * 0.17f, center = p(0.5f, 0.33f), style = line)
                drawArc(
                    tint, startAngle = 180f, sweepAngle = 180f, useCenter = false,
                    topLeft = p(0.2f, 0.58f), size = Size(w * 0.6f, w * 0.6f), style = line
                )
            }
            "info" -> {
                drawCircle(tint, radius = w * 0.4f, center = p(0.5f, 0.5f), style = line)
                drawCircle(tint, radius = w * 0.05f, center = p(0.5f, 0.32f))
                seg(p(0.5f, 0.47f), p(0.5f, 0.72f))
            }
        }
    }
}
