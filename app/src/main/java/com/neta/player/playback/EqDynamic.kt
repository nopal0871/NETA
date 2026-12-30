package com.neta.player.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Mode Dynamic: ukur energi delapan rentang frekuensi, bandingkan dengan keseimbangan target,
// lalu geser koreksi pelan-pelan (maksimal 6 dB).
object EqDynamic {
    val FREQ = floatArrayOf(60f, 150f, 400f, 1000f, 2400f, 5000f, 10000f, 15000f)
    private val TARGET = floatArrayOf(3f, 2f, 1f, 0f, -1f, -2f, -3f, -4f)
    private const val STRENGTH = 0.6f
    private val level = DoubleArray(8)
    @Volatile private var valid = false
    private val corr = FloatArray(8)
    private var started = false

    var shown by mutableStateOf(List(8) { 0f })
        private set

    fun start() {
        if (started) return
        started = true
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            while (true) {
                delay(250)
                runCatching { tick() }
            }
        }
    }

    fun feed(ms: DoubleArray, seconds: Double) {
        var sum = 0.0
        for (v in ms) sum += v
        if (sum < 1e-9) return
        val a = if (valid) 1.0 - exp(-seconds / 2.5) else 1.0
        synchronized(level) { for (b in 0 until 8) level[b] += a * (ms[b] - level[b]) }
        valid = true
    }

    private fun tick() {
        if (!Eq.on || Eq.mode != 1 || !valid) return
        val db = DoubleArray(8)
        synchronized(level) { for (b in 0 until 8) db[b] = 10.0 * log10(level[b] + 1e-12) }
        val mean = db.average()
        var changed = 0f
        for (b in 0 until 8) {
            val c = (TARGET[b] - (db[b] - mean)).toFloat().coerceIn(-6f, 6f) * STRENGTH
            val nv = corr[b] + (c - corr[b]) * 0.12f
            changed = max(changed, abs(nv - corr[b]))
            corr[b] = nv
        }
        shown = corr.toList()
        if (changed > 0.02f) Eq.pushAll()
    }

    fun gainsFor(n: Int): FloatArray = FloatArray(n) { i ->
        val f = Eq.center(n, i)
        when {
            f <= FREQ[0] -> corr[0]
            f >= FREQ[7] -> corr[7]
            else -> {
                var k = 0
                while (k < 6 && f >= FREQ[k + 1]) k++
                val t = ln(f / FREQ[k]) / ln(FREQ[k + 1] / FREQ[k])
                corr[k] * (1 - t) + corr[k + 1] * t
            }
        }
    }
}

// Penyadap audio (tanpa mengubah suara) untuk mengukur spektrum bagi mode Dynamic.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SpectrumTap : BaseAudioProcessor() {
    private val nb = EqDynamic.FREQ.size
    private var channels = 0
    private var rate = 0
    private val c0 = DoubleArray(nb)
    private val ca1 = DoubleArray(nb)
    private val ca2 = DoubleArray(nb)
    private val z1 = DoubleArray(nb)
    private val z2 = DoubleArray(nb)
    private val acc = DoubleArray(nb)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        for (b in 0 until nb) {
            val f = min(EqDynamic.FREQ[b].toDouble(), rate * 0.4)
            val w0 = 2.0 * PI * f / rate
            val alpha = sin(w0) / (2.0 * 1.2)
            val a0 = 1.0 + alpha
            c0[b] = alpha / a0
            ca1[b] = -2.0 * cos(w0) / a0
            ca2[b] = (1.0 - alpha) / a0
            z1[b] = 0.0
            z2[b] = 0.0
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (Eq.on && Eq.mode == 1) analyze(inputBuffer, size)
        if (Beat.on) Beat.feed(inputBuffer, size)
        out.put(inputBuffer)
        out.flip()
    }

    private fun analyze(buf: ByteBuffer, size: Int) {
        val frames = size / (2 * channels)
        if (frames <= 0) return
        acc.fill(0.0)
        var pos = buf.position()
        for (i in 0 until frames) {
            var x = 0.0
            for (c in 0 until channels) {
                x += buf.getShort(pos).toDouble()
                pos += 2
            }
            x /= channels * 32768.0
            for (b in 0 until nb) {
                val y = c0[b] * x + z1[b]
                z1[b] = -ca1[b] * y + z2[b]
                z2[b] = -c0[b] * x - ca2[b] * y
                acc[b] += y * y
            }
        }
        for (b in 0 until nb) acc[b] /= frames.toDouble()
        EqDynamic.feed(acc, frames.toDouble() / rate)
    }
}
