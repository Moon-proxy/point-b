package app.pointb

import java.io.File
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The woods of the map, read straight from the map's own tile archive: their outlines with
 * the clearings in them. The trees of the 3D view are planted into these. Reading them here,
 * on a worker thread, takes nothing from the thread that moves the map under a finger (asking
 * the drawn map for them had to be done on that thread, and held it up).
 */
class WoodTiles(file: File) {
    private val archive = Pmtiles(file)
    private val zoom = minOf(14, archive.maxZoom)

    /** The woods of a tile of [zoom]; the latest few tiles. */
    private val cache = object : LinkedHashMap<Long, List<Trees.Wood>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<Trees.Wood>>?): Boolean = size > 16
    }

    private fun tileX(lon: Double): Int = floor((lon + 180.0) / 360.0 * (1 shl zoom)).toInt()

    private fun tileY(lat: Double): Int {
        val r = Math.toRadians(lat)
        return floor((1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * (1 shl zoom)).toInt()
    }

    /** Every wood that reaches into the box. A wood cut by the edge of a tile comes as a part from each tile. */
    @Synchronized
    fun woods(west: Double, south: Double, east: Double, north: Double): List<Trees.Wood> {
        val out = ArrayList<Trees.Wood>()
        for (x in tileX(west)..tileX(east)) {
            for (y in tileY(north)..tileY(south)) {
                val key = x.toLong() shl 32 or (y.toLong() and 0xffffffffL)
                val list = cache[key] ?: read(x, y).also { cache[key] = it }
                for (w in list) if (w.east >= west && w.west <= east && w.north >= south && w.south <= north) out.add(w)
            }
        }
        return out
    }

    private fun read(x: Int, y: Int): List<Trees.Wood> {
        val bytes = try {
            archive.tile(zoom, x, y)
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return try {
            parse(bytes, zoom, x, y)
        } catch (e: RuntimeException) {
            emptyList()
        }
    }

    companion object {
        private const val LAYER = "landcover"
        private const val KEY = "class"
        private const val VALUE = "wood"

        /** The woods of one tile of the map (a vector tile, unpacked), with their places on the Earth. */
        fun parse(tile: ByteArray, z: Int, x: Int, y: Int): List<Trees.Wood> {
            val out = ArrayList<Trees.Wood>()
            val t = Pbf(tile, 0, tile.size)
            while (t.more()) {
                val key = t.key()
                if (key ushr 3 == 3 && key and 7 == 2) layer(t.part(), z, x, y, out) else t.skip(key and 7)
            }
            return out
        }

        private fun layer(l: Pbf, z: Int, x: Int, y: Int, out: ArrayList<Trees.Wood>) {
            var name = ""
            var extent = 4096
            val keys = ArrayList<String>()
            val values = ArrayList<String?>()        // the values that are texts; the others as null
            val features = ArrayList<Pbf>()
            while (l.more()) {
                val key = l.key()
                val field = key ushr 3
                val wire = key and 7
                when {
                    field == 1 && wire == 2 -> name = l.string()
                    field == 2 && wire == 2 -> features.add(l.part())
                    field == 3 && wire == 2 -> keys.add(l.string())
                    field == 4 && wire == 2 -> {
                        val v = l.part()
                        var text: String? = null
                        while (v.more()) {
                            val k = v.key()
                            if (k ushr 3 == 1 && k and 7 == 2) text = v.string() else v.skip(k and 7)
                        }
                        values.add(text)
                    }
                    field == 5 && wire == 0 -> extent = l.varint().toInt()
                    else -> l.skip(wire)
                }
            }
            if (name != LAYER || extent <= 0) return
            val scale = (1 shl z).toDouble()
            for (f in features) {
                var type = 0
                var tags: IntArray? = null
                var geometry: IntArray? = null
                while (f.more()) {
                    val key = f.key()
                    val field = key ushr 3
                    val wire = key and 7
                    when {
                        field == 2 && wire == 2 -> tags = f.packed()
                        field == 3 && wire == 0 -> type = f.varint().toInt()
                        field == 4 && wire == 2 -> geometry = f.packed()
                        else -> f.skip(wire)
                    }
                }
                if (type != 3 || geometry == null || tags == null) continue
                var wood = false
                var i = 0
                while (i + 1 < tags.size) {
                    if (keys.getOrNull(tags[i]) == KEY && values.getOrNull(tags[i + 1]) == VALUE) wood = true
                    i += 2
                }
                if (!wood) continue
                // the drawing commands: move to a point (a new ring begins), lines to the next ones, close
                val rings = ArrayList<DoubleArray>()
                var ring = ArrayList<Double>()
                var cx = 0
                var cy = 0
                fun close() {
                    if (ring.size >= 6) rings.add(ring.toDoubleArray())
                    ring = ArrayList()
                }
                i = 0
                while (i < geometry.size) {
                    val command = geometry[i] and 7
                    var count = geometry[i] ushr 3
                    i++
                    if (command == 1 || command == 2) {
                        while (count > 0 && i + 1 < geometry.size) {
                            cx += (geometry[i] ushr 1) xor -(geometry[i] and 1)
                            cy += (geometry[i + 1] ushr 1) xor -(geometry[i + 1] and 1)
                            i += 2
                            if (command == 1) close()
                            val wx = (x + cx.toDouble() / extent) / scale
                            val wy = (y + cy.toDouble() / extent) / scale
                            ring.add(wx * 360.0 - 180.0)
                            ring.add(Math.toDegrees(atan(sinh(PI * (1.0 - 2.0 * wy)))))
                            count--
                        }
                    } else if (command == 7) {
                        close()
                    } else {
                        break
                    }
                }
                close()
                // outer rings and holes together: a point is in the wood when it is inside an odd number of them
                if (rings.isNotEmpty()) out.add(Trees.Wood(rings))
            }
        }
    }
}
