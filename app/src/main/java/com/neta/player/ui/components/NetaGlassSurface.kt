package com.neta.player.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

@Composable
fun NetaGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(24.dp),
    raised: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme

    val dark = colors.surface.luminance() < 0.5f
    val base = if (raised) colors.surfaceVariant else colors.surface
    val fill = lerp(base, Color.White, if (dark) 0.04f else 0.5f)
    val edge = Brush.verticalGradient(
        listOf(lerp(fill, Color.White, if (dark) 0.28f else 1f), colors.outlineVariant)
    )

    Surface(
        modifier = modifier,
        shape = shape,
        color = fill,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, edge),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp
    ) {
        Box(content = content)
    }
}
