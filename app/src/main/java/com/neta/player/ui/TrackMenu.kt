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
import androidx.compose.runtime.remember
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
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
    var showSleep by mutableStateOf(false)
        private set
    var showCrossfade by mutableStateOf(false)
    var showQr by mutableStateOf(false)
    var showSpeed by mutableStateOf(false)
    var showArtist by mutableStateOf(false)
        private set
    var sheetOpen by mutableStateOf(false)
        private set

    // Posisi sentuhan terakhir (koordinat window); menu menempel di sana.
    @Volatile
    var touch: Offset = Offset.Zero

    // Baris atau kartu yang ditekan (koordinat window); menu menempel di tepinya.
    @Volatile
    var anchor: Rect? = null

    internal val registry = mutableListOf<BoundsHolder>()

    // Sheet antrean adalah jendela sendiri: menu harus digambar di dalamnya agar tidak tertutup.
    fun markSheet(open: Boolean) {
        sheetOpen = open
    }

    // Lagu yang sedang dipilih untuk dimasukkan ke playlist (dialog dipasang di NetaApp).
    val addState = androidx.compose.runtime.mutableStateOf<Track?>(null)

    fun show(track: Track) {
        showArtist = false
        showQr = false
        showSpeed = false
        showCrossfade = false
        showInfo = false
        showSleep = false
        anchor = registry.firstOrNull { it.videoId == track.videoId && it.rect.contains(touch) }?.rect
        target = track
    }

    fun hide() {
        showArtist = false
        showQr = false
        showSpeed = false
        showCrossfade = false
        showSleep = false
        target = null
        showInfo = false
    }

    fun openSleep() {
        showSleep = true
    }

    fun openArtist() {
        showArtist = true
    }

    fun openSpeed() {
        showSpeed = true
    }

    fun openCrossfade() {
        showCrossfade = true
    }

    fun openInfo() {
        showInfo = true
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

@Composable
fun TrackMenuHost(inSheet: Boolean = false) {
    val track = TrackMenu.target ?: return
    if (inSheet != TrackMenu.sheetOpen) return
    val context = LocalContext.current
    val soft = Color.White.copy(alpha = 0.55f)

    // Fitur yang belum dibangun: menu tampil dulu.
    fun soon() {
        TrackMenu.hide()
        toast(context, "Coming soon")
    }

    if (TrackMenu.showCrossfade) {
        CrossfadeSheet(track) { TrackMenu.hide() }
        return
    }
    if (TrackMenu.showArtist) {
        ArtistScreen(track.artist) { TrackMenu.hide() }
        return
    }
    if (TrackMenu.showQr) {
        SongQrDialog(track) { TrackMenu.hide() }
        return
    }
    if (TrackMenu.showSpeed) {
        SpeedSheet { TrackMenu.hide() }
        return
    }
    val margin = with(LocalDensity.current) { 16.dp.roundToPx() }
    val touch = remember(track.videoId) { TrackMenu.touch }
    val anchor = remember(track.videoId) { TrackMenu.anchor }
    Popup(
        popupPositionProvider = remember(touch, anchor, margin) { MenuPosition(touch, anchor, margin) },
        onDismissRequest = { TrackMenu.hide() },
        properties = PopupProperties(focusable = true)
    ) {
        Surface(
            modifier = Modifier.width(250.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF18161D),
            contentColor = Color.White
        ) {
            if (TrackMenu.showSleep) {
                SleepPanel()
            } else if (TrackMenu.showCrossfade) {
                CrossfadePanel(track)
            } else if (TrackMenu.showInfo) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Song info", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    InfoLine("Title", track.title, soft)
                    InfoLine("Artist", track.artist, soft)
                    InfoLine("Video ID", track.videoId, soft)
                    NetaPlayer.audioInfo(track.videoId)?.let { InfoLine("Audio", it, soft) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { TrackMenu.hide() }) { Text("Close") }
                    }
                }
            } else {
                Column(
                    Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp)
                ) {
                    Text(
                        track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium, color = soft,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )

                    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                        TopAction(
                            "like",
                            if (com.neta.player.data.LibraryStore.isFavorite(track.videoId)) "Liked" else "Like",
                            Modifier.weight(1f)
                        ) {
                            TrackMenu.hide()
                            com.neta.player.data.LibraryStore.toggleFavorite(track)
                            toast(
                                context,
                                if (com.neta.player.data.LibraryStore.isFavorite(track.videoId)) "Added to favorites"
                                else "Removed from favorites"
                            )
                        }
                        TopAction(
                            "dislike",
                            if (com.neta.player.data.Dislikes.has(track.videoId)) "Disliked" else "Dislike",
                            Modifier.weight(1f)
                        ) {
                            TrackMenu.hide()
                            if (com.neta.player.data.Dislikes.has(track.videoId)) {
                                com.neta.player.data.Dislikes.remove(track.videoId)
                                toast(context, "Dislike removed")
                            } else {
                                NetaPlayer.dislike(track)
                                toast(context, "Won't be recommended again")
                            }
                        }
                        TopAction("share", "Share", Modifier.weight(1f)) {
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
                    Rule()
                    MenuRow("share", "Share QR") { TrackMenu.showQr = true }
                    MenuRow("video", "Convert to video") { soon() }
                    MenuRow("playlist", "Add to playlist") {
                        val picked = TrackMenu.target
                        TrackMenu.hide()
                        TrackMenu.addState.value = picked
                    }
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
                    val dl = com.neta.player.data.Downloads
                    val saved = dl.isDownloaded(track.videoId)
                    val busy = dl.progress[track.videoId]
                    MenuRow(
                        "download",
                        if (saved) "Remove from downloads"
                        else if (busy != null) (if (dl.paused[track.videoId] == true) "Paused " else "Downloading ") +
                            (busy * 100).toInt() + "% (tap to cancel)"
                        else "Save to downloads"
                    ) {
                        TrackMenu.hide()
                        if (saved) {
                            dl.remove(track.videoId)
                            toast(context, "Removed from downloads")
                        } else if (busy == null) {
                            dl.start(context, track)
                            toast(context, "Downloading...")
                        } else {
                            dl.cancel(track.videoId)
                        }
                    }
                    MenuRow("cache", "Remove from cache") { soon() }
                    Rule()
                    MenuRow("artist", "Open artist") { TrackMenu.openArtist() }
                    MenuRow("info", "Song info") { TrackMenu.openInfo() }
                    if (NetaPlayer.current?.videoId == track.videoId) {
                        val on = NetaPlayer.sleepEndsAt > 0L || NetaPlayer.sleepAtTrackEnd
                        MenuRow("sleep", if (on) "Sleep timer \u00b7 on" else "Sleep timer") { TrackMenu.openSleep() }
                        MenuRow("info", "Pitch & speed") { TrackMenu.openSpeed() }
                        val pos = NetaPlayer.items.indexOfFirst { it.videoId == track.videoId }
                        if (com.neta.player.data.UiPrefs.crossfadeOn && pos >= 0 && pos < NetaPlayer.items.size - 1) {
                            MenuRow("info", "Crossfade") { TrackMenu.openCrossfade() }
                        }
                    }
                }
            }
        }
    }
}

internal class BoundsHolder(val videoId: String) {
    var rect: Rect = Rect.Zero
}

// Saat menu terbuka untuk lagu ini dan sentuhannya ada di dalam elemen ini: disorot dan sedikit membesar.
fun Modifier.menuHighlight(track: Track, radius: Dp = 16.dp): Modifier = composed {
    val holder = remember(track.videoId) { BoundsHolder(track.videoId) }
    androidx.compose.runtime.DisposableEffect(holder) {
        TrackMenu.registry.add(holder)
        onDispose { TrackMenu.registry.remove(holder) }
    }
    val active = TrackMenu.target?.videoId == track.videoId && holder.rect.contains(TrackMenu.touch)
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (active) 1.05f else 1f,
        animationSpec = androidx.compose.animation.core.tween(180),
        label = "menuScale"
    )
    this
        .onGloballyPositioned { holder.rect = it.boundsInWindow() }
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .background(
            if (active) Color.White.copy(alpha = 0.1f) else Color.Transparent,
            RoundedCornerShape(radius)
        )
}

// Menempel di bawah titik sentuhan; bila tidak muat, pindah ke atasnya. Tidak keluar dari layar.
private class MenuPosition(val touch: Offset, val anchor: Rect?, val margin: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val w = popupContentSize.width
        val h = popupContentSize.height
        val gap = margin / 2
        val maxX = (windowSize.width - w - margin).coerceAtLeast(margin)
        val maxY = (windowSize.height - h - margin).coerceAtLeast(margin)
        val x: Int
        val below: Int
        val above: Int
        val a = anchor
        if (a != null) {
            // Rata kiri baris bila ditekan di separuh kiri layar, rata kanan bila di separuh kanan.
            val alignRight = touch.x > windowSize.width / 2f
            x = (if (alignRight) a.right - w else a.left).toInt().coerceIn(margin, maxX)
            below = (a.bottom + gap).toInt()
            above = (a.top - h - gap).toInt()
        } else {
            x = (touch.x - w / 2f).toInt().coerceIn(margin, maxX)
            below = (touch.y + gap).toInt()
            above = (touch.y - h - gap).toInt()
        }
        val y = if (below + h > windowSize.height - margin) above else below
        return IntOffset(x, y.coerceIn(margin, maxY))
    }
}

// Catat posisi sentuhan terakhir (tanpa menghalangi gerakan lain) supaya menu bisa menempel.
fun Modifier.trackTouchProbe(): Modifier = composed {
    var origin by remember { mutableStateOf(Offset.Zero) }
    this
        .onGloballyPositioned { origin = it.positionInWindow() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press) {
                        event.changes.firstOrNull()?.let { TrackMenu.touch = origin + it.position }
                    }
                }
            }
        }
}

@Composable
private fun InfoLine(label: String, value: String, soft: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = soft)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Rule() {
    Box(
        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().height(1.dp)
            .background(Color.White.copy(alpha = 0.08f))
    )
}

@Composable
private fun TopAction(kind: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MenuIcon(kind, Color.White, 20.dp)
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
    }
}

@Composable
private fun MenuRow(kind: String, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        MenuIcon(kind, Color.White, 20.dp)
        Spacer(Modifier.width(14.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            "sleep" -> {
                val outer = Path().apply { addOval(Rect(p(0.5f, 0.5f), w * 0.4f)) }
                val bite = Path().apply { addOval(Rect(p(0.68f, 0.36f), w * 0.34f)) }
                val moon = Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, outer, bite)
                drawPath(moon, tint, style = line)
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
