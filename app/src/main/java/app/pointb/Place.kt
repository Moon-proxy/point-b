package app.pointb

/**
 * One search result or map marker: an organisation / place, a plain street address,
 * or a point picked on the map (an address-like place with [id] < 0).
 *
 * For an address [name] is the street line ("800 Macleod Trail SE") and [addr] the rest
 * ("Calgary, AB T2G 2M3"); for an organisation [addr] is the whole address.
 */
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
    /** Building with mapped entrances that this place is in; 0 when unknown. */
    val bld: Long = 0,
    /** Address of a live picture to show in the card (a traffic camera). */
    val image: String = "",
    val email: String = "",
)

/** Category group as stored in the data pack (label and colour come from there). */
data class Group(
    val id: String,
    val label: String,
    val color: String,
    val rank: Int,
    val onMap: Boolean,
)

/** A door of a building; [bearing] is the compass direction that leads through it into the building. */
data class Entrance(
    val lat: Double,
    val lon: Double,
    val main: Boolean,
    val bearing: Double,
    val label: String,
)
