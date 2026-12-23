package com.neta.player.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.neta.player.data.UiPrefs
import com.neta.player.playback.FadeCurve
import kotlin.math.hypot

private val CurveYellow = Color(0xFFFFD54F)
private val DotGreen = Color(0xFF1DE9B6)

// Dropdown preset + tombol "+" + editor kurva Bezier (dua pegangan). Lagu keluar = cermin.
@Composable
internal fun CurvePicker(soft: Color, curveH: Dp, playT: Float?) {
    val presets = UiPrefs.curvePresets
    val cur = UiPrefs.crossfadeCurve
    val saved = UiPrefs.crossfadeBezier
    val shown = if (cur == FadeCurve.CUSTOM) saved else FadeCurve.bezierFor(cur)
    val label = if (cur == FadeCurve.CUSTOM) {
        presets.firstOrNull { it.b == saved }?.name ?: "Custom"
    } else {
        FadeCurve.names.getOrElse(cur) { "Custom" }
    }
    var menu by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(0) }
    val shownState = rememberUpdatedState(shown)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF2A2A2D))
                    .clickable { menu = true }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(10.dp))
                Text("\u25BE", style = MaterialTheme.typography.bodyMedium, color = soft)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                FadeCurve.names.forEachIndexed { id, name ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            UiPrefs.chooseCrossfadeCurve(id)
                            menu = false
                        }
                    )
                }
                presets.forEachIndexed { i, p ->
                    DropdownMenuItem(
                        text = { Text(p.name) },
                        onClick = {
                            UiPrefs.previewCustomCurve(p.b)
                            UiPrefs.saveCustomCurve()
                            menu = false
                        },
                        trailingIcon = {
                            Text(
                                "\u2715",
                                Modifier.clickable { UiPrefs.deleteCurvePreset(i) }.padding(8.dp),
                                color = soft
                            )
                        }
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color(0xFF2A2A2D))
                .clickable { naming = true },
            contentAlignment = Alignment.Center
        ) {
            Text("+", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            FadeCurve.details.getOrNull(cur) ?: "Your own curve",
            style = MaterialTheme.typography.bodySmall,
            color = soft,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }

    if (naming) {
        var text by remember { mutableStateOf("Custom ${presets.size + 1}") }
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save curve") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it.take(24) }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    UiPrefs.addCurvePreset(text, shown)
                    naming = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text("Cancel") } }
        )
    }

    Canvas(
        Modifier
            .fillMaxWidth()
            .height(curveH)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF15151A))
            .pointerInput(Unit) {
                val padX = 22.dp.toPx()
                val padY = 18.dp.toPx()
                fun fx(x: Float) = padX + x * (size.width - 2 * padX)
                fun fy(y: Float) = size.height - padY - y * (size.height - 2 * padY)
                detectDragGestures(
                    onDragStart = { off ->
                        val b = shownState.value
                        val d1 = hypot(off.x - fx(b.x1), off.y - fy(b.y1))
                        val d2 = hypot(off.x - fx(b.x2), off.y - fy(b.y2))
                        val r = 44.dp.toPx()
                        active = if (d1 <= d2 && d1 < r) 1 else if (d2 < r) 2 else 0
                    },
                    onDragEnd = {
                        if (active != 0) UiPrefs.saveCustomCurve()
                        active = 0
                    },
                    onDragCancel = {
                        if (active != 0) UiPrefs.saveCustomCurve()
                        active = 0
                    }
                ) { change, _ ->
                    if (active != 0) {
                        change.consume()
                        val x = ((change.position.x - padX) / (size.width - 2 * padX)).coerceIn(0f, 1f)
                        val y = ((size.height - padY - change.position.y) / (size.height - 2 * padY)).coerceIn(0f, 1f)
                        val b = shownState.value
                        UiPrefs.previewCustomCurve(if (active == 1) b.copy(x1 = x, y1 = y) else b.copy(x2 = x, y2 = y))
                    }
                }
            }
    ) {
        val padX = 22.dp.toPx()
        val padY = 18.dp.toPx()
        val pw = size.width - 2 * padX
        val ph = size.height - 2 * padY
        fun fx(x: Float) = padX + x * pw
        fun fy(y: Float) = size.height - padY - y * ph

        for (i in 0..10) {
            val a = if (i == 0 || i == 5 || i == 10) 0.14f else 0.06f
            drawLine(Color.White.copy(alpha = a), Offset(fx(i / 10f), padY), Offset(fx(i / 10f), size.height - padY), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = a), Offset(padX, fy(i / 10f)), Offset(size.width - padX, fy(i / 10f)), 1.dp.toPx())
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
        drawLine(Color.White.copy(alpha = 0.6f), Offset(padX, fy(0f)), Offset(size.width - padX, fy(0f)), 1.5.dp.toPx(), pathEffect = dash)
        drawLine(Color.White.copy(alpha = 0.6f), Offset(padX, fy(1f)), Offset(size.width - padX, fy(1f)), 1.5.dp.toPx(), pathEffect = dash)

        // Lagu keluar (cermin): garis putus-putus tipis.
        val outPath = Path()
        for (k in 0..48) {
            val t = k / 48f
            val x = fx(t)
            val y = fy(shown.gain(1f - t))
            if (k == 0) outPath.moveTo(x, y) else outPath.lineTo(x, y)
        }
        drawPath(outPath, Color.White.copy(alpha = 0.45f), style = Stroke(width = 2.dp.toPx(), pathEffect = dash))

        // Lagu masuk: kurva kuning.
        val inPath = Path()
        for (k in 0..48) {
            val t = k / 48f
            val x = fx(t)
            val y = fy(shown.gain(t))
            if (k == 0) inPath.moveTo(x, y) else inPath.lineTo(x, y)
        }
        drawPath(inPath, CurveYellow, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))

        val p0 = Offset(fx(0f), fy(0f))
        val p3 = Offset(fx(1f), fy(1f))
        val h1 = Offset(fx(shown.x1), fy(shown.y1))
        val h2 = Offset(fx(shown.x2), fy(shown.y2))
        drawLine(Color.White, p0, h1, 2.dp.toPx())
        drawLine(Color.White, p3, h2, 2.dp.toPx())
        drawCircle(DotGreen, 5.dp.toPx(), p0)
        drawCircle(DotGreen, 5.dp.toPx(), p3)
        drawCircle(Color.White, 12.dp.toPx(), h1)
        drawCircle(Color.White, 12.dp.toPx(), h2)

        if (playT != null) {
            val x = fx(playT)
            drawLine(Color.White.copy(alpha = 0.85f), Offset(x, padY), Offset(x, size.height - padY), 1.5.dp.toPx(), pathEffect = dash)
            drawCircle(CurveYellow, 5.dp.toPx(), Offset(x, fy(shown.gain(playT))))
            drawCircle(Color.White, 4.dp.toPx(), Offset(x, fy(shown.gain(1f - playT))))
        }
    }
    Text(
        "Drag the white handles to shape the curve. Dashed = the outgoing song (mirror).",
        style = MaterialTheme.typography.bodySmall,
        color = soft
    )
}
