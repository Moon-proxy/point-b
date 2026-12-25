package app.pointb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Small pictures the app paints for the map: a star, a stop sign, walls with windows. */
object Art {

    /** A place of the trip history: a grey disc with a clock on it. */
    fun clock(context: Context, sizeDp: Float = 30f): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        val u = size / 30f
        p.color = Color.parseColor("#6C757D")
        c.drawCircle(r, r, r, p)
        p.color = Color.WHITE
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.2f * u
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        c.drawCircle(r, r, 8.2f * u, p)
        // the hands: at twelve and at four
        val hands = Path()
        hands.moveTo(r, r - 5.2f * u)
        hands.lineTo(r, r)
        hands.lineTo(r + 3.6f * u, r + 2.2f * u)
        c.drawPath(hands, p)
        return bmp
    }

    /**
     * A stop of public transport: a rounded square with a bus seen from the front, blue for a
     * bus stop; red, with the wire over its roof, for a train station.
     */
    fun transitStop(context: Context, train: Boolean, sizeDp: Float = 22f): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val u = size / 22f
        val body = if (train) Color.parseColor("#C92A2A") else Color.parseColor("#1971C2")
        p.color = Color.WHITE
        c.drawRoundRect(android.graphics.RectF(0f, 0f, size.toFloat(), size.toFloat()), 5.5f * u, 5.5f * u, p)
        p.color = body
        c.drawRoundRect(android.graphics.RectF(1.4f * u, 1.4f * u, size - 1.4f * u, size - 1.4f * u), 4.3f * u, 4.3f * u, p)
        // the vehicle from the front: its body, the windscreen cut out of it, two lamps, two wheels
        p.color = Color.WHITE
        val top = if (train) 6.6f * u else 5.2f * u
        c.drawRoundRect(android.graphics.RectF(5.4f * u, top, 16.6f * u, 16.2f * u), 2.2f * u, 2.2f * u, p)
        c.drawRect(6.6f * u, 15.6f * u, 9.0f * u, 17.8f * u, p)
        c.drawRect(13.0f * u, 15.6f * u, 15.4f * u, 17.8f * u, p)
        if (train) {
            // the wire and the arm that reaches up to it
            c.drawRect(5.0f * u, 3.6f * u, 17.0f * u, 4.6f * u, p)
            c.drawRect(10.5f * u, 4.2f * u, 11.5f * u, 7.0f * u, p)
        }
        p.color = body
        c.drawRoundRect(android.graphics.RectF(6.8f * u, top + 1.5f * u, 15.2f * u, 11.4f * u), 1.0f * u, 1.0f * u, p)
        c.drawCircle(7.6f * u, 13.8f * u, 0.95f * u, p)
        c.drawCircle(14.4f * u, 13.8f * u, 0.95f * u, p)
        return bmp
    }

    /**
     * A bus (blue) or a train (red) on the road: a disc the map writes the number of the route
     * on. With [pointer] a tip stands out of its upper edge: the map turns the picture so that
     * the tip shows where the vehicle is heading.
     */
    fun transitVehicle(context: Context, train: Boolean, pointer: Boolean, sizeDp: Float = 38f): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        val u = size / 38f
        val body = if (train) Color.parseColor("#D6336C") else Color.parseColor("#1C7ED6")
        val disc = 12.5f * u
        if (pointer) {
            val tip = Path()
            tip.moveTo(r, 1.2f * u)
            tip.lineTo(r + 7.4f * u, r - 8.6f * u)
            tip.lineTo(r - 7.4f * u, r - 8.6f * u)
            tip.close()
            p.color = Color.WHITE
            p.style = Paint.Style.FILL_AND_STROKE
            p.strokeWidth = 2.6f * u
            p.strokeJoin = Paint.Join.ROUND
            c.drawPath(tip, p)
            p.style = Paint.Style.FILL
            p.color = body
            c.drawPath(tip, p)
        }
        p.style = Paint.Style.FILL
        p.color = Color.WHITE
        c.drawCircle(r, r, disc + 1.5f * u, p)
        p.color = body
        c.drawCircle(r, r, disc, p)
        return bmp
    }

    /**
     * A place visited often: a violet disc in a white ring, and on it the sign of things done
     * before - a clock whose rim is an arrow going round, back in time.
     */
    fun often(context: Context, sizeDp: Float = 26f): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        val u = size / 26f
        p.color = Color.WHITE
        c.drawCircle(r, r, r, p)
        p.color = Color.parseColor("#7048E8")
        c.drawCircle(r, r, r - 1.6f * u, p)
        p.color = Color.WHITE
        p.style = Paint.Style.STROKE
        p.strokeWidth = 1.9f * u
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        // the rim: a circle open at the upper left, where the arrow's head is
        val rim = 6.6f * u
        val arc = android.graphics.RectF(r - rim, r - rim, r + rim, r + rim)
        c.drawArc(arc, -110f, 290f, false, p)
        // the hands: at twelve and at four
        val hands = Path()
        hands.moveTo(r, r - 3.7f * u)
        hands.lineTo(r, r + 0.2f * u)
        hands.lineTo(r + 2.7f * u, r + 1.9f * u)
        c.drawPath(hands, p)
        // the head of the arrow at the open end of the rim, pointing the way the rim was drawn back from
        val a = Math.toRadians(180.0)
        val ex = r + (rim * cos(a)).toFloat()
        val ey = r + (rim * sin(a)).toFloat()
        p.style = Paint.Style.FILL
        val head = Path()
        head.moveTo(ex - 2.6f * u, ey - 0.4f * u)
        head.lineTo(ex + 2.6f * u, ey - 0.4f * u)
        head.lineTo(ex, ey + 3.1f * u)
        head.close()
        c.drawPath(head, p)
        return bmp
    }

    /** A starred place: a yellow disc with a white star. */
    /**
     * A house in a circle: blue and white for the home button and a home that is set, grey
     * lines on white for a place that is not the home.
     */
    fun home(context: Context, on: Boolean = true, sizeDp: Float = 26f): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (sizeDp * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        val u = size / 26f
        val ink: Int
        if (on) {
            p.color = Color.WHITE
            c.drawCircle(r, r, r, p)
            p.color = Color.parseColor("#2D5BFF")
            c.drawCircle(r, r, r - 1.6f * u, p)
            ink = Color.WHITE
        } else {
            ink = Color.parseColor("#6B7280")
        }
        p.color = ink
        p.style = Paint.Style.FILL
        // the roof, the walls with a door cut out of them
        val roof = Path()
        roof.moveTo(r, 5.2f * u)
        roof.lineTo(r + 8.4f * u, 12.6f * u)
        roof.lineTo(r - 8.4f * u, 12.6f * u)
        roof.close()
        c.drawPath(roof, p)
        c.drawRect(r - 6f * u, 11.8f * u, r + 6f * u, 20.6f * u, p)
        p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        c.drawRect(r - 1.8f * u, 15f * u, r + 1.8f * u, 20.7f * u, p)
        p.xfermode = null
        return bmp
    }

    fun star(context: Context): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (26 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        p.color = Color.WHITE
        c.drawCircle(r, r, r, p)
        p.color = Color.parseColor("#F59F00")
        c.drawCircle(r, r, r - 1.6f * d, p)
        p.color = Color.WHITE
        val path = Path()
        for (i in 0 until 10) {
            val rad = if (i % 2 == 0) r * 0.62f else r * 0.27f
            val a = -PI / 2 + i * PI / 5
            val x = r + (rad * cos(a)).toFloat()
            val y = r + (rad * sin(a)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        c.drawPath(path, p)
        return bmp
    }

    /** A stop sign: the red octagon. */
    fun stopSign(context: Context): Bitmap {
        val d = context.resources.displayMetrics.density
        val size = (24 * d).toInt()
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = size / 2f
        fun octagon(radius: Float): Path {
            val path = Path()
            for (i in 0 until 8) {
                val a = PI / 8 + i * PI / 4
                val x = r + (radius * cos(a)).toFloat()
                val y = r + (radius * sin(a)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            return path
        }
        p.color = Color.WHITE
        c.drawPath(octagon(r), p)
        p.color = Color.parseColor("#D62828")
        c.drawPath(octagon(r - 1.5f * d), p)
        p.color = Color.WHITE
        p.typeface = Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        p.textSize = 6.6f * d
        c.drawText("STOP", r, r + 2.4f * d, p)
        return bmp
    }

    /**
     * A piece of a wall at night for the pattern of tall buildings: rows of windows, a part of
     * them lit. [variant] 0..2 gives walls with fewer or more lights on.
     */
    fun windows(context: Context, variant: Int): Bitmap {
        val d = context.resources.displayMetrics.density
        val cols = 8
        val rows = 8
        val cw = 8f * d          // a window every 8 dp along the wall
        val ch = 7f * d          // and a floor every 7 dp up it
        val bmp = Bitmap.createBitmap((cols * cw).toInt(), (rows * ch).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.parseColor(arrayOf("#2b3038", "#2e3239", "#292d35")[variant % 3]))
        val p = Paint()
        val lit = intArrayOf(Color.parseColor("#FFD27A"), Color.parseColor("#FFE6A8"), Color.parseColor("#F4B860"), Color.parseColor("#CFE3FF"))
        val share = intArrayOf(26, 40, 16)[variant % 3]
        var seed = 7919L * (variant + 3)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                seed = (seed * 6364136223846793005L + 1442695040888963407L)
                val roll = ((seed ushr 33) % 100).toInt()
                p.color = if (roll < share) lit[((seed ushr 20) % lit.size).toInt()] else Color.parseColor("#1c2026")
                val x = col * cw + cw * 0.22f
                val y = row * ch + ch * 0.2f
                c.drawRect(x, y, x + cw * 0.56f, y + ch * 0.6f, p)
            }
        }
        return bmp
    }
}
