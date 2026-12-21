package com.neta.player.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.neta.player.data.Track
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Gelombang untuk pratinjau crossfade.
 * - peaks(): gelombang ASLI dari berkas unduhan (null bila belum diunduh atau gagal dibaca).
 * - decorative(): gelombang PERKIRAAN (acak tetap per lagu), hanya hiasan sampai lagunya diunduh.
 */
object Waveform {
    private val cache = object : LinkedHashMap<String, FloatArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, FloatArray>?): Boolean = size > 24
    }

    // HIASAN: bukan data audio. Deterministik dari teks benih supaya lagu yang sama selalu sama.
    fun decorative(seedText: String, bars: Int): FloatArray {
        var seed = seedText.hashCode().toLong() * 6364136223846793005L + 1442695040888963407L
        var smooth = 0.5f
        return FloatArray(bars) {
            seed = seed * 6364136223846793005L + 1442695040888963407L
            val r = ((seed ushr 33) % 1000L).toInt() / 1000f
            smooth = smooth * 0.6f + r * 0.4f
            0.2f + 0.8f * smooth
        }
    }

    fun peaks(context: Context, track: Track, fromEnd: Boolean, windowMs: Long, bars: Int): FloatArray? {
        val key = "${track.videoId}|$fromEnd|$windowMs|$bars"
        synchronized(cache) { cache[key]?.let { return it } }
        val uri = com.neta.player.data.Downloads.uriFor(track.videoId) ?: return null
        val out = try {
            decode(context, uri, fromEnd, windowMs, bars)
        } catch (e: Throwable) {
            android.util.Log.w("Waveform", "gagal: $e")
            null
        }
        if (out == null) return null
        synchronized(cache) { cache[key] = out }
        return out
    }

    private fun decode(context: Context, uri: Uri, fromEnd: Boolean, windowMs: Long, bars: Int): FloatArray? {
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
            val winUs = windowMs * 1000L
            val startUs = if (fromEnd) maxOf(0L, totalUs - winUs) else 0L
            val spanUs = minOf(winUs, totalUs - startUs)
            if (spanUs <= 0L) return null

            ex.selectTrack(ti)
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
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
            val deadline = System.nanoTime() + 8_000_000_000L

            while (!outDone && System.nanoTime() < deadline) {
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii) ?: return null
                        val n = ex.readSampleData(buf, 0)
                        val st = ex.sampleTime
                        if (n < 0 || st > startUs + spanUs + 300_000L) {
                            c.queueInputBuffer(ii, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, st, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                if (oi >= 0) {
                    val ob = c.getOutputBuffer(oi)
                    if (ob != null && info.size > 0 && channels > 0 && rate > 0) {
                        ob.order(ByteOrder.nativeOrder())
                        val bytesPer = if (floatPcm) 4 else 2
                        val frames = info.size / (bytesPer * channels)
                        val step = maxOf(1, rate / 8000)
                        var f = 0
                        while (f < frames) {
                            val tUs = info.presentationTimeUs + f * 1_000_000L / rate
                            if (tUs >= startUs) {
                                val idx = ((tUs - startUs) * bars / spanUs).toInt()
                                if (idx in 0 until bars) {
                                    var a = 0f
                                    for (ch in 0 until channels) {
                                        val pos = info.offset + (f * channels + ch) * bytesPer
                                        val v = if (floatPcm) abs(ob.getFloat(pos)) else abs(ob.getShort(pos).toInt()) / 32768f
                                        if (v > a) a = v
                                    }
                                    sums[idx] += (a * a).toDouble()
                                    counts[idx]++
                                }
                            }
                            f += step
                        }
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outDone = true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                }
            }

            val rms = FloatArray(bars) { i -> if (counts[i] > 0) sqrt(sums[i] / counts[i]).toFloat() else 0f }
            val m = rms.max()
            if (m < 1e-4f) return null
            return FloatArray(bars) { i -> sqrt(rms[i] / m).coerceIn(0.04f, 1f) }
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }
}
