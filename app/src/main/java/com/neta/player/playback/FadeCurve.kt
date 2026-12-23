package com.neta.player.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

data class CurvePreset(val name: String, val b: FadeCurve.Bezier)

// Sumber tunggal bentuk kurva crossfade: dipakai mesin audio dan gambar di layar.
// t = 0 (awal fade) sampai 1 (akhir fade).
object FadeCurve {
    const val CUSTOM = -1

    val names = listOf("Equal power", "Linear", "Quick cut", "Slow in", "S-curve")
    val details = listOf(
        "Steady loudness through the blend",
        "Straight line, a slight dip in the middle",
        "The old song drops fast, the new one rises steadily",
        "The new song enters late",
        "Gentle start and end, quick in the middle"
    )

    // Bezier kubik dari (0,0) ke (1,1) dengan titik kontrol (x1,y1) dan (x2,y2).
    data class Bezier(val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
        private fun xAt(s: Float): Float {
            val u = 1f - s
            return 3f * u * u * s * x1 + 3f * u * s * s * x2 + s * s * s
        }

        private fun yAt(s: Float): Float {
            val u = 1f - s
            return 3f * u * u * s * y1 + 3f * u * s * s * y2 + s * s * s
        }

        fun gain(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            if (t <= 0f) return 0f
            if (t >= 1f) return 1f
            var lo = 0f
            var hi = 1f
            repeat(22) {
                val s = (lo + hi) / 2f
                if (xAt(s) < t) lo = s else hi = s
            }
            return yAt((lo + hi) / 2f).coerceIn(0f, 1f)
        }
    }

    // Kurva buatan sendiri (dipakai bila preset = CUSTOM). Lagu keluar = cermin dari lagu masuk.
    @Volatile
    var custom: Bezier = Bezier(0.61f, 1f, 0.88f, 1f)

    // Perkiraan Bezier untuk sisi "lagu masuk" tiap preset bawaan: titik awal saat diedit.
    private val approx = listOf(
        Bezier(0.61f, 1f, 0.88f, 1f),
        Bezier(1f / 3f, 1f / 3f, 2f / 3f, 2f / 3f),
        Bezier(0.61f, 1f, 0.88f, 1f),
        Bezier(1f / 3f, 0f, 2f / 3f, 1f / 3f),
        Bezier(0.42f, 0.04f, 0.22f, 1f)
    )

    fun bezierFor(preset: Int): Bezier = approx.getOrElse(preset) { approx[0] }

    private val halfPi = (PI / 2).toFloat()

    private fun smooth(x: Float) = x * x * (3f - 2f * x)

    fun inGain(preset: Int, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        if (preset == CUSTOM) return custom.gain(x)
        return when (preset) {
            1 -> x
            3 -> x * x
            4 -> sin(smooth(x) * halfPi)
            else -> sin(x * halfPi)
        }
    }

    fun outGain(preset: Int, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        if (preset == CUSTOM) return custom.gain(1f - x)
        return when (preset) {
            1 -> 1f - x
            2 -> (1f - x) * (1f - x)
            4 -> cos(smooth(x) * halfPi)
            else -> cos(x * halfPi)
        }
    }
}
