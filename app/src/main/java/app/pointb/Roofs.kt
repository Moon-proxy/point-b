package app.pointb

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The houses of the map in 3D. The map knows a house as an outline and a height, and paints
 * them all alike. Here every house near the middle of the screen gets walls of its own
 * colour and a pitched roof: two slopes with gables at the ends, or four slopes (hipped).
 *
 * The map can only raise flat-topped prisms, so a slope is laid out of narrow strips, each a
 * little higher than the one before. The strips of one slope have one colour and the light of
 * the style is set so that their risers are not shaded, which makes the slope read as a
 * smooth surface; the slopes differ in tone by which way they face. The kind of roof and
 * the colours are fixed by where the house stands, so a street keeps its look.
 */
object Roofs {
    private const val M = 111_320.0
    private const val EAVES = 0.9          // the slab the map puts on every building
    private const val SKIN = 0.35          // the walls stand out of the map's own building: the two never share a surface
    private const val OVERHANG = 0.5       // the roof reaches over the walls
    private const val SUN_X = -0.5         // the side the slopes are lit from: south-south-west
    private const val SUN_Y = -0.866

    /** Wall colours are numbers 0..[WALLS)-1 and roofs 10 + colour * 3 + shade in the "p" property. */
    const val WALLS = 8
    const val ROOF_COLOURS = 6

    /** [ring]: the outline as lon, lat, lon, lat, ... [height]: the top of the walls, metres. */
    class House(val ring: DoubleArray, val height: Double)

    private class Plan(val x: DoubleArray, val y: DoubleArray, val height: Double, val d: Double, val cx: Double, val cy: Double, val area: Double)

    private fun hash(a: Long, b: Long): Long {
        var h = a * 73856093L xor b * 19349663L
        h = h xor (h ushr 13)
        h *= 1274126177L
        return h xor (h ushr 16)
    }

    private fun inside(px: Double, py: Double, x: DoubleArray, y: DoubleArray): Boolean {
        var hit = false
        var j = x.size - 1
        for (i in x.indices) {
            if ((y[i] > py) != (y[j] > py) && px < (x[j] - x[i]) * (py - y[i]) / (y[j] - y[i]) + x[i]) hit = !hit
            j = i
        }
        return hit
    }

    /** The outline moved outwards by [d] metres, as x0, y0, x1, y1, ... */
    private fun grow(x: DoubleArray, y: DoubleArray, d: Double): DoubleArray {
        val n = x.size
        var twice = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            twice += x[i] * y[j] - x[j] * y[i]
        }
        val side = if (twice >= 0) 1.0 else -1.0
        val out = DoubleArray(n * 2)
        for (i in 0 until n) {
            val p = (i + n - 1) % n
            val q = (i + 1) % n
            var ax = x[i] - x[p]
            var ay = y[i] - y[p]
            var bx = x[q] - x[i]
            var by = y[q] - y[i]
            val la = hypot(ax, ay).coerceAtLeast(1e-6)
            val lb = hypot(bx, by).coerceAtLeast(1e-6)
            ax /= la
            ay /= la
            bx /= lb
            by /= lb
            // the normals of the two walls that meet here, pointing out of the house
            val n1x = ay * side
            val n1y = -ax * side
            val n2x = by * side
            val n2y = -bx * side
            val k = d / (1.0 + n1x * n2x + n1y * n2y).coerceAtLeast(0.3)
            out[i * 2] = x[i] + (n1x + n2x) * k
            out[i * 2 + 1] = y[i] + (n1y + n2y) * k
        }
        return out
    }

    /** What is left of a polygon (u0, v0, u1, v1, ...) where a*u + b*v >= c. */
    private fun clip(p: DoubleArray, a: Double, b: Double, c: Double): DoubleArray {
        val n = p.size / 2
        if (n < 3) return p
        val out = DoubleArray(p.size * 2 + 4)
        var m = 0
        var pu = p[n * 2 - 2]
        var pv = p[n * 2 - 1]
        var pd = a * pu + b * pv - c
        for (i in 0 until n) {
            val u = p[i * 2]
            val v = p[i * 2 + 1]
            val dd = a * u + b * v - c
            if ((dd >= 0) != (pd >= 0)) {
                val t = pd / (pd - dd)
                out[m++] = pu + (u - pu) * t
                out[m++] = pv + (v - pv) * t
            }
            if (dd >= 0) {
                out[m++] = u
                out[m++] = v
            }
            pu = u
            pv = v
            pd = dd
        }
        return out.copyOf(m)
    }

    private fun area(p: DoubleArray): Double {
        val n = p.size / 2
        var s = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            s += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1]
        }
        return abs(s) / 2
    }

    /** An outline given as lon, lat, lon, lat, ... moved outwards by [d] metres; comes back closed. */
    fun widen(ring: DoubleArray, d: Double): DoubleArray {
        var n = ring.size / 2
        if (n >= 2 && ring[0] == ring[n * 2 - 2] && ring[1] == ring[n * 2 - 1]) n--
        if (n < 3) return ring
        val k = cos(Math.toRadians(ring[1]))
        val x = DoubleArray(n) { (ring[it * 2] - ring[0]) * k * M }
        val y = DoubleArray(n) { (ring[it * 2 + 1] - ring[1]) * M }
        val g = grow(x, y, d)
        val out = DoubleArray(n * 2 + 2)
        for (i in 0..n) {
            val q = i % n
            out[i * 2] = ring[0] + g[q * 2] / (k * M)
            out[i * 2 + 1] = ring[1] + g[q * 2 + 1] / M
        }
        return out
    }

    /** GeoJSON of the walls and roofs of the houses within [radius] metres of a point, the nearest [limit]. */
    fun build(houses: List<House>, lat: Double, lon: Double, radius: Double, limit: Int): String {
        val k = cos(Math.toRadians(lat))
        val plans = ArrayList<Plan>()
        for (hs in houses) {
            var n = hs.ring.size / 2
            if (n >= 2 && hs.ring[0] == hs.ring[n * 2 - 2] && hs.ring[1] == hs.ring[n * 2 - 1]) n--
            if (n < 3 || n > 24 || hs.height > 11.0) continue
            val xs = ArrayList<Double>(n)
            val ys = ArrayList<Double>(n)
            for (i in 0 until n) {
                val px = (hs.ring[i * 2] - lon) * k * M
                val py = (hs.ring[i * 2 + 1] - lat) * M
                // corners that sit on each other would leave a wall with no direction
                if (xs.isNotEmpty() && hypot(px - xs[xs.size - 1], py - ys[ys.size - 1]) < 0.08) continue
                xs.add(px)
                ys.add(py)
            }
            if (xs.size > 3 && hypot(xs[0] - xs[xs.size - 1], ys[0] - ys[ys.size - 1]) < 0.08) {
                xs.removeAt(xs.size - 1)
                ys.removeAt(ys.size - 1)
            }
            n = xs.size
            if (n < 3) continue
            val x = xs.toDoubleArray()
            val y = ys.toDoubleArray()
            var twice = 0.0
            var cx = 0.0
            var cy = 0.0
            for (i in 0 until n) {
                val j = (i + 1) % n
                twice += x[i] * y[j] - x[j] * y[i]
                cx += x[i]
                cy += y[i]
            }
            val a = abs(twice) / 2
            if (a < 35.0 || a > 420.0) continue          // a shed, or not a house any more
            cx /= n
            cy /= n
            val d = hypot(cx, cy)
            if (d <= radius) plans.add(Plan(x, y, hs.height, d, cx, cy, a))
        }
        plans.sortBy { it.d }

        // the map hands a house out once per tile it touches: keep one of each
        val kept = ArrayList<Plan>()
        for (p in plans) {
            var twin = -1
            for (i in kept.indices) {
                val o = kept[i]
                if (abs(o.cx - p.cx) > 30.0 || abs(o.cy - p.cy) > 30.0) continue
                if (inside(p.cx, p.cy, o.x, o.y) || inside(o.cx, o.cy, p.x, p.y)) {
                    twin = i
                    break
                }
            }
            if (twin < 0) {
                if (kept.size < limit) kept.add(p)
            } else if (p.area > kept[twin].area * 1.05) {
                kept[twin] = p                                 // the whole house instead of a piece of it
            }
        }

        val sb = StringBuilder(kept.size * 2600)
        sb.append("{\"type\":\"FeatureCollection\",\"features\":[")
        var first = true
        var ux = 1.0
        var uy = 0.0
        var vx = 0.0
        var vy = 1.0

        fun emit(p: DoubleArray, base: Double, top: Double, paint: Int) {
            val n = p.size / 2
            if (n < 3 || area(p) < 0.05) return
            if (!first) sb.append(',')
            first = false
            sb.append("{\"type\":\"Feature\",\"properties\":{\"b\":").append(Math.round(base * 100) / 100.0)
                .append(",\"h\":").append(Math.round(top * 100) / 100.0).append(",\"p\":").append(paint)
                .append("},\"geometry\":{\"type\":\"Polygon\",\"coordinates\":[[")
            for (i in 0..n) {
                val q = i % n
                val px = p[q * 2] * ux + p[q * 2 + 1] * vx
                val py = p[q * 2] * uy + p[q * 2 + 1] * vy
                if (i > 0) sb.append(',')
                sb.append('[').append(Math.round((lon + px / (k * M)) * 1e7) / 1e7).append(',')
                    .append(Math.round((lat + py / M) * 1e7) / 1e7).append(']')
            }
            sb.append("]]}}")
        }

        /** How a slope that faces (nx, ny) is lit: 0 in the sun, 1 across it, 2 in the shade. */
        fun shade(nx: Double, ny: Double): Int {
            val dot = nx * SUN_X + ny * SUN_Y
            return if (dot > 0.3) 0 else if (dot < -0.3) 2 else 1
        }

        for ((rank, p) in kept.withIndex()) {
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
            ux = cos(angle)
            uy = sin(angle)
            vx = -uy
            vy = ux
            var spanU = 0.0
            var spanV = 0.0
            for (turn in 0..1) {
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
                spanU = maxU - minU
                spanV = maxV - minV
                if (turn == 0 && spanV > spanU) {
                    // the ridge runs along the longer side
                    val tx = ux
                    val ty = uy
                    ux = vx
                    uy = vy
                    vx = -tx
                    vy = -ty
                } else {
                    break
                }
            }
            if (spanV < 3.0) continue

            // the same house looks the same every time: its place on the ground decides
            val seed = hash(Math.round((p.cx + lon * k * M) / 4.0), Math.round((p.cy + lat * M) / 4.0))
            val roll = ((seed ushr 4) % 100).toInt()
            val wall = ((seed ushr 20) % WALLS).toInt()
            val pick = ((seed ushr 12) % 100).toInt()
            val colour = when {
                pick < 24 -> 0        // dark grey
                pick < 42 -> 1        // light grey
                pick < 58 -> 2        // brown
                pick < 72 -> 3        // dark blue
                pick < 86 -> 4        // burgundy
                else -> 5             // dark green
            }
            val wallTop = p.height + EAVES

            fun frame(xy: DoubleArray): DoubleArray {
                val out = DoubleArray(xy.size)
                for (i in 0 until xy.size / 2) {
                    out[i * 2] = xy[i * 2] * ux + xy[i * 2 + 1] * uy
                    out[i * 2 + 1] = xy[i * 2] * vx + xy[i * 2 + 1] * vy
                }
                return out
            }

            val skin = frame(grow(p.x, p.y, SKIN))
            emit(skin, 0.0, wallTop, wall)
            if (roll >= 92) {
                // a flat roof now and then
                emit(frame(grow(p.x, p.y, SKIN + 0.1)), wallTop - 0.1, wallTop + 0.35, 10 + colour * 3 + 1)
                continue
            }
            val hip = roll >= 58
            val roof = frame(grow(p.x, p.y, OVERHANG))
            var minU = Double.MAX_VALUE
            var maxU = -Double.MAX_VALUE
            var minV = Double.MAX_VALUE
            var maxV = -Double.MAX_VALUE
            for (i in 0 until roof.size / 2) {
                if (roof[i * 2] < minU) minU = roof[i * 2]
                if (roof[i * 2] > maxU) maxU = roof[i * 2]
                if (roof[i * 2 + 1] < minV) minV = roof[i * 2 + 1]
                if (roof[i * 2 + 1] > maxV) maxV = roof[i * 2 + 1]
            }
            val half = (maxV - minV) / 2
            val rise = (spanV * 0.3).coerceIn(1.2, 3.4)
            // the nearest houses get the finest slopes
            val steps = if (rank < 60) 8 else if (rank < 200) 5 else if (rank < 450) 3 else 2
            val w = half / steps
            val base = wallTop - 0.25
            for (i in 0 until steps) {
                val top = wallTop + rise * (i + 0.5) / steps
                val lo = i * w
                val hi = if (i == steps - 1) half + 0.01 else (i + 1) * w
                // the two long slopes
                var s = clip(clip(roof, 0.0, 1.0, minV + lo), 0.0, -1.0, -(minV + hi))
                if (hip) s = clip(clip(s, 1.0, -1.0, minU - minV), -1.0, -1.0, -maxU - minV)
                emit(s, base, top, 10 + colour * 3 + shade(-vx, -vy))
                s = clip(clip(roof, 0.0, -1.0, -(maxV - lo)), 0.0, 1.0, maxV - hi)
                if (hip) s = clip(clip(s, 1.0, 1.0, minU + maxV), -1.0, 1.0, maxV - maxU)
                emit(s, base, top, 10 + colour * 3 + shade(vx, vy))
                if (hip) {
                    // and the two short ones
                    s = clip(clip(roof, 1.0, 0.0, minU + lo), -1.0, 0.0, -(minU + hi))
                    s = clip(clip(s, -1.0, 1.0, minV - minU), -1.0, -1.0, -maxV - minU)
                    emit(s, base, top, 10 + colour * 3 + shade(-ux, -uy))
                    s = clip(clip(roof, -1.0, 0.0, -(maxU - lo)), 1.0, 0.0, maxU - hi)
                    s = clip(clip(s, 1.0, 1.0, maxU + minV), 1.0, -1.0, maxU - maxV)
                    emit(s, base, top, 10 + colour * 3 + shade(ux, uy))
                }
            }
        }
        sb.append("]}")
        return sb.toString()
    }
}
