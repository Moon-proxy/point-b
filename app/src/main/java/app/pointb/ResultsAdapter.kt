package app.pointb

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ResultsAdapter(private val onClick: (Place) -> Unit) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    /** A place in the list; or, with [header], the title of a group of the rows below it (a floor). */
    class Row(
        val place: Place, val subtitle: String, val distance: String, val icon: Bitmap?, val header: String? = null,
        /** The name as it is shown (a place with no name of its own is called by its kind, in the app's language). */
        val title: String = place.name,
    )

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.icon)
        val title: TextView = view.findViewById(R.id.title)
        val subtitle: TextView = view.findViewById(R.id.subtitle)
        val distance: TextView = view.findViewById(R.id.distance)
    }

    class HeaderHolder(val text: TextView) : RecyclerView.ViewHolder(text)

    private var rows: List<Row> = emptyList()

    fun submit(newRows: List<Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    fun first(): Place? = rows.firstOrNull { it.header == null }?.place

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = if (rows[position].header != null) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 1) {
            val d = parent.resources.displayMetrics.density
            val t = TextView(parent.context)
            t.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            t.setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (4 * d).toInt())
            t.textSize = 13f
            t.setTypeface(t.typeface, Typeface.BOLD)
            t.isAllCaps = true
            return HeaderHolder(t)
        }
        return Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_result, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = rows[position]
        if (holder is HeaderHolder) {
            holder.text.text = row.header
            holder.text.setTextColor(Palette.accent)
            return
        }
        holder as Holder
        holder.title.text = row.title
        holder.subtitle.text = row.subtitle
        holder.subtitle.visibility = if (row.subtitle.isEmpty()) View.GONE else View.VISIBLE
        holder.distance.text = row.distance
        holder.icon.setImageBitmap(row.icon)
        holder.itemView.setOnClickListener { onClick(row.place) }
        Palette.apply(holder.itemView)
    }

    companion object {
        fun parseColor(hex: String?, fallback: Int = Color.parseColor("#868E96")): Int = try {
            if (hex.isNullOrEmpty()) fallback else Color.parseColor(hex)
        } catch (e: IllegalArgumentException) {
            fallback
        }
    }
}
