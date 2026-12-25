package app.pointb

/**
 * A reader of the "protocol buffers" packing: the form map tiles and the live data of public
 * transport come in. A message is a row of fields, each a number (its name) and a value; a
 * value may be another message. Nothing of Android here.
 */
class Pbf(val bytes: ByteArray, var pos: Int, val end: Int) {
    fun more() = pos < end

    fun varint(): Long {
        var result = 0L
        var shift = 0
        while (pos < end) {
            val b = bytes[pos++].toInt()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 63) break
        }
        return result
    }

    fun key(): Int = varint().toInt()

    /** A message packed inside this one: its length, then its bytes. Never reaches beyond this one. */
    fun part(): Pbf {
        val len = varint().coerceIn(0L, (end - pos).toLong()).toInt()
        val p = Pbf(bytes, pos, pos + len)
        pos += len
        return p
    }

    fun string(): String {
        val len = varint().coerceIn(0L, (end - pos).toLong()).toInt()
        val s = String(bytes, pos, len, Charsets.UTF_8)
        pos += len
        return s
    }

    fun fixed32(): Int {
        if (pos + 4 > end) {
            pos = end
            return 0
        }
        val v = (bytes[pos].toInt() and 0xff) or ((bytes[pos + 1].toInt() and 0xff) shl 8) or
            ((bytes[pos + 2].toInt() and 0xff) shl 16) or ((bytes[pos + 3].toInt() and 0xff) shl 24)
        pos += 4
        return v
    }

    fun fixed64(): Long {
        val lo = fixed32().toLong() and 0xffffffffL
        val hi = fixed32().toLong() and 0xffffffffL
        return lo or (hi shl 32)
    }

    /** A packed list of whole numbers. */
    fun packed(): IntArray {
        val len = varint().coerceIn(0L, (end - pos).toLong()).toInt()
        val stop = pos + len
        val out = ArrayList<Int>()
        while (pos < stop) {
            var result = 0L
            var shift = 0
            while (pos < stop) {
                val b = bytes[pos++].toInt()
                result = result or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift > 63) break
            }
            out.add(result.toInt())
        }
        pos = stop
        return out.toIntArray()
    }

    fun skip(wire: Int) {
        when (wire) {
            0 -> varint()
            1 -> pos += 8
            2 -> {
                // the length is read first: it moves the place it is added to
                val len = varint().coerceIn(0L, (end - pos).toLong()).toInt()
                pos += len
            }
            5 -> pos += 4
            else -> pos = end       // a kind of field that does not exist: nothing after it can be read
        }
        if (pos > end) pos = end
    }
}
