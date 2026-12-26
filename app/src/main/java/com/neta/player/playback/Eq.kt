package com.neta.player.playback

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

// Snapshot tak berubah yang dibaca pemroses audio di setiap potongan.
class EqLive(val on: Boolean, val n: Int, val gains: FloatArray, val pre: Float)

object Eq {
    const val LO = 25f
    const val HI = 16000f
    const val MAXDB = 12f
    private const val FINE = 32

    var on by mutableStateOf(false)
        private set
    var mode by mutableIntStateOf(0)
        private set
    var bands by mutableIntStateOf(16)
        private set
    val supported: Boolean = true
    var version by mutableIntStateOf(0)
        private set

    @Volatile
    var live: EqLive = EqLive(false, 16, FloatArray(16), 0f)
        private set

    private val master = FloatArray(FINE)
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("eq", Context.MODE_PRIVATE)
        prefs = p
        on = p.getBoolean("on", false)
        mode = p.getInt("mode", 0).coerceIn(0, 1)
        bands = p.getInt("bands", 16).let { if (it == 8 || it == 16 || it == 32) it else 16 }
        p.getString("curve", null)?.split(",")?.mapNotNull { it.toFloatOrNull() }
            ?.takeIf { it.size == FINE }
            ?.forEachIndexed { i, v -> master[i] = v.coerceIn(-MAXDB, MAXDB) }
        recompute()
        EqDynamic.start()
    }

    fun summary(): String = when {
        !on -> "Off"
        mode == 1 -> "Dynamic"
        else -> "Manual, $bands bands"
    }

    fun center(n: Int, i: Int): Float = LO * (HI / LO).pow(i.toFloat() / (n - 1))

    // Lebar band (oktaf) mengikuti jarak antar band.
    fun bandwidth(n: Int): Float = ln(HI / LO) / ln(2f) / (n - 1)

    private fun idxOf(f: Float): Float =
        (ln(f / LO) / ln(HI / LO) * (FINE - 1)).coerceIn(0f, (FINE - 1).toFloat())

    private fun sample(f: Float): Float {
        val x = idxOf(f)
        val a = x.toInt().coerceAtMost(FINE - 2)
        val t = x - a
        return master[a] * (1 - t) + master[a + 1] * t
    }

    fun bandGains(n: Int): FloatArray = FloatArray(n) { sample(center(n, it)) }

    // Geser satu band: hanya band itu yang berubah, bentuk kurva lain dijaga.
    fun setBand(n: Int, i: Int, g: Float) {
        val target = g.coerceIn(-MAXDB, MAXDB)
        val spacing = (FINE - 1).toFloat() / (n - 1)
        val f = center(n, i)
        val at = idxOf(f)
        synchronized(this) {
            repeat(4) {
                val d = target - sample(f)
                if (abs(d) >= 0.01f) {
                    for (j in 0 until FINE) {
                        val w = max(0f, 1f - abs(j - at) / spacing)
                        master[j] = (master[j] + d * w).coerceIn(-MAXDB, MAXDB)
                    }
                }
            }
        }
        version++
        pushAll()
    }

    fun preset(fn: (Float) -> Float) {
        synchronized(this) {
            for (j in 0 until FINE) master[j] = fn(center(FINE, j)).coerceIn(-MAXDB, MAXDB)
        }
        commit()
        version++
        pushAll()
    }

    fun commit() {
        prefs?.edit()?.putString("curve", master.joinToString(","))?.apply()
    }

    fun turn(v: Boolean) {
        on = v
        prefs?.edit()?.putBoolean("on", v)?.apply()
        pushAll()
    }

    fun chooseMode(m: Int) {
        mode = m
        prefs?.edit()?.putInt("mode", m)?.apply()
        pushAll()
    }

    fun chooseBands(n: Int) {
        bands = n
        prefs?.edit()?.putInt("bands", n)?.apply()
        version++
        pushAll()
    }

    internal fun pushAll() = recompute()

    private fun recompute() {
        val n = if (mode == 1) 16 else bands
        val g = if (mode == 1) EqDynamic.gainsFor(n) else bandGains(n)
        var mx = 0f
        for (v in g) if (v > mx) mx = v
        live = EqLive(on, n, g, -mx)
    }
}
