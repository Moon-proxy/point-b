package app.pointb

/**
 * Public transport as it runs right now, read from the feeds a transit agency publishes
 * ("GTFS Realtime"): where every bus is, and when the buses on the road are expected at
 * their stops. Also the arithmetic of a timetable: which trips run on which day.
 *
 * Nothing of Android here: the whole of it can be tried out on a desk.
 */
object TransitLive {

    /** A bus (or a train) on the road. [bearing] is NaN when the feed does not say where it heads. */
    class Vehicle(val id: String, val tripId: String, val routeId: String, val lat: Double, val lon: Double,
                  val bearing: Float, val time: Long, val label: String)

    /** A bus expected at a stop at [time] (seconds since 1970). */
    class Arrival(val tripId: String, val routeId: String, val time: Long)

    /** Every vehicle of a "vehicle positions" feed that says where it is. */
    fun vehicles(data: ByteArray): List<Vehicle> {
        val out = ArrayList<Vehicle>()
        try {
            val feed = Pbf(data, 0, data.size)
            while (feed.more()) {
                val key = feed.key()
                if (key ushr 3 == 2 && key and 7 == 2) entity(feed.part())?.let { out.add(it) } else feed.skip(key and 7)
            }
        } catch (e: RuntimeException) {
            // not a feed after all: what could be read of it stays
        }
        return out
    }

    private fun entity(e: Pbf): Vehicle? {
        var id = ""
        var found: Vehicle? = null
        while (e.more()) {
            val key = e.key()
            val field = key ushr 3
            val wire = key and 7
            when {
                field == 1 && wire == 2 -> id = e.string()
                field == 4 && wire == 2 -> found = vehicle(e.part())
                else -> e.skip(wire)
            }
        }
        val v = found ?: return null
        return if (v.id.isEmpty()) Vehicle(id, v.tripId, v.routeId, v.lat, v.lon, v.bearing, v.time, v.label) else v
    }

    private fun vehicle(v: Pbf): Vehicle? {
        var trip = arrayOf("", "")
        var id = ""
        var label = ""
        var lat = Double.NaN
        var lon = Double.NaN
        var bearing = Float.NaN
        var time = 0L
        while (v.more()) {
            val key = v.key()
            val field = key ushr 3
            val wire = key and 7
            when {
                field == 1 && wire == 2 -> trip = tripOf(v.part())
                field == 2 && wire == 2 -> {
                    val p = v.part()
                    while (p.more()) {
                        val k = p.key()
                        when {
                            k ushr 3 == 1 && k and 7 == 5 -> lat = java.lang.Float.intBitsToFloat(p.fixed32()).toDouble()
                            k ushr 3 == 2 && k and 7 == 5 -> lon = java.lang.Float.intBitsToFloat(p.fixed32()).toDouble()
                            k ushr 3 == 3 && k and 7 == 5 -> bearing = java.lang.Float.intBitsToFloat(p.fixed32())
                            else -> p.skip(k and 7)
                        }
                    }
                }
                field == 5 && wire == 0 -> time = v.varint()
                field == 8 && wire == 2 -> {
                    val d = v.part()
                    while (d.more()) {
                        val k = d.key()
                        when {
                            k ushr 3 == 1 && k and 7 == 2 -> id = d.string()
                            k ushr 3 == 2 && k and 7 == 2 -> label = d.string()
                            else -> d.skip(k and 7)
                        }
                    }
                }
                else -> v.skip(wire)
            }
        }
        if (lat.isNaN() || lon.isNaN() || (lat == 0.0 && lon == 0.0)) return null
        return Vehicle(id, trip[0], trip[1], lat, lon, bearing, time, label)
    }

    /** The trip a vehicle or an update belongs to: its trip id and its route id. */
    private fun tripOf(t: Pbf): Array<String> {
        val out = arrayOf("", "")
        while (t.more()) {
            val k = t.key()
            when {
                k ushr 3 == 1 && k and 7 == 2 -> out[0] = t.string()
                k ushr 3 == 5 && k and 7 == 2 -> out[1] = t.string()
                else -> t.skip(k and 7)
            }
        }
        return out
    }

    /**
     * The buses a "trip updates" feed expects at the stop [stopId], each with the moment it is
     * expected there (its departure, or its arrival where no departure is given).
     */
    fun arrivals(data: ByteArray, stopId: String): List<Arrival> {
        val out = ArrayList<Arrival>()
        try {
            val feed = Pbf(data, 0, data.size)
            while (feed.more()) {
                val key = feed.key()
                if (key ushr 3 != 2 || key and 7 != 2) {
                    feed.skip(key and 7)
                    continue
                }
                val e = feed.part()
                while (e.more()) {
                    val k = e.key()
                    if (k ushr 3 == 3 && k and 7 == 2) update(e.part(), stopId, out) else e.skip(k and 7)
                }
            }
        } catch (e: RuntimeException) {
            // not a feed after all
        }
        return out
    }

    private fun update(u: Pbf, stopId: String, out: ArrayList<Arrival>) {
        var trip = arrayOf("", "")
        val times = ArrayList<Long>()
        while (u.more()) {
            val key = u.key()
            val field = key ushr 3
            val wire = key and 7
            when {
                field == 1 && wire == 2 -> trip = tripOf(u.part())
                field == 2 && wire == 2 -> {
                    val s = u.part()
                    var stop = ""
                    var arrive = 0L
                    var depart = 0L
                    var skipped = false
                    while (s.more()) {
                        val k = s.key()
                        when {
                            k ushr 3 == 4 && k and 7 == 2 -> stop = s.string()
                            k ushr 3 == 2 && k and 7 == 2 -> arrive = eventTime(s.part())
                            k ushr 3 == 3 && k and 7 == 2 -> depart = eventTime(s.part())
                            k ushr 3 == 5 && k and 7 == 0 -> skipped = s.varint() == 1L
                            else -> s.skip(k and 7)
                        }
                    }
                    val t = if (depart > 0L) depart else arrive
                    if (stop == stopId && !skipped && t > 0L) times.add(t)
                }
                else -> u.skip(wire)
            }
        }
        for (t in times) out.add(Arrival(trip[0], trip[1], t))
    }

    private fun eventTime(e: Pbf): Long {
        var time = 0L
        while (e.more()) {
            val k = e.key()
            if (k ushr 3 == 2 && k and 7 == 0) time = e.varint() else e.skip(k and 7)
        }
        return time
    }

    // ------------------------------------------------------------------ the timetable

    /** The departures of a packed timetable: minutes after the midnight the day of service began at. */
    fun unpack(blob: ByteArray): IntArray {
        val out = ArrayList<Int>()
        var v = 0
        var shift = 0
        var last = 0
        for (b in blob) {
            v = v or ((b.toInt() and 0x7f) shl shift)
            if (b.toInt() and 0x80 != 0) {
                shift += 7
            } else {
                last += v
                out.add(last)
                v = 0
                shift = 0
            }
        }
        return out.toIntArray()
    }

    /**
     * Whether a service runs on a date. [days]: its days of the week as bits (1 Monday ... 64
     * Sunday); [first], [last]: the dates it holds between, as 20261224; [exception]: 1 when the
     * date is added to it all the same, 2 when it is taken out, 0 otherwise; [weekday]: 0 Monday.
     */
    fun runs(days: Int, first: Int, last: Int, exception: Int, date: Int, weekday: Int): Boolean = when (exception) {
        1 -> true
        2 -> false
        else -> date in first..last && days and (1 shl weekday) != 0
    }
}
