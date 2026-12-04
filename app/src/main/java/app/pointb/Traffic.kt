package app.pointb

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Live road information from the City of Calgary's open data (no key needed):
 * the incidents its traffic centre currently reports, and its traffic cameras.
 * Everything here uses the network and blocks; call it from a worker thread.
 */
object Traffic {

    class Incident(val where: String, val what: String, val startedMs: Long, val lat: Double, val lon: Double)

    class Camera(val name: String, val url: String, val lat: Double, val lon: Double)

    private const val INCIDENTS = "https://data.calgary.ca/resource/4jah-h97u.json?\$limit=500"
    private const val CAMERAS =
        "https://data.calgary.ca/resource/k7p9-kppz.json?\$select=camera_url,camera_location,point&\$limit=1000"
    private const val CAMERA_LIST_MAX_AGE_MS = 24 * 3600_000L

    /** Incidents that are in effect right now. */
    fun incidents(): List<Incident> {
        val rows = JSONArray(get(INCIDENTS))
        val out = ArrayList<Incident>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val lat = r.optString("latitude").toDoubleOrNull() ?: continue
            val lon = r.optString("longitude").toDoubleOrNull() ?: continue
            out.add(Incident(r.optString("incident_info").trim(), r.optString("description").trim(),
                parseTime(r.optString("start_dt_utc")), lat, lon))
        }
        return out
    }

    /** The camera list changes rarely: it is kept in [cacheDir] for a day and reused when offline. */
    fun cameras(cacheDir: File): List<Camera> {
        val cache = File(cacheDir, "cameras.json")
        val fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < CAMERA_LIST_MAX_AGE_MS
        val text = if (fresh) {
            cache.readText()
        } else {
            try {
                get(CAMERAS).also { cache.writeText(it) }
            } catch (e: IOException) {
                if (cache.exists()) cache.readText() else throw e
            }
        }
        val rows = JSONArray(text)
        val out = ArrayList<Camera>()
        for (i in 0 until rows.length()) {
            val r = rows.getJSONObject(i)
            val url = r.optJSONObject("camera_url")?.optString("url") ?: continue
            val xy = r.optJSONObject("point")?.optJSONArray("coordinates") ?: continue
            if (url.isEmpty() || xy.length() < 2) continue
            out.add(Camera(r.optString("camera_location").trim(), url, xy.getDouble(1), xy.getDouble(0)))
        }
        return out
    }

    /** The current picture of a camera. */
    fun picture(url: String): Bitmap? {
        val c = open(url + (if (url.contains('?')) "&" else "?") + "t=" + System.currentTimeMillis() / 1000)
        try {
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            c.disconnect()
        }
    }

    /** "2026-12-04 04:17:49+00:00" (UTC) -> epoch milliseconds; 0 when it cannot be read. */
    fun parseTime(text: String): Long {
        if (text.length < 19) return 0L
        return try {
            val f = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
            f.timeZone = TimeZone.getTimeZone("UTC")
            f.parse(text.substring(0, 19).replace('T', ' '))?.time ?: 0L
        } catch (e: Exception) {
            0L
        }
    }

    private fun get(url: String): String {
        val c = open(url)
        try {
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 12_000
        c.readTimeout = 20_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "PointB/" + BuildConfig.VERSION_NAME)
        return c
    }
}
