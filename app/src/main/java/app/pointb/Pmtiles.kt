package app.pointb

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/**
 * Reads tiles out of the map's PMTiles archive (version 3), the same file the map draws from.
 * Safe to use from several threads at once.
 */
class Pmtiles(file: File) {
    private val channel = RandomAccessFile(file, "r").channel
    private val rootOffset: Long
    private val rootLength: Long
    private val leafOffset: Long
    private val dataOffset: Long
    private val dirGzip: Boolean
    private val tileGzip: Boolean
    val maxZoom: Int

    private class Entry(val tileId: Long, val offset: Long, val length: Int, val runLength: Long)

    private val root: Array<Entry>
    private val leaves = object : LinkedHashMap<Long, Array<Entry>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Array<Entry>>?): Boolean = size > 24
    }

    init {
        val h = read(0, 127)
        h.order(ByteOrder.LITTLE_ENDIAN)
        val magic = ByteArray(7)
        h.get(magic)
        require(String(magic, Charsets.US_ASCII) == "PMTiles" && h.get(7).toInt() == 3) { "not a PMTiles v3 archive" }
        rootOffset = h.getLong(8)
        rootLength = h.getLong(16)
        leafOffset = h.getLong(40)
        dataOffset = h.getLong(56)
        dirGzip = h.get(97).toInt() == 2
        tileGzip = h.get(98).toInt() == 2
        maxZoom = h.get(101).toInt()
        root = directory(rootOffset, rootLength.toInt())
    }

    private fun read(offset: Long, length: Int): ByteBuffer {
        val buf = ByteBuffer.allocate(length)
        var at = offset
        while (buf.hasRemaining()) {
            val n = channel.read(buf, at)
            if (n < 0) break
            at += n
        }
        buf.flip()
        return buf
    }

    private fun bytes(offset: Long, length: Int, gzip: Boolean): ByteArray {
        val raw = read(offset, length).array()
        return if (gzip) GZIPInputStream(ByteArrayInputStream(raw), 65536).use { it.readBytes() } else raw
    }

    private fun directory(offset: Long, length: Int): Array<Entry> {
        val d = bytes(offset, length, dirGzip)
        var pos = 0
        fun varint(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                val b = d[pos++].toInt() and 0xff
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
            }
        }
        val n = varint().toInt()
        val ids = LongArray(n)
        var last = 0L
        for (i in 0 until n) {
            last += varint()
            ids[i] = last
        }
        val runs = LongArray(n) { varint() }
        val lengths = IntArray(n) { varint().toInt() }
        val offsets = LongArray(n)
        for (i in 0 until n) {
            val v = varint()
            offsets[i] = if (v == 0L && i > 0) offsets[i - 1] + lengths[i - 1] else v - 1
        }
        return Array(n) { Entry(ids[it], offsets[it], lengths[it], runs[it]) }
    }

    private fun find(entries: Array<Entry>, id: Long): Entry? {
        var lo = 0
        var hi = entries.size - 1
        var best = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (entries[mid].tileId <= id) {
                best = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (best < 0) return null
        val e = entries[best]
        // a pointer to a leaf directory, or tiles [tileId, tileId + runLength)
        return if (e.runLength == 0L || id < e.tileId + e.runLength) e else null
    }

    /** The tile, unpacked, or null if the archive does not have it. */
    fun tile(z: Int, x: Int, y: Int): ByteArray? {
        val id = tileId(z, x, y)
        var dir = root
        for (depth in 0 until 4) {
            val e = find(dir, id) ?: return null
            if (e.runLength > 0) return bytes(dataOffset + e.offset, e.length, tileGzip)
            val key = leafOffset + e.offset
            dir = synchronized(leaves) { leaves[key] } ?: directory(key, e.length).also { synchronized(leaves) { leaves[key] = it } }
        }
        return null
    }

    companion object {
        /** The number of a tile along the Hilbert curve of its zoom, after all the tiles of the zooms above. */
        fun tileId(z: Int, x: Int, y: Int): Long {
            var acc = 0L
            for (i in 0 until z) acc += 1L shl (2 * i)
            var px = x.toLong()
            var py = y.toLong()
            var d = 0L
            var s = (1L shl z) / 2
            while (s > 0) {
                val rx = if (px and s > 0) 1L else 0L
                val ry = if (py and s > 0) 1L else 0L
                d += s * s * ((3 * rx) xor ry)
                if (ry == 0L) {
                    if (rx == 1L) {
                        px = s - 1 - px
                        py = s - 1 - py
                    }
                    val t = px
                    px = py
                    py = t
                }
                s /= 2
            }
            return acc + d
        }
    }
}
