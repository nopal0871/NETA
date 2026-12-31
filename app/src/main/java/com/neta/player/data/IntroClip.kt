package com.neta.player.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.neta.player.playback.NetaPlayer
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Awal lagu dalam bentuk PCM supaya durasinya presisi (0,2 detik) dan bisa diputar berulang.
internal class IntroClip private constructor(
    private val pcm: ShortArray, private val rate: Int, private val channels: Int, private val start: Int
) {
    private var out: AudioTrack? = null

    fun play(seconds: Float) {
        stop()
        val count = minOf((seconds * rate).toInt() * channels, pcm.size - start)
        if (count <= 0) return
        val part = pcm.copyOfRange(start, start + count)
        val fade = minOf(rate / 200, count / channels)
        for (f in 0 until fade) for (c in 0 until channels) {
            val i = count - (f + 1) * channels + c
            part[i] = (part[i] * f / fade).toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                    .setChannelMask(if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(count * 2)
            .build()
        track.write(part, 0, count)
        track.play()
        out = track
    }

    fun stop() {
        out?.release()
        out = null
    }

    companion object {
        suspend fun load(context: Context, track: Track): IntroClip = withContext(Dispatchers.IO) {
            Downloads.init(context)
            val saved = Downloads.uriFor(track.videoId)
            if (saved != null) return@withContext decode(context, saved)
            val dir = File(context.cacheDir, "arena").apply { mkdirs() }
            val file = File(dir, "clip.m4a")
            file.delete()
            try {
                NetaPlayer.downloadClip(track.videoId, file, 0L, 15_000L, { false }) {}
                    ?: NetaPlayer.downloadTo(track.videoId, file) {}
                decode(context, Uri.fromFile(file))
            } finally {
                file.delete()
            }
        }

        private fun decode(context: Context, uri: Uri): IntroClip {
            val source = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                source.setDataSource(context, uri, null)
                val index = (0 until source.trackCount).first {
                    source.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                }
                source.selectTrack(index)
                val format = source.getTrackFormat(index)
                var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val dec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
                codec = dec
                dec.configure(format, null, null, 0)
                dec.start()
                val info = MediaCodec.BufferInfo()
                val chunks = ArrayList<ShortArray>()
                var total = 0
                var fed = false
                var idle = 0
                while (total < rate * channels * 16 && idle < 500) {
                    if (!fed) {
                        val i = dec.dequeueInputBuffer(5_000L)
                        if (i >= 0) {
                            val size = source.readSampleData(dec.getInputBuffer(i)!!, 0)
                            if (size < 0) {
                                dec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                fed = true
                            } else {
                                dec.queueInputBuffer(i, 0, size, source.sampleTime, 0)
                                source.advance()
                            }
                        }
                    }
                    val o = dec.dequeueOutputBuffer(info, 5_000L)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        rate = dec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = dec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else if (o >= 0) {
                        val buffer = dec.getOutputBuffer(o)!!
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val shorts = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val chunk = ShortArray(shorts.remaining())
                        shorts.get(chunk)
                        chunks.add(chunk)
                        total += chunk.size
                        dec.releaseOutputBuffer(o, false)
                        idle = 0
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    } else idle++
                }
                val pcm = ShortArray(total)
                var at = 0
                chunks.forEach {
                    it.copyInto(pcm, at)
                    at += it.size
                }
                check(total > 0) { "no audio" }
                // Lewati hening di awal supaya 0,2 detik pertama sudah berbunyi.
                var start = 0
                val limit = minOf(total, rate * channels * 6)
                while (start < limit && abs(pcm[start].toInt()) < 500) start++
                if (start >= limit) start = 0
                return IntroClip(pcm, rate, channels, start - start % channels)
            } finally {
                runCatching { codec?.stop() }
                codec?.release()
                source.release()
            }
        }
    }
}
