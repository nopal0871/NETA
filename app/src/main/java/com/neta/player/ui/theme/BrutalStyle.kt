package com.neta.player.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Garis tebal dan bayangan keras (bergeser ke kanan-bawah) khas neo-brutal.
// Aktif hanya di gaya Neo-brutal; di gaya NETA tidak mengubah apa pun.
// Pasang SEBELUM clip/background: Modifier.brutal(shape).clip(shape).background(warna)
// dan beri ruang kosong sekitar `shadow` di kanan-bawah agar bayangan tidak terpotong.
// Mode terang: bayangan hitam. Mode gelap: bayangan berwarna aksen.
@Composable
fun Modifier.brutal(
    shape: Shape = RoundedCornerShape(6.dp),
    border: Dp = 2.dp,
    shadow: Dp = 4.dp
): Modifier {
    if (!LocalBrutal.current) return this
    val colors = MaterialTheme.colorScheme
    val line = colors.outline
    val shadowColor = if (colors.background.luminance() < 0.5f) colors.primary else colors.outline
    return this
        .drawBehind {
            val offset = shadow.toPx()
            translate(offset, offset) {
                drawOutline(shape.createOutline(size, layoutDirection, this), shadowColor)
            }
        }
        .border(border, line, shape)
}
