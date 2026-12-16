package app.pointb

import java.io.File
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The houses with their own walls and roofs, cut into the tiles the map asks for. They are
 * made from the building outlines in the map's own tile archive, so they stand exactly on the
 * buildings the map draws, everywhere and at once, and are made on the map's worker threads:
 * the screen never waits for them. Safe to use from several threads.
 */
class HouseTiles(file: File) {
    private val archive = Pmtiles(file)
    private val zoom = minOf(14, archive.maxZoom)

    /** The houses whose middle lies in a tile of [zoom], by tile; the latest few. */
    private val cache = object : LinkedHashMap<Long, List<Roofs.Plan>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<Roofs.Plan>>?): Boolean = size > 12
    }

    /** One lock for each tile being read, so that the map's threads read a tile once, not each for itself. */
    private val reading = java.util.concurrent.ConcurrentHashMap<Long, Any>()

    private fun lon(x: Double, z: Int): Double = x / (1 shl z) * 360.0 - 180.0

    private fun lat(y: Double, z: Int): Double = Math.toDegrees(atan(sinh(PI * (1 - 2 * y / (1 shl z)))))

    private fun tileX(lon: Double): Int = floor((lon + 180.0) / 360.0 * (1 shl zoom)).toInt()

    private fun tileY(lat: Double): Int {
        val r = Math.toRadians(lat)
        return floor((1 - ln(tan(r) + 1 / kotlin.math.cos(r)) / PI) / 2 * (1 shl zoom)).toInt()
    }

    /** The houses of one tile of [zoom]. */
    fun plans(x: Int, y: Int): List<Roofs.Plan> {
        val key = x.toLong() shl 32 or (y.toLong() and 0xffffffffL)
        synchronized(cache) { cache[key] }?.let { return it }
        val lock = reading.getOrPut(key) { Any() }
        synchronized(lock) {
            synchronized(cache) { cache[key] }?.let { return it }
            val list = read(x, y)
            synchronized(cache) { cache[key] = list }
            reading.remove(key)
            return list
        }
    }

    private fun read(x: Int, y: Int): List<Roofs.Plan> {
        val list = ArrayList<Roofs.Plan>()
        val bytes = try {
            archive.tile(zoom, x, y)
        } catch (e: Exception) {
            null
        }
        val layer = bytes?.let { Mvt.polygons(it, "building") }
        if (layer != null) {
            val west = lon(x.toDouble(), zoom)
            val east = lon(x + 1.0, zoom)
            val north = lat(y.toDouble(), zoom)
            val south = lat(y + 1.0, zoom)
            val e = layer.extent.toDouble()
            for (r in layer.rings) {
                val height = r.props["render_height"] ?: 5.0
                if (height > 11.0 || (r.props["render_min_height"] ?: 0.0) > 0.0) continue
                val n = r.xy.size / 2
                if (n < 3 || n > 26) continue
                val ring = DoubleArray(n * 2)
                for (i in 0 until n) {
                    ring[i * 2] = lon(x + r.xy[i * 2] / e, zoom)
                    ring[i * 2 + 1] = lat(y + r.xy[i * 2 + 1] / e, zoom)
                }
                val p = Roofs.plan(Roofs.House(ring, height)) ?: continue
                // a house near the edge is in the next tile too: it belongs to the tile of its middle
                if (p.lon < west || p.lon >= east || p.lat <= south || p.lat > north) continue
                list.add(p)
            }
        }
        return list
    }

    /** Every part of every house that reaches into the box, to [out]. Gives the number of houses. */
    fun parts(west: Double, south: Double, east: Double, north: Double, maxSteps: Int, out: Roofs.Sink): Int {
        // a house of a neighbouring tile may reach in: look a little wider
        val m = 0.0006
        var count = 0
        for (x in tileX(west - m)..tileX(east + m)) {
            for (y in tileY(north + m)..tileY(south - m)) {
                for (p in plans(x, y)) {
                    if (p.east < west || p.west > east || p.north < south || p.south > north) continue
                    Roofs.parts(p, maxSteps, out)
                    count++
                }
            }
        }
        return count
    }
}
