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
        // the warnings of this trip are known now: have them ready before they are needed
        val cams = onRoute ?: return
        val d = settings.cameraDistance
        val texts = ArrayList<String>()
        for (a in cams) {
            val limit = limitAt(a.along - 20.0)
            for (m in intArrayOf(d, d - 50)) if (m >= 50) texts.add(phrase(a.camera, m, limit))
            if (a.camera.speed && limit > 0) texts.add(speedingPhrase(limit))
        }
        assistant.prepare(texts.distinct())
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
        // outside the reach of a speed camera the red speed on the screen is warning enough, if so chosen
        val inZone = cam != null && cam.speed
        if (settings.speedAlert && over && (inZone || !settings.speedOnlyNearCameras)) {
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

    private fun cameraPhrase(c: Enforcement.Camera, meters: Double, limit: Int): String =
        phrase(c, ((meters / 50.0).roundToInt() * 50).coerceIn(50, 1000), limit)

    /** Numbers are written out in words: the voice then reads them the same way every time. */
    private fun phrase(c: Enforcement.Camera, m: Int, limit: Int): String {
        // The cameras of the police list photograph a car from behind (Alberta has rear plates only).
        val behind = c.src == "cps"
        return when (assistant.lang) {
            "en" -> {
                val what = when {
                    c.speed && c.red && limit > 0 -> "Speed and red light camera, limit " + Words.en(limit)
                    c.speed && limit > 0 -> "Speed camera, limit " + Words.en(limit)
                    c.speed && c.red -> "Speed and red light camera"
                    c.speed -> "Speed camera"
                    else -> "Red light camera"
                }
                what + ", in " + Words.metersEn(m) + (if (behind) ", it photographs from behind." else ".")
            }
            "uk" -> {
                // worded the way Ukrainian is spoken, not word for word after the Russian phrase
                val what = when {
                    c.speed && c.red -> "Камера швидкості на світлофорі"
                    c.speed -> "Камера контролю швидкості"
                    else -> "Камера на світлофорі"
                }
                what + (if (c.speed && limit > 0) ", обмеження " + Words.uk(limit) else "") +
                    ", через " + Words.metersUk(m) + (if (behind) ", знімає ззаду." else ".")
            }
            else -> {
                val what = when {
                    c.speed && c.red && limit > 0 -> "Камера на " + Words.ru(limit) + " и на красный"
                    c.speed && limit > 0 -> "Камера на " + Words.ru(limit)
                    c.speed && c.red -> "Камера на скорость и на красный"
                    c.speed -> "Камера на скорость"
                    else -> "Камера на красный"
                }
                what + ", " + Words.metersRu(m) + (if (behind) ", направлена в спину." else ".")
            }
        }
    }

    /** Said at the end of the route. */
    fun arrivedPhrase(): String = when (assistant.lang) {
        "en" -> "You have arrived at your destination."
        "uk" -> "Ви прибули до місця призначення."
        else -> "Вы у места назначения."
    }

    private fun speedingPhrase(limit: Int): String = when (assistant.lang) {
        "en" -> "You are over the limit. Speed camera ahead, the limit is " + Words.en(limit) + "."
        "uk" -> "Ви перевищуєте швидкість. Попереду камера, обмеження " + Words.uk(limit) + "."
        else -> "Вы едете быстрее разрешённого. Впереди камера, ограничение " + Words.ru(limit) + "."
    }

    companion object {
        private const val TAG = "PointB"
        private const val REPEAT_MS = 12_000L

        /** The quarter of the compass a direction points to: 0 north, 1 east, 2 south, 3 west. */
        fun quarter(dir: Double): Int = (((dir + 45.0) % 360.0 / 90.0).toInt()).coerceIn(0, 3)
    }
}
