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

    /**
     * A short stretch of the route in one colour of the traffic. [slow] says how slow it is on
     * the scale of the grades, but with everything in between: 0 a free road, 1 slow, 2 a jam,
     * 3 standing; 0.5 is half way from free to slow. [line]: lon, lat, lon, lat, ...
     */
    class Tint(val from: Double, val to: Double, val slow: Double, val line: DoubleArray)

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
            val x0 = floor((min(x(i), x(i + 1)) - FAR) / CELL).toInt()
            val x1 = floor((max(x(i), x(i + 1)) + FAR) / CELL).toInt()
            val y0 = floor((min(y(i), y(i + 1)) - FAR) / CELL).toInt()
            val y1 = floor((max(y(i), y(i + 1)) + FAR) / CELL).toInt()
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
     * [near]: a traffic line further than this many metres from the route is another road;
     * lines drawn roughly (for a small scale) need a little more.
     */
    fun update(flows: List<Flow>, now: Long, near: Double = NEAR): Int {
        if (n < 2) return 0
        val reach = near.coerceIn(5.0, FAR)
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
                        if (d > reach) continue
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

    /**
     * The slow stretches as short pieces of line, each in its own shade, for painting on the
     * route: the colour does not jump where a jam begins, it runs from the colour of the free
     * road into the colour of the jam over some distance, and back out of it at its end.
     * Only what is not a free road is given; pieces before [from] metres are left out.
     */
    fun tints(pieces: List<Piece>, from: Double = 0.0): List<Tint> {
        if (pieces.isEmpty() || total <= 0.0) return emptyList()
        // the whole route as runs of one grade (start, end, grade), the free stretches between the jams included
        val runs = ArrayList<DoubleArray>()
        var at = 0.0
        for (p in pieces.sortedBy { it.from }) {
            val a = p.from.coerceIn(at, total)
            val b = p.to.coerceIn(a, total)
            if (b - a < 0.5) continue
            val gap = a - at >= 0.5
            if (gap) runs.add(doubleArrayOf(at, a, 0.0))
            val last = runs.lastOrNull()
            if (!gap && last != null && last[2] == p.grade.toDouble()) {
                last[1] = b
            } else {
                runs.add(doubleArrayOf(if (gap) a else at, b, p.grade.toDouble()))
            }
            at = b
        }
        if (runs.isEmpty()) return emptyList()
        if (total - at >= 0.5) runs.add(doubleArrayOf(at, total, 0.0)) else runs.last()[1] = total
        // how far the change of colour reaches into a run at its start and at its end
        val count = runs.size
        val before = DoubleArray(count)
        val after = DoubleArray(count)
        for (i in 0 until count) {
            val half = min(BLEND / 2, (runs[i][1] - runs[i][0]) * BLEND_SHARE)
            if (i > 0) before[i] = half
            if (i + 1 < count) after[i] = half
        }
        val out = ArrayList<Tint>()
        fun put(a: Double, b: Double, slow: Double) {
            if (slow < 0.03 || b <= from + 1.0 || b - a < 0.05) return
            val line = slice(max(a, from), b)
            if (line.size >= 4) out.add(Tint(max(a, from), b, slow, line))
        }
        for (i in 0 until count) {
            // the middle of the run in its own colour
            put(runs[i][0] + before[i], runs[i][1] - after[i], runs[i][2])
            if (i + 1 == count) break
            // the border with the next run: its colour comes in step by step
            val a = runs[i][1] - after[i]
            val b = runs[i + 1][0] + before[i + 1]
            val steps = ceil((b - a) / BLEND_STEP).toInt().coerceIn(2, BLEND_STEPS)
            for (j in 0 until steps) {
                val t = (j + 0.5) / steps
                put(a + (b - a) * j / steps, a + (b - a) * (j + 1) / steps, runs[i][2] + (runs[i + 1][2] - runs[i][2]) * t)
            }
        }
        return out
    }

    /**
     * The tiles of a web map at [zoom] that the route passes through from [from] metres on,
     * and those within [margin] metres of it, in the order the route meets them. A tile is
     * given as one number: its x in the upper half, its y in the lower.
     */
    fun tiles(from: Double, zoom: Int, margin: Double): LinkedHashSet<Long> {
        val out = LinkedHashSet<Long>()
        if (n < 2) return out
        val scale = (1 shl zoom).toDouble()
        fun add(lon: Double, lat: Double) {
            val fx = (lon + 180.0) / 360.0 * scale
            val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
            val fy = (1.0 - kotlin.math.ln(kotlin.math.tan(r) + 1.0 / cos(r)) / Math.PI) / 2.0 * scale
            // the margin as a share of a tile: a tile is 40075 km * cos(lat) / 2^zoom wide
            val m = margin / (40_075_016.0 * cos(r) / scale)
            for (tx in floor(fx - m).toInt()..floor(fx + m).toInt()) for (ty in floor(fy - m).toInt()..floor(fy + m).toInt()) {
                if (tx < 0 || ty < 0 || tx >= scale || ty >= scale) continue
                out.add((tx.toLong() shl 32) or ty.toLong())
            }
        }
        for (i in 0 until n - 1) {
            if (cum[i + 1] < from) continue
            val len = cum[i + 1] - cum[i]
            val steps = max(1, ceil(len / TILE_STEP).toInt())
            for (s in 0..steps) {
                val d = cum[i] + len * s / steps
                if (d < from) continue
                val t = s.toDouble() / steps
                add(route[i * 2] + (route[i * 2 + 2] - route[i * 2]) * t, route[i * 2 + 1] + (route[i * 2 + 3] - route[i * 2 + 1]) * t)
            }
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
        const val NEAR = 18.0

        /** The most that can ever be asked for as "near" (lines drawn roughly, for a small scale). */
        const val FAR = 50.0
        private const val CELL = 40.0
        private const val STEP = 6.0

        /** The most a traffic line may turn away from the route and still be the same road: 40 degrees. */
        private const val ALONG = 0.70

        /** Steps: a hole this short inside a jam is filled; a jam alone has to be this long. */
        private const val HOLE = 3
        private const val SHORTEST = 3

        /** Metres over which the colour of the free road turns into the colour of a jam, and back. */
        private const val BLEND = 260.0

        /** ...but not more of a stretch than this share of it at each of its ends: a short jam keeps its colour. */
        private const val BLEND_SHARE = 0.36
        private const val BLEND_STEP = 9.0
        private const val BLEND_STEPS = 24

        /** The route is walked in steps of this many metres when its tiles are counted. */
        private const val TILE_STEP = 120.0

        /** What was seen of a stretch stays this long after the map has stopped showing it. */
        const val KEEP_MS = 6 * 60_000L

        /** The colours of traffic, as 0xRRGGBB: getting slower, slow, a jam, standing. */
        const val EASING = 0x2FB344
        const val SLOW = 0xF59F00
        const val JAM = 0xE03131
        const val STANDING = 0x8B1A1A

        /**
         * The colour of a stretch that is [slow] on the scale of [Tint]: the route's own colour
         * [free] where the road is free, through green into yellow where it is slow, red in a
         * jam, dark red where the traffic stands, and every shade in between.
         */
        fun color(slow: Double, free: Int): Int {
            val stops = doubleArrayOf(0.0, 0.5, 1.0, 2.0, 3.0)
            val colors = intArrayOf(free, EASING, SLOW, JAM, STANDING)
            val s = slow.coerceIn(0.0, 3.0)
            var i = 0
            while (i < stops.size - 2 && s > stops[i + 1]) i++
            val t = ((s - stops[i]) / (stops[i + 1] - stops[i])).coerceIn(0.0, 1.0)
            fun mix(shift: Int): Int {
                val a = (colors[i] shr shift) and 0xff
                val b = (colors[i + 1] shr shift) and 0xff
                return (a + (b - a) * t + 0.5).toInt().coerceIn(0, 255)
            }
            return (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
        }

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
