package com.neta.player.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Filter low-pass (biquad) untuk gaya Sweep. cutoffHz <= 0 berarti audio lewat tanpa diubah.
// Hanya aktif untuk PCM 16-bit; format lain dilewati supaya pemutaran tidak terganggu.
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SweepFilter : BaseAudioProcessor() {
    @Volatile
    var cutoffHz = 0f

    private var channels = 0
    private var rate = 0
    private var z1 = FloatArray(0)
    private var z2 = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount < 1) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        z1 = FloatArray(channels)
        z2 = FloatArray(channels)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        val fc = cutoffHz
        if (fc <= 0f || fc >= rate * 0.45f) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val w0 = 2.0 * PI * fc / rate
        val alpha = sin(w0) / (2.0 * 0.9)
        val cw = cos(w0)
        val a0 = 1.0 + alpha
        val b0 = ((1.0 - cw) / 2.0 / a0).toFloat()
        val b1 = ((1.0 - cw) / a0).toFloat()
        val a1 = (-2.0 * cw / a0).toFloat()
        val a2 = ((1.0 - alpha) / a0).toFloat()
        val frames = size / (2 * channels)
        var pos = inputBuffer.position()
        for (i in 0 until frames) {
            for (c in 0 until channels) {
                val x = inputBuffer.getShort(pos).toFloat()
                pos += 2
                val y = b0 * x + z1[c]
                z1[c] = b1 * x - a1 * y + z2[c]
                z2[c] = b0 * x - a2 * y
                out.putShort(y.coerceIn(-32768f, 32767f).toInt().toShort())
            }
        }
        inputBuffer.position(pos)
        if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        out.flip()
    }
}
