package app.pointb

/** One search result or map marker: an organisation / place, or a plain street address. */
data class Place(
    val id: Long,
    val isAddress: Boolean,
    val name: String,
    val grp: String,
    val cat: String,
    val addr: String,
    val phone: String,
    val web: String,
    val hours: String,
    val lat: Double,
    val lon: Double,
    val rank: Int,
)

/** Category group as stored in the data pack (label and colour come from there). */
data class Group(
    val id: String,
    val label: String,
    val color: String,
    val rank: Int,
    val onMap: Boolean,
)
