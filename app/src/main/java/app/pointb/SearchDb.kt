package app.pointb

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.Closeable
import java.io.File
import java.text.Normalizer
import java.util.Locale

/**
 * Read-only access to the offline search database from the data pack
 * (see pipeline/build_search.py for the schema).
 */
class SearchDb(file: File) : Closeable {

    private val db: SQLiteDatabase = SQLiteDatabase.openDatabase(
        file.path, null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    )

    val groups: Map<String, Group>
    val meta: Map<String, String>
    private val hiddenGroups: String

    // Packs built before a column existed are still readable: the column is simply absent.
    private val hasBuildings: Boolean = columns("poi").contains("bld") && columns("entr").isNotEmpty()
    private val hasTail: Boolean = columns("addr").contains("tail")
    /** False for a data pack built before traffic lights were collected. */
    val hasSignals: Boolean = columns("sig").contains("brg")
    /** False for a data pack built before e-mail addresses were collected. */
    private val hasEmail: Boolean = columns("poi").contains("email")
    private val poiCols: String = (if (hasBuildings) "$POI_COLS, p.bld" else POI_COLS) + (if (hasEmail) ", p.email" else "")
    private val addrCols: String = "a.id, a.label, a.lat, a.lon" + if (hasTail) ", a.tail" else ""

    private fun columns(table: String): Set<String> {
        val out = HashSet<String>()
        try {
            db.rawQuery("PRAGMA table_info($table)", null).use { c ->
                while (c.moveToNext()) out.add(c.getString(1))
            }
        } catch (e: Exception) {
        }
        return out
    }

    init {
        val g = HashMap<String, Group>()
        db.rawQuery("SELECT id, label, color, rank, map FROM grp", null).use { c ->
            while (c.moveToNext()) {
                g[c.getString(0)] = Group(c.getString(0), c.getString(1), c.getString(2), c.getInt(3), c.getInt(4) != 0)
            }
        }
        groups = g
        val m = HashMap<String, String>()
        db.rawQuery("SELECT key, value FROM meta", null).use { c ->
            while (c.moveToNext()) m[c.getString(0)] = c.getString(1) ?: ""
        }
        meta = m
        hiddenGroups = g.values.filter { !it.onMap }.joinToString(",") { "'" + it.id.replace("'", "") + "'" }
    }

    override fun close() {
        db.close()
    }

    fun poi(id: Long): Place? =
        db.rawQuery("SELECT $poiCols FROM poi p WHERE p.id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) readPoi(c) else null
        }

    /** Places to draw as dots for the visible part of the map. */
    fun inBounds(south: Double, west: Double, north: Double, east: Double, minRank: Int, limit: Int, only: Set<String>): List<Place> {
        val chosen = only.filter { it.all { ch -> ch.isLetterOrDigit() || ch == '_' } }
        if (chosen.isEmpty()) return emptyList()
        val notIn = "AND p.grp IN (" + chosen.joinToString(",") { "'$it'" } + ")"
        val sql = "SELECT $poiCols FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? " +
            "AND p.rank >= $minRank $notIn ORDER BY p.rank DESC LIMIT $limit"
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString())
        val out = ArrayList<Place>()
        db.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(readPoi(c)) }
        return out
    }

    /** False for a data pack built before enforcement cameras were collected. */
    val hasCameras: Boolean = columns("cam").contains("dir")

    fun cameras(): List<Enforcement.Camera> {
        if (!hasCameras) return emptyList()
        val out = ArrayList<Enforcement.Camera>()
        db.rawQuery("SELECT lat, lon, kind, dir, name, src FROM cam", null).use { c ->
            while (c.moveToNext()) {
                out.add(Enforcement.Camera(c.getDouble(0), c.getDouble(1), c.getString(2) ?: "red", c.getDouble(3),
                    c.getString(4) ?: "", c.getString(5) ?: ""))
            }
        }
        return out
    }

    /** How many places a search by name finds in the whole data pack. */
    fun countByName(query: String): Int {
        val tokens = tokenize(query)
        if (tokens.isEmpty() || (tokens.size == 1 && tokens[0].length < 2)) return 0
        return try {
            db.rawQuery("SELECT count(*) FROM poi_fts WHERE poi_fts MATCH ?", arrayOf(matchExpression(tokens))).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        } catch (e: Exception) {
            0
        }
    }

    /** Every place a search by name finds, wherever it is ("all TD banks"). */
    fun allByName(query: String, limit: Int): List<Place> {
        val tokens = tokenize(query)
        if (tokens.isEmpty() || (tokens.size == 1 && tokens[0].length < 2)) return emptyList()
        val out = ArrayList<Place>()
        val sql = "SELECT $poiCols FROM poi_fts JOIN poi p ON p.id = poi_fts.docid WHERE poi_fts MATCH ? LIMIT $limit"
        db.rawQuery(sql, arrayOf(matchExpression(tokens))).use { c -> while (c.moveToNext()) out.add(readPoi(c)) }
        return out
    }

    /** House numbers for the visible part of the map: lat, lon and the number itself. */
    fun houseNumbers(south: Double, west: Double, north: Double, east: Double, limit: Int): List<Triple<Double, Double, String>> {
        val out = ArrayList<Triple<Double, Double, String>>()
        val seen = HashSet<String>()
        val sql = "SELECT lat, lon, label FROM addr WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? LIMIT $limit"
        db.rawQuery(sql, arrayOf(south.toString(), north.toString(), west.toString(), east.toString())).use { c ->
            while (c.moveToNext()) {
                val label = c.getString(2) ?: continue
                val number = label.substringBefore(' ')
                if (number.isEmpty() || !number[0].isDigit() || number.length > 7) continue
                val lat = c.getDouble(0)
                val lon = c.getDouble(1)
                // one label for the units and the entrances that share a spot
                if (seen.add(number + "@" + Math.round(lat * 20000) + "," + Math.round(lon * 12000))) out.add(Triple(lat, lon, number))
            }
        }
        return out
    }

    /** Full-text search over places and addresses, ordered for a user standing at [lat], [lon]. */
    fun search(query: String, lat: Double, lon: Double): List<Place> {
        val tokens = tokenize(query)
        if (tokens.isEmpty()) return emptyList()
        if (tokens.size == 1 && tokens[0].length < 2) return emptyList()
        val match = matchExpression(tokens)
        val qNorm = tokens.joinToString(" ")

        val pois = ArrayList<Pair<Double, Place>>()
        val poiSql = "SELECT $poiCols FROM poi_fts JOIN poi p ON p.id = poi_fts.docid " +
            "WHERE poi_fts MATCH ? ORDER BY $NEAR LIMIT 300"
        try {
            db.rawQuery(poiSql, arrayOf(match, lat.toString(), lat.toString(), lon.toString(), lon.toString())).use { c ->
                while (c.moveToNext()) {
                    val p = readPoi(c)
                    pois.add(scorePoi(p, tokens, qNorm, lat, lon) to p)
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("PointB", "poi search failed for '$match': $e")
        }
        pois.sortByDescending { it.first }

        val addrs = ArrayList<Pair<Double, Place>>()
        val addrSql = "SELECT $addrCols FROM addr_fts JOIN addr a ON a.id = addr_fts.docid " +
            "WHERE addr_fts MATCH ? ORDER BY ((a.lat - ?) * (a.lat - ?) + (a.lon - ?) * (a.lon - ?) * 0.4) LIMIT 200"
        try {
            db.rawQuery(addrSql, arrayOf(match, lat.toString(), lat.toString(), lon.toString(), lon.toString())).use { c ->
                while (c.moveToNext()) {
                    val p = readAddress(c)
                    addrs.add(scoreAddress(p, tokens, lat, lon) to p)
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("PointB", "address search failed for '$match': $e")
        }
        addrs.sortByDescending { it.first }

        // "800 macleod" and a postal code ("t2g 2m3", "t2g2m3") ask for an address first
        val numberFirst = tokens[0][0].isDigit() || POSTAL_START.matches(tokens[0])
        val out = ArrayList<Place>()
        if (numberFirst) {
            addrs.take(12).mapTo(out) { it.second }
            pois.take(12).mapTo(out) { it.second }
        } else {
            pois.take(24).mapTo(out) { it.second }
            addrs.take(6).mapTo(out) { it.second }
        }
        return out
    }

    private fun scorePoi(p: Place, tokens: List<String>, qNorm: String, lat: Double, lon: Double): Double {
        val name = normalize(p.name)
        val words = name.split(' ')
        var s = 0.0
        // A place without a name of its own carries its category as the name ("Аптека");
        // matching that is a category match, not a name match.
        val generic = name == normalize(groups[p.grp]?.label ?: "")
        if (!generic) {
            if (name == qNorm) s += 100 else if (name.startsWith(qNorm)) s += 60
            var hit = 0
            for (t in tokens) if (words.any { it.startsWith(t) }) hit++
            s += hit * 15
            if (hit == tokens.size) s += 30
        }
        s += p.rank * 2
        val km = Geo.distanceM(lat, lon, p.lat, p.lon) / 1000.0
        s -= minOf(km, 40.0) * 2.0
        return s
    }

    private fun scoreAddress(p: Place, tokens: List<String>, lat: Double, lon: Double): Double {
        val words = normalize(p.name).split(' ')
        val tail = normalize(p.addr).split(' ')
        var s = 0.0
        if (words.isNotEmpty() && words[0] == tokens[0]) s += 50
        var exact = 0
        for (t in tokens) if (words.contains(t) || tail.contains(t)) exact++
        s += exact * 10
        val km = Geo.distanceM(lat, lon, p.lat, p.lon) / 1000.0
        s -= minOf(km, 40.0)
        return s
    }

    private fun readPoi(c: Cursor): Place = Place(
        id = c.getLong(0), isAddress = false, name = c.getString(1) ?: "", grp = c.getString(2) ?: "other",
        cat = c.getString(3) ?: "", addr = c.getString(4) ?: "", phone = c.getString(5) ?: "",
        web = c.getString(6) ?: "", hours = c.getString(7) ?: "",
        lat = c.getDouble(8), lon = c.getDouble(9), rank = c.getInt(10),
        bld = if (hasBuildings) c.getLong(11) else 0L,
        email = if (hasEmail) c.getString(if (hasBuildings) 12 else 11) ?: "" else "",
    )

    private fun readAddress(c: Cursor): Place = Place(
        id = c.getLong(0), isAddress = true, name = c.getString(1) ?: "", grp = "pin", cat = "",
        addr = if (hasTail) c.getString(4) ?: "" else "", phone = "", web = "", hours = "",
        lat = c.getDouble(2), lon = c.getDouble(3), rank = 0,
    )

    /**
     * The nearest places of the given groups around a point (category buttons under the search box).
     * The search area grows until enough places are found.
     */
    fun byGroups(groupIds: List<String>, lat: Double, lon: Double, want: Int = 30): List<Place> {
        val ids = groupIds.filter { it.all { ch -> ch.isLetterOrDigit() || ch == '_' } }
        if (ids.isEmpty()) return emptyList()
        val inList = ids.joinToString(",") { "'$it'" }
        var out: ArrayList<Place> = ArrayList()
        for (half in doubleArrayOf(0.025, 0.07, 0.2, 1.5)) {
            val sql = "SELECT $poiCols FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? " +
                "AND p.grp IN ($inList) ORDER BY $NEAR LIMIT 60"
            val args = arrayOf(
                (lat - half).toString(), (lat + half).toString(),
                (lon - half * 1.6).toString(), (lon + half * 1.6).toString(),
                lat.toString(), lat.toString(), lon.toString(), lon.toString(),
            )
            out = ArrayList()
            db.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(readPoi(c)) }
            if (out.size >= want) break
        }
        return out
    }

    /** Places of the given groups inside a part of the map, the ones nearest to its middle first. */
    fun byGroupsIn(groupIds: List<String>, south: Double, west: Double, north: Double, east: Double, limit: Int): List<Place> {
        val ids = groupIds.filter { it.all { ch -> ch.isLetterOrDigit() || ch == '_' } }
        if (ids.isEmpty()) return emptyList()
        val inList = ids.joinToString(",") { "'$it'" }
        val lat = (south + north) / 2
        val lon = (west + east) / 2
        val sql = "SELECT $poiCols FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? " +
            "AND p.grp IN ($inList) ORDER BY $NEAR LIMIT $limit"
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString(),
            lat.toString(), lat.toString(), lon.toString(), lon.toString())
        val out = ArrayList<Place>()
        db.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(readPoi(c)) }
        return out
    }

    /**
     * The organisations that share a building with [p]: the ones with the same street address
     * (a place's address is "number street #unit, town"), and the ones the map puts inside the
     * same building outline.
     */
    fun inBuilding(p: Place, limit: Int = 400): List<Place> {
        val found = LinkedHashMap<Long, Place>()
        val key = addressKey(p)
        if (key != null) {
            val sql = "SELECT $poiCols FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? " +
                "AND p.addr LIKE ? LIMIT $limit"
            val args = arrayOf((p.lat - 0.003).toString(), (p.lat + 0.003).toString(),
                (p.lon - 0.005).toString(), (p.lon + 0.005).toString(), key.replace("%", "").replace("_", " ") + "%")
            db.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) {
                    val q = readPoi(c)
                    // "620 Main Street" must not take in "620 Main Street North" or number 6200
                    val rest = q.addr.drop(key.length)
                    if (rest.isEmpty() || rest.startsWith(",") || rest.startsWith(" #") || rest.startsWith(" ·")) found[q.id] = q
                }
            }
        }
        if (hasBuildings && p.bld > 0) {
            db.rawQuery("SELECT $poiCols FROM poi p WHERE p.bld = ? LIMIT $limit", arrayOf(p.bld.toString())).use { c ->
                while (c.moveToNext()) {
                    val q = readPoi(c)
                    found[q.id] = q
                }
            }
        }
        if (!p.isAddress) found.remove(p.id)
        return found.values.sortedBy { it.name.lowercase(Locale.ROOT) }
    }

    /** "620 McKenzie Towne Drive SE" of a place or of an address; null when there is no house number. */
    private fun addressKey(p: Place): String? {
        val line = if (p.isAddress) p.name else p.addr.substringBefore(",").substringBefore(" #").substringBefore(" ·")
        val t = line.trim()
        return if (t.length >= 5 && t[0].isDigit() && t.contains(' ')) t else null
    }

    /** False for a data pack built before the city's trees were collected. */
    val hasTrees: Boolean = columns("tree").contains("k")

    /** The city's trees in a part of the map: lon, lat and the kind (0..2 leafy, 3..5 conifer, by size). */
    fun treesIn(south: Double, west: Double, north: Double, east: Double, limit: Int): List<DoubleArray> {
        if (!hasTrees) return emptyList()
        val out = ArrayList<DoubleArray>()
        val args = arrayOf(Math.round(south * 1e6).toString(), Math.round(north * 1e6).toString(),
            Math.round(west * 1e6).toString(), Math.round(east * 1e6).toString())
        db.rawQuery("SELECT lat, lon, k FROM tree WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? LIMIT $limit", args).use { c ->
            while (c.moveToNext()) out.add(doubleArrayOf(c.getLong(1) / 1e6, c.getLong(0) / 1e6, c.getInt(2).toDouble()))
        }
        return out
    }

    /** False for a data pack built before stop signs were collected. */
    val hasStops: Boolean = columns("stop").contains("brg")

    /** Stop signs in a part of the map: lat, lon and the direction of travel that has to stop. */
    fun stopsIn(south: Double, west: Double, north: Double, east: Double): List<DoubleArray> {
        if (!hasStops) return emptyList()
        val out = ArrayList<DoubleArray>()
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString())
        db.rawQuery("SELECT lat, lon, brg FROM stop WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?", args).use { c ->
            while (c.moveToNext()) out.add(doubleArrayOf(c.getDouble(0), c.getDouble(1), c.getDouble(2)))
        }
        return out
    }

    // ------------------------------------------------------------ public transport

    /** False for a data pack built before public transport was put into it. */
    val hasTransit: Boolean = columns("tstop").contains("code") && columns("ttime").contains("times")

    /**
     * A stop: [code] is the number riders know it by, [sid] the name the agency's data (and its
     * live feeds) call it; [routes] the numbers of the routes that call, in order.
     */
    class TStop(val id: Int, val code: String, val name: String, val lat: Double, val lon: Double, val routes: List<String>,
                val train: Boolean, val sid: String)

    /** The first packs with public transport did not keep the agency's own name of a stop: there it is the stop's number. */
    private val stopCols: String = "id, code, name, lat, lon, routes, kind" + if (columns("tstop").contains("sid")) ", sid" else ", code"

    /** A route: its number as riders know it, its name; [train]: light rail, not a bus. */
    class TRoute(val id: Int, val short: String, val name: String, val train: Boolean)

    /** A departure from a stop: in how many minutes from now, and at what time of the day (minutes after midnight). */
    class Departure(val route: String, val train: Boolean, val head: String, val minutes: Int, val clock: Int)

    private fun readStop(c: Cursor): TStop =
        // a route may be in the list once for each edition of the timetable: each number once
        TStop(c.getInt(0), c.getString(1), c.getString(2), c.getDouble(3), c.getDouble(4),
            c.getString(5).split(',').filter { it.isNotEmpty() }.distinct(), c.getInt(6) == 0, c.getString(7))

    /** The stops in a part of the map, the train stations first. */
    fun transitStopsIn(south: Double, west: Double, north: Double, east: Double, limit: Int): List<TStop> {
        if (!hasTransit) return emptyList()
        val out = ArrayList<TStop>()
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString(), limit.toString())
        db.rawQuery("SELECT $stopCols FROM tstop WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? " +
            "ORDER BY kind, id LIMIT ?", args).use { c ->
            while (c.moveToNext()) out.add(readStop(c))
        }
        return out
    }

    fun transitStop(id: Int): TStop? {
        if (!hasTransit) return null
        return db.rawQuery("SELECT $stopCols FROM tstop WHERE id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) readStop(c) else null
        }
    }

    /** The stop nearest to a point, within some hundreds of metres. */
    fun transitStopNear(lat: Double, lon: Double): TStop? =
        transitStopsIn(lat - 0.004, lon - 0.006, lat + 0.004, lon + 0.006, 400)
            .minByOrNull { (it.lat - lat) * (it.lat - lat) + (it.lon - lon) * (it.lon - lon) * 0.4 }

    /** The routes by the name the transit agency gives them in its data (its "route id"). */
    val transitRoutes: Map<String, TRoute> by lazy {
        val out = HashMap<String, TRoute>()
        if (hasTransit) {
            try {
                db.rawQuery("SELECT id, rid, short, name, kind FROM troute", null).use { c ->
                    while (c.moveToNext()) out[c.getString(1)] = TRoute(c.getInt(0), c.getString(2), c.getString(3), c.getInt(4) == 0)
                }
            } catch (e: Exception) {
            }
        }
        out
    }

    private val transitRoutesById: Map<Int, TRoute> by lazy { transitRoutes.values.associateBy { it.id } }

    private val transitHeads: Map<Int, String> by lazy {
        val out = HashMap<Int, String>()
        if (hasTransit) {
            try {
                db.rawQuery("SELECT id, text FROM thead", null).use { c ->
                    while (c.moveToNext()) out[c.getInt(0)] = c.getString(1)
                }
            } catch (e: Exception) {
            }
        }
        out
    }

    /** The route and the destination of a trip the live data names; null for a trip the timetable of this pack does not know. */
    fun transitTrip(tripId: String): Pair<TRoute, String>? {
        if (!hasTransit || tripId.isEmpty()) return null
        return db.rawQuery("SELECT route, head FROM ttrip WHERE tid = ?", arrayOf(tripId)).use { c ->
            if (!c.moveToFirst()) return@use null
            val route = transitRoutesById[c.getInt(0)] ?: return@use null
            Pair(route, transitHeads[c.getInt(1)] ?: "")
        }
    }

    /** The kinds of day ("services") that run on a date (20261224; [weekday]: 0 Monday). */
    private fun servicesOn(date: Int, weekday: Int): Set<Int> {
        val exceptions = HashMap<Int, Int>()
        db.rawQuery("SELECT svc, kind FROM tsvcx WHERE day = ?", arrayOf(date.toString())).use { c ->
            while (c.moveToNext()) exceptions[c.getInt(0)] = c.getInt(1)
        }
        val out = HashSet<Int>()
        db.rawQuery("SELECT id, days, first, last FROM tsvc", null).use { c ->
            while (c.moveToNext()) {
                if (TransitLive.runs(c.getInt(1), c.getInt(2), c.getInt(3), exceptions[c.getInt(0)] ?: 0, date, weekday)) out.add(c.getInt(0))
            }
        }
        return out
    }

    /**
     * The next departures from a stop by the timetable. [dates] and [weekdays]: yesterday,
     * today and tomorrow (trips that began before midnight still run after it); [now]: minutes
     * after today's midnight. Of each route and destination the next [each] departures, all
     * within [ahead] minutes, the soonest first.
     */
    fun departures(stop: Int, dates: IntArray, weekdays: IntArray, now: Int, ahead: Int, each: Int): List<Departure> {
        if (!hasTransit) return emptyList()
        val running = Array(3) { servicesOn(dates[it], weekdays[it]) }
        val found = HashMap<String, ArrayList<Departure>>()
        db.rawQuery("SELECT route, head, svc, times FROM ttime WHERE stop = ?", arrayOf(stop.toString())).use { c ->
            while (c.moveToNext()) {
                val route = transitRoutesById[c.getInt(0)] ?: continue
                val head = transitHeads[c.getInt(1)] ?: ""
                val svc = c.getInt(2)
                var times: IntArray? = null
                for (day in 0..2) {
                    if (svc !in running[day]) continue
                    val list = times ?: TransitLive.unpack(c.getBlob(3)).also { times = it }
                    val shift = (day - 1) * 1440
                    for (t in list) {
                        val wait = t + shift - now
                        if (wait < 0 || wait > ahead) continue
                        // the same bus under two editions of the timetable is one bus
                        val key = route.short + "\u0000" + head
                        val group = found.getOrPut(key) { ArrayList() }
                        if (group.none { it.minutes == wait }) group.add(Departure(route.short, route.train, head, wait, ((t + shift) % 1440 + 1440) % 1440))
                    }
                }
            }
        }
        val out = ArrayList<Departure>()
        for (group in found.values) out.addAll(group.sortedBy { it.minutes }.take(each))
        out.sortBy { it.minutes }
        return out
    }

    /** The days the timetable of this pack holds for, as 20261130 and 20270314; null when it has none. */
    val transitDates: Pair<Int, Int>? by lazy {
        val a = meta["transit_first"]?.toIntOrNull() ?: 0
        val b = meta["transit_last"]?.toIntOrNull() ?: 0
        if (hasTransit && a > 0 && b > 0) Pair(a, b) else null
    }

    /** Doors of a building, as mapped in OpenStreetMap. */
    fun entrances(bld: Long): List<Entrance> {
        if (!hasBuildings || bld <= 0) return emptyList()
        val out = ArrayList<Entrance>()
        db.rawQuery("SELECT lat, lon, kind, brg, label FROM entr WHERE bld = ?", arrayOf(bld.toString())).use { c ->
            while (c.moveToNext()) {
                out.add(Entrance(c.getDouble(0), c.getDouble(1), c.getString(2) == "main", c.getDouble(3), c.getString(4) ?: ""))
            }
        }
        return out
    }

    /** Traffic lights inside a box; null when the data pack was built before they were collected. */
    fun signalsIn(south: Double, west: Double, north: Double, east: Double): List<Signals.Light>? {
        if (!hasSignals) return null
        val out = ArrayList<Signals.Light>()
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString())
        db.rawQuery("SELECT lat, lon, brg, kind FROM sig WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?", args).use { c ->
            while (c.moveToNext()) {
                out.add(Signals.Light(c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getString(3) == "c"))
            }
        }
        return out
    }

    /** The address point closest to a spot on the map, within [maxM] metres. */
    fun nearestAddress(lat: Double, lon: Double, maxM: Double): Place? {
        val dLat = maxM / 111_320.0
        val dLon = dLat * 1.6
        val sql = "SELECT $addrCols FROM addr a WHERE a.lat BETWEEN ? AND ? AND a.lon BETWEEN ? AND ? " +
            "ORDER BY ((a.lat - ?) * (a.lat - ?) + (a.lon - ?) * (a.lon - ?) * 0.4) LIMIT 1"
        val args = arrayOf(
            (lat - dLat).toString(), (lat + dLat).toString(), (lon - dLon).toString(), (lon + dLon).toString(),
            lat.toString(), lat.toString(), lon.toString(), lon.toString(),
        )
        val p = db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) readAddress(c) else null } ?: return null
        return if (Geo.distanceM(lat, lon, p.lat, p.lon) <= maxM) p else null
    }

    private fun inside(lon: Double, lat: Double, ring: DoubleArray): Boolean {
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

    private fun box(ring: DoubleArray, margin: Double): Array<String> {
        var w = 180.0
        var e = -180.0
        var s = 90.0
        var n = -90.0
        for (i in 0 until ring.size / 2) {
            w = minOf(w, ring[i * 2])
            e = maxOf(e, ring[i * 2])
            s = minOf(s, ring[i * 2 + 1])
            n = maxOf(n, ring[i * 2 + 1])
        }
        return arrayOf((s - margin).toString(), (n + margin).toString(), (w - margin * 1.6).toString(), (e + margin * 1.6).toString())
    }

    /** False for a data pack built before floors were collected. */
    val hasIndoor: Boolean = columns("indoor").contains("geom")

    /**
     * A part of a floor: a room, a hall, a corridor or a wall. [levels]: the floors it is on
     * (OpenStreetMap numbers them from 0, the ground floor). [pts]: lon, lat, lon, lat, ...
     */
    class Indoor(
        val levels: List<Double>, val kind: String, val name: String, val ref: String, val cat: String,
        val lat: Double, val lon: Double, val pts: DoubleArray,
    )

    private fun levelsOf(text: String): List<Double> {
        val out = ArrayList<Double>()
        for (part in text.split(';')) {
            val t = part.trim()
            val range = Regex("""^(-?\d+)\s*-\s*(-?\d+)$""").find(t)
            if (range != null) {
                val a = range.groupValues[1].toInt()
                val b = range.groupValues[2].toInt()
                if (b >= a && b - a < 40) for (l in a..b) out.add(l.toDouble())
            } else {
                t.toDoubleOrNull()?.let { out.add(it) }
            }
        }
        return out
    }

    /** The parts of floors whose middle lies in a box. */
    fun indoorIn(south: Double, west: Double, north: Double, east: Double, limit: Int = 8000): List<Indoor> {
        if (!hasIndoor) return emptyList()
        val out = ArrayList<Indoor>()
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString())
        db.rawQuery("SELECT lvl, kind, name, ref, cat, lat, lon, geom FROM indoor WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? LIMIT $limit", args).use { c ->
            while (c.moveToNext()) {
                val levels = levelsOf(c.getString(0))
                if (levels.isEmpty()) continue
                val parts = c.getString(7).split(',')
                val pts = DoubleArray(parts.size * 2)
                var ok = true
                for ((i, q) in parts.withIndex()) {
                    val sp = q.indexOf(' ')
                    val lo = q.substring(0, maxOf(sp, 0)).toDoubleOrNull()
                    val la = q.substring(sp + 1).toDoubleOrNull()
                    if (sp < 0 || lo == null || la == null) {
                        ok = false
                        break
                    }
                    pts[i * 2] = lo
                    pts[i * 2 + 1] = la
                }
                if (ok) out.add(Indoor(levels, c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getDouble(5), c.getDouble(6), pts))
            }
        }
        return out
    }

    /** How many parts of floors have their middle in a box: 0 when the building has no plan. */
    fun indoorCount(south: Double, west: Double, north: Double, east: Double): Int {
        if (!hasIndoor) return 0
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString())
        return db.rawQuery("SELECT count(*) FROM indoor WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? AND kind != 'wall'", args).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** The address inside a building's outline ([ring]: lon, lat, ...) nearest its middle, or null. */
    fun addressIn(ring: DoubleArray, lat: Double, lon: Double): Place? {
        val sql = "SELECT $addrCols FROM addr a WHERE a.lat BETWEEN ? AND ? AND a.lon BETWEEN ? AND ? LIMIT 400"
        var best: Place? = null
        var bestD = Double.MAX_VALUE
        db.rawQuery(sql, box(ring, 0.00002)).use { c ->
            while (c.moveToNext()) {
                val p = readAddress(c)
                if (!inside(p.lon, p.lat, ring)) continue
                val d = Geo.distanceM(lat, lon, p.lat, p.lon)
                if (d < bestD) {
                    bestD = d
                    best = p
                }
            }
        }
        return best
    }

    /** The places that stand inside a building's outline ([ring]: lon, lat, ...). */
    fun placesIn(ring: DoubleArray, limit: Int = 400): List<Place> {
        val out = ArrayList<Place>()
        db.rawQuery("SELECT $poiCols FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? LIMIT 2000", box(ring, 0.00002)).use { c ->
            while (c.moveToNext() && out.size < limit) {
                val p = readPoi(c)
                if (inside(p.lon, p.lat, ring)) out.add(p)
            }
        }
        return out
    }

    /** True when the data pack says what buildings are (their names, kinds and floors). */
    val hasBldg: Boolean = columns("bldg").contains("kind")

    /** What the map data says about a building: its OSM kind ("apartments"), name and floors (0 = not known). */
    class Described(val kind: String, val name: String, val floors: Int, val lat: Double, val lon: Double)

    /** The described buildings that lie inside an outline ([ring]: lon, lat, ...); usually one. */
    fun describedIn(ring: DoubleArray): List<Described> {
        if (!hasBldg) return emptyList()
        val out = ArrayList<Described>()
        db.rawQuery("SELECT kind, name, floors, lat, lon FROM bldg WHERE lat BETWEEN ? AND ? AND lon BETWEEN ? AND ? LIMIT 600", box(ring, 0.00002)).use { c ->
            while (c.moveToNext()) {
                val lat = c.getDouble(3)
                val lon = c.getDouble(4)
                if (inside(lon, lat, ring)) out.add(Described(c.getString(0), c.getString(1), c.getInt(2), lat, lon))
            }
        }
        return out
    }

    /** A well-known place with a mapped entrance near a point (used by the automated test). */
    fun withEntranceNear(lat: Double, lon: Double): Place? {
        if (!hasBuildings) return null
        val sql = "SELECT $poiCols FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? AND p.bld > 0 " +
            "ORDER BY p.rank DESC, $NEAR LIMIT 1"
        val args = arrayOf(
            (lat - 0.02).toString(), (lat + 0.02).toString(), (lon - 0.03).toString(), (lon + 0.03).toString(),
            lat.toString(), lat.toString(), lon.toString(), lon.toString(),
        )
        return db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) readPoi(c) else null }
    }

    companion object {
        private val POSTAL_START = Regex("^[a-z]\\d[a-z](\\d[a-z]\\d)?$")
        private const val POI_COLS = "p.id, p.name, p.grp, p.cat, p.addr, p.phone, p.web, p.hours, p.lat, p.lon, p.rank"

        // Squared distance with longitude shortened for Calgary's latitude (cos² 51° ≈ 0.4).
        private const val NEAR = "((p.lat - ?) * (p.lat - ?) + (p.lon - ?) * (p.lon - ?) * 0.4)"

        /** Lower-case, strip accents, keep letters and digits only; words separated by single spaces. */
        fun normalize(s: String): String {
            val d = Normalizer.normalize(s, Normalizer.Form.NFKD)
            val sb = StringBuilder(d.length)
            var space = true
            for (ch in d) {
                if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
                if (Character.isLetterOrDigit(ch)) {
                    sb.append(ch.lowercaseChar())
                    space = false
                } else if (!space) {
                    sb.append(' ')
                    space = true
                }
            }
            return sb.toString().trim()
        }

        fun tokenize(q: String): List<String> =
            normalize(q.lowercase(Locale.ROOT)).split(' ').filter { it.isNotEmpty() }.take(8)

        /**
         * FTS4 MATCH expression: every token must be present. The last token is a prefix
         * (the user is still typing); earlier pure numbers must match exactly so that
         * "803 24" does not drag in 8030 or 240.
         */
        fun matchExpression(tokens: List<String>): String = tokens.mapIndexed { i, t ->
            val last = i == tokens.size - 1
            if (!last && t.all { it.isDigit() }) t else "$t*"
        }.joinToString(" ")
    }
}
