package app.pointb

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 511 Alberta, the province's road report (https://511.alberta.ca/developers/doc):
 * incidents, closures and roadwork on highways, winter road conditions, highway cameras.
 * It needs a free developer key, which the user enters in the app; nothing is asked
 * without one. The service allows ten calls a minute. Blocking: use a worker thread.
 */
object Alberta511 {

    const val OFFICIAL = "https://511.alberta.ca/api/"

    /** [kind]: "incident", "closure", "work" or "info". [line] is lon, lat pairs or null. */
    class Event(
        val kind: String, val road: String, val what: String, val details: String,
        val updatedMs: Long, val lat: Double, val lon: Double, val line: DoubleArray?,
    )

    /** [level]: 0 bare, 1 partly covered, 2 covered with snow or ice, 3 closed or travel not recommended. */
    class Condition(
        val road: String, val where: String, val text: String, val level: Int,
        val updatedMs: Long, val lines: List<DoubleArray>,
    )

    class KeyRejected : IOException("511 Alberta did not accept the key")

    /** [box] is west, south, east, north. */
    fun events(base: String, key: String, box: DoubleArray): List<Event> {
        val rows = JSONArray(get(base + "v2/get/event", key))
        val now = System.currentTimeMillis()
        val out = ArrayList<Event>()
        for (i in 0 until rows.length()) {
            val r = rows.optJSONObject(i) ?: continue
            val lat = r.optDouble("Latitude", Double.NaN)
            val lon = r.optDouble("Longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN() || !inside(box, lat, lon)) continue
            val end = seconds(r, "PlannedEndDate")
            if (end > 0 && end * 1000 < now - 6 * 3600_000L) continue        // long over
            val type = r.optString("EventType")
            val kind = when {
                r.optBoolean("IsFullClosure", false) || type.equals("closures", true) -> "closure"
                type.equals("accidentsAndIncidents", true) -> "incident"
                type.equals("roadwork", true) -> "work"
                type.equals("restrictionClass", true) -> continue           // notices about oversize loads
                else -> "info"
            }
            val what = text(r, "Description")
            val details = listOf(text(r, "Details"), text(r, "LanesAffected").takeIf { !it.equals("No Data", true) } ?: "")
                .filter { it.isNotEmpty() && it != what }.joinToString("\n")
            val line = text(r, "EncodedPolyline").takeIf { it.length > 3 }?.let { decodePolyline5(it) }?.takeIf { it.size >= 4 }
            out.add(Event(kind, text(r, "RoadwayName"), what, details, seconds(r, "LastUpdated") * 1000, lat, lon, line))
        }
        return out
    }

    fun conditions(base: String, key: String, box: DoubleArray): List<Condition> {
        val rows = JSONArray(get(base + "v3/get/winterroads", key))
        val out = ArrayList<Condition>()
        for (i in 0 until rows.length()) {
            val r = rows.optJSONObject(i) ?: continue
            val primary = text(r, "Primary Condition")
            val level = levelOf(primary)
            if (level < 0) continue
            // the documentation calls the line a string, its sample shows a list of strings
            val encoded = ArrayList<String>()
            val list = r.optJSONArray("EncodedPolyline")
            if (list != null) {
                for (j in 0 until list.length()) encoded.add(list.optString(j))
            } else {
                encoded.add(text(r, "EncodedPolyline"))
            }
            val lines = encoded.filter { it.length > 3 }.map { decodePolyline5(it) }.filter { it.size >= 4 && touches(box, it) }
            if (lines.isEmpty()) continue
            val more = ArrayList<String>()
            val second = r.optJSONArray("Secondary Conditions")
            if (second != null) {
                for (j in 0 until second.length()) second.optString(j).takeIf { it.isNotBlank() }?.let { more.add(it) }
            } else {
                text(r, "Secondary Conditions").takeIf { it.isNotEmpty() }?.let { more.add(it) }
            }
            val visibility = text(r, "Visibility")
            val description = (listOf(primary) + more + (if (visibility.isEmpty()) emptyList() else listOf("Visibility: $visibility")))
                .joinToString(" · ")
            out.add(Condition(text(r, "RoadwayName"), text(r, "LocationDescription"), description, level,
                seconds(r, "LastUpdated") * 1000, lines))
        }
        return out
    }

    /** Highway cameras; the list is kept in [cacheDir] for a day. Cameras without a usable picture are skipped. */
    fun cameras(base: String, key: String, box: DoubleArray, cacheDir: File): List<Traffic.Camera> {
        val cache = File(cacheDir, "cameras511.json")
        val fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < 24 * 3600_000L
        val body = if (fresh) cache.readText() else get(base + "v2/get/cameras", key).also { cache.writeText(it) }
        val rows = JSONArray(body)
        val out = ArrayList<Traffic.Camera>()
        for (i in 0 until rows.length()) {
            val r = rows.optJSONObject(i) ?: continue
            val lat = r.optDouble("Latitude", Double.NaN)
            val lon = r.optDouble("Longitude", Double.NaN)
            if (lat.isNaN() || lon.isNaN() || !inside(box, lat, lon)) continue
            val views = r.optJSONArray("Views") ?: continue
            var url = ""
            for (j in 0 until views.length()) {
                val v = views.optJSONObject(j) ?: continue
                if (!v.optString("Status", "Enabled").equals("Enabled", true)) continue
                url = v.optString("Url")
                if (url.startsWith("http")) break
            }
            if (!url.startsWith("http")) continue
            val name = text(r, "Location").ifEmpty { text(r, "Roadway") }
            out.add(Traffic.Camera(name, url, lat, lon))
        }
        return out
    }

    private fun levelOf(condition: String): Int {
        val c = condition.lowercase()
        return when {
            c.isEmpty() || c.contains("no report") -> -1
            c.contains("closed") || c.contains("not recommended") || c.contains("not advised") -> 3
            c.contains("partly") || c.contains("partially") -> 1
            c.contains("covered") || c.contains("ice") || c.contains("snow") -> 2
            c.contains("bare") || c.contains("dry") || c.contains("wet") -> 0
            else -> -1
        }
    }

    private fun text(r: JSONObject, name: String): String =
        if (r.isNull(name)) "" else r.optString(name).trim()

    private fun seconds(r: JSONObject, name: String): Long = if (r.isNull(name)) 0L else r.optLong(name, 0L)

    private fun inside(box: DoubleArray, lat: Double, lon: Double) =
        lon >= box[0] && lon <= box[2] && lat >= box[1] && lat <= box[3]

    private fun touches(box: DoubleArray, line: DoubleArray): Boolean {
        var i = 0
        while (i + 1 < line.size) {
            if (inside(box, line[i + 1], line[i])) return true
            i += 2
        }
        return false
    }

    private fun get(url: String, key: String): String {
        val c = URL("$url?key=" + java.net.URLEncoder.encode(key, "UTF-8") + "&format=json").openConnection() as HttpURLConnection
        c.connectTimeout = 12_000
        c.readTimeout = 25_000
        c.setRequestProperty("User-Agent", "PointB/" + BuildConfig.VERSION_NAME)
        try {
            val code = c.responseCode
            if (code != 200) {
                val body = try {
                    c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                } catch (e: Exception) {
                    ""
                }
                if (body.contains("Invalid Key", true) || code == 401 || code == 403) throw KeyRejected()
                throw IOException("HTTP $code")
            }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Google's encoded polyline (5 decimal places) -> lon, lat pairs. */
    fun decodePolyline5(encoded: String): DoubleArray {
        val out = ArrayList<Double>()
        var index = 0
        var lat = 0L
        var lon = 0L
        try {
            while (index < encoded.length) {
                var shift = 0
                var result = 0L
                var b: Int
                do {
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20)
                lat += if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                shift = 0
                result = 0L
                do {
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20)
                lon += if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                out.add(lon / 1e5)
                out.add(lat / 1e5)
            }
        } catch (e: IndexOutOfBoundsException) {
            // a cut-off string: keep what was read
        }
        return out.toDoubleArray()
    }
}
