package app.pointb

/**
 * Just enough of a Mapbox Vector Tile reader to take the outlines of the buildings out of a
 * tile of the map: rings in tile units with the numbers each building carries.
 */
object Mvt {
    /** One outer ring of a polygon, as x0, y0, x1, y1, ... in tile units (y down), with its building's numbers. */
    class Ring(val xy: IntArray, val props: Map<String, Double>)

    class Layer(val extent: Int, val rings: List<Ring>)

    private class Reader(val b: ByteArray, var pos: Int, val end: Int) {
        fun more() = pos < end

        fun varint(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                val x = b[pos++].toInt() and 0xff
                result = result or ((x and 0x7f).toLong() shl shift)
                if (x and 0x80 == 0) return result
                shift += 7
            }
        }

        fun fixed32(): Int {
            val v = (b[pos].toInt() and 0xff) or ((b[pos + 1].toInt() and 0xff) shl 8) or
                ((b[pos + 2].toInt() and 0xff) shl 16) or ((b[pos + 3].toInt() and 0xff) shl 24)
            pos += 4
            return v
        }

        fun fixed64(): Long {
            val lo = fixed32().toLong() and 0xffffffffL
            val hi = fixed32().toLong() and 0xffffffffL
            return lo or (hi shl 32)
        }

        /** A length-delimited field: a reader over its bytes, and this one moved past it. */
        fun sub(): Reader {
            val n = varint().toInt()
            val r = Reader(b, pos, pos + n)
            pos += n
            return r
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> pos += 8
                2 -> {
                    val n = varint().toInt()
                    pos += n
                }
                5 -> pos += 4
                else -> throw IllegalStateException("wire type $wire")
            }
        }
    }

    /** The polygons of the layer [name] in a tile, or null if the tile has no such layer. */
    fun polygons(tile: ByteArray, name: String): Layer? {
        val t = Reader(tile, 0, tile.size)
        while (t.more()) {
            val key = t.varint().toInt()
            if (key ushr 3 == 3 && key and 7 == 2) {
                val layer = t.sub()
                read(layer, name)?.let { return it }
            } else {
                t.skip(key and 7)
            }
        }
        return null
    }

    private fun read(r: Reader, wanted: String): Layer? {
        // the name comes first in practice, but the format does not promise it: look for it first
        val start = r.pos
        var name: String? = null
        var extent = 4096
        while (r.more()) {
            val key = r.varint().toInt()
            when {
                key == (1 shl 3 or 2) -> {
                    val s = r.sub()
                    name = String(r.b, s.pos, s.end - s.pos, Charsets.UTF_8)
                }
                key == (5 shl 3 or 0) -> extent = r.varint().toInt()
                else -> r.skip(key and 7)
            }
        }
        if (name != wanted) return null
        val keys = ArrayList<String>()
        val values = ArrayList<Double?>()
        val features = ArrayList<Reader>()
        r.pos = start
        while (r.more()) {
            val key = r.varint().toInt()
            when (key) {
                2 shl 3 or 2 -> features.add(r.sub())
                3 shl 3 or 2 -> {
                    val s = r.sub()
                    keys.add(String(r.b, s.pos, s.end - s.pos, Charsets.UTF_8))
                }
                4 shl 3 or 2 -> {
                    val v = r.sub()
                    var value: Double? = null
                    while (v.more()) {
                        val k = v.varint().toInt()
                        when (k) {
                            2 shl 3 or 5 -> value = java.lang.Float.intBitsToFloat(v.fixed32()).toDouble()
                            3 shl 3 or 1 -> value = java.lang.Double.longBitsToDouble(v.fixed64())
                            4 shl 3 or 0 -> value = v.varint().toDouble()
                            5 shl 3 or 0 -> value = v.varint().toDouble()
                            6 shl 3 or 0 -> {
                                val z = v.varint()
                                value = ((z ushr 1) xor -(z and 1)).toDouble()
                            }
                            7 shl 3 or 0 -> value = v.varint().toDouble()
                            else -> v.skip(k and 7)
                        }
                    }
                    values.add(value)
                }
                else -> r.skip(key and 7)
            }
        }
        val rings = ArrayList<Ring>()
        for (f in features) {
            var type = 0
            var tags: Reader? = null
            var geometry: Reader? = null
            while (f.more()) {
                val key = f.varint().toInt()
                when (key) {
                    2 shl 3 or 2 -> tags = f.sub()
                    3 shl 3 or 0 -> type = f.varint().toInt()
                    4 shl 3 or 2 -> geometry = f.sub()
                    else -> f.skip(key and 7)
                }
            }
            if (type != 3 || geometry == null) continue
            val props = HashMap<String, Double>(4)
            if (tags != null) {
                while (tags.more()) {
                    val k = tags.varint().toInt()
                    val v = tags.varint().toInt()
                    val value = values.getOrNull(v) ?: continue
                    keys.getOrNull(k)?.let { props[it] = value }
                }
            }
            // the commands: move to, a run of line to, close; a ring with a positive area is an outer one
            var x = 0
            var y = 0
            var ring = IntArray(64)
            var n = 0
            while (geometry.more()) {
                val c = geometry.varint().toInt()
                val id = c and 7
                val count = c ushr 3
                when (id) {
                    1, 2 -> {
                        if (id == 1) n = 0
                        for (i in 0 until count) {
                            val dx = geometry.varint()
                            val dy = geometry.varint()
                            x += ((dx ushr 1) xor -(dx and 1)).toInt()
                            y += ((dy ushr 1) xor -(dy and 1)).toInt()
                            if (n + 2 > ring.size) ring = ring.copyOf(ring.size * 2)
                            ring[n++] = x
                            ring[n++] = y
                        }
                    }
                    7 -> {
                        var twice = 0L
                        val m = n / 2
                        for (i in 0 until m) {
                            val j = (i + 1) % m
                            twice += ring[i * 2].toLong() * ring[j * 2 + 1] - ring[j * 2].toLong() * ring[i * 2 + 1]
                        }
                        if (twice > 0 && m >= 3) rings.add(Ring(ring.copyOf(n), props))
                    }
                }
            }
        }
        return Layer(extent, rings)
    }
}
