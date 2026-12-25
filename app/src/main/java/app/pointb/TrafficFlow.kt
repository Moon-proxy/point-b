package app.pointb

import android.util.Log
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

/**
 * Traffic flow from TomTom: how fast traffic moves on every road (green free, orange slow,
 * red jammed). It comes as data, which the map draws as lines of its own (the "flowv" source of
 * the style), or, where that cannot be used, as TomTom's ready pictures laid over the map. Needs the user's own free TomTom key; the
 * key stays in this phone's settings. It is added to the requests here, at the moment they
 * are made, so it never becomes part of the map's addresses or of its cache.
 */
object TrafficFlow {

    /** TomTom's traffic service of the older generation, and the newer one ("Orbis"). */
    const val CLASSIC = "classic"
    const val ORBIS = "orbis"

    /** How often a picture on the screen is asked for again: traffic changes from minute to minute. */
    const val REFRESH_S = 150

    private const val TAG = "PointB"
    private const val HOST = "api.tomtom.com"

    @Volatile var key = ""

    /** How many tiles of traffic data (not pictures) TomTom has given in this run of the app. */
    val dataTiles = java.util.concurrent.atomic.AtomicInteger()

    /** Called once when TomTom stops accepting the key (with its answer code). */
    @Volatile var onRefused: ((Int) -> Unit)? = null
    @Volatile private var refusedSaid = false

    /** TomTom has refused the key in this run of the app (until a new key is set): no use asking again. */
    val refused: Boolean get() = refusedSaid

    private var client: OkHttpClient? = null

    /** The mark of a request made for a route, not by the map: it is not counted as the map's own. */
    private const val FOR_ROUTE = "route"

    /**
     * For the tests: traffic data for the routes from another address (its tiles are at
     * "zoom/x/y.pbf" under it), in place of TomTom and with no key.
     */
    @Volatile var testTiles: String? = null

    /** The addresses of the pictures, without the key. */
    fun tiles(api: String, dark: Boolean): String = if (api == ORBIS) {
        "https://$HOST/maps/orbis/traffic/flow/raster/tile/{z}/{x}/{y}?apiVersion=2&tileSize=512&style=" +
            (if (dark) "dark" else "light")
    } else {
        "https://$HOST/traffic/map/4/tile/flow/" + (if (dark) "relative0-dark" else "relative0") +
            "/{z}/{x}/{y}.png?tileSize=512&thickness=6"
    }

    /** Must run before the first map is made: the map then asks for everything through this client. */
    fun install() {
        val dispatcher = Dispatcher()
        dispatcher.maxRequestsPerHost = 20
        val client = OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(KeyAdder)
            .build()
        this.client = client
        HttpRequestUtil.setOkHttpClient(client)
    }

    /**
     * One tile of traffic data for a route, as TomTom gives it; null when there is none to be
     * had now (no key, the key refused, an answer that is not the data). Throws IOException
     * when TomTom cannot be reached. Blocks; call it from a worker thread.
     */
    fun routeTile(api: String, z: Int, x: Int, y: Int): ByteArray? {
        val c = client ?: return null
        val test = testTiles
        if (test == null && (key.isEmpty() || refusedSaid)) return null
        val address = if (test != null) "$test$z/$x/$y.pbf" else FlowTiles.address(api == ORBIS, z, x, y)
        val request = Request.Builder().url(address).tag(String::class.java, FOR_ROUTE).build()
        c.newCall(request).execute().use { r ->
            if (r.code != 200) return null
            return r.body?.bytes()
        }
    }

    private object KeyAdder : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val url = request.url
            val k = key
            if (!url.host.equals(HOST, ignoreCase = true) || !url.encodedPath.contains("/traffic/") || k.isEmpty()) {
                return chain.proceed(request)
            }
            val response = chain.proceed(request.newBuilder().url(url.newBuilder().setQueryParameter("key", k).build()).build())
            if (response.code == 401 || response.code == 403 || response.code == 429) {
                if (!refusedSaid) {
                    refusedSaid = true
                    Log.w(TAG, "traffic flow: TomTom answered " + response.code)
                    onRefused?.invoke(response.code)
                }
                return response
            }
            if (response.code == 200 && url.encodedPath.endsWith(".pbf") && request.tag(String::class.java) != FOR_ROUTE) {
                dataTiles.incrementAndGet()
            }
            // the map asks again for a picture that is still on the screen once this runs out
            return response.newBuilder()
                .header("Cache-Control", "max-age=$REFRESH_S")
                .removeHeader("Expires")
                .build()
        }
    }

    class Refused(val code: Int) : IOException("TomTom answered $code")

    /**
     * Which of TomTom's services gives pictures with this key: [CLASSIC] or [ORBIS].
     * Throws [Refused] when neither accepts the key, IOException when TomTom cannot be reached.
     * Blocks; call it from a worker thread.
     */
    fun check(k: String): String {
        val z = 12
        val n = 1 shl z
        val lat = Math.toRadians(51.05)
        val x = floor((-114.07 + 180.0) / 360.0 * n).toInt()
        val y = floor((1.0 - ln(tan(lat) + 1.0 / cos(lat)) / PI) / 2.0 * n).toInt()
        var refused = 0
        for (api in listOf(CLASSIC, ORBIS)) {
            val address = tiles(api, false).replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y") + "&key=" + k
            val c = URL(address).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            try {
                val code = c.responseCode
                val type = c.contentType ?: ""
                Log.i(TAG, "TomTom key check: $api answered $code $type")
                if (code == 200 && type.startsWith("image")) return api
                if (code == 401 || code == 403) refused = code
            } finally {
                c.disconnect()
            }
        }
        throw Refused(if (refused != 0) refused else 403)
    }

    /** A new key: say again should it be refused. */
    fun reset() {
        refusedSaid = false
    }
}
