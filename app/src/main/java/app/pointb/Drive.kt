package app.pointb

import android.os.SystemClock
import android.util.Log
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What the assistant watches while the car moves: an enforcement camera ahead (announced once,
 * the chosen distance before it) and the speed against the limit of the road (a signal when
 * it is over by more than the chosen margin, and words when a speed camera is watching).
 */
class Drive(private val settings: Settings, private val assistant: Assistant) {

    /** What the screen shows. [limit] 0 = not known for this road. */
    class View(val speed: Int, val limit: Int, val over: Boolean, val camera: Enforcement.Camera?, val cameraMeters: Double)

    /** A stretch of the route with one speed limit, in metres from the start of the route. */
    class Stretch(val from: Double, val to: Double, val kmh: Int)

    var cameras: List<Enforcement.Camera> = emptyList()

    private var onRoute: List<Enforcement.Ahead>? = null
    private var limits: List<Stretch> = emptyList()
    private val announced = HashSet<Enforcement.Camera>()
    private val scolded = HashSet<Enforcement.Camera>()
    private var lastAlarm = 0L
    private var wasOver = false

    /** The limit found for the road under the car when there is no route. */
    var freeLimit = 0

    fun setRoute(coords: DoubleArray?) {
        onRoute = if (coords == null) null else Enforcement.along(coords, cameras)
        limits = emptyList()
        announced.clear()
        scolded.clear()
        wasOver = false
        if (coords != null) Log.i(TAG, "drive: " + (onRoute?.size ?: 0) + " enforcement cameras on the route")
    }

    fun setLimits(list: List<Stretch>) {
        limits = list
    }

    private fun limitAt(along: Double): Int {
        for (s in limits) if (along >= s.from && along < s.to) return s.kmh
        return 0
    }

    /**
     * A position fix. [along]: metres from the start of the route, or null when driving
     * without a route. [speedMs]: metres per second.
     */
    fun onFix(lat: Double, lon: Double, speedMs: Float, heading: Double, along: Double?): View {
        val warnAt = settings.cameraDistance.toDouble()
        var cam: Enforcement.Camera? = null
        var meters = 0.0
        val limit: Int
        var camLimit = 0
        if (along != null) {
            limit = limitAt(along)
            val next = onRoute?.firstOrNull { it.along > along - 15.0 }
            if (next != null && next.along - along <= warnAt) {
                cam = next.camera
                meters = maxOf(0.0, next.along - along)
                camLimit = limitAt(next.along - 20.0)
            }
        } else {
            limit = freeLimit
            val next = if (speedMs > 4f) Enforcement.ahead(lat, lon, heading, cameras, warnAt) else null
            if (next != null) {
                cam = next.camera
                meters = next.along
                camLimit = limit
            }
        }
        val speed = (speedMs * 3.6f).roundToInt()
        val over = limit > 0 && speed > limit + settings.speedTolerance

        if (cam != null && settings.cameraWarn && announced.add(cam)) {
            Log.i(TAG, String.format(Locale.ROOT, "drive: camera ahead in %.0f m: %s, %s", meters, cam.kind, cam.name))
            assistant.chime()
            assistant.say(cameraPhrase(cam, meters, camLimit))
        }
        if (settings.speedAlert && over) {
            val now = SystemClock.elapsedRealtime()
            // a speed camera coming up while the car is too fast is said at once, once per camera
            val watched = cam != null && cam.speed && !scolded.contains(cam)
            if (!wasOver || now - lastAlarm > REPEAT_MS || watched) {
                lastAlarm = now
                Log.i(TAG, "drive: speeding, $speed km/h where the limit is $limit" + if (watched) ", a speed camera ahead" else "")
                assistant.alarm()
                if (cam != null && watched) {
                    scolded.add(cam)
                    assistant.say(speedingPhrase(limit))
                }
            }
        }
        wasOver = over
        return View(speed, limit, over, cam, meters)
    }

    private fun cameraPhrase(c: Enforcement.Camera, meters: Double, limit: Int): String {
        val m = ((meters / 50.0).roundToInt() * 50).coerceAtLeast(50)
        val ru = assistant.isRussian
        val sb = StringBuilder()
        sb.append(if (ru) "Через $m метров камера. " else "Camera in $m meters. ")
        sb.append(
            when {
                c.red && c.speed -> if (ru) "Контроль проезда на красный и скорости." else "Red light and speed enforcement."
                c.red -> if (ru) "Контроль проезда на красный." else "Red light enforcement."
                else -> if (ru) "Контроль скорости." else "Speed enforcement."
            },
        )
        if (c.dir >= 0) {
            sb.append(if (ru) " Смотрит на ваше направление, " + compass(c.dir, true) + "." else " It watches your direction, " + compass(c.dir, false) + ".")
        }
        if (c.speed && limit > 0) sb.append(if (ru) " Ограничение $limit." else " The limit is $limit.")
        return sb.toString()
    }

    private fun speedingPhrase(limit: Int): String =
        if (assistant.isRussian) {
            "Вы превышаете скорость в зоне контроля камеры. Ограничение $limit."
        } else {
            "You are speeding in a camera zone. The limit is $limit."
        }

    companion object {
        private const val TAG = "PointB"
        private const val REPEAT_MS = 12_000L

        fun compass(dir: Double, ru: Boolean): String = when (((dir + 45.0) % 360.0 / 90.0).toInt()) {
            0 -> if (ru) "на север" else "northbound"
            1 -> if (ru) "на восток" else "eastbound"
            2 -> if (ru) "на юг" else "southbound"
            else -> if (ru) "на запад" else "westbound"
        }
    }
}
