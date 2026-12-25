package app.pointb

import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.sinh

/**
 * Reads TomTom's traffic as it comes for a square of the map (a "vector tile"): the lines of
 * the roads, each with the speed of its traffic as a share of the free road's speed. The app
 * asks for these squares itself along a route, so the route shows its jams whether the traffic
 * is switched on for the whole map or not.
 *
 * Nothing of Android here: the whole of it can be tried out on a desk.
 */
object FlowTiles {

    /** The layer of the tile that holds the traffic. */
    private const val LAYER = "Traffic flow"

    /** The speed as a share of the free road's speed: the older service names it one way, the newer one another. */
    private val LEVEL_TAGS = arrayOf("traffic_level", "relative_speed")
    private const val CLOSED_TAG = "road_closure"

    /** The largest zoom the app asks for along a route: every road with traffic data is in it. */
    const val ZOOM_MAX = 14
    const val ZOOM_MIN = 10

    /**
     * How near a traffic line of a tile of this zoom has to run to the route to be the same
     * road, metres: at a smaller scale the lines are drawn more roughly.
     */
    fun near(zoom: Int): Double = when {
        zoom >= 13 -> RouteJams.NEAR
        zoom == 12 -> 24.0
        zoom == 11 -> 34.0
        else -> RouteJams.FAR
    }

    /** The address of a tile, without the key (the key is added when the request is made). */
    fun address(orbis: Boolean, z: Int, x: Int, y: Int): String = if (orbis) {
        "https://api.tomtom.com/maps/orbis/traffic/flow/vector/tile/$z/$x/$y?apiVersion=2"
    } else {
        "https://api.tomtom.com/traffic/map/4/tile/flow/relative/$z/$x/$y.pbf?margin=0.05"
    }

    /**
     * The traffic lines of one tile, each in the direction its cars drive, with their places
     * on the Earth. A tile that is empty, or is not a tile at all, gives no lines.
     */
    fun read(data: ByteArray, z: Int, x: Int, y: Int): List<RouteJams.Flow> {
        val bytes = if (data.size > 2 && data[0] == 0x1f.toByte() && data[1] == 0x8b.toByte()) {
            GZIPInputStream(ByteArrayInputStream(data)).use { it.readBytes() }
        } else {
            data
        }
        val out = ArrayList<RouteJams.Flow>()
        try {
            val tile = Pbf(bytes, 0, bytes.size)
            while (tile.more()) {
                val key = tile.key()
                if (key ushr 3 == 3 && key and 7 == 2) layer(tile.part(), z, x, y, out) else tile.skip(key and 7)
            }
        } catch (e: RuntimeException) {
            // not a tile after all: what could be read of it stays
        }
        return out
    }

    private fun layer(l: Pbf, z: Int, x: Int, y: Int, out: ArrayList<RouteJams.Flow>) {
        var name = ""
        var extent = 4096
        val keys = ArrayList<String>()
        val values = ArrayList<Any?>()
        val features = ArrayList<IntArray>()       // where each feature begins and ends
        while (l.more()) {
            val key = l.key()
            val field = key ushr 3
            val wire = key and 7
            when {
                field == 1 && wire == 2 -> name = l.string()
                field == 2 && wire == 2 -> {
                    val f = l.part()
                    features.add(intArrayOf(f.pos, f.end))
                }
                field == 3 && wire == 2 -> keys.add(l.string())
                field == 4 && wire == 2 -> values.add(value(l.part()))
                field == 5 && wire == 0 -> extent = l.varint().toInt()
                else -> l.skip(wire)
            }
        }
        if (name != LAYER || extent <= 0) return
        val scale = (1 shl z).toDouble()
        for (range in features) {
            val f = Pbf(l.bytes, range[0], range[1])
            var type = 0
            var tags: IntArray? = null
            var geometry: IntArray? = null
            while (f.more()) {
                val key = f.key()
                val field = key ushr 3
                val wire = key and 7
                when {
                    field == 2 && wire == 2 -> tags = f.packed()
                    field == 3 && wire == 0 -> type = f.varint().toInt()
                    field == 4 && wire == 2 -> geometry = f.packed()
                    else -> f.skip(wire)
                }
            }
            if (type != 2 || geometry == null) continue
            var level: Double? = null
            var closed = false
            val t = tags
            if (t != null) {
                var i = 0
                while (i + 1 < t.size) {
                    val k = keys.getOrNull(t[i]) ?: ""
                    val v = values.getOrNull(t[i + 1])
                    if (k in LEVEL_TAGS) {
                        level = when (v) {
                            is Number -> v.toDouble()
                            is String -> v.toDoubleOrNull()
                            else -> null
                        } ?: level
                    } else if (k == CLOSED_TAG) {
                        closed = v != false && v != "false"
                    }
                    i += 2
                }
            }
            if (level == null && !closed) continue
            // the drawing commands: move to a point, lines from it to the next ones; each "move" begins a line
            var cx = 0
            var cy = 0
            var line = ArrayList<Double>()
            fun flush() {
                if (line.size >= 4) out.add(RouteJams.Flow(line.toDoubleArray(), level ?: 0.0, closed))
                line = ArrayList()
            }
            fun point() {
                val wx = (x + cx.toDouble() / extent) / scale
                val wy = (y + cy.toDouble() / extent) / scale
                line.add(wx * 360.0 - 180.0)
                line.add(Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * wy)))))
            }
            var i = 0
            while (i < geometry.size) {
                val command = geometry[i] and 7
                var count = geometry[i] ushr 3
                i++
                if (command == 1 || command == 2) {
                    while (count > 0 && i + 1 < geometry.size) {
                        cx += zigzag(geometry[i])
                        cy += zigzag(geometry[i + 1])
                        i += 2
                        if (command == 1) flush()
                        point()
                        count--
                    }
                } else if (command != 7) {
                    break       // not a drawing we know
                }
            }
            flush()
        }
    }

    private fun value(v: Pbf): Any? {
        var out: Any? = null
        while (v.more()) {
            val key = v.key()
            val wire = key and 7
            when (key ushr 3) {
                1 -> if (wire == 2) out = v.string() else v.skip(wire)
                2 -> if (wire == 5) out = java.lang.Float.intBitsToFloat(v.fixed32()).toDouble() else v.skip(wire)
                3 -> if (wire == 1) out = java.lang.Double.longBitsToDouble(v.fixed64()) else v.skip(wire)
                4, 5 -> if (wire == 0) out = v.varint().toDouble() else v.skip(wire)
                6 -> if (wire == 0) {
                    val n = v.varint()
                    out = ((n ushr 1) xor -(n and 1)).toDouble()
                } else {
                    v.skip(wire)
                }
                7 -> if (wire == 0) out = v.varint() != 0L else v.skip(wire)
                else -> v.skip(wire)
            }
        }
        return out
    }

    private fun zigzag(n: Int): Int = (n ushr 1) xor -(n and 1)

    /** A reader of the "protocol buffers" packing that the tiles come in. */
    private class Pbf(val bytes: ByteArray, var pos: Int, val end: Int) {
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
                2 -> pos += varint().coerceIn(0L, (end - pos).toLong()).toInt()
                5 -> pos += 4
                else -> pos = end       // a kind of field that does not exist: nothing after it can be read
            }
            if (pos > end) pos = end
        }
    }
}
