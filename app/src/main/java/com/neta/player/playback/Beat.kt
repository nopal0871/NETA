package com.neta.player.playback

import java.nio.ByteBuffer
import kotlin.math.sqrt

// Kekerasan suara saat ini untuk lampu rak. Hanya dihitung saat lampunya terlihat.
object Beat {
    @Volatile var on = false
    @Volatile var level = 0f

    // Membaca PCM 16-bit tanpa menggeser posisi buffer.
    fun feed(buffer: ByteBuffer, size: Int) {
        val start = buffer.position()
        var sum = 0.0
        var n = 0
        var i = 0
        while (i + 1 < size) {
            val v = buffer.getShort(start + i) / 32768.0
            sum += v * v
            n++
            i += 16
        }
        if (n > 0) level = sqrt(sum / n).toFloat()
    }
}
