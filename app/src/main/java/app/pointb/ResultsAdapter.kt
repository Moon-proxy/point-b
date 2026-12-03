package app.pointb

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class ResultsAdapter(private val onClick: (Place) -> Unit) : RecyclerView.Adapter<ResultsAdapter.Holder>() {

    class Row(val place: Place, val subtitle: String, val distance: String, val color: Int)

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val dot: View = view.findViewById(R.id.dot)
        val title: TextView = view.findViewById(R.id.title)
        val subtitle: TextView = view.findViewById(R.id.subtitle)
        val distance: TextView = view.findViewById(R.id.distance)
    }

    private var rows: List<Row> = emptyList()

    fun submit(newRows: List<Row>) {
        rows = newRows
        notifyDataSetChanged()
    }

    fun first(): Place? = rows.firstOrNull()?.place

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_result, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.title.text = row.place.name
        holder.subtitle.text = row.subtitle
        holder.subtitle.visibility = if (row.subtitle.isEmpty()) View.GONE else View.VISIBLE
        holder.distance.text = row.distance
        val dot = GradientDrawable()
        dot.shape = GradientDrawable.OVAL
        dot.setColor(row.color)
        holder.dot.background = dot
        holder.itemView.setOnClickListener { onClick(row.place) }
    }

    companion object {
        fun parseColor(hex: String?, fallback: Int = Color.parseColor("#868E96")): Int = try {
            if (hex.isNullOrEmpty()) fallback else Color.parseColor(hex)
        } catch (e: IllegalArgumentException) {
            fallback
        }
    }
}
