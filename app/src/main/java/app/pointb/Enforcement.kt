package app.pointb

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Traffic enforcement cameras of the data pack and the question a driver has about them:
 * is one of them ahead, watching the way I am going?
 */
object Enforcement {

    /** [kind]: "red", "red+speed" or "speed". [dir]: the direction of travel it watches, -1 = unknown. */
    class Camera(val lat: Double, val lon: Double, val kind: String, val dir: Double, val name: String, val src: String) {
        val speed: Boolean get() = kind != "red"
        val red: Boolean get() = kind != "speed"
    }

    /** A camera on the way: [along] metres from the start of the route (or from the car, without a route). */
    class Ahead(val camera: Camera, val along: Double)

    private const val M = 111_320.0
    private const val NEAR_LINE_M = 38.0      // a camera stands for a whole junction: its middle is off the lane
    private const val APPROACH_M = 45.0       // the direction of travel is taken this far before the camera

    private fun turn(a: Double, b: Double): Double = abs(((a - b + 540.0) % 360.0) - 180.0)

    /** Cameras that watch the travel along [coords] (lon, lat, lon, lat, ...), in the order of travel. */
    fun along(coords: DoubleArray, cameras: List<Camera>): List<Ahead> {
        val n = coords.size / 2
        if (n < 2 || cameras.isEmpty()) return emptyList()
        val k = cos(Math.toRadians(coords[1]))
        var south = Double.MAX_VALUE
        var north = -Double.MAX_VALUE
        var west = Double.MAX_VALUE
        var east = -Double.MAX_VALUE
        val cum = DoubleArray(n)
        for (i in 0 until n) {
            val lon = coords[i * 2]
            val lat = coords[i * 2 + 1]
            if (lat < south) south = lat
            if (lat > north) north = lat
            if (lon < west) west = lon
            if (lon > east) east = lon
            if (i > 0) cum[i] = cum[i - 1] + hypot((lon - coords[i * 2 - 2]) * k * M, (lat - coords[i * 2 - 1]) * M)
        }
        val out = ArrayList<Ahead>()
        for (c in cameras) {
            if (c.lat < south - 0.001 || c.lat > north + 0.001 || c.lon < west - 0.0015 || c.lon > east + 0.0015) continue
            var best = Double.MAX_VALUE
            var bestAlong = 0.0
            for (i in 0 until n - 1) {
                val x1 = coords[i * 2] * k * M
                val y1 = coords[i * 2 + 1] * M
                val dx = coords[i * 2 + 2] * k * M - x1
                val dy = coords[i * 2 + 3] * M - y1
                val len2 = dx * dx + dy * dy
                if (len2 <= 0.0) continue
                val px = c.lon * k * M - x1
                val py = c.lat * M - y1
                val t = ((px * dx + py * dy) / len2).coerceIn(0.0, 1.0)
                val d = hypot(px - t * dx, py - t * dy)
                if (d > NEAR_LINE_M || d >= best) continue
                val at = cum[i] + t * (cum[i + 1] - cum[i])
                if (c.dir >= 0 && turn(bearingAt(coords, cum, k, at - APPROACH_M), c.dir) > 55.0) continue
                best = d
                bestAlong = at
            }
            if (best < Double.MAX_VALUE) out.add(Ahead(c, bestAlong))
        }
        out.sortBy { it.along }
        return out
    }

    /** The direction of the line [meters] from its start. */
    private fun bearingAt(coords: DoubleArray, cum: DoubleArray, k: Double, meters: Double): Double {
        val n = cum.size
        var i = 0
        val d = meters.coerceIn(0.0, cum[n - 1])
        while (i < n - 2 && cum[i + 1] <= d) i++
        // skip a segment of no length
        while (i < n - 2 && cum[i + 1] - cum[i] < 0.5) i++
        val dx = (coords[i * 2 + 2] - coords[i * 2]) * k * M
        val dy = (coords[i * 2 + 3] - coords[i * 2 + 1]) * M
        return (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
    }

    /** Without a route: the nearest camera in front of a car at [lat], [lon] moving in [heading]. */
    fun ahead(lat: Double, lon: Double, heading: Double, cameras: List<Camera>, maxM: Double): Ahead? {
        val k = cos(Math.toRadians(lat))
        var found: Ahead? = null
        for (c in cameras) {
            val dx = (c.lon - lon) * k * M
            val dy = (c.lat - lat) * M
            if (abs(dx) > maxM || abs(dy) > maxM) continue
            val d = hypot(dx, dy)
            if (d > maxM) continue
            if (c.dir >= 0 && turn(heading, c.dir) > 50.0) continue
            // in front of the car: within a narrow cone, wider when it is already close
            val to = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
            if (d > 40.0 && turn(heading, to) > (if (d < 150.0) 35.0 else 18.0)) continue
            if (found == null || d < found.along) found = Ahead(c, d)
        }
        return found
    }
}
