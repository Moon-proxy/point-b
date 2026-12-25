package app.pointb

import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip

/**
 * Colours of the panels over the map, for the light and the dark theme. The theme can change
 * while a trip is running, so the views are repainted in place instead of being rebuilt.
 */
object Palette {
    var dark = false

    private const val CARD_L = 0xFFFFFFFF.toInt()
    private const val CARD_D = 0xFF22262B.toInt()
    private const val TEXT_L = 0xFF22211F.toInt()
    private const val TEXT_D = 0xFFECE9E3.toInt()
    private const val TEXT2_L = 0xFF6F6A60.toInt()
    private const val TEXT2_D = 0xFFA8A297.toInt()
    private const val ICON_L = 0xFF77726A.toInt()
    private const val ICON_D = 0xFFB4AEA4.toInt()
    private const val LINE_L = 0xFFE9E5DC.toInt()
    private const val LINE_D = 0xFF3A3E45.toInt()
    private const val LAND_L = 0xFFF4F0E8.toInt()
    private const val LAND_D = 0xFF1A1D21.toInt()
    private const val BRAND_L = 0xFF2D5BFF.toInt()
    private const val BRAND_D = 0xFF7C9BFF.toInt()
    private const val GREEN_L = 0xFF087F5B.toInt()
    private const val GREEN_D = 0xFF38D9A9.toInt()

    /** The light rim that the things lying over the dark map get (the same as in bg_round_button_dark). */
    private const val RIM = 0xFF7A828E.toInt()

    val card get() = if (dark) CARD_D else CARD_L
    val text get() = if (dark) TEXT_D else TEXT_L
    val text2 get() = if (dark) TEXT2_D else TEXT2_L
    val icon get() = if (dark) ICON_D else ICON_L
    val line get() = if (dark) LINE_D else LINE_L
    val land get() = if (dark) LAND_D else LAND_L
    /** The brand colour as a text colour. */
    val accent get() = if (dark) BRAND_D else BRAND_L
    val chosenFill get() = if (dark) 0xFF27335C.toInt() else 0xFFE7EDFF.toInt()
    val optionFill get() = if (dark) 0xFF2B2F35.toInt() else 0xFFF3F1EC.toInt()
    val optionLine get() = if (dark) 0xFF444950.toInt() else 0xFFD9D4C9.toInt()

    private fun textColor(c: Int): Int = when (c) {
        TEXT_L, TEXT_D -> text
        TEXT2_L, TEXT2_D -> text2
        ICON_L, ICON_D -> icon
        BRAND_L, BRAND_D -> accent
        GREEN_L, GREEN_D -> if (dark) GREEN_D else GREEN_L
        else -> c
    }

    /** Repaints a view and everything inside it with the colours of the current theme. */
    fun apply(v: View) {
        when (v) {
            is MaterialCardView -> {
                val c = v.cardBackgroundColor.defaultColor
                if (c == CARD_L || c == CARD_D) v.setCardBackgroundColor(card)
            }
            is Chip -> {
                v.chipBackgroundColor = ColorStateList.valueOf(card)
                v.setTextColor(text)
                rim(v)
            }
            is TextView -> {
                // only a colour that changes is set: setting one flattens the states of a button
                val now = v.currentTextColor
                if (textColor(now) != now) v.setTextColor(textColor(now))
                val hint = v.currentHintTextColor
                if (textColor(hint) != hint) v.setHintTextColor(textColor(hint))
            }
            is ImageView -> {
                val tint = v.imageTintList?.defaultColor
                if (tint != null && textColor(tint) != tint) v.imageTintList = ColorStateList.valueOf(textColor(tint))
            }
        }
        val bg = v.background
        if (bg is ColorDrawable) {
            when (bg.color) {
                LINE_L, LINE_D -> v.setBackgroundColor(line)
                LAND_L, LAND_D -> v.setBackgroundColor(land)
            }
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) apply(v.getChildAt(i))
    }

    /** A chip over the map: at night it gets the same light rim as the round buttons. */
    fun rim(v: Chip) {
        v.chipStrokeColor = ColorStateList.valueOf(RIM)
        v.chipStrokeWidth = if (dark) 1.5f * v.resources.displayMetrics.density else 0f
    }

    /** The search box over the map: the same. */
    fun rim(v: MaterialCardView) {
        v.strokeColor = RIM
        v.strokeWidth = if (dark) (1.5f * v.resources.displayMetrics.density + 0.5f).toInt() else 0
    }

    /**
     * A round button over the map: its white disc turns dark at night and gets a light rim,
     * because a dark disc without one cannot be told from the dark map under it.
     */
    fun round(v: View) {
        val left = v.paddingLeft
        val top = v.paddingTop
        val right = v.paddingRight
        val bottom = v.paddingBottom
        v.backgroundTintList = null
        v.setBackgroundResource(if (dark) R.drawable.bg_round_button_dark else R.drawable.bg_round_button)
        v.setPadding(left, top, right, bottom)
    }
}
