package app.pointb

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Trees for the woods of the map in 3D. The map knows a wood only as a green outline; this
 * plants a tree in every cell of a fixed ground grid that falls inside one, so a tree stands
 * at the same spot whenever the place is looked at. Each tree is a few low prisms.
 */
object Trees {
    private const val M = 111_320.0
    private const val K = 0.63                 // cos of Calgary's latitude: keeps the grid square and fixed
    private const val CELL = 13.0              // metres between trees

    /** A wood: its outer ring and holes, each lon, lat, lon, lat, ... with a bounding box. */
    class Wood(val rings: List<DoubleArray>) {
        var west = 180.0
        var east = -180.0
        var south = 90.0
        var north = -90.0

        init {
            val outer = rings.firstOrNull()
            if (outer != null) {
                var i = 0
                while (i + 1 < outer.size) {
                    if (outer[i] < west) west = outer[i]
                    if (outer[i] > east) east = outer[i]
                    if (outer[i + 1] < south) south = outer[i + 1]
                    if (outer[i + 1] > north) north = outer[i + 1]
                    i += 2
                }
            }
        }

        fun holds(lon: Double, lat: Double): Boolean {
            if (lon < west || lon > east || lat < south || lat > north) return false
            var inside = false
            for (ring in rings) {
                var j = ring.size - 2
                var i = 0
                while (i + 1 < ring.size) {
                    val yi = ring[i + 1]
                    val yj = ring[j + 1]
                    if ((yi > lat) != (yj > lat) && lon < (ring[j] - ring[i]) * (lat - yi) / (yj - yi) + ring[i]) inside = !inside
                    j = i
                    i += 2
                }
            }
            return inside
        }
    }

    private fun hash(a: Long, b: Long): Long {
        var h = a * 73856093L xor b * 19349663L
        h = h xor (h ushr 13)
        h *= 1274126177L
        return h xor (h ushr 16)
    }

    /** The city's own trees as dots for the flat map: [planted] holds lon, lat, kind (0..2 leafy, 3..5 conifer). */
    fun points(planted: List<DoubleArray>): String {
        val sb = StringBuilder(planted.size * 110)
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        for ((i, t) in planted.withIndex()) {
            val kind = t[2].toInt()
            if (i > 0) sb.append(',')
            sb.append("{\"type\":\"Feature\",\"properties\":{\"c\":").append(if (kind >= 3) 1 else 2)
                .append(",\"r\":").append(doubleArrayOf(2.0, 3.0, 4.2)[kind % 3])
                .append("},\"geometry\":{\"type\":\"Point\",\"coordinates\":[").append(t[0]).append(',').append(t[1]).append("]}}")
        }
        sb.append("]}")
        return sb.toString()
    }

    /**
     * GeoJSON of the trees within [radius] metres of a point, at most [limit] of them, the nearest
     * first: the city's own trees ([planted]: lon, lat, kind) and the ones planted into [woods].
     */
    fun build(woods: List<Wood>, planted: List<DoubleArray>, lat: Double, lon: Double, radius: Double, limit: Int): String {
        val cy0 = floor((lat * M - radius) / CELL).toLong()
        val cy1 = floor((lat * M + radius) / CELL).toLong()
        val cx0 = floor((lon * M * K - radius) / CELL).toLong()
        val cx1 = floor((lon * M * K + radius) / CELL).toLong()
        val spots = ArrayList<DoubleArray>()          // lon, lat, distance, hash, kind (-1 = any)
        for (t in planted) {
            val d = hypot((t[0] - lon) * M * K, (t[1] - lat) * M)
            if (d > radius) continue
            val h = hash(Math.round(t[0] * 1e6), Math.round(t[1] * 1e6))
            spots.add(doubleArrayOf(t[0], t[1], d, ((h ushr 16) and 0xFFFF).toDouble(), t[2]))
        }
        for (cy in cy0..cy1) {
            for (cx in cx0..cx1) {
                val h = hash(cx, cy)
                val y = (cy + 0.15 + 0.7 * ((h and 0xFF) / 255.0)) * CELL
                val x = (cx + 0.15 + 0.7 * (((h ushr 8) and 0xFF) / 255.0)) * CELL
                val pLat = y / M
                val pLon = x / (M * K)
                val d = hypot(x - lon * M * K, y - lat * M)
                if (d > radius) continue
                var inWood = false
                for (w in woods) {
                    if (w.holds(pLon, pLat)) {
                        inWood = true
                        break
                    }
                }
                if (inWood) spots.add(doubleArrayOf(pLon, pLat, d, ((h ushr 16) and 0xFFFF).toDouble(), -1.0))
            }
        }
        spots.sortBy { it[2] }
        val sb = StringBuilder(spots.size.coerceAtMost(limit) * 900)
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (s in spots.take(limit)) {
            val seed = s[3].toInt()
            val kind = s[4].toInt()
            val vary = (seed and 0x3F) / 63.0
            // a tree of the city's inventory has its real size and kind; one of a wood is anyone's guess
            val height = when (if (kind < 0) -1 else kind % 3) {
                0 -> 4.5 + vary * 1.5
                1 -> 7.0 + vary * 2.5
                2 -> 10.0 + vary * 3.5
                else -> 6.5 + vary * 5.0
            }
            val crown = when (if (kind < 0) -1 else kind % 3) {
                0 -> 1.4
                1 -> 2.2
                2 -> 3.0
                else -> 1.9 + ((seed ushr 6) and 0x1F) / 31.0 * 1.2
            }
            val colour = 1 + ((seed ushr 11) and 3)
            val turn = ((seed ushr 13) and 7) * 0.13
            val conifer = if (kind < 0) (seed and 0x8000) != 0 || (seed and 0x100) != 0 else kind >= 3
            fun prism(r: Double, sides: Int, base: Double, top: Double, c: Int) {
                if (!first) sb.append(',')
                first = false
                sb.append("{\"type\":\"Feature\",\"properties\":{\"b\":").append(round1(base)).append(",\"h\":")
                    .append(round1(top)).append(",\"c\":").append(c).append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[")
                for (i in 0..sides) {
                    val a = turn + 2 * PI * (i % sides) / sides
                    if (i > 0) sb.append(',')
                    sb.append('[').append(round6(s[0] + r * cos(a) / (M * K))).append(',').append(round6(s[1] + r * sin(a) / M)).append(']')
                }
                sb.append("]]}}")
            }
            if (conifer) {
                prism(0.3, 4, 0.0, height * 0.22, 0)
                prism(crown, 6, height * 0.2, height * 0.52, colour)
                prism(crown * 0.68, 6, height * 0.5, height * 0.78, colour)
                prism(crown * 0.36, 6, height * 0.76, height, colour)
            } else {
                prism(0.32, 4, 0.0, height * 0.4, 0)
                prism(crown * 1.1, 6, height * 0.36, height * 0.8, colour)
                prism(crown * 0.7, 6, height * 0.78, height * 0.96, colour)
            }
        }
        sb.append("]}")
        return sb.toString()
    }

    private fun round1(v: Double): String = (Math.round(v * 10) / 10.0).toString()

    private fun round6(v: Double): String = (Math.round(v * 1_000_000) / 1_000_000.0).toString()
}
