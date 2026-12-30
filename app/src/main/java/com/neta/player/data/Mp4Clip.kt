package com.neta.player.data

import java.nio.ByteBuffer

// Membaca daftar segmen (sidx) audio MP4 supaya hanya bagian yang dipilih yang diunduh.
internal object Mp4Clip {
    // header = panjang ftyp+moov; from/length = rentang byte segmen; startMs = waktu lagu segmen pertama.
    class Plan(val header: Int, val from: Long, val length: Long, val startMs: Long)

    fun plan(head: ByteArray, startMs: Long, endMs: Long): Plan? {
        val b = ByteBuffer.wrap(head)
        var at = 0
        var moov = false
        while (at + 8 <= head.size) {
            val size = b.getInt(at).toLong() and 0xFFFFFFFFL
            val type = String(head, at + 4, 4, Charsets.US_ASCII)
            if (size < 8 || type == "moof") return null
            if (type == "moov") moov = true
            if (type == "sidx") {
                return if (moov && at + size <= head.size) segments(b, at, size.toInt(), startMs, endMs) else null
            }
            if (at + size > head.size) return null
            at += size.toInt()
        }
        return null
    }

    private fun segments(b: ByteBuffer, at: Int, size: Int, startMs: Long, endMs: Long): Plan? {
        fun u32(i: Int) = b.getInt(i).toLong() and 0xFFFFFFFFL
        val version = b.get(at + 8).toInt()
        val scale = u32(at + 16)
        if (scale <= 0) return null
        var p = at + 20
        val first: Long
        if (version == 0) {
            first = u32(p + 4)
            p += 8
        } else {
            first = b.getLong(p + 8)
            p += 16
        }
        val count = b.getShort(p + 2).toInt() and 0xFFFF
        p += 4
        if (p + count * 12 > at + size) return null
        var offset = at + size + first
        var time = 0L
        var from = -1L
        var to = -1L
        var clipStart = 0L
        repeat(count) {
            val ref = b.getInt(p)
            if (ref < 0) return null
            val bytes = ref.toLong()
            val duration = u32(p + 4)
            val begin = time * 1000 / scale
            val finish = (time + duration) * 1000 / scale
            if (finish > startMs && begin < endMs) {
                if (from < 0) {
                    from = offset
                    clipStart = begin
                }
                to = offset + bytes
            }
            offset += bytes
            time += duration
            p += 12
        }
        return if (from < 0) null else Plan(at, from, to - from, clipStart)
    }
}
