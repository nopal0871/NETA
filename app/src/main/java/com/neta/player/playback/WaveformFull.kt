package com.neta.player.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.neta.player.data.Downloads
import com.neta.player.data.Track
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Gelombang SELURUH lagu (lagu unduhan), 2 batang per detik, disimpan di berkas kecil.
 * cached(): cepat, hanya membaca simpanan. load(): decode bila belum ada (panggil di thread IO).
 */
object WaveformFull {
    const val PER_SEC = 2

    private val mem = object : LinkedHashMap<String, FloatArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean = size > 16
    }

    private fun fileFor(context: Context, videoId: String): File {
        val dir = File(context.filesDir, "wave")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, videoId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".w")
    }

    fun cached(context: Context, videoId: String): FloatArray? {
        synchronized(mem) { mem[videoId]?.let { return it } }
        val f = fileFor(context, videoId)
        if (!f.exists() || f.length() < 20L) return null
        val b = try {
            f.readBytes()
        } catch (e: Throwable) {
            return null
        }
        val out = FloatArray(b.size) { (b[it].toInt() and 0xFF) / 255f }
        synchronized(mem) { mem[videoId] = out }
        return out
    }

    fun load(context: Context, track: Track): FloatArray? {
        cached(context, track.videoId)?.let { return it }
        val uri = Downloads.uriFor(track.videoId) ?: return null
        val out = try {
            decode(context, uri)
        } catch (e: Throwable) {
            android.util.Log.w("WaveformFull", "gagal: $e")
            null
        } ?: return null
        try {
            fileFor(context, track.videoId).writeBytes(
                ByteArray(out.size) { (out[it] * 255f).toInt().coerceIn(0, 255).toByte() }
            )
        } catch (e: Throwable) {
            android.util.Log.w("WaveformFull", "simpan gagal: $e")
        }
        synchronized(mem) { mem[track.videoId] = out }
        return out
    }

    private fun decode(context: Context, uri: Uri): FloatArray? {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            var ti = -1
            for (i in 0 until ex.trackCount) {
                if (ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    ti = i
                    break
                }
            }
            if (ti < 0) return null
            val fmt = ex.getTrackFormat(ti)
            if (!fmt.containsKey(MediaFormat.KEY_DURATION)) return null
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return null
            val totalUs = fmt.getLong(MediaFormat.KEY_DURATION)
            if (totalUs <= 0L) return null
            val bars = ((totalUs / 1_000_000L).toInt() * PER_SEC).coerceIn(20, 4000)

            ex.selectTrack(ti)
            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var floatPcm = false
            val sums = DoubleArray(bars)
            val counts = IntArray(bars)
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            val deadline = System.nanoTime() + 40_000_000_000L

            while (!outDone && System.nanoTime() < deadline) {
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii) ?: return null
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val ob = c.getOutputBuffer(oi)
                    if (ob != null && info.size > 0 && channels > 0 && rate > 0) {
                        ob.order(ByteOrder.nativeOrder())
                        val bp = if (floatPcm) 4 else 2
                        val frames = info.size / (bp * channels)
                        val step = max(1, rate / 4000)
                        var f = 0
                        while (f < frames) {
                            val tUs = info.presentationTimeUs + f * 1_000_000L / rate
                            val idx = (tUs * bars / totalUs).toInt()
                            if (idx in 0 until bars) {
                                var a = 0f
                                for (ch in 0 until channels) {
                                    val pos = info.offset + (f * channels + ch) * bp
                                    a += if (floatPcm) abs(ob.getFloat(pos)) else abs(ob.getShort(pos).toInt()) / 32768f
                                }
                                a /= channels
                                sums[idx] += (a * a).toDouble()
                                counts[idx]++
                            }
                            f += step
                        }
                    }
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    c.releaseOutputBuffer(oi, false)
                }
            }
            if (!outDone) return null

            val rms = FloatArray(bars)
            var peak = 0f
            for (i in 0 until bars) {
                rms[i] = if (counts[i] > 0) sqrt(sums[i] / counts[i]).toFloat() else (if (i > 0) rms[i - 1] else 0f)
                if (rms[i] > peak) peak = rms[i]
            }
            if (peak <= 0f) return null
            return FloatArray(bars) { ((rms[it] / peak).pow(0.6f)).coerceIn(0.05f, 1f) }
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { ex.release() } catch (_: Throwable) {}
        }
    }
}
