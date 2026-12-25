package app.pointb

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.format.DateUtils
import android.text.style.ImageSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.MotionEvent
import android.view.Choreographer
import android.view.Gravity
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.snackbar.Snackbar
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.OnMapReadyCallback
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.CustomGeometrySource
import org.maplibre.android.style.sources.CustomGeometrySourceOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.GeometryTileProvider
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import org.maplibre.geojson.MultiPolygon
import org.maplibre.geojson.Point
import org.maplibre.geojson.Polygon
import java.util.Date
import java.io.IOException
import java.util.Locale
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    /** One end of a route. [isMe]: follow the phone's position instead of fixed coordinates. */
    /** [remembered]: a trip to this end goes into the trip history (the home and the routes of the tests do not). */
    private class Endpoint(val name: String, val lat: Double, val lon: Double, val isMe: Boolean, val remembered: Boolean = true)

    /** One way to get there: the route, where it passes traffic lights, where its label goes on the map. */
    private class Option(
        val route: Router.Route, val lights: List<DoubleArray>?, val labelAt: DoubleArray,
        val cams: List<Enforcement.Ahead>,
    )

    private lateinit var mapView: MapView
    private lateinit var searchInput: EditText
    private lateinit var clearBtn: View
    private lateinit var resultsCard: View
    private lateinit var resultsList: RecyclerView
    private lateinit var emptyText: View
    private lateinit var placeCard: View
    private lateinit var placeTitle: TextView
    private lateinit var placeSubtitle: TextView
    private lateinit var placeAddress: TextView
    private lateinit var placeDrive: TextView
    private lateinit var areaPill: TextView
    private lateinit var placeHours: TextView
    private lateinit var placeEntrance: TextView
    private lateinit var placeImage: ImageView
    private lateinit var btnTraffic: ImageView
    private lateinit var chipsScroll: View
    private lateinit var chipsRow: LinearLayout
    private lateinit var routeCard: View
    private lateinit var routeFromText: TextView
    private lateinit var routeToText: TextView
    private lateinit var routeSummary: TextView
    private lateinit var routeDetail: TextView
    private lateinit var routeSteps: View
    private lateinit var routeModes: MaterialButtonToggleGroup
    private lateinit var routeOptionsScroll: View
    private lateinit var routeOptions: LinearLayout
    private lateinit var routeLightsBadge: View
    private lateinit var routeLightsIcon: ImageView
    private lateinit var routeLightsCount: TextView
    private lateinit var routeButtons: View
    private lateinit var topPanel: View
    private lateinit var tripTop: View
    private lateinit var tripBottom: View
    private lateinit var tripArrow: ImageView
    private lateinit var tripDistance: TextView
    private lateinit var tripInstruction: TextView
    private lateinit var tripLeft: TextView
    private lateinit var tripEta: TextView
    private lateinit var btnCall: MaterialButton
    private lateinit var btnSite: MaterialButton
    private lateinit var btn3d: TextView
    private lateinit var setupOverlay: View
    private lateinit var setupStatus: TextView
    private lateinit var setupProgress: LinearProgressIndicator
    private lateinit var setupRetry: View
    private lateinit var showAllRow: TextView
    private lateinit var speedBadge: View
    private lateinit var limitSign: TextView
    private lateinit var limitBox: View
    private lateinit var speedUnit: TextView
    private lateinit var tripLanes: ImageView
    private lateinit var tripPuck: ImageView
    private var puckOn = false
    private var puckLogAt = 0L
    private lateinit var routeCamsBadge: View
    private lateinit var routeCamsIcon: ImageView
    private lateinit var routeCamsCount: TextView
    private var lanesShown: List<Router.Lane>? = null
    private var lanesHeldUntil = 0L
    private lateinit var speedNow: TextView
    private lateinit var settings: Settings
    private lateinit var assistant: Assistant
    private lateinit var drive: Drive
    private lateinit var placeFav: TextView
    private lateinit var placeHome: ImageView
    private lateinit var placePlan: TextView
    private lateinit var planFloors: LinearLayout
    private var lastBuilding: Bld? = null       // the building of the last tap on the map
    private var planItems: List<SearchDb.Indoor> = emptyList()
    private var planLevel = 0.0
    private var planName = ""
    private var planTiltBefore = 0.0
    private var planCheckGen = 0
    private lateinit var placeOrgs: TextView
    private lateinit var listTitle: TextView
    private lateinit var listAction: TextView
    private lateinit var placePhone: TextView
    private lateinit var placeEmail: TextView
    private var tallList = false
    @Volatile private var houseTiles: HouseTiles? = null
    private var houseTilesOf: File? = null

    /** The woods of the map, read from its archive for planting the trees. */
    @Volatile private var woodTiles: WoodTiles? = null
    private val houseTilesMade = java.util.concurrent.atomic.AtomicInteger()
    private var buildingShown = false
    private lateinit var favorites: Favorites
    private lateinit var history: History
    private lateinit var voicePack: VoicePack
    private lateinit var neural: NeuralVoice
    private var voiceLoading = false
    private var orgsHere: List<Place> = emptyList()
    private var category: ChipDef? = null
    private val artExec: ExecutorService = Executors.newSingleThreadExecutor()
    /**
     * The houses with their own walls and roofs, made by the map's worker threads for each
     * tile it is about to draw - never on the screen's thread, and never waiting for the map
     * to stand still.
     */
    private val houseProvider = object : GeometryTileProvider {
        override fun getFeaturesForBounds(bounds: LatLngBounds, zoomLevel: Int): FeatureCollection {
            val ht = houseTiles ?: return FeatureCollection.fromFeatures(ArrayList<Feature>())
            val began = SystemClock.elapsedRealtime()
            val list = ArrayList<Feature>(2048)
            val houses = try {
                ht.parts(bounds.longitudeWest, bounds.latitudeSouth, bounds.longitudeEast, bounds.latitudeNorth, if (zoomLevel >= 16) 6 else 3) { ring, b, h, paint ->
                    val n = ring.size / 2
                    val pts = ArrayList<Point>(n + 1)
                    for (i in 0 until n) pts.add(Point.fromLngLat(ring[i * 2], ring[i * 2 + 1]))
                    pts.add(pts[0])
                    val f = Feature.fromGeometry(Polygon.fromLngLats(listOf<List<Point>>(pts)))
                    f.addNumberProperty("b", b)
                    f.addNumberProperty("h", h)
                    f.addNumberProperty("p", paint)
                    list.add(f)
                }
            } catch (e: Exception) {
                Log.w(TAG, "houses: $e")
                0
            }
            val made = houseTilesMade.incrementAndGet()
            if (houses > 0 && (made <= 6 || made % 40 == 0)) {
                Log.i(TAG, "houses: tile at zoom " + zoomLevel + ", " + houses + " houses, " + list.size + " parts, " + (SystemClock.elapsedRealtime() - began) + " ms")
            }
            return FeatureCollection.fromFeatures(list)
        }
    }

    // what a route carries besides its lights
    private var decorated: Router.Route? = null
    private var routeStops: List<DoubleArray> = emptyList()
    private var routeCams: List<Enforcement.Ahead> = emptyList()

    // a trip: the marker glides between fixes, and the line behind it is taken off the map
    private var gliding = false
    private var fixAlong = 0.0          // the last fix of a trip: where on the route, how fast, when
    private var fixSpeed = 0.0
    private var fixAt = 0L
    private var shownSpeed = 0.0
    private var drawnAlong = -1.0       // what the last frame of a trip showed
    private var drawnBearing = -1.0
    private var drawnFollow = false
    private var lastHeadAt = 0L
    private var freeFix: Location? = null   // the same without a route
    private var freeAt = 0L
    private var freeLat = 0.0
    private var freeLon = 0.0
    private var freeEast = 0.0          // its pace, metres a second
    private var freeNorth = 0.0
    private var freeRunning = false
    private var freeFrameAt = 0L
    private val freeFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!freeRunning) return
            freeStep()
            if (freeRunning) Choreographer.getInstance().postFrameCallback(this)
        }
    }
    private var glideFrom = 0.0
    private var glideEnd = 0.0
    private var glideStart = 0L
    private var glideMs = 1000L
    private var lastFixAt = 0L
    private var lastGlideFrame = 0L
    private var shownAlong = 0.0
    private var shownBearing = 0.0
    private var restFrom = 0.0
    private var redrawAt = 0.0
    private var lastIdleWork = 0L
    private val glideFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!gliding || trip == null) {
                gliding = false
                return
            }
            glideStep()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    // trees of the woods in 3D
    private var treesKey = ""
    private var treesShown = false
    private lateinit var pack: DataPack
    private var info: DataPack.Info? = null
    private var db: SearchDb? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private lateinit var adapter: ResultsAdapter
    private lateinit var tracker: LocationTracker

    private val ui = Handler(Looper.getMainLooper())
    private val net: ExecutorService = Executors.newSingleThreadExecutor()

    // updates of the app itself
    private val appUpdate by lazy { AppUpdate(this) }
    private var appRelease: AppUpdate.Release? = null
    private var appUpdateAfterTrip = false
    private var appUpdateAllowAsked = false
    private var appUpdateRunning = false
    private val dbExec: ExecutorService = Executors.newSingleThreadExecutor()

    private var searchGen = 0
    private var poiGen = 0
    private var followOnFirstFix = false
    private var freeFollow = false          // the map keeps the dot in sight, from a tap on "my location" until a finger moves the map
    private var followAfter = 0L            // ...once the flight to the dot is over
    private var followAt: LatLng? = null    // where the following put the map last
    private var paddingSet = false
    private var selected: Place? = null
    private var pendingIntent: Intent? = null
    private var suppressSearch = false
    private var flatBuildings: Boolean? = null

    // route
    private val routeExec: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var router: Router? = null
    private var routeOn = false
    private var flowBelow: String? = null

    /** The traffic is drawn as lines of our own, from TomTom's data (not as TomTom's pictures). */
    private var flowOwnLines = false

    /** TomTom's data could not be read as roads in this run of the app: its pictures are shown instead. */
    private var flowPicturesOnly = false
    private var flowSeen = false

    /** What is known of the jams on each route that is on the map; a route is told by being the same object. */
    private val jamBooks = java.util.IdentityHashMap<Router.Route, RouteJams>()
    private val jamShown = java.util.IdentityHashMap<Router.Route, List<RouteJams.Piece>>()

    /** The same jams as short pieces of line, each in its own shade: what is painted on the route. */
    private val jamTints = java.util.IdentityHashMap<Router.Route, List<RouteJams.Tint>>()

    /** TomTom's traffic along the routes, asked for by the app itself whatever the map shows. */
    private val routeTraffic = RouteTraffic { z, x, y -> TrafficFlow.routeTile(tomtomApi, z, x, y) }
    private val jamExec: ExecutorService = Executors.newSingleThreadExecutor()
    private var jamDueAt = 0L
    private var jamRanAt = 0L
    private var jamDrawnAt = 0L
    private var jamRoutes: Any? = null

    /** Test aid: traffic lines made up along the route, in place of TomTom's. */
    private var jamDemo: List<RouteJams.Flow>? = null
    private var rowsWaitForFix = false

    /** The list under the search box is the trip history: a tap on a row builds the route to it. */
    private var listIsHistory = false

    /** The history does not open by itself for a moment after its list was closed or the box cleared. */
    private var historyQuietUntil = 0L

    /** The place the destination of the route was taken from: what a trip to it is remembered as. */
    private var routeToPlace: Place? = null

    /** How many places visited often are marked on the map now. */
    private var oftenShown = 0

    // ---- public transport: the stops of the data pack, the buses on the road from the city's live feeds
    private lateinit var placeTransit: TextView
    private val transitExec: ExecutorService = Executors.newSingleThreadExecutor()
    private var tstopsKey = ""
    private var tstopsShown = -1

    /** The stop whose card is open, what the live feed last said of it and when. */
    private var stopShown: SearchDb.TStop? = null
    private var stopLive: List<TransitLive.Arrival> = emptyList()
    private var stopLiveAt = 0L
    private var stopLiveAsking = false

    /** The buses and trains on the road as last heard of, when that was, and those drawn on the map now. */
    private var buses: List<TransitLive.Vehicle> = emptyList()
    private var busesAt = 0L
    private var busesDrawn: List<TransitLive.Vehicle> = emptyList()
    private var busesAsking = false

    /** The routes by the name the live data gives them; filled on a worker thread before it is used here. */
    @Volatile private var busRoutes: Map<String, SearchDb.TRoute> = emptyMap()

    /** Test aid: the live feeds of the tests were made for this moment (seconds since 1970); their times are moved to now. */
    private var transitFeedTime = 0L

    /** The trees are made for a close look (fewer, rounder) or for a look from further away. */
    private var treesNear = false

    /** What the trees source holds now, as a number: the same trees are not handed to the map again. */
    private var treesMark = 0L

    /** Test aid: the trips that follow are counted as made this many days later. */
    private var historyDayShift = 0L

    /** The building in the card has no name: its title is only what kind of building it is. */
    private var buildingPlain = false
    private var driveGen = 0
    private var routeFrom: Endpoint? = null
    private var routeTo: Endpoint? = null
    private var routeMode = "auto"
    private var route: Router.Route? = null
    private var routeGen = 0
    private var routeWaitsForFix = false
    private var askedLocationForRoute = false
    /** Where the route passes traffic lights (lon, lat, metres along per junction); null when the data pack has none. */
    private var routeLights: List<DoubleArray>? = null
    /** Every route on offer (the engine's best first) and the one in use. */
    private var options: List<Option> = emptyList()
    private var chosen = 0
    private var routeStraight = ""
    private var labelGen = 0
    private val labelImages = ArrayList<String>()

    // a trip: the chosen route is being driven
    private var trip: Trip? = null
    private var tripPending = false
    private var tripFollow = true
    private var lastRerouteAt = 0L
    private var replaying = false
    private var replayAlong = 0.0
    private var replaySpeed = 15f

    // everything a search by name has found, house numbers, enforcement cameras
    private var foundPlaces: List<Place> = emptyList()
    private var hnumGen = 0
    private var hnumShown = false
    private var enforcement: List<Enforcement.Camera> = emptyList()

    // driving without a route: the limit of the road is looked up from the last few positions
    private val trail = ArrayList<DoubleArray>()
    private var limitAskedAt = 0L
    private var movedAt = 0L

    // the theme of the map and the panels
    private var styleDark = false
    private var lastLux = -1f
    private var lightDark = false
    private var lightPending = false
    private val themeTick = object : Runnable {
        override fun run() {
            applyTheme()
            ui.postDelayed(this, 30_000L)
        }
    }
    private val lightCheck = Runnable {
        lightPending = false
        val want = darkByLight(lastLux)
        if (want != lightDark) {
            lightDark = want
            Log.i(TAG, "light around: " + lastLux + " lx")
            applyTheme()
        }
    }
    private val lightListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

        override fun onSensorChanged(event: SensorEvent) {
            val first = lastLux < 0f
            lastLux = event.values[0]
            if (first) {
                lightDark = lastLux < DARK_BELOW_LX
                applyTheme()
            } else if (darkByLight(lastLux) != lightDark && !lightPending) {
                // a tunnel or a street lamp passes in a moment: the light has to stay changed
                lightPending = true
                ui.postDelayed(lightCheck, 4000L)
            }
        }
    }
    // live road information: current incidents and traffic cameras (needs the network)
    private val imgExec: ExecutorService = Executors.newSingleThreadExecutor()
    private var trafficOn = true
    private var incidents: List<Traffic.Incident> = emptyList()
    private var cityCameras: List<Traffic.Camera> = emptyList()
    /** City and highway cameras together, as drawn on the map. */
    private var cameras: List<Traffic.Camera> = emptyList()
    /** Cards of the incident markers on the map, in the order of their "i" property. */
    private var liveMarks: List<Place> = emptyList()
    // 511 Alberta, only with the user's own key
    private var key511 = ""
    private var base511 = Alberta511.OFFICIAL
    private var events511: List<Alberta511.Event> = emptyList()
    private var conditions511: List<Alberta511.Condition> = emptyList()
    private var cameras511: List<Traffic.Camera> = emptyList()

    /** The cards of the road works drawn now: such a card can hide all road works. */
    private var roadWorkCards: Set<Place> = emptySet()
    private lateinit var placeWorks: TextView

    // traffic flow (TomTom), only with the user's own key
    private var tomtomKey = ""
    private var tomtomApi = TrafficFlow.CLASSIC
    private var flowUrl = ""
    private var flowOn = true
    private lateinit var btnFlow: ImageView
    private var incidentsFetchedAt = 0L
    private var started = false
    private val trafficRunnable = Runnable { refreshTraffic(announce = false) }

    // entrances of the selected place's building
    private var entrances: List<Entrance> = emptyList()
    private var mainEntrance: Entrance? = null
    private var animating = false
    private var animStart = 0L
    private var frameNo = 0
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!animating) return
            if (++frameNo % 2 == 0) tickEntrance(SystemClock.uptimeMillis())
            if (animating) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val searchRunnable = Runnable { runSearch(pickFirst = false) }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            if (granted.values.any { it }) startLocating() else toast(R.string.location_denied)
        }

    // ------------------------------------------------------------ lifecycle

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyCompact()
    }

    private var compact: Boolean? = null

    /**
     * In a short window - half of a split screen, or the phone on its side - the panels of a
     * trip are made small and slim, so that most of the window is left to the map.
     */
    private fun applyCompact() {
        val small = resources.configuration.screenHeightDp in 1..599
        if (compact == small) return
        compact = small
        fun margins(v: View, l: Int, t: Int, r: Int, b: Int) {
            val lp = v.layoutParams as ViewGroup.MarginLayoutParams
            lp.setMargins(dp(l), dp(t), dp(r), dp(b))
            v.layoutParams = lp
        }
        fun size(v: View, w: Int, h: Int) {
            val lp = v.layoutParams
            if (w > 0) lp.width = dp(w)
            lp.height = dp(h)
            v.layoutParams = lp
        }
        // the banner with the next turn
        if (small) margins(tripTop, 8, 6, 8, 0) else margins(tripTop, 12, 12, 12, 0)
        (tripTop as ViewGroup).getChildAt(0)?.let {
            if (small) it.setPadding(dp(10), dp(6), dp(10), dp(7)) else it.setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        if (small) size(tripArrow, 40, 40) else size(tripArrow, 56, 56)
        tripDistance.textSize = if (small) 20f else 27f
        tripInstruction.textSize = if (small) 14f else 16.5f
        tripInstruction.maxLines = if (small) 2 else 3
        size(tripLanes, 0, if (small) 28 else 40)
        (tripLanes.layoutParams as ViewGroup.MarginLayoutParams).topMargin = dp(if (small) 3 else 6)
        // the card with the time left, on the bottom edge
        (tripBottom as ViewGroup).getChildAt(0)?.let {
            if (small) it.setPadding(dp(14), dp(6), dp(8), dp(6)) else it.setPadding(dp(18), dp(10), dp(12), dp(10))
        }
        tripLeft.textSize = if (small) 17f else 21f
        tripEta.textSize = if (small) 12.5f else 14f
        findViewById<MaterialButton>(R.id.tripStop)?.let { b ->
            b.insetTop = if (small) 0 else dp(6)
            b.insetBottom = if (small) 0 else dp(6)
            b.minHeight = dp(if (small) 36 else 48)
            b.minimumHeight = dp(if (small) 36 else 48)
            b.textSize = if (small) 13f else 14f
        }
        // the speed: across and low on the left, clear of the banner
        val badge = speedBadge as LinearLayout
        badge.orientation = if (small) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        badge.gravity = if (small) Gravity.CENTER_VERTICAL else Gravity.CENTER_HORIZONTAL
        badge.minimumWidth = if (small) 0 else dp(66)
        (badge.layoutParams as FrameLayout.LayoutParams).let {
            it.gravity = if (small) Gravity.BOTTOM or Gravity.START else Gravity.CENTER_VERTICAL or Gravity.START
            it.bottomMargin = dp(if (small) 62 else 0)
            badge.layoutParams = it
        }
        if (small) size(limitBox, 40, 46) else size(limitBox, 48, 54)
        (limitBox.layoutParams as ViewGroup.MarginLayoutParams).let {
            it.bottomMargin = dp(if (small) 0 else 4)
            it.marginEnd = dp(if (small) 7 else 0)
        }
        limitSign.textSize = if (small) 19f else 23f
        speedNow.textSize = if (small) 22f else 28f
        speedUnit.textSize = if (small) 10f else 11f
        (speedUnit.layoutParams as ViewGroup.MarginLayoutParams).marginStart = dp(if (small) 3 else 0)
        // the buttons on the right: smaller, and down by the trip card, clear of the banner
        findViewById<View>(R.id.sideButtons)?.let { side ->
            (side.layoutParams as FrameLayout.LayoutParams).let {
                it.gravity = if (small) Gravity.END or Gravity.BOTTOM else Gravity.END or Gravity.CENTER_VERTICAL
                it.bottomMargin = dp(if (small) 60 else 0)
                side.layoutParams = it
            }
            // one button fewer in a short window, so the column stays clear of the banner
            findViewById<View>(R.id.btnSat)?.visibility = if (small) View.GONE else View.VISIBLE
            side.scaleX = if (small) 0.75f else 1f
            side.scaleY = side.scaleX
            side.post {
                side.pivotX = side.width.toFloat()
                side.pivotY = if (small) side.height.toFloat() else side.height / 2f
            }
        }
        tripTop.requestLayout()
        tripBottom.requestLayout()
        Log.i(TAG, "window " + resources.configuration.screenWidthDp + "x" + resources.configuration.screenHeightDp + " dp: " + (if (small) "compact" else "full") + " panels")
    }

    // every text of the screen comes in the language chosen in the settings
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        Geo.unitM = getString(R.string.unit_m)
        Geo.unitKm = getString(R.string.unit_km)
        Log.i(TAG, "language: " + Lang.code(this) + " (" + getString(R.string.settings_title) + ")")
        setContentView(R.layout.activity_main)

        mapView = findViewById(R.id.mapView)
        searchInput = findViewById(R.id.searchInput)
        clearBtn = findViewById(R.id.clearBtn)
        resultsCard = findViewById(R.id.resultsCard)
        resultsList = findViewById(R.id.resultsList)
        emptyText = findViewById(R.id.emptyText)
        placeCard = findViewById(R.id.placeCard)
        placeTitle = findViewById(R.id.placeTitle)
        placeSubtitle = findViewById(R.id.placeSubtitle)
        placeAddress = findViewById(R.id.placeAddress)
        placeDrive = findViewById(R.id.placeDrive)
        areaPill = findViewById(R.id.areaPill)
        areaPill.setOnClickListener { askToStopArea() }
        placeHours = findViewById(R.id.placeHours)
        placeEntrance = findViewById(R.id.placeEntrance)
        placeImage = findViewById(R.id.placeImage)
        placeTransit = findViewById(R.id.placeTransit)
        btnTraffic = findViewById(R.id.btnTraffic)
        btnFlow = findViewById(R.id.btnFlow)
        trafficOn = getSharedPreferences("pointb", Context.MODE_PRIVATE).getBoolean("traffic_on", true)
        key511 = getSharedPreferences("pointb", Context.MODE_PRIVATE).getString("key_511", "") ?: ""
        getSharedPreferences("pointb", Context.MODE_PRIVATE).let { prefs ->
            tomtomKey = prefs.getString("key_tomtom", "") ?: ""
            tomtomApi = prefs.getString("tomtom_api", TrafficFlow.CLASSIC) ?: TrafficFlow.CLASSIC
            flowOn = prefs.getBoolean("flow_on", true)
        }
        TrafficFlow.key = tomtomKey
        TrafficFlow.onRefused = { code -> ui.post { if (!isDestroyed) toast(getString(R.string.tomtom_stopped, code)) } }
        chipsScroll = findViewById(R.id.chipsScroll)
        chipsRow = findViewById(R.id.chipsRow)
        routeCard = findViewById(R.id.routeCard)
        routeFromText = findViewById(R.id.routeFromText)
        routeToText = findViewById(R.id.routeToText)
        routeSummary = findViewById(R.id.routeSummary)
        routeDetail = findViewById(R.id.routeDetail)
        routeSteps = findViewById(R.id.routeSteps)
        routeModes = findViewById(R.id.routeModes)
        routeOptionsScroll = findViewById(R.id.routeOptionsScroll)
        routeOptions = findViewById(R.id.routeOptions)
        routeLightsBadge = findViewById(R.id.routeLights)
        routeLightsIcon = findViewById(R.id.routeLightsIcon)
        routeLightsCount = findViewById(R.id.routeLightsCount)
        routeButtons = findViewById(R.id.routeButtons)
        topPanel = findViewById(R.id.topPanel)
        tripTop = findViewById(R.id.tripTop)
        tripBottom = findViewById(R.id.tripBottom)
        tripArrow = findViewById(R.id.tripArrow)
        tripDistance = findViewById(R.id.tripDistance)
        tripInstruction = findViewById(R.id.tripInstruction)
        tripLeft = findViewById(R.id.tripLeft)
        tripEta = findViewById(R.id.tripEta)
        btnCall = findViewById(R.id.btnCall)
        btnSite = findViewById(R.id.btnSite)
        btn3d = findViewById(R.id.btn3d)
        setupOverlay = findViewById(R.id.setupOverlay)
        setupStatus = findViewById(R.id.setupStatus)
        setupProgress = findViewById(R.id.setupProgress)
        setupRetry = findViewById(R.id.setupRetry)
        showAllRow = findViewById(R.id.showAllRow)
        speedBadge = findViewById(R.id.speedBadge)
        limitSign = findViewById(R.id.limitSign)
        speedNow = findViewById(R.id.speedNow)
        limitBox = findViewById(R.id.limitBox)
        speedUnit = findViewById(R.id.speedUnit)
        tripLanes = findViewById(R.id.tripLanes)
        tripPuck = findViewById(R.id.tripPuck)
        tripPuck.setImageBitmap(Icons.navigationPuck(this))
        tripPuck.cameraDistance = 9000f * resources.displayMetrics.density
        // the trip card lies on the bottom edge: rounded at the top only
        (tripBottom as com.google.android.material.card.MaterialCardView).let { card ->
            card.shapeAppearanceModel = card.shapeAppearanceModel.toBuilder()
                .setBottomLeftCornerSize(0f).setBottomRightCornerSize(0f).build()
        }
        applyCompact()
        routeCamsBadge = findViewById(R.id.routeCams)
        routeCamsIcon = findViewById(R.id.routeCamsIcon)
        routeCamsCount = findViewById(R.id.routeCamsCount)
        // the limit as on the road sign here: black on white in a black frame
        val sign = GradientDrawable()
        sign.cornerRadius = dp(6).toFloat()
        sign.setColor(Color.WHITE)
        sign.setStroke(dp(2), Color.parseColor("#1B1B1B"))
        limitBox.background = sign
        settings = Settings(this)
        assistant = Assistant(this, settings)
        drive = Drive(settings, assistant)
        favorites = Favorites(this)
        history = History(this)
        voicePack = VoicePack(this)
        neural = NeuralVoice(this, voicePack)
        assistant.neural = neural
        placeFav = findViewById(R.id.placeFav)
        placeOrgs = findViewById(R.id.placeOrgs)
        listTitle = findViewById(R.id.listTitle)
        listAction = findViewById(R.id.listAction)
        placeFav.setOnClickListener { toggleFavorite() }
        placeHome = findViewById(R.id.placeHome)
        placeHome.setOnClickListener { toggleHome() }
        placePlan = findViewById(R.id.placePlan)
        placePlan.setOnClickListener { openPlan() }
        placeWorks = findViewById(R.id.placeWorks)
        placeWorks.setOnClickListener {
            settings.roadWorks = false
            Log.i(TAG, "road works: hidden from a card")
            hidePlace()
            drawTraffic()
            toast(R.string.works_hidden)
        }
        planFloors = findViewById(R.id.planFloors)
        placePhone = findViewById(R.id.placePhone)
        placeEmail = findViewById(R.id.placeEmail)
        placePhone.setOnClickListener {
            selected?.let { open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + it.phone.replace(" ", ""))), R.string.no_dialer) }
        }
        placeEmail.setOnClickListener {
            selected?.let { open(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + it.email)), R.string.no_mail_app) }
        }
        findViewById<View>(R.id.btnSat).setOnClickListener { toggleSatellite() }
        placeOrgs.setOnClickListener { showOrgs() }
        Palette.dark = wantDark()
        mapView.onCreate(savedInstanceState)
        Icons.load(this)
        pack = DataPack(this, settings.area)
        if (settings.area != DataPack.CALGARY && pack.installed() == null) {
            // the map of the province was taken off the phone, or never came whole
            Log.i(TAG, "map area: " + settings.area + " is not on the phone, back to " + DataPack.CALGARY)
            settings.area = DataPack.CALGARY
            pack = DataPack(this, DataPack.CALGARY)
        }
        tracker = LocationTracker(this) { onLocation(it) }
        // a screen made again for another language does not act on what it was started with once more
        pendingIntent = if (remade) null else intent
        remade = false

        setupSearchUi()
        setupButtons()
        setupBackHandling()
        paintPanels()

        val installed = pack.installed()
        if (installed != null) {
            info = installed
            startMap()
            // An update started by a previous instance of this activity may still be running.
            if (PackInstaller.running) PackInstaller.attach(installListener) else resumeAreaDownload()
        } else {
            installPack(null)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (style != null) handleIntent(intent) else pendingIntent = intent
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
        started = true
        if (style != null && trafficOn && SystemClock.elapsedRealtime() - incidentsFetchedAt > 60_000L) {
            refreshTraffic(announce = false)
        }
        // the place of the phone is wanted from the start: the lists count their distances from it
        if (tracker.hasPermission()) tracker.start()
        if (route != null || options.isNotEmpty()) scheduleJams(900L)
        scheduleBuses(1500L)
        if (stopShown != null) showDepartures()
        watchTheme()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
        // back from the settings where installing apps was allowed: go on with the update
        if (appUpdateAllowAsked && appUpdate.allowed()) {
            appUpdateAllowAsked = false
            startAppUpdate()
        }
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        started = false
        // nobody looks at the route now: TomTom is not asked for its traffic until the app is back
        ui.removeCallbacks(jamRun)
        jamDueAt = 0L
        ui.removeCallbacks(busRun)
        ui.removeCallbacks(departuresRun)
        ui.removeCallbacks(trafficRunnable)
        ui.removeCallbacks(themeTick)
        ui.removeCallbacks(lightCheck)
        lightPending = false
        (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(lightListener)
        stopEntranceAnimation()
        tracker.stop()
        mapView.onStop()
        super.onStop()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        PackInstaller.detach(installListener)
        ui.removeCallbacksAndMessages(null)
        assistant.shutdown()
        neural.release()
        mapView.onDestroy()
        dbExec.shutdown()
        net.shutdown()
        imgExec.shutdown()
        // the engine is closed on its own thread, after any calculation still running
        routeExec.execute { router?.close() }
        routeExec.shutdown()
        try {
            db?.close()
        } catch (e: Exception) {
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------ data pack

    private val installListener = object : PackInstaller.Listener {
        override fun onProgress(done: Long, total: Long, unpacking: Boolean) {
            if (info != null && PackInstaller.area != settings.area) showAreaProgress(done, total, unpacking) else showProgress(done, total, unpacking)
        }

        override fun onFinished(error: String?) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (info != null && PackInstaller.area != settings.area) {
                // the map of another area came down behind the one shown
                areaFinished(PackInstaller.area, error)
                return
            }
            when {
                error != null -> showInstallError(error)
                // An update on top of a running map: start clean with the new files.
                map != null -> recreate()
                else -> {
                    info = pack.installed()
                    if (info != null) startMap() else showInstallError(getString(R.string.err_pack_damaged))
                }
            }
        }
    }

    /**
     * First install (known == null: the manifest is fetched) or an update to a known newer
     * manifest. The work itself runs in [PackInstaller], which outlives this activity.
     */
    private fun installPack(known: JSONObject?, area: String = settings.area) {
        setupOverlay.visibility = View.VISIBLE
        setupRetry.visibility = View.GONE
        setupProgress.isIndeterminate = true
        setupStatus.setText(R.string.setup_checking)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        PackInstaller.attach(installListener)
        PackInstaller.start(this, known, area)
    }

    // ------------------------------------------------ the area of the map

    /**
     * The area chosen in the settings. A pack that is on the phone is shown at once; the map of
     * the province is big, so it is downloaded only after its size was shown and agreed to.
     */
    private fun chooseArea(area: String, ask: Boolean = true) {
        if (area == settings.area) return
        if (PackInstaller.running) {
            toast(R.string.area_busy)
            return
        }
        val other = DataPack(this, area)
        if (other.installed() != null) {
            settings.area = area
            Log.i(TAG, "map area: $area, already on the phone")
            recreate()
            return
        }
        net.execute {
            val manifest = try {
                other.remoteManifest()
            } catch (e: Exception) {
                Log.i(TAG, "map area: no manifest of $area: $e")
                null
            }
            ui.post {
                if (isFinishing || isDestroyed) return@post
                if (manifest == null) {
                    toast(R.string.area_no_network)
                    return@post
                }
                val megabytes = (DataPack.downloadBytes(manifest) / 1_000_000L).toInt()
                Log.i(TAG, "map area: $area is $megabytes MB to download, version " + manifest.optString("version"))
                // the files come packed and are unpacked on the phone: room for about twice the download
                val needed = DataPack.downloadBytes(manifest) * 2
                if (filesDir.usableSpace < needed) {
                    Log.i(TAG, "map area: not enough room, " + filesDir.usableSpace / 1_000_000L + " MB free")
                    toast(getString(R.string.area_no_space, String.format(Locale.ROOT, "%.1f", needed / 1e9)))
                    return@post
                }
                if (!ask) {
                    areaOpensItself = true
                    downloadArea(manifest, area)
                    return@post
                }
                AlertDialog.Builder(dialogContext())
                    .setTitle(if (area == DataPack.ALBERTA) R.string.area_download_title else R.string.area_calgary)
                    .setMessage(getString(if (area == DataPack.ALBERTA) R.string.area_download_text else R.string.area_download_text_small, megabytes))
                    .setPositiveButton(R.string.area_download) { _, _ -> downloadArea(manifest, area) }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
        }
    }

    /**
     * The pack of another area comes down behind the map: the map stays in use, a small label
     * under the search box says how far the download is. It goes on by itself at the next start
     * of the app if it did not finish ([Settings.areaWanted]).
     */
    private fun downloadArea(manifest: JSONObject?, area: String) {
        if (PackInstaller.running) return
        settings.areaWanted = area
        Log.i(TAG, "map area: downloading $area behind the map")
        showAreaProgress(0L, 0L, false)
        PackInstaller.attach(installListener)
        PackInstaller.start(this, manifest, area)
    }

    private fun showAreaProgress(done: Long, total: Long, unpacking: Boolean) {
        val bg = GradientDrawable()
        bg.cornerRadius = dp(14).toFloat()
        bg.setColor(if (Palette.dark) Color.parseColor("#23272E") else Color.WHITE)
        bg.setStroke(dp(1), Color.parseColor(if (Palette.dark) "#3A414C" else "#D5D9DF"))
        areaPill.background = bg
        areaPill.setTextColor(if (Palette.dark) Color.WHITE else Color.parseColor("#1B1B1B"))
        areaPill.text = when {
            unpacking -> getString(R.string.area_unpacking)
            total <= 0L -> getString(R.string.area_starting)
            else -> getString(R.string.area_progress, mb(done), mb(total))
        }
        areaPill.visibility = View.VISIBLE
    }

    private fun askToStopArea() {
        if (!PackInstaller.running) {
            areaPill.visibility = View.GONE
            return
        }
        AlertDialog.Builder(dialogContext())
            .setMessage(R.string.area_stop_question)
            .setPositiveButton(R.string.area_stop) { _, _ ->
                // stopped by hand: not taken up again by itself
                settings.areaWanted = ""
                PackInstaller.stop()
            }
            .setNegativeButton(R.string.area_go_on, null)
            .show()
    }

    /** The download behind the map has ended: the new map is offered, or the reason it failed is said. */
    private fun areaFinished(area: String, error: String?) {
        areaPill.visibility = View.GONE
        if (error != null) {
            Log.i(TAG, "map area: $area did not come: $error")
            if (!PackInstaller.stopping) toast(getString(R.string.setup_failed) + ": " + error)
            return
        }
        settings.areaWanted = ""
        Log.i(TAG, "map area: $area is on the phone")
        if (areaOpensItself) {
            areaOpensItself = false
            openArea(area)
            return
        }
        Snackbar.make(findViewById<View>(R.id.root), R.string.area_ready, Snackbar.LENGTH_INDEFINITE)
            .setAction(R.string.area_open) { openArea(area) }
            .show()
    }

    private fun openArea(area: String) {
        if (DataPack(this, area).installed() == null) return
        settings.area = area
        Log.i(TAG, "map area: $area, shown from now on")
        recreate()
    }

    /** At the start of the app: a download of another area that was asked for and did not finish goes on. */
    private fun resumeAreaDownload() {
        val wanted = settings.areaWanted
        if (wanted.isEmpty() || wanted == settings.area) {
            if (wanted.isNotEmpty()) settings.areaWanted = ""
            return
        }
        if (PackInstaller.running) return
        if (DataPack(this, wanted).installed() != null) {
            areaFinished(wanted, null)
            return
        }
        // over Wi-Fi it simply goes on; over a network that is paid by the megabyte it asks first
        val metered = try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
        } catch (e: Exception) {
            false
        }
        if (!metered) {
            downloadArea(null, wanted)
            return
        }
        Log.i(TAG, "map area: the download of $wanted waits for a word, the network is metered")
        Snackbar.make(findViewById<View>(R.id.root), R.string.area_resume_question, 15_000)
            .setAction(R.string.area_go_on) { downloadArea(null, wanted) }
            .show()
    }

    /** Takes the map of the province off the phone; the app goes on with Calgary's. */
    private fun deleteAlberta() {
        if (settings.area == DataPack.ALBERTA) return
        if (PackInstaller.running) {
            toast(R.string.area_busy)
            return
        }
        settings.areaWanted = ""
        val big = DataPack(this, DataPack.ALBERTA)
        val megabytes = big.sizeOnDisk() / 1_000_000L
        big.delete()
        Log.i(TAG, "map area: alberta taken off the phone, $megabytes MB freed")
        toast(R.string.area_deleted)
    }

    /** The day a pack was built, as the settings show it: "24.12.2026" from the version "2026-12-24.21". */
    private fun dataDate(version: String): String {
        val d = version.substringBefore('.').split("-")
        return if (d.size == 3) d[2] + "." + d[1] + "." + d[0] else version
    }

    private fun showProgress(done: Long, total: Long, unpacking: Boolean) {
        if (unpacking) {
            setupStatus.setText(R.string.setup_unpacking)
        } else {
            setupStatus.text = getString(R.string.setup_downloading, mb(done), mb(total))
        }
        if (total > 0) {
            if (setupProgress.isIndeterminate) {
                // Switching a visible indicator to determinate requires hiding it first.
                setupProgress.visibility = View.INVISIBLE
                setupProgress.isIndeterminate = false
                setupProgress.visibility = View.VISIBLE
            }
            setupProgress.setProgressCompat((done * 1000 / total).toInt(), true)
        }
    }

    private fun showInstallError(reason: String) {
        if (map != null) {
            // The map is usable with the old data: just get out of the way.
            setupOverlay.visibility = View.GONE
            toast(getString(R.string.setup_failed) + ": " + reason)
            return
        }
        setupStatus.text = getString(R.string.setup_failed) + "\n" + reason
        setupRetry.visibility = View.VISIBLE
    }

    private fun mb(bytes: Long): String = String.format(Locale.ROOT, "%.0f", bytes / 1_000_000.0)

    private fun checkForUpdate(force: Boolean = false) {
        val current = info ?: return
        val prefs = getSharedPreferences("pointb", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        // A pack from before routing or traffic lights existed is worth replacing right away.
        val urgent = force || current.routing == null || (db?.hasSignals == false || db?.hasCameras == false)
        if (!urgent && now - prefs.getLong("update_checked", 0L) < 20 * 3600_000L) return
        net.execute {
            try {
                val remote = pack.remoteManifest()
                prefs.edit().putLong("update_checked", now).apply()
                if (remote.getString("version") != current.version) {
                    val megabytes = (DataPack.downloadBytes(remote) / 1_000_000L).toInt()
                    Log.i(TAG, "data update: " + remote.getString("version") + " is out, $megabytes MB (here " + current.version + ")")
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        // without the road graph routes do not work: keep the offer on screen;
                        // asked for by hand, it stays until it is answered
                        val duration = if (urgent) Snackbar.LENGTH_INDEFINITE else 12_000
                        Snackbar.make(findViewById<View>(R.id.root), getString(R.string.update_available_mb, megabytes), duration)
                            .setAction(R.string.update_action) { installPack(remote) }
                            .show()
                    }
                } else if (force) {
                    Log.i(TAG, "data update: nothing newer than " + current.version)
                    ui.post { if (!isFinishing && !isDestroyed) toast(R.string.area_latest) }
                }
            } catch (e: Exception) {
                Log.i(TAG, "update check skipped: $e")
                if (force) ui.post { if (!isFinishing && !isDestroyed) toast(R.string.area_no_network) }
            }
        }
    }

    // ------------------------------------------------------------------ map

    private fun startMap() {
        val pk = info ?: return
        setupOverlay.visibility = View.GONE
        try {
            db = SearchDb(pk.searchDb)
        } catch (e: Exception) {
            Log.e(TAG, "search db failed to open", e)
        }
        enforcement = try {
            db?.cameras() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
        drive.cameras = enforcement
        Log.i(TAG, "enforcement cameras in the data pack: " + enforcement.size)
        Log.i(TAG, "buildings described in the data pack: " + (db?.hasBldg == true))
        setupChips()
        mapView.getMapAsync(object : OnMapReadyCallback {
            override fun onMapReady(maplibreMap: MapLibreMap) {
                onMapReadyImpl(maplibreMap, pk)
            }
        })
    }

    private fun onMapReadyImpl(m: MapLibreMap, pk: DataPack.Info) {
        map = m
        val settings = m.uiSettings
        settings.isLogoEnabled = false
        settings.isAttributionEnabled = false
        settings.isCompassEnabled = true
        settings.compassGravity = Gravity.TOP or Gravity.END
        settings.setCompassMargins(0, dp(140), dp(14), 0)
        // the map of the province can be looked at whole; the city's does not go that far out
        m.setMinZoomPreference(if (pk.bbox[3] - pk.bbox[1] > 4.0) 4.3 else 8.5)
        m.setMaxZoomPreference(20.5)
        try {
            m.setLatLngBoundsForCameraTarget(
                LatLngBounds.Builder()
                    .include(LatLng(pk.bbox[1], pk.bbox[0]))
                    .include(LatLng(pk.bbox[3], pk.bbox[2]))
                    .build(),
            )
        } catch (e: Exception) {
            Log.w(TAG, "bounds: $e")
        }
        m.cameraPosition = CameraPosition.Builder()
            .target(LatLng(START_LAT, START_LON))
            .zoom(16.0)
            .tilt(TILT_3D)
            .bearing(0.0)
            .build()

        loadStyle(m, pk)
        mapView.addOnDidFailLoadingMapListener(object : MapView.OnDidFailLoadingMapListener {
            override fun onDidFailLoadingMap(errorMessage: String) {
                Log.e(TAG, "map failed to load: $errorMessage")
            }
        })
        m.addOnCameraIdleListener(object : MapLibreMap.OnCameraIdleListener {
            override fun onCameraIdle() {
                if (gliding || (freeFollow && freeRunning)) {
                    // during a trip, or while the map follows the dot, the camera moves every frame: look around once in a while
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastIdleWork < 900L) return
                    lastIdleWork = now
                }
                applyBuildingMode(m.cameraPosition.tilt < FLAT_TILT)
                if (gliding || (freeFollow && freeRunning)) {
                    lookAround()
                } else {
                    // A finger that zooms stops for a moment between two moves, and the map calls
                    // that "standing still". The work that follows a stop (new house numbers,
                    // places, trees) would then run right into the next move and make it stutter:
                    // it waits until the map has stood for a moment, and is dropped if it moves again.
                    ui.removeCallbacks(lookAroundRun)
                    ui.postDelayed(lookAroundRun, LOOK_AROUND_MS)
                }
            }
        })
        m.addOnCameraMoveListener(object : MapLibreMap.OnCameraMoveListener {
            override fun onCameraMove() {
                // Raise the buildings as soon as the camera starts to tilt.
                if (flatBuildings == true && m.cameraPosition.tilt >= FLAT_TILT) applyBuildingMode(false)
                // the car lies on the road as the map does: round on a flat map, never an oval there
                if (puckOn) tripPuck.rotationX = m.cameraPosition.tilt.toFloat()
            }
        })
        m.addOnMapClickListener(object : MapLibreMap.OnMapClickListener {
            override fun onMapClick(point: LatLng): Boolean {
                onMapTap(point)
                return true
            }
        })
        m.addOnCameraMoveStartedListener(object : MapLibreMap.OnCameraMoveStartedListener {
            override fun onCameraMoveStarted(reason: Int) {
                // reason 1: a finger moves the map. During a trip the camera then stops
                // following the car until the "my location" button is pressed.
                if (reason == 1 && trip != null) tripFollow = false
                if (reason == 1) freeFollow = false
                ui.removeCallbacks(lookAroundRun)
            }
        })
        m.addOnMapLongClickListener(object : MapLibreMap.OnMapLongClickListener {
            override fun onMapLongClick(point: LatLng): Boolean {
                onMapLongPress(point)
                return true
            }
        })
    }

    /** [repaint]: the same map in the other theme; nothing but the colours changes. */
    private fun loadStyle(m: MapLibreMap, pk: DataPack.Info, repaint: Boolean = false) {
        style = null
        val dark = Palette.dark
        styleDark = dark
        val json = StyleLoader.load(this, pk.tiles, dark, settings.satellite)
        if (houseTilesOf != pk.tiles) {
            houseTilesOf = pk.tiles
            houseTiles = try {
                HouseTiles(pk.tiles)
            } catch (e: Exception) {
                Log.w(TAG, "houses: no tiles to read: $e")
                null
            }
            woodTiles = try {
                WoodTiles(pk.tiles)
            } catch (e: Exception) {
                Log.w(TAG, "trees: no tiles to read the woods from: $e")
                null
            }
        }
        val houseLayers = try {
            JSONObject(json).optJSONObject("metadata")?.optJSONObject("pointb:houses")
        } catch (e: Exception) {
            null
        }
        showMapKind()
        m.setStyle(Style.Builder().fromJson(json), object : Style.OnStyleLoaded {
            override fun onStyleLoaded(loaded: Style) {
                style = loaded
                addMarkerImages(loaded)
                houseLayers?.let { addHouses(loaded, it) }
                if (planItems.isNotEmpty()) ui.post { drawPlan() }
                flatBuildings = null
                applyBuildingMode(m.cameraPosition.tilt < FLAT_TILT)
                Log.i(TAG, "map ready, data " + pk.version + " (" + pack.area + ")" + (if (dark) ", dark" else ", light"))
                refreshPois()
                hnumShown = false
                refreshHouseNumbers()
                drawEnforcement()
                drawFound()
                drawFavorites()
                tstopsKey = ""
                refreshTransitStops()
                busesDrawn = emptyList()
                drawBuses()
                treesKey = ""
                treesShown = false
                refreshTrees()
                buildingShown = false
                selected?.let { showPlace(it, moveCamera = false) }
                if (routeOn) drawRoute()
                drawTraffic()
                flowUrl = ""
                flowOwnLines = false
                applyFlow()
                drawJams()
                if (trafficOn && !repaint) refreshTraffic(announce = false)
                tracker.last?.let { if (trip == null || !replaying) onLocation(it) }
                if (!repaint) {
                    showAttribution()
                    pendingIntent?.let { handleIntent(it) }
                    pendingIntent = null
                    checkForUpdate()
                    if (reopenSettings) {
                        reopenSettings = false
                        showSettings()
                    }
                    // after the map's own offer has had its time on the screen
                    ui.postDelayed({ checkForAppUpdate() }, 15_000)
                    ui.postDelayed({ logSymbolStats() }, 9000)
                    ui.postDelayed({ offerVoice() }, 20_000)
                }
                if (styleDark != Palette.dark) applyTheme(force = true)
            }
        })
    }

    /** Marker images used by the style: "g-<group>" for every group, "g-pin", and the entrance arrow. */
    private fun addMarkerImages(st: Style) {
        try {
            val known = db?.groups ?: emptyMap()
            for ((id, g) in known) {
                st.addImage("g-$id", Icons.marker(this, id, ResultsAdapter.parseColor(g.color)))
            }
            if (!known.containsKey("other")) st.addImage("g-other", Icons.marker(this, "other", Color.parseColor("#868E96")))
            st.addImage("g-pin", Icons.marker(this, "pin", ContextCompat.getColor(this, R.color.brand)))
            st.addImage("entr-arrow", Icons.entranceArrow(this))
            st.addImage("t-sig", Icons.trafficLight(this))
            st.addImage("t-inc", Icons.warning(this))
            st.addImage("t-work", Icons.warning(this, Color.parseColor("#E8590C")))
            st.addImage("t-closed", Icons.closed(this))
            st.addImage("nav-puck", Icons.navigationPuck(this))
            st.addImage("t-cam", Icons.marker(this, "camera", Color.parseColor("#495057"), 22f))
            st.addImage("t-enf-red", Icons.marker(this, "camera", Color.parseColor("#E03131"), 26f))
            st.addImage("t-enf", Icons.marker(this, "camera", Color.parseColor("#9C36B5"), 26f))
            st.addImage("t-fav", Art.star(this))
            st.addImage("t-often", Art.often(this))
            st.addImage("t-busstop", Art.transitStop(this, train = false))
            st.addImage("t-station", Art.transitStop(this, train = true))
            st.addImage("t-bus", Art.transitVehicle(this, train = false, pointer = false))
            st.addImage("t-bus-go", Art.transitVehicle(this, train = false, pointer = true))
            st.addImage("t-train", Art.transitVehicle(this, train = true, pointer = false))
            st.addImage("t-train-go", Art.transitVehicle(this, train = true, pointer = true))
            st.addImage("t-stop", Art.stopSign(this))
            for (i in 0..2) st.addImage("win-$i", Art.windows(this, i))
        } catch (e: Exception) {
            Log.w(TAG, "marker images: $e")
        }
    }

    /** Diagnostics for the smoke test: how many labels the engine has actually placed. */
    private fun logSymbolStats() {
        val m = map ?: return
        if (style == null) return
        try {
            val all = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
            val placed = m.queryRenderedFeatures(
                all, "road-name-minor", "road-name-mid", "road-name-major", "housenumber",
                "place-suburb", "place-neighbourhood", "poi-icon",
            ).size
            val dots = m.queryRenderedFeatures(all, "poi-dot").size
            val icons = m.queryRenderedFeatures(all, "poi-icon").size
            Log.i(TAG, "diag: labels placed=$placed, dots=$dots, icons=$icons, zoom=" + m.cameraPosition.zoom)
        } catch (e: Exception) {
            Log.w(TAG, "diag failed: $e")
        }
    }

    /**
     * Buildings are extruded while the camera is tilted and flat when it looks straight
     * down: extrusions seen from directly above splay out and cover the streets.
     */
    private fun applyBuildingMode(flat: Boolean) {
        val st = style ?: return
        if (flatBuildings == flat) return
        flatBuildings = flat
        for (id in arrayOf("building-3d", "building-3d-lit", "building-roof", "trees-3d", "houses-3d", "roofs-3d", "bsel-3d", "bsel-base")) {
            st.getLayer(id)?.setProperties(PropertyFactory.visibility(if (flat) Property.NONE else Property.VISIBLE))
        }
        // over a photograph there are no drawn buildings: a tapped one is always shown by its outline
        val plan = flat || settings.satellite
        for (id in arrayOf("building-flat", "trees-2d")) {
            st.getLayer(id)?.setProperties(PropertyFactory.visibility(if (flat) Property.VISIBLE else Property.NONE))
        }
        for (id in arrayOf("bsel-fill", "bsel-line")) {
            st.getLayer(id)?.setProperties(PropertyFactory.visibility(if (plan) Property.VISIBLE else Property.NONE))
        }
    }

    /** The source of the houses, and their layers as the style describes them in its metadata. */
    private fun addHouses(st: Style, meta: JSONObject) {
        if (houseTiles == null) return
        try {
            val houses = CustomGeometrySource(
                "houses",
                // tiles of zoom 15 and 16, the latter stretched for closer looks
                CustomGeometrySourceOptions().withMinZoom(15).withMaxZoom(16).withClip(true).withBuffer(32).withTolerance(0.1f),
                houseProvider,
            )
            // By its habit the map would also keep the tiles of zoom 15 ready behind those of 16,
            // "to have something to show sooner": every house made twice. They are made on this
            // phone in a moment, so there is nothing to gain and a lot of work to save.
            houses.prefetchZoomDelta = 0
            st.addSource(houses)
            val before = meta.optString("before")
            val defs = meta.getJSONArray("layers")
            for (i in 0 until defs.length()) {
                val d = defs.getJSONObject(i)
                val paint = d.getJSONObject("paint")
                val layer = FillExtrusionLayer(d.getString("id"), "houses")
                d.optJSONArray("filter")?.let { layer.setFilter(Expression.raw(it.toString())) }
                if (d.has("minzoom")) layer.minZoom = d.getDouble("minzoom").toFloat()
                val props = ArrayList<org.maplibre.android.style.layers.PropertyValue<*>>()
                props.add(PropertyFactory.fillExtrusionColor(Expression.raw(paint.getJSONArray("fill-extrusion-color").toString())))
                props.add(PropertyFactory.fillExtrusionHeight(Expression.raw(paint.getJSONArray("fill-extrusion-height").toString())))
                props.add(PropertyFactory.fillExtrusionBase(Expression.raw(paint.getJSONArray("fill-extrusion-base").toString())))
                when (val o = paint.opt("fill-extrusion-opacity")) {
                    is org.json.JSONArray -> props.add(PropertyFactory.fillExtrusionOpacity(Expression.raw(o.toString())))
                    is Number -> props.add(PropertyFactory.fillExtrusionOpacity(o.toFloat()))
                }
                if (paint.has("fill-extrusion-vertical-gradient")) {
                    props.add(PropertyFactory.fillExtrusionVerticalGradient(paint.getBoolean("fill-extrusion-vertical-gradient")))
                }
                layer.setProperties(*props.toTypedArray())
                if (before.isNotEmpty() && st.getLayer(before) != null) st.addLayerBelow(layer, before) else st.addLayer(layer)
            }
            Log.i(TAG, "houses: source and " + defs.length() + " layers added")
        } catch (e: Exception) {
            Log.w(TAG, "houses: $e")
        }
    }

    // ------------------------------------------------------------ public transport

    /** The part of the ground the screen shows: south, west, north, east; null before the map is laid out. */
    private fun viewBox(): DoubleArray? {
        val m = map ?: return null
        val w = mapView.width.toFloat()
        val h = mapView.height.toFloat()
        if (w <= 0f || h <= 0f) return null
        val c = m.cameraPosition.target ?: return null
        val box = doubleArrayOf(c.latitude, c.longitude, c.latitude, c.longitude)
        // with a tilted camera the top corners can land far away: start below the horizon
        for (corner in arrayOf(PointF(0f, h * 0.2f), PointF(w, h * 0.2f), PointF(0f, h), PointF(w, h))) {
            val ll = m.projection.fromScreenLocation(corner)
            box[0] = min(box[0], ll.latitude)
            box[1] = min(box[1], ll.longitude)
            box[2] = max(box[2], ll.latitude)
            box[3] = max(box[3], ll.longitude)
        }
        return box
    }

    /** The stops of public transport for the part of the map on the screen. */
    private fun refreshTransitStops() {
        val m = map ?: return
        val d = db
        if (style == null) return
        if (d == null || !d.hasTransit || !settings.transitStops || m.cameraPosition.zoom < STOPS_ZOOM) {
            if (tstopsKey.isNotEmpty()) setSource("tstops", EMPTY_FC)
            tstopsKey = ""
            return
        }
        val box = viewBox() ?: return
        val key = String.format(Locale.ROOT, "%.4f,%.4f,%.4f,%.4f", box[0], box[1], box[2], box[3])
        if (key == tstopsKey) return
        tstopsKey = key
        dbExec.execute {
            val list = try {
                d.transitStopsIn(box[0], box[1], box[2], box[3], 400)
            } catch (e: Exception) {
                Log.w(TAG, "transit: $e")
                emptyList()
            }
            val features = JSONArray()
            for (s in list) {
                features.put(feature(s.lon, s.lat, JSONObject().put("ts", s.id).put("k", if (s.train) 0 else 3)
                    .put("r", s.routes.take(4).joinToString(" · "))))
            }
            val json = collection(features)
            ui.post {
                if (tstopsKey != key || isDestroyed) return@post
                setSource("tstops", json)
                if (list.size != tstopsShown) {
                    tstopsShown = list.size
                    Log.i(TAG, "transit: " + list.size + " stops on the map")
                }
            }
        }
    }

    /** The switches of public transport were turned. */
    private fun transitChanged() {
        tstopsKey = "?"
        refreshTransitStops()
        if (settings.transitLive) {
            fetchBuses()
        } else {
            ui.removeCallbacks(busRun)
            buses = emptyList()
            drawBuses()
        }
        if (stopShown != null) showDepartures()
    }

    /** What the settings say under the switches of public transport. */
    private fun transitNote(): String {
        val d = db
        val dates = d?.transitDates
        if (d == null || !d.hasTransit || dates == null) return getString(R.string.transit_no_data)
        val last = dates.second
        return getString(R.string.transit_until, String.format(Locale.ROOT, "%02d.%02d.%04d", last % 100, last / 100 % 100, last / 10000))
    }

    /** The moment the live data is read against, seconds since 1970, and how far the times of the tests' feeds are moved. */
    private fun liveShift(): Long = if (transitFeedTime > 0L) System.currentTimeMillis() / 1000 - transitFeedTime else 0L

    private fun showStop(s: SearchDb.TStop) {
        val kind = getString(if (s.train) R.string.transit_station else R.string.transit_stop, s.code)
        val routes = if (s.routes.isEmpty()) "" else getString(R.string.transit_routes, s.routes.joinToString(", "))
        val p = Place(TSTOP_ID, false, Transit.niceName(s.name), "transit", kind, routes, "", "", "", s.lat, s.lon, 0)
        showPlace(p, moveCamera = false)
        stopShown = s
        stopLive = emptyList()
        stopLiveAt = 0L
        placeTransit.text = ""
        Log.i(TAG, "transit: stop " + s.code + " '" + s.name + "', routes " + s.routes.joinToString(","))
        showDepartures()
    }

    private val departuresRun = Runnable { showDepartures() }

    /** One line of the list of departures. */
    private class Due(val route: String, val head: String, val minutes: Int, val clock: Int, val live: Boolean)

    /**
     * The next departures from the stop whose card is open: by the timetable of the data pack,
     * and, with the live data switched on, by what the buses on the road report - for the
     * routes that report, the live times take the place of the timetable's.
     */
    private fun showDepartures() {
        ui.removeCallbacks(departuresRun)
        val s = stopShown ?: return
        val d = db ?: return
        val cal = java.util.Calendar.getInstance(Transit.ZONE)
        val nowSec = cal.timeInMillis / 1000
        val now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val dates = IntArray(3)
        val weekdays = IntArray(3)
        for (i in 0..2) {
            val c = cal.clone() as java.util.Calendar
            c.add(java.util.Calendar.DAY_OF_YEAR, i - 1)
            dates[i] = c.get(java.util.Calendar.YEAR) * 10000 + (c.get(java.util.Calendar.MONTH) + 1) * 100 + c.get(java.util.Calendar.DAY_OF_MONTH)
            weekdays[i] = (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7        // Monday is 0
        }
        val live = if (settings.transitLive && SystemClock.elapsedRealtime() - stopLiveAt < 3 * 60_000L) stopLive else emptyList()
        val shift = liveShift()
        dbExec.execute {
            val rows = ArrayList<Due>()
            var fromLive = 0
            try {
                val liveRoutes = HashSet<String>()
                val seen = HashMap<String, Int>()
                for (a in live.sortedBy { it.time }) {
                    val at = a.time + shift
                    if (at < nowSec - 30 || at - nowSec > DEPARTURES_AHEAD * 60L) continue
                    val trip = d.transitTrip(a.tripId)
                    val route = trip?.first ?: d.transitRoutes[a.routeId]
                    val short = route?.short ?: a.routeId.substringBefore('-')
                    if (short.isEmpty()) continue
                    val head = trip?.second ?: ""
                    liveRoutes.add(short)
                    val n = seen["$short|$head"] ?: 0
                    if (n >= 2) continue
                    seen["$short|$head"] = n + 1
                    val wait = max(0L, (at - nowSec) / 60).toInt()
                    rows.add(Due(short, head, wait, (now + wait) % 1440, true))
                    fromLive++
                }
                for (t in d.departures(s.id, dates, weekdays, now, DEPARTURES_AHEAD, 2)) {
                    if (t.route !in liveRoutes) rows.add(Due(t.route, t.head, t.minutes, t.clock, false))
                }
            } catch (e: Exception) {
                Log.w(TAG, "transit: departures: $e")
            }
            rows.sortBy { it.minutes }
            val out = rows.take(8)
            val liveCount = fromLive
            ui.post {
                if (stopShown !== s || isDestroyed) return@post
                val text = android.text.SpannableStringBuilder()
                for (r in out) {
                    if (text.isNotEmpty()) text.append("\n")
                    val from = text.length
                    text.append(r.route)
                    text.setSpan(android.text.style.StyleSpan(Typeface.BOLD), from, text.length, 0)
                    if (r.head.isNotEmpty()) text.append("  → ").append(Transit.niceName(r.head))
                    text.append("  ·  ")
                    val at = text.length
                    text.append(if (r.minutes == 0) getString(R.string.transit_now) else getString(R.string.transit_in_min, r.minutes))
                    text.setSpan(android.text.style.StyleSpan(Typeface.BOLD), at, text.length, 0)
                    val tail = text.length
                    if (r.live) {
                        text.append("  ").append(getString(R.string.transit_live_mark))
                        text.setSpan(android.text.style.ForegroundColorSpan(Palette.accent), tail, text.length, 0)
                    } else {
                        text.append("  ").append(String.format(Locale.ROOT, "%02d:%02d", r.clock / 60, r.clock % 60))
                        text.setSpan(android.text.style.ForegroundColorSpan(Palette.text2), tail, text.length, 0)
                    }
                }
                if (out.isEmpty()) text.append(getString(R.string.transit_none))
                placeTransit.setTextColor(Palette.text)
                placeTransit.text = text
                placeTransit.visibility = View.VISIBLE
                Log.i(TAG, "transit: departures at " + s.code + ": " + out.size + " lines, " + liveCount + " of them live" +
                    (out.firstOrNull()?.let { ", the first: " + it.route + " in " + it.minutes + " min" } ?: ""))
            }
        }
        if (started) ui.postDelayed(departuresRun, 30_000L)
        // what the buses on the road say of this stop: asked when the card opens and about once a minute after
        if (settings.transitLive && !stopLiveAsking && (stopLiveAt == 0L || SystemClock.elapsedRealtime() - stopLiveAt > 55_000L)) {
            stopLiveAsking = true
            transitExec.execute {
                val got = try {
                    Transit.arrivals(s.sid)
                } catch (e: Exception) {
                    Log.i(TAG, "transit: no live arrivals: $e")
                    null
                }
                ui.post {
                    stopLiveAsking = false
                    if (got == null || stopShown !== s || isDestroyed) return@post
                    stopLive = got
                    stopLiveAt = SystemClock.elapsedRealtime()
                    Log.i(TAG, "transit: " + got.size + " live arrivals at stop " + s.code)
                    showDepartures()
                }
            }
        }
    }

    private val busRun = Runnable { fetchBuses() }

    private fun scheduleBuses(delay: Long) {
        ui.removeCallbacks(busRun)
        if (settings.transitLive && started) ui.postDelayed(busRun, delay)
    }

    /** Asks the city where its buses and trains are; nothing is asked while the map is too far out to show them. */
    private fun fetchBuses() {
        ui.removeCallbacks(busRun)
        if (!settings.transitLive || !started || isDestroyed) return
        if (busesAsking || (map?.cameraPosition?.zoom ?: 0.0) < BUSES_ZOOM) {
            scheduleBuses(BUSES_EVERY_MS)
            return
        }
        busesAsking = true
        val d = db
        transitExec.execute {
            val got = try {
                Transit.vehicles()
            } catch (e: Exception) {
                Log.i(TAG, "transit: no live places of the buses: $e")
                null
            }
            val routes = try {
                d?.transitRoutes
            } catch (e: Exception) {
                null
            }
            ui.post {
                busesAsking = false
                if (isDestroyed) return@post
                if (routes != null) busRoutes = routes
                if (got != null && settings.transitLive) {
                    buses = got
                    busesAt = SystemClock.elapsedRealtime()
                    drawBuses(say = true)
                }
                scheduleBuses(BUSES_EVERY_MS)
            }
        }
    }

    /** The buses and trains on the road, those of them the screen shows. */
    private fun drawBuses(say: Boolean = false) {
        val m = map ?: return
        if (style == null) return
        val box = viewBox()
        val old = SystemClock.elapsedRealtime() - busesAt > 3 * 60_000L
        if (!settings.transitLive || buses.isEmpty() || old || box == null || m.cameraPosition.zoom < BUSES_ZOOM) {
            if (busesDrawn.isNotEmpty()) setSource("tbuses", EMPTY_FC)
            busesDrawn = emptyList()
            return
        }
        val padLat = (box[2] - box[0]) * 0.15
        val padLon = (box[3] - box[1]) * 0.15
        val nowSec = System.currentTimeMillis() / 1000
        val shift = liveShift()
        val shown = ArrayList<TransitLive.Vehicle>()
        val features = JSONArray()
        for (v in buses) {
            if (v.lat < box[0] - padLat || v.lat > box[2] + padLat || v.lon < box[1] - padLon || v.lon > box[3] + padLon) continue
            // a bus not heard of for five minutes is not where it was
            if (v.time > 0L && nowSec - (v.time + shift) > 300L) continue
            val route = busRoutes[v.routeId]
            val number = route?.short ?: v.routeId.substringBefore('-')
            val props = JSONObject().put("tb", shown.size).put("n", number).put("k", if (route?.train == true) 0 else 3)
            if (!v.bearing.isNaN()) props.put("brg", v.bearing.toDouble())
            features.put(feature(v.lon, v.lat, props))
            shown.add(v)
            if (shown.size >= 400) break
        }
        setSource("tbuses", collection(features))
        busesDrawn = shown
        if (say) Log.i(TAG, "transit: " + buses.size + " buses and trains on the road, " + shown.size + " of them on the map")
    }

    private fun showBus(v: TransitLive.Vehicle) {
        val d = db
        dbExec.execute {
            val trip = try {
                d?.transitTrip(v.tripId)
            } catch (e: Exception) {
                null
            }
            val route = trip?.first ?: busRoutes[v.routeId]
            ui.post {
                if (isDestroyed) return@post
                val number = route?.short ?: v.routeId.substringBefore('-')
                val title = getString(if (route?.train == true) R.string.transit_train else R.string.transit_bus, number)
                val head = trip?.second ?: ""
                val to = if (head.isNotEmpty()) getString(R.string.transit_to, Transit.niceName(head)) else Transit.niceName(route?.name ?: "")
                val age = if (v.time > 0L) max(0L, System.currentTimeMillis() / 1000 - (v.time + liveShift())) else -1L
                val seen = when {
                    age < 0L -> ""
                    age < 60L -> getString(R.string.transit_seen_s, age.toInt())
                    else -> getString(R.string.transit_seen_min, (age / 60).toInt())
                }
                showPlace(Place(TBUS_ID, false, title, "transit", to, seen, "", "", "", v.lat, v.lon, 0), moveCamera = false)
                Log.i(TAG, "transit: card of '" + title + "', " + to + ", " + seen)
            }
        }
    }

    private val lookAroundRun = Runnable { lookAround() }

    /** What is done for the new view once the map has stopped: places, house numbers, trees. */
    private fun lookAround() {
        if (isDestroyed || style == null) return
        val t0 = SystemClock.elapsedRealtime()
        refreshPois()
        val t1 = SystemClock.elapsedRealtime()
        refreshHouseNumbers()
        val t2 = SystemClock.elapsedRealtime()
        refreshTrees()
        val t3 = SystemClock.elapsedRealtime()
        if (category != null) refreshCategory(showList = false)
        update3dLabel()
        refreshTransitStops()
        drawBuses()
        val t4 = SystemClock.elapsedRealtime()
        // this runs on the thread that also moves the map under the finger: it has to be quick
        if (t4 - t0 >= 40L) {
            Log.i(TAG, "slow: the look around took " + (t4 - t0) + " ms (places " + (t1 - t0) + ", house numbers " + (t2 - t1) +
                ", trees " + (t3 - t2) + ", the rest " + (t4 - t3) + ")")
        }
    }

    /**
     * Test aid: zooms out and in a few times, as fingers do, and says how smooth it was: the
     * longest waits between two frames of the map, and the longest waits of the thread that
     * handles the fingers.
     */
    private fun zoomTest() {
        val m = map ?: return
        val mapGaps = ArrayList<Long>()
        val uiGaps = ArrayList<Long>()
        var lastMap = 0L
        var lastUi = 0L
        var running = true
        val frames = object : MapView.OnDidFinishRenderingFrameListener {
            override fun onDidFinishRenderingFrame(fully: Boolean, frameEncodingTime: Double, frameRenderingTime: Double) {
                val now = SystemClock.elapsedRealtime()
                if (lastMap != 0L) mapGaps.add(now - lastMap)
                lastMap = now
            }
        }
        val beat = object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                val now = SystemClock.elapsedRealtime()
                if (lastUi != 0L) uiGaps.add(now - lastUi)
                lastUi = now
                if (running) Choreographer.getInstance().postFrameCallback(this)
            }
        }
        mapView.addOnDidFinishRenderingFrameListener(frames)
        Choreographer.getInstance().postFrameCallback(beat)
        val zooms = doubleArrayOf(15.2, 18.6, 15.2, 18.6, 16.4)
        var step = 0
        fun next() {
            if (step >= zooms.size || isDestroyed) {
                running = false
                mapView.removeOnDidFinishRenderingFrameListener(frames)
                fun worst(a: List<Long>) = a.sortedDescending().take(5).joinToString(" ")
                Log.i(TAG, "zoom test: " + mapGaps.size + " frames of the map, the longest waits " + worst(mapGaps) + " ms, " +
                    mapGaps.count { it >= 150L } + " of 150 ms or more; the screen's thread: " + uiGaps.size + " beats, the longest waits " +
                    worst(uiGaps) + " ms, " + uiGaps.count { it >= 100L } + " of 100 ms or more")
                return
            }
            val z = zooms[step++]
            m.animateCamera(CameraUpdateFactory.zoomTo(z), 1300, object : MapLibreMap.CancelableCallback {
                override fun onCancel() {
                    ui.postDelayed({ next() }, 250L)
                }

                override fun onFinish() {
                    ui.postDelayed({ next() }, 250L)
                }
            })
        }
        next()
    }

    private fun setSource(id: String, geojson: String) {
        val st = style ?: return
        (st.getSource(id) as? GeoJsonSource)?.setGeoJson(geojson)
    }

    /** Load the organisations for the visible area and hand them to the "pois" layer. */
    private fun refreshPois() {
        val m = map ?: return
        val d = db ?: return
        if (style == null) return
        val zoom = m.cameraPosition.zoom
        // The groups on the map are the user's own choice now, so they show from further out than
        // when everything was drawn; the most important of them come first when there are many.
        val minRank = when {
            zoom >= 15.0 -> 1
            zoom >= 13.5 -> 3
            zoom >= 12.0 -> 5
            else -> -1
        }
        val gen = ++poiGen
        // organisations are drawn all the time only for the groups chosen in the settings
        val only = settings.poiGroups
        if (minRank < 0 || only.isEmpty()) {
            setSource("pois", EMPTY_FC)
            return
        }
        val w = mapView.width.toFloat()
        val h = mapView.height.toFloat()
        if (w <= 0f || h <= 0f) return
        val center = m.cameraPosition.target ?: return
        var south = center.latitude
        var north = center.latitude
        var west = center.longitude
        var east = center.longitude
        // With a tilted camera the top corners can land far away; start below the horizon.
        val corners = arrayOf(PointF(0f, h * 0.2f), PointF(w, h * 0.2f), PointF(0f, h), PointF(w, h))
        for (c in corners) {
            val ll = m.projection.fromScreenLocation(c)
            south = min(south, ll.latitude)
            north = max(north, ll.latitude)
            west = min(west, ll.longitude)
            east = max(east, ll.longitude)
        }
        // Never query more than a few kilometres around the centre.
        south = max(south, center.latitude - 0.06)
        north = min(north, center.latitude + 0.06)
        west = max(west, center.longitude - 0.09)
        east = min(east, center.longitude + 0.09)
        val padLat = (north - south) * 0.1
        val padLon = (east - west) * 0.1
        val s = south - padLat
        val n = north + padLat
        val wLon = west - padLon
        val eLon = east + padLon
        dbExec.execute {
            try {
                val list = d.inBounds(s, wLon, n, eLon, minRank, 350, only)
                val json = placesToGeoJson(list, d)
                ui.post { if (gen == poiGen) setSource("pois", json) }
            } catch (e: Exception) {
                Log.w(TAG, "poi refresh: $e")
            }
        }
    }

    private fun placesToGeoJson(list: List<Place>, d: SearchDb): String {
        val features = JSONArray()
        val sel = selected
        for (p in list) {
            if (sel != null && !sel.isAddress && sel.id == p.id) continue
            val props = JSONObject()
            props.put("id", p.id)
            props.put("name", mapLabel(shownName(p)))
            props.put("rank", p.rank)
            props.put("grp", if (d.groups.containsKey(p.grp)) p.grp else "other")
            props.put("color", d.groups[p.grp]?.color ?: "#868e96")
            features.put(feature(p.lon, p.lat, props))
        }
        return JSONObject().put("type", "FeatureCollection").put("features", features).toString()
    }

    private fun feature(lon: Double, lat: Double, props: JSONObject): JSONObject {
        val geom = JSONObject().put("type", "Point").put("coordinates", JSONArray().put(lon).put(lat))
        return JSONObject().put("type", "Feature").put("geometry", geom).put("properties", props)
    }

    private fun mapLabel(name: String): String = if (name.length <= 34) name else name.substring(0, 32).trimEnd() + "…"

    private fun onMapTap(point: LatLng) {
        val m = map ?: return
        hideKeyboard()
        if (resultsCard.visibility == View.VISIBLE) {
            hideResults()
            return
        }
        val pt = m.projection.toScreenLocation(point)
        val r = dp(20).toFloat()
        if (planItems.isNotEmpty()) {
            // a shop or a room of the open plan
            val rooms: List<Feature> = try {
                m.queryRenderedFeatures(pt, "indoor-fill")
            } catch (e: Exception) {
                emptyList()
            }
            val item = rooms.mapNotNull { f -> if (f.hasProperty("i")) planItems.getOrNull(f.getNumberProperty("i").toInt()) else null }
                .firstOrNull { it.kind != "corridor" && (it.name.isNotEmpty() || it.ref.isNotEmpty()) }
            if (item != null) {
                showRoom(item)
                return
            }
        }
        val marks: List<Feature> = try {
            m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "enf-icon", "found-dot", "fav-icon", "tbus-icon", "tstop-icon")
        } catch (e: Exception) {
            emptyList()
        }
        val bld = highlightBuilding(pt)
        lastBuilding = bld
        val star = marks.firstOrNull { it.hasProperty("f") }
        if (star != null) {
            favorites.all().getOrNull(star.getNumberProperty("f").toInt())?.let { showPlace(it, moveCamera = false) }
            return
        }
        val bus = marks.firstOrNull { it.hasProperty("tb") }
        if (bus != null) {
            busesDrawn.getOrNull(bus.getNumberProperty("tb").toInt())?.let { showBus(it) }
            return
        }
        val stop = marks.firstOrNull { it.hasProperty("ts") }
        if (stop != null) {
            val id = stop.getNumberProperty("ts").toInt()
            val d = db ?: return
            dbExec.execute {
                val s = try {
                    d.transitStop(id)
                } catch (e: Exception) {
                    null
                }
                ui.post { if (s != null && !isDestroyed) showStop(s) }
            }
            return
        }
        val often = marks.firstOrNull { it.hasProperty("h") }
        if (often != null) {
            history.all().getOrNull(often.getNumberProperty("h").toInt())?.let { showPlace(it, moveCamera = false) }
            return
        }
        val enf = marks.firstOrNull { it.hasProperty("e") }
        if (enf != null) {
            enforcement.getOrNull(enf.getNumberProperty("e").toInt())?.let { showPlace(enforcementPlace(it), moveCamera = false) }
            return
        }
        val hitFound = marks.filter { it.hasProperty("id") }.minByOrNull { f ->
            val g = f.geometry() as? Point
            if (g == null) Double.MAX_VALUE else Geo.distanceM(point.latitude, point.longitude, g.latitude(), g.longitude())
        }
        if (hitFound != null) {
            val d = db ?: return
            val id = hitFound.getNumberProperty("id").toLong()
            dbExec.execute {
                val p = try {
                    d.poi(id)
                } catch (e: Exception) {
                    null
                }
                ui.post { if (p != null) showPlace(p, moveCamera = false) }
            }
            return
        }
        val live: List<Feature> = try {
            m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "inc-icon", "cam-icon")
        } catch (e: Exception) {
            emptyList()
        }
        // an incident wins over a camera standing at the same junction
        if (routeOn && trip == null && options.size > 1) {
            // another of the offered routes: its label or its line
            val picked: List<Feature> = try {
                m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "route-label", "route-alt-line")
            } catch (e: Exception) {
                emptyList()
            }
            val f = picked.firstOrNull { it.getStringProperty("kind") == "label" } ?: picked.firstOrNull()
            if (f != null && f.hasProperty("i")) {
                val i = f.getNumberProperty("i").toInt()
                if (i != chosen) {
                    choose(i)
                    return
                }
            }
        }
        val hit = live.firstOrNull { it.getStringProperty("kind") == "inc" } ?: live.firstOrNull()
        if (hit != null && hit.hasProperty("i")) {
            val i = hit.getNumberProperty("i").toInt()
            if (hit.getStringProperty("kind") == "inc") {
                liveMarks.getOrNull(i)?.let { showPlace(it, moveCamera = false) }
            } else {
                cameras.getOrNull(i)?.let { showPlace(cameraPlace(it), moveCamera = false) }
            }
            return
        }
        val feats: List<Feature> = try {
            m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "poi-dot", "poi-icon")
        } catch (e: Exception) {
            emptyList()
        }
        var bestId = -1L
        var bestDist = Double.MAX_VALUE
        for (f in feats) {
            if (!f.hasProperty("id")) continue
            val g = f.geometry() as? Point ?: continue
            val dist = Geo.distanceM(point.latitude, point.longitude, g.latitude(), g.longitude())
            if (dist < bestDist) {
                bestDist = dist
                bestId = f.getNumberProperty("id").toLong()
            }
        }
        if (bestId < 0) {
            // nothing but a road: its winter condition, when 511 Alberta reports one
            val roads: List<Feature> = try {
                m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "cond-line")
            } catch (e: Exception) {
                emptyList()
            }
            val condition = roads.firstOrNull { it.hasProperty("i") }
                ?.let { conditions511.getOrNull(it.getNumberProperty("i").toInt()) }
            if (condition != null) {
                showPlace(conditionPlace(condition, point), moveCamera = false)
                return
            }
            if (bld != null) {
                // a building: what can be done with it
                showBuilding(bld)
                return
            }
            hidePlace()
            return
        }
        val d = db ?: return
        val id = bestId
        dbExec.execute {
            val p = try {
                d.poi(id)
            } catch (e: Exception) {
                null
            }
            ui.post { if (p != null) showPlace(p, moveCamera = false) }
        }
    }

    /** A long press picks any point: it gets the same card as a place, with "route to / from here". */
    private fun onMapLongPress(point: LatLng) {
        hideKeyboard()
        hideResults()
        val d = db
        val lat = point.latitude
        val lon = point.longitude
        val coords = String.format(Locale.ROOT, "%.5f, %.5f", lat, lon)
        val fallback = Place(-2, true, getString(R.string.point_on_map), "pin", "", coords, "", "", "", lat, lon, 0)
        dbExec.execute {
            val near = try {
                d?.nearestAddress(lat, lon, 40.0)
            } catch (e: Exception) {
                null
            }
            val p = if (near != null) fallback.copy(name = near.name, addr = near.addr) else fallback
            ui.post { if (!isDestroyed) showPlace(p, moveCamera = false) }
        }
    }

    // --------------------------------------------------------------- search

    private fun setupSearchUi() {
        adapter = ResultsAdapter { place -> rowTapped(place) }
        resultsList.layoutManager = LinearLayoutManager(this)
        resultsList.adapter = adapter

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                clearBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                if (suppressSearch) return
                ui.removeCallbacks(searchRunnable)
                ui.postDelayed(searchRunnable, 180)
            }
        })
        searchInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                ui.removeCallbacks(searchRunnable)
                runSearch(pickFirst = true)
                true
            } else {
                false
            }
        }
        searchInput.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && searchInput.text.isNotEmpty() && adapter.itemCount > 0) resultsCard.visibility = View.VISIBLE
        }
        // a tap on the empty search box: where the user drove before, to go there again in one tap
        searchInput.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_UP && searchInput.text.isEmpty()) {
                ui.post { if (searchInput.text.isEmpty() && resultsCard.visibility != View.VISIBLE) showHistory() }
            }
            false
        }
        clearBtn.setOnClickListener {
            emptySearchBox()
            hideResults()
            hidePlace()
            clearFound()
        }
        showAllRow.setOnClickListener { showAllFound() }
        listAction.setText(R.string.history_clear)
        listAction.setOnClickListener { askToClearHistory() }
    }

    private fun runSearch(pickFirst: Boolean) {
        if (category != null) {
            // a typed search takes over from a category
            category = null
            foundPlaces = emptyList()
            drawFound()
        }
        val d = db ?: return
        val q = searchInput.text.toString().trim()
        val gen = ++searchGen
        if (q.length < 2) {
            // the box was emptied by hand while typing: the history comes back
            if (q.isEmpty() && searchInput.hasFocus() && SystemClock.uptimeMillis() > historyQuietUntil && showHistory()) return
            adapter.submit(emptyList())
            hideResults()
            return
        }
        val center = map?.cameraPosition?.target
        val me = tracker.last
        // Rank by distance from the user when we know where they are, otherwise from the map centre.
        val lat = me?.latitude ?: center?.latitude ?: START_LAT
        val lon = me?.longitude ?: center?.longitude ?: START_LON
        rowsWaitForFix = me == null
        dbExec.execute {
            val rows: List<ResultsAdapter.Row> = try {
                d.search(q, lat, lon).map { toRow(it, d, lat, lon, me != null) }
            } catch (e: Exception) {
                Log.w(TAG, "search: $e")
                emptyList()
            }
            val everywhere = if (rows.isEmpty()) 0 else d.countByName(q)
            Log.i(TAG, "search: " + rows.size + " found" + (rows.firstOrNull()?.let { ", the first: " + it.title + " | " + it.subtitle } ?: ""))
            ui.post { showRows(gen, rows, pickFirst, everywhere) }
        }
    }

    /** The name of a group of places in the app's language (the data pack has it in Russian). */
    private fun groupLabel(id: String): String {
        val res = groupNames.getOrPut(id) { resources.getIdentifier("grp_$id", "string", packageName) }
        return if (res != 0) getString(res) else db?.groups?.get(id)?.label ?: ""
    }

    private val groupNames = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** A place with no name of its own is called by its kind in the data pack: say that in the app's language. */
    private fun shownName(p: Place): String {
        if (p.isAddress || p.id < 0) return p.name
        val g = db?.groups?.get(p.grp) ?: return p.name
        return if (p.name == g.label) groupLabel(p.grp) else p.name
    }

    /** The floor at the end of an address ("· этаж 2" in the data pack) in the app's language. */
    private fun localAddr(addr: String): String {
        if (Lang.code(this) == "ru" || addr.isEmpty()) return addr
        return ADDR_LEVEL.replace(ADDR_FLOOR.replace(addr) { getString(R.string.addr_floor, it.groupValues[1]) }) {
            getString(R.string.addr_level, it.groupValues[1])
        }
    }

    /**
     * [known]: the distance is counted from where the phone is. Without that it is not shown at
     * all: counted from the middle of the map it would read as the way from the user.
     */
    private fun toRow(p: Place, d: SearchDb, fromLat: Double, fromLon: Double, known: Boolean = true, picture: Bitmap? = null): ResultsAdapter.Row {
        val g = d.groups[p.grp]
        val subtitle = if (p.isAddress) {
            p.addr.ifEmpty { getString(R.string.kind_address) }
        } else {
            listOf(groupLabel(p.grp), localAddr(p.addr)).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        val icon = picture ?: if (p.isAddress) {
            Icons.marker(this, "pin", Color.parseColor("#495057"), 30f)
        } else {
            Icons.marker(this, p.grp, ResultsAdapter.parseColor(g?.color), 30f)
        }
        val far = if (known) Geo.formatDistance(Geo.distanceM(fromLat, fromLon, p.lat, p.lon)) else ""
        return ResultsAdapter.Row(p, subtitle, far, icon, title = shownName(p))
    }

    /** [everywhere]: how many places the whole data pack has for this name. */
    /** [tall]: the list takes the screen down to its lower edge (the card of the place steps aside). */
    private fun showRows(gen: Int, rows: List<ResultsAdapter.Row>, pickFirst: Boolean, everywhere: Int = 0, title: String = "",
                         tall: Boolean = false, isHistory: Boolean = false) {
        if (gen != searchGen || isDestroyed) return
        adapter.submit(rows)
        listIsHistory = isHistory
        listTitle.text = title
        listTitle.visibility = if (title.isEmpty()) View.GONE else View.VISIBLE
        // beside the title of the trip history: the way to clear it
        listAction.visibility = if (isHistory) View.VISIBLE else View.GONE
        showAllRow.visibility = if (everywhere > 1) View.VISIBLE else View.GONE
        showAllRow.text = getString(R.string.show_all_on_map, min(everywhere, FOUND_MAX))
        emptyText.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        resultsList.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        val lp = resultsList.layoutParams
        val room = if (tall) {
            max(dp(220), mapView.height - topPanel.top - dp(52 + 8 + 44 + 28))
        } else {
            (resources.displayMetrics.heightPixels * 0.42f).toInt()
        }
        lp.height = min(rows.size * dp(58) + dp(8), room)
        if (tall != tallList) {
            tallList = tall
            updateBottom()
        }
        resultsList.layoutParams = lp
        resultsList.scrollToPosition(0)
        resultsCard.visibility = View.VISIBLE
        chipsScroll.visibility = View.GONE
        if (pickFirst && rows.isNotEmpty()) {
            hideKeyboard()
            hideResults()
            showPlace(rows[0].place, moveCamera = true)
        }
    }

    /** A row of the list under the search box was tapped. */
    private fun rowTapped(place: Place) {
        hideKeyboard()
        val fromHistory = listIsHistory
        hideResults()
        if (fromHistory) {
            // a place of the history is a place to go to: the route to it at once, from where the user is
            Log.i(TAG, "history: route to '" + place.name + "'")
            if (routeOn) clearRoute()
            setRouteEnd(place, isDestination = true)
        } else {
            showPlace(place, moveCamera = true)
        }
    }

    /** The history is cleared only after a "yes": it cannot be brought back. */
    private fun askToClearHistory() {
        hideKeyboard()
        AlertDialog.Builder(dialogContext())
            .setMessage(R.string.history_clear_question)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.history_clear_yes) { _, _ ->
                history.clear()
                Log.i(TAG, "history: cleared")
                drawFavorites()
                hideResults()
                toast(R.string.history_cleared)
            }
            .show()
    }

    /** Empties the search box from the code: the trip history does not open by itself after that. */
    private fun emptySearchBox() {
        historyQuietUntil = SystemClock.uptimeMillis() + 800L
        searchInput.setText("")
    }

    /**
     * The trip history under the empty search box, the latest trip first. Returns false when
     * there is nothing to show.
     */
    private fun showHistory(): Boolean {
        val d = db ?: return false
        val list = history.all()
        if (list.isEmpty() || trip != null) return false
        val gen = ++searchGen
        val me = tracker.last
        val c = map?.cameraPosition?.target
        val fromLat = me?.latitude ?: c?.latitude ?: START_LAT
        val fromLon = me?.longitude ?: c?.longitude ?: START_LON
        val clock = Art.clock(this)
        val rows = list.map { toRow(it, d, fromLat, fromLon, me != null, clock) }
        Log.i(TAG, "history: shown, " + rows.size + " places, the first: " + rows[0].title)
        showRows(gen, rows, pickFirst = false, title = getString(R.string.history_title), isHistory = true)
        return true
    }

    /** A trip has begun: where it goes is remembered for the history under the search box. */
    private fun rememberTrip() {
        val to = routeTo ?: return
        if (to.isMe || !to.remembered) return
        // the place the end was taken from (the route may end at its door, some way from its own point)
        val from = routeToPlace?.takeIf { it.name == to.name || Geo.distanceM(it.lat, it.lon, to.lat, to.lon) < 60.0 }
        val p = (from ?: Place(History.HISTORY_ID, true, to.name, "pin", "", "", "", "", "", to.lat, to.lon, 0))
            .copy(lat = to.lat, lon = to.lon, bld = 0, image = "")
        if (p.id == INCIDENT_ID || p.id == CAMERA_ID) return
        // the day by the clock of the phone: two trips to a place on one day are one visit
        val zone = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis())
        val today = Math.floorDiv(System.currentTimeMillis() + zone, 86_400_000L) + historyDayShift
        history.add(p, today)
        Log.i(TAG, "history: " + history.all().size + " places, the latest: " + p.name + ", visited on " + history.visits(0) + " days")
        drawFavorites()
    }

    // ------------------------------------------------------ category chips

    private class ChipDef(val label: Int, val icon: String, val groups: List<String>)

    private val chipDefs = listOf(
        ChipDef(R.string.chip_food, "food", listOf("food", "fastfood", "cafe")),
        ChipDef(R.string.chip_coffee, "cafe", listOf("cafe")),
        ChipDef(R.string.chip_grocery, "grocery", listOf("grocery")),
        ChipDef(R.string.chip_pharmacy, "pharmacy", listOf("pharmacy")),
        ChipDef(R.string.chip_fuel, "fuel", listOf("fuel")),
        ChipDef(R.string.chip_atm, "atm", listOf("atm", "bank")),
    )

    private fun setupChips() {
        chipsRow.removeAllViews()
        val groups = db?.groups ?: emptyMap()
        val starred = Chip(this)
        starred.text = getString(R.string.fav_title)
        starred.isCheckable = false
        starred.chipBackgroundColor = ColorStateList.valueOf(Palette.card)
        Palette.rim(starred)
        starred.elevation = dp(3).toFloat()
        starred.setTextColor(Palette.text)
        starred.chipIcon = BitmapDrawable(resources, Art.star(this))
        starred.chipIconSize = dp(22).toFloat()
        starred.isChipIconVisible = true
        starred.setOnClickListener { showFavorites() }
        val first = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        first.marginEnd = dp(8)
        chipsRow.addView(starred, first)
        val home = Chip(this)
        home.text = getString(R.string.chip_home)
        home.isCheckable = false
        home.chipBackgroundColor = ColorStateList.valueOf(Palette.card)
        Palette.rim(home)
        home.elevation = dp(3).toFloat()
        home.setTextColor(Palette.text)
        home.chipIcon = BitmapDrawable(resources, Art.home(this))
        home.chipIconSize = dp(22).toFloat()
        home.isChipIconVisible = true
        home.setOnClickListener { goHome() }
        home.setOnLongClickListener {
            askHome()
            true
        }
        val second = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        second.marginEnd = dp(8)
        chipsRow.addView(home, second)
        for (def in chipDefs) {
            val chip = Chip(this)
            chip.text = getString(def.label)
            chip.isCheckable = false
            chip.chipBackgroundColor = ColorStateList.valueOf(Palette.card)
            Palette.rim(chip)
            chip.elevation = dp(3).toFloat()
            chip.setTextColor(Palette.text)
            chip.chipIcon = BitmapDrawable(resources, Icons.marker(this, def.icon, ResultsAdapter.parseColor(groups[def.icon]?.color), 22f))
            chip.chipIconSize = dp(22).toFloat()
            chip.isChipIconVisible = true
            chip.setOnClickListener { runCategory(def) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(8)
            chipsRow.addView(chip, lp)
        }
        logRims()
    }

    /** Says in the log whether the search box and the chips under it have their rim (they do on the dark map). */
    private fun logRims() {
        var rimmed = 0
        for (i in 0 until chipsRow.childCount) {
            if (((chipsRow.getChildAt(i) as? Chip)?.chipStrokeWidth ?: 0f) > 0f) rimmed++
        }
        val box = findViewById<MaterialCardView>(R.id.searchCard).strokeWidth
        val all = chipsRow.childCount
        val state = when {
            box > 0 && rimmed == all -> "on"
            box == 0 && rimmed == 0 -> "off"
            else -> "mixed"
        }
        Log.i(TAG, "rims: " + state + " (the search box " + box + " px, " + rimmed + " of " + all + " chips, " + (if (Palette.dark) "dark" else "light") + ")")
    }

    /** The nearest places of a category around the middle of the map. */
    private fun runCategory(def: ChipDef) {
        if (db == null) return
        hideKeyboard()
        ui.removeCallbacks(searchRunnable)
        suppressSearch = true
        searchInput.setText(getString(def.label))
        suppressSearch = false
        category = def
        // start with the neighbourhood: where the user is, or what the map shows, close enough to be one
        val m = map
        if (m != null && m.cameraPosition.zoom < 12.5) {
            val me = tracker.last
            val c = m.cameraPosition.target
            val lat = me?.latitude ?: c?.latitude ?: START_LAT
            val lon = me?.longitude ?: c?.longitude ?: START_LON
            m.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), 13.6))
        }
        refreshCategory(showList = true)
    }

    private fun hideResults() {
        if (tallList) {
            tallList = false
            updateBottom()
        }
        resultsCard.visibility = View.GONE
        chipsScroll.visibility = View.VISIBLE
        if (listIsHistory) historyQuietUntil = SystemClock.uptimeMillis() + 800L
        listIsHistory = false
        searchInput.clearFocus()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    // ----------------------------------------------------------- place card

    private fun showPlace(p: Place, moveCamera: Boolean) {
        val again = selected === p
        selected = p
        if (p.id != TSTOP_ID) {
            stopShown = null
            ui.removeCallbacks(departuresRun)
            placeTransit.visibility = View.GONE
        }
        val starable = p.id != INCIDENT_ID && p.id != CAMERA_ID && p.id != TSTOP_ID && p.id != TBUS_ID
        placeFav.visibility = if (starable) View.VISIBLE else View.GONE
        placeFav.text = if (starable && favorites.has(p)) "★" else "☆"
        placeHome.visibility = placeFav.visibility
        placeHome.setImageBitmap(Art.home(this, favorites.isHome(p), 26f))
        if (!again || orgsHere.isEmpty()) findOrgs(p)
        if (!again) checkPlan(p)
        val g = db?.groups?.get(p.grp)
        placeTitle.text = shownName(p)
        placeWorks.visibility = if (p.id == INCIDENT_ID && p in roadWorkCards) View.VISIBLE else View.GONE
        val subtitle = when {
            p.id == INCIDENT_ID || p.id == CAMERA_ID || p.id == BUILDING_ID || p.id == ROOM_ID || p.id == TSTOP_ID || p.id == TBUS_ID -> p.cat
            p.isAddress && p.id < 0 && p.name == getString(R.string.point_on_map) -> ""
            p.isAddress -> getString(R.string.kind_address)
            else -> {
                val label = groupLabel(p.grp)
                val cat = p.cat.trim()
                if (cat.isNotEmpty() && !cat.equals(label, ignoreCase = true)) "$label · $cat" else label
            }
        }
        setTextOrGone(placeSubtitle, subtitle)
        setTextOrGone(placeAddress, localAddr(p.addr))
        showDriveTo(p)
        setTextOrGone(placeHours, if (p.hours.isEmpty()) "" else getString(R.string.hours_prefix, p.hours))
        btnCall.visibility = if (p.phone.isEmpty()) View.GONE else View.VISIBLE
        btnSite.visibility = if (p.web.isEmpty()) View.GONE else View.VISIBLE
        placePhone.text = getString(R.string.place_phone, p.phone)
        placePhone.visibility = if (p.phone.isEmpty()) View.GONE else View.VISIBLE
        placeEmail.text = getString(R.string.place_email, p.email)
        placeEmail.visibility = if (p.email.isEmpty()) View.GONE else View.VISIBLE
        placeImage.setImageDrawable(null)
        placeImage.visibility = if (p.image.isEmpty()) View.GONE else View.VISIBLE
        if (p.image.isNotEmpty()) loadPicture(p)
        updateBottom()

        val grp = if (p.isAddress || db?.groups?.containsKey(p.grp) != true) "pin" else p.grp
        val nameless = p.id == BUILDING_ID && buildingPlain
        val props = JSONObject().put("name", if (nameless) "" else mapLabel(shownName(p))).put("grp", grp)
        setSource("sel", JSONObject().put("type", "FeatureCollection")
            .put("features", JSONArray().put(feature(p.lon, p.lat, props))).toString())
        refreshPois()

        clearEntrances()
        val d = db
        if (!p.isAddress && p.bld > 0 && d != null) {
            dbExec.execute {
                val doors = try {
                    d.entrances(p.bld)
                } catch (e: Exception) {
                    emptyList()
                }
                ui.post {
                    if (selected !== p || isDestroyed) return@post
                    showEntrances(p, doors)
                    if (moveCamera) moveCameraTo(p, mainEntrance)
                }
            }
        } else if (moveCamera) {
            moveCameraTo(p, null)
        }
    }

    /**
     * How long the way to the place in the card is by car, from where the phone is: counted by
     * the route engine a moment after the card opens. Nothing is shown without a fix.
     */
    private fun showDriveTo(p: Place) {
        val gen = ++driveGen
        placeDrive.visibility = View.GONE
        val me = tracker.last ?: return
        if (p.id == INCIDENT_ID || p.id == CAMERA_ID || p.id == TBUS_ID || trip != null) return
        val straight = Geo.distanceM(me.latitude, me.longitude, p.lat, p.lon)
        if (straight < 150.0 || straight > 250_000.0) return
        routeExec.execute {
            val r = try {
                engineOrNull()?.routes(me.latitude, me.longitude, p.lat, p.lon, "auto", 0)?.firstOrNull()
            } catch (e: Throwable) {
                null
            } ?: return@execute
            ui.post {
                if (gen != driveGen || selected !== p || isDestroyed) return@post
                placeDrive.text = getString(R.string.place_drive, formatDuration(r.seconds), Geo.formatDistance(r.meters))
                placeDrive.visibility = View.VISIBLE
                updateBottom()
                Log.i(TAG, "place card: by car " + (r.seconds / 60).toInt() + " min, " + r.meters.toInt() + " m")
            }
        }
    }

    private fun moveCameraTo(p: Place, door: Entrance?) {
        val m = map ?: return
        val cur = m.cameraPosition
        var lat = p.lat
        var lon = p.lon
        var zoom = when {
            p.grp == "area" -> 14.5
            p.grp == "street" -> max(cur.zoom, 15.5)
            else -> max(cur.zoom, 17.0)
        }
        if (door != null) {
            // Keep both the place and its door in the part of the map that the search box
            // and the place card leave free.
            lat = (p.lat + door.lat) / 2
            lon = (p.lon + door.lon) / 2
            zoom = min(max(cur.zoom, 17.6), 18.6)
            try {
                val both = LatLngBounds.Builder()
                    .include(LatLng(p.lat, p.lon)).include(LatLng(door.lat, door.lon)).build()
                val side = dp(64)
                val top = findViewById<View>(R.id.topPanel).bottom + dp(48)
                val bottom = (if (placeCard.height > 0) placeCard.height else dp(250)) + dp(84)
                val fit = m.getCameraForLatLngBounds(both, intArrayOf(side, top, side, bottom))
                val target = fit?.target
                if (fit != null && target != null) {
                    lat = target.latitude
                    lon = target.longitude
                    zoom = min(fit.zoom, zoom)
                }
            } catch (e: Exception) {
                Log.w(TAG, "fit entrance: $e")
            }
        }
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).tilt(cur.tilt).bearing(cur.bearing).build(),
            ),
            900,
        )
    }

    private fun hidePlace() {
        selected = null
        stopShown = null
        ui.removeCallbacks(departuresRun)
        placeTransit.visibility = View.GONE
        if (buildingShown) setSource("bsel", EMPTY_FC)
        buildingShown = false
        clearEntrances()
        setSource("sel", EMPTY_FC)
        updateBottom()
        refreshPois()
    }

    /** One card at the bottom at a time: the selected place, otherwise the route. */
    private fun updateBottom() {
        val driving = trip != null
        placeCard.visibility = if (selected != null && !tallList) View.VISIBLE else View.GONE
        routeCard.visibility = if (selected == null && routeOn && !driving) View.VISIBLE else View.GONE
        tripBottom.visibility = if (selected == null && driving) View.VISIBLE else View.GONE
        tripTop.visibility = if (driving) View.VISIBLE else View.GONE
        topPanel.visibility = if (driving) View.GONE else View.VISIBLE
        placeCompass()
    }

    /** The compass sits under the row of quick searches; under the manoeuvre banner during a trip. */
    private fun placeCompass() {
        if (!paddingSet && trip == null && map != null) resetPadding()
        val anchor = if (trip != null) tripTop else chipsScroll
        anchor.post {
            val a = IntArray(2)
            val b = IntArray(2)
            anchor.getLocationInWindow(a)
            mapView.getLocationInWindow(b)
            val top = if (anchor.height > 0 && anchor.visibility == View.VISIBLE) {
                a[1] - b[1] + anchor.height + dp(10)
            } else {
                dp(if (trip != null) 176 else 140)
            }
            map?.uiSettings?.setCompassMargins(0, top, dp(14), 0)
        }
    }

    // -------------------------------------------- live incidents and cameras

    private fun incidentPlace(x: Traffic.Incident): Place {
        // a collision is called what drivers call it; the city words it as "Two vehicle incident"
        val crash = CRASH_WORDS.containsMatchIn(x.what)
        val label = getString(if (crash) R.string.incident_crash else R.string.event_incident)
        val since = if (x.startedMs > 0) {
            getString(R.string.incident_since, label, android.text.format.DateFormat.getTimeFormat(this).format(Date(x.startedMs)))
        } else {
            label
        }
        // how fresh the list is that still has this incident in it
        val minutes = ((SystemClock.elapsedRealtime() - incidentsFetchedAt) / 60_000L).toInt()
        val checked = if (minutes <= 0) getString(R.string.checked_now) else getString(R.string.checked_min, minutes)
        return Place(INCIDENT_ID, true, x.where.ifEmpty { x.what }, "pin", "$since · City of Calgary · $checked", x.what, "", "", "", x.lat, x.lon, 0)
    }

    private fun cameraPlace(c: Traffic.Camera): Place =
        Place(CAMERA_ID, true, c.name, "pin", getString(R.string.camera_kind), "", "", "", "", c.lat, c.lon, 0, image = c.url)

    private fun loadPicture(p: Place) {
        imgExec.execute {
            val bmp = try {
                Traffic.picture(p.image)
            } catch (e: Exception) {
                Log.i(TAG, "camera picture: $e")
                null
            }
            ui.post {
                if (selected !== p || isDestroyed) return@post
                if (bmp != null) {
                    placeImage.setImageBitmap(bmp)
                    Log.i(TAG, "camera picture " + bmp.width + "x" + bmp.height)
                } else {
                    toast(R.string.camera_failed)
                }
            }
        }
    }

    /** The traffic light is lit while traffic flow is on the map. */
    private fun updateFlowButton() {
        val on = flowOn && tomtomKey.isNotEmpty()
        btnFlow.setImageResource(if (on) R.drawable.ic_flow else R.drawable.ic_flow_off)
        fadeButton(btnFlow, if (on) 1f else 0.75f)
    }

    /**
     * A side button whose layer is switched off looks faded. On the dark map only its sign
     * fades: the disc and its rim stay whole, or the button would melt into the map.
     */
    private fun fadeButton(v: ImageView, share: Float) {
        if (Palette.dark) {
            v.alpha = 1f
            v.imageAlpha = (share * 255).toInt()
        } else {
            v.alpha = share
            v.imageAlpha = 255
        }
    }

    private fun updateTrafficButton() {
        fadeButton(btnTraffic, if (trafficOn) 1f else 0.5f)
        btnTraffic.imageTintList = ColorStateList.valueOf(
            if (trafficOn) Palette.accent else Palette.icon,
        )
    }

    private fun eventPlace(e: Alberta511.Event): Place {
        val label = getString(when (e.kind) {
            "closure" -> R.string.event_closure
            "work" -> R.string.event_work
            "incident" -> R.string.event_incident
            else -> R.string.event_info
        })
        val kind = if (e.updatedMs > 0) getString(R.string.event_kind_time, label, dateTime(e.updatedMs)) else getString(R.string.event_kind, label)
        val body = listOf(e.what, e.details).filter { it.isNotEmpty() }.joinToString("\n")
        return Place(INCIDENT_ID, true, e.road.ifEmpty { label }, "pin", kind, body, "", "", "", e.lat, e.lon, 0)
    }

    private fun conditionPlace(c: Alberta511.Condition, at: LatLng): Place {
        val label = getString(R.string.cond_kind)
        val kind = if (c.updatedMs > 0) getString(R.string.event_kind_time, label, dateTime(c.updatedMs)) else getString(R.string.event_kind, label)
        val body = listOf(c.where, c.text).filter { it.isNotEmpty() }.joinToString("\n")
        return Place(INCIDENT_ID, true, c.road.ifEmpty { label }, "pin", kind, body, "", "", "", at.latitude, at.longitude, 0)
    }

    private fun dateTime(ms: Long): String =
        DateUtils.formatDateTime(this, ms, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)

    private fun lineFeature(coords: DoubleArray, props: JSONObject): JSONObject {
        val line = JSONArray()
        var i = 0
        while (i + 1 < coords.size) {
            line.put(JSONArray().put(coords[i]).put(coords[i + 1]))
            i += 2
        }
        return JSONObject().put("type", "Feature")
            .put("geometry", JSONObject().put("type", "LineString").put("coordinates", line))
            .put("properties", props)
    }

    private fun collection(features: JSONArray): String =
        JSONObject().put("type", "FeatureCollection").put("features", features).toString()

    private fun drawTraffic() {
        if (!trafficOn) {
            setSource("traffic", EMPTY_FC)
            setSource("roads511", EMPTY_FC)
            return
        }
        val features = JSONArray()
        if (settings.trafficCams) {
            for ((i, c) in cameras.withIndex()) features.put(feature(c.lon, c.lat, JSONObject().put("kind", "cam").put("i", i)))
        }
        val marks = ArrayList<Place>()
        for (x in incidents) {
            features.put(feature(x.lon, x.lat, JSONObject().put("kind", "inc").put("icon", "t-inc").put("i", marks.size)))
            marks.add(incidentPlace(x))
        }
        val roads = JSONArray()
        val works = settings.roadWorks
        val workCards = HashSet<Place>()
        for (e in events511) {
            // road works can be switched off; closures and incidents are always drawn
            if (!works && e.kind == "work") continue
            val icon = when (e.kind) {
                "closure" -> "t-closed"
                "incident" -> "t-inc"
                else -> "t-work"
            }
            features.put(feature(e.lon, e.lat, JSONObject().put("kind", "inc").put("icon", icon).put("i", marks.size)))
            val card = eventPlace(e)
            if (e.kind == "work") workCards.add(card)
            marks.add(card)
            e.line?.let { roads.put(lineFeature(it, JSONObject().put("kind", "event").put("what", e.kind))) }
        }
        for ((i, c) in conditions511.withIndex()) {
            for (line in c.lines) roads.put(lineFeature(line, JSONObject().put("kind", "cond").put("level", c.level).put("i", i)))
        }
        liveMarks = marks
        roadWorkCards = workCards
        setSource("traffic", collection(features))
        setSource("roads511", collection(roads))
    }

    /**
     * Fetch the current incidents (and the camera list once a day), and with a 511 Alberta
     * key also the province's events and road conditions; repeats while the app is on screen.
     */
    private fun refreshTraffic(announce: Boolean) {
        if (!trafficOn) return
        ui.removeCallbacks(trafficRunnable)
        val dir = cacheDir
        val key = key511
        val base = base511
        val box = info?.bbox
        net.execute {
            var inc: List<Traffic.Incident>? = null
            var cams: List<Traffic.Camera>? = null
            try {
                inc = Traffic.incidents()
            } catch (e: Exception) {
                Log.i(TAG, "incidents: $e")
            }
            try {
                cams = Traffic.cameras(dir)
            } catch (e: Exception) {
                Log.i(TAG, "cameras: $e")
            }
            var events: List<Alberta511.Event>? = null
            var conditions: List<Alberta511.Condition>? = null
            var highwayCameras: List<Traffic.Camera>? = null
            var keyRejected = false
            var problem: String? = null
            if (key.isNotEmpty() && box != null) {
                try {
                    events = Alberta511.events(base, key, box)
                    conditions = Alberta511.conditions(base, key, box)
                    highwayCameras = Alberta511.cameras(base, key, box, dir)
                } catch (e: Alberta511.KeyRejected) {
                    keyRejected = true
                } catch (e: Exception) {
                    problem = e.message ?: e.toString()
                    Log.i(TAG, "511 Alberta: $e")
                }
            }
            ui.post {
                if (isDestroyed) return@post
                val gotIncidents = inc
                val gotCameras = cams
                val now = SystemClock.elapsedRealtime()
                if (gotIncidents != null) {
                    incidents = gotIncidents
                    incidentsFetchedAt = now
                } else if (now - incidentsFetchedAt > STALE_INCIDENTS_MS) {
                    incidents = emptyList()        // better none than ones that are long over
                }
                if (gotCameras != null) cityCameras = gotCameras
                if (key.isNotEmpty() && key == key511) {
                    events?.let { events511 = it }
                    conditions?.let { conditions511 = it }
                    highwayCameras?.let { cameras511 = it }
                    if (keyRejected) {
                        events511 = emptyList()
                        conditions511 = emptyList()
                        cameras511 = emptyList()
                    }
                    Log.i(TAG, "511: " + events511.size + " events, " + conditions511.size + " road conditions, " +
                        cameras511.size + " cameras" + (if (keyRejected) " (key rejected)" else if (problem != null) " (failed: $problem)" else ""))
                }
                // highway cameras that the city does not already show at the same spot
                cameras = cityCameras + cameras511.filter { h ->
                    cityCameras.none { c -> Geo.distanceM(h.lat, h.lon, c.lat, c.lon) < 80.0 }
                }
                drawTraffic()
                Log.i(TAG, "traffic: " + incidents.size + " incidents, " + cameras.size + " cameras" +
                    (if (gotIncidents == null) " (no connection)" else "") + ", asked again in " + TRAFFIC_REFRESH_MS / 1000 + " s")
                if (announce) {
                    val failed = problem
                    when {
                        key.isNotEmpty() && keyRejected -> toast(R.string.key511_rejected)
                        key.isNotEmpty() && failed != null -> toast(getString(R.string.key511_failed, failed))
                        key.isNotEmpty() -> toast(getString(R.string.key511_ok, events511.size, conditions511.size, cameras511.size))
                        gotIncidents == null -> toast(R.string.traffic_offline)
                        else -> toast(getString(R.string.traffic_on, incidents.size, cameras.size))
                    }
                }
                if (started && trafficOn) ui.postDelayed(trafficRunnable, TRAFFIC_REFRESH_MS)
            }
        }
    }

    /** The keys are typed or pasted by the user and stay in this phone's settings. */
    private fun showKeyDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(22), dp(4), dp(22), 0)
        fun label(text: Int, bold: Boolean): TextView {
            val v = TextView(this)
            v.setText(text)
            v.textSize = if (bold) 15f else 13f
            if (bold) v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
            v.setPadding(0, if (bold) dp(10) else 0, 0, 0)
            return v
        }
        fun field(value: String): EditText {
            val e = EditText(this)
            e.setText(value)
            e.hint = getString(R.string.key511_hint)
            e.setSingleLine()
            return e
        }
        box.addView(label(R.string.key_tomtom_label, true))
        box.addView(label(R.string.key_tomtom_help, false))
        val tomtom = field(tomtomKey)
        box.addView(tomtom)
        box.addView(label(R.string.key_511_label, true))
        box.addView(label(R.string.key_511_help, false))
        val k511 = field(key511)
        box.addView(k511)
        box.addView(label(R.string.keys_note, false).also { it.setPadding(0, dp(8), 0, 0) })
        val scroll = ScrollView(this)
        scroll.addView(box)
        AlertDialog.Builder(this)
            .setTitle(R.string.keys_title)
            .setView(scroll)
            .setPositiveButton(R.string.key511_save) { _, _ ->
                val t = tomtom.text.toString().trim()
                val a = k511.text.toString().trim()
                if (t != tomtomKey) saveTomTom(t)
                if (a != key511) saveKey(a)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** A new TomTom key: find out which of its services answers, then show the traffic. */
    private fun saveTomTom(key: String) {
        val prefs = getSharedPreferences("pointb", Context.MODE_PRIVATE)
        if (key.isEmpty()) {
            tomtomKey = ""
            TrafficFlow.key = ""
            prefs.edit().remove("key_tomtom").apply()
            applyFlow()
            updateFlowButton()
            toast(R.string.tomtom_removed)
            return
        }
        toast(R.string.tomtom_checking)
        Thread {
            var api: String? = null
            var refused = 0
            try {
                api = TrafficFlow.check(key)
            } catch (e: TrafficFlow.Refused) {
                refused = e.code
            } catch (e: Exception) {
                Log.i(TAG, "TomTom key check: $e")
            }
            ui.post {
                if (isDestroyed) return@post
                if (refused != 0) {
                    Log.i(TAG, "TomTom key check: refused ($refused)")
                    toast(R.string.tomtom_rejected)
                    return@post
                }
                tomtomKey = key
                if (api != null) tomtomApi = api
                TrafficFlow.key = key
                TrafficFlow.reset()
                flowOn = true
                prefs.edit().putString("key_tomtom", key).putString("tomtom_api", tomtomApi).putBoolean("flow_on", true).apply()
                updateFlowButton()
                applyFlow()
                toast(if (api != null) R.string.tomtom_ok else R.string.tomtom_offline)
            }
        }.start()
    }

    /**
     * The traffic flow layer: on while its button is on and a TomTom key is set. It lies
     * over the roads and bridges, under the route and the labels.
     */
    /**
     * The layer the traffic lines go under. They lie on the ground: under the 3D buildings, so a
     * tower hides the street behind it, and under the route, which must always be seen whole.
     */
    private fun flowPlace(st: Style): String? = FLOW_ON_GROUND.firstOrNull { st.getLayer(it) != null }

    private fun applyFlow() {
        val st = style ?: return
        val want = flowOn && tomtomKey.isNotEmpty()
        // our own lines from TomTom's data; its pictures when the key is of the newer service
        // only, or when its data did not come the way we read it
        val lines = want && tomtomApi == TrafficFlow.CLASSIC && !flowPicturesOnly && st.getLayer("flow-line") != null
        st.getLayer("flow-line")?.setProperties(PropertyFactory.visibility(if (lines) Property.VISIBLE else Property.NONE))
        if (lines != flowOwnLines) {
            flowOwnLines = lines
            ui.removeCallbacks(flowCheck)
            if (lines) {
                flowSeen = false
                ui.postDelayed(flowCheck, 9000L)
                Log.i(TAG, "traffic flow: on, " + tomtomApi + ", our own lines" + (if (st.getLayer("building-3d") != null) ", under the buildings" else ""))
            }
            scheduleJams(1500L)
        }
        updateAttribution()
        val url = if (want && !lines) TrafficFlow.tiles(tomtomApi, styleDark && !settings.satellite) else ""
        val sameSource = url == flowUrl && (url.isEmpty() || st.getSource("flow") != null)
        val below = if (url.isNotEmpty()) flowPlace(st) else null
        if (sameSource && (url.isEmpty() || (below == flowBelow && st.getLayer("flow") != null))) return
        st.removeLayer("flow")
        if (!sameSource) {
            st.removeSource("flow")
            flowUrl = url
        }
        if (url.isEmpty()) {
            if (!lines) Log.i(TAG, "traffic flow: off")
            return
        }
        if (!sameSource) {
            val tiles = TileSet("2.2.0", url)
            tiles.attribution = "© TomTom"
            tiles.setMinZoom(0f)
            tiles.setMaxZoom(18f)
            // within Alberta only: no pictures are asked for beyond it
            tiles.setBounds(-120.1f, 48.9f, -109.9f, 60.1f)
            val source = RasterSource("flow", tiles, 256)
            // no pictures of the zoom levels above the one shown: they would only cost requests
            try {
                source.setPrefetchZoomDelta(0)
            } catch (e: Throwable) {
            }
            st.addSource(source)
        }
        val layer = RasterLayer("flow", "flow").withProperties(
            PropertyFactory.rasterOpacity(0.9f),
            PropertyFactory.rasterFadeDuration(0f),
        )
        layer.minZoom = 9f
        if (below != null) st.addLayerBelow(layer, below) else st.addLayer(layer)
        flowBelow = below
        Log.i(TAG, "traffic flow: on, " + tomtomApi + (if (url.contains("dark")) ", dark" else "") +
            ", pictures, on the ground, below " + below)
    }

    /**
     * A while after our own lines were switched on: did TomTom's data bring roads? If its tiles
     * came and nothing in them reads as a road, the data is not what we expect, and TomTom's
     * ready pictures are shown instead for the rest of this run.
     */
    private val flowCheck = object : Runnable {
        override fun run() {
            if (!flowOwnLines || isDestroyed) return
            val m = map ?: return
            val n = flowLines().size
            if (n > 0) {
                if (!flowSeen) Log.i(TAG, "traffic flow: $n stretches of road from TomTom around the screen")
                flowSeen = true
            } else if (!flowSeen && TrafficFlow.dataTiles.get() >= 4 && m.cameraPosition.zoom >= 11.0) {
                Log.w(TAG, "traffic flow: " + TrafficFlow.dataTiles.get() + " tiles of data came with no road we can read: TomTom's pictures instead")
                flowPicturesOnly = true
                applyFlow()
            } else {
                ui.postDelayed(this, 9000L)
            }
        }
    }

    /** The traffic lines TomTom's data has around the screen now, each in the direction of its cars. */
    private fun flowLines(): List<RouteJams.Flow> {
        val src = try {
            style?.getSourceAs<VectorSource>("flowv")
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        val found = try {
            src.querySourceFeatures(arrayOf("Traffic flow"), null)
        } catch (e: Exception) {
            Log.w(TAG, "traffic flow: $e")
            return emptyList()
        }
        fun flat(points: List<Point>): DoubleArray {
            val a = DoubleArray(points.size * 2)
            for ((i, pt) in points.withIndex()) {
                a[i * 2] = pt.longitude()
                a[i * 2 + 1] = pt.latitude()
            }
            return a
        }
        val out = ArrayList<RouteJams.Flow>(found.size)
        for (f in found) {
            val level = try {
                f.getNumberProperty("traffic_level")?.toDouble()
            } catch (e: Exception) {
                null
            } ?: continue
            val closed = f.hasProperty("road_closure")
            when (val g = f.geometry()) {
                is LineString -> out.add(RouteJams.Flow(flat(g.coordinates()), level, closed))
                is MultiLineString -> for (line in g.coordinates()) out.add(RouteJams.Flow(flat(line), level, closed))
                else -> {}
            }
        }
        return out
    }

    // ------------------------------------------------ the jams of a route, painted on its line

    private val jamRun = Runnable { lookForJams() }

    /** Looks for the jams again in [delay] ms, unless a look is due sooner anyway. */
    private fun scheduleJams(delay: Long) {
        val now = SystemClock.elapsedRealtime()
        // while the camera follows the car this is asked for all the time: not more often than it is worth
        val wait = max(delay, 6000L - (now - jamRanAt))
        if (jamDueAt > now && jamDueAt <= now + wait) return
        ui.removeCallbacks(jamRun)
        jamDueAt = now + wait
        ui.postDelayed(jamRun, wait)
    }

    /**
     * Asks TomTom for the traffic along the routes on the map (their own tiles of data, whatever
     * the map shows and whether the traffic is switched on for the map or not), lays it over
     * the routes and paints the slow stretches on the routes' own lines. Asked again every two
     * minutes while a route is on the map.
     */
    private fun lookForJams() {
        jamDueAt = 0L
        if (isDestroyed) return
        val wanted = ArrayList<Router.Route>()
        route?.let { wanted.add(it) }
        if (trip == null) for (o in options) if (wanted.none { it === o.route }) wanted.add(o.route)
        val demo = jamDemo
        val live = (tomtomKey.isNotEmpty() && !TrafficFlow.refused) || TrafficFlow.testTiles != null
        if ((!live && demo == null) || wanted.isEmpty()) {
            if (jamBooks.isNotEmpty() || jamShown.isNotEmpty()) {
                jamBooks.clear()
                jamShown.clear()
                jamTints.clear()
                drawJams()
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        jamRanAt = now
        jamBooks.keys.retainAll { k -> wanted.any { it === k } }
        jamShown.keys.retainAll { k -> wanted.any { it === k } }
        jamTints.keys.retainAll { k -> wanted.any { it === k } }
        val books = wanted.map { r -> jamBooks.getOrPut(r) { RouteJams(r.coords) } }
        // on a trip only what is still ahead of the car is asked for
        val ahead = if (trip != null && route != null) max(0.0, shownAlong - 200.0) else 0.0
        jamExec.execute {
            var steps = 0
            var lines = 0
            var said = ""
            val found = ArrayList<List<RouteJams.Piece>>()
            val tints = ArrayList<List<RouteJams.Tint>>()
            try {
                for ((i, b) in books.withIndex()) {
                    if (demo != null) {
                        steps += b.update(demo, now)
                        lines = demo.size
                    } else {
                        val look = routeTraffic.along(b, if (i == 0) ahead else 0.0, now)
                        if (look.flows.isNotEmpty()) steps += b.update(look.flows, now, FlowTiles.near(look.zoom))
                        lines += look.flows.size
                        if (i == 0) {
                            said = "; traffic of " + look.tiles + " tiles at zoom " + look.zoom + " (" + look.asked + " asked, " +
                                look.came + " came, " + look.failed + " failed)"
                        }
                    }
                    val pieces = b.pieces(now)
                    found.add(pieces)
                    tints.add(b.tints(pieces))
                }
            } catch (e: Exception) {
                Log.w(TAG, "route jams: $e")
                return@execute
            }
            ui.post {
                if (isDestroyed) return@post
                for ((i, r) in wanted.withIndex()) if (jamBooks.containsKey(r)) {
                    jamShown[r] = found[i]
                    jamTints[r] = tints[i]
                }
                drawJams()
                val main = route?.let { jamShown[it] } ?: emptyList()
                Log.i(TAG, "route jams: " + main.size + " slow stretches on the route, " + main.sumOf { it.to - it.from }.toInt() +
                    " m of " + (route?.meters?.toInt() ?: 0) + "; " + wanted.size + " routes looked at with " + lines +
                    " traffic lines, " + steps + " steps matched" + said)
            }
        }
        // traffic changes: another look in a while, whether the map moves or not
        if (started) scheduleJams(if (demo != null) 45_000L else JAM_REFRESH_MS)
    }

    /**
     * The slow stretches on the lines of the routes, each short piece in its own shade, so the
     * colour runs from the route's blue into yellow and red and back; on a trip only what is
     * still ahead of the car.
     */
    private fun drawJams() {
        jamDrawnAt = SystemClock.elapsedRealtime()
        val features = JSONArray()
        fun put(r: Router.Route, kind: String, from: Double) {
            val book = jamBooks[r] ?: return
            val free = if (kind == "alt") ROUTE_ALT_COLOR else ROUTE_COLOR
            for (t in jamTints[r] ?: return) {
                if (t.to <= from + 5.0) continue
                val line = if (t.from < from) book.slice(from, t.to) else t.line
                if (line.size < 4) continue
                val c = String.format(Locale.ROOT, "#%06x", RouteJams.color(t.slow, free))
                features.put(lineFeature(line, JSONObject().put("kind", kind).put("c", c)))
            }
        }
        val t = trip
        if (t == null) for ((i, o) in options.withIndex()) if (i != chosen) put(o.route, "alt", 0.0)
        route?.let { put(it, "main", if (t != null) shownAlong else 0.0) }
        setSource("routejam", collection(features))
    }

    /**
     * The line over the map that names whose data is on it (TomTom too while its traffic is
     * shown). It does not stay on the map: it is there when the map opens and whenever another
     * source comes into use, for the time the sources ask for, and then goes away. The whole
     * list is always in "About the map".
     */
    private fun updateAttribution() {
        val base = getString(if (settings.satellite) R.string.attribution_sat else R.string.attribution_short)
        val text = if (flowOn && tomtomKey.isNotEmpty()) "$base · TomTom" else base
        (findViewById<View>(R.id.attribution) as? TextView)?.let {
            if (it.text.toString() != text) {
                it.text = text
                showAttribution()
            }
        }
    }

    private val hideAttribution = Runnable {
        val v: View = findViewById(R.id.attribution)
        v.animate().alpha(0f).setDuration(350L).withEndAction {
            v.visibility = View.GONE
            Log.i(TAG, "credits: off the map")
        }.start()
    }

    /** Puts the line of the sources on the map for a while. */
    private fun showAttribution() {
        val v: View = findViewById(R.id.attribution)
        v.animate().cancel()
        v.alpha = 1f
        v.visibility = View.VISIBLE
        ui.removeCallbacks(hideAttribution)
        ui.postDelayed(hideAttribution, CREDITS_MS)
        Log.i(TAG, "credits: on the map for " + CREDITS_MS / 1000 + " s: " + (v as? TextView)?.text)
    }

    private fun saveKey(key: String) {
        key511 = key
        base511 = Alberta511.OFFICIAL
        getSharedPreferences("pointb", Context.MODE_PRIVATE).edit().putString("key_511", key).apply()
        if (key.isEmpty()) {
            events511 = emptyList()
            conditions511 = emptyList()
            cameras511 = emptyList()
            cameras = cityCameras
            drawTraffic()
            toast(R.string.key511_removed)
        } else {
            if (!trafficOn) {
                trafficOn = true
                getSharedPreferences("pointb", Context.MODE_PRIVATE).edit().putBoolean("traffic_on", true).apply()
                updateTrafficButton()
            }
            refreshTraffic(announce = true)
        }
    }

    // ------------------------------------------------------------ entrances

    /**
     * Show the doors of the building the place is in. The door to use gets an arrow that
     * keeps running into it and a pulsing ring; it is the main entrance when that is about
     * as close to the place as the nearest door, otherwise the nearest one.
     */
    private fun showEntrances(p: Place, doors: List<Entrance>) {
        if (doors.isEmpty()) return
        fun apart(e: Entrance) = Geo.distanceM(p.lat, p.lon, e.lat, e.lon)
        val nearest = doors.minByOrNull { apart(it) } ?: return
        val mainDoor = doors.filter { it.main }.minByOrNull { apart(it) }
        val pick = if (mainDoor != null && apart(mainDoor) <= apart(nearest) * 1.5 + 15.0) mainDoor else nearest
        entrances = doors
        mainEntrance = pick
        val features = JSONArray()
        for (e in doors) {
            val props = JSONObject()
                .put("primary", if (e === pick) 1 else 0)
                .put("brg", e.bearing)
                .put("label", e.label.ifEmpty { getString(R.string.entrance) })
            features.put(feature(e.lon, e.lat, props))
        }
        setSource("entr", JSONObject().put("type", "FeatureCollection").put("features", features).toString())
        placeEntrance.text = if (doors.size == 1) {
            getString(R.string.entrance_line)
        } else {
            getString(R.string.entrance_line_many, doors.size)
        }
        placeEntrance.visibility = View.VISIBLE
        Log.i(TAG, "entrance shown: " + doors.size + " doors, bearing " + pick.bearing)
        startEntranceAnimation()
    }

    private fun clearEntrances() {
        stopEntranceAnimation()
        entrances = emptyList()
        mainEntrance = null
        setSource("entr", EMPTY_FC)
        placeEntrance.visibility = View.GONE
    }

    private fun startEntranceAnimation() {
        if (mainEntrance == null) return
        animStart = SystemClock.uptimeMillis()
        if (!animating) {
            animating = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    private fun stopEntranceAnimation() {
        if (animating) {
            animating = false
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
        // rest: the arrow next to the door, no ring
        mainEntrance?.let { entranceFrame(it, ARROW_NEAR, 8f, 0f) }
    }

    /** One frame; runs off the display clock so that it also works with system animations turned off. */
    private fun tickEntrance(now: Long) {
        val door = mainEntrance
        val t = now - animStart
        if (door == null || t > ENTRANCE_ANIM_MS) {
            stopEntranceAnimation()
            return
        }
        // the arrow runs up to the door and back; a ring spreads from the door and fades
        val run = 0.5 - 0.5 * cos(2.0 * Math.PI * (t % 1100L) / 1100.0)
        val spread = (t % 1600L) / 1600.0
        entranceFrame(
            door,
            ARROW_NEAR + (ARROW_FAR - ARROW_NEAR) * run,
            (7.0 + 20.0 * spread).toFloat(),
            (1.0 - spread).pow(1.5).toFloat(),
        )
    }

    private fun entranceFrame(door: Entrance, away: Double, ringRadius: Float, ringOpacity: Float) {
        val st = style ?: return
        // The arrow's tip sits on the door; move it back out of the building by [away] pixels.
        val b = Math.toRadians(door.bearing)
        st.getLayer("entr-arrow")?.setProperties(
            PropertyFactory.iconTranslate(arrayOf((-sin(b) * away).toFloat(), (cos(b) * away).toFloat())),
        )
        st.getLayer("entr-pulse")?.setProperties(
            PropertyFactory.circleRadius(ringRadius),
            PropertyFactory.circleStrokeOpacity(ringOpacity),
            PropertyFactory.circleOpacity(ringOpacity * 0.22f),
        )
    }

    private fun focusEntrance() {
        val door = mainEntrance ?: return
        val m = map ?: return
        val cur = m.cameraPosition
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(door.lat, door.lon)).zoom(max(cur.zoom, 18.2))
                    .tilt(cur.tilt).bearing(cur.bearing).build(),
            ),
            700,
        )
        startEntranceAnimation()
    }

    // ---------------------------------------------------------------- route

    private fun endpointOf(p: Place): Endpoint {
        // a route to an organisation ends at its door when the door is known
        val door = if (selected === p) mainEntrance else null
        return Endpoint(p.name, door?.lat ?: p.lat, door?.lon ?: p.lon, false)
    }

    private fun setRouteEnd(p: Place, isDestination: Boolean) {
        val end = endpointOf(p)
        if (isDestination) {
            routeToPlace = p
            routeTo = end
            if (routeFrom == null) routeFrom = Endpoint(getString(R.string.route_me), 0.0, 0.0, true)
        } else {
            routeFrom = end
        }
        routeOn = true
        hidePlace()
        requestRoute()
    }

    private fun clearRoute() {
        routeGen++
        routeOn = false
        routeFrom = null
        routeTo = null
        routeToPlace = null
        route = null
        routeLights = null
        options = emptyList()
        chosen = 0
        routeWaitsForFix = false
        setSource("route", EMPTY_FC)
        setSource("routehead", EMPTY_FC)
        jamBooks.clear()
        jamShown.clear()
        jamTints.clear()
        jamRoutes = null
        setSource("routejam", EMPTY_FC)
        decorate(null)
        drawEnforcement()
        updateBottom()
    }

    private fun resolve(e: Endpoint): DoubleArray? {
        if (!e.isMe) return doubleArrayOf(e.lat, e.lon)
        val l = tracker.last ?: return null
        return doubleArrayOf(l.latitude, l.longitude)
    }

    private fun requestRoute() {
        val gen = ++routeGen
        val driving = trip != null          // a trip in progress: its route is being built again
        routeWaitsForFix = false
        if (!driving) {
            route = null
            routeLights = null
            options = emptyList()
            chosen = 0
        }
        val from = routeFrom
        val to = routeTo
        routeFromText.text = getString(R.string.route_from_label, from?.name ?: getString(R.string.route_pick_from))
        routeToText.text = getString(R.string.route_to_label, to?.name ?: getString(R.string.route_pick_to))
        routeButtons.visibility = View.GONE
        routeLightsBadge.visibility = View.GONE
        routeCamsBadge.visibility = View.GONE
        routeOptionsScroll.visibility = View.GONE
        updateBottom()
        if (!driving) drawRoute()
        if (from == null || to == null) {
            tripPending = false
            routeSummary.visibility = View.GONE
            routeDetail.text = getString(R.string.route_hint_pick)
            return
        }
        routeSummary.visibility = View.VISIBLE
        val a = resolve(from)
        val b = resolve(to)
        if (a == null || b == null) {
            routeSummary.text = getString(R.string.route_wait_location)
            routeDetail.text = getString(R.string.route_hint_pick)
            routeWaitsForFix = true
            locateForRoute()
            return
        }
        val straight = getString(R.string.route_straight, Geo.formatDistance(Geo.distanceM(a[0], a[1], b[0], b[1])))
        routeStraight = straight
        val pk = info
        val graph = pk?.routing
        val config = pk?.routingConfig
        if (pk == null || graph == null || config == null) {
            tripPending = false
            routeSummary.text = getString(R.string.route_failed)
            routeDetail.text = getString(R.string.route_need_data)
            checkForUpdate(force = true)
            return
        }
        fun inside(p: DoubleArray) = p[1] >= pk.bbox[0] && p[1] <= pk.bbox[2] && p[0] >= pk.bbox[1] && p[0] <= pk.bbox[3]
        if (!inside(a) || !inside(b)) {
            tripPending = false
            routeSummary.text = getString(R.string.route_failed)
            routeDetail.text = getString(R.string.route_outside) + " · " + straight
            return
        }
        routeSummary.text = getString(R.string.route_building)
        routeDetail.text = straight
        val mode = routeMode
        val appContext = applicationContext
        // other ways are offered while planning; a trip under way just needs its route back
        val alternatives = if (driving || tripPending) 0 else 2
        routeExec.execute {
            var found: List<Option>? = null
            var failure: Router.Failure? = null
            try {
                val engine = router ?: Router(appContext, graph, config).also { router = it }
                val routes = engine.routes(a[0], a[1], b[0], b[1], mode, alternatives)
                val spots = labelSpots(routes)
                found = routes.mapIndexed { i, r ->
                    val lights = try {
                        lightsAlong(r)
                    } catch (e: Exception) {
                        Log.w(TAG, "traffic lights: $e")
                        null
                    }
                    val cams = try {
                        if (mode == "auto") Enforcement.along(r.coords, enforcement) else emptyList()
                    } catch (e: Exception) {
                        emptyList()
                    }
                    Option(r, lights, spots[i], cams)
                }
            } catch (e: Router.Failure) {
                failure = e
            } catch (e: Throwable) {
                failure = Router.Failure(Router.Reason.ENGINE, e.toString())
            }
            ui.post {
                if (gen != routeGen || isDestroyed) return@post
                val got = found
                if (got != null && got.isNotEmpty()) {
                    options = got
                    chosen = 0
                    for ((i, o) in got.withIndex()) {
                        Log.i(TAG, String.format(Locale.ROOT, "%s: %.1f km, %.0f min, %d steps, mode %s, lights %s",
                            if (i == 0) "route" else "alternative $i", o.route.meters / 1000.0, o.route.seconds / 60.0,
                            o.route.steps.size, mode, o.lights?.size?.toString() ?: "unknown"))
                    }
                    showChosen()
                    if (tripPending) beginTrip() else fitRoutes()
                } else {
                    val why = when (failure?.reason) {
                        Router.Reason.NO_ROAD_NEARBY -> R.string.route_no_road
                        Router.Reason.NO_PATH -> R.string.route_no_path
                        Router.Reason.TOO_FAR -> R.string.route_too_far
                        else -> R.string.route_engine
                    }
                    Log.w(TAG, "route failed: " + failure?.message)
                    routeSummary.text = getString(R.string.route_failed)
                    routeDetail.text = getString(why) + " · " + straight
                    if (tripPending || driving) {
                        tripPending = false
                        toast(R.string.trip_reroute_failed)
                    }
                }
            }
        }
    }

    /** Put the route in use into the card and on the map. */
    private fun showChosen() {
        val o = options.getOrNull(chosen) ?: return
        route = o.route
        routeLights = o.lights
        routeSummary.visibility = View.VISIBLE
        routeSummary.text = formatDuration(o.route.seconds) + " · " + Geo.formatDistance(o.route.meters)
        decorate(o.route)
        val speedCams = o.cams.count { it.camera.speed }
        routeDetail.text = routeStraight +
            (if (routeStops.isEmpty()) "" else " · " + getString(R.string.route_stops, routeStops.size)) +
            (if (speedCams == 0) "" else " · " + getString(R.string.route_cams_speed, speedCams))
        // cameras that fine: on red and on speed; the ones that only watch the traffic are not counted
        if (o.cams.isNotEmpty()) {
            routeCamsIcon.setImageBitmap(Icons.cameraGlyph(this, 19f, Color.parseColor("#E03131")))
            routeCamsCount.text = o.cams.size.toString()
            routeCamsBadge.visibility = View.VISIBLE
        } else {
            routeCamsBadge.visibility = View.GONE
        }
        Log.i(TAG, "route cameras: " + o.cams.size + ", of them for speed " + speedCams + "; steps with lanes " + o.route.steps.count { it.lanes != null } + " of " + o.route.steps.size)
        val lights = o.lights
        if (lights != null) {
            routeLightsIcon.setImageBitmap(Icons.trafficLight(this))
            routeLightsCount.text = lights.size.toString()
            routeLightsBadge.visibility = View.VISIBLE
        } else {
            routeLightsBadge.visibility = View.GONE
        }
        routeButtons.visibility = View.VISIBLE
        routeSteps.visibility = if (o.route.steps.isEmpty()) View.GONE else View.VISIBLE
        buildOptionViews()
        drawRoute()
    }

    private fun choose(i: Int) {
        if (i == chosen || i !in options.indices) return
        chosen = i
        showChosen()
        Log.i(TAG, "route option " + i + " chosen")
    }

    /** The offered routes as buttons in the card: time, distance and traffic lights of each. */
    private fun buildOptionViews() {
        routeOptions.removeAllViews()
        routeOptionsScroll.visibility = if (options.size > 1) View.VISIBLE else View.GONE
        if (options.size < 2) return
        val light = Icons.trafficLight(this)
        val h = dp(18)
        val small = Bitmap.createScaledBitmap(light, max(1, h * light.width / light.height), h, true)
        for ((i, o) in options.withIndex()) {
            val text = SpannableStringBuilder()
            text.append(formatDuration(o.route.seconds))
            text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, 0)
            text.setSpan(RelativeSizeSpan(1.2f), 0, text.length, 0)
            text.append("\n").append(Geo.formatDistance(o.route.meters))
            val lights = o.lights
            if (lights != null) {
                text.append("   ")
                val at = text.length
                text.append("#")
                text.setSpan(ImageSpan(this, small), at, at + 1, 0)
                text.append(" ").append(lights.size.toString())
            }
            val v = TextView(this)
            v.text = text
            v.textSize = 14f
            v.setTextColor(Palette.text)
            v.setPadding(dp(14), dp(8), dp(14), dp(8))
            val bg = GradientDrawable()
            bg.cornerRadius = dp(14).toFloat()
            if (i == chosen) {
                bg.setColor(Palette.chosenFill)
                bg.setStroke(dp(2), Palette.accent)
            } else {
                bg.setColor(Palette.optionFill)
                bg.setStroke(dp(1), Palette.optionLine)
            }
            v.background = bg
            v.setOnClickListener { choose(i) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(8)
            routeOptions.addView(v, lp)
        }
    }

    /**
     * For every route a point of its line that the other routes do not pass (the middle of
     * its longest stretch of its own): its label goes there, so labels do not sit on each other.
     */
    private fun labelSpots(routes: List<Router.Route>): List<DoubleArray> {
        val cell = 0.0008
        fun key(lon: Double, lat: Double): Long =
            (Math.floor(lat / cell).toLong() shl 32) xor (Math.floor(lon / (cell * 1.6)).toLong() and 0xffffffffL)
        val cells = routes.map { r ->
            val set = HashSet<Long>()
            var i = 0
            while (i + 1 < r.coords.size) {
                set.add(key(r.coords[i], r.coords[i + 1]))
                i += 2
            }
            set
        }
        return routes.mapIndexed { index, r ->
            val n = r.coords.size / 2
            var bestStart = -1
            var bestLength = 0
            var runStart = -1
            for (p in 0..n) {
                val own = p < n && cells.withIndex().none { (j, set) -> j != index && set.contains(key(r.coords[p * 2], r.coords[p * 2 + 1])) }
                if (own) {
                    if (runStart < 0) runStart = p
                } else if (runStart >= 0) {
                    if (p - runStart > bestLength) {
                        bestLength = p - runStart
                        bestStart = runStart
                    }
                    runStart = -1
                }
            }
            val at = if (bestStart >= 0) {
                bestStart + bestLength / 2
            } else {
                (n * (0.5 - 0.12 * index)).toInt().coerceIn(0, max(0, n - 1))
            }
            if (n == 0) doubleArrayOf(0.0, 0.0) else doubleArrayOf(r.coords[at * 2], r.coords[at * 2 + 1])
        }
    }

    /** Junctions with traffic lights that the route passes; null when the data pack does not list lights. */
    private fun lightsAlong(r: Router.Route): List<DoubleArray>? {
        val d = db ?: return null
        if (r.coords.size < 4) return emptyList()
        var south = 90.0
        var north = -90.0
        var west = 180.0
        var east = -180.0
        var i = 0
        while (i + 1 < r.coords.size) {
            west = min(west, r.coords[i])
            east = max(east, r.coords[i])
            south = min(south, r.coords[i + 1])
            north = max(north, r.coords[i + 1])
            i += 2
        }
        val lights = d.signalsIn(south - 0.001, west - 0.001, north + 0.001, east + 0.001) ?: return null
        return Signals.along(r.coords, lights)
    }

    /**
     * Everything of the routes on the map: the lines (the ones not chosen paler), the traffic
     * lights of the chosen one, a label with time and lights on every offered route, and the
     * A / B markers of the ends that are known.
     */
    private fun drawRoute() {
        val st = style
        val features = JSONArray()
        val planning = trip == null
        if (planning) {
            for ((i, o) in options.withIndex()) {
                if (i != chosen && o.route.coords.size >= 4) {
                    features.put(lineFeature(o.route.coords, JSONObject().put("kind", "alt").put("i", i)))
                }
            }
        }
        val r = route
        val t = trip
        decorate(r)
        if (r != null && r.coords.size >= 4) {
            if (t == null) {
                features.put(lineFeature(r.coords, JSONObject().put("kind", "main")))
            } else if (restFrom < t.total - 1.0) {
                // during a trip this is the far part of the line; the near one is "routehead"
                features.put(lineFeature(t.slice(restFrom, t.total), JSONObject().put("kind", "main")))
            }
        }
        val passed = if (t == null) -1.0 else shownAlong - 8.0
        if (r != null) {
            routeLights?.forEach { if (it.size < 3 || it[2] > passed) features.put(feature(it[0], it[1], JSONObject().put("kind", "sig"))) }
            routeStops.forEach { if (it[2] > passed) features.put(feature(it[0], it[1], JSONObject().put("kind", "stop"))) }
        }
        if (t != null) redrawAt = nextRedraw()
        drawEnforcement()
        val oldImages = ArrayList(labelImages)
        labelImages.clear()
        if (planning && options.size > 1 && st != null) {
            labelGen++
            for ((i, o) in options.withIndex()) {
                val name = "rl-$labelGen-$i"
                try {
                    st.addImage(name, Icons.routeLabel(this, formatDuration(o.route.seconds), o.lights?.size, o.cams.size, i == chosen))
                    labelImages.add(name)
                    features.put(feature(o.labelAt[0], o.labelAt[1], JSONObject()
                        .put("kind", "label").put("img", name).put("i", i).put("order", if (i == chosen) 1 else 0)))
                } catch (e: Exception) {
                    Log.w(TAG, "route label: $e")
                }
            }
        }
        if (routeOn) {
            routeFrom?.let { e -> resolve(e)?.let { features.put(feature(it[1], it[0], JSONObject().put("kind", "a"))) } }
            routeTo?.let { e -> resolve(e)?.let { features.put(feature(it[1], it[0], JSONObject().put("kind", "b"))) } }
        }
        setSource("route", collection(features))
        val shown: Any? = if (planning) options else route
        if (shown !== jamRoutes) {
            jamRoutes = shown
            scheduleJams(1200L)
        }
        drawJams()
        if (st != null) {
            for (name in oldImages) {
                try {
                    st.removeImage(name)
                } catch (e: Exception) {
                }
            }
        }
    }

    /** Show all the offered routes at once. */
    private fun fitRoutes() {
        val m = map ?: return
        val b = LatLngBounds.Builder()
        var points = 0
        for (o in options) {
            var i = 0
            while (i + 1 < o.route.coords.size) {
                b.include(LatLng(o.route.coords[i + 1], o.route.coords[i]))
                points++
                i += 2
            }
        }
        if (points < 2) return
        try {
            val side = dp(48)
            val top = topPanel.bottom + dp(28)
            val bottom = (if (routeCard.height > 0) routeCard.height else dp(250)) + dp(56)
            // room at the sides and above for the time bubbles of the routes, clear of the buttons on the right
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 0.0, 0.0, side + dp(16), top + dp(34), side + dp(70), bottom), 900)
        } catch (e: Exception) {
            Log.w(TAG, "fit route: $e")
        }
    }

    // ----------------------------------------------------------------- trip

    /** "Поехали": drive the chosen route from where the phone is. */
    private fun startTrip() {
        if (planItems.isNotEmpty()) closePlan()
        if (routeTo == null) return
        tripPending = true
        val from = routeFrom
        if (!replaying && (from == null || !from.isMe)) {
            // a trip starts where the phone is, whatever point A was used for planning
            routeFrom = Endpoint(getString(R.string.route_me), 0.0, 0.0, true)
            requestRoute()
            return
        }
        if (route != null) beginTrip() else requestRoute()
    }

    private fun beginTrip() {
        val r = route ?: return
        tripPending = false
        rememberTrip()
        options = options.filter { it.route === r }
        chosen = 0
        val made = Trip(r, routeLights)
        trip = made
        stopGlide()
        shownAlong = 0.0
        shownBearing = made.pointAt(0.0)[2]
        restFrom = HEAD_M
        setSource("routehead", collection(JSONArray().put(lineFeature(made.slice(0.0, min(HEAD_M, made.total)), JSONObject()))))
        tripFollow = true
        trail.clear()
        if (routeMode == "auto") {
            drive.setRoute(r.coords)
            askLimits(r)
        } else {
            drive.setRoute(null)
            showDrive(null)
        }
        if (selected != null) hidePlace()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateBottom()
        drawRoute()
        Log.i(TAG, String.format(Locale.ROOT, "trip started: %.1f km, %d lights", r.meters / 1000.0, routeLights?.size ?: -1))
        if (replaying) {
            replayAlong = 0.0
            ui.postDelayed({ replayStep() }, 800)
        } else {
            tracker.start()
            tracker.last?.let { onTripFix(it) }
        }
    }

    private fun endTrip() {
        if (trip == null && !tripPending) return
        trip = null
        tripPending = false
        replaying = false
        stopGlide()
        restFrom = 0.0
        setSource("routehead", EMPTY_FC)
        drive.setRoute(null)
        showDrive(null)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateBottom()
        resetPadding()
        drawRoute()
        tracker.last?.let { drawMe(it) }
        Log.i(TAG, "trip ended")
        if (appUpdateAfterTrip) {
            appUpdateAfterTrip = false
            ui.postDelayed({ offerAppUpdate() }, 3000)
        }
    }

    /** A position fix during a trip: progress, the next manoeuvre, the camera, leaving the route. */
    private fun onTripFix(l: Location) {
        val t = trip ?: return
        val st = t.update(l.latitude, l.longitude, l.accuracy.toDouble())
        if (routeMode == "auto") {
            showDrive(drive.onFix(l.latitude, l.longitude, if (l.hasSpeed()) l.speed else 0f, st.bearing, if (st.lost) null else t.along))
        }
        val next = st.next
        if (next != null) {
            tripDistance.text = Geo.formatDistance(st.toNext)
            tripInstruction.text = next.text
            showLanes(if (st.toNext < 700.0) next.lanes else null)
            val arrive = next.type in 4..6
            tripArrow.setImageBitmap(Icons.turnArrow(this, turnOf(next.type), arrive))
        } else {
            tripDistance.text = Geo.formatDistance(st.leftMeters)
            tripInstruction.text = getString(R.string.trip_finish_line)
            showLanes(null)
            tripArrow.setImageBitmap(Icons.turnArrow(this, 0, true))
        }
        tripLeft.text = formatDuration(st.leftSeconds) + " · " + Geo.formatDistance(st.leftMeters)
        val eta = android.text.format.DateFormat.getTimeFormat(this)
            .format(Date(System.currentTimeMillis() + (st.leftSeconds * 1000).toLong()))
        val counts = listOfNotNull(
            st.lightsLeft?.let { getString(R.string.trip_lights_left, it) },
            if (routeCams.isEmpty()) null else getString(R.string.trip_cams_left, routeCams.count { it.along > t.along + 5.0 }),
        )
        tripEta.text = getString(R.string.trip_eta, eta) + when (counts.size) {
            0 -> ""
            1 -> " · " + counts[0]
            else -> "\n" + counts.joinToString(" · ")
        }

        // on the route the marker rides the line, gliding from fix to fix; off it, it shows where the phone really is
        val heading = if (l.hasBearing() && l.speed > 1.5f) l.bearing.toDouble() else st.bearing
        val lat = if (st.lost) l.latitude else st.lat
        val lon = if (st.lost) l.longitude else st.lon
        if (!st.lost) {
            glideTo(t.along, if (l.hasSpeed()) l.speed else 0f)
        } else {
            stopGlide()
            setSource("me", collection(JSONArray().put(feature(lon, lat, JSONObject().put("kind", "nav").put("brg", heading)))))
        }
        if (tripFollow && st.lost) {
            val m = map
            if (m != null) {
                // the marker in the lower part of the room between the banner and the card
                m.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder().target(LatLng(lat, lon)).zoom(16.6).tilt(tripTilt(m)).bearing(heading)
                            .padding(followPadding(true)).build(),
                    ),
                    1000,
                )
            }
        }
        if (st.arrived) {
            Log.i(TAG, "trip: arrived")
            arrive()
            endTrip()
            clearRoute()
        } else if (st.lost && !replaying && SystemClock.elapsedRealtime() - lastRerouteAt > 8000L) {
            lastRerouteAt = SystemClock.elapsedRealtime()
            Log.i(TAG, "trip: off the route, building it again")
            toast(R.string.trip_rerouting)
            routeFrom = Endpoint(getString(R.string.route_me), 0.0, 0.0, true)
            tripPending = true
            requestRoute()
        }
    }

    /** Valhalla's manoeuvre type as a change of direction in degrees, for the arrow. */
    private fun turnOf(type: Int): Int = when (type) {
        9, 18, 20, 23, 37 -> 45        // slight right, ramp / exit / keep / merge right
        10, 26, 27 -> 90               // right; roundabouts are driven to the right
        11 -> 135
        12 -> 155                      // U-turn
        13 -> -155
        14 -> -135
        15 -> -90
        16, 19, 21, 24, 38 -> -45      // slight left, ramp / exit / keep / merge left
        else -> 0
    }

    /** Test aid: drive the trip by itself, a stretch of the route every moment. */
    private fun replayStep() {
        val t = trip ?: return
        if (!replaying) return
        replayAlong += 170.0
        val p = t.pointAt(replayAlong)
        val l = Location("replay")
        l.latitude = p[0]
        l.longitude = p[1]
        l.bearing = p[2].toFloat()
        l.speed = replaySpeed
        l.accuracy = 5f
        l.time = System.currentTimeMillis()
        onTripFix(l)
        if (trip != null) ui.postDelayed({ replayStep() }, 800)
    }

    private fun showSteps() {
        val r = route ?: return
        val items = r.steps.map { if (it.meters >= 15) it.text + " — " + Geo.formatDistance(it.meters) else it.text }
        AlertDialog.Builder(this)
            .setTitle(R.string.route_steps_title)
            .setItems(items.toTypedArray(), null)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun formatDuration(seconds: Double): String {
        val minutes = max(1, ((seconds + 30) / 60).toInt())
        return if (minutes >= 60) getString(R.string.hours_min, minutes / 60, minutes % 60) else getString(R.string.only_min, minutes)
    }

    /** A route from "my location" needs a fix: ask for one without moving the map. */
    private fun locateForRoute() {
        if (!tracker.hasPermission()) {
            if (!askedLocationForRoute) {
                askedLocationForRoute = true
                permissionLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                )
            }
            return
        }
        if (!tracker.isLocationEnabled()) {
            toast(R.string.location_off)
            return
        }
        tracker.start()
    }

    private fun setTextOrGone(view: TextView, text: String) {
        view.text = text
        view.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    // -------------------------------------------------------------- buttons

    private fun setupButtons() {
        findViewById<View>(R.id.placeClose).setOnClickListener { hidePlace() }
        btnCall.setOnClickListener {
            val p = selected ?: return@setOnClickListener
            open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + p.phone.replace(" ", ""))), R.string.no_dialer)
        }
        btnSite.setOnClickListener {
            val p = selected ?: return@setOnClickListener
            open(Intent(Intent.ACTION_VIEW, Uri.parse(p.web)), R.string.no_browser)
        }
        findViewById<View>(R.id.btnRouteTo).setOnClickListener {
            selected?.let { setRouteEnd(it, isDestination = true) }
        }
        findViewById<View>(R.id.btnRouteFrom).setOnClickListener {
            selected?.let { setRouteEnd(it, isDestination = false) }
        }
        placeEntrance.setOnClickListener { focusEntrance() }
        placeImage.setOnClickListener { selected?.takeIf { it.image.isNotEmpty() }?.let { loadPicture(it) } }
        updateTrafficButton()
        btnTraffic.setOnClickListener {
            trafficOn = !trafficOn
            getSharedPreferences("pointb", Context.MODE_PRIVATE).edit().putBoolean("traffic_on", trafficOn).apply()
            updateTrafficButton()
            if (trafficOn) {
                refreshTraffic(announce = true)
            } else {
                ui.removeCallbacks(trafficRunnable)
                drawTraffic()
                toast(R.string.traffic_off)
            }
        }
        findViewById<View>(R.id.routeClose).setOnClickListener { clearRoute() }
        findViewById<View>(R.id.routeSwap).setOnClickListener {
            val a = routeFrom
            routeFrom = routeTo
            routeTo = a
            requestRoute()
        }
        routeSteps.setOnClickListener { showSteps() }
        findViewById<View>(R.id.btnGo).setOnClickListener { startTrip() }
        findViewById<View>(R.id.tripStop).setOnClickListener { endTrip() }
        btnTraffic.setOnLongClickListener {
            showKeyDialog()
            true
        }
        // traffic flow has a button of its own: a tap shows or hides it, a long press opens the keys
        updateFlowButton()
        btnFlow.setOnClickListener {
            if (tomtomKey.isEmpty()) {
                toast(R.string.tomtom_need)
                showKeyDialog()
                return@setOnClickListener
            }
            flowOn = !flowOn
            getSharedPreferences("pointb", Context.MODE_PRIVATE).edit().putBoolean("flow_on", flowOn).apply()
            updateFlowButton()
            applyFlow()
            toast(if (flowOn) R.string.flow_on else R.string.flow_off)
        }
        btnFlow.setOnLongClickListener {
            showKeyDialog()
            true
        }
        routeModes.check(R.id.modeCar)
        routeModes.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (isChecked) {
                routeMode = when (checkedId) {
                    R.id.modeWalk -> "pedestrian"
                    R.id.modeBike -> "bicycle"
                    else -> "auto"
                }
                if (routeOn) requestRoute()
            }
        }
        btn3d.setOnClickListener {
            val m = map ?: return@setOnClickListener
            val flat = m.cameraPosition.tilt < FLAT_TILT
            if (flat) applyBuildingMode(false)
            if (trip != null) {
                // the choice made on the way stays for this trip and the next ones
                settings.tripFlat = !flat
                Log.i(TAG, "trip camera: " + (if (settings.tripFlat) "flat" else "tilted") + " by the 2D/3D button")
            }
            m.animateCamera(CameraUpdateFactory.tiltTo(if (flat) TILT_3D else 0.0), 500)
        }
        findViewById<View>(R.id.btnLocate).setOnClickListener {
            if (trip != null) {
                // back to following the car
                tripFollow = true
                tracker.last?.let { if (!replaying) onTripFix(it) }
            } else {
                locate()
            }
        }
        findViewById<View>(R.id.attribution).setOnClickListener { showAbout() }
        findViewById<View>(R.id.btnSettings).setOnClickListener { showSettings() }
        setupRetry.setOnClickListener { installPack(null) }
    }

    private fun update3dLabel() {
        val m = map ?: return
        // The button shows what a tap will switch to.
        btn3d.text = if (m.cameraPosition.tilt < FLAT_TILT) "3D" else "2D"
    }

    private fun open(intent: Intent, failText: Int) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(failText)
        }
    }

    private fun showAbout() {
        val d = db
        val text = getString(
            R.string.about_text,
            BuildConfig.VERSION_NAME,
            info?.version ?: "—",
            d?.meta?.get("poi_count") ?: "—",
            d?.meta?.get("addr_count") ?: "—",
        )
        AlertDialog.Builder(dialogContext())
            .setTitle(R.string.about_title)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .setNeutralButton(R.string.keys_button) { _, _ -> showKeyDialog() }
            .setNegativeButton(R.string.app_update_check) { _, _ -> checkForAppUpdate(force = true) }
            .show()
    }

    // ------------------------------------------------------------------ updates of the app

    /** Asks GitHub for a newer version, at most twice a day unless [force]d. */
    private fun checkForAppUpdate(force: Boolean = false, pretend: String? = null) {
        val prefs = getSharedPreferences("pointb", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force && now - prefs.getLong("app_update_checked", 0L) < 12 * 3600_000L) return
        net.execute {
            try {
                val r = appUpdate.newer(pretend ?: BuildConfig.VERSION_NAME)
                prefs.edit().putLong("app_update_checked", now).apply()
                Log.i(TAG, if (r == null) "app update: none" else "app update: " + r.version + " available, " + mb(r.size) + " MB")
                ui.post {
                    if (isFinishing || isDestroyed) return@post
                    appRelease = r
                    when {
                        r != null -> if (force) showAppUpdate() else offerAppUpdate()
                        force -> toast(R.string.app_update_latest)
                    }
                }
            } catch (e: Exception) {
                Log.i(TAG, "app update: check failed: $e")
                if (force) ui.post { if (!isDestroyed) toast(getString(R.string.app_update_failed, e.message ?: "")) }
            }
        }
    }

    /** A short note that a new version is out; during a trip it waits for the trip's end. */
    private fun offerAppUpdate() {
        val r = appRelease ?: return
        if (trip != null) {
            appUpdateAfterTrip = true
            return
        }
        Snackbar.make(findViewById<View>(R.id.root), getString(R.string.app_update_available, r.version), 15_000)
            .setAction(R.string.app_update_more) { showAppUpdate() }
            .show()
    }

    private fun showAppUpdate() {
        val r = appRelease ?: return
        // the release notes hold a part for every language of the app
        val notes = Lang.notes(r.notes, Lang.code(this)).ifEmpty { getString(R.string.app_update_no_notes) }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.app_update_title, r.version))
            .setMessage(notes + "\n\n" + getString(R.string.app_update_size, mb(r.size)))
            .setPositiveButton(R.string.app_update_install) { _, _ -> startAppUpdate() }
            .setNegativeButton(R.string.app_update_later, null)
            .show()
    }

    /** Downloads the new version, checks it and hands it to Android's installer. */
    private fun startAppUpdate() {
        val r = appRelease ?: return
        if (appUpdateRunning) return
        if (!appUpdate.allowed()) {
            // Android lets an app install updates only once the user has allowed it
            Log.i(TAG, "app update: asking to allow installing apps")
            appUpdateAllowAsked = true
            toast(R.string.app_update_allow)
            try {
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                Log.w(TAG, "app update: no settings screen: $e")
            }
            return
        }
        appUpdateRunning = true
        val bar = Snackbar.make(findViewById<View>(R.id.root), getString(R.string.app_update_downloading, 0), Snackbar.LENGTH_INDEFINITE)
        bar.show()
        var shown = -1
        net.execute {
            try {
                val apk = appUpdate.download(r) { got ->
                    val pct = if (r.size > 0) (got * 100 / r.size).toInt() else 0
                    if (pct != shown) {
                        shown = pct
                        ui.post { bar.setText(getString(R.string.app_update_downloading, pct)) }
                    }
                }
                val wrong = appUpdate.verify(apk, r.version)
                if (wrong != null) {
                    apk.delete()
                    throw IOException(wrong)
                }
                Log.i(TAG, "app update: downloaded " + r.version + ", " + mb(apk.length()) + " MB, checked")
                appUpdate.install(apk)
                ui.post { bar.dismiss() }
            } catch (e: Exception) {
                Log.w(TAG, "app update: failed: $e")
                ui.post {
                    bar.dismiss()
                    if (!isDestroyed) toast(getString(R.string.app_update_failed, e.message ?: ""))
                }
            } finally {
                appUpdateRunning = false
            }
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    resultsCard.visibility == View.VISIBLE -> hideResults()
                    placeCard.visibility == View.VISIBLE -> hidePlace()
                    trip != null -> endTrip()
                    routeOn -> clearRoute()
                    foundPlaces.isNotEmpty() -> {
                        clearFound()
                        emptySearchBox()
                    }
                    searchInput.text.isNotEmpty() -> emptySearchBox()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                        isEnabled = true
                    }
                }
            }
        })
    }

    // ------------------------------------------------------------- location

    private fun locate() {
        if (!tracker.hasPermission()) {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
            )
            return
        }
        startLocating()
    }

    private fun startLocating() {
        if (!tracker.isLocationEnabled()) {
            toast(R.string.location_off)
            return
        }
        tracker.start()
        val l = tracker.last
        if (l != null) {
            moveTo(l)
        } else {
            followOnFirstFix = true
            toast(R.string.location_wait)
        }
    }

    private fun onLocation(l: Location) {
        if (trip != null) {
            if (!replaying) onTripFix(l)
        } else {
            driftTo(l)
            freeDrive(l)
        }
        if (followOnFirstFix) {
            followOnFirstFix = false
            if (trip == null) moveTo(l)
        }
        if (routeOn && routeWaitsForFix) requestRoute()
        if (rowsWaitForFix) {
            // the list on the screen was made before the phone knew where it is: now with distances
            rowsWaitForFix = false
            if (category == null && resultsCard.visibility == View.VISIBLE && searchInput.text.trim().length >= 2) {
                Log.i(TAG, "search: the list is made again with distances from the first fix")
                runSearch(pickFirst = false)
            }
        }
    }

    /** The position as a dot with its accuracy circle. */
    private fun drawMe(l: Location, lat: Double = l.latitude, lon: Double = l.longitude) {
        val ring = JSONArray()
        for (pt in Geo.circle(lat, lon, max(l.accuracy.toDouble(), 5.0))) {
            ring.put(JSONArray().put(pt[0]).put(pt[1]))
        }
        val acc = JSONObject().put("type", "Feature")
            .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(ring)))
            .put("properties", JSONObject().put("kind", "accuracy"))
        val dot = feature(lon, lat, JSONObject().put("kind", "dot"))
        setSource("me", collection(JSONArray().put(acc).put(dot)))
    }

    private fun moveTo(l: Location) {
        val m = map ?: return
        val cur = m.cameraPosition
        // the middle of what is left of the map under the search bar, whatever the size of the window
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(l.latitude, l.longitude))
                    .zoom(max(cur.zoom, 16.0)).tilt(cur.tilt).bearing(cur.bearing).padding(followPadding(false)).build(),
            ),
            800,
        )
        paddingSet = true
        // and then the map goes along with the dot
        freeFollow = true
        followAt = null
        followAfter = SystemClock.elapsedRealtime() + 850L
        Log.i(TAG, "locate: following, padding " + followPadding(false).joinToString(",") { it.toInt().toString() } + " of " + mapView.width + "x" + mapView.height)
    }

    /**
     * Padding of the camera, in pixels, that puts the followed point where it should be on
     * the screen: in a trip low in the room between the banner and the card, otherwise in the
     * middle of the map under the search bar. It is worked out from where the panels are, so
     * a window of any size - half of a split screen too - keeps the point in sight.
     */
    private fun followPadding(trip: Boolean): DoubleArray {
        val h = mapView.height.toDouble()
        if (h <= 0.0) return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        val origin = IntArray(2)
        mapView.getLocationInWindow(origin)
        fun bottomOf(v: View): Double {
            if (v.visibility != View.VISIBLE || v.height == 0) return 0.0
            val a = IntArray(2)
            v.getLocationInWindow(a)
            return (a[1] - origin[1] + v.height).toDouble().coerceIn(0.0, h * 0.6)
        }
        fun topOf(v: View): Double {
            if (v.visibility != View.VISIBLE || v.height == 0) return h
            val a = IntArray(2)
            v.getLocationInWindow(a)
            return (a[1] - origin[1]).toDouble().coerceIn(h * 0.4, h)
        }
        if (trip) {
            val top = bottomOf(tripTop)
            val bottom = topOf(tripBottom)
            val y = top + (bottom - top) * 0.74
            return if (y * 2 >= h) doubleArrayOf(0.0, y * 2 - h, 0.0, 0.0) else doubleArrayOf(0.0, 0.0, 0.0, h - y * 2)
        }
        val top = if (topPanel.visibility != View.VISIBLE) 0.0 else max(bottomOf(chipsScroll), bottomOf(findViewById(R.id.searchCard)))
        return doubleArrayOf(0.0, top, 0.0, 0.0)
    }

    /** After a trip, or once the screen is laid out: the middle of the map is under the search bar again. */
    private fun resetPadding() {
        mapView.post {
            val m = map ?: return@post
            if (trip != null) return@post
            m.moveCamera(CameraUpdateFactory.paddingTo(followPadding(false)))
            paddingSet = true
        }
    }

    // ---------------------------------------------------------------- misc

    /**
     * Launch extras, used by the automated smoke test and handy from adb:
     *   --es q "text"            put text into the search box
     *   --ez pick true           ...and open the first result
     *   --es cam "lat,lon,zoom,tilt"   jump the camera
     *   --es chip "fuel"         press a category button (by its icon group)
     *   --es pin "lat,lon"       long-press a point
     *   --es route "lat,lon;lat,lon;auto|pedestrian|bicycle"   route between two points
     *   --es demo entrance       select a well-known place with a mapped entrance near the map centre
     *   --es demo camera         open the traffic camera nearest to the map centre
     *   --es demo incident       open the first current incident, if there is one
     *   --es demo alternative    switch to the next offered route
     *   --es demo trip           start a trip on the built route and drive it by itself
     *   --es demo endtrip        end the trip
     *   --es key511 K --es base511 URL   read 511 Alberta data from another address (not saved)
     */
    private fun handleIntent(intent: Intent) {
        val cam = intent.getStringExtra("cam")
        if (cam != null) {
            val parts = cam.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            if (parts.size >= 3) {
                map?.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(parts[0], parts[1])).zoom(parts[2])
                    .tilt(if (parts.size >= 4) parts[3] else 0.0).bearing(0.0).build()
            }
        }
        // (for the automated test) another language; the screen is made again in it
        // test aid: another area of the map, downloaded without the question
        intent.getStringExtra("area")?.let { area ->
            if (area == "delete") deleteAlberta() else if (area == DataPack.CALGARY || area == DataPack.ALBERTA) chooseArea(area, ask = false)
        }
        intent.getStringExtra("lang")?.let { code ->
            if (code != settings.language && Lang.ALL.any { it.first == code }) {
                settings.language = code
                settings.voiceName = ""
                changeLanguage(reopen = false)
                return
            }
        }
        intent.getStringExtra("chip")?.let { id -> chipDefs.firstOrNull { it.icon == id }?.let { runCategory(it) } }
        intent.getStringExtra("pin")?.let { text ->
            val ll = text.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            if (ll.size == 2) onMapLongPress(LatLng(ll[0], ll[1]))
        }
        intent.getStringExtra("route")?.let { text ->
            val parts = text.split(";")
            val a = parts.getOrNull(0)?.split(",")?.mapNotNull { it.trim().toDoubleOrNull() }
            val b = parts.getOrNull(1)?.split(",")?.mapNotNull { it.trim().toDoubleOrNull() }
            if (a != null && b != null && a.size == 2 && b.size == 2) {
                when (parts.getOrNull(2)?.trim()) {
                    "pedestrian" -> routeModes.check(R.id.modeWalk)
                    "bicycle" -> routeModes.check(R.id.modeBike)
                    else -> routeModes.check(R.id.modeCar)
                }
                selected = null
                routeFrom = Endpoint("A", a[0], a[1], false)
                routeTo = Endpoint("B", b[0], b[1], false, remembered = false)
                routeOn = true
                hidePlace()
                requestRoute()
            }
        }
        // the tests: the live feeds of public transport from an address of their own, made for a known moment
        intent.getStringExtra("transitfeeds")?.let {
            Transit.testBase = it.ifEmpty { null }
            transitFeedTime = intent.getLongExtra("transittime", 0L)
            Log.i(TAG, "transit: live data from " + (Transit.testBase ?: "the city") + ", made for " + transitFeedTime)
        }
        // the tests: traffic data for the routes from an address of their own
        intent.getStringExtra("flowtiles")?.let {
            TrafficFlow.testTiles = it.ifEmpty { null }
            jamDemo = null
            routeTraffic.forget()
            Log.i(TAG, "route jams: traffic data from " + (TrafficFlow.testTiles ?: "TomTom"))
            if (route != null || options.isNotEmpty()) scheduleJams(300L)
        }
        val testKey = intent.getStringExtra("key511")
        val testBase = intent.getStringExtra("base511")
        if (!testKey.isNullOrEmpty() && !testBase.isNullOrEmpty()) {
            key511 = testKey
            base511 = testBase
            refreshTraffic(announce = false)
        }
        intent.getStringExtra("theme")?.let {
            settings.theme = it
            watchTheme()
        }
        if (intent.hasExtra("speed")) replaySpeed = intent.getFloatExtra("speed", 15f)
        intent.getStringExtra("layers")?.let {
            settings.poiGroups = it.split(",").map { g -> g.trim() }.filter { g -> g.isNotEmpty() }.toSet()
            refreshPois()
        }
        intent.getStringExtra("sat")?.let { if ((it == "on") != settings.satellite) toggleSatellite() }
        when (intent.getStringExtra("demo")) {
            "settings" -> showSettings()
            "tapcentre" -> map?.let { onMapTap(it.cameraPosition.target ?: LatLng(START_LAT, START_LON)) }
            "fav" -> toggleFavorite()
            "favlist" -> showFavorites()
            "orgs" -> showOrgs()
            "voice" -> voiceHost.downloadVoice({ _, _ -> }, { error ->
                Log.i(TAG, "voice download: " + (error ?: "ok"))
                if (error == null) assistant.say("Через четыреста метров камера на вашем направлении. Она следит за скоростью.", force = true)
            })
            "showall" -> showAllFound()
            // a camera warning in the app's language, the way the "try the voice" button says it
            "saysample" -> {
                Log.i(TAG, "voice sample (" + assistant.lang + "): " + assistant.sample())
                assistant.say(assistant.sample(), force = true)
            }
            // road works off and on again
            "works" -> {
                settings.roadWorks = !settings.roadWorks
                drawTraffic()
                Log.i(TAG, "road works: " + (if (settings.roadWorks) "shown" else "hidden") + ", " + roadWorkCards.size + " drawn")
            }
            // updates of the app: as if this were an old version, then the download and the installer
            "updatecheck" -> checkForAppUpdate(force = true, pretend = "0.1.0")
            "updateget" -> startAppUpdate()
            // the recorded voice: a real warning, then one in two parts with a signal before it
            "sayrec" -> {
                assistant.say("Камера на шестьдесят, четыреста метров, направлена в спину.", force = true)
                ui.postDelayed({
                    assistant.alarm()
                    assistant.say("Вы едете быстрее разрешённого. Впереди камера, ограничение восемьдесят.", force = true)
                }, 6000)
            }
            // TomTom: the key check with a key that is not valid, then the flow layer with it
            "keycheck" -> saveTomTom("pointb-smoke-test-key")
            "flowtest" -> {
                tomtomKey = "pointb-smoke-test-key"
                TrafficFlow.key = tomtomKey
                flowOn = true
                updateFlowButton()
                applyFlow()
            }
            "noroute" -> clearRoute()
            "history" -> showHistory()
            // the tests: a route to the place of the open card; a tap on the second line of the history
            "routehere" -> selected?.let { setRouteEnd(it, isDestination = true) }
            "historygo" -> history.all().getOrNull(1)?.let { if (showHistory()) rowTapped(it) }
            "nextday" -> {
                historyDayShift += 1L
            }
            "zoomtest" -> zoomTest()
            "credits" -> showAttribution()
            // public transport: the live data on; the card of the stop nearest to the middle of the map; the card of a bus
            "transiton" -> {
                settings.transitLive = true
                transitChanged()
            }
            "transitoff" -> {
                settings.transitLive = false
                transitChanged()
            }
            "stop" -> {
                val c = map?.cameraPosition?.target
                val d = db
                if (c != null && d != null) dbExec.execute {
                    val s = try {
                        d.transitStopNear(c.latitude, c.longitude)
                    } catch (e: Exception) {
                        null
                    }
                    ui.post { if (s != null) showStop(s) else Log.i(TAG, "transit: no stop near the middle of the map") }
                }
            }
            "bus" -> busesDrawn.firstOrNull()?.let { showBus(it) } ?: Log.i(TAG, "transit: no bus on the map to show")
            // traffic made up along the route: a jam, a standstill, and the opposite roadway that must not count
            "jamtest" -> route?.let { r ->
                val line = RouteJams(r.coords)
                val back = r.coords.toList().chunked(2).reversed().flatten().toDoubleArray()
                jamDemo = listOf(
                    RouteJams.Flow(line.slice(line.total * 0.20, line.total * 0.35), 0.6, false),
                    RouteJams.Flow(line.slice(line.total * 0.35, line.total * 0.45), 0.3, false),
                    RouteJams.Flow(line.slice(line.total * 0.70, line.total * 0.74), 0.1, false),
                    RouteJams.Flow(back, 0.05, false),
                )
                lookForJams()
            }
            "arrive" -> arrive()
            "drive" -> startFreeReplay()
            "alternative" -> if (options.size > 1) choose((chosen + 1) % options.size) else Log.i(TAG, "no alternative routes")
            "trip" -> {
                replaying = true
                startTrip()
            }
            "endtrip" -> endTrip()
            "sethome" -> if (selected != null && !favorites.isHome(selected!!)) toggleHome()
            "home" -> goHome()
            "locate" -> locate()
            "plan" -> openPlan()
            "floorup" -> {
                val levels = planItems.filter { it.kind != "wall" }.flatMap { it.levels }.distinct().sortedDescending()
                levels.filter { it > planLevel }.minOrNull()?.let {
                    planLevel = it
                    buildFloors(levels)
                    drawPlan()
                }
            }
            "planclose" -> if (planItems.isNotEmpty()) closePlan()
            // the look of the lanes row, whatever the road of the test has painted on it
            "lanes" -> showLanes(listOf(
                Router.Lane(Router.LEFT, 0, false), Router.Lane(Router.THROUGH, 0, false),
                Router.Lane(Router.THROUGH or Router.RIGHT, Router.RIGHT, false), Router.Lane(Router.RIGHT, Router.RIGHT, true),
            ), hold = true)
        }
        if (intent.getStringExtra("demo") == "camera") {
            val c = map?.cameraPosition?.target
            val cam = if (c == null) null else cameras.minByOrNull { Geo.distanceM(c.latitude, c.longitude, it.lat, it.lon) }
            if (cam != null) showPlace(cameraPlace(cam), moveCamera = true) else Log.i(TAG, "camera demo: the camera list is not loaded")
        }
        if (intent.getStringExtra("demo") == "incident") {
            val x = incidents.firstOrNull()
            if (x != null) showPlace(incidentPlace(x), moveCamera = true) else Log.i(TAG, "incident demo: no incidents right now")
        }
        if (intent.getStringExtra("demo") == "entrance") {
            val d = db
            val c = map?.cameraPosition?.target
            if (d != null && c != null) {
                dbExec.execute {
                    val p = try {
                        d.withEntranceNear(c.latitude, c.longitude)
                    } catch (e: Exception) {
                        null
                    }
                    ui.post {
                        if (p != null) showPlace(p, moveCamera = true) else Log.i(TAG, "entrance demo: no place with an entrance nearby")
                    }
                }
            }
        }
        val q = intent.getStringExtra("q")
        if (!q.isNullOrEmpty()) {
            suppressSearch = true
            searchInput.setText(q)
            searchInput.setSelection(q.length)
            suppressSearch = false
            ui.removeCallbacks(searchRunnable)
            runSearch(pickFirst = intent.getBooleanExtra("pick", false))
        }
    }

    // ------------------------------------------- everything a search found

    /** "Show all on the map": every place of the data pack that the typed name finds. */
    private fun showAllFound() {
        val d = db ?: return
        val q = searchInput.text.toString().trim()
        hideKeyboard()
        hideResults()
        dbExec.execute {
            val list = try {
                d.allByName(q, FOUND_MAX)
            } catch (e: Exception) {
                Log.w(TAG, "show all: $e")
                emptyList()
            }
            ui.post {
                foundPlaces = list
                hidePlace()
                drawFound()
                Log.i(TAG, "show all '" + q + "': " + list.size + " places on the map")
                if (list.size == 1) {
                    showPlace(list[0], moveCamera = true)
                } else if (list.isNotEmpty()) {
                    toast(getString(R.string.found_shown, list.size))
                    val b = LatLngBounds.Builder()
                    for (p in list) b.include(LatLng(p.lat, p.lon))
                    try {
                        map?.animateCamera(
                            CameraUpdateFactory.newLatLngBounds(b.build(), 0.0, 0.0, dp(48), topPanel.bottom + dp(28), dp(72), dp(72)),
                            900,
                        )
                    } catch (e: Exception) {
                        Log.w(TAG, "fit found: $e")
                    }
                }
            }
        }
    }

    private fun clearFound() {
        category = null
        if (foundPlaces.isEmpty()) return
        foundPlaces = emptyList()
        drawFound()
    }

    private fun drawFound() {
        val features = JSONArray()
        for (p in foundPlaces) features.put(feature(p.lon, p.lat, JSONObject().put("id", p.id).put("name", mapLabel(p.name))))
        setSource("found", collection(features))
    }

    // ------------------------------------------------------- house numbers

    /** House numbers of the visible streets, from the address database of the data pack. */
    private fun refreshHouseNumbers() {
        val m = map ?: return
        val d = db ?: return
        if (style == null) return
        val gen = ++hnumGen
        val c = m.cameraPosition.target
        if (c == null || m.cameraPosition.zoom < 16.2) {
            if (hnumShown) setSource("hnum", EMPTY_FC)
            hnumShown = false
            return
        }
        val box = try {
            m.projection.visibleRegion.latLngBounds
        } catch (e: Exception) {
            return
        }
        // a tilted camera sees far: keep to the neighbourhood of the centre
        val south = max(box.latitudeSouth, c.latitude - 0.012)
        val north = min(box.latitudeNorth, c.latitude + 0.012)
        val west = max(box.longitudeWest, c.longitude - 0.019)
        val east = min(box.longitudeEast, c.longitude + 0.019)
        dbExec.execute {
            try {
                val list = d.houseNumbers(south, west, north, east, 3000)
                val features = JSONArray()
                for (h in list) features.put(feature(h.second, h.first, JSONObject().put("n", h.third)))
                val json = collection(features)
                ui.post {
                    if (gen == hnumGen) {
                        setSource("hnum", json)
                        hnumShown = true
                        Log.i(TAG, "house numbers on the screen: " + list.size)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "house numbers: $e")
            }
        }
    }

    // -------------------------------------------------- enforcement cameras

    /** Enforcement cameras are shown only on the way: the ones the chosen route passes and is watched by. */
    private fun drawEnforcement() {
        val features = JSONArray()
        if (routeOn && route != null) {
            val passed = if (trip == null) -1.0 else shownAlong - 8.0
            for (a in routeCams) {
                if (a.along <= passed) continue
                val c = a.camera
                features.put(feature(c.lon, c.lat, JSONObject().put("e", enforcement.indexOf(c)).put("kind", if (c.kind == "red") "red" else "speed")))
            }
        }
        setSource("enf", collection(features))
    }

    private fun enforcementPlace(c: Enforcement.Camera): Place {
        val title = getString(
            when {
                c.red && c.speed -> R.string.enf_red_speed
                c.red -> R.string.enf_red
                else -> R.string.enf_speed
            },
        )
        val parts = ArrayList<String>()
        if (c.dir >= 0) {
            val side = intArrayOf(R.string.dir_n, R.string.dir_e, R.string.dir_s, R.string.dir_w)[Drive.quarter(c.dir)]
            parts.add(getString(R.string.enf_watches, getString(side)))
        }
        parts.add(getString(if (c.src == "cps") R.string.enf_source_cps else R.string.enf_source_osm))
        return Place(CAMERA_ID, true, title, "pin", parts.joinToString(" · "), c.name, "", "", "", c.lat, c.lon, 0)
    }

    /** At the end of the route: said aloud and shown. */
    private fun arrive() {
        toast(R.string.trip_arrived)
        if (settings.voiceOn) {
            assistant.chime()
            assistant.say(drive.arrivedPhrase())
        }
    }

    // ------------------------------------------------- speed and its limit

    /** The speed badge: the limit of the road as a sign, the speed under it (red when over). */
    /** The limit of the road and the speed of the car side by side in one card. */
    private fun showDrive(v: Drive.View?) {
        if (v == null) {
            speedBadge.visibility = View.GONE
            return
        }
        speedBadge.visibility = View.VISIBLE
        limitBox.visibility = if (v.limit > 0) View.VISIBLE else View.GONE
        limitSign.text = v.limit.toString()
        speedNow.text = v.speed.toString()
        val red = Color.parseColor("#E03131")
        val ink = if (Palette.dark) Color.WHITE else Color.parseColor("#1B1B1B")
        speedNow.setTextColor(if (v.over) red else ink)
        speedUnit.setTextColor(if (v.over) red else if (Palette.dark) Color.parseColor("#B8C0CC") else Color.parseColor("#5F6672"))
        val bg = GradientDrawable()
        bg.cornerRadius = dp(16).toFloat()
        bg.setColor(if (Palette.dark) Color.parseColor("#23272E") else Color.WHITE)
        bg.setStroke(dp(if (v.over) 3 else 1), if (v.over) red else Color.parseColor(if (Palette.dark) "#3A414C" else "#D5D9DF"))
        speedBadge.background = bg
    }

    /** The lanes before the next manoeuvre under its text, or none. */
    private fun showLanes(lanes: List<Router.Lane>?, hold: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (hold) lanesHeldUntil = now + 8000L else if (now < lanesHeldUntil) return
        if (lanes === lanesShown) return
        lanesShown = lanes
        if (lanes == null) {
            tripLanes.visibility = View.GONE
            return
        }
        tripLanes.setImageBitmap(Icons.lanes(this, lanes))
        tripLanes.visibility = View.VISIBLE
        Log.i(TAG, "lanes shown: " + lanes.size + ", to follow " + lanes.count { it.use != 0 })
    }

    private fun engineOrNull(): Router? {
        router?.let { return it }
        val pk = info ?: return null
        val graph = pk.routing ?: return null
        val config = pk.routingConfig ?: return null
        return Router(applicationContext, graph, config).also {
            it.language = Lang.routing(Lang.code(this))
            router = it
        }
    }

    /** The speed limits along the route of a trip; they arrive a moment after it starts. */
    private fun askLimits(r: Router.Route) {
        routeExec.execute {
            val list = try {
                engineOrNull()?.limits(r.coords) ?: emptyList()
            } catch (e: Throwable) {
                Log.w(TAG, "limits: $e")
                emptyList()
            }
            ui.post { if (trip?.route === r) drive.setLimits(list) }
        }
    }

    private val hideBadge = Runnable { if (trip == null) showDrive(null) }

    /** Driving without a route: cameras ahead, and the limit of the road the car is on. */
    private fun freeDrive(l: Location) {
        val now = SystemClock.elapsedRealtime()
        val moving = l.hasSpeed() && l.speed >= 4f && l.hasBearing()
        if (!moving) {
            // a stop at a light keeps the badge, with the speed of this moment; parking takes it away
            if (now - movedAt > 90_000L) {
                showDrive(null)
            } else if (speedBadge.visibility == View.VISIBLE) {
                val kmh = if (l.hasSpeed()) (l.speed * 3.6f).roundToInt() else 0
                // a receiver that stands still drifts by a step or two: that is not a speed
                showDrive(Drive.View(if (kmh < 4) 0 else kmh, drive.freeLimit, false, null, 0.0))
            }
            return
        }
        movedAt = now
        ui.removeCallbacks(hideBadge)
        ui.postDelayed(hideBadge, 95_000L)
        val last = trail.lastOrNull()
        if (last == null || Geo.distanceM(last[0], last[1], l.latitude, l.longitude) > 12.0) {
            trail.add(doubleArrayOf(l.latitude, l.longitude))
            if (trail.size > 6) trail.removeAt(0)
        }
        if (trail.size >= 3 && now - limitAskedAt > 3000L) {
            limitAskedAt = now
            val points = ArrayList(trail)
            routeExec.execute {
                val kmh = try {
                    engineOrNull()?.limitUnder(points) ?: 0
                } catch (e: Throwable) {
                    0
                }
                ui.post {
                    if (kmh != drive.freeLimit) Log.i(TAG, "free drive: the limit here is $kmh")
                    drive.freeLimit = kmh
                }
            }
        }
        showDrive(drive.onFix(l.latitude, l.longitude, l.speed, l.bearing.toDouble(), null))
    }

    /** Test aid: drive along the shown route as if there were no route at all. */
    private fun startFreeReplay() {
        val r = route ?: return
        val line = Trip(r, null)
        clearRoute()
        drive.setRoute(null)
        var at = 0.0
        val step = object : Runnable {
            override fun run() {
                at += 120.0
                if (at >= line.total || trip != null) {
                    Log.i(TAG, "free drive: done")
                    return
                }
                val p = line.pointAt(at)
                val l = Location("replay")
                l.latitude = p[0]
                l.longitude = p[1]
                l.bearing = p[2].toFloat()
                l.speed = replaySpeed
                l.accuracy = 5f
                l.time = System.currentTimeMillis()
                drawMe(l)
                moveTo(l)
                freeDrive(l)
                ui.postDelayed(this, 700)
            }
        }
        Log.i(TAG, String.format(Locale.ROOT, "free drive: %.1f km", line.total / 1000.0))
        ui.post(step)
    }

    // ------------------------------------------------------------ favourites

    /** The route home from where the user is, at once; or how to set the home when there is none. */
    private fun goHome() {
        val h = favorites.home
        if (h == null) {
            askHome()
            return
        }
        hideKeyboard()
        hideResults()
        clearRoute()
        if (selected != null) hidePlace()
        routeTo = Endpoint(getString(R.string.home_name), h.lat, h.lon, false, remembered = false)      // the home has its own button
        routeFrom = Endpoint(getString(R.string.route_me), 0.0, 0.0, true)
        routeOn = true
        Log.i(TAG, "home: route asked")
        requestRoute()
    }

    /** With no home: how to set one. With a home: the route there, or forget it. */
    private fun askHome() {
        val h = favorites.home
        val b = AlertDialog.Builder(dialogContext())
        if (h == null) {
            b.setTitle(R.string.home_none_title)
                .setMessage(R.string.home_none_text)
                .setPositiveButton(R.string.home_here) { _, _ -> homeHere() }
                .setNegativeButton(R.string.home_later, null)
        } else {
            val name = if (h.addr.isNotEmpty() && h.addr != h.name) h.name + ", " + h.addr else h.name
            b.setTitle(getString(R.string.home_change_title, name))
                .setMessage(R.string.home_none_text)
                .setPositiveButton(R.string.home_route) { _, _ -> goHome() }
                .setNegativeButton(R.string.home_forget) { _, _ ->
                    favorites.setHome(null)
                    selected?.let { placeHome.setImageBitmap(Art.home(this, false, 26f)) }
                    toast(getString(R.string.home_cleared))
                    Log.i(TAG, "home: forgotten")
                }
        }
        b.show()
    }

    /** The home is where the phone is now: the nearest address names it. */
    private fun homeHere() {
        val l = tracker.last
        if (l == null) {
            toast(getString(R.string.home_no_fix))
            locate()
            return
        }
        val d = db
        val lat = l.latitude
        val lon = l.longitude
        dbExec.execute {
            val near = try {
                d?.nearestAddress(lat, lon, 60.0)
            } catch (e: Exception) {
                null
            }
            ui.post {
                val p = Place(-2, true, near?.name ?: getString(R.string.home_name), "pin", "", near?.addr ?: "", "", "", "", lat, lon, 0)
                favorites.setHome(p)
                toast(getString(R.string.home_set))
                Log.i(TAG, "home: set where the phone is")
            }
        }
    }

    /** The shown place becomes the home, or stops being it. */
    private fun toggleHome() {
        val p = selected ?: return
        if (favorites.isHome(p)) {
            favorites.setHome(null)
            toast(getString(R.string.home_cleared))
        } else {
            favorites.setHome(p)
            toast(getString(R.string.home_set))
        }
        placeHome.setImageBitmap(Art.home(this, favorites.isHome(p), 26f))
        Log.i(TAG, "home: " + (if (favorites.home != null) "set" else "none"))
    }

    private fun toggleFavorite() {
        val p = selected ?: return
        val on = favorites.toggle(p)
        placeFav.text = if (on) "★" else "☆"
        drawFavorites()
        toast(getString(if (on) R.string.fav_added else R.string.fav_removed))
        Log.i(TAG, "favourites: " + favorites.all().size)
    }

    /** The marks of the user's own places on the map: the starred ones, and those visited often. */
    private fun drawFavorites() {
        val features = JSONArray()
        var often = 0
        // a place that has a star already keeps the star alone
        for ((i, p) in history.all().withIndex()) {
            if (!history.isOften(i) || favorites.has(p) || favorites.isHome(p)) continue
            features.put(feature(p.lon, p.lat, JSONObject().put("h", i)))
            often++
        }
        for ((i, p) in favorites.all().withIndex()) features.put(feature(p.lon, p.lat, JSONObject().put("f", i)))
        setSource("fav", collection(features))
        if (often != oftenShown) {
            oftenShown = often
            Log.i(TAG, "often: $often places visited often are marked on the map")
        }
    }

    private fun showFavorites() {
        val d = db ?: return
        val list = favorites.all()
        if (list.isEmpty()) {
            toast(getString(R.string.fav_empty))
            return
        }
        hideKeyboard()
        val gen = ++searchGen
        val me = tracker.last
        val c = map?.cameraPosition?.target
        val fromLat = me?.latitude ?: c?.latitude ?: START_LAT
        val fromLon = me?.longitude ?: c?.longitude ?: START_LON
        dbExec.execute {
            val rows = list.sortedBy { Geo.distanceM(fromLat, fromLon, it.lat, it.lon) }.map { toRow(it, d, fromLat, fromLon, me != null) }
            ui.post { showRows(gen, rows, pickFirst = false, title = getString(R.string.fav_title)) }
        }
    }

    // ------------------------------------------- organisations of a building

    /** Looks up who else is in the building of the shown place and offers the list in its card. */
    private fun findOrgs(p: Place) {
        orgsHere = emptyList()
        placeOrgs.visibility = View.GONE
        val d = db ?: return
        if (p.id == INCIDENT_ID || p.id == CAMERA_ID) return
        if (p.id == BUILDING_ID) {
            val list = buildingOrgs.orEmpty()
            if (list.isNotEmpty()) {
                orgsHere = list
                placeOrgs.text = getString(R.string.orgs_in_building, list.size)
                placeOrgs.visibility = View.VISIBLE
            }
            return
        }
        dbExec.execute {
            val list = try {
                d.inBuilding(p)
            } catch (e: Exception) {
                Log.w(TAG, "building: $e")
                emptyList()
            }
            ui.post {
                if (selected === p && list.isNotEmpty()) {
                    orgsHere = list
                    placeOrgs.text = getString(R.string.orgs_in_building, list.size)
                    placeOrgs.visibility = View.VISIBLE
                    Log.i(TAG, "building of '" + p.name + "': " + list.size + " organisations")
                }
            }
        }
    }

    private fun showOrgs() {
        val d = db ?: return
        val list = orgsHere
        val at = selected ?: return
        if (list.isEmpty()) return
        val gen = ++searchGen
        // how high the building is, if the tap told: a unit number above that is not a floor
        val b = lastBuilding?.takeIf { insideRing(at.lon, at.lat, it.ring) || at.id == BUILDING_ID }
        val maxFloor = if (b != null) max(2, Math.ceil(b.height / 3.0).toInt() + 1) else 80
        dbExec.execute {
            val floors = list.map { floorOf(it, maxFloor) }
            val known = floors.count { it != null }
            val rows = ArrayList<ResultsAdapter.Row>()
            if (known == 0) {
                for (q in list) rows.add(toRow(q, d, at.lat, at.lon))
            } else {
                // the floors in order, the places with no floor known at the end
                val order = list.indices.sortedWith(compareBy<Int>({ floors[it]?.first ?: Int.MAX_VALUE }, { unitOf(list[it]) }, { list[it].name.lowercase(Locale.ROOT) }))
                var last: Int? = Int.MIN_VALUE
                for (i in order) {
                    val f = floors[i]
                    val group = f?.first
                    if (group != last) {
                        last = group
                        val header = when {
                            f == null -> getString(R.string.floor_unknown)
                            f.first < 0 -> getString(R.string.plan_basement, f.first.toString())
                            else -> getString(R.string.plan_floor, f.first.toString())
                        }
                        rows.add(ResultsAdapter.Row(list[i], "", "", null, header = header))
                    }
                    rows.add(toRow(list[i], d, at.lat, at.lon))
                }
            }
            Log.i(TAG, "organisations by floor: " + known + " of " + list.size + " with a floor")
            ui.post { showRows(gen, rows, pickFirst = false, title = getString(R.string.orgs_title, list.size), tall = true) }
        }
    }

    /**
     * The floor of a place (counted from 1, the ground floor; below it -1) and whether it is a
     * guess from the unit number: "#1210" is the 12th floor of an office tower. Null if unknown.
     */
    private fun floorOf(p: Place, maxFloor: Int): Pair<Int, Boolean>? {
        Regex("""· этаж (\d+)""").find(p.addr)?.let { return it.groupValues[1].toInt() to false }
        Regex("""· уровень (-\d+)""").find(p.addr)?.let { return it.groupValues[1].toInt() to false }
        val unit = Regex("""#(\d{3,4})\b""").find(p.addr)?.groupValues?.get(1)?.toInt() ?: return null
        val floor = unit / 100
        return if (floor in 1..maxFloor) floor to true else null
    }

    private fun unitOf(p: Place): Int = Regex("""#(\d+)""").find(p.addr)?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE

    private fun insideRing(lon: Double, lat: Double, ring: DoubleArray): Boolean {
        var hit = false
        val n = ring.size / 2
        var j = n - 1
        for (i in 0 until n) {
            val xi = ring[i * 2]
            val yi = ring[i * 2 + 1]
            val xj = ring[j * 2]
            val yj = ring[j * 2 + 1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) hit = !hit
            j = i
        }
        return hit
    }

    // ------------------------------------------------------------ floor plans

    /** South, west, north, east of an outline, widened by [m] metres. */
    private fun boxOf(ring: DoubleArray, m: Double): DoubleArray {
        var s = 90.0
        var w = 180.0
        var n = -90.0
        var e = -180.0
        for (i in 0 until ring.size / 2) {
            w = min(w, ring[i * 2])
            e = max(e, ring[i * 2])
            s = min(s, ring[i * 2 + 1])
            n = max(n, ring[i * 2 + 1])
        }
        val dLat = m / 111_320.0
        val dLon = dLat / cos(Math.toRadians((s + n) / 2))
        return doubleArrayOf(s - dLat, w - dLon, n + dLat, e + dLon)
    }

    /** Does the building of a place have floors mapped? Then its card offers the plan. */
    private fun checkPlan(p: Place) {
        placePlan.visibility = View.GONE
        val d = db ?: return
        if (!d.hasIndoor || p.id == INCIDENT_ID || p.id == CAMERA_ID || p.id == ROOM_ID) return
        val gen = ++planCheckGen
        val ring = lastBuilding?.takeIf { p.id == BUILDING_ID || insideRing(p.lon, p.lat, it.ring) }?.ring
        val box = if (ring != null) boxOf(ring, 5.0) else doubleArrayOf(p.lat - 0.0004, p.lon - 0.0006, p.lat + 0.0004, p.lon + 0.0006)
        dbExec.execute {
            val n = try {
                d.indoorCount(box[0], box[1], box[2], box[3])
            } catch (e: Exception) {
                0
            }
            ui.post {
                if (gen != planCheckGen || selected !== p) return@post
                if (n >= 3) {
                    placePlan.text = getString(R.string.plan_button)
                    placePlan.visibility = View.VISIBLE
                    Log.i(TAG, "plan: '" + p.name + "' has " + n + " mapped rooms")
                }
            }
        }
    }

    /** The plan of the building of the shown place: its floors over the map, one at a time. */
    private fun openPlan() {
        val p = selected ?: return
        val m = map ?: return
        val d = db ?: return
        var ring = lastBuilding?.takeIf { p.id == BUILDING_ID || insideRing(p.lon, p.lat, it.ring) }?.ring
        if (ring == null) {
            // a place found by the search: the building drawn under it
            ring = highlightBuilding(m.projection.toScreenLocation(LatLng(p.lat, p.lon)))?.ring
        }
        val box = if (ring != null) boxOf(ring, 20.0) else doubleArrayOf(p.lat - 0.0015, p.lon - 0.0024, p.lat + 0.0015, p.lon + 0.0024)
        val name = p.name
        dbExec.execute {
            val items = try {
                d.indoorIn(box[0], box[1], box[2], box[3])
            } catch (e: Exception) {
                Log.w(TAG, "plan: $e")
                emptyList()
            }
            ui.post { if (!isDestroyed) startPlan(name, items) }
        }
    }

    private fun startPlan(name: String, items: List<SearchDb.Indoor>) {
        val m = map ?: return
        val levels = items.filter { it.kind != "wall" }.flatMap { it.levels }.distinct().sortedDescending()
        if (levels.isEmpty()) return
        val reopened = planItems.isNotEmpty()
        planItems = items
        planName = name
        planLevel = if (0.0 in levels) 0.0 else levels.filter { it >= 0.0 }.minOrNull() ?: levels.last()
        if (!reopened) planTiltBefore = m.cameraPosition.tilt
        // looked at from above, the whole building on the screen
        val b = LatLngBounds.Builder()
        for (it in items) b.include(LatLng(it.lat, it.lon))
        try {
            val top = findViewById<View>(R.id.topPanel).bottom + dp(16)
            val bottom = (if (placeCard.visibility == View.VISIBLE && placeCard.height > 0) placeCard.height else 0) + dp(40)
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), m.cameraPosition.bearing, 0.0, dp(76), top, dp(64), bottom), 700)
        } catch (e: Exception) {
            m.animateCamera(CameraUpdateFactory.tiltTo(0.0), 500)
        }
        buildFloors(levels)
        drawPlan()
        Log.i(TAG, "plan of '" + name + "': " + items.size + " parts on " + levels.size + " floors")
    }

    private fun floorLabel(level: Double): String {
        val shown = if (level >= 0) level + 1 else level
        return if (shown == Math.floor(shown)) shown.toInt().toString() else shown.toString()
    }

    /** The column of floor buttons, the top floor at the top, and a cross to close the plan. */
    private fun buildFloors(levels: List<Double>) {
        planFloors.removeAllViews()
        val bg = GradientDrawable()
        bg.cornerRadius = dp(22).toFloat()
        bg.setColor(Palette.card)
        planFloors.background = bg
        fun button(text: String, chosen: Boolean, click: () -> Unit): TextView {
            val t = TextView(this)
            t.text = text
            t.gravity = Gravity.CENTER
            t.textSize = 15f
            t.setTypeface(t.typeface, android.graphics.Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(dp(40), dp(40))
            lp.topMargin = dp(2)
            lp.bottomMargin = dp(2)
            t.layoutParams = lp
            val round = GradientDrawable()
            round.shape = GradientDrawable.OVAL
            round.setColor(if (chosen) Palette.accent else Color.TRANSPARENT)
            t.background = round
            t.setTextColor(if (chosen) Color.WHITE else Palette.text)
            t.setOnClickListener { click() }
            return t
        }
        planFloors.addView(button("✕", false) { closePlan() }.also { it.contentDescription = getString(R.string.plan_close) })
        for (l in levels) {
            planFloors.addView(button(floorLabel(l), l == planLevel) {
                planLevel = l
                buildFloors(levels)
                drawPlan()
            })
        }
        planFloors.visibility = View.VISIBLE
    }

    /** The rooms, the walls and the names of the chosen floor. */
    private fun drawPlan() {
        val feats = JSONArray()
        var rooms = 0
        for ((i, it) in planItems.withIndex()) {
            if (planLevel !in it.levels) continue
            val coords = JSONArray()
            for (k in 0 until it.pts.size / 2) coords.put(JSONArray().put(it.pts[k * 2]).put(it.pts[k * 2 + 1]))
            if (it.kind == "wall") {
                if (coords.length() < 2) continue
                feats.put(JSONObject().put("type", "Feature").put("properties", JSONObject().put("kind", "wall"))
                    .put("geometry", JSONObject().put("type", "LineString").put("coordinates", coords)))
                continue
            }
            if (coords.length() < 3) continue
            if (it.pts[0] != it.pts[it.pts.size - 2] || it.pts[1] != it.pts[it.pts.size - 1]) {
                coords.put(JSONArray().put(it.pts[0]).put(it.pts[1]))
            }
            val c = it.cat.lowercase(Locale.ROOT)
            val cls = when {
                vacant(it) -> ""
                c in FOOD -> "food"
                c in SERVICE -> "service"
                c.isNotEmpty() -> "shop"
                else -> ""
            }
            feats.put(JSONObject().put("type", "Feature").put("properties", JSONObject().put("kind", it.kind).put("c", cls).put("i", i))
                .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(coords))))
            rooms++
            val name = roomName(it)
            val ref = roomRef(it)
            if (it.kind != "corridor" && (name.isNotEmpty() || ref.isNotEmpty())) {
                val t = listOf(name, ref).filter { s -> s.isNotEmpty() }.joinToString("\n")
                feats.put(JSONObject().put("type", "Feature").put("properties", JSONObject().put("kind", "label").put("t", t))
                    .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(it.lon).put(it.lat))))
            }
        }
        setSource("indoor", collection(feats))
        toast(getString(R.string.plan_shown, planName, floorLabel(planLevel)))
        Log.i(TAG, "plan floor " + floorLabel(planLevel) + ": " + rooms + " rooms and halls")
    }

    private fun closePlan() {
        planItems = emptyList()
        setSource("indoor", EMPTY_FC)
        planFloors.visibility = View.GONE
        planFloors.removeAllViews()
        map?.animateCamera(CameraUpdateFactory.tiltTo(planTiltBefore), 500)
        Log.i(TAG, "plan closed")
    }

    /** "Empty" or "Vacant": a unit with no shop in it. */
    private fun vacant(i: SearchDb.Indoor): Boolean =
        i.name.equals("empty", ignoreCase = true) || i.name.equals("vacant", ignoreCase = true)

    private fun roomName(i: SearchDb.Indoor): String = if (vacant(i)) "" else i.name

    /** The unit number as it is shown: "#120"; nothing when the map repeats the name in it. */
    private fun roomRef(i: SearchDb.Indoor): String {
        if (i.ref.isEmpty() || i.ref.equals(i.name, ignoreCase = true)) return ""
        return if (i.ref[0].isDigit()) "#" + i.ref else i.ref
    }

    /** A tapped room of the plan: the place in it when the data pack knows one, or the room itself. */
    private fun showRoom(item: SearchDb.Indoor) {
        val d = db
        val floor = getString(R.string.plan_floor, floorLabel(item.levels.firstOrNull { it == planLevel } ?: planLevel))
        val ref = roomRef(item)
        val title = when {
            vacant(item) -> getString(R.string.plan_vacant) + if (ref.isNotEmpty()) " $ref" else ""
            item.name.isNotEmpty() -> item.name
            else -> getString(R.string.plan_room) + if (ref.isNotEmpty()) " $ref" else ""
        }
        val room = Place(
            ROOM_ID, false, title,
            if (db?.groups?.containsKey("shop") == true) "shop" else "pin",
            listOf(item.cat.replace('_', ' '), floor).filter { it.isNotEmpty() }.joinToString(" · "),
            listOf(ref, floor).filter { it.isNotEmpty() }.joinToString(" · "), "", "", "", item.lat, item.lon, 0,
        )
        if (d == null || roomName(item).isEmpty()) {
            showPlace(room, moveCamera = false)
            return
        }
        dbExec.execute {
            // the shop of the same name nearby: its phone, its hours
            val same = try {
                d.placesIn(doubleArrayOf(item.lon - 0.0012, item.lat - 0.0008, item.lon + 0.0012, item.lat - 0.0008,
                    item.lon + 0.0012, item.lat + 0.0008, item.lon - 0.0012, item.lat + 0.0008), 2000)
                    .filter { it.name.equals(item.name, ignoreCase = true) }
                    .minByOrNull { Geo.distanceM(it.lat, it.lon, item.lat, item.lon) }
            } catch (e: Exception) {
                null
            }
            ui.post { if (!isDestroyed) showPlace(same ?: room, moveCamera = false) }
        }
    }

    // ------------------------------------------------- a category on the map

    /** Places of the chosen category in the part of the map on the screen; follows the map. */
    private fun refreshCategory(showList: Boolean) {
        val def = category ?: return
        val d = db ?: return
        val m = map ?: return
        val c = m.cameraPosition.target ?: return
        val box = try {
            m.projection.visibleRegion.latLngBounds
        } catch (e: Exception) {
            return
        }
        // a tilted camera looks to the horizon: keep to what is reasonably near
        val south = max(box.latitudeSouth, c.latitude - 0.35)
        val north = min(box.latitudeNorth, c.latitude + 0.35)
        val west = max(box.longitudeWest, c.longitude - 0.55)
        val east = min(box.longitudeEast, c.longitude + 0.55)
        val gen = if (showList) ++searchGen else searchGen
        val me = tracker.last
        val fromLat = me?.latitude ?: c.latitude
        val fromLon = me?.longitude ?: c.longitude
        dbExec.execute {
            val list = try {
                d.byGroupsIn(def.groups, south, west, north, east, 400)
            } catch (e: Exception) {
                Log.w(TAG, "category: $e")
                emptyList()
            }
            val rows = if (showList) list.take(40).map { toRow(it, d, fromLat, fromLon, me != null) } else null
            ui.post {
                if (category !== def) return@post
                foundPlaces = list
                drawFound()
                Log.i(TAG, "category " + def.icon + ": " + list.size + " places")
                val label = getString(def.label)
                if (rows != null) {
                    showRows(gen, rows, pickFirst = false,
                        title = getString(if (list.isEmpty()) R.string.category_zoom_out else R.string.category_here, label, list.size))
                }
            }
        }
    }

    // ----------------------------------------------- the route's own signs

    /** Cameras and stop signs of a route are worked out once, when the route is first drawn. */
    private fun decorate(r: Router.Route?) {
        if (r === decorated) return
        decorated = r
        routeCams = emptyList()
        routeStops = emptyList()
        if (r == null || routeMode != "auto" || r.coords.size < 4) return
        routeCams = Enforcement.along(r.coords, enforcement)
        val d = db ?: return
        try {
            var south = 90.0
            var north = -90.0
            var west = 180.0
            var east = -180.0
            var i = 0
            while (i + 1 < r.coords.size) {
                west = min(west, r.coords[i])
                east = max(east, r.coords[i])
                south = min(south, r.coords[i + 1])
                north = max(north, r.coords[i + 1])
                i += 2
            }
            routeStops = Stops.along(r.coords, d.stopsIn(south - 0.001, west - 0.001, north + 0.001, east + 0.001))
        } catch (e: Exception) {
            Log.w(TAG, "stop signs: $e")
        }
        Log.i(TAG, "route signs: " + routeStops.size + " stop signs, " + routeCams.size + " cameras")
    }

    // ------------------------------------------------- smooth trip movement

    /**
     * A fix on the route. The marker does not hop from fix to fix: it drives on at the speed of
     * the last fix and is drawn towards where that puts it, every frame of the screen. Two fixes
     * in a row, or a late one, change nothing in how evenly it moves.
     */
    private fun glideTo(along: Double, speedMs: Float) {
        val t = trip ?: return
        if (!gliding || abs(along - shownAlong) > 450.0 || along < shownAlong - 40.0) {
            // the first fix, or a jump: be there at once instead of flying over the map
            shownAlong = along
            drawnAlong = -1.0
            shownSpeed = speedMs.toDouble()
            shownBearing = t.pointAt(along)[2]
        }
        fixAlong = along
        fixSpeed = speedMs.toDouble()
        fixAt = SystemClock.elapsedRealtime()
        if (!gliding) {
            gliding = true
            lastGlideFrame = 0L
            Choreographer.getInstance().postFrameCallback(glideFrame)
        }
    }

    private fun stopGlide() {
        unpinPuck()
        gliding = false
        lastFixAt = 0L
        Choreographer.getInstance().removeFrameCallback(glideFrame)
    }

    /** One frame of a trip: the marker, the line in front of it and the camera move a little. */
    private fun glideStep() {
        val t = trip ?: return
        val now = SystemClock.elapsedRealtime()
        if (lastGlideFrame != 0L && now - lastGlideFrame < 12L) return
        val dt = if (lastGlideFrame == 0L) 0.016 else (now - lastGlideFrame).coerceAtMost(120L) / 1000.0
        lastGlideFrame = now
        // with no new fix the car is taken to drive on for a little, then to stand
        val since = now - fixAt
        val wanted = min(fixAlong + fixSpeed * min(since, COAST_MS) / 1000.0, t.total)
        val gap = wanted - shownAlong
        // The marker is pulled to that place as by a damped spring: its speed never changes at
        // once, so a fix that lands a few metres off (they all do) bends the pace, not the place.
        val pull = FOLLOW * FOLLOW * gap + 2.0 * FOLLOW * ((if (since < COAST_MS) fixSpeed else 0.0) - shownSpeed)
        shownSpeed = max(shownSpeed + pull * dt, 0.0)
        if (fixSpeed < 0.6 && abs(gap) < 6.0) shownSpeed = 0.0  // standing: the noise of the fixes is not a movement
        shownAlong = min(shownAlong + shownSpeed * dt, t.total)
        val p = t.pointAt(shownAlong)
        // the map turns with the road, but not in a jerk at a corner
        val turn = ((p[2] - shownBearing + 540.0) % 360.0) - 180.0
        shownBearing = (shownBearing + turn * (1.0 - exp(-dt / 0.22)) + 360.0) % 360.0
        // standing at a light: the picture is the same, nothing to redraw
        if (abs(shownAlong - drawnAlong) < 0.01 && abs(shownBearing - drawnBearing) < 0.02 && drawnFollow == tripFollow && shownAlong < redrawAt) return
        drawnAlong = shownAlong
        drawnBearing = shownBearing
        drawnFollow = tripFollow
        if (shownAlong >= redrawAt) {
            // a stretch is driven, or a sign is passed: what lies behind goes off the map
            if (shownAlong >= restFrom - 3.0) restFrom = (floor(shownAlong / HEAD_M) + 1.0) * HEAD_M
            drawRoute()
            lastHeadAt = 0L
        }
        if (now - lastHeadAt >= 70L) {
            // the line starts under the marker: a dozen times a second is as often as it shows
            lastHeadAt = now
            val head = t.slice(shownAlong, min(restFrom, t.total))
            setSource("routehead", if (head.size >= 4) collection(JSONArray().put(lineFeature(head, JSONObject()))) else EMPTY_FC)
            if (now - jamDrawnAt >= 400L && route?.let { jamTints[it] }?.isNotEmpty() == true) drawJams()
        }
        val m = map
        if (tripFollow && m != null) {
            val pad = followPadding(true)
            m.moveCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(p[0], p[1])).zoom(16.6).tilt(tripTilt(m)).bearing(shownBearing)
                        .padding(pad).build(),
                ),
            )
            // The car stays put on the screen and the map moves under it. Drawn on the map, it
            // would come a frame or more after the map has moved, and shake.
            pinPuck(pad, p[2] - shownBearing, m.cameraPosition.tilt)
        } else {
            unpinPuck()
            setSource("me", collection(JSONArray().put(feature(p[1], p[0], JSONObject().put("kind", "nav").put("brg", p[2])))))
        }
    }

    /**
     * The tilt of the camera that follows the car: flat when the user chose 2D on a trip. While the
     * 2D/3D button's own turn of the camera is on its way, the tilt it has reached.
     */
    private fun tripTilt(m: MapLibreMap): Double {
        val want = if (settings.tripFlat) 0.0 else TILT_3D
        val now = m.cameraPosition.tilt
        // one step at a time towards the tilt wanted, so the map does not jump between the two looks
        return if (kotlin.math.abs(now - want) <= 4.0) want else now + (if (want > now) 4.0 else -4.0)
    }

    /** The car over the map at the point the camera follows: [pad] is the camera's padding. */
    private fun pinPuck(pad: DoubleArray, turn: Double, tilt: Double) {
        if (!puckOn) {
            puckOn = true
            setSource("me", EMPTY_FC)
            tripPuck.visibility = View.VISIBLE
        }
        val w = mapView.width.toDouble()
        val h = mapView.height.toDouble()
        val pw = (if (tripPuck.width > 0) tripPuck.width else tripPuck.drawable?.intrinsicWidth ?: 0).toDouble()
        val ph = (if (tripPuck.height > 0) tripPuck.height else tripPuck.drawable?.intrinsicHeight ?: 0).toDouble()
        val y = (pad[1] + h - pad[3]) / 2.0
        tripPuck.translationX = (w / 2.0 - pw / 2.0).toFloat()
        tripPuck.translationY = (y - ph / 2.0).toFloat()
        tripPuck.rotation = turn.toFloat()
        // lying on the road like the map's own pictures
        tripPuck.rotationX = tilt.toFloat()
        if (SystemClock.elapsedRealtime() - puckLogAt > 4000L) {
            puckLogAt = SystemClock.elapsedRealtime()
            val at = map?.projection?.toScreenLocation(map?.cameraPosition?.target ?: return)
            Log.i(TAG, "trip camera: car at " + y.toInt() + " of " + h.toInt() + " (map target at " + at?.y?.toInt() + "), banner to " + pad.joinToString(",") { it.toInt().toString() })
        }
    }

    private fun unpinPuck() {
        if (!puckOn) return
        puckOn = false
        tripPuck.visibility = View.GONE
    }

    /** A fix without a route: the dot is drawn towards it every frame instead of hopping there. */
    private fun driftTo(l: Location) {
        val now = SystemClock.elapsedRealtime()
        val jump = freeFix == null || now - freeAt > 8000L || Geo.distanceM(freeLat, freeLon, l.latitude, l.longitude) > 150.0
        freeFix = l
        freeAt = now
        if (jump) {
            freeLat = l.latitude
            freeLon = l.longitude
            freeEast = 0.0
            freeNorth = 0.0
            drawMe(l)
            follow()
            return
        }
        if (!freeRunning) {
            freeRunning = true
            freeFrameAt = 0L
            Choreographer.getInstance().postFrameCallback(freeFrame)
        }
    }

    /** Keeps the dot in the middle of the map while the user wants it so. */
    private fun follow() {
        if (!freeFollow || trip != null || SystemClock.elapsedRealtime() < followAfter) return
        val m = map ?: return
        val t = m.cameraPosition.target ?: return
        val last = followAt
        if (last != null && (abs(t.latitude - last.latitude) > 2e-6 || abs(t.longitude - last.longitude) > 3e-6)) {
            // something else has moved the map - a finger, a search, a route: it stays where it was put
            freeFollow = false
            followAt = null
            Log.i(TAG, "locate: following ended")
            return
        }
        if (abs(t.latitude - freeLat) > 1e-7 || abs(t.longitude - freeLon) > 1e-7) {
            m.moveCamera(CameraUpdateFactory.newLatLng(LatLng(freeLat, freeLon)))
        }
        followAt = m.cameraPosition.target
    }

    private fun freeStep() {
        val l = freeFix
        if (l == null || trip != null) {
            freeRunning = false
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (freeFrameAt != 0L && now - freeFrameAt < 14L) return
        val dt = if (freeFrameAt == 0L) 0.016 else (now - freeFrameAt).coerceAtMost(120L) / 1000.0
        freeFrameAt = now
        val since = now - freeAt
        var lat = l.latitude
        var lon = l.longitude
        var east = 0.0
        var north = 0.0
        if (l.hasSpeed() && l.speed >= 1.2f && l.hasBearing()) {
            // on the move: where the fix puts the phone by now, and the pace to keep
            val there = Geo.offset(lat, lon, l.bearing.toDouble(), l.speed * min(since, 1800L) / 1000.0)
            lat = there[0]
            lon = there[1]
            if (since < 1800L) {
                east = l.speed * sin(Math.toRadians(l.bearing.toDouble()))
                north = l.speed * cos(Math.toRadians(l.bearing.toDouble()))
            }
        }
        // the same damped spring as on a route, here on the ground: metres to the east and north
        val perLon = 111_320.0 * cos(Math.toRadians(freeLat))
        val gapEast = (lon - freeLon) * perLon
        val gapNorth = (lat - freeLat) * 111_320.0
        freeEast += (FREE_FOLLOW * FREE_FOLLOW * gapEast + 2.0 * FREE_FOLLOW * (east - freeEast)) * dt
        freeNorth += (FREE_FOLLOW * FREE_FOLLOW * gapNorth + 2.0 * FREE_FOLLOW * (north - freeNorth)) * dt
        freeLon += freeEast * dt / perLon
        freeLat += freeNorth * dt / 111_320.0
        drawMe(l, freeLat, freeLon)
        follow()
        // arrived and at rest: nothing to draw until the next fix
        if (east == 0.0 && north == 0.0 && abs(gapEast) + abs(gapNorth) < 0.2 && abs(freeEast) + abs(freeNorth) < 0.08) freeRunning = false
    }

    /** The next spot along the route where the far part of the line has to be drawn again. */
    private fun nextRedraw(): Double {
        var next = restFrom - 3.0
        val from = shownAlong - 8.0
        routeLights?.forEach { if (it.size > 2 && it[2] > from && it[2] + 10.0 < next) next = it[2] + 10.0 }
        routeStops.forEach { if (it[2] > from && it[2] + 10.0 < next) next = it[2] + 10.0 }
        routeCams.forEach { if (it.along > from && it.along + 10.0 < next) next = it.along + 10.0 }
        return next
    }

    // ------------------------------------------------------------- 3D trees

    /**
     * Trees around the middle of the screen: the city's own inventory, and trees planted into
     * the woods of the map. Tilted, they stand as small 3D trees; on the flat map the city's
     * trees are green dots.
     */
    private fun refreshTrees(again: Boolean = false) {
        val m = map ?: return
        val d = db
        if (style == null) return
        val pos = m.cameraPosition
        val c = pos.target
        if (c == null || d == null || settings.satellite || pos.zoom < 15.5) {
            if (treesShown) {
                setSource("trees", EMPTY_FC)
                setSource("treepts", EMPTY_FC)
            }
            treesShown = false
            treesKey = ""
            return
        }
        val tilted = flatBuildings == false
        // From close by, the trees around the middle of the screen are made with care and those
        // further off are left out; from further away, more trees, each made simply. Between
        // the two there is some slack, so the trees are not made again and again at the border.
        if (pos.zoom >= 17.3) treesNear = true else if (pos.zoom < 17.0) treesNear = false
        val near = tilted && treesNear
        // trees are planted again only after the map has moved a good way (a shorter way from close by)
        val key = if (near) {
            floor(c.latitude * 1500).toString() + "," + floor(c.longitude * 950) + "n"
        } else {
            floor(c.latitude * 600).toString() + "," + floor(c.longitude * 380) + (if (tilted) "t" else "f")
        }
        if (key == treesKey && !again) return
        treesKey = key
        val wt = woodTiles
        // Nothing of this is done on this thread, which also moves the map under a finger: the
        // woods are read from the map's archive and the trees are made on a worker thread.
        artExec.execute {
            try {
                val woods: List<Trees.Wood> = if (tilted && wt != null) {
                    wt.woods(c.longitude - 0.012, c.latitude - 0.0075, c.longitude + 0.012, c.latitude + 0.0075)
                } else {
                    emptyList()
                }
                val planted = d.treesIn(c.latitude - 0.0075, c.longitude - 0.012, c.latitude + 0.0075, c.longitude + 0.012, 7000)
                val solid = when {
                    !tilted -> EMPTY_FC
                    near -> Trees.build(woods, planted, c.latitude, c.longitude, 330.0, 1200, 110.0, 330.0)
                    else -> Trees.build(woods, planted, c.latitude, c.longitude, 620.0, 2000, 0.0, 220.0)
                }
                val dots = if (tilted) EMPTY_FC else Trees.points(planted)
                val mark = solid.hashCode().toLong() * 31 + dots.hashCode()
                ui.post {
                    if (treesKey == key) {
                        // the second look at a place mostly finds the same trees: the map is not given them twice
                        if (mark != treesMark || !treesShown) {
                            setSource("trees", solid)
                            setSource("treepts", dots)
                            treesMark = mark
                        }
                        treesShown = true
                        Log.i(TAG, "trees: " + planted.size + " of the city, " + woods.size + " woods, " +
                            (solid.length + dots.length) / 1024 + " KB" + (if (near) ", close-up" else ""))
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "trees: $e")
            }
        }
    }

    // ---------------------------------------------------------- house roofs

    /** Builds pitched roofs over the houses around the middle of the screen when the map is tilted and close. */
    // ------------------------------------------------- the tapped building

    /** Shows the outline of the building under a tap (a glowing block when the map is tilted). */
    /** A tapped building: its outline as lon, lat, ... (closed), its height, and its middle. */
    private class Bld(val ring: DoubleArray, val height: Double, val lat: Double, val lon: Double)
    private var buildingKinds: Map<String, String>? = null

    private var buildingOrgs: List<Place>? = null
    private var buildingGen = 0

    private fun highlightBuilding(pt: PointF): Bld? {
        val m = map ?: return null
        val layers = arrayOf("building-3d", "building-3d-lit", "building-flat", "building-hit")
        val hits: List<Feature> = try {
            m.queryRenderedFeatures(pt, *layers).filter { it.geometry() is Polygon || it.geometry() is MultiPolygon }
        } catch (e: Exception) {
            emptyList()
        }
        if (hits.isEmpty()) {
            if (buildingShown) setSource("bsel", EMPTY_FC)
            buildingShown = false
            return null
        }
        // The map keeps the buildings of a tile that look alike as ONE shape of many parts, so
        // the shape under the finger may be a whole district. The part that was tapped is the one
        // whose walls, as drawn on the screen, are under the finger.
        class Part(val ring: List<Point>, val height: Double, val base: Double)
        val tilt = Math.toRadians(m.cameraPosition.tilt)
        var best: Part? = null
        var bestY = -1f
        var nearest: Part? = null
        var nearestD = Float.MAX_VALUE
        var parts = 0
        for (f in hits) {
            val height = (f.getNumberProperty("render_height") ?: 5).toDouble()
            val base = (f.getNumberProperty("render_min_height") ?: 0).toDouble()
            val polys: List<List<List<Point>>> = when (val g = f.geometry()) {
                is Polygon -> listOf(g.coordinates())
                is MultiPolygon -> g.coordinates()
                else -> emptyList()
            }
            for (poly in polys) {
                val ring = poly.firstOrNull() ?: continue
                if (ring.size < 4) continue
                parts++
                // a quick look first: far from the finger on the ground means far on the screen
                val first = m.projection.toScreenLocation(LatLng(ring[0].latitude(), ring[0].longitude()))
                if (abs(first.x - pt.x) > mapView.width * 0.6f || abs(first.y - pt.y) > mapView.height * 0.6f) continue
                val xs = FloatArray(ring.size)
                val ys = FloatArray(ring.size)
                var cx = 0f
                var cy = 0f
                for (i in ring.indices) {
                    val s = m.projection.toScreenLocation(LatLng(ring[i].latitude(), ring[i].longitude()))
                    xs[i] = s.x
                    ys[i] = s.y
                    cx += s.x / ring.size
                    cy += s.y / ring.size
                }
                // how many pixels a metre of height takes at this building
                val a = LatLng(ring[0].latitude(), ring[0].longitude())
                val side = Geo.offset(a.latitude, a.longitude, m.cameraPosition.bearing + 90.0, 10.0)
                val sb = m.projection.toScreenLocation(LatLng(side[0], side[1]))
                val perMetre = kotlin.math.hypot((sb.x - xs[0]).toDouble(), (sb.y - ys[0]).toDouble()) / 10.0
                val lift = (height * perMetre * sin(tilt)).toFloat()
                var under = false
                for (q in 0..4) {
                    // the outline at five heights from the ground to the roof
                    val py = pt.y + lift * q / 4f
                    var hit = false
                    var j = ring.size - 1
                    for (i in ring.indices) {
                        if ((ys[i] > py) != (ys[j] > py) && pt.x < (xs[j] - xs[i]) * (py - ys[i]) / (ys[j] - ys[i]) + xs[i]) hit = !hit
                        j = i
                    }
                    if (hit) {
                        under = true
                        break
                    }
                }
                val part = Part(ring, height, base)
                if (under && cy > bestY) {
                    // of two under the finger the nearer one, the lower on the screen, is in front
                    best = part
                    bestY = cy
                }
                val d = abs(cx - pt.x) + abs(cy - lift / 2 - pt.y)
                if (d < nearestD) {
                    nearestD = d
                    nearest = part
                }
            }
        }
        val pick = best ?: nearest
        if (pick == null) {
            if (buildingShown) setSource("bsel", EMPTY_FC)
            buildingShown = false
            return null
        }
        val flatRing = DoubleArray(pick.ring.size * 2)
        var clat = 0.0
        var clon = 0.0
        for (i in pick.ring.indices) {
            flatRing[i * 2] = pick.ring[i].longitude()
            flatRing[i * 2 + 1] = pick.ring[i].latitude()
            if (i < pick.ring.size - 1) {
                clon += pick.ring[i].longitude() / (pick.ring.size - 1)
                clat += pick.ring[i].latitude() / (pick.ring.size - 1)
            }
        }
        // the outline a little wider than the building: lines and walls that lie in one plane flicker
        val wide = Roofs.widen(flatRing, 0.45)
        val coords = JSONArray()
        for (i in 0 until wide.size / 2) coords.put(JSONArray().put(wide[i * 2]).put(wide[i * 2 + 1]))
        val features = JSONArray().put(JSONObject().put("type", "Feature")
            .put("properties", JSONObject().put("kind", "foot").put("h", pick.height).put("b", pick.base))
            .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(coords))))
        // a house with its own roof wears the crown at its eaves, out of reach of the overhang
        val house = Roofs.plan(Roofs.House(flatRing, pick.height)) != null
        val crownTop = pick.height + (if (house) 0.9 else 0.0)
        for (dash in crown(Roofs.widen(flatRing, if (house) 0.95 else 0.35))) {
            val ring = JSONArray()
            for (i in 0 until dash.size / 2) ring.put(JSONArray().put(dash[i * 2]).put(dash[i * 2 + 1]))
            ring.put(JSONArray().put(dash[0]).put(dash[1]))
            features.put(JSONObject().put("type", "Feature")
                .put("properties", JSONObject().put("kind", "crown").put("h", crownTop + 0.55).put("b", crownTop - 0.25))
                .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(ring))))
        }
        setSource("bsel", collection(features))
        buildingShown = true
        Log.i(TAG, "building outline: 1 of " + parts + " part(s), " + pick.height + " m, " + (features.length() - 1) + " dashes" + (if (best == null) " (nearest)" else ""))
        return Bld(flatRing, pick.height, clat, clon)
    }

    /**
     * Dashes along an outline (lon, lat, ..., closed), each a thin band to raise on the map: as
     * lon, lat, ... of its four corners. Longer dashes for bigger buildings.
     */
    private fun crown(ring: DoubleArray): List<DoubleArray> {
        val n = ring.size / 2 - 1
        if (n < 3) return emptyList()
        val k = cos(Math.toRadians(ring[1]))
        val x = DoubleArray(n + 1) { (ring[it * 2] - ring[0]) * k * 111_320.0 }
        val y = DoubleArray(n + 1) { (ring[it * 2 + 1] - ring[1]) * 111_320.0 }
        var perimeter = 0.0
        var twice = 0.0
        for (i in 0 until n) {
            perimeter += kotlin.math.hypot(x[i + 1] - x[i], y[i + 1] - y[i])
            twice += x[i] * y[i + 1] - x[i + 1] * y[i]
        }
        val dash = (perimeter / 40.0).coerceIn(1.1, 6.0)
        val gap = dash * 0.75
        val w = (perimeter / 170.0).coerceIn(0.35, 1.3)
        val side = if (twice >= 0) 1.0 else -1.0
        val out = ArrayList<DoubleArray>()
        val cycle = dash + gap
        // dash number j covers [j * cycle, j * cycle + dash] of the way round the outline
        var along = 0.0
        for (i in 0 until n) {
            val len = kotlin.math.hypot(x[i + 1] - x[i], y[i + 1] - y[i])
            if (len < 0.01) {
                along += len
                continue
            }
            val dx = (x[i + 1] - x[i]) / len
            val dy = (y[i + 1] - y[i]) / len
            // half the band out of the outline, half in
            val nx = dy * side * w / 2
            val ny = -dx * side * w / 2
            val first = floor(along / cycle).toInt()
            val last = floor((along + len) / cycle).toInt()
            for (j in first..last) {
                val s0 = max(j * cycle, along) - along
                val s1 = min(j * cycle + dash, along + len) - along
                if (s1 - s0 < 0.05) continue
                val ax = x[i] + dx * s0
                val ay = y[i] + dy * s0
                val bx = x[i] + dx * s1
                val by = y[i] + dy * s1
                val q = doubleArrayOf(ax + nx, ay + ny, bx + nx, by + ny, bx - nx, by - ny, ax - nx, ay - ny)
                out.add(DoubleArray(8) { if (it % 2 == 0) ring[0] + q[it] / (k * 111_320.0) else ring[1] + q[it] / 111_320.0 })
                if (out.size >= 400) return out
            }
            along += len
        }
        return out
    }

    /** A tapped building that is not a place: its card with its address, what is inside and the routes. */
    private fun showBuilding(b: Bld) {
        val gen = ++buildingGen
        val bare = Place(BUILDING_ID, true, getString(R.string.kind_building), "pin", buildingLine(buildingKind(null, b), b, 0), "", "", "", "", b.lat, b.lon, 0)
        val d = db
        if (d == null) {
            buildingOrgs = emptyList()
            buildingPlain = true
            showPlace(bare, moveCamera = false)
            return
        }
        dbExec.execute {
            val address = try {
                d.addressIn(b.ring, b.lat, b.lon) ?: d.nearestAddress(b.lat, b.lon, 18.0)
            } catch (e: Exception) {
                null
            }
            val at = if (address != null) {
                bare.copy(name = address.name, addr = address.addr, lat = address.lat, lon = address.lon)
            } else {
                bare
            }
            val found = LinkedHashMap<Long, Place>()
            var known: List<SearchDb.Described> = emptyList()
            try {
                for (q in d.placesIn(b.ring)) found[q.id] = q
                if (address != null) for (q in d.inBuilding(at)) found[q.id] = q
                known = d.describedIn(b.ring)
            } catch (e: Exception) {
                Log.w(TAG, "building: $e")
            }
            val orgs = found.values.sortedBy { it.name.lowercase(Locale.ROOT) }
            // what the building is: its own name from the map, else the place it is known by
            // (a mall, a school, the only shop in it), else its address
            fun near(x: SearchDb.Described) = Geo.distanceM(b.lat, b.lon, x.lat, x.lon)
            val own = known.filter { it.name.isNotEmpty() }.minByOrNull { near(it) } ?: known.minByOrNull { near(it) }
            // a house is not called by the name of a business registered in it; but a small
            // building with a shop, a cafe or a bank in it is that shop, not a house
            val area = ringArea(b.ring)
            val shop = orgs.any { it.grp in STOREFRONT_GROUPS }
            val plain = own?.kind.let { it == null || it == "yes" }
            val homely = own?.kind in HOME_KINDS || (plain && b.height <= 11.0 && area <= 420.0 && !shop)
            val main = mainPlace(orgs, lone = !homely, small = plain && shop && area <= 700.0)
            val named = own?.name?.takeIf { it.isNotEmpty() }
            val title = named ?: main?.name ?: address?.name
            // the place's own details when the building goes by its name
            val by = main?.takeIf { named == null || it.name.equals(named, ignoreCase = true) }
            val what = if (by != null && plain) {
                groupLabel(by.grp).ifEmpty { buildingKind(own, b, shop) }
            } else {
                buildingKind(own, b, shop)
            }
            // a big building often has no address point inside: then the address its main place
            // gives, or the one most of its organisations give
            val whole = if (address != null) {
                listOf(address.name, address.addr).filter { it.isNotEmpty() }.joinToString(", ")
            } else {
                streetOf(main?.addr ?: "").ifEmpty {
                    orgs.map { streetOf(it.addr) }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: ""
                }.ifEmpty {
                    // the address point of a lot often stands by the street, away from the building
                    val near = if (area >= 120.0) try {
                        d.nearestAddress(b.lat, b.lon, 45.0)
                    } catch (e: Exception) {
                        null
                    } else null
                    if (near != null) listOf(near.name, near.addr).filter { it.isNotEmpty() }.joinToString(", ") else ""
                }
            }
            val p = at.copy(
                name = title ?: what,
                cat = buildingLine(if (title == null) "" else what, b, own?.floors ?: 0),
                addr = if (address != null && title == address.name) address.addr else whole,
                phone = by?.phone ?: "", web = by?.web ?: "", hours = by?.hours ?: "", email = by?.email ?: "",
            )
            ui.post {
                if (gen != buildingGen || isDestroyed) return@post
                // a building that is one shop needs no list of the one organisation in it
                buildingOrgs = if (by != null && orgs.size == 1) emptyList() else orgs
                buildingPlain = title == null
                showPlace(p, moveCamera = false)
                Log.i(TAG, "building card: '" + p.name + "' (" + p.cat + "), " + orgs.size + " organisations" +
                    (if (named != null) ", named on the map" else if (main != null) ", known by a place in it" else "") +
                    (if (p.addr.isEmpty()) ", no address" else if (address != null) ", address of its own" else ", address of its places"))
            }
        }
    }

    /** The street address in a place's address line, without the floor; empty when it has no house number. */
    private fun streetOf(addr: String): String {
        val street = addr.substringBefore(" · ").trim()
        return if (street.isNotEmpty() && street[0].isDigit()) street else ""
    }

    /**
     * The place a building is known by: a mall, a hospital or a campus in it; in a building with
     * few tenants a hotel, a supermarket, a school and the like; or, when [lone], its only organisation.
     */
    private fun mainPlace(orgs: List<Place>, lone: Boolean, small: Boolean = false): Place? {
        val real = orgs.filter { it.grp !in MINOR_GROUPS }
        if (real.isEmpty()) return null
        fun best(xs: List<Place>) = xs.maxWithOrNull(compareBy<Place> { it.rank }.thenBy { -it.name.length })
        best(real.filter { it.grp == "mall" || it.grp == "hospital" || it.cat in CAMPUS_CATS })?.let { return it }
        if (real.size <= 6) best(real.filter { it.grp == "hotel" || it.grp == "religion" || it.cat in ANCHOR_CATS })?.let { return it }
        if (lone) real.singleOrNull()?.let { return it }
        // a small shop building with a few names for the same counter: the best known of them
        return if (small && real.size <= 4) best(real.filter { it.grp in STOREFRONT_GROUPS }) else null
    }

    /** "Многоквартирный дом" for the map's kind of building; a house or a shed by its size when the map does not say. */
    private fun buildingKind(own: SearchDb.Described?, b: Bld, shop: Boolean = false): String {
        val kinds = buildingKinds ?: resources.getStringArray(R.array.building_kinds).associate {
            it.substringBefore('|') to it.substringAfter('|')
        }.also { buildingKinds = it }
        own?.kind?.let { k -> kinds[k]?.let { return it } }
        val area = ringArea(b.ring)
        return when {
            shop -> kinds["retail"] ?: getString(R.string.kind_building)
            area < 45.0 -> getString(R.string.kind_small_building)
            b.height <= 11.0 && area <= 420.0 -> getString(R.string.kind_house)
            else -> getString(R.string.kind_building)
        }
    }

    /** The line under the title: what the building is and how tall. */
    private fun buildingLine(what: String, b: Bld, floors: Int): String {
        val about = Math.round(b.height / 3.3).toInt()
        val tall = when {
            floors >= 2 -> resources.getQuantityString(R.plurals.floors, floors, floors)
            floors == 0 && b.height >= 9.5 && about >= 3 -> getString(R.string.floors_about, about)
            else -> ""
        }
        return listOf(what, tall).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    /** The area of an outline (lon, lat, ...) in square metres. */
    private fun ringArea(ring: DoubleArray): Double {
        val n = ring.size / 2
        if (n < 3) return 0.0
        val ky = 111_320.0
        val kx = ky * Math.cos(Math.toRadians(ring[1]))
        var sum = 0.0
        var j = n - 1
        for (i in 0 until n) {
            sum += (ring[j * 2] * kx) * (ring[i * 2 + 1] * ky) - (ring[i * 2] * kx) * (ring[j * 2 + 1] * ky)
            j = i
        }
        return Math.abs(sum) / 2.0
    }

    // ------------------------------------------------------ satellite view

    private fun toggleSatellite() {
        settings.satellite = !settings.satellite
        Log.i(TAG, "satellite: " + settings.satellite)
        val m = map ?: return
        val pk = info ?: return
        if (style != null) loadStyle(m, pk, repaint = true)
    }

    private fun showMapKind() {
        val sat = settings.satellite
        findViewById<ImageView>(R.id.btnSat).imageTintList = ColorStateList.valueOf(if (sat) Palette.accent else Palette.icon)
        updateAttribution()
    }

    private fun flat(ring: List<Point>): DoubleArray {
        val out = DoubleArray(ring.size * 2)
        for ((i, pt) in ring.withIndex()) {
            out[i * 2] = pt.longitude()
            out[i * 2 + 1] = pt.latitude()
        }
        return out
    }

    // ---------------------------------------------------- the offline voice

    private val voiceHost = object : SettingsDialog.VoiceHost {
        override val neuralReady: Boolean get() = neural.ready

        override fun downloadVoice(progress: (Int, Int) -> Unit, done: (String?) -> Unit) {
            if (voiceLoading) return
            voiceLoading = true
            Thread {
                var error: String? = null
                try {
                    var shown = -1
                    voicePack.install { got, total ->
                        val mb = (got / 1_048_576L).toInt()
                        if (mb != shown) {
                            shown = mb
                            ui.post { progress(mb, (total / 1_048_576L).toInt()) }
                        }
                    }
                    Log.i(TAG, "voice pack installed")
                } catch (e: Exception) {
                    error = e.message ?: e.toString()
                    Log.w(TAG, "voice pack: $e")
                }
                ui.post {
                    voiceLoading = false
                    if (error == null) toast(getString(R.string.voice_ready))
                    done(error)
                }
            }.start()
        }
    }

    /** Once, after an update: offers to download the offline voice. */
    private fun offerVoice() {
        // the warnings come in the recorded voice: the big download is not worth offering then
        if (settings.voiceOffered || neural.ready || assistant.recorded.isNotEmpty()) return
        settings.voiceOffered = true
        Snackbar.make(findViewById<View>(R.id.root), getString(R.string.voice_offer, VoicePack.SIZE_MB), 15_000)
            .setAction(R.string.voice_get) {
                toast(getString(R.string.voice_downloading, 0, VoicePack.SIZE_MB))
                voiceHost.downloadVoice({ _, _ -> }, { error -> if (error != null) toast(getString(R.string.voice_failed, error)) })
            }
            .show()
    }

    // ---------------------------------------------------------------- theme
    private fun darkByLight(lux: Float): Boolean = if (lightDark) lux < LIGHT_ABOVE_LX else lux < DARK_BELOW_LX

    private fun wantDark(): Boolean = when (settings.theme) {
        "dark" -> true
        "time" -> {
            val c = java.util.Calendar.getInstance()
            settings.darkByTime(c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE))
        }
        "sensor" -> lightDark
        else -> false
    }

    /** Starts whatever the chosen theme mode has to watch: the clock or the light sensor. */
    private fun watchTheme() {
        ui.removeCallbacks(themeTick)
        ui.removeCallbacks(lightCheck)
        lightPending = false
        val sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        sensors.unregisterListener(lightListener)
        when (settings.theme) {
            "time" -> ui.postDelayed(themeTick, 30_000L)
            "sensor" -> {
                val light = sensors.getDefaultSensor(Sensor.TYPE_LIGHT)
                if (light != null) {
                    lastLux = -1f
                    sensors.registerListener(lightListener, light, SensorManager.SENSOR_DELAY_NORMAL)
                } else {
                    Log.i(TAG, "theme: the phone has no light sensor")
                }
            }
        }
        applyTheme()
    }

    private fun applyTheme(force: Boolean = false) {
        val dark = wantDark()
        if (dark == Palette.dark && !force) return
        Palette.dark = dark
        Log.i(TAG, "theme: " + (if (dark) "dark" else "light") + " (" + settings.theme + ")")
        paintPanels()
        val m = map
        val pk = info
        // while a style is still loading, the check at the end of its loading picks the change up
        if (m != null && pk != null && style != null && styleDark != dark) loadStyle(m, pk, repaint = true)
    }

    /** Repaints the panels over the map in the colours of the current theme. */
    private fun paintPanels() {
        val root = mapView.parent as? ViewGroup ?: return
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child !== mapView) Palette.apply(child)
        }
        val side = findViewById<ViewGroup>(R.id.sideButtons)
        for (i in 0 until side.childCount) Palette.round(side.getChildAt(i))
        updateTrafficButton()
        updateFlowButton()
        Palette.rim(findViewById<MaterialCardView>(R.id.searchCard))
        logRims()
        Log.i(TAG, "buttons: " + side.childCount + " round ones over the map, " + (if (Palette.dark) "dark with a rim" else "light"))
        // the travel modes: a chosen one keeps its light pill, so its text stays dark
        val modeText = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.parseColor("#22211F"), Palette.text),
        )
        for (id in intArrayOf(R.id.modeCar, R.id.modeWalk, R.id.modeBike)) {
            findViewById<MaterialButton>(id).setTextColor(modeText)
        }
        findViewById<View>(R.id.attribution).backgroundTintList =
            if (Palette.dark) ColorStateList.valueOf(Color.parseColor("#D91A1D21")) else null
        window.statusBarColor = Palette.land
        window.navigationBarColor = Palette.land
        val bars = WindowInsetsControllerCompat(window, window.decorView)
        bars.isAppearanceLightStatusBars = !Palette.dark
        bars.isAppearanceLightNavigationBars = !Palette.dark
        if (routeOn && trip == null && options.isNotEmpty()) buildOptionViews()
        if (::adapter.isInitialized) adapter.notifyDataSetChanged()
    }

    private fun dialogContext(): Context =
        ContextThemeWrapper(this, if (Palette.dark) R.style.Theme_PointB_Dark else R.style.Theme_PointB)

    private fun showSettings() {
        hideKeyboard()
        searchInput.clearFocus()
        val groups = (db?.groups?.values ?: emptyList()).filter { it.onMap }.map { it.id to groupLabel(it.id) }.sortedBy { it.second }
        SettingsDialog(
            this, settings, assistant, onTheme = { watchTheme() }, onAbout = { showAbout() }, voiceHost = voiceHost,
            groups = groups,
            onLayers = {
                refreshPois()
                drawTraffic()
            },
            onLanguage = { changeLanguage() },
            areaNow = settings.area,
            dataDate = info?.let { dataDate(it.version) } ?: "",
            albertaKeptMb = if (settings.area == DataPack.ALBERTA) 0 else (DataPack(this, DataPack.ALBERTA).sizeOnDisk() / 1_000_000L).toInt(),
            onArea = { chooseArea(it) },
            onCheckData = { checkForUpdate(force = true) },
            onDeleteAlberta = { deleteAlberta() },
            transitNote = transitNote(),
            transitReady = db?.hasTransit == true,
            onTransit = { transitChanged() },
        ).show()
    }

    /** The language was changed: the screen is made again in it, and the settings open where they were. */
    private fun changeLanguage(reopen: Boolean = true) {
        Log.i(TAG, "language: changed to " + settings.language)
        reopenSettings = reopen
        remade = true
        recreate()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val TAG = "PointB"

        /** The colours of the chosen route's line and of the lines of the other routes (as in the style of the map). */
        private const val ROUTE_COLOR = 0x4B7BFF
        private const val ROUTE_ALT_COLOR = 0xB9C6E6

        /** The line that names the sources of the map stays on it this long (the sources ask for five seconds at least). */
        private const val CREDITS_MS = 6000L

        /** The map has to stand this long before the work for the new view begins. */
        private const val LOOK_AROUND_MS = 230L

        /** The traffic along a route on the map is asked for again this often. */
        private const val JAM_REFRESH_MS = 120_000L
        private const val START_LAT = 51.0461
        private const val START_LON = -114.0652
        private const val TILT_3D = 50.0
        private const val FLAT_TILT = 8.0
        private const val ENTRANCE_ANIM_MS = 30_000L
        private const val INCIDENT_ID = -3L
        private const val CAMERA_ID = -4L
        private const val BUILDING_ID = -5L
        /** The traffic lines go under the first of these that the style has: under the 3D buildings and the route. */
        private val FLOW_ON_GROUND = listOf("building-3d", "bsel-3d", "trees-3d", "bsel-base", "cond-line", "event-line", "route-alt-casing", "route-casing")

        private val ADDR_FLOOR = Regex("""этаж (\d+)""")
        private val ADDR_LEVEL = Regex("""уровень (-?\d+)""")

        /** Set when the language is changed in the settings: the new screen opens them again. */
        private var reopenSettings = false
        private var remade = false
        /** Test aid: the area that was downloaded is shown at once, without the offer. */
        private var areaOpensItself = false

        /** A place of one of these kinds has a counter and a door from the street: the building is known by it. */
        private val STOREFRONT_GROUPS = setOf("grocery", "pharmacy", "fuel", "hotel", "food", "fastfood", "cafe", "bank", "bar", "shop", "auto", "mall")

        private val HOME_KINDS = setOf("house", "detached", "residential", "apartments", "terrace", "semidetached_house", "bungalow", "dormitory")
        // places that do not say what a building is
        private val MINOR_GROUPS = setOf("toilets", "atm", "charging", "area", "street", "park", "other")
        // a place of these kinds gives its name to the whole building
        private val CAMPUS_CATS = setOf("university", "college", "school", "stadium", "shopping mall", "mall")
        // ... and of these when the building has few tenants
        private val ANCHOR_CATS = setOf(
            "supermarket", "department store", "community centre", "library", "museum", "cinema", "theatre",
            "police", "fire station", "townhall", "courthouse", "sports centre", "kindergarten", "arena",
            "place of worship", "station", "bus station", "post office", "clinic", "fuel",
        )
        private const val ROOM_ID = -6L
        private const val TSTOP_ID = -7L
        private const val TBUS_ID = -8L

        /** The stops are drawn from this zoom on, the buses from this one. */
        private const val STOPS_ZOOM = 15.0
        private const val BUSES_ZOOM = 11.5

        /** The live places of the buses are asked for this often while they are shown. */
        private const val BUSES_EVERY_MS = 20_000L

        /** A stop lists the departures of the next this many minutes. */
        private const val DEPARTURES_AHEAD = 180
        private val FOOD = setOf(
            "restaurant", "cafe", "fast_food", "food_court", "bar", "pub", "ice_cream", "bakery", "confectionery",
            "coffee", "deli", "tea", "chocolate", "pastry",
        )
        private val SERVICE = setOf(
            "toilets", "toilet", "atm", "bank", "information", "elevator", "stairs", "pharmacy", "chemist",
            "post_office", "clinic", "doctors", "dentist", "lockers", "parking", "security", "reception",
        )
        private const val FOUND_MAX = 3000
        private const val FOLLOW = 1.0            // how stiffly the marker follows the fixes on a route (1/s)
        private const val FREE_FOLLOW = 1.3       // and without a route, where walking needs a quicker answer
        private const val COAST_MS = 2500L      // how long the marker drives on without a new fix
        private const val HEAD_M = 1200.0         // the stretch of a trip's line that is redrawn as the car moves
        private const val DARK_BELOW_LX = 15f     // dusk; a lit street at night is about this bright
        private const val LIGHT_ABOVE_LX = 60f
        /** Incidents are asked for again this often while the app is on the screen: the city renews its list every few minutes. */
        private const val TRAFFIC_REFRESH_MS = 2 * 60_000L

        /** How the city words a collision in its list of incidents. */
        private val CRASH_WORDS = Regex("vehicle incident|collision|pedestrian incident|motorcycle|rollover|MVC", RegexOption.IGNORE_CASE)
        private const val STALE_INCIDENTS_MS = 20 * 60_000L
        private const val ARROW_NEAR = 6.0      // pixels between the arrow's tip and the door
        private const val ARROW_FAR = 20.0
        private const val EMPTY_FC = "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
}
