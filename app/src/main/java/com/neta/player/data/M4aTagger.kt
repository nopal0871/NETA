package com.neta.player.data

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Menulis tag ke berkas M4A (judul, artis, cover, lirik) tanpa mengubah audionya.
 * Aman: hasil ditulis ke berkas sementara, diperiksa, baru menggantikan aslinya.
 * Mengembalikan false bila apa pun tidak cocok; berkas asli tetap utuh.
 */
object M4aTagger {
    private class Top(val type: String, val start: Long, val size: Long, val hdr: Int)
    private class Kid(val type: String, val start: Int, val end: Int)

    private fun u32(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or (b[o + 3].toLong() and 0xFF)

    private fun put32(b: ByteArray, o: Int, v: Long) {
        b[o] = (v shr 24).toByte(); b[o + 1] = (v shr 16).toByte()
        b[o + 2] = (v shr 8).toByte(); b[o + 3] = v.toByte()
    }

    private fun fourcc(b: ByteArray, o: Int) = String(b, o, 4, Charsets.ISO_8859_1)

    private fun scan(raf: RandomAccessFile): List<Top>? {
        val out = ArrayList<Top>()
        val len = raf.length()
        var pos = 0L
        val h = ByteArray(16)
        while (pos < len) {
            if (len - pos < 8) return null
            raf.seek(pos)
            raf.readFully(h, 0, 8)
            var size = u32(h, 0)
            val t = fourcc(h, 4)
            var hdr = 8
            if (size == 1L) {
                if (len - pos < 16) return null
                raf.readFully(h, 8, 8)
                size = (u32(h, 8) shl 32) or u32(h, 12)
                hdr = 16
            } else if (size == 0L) {
                size = len - pos
            }
            if (size < hdr || pos + size > len) return null
            out.add(Top(t, pos, size, hdr))
            pos += size
        }
        return out
    }

    private fun kids(b: ByteArray, from: Int, to: Int): List<Kid>? {
        val out = ArrayList<Kid>()
        var p = from
        while (p < to) {
            if (to - p < 8) return null
            val size = u32(b, p)
            if (size < 8 || p + size > to) return null
            out.add(Kid(fourcc(b, p + 4), p, (p + size).toInt()))
            p += size.toInt()
        }
        return out
    }

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        var n = 8
        for (p in parts) n += p.size
        val o = ByteArrayOutputStream(n)
        val d = DataOutputStream(o)
        d.writeInt(n)
        d.write(type.toByteArray(Charsets.ISO_8859_1))
        for (p in parts) d.write(p)
        return o.toByteArray()
    }

    private fun item(type: String, flag: Int, payload: ByteArray): ByteArray {
        val head = byteArrayOf(0, 0, 0, flag.toByte(), 0, 0, 0, 0)
        return box(type, box("data", head, payload))
    }

    private fun patchOffsets(b: ByteArray, from: Int, to: Int, delta: Long): Boolean {
        val ks = kids(b, from, to) ?: return false
        for (k in ks) {
            when (k.type) {
                "trak", "mdia", "minf", "stbl" -> if (!patchOffsets(b, k.start + 8, k.end, delta)) return false
                "stco" -> {
                    val n = u32(b, k.start + 12).toInt()
                    if (n < 0 || k.start + 16L + n * 4L > k.end) return false
                    for (i in 0 until n) {
                        val o = k.start + 16 + i * 4
                        val v = u32(b, o) + delta
                        if (v < 0 || v > 0xFFFFFFFFL) return false
                        put32(b, o, v)
                    }
                }
                "co64" -> {
                    val n = u32(b, k.start + 12).toInt()
                    if (n < 0 || k.start + 16L + n * 8L > k.end) return false
                    for (i in 0 until n) {
                        val o = k.start + 16 + i * 8
                        val v = ((u32(b, o) shl 32) or u32(b, o + 4)) + delta
                        if (v < 0) return false
                        put32(b, o, v shr 32)
                        put32(b, o + 4, v and 0xFFFFFFFFL)
                    }
                }
            }
        }
        return true
    }

    private fun copy(src: RandomAccessFile, from: Long, to: Long, out: OutputStream) {
        val buf = ByteArray(256 * 1024)
        var pos = from
        src.seek(from)
        while (pos < to) {
            val n = src.read(buf, 0, minOf(buf.size.toLong(), to - pos).toInt())
            if (n < 0) throw IOException("eof")
            out.write(buf, 0, n)
            pos += n
        }
    }

    private fun duration(f: File): String? {
        val r = android.media.MediaMetadataRetriever()
        return try {
            r.setDataSource(f.path)
            r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    /** Teks lirik untuk tag: LRC bila berwaktu, polos bila tidak, null bila kosong. */
    fun lyricsText(l: Lyrics?): String? {
        if (l == null || l.lines.isEmpty()) return null
        val sb = StringBuilder()
        for (ln in l.lines) {
            if (l.synced) {
                val cs = (ln.timeMs / 10).toInt()
                sb.append('[')
                    .append(String.format(java.util.Locale.US, "%02d:%02d.%02d", cs / 6000, (cs / 100) % 60, cs % 100))
                    .append(']')
            }
            sb.append(ln.text).append('\n')
        }
        return sb.toString().trim().ifEmpty { null }
    }

    private fun build(
        file: File, tmp: File, title: String, artist: String, lyrics: String?, cover: ByteArray?
    ): Pair<List<String>, Long>? {
        RandomAccessFile(file, "r").use { raf ->
            val top = scan(raf) ?: return null
            if (top.firstOrNull()?.type != "ftyp") return null
            val moovs = top.filter { it.type == "moov" }
            if (moovs.size != 1) return null
            val moov = moovs[0]
            if (moov.hdr != 8 || moov.size > 16L * 1024 * 1024) return null
            val old = ByteArray(moov.size.toInt())
            raf.seek(moov.start)
            raf.readFully(old)

            val ks = kids(old, 8, old.size) ?: return null
            val body = ByteArrayOutputStream()
            val udtaKeep = ByteArrayOutputStream()
            for (k in ks) {
                if (k.type == "udta") {
                    val uk = kids(old, k.start + 8, k.end) ?: return null
                    for (u in uk) if (u.type != "meta") udtaKeep.write(old, u.start, u.end - u.start)
                } else {
                    body.write(old, k.start, k.end - k.start)
                }
            }

            val items = ByteArrayOutputStream()
            items.write(item("\u00A9nam", 1, title.toByteArray(Charsets.UTF_8)))
            if (artist.isNotBlank()) items.write(item("\u00A9ART", 1, artist.toByteArray(Charsets.UTF_8)))
            if (!lyrics.isNullOrBlank()) items.write(item("\u00A9lyr", 1, lyrics.toByteArray(Charsets.UTF_8)))
            val cv = cover?.takeIf { it.size in 100..6_000_000 }
            if (cv != null) {
                val flag = when {
                    cv[0] == 0xFF.toByte() && cv[1] == 0xD8.toByte() -> 13
                    cv[0] == 0x89.toByte() && cv[1] == 0x50.toByte() -> 14
                    else -> 0
                }
                if (flag != 0) items.write(item("covr", flag, cv))
            }
            val hdlr = box(
                "hdlr", ByteArray(4), ByteArray(4), "mdir".toByteArray(Charsets.ISO_8859_1),
                "appl".toByteArray(Charsets.ISO_8859_1) + ByteArray(8), ByteArray(1)
            )
            val meta = box("meta", ByteArray(4), hdlr, box("ilst", items.toByteArray()))
            udtaKeep.write(meta)
            body.write(box("udta", udtaKeep.toByteArray()))
            val newMoov = box("moov", body.toByteArray())
            val delta = newMoov.size.toLong() - moov.size

            val fragmented = top.any { it.type == "moof" }
            val firstMdat = top.firstOrNull { it.type == "mdat" }
            if (!fragmented && firstMdat != null && moov.start < firstMdat.start) {
                if (!patchOffsets(newMoov, 8, newMoov.size, delta)) return null
            }

            tmp.outputStream().buffered().use { out ->
                copy(raf, 0, moov.start, out)
                out.write(newMoov)
                copy(raf, moov.start + moov.size, raf.length(), out)
            }
            return Pair(top.map { it.type }, delta)
        }
    }

    fun tag(file: File, title: String, artist: String, lyrics: String?, cover: ByteArray?): Boolean {
        val tmp = File(file.parentFile, file.name + ".tag")
        return try {
            val (types, delta) = build(file, tmp, title, artist, lyrics, cover) ?: return false
            if (tmp.length() != file.length() + delta) return false
            val after = RandomAccessFile(tmp, "r").use { r -> scan(r)?.map { it.type } }
            if (after != types) return false
            val d0 = duration(file)
            val d1 = duration(tmp)
            if (d0 != null && d0 != d1) return false
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (e: Exception) {
            android.util.Log.w("M4aTagger", "gagal: $e")
            false
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
