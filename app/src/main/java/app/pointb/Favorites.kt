package app.pointb

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * Places the user has starred. A place is kept whole (the numbering of places changes with
 * every data pack) and is recognised by its name and spot.
 */
class Favorites(context: Context) {
    private val prefs = context.getSharedPreferences("pointb", Context.MODE_PRIVATE)
    private val list = ArrayList<Place>()

    init {
        try {
            val a = JSONArray(prefs.getString("favorites", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                list.add(Place(
                    FAVORITE_ID - i, o.optBoolean("address"), o.optString("name"), o.optString("grp", "pin"),
                    o.optString("cat"), o.optString("addr"), o.optString("phone"), o.optString("web"),
                    o.optString("hours"), o.getDouble("lat"), o.getDouble("lon"), 0,
                ))
            }
        } catch (e: Exception) {
            list.clear()
        }
    }

    fun all(): List<Place> = list

    private fun same(a: Place, b: Place): Boolean =
        abs(a.lat - b.lat) < 0.00004 && abs(a.lon - b.lon) < 0.00006 && a.name == b.name

    fun has(p: Place): Boolean = list.any { same(it, p) }

    /** Stars or unstars a place; returns true when it is a favourite afterwards. */
    fun toggle(p: Place): Boolean {
        val i = list.indexOfFirst { same(it, p) }
        if (i >= 0) list.removeAt(i) else list.add(0, p)
        save()
        return i < 0
    }

    private fun save() {
        val a = JSONArray()
        for (p in list) {
            a.put(JSONObject().put("address", p.isAddress).put("name", p.name).put("grp", p.grp).put("cat", p.cat)
                .put("addr", p.addr).put("phone", p.phone).put("web", p.web).put("hours", p.hours)
                .put("lat", p.lat).put("lon", p.lon))
        }
        prefs.edit().putString("favorites", a.toString()).apply()
    }

    companion object {
        /** Ids of favourites read from the store are negative and far from every other special id. */
        const val FAVORITE_ID = -1000L
    }
}
