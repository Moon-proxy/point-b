package app.pointb

import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot

object Geo {
    private const val M_PER_DEG = 111_320.0

    /** Flat-earth distance in metres; accurate enough inside one city. */
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dy = (lat2 - lat1) * M_PER_DEG
        val dx = (lon2 - lon1) * M_PER_DEG * cos(Math.toRadians((lat1 + lat2) / 2))
        return hypot(dx, dy)
    }

    fun formatDistance(m: Double): String = when {
        m < 950 -> String.format(Locale.ROOT, "%d м", (m / 10).toInt() * 10)
        m < 10_000 -> String.format(Locale.ROOT, "%.1f км", m / 1000)
        else -> String.format(Locale.ROOT, "%d км", (m / 1000).toInt())
    }

    /** The point [meters] away from a place in the compass direction [bearing]; returns lat, lon. */
    fun offset(lat: Double, lon: Double, bearing: Double, meters: Double): DoubleArray {
        val b = Math.toRadians(bearing)
        return doubleArrayOf(
            lat + meters * cos(b) / M_PER_DEG,
            lon + meters * kotlin.math.sin(b) / (M_PER_DEG * cos(Math.toRadians(lat))),
        )
    }

    /** Ring of points approximating a circle of [radiusM] metres, as [lon, lat] pairs. */
    fun circle(lat: Double, lon: Double, radiusM: Double, steps: Int = 48): List<DoubleArray> {
        val out = ArrayList<DoubleArray>(steps + 1)
        val dLat = radiusM / M_PER_DEG
        val dLon = radiusM / (M_PER_DEG * cos(Math.toRadians(lat)))
        for (i in 0..steps) {
            val a = 2 * Math.PI * i / steps
            out.add(doubleArrayOf(lon + dLon * cos(a), lat + dLat * kotlin.math.sin(a)))
        }
        return out
    }
}
