package com.neta.player.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.neta.player.R
import com.neta.player.data.Track
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// 1 putaran = 20 detik kalau diputar pelan; makin kencang makin jauh (sampai 4x).
private const val TURN_MS = 20000f

private class Scrub {
    var pending: Float? = null
    var start = 0f
    var held = false
    var fling: Job? = null
}

// Warna dari cover. Warna kedua hanya dipakai kalau memang menonjol di cover.
private fun coverColors(image: ImageBitmap?): Pair<Color, Color> {
    val gray = Color(0xFF9A9AA2) to Color(0xFF9A9AA2)
    val source = image?.asAndroidBitmap() ?: return gray
    val small = runCatching { Bitmap.createScaledBitmap(source, 24, 24, true) }.getOrNull() ?: return gray
    val weight = FloatArray(12)
    val hue = FloatArray(12)
    val sat = FloatArray(12)
    val hsv = FloatArray(3)
    for (x in 0 until 24) for (y in 0 until 24) {
        android.graphics.Color.colorToHSV(small.getPixel(x, y), hsv)
        val w = hsv[1] * hsv[2]
        if (w < 0.12f) continue
        val b = (hsv[0] / 30f).toInt().coerceIn(0, 11)
        weight[b] += w
        hue[b] += hsv[0] * w
        sat[b] += hsv[1] * w
    }
    val order = (0 until 12).filter { weight[it] > 1f }.sortedByDescending { weight[it] }
    if (order.isEmpty()) return gray
    fun colorOf(b: Int) = Color(
        android.graphics.Color.HSVToColor(
            floatArrayOf(hue[b] / weight[b], (sat[b] / weight[b]).coerceIn(0.25f, 0.8f), 0.9f)
        )
    )
    val main = order[0]
    val other = order.drop(1).firstOrNull {
        abs(it - main) in 2..10 && weight[it] >= weight[main] * 0.35f
    }
    return colorOf(main) to colorOf(other ?: main)
}

// Kotak CD: cover di kiri, piringan di kanan yang bisa diputar jari untuk maju/mundur.
// Semua posisi memakai satuan desain 314 x 264.
@Composable
fun CdCase(
    track: Track,
    art: ImageBitmap?,
    length: String,
    playing: Boolean,
    active: Boolean,
    position: () -> Long,
    duration: Long,
    onHold: (Boolean) -> Unit,
    onScrub: (target: Long, moved: Long) -> Unit,
    onScrubEnd: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = remember(art) { coverColors(art) }
    val angle = remember { mutableFloatStateOf(0f) }
    val scrub = remember(track.videoId) { Scrub() }
    val scope = rememberCoroutineScope()
    val hold by rememberUpdatedState(onHold)
    val move by rememberUpdatedState(onScrub)
    val end by rememberUpdatedState(onScrubEnd)
    val now by rememberUpdatedState(position)
    val total by rememberUpdatedState(duration)

    fun turn(degrees: Float, speed: Float) {
        angle.floatValue += degrees
        val gain = 1f + (abs(speed) / 360f).coerceAtMost(3f)
        val from = scrub.pending ?: now().toFloat().also { scrub.start = it }
        val to = (from + degrees / 360f * TURN_MS * gain).coerceIn(0f, (total - 1500L).coerceAtLeast(0L).toFloat())
        scrub.pending = to
        move(to.toLong(), (to - scrub.start).toLong())
    }
    fun finish() {
        val target = scrub.pending ?: return
        scrub.pending = null
        end(target.toLong())
    }
    DisposableEffect(scrub) {
        onDispose {
            scrub.fling?.cancel()
            finish()
        }
    }
    LaunchedEffect(playing, scrub) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val t = withFrameNanos { it }
            if (!scrub.held && scrub.pending == null) angle.floatValue += (t - last) / 1e9f * 60f
            last = t
        }
    }

    BoxWithConstraints(
        modifier.aspectRatio(314f / 264f)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF26262A))
            .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .pointerInput(scrub, active) {
                if (!active) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val u = size.width / 314f
                    val center = Offset(168f * u, 132f * u)
                    val p = down.position
                    if (p.x < 156f * u || hypot(p.x - center.x, p.y - center.y) > 132f * u) return@awaitEachGesture
                    fun angleOf(o: Offset) = Math.toDegrees(atan2(o.y - center.y, o.x - center.x).toDouble()).toFloat()
                    scrub.fling?.cancel()
                    scrub.held = true
                    hold(true)
                    try {
                        var moved = false
                        var last = angleOf(p)
                        var time = down.uptimeMillis
                        var speed = 0f
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (moved && abs(speed) > 180f && change.uptimeMillis - time < 80L) {
                                    var v = speed.coerceIn(-1440f, 1440f)
                                    scrub.fling = scope.launch {
                                        var before = withFrameNanos { it }
                                        while (abs(v) > 45f) {
                                            val t = withFrameNanos { it }
                                            val dt = (t - before) / 1e9f
                                            before = t
                                            turn(v * dt, v)
                                            v *= exp(-3f * dt)
                                        }
                                        finish()
                                    }
                                }
                                break
                            }
                            if (!moved && (change.position - p).getDistance() > viewConfiguration.touchSlop * 0.7f) moved = true
                            if (moved) {
                                val a = angleOf(change.position)
                                var d = a - last
                                if (d > 180f) d -= 360f
                                if (d < -180f) d += 360f
                                val ms = (change.uptimeMillis - time).coerceAtLeast(1L)
                                speed = speed * 0.5f + d / ms * 1000f * 0.5f
                                last = a
                                time = change.uptimeMillis
                                turn(d, speed)
                                change.consume()
                            }
                        }
                    } finally {
                        scrub.held = false
                        hold(false)
                        if (scrub.fling?.isActive != true) finish()
                    }
                }
            }
    ) {
        val u = maxWidth / 314f
        val density = LocalDensity.current
        fun sp(units: Float) = with(density) { (u * units).toSp() }
        val (c1, c2) = colors
        val printed = "NETA  \u00B7  ${track.title}  \u00B7  ${track.artist}  \u00B7  "

        // Piringan: perak, pantulan warna cover, dan tulisan. Semuanya ikut berputar.
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val k = size.width / 314f
                val center = Offset(168f * k, 132f * k)
                val none = Color.Transparent
                val shine = Brush.sweepGradient(
                    listOf(
                        none, c1.copy(alpha = 0.75f), none, c2.copy(alpha = 0.7f), none,
                        c1.copy(alpha = 0.75f), none, c2.copy(alpha = 0.7f), none
                    ),
                    center
                )
                val ring = Path().apply { addCircle(center.x, center.y, 108f * k, Path.Direction.CW) }
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0xFF333333.toInt()
                    textSize = 10f * k
                    letterSpacing = 0.2f
                }
                val room = (2 * Math.PI * 108f * k).toFloat()
                var line = printed
                while (ink.measureText(line) < room) line += printed
                val shown = line.take(ink.breakText(line, true, room, null))
                onDrawBehind {
                    clipRect(156f * k, 4f * k, 310f * k, 260f * k) {
                        rotate(angle.floatValue, center) {
                            drawCircle(Color(0xFFE4E4E8), 132f * k, center)
                            drawCircle(shine, 130f * k, center)
                            for (i in 0..6) drawCircle(
                                Color.White.copy(alpha = 0.18f), (56f + i * 11f) * k, center, style = Stroke(0.8f * k)
                            )
                            drawIntoCanvas { it.nativeCanvas.drawTextOnPath(shown, ring, 0f, 0f, ink) }
                            drawCircle(Color(0xFFC4C4CA).copy(alpha = 0.85f), 46f * k, center)
                            drawCircle(Color(0xFFF2F2F4), 34f * k, center)
                            drawCircle(Color(0xFF26262A), 16f * k, center)
                        }
                    }
                }
            }
        )

        // Cover dan judul.
        Box(Modifier.offset(u * 22f, u * 4f).size(u * 134f, u * 256f).background(Color(0xFF111113))) {
            art?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f))
                )
            )
            Text(
                track.title.uppercase(),
                Modifier.align(Alignment.BottomStart).padding(u * 8f),
                style = TextStyle(
                    color = Color.White, fontSize = sp(22f), lineHeight = sp(23f),
                    fontWeight = FontWeight.Black, shadow = Shadow(Color.Black, Offset(0f, 2f), 8f)
                ),
                maxLines = 3, overflow = TextOverflow.Ellipsis
            )
        }

        // Punggung kotak.
        Box(
            Modifier.offset(0.dp, u * 4f).size(u * 22f, u * 256f).background(lerp(c1, Color.Black, 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "${track.artist}  \u00B7  ${track.title}".uppercase(),
                Modifier.requiredWidth(u * 244f).rotate(90f),
                style = TextStyle(color = Color.White, fontSize = sp(10f), fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
        }

        // Label: artis, waktu berjalan, dan equalizer.
        Column(
            Modifier.offset(u * 198f, u * 210f).width(u * 106f)
                .background(lerp(c1, Color.Black, 0.45f)).padding(horizontal = u * 6f, vertical = u * 4f)
        ) {
            Text(
                track.artist.uppercase(),
                style = TextStyle(color = Color.White, fontSize = sp(9f), fontWeight = FontWeight.Bold),
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    length, Modifier.weight(1f),
                    style = TextStyle(color = Color.White, fontSize = sp(9f)), maxLines = 1
                )
                Equalizer(playing, Modifier.size(u * 16f, u * 10f))
            }
        }

        // Logo NETA transparan, miring.
        Image(
            painterResource(R.drawable.logo_neta), "NETA",
            Modifier.offset(u * 244f, u * 12f).size(u * 56f, u * 38f).rotate(5f).alpha(0.92f),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun Equalizer(playing: Boolean, modifier: Modifier) {
    val seconds = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val t = withFrameNanos { it }
            seconds.floatValue += (t - last) / 1e9f
            last = t
        }
    }
    Canvas(modifier) {
        val bar = size.width / 7f
        for (i in 0..3) {
            val level = if (playing) 0.25f + 0.75f * abs(sin(seconds.floatValue * (4.2f + i * 1.3f) + i * 1.7f)) else 0.2f
            drawRect(Color.White, Offset(i * 2f * bar, size.height * (1f - level)), Size(bar, size.height * level))
        }
    }
}
