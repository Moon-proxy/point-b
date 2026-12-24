package app.pointb

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * Offline routing: the Valhalla engine (library "valhalla-mobile") over the road graph
 * from the data pack. Everything here blocks; call it from a worker thread.
 *
 * The engine is reached through reflection on purpose: its Kotlin API mentions types of
 * libraries that are only present at run time, and only two calls are needed —
 * `Valhalla(configPath)` and `routeRaw(json)`.
 */
class Router(private val context: Context, private val graph: File, private val config: File) : Closeable {
    /** The language the instructions of a route are written in ("ru-RU", "en-US", "uk-UA"). */
    @Volatile var language = "ru-RU"


    /**
     * One manoeuvre. [type] is Valhalla's manoeuvre type (10 right, 15 left, 4 destination, ...);
     * [beginIndex] is the point of the route line where it happens.
     */
    /**
     * A lane before a manoeuvre, from left to right. [directions]: where its arrows point, as bits
     * (see [THROUGH] and the rest). [use]: the arrow to follow for this manoeuvre, 0 if the lane
     * does not lead there. [best]: the lane the engine prefers among the usable ones.
     */
    class Lane(val directions: Int, val use: Int, val best: Boolean)

    class Step(
        val text: String, val meters: Double, val seconds: Double, val type: Int, val beginIndex: Int,
        val lanes: List<Lane>? = null,
    )

    /** [coords] is the line as lon, lat, lon, lat, ... */
    class Route(val coords: DoubleArray, val meters: Double, val seconds: Double, val steps: List<Step>)

    class Failure(val reason: Reason, detail: String) : Exception(detail)

    enum class Reason { NO_ROAD_NEARBY, NO_PATH, TOO_FAR, ENGINE }

    private var engine: Any? = null
    private var routeRaw: Method? = null
    private var traceRaw: Method? = null

    @Synchronized
    private fun start() {
        if (engine != null) return
        val json = JSONObject(config.readText())
        val mjolnir = json.getJSONObject("mjolnir")
        val scratch = File(context.cacheDir, "valhalla").apply { mkdirs() }
        // The configuration was written on the build machine: point every path at this device.
        mjolnir.put("tile_extract", graph.absolutePath)
        mjolnir.put("tile_dir", File(scratch, "tiles").absolutePath)
        for (key in arrayOf("admin", "timezone", "landmarks", "traffic_extract", "transit_dir", "transit_feeds_dir")) {
            if (mjolnir.has(key)) mjolnir.put(key, File(scratch, key).absolutePath)
        }
        json.optJSONObject("additional_data")?.put("elevation", File(scratch, "elevation").absolutePath)
        val run = File(context.filesDir, "valhalla-run.json")
        // org.json writes "/" as "\/": legal JSON, but keep the file plain for the native parser
        run.writeText(json.toString().replace("\\/", "/"))
        try {
            val cls = Class.forName("com.valhalla.valhalla.Valhalla")
            val instance = cls.getConstructor(String::class.java).newInstance(run.absolutePath)
            routeRaw = cls.getMethod("routeRaw", String::class.java)
            traceRaw = try {
                cls.getMethod("traceAttributesRaw", String::class.java)
            } catch (e: Throwable) {
                null
            }
            engine = instance
            Log.i(TAG, "routing engine started, graph " + graph.length() / 1_000_000 + " MB")
        } catch (e: Throwable) {
            val cause = (e as? InvocationTargetException)?.targetException ?: e
            Log.e(TAG, "routing engine failed to start", cause)
            throw Failure(Reason.ENGINE, cause.toString())
        }
    }

    /**
     * The best route first, then up to [alternates] reasonable other ways (the engine offers
     * them only when they exist). [mode] is a Valhalla costing: "auto", "pedestrian" or "bicycle".
     */
    fun routes(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, mode: String, alternates: Int): List<Route> {
        start()
        val request = JSONObject()
            .put("locations", JSONArray().put(location(fromLat, fromLon)).put(location(toLat, toLon)))
            .put("costing", mode)
            .put("units", "kilometers")
            .put("language", language)
            .put("directions_options", JSONObject().put("units", "kilometers").put("language", language))
            .put("turn_lanes", true)
        if (alternates > 0) request.put("alternates", alternates)
        val answer: String = try {
            routeRaw!!.invoke(engine, request.toString()) as String
        } catch (e: Throwable) {
            val cause = (e as? InvocationTargetException)?.targetException ?: e
            val text = cause.toString()
            Log.w(TAG, "route failed: $text")
            throw Failure(reasonOf(text), text)
        }
        val out = ArrayList<Route>()
        try {
            val json = JSONObject(answer)
            out.add(parseTrip(json.getJSONObject("trip")))
            val others = json.optJSONArray("alternates")
            if (others != null) {
                for (i in 0 until others.length()) {
                    val trip = others.optJSONObject(i)?.optJSONObject("trip") ?: continue
                    try {
                        out.add(parseTrip(trip))
                    } catch (e: Exception) {
                        Log.w(TAG, "alternate route skipped: $e")
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "unexpected routing answer: " + answer.take(300))
            throw Failure(reasonOf(answer), answer.take(300))
        }
        return out
    }

    private fun parseTrip(trip: JSONObject): Route {
        val coords = ArrayList<Double>()
        val steps = ArrayList<Step>()
        val legs = trip.getJSONArray("legs")
        for (i in 0 until legs.length()) {
            val leg = legs.getJSONObject(i)
            val firstPoint = coords.size / 2
            decodePolyline6(leg.getString("shape"), coords)
            val maneuvers = leg.optJSONArray("maneuvers") ?: continue
            for (j in 0 until maneuvers.length()) {
                val m = maneuvers.getJSONObject(j)
                var lanes: List<Lane>? = null
                val marked = m.optJSONArray("lanes")
                if (marked != null && marked.length() > 1) {
                    val list = ArrayList<Lane>()
                    for (q in 0 until marked.length()) {
                        val lane = marked.optJSONObject(q) ?: continue
                        val active = lane.optInt("active", 0)
                        list.add(Lane(lane.optInt("directions", 0), if (active != 0) active else lane.optInt("valid", 0), active != 0))
                    }
                    // lanes that all lead the same way say nothing
                    if (list.any { it.use != 0 } && list.any { it.use == 0 }) lanes = list
                }
                steps.add(Step(
                    m.optString("instruction"), m.optDouble("length", 0.0) * 1000.0, m.optDouble("time", 0.0),
                    m.optInt("type", 0), firstPoint + m.optInt("begin_shape_index", 0), lanes,
                ))
            }
        }
        val summary = trip.getJSONObject("summary")
        return Route(coords.toDoubleArray(), summary.getDouble("length") * 1000.0, summary.getDouble("time"), steps)
    }

    /**
     * The speed limits along a line the engine has built itself ([coords]: lon, lat, ...), as
     * stretches in metres from its start. Roads whose limit is not mapped are left out.
     */
    fun limits(coords: DoubleArray): List<Drive.Stretch> {
        start()
        val shape = JSONArray()
        for (i in 0 until coords.size / 2) shape.put(JSONObject().put("lat", coords[i * 2 + 1]).put("lon", coords[i * 2]))
        val json = trace(shape, "walk_or_snap") ?: return emptyList()
        val line = ArrayList<Double>()
        decodePolyline6(json.optString("shape"), line)
        val n = line.size / 2
        if (n < 2) return emptyList()
        val k = Math.cos(Math.toRadians(line[1]))
        val cum = DoubleArray(n)
        for (i in 1 until n) {
            cum[i] = cum[i - 1] + Math.hypot((line[i * 2] - line[i * 2 - 2]) * k * 111_320.0, (line[i * 2 + 1] - line[i * 2 - 1]) * 111_320.0)
        }
        val out = ArrayList<Drive.Stretch>()
        val edges = json.getJSONArray("edges")
        var known = 0.0
        for (i in 0 until edges.length()) {
            val e = edges.getJSONObject(i)
            val kmh = e.optInt("speed_limit", 0)
            if (kmh <= 0 || kmh > 150) continue
            val from = cum[e.optInt("begin_shape_index", 0).coerceIn(0, n - 1)]
            val to = cum[e.optInt("end_shape_index", 0).coerceIn(0, n - 1)]
            if (to <= from) continue
            known += to - from
            val last = out.lastOrNull()
            if (last != null && last.kmh == kmh && from - last.to < 1.0) {
                out[out.size - 1] = Drive.Stretch(last.from, to, kmh)
            } else {
                out.add(Drive.Stretch(from, to, kmh))
            }
        }
        Log.i(TAG, String.format(java.util.Locale.ROOT, "limits: %.1f of %.1f km of the route have a mapped speed limit, %d stretches",
            known / 1000.0, cum[n - 1] / 1000.0, out.size))
        return out
    }

    /** The speed limit of the road under the last of a few recent positions (lat, lon); 0 = not known. */
    fun limitUnder(trail: List<DoubleArray>): Int {
        start()
        val shape = JSONArray()
        for (p in trail) shape.put(JSONObject().put("lat", p[0]).put("lon", p[1]))
        val json = trace(shape, "map_snap") ?: return 0
        val edges = json.optJSONArray("edges") ?: return 0
        if (edges.length() == 0) return 0
        val kmh = edges.getJSONObject(edges.length() - 1).optInt("speed_limit", 0)
        return if (kmh in 1..150) kmh else 0
    }

    private fun trace(shape: JSONArray, match: String): JSONObject? {
        val method = traceRaw ?: return null
        val request = JSONObject()
            .put("shape", shape)
            .put("costing", "auto")
            .put("shape_match", match)
            .put("filters", JSONObject().put("action", "include").put("attributes", JSONArray()
                .put("edge.speed_limit").put("edge.begin_shape_index").put("edge.end_shape_index").put("shape")))
        return try {
            val answer = method.invoke(engine, request.toString()) as String
            val json = JSONObject(answer)
            if (json.has("edges")) {
                json
            } else {
                Log.w(TAG, "trace: " + answer.take(200))
                null
            }
        } catch (e: Throwable) {
            val cause = (e as? InvocationTargetException)?.targetException ?: e
            Log.w(TAG, "trace failed: " + cause.toString().take(200))
            null
        }
    }

    private fun location(lat: Double, lon: Double): JSONObject =
        JSONObject().put("lat", lat).put("lon", lon).put("type", "break")

    /** Valhalla error numbers: 170/171 no road near a point, 442 no path, 154 too far apart. */
    private fun reasonOf(text: String): Reason = when {
        Regex("\\b17[01]\\b").containsMatchIn(text) || text.contains("No suitable edges", true) -> Reason.NO_ROAD_NEARBY
        Regex("\\b442\\b").containsMatchIn(text) || text.contains("No path could be found", true) -> Reason.NO_PATH
        Regex("\\b154\\b").containsMatchIn(text) || text.contains("exceeds the max distance", true) -> Reason.TOO_FAR
        else -> Reason.ENGINE
    }

    override fun close() {
        try {
            (engine as? Closeable)?.close()
        } catch (e: Throwable) {
        }
        engine = null
    }

    companion object {
        // where the arrows of a lane point, as the engine numbers them
        const val THROUGH = 2
        const val SHARP_LEFT = 4
        const val LEFT = 8
        const val SLIGHT_LEFT = 16
        const val SLIGHT_RIGHT = 32
        const val RIGHT = 64
        const val SHARP_RIGHT = 128
        const val REVERSE = 256
        const val MERGE_LEFT = 512
        const val MERGE_RIGHT = 1024

        private const val TAG = "PointB"

        /** Google polyline with 6 decimal places, as Valhalla writes route shapes. Appends lon, lat pairs. */
        fun decodePolyline6(encoded: String, out: MutableList<Double>) {
            var index = 0
            var lat = 0L
            var lon = 0L
            while (index < encoded.length) {
                var shift = 0
                var result = 0L
                var b: Int
                do {
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20 && index < encoded.length)
                lat += if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                shift = 0
                result = 0L
                if (index >= encoded.length) break
                do {
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20 && index < encoded.length)
                lon += if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                out.add(lon / 1e6)
                out.add(lat / 1e6)
            }
        }
    }
}
