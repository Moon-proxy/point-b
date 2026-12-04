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
        db.rawQuery("SELECT $POI_COLS FROM poi p WHERE p.id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) readPoi(c) else null
        }

    /** Places to draw as dots for the visible part of the map. */
    fun inBounds(south: Double, west: Double, north: Double, east: Double, minRank: Int, limit: Int): List<Place> {
        val notIn = if (hiddenGroups.isEmpty()) "" else "AND p.grp NOT IN ($hiddenGroups)"
        val sql = "SELECT $POI_COLS FROM poi p WHERE p.lat BETWEEN ? AND ? AND p.lon BETWEEN ? AND ? " +
            "AND p.rank >= $minRank $notIn ORDER BY p.rank DESC LIMIT $limit"
        val args = arrayOf(south.toString(), north.toString(), west.toString(), east.toString())
        val out = ArrayList<Place>()
        db.rawQuery(sql, args).use { c -> while (c.moveToNext()) out.add(readPoi(c)) }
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
        val poiSql = "SELECT $POI_COLS FROM poi_fts JOIN poi p ON p.id = poi_fts.docid " +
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
        val addrSql = "SELECT a.id, a.label, a.lat, a.lon FROM addr_fts JOIN addr a ON a.id = addr_fts.docid " +
            "WHERE addr_fts MATCH ? ORDER BY ((a.lat - ?) * (a.lat - ?) + (a.lon - ?) * (a.lon - ?) * 0.4) LIMIT 200"
        try {
            db.rawQuery(addrSql, arrayOf(match, lat.toString(), lat.toString(), lon.toString(), lon.toString())).use { c ->
                while (c.moveToNext()) {
                    val p = Place(c.getLong(0), true, c.getString(1), "", "", c.getString(1), "", "", "", c.getDouble(2), c.getDouble(3), 0)
                    addrs.add(scoreAddress(p, tokens, lat, lon) to p)
                }
            }
        } catch (e: Exception) {
            android.util.Log.w("PointB", "address search failed for '$match': $e")
        }
        addrs.sortByDescending { it.first }

        val numberFirst = tokens[0][0].isDigit()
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
        var s = 0.0
        if (words.isNotEmpty() && words[0] == tokens[0]) s += 50
        var exact = 0
        for (t in tokens) if (words.contains(t)) exact++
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
    )

    companion object {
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
