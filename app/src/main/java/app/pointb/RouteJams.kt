package app.pointb

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Where the traffic is slow along a route. TomTom's traffic comes as lines of its own road
 * network, each with the speed of the traffic as a share of the free road's speed; a route is a
 * line of our map. The two are laid over each other: a stretch of TomTom's line that runs along
 * the route, close to it and in the same direction, gives its speed to that stretch of the route.
 * A street that only crosses the route, or the opposite roadway, is left out by its direction.
 *
 * Nothing of Android here: the whole of it can be tried out on a desk.
 */
class RouteJams(private val route: DoubleArray) {

    /** One line of the traffic data: lon, lat, lon, lat, ... in the direction the cars drive. */
    class Flow(val line: DoubleArray, val level: Double, val closed: Boolean)

    /** A slow stretch of the route, in metres from its start. [grade]: 1 slow, 2 a jam, 3 standing. */
    class Piece(val from: Double, val to: Double, val grade: Int)

    private val n = route.size / 2
    private val k = if (n > 0) cos(Math.toRadians(route[1])) else 1.0
    private val cum = DoubleArray(max(n, 1))

    /** The length of the route in metres. */
    val total: Double

    // the route in steps of BIN metres: the grade known for each (-1: not known) and when it was seen
    private val grades: IntArray
    private val seenAt: LongArray
    private val grid = HashMap<Long, IntArray>()

    init {
        for (i in 1 until n) cum[i] = cum[i - 1] + hypot(x(i) - x(i - 1), y(i) - y(i - 1))
        total = if (n > 0) cum[n - 1] else 0.0
        val bins = max(1, ceil(total / BIN).toInt())
        grades = IntArray(bins) { -1 }
        seenAt = LongArray(bins)
        // which pieces of the route pass through each square of the ground
        val cells = HashMap<Long, ArrayList<Int>>()
        for (i in 0 until n - 1) {
            val x0 = floor((min(x(i), x(i + 1)) - NEAR) / CELL).toInt()
            val x1 = floor((max(x(i), x(i + 1)) + NEAR) / CELL).toInt()
            val y0 = floor((min(y(i), y(i + 1)) - NEAR) / CELL).toInt()
            val y1 = floor((max(y(i), y(i + 1)) + NEAR) / CELL).toInt()
            for (cx in x0..x1) for (cy in y0..y1) cells.getOrPut(key(cx, cy)) { ArrayList() }.add(i)
        }
        for ((c, list) in cells) grid[c] = list.toIntArray()
    }

    private fun x(i: Int) = route[i * 2] * k * M
    private fun y(i: Int) = route[i * 2 + 1] * M
    private fun key(cx: Int, cy: Int) = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

    /**
     * Takes in the traffic lines seen at the moment [now] (milliseconds). What they say of a
     * stretch replaces what was known of it; stretches they do not reach keep what was known.
     * Returns how many steps of the route got their speed from these lines.
     */
    fun update(flows: List<Flow>, now: Long): Int {
        if (n < 2) return 0
        val bins = grades.size
        val best = DoubleArray(bins) { Double.MAX_VALUE }
        val got = IntArray(bins) { -1 }
        for (f in flows) {
            val m = f.line.size / 2
            val grade = grade(f.level, f.closed)
            for (j in 0 until m - 1) {
                val ax = f.line[j * 2] * k * M
                val ay = f.line[j * 2 + 1] * M
                val bx = f.line[j * 2 + 2] * k * M
                val by = f.line[j * 2 + 3] * M
                val len = hypot(bx - ax, by - ay)
                if (len < 0.5) continue
                val heading = atan2(bx - ax, by - ay)
                val steps = max(1, ceil(len / STEP).toInt())
                for (s in 0..steps) {
                    val px = ax + (bx - ax) * s / steps
                    val py = ay + (by - ay) * s / steps
                    val near = grid[key(floor(px / CELL).toInt(), floor(py / CELL).toInt())] ?: continue
                    for (i in near) {
                        val sx = x(i)
                        val sy = y(i)
                        val dx = x(i + 1) - sx
                        val dy = y(i + 1) - sy
                        val l2 = dx * dx + dy * dy
                        if (l2 < 0.01) continue
                        // the same direction only: not a crossing street, not the opposite roadway
                        var turn = abs(heading - atan2(dx, dy))
                        if (turn > Math.PI) turn = 2 * Math.PI - turn
                        if (turn > ALONG) continue
                        val t = (((px - sx) * dx + (py - sy) * dy) / l2).coerceIn(0.0, 1.0)
                        val d = hypot(px - (sx + dx * t), py - (sy + dy * t))
                        if (d > NEAR) continue
                        val bin = min(bins - 1, ((cum[i] + (cum[i + 1] - cum[i]) * t) / BIN).toInt())
                        if (d < best[bin]) {
                            best[bin] = d
                            got[bin] = grade
                        }
                    }
                }
            }
        }
        var count = 0
        for (b in 0 until bins) {
            if (got[b] >= 0) {
                grades[b] = got[b]
                seenAt[b] = now
                count++
            }
        }
        return count
    }

    /** The slow stretches as known at [now]: what was seen longer than [KEEP_MS] ago is forgotten. */
    fun pieces(now: Long): List<Piece> {
        val bins = grades.size
        val g = IntArray(bins) { if (grades[it] >= 0 && now - seenAt[it] <= KEEP_MS) grades[it] else -1 }
        // a short hole between two slow stretches is the same jam: the data is cut at every crossing
        var b = 0
        while (b < bins) {
            if (g[b] <= 0) {
                var e = b
                while (e < bins && g[e] <= 0) e++
                if (b > 0 && e < bins && e - b <= HOLE) {
                    val fill = min(g[b - 1], g[e])
                    for (i in b until e) g[i] = fill
                }
                b = e
            } else {
                b++
            }
        }
        val out = ArrayList<Piece>()
        b = 0
        while (b < bins) {
            if (g[b] <= 0) {
                b++
                continue
            }
            var e = b
            while (e < bins && g[e] == g[b]) e++
            // a jam next to another one is kept however short; one alone has to be long enough to be real
            val lone = (b == 0 || g[b - 1] <= 0) && (e == bins || g[e] <= 0)
            if (!lone || e - b >= SHORTEST) out.add(Piece(b * BIN, min(total, e * BIN), g[b]))
            b = e
        }
        return out
    }

    /** The line of the route between two distances from its start: lon, lat, lon, lat, ... */
    fun slice(from: Double, to: Double): DoubleArray {
        if (n < 2) return DoubleArray(0)
        val a = from.coerceIn(0.0, total)
        val b = to.coerceIn(a, total)
        val out = ArrayList<Double>()
        fun put(d: Double) {
            var i = 0
            while (i < n - 2 && cum[i + 1] < d) i++
            val len = cum[i + 1] - cum[i]
            val t = if (len > 0) ((d - cum[i]) / len).coerceIn(0.0, 1.0) else 0.0
            out.add(route[i * 2] + (route[i * 2 + 2] - route[i * 2]) * t)
            out.add(route[i * 2 + 1] + (route[i * 2 + 3] - route[i * 2 + 1]) * t)
        }
        put(a)
        for (i in 1 until n - 1) if (cum[i] > a && cum[i] < b) {
            out.add(route[i * 2])
            out.add(route[i * 2 + 1])
        }
        put(b)
        return out.toDoubleArray()
    }

    companion object {
        private const val M = 111_320.0

        /** The route is looked at in steps of this many metres. */
        const val BIN = 10.0

        /** A traffic line further than this from the route is another road. */
        private const val NEAR = 18.0
        private const val CELL = 40.0
        private const val STEP = 6.0

        /** The most a traffic line may turn away from the route and still be the same road: 40 degrees. */
        private const val ALONG = 0.70

        /** Steps: a hole this short inside a jam is filled; a jam alone has to be this long. */
        private const val HOLE = 3
        private const val SHORTEST = 3

        /** What was seen of a stretch stays this long after the map has stopped showing it. */
        const val KEEP_MS = 6 * 60_000L

        /** The speed as a share of the free road's speed: 0 free, 1 slow, 2 a jam, 3 standing (or closed). */
        fun grade(level: Double, closed: Boolean): Int = when {
            closed -> 3
            level < 0.2 -> 3
            level < 0.45 -> 2
            level < 0.75 -> 1
            else -> 0
        }
    }
}
