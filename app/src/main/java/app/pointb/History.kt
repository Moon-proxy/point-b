package app.pointb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * The places the user drove to, the latest first. They are offered under the search box
 * before anything is typed: a tap on one builds the route to it again.
 * Kept in the phone's own settings, like the favourites; nothing of it leaves the phone.
 */
class History(context: Context) {
    private val prefs = context.getSharedPreferences("pointb", Context.MODE_PRIVATE)
    private val list = ArrayList<Place>()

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
            }
        } catch (e: Exception) {
            list.clear()
        }
    }

    fun all(): List<Place> = list

    /** The same spot (within some thirty metres), or the same name a little further off: one line of the history. */
    private fun same(a: Place, b: Place): Boolean {
        val dLat = abs(a.lat - b.lat)
        val dLon = abs(a.lon - b.lon)
        return (dLat < 0.0003 && dLon < 0.0005) || (a.name == b.name && dLat < 0.0012 && dLon < 0.002)
    }

    /** A trip to [p] has begun: it goes to the top of the list; an older line for the same place is dropped. */
    fun add(p: Place) {
        list.removeAll { same(it, p) }
        list.add(0, p)
        while (list.size > MAX) list.removeAt(list.size - 1)
        number()
        save()
    }

    fun clear() {
        list.clear()
        prefs.edit().remove("trips").apply()
    }

    private fun number() {
        for (i in list.indices) list[i] = list[i].copy(id = HISTORY_ID - i)
    }

    private fun save() {
        val a = JSONArray()
        for (p in list) {
            a.put(JSONObject().put("address", p.isAddress).put("name", p.name).put("grp", p.grp).put("cat", p.cat)
                .put("addr", p.addr).put("phone", p.phone).put("web", p.web).put("hours", p.hours)
                .put("lat", p.lat).put("lon", p.lon))
        }
        prefs.edit().putString("trips", a.toString()).apply()
    }

    companion object {
        /** Ids of the places of the history are negative and far from every other special id. */
        const val HISTORY_ID = -3000L

        /** The list is kept short enough to be read at a glance. */
        const val MAX = 30
    }
}
