package com.neta.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tanh

// Equalizer di dalam pemutar: satu filter puncak (biquad) per band, diproses sebelum buffer pemutaran.
// Gain dihaluskan per potongan 128 frame (sekitar 3 ms): cepat terdengar, tanpa bunyi klik.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class EqProcessor : BaseAudioProcessor() {
    private val maxBands = 32
    private val chunk = 128
    private var channels = 0
    private var rate = 0
    private val cur = FloatArray(maxBands)
    private var curPre = 0f
    private var preLin = 1.0
    private var lastN = -1
    private val b0 = DoubleArray(maxBands)
    private val b1 = DoubleArray(maxBands)
    private val b2 = DoubleArray(maxBands)
    private val a1 = DoubleArray(maxBands)
    private val a2 = DoubleArray(maxBands)
    private var z1 = DoubleArray(0)
    private var z2 = DoubleArray(0)
    private val act = IntArray(maxBands)
    private var nAct = 0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        z1 = DoubleArray(maxBands * channels)
        z2 = DoubleArray(maxBands * channels)
        cur.fill(0f)
        curPre = 0f
        lastN = -1
        return inputAudioFormat
    }

    private fun coef(i: Int, n: Int, gDb: Float) {
        val f = min(Eq.center(n, i).toDouble(), rate * 0.45)
        val bw = Eq.bandwidth(n) * 1.15
        val w0 = 2.0 * PI * f / rate
        val aa = 10.0.pow(gDb / 40.0)
        val alpha = sin(w0) * sinh(ln(2.0) / 2.0 * bw * w0 / sin(w0))
        val cw = cos(w0)
        val a0 = 1.0 + alpha / aa
        b0[i] = (1.0 + alpha * aa) / a0
        b1[i] = -2.0 * cw / a0
        b2[i] = (1.0 - alpha * aa) / a0
        a1[i] = -2.0 * cw / a0
        a2[i] = (1.0 - alpha / aa) / a0
    }

    private fun prepare(s: EqLive) {
        val n = s.n
        val reset = n != lastN
        if (reset) {
            lastN = n
            z1.fill(0.0)
            z2.fill(0.0)
        }
        val k = 0.3f
        var na = 0
        for (i in 0 until maxBands) {
            val tgt = if (s.on && i < n) s.gains[i] else 0f
            var g = cur[i]
            var changed = reset
            if (reset) {
                g = tgt
            } else if (g != tgt) {
                g += (tgt - g) * k
                if (abs(tgt - g) < 0.01f) g = tgt
                changed = true
            }
            cur[i] = g
            if (changed && i < n) coef(i, n, g)
            if (i < n && abs(g) >= 0.02f) act[na++] = i
        }
        nAct = na
        val tp = if (s.on) s.pre else 0f
        curPre += (tp - curPre) * k
        if (abs(tp - curPre) < 0.01f) curPre = tp
        preLin = 10.0.pow(curPre / 20.0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val s = Eq.live
        var idle = !s.on && curPre == 0f
        if (idle) for (g in cur) if (g != 0f) { idle = false; break }
        if (idle) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val frames = size / (2 * channels)
        var pos = inputBuffer.position()
        var done = 0
        while (done < frames) {
            val len = min(chunk, frames - done)
            prepare(s)
            if (nAct == 0 && curPre == 0f) {
                for (k in 0 until len * channels) {
                    out.putShort(inputBuffer.getShort(pos))
                    pos += 2
                }
            } else {
                for (f in 0 until len) {
                    for (c in 0 until channels) {
                        var x = inputBuffer.getShort(pos).toDouble() / 32768.0 * preLin
                        pos += 2
                        for (a in 0 until nAct) {
                            val b = act[a]
                            val zi = b * channels + c
                            val y = b0[b] * x + z1[zi]
                            z1[zi] = b1[b] * x - a1[b] * y + z2[zi]
                            z2[zi] = b2[b] * x - a2[b] * y
                            x = y
                        }
                        val ax = abs(x)
                        if (ax > 0.8) x = sign(x) * (0.8 + 0.2 * tanh((ax - 0.8) / 0.2))
                        out.putShort((x * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
                    }
                }
            }
            done += len
        }
        inputBuffer.position(pos)
        if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        out.flip()
    }
}
