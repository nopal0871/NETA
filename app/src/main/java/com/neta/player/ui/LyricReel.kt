package com.neta.player.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import com.neta.player.data.Downloads
import com.neta.player.data.LyricCard
import com.neta.player.data.LyricLine
import com.neta.player.data.Track
import com.neta.player.playback.NetaPlayer
import java.io.File
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive

// Video story 9:16 berisi lirik reff, bergerak mengikuti gaya lirik yang sedang dipakai, dengan lagunya.
internal object LyricReel {
    private const val W = 720
    private const val H = 1280
    private const val FPS = 30
    private const val PAD = 48f
    private const val TOP = 250f
    private const val BOTTOM = 1150f
    private const val ANCHOR = (TOP + BOTTOM) / 2

    // Cari bagian yang barisnya paling sering berulang: biasanya reff.
    fun chorus(lines: List<LyricLine>, lengthMs: Long): Int {
        if (lines.isEmpty()) return 0
        val keys = lines.map { l -> l.text.lowercase().filter { it.isLetterOrDigit() } }
        val times = keys.groupingBy { it }.eachCount()
        var best = 0
        var bestScore = 0
        for (i in lines.indices) {
            var score = 0
            var j = i
            while (j < lines.size && lines[j].timeMs - lines[i].timeMs < lengthMs) {
                score += (times[keys[j]] ?: 1) - 1
                j++
            }
            if (score > bestScore) {
                bestScore = score
                best = i
            }
        }
        return best
    }

    class Scene(
        val track: Track, art: Bitmap?, lines: List<LyricLine>, val style: Int, val align: Int
    ) {
        val starts = lines.map { it.timeMs }
        private val ends = lines.mapIndexed { i, l ->
            val guess = l.timeMs + (l.text.length * 90L).coerceIn(1500L, 8000L)
            maxOf(min(guess, (lines.getOrNull(i + 1)?.timeMs ?: Long.MAX_VALUE) - 80), l.timeMs + 600)
        }
        private val spans = lines.map { wordSpans(it.text) }
        private val width = (W - 2 * PAD).toInt()
        private val layouts = lines.map { line ->
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 50f
                typeface = Typeface.DEFAULT_BOLD
            }
            StaticLayout.Builder.obtain(line.text, 0, line.text.length, paint, width)
                .setAlignment(
                    when (align) {
                        1 -> Layout.Alignment.ALIGN_CENTER
                        2 -> Layout.Alignment.ALIGN_OPPOSITE
                        else -> Layout.Alignment.ALIGN_NORMAL
                    }
                )
                .setLineSpacing(0f, 1.1f)
                .build()
        }
        private val centers = FloatArray(layouts.size).also { out ->
            var y = 0f
            layouts.forEachIndexed { i, l ->
                out[i] = y + l.height / 2f
                y += l.height + 44f
            }
        }
        private val background = paintBackground(art)
        private val header = paintHeader(art)

        private fun paintBackground(art: Bitmap?): Bitmap {
            val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(LyricCard.tone(art))
            if (art != null) {
                val soft = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(art, 8, 8, true), 96, 96, true)
                val p = Paint(Paint.FILTER_BITMAP_FLAG)
                p.alpha = 120
                c.drawBitmap(soft, null, RectF((W - H) / 2f, 0f, (W + H) / 2f, H.toFloat()), p)
            }
            val dark = Paint()
            dark.shader = LinearGradient(0f, 0f, 0f, H.toFloat(), 0x22000000, 0x99000000.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), dark)
            return out
        }

        // Cover, judul, artis, dan watermark di kiri; digambar sekali.
        private fun paintHeader(art: Bitmap?): Bitmap {
            val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            val cover = RectF(PAD, 80f, PAD + 140f, 220f)
            c.save()
            c.clipPath(Path().apply { addRoundRect(cover, 24f, 24f, Path.Direction.CW) })
            if (art != null) c.drawBitmap(art, null, cover, Paint(Paint.FILTER_BITMAP_FLAG)) else c.drawColor(0x33FFFFFF)
            c.restore()
            val x = cover.right + 24f
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG)
            p.color = Color.WHITE
            p.textSize = 36f
            p.typeface = Typeface.DEFAULT_BOLD
            c.drawText(TextUtils.ellipsize(track.title, p, W - PAD - x, TextUtils.TruncateAt.END).toString(), x, 144f, p)
            p.textSize = 28f
            p.typeface = Typeface.DEFAULT
            p.color = 0xC0FFFFFF.toInt()
            c.drawText(TextUtils.ellipsize(track.artist, p, W - PAD - x, TextUtils.TruncateAt.END).toString(), x, 186f, p)
            p.textSize = 24f
            c.drawText("generated from", PAD, 1214f, p)
            val logo = PAD + p.measureText("generated from") + 14f
            LyricCard.logo(c, logo, 1184f, 42f)
            p.textSize = 30f
            p.typeface = Typeface.DEFAULT_BOLD
            p.color = Color.WHITE
            c.drawText("NETA", logo + 54f, 1216f, p)
            return out
        }

        // now = waktu lirik dalam milidetik.
        fun draw(c: Canvas, now: Long) {
            c.drawBitmap(background, 0f, 0f, null)
            val active = starts.indexOfLast { it <= now }
            val at = active.coerceAtLeast(0)
            val t = if (active < 0) 0f else ((now - starts[at]) / 420f).coerceIn(0f, 1f)
            val ease = 1f - (1f - t) * (1f - t) * (1f - t)
            val from = centers[(at - 1).coerceAtLeast(0)]
            val scroll = from + (centers[at] - from) * ease

            c.save()
            c.clipRect(0f, TOP, W.toFloat(), BOTTOM)
            layouts.forEachIndexed { i, layout ->
                val y = ANCHOR + centers[i] - scroll - layout.height / 2f
                if (y > BOTTOM || y + layout.height < TOP) return@forEachIndexed
                val glow = if (i == active) ease else if (i == active - 1) 1f - ease else 0f
                val dist = abs(i - at)
                if (style == 1 && i > at) return@forEachIndexed
                if (style == 3 && dist > 1) return@forEachIndexed
                val small = when (style) { 3 -> 0.78f; 4 -> 0.92f; 2 -> 0.9f - 0.02f * min(dist, 3); else -> 0.86f }
                val scale = small + (1f - small) * glow
                val pivot = when (align) { 1 -> width / 2f; 2 -> width.toFloat(); else -> 0f }
                c.save()
                c.translate(PAD, y)
                c.scale(scale, scale, pivot, layout.height / 2f)
                line(c, i, layout, now, glow, dist)
                c.restore()
            }
            c.restore()
            c.drawBitmap(header, 0f, 0f, null)
        }

        private fun line(c: Canvas, i: Int, layout: StaticLayout, now: Long, glow: Float, dist: Int) {
            val rest = when (style) {
                2 -> if (dist <= 1) 0.55f else if (dist == 2) 0.38f else 0.26f
                3 -> 0.4f
                4 -> 0.45f
                else -> 0.4f
            }
            fun paint(alpha: Float) {
                layout.paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
                layout.draw(c)
            }
            if (style != 1 && glow <= 0.001f) {
                paint(rest)
                return
            }
            val start = starts[i].toFloat()
            val dur = (ends[i] - starts[i]).coerceAtLeast(1).toFloat()
            spans[i].forEach { word ->
                val wordStart = start + dur * word.from
                val wordDur = (dur * (word.to - word.from)).coerceAtLeast(1f)
                val sung = ((now - wordStart) / wordDur).coerceIn(0f, 1f)
                val row = layout.getLineForOffset(word.start)
                val left = layout.getPrimaryHorizontal(word.start)
                val right = if (word.end < layout.text.length && layout.getLineForOffset(word.end) == row)
                    layout.getPrimaryHorizontal(word.end) else layout.getLineRight(row)
                val top = layout.getLineTop(row).toFloat()
                val bottom = layout.getLineBottom(row).toFloat()
                var dy = 0f
                var alpha = rest * (1f - glow) + (if (style == 4) 0.45f else 0.5f) * glow
                var lit = 0f
                when (style) {
                    1 -> {
                        val enter = ((now - (wordStart - 450f)) / 450f).coerceIn(0f, 1f)
                        if (enter <= 0f) return@forEach
                        val eased = 1f - (1f - enter) * (1f - enter)
                        dy = 90f * (1f - eased)
                        alpha = (0.4f + 0.6f * sung) * eased * (0.45f + 0.55f * glow)
                    }
                    2, 3 -> alpha += (1f - alpha) * sung * glow
                    4 -> {
                        alpha += (1f - alpha) * sung * glow
                        val hop = ((now - wordStart) / (wordDur + 250f)).coerceIn(0f, 1f)
                        dy = -18f * sin(PI.toFloat() * hop) * glow
                    }
                    else -> {
                        alpha = 0.4f
                        lit = sung
                    }
                }
                c.save()
                c.translate(0f, dy)
                c.clipRect(left - 4f, top - 6f, right + 4f, bottom)
                paint(alpha)
                c.restore()
                if (lit > 0f) {
                    c.save()
                    c.clipRect(left, top, left + (right - left) * lit, bottom)
                    paint(0.4f + 0.6f * glow)
                    c.restore()
                }
            }
        }

        fun preview(now: Long): Bitmap =
            Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { draw(Canvas(it), now) }
    }

    // Audio AAC: dari unduhan bila ada, kalau tidak hanya potongan yang dipilih yang diambil.
    // Long = waktu lagu (ms) pada sampel pertama.
    private suspend fun audio(
        context: Context, track: Track, startMs: Long, endMs: Long, onDownload: (Float) -> Unit
    ): Pair<MediaExtractor, Long> {
        fun open(uri: Uri): MediaExtractor? {
            val ex = MediaExtractor()
            val ok = runCatching {
                ex.setDataSource(context, uri, null)
                (0 until ex.trackCount).firstOrNull {
                    ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
                }?.also { ex.selectTrack(it) } != null
            }.getOrDefault(false)
            if (ok) return ex
            ex.release()
            return null
        }
        Downloads.init(context)
        Downloads.uriFor(track.videoId)?.let { uri -> open(uri)?.let { return it to 0L } }
        val dir = File(context.cacheDir, "reel").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, track.videoId + ".m4a")
        val job = coroutineContext
        onDownload(0f)
        val from = NetaPlayer.downloadClip(track.videoId, file, startMs, endMs, { !job.isActive }, onDownload)
        if (from != null) open(Uri.fromFile(file))?.let { return it to from }
        // Format tanpa daftar segmen atau potongan tak terbaca: terpaksa unduh utuh.
        NetaPlayer.downloadTo(track.videoId, file, cancelled = { !job.isActive }, onProgress = onDownload)
        val full = open(Uri.fromFile(file)) ?: error("this song has no AAC audio for video")
        return full to 0L
    }

    // startMs/endMs dalam waktu audio; offset = geseran lirik per lagu.
    suspend fun video(
        context: Context, scene: Scene, startMs: Long, endMs: Long, offset: Long, onProgress: (Int, String) -> Unit
    ): File {
        // Unduhan lagu = 0-30%, render = sampai 97%, sisanya menempel musik.
        var base = 0
        onProgress(0, "Getting the song...")
        val (extractor, clipStartMs) = audio(context, scene.track, startMs, endMs) {
            base = 30
            onProgress((it.coerceIn(0f, 1f) * 30).toInt(), "Downloading the song...")
        }
        val file = File(File(context.cacheDir, "share").apply { mkdirs() }, "neta-reel.mp4")
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        try {
            val sound = extractor.getTrackFormat(extractor.sampleTrackIndex.coerceAtLeast(0))
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val mux = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            val info = MediaCodec.BufferInfo()
            var video = -1
            var audio = -1
            var written = 0

            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!end || ++idle > 300) return
                    } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        video = mux.addTrack(codec.outputFormat)
                        audio = mux.addTrack(sound)
                        mux.start()
                    } else if (i >= 0) {
                        val buf = codec.getOutputBuffer(i)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && video >= 0) {
                            info.presentationTimeUs = written * 1_000_000L / FPS
                            mux.writeSampleData(video, buf, info)
                            written++
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }

            val frames = ((endMs - startMs) * FPS / 1000).toInt()
            for (n in 0 until frames) {
                coroutineContext.ensureActive()
                onProgress(base + n * (97 - base) / frames, "Rendering the video...")
                val canvas = surface.lockHardwareCanvas()
                scene.draw(canvas, startMs + n * 1000L / FPS - offset + LEAD_MS)
                surface.unlockCanvasAndPost(canvas)
                drain(false)
                Thread.sleep(10)
            }
            codec.signalEndOfInputStream()
            drain(true)
            check(written > 0) { "video encoder produced no frames" }

            onProgress(97, "Adding the music...")
            // Tanpa seekTo: di MP4 bersegmen seek bisa meleset beberapa detik. Lewati sampel satu per satu.
            val buffer = ByteBuffer.allocate(256 * 1024)
            val first = extractor.sampleTime
            var sounds = 0
            while (true) {
                coroutineContext.ensureActive()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val time = clipStartMs * 1000 + extractor.sampleTime - first
                if (time > endMs * 1000) break
                if (time >= startMs * 1000) {
                    info.set(0, size, time - startMs * 1000, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    mux.writeSampleData(audio, buffer, info)
                    sounds++
                }
                extractor.advance()
            }
            check(sounds > 0) { "no audio in the chosen part" }
            mux.stop()
            surface.release()
            onProgress(100, "Done")
        } finally {
            runCatching { muxer?.release() }
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
        }
        return file
    }

    fun share(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
        val intent = Intent(Intent.ACTION_SEND).setType("video/mp4")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri("neta", uri)
        context.startActivity(Intent.createChooser(intent, "Share story").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun save(context: Context, file: File): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "neta-story-${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NETA")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
            context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        }.isSuccess
    }
}
