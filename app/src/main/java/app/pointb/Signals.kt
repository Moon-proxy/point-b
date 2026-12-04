package app.pointb

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Traffic lights along a route.
 *
 * The data pack lists every light as a point of the road network, some of them with the
 * direction of travel they apply to (a light mapped at the stop line of one approach).
 * A route line runs exactly through the points of the roads it uses, so a light belongs
 * to the route when it lies on the line and faces the direction of travel. Lights of one
 * junction (both carriageways, the pedestrian crossings around it) count as one; a
 * pedestrian-crossing light away from any junction counts on its own.
 */
object Signals {

    /** [bearing] < 0: applies to every direction. [crossing]: the light of a pedestrian crossing. */
    class Light(val lat: Double, val lon: Double, val bearing: Double, val crossing: Boolean)

    private const val ON_LINE_M = 4.0         // a light this close to the line is on the route
    // Measured along real routes: vehicle lights of one junction are up to ~15 m apart, the
    // nearest junctions 60 m; crossing lights sit up to ~45 m from the lights of their junction.
    private const val SAME_JUNCTION_M = 40.0
    private const val CROSSING_OF_JUNCTION_M = 55.0
    private const val M_PER_DEG = 111_320.0
    private const val CELL_LAT = 0.0006
    private const val CELL_LON = 0.001

    private class Hit(val along: Double, val lat: Double, val lon: Double, val crossing: Boolean)

    /**
     * [coords] is the route as lon, lat, lon, lat, ... Returns one entry per junction with
     * lights, in the order of travel: lon, lat, metres from the start of the route.
     */
    fun along(coords: DoubleArray, lights: List<Light>): List<DoubleArray> {
        if (coords.size < 4 || lights.isEmpty()) return emptyList()
        val grid = HashMap<Long, ArrayList<Int>>()
        for ((i, l) in lights.withIndex()) {
            grid.getOrPut(cell(floor(l.lat / CELL_LAT).toInt(), floor(l.lon / CELL_LON).toInt())) { ArrayList() }.add(i)
        }
        val k = cos(Math.toRadians(coords[1]))
        val best = arrayOfNulls<Hit>(lights.size)
        val bestDist = DoubleArray(lights.size) { Double.MAX_VALUE }
        var travelled = 0.0
        var i = 0
        while (i + 3 < coords.size) {
            val lon1 = coords[i]
            val lat1 = coords[i + 1]
            val lon2 = coords[i + 2]
            val lat2 = coords[i + 3]
            i += 2
            val dx = (lon2 - lon1) * k * M_PER_DEG
            val dy = (lat2 - lat1) * M_PER_DEG
            val len = hypot(dx, dy)
            if (len < 0.01) continue
            val heading = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
            val cy1 = floor(minOf(lat1, lat2) / CELL_LAT).toInt() - 1
            val cy2 = floor(maxOf(lat1, lat2) / CELL_LAT).toInt() + 1
            val cx1 = floor(minOf(lon1, lon2) / CELL_LON).toInt() - 1
            val cx2 = floor(maxOf(lon1, lon2) / CELL_LON).toInt() + 1
            for (cy in cy1..cy2) {
                for (cx in cx1..cx2) {
                    val bucket = grid[cell(cy, cx)] ?: continue
                    for (idx in bucket) {
                        val l = lights[idx]
                        val px = (l.lon - lon1) * k * M_PER_DEG
                        val py = (l.lat - lat1) * M_PER_DEG
                        val t = ((px * dx + py * dy) / (len * len)).coerceIn(0.0, 1.0)
                        val d = hypot(px - t * dx, py - t * dy)
                        if (d > ON_LINE_M || d >= bestDist[idx]) continue
                        if (l.bearing >= 0) {
                            val diff = abs(((heading - l.bearing + 540.0) % 360.0) - 180.0)
                            if (diff > 70.0) continue
                        }
                        bestDist[idx] = d
                        best[idx] = Hit(travelled + t * len, lat1 + (lat2 - lat1) * t, lon1 + (lon2 - lon1) * t, l.crossing)
                    }
                }
            }
            travelled += len
        }
        val hits = best.filterNotNull().sortedBy { it.along }
        // junctions: runs of vehicle lights
        val junctions = groups(hits.filter { !it.crossing })
        // crossing lights that belong to none of them are pedestrian lights of their own
        val lone = hits.filter { h ->
            h.crossing && junctions.none { j ->
                h.along >= j.first().along - CROSSING_OF_JUNCTION_M && h.along <= j.last().along + CROSSING_OF_JUNCTION_M
            }
        }
        return (junctions + groups(lone)).sortedBy { it.first().along }.map { middle(it) }
    }

    private fun groups(sorted: List<Hit>): List<List<Hit>> {
        val out = ArrayList<ArrayList<Hit>>()
        for (h in sorted) {
            if (out.isEmpty() || h.along - out.last().last().along > SAME_JUNCTION_M) out.add(ArrayList())
            out.last().add(h)
        }
        return out
    }

    private fun middle(group: List<Hit>): DoubleArray {
        val h = group[group.size / 2]
        return doubleArrayOf(h.lon, h.lat, h.along)
    }

    private fun cell(cy: Int, cx: Int): Long = (cy.toLong() shl 32) xor (cx.toLong() and 0xffffffffL)
}
