package com.neta.player.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

// Foto bergerak: kartu mengambang dan berayun 3 detik, watermark muncul dari bawah.
object MotionPhoto {
    private const val FPS = 30
    private const val FRAMES = 90

    class Scene(
        val photo: Bitmap, val art: Bitmap?, val title: String?, val artist: String,
        val x: Float, val y: Float, val scale: Float
    )

    fun still(s: Scene, soft: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(s.photo.width, s.photo.height, Bitmap.Config.ARGB_8888)
        PhotoCard.draw(
            Canvas(out), out.width.toFloat(), out.height.toFloat(), s.photo, soft, s.art,
            s.title, s.artist, s.x, s.y, s.scale
        )
        return out
    }

    private fun video(context: Context, s: Scene): File {
        val long = max(s.photo.width, s.photo.height)
        val k = if (long > 1280) 1280f / long else 1f
        val w = max(16, (s.photo.width * k).toInt() / 16 * 16)
        val h = max(16, (s.photo.height * k).toInt() / 16 * 16)
        val small = Bitmap.createScaledBitmap(s.photo, w, h, true)
        val soft = PhotoCard.blur(small)
        val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(frame)

        val file = File(File(context.cacheDir, "share").apply { mkdirs() }, "neta-live.mp4")
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 6_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var muxer: MediaMuxer? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            val mux = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = mux
            val info = MediaCodec.BufferInfo()
            var track = -1
            var written = 0

            fun drain(end: Boolean) {
                var idle = 0
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                    if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        if (!end || ++idle > 300) return
                    } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = mux.addTrack(codec.outputFormat)
                        mux.start()
                    } else if (i >= 0) {
                        val buf = codec.getOutputBuffer(i)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0 && track >= 0) {
                            info.presentationTimeUs = written * 1_000_000L / FPS
                            mux.writeSampleData(track, buf, info)
                            written++
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }

            val all = Rect(0, 0, w, h)
            for (n in 0 until FRAMES) {
                val t = n.toFloat() / FPS
                val phase = (2 * PI * n / FRAMES).toFloat()
                val rise = ((t - 0.3f) / 1.1f).coerceIn(0f, 1f)
                PhotoCard.draw(
                    canvas, w.toFloat(), h.toFloat(), small, soft, s.art, s.title, s.artist,
                    s.x, s.y + sin(phase) * 0.014f, s.scale, cos(phase) * 2f,
                    1f - (1f - rise) * (1f - rise)
                )
                val c = surface.lockHardwareCanvas()
                c.drawBitmap(frame, null, all, null)
                surface.unlockCanvasAndPost(c)
                drain(false)
                Thread.sleep(15)
            }
            codec.signalEndOfInputStream()
            drain(true)
            check(written > 0) { "video encoder produced no frames" }
            mux.stop()
            surface.release()
        } finally {
            runCatching { muxer?.release() }
            runCatching { codec.stop() }
            codec.release()
        }
        return file
    }

    // Motion Photo: JPEG + XMP GCamera + MP4 ditempel di belakang.
    private fun motionJpeg(context: Context, s: Scene, soft: Bitmap): ByteArray {
        val mp4 = video(context, s).readBytes()
        val jpg = ByteArrayOutputStream().also { still(s, soft).compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
        val xmp = """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/" GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1" GCamera:MotionPhotoPresentationTimestampUs="1500000" GCamera:MicroVideo="1" GCamera:MicroVideoVersion="1" GCamera:MicroVideoOffset="${mp4.size}"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="${mp4.size}" Item:Padding="0"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>"""
        val payload = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + xmp.toByteArray()
        val len = payload.size + 2
        var at = 2
        if (jpg[2] == 0xFF.toByte() && jpg[3] == 0xE0.toByte()) {
            at = 4 + ((jpg[4].toInt() and 255) shl 8) + (jpg[5].toInt() and 255)
        }
        val out = ByteArrayOutputStream()
        out.write(jpg, 0, at)
        out.write(0xFF)
        out.write(0xE1)
        out.write(len shr 8)
        out.write(len and 255)
        out.write(payload)
        out.write(jpg, at, jpg.size - at)
        out.write(mp4)
        return out.toByteArray()
    }

    fun saveLive(context: Context, s: Scene, soft: Bitmap): String {
        if (Build.VERSION.SDK_INT < 29) return "Saving needs Android 10, use Share video"
        val bytes = motionJpeg(context, s, soft)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "MVIMG_neta_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "DCIM/NETA")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
        return "Live photo saved to DCIM/NETA"
    }

    fun saveVideo(context: Context, s: Scene): String {
        if (Build.VERSION.SDK_INT < 29) return "Saving needs Android 10, use Share video"
        val file = video(context, s)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "neta-${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NETA")
        }
        val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        return "Video saved to Movies/NETA"
    }

    private fun send(context: Context, file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".share", file)
        val intent = Intent(Intent.ACTION_SEND).setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri("neta", uri)
        context.startActivity(Intent.createChooser(intent, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun sharePhoto(context: Context, image: Bitmap) {
        val file = File(File(context.cacheDir, "share").apply { mkdirs() }, "neta-photo.jpg")
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        send(context, file, "image/jpeg")
    }

    fun shareVideo(context: Context, s: Scene) = send(context, video(context, s), "video/mp4")
}
