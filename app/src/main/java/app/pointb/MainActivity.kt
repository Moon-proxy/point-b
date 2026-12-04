package app.pointb

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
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
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

class MainActivity : AppCompatActivity() {

    /** One end of a route. [isMe]: follow the phone's position instead of fixed coordinates. */
    private class Endpoint(val name: String, val lat: Double, val lon: Double, val isMe: Boolean)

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
    private lateinit var btnCall: MaterialButton
    private lateinit var btnSite: MaterialButton
    private lateinit var btn3d: TextView
    private lateinit var setupOverlay: View
    private lateinit var setupStatus: TextView
    private lateinit var setupProgress: LinearProgressIndicator
    private lateinit var setupRetry: View

    private lateinit var pack: DataPack
    private var info: DataPack.Info? = null
    private var db: SearchDb? = null
    private var map: MapLibreMap? = null
    private var style: Style? = null
    private lateinit var adapter: ResultsAdapter
    private lateinit var tracker: LocationTracker

    private val ui = Handler(Looper.getMainLooper())
    private val net: ExecutorService = Executors.newSingleThreadExecutor()
    private val dbExec: ExecutorService = Executors.newSingleThreadExecutor()

    private var searchGen = 0
    private var poiGen = 0
    private var followOnFirstFix = false
    private var selected: Place? = null
    private var pendingIntent: Intent? = null
    private var suppressSearch = false
    private var flatBuildings: Boolean? = null

    // route
    private val routeExec: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var router: Router? = null
    private var routeOn = false
    private var routeFrom: Endpoint? = null
    private var routeTo: Endpoint? = null
    private var routeMode = "auto"
    private var route: Router.Route? = null
    private var routeGen = 0
    private var routeWaitsForFix = false
    private var askedLocationForRoute = false
    /** Where the route passes traffic lights (lon, lat per junction); null when the data pack has none. */
    private var routeLights: List<DoubleArray>? = null

    // live road information: current incidents and traffic cameras (needs the network)
    private val imgExec: ExecutorService = Executors.newSingleThreadExecutor()
    private var trafficOn = true
    private var incidents: List<Traffic.Incident> = emptyList()
    private var cameras: List<Traffic.Camera> = emptyList()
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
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
        placeHours = findViewById(R.id.placeHours)
        placeEntrance = findViewById(R.id.placeEntrance)
        placeImage = findViewById(R.id.placeImage)
        btnTraffic = findViewById(R.id.btnTraffic)
        trafficOn = getSharedPreferences("pointb", Context.MODE_PRIVATE).getBoolean("traffic_on", true)
        chipsScroll = findViewById(R.id.chipsScroll)
        chipsRow = findViewById(R.id.chipsRow)
        routeCard = findViewById(R.id.routeCard)
        routeFromText = findViewById(R.id.routeFromText)
        routeToText = findViewById(R.id.routeToText)
        routeSummary = findViewById(R.id.routeSummary)
        routeDetail = findViewById(R.id.routeDetail)
        routeSteps = findViewById(R.id.routeSteps)
        routeModes = findViewById(R.id.routeModes)
        btnCall = findViewById(R.id.btnCall)
        btnSite = findViewById(R.id.btnSite)
        btn3d = findViewById(R.id.btn3d)
        setupOverlay = findViewById(R.id.setupOverlay)
        setupStatus = findViewById(R.id.setupStatus)
        setupProgress = findViewById(R.id.setupProgress)
        setupRetry = findViewById(R.id.setupRetry)

        mapView.onCreate(savedInstanceState)
        Icons.load(this)
        pack = DataPack(this)
        tracker = LocationTracker(this) { onLocation(it) }
        pendingIntent = intent

        setupSearchUi()
        setupButtons()
        setupBackHandling()

        val installed = pack.installed()
        if (installed != null) {
            info = installed
            startMap()
            // An update started by a previous instance of this activity may still be running.
            if (PackInstaller.running) PackInstaller.attach(installListener)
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
        if (style != null && trafficOn && SystemClock.elapsedRealtime() - incidentsFetchedAt > 120_000L) {
            refreshTraffic(announce = false)
        }
        if (tracker.hasPermission() && tracker.last != null) tracker.start()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        mapView.onPause()
        super.onPause()
    }

    override fun onStop() {
        started = false
        ui.removeCallbacks(trafficRunnable)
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
            showProgress(done, total, unpacking)
        }

        override fun onFinished(error: String?) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            when {
                error != null -> showInstallError(error)
                // An update on top of a running map: start clean with the new files.
                map != null -> recreate()
                else -> {
                    info = pack.installed()
                    if (info != null) startMap() else showInstallError("пакет повреждён")
                }
            }
        }
    }

    /**
     * First install (known == null: the manifest is fetched) or an update to a known newer
     * manifest. The work itself runs in [PackInstaller], which outlives this activity.
     */
    private fun installPack(known: JSONObject?) {
        setupOverlay.visibility = View.VISIBLE
        setupRetry.visibility = View.GONE
        setupProgress.isIndeterminate = true
        setupStatus.setText(R.string.setup_checking)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        PackInstaller.attach(installListener)
        PackInstaller.start(this, known)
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
        val urgent = force || current.routing == null || db?.hasSignals == false
        if (!urgent && now - prefs.getLong("update_checked", 0L) < 20 * 3600_000L) return
        net.execute {
            try {
                val remote = pack.remoteManifest()
                prefs.edit().putLong("update_checked", now).apply()
                if (remote.getString("version") != current.version) {
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        // without the road graph routes do not work: keep the offer on screen
                        val duration = if (urgent) Snackbar.LENGTH_INDEFINITE else 12_000
                        Snackbar.make(findViewById<View>(R.id.root), R.string.update_available, duration)
                            .setAction(R.string.update_action) { installPack(remote) }
                            .show()
                    }
                }
            } catch (e: Exception) {
                Log.i(TAG, "update check skipped: $e")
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
        settings.setCompassMargins(0, dp(84), dp(14), 0)

        m.setMinZoomPreference(8.5)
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
                applyBuildingMode(m.cameraPosition.tilt < FLAT_TILT)
                refreshPois()
                update3dLabel()
            }
        })
        m.addOnCameraMoveListener(object : MapLibreMap.OnCameraMoveListener {
            override fun onCameraMove() {
                // Raise the buildings as soon as the camera starts to tilt.
                if (flatBuildings == true && m.cameraPosition.tilt >= FLAT_TILT) applyBuildingMode(false)
            }
        })
        m.addOnMapClickListener(object : MapLibreMap.OnMapClickListener {
            override fun onMapClick(point: LatLng): Boolean {
                onMapTap(point)
                return true
            }
        })
        m.addOnMapLongClickListener(object : MapLibreMap.OnMapLongClickListener {
            override fun onMapLongClick(point: LatLng): Boolean {
                onMapLongPress(point)
                return true
            }
        })
    }

    private fun loadStyle(m: MapLibreMap, pk: DataPack.Info) {
        style = null
        val json = StyleLoader.load(this, pk.tiles)
        m.setStyle(Style.Builder().fromJson(json), object : Style.OnStyleLoaded {
            override fun onStyleLoaded(loaded: Style) {
                style = loaded
                addMarkerImages(loaded)
                flatBuildings = null
                applyBuildingMode(m.cameraPosition.tilt < FLAT_TILT)
                Log.i(TAG, "map ready, data " + pk.version)
                refreshPois()
                selected?.let { showPlace(it, moveCamera = false) }
                if (routeOn) drawRoute()
                drawTraffic()
                if (trafficOn) refreshTraffic(announce = false)
                tracker.last?.let { onLocation(it) }
                pendingIntent?.let { handleIntent(it) }
                pendingIntent = null
                checkForUpdate()
                ui.postDelayed({ logSymbolStats() }, 9000)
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
            st.addImage("t-cam", Icons.marker(this, "camera", Color.parseColor("#495057"), 22f))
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
        st.getLayer("building-3d")?.setProperties(PropertyFactory.visibility(if (flat) Property.NONE else Property.VISIBLE))
        st.getLayer("building-flat")?.setProperties(PropertyFactory.visibility(if (flat) Property.VISIBLE else Property.NONE))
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
        val minRank = when {
            zoom >= 17.6 -> 1
            zoom >= 16.8 -> 3
            zoom >= 15.7 -> 5
            zoom >= 14.5 -> 7
            zoom >= 13.0 -> 9
            else -> -1
        }
        val gen = ++poiGen
        if (minRank < 0) {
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
                val list = d.inBounds(s, wLon, n, eLon, minRank, 350)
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
            props.put("name", mapLabel(p.name))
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
        val live: List<Feature> = try {
            m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "inc-icon", "cam-icon")
        } catch (e: Exception) {
            emptyList()
        }
        // an incident wins over a camera standing at the same junction
        val hit = live.firstOrNull { it.getStringProperty("kind") == "inc" } ?: live.firstOrNull()
        if (hit != null && hit.hasProperty("i")) {
            val i = hit.getNumberProperty("i").toInt()
            if (hit.getStringProperty("kind") == "inc") {
                incidents.getOrNull(i)?.let { showPlace(incidentPlace(it), moveCamera = false) }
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
        adapter = ResultsAdapter { place ->
            hideKeyboard()
            hideResults()
            showPlace(place, moveCamera = true)
        }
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
        clearBtn.setOnClickListener {
            searchInput.setText("")
            hideResults()
            hidePlace()
        }
    }

    private fun runSearch(pickFirst: Boolean) {
        val d = db ?: return
        val q = searchInput.text.toString().trim()
        val gen = ++searchGen
        if (q.length < 2) {
            adapter.submit(emptyList())
            hideResults()
            return
        }
        val center = map?.cameraPosition?.target
        val me = tracker.last
        // Rank by distance from the user when we know where they are, otherwise from the map centre.
        val lat = me?.latitude ?: center?.latitude ?: START_LAT
        val lon = me?.longitude ?: center?.longitude ?: START_LON
        dbExec.execute {
            val rows: List<ResultsAdapter.Row> = try {
                d.search(q, lat, lon).map { toRow(it, d, lat, lon) }
            } catch (e: Exception) {
                Log.w(TAG, "search: $e")
                emptyList()
            }
            ui.post { showRows(gen, rows, pickFirst) }
        }
    }

    private fun toRow(p: Place, d: SearchDb, fromLat: Double, fromLon: Double): ResultsAdapter.Row {
        val g = d.groups[p.grp]
        val subtitle = if (p.isAddress) {
            p.addr.ifEmpty { getString(R.string.kind_address) }
        } else {
            listOf(g?.label ?: "", p.addr).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        val icon = if (p.isAddress) {
            Icons.marker(this, "pin", Color.parseColor("#495057"), 30f)
        } else {
            Icons.marker(this, p.grp, ResultsAdapter.parseColor(g?.color), 30f)
        }
        return ResultsAdapter.Row(p, subtitle, Geo.formatDistance(Geo.distanceM(fromLat, fromLon, p.lat, p.lon)), icon)
    }

    private fun showRows(gen: Int, rows: List<ResultsAdapter.Row>, pickFirst: Boolean) {
        if (gen != searchGen || isDestroyed) return
        adapter.submit(rows)
        emptyText.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        resultsList.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        val lp = resultsList.layoutParams
        lp.height = min(rows.size * dp(58) + dp(8), (resources.displayMetrics.heightPixels * 0.42f).toInt())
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
        for (def in chipDefs) {
            val chip = Chip(this)
            chip.text = getString(def.label)
            chip.isCheckable = false
            chip.chipBackgroundColor = ColorStateList.valueOf(Color.WHITE)
            chip.chipStrokeWidth = 0f
            chip.elevation = dp(3).toFloat()
            chip.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
            chip.chipIcon = BitmapDrawable(resources, Icons.marker(this, def.icon, ResultsAdapter.parseColor(groups[def.icon]?.color), 22f))
            chip.chipIconSize = dp(22).toFloat()
            chip.isChipIconVisible = true
            chip.setOnClickListener { runCategory(def) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(8)
            chipsRow.addView(chip, lp)
        }
    }

    /** The nearest places of a category around the middle of the map. */
    private fun runCategory(def: ChipDef) {
        val d = db ?: return
        hideKeyboard()
        ui.removeCallbacks(searchRunnable)
        suppressSearch = true
        searchInput.setText(getString(def.label))
        suppressSearch = false
        val gen = ++searchGen
        val center = map?.cameraPosition?.target
        val lat = center?.latitude ?: START_LAT
        val lon = center?.longitude ?: START_LON
        // "how far" is from the user when we know where they are
        val me = tracker.last
        val fromLat = me?.latitude ?: lat
        val fromLon = me?.longitude ?: lon
        dbExec.execute {
            val rows: List<ResultsAdapter.Row> = try {
                d.byGroups(def.groups, lat, lon).map { toRow(it, d, fromLat, fromLon) }
            } catch (e: Exception) {
                Log.w(TAG, "category: $e")
                emptyList()
            }
            ui.post {
                Log.i(TAG, "category " + def.icon + ": " + rows.size + " places")
                showRows(gen, rows, pickFirst = false)
            }
        }
    }

    private fun hideResults() {
        resultsCard.visibility = View.GONE
        chipsScroll.visibility = View.VISIBLE
        searchInput.clearFocus()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(searchInput.windowToken, 0)
    }

    // ----------------------------------------------------------- place card

    private fun showPlace(p: Place, moveCamera: Boolean) {
        selected = p
        val g = db?.groups?.get(p.grp)
        placeTitle.text = p.name
        val subtitle = when {
            p.id == INCIDENT_ID || p.id == CAMERA_ID -> p.cat
            p.isAddress && p.id < 0 && p.name == getString(R.string.point_on_map) -> ""
            p.isAddress -> getString(R.string.kind_address)
            else -> {
                val label = g?.label ?: ""
                val cat = p.cat.trim()
                if (cat.isNotEmpty() && !cat.equals(label, ignoreCase = true)) "$label · $cat" else label
            }
        }
        setTextOrGone(placeSubtitle, subtitle)
        setTextOrGone(placeAddress, p.addr)
        setTextOrGone(placeHours, if (p.hours.isEmpty()) "" else getString(R.string.hours_prefix, p.hours))
        btnCall.visibility = if (p.phone.isEmpty()) View.GONE else View.VISIBLE
        btnSite.visibility = if (p.web.isEmpty()) View.GONE else View.VISIBLE
        placeImage.setImageDrawable(null)
        placeImage.visibility = if (p.image.isEmpty()) View.GONE else View.VISIBLE
        if (p.image.isNotEmpty()) loadPicture(p)
        updateBottom()

        val grp = if (p.isAddress || db?.groups?.containsKey(p.grp) != true) "pin" else p.grp
        val props = JSONObject().put("name", mapLabel(p.name)).put("grp", grp)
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
        clearEntrances()
        setSource("sel", EMPTY_FC)
        updateBottom()
        refreshPois()
    }

    /** One card at the bottom at a time: the selected place, otherwise the route. */
    private fun updateBottom() {
        placeCard.visibility = if (selected != null) View.VISIBLE else View.GONE
        routeCard.visibility = if (selected == null && routeOn) View.VISIBLE else View.GONE
    }

    // -------------------------------------------- live incidents and cameras

    private fun incidentPlace(x: Traffic.Incident): Place {
        val kind = if (x.startedMs > 0) {
            getString(R.string.incident_kind, android.text.format.DateFormat.getTimeFormat(this).format(Date(x.startedMs)))
        } else {
            getString(R.string.incident_kind_no_time)
        }
        return Place(INCIDENT_ID, true, x.where.ifEmpty { x.what }, "pin", kind, x.what, "", "", "", x.lat, x.lon, 0)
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

    private fun updateTrafficButton() {
        btnTraffic.alpha = if (trafficOn) 1f else 0.5f
        btnTraffic.imageTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (trafficOn) R.color.brand else R.color.icon_grey),
        )
    }

    private fun drawTraffic() {
        if (!trafficOn) {
            setSource("traffic", EMPTY_FC)
            return
        }
        val features = JSONArray()
        for ((i, c) in cameras.withIndex()) features.put(feature(c.lon, c.lat, JSONObject().put("kind", "cam").put("i", i)))
        for ((i, x) in incidents.withIndex()) features.put(feature(x.lon, x.lat, JSONObject().put("kind", "inc").put("i", i)))
        setSource("traffic", JSONObject().put("type", "FeatureCollection").put("features", features).toString())
    }

    /** Fetch the current incidents (and the camera list once a day); repeats while the app is on screen. */
    private fun refreshTraffic(announce: Boolean) {
        if (!trafficOn) return
        ui.removeCallbacks(trafficRunnable)
        val dir = cacheDir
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
                if (gotCameras != null) cameras = gotCameras
                drawTraffic()
                Log.i(TAG, "traffic: " + incidents.size + " incidents, " + cameras.size + " cameras" +
                    (if (gotIncidents == null) " (no connection)" else ""))
                if (announce) {
                    if (gotIncidents == null) toast(R.string.traffic_offline)
                    else toast(getString(R.string.traffic_on, incidents.size, cameras.size))
                }
                if (started && trafficOn) ui.postDelayed(trafficRunnable, TRAFFIC_REFRESH_MS)
            }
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
        route = null
        routeLights = null
        routeWaitsForFix = false
        setSource("route", EMPTY_FC)
        updateBottom()
    }

    private fun resolve(e: Endpoint): DoubleArray? {
        if (!e.isMe) return doubleArrayOf(e.lat, e.lon)
        val l = tracker.last ?: return null
        return doubleArrayOf(l.latitude, l.longitude)
    }

    private fun requestRoute() {
        val gen = ++routeGen
        route = null
        routeLights = null
        routeWaitsForFix = false
        val from = routeFrom
        val to = routeTo
        routeFromText.text = getString(R.string.route_from_label, from?.name ?: getString(R.string.route_pick_from))
        routeToText.text = getString(R.string.route_to_label, to?.name ?: getString(R.string.route_pick_to))
        routeSteps.visibility = View.GONE
        updateBottom()
        drawRoute()
        if (from == null || to == null) {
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
        val pk = info
        val graph = pk?.routing
        val config = pk?.routingConfig
        if (pk == null || graph == null || config == null) {
            routeSummary.text = getString(R.string.route_failed)
            routeDetail.text = getString(R.string.route_need_data)
            checkForUpdate(force = true)
            return
        }
        fun inside(p: DoubleArray) = p[1] >= pk.bbox[0] && p[1] <= pk.bbox[2] && p[0] >= pk.bbox[1] && p[0] <= pk.bbox[3]
        if (!inside(a) || !inside(b)) {
            routeSummary.text = getString(R.string.route_failed)
            routeDetail.text = getString(R.string.route_outside) + " · " + straight
            return
        }
        routeSummary.text = getString(R.string.route_building)
        routeDetail.text = straight
        val mode = routeMode
        val appContext = applicationContext
        routeExec.execute {
            var result: Router.Route? = null
            var failure: Router.Failure? = null
            var lights: List<DoubleArray>? = null
            try {
                val engine = router ?: Router(appContext, graph, config).also { router = it }
                val found = engine.route(a[0], a[1], b[0], b[1], mode)
                result = found
                lights = try {
                    lightsAlong(found)
                } catch (e: Exception) {
                    Log.w(TAG, "traffic lights: $e")
                    null
                }
            } catch (e: Router.Failure) {
                failure = e
            } catch (e: Throwable) {
                failure = Router.Failure(Router.Reason.ENGINE, e.toString())
            }
            ui.post {
                if (gen != routeGen || isDestroyed) return@post
                val r = result
                if (r != null) {
                    route = r
                    val found = lights
                    routeLights = found
                    routeSummary.text = formatDuration(r.seconds) + " · " + Geo.formatDistance(r.meters)
                    routeDetail.text = if (found != null) {
                        getString(R.string.route_signals, found.size) + " · " + straight
                    } else {
                        straight
                    }
                    routeSteps.visibility = if (r.steps.isEmpty()) View.GONE else View.VISIBLE
                    Log.i(TAG, String.format(Locale.ROOT, "route: %.1f km, %.0f min, %d steps, mode %s, lights %s",
                        r.meters / 1000.0, r.seconds / 60.0, r.steps.size, mode, found?.size?.toString() ?: "unknown"))
                    drawRoute()
                    fitRoute(r)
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
                }
            }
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

    /** The route line (when there is one), its traffic lights and the A / B markers of the known ends. */
    private fun drawRoute() {
        val features = JSONArray()
        val r = route
        if (r != null && r.coords.size >= 4) {
            val line = JSONArray()
            var i = 0
            while (i + 1 < r.coords.size) {
                line.put(JSONArray().put(r.coords[i]).put(r.coords[i + 1]))
                i += 2
            }
            features.put(JSONObject().put("type", "Feature")
                .put("geometry", JSONObject().put("type", "LineString").put("coordinates", line))
                .put("properties", JSONObject()))
        }
        if (r != null) {
            routeLights?.forEach { features.put(feature(it[0], it[1], JSONObject().put("kind", "sig"))) }
        }
        if (routeOn) {
            routeFrom?.let { e -> resolve(e)?.let { features.put(feature(it[1], it[0], JSONObject().put("kind", "a"))) } }
            routeTo?.let { e -> resolve(e)?.let { features.put(feature(it[1], it[0], JSONObject().put("kind", "b"))) } }
        }
        setSource("route", JSONObject().put("type", "FeatureCollection").put("features", features).toString())
    }

    private fun fitRoute(r: Router.Route) {
        val m = map ?: return
        if (r.coords.size < 4) return
        val b = LatLngBounds.Builder()
        var i = 0
        while (i + 1 < r.coords.size) {
            b.include(LatLng(r.coords[i + 1], r.coords[i]))
            i += 2
        }
        try {
            val side = dp(48)
            val top = findViewById<View>(R.id.topPanel).bottom + dp(28)
            val bottom = (if (routeCard.height > 0) routeCard.height else dp(210)) + dp(56)
            m.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), 0.0, 0.0, side, top, side, bottom), 900)
        } catch (e: Exception) {
            Log.w(TAG, "fit route: $e")
        }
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
            m.animateCamera(CameraUpdateFactory.tiltTo(if (flat) TILT_3D else 0.0), 500)
        }
        findViewById<View>(R.id.btnLocate).setOnClickListener { locate() }
        findViewById<View>(R.id.attribution).setOnClickListener { showAbout() }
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
        AlertDialog.Builder(this)
            .setTitle(R.string.about_title)
            .setMessage(text)
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    resultsCard.visibility == View.VISIBLE -> hideResults()
                    placeCard.visibility == View.VISIBLE -> hidePlace()
                    routeOn -> clearRoute()
                    searchInput.text.isNotEmpty() -> searchInput.setText("")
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
        val ring = JSONArray()
        for (pt in Geo.circle(l.latitude, l.longitude, max(l.accuracy.toDouble(), 5.0))) {
            ring.put(JSONArray().put(pt[0]).put(pt[1]))
        }
        val acc = JSONObject().put("type", "Feature")
            .put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(ring)))
            .put("properties", JSONObject().put("kind", "accuracy"))
        val dot = feature(l.longitude, l.latitude, JSONObject().put("kind", "dot"))
        setSource("me", JSONObject().put("type", "FeatureCollection")
            .put("features", JSONArray().put(acc).put(dot)).toString())
        if (followOnFirstFix) {
            followOnFirstFix = false
            moveTo(l)
        }
        if (routeOn && routeWaitsForFix) requestRoute()
    }

    private fun moveTo(l: Location) {
        val m = map ?: return
        val cur = m.cameraPosition
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(l.latitude, l.longitude))
                    .zoom(max(cur.zoom, 16.0)).tilt(cur.tilt).bearing(cur.bearing).build(),
            ),
            800,
        )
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
                routeTo = Endpoint("B", b[0], b[1], false)
                routeOn = true
                hidePlace()
                requestRoute()
            }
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

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(res: Int) = Toast.makeText(this, res, Toast.LENGTH_SHORT).show()

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    companion object {
        private const val TAG = "PointB"
        private const val START_LAT = 51.0461
        private const val START_LON = -114.0652
        private const val TILT_3D = 50.0
        private const val FLAT_TILT = 8.0
        private const val ENTRANCE_ANIM_MS = 30_000L
        private const val INCIDENT_ID = -3L
        private const val CAMERA_ID = -4L
        private const val TRAFFIC_REFRESH_MS = 5 * 60_000L
        private const val STALE_INCIDENTS_MS = 20 * 60_000L
        private const val ARROW_NEAR = 6.0      // pixels between the arrow's tip and the door
        private const val ARROW_FAR = 20.0
        private const val EMPTY_FC = "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
}
