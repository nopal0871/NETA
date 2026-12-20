package com.neta.player.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Sumber tunggal bentuk kurva crossfade: dipakai mesin audio dan gambar di layar pengaturan.
// t = 0 (awal fade) sampai 1 (akhir fade).
object FadeCurve {
    val names = listOf("Equal power", "Linear", "Quick cut", "Slow in", "S-curve")
    val details = listOf(
        "Steady loudness through the blend",
        "Straight line, a slight dip in the middle",
        "The old song drops fast, the new one rises steadily",
        "The new song enters late",
        "Gentle start and end, quick in the middle"
    )

    private val halfPi = (PI / 2).toFloat()

    private fun smooth(x: Float) = x * x * (3f - 2f * x)

    fun inGain(preset: Int, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (preset) {
            1 -> x
            3 -> x * x
            4 -> sin(smooth(x) * halfPi)
            else -> sin(x * halfPi)
        }
    }

    fun outGain(preset: Int, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return when (preset) {
            1 -> 1f - x
            2 -> (1f - x) * (1f - x)
            4 -> cos(smooth(x) * halfPi)
            else -> cos(x * halfPi)
        }
    }
}
