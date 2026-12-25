package app.pointb

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Trees for the woods of the map in 3D. The map knows a wood only as a green outline; this
 * plants a tree in every cell of a fixed ground grid that falls inside one, so a tree stands
 * at the same spot whenever the place is looked at. Each tree is a stack of low slabs: a round
 * crown for a leafy tree, a cone for a conifer.
 */
object Trees {
    private const val M = 111_320.0
    private const val K = 0.63                 // cos of Calgary's latitude: keeps the grid square and fixed
    private const val CELL = 13.0              // metres between trees

    /** A wood: its outer rings and holes, each lon, lat, lon, lat, ... with a bounding box. */
    class Wood(val rings: List<DoubleArray>) {
        var west = 180.0
        var east = -180.0
        var south = 90.0
        var north = -90.0

        init {
            // every ring counts: a wood may come as several patches, each with a ring of its own
            for (ring in rings) {
                var i = 0
                while (i + 1 < ring.size) {
                    if (ring[i] < west) west = ring[i]
                    if (ring[i] > east) east = ring[i]
                    if (ring[i + 1] < south) south = ring[i + 1]
                    if (ring[i + 1] > north) north = ring[i + 1]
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
     *
     * A tree is a stack of low many-sided slabs, which is all the map can raise from the ground.
     * How many slabs and sides it gets depends on how near it is: within [rich] metres a crown
     * is rounded with care (it is looked at from close by), up to [mid] metres it is a simpler
     * round shape, and further away, where a tree is a few dots on the screen, two slabs do.
     * The slabs of a crown get lighter towards its top ("s", 0 dark to 1 light), which is what
     * makes it read as a round thing lit from above and not as a pile of boxes.
     */
    fun build(woods: List<Wood>, planted: List<DoubleArray>, lat: Double, lon: Double, radius: Double, limit: Int,
              rich: Double = 0.0, mid: Double = 0.0): String {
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
            val turn = ((seed ushr 13) and 7) * 0.13
            val conifer = if (kind < 0) (seed and 0x8000) != 0 || (seed and 0x100) != 0 else kind >= 3
            // the green of the tree: three of the leafy kind, one of the conifers
            val colour = if (conifer) 4 else 1 + ((seed ushr 11) and 3) % 3
            val detail = if (s[2] <= rich) 2 else if (s[2] <= mid) 1 else 0
            fun slab(r: Double, sides: Int, base: Double, top: Double, c: Int, shade: Double, twist: Double) {
                if (!first) sb.append(',')
                first = false
                sb.append("{\"type\":\"Feature\",\"properties\":{\"b\":").append(round1(base)).append(",\"h\":")
                    .append(round1(top)).append(",\"c\":").append(c).append(",\"s\":").append(round1(shade))
                    .append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[")
                for (i in 0..sides) {
                    val a = turn + twist + 2 * PI * (i % sides) / sides
                    if (i > 0) sb.append(',')
                    sb.append('[').append(round6(s[0] + r * cos(a) / (M * K))).append(',').append(round6(s[1] + r * sin(a) / M)).append(']')
                }
                sb.append("]]}}")
            }
            if (conifer) {
                // a cone: rings that get narrower to the top
                val r = crown * 1.05
                val foot = height * 0.14
                val rings = CONE[detail]
                val sides = intArrayOf(6, 7, 9)[detail]
                slab(0.26, if (detail == 2) 5 else 4, 0.0, height * 0.2, 0, 0.0, 0.0)
                for (i in 0 until rings) {
                    val lo = foot + (height - foot) * i / rings
                    val hi = foot + (height - foot) * (i + 1) / rings
                    // each ring as wide as the cone is at a third of the ring's own height
                    val wide = r * (1.0 - (i + 0.3) / rings).coerceAtLeast(0.12)
                    slab(wide, sides, lo, hi + 0.05, colour, 0.1 + 0.8 * i / (rings - 1.0), i * 0.35)
                }
            } else {
                // a ball, taller than wide: slabs as wide as the ball is at their height
                val r = crown * 1.25
                val tall = (seed and 0x400) != 0
                val foot = height * (if (tall) 0.26 else 0.34)
                val half = (height - foot) / 2
                val middle = foot + half
                val cuts = BALL[detail]
                val sides = intArrayOf(6, 8, 10)[detail]
                slab(if (detail == 2) 0.3 else 0.32, if (detail == 2) 5 else 4, 0.0, foot + half * 0.35, 0, 0.0, 0.0)
                for (i in 0 until cuts.size - 1) {
                    val t = (cuts[i] + cuts[i + 1]) / 2
                    val wide = r * Math.sqrt(1.0 - t * t)
                    slab(wide, sides, middle + half * cuts[i], middle + half * cuts[i + 1] + 0.05, colour,
                        (i + 0.5) / (cuts.size - 1.0), i * 0.3)
                }
            }
        }
        sb.append("]}")
        return sb.toString()
    }

    /**
     * Where a ball-shaped crown is cut into slabs, from its bottom (-1) to its top (1), for a
     * tree far away, at a middle distance and near. Near the top the cuts are closer: there the
     * ball narrows fastest, and that is the side the map is looked at from.
     */
    private val BALL = arrayOf(
        doubleArrayOf(-1.0, 0.25, 1.0),
        doubleArrayOf(-1.0, -0.35, 0.4, 1.0),
        doubleArrayOf(-1.0, -0.66, -0.28, 0.22, 0.54, 0.78, 0.93, 1.0),
    )

    /** The rings of a conifer far away, at a middle distance and near. */
    private val CONE = intArrayOf(2, 3, 7)

    private fun round1(v: Double): String = (Math.round(v * 10) / 10.0).toString()

    private fun round6(v: Double): String = (Math.round(v * 1_000_000) / 1_000_000.0).toString()
}
