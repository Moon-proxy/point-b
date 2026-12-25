package app.pointb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * The places the user drove to, the latest first. They are offered under the search box
 * before anything is typed: a tap on one builds the route to it again. A place driven to on
 * several different days is a place visited often: it gets its own mark on the map.
 * Kept in the phone's own settings, like the favourites; nothing of it leaves the phone.
 */
class History(context: Context) {
    private val prefs = context.getSharedPreferences("pointb", Context.MODE_PRIVATE)
    private val list = ArrayList<Place>()

    /** For each place of [list]: on how many different days a trip to it began, and the last of those days. */
    private val days = ArrayList<Int>()
    private val lastDay = ArrayList<Long>()

    init {
        try {
            val a = JSONArray(prefs.getString("trips", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                list.add(Place(
                    HISTORY_ID - i, o.optBoolean("address"), o.optString("name"), o.optString("grp", "pin"),
                    o.optString("cat"), o.optString("addr"), o.optString("phone"), o.optString("web"),
                    o.optString("hours"), o.getDouble("lat"), o.getDouble("lon"), 0,
                ))
                days.add(o.optInt("days", 1).coerceAtLeast(1))
                lastDay.add(o.optLong("day", 0L))
            }
        } catch (e: Exception) {
            list.clear()
            days.clear()
            lastDay.clear()
        }
    }

    fun all(): List<Place> = list

    /** The same spot (within some thirty metres), or the same name a little further off: one line of the history. */
    private fun same(a: Place, b: Place): Boolean {
        val dLat = abs(a.lat - b.lat)
        val dLon = abs(a.lon - b.lon)
        return (dLat < 0.0003 && dLon < 0.0005) || (a.name == b.name && dLat < 0.0012 && dLon < 0.002)
    }

    /**
     * A trip to [p] has begun on the day [today] (days counted from any fixed day): the place
     * goes to the top of the list. A second trip to it on the same day is the same visit.
     */
    fun add(p: Place, today: Long) {
        var count = 1
        val i = list.indexOfFirst { same(it, p) }
        if (i >= 0) {
            count = days[i] + (if (lastDay[i] != today) 1 else 0)
            list.removeAt(i)
            days.removeAt(i)
            lastDay.removeAt(i)
        }
        list.add(0, p)
        days.add(0, count)
        lastDay.add(0, today)
        while (list.size > MAX) {
            // the oldest of the places not visited often goes first: those visited often are worth keeping
            var drop = list.size - 1
            while (drop > 0 && days[drop] >= OFTEN) drop--
            if (drop == 0) drop = list.size - 1
            list.removeAt(drop)
            days.removeAt(drop)
            lastDay.removeAt(drop)
        }
        for (k in list.indices) list[k] = list[k].copy(id = HISTORY_ID - k)
        save()
    }

    /** Whether the place at [index] of [all] is one visited often. */
    fun isOften(index: Int): Boolean = (days.getOrNull(index) ?: 0) >= OFTEN

    /** On how many different days a trip to the place at [index] of [all] began. */
    fun visits(index: Int): Int = days.getOrNull(index) ?: 0

    fun clear() {
        list.clear()
        days.clear()
        lastDay.clear()
        prefs.edit().remove("trips").apply()
    }

    private fun save() {
        val a = JSONArray()
        for ((i, p) in list.withIndex()) {
            a.put(JSONObject().put("address", p.isAddress).put("name", p.name).put("grp", p.grp).put("cat", p.cat)
                .put("addr", p.addr).put("phone", p.phone).put("web", p.web).put("hours", p.hours)
                .put("lat", p.lat).put("lon", p.lon).put("days", days[i]).put("day", lastDay[i]))
        }
        prefs.edit().putString("trips", a.toString()).apply()
    }

    companion object {
        /** Ids of the places of the history are negative and far from every other special id. */
        const val HISTORY_ID = -3000L

        /** The list is kept short enough to be read at a glance. */
        const val MAX = 30

        /** Trips on this many different days make a place one that is visited often. */
        const val OFTEN = 3
    }
}
