package app.pointb

import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The traffic along a route, asked for by the app itself: the tiles of traffic data the route
 * passes through, kept for a short while and asked for again when they have grown old. This
 * does not depend on what the map shows: the traffic may be switched off for the map, the map
 * may be looking elsewhere, and the route still knows its jams from end to end.
 *
 * [fetch] gets one tile (zoom, x, y): its bytes, null when there is none, an exception when
 * the network fails. All of this blocks: it is called from a worker thread, one call at a time.
 */
class RouteTraffic(private val fetch: (Int, Int, Int) -> ByteArray?) {

    private class Got(val at: Long, val flows: List<RouteJams.Flow>)

    /** What came of a look along one route. */
    class Look(val zoom: Int, val tiles: Int, val asked: Int, val came: Int, val failed: Int, val flows: List<RouteJams.Flow>)

    private val kept = HashMap<String, Got>()
    private val pool = Executors.newFixedThreadPool(6)

    /**
     * The traffic lines along the route of [book] from [from] metres on, as fresh as [FRESH_MS].
     * [now] is any clock in milliseconds that never goes back.
     */
    fun along(book: RouteJams, from: Double, now: Long): Look {
        // the largest scale at which the route is still a reasonable number of tiles
        var zoom = FlowTiles.ZOOM_MAX
        var tiles = book.tiles(from, zoom, FlowTiles.near(zoom) + EDGE)
        while (tiles.size > MAX_TILES && zoom > FlowTiles.ZOOM_MIN) {
            zoom--
            tiles = book.tiles(from, zoom, FlowTiles.near(zoom) + EDGE)
        }
        // a very long way: the part nearest to the car (the tiles come in the order of the route)
        val wanted = tiles.take(MAX_TILES)
        val jobs = ArrayList<Callable<Unit>>()
        val fresh = java.util.concurrent.ConcurrentHashMap<String, List<RouteJams.Flow>>()
        val failed = java.util.concurrent.atomic.AtomicInteger()
        for (t in wanted) {
            val x = (t ushr 32).toInt()
            val y = (t and 0xffffffffL).toInt()
            val name = "$zoom/$x/$y"
            val have = kept[name]
            if (have != null && now - have.at < FRESH_MS) continue
            val z = zoom
            jobs.add(Callable<Unit> {
                try {
                    val bytes = fetch(z, x, y)
                    if (bytes != null) fresh[name] = FlowTiles.read(bytes, z, x, y) else failed.incrementAndGet()
                } catch (e: Exception) {
                    failed.incrementAndGet()
                }
                Unit
            })
        }
        if (jobs.isNotEmpty()) {
            try {
                pool.invokeAll(jobs, 40, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        for ((name, flows) in fresh) kept[name] = Got(now, flows)
        // what is too old to be the traffic of now is not kept, whatever tile it is
        val it = kept.entries.iterator()
        while (it.hasNext()) if (now - it.next().value.at > OLD_MS) it.remove()
        val flows = ArrayList<RouteJams.Flow>()
        for (t in wanted) kept["$zoom/${(t ushr 32).toInt()}/${(t and 0xffffffffL).toInt()}"]?.let { flows.addAll(it.flows) }
        return Look(zoom, wanted.size, jobs.size, fresh.size, failed.get(), flows)
    }

    fun forget() {
        kept.clear()
    }

    companion object {
        /** A tile is asked for again when it is older than this: TomTom renews its traffic every minute or two. */
        const val FRESH_MS = 100_000L

        /** A tile that could not be renewed is still used until it is this old. */
        const val OLD_MS = 5 * 60_000L

        /** No more tiles than this are asked for along one route. */
        const val MAX_TILES = 72

        /** Metres: a tile the route only runs beside this closely is asked for too. */
        private const val EDGE = 12.0
    }
}
