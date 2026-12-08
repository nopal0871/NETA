package com.neta.player.playback

import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException

// Sebagian stream YouTube hanya mau diambil per potongan (Range terbatas).
class ChunkedDataSource(
    private val upstream: DataSource,
    private val chunkSize: Long,
    private val totalSize: Long
) : DataSource {
    private var spec: DataSpec? = null
    private var position = 0L
    private var remaining = 0L
    private var chunkRemaining = 0L

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length
        else totalSize - position
        chunkRemaining = 0
        if (remaining > 0) openChunk()
        return remaining
    }

    private fun openChunk() {
        upstream.close()
        val length = minOf(chunkSize, remaining)
        upstream.open(spec!!.buildUpon().setPosition(position).setLength(length).build())
        chunkRemaining = length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining <= 0) return C.RESULT_END_OF_INPUT
        if (chunkRemaining <= 0) openChunk()
        val count = upstream.read(buffer, offset, minOf(length.toLong(), chunkRemaining).toInt())
        if (count == C.RESULT_END_OF_INPUT) throw IOException("Stream ended early")
        position += count
        remaining -= count
        chunkRemaining -= count
        return count
    }

    override fun getUri() = upstream.uri

    override fun close() = upstream.close()
}
