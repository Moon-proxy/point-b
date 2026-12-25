package app.pointb

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone

/**
 * Calgary Transit as it runs right now: the city's open feeds of where every bus and train
 * is, and of when they are expected at their stops (Open Government Licence - City of Calgary).
 * The timetable itself is in the data pack; these feeds need the network.
 */
object Transit {
    private const val VEHICLES = "https://data.calgary.ca/download/am7c-qe3u/application%2Foctet-stream"
    private const val UPDATES = "https://data.calgary.ca/download/gs4m-mdc2/application%2Foctet-stream"

    /** The timetable speaks of the time in Calgary, wherever the phone is. */
    val ZONE: TimeZone = TimeZone.getTimeZone("America/Edmonton")

    /** For the tests: the feeds from another address ("vehicles.pb" and "updates.pb" under it). */
    @Volatile var testBase: String? = null

    /** The largest answer taken: the feeds are a few megabytes at most. */
    private const val LIMIT = 24 * 1024 * 1024

    private fun fetch(address: String): ByteArray {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 25_000
        c.setRequestProperty("User-Agent", "PointB")
        try {
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            c.inputStream.use { input ->
                val out = ByteArrayOutputStream(256 * 1024)
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > LIMIT) throw IOException("the answer is too long")
                }
                return out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }

    /** Every bus and train on the road. Blocks; throws IOException when the city cannot be reached. */
    fun vehicles(): List<TransitLive.Vehicle> = TransitLive.vehicles(fetch(testBase?.let { it + "vehicles.pb" } ?: VEHICLES))

    /** The buses expected at the stop the city knows by [stopCode]. Blocks; throws IOException. */
    fun arrivals(stopCode: String): List<TransitLive.Arrival> =
        TransitLive.arrivals(fetch(testBase?.let { it + "updates.pb" } ?: UPDATES), stopCode)

    /** "RICHMOND RD SW" as it is written on a map: "Richmond Rd SW". */
    fun niceName(s: String): String {
        if (s.isEmpty() || s.any { it.isLowerCase() }) return s
        return s.split(' ').joinToString(" ") { w ->
            when {
                w.isEmpty() -> w
                w in KEPT -> w
                w.any { it.isDigit() } -> w.lowercase().replaceFirstChar { it.uppercase() }.let { if (it.length <= 3) w else it }
                else -> w.lowercase().split('/').joinToString("/") { part ->
                    part.split('-').joinToString("-") { it.replaceFirstChar { ch -> ch.uppercase() } }
                }
            }
        }
    }

    private val KEPT = setOf("N", "S", "E", "W", "NE", "NW", "SE", "SW", "NB", "SB", "EB", "WB", "LRT", "MAX", "BRT", "SAIT", "YYC")
}
