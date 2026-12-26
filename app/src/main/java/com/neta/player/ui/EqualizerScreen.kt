package com.neta.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neta.player.playback.Eq
import com.neta.player.playback.EqDynamic
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt

private fun fmtF(f: Float): String =
    if (f >= 1000f) {
        val k = f / 1000f
        (if (k >= 10f) k.roundToInt().toString() else "%.1f".format(k)) + "k"
    } else f.roundToInt().toString()

private fun bump(f: Float, c: Float, s: Float, g: Float): Float {
    val d = ln(f / c)
    return g * exp(-d * d / (2f * s * s))
}

@Composable
fun EqualizerScreen(onBack: () -> Unit) {
    Eq.init(LocalContext.current)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var touched by remember { mutableStateOf("Drag across the graph to shape the sound") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "< Back",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onBack() }.padding(end = 16.dp)
            )
            Text("Equalizer", style = MaterialTheme.typography.headlineMedium)
        }
        if (!Eq.supported) {
            Text("This device does not support the equalizer engine (needs Android 9 or newer).", color = muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Equalizer on", modifier = Modifier.weight(1f))
            Switch(checked = Eq.on, onCheckedChange = { Eq.turn(it) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = Eq.mode == 0, onClick = { Eq.chooseMode(0) }, label = { Text("Manual") })
            FilterChip(selected = Eq.mode == 1, onClick = { Eq.chooseMode(1) }, label = { Text("Dynamic") })
        }
        if (Eq.mode == 0) {
            val n = Eq.bands
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(8, 16, 32).forEach { c ->
                    FilterChip(selected = n == c, onClick = { Eq.chooseBands(c) }, label = { Text("$c bands") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { Eq.preset { 0f } }) { Text("Flat") }
                TextButton(onClick = { Eq.preset { f -> bump(f, 60f, 1f, 6f) + bump(f, 150f, 0.8f, 3f) } }) { Text("Bass") }
                TextButton(onClick = { Eq.preset { f -> bump(f, 2000f, 0.6f, 3.5f) + bump(f, 60f, 0.8f, -2f) } }) { Text("Vocal") }
                TextButton(onClick = { Eq.preset { f -> bump(f, 9000f, 0.9f, 5f) } }) { Text("Treble") }
            }
            val version = Eq.version
            val gains = remember(version, n) { Eq.bandGains(n).toList() }
            EqGraph(
                values = gains,
                labels = List(n) { fmtF(Eq.center(n, it)) },
                range = Eq.MAXDB,
                onPaint = { i, g ->
                    Eq.setBand(n, i, g)
                    touched = "${fmtF(Eq.center(n, i))} Hz   ${if (g > 0) "+" else ""}$g dB"
                },
                onEnd = { Eq.commit() }
            )
            Text(touched, color = muted)
            TextButton(onClick = { Eq.preset { 0f } }) { Text("Reset") }
        } else {
            Text(
                "Dynamic listens to the song and gently balances bass, mids and treble (at most 6 dB). The bars show what it is doing right now.",
                color = muted
            )
            EqGraph(
                values = EqDynamic.shown,
                labels = EqDynamic.FREQ.map { fmtF(it) },
                range = 6f,
                onPaint = null,
                onEnd = {}
            )
        }
    }
}

@Composable
private fun EqGraph(
    values: List<Float>,
    labels: List<String>,
    range: Float,
    onPaint: ((Int, Float) -> Unit)?,
    onEnd: () -> Unit
) {
    val n = values.size
    val accent = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val paint by rememberUpdatedState(onPaint)
    val end by rememberUpdatedState(onEnd)
    val gesture = if (onPaint != null) {
        Modifier.pointerInput(n, range) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var lastI = -1
                var lastG = 0f
                fun hit(p: Offset) {
                    val i = (p.x / size.width * n).toInt().coerceIn(0, n - 1)
                    var g = ((0.5f - p.y / size.height) * 2f * range).coerceIn(-range, range)
                    g = (g * 2f).roundToInt() / 2f
                    if (abs(g) < 0.5f) g = 0f
                    if (lastI >= 0 && abs(i - lastI) > 1) {
                        val step = if (i > lastI) 1 else -1
                        var k = lastI + step
                        while (k != i) {
                            val t = (k - lastI).toFloat() / (i - lastI)
                            paint?.invoke(k, lastG + (g - lastG) * t)
                            k += step
                        }
                    }
                    paint?.invoke(i, g)
                    lastI = i
                    lastG = g
                }
                hit(down.position)
                down.consume()
                do {
                    val ev = awaitPointerEvent()
                    ev.changes.forEach {
                        if (it.pressed) {
                            hit(it.position)
                            it.consume()
                        }
                    }
                } while (ev.changes.any { it.pressed })
                end()
            }
        }
    } else Modifier
    Column {
        Canvas(Modifier.fillMaxWidth().height(240.dp).then(gesture)) {
            val w = size.width
            val mid = size.height / 2f
            for (g in listOf(-range, -range / 2f, 0f, range / 2f, range)) {
                val y = mid - g / range * mid
                drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = if (g == 0f) 2f else 1f)
            }
            val slot = w / n
            val path = Path()
            values.forEachIndexed { i, g ->
                val y = mid - g.coerceIn(-range, range) / range * mid
                drawRect(
                    accent.copy(alpha = 0.35f),
                    Offset(i * slot + slot * 0.18f, min(y, mid)),
                    Size(slot * 0.64f, abs(y - mid))
                )
                val cx = i * slot + slot / 2f
                if (i == 0) path.moveTo(cx, y) else path.lineTo(cx, y)
            }
            drawPath(path, accent, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        val every = if (n >= 32) 4 else if (n >= 16) 2 else 1
        Row(Modifier.fillMaxWidth()) {
            for (i in 0 until n) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    if (i % every == 0) {
                        Text(
                            labels[i],
                            fontSize = 9.sp,
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.wrapContentWidth(Alignment.CenterHorizontally, unbounded = true)
                        )
                    }
                }
            }
        }
    }
}
