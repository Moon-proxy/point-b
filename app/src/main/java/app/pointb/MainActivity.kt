package app.pointb

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.PointF
import android.graphics.RectF
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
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
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

class MainActivity : AppCompatActivity() {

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
    private lateinit var placeActions: View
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
    private var fontsDir: java.io.File? = null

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
        placeActions = findViewById(R.id.placeActions)
        btnCall = findViewById(R.id.btnCall)
        btnSite = findViewById(R.id.btnSite)
        btn3d = findViewById(R.id.btn3d)
        setupOverlay = findViewById(R.id.setupOverlay)
        setupStatus = findViewById(R.id.setupStatus)
        setupProgress = findViewById(R.id.setupProgress)
        setupRetry = findViewById(R.id.setupRetry)

        mapView.onCreate(savedInstanceState)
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

    private fun checkForUpdate() {
        val current = info ?: return
        val prefs = getSharedPreferences("pointb", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("update_checked", 0L) < 20 * 3600_000L) return
        net.execute {
            try {
                val remote = pack.remoteManifest()
                prefs.edit().putLong("update_checked", now).apply()
                if (remote.getString("version") != current.version) {
                    ui.post {
                        if (isFinishing || isDestroyed) return@post
                        Snackbar.make(findViewById<View>(R.id.root), R.string.update_available, 12_000)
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
            .zoom(15.6)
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
    }

    private fun loadStyle(m: MapLibreMap, pk: DataPack.Info) {
        style = null
        val json = StyleLoader.load(this, pk.tiles, fontsDir)
        m.setStyle(Style.Builder().fromJson(json), object : Style.OnStyleLoaded {
            override fun onStyleLoaded(loaded: Style) {
                style = loaded
                flatBuildings = null
                applyBuildingMode(m.cameraPosition.tilt < FLAT_TILT)
                Log.i(TAG, "map ready, data " + pk.version + ", glyphs " + (if (fontsDir == null) "asset" else "file"))
                refreshPois()
                selected?.let { showPlace(it, moveCamera = false) }
                tracker.last?.let { onLocation(it) }
                pendingIntent?.let { handleIntent(it) }
                pendingIntent = null
                checkForUpdate()
                ui.postDelayed({ logSymbolStats() }, 9000)
            }
        })
    }

    /** Diagnostics for the smoke test: how many labels the engine has actually placed. */
    private fun logSymbolStats() {
        val m = map ?: return
        if (style == null) return
        try {
            val all = RectF(0f, 0f, mapView.width.toFloat(), mapView.height.toFloat())
            val placed = m.queryRenderedFeatures(
                all, "road-name-minor", "road-name-mid", "road-name-major", "housenumber",
                "place-suburb", "place-neighbourhood", "poi-label",
            ).size
            val dots = m.queryRenderedFeatures(all, "poi-dot").size
            val glyph = assets.open("fonts/NotoSans-Regular/0-255.pbf").use { it.readBytes().size }
            Log.i(TAG, "diag: labels placed=$placed, dots=$dots, glyph asset bytes=$glyph, " +
                "glyphs=" + (if (fontsDir == null) "asset" else "file") + ", zoom=" + m.cameraPosition.zoom)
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
            zoom >= 17.0 -> 1
            zoom >= 16.3 -> 3
            zoom >= 15.5 -> 5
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
        for (p in list) {
            val props = JSONObject()
            props.put("id", p.id)
            props.put("name", mapLabel(p.name))
            props.put("rank", p.rank)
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
        val feats: List<Feature> = try {
            m.queryRenderedFeatures(RectF(pt.x - r, pt.y - r, pt.x + r, pt.y + r), "poi-dot", "poi-label")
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
                d.search(q, lat, lon).map { p ->
                    val g = d.groups[p.grp]
                    val subtitle = if (p.isAddress) {
                        getString(R.string.kind_address)
                    } else {
                        listOf(g?.label ?: "", p.addr).filter { it.isNotEmpty() }.joinToString(" · ")
                    }
                    ResultsAdapter.Row(
                        p, subtitle,
                        Geo.formatDistance(Geo.distanceM(lat, lon, p.lat, p.lon)),
                        ResultsAdapter.parseColor(if (p.isAddress) "#343a40" else g?.color),
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "search: $e")
                emptyList()
            }
            ui.post {
                if (gen != searchGen) return@post
                adapter.submit(rows)
                emptyText.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
                resultsList.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
                val lp = resultsList.layoutParams
                lp.height = min(rows.size * dp(58) + dp(8), (resources.displayMetrics.heightPixels * 0.42f).toInt())
                resultsList.layoutParams = lp
                resultsList.scrollToPosition(0)
                resultsCard.visibility = View.VISIBLE
                if (pickFirst && rows.isNotEmpty()) {
                    hideKeyboard()
                    hideResults()
                    showPlace(rows[0].place, moveCamera = true)
                }
            }
        }
    }

    private fun hideResults() {
        resultsCard.visibility = View.GONE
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
        val subtitle = if (p.isAddress) {
            getString(R.string.kind_address)
        } else {
            val label = g?.label ?: ""
            val cat = p.cat.trim()
            if (cat.isNotEmpty() && !cat.equals(label, ignoreCase = true)) "$label · $cat" else label
        }
        setTextOrGone(placeSubtitle, subtitle)
        setTextOrGone(placeAddress, if (p.isAddress) "" else p.addr)
        setTextOrGone(placeHours, if (p.hours.isEmpty()) "" else getString(R.string.hours_prefix, p.hours))
        btnCall.visibility = if (p.phone.isEmpty()) View.GONE else View.VISIBLE
        btnSite.visibility = if (p.web.isEmpty()) View.GONE else View.VISIBLE
        placeActions.visibility = if (p.phone.isEmpty() && p.web.isEmpty()) View.GONE else View.VISIBLE
        placeCard.visibility = View.VISIBLE

        val props = JSONObject().put("name", mapLabel(p.name))
        setSource("sel", JSONObject().put("type", "FeatureCollection")
            .put("features", JSONArray().put(feature(p.lon, p.lat, props))).toString())

        if (moveCamera) {
            val m = map ?: return
            val cur = m.cameraPosition
            val zoom = when {
                p.grp == "area" -> 14.5
                p.grp == "street" -> max(cur.zoom, 15.5)
                else -> max(cur.zoom, 17.0)
            }
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(zoom).tilt(cur.tilt).bearing(cur.bearing).build(),
                ),
                900,
            )
        }
    }

    private fun hidePlace() {
        selected = null
        placeCard.visibility = View.GONE
        setSource("sel", EMPTY_FC)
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
     */
    private fun handleIntent(intent: Intent) {
        // --es glyphs file|asset : where the map engine reads the bundled fonts from
        val glyphs = intent.getStringExtra("glyphs")
        if (glyphs != null && (glyphs == "file") != (fontsDir != null)) {
            intent.removeExtra("glyphs")
            val m = map
            val pk = info
            if (m != null && pk != null) {
                dbExec.execute {
                    val dir = if (glyphs == "file") StyleLoader.extractFonts(this) else null
                    ui.post {
                        fontsDir = dir
                        pendingIntent = intent
                        loadStyle(m, pk)
                    }
                }
                return
            }
        }
        // --es style demo : load the engine's public demo style (a rendering control for tests)
        if (intent.getStringExtra("style") == "demo") {
            val m = map ?: return
            style = null
            m.setLatLngBoundsForCameraTarget(null)
            m.setMinZoomPreference(0.0)
            m.setStyle(Style.Builder().fromUri("https://demotiles.maplibre.org/style.json"))
            m.cameraPosition = CameraPosition.Builder().target(LatLng(48.0, 10.0)).zoom(3.2).tilt(0.0).bearing(0.0).build()
            Log.i(TAG, "control: demo style requested")
            return
        }
        val cam = intent.getStringExtra("cam")
        if (cam != null) {
            val parts = cam.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            if (parts.size >= 3) {
                map?.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(parts[0], parts[1])).zoom(parts[2])
                    .tilt(if (parts.size >= 4) parts[3] else 0.0).bearing(0.0).build()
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
        private const val EMPTY_FC = "{\"type\":\"FeatureCollection\",\"features\":[]}"
    }
}
