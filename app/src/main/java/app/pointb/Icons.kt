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
