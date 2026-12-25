package app.pointb

import android.content.Context

/** What the user has chosen in "Settings"; kept on the phone. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("pointb", Context.MODE_PRIVATE)

    /** "light", "dark", "time" (dark between two times of day) or "sensor" (by the light around). */
    var theme: String
        get() = p.getString("theme", "light") ?: "light"
        set(v) = p.edit().putString("theme", v).apply()

    /** Minutes from midnight. */
    var darkFrom: Int
        get() = p.getInt("dark_from", 19 * 60)
        set(v) = p.edit().putInt("dark_from", v).apply()
    var darkTo: Int
        get() = p.getInt("dark_to", 7 * 60)
        set(v) = p.edit().putInt("dark_to", v).apply()

    var voiceOn: Boolean
        get() = p.getBoolean("voice_on", true)
        set(v) = p.edit().putBoolean("voice_on", v).apply()

    /** The language of the app, of its texts and of its voice: "ru", "en" or "uk" (see [Lang]). */
    var language: String
        get() = (p.getString("voice_lang", "ru") ?: "ru").let { saved -> if (Lang.ALL.any { it.first == saved }) saved else "ru" }
        set(v) = p.edit().putString("voice_lang", v).apply()

    /** The name of the chosen voice of the speech engine; empty = the engine's own choice. */
    var voiceName: String
        get() = p.getString("voice_name", "") ?: ""
        set(v) = p.edit().putString("voice_name", v).apply()

    /**
     * The recorded voice that says the warnings in a language: "f1", "f2" women's, "m1", "m2"
     * men's, "" none (then the chosen voice of the speech engine or of the offline model says
     * them). Every language keeps its own choice: the voices recorded differ.
     */
    fun phraseVoice(lang: String): String = p.getString(phraseKey(lang), "f1") ?: "f1"

    fun setPhraseVoice(lang: String, v: String) = p.edit().putString(phraseKey(lang), v).apply()

    private fun phraseKey(lang: String) = if (lang == "ru") "phrase_voice" else "phrase_voice_$lang"

    /** Which data pack the map shows: Calgary and around, or the whole of Alberta (downloaded on request). */
    var area: String
        get() = if (p.getString("map_area", DataPack.CALGARY) == DataPack.ALBERTA) DataPack.ALBERTA else DataPack.CALGARY
        set(v) = p.edit().putString("map_area", v).apply()

    /** The area whose pack the user asked to download and that has not come whole yet ("" none): the app goes on with it at its next start. */
    var areaWanted: String
        get() = p.getString("map_area_wanted", "") ?: ""
        set(v) = p.edit().putString("map_area_wanted", v).apply()

    /** A trip is watched from above, flat (the 2D button pressed on the way), not tilted. */
    var tripFlat: Boolean
        get() = p.getBoolean("trip_flat", false)
        set(v) = p.edit().putBoolean("trip_flat", v).apply()

    /** Which of the ten voices of the offline model speaks: 0..4 women, 5..9 men. */
    var neuralVoice: Int
        get() = p.getInt("neural_voice", 0)
        set(v) = p.edit().putInt("neural_voice", v).apply()

    /** The offer to download the offline voice is made once. */
    var voiceOffered: Boolean
        get() = p.getBoolean("voice_offered", false)
        set(v) = p.edit().putBoolean("voice_offered", v).apply()

    /** Road works from 511 Alberta are drawn (closures and incidents always are). */
    var roadWorks: Boolean
        get() = p.getBoolean("road_works", true)
        set(v) = p.edit().putBoolean("road_works", v).apply()

    var cameraWarn: Boolean
        get() = p.getBoolean("camera_warn", true)
        set(v) = p.edit().putBoolean("camera_warn", v).apply()
    var cameraDistance: Int
        get() = p.getInt("camera_distance", 200)
        set(v) = p.edit().putInt("camera_distance", v).apply()

    var speedAlert: Boolean
        get() = p.getBoolean("speed_alert", true)
        set(v) = p.edit().putBoolean("speed_alert", v).apply()

    /** How many km/h over the limit start the signal. */
    var speedTolerance: Int
        get() = p.getInt("speed_tolerance", 5)
        set(v) = p.edit().putInt("speed_tolerance", v).apply()

    /** The speeding signal sounds only when a speed camera is ahead (elsewhere the speed just turns red). */
    var speedOnlyNearCameras: Boolean
        get() = p.getBoolean("speed_only_cameras", true)
        set(v) = p.edit().putBoolean("speed_only_cameras", v).apply()

    /** The groups of places drawn on the map all the time; empty = a clean map, places come by search. */
    var poiGroups: Set<String>
        get() = p.getStringSet("poi_groups", emptySet()) ?: emptySet()
        set(v) = p.edit().putStringSet("poi_groups", v).apply()

    /** The stops of public transport are drawn on the map. */
    var transitStops: Boolean
        get() = p.getBoolean("transit_stops", true)
        set(v) = p.edit().putBoolean("transit_stops", v).apply()

    /** The buses and trains on the road are drawn on the map, and a stop says when they come: needs the network. */
    var transitLive: Boolean
        get() = p.getBoolean("transit_live", false)
        set(v) = p.edit().putBoolean("transit_live", v).apply()

    /** City traffic cameras as a part of the traffic layer. */
    var trafficCams: Boolean
        get() = p.getBoolean("traffic_cams", false)
        set(v) = p.edit().putBoolean("traffic_cams", v).apply()

    /** Aerial imagery under the roads and labels instead of the drawn map. */
    var satellite: Boolean
        get() = p.getBoolean("satellite", false)
        set(v) = p.edit().putBoolean("satellite", v).apply()

    /** Whether it is the dark part of the day by the two chosen times. */
    fun darkByTime(minuteOfDay: Int): Boolean {
        val from = darkFrom
        val to = darkTo
        return if (from == to) false else if (from < to) minuteOfDay in from until to else minuteOfDay >= from || minuteOfDay < to
    }
}
