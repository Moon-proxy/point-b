package app.pointb

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Progress of a trip along a route: where on the line the phone is, what is left,
 * which manoeuvre comes next, and whether the driver has left the route.
 */
class Trip(val route: Router.Route, private val lights: List<DoubleArray>?) {

    class State(
        /** The position on the route line and the direction of the route there. */
        val lat: Double,
        val lon: Double,
        val bearing: Double,
        val leftMeters: Double,
        val leftSeconds: Double,
        /** The manoeuvre ahead and the distance to it; null on the last stretch. */
        val next: Router.Step?,
        val toNext: Double,
        /** Junctions with traffic lights still ahead; null when the data pack does not list lights. */
        val lightsLeft: Int?,
        val arrived: Boolean,
        /** Several fixes in a row were far from the line: the route has to be built again. */
        val lost: Boolean,
    )

    private val n = route.coords.size / 2
    private val cum = DoubleArray(maxOf(n, 1))
    private val k = if (n > 0) cos(Math.toRadians(route.coords[1])) else 1.0
    private var seg = 0
    private var strays = 0

    /** Metres travelled along the route at the last fix. */
    var along = 0.0
        private set

    val total: Double

    init {
        for (i in 1 until n) cum[i] = cum[i - 1] + length(i - 1)
        total = if (n > 0) cum[n - 1] else 0.0
    }

    private fun x(i: Int) = route.coords[i * 2] * k * M
    private fun y(i: Int) = route.coords[i * 2 + 1] * M
    private fun length(i: Int) = hypot(x(i + 1) - x(i), y(i + 1) - y(i))

    /** Distance from a point to segment i, and the position along the segment (0..1). */
    private fun measure(px: Double, py: Double, i: Int, out: DoubleArray) {
        val dx = x(i + 1) - x(i)
        val dy = y(i + 1) - y(i)
        val len2 = dx * dx + dy * dy
        val t = if (len2 <= 0.0) 0.0 else (((px - x(i)) * dx + (py - y(i)) * dy) / len2).coerceIn(0.0, 1.0)
        out[0] = hypot(px - (x(i) + t * dx), py - (y(i) + t * dy))
        out[1] = t
    }

    fun update(lat: Double, lon: Double, accuracy: Double): State {
        if (n < 2) return State(lat, lon, 0.0, 0.0, 0.0, null, 0.0, null, true, false)
        val px = lon * k * M
        val py = lat * M
        val m = DoubleArray(2)
        var best = seg
        var bestDist = Double.MAX_VALUE
        var bestT = 0.0
        // near the last known place first: a route may pass the same spot twice
        for (i in maxOf(0, seg - 2)..minOf(n - 2, seg + 60)) {
            measure(px, py, i, m)
            if (m[0] < bestDist) {
                bestDist = m[0]; best = i; bestT = m[1]
            }
        }
        if (bestDist > 45.0) {
            for (i in 0..n - 2) {
                measure(px, py, i, m)
                if (m[0] < bestDist - 20.0) {
                    bestDist = m[0]; best = i; bestT = m[1]
                }
            }
        }
        seg = best
        strays = if (bestDist > maxOf(45.0, accuracy * 2.0)) strays + 1 else 0

        val along = cum[best] + bestT * length(best)
        this.along = along
        val dx = x(best + 1) - x(best)
        val dy = y(best + 1) - y(best)
        val bearing = (Math.toDegrees(atan2(dx, dy)) + 360.0) % 360.0
        val onLat = route.coords[best * 2 + 1] + (route.coords[best * 2 + 3] - route.coords[best * 2 + 1]) * bestT
        val onLon = route.coords[best * 2] + (route.coords[best * 2 + 2] - route.coords[best * 2]) * bestT

        val steps = route.steps
        var cur = 0
        for (j in steps.indices) if (steps[j].beginIndex <= best) cur = j
        var next: Router.Step? = null
        var toNext = total - along
        var leftSeconds = route.seconds * (if (total > 0) (total - along) / total else 0.0)
        if (steps.isNotEmpty()) {
            val stepStart = cum[steps[cur].beginIndex.coerceIn(0, n - 1)]
            val stepEnd = if (cur + 1 < steps.size) cum[steps[cur + 1].beginIndex.coerceIn(0, n - 1)] else total
            val done = if (stepEnd > stepStart) ((along - stepStart) / (stepEnd - stepStart)).coerceIn(0.0, 1.0) else 1.0
            leftSeconds = steps[cur].seconds * (1.0 - done)
            for (j in cur + 1 until steps.size) leftSeconds += steps[j].seconds
            next = steps.getOrNull(cur + 1)
            toNext = maxOf(0.0, stepEnd - along)
        }
        val lightsLeft = lights?.count { it.size > 2 && it[2] > along + 5.0 }
        val arrived = total - along < 30.0 && bestDist < 45.0
        return State(onLat, onLon, bearing, maxOf(0.0, total - along), leftSeconds, next, toNext, lightsLeft, arrived, strays >= 3)
    }

    /** A point of the route [meters] from its start, as lat, lon, bearing (used to replay a trip). */
    fun pointAt(meters: Double): DoubleArray {
        if (n < 2) return doubleArrayOf(0.0, 0.0, 0.0)
        val d = meters.coerceIn(0.0, total)
        var i = 0
        while (i < n - 2 && cum[i + 1] < d) i++
        val len = length(i)
        val t = if (len > 0) ((d - cum[i]) / len).coerceIn(0.0, 1.0) else 0.0
        val lat = route.coords[i * 2 + 1] + (route.coords[i * 2 + 3] - route.coords[i * 2 + 1]) * t
        val lon = route.coords[i * 2] + (route.coords[i * 2 + 2] - route.coords[i * 2]) * t
        val bearing = (Math.toDegrees(atan2(x(i + 1) - x(i), y(i + 1) - y(i))) + 360.0) % 360.0
        return doubleArrayOf(lat, lon, bearing)
    }

    /** The part of the route between two distances from its start, as lon, lat, lon, lat, ... */
    fun slice(from: Double, to: Double): DoubleArray {
        if (n < 2) return DoubleArray(0)
        val a = from.coerceIn(0.0, total)
        val b = to.coerceIn(a, total)
        val out = ArrayList<Double>()
        val start = pointAt(a)
        out.add(start[1])
        out.add(start[0])
        var i = 1
        while (i < n && cum[i] <= a) i++
        while (i < n && cum[i] < b) {
            out.add(route.coords[i * 2])
            out.add(route.coords[i * 2 + 1])
            i++
        }
        val end = pointAt(b)
        out.add(end[1])
        out.add(end[0])
        return out.toDoubleArray()
    }

    private companion object {
        const val M = 111_320.0
    }
}
