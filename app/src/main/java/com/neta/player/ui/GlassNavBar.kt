package com.neta.player.ui

import com.neta.player.ui.theme.brutal

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.roundToInt

// Navbar kaca: saat ditekan muncul gelembung kaca yang ikut jari, dilepas untuk pindah tab.
@Composable
internal fun GlassNavBar(
    backdrop: Backdrop,
    count: Int,
    selected: Int,
    blurDp: Float,
    dim: Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    item: @Composable (index: Int, lit: Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val brutal = com.neta.player.ui.theme.LocalBrutal.current
    val barShape = RoundedCornerShape(36.dp)
    val pill = RoundedCornerShape(50)
    val density = LocalDensity.current
    val view = LocalView.current
    val pad = with(density) { 6.dp.toPx() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var finger by remember { mutableStateOf<Float?>(null) }
    val select by rememberUpdatedState(onSelect)
    val press by animateFloatAsState(
        if (finger != null) 1f else 0f,
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow), label = "navPress"
    )
    val cell = ((size.width - pad * 2) / count).coerceAtLeast(1f)

    fun indexAt(x: Float) = ((x - pad) / cell).toInt().coerceIn(0, count - 1)
    val lit = finger?.let { indexAt(it) } ?: selected
    LaunchedEffect(lit) {
        if (finger != null) view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    Box(
        modifier
            .onSizeChanged { size = it }
            .pointerInput(count, size.width) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    var last = down.position.x
                    finger = last
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            last = change.position.x
                            change.consume()
                            if (!change.pressed) {
                                select(indexAt(last))
                                break
                            }
                            finger = last
                        }
                    } finally {
                        finger = null
                    }
                }
            }
    ) {
        Box(
            Modifier.matchParentSize().brutal(barShape).drawBackdrop(
                backdrop = backdrop,
                shape = { barShape },
                effects = {
                    if (blurDp > 0f) {
                        vibrancy()
                        blur(blurDp.dp.toPx())
                    }
                    lens(16.dp.toPx(), 32.dp.toPx())
                },
                onDrawSurface = { drawRect(colors.surface.copy(alpha = dim)) }
            )
        )

        // Posisi gelembung baru dihitung setelah lebar bar diketahui.
        var bubble: Modifier? = null
        var center = 0f
        if (size.width > 0) {
            val half = cell / 2
            val target = finger?.coerceIn(pad + half, (size.width - pad - half).coerceAtLeast(pad + half))
                ?: (pad + cell * selected + half)
            val animated by animateFloatAsState(
                target, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium), label = "navBubble"
            )
            center = animated
            bubble = Modifier
                .offset { IntOffset((center - half).roundToInt(), pad.roundToInt()) }
                .size(with(density) { cell.toDp() }, with(density) { (size.height - pad * 2).coerceAtLeast(0f).toDp() })
                .graphicsLayer {
                    scaleX = 1f + 0.16f * press
                    scaleY = 1f + 0.34f * press
                }
        }

        bubble?.let { place ->
            val fill = if (brutal) colors.primary else colors.onSurface.copy(alpha = 0.12f)
            Box(
                if (press < 0.02f) place.clip(pill).background(fill)
                else place.drawBackdrop(
                    backdrop = backdrop,
                    shape = { pill },
                    effects = {
                        vibrancy()
                        lens(14.dp.toPx(), 30.dp.toPx())
                    },
                    onDrawSurface = { drawRect(fill) }
                )
            )
        }

        Row(Modifier.fillMaxWidth().padding(6.dp)) {
            repeat(count) { index ->
                Box(
                    Modifier.weight(1f)
                        .graphicsLayer {
                            val zoom = if (index == lit) 1f + 0.16f * press else 1f
                            scaleX = zoom
                            scaleY = zoom
                        }
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            this.selected = index == selected
                            onClick { select(index); true }
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) { item(index, index == lit) }
            }
        }

        // Pantulan cahaya seperti kaca di atas gelembung.
        bubble?.let { place ->
            Box(
                place.drawWithContent {
                    val glow = press.coerceIn(0f, 1f)
                    if (glow > 0.02f) {
                        val round = CornerRadius(this.size.height / 2)
                        val local = (finger ?: center) - (center - this.size.width / 2)
                        drawRoundRect(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = 0.34f * glow), Color.Transparent),
                                center = Offset(local, 0f), radius = this.size.height * 1.1f
                            ),
                            cornerRadius = round
                        )
                        drawRoundRect(
                            Brush.linearGradient(
                                listOf(
                                    Color.White.copy(alpha = 0.9f * glow), Color.White.copy(alpha = 0.06f * glow),
                                    Color.White.copy(alpha = 0.5f * glow)
                                ),
                                start = Offset(local - this.size.width / 2, 0f),
                                end = Offset(local + this.size.width / 2, this.size.height)
                            ),
                            cornerRadius = round,
                            style = Stroke(1.4.dp.toPx())
                        )
                    }
                }
            )
        }
    }
}
