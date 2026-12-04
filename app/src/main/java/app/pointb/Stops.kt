package app.pointb

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/** Stop signs of the data pack that a route has to obey. */
object Stops {
    private const val M = 111_320.0
    private const val ON_LINE_M = 9.0          // a sign is a node of the road itself
    private const val SAME_SIGN_M = 30.0       // two carriageways of one junction count once

    private fun turn(a: Double, b: Double): Double = abs(((a - b + 540.0) % 360.0) - 180.0)

    /**
     * [coords]: the route as lon, lat, ... [signs]: lat, lon, direction of travel that stops.
     * Returns lon, lat and metres along the route for every sign the route passes in its direction.
     */
    fun along(coords: DoubleArray, signs: List<DoubleArray>): List<DoubleArray> {
        val n = coords.size / 2
        if (n < 2 || signs.isEmpty()) return emptyList()
        val k = cos(Math.toRadians(coords[1]))
        val cum = DoubleArray(n)
        for (i in 1 until n) {
            cum[i] = cum[i - 1] + hypot((coords[i * 2] - coords[i * 2 - 2]) * k * M, (coords[i * 2 + 1] - coords[i * 2 - 1]) * M)
        }
        val hits = ArrayList<DoubleArray>()
        for (s in signs) {
            var best = Double.MAX_VALUE
            var bestAlong = -1.0
            for (i in 0 until n - 1) {
                val x1 = coords[i * 2] * k * M
                val y1 = coords[i * 2 + 1] * M
                val dx = coords[i * 2 + 2] * k * M - x1
                val dy = coords[i * 2 + 3] * M - y1
                val len2 = dx * dx + dy * dy
                if (len2 <= 0.0) continue
                val px = s[1] * k * M - x1
                val py = s[0] * M - y1
                val t = ((px * dx + py * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(px - t * dx, py - t * dy)
                if (d > ON_LINE_M || d >= best) continue
                val bearing = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
                if (s[2] >= 0 && turn(bearing, s[2]) > 60.0) continue
                best = d
                bestAlong = cum[i] + t * (cum[i + 1] - cum[i])
            }
            if (bestAlong >= 0) hits.add(doubleArrayOf(s[1], s[0], bestAlong))
        }
        hits.sortBy { it[2] }
        val out = ArrayList<DoubleArray>()
        for (h in hits) {
            val last = out.lastOrNull()
            if (last == null || h[2] - last[2] > SAME_SIGN_M) out.add(h)
        }
        return out
    }
}
