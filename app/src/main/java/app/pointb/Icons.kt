package app.pointb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.util.Log
import androidx.core.graphics.PathParser
import org.json.JSONObject

/**
 * Marker images: a white pictogram on a circle of the group's colour.
 * The pictograms come from assets/icons.json (see tools/make_icons.py).
 */
object Icons {
    private var paths: Map<String, String> = emptyMap()
    private var box = 15f
    private val cache = HashMap<String, Bitmap>()

    fun load(context: Context) {
        if (paths.isNotEmpty()) return
        try {
            val json = JSONObject(context.assets.open("icons.json").bufferedReader().use { it.readText() })
            val out = HashMap<String, String>()
            for (key in json.keys()) {
                if (key == "_box") box = json.getDouble(key).toFloat()
                else if (!key.startsWith("_")) out[key] = json.getString(key)
            }
            paths = out
        } catch (e: Exception) {
            Log.w("PointB", "icons: $e")
        }
    }

    /** Round marker for a group; [sizeDp] is the diameter including the white rim. */
    fun marker(context: Context, group: String, color: Int, sizeDp: Float = 26f): Bitmap {
        val key = "$group/$color/$sizeDp"
        cache[key]?.let { return it }
        load(context)
        val density = context.resources.displayMetrics.density
        val size = (sizeDp * density + 0.5f).toInt().coerceAtLeast(8)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = size / 2f
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, c, paint)
        paint.color = color
        canvas.drawCircle(c, c, c - 1.6f * density, paint)

        val d = paths[group] ?: paths["other"]
        val glyph: Path? = try {
            if (d != null) PathParser.createPathFromPathData(d) else null
        } catch (e: Exception) {
            null
        }
        paint.color = Color.WHITE
        if (glyph != null) {
            val scale = size * 0.56f / box
            val m = Matrix()
            m.setScale(scale, scale)
            m.postTranslate(c - box * scale / 2f, c - box * scale / 2f)
            glyph.transform(m)
            canvas.drawPath(glyph, paint)
        } else {
            canvas.drawCircle(c, c, size * 0.14f, paint)
        }
        cache[key] = bmp
        return bmp
    }

    /** A small traffic light, for the lights along a route. */
    fun trafficLight(context: Context): Bitmap {
        cache["traffic-light"]?.let { return it }
        val density = context.resources.displayMetrics.density
        val w = (15 * density).toInt()
        val h = (33 * density).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val rim = 1.5f * density
        paint.color = Color.WHITE
        canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), 5f * density, 5f * density, paint)
        paint.color = Color.parseColor("#2B3035")
        canvas.drawRoundRect(rim, rim, w - rim, h - rim, 4f * density, 4f * density, paint)
        val r = 3.3f * density
        val step = (h - 2 * rim) / 3f
        val colors = intArrayOf(Color.parseColor("#FA5252"), Color.parseColor("#FCC419"), Color.parseColor("#40C057"))
        for (i in 0..2) {
            paint.color = colors[i]
            canvas.drawCircle(w / 2f, rim + step * (i + 0.5f), r, paint)
        }
        cache["traffic-light"] = bmp
        return bmp
    }

    /** Warning triangle: red for an incident, orange for roadwork. */
    fun warning(context: Context, color: Int = Color.parseColor("#E03131")): Bitmap {
        cache["warning/$color"]?.let { return it }
        val density = context.resources.displayMetrics.density
        val size = (32 * density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = 3f * density
        val tri = Path()
        tri.moveTo(size / 2f, pad)
        tri.lineTo(size - pad, size - pad * 1.4f)
        tri.lineTo(pad, size - pad * 1.4f)
        tri.close()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.strokeJoin = Paint.Join.ROUND
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f * density
        paint.color = Color.WHITE
        canvas.drawPath(tri, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.strokeWidth = 2f * density
        paint.color = color
        canvas.drawPath(tri, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        val cx = size / 2f
        canvas.drawRoundRect(cx - 1.5f * density, size * 0.36f, cx + 1.5f * density, size * 0.66f, density, density, paint)
        canvas.drawCircle(cx, size * 0.76f, 1.8f * density, paint)
        cache["warning/$color"] = bmp
        return bmp
    }

    /** "No entry" sign, for a closed road. */
    fun closed(context: Context): Bitmap {
        cache["closed"]?.let { return it }
        val density = context.resources.displayMetrics.density
        val size = (28 * density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = size / 2f
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, c, paint)
        paint.color = Color.parseColor("#C92A2A")
        canvas.drawCircle(c, c, c - 1.6f * density, paint)
        paint.color = Color.WHITE
        canvas.drawRoundRect(size * 0.22f, c - 2.6f * density, size * 0.78f, c + 2.6f * density, density, density, paint)
        cache["closed"] = bmp
        return bmp
    }

    /** The position marker of a trip: a blue disc with an arrowhead pointing up (the map turns it). */
    fun navigationPuck(context: Context): Bitmap {
        cache["nav-puck"]?.let { return it }
        val density = context.resources.displayMetrics.density
        val size = (44 * density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = size / 2f
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, c - density, paint)
        paint.color = Color.parseColor("#2D5BFF")
        canvas.drawCircle(c, c, c - 3.5f * density, paint)
        val head = Path()
        head.moveTo(c, size * 0.22f)
        head.lineTo(size * 0.72f, size * 0.70f)
        head.lineTo(c, size * 0.58f)
        head.lineTo(size * 0.28f, size * 0.70f)
        head.close()
        paint.color = Color.WHITE
        canvas.drawPath(head, paint)
        cache["nav-puck"] = bmp
        return bmp
    }

    /**
     * Arrow for a manoeuvre, white on transparent: [turn] is the change of direction in
     * degrees (0 straight on, 90 right, -90 left, 180 back); [arrive] draws a destination mark.
     */
    fun turnArrow(context: Context, turn: Int, arrive: Boolean): Bitmap {
        val key = "turn/$turn/$arrive"
        cache[key]?.let { return it }
        val density = context.resources.displayMetrics.density
        val size = (56 * density).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        val c = size / 2f
        if (arrive) {
            // a map pin
            val pin = PathParser.createPathFromPathData(paths["pin"] ?: "M7.5 1C5.4 1 3 2.3 3 5.6C3 7.8 6.5 12.7 7.5 14C8.4 12.7 12 7.9 12 5.6C12 2.3 9.6 1 7.5 1Z")
            val m = Matrix()
            val scale = size * 0.8f / box
            m.setScale(scale, scale)
            m.postTranslate(c - box * scale / 2f, c - box * scale / 2f)
            pin.transform(m)
            canvas.drawPath(pin, paint)
            paint.color = Color.parseColor("#2D5BFF")
            canvas.drawCircle(c, size * 0.40f, size * 0.09f, paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 6.5f * density
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            // the stem comes from the bottom, the head leaves the bend in the new direction
            val bendY = size * 0.52f
            val stem = Path()
            stem.moveTo(c, size * 0.90f)
            stem.lineTo(c, bendY)
            val a = Math.toRadians(turn.toDouble())
            val reach = size * 0.30f
            val tipX = c + (Math.sin(a) * reach).toFloat()
            val tipY = bendY - (Math.cos(a) * reach).toFloat()
            stem.lineTo(tipX, tipY)
            canvas.drawPath(stem, paint)
            // arrowhead
            val wing = size * 0.17f
            for (side in intArrayOf(-1, 1)) {
                val b = a + Math.PI + side * Math.toRadians(38.0)
                canvas.drawLine(tipX, tipY, tipX + (Math.sin(b) * wing).toFloat(), tipY - (Math.cos(b) * wing).toFloat(), paint)
            }
        }
        cache[key] = bmp
        return bmp
    }

    /** A small camera, for the count of the enforcement cameras of a route. */
    fun cameraGlyph(context: Context, heightDp: Float, color: Int): Bitmap {
        val key = "camglyph-$heightDp-$color"
        cache[key]?.let { return it }
        val h = heightDp * context.resources.displayMetrics.density
        val w = h * 1.35f
        val bmp = Bitmap.createBitmap(Math.ceil(w.toDouble()).toInt(), Math.ceil(h.toDouble()).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = color
        // the body, the bump of the viewfinder, and the lens cut out with a dot left in it
        canvas.drawRoundRect(0f, h * 0.22f, w, h, h * 0.16f, h * 0.16f, paint)
        canvas.drawRoundRect(w * 0.3f, 0f, w * 0.7f, h * 0.4f, h * 0.1f, h * 0.1f, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        canvas.drawCircle(w / 2, h * 0.61f, h * 0.25f, paint)
        paint.xfermode = null
        canvas.drawCircle(w / 2, h * 0.61f, h * 0.12f, paint)
        cache[key] = bmp
        return bmp
    }

    /**
     * The time of a route in a bubble with a pointer down to its line, the way maps show the
     * ways to choose from; with the traffic lights and the enforcement cameras on the way.
     */
    fun routeLabel(context: Context, time: String, lights: Int?, cams: Int, chosen: Boolean): Bitmap {
        val density = context.resources.displayMetrics.density
        val ink = if (chosen) Color.WHITE else Color.parseColor("#22211F")
        val text = Paint(Paint.ANTI_ALIAS_FLAG)
        text.textSize = 15.5f * density
        text.isFakeBoldText = true
        text.color = ink
        val small = Paint(text)
        small.textSize = 13.5f * density
        val light = if (lights != null) trafficLight(context) else null
        val lightH = 18f * density
        val lightW = if (light != null) lightH * light.width / light.height else 0f
        val cam = if (cams > 0) cameraGlyph(context, 12f, ink) else null
        val padX = 11f * density
        val gap = 8f * density
        val near = 3f * density
        var w = padX * 2 + text.measureText(time)
        if (light != null) w += gap + lightW + near + small.measureText(lights.toString())
        if (cam != null) w += gap + cam.width + near + small.measureText(cams.toString())
        val h = 34f * density
        val tail = 9f * density
        val rim = 1.6f * density
        val bmp = Bitmap.createBitmap((w + 2 * rim).toInt(), (h + 2 * rim + tail).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = bmp.width / 2f
        fun bubble(inset: Float) {
            val r = 11f * density - inset
            canvas.drawRoundRect(inset, inset, bmp.width - inset, h + 2 * rim - inset, r, r, paint)
            val half = 8f * density - inset
            val path = Path()
            path.moveTo(cx - half, h + 2 * rim - inset - density)
            path.lineTo(cx, bmp.height - inset * 1.7f)
            path.lineTo(cx + half, h + 2 * rim - inset - density)
            path.close()
            canvas.drawPath(path, paint)
        }
        paint.color = if (chosen) Color.WHITE else Color.parseColor("#7C8799")
        bubble(0f)
        paint.color = if (chosen) Color.parseColor("#2D5BFF") else Color.WHITE
        bubble(rim)
        val baseline = rim + h / 2 - (text.descent() + text.ascent()) / 2
        var x = rim + padX
        canvas.drawText(time, x, baseline, text)
        x += text.measureText(time)
        if (light != null) {
            x += gap
            val top = rim + (h - lightH) / 2
            canvas.drawBitmap(light, null, android.graphics.RectF(x, top, x + lightW, top + lightH), paint)
            x += lightW + near
            canvas.drawText(lights.toString(), x, baseline, small)
            x += small.measureText(lights.toString())
        }
        if (cam != null) {
            x += gap
            canvas.drawBitmap(cam, x, rim + (h - cam.height) / 2, paint)
            x += cam.width + near
            canvas.drawText(cams.toString(), x, baseline, small)
        }
        return bmp
    }

    /**
     * The lanes before a manoeuvre, from left to right. The arrows to follow are white, the
     * other arrows and the lanes that do not lead there are dim.
     */
    fun lanes(context: Context, lanes: List<Router.Lane>): Bitmap {
        val d = context.resources.displayMetrics.density
        val n = lanes.size.coerceAtMost(8)
        val cell = 34f * d
        val h = 40f * d
        val bmp = Bitmap.createBitmap((cell * n).toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val line = Paint(Paint.ANTI_ALIAS_FLAG)
        line.style = Paint.Style.STROKE
        line.strokeWidth = 3.4f * d
        line.strokeCap = Paint.Cap.ROUND
        line.strokeJoin = Paint.Join.ROUND
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG)
        edge.color = 0x59FFFFFF
        edge.strokeWidth = 1.2f * d
        val dim = 0x6BFFFFFF
        for (i in 0 until n) {
            val lane = lanes[i]
            val cx = cell * i + cell / 2
            if (i > 0) canvas.drawLine(cell * i, h * 0.14f, cell * i, h * 0.86f, edge)
            if (lane.directions and 0x7FE == 0) {
                // nothing is painted on this lane: it goes straight on
                laneArrow(canvas, cx, h, d, Router.THROUGH, if (lane.use != 0) Color.WHITE else dim, line, fill)
                continue
            }
            // the dim arrows first, the one to follow over them
            for (pass in 0..1) {
                var bit = 2
                while (bit <= 1024) {
                    val lead = lane.use and bit != 0
                    if (lane.directions and bit != 0 && lead == (pass == 1)) {
                        laneArrow(canvas, cx, h, d, bit, if (lead) Color.WHITE else dim, line, fill)
                    }
                    bit = bit shl 1
                }
            }
        }
        return bmp
    }

    private fun laneArrow(canvas: Canvas, cx: Float, h: Float, d: Float, bit: Int, color: Int, line: Paint, fill: Paint) {
        line.color = color
        fill.color = color
        val bottom = h - 5f * d
        val head = 7f * d
        val path = Path()
        val tipX: Float
        val tipY: Float
        val dirX: Float
        val dirY: Float
        if (bit == Router.REVERSE) {
            // up, round to the left and back down
            val r = 5f * d
            path.moveTo(cx + r, bottom)
            path.lineTo(cx + r, 13f * d)
            path.arcTo(android.graphics.RectF(cx - r, 8f * d, cx + r, 18f * d), 0f, -180f, false)
            path.lineTo(cx - r, 20f * d)
            tipX = cx - r
            tipY = 20f * d + head
            dirX = 0f
            dirY = 1f
        } else {
            val angle = when (bit) {
                Router.THROUGH -> 0.0
                Router.SLIGHT_LEFT, Router.MERGE_LEFT -> -42.0
                Router.LEFT -> -90.0
                Router.SHARP_LEFT -> -135.0
                Router.SLIGHT_RIGHT, Router.MERGE_RIGHT -> 42.0
                Router.RIGHT -> 90.0
                Router.SHARP_RIGHT -> 135.0
                else -> return
            }
            dirX = Math.sin(Math.toRadians(angle)).toFloat()
            dirY = -Math.cos(Math.toRadians(angle)).toFloat()
            // straight on, the arrow is the whole height; a turn bends off half-way up
            val bendY = if (bit == Router.THROUGH) bottom else h * 0.5f
            val shaft = if (bit == Router.THROUGH) bottom - 5f * d - head else 5f * d
            path.moveTo(cx, bottom)
            path.lineTo(cx, bendY)
            path.lineTo(cx + dirX * shaft, bendY + dirY * shaft)
            tipX = cx + dirX * (shaft + head)
            tipY = bendY + dirY * (shaft + head)
        }
        canvas.drawPath(path, line)
        val baseX = tipX - dirX * head
        val baseY = tipY - dirY * head
        val wing = 5f * d
        val arrow = Path()
        arrow.moveTo(tipX, tipY)
        arrow.lineTo(baseX - dirY * wing, baseY + dirX * wing)
        arrow.lineTo(baseX + dirY * wing, baseY - dirX * wing)
        arrow.close()
        canvas.drawPath(arrow, fill)
    }

    /** Arrow that points up; the map rotates it towards the door. Its tip is the top edge. */
    fun entranceArrow(context: Context): Bitmap {
        cache["entrance-arrow"]?.let { return it }
        val density = context.resources.displayMetrics.density
        val w = (30 * density).toInt()
        val h = (40 * density).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val pad = 2.5f * density
        val cx = w / 2f
        val head = h * 0.52f
        val shaft = w * 0.17f
        val arrow = Path()
        arrow.moveTo(cx, pad)
        arrow.lineTo(w - pad, head)
        arrow.lineTo(cx + shaft, head)
        arrow.lineTo(cx + shaft, h - pad)
        arrow.lineTo(cx - shaft, h - pad)
        arrow.lineTo(cx - shaft, head)
        arrow.lineTo(pad, head)
        arrow.close()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = 4f * density
        paint.color = Color.WHITE
        canvas.drawPath(arrow, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#0CA678")
        canvas.drawPath(arrow, paint)
        cache["entrance-arrow"] = bmp
        return bmp
    }
}
