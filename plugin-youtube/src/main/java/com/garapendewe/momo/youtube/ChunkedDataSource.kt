package com.garapendewe.momo.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener

/** The arithmetic of reading a stream piece by piece (kept apart from the player's classes so it can be tested). */
object ChunkPlan {
    /** How many bytes to ask for next, from [position]; [end] is where the read stops, or -1 if not known yet. */
    fun next(position: Long, end: Long, chunk: Long): Long =
        if (end < 0) chunk else (end - position).coerceIn(0, chunk)

    /** The whole size from a `Content-Range: bytes a-b/size` header, or -1 when it does not say. */
    fun total(contentRange: String?): Long =
        contentRange?.substringAfterLast('/', "")?.trim()?.toLongOrNull() ?: -1
}

/**
 * Reads an HTTP stream as a series of small bounded requests instead of one open-ended one.
 *
 * The video site serves the first few megabytes of an open-ended download quickly and then slows it to a crawl:
 * measured on the owner's phone (2026-11-14), a 720p video played 8.5 seconds and then froze for 23. A request for
 * a bounded piece is not slowed, so the player's one long read becomes many [chunk]-sized ones; to the player it is
 * still one stream.
 */
@OptIn(UnstableApi::class)
class ChunkedDataSource(private val upstream: HttpDataSource, private val chunk: Long) : DataSource {

    private var spec: DataSpec? = null
    private var position = 0L
    private var end = -1L
    private var left = 0L
    private var open = false

    override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        end = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.position + dataSpec.length else -1
        openPiece()
        return if (end >= 0) end - dataSpec.position else C.LENGTH_UNSET.toLong()
    }

    private fun openPiece() {
        val length = ChunkPlan.next(position, end, chunk)
        upstream.open(spec!!.buildUpon().setPosition(position).setLength(length).build())
        open = true
        left = length
        if (end < 0) {
            val total = ChunkPlan.total(upstream.responseHeaders["Content-Range"]?.firstOrNull())
            if (total >= 0) end = total
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (left == 0L) {
            if (end >= 0 && position >= end) return C.RESULT_END_OF_INPUT
            upstream.close(); open = false
            try {
                openPiece()
            } catch (e: HttpDataSource.InvalidResponseCodeException) {
                if (e.responseCode == 416) return C.RESULT_END_OF_INPUT // past the end of a stream whose size was not told
                throw e
            }
        }
        val read = upstream.read(buffer, offset, minOf(length.toLong(), left).toInt())
        if (read == C.RESULT_END_OF_INPUT) return C.RESULT_END_OF_INPUT // the piece came up short: the stream ended
        position += read
        left -= read
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        if (open) { upstream.close(); open = false }
        left = 0
    }

    class Factory(private val upstream: HttpDataSource.Factory, private val chunk: Long = 1024L * 1024L) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource(), chunk)
    }
}
