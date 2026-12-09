package app.pointb

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Pitched roofs for the houses of the map in 3D. The map knows a house as an outline and a
 * height; a roof is built over it as a few narrowing steps: a ridge along the longer side
 * with gables at the ends, or hipped on all four sides. Which of the two, and the colour of
 * the shingles, is fixed by where the house stands, so a street keeps its look.
 */
object Roofs {
    private const val M = 111_320.0
    private const val EAVES = 0.9              // the slab the map already puts on every building
    private const val STEPS = 4

    /** [ring]: the outline as lon, lat, lon, lat, ... [height]: the top of the walls, metres. */
    class House(val ring: DoubleArray, val height: Double)

    private fun hash(a: Long, b: Long): Long {
        var h = a * 73856093L xor b * 19349663L
        h = h xor (h ushr 13)
        h *= 1274126177L
        return h xor (h ushr 16)
    }

    /** GeoJSON of the roofs of the houses within [radius] metres of a point, the nearest [limit]. */
    fun build(houses: List<House>, lat: Double, lon: Double, radius: Double, limit: Int): String {
        val k = cos(Math.toRadians(lat))
        class Plan(val x: DoubleArray, val y: DoubleArray, val height: Double, val d: Double, val cx: Double, val cy: Double)
        val plans = ArrayList<Plan>()
        for (hs in houses) {
            var n = hs.ring.size / 2
            if (n >= 2 && hs.ring[0] == hs.ring[n * 2 - 2] && hs.ring[1] == hs.ring[n * 2 - 1]) n--
            if (n < 3 || n > 24 || hs.height > 11.0) continue
            val x = DoubleArray(n) { (hs.ring[it * 2] - lon) * k * M }
            val y = DoubleArray(n) { (hs.ring[it * 2 + 1] - lat) * M }
            var area = 0.0
            var cx = 0.0
            var cy = 0.0
            for (i in 0 until n) {
                val j = (i + 1) % n
                area += x[i] * y[j] - x[j] * y[i]
                cx += x[i]
                cy += y[i]
            }
            area = kotlin.math.abs(area) / 2
            if (area < 35.0 || area > 420.0) continue          // a shed, or not a house any more
            cx /= n
            cy /= n
            val d = hypot(cx, cy)
            if (d <= radius) plans.add(Plan(x, y, hs.height, d, cx, cy))
        }
        plans.sortBy { it.d }
        val sb = StringBuilder(plans.size.coerceAtMost(limit) * 1100)
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        for (p in plans.take(limit)) {
            val n = p.x.size
            // the direction of the longest wall
            var best = 0.0
            var angle = 0.0
            for (i in 0 until n) {
                val j = (i + 1) % n
                val len = hypot(p.x[j] - p.x[i], p.y[j] - p.y[i])
                if (len > best) {
                    best = len
                    angle = atan2(p.y[j] - p.y[i], p.x[j] - p.x[i])
                }
            }
            var ux = cos(angle)
            var uy = sin(angle)
            var vx = -uy
            var vy = ux
            var minU = Double.MAX_VALUE
            var maxU = -Double.MAX_VALUE
            var minV = Double.MAX_VALUE
            var maxV = -Double.MAX_VALUE
            for (i in 0 until n) {
                val pu = p.x[i] * ux + p.y[i] * uy
                val pv = p.x[i] * vx + p.y[i] * vy
                if (pu < minU) minU = pu
                if (pu > maxU) maxU = pu
                if (pv < minV) minV = pv
                if (pv > maxV) maxV = pv
            }
            var length = maxU - minU
            var width = maxV - minV
            if (width > length) {
                // the ridge runs along the longer side
                val tx = ux
                val ty = uy
                ux = vx
                uy = vy
                vx = tx
                vy = ty
                val t = length
                length = width
                width = t
                val a = minU
                val b = maxU
                minU = minV
                maxU = maxV
                minV = a
                maxV = b
            }
            if (width < 3.0) continue
            val uc = (minU + maxU) / 2
            val vc = (minV + maxV) / 2
            // the same house gets the same roof every time: its place on the ground decides
            val seed = hash(Math.round((p.cx + lon * k * M) / 4.0), Math.round((p.cy + lat * M) / 4.0))
            val roll = ((seed ushr 4) % 100).toInt()
            if (roll >= 92) continue                             // a flat roof now and then
            val hip = roll >= 58
            val colour = ((seed ushr 12) % 4).toInt()
            val rise = (width * 0.3).coerceIn(1.2, 3.4)
            for (step in 0 until STEPS) {
                val sv = 1.0 - (step + 0.5) / STEPS
                val su = if (hip) (1.0 - (1.0 - sv) * width / length).coerceAtLeast(0.12) else 1.0
                val base = p.height + EAVES + rise * step / STEPS
                val top = p.height + EAVES + rise * (step + 1) / STEPS
                if (!first) sb.append(',')
                first = false
                sb.append("{\"type\":\"Feature\",\"properties\":{\"b\":").append(Math.round(base * 10) / 10.0)
                    .append(",\"h\":").append(Math.round(top * 10) / 10.0).append(",\"c\":").append(colour)
                    .append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[")
                for (i in 0..n) {
                    val q = i % n
                    val pu = uc + (p.x[q] * ux + p.y[q] * uy - uc) * su
                    val pv = vc + (p.x[q] * vx + p.y[q] * vy - vc) * sv
                    val px = pu * ux + pv * vx
                    val py = pu * uy + pv * vy
                    if (i > 0) sb.append(',')
                    sb.append('[').append(Math.round((lon + px / (k * M)) * 1e7) / 1e7).append(',')
                        .append(Math.round((lat + py / M) * 1e7) / 1e7).append(']')
                }
                sb.append("]]}}")
            }
        }
        sb.append("]}")
        return sb.toString()
    }
}
